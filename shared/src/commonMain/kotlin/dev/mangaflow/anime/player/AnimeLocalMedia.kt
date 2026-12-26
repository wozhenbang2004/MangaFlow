package dev.mangaflow.anime.player

import dev.mangaflow.anime.AnimePlaybackAsset
import dev.mangaflow.anime.AnimeSubtitle
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.StorageLock
import kotlinx.atomicfu.locks.synchronized

/** A store-issued capability. Arbitrary file URLs never enter the online playback path. */
class AnimeLocalMedia internal constructor(
    val downloadId: String,
    private val assetId: String,
    private val episodeId: String,
    private val sourceId: String,
    private val sourceEpisodeId: String,
    private val sourceRevision: String,
    private val sessionEpoch: Long,
    private val edition: String,
    val enhancedVersion: Boolean = false,
    private val completedDownloadGeneration: String? = null,
    private val downloadRecipeReceipt: String? = null,
    private val opener: () -> AnimeLocalMediaLease,
) {
    internal fun matchesDownloadHandoff(receipt: String, generation: String): Boolean =
        downloadRecipeReceipt == receipt && completedDownloadGeneration == generation

    internal fun matchesManualOriginal(generation: String): Boolean =
        completedDownloadGeneration == generation

    internal fun acquire(asset: AnimePlaybackAsset): AnimeLocalMediaLease {
        require(asset.id == assetId && asset.episodeId == episodeId && asset.sourceId == sourceId &&
            asset.sourceEpisodeId == sourceEpisodeId && asset.sourceRevision == sourceRevision &&
            asset.sessionEpoch == sessionEpoch && asset.edition == edition) {
            "离线媒体与当前剧集或来源不匹配"
        }
        return opener()
    }
}

internal data class AnimeLocalResource(
    val file: StorageFile, val mimeType: String, val size: Long, val label: String? = null,
)

private val offlineSubtitleName = Regex("""subtitle[0-9]{3}\.(?:srt|ass|ssa|vtt)""")

/** A seekable, already opened document descriptor. Only the issuing lease can read from it. */
internal interface AnimeDocumentVideo : AutoCloseable {
    val size: Long
    val mime: String
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

/** The lease keeps these exact completed files alive until the native player releases them. */
internal class AnimeLocalMediaLease(
    val entryName: String,
    val resources: Map<String, AnimeLocalResource>,
    val document: AnimeDocumentVideo? = null,
    private val release: () -> Unit,
) : AutoCloseable {
    val entry: AnimeLocalResource get() = checkNotNull(resources[entryName])

    // Only store-issued local names are addressable. A display label never becomes a file path.
    fun subtitles(location: (String, AnimeLocalResource) -> String): List<AnimeSubtitle> =
        resources.keys.filter(offlineSubtitleName::matches).sorted().map { name ->
            val resource = resources.getValue(name)
            AnimeSubtitle(name, location(name, resource), resource.label?.takeIf(String::isNotBlank) ?: name,
                mimeType = resource.mimeType)
        }

    private val lock = StorageLock()
    private var closed = false
    override fun close() {
        val shouldRelease = synchronized(lock) { if (closed) false else { closed = true; true } }
        if (shouldRelease) release()
    }
}
