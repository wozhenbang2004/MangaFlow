package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.sync.LanBackgroundReceiveSetting
import dev.mangaflow.sync.GitHubReadingSyncFailure
import dev.mangaflow.sync.GitHubReadingAttemptStatus
import dev.mangaflow.sync.githubReadingSyncAvailable
import dev.mangaflow.sync.newGitHubReadingKey
import dev.mangaflow.sync.LanReadingConflict
import dev.mangaflow.sync.LanReadingChoice
import dev.mangaflow.sync.LanReadingRecord
import dev.mangaflow.sync.LanReviewArea
import dev.mangaflow.sync.LanReadingDirection
import dev.mangaflow.sync.LanReadingInvitation
import dev.mangaflow.sync.LanReadingSyncController
import dev.mangaflow.sync.LanReadingSyncState
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LanReadingInvitationDialog(
    invitation: LanReadingInvitation?, answer: (String, LanReadingDirection?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val close = { invitation?.takeUnless { it.accepted }?.let { answer(it.session, null) }; Unit }
    MotionDialog(invitation != null, onDismissRequest = close, maximumWidth = 460.dp) {
        val request = invitation ?: return@MotionDialog
        var direction by remember(request.session) { mutableStateOf<LanReadingDirection?>(null) }
        FloatingPanel(Modifier.fillMaxWidth()) {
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
                    Text(when (direction) {
                        LanReadingDirection.MERGE -> "合并两端阅读数据，并允许以后自动同步。"
                        null -> "选择传输方向后再接受邀请。账号与离线文件留在本机。"
                        else -> "只传输一次阅读记录，由接收端合并。单向传输不含番剧。"
                    },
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
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LanReadingSyncSheet(controller: LanReadingSyncController, reviewFirst: Boolean = false, onDismiss: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    var showScope by remember { mutableStateOf(false) }
    val github = remember { GitHubReadingEditor() }
    val githubScope = rememberCoroutineScope()
    var showConflicts by remember { mutableStateOf(reviewFirst) }
    val pairing = state.pairing
    val hasReview = state.conflicts.isNotEmpty() && pairing == null
    val reviewing = showConflicts && hasReview
    val list = rememberLazyListState()
    val conflictsList = key(hasReview) { rememberLazyListState() }
    var area by remember(hasReview) { mutableStateOf<LanReviewArea?>(null) }
    var query by remember(hasReview) { mutableStateOf("") }
    var deletionsOnly by remember(hasReview) { mutableStateOf(false) }
    val visibleConflicts = remember(state.conflicts, reviewing, area, query, deletionsOnly) {
        if (!reviewing) emptyList() else {
            val words = query.trim().split(' ', '　', '\t').filter { it.isNotBlank() }.distinct()
            if (area == null && !deletionsOnly && words.isEmpty()) state.conflicts
            else state.conflicts.filter { conflict ->
                (area == null || area == conflict.area) && (!deletionsOnly || conflict.hasDeletion) &&
                    words.all { word ->
                        conflict.title.contains(word, true) || conflict.kind.contains(word, true) ||
                            conflict.area.label.contains(word, true) || conflict.choices.any {
                                it.device.contains(word, true) || it.position.contains(word, true) || it.details.contains(word, true)
                            }
                    }
            }
        }
    }
    LaunchedEffect(pairing?.session, state.conflicts.isEmpty()) {
        if (pairing != null || state.conflicts.isEmpty()) showConflicts = false
        if (pairing != null) list.scrollToItem(0)
    }
    var inspecting by remember { mutableStateOf<String?>(null) }
    var removing by remember(inspecting) { mutableStateOf(false) }
    // Returning from the device tab restores the comparison and filters, never a pending decision.
    var expanded by remember(hasReview, area, query, deletionsOnly) { mutableStateOf<String?>(null) }
    var draft by remember(reviewing, expanded) { mutableStateOf<LanReviewDraft?>(null) }
    LaunchedEffect(state.conflicts, expanded) {
        if (expanded != null && state.conflicts.none { it.key == expanded }) expanded = null
    }
    val paired = state.devices.filter { it.trusted }
    val attempt = state.inviteAttempt
    val canInvite = state.enabled && state.active && state.foreground && !state.busy &&
        state.invitation == null && attempt?.failed != false
    val nearby = state.devices.filter {
        !it.trusted && it.online && it.id != attempt?.deviceId && (it.supportsInvitations || state.pairingOpen)
    }

    // Leaving the sheet closes first-contact admission, while established sync remains enabled.
    DisposableEffect(controller) { onDispose { controller.closePairing() } }
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 720.dp) { dismiss ->
        val height = LocalMangaWindow.current.height
        val accepting = LocalMotionSheetAcceptsCallbacks.current
        Column(Modifier.fillMaxWidth()
            .heightIn(max = if (desktop) height.coerceAtMost(720.dp) else (height - 64.dp).coerceAtLeast(200.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (desktop) {
                    Icon(Icons.Outlined.Devices, null, Modifier.size(18.dp), tint = colors.primary)
                    Spacer(Modifier.width(8.dp))
                }
                PreferenceHeading("局域网阅读同步", Modifier.weight(1f))
                MotionIconButton(onClick = dismiss, tooltip = "关闭", modifier = if (desktop) Modifier else Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.Close, "关闭", Modifier.size(18.dp))
                }
            }
            if (hasReview) {
                CollectionTabs(listOf("设备", "待确认"), if (reviewing) 1 else 0,
                    onSelect = { if (accepting()) showConflicts = it == 1 },
                    counts = listOf(paired.size, state.conflicts.size),
                    descriptions = listOf("已配对设备", "待确认记录"), unit = "",
                    modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth())
            }
            // Also reachable after a peer has resolved the last remaining conflict.
            state.conflictNotice?.let { notice ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(notice, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurface,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    MotionIconButton(onClick = { controller.dismissConflictNotice(notice) },
                        tooltip = "关闭提示", modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Outlined.Close, "关闭提示", Modifier.size(16.dp))
                    }
                }
            }
            AccountReviewList(Modifier.fillMaxWidth().weight(1f, fill = hasReview),
                state = if (reviewing) conflictsList else list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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
                if (!reviewing && pairing == null) item(key = "connection") {
                    Column(Modifier.fillMaxWidth()) {
                        SettingsToggle("自动同步阅读数据", state.enabled, Icons.Outlined.Link,
                            enabled = state.supported, onCheckedChange = controller::setEnabled)
                        LanConnectionStatus(controller, state, nearby.size)
                    }
                }
                if (!reviewing && pairing == null && state.active && nearby.isNotEmpty()) item(key = "nearby") {
                    PreferenceSectionLabel("附近设备")
                }
                if (!reviewing && pairing == null && state.active) items(nearby, key = { "nearby:${it.id}" }) { device ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(device.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        MotionButton(onClick = {
                            if (device.supportsInvitations) controller.invite(device.id) else controller.pair(device.id)
                        }, enabled = canInvite) {
                            Text(if (device.supportsInvitations) "邀请同步" else "配对", fontSize = 12.sp)
                        }
                    }
                }
                if (!reviewing && pairing == null && paired.isNotEmpty()) item(key = "paired-title") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        PreferenceSectionLabel("已配对设备", Modifier.weight(1f))
                        if (state.active && state.enabled && paired.any { it.online }) MotionTextButton(
                            onClick = controller::syncNow,
                            enabled = !state.busy && attempt?.failed != false && state.invitation == null,
                        ) { Text("立即同步") }
                    }
                }
                if (!reviewing && pairing == null) items(paired, key = { "paired:${it.id}" }) { device ->
                    val online = state.active && state.enabled && device.online
                    val summary = when {
                        !state.enabled -> "同步已关闭"
                        !online -> "等待上线"
                        device.id in state.animeSyncedDevices && state.animeEnabled &&
                            device.id in state.novelSyncedDevices -> "已发现 · 小说和番剧已同步"
                        else -> "已发现"
                    }
                    SettingsDisclosure(device.name, summary, Icons.Outlined.Devices, inspecting == device.id,
                        onToggle = { inspecting = device.id.takeUnless { inspecting == it } }) {
                        if (online) {
                            Text(when (device.id) {
                                in state.novelSyncedDevices -> "轻小说已同步"
                                in state.novelCapableDevices -> "轻小说等待双方确认"
                                else -> "轻小说能力待确认"
                            }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            if (state.animeEnabled) Text(when (device.id) {
                                in state.animeSyncedDevices -> "番剧进度已同步"
                                in state.animeCapableDevices -> "正在合并番剧记录"
                                else -> "等待对端开启番剧同步"
                            }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        if (removing && inspecting == device.id) {
                            Text("移除后停止与此设备交换数据，已保存的阅读记录会保留。",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                MotionTextButton(onClick = { removing = false }) { Text("取消") }
                                MotionTextButton(onClick = {
                                    controller.forgetDevice(device.id)
                                    inspecting = null
                                }) { Text("确认移除", color = colors.error) }
                            }
                        } else MotionTextButton(onClick = { removing = true }) { Text("移除配对") }
                    }
                }
                if (!reviewing && pairing == null && githubReadingSyncAvailable) item(key = "github-private") {
                    GitHubReadingPanel(controller, state, github, githubScope, accepting)
                }
                if (!reviewing && pairing == null) item(key = "options") {
                    val scope = if (state.animeEnabled) "漫画、小说与番剧" else "漫画与小说"
                    SettingsDisclosure(if (desktop) "同步范围与配对" else "同步范围与接收",
                        if (state.backgroundReceiving) "$scope · 后台接收" else scope,
                        Icons.Outlined.Tune, showScope, { showScope = !showScope }) {
                        Text("同步在线漫画收藏、阅读位置、页码书签、图片收藏，以及支持的轻小说书架和进度。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        LanBackgroundReceiveSetting(controller, state)
                        if (state.enabled) SettingsToggle("同步番剧与网盘选片偏好", state.animeEnabled,
                            Icons.Outlined.Link, enabled = state.supported, onCheckedChange = controller::setAnimeEnabled)
                        if (state.animeEnabled) Text(
                            "两端都开启后，同步追番、已看、续播位置和已选文件标识。网盘需分别登录。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text("单向传输不含番剧。账号、播放地址、缓存、离线文件与画质设置只在本机保留。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Text("游戏存档在游戏库的存档管理中单独备份和恢复。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        if (state.active && !state.pairingOpen) MotionTextButton(onClick = controller::beginPairing,
                            enabled = canInvite) { Text("与旧版设备配对") }
                    }
                    if (state.pairingOpen) {
                        Text("请在旧版设备上打开「添加设备」，任选一端发起配对。此入口将在 2 分钟后关闭。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        MotionTextButton(onClick = controller::closePairing) { Text("停止旧版配对") }
                    }
                }
                if (reviewing) item(key = "conflicts-title") {
                    LanReviewTools(state.conflicts, visibleConflicts, area, query, deletionsOnly,
                        enabled = state.resolvingKey == null,
                        changeArea = { next ->
                            if (next != area && accepting()) {
                                area = next
                                conflictsList.requestScrollToItem(0)
                            }
                        },
                        changeQuery = { if (accepting()) query = it },
                        toggleDeletions = {
                            if (accepting()) {
                                deletionsOnly = !deletionsOnly
                                conflictsList.requestScrollToItem(0)
                            }
                        })
                }
                if (reviewing && visibleConflicts.isEmpty()) item(key = "no-conflicts-matched") {
                    EmptyMessage("没有符合筛选条件的记录", "可以查看其他专区，或清除当前条件。",
                        "查看全部") {
                        if (accepting()) {
                            area = null
                            query = ""
                            deletionsOnly = false
                            conflictsList.requestScrollToItem(0)
                        }
                    }
                }
                if (reviewing) items(visibleConflicts, key = { "conflict:${it.key}" }) { conflict ->
                    val open = expanded == conflict.key
                    val saving = state.resolvingKey == conflict.key
                    Column(Modifier.fillMaxWidth().accountReviewRow(open), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MotionTextButton(onClick = { expanded = if (open) null else conflict.key },
                            enabled = state.resolvingKey == null, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(8.dp)) {
                            val action = when {
                                saving -> "正在确认…"
                                open -> "收起"
                                else -> "比较 ${conflict.choices.size} 项"
                            }
                            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(conflict.title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface,
                                    maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                                Text("${conflict.area.label} · ${conflict.kind}" +
                                    if (conflict.hasDeletion) " · 含删除" else "",
                                    color = if (conflict.hasDeletion) colors.error else colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Text(action, style = MaterialTheme.typography.labelLarge)
                        }
                        if (open) LanConflictReview(conflict, draft, saving, state.conflictNotice == null,
                            onSelect = { selection ->
                                state.conflictNotice?.let(controller::dismissConflictNotice)
                                draft = selection
                            },
                            onConfirm = { selection ->
                                if (accepting() && expanded == conflict.key && draft == selection &&
                                    conflict.record == selection.reviewed) controller.chooseConflict(conflict, selection.id)
                            }
                        )
                    }
                }
            }
        }
    }
}

private data class LanReviewDraft(val id: String, val reviewed: LanReadingRecord)

@Composable
private fun LanReviewTools(
    all: List<LanReadingConflict>, shown: List<LanReadingConflict>, area: LanReviewArea?,
    query: String, deletionsOnly: Boolean, enabled: Boolean,
    changeArea: (LanReviewArea?) -> Unit, changeQuery: (String) -> Unit, toggleDeletions: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val counts = remember(all) { all.groupingBy { it.area }.eachCount() }
    val scopes = remember(counts, area) { listOf(null) + LanReviewArea.entries.filter { it in counts || it == area } }
    val workCount = remember(shown) { shown.distinctBy { it.work }.size }
    val deletions = remember(all) { all.count { it.hasDeletion } }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (scopes.size > 2 || area != null) CollectionTabs(scopes.map { it?.label ?: "全部" },
            scopes.indexOf(area), { changeArea(scopes[it]) }, enabled = enabled,
            counts = scopes.map { if (it == null) all.size else counts[it] ?: 0 }, unit = "条")
        if (all.size > 4 || query.isNotEmpty()) CatalogueKeywordField(query,
            { changeQuery(it.take(96).trimEnd { c -> c.isHighSurrogate() }) },
            "作品、设备或进度，可用空格组合", enabled)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("$workCount 部作品  ·  ${shown.size} 条记录", Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall)
            if (deletions > 0 || deletionsOnly) MotionTextButton(toggleDeletions, enabled = enabled,
                modifier = Modifier.heightIn(min = 44.dp).semantics { selected = deletionsOnly }) {
                Text(if (deletionsOnly) "取消删除筛选" else "含删除 · $deletions", color = colors.error)
            }
        }
        Text("暂用最新记录，有删除时优先暂用删除。选择并确认后只处理这一条，其他位置需分别核对。",
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanConflictReview(
    conflict: LanReadingConflict, draft: LanReviewDraft?, saving: Boolean, showRefreshHint: Boolean,
    onSelect: (LanReviewDraft?) -> Unit, onConfirm: (LanReviewDraft) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val reviewed = draft?.takeIf { it.reviewed == conflict.record }
    if (draft != null && reviewed == null && showRefreshHint) {
        Text("候选已更新，请重新选择。", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall, color = colors.primary)
    }
    val candidate: @Composable (LanReadingChoice) -> Unit = { choice ->
        key(choice.id, conflict.record) {
            val picked = reviewed?.id == choice.id
            MotionTextButton(
                onClick = { onSelect(if (picked) null else LanReviewDraft(choice.id, conflict.record)) },
                enabled = !saving,
                colors = if (picked) ButtonDefaults.textButtonColors(
                    containerColor = colors.secondaryContainer, contentColor = colors.onSecondaryContainer)
                    else ButtonDefaults.textButtonColors(containerColor = colors.surfaceContainer,
                        contentColor = colors.onSurface),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics { selected = picked },
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(choice.device + if (choice.temporary) " · 当前暂用" else "",
                        style = MaterialTheme.typography.labelMedium)
                    Text(choice.position, style = MaterialTheme.typography.bodyMedium,
                        color = if (choice.deleted) colors.error else if (picked) colors.onSecondaryContainer else colors.onSurface)
                    Text(choice.details, style = MaterialTheme.typography.bodySmall,
                        color = if (picked) colors.onSecondaryContainer else colors.onSurfaceVariant)
                }
                if (picked) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
            }
        }
    }
    val choices = conflict.choices
    if (choices.size == 2) ReviewComparison({ candidate(choices[0]) }, { candidate(choices[1]) })
    else for (choice in choices) candidate(choice)
    if (reviewed == null) return
    val chosen = conflict.choices.firstOrNull { it.id == reviewed.id } ?: return
    val summary = if (chosen.deleted) "将沿用「${chosen.device}」的删除操作，清除这条${conflict.kind}记录。"
        else "将采用「${chosen.device}」的${conflict.kind} · ${chosen.position}"
    Text(summary, Modifier.fillMaxWidth().padding(horizontal = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall, color = if (chosen.deleted) colors.error else colors.onSurfaceVariant)
    // A pointer/key press started on the previous choice must never confirm its replacement.
    key(reviewed) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            MotionTextButton(onClick = { onSelect(null) }, enabled = !saving, modifier = Modifier.heightIn(min = 44.dp)) {
                Text("取消选择")
            }
            MotionButton(onClick = { onConfirm(reviewed) }, enabled = !saving, modifier = Modifier.heightIn(min = 44.dp),
                colors = if (chosen.deleted) ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                    else ButtonDefaults.buttonColors()) {
                Text(when {
                    saving -> "正在确认…"
                    chosen.deleted -> "确认删除记录"
                    else -> "确认采用"
                })
            }
        }
    }
}

private class GitHubReadingEditor {
    var expanded by mutableStateOf(false)
    var repository by mutableStateOf("")
    var token by mutableStateOf("")
    var key by mutableStateOf("")
    var revealKey by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var failed by mutableStateOf(false)
    var cancelling by mutableStateOf(false)
    var running: Job? = null
}

private fun GitHubReadingAttemptStatus.label(): String = when (this) {
    GitHubReadingAttemptStatus.RUNNING -> "正在同步"
    GitHubReadingAttemptStatus.ALIGNED -> "已对齐"
    GitHubReadingAttemptStatus.COMMITTED -> "提交已确认"
    GitHubReadingAttemptStatus.PREVIOUS_SCOPE -> "先前范围已确认"
    GitHubReadingAttemptStatus.UNCONFIRMED -> "结果未确认"
}

@Composable
private fun GitHubReadingPanel(controller: LanReadingSyncController, state: LanReadingSyncState,
    editor: GitHubReadingEditor, scope: CoroutineScope, accepting: () -> Boolean) {
    val history by controller.githubHistory.collectAsStateWithLifecycle()
    val latest = history.latest
    val summary = when {
        editor.cancelling -> "公网 · 正在停止等待"
        latest?.status == GitHubReadingAttemptStatus.RUNNING || editor.busy -> "公网 · 正在同步"
        latest != null -> "公网 · 上次${latest.status.label()}"
        else -> "可选公网 · 手动合并"
    }
    SettingsDisclosure("GitHub 加密同步", summary, Icons.Outlined.Link, editor.expanded,
        { if (!editor.busy && accepting()) editor.expanded = !editor.expanded }) {
        val colors = MaterialTheme.colorScheme
        val editable = !editor.busy && state.supported
        val opener = androidx.compose.ui.platform.LocalUriHandler.current
        Text("使用自己已初始化的专用私有仓库，跨网络合并普通漫画和轻小说阅读记录；番剧范围可下方选择。应用仅发送加密记录，账号、播放地址、离线文件及源配置保留在本机。",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Text("GitHub 令牌只用于官方 API 身份验证。请创建仅限该仓库、Contents 读写权限的细粒度令牌。先在第一台设备生成密钥，安全保存，并在其他设备输入完全相同的密钥。关闭窗口后输入会清除。GitHub 保留加密提交历史，密钥丢失将无法解密。",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        history.lastConfirmed?.let { receipt ->
            Text("本次应用运行最近确认 · ${receipt.status.label()} · ${formatInstantMillis(receipt.at, "MM-dd HH:mm")}。仅代表当时的记录和同步范围。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (latest?.status == GitHubReadingAttemptStatus.UNCONFIRMED && editor.message == null) {
            Text("最近一次公网同步未取得明确回执；再次同步会先读取远端核对。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (!state.supported) Text("此设备尚无支持的本机同步身份，GitHub 同步暂不可用。",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        MotionTextButton(onClick = {
            if (accepting()) runCatching { opener.openUri("https://github.com/settings/personal-access-tokens/new") }
        }, enabled = editable) { Text("打开 GitHub 官方令牌设置") }
        OutlinedTextField(editor.repository, { editor.repository = it; editor.message = null },
            label = { Text("私有仓库 owner/repo") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = editable)
        OutlinedTextField(editor.token, { editor.token = it; editor.message = null },
            label = { Text("GitHub 访问令牌") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = editable,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), visualTransformation = PasswordVisualTransformation())
        OutlinedTextField(editor.key, { editor.key = it; editor.message = null },
            label = { Text("加密密钥") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = editable,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (editor.revealKey) VisualTransformation.None else PasswordVisualTransformation())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = {
                if (accepting() && editable) {
                    editor.key = newGitHubReadingKey()
                    editor.revealKey = true
                    editor.message = "已生成新密钥，仅用于尚未同步的仓库。已有远端记录必须输入原密钥。"
                    editor.failed = false
                }
            }, enabled = editable && editor.key.isBlank()) { Text("生成新密钥") }
            MotionTextButton(onClick = { editor.revealKey = !editor.revealKey }, enabled = editable) {
                Text(if (editor.revealKey) "隐藏密钥" else "显示密钥")
            }
        }
        SettingsToggle("番剧与网盘选片偏好（局域网 / GitHub 共用）", state.animeEnabled, Icons.Outlined.Link,
            enabled = editable && state.supported, onCheckedChange = controller::setAnimeEnabled)
        Text("开关同时影响局域网和 GitHub 的番剧同步范围；关闭不会清除远端已有番剧记录。",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        MotionButton(onClick = {
            if (!accepting() || !state.supported || editor.busy || editor.repository.isBlank() || editor.token.isBlank() || editor.key.isBlank())
                return@MotionButton
            val repository = editor.repository.trim()
            val token = editor.token.trim()
            val key = editor.key.trim()
            editor.busy = true
            editor.cancelling = false
            editor.message = null
            editor.revealKey = false
            // Enter the cleanup block before returning control to another UI action.
            // A synchronous validation failure can finish before launch returns.
            val operation = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    editor.message = controller.synchronizePrivateGitHub(repository, token, key)
                    editor.failed = false
                } catch (cancel: CancellationException) {
                    if (editor.cancelling) {
                        editor.message = "已停止本次等待。本机已合并的记录仍保留；GitHub 提交结果尚未确认，可能已成功。再次同步会先读取远端记录。"
                        editor.failed = false
                    }
                    throw cancel
                } catch (failure: GitHubReadingSyncFailure) {
                    editor.message = failure.message
                    editor.failed = true
                } catch (_: Exception) {
                    editor.message = "同步未完成，请重新核对网络和私有仓库设置。"
                    editor.failed = true
                } finally {
                    editor.running = null
                    editor.cancelling = false
                    editor.busy = false
                }
            }
            if (editor.busy) editor.running = operation
        }, modifier = Modifier.fillMaxWidth(),
            enabled = editable && editor.repository.isNotBlank() && editor.token.isNotBlank() && editor.key.isNotBlank()) {
            Text(if (editor.cancelling) "正在停止等待…" else if (editor.busy) "正在读取与合并…" else "读取并双向合并加密记录")
        }
        if (editor.busy) MotionTextButton(onClick = {
            if (accepting() && !editor.cancelling) {
                editor.running?.takeIf { it.isActive }?.let { operation ->
                    editor.cancelling = true
                    operation.cancel()
                }
            }
        }, enabled = !editor.cancelling) { Text("停止本次等待") }
        editor.message?.let { text ->
            Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
                color = if (editor.failed) colors.error else colors.onSurfaceVariant)
        }
    }
}

/** Discovery and transfer receipts have different owners. Only a failed connection can repeat an invitation. */
@Composable
private fun LanConnectionStatus(controller: LanReadingSyncController, state: LanReadingSyncState, nearby: Int) {
    val attempt = state.inviteAttempt
    val peer = state.devices.firstOrNull { it.id == attempt?.deviceId }
    val failure = if (attempt == null) state.error else attempt.message.takeIf { attempt.failed }
    var details by remember(attempt, failure) { mutableStateOf(false) }
    val pairedOnline = state.devices.any { it.trusted && it.online }
    val eligible = state.supported && state.enabled && state.foreground && state.invitation == null
    val retry = when {
        failure == null || !eligible -> null
        !state.active -> "重新连接"
        attempt?.failed == true -> "重试邀请"
        controller.canRetryPairing -> "重试配对"
        else -> null
    }
    val receipt = maxOf(state.lastSyncAt, state.lastPushAt)
    val status = when {
        !state.supported -> PreferenceNotice("局域网同步支持 Android 与 Windows。", PreferenceNoticeKind.INFO)
        state.invitation != null -> null
        failure != null -> PreferenceNotice(if (attempt?.failed == true)
            peer?.let { "未能连接「${it.name}」，邀请未发出" } ?: "设备未接通，邀请未发出"
            else failure, PreferenceNoticeKind.ERROR)
        !state.enabled -> PreferenceNotice("与同一局域网的设备确认后同步。账号与离线文件留在本机。", PreferenceNoticeKind.INFO)
        !state.foreground && !state.backgroundReceiving -> PreferenceNotice("等待 $APP_DISPLAY_NAME 恢复前台", PreferenceNoticeKind.INFO)
        !state.active -> PreferenceNotice("正在启动局域网连接", PreferenceNoticeKind.WORKING)
        attempt != null || state.busy -> PreferenceNotice(attempt?.message ?: "正在与设备通信", PreferenceNoticeKind.WORKING)
        state.pairingOpen -> null
        nearby > 0 -> PreferenceNotice("邀请后由对方选择单向传输或双向合并。", PreferenceNoticeKind.INFO)
        receipt > 0L -> {
            val time = formatInstantMillis(receipt, "MM-dd HH:mm")
            val action = if (state.lastPushAt > state.lastSyncAt) "单向传输" else "同步"
            PreferenceNotice("上次${action}完成于 $time", PreferenceNoticeKind.DONE)
        }
        pairedOnline -> PreferenceNotice("已发现配对设备，等待同步", PreferenceNoticeKind.INFO)
        state.devices.any { it.trusted } -> null // Each paired device shows its own availability.
        else -> PreferenceNotice("请在同一局域网的另一台设备打开 $APP_DISPLAY_NAME 并开启同步。", PreferenceNoticeKind.INFO)
    }
    PreferenceOperationFeedback(status) {
        if (retry != null) Row(verticalAlignment = Alignment.CenterVertically) {
            if (attempt?.failed == true) {
                val hint = if (details) "收起连接说明" else "查看连接说明"
                MotionIconButton(onClick = { details = !details }, tooltip = hint, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.Info, hint, Modifier.size(17.dp))
                }
            }
            MotionTextButton(onClick = {
                // Do not reinterpret a stale invitation button as a manual sync of paired devices.
                val current = controller.state.value
                if (current.inviteAttempt == attempt && current.active == state.active && !current.busy) {
                    if (!current.active) controller.syncNow()
                    else if (attempt?.failed == true) controller.invite(attempt.deviceId, refresh = true)
                    else if (controller.canRetryPairing) controller.retryConnection()
                }
            }, enabled = !state.busy, modifier = Modifier.heightIn(min = 44.dp)) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(retry)
            }
        }
    }
    if (details && failure != null && attempt?.failed == true)
        Text(failure, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
