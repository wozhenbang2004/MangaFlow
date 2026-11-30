package dev.mangaflow.galgame

import androidx.compose.foundation.Image
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.geometry.isSpecified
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.ui.useQuietLandscapeHeader
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.coverDecodeSize
import dev.mangaflow.ui.isCompactLandscapeViewport
import dev.mangaflow.ui.glass.MangaHazeRuntime
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private val GalNight = Color(0xFF10141C)
private val GalInk = Color(0xFFFDFBF6)
private val GalMuted = Color(0xFFE2DFDA)
private val GalAccent = Color(0xFFF4ECDB)
private val GalOnAccent = Color(0xFF2C2821)
private val GalPanel = Color(0xDB181D24)
private val GalTitleShadow = Shadow(Color.Black.copy(alpha = .78f), Offset(0f, 2f), 10f)

private val GalViews = listOf(GalView.DISCOVER, GalView.STAGE, GalView.LIBRARY, GalView.RECENT, GalView.FAVORITES)
private val GalViewLabels = GalViews.map(GalView::title)
private val GalViewIcons = listOf(Icons.Outlined.Explore, Icons.Outlined.SportsEsports, Icons.Outlined.FolderOpen,
    Icons.Outlined.History, Icons.Outlined.FavoriteBorder)

private val KeyEvent.galShortcut: Boolean
    get() = isAltPressed || isCtrlPressed || isMetaPressed || isShiftPressed

/** A held confirmation stays with the starting tile until release, even after its focus is lost. */
private class GalTileInput {
    val requesters = mutableStateMapOf<String, FocusRequester>()
    var focusedId: String? = null
        private set
    private var heldKey: Key? = null
    private var pressedId: String? = null

    fun setFocus(id: String, hasFocus: Boolean) {
        if (hasFocus) {
            if (focusedId != id) cancel()
            focusedId = id
        } else if (focusedId == id) {
            cancel()
            focusedId = null
        }
    }

    fun press(id: String, key: Key) {
        if (heldKey != null || focusedId != id) return
        heldKey = key
        pressedId = id
    }

    fun isHeld(key: Key): Boolean = heldKey == key

    fun cancel() { pressedId = null }

