package dev.mangaflow.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import dev.mangaflow.ui.motion.MotionIconButton

@Composable
fun WindowScope.DesktopGlassCaption(
    title: String,
    appIcon: Painter,
    maximized: Boolean,
    onMinimize: () -> Unit,
    onToggleMaximized: () -> Unit,
    onClose: () -> Unit,
) {
    val toggle = rememberUpdatedState(onToggleMaximized)
    Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        WindowDraggableArea(Modifier.weight(1f).height(38.dp)) {
            Row(Modifier.fillMaxWidth().height(38.dp)
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { toggle.value() }) }
                .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(appIcon, contentDescription = null, Modifier.size(15.dp))
                Spacer(Modifier.width(7.dp))
                Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.padding(end = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            MotionIconButton(onMinimize, modifier = Modifier.size(34.dp), tooltip = "最小化") {
                Icon(Icons.Outlined.Remove, "最小化", Modifier.size(17.dp))
            }
            val label = if (maximized) "还原窗口" else "最大化"
            MotionIconButton(onToggleMaximized, modifier = Modifier.size(34.dp), tooltip = label) {
                Icon(if (maximized) Icons.Outlined.FilterNone else Icons.Outlined.CropSquare, label, Modifier.size(16.dp))
            }
            MotionIconButton(onClose, modifier = Modifier.size(34.dp), tooltip = "关闭") {
                Icon(Icons.Outlined.Close, "关闭", Modifier.size(18.dp))
            }
        }
    }
}
