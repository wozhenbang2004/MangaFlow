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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dev.mangaflow.ui.RecoveryHint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.ManagementProgressTrack
import dev.mangaflow.ui.ManagementSignal
import dev.mangaflow.ui.ManagementStatusMark
import dev.mangaflow.ui.MangaFormField
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.measuredTransferPercent
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.rememberFolderPicker
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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

@Composable
internal fun GalDownloadQueue(
    library: GalGameLibrary,
    onDismiss: () -> Unit,
    onViewWork: (GalOnlineGame) -> Unit,
    onPlay: (GalGame) -> Unit,
    onEdit: (GalGame) -> Unit,
    onPrepare: (GalOnlineGame?, String, String?, String?) -> Unit,
    onInstallApk: suspend (GalOnlineGame?, String, GalDownloadedFile) -> Unit,
) {
    val downloads = library.downloads
    val device = currentGalDownloadPlatform
    val states = remember(downloads.states) { downloads.gameStates().entries.toList().asReversed() }
    val libraryGames = library.items.orEmpty()
    val installed = remember(libraryGames) { libraryGames.filterNot(GalGame::hidden).associateBy(GalGame::id) }
    val ready = library.loaded && !library.unreadable
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    // Version details and the editor can temporarily replace the queue. Only save view state.
    var selection by rememberSaveable { mutableStateOf(GalQueueGroup.ALL.name) }
    val group = GalQueueGroup.entries.firstOrNull { it.name == selection } ?: GalQueueGroup.ALL
    var query by rememberSaveable { mutableStateOf("") }
    val term = query.trim()
    val matched = remember(states, term) {
        if (term.isBlank()) states else states.filter { (_, state) ->
            state.label?.contains(term, true) == true || state.work?.title?.contains(term, true) == true ||
                state.file?.fileName?.contains(term, true) == true || state.work?.source?.title?.contains(term, true) == true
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
    var refreshing by remember { mutableStateOf(false) }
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
            Text("暂无下载记录。")
            return@GalPanel
        }
        val focus = LocalFocusManager.current
        val desktop = platformKind == PlatformKind.DESKTOP
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val tight = maxHeight < 200.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            @Composable fun Filters() {
                CollectionTabs(labels, group.ordinal, { index ->
                    focus.clearFocus()
                    selection = GalQueueGroup.entries[index].name
                }, counts = counts, unit = "项")
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CatalogueKeywordField(query, { query = it.take(160) }, "查找作品、来源或文件名", true)
                if (!tight) Filters()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(Modifier.fillMaxWidth().padding(end = if (desktop) 12.dp else 0.dp),
                        state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (tight) item { Filters() }
                        if (filtered.any { it.value.connectionIssue }) item { RecoveryHint(active = true) }
                        if (files.keys.isNotEmpty()) item {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(files.summary, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                MotionTextButton(onClick = {
                                    if (!refreshing) {
                                        refreshing = true
                                        scope.launch {
                                            try {
                                                val checked = downloads.refreshGameFiles(files.keys)
                                                PlatformNotices.show(if (checked > 0) "已检查 $checked 条下载记录。"
                                                    else "下载记录已变化或正在使用，请稍后重试。")
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                PlatformNotices.show("检查文件失败，请稍后重试。")
                                            } finally {
                                                refreshing = false
                                            }
                                        }
                                    }
                                }, enabled = !refreshing, modifier = Modifier.semantics {
                                    contentDescription = "重新检查当前筛选结果的下载包"
                                }) { Text(if (refreshing) "检查中…" else "检查文件") }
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
                            GalQueueItem(id, state, downloads, installed, ready, device, scope,
                                onViewWork, onPlay, onEdit, onPrepare, onInstallApk)
                        }
                    }
                    if (desktop) DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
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
    downloads: GalDownloadCenter,
    installed: Map<String, GalGame>,
    libraryReady: Boolean,
    device: GalDownloadPlatform?,
    scope: CoroutineScope,
    onViewWork: (GalOnlineGame) -> Unit,
    onPlay: (GalGame) -> Unit,
    onEdit: (GalGame) -> Unit,
    onPrepare: (GalOnlineGame?, String, String?, String?) -> Unit,
    onInstallApk: suspend (GalOnlineGame?, String, GalDownloadedFile) -> Unit,
) {
    val file = state.file
    val owner = state.work
    val game = state.installedGameId?.let(installed::get)
    val playable = game != null && game.hasGalLaunchTarget() && galGameReadyToOpen(game)
    val prepare = file?.isArchive == true && game?.folderUri == null && state.fileIssue == null &&
        state.phase == GalDownloadPhase.READY
    var enterPassword by remember(file?.location) { mutableStateOf(false) }
    var password by remember(file?.location) { mutableStateOf("") }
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
            GalDownloadPhase.WAITING -> if (file == null) "等待下载" else "已下载 · 等待解压"
            GalDownloadPhase.TRANSFERRING -> "下载中"
            GalDownloadPhase.PREPARING -> "解压中"
            GalDownloadPhase.READY -> when {
                state.fileIssue != null -> "文件暂不可用"
                state.message != null -> "已下载 · 需处理"
                game != null -> "已入库"
                prepare -> "已下载 · 待解压"
                else -> "已下载"
            }
            GalDownloadPhase.FAILED -> if (state.interrupted) "下载未完成" else "下载失败"
        }
        val signal = if (state.queueGroup == GalQueueGroup.ATTENTION) ManagementSignal.ATTENTION else when (state.phase) {
            GalDownloadPhase.WAITING -> ManagementSignal.QUEUED
            GalDownloadPhase.TRANSFERRING, GalDownloadPhase.PREPARING -> ManagementSignal.WORKING
            GalDownloadPhase.READY -> ManagementSignal.COMPLETE
            GalDownloadPhase.FAILED -> ManagementSignal.ATTENTION
        }
        GalQueueProgress(title, phase, state, signal)
        if (state.phase == GalDownloadPhase.FAILED) GalTransferFailure(state)
        else if (state.fileIssue != null) GalFileRecovery(downloads, id, state)
        else state.message?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (prepare && enterPassword) {
            MangaFormField(password, { password = it.take(200) }, label = { Text("解压密码") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (active && !state.registering && !state.cancelling) {
                val cancelLabel = if (file != null) "取消解压" else "取消下载"
                MotionTextButton(onClick = { downloads.cancel(id, state) },
                    modifier = Modifier.semantics { contentDescription = "$cancelLabel · $title" }) { Text(cancelLabel) }
            }
            if (!active && game != null && playable) {
                MotionButton(onClick = { if (downloads.gameState(id) === state) onPlay(game) }) { Text(game.playLabel()) }
            } else if (!active && device != null && game?.folderUri != null) {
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
                if (!enterPassword) MotionTextButton(onClick = { enterPassword = true }) { Text("输入解压密码") }
            }
            if (owner != null) MotionTextButton(onClick = { if (downloads.gameState(id) === state) onViewWork(owner) }) {
                Text(if (state.phase == GalDownloadPhase.FAILED) "重新选择版本" else "查看作品版本")
            }
            if (file != null && state.fileIssue == null && !active && !playable && device != null && galBinaryPlatform(file.fileName) == device) {
                GalInstallerButton(downloads, id, file, libraryReady, scope) { onInstallApk(owner, id, file) }
            }
            if (state.phase == GalDownloadPhase.FAILED) {
                MotionTextButton(onClick = { downloads.dismissFailure(id, state) },
                    modifier = Modifier.semantics { contentDescription = "移除失败记录 · $title" }) { Text("移除失败记录") }
            }
        }
        if (owner == null && state.phase == GalDownloadPhase.FAILED) {
            Text("请回到原下载页面重新选择文件。", style = MaterialTheme.typography.bodySmall)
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
        Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
    if (state.interrupted) {
        val amount = listOfNotNull(galTransferAmount(state.received), state.total?.let(::galTransferAmount)).joinToString(" / ")
        Text("上次接收 $amount，未生成可用文件。重试将从头下载。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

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
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ManagementStatusMark(signal, Modifier.size(18.dp))
        Text(phase, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (amount != null) Text(amount, style = mangaMetricValueStyle())
    }
    if (total != null) {
        ManagementProgressTrack((state.received.toDouble() / total).toFloat().coerceIn(0f, 1f),
            "$title · $phase", MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().height(4.dp),
            interpolateSteps = false)
        Text("${galTransferAmount(state.received)} / ${galTransferAmount(total)}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else if (state.phase == GalDownloadPhase.TRANSFERRING || state.phase == GalDownloadPhase.PREPARING) {
        GalBusyLine(Modifier.fillMaxWidth().height(4.dp))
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
            } catch (failure: Exception) {
                PlatformNotices.show(failure.message?.take(140) ?: "无法启动这个安装包。")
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
        unavailable -> "文件仍无法读取。请连接原存储设备并确认访问权限。"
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
