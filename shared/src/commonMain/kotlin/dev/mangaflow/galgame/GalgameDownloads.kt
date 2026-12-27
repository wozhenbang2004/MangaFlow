package dev.mangaflow.galgame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.storage.preferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal const val ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX = "android-gal-runtime/"
private const val RETIRED_GAL_RECEIPT_PREFIX = "legacy-gal-receipt/"

internal data class GalDirectDownload(
    val label: String,
    val url: String,
    val fileName: String,
    val platform: GalDownloadPlatform,
    val sha256: String? = null,
    val keyHint: String? = null,
    val archivePassword: String? = null,
    val webSession: GalWebsiteDownloadSession? = null,
) {
    val key: String get() = keyHint ?: url.substringBefore('?')
    val availableHere: Boolean get() = platform.canDownloadGalFile(fileName) &&
        (key.startsWith(ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX) || platform.acceptsGalResourceName(fileName) &&
            url.toHttpUrlOrNull()?.let(platform::acceptsGalArtifactUrl) == true)

    fun isUsable(): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return availableHere && parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty() &&
            fileName.length in 1..160 && fileName.none { it.isISOControl() || it in "\\/:*?\"<>|" } &&
            (sha256 == null || sha256.length == 64 && sha256.all { it.lowercaseChar() in "0123456789abcdef" })
    }
}

internal const val GAL_PACKAGE_LIMIT = 64L * 1024 * 1024 * 1024

internal data class GalDownloadedFile(
    val location: String, val fileName: String, val nativeId: Long? = null,
    val bytes: Long? = null, val sha256: String? = null, val sourceChecked: Boolean = false,
)

internal val GalDownloadedFile.isArchive: Boolean
    get() = fileName.substringAfterLast('.', "").lowercase() in setOf("zip", "7z", "rar")

internal data class GalPreparedPackage(val folder: GalFolder, val installedRoot: String)

internal expect suspend fun prepareGalDownloadedArchive(
    context: PlatformContext,
    file: GalDownloadedFile,
    password: String?,
    destinationUri: String?,
    onVerified: suspend () -> Unit,
    onProgress: (Long) -> Unit,
): GalPreparedPackage

internal expect suspend fun discardGalPreparedArchive(context: PlatformContext, installedRoot: String, destinationUri: String?)

private const val UNAVAILABLE_FILE = "暂时无法读取文件，请检查存储设备或访问权限。"
private const val CHANGED_FILE = "文件未通过校验，已停止使用。请核对原文件和读取权限，或移除记录后重新下载。"
internal class GalPackageChanged : IllegalStateException(CHANGED_FILE)
internal class GalPackageUnavailable : IllegalStateException(UNAVAILABLE_FILE)

internal enum class GalDownloadPhase { WAITING, TRANSFERRING, PREPARING, READY, FAILED }
internal class GalTransferProgress {
    // Byte samples belong to a single transfer phase. Do not re-index the queue, re-check
    // platform eligibility or update unrelated version cards on each network read.
    var received by mutableLongStateOf(0L)
        private set
    var total by mutableStateOf<Long?>(null)
        private set

    fun report(bytes: Long, expected: Long? = null) {
        received = bytes.coerceAtLeast(0L)
        total = expected?.takeIf { it > 0 }
    }
}

internal data class GalDownloadState(
    val phase: GalDownloadPhase,
    val file: GalDownloadedFile? = null,
    val message: String? = null,
    val installedGameId: String? = null,
    val label: String? = null,
    val work: GalOnlineGame? = null,
    val platform: GalDownloadPlatform? = null,
    val fileIssue: String? = null,
    val originalReceipt: String? = null,
    val cancelling: Boolean = false,
    val registering: Boolean = false,
    val progress: GalTransferProgress = GalTransferProgress(),
    val fileBytes: Long? = null,
    val connectionIssue: Boolean = false,
    val verifying: Boolean = false,
    val interruptedAtRestart: Boolean = false,
    val requestedDigest: String? = null,
    val installedBinding: String? = null,
    val held: Boolean = false,
    val retryWindow: GalRetryWindow? = null,
) {
    val received: Long get() = progress.received
    val total: Long? get() = progress.total
    val interrupted: Boolean get() = phase == GalDownloadPhase.FAILED && received > 0L

    val filePlatform: GalDownloadPlatform? get() = platform ?: file?.fileName?.let(::galNamedResourcePlatform)

    fun installedEntry(byId: Map<String, GalGame>): GalGame? {
        val game = installedGameId?.let(byId::get) ?: return null
        if (game.hidden || work != null && game.hasOnlineIdConflict(work)) return null
        return game.takeIf {
            if (installedBinding != null) it.galDownloadBinding() == installedBinding
            else work != null && it.isSameProviderWork(work)
        }
    }

    fun isForCurrentDevice(key: String): Boolean {
        val target = filePlatform ?: return false
        if (target != currentGalDownloadPlatform) return false
        return file?.let {
            target.canDownloadGalFile(it.fileName) && (key.startsWith(ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX) ||
                target.acceptsGalResourceName(it.fileName))
        } ?: true
    }
}

