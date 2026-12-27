package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeDiscoveryFormat
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeRelatedSubject
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton

internal data class AnimeRelatedEdition(
    val entry: AnimeLibraryEntry,
    val checkpoint: AnimeWatchProgress?,
    val generation: String?,
    val status: String?,
)

@Composable
internal fun AnimeRelatedHeading(title: String, subtitle: String?, modifier: Modifier = Modifier, refresh: (() -> Unit)?) {
    AnimeSectionTitle(title, subtitle, modifier) {
        if (refresh != null) MotionIconButton(onClick = refresh, modifier = Modifier.size(44.dp), tooltip = "刷新$title") {
            Icon(Icons.Outlined.Refresh, "刷新$title", Modifier.size(18.dp))
        }
    }
}

/** A linked Bangumi reference can describe another edition. It never owns that edition's history. */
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
    val files = if (entries.any { it.resume?.localDownloadId != null })
        controller.downloads.playable.collectAsStateWithLifecycle().value else null
    return remember(controller, entries, state.sourceExtensions, files, state.episodeProgress, state.dismissedResume,
        state.libraryRestoreEpoch) {
        entries.associate { entry ->
            val id = entry.subject.id
            val observed = controller.catalogueCheckpoint(id, state.libraryRestoreEpoch)?.takeIf { it.row == entry.resume }
            val row = observed?.row
            val checkpoint = observed?.takeIf { it.issue == null }?.row?.takeIf { !it.completed && it.subjectId == id &&
                state.episodeProgress[it.episodeId] == it }
            val status = when {
                row == null -> null
                row.completed -> "看完 · " + animeWatchedEpisodeName(entry, row)
                else -> observed?.issue
            }
            id to AnimeRelatedEdition(entry, checkpoint, observed?.fileGeneration, status)
        }
    }
}

/** Recheck after an asynchronous catalogue refresh, removal, restore or episode replacement. */
internal fun AnimeController.canResumeRelated(
    id: String, checkpoint: AnimeWatchProgress, generation: String?, epoch: Long,
): Boolean {
    val live = state.value
    if (live.libraryReadUnavailable || live.libraryRestoreEpoch != epoch) return false
    val current = catalogueCheckpoint(id, epoch) ?: return false
    return current.entry.subject.canonicalBangumiId() != null && current.issue == null &&
        !checkpoint.completed && checkpoint.subjectId == id && live.episodeProgress[checkpoint.episodeId] == checkpoint &&
        current.row == checkpoint && current.fileGeneration == generation
}

@Composable
internal fun AnimeRelatedEditionRow(
    item: AnimeRelatedSubject, edition: AnimeRelatedEdition?, active: Boolean, loadArtwork: Boolean,
    modifier: Modifier = Modifier, onOpen: (AnimeWatchProgress?) -> Unit,
) {
    val subject = item.subject
    val checkpoint = edition?.checkpoint
    val status = edition?.entry?.takeIf { it.followed }?.let { animeStatusLabel(it.status) }
    val subtitle = remember(item, status, edition?.status) {
        val format = when (subject.format) {
            AnimeDiscoveryFormat.MOVIE -> "电影"
            AnimeDiscoveryFormat.SPECIAL -> "特别篇"
            AnimeDiscoveryFormat.SHORT -> "短片"
            else -> null
        }
        listOfNotNull(item.relation, subject.year?.toString(), format,
            subject.episodeCount?.takeIf { it > 0 && subject.format != AnimeDiscoveryFormat.MOVIE }?.let { "$it 集" },
            status, edition?.status, subject.originalTitle.takeIf {
                it.isNotBlank() && !it.equals(subject.title, ignoreCase = true)
            }).filter(String::isNotBlank).distinct().joinToString(" · ")
    }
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
