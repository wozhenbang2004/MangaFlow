package dev.mangaflow.anime.sources

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.FormBody
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.MediaType.Companion.toMediaType
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.NetworkFailureKind
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody.Companion.toRequestBody
import dev.mangaflow.net.networkFailureKind
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.ConcurrentMap
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class AnimeSourceStage { SEARCH, CATALOG, RESOLVE, METADATA, TRACKING, AUTH }

open class AnimeSourceException(
    val sourceId: String,
    val stage: AnimeSourceStage,
    message: String,
    val httpStatus: Int? = null,
    val retryAfterSeconds: Long = 0,
    cause: Throwable? = null,
) : IllegalStateException(message, cause) {
    // A partial page may still be collecting in-flight rows after this response.
    internal val receivedAt = monotonicTimeMillis()
}

/** A confirmed challenge page can carry a normal HTTP 200. Do not invent a status for it. */
internal class AnimeVerificationRequired(sourceId: String, stage: AnimeSourceStage, message: String) :
    AnimeSourceException(sourceId, stage, message)

internal val AnimeSourceException.requiresAccessCheck: Boolean
    get() = this is AnimeVerificationRequired || httpStatus == 209 || httpStatus == 210 || httpStatus == 401 || httpStatus == 403

/** An HTTP date is relative to wall time once, when parsed. A subsequent clock
 * correction must neither lift an origin restriction nor strand a catalogue. */
internal class AnimeReadPause(val status: Int?, val until: Long) {
    fun failure(source: String, stage: AnimeSourceStage, now: Long): AnimeSourceException {
        val seconds = ((until - now + 999L) / 1_000L).coerceIn(1L, 86_400L)
        val reason = if (status == 429) "来源限制了请求频率" else "来源服务暂时繁忙"
        val code = status?.let { "（HTTP $it）" }.orEmpty()
        return AnimeSourceException(source, stage, "$reason$code，建议间隔 $seconds 秒再试。", status, seconds)
    }
}

internal fun AnimeSourceException.retryWindowMillis(): Long? {
    if (requiresAccessCheck) return null
    val seconds = retryAfterSeconds.takeIf { it > 0L } ?: when (httpStatus) {
        429 -> 60L
        503 -> 30L
        else -> return null
    }
    return seconds.coerceAtMost(86_400L) * 1_000L
}

internal fun AnimeSourceException.readPause(): AnimeReadPause? =
    retryWindowMillis()?.let { AnimeReadPause(httpStatus, receivedAt + it) }
        ?.takeIf { it.until > monotonicTimeMillis() }

internal data class AnimeHttpResponse(val url: HttpUrl, val code: Int, val text: String, val bytes: ByteArray = byteArrayOf())

/**
 * Uses the application's routed, cancellable Ktor transport. One operation keeps one route
 * across redirects, catalogue refreshes and stream extraction. Credentials never cross origins.
 * Successful 204 responses are deliberately supported for collection mutations.
 */
