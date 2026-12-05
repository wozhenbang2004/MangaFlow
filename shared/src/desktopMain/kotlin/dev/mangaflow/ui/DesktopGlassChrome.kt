package dev.mangaflow.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.graphics.Color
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
import java.awt.MouseInfo
import kotlin.math.abs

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
    val restore = rememberUpdatedState(onToggleMaximized)
    val dragArea: (@Composable (Modifier, @Composable () -> Unit) -> Unit)? = if (enabled) {
        { modifier, body ->
            if (maximized) Box(modifier.pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { restore.value() })
            }) { body() }
            else Box(modifier.pointerHoverIcon(PointerIcon.Hand).pointerInput(host) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (down.type != PointerType.Mouse || !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                    val pointerStart = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
                    val windowStart = host.location
                    var moving = false
                    while (true) {
                        val pointer = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!pointer.pressed) break
                        val point = MouseInfo.getPointerInfo()?.location ?: break
                        val dx = point.x - pointerStart.x
                        val dy = point.y - pointerStart.y
                        moving = moving || abs(dx) + abs(dy) >= 4
                        if (moving) {
                            pointer.consume()
                            host.setLocation(windowStart.x + dx, windowStart.y + dy)
                        }
                    }
                }
            }) { body() }
        }
    } else null
    var revealed by remember { mutableStateOf(false) }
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
    Box(Modifier.fillMaxSize().then(mouseReveal)) {
        CompositionLocalProvider(LocalDesktopWindowDragArea provides dragArea, content = content)
        if (dragArea != null) {
            dragArea(Modifier.align(Alignment.TopCenter).fillMaxWidth(.56f).height(10.dp)) {
                Box(Modifier.fillMaxSize())
            }
        }
        AnimatedVisibility(enabled && revealed, Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 6.dp),
            enter = fadeIn(), exit = fadeOut()) {
            val color = MaterialTheme.colorScheme.onSurface
            Row(
                Modifier.background(Color(0xF0101115), RoundedCornerShape(10.dp)).padding(horizontal = 2.dp),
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
