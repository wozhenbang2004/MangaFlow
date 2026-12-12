package dev.mangaflow.ui.motion

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import dev.mangaflow.ui.glass.LocalInterfaceGradient
import dev.mangaflow.ui.glass.LocalPersonaCue
import dev.mangaflow.ui.glass.rememberPersonaCue

/** Observe the down only. The existing click owner alone can play the commit,
 * so a cancelled drag, scroll, or lost focus cannot sound like navigation. */
@Composable
internal fun Modifier.personaContact(enabled: Boolean): Modifier {
    if (!enabled || LocalPersonaCue.current == null) return this
    val theme = LocalInterfaceGradient.current ?: return this
    if (!theme.persona.sound || theme.tone.illustration == null) return this
    val press = rememberPersonaCue(press = true)
    val held = remember { mutableSetOf<Key>() }
    return onFocusChanged { if (!it.hasFocus) held.clear() }
        .onPreviewKeyEvent { event ->
            if (event.key == Key.Enter || event.key == Key.Spacebar || event.key == Key.NumPadEnter) {
                if (event.type == KeyEventType.KeyDown && held.add(event.key)) press()
                if (event.type == KeyEventType.KeyUp) held.remove(event.key)
            }
            false
        }.pointerInput(press) {
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (first.type != PointerType.Mouse || currentEvent.buttons.isPrimaryPressed) press()
            }
        }
}
