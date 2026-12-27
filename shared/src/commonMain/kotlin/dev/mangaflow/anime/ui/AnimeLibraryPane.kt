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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
    coversState: MutableState<Boolean>,
    val returns: AnimeShelfReturn,
) {
    var covers by coversState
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
internal fun rememberAnimeLibraryViewState(epoch: Long): AnimeLibraryViewState {
    val filter = rememberSaveable { mutableIntStateOf(0) }
    val folder = rememberSaveable { mutableStateOf<String?>(null) }
    val order = rememberSaveable { mutableIntStateOf(0) }
    val preview = rememberSaveable(epoch) { mutableStateOf<String?>(null) }
    val search = rememberSaveable { mutableStateOf<String?>(null) }
    val historyQuery = rememberSaveable { mutableStateOf<String?>(null) }
    val historyMode = rememberSaveable { mutableIntStateOf(0) }
    val range = rememberSaveable { mutableIntStateOf(0) }
    val unfinished = rememberSaveable { mutableStateOf(false) }
    val followed = rememberSaveable { mutableStateOf(false) }
    val episode = rememberSaveable(epoch) { mutableStateOf<String?>(null) }
    val libraryTab = rememberSaveable { mutableIntStateOf(1) }
    val followedFilter = rememberSaveable { mutableStateOf<String?>(null) }
    val positions = key(epoch) { rememberSaveableStateHolder() }
    val covers = rememberSaveable { mutableStateOf(true) }
    val returns = key(epoch) { rememberSaveable(saver = AnimeShelfReturn.Saver) { AnimeShelfReturn() } }
    return remember(positions) {
        AnimeLibraryViewState(filter, folder, order, preview, search, historyQuery, historyMode, range, unfinished,
            followed, episode, libraryTab, followedFilter, positions, covers, returns)
    }
}


@Composable
internal fun AnimeLibrary(
    state: AnimeScreenState,
    scroll: LazyGridState,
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
    var historyOrigin by remember(state.libraryRestoreEpoch) { mutableStateOf<AnimeLibraryEntry?>(null) }
    var pendingEntryAction by remember(state.libraryRestoreEpoch) { mutableStateOf<Pair<String, Boolean>?>(null) }
    val positions = viewState.positions
    val snackbar = remember(state.libraryRestoreEpoch) { SnackbarHostState() }
    val removalScope = key(state.libraryRestoreEpoch, active) { rememberCoroutineScope() }
    var pendingHistory by remember(state.libraryRestoreEpoch) { mutableStateOf<List<AnimeController.HistoryRemoval>>(emptyList()) }
    val latestState by rememberUpdatedState(state)
    val contentActive = active && !optionsOpen && !optionsPresent && !entryPresent && historyId == null
    val motion = LocalMotionEnabled.current
    val filterLabels = listOf("全部", "已追", "历史")
    val historyLabels = listOf("按番剧", "逐集", "离线", "接力")
    val historyDescriptions = listOf("每部最近观看", "全部分集记录", "离线观看记录", "从其他设备同步的分集记录")
    val loadingLibrary = !state.libraryLoaded && !state.libraryReadUnavailable && state.library.isEmpty()
    val orderLabels = listOf("最近观看", "作品名称", "年份")
    val filter = viewState.filter.coerceIn(filterLabels.indices)
    val showingHistory = filter == 2
    val followedStatus = if (filter == 1) AnimeWatchStatus.entries.firstOrNull {
        it.name == viewState.followedFilter
    } else null
    val historyMode = viewState.historyMode.takeIf { showingHistory && it in historyLabels.indices } ?: 0
    val perEpisode = historyMode != 0
    val rangeLabels = listOf("全部时间", "近 7 天", "近 30 天", "7 天以前", "今天", "昨天")
    val historyFiltered = showingHistory && (viewState.historyRange != 0 || viewState.historyUnfinished || viewState.historyFollowed)
    val singleRemoval = perEpisode || historyFiltered || !viewState.searchQuery.isNullOrBlank()
    val history = rememberAnimeHistoryIndex(state, pendingHistory)
    val queue = if (history.hasOffline) rememberAnimeHistoryQueue(controller) else AnimeHistoryQueue()
    fun showEpisodes(origin: AnimeLibraryEntry) {
        historyOrigin = origin
        historyId = origin.subject.id
    }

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
        if (historyId == null) historyOrigin = null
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
    val counts = remember(visibleLibrary, history, collectionFolder, state.libraryReadUnavailable, loadingLibrary) {
        if (loadingLibrary || state.libraryReadUnavailable) null else {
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
    val matches = rememberAnimeShelfMatches(sortedEntries, term, history.takeIf { showingHistory }, queue, state)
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
    val continuation = remember(entries, showContinuation, controller, state.detail, state.dismissedResume, queue) {
        if (!showContinuation) return@remember null
        var latest: AnimeLibraryEntry? = null
        for (entry in entries) {
            val progress = entry.resume ?: continue
            if (latest != null && progress.updatedAt <= (latest.resume?.updatedAt ?: 0L)) continue
            if (progress.localDownloadId != null && queue.generation(entry.subject.id, progress) == null) continue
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
    val positionKey = if (showingHistory)
        "history:$historyMode:${viewState.historyRange}:${viewState.historyUnfinished}:${viewState.historyFollowed}"
        else "$filter:${folder?.length ?: -1}:$folder:$order:${followedStatus?.name.orEmpty()}"
    val visitKey = if (term.isEmpty()) positionKey else "find:$positionKey"
    val keyboardInput = rememberKeyboardNavigation()
    fun recordKey(entry: AnimeLibraryEntry): String {
        val id = entry.subject.id
        return if (perEpisode) "episode:${id.length}:$id:${entry.resume?.episodeId}" else "work:$id"
    }
    fun leaving(entry: AnimeLibraryEntry) {
        viewState.previewId = entry.subject.id
        viewState.previewEpisode = entry.resume?.episodeId
        viewState.returns.leaving(visitKey, recordKey(entry), keyboardInput())
    }
    fun unavailable(entry: AnimeLibraryEntry): Boolean {
        val row = entry.resume ?: return false
        return !row.belongsToWatchHistory(entry.subject.id) ||
            row.localDownloadId != null && queue.generation(entry.subject.id, row) == null
    }
    fun activateShelf(entry: AnimeLibraryEntry) {
        val id = entry.subject.id
        val row = entry.resume
        val live = controller.state.value
        if (!active || live.libraryReadUnavailable || live.libraryRestoreEpoch != state.libraryRestoreEpoch ||
            live.library.none { it.subject.id == id && (row == null || it.resume == row) }) {
            dev.mangaflow.ui.platform.PlatformNotices.show("片单已变化，请重新选择。")
            return
        }
        if (row?.localDownloadId != null && !unavailable(entry) &&
            queue.generation(id, row) != controller.historyDownloadGeneration(id, row)) {
            dev.mangaflow.ui.platform.PlatformNotices.show("离线文件已变化，请重新选择。")
            return
        }
        leaving(entry)
        if (row == null || unavailable(entry)) onOpen(entry.subject) else onResume(entry)
    }
    fun playHistoryEpisode(entry: AnimeLibraryEntry, choice: AnimeWatchProgress) {
        val id = entry.subject.id
        if (!active || pendingHistory.any { it.entry.subject.id == id && (it.episode == null || it.episode == choice) }) return
        if (choice.localDownloadId != null && queue.generation(id, choice) != controller.historyDownloadGeneration(id, choice)) {
            dev.mangaflow.ui.platform.PlatformNotices.show("离线文件已变化，请重新选择。")
            return
        }
        controller.state.value.playCurrentHistoryEpisode(id, choice, state.libraryRestoreEpoch) { owner, checkpoint ->
            leaving(entry)
            onResumeEpisode(owner, checkpoint)
        }
    }
    val surface = MaterialTheme.colorScheme.surface
    val listBackground = remember(surface) {
        Brush.verticalGradient(listOf(surface.copy(alpha = .40f), surface.copy(alpha = .65f)))
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val split = !state.libraryReadUnavailable && !loadingLibrary && (entries.isNotEmpty() || searching && visibleLibrary.isNotEmpty()) &&
            minOf(maxWidth, 1400.dp) >= 825.dp * scale && maxHeight >= 385.dp * scale
        val previewWidth = (minOf(maxWidth, 1400.dp) * .43f).coerceIn(330.dp, 516.dp * scale)
        val listWidth = if (split) minOf(maxWidth, 1400.dp) - previewWidth - 20.dp else minOf(maxWidth, MangaLayout.ListWidth)
        val compactFilters = listWidth < 440.dp * scale
        val short = maxHeight < 300.dp * scale
        val halfHeight = maxHeight / 2
        val maxAnchorOffset = with(LocalDensity.current) { halfHeight.roundToPx().coerceAtLeast(0) }
        val rowWidth = (listWidth - 28.dp).coerceAtLeast(0.dp)
        val fitting = ((rowWidth + 12.dp) / (134.dp * scale + 12.dp)).toInt().coerceIn(1, 4)
        val cell = (rowWidth - 12.dp * (fitting - 1)) / fitting
        val canShowCovers = !showingHistory && fitting > 1 &&
            maxHeight >= cell * 1.5f + (if (filter == 1) 174.dp else 130.dp) * scale
        val columns = if (viewState.covers && canShowCovers && works.size > 1) fitting else 1
        val gallery = columns > 1
        val hasStatus = filter == 1 && (followedStatus != null || (counts?.getOrNull(1) ?: 0) > 0)
        val historyFilters = listOfNotNull(rangeLabels.getOrNull(viewState.historyRange)?.takeIf { viewState.historyRange != 0 },
            "未看完".takeIf { viewState.historyUnfinished }, "已追番".takeIf { viewState.historyFollowed })
        val shelfFilters = listOfNotNull(folder?.ifBlank { "未分组" }, orderLabels[order].takeIf { order != 0 })
        val filters = if (showingHistory) historyFilters else shelfFilters
        val narrowed = filters.isNotEmpty() || followedStatus != null || perEpisode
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
                    if (listWidth >= 320.dp * scale) AnimeQuietLabel(if (matches == null || loadingLibrary) "查找中"
                        else if (perEpisode) "${entries.size} 集" else "${entries.size} 部")
                    MotionIconButton(onClick = ::finishSearch, enabled = contentActive,
                        modifier = Modifier.size(44.dp), tooltip = "关闭查找") {
                        Icon(Icons.Outlined.Close, "关闭查找", Modifier.size(20.dp))
                    }
                } else {
                    val labels = when {
                        short && perEpisode -> listOf("全部", "已追", "历史 · ${historyLabels[historyMode]}")
                        short && followedStatus != null -> listOf("全部", "已追 · ${animeStatusLabel(followedStatus)}", "历史")
                        else -> filterLabels
                    }
                    CollectionTabs(labels, filter, { viewState.filter = it },
                        Modifier.weight(1f), enabled = contentActive, counts = counts,
                        descriptions = listOf("全部番剧", "已追番", "观看历史"))
                    val searchLabel = if (showingHistory) "查找观看历史" else "查找当前片单"
                    MotionIconButton(onClick = ::startSearch, enabled = contentActive && !state.libraryReadUnavailable,
                        modifier = Modifier.size(44.dp), tooltip = searchLabel) {
                        Icon(Icons.Outlined.Search, searchLabel, Modifier.size(20.dp))
                    }
                    Box {
                        val optionLabel = listOfNotNull(if (showingHistory) "筛选观看历史" else "片单选项",
                            if (showingHistory) historyLabels[historyMode] else followedStatus?.let(::animeStatusLabel),
                            filters.joinToString("，").takeIf { it.isNotEmpty() }).joinToString("，")
                        MotionIconButton(onClick = { optionsOpen = true }, enabled = contentActive && !state.libraryReadUnavailable,
                            modifier = Modifier.size(44.dp), tooltip = optionLabel) {
                            Icon(if (folder == null) Icons.Outlined.FilterList else Icons.Outlined.Folder,
                                optionLabel, Modifier.size(20.dp),
                                tint = if (narrowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        }
                        CompactGlassPopover(optionsOpen && active, backdrop, onDismiss = { optionsOpen = false },
                            sizeToContent = platformKind == PlatformKind.DESKTOP, actionNavigation = true,
                            onPresenceChange = { optionsPresent = it }) {
                            if (state.canUndo) CompactMenuAction(Icons.Outlined.Undo, "撤销上次修改",
                                onClick = { optionsOpen = false; controller.undo() })
                            if (showingHistory) {
                                if (short) historyDescriptions.forEachIndexed { index, label ->
                                    CompactMenuAction(if (index == historyMode) Icons.Outlined.Check else Icons.Outlined.History,
                                        label, onClick = { viewState.historyMode = index; optionsOpen = false })
                                }
                                if (showWatchTime && entries.isNotEmpty())
                                    CompactMenuAction(Icons.Outlined.BarChart, "查看观看足迹", onClick = {
                                        footprintVisit.expanded = true
                                        scroll.requestScrollToItem(0)
                                        optionsOpen = false
                                    })
                                AnimeQuietLabel("进度记录时间", Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                                listOf(0, 4, 5, 1, 2, 3).forEach { index ->
                                    CompactMenuAction(if (index == viewState.historyRange) Icons.Outlined.Check else Icons.Outlined.History,
                                        rangeLabels[index], onClick = { viewState.historyRange = index; optionsOpen = false })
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
                            if (canShowCovers && works.size > 1) CompactMenuAction(
                                if (viewState.covers) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                                if (viewState.covers) "换成紧凑列表" else "换成封面网格",
                                onClick = { viewState.covers = !viewState.covers; optionsOpen = false })
                            if (short && hasStatus) {
                                AnimeQuietLabel("追番状态", Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                                followedFilters.forEachIndexed { index, status ->
                                    CompactMenuAction(if (status == followedStatus) Icons.Outlined.Check else Icons.Outlined.BookmarkBorder,
                                        followedLabels[index], onClick = { viewState.followedFilter = status?.name; optionsOpen = false })
                                }
                            }
                            if (filters.isNotEmpty()) CompactMenuAction(Icons.Outlined.Refresh, "重置文件夹与排序",
                                onClick = { viewState.folder = null; viewState.order = 0; optionsOpen = false })
                            AnimeQuietLabel("排序", Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                            orderLabels.forEachIndexed { index, label ->
                                CompactMenuAction(if (order == index) Icons.Outlined.Check else Icons.Outlined.Sort, label,
                                    onClick = { viewState.order = index; optionsOpen = false })
                            }
                            AnimeQuietLabel("文件夹", Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                            CompactMenuAction(if (folder == null) Icons.Outlined.Check else Icons.Outlined.Folder, "全部文件夹",
                                onClick = { viewState.folder = null; optionsOpen = false })
                            CompactMenuAction(if (folder == "") Icons.Outlined.Check else Icons.Outlined.FolderOpen, "未分组",
                                onClick = { viewState.folder = ""; optionsOpen = false })
                            folders.forEach { name ->
                                CompactMenuAction(if (folder == name) Icons.Outlined.Check else Icons.Outlined.Folder, name,
                                    onClick = { viewState.folder = name; optionsOpen = false })
                            }
                        }
                    }
                }
            }
            if (!short && !state.libraryReadUnavailable && (hasStatus || showingHistory || filters.isNotEmpty())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (hasStatus) CollectionTabs(followedLabels, followedFilters.indexOf(followedStatus),
                        { index -> if (contentActive && viewState.filter == 1) viewState.followedFilter = followedFilters[index]?.name },
                        Modifier.weight(1f), enabled = contentActive, counts = statusCounts,
                        descriptions = listOf("全部追番状态") + followedLabels.drop(1))
                    else if (showingHistory) CollectionTabs(historyLabels, historyMode,
                        { index -> if (contentActive && viewState.filter == 2) viewState.historyMode = index },
                        Modifier.weight(1f), enabled = contentActive, descriptions = historyDescriptions)
                    if (filters.isNotEmpty()) {
                        val description = (if (showingHistory) "清除筛选，" else "重置文件夹与排序，") + filters.joinToString("，")
                        val width = if (hasStatus || showingHistory) (listWidth * .36f).coerceIn(52.dp, 200.dp) else rowWidth
                        MotionTextButton(onClick = {
                            if (showingHistory) viewState.resetHistoryFilters() else { viewState.folder = null; viewState.order = 0 }
                        }, enabled = contentActive, modifier = Modifier.widthIn(max = width).heightIn(min = 44.dp)
                            .semantics { contentDescription = description }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text(if (compactFilters && filters.size > 1) "筛选 ${filters.size}" else filters.joinToString(" · "),
                                modifier = Modifier.weight(1f, fill = false), maxLines = 1,
                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Outlined.Close, null, Modifier.size(15.dp))
                        }
                    } else if (showingHistory && !searching && !loadingLibrary && matches != null && listWidth >= 322.dp * scale)
                        AnimeQuietLabel(if (perEpisode) "${entries.size} 集" else "${entries.size} 部", Modifier.padding(end = 10.dp))
                }
            }
            AnimeFindResultsBox(finder, contentActive && searching,
                Modifier.weight(1f).fillMaxWidth().mangaHazeSource(backdrop).background(listBackground)) {
                positions.SaveableStateProvider(visitKey) {
                    val savedPosition = if (term.isEmpty() && filter != 1 && folder == null && order == 0 &&
                        !perEpisode && !historyFiltered) scroll
                        else rememberLazyGridState()
                    // A one-row loading state must not clamp the restored result position.
                    val ready = matches != null && !loadingLibrary && !state.libraryReadUnavailable
                    val position = if (ready) savedPosition else remember { LazyGridState() }
                    val artwork = rememberDiscoveryArtwork(active, position)
                    val showFootprint = showWatchTime && entries.isNotEmpty()
                    val showReview = !searching && !showingHistory && state.reviews.isNotEmpty() &&
                        !state.libraryReadUnavailable && !loadingLibrary
                    val showTitle = works.isNotEmpty() && continuation != null
                    fun locate(target: String): Int {
                        var index = if (showFootprint) 1 else 0
                        if (continuation != null) {
                            if (target == recordKey(continuation)) return index
                            index++
                        }
                        if (showReview) index++
                        if (showTitle) index++
                        for (records in days.values) {
                            if (showingHistory) index++
                            for (entry in records) {
                                if (target == recordKey(entry)) return index
                                index++
                            }
                        }
                        return -1
                    }
                    if (term.isNotEmpty()) {
                        var previousTerm by rememberSaveable { mutableStateOf(term) }
                        LaunchedEffect(term) {
                            if (previousTerm != term) {
                                viewState.returns.forget(visitKey)
                                savedPosition.requestScrollToItem(0)
                            }
                            previousTerm = term
                        }
                    }
                    viewState.returns.Bind(visitKey, position, ready, active, columns, maxAnchorOffset, ::locate)
                    LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize().motionInputGate(contentActive)
                        .dismissSearchKeyboardOnScroll(contentActive && searching),
                        state = position, userScrollEnabled = contentActive,
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = contentBottomPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(if (gallery) 14.dp else 4.dp)) {
                        if (state.libraryReadUnavailable) item(key = "library-unavailable", span = { GridItemSpan(maxLineSpan) }) {
                            AnimeMessage(if (showingHistory) "观看历史暂时无法读取" else "片单暂时无法读取",
                                "本地记录已保留。存储恢复前，新观看进度无法保存。",
                                action = "去发现", onAction = onDiscover)
                        }
                        if (showFootprint) item(key = "watch-footprints", span = { GridItemSpan(maxLineSpan) }) {
                            AnimeWatchFootprints(footprintVisit, entries, recordedWatchMillis, today,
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
                                        showEpisodes(shown)
                                    else dev.mangaflow.ui.platform.PlatformNotices.show("观看记录已变化，请重新选择。")
                                }
                            }
                        }
                        if (continuation != null) {
                            item(key = recordKey(continuation), contentType = "resume-feature", span = { GridItemSpan(maxLineSpan) }) {
                                val continueNow = { activateShelf(continuation) }
                                AnimeLibraryWorkRow(continuation, animeContinuationLabel(continuation, controller),
                                    onOpen = { if (split) viewState.previewId = continuation.subject.id else continueNow() },
                                    onActivate = continueNow.takeIf { split },
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null,
                                        placementSpec = if (motion && !gallery) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null),
                                    featured = true, active = contentActive, rowWidth = rowWidth,
                                    focusModifier = viewState.returns.focusModifier(recordKey(continuation)),
                                    loadArtwork = artwork.shows(recordKey(continuation)),
                                    previewSelected = if (split) preview?.subject?.id == continuation.subject.id else null,
                                    onManage = { selectedEpisode = null; entryPresent = true; selectedId = continuation.subject.id })
                            }
                        }
                        if (showReview) item(key = "reviews", span = { GridItemSpan(maxLineSpan) }) {
                            AnimeSelection("待核对的追番记录", "${state.reviews.size} 项待确认", false, onReview,
                                enabled = contentActive)
                        }
                        if ((matches == null || loadingLibrary) && !state.libraryReadUnavailable)
                            item(key = "finding", span = { GridItemSpan(maxLineSpan) }) {
                                QuietLoading(if (loadingLibrary) "正在读取本机记录" else if (showingHistory) "正在查找观看历史" else "正在查找片单")
                            }
                        else if (entries.isEmpty() && !state.libraryReadUnavailable)
                            item(key = "empty-library", span = { GridItemSpan(maxLineSpan) }) {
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
                        if (showTitle) item(key = "list-title", span = { GridItemSpan(maxLineSpan) }) {
                            AnimeLibrarySection("其他番剧", count = works.size)
                        }
                        days.forEach { (date, records) ->
                            if (showingHistory) item(key = "date:$date", contentType = "date", span = { GridItemSpan(maxLineSpan) }) {
                                PhoneHistoryDate(readingHistoryDay(date, today), records.size, if (perEpisode) "集" else "部")
                            }
                            items(records, key = ::recordKey, contentType = { if (gallery) "library-cover" else "library-work" }) { entry ->
                                val record = entry.resume
                                val historyRecord = record?.takeIf { showingHistory }
                                val historyPlayback = historyRecord?.let {
                                    animeHistoryPlayback(entry, it, state.episodeProgress, state.detail, queue)
                                }
                                val blocked = if (showingHistory) historyPlayback == AnimeHistoryPlayback.UNAVAILABLE
                                    else unavailable(entry)
                                val action = when {
                                    blocked -> "查看详情"
                                    historyPlayback == null -> remember(controller, entry, state.detail,
                                        state.dismissedResume[entry.subject.id], queue) {
                                        animeContinuationLabel(entry, controller)
                                    }
                                    else -> historyPlayback.label
                                }
                                val activate: () -> Unit = {
                                    if (!showingHistory) activateShelf(entry)
                                    else if (historyRecord != null && !blocked) playHistoryEpisode(entry, historyRecord)
                                    else { leaving(entry); onOpen(entry.subject) }
                                }
                                // Preserve the work anchor, but a pending swipe or keypress must
                                // never act on a different episode or rendition in the same slot.
                                key(record?.episodeId, record?.assetId, record?.sourceId, record?.localDownloadId) {
                                    SwipeToRemove(onRemove = {
                                        if (showingHistory) removeHistory(entry)
                                        else controller.editShownLibraryEntry(entry, state.libraryRestoreEpoch, followed = false)
                                    }, modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null,
                                        placementSpec = if (motion && !gallery) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null),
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
                                                { showEpisodes(entry) }
                                            } else null,
                                            onManage = {
                                                selectedEpisode = historyRecord
                                                entryPresent = true
                                                selectedId = entry.subject.id
                                            },
                                            showRatings = !showingHistory && !split, active = contentActive, historyPlayback = historyPlayback,
                                            loadArtwork = artwork.shows(recordKey(entry)),
                                            rowWidth = rowWidth, gallery = gallery,
                                            focusModifier = viewState.returns.focusModifier(recordKey(entry)),
                                            historySource = record?.takeIf { showingHistory || blocked && it.localDownloadId != null }
                                                ?.let { queue.source(entry.subject.id, it, state) },
                                            hiddenResume = historyRecord != null && history.owners[entry.subject.id]?.resume == historyRecord &&
                                                historyRecord.updatedAt <=
                                                (state.dismissedResume[entry.subject.id] ?: -1L),
                                            previewSelected = if (split) preview?.subject?.id == entry.subject.id &&
                                                (!perEpisode || preview?.resume?.episodeId == record?.episodeId) else null)
                                    }
                                }
                            }
                        }
                    }
                    if (platformKind == PlatformKind.DESKTOP) DesktopVerticalScrollbar(position,
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
                }
            }
        }
        if (preview != null) key(preview.subject.id, preview.resume?.episodeId.takeIf { perEpisode }) {
            val record = preview.resume
            val playback = record?.takeIf { showingHistory }?.let {
                animeHistoryPlayback(preview, it, state.episodeProgress, state.detail, queue)
            }
            val canResume = record != null && playback != AnimeHistoryPlayback.UNAVAILABLE && !unavailable(preview)
            val records = history.bySubject[preview.subject.id].orEmpty()
            AnimeDesktopLibraryPreview(preview, records, state, queue, contentActive,
                actionLabel = if (canResume) playback?.label ?: animeContinuationLabel(preview, controller) else null,
                onPlay = {
                    if (contentActive && record != null) {
                        if (showingHistory) playHistoryEpisode(preview, record)
                        else activateShelf(preview)
                    }
                }, onOpen = { leaving(preview); onOpen(preview.subject) },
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
                val origin = selectedEpisode?.let { entry.copy(resume = it) } ?: entry
                if (next.second) showEpisodes(origin) else {
                    leaving(origin)
                    onOpen(entry.subject)
                }
            }
        })
    historyEntry?.let { entry ->
        val origin = historyOrigin?.takeIf { it.subject.id == entry.subject.id } ?: entry
        AnimeEpisodeHistorySheet(entry, state, controller, backdrop,
            shownRecords = history.bySubject[entry.subject.id], shownQueue = queue, onDismiss = { historyId = null },
            onContinue = { progress -> playHistoryEpisode(origin, progress) })
    }
}

@Composable
private fun AnimeLibrarySection(title: String, count: Int? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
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
    gallery: Boolean = false,
    focusModifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val resume = entry.resume
    val interaction = remember(entry.subject.id) { MutableInteractionSource() }
    val shape = RoundedCornerShape(if (featured) 22.dp else 14.dp)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val stackActions = onManage != null && onHistory != null && rowWidth < 364.dp * scale
    val buttons = if (stackActions) 1 else (if (onManage != null) 1 else 0) + (if (onHistory != null) 1 else 0)
    val textRoom = rowWidth - 44.dp * buttons - 20.dp
    val includePoster = textRoom >= 66.dp + 100.dp * scale
    val prominent = featured && textRoom >= 94.dp + 124.dp * scale
    val location = remember(entry.subject.id, entry.catalogDetail, resume) {
        resume?.takeIf { it.belongsToWatchHistory(entry.subject.id) }?.let { animeWatchedEpisodeName(entry, it) }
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
        var pressed by remember(entry.subject.id, resume?.episodeId) { mutableStateOf<Key?>(null) }
        val keyboard = focusModifier.onFocusChanged {
            rowFocused = it.isFocused
            if (!it.isFocused) pressed = null
            if (it.isFocused && active && previewSelected == false) onOpen()
        }.onPreviewKeyEvent { event ->
            if (!active || !rowFocused || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) false
            else when {
                onManage != null && (event.key == Key.Menu || event.key == Key.F10 && event.isShiftPressed) -> {
                    if (event.type == KeyEventType.KeyDown) onManage()
                    true
                }
                event.key == Key.Enter || event.key == Key.NumPadEnter ||
                    event.key == Key.DirectionCenter || event.key == Key.ButtonA -> {
                    if (event.type == KeyEventType.KeyDown) pressed = event.key
                    if (event.type == KeyEventType.KeyUp && pressed == event.key) {
                        pressed = null
                        (onActivate ?: onOpen).invoke()
                    }
                    true
                }
                else -> false
            }
        }
        val openTarget = Modifier.weight(1f).clip(shape).then(keyboard).catalogueRowFeedback(interaction)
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
        if (gallery) {
            AnimeShelfCover(entry, location, historySource ?: extra, actionLabel, active, showRatings, loadArtwork,
                onManage, openTarget)
            return@Row
        }
        Row(openTarget.padding(start = if (featured) 8.dp else 4.dp, end = 4.dp,
                top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (prominent) {
                // Only the lead poster supplies pixels to its own play lens.
                val artwork = rememberHazeState()
                Box(Modifier.size(82.dp, 123.dp), contentAlignment = Alignment.BottomEnd) {
                    AnimePoster(entry, Modifier.fillMaxSize().mangaHazeSource(artwork), loadArtwork = loadArtwork)
                    LiquidGlassSurface(artwork, Modifier.padding(4.dp).size(28.dp),
                        cornerRadius = 14.dp, role = GlassSurfaceRole.ARTWORK,
                        trackPointer = true, elevation = 0.dp, preferSource = true,
                        surfaceColor = colors.surface, contentColor = colors.onSurface) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.align(Alignment.Center).size(19.dp))
                    }
                }
            } else if (includePoster) AnimePoster(entry, Modifier.size(60.dp, 90.dp), loadArtwork = loadArtwork)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (featured) Text(actionLabel, style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(entry.subject.title.ifBlank { entry.subject.originalTitle }, style = animeWorkTitleStyle(large = prominent),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (location != null && resume != null) {
                    AnimeShelfBookmark(location, resume)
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
    var editOwner by remember(shown?.subject?.id, epoch) { mutableStateOf<AnimeLibraryEntry?>(null) }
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
                            4 -> "追番状态"
                            else -> shown.subject.title.ifBlank { shown.subject.originalTitle }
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
                                if (shown.resume != null || selectedEpisode != null) CompactMenuAction(Icons.Outlined.History, "逐集观看记录",
                                    onClick = { onHistory(shown) })
                                if (shown.followed) CompactMenuAction(Icons.Outlined.BookmarkBorder,
                                    "追番状态 · ${animeStatusLabel(shown.status)}", onClick = {
                                        editOwner = shown
                                        section = 4
                                    })
                                CompactMenuAction(Icons.Outlined.PushPin, if (shown.pinned) "取消置顶" else "置顶", onClick = {
                                    controller.editShownLibraryEntry(shown, epoch, pinned = !shown.pinned); onDismiss()
                                })
                                CompactMenuAction(Icons.Outlined.Folder, shown.folder.ifBlank { "移动到文件夹" }, onClick = {
                                    editOwner = shown
                                    folderDraft = shown.folder
                                    section = 1
                                })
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
                                MotionButton(onClick = {
                                    editOwner?.let { controller.editShownLibraryEntry(it, epoch, folder = folderDraft) }
                                    onDismiss()
                                }, enabled = section == 1 && editOwner != null && entry != null,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).heightIn(min = 48.dp)) { Text("保存文件夹") }
                                AnimeSelection("未分组", selected = folderDraft.isBlank(), onClick = { folderDraft = "" })
                                folders.forEach { name -> AnimeSelection(name, selected = folderDraft == name,
                                    onClick = { folderDraft = name }) }
                            }
                            4 -> {
                                val edited = editOwner
                                AnimeQuietLabel("只调整本机片单，保留逐集进度。", Modifier.padding(vertical = 8.dp))
                                for (status in AnimeWatchStatus.entries) {
                                    val selected = status == edited?.status
                                    AnimeSelection(animeStatusLabel(status), selected = selected,
                                        enabled = section == 4 && entry != null && edited != null,
                                        onClick = {
                                            if (!selected && edited != null) controller.editShownLibraryEntry(edited, epoch, status = status)
                                            onDismiss()
                                        })
                                }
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
