package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.flow.StateFlow

internal enum class CloudKind(val label: String, val api: String? = null) {
    WEBDAV("WebDAV"), OPENLIST("OpenList"),
    PAN123("123 云盘", "https://open-api.123pan.com"),
    PAN115("115", "https://proapi.115.com"),
    ALIPAN("阿里云盘", "https://openapi.alipan.com"),
    BAIDU("百度网盘", "https://pan.baidu.com"),
    ONEDRIVE("OneDrive", "https://graph.microsoft.com/v1.0");

    val nativeApi get() = api != null
}
internal enum class CloudCapability { LIST, ORIGINAL, DOWNLOAD, SUBTITLE, COPY, QUOTA, SEARCH, TRANSCODE, REMOTE_IMPORT }
internal data class CloudAccount(
    val id: String, val kind: CloudKind, val label: String, val endpoint: String,
    val username: String, val root: String = "/", val enabled: Boolean = true,
    val importDir: String = "", val autoImport: Boolean = false, val ownerId: String = "",
)
data class CloudFile(
    val accountId: String, val path: String, val directory: Boolean = false,
    val size: Long? = null, val version: String = "", val mime: String? = null,
) {
    val name get() = path.substringAfterLast('/')
    val folderKey get() = animeHash("$accountId\u0000" + path.substringBeforeLast('/'))
    val key = animeHash("$accountId\u0000$path\u0000$version\u0000$size")
    val isVideo get() = !directory && name.substringAfterLast('.', "").lowercase() in setOf("mp4","mkv","m4v","webm","ts","mov")
    val subtitleMime get() = when (name.substringAfterLast('.').lowercase()) {
        "vtt" -> "text/vtt"
        "ass", "ssa" -> "text/x-ssa"
        else -> "application/x-subrip"
    }
    val isSubtitle get() = !directory && name.substringAfterLast('.', "").lowercase() in setOf("ass","ssa","srt","vtt")
}
internal data class CloudDirectory(val files: List<CloudFile>, val available: Long? = null, val used: Long? = null)
internal class DriveAuthRequired : IllegalStateException("网盘授权已失效，请重新授权")
internal class MediaAccessSession(val file: CloudFile, val url: String, val headers: Map<String, String>,
    val seekable: Boolean, val versioned: Boolean = true,
    val mimeType: String? = null, val label: String = "原文件", private val rendition: String? = null) {
    val assetId get() = when {
        rendition != null -> "transcode-" + animeHash(file.key + ":" + rendition)
        versioned -> "dav-" + file.key
        else -> "unversioned-" + file.key
    }
}
internal interface CloudDriveProvider {
    val capabilities: Set<CloudCapability>
    suspend fun list(path: String): CloudDirectory
    suspend fun open(file: CloudFile): MediaAccessSession
    suspend fun subtitle(file: CloudFile): MediaAccessSession
}
internal interface CloudTranscodeProvider {
    suspend fun transcode(file: CloudFile): MediaAccessSession
}
internal interface CloudSearchProvider {
    suspend fun searchFolders(query: String): List<String>
}
// A preview can contain a private share URL. Only the durable receipt is safe for the job journal.
internal class RemoteMedia(val accountId: String, val url: String, val host: String, val fileName: String,
    val size: Long, val directory: String, internal val proof: String)
internal data class RemoteImportTask(val accountId: String, val id: String, val directory: String,
    val fileName: String, val size: Long, val directoryId: String, val proof: String = "")
internal fun oneDriveReceiptKey(task: RemoteImportTask) =
    "anime.onedrive.task." + animeHash(task.accountId + ":" + task.id)
internal data class RemoteImportProgress(val percent: Double?, val file: CloudFile? = null)
internal interface CloudRemoteImportProvider {
    suspend fun inspectRemote(url: String): RemoteMedia
    suspend fun startRemote(media: RemoteMedia, beforeWrite: () -> Unit): RemoteImportTask
    suspend fun pollRemote(task: RemoteImportTask): RemoteImportProgress
}

internal interface CloudStreamImportProvider : CloudRemoteImportProvider {
    suspend fun uploadRemote(task: RemoteImportTask, media: RemoteMedia, progress: (Double) -> Unit)
}

internal interface DriveAccounts {
    suspend fun authorizeWithCode(account: CloudAccount, password: String,
        onCode: suspend (String, String) -> Unit): CloudAccount
    suspend fun authorize115(account: CloudAccount, onCode: suspend (String) -> Unit): CloudAccount
    val accounts: StateFlow<List<CloudAccount>>
    suspend fun save(account: CloudAccount, password: String): CloudAccount
    suspend fun remove(id: String)
    suspend fun prefer(id: String)
    fun provider(id: String): CloudDriveProvider
}
internal expect fun driveAccounts(context: PlatformContext): DriveAccounts?
internal enum class Confidence { HIGH, MEDIUM, LOW }
internal data class MediaQuality(val height: Int? = null, val codec: String = "", val release: String = "",
    val subtitle: String = "", val bitDepth: Int? = null, val dynamicRange: String = "", val group: String = "")
internal data class MediaAsset(val file: CloudFile, val episodeId: String?, val confidence: Confidence,
    val quality: MediaQuality, val subtitles: List<CloudFile> = emptyList(), val confirmed: Boolean = false)
internal data class SearchSnapshot(val items: List<MediaAsset> = emptyList(), val running: Set<String> = emptySet(),
    val failures: Map<String,String> = emptyMap(), val cached: Boolean = false, val completed: Set<String> = emptySet()) {
    val confirmedEpisodes: Set<String> = items.mapNotNullTo(mutableSetOf()) { if (it.confirmed) it.episodeId else null }
}
internal data class CloudPreference(val accountId: String = "", val codec: String = "", val subtitle: String = "",
    val release: String = "", val fast: Boolean = false)
internal interface CloudDiscovery {
    fun watch(detail: AnimeDetail, refresh: Boolean = false, retryId: String? = null): StateFlow<SearchSnapshot>
    suspend fun confirm(detail: AnimeDetail, episodeId: String, asset: MediaAsset)
    suspend fun addFolder(detail: AnimeDetail, accountId: String, path: String)
    val preference: StateFlow<CloudPreference>
    suspend fun setPreference(value: CloudPreference)
    suspend fun clearPreferenceForRemovedAccount(accountId: String)
}
internal interface CloudCopyProvider : CloudDriveProvider {
    suspend fun sameContent(file: CloudFile, target: CloudFile): Boolean
    suspend fun copy(file: CloudFile, directory: String): CloudFile
}

private val responseRange = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)

/** The server may change its Range behaviour after a redirect or when a link expires. */
internal fun CloudFile.acceptsRange(request: String, status: Int, contentRange: String?, contentLength: String?): Boolean {
    if (status != 206) return false
    val parts = responseRange.matchEntire(contentRange?.trim().orEmpty())?.groupValues ?: return false
    val start = parts[1].toLongOrNull() ?: return false
    val end = parts[2].toLongOrNull() ?: return false
    val total = parts[3].toLongOrNull() ?: return false
    if (size != null && size != total || start > end || end >= total) return false
    if (contentLength != null && contentLength.toLongOrNull() != end - start + 1L) return false
    val bytes = request.substringAfter('=')
    val from = bytes.substringBefore('-').toLongOrNull()
    val to = bytes.substringAfter('-').toLongOrNull()
    return if (from == null) to != null && start == (total - to).coerceAtLeast(0L) && end == total - 1
        else start == from && (to == null || end <= to)
}
