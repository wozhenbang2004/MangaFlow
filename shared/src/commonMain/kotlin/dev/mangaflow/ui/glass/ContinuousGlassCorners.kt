/*
 * Corner construction adapted from figma-squircle.
 * Copyright (c) 2021 Tien Pham
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package dev.mangaflow.ui.glass

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/**
 * The fixed 0.6 smoothing coefficients use the construction in figma-squircle:
 * https://github.com/phamfoo/figma-squircle/blob/45622dc2e9b23d69a44be673d15d1152c50df8d8/src/draw.ts
 * Each corner joins a 36-degree circular arc to two cubic segments.
 */
internal class ContinuousGlassCorners(private val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val width = size.width
        val height = size.height
        val r = with(density) { radius.toPx() }.coerceAtMost(minOf(width, height) / 3.2f)
        if (r <= 0f) return Outline.Rectangle(Rect(0f, 0f, width, height))
        val extent = 1.6f * r
        val a = .5600525f * r
        val b = .28002625f * r
        val c = .21391174f * r
        val d = .10899348f * r
        val end = a + b + c
        val arc = .43701602f * r
        val path = Path()

        fun corner(x: Float, y: Float, dx: Float, dy: Float, rotation: Float) {
            fun px(u: Float, v: Float) = x + dx * u - dy * v
            fun py(u: Float, v: Float) = y + dy * u + dx * v
            path.lineTo(x, y)
            path.cubicTo(px(a, 0f), py(a, 0f), px(a + b, 0f), py(a + b, 0f), px(end, d), py(end, d))
            val cx = px(extent - r, r)
            val cy = py(extent - r, r)
            path.arcTo(Rect(cx - r, cy - r, cx + r, cy + r), rotation - 63f, 36f, false)
            val u = end + arc
            val v = d + arc
            path.cubicTo(px(u + d, v + c), py(u + d, v + c),
                px(u + d, v + b + c), py(u + d, v + b + c), px(extent, extent), py(extent, extent))
        }

        path.moveTo(extent, 0f)
        corner(width - extent, 0f, 1f, 0f, 0f)
        corner(width, height - extent, 0f, 1f, 90f)
        corner(extent, height, -1f, 0f, 180f)
        corner(0f, extent, 0f, -1f, 270f)
        path.close()
        return Outline.Generic(path)
    }
}
