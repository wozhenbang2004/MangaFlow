package dev.mangaflow.anime.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.anime.isHandoff
import dev.mangaflow.ui.MediaCoverSection
import dev.mangaflow.ui.MediaDetailTrail

/** This only moves the directory. Resolving a source remains an explicit play action. */
@Composable
internal fun AnimeDetailTrail(
    target: AnimeEpisode,
    checkpoint: AnimeWatchProgress?,
    next: Boolean,
    saved: Boolean,
    group: List<AnimeEpisode>,
    groupLabel: String,
    completed: Set<String>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onLocate: () -> Unit,
) {
    val clock = checkpoint?.takeIf {
        it.subjectId == target.subjectId && it.episodeId == target.id && !it.completed && it.positionMs > 0L
    }
    val title = remember(target, next, saved) {
        val context = when {
            next -> "下一集"
            saved -> "上次观看"
            else -> "待播"
        }
        val label = animeEpisodeLabel(target)
        listOfNotNull("$context · $label", animeEpisodeSubtitle(target)).joinToString(" · ")
    }
    val detail: String
    val fraction: Float?
    if (clock != null) {
        val origin = when {
            clock.localDownloadId != null -> "离线记录"
            clock.isHandoff -> "跨端接力"
            else -> null
        }
        val duration = clock.durationMs.takeIf { it >= clock.positionMs }
        val time = animeTime(clock.positionMs) + duration?.let { " / " + animeTime(it) }.orEmpty()
        detail = listOfNotNull("看至 $time", origin).joinToString(" · ")
        fraction = if (duration == null) null else animeWatchFraction(clock)
    } else {
        // Count the full catalogue section, independent of the current search, filter or order.
        val watched = remember(group, completed) {
            if (completed.isEmpty()) 0 else group.count { it.id in completed }
        }
        detail = if (watched > 0) "$groupLabel · 已看 $watched / ${group.size} 集"
            else "$groupLabel · ${group.size} 集"
        fraction = if (watched > 0) watched.toFloat() / group.size else null
    }
    key(target.subjectId, target.id) {
        MediaDetailTrail(MediaCoverSection.ANIME, title, detail, modifier, fraction = fraction, enabled = enabled,
            actionLabel = "定位到" + animeEpisodeLabel(target), onClick = onLocate)
    }
}
