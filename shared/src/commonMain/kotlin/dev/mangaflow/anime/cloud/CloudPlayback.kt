package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.*
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.background.ApplicationOperations
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.storage.StorageLock
import dev.mangaflow.platform.applicationContext
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val CLOUD_SOURCE = "anime-cloud"
internal class CloudPlayback(
    val account: CloudAccount, val option: AnimeEpisodeOption, val asset: AnimePlaybackAsset,
    val missingSubtitles: Int,
)

/** A provider URL is a read ticket. Only the local account and versioned file identify a line. */
internal fun MediaAsset.option(account: CloudAccount, episode: AnimeEpisode, edition: String = "原文件"): AnimeEpisodeOption {
    val key = file.key
    val title = AnimeSourceTitle(CLOUD_SOURCE, account.id, account.label, "cloud:" + account.id)
    val source = AnimeSourceEpisode(key, file.name, "cloud:$key", episode.number, episode.kind,
        group = account.label, edition = edition)
    return AnimeEpisodeOption(CLOUD_SOURCE, account.label, title, source, confirmed = true)
}

internal class CloudMedia private constructor(private val context: PlatformContext, val accounts: DriveAccounts) {
    val discovery: CloudDiscovery = DriveDiscovery(context, accounts)
    val index = AuthorizedIndex(context)
    val copies = CloudImports(context, accounts)
    val transfers = ShareTransfers(context, accounts)
    val quarkShares by lazy { QuarkWebShares(context) }
    fun account(id: String) = accounts.accounts.value.firstOrNull { it.id == id && it.enabled }
    fun route() = DownloadRoutingStore.get(context).snapshot(DownloadCategory.WEBDAV)

    suspend fun resolve(detail: AnimeDetail, episode: AnimeEpisode, item: MediaAsset,
        download: Boolean = false, transcode: Boolean = false): CloudPlayback = withContext(Dispatchers.IO) {
        val account = account(item.file.accountId) ?: throw DriveAuthRequired()
        val driver = accounts.provider(account.id)
        check(this@CloudMedia.account(account.id) == account) { "网盘账号已变化，请重新选择" }
        val route = route()
        val canTranscode = CloudCapability.TRANSCODE in driver.capabilities && driver is CloudTranscodeProvider
        val access = if (transcode) {
            check(!download && canTranscode) { "该账号不支持网盘转码，请选择原文件" }
            (driver as CloudTranscodeProvider).transcode(item.file)
        } else driver.open(item.file)
        // DAV may fill in a missing length or ETag at open time. Known identities must still match.
        check(access.file.accountId == account.id && access.file.path == item.file.path &&
            (item.file.version.isEmpty() || access.file.version == item.file.version) &&
            (item.file.size == null || access.file.size == null || access.file.size == item.file.size)) {
            "文件已变化，请刷新网盘目录后重新选择"
        }
        if (!download && !transcode && !access.seekable) error("网盘未支持随机读取，请选择完整下载后播放")
        val edition = if (transcode) "网盘转码 " + access.label else "原文件"
        val option = item.option(account, episode, edition.trim())
        val sidecars = if (download) emptyList() else item.subtitles.mapNotNull { file ->
            if (file.accountId != account.id || !file.isSubtitle) return@mapNotNull null
            try {
                val ticket = driver.subtitle(file)
                if (ticket.file.key != file.key) return@mapNotNull null
                AnimeSubtitle(file.key, animeMediaUrl(ticket.url).toString(), file.name, mimeType = file.subtitleMime,
                    headers = ticket.headers)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        }
        check(this@CloudMedia.account(account.id) == account && route == this@CloudMedia.route()) { "网盘账号或网络路线已变化，请重新选择" }
        val media = AnimePlaybackAsset(
            id = access.assetId, sourceId = CLOUD_SOURCE, sourceEpisodeId = item.file.key,
            url = animeMediaUrl(access.url).toString(), route = route, episodeId = episode.id,
            title = detail.subject.title + " · " + episode.title, headers = access.headers,
            edition = option.episode.edition, subtitles = sidecars, sourceRevision = account.id,
            subjectId = detail.subject.id, subjectTitle = detail.subject.title, episodeTitle = episode.title,
            driveFile = item.file, driveSubtitles = item.subtitles,
            driveSeriesFolderKey = copies.seriesFolder(item.file),
            driveTranscoded = transcode, driveCanTranscode = canTranscode,
            mimeType = access.mimeType ?: when (item.file.name.substringAfterLast('.').lowercase()) {
                "mkv" -> "video/x-matroska"
                "m4v", "mp4" -> "video/mp4"
                "ts" -> "video/mp2t"
                "webm" -> "video/webm"
                else -> null
            })
        CloudPlayback(account, option, media, if (download) 0 else item.subtitles.size - sidecars.size)
    }

    companion object {
        private val lock = StorageLock()
        private var instance: CloudMedia? = null
        fun get(context: PlatformContext): CloudMedia? = synchronized(lock) {
            instance ?: driveAccounts(applicationContext(context))?.let {
                CloudMedia(applicationContext(context), it).also { media -> instance = media }
            }
        }
    }
}

/** A completed receipt must still refer to exactly the same destination version. */
internal class CloudImports(private val context: PlatformContext, private val accounts: DriveAccounts) {
    private val lock = Mutex()
    private val journal by lazy { preferences(context, "anime_cloud_copies") }

