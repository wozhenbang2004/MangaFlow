package dev.mangaflow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.mangaflow.ui.motion.MotionTextButton
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.platform.LocalMangaContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Observe passive policy samples only. The optional foreground retry is armed
 * explicitly, for one request, and disappears with its error surface. */
@Composable
internal fun RecoveryHint(
    active: Boolean, modifier: Modifier = Modifier, request: Long? = null, onReconnect: ((Long) -> Unit)? = null,
    tint: Color? = null,
) {
    if (!active) return
    val context = LocalMangaContext.current
    val owner = LocalLifecycleOwner.current
    val store = remember(context) { ExperiencePolicyStore.get(context) }
    val samples = remember(store) {
        store.usage.map { it.resources.networkAvailable }.distinctUntilChanged()
    }
    val connected by samples.collectAsStateWithLifecycle(
        initialValue = store.usage.value.resources.networkAvailable, lifecycleOwner = owner,
        minActiveState = Lifecycle.State.STARTED,
    )
    val retry by rememberUpdatedState(onReconnect)
    var armed by remember(request, owner) { mutableStateOf(false) }
    if (request != null && onReconnect != null) DisposableEffect(owner, request) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) armed = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    var lost by remember(store, request) { mutableStateOf(false) }
    var restored by remember(store, request) { mutableStateOf(false) }
    LaunchedEffect(connected, request) {
        restored = false
        when (connected) {
            false -> lost = true
            true -> if (lost) {
                delay(600)
                lost = false
                if (armed && request != null && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    armed = false
                    retry?.invoke(request)
                }
                restored = true
                delay(30_000)
                restored = false
            }
            null -> armed = false
        }
    }
    val offline = connected == false
    if (!offline && !armed && (connected != true || !restored)) return
    val tone = tint ?: if (offline) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
    Row(modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
        .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(if (offline) Icons.Outlined.WifiOff else Icons.Outlined.NetworkCheck, null, Modifier.size(16.dp), tint = tone)
        if (request != null && onReconnect != null && (offline || armed)) {
            Text(if (armed) "等待网络恢复" else "设备当前离线", Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodySmall, color = tone)
            MotionTextButton(onClick = { armed = !armed }) { Text(if (armed) "取消等待" else "联网后重试一次") }
        } else Text(if (offline) "设备当前离线" else "网络连接已恢复，可以重试",
            style = MaterialTheme.typography.bodySmall, color = tone)
    }
}
