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

internal data class GalDownloadedFile(val location: String, val fileName: String, val nativeId: Long? = null)

internal val GalDownloadedFile.isArchive: Boolean
    get() = fileName.substringAfterLast('.', "").lowercase() in setOf("zip", "7z", "rar")

internal data class GalPreparedPackage(val folder: GalFolder, val installedRoot: String)

internal expect suspend fun prepareGalDownloadedArchive(
    context: PlatformContext,
    file: GalDownloadedFile,
    password: String?,
    destinationUri: String?,
    onProgress: (Long) -> Unit,
): GalPreparedPackage

internal expect suspend fun discardGalPreparedArchive(context: PlatformContext, installedRoot: String, destinationUri: String?)

private const val UNAVAILABLE_FILE = "暂时无法读取文件，请检查存储设备或访问权限。"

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
) {
    val received: Long get() = progress.received
    val total: Long? get() = progress.total
    val interrupted: Boolean get() = phase == GalDownloadPhase.FAILED && received > 0L

    val filePlatform: GalDownloadPlatform? get() = platform ?: file?.fileName?.let(::galNamedResourcePlatform)

    fun isForCurrentDevice(key: String): Boolean {
        val target = filePlatform ?: return false
        if (target != currentGalDownloadPlatform) return false
        return file?.let {
            target.canDownloadGalFile(it.fileName) && (key.startsWith(ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX) ||
                target.acceptsGalResourceName(it.fileName))
        } ?: true
    }
}