    init {
        // A remote copy may finish after the app is closed. Never replay a write at startup.
        ApplicationOperations.get(context).scope.launch(Dispatchers.IO) {
            val pending = journal.all.keys.filter { it.startsWith("pending.") }
            for (key in pending) {
                currentCoroutineContext().ensureActive()
                try {
                    withTimeoutOrNull(12_000L) { reconcile(key) }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* A later explicit retry will check this destination again. */ }
            }
        }
    }

    private suspend fun reconcile(entry: String) {
        val saved = journal.getString(entry) ?: return
        val row = JSONObject(saved)
        val id = row.getString("account")
        val directory = row.getString("directory")
        val account = accounts.accounts.value.singleOrNull { it.id == id }
        if (account == null || account.importDir != directory) {
            journal.edit().remove(entry).apply()
            return
        }
        if (!account.enabled) return
        val file = CloudFile(id, row.getString("path"), size = row.optLong("size", -1L).takeIf { it >= 0 },
            version = row.getString("version"))
        val key = animeHash(file.key + "\u0000" + directory.trimEnd('/'))
        if ("pending." + key != entry) return
        val provider = accounts.provider(id) as? CloudCopyProvider ?: return
        val target = provider.list(directory).files.singleOrNull { !it.directory && it.name == file.name }
        val matched = target != null && provider.sameContent(file, target)
        lock.withLock {
            if (journal.getString(entry) != saved) return@withLock
            if (matched && target != null) complete(key, file, target)
            else if (target == null) journal.edit().remove(entry).apply()
        }
    }

    private fun complete(key: String, file: CloudFile, target: CloudFile) {
        journal.edit().putString(key, target.key).putString("folder." + target.key, file.folderKey)
            .remove("pending." + key).apply()
    }

    // COPY moves the playback reference to the destination, but neighbouring episodes
    // still belong to the original season directory. Keep only its account-scoped digest.
    fun seriesFolder(file: CloudFile): String = journal.getString("folder." + file.key) ?: file.folderKey

    suspend fun save(item: MediaAsset, expectedAccount: CloudAccount? = null): MediaAsset = withContext(Dispatchers.IO) {
        lock.withLock {
            val file = item.file
            val account = accounts.accounts.value.singleOrNull { it.enabled && it.id == file.accountId }
                ?: throw DriveAuthRequired()
            fun checkDestination() {
                check((expectedAccount == null || expectedAccount == account) &&
                    accounts.accounts.value.singleOrNull { it.enabled && it.id == file.accountId } == account) {
                    "网盘账号或转存目录已变化，请重新选择"
                }
            }
            checkDestination()
            val dir = account.importDir.trimEnd('/')
            require(account.importDir.isNotBlank()) { "请先设置已存在的转存目录" }
            if (file.path.substringBeforeLast('/') == dir) return@withLock item
            val driver = accounts.provider(account.id)
            checkDestination()
            val copy = driver as? CloudCopyProvider ?: error("此网盘不支持转存")
            val key = animeHash(file.key + "\u0000" + dir)
            val previous = journal.getString(key)
            val existing = driver.list(dir.ifEmpty { "/" }).files.firstOrNull { it.path == "$dir/${file.name}" }
            val target = if (existing != null) {
                val verified = previous == existing.key && existing.version.isNotBlank() && file.version.isNotBlank() ||
                    copy.sameContent(file, existing)
                check(verified) {
                    "转存目录有同名文件，未覆盖。请直接选取已有文件，或更换目录"
                }
                existing
            } else {
                currentCoroutineContext().ensureActive()
                checkDestination()
                val intent = JSONObject().put("account", account.id).put("directory", account.importDir)
                    .put("path", file.path).put("size", file.size).put("version", file.version)
                check(journal.edit().putString("pending." + key, intent.toString()).commit()) {
                    "无法保存转存记录，请检查本机空间"
                }
                currentCoroutineContext().ensureActive()
                checkDestination()
                copy.copy(file, dir.ifEmpty { "/" })
            }
            checkDestination()
            complete(key, file, target)
            item.copy(file = target)
        }
    }
}

internal fun Throwable.driveMessage(): String = when (this) {
    is DriveAuthRequired -> "请在网盘账号中重新授权"
    is IllegalStateException, is IllegalArgumentException -> message?.takeIf { it.length <= 100 &&
        "://" !in it && !it.contains("Authorization", true) && it.any { ch -> ch in '一'..'龥' } }
        ?: "无法访问这个文件，请刷新网盘目录"
    else -> "网盘暂不可用，请检查网络后重试"
}
