package dev.mangaflow.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Automatic previews must never change the work beneath a user's ordinary tap or long press.
 * Observe on the initial/final passes without consuming any child gesture. A completed short
 * contact also invalidates an already scheduled advance, even if state never recomposed while held. */
internal class CarouselPointerGuard {
    var pressed by mutableStateOf(false)
        private set
    var contact by mutableLongStateOf(0L)
        private set

    fun modifier(): Modifier = Modifier.pointerInput(this) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            pressed = true
            try {
                do { val event = awaitPointerEvent(PointerEventPass.Final) }
                while (event.changes.any { it.pressed })
            } finally {
                contact++
                pressed = false
            }
        }
    }
}
