package dev.mangaflow.anime.sources.lanerc

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.FunctionBinding
import dev.mangaflow.anime.sources.AnimeReadPause
import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.anime.sources.readPause
import dev.mangaflow.anime.sources.stopsAutomaticDiscovery
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.plugins.JavascriptHttpSession
import dev.mangaflow.data.plugins.PublicPlaybackParserGrant
import dev.mangaflow.data.plugins.prepareJavascriptEngine
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.platformKind
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** A user-requested check has its own per-provider admission, separate from passive sampling. */
internal class ManualAnimeMeasurement : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ManualAnimeMeasurement>
}

internal data class LanercInvocation(
    val value: Any?, val route: DownloadRouteSnapshot, val revision: String, val digest: String,
)

/** A synchronous compatibility protocol in an isolated, cancellable background QuickJS context. */
internal class LanercScriptRuntime(private val context: PlatformContext, private val store: LanercSourceStore) {
    private val lock = SynchronizedObject()
    private val sourceLocks = mutableMapOf<String, Mutex>()
    private val discoveryLocks = mutableMapOf<String, Mutex>()
    private val discoveryPauses = mutableMapOf<String, Pair<String, AnimeReadPause>>()
    private val running = mutableMapOf<String, () -> Unit>()
    private val playbackParsers = LanercPlaybackParsers()
    private val slots = Semaphore(if (platformKind == PlatformKind.DESKTOP) 10 else 4)
    // Keep independent capacity for playback, validation and non-discovery operations.
    private val backgroundSlots = Semaphore(if (platformKind == PlatformKind.DESKTOP) 8 else 2)

    fun invalidate(id: String) {
        playbackParsers.invalidate(id)
        val cancel = synchronized(lock) { running[id] }
        cancel?.invoke()
    }

    suspend fun validate(value: LanercInstalledPackage, descriptor: LanercSourceDescriptor) {
        backgroundSlots.withPermit { execute(value, descriptor, "__validate", JSONArray(), false) }
    }

    suspend fun call(id: String, method: String, args: JSONArray = JSONArray(), expectedRevision: String? = null,
        expectedRoute: DownloadRouteSnapshot? = null): LanercInvocation {
        require(method in METHODS) { "此动漫来源操作不受支持。" }
        require(args.toString().length <= 2 * 1024 * 1024) { "来源操作参数过大。" }
        store.ready.await()
        val sourceLock = synchronized(lock) { sourceLocks.getOrPut(id) { Mutex() } }
        suspend fun invokeCurrent(): LanercInvocation = sourceLock.withLock {
            val bundle = store.snapshot(id) ?: throw LanercCapabilityException("该来源未安装或已停用，请先启用来源。")
            if (expectedRevision != null && bundle.revision != expectedRevision)
                throw LanercCapabilityException("来源版本或参数已改变，请刷新剧集后重新选择。")
            execute(bundle, store.descriptor(id), method, args, true, expectedRoute = expectedRoute)
        }
        // Each installed source gets one independent discovery lane. A backlog of
        // pages/aliases waits outside the session mutex so playback can enter next.
        return when (method) {
            "play" -> invokeCurrent()
            in DISCOVERY_METHODS -> {
                val discovery = synchronized(lock) { discoveryLocks.getOrPut(id) { Mutex() } }
                discovery.withLock { invokeCurrent() }
            }
            else -> backgroundSlots.withPermit { invokeCurrent() }
        }
    }

    suspend fun play(id: String, catalogId: String, group: String, flag: String, expectedRevision: String): LanercInvocation {
        require(catalogId.isNotBlank() && group.isNotBlank() && flag.length in 1..262_144)
        store.ready.await()
        val sourceLock = synchronized(lock) { sourceLocks.getOrPut(id) { Mutex() } }
        return sourceLock.withLock {
            val bundle = store.snapshot(id) ?: throw LanercCapabilityException("该来源未安装或已停用，请先启用来源。")
            if (bundle.revision != expectedRevision)
                throw LanercCapabilityException("来源版本或参数已改变，请刷新剧集后重新选择。")
            val descriptor = store.descriptor(id)
            val selection = LanercPlaybackSelection(catalogId, group, flag)
            val route = DownloadRoutingStore.get(context).sourceSnapshot(id, DownloadCategory.ANIME)
            // Restored/long-lived catalogues need a fresh native declaration, not a broader
            // HTTP exemption. The refresh and play keep this source's session lock.
            if (playbackParsers.needsRefresh(bundle, route, selection)) {
                val detail = execute(bundle, descriptor, "detail", JSONArray(listOf(catalogId)), true)
                if (detail.revision != expectedRevision || detail.digest != bundle.digest || detail.route != route ||
                    !store.isCurrent(bundle) || DownloadRoutingStore.get(context).sourceSnapshot(id, DownloadCategory.ANIME) != route) {
                    playbackParsers.invalidate(id)
                    throw LanercCapabilityException("来源或网络路由已改变，请刷新后重试。")
                }
                playbackParsers.rememberSelection(bundle, route, selection, detail.value)
            }
            execute(bundle, descriptor, "play", JSONArray(listOf(flag)), true, selection)
        }
    }

