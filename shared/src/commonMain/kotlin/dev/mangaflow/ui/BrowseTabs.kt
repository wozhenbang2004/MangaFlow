package dev.mangaflow.ui

import dev.mangaflow.ui.platform.*

import dev.mangaflow.platform.*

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
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment

private val BrowseTabSize = 14.sp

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
    overArtwork: Boolean = false, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    MotionTabs(
        selected = selected,
        labels = labels,
        onSelect = onSelect,
        modifier = modifier,
        foreground = if (overArtwork) DiscoverySceneInk else colors.onSurface,
        muted = if (overArtwork) DiscoverySceneMuted.copy(alpha = .80f) else colors.onSurfaceVariant,
        indicator = if (overArtwork) DiscoverySceneInk.copy(alpha = .88f) else colors.onSurface.copy(alpha = .10f),
        controlHeight = 44.dp,
        treatment = if (overArtwork) MotionTabTreatment.Underline else MotionTabTreatment.Soft,
        selectionBackdrop = if (overArtwork) null else backdrop,
        fontSize = fontSize,
        indicatorHeight = if (overArtwork) 2.dp else indicatorHeight,
        selectedFontWeight = FontWeight.SemiBold,
        unselectedFontWeight = FontWeight.Normal,
    )
}
