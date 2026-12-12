package dev.mangaflow.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.LayoutDirection
import dev.mangaflow.platform.storage.Preferences
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion

/** Derived from the existing desktop material and OS accessibility preference. */
internal enum class GlassFinish { CLEAR, SOFT, SOLID }
internal val LocalGlassFinish = compositionLocalOf { GlassFinish.CLEAR }

/** Paired light sources and separate, legible foreground inks. Artwork is never a tint target. */
internal enum class InterfaceTone(
    val label: String,
    val start: Color, val end: Color,
    val lightInk: Color, val darkInk: Color,
) {
    MIST("雾蓝", Color(0xFF7CA9E7), Color(0xFF86CFDB), Color(0xFF385E80), Color(0xFFA7CAF0)),
    TIDE("海盐", Color(0xFF31B4AD), Color(0xFF82B4F9), Color(0xFF086562), Color(0xFF81DDD4)),
    GROVE("青松", Color(0xFF5BAB82), Color(0xFFC6D77B), Color(0xFF326343), Color(0xFFA3DDAA)),
    IRIS("紫藤", Color(0xFFA185F1), Color(0xFFED9ACF), Color(0xFF62469E), Color(0xFFCEB9FF)),
    BLOOM("樱霞", Color(0xFFEC87A9), Color(0xFFFFBD8D), Color(0xFF92415F), Color(0xFFFFB2CA)),
    AMBER("琥珀", Color(0xFFE49459), Color(0xFFF3CD75), Color(0xFF85491B), Color(0xFFF9C18D)),
    AURORA("极光", Color(0xFF68DFC0), Color(0xFF9577F2), Color(0xFF414F9A), Color(0xFFB7C4FF)),
    GRAPHITE("石墨", Color(0xFF8594A6), Color(0xFFB2AFB3), Color(0xFF465363), Color(0xFFCAD3DC));

    fun accent(base: ColorScheme, dark: Boolean): ColorScheme {
        if (this == MIST) return base
        val primary = if (dark) darkInk else lightInk
        val onDarkInk = lerp(Color(0xFF0C1117), lightInk, .32f)
        return base.copy(
            primary = primary,
            onPrimary = if (dark) onDarkInk else Color.White,
            primaryContainer = if (dark) lerp(Color(0xFF14181F), lightInk, .50f)
                else lerp(Color.White, start, .22f),
            onPrimaryContainer = if (dark) lerp(Color.White, darkInk, .32f) else onDarkInk,
            inversePrimary = if (dark) lightInk else darkInk,
            surfaceTint = primary,
        )
    }
}

internal enum class WashDepth(val label: String, val amount: Float) {
    FLAT("纯色", 0f), LOW("轻柔", .53f), NORMAL("适中", 1f), RICH("浓郁", 1.52f)
}

internal class InterfaceGradient(private val prefs: Preferences) {
    var tone by mutableStateOf(InterfaceTone.entries.firstOrNull { it.name == prefs.getString("tone") }
        ?: InterfaceTone.MIST)
        private set
    var depth by mutableStateOf(WashDepth.entries.firstOrNull { it.name == prefs.getString("depth") }
        ?: WashDepth.LOW)
        private set

    fun select(nextTone: InterfaceTone = tone, nextDepth: WashDepth = depth) {
        if (nextTone == tone && nextDepth == depth) return
        prefs.edit().putString("tone", nextTone.name).putString("depth", nextDepth.name).apply()
        tone = nextTone
        depth = nextDepth
    }
}

internal val LocalInterfaceGradient = staticCompositionLocalOf<InterfaceGradient?> { null }

/** Animate only the two brushes on a palette edit. Lists, text and video have no frame clock. */
@Composable
internal fun Modifier.interfaceWash(
    glass: Boolean = false,
    preview: Boolean = false,
    strength: Float = 1f,
): Modifier {
    val preference = LocalInterfaceGradient.current ?: return this
    val access = LocalPlatformAccessibilityPreferences.current
    if (access.increaseContrast || LocalGlassFinish.current == GlassFinish.SOLID) return this
    val tone = preference.tone
    val dark = glass || MaterialTheme.colorScheme.surface.luminance() < .5f
    val amount = preference.depth.amount * strength * when {
        glass -> .16f
        dark -> .185f
        else -> .225f
    }
    val motion = LocalMotionEnabled.current
    val from = animateColorAsState(tone.start.copy(alpha = amount),
        if (motion) tween(MangaMotion.SelectionSettle, easing = MangaMotion.EnterEasing) else snap(),
        label = "workspace-leading-light")
    val to = animateColorAsState(tone.end.copy(alpha = amount * .85f),
        if (motion) tween(MangaMotion.SelectionSettle, easing = MangaMotion.EnterEasing) else snap(),
        label = "workspace-trailing-light")
    return drawWithCache {
        val left = from.value
        val right = to.value
        if (size.minDimension <= 0f || (left.alpha == 0f && right.alpha == 0f)) {
            onDrawBehind { }
        } else {
            val rtl = layoutDirection == LayoutDirection.Rtl
            val w = size.width
            val h = size.height
            val wide = w >= h
            val a = Offset(if (rtl) w * .94f else w * .06f, if (wide) h * .13f else 0f)
            val b = Offset(if (rtl) w * .04f else w * .96f, h * if (preview) .91f else .79f)
            val radius = size.maxDimension * if (wide) .80f else .66f
            val first = Brush.radialGradient(listOf(left, left.copy(alpha = 0f)), a, radius)
            val second = Brush.radialGradient(listOf(right, right.copy(alpha = 0f)), b, radius * .96f)
            onDrawBehind {
                drawRect(first)
                drawRect(second)
            }
        }
    }
}
