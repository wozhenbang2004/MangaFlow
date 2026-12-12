package dev.mangaflow.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import dev.mangaflow.typography.MangaFontScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.glass.DesktopGlassColors
import dev.mangaflow.ui.glass.DesktopGlassMaterial
import dev.mangaflow.ui.glass.GlassFinish
import dev.mangaflow.ui.glass.InterfaceGradient
import dev.mangaflow.ui.glass.InterfaceTone
import dev.mangaflow.ui.glass.LocalDesktopGlassAppearance
import dev.mangaflow.ui.glass.LocalGlassFinish
import dev.mangaflow.ui.glass.LocalInterfaceGradient
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.ui.glass.LocalDesktopLiveGlass
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences

/** Native score, scale and heat digits share the selected numeric scene and a readable minimum. */
@Composable
fun mangaMetricValueStyle(size: TextUnit = 12.sp, lineHeight: TextUnit = 16.sp): TextStyle = TextStyle(
    fontFamily = mangaFontFamily(MangaFontScene.NUMBERS), fontWeight = FontWeight.Medium,
    fontSize = if (size.value < 12f) 12.sp else size,
    lineHeight = lineHeight, letterSpacing = 0.sp, fontFeatureSettings = "tnum",
)

/** Measure a stable slot for a changing value. Observe resolved fonts and density,
 * never use the live progress text as a layout key. */
@Composable
internal fun metricSlotWidth(pattern: String, style: TextStyle): Dp =
    metricSlotWidth(remember(pattern) { AnnotatedString(pattern) }, style)

@Composable
internal fun metricSlotWidth(pattern: AnnotatedString, style: TextStyle): Dp {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(pattern, style, density, measurer) {
        derivedStateOf {
            val width = measurer.measure(pattern, style, maxLines = 1).size.width
            with(density) { (width + 1).toDp() }
        }
    }.value
}

// Neutral paper and graphite leave the strongest colours to the actual cover.
// Slate blue marks selection and the next action across phone and desktop.
internal val MangaLightColorScheme = lightColorScheme(
    primary = Color(0xFF385E80), onPrimary = Color.White,
    primaryContainer = Color(0xFFDFECFA), onPrimaryContainer = Color(0xFF1D3E5F),
    secondary = Color(0xFF525F70), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9EFF5), onSecondaryContainer = Color(0xFF344254),
    tertiary = Color(0xFF78604D), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF2E9DF), onTertiaryContainer = Color(0xFF4F3B2C),
    background = Color(0xFFF8F9FB), onBackground = Color(0xFF1B2028),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF1B2028),
    surfaceVariant = Color(0xFFEAEFF4), onSurfaceVariant = Color(0xFF515D6B),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF2F4F7),
    surfaceContainer = Color(0xFFECEFF4), surfaceContainerHigh = Color(0xFFE7EBF0),
    surfaceContainerHighest = Color(0xFFE0E5EC), surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFDDE2E9), outline = Color(0xFF737F8C), outlineVariant = Color(0xFFD9DFE7),
    inverseSurface = Color(0xFF28313E), inverseOnSurface = Color(0xFFF3F6FA),
    inversePrimary = Color(0xFFACD1F7), scrim = Color(0xFF18212E),
    error = Color(0xFFA33F3C), onError = Color.White,
    errorContainer = Color(0xFFF8E6E2), onErrorContainer = Color(0xFF692C29),
)
internal val MangaDarkColorScheme = darkColorScheme(
    primary = Color(0xFFA7CAF0), onPrimary = Color(0xFF102F4B),
    primaryContainer = Color(0xFF243D57), onPrimaryContainer = Color(0xFFDCEBFF),
    secondary = Color(0xFFBCC8D7), onSecondary = Color(0xFF223042),
    secondaryContainer = Color(0xFF293441), onSecondaryContainer = Color(0xFFDFE8F4),
    tertiary = Color(0xFFD9BDA6), onTertiary = Color(0xFF3F3026),
    tertiaryContainer = Color(0xFF46382F), onTertiaryContainer = Color(0xFFF3E1D2),
    background = Color(0xFF111419), onBackground = Color(0xFFF0F3F8),
    surface = Color(0xFF1A1E25), onSurface = Color(0xFFF0F3F8),
    surfaceVariant = Color(0xFF2A303A), onSurfaceVariant = Color(0xFFB7C1CF),
    surfaceContainerLowest = Color(0xFF0D1015), surfaceContainerLow = Color(0xFF161A21),
    surfaceContainer = Color(0xFF20252E), surfaceContainerHigh = Color(0xFF272D37),
    surfaceContainerHighest = Color(0xFF303845), surfaceBright = Color(0xFF38424F),
    surfaceDim = Color(0xFF101319), outline = Color(0xFF8996A7), outlineVariant = Color(0xFF3A4350),
    inverseSurface = Color(0xFFE4E9F1), inverseOnSurface = Color(0xFF26303E),
    inversePrimary = Color(0xFF385E80), scrim = Color(0xFF080D0F),
    error = Color(0xFFFFB3AC), onError = Color(0xFF591E1C),
    errorContainer = Color(0xFF542B2A), onErrorContainer = Color(0xFFFFDBD5),
)

