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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.isShiftPressed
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.anime.*
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import kotlinx.coroutines.launch
import dev.mangaflow.ui.*
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

private val followedFilters = listOf(null, AnimeWatchStatus.WATCHING, AnimeWatchStatus.WISH,
    AnimeWatchStatus.COMPLETED, AnimeWatchStatus.ON_HOLD, AnimeWatchStatus.DROPPED)
private val followedLabels = followedFilters.map { if (it == null) "不限" else animeStatusLabel(it) }

@Stable
internal class AnimeLibraryViewState internal constructor(
    filterState: MutableIntState,
    folderState: MutableState<String?>,
    orderState: MutableIntState,
    previewState: MutableState<String?>,
    searchState: MutableState<String?>,
    historyQueryState: MutableState<String?>,
    historyModeState: MutableIntState,
    historyRangeState: MutableIntState,
    historyUnfinishedState: MutableState<Boolean>,
    historyFollowedState: MutableState<Boolean>,
    previewEpisodeState: MutableState<String?>,
    libraryTabState: MutableIntState,
    followedFilterState: MutableState<String?>,
    val positions: SaveableStateHolder,
) {
    private var currentTab by filterState
    var libraryTab by libraryTabState
        private set
    var filter: Int
        get() = currentTab
        set(value) {
            if (value != 2) libraryTab = value
            currentTab = value
        }
    var folder by folderState
    var order by orderState
    var previewId by previewState
    var historyMode by historyModeState
    var historyRange by historyRangeState
    var historyUnfinished by historyUnfinishedState
    var historyFollowed by historyFollowedState
    var followedFilter by followedFilterState
    var previewEpisode by previewEpisodeState
    private var libraryQuery by searchState
    private var historyQuery by historyQueryState
    var searchQuery: String?
        get() = if (filter == 2) historyQuery else libraryQuery
        set(value) { if (filter == 2) historyQuery = value else libraryQuery = value }

    fun resetHistoryFilters() {
        historyRange = 0
        historyUnfinished = false
        historyFollowed = false
    }
}