internal class AnimeHttp(
    val sourceId: String,
    val route: DownloadRouteSnapshot = DownloadRoutingStore.activeSourceSnapshot(sourceId, DownloadCategory.ANIME),
) : AutoCloseable {
    private val client = NetworkClient(route = route)

    suspend fun request(
        url: HttpUrl,
        stage: AnimeSourceStage,
        method: String = "GET",
        payload: JSONObject? = null,
        token: String? = null,
        referer: String? = null,
        allowNotFound: Boolean = false,
        sameOriginRedirects: Boolean = false,
        headers: Map<String, String> = emptyMap(),
        formPayload: Map<String, String>? = null,
    ): AnimeHttpResponse {
        // Public parser forms share the routed, cancellable request path. They cannot
        // carry account credentials, change the JSON contract or replay across redirects.
        require(formPayload == null || payload == null && token == null && method == "POST" && sameOriginRedirects) {
            "来源公开表单只能匿名提交到已确认的同站点接口。"
        }
        require(formPayload == null || formPayload.size in 1..16 &&
            formPayload.entries.sumOf { it.key.length + it.value.length } <= 32_768 &&
            formPayload.all { (name, value) -> name.matches(Regex("[A-Za-z0-9_]{1,64}")) &&
                value.none { it.code < 0x20 || it.code == 0x7f } }) { "来源公开表单格式无效。" }
        // Source signatures are scoped to one origin, including every followed redirect.
        require(headers.isEmpty() || sameOriginRedirects) { "来源协议请求头只能用于同站点接口。" }
        require(headers.size <= 32 && headers.keys.map { it.lowercase() }.distinct().size == headers.size)
        headers.forEach { (name, value) ->
            require(name.isNotEmpty() && name.length <= 128 && name.all { it.isLetterOrDigit() && it.code < 128 || it in "!#$%&'*+-.^_\u0060|~" })
            require(name.lowercase() !in RESERVED_HEADERS && value.length <= 8192 &&
                value.none { it.code < 0x20 && it != '\t' || it.code == 0x7f }) { "来源协议请求头无效。" }
        }
        val body = formPayload?.let { fields ->
            FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        } ?: payload?.toString()?.toRequestBody("application/json".toMediaType())
        var current = animePublicUrl(url.toString())
        val origin = "${current.scheme}://${current.host}:${current.port}"
        var remainingRedirects = 5
        while (true) {
            val pauseKey = "${current.scheme}://${current.host}:${current.port}"
            pauses[pauseKey]?.let { pause ->
                val now = monotonicTimeMillis()
                if (pause.until > now) throw pause.failure(sourceId, stage, now)
                pauses.remove(pauseKey, pause)
            }
            val request = Request.Builder().url(current)
                .header("User-Agent", if (sourceId == "anime-bangumi") API_USER_AGENT else USER_AGENT)
                .header("Accept", "application/json, text/html;q=0.9, */*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            referer?.let { request.header("Referer", animePublicUrl(it).toString()) }
            token?.let { request.header("Authorization", "Bearer $it") }
            if (method != "GET") request.header("Origin", "${current.scheme}://${current.host}")
            headers.forEach { (name, value) -> request.header(name, value) }
            request.method(method, body)
            val response = try {
                client.execute(request.build(), maximumBytes = 8L * 1024 * 1024)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: DownloadRouteException) {
                throw failure
            } catch (failure: Exception) {
                val kind = networkFailureKind(failure)
                val detail = when (kind) {
                    NetworkFailureKind.TRANSFER_TIMEOUT, NetworkFailureKind.REQUEST_TIMEOUT -> "读取来源数据超时，请稍后重试"
                    null -> "来源连接或数据读取未完成，请稍后重试"
                    else -> kind.message
                }
                throw AnimeSourceException(sourceId, stage, "$detail。", cause = failure)
            }
            if (response.code in setOf(301, 302, 303, 307, 308)) {
                if (method != "GET" || remainingRedirects-- <= 0)
                    throw AnimeSourceException(sourceId, stage, "来源重定向未完成，请重新获取链接。", response.code)
                val target = response.header("Location")?.let(current::resolve)
                    ?: throw AnimeSourceException(sourceId, stage, "来源返回了无效重定向。", response.code)
                current = animePublicUrl(target.toString())
                if ((token != null || sameOriginRedirects) && "${current.scheme}://${current.host}:${current.port}" != origin)
                    throw AnimeSourceException(sourceId, stage, "受限接口跳转到了其他站点，已停止请求。", response.code)
                continue
            }
            val retry = when (response.code) {
                429, 503 -> retryAfterMillis(response.header("Retry-After"), serverDate = response.header("Date")) ?: 60_000L
                408, 500, 502, 504 -> retryAfterMillis(response.header("Retry-After"), serverDate = response.header("Date"))
                else -> null
            }
            if (retry != null) {
                val now = monotonicTimeMillis()
                val incoming = AnimeReadPause(response.code, now + retry.coerceIn(1_000L, 86_400_000L))
                val pause = pauses.merge(pauseKey, incoming) { currentPause, next ->
                    if (currentPause.until >= next.until) currentPause else next
                }
                // Concurrent responses can extend the same origin's deadline. The
                // in-flight caller still needs the status of its own request.
                throw AnimeReadPause(response.code, pause.until).failure(sourceId, stage, now)
            }
            if (response.code == 404 && allowNotFound)
                return AnimeHttpResponse(current, response.code, response.text(), response.bytes)
            if (!response.isSuccessful || response.code in setOf(209, 210)) {
                val message = when (response.code) {
                    209, 210 -> "来源要求额外确认，请查看原站访问提示。"
                    401 -> if (token != null) "账号授权已失效，请重新连接账号。" else "来源要求登录后访问。"
                    403 -> "来源拒绝了请求，可能需要原站验证或当前线路不可用。"
                    404 -> "来源链接不存在，请刷新剧集或手动更正链接。"
                    else -> "来源请求失败（HTTP ${response.code}）。"
                }
                // A 403 may include a server hint. Keep its permission semantics:
                // pass the hint to the caller without scheduling a retry or applying
                // an origin-wide cooldown to an unrelated identity.
                val authWait = if (response.code == 403) retryAfterMillis(response.header("Retry-After"),
                    serverDate = response.header("Date"))?.let { (it + 999L) / 1_000L } else null
                throw AnimeSourceException(sourceId, stage, message, response.code, authWait ?: 0L)
            }
            return AnimeHttpResponse(current, response.code, response.text(), response.bytes)
        }
    }

    suspend fun json(
        url: HttpUrl,
        stage: AnimeSourceStage,
        method: String = "GET",
        payload: JSONObject? = null,
        token: String? = null,
        referer: String? = null,
        sameOriginRedirects: Boolean = false,
        headers: Map<String, String> = emptyMap(),
    ): JSONObject {
        val response = request(url, stage, method, payload, token, referer,
            sameOriginRedirects = sameOriginRedirects, headers = headers)
        return try { withContext(Dispatchers.Default) { JSONObject(response.text) } }
        catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            throw AnimeSourceException(sourceId, stage, "来源没有返回预期的数据，接口可能已变化或触发了访问验证。", cause = failure)
        }
    }

    override fun close() = client.close()

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
        const val API_USER_AGENT = "MangaFlow/1.0 (https://github.com/wozhenbang2004/MangaFlow)"
        private val pauses = ConcurrentMap<String, AnimeReadPause>()
        private val RESERVED_HEADERS = setOf(
            "host", "content-length", "transfer-encoding", "connection", "proxy-connection",
            "keep-alive", "upgrade", "te", "trailer", "proxy-authorization", "proxy-authenticate",
            "authorization", "cookie", "set-cookie", "origin", "referer",
        )
    }
}

