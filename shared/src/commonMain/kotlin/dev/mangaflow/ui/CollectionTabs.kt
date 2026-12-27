package dev.mangaflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.TabMeasurements
import dev.mangaflow.ui.motion.rememberTabLabelPixels

/** One stable selection rail for collection filters. The action slot lives outside the viewport. */
@Composable
internal fun CollectionTabs(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    counts: List<Int?>? = null,
    unit: String = "部",
    descriptions: List<String> = labels,
    accent: Color = MaterialTheme.colorScheme.primary,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    if (labels.isEmpty()) return
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val captions = remember(descriptions, counts, unit) {
        descriptions.mapIndexed { i, name ->
            counts?.getOrNull(i)?.let { "$name，$it $unit" } ?: name
        }
    }
    val density = LocalDensity.current
    val pixels = rememberTabLabelPixels(labels, 14.sp, FontWeight.SemiBold, FontWeight.Medium)
    val cells = remember(pixels, density) {
        with(density) { pixels.map { maxOf(44.dp, it.toDp() + 12.dp) } }
    }
    val minimum = cells.fold(0.dp) { sum, width -> sum + width }
    // Count changes never displace a label. Drop the entire count column before
    // considering overflow, keeping its accessible name in both layouts.
    val number = 38.dp * scale
    BoxWithConstraints(modifier) {
        val withCounts = counts != null && maxWidth >= minimum + number * labels.size
        val extra = if (withCounts) number else 0.dp
        val natural = minimum + extra * labels.size
        val width = minOf(maxWidth, natural + 18.dp * scale * labels.size)
        val gap = extra + (width - natural).coerceAtLeast(0.dp) / labels.size
        val fit = remember(cells, gap, pixels) { TabMeasurements(pixels, cells.map { it + gap }) }
        SectionTabViewport(selected, labels.size, natural, Modifier.width(width), enabled, cells = fit.cells) { rail ->
            MotionTabs(selected, labels, onSelect, Modifier.width(rail),
                controlHeight = 44.dp, treatment = MotionTabTreatment.Underline, fontSize = 14.sp,
                foreground = accent, indicator = accent, muted = muted, selectionVisible = selected in labels.indices,
                tooltips = captions, enabled = enabled, selectedFontWeight = FontWeight.SemiBold, measurements = fit,
                itemContent = { index, chosen, ink ->
                    Row(Modifier.clearAndSetSemantics { contentDescription = captions[index] },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(labels[index], fontSize = 14.sp, maxLines = 1, color = ink,
                            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium)
                        if (withCounts) Box(Modifier.width(32.dp * scale), contentAlignment = Alignment.CenterStart) {
                            counts?.getOrNull(index)?.let { n ->
                                Text(if (n > 999) "999+" else n.toString(), color = if (chosen) accent else muted,
                                    fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                })
        }
    }
}
