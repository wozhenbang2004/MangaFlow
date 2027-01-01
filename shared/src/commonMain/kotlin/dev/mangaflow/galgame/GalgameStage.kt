package dev.mangaflow.galgame

import androidx.compose.foundation.Image
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import dev.mangaflow.ui.discoveryFrame
import dev.mangaflow.ui.DiscoveryFrame
import dev.mangaflow.ui.RecoveryHint
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.State
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.destinationTabsWidth
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.LocalCutoutRoutes
import dev.mangaflow.ui.LocalLandscapeDock
import androidx.compose.ui.layout.onPlaced
import dev.mangaflow.ui.KeepSearchSceneStable
import dev.mangaflow.ui.SearchLayerBackHandler
import dev.mangaflow.ui.screenFitSceneInsets
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.ui.requestSearchFocus
import dev.mangaflow.ui.searchKeyboardVisible
import dev.mangaflow.ui.dismissSearchKeyboardOnScroll
import dev.mangaflow.ui.useLandscapeDestinationTabs
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.SectionTabViewport
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DesktopContextMenuArea
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.LocalDesktopExteriorNavigationActive
import dev.mangaflow.ui.coverDecodeSize
import dev.mangaflow.ui.isCompactLandscapeViewport
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.readingHistoryDay
import kotlinx.datetime.LocalDate
import dev.mangaflow.ui.rememberPagerItems
import dev.mangaflow.ui.glass.MangaHazeRuntime
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.TabMeasurements
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal val GalGame.hasDiscoveryArt get() = !artwork.isNullOrBlank() || !cover.isNullOrBlank()

private val GalNight = Color(0xFF10141C)
private val GalInk = Color(0xFFFDFBF6)
private val GalMuted = Color(0xFFE2DFDA)
private val GalAccent = Color(0xFFF4ECDB)
private val GalOnAccent = Color(0xFF2C2821)
private val GalPanel = Color(0xDB181D24)
private val GalCatalogColors = darkColorScheme(
    primary = GalAccent, onPrimary = GalOnAccent, surface = GalNight, onSurface = GalInk, onSurfaceVariant = GalMuted,
)
private val GalTitleShadow = Shadow(Color.Black.copy(alpha = .78f), Offset(0f, 2f), 10f)

private val GalViews = listOf(GalView.DISCOVER, GalView.STAGE, GalView.LIBRARY, GalView.RECENT, GalView.FAVORITES)
private val GalViewLabels = GalViews.map(GalView::title)
private val GalViewIcons = listOf(Icons.Outlined.Explore, Icons.Outlined.SportsEsports, Icons.Outlined.FolderOpen,
    Icons.Outlined.History, Icons.Outlined.FavoriteBorder)

private val KeyEvent.galShortcut: Boolean
    get() = isAltPressed || isCtrlPressed || isMetaPressed || isShiftPressed

internal data class GalStageAction(val label: String, val enabled: Boolean = true, val sessionSummary: String? = null)

/** One ordered index for selection, action validation and keyboard/scroll navigation. */
internal class GalStageRows(val games: List<GalGame>) {
    val positions = buildMap<String, Int>(games.size) {
        games.forEachIndexed { index, game -> put(game.id, index) }
    }
    operator fun get(id: String): GalGame? = positions[id]?.let(games::get)
    operator fun contains(id: String) = id in positions
}

/** A held confirmation stays with the starting tile until release, even after its focus is lost. */
private class GalTileInput(
    val cards: State<GalCatalogCards?>,
    val names: State<Map<String, String>>,
    val sort: GalLibrarySort,
    val versions: State<(GalGame) -> Unit>,
    val favorite: State<(GalGame) -> Unit>,
    val mediaActive: State<Boolean>,
) {
    var menuId by mutableStateOf<String?>(null)
    fun card(id: String) = cards.value?.byId?.get(id)
    val requesters = mutableStateMapOf<String, FocusRequester>()
    var enterVisible: (() -> Boolean)? = null

    // Lazy containers may retain prefetched, off-screen tiles. Read layout only on a key press.
    fun focusVisible(selected: String, visible: List<Pair<String, Boolean>>): Boolean {
        val target = visible.firstOrNull { it.first == selected && it.first in requesters }
            ?: visible.firstOrNull { it.second && it.first in requesters }
            ?: visible.firstOrNull { it.first in requesters }
            ?: return false
        return requesters[target.first]?.requestFocus() == true
    }

    val visibleCovers = mutableStateMapOf<String, GalPreviewArt>()
    var focusedId: String? = null
        private set
    private var heldKey: Key? = null
    private var pressedGame: GalGame? = null

    fun setFocus(id: String, hasFocus: Boolean) {
        if (hasFocus) {
            if (focusedId != id) cancel()
            focusedId = id
        } else if (focusedId == id) {
            cancel()
            focusedId = null
        }
    }

    fun press(game: GalGame, key: Key) {
        if (heldKey != null || focusedId != game.id) return
        heldKey = key
        pressedGame = game
    }

    fun isHeld(key: Key): Boolean = heldKey == key

    fun cancel() { pressedGame = null }

    fun release(game: GalGame?, key: Key): Boolean {
        if (!isHeld(key)) return false
        val pressed = pressedGame
        val accepted = game != null && pressed != null && focusedId == game.id &&
            game.addedAt == pressed.addedAt && game.sameLaunchSettings(pressed) && game.onlinePage == pressed.onlinePage &&
            game.onlineSource == pressed.onlineSource && game.hidden == pressed.hidden
        heldKey = null
        pressedGame = null
        return accepted
    }
}

/**
 * Cinema art-to-control hierarchy and Ubiquity's artwork/cover separation are layout references.
 * Gal Launcher Cinema (MIT, 21dfa549):
 * https://github.com/KamiNeko-pre/gal-launcher/blob/21dfa5497d622b4d2aa5416a8952319c1e1bd73f/src/layouts/CinemaLayout.tsx
 * Playnite Ubiquity (e98f358): https://github.com/RedSchism/ubiquity/tree/e98f3583639b1c437f539c7b8919b268ae58a0a0
 * A shared Compose layout keeps MangaFlow's motion, safe areas, and focus behavior.
 */
