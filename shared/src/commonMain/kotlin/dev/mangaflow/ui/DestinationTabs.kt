package dev.mangaflow.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs

private val DestinationGlyph = 18.dp
private val DestinationGap = 5.dp
private val DestinationFontSize = 12.sp
private val DestinationLineHeight = 16.sp

@Composable
private fun destinationLabelStyle() = MaterialTheme.typography.labelMedium.copy(
    fontSize = DestinationFontSize, lineHeight = DestinationLineHeight, letterSpacing = 0.sp,
    fontWeight = FontWeight.SemiBold)

@Composable
private fun widestDestinationLabel(labels: List<String>): Dp {
    val density = LocalDensity.current
    val measure = rememberTextMeasurer()
    val style = destinationLabelStyle()
    val pixels by remember(labels, style, measure, density) { derivedStateOf {
        val normal = style.copy(fontWeight = FontWeight.Normal)
        labels.maxOfOrNull {
            maxOf(measure.measure(it, style, maxLines = 1).size.width,
                measure.measure(it, normal, maxLines = 1).size.width)
        } ?: 0
    } }
    return with(density) { pixels.toDp() }
}

private fun labelledSlot(label: Dp) = maxOf(48.dp, DestinationGlyph + DestinationGap + label + 16.dp)

@Composable
internal fun destinationTabsWidth(labels: List<String>): Dp = labelledSlot(widestDestinationLabel(labels)) * labels.size

@Composable
internal fun useLandscapeDestinationTabs(): Boolean {
    val window = LocalMangaWindow.current
    return window.width > window.height * 1.1f
}

@Composable
internal fun destinationTabsHeight(): Dp = with(LocalDensity.current) {
    maxOf(48.dp, DestinationGlyph + DestinationLineHeight.toDp() + 12.dp)
}

/** Hit cells stay in place while the marker travels. The current caption always belongs to its glyph. */
@Composable
internal fun DestinationTabs(
    choices: List<GlassTabChoice>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    solidGround: Color? = null,
) {
    if (choices.isEmpty()) return
    val labels = remember(choices) { choices.map(GlassTabChoice::label) }
    val index = selected.coerceIn(choices.indices)
    val labelWidth = widestDestinationLabel(labels)
    val inlineSlot = labelledSlot(labelWidth)
    val height = destinationTabsHeight()
    val style = destinationLabelStyle()
    val access = LocalPlatformAccessibilityPreferences.current
    val colors = MaterialTheme.colorScheme
    val track = when {
        !access.reduceTransparency && !access.increaseContrast -> Color.Transparent
        solidGround != null -> solidGround
        (colors.surface.luminance() > .5f) != (foreground.luminance() > .5f) -> colors.surface
        foreground.luminance() > .5f -> Color(0xFF20232A)
        else -> Color.White
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val compact = constraints.hasBoundedWidth && maxWidth < inlineSlot * choices.size
        val stacked = compact && (!constraints.hasBoundedHeight || maxHeight >= height)
        val cell = if (compact) maxOf(48.dp, labelWidth + 8.dp) else inlineSlot
        val rail = cell * choices.size
        val viewport = minOf(rail, maxWidth)
        if (viewport <= 0.dp) return@BoxWithConstraints
        SectionTabViewport(index, labels, rail, Modifier.width(viewport), enabled = enabled, choose = onSelect,
            overflowInk = foreground, overflowHeight = if (stacked) height else 48.dp, symbol = { position ->
                Icon(choices[position].icon, null, Modifier.padding(end = DestinationGap).size(DestinationGlyph), tint = foreground)
            }) { width ->
            MotionTabs(index, labels, onSelect, Modifier.width(width).focusGroup(), enabled = enabled,
                track = track, foreground = foreground, muted = if (access.increaseContrast) foreground else muted,
                indicator = foreground, treatment = MotionTabTreatment.Underline, indicatorHeight = 2.dp,
                controlHeight = if (stacked) height else 48.dp, fontSize = DestinationFontSize,
                selectedFontWeight = FontWeight.SemiBold, unselectedFontWeight = FontWeight.Normal,
                tooltips = if (compact) labels else null,
                itemContent = { position, current, ink ->
                    val choice = choices[position]
                    if (stacked) Column(Modifier.padding(bottom = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(choice.icon, null, Modifier.size(DestinationGlyph), tint = ink)
                        Text(choice.label, color = ink, style = style,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else Row(horizontalArrangement = Arrangement.spacedBy(DestinationGap),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (!compact) Icon(choice.icon, null, Modifier.size(DestinationGlyph), tint = ink)
                        Text(choice.label, color = ink, style = style,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                })
        }
    }
}