// Apply the server's wait to every step of a package transfer, including a CDN
// redirect. Keep only the origin in process and never persist it in a receipt.
private val galPackageLimits = GalReadLimits<String>()

internal fun checkGalPackageRequest(host: String, port: Int) {
    galPackageLimits.check("$host:$port")
}

internal fun checkGalPackageResponse(host: String, port: Int, status: Int, retryAfter: String?, serverDate: String?) {
    if (status == 200) return
    val failure = galHttpFailure(status, retryAfter, serverDate)
    val wait = galPackageLimits.record("$host:$port", failure.window)
    throw GalHttpFailure(status, wait)
}

// Ktor and platform exceptions can include a signed address, local path or session data.
// Classify known failures without rendering or keeping raw transport messages.
private fun transferIssue(failure: Exception, offline: Boolean): Pair<String, Boolean> {
    val text = failure.message.orEmpty()
    val status = failure.galStatus()
    return when {
        "SHA-256" in text -> "游戏包校验失败，请核对发布来源与版本后重新下载。" to false
        "剩余空间" in text || "ENOSPC" in text -> "下载目录剩余空间不足，请清理后重试。" to false
        "64 GiB" in text || "下载上限" in text -> "游戏包长度无效或超过 64 GiB 下载上限。" to false
        "网页" in text -> "返回了网页，请从原发布页重新选择游戏包直链。" to false
        "加密连接" in text -> "无法验证下载服务器的加密连接，请核对来源。" to false
        status == 401 -> "下载需要授权（HTTP 401），请返回原站核对登录状态。" to false
        status == 403 -> "下载被拒（HTTP 403），请在原站核对权限或更新下载链接。" to false
        status == 429 || status == 503 || status == 407 || status == 408 || status == 504 ->
            galSourceFailure(failure) to false
        status != null -> "来源未提供完整文件（HTTP $status），请稍后重试。" to false
        "不完整" in text || "未接收到完整" in text -> "未收到完整游戏包，请重新下载。" to true
        failure is CancellationException -> "下载超时，请检查连接后重新下载。" to true
        offline || failure.galConnectionFailure() ->
            (failure.galNetworkHint() ?: "下载连接中断，请检查网络后重新下载。") to true
        else -> "下载未完成，请检查来源、设备平台和存储空间后重试。" to false
    }
}

internal expect suspend fun downloadGalPackage(
    context: PlatformContext,
    item: GalDirectDownload,
    onPublished: (GalDownloadedFile) -> Unit,
    onProgress: suspend (received: Long, total: Long?) -> Unit,
): GalDownloadedFile

internal expect fun openGalDownloadedFile(context: PlatformContext, file: GalDownloadedFile): Boolean
// A readable descriptor may have no length. Keep that case distinct from an unavailable file.
internal data class GalPackageInfo(val bytes: Long?, val sha256: String? = null)

internal expect suspend fun inspectGalDownloadedFile(
    context: PlatformContext, file: GalDownloadedFile, verifyContent: Boolean = false,
): GalPackageInfo?

internal fun GalDownloadedFile.issue(info: GalPackageInfo?, verified: Boolean): String? = when {
    info == null -> UNAVAILABLE_FILE
    bytes != null && info.bytes != null && bytes != info.bytes -> CHANGED_FILE
    verified && sha256 != null && !sha256.equals(info.sha256, ignoreCase = true) -> CHANGED_FILE
    else -> null
}

