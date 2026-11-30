package dev.mangaflow.anime.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.GlassTabChoice
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.motionFocusVisible
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback

internal val AnimeEpisodeGroupDestinations = listOf(
    GlassTabChoice("正片", Icons.Outlined.Movie),
    GlassTabChoice("特别篇", Icons.Outlined.StarOutline),
)

/** Keep destination hits in place when the current page name changes. */
@Composable
internal fun AnimeDestinationRail(destinations: List<GlassTabChoice>, selected: Int, active: Boolean,
    onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
    foreground: Color = MaterialTheme.colorScheme.onSurface, muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    solidGround: Color = MaterialTheme.colorScheme.surfaceVariant) {
    if (destinations.isEmpty()) return
    val index = selected.coerceIn(destinations.indices)
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val contrasting = accessibility.increaseContrast
    val solid = contrasting || accessibility.reduceTransparency
    val motion = LocalMotionEnabled.current && !solid
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val widestLabel = remember(destinations, textMeasurer, style, density) {
        with(density) { destinations.maxOf { textMeasurer.measure(it.label, style, maxLines = 1).size.width }.toDp() }
    }
    val scroll = rememberScrollState()
    val feedback = rememberFeelFeedback()
    val cursor = animateFloatAsState(index.toFloat(), if (motion)
        spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else snap(), label = "anime-tab-position")
    val targetSize = 44.dp
    val labelGap = 6.dp
    val railWidth = targetSize * destinations.size
    BoxWithConstraints(modifier) {
        val labelWidth = minOf(widestLabel + 2.dp, (maxWidth - targetSize - labelGap).coerceAtLeast(0.dp), maxWidth * .42f)
        val gap = if (labelWidth > 0.dp) labelGap else 0.dp
        val viewport = minOf(railWidth, (maxWidth - labelWidth - gap).coerceAtLeast(0.dp))
        val overflow = viewport < railWidth
        LaunchedEffect(index, viewport, density, scroll.maxValue, motion) {
            if (overflow) with(density) {
                val start = (targetSize * index).roundToPx()
                val end = start + targetSize.roundToPx()
                val visible = viewport.roundToPx()
                val target = when {
                    start < scroll.value -> start
                    end > scroll.value + visible -> end - visible
                    else -> scroll.value
                }.coerceIn(0, scroll.maxValue)
                if (target != scroll.value) {
                    if (motion) scroll.animateScrollTo(target, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
                    else scroll.scrollTo(target)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.width(viewport).then(if (overflow) Modifier.horizontalScroll(scroll) else Modifier)
                .focusGroup().selectableGroup().drawBehind {
                    val logicalCenter = targetSize.toPx() * (.5f + cursor.value)
                    val center = if (layoutDirection == LayoutDirection.Rtl) size.width - logicalCenter else logicalCenter
                    val half = 4.5.dp.toPx()
                    val thickness = 2.dp.toPx()
                    drawRoundRect(foreground, Offset(center - half, size.height - 3.dp.toPx() - thickness),
                        Size(half * 2f, thickness), CornerRadius(thickness / 2f))
                }, verticalAlignment = Alignment.CenterVertically) {
                destinations.forEachIndexed { position, destination ->
                    val current = position == index
                    val interactions = remember { MutableInteractionSource() }
                    val focused = motionFocusVisible(interactions.collectIsFocusedAsState().value)
                    val emphasis by animateFloatAsState(if (current) 1f else 0f,
                        if (motion) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
                        label = "anime-destination-selection")
                    val shape = RoundedCornerShape(9.dp)
                    Box(Modifier.size(targetSize).selectable(current, interactions, indication = null, enabled = active,
                        role = Role.Tab, onClick = {
                            if (!current) feedback.perform(FeelEvent.Selection)
                            onSelect(position)
                        }).semantics { contentDescription = destination.label }.motionPress(interactions, enabled = active),
                        contentAlignment = Alignment.Center) {
                        val fill = if (solid) solidGround.copy(alpha = emphasis) else foreground.copy(alpha = .14f * emphasis)
                        val ring = if (focused) foreground else if (contrasting) foreground.copy(alpha = emphasis) else Color.Transparent
                        Box(Modifier.size(30.dp).background(fill, shape).border(1.dp, ring, shape),
                            contentAlignment = Alignment.Center) {
                            Icon(destination.icon, null, Modifier.size(18.dp), tint = if (focused || contrasting) foreground
                                else lerp(muted, foreground, emphasis))
                        }
                    }
                }
            }
            if (labelWidth > 0.dp) Text(destinations[index].label, Modifier.width(labelWidth)
                .clearAndSetSemantics { }, style = style, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
