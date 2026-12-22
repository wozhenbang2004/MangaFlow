package dev.mangaflow.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MotionIconButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

internal class DesktopResumeRotation(
    val selectedKey: () -> String?,
    val onSelect: (String) -> Unit,
    val paused: () -> Boolean,
    val onPaused: (Boolean) -> Unit,
    val viewportReady: () -> Boolean,
)

internal class DesktopResumeControls(
    val index: Int, val count: Int, val modifier: Modifier,
    val allowAuto: Boolean, val paused: Boolean, val next: () -> Unit,
    val togglePause: () -> Unit, val menuPresence: (Any, Boolean) -> Unit,
)

private data class DesktopResumeReceipt(val owner: String, val contact: Long)

@Composable
internal fun rememberDesktopResumeControls(
    rotation: DesktopResumeRotation, keys: List<String>, active: Boolean,
): DesktopResumeControls {
    val allowAuto = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
    val window = LocalWindowInfo.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateAsState()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val currentRotation by rememberUpdatedState(rotation)
    val currentKeys by rememberUpdatedState(keys)
    val latestActive by rememberUpdatedState(active)
    val eligible by rememberUpdatedState(allowAuto)
    var focused by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    var contact by remember { mutableLongStateOf(0L) }
    var menus by remember { mutableStateOf(emptySet<Any>()) }
    val selectedKey = rotation.selectedKey()
    val index = keys.indexOfFirst { it == selectedKey }.coerceAtLeast(0)
    val paused = rotation.paused()

    // Resolve the actual current work again after the delay, not a former position in the list.
    LaunchedEffect(keys, window, lifecycle) {
        fun receipt(): DesktopResumeReceipt? {
            if (currentKeys != keys || !latestActive || !eligible || currentRotation.paused() || hovered || focused || pressed ||
                menus.isNotEmpty() || !window.isWindowFocused || !lifecycleState.isAtLeast(Lifecycle.State.RESUMED) ||
                !currentRotation.viewportReady()) return null
            val owner = keys.firstOrNull { it == currentRotation.selectedKey() } ?: keys.first()
            return DesktopResumeReceipt(owner, contact)
        }
        snapshotFlow { receipt() }.collectLatest { ready ->
            if (ready == null) return@collectLatest
            delay(6_000L)
            if (receipt() == ready) currentRotation.onSelect(keys[(keys.indexOf(ready.owner) + 1) % keys.size])
        }
    }

    val modifier = Modifier
        .hoverable(interaction)
        .onFocusChanged {
            if (focused != it.hasFocus) {
                focused = it.hasFocus
                contact++
            }
        }
        .focusGroup()
        .pointerInput(Unit) {
            // Right/left clicks and touch keep their existing gesture owners.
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
    return DesktopResumeControls(index, keys.size, modifier, allowAuto, paused, next = {
        val latest = currentKeys
        val key = currentRotation.selectedKey()
        val selected = latest.indexOfFirst { it == key }.coerceAtLeast(0)
        if (latestActive && latest.size > 1) {
            contact++
            currentRotation.onSelect(latest[(selected + 1) % latest.size])
        }
    }, togglePause = {
        if (latestActive && eligible) {
            contact++
            currentRotation.onPaused(!currentRotation.paused())
        }
    }, menuPresence = { owner, shown ->
        if ((owner in menus) != shown) {
            menus = if (shown) menus + owner else menus - owner
            contact++
        }
    })
}

@Composable
internal fun DesktopResumeContext(
    actions: List<DesktopMenuAction>, controls: DesktopResumeControls?, content: @Composable () -> Unit,
) {
    val owner = remember { Any() }
    val report = controls?.menuPresence
    val latestReport by rememberUpdatedState(report)
    if (report != null && actions.isNotEmpty()) DisposableEffect(owner) {
        onDispose { latestReport?.invoke(owner, false) }
    }
    DesktopContextMenuArea(actions,
        onMenuOpened = report?.let { { it(owner, true) } },
        onMenuPresenceChange = report?.let { { shown -> it(owner, shown) } },
        content = content)
}

@Composable
internal fun DesktopResumeNavigation(controls: DesktopResumeControls, active: Boolean) {
    val label = "预览 ${controls.index + 1} / ${controls.count}"
    Row(Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(mangaNumberText("${controls.index + 1} / ${controls.count}"),
            Modifier.padding(horizontal = 4.dp).semantics { stateDescription = label },
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (controls.allowAuto) {
            val action = if (controls.paused) "开启继续阅读自动轮换" else "暂停继续阅读自动轮换"
            MotionIconButton(onClick = controls.togglePause, enabled = active, modifier = Modifier.size(44.dp),
                tooltip = action) {
                Icon(if (controls.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, action, Modifier.size(17.dp))
            }
        }
        MotionIconButton(onClick = controls.next, enabled = active, modifier = Modifier.size(44.dp), tooltip = "下一部最近阅读") {
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, "下一部最近阅读", Modifier.size(17.dp))
        }
    }
}