/** Source pages, metadata and account/API requests keep their HTTPS-only contract. */
internal fun animePublicUrl(value: String): HttpUrl {
    val url = value.trim().toHttpUrlOrNull()
        ?: throw IllegalArgumentException("请输入完整的 HTTPS 来源链接。")
    require(url.isHttps && url.username.isEmpty() && url.password.isEmpty()) { "来源链接必须使用 HTTPS 且不能包含账号密码。" }
    val host = url.host.lowercase().removeSurrounding("[", "]").trimEnd('.')
    require(host.contains('.') && !host.endsWith(".local") && !host.endsWith(".localhost") &&
        !host.endsWith(".internal") && host != "localhost" && !host.contains(':')) { "不能使用本机或内网地址作为动漫来源。" }
    val ipv4 = host.split('.').map { it.toIntOrNull() }
    if (ipv4.size == 4 && ipv4.all { it != null }) {
        val a = ipv4[0]!!; val b = ipv4[1]!!
        require(ipv4.all { it!! in 0..255 } && a !in setOf(0, 10, 127) &&
            !(a == 169 && b == 254) && !(a == 192 && b == 168) &&
            !(a == 172 && b in 16..31) && !(a == 100 && b in 64..127) && a < 224) {
            "不能使用本机或内网地址作为动漫来源。"
        }
    }
    return url.newBuilder().fragment(null).build()
}

