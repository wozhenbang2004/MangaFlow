package dev.mangaflow.update

import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.net.writeRelayBinding
import dev.mangaflow.net.readRelayBinding

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.NetworkResponse
import dev.mangaflow.net.NetworkFailureKind
import dev.mangaflow.net.networkFailureKind
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadProxyEndpoint
import dev.mangaflow.net.DownloadProxyType
import dev.mangaflow.net.checked
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.Request
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.platform.*
import dev.mangaflow.platform.storage.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal actual suspend fun UpdateManager.backgroundSchedule(): UpdateSchedule = UpdateSchedule.DISABLED
internal actual fun UpdateManager.openBackgroundSettings(): Boolean = false

/** Desktop installs verified native assets; iOS hands updates to its signed distribution channel. */
actual class UpdateManager private constructor(private val context: PlatformContext) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var activeClient: NetworkClient? = null
    private val prefs = preferences(context, "app_updates")
    private val root = StorageFile(cacheDirectory(context), "updates")
    private val previousInstallMessage = previousNativeUpdateResult(context)
    val hasPreviousInstallResult: Boolean get() = previousInstallMessage != null
    private val _state = MutableStateFlow(UpdateState(lastChecked = prefs.getLong("last_check", 0),
        message = previousInstallMessage ?: "检查 $APP_DISPLAY_NAME 的新版本"))
    actual val state: StateFlow<UpdateState> = _state.asStateFlow()
    actual val automatic: Boolean get() = prefs.getBoolean("automatic", true)
    private var job: Job? = null
    private var started = false
    private val foregroundCheck = ForegroundUpdateCheck(prefs.getLong("check_retry_at", 0L)) { deadline ->
        prefs.edit().putLong("check_retry_at", deadline).apply()
    }
    private var incrementalPlan: NativeIncrementalPlan? = null
    // A checkpoint only retains the user's intent. Always fetch a fresh
    // release manifest before authorizing a staged incremental payload.
    private var needsIncrementalPlan = false
    private var retainedRoute: DownloadRouteSnapshot? = null
    private val checkpoint = StorageFile(StorageFile(dataDirectory(context), "application-transfers"), "native-update.json")

    actual fun start() {
        if (started) return
        started = true
        job = scope.launch {
            val retained = try { withContext(Dispatchers.IO) { readCheckpoint() } }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) {
                    _state.value = _state.value.copy(phase = UpdatePhase.ERROR, message = "更新下载计划未能恢复，请重新检查更新")
                    job = null
                    // A broken local checkpoint cannot authorize a transfer or
                    // suppress the next normal discovery check indefinitely.
                    if (automatic && platformKind == PlatformKind.DESKTOP && updateCheckDue(_state.value.lastChecked))
                        check(false)
                    return@launch
                }
            if (retained != null) {
                retainedRoute = retained.route
                _state.value = _state.value.copy(phase = UpdatePhase.VERIFYING, message = "正在恢复更新任务…")
                val complete = try { withContext(Dispatchers.IO) { hasCompleteInstaller(retained.release) } }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { false }
                needsIncrementalPlan = !complete && retained.deltaBytes > 0L
                _state.value = UpdateState(if (complete) UpdatePhase.READY else UpdatePhase.AVAILABLE, retained.release,
                    downloaded = if (complete) retained.release.bytes else 0L,
                    total = if (needsIncrementalPlan) retained.deltaBytes else retained.release.bytes,
                    message = previousInstallMessage ?: if (complete) "安装包已下载，可继续安装"
                    else if (needsIncrementalPlan) "已保留增量文件，继续前需联网核对版本"
                    else "已恢复下载计划，继续时会重新下载未完成文件",
                    lastChecked = _state.value.lastChecked,
                    interruption = when {
                        complete -> null
                        retained.status == "paused" -> UpdateInterruption.PAUSED
                        retained.status == "failed" || retained.status == "completed" && !needsIncrementalPlan -> UpdateInterruption.FAILED
                        else -> null
                    })
                job = null
                val running = retained.status in setOf("queued", "running", "verifying")
                when {
                    needsIncrementalPlan && automatic && running -> resumeAfterCheck(retained.release, false)
                    needsIncrementalPlan && automatic -> check(false)
                    !complete && !needsIncrementalPlan && running -> download(retained.route)
                    automatic && (prefs.getLong("last_offered", 0L) > retained.release.versionCode ||
                        !complete && updateCheckDue(_state.value.lastChecked)) -> check(false)
                }
            } else {
                job = null
                val offered = prefs.getLong("last_offered", 0L)
                val newer = platformKind == PlatformKind.DESKTOP && offered > versionOrder(platformVersion(context))
                if (automatic && (newer || updateCheckDue(prefs.getLong("last_check", 0L)))) check(false)
            }
        }
    }

    actual fun onForeground() {
        if (platformKind == PlatformKind.DESKTOP && started && automatic &&
            foregroundCheck.due(_state.value)) check(false)
    }

    actual fun setAutomatic(enabled: Boolean) {
        prefs.edit().putBoolean("automatic", enabled).apply()
        if (enabled) check(false)
    }

    internal actual fun checkDelayMillis(forDownload: Boolean): Long =
        if (platformKind == PlatformKind.IOS || (forDownload && !needsIncrementalPlan)) 0L else foregroundCheck.remainingMillis()

    actual fun check(manual: Boolean, onComplete: (() -> Unit)?) {
        if ((!manual && !automatic) || checkDelayMillis(false) > 0L || job?.isCompleted == false) {
            onComplete?.invoke()
            return
        }
        if (platformKind == PlatformKind.IOS) {
            val channel = platformUpdateChannel(context)
            val opened = manual && channel != null && openPlatformUrl(context, channel)
            _state.value = UpdateState(
                phase = if (channel == null || (manual && !opened)) UpdatePhase.ERROR else UpdatePhase.IDLE,
                message = when {
                    channel == null -> "此 iOS 构建未配置签名分发渠道，请通过原安装渠道更新"
                    opened -> "已请求打开签名分发渠道"
                    manual -> "无法打开签名分发渠道"
                    else -> "通过原签名分发渠道更新"
                },
            )
            onComplete?.invoke()
            return
        }
        foregroundCheck.attempted()
        val before = _state.value
        _state.value = before.copy(phase = UpdatePhase.CHECKING, message = "正在检查新版本…")
        job = scope.launch {
            var taskClient: NetworkClient? = null
            val previousDelta = incrementalPlan
            val previousInstaller = before.release.takeIf { before.phase == UpdatePhase.READY && previousDelta == null }
            try {
                // An automatic continuation retains its original authorization.
                // An explicit retry follows the user's latest update route.
                val route = retainedRoute?.takeIf { needsIncrementalPlan && !manual }
                    ?: DownloadRoutingStore.get(context).snapshot(DownloadCategory.UPDATES)
                val client = NetworkClient(callTimeoutMillis = 20L * 60 * 1_000, route = route)
                taskClient = client
                activeClient = client
                var releaseMetadata = ""
                var latestWithoutInstaller: String? = null
                val release = withContext(Dispatchers.IO) {
                    val suffixes = releaseAssetSuffixes()
                    val latest = JSONObject(fetchReleaseMetadata(client, MANIFEST_URL))
                    val selected = windowsInstaller(latest, suffixes)?.let { latest to it } ?: run {
                        // Android publishes first; Windows assets may still be building for that tag.
                        latestWithoutInstaller = latest.optString("tag_name").takeIf {
                            it.matches(Regex("v[0-9]+[.][0-9]+[.][0-9]+"))
                        }
                        val recent = JSONArray(fetchReleaseMetadata(client,
                            "https://api.github.com/repos/$REPOSITORY/releases?per_page=8"))
                        (0 until recent.length()).asSequence().mapNotNull { recent.optJSONObject(it) }
                            .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
                            .mapNotNull { json -> windowsInstaller(json, suffixes)?.let { json to it } }
                            .maxByOrNull { (json, _) -> versionOrder(json.optString("tag_name").removePrefix("v")) }
                            ?: throw ReleaseCheckFailure("近期版本暂未提供 Windows 安装包，请稍后再检查")
                    }
                    val (json, asset) = selected
                    releaseMetadata = json.toString()
                    val version = json.optString("tag_name").removePrefix("v")
                    val code = versionOrder(version)
                    val notes = json.optString("body")
                    val commit = json.optString("target_commitish")
                    val digest = asset.optString("digest").removePrefix("sha256:").lowercase()
                    AppRelease(code, version, notes, checkedUrl(asset.optString("browser_download_url")),
                        digest, asset.optLong("size"), 0, commit)
                }
                foregroundCheck.succeeded()
                val installed = versionOrder(platformVersion(context))
                val pendingVersion = latestWithoutInstaller?.takeIf {
                    versionOrder(it.removePrefix("v")) > maxOf(installed, release.versionCode)
                }
                val known = before.release
                if (known != null && known.versionCode > installed && known.versionCode > release.versionCode) {
                    _state.value = before.copy(message = "发布页暂未同步，已保留 ${known.versionName} 的更新")
                    return@launch
                }
                val samePackage = known != null && known.versionCode == release.versionCode &&
                    known.sha256 == release.sha256 && known.bytes == release.bytes && known.url == release.url
                val now = wallTimeMillis()
                val next = when {
                    release.versionCode <= installed -> {
                        incrementalPlan = null
                        val message = when {
                            pendingVersion != null -> "$pendingVersion 暂无可用的 Windows 安装包 · 当前可下载 v${release.versionName}"
                            installed > release.versionCode -> "本机版本较新 · 当前可下载 v${release.versionName}"
                            else -> "已是最新 Windows 版本 · v${release.versionName}"
                        }
                        UpdateState(UpdatePhase.CURRENT, message = message, lastChecked = now)
                    }
                    withContext(Dispatchers.IO) { hasCompleteInstaller(release) } -> {
                        incrementalPlan = null
                        UpdateState(UpdatePhase.READY, release, downloaded = release.bytes, total = release.bytes,
                            message = "安装包已核对，可继续安装", lastChecked = now)
                    }
                    else -> {
                        var deltaUnavailable: String? = null
                        val delta = try {
                            planNativeIncrementalUpdate(context, release, releaseMetadata, route)
                        } catch (cancelled: CancellationException) { throw cancelled
                        } catch (failure: DownloadRouteException) { throw failure
                        } catch (failure: NativeTransferInterrupted) {
                            if (samePackage && (needsIncrementalPlan || previousDelta != null)) throw failure
                            deltaUnavailable = failure.message ?: "暂时无法获取增量清单"
                            null
                        } catch (_: Exception) { null }
                        if (delta == null && samePackage && before.phase == UpdatePhase.READY && previousDelta != null) {
                            // Metadata for the patch is temporarily unavailable. Keep the previous
                            // verified plan. The install handoff validates its files once more.
                            before.copy(release = release, message = "已保留原有增量更新，安装前将再次核对", lastChecked = now)
                        } else {
                            val ready = delta != null && delta.verifiedBytes == delta.bytes
                            val stopped = before.interruption.takeIf { samePackage && !ready }
                            incrementalPlan = delta
                            UpdateState(if (ready) UpdatePhase.READY else UpdatePhase.AVAILABLE, release,
                                downloaded = delta?.verifiedBytes ?: 0L, total = delta?.bytes ?: release.bytes,
                                message = when {
                                    ready -> "增量文件已核对，可继续安装"
                                    deltaUnavailable != null -> "$deltaUnavailable。可稍后重新检查或下载完整安装包"
                                    needsIncrementalPlan && samePackage && delta == null -> "此版本需下载完整安装包，点按下载继续"
                                    stopped == UpdateInterruption.PAUSED -> "更新下载已暂停，继续时将复用已核对的文件"
                                    stopped == UpdateInterruption.FAILED -> "上次下载未完成，点按重试"
                                    delta != null && delta.verifiedBytes > 0L -> "可复用已核对的文件，只下载剩余部分"
                                    delta != null -> "发现新版本 ${release.versionName} · 跨版本增量（只下载变动文件）"
                                    else -> "发现新版本 ${release.versionName}"
                                }, lastChecked = now, interruption = stopped)
                        }
                    }
                }
                prefs.edit().putLong("last_check", now).putLong("last_offered", release.versionCode).apply()
                if (!samePackage) retainedRoute = null
                else if (manual && needsIncrementalPlan) retainedRoute = route
                needsIncrementalPlan = false
                _state.value = if (pendingVersion != null && next.phase == UpdatePhase.AVAILABLE)
                    next.copy(message = "${next.message} · $pendingVersion 暂无 Windows 安装包")
                else next
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                incrementalPlan = previousDelta
                val complete = previousInstaller?.let { installer ->
                    try { withContext(Dispatchers.IO) { hasCompleteInstaller(installer) } }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { false }
                } == true
                _state.value = before.copy(phase = when {
                    complete || previousDelta != null && before.phase == UpdatePhase.READY -> UpdatePhase.READY
                    before.release != null -> UpdatePhase.AVAILABLE
                    else -> UpdatePhase.ERROR
                },
                    message = checkFailureMessage(failure))
            } finally {
                if (activeClient === taskClient) activeClient = null
                taskClient?.close()
                onComplete?.invoke()
            }
        }
    }

    private fun hasCompleteInstaller(release: AppRelease): Boolean {
        val suffix = releaseAssetSuffixes().firstOrNull { release.url.substringBefore('?').endsWith(it, true) } ?: return false
        val file = StorageFile(root, release.sha256 + suffix)
        return file.isFile && file.length() == release.bytes && sha256File(file.path) == release.sha256
    }

    private suspend fun fetchReleaseMetadata(client: NetworkClient, url: String): String {
        val response = client.execute(Request.Builder().url(url)
            .header("Accept", "application/vnd.github+json").header("User-Agent", "MangaFlow")
            .header("Cache-Control", "no-cache").build(),
            4L * 1024 * 1024)
        if (!response.isSuccessful) throw ReleaseCheckFailure(response.serviceError("GitHub 发布服务", foregroundCheck))
        return response.text()
    }

    private fun NetworkResponse.serviceError(service: String, check: ForegroundUpdateCheck? = null): String =
        updateServiceError(service, code, header("Retry-After"), header("X-RateLimit-Remaining"),
            header("X-RateLimit-Reset"), check, header("Date"))

    private fun windowsInstaller(release: JSONObject, suffixes: List<String>): JSONObject? {
        val tag = release.optString("tag_name")
        if (!tag.matches(Regex("v[0-9]+[.][0-9]+[.][0-9]+"))) return null
        val assets = release.optJSONArray("assets") ?: return null
        val candidates = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
        return suffixes.firstNotNullOfOrNull { suffix ->
            val name = "MangaFlow-${tag.removePrefix("v")}$suffix"
            candidates.firstOrNull { asset ->
                asset.optString("name") == name && asset.optLong("size") in 1..MAX_INSTALLER_BYTES &&
                    asset.optString("digest").matches(Regex("sha256:[a-fA-F0-9]{64}")) &&
                    asset.optString("browser_download_url") == "https://github.com/$REPOSITORY/releases/download/$tag/$name"
            }
        }
    }

    actual fun download() {
        if (needsIncrementalPlan) {
            val release = _state.value.release ?: return
            if (job?.isActive != true && _state.value.phase == UpdatePhase.AVAILABLE) resumeAfterCheck(release, true)
            return
        }
        val route = try { DownloadRoutingStore.get(context).snapshot(DownloadCategory.UPDATES) }
        catch (failure: DownloadRouteException) { fail(failure.message ?: "下载线路不可用"); return }
        download(route)
    }

    private fun resumeAfterCheck(expected: AppRelease, manual: Boolean) {
        check(manual = manual) {
            // Run after the check job releases ownership. Do not convert consent
            // for a small patch to consent for a full installer or another tag.
            scope.launch {
                val offer = _state.value
                val route = retainedRoute ?: return@launch
                val fresh = offer.release ?: return@launch
                if ((manual || automatic) && !needsIncrementalPlan && incrementalPlan != null &&
                    offer.phase == UpdatePhase.AVAILABLE && fresh.sha256 == expected.sha256 &&
                    fresh.versionCode == expected.versionCode && fresh.url == expected.url && fresh.bytes == expected.bytes)
                    download(route)
            }
        }
    }

    private fun download(route: DownloadRouteSnapshot) {
        val release = _state.value.release ?: return
        if (job?.isCompleted == false || _state.value.phase != UpdatePhase.AVAILABLE) return
        if (platformKind == PlatformKind.IOS) { install(context); return }
        val delta = incrementalPlan
        if (delta != null) {
            _state.value = _state.value.copy(phase = UpdatePhase.DOWNLOADING, downloaded = delta.verifiedBytes,
                interruption = null, total = delta.bytes, message = "正在下载变动文件…")
            job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    withContext(Dispatchers.IO) { writeCheckpoint(release, route, "running", delta.bytes) }
                    retainedRoute = route
                    downloadNativeIncrementalUpdate(context, delta, route) { received, total ->
                        _state.value = _state.value.copy(downloaded = received, total = total)
                    }
                    withContext(Dispatchers.IO) { writeCheckpoint(release, route, "completed", delta.bytes) }
                    _state.value = _state.value.copy(phase = UpdatePhase.READY, downloaded = delta.bytes,
                        total = delta.bytes, message = "增量更新已就绪")
                } catch (failure: Exception) {
                    // Native I/O can fail concurrently with cancellation. Preserve a
                    // user's pause even when the driver reports an ordinary exception.
                    val paused = failure is CancellationException || !currentCoroutineContext().isActive
                    val keepPlan = paused || failure is DownloadRouteException || failure is NativeTransferInterrupted
                    saveInterruption(release, route, paused, if (keepPlan) delta.bytes else 0L)
                    when {
                        paused -> {
                            _state.value = _state.value.copy(phase = UpdatePhase.AVAILABLE, interruption = UpdateInterruption.PAUSED,
                                message = "已暂停，继续时会核对并复用完整文件")
                            if (failure is CancellationException) throw failure
                        }
                        keepPlan -> fail(failure.message ?: "增量传输中断，请重试")
                        else -> {
                            incrementalPlan = null
                            _state.value = _state.value.copy(phase = UpdatePhase.AVAILABLE,
                                downloaded = 0L, total = release.bytes, interruption = null,
                                message = "增量更新不可用，点按下载完整安装包")
                        }
                    }
                }
            }
            return
        }
        _state.value = _state.value.copy(phase = UpdatePhase.DOWNLOADING, downloaded = 0,
            interruption = null, total = release.bytes, message = "正在下载安装包…")
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var taskClient: NetworkClient? = null
            val suffix = releaseAssetSuffixes().firstOrNull { release.url.substringBefore('?').endsWith(it, true) }
                ?: return@launch fail("安装包类型与当前系统不匹配")
            val target = StorageFile(root, release.sha256 + suffix)
            val incoming = StorageFile(target.path + ".part")
            try {
                val client = NetworkClient(callTimeoutMillis = 20L * 60 * 1_000, route = route, acceptCompression = false)
                taskClient = client
                activeClient = client
                withContext(Dispatchers.IO) {
                    if (!root.isDirectory && !root.mkdirs()) throw InstallerFailure("无法创建更新目录")
                    writeCheckpoint(release, route, "running")
                    retainedRoute = route
                    if (target.isFile && target.length() == release.bytes && sha256File(target.path) == release.sha256) {
                        writeCheckpoint(release, route, "completed")
                        return@withContext
                    }
                    // Without a trustworthy retained response validator, never append a partial installer.
                    // The user intent/route survives; incomplete bytes are explicitly restarted.
                    incoming.outputStream().use { output ->
                        withTimeoutOrNull(20L * 60 * 1000) {
                            downloadInstaller(release, client) { bytes, size -> output.write(bytes, 0, size) }
                        } ?: throw InstallerFailure("下载安装包超时")
                    }
                    writeCheckpoint(release, route, "verifying")
                    _state.value = _state.value.copy(phase = UpdatePhase.VERIFYING, message = "正在核对安装包…")
                    if (incoming.length() != release.bytes || sha256File(incoming.path) != release.sha256) {
                        throw InstallerFailure("安装包校验不一致")
                    }
                    if (!incoming.renameTo(target)) throw InstallerFailure("无法保存安装包")
                    writeCheckpoint(release, route, "completed")
                }
                _state.value = _state.value.copy(phase = UpdatePhase.READY, downloaded = release.bytes,
                    total = release.bytes, message = "安装包已下载")
            } catch (failure: Exception) {
                val paused = failure is CancellationException || !currentCoroutineContext().isActive
                saveInterruption(release, route, paused, 0L)
                if (paused) {
                    _state.value = _state.value.copy(phase = UpdatePhase.AVAILABLE, interruption = UpdateInterruption.PAUSED,
                        message = "下载已暂停，继续时会重新下载未完成文件")
                    if (failure is CancellationException) throw failure
                } else fail(installerFailureMessage(failure) + "。重试将重新下载未完成的安装包")
            } finally {
                if (activeClient === taskClient) activeClient = null
                taskClient?.close()
            }
        }
    }

    actual fun cancelDownload() {
        if (_state.value.phase == UpdatePhase.DOWNLOADING) { job?.cancel(); activeClient?.cancelAll() }
    }

    // Avoid dispatching back to a cancelled caller until the pause receipt is
    // durable. The caller can then publish a non-busy state on Main.
    private suspend fun saveInterruption(release: AppRelease, route: DownloadRouteSnapshot,
                                         paused: Boolean, deltaBytes: Long) {
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                runCatching { writeCheckpoint(release, route, if (paused) "paused" else "failed", deltaBytes) }
                    .onFailure { checkpoint.delete() }
            }
        }
    }

    actual fun install(context: PlatformContext) {
        val release = _state.value.release ?: return
        if (platformKind == PlatformKind.IOS) {
            _state.value = _state.value.copy(message = if (openPlatformUrl(context, release.url))
                "请通过已签名的分发渠道完成更新" else "无法打开分发页面")
            return
        }
        if (_state.value.phase != UpdatePhase.READY || job?.isActive == true) return
        _state.value = _state.value.copy(phase = UpdatePhase.VERIFYING, message = "正在保存并准备安装…")
        job = scope.launch {
            try {
                val delta = incrementalPlan
                val launched = withContext(Dispatchers.IO) {
                    if (delta != null) {
                        installNativeIncrementalUpdate(context, delta)
                    } else {
                        val suffix = releaseAssetSuffixes().firstOrNull { release.url.substringBefore('?').endsWith(it, true) }
                            ?: error("安装包类型不匹配")
                        val file = StorageFile(root, release.sha256 + suffix)
                        require(file.length() == release.bytes && sha256File(file.path) == release.sha256) { "安装包校验失败，请重新下载" }
                        openDownloadedInstaller(context, file.path)
                    }
                }
                _state.value = if (launched) {
                    _state.value.copy(message = "正在保存并关闭应用，随后安装更新")
                } else {
                    _state.value.copy(phase = UpdatePhase.READY, message = "安装助手未能启动。请重试，或从发布页手动安装。")
                }
            } catch (failure: Exception) { fail(failure.message ?: "无法继续安装") }
        }
    }

    private data class RetainedUpdate(val release: AppRelease, val route: DownloadRouteSnapshot,
                                      val status: String, val deltaBytes: Long)

    private fun writeCheckpoint(release: AppRelease, route: DownloadRouteSnapshot, status: String, deltaBytes: Long = 0L) {
        kotlin.check(checkpoint.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        val proxy = route.proxy
        val json = JSONObject().put("schema", 1).put("status", status)
            .put("deltaBytes", deltaBytes)
            .put("code", release.versionCode).put("version", release.versionName).put("notes", release.notes.take(6000))
            .put("url", release.url).put("sha256", release.sha256).put("bytes", release.bytes)
            .put("sourceCommit", release.sourceCommit).put("route", route.mode.name)
        route.writeRelayBinding(json)
        if (proxy != null) json.put("proxy", JSONObject().put("host", proxy.host).put("port", proxy.port).put("type", proxy.type.name))
        val atomic = StorageAtomicFile(checkpoint)
        val output = atomic.startWrite()
        try { output.write(json.toString().encodeToByteArray()); atomic.finishWrite(output) }
        catch (failure: Exception) { atomic.failWrite(output); throw failure }
    }

    private fun readCheckpoint(): RetainedUpdate? {
        if (platformKind == PlatformKind.IOS || !checkpoint.isFile) return null
        require(checkpoint.length() in 1..65_536L) { "更新任务记录无效" }
        val json = JSONObject(checkpoint.readText())
        require(json.getInt("schema") == 1)
        val version = json.getString("version")
        val code = json.getLong("code")
        require(version.length in 1..80 && code == versionOrder(version))
        if (code <= versionOrder(platformVersion(context))) { checkpoint.delete(); return null }
        val hash = json.getString("sha256")
        val bytes = json.getLong("bytes")
        require(hash.matches(Regex("[a-f0-9]{64}")) && bytes in 1..MAX_INSTALLER_BYTES)
        val url = checkedUrl(json.getString("url"))
        require(version.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+")) && releaseAssetSuffixes().any {
            url == "https://github.com/$REPOSITORY/releases/download/v$version/MangaFlow-$version$it"
        })
        val deltaBytes = json.optLong("deltaBytes", 0L)
        require(deltaBytes in 0L until bytes)
        val proxy = json.optJSONObject("proxy")?.let {
            DownloadProxyEndpoint(it.getString("host"), it.getInt("port"), DownloadProxyType.valueOf(it.getString("type")))
        }
        val route = DownloadRouteSnapshot(DownloadRouteMode.valueOf(json.getString("route")), proxy, readRelayBinding(json)).checked()
        val status = json.getString("status")
        require(status in setOf("queued", "running", "verifying", "paused", "failed", "completed"))
        return RetainedUpdate(AppRelease(code, version, json.optString("notes"), url, hash, bytes, 0,
            json.optString("sourceCommit")), route, status, deltaBytes)
    }

    private fun fail(message: String) {
        _state.value = _state.value.copy(phase = if (_state.value.release == null) UpdatePhase.ERROR else UpdatePhase.AVAILABLE,
            interruption = UpdateInterruption.FAILED, message = message)
    }

    private class ReleaseCheckFailure(val reason: String) : Exception(reason)

    // URLs in Ktor, JSON and filesystem exceptions can include signed asset links or user paths.
    private fun checkFailureMessage(failure: Exception): String = when (failure) {
        is ReleaseCheckFailure -> failure.reason
        is DownloadRouteException, is NativeTransferInterrupted -> failure.message ?: "无法检查更新"
        else -> when (networkFailureKind(failure)) {
            NetworkFailureKind.NO_NETWORK -> "设备离线，联网后可重新检查"
            NetworkFailureKind.TLS -> "无法安全连接更新服务"
            NetworkFailureKind.DNS, NetworkFailureKind.CONNECTION -> "无法连接更新服务，请检查更新下载线路"
            NetworkFailureKind.REQUEST_TIMEOUT, NetworkFailureKind.TRANSFER_TIMEOUT,
            NetworkFailureKind.CONNECT_TIMEOUT, NetworkFailureKind.RESPONSE_TIMEOUT -> "检查更新超时，请稍后重试"
            null -> "未能核对发布信息，请稍后重试或查看发布记录"
        }
    }

    private class InstallerFailure(val reason: String) : Exception(reason)

    private fun installerFailureMessage(failure: Exception): String = when (failure) {
        is InstallerFailure -> failure.reason
        is DownloadRouteException -> failure.message ?: "更新下载线路不可用"
        else -> when (networkFailureKind(failure)) {
            NetworkFailureKind.NO_NETWORK -> "设备当前没有可用网络"
            NetworkFailureKind.TLS -> "无法安全连接安装包服务"
            NetworkFailureKind.DNS, NetworkFailureKind.CONNECTION -> "无法连接安装包服务，请检查更新下载线路"
            NetworkFailureKind.REQUEST_TIMEOUT, NetworkFailureKind.TRANSFER_TIMEOUT,
            NetworkFailureKind.CONNECT_TIMEOUT, NetworkFailureKind.RESPONSE_TIMEOUT -> "下载安装包超时"
            null -> "无法下载安装包，请检查网络和剩余存储空间"
        }
    }

    // A HEAD request can be rejected, or can resolve to an expiring URL bound to another method.
    // Stream the GET itself and reject redirect and error bodies before writing any installer data.
    private suspend fun downloadInstaller(
        release: AppRelease, client: NetworkClient, write: (ByteArray, Int) -> Unit,
    ) {
        var url = checkedUrl(release.url)
        var received = 0L
        var reportedAt = monotonicTimeMillis()
        repeat(6) {
            val request = Request.Builder().url(url).header("User-Agent", "MangaFlow")
                .header("Cache-Control", "no-cache").header("Accept-Encoding", "identity").build()
            val response = client.downloadWithHeaders(request, release.bytes, onResponse = { headers ->
                headers.code == 200 && headers.header("Content-Range") == null &&
                    (headers.header("Content-Length")?.let { it.toLongOrNull() == release.bytes } ?: true) &&
                    (headers.header("Content-Encoding")?.let { it.equals("identity", true) } ?: true)
            }, onChunk = { buffer, count ->
                write(buffer, count)
                received += count
                val now = monotonicTimeMillis()
                if (received == release.bytes || now - reportedAt >= 120L) {
                    reportedAt = now
                    _state.value = _state.value.copy(downloaded = received, total = release.bytes)
                }
            })
            if (response.code == 200) {
                if (received != release.bytes) throw InstallerFailure("安装包长度或编码与发布信息不符，请重新检查更新")
                return
            }
            if (response.code !in setOf(301, 302, 303, 307, 308)) {
                throw InstallerFailure(response.serviceError("GitHub 安装包服务"))
            }
            val next = response.header("Location") ?: throw InstallerFailure("发布服务未提供下载地址")
            url = try {
                checkedUrl(requireNotNull(url.toHttpUrl().resolve(next)).toString())
            } catch (_: IllegalArgumentException) {
                throw InstallerFailure("发布服务返回的下载地址无效")
            }
        }
        throw InstallerFailure("发布服务重定向过多")
    }

    actual companion object {
        actual const val REPOSITORY = "wozhenbang2004/MangaFlow"
        actual const val MANIFEST_URL = "https://api.github.com/repos/$REPOSITORY/releases/latest"
        private const val MAX_INSTALLER_BYTES = 2L * 1024 * 1024 * 1024
        private val instances = ConcurrentMap<PlatformContext, UpdateManager>()
        actual fun get(context: PlatformContext): UpdateManager = instances.computeIfAbsent(applicationContext(context)) { UpdateManager(it) }
        private fun checkedUrl(value: String): String {
            val url = value.toHttpUrl()
            require(url.scheme == "https" && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
                url.fragment == null && url.host in setOf("github.com", "api.github.com", "release-assets.githubusercontent.com",
                "objects.githubusercontent.com", "github-releases.githubusercontent.com")) { "发布服务返回了非官方的下载地址" }
            return url.toString()
        }
        private fun versionOrder(value: String): Long = (value.substringBefore('-').split('.') + listOf("0", "0", "0")).take(3)
            .fold(0L) { total, part -> total * 1_000_000 + (part.toLongOrNull() ?: 0).coerceIn(0, 999_999) }
    }
}
