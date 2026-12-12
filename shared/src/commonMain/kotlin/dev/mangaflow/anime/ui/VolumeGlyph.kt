package dev.mangaflow.anime.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.sceneMotionEnabled

/** V54 wave. Keep the speaker stationary and show the actual setting in the arcs. */
@Composable
internal fun VolumeGlyph(level: Float, label: String) {
    val clear = LocalClearVideoGlass.current
    val ink = LocalContentColor.current
    val target = level.coerceIn(0f, 1f)
    val volume = animateFloatAsState(target, if (sceneMotionEnabled()) tween(85) else snap(),
        label = "volume-arcs")
    val speaker = remember { PathParser().parsePathString("M2 9H6L11 5V19L6 15H2Z").toPath() }
    val stroke = remember { Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val under = remember { Stroke(3.7f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    Canvas(Modifier.size(20.dp).semantics { contentDescription = label }) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            fun parts(color: Color, pen: Stroke) {
                drawPath(speaker, color, style = pen)
                if (target <= 0f) {
                    drawLine(color, Offset(15f, 9f), Offset(21f, 15f), pen.width, StrokeCap.Round)
                    drawLine(color, Offset(15f, 15f), Offset(21f, 9f), pen.width, StrokeCap.Round)
                } else for (i in 0..2) {
                    val wave = (volume.value * 3f - i).coerceIn(0f, 1f)
                    if (i > 0 && wave <= .01f) continue
                    val radius = 5f + 3.25f * i
                    val angle = 14f + 26f * wave
                    drawArc(color, -angle, 2f * angle, false, Offset(10f - radius, 12f - radius),
                        Size(radius * 2f, radius * 2f), alpha = if (i == 0) 1f else wave, style = pen)
                }
            }
            if (clear) parts(Color.White, under)
            parts(ink, stroke)
        }
    }
}
