package dev.mangaflow.anime.downloads

import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimePlaybackAsset
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.player.AnimeLocalMedia
import dev.mangaflow.platform.PlatformContext

enum class AnimeDownloadStatus { QUEUED, DOWNLOADING, WAITING, PAUSED, COMPLETED, FAILED }

internal const val DEFAULT_ANIME_DOWNLOAD_PARALLELISM = 1
internal val animeDownloadParallelismChoices = 1..4
internal const val DEFAULT_HLS_SEGMENTS_PER_EPISODE = 1
internal const val ANIME_MEDIA_TRANSFER_LIMIT = 4
internal val animeHlsSegmentParallelismChoices = 1..ANIME_MEDIA_TRANSFER_LIMIT

/** A healthy original is not changed simply because another download recipe was selected. */
internal sealed interface AnimeDownloadEnqueueResult {
    val id: String
    data class Queued(override val id: String) : AnimeDownloadEnqueueResult
    data class AlreadySaved(override val id: String, val completedGeneration: String) : AnimeDownloadEnqueueResult
}

data class AnimeDownloadEntry(
    val id: String,
    val subject: AnimeSubject,
    val episode: AnimeEpisode,
    val sourceId: String,
    val sourceName: String,
    val sourceEpisodeId: String,
    val assetId: String,
    val edition: String,
    val sourceRevision: String,
    val sessionEpoch: Long,
    val status: AnimeDownloadStatus,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long? = null,
    val completedFiles: Int = 0,
    val totalFiles: Int? = null,
    val error: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    /** Null keeps the legacy global after-download preference. */
    val postAction: AnimeDownloadPostAction? = null,
    /** The validated completed original represented by this row, not the stable download ID. */
    internal val completedGeneration: String? = null,
    /** Current transfer owner for UI commands, including incomplete files. Never persisted separately. */
    internal val taskGeneration: String? = null,
)

sealed interface AnimeDownloadReadIssue {
    data object Partial : AnimeDownloadReadIssue
    data class Unavailable(val detail: String) : AnimeDownloadReadIssue
}

data class AnimeDownloadsState(
    val entries: List<AnimeDownloadEntry> = emptyList(),
    val loading: Boolean = true,
    val notice: String? = null,
    /** Whether this process could read the stored records, independent from action or scheduling notices. */
    val readIssue: AnimeDownloadReadIssue? = null,
    /** The preferred count of independently downloaded episodes, not connections within one file. */
    val concurrentEpisodes: Int = DEFAULT_ANIME_DOWNLOAD_PARALLELISM,
    /** Includes cancelled or completed writers still closing their exact files/transport. */
    val occupiedSlots: Int = 0,
    /** Preferred per-episode HLS resource concurrency, captured for each new HLS attempt. */
    val hlsSegmentsPerEpisode: Int = DEFAULT_HLS_SEGMENTS_PER_EPISODE,
)

data class AnimeDownloadCapabilities(
    val progressiveFiles: Boolean = true,
    val videoContainers: Set<String> = setOf("MP4", "MKV", "WebM", "TS"),
    /** Finite, unencrypted TS/fMP4 playlists, including one video variant with a declared default audio rendition. */
    val staticHls: Boolean = true,
    val systemBackgroundExecution: Boolean = false,
    val processBackgroundExecution: Boolean = false,
)

internal expect fun animeOfflineVideoContainers(): Set<String>
internal expect fun animeSystemDownloadExecution(): Boolean
internal expect fun animeProcessDownloadExecution(): Boolean
internal expect fun scheduleAnimeDownloadExecution(context: PlatformContext, recover: Boolean)

data class AnimeDownloadedPlayback(
    val subject: AnimeSubject,
    val episode: AnimeEpisode,
    val asset: AnimePlaybackAsset,
    val localMedia: AnimeLocalMedia,
)
