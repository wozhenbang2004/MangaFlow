package dev.mangaflow.ui

import dev.mangaflow.ui.platform.*

import dev.mangaflow.platform.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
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
private val DiscoveryModeCaptionSize = 10.sp

@Composable
internal fun discoveryModeRailHeight(): Dp = with(LocalDensity.current) {
    maxOf(44.dp, 29.dp + DiscoveryModeCaptionSize.toDp() * 1.3f)
}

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
    val railHeight = discoveryModeRailHeight()
    MotionTabs(selected.ordinal, labels, onSelect = { onSelect(modes[it]) }, modifier = modifier,
        foreground = foreground, muted = secondary, indicator = Color.Transparent,
        controlHeight = railHeight, treatment = MotionTabTreatment.Underline,
        fontSize = DiscoveryModeCaptionSize, tooltips = labels,
        itemContent = { index, active, ink ->
            val icon = when (modes[index]) {
                DiscoveryMode.RECOMMENDED -> Icons.Outlined.Explore
                DiscoveryMode.RANKING -> Icons.Outlined.Leaderboard
                DiscoveryMode.LATEST -> Icons.Outlined.NewReleases
            }
            Column(Modifier.height(railHeight), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(28.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(26.dp).background(
                        if (active) foreground.copy(alpha = if (highContrast) .24f else .12f) else Color.Transparent,
                        CircleShape), contentAlignment = Alignment.Center) {
                        Icon(icon, labels[index], Modifier.size(18.dp), tint = ink)
                    }
                }
                if (active) Text(labels[index], Modifier.clearAndSetSemantics { }, color = foreground,
                    fontSize = DiscoveryModeCaptionSize, lineHeight = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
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
