package dev.mangaflow.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.ChapterDownloadPostAction
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadFailureReason
import dev.mangaflow.storage.OfflineFileReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.DownloadStore.Companion.LOCAL_SOURCE_URL
import dev.mangaflow.enhancement.DownloadedMangaReadChoice
import dev.mangaflow.enhancement.EnhancementContent
import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.EnhancementTaskPhase
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.enhancement.ReaderChapterEnhancementTask
import dev.mangaflow.enhancement.activeMangaModels
import dev.mangaflow.enhancement.engine.EngineContent
import dev.mangaflow.enhancement.engine.EngineInventory
import dev.mangaflow.enhancement.enhancementOutputScales
import dev.mangaflow.enhancement.enhancementPresetDescription
import dev.mangaflow.enhancement.ui.EnhancementChoices
import dev.mangaflow.enhancement.ui.EnhancementDetailToggle
import dev.mangaflow.enhancement.ui.ModelChoiceRow
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import kotlinx.coroutines.flow.StateFlow

private data class DownloadOfflineEnhancementDraft(
    val entry: DownloadEntry,
    val expected: ReaderChapterEnhancementTask?,
    val policy: EnhancementPolicy,
    val problem: String? = null,
    // A draft's owner survives edits, but never survives closing and reopening.
    val owner: Any = Any(),
)

private fun recoveryTip(entry: DownloadEntry): String? {
    if (entry.manga.sourceUrl == LOCAL_SOURCE_URL) return if (entry.canRepairLocal)
        "选择原件可补回损坏页，原章节与阅读进度会保留。" else "旧章节缺少原件校验信息，可另行导入副本。"
    if (entry.needsSourceRefresh) return "重试时会先重新获取本话的图片列表。"
    return when (entry.progress.failureReason) {
        DownloadFailureReason.STORAGE -> "请检查可用空间和存储权限，再重试保存。"
        DownloadFailureReason.AUTH -> "请确认来源的登录状态和本话的访问权限。"
        DownloadFailureReason.ROUTE -> "检查下载线路。若已更改线路，可按当前设置重试。"
        DownloadFailureReason.TLS -> "请核对设备时间和来源的证书状态。"
        DownloadFailureReason.IMAGE -> "图片校验失败，可稍后重试并检查来源中的原图。"
        DownloadFailureReason.NETWORK, DownloadFailureReason.TIMEOUT -> "连接恢复后，可沿用任务设置重试。"
        DownloadFailureReason.SOURCE_EXPIRED, DownloadFailureReason.SOURCE_UNAVAILABLE ->
            "请确认来源中的本话仍可打开，再尝试下载。"
        null -> null
    }
}

