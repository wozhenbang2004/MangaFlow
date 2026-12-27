@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.mangaflow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.rememberKeyboardNavigation

internal data class LandscapeRouteItem(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val selected: Boolean = false,
    val onClick: () -> Unit,
)

internal enum class LandscapeDockAxis { Side, Top }

private val RouteTarget = 48.dp
private val RouteLane = 56.dp
private val GroupGap = 12.dp

internal fun landscapeRouteDockWidth(moduleCount: Int, actionCount: Int, availableHeight: Dp): Dp = when {
    moduleCount + actionCount == 0 -> 0.dp
    moduleCount > 0 && actionCount > 0 && RouteTarget * (moduleCount + actionCount) + GroupGap > availableHeight -> RouteLane * 2
    else -> RouteLane
}

private enum class DockCaption { Inline, Below, None }

@Composable
internal fun LandscapeRouteDock(
    modules: List<LandscapeRouteItem>,
    actions: List<LandscapeRouteItem>,
    axis: LandscapeDockAxis,
    overArtwork: Boolean,
    modifier: Modifier = Modifier,
) {
    if (modules.isEmpty() && actions.isEmpty()) return
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val caption = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, lineHeight = 14.sp,
        letterSpacing = 0.sp, fontWeight = FontWeight.Medium)
    val labels = (modules + actions).map { it.label }
    val labelWidths = remember(labels, caption, measurer, density) {
        labels.distinct().associateWith { label ->
            with(density) { measurer.measure(label, caption, softWrap = false, maxLines = 1).size.width.toDp() }
        }
    }
    val fitsBelow = with(density) { caption.lineHeight.toDp() <= 21.dp }
    val fitsInline = with(density) { caption.lineHeight.toDp() + 12.dp <= RouteTarget }
    BoxWithConstraints(modifier) {
        if (axis == LandscapeDockAxis.Top) {
            val gap = if (modules.isNotEmpty() && actions.isNotEmpty()) GroupGap else 0.dp
            fun inlineWidth(item: LandscapeRouteItem) = maxOf(RouteTarget, labelWidths.getValue(item.label) + 40.dp)
            fun belowWidth(item: LandscapeRouteItem) = maxOf(RouteTarget, labelWidths.getValue(item.label) + 8.dp)
            val moduleInline = modules.fold(0.dp) { sum, item -> sum + inlineWidth(item) }
            val actionInline = actions.fold(0.dp) { sum, item -> sum + inlineWidth(item) }
            val minActions = RouteTarget * actions.size
            val showInlineModules = fitsInline && moduleInline + minActions + gap <= maxWidth
            val showInlineActions = fitsInline && moduleInline + actionInline + gap <= maxWidth
            val wideLabelsBelow = fitsBelow &&
                modules.fold(0.dp) { sum, item -> sum + belowWidth(item) } + minActions + gap <= maxWidth
            if (RouteTarget * (modules.size + actions.size) + gap > maxWidth) {
                CompactDockRoutes(modules, actions, maxWidth, horizontal = true, caption, overArtwork)
            } else Row(Modifier.fillMaxWidth().height(RouteTarget), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                    modules.forEach { item -> key(item.key) {
                        val width = when {
                            showInlineModules -> inlineWidth(item)
                            wideLabelsBelow -> belowWidth(item)
                            else -> RouteTarget
                        }
                        val format = when {
                            showInlineModules -> DockCaption.Inline
                            fitsBelow && labelWidths.getValue(item.label) + 8.dp <= width -> DockCaption.Below
                            else -> DockCaption.None
                        }
                        DockRoute(item, true, width, format, caption, overArtwork)
                    } }
                }
                if (gap > 0.dp) {
                    Spacer(Modifier.width(gap))
                    Spacer(Modifier.weight(1f))
                }
                actions.forEach { item -> key(item.key) {
                    DockRoute(item, false, if (showInlineActions) inlineWidth(item) else RouteTarget,
                        if (showInlineActions) DockCaption.Inline else DockCaption.None, caption, overArtwork)
                } }
            }
        } else {
            val separate = landscapeRouteDockWidth(modules.size, actions.size, maxHeight) > RouteLane &&
                maxWidth >= RouteLane * 2
            val height = maxHeight
            val column: @Composable (List<LandscapeRouteItem>, List<LandscapeRouteItem>) -> Unit = { routes, utilities ->
                val gap = if (routes.isNotEmpty() && utilities.isNotEmpty()) GroupGap else 0.dp
                Box(Modifier.width(RouteLane).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (RouteTarget * (routes.size + utilities.size) + gap > height) {
                        CompactDockRoutes(routes, utilities, height, horizontal = false, caption, overArtwork)
                    } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val cell: @Composable (LandscapeRouteItem, Boolean) -> Unit = { item, primary ->
                            val showLabel = fitsBelow && labelWidths.getValue(item.label) + 4.dp <= RouteLane
                            DockRoute(item, primary, RouteLane, if (showLabel) DockCaption.Below else DockCaption.None,
                                caption, overArtwork)
                        }
                        Column(Modifier.selectableGroup()) { routes.forEach { item -> key(item.key) { cell(item, true) } } }
                        if (gap > 0.dp) Spacer(Modifier.height(gap))
                        utilities.forEach { item -> key(item.key) { cell(item, false) } }
                    }
                }
            }
            if (separate) Row {
                column(modules, emptyList())
                column(emptyList(), actions)
            } else column(modules, actions)
        }
    }
}

/** Keep Back and the selected destination reachable in split windows. The remaining
 * routes open on one fixed target instead of borrowing a horizontal or vertical swipe. */
