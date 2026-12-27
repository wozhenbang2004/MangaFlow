package dev.mangaflow.ui

import dev.mangaflow.ui.platform.*

import dev.mangaflow.platform.*

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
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

internal data class BrowseRail(
    val width: Dp = 0.dp, val height: Dp = 44.dp, val stacked: Boolean = false, val menu: Boolean = false,
)

/** Reserve the search and recent-history slots before history hydrates. Measure
 * regular and selected labels on the same baseline, including scaled fonts. */
@Composable
internal fun rememberBrowseRail(width: Dp, ink: HeaderInkCells, tools: Dp): BrowseRail {
    val insets = screenFitContentInsets()
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val sides = with(density) { (insets.getLeft(density, direction) + insets.getRight(density, direction)).toDp() }
    return remember(width, sides, ink, tools, density) {
        val area = (width - sides - 16.dp).coerceAtLeast(1.dp)
        val line = area - 44.dp - 12.dp - tools
        val text = ink.ink.maxOfOrNull { it.width } ?: 0.dp
        val height = maxOf(44.dp, (ink.ink.maxOfOrNull { it.height } ?: 0.dp) + 12.dp,
            with(density) { BrowseTabSize.toDp() * 1.3f + 16.dp })
        val required = maxOf(44.dp, text + 12.dp) * ink.ink.size + ink.inset * 2
        val natural = maxOf(52.dp, text + 24.dp) * ink.ink.size + ink.inset * 2
        val trigger = maxOf(72.dp, text + 40.dp)
        val stacked = line < minOf(trigger, required)
        val room = if (stacked) area else line
        val menu = room < required
        // A stacked row must still exceed the header's single-row threshold.
        BrowseRail(if (stacked) area else minOf(room, if (menu) trigger + 12.dp else natural), height, stacked, menu)
    }
}

@Composable
internal fun BrowseTabs(selected: Int, labels: List<String>, backdrop: HazeState, modifier: Modifier = Modifier,
    rail: BrowseRail = BrowseRail(), enabled: Boolean = true, onSelect: (Int) -> Unit) {
    if (rail.menu) {
        ChoiceMenu(labels, selected, onSelect, enabled, modifier, height = rail.height,
            accent = MaterialTheme.colorScheme.onSurface)
        return
    }
    MotionTabs(
        selected = selected,
        labels = labels,
        onSelect = onSelect,
        modifier = modifier,
        foreground = MaterialTheme.colorScheme.onSurface,
        controlHeight = rail.height,
        enabled = enabled,
        treatment = MotionTabTreatment.Soft,
        selectionBackdrop = backdrop,
        fontSize = BrowseTabSize,
        selectedFontWeight = FontWeight.SemiBold,
        unselectedFontWeight = FontWeight.Normal,
        itemContent = { index, chosen, ink ->
            Text(labels[index], color = ink, fontSize = BrowseTabSize, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
        },
    )
}