// Ktor and platform exceptions can include a signed address, local path or session data.
// Classify known failures without rendering or keeping raw transport messages.
private fun transferIssue(failure: Exception, offline: Boolean): Pair<String, Boolean> {
    val text = failure.message.orEmpty()
    val status = Regex("(?:HTTP |服务器状态为 )([1-5][0-9]{2})").find(text)?.groupValues?.get(1)
    return when {
        "SHA-256" in text -> "游戏包校验失败，请核对发布来源与版本后重新下载。" to false
        "剩余空间" in text || "ENOSPC" in text -> "下载目录剩余空间不足，请清理后重试。" to false
        "64 GiB" in text -> "游戏包长度无效或超过 64 GiB 下载上限。" to false
        "网页" in text -> "返回了网页，请从原发布页重新选择游戏包直链。" to false
        "加密连接" in text -> "无法验证下载服务器的加密连接，请核对来源。" to false
        status == "401" || status == "403" -> "下载被拒（HTTP $status），请返回来源核对权限或更新地址。" to false
        status != null -> "来源未提供完整文件（HTTP $status），请稍后重试。" to false
        "不完整" in text || "未接收到完整" in text -> "未收到完整游戏包，请重新下载。" to true
        offline || failure.galConnectionFailure() || failure is CancellationException ->
            "下载连接中断，请检查网络后重新下载。" to true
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
internal data class GalPackageInfo(val bytes: Long?)

internal expect suspend fun inspectGalDownloadedFile(context: PlatformContext, file: GalDownloadedFile): GalPackageInfo?

internal suspend fun galDownloadedFileAvailable(context: PlatformContext, file: GalDownloadedFile): Boolean =
    inspectGalDownloadedFile(context, file) != null

/** Lives with the game library, so changing tabs does not cancel the downloads the user started. */
internal class GalDownloadCenter(context: PlatformContext) {
    private val application = applicationContext(context)
    private val prefs by lazy { preferences(application, "galgame_download_receipts_v1") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val disk = Mutex()
    private val permits = Semaphore(2)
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
            val row = receipt.getJSONObject(index)
            val key = row.getString("key")
            val file = GalDownloadedFile(row.getString("location"), row.getString("name"),
                row.optLong("nativeId").takeIf { it > 0 })
            require(key.isNotBlank() && key !in valid && file.location.isNotBlank() && file.fileName.isNotBlank())
            val info = inspectGalDownloadedFile(application, file)
            val owner = row.optJSONObject("work")
            val work = owner?.let { game ->
                val source = GalSource.entries.firstOrNull { it.name == game.optString("source") } ?: return@let null
                val page = galProviderPage(source, game.optString("page")) ?: return@let null
                val id = game.optString("id").take(250).takeIf(String::isNotBlank) ?: return@let null
                val title = game.optString("title").take(200).takeIf(String::isNotBlank) ?: return@let null
                GalOnlineGame(id, source, title, page, vndbId = normalizedGalVndbId(game.optString("vndb")),
                    bangumiId = game.optInt("bangumi").takeIf { it > 0 })
            }
            valid[key] = GalDownloadState(GalDownloadPhase.READY, file = file,
                fileIssue = if (info != null) null else UNAVAILABLE_FILE, fileBytes = info?.bytes,
                originalReceipt = row.toString(),
                installedGameId = row.optString("game").takeIf(String::isNotBlank),
                label = row.optString("label").take(180).takeIf(String::isNotBlank), work = work,
                platform = GalDownloadPlatform.entries.firstOrNull { it.name == row.optString("platform") })
        }
        valid
    }

    fun start(item: GalDirectDownload, onFinished: suspend () -> Unit) =
        enqueue(item, null, null, onFinished)

    fun startGame(item: GalDirectDownload, work: GalOnlineGame?, register: suspend (GalPreparedPackage) -> String) =
        enqueue(item, work?.copy(directFiles = emptyList()), register, {})

    private fun enqueue(
        item: GalDirectDownload,
        work: GalOnlineGame?,
        register: (suspend (GalPreparedPackage) -> String)?,
        onFinished: suspend () -> Unit,
    ) {
        val key = item.key
        if (!item.isUsable() || key in jobs || key in opening) return
        fun recordFailure(failure: Exception) {
            val current = states[key]
            if (current?.file != null || current?.phase == GalDownloadPhase.READY) return
            val (message, network) = transferIssue(failure, galOffline(application))
            val sample = current?.takeIf { it.phase == GalDownloadPhase.TRANSFERRING }?.progress
            set(key, GalDownloadState(GalDownloadPhase.FAILED, message = message, label = item.label,
                work = work, platform = item.platform, progress = sample ?: GalTransferProgress(), connectionIssue = network))
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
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
                        if (register != null && existingFile.isArchive && existing.installedGameId == null) {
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
                states = states + (key to GalDownloadState(GalDownloadPhase.WAITING,
                    label = item.label, work = work, platform = item.platform))
                val file = permits.withPermit {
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
                }
                check(item.copy(fileName = file.fileName).availableHere) {
                    "收到的文件与当前设备的下载平台不符。"
                }
                if (register != null && file.isArchive) {
                    unpack(key, file, item.archivePassword, register, saveArchive = true)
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
            }
        }
        jobs[key] = job
        job.start()
    }

    fun prepare(key: String, password: String?, destinationUri: String?, register: suspend (GalPreparedPackage) -> String) {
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
        register: suspend (GalPreparedPackage) -> String,
        destinationUri: String? = null,
        saveArchive: Boolean = false,
    ) {
        var retainedId: String? = states[key]?.installedGameId
        var registered = false
        var prepared: GalPreparedPackage? = null
        val waiting = set(key, GalDownloadState(GalDownloadPhase.WAITING, file = file, installedGameId = retainedId))
        try {
            // Persist a completed download even if preparation is cancelled while queued.
            if (saveArchive) withContext(NonCancellable) { storeReceipts() }
            currentCoroutineContext().ensureActive()
            preparation.withPermit {
                val transfer = set(key, waiting.copy(phase = GalDownloadPhase.PREPARING))
                if (!galDownloadedFileAvailable(application, file)) {
                    set(key, GalDownloadState(GalDownloadPhase.READY, file = file, installedGameId = retainedId,
                        fileIssue = UNAVAILABLE_FILE))
                    return@withPermit
                }
                prepared = prepareGalDownloadedArchive(application, file, password?.takeIf(String::isNotEmpty), destinationUri) { count ->
                    // Late native callbacks from cancelled extractions cannot mutate a new attempt.
                    scope.launch { if (states[key] === transfer) transfer.progress.report(count) }
                }
                currentCoroutineContext().ensureActive()
                set(key, transfer.copy(registering = true))
                withContext(NonCancellable) {
                    retainedId = register(checkNotNull(prepared))
                    registered = true
                    set(key, GalDownloadState(GalDownloadPhase.READY, file = file, installedGameId = retainedId))
                    storeReceipts()
                }
            }
        } catch (cancelled: CancellationException) {
            set(key, GalDownloadState(GalDownloadPhase.READY, file = file, installedGameId = retainedId))
            throw cancelled
        } catch (failure: Exception) {
            set(key, GalDownloadState(GalDownloadPhase.READY, file = file, installedGameId = retainedId,
                message = failure.message?.take(150) ?: "无法自动解压游戏包。"))
        } finally {
            if (!registered) prepared?.let { value ->
                withContext(NonCancellable) {
                    runCatching { discardGalPreparedArchive(application, value.installedRoot, destinationUri) }
                }
            }
        }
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
        if (expected.phase == GalDownloadPhase.FAILED && gameState(key) === expected && key !in jobs) states = states - key
    }

    suspend fun noteAndroidGame(key: String, file: GalDownloadedFile, gameId: String) {
        if (currentGalDownloadPlatform != GalDownloadPlatform.ANDROID || galBinaryPlatform(file.fileName) != GalDownloadPlatform.ANDROID) return
        val state = gameState(key)?.takeIf { it.phase == GalDownloadPhase.READY && it.file == file } ?: return
        set(key, state.copy(installedGameId = gameId, originalReceipt = null))
        storeReceipts()
    }

    fun isOpening(key: String): Boolean = key in opening

    suspend fun openInstaller(key: String, file: GalDownloadedFile, open: suspend () -> Unit) {
        val state = gameState(key) ?: return
        if (state.phase != GalDownloadPhase.READY || state.file != file || state.fileIssue != null || key in opening) return
        opening += key
        try {
            val available = galDownloadedFileAvailable(application, file)
            if (states[key] !== state) return
            if (available) open() else markUnavailable(key, state)
        } finally {
            opening -= key
        }
    }

    fun markUnavailable(key: String, expected: GalDownloadState, issue: String = UNAVAILABLE_FILE) {
        if (states[key] === expected && expected.phase == GalDownloadPhase.READY) {
            set(key, expected.copy(fileIssue = issue))
        }
    }

    suspend fun recheck(key: String, expected: GalDownloadState, verify: (suspend (GalDownloadedFile) -> Boolean)?): Boolean {
        val file = expected.file ?: return false
        if (states[key] !== expected || expected.fileIssue == null) return false
        val info = if (verify == null) inspectGalDownloadedFile(application, file)
            else if (verify(file)) GalPackageInfo(null) else null
        if (info != null && states[key] === expected) {
            set(key, expected.copy(fileIssue = null, fileBytes = info.bytes))
            return true
        }
        return false
    }

    // Refresh the exact filtered selection, in a single state change. Never clear a runtime's
    // verification failure, overwrite an active install or rewrite the original receipt.
    suspend fun refreshGameFiles(keys: List<String>): Int {
        val targets = keys.mapNotNull { key ->
            val state = gameState(key) ?: return@mapNotNull null
            if (state.phase != GalDownloadPhase.READY || state.file == null || key in jobs || key in opening ||
                (state.fileIssue != null && state.fileIssue != UNAVAILABLE_FILE)) return@mapNotNull null
            key to state
        }
        val updates = withContext(Dispatchers.IO) {
            targets.map { (key, state) ->
                currentCoroutineContext().ensureActive()
                val info = inspectGalDownloadedFile(application, checkNotNull(state.file))
                val changed = state.copy(fileBytes = info?.bytes, fileIssue = if (info == null) UNAVAILABLE_FILE else null)
                Triple(key, state, changed)
            }
        }
        val next = states.toMutableMap()
        var checked = 0
        for ((key, expected, changed) in updates) {
            if (next[key] !== expected || key in jobs || key in opening) continue
            checked++
            if (expected != changed) next[key] = changed
        }
        states = next
        return checked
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
            state.fileBytes != null -> state.fileBytes
            old != null && old.file == state.file -> old.fileBytes
            old?.phase == GalDownloadPhase.TRANSFERRING && !old.cancelling -> old.received.takeIf { it > 0L }
            else -> null
        }
        val next = state.copy(label = state.label ?: old?.label, work = state.work ?: old?.work,
            platform = state.platform ?: old?.platform, fileBytes = bytes)
        states = states + (key to next)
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
        val results = states.filterValues { it.file != null }
        withContext(Dispatchers.IO) {
            val rows = JSONArray()
            for ((key, state) in results) {
                if (state.originalReceipt != null) {
                    // Preserve legacy fields and temporarily unreachable storage references verbatim.
                    rows.put(JSONObject(state.originalReceipt).put("key", key))
                    continue
                }
                val file = checkNotNull(state.file)
                val work = state.work?.let { game ->
                    JSONObject().put("id", game.key).put("source", game.source.name).put("title", game.title)
                        .put("page", game.pageUrl).put("vndb", game.vndbId).put("bangumi", game.bangumiId ?: 0)
                }
                rows.put(JSONObject().put("key", key).put("location", file.location)
                    .put("name", file.fileName).put("nativeId", file.nativeId ?: 0L).put("game", state.installedGameId)
                    .put("label", state.label).put("work", work).put("platform", state.platform?.name))
            }
            check(prefs.edit().putString("files", rows.toString()).commit())
        }
    }
}
