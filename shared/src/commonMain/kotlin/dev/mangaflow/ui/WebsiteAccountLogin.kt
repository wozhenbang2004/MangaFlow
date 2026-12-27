package dev.mangaflow.ui

import dev.mangaflow.ui.platform.NativeWebsiteLogin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import dev.mangaflow.ui.motion.MotionTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.mangaflow.ui.motion.MotionBusyIndicator
import kotlinx.coroutines.delay

/** One account-password entry: the real official form, within the account page. */
@Composable
internal fun WebsiteAccountLogin(
    modifier: Modifier,
    onBegin: () -> Long,
    onCancel: (Long) -> Unit,
    onCredential: (Long, String) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var started by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var retry by remember(lifecycle) { mutableStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (event == Lifecycle.Event.ON_STOP) retry++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val begin by rememberUpdatedState(onBegin)
    val cancel by rememberUpdatedState(onCancel)
    val credential by rememberUpdatedState(onCredential)
    val ticket = retry
    Box(modifier) {
        if (started) key(ticket) {
            var loading by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf<String?>(null) }
            fun current() = started && retry == ticket && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

            // A desktop browser is a native control. Dispose it before rendering
            // recovery actions so it cannot cover the buttons or keep a stale receipt.
            val problem = error
            if (problem == null) {
                LaunchedEffect(loading) {
                    if (loading) {
                        delay(45_000L)
                        if (current() && loading && error == null)
                            error = "登录页连接超时，请检查系统网络后重试。"
                    }
                }
                NativeWebsiteLogin(begin, { id ->
                    cancel(id)
                    if (current() && error == null) error = "登录窗口已关闭，请重新打开登录。"
                }, { id, token ->
                    if (current() && error == null) credential(id, token) else cancel(id)
                }, { if (current()) loading = it }, { if (current()) error = it }, Modifier.fillMaxSize())
                if (loading) MotionBusyIndicator(Modifier.align(Alignment.TopCenter).padding(12.dp))
            } else {
                Column(Modifier.align(Alignment.Center).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("本次登录已结束", style = MaterialTheme.typography.titleMedium)
                    SelectionContainer {
                        Text(problem, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                    Text("也可以关闭此页，使用账号密码或已有凭据登录。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { if (current()) retry++ }) { Text("重新打开登录") }
                }
            }
        }
    }
}
