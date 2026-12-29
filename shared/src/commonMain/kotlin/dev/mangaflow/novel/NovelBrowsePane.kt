package dev.mangaflow.novel

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.ui.FeaturedCoverColors
import dev.mangaflow.ui.tryAttachedFocus
import dev.mangaflow.ui.discoveryPaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.BrowseTabs
import dev.mangaflow.ui.CatalogueState
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.SearchProviderLine
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.CompactSearchResumeButton
import dev.mangaflow.ui.CompactGlobalSearchRow
import dev.mangaflow.ui.CompactSearchWorkLayout
import dev.mangaflow.ui.DesktopPageHeading
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DiscoveryCoverPlaceholder
import dev.mangaflow.ui.DiscoveryLayoutControl
import dev.mangaflow.ui.DiscoveryFrame
import dev.mangaflow.ui.DiscoveryHeading
import dev.mangaflow.ui.discoveryFrame
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.ExpandingSearchBar
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.LocalDesktopSearchFocus
import dev.mangaflow.ui.desktopSearchResultsGroup
import dev.mangaflow.ui.desktopSearchPaneKey
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.MediaSearchDraft
import dev.mangaflow.ui.mediaSearchFitsTwoColumns
import dev.mangaflow.ui.screenFitSceneInsets
import dev.mangaflow.ui.searchMatchText
import dev.mangaflow.ui.SectionTabViewport
import dev.mangaflow.ui.SegmentedGlassHeader
import dev.mangaflow.ui.rememberBrowseTabInk
import dev.mangaflow.ui.rememberSearchReceipt
import dev.mangaflow.ui.searchReceipt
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
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.motion.MotionRefreshBox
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
import kotlinx.coroutines.flow.first

/** An edition owns its own cursor, even when its neighbours share a title and author. */
internal class NovelBrowseReading(
    val positions: Map<NovelBookKey, NovelCheckpoint>,
    val saved: Map<NovelBookKey, NovelBook> = emptyMap(),
    val savedBooks: List<NovelBook> = emptyList(),
    val add: ((NovelBook) -> Unit)? = null,
    val inspect: ((NovelReadingLocation) -> NovelReadingBaseline)? = null,
    val resume: (NovelBookKey, NovelCheckpoint) -> Unit,
)

// Never retain a grid, result list, or login credentials for an inactive query.
internal class NovelSearchAnchor(var key: String? = null, var offset: Int = 0, var selection: String? = null)

private class NovelEditionRequest(val primary: NovelBook, val resume: NovelCheckpoint? = null)

internal class NovelSearchPositions {
    private data class Visit(val term: String, val sources: Set<String>, val filter: NovelBrowseFilter)
    private val recent = linkedMapOf<Visit, NovelSearchAnchor>()
    private val filters = linkedMapOf<String, NovelBrowseFilter>()
    // Unlike the user's own query history, source suggestions expire with
    // the routes and login generations that produced them.
    var discovery by mutableStateOf(emptyList<Pair<String, String>>())
        private set

    fun capture(groups: List<List<NovelBook>>) {
        discovery = groups.asSequence().take(40).flatten().take(80).flatMap { book ->
            (listOf(book.title) + book.aliases).asSequence().map { book.sourceId to it.trim() }
        }.take(128).toList()
    }

    fun filterFor(term: String) = filters[term] ?: NovelBrowseFilter()

    fun apply(term: String, filter: NovelBrowseFilter) {
        filters.remove(term)
        if (filter.applied && term.length in 1..200) filters[term] = filter
        if (filters.size > 16) filters.remove(filters.keys.first())
    }

    fun position(term: String, sources: Set<String>, filter: NovelBrowseFilter): NovelSearchAnchor {
        val visit = Visit(term, sources, filter)
        val position = recent.remove(visit) ?: NovelSearchAnchor()
        recent[visit] = position
        if (recent.size > 16) recent.remove(recent.keys.first())
        return position
    }

    fun forget(term: String? = null) {
        if (term == null) {
            recent.clear()
            filters.clear()
        } else {
            recent.keys.removeAll { it.term.equals(term, true) }
            filters.keys.removeAll { it.equals(term, true) }
        }
    }
}

// Keep the same lazy layout under the glass while text, the keyboard and search
// providers change. This value carries no callbacks or network capability.
private data class NovelBrowseScene(
    val visit: String,
    val term: String,
    val sources: Set<String>,
    val readingShelf: Boolean,
    val view: NovelBrowseView,
    val selected: String?,
) {
    val searching: Boolean get() = term.isNotEmpty()
    val state: NovelBrowseState get() = view.state
}

internal val LocalNovelBrowseReading = compositionLocalOf<NovelBrowseReading?> { null }
internal const val NovelRecentLimit = 12

private val NovelHeaderInset = 8.dp
private fun showNovelSourceName(usableWidth: Dp, scale: Float) = usableWidth >= 668.dp * scale

/** The saved flag belongs to the same tab/book as its viewport. Keep the
 * first mounted clock alive, but never replay it over a restored list. */
@Composable
internal fun rememberNovelArrival(identity: Any, active: Boolean): State<Float>? {
    var seen by rememberSaveable(identity) { mutableStateOf(false) }
    val firstVisit = remember(identity) { !seen }
    if (!firstVisit) return null
    if (active && !seen) SideEffect { seen = true }
    return rememberSceneArrival(identity, active)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NovelWorkspaceHeader(
    tab: NovelTab,
    onTab: (NovelTab) -> Unit,
    onNavigation: @Composable () -> Unit,
    navigationVisible: Boolean,
    modifier: Modifier = Modifier,
    toolsWidth: Dp,
    actions: @Composable () -> Unit,
    searchAction: (@Composable () -> Unit)? = null,
    backdrop: HazeState = rememberHazeState(),
    pageDetail: String? = null,
) {
    val title = when (tab) {
        NovelTab.DISCOVER -> "发现轻小说"
        NovelTab.LATEST -> "最近更新"
        NovelTab.POPULAR -> "人气榜单"
        NovelTab.SHELF -> "我的书架"
        NovelTab.HISTORY -> "阅读历史"
        NovelTab.DOWNLOADS -> "离线下载"
    }
    // Browse uses the overlaid search editor; personal pages have an inline
    // find button in the same position. Neither scrolls away with the tools.
    val searchInset = if (navigationVisible || searchAction != null) 44.dp else 0.dp
    val actionsWidth = toolsWidth + searchInset
    val controls: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            if (toolsWidth > 0.dp) {
                BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    // Keep search anchored on the first line. A tiny window
                    // wraps whole tools instead of hiding a partial button.
                    if (maxWidth + 1.dp >= toolsWidth)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { actions() }
                    else FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { actions() }
                }
            }
            if (searchAction != null) searchAction()
            else if (searchInset > 0.dp) Spacer(Modifier.width(searchInset))
        }
    }
    // The page content enters below a stationary toolbar, including when moving
    // between a full-width cover grid and a narrower history or downloads list.
    BoxWithConstraints(modifier.fillMaxWidth().padding(
        horizontal = if (navigationVisible) NovelHeaderInset else 0.dp, vertical = 2.dp,
    ).semantics { paneTitle = title }) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (!navigationVisible) {
            // The desktop sidebar already owns the destinations and the search trigger.
            val inset = novelGridPadding(maxWidth)
            val room = (maxWidth - inset * 2).coerceAtLeast(0.dp)
            Row(Modifier.fillMaxWidth().padding(horizontal = inset).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (room >= actionsWidth + 126.dp * scale) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DesktopPageHeading(title)
                        if (pageDetail != null && room >= actionsWidth + 226.dp * scale)
                            Text(pageDetail, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Box(Modifier.width(minOf(room, actionsWidth))) { controls() }
            }
            return@BoxWithConstraints
        }
        val labels = remember { NovelTab.entries.map { it.label } }
        val tabInk = rememberBrowseTabInk(labels)
        val minimum = maxOf(44.dp, tabInk.ink.maxOf { it.width } + 8.dp) * labels.size + tabInk.inset * 2
        // In short windows a wrapped rail can take more room than the first
        // result. Keep all six destinations if possible; only then use the
        // current destination and its keyboard-accessible menu.
        val short = maxHeight < 456.dp * scale
        val reserve = if (short) actionsWidth else
            maxOf(actionsWidth, if (showNovelSourceName(maxWidth, scale)) 308.dp else 220.dp)
        val available = maxWidth - reserve - 56.dp
        val menuWidth = tabInk.ink.maxOf { it.width } + 38.dp
        val rail = when {
            available >= minimum -> minOf(available, maxOf(480.dp, minimum))
            short && available >= menuWidth -> minOf(available, menuWidth + 16.dp)
            else -> maxWidth
        }
        val actionRoom = (maxWidth - 50.dp).coerceAtLeast(44.dp + searchInset)
        SegmentedGlassHeader(
            backdrop, onNavigation, controlsWidth = rail,
            actionsWidth = minOf(actionRoom, actionsWidth), actionsReserve = reserve,
            quietShadow = true, tabInk = tabInk.takeIf { rail >= minimum }, centeredTabs = true, actions = controls,
        ) {
            SectionTabViewport(tab.ordinal, labels, minimum, Modifier.fillMaxWidth(),
                choose = { onTab(NovelTab.entries[it]) }) { width ->
                BrowseTabs(tab.ordinal, labels, backdrop, modifier = Modifier.width(width)) { onTab(NovelTab.entries[it]) }
            }
        }
    }
}

/** Saved with this novel workspace only. Suggestions come from loaded discovery groups. */
internal class NovelSearchHistory(initial: List<String> = emptyList()) {
    var recents by mutableStateOf(initial)
        private set

    fun record(value: String) {
        val term = value.trim()
        if (term.isEmpty() || term.length > 200) return
        recents = (listOf(term) + recents.filterNot { it.equals(term, ignoreCase = true) }).take(10)
    }

    fun clear() { recents = emptyList() }
    fun remove(term: String) { recents = recents.filterNot { it.equals(term.trim(), ignoreCase = true) } }

