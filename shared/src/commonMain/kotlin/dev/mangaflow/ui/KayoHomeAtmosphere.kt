package dev.mangaflow.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

internal data class KayoHomeAtmosphere(val field: ImageBitmap, val leftEdge: ImageBitmap, val rightEdge: ImageBitmap)

/** Scoped to a home composition. The cache holds only the small fields, never the source painter. */
internal class KayoHomeAtmospheres {
    private val fields = linkedMapOf<String, KayoHomeAtmosphere>()

    fun forArtwork(owner: String, painter: Painter): KayoHomeAtmosphere? {
        fields.remove(owner)?.let { cached ->
            fields[owner] = cached
            return cached
        }
        val colors = try {
            sampleHomeAtmosphere(painter)
        } catch (_: RuntimeException) {
            // A hardware-only preview or a backend without software readback can still draw the original on screen.
            null
        } ?: return null
        if (fields.size >= 24) fields.remove(fields.keys.first())
        fields[owner] = colors
        return colors
    }
}

/** Average small regions of the decoded jacket. The original is the only place with resolvable linework. */
private fun sampleHomeAtmosphere(painter: Painter): KayoHomeAtmosphere? {
    val columns = 8
    val rows = 6
    val samples = 6
    val width = columns * samples
    val height = rows * samples
    val sample = ImageBitmap(width, height)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(sample), Size(width.toFloat(), height.toFloat())) {
        with(painter) { draw(size = size) }
    }
    val pixels = IntArray(width * height)
    sample.readPixels(pixels)
    val field = ImageBitmap(columns, rows)
    val canvas = Canvas(field)
    val leftEdge = ImageBitmap(columns, rows)
    val rightEdge = ImageBitmap(columns, rows)
    val leftCanvas = Canvas(leftEdge)
    val rightCanvas = Canvas(rightEdge)
    var hasColor = false
    val paint = Paint()
    for (row in 0 until rows) {
        for (column in 0 until columns) {
            var red = 0
            var green = 0
            var blue = 0
            var weight = 0
            for (y in 0 until samples) {
                val start = (row * samples + y) * width + column * samples
                for (i in start until start + samples) {
                    val argb = pixels[i]
                    val alpha = argb ushr 24
                    red += (argb ushr 16 and 255) * alpha
                    green += (argb ushr 8 and 255) * alpha
                    blue += (argb and 255) * alpha
                    weight += alpha
                }
            }
            if (weight > 0) {
                hasColor = true
                val color = Color(red / weight, green / weight, blue / weight, weight / (samples * samples))
                paint.color = color
                canvas.drawRect(column.toFloat(), row.toFloat(), column + 1f, row + 1f, paint)
                if (column == 0 || column == columns - 1) {
                    val edgeCanvas = if (column == 0) leftCanvas else rightCanvas
                    for (x in 0 until columns) {
                        val distance = (if (column == 0) x else columns - 1 - x).toFloat() / (columns - 1)
                        paint.color = color.copy(alpha = color.alpha * distance * distance)
                        edgeCanvas.drawRect(x.toFloat(), row.toFloat(), x + 1f, row + 1f, paint)
                    }
                }
            }
        }
    }
    return if (hasColor) KayoHomeAtmosphere(field, leftEdge, rightEdge) else null
}
