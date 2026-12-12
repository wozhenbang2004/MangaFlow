package dev.mangaflow.ui.motion

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Atlas V54 ticks. Only the nearest marks grow. Geometry and the release value
 * always come from the unmodified slider, even for long books and RTL tracks. */
internal fun DrawScope.drawInspectionTicks(
    start: Float, end: Float, fraction: Float, amount: Float, ink: Color, divisions: Int,
) {
    if (amount <= .01f || divisions <= 1) return
    val width = abs(end - start)
    if (width < 96.dp.toPx()) return
    val step = ceil(divisions * 7.dp.toPx() / width).toInt().coerceAtLeast(1)
    val target = fraction.coerceIn(0f, 1f) * divisions / step
    val nearest = target.roundToInt()
    val strength = amount.coerceIn(0f, 1f)
    val baseline = center.y - 3.dp.toPx()
    for (tick in (nearest - 5)..(nearest + 5)) {
        val index = tick * step
        if (index <= 0 || index >= divisions) continue
        val x = start + (end - start) * (index.toFloat() / divisions)
        val proximity = (1f - abs(tick - target) / 5f).coerceAtLeast(0f)
        if (proximity <= 0f) continue
        val length = (if (tick % 5 == 0) 4.dp else 2.dp).toPx() + 5.dp.toPx() * proximity
        drawLine(ink, Offset(x, baseline), Offset(x, baseline - length * strength),
            strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round, alpha = strength * proximity * .85f)
    }
}