// Large desktop surfaces sit beside full-colour covers for long periods. Give paper and
// secondary controls neutral grounds; keep the existing accent and all source/status colours.
private val desktopLightColors = MangaLightColorScheme.copy(
    background = Color(0xFFF7F8FA), onBackground = Color(0xFF22272C),
    surface = Color(0xFFFCFCFD), onSurface = Color(0xFF22272C),
    surfaceBright = Color.White, surfaceDim = Color(0xFFDBDEE2),
    surfaceVariant = Color(0xFFEBEEF0), onSurfaceVariant = Color(0xFF525B64),
    surfaceContainerLow = Color(0xFFF4F5F7), surfaceContainer = Color(0xFFEEF0F2),
    surfaceContainerHigh = Color(0xFFE8EBEE), surfaceContainerHighest = Color(0xFFE1E5E8),
    outlineVariant = Color(0xFFD9DEE3),
)

@Composable
internal fun mangaOverlayScrim(): Color {
    val colors = MaterialTheme.colorScheme
    val light = colors.surface.luminance() > .5f
    val strong = LocalPlatformAccessibilityPreferences.current.increaseContrast
    return colors.scrim.copy(alpha = if (strong) .34f else if (light) .16f else .26f)
}

/** Small evidence-backed status marks; selection and actions keep the theme's primary. */
@Immutable
internal data class MangaStatusColors(
    val success: Color,
    val activity: Color,
    val waiting: Color,
    val error: Color,
    val neutral: Color,
)

@Composable
internal fun mangaStatusColors(): MangaStatusColors {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    return MangaStatusColors(
        success = if (dark) Color(0xFF8FD1A8) else Color(0xFF32754F),
        activity = if (dark) Color(0xFF79CAD0) else Color(0xFF246D7B),
        waiting = if (dark) Color(0xFFE2BB78) else Color(0xFF8D641F),
        error = colors.error,
        neutral = colors.onSurfaceVariant,
    )
}

