package dev.mangaflow.anime

import dev.mangaflow.anime.downloads.AnimeDownloadedPlayback
import dev.mangaflow.anime.downloads.sniffAnimeBytes
import dev.mangaflow.anime.player.AnimeLocalMedia
import dev.mangaflow.anime.player.AnimeLocalMediaLease
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.storage.LocalDocument
import dev.mangaflow.storage.compareByNatural
import dev.mangaflow.storage.documentDisplayName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val LOCAL_VIDEO_SOURCE = "local-video"
internal const val LOCAL_VIDEO_LIMIT = 300
internal const val LOCAL_VIDEO_FINISHED = -1L
internal val AnimeDetail.isLocalVideo: Boolean get() = subject.id.startsWith("$LOCAL_VIDEO_SOURCE-")
private val videoExtensions = setOf("mp4", "mkv", "webm", "mov", "m4v", "ts")
internal fun isLocalVideoName(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in videoExtensions

internal expect suspend fun localAnimeFolder(context: PlatformContext, uri: String): List<LocalDocument>
internal expect fun localAnimeFile(context: PlatformContext, document: LocalDocument): LocalAnimeFile

private fun videoKey(bytes: ByteArray): String = sha256(bytes).joinToString("") {
    it.toUByte().toString(16).padStart(2, '0')
}

/**
 * Bind bookmarks to the exact selected document, its revision, length and sampled
 * content. Never transfer a bookmark by name, inferred episode or size alone.
 * Each probe reads at most 20 KiB, even for a multi-gigabyte video.
 */
internal fun localVideoStamp(identity: String, size: Long, modified: Long, read: (Long, Int) -> ByteArray): Pair<String, String> {
    require(identity.isNotBlank() && size > 0)
    val width = minOf(4096L, size).toInt()
    val first = read(0L, width)
    val mime = sniffAnimeBytes(first, fragment = false)
    val samples = buildString {
        append(videoKey(identity.encodeToByteArray())).append(':').append(size).append(':').append(modified)
        append(':').append(videoKey(first))
        if (size > width) {
            val last = size - width
            for (offset in listOf(last / 4, last / 2, last - last / 4, last).distinct()) {
                append(':').append(videoKey(read(offset, width)))
            }
        }
    }
    return videoKey(samples.encodeToByteArray()) to mime
}

/** The location lives only in the platform opener. No path or granted URI enters a playback asset. */
internal class LocalAnimeFile(
    val key: String, val label: String, val size: Long, val mime: String,
    val acquire: () -> AnimeLocalMediaLease,
)

// Only a trailing episode token is eligible. Years, resolutions and version tags
// elsewhere in a name are never treated as an instruction to open another file.
private val localEpisodeNumber = Regex("""^(.*(?:[ /._\-\[]|第|[Ee][Pp]?))?(\d{1,3})([集话話]?\]?)$""")

internal class LocalAnimeQueue(val files: List<LocalAnimeFile>) {
    val detail: AnimeDetail
    private val byEpisode: Map<String, LocalAnimeFile>

    init {
        val owner = "$LOCAL_VIDEO_SOURCE-" + videoKey(files.joinToString("\n") { it.key }.encodeToByteArray())
        val episodes = files.mapIndexed { index, video ->
            // The private filename stays in the local queue, never in a catalogue or tracking payload.
            AnimeEpisode("$owner/${video.key}", owner, "视频 ${index + 1}", index + 1.0)
        }
        detail = AnimeDetail(AnimeSubject(owner, "本机视频"), episodes)
        byEpisode = episodes.mapIndexed { index, episode -> episode.id to files[index] }.toMap()
    }

    fun file(episodeId: String?) = if (episodeId == null) null else byEpisode[episodeId]

    fun consecutive(current: AnimeEpisode, next: AnimeEpisode): Boolean {
        fun numbered(episode: AnimeEpisode): Pair<String, Int>? {
            val file = file(episode.id) ?: return null
            val name = file.label.substringBeforeLast('.')
            val match = localEpisodeNumber.matchEntire(name) ?: return null
            return (match.groupValues[1] + "#" + match.groupValues[3]) to
                (match.groupValues[2].toIntOrNull() ?: return null)
        }
        val a = numbered(current) ?: return false
        val b = numbered(next) ?: return false
        if (a.first != b.first || a.second + 1 != b.second) return false
        // A duplicate cut or a second file with the same episode number needs an explicit choice.
        return detail.episodes.none { candidate ->
            candidate.id != current.id && candidate.id != next.id &&
                numbered(candidate)?.let { it == a || it == b } == true
        }
    }

    fun playback(episode: AnimeEpisode): AnimeDownloadedPlayback {
        require(detail.episodesById[episode.id] == episode)
        val file = checkNotNull(file(episode.id))
        val asset = AnimePlaybackAsset("$LOCAL_VIDEO_SOURCE-${file.key}", LOCAL_VIDEO_SOURCE, episode.id,
            "local-video:${file.key}", DownloadRouteSnapshot(DownloadRouteMode.SYSTEM),
            title = "本机视频", mimeType = file.mime, subjectId = episode.subjectId)
        val media = AnimeLocalMedia(file.key, asset.id, episode.id, asset.sourceId, asset.sourceEpisodeId,
            asset.sourceRevision, asset.sessionEpoch, asset.edition) {
            try { file.acquire() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { error("本机视频读取失败，请重新选择原文件。") }
        }
        return AnimeDownloadedPlayback(detail.subject, episode, asset, media)
    }
}

internal data class LocalVideoVisit(
    val detailVisit: Pair<Long, Long>,
    val request: Long,
    val session: Long?,
    val timeline: Long?,
)

internal data class LocalVideoScan(val queue: LocalAnimeQueue, val skipped: Int)

/** Session-only list. The separate local bookmark store contains opaque keys and milliseconds only. */
internal class AnimeLocalVideos(private val context: PlatformContext, private val scope: CoroutineScope) {
    private val mutableQueue = MutableStateFlow<LocalAnimeQueue?>(null)
    val queue = mutableQueue.asStateFlow()
    private val mutablePositions = MutableStateFlow<Map<String, Long>>(emptyMap())
    val positions = mutablePositions.asStateFlow()
    private val guard = Mutex()
    private var loaded = false
    private val disk by lazy { preferences(context, "anime_local_video_positions") }
    private val mutableSaveIssue = MutableStateFlow(false)
    val saveIssue = mutableSaveIssue.asStateFlow()

    suspend fun scan(paths: List<String>, folder: Boolean, progress: ((Int, Int) -> Unit)? = null): LocalVideoScan = withContext(Dispatchers.IO) {
        val documents = if (folder) localAnimeFolder(context, paths.single()) else {
            require(paths.size <= LOCAL_VIDEO_LIMIT)
            paths.distinct().map { uri ->
                currentCoroutineContext().ensureActive()
                val label = try { documentDisplayName(context, uri).substringAfterLast('/').substringAfterLast('\\') }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { "" }
                LocalDocument(uri, label.ifBlank { "本机视频" })
            }
        }
        require(documents.size <= LOCAL_VIDEO_LIMIT)
        val files = linkedMapOf<String, LocalAnimeFile>()
        val ordered = documents.map { it.copy(name = it.name.takeLast(1024).filterNot(Char::isISOControl)) }
            .sortedWith(compareByNatural(LocalDocument::name))
        for ((index, document) in ordered.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (progress != null && ordered.size >= 8 && index % 8 == 0) progress(index, ordered.size)
            try {
                val file = localAnimeFile(context, document)
                if (file.key !in files) files[file.key] = file
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* Report unreadable or unsupported rows together, never expose a path. */ }
        }
        check(files.isNotEmpty())
        if (ordered.size >= 8) progress?.invoke(ordered.size, ordered.size)
        LocalVideoScan(LocalAnimeQueue(files.values.toList()), (if (folder) documents.size else paths.size) - files.size)
    }

    suspend fun initialize() {
        if (loaded) return
        val saved = try {
            withContext(Dispatchers.IO) {
                guard.withLock {
                    disk.all.mapNotNull { (key, value) ->
                        (value as? Long)?.takeIf { key.length == 64 && (it > 0 || it == LOCAL_VIDEO_FINISHED) }
                            ?.let { key to it }
                    }.toMap()
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { mutableSaveIssue.value = true; return }
        if (loaded) return
        mutablePositions.value = saved + mutablePositions.value
        loaded = true
    }

    fun replace(expected: LocalAnimeQueue?, next: LocalAnimeQueue?): Boolean = mutableQueue.compareAndSet(expected, next)

    fun save(key: String, position: Long) {
        if (mutablePositions.value[key] == position || position == 0L && key !in mutablePositions.value) return
        val updated = mutablePositions.value - key
        mutablePositions.value = if (position == 0L) updated else updated + (key to position)
        val snapshot = mutablePositions.value
        scope.launch(Dispatchers.IO) {
            try {
                guard.withLock {
                    // An old seek/save must never overwrite a newer checkpoint or a removal.
                    if (mutablePositions.value[key] != snapshot[key]) return@withLock
                    val editor = disk.edit()
                    if (position == 0L) editor.remove(key) else editor.putLong(key, position)
                    check(editor.commit())
                    mutableSaveIssue.value = false
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { mutableSaveIssue.value = true }
        }
    }
}