/**
 * A source-declared media/subtitle address may use HTTP. Preserve its scheme and signed
 * query; this does not grant HTTP access to source pages or account/API requests.
 * Transports must also validate resolved addresses and each redirect before connecting.
 */
internal fun animeMediaUrl(value: String): HttpUrl {
    val raw = value.trim()
    require(raw.length in 1..16_384 && raw.none { it.code <= 0x20 || it.code in 0x7f..0x9f }) {
        "媒体地址格式无效。"
    }
    val url = raw.toHttpUrlOrNull() ?: throw IllegalArgumentException("媒体地址必须使用 HTTP 或 HTTPS。")
    require(url.username.isEmpty() && url.password.isEmpty() &&
        '@' !in raw.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')) {
        "媒体地址不能包含账号密码。"
    }
    // Validate a copy only. Never upgrade, retry or return a different protocol.
    animePublicUrl(url.newBuilder().scheme("https").build().toString())
    val host = url.host.removeSurrounding("[", "]").trimEnd('.')
    require(listOf("local", "localhost", "internal", "test", "invalid", "example", "onion", "alt",
        "arpa", "example.com", "example.net", "example.org").none { host == it || host.endsWith(".$it") }) {
        "媒体地址必须指向公共网络。"
    }
    val parts = host.split('.')
    if (parts.last().all(Char::isDigit) || parts.last().startsWith("0x", true)) {
        val address = parts.map { it.toIntOrNull() }
        require(address.size == 4 && address.all { it != null && it in 0..255 } &&
            parts.indices.all { parts[it] == address[it].toString() }) { "媒体地址中的 IP 格式无效。" }
        val a = address[0]!!; val b = address[1]!!; val c = address[2]!!
        require(!(a == 192 && (b == 0 && c in setOf(0, 2) || b == 88 && c == 99)) &&
            !(a == 198 && (b in 18..19 || b == 51 && c == 100)) &&
            !(a == 203 && b == 0 && c == 113)) { "媒体地址必须指向公共网络。" }
    }
    return url.newBuilder().fragment(null).build()
}

internal fun animeAbsolute(base: String, value: String): String =
    animePublicUrl(animePublicUrl(base).resolve(value.trim())?.toString()
        ?: throw IllegalArgumentException("来源返回了无效链接。")).toString()

/** Resolve only a source's declared media value; HTML/API navigation uses animeAbsolute. */
internal fun animeMediaAbsolute(base: String, value: String): String =
    animeMediaUrl(animeMediaUrl(base).resolve(value.trim())?.toString()
        ?: throw IllegalArgumentException("来源返回了无效媒体链接。")).toString()

internal fun animeHash(value: String): String =
    sha256(value.encodeToByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)
internal fun JSONObject.text(vararg names: String): String =
    names.firstNotNullOfOrNull { optString(it).trim().takeIf(String::isNotEmpty) }.orEmpty()
internal fun JSONObject.positiveInt(key: String): Int? = optInt(key).takeIf { it > 0 }
internal fun JSONObject.finiteNumber(key: String): Double? = optDouble(key).takeIf { it.isFinite() }
internal fun JSONObject.requiredArray(key: String, sourceId: String, stage: AnimeSourceStage): JSONArray =
    optJSONArray(key) ?: throw AnimeSourceException(sourceId, stage, "来源的数据结构已变化，请稍后更新来源或切换线路。")
internal fun JSONObject.requiredObject(key: String, sourceId: String, stage: AnimeSourceStage): JSONObject =
    optJSONObject(key) ?: throw AnimeSourceException(sourceId, stage, "来源的数据结构已变化，请稍后更新来源或切换线路。")
internal fun animeRemoteId(value: String): String = value.trim().also {
    require(it.isNotEmpty() && it.length <= 256 && it.none { char -> char <= ' ' || char in "/?#\\" }) { "来源条目标识无效。" }
}
internal fun animeNumericId(value: String): Int = value.toIntOrNull()?.takeIf { it > 0 }
    ?: throw IllegalArgumentException("请选择正确的远端动漫条目 ID。")