    fun release(id: String?, key: Key): Boolean {
        if (!isHeld(key)) return false
        val accepted = id != null && pressedId == id && focusedId == id
        heldKey = null
        pressedId = null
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
    games: List<GalGame>,
    selected: GalGame?,
    view: GalView,
    query: String,
    busy: Boolean,
    onNavigate: () -> Unit,
    onView: (GalView) -> Unit,
    onQuery: (String) -> Unit,
    onImport: () -> Unit,
    onSelect: (String) -> Unit,
    onPlay: (GalGame) -> Unit,
    onDetails: (GalGame) -> Unit,
    onToggleFavorite: (GalGame) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    searchRequest: Int = 0,
    loadingLibrary: Boolean = false,
    primaryLabel: @Composable (GalGame) -> String = { "开始游戏" },
    sourceTools: (@Composable () -> Unit)? = null,
    emptyMessage: String? = null,
    onRetryEmpty: (() -> Unit)? = null,
) {
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var handledSearch by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(active, searchRequest) {
        if (active && searchRequest != 0 && searchRequest != handledSearch) {
            handledSearch = searchRequest
            searchOpen = true
        }
    }
    val showSearch = searchOpen || query.isNotEmpty()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val closeSearch = {
        searchOpen = false
        onQuery("")
        keyboard?.hide()
        focusManager.clearFocus()
    }
    BackHandler(enabled = active && showSearch, onBack = closeSearch)

    val discover = view == GalView.DISCOVER
    val stagePrimary = if (discover) onDetails else onPlay
    val scenic = !showSearch && (discover || view == GalView.STAGE)
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val current = games.firstOrNull { it.id == selected?.id } ?: games.firstOrNull()
    val input = LocalInputModeManager.current
    var focusedGameId by rememberSaveable { mutableStateOf<String?>(null) }
    var focusedView by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingGameId by remember(view) { mutableStateOf<String?>(null) }
    var draggingShelf by remember(view) { mutableStateOf(false) }
    val enabled = active && !busy
    val tileInput = remember(view, scenic, enabled) { GalTileInput() }

    LaunchedEffect(view, current?.id) { pendingGameId = null }
    LaunchedEffect(games, pendingGameId) {
        val pending = pendingGameId
        if (pending != null && games.none { it.id == pending }) pendingGameId = null
    }
    LaunchedEffect(view, active, showSearch) {
        val id = current?.id
        if (active && !showSearch && input.inputMode == InputMode.Keyboard && id != null &&
            focusedView == view.name && focusedGameId == id) {
            withFrameNanos { }
            withTimeoutOrNull(500L) {
                val target = snapshotFlow { tileInput.requesters[id] }.filterNotNull().first()
                runCatching { target.requestFocus() }
            }
        }
    }

    val selectGame: (String) -> Unit = { id ->
        if (enabled && games.any { it.id == id } && (id != current?.id || pendingGameId != null)) {
            pendingGameId = id
            onSelect(id)
        }
    }
    val recordFocus: (String) -> Unit = { id ->
        if (enabled) {
            focusedGameId = id
            focusedView = view.name
            selectGame(id)
        }
    }
    // A repeat or confirm can arrive between selection and the next layout frame.
    fun selectedAction(block: (GalGame) -> Unit) {
        current?.takeIf { enabled && !draggingShelf && (pendingGameId == null || pendingGameId == it.id) }?.let(block)
    }

    BoxWithConstraints(modifier.fillMaxSize().background(GalNight).motionInputGate(active)
        .onPreviewKeyEvent { event ->
            if (event.galShortcut) tileInput.cancel()
            if (tileInput.isHeld(event.key) && (tileInput.focusedId == null || event.galShortcut)) {
                if (event.type == KeyEventType.KeyUp) tileInput.release(null, event.key)
                !event.galShortcut
            } else false
        }) {
        val contentInsets = screenFitContentInsets()
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val availableWidth = (maxWidth - with(density) {
            (contentInsets.getLeft(density, direction) + contentInsets.getRight(density, direction)).toDp()
        }).coerceAtLeast(0.dp)
        val availableHeight = (maxHeight - with(density) {
            (contentInsets.getTop(density) + contentInsets.getBottom(density)).toDp()
        }).coerceAtLeast(0.dp)
        val typeScale = density.fontScale.coerceAtLeast(1f)
        val compactLandscape = platformKind == PlatformKind.ANDROID && isCompactLandscapeViewport(availableWidth, availableHeight)
        val wideStage = availableWidth >= 660.dp || availableWidth > availableHeight * 1.18f
        val short = availableHeight < 430.dp
        val side = when {
            compactLandscape -> if (availableWidth >= 760.dp) 18.dp else 14.dp
            availableWidth >= 1100.dp -> 46.dp
            availableWidth >= 680.dp -> 27.dp
            else -> 16.dp
        }
        val hasStage = scenic && current != null
        val upperShelf = if (compactLandscape) availableWidth >= 455.dp && availableHeight >= 185.dp
            else availableWidth >= 500.dp + 120.dp * (typeScale - 1f) &&
                availableHeight >= 220.dp * typeScale && availableWidth > availableHeight * 1.18f
        val cardHeight = when {
            compactLandscape -> (availableHeight * .16f).coerceIn(48.dp, 56.dp)
            short -> (availableHeight * .20f).coerceIn(48.dp, 72.dp)
            upperShelf -> (availableHeight * .14f).coerceIn(78.dp, 115.dp)
            else -> (availableWidth * .28f).coerceIn(76.dp, 150.dp)
        }
        val shelfInsets = when {
            compactLandscape -> 8.dp
            short -> 12.dp
            else -> 20.dp
        }
        val shelfHeight = if (games.size < 2) 0.dp else cardHeight + shelfInsets
        val stackedStageTitle = wideStage && (!short || availableHeight >= 252.dp &&
            availableWidth >= 560.dp && typeScale <= 1.35f)
        val footerMaxWidth = if (compactLandscape) 560.dp else if (short) 690.dp else 570.dp
        val footerWidth = if (stackedStageTitle) (availableWidth * .51f - side).coerceIn(1.dp, footerMaxWidth)
            else (availableWidth - side * 2).coerceIn(1.dp, footerMaxWidth)
        val gridMinWidth = if (compactLandscape) 84.dp else 108.dp
        val gridGap = if (compactLandscape) 8.dp else 12.dp
        val gridHeight = if (compactLandscape) (availableHeight * .31f).coerceIn(84.dp, 108.dp) else null
        val gridColumns = ((availableWidth - side * 2 + gridGap) / (gridMinWidth + gridGap)).toInt().coerceAtLeast(1)

        ObserveGalController(enabled && !showSearch) { action ->
            when (action) {
                GalControllerAction.BACK -> if (view != GalView.STAGE && view != GalView.DISCOVER) onView(GalView.STAGE) else onNavigate()
                GalControllerAction.CONFIRM -> selectedAction(stagePrimary)
                else -> if (!draggingShelf && current != null) {
                    val from = games.indexOfFirst { it.id == (pendingGameId ?: current.id) }.coerceAtLeast(0)
                    val stride = if (scenic) 1 else gridColumns
                    val step = when (action) {
                        GalControllerAction.LEFT -> -1
                        GalControllerAction.RIGHT -> 1
                        GalControllerAction.UP -> -stride
                        else -> stride
                    }
                    games.getOrNull(from + step)?.let { selectGame(it.id) }
                }
            }
        }

        if (hasStage) {
            GalStageBackdrop(current, wideStage, compactLandscape, highContrast, Modifier.fillMaxSize())
        }

        Column(Modifier.fillMaxSize()) {
            GalStageHeader(
                view = view,
                query = query,
                showSearch = showSearch,
                wide = wideStage,
                short = short,
                compactLandscape = compactLandscape,
                availableWidth = availableWidth,
                busy = busy,
                side = side,
                active = active,
                searchRequest = handledSearch,
                hasArtwork = hasStage,
                highContrast = highContrast,
                sourceTools = sourceTools,
                onNavigate = onNavigate,
                onView = onView,
                onQuery = onQuery,
                onImport = onImport,
                onOpenSearch = { searchOpen = true },
                onCloseSearch = closeSearch,
                modifier = Modifier.windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            )

            when {
                current == null -> GalStageEmpty(view, query, busy, loadingLibrary, emptyMessage, compactLandscape,
                    onImport, { onQuery("") }, { onView(GalView.LIBRARY) }, onRetryEmpty,
                    Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(contentInsets.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = side))
                !scenic -> GalGameGrid(games, current.id, side, gridMinWidth, gridGap, gridHeight,
                    enabled, tileInput, selectGame, recordFocus, onDetails,
                    Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(contentInsets.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)))
                else -> {
                    val currentShelf by rememberUpdatedState<@Composable (Modifier) -> Unit> { frame ->
                        GalCoverShelf(games, current.id, cardHeight, side, short, compactLandscape, upperShelf, enabled,
                            tileInput, selectGame, recordFocus, { draggingShelf = it },
                            stagePrimary, frame)
                    }
                    // Move the same pager and focus group instead of recreating them on resize.
                    val placeShelf = remember { movableContentOf<Modifier> { frame -> currentShelf(frame) } }
                    if (upperShelf && shelfHeight > 0.dp) {
                        placeShelf(Modifier.fillMaxWidth().windowInsetsPadding(contentInsets.only(WindowInsetsSides.Horizontal)))
                    }
                    Spacer(Modifier.weight(1f))
                    Column(Modifier.fillMaxWidth().galStageFooterShade(
                        if (upperShelf) 0.dp else shelfHeight, wideStage, highContrast)
                        .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
                        GalStageTitle(
                            game = current,
                            inlineActions = wideStage && !stackedStageTitle,
                            short = short,
                            compactTitleSize = if (compactLandscape) {
                                if (stackedStageTitle) 23.sp else 19.sp
                            } else null,
                            titleLines = if (!short || stackedStageTitle && availableHeight >= 296.dp && typeScale <= 1.2f) 2 else 1,
                            showMetadata = !compactLandscape || (availableHeight >= 332.dp && typeScale <= 1.35f),
                            busy = !enabled || draggingShelf || pendingGameId?.let { it != current.id } == true,
                            discover = discover,
                            primaryLabel = primaryLabel(current),
                            onPlay = { selectedAction(stagePrimary) },
                            onDetails = if (!discover && (current.hasGalLaunchTarget() || current.browserPlayable ||
                                current.hidden && current.storedGalOnlineGame() != null)) ({ selectedAction(onDetails) }) else null,
                            onToggleFavorite = { selectedAction(onToggleFavorite) },
                            modifier = Modifier.widthIn(max = footerWidth + side * 2).fillMaxWidth().padding(
                                start = side, end = side,
                                top = if (compactLandscape) 4.dp else if (short) 9.dp else 16.dp,
                                bottom = if (compactLandscape) 6.dp else if (short) 5.dp else 11.dp,
                            ),
                        )
                        if (!upperShelf && shelfHeight > 0.dp) placeShelf(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun GalStageHeader(
    view: GalView,
    query: String,
    showSearch: Boolean,
    wide: Boolean,
    short: Boolean,
    compactLandscape: Boolean,
    availableWidth: Dp,
    busy: Boolean,
    side: Dp,
    active: Boolean,
    searchRequest: Int,
    hasArtwork: Boolean,
    highContrast: Boolean,
    sourceTools: (@Composable () -> Unit)?,
    onNavigate: () -> Unit,
    onView: (GalView) -> Unit,
    onQuery: (String) -> Unit,
    onImport: () -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    modifier: Modifier,
) {
    val searchFocus = remember { FocusRequester() }
    val searchTrigger = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    var searchHadKeyboardFocus by remember { mutableStateOf(false) }
    val iconNavigation = useQuietLandscapeHeader()
    val tabSize = if (compactLandscape) 11.sp else 12.sp
    val glyphSize = if (short) 17.dp else 20.dp
    val tabWidths = if (iconNavigation) emptyList() else measureGalCompactTabs(GalViewLabels, tabSize, FontWeight.Bold)
    // The three icons keep their touch bounds. On short windows the routes can scroll in the same row.
    val controlsWidth = 172.dp + if (sourceTools == null) 0.dp else 53.dp
    val naturalRailWidth = if (iconNavigation) 0.dp else galCompactTabsWidth(tabWidths)
    val inlineTabs = !showSearch && availableWidth - side * 2 >=
        controlsWidth + if (iconNavigation) 174.dp else naturalRailWidth
    val fixedSearchWidth = wide && !compactLandscape && availableWidth >= 520.dp

    @Composable
    fun Tabs() {
        val currentIndex = GalViews.indexOf(view).coerceAtLeast(0)
        if (iconNavigation) {
            GalgameIconRail(currentIndex, GalViewLabels, GalViewIcons, { if (active) onView(GalViews[it]) },
                foreground = GalInk, muted = GalInk.copy(alpha = .76f))
            return
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val viewport = maxWidth
            val railWidth = if (compactLandscape) maxOf(40.dp, tabWidths.max()) * GalViews.size else naturalRailWidth
            val density = LocalDensity.current
            val scroll = rememberScrollState()
            LaunchedEffect(currentIndex, viewport, railWidth, compactLandscape) {
                if (!compactLandscape) return@LaunchedEffect
                val slot = railWidth / GalViews.size
                val target = with(density) {
                    val start = (slot * currentIndex).roundToPx()
                    val end = (slot * (currentIndex + 1)).roundToPx()
                    when {
                        start < scroll.value -> start
                        end > scroll.value + viewport.roundToPx() -> end - viewport.roundToPx()
                        else -> scroll.value
                    }.coerceAtLeast(0)
                }
                if (target != scroll.value) scroll.scrollTo(target)
            }
            Box(Modifier.horizontalScroll(scroll)) {
                MotionTabs(
                    selected = currentIndex,
                    labels = GalViewLabels,
                    onSelect = { index -> if (active) onView(GalViews[index]) },
                    modifier = Modifier.width(railWidth).focusGroup(),
                    foreground = GalInk,
                    muted = GalInk.copy(alpha = if (highContrast) .94f else .76f),
                    track = Color.Transparent,
                    indicator = GalAccent,
                    compact = !compactLandscape,
                    fontSize = tabSize,
                    controlHeight = if (compactLandscape) 44.dp else 48.dp,
                    treatment = MotionTabTreatment.Underline,
                    selectedFontWeight = FontWeight.Bold,
                )
            }
        }
    }

    val protection = if (hasArtwork) Modifier.background(Brush.verticalGradient(
        0f to GalNight.copy(alpha = if (highContrast) .91f else .78f),
        .50f to GalNight.copy(alpha = if (highContrast) .82f else .70f),
        1f to Color.Transparent,
    )) else Modifier

    Column(Modifier.fillMaxWidth().then(protection).then(modifier)
        .padding(start = side, end = side, top = if (compactLandscape) 1.dp else 4.dp,
            bottom = if (compactLandscape) 2.dp else if (inlineTabs) 6.dp else 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 2.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            GalStageIcon("打开导航", onNavigate, enabled = active) {
                Icon(Icons.Outlined.Menu, "打开导航", Modifier.size(glyphSize), tint = GalInk)
            }
            if (inlineTabs) {
                Box(Modifier.weight(1f).padding(start = if (compactLandscape) 0.dp else 8.dp,
                    end = if (compactLandscape) 4.dp else 8.dp)) {
                    Tabs()
                }
            } else if (!showSearch || fixedSearchWidth) {
                Spacer(Modifier.weight(1f))
            }
            if (showSearch) {
                BasicTextField(
                    value = query,
                    onValueChange = { onQuery(it.take(200)) },
                    singleLine = true,
                    textStyle = (if (compactLandscape) MaterialTheme.typography.bodySmall
                        else MaterialTheme.typography.bodyMedium).copy(color = GalInk),
                    cursorBrush = SolidColor(GalAccent),
                    modifier = (if (fixedSearchWidth) Modifier.width(210.dp) else Modifier.weight(1f))
                        .focusRequester(searchFocus).onFocusChanged {
                            if (it.isFocused && input.inputMode == InputMode.Keyboard) searchHadKeyboardFocus = true
                        },
                    decorationBox = { textInput ->
                        Box(Modifier.fillMaxWidth().heightIn(min = if (compactLandscape) 36.dp else 40.dp).clip(RoundedCornerShape(10.dp))
                            .background(GalPanel.copy(alpha = .68f)).padding(horizontal = 11.dp, vertical = if (compactLandscape) 4.dp else 7.dp),
                            contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text("搜索游戏", color = GalMuted,
                                style = if (compactLandscape) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium)
                            textInput()
                        }
                    },
                )
                GalStageIcon("关闭搜索", onCloseSearch, enabled = active) {
                    Icon(Icons.Outlined.Close, "关闭搜索", Modifier.size(glyphSize), tint = GalInk)
                }
            } else {
                GalStageIcon("搜索游戏", onOpenSearch, enabled = active, modifier = Modifier.focusRequester(searchTrigger)) {
                    Icon(Icons.Outlined.Search, "搜索游戏", Modifier.size(glyphSize), tint = GalInk)
                }
            }
            sourceTools?.invoke()
            GalStageIcon("添加游戏", onImport, enabled = active && !busy) {
                Icon(Icons.Outlined.Add, "添加游戏", Modifier.size(glyphSize), tint = GalInk)
            }
        }
        if (!inlineTabs && !(short && showSearch)) Tabs()
    }
    LaunchedEffect(showSearch, active, searchRequest) {
        if (!active) return@LaunchedEffect
        if (showSearch) searchFocus.requestFocus()
        else if (searchHadKeyboardFocus) {
            searchHadKeyboardFocus = false
            withFrameNanos { }
            if (input.inputMode == InputMode.Keyboard) searchTrigger.requestFocus()
        }
    }
}

@Composable
private fun GalStageIcon(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    MotionIconButton(
        onClick = onClick,
        enabled = enabled,
        tooltip = label,
        modifier = modifier.onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(1.5.dp, GalAccent, shape) else Modifier),
        content = content,
    )
}

internal fun galSceneArtworkFillsFrame(imageRatio: Float, frameRatio: Float): Boolean =
    imageRatio >= 1.35f && imageRatio / frameRatio in .62f..1.42f

@Composable
private fun GalStageBackdrop(game: GalGame?, wide: Boolean, compactLandscape: Boolean, highContrast: Boolean, modifier: Modifier) {
    val motion = LocalMotionEnabled.current
    val context = LocalMangaContext.current
    val artwork = game?.artwork?.takeUnless(String::isBlank)
    val cover = game?.cover?.takeUnless(String::isBlank)
    var artworkFailed by remember(game?.id, artwork) { mutableStateOf(false) }
    val source = artwork?.takeUnless { artworkFailed } ?: cover
    BoxWithConstraints(modifier.clip(RectangleShape).drawWithCache {
        val field = Brush.radialGradient(
            listOf(if (highContrast) GalNight else Color(0xFF3C4859), GalNight),
            center = Offset(size.width * .73f, size.height * .47f),
            radius = (size.width * .78f).coerceAtLeast(1f),
        )
        onDrawBehind { drawRect(field) }
    }) {
        if (source != null) {
            val density = LocalDensity.current
            val targetWidth = with(density) { coverDecodeSize(maxWidth, 1f).width }
                .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 1088 else 1600)
            val targetHeight = with(density) { coverDecodeSize(maxHeight, 1f).height }
                .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 896 else 1200)
            val frameRatio = maxWidth / maxHeight.coerceAtLeast(1.dp)
            val request = remember(context, source, targetWidth, targetHeight) {
                ImageRequest.Builder(imagePlatformContext(context)).data(source)
                    .size(targetWidth, targetHeight).crossfade(0).build()
            }
            key(game?.id, request) {
                var decoded by remember { mutableStateOf(false) }
                val painter = rememberAsyncImagePainter(request, contentScale = ContentScale.Fit,
                    onSuccess = { decoded = true }, onError = {
                        decoded = false
                        if (source == artwork && cover != source) artworkFailed = true
                    })
                val intrinsic = painter.intrinsicSize
                val ratio = if (decoded && intrinsic.isSpecified && intrinsic.width > 0 && intrinsic.height > 0 &&
                    intrinsic.width.isFinite() && intrinsic.height.isFinite()) intrinsic.width / intrinsic.height else 0f
                val opacity = animateFloatAsState(if (ratio > 0f) 1f else 0f, if (motion)
                    tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(), label = "gal-stage-artwork")
                if (ratio > 0f) {
                    val fullScene = wide && source == artwork && galSceneArtworkFillsFrame(ratio, frameRatio)
                    val picture = when {
                        fullScene -> Modifier.fillMaxSize()
                        compactLandscape -> Modifier.align(Alignment.CenterEnd).fillMaxWidth(.59f).fillMaxHeight(.82f)
                        wide -> Modifier.align(Alignment.CenterEnd).fillMaxWidth(.69f).fillMaxHeight(.90f)
                        else -> Modifier.align(Alignment.TopCenter).fillMaxWidth(.90f).fillMaxHeight(.66f)
                    }
                    Image(
                        painter = painter,
                        contentDescription = null,
                        contentScale = if (fullScene) ContentScale.Crop else ContentScale.Fit,
                        alignment = if (wide) BiasAlignment(.38f, 0f) else BiasAlignment(0f, -.16f),
                        modifier = picture.graphicsLayer { alpha = opacity.value },
                    )
                }
            }
        }
    }
}

/** Fade only beneath the title/actions and the cover footline. The artwork center stays untouched. */
private fun Modifier.galStageFooterShade(shelfHeight: Dp, wide: Boolean, highContrast: Boolean): Modifier =
    drawWithCache {
        val titleHeight = (size.height - shelfHeight.toPx()).coerceAtLeast(1f)
        val midpoint = titleHeight * .60f
        val radius = midpoint.coerceAtLeast(1f)
        val center = Offset(0f, midpoint)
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

@Composable
private fun GalStageTitle(
    game: GalGame,
    inlineActions: Boolean,
    short: Boolean,
    compactTitleSize: TextUnit?,
    titleLines: Int,
    showMetadata: Boolean,
    busy: Boolean,
    discover: Boolean,
    primaryLabel: String,
    onPlay: () -> Unit,
    onDetails: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    modifier: Modifier,
) {
    val compactLandscape = compactTitleSize != null
    val actionGlyph = if (compactLandscape) 16.dp else 24.dp
    @Composable
    fun Title(modifier: Modifier = Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(if (short) 2.dp else 5.dp)) {
            val style = when {
                compactTitleSize != null -> MaterialTheme.typography.titleLarge.copy(
                    fontSize = compactTitleSize, lineHeight = compactTitleSize * 1.23f)
                short -> MaterialTheme.typography.headlineMedium
                else -> MaterialTheme.typography.displaySmall
            }.copy(shadow = GalTitleShadow)
            Text(game.title, Modifier.semantics { heading() }, color = GalInk, style = style, fontWeight = FontWeight.Bold,
                maxLines = titleLines, overflow = TextOverflow.Ellipsis)
            val metadata = if (discover) game.onlineSource?.title else game.engine.takeUnless { it == GalEngine.UNKNOWN }?.title
            if (showMetadata && metadata != null) {
                val metadataStyle = if (compactLandscape) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge
                Text(metadata, color = GalMuted, style = metadataStyle.copy(shadow = GalTitleShadow),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    fun Actions() {
        var playFocused by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 2.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            MotionButton(
                onClick = onPlay, enabled = !busy,
                modifier = Modifier.onFocusChanged { playFocused = it.isFocused },
                shape = RoundedCornerShape(24.dp),
                border = if (playFocused) BorderStroke(2.dp, GalOnAccent) else null,
                colors = ButtonDefaults.buttonColors(containerColor = GalAccent, contentColor = GalOnAccent,
                    disabledContainerColor = GalPanel, disabledContentColor = GalMuted),
                contentPadding = PaddingValues(horizontal = if (compactLandscape) 10.dp else if (short) 15.dp else 21.dp,
                    vertical = if (compactLandscape) 5.dp else 10.dp),
            ) {
                if (primaryLabel == "开始游戏" || primaryLabel == "网页版游玩") {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(if (compactLandscape) 14.dp else 20.dp))
                    Spacer(Modifier.width(if (compactLandscape) 3.dp else 5.dp))
                }
                Text(primaryLabel, fontWeight = FontWeight.Bold,
                    style = if (compactLandscape) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (onDetails != null) {
                val hasOnlineDetail = remember(game) { !game.hidden && game.storedGalOnlineGame() != null }
                val label = if (hasOnlineDetail) "作品详情" else "编辑游戏记录"
                GalStageIcon(label, onDetails, enabled = !busy) {
                    Icon(if (hasOnlineDetail) Icons.Outlined.Info else Icons.Outlined.Edit, label,
                        Modifier.size(actionGlyph), tint = GalInk)
                }
            }
            val action = if (game.favorite) "取消收藏" else "收藏"
            GalStageIcon(action, onToggleFavorite, enabled = !busy) {
                Icon(if (game.favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                    action, Modifier.size(actionGlyph), tint = if (game.favorite) GalAccent else GalInk)
            }
        }
    }

    if (inlineActions) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 12.dp),
            verticalAlignment = Alignment.Bottom) {
            Title(Modifier.weight(1f, fill = false))
            Actions()
        }
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 9.dp)) {
            Title(Modifier.fillMaxWidth())
            Actions()
        }
    }
}

@Composable
private fun GalCoverShelf(
    games: List<GalGame>,
    selectedId: String,
    height: Dp,
    side: Dp,
    short: Boolean,
    compactLandscape: Boolean,
    upperShelf: Boolean,
    enabled: Boolean,
    tileInput: GalTileInput,
    onSelect: (String) -> Unit,
    onKeyboardFocus: (String) -> Unit,
    onDragChanged: (Boolean) -> Unit,
    onActivate: (GalGame) -> Unit,
    modifier: Modifier,
) {
    val motion = LocalMotionEnabled.current
    val selectedIndex = games.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = selectedIndex) { games.size }
    val idOrder = remember(games) { games.map { it.id } }
    val latestOrder by rememberUpdatedState(idOrder)
    val latestSelected by rememberUpdatedState(selectedId)
    val latestSelect by rememberUpdatedState(onSelect)
    val latestDragChanged by rememberUpdatedState(onDragChanged)
    val width = height * (if (upperShelf) 1.45f else .76f)
    val top = if (compactLandscape) 4.dp else 5.dp
    val bottom = if (compactLandscape) 4.dp else if (short) 7.dp else 15.dp
    var userDrag by remember { mutableStateOf(false) }

    LaunchedEffect(pager, idOrder, selectedId, width, motion, userDrag) {
        val target = idOrder.indexOf(selectedId)
        if (target >= 0 && !userDrag) {
            withFrameNanos { }
            val layout = pager.layoutInfo
            val page = layout.visiblePagesInfo.firstOrNull { it.key == selectedId }
            if (page != null && page.offset >= layout.viewportStartOffset &&
                page.offset + layout.pageSize <= layout.viewportEndOffset) return@LaunchedEffect
            if (pager.currentPage == target && pager.currentPageOffsetFraction == 0f) return@LaunchedEffect
            if (motion) pager.animateScrollToPage(target, animationSpec = tween(MangaMotion.Content,
                easing = MangaMotion.EnterEasing))
            else pager.scrollToPage(target)
        }
    }

    LaunchedEffect(pager, enabled) {
        if (!enabled) return@LaunchedEffect
        var owner: DragInteraction.Start? = null
        var ownedOrder = emptyList<String>()
        var startId: String? = null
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
                                val landed = pager.layoutInfo.visiblePagesInfo
                                    .firstOrNull { it.index == pager.settledPage }?.key as? String
                                if (landed != null && landed in latestOrder) latestSelect(landed)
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
        key = { index -> games[index].id },
        modifier = modifier.height(height + top + bottom).focusGroup(),
    ) { index ->
        val game = games[index]
        GalCover(
            game = game,
            selected = game.id == selectedId,
            enabled = enabled,
            wideTile = upperShelf,
            compact = compactLandscape,
            tileInput = tileInput,
            onSelect = { onSelect(game.id) },
            onKeyboardFocus = { onKeyboardFocus(game.id) },
            onActivate = {
                if (!userDrag) {
                    onSelect(game.id)
                    onActivate(game)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun GalGameGrid(
    games: List<GalGame>,
    selectedId: String,
    side: Dp,
    minWidth: Dp,
    gap: Dp,
    cardHeight: Dp?,
    enabled: Boolean,
    tileInput: GalTileInput,
    onSelect: (String) -> Unit,
    onKeyboardFocus: (String) -> Unit,
    onDetails: (GalGame) -> Unit,
    modifier: Modifier,
) {
    val compact = cardHeight != null
    val selectedIndex = games.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    val state = rememberLazyGridState(initialFirstVisibleItemIndex = selectedIndex)
    val motion = LocalMotionEnabled.current
    LaunchedEffect(selectedId, selectedIndex) {
        withFrameNanos { }
        if (state.layoutInfo.visibleItemsInfo.none { it.key == selectedId }) {
            if (motion) state.animateScrollToItem(selectedIndex) else state.scrollToItem(selectedIndex)
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minWidth),
        state = state,
        modifier = modifier.focusGroup(),
        contentPadding = PaddingValues(start = side, end = side,
            top = if (compact) 6.dp else 14.dp, bottom = if (compact) 12.dp else 24.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(if (compact) gap else 14.dp),
    ) {
        items(games, key = { it.id }) { game ->
            val open = {
                onSelect(game.id)
                onDetails(game)
            }
            GalCover(game, game.id == selectedId, enabled, wideTile = false, compact = compact, tileInput = tileInput,
                onSelect = open, onKeyboardFocus = { onKeyboardFocus(game.id) }, onActivate = open,
                modifier = Modifier.fillMaxWidth().then(if (cardHeight != null) Modifier.height(cardHeight)
                    else Modifier.aspectRatio(.73f)))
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
    onSelect: () -> Unit,
    onKeyboardFocus: () -> Unit,
    onActivate: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(if (compact) 7.dp else 9.dp)
    val interaction = remember { MutableInteractionSource() }
    val input = LocalInputModeManager.current
    val focusManager = LocalFocusManager.current
    val requester = remember(game.id) { FocusRequester() }
    val hovered by interaction.collectIsHoveredAsState()
    val motion = LocalMotionEnabled.current
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    var focused by remember { mutableStateOf(false) }
    val outline by animateFloatAsState(
        when {
            focused || selected -> 1f
            hovered && enabled -> .50f
            highContrast -> .35f
            else -> .16f
        }, if (motion) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
        label = "gal-cover-outline",
    )
    DisposableEffect(game.id, tileInput, requester) {
        tileInput.requesters[game.id] = requester
        onDispose {
            if (tileInput.requesters[game.id] === requester) {
                tileInput.requesters.remove(game.id)
                tileInput.setFocus(game.id, false)
            }
        }
    }
    val cover = game.cover?.takeUnless(String::isBlank)
    val backdrop = game.artwork?.takeUnless(String::isBlank)
    val main = if (wideTile) backdrop ?: cover else cover ?: backdrop
    val alternative = if (wideTile) cover else backdrop
    var mainFailed by remember(game.id, main) { mutableStateOf(false) }
    val image = if (mainFailed) alternative?.takeUnless { it == main } else main
    var imageReady by remember(game.id, image) { mutableStateOf(false) }

    Box(modifier
        .focusRequester(requester)
        .onFocusChanged {
            tileInput.setFocus(game.id, it.isFocused && enabled)
            focused = it.isFocused && enabled && input.inputMode == InputMode.Keyboard
            if (focused) onKeyboardFocus()
        }
        .onPreviewKeyEvent { event ->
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
                    if (event.type == KeyEventType.KeyDown) tileInput.press(game.id, event.key)
                    if (event.type == KeyEventType.KeyUp && tileInput.release(game.id, event.key)) onActivate()
                    true
                }
                else -> false
            }
        }
        .clip(shape)
        .background(Color(0xFF272D39))
        .selectable(selected = selected, enabled = enabled, interactionSource = interaction, indication = null,
            role = Role.Button, onClick = onSelect)
        .then(if (wideTile && imageReady) Modifier.semantics { contentDescription = game.title } else Modifier)
        .motionPress(interaction, enabled = enabled, pressedScale = .97f, showKeyboardFocus = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.SportsEsports, null, Modifier.size(if (compact) 17.dp else 24.dp), tint = GalMuted)
        }
        if (image != null) {
            AsyncImage(model = image, contentDescription = null,
                contentScale = if (image == cover && (wideTile || compact)) ContentScale.Fit else ContentScale.Crop,
                onSuccess = { imageReady = true }, onError = {
                    imageReady = false
                    if (image == main) mainFailed = true
                },
                modifier = Modifier.fillMaxSize())
        }
        if (!wideTile || !imageReady) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                .60f to Color.Transparent, 1f to GalNight.copy(alpha = .88f),
            )))
            val captionStyle = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge
            Text(game.title, color = GalInk, style = captionStyle.copy(shadow = GalTitleShadow),
                maxLines = if (wideTile || compact) 1 else 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(
                    start = if (compact) 5.dp else 9.dp, end = if (compact) 5.dp else 9.dp,
                    bottom = if (wideTile || compact) 4.dp else 9.dp))
        }
        if (game.favorite) {
            Box(Modifier.align(Alignment.TopEnd).padding(if (wideTile || compact) 4.dp else 7.dp)
                .size(if (compact) 16.dp else if (wideTile) 20.dp else 25.dp)
                .clip(RoundedCornerShape(10.dp)).background(GalPanel), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Favorite, "已收藏", Modifier.size(if (compact) 10.dp else 14.dp), tint = GalAccent)
            }
        }
        Box(Modifier.fillMaxSize().border(if (focused) 3.dp else if (selected) 2.dp else 1.dp,
            GalAccent.copy(alpha = outline), shape))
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
    onImport: () -> Unit,
    onClearQuery: () -> Unit,
    onOpenLibrary: () -> Unit,
    onRetry: (() -> Unit)?,
    modifier: Modifier,
) {
    val hasQuery = query.isNotBlank()
    val title = emptyMessage?.takeIf(String::isNotBlank) ?: when {
        loadingLibrary -> "正在读取游戏库…"
        hasQuery -> "没有匹配的游戏"
        view == GalView.DISCOVER -> "暂时没有发现作品"
        view == GalView.RECENT -> "还没有最近启动的游戏"
        view == GalView.FAVORITES -> "还没有收藏的游戏"
        else -> "添加你的第一部 Galgame"
    }
    val action = when {
        onRetry != null -> "重试来源"
        hasQuery -> "清除搜索"
        view == GalView.DISCOVER -> null
        view == GalView.RECENT || view == GalView.FAVORITES -> "打开游戏库"
        else -> "添加游戏"
    }
    val onClick = when {
        onRetry != null -> onRetry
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
            if (!loadingLibrary && action != null) MotionButton(onClick = onClick, enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = GalAccent, contentColor = GalOnAccent)) {
                Text(action)
            }
        }
    }
}
