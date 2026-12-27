package dev.mangaflow.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.sync.LanReadingSyncController
import dev.mangaflow.sync.LanReadingSyncState
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.delay

private val LanReadingSyncState.canExchange: Boolean
    get() = enabled && foreground && active && !busy && conflicts.isEmpty() && !pairingOpen &&
        pairing == null && invitation == null && inviteAttempt == null && resolvingKey == null &&
        devices.any { it.trusted && it.online }

@Composable
internal fun TodayRelay(controller: LanReadingSyncController, manage: (Boolean) -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    if (!state.supported) return
    val accepting = LocalMotionSheetAcceptsCallbacks.current
    val colors = MaterialTheme.colorScheme
    var requested by remember(controller) { mutableStateOf(false) }
    if (requested) LaunchedEffect(controller) {
        delay(1800)
        requested = false
    }
    val paired = state.devices.filter { it.trusted }
    val online = paired.count { it.online }
    val receipt = maxOf(state.lastSyncAt, state.lastPushAt)
    val issue = state.conflicts.isNotEmpty()
    val hint = when {
        issue -> remember(state.conflicts) {
            val count = state.conflicts.distinctBy { it.work }.size
            "$count 部作品 · ${state.conflicts.size} 条记录待核对"
        }
        !state.enabled -> "在同一局域网接续阅读进度"
        state.pairingOpen || state.pairing != null || state.inviteAttempt != null -> "查看设备配对"
        state.busy -> "正在与设备通信"
        state.error != null -> "接力遇到问题，点此查看详情"
        requested -> "已请求同步"
        paired.isEmpty() -> "配对另一台手机或电脑"
        online == 0 || !state.active -> "等待已配对的设备上线"
        receipt > 0 -> {
            val action = if (state.lastPushAt > state.lastSyncAt) "发送" else "同步"
            "$online 台在线 · 上次$action " + formatInstantMillis(receipt, "MM-dd HH:mm")
        }
        else -> "$online 台设备在线"
    }
    val action = if (issue) "核对进度" else if (paired.isEmpty() || !state.enabled) "设置" else "管理"
    val open = { manage(controller.state.value.conflicts.isNotEmpty()) }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClickLabel = action, role = Role.Button, onClick = open)
            .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Devices, null, Modifier.size(21.dp), tint = colors.primary)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("跨设备接力", style = MaterialTheme.typography.titleSmall)
                Text(hint, style = MaterialTheme.typography.bodySmall,
                    color = if (issue || state.error != null && state.enabled) colors.error else colors.onSurfaceVariant)
            }
        }
        if (state.canExchange) MotionTextButton(onClick = {
            if (!requested && accepting() && controller.state.value.canExchange) {
                requested = true
                controller.syncNow()
            }
        }, enabled = !requested, modifier = Modifier.heightIn(min = 48.dp)) { Text("立即同步") }
        else MotionTextButton(onClick = open, modifier = Modifier.heightIn(min = 48.dp)) { Text(action) }
    }
}
