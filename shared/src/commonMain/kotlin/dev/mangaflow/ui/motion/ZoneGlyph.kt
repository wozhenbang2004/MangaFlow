package dev.mangaflow.ui.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.unit.dp

// Atlas V54 icons: fixed keylines, one independently moving part per symbol.
// The art stays inside the button. Its parent owns focus, label and hit testing.
private val layerEase = CubicBezierEasing(.25f, .78f, .30f, 1f)
private enum class ZoneMark(val outline: String, val detail: String) {
    Panels("M3 5Q3 3 5 3H19Q21 3 21 5V19Q21 21 19 21H5Q3 21 3 19ZM3 14H21M13 3L10 14",
        "M6 7H9M6 10H8"),
    Pages("M12 7Q8 4 2 5V19Q8 18 12 21Q16 18 22 19V5Q16 4 12 7V21",
        "M12 7Q14 4 19 2V15Q15 16 12 20Z"),
    Screen("M3 4H21Q22 4 22 6V16Q22 18 20 18H4Q2 18 2 16V6Q2 4 3 4ZM8 21H16",
        "M10 8L15 11L10 14Z"),
    Game("M8 5H16Q20 5 21 11L22 17Q22 21 19 19L15 15H9L5 19Q2 21 2 17L3 11Q4 5 8 5Z",
        "M5.5 10.5H10M7.75 8.25V12.75"),
    Novel("M5 3H17Q19 3 19 5V21H5Q3 21 3 19V5Q3 3 5 3ZM4 17H19M7 8H11M7 12H13",
        "M13 3V10L15 8.4L17 10V3Z"),
}

@Composable
internal fun ZoneGlyph(icon: ImageVector, active: Boolean, motion: Boolean, ink: Color) {
    val mark = when (icon) {
        Icons.AutoMirrored.Outlined.MenuBook -> ZoneMark.Panels
        Icons.Outlined.AutoStories -> ZoneMark.Pages
        Icons.Outlined.Tv -> ZoneMark.Screen
        Icons.Outlined.SportsEsports -> ZoneMark.Game
        Icons.AutoMirrored.Outlined.Article -> ZoneMark.Novel
        else -> null
    }
    val phase = animateFloatAsState(if (motion && active) 1f else 0f,
        if (motion) tween(if (active) 235 else 165, easing = layerEase) else snap(), label = "zone-part")
    if (mark == null) {
        Icon(icon, null, Modifier.size(20.dp).graphicsLayer {
            if (icon == Icons.Outlined.Settings) rotationZ = 45f * phase.value
        }, tint = ink)
        return
    }
    val shell = remember(mark) { PathParser().parsePathString(mark.outline).toPath() }
    val part = remember(mark) { PathParser().parsePathString(mark.detail).toPath() }
    val stroke = remember { Stroke(1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    Canvas(Modifier.size(21.dp)) {
        val t = phase.value
        scale(size.width / 24f, pivot = Offset.Zero) {
            drawPath(shell, ink, style = stroke)
            when (mark) {
                ZoneMark.Panels -> {
                    drawPath(part, ink, style = stroke)
                    // Reveal halftone blocks in the right panel.
                    for (i in 0..5) {
                        val a = (t * 1.6f - i * .12f).coerceIn(0f, 1f)
                        drawRoundRect(ink, Offset(14f + i % 2 * 3f, 5.4f + i / 2 * 2.6f),
                            Size(1.8f, 1.8f), CornerRadius(.45f), alpha = .24f + .76f * a)
                    }
                }
                ZoneMark.Pages -> scale(1f - 1.82f * t, 1f, Offset(12f, 12f)) {
                    drawPath(part, ink, alpha = .37f)
                    drawPath(part, ink, style = stroke)
                }
                ZoneMark.Screen -> {
                    translate(left = -.9f + 1.6f * t) { drawPath(part, ink) }
                    drawLine(ink, Offset(5f, 15.6f), Offset(5f + 13.5f * t, 15.6f),
                        1.4f, StrokeCap.Round, alpha = t)
                }
                ZoneMark.Game -> {
                    rotate(90f * t, Offset(7.75f, 10.5f)) { drawPath(part, ink, style = stroke) }
                    drawCircle(ink, 1.24f + .38f * t, Offset(15f, 11.6f - 1.5f * t))
                    drawCircle(ink, 1.24f, Offset(18f, 9f + 1.5f * t))
                }
                ZoneMark.Novel -> scale(1f, .78f + .55f * t, Offset(15f, 3f)) {
                    drawPath(part, ink)
                }
            }
        }
    }
}
