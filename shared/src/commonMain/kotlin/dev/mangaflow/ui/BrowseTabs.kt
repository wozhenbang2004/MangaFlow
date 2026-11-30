package dev.mangaflow.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.DiscoveryMode
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment

private val BrowseTabSize = 14.sp
private val DiscoveryDestinationIcons = DiscoveryMode.entries.map { mode ->
    when (mode) {
        DiscoveryMode.RECOMMENDED -> Icons.Outlined.Explore
        DiscoveryMode.RANKING -> Icons.Outlined.Leaderboard
        DiscoveryMode.LATEST -> Icons.Outlined.NewReleases
    }
}

@Composable
internal fun DiscoveryModeRail(selected: DiscoveryMode, labels: List<String>, overArtwork: Boolean,
    modifier: Modifier, onSelect: (DiscoveryMode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val choices = remember(labels) { labels.zip(DiscoveryDestinationIcons, ::GlassTabChoice) }
    DestinationTabs(choices, selected.ordinal, { onSelect(DiscoveryMode.entries[it]) }, modifier,
        foreground = if (overArtwork) DiscoverySceneInk else colors.onSurface,
        muted = if (overArtwork) DiscoverySceneMuted else colors.onSurfaceVariant,
        solidGround = if (overArtwork) DiscoverySceneBase else colors.surface)
}

@Composable
internal fun rememberBrowseTabInk(labels: List<String>, fontSize: TextUnit = BrowseTabSize, inset: Dp = 4.dp): HeaderInkCells {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.copy(fontSize = fontSize)
    val cells by remember(labels, density, measurer, style, inset) {
        derivedStateOf {
            val sizes = labels.map { label ->
                val normal = measurer.measure(label, style.copy(fontWeight = FontWeight.Normal), maxLines = 1).size
                val bold = measurer.measure(label, style.copy(fontWeight = FontWeight.SemiBold), maxLines = 1).size
                with(density) { DpSize(maxOf(normal.width, bold.width).toDp(), maxOf(normal.height, bold.height).toDp()) }
            }
            HeaderInkCells(inset, sizes, wraps = density.fontScale > 1.3f)
        }
    }
    return cells
}

/** Keep the compact toolbar geometry while sharing interruptible, draw-time tab motion. */
@Composable
internal fun BrowseTabs(selected: Int, labels: List<String>, backdrop: HazeState? = null, modifier: Modifier = Modifier,
    fontSize: TextUnit = BrowseTabSize,
    overArtwork: Boolean = false, quiet: Boolean = false, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val foreground = if (overArtwork) DiscoverySceneInk else colors.onSurface
    MotionTabs(
        selected = selected,
        labels = labels,
        onSelect = onSelect,
        modifier = modifier,
        foreground = foreground,
        muted = when {
            highContrast -> foreground
            overArtwork -> DiscoverySceneMuted
            else -> colors.onSurfaceVariant
        },
        indicator = if (highContrast) foreground else foreground.copy(alpha = if (quiet) .76f else .92f),
        controlHeight = 44.dp,
        treatment = MotionTabTreatment.Underline,
        selectionBackdrop = if (quiet || overArtwork) null else backdrop,
        fontSize = fontSize,
        indicatorHeight = if (quiet && !highContrast) 1.5.dp else 2.dp,
        selectedFontWeight = FontWeight.SemiBold,
        unselectedFontWeight = FontWeight.Normal,
    )
}
