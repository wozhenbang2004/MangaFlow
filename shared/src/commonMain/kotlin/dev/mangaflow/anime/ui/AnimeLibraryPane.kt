package dev.mangaflow.anime.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import dev.mangaflow.ui.MangaSnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.lerp
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.anime.*
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import dev.mangaflow.ui.*
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.*

private val animeLibraryDestinations = listOf(
    GlassTabChoice("全部番剧", Icons.Outlined.GridView),
    GlassTabChoice("已追番", Icons.Outlined.Bookmarks),
    GlassTabChoice("观看历史", Icons.Outlined.History),
)

@Stable
internal class AnimeLibraryViewState internal constructor(
    filterState: MutableIntState,
    folderState: MutableState<String?>,
    orderState: MutableIntState,
    previewState: MutableState<String?>,
    listState: MutableState<Boolean>,
    val positions: SaveableStateHolder,
) {
    var filter by filterState
    var folder by folderState
    var order by orderState
    var previewId by previewState
    var listMode by listState
}

/** Keep view choices above the retained route so details and sibling columns cannot reset them. */
@Composable
internal fun rememberAnimeLibraryViewState(): AnimeLibraryViewState {
    val filter = rememberSaveable { mutableIntStateOf(0) }
    val folder = rememberSaveable { mutableStateOf<String?>(null) }
    val order = rememberSaveable { mutableIntStateOf(0) }
    val preview = rememberSaveable { mutableStateOf<String?>(null) }
    val positions = rememberSaveableStateHolder()
    val listMode = rememberSaveable { mutableStateOf(false) }
    return remember(filter, folder, order, preview, listMode, positions) {
        AnimeLibraryViewState(filter, folder, order, preview, listMode, positions)
    }
}