/** Keep view choices above the retained route so details and sibling columns cannot reset them. */
@Composable
internal fun rememberAnimeLibraryViewState(): AnimeLibraryViewState {
    val filter = rememberSaveable { mutableIntStateOf(0) }
    val folder = rememberSaveable { mutableStateOf<String?>(null) }
    val order = rememberSaveable { mutableIntStateOf(0) }
    val preview = rememberSaveable { mutableStateOf<String?>(null) }
    val search = rememberSaveable { mutableStateOf<String?>(null) }
    val historyQuery = rememberSaveable { mutableStateOf<String?>(null) }
    val historyMode = rememberSaveable { mutableIntStateOf(0) }
    val range = rememberSaveable { mutableIntStateOf(0) }
    val unfinished = rememberSaveable { mutableStateOf(false) }
    val followed = rememberSaveable { mutableStateOf(false) }
    val episode = rememberSaveable { mutableStateOf<String?>(null) }
    val libraryTab = rememberSaveable { mutableIntStateOf(1) }
    val followedFilter = rememberSaveable { mutableStateOf<String?>(null) }
    val positions = rememberSaveableStateHolder()
    return remember(positions) {
        AnimeLibraryViewState(filter, folder, order, preview, search, historyQuery, historyMode, range, unfinished,
            followed, episode, libraryTab, followedFilter, positions)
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
) {
    var optionsOpen by remember { mutableStateOf(false) }
    var optionsPresent by remember { mutableStateOf(false) }
    var selectedId by remember(state.libraryRestoreEpoch) { mutableStateOf<String?>(null) }
    var selectedEpisode by remember(state.libraryRestoreEpoch) { mutableStateOf<AnimeWatchProgress?>(null) }
    var entryPresent by remember { mutableStateOf(false) }
    var historyId by remember(state.libraryRestoreEpoch) { mutableStateOf<String?>(null) }
    var pendingEntryAction by remember(state.libraryRestoreEpoch) { mutableStateOf<Pair<String, Boolean>?>(null) }
    val positions = viewState.positions
    val snackbar = remember(state.libraryRestoreEpoch) { SnackbarHostState() }
    val removalScope = key(state.libraryRestoreEpoch, active) { rememberCoroutineScope() }
    var pendingHistory by remember(state.libraryRestoreEpoch) { mutableStateOf<List<AnimeController.HistoryRemoval>>(emptyList()) }
    val latestState by rememberUpdatedState(state)
    val contentActive = active && !optionsOpen && !optionsPresent && !entryPresent && historyId == null
    val motion = LocalMotionEnabled.current
    val filterLabels = listOf("全部", "已追", "历史")
    val orderLabels = listOf("最近观看", "作品名称", "年份")
    val filter = viewState.filter.coerceIn(filterLabels.indices)
    val showingHistory = filter == 2
    val followedStatus = if (filter == 1) AnimeWatchStatus.entries.firstOrNull {
        it.name == viewState.followedFilter
    } else null
    val historyMode = viewState.historyMode.takeIf { showingHistory } ?: 0
    val perEpisode = historyMode != 0
    val rangeLabels = listOf("全部时间", "近 7 天", "近 30 天", "7 天以前")
    val historyFiltered = showingHistory && (viewState.historyRange != 0 || viewState.historyUnfinished || viewState.historyFollowed)
    val singleRemoval = perEpisode || historyFiltered || !viewState.searchQuery.isNullOrBlank()
    val history = rememberAnimeHistoryIndex(state, pendingHistory)
    val queue = if (history.hasOffline) rememberAnimeHistoryQueue(controller) else AnimeHistoryQueue()

    fun removeHistory(entry: AnimeLibraryEntry, single: Boolean = singleRemoval) {
        val id = entry.subject.id
        val owner = history.owners[id] ?: return
        val record = entry.resume ?: return
        if (pendingHistory.any { it.entry.subject.id == id && (!single || it.episode == null || it.episode == record) }) return
        val ticket = controller.prepareHistoryRemoval(owner, state.libraryRestoreEpoch, record.takeIf { single }) ?: return
        pendingHistory = pendingHistory + ticket
        val message = when {
            !single -> "已移除整部观看记录 · ${entry.subject.title}"
            owner.visibleWatchMillis > 0L -> "已移除本集进度，整部时长保留 · ${animeWatchedEpisodeName(entry, record)}"
            else -> "已移除本集记录 · ${animeWatchedEpisodeName(entry, record)}"
        }
        removalScope.launch {
            try {
                // Each queued removal keeps its own undo window. A cancelled host retracts its unconfirmed requests.
                val result = snackbar.showSnackbar(message, actionLabel = "撤销", withDismissAction = true,
                    duration = SnackbarDuration.Short)
                if (result == SnackbarResult.Dismissed && ticket.snapshot.restoreEpoch == controller.libraryRestoreEpoch)
                    controller.removeShownHistory(ticket).join()
            } finally {
                pendingHistory = pendingHistory - ticket
            }
        }
    }
    val searching = viewState.searchQuery != null
    val term = viewState.searchQuery.orEmpty().trim()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val searchFocus = remember { FocusRequester() }
    val finder = remember { DesktopSearchFocus() }
    var focusPending by remember { mutableStateOf(false) }
    fun startSearch() {
        if (!searching) viewState.searchQuery = ""
        focusPending = true
    }
    fun finishSearch() {
        keyboard?.hide()
        focus.clearFocus()
        focusPending = false
        viewState.searchQuery = null
    }
    LaunchedEffect(contentActive, searching, focusPending) {
        if (contentActive && searching && focusPending) {
            withFrameNanos { }
            if (searchFocus.requestSearchFocus { contentActive && viewState.searchQuery != null } &&
                platformKind == PlatformKind.ANDROID) keyboard?.show()
            focusPending = false
        }
    }
    SearchLayerBackHandler(contentActive && searching) { finishSearch() }
    // The history shortcut selects this tab without resetting the saved library filters.
    val folder = viewState.folder.takeUnless { showingHistory }
    val order = if (showingHistory) 0 else viewState.order.coerceIn(orderLabels.indices)
    LaunchedEffect(active, showingHistory) {
        optionsOpen = false
        if (!active) {
            selectedId = null
            historyId = null
            pendingEntryAction = null
        }
    }
    val historyEntry = historyId?.takeIf { active && !state.libraryReadUnavailable }
        ?.let { id -> history.owners[id]?.takeIf { !history.bySubject[id].isNullOrEmpty() } }
    LaunchedEffect(historyId, historyEntry) {
        if (historyId != null && historyEntry == null) historyId = null
    }
    val folders = remember(state.library) {
        state.library.map { it.folder }.filter { it.isNotBlank() }.distinct().sorted()
    }
    // History always covers all folders. Switching back restores the collection's folder.
    val collectionFolder = viewState.folder
    val visibleLibrary = remember(history, pendingHistory) {
        if (pendingHistory.isEmpty()) state.library else state.library.map { entry ->
            val id = entry.subject.id
            if (entry.resume == null || history.bySubject[id]?.any { it.episodeId == entry.resume.episodeId } == true) entry
            else entry.copy(resume = null)
        }
    }
    val counts = remember(visibleLibrary, history, collectionFolder, state.libraryReadUnavailable) {
        if (state.libraryReadUnavailable) null else {
            var all = 0
            var followed = 0
            for (entry in visibleLibrary) {
                if (collectionFolder != null && collectionFolder != entry.folder) continue
                if (entry.followed || entry.resume != null) all++
                if (entry.followed) followed++
            }
            listOf(all, followed, history.bySubject.size)
        }
    }
    val (today, zone) = rememberAnimeCalendar(contentActive && showingHistory && !state.libraryReadUnavailable)
    val sortedEntries = if (state.libraryReadUnavailable) emptyList() else if (showingHistory) {
        rememberHistoryScope(history, viewState.historyRange,
            viewState.historyUnfinished, viewState.historyFollowed, today, zone)
    } else remember(visibleLibrary, filter, folder, order) {
        val sorted = compareByDescending<AnimeLibraryEntry> { it.pinned }
        val byPreference = when (order) {
            1 -> sorted.thenBy { it.subject.title }
            2 -> sorted.thenByDescending { it.subject.year ?: 0 }.thenBy { it.subject.title }
            else -> sorted.thenByDescending { it.resume?.updatedAt ?: it.updatedAt }
        }
        visibleLibrary.asSequence().filter { folder == null || it.folder == folder }
            .filter { when (filter) {
                1 -> it.followed
                else -> it.followed || it.resume != null
            } }.sortedWith(byPreference).toList()
    }
    val terms = remember(term) { readingTerms(term) }
    val matches = rememberReadingMatches(sortedEntries, terms, showingHistory, queue.takeIf { showingHistory },
        state.sourceExtensions.takeIf { showingHistory }, state.sourceResults.takeIf { showingHistory },
        keepPrevious = false) { entry ->
        val subject = entry.subject
        buildString {
            appendLine(subject.title)
            appendLine(subject.originalTitle.orEmpty())
            appendLine(entry.folder)
            subject.year?.let { appendLine(it.toString()) }
            subject.aliases.forEach { appendLine(it) }
            if (showingHistory) entry.resume?.let { row ->
                appendLine(row.episodeTitle)
                appendLine(animeWatchedEpisodeName(entry, row, history.catalogue[subject.id]?.get(row.episodeId)))
                appendLine(queue.source(entry.subject.id, row, state))
            }
        }
    }
    // Apply the status after text matching so switching a status never rebuilds the pinyin index.
    val statusCounts = remember(filter, matches) {
        if (filter != 1 || matches == null) null else {
            val totals = matches.groupingBy { it.status }.eachCount()
            followedFilters.map { if (it == null) matches.size else totals[it] ?: 0 }
        }
    }
    val entries = remember(matches, showingHistory, historyMode, followedStatus) {
        val rows = matches.orEmpty()
        when {
            followedStatus != null -> rows.filter { it.status == followedStatus }
            !showingHistory || historyMode == 1 -> rows
            historyMode == 2 -> rows.filter { it.resume?.localDownloadId != null }
            historyMode == 3 -> rows.filter { it.resume?.isHandoff == true }
            else -> rows.distinctBy { it.subject.id }
        }
    }
    val showContinuation = term.isEmpty() && filter == 0 && folder == null && order == 0 && !state.libraryReadUnavailable
    val continuation = remember(entries, showContinuation, controller, state.detail, state.dismissedResume) {
        if (!showContinuation) return@remember null
        var latest: AnimeLibraryEntry? = null
        for (entry in entries) {
            val progress = entry.resume ?: continue
            if (latest != null && progress.updatedAt <= (latest.resume?.updatedAt ?: 0L)) continue
            if (state.canContinueWatching(entry, controller)) latest = entry
        }
        latest
    }
    val works = remember(entries, continuation) {
        if (continuation == null) entries else entries.filterNot { it.subject.id == continuation.subject.id }
    }
    val days: Map<LocalDate?, List<AnimeLibraryEntry>> = remember(works, showingHistory, zone) {
        if (!showingHistory) mapOf<LocalDate?, List<AnimeLibraryEntry>>(null to works) else works.groupBy { entry ->
            val time = entry.resume?.updatedAt ?: 0L
            if (time > 0L) Instant.fromEpochMilliseconds(time).toLocalDateTime(zone).date else null
        }
    }
    // Per-episode, source and search matches are not a partition of the work's watch time.
    val showWatchTime = showingHistory && !searching && !historyFiltered && !perEpisode &&
        !state.libraryReadUnavailable && matches != null
    val footprintVisit = remember(active, showWatchTime, state.libraryRestoreEpoch) { AnimeFootprintVisit() }
    val recordedWatchMillis = remember(showWatchTime, entries) {
        if (!showWatchTime) 0L else entries.fold(0L) { total, entry ->
            total + minOf(entry.visibleWatchMillis, Long.MAX_VALUE - total)
        }
    }
    fun playHistoryEpisode(entry: AnimeLibraryEntry, choice: AnimeWatchProgress) {
        val id = entry.subject.id
        if (!active || pendingHistory.any { it.entry.subject.id == id && (it.episode == null || it.episode == choice) }) return
        if (choice.localDownloadId != null && queue.generation(id, choice) != controller.historyDownloadGeneration(id, choice)) {
            dev.mangaflow.ui.platform.PlatformNotices.show("离线文件已变化，请重新选择。")
            return
        }
        controller.state.value.playCurrentHistoryEpisode(id, choice, state.libraryRestoreEpoch, onResumeEpisode)
    }
    val surface = MaterialTheme.colorScheme.surface
    val listBackground = remember(surface) {
        Brush.verticalGradient(listOf(surface.copy(alpha = .40f), surface.copy(alpha = .65f)))
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val split = !state.libraryReadUnavailable && maxWidth >= 825.dp * scale && maxHeight >= 385.dp * scale
        val previewWidth = (minOf(maxWidth, 1400.dp) * .43f).coerceIn(330.dp, 516.dp * scale)
        val listWidth = if (split) minOf(maxWidth, 1400.dp) - previewWidth - 20.dp else minOf(maxWidth, MangaLayout.ListWidth)
        val compactFilters = listWidth < 440.dp * scale
        val rowWidth = (listWidth - 28.dp).coerceAtLeast(0.dp)
        val preview = if (split) remember(entries, viewState.previewId, viewState.previewEpisode, perEpisode, continuation) {
            entries.firstOrNull { it.subject.id == viewState.previewId &&
                (!perEpisode || it.resume?.episodeId == viewState.previewEpisode) } ?: continuation ?: entries.firstOrNull()
        } else null
        Row(Modifier.widthIn(max = if (split) 1400.dp else MangaLayout.ListWidth).fillMaxSize()
            .animeLocalFind(contentActive, searching, !state.libraryReadUnavailable, ::startSearch, ::finishSearch),
            horizontalArrangement = Arrangement.spacedBy(if (split) 20.dp else 0.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (searching) {
                    CatalogueKeywordField(viewState.searchQuery.orEmpty(), {
                        if (contentActive && viewState.searchQuery != null) viewState.searchQuery = it
                    }, if (showingHistory) "片名、集数、来源或版本" else "片名、别名、年份或拼音",
                        contentActive, Modifier.weight(1f), focusRequester = searchFocus, paneFocus = finder)
                    AnimeQuietLabel(if (matches == null) "查找中" else if (perEpisode) "${entries.size} 集" else "${entries.size} 部")
                    MotionIconButton(onClick = ::finishSearch, enabled = contentActive,
                        modifier = Modifier.size(44.dp), tooltip = "关闭查找") {
                        Icon(Icons.Outlined.Close, "关闭查找", Modifier.size(20.dp))
                    }
                } else {
                    CollectionTabs(filterLabels, filter, { viewState.filter = it },
                        Modifier.weight(1f), enabled = contentActive, counts = counts,
                        descriptions = listOf("全部番剧", "已追番", "观看历史"))
                    val searchLabel = if (showingHistory) "查找观看历史" else "查找当前片单"
                    MotionIconButton(onClick = ::startSearch, enabled = contentActive && !state.libraryReadUnavailable,
                        modifier = Modifier.size(44.dp), tooltip = searchLabel) {
                        Icon(Icons.Outlined.Search, searchLabel, Modifier.size(20.dp))
                    }
                    Box {
                        val optionLabel = if (showingHistory) "筛选观看历史" else "片单选项"
                        MotionIconButton(onClick = { optionsOpen = true }, enabled = contentActive && !state.libraryReadUnavailable,
                            modifier = Modifier.size(44.dp), tooltip = optionLabel) {
                            Icon(if (folder == null) Icons.Outlined.FilterList else Icons.Outlined.Folder,
                                optionLabel, Modifier.size(20.dp),
                                tint = if (historyFiltered) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        }
                        CompactGlassPopover(optionsOpen && active, backdrop, onDismiss = { optionsOpen = false },
                            sizeToContent = platformKind == PlatformKind.DESKTOP, actionNavigation = true,
                            onPresenceChange = { optionsPresent = it }) {
                            if (showingHistory) {
                                if (showWatchTime && entries.isNotEmpty())
                                    CompactMenuAction(Icons.Outlined.BarChart, "查看观看足迹", onClick = {
                                        footprintVisit.expanded = true
                                        scroll.requestScrollToItem(0)
                                        optionsOpen = false
                                    })
                                AnimeQuietLabel("进度记录时间", Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                                rangeLabels.forEachIndexed { index, label ->
                                    CompactMenuAction(if (index == viewState.historyRange) Icons.Outlined.Check else Icons.Outlined.History,
                                        label, onClick = { viewState.historyRange = index; optionsOpen = false })
                                }
                                AnimeQuietLabel("观看状态", Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                                CompactMenuAction(if (viewState.historyUnfinished) Icons.Outlined.Check else Icons.Outlined.PlayArrow,
                                    "仅未看完", onClick = { viewState.historyUnfinished = !viewState.historyUnfinished; optionsOpen = false })
                                CompactMenuAction(if (viewState.historyFollowed) Icons.Outlined.Check else Icons.Outlined.BookmarkBorder,
                                    "仅已追番", onClick = { viewState.historyFollowed = !viewState.historyFollowed; optionsOpen = false })
                                if (historyFiltered) CompactMenuAction(Icons.Outlined.Refresh, "清除筛选",
                                    onClick = { viewState.resetHistoryFilters(); optionsOpen = false })
                                return@CompactGlassPopover
                            }
                            if (state.canUndo) CompactMenuAction(Icons.Outlined.Undo, "撤销上次修改",
                                onClick = { optionsOpen = false; controller.undo() })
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
            }
            if (filter == 1 && !state.libraryReadUnavailable &&
                (followedStatus != null || (counts?.getOrNull(1) ?: 0) > 0)) {
                CollectionTabs(followedLabels, followedFilters.indexOf(followedStatus),
                    { index -> if (contentActive && viewState.filter == 1) viewState.followedFilter = followedFilters[index]?.name },
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp), enabled = contentActive, counts = statusCounts,
                    descriptions = listOf("全部追番状态") + followedLabels.drop(1))
            }
            if (showingHistory) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CollectionTabs(listOf("按番剧", "逐集", "离线", "接力"), historyMode, { viewState.historyMode = it },
                    Modifier.weight(1f), enabled = contentActive,
                    descriptions = listOf("每部最近观看", "全部分集记录", "离线观看记录", "从其他设备同步的分集记录"))
                if (historyFiltered) {
                    val filters = listOfNotNull(rangeLabels[viewState.historyRange].takeIf { viewState.historyRange != 0 },
                        "未看完".takeIf { viewState.historyUnfinished }, "已追番".takeIf { viewState.historyFollowed })
                    val description = "清除筛选，" + filters.joinToString("，")
                    MotionTextButton(onClick = viewState::resetHistoryFilters, enabled = contentActive,
                        modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = description },
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(if (compactFilters && filters.size > 1) "筛选 ${filters.size}" else filters.joinToString(" · "),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Outlined.Close, null, Modifier.size(15.dp))
                    }
                } else if (!searching && !state.libraryReadUnavailable && matches != null) AnimeQuietLabel(
                    when {
                        perEpisode -> "${entries.size} 集"
                        else -> "${entries.size} 部"
                    }, Modifier.padding(end = 10.dp))
            }
            if (folder != null || order != 0) Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimeQuietLabel(listOfNotNull(folder?.ifBlank { "未分组" }, orderLabels[order].takeIf { order != 0 })
                    .joinToString(" · "), Modifier.weight(1f))
                MotionIconButton(onClick = { viewState.folder = null; viewState.order = 0 },
                    enabled = contentActive, modifier = Modifier.size(44.dp),
                    tooltip = "重置筛选和排序") { Icon(Icons.Outlined.Close, "重置筛选和排序", Modifier.size(16.dp)) }
            }
            val positionKey = if (showingHistory)
                "history:$historyMode:${viewState.historyRange}:${viewState.historyUnfinished}:${viewState.historyFollowed}"
                else "$filter:${folder?.length ?: -1}:$folder:$order:${followedStatus?.name.orEmpty()}"
            AnimeFindResultsBox(finder, contentActive && searching,
                Modifier.weight(1f).fillMaxWidth().mangaHazeSource(backdrop).background(listBackground)) {
                positions.SaveableStateProvider(if (term.isEmpty()) positionKey else "find:$positionKey") {
                    val savedPosition = if (term.isEmpty() && filter != 1 && folder == null && order == 0 &&
                        !perEpisode && !historyFiltered) scroll
                        else rememberLazyListState()
                    // A one-row loading state must not clamp the restored result position.
                    val position = if (matches == null) remember { LazyListState() } else savedPosition
                    val artwork = rememberDiscoveryArtwork(contentActive, position)
                    fun recordKey(entry: AnimeLibraryEntry): String {
                        val id = entry.subject.id
                        return if (perEpisode) "episode:${id.length}:$id:${entry.resume?.episodeId}" else "work:$id"
                    }
                    if (term.isNotEmpty()) {
                        var previousTerm by rememberSaveable { mutableStateOf(term) }
                        LaunchedEffect(term) {
                            if (previousTerm != term) savedPosition.requestScrollToItem(0)
                            previousTerm = term
                        }
                    }
                    LazyColumn(Modifier.fillMaxSize().motionInputGate(contentActive)
                        .dismissSearchKeyboardOnScroll(contentActive && searching),
                        state = position, userScrollEnabled = contentActive,
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = contentBottomPadding),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (state.libraryReadUnavailable) item(key = "library-unavailable") {
                            AnimeMessage(if (showingHistory) "观看历史暂时无法读取" else "片单暂时无法读取",
                                "本地记录已保留。存储恢复前，新观看进度无法保存。",
                                action = "去发现", onAction = onDiscover)
                        }
                        if (showWatchTime && entries.isNotEmpty()) item(key = "watch-footprints") {
                            AnimeWatchFootprints(footprintVisit, entries, recordedWatchMillis, today, backdrop,
                                active = contentActive, visible = artwork.shows("watch-footprints")) { shown ->
                                val id = shown.subject.id
                                val live = controller.state.value
                                val checkpoint = shown.resume
                                if (contentActive && viewState.filter == 2 && viewState.historyMode == 0 &&
                                    viewState.searchQuery == null && viewState.historyRange == 0 &&
                                    !viewState.historyUnfinished && !viewState.historyFollowed) {
                                    if (!live.libraryReadUnavailable && checkpoint != null &&
                                        live.libraryRestoreEpoch == state.libraryRestoreEpoch &&
                                        live.library.any { it.subject.id == id && it == history.owners[id] } &&
                                        controller.historyChoiceCurrent(id, checkpoint, state.libraryRestoreEpoch) &&
                                        pendingHistory.none { it.entry.subject.id == id && (it.episode == null || it.episode == checkpoint) })
                                        historyId = id
                                    else dev.mangaflow.ui.platform.PlatformNotices.show("观看记录已变化，请重新选择。")
                                }
                            }
                        }
                        if (continuation != null) {
                            item(key = continuation.subject.id, contentType = "resume-feature") {
                                AnimeLibraryWorkRow(continuation, animeContinuationLabel(continuation, controller),
                                    onOpen = { if (split) viewState.previewId = continuation.subject.id else onResume(continuation) },
                                    onActivate = ({ onResume(continuation) }).takeIf { split },
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null,
                                        placementSpec = if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null),
                                    featured = !split, active = contentActive, rowWidth = rowWidth,
                                    loadArtwork = artwork.shows(continuation.subject.id),
                                    previewSelected = if (split) preview?.subject?.id == continuation.subject.id else null,
                                    onManage = { selectedEpisode = null; entryPresent = true; selectedId = continuation.subject.id })
                            }
                        }
                        if (!searching && !showingHistory && state.reviews.isNotEmpty()) item(key = "reviews") {
                            AnimeSelection("待核对的追番记录", "${state.reviews.size} 项待确认", false, onReview)
                        }
                        if (matches == null && !state.libraryReadUnavailable) item(key = "finding") {
                            QuietLoading(if (showingHistory) "正在查找观看历史" else "正在查找片单")
                        } else if (entries.isEmpty() && !state.libraryReadUnavailable) item(key = "empty-library") {
                            val canClear = !showingHistory && (folder != null || (filter != 0 && state.library.any {
                                it.followed || it.resume != null
                            }))
                            val resetHistory = showingHistory && (historyFiltered || perEpisode)
                            val resetStatus = followedStatus != null && !matches.isNullOrEmpty()
                            AnimeMessage(when {
                                resetStatus -> "没有标为「${animeStatusLabel(followedStatus)}」的番剧"
                                term.isNotEmpty() -> "没有匹配的番剧"
                                historyFiltered -> "没有符合筛选条件的记录"
                                historyMode == 2 -> "还没有离线观看记录"
                                historyMode == 3 -> "暂无接力记录"
                                folder != null -> "这个文件夹里暂时没有番剧"
                                filter == 2 -> "还没有观看记录"
                                filter == 1 -> "还没有追番"
                                else -> "片单还是空的"
                            }, when {
                                resetStatus -> "切换追番状态即可查看其他作品。"
                                showingHistory && term.isNotEmpty() -> "试试片名、集数、来源或离线版本。"
                                term.isNotEmpty() -> "可以组合输入片名、拼音、文件夹或年份。"
                                historyFiltered -> "试试更长的时间范围，或清除观看状态筛选。"
                                historyMode == 2 -> "这里显示从已下载视频播放过的剧集。"
                                historyMode == 3 -> "其他设备同步的剧集会显示在这里。本机接着看并保存后，可在逐集记录中找到。"
                                folder != null -> null
                                filter == 2 -> "看过的番剧和进度会出现在这里。"
                                else -> "在番剧详情页点追番，把想看的作品收进来。"
                            }, action = when {
                                resetStatus -> "不限状态"
                                searching -> "关闭查找"
                                resetHistory -> "全部历史"
                                canClear -> "查看片单"
                                else -> "去发现"
                            }, onAction = {
                                if (resetStatus) viewState.followedFilter = null
                                else if (searching) finishSearch() else if (resetHistory) {
                                    viewState.historyMode = 0
                                    viewState.resetHistoryFilters()
                                } else if (canClear) {
                                    viewState.filter = 0
                                    viewState.folder = null
                                } else onDiscover()
                            })
                        }
                        if (works.isNotEmpty() && !showingHistory) item(key = "list-title") {
                            AnimeLibrarySection(when (filter) {
                                1 -> followedStatus?.let(::animeStatusLabel) ?: "已追番"
                                else -> if (continuation == null) "我的番剧" else "其他番剧"
                            }, count = works.size.takeUnless { state.libraryReadUnavailable })
                        }
                        days.forEach { (date, records) ->
                            if (showingHistory) item(key = "date:$date", contentType = "date") {
                                PhoneHistoryDate(readingHistoryDay(date, today), records.size, if (perEpisode) "集" else "部")
                            }
                            items(records, key = ::recordKey, contentType = { "library-work" }) { entry ->
                                val record = entry.resume
                                val historyRecord = record?.takeIf { showingHistory }
                                val historyPlayback = historyRecord?.let {
                                    animeHistoryPlayback(entry, it, state.episodeProgress, state.detail, queue)
                                }
                                val action = when (historyPlayback) {
                                    AnimeHistoryPlayback.UNAVAILABLE -> "查看详情"
                                    null -> remember(controller, entry, state.detail, state.dismissedResume[entry.subject.id]) {
                                        animeContinuationLabel(entry, controller)
                                    }
                                    else -> historyPlayback.label
                                }
                                val activate = {
                                    viewState.previewId = entry.subject.id
                                    viewState.previewEpisode = record?.episodeId
                                    if (historyRecord != null && historyPlayback != AnimeHistoryPlayback.UNAVAILABLE)
                                        playHistoryEpisode(entry, historyRecord)
                                    else if (record == null || showingHistory) onOpen(entry.subject)
                                    else onResume(entry)
                                }
                                SwipeToRemove(onRemove = {
                                    if (showingHistory) removeHistory(entry)
                                    else controller.editShownLibraryEntry(entry, state.libraryRestoreEpoch, followed = false)
                                }, modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null,
                                    placementSpec = if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null),
                                    enabled = contentActive && !state.libraryReadUnavailable && filter != 0,
                                    label = if (!showingHistory) "取消追番" else if (singleRemoval) "移除本集记录" else "移除整部观看记录",
                                    transparentBackground = true) {
                                    AnimeLibraryWorkRow(entry, action,
                                        onOpen = {
                                            if (split) {
                                                viewState.previewId = entry.subject.id
                                                viewState.previewEpisode = record?.episodeId
                                            } else activate()
                                        },
                                        onActivate = activate.takeIf { split },
                                        onHistory = if (historyRecord != null) {
                                            { historyId = entry.subject.id }
                                        } else null,
                                        onManage = {
                                            selectedEpisode = historyRecord
                                            entryPresent = true
                                            selectedId = entry.subject.id
                                        },
                                        showRatings = !showingHistory && !split, active = contentActive, historyPlayback = historyPlayback,
                                        loadArtwork = artwork.shows(recordKey(entry)),
                                        rowWidth = rowWidth,
                                        historySource = historyRecord?.let { queue.source(entry.subject.id, it, state) },
                                        hiddenResume = historyRecord != null && history.owners[entry.subject.id]?.resume == historyRecord &&
                                            historyRecord.updatedAt <=
                                            (state.dismissedResume[entry.subject.id] ?: -1L),
                                        previewSelected = if (split) preview?.subject?.id == entry.subject.id &&
                                            (!perEpisode || preview?.resume?.episodeId == record?.episodeId) else null)
                                }
                            }
                        }
                    }
                    if (platformKind == PlatformKind.DESKTOP) DesktopVerticalScrollbar(position,
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
                }
            }
        }
        if (preview != null) key(preview.subject.id, preview.resume?.episodeId) {
            val record = preview.resume
            val playback = record?.takeIf { showingHistory }?.let {
                animeHistoryPlayback(preview, it, state.episodeProgress, state.detail, queue)
            }
            val canResume = record != null && playback != AnimeHistoryPlayback.UNAVAILABLE
            val records = history.bySubject[preview.subject.id].orEmpty()
            AnimeDesktopLibraryPreview(preview, records, state, queue, contentActive,
                actionLabel = if (canResume) playback?.label ?: animeContinuationLabel(preview, controller) else null,
                onPlay = {
                    if (contentActive && record != null) {
                        if (showingHistory) playHistoryEpisode(preview, record) else onResume(preview)
                    }
                }, onOpen = { onOpen(preview.subject) },
                onEpisode = { playHistoryEpisode(preview, it) },
                modifier = Modifier.width(previewWidth)
                    .fillMaxHeight().padding(end = 18.dp))
        } else if (split) Spacer(Modifier.width(previewWidth))
        }
        MangaSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp)
            .padding(bottom = contentBottomPadding))
    }

    AnimeLibraryEntryPanel(selectedId?.takeIf { active }?.let { id -> state.library.firstOrNull { it.subject.id == id } },
        controller, backdrop, folders, state.libraryRestoreEpoch, selectedEpisode,
        onRemoveEpisode = { owner, record ->
            removeHistory(owner.copy(resume = record), single = true)
            selectedId = null
        },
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
        AnimeEpisodeHistorySheet(entry, state, controller, backdrop,
            shownRecords = history.bySubject[entry.subject.id], shownQueue = queue, onDismiss = { historyId = null },
            onContinue = { progress -> playHistoryEpisode(entry, progress) })
    }
}