    // Discovery and manual measurements are already bounded by the enabled source
    // registry and its per-source locks. Never borrow engine slots reserved for playback.
    private suspend fun independentRead(method: String) = method in DISCOVERY_METHODS ||
        method == "play" && currentCoroutineContext()[ManualAnimeMeasurement] != null

    private suspend fun engineDispatcher(method: String) =
        if (independentRead(method)) Dispatchers.IO else Dispatchers.Default

    private suspend fun <T> withEngineSlot(method: String, work: suspend () -> T): T =
        if (independentRead(method)) work() else slots.withPermit { work() }

    private suspend fun execute(bundle: LanercInstalledPackage, descriptor: LanercSourceDescriptor,
        method: String, args: JSONArray, networkAllowed: Boolean,
        playbackSelection: LanercPlaybackSelection? = null, expectedRoute: DownloadRouteSnapshot? = null): LanercInvocation =
        withContext(engineDispatcher(method)) {
        try {
            withTimeout(60_000L) {
                withEngineSlot(method) {
                prepareJavascriptEngine(context)
                val operationContext = currentCoroutineContext()
                operationContext.ensureActive()
                val route = DownloadRoutingStore.get(context).sourceSnapshot(bundle.id, DownloadCategory.ANIME)
                if (expectedRoute != null && route != expectedRoute)
                    throw DownloadRouteException("来源网络线路已改变，请重新读取。")
                val cleartextEndpoints = lanercCleartextEndpoints(bundle.id, bundle.digest, method)
                val parserGrants = if (networkAllowed && method == "play")
                    playbackParsers.forPlay(bundle, route, args.optString(0), playbackSelection) else emptyList()
                // These callbacks synchronously wait for HTTP. Keep the compute pool
                // available for episode matching, playback resolution and rendering.
                val js = QuickJs.create(engineDispatcher(method))
                val escapePlaybackQueryPipes = method == "play" && bundle.id == "anime-lanerc-07" &&
                    bundle.digest == descriptor.observedDigest
                val network = JavascriptHttpSession(networkAllowed, route, 8 * 1024 * 1024,
                    cleartextEndpoints = cleartextEndpoints, playbackParsers = parserGrants)
                val sessionRouteKey = animeHash(route.toString())
                var sourceLoaded = false
                val sdEvidence = SdSearchResponseEvidence.forCall(bundle.id, bundle.digest, method, args.optString(0))
                var hostFailure: Exception? = null
                var responseStatus: Int? = null
                val discovery = method in DISCOVERY_METHODS
                var refusal: AnimeSourceException? = null
                fun rememberRefusal(failure: AnimeSourceException?) {
                    if (!discovery || refusal != null || failure == null || !failure.stopsAutomaticDiscovery) return
                    refusal = failure
                    failure.readPause()?.let { pause ->
                        synchronized(lock) { discoveryPauses[bundle.id] = bundle.revision to pause }
                    }
                }
                var changed = false
                fun checkCurrent() {
                    operationContext.ensureActive()
                    if (networkAllowed && (!store.isCurrent(bundle) || DownloadRoutingStore.get(context).sourceSnapshot(bundle.id, DownloadCategory.ANIME) != route)) {
                        changed = true
                        playbackParsers.invalidate(bundle.id)
                        throw LanercCapabilityException("来源或网络路由已改变，请刷新后重试。")
                    }
                }
                val cancel: () -> Unit = {
                    playbackParsers.invalidate(bundle.id)
                    operationContext[Job]?.cancel(CancellationException("Anime source changed"))
                    network.close()
                    runCatching { if (!js.isClosed) js.interruptEvaluation() }
                }
                if (networkAllowed) synchronized(lock) { running[bundle.id] = cancel }
                try {
                    checkCurrent()
                    val preferences = LanercPreferences(context, bundle.id, bundle.revision, networkAllowed, ::checkCurrent)
                    js.memoryLimit = 48L * 1024 * 1024
                    js.maxStackSize = 256L * 1024
                    // Unlike asynchronous manga scripts, a Lanerc call waits inside its JS callback.
                    // The whole operation and each HTTP hop have independent cancellation budgets.
                    js.evaluationTimeoutMillis = 60_000L
                    js.defineBinding("__mlHttp", FunctionBinding<String> { values ->
                        try {
                            checkCurrent()
                            check(networkAllowed) { "来源验证不能访问网络。" }
                            // Categories may be entirely local. Apply the limit only at the
                            // HTTP boundary, including scripts that catch and retry in JS.
                            if (discovery) {
                                refusal?.let { throw it }
                                val now = monotonicTimeMillis()
                                val pause = synchronized(lock) { discoveryPauses[bundle.id] }
                                if (pause != null && pause.first == bundle.revision && pause.second.until > now) {
                                    val denied = pause.second.failure(bundle.id, sourceStage(method), now)
                                    refusal = denied
                                    throw denied
                                }
                            }
                            val request = argument(values)
                            sdEvidence?.beforeRequest(request)
                            lanercBlocking(operationContext) {
                                http(request, network, preferences, cleartextEndpoints, ::checkCurrent,
                                    sdEvidence, escapePlaybackQueryPipes, parserGrants).also {
                                    val reply = JSONObject(it)
                                    val status = reply.optInt("statusCode")
                                    responseStatus = lanercResponseFailure(responseStatus, status)
                                    if (discovery && (status == 209 || status == 210 || status == 401 || status == 403 ||
                                            status == 408 || status == 429 || status in 500..599)) {
                                        val headers = reply.optJSONObject("headers") ?: JSONObject()
                                        fun header(name: String) = headers.keys().asSequence()
                                            .firstOrNull { key -> key.equals(name, true) }?.let(headers::optString)
                                        val wait = retryAfterMillis(header("Retry-After"), serverDate = header("Date"))
                                        rememberRefusal(serviceFailure(bundle.id, method, status, null,
                                            retrySeconds = wait?.let { ms -> (ms + 999L) / 1_000L } ?: 0L))
                                    }
                                }
                            }
                        } catch (failure: Exception) {
                            hostFailure = failure
                            if (failure is SourceException) {
                                failure.httpStatus?.let { responseStatus = lanercResponseFailure(responseStatus, it) }
                                rememberRefusal(serviceFailure(bundle.id, method, failure.httpStatus, failure))
                            }
                            throw IllegalStateException("来源网络请求未完成。")
                        }
                    })
                    js.defineBinding("__mlPrefs", FunctionBinding<String> { values ->
                        try { preferences.call(argument(values)) }
                        catch (failure: Exception) { hostFailure = failure; throw IllegalStateException("来源会话操作未完成。") }
                    })
                    js.defineBinding("__mlCodec", FunctionBinding<String> { values ->
                        try {
                            checkCurrent()
                            val request = argument(values)
                            lanercCodec(request).also { sdEvidence?.afterCodec(request, it) }
                        }
                        catch (failure: Exception) { hostFailure = failure; throw IllegalStateException("来源编解码未完成。") }
                    })
                    js.defineBinding("__mlUnsupported", FunctionBinding<String> { _ ->
                        val failure = LanercMediaSniffingUnsupported()
                        hostFailure = failure
                        throw failure
                    })
                    js.evaluate<Unit>(LANERC_JAVASCRIPT_HOST, "anime-host.js")
                    js.evaluate<Unit>("globalThis.ext = ${bundle.optionsJson}; void 0;", "anime-options.js")
                    js.evaluate<Unit>(js.compile(bundle.code + "\n;void 0;\n", "anime-source.js"))
                    sourceLoaded = true
                    if (networkAllowed) lanercSessionRestore(bundle.id, bundle.digest, sessionRouteKey)?.let {
                        js.evaluate<Unit>(it, "anime-session-restore.js")
                    }
                    checkCurrent()
                    val encoded = if (method == "__validate") {
                        val config = js.evaluate<String>("__mlInvoke('config', [], ${JSONObject.quote(bundle.id)})", "anime-config.js")
                        val configResult = JSONObject(config).optJSONObject("result")
                        if (descriptor.kind == LanercSourceKind.VIDEO && (configResult?.optBoolean("browseOnly") == true ||
                                configResult?.optString("kind") in setOf("comic", "danmaku", "browse")))
                            throw LanercCapabilityException("该脚本已改为其他内容协议，不能启用为视频来源。")
                        val required = when (descriptor.kind) {
                            LanercSourceKind.VIDEO -> listOf("search", "detail", "play")
                            LanercSourceKind.BROWSE -> listOf("search", "homeSections")
                            LanercSourceKind.DANMAKU -> listOf("danmu")
                            else -> throw LanercCapabilityException("该来源的内容协议尚未接入。")
                        }
                        js.evaluate<String>("JSON.stringify({result: ${JSONArray(required)}.every(function (key) { return typeof globalThis[key] === 'function'; })})", "anime-validate.js")
                    } else {
                        val exactLanercDanmaku = bundle.id == "anime-lanerc-lanerc" && bundle.digest == descriptor.observedDigest
                        js.evaluate<String>("__mlInvoke(${JSONObject.quote(method)}, $args, ${JSONObject.quote(bundle.id)}, $exactLanercDanmaku)", "anime-call.js")
                    }
                    require(encoded.length <= 8 * 1024 * 1024) { "来源返回内容过大。" }
                    val envelope = JSONObject(encoded)
                    when {
                        envelope.optBoolean("missing") -> throw LanercCapabilityException("该来源当前版本没有提供这项功能。")
                        envelope.optBoolean("selectionChanged") -> throw LanercCapabilityException("所选线路已没有这集资源，请刷新并重新选择；不会自动替换线路。")
                        envelope.optBoolean("selectionUnsupported") -> throw LanercCapabilityException("该来源的线路协议已改变，无法核实所选资源，请更新兼容适配。")
                        envelope.optBoolean("asyncUnsupported") -> throw LanercCapabilityException("该来源改用了异步脚本协议，当前兼容版本尚未支持。")
                        envelope.optBoolean("invalid") || !envelope.has("result") -> throw IllegalStateException("来源返回格式无效。")
                    }
                    val result = envelope.opt("result")
                    if (method == "__validate" && result != true)
                        throw LanercCapabilityException("脚本缺少此类来源必需的方法，未启用该包。")
                    if (emptyResult(method, result) && (refusal != null || hostFailure != null || responseStatus != null)) {
                        refusal?.let { throw it }
                        val failure = hostFailure
                        serviceFailure(bundle.id, method, responseStatus, failure)?.let { throw it }
                        if (failure is LanercCapabilityException || failure is DownloadRouteException) throw failure
                        throw IllegalStateException("来源请求或解析未完成，请检查网络路由与来源版本。")
                    }
                    if (result is JSONArray && result.length() == 0 && sdEvidence?.twoUnresolvedMainAttempts() == true)
                        throw LanercCapabilityException("闪电主搜索响应解析未完成，未将其当作没有匹配作品。")
                    checkCurrent()
                    if (method == "detail") playbackParsers.remember(bundle, route, args.optString(0), result)
                    checkCurrent()
                    LanercInvocation(result, route, bundle.revision, bundle.digest)
                } catch (cancelled: CancellationException) {
                    playbackParsers.invalidate(bundle.id)
                    throw cancelled
                }
                catch (failure: Exception) {
                    operationContext.ensureActive()
                    if (changed) throw LanercCapabilityException("来源或网络路由已改变，请刷新后重试。")
                    if (failure is AnimeSourceException) throw failure
                    refusal?.let { throw it }
                    serviceFailure(bundle.id, method, responseStatus, hostFailure)?.let { throw it }
                    if (failure is LanercCapabilityException) throw failure
                    if (hostFailure is LanercCapabilityException) throw hostFailure as LanercCapabilityException
                    if (hostFailure is DownloadRouteException) throw hostFailure as DownloadRouteException
                    // Never surface a JS exception, response body, signed URL or credential in UI/logs.
                    throw IllegalStateException(if (hostFailure != null)
                        "来源请求、会话或编解码未完成，请检查网络路由、来源版本及兼容能力。"
                    else "来源脚本未能完成解析，请更新来源或选择其他来源。")
                } finally {
                    // Persist only the audited anonymous protocol state, under the same revision/route
                    // fence. A cancelled or superseded invocation cannot publish old credentials.
                    if (sourceLoaded && networkAllowed && !js.isClosed) runCatching {
                        checkCurrent()
                        lanercSessionSave(bundle.id, bundle.digest, sessionRouteKey)?.let {
                            js.evaluate<Unit>(it, "anime-session-save.js")
                        }
                        checkCurrent()
                    }
                    if (networkAllowed) synchronized(lock) { if (running[bundle.id] === cancel) running.remove(bundle.id) }
                    network.close()
                    runCatching { if (!js.isClosed) js.interruptEvaluation() }
                    js.close()
                }
                }
            }
        } catch (_: TimeoutCancellationException) {
            playbackParsers.invalidate(bundle.id)
            throw LanercCapabilityException("来源响应超时，已停止本次请求，可重试或切换来源。")
        } catch (cancelled: CancellationException) {
            playbackParsers.invalidate(bundle.id)
            throw cancelled
        }
        catch (known: AnimeSourceException) { throw known }
        catch (known: DownloadRouteException) { throw known }
        catch (known: LanercCapabilityException) { throw known }
        catch (_: Throwable) { throw IllegalStateException("来源运行环境或脚本解析未完成，请检查组件、来源版本与网络设置。") }
    }

