package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.glass.ContinuousGlassCorners
import dev.mangaflow.ui.glass.GlassFinish
import dev.mangaflow.ui.glass.LocalGlassFinish
import dev.mangaflow.ui.glass.desktopGlassFinish
import dev.mangaflow.ui.glass.interfaceWash
import dev.mangaflow.ui.glass.InterfaceTone
import dev.mangaflow.ui.glass.LocalInterfaceGradient
import dev.mangaflow.ui.glass.menuEdgeLight
import dev.mangaflow.ui.glass.softSurfaceShadow
import dev.mangaflow.ui.motion.LocalCompactCommands
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences

/** Share the existing scene capture only with its first floating layer. */
internal val LocalDesktopSceneBackdrop = staticCompositionLocalOf<HazeState?> { null }
internal val LocalDesktopFloatingBackdrop = staticCompositionLocalOf<HazeState?> { null }

internal enum class DesktopFloatKind(val radius: Dp, val shadow: Dp) {
    Tooltip(9.dp, 7.dp), Menu(14.dp, 13.dp), Panel(20.dp, 20.dp)
}

/** A menu measures its text first. Neither the backing material nor the light can set its size. */
@Composable
internal fun DesktopFloatingSurface(
    modifier: Modifier = Modifier,
    kind: DesktopFloatKind = DesktopFloatKind.Panel,
    backdrop: HazeState? = null,
    surfaceColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val access = LocalGlassAccessibilitySettings.current
    val finish = LocalGlassFinish.current
    val solid = finish == GlassFinish.SOLID || access.increaseContrast || access.reduceTransparency
    val tooltip = kind == DesktopFloatKind.Tooltip
    val menu = kind == DesktopFloatKind.Menu
    val persona = LocalInterfaceGradient.current?.tone
    val radius = when (persona) {
        InterfaceTone.KAYOKO -> kind.radius * .82f
        InterfaceTone.REI -> kind.radius * 1.12f
        else -> kind.radius
    }
    val shape = remember(radius) { ContinuousGlassCorners(radius) }
    // On a transparent desktop the app's background can itself be transparent.
    val base = if (surfaceColor.alpha < 1f) colors.surface.copy(alpha = 1f) else surfaceColor
    val light = base.luminance() > .5f
    val source = if (solid || tooltip || persona == InterfaceTone.KAYOKO) null
        else backdrop ?: LocalDesktopFloatingBackdrop.current
    val lift = if (solid) Modifier else Modifier.softSurfaceShadow(shape, light,
        strength = if (tooltip) .66f else 1f, radius = kind.shadow)
    val border = if (access.showBorders || access.increaseContrast)
        Modifier.border(Dp.Hairline, colors.outline, shape) else Modifier
    val ground = if (source != null) Modifier else Modifier.background(
        if (solid || tooltip) base else lerp(base, colors.onSurface, if (light) .018f else .048f))
    Box(modifier.then(lift).clip(shape).then(ground).then(border), propagateMinConstraints = true) {
        if (source != null) {
            LiquidGlassSurface(source, Modifier.matchParentSize(), cornerRadius = 0.dp,
                role = if (menu) GlassSurfaceRole.POPOVER else GlassSurfaceRole.PANEL,
                elevation = 0.dp, softCard = true, preferSource = true, surfaceColor = base) {}
        }
        // Observe a menu at its parent so clicks on a child still move the light. Window-sized
        // panels keep a stationary edge. Neither motion nor a colour edit changes text measurement.
        val finishLayer = when {
            solid || tooltip -> Modifier
            menu -> Modifier.interfaceWash(glass = true, strength = .50f)
                .menuEdgeLight(shape, colors.primary, light, finish == GlassFinish.SOFT)
            else -> Modifier.interfaceWash(glass = true, strength = .34f)
                .desktopGlassFinish(shape, accent = colors.primary)
        }
        CompositionLocalProvider(
            LocalDesktopFloatingBackdrop provides null,
            LocalDesktopSceneBackdrop provides null,
            LocalCompactCommands provides !LocalPlatformAccessibilityPreferences.current.touchExploration,
            LocalContentColor provides contentColorFor(base),
        ) {
            Box(finishLayer, propagateMinConstraints = true) { content() }
        }
    }
}

/** Shared floating forms keep their original mobile treatment and their caller's scroll owner. */
@Composable
internal fun FloatingPanel(
    modifier: Modifier = Modifier,
    backdrop: HazeState? = null,
    surfaceColor: Color = MaterialTheme.colorScheme.surface,
    cornerRadius: Dp = 22.dp,
    content: @Composable () -> Unit,
) {
    if (platformKind == PlatformKind.DESKTOP) {
        DesktopFloatingSurface(modifier, backdrop = backdrop, surfaceColor = surfaceColor, content = content)
    } else if (backdrop != null) {
        LiquidGlassSurface(backdrop, modifier, cornerRadius = cornerRadius, role = GlassSurfaceRole.PANEL,
            surfaceColor = surfaceColor, contentColor = contentColorFor(surfaceColor), softCard = true) { content() }
    } else {
        Surface(modifier, shape = RoundedCornerShape(cornerRadius), color = surfaceColor,
            tonalElevation = 0.dp, content = content)
    }
}
