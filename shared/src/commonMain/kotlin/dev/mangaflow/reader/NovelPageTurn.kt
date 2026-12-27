package dev.mangaflow.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import kotlin.math.abs

/** Claim one horizontal touch only after direction is clear. Vertical reading,
 * a second finger, child actions and the system's back edges keep ownership. */
@Composable
internal fun Modifier.novelPageSwipe(enabled: Boolean, pageStep: () -> Float, onTurn: (Float) -> Unit): Modifier {
    val turn by rememberUpdatedState(onTurn)
    val measureStep by rememberUpdatedState(pageStep)
    if (!enabled) return this
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (down.type != PointerType.Touch) return@awaitEachGesture
            val viewport = size
            val edge = 24.dp.toPx()
            if (down.position.x < edge || down.position.x > viewport.width - edge) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val distance = maxOf(slop * 2f, minOf(72.dp.toPx(), viewport.width * .18f))
            // Consuming a drag may hide the toolbars before release. Use the
            // unobscured reading height from the start of this gesture.
            val step = measureStep()
            var direction = 0
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.singleOrNull() ?: break
                if (change.id != down.id || change.isConsumed || viewport != size) break
                val delta = change.position - down.position
                val dx = abs(delta.x)
                val dy = abs(delta.y)
                if (direction == 0) {
                    if (dy >= slop && dy * 1.5f >= dx) break
                    if (dx <= slop || dx <= dy * 1.5f) {
                        if (!change.pressed) break
                        continue
                    }
                    direction = if (delta.x < 0f) 1 else -1
                }
                change.consume()
                if (!change.pressed) {
                    if (change.previousPressed && -delta.x * direction >= distance && dx > dy * 1.5f)
                        turn(step * direction)
                    break
                }
            }
        }
    }
}

@Composable
internal fun novelPaperTurnAllowed(): Boolean {
    val access = LocalPlatformAccessibilityPreferences.current
    return LocalMotionEnabled.current && access.motionEnabled && !LocalTouchExplorationEnabled.current &&
        !access.touchExploration && !access.increaseContrast && !access.reduceTransparency
}

/** Roll a thin edge over the live page. The list owns all movement and is drawn only once. */
internal fun Modifier.novelPaperTurn(paper: Color, ink: Color, progress: FloatState): Modifier = drawWithCache {
    val w = size.width
    val h = minOf(54.dp.toPx(), size.height * .08f).coerceAtLeast(1f)
    // The corner lifts first. The opposite end stays close to the paper.
    fun Path.crease() {
        moveTo(0f, 0f)
        cubicTo(w * .44f, h * .08f, w * .85f, h * .12f, w, -h * .42f)
    }
    val edge = Path().apply { crease() }
    val underside = Path().apply {
        crease()
        lineTo(w, -h)
        cubicTo(w * .81f, -h * .28f, w * .54f, -h * .13f, 0f, -h * .1f)
        close()
    }
    val shadow = Path().apply {
        crease()
        lineTo(w, h * .68f)
        cubicTo(w * .78f, h * .74f, w * .29f, h * .39f, 0f, h * .21f)
        close()
    }
    val shade = Brush.verticalGradient(
        colors = listOf(Color.Black.copy(alpha = .25f), Color.Black.copy(alpha = .12f), Color.Transparent),
        startY = -h * .35f, endY = h * .65f
    )
    val sheet = Brush.linearGradient(
        colors = listOf(lerp(paper, ink, .16f), paper, lerp(paper, Color.White, .14f), lerp(paper, ink, .24f)),
        start = Offset(w, -h * .86f), end = Offset(w, h * .07f)
    )
    val seam = Stroke(width = .8.dp.toPx())
    onDrawWithContent {
        drawContent()
        val signed = progress.floatValue
        val p = abs(signed)
        if (p <= 0f || p >= 1f) return@onDrawWithContent
        val direction = if (signed > 0f) 1f else -1f
        val lift = 4f * p * (1f - p)
        val opacity = (lift * 1.7f).coerceAtMost(1f)
        clipRect {
            scale(direction, direction, pivot = center) {
                translate(top = size.height * (1f - p)) {
                    scale(1f, .28f + .72f * lift, pivot = Offset.Zero) {
                        drawPath(shadow, shade, alpha = opacity)
                        drawPath(underside, sheet, alpha = opacity)
                        drawPath(edge, ink, alpha = .26f * opacity, style = seam)
                    }
                }
            }
        }
    }
}
