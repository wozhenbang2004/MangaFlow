package dev.mangaflow.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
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
)

/** The transparent scene is composed over the actual pixels beneath the native window. */
@Composable
fun DesktopGlassWorkspace(
    modifier: Modifier = Modifier,
    floating: Boolean = true,
    content: @Composable () -> Unit,
) {
    val access = LocalGlassAccessibilitySettings.current
    val system = rememberPlatformAccessibilityPreferences()
    val solid = !LocalDesktopLiveGlass.current || access.reduceTransparency || access.increaseContrast ||
        system.reduceTransparency || system.increaseContrast
    val glass = remember(solid) {
        if (solid) Brush.verticalGradient(listOf(Color(0xFF0D1015), Color(0xFF202735)))
        else {
            val ink = Color(0xFF08090C)
            Brush.verticalGradient(
                0f to ink,
                .34f to ink.copy(alpha = .98f),
                .56f to ink.copy(alpha = .82f),
                .78f to ink.copy(alpha = .58f),
                1f to ink.copy(alpha = .42f),
            )
        }
    }
    val shape = RoundedCornerShape(if (floating) 18.dp else 0.dp)
    val rim = remember {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = .19f), Color.White.copy(alpha = .045f),
            Color(0xFFCCD8F2).copy(alpha = .15f)))
    }
    val frame = if (floating) Modifier.clip(shape).border(Dp.Hairline, rim, shape)
        else Modifier
    Box(modifier.then(frame).background(glass), propagateMinConstraints = true) { content() }
}

/** Controls sit on the existing workspace glass or a readable sheet over video. */
@Composable
internal fun DesktopGradientPanel(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    inWorkspace: Boolean = false,
    content: @Composable () -> Unit,
) {
    val access = LocalGlassAccessibilitySettings.current
    val solid = access.reduceTransparency || access.increaseContrast
    val sharedGlass = inWorkspace && LocalDesktopLiveGlass.current && !solid
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val wash = remember(sharedGlass, solid) {
        when {
            solid -> Brush.verticalGradient(listOf(panelSurface, panelSurface))
            sharedGlass -> Brush.verticalGradient(
                0f to Color(0xFF0F131B).copy(alpha = .36f),
                1f to Color(0xFF172031).copy(alpha = .10f),
            )
            else -> Brush.verticalGradient(listOf(Color(0xFF10131A), Color(0xFF1D2533)))
        }
    }
    val edge = if (access.showBorders || access.increaseContrast) Color.White.copy(alpha = .58f)
        else Color(0xFFDCE7FD).copy(alpha = .15f)
    MaterialTheme(colorScheme = DesktopGlassColors) {
        CompositionLocalProvider(LocalContentColor provides DesktopGlassColors.onSurface) {
            Box(modifier.clip(shape).border(Dp.Hairline, edge, shape), propagateMinConstraints = true) {
                Box(Modifier.matchParentSize().background(wash))
                content()
            }
        }
    }
}