@Composable
private fun DownloadTimingFacts(entry: DownloadEntry, clock: State<Long>) {
    val now = clock.value
    val status = downloadDisplayStatus(entry)
    val detail = downloadTransferDetail(entry) ?: if (status == DownloadStatus.WAITING) "未记录具体等待原因" else null
    val retry = downloadRetryLabel(entry, now)
    val elapsed = downloadElapsedLabel(entry, now)
    if (detail == null && retry == null && elapsed == null) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        detail?.let { DownloadFactRow(if (status == DownloadStatus.RUNNING) "当前步骤" else "原因", it) }
        retry?.let { DownloadFactRow("自动重试", it) }
        elapsed?.let { DownloadFactRow("时间", it) }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun DownloadReceivingFacts(entry: DownloadEntry, clock: State<Long>) {
    val bytes = downloadTransferByteLabel(entry, clock.value)
    if (bytes.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        DownloadFactRow("未保存的页面数据", bytes)
        DownloadProgressLine(entry)
    }
}

internal typealias CheckDownloadedPages = suspend (
    DownloadEntry, Boolean, suspend (Int, Int) -> Unit,
) -> OfflineFileReport?

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfflineFileCheck(
    task: DownloadEntry, enabled: Boolean, check: CheckDownloadedPages,
    onRestoreLocal: ((DownloadEntry) -> Unit)?,
) {
    var running by remember { mutableStateOf(false) }
    var offerRepair by remember { mutableStateOf(false) }
    var localDamage by remember { mutableStateOf(false) }
    var markMissing by remember { mutableStateOf(false) }
    var inspected by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(task.totalPages) }
    var result by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(running, enabled) {
        if (!running) return@LaunchedEffect
        if (!enabled) {
            running = false
            return@LaunchedEffect
        }
        result = try {
            offerRepair = false
            val report = check(task, markMissing) { done, count ->
                withContext(Dispatchers.Main) {
                    inspected = done
                    total = count
                }
            }
            localDamage = report != null && report.missing > 0 && task.canRepairLocal
            offerRepair = report != null && report.missing > 0 && !markMissing &&
                task.status == DownloadStatus.COMPLETED && task.manga.sourceUrl != LOCAL_SOURCE_URL
            when {
                report == null -> "任务已变化，请重新核对"
                report.pages == 0 -> "尚未取得本话的图片列表"
                report.missing == 0 && task.canRepairLocal -> "${report.pages} 页均与导入时一致"
                report.missing == 0 && report.matched == report.pages -> "${report.pages} 页均与下载时一致"
                report.missing == 0 && report.matched > 0 -> "${report.matched} 页与下载时一致，其余 ${report.pages - report.matched} 页无原始校验值，已检查可读性"
                report.missing == 0 -> "${report.pages} 页的图片尺寸均可读取。没有原始校验值，无法核对内容是否变化"
                else -> {
                    val examples = report.examples.joinToString("、")
                    val suffix = if (report.missing > report.examples.size) " 等" else ""
                    "共 ${report.missing} 页缺失、损坏或内容变化 · 第 $examples 页$suffix"
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            "核对未完成，请检查文件访问权限后重试"
        }
        running = false
    }
    Column(Modifier.fillMaxWidth()) {
        FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(enabled = enabled, modifier = Modifier.heightIn(min = 48.dp),
                onClick = {
                    result = null
                    inspected = 0
                    markMissing = false
                    running = !running
                }) {
                if (running && inspected == 0) {
                    MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (running) "取消核对" else if (result == null) "核对离线文件" else "重新核对")
            }
            if (running && total > 0) Text(mangaNumberText("已核对 $inspected / $total 页"),
                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        if (running && total > 0) ManagementProgressTrack(inspected.toFloat() / total, "核对离线文件进度",
            colors.primary, Modifier.fillMaxWidth().height(3.dp), interpolateSteps = false)
        result?.let { text ->
            Text(mangaNumberText(text), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (!running && task.canRepairLocal && onRestoreLocal != null &&
            (localDamage || task.status == DownloadStatus.FAILED || task.completedPages < task.totalPages)) {
            MotionTextButton(onClick = { onRestoreLocal(task) }, enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp)) { Text("用原件修复") }
        }
        if (offerRepair && !running) {
            MotionTextButton(enabled = enabled, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                result = null
                markMissing = true
                inspected = 0
                running = true
            }) { Text("复核并转到失败栏") }
            Text("复核未通过的页面可在失败栏重试。已核对的其他原图会保留。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

/** A single task facts/control surface for the queue pane and the retained narrow/modal PANEL. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun DownloadTaskDetails(
    entry: DownloadEntry?,
    active: Boolean,
    refreshing: Boolean,
    backdrop: HazeState,
    inPane: Boolean,
    onDismiss: () -> Unit,
    onPause: (DownloadEntry) -> Unit,
    onRetry: (DownloadEntry) -> Unit,
    onRetryUsingLatestRoute: (DownloadEntry) -> Unit,
    enhancement: ReaderChapterEnhancementTask? = null,
    preparedRead: DownloadedMangaReadChoice.Prepared? = null,
    onReadChoice: ((DownloadEntry, DownloadedMangaReadChoice) -> Unit)? = null,
    handoffProblem: String? = null,
    handoffBusy: Boolean = false,
    onRetryHandoff: ((DownloadEntry) -> Unit)? = null,
    enhancementContent: EnhancementContent,
    enhancementInventory: StateFlow<EngineInventory>,
    onChooseOfflineQuality: (DownloadEntry, ReaderChapterEnhancementTask?) -> EnhancementPolicy?,
    onStartOfflineEnhancement: (DownloadEntry, ReaderChapterEnhancementTask?, EnhancementPolicy) -> String?,
    onEnhance: ((DownloadEntry, ReaderChapterEnhancementTask?) -> Unit)? = null,
    onPauseEnhancement: (ReaderChapterEnhancementTask) -> Unit = {},
    onResumeEnhancement: (ReaderChapterEnhancementTask) -> Unit = {},
    onCancelEnhancement: (ReaderChapterEnhancementTask) -> Unit = {},
    onQualitySettings: (() -> Unit)? = null,
    checkFiles: CheckDownloadedPages? = null,
    onRestoreLocal: ((DownloadEntry) -> Unit)? = null,
    onClosed: (() -> Unit)? = null,
) {
    if (inPane && entry == null) return
    var retained by remember { mutableStateOf(entry) }
    var retainedEnhancement by remember { mutableStateOf(enhancement) }
    var retainedPreparedRead by remember { mutableStateOf(preparedRead) }
    SideEffect { if (entry != null) {
        retained = entry; retainedEnhancement = enhancement; retainedPreparedRead = preparedRead
    } }
    val shown = entry ?: retained ?: return
    val shownPreparedRead = if (entry != null) preparedRead else retainedPreparedRead
    val enhanced = (if (entry != null) enhancement else retainedEnhancement)?.takeIf {
        it.mangaId == shown.manga.id && it.chapterId == shown.chapter.id && it.downloadCreatedAt == shown.createdAt
    }
    val enabled = entry != null && active
    val offlineDraftState = remember(entry != null, shown.id, shown.createdAt, shown.manga.sourceId, shown.progress.generation) {
        mutableStateOf<DownloadOfflineEnhancementDraft?>(null)
    }
    var offlineDraft by offlineDraftState
    val liveOfflineDraftState by rememberUpdatedState(offlineDraftState)
    val offlineDraftEnabled by rememberUpdatedState(enabled && shown.status == DownloadStatus.COMPLETED)
    val clock = downloadObservationClock(shown, enabled)
    val colors = MaterialTheme.colorScheme
    val local = shown.manga.sourceUrl == LOCAL_SOURCE_URL
    val pausable = shown.status == DownloadStatus.RUNNING || shown.status == DownloadStatus.QUEUED ||
        shown.status == DownloadStatus.WAITING
    val retryable = !local && (shown.status == DownloadStatus.PAUSED || shown.status == DownloadStatus.FAILED)
    val source = remember(shown.manga.id, shown.chapter) {
        runCatching { sourceDisplayName(SourceKeys.decodeChapter(
            chapterSourceMangaId(shown.manga.id, shown.chapter), shown.chapter.id).sourceId) }
            .getOrElse { sourceDisplayName(shown.chapter.sourceId) }
    }
    val content: @Composable () -> Unit = {
        val bounds = if (inPane) Modifier else Modifier.heightIn(max = minOf(LocalMangaWindow.current.height * .86f, 580.dp))
        Column(Modifier.fillMaxWidth().then(bounds).padding(horizontal = if (inPane) 0.dp else 16.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                if (inPane) {
                    val backFocus = remember { FocusRequester() }
                    val keyboardInput = rememberKeyboardNavigation()
                    LaunchedEffect(backFocus, enabled) {
                        if (enabled && keyboardInput()) {
                            withFrameNanos { }
                            if (keyboardInput()) backFocus.requestFocus()
                        }
                    }
                    MotionIconButton(onClick = onDismiss, modifier = Modifier.size(48.dp).focusRequester(backFocus),
                        tooltip = "返回章节") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回章节", Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(shown.chapter.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!inPane) Text(shown.manga.title, style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!inPane) MotionIconButton(onClick = onDismiss, modifier = Modifier.size(48.dp), tooltip = "关闭下载状态") {
                    Icon(Icons.Outlined.Close, "关闭下载状态", Modifier.size(20.dp))
                }
            }
            val scroll = key(shown.id, shown.createdAt) { rememberScrollState() }
            val facts: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier.fillMaxWidth().verticalScroll(scroll).motionInputGate(enabled)
                    .padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val displayStatus = downloadDisplayStatus(shown)
                    val tone = downloadStatusColor(displayStatus)
                    val hasMessage = shown.error.isNotBlank() || shown.status == DownloadStatus.FAILED
                    Column(Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(12.dp))
                        .padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val mark: @Composable (DownloadStatus) -> Unit = { phase ->
                                Icon(when (phase) {
                                    DownloadStatus.COMPLETED -> Icons.Outlined.CheckCircle
                                    DownloadStatus.FAILED -> Icons.Outlined.ErrorOutline
                                    DownloadStatus.PAUSED -> Icons.Outlined.Pause
                                    DownloadStatus.QUEUED, DownloadStatus.WAITING -> Icons.Outlined.Schedule
                                    DownloadStatus.RUNNING -> Icons.Outlined.Download
                                }, null, Modifier.size(18.dp), tint = downloadStatusColor(phase))
                            }
                            key(shown.id, shown.createdAt) {
                                MotionSwap(displayStatus, Modifier.size(18.dp), content = mark)
                            }
                            // Announce phase changes, never the per-second timer or per-packet byte readout.
                            Text(downloadDisplayStatusLabel(displayStatus), Modifier.semantics {
                                if (enabled) liveRegion = LiveRegionMode.Polite
                            }, style = MaterialTheme.typography.titleSmall, color = tone)
                        }
                        DownloadTimingFacts(shown, clock)
                        FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(shown.completedPages.toString(), Modifier.alignByBaseline(),
                                style = mangaMetricValueStyle(29.sp, 35.sp), color = colors.onSurface)
                            val saved = if (shown.totalPages > 0) "/ ${shown.totalPages} 页已保存" else "页已保存 · 总页数待获取"
                            Text(mangaNumberText(saved), Modifier.alignByBaseline(),
                                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                        if (shown.totalPages > 0) {
                            val savedFraction = (shown.completedPages.toFloat() / shown.totalPages).coerceIn(0f, 1f)
                            key(shown.id, shown.createdAt, shown.progress.generation, shown.totalPages) {
                                ManagementProgressTrack(savedFraction, "章节已保存页数", tone, Modifier.fillMaxWidth().height(4.dp),
                                    interpolateSteps = enabled && shown.status == DownloadStatus.RUNNING)
                            }
                        }
                        Text("已保存原图 · ${downloadBytes(shown.downloadedBytes)}", style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
                    // A complete chapter opens directly from its saved-page summary, above technical facts.
                    if (onReadChoice != null && shown.status == DownloadStatus.COMPLETED && shown.totalPages > 0 &&
                        shown.completedPages == shown.totalPages) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (shownPreparedRead == null) MotionButton(
                                    onClick = { onReadChoice(shown, DownloadedMangaReadChoice.Original) }, enabled = enabled,
                                    modifier = Modifier.heightIn(min = 48.dp)) { Text("读原图") }
                                else {
                                    MotionTextButton(onClick = { onReadChoice(shown, DownloadedMangaReadChoice.Original) },
                                        enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text("读原图") }
                                    MotionButton(onClick = { onReadChoice(shown, shownPreparedRead) }, enabled = enabled,
                                        modifier = Modifier.heightIn(min = 48.dp)) { Text("优先已增强") }
                                }
                            }
                            if (shownPreparedRead != null) Text("只读已有的增强缓存，缺页显示原图，不实时处理。",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    if (checkFiles != null && !pausable && shown.totalPages > 0) {
                        key(DownloadRunIdentity(shown), shown.status, shown.completedPages) {
                            OfflineFileCheck(shown, enabled && !refreshing, checkFiles, onRestoreLocal)
                        }
                    }
                    if (hasMessage) {
                        val failed = shown.status == DownloadStatus.FAILED
                        val ink = if (failed) colors.onErrorContainer else colors.onSurface
                        Column(Modifier.fillMaxWidth().background(if (failed) colors.errorContainer.copy(alpha = .6f)
                            else colors.surfaceContainerLow, RoundedCornerShape(12.dp))
                            .padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(if (failed) "失败详情" else "最近一次传输", style = MaterialTheme.typography.titleSmall, color = ink)
                            val cause = shown.error.ifBlank { shown.progress.failureReason?.label ?: "未记录具体原因" }
                            key(shown.id, shown.createdAt, shown.progress.generation, cause) {
                                var long by remember { mutableStateOf(false) }
                                var expanded by remember { mutableStateOf(false) }
                                val reveal = if (enabled && LocalMotionEnabled.current)
                                    Modifier.animateContentSize(spring(MangaMotion.GestureDamping, MangaMotion.GestureStiffness))
                                else Modifier
                                SelectionContainer {
                                    Text(cause, reveal.semantics { if (enabled && failed) liveRegion = LiveRegionMode.Polite },
                                        style = MaterialTheme.typography.bodySmall, color = ink,
                                        maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { layout -> if (!expanded) long = layout.hasVisualOverflow })
                                }
                                if (long || expanded) MotionTextButton(onClick = { expanded = !expanded }, enabled = enabled,
                                    modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                                    Text(if (expanded) "收起详情" else "查看完整信息", color = ink)
                                }
                            }
                            shown.progress.httpStatus?.let { Text("HTTP $it", style = MaterialTheme.typography.labelMedium, color = ink) }
                            if (failed) recoveryTip(shown)?.let { tip ->
                                Text(tip, color = ink, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    } else shown.progress.httpStatus?.let { DownloadFactRow("来源响应", "HTTP $it") }
                    DownloadReceivingFacts(shown, clock)
                    if (shown.progress.activePages > 1) DownloadFactRow("并行处理", "${shown.progress.activePages} 页")
                    if (!local) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("任务线路", style = MaterialTheme.typography.titleSmall)
                            DownloadFactRow("来源", source)
                            DownloadFactRow("已记录线路", shown.progress.routeLabel.ifBlank { "尚未记录" })
                            if (retryable) Text(if (shown.progress.routeLabel.isBlank())
                                "任务未显示原线路。若要明确使用最新线路，请选「按当前设置」。"
                                else "原线路沿用任务记录。已更改网络设置时，可选「按当前设置」。",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    if (!local && shown.status != DownloadStatus.COMPLETED) Text(when (platformKind) {
                        PlatformKind.DESKTOP -> "应用运行时继续下载；退出后暂停，重新打开会核对并恢复队列。"
                        PlatformKind.IOS -> "后台可能被系统挂起，重新打开后恢复；强制退出后不能保证继续下载。"
                        else -> "后台任务由系统调度；系统暂停时保留已保存内容和可用断点。"
                    }, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    when (val action = shown.postAction) {
                        ChapterDownloadPostAction.OriginalOnly -> DownloadFactRow("本次画质", "仅下载原图，可另行手动增强")
                        is ChapterDownloadPostAction.Enhance -> {
                            DownloadFactRow("本次画质", "下载后离线增强 · ${action.recipe.tier.label} · ${action.recipe.scale}×")
                            if (shown.status == DownloadStatus.COMPLETED) {
                                val accepted = action.acceptedGeneration == shown.progress.generation
                                val explicitPhase = enhanced?.takeIf { it.offlineDownloadReceipt == action.receipt }?.phase
                                val pausedOrCancelled = explicitPhase == EnhancementTaskPhase.PAUSED ||
                                    explicitPhase == EnhancementTaskPhase.CANCELLED
                                DownloadFactRow("离线增强", when {
                                    accepted -> "增强任务已受理，原图仍可阅读"
                                    explicitPhase == EnhancementTaskPhase.PAUSED -> "增强已暂停，原图仍可阅读"
                                    explicitPhase == EnhancementTaskPhase.CANCELLED -> "增强已取消，原图仍可阅读"
                                    handoffBusy -> "正在核对本机原图，未开始增强"
                                    else -> handoffProblem ?: "增强未开始，原图仍可阅读"
                                })
                                if (!accepted && !pausedOrCancelled && onRetryHandoff != null) MotionTextButton(
                                    onClick = { onRetryHandoff(shown) }, enabled = enabled && !handoffBusy,
                                    modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) { Text("重试增强") }
                            }
                        }
                        is ChapterDownloadPostAction.Unavailable -> DownloadFactRow("本次画质", "选项无法读取，未自动增强")
                        ChapterDownloadPostAction.FollowDefaults, null -> Unit
                    }
                    if (shown.status == DownloadStatus.COMPLETED || enhanced != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                            Text("画质增强", style = MaterialTheme.typography.titleSmall)
                        }
                        if (enhanced == null) DownloadFactRow("增强进度", "尚未建立任务") else {
                            val saved = if (enhanced.totalPages > 0) "${enhanced.completedPages} / ${enhanced.totalPages} 页"
                                else "已处理 ${enhanced.completedPages} 页 · 总页数待获取"
                            DownloadFactRow("增强进度", "$saved · ${chapterEnhancementPhase(enhanced.phase)}")
                            DownloadFactRow("处理目标", "${enhanced.policy.tier.label} · ${enhanced.policy.scale}×")
                            enhanced.reason?.takeIf(String::isNotBlank)?.let { reason -> SelectionContainer {
                                Text(reason, Modifier.semantics {
                                    if (enabled && enhanced.phase == EnhancementTaskPhase.FAILED) liveRegion = LiveRegionMode.Polite
                                }, style = MaterialTheme.typography.bodySmall,
                                    color = if (enhanced.phase == EnhancementTaskPhase.FAILED) colors.error else colors.onSurfaceVariant)
                            } }
                        }
                        Text(if (platformKind == PlatformKind.DESKTOP)
                            "增强单独保存，原始下载保留。应用运行时处理；重启后可从已完成页面继续。"
                            else "增强单独保存，原图始终可读。后台受系统限制；应用退出后可从已完成页面继续。",
                            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        key(shown.progress.generation, enhanced?.id, enhanced?.generation, enhanced?.phase) {
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (shown.status == DownloadStatus.COMPLETED && offlineDraft == null && enhanced?.phase !in
                                    setOf(EnhancementTaskPhase.QUEUED, EnhancementTaskPhase.WAITING, EnhancementTaskPhase.RUNNING)) {
                                    MotionTextButton(enabled = enabled, onClick = {
                                        if (offlineDraftEnabled && liveOfflineDraftState === offlineDraftState && offlineDraft == null) {
                                            onChooseOfflineQuality(shown, enhanced)?.let { choice ->
                                                offlineDraft = DownloadOfflineEnhancementDraft(shown, enhanced, choice)
                                            }
                                        }
                                    }) { Text("仅本章离线增强", style = MaterialTheme.typography.labelMedium) }
                                }
                                onQualitySettings?.let { open -> MotionTextButton(onClick = open, enabled = enabled) {
                                    Text("画质设置", style = MaterialTheme.typography.labelMedium)
                                } }
                                if (enhanced == null || enhanced.phase == EnhancementTaskPhase.COMPLETED) {
                                    onEnhance?.let { start -> MotionTextButton(onClick = { start(shown, enhanced) },
                                        enabled = enabled && shown.status == DownloadStatus.COMPLETED) {
                                        Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                                        Text(if (enhanced == null) "增强整章" else "重新检查并增强")
                                    } }
                                } else when (enhanced.phase) {
                                    EnhancementTaskPhase.QUEUED, EnhancementTaskPhase.WAITING, EnhancementTaskPhase.RUNNING -> {
                                        MotionTextButton(onClick = { onCancelEnhancement(enhanced) }, enabled = enabled) { Text("取消增强") }
                                        MotionTextButton(onClick = { onPauseEnhancement(enhanced) }, enabled = enabled) {
                                            Icon(Icons.Outlined.Pause, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("暂停增强")
                                        }
                                    }
                                    EnhancementTaskPhase.PAUSED, EnhancementTaskPhase.FAILED, EnhancementTaskPhase.CANCELLED -> {
                                        onEnhance?.let { start -> MotionTextButton(onClick = { start(shown, enhanced) },
                                            enabled = enabled && shown.status == DownloadStatus.COMPLETED) {
                                            Text("按当前设置重建", style = MaterialTheme.typography.labelMedium)
                                        } }
                                        if (enhanced.phase != EnhancementTaskPhase.CANCELLED)
                                            MotionTextButton(onClick = { onCancelEnhancement(enhanced) }, enabled = enabled) { Text("取消增强") }
                                        MotionTextButton(onClick = { onResumeEnhancement(enhanced) }, enabled = enabled) {
                                            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("继续增强")
                                        }
                                    }
                                    EnhancementTaskPhase.COMPLETED -> Unit
                                }
                            }
                        }
                        val draft = offlineDraft
                        if (draft != null && shown.status == DownloadStatus.COMPLETED) {
                            val inventory by enhancementInventory.collectAsStateWithLifecycle()
                            key(draft.owner) {
                                fun currentDraft() = liveOfflineDraftState.value?.takeIf {
                                    offlineDraftEnabled && it.owner === draft.owner
                                }
                                DownloadOfflineQuality(enhancementContent, inventory, draft.policy, draft.problem, enabled,
                                    onChange = { update ->
                                        currentDraft()?.let { current ->
                                            val choice = update(current.policy, enhancementInventory.value)
                                            liveOfflineDraftState.value = if (choice != null)
                                                current.copy(policy = choice, problem = null)
                                            else current.copy(problem = "画质能力已变化，请重新选择。")
                                        }
                                    },
                                    onCancel = { if (currentDraft() != null) liveOfflineDraftState.value = null },
                                    onConfirm = {
                                        currentDraft()?.let { current ->
                                            val problem = onStartOfflineEnhancement(current.entry, current.expected, current.policy)
                                            if (liveOfflineDraftState.value === current)
                                                liveOfflineDraftState.value = problem?.let { current.copy(problem = it) }
                                        }
                                    })
                            }
                        }
                    }
                }
            }
            if (platformKind == PlatformKind.DESKTOP) {
                Box(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                    facts(Modifier.padding(end = 12.dp))
                    DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd))
                }
            } else facts(Modifier.weight(1f, fill = false))
            if (pausable || retryable) key(shown.id, shown.createdAt, shown.progress.generation, shown.status) {
                FlowRow(Modifier.fillMaxWidth().motionInputGate(enabled),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (pausable) MotionTextButton(onClick = { onPause(shown) }, enabled = enabled && !refreshing) {
                        if (refreshing) MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
                        else Icon(Icons.Outlined.Pause, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (refreshing) "正在刷新来源" else "暂停")
                    }
                    if (retryable) {
                        val resume = shown.status == DownloadStatus.PAUSED
                        val verb = if (resume) "继续" else "重试"
                        MotionTextButton(onClick = { onRetryUsingLatestRoute(shown) }, enabled = enabled && !refreshing) {
                            Text("按当前设置$verb", style = MaterialTheme.typography.labelMedium)
                        }
                        MotionButton(onClick = { onRetry(shown) }, enabled = enabled && !refreshing) {
                            if (refreshing) MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
                            else Icon(if (resume) Icons.Outlined.PlayArrow else Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(when {
                                refreshing -> "正在准备"
                                shown.progress.routeLabel.isBlank() -> verb
                                else -> "原线路$verb"
                            })
                        }
                    }
                }
            }
        }
    }
    if (inPane) content() else MotionDialog(visible = entry != null, onDismissRequest = onDismiss, onClosed = onClosed,
        properties = DialogProperties(usePlatformDefaultWidth = false), maximumWidth = 520.dp) {
        Box(Modifier.padding(horizontal = 12.dp)) {
            FloatingPanel(Modifier.fillMaxWidth(), backdrop) {
                key(shown.id, shown.manga.id, shown.chapter.id, shown.createdAt) { content() }
            }
        }
    }
}

private fun offlineTierChoice(content: EnhancementContent, policy: EnhancementPolicy,
    inventory: EngineInventory, tier: QualityTier): EnhancementPolicy {
    val choice = policy.copy(tier = tier, modelId = null)
    val options = enhancementOutputScales(content, choice, inventory)
    val scale = when {
        choice.scale in options || options.isEmpty() -> choice.scale
        2 in options -> 2
        else -> options.first()
    }
    return choice.copy(scale = scale)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun DownloadOfflineQuality(content: EnhancementContent, inventory: EngineInventory, policy: EnhancementPolicy,
    problem: String?, enabled: Boolean, onChange: ((EnhancementPolicy, EngineInventory) -> EnhancementPolicy?) -> Unit,
    onCancel: () -> Unit, onConfirm: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scales = remember(content, inventory, policy) { enhancementOutputScales(content, policy, inventory) }
    val preset = remember(content, inventory, policy) { enhancementPresetDescription(content, policy, inventory) }
    val models = remember(content, inventory, policy) {
        inventory.models.distinctBy { it.id }.filter { model ->
            model.nativeScale in enhancementOutputScales(content,
                policy.copy(modelId = model.id, scale = model.nativeScale), inventory)
        }
    }
    val fixedModel = models.firstOrNull { it.id == policy.modelId }
    val fixedLabel = inventory.models.firstOrNull { it.id == policy.modelId }?.title ?: policy.modelId.orEmpty()
    var modelExpanded by remember { mutableStateOf(false) }
    val revealHeading = remember { BringIntoViewRequester() }
    LaunchedEffect(revealHeading) { withFrameNanos { }; revealHeading.bringIntoView() }
    Column(Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(14.dp))
        .padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("仅本章离线增强", Modifier.bringIntoViewRequester(revealHeading).semantics { heading() },
            style = MaterialTheme.typography.titleSmall)
        Text("保留原始下载。增强页单独缓存，不改默认画质，也不打开阅读时实时增强。",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        EnhancementChoices(QualityTier.entries.filterNot { it == QualityTier.ORIGINAL },
            if (policy.modelId == null) policy.tier else QualityTier.ORIGINAL, label = { it.label },
            onSelect = { tier ->
                if (enabled) onChange { current, available -> offlineTierChoice(content, current, available, tier) }
            }, description = "为本章选择离线增强档位")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("本章模型", style = MaterialTheme.typography.titleSmall)
                Text(when {
                    policy.modelId == null -> "按${policy.tier.label}档位自动"
                    fixedModel == null -> "$fixedLabel · 当前不可用"
                    else -> "${fixedModel.title} · ${fixedModel.nativeScale}×"
                }, style = MaterialTheme.typography.bodySmall,
                    color = if (policy.modelId != null && fixedModel == null) colors.error else colors.onSurfaceVariant)
            }
            EnhancementDetailToggle(modelExpanded, { if (enabled) modelExpanded = !modelExpanded }, label = "选择模型")
        }
        if (policy.modelId != null && fixedModel == null) {
            Text("保留当前固定模型。可另选兼容模型，或改为按档位自动。",
                style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
        if (modelExpanded) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ModelChoiceRow("按档位自动", "沿用原档位首选；未设首选的页面自动匹配", policy.modelId == null, enabled,
                onClick = { if (enabled) onChange { current, available ->
                    offlineTierChoice(content, current, available, current.tier)
                } })
            models.forEach { model ->
                val kinds = inventory.engines.firstOrNull { it.id == model.engineId }?.contents.orEmpty()
                val types = model.contents.intersect(kinds).mapNotNull { kind -> when (kind) {
                    EngineContent.BLACK_WHITE -> "黑白"
                    EngineContent.COLOR -> "彩色"
                    EngineContent.WEBTOON -> "条漫"
                    EngineContent.VIDEO -> null
                } }
                ModelChoiceRow(model.title, listOf("${model.nativeScale}×", types.joinToString(" / "))
                    .filter(String::isNotBlank).joinToString(" · "), policy.modelId == model.id, enabled,
                    onClick = { if (enabled) onChange { current, available ->
                        val installed = available.models.firstOrNull { it.id == model.id && it.nativeScale == model.nativeScale }
                        val choice = current.copy(modelId = model.id, scale = model.nativeScale)
                        choice.takeIf { installed != null && it.scale in enhancementOutputScales(content, it, available) }
                    } })
            }
            if (models.isEmpty()) Text("当前没有兼容的已安装固定模型，仍可使用可用的自动档位。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text("固定模型仅处理兼容页面，其他页面保留原图。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (scales.isNotEmpty()) EnhancementChoices(scales, policy.scale, label = { "$it×" },
            onSelect = { scale -> if (enabled) onChange { current, available ->
                current.copy(scale = scale).takeIf { scale in enhancementOutputScales(content, current, available) }
            } }, description = if (policy.activeMangaModels.isEmpty()) "本章输出倍率" else "无首选模型时的输出倍率")
        if (policy.activeMangaModels.isNotEmpty()) Text("首选模型使用自身倍率，其他页面使用所选倍率。",
            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        Text(if (inventory.engines.isEmpty()) "尚未读取到可用的本机增强能力" else preset.algorithm,
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (policy.cacheMiB == 0) Text("本作增强缓存为 0 MiB。请在阅读器的本作画质设置中打开「提前准备 → 增强缓存」，调整后重新打开本面板。",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (problem != null) Text(problem, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall, color = colors.error)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MotionTextButton(onClick = onCancel, enabled = enabled) { Text("取消") }
            MotionButton(onClick = onConfirm, enabled = enabled && policy.cacheMiB > 0 && policy.scale in scales) {
                Text("开始离线增强")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadFactRow(label: String, value: String) {
    // Short values share a baseline. A long route or enlarged text gets the full line.
    FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, Modifier.widthIn(min = 104.dp).alignByBaseline(), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(mangaNumberText(value), Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium)
    }
}