@Composable
internal fun AnimeLibrary(
    state: AnimeScreenState,
    scroll: LazyListState,
    controller: AnimeController,
    backdrop: HazeState,
    viewState: AnimeLibraryViewState,
    onOpen: (AnimeSubject) -> Unit,
    onResume: (AnimeLibraryEntry) -> Unit,
    onResumeEpisode: (AnimeLibraryEntry, AnimeWatchProgress) -> Unit,
    onDiscover: () -> Unit,
    onReview: () -> Unit,
    active: Boolean = true,
    contentBottomPadding: Dp = 24.dp,
    inlineHeader: Boolean = false,
    navigation: (@Composable () -> Unit)? = null,
    historyInWorkspaceHeader: Boolean = false,
) {
    var optionsOpen by remember { mutableStateOf(false) }
    var optionsPresent by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var entryPresent by remember { mutableStateOf(false) }
    var historyId by remember { mutableStateOf<String?>(null) }
    var pendingEntryAction by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val positions = viewState.positions
    val snackbar = remember { SnackbarHostState() }
    val removalScope = rememberCoroutineScope()
    var pendingHistory by remember { mutableStateOf<Set<String>>(emptySet()) }
    val latestState by rememberUpdatedState(state)
    val contentActive = active && !optionsOpen && !optionsPresent && !entryPresent && historyId == null
    val iconNavigation = useQuietLandscapeHeader()
    val motion = LocalMotionEnabled.current
    fun removeHistory(entry: AnimeLibraryEntry) {
        val original = entry.resume ?: return
        val originalEpoch = controller.libraryRestoreEpoch
        if (entry.subject.id in pendingHistory) return
        pendingHistory = pendingHistory + entry.subject.id
        snackbar.currentSnackbarData?.dismiss()
        removalScope.launch {
            var undone = false
            try {
                undone = snackbar.showSnackbar("已移除观看记录", actionLabel = "撤销",
                    withDismissAction = true, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
            } finally {
                // A newer watch or restored record must not be erased by an older swipe.
                val current = controller.state.value.library.firstOrNull { it.subject.id == entry.subject.id }
                if (!undone && current != null && current.resume == original && current.revision == entry.revision &&
                    current.catalogDetail == entry.catalogDetail && current.visibleWatchMillis == entry.visibleWatchMillis
                ) withContext(NonCancellable) {
                    controller.clearWatchHistory(entry.subject.id, expectedResume = original,
                        expectedRevision = entry.revision, expectedRestoreEpoch = originalEpoch,
                        expectedVisibleWatchMillis = entry.visibleWatchMillis)?.join()
                }
                pendingHistory = pendingHistory - entry.subject.id
            }
        }
    }
    val filterLabels = listOf("全部", "已追", "历史")
    val orderLabels = listOf("最近观看", "作品名称", "年份")
    val filter = viewState.filter.coerceIn(filterLabels.indices)
    val showingHistory = filter == 2
    // The history shortcut selects this tab without resetting the saved library filters.
    val folder = viewState.folder.takeUnless { showingHistory }
    val order = if (showingHistory) 0 else viewState.order.coerceIn(orderLabels.indices)
    LaunchedEffect(active, showingHistory) {
        if (!active || showingHistory) optionsOpen = false
        if (!active) {
            selectedId = null
            historyId = null
            pendingEntryAction = null
        }
    }
    val historyEntry = historyId?.takeIf { active && !state.libraryReadUnavailable && it !in pendingHistory }
        ?.let { id -> state.library.firstOrNull { it.subject.id == id && it.resume?.belongsToWatchHistory(id) == true } }
    LaunchedEffect(historyId, historyEntry) {
        if (historyId != null && historyEntry == null) historyId = null
    }
    val folders = remember(state.library) {
        state.library.map { it.folder }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val entries = remember(state.library, pendingHistory, filter, folder, order, state.libraryReadUnavailable) {
        if (showingHistory) return@remember if (state.libraryReadUnavailable) emptyList() else
            state.library.filter { it.subject.id !in pendingHistory && it.resume?.belongsToWatchHistory(it.subject.id) == true }
                .sortedWith(compareByDescending<AnimeLibraryEntry> { it.resume?.updatedAt ?: 0L }
                    .thenBy { it.subject.id })
        val sorted = compareByDescending<AnimeLibraryEntry> { it.pinned }
        val byPreference = when (order) {
            1 -> sorted.thenBy { it.subject.title }
            2 -> sorted.thenByDescending { it.subject.year ?: 0 }.thenBy { it.subject.title }
            else -> sorted.thenByDescending { it.resume?.updatedAt ?: it.updatedAt }
        }
        state.library.asSequence().filter { folder == null || it.folder == folder }
            .map { entry -> if (entry.subject.id in pendingHistory) entry.copy(resume = null) else entry }
            .filter { when (filter) {
                1 -> it.followed
                else -> it.followed || it.resume != null
            } }.sortedWith(byPreference).toList()
    }
    val showContinuation = filter == 0 && folder == null && order == 0 && !state.libraryReadUnavailable
    val continuation = remember(entries, showContinuation, controller, state.detail) {
        if (!showContinuation) null else entries.asSequence().filter { it.resume != null }
            .sortedByDescending { it.resume?.updatedAt }.firstOrNull { entry ->
                val progress = entry.resume ?: return@firstOrNull false
                !progress.completed ||
                    controller.continuationEpisode(entry.subject.id)?.id?.let { it != progress.episodeId } == true
            }
    }
    val works = remember(entries, continuation) {
        if (continuation == null) entries else entries.filterNot { it.subject.id == continuation.subject.id }
    }
    val recordedWatchMillis = remember(showingHistory, entries) {
        if (!showingHistory) 0L else entries.fold(0L) { total, entry ->
            total + minOf(entry.visibleWatchMillis, Long.MAX_VALUE - total)
        }
    }
    fun playHistoryEpisode(entry: AnimeLibraryEntry, choice: AnimeWatchProgress) {
        if (!active || entry.subject.id in pendingHistory) return
        // A modal may finish closing after a record was removed or the library changed.
        val latest = controller.state.value.takeUnless { it.libraryReadUnavailable } ?: return
        val id = entry.subject.id
        val owner = latest.library.firstOrNull { it.subject.id == id } ?: return
        val record = latest.episodeProgress[choice.episodeId]?.takeIf { it.subjectId == id }
            ?: owner.resume?.takeIf { it.episodeId == choice.episodeId && it.belongsToWatchHistory(id) }
            ?: return
        if (animeHistoryPlayback(owner, record, latest.episodeProgress, latest.detail) != AnimeHistoryPlayback.UNAVAILABLE)
            onResumeEpisode(owner, record)
    }
    val surface = MaterialTheme.colorScheme.surface
    val listBackground = remember(surface) {
        Brush.verticalGradient(listOf(surface.copy(alpha = .40f), surface.copy(alpha = .65f)))
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val safeBottom = screenFitContentInsets().asPaddingValues().calculateBottomPadding()
        val availableHeight = (maxHeight - safeBottom).coerceAtLeast(0.dp)
        val compactSplit = availableHeight < 420.dp * scale
        val inlineTop = if (inlineHeader) screenFitContentInsets().asPaddingValues().calculateTopPadding() else 0.dp
        val hasArtwork = remember(entries) { entries.any { it.subject.coverUrl.isNotBlank() || !it.nativeMetadata?.coverUrl.isNullOrBlank() } }
        val canStage = !state.libraryReadUnavailable && hasArtwork && maxWidth > availableHeight * 1.1f &&
            maxWidth >= 492.dp + 108.dp * (scale - 1f) &&
            availableHeight - inlineTop >= 194.dp + 60.dp * (scale - 1f)
        val showStage = canStage && !viewState.listMode
        // A long collection can still be scanned as a single list or inspected side by side on a wide desktop.
        val split = !showStage && !state.libraryReadUnavailable && platformKind == PlatformKind.DESKTOP &&
            maxWidth >= 825.dp * scale && availableHeight >= 385.dp * scale
        val previewWidth = if (compactSplit) (maxWidth * .42f).coerceIn(228.dp, 328.dp)
            else (minOf(maxWidth, 1400.dp) * .43f).coerceIn(330.dp, 516.dp * scale)
        val preview = if (split) entries.firstOrNull { it.subject.id == viewState.previewId } ?: continuation ?: entries.firstOrNull() else null
        val historyByWork = if (preview == null) emptyMap() else remember(state.episodeProgress) {
            state.episodeProgress.values.groupBy { it.subjectId }
        }
        val filterSummary = listOfNotNull(folder?.ifBlank { "未分组" }, orderLabels[order].takeIf { order != 0 })
            .joinToString(" · ")
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().semantics { paneTitle = if (showingHistory) "观看历史" else "番剧片单" }
                .padding(start = 8.dp, end = if (inlineHeader) 52.dp else 12.dp, top = inlineTop),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (navigation != null) Box(Modifier.size(48.dp).motionInputGate(contentActive), contentAlignment = Alignment.Center) { navigation() }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    val tabs = Modifier.widthIn(max = 260.dp * scale).fillMaxWidth()
                    if (historyInWorkspaceHeader) {
                        if (!showingHistory) AnimeDestinationRail(animeLibraryDestinations.take(2), filter, contentActive,
                            onSelect = { viewState.filter = it }, modifier = tabs)
                    } else if (useLandscapeDestinationTabs()) AnimeDestinationRail(animeLibraryDestinations, filter, contentActive,
                        onSelect = { viewState.filter = it }, modifier = tabs)
                    else MotionTabs(filter, filterLabels, onSelect = { viewState.filter = it },
                        modifier = tabs.motionInputGate(contentActive),
                        controlHeight = 44.dp, treatment = MotionTabTreatment.Underline,
                        fontSize = if (compactSplit) 12.sp else 13.sp,
                        indicator = MaterialTheme.colorScheme.onSurface.copy(alpha = if (compactSplit) .70f else .10f),
                        tooltips = listOf("全部番剧", "已追番", "观看历史"))
                }
                if (canStage) {
                    val modeLabel = if (showStage) "查看完整列表" else "按封面浏览"
                    MotionIconButton(onClick = { viewState.listMode = showStage }, enabled = contentActive,
                        modifier = Modifier.size(48.dp), tooltip = modeLabel) {
                        Icon(if (showStage) Icons.Outlined.ViewList else Icons.Outlined.ViewCarousel, modeLabel, Modifier.size(18.dp))
                    }
                }
                if (!showingHistory || optionsPresent) Box {
                    val filterIcon = if (folder == null) Icons.Outlined.FilterList else Icons.Outlined.Folder
                    if (showStage && filterSummary.isNotBlank()) {
                        MotionTextButton(onClick = { optionsOpen = true }, enabled = contentActive,
                            modifier = Modifier.widthIn(max = 138.dp * scale).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Icon(filterIcon, "片单选项", Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(filterSummary, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    } else MotionIconButton(onClick = { optionsOpen = true }, enabled = contentActive,
                        modifier = Modifier.size(48.dp).semantics {
                            if (filterSummary.isNotBlank()) stateDescription = filterSummary
                        }, tooltip = "片单选项") {
                        Icon(filterIcon, "片单选项", Modifier.size(if (compactSplit) 17.dp else 20.dp))
                    }
                    CompactGlassPopover(optionsOpen && active && !showingHistory, backdrop, onDismiss = { optionsOpen = false },
                        onPresenceChange = { optionsPresent = it }) {
                        if (showStage && state.reviews.isNotEmpty()) CompactMenuAction(Icons.Outlined.Bookmarks,
                            "待核对的追番记录（" + state.reviews.size + "）", onClick = { optionsOpen = false; onReview() })
                        if (state.canUndo) CompactMenuAction(Icons.Outlined.Undo, "撤销上次修改",
                            onClick = { optionsOpen = false; controller.undo() })
                        if ((compactSplit || showStage) && filterSummary.isNotBlank()) CompactMenuAction(Icons.Outlined.Close, "重置筛选和排序",
                            onClick = { viewState.folder = null; viewState.order = 0; optionsOpen = false })
                        AnimeQuietLabel("文件夹", Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        CompactMenuAction(if (folder == null) Icons.Outlined.Check else Icons.Outlined.Folder, "全部文件夹",
                            onClick = { viewState.folder = null; optionsOpen = false })
                        CompactMenuAction(if (folder == "") Icons.Outlined.Check else Icons.Outlined.FolderOpen, "未分组",
                            onClick = { viewState.folder = ""; optionsOpen = false })
                        folders.forEach { name ->
                            CompactMenuAction(if (folder == name) Icons.Outlined.Check else Icons.Outlined.Folder, name,
                                onClick = { viewState.folder = name; optionsOpen = false })
                        }
                        AnimeQuietLabel("排序", Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        orderLabels.forEachIndexed { index, label ->
                            CompactMenuAction(if (order == index) Icons.Outlined.Check else Icons.Outlined.Sort, label,
                                onClick = { viewState.order = index; optionsOpen = false })
                        }
                    }
                }
            }
            if (!compactSplit && !showStage && filterSummary.isNotBlank()) Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimeQuietLabel(filterSummary, Modifier.weight(1f))
                MotionIconButton(onClick = { viewState.folder = null; viewState.order = 0 },
                    enabled = contentActive, modifier = Modifier.size(44.dp),
                    tooltip = "重置筛选和排序") { Icon(Icons.Outlined.Close, "重置筛选和排序", Modifier.size(16.dp)) }
            }
            val positionKey = "$filter:${folder?.length ?: -1}:$folder:$order"
            if (showStage) {
                positions.SaveableStateProvider("stage:" + positionKey) {
                    val ordered = remember(continuation, works) { listOfNotNull(continuation) + works }
                    val byId = remember(ordered) { ordered.associateBy { it.subject.id } }
                    var selectedWork by rememberSaveable { mutableStateOf(viewState.previewId) }
                    val chosen = selectedWork?.let(byId::get) ?: ordered.first()
                    val record = chosen.resume?.takeIf { it.belongsToWatchHistory(chosen.subject.id) }
                    val historyPlayback = record?.takeIf { showingHistory }?.let {
                        animeHistoryPlayback(chosen, it, state.episodeProgress, state.detail)
                    }
                    val target = if (!showingHistory && record?.completed == true)
                        controller.continuationEpisode(chosen.subject.id) else null
                    val label = when {
                        record == null || historyPlayback == AnimeHistoryPlayback.UNAVAILABLE -> null
                        historyPlayback != null -> historyPlayback.label
                        record.completed && target == null -> "查找后续剧集"
                        else -> animeContinuationLabel(chosen, target)
                    }
                    fun current(): AnimeLibraryEntry? = controller.state.value.takeUnless { it.libraryReadUnavailable }
                        ?.library?.firstOrNull { it.subject.id == chosen.subject.id }
                    AnimeLibraryStage(ordered, chosen, contentActive, compactSplit, label, backdrop,
                        onSelect = { id ->
                            if (contentActive && id in byId) {
                                selectedWork = id
                                viewState.previewId = id
                            }
                        },
                        onPrimary = {
                            current()?.takeIf { contentActive }?.let { live ->
                                when {
                                    label == null -> onOpen(live.subject)
                                    record != null && showingHistory -> playHistoryEpisode(live, record)
                                    record != null && live.resume?.episodeId == record.episodeId &&
                                        live.resume?.completed == record.completed && (!record.completed ||
                                        controller.continuationEpisode(live.subject.id)?.id == target?.id) -> onResume(live)
                                    else -> Unit
                                }
                            }
                        },
                        onDetails = { current()?.takeIf { contentActive }?.let { onOpen(it.subject) } },
                        onHistory = if (record != null && chosen.subject.id !in pendingHistory) ({
                            if (contentActive) historyId = chosen.subject.id
                        }) else null,
                        onManage = {
                            current()?.takeIf { contentActive }?.let { live ->
                                entryPresent = true
                                selectedId = live.subject.id
                            }
                        },
                        modifier = Modifier.weight(1f).padding(bottom = safeBottom))
                }
            } else Row(Modifier.weight(1f).align(Alignment.CenterHorizontally)
                .widthIn(max = if (preview != null) 1400.dp else MangaLayout.ListWidth).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (preview == null) 0.dp else if (compactSplit) 10.dp else 20.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().mangaHazeSource(backdrop).background(listBackground)) {
                    positions.SaveableStateProvider(positionKey) {
                        val position = if (filter != 1 && folder == null && order == 0) scroll else rememberLazyListState()
                        LazyColumn(Modifier.fillMaxSize().motionInputGate(contentActive),
                            state = position, userScrollEnabled = contentActive,
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = contentBottomPadding),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (compactSplit && !showingHistory && filterSummary.isNotBlank()) item(key = "active-library-filters") {
                                AnimeQuietLabel(filterSummary, Modifier.padding(start = 4.dp))
                            }
                            if (state.libraryReadUnavailable) item(key = "library-unavailable") {
                                AnimeMessage(if (showingHistory) "观看历史暂时无法读取" else "片单暂时无法读取",
                                    "本地记录已保留。存储恢复前，新观看进度无法保存。",
                                    action = "去发现", onAction = onDiscover)
                            }
                            if (continuation != null) {
                                item(key = continuation.subject.id, contentType = "resume-feature") {
                                    val target = controller.continuationEpisode(continuation.subject.id)
                                    AnimeLibraryWorkRow(continuation, animeContinuationLabel(continuation, target),
                                        onOpen = { if (split) viewState.previewId = continuation.subject.id else onResume(continuation) },
                                        onActivate = ({ onResume(continuation) }).takeIf { split },
                                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null,
                                            placementSpec = if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null),
                                        featured = !split, active = contentActive,
                                        previewSelected = if (split) preview?.subject?.id == continuation.subject.id else null,
                                        quietSelection = compactSplit,
                                        onManage = { entryPresent = true; selectedId = continuation.subject.id })
                                }
                            }
                            if (!showingHistory && state.reviews.isNotEmpty()) item(key = "reviews") {
                                AnimeSelection("待核对的追番记录", "${state.reviews.size} 项待确认", false, onReview)
                            }
                            if (entries.isEmpty() && !state.libraryReadUnavailable) item(key = "empty-library") {
                                val canClear = !showingHistory && (folder != null || (filter != 0 && state.library.any {
                                    it.followed || it.resume != null
                                }))
                                AnimeMessage(when {
                                    folder != null -> "这个文件夹里暂时没有番剧"
                                    filter == 2 -> "还没有观看记录"
                                    filter == 1 -> "还没有追番"
                                    else -> "片单还是空的"
                                }, when {
                                    folder != null -> null
                                    filter == 2 -> "看过的番剧和进度会出现在这里。"
                                    else -> "在番剧详情页点追番，把想看的作品收进来。"
                                }, action = if (canClear) "查看片单" else "去发现", onAction = {
                                    if (canClear) {
                                        viewState.filter = 0
                                        viewState.folder = null
                                    } else onDiscover()
                                })
                            }
                            if (works.isNotEmpty()) {
                                val title = when {
                                    filter == 0 && continuation != null -> "其他番剧"
                                    iconNavigation -> null
                                    filter == 1 -> "已追番"
                                    filter == 2 -> "最近观看"
                                    else -> "我的番剧"
                                }
                                val count = works.size.takeUnless { showingHistory || state.libraryReadUnavailable }
                                val watched = recordedWatchMillis.takeIf { it > 0L }?.let { "已记录 ${animeWatchElapsed(it)}" }
                                if (title != null || count != null || watched != null) item(key = "list-title") {
                                    AnimeLibrarySection(title, count, watched, compact = compactSplit || iconNavigation)
                                }
                            }
                            items(works, key = { it.subject.id }, contentType = { "library-work" }) { entry ->
                                val record = entry.resume
                                val historyRecord = record?.takeIf { showingHistory }
                                val historyPlayback = historyRecord?.let {
                                    animeHistoryPlayback(entry, it, state.episodeProgress, state.detail)
                                }
                                val action = when (historyPlayback) {
                                    AnimeHistoryPlayback.UNAVAILABLE -> "查看详情"
                                    null -> if (record?.completed != true) animeContinuationLabel(entry, null)
                                    else remember(controller, entry, state.detail) {
                                        animeContinuationLabel(entry, controller.continuationEpisode(entry.subject.id))
                                    }
                                    else -> historyPlayback.label
                                }
                                val activate = {
                                    if (historyRecord != null && historyPlayback != AnimeHistoryPlayback.UNAVAILABLE)
                                        playHistoryEpisode(entry, historyRecord)
                                    else if (record == null || showingHistory) onOpen(entry.subject)
                                    else onResume(entry)
                                }
                                SwipeToRemove(onRemove = {
                                    if (showingHistory) removeHistory(entry)
                                    else controller.setFollowed(entry.subject, false)
                                }, modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null,
                                    placementSpec = if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null),
                                    enabled = contentActive && !state.libraryReadUnavailable && filter != 0,
                                    label = if (showingHistory) "移除观看记录" else "取消追番", transparentBackground = true) {
                                    AnimeLibraryWorkRow(entry, action,
                                        onOpen = { if (split) viewState.previewId = entry.subject.id else activate() },
                                        onActivate = activate.takeIf { split },
                                        onHistory = if (historyRecord != null && !compactSplit) {
                                            { historyId = entry.subject.id }
                                        } else null,
                                        onManage = { entryPresent = true; selectedId = entry.subject.id },
                                        showRatings = !showingHistory && !split, active = contentActive, historyPlayback = historyPlayback,
                                        previewSelected = if (split) preview?.subject?.id == entry.subject.id else null,
                                        quietSelection = compactSplit)
                                }
                            }
                            if (showingHistory && works.isNotEmpty()) item(key = "visible-watch-time") {
                                AnimeQuietLabel(when {
                                    recordedWatchMillis > 0L -> "时长仅计新版 Android 可见播放，旧记录不补算"
                                    platformKind == PlatformKind.ANDROID -> "尚无计时记录 · 旧观看进度不补算"
                                    else -> "观看计时暂仅支持 Android"
                                }, Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp))
                            }
                        }
                        if (platformKind == PlatformKind.DESKTOP) DesktopVerticalScrollbar(position,
                            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
                    }
                }
                if (preview != null) key(preview.subject.id) {
                    val record = preview.resume
                    val playback = record?.takeIf { showingHistory }?.let {
                        animeHistoryPlayback(preview, it, state.episodeProgress, state.detail)
                    }
                    val canResume = record != null && playback != AnimeHistoryPlayback.UNAVAILABLE
                    val records = historyByWork[preview.subject.id].takeUnless { preview.subject.id in pendingHistory }.orEmpty()
                    AnimeLibraryPreview(preview, records, state.episodeProgress, state.detail, contentActive,
                        actionLabel = if (canResume) playback?.label ?: animeContinuationLabel(preview, controller.continuationEpisode(preview.subject.id)) else null,
                        onPlay = {
                            if (contentActive && record != null) {
                                if (showingHistory) playHistoryEpisode(preview, record) else onResume(preview)
                            }
                        }, onOpen = { onOpen(preview.subject) },
                        onEpisode = { playHistoryEpisode(preview, it) },
                        modifier = Modifier.width(previewWidth).fillMaxHeight()
                            .padding(end = if (compactSplit) 8.dp else 18.dp, bottom = if (compactSplit) safeBottom else 0.dp),
                        compact = compactSplit)
                }
            }
        }
        MangaSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp)
            .padding(bottom = contentBottomPadding))
    }

    AnimeLibraryEntryPanel(selectedId?.takeIf { active }?.let { id -> state.library.firstOrNull { it.subject.id == id } },
        controller, backdrop, folders,
        onOpen = { pendingEntryAction = it.subject.id to false; selectedId = null },
        onHistory = { pendingEntryAction = it.subject.id to true; selectedId = null },
        onDismiss = { selectedId = null }, onClosed = {
            entryPresent = false
            val next = pendingEntryAction
            pendingEntryAction = null
            if (active && next != null) latestState.library.firstOrNull { it.subject.id == next.first }?.let { entry ->
                if (next.second) historyId = entry.subject.id else onOpen(entry.subject)
            }
        })
    historyEntry?.let { entry ->
        AnimeEpisodeHistorySheet(entry, state.episodeProgress, state.detail, backdrop,
            onDismiss = { historyId = null },
            onContinue = { progress -> playHistoryEpisode(entry, progress) })
    }
}

