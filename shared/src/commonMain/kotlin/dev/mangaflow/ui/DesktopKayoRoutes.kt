package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.draw.drawBehind
import dev.mangaflow.ui.motion.ZoneGlyph
import dev.mangaflow.ui.motion.sceneMotionEnabled
import dev.mangaflow.ui.motion.motionFocusVisible
import dev.mangaflow.ui.motion.desktopGlyphMotion
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.motionPress

internal fun desktopKayoRoutePaneWidth(expanded: Boolean, fontScale: Float): Dp =
    if (expanded) 152.dp + 56.dp * (fontScale - 1f).coerceIn(0f, 1f) else 56.dp

/** The shell uses this single strip only when each destination has its full 48dp target.
 * Shorter windows use the same routes in the two-column or horizontal landscape dock. */
@Composable
internal fun DesktopKayoRoutePane(
    modules: List<LandscapeRouteItem>,
    actions: List<LandscapeRouteItem>,
    expanded: Boolean,
    onToggle: (() -> Unit)?,
    overArtwork: Boolean,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxHeight().semantics { paneTitle = "分区导航" }) {
        val count = modules.size + actions.size + if (onToggle == null) 0 else 1
        val inset = ((maxHeight - 48.dp * count).coerceAtLeast(0.dp) / 4).coerceAtMost(16.dp)
        Column(Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = inset).focusGroup()) {
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                modules.forEach { route ->
                    key(route.key) {
                        DesktopKayoRoute(route.label, route.icon, expanded, overArtwork, route.selected,
                            role = Role.Tab, onClick = route.onClick)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            actions.forEach { route ->
                key(route.key) {
                    DesktopKayoRoute(route.label, route.icon, expanded, overArtwork, route.selected,
                        role = Role.Button, onClick = route.onClick)
                }
            }
            if (onToggle != null) {
                DesktopKayoRoute(if (expanded) "收起导航文字" else "显示导航文字", Icons.Outlined.ViewSidebar,
                    expanded, overArtwork, isSelected = false, role = Role.Button, onClick = onToggle)
            }
        }
    }
}

@Composable
private fun DesktopKayoRoute(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    overArtwork: Boolean,
    isSelected: Boolean,
    role: Role,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var clipped by remember(title) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    val opaque = access.reduceTransparency || access.increaseContrast
    val light = Color(0xFFF8F8F4)
    val dark = Color(0xFF23282B)
    val paper = if (isSelected) dark else light
    val ink = when {
        overArtwork -> if (isSelected) light else dark
        isSelected && !access.increaseContrast -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    val tint = when {
        overArtwork -> paper.copy(alpha = if (opaque || isSelected) 1f else if (hovered) .93f else .79f)
        isSelected -> if (access.increaseContrast) colors.surfaceVariant else colors.primaryContainer
        hovered -> colors.surfaceVariant
        opaque -> colors.surface
        else -> Color.Transparent
    }
    val surface = animateColorAsState(tint,
        if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(), label = "route-highlight")
    val face = RoundedCornerShape(11.dp)
    Box(Modifier.fillMaxWidth().height(48.dp)
        .clickable(role = role, interactionSource = interaction, indication = null, onClick = onClick)
        .semantics { contentDescription = title; if (role == Role.Tab || isSelected) selected = isSelected },
        contentAlignment = Alignment.Center) {
        Row(Modifier.then(if (expanded) Modifier.fillMaxWidth().height(40.dp) else Modifier.size(34.dp))
            .clip(face).drawBehind { drawRect(surface.value) }
            .then(if (access.increaseContrast && isSelected) Modifier.border(1.dp, ink, face) else Modifier)
            .motionPress(interaction, pressedScale = MangaMotion.IconPressScale, feedbackInk = ink)
            .clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center) {
            if (expanded) Spacer(Modifier.width(10.dp))
            if (role == Role.Tab) {
                val focus = motionFocusVisible(interaction.collectIsFocusedAsState().value)
                ZoneGlyph(icon, hovered || focus, sceneMotionEnabled(), ink)
            } else Icon(icon, null, Modifier.size(17.dp).desktopGlyphMotion(interaction, true), tint = ink)
            if (expanded) {
                Spacer(Modifier.width(8.dp))
                Text(title, Modifier.weight(1f).padding(end = 5.dp), color = ink,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { clipped = it.hasVisualOverflow })
            }
        }
        if (isSelected) Box(Modifier.align(Alignment.CenterStart).size(2.dp, 13.dp)
            .background(if (overArtwork) Color.White else ink, RoundedCornerShape(2.dp)))
        DesktopIconTooltip(title.takeIf { !expanded || clipped }, interaction, enabled = true)
    }
}
