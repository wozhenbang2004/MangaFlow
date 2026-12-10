package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.sync.LanReadingSyncController
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton

@Composable
internal fun LanReadingSyncSheet(controller: LanReadingSyncController, onDismiss: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    var showScope by remember { mutableStateOf(false) }
    var showConflicts by remember { mutableStateOf(false) }
    val pairing = state.pairing
    val reviewing = desktop && showConflicts && state.conflicts.isNotEmpty() && pairing == null
    val list = rememberLazyListState()
    LaunchedEffect(pairing?.session, state.conflicts.isEmpty()) {
        if (pairing != null || state.conflicts.isEmpty()) showConflicts = false
        if (desktop && pairing != null) list.scrollToItem(0)
    }
    var removing by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val paired = state.devices.filter { it.trusted }
    val nearby = state.devices.filter { !it.trusted && it.online }

    // Leaving the sheet closes first-contact admission, while established sync remains enabled.
    DisposableEffect(controller) { onDispose { controller.closePairing() } }
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 720.dp) { dismiss ->
        val height = LocalMangaWindow.current.height
        Column(Modifier.fillMaxWidth()
            .heightIn(max = if (desktop) height.coerceAtMost(720.dp) else (height - 64.dp).coerceAtLeast(200.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PreferenceHeading("局域网阅读同步", Modifier.weight(1f))
                MotionIconButton(onClick = dismiss, tooltip = "关闭", modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.Close, "关闭", Modifier.size(18.dp))
                }
            }
            AccountReviewList(Modifier.fillMaxWidth().weight(1f, fill = false), state = list,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val pairingCard: LazyListScope.() -> Unit = {
                    if (pairing != null) item(key = "pairing:${pairing.session}") {
                        Column(Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(16.dp))
                            .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("与 ${pairing.name} 配对", style = MaterialTheme.typography.titleMedium)
                            Text("请面对面核对两端校验码完全相同。双方确认后，才开始交换阅读数据。",
                                fontSize = 12.sp, color = colors.onSurfaceVariant)
                            Text(pairing.code.split(' ').chunked(4).joinToString("\n") { it.joinToString(" ") },
                                fontFamily = FontFamily.Monospace, fontSize = 18.sp, lineHeight = 28.sp,
                                modifier = Modifier.padding(vertical = 4.dp), color = colors.onSurface)
                            if (pairing.confirmedHere) Text("本机已确认，等待另一台设备确认。", fontSize = 12.sp,
                                color = colors.onSurfaceVariant)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically) {
                                MotionTextButton(onClick = { controller.rejectPairing(pairing.session) }) {
                                    Text("取消", fontSize = 12.sp)
                                }
                                MotionButton(onClick = { controller.confirmPairing(pairing.session) }, enabled = !pairing.confirmedHere) {
                                    Text("两端校验码相同", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
                val addDevices: LazyListScope.() -> Unit = {
                    if (state.active && pairing == null) item(key = "add") {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (state.pairingOpen) MotionTextButton(onClick = controller::closePairing) {
                                    Text("停止添加", fontSize = 12.sp)
                                } else MotionButton(onClick = controller::beginPairing) {
                                    Text("添加设备", fontSize = 12.sp)
                                }
                                if (paired.isNotEmpty()) MotionTextButton(onClick = controller::syncNow, enabled = !state.busy) {
                                    Text("立即同步", fontSize = 12.sp)
                                }
                            }
                            if (state.pairingOpen) Text("请在另一台设备也打开「添加设备」，然后任选一端发起配对。添加窗口 2 分钟后自动关闭。",
                                fontSize = 12.sp, color = colors.onSurfaceVariant)
                            if (state.pairingOpen && nearby.isEmpty()) Text("正在寻找附近运行 $APP_DISPLAY_NAME 的设备…", fontSize = 12.sp,
                                color = colors.onSurfaceVariant)
                        }
                    }
                    if (state.pairingOpen && pairing == null) items(nearby, key = { "nearby:${it.id}" }) { device ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(device.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MotionTextButton(onClick = { controller.pair(device.id) }, enabled = !state.busy) {
                                Text("配对", fontSize = 12.sp)
                            }
                        }
                    }
                }
                if (desktop) pairingCard()
                if (desktop && pairing == null && state.conflicts.isNotEmpty()) item(key = "device-tabs") {
                    DesktopSectionTabs(if (reviewing) 1 else 0,
                        listOf("设备", "待确认 ${state.conflicts.size}"), onSelect = {
                            showConflicts = it == 1
                        }, modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth())
                }
                if (!reviewing) item(key = "scope") {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        SettingsToggle("自动同步阅读数据", state.enabled, Icons.Outlined.Link,
                            enabled = state.supported, onCheckedChange = controller::setEnabled)
                        if (desktop && state.enabled) MotionTextButton(onClick = { showScope = !showScope },
                            modifier = Modifier.semantics { selected = showScope }) {
                            Text("同步范围", style = MaterialTheme.typography.labelMedium)
                            Icon(if (showScope) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                null, Modifier.size(16.dp))
                        }
                        if (!desktop || !state.enabled || showScope) {
                            Text("同步在线普通漫画的收藏、阅读位置、页码书签与图片收藏，以及支持轻小说的两端之间的书架、追更、段落位置和书签。两端需打开 $APP_DISPLAY_NAME 并连接同一局域网。",
                                fontSize = 12.sp, color = colors.onSurfaceVariant)
                            Text("本地导入和离线文件仍由各设备保存。阅读布局由每台设备单独设置。",
                                fontSize = 11.sp, color = colors.onSurfaceVariant)
                        }
                        Text(when {
                            !state.supported -> "当前支持 Android 与 Windows 之间同步。"
                            !state.enabled -> "开启后，配对设备在同一局域网中会自动重连。"
                            !state.active && state.error != null -> "局域网连接启动失败。"
                            !state.foreground -> "等待 $APP_DISPLAY_NAME 的窗口恢复。"
                            !state.active -> "正在启动局域网连接。"
                            state.conflicts.isNotEmpty() -> "已采用默认结果，${state.conflicts.size} 处差异仍待你确认。"
                            state.lastSyncAt > 0L -> "已完成同步，后续阅读变化会自动合并。"
                            paired.isEmpty() -> "先添加一台设备，在两端核对校验码。"
                            else -> "等待已配对设备连接。"
                        }, fontSize = 12.sp, color = colors.onSurfaceVariant)
                    }
                }
                if (state.busy) item(key = "busy") { QuietLoading("正在连接设备并合并阅读数据…") }
                state.error?.let { error -> item(key = "error") {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(error, fontSize = 12.sp, color = colors.error)
                        MotionTextButton(onClick = controller::retryConnection, enabled = state.enabled && state.supported && !state.busy,
                            modifier = Modifier.heightIn(min = 44.dp)) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (controller.canRetryPairing) "重试配对" else "重试", fontSize = 12.sp)
                        }
                    }
                } }
                if (!desktop) pairingCard()
                if (desktop && !reviewing) addDevices()
                if (!reviewing && paired.isNotEmpty()) item(key = "paired-title") {
                    Text("已配对设备", style = MaterialTheme.typography.titleMedium)
                }
                if (!reviewing) items(paired, key = { "paired:${it.id}" }) { device ->
                    Column(Modifier.fillMaxWidth().accountReviewRow(removing == device.id),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(device.name, style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (device.online) "已在局域网发现" else "等待设备上线", fontSize = 11.sp,
                                    color = colors.onSurfaceVariant)
                                if (device.online) Text(when (device.id) {
                                    in state.novelSyncedDevices -> "轻小说数据已同步"
                                    in state.novelCapableDevices -> "等待轻小说互认"
                                    else -> "轻小说能力待确认"
                                }, fontSize = 11.sp, color = colors.onSurfaceVariant)
                            }
                            MotionTextButton(onClick = { removing = if (removing == device.id) null else device.id }) {
                                Text("移除配对", fontSize = 12.sp)
                            }
                        }
                        if (removing == device.id) {
                            Text("移除后停止与此设备交换数据；已保存的阅读记录会保留。", fontSize = 11.sp,
                                color = colors.onSurfaceVariant)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                MotionTextButton(onClick = { removing = null }) { Text("取消", fontSize = 12.sp) }
                                MotionTextButton(onClick = { controller.forgetDevice(device.id); removing = null }) {
                                    Text("确认移除", fontSize = 12.sp, color = colors.error)
                                }
                            }
                        }
                    }
                }
                if (!desktop) addDevices()
                if ((!desktop || reviewing) && state.conflicts.isNotEmpty()) item(key = "conflicts-title") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${state.conflicts.size} 处差异待确认", style = MaterialTheme.typography.titleSmall)
                        Text("当前已采用默认结果。继续阅读会更新相应版本，其他候选仍保留；点选一个版本后，才确认这条记录的选择。",
                            fontSize = 12.sp, color = colors.onSurfaceVariant)
                        Text("不同设备的阅读位置默认按记录时间选择，删除优先；时间按本机时区显示。章节位置和继续阅读分别确认。",
                            fontSize = 12.sp, color = colors.onSurfaceVariant)
                    }
                }
                if (!desktop || reviewing) items(state.conflicts, key = { "conflict:${it.key}" }) { conflict ->
                    Column(Modifier.fillMaxWidth().accountReviewRow(expanded == conflict.key), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(conflict.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        MotionTextButton(onClick = { expanded = if (expanded == conflict.key) null else conflict.key },
                            modifier = Modifier.heightIn(min = 44.dp)) {
                            Text("${conflict.kind} · ${if (expanded == conflict.key) "收起候选" else "查看并确认版本"}", fontSize = 12.sp)
                        }
                        if (expanded == conflict.key) conflict.choices.forEach { choice ->
                            MotionTextButton(onClick = { controller.chooseConflict(conflict.key, choice.id) },
                                colors = if (desktop && choice.selected) ButtonDefaults.textButtonColors(
                                    containerColor = colors.surface, contentColor = colors.onSurface)
                                    else ButtonDefaults.textButtonColors(),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                                    .semantics { selected = choice.selected }) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(choice.device + if (choice.selected) " · 当前采用，待确认" else " · 确认此版本", fontSize = 12.sp)
                                    Text(choice.position, fontSize = 11.sp, color = colors.onSurfaceVariant)
                                    Text(choice.details, fontSize = 11.sp, color = colors.onSurfaceVariant)
                                }
                                if (choice.selected) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
