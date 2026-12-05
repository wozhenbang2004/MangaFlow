package dev.mangaflow.ui.glass

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

/**
 * The compositor supplies the live scene through the translucent body. These low-alpha
 * reflections sit on the inside of the same clipped outline and leave the content untouched.
 */
internal fun Modifier.desktopGlassFinish(shape: Shape, compact: Boolean = false, rim: Boolean = true): Modifier =
    drawWithCache {
        val w = size.width
        val h = size.height
        val outline = shape.createOutline(size, layoutDirection, this)
        val topLight = Brush.radialGradient(
            0f to Color(0xFFD6EBFF).copy(alpha = if (compact) .26f else .15f),
            .52f to Color(0xFFBECDFF).copy(alpha = if (compact) .07f else .035f),
            1f to Color.Transparent,
            center = Offset(w * .21f, -h * .32f),
            radius = (if (compact) w * .64f else minOf(w * .61f, h * .67f)).coerceAtLeast(1f),
        )
        val bottomLight = Brush.radialGradient(
            0f to Color(0xFFA1BEED).copy(alpha = if (compact) .25f else .15f),
            .57f to Color(0xFFB6BFF3).copy(alpha = if (compact) .065f else .038f),
            1f to Color.Transparent,
            center = Offset(w * .77f, h * (if (compact) 1.48f else 1.16f)),
            radius = (if (compact) w * .65f else minOf(w * .68f, h * .72f)).coerceAtLeast(1f),
        )
        val polishedEdge = Brush.linearGradient(
            0f to Color.White.copy(alpha = if (compact) .52f else .32f),
            .26f to Color(0xFFD1E4FC).copy(alpha = if (compact) .22f else .13f),
            .53f to Color.White.copy(alpha = .035f),
            .76f to Color(0xFF8295BB).copy(alpha = .12f),
            1f to Color(0xFFDCE8FF).copy(alpha = if (compact) .39f else .25f),
            start = Offset.Zero,
            end = Offset(w * .82f, h),
        )
        val bevel = Brush.linearGradient(
            0f to Color(0xFFCCDEF8).copy(alpha = if (compact) .23f else .17f),
            .30f to Color(0xFFA5B7DD).copy(alpha = .075f),
            .60f to Color(0xFF030811).copy(alpha = .10f),
            1f to Color(0xFF060D1C).copy(alpha = if (compact) .36f else .28f),
            start = Offset.Zero,
            end = Offset(w * .38f, h),
        )
        val innerReflection = Brush.linearGradient(
            0f to Color.Transparent,
            .45f to Color.Transparent,
            .74f to Color(0xFFC3DAF8).copy(alpha = if (compact) .15f else .08f),
            1f to Color(0xFFDBE9FF).copy(alpha = if (compact) .25f else .17f),
            start = Offset.Zero,
            end = Offset(w * .28f, h),
        )
        val inset = if (compact) 2.dp.toPx() else 3.dp.toPx()
        val broadEdge = Stroke(if (compact) 7.dp.toPx() else 10.dp.toPx())
        onDrawWithContent {
            drawRect(topLight)
            drawRect(bottomLight)
            drawContent()
            if (rim) {
                // Only the inner half of these strokes survives the surface clip.
                drawOutline(outline, bevel, style = broadEdge)
                if (w > inset * 2 && h > inset * 2) {
                    scale(1f - inset * 2 / w, 1f - inset * 2 / h) {
                        drawOutline(outline, innerReflection, style = Stroke(1.dp.toPx()))
                    }
                }
                drawOutline(outline, polishedEdge, style = Stroke(if (compact) 1.7.dp.toPx() else 2.dp.toPx()))
            }
        }
    }