@Composable
private fun AnimeLibrarySection(title: String?, count: Int?, detail: String?, compact: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = if (compact) 5.dp else 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (title != null) Text(title, Modifier.weight(1f).semantics { heading() },
            style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleLarge,
            color = if (compact) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        val subtitle = detail ?: count?.let { "$it 部" }
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = if (title == null) TextAlign.Start else TextAlign.End,
            modifier = if (title != null && detail != null) Modifier.weight(.9f) else Modifier)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AnimeLibraryWorkRow(
    entry: AnimeLibraryEntry,
    actionLabel: String,
    onOpen: () -> Unit,
    onHistory: (() -> Unit)? = null,
    onManage: (() -> Unit)? = null,
    featured: Boolean = false,
    showRatings: Boolean = false,
    active: Boolean = true,
    historyPlayback: AnimeHistoryPlayback? = null,
    modifier: Modifier = Modifier,
    previewSelected: Boolean? = null,
    onActivate: (() -> Unit)? = null,
    quietSelection: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val access = LocalGlassAccessibilitySettings.current
    val quiet = quietSelection && !access.increaseContrast && !access.reduceTransparency
    val resume = entry.resume
    val interaction = remember(entry.subject.id) { MutableInteractionSource() }
    val shape = RoundedCornerShape(if (featured) 22.dp else 14.dp)
    val location = remember(entry.subject.id, entry.catalogDetail, resume) {
        resume?.let { animeWatchLocation(entry, it) }
    }
    val extra = remember(entry.status, entry.followed, entry.folder, entry.pinned) {
        listOfNotNull(
            animeStatusLabel(entry.status).takeIf { entry.followed },
            entry.folder.takeIf { it.isNotBlank() },
            "置顶".takeIf { entry.pinned },
        ).joinToString(" · ")
    }
    Row(modifier.fillMaxWidth().clip(shape)
        .then(when {
            previewSelected == true -> Modifier.background(if (quiet) colors.onSurface.copy(alpha = .085f) else colors.secondaryContainer)
            featured -> Modifier.background(lerp(colors.surface, colors.primary, .07f))
            else -> Modifier
        }),
        verticalAlignment = Alignment.CenterVertically) {
        val keyboard = if (onActivate == null) Modifier else Modifier
            .onFocusChanged { if (it.isFocused && active && previewSelected == false) onOpen() }
            .onPreviewKeyEvent { event ->
                if (active && event.key == Key.Enter && !event.isAltPressed && !event.isCtrlPressed && !event.isMetaPressed) {
                    if (event.type == KeyEventType.KeyUp) onActivate()
                    true
                } else false
            }
        Row(Modifier.weight(1f).clip(shape).then(keyboard).motionPress(interaction, enabled = active, pressedScale = .99f)
            .combinedClickable(enabled = active, interactionSource = interaction, indication = null,
                role = if (previewSelected == null) Role.Button else Role.Tab,
                onClickLabel = if (previewSelected == null) actionLabel else "预览这部番剧", onClick = onOpen,
                onDoubleClick = onActivate,
                onLongClickLabel = if (onManage != null) "管理番剧" else null, onLongClick = onManage)
            .then(if (previewSelected == null) Modifier else Modifier.semantics { selected = previewSelected })
            .padding(start = if (featured) 8.dp else 4.dp, end = 4.dp,
                top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (featured) {
                // Only the lead poster supplies pixels to its own play lens.
                val artwork = rememberHazeState()
                Box(Modifier.size(70.dp, 105.dp), contentAlignment = Alignment.BottomEnd) {
                    AnimePoster(entry.subject, Modifier.fillMaxSize().mangaHazeSource(artwork))
                    LiquidGlassSurface(artwork, Modifier.padding(4.dp).size(28.dp),
                        cornerRadius = 14.dp, role = GlassSurfaceRole.ARTWORK,
                        trackPointer = true, elevation = 0.dp, preferSource = true,
                        surfaceColor = colors.surface, contentColor = colors.onSurface) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.align(Alignment.Center).size(19.dp))
                    }
                }
            } else AnimePoster(entry.subject, Modifier.size(50.dp, 75.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (featured) Text(actionLabel, style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(entry.subject.title, style = animeWorkTitleStyle(large = featured),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (location != null && resume != null) {
                    Text(location, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (resume.completed && !featured && onHistory == null) {
                        Text(actionLabel, style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else if (!resume.completed) animeWatchFraction(resume)?.let { fraction ->
                        key(resume.episodeId) {
                            AnimeWatchProgressLine(fraction, Modifier.widthIn(max = if (featured) 188.dp else 128.dp)
                                .padding(vertical = 2.dp))
                        }
                    }
                }
                if (historyPlayback != null && resume != null)
                    AnimeHistoryActionLine(historyPlayback, resume.updatedAt)
                if (extra.isNotBlank() && !featured && historyPlayback == null) Text(extra, style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (showRatings) AnimeSubjectRatings(entry.subject, enabled = active)
            }
        }
        if (onHistory != null) MotionIconButton(onClick = onHistory, enabled = active,
            modifier = Modifier.size(44.dp), tooltip = "逐集观看记录") {
            HistoryActionIcon(active = false, description = "逐集观看记录", modifier = Modifier.size(20.dp))
        }
        if (onManage != null) MotionIconButton(onClick = onManage, enabled = active,
            modifier = Modifier.size(44.dp), tooltip = "管理这部番剧") {
            Icon(Icons.Outlined.MoreHoriz, "管理番剧", Modifier.size(if (quietSelection) 17.dp else 19.dp))
        }
    }
}

@Composable
internal fun AnimeWatchProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    val progress = fraction.coerceIn(0f, 1f)
    AnimeProgressTrack(progress, modifier.semantics {
        contentDescription = "本集观看进度"
        progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
    })
}

@Composable
internal fun AnimeProgressTrack(fraction: Float, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val contrast = LocalGlassAccessibilitySettings.current.increaseContrast
    val target = fraction.coerceIn(0f, 1f)
    val amount = animateFloatAsState(target,
        if (LocalMotionEnabled.current && target > 0f && target < 1f) tween(MangaMotion.Quick, easing = LinearOutSlowInEasing) else snap(),
        label = "anime-recorded-progress")
    Canvas(modifier.fillMaxWidth().height(3.dp)) {
        val corner = CornerRadius(size.height / 2f)
        val width = size.width * amount.value
        drawRoundRect(colors.onSurface.copy(alpha = if (contrast) .32f else .11f), cornerRadius = corner)
        if (width > 0f) drawRoundRect(if (contrast) colors.onSurface else colors.primary,
            topLeft = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f, 0f),
            size = Size(width, size.height), cornerRadius = corner)
    }
}

@Composable
private fun AnimeLibraryEntryPanel(entry: AnimeLibraryEntry?, controller: AnimeController,
    backdrop: HazeState, folders: List<String>, onOpen: (AnimeLibraryEntry) -> Unit,
    onHistory: (AnimeLibraryEntry) -> Unit, onDismiss: () -> Unit, onClosed: () -> Unit) {
    var retained by remember { mutableStateOf<AnimeLibraryEntry?>(null) }
    SideEffect { if (entry != null) retained = entry }
    val shown = entry ?: retained
    var section by remember(shown?.subject?.id) { mutableIntStateOf(0) }
    var folderDraft by remember(shown?.subject?.id) { mutableStateOf(shown?.folder.orEmpty()) }
    val motion = LocalMotionEnabled.current
    MotionDialog(entry != null, onDismiss, maximumWidth = 480.dp, onClosed = { retained = null; onClosed() }) {
        if (shown != null) AnimePanelSurface(backdrop) {
            val managementScroll = key(shown.subject.id) { rememberScrollState() }
            Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
                .animateContentSize(if (motion) spring(MangaMotion.PanelDamping, MangaMotion.PanelStiffness) else snap())
                .padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(54.dp), contentAlignment = Alignment.CenterStart) {
                        MotionSwap(section == 0, Modifier.size(44.dp, 62.dp)) { root ->
                            if (root) AnimePoster(shown.subject, Modifier.width(42.dp).height(62.dp))
                            else MotionIconButton(onClick = { section = 0 }, modifier = Modifier.size(44.dp), tooltip = "返回管理") {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(20.dp))
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(when (section) {
                            1 -> "移动到文件夹"
                            2 -> "清除观看记录"
                            3 -> "移除本地记录"
                            else -> shown.subject.title
                        }, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (section == 0 && shown.followed) AnimeQuietLabel(animeStatusLabel(shown.status))
                    }
                    MotionIconButton(onClick = onDismiss, modifier = Modifier.size(44.dp), tooltip = "关闭") {
                        Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                    }
                }
                MotionTabContent(section, Modifier.weight(1f, fill = false).fillMaxWidth(), contentKey = { it },
                    order = { if (it == 0) 0 else 1 }, fillContent = false, soft = true) { page ->
                    val scroll = if (page == 0) managementScroll else rememberScrollState()
                    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(top = 8.dp)) {
                        when (page) {
                            0 -> {
                                CompactMenuAction(Icons.Outlined.Info, "详情与选集", onClick = { onOpen(shown) })
                                if (shown.resume != null) CompactMenuAction(Icons.Outlined.History, "逐集观看记录",
                                    onClick = { onHistory(shown) })
                                CompactMenuAction(Icons.Outlined.PushPin, if (shown.pinned) "取消置顶" else "置顶", onClick = {
                                    controller.setPinned(shown.subject.id, !shown.pinned); onDismiss()
                                })
                                CompactMenuAction(Icons.Outlined.Folder, shown.folder.ifBlank { "移动到文件夹" }, onClick = { section = 1 })
                                CompactMenuAction(Icons.Outlined.BookmarkBorder, if (shown.followed) "取消追番" else "加入追番", onClick = {
                                    controller.setFollowed(shown.subject, !shown.followed); onDismiss()
                                })
                                CompactMenuAction(Icons.Outlined.History, "清除观看记录", enabled = shown.resume != null,
                                    onClick = { section = 2 })
                                CompactMenuAction(Icons.Outlined.DeleteOutline, "移除这部番剧", destructive = true,
                                    onClick = { section = 3 })
                            }
                            1 -> {
                                AnimeTextField(folderDraft, { folderDraft = it }, "文件夹名称，留空放入未分组", Modifier.padding(vertical = 10.dp))
                                folders.forEach { name -> AnimeSelection(name, selected = folderDraft == name,
                                    onClick = { folderDraft = name }) }
                                MotionButton(onClick = { controller.setFolder(shown.subject.id, folderDraft.trim()); onDismiss() },
                                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp)) { Text("保存文件夹") }
                            }
                            else -> {
                                Text(if (page == 2) "清除这部番的逐集观看位置和已记录时长。追番和已看标记保留。"
                                    else "移除这部番的本地追番、观看记录与来源关联。此操作不会删除追番平台的数据。",
                                    Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium)
                                MotionButton(onClick = {
                                    if (page == 2) controller.clearWatchHistory(shown.subject.id)
                                    else controller.removeLibraryEntry(shown.subject.id)
                                    onDismiss()
                                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Text(if (page == 2) "确认清除观看记录" else "确认移除本地记录")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
