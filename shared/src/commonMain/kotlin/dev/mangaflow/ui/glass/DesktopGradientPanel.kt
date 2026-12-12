package dev.mangaflow.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import dev.chrisbanes.haze.HazeState
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.motion.rememberPlatformAccessibilityPreferences

val LocalDesktopLiveGlass = staticCompositionLocalOf { false }

private val panelSurface = Color(0xFF11141B)
internal val DesktopGlassColors = darkColorScheme(
    background = panelSurface,
    surface = panelSurface,
    surfaceDim = Color(0xFF0D1016),
    surfaceBright = Color(0xFF292F3B),
    surfaceContainerLowest = Color(0xFF0E1117),
    surfaceContainerLow = Color(0xFF171B24),
    surfaceContainer = Color(0xFF1C222C),
    surfaceContainerHigh = Color(0xFF252C37),
    surfaceContainerHighest = Color(0xFF2C3441),
    surfaceVariant = Color(0xFF293140),
    onSurface = Color(0xFFF1F4FA),
    onBackground = Color(0xFFF1F4FA),
    onSurfaceVariant = Color(0xFFBBC5D5),
    outline = Color(0xFF8995A7),
    outlineVariant = Color(0xFF465162),
    primary = Color(0xFFBCD6FF),
    onPrimary = Color(0xFF11283E),
    primaryContainer = Color(0xFF273B54),
    onPrimaryContainer = Color(0xFFE5EFFF),
    secondaryContainer = Color(0xFF293443),
    onSecondaryContainer = Color(0xFFE2EAF7),
    secondary = Color(0xFFBCC8D7), onSecondary = Color(0xFF223042),
    tertiary = Color(0xFFD9BDA6), onTertiary = Color(0xFF3F3026),
    tertiaryContainer = Color(0xFF46382F), onTertiaryContainer = Color(0xFFF3E1D2),
    error = Color(0xFFFFB3AC), onError = Color(0xFF591E1C),
    errorContainer = Color(0xFF542B2A), onErrorContainer = Color(0xFFFFDBD5),
    inverseSurface = Color(0xFFE4E9F1), inverseOnSurface = Color(0xFF26303E),
    inversePrimary = Color(0xFF385E80), scrim = Color(0xFF080D0F),
)

@Composable
fun desktopGlassTransparencyEnabled(): Boolean {
    val access = LocalGlassAccessibilitySettings.current
    val system = rememberPlatformAccessibilityPreferences()
    return LocalDesktopLiveGlass.current && !access.reduceTransparency && !access.increaseContrast &&
        !system.reduceTransparency && !system.increaseContrast
}

/** The transparent scene is composed over the actual pixels beneath the native window. */
@Composable
fun DesktopGlassWorkspace(
    modifier: Modifier = Modifier,
    floating: Boolean = true,
    content: @Composable () -> Unit,
) {
    val solid = !desktopGlassTransparencyEnabled()
    val shape = remember { ContinuousGlassCorners(22.dp) }
    val frame = if (floating) Modifier.clip(shape) else Modifier
    val appearance = LocalInterfaceGradient.current
    val skin = appearance?.tone?.takeIf { it.illustration != null && !LocalGlassAccessibilitySettings.current.increaseContrast }
    val flat = appearance?.depth == WashDepth.FLAT
    val body = when {
        skin != null -> Modifier.background(skin.ground).interfaceWash(glass = true)
        solid -> Modifier.background(panelSurface)
        flat -> Modifier.background(panelSurface.copy(alpha = .90f))
        else -> Modifier.desktopGlassBody().interfaceWash(glass = true)
    }
    val finish = if (!solid && floating)
        Modifier.desktopGlassFinish(shape, accent = MaterialTheme.colorScheme.primary) else Modifier
    Box(modifier.then(frame).then(body).then(finish), propagateMinConstraints = true) { content() }
}

/** Controls sit on the existing workspace glass or a readable sheet over video. */
@Composable
internal fun DesktopGradientPanel(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    inWorkspace: Boolean = false,
    overVideo: Boolean = false,
    backdrop: HazeState? = null,
    content: @Composable () -> Unit,
) {
    val access = LocalGlassAccessibilitySettings.current
    val system = rememberPlatformAccessibilityPreferences()
    val solid = access.reduceTransparency || access.increaseContrast ||
        system.reduceTransparency || system.increaseContrast
    val sharedGlass = inWorkspace && LocalDesktopLiveGlass.current && !solid
    val shape = remember(cornerRadius) { ContinuousGlassCorners(cornerRadius) }
    val sampledVideo = backdrop.takeIf { overVideo && !solid }
    val frosted = LocalDesktopGlassAppearance.current?.material == DesktopGlassMaterial.FROSTED
    val wash = remember(sharedGlass, solid, overVideo, sampledVideo != null, frosted) {
        when {
            solid -> Brush.verticalGradient(listOf(panelSurface, panelSurface))
            sampledVideo != null -> Brush.linearGradient(
                listOf(panelSurface.copy(alpha = .30f), panelSurface.copy(alpha = .17f)),
            )
            overVideo -> Brush.linearGradient(
                listOf(panelSurface.copy(alpha = if (frosted) .91f else .82f), panelSurface.copy(alpha = if (frosted) .84f else .73f)),
            )
            sharedGlass -> Brush.linearGradient(
                0f to Color(0x43141820),
                .65f to Color(0x5E131821),
                1f to Color(0x78151B28),
            )
            else -> Brush.linearGradient(listOf(Color(0xFF11141A), Color(0xFF202735)))
        }
    }
    val outline = if (access.showBorders || access.increaseContrast)
        Modifier.border(Dp.Hairline, Color.White.copy(alpha = .58f), shape) else Modifier
    val tone = LocalInterfaceGradient.current?.tone ?: InterfaceTone.MIST
    val palette = remember(tone, solid) {
        if (solid) DesktopGlassColors else if (tone == InterfaceTone.REI)
            DesktopGlassColors.copy(primary = tone.darkInk, surfaceTint = tone.darkInk)
        else tone.accent(DesktopGlassColors, dark = true)
    }
    MaterialTheme(colorScheme = palette) {
        CompositionLocalProvider(LocalContentColor provides palette.onSurface) {
            Box(modifier.clip(shape).then(outline), propagateMinConstraints = true) {
                if (sampledVideo != null) LiquidGlassSurface(sampledVideo, Modifier.matchParentSize(),
                    role = GlassSurfaceRole.VIDEO_PANEL, cornerRadius = cornerRadius, elevation = 0.dp,
                    surfaceColor = panelSurface, contentColor = DesktopGlassColors.onSurface,
                    preferSource = true, softCard = false) { }
                Box(Modifier.matchParentSize().background(wash))
                content()
            }
        }
    }
}
