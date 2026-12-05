package dev.mangaflow.ui.glass

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface

val LocalDesktopPanelWallpaper = staticCompositionLocalOf<suspend () -> ImageBitmap?> { { null } }

private val panelSurface = Color(0xFF11141B)
private val panelColors = darkColorScheme(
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

/** One continuous surface, with the current Windows wallpaper behind the Haze material. */
@Composable
internal fun DesktopGradientPanel(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    content: @Composable () -> Unit,
) {
    val access = LocalGlassAccessibilitySettings.current
    val solid = access.reduceTransparency || access.increaseContrast
    val loadWallpaper = LocalDesktopPanelWallpaper.current
    val wallpaper by produceState<ImageBitmap?>(null, loadWallpaper, solid) {
        value = if (solid) null else loadWallpaper()
    }
    val image = wallpaper.takeUnless { solid }
    val source = rememberHazeState()
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val wash = remember(image != null, solid) {
        when {
            solid -> Brush.verticalGradient(listOf(panelSurface, panelSurface))
            image == null -> Brush.verticalGradient(listOf(Color(0xFF0E1117), Color(0xFF222B39)))
            else -> Brush.verticalGradient(
                0f to Color(0xFF0D1016).copy(alpha = .97f),
                .32f to panelSurface.copy(alpha = .93f),
                .68f to panelSurface.copy(alpha = .82f),
                1f to Color(0xFF172031).copy(alpha = .64f),
            )
        }
    }
    val edge = if (access.showBorders || access.increaseContrast) Color.White.copy(alpha = .58f)
        else Color(0xFFDCE7FD).copy(alpha = .15f)
    MaterialTheme(colorScheme = panelColors) {
        CompositionLocalProvider(LocalContentColor provides panelColors.onSurface) {
            Box(modifier.clip(shape).border(Dp.Hairline, edge, shape), propagateMinConstraints = true) {
                if (image != null) {
                    Image(image, contentDescription = null, modifier = Modifier.matchParentSize().mangaHazeSource(source),
                        contentScale = ContentScale.Crop)
                    LiquidGlassSurface(source, Modifier.matchParentSize(), cornerRadius = cornerRadius,
                        role = GlassSurfaceRole.DESKTOP_PANEL, surfaceColor = panelSurface, elevation = 0.dp,
                        preferSource = true) {}
                }
                Box(Modifier.matchParentSize().background(wash))
                content()
            }
        }
    }
}