private fun preparationIssue(failure: Exception): String {
    val reason = failure.message.orEmpty()
    return when {
        "密码" in reason || reason.contains("password", ignoreCase = true) -> "请核对解压密码和压缩包完整性。"
        "磁盘" in reason || "空间" in reason || "ENOSPC" in reason -> "请腾出安装空间或更换安装位置。"
        "游戏入口" in reason || "启动文件" in reason -> "没有找到适合当前设备的游戏入口，请核对下载版本。"
        "游戏库" in reason || "入库" in reason -> "未能加入游戏库，请先核对库内记录和存储空间。"
        "链接" in reason || "不安全" in reason -> "压缩包包含不安全的文件或路径，已停止解压。"
        else -> "未能解压入库。请核对压缩格式、解压密码和安装位置后重试。"
    }
}

/** Lives with the game library, so changing tabs does not cancel the downloads the user started. */
internal class GalDownloadCenter(context: PlatformContext) {
    private val application = applicationContext(context)
    private val prefs by lazy { preferences(application, "galgame_download_receipts_v1") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val disk = Mutex()
    private val permits = Semaphore(2)
    private val held = MutableStateFlow(emptySet<String>())
    private val preparation = Semaphore(1)
    private val jobs = mutableMapOf<String, Job>()
    private var opening by mutableStateOf(emptySet<String>())
    var restored by mutableStateOf(false)
        private set
    var restoreFailed by mutableStateOf(false)
        private set
    var saveFailed by mutableStateOf(false)
        private set

    var states by mutableStateOf<Map<String, GalDownloadState>>(emptyMap())
        private set

    fun gameState(key: String): GalDownloadState? = states[key]?.takeIf { isGameState(key, it) }

    fun gameStates(): Map<String, GalDownloadState> = states.filter { (key, state) -> isGameState(key, state) }

    private fun isGameState(key: String, state: GalDownloadState): Boolean =
        !key.startsWith(ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX) && !key.startsWith(RETIRED_GAL_RECEIPT_PREFIX) &&
            state.isForCurrentDevice(key)

    suspend fun restore() = disk.withLock {
        if (restored) return@withLock
        restoreFailed = false
        try {
            states = readReceipts()
            restored = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A temporarily unreadable receipt file must never be replaced with an empty one.
            restoreFailed = true
        }
    }

    // Keep parsing and the file availability checks off Main even for large libraries.
    private suspend fun readReceipts(): Map<String, GalDownloadState> = withContext(Dispatchers.IO) {
        val receipt = JSONArray(prefs.getString("files", "[]") ?: "[]")
        val valid = mutableMapOf<String, GalDownloadState>()
        for (index in 0 until receipt.length()) {
            ensureActive()
            val row = receipt.getJSONObject(index)
            val key = galWebReceiptKey(row.getString("key"))
            val digest = row.optString("packageSha256").takeIf { row.has("packageSha256") }
            val fixed = galPinnedDownload(key)?.sha256
            val file = GalDownloadedFile(row.getString("location"), row.getString("name"),
                row.optLong("nativeId").takeIf { it > 0 }, bytes = row.optLong("packageBytes").takeIf { it in 1L..GAL_PACKAGE_LIMIT },
                sha256 = digest ?: fixed, sourceChecked = row.optBoolean("sourceChecked") || digest == null && fixed != null)
            require(key.isNotBlank() && key !in valid && file.location.isNotBlank() && file.fileName.isNotBlank())
            val info = inspectGalDownloadedFile(application, file)
            val work = row.optJSONObject("work")?.galReceiptWork()
            val issue = if (row.optBoolean("contentChanged")) CHANGED_FILE else file.issue(info, verified = false)
            valid[key] = GalDownloadState(GalDownloadPhase.READY, file = file,
                fileIssue = issue, fileBytes = info?.bytes.takeIf { issue == null },
                originalReceipt = row.toString(),
                message = if (file.isArchive && row.optBoolean("preparePending"))
                    "已保留下载包，尚未确认解压入库完成。请先核对游戏库。" else null,
                installedGameId = row.optString("game").takeIf(String::isNotBlank),
                installedBinding = row.optString("installedBinding").takeIf(String::isNotBlank),
                label = row.optString("label").take(180).takeIf(String::isNotBlank), work = work,
                platform = GalDownloadPlatform.entries.firstOrNull { it.name == row.optString("platform") })
        }
        ensureActive()
        readGalDownloadRequests(prefs.getString("requests"), valid)
        valid
    }

    fun start(item: GalDirectDownload, onFinished: suspend () -> Unit) =
        enqueue(item, null, null, { true }, onFinished)

    fun startGame(item: GalDirectDownload, work: GalOnlineGame?, allowed: () -> Boolean = { true },
        register: suspend (GalPreparedPackage) -> GalGame) =
        enqueue(item, work?.copy(directFiles = emptyList()), register, allowed, {})

    private fun enqueue(
        item: GalDirectDownload,
        work: GalOnlineGame?,
        register: (suspend (GalPreparedPackage) -> GalGame)?,
        allowed: () -> Boolean,
        onFinished: suspend () -> Unit,
    ) {
        val key = item.key
        if (!item.isUsable() || key in jobs || key in opening || !allowed()) return
        if (states[key]?.retryWindow?.active == true) return
        fun recordFailure(failure: Exception) {
            val current = states[key]
            if (current?.file != null || current?.phase == GalDownloadPhase.READY) return
            val (message, network) = transferIssue(failure, galOffline(application))
            val sample = current?.takeIf { it.phase == GalDownloadPhase.TRANSFERRING }?.progress
            set(key, GalDownloadState(GalDownloadPhase.FAILED, message = message, label = item.label,
                work = work, platform = item.platform, progress = sample ?: GalTransferProgress(), connectionIssue = network,
                retryWindow = failure.galRetryWindow()))
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var recorded = false
            try {
                restore()
                if (!restored) {
                    set(key, GalDownloadState(GalDownloadPhase.FAILED, label = item.label, work = work,
                        platform = item.platform, message = "下载记录读取失败，请重试。"))
                    return@launch
                }
                val existing = states[key]
                val existingFile = existing?.file
                if (existing != null && existingFile != null) {
                    if (existing.isForCurrentDevice(key)) {
                        if (existing.fileIssue != null) return@launch
                        if (work != null && existing.work != null && existing.work.stageId == work.stageId &&
                            existing.work.sameGalWork(work) && item.webSession == null &&
                            (item.sha256 == null || item.sha256.equals(existingFile.sha256, ignoreCase = true)) &&
                            register != null && existingFile.isArchive && existing.installedGameId == null) {
                            unpack(key, existingFile, item.archivePassword, register)
                        }
                        return@launch
                    }
                    val base = "$RETIRED_GAL_RECEIPT_PREFIX${existing.filePlatform?.name ?: "unknown"}/$key"
                    val retained = generateSequence(base) { "$it/previous" }.first { it !in states }
                    states = states - key + (retained to existing)
                }
                // A fresh request owns its own progress and origin. Website downloads must not
                // inherit the artwork or recovery target of an older failed transfer.
                states = (states - galInterruptedKey(key)) + (key to GalDownloadState(GalDownloadPhase.WAITING,
                    label = item.label, work = work, platform = item.platform, requestedDigest = item.sha256))
                recorded = true
                storeReceipts()
                currentCoroutineContext().ensureActive()
                awaitTransferSlot(key)
                val file = try {
                    if (!allowed()) {
                        set(key, GalDownloadState(GalDownloadPhase.FAILED,
                            message = "来源不可用，尚未发起下载。请重新选择版本。"))
                        return@launch
                    }
                    if (galOffline(application)) {
                        set(key, GalDownloadState(GalDownloadPhase.FAILED, connectionIssue = true,
                            message = "未连接网络，下载尚未开始。请联网后手动重试。"))
                        return@launch
                    }
                    val transfer = set(key, GalDownloadState(GalDownloadPhase.TRANSFERRING))
                    // IO may publish successfully just before cancellation discards its return value.
                    // Only the platform's confirmed file is recoverable. Never infer it from 100%.
                    val published = MutableStateFlow<GalDownloadedFile?>(null)
                    try {
                        downloadGalPackage(application, item, onPublished = { published.value = it }) { received, total ->
                            withContext(Dispatchers.Main.immediate) {
                                if (states[key] === transfer) transfer.progress.report(received, total)
                            }
                        }
                    } catch (failure: Exception) {
                        val committed = published.value
                        if (committed != null && item.copy(fileName = committed.fileName).availableHere) {
                            withContext(NonCancellable) {
                                set(key, GalDownloadState(GalDownloadPhase.READY, file = committed))
                                storeReceipts()
                            }
                        }
                        throw failure
                    }
                } finally {
                    permits.release()
                }
                check(item.copy(fileName = file.fileName).availableHere) {
                    "收到的文件与当前设备的下载平台不符。"
                }
                if (register != null && file.isArchive && allowed()) {
                    unpack(key, file, item.archivePassword, register)
                } else {
                    set(key, GalDownloadState(GalDownloadPhase.READY, file = file))
                    storeReceipts()
                    onFinished()
                }
            } catch (cancelled: CancellationException) {
                // Transport timeout may cancel a child while the user's job is still alive.
                // Explicit cancellation removes only unpublished work.
                if (currentCoroutineContext().isActive) recordFailure(cancelled)
                else if (states[key]?.file == null) states = states - key
                throw cancelled
            } catch (failure: Exception) {
                if (states[key]?.cancelling == true && states[key]?.file == null) states = states - key
                else recordFailure(failure)
            } finally {
                jobs.remove(key)
                if (key in held.value) held.value = held.value - key
                if (recorded && states[key]?.file == null) withContext(NonCancellable) { storeReceipts() }
            }
        }
        jobs[key] = job
        job.start()
    }

    fun prepare(key: String, password: String?, destinationUri: String?, register: suspend (GalPreparedPackage) -> GalGame) {
        val state = gameState(key) ?: return
        val file = state.file?.takeIf(GalDownloadedFile::isArchive) ?: return
        if (state.phase != GalDownloadPhase.READY || state.fileIssue != null || key in jobs) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                unpack(key, file, password, register, destinationUri)
            } finally {
                jobs.remove(key)
            }
        }
        jobs[key] = job
        job.start()
    }

    private suspend fun unpack(
        key: String,
        file: GalDownloadedFile,
        password: String?,
        register: suspend (GalPreparedPackage) -> GalGame,
        destinationUri: String? = null,
    ) {
        var retainedId: String? = states[key]?.installedGameId
        var registered = false
        var prepared: GalPreparedPackage? = null
        val waiting = set(key, GalDownloadState(GalDownloadPhase.WAITING, file = file, installedGameId = retainedId))
        try {
            // Persist a completed download even if preparation is cancelled while queued.
            withContext(NonCancellable) { storeReceipts() }
            currentCoroutineContext().ensureActive()
            preparation.withPermit {
                set(key, waiting.copy(phase = GalDownloadPhase.PREPARING, verifying = file.sha256 != null))
                val transfer = waiting.copy(phase = GalDownloadPhase.PREPARING)
                prepared = prepareGalDownloadedArchive(application, file, password?.takeIf(String::isNotEmpty), destinationUri,
                    onVerified = {
                        withContext(Dispatchers.Main.immediate) {
                            currentCoroutineContext().ensureActive()
                            set(key, transfer)
                        }
                    }) { count ->
                    // Late native callbacks from cancelled extractions cannot mutate a new attempt.
                    scope.launch { if (states[key]?.progress === transfer.progress) transfer.progress.report(count) }
                }
                currentCoroutineContext().ensureActive()
                set(key, transfer.copy(registering = true))
                withContext(NonCancellable) {
                    val game = register(checkNotNull(prepared))
                    registered = true
                    retainedId = game.id
                    set(key, GalDownloadState(GalDownloadPhase.READY, file = file, installedGameId = game.id,
                        installedBinding = game.galDownloadBinding()))
                    storeReceipts()
                }
            }
        } catch (cancelled: CancellationException) {
            set(key, GalDownloadState(GalDownloadPhase.READY, file = file, installedGameId = retainedId))
            throw cancelled
        } catch (failure: Exception) {
            val issue = when (failure) {
                is GalPackageChanged -> CHANGED_FILE
                is GalPackageUnavailable -> UNAVAILABLE_FILE
                else -> null
            }
            set(key, GalDownloadState(GalDownloadPhase.READY, file = file, installedGameId = retainedId,
                fileIssue = issue, message = if (issue == null) preparationIssue(failure) else null))
        } finally {
            if (!registered) withContext(NonCancellable) {
                prepared?.let { value -> runCatching { discardGalPreparedArchive(application, value.installedRoot, destinationUri) } }
                storeReceipts()
            }
        }
    }

    // A waiting request has not sent any bytes. Never hold either network permit while
    // it is paused, including a pause that raced the semaphore hand-off.
    private suspend fun awaitTransferSlot(key: String) {
        while (true) {
            if (key in held.value) held.first { key !in it }
            currentCoroutineContext().ensureActive()
            permits.acquire()
            if (key !in held.value) return
            permits.release()
        }
    }

    fun toggleWaiting(key: String, expected: GalDownloadState) {
        if (states[key] !== expected || expected.cancelling || expected.file != null ||
            expected.phase != GalDownloadPhase.WAITING || key !in jobs) return
        set(key, expected.copy(held = !expected.held))
        held.value = if (expected.held) held.value - key else held.value + key
    }

    fun cancel(key: String, expected: GalDownloadState? = null) {
        val state = states[key] ?: return
        if (expected != null && state !== expected) return
        if (state.registering || state.cancelling || state.phase == GalDownloadPhase.READY ||
            state.phase == GalDownloadPhase.FAILED) return
        val job = jobs[key] ?: return
        set(key, state.copy(cancelling = true))
        job.cancel()
    }

    fun dismissFailure(key: String, expected: GalDownloadState) {
        if (expected.phase == GalDownloadPhase.FAILED && gameState(key) === expected && key !in jobs) {
            states = states - key
            scope.launch { storeReceipts() }
        }
    }

    suspend fun noteAndroidGame(key: String, file: GalDownloadedFile, game: GalGame) {
        if (currentGalDownloadPlatform != GalDownloadPlatform.ANDROID || galBinaryPlatform(file.fileName) != GalDownloadPlatform.ANDROID) return
        val state = gameState(key)?.takeIf { it.phase == GalDownloadPhase.READY && it.file == file } ?: return
        set(key, state.copy(installedGameId = game.id, installedBinding = game.galDownloadBinding(), originalReceipt = null))
        storeReceipts()
    }

    fun isOpening(key: String): Boolean = key in opening

    suspend fun openInstaller(key: String, file: GalDownloadedFile, open: suspend () -> Unit) {
        val state = gameState(key) ?: return
        if (state.phase != GalDownloadPhase.READY || state.file != file || state.fileIssue != null || key in opening) return
        opening += key
        try {
            // Android verifies the exact staged APK while copying it for the installer.
            val verifyHere = currentGalDownloadPlatform != GalDownloadPlatform.ANDROID
            val issue = file.issue(inspectGalDownloadedFile(application, file, verifyHere), verifyHere)
            if (states[key] !== state) return
            if (issue == null) open() else markUnavailable(key, state, issue)
        } catch (_: GalPackageChanged) {
            markUnavailable(key, state, CHANGED_FILE)
        } finally {
            opening -= key
        }
    }

    fun markVerificationFailed(key: String, expected: GalDownloadState) = markUnavailable(key, expected, CHANGED_FILE)

    private fun markUnavailable(key: String, expected: GalDownloadState, issue: String) {
        if (states[key] === expected && expected.phase == GalDownloadPhase.READY) {
            set(key, expected.copy(fileIssue = issue))
        }
    }

    suspend fun recheck(key: String, expected: GalDownloadState, verify: (suspend (GalDownloadedFile) -> Boolean)?): Boolean {
        val file = expected.file ?: return false
        if (states[key] !== expected || expected.fileIssue == null) return false
        val info = if (verify == null) inspectGalDownloadedFile(application, file, verifyContent = true)
            else if (verify(file)) GalPackageInfo(file.bytes, file.sha256) else null
        if (states[key] === expected) {
            val issue = if (info == null && expected.fileIssue == CHANGED_FILE) CHANGED_FILE else file.issue(info, verified = true)
            if (issue == null || verify == null && issue != expected.fileIssue) {
                set(key, expected.copy(fileIssue = issue, fileBytes = info?.bytes))
            }
            return issue == null
        }
        return false
    }

    // Refresh the exact filtered selection, in a single state change. Never clear a runtime's
    // verification failure, overwrite an active install or rewrite the original receipt.
    suspend fun refreshGameFiles(keys: List<String>, progress: (Int, Int) -> Unit): String {
        val targets = keys.mapNotNull { key ->
            val state = gameState(key) ?: return@mapNotNull null
            if (state.phase != GalDownloadPhase.READY || state.file == null || key in jobs || key in opening ||
                (state.fileIssue != null && state.fileIssue != UNAVAILABLE_FILE && state.fileIssue != CHANGED_FILE)) return@mapNotNull null
            key to state
        }
        val updates = targets.mapIndexed { index, (key, state) ->
            progress(index + 1, targets.size)
            currentCoroutineContext().ensureActive()
            val file = checkNotNull(state.file)
            val info = inspectGalDownloadedFile(application, file, verifyContent = true)
            val issue = if (info == null && state.fileIssue == CHANGED_FILE) CHANGED_FILE else file.issue(info, verified = true)
            val changed = state.copy(fileBytes = info?.bytes.takeIf { issue == null }, fileIssue = issue)
            Triple(key, state, changed)
        }
        val next = states.toMutableMap()
        var matched = 0
        var legacy = 0
        var issues = 0
        var changedProof = false
        for ((key, expected, changed) in updates) {
            if (next[key] !== expected || key in jobs || key in opening) continue
            when {
                changed.fileIssue != null -> issues++
                changed.file?.sha256 == null -> legacy++
                else -> matched++
            }
            if (expected != changed) {
                next[key] = changed
                if ((expected.fileIssue == CHANGED_FILE) != (changed.fileIssue == CHANGED_FILE)) changedProof = true
            }
        }
        states = next
        if (changedProof) scope.launch { storeReceipts() }
        return listOfNotNull(
            if (matched > 0) "内容一致 $matched 项" else null,
            if (legacy > 0) "仅确认可读 $legacy 项" else null,
            if (issues > 0) "需处理 $issues 项" else null,
        ).joinToString(" · ").ifBlank { "下载记录已变化或正在使用，请稍后重试。" }
    }

    fun forgetUnavailable(key: String, expected: GalDownloadState) {
        if (states[key] !== expected || expected.fileIssue == null || key in jobs || key in opening) return
        states = states - key
        scope.launch { storeReceipts() }
    }

    private fun set(key: String, state: GalDownloadState): GalDownloadState {
        val old = states[key]
        // Both platforms publish only after reporting the final byte count. Extraction progress
        // describes the expanded data, so retain the original package size across those phases.
        val bytes = when {
            state.file == null || state.fileIssue != null -> null
            state.file.bytes != null -> state.file.bytes
            state.fileBytes != null -> state.fileBytes
            old != null && old.file == state.file -> old.fileBytes
            old?.phase == GalDownloadPhase.TRANSFERRING && !old.cancelling -> old.received.takeIf { it > 0L }
            else -> null
        }
        val next = state.copy(label = state.label ?: old?.label, work = state.work ?: old?.work,
            platform = state.platform ?: old?.platform, fileBytes = bytes,
            requestedDigest = state.requestedDigest ?: old?.requestedDigest,
            installedBinding = state.installedBinding ?: old?.takeIf { it.installedGameId == state.installedGameId }?.installedBinding)
        states = states + (key to next)
        if (next.file != null && old?.phase == GalDownloadPhase.READY &&
            (old.fileIssue == CHANGED_FILE) != (next.fileIssue == CHANGED_FILE)) scope.launch { storeReceipts() }
        return next
    }

    suspend fun retryReceipts() {
        if (!restored) restore() else if (saveFailed) storeReceipts()
    }

    private suspend fun storeReceipts() = disk.withLock {
        if (!restored) return@withLock
        try {
            writeReceipts()
            saveFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the usable file in memory and allow a retry without unzipping it again.
            saveFailed = true
        }
    }

    private suspend fun writeReceipts() {
        val snapshot = states
        withContext(Dispatchers.IO) {
            val rows = JSONArray()
            for ((key, state) in snapshot) {
                val file = state.file ?: continue
                if (state.originalReceipt != null) {
                    // Preserve legacy fields and temporarily unreachable storage references verbatim.
                    rows.put(JSONObject(state.originalReceipt).put("key", key)
                        .put("contentChanged", state.fileIssue == CHANGED_FILE))
                    continue
                }
                val work = state.work?.galReceiptJson()
                rows.put(JSONObject().put("key", key).put("location", file.location)
                    .put("name", file.fileName).put("nativeId", file.nativeId ?: 0L).put("game", state.installedGameId)
                    .put("installedBinding", state.installedBinding)
                    .put("contentChanged", state.fileIssue == CHANGED_FILE)
                    .put("packageBytes", file.bytes).put("packageSha256", file.sha256).put("sourceChecked", file.sourceChecked)
                    .put("preparePending", file.isArchive && state.installedGameId == null &&
                        (state.phase != GalDownloadPhase.READY || state.message != null))
                    .put("label", state.label).put("work", work).put("platform", state.platform?.name))
            }
            check(prefs.edit().putString("files", rows.toString())
                .putString("requests", encodeGalDownloadRequests(snapshot)).commit())
        }
    }
}
