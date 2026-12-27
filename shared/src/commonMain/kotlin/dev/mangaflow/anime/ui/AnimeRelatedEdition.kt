package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeRelatedSubject
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.todayAnimeSources

internal data class AnimeRelatedEdition(
    val entry: AnimeLibraryEntry,
    val checkpoint: AnimeWatchProgress?,
    val generation: String?,
)

/** A linked Bangumi reference can describe another edition. It never owns that edition's history. */
private fun AnimeLibraryEntry.relatedCheckpoint(
    state: AnimeScreenState, available: Map<String, String>,
): AnimeWatchProgress? {
    val row = resume ?: return null
    val id = subject.id
    if (row.completed || row.positionMs <= 0L || row.subjectId != id || row.sourceId !in available ||
        row.sourceId in excludedSourceIds || row.updatedAt <= (state.dismissedResume[id] ?: -1L) ||
        state.episodeProgress[row.episodeId] != row) return null
    return row
}

@Composable
internal fun rememberRelatedEditions(
    items: List<AnimeRelatedSubject>, state: AnimeScreenState, controller: AnimeController,
): Map<String, AnimeRelatedEdition> {
    if (items.isEmpty() || state.libraryReadUnavailable || state.library.isEmpty()) return emptyMap()
    val entries = remember(items, state.library) {
        val ids = items.mapTo(mutableSetOf()) { it.subject.id }
        state.library.filter { it.subject.id in ids && it.subject.canonicalBangumiId() != null }
    }
    if (entries.isEmpty()) return emptyMap()
    val listings by controller.extensions.state.collectAsStateWithLifecycle()
    val sources = remember(controller, listings) { todayAnimeSources(controller.builtInVideoSources, listings) }
    val queue = if (entries.any { it.resume?.localDownloadId != null }) rememberAnimeHistoryQueue(controller) else null
    return remember(entries, sources, queue, state.episodeProgress, state.dismissedResume) {
        entries.associate { entry ->
            val id = entry.subject.id
            val row = entry.relatedCheckpoint(state, sources)
            val generation = row?.let { queue?.generation(id, it) }
            id to AnimeRelatedEdition(entry,
                row?.takeIf { it.localDownloadId == null || generation != null }, generation)
        }
    }
}

/** Recheck after an asynchronous catalogue refresh, removal, restore or episode replacement. */
internal fun AnimeController.canResumeRelated(
    id: String, checkpoint: AnimeWatchProgress, generation: String?, epoch: Long,
): Boolean {
    val live = state.value
    if (live.libraryReadUnavailable || live.libraryRestoreEpoch != epoch) return false
    val entry = live.library.firstOrNull { it.subject.id == id && it.subject.canonicalBangumiId() != null } ?: return false
    val available = todayAnimeSources(builtInVideoSources, extensions.state.value)
    return entry.relatedCheckpoint(live, available) == checkpoint &&
        historyChoiceCurrent(id, checkpoint, epoch, latest = true) &&
        historyChoiceCurrent(id, checkpoint, epoch) &&
        (checkpoint.localDownloadId == null || generation != null && historyDownloadGeneration(id, checkpoint) == generation)
}

@Composable
internal fun AnimeRelatedEditionRow(
    item: AnimeRelatedSubject, edition: AnimeRelatedEdition?, active: Boolean, loadArtwork: Boolean,
    modifier: Modifier = Modifier, onOpen: (AnimeWatchProgress?) -> Unit,
) {
    val subject = item.subject
    val checkpoint = edition?.checkpoint
    val status = edition?.entry?.takeIf { it.followed }?.let { animeStatusLabel(it.status) }
    val subtitle = listOfNotNull(item.relation, animeSubjectSummary(subject), status)
        .filter(String::isNotBlank).joinToString(" · ")
    AnimeSubjectRow(subject, subtitle, modifier = modifier, onOpen = { if (active) onOpen(null) }, loadArtwork = loadArtwork,
        supporting = {
            if (edition != null && checkpoint != null) {
                val label = if (checkpoint.localDownloadId == null) "续看" else "离线续看"
                val episode = remember(edition) { animeWatchedEpisodeName(edition.entry, checkpoint) }
                MotionTextButton(onClick = { onOpen(checkpoint) }, enabled = active,
                    modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("$label · ${animeTime(checkpoint.positionMs)} · $episode",
                        style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        })
}
