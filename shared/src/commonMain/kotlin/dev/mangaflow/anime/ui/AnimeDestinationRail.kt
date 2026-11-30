package dev.mangaflow.anime.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.mangaflow.ui.DestinationTabs
import dev.mangaflow.ui.GlassTabChoice

internal val AnimeEpisodeGroupDestinations = listOf(
    GlassTabChoice("正片", Icons.Outlined.Movie),
    GlassTabChoice("特别篇", Icons.Outlined.StarOutline),
)

@Composable
internal fun AnimeDestinationRail(destinations: List<GlassTabChoice>, selected: Int, active: Boolean,
    onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
    foreground: Color = MaterialTheme.colorScheme.onSurface, muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    solidGround: Color = MaterialTheme.colorScheme.surface) {
    DestinationTabs(destinations, selected, onSelect, modifier, enabled = active,
        foreground = foreground, muted = muted, solidGround = solidGround)
}
