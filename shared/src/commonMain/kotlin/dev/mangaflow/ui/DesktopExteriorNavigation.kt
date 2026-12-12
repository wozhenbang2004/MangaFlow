package dev.mangaflow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.glass.DesktopSkinOrb
import dev.mangaflow.ui.glass.rememberPersonaCue
import dev.mangaflow.ui.motion.personaContact
import dev.mangaflow.ui.glass.LocalInterfaceGradient
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.motionInputGate

private val AnchorWidth = 54.dp
private val CapsuleHeight = 40.dp
private val EndInset = 7.dp

@Composable
internal fun DesktopExteriorNavigation(
    zones: List<DesktopZone>,
    onOpenSettings: () -> Unit,
    open: Boolean,
    toggle: () -> Unit,
    dismiss: () -> Unit,
    status: @Composable () -> Unit,
) {
    if (LocalCoreOrbit.current) {
        KayoCore(zones, onOpenSettings, open, toggle, dismiss, status)
        return
    }
    val towardWindow = if (LocalDesktopExteriorNavigationAbove.current) 4.dp else (-4).dp
    val motion = LocalMotionEnabled.current
    val cue = rememberPersonaCue()
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val solid = accessibility.increaseContrast || accessibility.reduceTransparency
    val colors = MaterialTheme.colorScheme
    val base = when {
        solid -> colors.surface
        colors.background.luminance() > .5f -> colors.background
        colors.surface.luminance() > .5f -> colors.surface
        else -> Color(0xF0101115)
    }
    val skin = LocalInterfaceGradient.current?.tone?.takeIf { it.illustration != null && !solid }
    val surface = if (solid) base else lerp(base, skin?.start ?: colors.onSurface, if (skin != null) .16f else .035f)
    val selection = (skin?.darkInk ?: colors.onSurface).copy(alpha = if (accessibility.increaseContrast) .26f else .13f)
    val growth = animateFloatAsState(if (open) 1f else 0f,
        if (motion) spring(.90f, MangaMotion.NavigationStiffness * .56f) else snap(),
        label = "exterior-navigation-length")
    val painted by remember(growth) { derivedStateOf { growth.value > .01f } }
    val interactive by remember(growth, open) { derivedStateOf { open && growth.value >= .82f } }
    val zoneTitles = zones.map { it.title }
    val zoneIndex = zones.indexOfFirst { it.selected }
    val minimumTabWidth = 58.dp * LocalDensity.current.fontScale.coerceAtLeast(1f) * zoneTitles.size

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()
        .semantics { paneTitle = "五大专区" }
        .drawWithContent {
            val diameter = CapsuleHeight.toPx().coerceAtMost(size.height)
            if (diameter <= 0f) return@drawWithContent
            val radius = diameter / 2f
            val left = AnchorWidth.toPx() / 2f - radius
            val y = (size.height - diameter) / 2f + towardWindow.toPx()
            val target = (size.width - EndInset.toPx() - left).coerceAtLeast(diameter)
            val progress = growth.value.coerceIn(0f, 1f)
            val width = diameter + (target - diameter) * progress
            val outline = exteriorFluidOutline(left, y, width, diameter, progress, 7.dp.toPx(), 26.dp.toPx())
            if (!solid) translate(top = 2.dp.toPx()) {
                drawPath(outline, Color.Black.copy(alpha = .12f))
            }
            drawPath(outline, Brush.verticalGradient(listOf(surface, base), y, y + diameter))
            clipPath(outline) { this@drawWithContent.drawContent() }
        }) {
        MotionIconButton(onClick = { cue(); toggle() }, modifier = Modifier.align(AbsoluteAlignment.CenterLeft)
            .personaContact(true)
            .offset(y = towardWindow).size(AnchorWidth, CapsuleHeight)
            .semantics {
                contentDescription = "Kayo 工作区导航"
                stateDescription = if (open) "已展开" else "已收起"
            }) {
            if (skin != null) DesktopSkinOrb(skin, growth)
            else Text("K", color = colors.onSurface, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
            Box(Modifier.size(CapsuleHeight), contentAlignment = Alignment.Center) { status() }
        }

        if (painted && maxWidth >= 220.dp) {
            Row(Modifier.align(AbsoluteAlignment.CenterLeft).fillMaxWidth()
                .offset(y = towardWindow)
                .absolutePadding(left = AnchorWidth, right = EndInset + 5.dp)
                .height(CapsuleHeight)
                .graphicsLayer { alpha = ((growth.value - .48f) / .42f).coerceIn(0f, 1f) }
                .motionInputGate(interactive),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                SectionTabViewport(zoneIndex, zoneTitles.size, minimumTabWidth,
                    Modifier.weight(1f), enabled = interactive) { width ->
                    MotionTabs(zoneIndex.coerceAtLeast(0), zoneTitles, { index ->
                        dismiss()
                        zones[index].onOpen()
                    }, Modifier.width(width), indicator = selection, fullWidthIndicator = true,
                        selectionVisible = zoneIndex >= 0, controlHeight = 36.dp, fontSize = 13.sp,
                        treatment = MotionTabTreatment.Soft, enabled = interactive, hoverLens = true)
                }
                MotionIconButton(onClick = {
                    dismiss()
                    onOpenSettings()
                }, enabled = interactive, modifier = Modifier.size(36.dp), tooltip = "设置",
                    glyphMotion = dev.mangaflow.ui.motion.GlyphMotion.Rotate) {
                    Icon(Icons.Outlined.Settings, "设置", Modifier.size(17.dp), tint = colors.onSurface)
                }
            }
        }
    }
}

/** The advancing cap stretches a short waist out of the K circle before the strip settles flat. */
private fun exteriorFluidOutline(left: Float, top: Float, width: Float, diameter: Float,
    progress: Float, maxDip: Float, maxWaistHalfWidth: Float): Path {
    val bottom = top + diameter
    val right = left + width
    val radius = diameter / 2f
    val start = left + radius
    val end = right - radius
    val length = width - diameter
    val waist = start + length * (.16f + .24f * progress)
    val half = minOf(maxWaistHalfWidth, waist - start, end - waist).coerceAtLeast(0f)
    val before = waist - half
    val after = waist + half
    val bend = half * .52f
    val dip = minOf(maxDip, length * .14f) * 4f * progress * (1f - progress)
    return Path().apply {
        moveTo(start, top)
        lineTo(before, top)
        cubicTo(before + bend, top, waist - bend, top + dip, waist, top + dip)
        cubicTo(waist + bend, top + dip, after - bend, top, after, top)
        lineTo(end, top)
        arcTo(Rect(right - diameter, top, right, bottom), -90f, 180f, false)
        lineTo(after, bottom)
        cubicTo(after - bend, bottom, waist + bend, bottom - dip, waist, bottom - dip)
        cubicTo(waist - bend, bottom - dip, before + bend, bottom, before, bottom)
        lineTo(start, bottom)
        arcTo(Rect(left, top, left + diameter, bottom), 90f, 180f, false)
        close()
    }
}
