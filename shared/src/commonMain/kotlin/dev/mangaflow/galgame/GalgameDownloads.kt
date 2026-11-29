package dev.mangaflow.galgame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.platformKind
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

internal enum class GalDownloadPlatform { WINDOWS, ANDROID }

internal data class GalDirectDownload(
    val label: String,
    val url: String,
    val fileName: String,
    val platform: GalDownloadPlatform,
    val sha256: String? = null,
    val keyHint: String? = null,
) {
    val key: String get() = keyHint ?: url.substringBefore('?')
    val availableHere: Boolean get() = when (platform) {
        GalDownloadPlatform.WINDOWS -> platformKind == PlatformKind.DESKTOP
        GalDownloadPlatform.ANDROID -> platformKind == PlatformKind.ANDROID
    }

    fun isUsable(): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return availableHere && parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty() &&
            fileName.length in 1..160 && fileName.none { it.isISOControl() || it in "\\/:*?\"<>|" } &&
            fileName.substringAfterLast('.', "").lowercase() in setOf("apk", "zip", "7z", "rar", "exe", "msi") &&
            (sha256 == null || sha256.length == 64 && sha256.all { it.lowercaseChar() in "0123456789abcdef" })
    }
}

internal data class GalDownloadedFile(val location: String, val fileName: String, val nativeId: Long? = null)

internal enum class GalDownloadPhase { WAITING, TRANSFERRING, READY, FAILED }
internal data class GalDownloadState(
    val phase: GalDownloadPhase,
    val received: Long = 0,
    val total: Long? = null,
    val file: GalDownloadedFile? = null,
    val message: String? = null,
)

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
    private val jobs = mutableMapOf<String, Job>()
    private var restored = false

    var states by mutableStateOf<Map<String, GalDownloadState>>(emptyMap())
        private set

    suspend fun restore() = disk.withLock {
        if (restored) return@withLock
        val receipt = withContext(Dispatchers.IO) {
            runCatching { JSONArray(prefs.getString("files", "[]") ?: "[]") }.getOrElse { JSONArray() }
        }
        val valid = buildMap {
            repeat(receipt.length()) { index ->
                val row = receipt.optJSONObject(index) ?: return@repeat
                val key = row.optString("key").takeIf(String::isNotBlank) ?: return@repeat
                val file = GalDownloadedFile(row.optString("location"), row.optString("name"),
                    row.optLong("nativeId").takeIf { it > 0 })
                if (file.location.isNotBlank() && galDownloadedFileAvailable(application, file)) {
                    put(key, GalDownloadState(GalDownloadPhase.READY, file = file))
                }
            }
        }
        states = valid + states
        restored = true
    }

    fun start(item: GalDirectDownload, onFinished: suspend () -> Unit) {
        val key = item.key
        if (!item.isUsable() || jobs[key]?.isActive == true) return
        set(key, GalDownloadState(GalDownloadPhase.WAITING))
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                restore()
                permits.withPermit {
                    set(key, GalDownloadState(GalDownloadPhase.TRANSFERRING))
                    val file = downloadGalPackage(application, item) { received, total ->
                        withContext(Dispatchers.Main.immediate) {
                            set(key, GalDownloadState(GalDownloadPhase.TRANSFERRING, received, total))
                        }
                    }
                    set(key, GalDownloadState(GalDownloadPhase.READY, file = file))
                    try { storeReceipts() } finally { onFinished() }
                }
            } catch (cancelled: CancellationException) {
                states = states - key
                throw cancelled
            } catch (failure: Exception) {
                if (states[key]?.phase != GalDownloadPhase.READY) set(key, GalDownloadState(GalDownloadPhase.FAILED,
                    message = failure.message?.take(130) ?: "文件下载失败，请重试。"))
            } finally {
                jobs.remove(key)
            }
        }
        jobs[key] = job
        job.start()
    }

    fun cancel(key: String) { jobs[key]?.cancel() }

    fun forget(key: String) {
        if (states[key]?.phase != GalDownloadPhase.READY) return
        states = states - key
        scope.launch { storeReceipts() }
    }

    private fun set(key: String, state: GalDownloadState) {
        if (states[key] != state) states = states + (key to state)
    }

    private suspend fun storeReceipts() = disk.withLock {
        val results = states.mapNotNull { (key, state) -> state.file?.let { key to it } }
        withContext(Dispatchers.IO) {
            val rows = JSONArray()
            for ((key, file) in results) rows.put(JSONObject().put("key", key).put("location", file.location)
                .put("name", file.fileName).put("nativeId", file.nativeId ?: 0L))
            check(prefs.edit().putString("files", rows.toString()).commit())
        }
    }
}