@Composable
private fun CompactDockRoutes(
    modules: List<LandscapeRouteItem>, actions: List<LandscapeRouteItem>, extent: Dp,
    horizontal: Boolean, caption: TextStyle, overArtwork: Boolean,
) {
    val all = modules + actions
    val capacity = with(LocalDensity.current) { (extent.roundToPx() / RouteTarget.roundToPx().coerceAtLeast(1)).coerceAtLeast(1) }
    val priority = all.sortedBy { if (it.key == "back") 0 else if (it.selected) 1 else 2 }
    val shown = if (capacity >= all.size) all else priority.take(capacity - 1)
    val overflow = all.filterNot { it in shown }
    val width = if (horizontal) RouteTarget else RouteLane
    val controls: @Composable () -> Unit = {
        all.forEach { route ->
            if (route in shown) key(route.key) {
                DockRoute(route, route in modules, width, DockCaption.None, caption, overArtwork)
            }
        }
        if (overflow.isNotEmpty()) {
            var expanded by remember(overflow.map { it.key }, horizontal) { mutableStateOf(false) }
            val active = overflow.firstOrNull { it.selected }
            val title = active?.let { "更多导航，当前为${it.label}" } ?: "更多导航"
            val button = LandscapeRouteItem("overflow", title, Icons.Outlined.MoreHoriz, active != null) { expanded = !expanded }
            Box {
                DockRoute(button, false, width, DockCaption.None, caption, overArtwork)
                val entries = overflow.map { route ->
                    ActionMenuEntry(route.label, icon = route.icon, selected = route.selected.takeIf { route in modules },
                        onClick = route.onClick)
                }
                AnchoredActionMenu(expanded, entries, { expanded = false })
            }
        }
    }
    if (horizontal) Row(Modifier.fillMaxWidth().height(RouteTarget), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) { controls() }
    else Column(horizontalAlignment = Alignment.CenterHorizontally) { controls() }
}

/** A local shadow keeps navigation legible on bright artwork without a full-width backing. */
private fun Modifier.artworkInkGround(paper: Color): Modifier = drawWithCache {
    val halfWidth = size.width / 2f
    val halfHeight = size.height / 2f
    val brush = Brush.radialGradient(0f to paper.copy(alpha = .75f), .72f to paper.copy(alpha = .67f),
        1f to paper.copy(alpha = 0f), center = Offset.Zero, radius = 1f)
    onDrawBehind {
        withTransform({
            translate(halfWidth, halfHeight)
            scale(halfWidth, halfHeight, Offset.Zero)
        }) { drawCircle(brush, 1f, Offset.Zero) }
    }
}

@Composable
private fun DockRoute(
    item: LandscapeRouteItem, primary: Boolean, width: Dp, format: DockCaption, caption: TextStyle,
    overArtwork: Boolean,
) {
    val interaction = remember { MutableInteractionSource() }
    val feedback = rememberFeelFeedback()
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val keyboard = rememberKeyboardNavigation()
    val access = LocalPlatformAccessibilityPreferences.current
    val showFocus = focused && (keyboard() || access.touchExploration)
    val activate = {
        feedback.perform(FeelEvent.Selection)
        item.onClick()
    }
    val hit = if (primary) Modifier.selectable(item.selected, interactionSource = interaction,
        indication = null, role = Role.Tab, onClick = activate)
    else Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = activate)
    val colors = MaterialTheme.colorScheme
    val opaque = access.increaseContrast || access.reduceTransparency
    val paper = if (overArtwork) Color(0xFF1A2025) else colors.surface
    val ink = when {
        overArtwork -> Color(0xFFFAFAF7)
        primary || item.selected || opaque -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    val mark = animateFloatAsState(if (item.selected) 1f else 0f,
        if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(), label = "route-selection")
    val shape = RoundedCornerShape(9.dp)
    Box(Modifier.width(width).height(RouteTarget).then(hit)
        .semantics {
            contentDescription = item.label
            if (!primary && item.selected) selected = true
        }, contentAlignment = Alignment.Center) {
        val ground = when {
            overArtwork && opaque -> Modifier.background(paper, shape)
            overArtwork -> Modifier.artworkInkGround(paper)
            else -> Modifier
        }
        val iconSize = if (primary) 19.dp else 17.dp
        val body = Modifier.motionPress(interaction, pressedScale = MangaMotion.IconPressScale,
            showKeyboardFocus = false, feedbackInk = ink).then(ground)
            .background(ink.copy(alpha = (if (hovered) .08f else 0f) + .18f * mark.value), shape)
            .then(when {
                showFocus -> Modifier.border(2.dp, ink, shape)
                item.selected -> Modifier.border(1.dp, ink.copy(alpha = if (opaque) 1f else .54f), shape)
                else -> Modifier
            })
        val glyph: @Composable () -> Unit = { Icon(item.icon, null, Modifier.size(iconSize), tint = ink) }
        val title: @Composable () -> Unit = {
            Text(item.label, Modifier.clearAndSetSemantics { }, color = ink, style = caption,
                maxLines = 1, softWrap = false)
        }
        when (format) {
            DockCaption.Inline -> Row(body.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                glyph()
                title()
            }
            DockCaption.Below -> Column(body.padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                glyph()
                title()
            }
            DockCaption.None -> Box(body.size(29.dp), contentAlignment = Alignment.Center) { glyph() }
        }
        DesktopIconTooltip(item.label.takeIf { format == DockCaption.None }, interaction, enabled = true)
    }
}
