package dev.mangaflow.enhancement

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/** A momentary reveal shared by every visible page. The accessible action is a toggle. */
@Composable
internal fun Modifier.readerHoldOriginal(peek: MutableState<Boolean>, enabled: Boolean = true): Modifier {
    val active = enabled && LocalWindowInfo.current.isWindowFocused
    DisposableEffect(peek, active) {
        onDispose { peek.value = false }
    }
    return semantics(mergeDescendants = true) {
        role = Role.Button
        if (!active) disabled()
        stateDescription = if (peek.value) "正在显示原图" else "按住看原图，松开恢复增强"
        onClick(label = if (peek.value) "恢复增强" else "查看原图") {
            if (active) peek.value = !peek.value
            active
        }
    }.onFocusChanged { if (!it.hasFocus) peek.value = false }
        .onPreviewKeyEvent { event ->
            if (!active) return@onPreviewKeyEvent false
            when (event.key) {
                Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter, Key.ButtonA -> {
                    peek.value = event.type == KeyEventType.KeyDown
                    true
                }
                else -> false
            }
        }.focusable(enabled = active)
        .pointerInput(peek, active) {
            if (!active) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                down.consume()
                peek.value = true
                try {
                    waitForUpOrCancellation()?.consume()
                } finally {
                    peek.value = false
                }
            }
        }
}
