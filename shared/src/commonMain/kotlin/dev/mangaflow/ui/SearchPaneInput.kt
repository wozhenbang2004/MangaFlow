package dev.mangaflow.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*

internal fun FocusRequester.tryAttachedFocus(): Boolean =
    try { requestFocus() } catch (_: IllegalStateException) { false }

/** Only a deliberately paired field and list participate in result keyboard navigation. */
@Composable
internal fun Modifier.searchPaneInput(
    pane: DesktopSearchFocus?, requester: FocusRequester, enabled: Boolean,
    shortcut: ((KeyEvent) -> Boolean)? = null, composing: () -> Boolean,
): Modifier {
    if (!enabled || pane == null && shortcut == null) return this
    val paired = remember(pane, requester) { mutableStateOf<(() -> Boolean)?>(null) }
    val editingKey = remember(pane, requester) { mutableStateOf<Key?>(null) }
    val keyboard = pane != null && searchKeyboardVisible()
    if (pane != null) DisposableEffect(pane, requester) {
        pane.field = requester
        onDispose {
            if (pane.field === requester) {
                pane.field = null
                pane.editing = false
            }
        }
    }
    return onFocusChanged { status ->
        if (pane != null && pane.field === requester) pane.editing = status.isFocused
        if (!status.isFocused) {
            paired.value = null
            editingKey.value = null
        }
    }.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) {
            editingKey.value = event.key.takeIf {
                composing() && (it == Key.Escape || it == Key.F6 || it == Key.DirectionDown ||
                    it == Key.Enter || it == Key.NumPadEnter)
            }
        }
        if (composing() || editingKey.value == event.key) {
            paired.value = null
            false
        } else if (shortcut?.invoke(event) == true) {
            paired.value = null
            true
        } else if (pane == null || keyboard || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) {
            paired.value = null
            false
        } else if (event.key == Key.F6) {
            if (event.type == KeyEventType.KeyDown) {
                paired.value = pane.results
                paired.value != null
            } else if (event.type == KeyEventType.KeyUp) {
                val original = paired.value
                paired.value = null
                if (original != null && original === pane.results) original() else false
            } else false
        } else event.key == Key.DirectionDown && event.type == KeyEventType.KeyDown &&
            !event.isShiftPressed && pane.results?.invoke() == true
    }.onKeyEvent { event ->
        // Let the input method and BasicTextField handle the event first. A matching key-up
        // can arrive after the candidate has already closed.
        val reserved = event.key == editingKey.value
        if (reserved && event.type == KeyEventType.KeyUp) editingKey.value = null
        reserved
    }
}
