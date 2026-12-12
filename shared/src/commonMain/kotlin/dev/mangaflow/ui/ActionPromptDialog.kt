package dev.mangaflow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionTextButton

internal data class ActionPrompt(
    val title: String,
    val message: String,
    val subject: String? = null,
    val removeLabel: String = "删除",
)

/** Only the outgoing text and button layout survive dismissal. The caller owns the current target. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActionPromptDialog(
    prompt: ActionPrompt?,
    onDismiss: () -> Unit,
    backdrop: HazeState? = null,
    onRemove: (() -> Unit)? = null,
) {
    val current = prompt?.let { it to (onRemove != null) }
    var retained by remember { mutableStateOf(current) }
    if (current != null) SideEffect { retained = current }
    val (shown, deleting) = current ?: retained ?: return
    var answered by remember(current) { mutableStateOf(false) }
    fun answer(action: () -> Unit) {
        if (current == null || answered) return
        answered = true
        action()
    }

    MotionDialog(visible = current != null, onDismissRequest = { answer(onDismiss) },
        maximumWidth = 440.dp, properties = DialogProperties(usePlatformDefaultWidth = false),
        onClosed = { retained = null }) {
        val desktop = platformKind == PlatformKind.DESKTOP
        val colors = MaterialTheme.colorScheme
        val safeAction = remember { FocusRequester() }
        val explore = LocalPlatformAccessibilityPreferences.current.touchExploration
        LaunchedEffect(current, explore) {
            if (desktop && current != null && !explore) {
                withFrameNanos { }
                safeAction.requestFocus()
            }
        }
        FloatingPanel(Modifier.padding(horizontal = 12.dp).fillMaxWidth(), backdrop) {
            Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
                .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                key(shown) {
                    val scroll = rememberScrollState()
                    Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        Column(Modifier.fillMaxWidth().verticalScroll(scroll)
                            .padding(end = if (desktop) 10.dp else 0.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(if (deleting) Icons.Outlined.DeleteOutline else Icons.Outlined.Info,
                                    null, Modifier.size(19.dp), tint = if (deleting) colors.error else colors.primary)
                                Text(shown.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                            }
                            shown.subject?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                            }
                            Text(shown.message, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                        if (desktop) Box(Modifier.matchParentSize()) {
                            DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    MotionTextButton(onClick = { answer(onDismiss) }, modifier = Modifier.focusRequester(safeAction)) {
                        Text(if (deleting) "取消" else "知道了")
                    }
                    if (deleting) MotionButton(onClick = { onRemove?.let { answer(it) } },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.errorContainer,
                            contentColor = colors.onErrorContainer)) { Text(shown.removeLabel) }
                }
            }
        }
    }
}
