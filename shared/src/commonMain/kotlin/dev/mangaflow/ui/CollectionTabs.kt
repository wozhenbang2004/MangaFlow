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
    // Reserve a consistent width for counts across updates and changes of selection.
    val slot = maxOf(54.dp, (labels.maxOf { it.length } * 14 + 18).dp) * scale
    val numbered = slot + 38.dp * scale
    BoxWithConstraints(modifier) {
        val room = minOf(maxWidth, numbered * labels.size)
        val withCounts = counts != null && room >= numbered * labels.size
        val width = if (withCounts) room else minOf(room, (slot + 16.dp * scale) * labels.size)
        SectionTabViewport(selected, labels.size, slot * labels.size, Modifier.width(width), enabled) { rail ->
            MotionTabs(selected, labels, onSelect, Modifier.width(rail),
                controlHeight = 44.dp, treatment = MotionTabTreatment.Underline, fontSize = 14.sp,
                foreground = accent, indicator = accent, muted = muted,
                tooltips = captions, enabled = enabled, selectedFontWeight = FontWeight.SemiBold,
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
