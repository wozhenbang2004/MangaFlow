package dev.mangaflow.anime.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.anime.isHandoff
import dev.mangaflow.anime.cloud.CLOUD_SOURCE
import dev.mangaflow.anime.downloads.AnimeDownloadStatus
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus

/** Display projection only. A row may represent an older episode; mutations always use the real owner. */
internal class AnimeHistoryIndex(
    val owners: Map<String, AnimeLibraryEntry>,
    val bySubject: Map<String, List<AnimeWatchProgress>>,
) {
    val hasOffline by lazy { bySubject.values.any { rows -> rows.any { it.localDownloadId != null } } }
    val catalogue by lazy {
        owners.mapValues { (id, entry) ->
            entry.catalogDetail?.takeIf { it.subject.id == id }?.episodes.orEmpty()
                .filter { it.subjectId == id }.associateBy { it.id }
        }
    }

    val recent by lazy {
        bySubject.flatMap { (id, rows) ->
            val owner = owners.getValue(id)
            rows.map { if (it == owner.resume) owner else owner.copy(resume = it) }
        }.sortedWith(compareByDescending<AnimeLibraryEntry> { it.resume?.updatedAt }
            .thenBy { it.subject.id }.thenBy { it.resume?.episodeId })
    }
}

@Composable
internal fun rememberAnimeHistoryIndex(state: AnimeScreenState, pending: List<AnimeController.HistoryRemoval>) =
    remember(state.library, state.episodeProgress, state.libraryRestoreEpoch, pending) {
        val owners = state.library.associateBy { it.subject.id }
        val rows = mutableMapOf<String, MutableList<AnimeWatchProgress>>()
        val hiding = pending.filter { ticket ->
            val id = ticket.entry.subject.id
            if (ticket.snapshot.restoreEpoch != state.libraryRestoreEpoch) return@filter false
            val episode = ticket.episode
            if (episode == null) owners[id] == ticket.entry else {
                val current = state.episodeProgress[episode.episodeId]?.takeIf { it.subjectId == id } ?: owners[id]?.resume
                current == episode
            }
        }.groupBy { it.entry.subject.id }
        fun append(id: String, record: AnimeWatchProgress) {
            if (record.belongsToWatchHistory(id) && id in owners &&
                hiding[id]?.none { it.episode == null || it.episode.episodeId == record.episodeId } != false)
                rows.getOrPut(id) { mutableListOf() }.add(record)
        }
        for (record in state.episodeProgress.values) append(record.subjectId, record)
        for ((id, owner) in owners) {
            val resume = owner.resume ?: continue
            if (state.episodeProgress[resume.episodeId]?.subjectId != id) append(id, resume)
        }
        AnimeHistoryIndex(owners, rows)
    }

@Composable
internal fun rememberHistoryScope(index: AnimeHistoryIndex, range: Int, unfinished: Boolean, followed: Boolean): List<AnimeLibraryEntry> {
    val today = localToday()
    val zone = TimeZone.currentSystemDefault()
    val window = remember(range, today, zone) {
        val week = today.minusDays(6).atStartOfDayIn(zone).toEpochMilliseconds()
        val tomorrow = today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone).toEpochMilliseconds()
        when (range) {
            1 -> week until tomorrow
            2 -> today.minusDays(29).atStartOfDayIn(zone).toEpochMilliseconds() until tomorrow
            3 -> 1L until week
            else -> null
        }
    }
    return remember(index, window, unfinished, followed) {
        if (window == null && !unfinished && !followed) return@remember index.recent
        index.recent.filter { entry ->
            val row = entry.resume ?: return@filter false
            (!followed || entry.followed) && (!unfinished || !row.completed) &&
                (window == null || row.updatedAt in window)
        }
    }
}

internal data class AnimeHistoryFile(
    val subject: String,
    val episode: String,
    val asset: String,
    val source: String,
    val name: String,
    val edition: String,
    val status: AnimeDownloadStatus,
    val generation: String?,
)

internal data class AnimeHistoryQueue(
    val files: Map<String, AnimeHistoryFile> = emptyMap(),
    val loading: Boolean = false,
    val readIssue: Boolean = false,
) {
    private fun file(id: String, row: AnimeWatchProgress) = row.localDownloadId?.let { download ->
        files[download]?.takeIf { it.subject == id && it.episode == row.episodeId &&
            it.asset == row.assetId && it.source == row.sourceId }
    }

    fun generation(id: String, row: AnimeWatchProgress) = file(id, row)?.generation

    fun source(id: String, row: AnimeWatchProgress, state: AnimeScreenState): String {
        if (row.isHandoff) return if (row.sourceId == CLOUD_SOURCE) "跨端接力 · 网盘" else "跨端接力"
        val file = file(id, row)
        val name = file?.name?.takeIf { it.isNotBlank() } ?: animeSourceName(row.sourceId, state)
        if (row.localDownloadId == null) return name
        val label = when (file?.status) {
            AnimeDownloadStatus.COMPLETED -> if (file.generation != null) "离线" else "文件待核对"
            AnimeDownloadStatus.QUEUED, AnimeDownloadStatus.WAITING -> "等待下载"
            AnimeDownloadStatus.DOWNLOADING -> "下载中"
            AnimeDownloadStatus.PAUSED -> "下载暂停"
            AnimeDownloadStatus.FAILED -> "下载失败"
            null -> when {
                loading -> "读取下载中"
                readIssue -> "下载记录待核对"
                else -> "离线文件不可用"
            }
        }
        return listOfNotNull(label, name.takeIf { it.isNotBlank() }, file?.edition?.takeIf { it.isNotBlank() })
            .joinToString(" · ")
    }
}

/** Byte counters, speed and queue notices never rebuild the history search index. */
@Composable
internal fun rememberAnimeHistoryQueue(controller: AnimeController): AnimeHistoryQueue {
    val state = controller.downloads.state.collectAsStateWithLifecycle()
    val queue by remember(state) {
        derivedStateOf(structuralEqualityPolicy()) {
            val current = state.value
            val files = buildMap {
                for (row in current.entries) {
                    if (row.subject.id != row.episode.subjectId) continue
                    put(row.id, AnimeHistoryFile(row.subject.id, row.episode.id, row.assetId, row.sourceId,
                        row.sourceName, row.edition, row.status,
                        row.completedGeneration.takeIf { row.status == AnimeDownloadStatus.COMPLETED }))
                }
            }
            AnimeHistoryQueue(files, current.loading, current.readIssue != null)
        }
    }
    return queue
}