@Composable
private fun AnimeLibrarySection(title: String, count: Int? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        val subtitle = count?.let { "$it 部" }
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End)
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
    hiddenResume: Boolean = false,
    historySource: String? = null,
    rowWidth: Dp = MangaLayout.ListWidth,
    loadArtwork: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val resume = entry.resume
    val interaction = remember(entry.subject.id) { MutableInteractionSource() }
    val shape = RoundedCornerShape(if (featured) 22.dp else 14.dp)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val stackActions = onManage != null && onHistory != null && rowWidth < 302.dp * scale
    val buttons = if (stackActions) 1 else (if (onManage != null) 1 else 0) + (if (onHistory != null) 1 else 0)
    val textRoom = rowWidth - 44.dp * buttons - 20.dp
    val includePoster = textRoom >= 62.dp + 106.dp * scale
    val prominent = featured && textRoom >= 82.dp + 128.dp * scale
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
            previewSelected == true -> Modifier.background(colors.secondaryContainer)
            featured -> Modifier.background(lerp(colors.surface, colors.primary, .07f))
            else -> Modifier
        }),
        verticalAlignment = Alignment.CenterVertically) {
        var rowFocused by remember(entry.subject.id) { mutableStateOf(false) }
        val keyboard = Modifier.onFocusChanged {
            rowFocused = it.isFocused
            if (it.isFocused && active && previewSelected == false) onOpen()
        }.onPreviewKeyEvent { event ->
            if (!active || !rowFocused || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) false
            else when {
                onManage != null && (event.key == Key.Menu || event.key == Key.F10 && event.isShiftPressed) -> {
                    if (event.type == KeyEventType.KeyDown) onManage()
                    true
                }
                onActivate != null && event.key == Key.Enter -> {
                    if (event.type == KeyEventType.KeyUp) onActivate()
                    true
                }
                else -> false
            }
        }
        Row(Modifier.weight(1f).clip(shape).then(keyboard).catalogueRowFeedback(interaction)
            .motionPress(interaction, enabled = active, pressedScale = .99f)
            .combinedClickable(enabled = active, interactionSource = interaction, indication = null,
                role = if (previewSelected == null) Role.Button else Role.Tab,
                onClickLabel = if (previewSelected == null) actionLabel else "预览这部番剧", onClick = onOpen,
                onDoubleClick = onActivate,
                onLongClickLabel = if (onManage != null) "管理番剧" else null, onLongClick = onManage)
            .then(if (previewSelected == null) Modifier else Modifier.semantics {
                selected = previewSelected
                if (active && onActivate != null) customActions = listOf(CustomAccessibilityAction(actionLabel) {
                    onActivate()
                    true
                })
            })
            .padding(start = if (featured) 8.dp else 4.dp, end = 4.dp,
                top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (prominent) {
                // Only the lead poster supplies pixels to its own play lens.
                val artwork = rememberHazeState()
                Box(Modifier.size(70.dp, 105.dp), contentAlignment = Alignment.BottomEnd) {
                    AnimePoster(entry, Modifier.fillMaxSize().mangaHazeSource(artwork), loadArtwork = loadArtwork)
                    LiquidGlassSurface(artwork, Modifier.padding(4.dp).size(28.dp),
                        cornerRadius = 14.dp, role = GlassSurfaceRole.ARTWORK,
                        trackPointer = true, elevation = 0.dp, preferSource = true,
                        surfaceColor = colors.surface, contentColor = colors.onSurface) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.align(Alignment.Center).size(19.dp))
                    }
                }
            } else if (includePoster) AnimePoster(entry, Modifier.size(50.dp, 75.dp), loadArtwork = loadArtwork)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (featured) Text(actionLabel, style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(entry.subject.title.ifBlank { entry.subject.originalTitle }, style = animeWorkTitleStyle(large = prominent),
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
                    AnimeHistoryActionLine(historyPlayback, resume.updatedAt, historySource)
                else if (!historySource.isNullOrBlank()) AnimeQuietLabel(historySource)
                if (extra.isNotBlank() && !featured && historyPlayback == null) Text(extra, style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (showRatings) AnimeSubjectRatings(entry.subject, enabled = active && loadArtwork)
            }
        }
        val actions: @Composable () -> Unit = {
            if (onHistory != null) {
                val historyLabel = if (hiddenResume) "已从继续观看隐藏，查看逐集记录并恢复" else "逐集观看记录"
                MotionIconButton(onClick = onHistory, enabled = active, modifier = Modifier.size(44.dp), tooltip = historyLabel) {
                    if (hiddenResume) Icon(Icons.Outlined.VisibilityOff, historyLabel, Modifier.size(20.dp), tint = colors.primary)
                    else HistoryActionIcon(active = false, description = historyLabel, modifier = Modifier.size(20.dp))
                }
            }
            if (onManage != null) MotionIconButton(onClick = onManage, enabled = active,
                modifier = Modifier.size(44.dp), tooltip = "管理这部番剧") {
                Icon(Icons.Outlined.MoreHoriz, "管理番剧", Modifier.size(19.dp))
            }
        }
        if (stackActions) Column { actions() } else actions()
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
    backdrop: HazeState, folders: List<String>, epoch: Long, selectedEpisode: AnimeWatchProgress?,
    onRemoveEpisode: (AnimeLibraryEntry, AnimeWatchProgress) -> Unit, onOpen: (AnimeLibraryEntry) -> Unit,
    onHistory: (AnimeLibraryEntry) -> Unit, onDismiss: () -> Unit, onClosed: () -> Unit) {
    var retained by remember { mutableStateOf<AnimeLibraryEntry?>(null) }
    SideEffect { if (entry != null) retained = entry }
    val shown = entry ?: retained
    var section by remember(shown?.subject?.id, epoch) { mutableIntStateOf(0) }
    var confirmation by remember(shown?.subject?.id, epoch) { mutableStateOf<AnimeController.HistoryRemoval?>(null) }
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
                            if (root) AnimePoster(shown, Modifier.width(42.dp).height(62.dp))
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
                                    controller.editShownLibraryEntry(shown, epoch, pinned = !shown.pinned); onDismiss()
                                })
                                CompactMenuAction(Icons.Outlined.Folder, shown.folder.ifBlank { "移动到文件夹" }, onClick = { section = 1 })
                                CompactMenuAction(Icons.Outlined.BookmarkBorder, if (shown.followed) "取消追番" else "加入追番", onClick = {
                                    controller.editShownLibraryEntry(shown, epoch, followed = !shown.followed); onDismiss()
                                })
                                if (selectedEpisode != null) CompactMenuAction(Icons.Outlined.DeleteOutline,
                                    "移除本集记录 · ${animeWatchedEpisodeName(shown, selectedEpisode)}",
                                    onClick = { onRemoveEpisode(shown, selectedEpisode) })
                                CompactMenuAction(Icons.Outlined.History, "清除整部观看记录",
                                    enabled = shown.resume != null || selectedEpisode != null || shown.visibleWatchMillis > 0L,
                                    onClick = {
                                        confirmation = controller.prepareHistoryRemoval(shown, epoch)
                                        if (confirmation != null) section = 2
                                    })
                                CompactMenuAction(Icons.Outlined.DeleteOutline, "移除这部番剧", destructive = true,
                                    onClick = {
                                        confirmation = controller.prepareHistoryRemoval(shown, epoch, removeEntry = true)
                                        if (confirmation != null) section = 3
                                    })
                            }
                            1 -> {
                                AnimeTextField(folderDraft, { folderDraft = it }, "文件夹名称，留空放入未分组", Modifier.padding(vertical = 10.dp))
                                folders.forEach { name -> AnimeSelection(name, selected = folderDraft == name,
                                    onClick = { folderDraft = name }) }
                                MotionButton(onClick = { controller.editShownLibraryEntry(shown, epoch, folder = folderDraft); onDismiss() },
                                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp)) { Text("保存文件夹") }
                            }
                            else -> {
                                Text(if (page == 2) "清除这部番的逐集观看位置和已记录时长。追番和已看标记保留。"
                                    else "移除这部番的本地追番、观看记录与来源关联。此操作不会删除追番平台的数据。",
                                    Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium)
                                MotionButton(onClick = {
                                    val ticket = confirmation
                                    if (ticket != null && (page == 3) == ticket.removeEntry) {
                                        confirmation = null
                                        controller.removeShownHistory(ticket)
                                        onDismiss()
                                    }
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
