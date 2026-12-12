package dev.mangaflow.ui.motion

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/** A horizontal scrub previews logical slot coordinates and releases in slots per second. */
@Composable
internal fun Modifier.glassTabScrub(
    labels: List<String>,
    selected: Int,
    currentPosition: () -> Float,
    onPreview: (position: Float, velocity: Float) -> Unit,
    onFinish: (position: Float, target: Int?, velocity: Float) -> Unit,
): Modifier {
    if (labels.size < 2 || LocalTouchExplorationEnabled.current) return this
    val direction = LocalLayoutDirection.current
    val positionNow by rememberUpdatedState(currentPosition)
    val preview by rememberUpdatedState(onPreview)
    val finish by rememberUpdatedState(onFinish)
    return pointerInput(labels, selected, direction) {
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            val bounds = size
            if (bounds.width <= 0 || bounds.height <= 0) return@awaitEachGesture
            val slot = bounds.width.toFloat() / labels.size
            val sign = if (direction == LayoutDirection.Rtl) -1f else 1f
            val logicalX = if (direction == LayoutDirection.Rtl) bounds.width - down.position.x else down.position.x
            val downPosition = logicalX / slot - .5f
            val grabbedThumb = abs(downPosition - positionNow()) <= .5f
            val slop = if (down.type == PointerType.Mouse) (viewConfiguration.touchSlop * .28f).coerceAtLeast(1f)
                else viewConfiguration.touchSlop
            val velocity = VelocityTracker()
            velocity.addPosition(down.uptimeMillis, down.position)
            val cancelAtDown = finish
            var anchor = downPosition
            var position = downPosition
            var previousTime = down.uptimeMillis
            var rate = 0f
            var dragging = false
            var target: Int? = null
            var abandoned: PointerEvent? = null
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    val delta = change.position - down.position
                    val vertical = !dragging && abs(delta.y) > slop && abs(delta.y) >= abs(delta.x)
                    if (size != bounds || vertical || change.position.y !in -slop..(bounds.height + slop) ||
                        event.changes.any { it.id != down.id && (it.pressed || it.previousPressed) }) {
                        abandoned = event
                        break
                    }
                    if (change.isConsumed) break
                    if (change.position != change.previousPosition || change.changedToUp()) {
                        velocity.addPosition(change.uptimeMillis, change.position)
                    }
                    if (!change.pressed) {
                        if (dragging && change.changedToUp()) {
                            position = (anchor + sign * delta.x / slot).coerceIn(0f, labels.lastIndex.toFloat())
                            target = position.roundToInt()
                            change.consume()
                        }
                        break
                    }
                    if (!dragging && abs(delta.x) > slop && abs(delta.x) > abs(delta.y)) {
                        // Keep the grab offset if the thumb was moving. Starting on another item
                        // instead tracks the point under the finger, including either end slot.
                        // Claim only the horizontal distance beyond touch slop. Re-catching a
                        // travelling lens otherwise adds an entire slop-length to its position.
                        if (grabbedThumb) {
                            position = positionNow()
                            anchor = position - sign * delta.x.sign * slop / slot
                        }
                        dragging = true
                    }
                    if (dragging) {
                        change.consume()
                        val next = (anchor + sign * delta.x / slot).coerceIn(0f, labels.lastIndex.toFloat())
                        // A short, signed sample catches reversals earlier than the release tracker.
                        // Ignore time spent resting at either end and discard the previous direction.
                        val elapsed = (change.uptimeMillis - previousTime).coerceAtLeast(1L)
                        val speed = ((next - position) * 1_000f / elapsed).coerceIn(-12f, 12f)
                        rate = when {
                            speed == 0f -> 0f
                            elapsed > 72L || speed * rate < 0f -> speed
                            else -> .58f * speed + .42f * rate
                        }
                        previousTime = change.uptimeMillis
                        position = next
                        preview(position, rate)
                    } else {
                        val final = awaitPointerEvent(PointerEventPass.Final)
                        if (final.changes.any { it.isConsumed && it.position != it.previousPosition }) break
                    }
                }
            } finally {
                if (dragging) {
                    if (target == null) {
                        cancelAtDown(position, null, 0f)
                    } else {
                        val slotsPerSecond = sign * velocity.calculateVelocity().x / slot
                        val speed = when {
                            !slotsPerSecond.isFinite() -> 0f
                            slotsPerSecond * rate < 0f -> 0f
                            else -> slotsPerSecond.coerceIn(-8f, 8f)
                        }
                        finish(position, target, speed)
                    }
                }
            }
            abandoned?.let { suppressAbandonedTabTap(it) }
        }
    }
}

/** A short vertical cancellation inside a tab must not subsequently click that tab on UP. */
private suspend fun AwaitPointerEventScope.suppressAbandonedTabTap(first: PointerEvent) {
    var event = first
    while (true) {
        event.changes.forEach { if (it.changedToUp()) it.consume() }
        if (event.changes.none { it.pressed }) return
        // A parent that takes the movement already cancels the selectable and owns the release.
        val final = awaitPointerEvent(PointerEventPass.Final)
        if (final.changes.any { it.isConsumed && it.position != it.previousPosition }) return
        event = awaitPointerEvent(PointerEventPass.Initial)
    }
}
