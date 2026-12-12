package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import dev.mangaflow.sync.LanBackgroundReceiveSetting
import dev.mangaflow.sync.LanReadingDirection
import dev.mangaflow.sync.LanReadingInvitation
import dev.mangaflow.sync.LanReadingSyncController
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton

@Composable
internal fun LanReadingInvitationDialog(
    invitation: LanReadingInvitation?, answer: (String, LanReadingDirection?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val close = { invitation?.takeUnless { it.accepted }?.let { answer(it.session, null) }; Unit }
    MotionDialog(invitation != null, onDismissRequest = close, maximumWidth = 460.dp) {
        val request = invitation ?: return@MotionDialog
        var direction by remember(request.session) { mutableStateOf<LanReadingDirection?>(null) }
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.height * .8f)
            .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PreferenceHeading(if (request.incoming) "来自 ${request.deviceName} 的同步邀请" else "邀请 ${request.deviceName} 同步")
            Text(if (request.incoming) "请先核对两端校验码，再选择阅读数据的传输方向。"
                else "请在另一台设备核对校验码并选择方向。对方可以接收、发送到本机或双向合并。",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text(request.code.split(' ').chunked(4).joinToString("\n") { it.joinToString(" ") },
                fontFamily = FontFamily.Monospace, fontSize = 17.sp, lineHeight = 26.sp)
            if (request.incoming && !request.accepted) {
                val options = listOf(
                    LanReadingDirection.TO_RECEIVER to "${request.deviceName} → 本机",
                    LanReadingDirection.TO_INVITER to "本机 → ${request.deviceName}",
                    LanReadingDirection.MERGE to "双向合并并配对",
                )
                options.forEach { (choice, label) ->
                    MotionTextButton(onClick = { direction = choice },
                        modifier = Modifier.fillMaxWidth().semantics { selected = direction == choice }) {
                        Text(label, Modifier.weight(1f))
                        if (direction == choice) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                    }
                }
                Text(if (direction == LanReadingDirection.MERGE) "合并两端阅读数据，并允许以后自动同步。"
                    else "单向只传输一次，由接收端合并进自己的阅读记录。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (!request.incoming && request.direction != null && !request.accepted) {
                Text(when (request.direction) {
                    LanReadingDirection.TO_RECEIVER -> "本机 → ${request.deviceName}"
                    LanReadingDirection.TO_INVITER -> "${request.deviceName} → 本机"
                    LanReadingDirection.MERGE -> "双向合并并配对"
                }, style = MaterialTheme.typography.titleSmall)
            }
            if (request.accepted) {
                QuietLoading(if (request.incoming) "等待另一端确认并处理同步…" else "正在处理同步…")
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    MotionTextButton(onClick = close) {
                        Text(if (request.incoming) "拒绝" else "取消邀请")
                    }
                    if (request.incoming) MotionButton(
                        onClick = { direction?.let { answer(request.session, it) } },
                        enabled = direction != null,
                    ) { Text("接受邀请") }
                    else request.direction?.let { chosen ->
                        MotionButton(onClick = { answer(request.session, chosen) }) { Text("校验码一致，确认") }
                    }
                }
            }
        }
    }
}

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
        if (pairing != null) list.scrollToItem(0)
    }
    var removing by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val paired = state.devices.filter { it.trusted }
    val attempt = state.inviteAttempt
    val problem = if (attempt == null) state.error else attempt.message.takeIf { attempt.failed }
    val nearby = state.devices.filter {
        !it.trusted && it.online && it.id != attempt?.deviceId && (it.supportsInvitations || state.pairingOpen)
    }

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
                pairingCard()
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
                        if (problem == null && attempt == null && !state.busy && pairing == null &&
                            state.invitation == null && !state.pairingOpen) Text(when {
                            !state.supported -> "当前支持 Android 与 Windows 之间同步。"
                            !state.enabled -> "开启后可邀请同一局域网内的设备，配对后自动同步。"
                            !state.foreground && !state.backgroundReceiving -> "等待 $APP_DISPLAY_NAME 的窗口恢复。"
                            !state.active -> "正在启动局域网连接。"
                            state.conflicts.isNotEmpty() -> "已采用默认结果，${state.conflicts.size} 处差异仍待你确认。"
                            state.lastPushAt > state.lastSyncAt -> "上次单向推送已完成。"
                            nearby.isNotEmpty() -> "邀请后，由对方选择单向传输或双向合并。"
                            paired.isEmpty() -> "正在寻找附近的设备。请在对方设备打开 $APP_DISPLAY_NAME 并开启同步。"
                            paired.none { it.online } -> "等待已配对设备上线。"
                            state.lastSyncAt > 0L -> "上次同步已完成。"
                            else -> "已发现配对设备，等待同步。"
                        }, fontSize = 12.sp, color = colors.onSurfaceVariant)
                    }
                }
                if (problem != null) item(key = "error") {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(problem, fontSize = 12.sp, color = colors.error)
                        val retry = when {
                            attempt?.failed == true -> "重试邀请"
                            controller.canRetryPairing -> "重试配对"
                            !state.active -> "重新连接"
                            paired.any { it.online } -> "重新同步"
                            else -> null
                        }
                        if (retry != null && state.enabled && state.supported) MotionTextButton(
                            onClick = controller::retryConnection, enabled = !state.busy,
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(retry, fontSize = 12.sp)
                        }
                    }
                } else if (state.invitation == null && pairing == null && (state.busy || attempt != null)) {
                    item(key = "busy") { QuietLoading(attempt?.message ?: "正在连接设备…") }
                }
                if (!reviewing && pairing == null && state.active) items(nearby, key = { "nearby:${it.id}" }) { device ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(device.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        MotionButton(onClick = {
                            if (device.supportsInvitations) controller.invite(device.id) else controller.pair(device.id)
                        }, enabled = !state.busy && state.invitation == null) {
                            Text(if (device.supportsInvitations) "邀请同步" else "配对", fontSize = 12.sp)
                        }
                    }
                }
                if (!reviewing && paired.isNotEmpty()) item(key = "paired-title") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("已配对设备", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (state.active && paired.any { it.online }) MotionTextButton(
                            onClick = controller::syncNow, enabled = !state.busy,
                        ) { Text("立即同步", fontSize = 12.sp) }
                    }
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
                                if (device.online && state.animeEnabled) Text(when (device.id) {
                                    in state.animeSyncedDevices -> "番剧进度已同步"
                                    in state.animeCapableDevices -> "正在合并番剧记录"
                                    else -> "等待对端开启番剧同步"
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
                if (!reviewing) item(key = "options") {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        LanBackgroundReceiveSetting(controller, state)
                        if (state.enabled) {
                            SettingsToggle("同步番剧与网盘选片偏好", state.animeEnabled, Icons.Outlined.Link,
                                enabled = state.supported, onCheckedChange = controller::setAnimeEnabled)
                            if (state.animeEnabled) Text(
                                "两端都开启后，同步追番、已看、续播位置和已选文件标识。网盘需分别登录。",
                                fontSize = 11.sp, color = colors.onSurfaceVariant)
                            MotionTextButton(onClick = { showScope = !showScope },
                                modifier = Modifier.semantics { selected = showScope }) {
                                Text("同步范围", style = MaterialTheme.typography.labelMedium)
                                Icon(if (showScope) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    null, Modifier.size(16.dp))
                            }
                        }
                        if (!state.enabled || showScope) {
                            Text("同步在线漫画收藏、阅读位置、页码书签、图片收藏，以及支持的轻小说书架和进度。",
                                fontSize = 12.sp, color = colors.onSurfaceVariant)
                            Text("单向推送不含番剧。账号、播放地址、缓存、离线文件与画质设置只在本机保留。",
                                fontSize = 11.sp, color = colors.onSurfaceVariant)
                        }
                        if (state.active && pairing == null) {
                            if (state.pairingOpen) {
                                Text("请在旧版设备上打开「添加设备」，任选一端发起配对。此入口将在 2 分钟后关闭。",
                                    fontSize = 12.sp, color = colors.onSurfaceVariant)
                                MotionTextButton(onClick = controller::closePairing) { Text("停止旧版配对", fontSize = 12.sp) }
                            } else MotionTextButton(onClick = controller::beginPairing, enabled = !state.busy) {
                                Text("与旧版设备配对", fontSize = 12.sp, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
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
