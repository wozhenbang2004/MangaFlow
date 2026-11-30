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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.rememberKeyboardNavigation

/** The two controls occupy physical window coordinates; the illustration between them keeps its input. */
@Composable
internal fun CutoutRouteControls(
    placement: CutoutRailPlacement,
    onMenu: () -> Unit,
    routeLabel: String,
    routeIcon: ImageVector,
    onRoute: () -> Unit,
    overArtwork: Boolean,
    modifier: Modifier = Modifier,
    menuFocus: FocusRequester? = null,
    menuLabel: String = "分区与工具",
    routeModifier: Modifier = Modifier,
    menuModifier: Modifier = Modifier,
    backdrop: HazeState? = null,
) {
    val density = LocalDensity.current
    val feedback = rememberFeelFeedback()
    val upperFocus = menuFocus ?: remember { FocusRequester() }
    val lowerFocus = remember { FocusRequester() }
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
        // Insets and Compose measurement can arrive in different frames during rotation.
        if (constraints.maxWidth != placement.windowSize.width ||
            constraints.maxHeight != placement.windowSize.height) return@BoxWithConstraints
        fun target(rect: IntRect) = Modifier.absoluteOffset { IntOffset(rect.left, rect.top) }
            .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })

        val menuTarget = target(placement.upper).then(menuModifier)
            .focusProperties { down = lowerFocus }.focusRequester(upperFocus)
        CutoutRouteButton(Icons.Outlined.GridView, menuLabel, overArtwork, backdrop, menuTarget) {
            feedback.perform(FeelEvent.Selection)
            onMenu()
        }
        val routeTarget = target(placement.lower).then(routeModifier)
            .focusProperties { up = upperFocus }.focusRequester(lowerFocus)
        CutoutRouteButton(routeIcon, routeLabel, overArtwork, backdrop, routeTarget) {
            feedback.perform(FeelEvent.Selection)
            onRoute()
        }
    }
}

@Composable
private fun CutoutRouteButton(icon: ImageVector, label: String, overArtwork: Boolean, backdrop: HazeState?,
    modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val keyboard = rememberKeyboardNavigation()
    val showFocus = focused && (keyboard() || accessibility.touchExploration)
    val opaque = accessibility.increaseContrast || accessibility.reduceTransparency
    val colors = MaterialTheme.colorScheme
    val paper = if (overArtwork) Color(0xFFF8F8F4) else colors.surface
    val ink = if (overArtwork) Color(0xFF202629) else colors.onSurface
    val shape = RoundedCornerShape(10.dp)
    val hoverAlpha = animateFloatAsState(if (hovered) .09f else 0f,
        if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(), label = "edge-route-hover")
    Box(modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(29.dp).motionPress(interaction, pressedScale = MangaMotion.IconPressScale,
            showKeyboardFocus = false, feedbackInk = ink).clip(shape), contentAlignment = Alignment.Center) {
            if (backdrop != null && !opaque) {
                LiquidGlassSurface(backdrop, Modifier.matchParentSize(), cornerRadius = 10.dp,
                    role = GlassSurfaceRole.ARTWORK, surfaceColor = paper, contentColor = ink,
                    preferSource = true, elevation = 0.dp) {}
            } else {
                Box(Modifier.matchParentSize().background(paper.copy(alpha = if (opaque) 1f else .74f)))
            }
            Box(Modifier.matchParentSize().background(ink.copy(alpha = hoverAlpha.value)))
            MotionSwap(icon, scaleContent = false) { glyph ->
                Icon(glyph, contentDescription = null, modifier = Modifier.size(17.dp), tint = ink)
            }
            if (showFocus || accessibility.increaseContrast) {
                Box(Modifier.matchParentSize().border(if (showFocus) 2.dp else 1.dp, ink, shape))
            }
        }
    }
}
