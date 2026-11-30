package dev.mangaflow.ui

import dev.mangaflow.ui.platform.*

import dev.mangaflow.platform.*

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.Icon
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
internal val DiscoveryModeHitWidth = 44.dp

/** Destination glyphs share one fixed rail while the active pane owns the viewport. */
@Composable
internal fun DiscoveryModeRail(selected: DiscoveryMode, labels: List<String>, overArtwork: Boolean,
    modifier: Modifier, onSelect: (DiscoveryMode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val foreground = if (overArtwork) DiscoverySceneInk else colors.onSurface
    val secondary = when {
        highContrast -> foreground
        overArtwork -> DiscoverySceneMuted
        else -> colors.onSurfaceVariant
    }
    val modes = DiscoveryMode.entries
    MotionTabs(selected.ordinal, labels, onSelect = { onSelect(modes[it]) }, modifier = modifier,
        foreground = foreground, muted = secondary, indicator = foreground.copy(alpha = if (highContrast) 1f else .75f),
        controlHeight = 44.dp, indicatorHeight = 1.5.dp, treatment = MotionTabTreatment.Underline,
        fontSize = 10.sp, tooltips = labels,
        itemContent = { index, active, ink ->
            val icon = when (modes[index]) {
                DiscoveryMode.RECOMMENDED -> Icons.Outlined.Explore
                DiscoveryMode.RANKING -> Icons.Outlined.Leaderboard
                DiscoveryMode.LATEST -> Icons.Outlined.NewReleases
            }
            Icon(icon, labels[index], Modifier.size(if (active) 21.dp else 17.dp), tint = ink)
        })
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
internal fun BrowseTabs(selected: Int, labels: List<String>, backdrop: HazeState, modifier: Modifier = Modifier,
    fontSize: TextUnit = BrowseTabSize, indicatorHeight: Dp? = null,
    overArtwork: Boolean = false, quiet: Boolean = false, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val foreground = if (overArtwork) DiscoverySceneInk else colors.onSurface
    val understated = overArtwork || quiet
    MotionTabs(
        selected = selected,
        labels = labels,
        onSelect = onSelect,
        modifier = modifier,
        foreground = foreground,
        muted = when {
            highContrast && quiet -> foreground
            overArtwork -> DiscoverySceneMuted.copy(alpha = if (quiet) .94f else .80f)
            else -> colors.onSurfaceVariant
        },
        indicator = if (understated) foreground.copy(alpha = if (quiet && !highContrast) .68f else .88f)
            else colors.onSurface.copy(alpha = .10f),
        controlHeight = 44.dp,
        treatment = if (understated) MotionTabTreatment.Underline else MotionTabTreatment.Soft,
        selectionBackdrop = if (understated) null else backdrop,
        fontSize = fontSize,
        indicatorHeight = if (quiet) 1.5.dp else if (overArtwork) 2.dp else indicatorHeight,
        selectedFontWeight = FontWeight.SemiBold,
        unselectedFontWeight = FontWeight.Normal,
    )
}
