package dev.mangaflow.novel

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.BrowseTabs
import dev.mangaflow.ui.CompactSearchResumeButton
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DiscoveryCoverPlaceholder
import dev.mangaflow.ui.DiscoveryLayoutControl
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.ExpandingSearchBar
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.LocalDesktopSearchFocus
import dev.mangaflow.ui.desktopSearchResultsGroup
import dev.mangaflow.ui.desktopSearchPaneKey
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.MediaSearchDraft
import dev.mangaflow.ui.searchMatchText
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.flow.collect

/** An edition owns its own cursor, even when its neighbours share a title and author. */
internal class NovelBrowseReading(
    val positions: Map<NovelBookKey, NovelCheckpoint>,
    val resume: (NovelBookKey) -> Unit,
)

internal val LocalNovelBrowseReading = compositionLocalOf<NovelBrowseReading?> { null }

@Composable
internal fun NovelWorkspaceHeader(
    tab: NovelTab,
    onTab: (NovelTab) -> Unit,
    onNavigation: @Composable () -> Unit,
    navigationVisible: Boolean,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
    backdrop: HazeState = rememberHazeState(),
    arrival: State<Float>? = null,
) {
    Column(modifier.fillMaxWidth()) {
        val title = if (navigationVisible) "轻小说" else when (tab) {
            NovelTab.DISCOVER -> "发现轻小说"
            NovelTab.LATEST -> "最近更新"
            NovelTab.POPULAR -> "人气榜单"
            NovelTab.SHELF -> "我的书架"
            NovelTab.HISTORY -> "阅读历史"
            NovelTab.DOWNLOADS -> "离线下载"
        }
        val showTitle = LocalMangaWindow.current.width >= 280.dp + 68.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        PageTitleHeader(title, backdrop, onNavigation, actions = actions, modifier = Modifier.sceneArrival(arrival),
            summary = if (showTitle) ({
                Text(title, Modifier.semantics { heading() }, style = browseTitleStyle(18.sp, 24.sp),
                    color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }) else null)
        // Weighted tab cells need a finite rail, even when larger text requires horizontal scrolling.
        if (navigationVisible) BoxWithConstraints(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 552.dp).fillMaxWidth().sceneArrival(arrival, 1)
        ) {
            val labels = remember { NovelTab.entries.map { it.label } }
            val density = LocalDensity.current
            val width = maxOf(maxWidth, maxOf(48.dp, 36.dp * density.fontScale) * labels.size)
            val scroll = rememberScrollState()
            val motion = LocalMotionEnabled.current
            val viewport = maxWidth
            LaunchedEffect(width, viewport, density, tab) {
                val offset = with(density) {
                    ((width / labels.size * (tab.ordinal + .5f) - viewport / 2).coerceIn(0.dp, width - viewport)).roundToPx()
                }
                if (motion && scroll.value != offset) scroll.animateScrollTo(offset) else scroll.scrollTo(offset)
            }
            Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                BrowseTabs(tab.ordinal, labels, backdrop, modifier = Modifier.width(width)) { onTab(NovelTab.entries[it]) }
            }
        }
    }
}

/** Saved with this novel workspace only. Suggestions come from loaded discovery groups. */
internal class NovelSearchHistory(initial: List<String> = emptyList()) {
    var recents by mutableStateOf(initial)
        private set
    var discovery by mutableStateOf(emptyList<Pair<String, String>>())
        private set

    fun record(value: String) {
        val term = value.trim()
        if (term.isEmpty() || term.length > 200) return
        recents = (listOf(term) + recents.filterNot { it.equals(term, ignoreCase = true) }).take(10)
    }

    fun clear() { recents = emptyList() }
    fun remove(term: String) { recents = recents.filterNot { it.equals(term.trim(), ignoreCase = true) } }

    fun capture(groups: List<List<NovelBook>>) {
        discovery = groups.asSequence().take(40).flatten().take(80)
            .map { it.sourceId to it.title.trim() }.toList()
    }

    fun suggest(term: String, selected: Set<String>): List<String> {
        val recent = if (term.isBlank()) emptySequence() else recents.asSequence().filter { it.contains(term, true) }
        val local = discovery.asSequence().filter { selected.isEmpty() || it.first in selected }
            .map { it.second }.filter { it.contains(term, true) }
        return (recent + local).filter { title ->
            title.isNotEmpty() && title.length <= 200 && !title.equals(term, true) &&
                (term.isNotBlank() || recents.none { it.equals(title, true) })
        }.distinctBy { it.lowercase() }.take(5).toList()
    }
}

private val NovelSearchSaver = Saver<NovelSearchHistory, ArrayList<String>>(
    save = { ArrayList(it.recents) }, restore = { NovelSearchHistory(it) },
)

@Composable
internal fun rememberNovelSearchHistory(): NovelSearchHistory =
    rememberSaveable(saver = NovelSearchSaver) { NovelSearchHistory() }

