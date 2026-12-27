package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.ui.motion.MotionIconButton

/** Keep elapsed time independent of title truncation. A checkpoint is never
 * inferred from the catalogue's duration or the episode's place in a season. */
@Composable
internal fun AnimeShelfBookmark(episode: String, record: AnimeWatchProgress, compact: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Text(episode, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
    val stamp = if (compact && !record.completed) animeTime(record.positionMs) else animeWatchPosition(record)
    Text(stamp, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
        color = if (record.completed) colors.onSurfaceVariant else colors.primary,
        maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
}

/** The full jacket stays unobscured. Management sits beside the position with
 * its own touch target. The row and grid share activation and keyboard handling. */
@Composable
internal fun AnimeShelfCover(
    entry: AnimeLibraryEntry,
    episode: String?,
    facts: String,
    action: String,
    active: Boolean,
    ratings: Boolean,
    loadArtwork: Boolean,
    manage: (() -> Unit)?,
    modifier: Modifier,
) {
    val subject = entry.subject
    val title = subject.title.ifBlank { subject.originalTitle.ifBlank { "未命名番剧" } }
    val progress = entry.resume?.takeIf { episode != null }
    val colors = MaterialTheme.colorScheme
    Column(modifier.padding(4.dp)) {
        AnimePoster(entry, Modifier.fillMaxWidth().aspectRatio(2f / 3f), loadArtwork = loadArtwork)
        Box(Modifier.fillMaxWidth().height(9.dp), contentAlignment = Alignment.CenterStart) {
            if (progress != null && !progress.completed) animeWatchFraction(progress)?.let { amount ->
                key(progress.episodeId) { AnimeWatchProgressLine(amount) }
            }
        }
        Text(title, style = animeWorkTitleStyle(), minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (progress != null && episode != null) {
                    AnimeShelfBookmark(episode, progress, compact = true)
                } else {
                    val summary = animeSubjectSummary(subject)
                    Text(summary.ifBlank { "尚未观看" }, style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (manage != null) MotionIconButton(onClick = manage, enabled = active, modifier = Modifier.size(44.dp),
                tooltip = "管理《$title》") {
                Icon(Icons.Outlined.MoreHoriz, "管理《$title》", Modifier.size(20.dp))
            }
        }
        val detail = listOfNotNull(action.takeIf { progress?.completed == true },
            facts.takeIf { it.isNotBlank() }).joinToString(" · ")
        if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (ratings) AnimeSubjectRatings(subject, enabled = active && loadArtwork)
    }
}
