package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs

@Composable
internal fun GalgameIconRail(
    selected: Int,
    labels: List<String>,
    icons: List<ImageVector>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    slot: Dp = 48.dp,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val longest = labels.maxOf { measurer.measure(it, style, maxLines = 1).size.width }
    val naturalLabelWidth = with(density) { longest.toDp() } + 2.dp
    val current = selected.coerceIn(labels.indices)
    val scroll = rememberScrollState()
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val labelGap = 6.dp
        val labelWidth = minOf(naturalLabelWidth, (maxWidth - slot - labelGap).coerceAtLeast(0.dp))
        val railWidth = slot * labels.size
        val viewport = (maxWidth - labelWidth - labelGap).coerceIn(0.dp, railWidth)
        LaunchedEffect(viewport, current, slot, density) {
            val target = with(density) {
                val start = (slot * current).roundToPx()
                val end = (slot * (current + 1)).roundToPx()
                when {
                    start < scroll.value -> start
                    end > scroll.value + viewport.roundToPx() -> end - viewport.roundToPx()
                    else -> scroll.value
                }.coerceAtLeast(0)
            }
            if (target != scroll.value) scroll.scrollTo(target)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(labelGap), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(viewport).horizontalScroll(scroll)) {
                MotionTabs(current, labels, onSelect, modifier = Modifier.width(railWidth).focusGroup(),
                    foreground = foreground, muted = if (highContrast) foreground else muted,
                    treatment = MotionTabTreatment.Underline, indicator = Color.Transparent,
                    controlHeight = slot, fontSize = 11.sp, tooltips = labels,
                    itemContent = { index, active, tint ->
                        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                            if (active) Box(Modifier.size(30.dp).background(
                                foreground.copy(alpha = if (highContrast) .22f else .14f), RoundedCornerShape(9.dp)))
                            Icon(icons[index], contentDescription = labels[index], modifier = Modifier.size(18.dp), tint = tint)
                            if (active) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp)
                                .size(9.dp, 1.5.dp).background(foreground, RoundedCornerShape(1.dp)))
                        }
                    })
            }
            Text(labels[current], modifier = Modifier.width(labelWidth).clearAndSetSemantics { },
                color = foreground, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