    private suspend fun http(raw: String, network: JavascriptHttpSession, preferences: LanercPreferences,
        cleartextEndpoints: Set<String>, checkCurrent: () -> Unit, sdEvidence: SdSearchResponseEvidence?,
        escapePlaybackQueryPipes: Boolean, parserGrants: List<PublicPlaybackParserGrant>): String {
        val input = JSONObject(raw)
        var method = input.optString("method", "GET").uppercase()
        val address = input.getString("url")
        val queryAt = address.indexOf('?')
        // The pinned 07 parser appends its opaque value with literal pipe characters.
        val requestAddress = if (escapePlaybackQueryPipes && method == "GET" && queryAt >= 0 &&
            (address.startsWith("https://", ignoreCase = true) || parserGrants.any { it.allows(address) })) {
            address.substring(0, queryAt + 1) + address.substring(queryAt + 1).replace("|", "%7C")
        } else address
        var url = lanercRequestUrl(requestAddress, cleartextEndpoints, parserGrants)
        var headers = input.optJSONObject("headers") ?: JSONObject()
        var body: Any? = input.opt("body")
        val parser = parserGrants.firstOrNull { it.allows(url.toString()) }
        if (parser != null) require(method == "GET" && (body == null || body === JSONObject.NULL) &&
            headers.keys().asSequence().all { it.lowercase() in PublicPlaybackParserGrant.PUBLIC_HEADERS }) {
            "公开播放解析只允许无正文、无认证信息的 GET 请求。"
        }
        val bodyEncoding = input.optString("bodyEncoding", "utf8").lowercase()
        if (body != null && body !== JSONObject.NULL && bodyEncoding !in setOf("utf8", "utf-8", "text")) {
            val encodedBody = body as? String
                ?: throw IllegalArgumentException("二进制来源请求体必须使用文本编码。")
            body = byteArrayJson(decodeLanercBytes(encodedBody, bodyEncoding))
        }
        val useCookies = !input.optBoolean("noCookie", false)
        val follow = input.optBoolean("followRedirects", true)
        val timeout = input.optLong("timeout", 15_000).coerceIn(1_000, 20_000)
        val responseEncoding = input.optString("responseEncoding", "utf8").lowercase()
        // The script reads ISO-8859-1 as one JS code unit per protobuf byte.
        val rawByteText = responseEncoding in RAW_BYTE_ENCODINGS
        repeat(4) { redirect ->
            checkCurrent()
            val sentHeaders = JSONObject(headers.toString())
            if (url.isHttps && useCookies && sentHeaders.keys().asSequence().none { it.equals("Cookie", true) }) {
                preferences.header(url).takeIf(String::isNotBlank)?.let { sentHeaders.put("Cookie", it) }
            }
            val hop = JSONObject().put("url", url.toString()).put("method", method).put("headers", sentHeaders)
                .put("responseEncoding", if (rawByteText) "base64" else responseEncoding).put("followRedirects", false)
            if (body != null && body !== JSONObject.NULL) hop.put("body", body)
            val response = JSONObject(withTimeout(timeout) { network.request(hop.toString()) })
            checkCurrent()
            val responseHeaders = response.optJSONObject("headers") ?: JSONObject()
            if (url.isHttps && useCookies) responseHeaders.keys().asSequence().firstOrNull { it.equals("Set-Cookie", true) }
                ?.let { preferences.receive(url, responseHeaders.optString(it)) }
            val status = response.optInt("statusCode")
            // Only the first actual hop is eligible: redirects can change POST into GET.
            if (redirect == 0 && method == "POST" && status == 200)
                sdEvidence?.afterResponse(hop.toString(), response.toString())
            if (!follow || status !in setOf(301, 302, 303, 307, 308)) {
                if (rawByteText) response.put("body", encodeLanercBytes(decodeLanercBytes(response.getString("body"), "base64"), "latin1"))
                return response.toString()
            }
            require(redirect < 3) { "来源重定向次数过多。" }
            val location = responseHeaders.keys().asSequence().firstOrNull { it.equals("Location", true) }
                ?.let(responseHeaders::optString) ?: error("来源重定向缺少目标。")
            val target = lanercRequestUrl(url.resolve(location)?.toString() ?: error("来源重定向地址无效。"),
                cleartextEndpoints, parserGrants)
            require(!url.isHttps || target.isHttps) { "不能把 HTTPS 来源请求降级到 HTTP。" }
            require(parser == null || parser.allows(target.toString())) { "播放解析跳转超出了本集声明的端点。" }
            if (url.host != target.host || url.port != target.port || url.scheme != target.scheme) {
                require(body == null || body === JSONObject.NULL || body.toString().isEmpty()) { "不能跨站重放来源请求正文。" }
                headers = JSONObject(headers.keys().asSequence().filter { !it.equals("Authorization", true) && !it.equals("Cookie", true) }
                    .associateWith { headers.optString(it) })
            }
            if (status == 303 || method == "POST" && status in setOf(301, 302)) { method = "GET"; body = null }
            url = target
        }
        error("来源重定向次数过多。")
    }

