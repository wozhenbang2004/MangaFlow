package dev.mangaflow.novel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.tryAttachedFocus

/** Return Escape to the same trigger only after the popup releases its window.
 * A selection can open a reader or another panel and owns its own focus. */
@Composable
internal fun NovelActionMenu(
    anchor: FocusRequester, visible: Boolean, enabled: Boolean, actions: List<ActionMenuEntry>,
    onDismiss: () -> Unit, backdrop: HazeState? = null, alignToStart: Boolean = false,
) {
    var mounted by remember { mutableStateOf(false) }
    var restore by remember(anchor, enabled) { mutableStateOf(false) }
    if (visible || mounted) AnchoredActionMenu(visible && enabled, actions, onDismiss,
        backdrop = backdrop, alignToStart = alignToStart, onPresenceChange = { mounted = it },
        onKeyboardDismiss = {
            if (enabled) restore = true
            onDismiss()
        })
    if (restore && enabled) {
        val focused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(visible, mounted, focused, anchor) {
            if (!focused || mounted || visible) return@LaunchedEffect
            withFrameNanos { }
            anchor.tryAttachedFocus()
            restore = false
        }
    }
}
