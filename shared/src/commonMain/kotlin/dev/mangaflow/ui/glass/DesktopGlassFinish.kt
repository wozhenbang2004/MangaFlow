package dev.mangaflow.ui.glass

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** Modulates transmission of the live compositor backdrop across one continuous surface. */
internal fun Modifier.desktopGlassBody(): Modifier = drawWithCache {
    val width = size.width.coerceAtLeast(1f)
    val height = size.height
    val tint = Brush.linearGradient(
        0f to Color(0xFA08090B),
        .27f to Color(0xF3090B10),
        .55f to Color(0xF010141D),
        .79f to Color(0xEE151B26),
        1f to Color(0xEB1A2230),
        start = Offset(0f, height * .14f),
        end = Offset(.195f * height * height / width, height * .95f),
    )
    val absorption = Brush.radialGradient(
        0f to Color(0x70111520),
        .48f to Color(0x35111520),
        1f to Color.Transparent,
        center = Offset(-width * .08f, height * .58f),
        radius = (width * .67f).coerceAtLeast(1f),
    )
    onDrawBehind {
        drawRect(tint)
        drawRect(absorption)
    }
}

/** A quiet glint along part of the existing edge, fading away before it reads as a frame. */
internal fun Modifier.desktopGlassFinish(shape: Shape, compact: Boolean = false,
    accent: Color = Color(0xFFBCD6FF)): Modifier = drawWithCache {
    val width = size.width
    val height = size.height
    val outline = shape.createOutline(size, layoutDirection, this)
    val glint = Brush.radialGradient(
        0f to lerp(accent, Color.White, .45f).copy(alpha = if (compact) .21f else .17f),
        .42f to accent.copy(alpha = .095f),
        1f to Color.Transparent,
        center = if (compact) Offset(width * .24f, -height * .10f) else Offset(width * .30f, height * 1.03f),
        radius = (if (compact) width * .70f else width * .45f).coerceAtLeast(1f),
    )
    val edge = Stroke(if (compact) 1.8.dp.toPx() else 2.dp.toPx())
    onDrawBehind { drawOutline(outline, glint, style = edge) }
}