    private fun emptyResult(method: String, result: Any?): Boolean = when (result) {
        null, JSONObject.NULL -> true
        is JSONArray -> result.length() == 0
        is JSONObject -> when (method) {
            "play" -> !result.optBoolean("needLogin") && !result.optBoolean("needBind") &&
                result.optString("url").isBlank() && (result.optJSONArray("resolutions")?.length() ?: 0) == 0
            "detail" -> (result.optJSONArray("episodes")?.length() ?: 0) == 0
            else -> result.length() == 0
        }
        else -> false
    }

    private fun sourceStage(method: String) = when (method) {
        "play" -> AnimeSourceStage.RESOLVE
        "search", "searchFiltered" -> AnimeSourceStage.SEARCH
        "danmu" -> AnimeSourceStage.METADATA
        else -> AnimeSourceStage.CATALOG
    }

    private fun serviceFailure(sourceId: String, method: String, status: Int?, cause: Exception?,
        retrySeconds: Long = 0L): AnimeSourceException? {
        val wait = (cause as? SourceException)?.takeIf { it.httpStatus == status }?.retryAfterSeconds ?: retrySeconds
        val message = when {
            method in DISCOVERY_METHODS && (status == 209 || status == 210) -> "来源需要额外确认，请先查看原站提示。"
            status == 401 -> "来源要求身份验证（HTTP 401），请检查来源访问条件。"
            status == 403 -> "来源拒绝访问（HTTP 403），请检查线路或来源权限。"
            status == 429 -> "来源暂时限制了请求（HTTP 429），请稍后再试。"
            status != null && status in 500..599 -> "来源服务暂时不可用（HTTP $status），请稍后再试。"
            method in DISCOVERY_METHODS && wait > 0L && (status == null || status == 408) -> "来源暂时不可用，请稍后再试。"
            else -> return null
        }
        val failure = AnimeSourceException(sourceId, sourceStage(method), message, status, wait)
        if (method !in DISCOVERY_METHODS) return failure
        return failure.readPause()?.failure(sourceId, failure.stage, monotonicTimeMillis()) ?: failure
    }

    private companion object {
        val RAW_BYTE_ENCODINGS = setOf("iso-8859-1", "iso8859-1", "latin-1", "latin1", "binary")
        val DISCOVERY_METHODS = setOf("search", "detail", "homeSections", "categories", "searchFiltered", "related")
        val METHODS = DISCOVERY_METHODS + setOf("config", "play", "danmu")
        fun argument(values: Array<Any?>): String = (values.singleOrNull() as? String)
            ?.also { require(it.length <= 2 * 1024 * 1024) }
            ?: throw IllegalArgumentException("来源宿主参数无效。")
    }
}

/** A successful fallback can return data, but an empty reply should preserve a prior access or service error. */
internal fun lanercResponseFailure(previous: Int?, status: Int): Int? {
    fun isServiceFailure(code: Int) = code == 401 || code == 403 || code == 429 || code in 500..599
    if (isServiceFailure(status)) return status
    if (previous != null && isServiceFailure(previous)) return previous
    return status.takeIf { it in 400..499 }
}
