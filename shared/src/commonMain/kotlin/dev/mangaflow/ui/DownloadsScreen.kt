package dev.mangaflow.ui

import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.background.ApplicationOperations
import dev.mangaflow.background.ApplicationOperationPhase
import dev.mangaflow.background.UserOperationKeys
import dev.mangaflow.background.LocalImportInput as LocalImportSource
import dev.mangaflow.background.importLocal
import androidx.compose.runtime.DisposableEffect

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.ime

import androidx.compose.foundation.layout.windowInsetsPadding

import androidx.compose.foundation.layout.only

import androidx.compose.foundation.layout.asPaddingValues

import kotlinx.coroutines.IO

import dev.mangaflow.ui.platform.*

import dev.mangaflow.ui.motion.BackHandler

import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.ButtonDefaults
import dev.mangaflow.ui.motion.MotionBusyIndicator as CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import dev.mangaflow.ui.motion.MotionTextButton as TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.platform.*
import dev.mangaflow.platform.storage.applicationContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.data.Manga
import dev.mangaflow.typography.MangaFontScene
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.enhancement.DownloadedMangaReadChoice
import dev.mangaflow.enhancement.EnhancementCenter
import dev.mangaflow.enhancement.EnhancementContent
import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.enhancement.ReaderChapterEnhancementTask
import dev.mangaflow.enhancement.enhancementOutputScales
import dev.mangaflow.enhancement.offlineMangaContent
import dev.mangaflow.enhancement.ui.EnhancementCenterPanel
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.storage.BodySourceRegistry
import dev.mangaflow.storage.ChapterDownloadPostAction
import dev.mangaflow.storage.ChapterOfflineOwner
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadFailureReason
import dev.mangaflow.storage.DownloadCommandResult
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.ReviewedFolder
import dev.mangaflow.storage.DownloadQueueSnapshot
import dev.mangaflow.storage.localPdfImportSupported
import dev.mangaflow.storage.ChapterPreparationPhase
import dev.mangaflow.storage.ChapterPreparationState
import dev.mangaflow.storage.DownloadStore.Companion.LOCAL_SOURCE_URL
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Deferred

private enum class DownloadOrder(val label: String) {
    QUEUE("最近加入"), TITLE("按书名"), SIZE("原图占用"), RECENT("最近阅读"),
}

private enum class DownloadFilter(val label: String) {
    ALL("全部"), ACTIVE("未完成"), SAVED("已下载"), FAILED("失败"), PAUSED("已暂停");

    fun includes(status: DownloadStatus): Boolean = when (this) {
        ALL -> true
        ACTIVE -> status != DownloadStatus.COMPLETED
        SAVED -> status == DownloadStatus.COMPLETED
        FAILED -> status == DownloadStatus.FAILED
        PAUSED -> status == DownloadStatus.PAUSED
    }

    fun preparations(entries: List<ChapterPreparationState>) = when (this) {
        SAVED, PAUSED -> emptyList()
        FAILED -> entries.filter { it.phase == ChapterPreparationPhase.FAILED }
        else -> entries
    }
}

// Build once per search/removal scope. Switching tabs reuses the same ordered task snapshots.
// A paused local import still counts as paused, but must never become a resume target.
private class DownloadQueueGroups(private val entries: List<DownloadEntry>) {
    val active: List<DownloadEntry>
    val resumable: List<DownloadEntry>
    val failed: List<DownloadEntry>
    val completed: List<DownloadEntry>
    val pausedTasks: List<DownloadEntry>
    val savedBytes: Long
    private val storedBytes: Long
    private val failedBytes: Long

    init {
        val transfers = mutableListOf<DownloadEntry>()
        val paused = mutableListOf<DownloadEntry>()
        val failures = mutableListOf<DownloadEntry>()
        val saved = mutableListOf<DownloadEntry>()
        val held = mutableListOf<DownloadEntry>()
        var stored = 0L
        var completedSize = 0L
        var failedSize = 0L
        for (entry in entries) {
            stored += entry.downloadedBytes
            when (entry.status) {
                DownloadStatus.RUNNING, DownloadStatus.WAITING, DownloadStatus.QUEUED -> transfers.add(entry)
                DownloadStatus.PAUSED -> {
                    held.add(entry)
                    if (entry.manga.sourceUrl != LOCAL_SOURCE_URL) paused.add(entry)
                }
                DownloadStatus.FAILED -> {
                    failedSize += entry.downloadedBytes
                    failures.add(entry)
                }
                DownloadStatus.COMPLETED -> {
                    completedSize += entry.downloadedBytes
                    saved.add(entry)
                }
            }
        }
        storedBytes = stored
        savedBytes = completedSize
        failedBytes = failedSize
        active = transfers
        resumable = paused
        failed = failures
        completed = saved
        pausedTasks = held
    }

    // Mixing active, failed and paused groups would reorder the user's selection.
    private val unfinished by lazy(LazyThreadSafetyMode.NONE) {
        when (completed.size) {
            0 -> entries
            entries.size -> emptyList()
            else -> entries.filter { DownloadFilter.ACTIVE.includes(it.status) }
        }
    }

    // Saved originals only. In-flight bytes and filesystem metadata are not a space estimate.
    fun originalBytes(tab: DownloadFilter) = when (tab) {
        DownloadFilter.ALL -> storedBytes
        DownloadFilter.ACTIVE -> storedBytes - savedBytes
        DownloadFilter.SAVED -> savedBytes
        DownloadFilter.FAILED -> failedBytes
        DownloadFilter.PAUSED -> pausedTasks.sumOf(DownloadEntry::downloadedBytes)
    }

    fun forTab(tab: DownloadFilter) = when (tab) {
        DownloadFilter.ALL -> entries
        DownloadFilter.ACTIVE -> unfinished
        DownloadFilter.SAVED -> completed
        DownloadFilter.FAILED -> failed
        DownloadFilter.PAUSED -> pausedTasks
    }
}

// Freeze the work a menu can affect. A completed transfer may change the summary,
// but must never join an action that the user has already opened.
private class DownloadMenuTargets(
    val filter: DownloadFilter, val query: String,
    val pause: List<DownloadEntry>, val resume: List<DownloadEntry>,
    val retry: List<DownloadEntry>, val enhance: List<DownloadEntry>, val cleanup: List<DownloadEntry>,
)

private data class DownloadTargetScope(
    val targets: List<DownloadEntry>,
    val visibleFilter: DownloadFilter? = null,
    val completedOnly: Boolean = false,
) {
    fun includes(status: DownloadStatus): Boolean = if (completedOnly) status == DownloadStatus.COMPLETED
        else visibleFilter?.includes(status) != false
}

/** Byte updates keep a gesture alive. Replacing a task or changing its generation cancels it. */
internal data class DownloadRunIdentity(
    val id: String, val source: String, val manga: String, val chapter: String, val createdAt: Long, val generation: String,
) {
    constructor(entry: DownloadEntry) : this(entry.id, entry.manga.sourceId, entry.manga.id, entry.chapter.id,
        entry.createdAt, entry.progress.generation)

    fun matches(entry: DownloadEntry) = id == entry.id && source == entry.manga.sourceId &&
        manga == entry.manga.id && chapter == entry.chapter.id && createdAt == entry.createdAt &&
        generation == entry.progress.generation
}

@Composable
private fun DownloadRemovalSwipe(entries: List<DownloadEntry>, filter: DownloadFilter, owner: Any, enabled: Boolean,
    label: String, onRemove: (DownloadTargetScope) -> Unit, content: @Composable () -> Unit) {
    val runs = if (enabled) entries.map(::DownloadRunIdentity) else emptyList()
    key(owner, filter, enabled, runs) {
        val original = remember { if (enabled) DownloadTargetScope(entries.toList(), visibleFilter = filter) else null }
        SwipeToRemove(enabled = enabled, label = label, onRemove = { original?.let(onRemove) }, content = content)
    }
}

/** An inspector follows one chapter download through pauses and retries in its current filter. */
private data class DownloadInspection(
    val filter: DownloadFilter, val id: String, val mangaId: String, val sourceId: String, val chapterId: String, val createdAt: Long,
) {
    constructor(filter: DownloadFilter, entry: DownloadEntry) :
        this(filter, entry.id, entry.manga.id, entry.manga.sourceId, entry.chapter.id, entry.createdAt)

    fun matches(entry: DownloadEntry): Boolean = id == entry.id && mangaId == entry.manga.id &&
        sourceId == entry.manga.sourceId && chapterId == entry.chapter.id && createdAt == entry.createdAt &&
        filter.includes(entry.status)
}

private data class PendingDownloadedMangaRead(
    val inspection: DownloadInspection,
    val original: DownloadRunIdentity,
    val choice: DownloadedMangaReadChoice,
)

// Layout depends on membership/order/completion, never on page or byte progress.
private data class DownloadDirectoryEntry(
    val id: String, val mangaId: String, val group: String, val chapterIndex: Int, val status: DownloadStatus,
)

private data class DownloadChapterSearch(val mangaId: String, val sourceId: String, val query: String = "")

private val downloadChapterSearchSaver = listSaver<DownloadChapterSearch?, String>(
    save = { search -> search?.let { listOf(it.mangaId, it.sourceId, it.query) }.orEmpty() },
    restore = { fields -> fields.takeIf { it.size == 3 }?.let { DownloadChapterSearch(it[0], it[1], it[2]) } },
)

@Composable
private fun matchingDownloadChapters(entries: List<DownloadEntry>, query: String): List<DownloadEntry>? {
    if (query.isBlank()) return entries
    val chapters = remember(entries) { entries.map { it.chapter } }
    val matches = rememberMatchingChapters(chapters, query) ?: return null
    if (matches.size == entries.size) return entries
    return remember(entries, matches) {
        // Search preserves directory order. Map each hit to its own task, even for repeated chapter IDs.
        buildList(matches.size) {
            for (entry in entries) {
                if (size == matches.size) break
                if (entry.chapter == matches[size]) add(entry)
            }
        }
    }
}

