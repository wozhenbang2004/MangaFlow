package dev.mangaflow.galgame

import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.SupervisorJob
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

internal enum class GalDownloadPhase { WAITING, TRANSFERRING, PREPARING, READY, FAILED }
internal data class GalDownloadState(
    val phase: GalDownloadPhase,
    val received: Long = 0,
    val total: Long? = null,
    val file: GalDownloadedFile? = null,
    val message: String? = null,
    val installedGameId: String? = null,
    val label: String? = null,
    val work: GalOnlineGame? = null,
    val platform: GalDownloadPlatform? = null,
) {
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

internal expect suspend fun downloadGalPackage(
    context: PlatformContext,
    item: GalDirectDownload,
    onProgress: suspend (received: Long, total: Long?) -> Unit,
): GalDownloadedFile

internal expect fun openGalDownloadedFile(context: PlatformContext, file: GalDownloadedFile): Boolean
internal expect suspend fun galDownloadedFileAvailable(context: PlatformContext, file: GalDownloadedFile): Boolean

/** Lives with the game library, so changing tabs does not cancel the downloads the user started. */
internal class GalDownloadCenter(context: PlatformContext) {
    private val application = applicationContext(context)
    private val prefs by lazy { preferences(application, "galgame_download_receipts_v1") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val disk = Mutex()
    private val permits = Semaphore(2)
    private val preparation = Semaphore(1)
    private val jobs = mutableMapOf<String, Job>()
    private var restored = false

    var states by mutableStateOf<Map<String, GalDownloadState>>(emptyMap())
        private set

    fun gameState(key: String): GalDownloadState? = states[key]?.takeIf { isGameState(key, it) }

    fun gameStates(): Map<String, GalDownloadState> = states.filter { (key, state) -> isGameState(key, state) }

    private fun isGameState(key: String, state: GalDownloadState): Boolean =
        !key.startsWith(ANDROID_GAL_RUNTIME_DOWNLOAD_PREFIX) && !key.startsWith(RETIRED_GAL_RECEIPT_PREFIX) &&
            state.isForCurrentDevice(key)

    suspend fun restore() = disk.withLock {
        if (restored) return@withLock
        val receipt = withContext(Dispatchers.IO) {
            runCatching { JSONArray(prefs.getString("files", "[]") ?: "[]") }.getOrElse { JSONArray() }
        }
        val valid = mutableMapOf<String, GalDownloadState>()
        for (index in 0 until receipt.length()) {
            val row = receipt.optJSONObject(index) ?: continue
            val key = row.optString("key").takeIf(String::isNotBlank) ?: continue
            val file = GalDownloadedFile(row.optString("location"), row.optString("name"),
                row.optLong("nativeId").takeIf { it > 0 })
            if (file.location.isNotBlank() && galDownloadedFileAvailable(application, file)) {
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
                    installedGameId = row.optString("game").takeIf(String::isNotBlank),
                    label = row.optString("label").take(180).takeIf(String::isNotBlank), work = work,
                    platform = GalDownloadPlatform.entries.firstOrNull { it.name == row.optString("platform") })
            }
        }
        states = valid + states
        restored = true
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
        if (!item.isUsable() || jobs[key]?.isActive == true) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                restore()
                val existing = states[key]
                val existingFile = existing?.file
                if (existing != null && existingFile != null) {
                    if (existing.isForCurrentDevice(key)) {
                        if (register != null && existingFile.isArchive && existing.installedGameId == null) {
                            unpack(key, existingFile, item.archivePassword, register)
                        }
                        return@launch
                    }
                    val base = "$RETIRED_GAL_RECEIPT_PREFIX${existing.filePlatform?.name ?: "unknown"}/$key"
                    val retained = generateSequence(base) { "$it/previous" }.first { it !in states }
                    states = states - key + (retained to existing)
                }
                set(key, GalDownloadState(GalDownloadPhase.WAITING, label = item.label, work = work, platform = item.platform))
                val file = permits.withPermit {
                    set(key, GalDownloadState(GalDownloadPhase.TRANSFERRING))
                    downloadGalPackage(application, item) { received, total ->
                        withContext(Dispatchers.Main.immediate) {
                            set(key, GalDownloadState(GalDownloadPhase.TRANSFERRING, received, total))
                        }
                    }
                }
                check(item.copy(fileName = file.fileName).availableHere) {
                    "收到的文件与当前设备的下载平台不符。"
                }
                set(key, GalDownloadState(GalDownloadPhase.READY, file = file))
                storeReceipts()
                if (register != null && file.isArchive) unpack(key, file, item.archivePassword, register)
                onFinished()
            } catch (cancelled: CancellationException) {
                if (states[key]?.file == null) states = states - key
                throw cancelled
            } catch (failure: Exception) {
                if (states[key]?.phase != GalDownloadPhase.READY) set(key, GalDownloadState(GalDownloadPhase.FAILED,
                    message = failure.message?.take(130) ?: "文件下载失败，请重试。", label = item.label,
                    work = work, platform = item.platform))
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
        if (state.phase != GalDownloadPhase.READY || jobs[key]?.isActive == true) return
        set(key, state.copy(phase = GalDownloadPhase.PREPARING, message = null))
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
    ) {
        var retainedId: String? = states[key]?.installedGameId
        var registered = false
        var prepared: GalPreparedPackage? = null
        set(key, GalDownloadState(GalDownloadPhase.PREPARING, file = file))
        try {
            preparation.withPermit {
                prepared = prepareGalDownloadedArchive(application, file, password?.takeIf(String::isNotEmpty), destinationUri) { count ->
                    scope.launch { if (states[key]?.phase == GalDownloadPhase.PREPARING) {
                        set(key, GalDownloadState(GalDownloadPhase.PREPARING, received = count, file = file))
                    } }
                }
                withContext(kotlinx.coroutines.NonCancellable) {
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
                withContext(kotlinx.coroutines.NonCancellable) {
                    runCatching { discardGalPreparedArchive(application, value.installedRoot, destinationUri) }
                }
            }
        }
    }

    fun cancel(key: String) { jobs[key]?.cancel() }

    suspend fun noteAndroidGame(key: String, file: GalDownloadedFile, gameId: String) {
        if (currentGalDownloadPlatform != GalDownloadPlatform.ANDROID || galBinaryPlatform(file.fileName) != GalDownloadPlatform.ANDROID) return
        val state = gameState(key)?.takeIf { it.phase == GalDownloadPhase.READY && it.file == file } ?: return
        set(key, state.copy(installedGameId = gameId))
        storeReceipts()
    }

    fun forget(key: String) {
        if (states[key]?.phase != GalDownloadPhase.READY) return
        states = states - key
        scope.launch { storeReceipts() }
    }

    private fun set(key: String, state: GalDownloadState) {
        val old = states[key]
        val next = state.copy(label = state.label ?: old?.label, work = state.work ?: old?.work,
            platform = state.platform ?: old?.platform)
        if (old != next) states = states + (key to next)
    }

    private suspend fun storeReceipts() = disk.withLock {
        val results = states.filterValues { it.file != null }
        withContext(Dispatchers.IO) {
            val rows = JSONArray()
            for ((key, state) in results) {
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
