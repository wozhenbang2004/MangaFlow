package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.DesktopSearchFocus
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.LocalDesktopSearchFocus
import dev.mangaflow.ui.ManagementProgressTrack
import dev.mangaflow.ui.ManagementSignal
import dev.mangaflow.ui.ManagementStatusMark
import dev.mangaflow.ui.MangaFormField
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.desktopSearchResultsGroup
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.measuredTransferPercent
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.rememberFolderPicker
import dev.mangaflow.ui.tryAttachedFocus
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class GalQueueGroup(val label: String) {
    ALL("全部"), WORKING("进行中"), ATTENTION("需处理"), READY("已下载")
}

private val GalDownloadState.queueGroup: GalQueueGroup
    get() = when (phase) {
        GalDownloadPhase.READY -> if (message == null && fileIssue == null) GalQueueGroup.READY else GalQueueGroup.ATTENTION
        GalDownloadPhase.FAILED -> GalQueueGroup.ATTENTION
        else -> GalQueueGroup.WORKING
    }

private data class GalQueueFiles(val keys: List<String>, val summary: String)

private fun summarizeGalPackages(entries: List<Map.Entry<String, GalDownloadState>>): GalQueueFiles {
    val keys = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    var bytes = 0L
    var measured = 0
    var unavailable = 0
    var unknown = 0
    for ((key, state) in entries) {
        if (state.phase != GalDownloadPhase.READY) continue
        val file = state.file ?: continue
        keys += key
        if (!seen.add(file.location)) continue
        val length = state.fileBytes
        when {
            state.fileIssue != null -> unavailable++
            length == null || length > Long.MAX_VALUE - bytes -> unknown++
            else -> {
                measured++
                bytes += length
            }
        }
    }
    val summary = listOfNotNull(
        if (measured > 0) "$measured 个下载包 · ${galTransferAmount(bytes)}" else null,
        if (unknown > 0) "$unknown 个大小未知" else null,
        if (unavailable > 0) "$unavailable 个暂不可用" else null,
    ).joinToString(" · ")
    return GalQueueFiles(keys, summary)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalDownloadQueue(
    library: GalGameLibrary,
    checks: GalAppChecks,
    enabledSources: List<GalSource>,
    onDismiss: () -> Unit,
    onViewWork: (GalOnlineGame) -> Unit,
    onPlay: (GalGame) -> Unit,
    onEdit: (GalGame) -> Unit,
    onRetry: (GalOnlineGame, GalDirectDownload) -> Unit,
    onPrepare: (GalOnlineGame?, String, String?, String?) -> Unit,
    onInstallApk: suspend (GalOnlineGame?, String, GalDownloadedFile) -> Unit,
) {
    val downloads = library.downloads
    val device = currentGalDownloadPlatform
    val snapshot = library.browseSnapshot
    val installed = snapshot.byId
    val ready = library.loaded && !library.unreadable
    val restricted = remember(downloads.states, snapshot, enabledSources, ready) {
        downloads.states.filterValues { state ->
            val record = state.installedGameId?.let(installed::get)
            !ready || state.work?.let { it.source !in enabledSources || snapshot.lookup.mayContainHidden(it) } == true ||
                record != null && (record.hidden || !record.sourcesAvailable(enabledSources))
        }.keys
    }
    val states = remember(downloads.states, restricted) {
        // Keep outstanding operations cancellable without showing disabled or hidden metadata.
        downloads.gameStates().entries.filter { (key, state) ->
            key !in restricted || state.queueGroup == GalQueueGroup.WORKING
        }.asReversed()
    }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    // Version details and the editor can temporarily replace the queue. Only save view state.
    var selection by rememberSaveable { mutableStateOf(GalQueueGroup.ALL.name) }
    val group = GalQueueGroup.entries.firstOrNull { it.name == selection } ?: GalQueueGroup.ALL
    var query by rememberSaveable { mutableStateOf("") }
    val term = query.trim()
    val matched = remember(states, restricted, term) {
        if (term.isBlank()) states else states.filter { (key, state) ->
            key !in restricted && (state.label?.contains(term, true) == true || state.work?.title?.contains(term, true) == true ||
                state.file?.fileName?.contains(term, true) == true || state.work?.source?.title?.contains(term, true) == true)
        }
    }
    val labels = remember { GalQueueGroup.entries.map { it.label } }
    val counts = remember(matched) {
        val sizes = matched.groupingBy { it.value.queueGroup }.eachCount()
        GalQueueGroup.entries.map { if (it == GalQueueGroup.ALL) matched.size else sizes[it] ?: 0 }
    }
    val filtered = remember(group, matched) {
        if (group == GalQueueGroup.ALL) matched else matched.filter { it.value.queueGroup == group }
    }
    val files = remember(filtered) { summarizeGalPackages(filtered) }
    var refreshing by remember { mutableStateOf<Job?>(null) }
    var checkStep by remember { mutableStateOf("") }
    val positions = GalQueueGroup.entries.map { rememberLazyListState() }
    val searchList = rememberSaveable(group, term, saver = LazyListState.Saver) { LazyListState() }
    val list = if (term.isEmpty()) positions[group.ordinal] else searchList
    GalPanel(device?.let { "${it.title} 游戏下载" } ?: "游戏下载", onDismiss, maximumWidth = 700.dp,
        scrollContent = false) {
        if (downloads.restoreFailed || downloads.saveFailed) {
            val failedRead = downloads.restoreFailed
            MotionTextButton(onClick = {
                if (!saving) {
                    saving = true
                    scope.launch { try { downloads.retryReceipts() } finally { saving = false } }
                }
            }, enabled = !saving) {
                Text(if (failedRead) "下载记录读取失败 · 重新读取" else "下载记录未保存 · 重试保存")
            }
        }
        if (!downloads.restored) {
            if (!downloads.restoreFailed) Text("正在读取下载记录…")
            return@GalPanel
        }
        if (states.isEmpty()) {
            Text(when {
                library.unreadable -> "暂时无法核对游戏库，请先恢复游戏库读取。"
                !ready -> "正在核对游戏库…"
                else -> "暂无可见下载记录。"
            })
            return@GalPanel
        }
        val focus = LocalFocusManager.current
        val field = remember { FocusRequester() }
        val queueFocus = remember { DesktopSearchFocus() }
        val desktop = platformKind == PlatformKind.DESKTOP
        BoxWithConstraints(Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
            if (event.key != Key.F || event.isShiftPressed || event.isAltPressed ||
                !(event.isCtrlPressed || event.isMetaPressed)) false
            else if (event.type == KeyEventType.KeyDown) field.tryAttachedFocus() else true
        }) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val tight = maxHeight < 236.dp * scale
            val narrow = maxWidth < 380.dp * scale
            @Composable fun Filters() {
                CollectionTabs(labels, group.ordinal, { index ->
                    focus.clearFocus()
                    selection = GalQueueGroup.entries[index].name
                }, counts = counts, unit = "项")
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CatalogueKeywordField(query, { query = it.take(160) }, if (narrow) "查找下载记录" else "查找作品、来源或文件名",
                    true, focusRequester = field, paneFocus = queueFocus)
                if (!tight) Filters()
                CompositionLocalProvider(LocalDesktopSearchFocus provides queueFocus) {
                    Box(Modifier.weight(1f).fillMaxWidth().desktopSearchResultsGroup(true)) {
                        LazyColumn(Modifier.fillMaxWidth().padding(end = if (desktop) 12.dp else 0.dp),
                            state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (tight) item { Filters() }
                            if (filtered.any { it.value.connectionIssue }) item { RecoveryHint(active = true) }
                            if (files.keys.isNotEmpty() || refreshing != null) item {
                                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    itemVerticalAlignment = Alignment.CenterVertically) {
                                    val task = refreshing
                                    Text(if (task == null) files.summary else checkStep, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (task != null) MotionTextButton(onClick = { task.cancel() }) { Text("取消检查") }
                                    else MotionTextButton(onClick = {
                                        if (refreshing == null) {
                                            focus.clearFocus()
                                            checkStep = "正在核对下载包…"
                                            val checking = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                try {
                                                    val result = downloads.refreshGameFiles(files.keys) { number, total ->
                                                        checkStep = "正在核对下载包 · $number / $total"
                                                    }
                                                    PlatformNotices.show(result)
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (_: Exception) {
                                                    PlatformNotices.show("检查文件失败，请稍后重试。")
                                                } finally { refreshing = null }
                                            }
                                            refreshing = checking.takeIf { it.isActive }
                                        }
                                    }, modifier = Modifier.semantics {
                                        contentDescription = "检查当前筛选结果的文件，有校验值时核对完整内容"
                                    }) { Text("检查文件") }
                                }
                            }
                            if (filtered.isEmpty()) item {
                                val hasOtherMatches = matched.isNotEmpty()
                                MotionTextButton(onClick = {
                                    focus.clearFocus()
                                    selection = GalQueueGroup.ALL.name
                                    if (!hasOtherMatches) query = ""
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (hasOtherMatches) "当前分类暂无记录 · 查看全部 ${matched.size} 项"
                                        else "没有匹配记录 · 清除搜索")
                                }
                            }
                            items(filtered, key = { it.key }) { (id, state) ->
                                if (id in restricted) {
                                    Text("后台任务 · 来源或记录不可见", style = MaterialTheme.typography.bodyMedium)
                                    if (!state.registering && !state.cancelling)
                                        MotionTextButton(onClick = { downloads.cancel(id, state) }) { Text("取消任务") }
                                } else GalQueueItem(id, state, library, checks, installed, ready, device, scope,
                                    onViewWork, onPlay, onEdit, onRetry, onPrepare, onInstallApk)
                            }
                        }
                        if (desktop) DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalQueueItem(
    id: String,
    state: GalDownloadState,
    library: GalGameLibrary,
    checks: GalAppChecks,
    installed: Map<String, GalGame>,
    libraryReady: Boolean,
    device: GalDownloadPlatform?,
    scope: CoroutineScope,
    onViewWork: (GalOnlineGame) -> Unit,
    onPlay: (GalGame) -> Unit,
    onEdit: (GalGame) -> Unit,
    onRetry: (GalOnlineGame, GalDirectDownload) -> Unit,
    onPrepare: (GalOnlineGame?, String, String?, String?) -> Unit,
    onInstallApk: suspend (GalOnlineGame?, String, GalDownloadedFile) -> Unit,
) {
    val downloads = library.downloads
    val file = state.file
    val owner = state.work
    val game = remember(state, installed) { state.installedEntry(installed) }
    val mode = game?.let { galEntryMode(it, library, checks) }
    val retry = remember(id, state) { state.authorRetry(id) }
    val prepare = file?.isArchive == true && game?.folderUri == null && state.fileIssue == null &&
        state.phase == GalDownloadPhase.READY
    var enterPassword by remember(file, prepare) { mutableStateOf(false) }
    var password by remember(file, prepare) { mutableStateOf("") }
    val active = state.queueGroup == GalQueueGroup.WORKING
    val title = owner?.title ?: state.label ?: file?.fileName ?: "游戏文件"
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow,
        RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (owner != null && state.label != null && state.label != title) Text(state.label, style = MaterialTheme.typography.bodySmall)
        file?.fileName?.takeIf { it != title && it != state.label }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (file != null) {
            val destination = when {
                device == GalDownloadPlatform.WINDOWS -> "应用内下载目录"
                file.location.startsWith("content://media/") -> "系统下载目录"
                else -> "应用外部下载目录"
            }
            Text(listOfNotNull(owner?.source?.title, destination).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val phase = if (state.cancelling) "正在取消…" else if (state.registering) "正在入库…" else when (state.phase) {
            GalDownloadPhase.WAITING -> if (state.held) "已暂停排队" else if (file == null) "等待下载" else "已下载 · 等待解压"
            GalDownloadPhase.TRANSFERRING -> "下载中"
            GalDownloadPhase.PREPARING -> if (state.verifying) "正在校验下载包" else "解压中"
            GalDownloadPhase.READY -> when {
                state.fileIssue != null -> "文件暂不可用"
                state.message != null -> "已下载 · 需处理"
                mode == GalEntryMode.MISSING && game?.androidPackageName != null -> "已入库 · 待安装"
                mode != null && !mode.playable -> "已入库 · ${mode.label}"
                game != null -> "已入库"
                prepare -> "已下载 · 待解压"
                else -> "已下载"
            }
            GalDownloadPhase.FAILED -> when {
                state.interruptedAtRestart -> "上次任务待核对"
                state.interrupted -> "下载未完成"
                else -> "下载失败"
            }
        }
        val signal = if (state.queueGroup == GalQueueGroup.ATTENTION) ManagementSignal.ATTENTION else when (state.phase) {
            GalDownloadPhase.WAITING -> ManagementSignal.QUEUED
            GalDownloadPhase.TRANSFERRING, GalDownloadPhase.PREPARING -> ManagementSignal.WORKING
            GalDownloadPhase.READY -> ManagementSignal.COMPLETE
            GalDownloadPhase.FAILED -> ManagementSignal.ATTENTION
        }
        GalQueueProgress(title, phase, state, signal)
        if (libraryReady && !active && state.installedGameId != null && game == null)
            Text("无法确认原入库版本，请先核对游戏库。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        if (file != null && !active && state.fileIssue == null) {
            val proof = when {
                file.sha256 == null -> "旧记录未保存校验值，仅可核对能否读取"
                file.sourceChecked -> "来源 SHA-256 · ${file.sha256.take(12).uppercase()}"
                else -> "下载时 SHA-256 · ${file.sha256.take(12).uppercase()}"
            }
            Text(proof, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.phase == GalDownloadPhase.FAILED) GalTransferFailure(state)
        else if (state.fileIssue != null) GalFileRecovery(downloads, id, state)
        else state.message?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (prepare && enterPassword) {
            val focus = LocalFocusManager.current
            MangaFormField(password, { password = it.take(200) }, label = { Text("解压密码") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (active && !state.registering && !state.cancelling) {
                if (file == null && state.phase == GalDownloadPhase.WAITING) {
                    val label = if (state.held) "继续排队" else "暂停排队"
                    MotionTextButton(onClick = { downloads.toggleWaiting(id, state) },
                        modifier = Modifier.semantics { contentDescription = "$label · $title" }) { Text(label) }
                }
                val cancelLabel = if (state.verifying) "取消检查" else if (file != null) "取消解压" else "取消下载"
                MotionTextButton(onClick = { downloads.cancel(id, state) },
                    modifier = Modifier.semantics { contentDescription = "$cancelLabel · $title" }) { Text(cancelLabel) }
            }
            if (!active && game != null && mode != null && mode.playable) {
                key(game.id, game.addedAt, mode) {
                    MotionButton(onClick = { if (downloads.gameState(id) === state) onPlay(game) }) { Text(mode.title(game)) }
                }
            } else if (!active && device != null && game?.folderUri != null && mode == GalEntryMode.CONFIGURE) {
                MotionTextButton(onClick = { if (downloads.gameState(id) === state) onEdit(game) }) {
                    Text(if (device == GalDownloadPlatform.WINDOWS) "选择启动文件" else "选择运行方式")
                }
            }
            if (prepare) {
                MotionButton(onClick = {
                    if (downloads.gameState(id) === state) onPrepare(owner, id, password.takeIf(String::isNotEmpty), null)
                    password = ""
                    enterPassword = false
                }, enabled = libraryReady) { Text("解压并入库") }
                GalArchiveLocationButton(enabled = libraryReady) { destination ->
                    if (downloads.gameState(id) === state) onPrepare(owner, id, password.takeIf(String::isNotEmpty), destination)
                    password = ""
                    enterPassword = false
                }
                MotionTextButton(onClick = { password = ""; enterPassword = !enterPassword }) {
                    Text(if (enterPassword) "清空并收起" else "输入解压密码")
                }
            }
            if (retry != null && owner != null) {
                val offline = rememberGalOffline(LocalMangaContext.current)
                val waiting = state.retryWindow.waiting()
                MotionButton(onClick = {
                    if (downloads.gameState(id) === state) onRetry(owner, retry)
                }, enabled = libraryReady && !offline && !waiting, modifier = Modifier.semantics {
                    contentDescription = "从头重新下载 · $title · ${retry.label}"
                }) { Text(if (offline) "联网后重试" else if (waiting) "等待重试" else "重新下载") }
            }
            if (owner != null) MotionTextButton(onClick = { if (downloads.gameState(id) === state) onViewWork(owner) }) {
                Text(if (state.phase == GalDownloadPhase.FAILED) "重新选择版本" else "查看作品版本")
            }
            if (file != null && state.fileIssue == null && !active && (game == null || mode == GalEntryMode.MISSING) &&
                device != null && galBinaryPlatform(file.fileName) == device) {
                GalInstallerButton(downloads, id, file, libraryReady, scope) { onInstallApk(owner, id, file) }
            }
            if (state.phase == GalDownloadPhase.FAILED) {
                MotionTextButton(onClick = { downloads.dismissFailure(id, state) },
                    modifier = Modifier.semantics { contentDescription = "移除失败记录 · $title" }) { Text("移除失败记录") }
            }
        }
        if (owner == null && state.phase == GalDownloadPhase.FAILED) {
            Text("请回原网页重新选择文件，临时链接和登录凭据不会保留。", style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun galTransferAmount(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "${bytes / 1_073_741_824L}.${(bytes % 1_073_741_824L) * 10L / 1_073_741_824L} GiB"
    bytes >= 1_048_576L -> "${bytes / 1_048_576L} MiB"
    bytes >= 1024L -> "${bytes / 1024L} KiB"
    else -> "$bytes B"
}

@Composable
internal fun GalTransferFailure(state: GalDownloadState) {
    state.message?.let {
        val wait = state.retryWindow?.takeIf { window -> window.active }?.label
        Text(if (wait != null && wait !in it) "$it $wait" else it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
    if (state.interrupted) {
        val amount = listOfNotNull(galTransferAmount(state.received), state.total?.let(::galTransferAmount)).joinToString(" / ")
        Text("上次接收 $amount，未生成可用文件。重试将从头下载。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalQueueProgress(title: String, phase: String, state: GalDownloadState, signal: ManagementSignal) {
    val total = state.total?.takeIf { state.phase == GalDownloadPhase.TRANSFERRING }
    val amount = when {
        total != null -> "${measuredTransferPercent(state.received, total)}%"
        state.interrupted -> null
        state.phase == GalDownloadPhase.READY && state.fileIssue == null -> state.fileBytes?.let(::galTransferAmount)
        state.received > 0 -> galTransferAmount(state.received)
        else -> null
    }
    FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (total == null && (state.phase == GalDownloadPhase.TRANSFERRING || state.phase == GalDownloadPhase.PREPARING))
                MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else ManagementStatusMark(signal, Modifier.size(18.dp))
            Text(phase, style = MaterialTheme.typography.bodyMedium)
        }
        if (amount != null) Text(amount, style = mangaMetricValueStyle())
    }
    if (total != null) {
        ManagementProgressTrack((state.received.toDouble() / total).toFloat().coerceIn(0f, 1f),
            "$title · $phase", MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().height(4.dp),
            interpolateSteps = false)
        Text("${galTransferAmount(state.received)} / ${galTransferAmount(total)}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun GalInstallerButton(
    downloads: GalDownloadCenter,
    key: String,
    file: GalDownloadedFile,
    enabled: Boolean,
    scope: CoroutineScope,
    onInstallApk: suspend () -> Unit,
) {
    val device = currentGalDownloadPlatform ?: return
    if (galBinaryPlatform(file.fileName) != device) return
    val context = LocalMangaContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val checking = downloads.isOpening(key)
    val apk = device == GalDownloadPlatform.ANDROID
    MotionButton(onClick = {
        // The queue or detail page owns the inspection. Scrolling a lazy row out of view
        // must not interrupt the receipt update after the game has been registered.
        scope.launch {
            try {
                downloads.openInstaller(key, file) {
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@openInstaller
                    if (apk) onInstallApk()
                    else if (!openGalDownloadedFile(context, file)) PlatformNotices.show("系统无法启动这个安装包。")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                PlatformNotices.show(if (apk) "请检查 APK 版本、签名和文件访问权限后重试。" else "无法启动这个安装包。")
            }
        }
    }, enabled = enabled && !checking) {
        Text(if (checking) "正在检查文件…" else if (apk) "安装 APK" else "运行 ${file.fileName.substringAfterLast('.').uppercase()}")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalFileRecovery(
    downloads: GalDownloadCenter, key: String, state: GalDownloadState,
    verify: (suspend (GalDownloadedFile) -> Boolean)? = null,
) {
    val issue = state.fileIssue ?: return
    val file = state.file ?: return
    val scope = rememberCoroutineScope()
    var confirming by remember(state) { mutableStateOf(false) }
    var checking by remember(state) { mutableStateOf(false) }
    var unavailable by remember(state) { mutableStateOf(false) }
    val message = when {
        confirming -> "移除「${file.fileName}」的下载记录？保留本地文件和游戏库条目。"
        unavailable && verify != null -> "文件仍无法通过校验，请检查访问权限或移除记录后重新下载。"
        unavailable -> issue
        else -> issue
    }
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (confirming) {
            MotionTextButton(onClick = { confirming = false }) { Text("保留记录") }
            MotionTextButton(onClick = { downloads.forgetUnavailable(key, state) }) { Text("确认移除") }
        } else {
            MotionTextButton(enabled = !checking, onClick = {
                checking = true
                scope.launch {
                    try {
                        unavailable = !downloads.recheck(key, state, verify)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        unavailable = true
                    } finally {
                        checking = false
                    }
                }
            }) { Text(if (checking) "正在检查…" else "重新检查") }
            MotionTextButton(enabled = !checking, onClick = { confirming = true }) { Text("移除记录") }
        }
    }
}

@Composable
internal fun GalArchiveLocationButton(enabled: Boolean, onSelect: (String) -> Unit) {
    if (currentGalDownloadPlatform != GalDownloadPlatform.WINDOWS) return
    val picker = rememberFolderPicker { uri -> uri?.let(onSelect) }
    MotionTextButton(onClick = { picker.launch(null) }, enabled = enabled) { Text("选位置并解压") }
}
