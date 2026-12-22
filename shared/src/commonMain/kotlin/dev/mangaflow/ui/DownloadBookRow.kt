package dev.mangaflow.ui

import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.ViewList
import dev.mangaflow.typography.MangaFontScene

import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.ui.platform.*

import dev.mangaflow.platform.*

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Search
import dev.mangaflow.ui.motion.MotionBusyIndicator as CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.enhancement.EnhancementTaskPhase
import dev.mangaflow.enhancement.EnhancementContent
import dev.mangaflow.enhancement.ReaderChapterEnhancementTask
import dev.mangaflow.storage.DownloadStore.Companion.LOCAL_SOURCE_URL
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.desktopGlyphMotion
import dev.mangaflow.ui.motion.GlyphMotion
import kotlinx.coroutines.launch

/** One cover per actual work; disclosure and queue actions keep separate tap targets. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun DownloadBookRow(
    entries: List<DownloadEntry>,
    repository: MangaRepository,
    expanded: Boolean,
    managing: Boolean,
    selected: Boolean,
    refreshingIds: Set<String>,
    onRead: () -> Unit,
    onSelect: () -> Unit,
    onManage: () -> Unit,
    onExpand: () -> Unit,
    onPause: (List<DownloadEntry>) -> Unit,
    onRetry: (List<DownloadEntry>) -> Unit,
    onDetails: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    inspectMode: Boolean = false,
    active: Boolean = true,
    onInspect: ((DownloadEntry) -> Unit)? = null,
    enhancementTasks: DownloadEnhancements = emptyMap(),
    onFind: (() -> Unit)? = null,
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val actions = buildList {
        add(DesktopMenuAction("继续阅读", icon = Icons.Outlined.AutoStories, onClick = onRead))
        onDetails?.let { add(DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList, onClick = it)) }
        if (inspectMode || entries.size > 1) add(DesktopMenuAction(
            if (inspectMode) "查看章节" else if (expanded) "收起章节" else "展开章节",
            icon = Icons.Outlined.ViewList, onClick = onExpand))
        if (onInspect != null) downloadObservedEntry(entries)?.let { task ->
            add(DesktopMenuAction("下载状态与线路", icon = Icons.Outlined.Timeline, onClick = { onInspect(task) }))
        }
        add(DesktopMenuAction("选择下载", icon = Icons.Outlined.CheckBox, onClick = onManage))
        onRemove?.let { add(DesktopMenuAction("删除下载", icon = Icons.Outlined.DeleteOutline, destructive = true, onClick = it)) }
    }
    val manga = entries.first().manga
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val coverBounds = if (inspectMode) Modifier.size(42.dp, 58.dp) else Modifier.size(52.dp, 74.dp)
    val coverFrame = coverBounds.desktopGlyphMotion(interaction, active && !managing, GlyphMotion.Cover)
        .mangaCoverCard(if (inspectMode) 6.dp else 9.dp, shadowRadius = if (inspectMode) 2.dp else 6.dp)
    val chosen = if (managing) selected else expanded
    val directoryRow = if (!inspectMode && !managing) Modifier else {
        val reveal = animateFloatAsState(if (chosen) 1f else 0f,
            if (active && LocalMotionEnabled.current) spring(MangaMotion.SwitchDamping, MangaMotion.SwitchStiffness)
            else snap(), label = "download-directory-selection")
        Modifier.clip(RoundedCornerShape(9.dp)).drawBehind {
            val amount = reveal.value.coerceIn(0f, 1f)
            drawRect(colors.primary.copy(alpha = .105f * amount))
            if (inspectMode && !managing && amount > 0f) {
                val height = size.height * .64f * amount
                val line = 3.dp.toPx()
                val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - line else 0f
                drawRect(colors.primary, androidx.compose.ui.geometry.Offset(x, (size.height - height) / 2f),
                    androidx.compose.ui.geometry.Size(line, height))
            }
        }.semantics { this.selected = chosen }
    }
    // A running transfer takes precedence in the live summary. Keep a failed sibling reachable too.
    val failed = if (entries.size > 1 && !managing && onInspect != null)
        entries.firstOrNull { it.status == DownloadStatus.FAILED } else null
    val mixedFailure = failed?.takeIf { downloadObservedEntry(entries)?.status != DownloadStatus.FAILED }
    val rotation = animateFloatAsState(if (expanded && !inspectMode) 180f else 0f,
        if (active && LocalMotionEnabled.current) spring(MangaMotion.SwitchDamping, MangaMotion.SwitchStiffness) else snap(),
        label = "download-book-disclosure")
    DesktopContextMenuArea(if (active) actions else emptyList()) {
    Column(Modifier.motionInputGate(active)) {
        Row(Modifier.fillMaxWidth().then(directoryRow).combinedClickable(
            enabled = active, role = Role.Button,
            interactionSource = interaction, indication = null,
            onClickLabel = if (managing) "选择这部作品的章节" else if (inspectMode) "查看作品下载" else "继续阅读 ${manga.title}",
            onClick = if (managing) onSelect else if (inspectMode) onExpand else onRead,
            onDoubleClick = if (inspectMode && !managing) onRead else null,
            onLongClickLabel = "管理这部作品的下载", onLongClick = onManage,
        ).motionPress(interaction, pressedScale = .99f).padding(horizontal = if (inspectMode) 8.dp else 0.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (manga.sourceUrl == LOCAL_SOURCE_URL) {
                AsyncImage(manga.coverUrl, null, contentScale = ContentScale.Crop,
                    modifier = coverFrame
                        .background(colors.surfaceVariant))
            } else {
                MangaCover(manga, repository, coverFrame,
                    scale = ContentScale.Crop)
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), fontSize = if (inspectMode) 15.sp else 17.sp,
                    lineHeight = if (inspectMode) 21.sp else 23.sp, fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (inspectMode) {
                    val complete = entries.count { it.status == DownloadStatus.COMPLETED }
                    val observed = downloadObservedEntry(entries)
                    val phase = observed?.takeUnless { complete == entries.size }?.let {
                        downloadTransferPhaseLabel(it, downloadObservationTime(entries, active))
                    }
                    Text(mangaNumberText(listOfNotNull(phase, "$complete/${entries.size} 话已保存").joinToString(" · ")),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (observed?.status == DownloadStatus.FAILED)
                            colors.error else colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else DownloadInlineTransferSummary(entries, active, if (managing) null else onInspect)
                DownloadProgressLine(entries)
                if (!inspectMode) DownloadEnhancementSummary(entries, enhancementTasks, if (managing) null else onInspect)
            }
            val transfer: @Composable () -> Unit = {
                if (managing) DownloadSelection(selected, active, onSelect)
                else DownloadTransferAction(entries, refreshingIds, active, onPause, onRetry)
            }
            val disclosure: @Composable () -> Unit = {
                if (!inspectMode && entries.size > 1) {
                    val label = if (expanded) "收起章节" else "展开 ${entries.size} 话"
                    MotionIconButton(onClick = onExpand, enabled = active, tooltip = label,
                        modifier = Modifier.size(if (desktop) 36.dp else 48.dp).semantics {
                            stateDescription = if (expanded) "已展开" else "已收起"
                        }) {
                        Icon(Icons.Outlined.KeyboardArrowDown, label,
                            Modifier.size(20.dp).graphicsLayer { rotationZ = rotation.value }, tint = colors.onSurfaceVariant)
                    }
                }
            }
            if (desktop) {
                transfer()
                if (onFind != null) MotionIconButton(onClick = onFind, enabled = active, tooltip = "查找章节",
                    modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Search, "查找章节", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                }
                disclosure()
                if (!inspectMode && onDetails != null) MotionIconButton(onClick = onDetails, modifier = Modifier.size(36.dp),
                    enabled = active, tooltip = "详情与目录") {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, "详情与目录", Modifier.size(17.dp))
                }
                DesktopMoreButton(actions, "作品下载操作")
            } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // One action column leaves 48–96 dp more room for the title and the live page count.
                transfer()
                disclosure()
            }
        }
        if (mixedFailure != null || !desktop && onFind != null) FlowRow(
            Modifier.fillMaxWidth().padding(start = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
            if (mixedFailure != null && onInspect != null) key(mixedFailure.id, mixedFailure.createdAt, mixedFailure.progress.generation) {
                val count = entries.count { it.status == DownloadStatus.FAILED }
                MotionTextButton(onClick = { onInspect(mixedFailure) }, enabled = active,
                    modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 5.dp)) {
                    Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(16.dp), tint = colors.error)
                    Text("$count 话失败 · 查看原因", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium,
                        color = colors.error)
                }
            }
            if (!desktop && onFind != null) MotionTextButton(onClick = onFind, enabled = active,
                modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 5.dp)) {
                Icon(Icons.Outlined.Search, null, Modifier.size(17.dp))
                Text("查找章节", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
        // Multi-chapter failures belong to their disclosed chapter rows; do not copy every
        // complete error into the collapsed book or grow one failure row per work.
        if (!managing && onInspect == null && entries.size == 1 && entries.first().error.isNotBlank())
            DownloadFailureDetails(entries.first().error, Modifier.padding(start = 65.dp))

    }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DownloadChapterRow(
    entry: DownloadEntry,
    managing: Boolean,
    selected: Boolean,
    refreshingIds: Set<String>,
    onRead: () -> Unit,
    onSelect: () -> Unit,
    onManage: () -> Unit,
    onPause: (DownloadEntry) -> Unit,
    onRetry: (DownloadEntry) -> Unit,
    onRemove: (() -> Unit)? = null,
    active: Boolean = true,
    onInspect: ((DownloadEntry) -> Unit)? = null,
    enhancementTasks: DownloadEnhancements = emptyMap(),
    alignedStatus: Boolean = false,
    statusFocus: FocusRequester? = null,
    onContextSelect: ((DownloadEntry) -> Unit)? = null,
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val selectAction = DesktopMenuAction("选择这一话", icon = Icons.Outlined.CheckBox, onClick = onManage)
    val actions = buildList {
        add(DesktopMenuAction("阅读这一话", icon = Icons.Outlined.AutoStories, onClick = onRead))
        if (onInspect != null) add(DesktopMenuAction("下载状态与线路", icon = Icons.Outlined.Timeline, onClick = { onInspect(entry) }))
        add(selectAction)
        onRemove?.let { add(DesktopMenuAction("删除这一话", icon = Icons.Outlined.DeleteOutline, destructive = true, onClick = it)) }
    }
    // A refreshed row can have the same ID but no longer be the task shown at menu opening.
    val menuTarget = if (onContextSelect != null) remember { mutableStateOf<DownloadEntry?>(null) } else null
    val contextActions = if (onContextSelect == null || menuTarget == null) actions else actions.map { action ->
        if (action === selectAction) action.copy(onClick = { menuTarget.value?.let(onContextSelect) }) else action
    }
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    DesktopContextMenuArea(if (active) contextActions else emptyList(),
        onMenuOpened = menuTarget?.let { target -> { target.value = entry } }) {
    Column(Modifier.fillMaxWidth().motionInputGate(active).combinedClickable(enabled = active, interactionSource = interaction, indication = null,
        onClickLabel = if (managing) "选择 ${entry.chapter.title}" else "阅读 ${entry.chapter.title}",
        onClick = if (managing) onSelect else onRead,
        onLongClickLabel = "管理这一话", onLongClick = onManage)
        .motionPress(interaction, pressedScale = .99f)
        .clip(RoundedCornerShape(10.dp))
        .then(when {
            selected -> Modifier.background(if (desktop) colors.primary.copy(alpha = .11f) else colors.primaryContainer)
            !desktop -> Modifier.background(colors.surfaceContainerLow)
            else -> Modifier
        })
        .padding(start = 13.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (alignedStatus) 48.dp else 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(if (alignedStatus) 1.1f else 1f).padding(end = if (alignedStatus) 16.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(entry.chapter.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
                    color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val source = dev.mangaflow.data.sourceDisplayName(
                    dev.mangaflow.data.SourceKeys.decodeChapter(chapterSourceMangaId(entry.manga.id, entry.chapter), entry.chapter.id).sourceId)
                if (alignedStatus) Text(source, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else {
                    DownloadInlineTransferSummary(listOf(entry), active, if (managing) null else onInspect, source, statusFocus)
                    DownloadProgressLine(listOf(entry))
                    DownloadEnhancementSummary(listOf(entry), enhancementTasks, if (managing) null else onInspect)
                }
            }
            if (alignedStatus) {
                val stats = listOf(entry)
                val now = downloadObservationTime(stats, active)
                val inspector = remember(entry.id) { MutableInteractionSource() }
                Column(Modifier.weight(1f).heightIn(min = 44.dp)
                    .then(if (statusFocus != null) Modifier.focusRequester(statusFocus) else Modifier)
                    .then(if (onInspect != null && !managing)
                    Modifier.clickable(interactionSource = inspector, indication = null, role = Role.Button,
                        onClickLabel = "查看下载状态与线路", onClick = { onInspect(entry) }).motionPress(inspector)
                    else Modifier).padding(end = 12.dp), verticalArrangement = Arrangement.Center) {
                    Text(downloadTransferPhaseLabel(entry, now), style = MaterialTheme.typography.labelLarge,
                        color = if (entry.status == DownloadStatus.FAILED) colors.error else colors.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val bytes = if (entry.status == DownloadStatus.COMPLETED) downloadBytes(entry.downloadedBytes)
                        else downloadTransferByteLabel(entry, now)
                    Text(mangaNumberText(listOf(downloadPageProgress(stats), bytes).filter { it.isNotBlank() }.joinToString(" · ")),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    DownloadProgressLine(stats)
                }
            }
            if (managing) DownloadSelection(selected, active, onSelect)
            else DownloadTransferAction(listOf(entry), refreshingIds, active, { group -> group.forEach(onPause) }, { group -> group.forEach(onRetry) })
            if (desktop) DesktopMoreButton(actions, "章节下载操作")
        }
        if (alignedStatus) DownloadEnhancementSummary(listOf(entry), enhancementTasks, if (managing) null else onInspect)
        if (!managing && onInspect == null && entry.error.isNotBlank()) DownloadFailureDetails(entry.error)
    }
    }
}

internal data class DownloadEnhancementKey(val manga: String, val chapter: String, val createdAt: Long, val generation: String?)
internal typealias DownloadEnhancements = Map<DownloadEnhancementKey, ReaderChapterEnhancementTask>

// Keep legacy rows reachable; a receipt-bound row can only describe the same actual original.
internal fun indexDownloadEnhancements(tasks: List<ReaderChapterEnhancementTask>, content: EnhancementContent): DownloadEnhancements =
    buildMap {
        for (task in tasks) {
            if (task.content != content) continue
            val id = DownloadEnhancementKey(task.mangaId, task.chapterId, task.downloadCreatedAt, task.offlineOwner?.generation)
            if (id !in this) put(id, task)
        }
    }

internal fun chapterEnhancementFor(entry: DownloadEntry, tasks: DownloadEnhancements): ReaderChapterEnhancementTask? {
    val key = DownloadEnhancementKey(entry.manga.id, entry.chapter.id, entry.createdAt, entry.progress.generation)
    return tasks[key]?.takeIf { it.offlineOwner?.matches(entry) == true } ?: tasks[key.copy(generation = null)]
}

internal fun chapterEnhancementPhase(phase: EnhancementTaskPhase): String = when (phase) {
    EnhancementTaskPhase.QUEUED -> "排队中"
    EnhancementTaskPhase.WAITING -> "等待资源"
    EnhancementTaskPhase.RUNNING -> "处理中"
    EnhancementTaskPhase.PAUSED -> "已暂停"
    EnhancementTaskPhase.COMPLETED -> "已处理"
    EnhancementTaskPhase.FAILED -> "未完成"
    EnhancementTaskPhase.CANCELLED -> "已取消"
}

/** Enhancement has its own page progress; original download bytes never imply AI completion. */
@Composable
private fun DownloadEnhancementSummary(entries: List<DownloadEntry>, tasks: DownloadEnhancements,
    onInspect: ((DownloadEntry) -> Unit)?) {
    if (tasks.isEmpty()) return
    val pairs = entries.mapNotNull { entry -> chapterEnhancementFor(entry, tasks)?.let { entry to it } }
    if (pairs.isEmpty()) return
    val observed = pairs.firstOrNull { it.second.phase in setOf(EnhancementTaskPhase.RUNNING,
        EnhancementTaskPhase.WAITING, EnhancementTaskPhase.QUEUED) } ?: pairs.first()
    val total = pairs.sumOf { it.second.totalPages.toLong() }.takeIf { pairs.all { (_, task) -> task.totalPages > 0 } }
    val completed = pairs.sumOf { it.second.completedPages.toLong() }
    val pages = if (total != null) "$completed / $total 页" else "已处理 $completed 页"
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().then(if (onInspect != null) Modifier.clickable(
        interactionSource = interaction, indication = null, role = Role.Button,
        onClickLabel = "查看画质增强进度", onClick = { onInspect(observed.first) })
        .motionPress(interaction, pressedScale = .99f) else Modifier)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
            Text(mangaNumberText("增强 $pages · ${chapterEnhancementPhase(observed.second.phase)}"),
                style = MaterialTheme.typography.labelSmall, color = if (observed.second.phase == EnhancementTaskPhase.FAILED)
                    colors.error else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (total != null && pairs.any { it.second.phase != EnhancementTaskPhase.COMPLETED }) {
            key(pairs.map { (_, task) -> Triple(task.id, task.generation, task.totalPages) }) {
                ManagementProgressTrack(completed.toFloat() / total, "整章增强已完成页面", colors.primary,
                    Modifier.fillMaxWidth().padding(vertical = 1.dp).height(2.dp))
            }
        }
    }
}

