package dev.mangaflow.anime.downloads

import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeEpisodeKind
import dev.mangaflow.anime.AnimePlaybackAsset
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.player.AnimeLocalMedia
import dev.mangaflow.anime.cloud.CLOUD_SHARE_SOURCE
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
    /** The original manifest is intact. Its files may be available again after a storage remount. */
    internal val canRecheck: Boolean = false,
    /** Previously saved drive subtitles that are missing from this device at the last check. */
    internal val missingSubtitleCount: Int = 0,
)

/** A local playback session is tied to the exact downloaded original, even when
 * the native engine is displaying an enhanced derivative of that original. */
internal class AnimeOfflineSeries(val original: AnimeDownloadEntry, val filesOnly: Boolean) {
    fun choices(rows: List<AnimeDownloadEntry>): Map<String, AnimeDownloadEntry> {
        val choices = mutableMapOf<String, AnimeDownloadEntry>()
        val ambiguous = mutableSetOf<String>()
        for (row in rows) {
            if (row.status != AnimeDownloadStatus.COMPLETED || row.completedGeneration == null ||
                row.subject.id != original.subject.id || row.episode.subjectId != original.subject.id ||
                row.sourceId != original.sourceId || row.sourceRevision != original.sourceRevision ||
                row.sourceId == CLOUD_SHARE_SOURCE && row.sourceName != original.sourceName ||
                row.sessionEpoch != original.sessionEpoch || row.edition != original.edition) continue
            val episode = row.episode.id
            if (episode == original.episode.id) {
                if (row.id == original.id && row.completedGeneration == original.completedGeneration) choices[episode] = row
            } else if (episode !in ambiguous && choices.put(episode, row) != null) {
                // More than one asset matches this edition. Never let arrival order choose one.
                choices.remove(episode)
                ambiguous += episode
            }
        }
        return choices
    }

    fun canAdvance(next: AnimeEpisode, catalogue: List<AnimeEpisode>): Boolean {
        val current = original.episode
        // A generic share lacks a stable series/account binding. A directory made
        // only of files can omit intervening episodes or include duplicate numbers.
        if (original.sourceId == CLOUD_SHARE_SOURCE || current.subjectId != next.subjectId ||
            current.kind != next.kind || current.id == next.id) return false
        if (current.kind == AnimeEpisodeKind.MAIN && next.number > current.number + 1.0) return false
        if (!filesOnly) return true
        return current.kind == AnimeEpisodeKind.MAIN && current.number > 0 && current.number % 1.0 == 0.0 &&
            next.number == current.number + 1.0 && catalogue.count { it.kind == current.kind &&
                (it.number == current.number || it.number == next.number) } == 2
    }

    fun localEpisodes(rows: List<AnimeDownloadEntry>): List<AnimeEpisode> =
        choices(rows).values.map { it.episode }.sortedWith(compareBy<AnimeEpisode> { it.kind.ordinal }
            .thenBy { it.number }.thenBy { it.id })
}

internal fun AnimeDownloadEntry.represents(episode: AnimeEpisode): Boolean =
    subject.id == episode.subjectId && this.episode.subjectId == episode.subjectId &&
        this.episode.id == episode.id && this.episode.kind == episode.kind && this.episode.number == episode.number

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
