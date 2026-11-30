package dev.mangaflow.galgame

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import dev.mangaflow.ui.DestinationTabs
import dev.mangaflow.ui.GlassTabChoice

@Composable
internal fun GalgameIconRail(
    selected: Int,
    labels: List<String>,
    icons: List<ImageVector>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val choices = remember(labels, icons) { labels.zip(icons, ::GlassTabChoice) }
    DestinationTabs(choices, selected, onSelect, modifier, enabled, foreground, muted)
}