@Composable
internal fun GalgameStage(
    rows: GalStageRows,
    selected: GalGame?,
    view: GalView,
    searchInput: GalSearchInput,
    busy: Boolean,
    onNavigate: () -> Unit,
    onView: (GalView) -> Unit,
    onImport: () -> Unit,
    onSelect: (String) -> Boolean,
    onPlay: (GalGame) -> Unit,
    onDetails: (GalGame) -> Unit,
    catalogCards: GalCatalogCards?,
    localSelection: Boolean,
    shelfLabels: Map<String, String>,
    discoveryFilter: GalDiscoveryFilter,
    onDiscoveryFilter: (GalDiscoveryFilter) -> Unit,
    onRecentGames: () -> Unit,
    onPicks: (() -> Unit)?,
    onVersions: (GalGame) -> Unit,
    onToggleFavorite: (GalGame) -> Unit,
    onDownloads: () -> Unit,
    onCalendar: () -> Unit,
    onRankings: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    searchRequest: Int = 0,
    searchBlocked: Boolean = false,
    loadingLibrary: Boolean = false,
    filteringLibrary: Boolean = false,
    primaryAction: @Composable (GalGame, Boolean) -> GalStageAction,
    onSourceTools: (filtersFirst: Boolean) -> Unit,
    emptyMessage: String? = null,
    onRetryEmpty: (() -> Unit)? = null,
    onClearFilters: (() -> Unit)? = null,
    clearFiltersLabel: String = "清除筛选",
    catalogue: GalCatalogControls,
    onStageBackChange: (Boolean) -> Unit = {},
    onControllerBack: () -> Unit = {},
    desktopProfileNavigation: (@Composable () -> Unit)? = null,
    runningActions: List<GalWindowLink> = emptyList(),
    runningCount: Int = 0,
    onRunningGames: () -> Unit = {},
    installedAction: @Composable (GalGame) -> String?,
    onPlayInstalled: (GalGame) -> Unit = {},
    onExpandSearch: (() -> Unit)? = null,
    sourceStatus: String? = null,
    onRefreshSources: (() -> Unit)? = null,
    libraryFilter: GalLibraryFilter = GalLibraryFilter(),
    onLibraryFilter: (GalLibraryFilter) -> Unit = {},
    statusCounts: Map<GalPlayStatus, Int> = emptyMap(),
    recentScope: GalRecentScope,
    recentCounts: List<Int>,
    onRecentScope: (GalRecentScope) -> Unit,
) {
    val discover = view == GalView.DISCOVER
    val games = rows.games
    val query = searchInput.term
    DisposableEffect(searchInput, active) {
        onDispose {
            searchInput.discardCandidate()
            if (active) searchInput.consumeFocus(searchInput.focusRequest)
        }
    }
    fun openSearch() {
        if (discover) catalogue.onSearch(true) else searchInput.openEditor()
    }
    var handledSearch by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(active, searchBlocked, searchRequest) {
        if (searchRequest == 0 || searchRequest == handledSearch) return@LaunchedEffect
        // A root handoff can finish after its search request. A request behind a local panel
        // is consumed immediately and must not reopen search or summon the IME on Back.
        if (!active && !searchBlocked) return@LaunchedEffect
        handledSearch = searchRequest
        if (!searchBlocked) openSearch()
    }
    val showSearch = if (discover) catalogue.searching else searchInput.open || query.isNotEmpty()
    KeepSearchSceneStable(showSearch && active)
    val android = platformKind == PlatformKind.ANDROID
    val imeVisible = android && active && showSearch && searchKeyboardVisible()
    val searchFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun releaseSearchInput() {
        if (android && showSearch) {
            keyboard?.hide()
            focusManager.clearFocus(force = true)
        }
    }
    val openTools = {
        releaseSearchInput()
        onSourceTools(false)
    }
    val openDetails: (GalGame) -> Unit = { game ->
        releaseSearchInput()
        onDetails(game)
    }
    val closeSearch = {
        if (discover) catalogue.onSearch(false) else searchInput.dismiss()
        keyboard?.hide()
        focusManager.clearFocus(force = true)
    }
    SearchLayerBackHandler(active && showSearch, closeSearch)

    val stagePrimary: (GalGame) -> Unit = if (discover) openDetails else { game ->
        releaseSearchInput()
        onPlay(game)
    }
    val recent = view == GalView.RECENT
    val desktopLibrary = platformKind == PlatformKind.DESKTOP && !discover && view != GalView.STAGE
    val collection = view == GalView.LIBRARY || view == GalView.FAVORITES
    var listLayout by rememberSaveable { mutableStateOf(platformKind == PlatformKind.DESKTOP) }
    val showList = recent || listLayout && !discover
    var discoveryCatalogue by rememberSaveable { mutableStateOf(false) }
    val refinedDiscovery = discover && !showSearch && discoveryFilter != GalDiscoveryFilter.ALL
    val galleryOpen = discover && !showSearch && (discoveryCatalogue || refinedDiscovery)
    val hasStageBack = active && (galleryOpen || showSearch)
    val reportStageBack by rememberUpdatedState(onStageBackChange)
    DisposableEffect(hasStageBack) {
        reportStageBack(hasStageBack)
        onDispose { if (hasStageBack) reportStageBack(false) }
    }
    // A single filtered result keeps the same hit targets and return path as a full shelf.
    val scenic = !showSearch && !galleryOpen && (discover || view == GalView.STAGE)
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val highContrast = accessibility.increaseContrast
    val positions = rows.positions
    val currentIndex = selected?.id?.let(positions::get) ?: if (games.isEmpty()) -1 else 0
    val current = games.getOrNull(currentIndex)
    val discoveryFeature = discover && scenic && current != null

    // Each source has two lightweight scroll positions, independent from local panes and searches.
    val localPanes = rememberSaveableStateHolder()
    var homeFeed by remember { mutableStateOf<LazyGridState?>(null) }
    val feedback = rememberFeelFeedback()
    val primaryFocus = remember { FocusRequester() }
    // Focus belongs to this exact editor and edition, never a system-restored
    // private id or another entry recreated under the same library key.
    var focusedPrimary by remember(searchInput, searchInput.revision) { mutableStateOf(false) }
    var focusedGame by remember(searchInput, searchInput.revision) { mutableStateOf<GalVersionSelection?>(null) }
    var pendingGameId by remember(searchInput, searchInput.revision, libraryFilter, recentScope, discoveryFilter,
        catalogue.range.name) { mutableStateOf<String?>(null) }
    var draggingShelf by remember(view) { mutableStateOf(false) }
    val enabled = active && !busy && !searchInput.composing
    val currentCards = rememberUpdatedState(catalogCards)
    val currentNames = rememberUpdatedState(shelfLabels)
    val currentVersions = rememberUpdatedState<(GalGame) -> Unit> { game ->
        releaseSearchInput()
        onVersions(game)
    }
    val currentFavorite = rememberUpdatedState(onToggleFavorite)
    val mediaActive = rememberUpdatedState(active && galInForeground())
    val tileInput = remember(view, scenic, enabled, showList, showSearch, query.trim(), catalogue.range.name,
        libraryFilter, recentScope, discoveryFilter) {
        GalTileInput(currentCards, currentNames, libraryFilter.sort, currentVersions, currentFavorite, mediaActive)
    }
    var fieldFocused by remember(searchInput, showSearch) { mutableStateOf(false) }
    // An IME can consume the key-down and finish its composition before key-up.
    val searchKeys = remember(searchInput, showSearch, active, searchInput.composing) { mutableSetOf<Key>() }
    val emptyFocus = remember { FocusRequester() }
    val emptyGroup = if (showSearch) Modifier.focusRequester(emptyFocus).focusGroup() else Modifier
    fun enterResults(): Boolean {
        if (!enabled || imeVisible) return false
        return runCatching {
            if (current == null) emptyFocus.requestFocus() else tileInput.enterVisible?.invoke() == true
        }.getOrDefault(false)
    }
    val keyboardNavigation = rememberKeyboardNavigation()
    val browseToggle = remember { FocusRequester() }
    val discoveryChoices = remember { FocusRequester() }
    var layoutTarget by remember(searchInput, searchInput.revision, libraryFilter, recentScope) {
        mutableStateOf<GalVersionSelection?>(null)
    }
    val targetAfterLayout = layoutTarget?.takeUnless { rows[it.id]?.let(it::matches) == false }?.id
    fun revealOnLayout(id: String?) {
        layoutTarget = id?.let(rows::get)?.let(::GalVersionSelection)
    }
    var returnToToggle by remember(view) { mutableStateOf(false) }
    fun setDiscoveryCatalogue(show: Boolean, destination: String? = null) {
        if (!discover || galleryOpen == show) return
        if (!show && refinedDiscovery) onDiscoveryFilter(GalDiscoveryFilter.ALL)
        val target = destination ?: current?.id?.takeIf { show && keyboardNavigation() }
        if (target != null) {
            if (target !in positions || !onSelect(target)) return
            if (target != current?.id) pendingGameId = target
        }
        revealOnLayout(target)
        returnToToggle = !show && keyboardNavigation()
        discoveryCatalogue = show
    }
    BackHandler(active && galleryOpen) { setDiscoveryCatalogue(false) }
    LaunchedEffect(galleryOpen, enabled, targetAfterLayout, returnToToggle, tileInput, current?.id, current?.addedAt) {
        if (!enabled) return@LaunchedEffect
        val id = targetAfterLayout
        if (id != null && pendingGameId == id && current?.id != id) return@LaunchedEffect
        if (id != null && current?.id == id) {
            val target = withTimeoutOrNull(500L) {
                snapshotFlow { tileInput.requesters[id] }.filterNotNull().first()
            }
            if (target != null && keyboardNavigation() && !fieldFocused && searchInput.focusRequest == null)
                runCatching { target.requestFocus() }
        } else if (returnToToggle && !galleryOpen) {
            withFrameNanos { }
            if (keyboardNavigation() && discover && !showSearch) {
                val back = runCatching { browseToggle.requestFocus() }.getOrDefault(false)
                if (!back) runCatching { discoveryChoices.requestFocus() }
            }
        }
        layoutTarget = null
        returnToToggle = false
    }

    LaunchedEffect(view, current?.id) {
        if (pendingGameId == current?.id) pendingGameId = null
    }
    LaunchedEffect(positions, pendingGameId) {
        val pending = pendingGameId
        if (pending != null && pending !in positions) pendingGameId = null
    }
    var covered by remember(searchInput) { mutableStateOf(false) }
    val focusedGameId = focusedGame?.takeIf { game -> rows[game.id]?.let(game::matches) == true }?.id
    val returningToTail = discoveryFeature && focusedGameId != null && focusedGameId != current?.id
    val returningToGame = covered && (focusedGameId == current?.id || returningToTail) &&
        current != null && keyboardNavigation()
    LaunchedEffect(view, active, current?.id, current?.addedAt, tileInput, loadingLibrary, filteringLibrary) {
        if (!active) {
            covered = true
            return@LaunchedEffect
        }
        if (loadingLibrary || filteringLibrary) return@LaunchedEffect
        val id = if (returningToTail) focusedGameId else current?.id
        covered = false
        if (returningToGame && id != null) {
            withFrameNanos { }
            if (!keyboardNavigation() || focusedGame?.id != id || fieldFocused || searchInput.focusRequest != null)
                return@LaunchedEffect
            if (focusedPrimary && runCatching { primaryFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            if (!discover && !scenic) {
                // Editing a score or recording a play may have sorted the edition off screen.
                // Reveal that exact edition before asking the lazy row for keyboard focus.
                revealOnLayout(id)
                return@LaunchedEffect
            }
            withTimeoutOrNull(500L) {
                val target = snapshotFlow { tileInput.requesters[id] }.filterNotNull().first()
                if (keyboardNavigation() && focusedGame?.id == id && !fieldFocused && searchInput.focusRequest == null) {
                    runCatching { target.requestFocus() }
                }
            }
        }
    }

    val selectGame: (String) -> Unit = { id ->
        // A queued key from an obsolete query can be refused by the workspace.
        // It must never leave the primary action waiting on an impossible selection.
        val moved = id != (pendingGameId ?: current?.id)
        if (enabled && id in positions && (moved || !discover && !localSelection) && onSelect(id)) {
            if (moved) {
                feedback.perform(FeelEvent.Selection)
                pendingGameId = id
            }
        }
    }
    val recordFocus: (String) -> Unit = { id ->
        if (enabled) {
            focusedGame = rows[id]?.let(::GalVersionSelection)
            focusedPrimary = false
            selectGame(id)
        }
    }
    // A repeat or confirm can arrive between selection and the next layout frame.
    fun selectedAction(block: (GalGame) -> Unit) {
        val game = current ?: return
        if (!enabled || draggingShelf || pendingGameId?.let { it != game.id } == true) return
        if (!discover && !localSelection && !onSelect(game.id)) return
        block(game)
    }

    BoxWithConstraints(modifier.fillMaxSize().background(GalNight).motionInputGate(active)
        .onKeyEvent { event ->
            if (!active || !showSearch || searchInput.composing || event.galShortcut ||
                (!android && platformKind != PlatformKind.DESKTOP)) false
            else when (event.key) {
                Key.Escape -> {
                    if (event.type == KeyEventType.KeyDown) searchKeys.add(event.key)
                    if (event.type == KeyEventType.KeyUp && searchKeys.remove(event.key)) {
                        if (imeVisible) keyboard?.hide() else closeSearch()
                    }
                    true
                }
                else -> false
            }
        }.onPreviewKeyEvent { event ->
            if (active && showSearch && !imeVisible && !searchInput.composing && !event.galShortcut &&
                (android || platformKind == PlatformKind.DESKTOP)) {
                if (event.key == Key.F6) {
                    if (event.type == KeyEventType.KeyDown) searchKeys.add(event.key)
                    if (event.type == KeyEventType.KeyUp && searchKeys.remove(event.key)) {
                        if (fieldFocused) enterResults() else runCatching { searchFocus.requestFocus() }
                    }
                    return@onPreviewKeyEvent true
                }
                if (fieldFocused && event.key == Key.DirectionDown && event.type == KeyEventType.KeyDown && enterResults()) {
                    return@onPreviewKeyEvent true
                }
            }
            if (event.galShortcut) tileInput.cancel()
            if (tileInput.isHeld(event.key) && (tileInput.focusedId == null || event.galShortcut)) {
                if (event.type == KeyEventType.KeyUp) tileInput.release(null, event.key)
                !event.galShortcut
            } else false
        }) {
        val contentInsets = screenFitContentInsets()
        val sceneInsets = if (showSearch) screenFitSceneInsets() else contentInsets
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val availableWidth = (maxWidth - with(density) {
            (sceneInsets.getLeft(density, direction) + sceneInsets.getRight(density, direction)).toDp()
        }).coerceAtLeast(0.dp)
        val availableHeight = (maxHeight - with(density) {
            (sceneInsets.getTop(density) + sceneInsets.getBottom(density)).toDp()
        }).coerceAtLeast(0.dp)
        val typeScale = density.fontScale.coerceAtLeast(1f)
        val compactLandscape = isCompactLandscapeViewport(availableWidth, availableHeight)
        val wideStage = availableWidth > availableHeight * 1.15f
        val short = availableHeight < 430.dp
        val side = when {
            compactLandscape -> if (availableWidth >= 760.dp) 18.dp else 14.dp
            availableWidth >= 1100.dp -> 38.dp
            availableWidth >= 680.dp -> 24.dp
            else -> 16.dp
        }
        val landscapeDock = wideStage && availableWidth >= 540.dp + 120.dp * (typeScale - 1f) &&
            availableHeight >= 202.dp * typeScale.coerceAtMost(1.5f)
        val desktopPreview = desktopLibrary && !scenic && current != null &&
            availableWidth >= 758.dp + 216.dp * (typeScale - 1f) && availableHeight >= 310.dp * typeScale.coerceAtMost(1.5f)
        // On a phone keep one results grid and one tap behaviour as the IME opens and closes.
        val compactSearch = android && showSearch && availableWidth < 900.dp * typeScale
        val splitCollection = desktopPreview ||
            !desktopLibrary && !scenic && !galleryOpen && !compactSearch && landscapeDock && current != null
        val selectionDock = collection && !scenic && !splitCollection && !showSearch && !showList &&
            current != null && availableHeight >= 562.dp * typeScale.coerceAtMost(1.5f)
        val hasStage = !discoveryFeature && current != null && (scenic || splitCollection && !desktopLibrary)
        val gridWidth = when {
            desktopPreview && showList -> (availableWidth * .44f).coerceIn(
                344.dp + 104.dp * (typeScale - 1f), 668.dp + 104.dp * (typeScale - 1f))
            desktopPreview -> (availableWidth * .46f).coerceIn(324.dp, 760.dp)
            splitCollection -> (availableWidth * .50f).coerceAtMost(720.dp)
            else -> availableWidth
        }
        val previewWidth = availableWidth - gridWidth
        val gridGutter = if (splitCollection) minOf(16.dp, side * .65f) else side
        val cardHeight = when {
            compactLandscape -> (availableHeight * .16f).coerceIn(48.dp, 62.dp)
            short -> (availableHeight * .20f).coerceIn(48.dp, 72.dp)
            landscapeDock -> (availableHeight * .135f).coerceIn(72.dp, 108.dp)
            else -> (availableWidth * .28f).coerceIn(76.dp, 150.dp)
        }
        val shelfHeight = if (games.size < 2) 0.dp else cardHeight + when {
            compactLandscape -> 8.dp
            short -> 12.dp
            else -> 20.dp
        }
        val gridGap = if (compactLandscape) 8.dp else 12.dp
        val gridRoom = gridWidth - gridGutter * 2
        val gridMinWidth = when {
            discover -> {
                // Keep two legible tiles while there is room. At a large font scale fall back
                // to one column with a bounded picture instead of stretching it to a full page.
                val ideal = (if (compactLandscape) 116.dp else if (galleryOpen) 152.dp else 138.dp) +
                    34.dp * (typeScale - 1f)
                val pair = (gridRoom - gridGap) / 2 - 1.dp
                if (pair >= 122.dp + 30.dp * (typeScale - 1f)) minOf(ideal, pair) else ideal
            }
            collection || !scenic -> {
                val pair = (gridRoom - gridGap) / 2 - 1.dp
                val ideal = (if (compactLandscape) 138.dp else if (desktopPreview) 160.dp else 148.dp) +
                    54.dp * (typeScale - 1f)
                if (pair >= 120.dp + 46.dp * (typeScale - 1f)) minOf(ideal, pair) else ideal
            }
            else -> 108.dp
        }
        val gridHeight = when {
            discover -> null
            compactLandscape -> (availableHeight * .33f).coerceIn(80.dp, 144.dp)
            else -> null
        }
        val gridColumns = with(density) {
            val px = gridWidth.roundToPx() - 2 * gridGutter.roundToPx() + gridGap.roundToPx()
            (px / (gridMinWidth.roundToPx() + gridGap.roundToPx()).coerceAtLeast(1)).coerceAtLeast(1)
        }
        val safeBottom = contentInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
        val discoveryLayout = if (discover && !showSearch) galDiscoveryLayout(
            availableWidth - side * 2, short, onPicks != null, catalogue.offline) else null
        // A single fixed row leaves room for the results. Below that budget the
        // same controls remain available in the header's library management panel.
        val roomForRail = availableHeight >= (if (showSearch) 304.dp else 280.dp) * typeScale.coerceAtMost(1.5f)
        val libraryCriteria: List<String> = remember(view, libraryFilter, recentScope) {
            if (discover) emptyList() else buildList {
                if (recent && recentScope != GalRecentScope.ALL) add(recentScope.title)
                for ((label, _) in libraryFilter.refinements(includeStatus = true)) add(label)
            }
        }
        val collapsed = !discover && (!roomForRail || !collection && !recent)

        val stride = if (scenic && !discoveryFeature || showList) 1 else gridColumns
        val forward = if (direction == LayoutDirection.Rtl) -1 else 1
        ObserveGalController(enabled && tileInput.menuId == null) { action ->
            if (showSearch) {
                if (action == GalControllerAction.BACK) {
                    if (imeVisible) keyboard?.hide() else closeSearch()
                }
                return@ObserveGalController
            }
            val featured = if (discoveryFeature) catalogue.deck.visible else emptyList()
            if (featured.isNotEmpty() && action != GalControllerAction.BACK) {
                val feed = homeFeed
                if (feed != null && (feed.firstVisibleItemIndex > 0 || feed.firstVisibleItemScrollOffset > 0)) {
                    feed.requestScrollToItem(0)
                    return@ObserveGalController
                }
            }
            when (action) {
                GalControllerAction.BACK -> if (galleryOpen) setDiscoveryCatalogue(false) else onControllerBack()
                // Confirming a library row has the same meaning as Enter. Only the
                // dedicated launcher and labelled play controls dispatch a runner.
                GalControllerAction.CONFIRM -> selectedAction(if (collection || recent) openDetails else stagePrimary)
                else -> if (!draggingShelf && current != null) {
                    val origin = pendingGameId ?: current.id
                    val from = if (featured.isEmpty()) positions[origin] ?: currentIndex
                        else featured.indexOf(origin).takeIf { it >= 0 } ?: return@ObserveGalController
                    val rowsPerStep = if (featured.isEmpty()) stride else 1
                    val step = when (action) {
                        GalControllerAction.LEFT -> -forward
                        GalControllerAction.RIGHT -> forward
                        GalControllerAction.UP -> -rowsPerStep
                        else -> rowsPerStep
                    }
                    val id = if (featured.isEmpty()) games.getOrNull(from + step)?.id else featured.getOrNull(from + step)
                    if (id != null) {
                        selectGame(id)
                        if (discover && featured.isEmpty() && pendingGameId == id) revealOnLayout(id)
                    } else if (featured.isNotEmpty() && action == GalControllerAction.DOWN && pendingGameId == null) {
                        // Even a single poster needs a gamepad path into the visible directory.
                        val next = games.firstOrNull { it.id !in featured }
                        if (next != null) setDiscoveryCatalogue(true, next.id)
                    }
                }
            }
        }

        // A tab change updates the indicator and content in place. Do not animate
        // the whole toolbar again on every tab, restored section or keyboard visit.
        var visited by rememberSaveable { mutableStateOf(false) }
        val firstVisit = remember { !visited }
        if (active && !visited) SideEffect { visited = true }
        val stageScene = if (firstVisit) rememberSceneArrival(Unit, active) else null
        val scene = rememberHazeState()
        val liveGlass = hasStage && active && !accessibility.increaseContrast && !accessibility.reduceTransparency &&
            !MangaHazeRuntime.isLowRamDevice
        val animateBrowse = discover && active && !accessibility.touchExploration
        val browseArrival = galPaneArrival(galleryOpen, if (galleryOpen) 1 else 0, 12.dp, animateBrowse)
        val stageOpacity = animateFloatAsState(if (hasStage) 1f else 0f,
            if (animateBrowse && LocalMotionEnabled.current) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
            label = "gal-browse-stage-art")
        val retiringArt by remember(stageOpacity) { derivedStateOf { stageOpacity.value > 0f } }
        if (current != null && (hasStage || retiringArt)) {
            val startInset = with(density) {
                val pixels = if (direction == LayoutDirection.Ltr) contentInsets.getLeft(density, direction)
                    else contentInsets.getRight(density, direction)
                pixels.toDp()
            }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = stageOpacity.value }
                .then(if (liveGlass) Modifier.mangaHazeSource(scene) else Modifier).background(GalNight)) {
                val artworkFrame = if (splitCollection) Modifier.align(Alignment.CenterStart)
                    .width(previewWidth + startInset).fillMaxHeight() else Modifier.fillMaxSize()
                GalStageBackdrop(current, tileInput, wideStage, compactLandscape, splitCollection, highContrast, artworkFrame,
                    admit = hasStage)
            }
        }

        Column(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            // Only a focused game owns navigation keys. Search keeps normal editing semantics.
            val focused = tileInput.focusedId
            if (!enabled || draggingShelf || event.galShortcut || focused == null || games.isEmpty())
                return@onPreviewKeyEvent false
            val featured = if (discoveryFeature) catalogue.deck.visible else emptyList()
            if (featured.isNotEmpty() && focused !in featured) return@onPreviewKeyEvent false
            val count = if (featured.isEmpty()) games.size else featured.size
            val jump = if (featured.isNotEmpty()) count else stride * (if (scenic && !discoveryFeature || showList) 6 else 3)
            val advance = when (event.key) {
                Key.MoveHome -> -count
                Key.MoveEnd -> count
                Key.PageUp -> -jump
                Key.PageDown -> jump
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) {
                tileInput.cancel()
                val origin = pendingGameId ?: focused
                val from = if (featured.isEmpty()) positions[origin] ?: currentIndex else featured.indexOf(origin)
                if (from < 0) return@onPreviewKeyEvent false
                val target = (from + advance).coerceIn(0, count - 1)
                val id = if (featured.isEmpty()) games[target].id else featured[target]
                revealOnLayout(id)
                selectGame(id)
            }
            true
        }) {
            val zonePicker = if (platformKind == PlatformKind.DESKTOP && !LocalDesktopExteriorNavigationActive.current)
                desktopProfileNavigation else null
            val captionInset = if (dev.mangaflow.ui.LocalDesktopWindowControlsPresent.current &&
                platformKind == PlatformKind.DESKTOP) (122.dp - side).coerceAtLeast(0.dp) else 0.dp
            GalStageHeader(
                desktopPicker = zonePicker,
                view = view,
                searchInput = searchInput,
                showSearch = showSearch,
                wide = wideStage,
                short = short,
                compactLandscape = compactLandscape,
                availableWidth = (availableWidth - captionInset).coerceAtLeast(0.dp),
                busy = busy,
                side = side,
                active = active,
                searchFocus = searchFocus,
                onSearchFocus = { fieldFocused = it },
                resultCount = games.size.takeUnless { filteringLibrary || loadingLibrary },
                returningToGame = returningToGame,
                hasArtwork = hasStage,
                backdrop = scene.takeIf { liveGlass },
                highContrast = highContrast,
                libraryCriteria = libraryCriteria, collapsed = collapsed,
                onSourceTools = {
                    releaseSearchInput()
                    onSourceTools(collapsed && libraryCriteria.isNotEmpty())
                },
                onClearLibrary = {
                    if (recent) onRecentScope(GalRecentScope.ALL)
                    onLibraryFilter(GalLibraryFilter(sort = libraryFilter.sort))
                },
                discoveryLayout = discoveryLayout,
                runningActions = runningActions,
                runningCount = runningCount,
                onRunningGames = onRunningGames,
                onRecentGames = onRecentGames,
                onPicks = onPicks,
                galleryOpen = galleryOpen,
                listLayout = listLayout,
                onSwitchLayout = if (collection && !scenic && !showSearch) ({
                    revealOnLayout(current?.id?.takeIf { localSelection && keyboardNavigation() })
                    listLayout = !listLayout
                    feedback.perform(FeelEvent.Selection)
                }) else null,
                browseToggle = browseToggle,
                onToggleGallery = if (galleryOpen || discoveryFeature && current?.hasDiscoveryArt == true && catalogue.deck.hasPoster)
                    ({ setDiscoveryCatalogue(!galleryOpen) }) else null,
                onNavigate = { releaseSearchInput(); onNavigate() },
                onView = { target ->
                    if (target != view) {
                        if (showSearch) releaseSearchInput()
                        onView(target)
                    }
                },
                onSubmit = { term ->
                    if (discover && term.isNotBlank()) catalogue.onSubmit(term)
                    releaseSearchInput()
                },
                onImport = onImport,
                onDownloads = onDownloads, onCalendar = onCalendar, onRankings = onRankings,
                onOpenSearch = ::openSearch,
                onCloseSearch = closeSearch,
                modifier = Modifier.padding(end = captionInset).sceneArrival(stageScene, 0, (-8).dp).onFocusChanged {
                    if (it.hasFocus) {
                        focusedPrimary = false
                        focusedGame = null
                    }
                }.focusGroup().windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            )

            if (discover && discoveryLayout?.compact != true) {
                MaterialTheme(colorScheme = GalCatalogColors) {
                    GalCatalogueRail(catalogue, games.size, sourceStatus, openTools, onRefreshSources, enabled,
                        Modifier.fillMaxWidth().windowInsetsPadding(contentInsets.only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = side))
                }
            }
            // Keep the same controls and focus owners when changing between the poster,
            // filtered grid and empty state, including while a provider is responding.
            if (discoveryLayout != null) {
                GalDiscoveryHeading(discoveryLayout, catalogue, catalogCards, discoveryFilter, games.size, enabled,
                    onFilter = { next ->
                        focusedGame = null
                        focusedPrimary = false
                        layoutTarget = null
                        returnToToggle = false
                        feedback.perform(FeelEvent.Selection)
                        onDiscoveryFilter(next)
                    }, if (catalogue.offline) catalogue.onLocalGames else onRecentGames,
                    onPicks, onCalendar, onRankings, sourceStatus, openTools, onRefreshSources,
                    Modifier.fillMaxWidth().windowInsetsPadding(contentInsets.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = side).focusRequester(discoveryChoices).onFocusChanged {
                            if (it.hasFocus) {
                                focusedPrimary = false
                                focusedGame = null
                            }
                        }.focusGroup())
            }
            if ((collection || recent) && !loadingLibrary && roomForRail) {
                GalCollectionRail(view, statusCounts, libraryFilter, enabled, onLibraryFilter, scene.takeIf { liveGlass },
                    recentScope, recentCounts, onRecentScope, filteringLibrary,
                    onRefine = {
                        releaseSearchInput()
                        onSourceTools(true)
                    },
                    onShelf = if (showSearch) null else when (view) {
                        GalView.LIBRARY -> onPicks
                        GalView.RECENT -> onRecentGames
                        else -> null
                    },
                    modifier = Modifier.fillMaxWidth().windowInsetsPadding(contentInsets.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = side).sceneArrival(stageScene, 1).onFocusChanged {
                            if (it.hasFocus) {
                                focusedPrimary = false
                                focusedGame = null
                            }
                        }.focusGroup())
            }
            if (discover && showSearch && query.isBlank() && catalogue.range.sources.isNotEmpty()) {
                val frame = Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(safeBottom).padding(horizontal = side)
                MaterialTheme(colorScheme = GalCatalogColors) {
                    GalCatalogueDraft(catalogue, enabled, onSubmit = { term ->
                        catalogue.onSubmit(term)
                        if (android) releaseSearchInput() else if (keyboardNavigation()) searchFocus.requestFocus()
                    }, onFill = { term ->
                        searchInput.replace(term)
                        if (searchFocus.requestFocus() && android) keyboard?.show()
                    }, modifier = frame.then(emptyGroup))
                }
                return@Column
            }
            if (current == null) {
                val noMatches = refinedDiscovery && catalogCards?.games?.isNotEmpty() == true
                val manageSources = discover && !noMatches && (catalogue.range.sources.isEmpty() ||
                    catalogue.failed > 0 && onRetryEmpty == null)
                val needsSearch = discover && !showSearch && !manageSources && catalogue.sourceCount == 0
                val message = if (noMatches) "已载入的作品中暂无「${discoveryFilter.title}」" else emptyMessage
                GalStageEmpty(view, query, !enabled, loadingLibrary || filteringLibrary, message, compactLandscape,
                    if (manageSources) openTools else null, if (needsSearch) ::openSearch else null,
                    onImport, { searchInput.replace("") }, { onView(GalView.LIBRARY) }, if (noMatches) null else onRetryEmpty,
                    if (noMatches) ({ onDiscoveryFilter(GalDiscoveryFilter.ALL) }) else onClearFilters,
                    if (noMatches) "查看全部目录" else clearFiltersLabel, onExpandSearch,
                    if (discover && catalogue.connectionIssue) catalogue.onLocalGames else null,
                    Modifier.weight(1f).fillMaxWidth().sceneArrival(stageScene, 2)
                        .windowInsetsPadding(safeBottom).padding(horizontal = side).then(emptyGroup)
                        .dismissSearchKeyboardOnScroll(showSearch && active))
                return@Column
            }

            @Composable
            fun Caption(
                frame: Modifier, dock: Boolean = false, heroTitleWidth: Dp? = null,
                featureFrame: DiscoveryFrame? = null, gameIndex: Int = currentIndex, gameCount: Int = games.size,
            ) {
                val card = tileInput.card(current.id)
                val candidate = card?.quickLaunch
                val shortcut = if (candidate == null || !mediaActive.value || !LocalGalFeatureVisible.current) null
                    else installedAction(candidate)
                GalStageTitle(
                    game = current,
                    gameIndex = gameIndex,
                    gameCount = gameCount,
                    dock = dock,
                    primaryFocus = primaryFocus,
                    onPrimaryFocus = {
                        if (keyboardNavigation()) {
                            focusedPrimary = true
                            focusedGame = GalVersionSelection(current)
                        }
                    },
                    inlineActions = !discoveryFeature && !landscapeDock && wideStage && short && !desktopPreview &&
                        availableWidth >= 450.dp * typeScale,
                    short = short && !discoveryFeature,
                    compactTitleSize = when {
                        featureFrame != null -> featureFrame.titleSize
                        dock -> 18.sp
                        compactLandscape -> if (landscapeDock) 25.sp else 19.sp
                        desktopPreview && availableWidth < 1060.dp -> 27.sp
                        else -> null
                    },
                    titleLines = if (!dock && (discoveryFeature || !short || landscapeDock && availableHeight >= 288.dp && typeScale <= 1.4f)) 2 else 1,
                    showMetadata = discoveryFeature || !short || !discover && availableHeight >= 310.dp && typeScale <= 1.4f,
                    showSynopsis = if (featureFrame != null) !featureFrame.compact && featureFrame.height >= 254.dp * typeScale
                        else !dock && landscapeDock && availableHeight >= (if (desktopPreview) 680.dp else 460.dp) * typeScale,
                    busy = !enabled || draggingShelf || pendingGameId?.let { it != current.id } == true,
                    discover = discover,
                    primaryAction = primaryAction(current, true),
                    heroTitleWidth = heroTitleWidth,
                    feature = card?.takeIf { discoveryFeature },
                    activityScope = if (recent) recentScope else GalRecentScope.ALL,
                    shelfLabel = shelfLabels[current.id],
                    onPlay = { selectedAction(stagePrimary) },
                    installedRelease = candidate?.takeIf { shortcut != null },
                    installedAction = shortcut,
                    editionCount = card?.editions ?: 0,
                    onVersions = { selectedAction(currentVersions.value) },
                    onPlayInstalled = { local -> selectedAction { releaseSearchInput(); onPlayInstalled(local) } },
                    onDetails = if (!discover && (dock || desktopLibrary || current.hasGalLaunchTarget() || current.browserPlayable ||
                        current.hidden && current.storedGalOnlineGame() != null)) ({ selectedAction(openDetails) }) else null,
                    onToggleFavorite = { selectedAction(onToggleFavorite) },
                    modifier = frame.sceneArrival(stageScene, 2),
                )
            }

            if (discoveryFeature) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().then(browseArrival).windowInsetsPadding(safeBottom)) {
                    // Measure after the actual header, filter tools and system insets. The first
                    // directory row keeps all its columns, even on a short first response.
                    val contentWidth = (maxWidth - side * 2).coerceAtLeast(1.dp)
                    val pictureLimit = when {
                        compactLandscape -> (maxHeight * .56f).coerceIn(88.dp, 156.dp)
                        gridColumns == 1 -> 226.dp
                        else -> null
                    }
                    val cell = (contentWidth - gridGap * (gridColumns - 1)) / gridColumns
                    // Match GalCover's jacket, two title lines, byline and vertical padding.
                    // Leave enough room for the grid's leading inset and inter-row gap too.
                    val rowHeight = (pictureLimit ?: cell / .73f) + 18.dp + 58.dp * typeScale
                    val budget = maxHeight - rowHeight - 32.dp
                    val normal = discoveryFrame(contentWidth, maxHeight, typeScale)
                    val frame = if (budget >= normal.height) normal else normal.copy(height = budget.coerceAtLeast(0.dp))
                    val coverStrip = (frame.jacketHeight * .34f).coerceIn(52.dp, 84.dp)
                    val title = with(density) { frame.titleSize.toDp() } * 2.46f
                    val caption = title + 22.dp * typeScale + 66.dp
                    val stacked = frame.compact && contentWidth < 154.dp + 128.dp * typeScale
                    val minimum = when {
                        stacked -> frame.jacketHeight.coerceIn(106.dp, 164.dp) + caption + 24.dp
                        frame.compact -> caption + 28.dp
                        else -> caption + 48.dp
                    }
                    val canShowStrip = budget >= maxOf(minimum, frame.height) + coverStrip + 6.dp
                    val capacity = minOf(games.size - gridColumns, when {
                        budget < minimum || contentWidth < 224.dp * typeScale -> 0
                        frame.sideIndex && frame.height >= 168.dp * typeScale ->
                            (frame.height / (56.dp * typeScale)).toInt().coerceAtMost(5)
                        !canShowStrip -> 1
                        frame.compact -> 3
                        else -> 4
                    })
                    localPanes.SaveableStateProvider("discover:${catalogue.catalogueName}") {
                        val feed = rememberLazyGridState()
                        // An origin can refer to an authenticated provider. Persist only
                        // the numeric grid position, never that provider id.
                        val last = remember(feed, catalogue.deck) { mutableStateOf<String?>(null) }
                        val atStart by remember(feed) { derivedStateOf {
                            !feed.isScrollInProgress && feed.firstVisibleItemIndex == 0 && feed.firstVisibleItemScrollOffset == 0
                        } }
                        val deck = catalogue.deck
                        val expand = active && atStart && focusedGameId == null && !draggingShelf && tileInput.menuId == null
                        val featuredGames = remember(deck, games, catalogCards, current.id, capacity, expand, canShowStrip) {
                            val picks = deck.arrange(games, current, catalogCards, capacity, expand)
                            if (picks.size == 2 && !canShowStrip) listOf(current) else picks
                        }
                        val featurePositions = remember(featuredGames) {
                            featuredGames.withIndex().associate { it.value.id to it.index }
                        }
                        val remaining = remember(games, featurePositions) {
                            if (featurePositions.isEmpty()) games else games.filterNot { it.id in featurePositions }
                        }
                        val featuredIndex = featurePositions[current.id] ?: 0
                        val indexAtSide = frame.sideIndex && featuredGames.size >= 3
                        val heroHeight = if (indexAtSide) maxOf(minOf(frame.height, 322.dp * typeScale),
                            56.dp * typeScale * featuredGames.size) else frame.height
                        SideEffect { deck.presented(featuredGames, catalogCards) }
                        DisposableEffect(feed) {
                            homeFeed = feed
                            onDispose { if (homeFeed === feed) homeFeed = null }
                        }
                        val poster: (@Composable () -> Unit)? = if (featuredGames.isEmpty()) null else ({
                            val artInteraction = remember(current.id) { MutableInteractionSource() }
                            val hovered by artInteraction.collectIsHoveredAsState()
                            var artFocused by remember { mutableStateOf(false) }
                            val canChoose = enabled && !draggingShelf && tileInput.menuId == null
                            val posterInteraction = remember { MutableInteractionSource() }
                            val posterHovered by posterInteraction.collectIsHoveredAsState()
                            var posterFocused by remember { mutableStateOf(false) }
                            var pressed by remember { mutableStateOf(false) }
                            var lastContact by remember { mutableStateOf(0L) }
                            val window = LocalWindowInfo.current
                            val lifecycle = LocalLifecycleOwner.current.lifecycle
                            val life by lifecycle.currentStateAsState()
                            val inputs = LocalPlatformAccessibilityPreferences.current
                            val rotation = LocalMotionEnabled.current && !inputs.touchExploration
                            val canRotate by rememberUpdatedState(rotation && enabled && atStart && tileInput.focusedId == null && !keyboardNavigation() &&
                                !draggingShelf && tileInput.menuId == null && !posterHovered && !hovered &&
                                !posterFocused && !artFocused && !pressed &&
                                pendingGameId == null && featuredGames.size > 1 &&
                                life.isAtLeast(Lifecycle.State.RESUMED) && window.isWindowFocused)
                            val latestOrder by rememberUpdatedState(featuredGames.map(GalGame::id))
                            val latestSelect by rememberUpdatedState(onSelect)
                            LaunchedEffect(current.id, featuredGames.map(GalGame::id), lastContact, canRotate) {
                                if (canRotate) {
                                    val order = latestOrder
                                    val oldId = current.id
                                    val contact = lastContact
                                    delay(6_000L)
                                    if (!canRotate || pressed || lastContact != contact || latestOrder != order || !window.isWindowFocused)
                                        return@LaunchedEffect
                                    val index = order.indexOf(oldId)
                                    val next = order.getOrNull((index + 1) % order.size)
                                    if (index >= 0 && next != null && latestSelect(next)) pendingGameId = next
                                }
                            }
                            val observePoster = Modifier.hoverable(posterInteraction)
                                .onFocusChanged { posterFocused = it.hasFocus }.focusGroup()
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                        pressed = true
                                        try {
                                            do { val event = awaitPointerEvent(PointerEventPass.Final) }
                                            while (event.changes.any { it.pressed })
                                        } finally {
                                            lastContact++
                                            pressed = false
                                        }
                                    }
                                }
                            fun step(delta: Int): Boolean {
                                if (!canChoose) return false
                                val from = featurePositions[pendingGameId ?: current.id] ?: return false
                                val next = featuredGames.getOrNull(from + delta) ?: return false
                                selectGame(next.id)
                                return true
                            }
                            val navigation = Modifier.galFeatureNavigation(
                                current.id, featurePositions, featuredIndex, canChoose, direction == LayoutDirection.Rtl, ::step)
                            val openArt = Modifier.onFocusChanged { artFocused = it.isFocused }
                                .then(when {
                                    artFocused -> Modifier.border(2.dp, GalAccent, RoundedCornerShape(14.dp))
                                    hovered && canChoose -> Modifier.border(1.dp, GalAccent.copy(alpha = .62f), RoundedCornerShape(14.dp))
                                    else -> Modifier
                                }).then(navigation).clickable(
                                enabled = canChoose,
                                interactionSource = artInteraction, indication = null, role = Role.Button,
                                onClickLabel = "查看《${current.title}》详情",
                            ) { selectedAction(openDetails) }.motionPress(artInteraction,
                                enabled = enabled && !draggingShelf, pressedScale = .993f)
                            Column(Modifier.fillMaxWidth().then(observePoster)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(frame.gap * .6f)) {
                                GalDiscoveryHero(current, tileInput.card(current.id)?.images, frame, heroHeight, Modifier.weight(1f),
                                    art = { placement, tone ->
                                        GalStageBackdrop(current, tileInput, wide = true, compactLandscape = false,
                                            collectionPreview = true, highContrast = highContrast,
                                            modifier = placement.then(openArt), discovery = true, tone = tone)
                                    },
                                    caption = { placement, titleWidth ->
                                        Caption(placement, heroTitleWidth = titleWidth, featureFrame = frame,
                                            gameIndex = featuredIndex, gameCount = featuredGames.size)
                                    },
                                )
                                if (indexAtSide) GalDiscoveryIndex(featuredGames, current.id, enabled, tileInput, selectGame,
                                    recordFocus, openDetails, heroHeight, Modifier.width(frame.indexWidth))
                            }
                            if (featuredGames.size > 1 && !indexAtSide) {
                                BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                                    // Keep the artwork strip free of manual arrow controls; its tiles, swipe and keyboard still select entries.
                                    val room = constraints.maxWidth
                                    val gap = with(density) { 6.dp.roundToPx() }
                                    val minimum = with(density) { 48.dp.roundToPx() }.coerceAtLeast(1)
                                    val cells = ((room + gap) / (minimum + gap)).coerceIn(1, featuredGames.size)
                                    val target = with(density) { (coverStrip * 1.75f).roundToPx() }
                                    val pixels = ((room + gap) / cells - gap).coerceIn(1, target.coerceAtLeast(1))
                                    val cellWidth = with(density) { pixels.toDp() }
                                    val bandWidth = with(density) { (pixels * cells + gap * (cells - 1)).toDp() }
                                    val bandHeight = minOf(coverStrip, (cellWidth * .80f).coerceAtLeast(48.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        GalCoverShelf(featuredGames, current.id, featuredIndex, bandHeight, 0.dp, short = true,
                                            compactLandscape = true, wideTiles = true, enabled = enabled,
                                            tileInput = tileInput, onSelect = selectGame, onKeyboardFocus = recordFocus,
                                            onDragChanged = { draggingShelf = it }, onDetails = openDetails,
                                            modifier = Modifier.width(bandWidth), cellWidth = cellWidth)
                                    }
                                }
                            }
                            }
                        })
                        GalGameGrid(remaining, current.id, if (poster == null) currentIndex else 0,
                            side, gridMinWidth, gridGap, null, feed, last, enabled,
                            tileInput, onSelect = {}, onKeyboardFocus = { id ->
                                focusedGame = rows[id]?.let(::GalVersionSelection)
                                focusedPrimary = false
                            }, onDetails = openDetails, previewFirst = false, local = false,
                            selectedOrigin = if (poster == null) catalogue.selectedOrigin else null,
                            pictureLimit = pictureLimit,
                            modifier = Modifier.fillMaxSize(), revealSelected = poster == null && targetAfterLayout == current.id,
                            intro = poster)
                    }
                }
            } else if (!scenic) {
                val latestGrid by rememberUpdatedState<@Composable (Modifier) -> Unit> { frame ->
                    val layout = "$showList:${libraryFilter.sort.name}"
                    @Composable
                    fun Browser(local: GalLocalPosition? = null) {
                        if (showList) {
                            val (state, last) = rememberGalLocalViewport<LazyListState>(
                                checkNotNull(local), games, positions, currentIndex, layout,
                                create = { index, offset -> LazyListState(index, offset) },
                                location = { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset },
                            )
                            GalGameList(games, current.id, currentIndex, gridGutter, compactLandscape, splitCollection || selectionDock,
                                enabled, tileInput, selectGame, recordFocus, primaryAction, stagePrimary, openDetails, frame,
                                state, last, recentScope = recentScope.takeIf { recent }, explicitSelection = localSelection,
                                revealSelected = targetAfterLayout == current.id)
                        } else {
                            val position = catalogue.position.takeIf { discover && showSearch }
                            val (state, last) = when {
                                local != null -> rememberGalLocalViewport<LazyGridState>(
                                    local, games, positions, currentIndex, layout,
                                    create = { index, offset -> LazyGridState(index, offset) },
                                    location = { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset },
                                )
                                position != null -> remember(position) {
                                    LazyGridState(position.index, position.offset) to mutableStateOf(position.lastSelection)
                                }
                                else -> rememberLazyGridState(currentIndex) to
                                    remember(catalogue.deck) { mutableStateOf<String?>(null) }
                            }
                            if (position != null && catalogCards != null) key(position, state) {
                                GalSearchViewport(position, state, last, catalogCards, catalogue.selectedOrigin,
                                    waiting = catalogue.waiting > 0, enabled = enabled)
                            }
                            GalGameGrid(games, current.id, currentIndex, gridGutter, gridMinWidth, gridGap, gridHeight,
                                state, last, enabled, tileInput, selectGame, recordFocus, openDetails,
                                previewFirst = splitCollection || selectionDock, local = !discover,
                                selectedOrigin = if (discover) catalogue.selectedOrigin else current.id.takeIf { localSelection },
                                pictureLimit = when {
                                    !discover && gridHeight != null -> gridHeight
                                    !discover && gridColumns == 1 -> minOf(218.dp, availableHeight * .36f)
                                    !discover -> null
                                    compactLandscape -> (availableHeight * .40f).coerceIn(88.dp, 156.dp)
                                    gridColumns == 1 -> 226.dp
                                    else -> null
                                }, modifier = frame, revealSelected = targetAfterLayout == current.id)
                        }
                    }
                    when {
                        galleryOpen -> localPanes.SaveableStateProvider("catalogue:${catalogue.catalogueName}") { Browser() }
                        discover -> Browser()
                        else -> {
                            val pane = libraryFilter.paneKey(view, recentScope)
                            val position = rememberGalLocalPosition(searchInput, pane, libraryFilter, view)
                            if (position.privatePane) key(position, layout) { Browser(position) }
                            else localPanes.SaveableStateProvider("$pane:$layout") { Browser(position) }
                        }
                    }
                }
                val placeGrid = remember { movableContentOf<Modifier> { frame -> latestGrid(frame) } }
                Row(Modifier.weight(1f).fillMaxWidth().then(browseArrival).windowInsetsPadding(safeBottom)
                    .dismissSearchKeyboardOnScroll(showSearch && active)) {
                    if (desktopPreview) {
                        placeGrid(Modifier.width(gridWidth).fillMaxHeight())
                        // The roster and selected work scroll independently. Give the launcher first claim
                        // on real space after the desktop shell, then let the picture take the remaining area.
                        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()
                            .padding(start = 8.dp, end = side, top = 10.dp, bottom = 14.dp)) {
                            val picture = !current.artwork.isNullOrBlank() || !current.cover.isNullOrBlank()
                            val showImage = picture && maxHeight >= 232.dp * typeScale.coerceAtMost(1.5f)
                            val copyLimit = if (showImage) maxHeight * .58f else maxHeight
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
                                if (showImage) GalStageBackdrop(current, tileInput, wide = true, compactLandscape = false,
                                    collectionPreview = true, highContrast = highContrast,
                                    modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)))
                                Caption(Modifier.fillMaxWidth().heightIn(max = copyLimit)
                                    .verticalScroll(rememberScrollState(), reverseScrolling = true)
                                    .padding(horizontal = 4.dp, vertical = 4.dp))
                            }
                        }
                    } else if (selectionDock) {
                        // A tap previews. The persistent action below the collection follows that exact ID.
                        Column(Modifier.fillMaxSize()) {
                            placeGrid(Modifier.weight(1f).fillMaxWidth())
                            Caption(Modifier.fillMaxWidth().heightIn(max = availableHeight * .34f)
                                .background(Brush.verticalGradient(listOf(GalPanel, GalNight)))
                                .verticalScroll(rememberScrollState(), reverseScrolling = true)
                                .padding(horizontal = side, vertical = 10.dp), dock = true)
                        }
                    } else {
                        if (splitCollection && !desktopLibrary) {
                            Box(Modifier.width(previewWidth).fillMaxHeight(), contentAlignment = Alignment.BottomStart) {
                                Caption(Modifier.fillMaxWidth().galStageFooterShade(0.dp, false, highContrast)
                                    .verticalScroll(rememberScrollState(), reverseScrolling = true)
                                    .padding(horizontal = side, vertical = if (short) 8.dp else 24.dp))
                            }
                        }
                        placeGrid(Modifier.weight(1f).fillMaxHeight())
                    }
                }
            } else {
                val latestShelf by rememberUpdatedState<@Composable (Modifier) -> Unit> { frame ->
                    GalCoverShelf(games, current.id, currentIndex, cardHeight, if (landscapeDock) 3.dp else side, short,
                        compactLandscape, landscapeDock, enabled, tileInput, selectGame, recordFocus,
                        { draggingShelf = it }, openDetails,
                        frame.sceneArrival(stageScene.takeUnless { draggingShelf }, 4, 16.dp))
                }
                val placeShelf = remember { movableContentOf<Modifier> { frame -> latestShelf(frame) } }
                Box(Modifier.weight(1f).fillMaxWidth().then(browseArrival).windowInsetsPadding(safeBottom),
                    contentAlignment = Alignment.BottomStart) {
                    if (landscapeDock) {
                        // The title and work picker share the lower edge. Nothing covers the centre of the scene.
                        Row(Modifier.fillMaxWidth().galStageFooterShade(0.dp, true, highContrast)
                            .padding(start = side, end = side, bottom = if (short) 8.dp else 22.dp),
                            horizontalArrangement = Arrangement.spacedBy(side),
                            verticalAlignment = Alignment.Bottom) {
                            val captionFrame = if (shelfHeight > 0.dp) Modifier.weight(.48f)
                                else Modifier.width(minOf(availableWidth * .62f, 720.dp))
                            Caption(captionFrame.verticalScroll(rememberScrollState(), reverseScrolling = true)
                                .padding(vertical = 4.dp))
                            if (shelfHeight > 0.dp) {
                                Row(Modifier.weight(.52f), verticalAlignment = Alignment.CenterVertically) {
                                    val index = currentIndex
                                    val showArrows = platformKind == PlatformKind.DESKTOP && availableWidth >= 720.dp
                                    val rtl = direction == LayoutDirection.Rtl
                                    if (showArrows) GalStageStep(previous = true, rtl = rtl,
                                        enabled = enabled && !draggingShelf && index > 0) { selectGame(games[index - 1].id) }
                                    placeShelf(Modifier.weight(1f))
                                    if (showArrows) GalStageStep(previous = false, rtl = rtl,
                                        enabled = enabled && !draggingShelf && index in 0 until games.lastIndex) {
                                        selectGame(games[index + 1].id)
                                    }
                                }
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().galStageFooterShade(shelfHeight, wideStage, highContrast)) {
                            Box(Modifier.weight(1f, fill = false).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
                                Caption(Modifier.widthIn(max = 610.dp).fillMaxWidth()
                                    .verticalScroll(rememberScrollState(), reverseScrolling = true)
                                    .padding(horizontal = side, vertical = if (short) 5.dp else 12.dp))
                            }
                            if (shelfHeight > 0.dp) placeShelf(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

private fun GalLibraryFilter.refinements(includeStatus: Boolean) = buildList<Pair<String, GalLibraryFilter>> {
    if (visibility != GalLibraryVisibility.VISIBLE)
        add(visibility.title to withVisibility(GalLibraryVisibility.VISIBLE))
    if (period != GalHistoryPeriod.ALL) add(period.title to copy(period = GalHistoryPeriod.ALL))
    if (includeStatus) status?.let { add(it.title to copy(status = null)) }
    if (link != GalLibraryLink.ALL) add(link.title to copy(link = GalLibraryLink.ALL))
    if (activity != GalLibraryActivity.ALL) add(activity.title to copy(activity = GalLibraryActivity.ALL))
    origin?.let { add(it.title to copy(origin = null)) }
    tag?.let { add(it to copy(tag = null)) }
    engine?.let { add(it.title to copy(engine = null)) }
}

@Composable
private fun GalCollectionRail(
    view: GalView, counts: Map<GalPlayStatus, Int>, filter: GalLibraryFilter, enabled: Boolean,
    onChange: (GalLibraryFilter) -> Unit, backdrop: HazeState?,
    recentScope: GalRecentScope, recentCounts: List<Int>, onRecentScope: (GalRecentScope) -> Unit,
    filteringLibrary: Boolean,
    onRefine: () -> Unit,
    onShelf: (() -> Unit)?,
    modifier: Modifier,
) {
    val states = remember(filter.status) {
        val quick = listOf(null, GalPlayStatus.WANT_TO_PLAY, GalPlayStatus.PLAYING, GalPlayStatus.COMPLETED)
        if (filter.status in quick) quick else quick + filter.status
    }
    val recent = view == GalView.RECENT
    val labels = remember(states, recent) {
        if (recent) GalRecentScope.entries.map(GalRecentScope::title) else states.map { it?.title ?: "全部" }
    }
    val total = remember(counts) { counts.values.sum() }
    val totals = if (recent) recentCounts else remember(states, counts) {
        states.map { if (it == null) total else counts[it] ?: 0 }
    }
    val selected = if (recent) recentScope.ordinal else states.indexOf(filter.status)
    val sortLabel = filter.sort.label(view, recentScope)
    val refinements = remember(filter, recent) { filter.refinements(includeStatus = recent) }
    val applied = refinements.isNotEmpty()
    val reset = GalLibraryFilter(sort = filter.sort)
    val summary = remember(refinements, sortLabel) {
        when (refinements.size) {
            0 -> sortLabel
            1 -> refinements.first().first
            else -> "${refinements.size} 项筛选"
        }
    }
    val description = remember(sortLabel, refinements) {
        "排序与筛选，当前" + (listOf(sortLabel) + refinements.map { it.first }).joinToString("、")
    }
    var sorting by remember(view, enabled) { mutableStateOf(false) }
    var present by remember(view) { mutableStateOf(false) }
    val trigger = remember { FocusRequester() }
    val usingKeys = rememberKeyboardNavigation()
    var restore by remember(view) { mutableStateOf(false) }
    fun applyChoice(next: GalLibraryFilter) {
        if (enabled) {
            restore = usingKeys()
            if (filter != next) onChange(next)
        }
    }
    if (restore && enabled && !sorting && !present) LaunchedEffect(Unit) {
        withFrameNanos { }
        if (usingKeys()) runCatching { trigger.requestFocus() }
        restore = false
    }
    BoxWithConstraints(modifier.background(GalNight.copy(alpha = .92f), RoundedCornerShape(12.dp))
        .padding(horizontal = 8.dp)) {
        // Size the trailing action before composing it. Applying a long user tag or
        // changing the count never moves a tab, inserts another row or resizes the grid.
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val tabs = galCollectionTabsWidth(labels)
        val spare = maxWidth - tabs
        val named = spare >= 118.dp * scale
        val sortWidth = if (named) minOf(182.dp * scale, spare - 6.dp) else 48.dp
        val remaining = spare - sortWidth - 4.dp
        val showShelf = onShelf != null && remaining >= 52.dp
        val namedShelf = showShelf && remaining >= 114.dp * scale
        val wide = maxWidth >= 760.dp * scale &&
            remaining >= 160.dp * scale + (if (namedShelf) 114.dp * scale else 0.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (wide) Text(if (filteringLibrary) "${view.title} · 筛选中" else "${view.title} · ${totals[selected]} 项",
                color = GalInk, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 152.dp * scale).semantics { heading() }.padding(end = 8.dp))
            CollectionTabs(labels, selected, { i ->
                if (enabled && selected != i) {
                    if (recent) onRecentScope(GalRecentScope.entries[i]) else onChange(filter.copy(status = states[i]))
                }
            }, Modifier.weight(1f), enabled = enabled && !sorting,
                counts = totals.takeUnless { filteringLibrary }, unit = "项", accent = GalAccent, muted = GalMuted)
            if (onShelf != null && showShelf) {
                val label = if (recent) "本机续玩" else "为你选"
                val glyph = if (recent) Icons.Outlined.SportsEsports else Icons.Outlined.AutoAwesome
                if (namedShelf) {
                    MotionTextButton(onClick = onShelf, enabled = enabled && !sorting,
                        modifier = Modifier.widthIn(max = 110.dp * scale), contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Icon(glyph, null, Modifier.size(17.dp), tint = GalAccent)
                        Spacer(Modifier.width(5.dp))
                        Text(label, color = GalAccent, maxLines = 1, style = MaterialTheme.typography.labelLarge)
                    }
                } else GalStageIcon(label, onShelf, enabled && !sorting, Modifier.size(48.dp)) {
                    Icon(glyph, label, Modifier.size(20.dp), tint = GalAccent)
                }
            }
            Box {
                val glyph = if (applied) Icons.Outlined.FilterList else Icons.AutoMirrored.Outlined.Sort
                val ink = if (applied || filter.sort != GalLibrarySort.DEFAULT) GalAccent else GalInk
                val anchor = Modifier.focusRequester(trigger).width(sortWidth)
                if (named) {
                    MotionTextButton(onClick = { sorting = true }, enabled = enabled,
                        modifier = anchor.heightIn(min = 48.dp).semantics { contentDescription = description },
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(glyph, null, Modifier.size(20.dp), tint = ink)
                        Spacer(Modifier.width(6.dp))
                        Text(summary, Modifier.weight(1f, fill = false), color = ink, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                } else GalStageIcon(description, { sorting = true }, enabled, anchor.height(48.dp), expanded = sorting) {
                    Icon(glyph, description, Modifier.size(21.dp), tint = ink)
                }
                AnchoredActionMenu(sorting, if (sorting) buildList {
                    add(ActionMenuEntry("完整筛选", icon = Icons.Outlined.Tune) {
                        if (enabled) {
                            restore = usingKeys()
                            onRefine()
                        }
                    })
                    if (applied) {
                        val only = refinements.singleOrNull()?.takeIf { it.second == reset }
                        val resetLabel = if (only == null) "清除筛选，保留排序" else "清除 · ${only.first}"
                        add(ActionMenuEntry(resetLabel, icon = Icons.Outlined.ClearAll) { applyChoice(reset) })
                        for ((label, next) in refinements) if (next != reset) {
                            add(ActionMenuEntry("清除 · $label", icon = Icons.Outlined.Close) { applyChoice(next) })
                        }
                    }
                    if (recent) for (period in GalHistoryPeriod.entries) {
                        add(ActionMenuEntry("时间 · ${period.title}", selected = filter.period == period) {
                            applyChoice(filter.copy(period = period))
                        })
                    }
                    for (sort in galLibrarySorts(view)) {
                        add(ActionMenuEntry("排序 · ${sort.label(view, recentScope)}", selected = filter.sort == sort) {
                            applyChoice(filter.copy(sort = sort))
                        })
                    }
                    if (!recent) {
                        for (link in GalLibraryLink.entries) {
                            add(ActionMenuEntry("入口 · ${link.title}", selected = filter.link == link) {
                                applyChoice(filter.withLink(link))
                            })
                        }
                        for (activity in GalLibraryActivity.entries) {
                            add(ActionMenuEntry("游玩 · ${activity.title}", selected = filter.activity == activity) {
                                applyChoice(filter.withActivity(activity))
                            })
                        }
                    }
                } else emptyList(), onDismiss = { sorting = false }, backdrop = backdrop,
                    onPresenceChange = { present = it }, onKeyboardDismiss = { sorting = false; restore = true })
            }
        }
    }
}

private class GalDiscoveryLayout(
    val widths: List<Dp>, val compact: Boolean, val inline: Boolean, val separate: Boolean,
    val status: Boolean, val local: Boolean, val picks: Boolean, val tools: Boolean, val offline: Boolean,
    val shortcut: Dp, val full: Boolean,
)

// Compute one set of slots for both the heading and the top overflow menu. Neither counts,
// source progress nor a temporarily empty category should move a neighbouring hit target.
@Composable
private fun galDiscoveryLayout(width: Dp, short: Boolean, offerPicks: Boolean, offline: Boolean): GalDiscoveryLayout {
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val compact = short || width < 548.dp * scale
    val categories = remember { GalDiscoveryFilter.entries.map { it.title } }
    val pixels = if (compact) emptyList()
        else rememberTabLabelPixels(categories, 14.sp, FontWeight.SemiBold, FontWeight.Medium)
    return remember(width, density, compact, offerPicks, offline, pixels) {
        val widths = with(density) { pixels.map { maxOf(44.dp, it.toDp() + 12.dp) + 44.dp * scale } }
        val total = widths.fold(8.dp) { sum, slot -> sum + slot }
        val inline = !compact && width >= total + 48.dp
        val category = 44.dp + 84.dp * scale
        val scope = 40.dp + 50.dp * scale
        val local = width >= 48.dp + minOf(category, 164.dp)
        val status = compact && width >= 96.dp + minOf(category, 164.dp)
        val separate = compact && width >= scope + category + 96.dp
        val selector = when {
            inline -> total
            separate -> scope + category
            compact -> category + 48.dp * scale
            else -> 48.dp + 120.dp * scale
        }
        val room = width - selector - if (status) 48.dp else 0.dp
        val picks = local && offerPicks && room >= 96.dp
        val priority = if (picks) 2 else 1
        val tools = !compact && room >= 48.dp * (priority + 2)
        val actions = priority + if (tools) 2 else 0
        val full = room >= (96.dp * scale + 40.dp) * actions
        val named = maxOf(64.dp, 44.dp * scale + 16.dp)
        val shortcut = when {
            full -> 96.dp * scale + 40.dp
            room >= named * actions -> named
            else -> 48.dp
        }
        GalDiscoveryLayout(widths, compact, inline, separate, status, local, picks, tools, offline, shortcut, full)
    }
}

@Composable
private fun GalDiscoveryHeading(
    plan: GalDiscoveryLayout, controls: GalCatalogControls,
    cards: GalCatalogCards?, filter: GalDiscoveryFilter, count: Int, enabled: Boolean,
    onFilter: (GalDiscoveryFilter) -> Unit, onRecentGames: () -> Unit, onPicks: (() -> Unit)?,
    onCalendar: () -> Unit, onRankings: () -> Unit, status: String?, onStatus: () -> Unit,
    onRefresh: (() -> Unit)?, modifier: Modifier,
) {
    MaterialTheme(colorScheme = GalCatalogColors) {
        val range = controls.range
        val scope = if (range.all) "全部源" else galScopeLabel(range.name, range.title)
        val problem = !controls.offline && controls.failed > 0 || range.sources.isEmpty()
        val sourceInfo = listOfNotNull(range.title, status, "管理来源").joinToString("，")
        val category = if (!plan.compact) filter.title else when (filter) {
            GalDiscoveryFilter.ALL -> "目录"
            GalDiscoveryFilter.LOCAL -> "本机版"
            GalDiscoveryFilter.MULTIPLE -> "多源"
            GalDiscoveryFilter.FAVORITE -> "收藏"
            GalDiscoveryFilter.WEB -> "网页"
        }
        fun MutableList<ActionMenuEntry>.sources() {
            for ((key, title) in range.choices) add(ActionMenuEntry(
                "来源 · " + if (key == "all") "全部来源" else title, selected = key == range.name,
            ) { if (enabled && key != range.name) controls.onChoose(key) })
            if (!plan.status) add(ActionMenuEntry(sourceInfo, icon = Icons.Outlined.Language, onClick = onStatus))
            if (onRefresh != null) add(ActionMenuEntry(if (controls.failed > 0) "重试异常来源" else "刷新所选来源",
                icon = Icons.Outlined.Refresh, onClick = onRefresh))
            if (!plan.local && plan.offline)
                add(ActionMenuEntry("本机游戏", icon = Icons.Outlined.SportsEsports, onClick = controls.onLocalGames))
        }
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            if (plan.separate) {
                val slot = 40.dp + 50.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                GalChoiceMenu(scope, enabled, modifier = Modifier.width(slot).heightIn(min = 44.dp)
                    .semantics { contentDescription = "目录来源，${range.title}" }, restoreSelection = true) { sources() }
            }
            if (!plan.inline) {
                val combined = plan.compact && !plan.separate
                val name = if (combined) "$category $count · $scope" else "$category · $count"
                Box(Modifier.weight(1f)) {
                    GalChoiceMenu(name, enabled, modifier = Modifier.widthIn(max = 224.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
                        .fillMaxWidth().heightIn(min = 44.dp).semantics {
                        contentDescription = "${filter.title}，$count 部" + if (combined) "，${range.title}" else ""
                    }, restoreSelection = true) {
                        for (item in GalDiscoveryFilter.entries) {
                            val total = cards?.count(item) ?: 0
                            add(ActionMenuEntry("${item.title} · $total 部", selected = filter == item,
                                enabled = total > 0 || item == GalDiscoveryFilter.ALL || item == filter) {
                                if (enabled && item != filter) onFilter(item)
                            })
                        }
                        if (combined) sources()
                    }
                }
            } else {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    for (item in GalDiscoveryFilter.entries) {
                        val total = cards?.count(item) ?: 0
                        val chosen = item == filter
                        val available = total > 0 || item == GalDiscoveryFilter.ALL
                        val ink = when {
                            chosen -> GalAccent
                            !available -> GalMuted.copy(alpha = .60f)
                            else -> GalMuted
                        }
                        MotionTextButton(onClick = { if (!chosen) onFilter(item) },
                            enabled = enabled && (available || chosen),
                            modifier = Modifier.width(plan.widths[item.ordinal]).heightIn(min = 44.dp).semantics {
                                selected = chosen
                                contentDescription = "${item.title}，$total 部"
                            }, colors = ButtonDefaults.textButtonColors(
                                containerColor = if (chosen) GalAccent.copy(alpha = .13f) else Color.Transparent,
                            ), contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text(item.title, fontSize = 14.sp, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1, color = ink)
                            Text(total.toString(), Modifier.padding(start = 5.dp), fontSize = 12.sp, maxLines = 1, color = ink)
                        }
                    }
                }
            }
            if (plan.status) {
                val icon = if (controls.offline) Icons.Outlined.WifiOff else Icons.Outlined.Language
                GalStageIcon(sourceInfo, onStatus, enabled, Modifier.size(48.dp)) {
                    Icon(icon, sourceInfo, Modifier.size(20.dp), tint = if (problem) MaterialTheme.colorScheme.error else GalMuted)
                }
            }
            @Composable
            fun Shortcut(label: String, short: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                click: () -> Unit) {
                if (plan.shortcut == 48.dp) {
                    GalStageIcon(label, click, enabled, Modifier.size(48.dp)) {
                        Icon(icon, label, Modifier.size(21.dp), tint = GalInk)
                    }
                    return
                }
                MotionTextButton(onClick = click, enabled = enabled,
                    modifier = Modifier.width(plan.shortcut).heightIn(min = 44.dp)
                        .semantics { contentDescription = label }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    if (plan.full) {
                        Icon(icon, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(if (plan.full) label else short, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (plan.local) Shortcut(if (plan.offline) "本机游戏" else "本机续玩", if (plan.offline) "本机" else "续玩",
                Icons.Outlined.SportsEsports, onRecentGames)
            if (plan.picks && onPicks != null) Shortcut("为你选", "为你选", Icons.Outlined.AutoAwesome, onPicks)
            if (plan.tools) {
                Shortcut("发行日历", "日历", Icons.Outlined.CalendarMonth, onCalendar)
                Shortcut("NextMoe 榜单", "榜单", Icons.Outlined.Leaderboard, onRankings)
            }
        }
    }
}

@Composable
private fun GalDiscoveryIndex(
    games: List<GalGame>, selectedId: String, enabled: Boolean, tileInput: GalTileInput,
    onSelect: (String) -> Unit, onFocus: (String) -> Unit, onOpen: (GalGame) -> Unit, height: Dp, modifier: Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val slot = (height - 4.dp * (games.size - 1)) / games.size
    val jacket = (slot - 10.dp).coerceIn(44.dp, 80.dp)
    val lines = if (slot >= 70.dp * scale) 2 else 1
    Column(modifier.height(height), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        games.forEachIndexed { index, game ->
            key(game.id) {
                val selected = game.id == selectedId
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                var focused by remember { mutableStateOf(false) }
                val visible = LocalGalFeatureVisible.current
                val picture = rememberGalTileCover(game, tileInput, wide = false, visible = visible)
                GalPreviewRegistration(tileInput, game.id, picture.decoded)
                GalTileActions(game, tileInput, picture, enabled, { onOpen(game) },
                    Modifier.fillMaxWidth().weight(1f)) { onHold ->
                    Row(Modifier.fillMaxSize()
                        .galGameTarget(game, selected, enabled, visible, tileInput, interaction, shape, { focused = it },
                            { onFocus(game.id) }, { if (selected) onOpen(game) else onSelect(game.id) }, { onOpen(game) },
                            onHold, preview = true)
                        .background(when {
                            selected -> GalAccent.copy(alpha = .15f)
                            hovered -> GalInk.copy(alpha = .08f)
                            else -> Color.Transparent
                        })
                        .then(if (focused) Modifier.border(2.dp, GalAccent, shape) else Modifier)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text((index + 1).toString().padStart(2, '0'), color = if (selected) GalAccent else GalMuted,
                            style = MaterialTheme.typography.labelMedium)
                        Box(Modifier.size(jacket * .78f, jacket).clip(RoundedCornerShape(6.dp)).background(GalPanel)) {
                            if (visible) GalCoverPicture(picture,
                                active = tileInput.mediaActive.value, discoveryPreview = true)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(game.title, style = MaterialTheme.typography.titleSmall, color = GalInk,
                                maxLines = lines, overflow = TextOverflow.Ellipsis, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                            Text(galCardByline(game, tileInput.card(game.id)), color = GalMuted,
                                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GalStageHeader(
    desktopPicker: (@Composable () -> Unit)?,
    view: GalView,
    searchInput: GalSearchInput,
    showSearch: Boolean,
    wide: Boolean,
    short: Boolean,
    compactLandscape: Boolean,
    availableWidth: Dp,
    busy: Boolean,
    side: Dp,
    active: Boolean,
    searchFocus: FocusRequester,
    onSearchFocus: (Boolean) -> Unit,
    resultCount: Int?,
    returningToGame: Boolean,
    hasArtwork: Boolean,
    backdrop: HazeState?,
    highContrast: Boolean,
    libraryCriteria: List<String>,
    collapsed: Boolean,
    onSourceTools: () -> Unit,
    onClearLibrary: () -> Unit,
    discoveryLayout: GalDiscoveryLayout?,
    runningActions: List<GalWindowLink>,
    runningCount: Int,
    onRunningGames: () -> Unit,
    onRecentGames: () -> Unit,
    onPicks: (() -> Unit)?,
    galleryOpen: Boolean,
    listLayout: Boolean,
    onSwitchLayout: (() -> Unit)?,
    browseToggle: FocusRequester,
    onToggleGallery: (() -> Unit)?,
    onNavigate: () -> Unit,
    onView: (GalView) -> Unit,
    onImport: () -> Unit,
    onDownloads: () -> Unit,
    onCalendar: () -> Unit,
    onRankings: () -> Unit,
    onSubmit: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    modifier: Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val searchTrigger = remember { FocusRequester() }
    val toolsTrigger = remember { FocusRequester() }
    val libraryTrigger = remember { FocusRequester() }
    val moreTrigger = remember { FocusRequester() }
    val usingKeys = rememberKeyboardNavigation()
    val window = LocalWindowInfo.current
    var restoreTrigger by remember(view) { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(active, view) {
        val target = restoreTrigger
        if (active && target != null) {
            restoreTrigger = null
            withFrameNanos { }
            if (usingKeys() && window.isWindowFocused) {
                val restored = runCatching { target.requestFocus() }.getOrDefault(false)
                if (!restored && !showSearch) runCatching { moreTrigger.requestFocus() }
            }
        }
    }
    fun openLibraryTools() {
        if (usingKeys()) restoreTrigger = libraryTrigger
        onSourceTools()
    }
    val input = LocalInputModeManager.current
    var searchHadKeyboardFocus by remember(searchInput) { mutableStateOf(false) }
    val android = platformKind == PlatformKind.ANDROID
    val focusPending = searchInput.focusRequest
    var inputPlaced by remember(searchInput, showSearch) { mutableStateOf(false) }
    // Late IME callbacks from a disposed editor cannot commit against a different
    // destination, a reopened field, or an inactive search behind a detail sheet.
    val editing = remember(searchInput, showSearch, active) { mutableStateOf(false) }
    DisposableEffect(editing) {
        editing.value = active && showSearch
        onDispose { editing.value = false }
    }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val iconNavigation = useLandscapeDestinationTabs()
    val tabSize = if (compactLandscape) 12.sp else 14.sp
    val glyphSize = if (short) 17.dp else 20.dp
    val tabPixels = if (iconNavigation) emptyList()
        else rememberTabLabelPixels(GalViewLabels, tabSize, FontWeight.Bold, FontWeight.Medium)
    val tabDensity = LocalDensity.current
    val tabWidths = remember(tabPixels, tabDensity) {
        with(tabDensity) { tabPixels.map { maxOf(44.dp, it.toDp() + 12.dp) } }
    }
    // The landscape dock leaves composition when search opens. Reserve the same field
    // width before and after that handoff instead of inserting a late navigation button.
    val showNavigation = LocalLandscapeDock.current == null && LocalCutoutRoutes.current == null &&
        (!showSearch || availableWidth >= 360.dp * scale && !(android && iconNavigation))
    val discover = view == GalView.DISCOVER
    val changeLayout = onToggleGallery ?: onSwitchLayout
    val layoutLabel = when {
        galleryOpen -> "发现首页"
        discover -> "全部作品"
        listLayout -> "封面视图"
        else -> "列表视图"
    }
    val layoutIcon = when {
        galleryOpen -> Icons.Outlined.Explore
        discover || listLayout -> Icons.Outlined.GridView
        else -> Icons.Outlined.ViewList
    }
    val pickerWidth = when {
        desktopPicker == null -> 0.dp
        availableWidth - side * 2 >= 632.dp * scale -> dev.mangaflow.ui.exteriorTriggerWidth(scale).dp - 12.dp
        else -> 48.dp
    }
    val pickerRoom = if (pickerWidth > 0.dp) pickerWidth + 4.dp else 0.dp
    val room = availableWidth - side * 2 - pickerRoom - (if (showNavigation) 48.dp else 0.dp)
    // The header must not wrap itself to a different height when the first poster
    // becomes eligible. Reserve its control in the width calculation only.
    val directLayout = (changeLayout != null || discover && !showSearch && !short) && room >= 152.dp
    val labelGallery = directLayout && availableWidth >= 780.dp + 180.dp * (scale - 1f)
    val layoutWidth = when {
        labelGallery -> 108.dp * scale
        directLayout -> 48.dp
        else -> 0.dp
    }
    // The overflow menu is absent while searching. Keep library filters within reach on phones.
    val directTools = !discover && (showSearch || room - layoutWidth >= 152.dp)
    val minimumRailWidth = if (iconNavigation) 48.dp * GalViews.size
        else tabWidths.fold(0.dp) { sum, slot -> sum + slot }
    val activeFilters = libraryCriteria.isNotEmpty()
    val toolsLabel = when {
        !activeFilters -> "游戏库管理"
        collapsed -> "编辑筛选 · " + libraryCriteria.joinToString("、")
        else -> "游戏库管理 · ${libraryCriteria.size} 项筛选"
    }
    val toolsRoom = room - layoutWidth - 96.dp - when {
        showSearch -> 140.dp * scale
        room - layoutWidth >= minimumRailWidth + 156.dp -> minimumRailWidth + 12.dp
        else -> 0.dp
    }
    val showSummary = directTools && collapsed && toolsRoom >= 114.dp * scale
    val toolsWidth = when {
        showSummary -> minOf(toolsRoom, 180.dp * scale)
        directTools -> 48.dp
        else -> 0.dp
    }
    val directAdd = !discover && !showSearch && !short && room - layoutWidth >= 296.dp
    val controlsWidth = 96.dp + pickerRoom + (if (showNavigation) 48.dp else 0.dp) + layoutWidth +
        toolsWidth + (if (directAdd) 48.dp else 0.dp)
    // Reserve the larger of the two text weights. Give up decorative space before
    // wrapping the navigation to a second row or making its final tab unreachable.
    val naturalRailWidth = if (iconNavigation) destinationTabsWidth(GalViewLabels)
        else minimumRailWidth + (if (compactLandscape) 4.dp else 12.dp) * GalViews.size
    val railWidth = minOf(naturalRailWidth, (availableWidth - side * 2 - controlsWidth - 12.dp).coerceAtLeast(0.dp))
    // Wide windows keep the local destinations reachable. Every destination owns its
    // own editor, so visiting Discover never turns a local filter into a remote query.
    val inlineTabs = railWidth >= minimumRailWidth &&
        (!showSearch || room - toolsWidth - railWidth - 64.dp >= 244.dp * scale)
    // Only use spare space. Starting or finishing a process cannot move the tab row.
    val windowSpace = availableWidth - side * 2 - controlsWidth - (if (inlineTabs) railWidth else 0.dp) - 24.dp
    val quickWindow = runningActions.singleOrNull()?.takeIf { !showSearch && windowSpace >= 124.dp * scale }
    val fieldRoom = (room - toolsWidth - 64.dp - if (inlineTabs && showSearch) railWidth else 0.dp).coerceAtLeast(0.dp)
    val fixedSearchWidth = if (discover) fieldRoom >= 600.dp * scale
        else wide && !compactLandscape && fieldRoom >= 320.dp * scale
    val clearSlot = fieldRoom >= 148.dp
    val countSlot = !discover && fieldRoom >= 316.dp * scale
    var moreOpen by remember(view) { mutableStateOf(false) }
    LaunchedEffect(active, showSearch) { if (!active || showSearch) moreOpen = false }

    val ink = GalInk

    @Composable
    fun Controls(
        frame: Modifier = Modifier,
        leading: (@Composable RowScope.() -> Unit)? = null,
        content: @Composable RowScope.() -> Unit,
    ) {
        @Composable
        fun ArtworkGroup(placement: Modifier) {
            Box(placement) {
                if (hasArtwork) {
                    val face = Modifier.matchParentSize().padding(vertical = 7.dp)
                    Box(face.background(GalNight.copy(alpha = if (highContrast || backdrop == null) .90f else .72f),
                        RoundedCornerShape(18.dp)))
                    if (backdrop != null) LiquidGlassSurface(backdrop, face, cornerRadius = 18.dp, role = GlassSurfaceRole.ARTWORK,
                        surfaceColor = GalNight, contentColor = ink, elevation = 0.dp, preferSource = true) {}
                }
                CompositionLocalProvider(LocalContentColor provides ink) {
                    Row(verticalAlignment = Alignment.CenterVertically, content = content)
                }
            }
        }
        if (leading == null) ArtworkGroup(frame)
        else Row(frame, verticalAlignment = Alignment.CenterVertically) {
            // The search field owns its material; do not refract the surrounding artwork control face twice.
            key(searchInput) { leading() }
            ArtworkGroup(Modifier)
        }
    }

    @Composable
    fun Tabs() {
        val currentIndex = GalViews.indexOf(view).coerceAtLeast(0)
        if (iconNavigation) {
            GalgameIconRail(currentIndex, GalViewLabels, GalViewIcons, { onView(GalViews[it]) },
                enabled = active, foreground = ink, muted = ink.copy(alpha = .76f))
            return
        }
        val choose: (Int) -> Unit = { index -> if (active) onView(GalViews[index]) }
        val height = if (compactLandscape) 44.dp else 48.dp
        SectionTabViewport(currentIndex, GalViewLabels, minimumRailWidth,
            Modifier.widthIn(max = naturalRailWidth).fillMaxWidth(), enabled = active, choose = choose,
            overflowInk = ink, overflowHeight = height, symbol = { index ->
                Icon(GalViewIcons[index], null, Modifier.padding(end = 6.dp).size(glyphSize), tint = ink)
            }) { rail ->
            val fit = remember(tabPixels, tabWidths, rail) {
                val gap = (rail - minimumRailWidth).coerceAtLeast(0.dp) / GalViews.size
                TabMeasurements(tabPixels, tabWidths.map { it + gap })
            }
            MotionTabs(currentIndex, GalViewLabels, choose,
                modifier = Modifier.width(rail), enabled = active, foreground = ink,
                muted = ink.copy(alpha = if (highContrast) .94f else .72f), indicator = ink,
                fontSize = tabSize, controlHeight = height,
                treatment = MotionTabTreatment.Underline, selectedFontWeight = FontWeight.Bold, measurements = fit)
        }
    }

    Column(modifier.fillMaxWidth()
        .padding(start = side, end = side, top = if (compactLandscape) 1.dp else 4.dp,
            bottom = if (compactLandscape) 2.dp else if (inlineTabs) 6.dp else 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (desktopPicker != null) {
                MaterialTheme(colorScheme = GalCatalogColors) {
                    Box(Modifier.width(pickerWidth).height(44.dp)
                        .background(GalNight.copy(alpha = if (hasArtwork) .82f else 0f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center) { desktopPicker() }
                }
            }
            Controls {
                if (showNavigation) GalStageIcon("分区与工具", {
                    if (usingKeys()) restoreTrigger = toolsTrigger
                    searchHadKeyboardFocus = false
                    onNavigate()
                }, enabled = active,
                    modifier = Modifier.focusRequester(toolsTrigger), focusColor = ink) {
                    Icon(Icons.Outlined.Apps, "分区与工具", Modifier.size(glyphSize), tint = ink)
                }
                if (inlineTabs) Box(Modifier.width(railWidth)) { Tabs() }
            }
            if (!showSearch || fixedSearchWidth) Spacer(Modifier.weight(1f))
            Controls(
                frame = if (showSearch && !fixedSearchWidth) Modifier.weight(1f) else Modifier,
                leading = if (showSearch) ({
                    val interaction = remember { MutableInteractionSource() }
                    val hovered by interaction.collectIsHoveredAsState()
                    var focused by remember(searchInput) { mutableStateOf(false) }
                    val searchShape = RoundedCornerShape(24.dp)
                    val searchColor = GalPanel.copy(alpha = 1f)
                    val query = searchInput.editor.text
                    BasicTextField(
                        value = searchInput.editor,
                        onValueChange = { if (editing.value && searchInput.open) searchInput.edit(it) },
                        enabled = active,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            if (editing.value && searchInput.open && !searchInput.composing) onSubmit(searchInput.term)
                        }),
                        interactionSource = interaction,
                        singleLine = true,
                        textStyle = (if (compactLandscape) MaterialTheme.typography.bodySmall
                            else MaterialTheme.typography.bodyMedium).copy(color = ink),
                        cursorBrush = SolidColor(ink),
                        modifier = (if (fixedSearchWidth) Modifier.width(minOf(560.dp, fieldRoom)) else Modifier.weight(1f))
                            .hoverable(interaction, enabled = active)
                            .semantics { contentDescription = if (discover) "搜索线上游戏" else "搜索${view.title}" }
                            .focusRequester(searchFocus).onFocusChanged {
                                focused = it.isFocused
                                onSearchFocus(it.isFocused)
                                if (it.isFocused) {
                                    searchInput.consumeFocus(focusPending)
                                    if (input.inputMode == InputMode.Keyboard) searchHadKeyboardFocus = true
                                }
                            }.onPlaced { inputPlaced = it.size.width > 0 && it.size.height > 0 },
                        decorationBox = { textInput ->
                            val outline = when {
                                focused && active -> Modifier.border(if (highContrast) 2.dp else 1.5.dp, GalAccent, searchShape)
                                hovered && active -> Modifier.border(1.dp, GalInk.copy(alpha = .52f), searchShape)
                                else -> Modifier
                            }
                            Box(Modifier.fillMaxWidth().heightIn(min = if (compactLandscape) 36.dp else 40.dp).then(outline),
                                contentAlignment = Alignment.CenterStart) {
                                if (backdrop != null) {
                                    LiquidGlassSurface(
                                        state = backdrop,
                                        modifier = Modifier.matchParentSize(),
                                        surfaceShape = searchShape,
                                        role = GlassSurfaceRole.SEARCH,
                                        surfaceColor = searchColor,
                                        contentColor = ink,
                                        interactionSource = interaction.takeIf { active },
                                        softCard = true,
                                        materialExpansion = { 1f },
                                        preferSource = true,
                                    ) {}
                                } else {
                                    // No live artwork sample (including accessibility and memory fallbacks).
                                    // Keep the same silhouette, with an opaque, readable surface.
                                    Box(Modifier.matchParentSize().background(searchColor, searchShape)
                                        .border(1.dp, ink.copy(alpha = if (highContrast) .55f else .14f), searchShape))
                                }
                                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
                                    .padding(start = 14.dp, end = if (clearSlot) 0.dp else 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (fieldRoom >= 214.dp * scale) Icon(Icons.Outlined.Search, null,
                                        Modifier.size(18.dp), tint = GalMuted)
                                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                        if (query.isEmpty()) Text(if (discover) "搜索线上游戏" else "搜索${view.title} · 名称、别名、标签或备注",
                                            color = GalMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = if (compactLandscape) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium)
                                        textInput()
                                    }
                                    if (countSlot) Box(Modifier.width(58.dp * scale), contentAlignment = Alignment.CenterEnd) {
                                        if (query.isNotBlank() && !searchInput.composing && resultCount != null)
                                            Text("$resultCount 部", color = GalMuted, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                                    }
                                    if (clearSlot && query.isEmpty()) Spacer(Modifier.size(44.dp))
                                    if (clearSlot && query.isNotEmpty()) GalStageIcon("清空关键词", {
                                        searchInput.replace("")
                                        if (searchFocus.requestFocus() && android) keyboard?.show()
                                    }, enabled = active, modifier = Modifier.size(44.dp)) {
                                        Icon(Icons.Outlined.ClearAll, "清空关键词", Modifier.size(18.dp), tint = GalInk)
                                    }
                                }
                            }
                        },
                    )
                }) else null,
            ) {
                if (showSearch) {
                    GalStageIcon("关闭搜索", onCloseSearch, enabled = active, focusColor = ink) {
                        Icon(Icons.Outlined.Close, "关闭搜索", Modifier.size(glyphSize), tint = ink)
                    }
                } else {
                    if (quickWindow != null) key(quickWindow.session) {
                        GalResumeAction(quickWindow, active, windowSpace, ink)
                    }
                    if (directLayout && changeLayout != null) {
                        val label = if (galleryOpen) "返回发现首页" else if (discover) "浏览全部作品" else "切换到$layoutLabel"
                        if (labelGallery) {
                            MotionTextButton(onClick = changeLayout, enabled = active && !busy,
                                modifier = Modifier.focusRequester(browseToggle).heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 9.dp)) {
                                Icon(layoutIcon, null, Modifier.size(glyphSize), tint = ink)
                                Spacer(Modifier.width(5.dp))
                                Text(layoutLabel, color = ink,
                                    style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                            }
                        } else GalStageIcon(label, changeLayout, enabled = active && !busy,
                            modifier = Modifier.focusRequester(browseToggle), focusColor = ink) {
                            Icon(layoutIcon, label, Modifier.size(glyphSize), tint = ink)
                        }
                    }
                    GalStageIcon("搜索游戏", onOpenSearch, enabled = active, modifier = Modifier.focusRequester(searchTrigger), focusColor = ink) {
                        Icon(Icons.Outlined.Search, "搜索游戏", Modifier.size(glyphSize), tint = ink)
                    }
                }
                if (showSummary) {
                    val summary = when (libraryCriteria.size) {
                        0 -> "游戏库管理"
                        1 -> libraryCriteria.first()
                        else -> "${libraryCriteria.size} 项 · ${libraryCriteria.first()}"
                    }
                    MotionTextButton(onClick = ::openLibraryTools, enabled = active,
                        modifier = Modifier.focusRequester(libraryTrigger).width(toolsWidth).heightIn(min = 48.dp)
                            .semantics { contentDescription = toolsLabel },
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Icon(Icons.Outlined.Tune, null, Modifier.size(glyphSize), tint = ink)
                        Spacer(Modifier.width(6.dp))
                        Text(summary, color = ink, style = MaterialTheme.typography.labelLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else if (directTools) GalStageIcon(toolsLabel, ::openLibraryTools, enabled = active, focusColor = ink,
                    modifier = Modifier.focusRequester(libraryTrigger)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Tune, toolsLabel, Modifier.size(glyphSize), tint = ink)
                        if (activeFilters) Text(libraryCriteria.size.toString(), Modifier.padding(start = 2.dp),
                            color = GalAccent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall,
                            maxLines = 1)
                    }
                }
                if (directAdd) GalStageIcon("添加游戏", onImport, enabled = active && !busy, focusColor = ink) {
                    Icon(Icons.Outlined.Add, "添加游戏", Modifier.size(glyphSize), tint = ink)
                }
                if (!showSearch) {
                    Box {
                        var restoreMore by remember(view, active) { mutableStateOf(false) }
                        if (restoreMore && active && !moreOpen) LaunchedEffect(Unit) {
                            moreTrigger.requestFocus()
                            restoreMore = false
                        }
                        val moreLabel = if (runningActions.isEmpty()) "更多" else "更多 · ${runningActions.size} 个游戏窗口"
                        GalStageIcon(moreLabel, { moreOpen = true }, enabled = active, focusColor = ink, expanded = moreOpen,
                            modifier = Modifier.focusRequester(moreTrigger)
                                .semantics { stateDescription = if (moreOpen) "已展开" else "已收起" }) {
                            Box {
                                Icon(Icons.Outlined.MoreHoriz, moreLabel, Modifier.size(glyphSize), tint = ink)
                                if (quickWindow == null && runningActions.isNotEmpty()) Spacer(Modifier.align(Alignment.TopEnd)
                                    .size(6.dp).background(GalAccent, RoundedCornerShape(3.dp)))
                            }
                        }
                        val entries = if (moreOpen && active) buildList<ActionMenuEntry> {
                            for (window in runningActions) {
                                val duration = galTrackedTime(window.session.elapsedMillis().coerceAtLeast(1L))
                                add(ActionMenuEntry("回到游戏 · $duration · ${window.title}", enabled = window.enabled,
                                    icon = Icons.Outlined.SportsEsports, onClick = window.resume))
                                window.close?.let { close ->
                                    val label = if (window.closing) "正在退出 · ${window.title}" else "退出游戏 · ${window.title}"
                                    add(ActionMenuEntry(label, enabled = window.enabled && !window.closing,
                                        icon = Icons.Outlined.Close, onClick = close))
                                }
                            }
                            if (onPicks != null && discoveryLayout?.picks != true)
                                add(ActionMenuEntry("为你选", enabled = !busy, icon = Icons.Outlined.AutoAwesome, onClick = onPicks))
                            if (discoveryLayout == null || !discoveryLayout.local || discoveryLayout.offline)
                                add(ActionMenuEntry("本机续玩", enabled = !busy, icon = Icons.Outlined.SportsEsports, onClick = onRecentGames))
                            if (discover && discoveryLayout?.tools != true) {
                                add(ActionMenuEntry("发行日历", icon = Icons.Outlined.CalendarMonth, onClick = onCalendar))
                                add(ActionMenuEntry("NextMoe 榜单", icon = Icons.Outlined.Leaderboard, onClick = onRankings))
                            }
                            if (changeLayout != null && !directLayout) {
                                add(ActionMenuEntry(layoutLabel, enabled = !busy, icon = layoutIcon, onClick = changeLayout))
                            }
                            add(ActionMenuEntry("下载记录", icon = Icons.Outlined.Download, onClick = onDownloads))
                            if (!directTools && !discover)
                                add(ActionMenuEntry(toolsLabel, icon = Icons.Outlined.Tune, onClick = ::openLibraryTools))
                            if (collapsed && activeFilters) add(ActionMenuEntry("清除筛选，保留排序", enabled = !busy,
                                icon = Icons.Outlined.ClearAll, onClick = onClearLibrary))
                            if (!directAdd) add(ActionMenuEntry("添加游戏", enabled = !busy,
                                icon = Icons.Outlined.Add, onClick = onImport))
                        } else emptyList()
                        AnchoredActionMenu(moreOpen && active, entries, onDismiss = { moreOpen = false }, backdrop = backdrop,
                            onKeyboardDismiss = { moreOpen = false; restoreMore = true })
                    }
                }
            }
        }
        if (!inlineTabs && !showSearch) Controls { Box(Modifier.weight(1f)) { Tabs() } }
        if (runningCount > 0) Controls {
            MotionTextButton(onClick = onRunningGames, enabled = active && !busy,
                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(Icons.Outlined.SportsEsports, null, Modifier.size(18.dp), tint = ink)
                Spacer(Modifier.width(6.dp))
                Text("运行中 $runningCount 个游戏", color = ink, style = MaterialTheme.typography.labelLarge)
            }
            val single = runningActions.singleOrNull()
            if (single?.close != null) MotionTextButton(onClick = single.close, enabled = active && single.enabled && !single.closing,
                modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                Text(if (single.closing) "等待退出…" else "退出游戏", color = ink)
            }
        }
    }
    LaunchedEffect(searchInput, showSearch, active, inputPlaced, focusPending, returningToGame) {
        if (!active) return@LaunchedEffect
        if (showSearch && inputPlaced && !returningToGame && focusPending != null) {
            snapshotFlow { window.isWindowFocused }.first { it }
            val acquired = searchFocus.requestSearchFocus {
                window.isWindowFocused && editing.value && inputPlaced && searchInput.focusRequest === focusPending
            }
            searchInput.consumeFocus(focusPending)
            if (acquired && android) keyboard?.show()
        } else if (!showSearch && !returningToGame && searchHadKeyboardFocus) {
            searchHadKeyboardFocus = false
            withFrameNanos { }
            if (input.inputMode == InputMode.Keyboard && window.isWindowFocused) runCatching { searchTrigger.requestFocus() }
        }
    }
}

@Composable
private fun GalResumeAction(link: GalWindowLink, active: Boolean, space: Dp, ink: Color) {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val time = rememberGalElapsed(link.session.elapsedMillis, active)
    val showTime = space >= 214.dp * scale
    val label = if (space >= 330.dp * scale) "回到游戏 · ${link.title}" else "回到游戏"
    MotionTextButton(onClick = link.resume, enabled = active && link.enabled,
        modifier = Modifier.widthIn(max = minOf(space, 410.dp * scale)).heightIn(min = 48.dp)
            .semantics { contentDescription = "回到游戏 · ${link.title} · 本次运行 $time" },
        contentPadding = PaddingValues(horizontal = 10.dp)) {
        Icon(Icons.Outlined.SportsEsports, null, Modifier.size(19.dp), tint = ink)
        Spacer(Modifier.width(6.dp))
        Text(label, modifier = Modifier.weight(1f, fill = false), color = ink,
            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (showTime) Text(time, modifier = Modifier.padding(start = 8.dp), color = GalMuted,
            style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun GalStageIcon(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    focusColor: Color = GalAccent,
    expanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    MotionIconButton(
        onClick = onClick,
        enabled = enabled,
        tooltip = label.takeUnless { expanded },
        modifier = modifier.onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(1.5.dp, focusColor, shape) else Modifier),
        content = content,
    )
}

@Composable
private fun GalStageStep(previous: Boolean, rtl: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val label = if (previous) "上一部作品" else "下一部作品"
    GalStageIcon(label, onClick, enabled) {
        Icon(if (previous != rtl) Icons.Outlined.ChevronLeft else Icons.Outlined.ChevronRight, label,
            Modifier.size(19.dp), tint = GalInk)
    }
}

internal fun galSceneArtworkFillsFrame(imageRatio: Float, frameRatio: Float, inPane: Boolean = false): Boolean {
    val crop = imageRatio / frameRatio
    return imageRatio >= 1.35f && if (inPane) crop in .60f..1.72f else crop in .62f..1.42f
}

@Composable
private fun GalStageBackdrop(game: GalGame, tileInput: GalTileInput, wide: Boolean, compactLandscape: Boolean, collectionPreview: Boolean,
    highContrast: Boolean, modifier: Modifier, admit: Boolean = true, discovery: Boolean = false, tone: GalDiscoveryTone? = null) {
    val motion = LocalMotionEnabled.current && !LocalPlatformAccessibilityPreferences.current.touchExploration
    val visible = LocalGalFeatureVisible.current
    BoxWithConstraints(modifier.clip(RectangleShape).drawWithCache {
        val field = Brush.radialGradient(
            listOf(if (highContrast) GalNight else Color(0xFF3C4859), GalNight),
            center = Offset(size.width * .73f, size.height * .47f),
            radius = (size.width * .78f).coerceAtLeast(1f),
        )
        onDrawBehind { if (!discovery) drawRect(field) }
    }) {
        val density = LocalDensity.current
        val targetWidth = with(density) { coverDecodeSize(maxWidth, 1f).width }
            .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 1088 else 1600)
        val targetHeight = with(density) { coverDecodeSize(maxHeight, 1f).height }
            .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 896 else 1200)
        val frameRatio = maxWidth / maxHeight.coerceAtLeast(1.dp)
        // A phone's narrow art column favours the jacket. Do not first fetch a wide
        // composition just to reduce it to a small letterboxed strip.
        val picture = rememberGalTileCover(game, tileInput, wide = !discovery || frameRatio >= 1.10f, visible = visible)
        val source = picture.source
        val preview by remember(tileInput, game.id, picture) {
            derivedStateOf { tileInput.visibleCovers[game.id]?.takeIf(picture::accepts) }
        }
        @Composable
        fun Picture(art: GalPreviewArt, opacity: () -> Float) {
            val fullScene = wide && picture.images.isScene(art.source) && galSceneArtworkFillsFrame(art.aspect, frameRatio, collectionPreview)
            val portraitBanner = !wide && !collectionPreview && art.aspect >= 1.35f
            val bounds = when {
                fullScene -> Modifier.fillMaxSize()
                discovery -> Modifier.align(Alignment.Center).fillMaxWidth().fillMaxHeight(.94f)
                portraitBanner -> Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(.72f)
                collectionPreview -> Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(.88f)
                compactLandscape -> Modifier.align(Alignment.CenterEnd).fillMaxWidth(.59f).fillMaxHeight(.82f)
                wide -> Modifier.align(Alignment.CenterEnd).fillMaxWidth(.69f).fillMaxHeight(.90f)
                else -> Modifier.align(Alignment.TopCenter).fillMaxWidth(.90f).fillMaxHeight(.66f)
            }
            Image(art.painter, contentDescription = null, contentScale = if (fullScene) ContentScale.Crop else ContentScale.Fit,
                alignment = when {
                    portraitBanner -> Alignment.TopCenter
                    collectionPreview -> Alignment.Center
                    wide -> BiasAlignment(.38f, 0f)
                    else -> BiasAlignment(0f, -.16f)
                },
                modifier = bounds.graphicsLayer { alpha = opacity() })
        }
        if (!visible) return@BoxWithConstraints
        if (!admit || !tileInput.mediaActive.value) {
            (picture.decoded ?: preview)?.let { Picture(it) { 1f } }
            return@BoxWithConstraints
        }
        if (tone != null) tone.Sample(picture.decoded ?: preview?.takeIf {
            source == null || it.source == source && it.fits(targetWidth, targetHeight)
        })
        if (source == null) {
            val hint = preview
            if (hint != null) Picture(hint) { 1f }
            else if (collectionPreview && picture.canRetry) {
                Box(Modifier.align(Alignment.Center).fillMaxHeight(.86f).aspectRatio(.74f)
                    .clip(RoundedCornerShape(12.dp))) {
                    MediaCoverLoading()
                }
            }
            if (picture.canRetry && collectionPreview) MediaCoverRetry(Modifier.align(if (discovery) Alignment.TopEnd else Alignment.BottomEnd),
                game.title, onRetry = picture::retry)
            return@BoxWithConstraints
        }
        // Do not decode another full scene on every keyboard repeat. The first frame
        // starts immediately; later selections promote the thumbnail only after settling.
        var admitted by remember { mutableStateOf(game.id) }
        LaunchedEffect(game.id) {
            if (admitted != game.id) delay(MangaMotion.Quick.toLong())
            admitted = game.id
        }
        val hint = preview
        if (admitted != game.id || hint != null && hint.source == source &&
            hint.fits(targetWidth, targetHeight) && picture.decoded == null && picture.revision == 0) {
            hint?.let { Picture(it) { 1f } }
            return@BoxWithConstraints
        }
        val revision = picture.revision
        key(picture, source, revision) {
            var fromMemory by remember { mutableStateOf(false) }
            picture.LoadScene(targetWidth, targetHeight, forTone = discovery) { fromMemory = it }
            val delivered = picture.decoded
            val arrival = animateFloatAsState(if (delivered != null) 1f else 0f,
                if (motion && !fromMemory) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
                label = "gal-stage-artwork")
            val upgrading by remember(arrival) { derivedStateOf { arrival.value < 1f } }
            if (upgrading && hint != null) Picture(hint) { 1f - arrival.value }
            delivered?.let { art -> Picture(art) { arrival.value } }
        }
    }
}

/** Fade only beneath the title/actions and the cover footline. The artwork center stays untouched. */
private fun Modifier.galStageFooterShade(shelfHeight: Dp, wide: Boolean, highContrast: Boolean): Modifier =
    drawWithCache {
        val titleHeight = (size.height - shelfHeight.toPx()).coerceAtLeast(1f)
        val midpoint = titleHeight * .60f
        val radius = midpoint.coerceAtLeast(1f)
        val center = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width else 0f, midpoint)
        val titleProtection = Brush.radialGradient(
            0f to GalNight.copy(alpha = if (highContrast) .91f else .72f),
            .53f to GalNight.copy(alpha = if (highContrast) .66f else .45f),
            1f to Color.Transparent,
            center = center,
            radius = radius,
        )
        val shelfTop = titleHeight.coerceAtMost(size.height)
        val rail = if (shelfTop < size.height) Brush.verticalGradient(
            0f to Color.Transparent,
            .43f to GalNight.copy(alpha = if (highContrast) .40f else .18f),
            1f to GalNight.copy(alpha = if (highContrast) .73f else .46f),
            startY = shelfTop,
            endY = size.height,
        ) else null
        val titleWidth = size.width * if (wide) .70f else 1.35f
        onDrawBehind {
            val scaleX = (titleWidth / radius).coerceAtLeast(1f)
            withTransform({ scale(scaleX, 1f, center) }) {
                drawCircle(titleProtection, radius = radius, center = center)
            }
            if (rail != null) drawRect(rail, topLeft = Offset(0f, shelfTop),
                size = Size(size.width, size.height - shelfTop))
        }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalStageTitle(
    game: GalGame,
    gameIndex: Int,
    gameCount: Int,
    dock: Boolean,
    primaryFocus: FocusRequester,
    onPrimaryFocus: () -> Unit,
    inlineActions: Boolean,
    short: Boolean,
    compactTitleSize: TextUnit?,
    titleLines: Int,
    showMetadata: Boolean,
    showSynopsis: Boolean,
    busy: Boolean,
    discover: Boolean,
    primaryAction: GalStageAction,
    heroTitleWidth: Dp?,
    feature: GalCatalogCard?,
    activityScope: GalRecentScope,
    shelfLabel: String?,
    onPlay: () -> Unit,
    installedRelease: GalGame?,
    installedAction: String?,
    editionCount: Int,
    onVersions: () -> Unit,
    onPlayInstalled: (GalGame) -> Unit,
    onDetails: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    modifier: Modifier,
) {
    val primaryLabel = primaryAction.label
    val compactLandscape = compactTitleSize != null && short
    val actionGlyph = if (compactLandscape) 17.dp else 21.dp
    val hero = heroTitleWidth != null
    val captionArrival = galPaneArrival(game.id, gameIndex, if (hero) 0.dp else 6.dp)
    val metadata = remember(game, discover, editionCount, feature, shelfLabel) {
        if (discover) listOfNotNull(
            when {
                editionCount > 1 -> "本机 $editionCount 版"
                editionCount == 1 -> "已入库"
                else -> null
            }, game.onlineSource?.title,
            feature?.providerCount?.takeIf { it > 1 }?.let { "$it 个来源" },
            "可在线游玩".takeIf { game.browserPlayable && editionCount == 0 },
        ).joinToString(" · ") else listOfNotNull(
            "已隐藏".takeIf { game.hidden },
            shelfLabel,
            galLibraryLocationLabel(game),
            game.playStatus.takeUnless { it == GalPlayStatus.UNMARKED }?.title,
        ).joinToString(" · ")
    }
    val activity = if (discover) null else {
        val today = localToday()
        remember(game, today, activityScope, primaryAction.sessionSummary) {
            galActivityLabel(game, activityScope, sessionSummary = primaryAction.sessionSummary, today = today)
        }
    }
    val position = "${gameIndex + 1} / $gameCount"
    @Composable
    fun Title(modifier: Modifier = Modifier) {
        Column(modifier.then(captionArrival), verticalArrangement = Arrangement.spacedBy(if (short) 2.dp else 5.dp)) {
            val style = when {
                compactTitleSize != null -> MaterialTheme.typography.titleLarge.copy(
                    fontSize = compactTitleSize, lineHeight = compactTitleSize * 1.23f)
                short -> MaterialTheme.typography.headlineMedium
                else -> MaterialTheme.typography.displaySmall
            }.copy(shadow = GalTitleShadow)
            if (showMetadata && (metadata.isNotBlank() || gameCount > 1)) {
                val metadataStyle = if (compactLandscape) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (hero) 7.dp else 10.dp)) {
                    if (gameCount > 1) Text(position, color = GalAccent, fontWeight = FontWeight.Bold,
                        modifier = if (hero) Modifier else Modifier.background(GalNight.copy(alpha = .67f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        style = metadataStyle.copy(shadow = GalTitleShadow), maxLines = 1)
                    if (metadata.isNotBlank()) Text(metadata, Modifier.weight(1f), color = GalMuted,
                        style = metadataStyle.copy(shadow = GalTitleShadow), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(if (!showMetadata && shelfLabel != null) "$shelfLabel · ${game.title}" else game.title, Modifier.semantics {
                heading()
                if (gameCount > 1 && !showMetadata) stateDescription = "第 ${gameIndex + 1} 部，共 $gameCount 部"
            }, color = GalInk, style = style, fontWeight = FontWeight.Bold,
                minLines = if (hero) titleLines else 1, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
            if (!short && !dock && activity != null) {
                Text(activity, color = GalAccent, style = MaterialTheme.typography.bodySmall.copy(shadow = GalTitleShadow),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (showSynopsis) {
                val excerpt = remember(game.synopsis, feature) {
                    val main = feature?.group?.main
                    val text = game.synopsis.ifBlank {
                        listOfNotNull(main?.info?.developer, main?.released, main?.info?.tags?.take(3)?.joinToString(" · "))
                            .filter { it.isNotBlank() && it != game.title }.distinct().joinToString(" · ")
                    }
                    text.take(640).trimEnd { it.isHighSurrogate() }
                }
                if (excerpt.isNotBlank()) Text(excerpt, color = GalMuted, style = MaterialTheme.typography.bodyMedium.copy(shadow = GalTitleShadow),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    fun Actions(frame: Modifier) {
        var playFocused by remember(game.id, game.addedAt, primaryLabel, primaryAction.enabled) { mutableStateOf(false) }
        val gap = if (compactLandscape) 2.dp else 6.dp
        @Composable
        fun Primary(placement: Modifier, labelOnly: Boolean = false) = key(game.id, game.addedAt, primaryLabel, primaryAction.enabled) {
            MotionButton(
                onClick = onPlay, enabled = !busy && primaryAction.enabled,
                modifier = placement.heightIn(min = if (compactLandscape) 42.dp else 48.dp)
                    .focusRequester(primaryFocus).onFocusChanged {
                        playFocused = it.isFocused
                        if (it.isFocused && !busy) onPrimaryFocus()
                    },
                shape = RoundedCornerShape(24.dp),
                border = if (playFocused) BorderStroke(2.dp, GalOnAccent) else null,
                colors = ButtonDefaults.buttonColors(containerColor = GalAccent, contentColor = GalOnAccent,
                    disabledContainerColor = GalPanel, disabledContentColor = GalMuted),
                contentPadding = PaddingValues(horizontal = if (compactLandscape || labelOnly) 10.dp else if (short || dock) 14.dp else 18.dp,
                    vertical = if (compactLandscape) 5.dp else 9.dp),
            ) {
                if (!labelOnly) {
                    Icon(galPrimaryGlyph(primaryLabel), null, Modifier.size(if (compactLandscape) 15.dp else 20.dp))
                    Spacer(Modifier.width(if (compactLandscape) 3.dp else 5.dp))
                }
                Text(primaryLabel, fontWeight = FontWeight.Bold,
                    style = if (compactLandscape) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        @Composable
        fun Favorite() {
            val action = if (game.favorite) "取消收藏" else "收藏"
            GalStageIcon(action, onToggleFavorite, enabled = !busy) {
                MotionSwap(game.favorite, Modifier.size(actionGlyph)) { saved ->
                    Icon(if (saved) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                        if (saved) "取消收藏" else "收藏", Modifier.size(actionGlyph), tint = if (saved) GalAccent else GalInk)
                }
            }
        }
        @Composable
        fun Secondary(nameInstalled: Boolean = false) {
            if (hero) Favorite()
            if (discover && editionCount > 0) key(installedRelease?.id, installedAction) {
                val label = when {
                    installedRelease != null -> installedAction ?: installedRelease.playLabel()
                    editionCount > 1 -> "选择本机版本"
                    else -> "查看本机版本"
                }
                val icon = if (installedRelease != null) Icons.Outlined.PlayArrow else Icons.Outlined.Layers
                val activate: () -> Unit = if (installedRelease != null) ({ onPlayInstalled(installedRelease) }) else onVersions
                if (nameInstalled) MotionTextButton(onClick = activate, enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(icon, null, Modifier.size(actionGlyph), tint = GalInk)
                    Spacer(Modifier.width(4.dp))
                    Text(label, color = GalInk, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else GalStageIcon(label, activate, enabled = !busy) {
                    Icon(icon, label, Modifier.size(actionGlyph), tint = GalInk)
                }
            }
            if (onDetails != null) {
                val hasOnlineDetail = remember(game) { !game.hidden && game.storedGalOnlineGame() != null }
                val label = if (hasOnlineDetail) "作品详情" else "本机作品详情"
                GalStageIcon(label, onDetails, enabled = !busy) {
                    Icon(Icons.Outlined.Info, label,
                        Modifier.size(actionGlyph), tint = GalInk)
                }
            }
            if (!hero) Favorite()
        }
        BoxWithConstraints(frame) {
            if (hero) {
                // Budget both secondary targets even before an installed edition is resolved.
                // Never move the primary or the favorite button to make room for the new action.
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val labelOnly = maxWidth < 174.dp + 62.dp * scale
                val showInstalledName = maxWidth >= 176.dp + 182.dp * scale
                if (maxWidth < 132.dp + 62.dp * scale) {
                    Column {
                        Primary(Modifier.fillMaxWidth(), labelOnly = true)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(gap)) { Secondary() }
                    }
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalAlignment = Alignment.CenterVertically) {
                    Primary(Modifier.weight(1f, fill = false), labelOnly)
                    Secondary(nameInstalled = showInstalledName)
                }
                return@BoxWithConstraints
            }
            val secondaryCount = 1 + (if (onDetails != null) 1 else 0) +
                (if (discover && editionCount > 0) 1 else 0)
            val textRoom = if (primaryLabel.length > 6) 98.dp else 58.dp
            val minimum = (48.dp + gap) * secondaryCount +
                (if (compactLandscape) 44.dp else 62.dp) + textRoom * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val nameInstalled = !compactLandscape && maxWidth >= minimum + 156.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            if (maxWidth < minimum) {
                Column {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(gap),
                        itemVerticalAlignment = Alignment.CenterVertically) { Secondary() }
                    Primary(Modifier.fillMaxWidth())
                }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically) {
                Primary(Modifier.weight(1f, fill = false))
                Secondary(nameInstalled)
            }
        }
    }

    if (heroTitleWidth != null) {
        Column(modifier, verticalArrangement = Arrangement.SpaceBetween) {
            Title(Modifier.width(heroTitleWidth))
            key(game.id) { Actions(Modifier.fillMaxWidth().padding(top = 10.dp)) }
        }
    } else if (inlineActions) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 12.dp),
            verticalAlignment = Alignment.Bottom) {
            Title(Modifier.weight(.42f))
            key(game.id) { Actions(Modifier.weight(.58f)) }
        }
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 9.dp)) {
            Title(Modifier.fillMaxWidth())
            key(game.id) { Actions(Modifier.fillMaxWidth()) }
        }
    }
}

/** Only the artwork takes arrow keys, leaving focus travel between actions intact. A
 * provider merge during a drag cancels it rather than stepping through the new order. */
@Composable
private fun Modifier.galFeatureNavigation(
    id: String, positions: Map<String, Int>, index: Int, enabled: Boolean, rtl: Boolean,
    step: (Int) -> Boolean,
): Modifier {
    if (!enabled || positions.size < 2) return this
    val latest by rememberUpdatedState(step)
    val forward = if (rtl) -1 else 1
    val keys = onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || event.galShortcut) false
        else when (event.key) {
            Key.DirectionLeft -> latest(-forward)
            Key.DirectionRight -> latest(forward)
            else -> false
        }
    }.semantics {
        stateDescription = "第 ${index + 1} 部，共 ${positions.size} 部"
        customActions = buildList {
            if (index > 0) add(CustomAccessibilityAction("上一部作品") { latest(-1) })
            if (index < positions.size - 1) add(CustomAccessibilityAction("下一部作品") { latest(1) })
        }
    }
    if (LocalPlatformAccessibilityPreferences.current.touchExploration) return keys
    return keys.pointerInput(id, positions, rtl) {
        val threshold = 32.dp.toPx()
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onDragCancel = { distance = 0f },
            onDragEnd = {
                if (distance < -threshold) latest(forward)
                else if (distance > threshold) latest(-forward)
            },
        ) { change, amount -> change.consume(); distance += amount }
    }
}

@Composable
private fun GalCoverShelf(
    games: List<GalGame>,
    selectedId: String,
    selectedIndex: Int,
    height: Dp,
    side: Dp,
    short: Boolean,
    compactLandscape: Boolean,
    wideTiles: Boolean,
    enabled: Boolean,
    tileInput: GalTileInput,
    onSelect: (String) -> Unit,
    onKeyboardFocus: (String) -> Unit,
    onDragChanged: (Boolean) -> Unit,
    onDetails: (GalGame) -> Unit,
    modifier: Modifier,
    cellWidth: Dp? = null,
) {
    val motion = LocalMotionEnabled.current && !LocalPlatformAccessibilityPreferences.current.touchExploration
    val pages = rememberPagerItems(games) { it.id }
    val pager = rememberPagerState(initialPage = selectedIndex, pageCount = pages.pageCount)
    val viewport = rememberGalViewport(pager)
    val idOrder = remember(games) { games.map { it.id } }
    val latestOrder by rememberUpdatedState(idOrder)
    val latestSelected by rememberUpdatedState(selectedId)
    val latestSelect by rememberUpdatedState(onSelect)
    val latestDragChanged by rememberUpdatedState(onDragChanged)
    val width = cellWidth ?: (height * (if (wideTiles) 1.45f else .76f)).coerceAtLeast(48.dp)
    val top = if (compactLandscape) 4.dp else 5.dp
    val bottom = if (compactLandscape) 4.dp else if (short) 7.dp else 15.dp
    var userDrag by remember { mutableStateOf(false) }

    val visible = LocalGalFeatureVisible.current
    LaunchedEffect(pager, idOrder, selectedId, width, motion, userDrag, enabled, visible) {
        if (!enabled || !visible) return@LaunchedEffect
        val target = selectedIndex
        if (target >= 0 && !userDrag) {
            withFrameNanos { }
            val layout = pager.layoutInfo
            val page = layout.visiblePagesInfo.firstOrNull { it.key == selectedId }
            if (page != null && page.offset >= layout.viewportStartOffset &&
                page.offset + layout.pageSize <= layout.viewportEndOffset) return@LaunchedEffect
            if (pager.currentPage == target && pager.currentPageOffsetFraction == 0f) return@LaunchedEffect
            if (motion && kotlin.math.abs(pager.currentPage - target) <= 8) pager.animateScrollToPage(target, animationSpec = tween(MangaMotion.Content,
                easing = MangaMotion.EnterEasing))
            else pager.scrollToPage(target)
        }
    }

    LaunchedEffect(pager, enabled) {
        if (!enabled) return@LaunchedEffect
        var owner: DragInteraction.Start? = null
        var ownedOrder = emptyList<String>()
        var startId: String? = null
        var startPage = 0
        fun setDragging(value: Boolean) {
            userDrag = value
            latestDragChanged(value)
        }
        try {
            pager.interactionSource.interactions.collectLatest { drag ->
                when (drag) {
                    is DragInteraction.Start -> {
                        owner = drag
                        startId = latestSelected
                        startPage = pager.settledPage
                        ownedOrder = latestOrder
                        setDragging(true)
                    }
                    is DragInteraction.Cancel -> if (owner === drag.start) {
                        owner = null
                        setDragging(false)
                    }
                    is DragInteraction.Stop -> if (owner === drag.start) {
                        owner = null
                        try {
                            withFrameNanos { }
                            snapshotFlow { !pager.isScrollInProgress || ownedOrder != latestOrder ||
                                startId != latestSelected }.first { it }
                            if (ownedOrder == latestOrder && startId == latestSelected) {
                                // Several tiles can fit at once. Keep the selected slot, rather than
                                // jumping to the first item after a tiny swipe that snapped back.
                                val origin = startId?.let(ownedOrder::indexOf) ?: -1
                                val delta = pager.settledPage - startPage
                                if (origin >= 0 && delta != 0) {
                                    latestSelect(ownedOrder[(origin + delta).coerceIn(ownedOrder.indices)])
                                }
                            }
                        } finally {
                            setDragging(false)
                        }
                    }
                    else -> Unit
                }
            }
        } finally {
            setDragging(false)
        }
    }

    HorizontalPager(
        state = pager,
        pageSize = PageSize.Fixed(width),
        pageSpacing = if (compactLandscape) 6.dp else if (short) 8.dp else 12.dp,
        contentPadding = PaddingValues(start = side, end = side, top = top, bottom = bottom),
        beyondViewportPageCount = 1,
        userScrollEnabled = enabled,
        flingBehavior = if (motion) PagerDefaults.flingBehavior(pager)
            else PagerDefaults.flingBehavior(pager, snapAnimationSpec = snap()),
        key = pages.pageKey,
        modifier = modifier.height(height + top + bottom).focusGroup(),
    ) { index ->
        val game = pages.itemAt(index, games) ?: return@HorizontalPager
        GalCover(
            game = game,
            visible = LocalGalFeatureVisible.current && viewport.showsGalRow(game.id),
            selected = game.id == selectedId,
            enabled = enabled,
            wideTile = wideTiles,
            compact = compactLandscape,
            tileInput = tileInput,
            onSelect = {
                if (!userDrag && !pager.isScrollInProgress) {
                    if (selectedId == game.id) onDetails(game) else onSelect(game.id)
                }
            },
            onKeyboardFocus = { onKeyboardFocus(game.id) },
            onActivate = {
                if (!userDrag) {
                    onSelect(game.id)
                    onDetails(game)
                }
            },
            preview = true, modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun GalGameGrid(
    games: List<GalGame>,
    selectedId: String,
    selectedIndex: Int,
    side: Dp,
    minWidth: Dp,
    gap: Dp,
    cardHeight: Dp?,
    state: LazyGridState,
    lastSelection: MutableState<String?>,
    enabled: Boolean,
    tileInput: GalTileInput,
    onSelect: (String) -> Unit,
    onKeyboardFocus: (String) -> Unit,
    onDetails: (GalGame) -> Unit,
    previewFirst: Boolean,
    local: Boolean,
    selectedOrigin: String?,
    pictureLimit: Dp?,
    modifier: Modifier,
    revealSelected: Boolean = false,
    intro: (@Composable () -> Unit)? = null,
) {
    val compact = cardHeight != null
    val viewport = rememberGalViewport(state)
    val motion = LocalMotionEnabled.current && !LocalPlatformAccessibilityPreferences.current.touchExploration
    DisposableEffect(tileInput, state, selectedId) {
        val enter = {
            val layout = state.layoutInfo
            tileInput.focusVisible(selectedId, layout.visibleItemsInfo.mapNotNull { item ->
                val id = item.key as? String ?: return@mapNotNull null
                val top = item.offset.y
                val bottom = top + item.size.height
                if (bottom <= layout.viewportStartOffset || top >= layout.viewportEndOffset) null
                else id to (top >= layout.viewportStartOffset && bottom <= layout.viewportEndOffset)
            })
        }
        tileInput.enterVisible = enter
        onDispose { if (tileInput.enterVisible === enter) tileInput.enterVisible = null }
    }
    // Merging a late provider may change a work ID or which tile is first. Only a new
    // user-selected origin is allowed to pull the viewport away from the current row.
    val anchor = selectedOrigin
    LaunchedEffect(state, anchor, selectedId, selectedIndex, motion, revealSelected, enabled) {
        if (!enabled) return@LaunchedEffect
        if (revealSelected || anchor != null && lastSelection.value != anchor) {
            withFrameNanos { }
            val layout = state.layoutInfo
            if (!state.isScrollInProgress && layout.visibleItemsInfo.none {
                    it.key == selectedId && it.offset.y >= layout.viewportStartOffset &&
                        it.offset.y + it.size.height <= layout.viewportEndOffset
                }) {
                if (motion && kotlin.math.abs(state.firstVisibleItemIndex - selectedIndex) <= 16)
                    state.animateScrollToItem(selectedIndex) else state.scrollToItem(selectedIndex)
            }
            lastSelection.value = anchor
        }
    }
    Box(modifier) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minWidth),
            state = state,
            modifier = Modifier.fillMaxSize().focusGroup(),
            contentPadding = PaddingValues(start = side, end = side,
                top = if (compact) 6.dp else 14.dp, bottom = if (compact) 12.dp else 24.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(if (compact) gap else 14.dp),
        ) {
            if (intro != null) item(key = "discover:feature", span = { GridItemSpan(maxLineSpan) }) {
                CompositionLocalProvider(LocalGalFeatureVisible provides viewport.showsGalRow("discover:feature")) {
                    Column(Modifier.fillMaxWidth()) { intro() }
                }
            }
            items(games, key = { it.id }) { game ->
                val open = {
                    onSelect(game.id)
                    onDetails(game)
                }
                val marked = previewFirst || selectedOrigin != null
                GalCover(game, marked && game.id == selectedId, enabled, wideTile = false, compact = compact, tileInput = tileInput,
                    visible = viewport.showsGalRow(game.id),
                    onSelect = { if (previewFirst && game.id != selectedId) onSelect(game.id) else open() },
                    onKeyboardFocus = { onKeyboardFocus(game.id) }, onActivate = open, pictureLimit = pictureLimit,
                    preview = previewFirst, local = local, caption = when {
                        local -> remember(game, tileInput.sort) {
                            listOfNotNull(game.shelfSortLabel(tileInput.sort), galLibraryLocationLabel(game)).joinToString(" · ")
                        }
                        compact -> null
                        else -> galCardByline(game, tileInput.card(game.id))
                    },
                    modifier = Modifier.fillMaxWidth().then(if (cardHeight != null && !local) Modifier.height(cardHeight) else Modifier))
            }
        }
        if (platformKind == PlatformKind.DESKTOP) {
            DesktopVerticalScrollbar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
        }
    }
}

@Composable
private fun rememberGalTileCover(game: GalGame, tileInput: GalTileInput, wide: Boolean, visible: Boolean): GalCoverState {
    val images = tileInput.card(game.id)?.images ?: remember(game.cover, game.artwork) {
        GalCoverImages(game.cover, game.artwork)
    }
    // A pinned or prefetched cell may outlive its viewport. Do not let its remembered
    // painter (including the stage's preview registration) retain the decoded bitmap.
    return remember(game.id, game.addedAt, game.onlineSource, game.onlinePage, images, wide, visible) { GalCoverState(images, wide) }
}

/** Long press on a touch display, or use right click / Shift+F10 on the desktop. Commands
 * belong to the pressed work, even if a different work is displayed in the preview. */
@Composable
private fun GalTileActions(
    game: GalGame, tileInput: GalTileInput, picture: GalCoverState, enabled: Boolean,
    onOpen: () -> Unit, modifier: Modifier, content: @Composable (onHold: () -> Unit) -> Unit,
) {
    var touchMenu by remember(game.id, game.addedAt, tileInput, game.onlinePage) { mutableStateOf(false) }
    val desktop = platformKind == PlatformKind.DESKTOP
    val actions: List<ActionMenuEntry> = if (enabled && (desktop || touchMenu)) buildList {
        add(ActionMenuEntry("作品详情", icon = Icons.Outlined.Info, onClick = onOpen))
        val editions = tileInput.card(game.id)?.editions ?: 0
        if (editions > 0) add(ActionMenuEntry(if (editions > 1) "选择本机版本" else "查看本机版本", icon = Icons.Outlined.Layers) {
            tileInput.versions.value(game)
        })
        add(ActionMenuEntry(if (game.favorite) "取消收藏" else "收藏",
            icon = if (game.favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder) {
            tileInput.favorite.value(game)
        })
        if (picture.canRetry) add(ActionMenuEntry("重试封面", icon = Icons.Outlined.Refresh, onClick = picture::retry))
    } else emptyList()
    fun presence(visible: Boolean) {
        if (visible) {
            tileInput.cancel()
            tileInput.menuId = game.id
        } else if (tileInput.menuId == game.id) tileInput.menuId = null
    }
    DisposableEffect(tileInput, game.id) {
        onDispose { if (tileInput.menuId == game.id) tileInput.menuId = null }
    }
    Box(modifier) {
        DesktopContextMenuArea(actions, onMenuOpened = { presence(true) }, onMenuPresenceChange = ::presence) {
            content {
                if (enabled) {
                    presence(true)
                    touchMenu = true
                }
            }
        }
        AnchoredActionMenu(touchMenu && enabled, actions, { touchMenu = false }, alignToStart = true,
            onPresenceChange = ::presence, onKeyboardDismiss = {
                touchMenu = false
                tileInput.requesters[game.id]?.let { runCatching { it.requestFocus() } }
            })
    }
}

/** The row, cover and gamepad use the same down/up identity even if a feed changes under focus. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Modifier.galGameTarget(
    game: GalGame, selected: Boolean, enabled: Boolean, visible: Boolean, tileInput: GalTileInput, interaction: MutableInteractionSource,
    shape: RoundedCornerShape, onFocus: (Boolean) -> Unit, onKeyboardFocus: () -> Unit,
    onSelect: () -> Unit, onActivate: () -> Unit, onHold: () -> Unit, preview: Boolean,
): Modifier {
    val id = game.id
    val selectedGame = selected
    val keyboardNavigation = rememberKeyboardNavigation()
    val focusManager = LocalFocusManager.current
    val requester = remember(id) { FocusRequester() }
    // A pinned or prefetched neighbor must not pull the viewport away on Back.
    // Ordinary directional focus traversal still belongs to the lazy container.
    DisposableEffect(id, tileInput) { onDispose { tileInput.setFocus(id, false) } }
    if (visible && enabled) DisposableEffect(id, tileInput, requester) {
        tileInput.requesters[id] = requester
        onDispose {
            if (tileInput.requesters[id] === requester) tileInput.requesters.remove(id)
        }
    }
    return this.focusRequester(requester)
        .onFocusChanged {
            tileInput.setFocus(id, it.isFocused && enabled)
            val focused = it.isFocused && enabled && keyboardNavigation()
            onFocus(focused)
            if (focused) onKeyboardFocus()
        }
        .onPreviewKeyEvent { event ->
            // A nested retry button owns its own focus and confirm gesture.
            if (tileInput.focusedId != id) return@onPreviewKeyEvent false
            if (!enabled || event.galShortcut) {
                tileInput.cancel()
                return@onPreviewKeyEvent false
            }
            val direction = when (event.key) {
                Key.DirectionLeft -> FocusDirection.Left
                Key.DirectionRight -> FocusDirection.Right
                Key.DirectionUp -> FocusDirection.Up
                Key.DirectionDown -> FocusDirection.Down
                else -> null
            }
            if (direction != null && event.type == KeyEventType.KeyDown) {
                tileInput.cancel()
                return@onPreviewKeyEvent focusManager.moveFocus(direction)
            }
            when (event.key) {
                Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.ButtonA -> {
                    if (event.type == KeyEventType.KeyDown) tileInput.press(game, event.key)
                    if (event.type == KeyEventType.KeyUp && tileInput.release(game, event.key)) onActivate()
                    true
                }
                else -> false
            }
        }
        .clip(shape)
        .semantics { this.selected = selectedGame }
        .combinedClickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = if (preview && !selected) "预览《${game.title}》" else "查看《${game.title}》详情",
            onLongClickLabel = "作品操作", onLongClick = onHold, onClick = onSelect)
        .motionPress(interaction, enabled = enabled, pressedScale = .98f, showKeyboardFocus = false)
}

@Composable
private fun GalGameList(
    games: List<GalGame>, selectedId: String, selectedIndex: Int, side: Dp, compact: Boolean, previewFirst: Boolean,
    enabled: Boolean, tileInput: GalTileInput, onSelect: (String) -> Unit, onKeyboardFocus: (String) -> Unit,
    primaryAction: @Composable (GalGame, Boolean) -> GalStageAction, onPlay: (GalGame) -> Unit, onDetails: (GalGame) -> Unit,
    modifier: Modifier, state: LazyListState, selection: MutableState<String?>, recentScope: GalRecentScope?,
    explicitSelection: Boolean, revealSelected: Boolean,
) {
    val today = if (recentScope != null) localToday() else null
    val viewport = rememberGalViewport(state)
    val keyboardNavigation = rememberKeyboardNavigation()
    var lastSelection by selection
    val motion = LocalMotionEnabled.current && !LocalPlatformAccessibilityPreferences.current.touchExploration
    DisposableEffect(tileInput, state, selectedId) {
        val enter = {
            val layout = state.layoutInfo
            tileInput.focusVisible(selectedId, layout.visibleItemsInfo.mapNotNull { item ->
                val id = item.key as? String ?: return@mapNotNull null
                val bottom = item.offset + item.size
                if (bottom <= layout.viewportStartOffset || item.offset >= layout.viewportEndOffset) null
                else id to (item.offset >= layout.viewportStartOffset && bottom <= layout.viewportEndOffset)
            })
        }
        tileInput.enterVisible = enter
        onDispose { if (tileInput.enterVisible === enter) tileInput.enterVisible = null }
    }
    LaunchedEffect(selectedId, selectedIndex, state, motion, explicitSelection, revealSelected, enabled) {
        if (!enabled || !revealSelected && (!explicitSelection || lastSelection == selectedId)) return@LaunchedEffect
        withFrameNanos { }
        val layout = state.layoutInfo
        if (!state.isScrollInProgress && layout.visibleItemsInfo.none {
                it.key == selectedId && it.offset >= layout.viewportStartOffset && it.offset + it.size <= layout.viewportEndOffset
            }) {
            if (motion && kotlin.math.abs(state.firstVisibleItemIndex - selectedIndex) <= 16)
                state.animateScrollToItem(selectedIndex) else state.scrollToItem(selectedIndex)
        }
        lastSelection = selectedId
    }
    BoxWithConstraints(modifier) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val room = (maxWidth - side * 2).coerceAtLeast(0.dp)
        // Reserve space for the complete action, then the Chinese title. Dates can
        // move into a leading column without inserting synthetic rows into the index.
        val extra = scale - 1f
        val textAction = !previewFirst && room >= 374.dp + 216.dp * extra
        val actionWidth = if (textAction) 118.dp * scale else 48.dp
        val timeWidth = if (recentScope != null && room - actionWidth >= 376.dp + 196.dp * extra)
            82.dp * scale else 0.dp
        val body = room - actionWidth - timeWidth
        val inset = if (body >= 244.dp) 10.dp else 6.dp
        val gap = if (body >= 278.dp) 12.dp else 8.dp
        val jacket = when {
            body < 186.dp + 68.dp * extra -> 0.dp
            compact || body < 244.dp + 90.dp * extra -> 44.dp
            body >= 336.dp -> 64.dp
            else -> 54.dp
        }
        val quiet = if (LocalPlatformAccessibilityPreferences.current.increaseContrast) GalMuted else Color(0xFFC3C9D3)
        LazyColumn(Modifier.fillMaxSize().focusGroup(), state = state,
            contentPadding = PaddingValues(horizontal = side, vertical = if (compact) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            items(games, key = { it.id }) { game ->
                val selected = game.id == selectedId && (previewFirst || explicitSelection)
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                var focused by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(if (compact) 10.dp else 14.dp)
                val visible = viewport.showsGalRow(game.id)
                val action = if (visible) primaryAction(game, !previewFirst) else GalStageAction("查看详情", enabled = false)
                val details = {
                    onSelect(game.id)
                    onDetails(game)
                }
                val label = if (previewFirst) "查看版本详情" else action.label
                val glyph = if (previewFirst) Icons.Outlined.Info else galPrimaryGlyph(label)
                val canAct = enabled && visible && (previewFirst || action.enabled)
                val onAction: () -> Unit = {
                    if (canAct && !state.isScrollInProgress) {
                        if (previewFirst) details()
                        else {
                            onSelect(game.id)
                            onPlay(game)
                        }
                    }
                }
                val marker = tileInput.names.value[game.id]
                val version = remember(game, marker) {
                    listOfNotNull("已隐藏".takeIf { game.hidden }, marker, galLibraryLocationLabel(game)).joinToString(" · ")
                }
                val accessible = "${game.title} · $version · $label"
                val picture = rememberGalTileCover(game, tileInput, wide = false, visible = visible && jacket > 0.dp)
                if (previewFirst) GalPreviewRegistration(tileInput, game.id, picture.decoded)
                val time = if (timeWidth > 0.dp && recentScope != null && today != null) {
                    remember(game, recentScope, today) {
                        val at = game.activityAt(recentScope)
                        if (at <= 0L) null else readingHistoryDay(localDateAt(at), today) to formatInstantMillis(at, "HH:mm")
                    }
                } else null
                val activity = remember(game, recentScope, today, time, action.sessionSummary, tileInput.sort) {
                    val order = tileInput.sort
                    val score = game.personalScore?.takeUnless { order == GalLibrarySort.SCORE }?.let { "$it / 10" }
                    if (recentScope != null && today != null) {
                        val event = galActivityLabel(game, recentScope, compact = true, sessionSummary = action.sessionSummary,
                            today = today, separateClock = time != null)
                        val includesTime = action.sessionSummary == null && !game.showsRequest(recentScope) && game.playtimeMillis > 0L
                        val sorted = if (order == GalLibrarySort.TIME && includesTime) null else game.shelfSortLabel(order)
                        listOfNotNull(event, sorted, score).joinToString(" · ").takeIf(String::isNotBlank)
                    } else listOfNotNull(game.shelfSortLabel(order), action.sessionSummary,
                            game.playStatus.takeUnless { it == GalPlayStatus.UNMARKED }?.title, score,
                            game.playtimeMillis.takeIf {
                                order != GalLibrarySort.TIME && it > 0 && action.sessionSummary == null
                            }?.let { galTrackedTime(it) })
                        .joinToString(" · ").takeIf(String::isNotBlank)
                }
                Row(Modifier.fillMaxWidth().clip(shape).background(when {
                    selected -> GalAccent.copy(alpha = .14f)
                    hovered && enabled -> GalInk.copy(alpha = .07f)
                    else -> Color.Transparent
                }).then(if (focused) Modifier.border(2.dp, GalAccent, shape) else Modifier),
                    verticalAlignment = Alignment.CenterVertically) {
                    // The preview already owns the prominent launch control. Keep its
                    // neighbouring list read-only, with a stable details button on every row.
                    GalTileActions(game, tileInput, picture, enabled, details, Modifier.weight(1f)) { onHold ->
                        Row(Modifier.fillMaxWidth()
                            .galGameTarget(game, selected, enabled, visible, tileInput, interaction, shape,
                                onFocus = { focused = it }, onKeyboardFocus = { onKeyboardFocus(game.id) },
                                onSelect = { if (previewFirst && !selected) onSelect(game.id) else details() },
                                onActivate = details, onHold = onHold, preview = previewFirst)
                            .heightIn(min = 56.dp).padding(horizontal = inset, vertical = if (compact) 4.dp else 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (time != null) Column(Modifier.width(timeWidth), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(time.first, style = MaterialTheme.typography.labelLarge, color = GalInk,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(time.second, style = MaterialTheme.typography.bodySmall, color = quiet)
                            }
                            if (jacket > 0.dp) Box(Modifier.size(jacket, jacket * 1.36f)
                                .clip(RoundedCornerShape(8.dp)).background(GalInk.copy(alpha = .07f))) {
                                if (visible) GalCoverPicture(picture, active = tileInput.mediaActive.value)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(game.title, Modifier.weight(1f, fill = false), color = GalInk,
                                        style = if (body >= 300.dp && !compact) MaterialTheme.typography.titleMedium
                                            else MaterialTheme.typography.titleSmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (game.favorite) Icon(Icons.Outlined.Favorite, "已收藏", Modifier.size(14.dp), tint = GalAccent)
                                }
                                Text(version, color = if (marker != null) GalAccent else quiet,
                                    style = MaterialTheme.typography.bodySmall, maxLines = if (marker == null) 1 else 2,
                                    overflow = TextOverflow.Ellipsis)
                                if (activity != null) Text(activity, color = if (action.sessionSummary != null) GalAccent else quiet,
                                    style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (visible && !textAction && !previewFirst && (!action.enabled || label == "回到游戏"))
                                    Text(label, color = GalAccent, style = MaterialTheme.typography.labelMedium,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    // Never deliver a pointer or key release to a replacement action.
                    key(game.addedAt, label, previewFirst) {
                        val focus = Modifier.onFocusChanged {
                            if (it.isFocused && canAct && keyboardNavigation()) onKeyboardFocus(game.id)
                        }
                        if (textAction) {
                            MotionTextButton(onAction, focus.width(actionWidth).heightIn(min = 48.dp)
                                .semantics { contentDescription = accessible }, enabled = canAct,
                                colors = ButtonDefaults.textButtonColors(contentColor = GalAccent, disabledContentColor = quiet),
                                contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Icon(glyph, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        } else GalStageIcon(label, onAction, canAct, focus.size(48.dp), focusColor = GalInk) {
                            Icon(glyph, accessible, Modifier.size(21.dp), tint = if (canAct) GalInk else quiet)
                        }
                    }
                }
            }
        }
        if (platformKind == PlatformKind.DESKTOP) {
            DesktopVerticalScrollbar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
        }
    }
}

private fun galPrimaryGlyph(label: String) = when {
    label == "开始游戏" || label == "回到游戏" || label == "网页版游玩" ||
        label == "打开安卓版" || label.endsWith(" 打开") -> Icons.Outlined.PlayArrow
    label == "查看详情" -> Icons.Outlined.Info
    label == "游戏运行中" || label == "正在处理存档" || label == "正在结算游玩" || label == "检查安装中" ||
        label.startsWith("准备 ") -> Icons.Outlined.SportsEsports
    label == "查看资源" || label == "查看安装" -> Icons.Outlined.Download
    label == "选择运行方式" -> Icons.Outlined.Tune
    label == "查找资源" -> Icons.Outlined.Search
    else -> Icons.Outlined.FolderOpen
}

// A dispatch request is not evidence of a launch. Duration is only shown when the record has it.
internal fun galActivityLabel(
    game: GalGame, scope: GalRecentScope, compact: Boolean = false, sessionSummary: String? = null,
    today: LocalDate = localToday(), separateClock: Boolean = false,
): String? {
    val at = game.activityAt(scope)
    val request = game.showsRequest(scope)
    val event = if (at > 0L) {
        val time = if (separateClock) null else "${readingHistoryDay(localDateAt(at), today)} ${formatInstantMillis(at, "HH:mm")}"
        when {
            request && game.requestMinutes > 0 -> listOfNotNull(time, "已请求 ${game.requestedRunner?.title}",
                "补记 ${game.requestMinutes} 分钟").joinToString(" · ")
            request -> listOfNotNull(time, "已请求 ${game.requestedRunner?.title} 打开").joinToString(" · ")
            sessionSummary != null -> time
            time == null -> "已打开"
            compact -> "打开于 $time"
            else -> "上次打开 $time"
        }
    } else null
    val duration = game.playtimeMillis.takeIf { it > 0L && !request }?.let { "累计 ${galTrackedTime(it)}" }
    return listOfNotNull(sessionSummary, event, duration.takeUnless { compact && sessionSummary != null })
        .joinToString(" · ").takeIf(String::isNotBlank)
}

private fun GalGame.shelfSortLabel(order: GalLibrarySort): String? = when (order) {
    GalLibrarySort.ADDED -> addedAt.takeIf { it > 0L }?.let { "入库 ${formatInstantMillis(it, "yyyy-MM-dd")}" }
    GalLibrarySort.RECENT -> lastOpenedAt.takeIf { it > 0L }?.let { "打开 ${formatInstantMillis(it, "yyyy-MM-dd")}" }
        ?: "暂无打开记录"
    GalLibrarySort.SCORE -> personalScore?.let { "$it / 10" } ?: "未评分"
    GalLibrarySort.TIME -> "累计 ${galTrackedTime(playtimeMillis)}"
    else -> null
}

internal fun galLibraryLocationLabel(game: GalGame): String {
    // Show the launch file only. A relative path may disclose a user's folder structure.
    val entry = game.executable?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf(String::isNotBlank)
    return when {
        game.hasWindowsFolder -> listOfNotNull(if (game.runner == GalRunner.WINDOWS_JAPANESE) "Windows 转区"
            else "Windows", entry ?: "待选启动文件").joinToString(" · ")
        game.androidPackageName != null -> game.androidVersionCode?.let { "Android · 版本号 $it" } ?: "Android 应用"
        game.pspDocumentUri != null -> "本机 PSP 游戏"
        game.folderUri != null && game.runner == GalRunner.WINLATOR && entry != null -> "Winlator · $entry"
        game.folderUri != null -> if (game.engine == GalEngine.UNKNOWN) "本机游戏 · Android" else "Android · ${game.engine.title}"
        game.browserPlayable -> game.onlineSource?.let { "网页版 · ${it.title}" } ?: "网页版"
        game.steamId != null -> "Steam · ${game.steamId}"
        game.onlinePage != null -> game.onlineSource?.let { "${it.title} · 来源记录" } ?: "来源记录"
        else -> "等待关联游戏目录"
    }
}

private fun galCardByline(game: GalGame, card: GalCatalogCard?): String {
    val source = game.onlineSource?.title
    val extra = when {
        card != null && card.editions > 1 -> "本机 ${card.editions} 版"
        card != null && card.editions == 1 -> "已入库"
        card != null && card.providerCount > 1 -> "${card.providerCount} 个来源"
        game.browserPlayable -> "可在线游玩"
        else -> null
    }
    return listOfNotNull(extra, source).joinToString(" · ").ifBlank { "作品资料" }
}

@Composable
private fun GalPreviewRegistration(tileInput: GalTileInput, id: String, hint: GalPreviewArt?) {
    DisposableEffect(id, tileInput, hint) {
        if (hint != null) tileInput.visibleCovers[id] = hint
        onDispose {
            if (hint != null && tileInput.visibleCovers[id] === hint) tileInput.visibleCovers.remove(id)
        }
    }
}

@Composable
private fun GalCover(
    game: GalGame,
    selected: Boolean,
    enabled: Boolean,
    wideTile: Boolean,
    compact: Boolean,
    tileInput: GalTileInput,
    visible: Boolean,
    onSelect: () -> Unit,
    onKeyboardFocus: () -> Unit,
    onActivate: () -> Unit,
    preview: Boolean,
    modifier: Modifier,
    caption: String? = null,
    pictureLimit: Dp? = null,
    local: Boolean = false,
) {
    val shape = RoundedCornerShape(if (compact) 9.dp else 13.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val motion = LocalMotionEnabled.current && !LocalPlatformAccessibilityPreferences.current.touchExploration
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    var focused by remember { mutableStateOf(false) }
    val picture = rememberGalTileCover(game, tileInput, wideTile, visible)
    val imageReady = picture.decoded != null
    val showOverlayTitle = caption == null && !wideTile && imageReady
    val separateTitle = caption == null && visible && picture.source == null
    if (preview) GalPreviewRegistration(tileInput, game.id, picture.decoded)
    val emphasis = if (motion && !highContrast && wideTile && picture.decoded?.let {
        picture.images.isScene(it.source) && it.aspect >= 1.35f
    } == true) animateFloatAsState(
        when {
            focused || selected -> 1f
            hovered && enabled -> .50f
            else -> 0f
        }, tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing), label = "gal-cover-emphasis",
    ) else null
    @Composable
    fun Picture(frame: Modifier) {
        Box(frame.background(Color(0xFF272D39))
            .then(if (caption == null && !showOverlayTitle && !separateTitle) Modifier.semantics { contentDescription = game.title } else Modifier)) {
            if (visible) GalCoverPicture(picture,
                active = tileInput.mediaActive.value, discoveryPreview = wideTile && preview && tileInput.card(game.id) != null,
                modifier = if (emphasis != null) Modifier.graphicsLayer {
                    val zoom = 1f + .025f * emphasis.value
                    scaleX = zoom
                    scaleY = zoom
                } else Modifier)
            if (caption != null && picture.source == null && picture.canRetry) {
                MediaCoverRetry(Modifier.align(Alignment.BottomEnd), game.title, enabled, onRetry = picture::retry)
            }
            if (showOverlayTitle) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    .60f to Color.Transparent, 1f to GalNight.copy(alpha = .88f),
                )))
                val captionStyle = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge
                Text(game.title, color = GalInk, style = captionStyle.copy(shadow = GalTitleShadow),
                    maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(
                        start = if (compact) 5.dp else 9.dp, end = if (compact) 5.dp else 9.dp,
                        bottom = if (compact) 4.dp else 9.dp))
            }
            if (local && (game.hidden || game.playStatus != GalPlayStatus.UNMARKED)) {
                val status = if (game.hidden) "已隐藏" else game.playStatus.title
                Box(Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 6.dp,
                    end = if (game.favorite) 36.dp else 6.dp)
                    .background(GalNight.copy(alpha = .90f), RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 3.dp)) {
                    Text(status, color = GalInk, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (game.favorite) {
                Box(Modifier.align(Alignment.TopEnd).padding(if (wideTile || compact) 4.dp else 7.dp)
                    .size(if (compact) 16.dp else if (wideTile) 20.dp else 25.dp)
                    .clip(RoundedCornerShape(10.dp)).background(GalPanel), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Favorite, "已收藏", Modifier.size(if (compact) 10.dp else 14.dp), tint = GalAccent)
                }
            }
            if (focused || selected || hovered && enabled) {
                val edge = if (focused || highContrast) 2.5.dp else if (selected) 2.dp else 1.dp
                Box(Modifier.matchParentSize().border(edge,
                    if (focused || selected) GalAccent else GalInk.copy(alpha = .62f), shape))
            }
        }
    }
    GalTileActions(game, tileInput, picture, enabled, onActivate, modifier) { onHold ->
        val target = (if (caption != null) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
            .galGameTarget(game, selected, enabled, visible, tileInput, interaction, shape,
                onFocus = { focused = it }, onKeyboardFocus = onKeyboardFocus, onSelect = onSelect, onActivate = onActivate,
                onHold = onHold, preview = preview)
        if (caption != null) {
            Column(target.then(if (selected || focused) Modifier.background(GalAccent.copy(alpha = .10f)) else Modifier)) {
                val size = if (pictureLimit != null) Modifier.height(pictureLimit) else Modifier.aspectRatio(.73f)
                Picture(Modifier.fillMaxWidth().then(size).clip(shape))
                Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = if (compact) 4.dp else 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(game.title, color = GalInk, style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val marker = if (local) tileInput.names.value[game.id] else null
                    Text(if (marker == null) caption else "$marker · $caption",
                        color = if (marker != null) GalAccent else GalMuted,
                        style = if (local) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
                        maxLines = if (marker != null || local && tileInput.sort != GalLibrarySort.DEFAULT) 2 else 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        } else if (separateTitle) {
            // Keep artless games identifiable without painting a title inside the image.
            Column(target) {
                Picture(Modifier.fillMaxWidth().weight(1f).clip(shape))
                Text(game.title, Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 2.dp),
                    color = GalInk, style = MaterialTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else Picture(target)
    }
}

@Composable
private fun GalStageEmpty(
    view: GalView,
    query: String,
    busy: Boolean,
    loadingLibrary: Boolean,
    emptyMessage: String?,
    compactLandscape: Boolean,
    onManageSources: (() -> Unit)?,
    onSearch: (() -> Unit)?,
    onImport: () -> Unit,
    onClearQuery: () -> Unit,
    onOpenLibrary: () -> Unit,
    onRetry: (() -> Unit)?,
    onClearFilters: (() -> Unit)?,
    clearFiltersLabel: String,
    onExpandSearch: (() -> Unit)?,
    onLocalGames: (() -> Unit)?,
    modifier: Modifier,
) {
    val hasQuery = query.isNotBlank()
    val title = emptyMessage?.takeIf(String::isNotBlank) ?: when {
        loadingLibrary -> "正在读取游戏库…"
        hasQuery -> "没有匹配的游戏"
        view == GalView.DISCOVER -> "暂时没有发现作品"
        view == GalView.RECENT -> "还没有打开游戏或发出启动请求"
        view == GalView.FAVORITES -> "还没有收藏的游戏"
        else -> "添加你的第一部 Galgame"
    }
    val action = when {
        onManageSources != null -> "管理来源"
        onSearch != null -> "搜索当前来源"
        onExpandSearch != null -> "搜索全部已启用来源"
        onRetry != null -> if (view == GalView.DISCOVER) "重试来源" else "重新读取游戏库"
        onClearFilters != null -> clearFiltersLabel
        hasQuery -> "清除搜索"
        view == GalView.DISCOVER -> null
        view == GalView.RECENT || view == GalView.FAVORITES -> "打开游戏库"
        else -> "添加游戏"
    }
    val onClick = when {
        onManageSources != null -> onManageSources
        onSearch != null -> onSearch
        onExpandSearch != null -> onExpandSearch
        onRetry != null -> onRetry
        onClearFilters != null -> onClearFilters
        hasQuery -> onClearQuery
        view == GalView.RECENT || view == GalView.FAVORITES -> onOpenLibrary
        else -> onImport
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        Column(Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 6.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = GalInk,
                style = if (emptyMessage == null && !compactLandscape) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 440.dp))
            if (onLocalGames != null) MaterialTheme(colorScheme = GalCatalogColors) {
                RecoveryHint(active = true)
            }
            if (!loadingLibrary && action != null) MotionButton(onClick = onClick, enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = GalAccent, contentColor = GalOnAccent)) {
                Text(action)
            }
            if (onExpandSearch != null && onRetry != null) {
                MotionTextButton(onClick = onRetry, enabled = !busy) { Text("重试当前来源", color = GalInk) }
            }
            if (onLocalGames != null && hasQuery) {
                MotionTextButton(onClick = onLocalGames, enabled = !busy) { Text("查看本机游戏", color = GalInk) }
            }
        }
    }
}
