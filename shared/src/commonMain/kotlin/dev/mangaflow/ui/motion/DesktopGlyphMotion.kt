package dev.mangaflow.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import kotlin.math.abs
import kotlin.math.sqrt

// Compose adaptation of pqoqubbw/icons @ 0f9920917a5d45d1d263299d56f9015c69c21b70, MIT.
// The 24-unit Lucide paths and gesture variants are listed in THIRD_PARTY_NOTICES.
private enum class NavigationGlyph(val path: String, val detail: String = "") {
    Compass("M16.24 7.76 14.12 14.12 7.76 16.24 9.88 9.88Z"),
    Chart("M3 3v16a2 2 0 0 0 2 2h16"),
    Bookmark("m19 21-7-4-7 4V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v16z"),
    Download("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "M7 10l5 5 5-5M12 15V3"),
    // Kayo extensions. Preserve the frame and move only the working parts.
    History("M3 10A9 9 0 1 1 4 16M3 5V10H8", "M12 7V12L15 14"),
    Calendar("M3 7Q3 5 5 5H19Q21 5 21 7V19Q21 21 19 21H5Q3 21 3 19ZM7 3V7M17 3V7M3 10H21",
        "M8 15L11 18L16 13"),
    Sliders("M3 6H21M3 12H21M3 18H21"),
}

private val bookmarkX = floatArrayOf(1f, .9f, 1.1f, .95f, 1f)
private val bookmarkY = floatArrayOf(1f, 1.3f, .9f, 1.05f, 1f)
private val searchX = floatArrayOf(0f, 0f, -3f, 0f)
private val searchY = floatArrayOf(0f, -4f, 0f, 0f)

private fun FloatArray.sample(progress: Float): Float {
    val frame = progress.coerceIn(0f, 1f) * lastIndex
    val from = frame.toInt().coerceAtMost(lastIndex - 1)
    return this[from] + (this[from + 1] - this[from]) * (frame - from)
}

@Composable
private fun engaged(source: MutableInteractionSource): Boolean {
    val hovered = source.collectIsHoveredAsState()
    val focused = motionFocusVisible(source.collectIsFocusedAsState().value)
    return hovered.value || focused
}

@Composable
internal fun DesktopNavigationIcon(icon: ImageVector, source: MutableInteractionSource, enabled: Boolean, tint: Color) {
    val glyph = when (icon) {
        Icons.Outlined.Explore -> NavigationGlyph.Compass
        Icons.Outlined.Leaderboard -> NavigationGlyph.Chart
        Icons.Outlined.Bookmarks -> NavigationGlyph.Bookmark
        Icons.Outlined.FileDownload, Icons.Outlined.DownloadForOffline -> NavigationGlyph.Download
        Icons.Outlined.History -> NavigationGlyph.History
        Icons.Outlined.CalendarMonth -> NavigationGlyph.Calendar
        Icons.Outlined.Tune -> NavigationGlyph.Sliders
        else -> {
            Icon(icon, null, Modifier.size(18.dp).desktopGlyphMotion(source, enabled), tint = tint)
            return
        }
    }
    val path = remember(glyph) { PathParser().parsePathString(glyph.path).toPath() }
    val detail = remember(glyph) { glyph.detail.takeIf { it.isNotEmpty() }?.let { PathParser().parsePathString(it).toPath() } }
    val stroke = remember { Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val motion = enabled && LocalMotionEnabled.current
    val active = motion && engaged(source)
    val pressed = motion && source.collectIsPressedAsState().value
    val travel = remember(glyph, source) { Animatable(0f) }
    // Keep the current value on interruption. Bookmark and chart finish in their neutral pose.
    LaunchedEffect(active, motion, travel) {
        when {
            !motion -> travel.snapTo(0f)
            !active -> {
                if (glyph == NavigationGlyph.Chart || glyph == NavigationGlyph.Bookmark) {
                    if (travel.value > 0f) travel.animateTo(1f, tween(MangaMotion.Quick))
                } else travel.animateTo(0f, tween(MangaMotion.StateSwapEnter, easing = MangaMotion.EnterEasing))
            }
            glyph == NavigationGlyph.Download -> travel.animateTo(1f, spring(10f / (2f * sqrt(200f)), 200f))
            glyph == NavigationGlyph.Compass -> travel.animateTo(1f, spring(15f / (2f * sqrt(120f)), 120f))
            glyph == NavigationGlyph.History || glyph == NavigationGlyph.Calendar ||
                glyph == NavigationGlyph.Sliders -> travel.animateTo(1f, tween(245, easing = MangaMotion.EnterEasing))
            else -> {
                if (travel.value == 1f) travel.snapTo(0f)
                travel.animateTo(1f, tween(if (glyph == NavigationGlyph.Chart) 480 else 420, easing = LinearEasing))
            }
        }
    }
    val pressure = animateFloatAsState(if (pressed) .88f else 1f,
        tween(if (pressed) MangaMotion.GlyphDown else MangaMotion.Quick), label = "navigation-contact")
    Canvas(Modifier.size(18.dp)) {
        val t = if (motion) travel.value else 0f
        scale(size.width / 24f, pivot = Offset.Zero) {
            val pivot = Offset(12f, 12f)
            scale(if (motion) pressure.value else 1f, pivot = pivot) {
                when (glyph) {
                    NavigationGlyph.Compass -> {
                        drawCircle(tint, 10f, pivot, style = stroke)
                        rotate(t * 360f, pivot) { drawPath(path, tint, style = stroke) }
                    }
                    NavigationGlyph.Chart -> {
                        drawPath(path, tint, style = stroke)
                        for (column in 0..2) {
                            // Stagger the three path lengths. Keep a short visible stem at the turn.
                            val phase = ((t * 5f - column) / 3f).coerceIn(0f, 1f)
                            val length = .22f + .78f * abs(phase * 2f - 1f)
                            val height = when (column) {
                                0 -> 3f
                                1 -> 8f
                                else -> 12f
                            }
                            val x = 8f + column * 5f
                            drawLine(tint, Offset(x, 17f), Offset(x, 17f - length * height), 2f, StrokeCap.Round)
                        }
                    }
                    NavigationGlyph.Bookmark -> scale(bookmarkX.sample(t), bookmarkY.sample(t), pivot) {
                        drawPath(path, tint, style = stroke)
                    }
                    NavigationGlyph.Download -> {
                        drawPath(path, tint, style = stroke)
                        translate(top = 2f * t) { drawPath(requireNotNull(detail), tint, style = stroke) }
                    }
                    NavigationGlyph.History -> {
                        drawPath(path, tint, style = stroke)
                        rotate(-95f * t, pivot) { drawPath(requireNotNull(detail), tint, style = stroke) }
                    }
                    NavigationGlyph.Calendar -> {
                        drawPath(path, tint, style = stroke)
                        scale(.8f + .2f * t, .8f + .2f * t, Offset(12f, 15f)) {
                            drawPath(requireNotNull(detail), tint, .44f + .56f * t, stroke)
                        }
                    }
                    NavigationGlyph.Sliders -> {
                        drawPath(path, tint, style = stroke)
                        for (i in 0..2) {
                            val x = when (i) { 0 -> 8f + 7f * t; 1 -> 16f - 8f * t; else -> 10f + 3f * t }
                            drawCircle(tint, 2.65f, Offset(x, 6f + 6f * i))
                        }
                    }
                }
            }
        }
    }
}

internal enum class GlyphMotion { Lift, Back, Forward, Bookmark, Search, Filter, Rotate, Cover, Download }

@Composable
internal fun Modifier.desktopGlyphMotion(
    source: MutableInteractionSource,
    enabled: Boolean,
    glyph: GlyphMotion = GlyphMotion.Lift,
    iconEngaged: Boolean? = null,
): Modifier {
    if (platformKind != PlatformKind.DESKTOP || !enabled || !LocalMotionEnabled.current) return this
    val active = iconEngaged ?: engaged(source)
    val direction = LocalLayoutDirection.current
    val progress = animateFloatAsState(if (active) 1f else 0f,
        when {
            !active -> tween(MangaMotion.StateSwapEnter, easing = MangaMotion.EnterEasing)
            glyph == GlyphMotion.Rotate -> spring(25f / (2f * sqrt(250f)), 250f)
            glyph == GlyphMotion.Search -> tween(380, easing = LinearEasing)
            else -> spring(MangaMotion.GlyphDamping, MangaMotion.GlyphStiffness)
        }, visibilityThreshold = .002f, label = "desktop-glyph")
    return graphicsLayer {
        val amount = progress.value
        when (glyph) {
            GlyphMotion.Back, GlyphMotion.Forward -> {
                val left = (glyph == GlyphMotion.Back) == (direction == LayoutDirection.Ltr)
                translationX = (if (left) -2.dp else 2.dp).toPx() * amount
            }
            GlyphMotion.Rotate -> rotationZ = 50f * amount
            GlyphMotion.Bookmark -> rotationZ = -9f * amount
            GlyphMotion.Search -> {
                translationX = searchX.sample(amount) * size.width / 32f
                translationY = searchY.sample(amount) * size.height / 32f
            }
            GlyphMotion.Filter -> scaleX = 1f + amount * .20f
            GlyphMotion.Download -> translationY = 2.dp.toPx() * amount
            GlyphMotion.Cover, GlyphMotion.Lift -> {
                val cover = glyph == GlyphMotion.Cover
                translationY = -1.dp.toPx() * amount
                scaleX = 1f + amount * if (cover) .025f else .095f
                scaleY = scaleX
            }
        }
    }
}