/** The existing metadata area is the details target, so no extra permanent action column is added. */
@Composable
private fun DownloadInlineTransferSummary(
    entries: List<DownloadEntry>,
    active: Boolean,
    onInspect: ((DownloadEntry) -> Unit)?,
    source: String? = null,
    statusFocus: FocusRequester? = null,
) {
    val entry = downloadObservedEntry(entries) ?: return
    val now = downloadObservationTime(entries, active)
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val saved = entries.count { it.status == DownloadStatus.COMPLETED }
    val allSaved = saved == entries.size
    val signal = downloadStatusColor(downloadDisplayStatus(entry))
    val phase = downloadTransferPhaseLabel(entry, now)
    val status = when {
        entries.size == 1 -> phase
        allSaved -> "已保存 $saved 话"
        else -> "$phase · ${entry.chapter.title}"
    }
    val scope = source ?: when {
        entries.size == 1 -> entry.chapter.title
        allSaved -> null
        else -> "$saved/${entries.size} 话已保存"
    }
    val bytes = if (allSaved) downloadBytes(entries.sumOf { it.downloadedBytes }) else downloadTransferByteLabel(entry, now)
    val detail = listOfNotNull(downloadPageProgress(entries), scope, bytes).filter(String::isNotBlank).joinToString(" · ")
    Column(Modifier.fillMaxWidth().heightIn(min = if (allSaved) 44.dp else 52.dp)
        .then(if (statusFocus != null) Modifier.focusRequester(statusFocus) else Modifier)
        .then(if (onInspect != null)
        Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "查看 ${entry.chapter.title} 下载状态与线路", onClick = { onInspect(entry) })
            .motionPress(interaction, pressedScale = .99f) else Modifier),
        verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(5.dp).background(signal, RoundedCornerShape(50)))
            Text(mangaNumberText(status), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                color = if (entry.status == DownloadStatus.FAILED) colors.error else colors.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (onInspect != null) Icon(Icons.Outlined.Info, null, Modifier.size(12.dp),
                tint = colors.onSurfaceVariant.copy(alpha = .7f))
        }
        Text(mangaNumberText(detail), Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DownloadFailureDetails(message: String, modifier: Modifier = Modifier) {
    var expanded by remember(message) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val motion = LocalMotionEnabled.current
    val rotation by animateFloatAsState(if (expanded) 180f else 0f,
        if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.PanelStiffness) else snap(), label = "download-error-angle")
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = if (expanded) "收起失败原因" else "查看完整失败原因",
                onClick = { expanded = !expanded })
            .motionPress(interaction, pressedScale = .99f),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Info, null, Modifier.size(14.dp), tint = colors.error)
            Text(remember(message) { message.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty() },
                Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = colors.error,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(13.dp).graphicsLayer {
                rotationZ = rotation
            }, tint = colors.onSurfaceVariant)
        }
        AnimatedVisibility(expanded,
            enter = fadeIn(tween(if (motion) MangaMotion.Quick else 0)) +
                expandVertically(if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.PanelStiffness) else snap(),
                    expandFrom = Alignment.Top),
            exit = fadeOut(tween(if (motion) MangaMotion.Quick else 0)) +
                shrinkVertically(if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.PanelStiffness) else snap(),
                    shrinkTowards = Alignment.Top)) {
            SelectionContainer(Modifier.motionInputGate(expanded)) {
                Text(message, Modifier.padding(bottom = 8.dp), color = colors.error,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun downloadPageProgress(entries: List<DownloadEntry>): String {
    val completed = entries.sumOf { it.completedPages.toLong() }
    val total = entries.sumOf { it.totalPages.toLong() }
    return when {
        entries.any { it.totalPages <= 0 } -> if (completed > 0) "已保存 $completed 页" else "页数待获取"
        // Restored file counts can arrive before the stored completion status is reconciled.
        entries.all { it.status == DownloadStatus.COMPLETED && it.completedPages >= it.totalPages } -> "$total 页"
        else -> "$completed/$total 页"
    }
}

@Composable
private fun DownloadSelection(selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fill = animateFloatAsState(if (selected) 1f else 0f,
        if (LocalMotionEnabled.current) spring(MangaMotion.NavigationDamping, MangaMotion.PanelStiffness) else snap(),
        label = "download-selection")
    MotionIconButton(onClick = onClick, enabled = enabled,
        modifier = Modifier.size(if (platformKind == PlatformKind.DESKTOP) 44.dp else 48.dp).semantics {
        this.selected = selected
        contentDescription = if (selected) "取消选择" else "选择"
    }) {
        Box(Modifier.size(20.dp).drawBehind {
            val amount = fill.value.coerceIn(0f, 1f)
            val stroke = 1.65.dp.toPx()
            val radius = size.minDimension * .5f
            drawCircle(colors.onSurfaceVariant.copy(alpha = .65f * (1f - amount)), radius - stroke / 2f,
                style = Stroke(stroke))
            if (amount > 0f) drawCircle(colors.primary, radius * amount)
        }, contentAlignment = Alignment.Center) {
            DownloadCheckMark({ (fill.value - .2f) / .8f }, colors.onPrimary, Modifier.size(15.dp))
        }
    }
}

/** Transfer state retains its current pause/source-refresh/retry behavior, now without a full row menu. */
@Composable
private fun DownloadTransferAction(entries: List<DownloadEntry>, refreshingIds: Set<String>, active: Boolean,
    onPause: (List<DownloadEntry>) -> Unit, onRetry: (List<DownloadEntry>) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val finished = entries.all { it.status == DownloadStatus.COMPLETED }
    val pausable = entries.filter { !it.needsSourceRefresh && (it.status == DownloadStatus.RUNNING ||
        it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.WAITING) }
    // A mixed work can contain deliberately paused chapters. Retrying a failure must leave those paused.
    val recoverable = entries.filter { it.status != DownloadStatus.COMPLETED && it.manga.sourceUrl != LOCAL_SOURCE_URL }
    val failed = recoverable.filter { it.status == DownloadStatus.FAILED || it.needsSourceRefresh && it.status != DownloadStatus.PAUSED }
    val retryable = failed.ifEmpty { recoverable }
    val busy = (if (pausable.isNotEmpty()) pausable else retryable).any { it.id in refreshingIds }
    val state = when {
        finished -> CompactDownloadState.COMPLETE
        pausable.any { it.status == DownloadStatus.RUNNING } -> CompactDownloadState.DOWNLOADING
        pausable.isNotEmpty() -> CompactDownloadState.WAITING
        retryable.any { it.needsSourceRefresh || it.status == DownloadStatus.FAILED } -> CompactDownloadState.ERROR
        retryable.isNotEmpty() -> CompactDownloadState.PAUSED
        else -> null
    }
    val buttonSize = if (platformKind == PlatformKind.DESKTOP) 44.dp else 48.dp
    // The action key can change before the command settles. Keep both feedback channels on the row.
    val motion = active && LocalMotionEnabled.current
    val scope = rememberCoroutineScope()
    val tap = remember { Animatable(1f) }
    val transition = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(state) }
    LaunchedEffect(state, motion) {
        val changed = previous != state
        previous = state
        if (motion && changed) {
            transition.snapTo(0f)
            transition.animateTo(1f, tween(MangaMotion.Enter))
        } else transition.snapTo(1f)
        if (!motion) tap.snapTo(1f)
    }
    val accent = when (state) {
        CompactDownloadState.COMPLETE -> mangaStatusColors().success
        CompactDownloadState.ERROR -> colors.error
        else -> colors.primary
    }
    val frame = Modifier.size(buttonSize).drawBehind {
        if (motion) {
            val radius = size.minDimension / 2f
            val contact = tap.value
            if (contact < 1f) drawCircle(colors.primary.copy(alpha = .48f * (1f - contact)),
                radius * (.48f + .46f * contact), style = Stroke(2.dp.toPx()))
            val phase = transition.value
            if (phase < 1f) drawCircle(accent.copy(alpha = .24f * (1f - phase)), radius * (.66f + .32f * phase))
        }
    }
    val glyph = if (!motion) Modifier else Modifier.drawWithContent {
        val phase = transition.value
        if (phase < 1f) scale(1f + .94f * phase * (1f - phase)) { this@drawWithContent.drawContent() }
        else drawContent()
    }
    if (busy || finished || state == null) {
        Box(frame, contentAlignment = Alignment.Center) {
            when {
                finished -> CompactDownloadIcon(CompactDownloadState.COMPLETE, modifier = glyph,
                    contentDescription = "已下载", tint = accent)
                busy -> CircularProgressIndicator(Modifier.size(15.dp).semantics {
                    contentDescription = "正在刷新下载来源"
                }, strokeWidth = 1.5.dp, color = colors.primary)
                else -> Icon(Icons.Outlined.Info, "文件不可用，请删除后重新导入", tint = colors.error)
            }
        }
        return
    }
    val targets = if (pausable.isNotEmpty()) pausable else retryable
    val verb = when {
        pausable.isNotEmpty() -> "暂停"
        retryable.any { it.needsSourceRefresh } -> "刷新来源并重试"
        state == CompactDownloadState.ERROR -> "重试"
        else -> "继续"
    }
    val label = if (targets.size > 1) "$verb ${targets.size} 话" else "$verb ${targets.first().chapter.title}"
    key(verb, targets.map { Triple(it.id, it.createdAt, it.progress.generation) }) {
        MotionIconButton(onClick = {
            if (motion) scope.launch {
                tap.snapTo(0f)
                tap.animateTo(1f, tween(MangaMotion.Enter))
            }
            if (pausable.isNotEmpty()) onPause(targets) else onRetry(targets)
        }, modifier = frame, enabled = active, tooltip = label) {
            if (state == CompactDownloadState.WAITING) Icon(Icons.Outlined.Pause, label, glyph.size(20.dp), tint = accent)
            else CompactDownloadIcon(state, downloadKnownProgress(entries), modifier = glyph, contentDescription = label,
                tint = accent)
        }
    }
}

@Composable
internal fun DownloadProgressLine(entries: List<DownloadEntry>) {
    val knownProgress = downloadCurrentPageFraction(entries) ?: return
    val observed = downloadObservedEntry(entries) ?: return
    val page = observed.progress
    val total = page.expectedBytes ?: return
    val percent = measuredTransferPercent(page.receivedBytes, total)
    key(observed.id, observed.createdAt, page.pageIndex, page.generation, page.transferId, total) {
        Row(Modifier.fillMaxWidth().padding(bottom = 3.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            ManagementProgressTrack(knownProgress, "当前图片接收进度", mangaStatusColors().activity,
                Modifier.weight(1f).height(3.dp).semantics { stateDescription = "$percent%" }, interpolateSteps = false)
            val caption = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
            Text(mangaNumberText("当前页 $percent%"),
                Modifier.width(metricSlotWidth(mangaNumberText("当前页 100%"), caption)).clearAndSetSemantics {},
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                style = caption, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

private fun downloadKnownProgress(entries: List<DownloadEntry>): Float? {
    if (entries.isEmpty() || entries.any { it.totalPages <= 0 }) return null
    val total = entries.sumOf { it.totalPages.toLong() }
    return (entries.sumOf { it.completedPages.toLong() }.toFloat() / total).coerceIn(0f, 1f)
}