    fun suggest(term: String, selected: Set<String>, discovery: List<Pair<String, String>>): List<String> {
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
    onApplySources: (Set<String>) -> Unit,
    searchOptions: List<NovelSourceOption>,
    searchSources: Set<String>,
    onApplySearchSources: (Set<String>) -> Unit,
    readingShelf: Boolean,
    onReadingShelf: (Boolean) -> Unit,
    localSource: Pair<String, String>,
    libraryReady: Boolean,
    readUnavailable: Boolean,
    onResetSources: () -> Unit,
    state: NovelBrowseState,
    onOpen: (NovelBook, List<NovelBook>) -> Unit,
    onRetry: (String) -> Unit,
    onSourceAccount: () -> Unit,
    onLoadMore: (manual: Boolean) -> Unit,
    onRefresh: () -> Unit,
    onNavigation: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    searchPositions: NovelSearchPositions,
    picksEnabled: Boolean,
    searchRequest: Int = 0,
    searchHistory: NovelSearchHistory = rememberNovelSearchHistory(),
    resultQuery: String = query,
    onSubmitQuery: (String) -> Unit = onQuery,
    onSearchRequestHandled: (Int) -> Unit = {},
    onBrowseBackChange: ((() -> Unit)?) -> Unit = {},
    active: Boolean = true,
) {
    val backdrop = rememberHazeState()
    // Back from a book restores this visit. A fresh sidebar destination must
    // never mount the old editor or its source sheet, even for the first frame.
    var editing by key(navigationRequest) { rememberSaveable { mutableStateOf(false) } }
    var focusInput by remember { mutableStateOf(!editing) }
    var sourcesOpen by key(navigationRequest) { rememberSaveable { mutableStateOf(false) } }
    var searchPresent by remember { mutableStateOf(false) }
    val showSearchSlot = navigationVisible || editing || searchPresent
    var editorFocus by remember { mutableIntStateOf(0) }
    var searchForeground by remember { mutableStateOf<State<Float>?>(null) }
    val chromeReady by remember(navigationRequest) { derivedStateOf { !editing && (searchForeground?.value ?: 0f) < .02f } }
    val editorReady by remember(navigationRequest) { derivedStateOf { editing && (searchForeground?.value ?: 0f) > .98f } }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val positions = rememberSaveableStateHolder()
    var resultFocusRequest by remember { mutableIntStateOf(0) }
    var handledResultFocus by remember { mutableIntStateOf(0) }
    val term = query.trim()
    val searchActive = term.isNotEmpty()
    var feedFilter by key(navigationRequest, tab) { rememberNovelBrowseFilter() }
    var searchFilter by key(navigationRequest, term) { rememberNovelBrowseFilter(searchPositions.filterFor(term)) }
    var filterOpen by remember(navigationRequest, tab, term, readingShelf) { mutableStateOf(false) }
    var restoreEditor by remember(navigationRequest, active, editing, term) { mutableStateOf(false) }
    val keyboardInput = rememberKeyboardNavigation()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val sourceTrigger = remember { FocusRequester() }
    val filterTrigger = remember { FocusRequester() }
    val editorSourceTrigger = remember { FocusRequester() }
    val editorFilterTrigger = remember { FocusRequester() }
    val editorToolsTrigger = remember { FocusRequester() }
    var restoreTrigger by remember(navigationRequest, tab, active, editing, term) {
        mutableStateOf<FocusRequester?>(null)
    }
    val filter = when {
        searchActive -> searchFilter
        readingShelf -> NovelBrowseFilter()
        else -> feedFilter
    }
    val view = rememberNovelBrowseView(state, filter, libraryReady, readUnavailable)
    val showingResults = searchActive && term == resultQuery.trim()
    val anchor = if (!showingResults) null else remember(searchPositions, term, searchSources, searchFilter) {
        searchPositions.position(term, searchSources, searchFilter)
    }
    var chosenSearchBook by key(navigationRequest, term, searchSources, searchFilter) {
        rememberSaveable { mutableStateOf(anchor?.selection) }
    }
    var returnFocus by key(navigationRequest, tab, readingShelf, term, selectedSources, filter) {
        rememberSaveable { mutableStateOf<String?>(null) }
    }
    val returned = key(navigationRequest, tab, readingShelf, term, selectedSources, filter) {
        rememberSaveable(saver = NovelReturnPosition.saver) { NovelReturnPosition() }
    }
    val requestedEdition = returnFocus
    val finishReturn: () -> Unit = { if (returnFocus == requestedEdition) returnFocus = null }
    fun applyFilter(next: NovelBrowseFilter) {
        if (!active || filter == next) return
        returnFocus = null
        if (searchActive) {
            searchPositions.apply(term, next)
            searchFilter = next
        } else feedFilter = next
    }
    var editionOwner by remember(term, searchSources, navigationRequest, tab, selectedSources, readingShelf,
        searchPositions, filter) {
        mutableStateOf<NovelEditionRequest?>(null)
    }
    val request = editionOwner
    val editionGroup = remember(request, state.groups) {
        request?.primary?.let { shown ->
            state.groups.editionOptions(shown.key)?.takeIf { it.first().sameReadingEdition(shown) }
        }
    }
    val blocked = sourcesOpen || filterOpen || editionGroup != null
    LaunchedEffect(blocked, restoreEditor, restoreTrigger, windowFocused, active) {
        if (blocked || !windowFocused || !active) return@LaunchedEffect
        if (restoreEditor) {
            restoreEditor = false
            restoreTrigger = null
            if (editing) {
                focusInput = true
                editorFocus++
            }
        } else {
            val trigger = restoreTrigger ?: return@LaunchedEffect
            withFrameNanos { }
            if (keyboardInput() && !trigger.tryAttachedFocus() && editing) editorToolsTrigger.tryAttachedFocus()
            restoreTrigger = null
        }
    }
    LaunchedEffect(active) { if (!active) filterOpen = false }
    LaunchedEffect(editionGroup == null, active) {
        if (editionGroup == null || !active) {
            if (active && request != null) returnFocus = novelResultKey(request.primary)
            editionOwner = null
        }
    }
    LaunchedEffect(tab, active, searchActive, readingShelf, resultQuery, state.groups, state.pending.isEmpty(), searchPositions) {
        if (active && !readingShelf && tab == NovelTab.DISCOVER && !searchActive && resultQuery.isBlank() &&
            (state.groups.isNotEmpty() || state.pending.isEmpty())) searchPositions.capture(state.groups)
    }
    val selectedUnavailable = selectedSources.isNotEmpty() &&
        sourceOptions.none { it.available && it.id in selectedSources }
    val desktop = platformKind == PlatformKind.DESKTOP
    var discoveryLayout by rememberSaveable { mutableIntStateOf(0) }
    var updatesLayout by rememberSaveable { mutableIntStateOf(0) }
    var readingLayout by rememberSaveable { mutableIntStateOf(1) }
    LaunchedEffect(searchRequest, active, navigationRequest) {
        if (active && searchRequest > 0) {
            editionOwner = null
            sourcesOpen = false
            filterOpen = false
            returnFocus = null
            focusInput = true
            editing = true
            editorFocus++
            onSearchRequestHandled(searchRequest)
        }
    }
    val names = remember(sourceOptions, localSource) { sourceOptions.associate { it.id to it.label } + localSource }
    val activeSources = remember(sourceOptions, selectedSources) {
        sourceOptions.filter { it.available && (selectedSources.isEmpty() || it.id in selectedSources) }
    }
    val editingSources = remember(searchOptions, searchSources) {
        searchOptions.filter { it.available && (searchSources.isEmpty() || it.id in searchSources) }
    }
    val searchState = if (showingResults) state else remember { NovelBrowseState() }
    // Clearing a topic or other local filter should return to the same poster
    // and viewport. The saved slot contains no author or provider topic text.
    val visit = remember(searchActive, activeSources, readingShelf, filter.applied) {
        when {
            readingShelf -> "reading"
            searchActive -> "main-search"
            else -> activeSources.joinToString(prefix = if (filter.applied) "filtered/" else "feed/",
                separator = "") { "${it.id.length}:${it.id}" }
        }
    }
    val selectedBook = chosenSearchBook ?: anchor?.selection
    val live = NovelBrowseScene(visit, term, selectedSources, readingShelf, view, selectedBook)
    val scene = if (editing) remember(tab, navigationRequest, searchPositions) { live } else live
    // Keep the real page behind an opening editor. When returning directly
    // to an expanded editor there is no previous page to freeze. Avoid
    // mounting a second grid of these same hits behind the glass.
    var hasBackdrop by remember(tab, navigationRequest, searchPositions) { mutableStateOf(!editing) }
    if (!editing && !hasBackdrop) SideEffect { hasBackdrop = true }
    val hasShelves = tab == NovelTab.DISCOVER && !scene.searching
    // Keep recent filtered visits independent of both search surfaces and of each other.
    val recentVisits = rememberSaveable { arrayListOf<String>() }
    LaunchedEffect(visit, active) {
        if (!active || searchActive || readingShelf) return@LaunchedEffect
        recentVisits.remove(visit)
        recentVisits.add(visit)
        if (recentVisits.size > 6) positions.removeState(recentVisits.removeAt(0))
    }
    val arrival = rememberNovelArrival(tab, active)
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
    fun openFilter() {
        if (!active || blocked || term != resultQuery.trim()) return
        if (keyboardInput()) restoreTrigger = if (editing) editorFilterTrigger else filterTrigger
        if (editing && !desktop) releaseInput()
        filterOpen = true
    }
    fun openSources() {
        if (!active || blocked) return
        if (keyboardInput()) restoreTrigger = if (editing) editorSourceTrigger else sourceTrigger
        if (editing && !desktop) releaseInput()
        sourcesOpen = true
    }
    val needsSourceAction = state.errors.isNotEmpty() && state.errors.values.none { it.automatic } &&
        state.sourceCounts.keys.all { it in state.errors }
    val refresh: () -> Unit = if (needsSourceAction) ::openSources else onRefresh
    fun editSearch() {
        if (active && !blocked) {
            focusInput = true
            editing = true
            editorFocus++
        }
    }
    fun submit(value: String) {
        val submitted = value.trim()
        if (!active || !editing || blocked || submitted.isEmpty()) return
        searchHistory.record(submitted)
        onSubmitQuery(submitted)
        if (!desktop) releaseInput()
    }
    fun rememberResult(book: NovelBook, opened: NovelBook = book) {
        val id = novelResultKey(opened)
        if (searchActive && term == resultQuery.trim()) {
            searchHistory.record(term)
            chosenSearchBook = id
            anchor?.selection = id
        }
        // The physical row and the edition the reader chose can differ. Keep its
        // original offset, but follow only that edition through a later regroup.
        if (returned.edition == novelResultKey(book)) returned.edition = id
        returnFocus = id
        if (editing && searchActive) releaseInput() else finishEditing()
    }
    val acceptsResult = active && !blocked && term == resultQuery.trim()
    fun inspectEdition(book: NovelBook, position: NovelCheckpoint? = null) {
        if (!acceptsResult || readingShelf) return
        val group = state.groups.editionOptions(book.key) ?: return
        if (!group.first().sameReadingEdition(book) ||
            position != null && group.none { it.acceptsEditionPosition(position) }) return
        if (!desktop) releaseInput()
        editionOwner = NovelEditionRequest(book, position)
    }
    val chooseEdition: (NovelBook) -> Unit = { inspectEdition(it) }
    val openGroup: (List<NovelBook>) -> Unit = { group ->
        if (acceptsResult) group.firstOrNull()?.let { book -> rememberResult(book); onOpen(book, group) }
    }
    val resumeFrom = LocalNovelBrowseReading.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val foreground = active && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    // A chosen directory, filter or query owns its complete native ordering.
    // Never use an editor's frozen backdrop as a source of recommendations.
    val canSuggest = hasShelves && !editing && !readingShelf && !searchActive && resultQuery.isBlank() &&
        selectedSources.isEmpty() && !filter.applied && !readUnavailable && libraryReady && foreground
    val picks = if (canSuggest && picksEnabled) {
        val shownSources = remember(activeSources, state.sourceCounts, state.errors) {
            activeSources.filter { it.id !in state.errors && (state.sourceCounts[it.id] ?: 0) > 0 }
        }
        rememberNovelPicks(view.state.groups, shownSources, resumeFrom)
    } else emptyList()
    val resumeResult: (NovelBook, NovelCheckpoint) -> Unit = { book, offered ->
        if (acceptsResult && resumeFrom != null && resumeFrom.positions[offered.book.key] == offered) {
            if (book.key != offered.book.key) inspectEdition(book, offered)
            else if (book.acceptsEditionPosition(offered)) {
                rememberResult(book)
                resumeFrom.resume(book.key, offered)
            }
        }
    }
    val canGoBack = active && (blocked || editing || searchActive || readingShelf)
    val latestBack by rememberUpdatedState<() -> Unit> {
        when {
            editionOwner != null -> editionOwner = null
            filterOpen -> filterOpen = false
            sourcesOpen -> sourcesOpen = false
            editing -> finishEditing()
            searchActive -> onQuery("")
            readingShelf -> onReadingShelf(false)
            else -> Unit
        }
    }
    val reportBack by rememberUpdatedState(onBrowseBackChange)
    DisposableEffect(canGoBack) {
        if (canGoBack) reportBack { latestBack() }
        onDispose { if (canGoBack) reportBack(null) }
    }
    BackHandler(active && !blocked && chromeReady && (searchActive || readingShelf)) { latestBack() }

    BoxWithConstraints(modifier.fillMaxSize().windowInsetsPadding(screenFitSceneInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .onPreviewKeyEvent { event ->
            if (!active || !desktop || editing || searchPresent || event.key != Key.F6 || !searchActive || view.state.groups.isEmpty() ||
                blocked || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyUp) {
                resultFocusRequest++
            }
            true
        }) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val width = maxWidth
        val shortWindow = maxHeight < 456.dp * scale
        val preferred = when {
            scene.readingShelf -> readingLayout
            tab == NovelTab.LATEST -> updatesLayout
            else -> discoveryLayout
        }
        val layout = if (desktop || preferred > 0) preferred else if (width >= 600.dp * scale) 4 else 3
        val columns = novelGridColumns(width, layout, scale)
        val headerPadding = if (navigationVisible) NovelHeaderInset else novelGridPadding(width)
        val browseActive = active && chromeReady && !blocked
        val showLayout = tab != NovelTab.POPULAR && !scene.searching
        val filterInHeader = !scene.readingShelf && !hasShelves
        val otherTools = if (scene.readingShelf) 44.dp else
            44.dp + (if (showLayout) 44.dp else 0.dp) + (if (filterInHeader) 44.dp else 0.dp)
        val headerRoom = width - headerPadding * 2
        val sourceRoom = headerRoom - otherTools - (if (navigationVisible) 100.dp else 118.dp * scale)
        val sourceWidth = when {
            scene.readingShelf -> 0.dp
            shortWindow && navigationVisible && headerRoom < 674.dp * scale -> 44.dp
            showNovelSourceName(headerRoom, scale) -> 132.dp
            scene.sources.isNotEmpty() && sourceRoom >= 132.dp -> 132.dp
            scene.sources.isNotEmpty() && sourceRoom >= 88.dp && scale <= 1.1f -> 88.dp
            else -> 44.dp
        }
        val shelfSide = if (columns == 1) {
            val paired = scene.readingShelf && scene.state.groups.size > 1 && width >= 860.dp * scale
            val limit = if (paired) MangaLayout.BrowseWidth else MangaLayout.DetailWidth
            maxOf(MangaLayout.sidePadding(width), (width - limit) / 2)
        } else novelGridInset(width, columns, scale)
        val shelfWidth = width - shelfSide * 2
        val inlineFilter = hasShelves && scene.view.filter.applied &&
            (shelfWidth >= 526.dp * scale || shortWindow && shelfWidth >= 304.dp * scale)
        val headerOwnsFeed = !navigationVisible && !scene.searching && !scene.readingShelf && !hasShelves &&
            headerRoom >= sourceWidth + otherTools + 126.dp * scale
        val feedDetail = if (headerOwnsFeed) rememberNovelFeedDetail(scene.state, names,
            tab == NovelTab.POPULAR && !scene.view.filter.applied) else null
        Column(Modifier.fillMaxSize()) {
            NovelWorkspaceHeader(
                navigationVisible = navigationVisible,
                tab = tab, onTab = {
                    finishEditing()
                    onTab(it)
                }, onNavigation = onNavigation, backdrop = backdrop,
                modifier = Modifier
                    .graphicsLayer { alpha = 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f) }
                    .motionInputGate(browseActive),
                toolsWidth = sourceWidth + otherTools,
                pageDetail = feedDetail,
                actions = {
                    if (!scene.readingShelf) NovelSourceControl(activeSources, state, sourceWidth,
                        selectedSources.isNotEmpty(), Modifier.focusRequester(sourceTrigger), browseActive, ::openSources)
                    if (filterInHeader) NovelFilterControl(scene.view, browseActive, ::openFilter,
                        modifier = Modifier.focusRequester(filterTrigger))
                    if (showLayout) DiscoveryLayoutControl(
                        columns = layout, actualColumns = columns, backdrop = backdrop,
                        enabled = browseActive && !searchActive,
                        onChange = {
                            returnFocus = null
                            when {
                                scene.readingShelf -> readingLayout = it
                                tab == NovelTab.LATEST -> updatesLayout = it
                                else -> discoveryLayout = it
                            }
                        },
                        onPresenceChange = {},
                    )
                    if (!scene.readingShelf) MotionIconButton(refresh, Modifier.size(44.dp),
                        enabled = browseActive && !state.refreshing && (state.sourceCounts.keys.any { it !in state.pending } ||
                            state.pending.isEmpty()),
                        tooltip = if (state.refreshing) "正在刷新" else if (needsSourceAction) "查看受限来源" else "刷新") {
                        if (state.refreshing && browseActive) MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 1.6.dp)
                        else if (needsSourceAction) Icon(Icons.Outlined.ErrorOutline, "查看受限来源", Modifier.size(20.dp))
                        else Icon(Icons.Outlined.Refresh, "刷新轻小说", Modifier.size(20.dp))
                    }
                },
            )
            if (hasShelves) {
                Row(Modifier.fillMaxWidth().padding(horizontal = shelfSide).graphicsLayer {
                    alpha = 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f)
                }.motionInputGate(browseActive), verticalAlignment = Alignment.CenterVertically) {
                    val history = scene.readingShelf
                    val recentCount = resumeFrom?.positions?.size?.coerceAtMost(NovelRecentLimit)?.takeIf { libraryReady && !readUnavailable }
                    val usable = shelfWidth
                    val front = if (feedFilter.applied || scene.sources.isNotEmpty()) "目录" else "推荐"
                    NovelDiscoveryTabs(listOf(front, "继续阅读"), if (history) 1 else 0, Modifier.weight(1f),
                        enabled = browseActive, short = listOf(front, "续读"), counts = listOf(null, recentCount)) {
                        onReadingShelf(it == 1)
                    }
                    if (inlineFilter) NovelFilterSummary(scene.view, browseActive, ::openFilter,
                        { applyFilter(NovelBrowseFilter()) }, Modifier.focusRequester(filterTrigger)
                            .widthIn(max = minOf(448.dp * scale, usable * .48f)),
                        showIcon = true)
                    else if (!history) NovelFilterControl(scene.view, browseActive, ::openFilter, labelled = usable >= 236.dp * scale,
                        modifier = Modifier.focusRequester(filterTrigger))
                    val label = if (history) "阅读历史" else "我的书架"
                    val symbol = if (history) Icons.Outlined.History else Icons.AutoMirrored.Outlined.MenuBook
                    val open = { onTab(if (history) NovelTab.HISTORY else NovelTab.SHELF) }
                    if (usable < (if (history) 264.dp else 348.dp) * scale) MotionIconButton(open, Modifier.size(44.dp),
                        enabled = browseActive, tooltip = label) {
                        Icon(symbol, label, Modifier.size(19.dp))
                    } else MotionTextButton(open, enabled = browseActive,
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Icon(symbol, null, Modifier.size(17.dp))
                        Text(label, Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (scene.searching) Row(
                Modifier.fillMaxWidth().padding(horizontal = maxOf(20.dp, headerPadding))
                    .graphicsLayer { alpha = 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f) }
                    .motionInputGate(browseActive),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(scene.term, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                MotionIconButton({ onQuery("") }, Modifier.size(44.dp), enabled = browseActive, tooltip = "清空搜索") {
                    Icon(Icons.Outlined.Close, "清空搜索", Modifier.size(17.dp))
                }
                if (scene.view.filter.applied && shortWindow && headerRoom >= 342.dp * scale) NovelFilterSummary(
                    scene.view, browseActive, ::openFilter, { applyFilter(NovelBrowseFilter()) },
                    Modifier.widthIn(max = headerRoom * .48f), showIcon = true)
            }
            if (scene.view.filter.applied && !inlineFilter && !shortWindow)
                NovelFilterSummary(scene.view, browseActive, ::openFilter,
                { applyFilter(NovelBrowseFilter()) }, Modifier.padding(horizontal = if (hasShelves) shelfSide else maxOf(12.dp, headerPadding))
                    .graphicsLayer { alpha = 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f) }
                    .motionInputGate(browseActive))
            Box(Modifier.weight(1f).fillMaxWidth().mangaHazeSource(backdrop).navigationBarsPadding().motionInputGate(browseActive)) {
                if (editing && !hasBackdrop) {
                    Spacer(Modifier.fillMaxSize())
                } else if (scene.readingShelf && scene.state.groups.isEmpty()) {
                    when {
                        !libraryReady -> QuietLoading("正在读取上次阅读位置")
                        readUnavailable -> EmptyMessage("小说记录读取失败", "本机保存的记录保留在原处。")
                        else -> EmptyMessage("还没有可续读的轻小说", "从书架打开一本书，读到的位置会出现在这里。",
                            "去书架") { onTab(NovelTab.SHELF) }
                    }
                } else positions.SaveableStateProvider(scene.visit) {
                    key(tab, scene.term, scene.sources, scene.view.filter) {
                        MotionRefreshBox(
                            enabled = !scene.readingShelf && browseActive && scene.state.pending.isEmpty() && scene.view.loaded > 0,
                            refreshing = browseActive && scene.state.refreshing, onRefresh = refresh, indicatorTop = 4.dp,
                            showRefreshingIndicator = false,
                            actionLabel = "刷新轻小说",
                        ) {
                            NovelBrowseResults(scene.view, names, scene.searching, !scene.searching && tab == NovelTab.POPULAR, columns,
                                returned = returned, headerOwnsFeed = headerOwnsFeed,
                                panelActive = browseActive, readingShelf = scene.readingShelf,
                                searchAnchor = anchor.takeIf { scene.searching && !editing },
                                onChooseEdition = { if (browseActive) chooseEdition(it) },
                                onOpen = { if (browseActive) openGroup(it) },
                                onResume = { book, point -> if (browseActive) resumeResult(book, point) },
                                onLoadMore = { if (browseActive) onLoadMore(it) }, onSources = { if (browseActive) openSources() },
                                onRefresh = onRefresh, selectedUnavailable = selectedUnavailable, onRetry = onRetry,
                                onEditQuery = ::editSearch, filtered = selectedSources.isNotEmpty(),
                                onClearFilter = { applyFilter(NovelBrowseFilter()) },
                                searchTerm = scene.term, latest = !scene.searching && tab == NovelTab.LATEST,
                                selectedResult = scene.selected.takeIf { scene.searching },
                                onResetSources = onResetSources, arrival = arrival,
                                picks = picks.orEmpty(), ranking = picks == null,
                                onTopic = { book, topic ->
                                    if (browseActive && hasShelves && !scene.readingShelf &&
                                        !searchActive && !filter.applied && topic in book.topics &&
                                        state.groups.getOrNull(state.groups.novelRowOf(book.key))?.firstOrNull() == book)
                                        applyFilter(NovelBrowseFilter(topic = topic))
                                },
                                onRecent = if (hasShelves && !scene.readingShelf && !resumeFrom?.positions.isNullOrEmpty())
                                    ({ if (browseActive) onReadingShelf(true) }) else null,
                                discoveryStage = tab == NovelTab.DISCOVER && !scene.searching && !scene.readingShelf &&
                                    !scene.view.filter.applied && scene.sources.isEmpty() &&
                                    (desktop || platformKind == PlatformKind.ANDROID),
                                focusRequest = resultFocusRequest.takeIf { browseActive && it != handledResultFocus } ?: 0,
                                onFocusHandled = { handledResultFocus = it },
                                returnFocus = returnFocus.takeIf { browseActive },
                                onReturnFocusHandled = finishReturn)
                        }
                    }
                }
            }
        }
        if (showSearchSlot) ExpandingSearchBar(
            expanded = editing, query = query, active = active && !blocked,
            externalTrigger = desktop && !navigationVisible,
            backdrop = backdrop, onExpandedChange = {
                if (it) {
                    focusInput = true
                    editing = true
                } else finishEditing()
            },
            onPresenceChange = { searchPresent = it }, onForegroundState = { searchForeground = it }, onQuery = onQuery,
            onSearch = { text -> submit(text) }, showEmptyResults = true, focusInputOnExpand = focusInput,
            modifier = Modifier.fillMaxSize().padding(top = 2.dp),
            focusRequest = editorFocus, placeholder = "搜索轻小说", collapsedLabel = "搜索轻小说",
        ) { resultsHeight, active ->
            if (resultsHeight <= 0.dp) return@ExpandingSearchBar
            val ready = active && editorReady
            val draftFocus = LocalDesktopSearchFocus.current
            // Opening a sheet from the input must not steal focus from a result
            // the user had reached by keyboard, or resurrect the phone's IME.
            val editorSources = {
                restoreEditor = desktop && draftFocus?.editing == true
                openSources()
            }
            val editorFilters = {
                restoreEditor = desktop && draftFocus?.editing == true
                openFilter()
            }
            val controlsHeight = maxOf(48.dp, 24.dp * scale + 16.dp)
            val short = resultsHeight < controlsHeight + 104.dp * scale
            val bodyHeight = if (short) resultsHeight else resultsHeight - controlsHeight
            Row(Modifier.fillMaxWidth().heightIn(max = resultsHeight).motionInputGate(ready)) {
                Column(Modifier.weight(1f)) {
                    if (!short) BoxWithConstraints(Modifier.fillMaxWidth().height(controlsHeight).padding(horizontal = 12.dp)) {
                        val inline = showingResults && view.filter.applied && maxWidth >= 296.dp * scale
                        val summaryWidth = minOf(330.dp * scale, maxWidth * .52f)
                        val statusRoom = maxWidth - if (inline) summaryWidth else 44.dp
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            NovelSourceStatus(editingSources, searchState, term, ready, editorSources, onRetry,
                                modifier = Modifier.weight(1f), trigger = editorSourceTrigger,
                                allowRetry = statusRoom >= 254.dp * scale)
                            if (inline) NovelFilterSummary(view, ready, editorFilters, { applyFilter(NovelBrowseFilter()) },
                                Modifier.width(summaryWidth).focusRequester(editorFilterTrigger), showIcon = true)
                            else if (showingResults) NovelFilterControl(view, ready, editorFilters,
                                modifier = Modifier.focusRequester(editorFilterTrigger))
                            else Spacer(Modifier.width(44.dp))
                        }
                    }
                    // Keep suggestions and the submit target mounted during debounce and
                    // initial network waits. The source row already reports real progress.
                    if (!showingResults || state.groups.isEmpty() && (state.pending.isNotEmpty() || state.grouping)) {
                        val suggestions = remember(searchPositions.discovery, searchHistory.recents, searchSources, term) {
                            searchHistory.suggest(term, searchSources, searchPositions.discovery)
                        }
                        key(term) {
                            Column(Modifier.fillMaxWidth()
                                .desktopSearchResultsGroup(ready &&
                                    (term.isNotEmpty() || searchHistory.recents.isNotEmpty() || suggestions.isNotEmpty()))
                                .heightIn(max = bodyHeight).verticalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 8.dp)) {
                                MediaSearchDraft(
                                    term = term, recents = searchHistory.recents, suggestions = suggestions,
                                    hint = "输入轻小说书名", discoverLabel = "从发现页找书", clearLabel = "清除轻小说搜索记录",
                                    active = ready, searching = searchActive,
                                    onSubmit = { value ->
                                        if (desktop) draftFocus?.field?.tryAttachedFocus()
                                        submit(value)
                                    }, onClear = { searchHistory.clear(); searchPositions.forget() },
                                    onRemove = { searchHistory.remove(it); searchPositions.forget(it) },
                                )
                            }
                        }
                    } else positions.SaveableStateProvider("search-editor") {
                        key(term, searchSources, searchFilter) {
                            Box(Modifier.heightIn(max = bodyHeight)) {
                                NovelBrowseResults(view, names, searching = true, ranked = false, columns = 1, returned = returned,
                                    onOpen = openGroup, onResume = resumeResult, onLoadMore = onLoadMore,
                                    onSources = editorSources, onChooseEdition = chooseEdition, searchAnchor = anchor,
                                    onRefresh = onRefresh, compact = true, selectedUnavailable = selectedUnavailable,
                                    onRetry = onRetry, onEditQuery = ::editSearch, filtered = searchSources.isNotEmpty(),
                                    onClearFilter = { applyFilter(NovelBrowseFilter()) },
                                    searchTerm = term, selectedResult = selectedBook, panelActive = ready,
                                    returnFocus = returnFocus.takeIf { ready },
                                    onReturnFocusHandled = finishReturn, onResetSources = onResetSources)
                            }
                        }
                    }
                }
                // Never consume a results row or show half a second button under the keyboard.
                if (short && resultsHeight < 88.dp) {
                    NovelShortSearchMenu(editorToolsTrigger, ready, editingSources.size, searchState, backdrop,
                        view.takeIf { showingResults }, editorSources, editorFilters, { applyFilter(NovelBrowseFilter()) })
                } else if (short) Column {
                    NovelSourceControl(editingSources, searchState, 44.dp, searchSources.isNotEmpty(),
                        Modifier.focusRequester(editorSourceTrigger), ready, editorSources)
                    if (showingResults) NovelFilterControl(view, ready, editorFilters,
                        modifier = Modifier.focusRequester(editorFilterTrigger))
                }
            }
        }
    }

    if (active && filterOpen) {
        NovelBrowseFilterSheet(state.groups, filter, backdrop, libraryReady && !readUnavailable,
            onApply = ::applyFilter, onDismiss = { filterOpen = false })
    } else if (active && sourcesOpen) {
        val searching = editing || searchActive
        NovelSourceSheet(
            if (searching) "搜索" else tab.label,
            if (searching) searchOptions else sourceOptions,
            if (searching) searchSources else selectedSources,
            if (searching) searchState else state, backdrop,
            if (searching) onApplySearchSources else onApplySources, onRetry, {
                restoreTrigger = null
                restoreEditor = false
                onSourceAccount()
            },
        ) { sourcesOpen = false }
    } else if (active && editionGroup != null && resumeFrom != null) {
        val primary = editionGroup.first()
        NovelBookSourceSheet(
            book = primary, sources = editionGroup, sourceLabel = { names[it] ?: it }, backdrop = backdrop,
            progress = resumeFrom.positions, inspect = resumeFrom.inspect,
            reviewOwner = request, requestedResume = request?.resume,
            notes = remember(editionGroup, resumeFrom.saved) {
                editionGroup.filter { resumeFrom.saved[it.key]?.sameReadingEdition(it) == true }
                    .associate { it.key to "已在书架" }
            },
            ownsSelection = { active && request != null && editionOwner === request && term == resultQuery.trim() },
            onDismiss = {
                editionOwner = null
                val key = novelResultKey(primary)
                if (searchActive) chosenSearchBook = key
                returnFocus = key
            },
            onSource = { choice -> rememberResult(primary, choice); onOpen(choice, editionGroup) },
            onResumeEdition = { point, _ -> rememberResult(primary, point.book); resumeFrom.resume(primary.key, point) },
        )
    }
}

