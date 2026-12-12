package dev.mangaflow.ui.glass

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.ui.motion.LocalMotionEnabled

/** Publish a shared SDK interaction from actual member bounds; never consume input. */
@Composable
internal fun Modifier.glassGroupPress(source: MutableInteractionSource): Modifier {
    val access = LocalGlassAccessibilitySettings.current
    if (!LocalMotionEnabled.current || LocalGlassFinish.current == GlassFinish.SOLID ||
        access.reduceTransparency || access.increaseContrast) return this
    return pointerInput(source) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            val press = PressInteraction.Press(down.position)
            var active = source.tryEmit(press)
            var released = false
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null) break
                    if (!change.pressed) { released = true; break }
                    val slop = viewConfiguration.touchSlop
                    if (active && ((change.isConsumed && change.position != change.previousPosition) ||
                            (change.position - down.position).getDistance() > slop ||
                            event.changes.count { it.pressed } > 1 ||
                            change.position.x < -slop || change.position.y < -slop ||
                            change.position.x > size.width + slop || change.position.y > size.height + slop)) {
                        source.tryEmit(PressInteraction.Cancel(press))
                        active = false
                    }
                } while (true)
            } finally {
                if (active) source.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
            }
        }
    }
}