@Composable
internal fun NovelBrowsePane(
    navigationVisible: Boolean,
    navigationRequest: Int,
    tab: NovelTab,
    onTab: (NovelTab) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    sourceOptions: List<NovelSourceOption>,
    selectedSources: Set<String>,
    onSelectSource: (String) -> Unit,
    onResetSources: () -> Unit,
    state: NovelBrowseState,
    onOpen: (NovelBook, List<NovelBook>) -> Unit,
    onRetry: (String) -> Unit,
    onLoadMore: (manual: Boolean) -> Unit,
    onRefresh: () -> Unit,
    onNavigation: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    searchRequest: Int = 0,
    searchHistory: NovelSearchHistory = rememberNovelSearchHistory(),
    resultQuery: String = query,
    onSubmitQuery: (String) -> Unit = onQuery,
    onSearchRequestHandled: (Int) -> Unit = {},
    onBrowseBackChange: ((() -> Unit)?) -> Unit = {},
    active: Boolean = true,
) {
    val backdrop = rememberHazeState()
    var editorOwner by rememberSaveable { mutableIntStateOf(navigationRequest) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var focusInput by remember { mutableStateOf(!editing) }
    var sourcesOpen by remember(navigationRequest) { mutableStateOf(false) }
    var searchPresent by remember { mutableStateOf(false) }
    val showSearchSlot = navigationVisible || editing || searchPresent
    var editorFocus by remember { mutableIntStateOf(0) }
    var searchForeground by remember { mutableStateOf<State<Float>?>(null) }
    val chromeReady by remember { derivedStateOf { !editing && (searchForeground?.value ?: 0f) < .02f } }
    val editorReady by remember { derivedStateOf { editing && (searchForeground?.value ?: 0f) > .98f } }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val keyboardInput = rememberKeyboardNavigation()
    var chosenSearchBook by rememberSaveable(query.trim(), selectedSources) { mutableStateOf<String?>(null) }
    var savedResultFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var returnFocus by remember { mutableStateOf(savedResultFocus) }
    LaunchedEffect(Unit) { savedResultFocus = null }
    val positions = rememberSaveableStateHolder()
    var resultFocusRequest by remember { mutableIntStateOf(0) }
    var handledResultFocus by remember { mutableIntStateOf(0) }
    val term = query.trim()
    val searchActive = term.isNotEmpty()
    LaunchedEffect(tab, active, searchActive, resultQuery, state.groups) {
        if (active && tab == NovelTab.DISCOVER && !searchActive && resultQuery.isBlank() &&
            (state.groups.isNotEmpty() || state.pending.isEmpty())) searchHistory.capture(state.groups)
    }
    val selectedUnavailable = selectedSources.isNotEmpty() &&
        sourceOptions.none { it.available && it.id in selectedSources }
    val desktop = platformKind == PlatformKind.DESKTOP
    val window = LocalMangaWindow.current
    var discoveryLayout by rememberSaveable { mutableStateOf(if (desktop) 0 else 3) }
    var updatesLayout by rememberSaveable { mutableStateOf(if (desktop) 0 else 3) }
    val layout = if (tab == NovelTab.LATEST) updatesLayout else discoveryLayout
    val horizontalPadding = novelGridPadding(window.width)
    val gridGap = novelGridGap(window.width)
    val listLayout = tab == NovelTab.POPULAR || layout == 1
    val headerPadding = when {
        navigationVisible -> 8.dp
        listLayout -> maxOf(MangaLayout.sidePadding(window.width), (window.width - MangaLayout.DetailWidth) / 2)
        else -> horizontalPadding
    }
    val actualColumns = if (layout > 0) {
        layout.coerceAtMost(MangaLayout.columns(window.width, layout, 72.dp * window.fontScale.coerceAtLeast(1f), gridGap, horizontalPadding))
    } else MangaLayout.automaticDesktopColumns(window.width, window.fontScale, gridGap, horizontalPadding)
    LaunchedEffect(searchRequest, active, navigationRequest) {
        if (editorOwner != navigationRequest) {
            editorOwner = navigationRequest
            editing = false
        }
        if (active && searchRequest > 0) {
            focusInput = true
            editing = true
            editorFocus = searchRequest
            onSearchRequestHandled(searchRequest)
        }
    }
    val names = remember(sourceOptions) { sourceOptions.associate { it.id to it.label } }
    val activeSources = remember(sourceOptions, selectedSources) {
        sourceOptions.filter { it.available && (selectedSources.isEmpty() || it.id in selectedSources) }
    }
    val arrival = rememberSceneArrival(tab, active)
    val finishEditing: () -> Unit = {
        if (editing) {
            keyboard?.hide()
            focus.clearFocus(force = true)
            editing = false
        }
    }
    fun releaseInput() {
        focusInput = false
        keyboard?.hide()
        focus.clearFocus(force = true)
    }
    fun submit(value: String) {
        val submitted = value.trim()
        if (!active || !editing || sourcesOpen || submitted.isEmpty()) return
        searchHistory.record(submitted)
        onSubmitQuery(submitted)
        if (!desktop) releaseInput()
    }
    fun rememberResult(book: NovelBook) {
        if (searchActive && term == resultQuery.trim()) {
            searchHistory.record(term)
            chosenSearchBook = novelResultKey(book)
        }
        // Keep the result viewport. Only keyboard users need focus moved back to the opened row.
        savedResultFocus = novelResultKey(book).takeIf { keyboardInput() }
        if (editing && searchActive) releaseInput() else finishEditing()
    }
    val acceptsResult = active && !sourcesOpen && term == resultQuery.trim()
    val openGroup: (List<NovelBook>) -> Unit = { group ->
        if (acceptsResult) group.firstOrNull()?.let { book -> rememberResult(book); onOpen(book, group) }
    }
    val resumeFrom = LocalNovelBrowseReading.current
    val resumeResult: (NovelBook) -> Unit = { book ->
        if (acceptsResult && resumeFrom != null && book.key in resumeFrom.positions) {
            rememberResult(book)
            resumeFrom.resume(book.key)
        }
    }
    val canGoBack = active && (sourcesOpen || editing || searchActive)
    val latestBack by rememberUpdatedState<() -> Unit> {
        when {
            sourcesOpen -> sourcesOpen = false
            editing -> finishEditing()
            searchActive -> onQuery("")
            else -> Unit
        }
    }
    val reportBack by rememberUpdatedState(onBrowseBackChange)
    DisposableEffect(canGoBack) {
        if (canGoBack) reportBack { latestBack() }
        onDispose { if (canGoBack) reportBack(null) }
    }
    BackHandler(active && !sourcesOpen && chromeReady && searchActive) { latestBack() }

    Box(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .onPreviewKeyEvent { event ->
            if (!active || !desktop || editing || searchPresent || event.key != Key.F6 || !searchActive || state.groups.isEmpty() ||
                sourcesOpen) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) {
                resultFocusRequest++
            }
            true
        }) {
        Column(Modifier.fillMaxSize().mangaHazeSource(backdrop)) {
            NovelWorkspaceHeader(
                navigationVisible = navigationVisible,
                tab = tab, onTab = {
                    finishEditing()
                    onTab(it)
                }, onNavigation = onNavigation, backdrop = backdrop, arrival = arrival,
                modifier = Modifier.padding(horizontal = headerPadding, vertical = 2.dp)
                    .graphicsLayer { alpha = 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f) }
                    .motionInputGate(active && chromeReady && !sourcesOpen),
                actions = {
                    NovelSourceControl(activeSources, state, window.width >= 600.dp, selectedSources.isNotEmpty()) {
                        sourcesOpen = true
                    }
                    if ((desktop || !searchActive || editing || searchPresent) && tab != NovelTab.POPULAR) DiscoveryLayoutControl(
                        columns = layout, actualColumns = actualColumns, backdrop = backdrop,
                        enabled = chromeReady && !sourcesOpen && !searchActive,
                        onChange = { if (tab == NovelTab.LATEST) updatesLayout = it else discoveryLayout = it },
                        onPresenceChange = {},
                    )
                    MotionIconButton(onRefresh, Modifier.size(44.dp), tooltip = "刷新") {
                        Icon(Icons.Outlined.Refresh, "刷新轻小说", Modifier.size(20.dp))
                    }
                    if (navigationVisible) Box(Modifier.size(44.dp))
                },
            )
            if (chromeReady && searchActive) Row(
                Modifier.fillMaxWidth().padding(horizontal = maxOf(20.dp, headerPadding)).motionInputGate(active && !sourcesOpen),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(query, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                MotionIconButton({ onQuery("") }, Modifier.size(36.dp), tooltip = "清空搜索") {
                    Icon(Icons.Outlined.Close, "清空搜索", Modifier.size(17.dp))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().motionInputGate(active && chromeReady && !sourcesOpen)) {
                if (!editing || !searchActive) positions.SaveableStateProvider("main") {
                    key(tab, resultQuery.trim(), selectedSources) {
                        NovelBrowseResults(state, names, searchActive, !searchActive && tab == NovelTab.POPULAR, layout,
                            onOpen = openGroup, onResume = resumeResult, onLoadMore = onLoadMore, onSources = { sourcesOpen = true },
                            onRefresh = onRefresh, selectedUnavailable = selectedUnavailable,
                            searchTerm = term, latest = !searchActive && tab == NovelTab.LATEST,
                            selectedResult = chosenSearchBook.takeIf { searchActive },
                            onResetSources = onResetSources, arrival = arrival,
                            discoveryStage = tab == NovelTab.DISCOVER && !searchActive &&
                                resultQuery.isBlank() && (desktop || platformKind == PlatformKind.ANDROID),
                            focusRequest = resultFocusRequest.takeIf { chromeReady && it != handledResultFocus } ?: 0,
                            onFocusHandled = { handledResultFocus = it },
                            returnFocus = returnFocus.takeIf { active && chromeReady && !sourcesOpen },
                            onReturnFocusHandled = { returnFocus = null })
                    }
                }
            }
        }
        if (showSearchSlot) ExpandingSearchBar(
            expanded = editing, query = query, active = active && !sourcesOpen,
            backdrop = backdrop, onExpandedChange = {
                if (it) {
                    focusInput = true
                    editing = true
                } else finishEditing()
            },
            onPresenceChange = { searchPresent = it }, onForegroundState = { searchForeground = it }, onQuery = onQuery,
            onSearch = { submit(term) }, showEmptyResults = true, focusInputOnExpand = focusInput,
            modifier = Modifier.fillMaxSize().padding(top = 2.dp)
                .padding(horizontal = if (desktop) 0.dp else (headerPadding - 8.dp).coerceAtLeast(0.dp)),
            focusRequest = editorFocus, placeholder = "搜索轻小说", collapsedLabel = "搜索轻小说",
        ) { maxHeight, active ->
            if (maxHeight <= 0.dp) return@ExpandingSearchBar
            if (!searchActive || term != resultQuery.trim()) {
                val suggestions = remember(searchHistory.discovery, searchHistory.recents, selectedSources, term) {
                    searchHistory.suggest(term, selectedSources)
                }
                val draftFocus = LocalDesktopSearchFocus.current
                key(term) {
                    Column(Modifier.fillMaxWidth()
                        .desktopSearchResultsGroup(active && editorReady &&
                            (term.isNotEmpty() || searchHistory.recents.isNotEmpty() || suggestions.isNotEmpty()))
                        .heightIn(max = maxHeight).verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp).motionInputGate(active && editorReady)) {
                        MediaSearchDraft(
                            term = term, recents = searchHistory.recents, suggestions = suggestions,
                            hint = "输入轻小说书名", discoverLabel = "从发现页找书", clearLabel = "清除轻小说搜索记录",
                            active = active && editorReady,
                            onSubmit = { value ->
                                if (desktop) draftFocus?.field?.requestFocus()
                                submit(value)
                            }, onClear = searchHistory::clear, onRemove = searchHistory::remove,
                        )
                    }
                }
                return@ExpandingSearchBar
            }
            Column(
                Modifier.fillMaxWidth().heightIn(max = maxHeight).motionInputGate(active && editorReady),
            ) {
                // A short landscape viewport needs room for a full result before adding source chrome.
                val minimum = if (desktop) 110.dp else 48.dp + 86.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                val sourceHeight = if (maxHeight >= minimum) 48.dp else 0.dp
                if (sourceHeight > 0.dp) NovelSourceStatus(activeSources, state,
                    onOpen = { sourcesOpen = true }, onRetry = onRetry,
                    modifier = Modifier.fillMaxWidth().height(sourceHeight).padding(horizontal = 12.dp)
                        .motionInputGate(active && editorReady))
                positions.SaveableStateProvider("search-editor") {
                    key(resultQuery.trim(), selectedSources) {
                        Box(Modifier.heightIn(max = (maxHeight - sourceHeight).coerceAtLeast(0.dp))) {
                            NovelBrowseResults(state, names, searching = true, ranked = false, layout = 1,
                                onOpen = openGroup, onResume = resumeResult, onLoadMore = onLoadMore, onSources = { sourcesOpen = true },
                                onRefresh = onRefresh, compact = true, selectedUnavailable = selectedUnavailable,
                                searchTerm = term, selectedResult = chosenSearchBook, panelActive = active && editorReady,
                                returnFocus = returnFocus.takeIf { active && editorReady && it == chosenSearchBook },
                                onReturnFocusHandled = { returnFocus = null },
                                onResetSources = onResetSources)
                        }
                    }
                }
            }
        }
    }

    if (sourcesOpen) NovelSourceSheet(
        sourceOptions, selectedSources, state, backdrop, onSelectSource, onResetSources, onRetry,
    ) { sourcesOpen = false }
}