/** A single fixed-size control for the space left above a landscape IME. */
@Composable
private fun NovelShortSearchMenu(
    trigger: FocusRequester, active: Boolean, sourceCount: Int, state: NovelBrowseState, backdrop: HazeState,
    view: NovelBrowseView?, onSources: () -> Unit, onFilters: () -> Unit, onClear: () -> Unit,
) {
    var expanded by remember(active) { mutableStateOf(false) }
    val failures = state.errors.keys.count { it !in state.pending }
    val label = "搜索来源与分类" + if (failures == 0) "" else "，$failures 个来源异常"
    Box(Modifier.focusRequester(trigger)) {
        MotionIconButton({ expanded = !expanded }, Modifier.size(44.dp).semantics {
            stateDescription = if (expanded) "已展开" else "已收起"
        }, enabled = active, tooltip = label) {
            Icon(Icons.Outlined.Tune, label, Modifier.size(19.dp), tint = when {
                failures > 0 -> MaterialTheme.colorScheme.error
                view?.filter?.applied == true -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurface
            })
        }
        NovelActionMenu(trigger, expanded, active, if (!expanded) emptyList() else buildList {
            val status = when {
                failures > 0 -> "$failures 个异常"
                state.pending.isNotEmpty() -> "正在查询"
                else -> "$sourceCount 站"
            }
            add(ActionMenuEntry("选择来源 · $status", onClick = onSources))
            if (view != null) {
                val caption = if (view.filter.applied) view.filter.summary else "已载入 ${view.loaded} 本"
                add(ActionMenuEntry("分类筛选 · $caption", enabled = view.filter.applied || view.loaded > 0,
                    onClick = onFilters))
                if (view.filter.applied) add(ActionMenuEntry("清空本机筛选", onClick = onClear))
            }
        }, onDismiss = { expanded = false }, backdrop = backdrop)
    }
}