/** UI chrome retains its own family; titles, prose and numeric text opt into their scene at the leaf. */
private fun readerTypography(family: FontFamily): Typography {
    fun text(size: Int, height: Int, weight: FontWeight) = TextStyle(
        fontFamily = family, fontWeight = weight, fontSize = size.sp,
        lineHeight = height.sp, letterSpacing = 0.sp)
    fun heading(size: Int, height: Int) = text(size, height, FontWeight.SemiBold)
        .copy(letterSpacing = (-.25f).sp, lineBreak = LineBreak.Heading)
    return Typography(
        displayLarge = heading(36, 44),
        displayMedium = heading(32, 40),
        displaySmall = heading(28, 36),
        headlineLarge = heading(28, 36),
        headlineMedium = heading(24, 32),
        headlineSmall = heading(22, 30),
        titleLarge = heading(20, 27),
        titleMedium = text(16, 24, FontWeight.Medium),
        titleSmall = text(14, 20, FontWeight.Medium),
        bodyLarge = text(16, 26, FontWeight.Normal),
        bodyMedium = text(14, 22, FontWeight.Normal),
        bodySmall = text(12, 18, FontWeight.Normal),
        labelLarge = text(14, 20, FontWeight.Medium),
        labelMedium = text(12, 18, FontWeight.Medium),
        labelSmall = text(12, 18, FontWeight.Medium),
    )
}

@Composable
fun MangaFlowTheme(content: @Composable () -> Unit) {
    MangaFontProvider {
        val family = mangaFontFamily(MangaFontScene.INTERFACE)
        val desktopGlass = platformKind == PlatformKind.DESKTOP && LocalDesktopLiveGlass.current
        // Desktop chrome and the nested content theme must observe one choice.
        val context = LocalMangaContext.current
        val appearance = LocalInterfaceGradient.current ?: remember(context) {
            InterfaceGradient(preferences(context, "interface-appearance"))
        }
        val tone = appearance.tone
        val access = LocalPlatformAccessibilityPreferences.current
        val highContrast = access.increaseContrast
        val character = tone.illustration != null && !highContrast
        val dark = if (character) tone == InterfaceTone.KAYOKO else desktopGlass || isSystemInDarkTheme()
        val typography = remember(family, tone) {
            val type = readerTypography(family)
            when (tone) {
                InterfaceTone.KAYOKO -> type.copy(
                    titleLarge = type.titleLarge.copy(letterSpacing = (-.42f).sp, fontWeight = FontWeight.SemiBold),
                    titleMedium = type.titleMedium.copy(letterSpacing = (-.18f).sp))
                InterfaceTone.REI -> type.copy(
                    titleLarge = type.titleLarge.copy(letterSpacing = .18.sp, fontWeight = FontWeight.Medium),
                    labelMedium = type.labelMedium.copy(fontFeatureSettings = "tnum"))
                else -> type
            }
        }
        val finish = when {
            highContrast || access.reduceTransparency -> GlassFinish.SOLID
            LocalDesktopGlassAppearance.current?.material == DesktopGlassMaterial.FROSTED -> GlassFinish.SOFT
            else -> GlassFinish.CLEAR
        }
        val colors = remember(dark, highContrast, desktopGlass, tone) {
            val base = when {
                desktopGlass && !dark -> desktopLightColors.copy(background = Color.Transparent)
                desktopGlass -> DesktopGlassColors.copy(background = Color.Transparent)
                dark -> MangaDarkColorScheme
                platformKind == PlatformKind.DESKTOP -> desktopLightColors
                else -> MangaLightColorScheme
            }
            if (!highContrast) tone.accent(base, dark) else base.copy(
                onBackground = if (dark) Color.White else Color(0xFF101820),
                onSurface = if (dark) Color.White else Color(0xFF101820),
                primary = if (dark) Color(0xFFC9E5FF) else Color(0xFF1B466F),
                onPrimary = if (dark) Color(0xFF0D2036) else Color.White,
                onSurfaceVariant = if (dark) Color(0xFFE2EAF5) else Color(0xFF323F50),
                outline = if (dark) Color(0xFFB6C4C1) else Color(0xFF526166),
            )
        }
        CompositionLocalProvider(LocalInterfaceGradient provides appearance, LocalGlassFinish provides finish) {
            MaterialTheme(colorScheme = colors, typography = typography) {
                if (desktopGlass) CompositionLocalProvider(LocalContentColor provides colors.onSurface, content = content)
                else content()
            }
        }
    }
}
