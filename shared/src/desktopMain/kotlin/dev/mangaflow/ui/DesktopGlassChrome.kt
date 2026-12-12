package dev.mangaflow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import dev.mangaflow.ui.motion.MotionIconButton
import java.awt.Frame
import java.awt.MouseInfo
import java.awt.Window
import kotlin.math.roundToInt

@Composable
fun WindowScope.DesktopGlassChrome(
    enabled: Boolean,
    maximized: Boolean,
    onMinimize: () -> Unit,
    onToggleMaximized: () -> Unit,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    val host = window
    val toggleMaximized = rememberUpdatedState(onToggleMaximized)
    val dragArea: (@Composable (Modifier, @Composable () -> Unit) -> Unit)? = if (enabled) {
        { modifier, body ->
            Box(modifier.pointerHoverIcon(PointerIcon.Hand).pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { toggleMaximized.value() })
            }) { body() }
        }
    } else null
    var revealed by remember { mutableStateOf(false) }
    val controlsVisibility = remember { MutableTransitionState(false) }
    controlsVisibility.targetState = enabled && revealed
    val controlsPresent = controlsVisibility.currentState || controlsVisibility.targetState || !controlsVisibility.isIdle
    val mouseReveal = if (!enabled) Modifier else Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Exit) {
                    revealed = false
                    continue
                }
                val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                if (mouse.pressed) continue
                val triggerHeight = if (revealed) 45.dp else 9.dp
                revealed = mouse.position.x >= size.width - 122.dp.toPx() &&
                    mouse.position.y in 0f..triggerHeight.toPx()
            }
        }
    }
    Box(Modifier.fillMaxSize().then(mouseReveal)
        .desktopWindowDragAnywhere(host, enabled, maximized, onRestore = { if (maximized) onToggleMaximized() })) {
        CompositionLocalProvider(
            LocalDesktopWindowDragArea provides dragArea,
            LocalDesktopWindowControlsPresent provides controlsPresent,
            content = content,
        )
        if (dragArea != null) {
            dragArea(Modifier.align(Alignment.TopCenter).fillMaxWidth(.56f).height(10.dp)) {
                Box(Modifier.fillMaxSize())
            }
        }
        AnimatedVisibility(
            visibleState = controlsVisibility,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 6.dp),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val color = MaterialTheme.colorScheme.onSurface
            Row(
                Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = .96f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                MotionIconButton(onMinimize, modifier = Modifier.size(34.dp), tooltip = "最小化") {
                    Icon(Icons.Outlined.Remove, "最小化", Modifier.size(17.dp), tint = color)
                }
                val label = if (maximized) "还原窗口" else "最大化"
                MotionIconButton(onToggleMaximized, modifier = Modifier.size(34.dp), tooltip = label) {
                    Icon(if (maximized) Icons.Outlined.FilterNone else Icons.Outlined.CropSquare, label,
                        Modifier.size(16.dp), tint = color)
                }
                MotionIconButton(onClose, modifier = Modifier.size(34.dp), tooltip = "关闭") {
                    Icon(Icons.Outlined.Close, "关闭", Modifier.size(18.dp), tint = color)
                }
            }
        }
    }
}


/**
 * Only take mouse motion the content has left unclaimed, after it has seen the same event.
 * A click may consume the down event, so ownership is decided by movement rather than down.
 */
@Composable
fun Modifier.desktopWindowDragAnywhere(
    owner: Window,
    enabled: Boolean,
    maximized: Boolean,
    onRestore: () -> Unit,
): Modifier {
    if (!enabled) return this
    val windowMaximized by rememberUpdatedState(maximized)
    val restore by rememberUpdatedState(onRestore)
    val frame = owner as? Frame
    return pointerInput(owner) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            if (down.type != PointerType.Mouse || !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture

            val screenDown = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
            val startingBounds = owner.bounds
            var grabX = screenDown.x - startingBounds.x
            var grabY = screenDown.y - startingBounds.y
            var draggingWindow = false
            var needsRestoredOffset = false

            while (true) {
                // Once captured, keep the release from being interpreted as a click by descendants.
                val event = awaitPointerEvent(if (draggingWindow) PointerEventPass.Initial else PointerEventPass.Final)
                val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                val held = pointer.pressed && event.buttons.isPrimaryPressed
                if (!draggingWindow) {
                    if (!held || pointer.isConsumed && pointer.position != pointer.previousPosition) break
                    if ((pointer.position - down.position).getDistance() <= viewConfiguration.touchSlop) continue

                    draggingWindow = true
                    needsRestoredOffset = windowMaximized ||
                        ((frame?.extendedState ?: Frame.NORMAL) and Frame.MAXIMIZED_BOTH) != 0
                    if (needsRestoredOffset) restore()
                }
                pointer.consume()

                if (needsRestoredOffset) {
                    // Compose updates placement first; wait until the restored AWT bounds are live.
                    val nativeMaximized = ((frame?.extendedState ?: Frame.NORMAL) and Frame.MAXIMIZED_BOTH) != 0
                    if (windowMaximized || nativeMaximized) {
                        if (!held) break
                        continue
                    }
                    // Keep the grab under the mouse even when dragging a maximized window from its body.
                    grabX = (owner.width * (grabX.toDouble() / startingBounds.width.coerceAtLeast(1)).coerceIn(0.0, 1.0)).roundToInt()
                    grabY = (owner.height * (grabY.toDouble() / startingBounds.height.coerceAtLeast(1)).coerceIn(0.0, 1.0)).roundToInt()
                    needsRestoredOffset = false
                }
                val screen = MouseInfo.getPointerInfo()?.location ?: break
                val x = screen.x - grabX
                val y = screen.y - grabY
                if (x != owner.x || y != owner.y) owner.setLocation(x, y)
                if (!held) break
            }
        }
    }
}