/** Keep failures discoverable without placing source diagnostics above every book. */
@Composable
private fun NovelSourceControl(
    sources: List<NovelSourceOption>, state: NovelBrowseState, roomy: Boolean, filtered: Boolean, onOpen: () -> Unit,
) {
    val waiting = sources.count { it.id in state.pending }
    val failures = sources.count { it.id !in state.pending && it.id in state.errors }
    val done = sources.size - waiting
    val status = when {
        sources.isEmpty() -> "选择来源"
        waiting > 0 -> "来源 $done/${sources.size}"
        failures > 0 -> "$failures 个来源失败"
        sources.size == 1 -> sources.first().label
        else -> "${sources.size} 个来源"
    }
    val description = "选择轻小说来源，$status" + if (failures > 0) "，查看失败来源并重试" else ""
    val colors = MaterialTheme.colorScheme
    val tint = if (filtered) colors.primary else colors.onSurface
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.heightIn(min = 44.dp).width(if (roomy) 134.dp else 44.dp)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onOpen)
        .motionPress(interaction).semantics { contentDescription = description }
        .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (waiting > 0) MotionBusyIndicator(progress = { done.toFloat() / sources.size }, modifier = Modifier.size(17.dp),
                color = colors.primary, trackColor = colors.onSurface.copy(alpha = .14f), strokeWidth = 1.6.dp)
            else Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp), tint = tint)
            if (failures > 0) Spacer(Modifier.align(Alignment.TopEnd).size(6.dp).background(colors.error, RoundedCornerShape(50)))
        }
        if (roomy) Text(status, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.labelMedium,
            color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One control discloses the real source names. A failed site can retry while the others finish. */
@Composable
private fun NovelSourceStatus(
    sources: List<NovelSourceOption>,
    state: NovelBrowseState,
    onOpen: () -> Unit,
    onRetry: (String) -> Unit,
    modifier: Modifier,
) {
    val waiting = sources.count { it.id in state.pending }
    val failed = sources.filter { it.id !in state.pending && it.id in state.errors }
    val completed = sources.size - waiting
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val progress = animateFloatAsState(completed.toFloat() / sources.size.coerceAtLeast(1),
        if (LocalMotionEnabled.current) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
        label = "novel-source-progress")
    val status = when {
        sources.isEmpty() -> "选择可用来源"
        waiting > 0 -> "来源 $completed/${sources.size}"
        sources.size == 1 -> sources.first().label
        else -> "${sources.size} 个来源"
    }
    val matches = if (state.groups.isEmpty()) status else "${state.groups.size} 本 · $status"
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 44.dp).clickable(
            interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "查看和选择小说来源", onClick = onOpen).motionPress(interaction, pressedScale = .985f),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MotionSwap(waiting > 0) { busy ->
                if (busy) MotionBusyIndicator(progress = { progress.value }, modifier = Modifier.size(16.dp),
                    color = colors.primary, trackColor = colors.onSurface.copy(alpha = .14f), strokeWidth = 1.6.dp)
                else Icon(Icons.Outlined.Tune, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
            Text(matches, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
        }
        if (failed.isNotEmpty()) {
            val label = failed.singleOrNull()?.let { "${it.label} · 重试" } ?: "${failed.size} 个失败 · 重试"
            MotionTextButton({ failed.forEach { onRetry(it.id) } }, modifier = Modifier.widthIn(max = 126.dp),
                contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = colors.error,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun novelGridPadding(width: Dp): Dp =
    maxOf(MangaLayout.sidePadding(width), (width - MangaLayout.DesktopWorkspaceWidth) / 2)

private fun novelGridGap(width: Dp): Dp = if (width >= 840.dp) 18.dp else 10.dp

@Composable
private fun NovelBrowseResults(
    state: NovelBrowseState,
    names: Map<String, String>,
    searching: Boolean,
    ranked: Boolean,
    layout: Int,
    onOpen: (List<NovelBook>) -> Unit,
    onResume: (NovelBook) -> Unit,
    onLoadMore: (manual: Boolean) -> Unit,
    onSources: () -> Unit,
    onRefresh: () -> Unit,
    compact: Boolean = false,
    panelActive: Boolean = false,
    searchTerm: String = "",
    latest: Boolean = false,
    selectedResult: String? = null,
    focusRequest: Int = 0,
    onFocusHandled: (Int) -> Unit = {},
    selectedUnavailable: Boolean = false,
    onResetSources: () -> Unit = onSources,
    discoveryStage: Boolean = false,
    arrival: State<Float>? = null,
    returnFocus: String? = null,
    onReturnFocusHandled: () -> Unit = {},
) {
    val groups = state.groups
    val positions = LocalNovelBrowseReading.current?.positions.orEmpty()
    val initialLoad = groups.isEmpty() && state.pending.isNotEmpty()
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val keyboardInput = rememberKeyboardNavigation()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    if (groups.isEmpty() && !initialLoad) {
        val failed = state.errors.isNotEmpty()
        EmptyMessage(
            title = when {
                selectedUnavailable -> if (searching) "所选来源不支持搜索" else "所选来源没有这个栏目"
                failed -> "小说来源未返回内容"
                searching -> "没有找到轻小说"
                else -> "暂没有可显示的轻小说"
            },
            description = when {
                selectedUnavailable -> "重置后会查询支持当前操作的所有来源。"
                failed -> "可重试失败的来源，或调整参与聚合的来源。"
                searching -> "试试其他书名或换一个来源。"
                else -> "可刷新，或选择支持此栏目的来源。"
            },
            action = when {
                selectedUnavailable -> "重置来源"
                failed -> "查看来源"
                searching -> null
                else -> "刷新"
            },
            onAction = when {
                selectedUnavailable -> onResetSources
                failed -> onSources
                else -> onRefresh
            },
        )
        return
    }
    if (searching || ranked || layout == 1) {
        val list = rememberLazyListState()
        val phoneSearch = searching && platformKind == PlatformKind.ANDROID
        if (searching) {
            // Follow newly inserted exact hits until a user scroll or a return target owns the list.
            var followStart by rememberSaveable {
                mutableStateOf(returnFocus == null && list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0)
            }
            LaunchedEffect(list) {
                snapshotFlow { list.isScrollInProgress }.collect { if (it) followStart = false }
            }
            LaunchedEffect(groups, followStart, returnFocus) {
                if (followStart && returnFocus == null && !list.isScrollInProgress && groups.isNotEmpty())
                    list.requestScrollToItem(0)
            }
        }
        NovelLoadNearEnd(groups.size, state.canLoadOnScroll && (!compact || panelActive), { onLoadMore(false) }, { list.isScrollInProgress }) {
            list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }
        val rowTargets = remember(list) { mutableMapOf<String, FocusRequester>() }
        val searchFocus = if (compact && (desktop || phoneSearch) && panelActive) LocalDesktopSearchFocus.current else null
        LaunchedEffect(returnFocus, groups, state.pending.isEmpty(), windowFocused, searchFocus) {
            if (returnFocus == null || !windowFocused) return@LaunchedEffect
            val index = groups.indexOfFirst { novelResultKey(it.first()) == returnFocus }
            if (index < 0 && state.pending.isNotEmpty()) return@LaunchedEffect
            if (index >= 0 && list.layoutInfo.visibleItemsInfo.none { it.key == returnFocus }) list.scrollToItem(index)
            withFrameNanos {}
            if (keyboardInput() && rowTargets[returnFocus]?.requestFocus() != true && desktop)
                searchFocus?.field?.requestFocus()
            onReturnFocusHandled()
        }
        val chosen by rememberUpdatedState(selectedResult)
        fun focusVisible(): Boolean {
            val layout = list.layoutInfo
            val visible = layout.visibleItemsInfo
            val target = chosen?.takeIf { id -> visible.any { it.key == id } }?.let(rowTargets::get)
                ?: visible.firstNotNullOfOrNull { item ->
                    if (item.offset >= layout.viewportStartOffset && item.offset + item.size <= layout.viewportEndOffset)
                        (item.key as? String)?.let(rowTargets::get) else null
                } ?: visible.firstNotNullOfOrNull { (it.key as? String)?.let(rowTargets::get) }
            return target?.requestFocus() == true
        }
        if (searchFocus != null && groups.isNotEmpty()) DisposableEffect(searchFocus, list) {
            val enter: () -> Boolean = ::focusVisible
            searchFocus.results = enter
            onDispose { if (searchFocus.results === enter) searchFocus.results = null }
        }
        LaunchedEffect(focusRequest) {
            if (focusRequest > 0 && desktop && !compact) {
                withFrameNanos {}
                focusVisible()
                onFocusHandled(focusRequest)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val roomy = !compact && maxWidth >= 660.dp * scale
            val gutter = if (compact) 12.dp else maxOf(MangaLayout.sidePadding(maxWidth), (maxWidth - MangaLayout.DetailWidth) / 2)
            val contentWidth = (maxWidth - gutter * 2).coerceAtLeast(0.dp)
            // The popular feed is aggregated in catalogue order, not a shared
            // numeric ranking. This only selects the manga-style desktop columns.
            val indexed = desktop && !compact && contentWidth >= 704.dp * scale
            val coverWidth = when {
                roomy -> 84.dp
                (phoneSearch || ranked || latest) && contentWidth >= 88.dp + 152.dp * scale -> 72.dp
                compact || maxWidth < 310.dp -> 52.dp
                else -> 64.dp
            }
            // As the available text space shrinks, move source/continuation actions
            // below the cover instead of letting them compete with the book identity.
            val fullWidthActions = contentWidth - coverWidth - 12.dp < 232.dp * scale
            val stackActions = contentWidth < 180.dp * scale
            LazyColumn(
                state = list, userScrollEnabled = !compact || panelActive,
                modifier = if (desktop || searchFocus != null) Modifier.desktopSearchPaneKey(searchFocus?.field?.let { field ->
                    { field.requestFocus() }
                }).focusGroup() else Modifier,
                contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(if (roomy) 14.dp else 8.dp),
            ) {
                if (initialLoad) item { QuietLoading("正在查询小说来源") }
                itemsIndexed(groups, key = { _, group -> novelResultKey(group.first()) }) { index, group ->
                    val book = group.first()
                    val rowKey = novelResultKey(book)
                    val resume = positions[book.key]
                    val actionsBelow = (fullWidthActions && (resume != null || group.size > 1)) ||
                        (phoneSearch && (resume != null || group.size > 2))
                    val interaction = remember { MutableInteractionSource() }
                    val focused = if (desktop || phoneSearch) interaction.collectIsFocusedAsState().value else false
                    val targetModifier = if (desktop || searchFocus != null || (!compact && returnFocus == rowKey)) {
                        val target = remember(rowKey) { FocusRequester() }
                        DisposableEffect(rowKey, target) {
                            rowTargets[rowKey] = target
                            onDispose { if (rowTargets[rowKey] === target) rowTargets.remove(rowKey) }
                        }
                        Modifier.focusRequester(target)
                    } else Modifier
                    val hovered = if (desktop) interaction.collectIsHoveredAsState().value else false
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 72.dp).then(targetModifier)
                            .then(if (selectedResult == rowKey) Modifier.semantics { stateDescription = "上次选择" } else Modifier)
                            .sceneArrival(if (index < 7) arrival else null, 3 + index / 2)
                            .background(when {
                                focused -> colors.primary.copy(alpha = .10f)
                                selectedResult == rowKey -> colors.primary.copy(alpha = .07f)
                                hovered -> colors.onSurface.copy(alpha = .05f)
                                else -> Color.Transparent
                            }, RoundedCornerShape(8.dp))
                            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                                onClickLabel = "查看${book.title}", onClick = { onOpen(group) })
                            .motionPress(interaction).padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            NovelCover(book, Modifier.size(coverWidth, coverWidth * 1.45f).mangaCoverCard(8.dp, 4.dp),
                                contentScale = ContentScale.Fit, miniature = !roomy)
                            if (indexed) {
                                Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    NovelRowIdentity(book, roomy, resume, searchTerm, ranked)
                                }
                                NovelChapterDetails(book, resume, Modifier.weight(1f), latest = latest)
                                Column(Modifier.width(148.dp * scale), verticalArrangement = Arrangement.spacedBy(4.dp),
                                    horizontalAlignment = Alignment.Start) {
                                    NovelSourceMarks(group, names, ranked)
                                    if (resume != null) NovelResumeButton(resume) { onResume(book) }
                                }
                            } else {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    NovelRowIdentity(book, roomy, resume, searchTerm, ranked)
                                    if (book.latest.isNotBlank() || resume != null || latest && book.updated.isNotBlank())
                                        NovelChapterDetails(book, resume, latest = latest)
                                    if (!actionsBelow) NovelBrowseActions(group, names, resume, ranked = ranked,
                                        onResume = { onResume(book) })
                                }
                            }
                        }
                        if (!indexed && actionsBelow) NovelBrowseActions(group, names, resume,
                            stack = stackActions, ranked = ranked, onResume = { onResume(book) })
                    }
                }
                if (!initialLoad && (state.hasMore || state.pending.isNotEmpty())) item {
                    NovelPageAction(state.hasMore, state.pending.isNotEmpty()) { onLoadMore(true) }
                }
            }
            if (desktop && (!compact || panelActive)) Box(Modifier.matchParentSize()) {
                DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
            }
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val padding = novelGridPadding(maxWidth)
        val gap = novelGridGap(maxWidth)
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val contentWidth = maxWidth - padding * 2
        val compactStage = contentWidth < 640.dp * scale
        val withIndex = contentWidth >= 944.dp * scale
        val showStage = discoveryStage && groups.size >= 6 && contentWidth >= 266.dp * scale && maxHeight >= 396.dp * scale
        // A single ordered partition keeps every group reachable, including works without artwork.
        val stageCount = if (showStage) 4 else 0
        val stageGroups = remember(groups, stageCount) { groups.take(stageCount) }
        val wall = remember(groups, stageCount) { groups.subList(stageCount, groups.size) }
        val stageArtHeight = when {
            compactStage -> minOf(contentWidth * .49f, (maxHeight * .31f).coerceIn(132.dp, 194.dp))
            withIndex -> (maxHeight * .32f).coerceIn(216.dp, 262.dp)
            else -> (maxHeight * .30f).coerceIn(176.dp, 224.dp)
        }
        var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
        val stageFocus = remember { FocusRequester() }
        val liveGroups by rememberUpdatedState(groups)
        val columns = if (layout == 0) MangaLayout.automaticDesktopColumns(
            maxWidth, LocalMangaWindow.current.fontScale, gap, padding,
        ) else layout.coerceAtMost(MangaLayout.columns(maxWidth, layout, 72.dp * scale, gap, padding))
        val grid = rememberLazyGridState()
        val gridTargets = remember(grid) { mutableMapOf<String, FocusRequester>() }
        LaunchedEffect(returnFocus, groups, stageCount, windowFocused) {
            if (returnFocus == null || !windowFocused) return@LaunchedEffect
            val index = groups.indexOfFirst { novelResultKey(it.first()) == returnFocus }
            if (index < 0) return@LaunchedEffect
            val featured = index < stageCount
            if (featured) {
                selectedKey = returnFocus
                grid.scrollToItem(0)
            } else if (grid.layoutInfo.visibleItemsInfo.none { it.key == returnFocus }) {
                grid.scrollToItem(index - stageCount + (if (showStage) 1 else 0))
            }
            withFrameNanos {}
            if (keyboardInput()) {
                if (featured && grid.layoutInfo.visibleItemsInfo.any { it.key == "novel-discover-artwork" }) {
                    stageFocus.requestFocus()
                } else gridTargets[returnFocus]?.requestFocus()
            }
            onReturnFocusHandled()
        }
        NovelLoadNearEnd(wall.size, state.canLoadOnScroll, { onLoadMore(false) }, { grid.isScrollInProgress }) {
            val index = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            (index - (if (showStage) 1 else 0)).coerceAtLeast(-1)
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), state = grid,
            contentPadding = PaddingValues(horizontal = padding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(if (desktop) 24.dp else 16.dp),
        ) {
            if (showStage) item(key = "novel-discover-artwork", span = { GridItemSpan(maxLineSpan) }) {
                NovelDiscoverArtwork(stageGroups, stageArtHeight, names, compactStage, withIndex, positions, arrival,
                    stageFocus, selectedKey, onSelect = { selectedKey = it }, onResume = onResume, onOpen = { selected ->
                    liveGroups.firstOrNull { novelResultKey(it.first()) == selected }?.let(onOpen)
                })
            }
            if (initialLoad) items(columns * 3) { index ->
                Box(Modifier.sceneArrival(arrival, 3 + index / columns, 8.dp)) {
                    DiscoveryCoverPlaceholder(columns > 3, showMetrics = false, showSource = true, showChapter = true,
                        desktopCatalogue = desktop)
                }
            }
            gridItemsIndexed(wall, key = { _, group -> novelResultKey(group.first()) }) { index, group ->
                val book = group.first()
                val interaction = remember { MutableInteractionSource() }
                val focused = if (desktop) interaction.collectIsFocusedAsState().value else false
                val hovered = if (desktop) interaction.collectIsHoveredAsState().value else false
                val rowKey = novelResultKey(book)
                val targetModifier = if (desktop || returnFocus == rowKey) {
                    val target = remember(rowKey) { FocusRequester() }
                    DisposableEffect(rowKey, target) {
                        gridTargets[rowKey] = target
                        onDispose { if (gridTargets[rowKey] === target) gridTargets.remove(rowKey) }
                    }
                    Modifier.focusRequester(target)
                } else Modifier
                Column(
                    Modifier.fillMaxWidth().then(targetModifier)
                        .sceneArrival(if (index < columns * 3) arrival else null, (if (showStage) 5 else 3) + index / columns)
                        .background(when {
                            focused -> colors.primary.copy(alpha = .12f)
                            hovered -> colors.primary.copy(alpha = .06f)
                            else -> Color.Transparent
                        }, RoundedCornerShape(10.dp))
                        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                            onClickLabel = "查看${book.title}", onClick = { onOpen(group) })
                        .motionPress(interaction),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    NovelCover(book, Modifier.fillMaxWidth().aspectRatio(2f / 3f).mangaCoverCard(8.dp, 6.dp))
                    Text(book.title, Modifier.padding(top = 4.dp), style = if (desktop) browseTitleStyle(16.sp, 22.sp)
                        else browseTitleStyle(14.sp, 19.sp, FontWeight.SemiBold),
                        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurface)
                    Text(novelByline(group, names), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val point = positions[book.key]
                    if (book.latest.isNotBlank() || point != null || latest && book.updated.isNotBlank())
                        NovelChapterDetails(book, point, maxLines = if (latest) 2 else 1, latest = latest)
                    if (point != null) NovelResumeButton(point) { onResume(book) }
                }
            }
            if (!initialLoad && (state.hasMore || state.pending.isNotEmpty())) item(span = { GridItemSpan(maxLineSpan) }) {
                NovelPageAction(state.hasMore, state.pending.isNotEmpty()) { onLoadMore(true) }
            }
        }
        if (desktop) DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
    }
}

private fun NovelCheckpoint.browseLocation(): String =
    listOf("第 ${blockIndex + 1L} 段", chapter.title).filter(String::isNotBlank).joinToString(" · ")

@Composable
private fun NovelResumeButton(point: NovelCheckpoint, onResume: () -> Unit) {
    CompactSearchResumeButton(point.browseLocation(), point.book.title, true, null, onResume)
}

/** Keep one real edition on stage. The other choices stay available without an extra row of image requests. */
@Composable
private fun NovelDiscoverArtwork(
    groups: List<List<NovelBook>>,
    artworkHeight: Dp,
    names: Map<String, String>,
    compact: Boolean,
    withIndex: Boolean,
    positions: Map<NovelBookKey, NovelCheckpoint>,
    arrival: State<Float>?,
    focus: FocusRequester,
    selection: String?,
    onSelect: (String) -> Unit,
    onResume: (NovelBook) -> Unit,
    onOpen: (String) -> Unit,
) {
    val index = groups.indexOfFirst { novelResultKey(it.first()) == selection }.coerceAtLeast(0)
    val current = groups[index]
    val book = current.first()
    val selectedKey = novelResultKey(book)
    val point = positions[book.key]
    val colors = MaterialTheme.colorScheme
    val feedback = rememberFeelFeedback()
    val touch = remember { MutableInteractionSource() }
    val titleTouch = remember(selectedKey) { MutableInteractionSource() }
    val titleHovered by titleTouch.collectIsHoveredAsState()
    val titleFocused by titleTouch.collectIsFocusedAsState()
    val surface = colors.surface.copy(alpha = 1f)
    val wash = remember(surface, colors.primary, colors.secondary) {
        Brush.horizontalGradient(listOf(lerp(surface, colors.primary, .16f),
            lerp(surface, colors.primary, .055f), lerp(surface, colors.secondary, .09f)))
    }
    val choose: (String) -> Unit = { target ->
        if (target == selectedKey) onOpen(target)
        else {
            onSelect(target)
            feedback.perform(FeelEvent.Selection)
        }
    }
    val step by rememberUpdatedState<(Int) -> Boolean> { direction ->
        val target = groups.getOrNull(index + direction)
        if (target == null) false else {
            choose(novelResultKey(target.first()))
            true
        }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val coverGesture = if (LocalTouchExplorationEnabled.current) Modifier else
        Modifier.pointerInput(selectedKey, rtl) {
            var distance = 0f
            val threshold = 24.dp.toPx()
            detectHorizontalDragGestures(
                onDragStart = { distance = 0f },
                onHorizontalDrag = { change, delta ->
                    change.consume()
                    distance += if (rtl) -delta else delta
                },
                onDragEnd = {
                    if (distance < -threshold) step(1)
                    else if (distance > threshold) step(-1)
                },
            )
        }
    val inset = if (compact) 14.dp else 24.dp
    Column(Modifier.fillMaxWidth().sceneArrival(arrival, 2, 10.dp)
        .background(wash, RoundedCornerShape(if (compact) 16.dp else 22.dp))
        .padding(start = inset, end = inset, top = inset, bottom = if (withIndex) inset else 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 24.dp),
            verticalAlignment = Alignment.CenterVertically) {
            MotionSwap(book, Modifier.size(artworkHeight * (2f / 3f), artworkHeight)
                .then(coverGesture)
                .focusRequester(focus)
                .clickable(touch, indication = null, role = Role.Button, onClickLabel = "查看${book.title}详情") { onOpen(selectedKey) }
                .semantics {
                    contentDescription = book.title
                    stateDescription = "第 ${index + 1} 本，共 ${groups.size} 本"
                    customActions = buildList {
                        if (index > 0) add(CustomAccessibilityAction("预览上一本") { step(-1) })
                        if (index < groups.lastIndex) add(CustomAccessibilityAction("预览下一本") { step(1) })
                    }
                }
                .motionPress(touch).mangaCoverCard(9.dp, 12.dp), scaleContent = false) { artwork ->
                NovelCover(artwork, Modifier.fillMaxSize(), containerColor = surface)
            }
            Column(Modifier.weight(1f).heightIn(min = artworkHeight),
                verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 9.dp, Alignment.CenterVertically)) {
                Text(novelByline(current, names), color = colors.primary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                Text(book.title, Modifier.semantics { heading() }
                    .clickable(interactionSource = titleTouch, indication = null, role = Role.Button,
                        onClickLabel = "查看详情") { onOpen(selectedKey) }
                    .motionPress(titleTouch), style = when {
                    compact -> browseTitleStyle(19.sp, 25.sp)
                    withIndex -> browseTitleStyle(29.sp, 37.sp)
                    else -> browseTitleStyle(24.sp, 32.sp)
                }, color = if (titleHovered || titleFocused) colors.primary else colors.onSurface,
                    maxLines = if (compact) 3 else 2, overflow = TextOverflow.Ellipsis)
                if (!compact && book.summary.isNotBlank()) Text(book.summary.trim(), Modifier.widthIn(max = 580.dp),
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (point != null || book.latest.isNotBlank()) Text(
                    if (point != null) "读至 · ${point.browseLocation()}" else "最新 · ${book.latest}",
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    key(selectedKey, point?.chapter?.id) {
                        MotionButton(onClick = { if (point != null) onResume(book) else onOpen(selectedKey) },
                            modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = if (compact) 10.dp else 20.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)) {
                            Text(if (point == null) "查看详情" else if (compact) "续读" else "继续阅读", maxLines = 1)
                        }
                        if (point != null) MotionTextButton({ onOpen(selectedKey) },
                            contentPadding = PaddingValues(horizontal = 4.dp)) { Text("详情", maxLines = 1) }
                    }
                }
            }
            if (withIndex) {
                Spacer(Modifier.width(1.dp).height(artworkHeight * .86f).background(colors.outlineVariant))
                Column(Modifier.weight(.6f).focusGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    groups.forEachIndexed { i, group ->
                        NovelDiscoverChoice(group.first(), i, i == index, names, positions, choose)
                    }
                }
            }
        }
        if (!withIndex) BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            val list = rememberLazyListState()
            val motion = LocalMotionEnabled.current
            val width = minOf(maxWidth * .72f, 206.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
            LaunchedEffect(index, selectedKey, width) {
                val layout = list.layoutInfo
                val selected = layout.visibleItemsInfo.firstOrNull { it.index == index }
                if (selected == null || selected.offset < layout.viewportStartOffset ||
                    selected.offset + selected.size > layout.viewportEndOffset) {
                    if (motion && selected != null) list.animateScrollToItem(index) else list.scrollToItem(index)
                }
            }
            LazyRow(Modifier.fillMaxWidth().focusGroup(), state = list,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(groups, key = { _, group -> novelResultKey(group.first()) }) { i, group ->
                    Box(Modifier.width(width)) {
                        NovelDiscoverChoice(group.first(), i, i == index, names, positions, choose)
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelDiscoverChoice(
    book: NovelBook, index: Int, current: Boolean, names: Map<String, String>,
    positions: Map<NovelBookKey, NovelCheckpoint>, choose: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(book.key) { MutableInteractionSource() }
    val hover by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val highlight = animateFloatAsState(when {
        focused -> .19f
        current -> .14f
        hover -> .07f
        else -> 0f
    }, if (LocalMotionEnabled.current) tween(MangaMotion.Content) else snap(), label = "novel-choice")
    val textColor = if (current || focused) colors.primary else colors.onSurfaceVariant
    val bounds = Modifier.fillMaxWidth().heightIn(min = 54.dp)
    Row(bounds.background(colors.primary.copy(alpha = highlight.value), RoundedCornerShape(12.dp))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = if (current) "查看详情" else "预览", onClick = { choose(novelResultKey(book)) })
        .motionPress(interaction).semantics(mergeDescendants = true) {
            selected = current
        }.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text((index + 1).toString().padStart(2, '0'), style = mangaMetricValueStyle(), color = textColor)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(book.title, color = if (current) colors.primary else colors.onSurface,
                style = MaterialTheme.typography.bodyMedium, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val progress = positions[book.key]
            Text(if (progress == null) book.author.ifBlank { names[book.sourceId] ?: book.sourceId }
                else "读至 · ${progress.browseLocation()}", color = textColor,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun novelByline(group: List<NovelBook>, names: Map<String, String>): String = remember(group, names) {
    val book = group.first()
    val count = group.distinctBy { it.sourceId }.size
    val origin = if (count > 1) "$count 个来源" else names[book.sourceId] ?: book.sourceId
    listOf(book.author.trim(), origin).filter(String::isNotBlank).joinToString("  ·  ")
}

@Composable
private fun NovelLoadNearEnd(
    count: Int, enabled: Boolean, onLoadMore: () -> Unit, scrolling: () -> Boolean, lastVisible: () -> Int,
) {
    val currentCount by rememberUpdatedState(count)
    val canLoad by rememberUpdatedState(enabled)
    val load by rememberUpdatedState(onLoadMore)
    val readScrolling by rememberUpdatedState(scrolling)
    val readLastVisible by rememberUpdatedState(lastVisible)
    LaunchedEffect(Unit) {
        var previousIndex = readLastVisible()
        var requestedDuringScroll = false
        snapshotFlow { readScrolling() to readLastVisible() }.collect { (moving, index) ->
            if (!moving) requestedDuringScroll = false
            else if (canLoad && !requestedDuringScroll && previousIndex >= 0 && index > previousIndex &&
                index + 4 >= currentCount) {
                requestedDuringScroll = true
                load()
            }
            previousIndex = index
        }
    }
}

@Composable
private fun NovelRowIdentity(book: NovelBook, roomy: Boolean, resume: NovelCheckpoint?, term: String, ranked: Boolean) {
    val colors = MaterialTheme.colorScheme
    Text(searchMatchText(book.title, term, colors.primary),
        style = if (roomy) browseTitleStyle(19.sp, 25.sp) else browseTitleStyle(16.sp, 21.sp),
        color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (book.author.isNotBlank()) Text(searchMatchText(book.author, term, colors.primary),
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
    if ((roomy || ranked) && resume == null && book.summary.isNotBlank()) Text(book.summary,
        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** The native latest chapter and this edition's saved cursor describe different things. */
@Composable
private fun NovelChapterDetails(
    book: NovelBook, resume: NovelCheckpoint?, modifier: Modifier = Modifier, maxLines: Int = 2, latest: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (latest && book.updated.isNotBlank() && book.updated.trim() != book.latest.trim())
            Text(book.updated.trim(), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (book.latest.isNotBlank()) Text("最新 · ${book.latest}",
            color = if (latest) colors.primary else colors.onSurfaceVariant,
            style = if (latest) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        if (resume != null) Text("读至 · ${resume.browseLocation()}",
            color = if (latest) colors.onSurface else colors.primary,
            style = MaterialTheme.typography.labelMedium, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NovelBrowseActions(
    books: List<NovelBook>, names: Map<String, String>, resume: NovelCheckpoint?,
    stack: Boolean = false, ranked: Boolean = false, onResume: () -> Unit,
) {
    if (resume == null) NovelSourceMarks(books, names, ranked)
    else if (stack) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        NovelSourceMarks(books, names, ranked)
        NovelResumeButton(resume, onResume)
    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { NovelSourceMarks(books, names, ranked) }
        NovelResumeButton(resume, onResume)
    }
}

@Composable
private fun NovelSourceMarks(books: List<NovelBook>, names: Map<String, String>, ranked: Boolean) {
    val sources = remember(books, names) { books.distinctBy { it.sourceId }.map { names[it.sourceId] ?: it.sourceId } }
    if (sources.isEmpty()) return
    val label = sources.joinToString(" / ")
    val colors = MaterialTheme.colorScheme
    if (ranked) {
        // Provider lists have independent order. Show their attribution, never a synthetic rank.
        Text(if (sources.size == 1) "$label · 人气榜" else "${sources.size} 站上榜 · $label",
            style = MaterialTheme.typography.labelMedium, color = colors.primary,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    } else Text(if (sources.size == 1) label else "${sources.size} 个来源 · $label",
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun NovelPageAction(hasMore: Boolean, loading: Boolean, onLoadMore: () -> Unit) {
    if (hasMore) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        MotionTextButton(onLoadMore) { Text("加载更多") }
    } else if (loading) QuietLoading("正在读取其他小说来源")
}

@Composable
private fun NovelSourceSheet(
    options: List<NovelSourceOption>,
    selected: Set<String>,
    state: NovelBrowseState,
    backdrop: HazeState,
    onSelect: (String) -> Unit,
    onReset: () -> Unit,
    onRetry: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop) { dismiss ->
        NovelSheetHeading("轻小说来源", dismiss)
        val failed = options.filter { it.available && (selected.isEmpty() || it.id in selected) &&
            it.id !in state.pending && it.id in state.errors }
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight * .8f).navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        ) {
            item {
                MotionTextButton(onReset, enabled = selected.isNotEmpty()) {
                    Text(if (selected.isEmpty()) "已聚合所有可用来源" else "聚合所有来源")
                }
            }
            if (failed.size > 1) item {
                MotionTextButton({ failed.forEach { onRetry(it.id) } }) { Text("重试 ${failed.size} 个失败来源") }
            }
            items(options, key = { it.id }) { source ->
                val included = source.available && (selected.isEmpty() || source.id in selected)
                val error = state.errors[source.id]
                val label = when {
                    !source.available -> "需要配置或当前不可用"
                    source.id in state.pending -> "读取中"
                    error != null -> error
                    included -> "已参与聚合"
                    else -> "未参与聚合"
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        NovelSourceLine(source.id, source.label, label, chosen = included, enabled = source.available) {
                            onSelect(source.id)
                        }
                    }
                    if (error != null && source.available && source.id !in state.pending) {
                        MotionIconButton({ onRetry(source.id) }, Modifier.size(44.dp), tooltip = "重试${source.label}") {
                            Icon(Icons.Outlined.Refresh, "重试${source.label}", Modifier.size(19.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelSheetHeading(title: String, onDismiss: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f).semantics { heading() },
            style = browseTitleStyle(20.sp, 26.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        MotionIconButton(onDismiss, Modifier.size(44.dp), tooltip = "关闭") {
            Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
        }
    }
}

@Composable
private fun NovelSourceLine(
    id: String,
    title: String,
    supporting: String,
    chosen: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember(id) { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { selected = chosen }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .motionPress(interaction, enabled = enabled).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (supporting.isNotBlank()) Text(supporting, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (chosen) Icon(Icons.Outlined.Check, "已选择", Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary)
    }
}

internal fun novelResultKey(book: NovelBook): String = "${book.sourceId.length}:${book.sourceId}${book.id}"