/** Keep failures discoverable without placing source diagnostics above every book. */
@Composable
private fun NovelSourceControl(
    sources: List<NovelSourceOption>, state: NovelBrowseState, width: Dp, filtered: Boolean,
    modifier: Modifier, enabled: Boolean, onOpen: () -> Unit,
) {
    val waiting = sources.count { it.id in state.pending }
    val failures = sources.count { it.id !in state.pending && it.id in state.errors }
    val done = sources.size - waiting
    val status = when {
        sources.isEmpty() -> "选择来源"
        waiting > 0 -> "已查询 $done/${sources.size}"
        failures == sources.size -> "来源暂不可用"
        failures > 0 -> "$failures 个来源异常"
        sources.size == 1 -> sources.first().label
        else -> "${sources.size} 个来源"
    }
    val scope = when {
        !filtered -> null
        sources.isEmpty() -> "来源不可用"
        sources.size == 1 -> sources.first().label
        else -> "已选 ${sources.size} 站"
    }
    val description = listOfNotNull("选择轻小说来源", scope?.takeUnless { it == status }, status,
        "查看失败来源并重试".takeIf { failures > 0 }).joinToString("，")
    val colors = MaterialTheme.colorScheme
    val tint = if (filtered) colors.primary else colors.onSurface
    val interaction = remember { MutableInteractionSource() }
    Row(modifier.heightIn(min = 44.dp).width(width)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, enabled = enabled, onClick = onOpen)
        .motionPress(interaction, enabled = enabled).semantics { contentDescription = description }
        .padding(horizontal = if (width == 88.dp) 4.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (width == 88.dp) 4.dp else 6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (waiting > 0) MotionBusyIndicator(progress = { done.toFloat() / sources.size }, modifier = Modifier.size(17.dp),
                color = colors.primary, trackColor = colors.onSurface.copy(alpha = .14f), strokeWidth = 1.6.dp)
            else Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp), tint = tint)
            if (failures > 0) Icon(Icons.Outlined.ErrorOutline, null,
                Modifier.align(Alignment.TopEnd).size(12.dp).background(colors.surface, RoundedCornerShape(50)), tint = colors.error)
        }
        if (width > 44.dp) Text(scope ?: status, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.labelMedium,
            color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One control discloses the real source names. A failed site can retry while the others finish. */
@Composable
private fun NovelSourceStatus(
    sources: List<NovelSourceOption>,
    state: NovelBrowseState,
    term: String,
    active: Boolean,
    onOpen: () -> Unit,
    onRetry: (String) -> Unit,
    modifier: Modifier,
    trigger: FocusRequester,
    allowRetry: Boolean,
) {
    val waiting = sources.count { it.id in state.pending }
    val failed = sources.filter { it.id !in state.pending && it.id in state.errors }
    val completed = sources.size - waiting
    val busy = waiting > 0 || state.grouping
    val spinner = rememberDelayedBusy(busy)
    val receipt = rememberSearchReceipt(term to sources,
        if (busy) null else state.groups.size to failed.size, active && term.isNotBlank())
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val progress = animateFloatAsState(completed.toFloat() / sources.size.coerceAtLeast(1),
        if (LocalMotionEnabled.current) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
        label = "novel-source-progress")
    val status = when {
        sources.isEmpty() -> "选择可用来源"
        state.grouping && waiting == 0 -> "正在整理结果"
        waiting > 0 && waiting == state.supplemental.size -> "分词查询中 · $completed/${sources.size}"
        waiting > 0 && state.slow.isNotEmpty() -> "仍在查询 · $completed/${sources.size}"
        waiting > 0 -> "已查询 $completed/${sources.size}"
        failed.size == sources.size -> "来源暂不可用"
        failed.isNotEmpty() -> "${failed.size} 个来源异常"
        sources.size == 1 -> sources.first().label
        else -> "${sources.size} 个来源"
    }
    val matches = when {
        !allowRetry && failed.isNotEmpty() && busy -> "${failed.size} 个来源异常 · $status"
        !allowRetry && failed.isNotEmpty() -> status + if (state.groups.isEmpty()) "" else " · ${state.groups.size} 本"
        state.groups.isEmpty() -> status
        state.partialTerms.isNotEmpty() -> "${state.groups.size} 本 · 含分词匹配 · $status"
        else -> "${state.groups.size} 本 · $status"
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 44.dp).focusRequester(trigger).searchReceipt(receipt).clickable(
            interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "查看和选择小说来源", enabled = active, onClick = onOpen)
            .motionPress(interaction, enabled = active, pressedScale = .985f),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MotionSwap(spinner) { spinning ->
                if (spinning) MotionBusyIndicator(progress = { progress.value }, modifier = Modifier.size(16.dp),
                    color = colors.primary, trackColor = colors.onSurface.copy(alpha = .14f), strokeWidth = 1.6.dp)
                else Icon(Icons.Outlined.Tune, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
            Text(matches, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = if (!allowRetry && failed.isNotEmpty()) colors.error
                    else colors.onSurfaceVariant)
        }
        if (failed.isNotEmpty() && allowRetry) {
            val retryable = failed.filter { state.errors[it.id]?.automatic == true }
            val label = when {
                failed.all { state.errors[it.id]?.account == true } -> "检查来源账号"
                retryable.isEmpty() -> "查看来源"
                retryable.size == 1 -> "${retryable.first().label} · 重试"
                else -> "重试 ${retryable.size} 个来源"
            }
            MotionTextButton({ if (retryable.isEmpty()) onOpen() else retryable.forEach { onRetry(it.id) } },
                enabled = active,
                modifier = Modifier.widthIn(max = 126.dp),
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

private fun novelGridInset(width: Dp, columns: Int, scale: Float): Dp {
    val rowLimit = 240.dp * scale * columns + novelGridGap(width) * (columns - 1)
    return maxOf(novelGridPadding(width), (width - rowLimit) / 2)
}

private fun novelGridColumns(width: Dp, layout: Int, scale: Float): Int {
    val gap = novelGridGap(width)
    val padding = novelGridPadding(width)
    if (layout == 0) return MangaLayout.automaticDesktopColumns(width, scale, gap, padding)
    val minimum = when {
        platformKind == PlatformKind.DESKTOP -> 156.dp
        layout >= 4 -> 68.dp
        else -> 88.dp
    }
    return MangaLayout.columns(width, layout, minimum * scale, gap, padding)
}

private const val StageKey = "novel-discover-artwork"

// Saved inside a single catalogue visit; never hold a book, a requester or a
// composition while the reader is open.
private class NovelReturnPosition(var edition: String = "", var top: Int = 0, var keyboard: Boolean = false) {
    fun capture(grid: LazyGridState, id: String, withKeyboard: Boolean, itemKey: String = id) {
        edition = id
        top = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == itemKey }?.offset?.y ?: 0
        keyboard = withKeyboard
    }

    companion object {
        val saver = listSaver<NovelReturnPosition, Any>(
            save = { listOf(it.edition, it.top, it.keyboard) },
            restore = { NovelReturnPosition(it[0] as String, it[1] as Int, it[2] as Boolean) },
        )
    }
}

private data class NovelResultRow(val index: Int, val key: String)

private fun List<List<NovelBook>>.editionOptions(key: NovelBookKey) =
    getOrNull(novelRowOf(key))?.takeIf { it.size > 1 && it.first().key == key }

/** A late source may move an edition under a different title card. Resolve by its
 * length-prefixed native identity. Never fall back to a title or an old row number. */
private fun List<List<NovelBook>>.locateEdition(edition: String?): NovelResultRow? {
    if (edition == null) return null
    val separator = edition.indexOf(':')
    if (separator <= 0) return null
    val size = edition.substring(0, separator).toIntOrNull() ?: return null
    val start = separator + 1
    if (size !in 1 until (edition.length - start)) return null
    val source = edition.substring(start, start + size)
    val id = edition.substring(start + size)
    val index = novelRowOf(NovelBookKey(source, id))
    return if (index < 0) null else NovelResultRow(index, novelResultKey(this[index].first()))
}

/** An active reader gesture owns the viewport even if the requested site replies much later. */
@Composable
private fun RestoreNovelPosition(
    grid: LazyGridState, saved: NovelReturnPosition, edition: String?, itemKey: String?,
    itemIndex: Int, waiting: Boolean, focused: Boolean, onHandled: () -> Unit,
    anchorOffset: Int? = null, interrupted: () -> Boolean = { false }, onKeyboard: () -> Boolean,
) {
    if (edition == null) return
    val finish by rememberUpdatedState(onHandled)
    val requestKeyboard by rememberUpdatedState(onKeyboard)
    val stop by rememberUpdatedState(interrupted)
    val minimumVisible = with(LocalDensity.current) { 44.dp.roundToPx() }
    var userMoved by remember(grid, edition) { mutableStateOf(false) }
    LaunchedEffect(grid, edition) {
        snapshotFlow { grid.isScrollInProgress || stop() }.first { it }
        userMoved = true
        finish()
    }
    LaunchedEffect(grid, edition, itemKey, itemIndex, waiting, focused, anchorOffset) {
        if (!focused || itemIndex < 0 && waiting) return@LaunchedEffect
        if (itemIndex < 0 || itemKey == null) {
            finish()
            return@LaunchedEffect
        }
        withFrameNanos {}
        if (userMoved || grid.isScrollInProgress || stop()) return@LaunchedEffect
        val viewport = grid.layoutInfo
        val visible = viewport.visibleItemsInfo.firstOrNull { it.key == itemKey }?.let { item ->
            val start = maxOf(item.offset.y, viewport.viewportStartOffset)
            val end = minOf(item.offset.y + item.size.height, viewport.viewportEndOffset)
            end - start >= minOf(item.size.height, minimumVisible)
        } == true
        if (anchorOffset != null) {
            if (grid.firstVisibleItemIndex != itemIndex || grid.firstVisibleItemScrollOffset != anchorOffset)
                grid.requestScrollToItem(itemIndex, anchorOffset)
        } else if (!visible) {
            val top = saved.top.takeIf {
                saved.edition == edition && it <= viewport.viewportEndOffset - minimumVisible &&
                    it >= viewport.viewportStartOffset
            } ?: 0
            grid.requestScrollToItem(itemIndex, -top)
        }
        // A paired grid may need a new measure after a resize. Wait for this
        // item's actual placement and retry only a failed keyboard handoff.
        withFrameNanos {}
        if (userMoved || grid.isScrollInProgress || stop()) return@LaunchedEffect
        if (grid.layoutInfo.visibleItemsInfo.none { it.key == itemKey }) {
            // A saved pixel offset may exceed the entire item in a more compact layout.
            grid.requestScrollToItem(itemIndex)
            withFrameNanos {}
        }
        if (anchorOffset == null && saved.edition == edition && saved.keyboard) {
            for (attempt in 0..2) {
                withFrameNanos {}
                if (userMoved || grid.isScrollInProgress || stop()) break
                if (grid.layoutInfo.visibleItemsInfo.any { it.key == itemKey } &&
                    runCatching { requestKeyboard() }.getOrDefault(false)) break
            }
        }
        finish()
    }
}

@Composable
private fun rememberNovelFeedDetail(
    state: NovelBrowseState, names: Map<String, String>, ranked: Boolean,
): String? = remember(state.sourceCounts, state.groups.size, ranked, names) {
    val count = state.groups.size
    val sources = state.sourceCounts.filterValues { it > 0 }.keys
    when {
        count == 0 -> null
        ranked && sources.size > 1 -> "${sources.size} 站汇集 · $count 本"
        ranked && sources.size == 1 -> "${names[sources.first()] ?: sources.first()} · $count 本"
        else -> "$count 本"
    }
}

@Composable
private fun NovelBrowseResults(
    view: NovelBrowseView,
    names: Map<String, String>,
    searching: Boolean,
    ranked: Boolean,
    columns: Int,
    returned: NovelReturnPosition,
    onOpen: (List<NovelBook>) -> Unit,
    onResume: (NovelBook, NovelCheckpoint) -> Unit,
    onLoadMore: (manual: Boolean) -> Unit,
    onSources: () -> Unit,
    onRefresh: () -> Unit,
    onRetry: (String) -> Unit,
    onEditQuery: () -> Unit,
    filtered: Boolean,
    onClearFilter: () -> Unit,
    compact: Boolean = false,
    panelActive: Boolean,
    searchTerm: String = "",
    onChooseEdition: (NovelBook) -> Unit = {},
    searchAnchor: NovelSearchAnchor? = null,
    latest: Boolean = false,
    headerOwnsFeed: Boolean = false,
    selectedResult: String? = null,
    focusRequest: Int = 0,
    onFocusHandled: (Int) -> Unit = {},
    selectedUnavailable: Boolean = false,
    onResetSources: () -> Unit = onSources,
    discoveryStage: Boolean = false,
    picks: List<NovelPick> = emptyList(),
    ranking: Boolean = false,
    onTopic: (NovelBook, String) -> Unit = { _, _ -> },
    onRecent: (() -> Unit)? = null,
    readingShelf: Boolean = false,
    arrival: State<Float>? = null,
    returnFocus: String? = null,
    onReturnFocusHandled: () -> Unit = {},
) {
    val state = view.state
    val groups = state.groups
    val reading = LocalNovelBrowseReading.current
    val positions = reading?.positions.orEmpty()
    val eligibility = view.filter.eligible(reading)
    val requestedName = remember(view.filter, searchTerm) {
        if (view.filter.title.isNotBlank()) view.filter.nameKey else novelComparisonText(searchTerm)
    }
    // Replace the first personal row in place. Recommendations never inject an unrelated private title.
    val leadSpan: (LazyGridItemSpanScope.(Int, List<NovelBook>) -> GridItemSpan)? =
        if (readingShelf) ({ index, _ -> GridItemSpan(if (index == 0) maxLineSpan else 1) }) else null
    val waiting = state.pending.isNotEmpty() || state.grouping
    val initialLoad = groups.isEmpty() && waiting
    val pageFailures = state.errors.filter { (id, error) -> error.page > 0 && id !in state.pending }
    val showPageAction = !initialLoad && (state.hasMore || state.pending.isNotEmpty() || pageFailures.isNotEmpty())
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val keyboardInput = rememberKeyboardNavigation()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    // Placeholder rows must never clamp either saved viewport during a cold load or a hidden visit.
    val savedList = rememberLazyGridState()
    val savedGrid = rememberLazyGridState()
    val publicSelection = rememberSaveable { mutableStateOf<String?>(null) }
    val privateSelection = rememberSaveable { mutableStateOf<String?>(null) }
    var staged by rememberSaveable { mutableStateOf(false) }
    var personalStage by rememberSaveable { mutableStateOf(false) }
    if (view.checking) {
        QuietLoading("正在筛选已载入作品")
        return
    }
    if (view.loaded > 0 && groups.isEmpty() && view.filter.applied) {
        LaunchedEffect(returnFocus, waiting) { if (returnFocus != null && !waiting) onReturnFocusHandled() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            val title = if (view.recordsUnavailable) "无法读取本机记录" else "已载入的作品中没有匹配项"
            val detail = when {
                view.recordsUnavailable -> "可清空阅读状态，继续使用其他条件。"
                state.hasMore -> "继续加载下一页，或清空筛选查看已载入的 ${view.loaded} 本。"
                state.pending.isNotEmpty() -> "还有来源正在加载，返回的作品会自动参与筛选。"
                else -> "调整筛选条件，或清空筛选查看全部 ${view.loaded} 本。"
            }
            CatalogueState(title, detail, Modifier.widthIn(max = 620.dp).padding(horizontal = 10.dp)) {
                MotionTextButton(onClearFilter, enabled = panelActive) { Text("清空本机筛选") }
                if (state.errors.isNotEmpty()) MotionTextButton(onSources, enabled = panelActive) { Text("查看来源") }
            }
            NovelPageAction(state, pageFailures, names, panelActive, onRetry, onSources,
                localFilter = true) { onLoadMore(true) }
        }
        return
    }
    if (groups.isEmpty() && !initialLoad) {
        LaunchedEffect(returnFocus) { if (returnFocus != null) onReturnFocusHandled() }
        val failed = state.errors
        val retryable = failed.filterValues { it.automatic }.keys
        val returned = state.sourceCounts.keys.count { it !in failed }
        val title = when {
            selectedUnavailable -> if (searching) "所选来源不支持搜索" else "所选来源没有这个栏目"
            failed.isNotEmpty() && returned == 0 -> "来源暂不可用"
            failed.isNotEmpty() && searching -> "已返回的来源里没有匹配"
            searching -> "没有找到匹配的轻小说"
            else -> "暂无可显示的轻小说"
        }
        val detail = when {
            selectedUnavailable -> "重置后会查询支持当前操作的所有来源。"
            failed.size == 1 -> failed.entries.first().let { (id, error) ->
                "${names[id] ?: id} · ${error.message}"
            }
            failed.isNotEmpty() -> "已返回 $returned 个来源，${failed.size} 个来源未完成。"
            searching -> "试试缩短关键词，或使用作品的其他译名。"
            else -> "可刷新，或选择支持此栏目的来源。"
        }
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            CatalogueState(title, detail, Modifier.widthIn(max = 620.dp).padding(horizontal = 10.dp)) {
                RecoveryHint(panelActive && !selectedUnavailable && failed.values.any { it.network }, Modifier.fillMaxWidth())
                if (retryable.isNotEmpty()) MotionTextButton({ retryable.forEach(onRetry) }, enabled = panelActive) {
                    Text(if (retryable.size == 1) "重试${names[retryable.first()] ?: "此来源"}" else "重试 ${retryable.size} 个失败来源")
                }
                if (selectedUnavailable || filtered) MotionTextButton(onResetSources, enabled = panelActive) {
                    Text(if (selectedUnavailable) "重置来源" else if (searching) "搜索全部来源" else "查看全部来源")
                }
                if (searching) MotionTextButton(onEditQuery, enabled = panelActive) { Text("修改关键词") }
                else if (failed.isEmpty() && !selectedUnavailable) MotionTextButton(onRefresh, enabled = panelActive) { Text("刷新") }
                if (!selectedUnavailable && failed.isNotEmpty()) MotionTextButton(onSources, enabled = panelActive) {
                    Text("查看来源")
                }
                if (onRecent != null) MotionTextButton(onRecent, enabled = panelActive) { Text("继续阅读") }
            }
        }
        return
    }
    if (searching || ranked || columns == 1) {
        val list = if (initialLoad) remember { LazyGridState() } else savedList
        val covers = remember(list) { NovelCoverWindow(list) }
        val phoneSearch = searching && platformKind == PlatformKind.ANDROID
        val heading = when {
            searching || readingShelf || headerOwnsFeed -> null
            ranked -> "人气榜"
            latest -> "最近更新"
            else -> null
        }
        val leading = if (heading == null) 0 else 1
        val searchFocus = if (compact && (desktop || phoneSearch) && panelActive) LocalDesktopSearchFocus.current else null
        var pendingAnchor by remember(list, panelActive, searchAnchor) {
            mutableStateOf(searchAnchor?.key?.takeIf { searching && panelActive && !initialLoad && returnFocus == null })
        }
        val target = returnFocus ?: pendingAnchor
        val resolved = remember(groups, target) { groups.locateEdition(target) }
        val selected = if (selectedResult == target) resolved?.key else
            remember(groups, selectedResult) { groups.locateEdition(selectedResult)?.key }
        if (searching) {
            // Follow newly inserted exact hits until a user scroll or a return target owns the list.
            var followStart by rememberSaveable {
                mutableStateOf(target == null && savedList.firstVisibleItemIndex == 0 && savedList.firstVisibleItemScrollOffset == 0)
            }
            LaunchedEffect(list) {
                snapshotFlow { list.isScrollInProgress }.collect { if (it) followStart = false }
            }
            if (panelActive && !initialLoad && searchAnchor != null) DisposableEffect(list, searchAnchor) {
                onDispose {
                    val index = list.firstVisibleItemIndex
                    val first = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                    if (pendingAnchor == null) (first?.key as? String)?.let {
                        searchAnchor.key = it
                        searchAnchor.offset = list.firstVisibleItemScrollOffset
                    }
                }
            }
            LaunchedEffect(groups.firstOrNull()?.firstOrNull()?.key, followStart, target, panelActive) {
                if (target != null) followStart = false
                else if (panelActive && followStart && !list.isScrollInProgress && groups.isNotEmpty())
                    list.requestScrollToItem(0)
            }
        }
        NovelLoadNearEnd(groups.size, state.canLoadOnScroll && panelActive && target == null, { onLoadMore(false) }, { list.isScrollInProgress }) {
            (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) - leading
        }
        val rowTargets = remember(list) { mutableMapOf<String, FocusRequester>() }
        fun stopRestoring() {
            pendingAnchor = null
            onReturnFocusHandled()
        }
        RestoreNovelPosition(list, returned, target, resolved?.key, resolved?.let { it.index + leading } ?: -1,
            waiting, windowFocused, ::stopRestoring,
            anchorOffset = if (returnFocus == null) searchAnchor?.offset else null,
            interrupted = { returnFocus != null && searchFocus?.editing == true }) {
            !keyboardInput() || resolved != null && rowTargets[resolved.key]?.tryAttachedFocus() == true
        }
        val chosen by rememberUpdatedState(selected)
        val cancelRestore by rememberUpdatedState(::stopRestoring)
        fun focusVisible(): Boolean {
            cancelRestore()
            val layout = list.layoutInfo
            val visible = layout.visibleItemsInfo
            val target = chosen?.takeIf { id -> visible.any { it.key == id } }?.let(rowTargets::get)
                ?: visible.firstNotNullOfOrNull { item ->
                    if (item.offset.y >= layout.viewportStartOffset && item.offset.y + item.size.height <= layout.viewportEndOffset)
                        (item.key as? String)?.let(rowTargets::get) else null
                } ?: visible.firstNotNullOfOrNull { (it.key as? String)?.let(rowTargets::get) }
            return target?.tryAttachedFocus() == true
        }
        if (searchFocus != null && groups.isNotEmpty()) DisposableEffect(searchFocus, list) {
            val enter: () -> Boolean = ::focusVisible
            searchFocus.results = enter
            onDispose { if (searchFocus.results === enter) searchFocus.results = null }
        }
        LaunchedEffect(focusRequest, windowFocused, panelActive) {
            if (focusRequest > 0 && desktop && !compact && panelActive && windowFocused) {
                for (attempt in 0..2) {
                    withFrameNanos {}
                    if (list.isScrollInProgress || focusVisible()) break
                }
                onFocusHandled(focusRequest)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val paired = if (searching) mediaSearchFitsTwoColumns(maxWidth, maxHeight, scale)
                else (ranked || readingShelf) && groups.size > 1 && maxWidth >= 860.dp * scale
            val roomy = !compact && !paired && maxWidth >= 660.dp * scale
            val gutter = when {
                compact -> 12.dp
                paired && searching -> novelGridPadding(maxWidth)
                paired -> maxOf(MangaLayout.sidePadding(maxWidth), (maxWidth - MangaLayout.BrowseWidth) / 2)
                else -> maxOf(MangaLayout.sidePadding(maxWidth), (maxWidth - MangaLayout.DetailWidth) / 2)
            }
            val contentWidth = if (paired) (maxWidth - gutter * 2 - 16.dp).coerceAtLeast(0.dp) / 2
                else (maxWidth - gutter * 2).coerceAtLeast(0.dp)
            // The popular feed is aggregated in catalogue order, not a shared
            // numeric ranking. This only selects the manga-style desktop columns.
            val indexed = desktop && !compact && !paired && contentWidth >= 704.dp * scale
            val coverWidth = when {
                phoneSearch -> 54.dp
                roomy -> 84.dp
                paired -> 72.dp
                (ranked || latest) && contentWidth >= 88.dp + 152.dp * scale -> 72.dp
                compact || maxWidth < 310.dp -> 52.dp
                else -> 64.dp
            }
            val stackActions = contentWidth < 244.dp * scale
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (paired) 2 else 1),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                state = list, userScrollEnabled = panelActive,
                modifier = if (desktop || searchFocus != null) Modifier.desktopSearchPaneKey(searchFocus?.field?.let { field ->
                    { field.tryAttachedFocus() }
                }).focusGroup() else Modifier,
                contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(if (phoneSearch) 2.dp else if (roomy) 14.dp else 8.dp),
            ) {
                if (heading != null) item(key = "novel-heading", span = { GridItemSpan(maxLineSpan) }) {
                    DiscoveryHeading(heading,
                        detail = rememberNovelFeedDetail(state, names, ranked && !view.filter.applied))
                }
                if (initialLoad) item(span = { GridItemSpan(maxLineSpan) }) { QuietLoading("正在查询小说来源") }
                gridItemsIndexed(groups, key = { _, group -> novelResultKey(group.first()) }, span = leadSpan,
                    contentType = { index, _ -> if (readingShelf && index == 0) "novel-resume" else "novel-result" }) { index, group ->
                    val book = group.first()
                    val loadCover = panelActive && covers.includes(index + leading)
                    val evidence = remember(group, requestedName, view.filter, eligibility, names, state.partialTerms) {
                        group.matchReason(requestedName, view.filter, eligibility, names, state.partialTerms)
                    }
                    val reason = evidence ?: picks.firstOrNull { it.index == index }?.reason
                    val rowKey = novelResultKey(book)
                    fun retain() = returned.capture(list, rowKey, keyboardInput())
                    val choose: (() -> Unit)? = if (group.size > 1) ({
                        retain()
                        onChooseEdition(book)
                    }) else null
                    val resume = group.resumePoint(positions)
                    val alternate = resume.versionLabel(group, names)
                    val open = {
                        retain()
                        onOpen(group)
                    }
                    val launch: (NovelCheckpoint) -> Unit = { point ->
                        retain()
                        onResume(book, point)
                    }
                    val resumeRow: () -> Unit = { if (resume != null) launch(resume) }
                    val interaction = remember { MutableInteractionSource() }
                    val focused = if (desktop || phoneSearch) interaction.collectIsFocusedAsState().value else false
                    val targetModifier = if (desktop || searchFocus != null || (!compact && resolved?.key == rowKey)) {
                        val target = remember(rowKey) { FocusRequester() }
                        DisposableEffect(rowKey, target) {
                            rowTargets[rowKey] = target
                            onDispose { if (rowTargets[rowKey] === target) rowTargets.remove(rowKey) }
                        }
                        Modifier.focusRequester(target)
                    } else Modifier
                    if (readingShelf && index == 0 && resume != null && resume.book.key == book.key) {
                        NovelResumeSpotlight(book, resume, names[book.sourceId] ?: book.sourceId,
                            panelActive, open, launch, targetModifier.sceneArrival(arrival, 2), loadCover = loadCover)
                        return@gridItemsIndexed
                    }
                    val hovered = if (desktop) interaction.collectIsHoveredAsState().value else false
                    val bounds = Modifier.fillMaxWidth().heightIn(min = 72.dp).then(targetModifier)
                            .then(if (selected == rowKey) Modifier.semantics { stateDescription = "上次选择" } else Modifier)
                            .sceneArrival(if (index < 7) arrival else null, 3 + index / 2)
                            .background(when {
                                focused -> colors.primary.copy(alpha = .10f)
                                selected == rowKey -> colors.primary.copy(alpha = .07f)
                                hovered -> colors.onSurface.copy(alpha = .05f)
                                else -> Color.Transparent
                            }, RoundedCornerShape(8.dp))
                    val details = resume != null || !readingShelf && book.latest.isNotBlank() || latest && book.updated.isNotBlank()
                    val change = choose?.let {
                        ActionMenuEntry("选择版本 · ${group.size}", icon = Icons.Outlined.ExpandMore, onClick = it)
                    }
                    val save = reading?.saveAction(book, names[book.sourceId] ?: book.sourceId)
                    NovelBookCommands(book, panelActive, false, open, resume, alternate, launch, change, save) { manage, more ->
                        val row = bounds.novelWorkClick(interaction, panelActive, "查看《${book.title}》目录", open, manage)
                            .padding(vertical = 4.dp)
                        val cover: @Composable () -> Unit = {
                            NovelCover(book, Modifier.size(coverWidth, coverWidth * 1.5f).mangaCoverCard(8.dp, 4.dp),
                                miniature = !roomy, canRetry = panelActive && roomy, load = loadCover)
                        }
                        val actions: @Composable () -> Unit = {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    NovelBrowseActions(group, names, resume, stack = stackActions || indexed,
                                        ranked = ranked, choose = choose, onResume = resumeRow)
                                }
                                more()
                            }
                        }
                        if (indexed) {
                            Row(row, horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                cover()
                                Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    NovelRowIdentity(book, roomy, resume, searchTerm, ranked, reason)
                                }
                                if (details) NovelChapterDetails(book, resume, Modifier.weight(1f), latest = latest,
                                    readingShelf = readingShelf, alternate = alternate)
                                Box(Modifier.width(174.dp * scale)) { actions() }
                            }
                        } else if (phoneSearch) {
                            CompactGlobalSearchRow(row, cover = cover, sources = actions,
                                continuation = false, trailing = null, identity = {
                                    Text(searchMatchText(book.title, searchTerm, colors.primary),
                                        style = browseTitleStyle(16.sp, 21.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val note = if (resume != null) listOfNotNull(alternate, "读至", resume.browseLocation()).joinToString(" · ")
                                        else book.author.ifBlank { book.latest }
                                    if (note.isNotBlank()) Text(searchMatchText(note, searchTerm, colors.primary),
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                })
                        } else CompactSearchWorkLayout(
                            modifier = row, cover = cover,
                            identity = { NovelRowIdentity(book, roomy, resume, searchTerm, ranked, reason) },
                            details = { if (details) NovelChapterDetails(book, resume,
                                latest = latest, readingShelf = readingShelf, alternate = alternate) },
                            actions = actions, hasContinuation = resume != null, manyActions = group.size > 2,
                        )
                    }
                }
                if (showPageAction) item(span = { GridItemSpan(maxLineSpan) }) {
                    NovelPageAction(state, pageFailures, names, panelActive, onRetry, onSources, view.filter.applied) { onLoadMore(true) }
                }
            }
            if (desktop && (!compact || panelActive)) Box(Modifier.matchParentSize()) {
                DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
            }
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = novelGridGap(maxWidth)
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val padding = novelGridInset(maxWidth, columns, scale)
        val contentWidth = maxWidth - padding * 2
        val tightCaption = (contentWidth - gap * (columns - 1)) / columns < 132.dp * scale
        val frame = discoveryFrame(contentWidth, maxHeight, scale)
        val narrowPoster = frame.compact && contentWidth < 384.dp * scale
        val capacity = minOf(if (narrowPoster) 3 else 4,
            (groups.size - columns).coerceAtLeast(1))
        val atStart by remember(savedGrid) {
            derivedStateOf {
                savedGrid.firstVisibleItemIndex == 0 && savedGrid.firstVisibleItemScrollOffset == 0 &&
                    !savedGrid.isScrollInProgress
            }
        }
        // Do not pull a row into a new stage underneath a user who has already
        // scrolled the first short response. Commit the stage when they return.
        val canFeature = discoveryStage && (staged || atStart) &&
            groups.size > columns && contentWidth >= maxOf(222.dp + 44.dp * scale, 200.dp * scale) &&
            maxHeight >= maxOf(352.dp, 304.dp * scale) && (frame.sideIndex || contentWidth < 944.dp * scale)
        val personal = canFeature && picks.isNotEmpty() && (personalStage || atStart)
        var selectedKey by (if (personal) privateSelection else publicSelection)
        // Re-read the actual candidates after a preference change. Never reuse
        // a private ordering as the fallback for the source's public directory.
        val featured = remember(groups, canFeature, personal, picks) {
            when {
                !canFeature -> emptyList()
                personal -> picks.map { it.index }
                else -> novelStageCandidates(groups)
            }
        }
        val stageIds = remember(groups, featured) { featured.map { novelResultKey(groups[it].first()) } }
        // Balance batches so the last page keeps direct neighbours and the
        // wide-screen index. A selected edition, not a page number, owns focus.
        val pages = (featured.size + capacity - 1) / capacity
        val selectedRank = selectedKey?.let(stageIds::indexOf) ?: -1
        val page = if (selectedRank < 0) 0 else ((selectedRank + 1) * pages - 1) / featured.size
        val stageIndices = remember(featured, pages, page) {
            if (pages == 0) emptyList()
            else featured.subList(page * featured.size / pages, (page + 1) * featured.size / pages)
        }
        val reasons = remember(groups, picks, personal) {
            if (personal) picks.associate { groups[it.index].first().key to it.reason } else emptyMap()
        }
        val showStage = stageIndices.isNotEmpty()
        if (showStage && (!staged || personal && !personalStage)) SideEffect {
            staged = true
            if (personal) personalStage = true
        }
        val stageGroups = remember(groups, stageIndices) { stageIndices.map { groups[it] } }
        val wall = remember(groups, stageIndices) { groups.withoutPosters(stageIndices) }
        val heading = when {
            latest && !headerOwnsFeed -> "最近更新"
            showStage -> "书源目录"
            else -> null
        }
        val leading = (if (showStage) 1 else 0) + (if (heading != null) 1 else 0)
        val stageFocus = remember { FocusRequester() }
        val liveStage by rememberUpdatedState(stageGroups)
        val grid = if (initialLoad) remember { LazyGridState() } else savedGrid
        val covers = remember(grid) { NovelCoverWindow(grid) }
        val stageInView by remember(grid) {
            derivedStateOf { grid.layoutInfo.visibleItemsInfo.any { it.key == StageKey } }
        }
        val gridTargets = remember(grid) { mutableMapOf<String, FocusRequester>() }
        val targetRow = remember(groups, returnFocus) { groups.locateEdition(returnFocus) }
        val destination = targetRow?.key
        val onStage = targetRow != null && targetRow.index in stageIndices
        if (!ranking && onStage && selectedKey != destination) SideEffect { selectedKey = destination }
        val index = when {
            targetRow == null || ranking -> -1
            onStage -> 0
            else -> targetRow.index - stageIndices.count { it < targetRow.index } + leading
        }
        RestoreNovelPosition(grid, returned, returnFocus, if (onStage) StageKey else destination, index,
            waiting || ranking, windowFocused, onReturnFocusHandled) {
            if (!keyboardInput()) true
            else if (onStage) stageFocus.tryAttachedFocus()
            else destination != null && gridTargets[destination]?.tryAttachedFocus() == true
        }
        NovelLoadNearEnd(wall.size, state.canLoadOnScroll && panelActive && returnFocus == null, { onLoadMore(false) }, { grid.isScrollInProgress }) {
            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            (last - leading).coerceAtLeast(-1)
        }
        val afterCard = when {
            desktop -> 18.dp
            columns >= 4 -> 10.dp
            else -> 12.dp
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), state = grid, userScrollEnabled = panelActive,
            contentPadding = PaddingValues(horizontal = padding, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            if (showStage) item(key = StageKey, span = { GridItemSpan(maxLineSpan) }) {
                fun rememberStage(id: String) {
                    onReturnFocusHandled()
                    selectedKey = id
                }
                NovelDiscoverArtwork(stageGroups, frame, narrowPoster, names, positions, arrival,
                    stageFocus, selectedKey, active = panelActive && !ranking, visible = stageInView, reasons = reasons,
                    page = page, pages = pages, onTopic = { book, topic ->
                        if (panelActive && liveStage.any { it.first() == book }) onTopic(book, topic)
                    },
                    onPage = { direction ->
                        if (panelActive && pages > 1 && !grid.isScrollInProgress) {
                            val next = (page + pages + direction) % pages
                            val nextIndex = if (direction < 0) (next + 1) * stageIds.size / pages - 1
                                else next * stageIds.size / pages
                            rememberStage(stageIds[nextIndex])
                        }
                    }, onSelect = ::rememberStage,
                    onChooseEdition = { book ->
                        val id = novelResultKey(book)
                        rememberStage(id)
                        returned.capture(grid, id, keyboardInput(), StageKey)
                        onChooseEdition(book)
                    }, onResume = { book, point ->
                        val id = novelResultKey(book)
                        rememberStage(id)
                        returned.capture(grid, id, keyboardInput(), StageKey)
                        onResume(book, point)
                    }, onOpen = { selected ->
                        liveStage.firstOrNull { novelResultKey(it.first()) == selected }?.let {
                            rememberStage(selected)
                            returned.capture(grid, selected, keyboardInput(), StageKey)
                            onOpen(it)
                        }
                    })
            }
            if (heading != null) item(key = "novel-heading", span = { GridItemSpan(maxLineSpan) }) {
                DiscoveryHeading(heading, Modifier.padding(top = if (showStage) 6.dp else 0.dp, bottom = 6.dp),
                    detail = if (wall.isEmpty()) null else "${wall.size} 本")
            }
            if (initialLoad) items(columns * 3) { index ->
                Box(Modifier.padding(bottom = afterCard).sceneArrival(arrival, 3 + index / columns, 8.dp)) {
                    DiscoveryCoverPlaceholder(columns > 3, showMetrics = false, showSource = true, showChapter = true,
                        desktopCatalogue = desktop)
                }
            }
            gridItemsIndexed(wall, key = { _, group -> novelResultKey(group.first()) }, span = leadSpan,
                contentType = { index, _ -> if (readingShelf && index == 0) "novel-resume" else "novel-book" }) { index, group ->
                val book = group.first()
                val loadCover = panelActive && covers.includes(index + leading)
                val rowKey = novelResultKey(book)
                val targetModifier = if (desktop || destination == rowKey) {
                    val target = remember(rowKey) { FocusRequester() }
                    DisposableEffect(rowKey, target) {
                        gridTargets[rowKey] = target
                        onDispose { if (gridTargets[rowKey] === target) gridTargets.remove(rowKey) }
                    }
                    Modifier.focusRequester(target)
                } else Modifier
                fun retain() = returned.capture(grid, rowKey, keyboardInput())
                val point = group.resumePoint(positions)
                if (readingShelf && index == 0 && point != null && point.book.key == book.key) {
                    NovelResumeSpotlight(book, point, names[book.sourceId] ?: book.sourceId,
                        panelActive, { retain(); onOpen(group) }, { retain(); onResume(book, it) },
                        Modifier.padding(bottom = afterCard).then(targetModifier).sceneArrival(arrival, 2), loadCover = loadCover)
                    return@gridItemsIndexed
                }
                val alternate = point.versionLabel(group, names)
                val stamp = if (latest) book.updated.trim().takeIf { it.isNotEmpty() && it != book.latest.trim() } else null
                // Do not launch a different edition behind a clipped source name.
                // Dense walls first expose the choices and their exact saved positions.
                val confirmVersion = tightCaption && point != null && point.book.key != book.key && group.size > 1
                val change = if (group.size > 1) ActionMenuEntry(if (confirmVersion) "选版续读" else "选版本 · ${group.size}",
                    icon = Icons.Outlined.ExpandMore) {
                    retain()
                    onChooseEdition(book)
                } else null
                val evidence = remember(group, requestedName, view.filter, eligibility, names) {
                    group.matchReason(requestedName, view.filter, eligibility, names, emptyMap())
                }
                val note = evidence ?: if (book.latest.isNotBlank() && (latest || point == null)) "最新 · ${book.latest}" else null
                NovelBookCard(
                    book, novelByline(group, names, readingShelf || latest || alternate != null, stamp),
                    note, point, wide = desktop || contentWidth >= 640.dp, active = panelActive,
                    onOpen = {
                        retain()
                        onOpen(group)
                    },
                    onResume = { cursor ->
                        retain()
                        onResume(book, cursor)
                    },
                    modifier = Modifier.padding(bottom = afterCard).then(targetModifier)
                        .sceneArrival(if (index < columns * 3) arrival else null, (if (showStage) 5 else 3) + index / columns),
                    resumeSource = alternate, accent = latest && note != null, action = change,
                    chooseBeforeResume = confirmVersion, loadCover = loadCover,
                    save = reading?.saveAction(book, names[book.sourceId] ?: book.sourceId),
                )
            }
            if (showPageAction) item(span = { GridItemSpan(maxLineSpan) }) {
                NovelPageAction(state, pageFailures, names, panelActive, onRetry, onSources, view.filter.applied) { onLoadMore(true) }
            }
        }
        if (desktop) DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
    }
}

// Bound URL validation to the first screen of candidates. Do
// not promote a synthetic jacket or repeat the same artwork to fill a quota.
private fun novelStageCandidates(groups: List<List<NovelBook>>): List<Int> {
    val choices = mutableListOf<Int>()
    val covers = mutableSetOf<String>()
    val titles = mutableSetOf<String>()
    fun offer(index: Int) {
        if (index in choices) return
        val book = groups[index].first()
        val title = book.title.trim().lowercase()
        if (title.isBlank() || title in titles) return
        val url = novelCoverUrl(book) ?: return
        if (covers.add(url)) {
            titles += title
            choices += index
        }
    }
    // Two distinct editions can survive grouping (e.g. conflicting authors).
    // Leave both in source order on the wall instead of repeating a cover or
    // title between the recommendation and its first row.
    val sample = groups.take(16).map { it.first() }
    val titleCount = sample.groupingBy { it.title.trim().lowercase() }.eachCount()
    val coverCount = sample.groupingBy { it.cover.trim() }.eachCount()
    for ((index, book) in sample.withIndex()) {
        if (titleCount[book.title.trim().lowercase()] != 1 || coverCount[book.cover.trim()] != 1) continue
        offer(index)
    }
    return choices
}

private fun NovelCheckpoint.browseLocation(): String =
    if (blockIndex < 0) chapter.title else listOf(paragraphPosition(), chapter.title)
        .filter(String::isNotBlank).joinToString(" · ")

@Composable
private fun NovelResumeButton(point: NovelCheckpoint, onResume: () -> Unit) {
    key(point.location) {
        CompactSearchResumeButton(point.browseLocation(), point.book.title, true, null, onResume)
    }
}

/** Prefer the displayed edition. Label a different version before allowing one-tap continuation. */
private fun List<NovelBook>.resumePoint(positions: Map<NovelBookKey, NovelCheckpoint>): NovelCheckpoint? {
    val primary = first()
    positions[primary.key]?.takeIf(primary::acceptsEditionPosition)?.let { return it }
    // An authorless title can expose candidate directories, not a different
    // site's reading position as if it belonged to this result.
    if (size < 2 || positions.isEmpty() || primary.workIdentity.author.isEmpty()) return null
    return asSequence().drop(1).mapNotNull { edition ->
        positions[edition.key]?.takeIf {
            edition.workIdentity.author.isNotEmpty() && edition.acceptsEditionPosition(it) &&
                primary.compatibleWith(edition) && primary.compatibleWith(it.book)
        }
    }.maxByOrNull { it.updatedAt }
}

private fun NovelCheckpoint?.versionLabel(group: List<NovelBook>, names: Map<String, String>): String? =
    if (this == null || group.size < 2) null else names[book.sourceId] ?: book.sourceId

/** Describe a match outside the representative's visible name without
 * replacing the cover, author, or cursor with metadata from another site. */
private fun List<NovelBook>.matchReason(
    key: String, filter: NovelBrowseFilter, eligible: NovelEligibleEditions?, names: Map<String, String>,
    partialTerms: Map<String, String>,
): String? {
    val primary = first()
    if (filter.applied && !filter.matches(primary, eligible)) {
        val match = firstOrNull { filter.matches(it, eligible) } ?: return null
        return "${names[match.sourceId] ?: match.sourceId}版符合筛选 · ${match.title}"
    }
    if (key.isEmpty() || key in primary.workIdentity.title || key in primary.workIdentity.author) return null
    for (edition in this) {
        val source = names[edition.sourceId] ?: edition.sourceId
        if (key in edition.workIdentity.title) return "$source · ${edition.title}"
        val index = edition.workIdentity.aliases.indexOfFirst { key in it }
        if (index != -1) return "别名 · ${edition.aliases[index]}"
        if (key in edition.workIdentity.author) return "$source · ${edition.author}"
    }
    return partialTerms[primary.sourceId]?.let { "分词匹配 · $it" }
}

/** Keep one real edition on stage. The other choices stay available without an extra row of image requests. */
@Composable
private fun NovelDiscoverArtwork(
    groups: List<List<NovelBook>>,
    frame: DiscoveryFrame,
    narrow: Boolean,
    names: Map<String, String>,
    positions: Map<NovelBookKey, NovelCheckpoint>,
    arrival: State<Float>?,
    focus: FocusRequester,
    selection: String?,
    active: Boolean,
    visible: Boolean,
    reasons: Map<NovelBookKey, String>,
    page: Int,
    pages: Int,
    onTopic: (NovelBook, String) -> Unit,
    onPage: (Int) -> Unit,
    onSelect: (String) -> Unit,
    onChooseEdition: (NovelBook) -> Unit,
    onResume: (NovelBook, NovelCheckpoint) -> Unit,
    onOpen: (String) -> Unit,
) {
    val index = groups.indexOfFirst { novelResultKey(it.first()) == selection }.coerceAtLeast(0)
    val current = groups[index]
    val book = current.first()
    val selectedKey = novelResultKey(book)
    val reason = reasons[book.key]
    val point = current.resumePoint(positions)
    val alternate = point.versionLabel(current, names)
    val colors = MaterialTheme.colorScheme
    val feedback = rememberFeelFeedback()
    val accessibility = LocalGlassAccessibilitySettings.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val showing = visible && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val sampling = showing && active && LocalWindowInfo.current.isWindowFocused
    val sample = !accessibility.increaseContrast && !accessibility.reduceTransparency && book.cover.isNotBlank()
    val artworkKey = remember(book.key, book.cover) { "novel:$selectedKey\n${book.cover}" }
    val decoded = remember(artworkKey, sample) { mutableStateOf<coil3.Image?>(null) }
    var hue by remember(artworkKey, sample) { mutableStateOf(if (sample) FeaturedCoverColors.get(artworkKey) else null) }
    val jacket = decoded.value
    LaunchedEffect(artworkKey, jacket, sampling) {
        if (jacket != null && sampling)
            hue = withContext(Dispatchers.Default) { FeaturedCoverColors.extract(artworkKey, jacket) }
        decoded.value = null
    }
    val touch = remember(selectedKey) { MutableInteractionSource() }
    val titleTouch = remember(selectedKey) { MutableInteractionSource() }
    val titleHovered by titleTouch.collectIsHoveredAsState()
    val titleFocused by titleTouch.collectIsFocusedAsState()
    val choose: (String) -> Unit = { target ->
        if (!active) Unit
        else if (target == selectedKey) onOpen(target)
        else {
            onSelect(target)
            feedback.perform(FeelEvent.Selection)
        }
    }
    val step by rememberUpdatedState<(Int) -> Boolean> { direction ->
        val target = groups.getOrNull(index + direction)
        if (!active) false else if (target == null && pages > 1) {
            onPage(direction)
            true
        } else if (target == null) false else {
            choose(novelResultKey(target.first()))
            true
        }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val arrows = if (!active) Modifier else Modifier.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || event.isAltPressed || event.isCtrlPressed ||
            event.isShiftPressed || event.isMetaPressed) false
        else when (event.key) {
            Key.DirectionLeft -> step(if (rtl) 1 else -1)
            Key.DirectionRight -> step(if (rtl) -1 else 1)
            Key.MoveHome, Key.MoveEnd -> {
                val edge = if (event.key == Key.MoveHome) groups.first() else groups.last()
                val target = novelResultKey(edge.first())
                if (target != selectedKey) choose(target)
                true
            }
            else -> false
        }
    }
    val coverGesture = if (!active || LocalTouchExplorationEnabled.current) Modifier else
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
    val compact = frame.compact
    val chooseBeforeResume = compact && point != null && point.book.key != book.key && current.size > 1
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val artworkHeight = when {
        narrow -> minOf(frame.jacketHeight, 156.dp * scale)
        compact -> minOf(frame.jacketHeight, 192.dp * scale)
        else -> frame.jacketHeight
    }
    val byline = novelByline(current, names, point != null)
    val status = when {
        point != null -> listOfNotNull(alternate, "读至", point.browseLocation()).joinToString(" · ")
        book.latest.isNotBlank() -> "最新 · ${book.latest}"
        else -> null
    }
    val leading = if (compact) 5.dp else 8.dp
    // Budget title and progress before optional copy. A short title, missing
    // synopsis or a late checkpoint must not move the primary action.
    val titleLine = (frame.titleSize.value * 1.26f).dp * scale
    val informationLine = 18.dp * scale
    val buttonRoom = if (narrow) 0.dp else maxOf(48.dp, 20.dp * scale + 16.dp) + leading
    val floor = titleLine * 2 + informationLine * 2 + leading * 2 + buttonRoom
    val paneHeight = maxOf(artworkHeight, floor)
    val titleLines = if (narrow && paneHeight >= floor + titleLine) 3 else 2
    val extra = paneHeight - floor - titleLine * (titleLines - 2)
    val statusLines = if ((frame.sideIndex || narrow) && extra >= informationLine) 2 else 1
    val textBudget = extra + if (status == null) informationLine + leading else
        -informationLine * (statusLines - 1)
    val copyLine = (if (compact) 17.dp else 21.dp) * scale
    val synopsisLines = when {
        frame.sideIndex && status == null && textBudget >= copyLine * 3 + leading -> 3
        textBudget >= copyLine * 2 + leading -> 2
        textBudget >= copyLine + leading -> 1
        else -> 0
    }
    val change = if (current.size > 1) ActionMenuEntry("选择版本 · ${current.size}", icon = Icons.Outlined.ExpandMore) {
        onChooseEdition(book)
    } else null
    val save = LocalNovelBrowseReading.current?.saveAction(book, names[book.sourceId] ?: book.sourceId)
    val open = { onOpen(selectedKey) }
    NovelBookCommands(book, active, true, open, point, alternate, { onResume(book, it) }, change, save) { manage, more ->
        val inset = if (compact) 12.dp else frame.gap
        Column(Modifier.fillMaxWidth().sceneArrival(arrival, 2, 10.dp)
            .clip(RoundedCornerShape(if (compact) 16.dp else 20.dp))
            .discoveryPaper(hue)
            .padding(horizontal = inset).padding(bottom = if (compact) 6.dp else 12.dp)) {
            NovelPosterHeading(reason, book.topics.firstOrNull(), page, pages, active,
                onTopic = { onTopic(book, it) }, onNext = { onPage(1) })
            val actions: @Composable (Modifier) -> Unit = { bounds ->
                NovelPosterActions(book, point, chooseBeforeResume, active, change, save,
                    onOpen = open, onChoose = { onChooseEdition(book) },
                    onResume = { onResume(book, it) }, modifier = bounds)
            }
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(frame.gap), verticalAlignment = Alignment.Top) {
                Box(Modifier.size(artworkHeight * (2f / 3f), artworkHeight)
                    .then(coverGesture).then(arrows)
                    .focusRequester(focus)
                    .novelWorkClick(touch, active, "查看${book.title}详情", open, manage)
                    .semantics {
                        contentDescription = book.title
                        stateDescription = "第 ${index + 1} 本，共 ${groups.size} 本"
                        customActions = buildList {
                            if (index > 0 || pages > 1) add(CustomAccessibilityAction("预览上一本") { step(-1) })
                            if (index < groups.lastIndex || pages > 1) add(CustomAccessibilityAction("预览下一本") { step(1) })
                        }
                    }
                    .mangaCoverCard(9.dp, 12.dp)) {
                    if (showing) MotionSwap(book, Modifier.fillMaxSize(), scaleContent = false) { artwork ->
                        val currentArtwork = artwork.key == book.key && artwork.cover == book.cover
                        NovelCover(artwork, Modifier.fillMaxSize(), canRetry = active && currentArtwork,
                            load = active && currentArtwork,
                            onJacket = if (sample && currentArtwork) ({ image ->
                                if (sampling && hue == null) decoded.value = image
                            }) else null)
                    }
                    Box(Modifier.align(Alignment.TopEnd)) { more() }
                }
                Column(Modifier.weight(1f).heightIn(min = paneHeight).then(coverGesture),
                    verticalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.fillMaxWidth().then(arrows)
                        .novelWorkClick(titleTouch, active, "查看${book.title}详情", open, manage),
                        verticalArrangement = Arrangement.spacedBy(leading)) {
                        Text(book.title, Modifier.semantics { heading() },
                            style = browseTitleStyle(frame.titleSize, (frame.titleSize.value * 1.26f).sp),
                            color = if (titleHovered || titleFocused) colors.primary else colors.onSurface,
                            maxLines = titleLines, overflow = TextOverflow.Ellipsis)
                        Text(byline, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium)
                        val summary = if (synopsisLines > 0) book.summaryPreview() else ""
                        if (summary.isNotBlank() && summary != book.title) Text(summary, Modifier.widthIn(max = 540.dp),
                            style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant, maxLines = synopsisLines,
                            overflow = TextOverflow.Ellipsis)
                        if (status != null) Text(status, style = MaterialTheme.typography.labelMedium,
                            color = if (point == null) colors.onSurfaceVariant else colors.primary, maxLines = statusLines,
                            overflow = TextOverflow.Ellipsis)
                    }
                    if (!narrow) actions(Modifier.fillMaxWidth().padding(top = leading))
                }
                if (frame.sideIndex && groups.size > 1) {
                    Column(Modifier.width(frame.indexWidth).focusGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        groups.forEachIndexed { i, group ->
                            key(group.first().key) {
                                NovelDiscoverChoice(group.first(), i, i == index, names, group.resumePoint(positions), active, choose)
                            }
                        }
                    }
                }
            }
            if (narrow) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    actions(Modifier.weight(1f))
                    if (groups.size > 1) NovelPreviewPager(groups, index, active, choose, Modifier.width(132.dp))
                }
            } else if (!frame.sideIndex && groups.size > 1) {
                if (compact) NovelPreviewPager(groups, index, active, choose, Modifier.fillMaxWidth().padding(top = 4.dp))
                else Row(Modifier.fillMaxWidth().padding(top = 10.dp).focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    groups.forEachIndexed { i, group ->
                        key(group.first().key) {
                            NovelDiscoverChoice(group.first(), i, i == index, names, group.resumePoint(positions),
                                active, choose, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** Give each recommendation a full touch target without repeating the current book's text or artwork. */
@Composable
private fun NovelPreviewPager(
    groups: List<List<NovelBook>>, index: Int, active: Boolean, choose: (String) -> Unit, modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val singleDigit = LocalDensity.current.fontScale > 1.25f
    val contrast = LocalGlassAccessibilitySettings.current.increaseContrast
    Row(modifier.focusGroup()) {
        groups.forEachIndexed { i, group ->
            val book = group.first()
            val current = i == index
            val input = remember(book.key) { MutableInteractionSource() }
            val focused by input.collectIsFocusedAsState()
            val hovered by input.collectIsHoveredAsState()
            val ink = when {
                current || focused -> colors.primary
                hovered -> colors.onSurface
                else -> colors.onSurfaceVariant
            }
            Box(Modifier.weight(1f).heightIn(min = 44.dp).clickable(input, indication = null, role = Role.Button, enabled = active,
                onClickLabel = if (current) "查看详情" else "预览") { choose(novelResultKey(book)) }
                .semantics {
                    contentDescription = "第 ${i + 1} 本，${book.title}"
                    selected = current
                }.motionPress(input), contentAlignment = Alignment.Center) {
                val background = when {
                    current && contrast -> colors.primary
                    current -> colors.primary.copy(alpha = .10f)
                    focused -> colors.primary.copy(alpha = .16f)
                    hovered -> colors.primary.copy(alpha = .08f)
                    else -> Color.Transparent
                }
                Text((i + 1).toString().padStart(if (singleDigit) 1 else 2, '0'),
                    Modifier.background(background, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 4.dp),
                    color = if (current && contrast) colors.onPrimary else ink, maxLines = 1,
                    style = mangaMetricValueStyle(14.sp, 18.sp),
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun NovelDiscoverChoice(
    book: NovelBook, index: Int, current: Boolean, names: Map<String, String>,
    progress: NovelCheckpoint?, active: Boolean, choose: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(book.key) { MutableInteractionSource() }
    val hover by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val highlight = animateFloatAsState(when {
        focused -> .19f
        current -> .05f
        hover -> .07f
        else -> 0f
    }, if (LocalMotionEnabled.current) tween(MangaMotion.Content) else snap(), label = "novel-choice")
    val textColor = if (current || focused) colors.primary else colors.onSurfaceVariant
    val bounds = modifier.fillMaxWidth().heightIn(min = 54.dp)
    Row(bounds.background(colors.primary.copy(alpha = highlight.value), RoundedCornerShape(12.dp))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            enabled = active, onClickLabel = if (current) "查看详情" else "预览", onClick = { choose(novelResultKey(book)) })
        .motionPress(interaction).semantics(mergeDescendants = true) {
            selected = current
        }.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text((index + 1).toString().padStart(2, '0'), style = mangaMetricValueStyle(), color = textColor)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(book.title, color = if (current) colors.primary else colors.onSurface,
                style = MaterialTheme.typography.bodyMedium, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (progress == null) book.author.ifBlank { names[book.sourceId] ?: book.sourceId }
                else "${names[progress.book.sourceId] ?: progress.book.sourceId} · ${progress.chapter.title}", color = textColor,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun novelByline(
    group: List<NovelBook>, names: Map<String, String>, sourceFirst: Boolean, stamp: String? = null,
): String = remember(group, names, sourceFirst, stamp) {
    val book = group.first()
    val origin = if (group.size > 1) "${group.size} 个来源" else names[book.sourceId] ?: book.sourceId
    val parts = if (sourceFirst) listOf(origin, stamp ?: book.author.trim()) else listOf(book.author.trim(), origin)
    parts.filter(String::isNotBlank).joinToString("  ·  ")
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
private fun NovelBook.summaryPreview(): String = remember(summary) {
    val preview = summary.take(320).trimEnd { it.isHighSurrogate() }.trim()
    if (summary.length > 320) "$preview…" else preview
}

@Composable
private fun NovelRowIdentity(book: NovelBook, roomy: Boolean, resume: NovelCheckpoint?, term: String, ranked: Boolean,
    reason: String?) {
    val colors = MaterialTheme.colorScheme
    Text(searchMatchText(book.title, term, colors.primary),
        style = if (roomy) browseTitleStyle(19.sp, 25.sp) else browseTitleStyle(16.sp, 21.sp),
        color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (book.author.isNotBlank()) Text(searchMatchText(book.author, term, colors.primary),
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (reason != null) Text(reason, color = colors.primary, style = MaterialTheme.typography.labelMedium,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
    if ((roomy || ranked) && resume == null && book.summary.isNotBlank()) Text(book.summaryPreview(),
        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
        maxLines = if (ranked && book.latest.isNotBlank()) 1 else 2, overflow = TextOverflow.Ellipsis)
}

/** The native latest chapter and this edition's saved cursor describe different things. */
@Composable
private fun NovelChapterDetails(
    book: NovelBook, resume: NovelCheckpoint?, modifier: Modifier = Modifier, maxLines: Int = 2, latest: Boolean = false,
    readingShelf: Boolean = false, alternate: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (latest && book.updated.isNotBlank() && book.updated.trim() != book.latest.trim())
            Text(book.updated.trim(), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!readingShelf && book.latest.isNotBlank()) Text("最新 · ${book.latest}",
            color = if (latest) colors.primary else colors.onSurfaceVariant,
            style = if (latest) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        if (resume != null) Text(listOfNotNull(alternate, "读至", resume.browseLocation()).joinToString(" · "),
            color = if (latest) colors.onSurface else colors.primary,
            style = MaterialTheme.typography.labelMedium, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NovelBrowseActions(
    books: List<NovelBook>, names: Map<String, String>, resume: NovelCheckpoint?,
    stack: Boolean = false, ranked: Boolean = false, choose: (() -> Unit)? = null, onResume: () -> Unit,
) {
    if (resume == null) NovelSourceMarks(books, names, ranked, choose)
    else if (stack) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        NovelSourceMarks(books, names, ranked, choose)
        NovelResumeButton(resume, onResume)
    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { NovelSourceMarks(books, names, ranked, choose) }
        NovelResumeButton(resume, onResume)
    }
}

@Composable
private fun NovelSourceMarks(
    books: List<NovelBook>, names: Map<String, String>, ranked: Boolean, choose: (() -> Unit)? = null,
) {
    val sources = remember(books, names) { books.distinctBy { it.sourceId }.map { names[it.sourceId] ?: it.sourceId } }
    if (sources.isEmpty()) return
    val label = sources.joinToString(" / ")
    val colors = MaterialTheme.colorScheme
    if (choose != null) {
        Column(Modifier.fillMaxWidth().heightIn(min = 44.dp).novelAction("选择阅读版本", choose),
            verticalArrangement = Arrangement.Center) {
            Text(if (ranked) "${books.size} 站上榜 · 选版本" else "选择版本 · ${books.size}", style = MaterialTheme.typography.labelMedium, color = colors.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else if (ranked) {
        // Provider lists have independent order. Show their attribution, never a synthetic rank.
        Text(if (sources.size == 1) label else "${sources.size} 站上榜 · $label",
            style = MaterialTheme.typography.labelMedium, color = colors.primary,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    } else Text(if (sources.size == 1) label else "${sources.size} 个来源 · $label",
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun NovelPageAction(
    state: NovelBrowseState,
    failed: Map<String, NovelSourceFailure>,
    names: Map<String, String>,
    enabled: Boolean,
    onRetry: (String) -> Unit,
    onSources: () -> Unit,
    localFilter: Boolean,
    onLoadMore: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (failed.isNotEmpty()) {
            val single = failed.entries.singleOrNull()
            RecoveryHint(enabled && failed.values.any { it.network })
            val label = if (single != null)
                "${names[single.key] ?: single.key} · 第 ${single.value.page + 1} 页${single.value.reason}"
                else "${failed.size} 个来源翻页失败"
            Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                val retryable = failed.filterValues { it.automatic }
                MotionTextButton(onClick = {
                    if (retryable.isEmpty()) onSources() else retryable.keys.forEach(onRetry)
                }, enabled = enabled) {
                    Text(if (retryable.isEmpty()) "查看来源" else "重试翻页")
                }
            }
        }
        if (state.hasMore) MotionTextButton(onLoadMore, enabled = enabled) {
            Text(if (localFilter) "加载下一页并筛选" else "加载更多")
        }
        else if (state.pending.isNotEmpty()) {
            val name = state.slow.singleOrNull()?.let(names::get)
            QuietLoading(when {
                state.supplemental.size == state.pending.size -> "正在补查其他书名片段"
                name != null && state.pending.size == 1 -> "仍在等待$name，可先打开已有结果"
                else -> "正在读取其他小说来源"
            })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelSourceSheet(
    section: String,
    options: List<NovelSourceOption>,
    selected: Set<String>,
    state: NovelBrowseState,
    backdrop: HazeState,
    onApply: (Set<String>) -> Unit,
    onRetry: (String) -> Unit,
    onSourceAccount: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Toggling several sites is one catalogue change. Back/close leaves the visit untouched.
    val available = remember(options) { options.filter { it.available }.mapTo(linkedSetOf()) { it.id } }
    val applied = remember(available, selected) { if (selected.isEmpty()) available else selected.intersect(available) }
    var draft by rememberSaveable(section, applied, stateSaver = NovelSourceFilterSaver) { mutableStateOf<Set<String>>(applied) }
    val failed = applied.filter { it !in state.pending && state.errors[it]?.automatic == true }
    val withBooks = remember(applied, state.sourceCounts) {
        applied.filterTo(linkedSetOf()) { (state.sourceCounts[it] ?: 0) > 0 }
    }
    val selectedNow = remember(draft, available) { draft.intersect(available) }
    var openAccount by remember { mutableStateOf(false) }
    MotionBottomSheet(onDismissRequest = {
        onDismiss()
        if (openAccount) onSourceAccount()
    }, backdrop = backdrop) { dismiss ->
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = LocalMangaWindow.current.width < 340.dp * scale
        NovelSheetHeading("${section}来源", dismiss)
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = LocalMangaWindow.current.panelHeight * .72f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(options, key = { it.id }) { source ->
                val id = source.id
                val chosen = id in selectedNow
                val error = state.errors[id]?.takeIf { id !in state.pending }
                val retryAt = error?.takeUnless { it.account }?.retryAt
                val waiting = rememberNovelRetryTime(retryAt)
                val count = state.sourceCounts[id]
                val loadingPage = state.loadingPages[id] ?: 0
                val retained = count?.takeIf { it > 0 }?.let { "保留 $it 本 · " }.orEmpty()
                val slow = if (id in state.slow) " · 响应较慢" else ""
                val status = when {
                    !source.available -> "不支持$section"
                    id !in applied -> if (chosen) "应用后加入" else "未选择"
                    id in state.supplemental -> "${retained}原词无匹配，正在分词查询$slow"
                    id in state.pending && loadingPage > 0 -> "${retained}正在读第 ${loadingPage + 1} 页$slow"
                    id in state.pending -> if (count == null) "查询中$slow" else "${retained}正在刷新$slow"
                    error != null -> retained + when {
                        error.account -> "需核对账号"
                        waiting != null -> "$waiting 后可重试"
                        error.page > 0 -> "第 ${error.page + 1} 页${error.reason}"
                        count != null -> "刷新${error.reason}"
                        else -> "查询${error.reason}"
                    }
                    count == 0 -> if (section == "搜索") "无匹配" else "暂无作品"
                    count != null -> state.partialTerms[id]?.let { "按“$it”匹配 · $count 本" } ?: "已载入 $count 本"
                    else -> "已选择"
                }
                val colors = MaterialTheme.colorScheme
                val interaction = remember(id) { MutableInteractionSource() }
                val toggle = Modifier.toggleable(chosen, enabled = source.available, interactionSource = interaction,
                    indication = null, role = Role.Checkbox, onValueChange = {
                        draft = if (it) draft + id else draft - id
                    }).motionPress(interaction, enabled = source.available)
                Row(Modifier.fillMaxWidth().background(if (chosen) colors.primary.copy(alpha = .08f) else Color.Transparent,
                    RoundedCornerShape(10.dp)), verticalAlignment = Alignment.CenterVertically) {
                    val checkbox = if (chosen) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank
                    val tint = when {
                        chosen -> colors.primary
                        source.available -> colors.onSurfaceVariant
                        else -> colors.onSurfaceVariant.copy(alpha = .45f)
                    }
                    if (error != null) {
                        Box(Modifier.size(44.dp).then(toggle).semantics { contentDescription = "选择${source.label}" },
                            contentAlignment = Alignment.Center) {
                            Icon(checkbox, null, Modifier.size(18.dp), tint = tint)
                        }
                    }
                    val line = if (error == null) Modifier.then(toggle).padding(start = 13.dp) else Modifier
                    val retry: (() -> Unit)? = when {
                        error == null || waiting != null -> null
                        error.account -> ({ openAccount = true; dismiss() })
                        else -> ({ onRetry(id) })
                    }
                    val label = if (error?.account == true) "账号" else "重试"
                    Column(Modifier.weight(1f)) {
                        SearchProviderLine(source.label, status, error?.message, line,
                            onRetry = if (compact) null else retry, actionLabel = label) {
                            if (error == null) Icon(checkbox, null, Modifier.size(18.dp), tint = tint)
                            else Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(17.dp), tint = colors.error)
                        }
                        if (compact && retry != null) MotionTextButton(retry, Modifier.semantics {
                            contentDescription = "$label · ${source.label}"
                        }) { Text(label) }
                    }
                    if (error == null && source.available && available.size > 1) {
                        MotionTextButton({
                            onApply(setOf(id))
                            dismiss()
                        }, modifier = Modifier.semantics { contentDescription = "只看${source.label}" },
                            contentPadding = PaddingValues(horizontal = 8.dp)) { Text("只看", maxLines = 1) }
                    }
                }
            }
            // Late status actions must never insert themselves above a checkbox.
            val canNarrow = withBooks.isNotEmpty() && withBooks.size < available.size
            if (canNarrow || failed.size > 1) item("actions") {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (canNarrow) MotionTextButton({ draft = withBooks }, enabled = selectedNow != withBooks) {
                        Text("仅选有结果的 ${withBooks.size} 站")
                    }
                    if (failed.size > 1) MotionTextButton({ failed.forEach(onRetry) }) {
                        Text("重试 ${failed.size} 个失败来源")
                    }
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            MotionTextButton({ draft = available }, enabled = selectedNow != available) { Text("全选") }
            MotionButton({
                onApply(if (selectedNow == available) emptySet() else selectedNow)
                dismiss()
            }, enabled = selectedNow.isNotEmpty(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                Text("应用（${selectedNow.size}）")
            }
        }
    }
}

@Composable
internal fun NovelSheetHeading(title: String, onDismiss: () -> Unit) {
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

internal fun novelResultKey(book: NovelBook): String = "${book.sourceId.length}:${book.sourceId}${book.id}"