@Composable
private fun DownloadChapterSearchStatus(matches: List<DownloadEntry>?, filter: DownloadFilter, modifier: Modifier = Modifier) {
    val label = when {
        matches == null -> "正在查找章节"
        matches.isNotEmpty() -> "匹配 ${matches.size} 话"
        filter == DownloadFilter.ALL -> "本书没有匹配的章节"
        else -> "“${filter.label}”中没有匹配的章节"
    }
    Text(mangaNumberText(label), modifier, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SelectChapterMatches(query: String, matches: List<DownloadEntry>?, enabled: Boolean,
    onSelect: (List<DownloadEntry>) -> Unit) {
    if (matches.isNullOrEmpty() || query.isBlank()) return
    val runs = remember(matches) { matches.map(::DownloadRunIdentity) }
    key(query, runs) {
        TextButton(enabled = enabled, onClick = { onSelect(matches) }, modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(Icons.Outlined.SelectAll, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("选择匹配项")
        }
    }
}

private fun chapterSearchEscape(enabled: Boolean, onEscape: () -> Unit): (KeyEvent) -> Boolean = { event ->
    if (enabled && event.key == Key.Escape && event.type == KeyEventType.KeyDown) {
        onEscape()
        true
    } else false
}

@Composable
private fun rememberDownloadBooks(
    retainedEntries: List<DownloadEntry>,
    matchingBooks: Set<String>,
    searching: Boolean,
): Map<DownloadFilter, Lazy<Map<String, List<String>>>> {
    val directory = remember(retainedEntries) {
        retainedEntries.map { DownloadDirectoryEntry(it.id, it.manga.id, it.chapter.group,
            it.chapter.index, it.status) }
    }
    val booksByFilter = remember(directory) {
        DownloadFilter.entries.associateWith { page ->
            // Opening the queue needs just one directory. Retain the others once visited.
            lazy(LazyThreadSafetyMode.NONE) {
                directory.asSequence().filter { entry -> page.includes(entry.status) }
                    .groupBy(DownloadDirectoryEntry::mangaId).mapValues { (_, chapters) ->
                        chapters.groupBy(DownloadDirectoryEntry::group).values.flatMap { group ->
                            group.sortedBy(DownloadDirectoryEntry::chapterIndex).map(DownloadDirectoryEntry::id)
                        }
                    }
            }
        }
    }
    // Filter the already sorted book directory instead of sorting every chapter on every keystroke.
    return remember(booksByFilter, matchingBooks, searching) {
        if (!searching) booksByFilter else booksByFilter.mapValues { (_, books) ->
            lazy(LazyThreadSafetyMode.NONE) { books.value.filterKeys { it in matchingBooks } }
        }
    }
}

// Sort the work index only. Each work retains the exact source groups and chapter order.
private fun orderDownloadBooks(
    source: Map<DownloadFilter, Lazy<Map<String, List<String>>>>,
    order: DownloadOrder, entries: Map<String, DownloadEntry>, history: Map<String, ReadingProgress>,
): Map<DownloadFilter, Lazy<Map<String, List<String>>>> {
    if (order == DownloadOrder.QUEUE) return source
    return source.mapValues { (_, directory) ->
        lazy(LazyThreadSafetyMode.NONE) {
            val works = directory.value
            val ids = when (order) {
                DownloadOrder.QUEUE -> works.keys
                DownloadOrder.TITLE -> works.keys.sortedWith(dev.mangaflow.storage.compareByNatural { id ->
                    entries[works.getValue(id).first()]?.manga?.title.orEmpty()
                })
                DownloadOrder.RECENT -> works.keys.sortedByDescending { history[it]?.updatedAt ?: 0L }
                DownloadOrder.SIZE -> {
                    val totals = works.mapValues { (_, chapters) -> chapters.sumOf { entries[it]?.downloadedBytes ?: 0L } }
                    works.keys.sortedByDescending { totals[it] }
                }
            }
            ids.associateWith { works.getValue(it) }
        }
    }
}

@Composable
private fun DownloadDirectoryHeading(
    works: Int, chapters: Int?, order: DownloadOrder, backdrop: HazeState,
    enabled: Boolean, onOrder: (DownloadOrder) -> Unit,
) {
    var expanded by remember(enabled) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(mangaNumberText(if (chapters != null) "$works 部 · $chapters 话" else "作品"),
            Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        if (works > 1) Box {
            TextButton(onClick = { expanded = !expanded }, enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
                Icon(Icons.Outlined.Tune, "作品排序", Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                MotionSwap(order, scaleContent = false) { Text(it.label) }
            }
            CompactGlassPopover(visible = expanded && enabled, backdrop = backdrop, maximumWidth = 196.dp,
                actionNavigation = true, onDismiss = { expanded = false }) {
                DownloadOrder.entries.forEach { choice ->
                    ActionMenuRow(ActionMenuEntry(choice.label, enabled = enabled, selected = order == choice) {
                        expanded = false
                        onOrder(choice)
                    })
                }
            }
        }
    }
}

@Composable
private fun DownloadSelectionActions(plan: DownloadTransferPlan?, backdrop: HazeState, expanded: Boolean,
    onOpen: (Boolean) -> Unit, enabled: Boolean,
    onCommand: (QueueCommand, List<DownloadEntry>, Boolean) -> Unit,
    onCheck: (List<DownloadEntry>) -> Unit, onEnhance: (List<DownloadEntry>) -> Unit) {
    val trigger = remember { FocusRequester() }
    var targets by remember { mutableStateOf<DownloadTransferPlan?>(null) }
    var present by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    val available = plan != null && (plan.pause.isNotEmpty() || plan.resume.isNotEmpty() ||
        plan.retry.isNotEmpty() || plan.saved.isNotEmpty())
    LaunchedEffect(available, expanded, present, restore) {
        if (expanded && !available) onOpen(false)
        if (!expanded && !present) targets = null
        if (restore && !expanded && !present) {
            if (enabled && available) trigger.requestFocus()
            restore = false
        }
    }
    Box {
        MotionIconButton(enabled = enabled && available, onClick = {
            if (!expanded) targets = plan
            onOpen(!expanded)
        },
            modifier = Modifier.size(48.dp).focusRequester(trigger), tooltip = "管理所选章节".takeUnless { expanded }) {
            Icon(Icons.Outlined.MoreHoriz, "管理所选章节", Modifier.size(21.dp))
        }
        if (expanded || present) {
            // Keep the targets from menu opening. Dispatch rechecks each captured run against the store.
            val captured = targets
            val actions = buildList {
                if (captured != null) {
                    if (captured.pause.isNotEmpty()) add(ActionMenuEntry("暂停 ${captured.pause.size} 话", icon = Icons.Outlined.Pause) {
                        onCommand(QueueCommand.PAUSE, captured.pause, false)
                    })
                    if (captured.resume.isNotEmpty()) add(ActionMenuEntry("继续 ${captured.resume.size} 话", icon = Icons.Outlined.PlayArrow) {
                        onCommand(QueueCommand.RESUME, captured.resume, false)
                    })
                    if (captured.retry.isNotEmpty()) {
                        add(ActionMenuEntry("重试 ${captured.retry.size} 话", icon = Icons.Outlined.Refresh) {
                            onCommand(QueueCommand.RETRY, captured.retry, false)
                        })
                        add(ActionMenuEntry("用当前线路重试 ${captured.retry.size} 话", icon = Icons.Outlined.Tune) {
                            onCommand(QueueCommand.RETRY, captured.retry, true)
                        })
                    }
                    if (captured.saved.isNotEmpty()) add(ActionMenuEntry("核对已下载的 ${captured.saved.size} 话",
                        icon = Icons.Outlined.CheckCircleOutline) { onCheck(captured.saved) })
                    if (captured.saved.isNotEmpty()) add(ActionMenuEntry("增强已下载的 ${captured.saved.size} 话",
                        icon = Icons.Outlined.AutoAwesome) { onEnhance(captured.saved) })
                }
            }
            AnchoredActionMenu(visible = expanded && enabled && available, actions = actions, backdrop = backdrop,
                onDismiss = { onOpen(false) }, onPresenceChange = { present = it },
                onKeyboardDismiss = { onOpen(false); restore = true })
        }
    }
}

@Composable
private fun DownloadSelectionStrip(selected: List<DownloadEntry>, entries: List<DownloadEntry>, inset: Dp,
    query: String?, enabled: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val total = entries.size
    val runs = remember(entries) { entries.map(::DownloadRunIdentity) }
    val all = total > 0 && selected.size == total
    val stored = remember(selected) { selected.sumOf(DownloadEntry::downloadedBytes) }
    Row(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(mangaNumberText("已选 ${selected.size} / $total 话"), style = MaterialTheme.typography.titleSmall)
            val detail = listOfNotNull(query?.let { "匹配「$it」" },
                if (stored > 0L) "原图 ${downloadBytes(stored)}" else null).joinToString(" · ")
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        key(all, query, runs) { TextButton(onClick = onToggle, enabled = enabled && total > 0, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(if (all) Icons.Outlined.Close else Icons.Outlined.SelectAll, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (all) "取消全选" else "全选")
        } }
    }
}

@Composable
private fun DownloadWorkSearch(
    query: String,
    onChange: (String) -> Unit,
    onFocused: (Boolean) -> Unit,
    focusRequest: Int,
    enabled: Boolean,
    inset: Dp,
    label: String,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(focusRequest) {
        // Recreating an Android results page is not a new request to edit the query.
        if (platformKind == PlatformKind.ANDROID && focusRequest == 0) return@LaunchedEffect
        withFrameNanos { }
        if (enabled) focus.requestFocus()
    }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 6.dp)) {
        // Reserve the count independently of its contents, including the first keystroke.
        val stacked = maxWidth < 448.dp * scale
        val result: @Composable () -> Unit = {
            Text(mangaNumberText(label), style = MaterialTheme.typography.labelMedium,
                maxLines = if (stacked) 2 else 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CatalogueKeywordField(query, onChange, "书名、作者、来源或拼音",
                    enabled = enabled, modifier = Modifier.weight(1f, fill = false).widthIn(max = 520.dp)
                        .heightIn(min = 48.dp).focusRequester(focus).onFocusChanged { onFocused(it.hasFocus) }.focusGroup())
                if (!stacked) Box(Modifier.width(184.dp * scale)) { result() }
            }
            if (stacked) result()
        }
    }
}

/** Subscribe inside a visible row. Outgoing tabs must never borrow progress from a replacement. */
@Composable
private fun liveDownload(entry: DownloadEntry, queue: State<DownloadQueueSnapshot>): DownloadEntry {
    if (!entry.observesTransfer()) return entry
    val live by remember(entry, queue) {
        derivedStateOf(structuralEqualityPolicy()) { queue.value.progressFor(entry) }
    }
    return live
}

private fun DownloadEntry.observesTransfer() = status == DownloadStatus.RUNNING ||
    status == DownloadStatus.QUEUED || status == DownloadStatus.WAITING

@Composable
private fun liveWork(entries: List<DownloadEntry>, queue: State<DownloadQueueSnapshot>): List<DownloadEntry> {
    val positions = remember(entries) { entries.indices.filter { entries[it].observesTransfer() } }
    if (positions.isEmpty()) return entries
    // A sibling work can publish many samples without changing this work's active rows.
    val samples by remember(entries, queue) {
        derivedStateOf(structuralEqualityPolicy()) {
            val frame = queue.value
            positions.map { frame.progressFor(entries[it]) }
        }
    }
    val current = samples
    if (positions.size == entries.size) return current
    return remember(entries, current) {
        entries.toMutableList().apply {
            positions.forEachIndexed { sample, position -> this[position] = current[sample] }
        }
    }
}

private data class PendingLocalImport(
    val source: LocalImportSource,
    val mangaTitle: String,
    val chapterTitle: String,
    val repair: DownloadEntry? = null,
    val owner: Any = Any(),
)

@Composable
fun DownloadsScreen(
    store: DownloadStore,
    repository: MangaRepository,
    onRead: (DownloadEntry) -> Unit,
    onRetry: (DownloadEntry) -> Unit,
    onRetryUsingLatestRoute: (DownloadEntry) -> Unit,
    backdrop: HazeState,
    navigation: @Composable () -> Unit,
    toolbar: @Composable (@Composable () -> Unit) -> Unit,
    active: Boolean = true,
    adultProfile: Boolean = false,
    refreshingIds: Set<String> = emptySet(),
    history: List<ReadingProgress> = emptyList(),
    wallpaper: @Composable () -> Unit = {},
    backgroundInParent: Boolean = false,
    excludedSourceIds: Set<String> = emptySet(),
    onDetails: ((Manga) -> Unit)? = null,
    includedSourceIds: Set<String>? = null,
    preparations: List<ChapterPreparationState> = emptyList(),
    onCancelPreparation: (String, Long) -> Unit = { _, _ -> },
    onRetryPreparation: (String, Long) -> Unit = { _, _ -> },
    onRetryPreparationUsingLatestRoute: (String, Long) -> Unit,
    onRefreshForQueue: ((DownloadEntry, Boolean) -> Deferred<DownloadCommandResult>)? = null,
    onRetryForQueue: ((DownloadEntry, Boolean) -> Deferred<DownloadCommandResult>)? = null,
    findRequest: Int = 0,
    onReadWithChoice: ((DownloadEntry, DownloadedMangaReadChoice) -> Unit)? = null,
    offlineSourceRegistry: BodySourceRegistry? = null,
) {
    fun sourceIncluded(sourceId: String): Boolean =
        (includedSourceIds == null || sourceId in includedSourceIds) && sourceId !in excludedSourceIds
    val localImportAllowed = sourceIncluded("local")
    val currentImportAllowed by rememberUpdatedState(localImportAllowed)
    val desktop = platformKind == PlatformKind.DESKTOP
    val context = LocalContext.current
    val enhancementCenter = remember(context) { EnhancementCenter.get(context) }
    val enhancementContent = if (adultProfile) EnhancementContent.ADULT_MANGA else EnhancementContent.MANGA
    val allEnhancementTasks by enhancementCenter.chapters.state.collectAsStateWithLifecycle()
    val enhancementTasks = remember(allEnhancementTasks, enhancementContent) {
        indexDownloadEnhancements(allEnhancementTasks, enhancementContent)
    }
    val queue = store.queue.collectAsStateWithLifecycle()
    val entries by remember(queue) { derivedStateOf(referentialEqualityPolicy()) { queue.value.directory } }
    val restoringQueue by store.loading.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val operations = remember(context) { ApplicationOperations.get(context) }
    val operationStates by operations.state.collectAsStateWithLifecycle()
    val importOperation = remember(operationStates) { operations.find(UserOperationKeys.LOCAL_IMPORT) }
    val haptics = dev.mangaflow.ui.motion.rememberFeelFeedback()
    val snackbar = remember { SnackbarHostState() }
    var filter by rememberSaveable { mutableStateOf(DownloadFilter.ALL) }
    // A retained tab/menu callback cannot act after leaving this page or changing content ownership.
    val downloadScope = remember(store, adultProfile, includedSourceIds, excludedSourceIds, active) { Any() }
    // An external Android picker may temporarily deactivate this screen. Only a change
    // of library or profile invalidates the file choice, not resuming this same screen.
    val importScope = remember(store, adultProfile, includedSourceIds, excludedSourceIds) { Any() }
    var chapterFieldFocused by remember(downloadScope) { mutableStateOf(false) }
    var workFieldFocused by remember(downloadScope) { mutableStateOf(false) }
    var workFocusRequest by remember(downloadScope) { mutableIntStateOf(0) }
    val android = platformKind == PlatformKind.ANDROID
    // The root saves this download screen per profile. Also separate changes to its source scope.
    val (workSearchVisibility, workSearchKeyword) = key(store, adultProfile, includedSourceIds, excludedSourceIds) {
        if (android) {
            rememberSaveable { mutableStateOf(false) } to rememberSaveable { mutableStateOf("") }
        } else {
            remember { mutableStateOf(false) } to remember { mutableStateOf("") }
        }
    }
    var workSearchOpen by workSearchVisibility
    var workQuery by workSearchKeyword
    val renderedWorkQuery = workQuery
    val renderedFilter = filter
    val currentDownloadScope by rememberUpdatedState(downloadScope)
    var inspection by remember(downloadScope) { mutableStateOf<DownloadInspection?>(null) }
    var pendingDownloadedRead by remember(downloadScope) { mutableStateOf<PendingDownloadedMangaRead?>(null) }
    var qualityReturn by remember(downloadScope) { mutableStateOf<DownloadInspection?>(null) }
    var removingRuns by remember(store) { mutableStateOf<Set<DownloadRunIdentity>>(emptySet()) }
    fun isRemoving(entry: DownloadEntry) = removingRuns.isNotEmpty() && DownloadRunIdentity(entry) in removingRuns
    var pendingDeletion by remember(store, adultProfile, includedSourceIds, excludedSourceIds) {
        mutableStateOf<DownloadTargetScope?>(null)
    }
    var managing by rememberSaveable { mutableStateOf(false) }
    // Retain the identity the user selected, not a reusable chapter row ID.
    var selectedTasks by remember(store, adultProfile, includedSourceIds, excludedSourceIds) {
        mutableStateOf<Map<String, DownloadRunIdentity>>(emptyMap())
    }
    var expandedBooks by rememberSaveable { mutableStateOf(listOf<String>()) }
    val inlineSearchState = if (android) key(store, adultProfile, includedSourceIds, excludedSourceIds, filter) {
        rememberSaveable(stateSaver = downloadChapterSearchSaver) { mutableStateOf<DownloadChapterSearch?>(null) }
    } else remember(downloadScope, filter) { mutableStateOf<DownloadChapterSearch?>(null) }
    var inlineSearch by inlineSearchState
    val inlineSearchWork = inlineSearch?.mangaId
    val inlineQuery = inlineSearch?.query.orEmpty()
    var inlineFocusRequest by rememberSaveable { mutableIntStateOf(0) }
    // The counter stays unique across returns, but only an explicit edit in this visit may focus the field.
    var androidInlineFocusRequest by remember(downloadScope, filter) { mutableIntStateOf(0) }
    fun requestInlineFocus() {
        inlineFocusRequest++
        if (android) androidInlineFocusRequest = inlineFocusRequest
    }
    fun clearInlineSearch() {
        inlineSearch = null
        androidInlineFocusRequest = 0
    }
    var desktopFindRequest by rememberSaveable { mutableIntStateOf(0) }
    var desktopFindTarget by remember(downloadScope, filter) { mutableStateOf<String?>(null) }
    val chapterPositions = key(store, adultProfile, includedSourceIds, excludedSourceIds) { rememberSaveableStateHolder() }
    val keyboard = LocalSoftwareKeyboardController.current
    var showImportSources by remember(downloadScope) { mutableStateOf(false) }
    var originalChapter by remember(importScope) { mutableStateOf<DownloadEntry?>(null) }
    fun openImport(original: DownloadEntry? = null) {
        originalChapter = original
        showImportSources = true
    }
    var showQueueActions by remember { mutableStateOf(false) }
    var queueActionsPresent by remember { mutableStateOf(false) }
    var pendingNetworkSettings by remember { mutableStateOf(false) }
    var showNetworkSettings by remember { mutableStateOf(false) }
    var pendingParallelSettings by remember(downloadScope) { mutableStateOf(false) }
    var showParallelSettings by remember(downloadScope) { mutableStateOf(false) }
    var showEnhancement by remember(downloadScope) { mutableStateOf(false) }
    var pendingEnhancement by remember(downloadScope) { mutableStateOf(false) }
    var filterMenuExpanded by remember { mutableStateOf(false) }
    val filterChoices = remember { listOf(
        GlassTabChoice(DownloadFilter.ALL.label, Icons.Outlined.Inventory2),
        GlassTabChoice(DownloadFilter.ACTIVE.label, Icons.Outlined.Downloading),
        GlassTabChoice(DownloadFilter.SAVED.label, Icons.Outlined.CheckCircleOutline),
        GlassTabChoice(DownloadFilter.FAILED.label, Icons.Outlined.ErrorOutline),
        GlassTabChoice(DownloadFilter.PAUSED.label, Icons.Outlined.Pause),
    ) }
    val preferredFilterWidth = morphGlassTabWidth(filterChoices)
    var pendingImport by remember(importScope) { mutableStateOf<PendingLocalImport?>(null) }
    DisposableEffect(importScope) {
        onDispose {
            // Read the actual delegated state: acceptance clears it before navigation/disposal.
            pendingImport?.source?.documents()?.let(::releasePickedDocuments)
        }
    }
    val importBusy = importOperation?.active == true
    var importError by remember { mutableStateOf<String?>(null) }
    val allScroll = rememberLazyListState()
    val activeScroll = rememberLazyListState()
    val savedScroll = rememberLazyListState()
    val failedScroll = rememberLazyListState()
    val pausedScroll = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val contentInsets = screenFitContentInsets().asPaddingValues()
    val topInset = contentInsets.calculateTopPadding()
    val bottomInset = contentInsets.calculateBottomPadding()
    var headerHeightPx by remember(density, topInset) { mutableIntStateOf(with(density) { (48.dp + topInset).roundToPx() }) }
    val contentTopPadding = with(density) { headerHeightPx.toDp() } + HeaderContentGap
    val foreground = colors.onSurface
    val secondary = colors.onSurfaceVariant
    val visibleEntries = remember(entries, includedSourceIds, excludedSourceIds) {
        entries.filter { sourceIncluded(it.manga.sourceId) }
    }
    val scopedPreparations = remember(preparations, includedSourceIds, excludedSourceIds) {
        preparations.filter { sourceIncluded(it.manga.sourceId) }
    }
    val retainedEntries = remember(visibleEntries, removingRuns) {
        if (removingRuns.isEmpty()) visibleEntries else visibleEntries.filterNot(::isRemoving)
    }
    val terms = remember(workQuery) { readingTerms(workQuery) }
    val searching = terms.isNotEmpty()
    val searchableWorks = remember(retainedEntries, scopedPreparations, searching) {
        if (!searching) emptyList() else (retainedEntries.asSequence().map { it.manga } +
            scopedPreparations.asSequence().map { it.manga }).distinctBy(Manga::id).toList()
    }
    // Reuse the bookshelf index for aliases, punctuation and pinyin initials. An obsolete
    // result must never remain a valid destination for a queue action while typing.
    val workMatches = rememberReadingMatches(searchableWorks, terms, keepPrevious = false) { manga ->
        manga.readingSearchText(if (manga.sourceUrl == LOCAL_SOURCE_URL) "本地导入" else "")
    }
    val matchingBooks = remember(workMatches) { workMatches?.mapTo(mutableSetOf(), Manga::id).orEmpty() }
    val indexing = workMatches == null
    val loading = restoringQueue || indexing
    val showLoading = rememberDelayedBusy(loading)
    val visiblePreparations = remember(scopedPreparations, matchingBooks, searching) {
        if (!searching) scopedPreparations else scopedPreparations.filter { it.manga.id in matchingBooks }
    }
    val manageableEntries = remember(retainedEntries, matchingBooks, searching) {
        if (!searching) retainedEntries else retainedEntries.filter { it.manga.id in matchingBooks }
    }
    val groups = remember(manageableEntries) { DownloadQueueGroups(manageableEntries) }
    val currentEntries = groups.forTab(filter)
    // The outgoing tab keeps its own result position. Clearing a query restores the original scroll.
    val results = if (searching) key(store, adultProfile, includedSourceIds, excludedSourceIds, terms) {
        DownloadFilter.entries.associateWith { page -> key(page) { rememberLazyListState() } }
    } else emptyMap()
    fun scrollFor(page: DownloadFilter) = results[page] ?: when (page) {
        DownloadFilter.ALL -> allScroll
        DownloadFilter.ACTIVE -> activeScroll
        DownloadFilter.SAVED -> savedScroll
        DownloadFilter.FAILED -> failedScroll
        DownloadFilter.PAUSED -> pausedScroll
    }
    fun matchesSelection(expected: DownloadEntry, current: DownloadEntry): Boolean =
        sameDownloadTask(expected, current) && expected.progress.generation == current.progress.generation

    val entriesById = remember(visibleEntries) { visibleEntries.associateBy(DownloadEntry::id) }
    val selection = selectedTasks
    val selectedEntries = remember(currentEntries, selection) {
        if (selection.isEmpty()) emptyList() else currentEntries.filter { current ->
            selection[current.id]?.matches(current) == true
        }
    }
    val selectedIds = remember(selectedEntries, selection) {
        if (selectedEntries.size == selection.size) selection.keys else selectedEntries.mapTo(mutableSetOf(), DownloadEntry::id)
    }
    if (!loading && selectedIds.size != selection.size) SideEffect {
        // A task that left the filter must stay deselected even if it reappears after a retry.
        if (selectedTasks === selection) selectedTasks = selection.filterKeys { it in selectedIds }
    }
    fun selectTasks(entries: List<DownloadEntry>) {
        selectedTasks = entries.associateBy(DownloadEntry::id, ::DownloadRunIdentity)
    }
    fun resolveLiveTargets(request: DownloadTargetScope): List<DownloadEntry> {
        if (!active || currentDownloadScope !== downloadScope || request.visibleFilter?.let { it != filter } == true) return emptyList()
        val live = store.queue.value
        return request.targets.mapNotNull { expected ->
            live.find(expected.id)?.takeIf {
                matchesSelection(expected, it) && sourceIncluded(it.manga.sourceId) && !isRemoving(it) &&
                    request.includes(it.status) && (!searching || it.manga.id in matchingBooks)
            }
        }
    }
    val historyById = remember(history, includedSourceIds, excludedSourceIds) {
        buildMap<String, ReadingProgress> {
            for (item in history) {
                if (!sourceIncluded(item.manga.sourceId)) continue
                val previous = get(item.manga.id)
                if (previous == null || item.updatedAt > previous.updatedAt) put(item.manga.id, item)
            }
        }
    }
    var bookOrder by key(store, adultProfile, includedSourceIds, excludedSourceIds) {
        rememberSaveable { mutableStateOf(DownloadOrder.QUEUE) }
    }
    val originalBooks = rememberDownloadBooks(retainedEntries, matchingBooks, searching)
    val orderedBooks = remember(originalBooks, bookOrder, entriesById, historyById) {
        orderDownloadBooks(originalBooks, bookOrder, entriesById, historyById)
    }
    val offlineHistory = remember(groups.completed, historyById) {
        offlineResumePoints(groups.completed, historyById)
    }
    val shownInspection = inspection
    val inspectedTask = shownInspection?.takeIf { active && !managing && it.filter == filter }
        ?.let { target -> entriesById[target.id]?.takeIf { !isRemoving(it) && target.matches(it) } }
    var repairRun by remember(downloadScope, shownInspection) { mutableStateOf<DownloadRunIdentity?>(null) }

    fun resolveInspection(target: DownloadInspection): DownloadEntry? {
        if (!active || currentDownloadScope !== downloadScope || managing || target.filter != filter) return null
        // Resolve at the click, not from an outgoing tab or the detail row's previous composition.
        return store.queue.value.find(target.id)?.takeIf {
            !isRemoving(it) && target.matches(it) && sourceIncluded(it.manga.sourceId)
        }
    }

    fun clearInspection() {
        inspection = null
        pendingDownloadedRead = null
        if (qualityReturn != null) {
            qualityReturn = null
            pendingEnhancement = false
        }
    }

    fun editWorkQuery(value: String) {
        if (workQuery == value) return
        clearInspection()
        selectedTasks = emptyMap()
        pendingDeletion = null
        clearInlineSearch()
        workQuery = value
    }

    fun closeWorkSearch() {
        if (workFieldFocused) keyboard?.hide()
        workFieldFocused = false
        editWorkQuery("")
        workSearchOpen = false
    }

    fun selectFilter(next: DownloadFilter) {
        if (filter == next) return
        clearInspection()
        // Bulk actions belong to the visible filter, regardless of which UI opened it.
        selectedTasks = emptyMap()
        pendingDeletion = null
        if (android) clearInlineSearch()
        filter = next
    }

    fun inspectDownload(entry: DownloadEntry, shownFilter: DownloadFilter, selectWork: Boolean) {
        val target = DownloadInspection(shownFilter, entry)
        val current = resolveInspection(target) ?: return
        if (!matchesSelection(entry, current)) return
        if (desktop && selectWork) expandedBooks = listOf(target.mangaId)
        pendingDownloadedRead = null
        inspection = target
    }
    // The file checker can leave composition as soon as the manifest changes. Follow the
    // published run here, before dropping a detail that just left the Saved filter.
    val repair = repairRun
    val repaired = repair?.let { run -> entriesById[run.id]?.takeIf {
        run.matches(it) && it.status == DownloadStatus.FAILED && !isRemoving(it)
    } }
    LaunchedEffect(shownInspection, inspectedTask != null, repair, repaired) {
        if (shownInspection == null || inspection !== shownInspection || currentDownloadScope !== downloadScope) return@LaunchedEffect
        if (repair != null && repaired != null && repairRun === repair && !managing && filter == shownInspection.filter) {
            val live = store.queue.value.find(repair.id)
            if (live != null && repair.matches(live) && live.status == DownloadStatus.FAILED) {
                selectFilter(DownloadFilter.FAILED)
                inspectDownload(live, DownloadFilter.FAILED, selectWork = desktop)
                return@LaunchedEffect
            }
        }
        if (inspectedTask == null) inspection = null
    }
    val motion = LocalMotionEnabled.current
    val activeEntries = if (filter.includes(DownloadStatus.RUNNING)) groups.active else emptyList()
    val pausableEntries = remember(activeEntries, refreshingIds) {
        if (refreshingIds.isEmpty()) activeEntries else activeEntries.filterNot { it.id in refreshingIds }
    }
    val pausedEntries = remember(filter, groups, refreshingIds) {
        when {
            !filter.includes(DownloadStatus.PAUSED) -> emptyList()
            refreshingIds.isEmpty() -> groups.resumable
            else -> groups.resumable.filterNot { it.id in refreshingIds }
        }
    }
    val failedEntries = if (filter.includes(DownloadStatus.FAILED)) groups.failed else emptyList()
    val retryableEntries = remember(failedEntries, refreshingIds) {
        failedEntries.filter { it.manga.sourceUrl != LOCAL_SOURCE_URL && it.id !in refreshingIds }
    }
    val completedEntries = groups.completed
    val canManageSaved = filter.includes(DownloadStatus.COMPLETED) && completedEntries.isNotEmpty()
    val cleanupCandidates = remember(canManageSaved, showQueueActions, completedEntries, historyById, enhancementTasks) {
        if (!canManageSaved || !showQueueActions) emptyList() else completedEntries.filter { task ->
            val recent = historyById[task.manga.id]
            task.manga.sourceUrl != LOCAL_SOURCE_URL && task.manga.sourceId != "local" &&
                recent?.chapterId != task.chapter.id && task.downloadedBytes > 0L &&
                task.totalPages > 0 && task.completedPages == task.totalPages &&
                task.postAction !is ChapterDownloadPostAction.Enhance && chapterEnhancementFor(task, enhancementTasks) == null
        }
    }
    val menuTargets = remember(downloadScope, showQueueActions) {
        if (!showQueueActions) null else DownloadMenuTargets(renderedFilter, renderedWorkQuery,
            pausableEntries, pausedEntries, retryableEntries, if (canManageSaved) completedEntries else emptyList(),
            cleanupCandidates)
    }
    val currentMenu by rememberUpdatedState(menuTargets)
    fun acceptMenu(menu: DownloadMenuTargets): Boolean {
        if (!active || currentDownloadScope !== downloadScope || !showQueueActions || currentMenu !== menu) return false
        showQueueActions = false
        if (menu.query == workQuery && menu.filter == filter && !loading) return true
        scope.launch { snackbar.showSnackbar("下载列表已变化，请重新打开菜单") }
        return false
    }
    val selectedPlan = remember(selectedEntries, refreshingIds) {
        if (selectedEntries.isEmpty()) null else DownloadTransferPlan(selectedEntries, refreshingIds)
    }
    var batchCheck by remember(downloadScope, filter, workQuery) { mutableStateOf<DownloadBatchCheck?>(null) }
    fun checkDownloads(captured: List<DownloadEntry>) {
        if (batchCheck != null || captured.isEmpty() || !active || currentDownloadScope !== downloadScope ||
            filter != renderedFilter || workQuery != renderedWorkQuery) return
        val valid = resolveLiveTargets(DownloadTargetScope(captured, renderedFilter, completedOnly = true))
        if (valid.size != captured.size) {
            scope.launch { snackbar.showSnackbar("下载任务已变化，请重新选择") }
            return
        }
        batchCheck = DownloadBatchCheck(valid.distinctBy { it.id })
    }
    var selectedMenu by remember(downloadScope, managing, filter, selection) { mutableStateOf(false) }
    var queueRequest by remember(downloadScope) { mutableStateOf<DownloadQueueRequest?>(null) }
    fun dispatchQueue(command: QueueCommand, candidates: List<DownloadEntry>, useLatestRoute: Boolean = false) {
        if (!active || currentDownloadScope !== downloadScope || filter != renderedFilter ||
            workQuery != renderedWorkQuery || loading) return
        val requested = candidates.asSequence().filter { sourceIncluded(it.manga.sourceId) }
            .distinctBy(DownloadEntry::id).toList()
        if (requested.isEmpty()) return
        val latest = store.queue.value
        val targets = requested.mapNotNull { original ->
            latest.find(original.id)?.takeIf { current ->
                matchesSelection(original, current) && sourceIncluded(current.manga.sourceId) && !isRemoving(current) &&
                    filter.includes(current.status) && (!searching || current.manga.id in matchingBooks) &&
                    current.id !in refreshingIds && when (command) {
                        QueueCommand.PAUSE -> current.status == DownloadStatus.RUNNING || current.status == DownloadStatus.QUEUED ||
                            current.status == DownloadStatus.WAITING
                        QueueCommand.RESUME -> current.status == DownloadStatus.PAUSED && current.manga.sourceUrl != LOCAL_SOURCE_URL
                        QueueCommand.RETRY -> current.manga.sourceUrl != LOCAL_SOURCE_URL &&
                            current.status != DownloadStatus.PAUSED && current.status != DownloadStatus.COMPLETED &&
                            (current.needsSourceRefresh || current.status == DownloadStatus.FAILED)
                    }
            }
        }
        val commands = mutableMapOf<String, Deferred<DownloadCommandResult>>()
        targets.forEach { target ->
            val workId = target.progress.workId.takeIf { it.isNotBlank() }
            when {
                command == QueueCommand.PAUSE -> commands[target.id] = store.pauseCommand(target.id, workId, target)
                target.needsSourceRefresh && onRefreshForQueue != null -> commands[target.id] = onRefreshForQueue(target, useLatestRoute)
                !target.needsSourceRefresh && onRetryForQueue != null -> commands[target.id] = onRetryForQueue(target, useLatestRoute)
                useLatestRoute -> onRetryUsingLatestRoute(target)
                else -> onRetry(target)
            }
        }
        queueRequest = DownloadQueueRequest(command, targets, scopedPreparations, requested.size - targets.size, commands, useLatestRoute)
    }
    fun retrySelection(group: List<DownloadEntry>, useLatestRoute: Boolean = false) {
        val command = if (group.all { it.status == DownloadStatus.PAUSED }) QueueCommand.RESUME else QueueCommand.RETRY
        dispatchQueue(command, group, useLatestRoute)
    }

    var availableBytes by remember(store) { mutableStateOf<Long?>(null) }
    var spaceReadFailed by remember(store) { mutableStateOf(false) }
    var storageRefresh by remember(store) { mutableIntStateOf(0) }
    LaunchedEffect(showQueueActions, active, store, storageRefresh) {
        if (showQueueActions && active) {
            availableBytes = null
            spaceReadFailed = false
            try { availableBytes = withContext(Dispatchers.IO) { store.availableStorageBytes() } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { spaceReadFailed = true }
        }
    }
    LaunchedEffect(downloadScope) {
        showQueueActions = false
        filterMenuExpanded = false
        showNetworkSettings = false
        showImportSources = false
        if (!localImportAllowed) {
            pendingImport?.source?.documents()?.let(::releasePickedDocuments)
            pendingImport = null
            importError = null
        }
        // A confirmation from a hidden page must be explicitly opened again.
        if (!active) pendingDeletion = null
        // An exiting menu cannot open a new window after its owning page/scope changes.
        pendingNetworkSettings = false
        pendingEnhancement = false
        showEnhancement = false
    }
    LaunchedEffect(active, pendingNetworkSettings, queueActionsPresent, showQueueActions) {
        if (pendingNetworkSettings && !queueActionsPresent && !showQueueActions) {
            pendingNetworkSettings = false
            if (active) showNetworkSettings = true
        }
    }
    LaunchedEffect(downloadScope, pendingParallelSettings, queueActionsPresent, showQueueActions) {
        if (pendingParallelSettings && !queueActionsPresent && !showQueueActions) {
            pendingParallelSettings = false
            if (active && currentDownloadScope === downloadScope) showParallelSettings = true
        }
    }
    LaunchedEffect(active, pendingEnhancement, queueActionsPresent, showQueueActions, qualityReturn) {
        if (pendingEnhancement && qualityReturn == null &&
            !queueActionsPresent && !showQueueActions) {
            pendingEnhancement = false
            if (active) showEnhancement = true
        }
    }

    fun openQuality(entry: DownloadEntry? = null, inPane: Boolean = false) {
        if (!active || currentDownloadScope !== downloadScope) return
        qualityReturn = entry?.let { selected ->
            inspection?.takeIf { it.matches(selected) && resolveInspection(it) != null } ?: return
        }
        inspection = null
        // The inline surface has no exit window. The narrow/modal path still waits for its own close.
        pendingEnhancement = !inPane
        if (inPane) showEnhancement = true
        showQueueActions = false
    }
    fun enhanceChapters(chapters: List<DownloadEntry>, openSettings: () -> Unit = { openQuality() }) {
        val complete = chapters.filter { it.status == DownloadStatus.COMPLETED }
        if (complete.isEmpty()) return
        val policy = enhancementCenter.settings.policy(enhancementContent)
        if (policy.tier == QualityTier.ORIGINAL) {
            openSettings()
            scope.launch { snackbar.showSnackbar("先选择增强档位，再建立整章任务") }
            return
        }
        var queued = 0
        var failure: String? = null
        complete.forEach { entry ->
            runCatching { enhancementCenter.chapters.enqueue(entry, enhancementContent, policy) }
                .onSuccess { queued++ }.onFailure { failure = it.message }
        }
        showQueueActions = false
        scope.launch { snackbar.showSnackbar(if (failure == null) "已加入 $queued 话增强任务"
            else "已加入 $queued 话；${failure}") }
    }

    fun availablePreparedRead(entry: DownloadEntry, task: ReaderChapterEnhancementTask?,
        offlineContent: EnhancementContent?): DownloadedMangaReadChoice.Prepared? {
        if (offlineContent != enhancementContent) return null
        val known = task?.takeIf { it.content == enhancementContent && it.completedPages > 0 } ?: return null
        val owner = known.offlineOwner?.takeIf { it.matches(entry) } ?: return null
        if (owner.receipt != null && (entry.postAction as? ChapterDownloadPostAction.Enhance)?.acceptedGeneration != owner.generation)
            return null
        return DownloadedMangaReadChoice.Prepared(known)
    }

    fun openDownloadRead(request: PendingDownloadedMangaRead) {
        val current = resolveInspection(request.inspection)?.takeIf {
            request.original == DownloadRunIdentity(it) && it.status == DownloadStatus.COMPLETED &&
                it.totalPages > 0 && it.completedPages == it.totalPages
        } ?: run {
            if (active && currentDownloadScope === downloadScope && request.inspection.filter == filter)
                scope.launch { snackbar.showSnackbar("这份下载已变化，请重新打开章节") }
            return
        }
        val choice = when (val requested = request.choice) {
            DownloadedMangaReadChoice.Original -> requested
            is DownloadedMangaReadChoice.Prepared -> {
                val live = enhancementCenter.chapters.state.value.firstOrNull {
                    it.id == requested.task.id && it.generation == requested.task.generation
                }
                val currentContent = offlineSourceRegistry?.entries?.value?.let { offlineMangaContent(current, it) }
                availablePreparedRead(current, live, currentContent) ?: run {
                    scope.launch { snackbar.showSnackbar("增强记录已变化，请重新选择阅读方式") }
                    return
                }
            }
        }
        onReadWithChoice?.invoke(current, choice)
    }

    val renderTaskDetails: @Composable (DownloadEntry?, Boolean) -> Unit = { captured, inPane ->
        val entry = captured?.let { liveDownload(it, queue) }
        val selection = shownInspection?.takeIf { entry != null && it.matches(entry) }
        val enhancement = entry?.let { chapterEnhancementFor(it, enhancementTasks) }
        val preparedRead = if (entry == null || onReadWithChoice == null || !android && !desktop) null else {
            val registry = offlineSourceRegistry?.entries?.collectAsStateWithLifecycle()?.value
            val content = registry?.let { offlineMangaContent(entry, it) }
            if (content != enhancementContent) null else allEnhancementTasks.firstNotNullOfOrNull {
                availablePreparedRead(entry, it, content)
            }
        }
        val handoffOwner = entry?.let {
            (it.postAction as? ChapterDownloadPostAction.Enhance)?.let { action ->
                ChapterOfflineOwner(it.id, it.progress.generation, action.receipt)
            }
        }
        val problem = if (handoffOwner == null) null else {
            val problems by enhancementCenter.chapters.handoffProblems.collectAsStateWithLifecycle()
            problems[handoffOwner]
        }
        val handoffBusy = if (handoffOwner == null) false else {
            val inFlight by enhancementCenter.chapters.handoffInFlight.collectAsStateWithLifecycle()
            handoffOwner in inFlight
        }
        fun currentTarget(shown: DownloadEntry): DownloadEntry? {
            return selection?.takeIf { inspection === it && it.matches(shown) }
                ?.let(::resolveInspection)?.takeIf { matchesSelection(shown, it) && it.status == shown.status }
        }
        fun matchesEnhancement(download: DownloadEntry, expected: ReaderChapterEnhancementTask?): Boolean {
            val current = chapterEnhancementFor(download,
                indexDownloadEnhancements(enhancementCenter.chapters.state.value, enhancementContent))
            if (expected == null || current == null) return current == null && expected == null
            return current.id == expected.id && current.generation == expected.generation && current.phase == expected.phase
        }
        fun changeEnhancement(expected: ReaderChapterEnhancementTask, change: (String) -> Unit) {
            val download = entry?.let(::currentTarget) ?: return
            if (matchesEnhancement(download, expected)) change(expected.id)
        }
        fun offlineTarget(shown: DownloadEntry, expected: ReaderChapterEnhancementTask?): DownloadEntry? =
            currentTarget(shown)?.takeIf { it.status == DownloadStatus.COMPLETED && matchesEnhancement(it, expected) }

        fun queueOffline(download: DownloadEntry, policy: EnhancementPolicy): String? {
            val liveInventory = enhancementCenter.inventory.value
            if (policy.cacheMiB == 0 || policy.tier == QualityTier.ORIGINAL ||
                policy.scale !in enhancementOutputScales(enhancementContent, policy, liveInventory))
                return "当前画质或缓存预算不可用，请核对本次设置"
            val result = runCatching { enhancementCenter.chapters.enqueueManualOfflineChoice(download, enhancementContent, policy) }
            val failure = result.exceptionOrNull()
            if (failure != null) return failure.message ?: "无法建立本章离线增强任务"
            scope.launch { snackbar.showSnackbar("本章离线增强任务已受理") }
            return null
        }

        DownloadTaskDetails(
            entry = entry, active = active, refreshing = entry?.let { it.id in refreshingIds } == true,
            backdrop = backdrop, inPane = inPane,
            onDismiss = {
                if (inspection === selection) inspection = null
            },
            onPause = { currentTarget(it)?.let { target -> dispatchQueue(QueueCommand.PAUSE, listOf(target)) } },
            onRetry = { currentTarget(it)?.let { target -> retrySelection(listOf(target)) } },
            onRetryUsingLatestRoute = { currentTarget(it)?.let { target -> retrySelection(listOf(target), useLatestRoute = true) } },
            enhancement = enhancement,
            onRestoreLocal = if (!importBusy && localImportAllowed) { shown ->
                currentTarget(shown)?.takeIf { it.canRepairLocal && !isRemoving(it) }?.let { current ->
                    clearInspection()
                    openImport(current)
                }
            } else null,
            checkFiles = { shown, mark, progress ->
                currentTarget(shown)?.let { target ->
                    val run = if (mark) DownloadRunIdentity(target) else null
                    if (run != null) repairRun = run
                    try {
                        store.checkOfflineFiles(target, mark, progress)
                    } finally {
                        // Cancellation before commit must not navigate on a later unrelated failure.
                        if (run != null && repairRun === run) {
                            val current = store.queue.value.find(run.id)
                            if (current == null || !run.matches(current) || current.status != DownloadStatus.FAILED)
                                repairRun = null
                        }
                    }
                }
            },
            preparedRead = preparedRead,
            onReadChoice = onReadWithChoice?.takeIf { platformKind == PlatformKind.ANDROID || desktop }?.let {
                { shown, choice ->
                    val download = currentTarget(shown)
                    if (download != null && selection != null && download.status == DownloadStatus.COMPLETED &&
                        download.totalPages > 0 && download.completedPages == download.totalPages) {
                        val request = PendingDownloadedMangaRead(selection, DownloadRunIdentity(download), choice)
                        // Do not open the reader behind the departing Android/compact dialog.
                        if (!inPane) pendingDownloadedRead = request
                        inspection = null
                        if (inPane) openDownloadRead(request)
                    }
                }
            },
            handoffProblem = problem, handoffBusy = handoffBusy,
            onRetryHandoff = { shown -> currentTarget(shown)?.let { enhancementCenter.chapters.retryOfflineHandoff(it, enhancementContent) } },
            enhancementContent = enhancementContent,
            enhancementInventory = enhancementCenter.inventory,
            onChooseOfflineQuality = { shown, expected ->
                offlineTarget(shown, expected)?.let { download ->
                    val defaults = enhancementCenter.settings.policyForWork(
                        enhancementContent, download.manga.id, download.manga.sourceId)
                    val choice = if (defaults.tier == QualityTier.ORIGINAL) defaults.copy(tier = QualityTier.AUTO) else defaults
                    val scales = enhancementOutputScales(enhancementContent, choice, enhancementCenter.inventory.value)
                    if (choice.scale in scales || scales.isEmpty()) choice
                    else choice.copy(scale = if (2 in scales) 2 else scales.first())
                }
            },
            onStartOfflineEnhancement = { shown, expected, policy ->
                val download = offlineTarget(shown, expected)
                if (download == null) "下载或增强任务已变化，请取消后重新选择" else queueOffline(download, policy)
            },
            onEnhance = { shown, expected ->
                val download = currentTarget(shown)
                if (download != null && matchesEnhancement(download, expected)) {
                    enhanceChapters(listOf(download)) { openQuality(download, inPane) }
                }
            },
            onPauseEnhancement = { changeEnhancement(it, enhancementCenter.chapters::pause) },
            onResumeEnhancement = { expected ->
                val download = entry?.let(::currentTarget)
                if (download != null && matchesEnhancement(download, expected)) {
                    runCatching { enhancementCenter.chapters.resume(expected.id, download) }.onFailure { error ->
                        scope.launch { snackbar.showSnackbar(error.message ?: "无法继续本章增强") }
                    }
                }
            },
            onCancelEnhancement = { changeEnhancement(it, enhancementCenter.chapters::cancel) },
            onQualitySettings = { entry?.let(::currentTarget)?.let { openQuality(it, inPane) } },
            onClosed = {
                val read = pendingDownloadedRead
                if (read != null) {
                    pendingDownloadedRead = null
                    if (inspection == null) openDownloadRead(read)
                } else if (pendingEnhancement && qualityReturn != null) {
                    pendingEnhancement = false
                    if (qualityReturn?.let(::resolveInspection) != null) showEnhancement = true
                    else qualityReturn = null
                }
            },
        )
    }

    BackHandler(enabled = managing && batchCheck == null) { managing = false; selectedTasks = emptyMap() }
    batchCheck?.let { request ->
        if (active && !queueActionsPresent && !selectedMenu) DownloadCheckSheet(
            request, store, backdrop, entriesById, onOpen = { entry ->
                if (batchCheck === request && currentDownloadScope === downloadScope && active &&
                    filter == renderedFilter && workQuery == renderedWorkQuery) {
                    val target = resolveLiveTargets(DownloadTargetScope(listOf(entry), filter, completedOnly = true))
                        .singleOrNull()
                    if (target != null) {
                        batchCheck = null
                        managing = false
                        selectedTasks = emptyMap()
                        inspectDownload(target, filter, selectWork = desktop)
                    }
                }
            }, onClose = { if (batchCheck === request) batchCheck = null })
    }

    fun importLocal(pending: PendingLocalImport, mangaTitle: String, chapterTitle: String, reviewed: ReviewedFolder?) {
        if (pendingImport !== pending || currentDownloadScope !== downloadScope || !active) return
        if (!currentImportAllowed) {
            importError = "本地导入保存在普通分区"
            return
        }
        if (importBusy) return
        if (pending.source is LocalImportSource.Drive && !pending.source.book.isCurrent()) {
            importError = "网盘账号或线路已变化，请重新选择文件。"
            return
        }
        val folder = pending.source as? LocalImportSource.Folder
        if (folder != null && (reviewed == null || reviewed.plan.uri != folder.uri || reviewed.count <= 0)) return
        val original = pending.repair
        if (original != null && store.queue.value.find(original.id)?.takeIf {
                it.canRepairLocal && matchesSelection(original, it) && !isRemoving(it)
            } == null) {
            importError = "原章节已变化，请关闭后重新核对。"
            return
        }
        val handle = operations.importLocal(store, pending.source, mangaTitle.trim(), chapterTitle.trim(), reviewed, original)
        if (handle.accepted) {
            // The task owns picked files from acceptance until terminal cleanup.
            pendingImport = null
            importError = null
        } else importError = "已有导入正在进行，可在下载页查看或取消"
    }

    val openImported by rememberUpdatedState(onRead)
    val canOfferImport = active && localImportAllowed && !managing && !workSearchOpen && pendingDeletion == null &&
        pendingImport == null && !showImportSources && !showQueueActions && inspection == null && batchCheck == null
    LaunchedEffect(importOperation?.id, importOperation?.phase, canOfferImport, downloadScope) {
        val operation = importOperation ?: return@LaunchedEffect
        if (!canOfferImport || operation.active) return@LaunchedEffect
        if (operation.phase == ApplicationOperationPhase.SUCCEEDED) {
            val result = operations.result<DownloadEntry>(operation.id) ?: return@LaunchedEffect
            val expected = result.await()
            fun saved() = store.queue.value.find(expected.id)?.takeIf {
                currentDownloadScope === downloadScope && matchesSelection(expected, it) &&
                    it.manga.sourceUrl == LOCAL_SOURCE_URL && !isRemoving(it) && sourceIncluded(it.manga.sourceId) &&
                    it.status == DownloadStatus.COMPLETED && it.totalPages > 0 && it.completedPages == it.totalPages
            }
            // Do not clear a new search, a pending undo or a selection for a background completion.
            operations.consumeResult(operation.id)
            if (saved() == null) return@LaunchedEffect
            val receipt = if (operation.title == "修复本地章节") "已修复 · ${expected.chapter.title.take(32)}"
                else "已导入《${expected.manga.title.take(32)}》"
            val action = snackbar.showSnackbar(receipt,
                actionLabel = "阅读", duration = SnackbarDuration.Long, withDismissAction = true)
            if (action == SnackbarResult.ActionPerformed) {
                val current = saved()
                if (current != null) openImported(current) else snackbar.showSnackbar("章节已变化，请在已保存中重新选择")
            }
        } else if (operation.phase == ApplicationOperationPhase.FAILED ||
            operation.phase == ApplicationOperationPhase.INTERRUPTED) importError = operation.message
    }

    fun readFromQueue(expected: DownloadEntry, page: DownloadFilter) {
        if (!active || currentDownloadScope !== downloadScope || filter != page || workQuery != renderedWorkQuery) return
        val current = store.queue.value.find(expected.id)?.takeIf {
            matchesSelection(expected, it) && sourceIncluded(it.manga.sourceId) && filter.includes(it.status) &&
                !isRemoving(it) && (!searching || it.manga.id in matchingBooks)
        }
        if (current != null) onRead(current)
        else scope.launch { snackbar.showSnackbar("下载任务已变化，请重新选择章节") }
    }
    fun toggleSelection(targets: List<DownloadEntry>) {
        if (!active || currentDownloadScope !== downloadScope || filter != renderedFilter ||
            workQuery != renderedWorkQuery || !managing) return
        val latest = store.queue.value
        val allowed = buildMap<String, DownloadRunIdentity> {
            for (expected in targets) {
                val current = latest.find(expected.id) ?: continue
                if (matchesSelection(expected, current) && sourceIncluded(current.manga.sourceId) &&
                    filter.includes(current.status) && !isRemoving(current) && (!searching || current.manga.id in matchingBooks)) {
                    put(current.id, DownloadRunIdentity(current))
                }
            }
        }
        if (allowed.isEmpty()) return
        val current = selectedTasks
        selectedTasks = if (allowed.all { (id, run) -> current[id] == run }) current - allowed.keys else current + allowed
        haptics.perform(dev.mangaflow.ui.motion.FeelEvent.Selection)
    }

    fun selectChapterMatches(matches: List<DownloadEntry>) {
        if (matches.isEmpty() || managing || workQuery != renderedWorkQuery || filter != renderedFilter) return
        val live = resolveLiveTargets(DownloadTargetScope(matches, visibleFilter = renderedFilter))
        if (live.size != matches.size) {
            if (active && currentDownloadScope === downloadScope) {
                scope.launch { snackbar.showSnackbar("匹配的章节已变化，请重新选择") }
            }
            return
        }
        managing = true
        selectTasks(live)
        haptics.perform(dev.mangaflow.ui.motion.FeelEvent.Selection)
    }
    fun selectFromChapterContext(expected: DownloadEntry, shownFilter: DownloadFilter) {
        if (!active || currentDownloadScope !== downloadScope || shownFilter != filter || workQuery != renderedWorkQuery) return
        val current = store.queue.value.find(expected.id)?.takeIf {
            matchesSelection(expected, it) && sourceIncluded(it.manga.sourceId) &&
                filter.includes(it.status) && !isRemoving(it) && (!searching || it.manga.id in matchingBooks)
        } ?: return
        if (!managing) {
            managing = true
            selectTasks(listOf(current))
        } else if (selectedTasks[current.id]?.matches(current) != true) {
            // Context menu means "select this chapter", not replace or toggle the batch.
            selectedTasks = selectedTasks + (current.id to DownloadRunIdentity(current))
        }
    }

    fun removeWithUndo(request: DownloadTargetScope) {
        if (!active || currentDownloadScope !== downloadScope || request.targets.isEmpty()) return
        val admitted = resolveLiveTargets(request)
        if (admitted.size != request.targets.size) {
            scope.launch { snackbar.showSnackbar("下载任务已变化，请重新选择") }
            return
        }
        if (managing) {
            managing = false
            selectedTasks = emptyMap()
        }
        val runs = admitted.mapTo(mutableSetOf(), ::DownloadRunIdentity)
        removingRuns = removingRuns + runs
        snackbar.currentSnackbarData?.dismiss()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var undone = false
            var changed = 0
            var failed = 0
            try {
                val removed = admitted.singleOrNull()?.let { "已移除 ${it.chapter.title}" } ?: "已移除 ${runs.size} 话"
                undone = snackbar.showSnackbar(removed, actionLabel = "撤销",
                    withDismissAction = true, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
                if (undone) haptics.perform(dev.mangaflow.ui.motion.FeelEvent.Undo)
            } finally {
                // Commit the admitted snapshots under the store's chapter lock, even after navigation.
                if (!undone) withContext(NonCancellable) {
                    admitted.forEach { original ->
                        try { if (!store.removeIfSameTask(original, request::includes)) changed++ }
                        catch (_: Exception) { failed++ }
                    }
                }
                removingRuns = removingRuns - runs
                if (!undone && currentDownloadScope === downloadScope && showQueueActions) storageRefresh++
                if ((changed > 0 || failed > 0) && currentDownloadScope === downloadScope && currentCoroutineContext().isActive) {
                    val result = listOfNotNull(
                        if (changed > 0) "$changed 话的任务已变化，已跳过" else null,
                        if (failed > 0) "$failed 话未能删除，请重试" else null,
                    ).joinToString(" · ")
                    snackbar.showSnackbar(result)
                }
            }
        }
    }

    fun removeBySwipe(request: DownloadTargetScope) {
        if (request.targets.any { it.manga.sourceUrl == LOCAL_SOURCE_URL || it.manga.sourceId == "local" }) {
            if (active && downloadScope === currentDownloadScope && request.visibleFilter == filter) pendingDeletion = request
        } else removeWithUndo(request)
    }

    LaunchedEffect(managing) {
        if (managing) {
            keyboard?.hide()
            androidInlineFocusRequest = 0
            if (android) workFocusRequest = 0
            workFieldFocused = false
            chapterFieldFocused = false
        }
    }
    val showWorkSearch = workSearchOpen || visibleEntries.isNotEmpty() || scopedPreparations.isNotEmpty()
    val queueActions: @Composable (Boolean) -> Unit = { compactImport ->
                    if (managing) {
                        DownloadSelectionActions(selectedPlan, backdrop, selectedMenu, { selectedMenu = it },
                            enabled = active, onCommand = { command, tasks, latest ->
                                if (managing && selection === selectedTasks && filter == renderedFilter && workQuery == renderedWorkQuery) {
                                    dispatchQueue(command, tasks, latest)
                                }
                            }, onCheck = { captured ->
                                if (managing && selection === selectedTasks) checkDownloads(captured)
                            }, onEnhance = { captured ->
                                if (managing && selection === selectedTasks && currentDownloadScope === downloadScope) {
                                    val valid = resolveLiveTargets(DownloadTargetScope(captured, completedOnly = true))
                                    if (valid.size == captured.size) enhanceChapters(valid)
                                    else scope.launch { snackbar.showSnackbar("下载任务已变化，请重新选择") }
                                }
                            })
                        MotionIconButton(enabled = selectedEntries.isNotEmpty(), onClick = { pendingDeletion = DownloadTargetScope(selectedEntries, visibleFilter = filter) },
                            modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.DeleteOutline, "删除选中的 ${selectedEntries.size} 话", Modifier.size(20.dp),
                                tint = if (selectedEntries.isNotEmpty()) colors.error else secondary.copy(alpha = .4f)) }
                        MotionIconButton(onClick = { managing = false; selectedTasks = emptyMap() }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Close, "退出管理", Modifier.size(20.dp), tint = secondary)
                        }
                    } else {
                        if (showWorkSearch) {
                            val label = if (workSearchOpen) "结束查找作品" else "查找下载作品"
                            MotionIconButton(enabled = active, modifier = Modifier.size(48.dp), tooltip = label,
                                onClick = {
                                    if (workSearchOpen) closeWorkSearch() else {
                                        clearInspection()
                                        clearInlineSearch()
                                        workSearchOpen = true
                                        if (android) workFocusRequest++
                                    }
                                }) {
                                Icon(if (workSearchOpen) Icons.Outlined.Close else Icons.Outlined.Search,
                                    label, Modifier.size(20.dp), tint = foreground)
                            }
                        }
                        if (localImportAllowed && !compactImport) MotionIconButton(enabled = active && !importBusy, modifier = Modifier.size(48.dp),
                            tooltip = "导入漫画", onClick = { openImport() }) {
                            if (importBusy) CircularProgressIndicator(Modifier.size(16.dp)
                                .semantics { contentDescription = "正在导入" }, strokeWidth = 1.5.dp, color = secondary)
                            else Icon(Icons.Outlined.Add, "导入漫画", Modifier.size(21.dp), tint = foreground)
                        }
                        Box {
                            val toggleQueueMenu = {
                                pendingNetworkSettings = false
                                pendingParallelSettings = false
                                filterMenuExpanded = false
                                showQueueActions = !showQueueActions
                            }
                            if (desktop) DesktopMoreTrigger(showQueueActions, "存储与下载管理",
                                enabled = active, onClick = toggleQueueMenu)
                            else MotionIconButton(onClick = toggleQueueMenu, enabled = active, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.MoreHoriz, "存储与下载管理", Modifier.size(21.dp), tint = secondary)
                            }
                            CompactGlassPopover(visible = showQueueActions && active, backdrop = backdrop, actionNavigation = true,
                                onDismiss = { showQueueActions = false },
                                onPresenceChange = { queueActionsPresent = it },
                                maximumWidth = 216.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.35f)) {
                                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    val scopeLabel = if (searching) "匹配 · ${filter.label}" else filter.label
                                    Text(mangaNumberText("$scopeLabel · ${currentEntries.size} 话"),
                                        style = MaterialTheme.typography.labelMedium, color = secondary)
                                    Text(mangaNumberText("原图 ${downloadBytes(groups.originalBytes(filter))}"),
                                        style = MaterialTheme.typography.titleMedium, color = foreground)
                                    if (filter == DownloadFilter.ALL && completedEntries.isNotEmpty() &&
                                        completedEntries.size < currentEntries.size) {
                                        Text(mangaNumberText("已完成章节 ${downloadBytes(groups.savedBytes)}"),
                                            style = MaterialTheme.typography.bodySmall, color = secondary)
                                    }
                                    Text(availableBytes?.let { "可用空间 ${downloadBytes(it)}" }
                                        ?: if (spaceReadFailed) "暂时无法读取可用空间" else "正在读取可用空间…",
                                        style = MaterialTheme.typography.bodySmall, color = secondary)
                                    if (spaceReadFailed) TextButton(onClick = { storageRefresh++ },
                                        modifier = Modifier.heightIn(min = 48.dp)) { Text("重新读取空间") }
                                    if (localImportAllowed && importOperation != null) {
                                        Text("本地导入 · " + (importOperation.message ?: if (importBusy) "后台处理中" else "查看下载"),
                                            fontSize = 11.sp, color = secondary)
                                        if (importOperation.cancellable) CompactMenuAction(Icons.Outlined.Close, "取消导入") {
                                            operations.cancel(importOperation.id)
                                            showQueueActions = false
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                if (localImportAllowed && compactImport) {
                                    CompactMenuAction(Icons.Outlined.Add, "导入漫画", enabled = !importBusy) {
                                        showQueueActions = false
                                        openImport()
                                    }
                                }
                                CompactMenuAction(Icons.Outlined.Tune, "网络与下载") {
                                    pendingNetworkSettings = true
                                    showQueueActions = false
                                }
                                CompactMenuAction(Icons.Outlined.AccountTree, "下载并行", enabled = active) {
                                    if (active && currentDownloadScope === downloadScope) {
                                        pendingParallelSettings = true
                                        showQueueActions = false
                                    }
                                }
                                CompactMenuAction(Icons.Outlined.AutoAwesome, "画质与性能") { openQuality() }
                                CompactMenuAction(Icons.Outlined.Inventory2, "管理下载", enabled = currentEntries.isNotEmpty()) {
                                    if (menuTargets != null && acceptMenu(menuTargets)) {
                                        managing = true
                                        selectedTasks = emptyMap()
                                    }
                                }
                                if (menuTargets != null) {
                                    val menu = menuTargets
                                    if (menu.pause.isNotEmpty()) CompactMenuAction(Icons.Outlined.Pause, "暂停下载 · ${menu.pause.size} 话") {
                                        if (acceptMenu(menu)) dispatchQueue(QueueCommand.PAUSE, menu.pause)
                                    }
                                    if (menu.resume.isNotEmpty()) CompactMenuAction(Icons.Outlined.PlayArrow, "继续下载 · ${menu.resume.size} 话") {
                                        if (acceptMenu(menu)) dispatchQueue(QueueCommand.RESUME, menu.resume)
                                    }
                                    if (menu.retry.isNotEmpty()) CompactMenuAction(Icons.Outlined.Refresh, "重试失败 · ${menu.retry.size} 话") {
                                        if (acceptMenu(menu)) dispatchQueue(QueueCommand.RETRY, menu.retry)
                                    }
                                    if (menu.filter == DownloadFilter.FAILED && menu.retry.isNotEmpty()) {
                                        CompactMenuAction(Icons.Outlined.Refresh, "用当前线路重试 · ${menu.retry.size} 话") {
                                            if (acceptMenu(menu)) dispatchQueue(QueueCommand.RETRY, menu.retry, useLatestRoute = true)
                                        }
                                    }
                                    if (menu.enhance.isNotEmpty()) CompactMenuAction(Icons.Outlined.CheckCircleOutline,
                                        "核对离线文件 · ${menu.enhance.size} 话") {
                                        if (acceptMenu(menu)) checkDownloads(menu.enhance)
                                    }
                                    if (menu.enhance.isNotEmpty()) CompactMenuAction(Icons.Outlined.AutoAwesome,
                                        "增强已下载 · ${menu.enhance.size} 话") {
                                        if (acceptMenu(menu)) {
                                            val valid = resolveLiveTargets(DownloadTargetScope(menu.enhance, menu.filter, completedOnly = true))
                                            if (valid.size == menu.enhance.size) enhanceChapters(valid)
                                            else scope.launch { snackbar.showSnackbar("已下载章节发生变化，请重新选择") }
                                        }
                                    }
                                }
                                if (menuTargets != null && menuTargets.enhance.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    val candidates = menuTargets.cleanup
                                    val size = remember(candidates) { downloadedSizeLabel(candidates) }
                                    CompactMenuAction(Icons.Outlined.Inventory2,
                                        "预选清理 · $size", enabled = candidates.isNotEmpty()) {
                                        if (acceptMenu(menuTargets)) {
                                            val eligible = cleanupCandidates.mapTo(mutableSetOf(), ::DownloadRunIdentity)
                                            if (candidates.all { DownloadRunIdentity(it) in eligible }) selectChapterMatches(candidates)
                                            else scope.launch { snackbar.showSnackbar("续读或增强状态已变化，请重新预选") }
                                        }
                                    }
                                    Text("仅预选已下载的原图，跳过本地导入、各书续读章节和已有增强任务的章节。",
                                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.bodySmall, color = secondary)
                                }
                            }
                        }
                    }
    }

    val overlayFree = batchCheck == null && !selectedMenu && !showQueueActions && !queueActionsPresent && !filterMenuExpanded && !showNetworkSettings &&
        pendingDownloadedRead == null && !pendingParallelSettings && !showParallelSettings && !showEnhancement && !showImportSources &&
        pendingImport == null && pendingDeletion == null
    BoxWithConstraints(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        // An inspection owns text selection, including the frame before its pane is drawn.
        if (!active || !desktop || !overlayFree || chapterFieldFocused || inspection != null || inspectedTask != null ||
            event.type != KeyEventType.KeyDown) false
        else if (event.key == Key.Escape && managing) {
            managing = false
            selectedTasks = emptyMap()
            true
        } else if (event.key == Key.Escape && workSearchOpen && inlineSearchWork == null) {
            closeWorkSearch()
            true
        } else if (workFieldFocused) false
        else if ((event.isCtrlPressed || event.isMetaPressed) && event.key == Key.A && currentEntries.isNotEmpty()) {
            managing = true
            selectTasks(currentEntries)
            true
        } else if (managing && event.key == Key.Delete && selectedEntries.isNotEmpty()) {
            pendingDeletion = DownloadTargetScope(selectedEntries, visibleFilter = filter)
            true
        } else false
    }.background(if (LocalWallpaperActive.current) Color.Transparent else MaterialTheme.colorScheme.background)) {
        val compactImport = localImportAllowed && showWorkSearch && maxWidth < preferredFilterWidth + 242.dp
        val actionWidth = when {
            managing -> 242.dp
            localImportAllowed && showWorkSearch && !compactImport -> 242.dp
            else -> 194.dp
        }
        val filterWidth = preferredFilterWidth.coerceAtMost((maxWidth - actionWidth).coerceAtLeast(96.dp))
        val contentInset = MangaLayout.sidePadding(maxWidth)
        val hasTools = workSearchOpen || managing
        val listTop = if (desktop || hasTools) 0.dp else contentTopPadding
        val desktopScale = density.fontScale.coerceAtLeast(1f)
        val workspaceHeight = maxHeight - contentTopPadding - bottomInset -
            (if (hasTools) 64.dp * desktopScale else 0.dp)
        val paneFilter = filter
        val paneWorks = orderedBooks.getValue(paneFilter).value
        val matchCount = remember(paneWorks, paneFilter, visiblePreparations, searching, matchingBooks) {
            when {
                !searching -> 0
                paneFilter == DownloadFilter.ALL -> matchingBooks.size
                visiblePreparations.isEmpty() || paneFilter == DownloadFilter.SAVED || paneFilter == DownloadFilter.PAUSED -> paneWorks.size
                else -> paneWorks.size + visiblePreparations.asSequence().filter {
                    paneFilter != DownloadFilter.FAILED || it.phase == ChapterPreparationPhase.FAILED
                }.map { it.manga.id }.filterNot { it in paneWorks }.distinct().count()
            }
        }
        val desktopSplit = desktop && maxWidth >= 780.dp * desktopScale && workspaceHeight >= 230.dp * desktopScale &&
            paneWorks.isNotEmpty()
        val directoryWidth = (maxWidth * .32f).coerceIn(282.dp * desktopScale, 368.dp * desktopScale)
        val alignedChapters = desktopSplit && maxWidth - directoryWidth >= 576.dp * desktopScale &&
            workspaceHeight >= 300.dp * desktopScale
        val inPane = desktopSplit && workspaceHeight >= 240.dp * desktopScale
        fun selectedWork(taskWorkId: String?): String? = taskWorkId ?: expandedBooks.lastOrNull { it in paneWorks }
            ?: paneWorks.keys.firstOrNull()
        val inspectedBook = selectedWork(inspectedTask?.manga?.id)
        val inspectedChapters = remember(desktopSplit, inspectedBook, paneWorks, entriesById) {
            if (!desktopSplit) emptyList() else inspectedBook?.let { paneWorks[it]?.mapNotNull(entriesById::get) }.orEmpty()
        }
        val canUseChapters = active && overlayFree && inspectedTask == null
        val desktopFindAvailable = desktopSplit && !managing && inspectedChapters.size >= 6 && canUseChapters
        val requestDesktopFind: () -> Unit = {
            if (desktopFindAvailable && currentDownloadScope === downloadScope) {
                desktopFindTarget = inspectedBook
                desktopFindRequest++
            }
        }
        LaunchedEffect(inspectedBook) {
            if (desktopFindTarget != inspectedBook) desktopFindTarget = null
        }
        var handledFind by remember(downloadScope) { mutableIntStateOf(findRequest) }
        LaunchedEffect(findRequest) {
            if (handledFind == findRequest) return@LaunchedEffect
            handledFind = findRequest
            if (!canUseChapters || managing || currentDownloadScope !== downloadScope) return@LaunchedEffect
            when {
                inlineSearchWork != null && !desktopSplit -> requestInlineFocus()
                desktopFindAvailable && !workFieldFocused -> requestDesktopFind()
                showWorkSearch -> {
                    workSearchOpen = true
                    workFocusRequest++
                }
            }
        }
        val inlineBook = inlineSearch?.takeIf { search ->
            search.mangaId in expandedBooks && !desktopSplit && !managing && search.mangaId in paneWorks &&
                (!android || paneWorks[search.mangaId]?.firstOrNull()?.let(entriesById::get)?.manga?.sourceId == search.sourceId)
        }?.mangaId
        val inlineChapters = remember(inlineBook, paneWorks, entriesById) {
            inlineBook?.let { paneWorks[it]?.mapNotNull(entriesById::get) }.orEmpty()
        }
        val inlineMatches = matchingDownloadChapters(inlineChapters, inlineQuery)
        // Keep the shared list's geometry while rebuilding the index, including a return
        // from reading. Save only the slot count, never a previous row or its actions.
        val pendingInlineCount = if (inlineBook == null) 0 else key(store, adultProfile, includedSourceIds,
            excludedSourceIds, paneFilter, inlineBook, inlineSearch?.sourceId, inlineChapters.singleOrNull()?.id) {
            val count = rememberSaveable { mutableIntStateOf(0) }
            if (inlineMatches != null) SideEffect { count.intValue = inlineMatches.size }
            if (inlineMatches == null) count.intValue.coerceAtMost(inlineChapters.size) else 0
        }
        val closeInlineSearch: () -> Unit = {
            keyboard?.hide()
            clearInlineSearch()
        }
        // A restored search with no rendered rows is not necessarily looking at the loaded directory yet.
        val canClearMissingInlineBook = !loading && (!android || active && entries === store.queue.value.directory)
        LaunchedEffect(inlineBook, canClearMissingInlineBook, managing) {
            if (!managing && canClearMissingInlineBook && inlineBook == null && inlineSearchWork != null) closeInlineSearch()
        }
        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        BackHandler(enabled = canUseChapters && workSearchOpen && !managing && inlineBook == null && !imeVisible,
            onBack = ::closeWorkSearch)
        BackHandler(enabled = canUseChapters && inlineBook != null && !imeVisible, onBack = closeInlineSearch)
        BackHandler(enabled = inPane && inspectedTask != null) {
            if (inspection === shownInspection) inspection = null
        }
        // A transfer row needs room for its title, source and a separate action target.
        // Reusing the four-column catalogue geometry clips that information on phones.
        val downloadChapterColumns = if (desktop) 1 else MangaLayout.columns(maxWidth, 3,
            220.dp * LocalDensity.current.fontScale.coerceAtLeast(1f), 8.dp, contentInset + 4.dp)
        // The captured scene contains the wallpaper and scrolling list, never the header itself.
        Box(Modifier.fillMaxSize().mangaHazeSource(backdrop).background(if (backgroundInParent) Color.Transparent else MaterialTheme.colorScheme.background)) {
            wallpaper()
            // Keep the work query in one place as the desktop switches between one and two panes.
            Column(Modifier.fillMaxSize().padding(top = if (desktop || hasTools) contentTopPadding else 0.dp)) {
            if (managing) DownloadSelectionStrip(selectedEntries, currentEntries, contentInset,
                query = workQuery.takeIf { searching }, enabled = active && overlayFree,
                onToggle = { toggleSelection(currentEntries) })
            else if (workSearchOpen) DownloadWorkSearch(workQuery, ::editWorkQuery, { workFieldFocused = it },
                focusRequest = workFocusRequest, enabled = canUseChapters && !managing, inset = contentInset, label = when {
                    restoringQueue -> "正在恢复下载"
                    indexing -> "正在查找作品…"
                    searching && matchCount < matchingBooks.size -> "本栏 $matchCount 部 · 全部 ${matchingBooks.size} 部"
                    searching -> "匹配 $matchCount 部"
                    else -> "用空格组合多个关键词"
                })
            Row(Modifier.fillMaxSize()) {
            Box(Modifier.then(if (desktopSplit) Modifier.width(directoryWidth).background(colors.surfaceContainerLow.copy(alpha = .70f))
                else Modifier.weight(1f)).fillMaxSize()) {
            val queueScene = rememberSceneArrival(Unit, active && !loading)
            MotionTabContent(filter.ordinal, Modifier.fillMaxSize()) { index ->
                val pageFilter = DownloadFilter.entries[index]
                val works = orderedBooks.getValue(pageFilter).value
                val pending = remember(pageFilter, visiblePreparations) { pageFilter.preparations(visiblePreparations) }
                val scroll = scrollFor(pageFilter)
                LaunchedEffect(active, index, filter) {
                    if (!active || index != filter.ordinal) scroll.stopScroll()
                }
                val showSummary = !loading && pageFilter == filter && works.isNotEmpty() && pageFilter != DownloadFilter.SAVED && !managing &&
                    (activeEntries.isNotEmpty() || pausedEntries.isNotEmpty() || failedEntries.isNotEmpty())
                val summary: @Composable () -> Unit = {
                    DownloadQueueSummary(currentEntries.size, queue, works.size, searching, pageFilter,
                        onFilter = { next -> if (currentDownloadScope === downloadScope && filter == pageFilter) selectFilter(next) },
                        enabled = canUseChapters && pageFilter == filter,
                        paused = if (pageFilter.includes(DownloadStatus.PAUSED)) groups.pausedTasks.size else 0,
                        failed = failedEntries.size,
                        saved = if (pageFilter.includes(DownloadStatus.COMPLETED)) completedEntries.size else 0,
                        transfers = activeEntries, pausable = pausableEntries, resumable = pausedEntries, retryable = retryableEntries,
                        onPause = { dispatchQueue(QueueCommand.PAUSE, pausableEntries) },
                        onResume = { dispatchQueue(QueueCommand.RESUME, pausedEntries) },
                        onPick = ::selectChapterMatches,
                        onRetry = { dispatchQueue(QueueCommand.RETRY, retryableEntries) })
                }
                val showImport = !searching && localImportAllowed && importOperation != null &&
                    pageFilter != DownloadFilter.SAVED && pageFilter != DownloadFilter.PAUSED &&
                    ((importOperation.active && pageFilter != DownloadFilter.FAILED) ||
                        importOperation.phase == ApplicationOperationPhase.FAILED || importOperation.phase == ApplicationOperationPhase.INTERRUPTED ||
                        (importOperation.phase == ApplicationOperationPhase.CANCELLED && importOperation.message?.startsWith("已保存 ") == true))
                LazyColumn(
                    modifier = Modifier.fillMaxSize().dismissSearchKeyboardOnScroll(active && pageFilter == filter &&
                        (inlineBook != null || workSearchOpen)).then(if (inlineBook != null || workSearchOpen) Modifier.imePadding() else Modifier),
                    state = scroll,
                    contentPadding = PaddingValues(start = if (desktopSplit) 16.dp else contentInset,
                        end = if (desktopSplit) 10.dp else contentInset, top = listTop, bottom = 32.dp + bottomInset),
                ) {
                    if (pageFilter.includes(DownloadStatus.COMPLETED) && !loading && !managing &&
                        offlineHistory.isNotEmpty()) item(key = "offline-resume", contentType = "offline-resume") {
                        OfflineResumeShelf(offlineHistory, canUseChapters && pageFilter == filter,
                            Modifier.sceneArrival(queueScene, 0, 8.dp)) { target ->
                            val current = store.queue.value.find(target.id)
                            if (current != null && matchesSelection(target, current) &&
                                current.status == DownloadStatus.COMPLETED && current.totalPages > 0 &&
                                current.completedPages == current.totalPages) readFromQueue(current, pageFilter)
                            else scope.launch { snackbar.showSnackbar("离线文件状态已变化，请重新选择") }
                        }
                    }
                    if (desktop && showSummary) item(key = "queue-summary", contentType = "download-summary") {
                        Box(Modifier.sceneArrival(queueScene, 0, 8.dp)) { summary() }
                    }
                    if (showImport && importOperation != null) item(key = "local-import-operation") {
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (importBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                            else Icon(Icons.Outlined.Info, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                            Text(if (importBusy) (importOperation.message ?: "本地导入") + " · 可离开此页"
                                else importOperation.message.orEmpty(),
                                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant)
                            if (importOperation.cancellable) MotionIconButton(onClick = { operations.cancel(importOperation.id) },
                                modifier = Modifier.size(48.dp), tooltip = "取消导入") {
                                Icon(Icons.Outlined.Close, "取消本地导入", Modifier.size(18.dp))
                            } else if (!importBusy) TextButton(enabled = active && pageFilter == filter,
                                onClick = { openImport() }) { Text("重新导入") }
                        }
                    }
                    if (pending.isNotEmpty()) item(key = "chapter-preparation-heading", contentType = "download-section") {
                        Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("下载准备", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                Text(mangaNumberText("${pending.size} 项"), style = MaterialTheme.typography.labelMedium,
                                    color = secondary)
                            }
                            Text("这里只准备图片列表，不计入下载进度。",
                                style = MaterialTheme.typography.bodySmall, color = secondary)
                        }
                    }
                    items(pending,
                        key = { "preparation:" + it.id }, contentType = { "chapter-preparation" }) { preparation ->
                        ChapterPreparationRow(preparation, backdrop = backdrop, active = active && pageFilter == filter,
                            onCancel = { onCancelPreparation(preparation.id, preparation.generation) },
                            onRetry = { onRetryPreparation(preparation.id, preparation.generation) },
                            onRetryUsingLatestRoute = {
                                onRetryPreparationUsingLatestRoute(preparation.id, preparation.generation)
                            })
                    }
                    if (loading) {
                        item {
                            Row(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                                    if (showLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = foreground)
                                }
                                Spacer(Modifier.width(10.dp))
                                if (showLoading) Text(if (restoringQueue) "正在恢复下载" else "正在查找作品…",
                                    style = MaterialTheme.typography.bodyMedium, color = secondary)
                            }
                        }
                    } else if (works.isEmpty() && pending.isEmpty() && !showImport) {
                        item {
                            Column(Modifier.fillMaxWidth().sceneArrival(queueScene, 1)
                                .padding(top = 72.dp, bottom = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(64.dp).clip(RoundedCornerShape(22.dp)).background(colors.surfaceVariant),
                                    contentAlignment = Alignment.Center) {
                                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(30.dp), tint = secondary)
                                }
                                Spacer(Modifier.height(18.dp))
                                Text(
                                    if (searching) "当前列表没有匹配的作品" else when (pageFilter) {
                                        DownloadFilter.ALL -> "暂时没有下载"
                                        DownloadFilter.ACTIVE -> "没有未完成的下载"
                                        DownloadFilter.SAVED -> "还没有下载完成的章节"
                                        DownloadFilter.FAILED -> "没有失败的下载"
                                        DownloadFilter.PAUSED -> "没有暂停的下载"
                                    },
                                    style = MaterialTheme.typography.titleMedium, color = foreground,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(if (searching) {
                                    if (matchingBooks.isEmpty()) "试试作品别名、作者或拼音首字母。"
                                    else "其他分类里有 ${matchingBooks.size} 部匹配的作品。"
                                } else when (pageFilter) {
                                    DownloadFilter.FAILED -> "准备和下载出错的章节会显示在这里。"
                                    DownloadFilter.PAUSED -> "手动暂停的章节可以在这里继续。"
                                    DownloadFilter.ALL -> if (localImportAllowed) "从漫画目录下载章节，或添加本地漫画。" else "从漫画目录下载章节。"
                                    DownloadFilter.ACTIVE -> if (completedEntries.isNotEmpty()) "已完成的章节保存在“已下载”中。" else "从漫画目录选择章节，即可开始下载。"
                                    DownloadFilter.SAVED -> if (manageableEntries.isNotEmpty() || visiblePreparations.isNotEmpty())
                                        "任务尚未完成，可在“未完成”查看。" else "下载完成后，就能在这里离线阅读。"
                                }, style = MaterialTheme.typography.bodySmall, color = secondary)
                                if (searching) {
                                    if (matchingBooks.isNotEmpty() && pageFilter != DownloadFilter.ALL) {
                                        TextButton(onClick = { selectFilter(DownloadFilter.ALL) },
                                            enabled = active && pageFilter == filter, modifier = Modifier.heightIn(min = 48.dp)) {
                                            Text("查看全部匹配")
                                        }
                                    } else TextButton(onClick = { editWorkQuery("") },
                                        enabled = active && pageFilter == filter, modifier = Modifier.heightIn(min = 48.dp)) {
                                        Text("清除关键词")
                                    }
                                } else if (pageFilter == DownloadFilter.FAILED || pageFilter == DownloadFilter.PAUSED) {
                                    TextButton(onClick = { selectFilter(DownloadFilter.ALL) }) { Text("查看全部下载") }
                                } else if (pageFilter == DownloadFilter.ACTIVE && completedEntries.isNotEmpty()) {
                                    TextButton(onClick = { selectFilter(DownloadFilter.SAVED) }) { Text("查看已下载") }
                                } else if (pageFilter == DownloadFilter.SAVED &&
                                    (manageableEntries.isNotEmpty() || visiblePreparations.isNotEmpty())) {
                                    TextButton(onClick = { selectFilter(DownloadFilter.ACTIVE) }) { Text("查看未完成") }
                                } else if (pageFilter == DownloadFilter.ALL && localImportAllowed) {
                                    TextButton(onClick = { openImport() }) { Text("添加本地漫画") }
                                }
                            }
                        }
                    } else {
                        if (!desktop && showSummary) item(key = "queue-summary", contentType = "download-summary") {
                            Box(Modifier.sceneArrival(queueScene, 0, 8.dp)) { summary() }
                        }
                        if (pageFilter == DownloadFilter.FAILED && works.isNotEmpty() && !managing) {
                            item(key = "download-recovery") {
                                FailedDownloadGroups(groups.failed, canUseChapters && pageFilter == filter,
                                    onInspect = { inspectDownload(it, pageFilter, selectWork = desktopSplit) },
                                    onSelect = ::selectChapterMatches)
                            }
                        }
                        if (works.isNotEmpty() && !managing) item(key = "download-directory-heading") {
                            DownloadDirectoryHeading(works.size, if (showSummary) null else groups.forTab(pageFilter).size,
                                bookOrder, backdrop, canUseChapters && pageFilter == filter) { next ->
                                if (currentDownloadScope === downloadScope && pageFilter == filter && next != bookOrder) {
                                    bookOrder = next
                                    haptics.perform(dev.mangaflow.ui.motion.FeelEvent.Selection)
                                }
                            }
                        }
                        var arrivalOrder = 0
                        works.forEach { (mangaId, chapterIds) ->
                            val order = ++arrivalOrder
                            val expanded = if (desktopSplit) mangaId == inspectedBook
                                else mangaId in expandedBooks && chapterIds.size > 1
                            val finding = pageFilter == paneFilter && inlineBook == mangaId
                            val compactMatchBelowSearch = android && pageFilter == DownloadFilter.ACTIVE && finding &&
                                chapterIds.size == 1 && (inlineMatches?.singleOrNull()?.id == chapterIds.first() || pendingInlineCount == 1)
                            item(key = "work:$mangaId", contentType = "download-work") {
                                // Resolve live samples only when this work is composed, including lazy prefetch.
                                val captured = remember(chapterIds, entriesById) { chapterIds.mapNotNull(entriesById::get) }
                                val resume = remember(captured, historyById[mangaId]) {
                                    downloadResumePoint(captured, historyById[mangaId])
                                }
                                val chapters = liveWork(captured, queue)
                                val placement = Modifier.animateItem(
                                    fadeInSpec = if (motion) tween(MangaMotion.Content) else null,
                                    placementSpec = if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null,
                                    fadeOutSpec = if (motion) tween(MangaMotion.Quick) else null)
                                Column(if (order <= 6) placement.sceneArrival(queueScene, order) else placement) {
                                    val workCard: @Composable () -> Unit = {
                                        val selectedCount = if (managing) chapters.count { it.id in selectedIds } else 0
                                        DownloadRemovalSwipe(chapters, pageFilter, downloadScope,
                                            enabled = active && pageFilter == filter && !managing && !desktop &&
                                                !finding && pendingDeletion == null,
                                            label = "删除这部作品的 ${chapters.size} 话下载", onRemove = ::removeBySwipe) {
                                            DownloadBookRow(chapters, repository, expanded, managing, commandEntries = captured,
                                                selected = selectedCount == chapters.size, refreshingIds = refreshingIds,
                                                resumeLabel = resume?.label,
                                                onLocate = if (expanded && !desktopSplit && !managing && !finding &&
                                                    resume != null && chapters.size >= 6) {
                                                    {
                                                        val visibleBook = scroll.layoutInfo.visibleItemsInfo
                                                            .firstOrNull { it.key == "work:$mangaId" }
                                                        val chapter = chapterIds.indexOf(resume.entry.id)
                                                        if (visibleBook != null && chapter >= 0 && canUseChapters &&
                                                            currentDownloadScope === downloadScope && pageFilter == filter &&
                                                            workQuery == renderedWorkQuery && mangaId in expandedBooks &&
                                                            inlineSearchWork != mangaId) {
                                                            val row = visibleBook.index + 1 + chapter / downloadChapterColumns
                                                            scope.launch {
                                                                if (motion) scroll.animateScrollToItem(row) else scroll.scrollToItem(row)
                                                            }
                                                        }
                                                    }
                                                } else null,
                                                onRead = {
                                                    val target = resume?.entry ?: downloadReadingTarget(chapters)
                                                    if (target != null) readFromQueue(target, pageFilter)
                                                },
                                                onSelect = { toggleSelection(chapters) },
                                                onManage = { if (managing) toggleSelection(chapters) else { managing = true; selectTasks(chapters) } },
                                                onExpand = {
                                                    if (active && currentDownloadScope === downloadScope && pageFilter == filter) {
                                                        if (desktopSplit) {
                                                            clearInspection()
                                                            expandedBooks = listOf(mangaId)
                                                        } else {
                                                            if (expanded && inlineBook == mangaId) closeInlineSearch()
                                                            expandedBooks = if (expanded) expandedBooks - mangaId else expandedBooks + mangaId
                                                        }
                                                    }
                                                },
                                                onPause = { group -> dispatchQueue(QueueCommand.PAUSE, group) },
                                                onRetry = { group -> retrySelection(group) },
                                                onDetails = onDetails?.let { open -> { open(chapters.first().manga) } },
                                                onRemove = { pendingDeletion = DownloadTargetScope(chapters, visibleFilter = pageFilter) }, inspectMode = desktopSplit,
                                                active = active && pageFilter == filter,
                                                onInspect = { inspectDownload(it, pageFilter, selectWork = desktopSplit) },
                                                enhancementTasks = enhancementTasks,
                                                onFind = if (!desktopSplit && expanded && chapters.size >= 6 && !managing && !finding) {
                                                    {
                                                        if (canUseChapters && pageFilter == filter && currentDownloadScope === downloadScope) {
                                                            inlineSearch = DownloadChapterSearch(mangaId, chapters.first().manga.sourceId)
                                                            requestInlineFocus()
                                                        }
                                                    }
                                                } else null)
                                        }
                                        if (managing && chapters.size > 1) {
                                            if (selectedCount in 1 until chapters.size) Text(mangaNumberText("本部已选 $selectedCount / ${chapters.size} 话"),
                                                Modifier.padding(start = if (desktopSplit) 63.dp else 65.dp, bottom = 6.dp),
                                                color = colors.primary, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    val chapterFind: @Composable () -> Unit = {
                                        if (finding) {
                                            DisposableEffect(mangaId) { onDispose { chapterFieldFocused = false } }
                                            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 4.dp, bottom = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically) {
                                                val firstMatch = inlineMatches?.firstOrNull()?.takeIf { inlineQuery.isNotBlank() }
                                                val editQuery: (String) -> Unit = { query ->
                                                    inlineSearch?.takeIf { it.mangaId == mangaId }?.let { inlineSearch = it.copy(query = query) }
                                                }
                                                ChapterSearchField(inlineQuery, editQuery, if (android) androidInlineFocusRequest else inlineFocusRequest,
                                                    active = canUseChapters, modifier = Modifier.weight(1f)
                                                        .onFocusChanged { chapterFieldFocused = it.hasFocus }.focusGroup(),
                                                    shortcut = chapterSearchEscape(desktop && canUseChapters) {
                                                        if (inlineQuery.isEmpty()) closeInlineSearch() else editQuery("")
                                                    },
                                                    showKeyboardOnOpen = !desktop,
                                                    acceptNumpadEnter = desktop,
                                                    openMatchKey = firstMatch?.let { pageFilter to DownloadRunIdentity(it) },
                                                    onOpenMatch = firstMatch?.let { match -> {
                                                        if (inlineSearch?.mangaId == mangaId && inlineSearch?.query == inlineQuery) {
                                                            keyboard?.hide()
                                                            inspectDownload(match, pageFilter, selectWork = false)
                                                        }
                                                    } })
                                                MotionIconButton(onClick = closeInlineSearch, enabled = canUseChapters,
                                                    modifier = Modifier.size(48.dp), tooltip = "结束查找") {
                                                    Icon(Icons.Outlined.Close, "结束查找", Modifier.size(18.dp))
                                                }
                                            }
                                            if (inlineQuery.isNotBlank()) Row(Modifier.fillMaxWidth()
                                                .padding(start = 26.dp, top = 4.dp, bottom = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically) {
                                                DownloadChapterSearchStatus(inlineMatches, pageFilter, Modifier.weight(1f))
                                                SelectChapterMatches(inlineQuery, inlineMatches, canUseChapters) { hits ->
                                                    if (inlineSearch?.mangaId == mangaId && inlineSearch?.query == inlineQuery) {
                                                        selectChapterMatches(hits)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    // A one-chapter work card already has the exact chapter and its actions.
                                    repeat(2) { index ->
                                        val searchSlot = (index == 0) == compactMatchBelowSearch
                                        key(searchSlot) { if (searchSlot) chapterFind() else workCard() }
                                    }
                                }
                            }
                            if (expanded && finding && inlineMatches == null) {
                                val rows = (pendingInlineCount + downloadChapterColumns - 1) / downloadChapterColumns
                                items(rows, contentType = { "download-chapter-placeholder" }) {
                                    Spacer(Modifier.height(96.dp * desktopScale))
                                }
                            } else if (expanded && !desktopSplit) {
                                // Resolve only the cells Compose asks for. Long works need no eager list of row chunks.
                                val hits = if (finding) inlineMatches.orEmpty() else null
                                val count = hits?.size ?: chapterIds.size
                                items(count = (count + downloadChapterColumns - 1) / downloadChapterColumns,
                                    key = { index ->
                                        val first = index * downloadChapterColumns
                                        "chapters:" + (hits?.get(first)?.id ?: chapterIds[first])
                                    }, contentType = { "download-chapter-grid" }) { index ->
                                    val start = index * downloadChapterColumns
                                    val end = minOf(start + downloadChapterColumns, count)
                                    Row(Modifier.fillMaxWidth().animateItem(
                                        fadeInSpec = if (motion && !finding) tween(MangaMotion.Quick) else null,
                                        placementSpec = if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null,
                                        fadeOutSpec = if (motion && !finding) tween(MangaMotion.Quick) else null
                                    ).padding(start = if (downloadChapterColumns == 1) 24.dp else 12.dp,
                                        end = 4.dp, top = 3.dp, bottom = 3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        for (cell in start until end) {
                                            val captured = hits?.get(cell) ?: entriesById.getValue(chapterIds[cell])
                                            key(captured.id, captured.createdAt) {
                                                val entry = liveDownload(captured, queue)
                                                Box(Modifier.weight(1f)) {
                                                    DownloadRemovalSwipe(listOf(entry), pageFilter, downloadScope,
                                                        enabled = active && pageFilter == filter && !managing &&
                                                            !desktop && pendingDeletion == null,
                                                        label = "删除 ${entry.chapter.title} 下载", onRemove = ::removeBySwipe) {
                                                        DownloadChapterRow(entry, managing, entry.id in selectedIds, refreshingIds,
                                                            onRead = { readFromQueue(entry, pageFilter) }, onSelect = { toggleSelection(listOf(entry)) },
                                                            onManage = { if (managing) toggleSelection(listOf(entry)) else {
                                                                managing = true; selectTasks(listOf(entry)) } },
                                                            onPause = { dispatchQueue(QueueCommand.PAUSE, listOf(it)) }, onRetry = { retrySelection(listOf(it)) },
                                                            onRemove = { pendingDeletion = DownloadTargetScope(listOf(entry), visibleFilter = pageFilter) },
                                                            active = active && pageFilter == filter,
                                                            onInspect = { inspectDownload(it, pageFilter, selectWork = false) },
                                                            enhancementTasks = enhancementTasks,
                                                            resumePage = resumePageNumber(entry, historyById[mangaId]))
                                                    }
                                                }
                                            }
                                        }
                                        repeat(downloadChapterColumns - (end - start)) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                            item(key = "space:$mangaId", contentType = "download-separator") {
                                Spacer(Modifier.animateItem(fadeInSpec = null,
                                    placementSpec = if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null,
                                    fadeOutSpec = null).height(8.dp))
                            }
                        }
                    }
                }
            }
            if (desktop) DesktopVerticalScrollbar(scrollFor(filter), Modifier.align(Alignment.CenterEnd).padding(top = listTop, bottom = bottomInset))
            }
            if (desktopSplit) {
                chapterPositions.SaveableStateProvider("${paneFilter.name}:${inspectedBook.orEmpty()}") {
                    DesktopDownloadChapterPane(
                        entries = inspectedChapters, queue = queue, alignedColumns = alignedChapters, managing = managing,
                        selectedIds = selectedIds, repository = repository, filter = paneFilter,
                        fieldRequest = if (desktopFindTarget == inspectedBook) desktopFindRequest else 0,
                        findActive = canUseChapters, onFind = requestDesktopFind,
                        refreshingIds = refreshingIds, history = inspectedBook?.let(historyById::get),
                        topPadding = listTop, bottomPadding = 32.dp + bottomInset,
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        onRead = { readFromQueue(it, paneFilter) }, onSelect = { toggleSelection(listOf(it)) },
                        onManage = { if (managing) toggleSelection(listOf(it)) else {
                            managing = true
                            selectTasks(listOf(it))
                        } },
                        onContextSelect = { selectFromChapterContext(it, paneFilter) },
                        onSelectMatches = { hits ->
                            if (inspectedBook == selectedWork(inspection?.mangaId)) selectChapterMatches(hits)
                        },
                        onRemove = { pendingDeletion = DownloadTargetScope(listOf(it), visibleFilter = paneFilter) },
                        onPause = { dispatchQueue(QueueCommand.PAUSE, listOf(it)) }, onRetry = { retrySelection(listOf(it)) },
                        onFindFocus = { chapterFieldFocused = it },
                        active = active, onInspect = { entry ->
                            if (entry.manga.id == selectedWork(inspection?.mangaId)) {
                                inspectDownload(entry, paneFilter, selectWork = true)
                            }
                        },
                        enhancementTasks = enhancementTasks,
                        inspection = if (inPane && inspectedTask != null) {
                            { key(shownInspection) { renderTaskDetails(inspectedTask, true) } }
                        } else null,
                    )
                }
            }
            }
            }
        }
        if (desktop) {
            val stackedTools = maxWidth < 840.dp * density.fontScale.coerceAtLeast(1f)
            DesktopManagementToolbar("下载", Modifier.align(Alignment.TopCenter)
                .onSizeChanged { headerHeightPx = it.height },
                navigation = navigation, minimumToolsWidth = 840.dp, horizontalInset = if (desktopSplit) 24.dp else contentInset) {
                FittedChoiceTabs(DownloadFilter.entries.map { it.label }, filter.ordinal, { index ->
                    selectFilter(DownloadFilter.entries[index])
                }, active, if (stackedTools) Modifier.width(410.dp * density.fontScale.coerceAtLeast(1f))
                    else Modifier.widthIn(max = 420.dp).weight(1f, fill = false), height = 36.dp)
                if (!stackedTools) Spacer(Modifier.weight(1f))
                if (!managing) TextButton(enabled = currentEntries.isNotEmpty(),
                    onClick = { managing = true; selectedTasks = emptyMap() }) { Text("选择") }
                queueActions(false)
            }
        } else Column(Modifier.align(Alignment.TopCenter).onSizeChanged { headerHeightPx = it.height }
            .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
            .padding(horizontal = 8.dp, vertical = 2.dp)) {
            PageTitleHeader("下载", backdrop, navigation,
                leadingWidth = filterWidth,
                leading = {
                    Spacer(Modifier.width(filterWidth).height(morphGlassTabHeight()))
                }, actions = {
                toolbar {
                    queueActions(compactImport)
                }
            })

        }

        if (!desktop) MorphGlassTabSelector(backdrop, filterChoices, filter.ordinal, filterWidth,
            maximumHeight = maxHeight,
            onToggle = { if (active) {
                pendingNetworkSettings = false
                pendingParallelSettings = false
                filterMenuExpanded = !filterMenuExpanded
                showQueueActions = false
            } },
            expanded = filterMenuExpanded && active, onDismiss = { filterMenuExpanded = false },
            onSelect = { index ->
                filterMenuExpanded = false
                selectFilter(DownloadFilter.entries[index])
            })
        Column(Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp + bottomInset),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (active) {
                val request = queueRequest
                CopyShelfValue(request) { shown ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val failedTask = shown.receipt.firstFailure
                        val failedVisible = failedTask != null && canUseChapters && !managing &&
                            entriesById[failedTask.id]?.let { current ->
                                matchesSelection(failedTask, current) && current.status == DownloadStatus.FAILED &&
                                    filter.includes(current.status) && !isRemoving(current) &&
                                    (!searching || current.manga.id in matchingBooks)
                            } == true
                        DownloadQueueFeedback(shown, entriesById, scopedPreparations, failureAction = if (failedVisible) {
                            { target ->
                                if (queueRequest === shown && store.queue.value.find(target.id)?.status == DownloadStatus.FAILED) {
                                    inspectDownload(target, paneFilter, selectWork = desktopSplit)
                                }
                            }
                        } else null) {
                            if (queueRequest === shown) queueRequest = null
                        }
                    }
                }
            }
            MangaSnackbarHost(snackbar)
        }
        // Keep the modal host composed through a resize so its exit and settings handoff can settle.
        renderTaskDetails(if (inPane) null else inspectedTask, false)
    }

    NetworkDownloadDialog(showNetworkSettings && active, backdrop, { showNetworkSettings = false },
        repository = repository as? dev.mangaflow.data.UnifiedMangaRepository,
        initialScene = NetworkDownloadScene.CATEGORIES)
    if (retainAfterFirstOpen(showParallelSettings)) ExperienceSettingsDialog(
        visible = showParallelSettings && active, backdrop = backdrop,
        onDismiss = { showParallelSettings = false }, start = ExperienceSettingsStart.DOWNLOAD_PARALLELISM)

    key(downloadScope) {
        val request = pendingDeletion?.takeIf { active && !queueActionsPresent && !showQueueActions && it.targets.isNotEmpty() }
        ActionPromptDialog(prompt = remember(request) { request?.removalPrompt() }, backdrop = backdrop,
            onDismiss = { if (pendingDeletion === request) pendingDeletion = null },
            onRemove = {
                if (request != null && pendingDeletion === request) {
                    pendingDeletion = null
                    removeWithUndo(request)
                }
            })
    }

    LocalComicPicker(visible = showImportSources && localImportAllowed && !queueActionsPresent && active,
        allowed = localImportAllowed && !importBusy, desktop = desktop, backdrop = backdrop, scopeKey = importScope,
        originalChapter = originalChapter, onDismiss = { showImportSources = false }) { pending ->
        originalChapter = null
        importError = null
        pendingImport = pending
    }

    EnhancementCenterPanel(visible = showEnhancement && active, backdrop = backdrop,
        initialContent = enhancementContent, allowMediaSwitch = false, onDismiss = { showEnhancement = false }, onClosed = {
            val returnTo = qualityReturn
            qualityReturn = null
            if (returnTo != null && resolveInspection(returnTo) != null) inspection = returnTo.copy()
        })

    LocalImportDetailsDialog(
        pending = pendingImport.takeIf { localImportAllowed && active },
        store = store,
        localBooks = remember(pendingImport != null, localImportAllowed, visibleEntries) {
            if (pendingImport == null || !localImportAllowed) emptyMap() else visibleEntries.asSequence()
                .filter { it.manga.sourceUrl == LOCAL_SOURCE_URL }
                .groupBy { it.manga.title.trim().take(120).lowercase() }
        },
        busy = importBusy,
        error = importError,
        backdrop = backdrop,
        allowed = localImportAllowed,
        onDismiss = {
            pendingImport?.source?.documents()?.let(::releasePickedDocuments)
            pendingImport = null
            importError = null
        },
        onConfirm = ::importLocal,
    )

}

@Composable
private fun ChapterPreparationRow(
    state: ChapterPreparationState,
    backdrop: HazeState,
    active: Boolean,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRetryUsingLatestRoute: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val failed = state.phase == ChapterPreparationPhase.FAILED
    val missingOriginalRoute = failed && state.route == null
    val committing = state.phase == ChapterPreparationPhase.COMMITTING
    var retryMenu by remember(state.id, state.generation) { mutableStateOf(false) }
    var retryPresent by remember(state.id, state.generation) { mutableStateOf(false) }
    LaunchedEffect(active, failed) { if (!active || !failed) retryMenu = false }
    val sourceId = remember(state.manga.id, state.chapter) {
        runCatching { dev.mangaflow.data.SourceKeys.decodeChapter(
            dev.mangaflow.data.chapterSourceMangaId(state.manga.id, state.chapter), state.chapter.id).sourceId
        }.getOrDefault(state.chapter.sourceId)
    }
    val source = dev.mangaflow.data.sourceDisplayName(sourceId)
    val status = when (state.phase) {
        ChapterPreparationPhase.WAITING -> state.error.ifBlank { "等待准备" }
        ChapterPreparationPhase.PREPARING -> "正在获取图片列表"
        ChapterPreparationPhase.COMMITTING -> "正在加入下载"
        ChapterPreparationPhase.FAILED -> "准备失败"
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            when (state.phase) {
                ChapterPreparationPhase.WAITING -> Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp),
                    tint = colors.onSurfaceVariant)
                ChapterPreparationPhase.FAILED -> Icon(Icons.Outlined.Info, null, Modifier.size(18.dp),
                    tint = colors.error)
                else -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp,
                    color = colors.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(state.manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(state.chapter.title + " · " + source, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status + (state.route?.let { " · " + downloadRouteLabel(it.mode) } ?: ""),
                style = MaterialTheme.typography.labelSmall,
                color = if (failed) colors.error else colors.onSurfaceVariant)
            if (failed && state.error.isNotBlank()) Text(state.error, style = MaterialTheme.typography.bodySmall,
                color = colors.error)
            if (missingOriginalRoute) Text("没有可重用的原线路。可选择「使用当前设置重试」。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Box(Modifier.width(if (failed || retryPresent) 44.dp else 0.dp).height(44.dp)) {
            if (!failed && !retryPresent && !retryMenu) return@Box
            val trigger = remember(state.id, state.generation) { FocusRequester() }
            var restoreFocus by remember(state.id, state.generation) { mutableStateOf(false) }
            if (restoreFocus && !retryMenu) LaunchedEffect(Unit) {
                if (active && failed) trigger.requestFocus()
                restoreFocus = false
            }
            if (failed) MotionIconButton(onClick = { retryMenu = !retryMenu }, enabled = active,
                modifier = Modifier.size(48.dp).focusRequester(trigger), tooltip = "选择重试线路".takeUnless { retryMenu }) {
                Icon(Icons.Outlined.Refresh, "选择 ${state.chapter.title} 的重试线路", Modifier.size(20.dp), tint = colors.error)
            }
            if (retryMenu || retryPresent) AnchoredActionMenu(
                visible = retryMenu && failed && active,
                actions = listOf(
                    ActionMenuEntry(if (missingOriginalRoute) "原线路未记录" else "原线路重试",
                        enabled = failed && active && state.route != null,
                        icon = Icons.Outlined.Refresh, onClick = onRetry),
                    ActionMenuEntry("使用当前设置重试", enabled = failed && active,
                        icon = Icons.Outlined.Tune, onClick = onRetryUsingLatestRoute),
                ),
                backdrop = backdrop, onDismiss = { retryMenu = false },
                onPresenceChange = { retryPresent = it }, maximumWidth = 240.dp,
                onKeyboardDismiss = { retryMenu = false; restoreFocus = true },
            )
        }
        MotionIconButton(onClick = onCancel, enabled = active && !committing, modifier = Modifier.size(48.dp),
            tooltip = if (committing) "加入下载后可暂停" else if (failed) "移除准备记录" else "取消准备") {
            Icon(Icons.Outlined.Close,
                if (committing) "正在加入下载" else if (failed) "移除准备记录" else "取消准备 ${state.chapter.title}",
                Modifier.size(18.dp), tint = colors.onSurfaceVariant.copy(alpha = if (committing) .35f else 1f))
        }
    }
}

@Composable
private fun FailedDownloadGroups(
    failures: List<DownloadEntry>, enabled: Boolean, onInspect: (DownloadEntry) -> Unit,
    onSelect: (List<DownloadEntry>) -> Unit,
) {
    val groups = remember(failures) {
        failures.groupBy { task ->
            when {
                task.manga.sourceUrl == LOCAL_SOURCE_URL -> "本地文件异常"
                task.needsSourceRefresh -> "需要刷新来源"
                task.routingError -> "线路不可用"
                else -> task.progress.failureReason?.label ?: "其他失败"
            }
        }.entries.sortedByDescending { it.value.size }
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        groups.forEach { (reason, tasks) ->
            val first = tasks.first()
            val keys = remember(tasks) { tasks.map(::DownloadRunIdentity) }
            key(reason, keys) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val interaction = remember { MutableInteractionSource() }
                    Column(Modifier.weight(1f).clickable(enabled = enabled, interactionSource = interaction,
                        indication = null, role = Role.Button,
                        onClickLabel = "查看 ${first.chapter.title} 的失败详情", onClick = { onInspect(first) })
                        .motionPress(interaction, enabled = enabled, pressedScale = .99f)
                        .heightIn(min = 48.dp).padding(vertical = 6.dp), verticalArrangement = Arrangement.Center) {
                        Text(mangaNumberText("$reason · ${tasks.size} 话"), style = MaterialTheme.typography.labelLarge,
                            color = colors.error)
                        Text("${first.manga.title} · ${first.chapter.title}", style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { onSelect(tasks) }, enabled = enabled,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (tasks.size > 1) "选择这组" else "选择")
                    }
                }
            }
        }
    }
}

/** Counts are scoped to the visible directory. A queue command never stands for a saved chapter. */
private data class DownloadGroupCount(
    val phase: DownloadStatus, val count: Int, val title: String, val tab: DownloadFilter,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadBreakdown(
    phases: List<DownloadGroupCount>, total: Int, filter: DownloadFilter, enabled: Boolean,
    onFilter: (DownloadFilter) -> Unit,
) {
    if (total <= 0 || phases.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val palette = phases.map { downloadStatusColor(it.phase) }
    // One segment per chapter state. No interpolation between bytes, original pages and whole chapters.
    Spacer(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).clip(RoundedCornerShape(50)).drawBehind {
        val gap = 2.dp.toPx().coerceAtMost(size.width / (2f * phases.size))
        val unit = (size.width - gap * (phases.size - 1)) / total
        var offset = 0f
        phases.forEachIndexed { index, group ->
            val width = group.count * unit
            val start = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl)
                size.width - offset - width else offset
            drawRect(palette[index], Offset(start, 0f), Size(width, size.height))
            offset += width + gap
        }
    })
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        phases.forEachIndexed { index, group -> key(group.phase) {
            val interaction = remember { MutableInteractionSource() }
            val target = group.tab.takeIf { it != filter && (it != DownloadFilter.ACTIVE || filter == DownloadFilter.ALL) }
            val link = if (target == null) Modifier else Modifier.clip(RoundedCornerShape(8.dp)).clickable(
                enabled = enabled, role = Role.Button, onClickLabel = "查看${target.label}",
                interactionSource = interaction, indication = null, onClick = { onFilter(target) },
            ).motionPress(interaction, enabled = enabled)
            Row(link.widthIn(min = 48.dp).heightIn(min = 48.dp).semantics(mergeDescendants = true) {
                contentDescription = "${group.title} ${group.count} 话"
            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(6.dp).background(palette[index], RoundedCornerShape(50)))
                MotionSwap(group.count) { number ->
                    Text(mangaNumberText(number.toString()), style = mangaMetricValueStyle(19.sp, 26.sp),
                        color = colors.onSurface)
                }
                Text(group.title, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadQueueSummary(
    chapters: Int, queue: State<DownloadQueueSnapshot>, works: Int, searching: Boolean,
    filter: DownloadFilter, onFilter: (DownloadFilter) -> Unit, enabled: Boolean,
    paused: Int, failed: Int, saved: Int,
    transfers: List<DownloadEntry>, pausable: List<DownloadEntry>, resumable: List<DownloadEntry>, retryable: List<DownloadEntry>,
    onPause: () -> Unit, onResume: () -> Unit, onRetry: () -> Unit, onPick: (List<DownloadEntry>) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (running, queued, waiting) = if (transfers.isEmpty()) DownloadActivityCounts() else {
        // Keep byte samples out of the stable directory and update this subtree only when a count changes.
        val activity by remember(transfers, queue) {
            derivedStateOf(structuralEqualityPolicy()) { downloadActivityCounts(transfers, queue.value) }
        }
        activity
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    Column(Modifier.fillMaxWidth().padding(start = if (desktop) 8.dp else 0.dp,
        top = if (desktop) 12.dp else 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (searching) "匹配的下载" else "下载队列", Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Text(mangaNumberText("$works 部 · $chapters 话"), style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
        }
        if (filter == DownloadFilter.PAUSED && resumable.isNotEmpty()) {
            val caption = remember(resumable) {
                var bytes = 0L
                var pages = 0L
                var missing = 0L
                var known = true
                for (row in resumable) {
                    bytes += row.downloadedBytes
                    pages += row.completedPages
                    if (row.totalPages <= 0 || row.completedPages !in 0..row.totalPages) known = false
                    else missing += row.totalPages - row.completedPages
                }
                val tail = if (known) "待补 $missing 页" else "总页数待确认"
                "可续传 ${resumable.size} 话 · $tail\n已存 $pages 页原图 · ${downloadBytes(bytes)}"
            }
            Text(mangaNumberText(caption), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
        }
        val phases = remember(running, queued, waiting, paused, failed, saved) {
            listOf(
                DownloadGroupCount(DownloadStatus.COMPLETED, saved, "已保存", DownloadFilter.SAVED),
                DownloadGroupCount(DownloadStatus.RUNNING, running, "进行中", DownloadFilter.ACTIVE),
                DownloadGroupCount(DownloadStatus.QUEUED, queued, "排队", DownloadFilter.ACTIVE),
                DownloadGroupCount(DownloadStatus.WAITING, waiting, "等待", DownloadFilter.ACTIVE),
                DownloadGroupCount(DownloadStatus.PAUSED, paused, "暂停", DownloadFilter.PAUSED),
                DownloadGroupCount(DownloadStatus.FAILED, failed, "失败", DownloadFilter.FAILED),
            ).filter { it.count > 0 }
        }
        if (filter != DownloadFilter.FAILED && filter != DownloadFilter.PAUSED)
            DownloadBreakdown(phases, chapters, filter, enabled, onFilter)
        // Pause, resume and retry operate on disjoint snapshots. Mixed queues keep all applicable actions.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
            val action: @Composable (String, List<DownloadEntry>, () -> Unit) -> Unit = { label, targets, click ->
                if (targets.isNotEmpty()) {
                    // If a task is replaced while a finger is down, do not apply the old press to its successor.
                    val runs = remember(targets) { targets.map(::DownloadRunIdentity) }
                    key(label, runs) {
                        TextButton(onClick = click, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp)) {
                            Text(mangaNumberText("$label ${targets.size} 话"), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            action("暂停", pausable, onPause)
            if (filter == DownloadFilter.PAUSED && resumable.size > 1) {
                val near = remember(resumable) {
                    resumable.filter { row ->
                        row.completedPages > 0 && row.totalPages - row.completedPages in 1..3 &&
                            !row.needsSourceRefresh && !row.routingError
                    }
                }
                if (near.size < resumable.size)
                    action("预选仅差 1–3 页的", near) { onPick(near) }
            }
            action("继续", resumable, onResume)
            if (filter == DownloadFilter.FAILED && retryable.size > 1) {
                val interrupted = remember(retryable) {
                    retryable.filter { row ->
                        !row.needsSourceRefresh && !row.routingError &&
                            (row.progress.failureReason == DownloadFailureReason.NETWORK ||
                                row.progress.failureReason == DownloadFailureReason.TIMEOUT)
                    }
                }
                if (interrupted.size < retryable.size)
                    action("预选断网或超时的", interrupted) { onPick(interrupted) }
            }
            action("重试失败的", retryable, onRetry)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun LocalImportChoice(
    icon: ImageVector,
    title: String,
    detail: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val compact = platformKind == PlatformKind.DESKTOP && !LocalTouchExplorationEnabled.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .motionPress(interaction, enabled = enabled, pressedScale = .985f)
        .heightIn(min = if (compact) 40.dp else 52.dp).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(if (compact) 18.dp else 22.dp), tint = colors.onSurfaceVariant)
        Text(title, Modifier.weight(1f), style = if (compact) MaterialTheme.typography.bodyMedium
            else MaterialTheme.typography.bodyLarge, color = colors.onSurface)
        Text(detail, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp),
            tint = colors.onSurfaceVariant.copy(alpha = .65f))
    }
}


private data class DownloadResumePoint(val entry: DownloadEntry, val label: String)

// No cover requests or history scans per row. The ordinary reader still owns offsets and panel restoration.
private fun offlineResumePoints(
    completed: List<DownloadEntry>, history: Map<String, ReadingProgress>,
): List<DownloadResumePoint> {
    if (history.isEmpty()) return emptyList()
    return completed.asSequence().filter { entry ->
        entry.totalPages > 0 && entry.completedPages == entry.totalPages &&
            resumePageNumber(entry, history[entry.manga.id]) != null
    }.distinctBy { it.manga.id }.sortedByDescending { history.getValue(it.manga.id).updatedAt }
        .take(6).map { entry ->
            val page = history.getValue(entry.manga.id).pageIndex + 1
            DownloadResumePoint(entry, "${entry.chapter.title} · 第 $page 页")
        }.toList()
}

@Composable
private fun OfflineResumeShelf(
    points: List<DownloadResumePoint>, enabled: Boolean, modifier: Modifier, onRead: (DownloadEntry) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        val width = (if (points.size == 1) maxWidth else maxWidth * .90f).coerceAtMost(326.dp * scale)
        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(points, key = { it.entry.id }) { point ->
                val entry = point.entry
                key(DownloadRunIdentity(entry)) {
                    val interaction = remember { MutableInteractionSource() }
                    Row(Modifier.width(width).clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction,
                            indication = null, onClickLabel = "继续阅读 ${entry.manga.title}", onClick = { onRead(entry) })
                        .motionPress(interaction, enabled = enabled, pressedScale = .985f)
                        .background(colors.primaryContainer.copy(alpha = .72f))
                        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("离线续读", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                            Text(entry.manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                                style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(mangaNumberText(point.label), style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(22.dp), tint = colors.primary)
                    }
                }
            }
        }
    }
}

private fun resumePageNumber(entry: DownloadEntry, history: ReadingProgress?): Int? {
    if (history == null || history.manga.id != entry.manga.id || history.manga.sourceId != entry.manga.sourceId ||
        entry.chapter.id != history.chapterId || history.pageIndex !in 0 until history.pageCount ||
        entry.totalPages > 0 && history.pageIndex >= entry.totalPages) return null
    return history.pageIndex + 1
}

private fun downloadResumePoint(entries: List<DownloadEntry>, history: ReadingProgress?): DownloadResumePoint? {
    if (history == null) return null
    val entry = entries.firstOrNull {
        it.manga.id == history.manga.id && it.manga.sourceId == history.manga.sourceId && it.chapter.id == history.chapterId
    } ?: return null
    val page = resumePageNumber(entry, history)?.let { " · 第 $it 页" }.orEmpty()
    return DownloadResumePoint(entry, "上次读到 ${entry.chapter.title}$page")
}

private fun downloadReadingTarget(entries: List<DownloadEntry>): DownloadEntry? =
    entries.firstOrNull { it.status == DownloadStatus.COMPLETED }
        ?: entries.firstOrNull { it.completedPages > 0 }
        ?: entries.firstOrNull()

/** A selected work's real chapters stay beside the queue on wide desktop windows. */
@Composable
private fun DesktopDownloadChapterPane(
    entries: List<DownloadEntry>,
    queue: State<DownloadQueueSnapshot>,
    alignedColumns: Boolean,
    repository: MangaRepository,
    filter: DownloadFilter,
    fieldRequest: Int,
    findActive: Boolean,
    onFind: () -> Unit,
    managing: Boolean,
    selectedIds: Set<String>,
    refreshingIds: Set<String>,
    history: ReadingProgress?,
    topPadding: Dp,
    bottomPadding: Dp,
    modifier: Modifier,
    onRead: (DownloadEntry) -> Unit,
    onSelect: (DownloadEntry) -> Unit,
    onManage: (DownloadEntry) -> Unit,
    onContextSelect: (DownloadEntry) -> Unit,
    onSelectMatches: (List<DownloadEntry>) -> Unit,
    onRemove: (DownloadEntry) -> Unit,
    onPause: (DownloadEntry) -> Unit,
    onRetry: (DownloadEntry) -> Unit,
    active: Boolean,
    onInspect: (DownloadEntry) -> Unit,
    enhancementTasks: DownloadEnhancements,
    inspection: (@Composable () -> Unit)?,
    onFindFocus: (Boolean) -> Unit,
) {
    val workId = entries.firstOrNull()?.manga?.id
    val resume = remember(entries, history) { downloadResumePoint(entries, history) }
    val chapterList = rememberLazyListState()
    var query by remember(workId) { mutableStateOf("") }
    val search = if (managing) "" else query.trim()
    val results = if (query.isBlank()) null else remember(query.trim()) { LazyListState() }
    val scroll = if (managing) chapterList else results ?: chapterList
    val canFind = entries.size >= 6 || search.isNotEmpty()
    val visible = matchingDownloadChapters(entries, search)
    val colors = MaterialTheme.colorScheme
    val keys = rememberKeyboardNavigation()
    val statusFocus = remember { FocusRequester() }
    var returnToTask by remember { mutableStateOf<DownloadInspection?>(null) }
    val taskAnchor = returnToTask
    val anchorIndex = if (findActive && taskAnchor != null && visible != null) visible.indexOfFirst(taskAnchor::matches) else -1
    LaunchedEffect(taskAnchor, anchorIndex, findActive, visible != null) {
        if (taskAnchor != null && findActive && visible != null) {
            if (anchorIndex >= 0 && keys()) {
                if (scroll.layoutInfo.visibleItemsInfo.none { it.key == taskAnchor.id }) scroll.scrollToItem(anchorIndex)
                withFrameNanos { }
                if (keys()) runCatching { statusFocus.requestFocus() }
            }
            returnToTask = null
        }
    }
    fun inspect(entry: DownloadEntry) {
        returnToTask = if (keys()) DownloadInspection(filter, entry) else null
        onInspect(entry)
    }
    Column(modifier.onPreviewKeyEvent { event ->
        if (findActive && !managing && entries.size >= 6 && event.type == KeyEventType.KeyDown &&
            (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.F) {
            onFind()
            true
        } else false
    }.padding(start = if (alignedColumns) 28.dp else 18.dp, end = if (alignedColumns) 28.dp else 16.dp, top = topPadding)) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            entries.firstOrNull()?.manga?.let { manga ->
                val cover = Modifier.size(if (alignedColumns) 58.dp else 44.dp, if (alignedColumns) 80.dp else 61.dp)
                    .mangaCoverCard(7.dp, shadowRadius = 3.dp)
                if (manga.sourceUrl == LOCAL_SOURCE_URL)
                    coil3.compose.AsyncImage(manga.coverUrl, null, cover, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                else MangaCover(manga, repository, cover)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entries.firstOrNull()?.manga?.title.orEmpty(),
                    fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), style = if (alignedColumns) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (inspection == null && search.isNotEmpty()) {
                    DownloadChapterSearchStatus(visible, filter)
                } else {
                    val summary = remember(entries) {
                        val saved = entries.count { it.status == DownloadStatus.COMPLETED }
                        "已保存 $saved / ${entries.size} 话 · ${downloadedSizeLabel(entries)}"
                    }
                    Text(mangaNumberText(summary), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (resume != null && !managing && inspection == null) Text(mangaNumberText(resume.label),
                        style = MaterialTheme.typography.labelMedium, color = colors.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (inspection == null && search.isNotEmpty()) {
                SelectChapterMatches(search, visible, findActive) { hits ->
                    if (query.trim() == search) onSelectMatches(hits)
                }
            } else if (entries.isNotEmpty() && !managing && inspection == null) TextButton(
                onClick = { (resume?.entry ?: downloadReadingTarget(entries))?.let(onRead) },
                modifier = Modifier.heightIn(min = 48.dp), enabled = findActive) {
                Text(if (resume != null) "继续阅读" else "阅读")
            }
        }
        if (inspection == null && canFind && !managing) {
            DisposableEffect(workId) { onDispose { onFindFocus(false) } }
            val firstMatch = visible?.firstOrNull()?.takeIf { !managing && search.isNotEmpty() }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ChapterSearchField(query, { query = it }, fieldRequest, findActive && !managing,
                    modifier = Modifier.weight(1f).onFocusChanged { onFindFocus(it.hasFocus) }.focusGroup(),
                    shortcut = chapterSearchEscape(findActive && !managing && query.isNotEmpty()) { query = "" },
                    openMatchKey = firstMatch?.let { filter to DownloadRunIdentity(it) },
                    onOpenMatch = firstMatch?.let { entry -> { if (query.trim() == search) inspect(entry) } },
                    showFindShortcut = true, acceptNumpadEnter = true)
                if (resume != null && search.isEmpty()) key(DownloadRunIdentity(resume.entry), findActive) {
                    val locate = rememberCoroutineScope()
                    val motion = LocalMotionEnabled.current
                    MotionIconButton(enabled = findActive, modifier = Modifier.size(48.dp),
                        tooltip = "定位上次阅读", onClick = {
                            val index = entries.indexOfFirst { it.id == resume.entry.id }
                            if (index >= 0) locate.launch {
                                if (motion) scroll.animateScrollToItem(index) else scroll.scrollToItem(index)
                            }
                        }) {
                        Icon(Icons.Outlined.MyLocation, "定位上次阅读", Modifier.size(18.dp))
                    }
                }
            }
        }
        if (alignedColumns && inspection == null) {
            Row(Modifier.fillMaxWidth().padding(start = 13.dp, end = 4.dp, top = 14.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("章节", Modifier.weight(1.1f), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text("下载状态", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text("操作", Modifier.width(76.dp), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (inspection != null) {
                Box(Modifier.fillMaxSize().padding(top = 10.dp, bottom = bottomPadding)) { inspection() }
            } else if (visible != null) {
                LazyColumn(Modifier.fillMaxSize(), state = scroll,
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottomPadding),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(visible, key = DownloadEntry::id, contentType = { "desktop-download-chapter" }) { captured ->
                        val entry = liveDownload(captured, queue)
                        DownloadChapterRow(entry, managing, entry.id in selectedIds, refreshingIds,
                            onRead = { onRead(entry) }, onSelect = { onSelect(entry) },
                            onManage = { onManage(entry) }, onPause = onPause, onRetry = onRetry,
                            onRemove = { onRemove(entry) }, active = active, onInspect = ::inspect,
                            statusFocus = statusFocus.takeIf { taskAnchor?.matches(entry) == true },
                            enhancementTasks = enhancementTasks, alignedStatus = alignedColumns,
                            onContextSelect = onContextSelect, resumePage = resumePageNumber(entry, history))
                    }
                }
                DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd))
            }
        }
    }
}


private class LocalPickerRequest(val original: DownloadEntry?)

/** The platform callback may return long after the request, or even after the
 * previous profile closed. Only that choice can own the selected documents. */
@Composable
private fun LocalComicPicker(visible: Boolean, allowed: Boolean, desktop: Boolean, backdrop: HazeState,
    scopeKey: Any, originalChapter: DownloadEntry?, onDismiss: () -> Unit,
    onPicked: (PendingLocalImport) -> Unit) {
    var request by remember(scopeKey) { mutableStateOf<LocalPickerRequest?>(null) }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    DisposableEffect(scopeKey) { onDispose { request = null } }
    fun begin(): Boolean {
        if (!visible || !allowed || request != null) return false
        request = LocalPickerRequest(originalChapter)
        onDismiss()
        return true
    }
    fun picked(source: LocalImportSource?) {
        val receipt = request
        request = null
        if (source == null) return
        if (receipt == null || !allowed) {
            releasePickedDocuments(source.documents())
            return
        }
        val original = receipt.original
        val initialTitle = if (source is LocalImportSource.Images) "本地漫画" else ""
        onPicked(PendingLocalImport(source, original?.manga?.title ?: initialTitle,
            original?.chapter?.title ?: "第 1 话", repair = original))
    }
    val archivePicker = rememberOpenDocumentPicker { uri -> picked(uri?.let { LocalImportSource.Archive(it) }) }
    val pdfPicker = rememberOpenDocumentPicker { uri -> picked(uri?.let { LocalImportSource.Pdf(it) }) }
    val imagePicker = rememberMultipleDocumentPicker { uris ->
        picked(uris.takeIf { it.isNotEmpty() }?.let { LocalImportSource.Images(it.distinct()) })
    }
    val folderPicker = rememberFolderPicker { uri -> picked(uri?.let { LocalImportSource.Folder(it) }) }
    var browsing by remember(visible, scopeKey, originalChapter, allowed) { mutableStateOf(false) }
    if (browsing) DriveBookPicker(novel = false, onDismiss = { browsing = false }) { book ->
        if (browsing && visible && allowed && request == null) {
            browsing = false
            onDismiss()
            val initial = book.name.substringBeforeLast('.').trim().take(120).ifBlank { "本地漫画" }
            onPicked(PendingLocalImport(LocalImportSource.Drive(book), originalChapter?.manga?.title ?: initial,
                originalChapter?.chapter?.title ?: "第 1 话", repair = originalChapter))
        }
    }
    MotionDialog(visible = visible && !browsing,
        onDismissRequest = onDismiss, maximumWidth = if (desktop) 416.dp else MangaLayout.PanelWidth) {
        FloatingPanel(Modifier.fillMaxWidth(), backdrop, cornerRadius = 24.dp) {
            var showFormats by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.height)
                .verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (originalChapter == null) "导入漫画" else "选择原件",
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    MotionIconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, "取消导入", Modifier.size(20.dp), tint = secondary)
                    }
                }
                originalChapter?.let { original ->
                    Text("《${original.manga.title}》 · ${original.chapter.title} · ${original.totalPages} 页",
                        style = MaterialTheme.typography.bodySmall, color = secondary)
                }
                LocalImportChoice(Icons.Outlined.Inventory2, "压缩包", "CBZ · ZIP", enabled = visible && request == null) {
                    if (!begin()) return@LocalImportChoice
                    archivePicker.launch(arrayOf(
                        "application/zip", "application/x-zip-compressed", "application/x-cbz",
                        "application/vnd.comicbook+zip", "application/octet-stream",
                    ))
                }
                if (localPdfImportSupported) LocalImportChoice(Icons.Outlined.PictureAsPdf, "PDF", "按原页序", enabled = visible && request == null) {
                    if (!begin()) return@LocalImportChoice
                    pdfPicker.launch(arrayOf("application/pdf"))
                }
                LocalImportChoice(Icons.Outlined.Collections, "图片", "多选", enabled = visible && request == null) {
                    if (!begin()) return@LocalImportChoice
                    imagePicker.launch(arrayOf("image/*"))
                }
                LocalImportChoice(Icons.Outlined.FolderOpen, "文件夹", if (originalChapter == null) "合并或按目录分话" else "原章节图片目录", enabled = visible && request == null) {
                    if (!begin()) return@LocalImportChoice
                    folderPicker.launch(null)
                }
                if (platformKind != PlatformKind.IOS) LocalImportChoice(Icons.Outlined.CloudQueue,
                    "网盘原件", "WebDAV · OpenList", enabled = visible && allowed && request == null && !browsing) {
                    if (visible && allowed && request == null) browsing = true
                }
                TextButton(onClick = { showFormats = !showFormats }) {
                    Icon(Icons.Outlined.Info, null, Modifier.size(16.dp), tint = secondary)
                    Spacer(Modifier.width(6.dp))
                    Text("格式说明", style = MaterialTheme.typography.labelMedium, color = secondary)
                }
                if (showFormats) Text(
                    when {
                        originalChapter != null -> "请选择这一话的完整原件，页数、顺序和内容需与导入时一致。"
                        localPdfImportSupported -> "按文件名自然排序。文件夹可按目录分话，PDF 按原页序保存为图片。原件保留。"
                        else -> "图片按文件名自然排序。文件夹可以合并或按目录分话，原件保留。"
                    },
                    style = MaterialTheme.typography.bodySmall, color = secondary)
            }
        }
    }
}

@Composable
private fun LocalImportDetailsDialog(
    pending: PendingLocalImport?,
    store: DownloadStore,
    localBooks: Map<String, List<DownloadEntry>>,
    busy: Boolean,
    error: String?,
    backdrop: HazeState,
    allowed: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (PendingLocalImport, String, String, ReviewedFolder?) -> Unit,
) {
    var retained by remember { mutableStateOf(pending) }
    SideEffect { if (pending != null) retained = pending }
    val displayed = pending ?: retained ?: return
    var mangaTitle by remember(displayed.owner) { mutableStateOf(displayed.mangaTitle.take(120)) }
    var chapterTitle by remember(displayed.owner) { mutableStateOf(displayed.chapterTitle) }
    var userNamed by remember(displayed.owner) { mutableStateOf(false) }
    val context = LocalContext.current
    // Cloud-backed document providers can block even for a display name. Never write
    // the eventual response over a title the user has started editing.
    LaunchedEffect(pending?.owner, context) {
        val input = pending?.source ?: return@LaunchedEffect
        if (userNamed || mangaTitle.isNotBlank()) return@LaunchedEffect
        val name = withContext(Dispatchers.IO) {
            val uri = input.documents().singleOrNull() ?: return@withContext ""
            val label = documentName(context, uri)
            if (input is LocalImportSource.Folder) label else label.substringBeforeLast('.')
        }
        if (!userNamed && mangaTitle.isBlank()) mangaTitle = name.trim().ifBlank { "本地漫画" }.take(120)
    }
    var showStorageNote by remember(displayed.owner) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val folder = displayed.source as? LocalImportSource.Folder
    val review = rememberFolderImportReview(displayed.owner, store, folder?.uri, pending != null && allowed)
    val original = displayed.repair
    val canSubmit = allowed && !busy && pending === displayed && mangaTitle.isNotBlank() &&
        (original == null || !review.split) &&
        (review.split || chapterTitle.isNotBlank()) && (folder == null || review.ready)
    val normalizedTitle = mangaTitle.trim().take(120).lowercase()
    val existing = localBooks[normalizedTitle].orEmpty()
    val titles = remember(existing) { existing.mapTo(mutableSetOf()) { it.chapter.title.trim().lowercase() } }
    val duplicate = chapterTitle.trim().lowercase() in titles
    val suggestedChapter = remember(existing, titles) {
        var number = (existing.maxOfOrNull { it.chapter.index } ?: -1) + 2
        while ("第 $number 话" in titles) number++
        "第 $number 话"
    }
    val sourceIcon = when (displayed.source) {
        is LocalImportSource.Drive -> Icons.Outlined.CloudQueue
        is LocalImportSource.Archive -> Icons.Outlined.Inventory2
        is LocalImportSource.Pdf -> Icons.Outlined.PictureAsPdf
        is LocalImportSource.Images -> Icons.Outlined.Collections
        is LocalImportSource.Folder -> Icons.Outlined.FolderOpen
    }
    val sourceLabel = when (displayed.source) {
        is LocalImportSource.Drive -> "网盘 · ${displayed.source.book.name} · ${downloadBytes(displayed.source.book.size)}"
        is LocalImportSource.Archive -> "CBZ / ZIP"
        is LocalImportSource.Pdf -> "PDF · 按原页序"
        is LocalImportSource.Images -> "${displayed.source.uris.size} 张图片"
        is LocalImportSource.Folder -> "图片文件夹"
    }
    fun submit() {
        if (canSubmit) {
            focus.clearFocus(force = true)
            onConfirm(displayed, mangaTitle, chapterTitle, review.selection)
        }
    }
    MotionDialog(visible = pending != null, onDismissRequest = onDismiss,
        maximumWidth = if (platformKind == PlatformKind.DESKTOP) 456.dp else MangaLayout.PanelWidth) {
        FloatingPanel(Modifier.fillMaxWidth(), backdrop, cornerRadius = 24.dp) {
            Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.height)
                .verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (original == null) "导入漫画" else "修复本地章节", style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(sourceIcon, null, Modifier.size(15.dp), tint = colors.onSurfaceVariant)
                            Text(sourceLabel, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    MotionIconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, "取消导入", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    }
                }
                if (original != null) {
                    Text("《${original.manga.title}》 · ${original.chapter.title}",
                        style = MaterialTheme.typography.titleSmall)
                    Text("按原顺序核对 ${original.totalPages} 页。全部匹配后仅补回损坏或缺失的页面，保留阅读进度。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                } else LocalImportNameField("漫画", mangaTitle, !busy, if (review.split) ImeAction.Done else ImeAction.Next,
                    onChange = { userNamed = true; mangaTitle = it.take(120) },
                    onAction = { if (review.split) focus.clearFocus() else focus.moveFocus(FocusDirection.Next) })
                if (folder != null) FolderImportChoices(review, titles, !busy && pending === displayed, allowSplit = original == null)
                if (original == null && !review.split) LocalImportNameField("章节", chapterTitle, !busy, ImeAction.Done,
                    onChange = { chapterTitle = it.take(120) }, onAction = ::submit)
                if (original == null && existing.isNotEmpty()) {
                    Text(mangaNumberText(if (duplicate && !review.split) "本书已有同名章节，继续导入将另存一话。"
                        else "将追加到《${existing.first().manga.title}》 · 已有 ${existing.size} 话"),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (duplicate && !review.split) colors.error else colors.onSurfaceVariant)
                    if (!review.split && chapterTitle != suggestedChapter) TextButton(
                        enabled = !busy && pending != null, modifier = Modifier.heightIn(min = 48.dp),
                        onClick = { chapterTitle = suggestedChapter },
                    ) { Text(mangaNumberText("填入「$suggestedChapter」")) }
                } else if (original == null && localBooks.isNotEmpty()) {
                    val latest = localBooks.values.first().first().manga.title
                    TextButton(enabled = !busy && pending != null, modifier = Modifier.heightIn(min = 48.dp),
                        onClick = { userNamed = true; mangaTitle = latest }) {
                        Text("沿用上次书名 · $latest", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!allowed) Text("本地导入保存在普通分区",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = colors.error)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = !busy, onClick = { showStorageNote = !showStorageNote }) {
                        Icon(Icons.Outlined.Info, "导入说明", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                    }
                    Spacer(Modifier.weight(1f))
                    MotionButton(enabled = canSubmit,
                        onClick = ::submit, shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.onSurface,
                            contentColor = colors.surface,
                            disabledContainerColor = colors.onSurface.copy(alpha = .10f),
                            disabledContentColor = colors.onSurfaceVariant)) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp, color = colors.onSurfaceVariant)
                            Spacer(Modifier.width(8.dp))
                        }
                        MotionSwap(when {
                            busy -> "正在导入"
                            error != null -> "重试"
                            original != null -> "核对并修复"
                            review.split -> "导入 ${review.selection?.count ?: 0} 话"
                            duplicate -> "另存一话"
                            existing.isNotEmpty() -> "追加章节"
                            else -> "导入"
                        }, scaleContent = false) { Text(it) }
                    }
                }
                if (showStorageNote) Text(if (displayed.source is LocalImportSource.Pdf ||
                    displayed.source is LocalImportSource.Drive && displayed.source.book.name.endsWith(".pdf", true))
                    "PDF 按原页序保存为图片，大页面会按比例缩放。原文件保留，移动或删除原文件不影响已导入内容。"
                    else "保存为离线章节，原文件保留。移动或删除原文件不影响已导入内容。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** Same quiet input surface as the existing source importer, without an outlined form card. */
@Composable
private fun LocalImportNameField(
    label: String,
    value: String,
    enabled: Boolean,
    action: ImeAction,
    onChange: (String) -> Unit,
    onAction: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        BasicTextField(value, onValueChange = onChange, enabled = enabled, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.onSurface),
            keyboardOptions = KeyboardOptions(imeAction = action),
            keyboardActions = KeyboardActions(onNext = { onAction() }, onDone = { onAction() }),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(colors.onSurface.copy(alpha = .045f))
                .semantics { contentDescription = "${label}名称" },
            decorationBox = { input ->
                Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart) { input() }
            })
    }
}


private fun DownloadTargetScope.removalPrompt(): ActionPrompt {
    val books = mutableSetOf<String>()
    val preview = mutableListOf<String>()
    var saved = 0
    var imported = 0
    var bytes = 0L
    for (entry in targets) {
        if (books.add(entry.manga.id) && preview.size < 3) preview.add(entry.manga.title)
        if (entry.status == DownloadStatus.COMPLETED) saved++
        if (entry.manga.sourceUrl == LOCAL_SOURCE_URL) imported++
        bytes += entry.downloadedBytes
    }
    val title = preview.joinToString("、")
    val subject = when {
        targets.size == 1 -> listOf(title, targets.single().chapter.title).filter(String::isNotBlank).joinToString(" · ")
        books.size > 3 -> "$title 等 ${books.size} 部作品"
        else -> title
    }
    val detail = buildString {
        if (saved > 0) append("已完成 $saved 话")
        if (saved in 1 until targets.size) append("，")
        if (saved < targets.size) append("未完成 ${targets.size - saved} 话")
        append("。将移除任务和离线文件")
        if (bytes > 0L) append("，其中原图约 ${downloadBytes(bytes)}")
        append("。阅读记录和收藏保留。")
        if (imported > 0) append("其中 $imported 话来自本地导入，请确认仍有可用的原文件。")
    }
    return ActionPrompt(title = "删除 ${targets.size} 话下载？", subject = subject, message = detail)
}

// Keep the wide accumulator out of the Compose methods' JVM local slots.
private fun downloadedSizeLabel(entries: List<DownloadEntry>): String =
    downloadBytes(entries.sumOf(DownloadEntry::downloadedBytes))

internal fun downloadBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> formatDecimal(bytes / (1024.0 * 1024 * 1024), 1) + " GB"
    bytes >= 1024L * 1024 -> formatDecimal(bytes / (1024.0 * 1024), 1) + " MB"
    bytes >= 1024 -> formatDecimal(bytes / 1024.0, 0) + " KB"
    else -> "$bytes B"
}
