package dev.mangaflow.novel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import coil3.decode.DataSource
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.Image as CoilImage
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.experience.sourceNetwork
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.EdgeHostedNavigation
import dev.mangaflow.ui.LocalLandscapeDock
import dev.mangaflow.ui.DestinationTabs
import dev.mangaflow.ui.GlassTabChoice
import dev.mangaflow.ui.BrowseTabs
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DiscoveryCoverPlaceholder
import dev.mangaflow.ui.DiscoveryLayoutControl
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.ExpandingSearchBar
import dev.mangaflow.ui.FeaturedCoverColors
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.HeaderGlassSurface
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.withCutoutRoutes
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.coverDecodeSize
import dev.mangaflow.ui.glass.MangaHazeRuntime
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalDesktopKeyboardFocus
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.platform.softwareBitmap
import dev.mangaflow.ui.SectionTabViewport
import dev.mangaflow.ui.useLandscapeDestinationTabs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun isCompactNovelLandscape(width: Dp, usableHeight: Dp): Boolean =
    platformKind == PlatformKind.ANDROID && width in 400.dp..920.dp &&
        usableHeight < 420.dp && isNovelLandscapeWorkspace(width, usableHeight, 1f)

internal fun isNovelLandscapeWorkspace(width: Dp, height: Dp, fontScale: Float): Boolean {
    if (height <= 0.dp) return false
    val android = platformKind == PlatformKind.ANDROID
    val fontAllowance = (fontScale - 1f).coerceAtLeast(0f)
    val minimumWidth = if (android) 400.dp + 44.dp * fontAllowance.coerceAtMost(1f)
        else 512.dp + 94.dp * fontAllowance
    return (android || platformKind == PlatformKind.DESKTOP) &&
        width >= height * (if (android) 1.14f else 1.22f) &&
        width >= minimumWidth
}

internal val NovelSceneGround = Color(0xFF151920)
private val NovelSceneInk = Color(0xFFF7F6F3)
private val NovelSceneMuted = Color(0xFFC5C7CC)

internal enum class NovelSceneVisibility { HIDDEN, BACKDROP, UNOBSTRUCTED }

@Composable
internal fun PublishNovelSceneVisibility(
    hasBackdrop: Boolean,
    unobstructed: Boolean,
    onSceneVisibility: (NovelSceneVisibility) -> Unit,
) {
    val report by rememberUpdatedState(onSceneVisibility)
    SideEffect {
        report(when {
            !hasBackdrop -> NovelSceneVisibility.HIDDEN
            unobstructed -> NovelSceneVisibility.UNOBSTRUCTED
            else -> NovelSceneVisibility.BACKDROP
        })
    }
    DisposableEffect(Unit) { onDispose { report(NovelSceneVisibility.HIDDEN) } }
}

@Composable
internal fun NovelLandscapeSceneTheme(enabled: Boolean, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val currentInk = LocalContentColor.current
    val scene = remember(base) {
        base.copy(
            background = NovelSceneGround, surface = NovelSceneGround,
            onBackground = NovelSceneInk, onSurface = NovelSceneInk, onSurfaceVariant = NovelSceneMuted,
            surfaceVariant = Color(0xFF252B34), surfaceContainerLow = Color(0xFF1B2028),
            surfaceContainer = Color(0xFF232832), surfaceContainerHigh = Color(0xFF2B313B),
            surfaceContainerHighest = Color(0xFF343A44),
            primary = Color(0xFFC4D0E2), onPrimary = NovelSceneGround, error = Color(0xFFF4A8A2),
        )
    }
    MaterialTheme(colorScheme = if (enabled) scene else base) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) NovelSceneInk else currentInk, content = content)
    }
}

private fun novelCatalogueWidth(width: Dp): Dp =
    (width * .37f).coerceIn(minOf(width * .48f, 178.dp), 500.dp)

private fun novelCatalogueColumns(width: Dp, layout: Int, scale: Float): Int =
    MangaLayout.columns(width, if (layout == 0) 3 else layout,
        126.dp + 54.dp * (scale - 1f).coerceAtLeast(0f), 6.dp)

@Composable
internal fun NovelWorkspaceHeader(
    tab: NovelTab,
    onTab: (NovelTab) -> Unit,
    onNavigation: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
    backdrop: HazeState = rememberHazeState(),
    compactLandscape: Boolean = false,
    horizontalWorkspace: Boolean = false,
) {
    if (platformKind == PlatformKind.ANDROID && useLandscapeDestinationTabs()) {
        NovelLandscapeRoutes(tab, onTab, onNavigation, actions, modifier)
    } else if (horizontalWorkspace || compactLandscape || useLandscapeDestinationTabs()) {
        PageTitleHeader("轻小说", backdrop, onNavigation, modifier = modifier, actions = actions,
            summary = { NovelDestinationRail(tab, onTab) })
    } else Column(modifier.fillMaxWidth()) {
        PageTitleHeader("轻小说", backdrop, onNavigation, actions = actions)
        val labels = NovelDestinations.map(GlassTabChoice::label)
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val minimum = maxOf(48.dp, 28.dp * scale + 14.dp) * labels.size
        SectionTabViewport(tab.ordinal, labels.size, minimum, Modifier.fillMaxWidth()) { width ->
            BrowseTabs(tab.ordinal, labels, backdrop, Modifier.width(width)) { onTab(NovelTab.entries[it]) }
        }
    }
}

private val NovelDestinations = NovelTab.entries.map { tab ->
    val icon = when (tab) {
        NovelTab.DISCOVER -> Icons.Outlined.Explore
        NovelTab.LATEST -> Icons.Outlined.NewReleases
        NovelTab.POPULAR -> Icons.Outlined.Leaderboard
        NovelTab.SHELF -> Icons.Outlined.CollectionsBookmark
        NovelTab.HISTORY -> Icons.Outlined.History
        NovelTab.DOWNLOADS -> Icons.Outlined.Download
    }
    GlassTabChoice(tab.label, icon)
}

@Composable
private fun NovelLandscapeRoutes(
    tab: NovelTab, onTab: (NovelTab) -> Unit, navigation: @Composable () -> Unit,
    actions: (@Composable () -> Unit)?, modifier: Modifier,
) {
    val inlineNavigation = navigation !== EdgeHostedNavigation && LocalLandscapeDock.current == null
    Layout(modifier = modifier.fillMaxWidth().semantics { paneTitle = "轻小说 · ${tab.label}" }, content = {
        Box(contentAlignment = Alignment.Center) {
            if (inlineNavigation) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { navigation() }
        }
        Box { NovelDestinationRail(tab, onTab) }
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            actions?.invoke()
        }
    }) { slots, bounds ->
        val loose = bounds.copy(minWidth = 0, minHeight = 0)
        val nav = slots[0].measure(loose)
        val tools = slots[2].measure(loose.copy(maxWidth = (bounds.maxWidth - nav.width).coerceAtLeast(0)))
        val gap = if (tools.width > 0) 4.dp.roundToPx() else 0
        val remaining = (bounds.maxWidth - nav.width - tools.width - gap).coerceAtLeast(0)
        // Keep every destination visible when there is room for a second row.
        // The overlaid search trigger always shares the top trailing slot with the other actions.
        val stack = tools.width > 0 && remaining < 48.dp.roundToPx() * NovelDestinations.size &&
            bounds.maxHeight >= maxOf(nav.height, tools.height) + 48.dp.roundToPx()
        val routes = slots[1].measure(loose.copy(maxWidth = if (stack) bounds.maxWidth else remaining))
        val topHeight = if (stack) maxOf(nav.height, tools.height) else maxOf(nav.height, routes.height, tools.height)
        val height = topHeight + if (stack) routes.height else 0
        layout(bounds.maxWidth, height.coerceIn(bounds.minHeight, bounds.maxHeight)) {
            nav.placeRelative(0, (topHeight - nav.height) / 2)
            tools.placeRelative(bounds.maxWidth - tools.width, (topHeight - tools.height) / 2)
            routes.placeRelative(if (stack) 0 else nav.width,
                if (stack) topHeight else (topHeight - routes.height) / 2)
        }
    }
}

@Composable
private fun NovelDestinationRail(selected: NovelTab, onTab: (NovelTab) -> Unit) {
    DestinationTabs(NovelDestinations, selected.ordinal, { onTab(NovelTab.entries[it]) }, Modifier.fillMaxWidth())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NovelBrowsePane(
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
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onNavigation: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    searchRequest: Int = 0,
    resultQuery: String = query,
    onSceneVisibility: (NovelSceneVisibility) -> Unit = {},
    onSearchRequestHandled: (Int) -> Unit = {},
    onBrowseBackChange: ((() -> Unit)?) -> Unit = {},
    active: Boolean = true,
) {
    val backdrop = rememberHazeState()
    var editing by rememberSaveable { mutableStateOf(false) }
    var sourcesOpen by remember { mutableStateOf(false) }
    var searchPresent by remember { mutableStateOf(editing) }
    var searchForeground by remember { mutableStateOf<State<Float>?>(null) }
    var savedFeaturedFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var featuredFocusRequest by remember { mutableStateOf(savedFeaturedFocus) }
    val positions = rememberSaveableStateHolder()
    var resultFocusRequest by remember { mutableIntStateOf(0) }
    var handledResultFocus by remember { mutableIntStateOf(0) }
    val searchActive = query.isNotBlank()
    val chromeReady by remember { derivedStateOf { !editing && (searchForeground?.value ?: 0f) <= .02f } }
    val editorSourceReady by remember { derivedStateOf { editing && (searchForeground?.value ?: 0f) >= .98f } }
    val selectedUnavailable = selectedSources.isNotEmpty() &&
        sourceOptions.none { it.available && it.id in selectedSources }
    val desktop = platformKind == PlatformKind.DESKTOP
    val input = LocalInputModeManager.current
    val keyboardMode = LocalDesktopKeyboardFocus.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val window = LocalMangaWindow.current
    var discoveryLayout by rememberSaveable { mutableStateOf(if (desktop) 0 else 3) }
    var updatesLayout by rememberSaveable { mutableStateOf(if (desktop) 0 else 3) }
    var catalogueOpen by rememberSaveable { mutableStateOf(false) }
    val layout = if (tab == NovelTab.LATEST) updatesLayout else discoveryLayout
    LaunchedEffect(searchRequest) {
        if (searchRequest > 0) {
            editing = true
            onSearchRequestHandled(searchRequest)
        }
    }
    LaunchedEffect(Unit) { savedFeaturedFocus = null }
    val names = remember(sourceOptions) { sourceOptions.associate { it.id to it.label } }
    val finishEditing: () -> Unit = {
        keyboard?.hide()
        focus.clearFocus(force = true)
        editing = false
    }
    fun openGroup(group: List<NovelBook>, returnFocus: String? = null) {
        val book = group.firstOrNull() ?: return
        finishEditing()
        savedFeaturedFocus = returnFocus
        onOpen(book, group)
    }
    val showSources: () -> Unit = { sourcesOpen = true }
    val sourceStatus = when {
        state.errors.isNotEmpty() -> "有来源读取失败"
        state.pending.isNotEmpty() -> "正在读取来源"
        selectedSources.isNotEmpty() -> "已选 ${selectedSources.size} 个来源"
        else -> null
    }

    val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout).withCutoutRoutes()
    BoxWithConstraints(modifier.fillMaxSize()
        .onPreviewKeyEvent { event ->
            if (!desktop || event.key != Key.F6 || !searchActive || state.groups.isEmpty() ||
                sourcesOpen) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) {
                editing = false
                resultFocusRequest++
            }
            true
        }) {
        val compactLandscape = isCompactNovelLandscape(maxWidth, maxHeight)
        val horizontalWorkspace = isNovelLandscapeWorkspace(maxWidth, maxHeight, window.fontScale)
        val directLayout = platformKind == PlatformKind.ANDROID && useLandscapeDestinationTabs()
        val inlineSearch = horizontalWorkspace
        val showInlineSearch = inlineSearch && (editing || searchActive)
        val canShowCovers = horizontalWorkspace && tab != NovelTab.POPULAR && !showInlineSearch
        val coverGallery = canShowCovers && !catalogueOpen
        val drawUnderHeader = coverGallery && state.groups.isNotEmpty()
        val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val catalogueBack = canShowCovers && catalogueOpen
        val localBack = active && (sourcesOpen || editing || searchActive || catalogueBack)
        val latestBack by rememberUpdatedState<() -> Unit> {
            when {
                sourcesOpen -> sourcesOpen = false
                editing -> finishEditing()
                searchActive -> onQuery("")
                catalogueBack -> catalogueOpen = false
                else -> Unit
            }
        }
        val reportBack by rememberUpdatedState(onBrowseBackChange)
        DisposableEffect(localBack) {
            if (localBack) reportBack { latestBack() }
            onDispose { if (localBack) reportBack(null) }
        }
        BackHandler(active && !sourcesOpen && !imeVisible &&
            (inlineSearch && editing || !editing && (searchActive || catalogueBack))) { latestBack() }
        PublishNovelSceneVisibility(
            hasBackdrop = horizontalWorkspace,
            unobstructed = !editing && !sourcesOpen && (if (inlineSearch) !imeVisible else !searchPresent),
            onSceneVisibility = onSceneVisibility,
        )
        val catalogueWidth = novelCatalogueWidth(maxWidth)
        val actualColumns = if (horizontalWorkspace)
            novelCatalogueColumns(catalogueWidth, layout, window.fontScale)
        else if (layout == 0) MangaLayout.automaticDesktopColumns(
            maxWidth, window.fontScale, 10.dp, MangaLayout.sidePadding(maxWidth),
        ) else if (compactLandscape) MangaLayout.columns(maxWidth, layout,
            126.dp + 54.dp * (window.fontScale - 1f).coerceAtLeast(0f), 8.dp, 12.dp) else layout
        val layoutControl: (@Composable () -> Unit)? = if (!coverGallery && !searchActive && tab != NovelTab.POPULAR &&
            (!horizontalWorkspace || novelCatalogueColumns(catalogueWidth, 4, window.fontScale) > 1)) ({
            DiscoveryLayoutControl(
                columns = layout, actualColumns = actualColumns, backdrop = backdrop, enabled = chromeReady,
                onChange = { if (tab == NovelTab.LATEST) updatesLayout = it else discoveryLayout = it },
                onPresenceChange = {},
            )
        }) else null
        NovelLandscapeSceneTheme(horizontalWorkspace) {
            NovelBrowseFrame(
                modifier = Modifier.fillMaxSize().mangaHazeSource(backdrop)
                    .background(if (horizontalWorkspace) NovelSceneGround else Color.Transparent),
                underHeader = drawUnderHeader,
                header = {
                    Column(Modifier.fillMaxWidth().windowInsetsPadding(safe.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                        if (showInlineSearch) NovelLandscapeSearchHeader(query, onQuery,
                            autoFocus = editing, active = !sourcesOpen, backdrop = backdrop,
                            onSubmit = finishEditing, onClose = { finishEditing(); onQuery("") },
                            sourceStatus = sourceStatus, sourceFailed = state.errors.isNotEmpty(), onSources = showSources)
                        else NovelWorkspaceHeader(
                            tab = tab, onTab = {
                                editing = false
                                onTab(it)
                            }, onNavigation = onNavigation, backdrop = backdrop, compactLandscape = compactLandscape,
                            horizontalWorkspace = horizontalWorkspace,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                .graphicsLayer { alpha = 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f) }
                                .motionInputGate(chromeReady),
                            actions = {
                                if (canShowCovers) {
                                    val label = if (coverGallery) "展开作品目录" else "返回封面浏览"
                                    MotionIconButton(onClick = { catalogueOpen = !catalogueOpen },
                                        modifier = Modifier.size(44.dp), tooltip = label) {
                                        Icon(if (coverGallery) Icons.Outlined.ViewList else Icons.Outlined.Collections,
                                            label, Modifier.size(17.dp))
                                    }
                                }
                                if (!compactLandscape || directLayout) layoutControl?.invoke()
                                NovelSourceControl(sourceStatus, state.errors.isNotEmpty(), showSources,
                                    label = if (compactLandscape && !directLayout && layoutControl != null) "浏览选项" else "小说来源",
                                    quiet = inlineSearch)
                                if (inlineSearch) MotionIconButton(onClick = { editing = true }, modifier = Modifier.size(44.dp),
                                    tooltip = "搜索轻小说") { Icon(Icons.Outlined.Search, "搜索轻小说", Modifier.size(17.dp)) }
                                else Box(Modifier.size(44.dp))
                            },
                        )
                        if (!inlineSearch && !editing && !searchPresent && searchActive) Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(query, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MotionIconButton({ onQuery("") }, Modifier.size(36.dp), tooltip = "清空搜索") {
                                Icon(Icons.Outlined.Close, "清空搜索", Modifier.size(17.dp))
                            }
                        }
                    }
                },
            ) { headerClearance ->
                val contentInsets = if (drawUnderHeader) Modifier else
                    Modifier.windowInsetsPadding(safe.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                Box(Modifier.fillMaxSize().then(contentInsets)
                    .motionInputGate((inlineSearch || chromeReady) && !sourcesOpen)) {
                    if (inlineSearch || !editing || !searchActive) positions.SaveableStateProvider("main") {
                        key(tab, resultQuery.trim(), selectedSources) {
                            NovelBrowseResults(state, names, searchActive, tab == NovelTab.POPULAR, layout,
                                onOpen = { openGroup(it) }, onLoadMore = onLoadMore, onSources = showSources,
                                onRefresh = onRefresh, selectedUnavailable = selectedUnavailable,
                                onResetSources = onResetSources,
                                compactLandscape = compactLandscape,
                                horizontalWorkspace = horizontalWorkspace,
                                coverGallery = coverGallery,
                                headerClearance = headerClearance,
                                featuredFocusRequest = featuredFocusRequest,
                                onFeaturedFocusHandled = { featuredFocusRequest = null },
                                onOpenFeatured = { selection, group ->
                                    featuredFocusRequest = null
                                    openGroup(group, selection.takeIf { input.inputMode == InputMode.Keyboard && keyboardMode?.value != false })
                                },
                                focusRequest = resultFocusRequest.takeIf { chromeReady && it != handledResultFocus } ?: 0,
                                onFocusHandled = { handledResultFocus = it })
                        }
                    }
                }
            }
            if (!inlineSearch) ExpandingSearchBar(
                expanded = editing, query = query, active = active && !sourcesOpen,
                backdrop = backdrop, onExpandedChange = { editing = it }, onPresenceChange = { searchPresent = it },
                onForegroundState = { searchForeground = it }, onQuery = onQuery, onSearch = { editing = false },
                modifier = Modifier.fillMaxSize().windowInsetsPadding(safe).padding(top = 2.dp),
                placeholder = "搜索轻小说", collapsedLabel = "搜索轻小说",
            ) { maxHeight, active ->
                if (query.isNotBlank() && maxHeight > 0.dp) Column(
                    Modifier.fillMaxWidth().heightIn(max = maxHeight).motionInputGate(active),
                ) {
                    val sourceHeight = if (maxHeight >= 96.dp) 44.dp else 0.dp
                    if (sourceHeight > 0.dp) Row(
                        Modifier.fillMaxWidth().height(sourceHeight).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (editorSourceReady) NovelSourceControl(sourceStatus, state.errors.isNotEmpty(), showSources)
                    }
                    positions.SaveableStateProvider("search-editor") {
                        key(resultQuery.trim(), selectedSources) {
                            Box(Modifier.heightIn(max = (maxHeight - sourceHeight).coerceAtLeast(0.dp))) {
                                NovelBrowseResults(state, names, searching = true, ranked = false, layout = 1,
                                    onOpen = { openGroup(it) }, onLoadMore = onLoadMore, onSources = showSources,
                                    onRefresh = onRefresh, compact = true, selectedUnavailable = selectedUnavailable,
                                    onResetSources = onResetSources, compactLandscape = compactLandscape)
                            }
                        }
                    }
                }
            }
            if (sourcesOpen) NovelSourceSheet(
                sourceOptions, selectedSources, state, backdrop, onSelectSource, onResetSources, onRetry, onRefresh,
                layoutControl = layoutControl.takeIf { compactLandscape && !directLayout },
            ) { sourcesOpen = false }
        }
    }
}

/** The artwork may run behind the header; controls use its measured height in the same frame. */
@Composable
private fun NovelBrowseFrame(
    modifier: Modifier,
    underHeader: Boolean,
    header: @Composable () -> Unit,
    content: @Composable (Dp) -> Unit,
) {
    SubcomposeLayout(modifier) { bounds ->
        val bar = subcompose("header", header).single().measure(bounds.copy(minHeight = 0))
        val top = if (underHeader) 0 else bar.height
        val page = subcompose("catalogue") {
            content(if (underHeader) bar.height.toDp() else 0.dp)
        }.single().measure(Constraints.fixed(bounds.maxWidth, (bounds.maxHeight - top).coerceAtLeast(0)))
        layout(bounds.maxWidth, bounds.maxHeight) {
            page.placeRelative(0, top)
            bar.placeRelative(0, 0)
        }
    }
}

@Composable
private fun NovelLandscapeSearchHeader(
    query: String,
    onQuery: (String) -> Unit,
    autoFocus: Boolean,
    active: Boolean,
    backdrop: HazeState,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
    sourceStatus: String?,
    sourceFailed: Boolean,
    onSources: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(autoFocus, active) {
        if (autoFocus && active) {
            withFrameNanos {}
            if (requester.requestFocus()) keyboard?.show()
        }
    }
    PageTitleHeader(
        "搜索轻小说", backdrop, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            .motionInputGate(active),
        navigation = {
            MotionIconButton(onClose, Modifier.size(44.dp), tooltip = "退出搜索") {
                Icon(Icons.Outlined.Close, "退出搜索", Modifier.size(17.dp))
            }
        },
        summary = {
            HeaderGlassSurface(backdrop, Modifier.fillMaxWidth(), quietShadow = true) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                    BasicTextField(query, { if (active) onQuery(it) }, enabled = active, singleLine = true,
                        modifier = Modifier.weight(1f).focusRequester(requester).padding(horizontal = 8.dp)
                            .semantics { contentDescription = "搜索轻小说" },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                        decorationBox = { input ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) Text("搜索轻小说", color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                input()
                            }
                        })
                    if (query.isNotEmpty()) MotionIconButton({ onQuery("") }, Modifier.size(44.dp), tooltip = "清空搜索") {
                        Icon(Icons.Outlined.Close, "清空搜索", Modifier.size(16.dp))
                    } else Spacer(Modifier.width(44.dp))
                }
            }
        },
        actions = { NovelSourceControl(sourceStatus, sourceFailed, onSources, quiet = true) },
    )
}

@Composable
private fun NovelSourceControl(status: String?, failed: Boolean, open: () -> Unit, label: String = "小说来源", quiet: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    MotionIconButton(open, Modifier.size(44.dp).semantics {
        if (status != null) stateDescription = status
    }, tooltip = label) {
        Box {
            Icon(Icons.Outlined.Tune, label, Modifier.size(if (quiet) 16.dp else 20.dp),
                tint = if (quiet) colors.onSurfaceVariant else LocalContentColor.current)
            if (failed) Box(Modifier.align(Alignment.TopEnd).size(5.dp).background(colors.error, CircleShape))
        }
    }
}

@Composable
private fun NovelBrowseResults(
    state: NovelBrowseState,
    names: Map<String, String>,
    searching: Boolean,
    ranked: Boolean,
    layout: Int,
    onOpen: (List<NovelBook>) -> Unit,
    onLoadMore: () -> Unit,
    onSources: () -> Unit,
    onRefresh: () -> Unit,
    compact: Boolean = false,
    focusRequest: Int = 0,
    onFocusHandled: (Int) -> Unit = {},
    selectedUnavailable: Boolean = false,
    onResetSources: () -> Unit = onSources,
    horizontalWorkspace: Boolean = false,
    compactLandscape: Boolean = false,
    coverGallery: Boolean = false,
    headerClearance: Dp = 0.dp,
    featuredFocusRequest: String? = null,
    onFeaturedFocusHandled: () -> Unit = {},
    onOpenFeatured: (String, List<NovelBook>) -> Unit = { _, group -> onOpen(group) },
) {
    val groups = state.groups
    val initialLoad = groups.isEmpty() && state.pending.isNotEmpty()
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val placements = rememberSaveableStateHolder()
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
                failed -> "查看来源".takeIf { compact }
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
    if (horizontalWorkspace) {
        placements.SaveableStateProvider("horizontal-catalogue") {
            NovelLandscapeBrowse(state, names, if (searching || ranked) 1 else layout, compactLandscape,
                coverGallery, headerClearance, onLoadMore, focusRequest, onFocusHandled,
                featuredFocusRequest, onFeaturedFocusHandled, onOpenFeatured)
        }
        return
    }
    if (searching || ranked || layout == 1) {
        val list = rememberLazyListState()
        NovelLoadNearEnd(groups.size, state.hasMore && !compact, onLoadMore, { list.isScrollInProgress }) {
            list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }
        val rowTargets = remember(list) { mutableMapOf<String, FocusRequester>() }
        LaunchedEffect(focusRequest) {
            if (focusRequest > 0 && desktop && !compact) {
                withFrameNanos {}
                val layoutInfo = list.layoutInfo
                val items = layoutInfo.visibleItemsInfo
                val target = items.firstNotNullOfOrNull { item ->
                    if (item.offset >= layoutInfo.viewportStartOffset &&
                        item.offset + item.size <= layoutInfo.viewportEndOffset) (item.key as? String)?.let(rowTargets::get) else null
                } ?: items.firstNotNullOfOrNull { (it.key as? String)?.let(rowTargets::get) }
                target?.requestFocus()
                onFocusHandled(focusRequest)
            }
        }
        Box(Modifier.fillMaxWidth()) {
            LazyColumn(
                state = list,
                modifier = if (desktop) Modifier.focusGroup() else Modifier,
                contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                if (initialLoad) item { QuietLoading("正在查询小说来源") }
                items(groups, key = { novelResultKey(it.first()) }) { group ->
                    val book = group.first()
                    val rowKey = novelResultKey(book)
                    val interaction = remember { MutableInteractionSource() }
                    val focused = if (desktop) interaction.collectIsFocusedAsState().value else false
                    val targetModifier = if (desktop && !compact) {
                        val target = remember(rowKey) { FocusRequester() }
                        DisposableEffect(rowKey, target) {
                            rowTargets[rowKey] = target
                            onDispose { if (rowTargets[rowKey] === target) rowTargets.remove(rowKey) }
                        }
                        Modifier.focusRequester(target)
                    } else Modifier
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = if (compactLandscape) 62.dp else 72.dp).then(targetModifier)
                            .background(if (focused) colors.primary.copy(alpha = .10f) else Color.Transparent,
                                RoundedCornerShape(8.dp))
                            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                                onClickLabel = "查看${book.title}", onClick = { onOpen(group) })
                            .motionPress(interaction).padding(vertical = if (compactLandscape) 2.dp else 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (compactLandscape) NovelCompactBookCard(group, names, includeChapter = !searching)
                        else {
                            NovelCover(book, Modifier.size(50.dp, 72.dp).mangaCoverCard(7.dp, 4.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(book.title, style = browseTitleStyle(15.sp, 21.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                NovelCardNote(book, !searching)
                                NovelSourceMarks(group, names)
                            }
                        }
                    }
                }
                if (!initialLoad && (state.hasMore || state.pending.isNotEmpty())) item {
                    NovelPageAction(state.hasMore, state.pending.isNotEmpty(), onLoadMore)
                }
            }
            if (desktop && !compact) DesktopVerticalScrollbar(list,
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val padding = if (compactLandscape) 12.dp else MangaLayout.sidePadding(maxWidth)
        val gap = if (compactLandscape) 8.dp else 10.dp
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = if (layout == 0) MangaLayout.automaticDesktopColumns(
            maxWidth, LocalMangaWindow.current.fontScale, gap, padding,
        ) else layout.coerceAtMost(MangaLayout.columns(maxWidth, layout,
            if (compactLandscape) 126.dp + 54.dp * (scale - 1f) else 72.dp, gap, padding))
        val grid = rememberLazyGridState()
        NovelLoadNearEnd(groups.size, state.hasMore, onLoadMore, { grid.isScrollInProgress }) {
            grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), state = grid,
            contentPadding = PaddingValues(horizontal = padding, vertical = if (compactLandscape) 6.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 14.dp),
        ) {
            if (initialLoad && compactLandscape) item(span = { GridItemSpan(maxLineSpan) }) {
                QuietLoading("正在查询小说来源")
            } else if (initialLoad) items(columns * 3) {
                DiscoveryCoverPlaceholder(columns > 3, showMetrics = false, showSource = true, showChapter = true,
                    desktopCatalogue = desktop)
            }
            gridItems(groups, key = { novelResultKey(it.first()) }) { group ->
                val book = group.first()
                val interaction = remember { MutableInteractionSource() }
                val focused = if (desktop) interaction.collectIsFocusedAsState().value else false
                val target = Modifier.fillMaxWidth()
                        .background(if (focused) colors.primary.copy(alpha = .10f) else Color.Transparent,
                            RoundedCornerShape(8.dp))
                        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                            onClickLabel = "查看${book.title}", onClick = { onOpen(group) })
                        .motionPress(interaction)
                if (compactLandscape) Row(target.heightIn(min = 62.dp).padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    NovelCompactBookCard(group, names, includeChapter = true)
                } else Column(target, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    NovelCover(book, Modifier.fillMaxWidth().aspectRatio(2f / 3f).mangaCoverCard(8.dp, 6.dp))
                    Text(book.title, Modifier.padding(top = 3.dp), style = browseTitleStyle(14.sp, 19.sp, FontWeight.SemiBold),
                        maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurface)
                    NovelCardNote(book, includeChapter = true)
                    NovelSourceMarks(group, names)
                }
            }
            if (!initialLoad && (state.hasMore || state.pending.isNotEmpty())) item(span = { GridItemSpan(maxLineSpan) }) {
                NovelPageAction(state.hasMore, state.pending.isNotEmpty(), onLoadMore)
            }
        }
        if (desktop) DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
    }
}

@Composable
private fun RowScope.NovelCompactBookCard(
    group: List<NovelBook>,
    names: Map<String, String>,
    includeChapter: Boolean,
    compactRail: Boolean = false,
) {
    val book = group.first()
    NovelCover(book, Modifier.size(if (compactRail) 33.dp else 39.dp, if (compactRail) 48.dp else 58.dp)
        .mangaCoverCard(5.dp, 2.dp), ContentScale.Fit)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(book.title, style = browseTitleStyle(14.sp, 18.sp, FontWeight.SemiBold),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        NovelCardNote(book, includeChapter)
        NovelSourceMarks(group, names, compactRail = compactRail)
    }
}

/** Both catalogues select a work without opening it. Opening always uses the current source group. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelLandscapeBrowse(
    state: NovelBrowseState,
    names: Map<String, String>,
    layout: Int,
    compact: Boolean,
    coverGallery: Boolean,
    headerClearance: Dp,
    onLoadMore: () -> Unit,
    focusRequest: Int,
    onFocusHandled: (Int) -> Unit,
    featuredFocusRequest: String?,
    onFeaturedFocusHandled: () -> Unit,
    onOpen: (String, List<NovelBook>) -> Unit,
) {
    val groups = state.groups
    var manualKey by rememberSaveable { mutableStateOf<String?>(null) }
    var openedCard by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = groups.firstOrNull { group -> group.any { novelResultKey(it) == manualKey } } ?: groups.firstOrNull()
    val selectedKey = selected?.firstOrNull()?.let(::novelResultKey)
    val restoringSelected = featuredFocusRequest != null && selected?.any {
        novelResultKey(it) == featuredFocusRequest
    } == true
    val restoreCard = restoringSelected && openedCard == featuredFocusRequest
    val feedback = rememberFeelFeedback()
    val input = LocalInputModeManager.current
    val keyboardMode = LocalDesktopKeyboardFocus.current
    val motion = LocalMotionEnabled.current
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val desktop = platformKind == PlatformKind.DESKTOP
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val coverState = rememberLazyGridState()
    val catalogueState = rememberLazyGridState()
    val grid = if (coverGallery) coverState else catalogueState
    val scope = rememberCoroutineScope()
    var scrollJob by remember(grid) { mutableStateOf<Job?>(null) }
    var requestedPage by remember(grid) { mutableIntStateOf(0) }
    DisposableEffect(grid) { onDispose { scrollJob?.cancel() } }
    fun page(direction: Int) {
        val count = grid.layoutInfo.totalItemsCount
        if (count == 0) return
        val step = (grid.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
        val start = if (scrollJob?.isActive == true) requestedPage else grid.firstVisibleItemIndex
        requestedPage = (start + direction * step).coerceIn(0, count - 1)
        val target = requestedPage
        scrollJob?.cancel()
        scrollJob = scope.launch { if (motion) grid.animateScrollToItem(target) else grid.scrollToItem(target) }
    }
    LaunchedEffect(grid, motion) {
        if (!motion && scrollJob?.isActive == true) {
            scrollJob?.cancel()
            val last = grid.layoutInfo.totalItemsCount - 1
            if (last >= 0) grid.scrollToItem(requestedPage.coerceIn(0, last))
        }
    }
    val catalogueFraction = animateFloatAsState(if (coverGallery) 0f else 1f,
        if (motion) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
        label = "novel-catalogue-placement")
    val focusTargets = remember(grid) { mutableStateMapOf<String, FocusRequester>() }
    fun choose(key: String) {
        if (manualKey == key) return
        manualKey = key
        if (key != selectedKey) feedback.perform(FeelEvent.Selection)
    }
    NovelLoadNearEnd(groups.size, state.hasMore, onLoadMore, { grid.isScrollInProgress }) {
        grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
    }
    // A layout change keeps the selected edition in view without resetting either catalogue on every tap.
    LaunchedEffect(grid, groups.isEmpty()) {
        val keyToReveal = manualKey ?: return@LaunchedEffect
        val index = groups.indexOfFirst { group -> group.any { novelResultKey(it) == keyToReveal } }
        if (index >= 0) {
            val viewport = snapshotFlow { grid.layoutInfo.visibleItemsInfo }.first { it.isNotEmpty() }
            if (keyToReveal == manualKey && viewport.none { it.index == index }) grid.scrollToItem(index)
        }
    }
    val window = LocalWindowInfo.current
    LaunchedEffect(restoreCard, grid, selectedKey, window.isWindowFocused) {
        if (!restoreCard || selectedKey == null || !window.isWindowFocused) return@LaunchedEffect
        if (input.inputMode == InputMode.Keyboard && keyboardMode?.value != false) {
            val index = groups.indexOfFirst { novelResultKey(it.first()) == selectedKey }
            if (index >= 0) {
                val visible = snapshotFlow { grid.layoutInfo.visibleItemsInfo }.first { it.isNotEmpty() }
                if (visible.none { it.key == selectedKey }) grid.scrollToItem(index)
                val target = snapshotFlow { focusTargets[selectedKey] }.filterNotNull().first()
                withFrameNanos {}
                if (window.isWindowFocused && input.inputMode == InputMode.Keyboard && keyboardMode?.value != false &&
                    focusTargets[selectedKey] === target) runCatching { target.requestFocus() }
            }
        }
        onFeaturedFocusHandled()
    }
    LaunchedEffect(focusRequest, grid, groups.isEmpty(), window.isWindowFocused) {
        if (focusRequest <= 0 || groups.isEmpty() || !window.isWindowFocused) return@LaunchedEffect
        val target = snapshotFlow {
            val visible = grid.layoutInfo.visibleItemsInfo
            val selectedVisible = visible.firstOrNull { it.key == selectedKey }?.key as? String
            selectedVisible?.let(focusTargets::get)
                ?: visible.firstNotNullOfOrNull { (it.key as? String)?.let(focusTargets::get) }
        }.filterNotNull().first()
        if (keyboardMode?.value != false && window.isWindowFocused) runCatching { target.requestFocus() }
        onFocusHandled(focusRequest)
    }
    LaunchedEffect(featuredFocusRequest, restoringSelected, state.pending) {
        if (featuredFocusRequest != null && !restoringSelected && state.pending.isEmpty()) onFeaturedFocusHandled()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = if (compact) 12.dp else 22.dp
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val selectorArrival = Modifier.graphicsLayer {
            val remaining = if (coverGallery) catalogueFraction.value else 1f - catalogueFraction.value
            alpha = if (contrast) 1f else 1f - .24f * remaining
            translationY = if (coverGallery) 8.dp.toPx() * remaining else 0f
            translationX = if (coverGallery) 0f else 12.dp.toPx() * remaining *
                (if (rtl) -1f else 1f)
        }
        val controlInsets = if (coverGallery) Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).withCutoutRoutes()
            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)) else Modifier
        val catalogueWidth = novelCatalogueWidth(maxWidth)
        val columns = novelCatalogueColumns(catalogueWidth, layout, density.fontScale)
        val railHeight = (maxHeight * .19f).coerceIn(52.dp, 94.dp)
        val thumbWidth = maxOf(48.dp, railHeight * .7f)
        val preview: @Composable (Modifier, Dp) -> Unit = { area, bottomClearance ->
            if (selected != null && selectedKey != null) {
                val book = selected.first()
                NovelWorkPreview(book, names[book.sourceId] ?: book.sourceId, compact,
                    area.semantics { paneTitle = "当前作品" }, headerClearance, bottomClearance,
                    controls = controlInsets, restoreFocus = restoringSelected && !restoreCard, onFocusHandled = onFeaturedFocusHandled,
                    onOpen = { openedCard = null; manualKey = selectedKey; onOpen(selectedKey, selected) })
            }
        }
        val contents: LazyGridScope.() -> Unit = {
            gridItems(groups, key = { novelResultKey(it.first()) }) { group ->
                val work = group.first()
                val key = novelResultKey(work)
                val chosen = selectedKey == key
                val target = remember(key) { FocusRequester() }
                val interaction = remember { MutableInteractionSource() }
                DisposableEffect(focusTargets, key, target) {
                    focusTargets[key] = target
                    onDispose { if (focusTargets[key] === target) focusTargets.remove(key) }
                }
                val choice = Modifier.focusRequester(target)
                    .onFocusChanged { if (it.isFocused && input.inputMode == InputMode.Keyboard && keyboardMode?.value != false) choose(key) }
                    .semantics { onClick(label = if (chosen) "打开章节目录" else "预览作品", action = null) }
                    .selectable(chosen, interactionSource = interaction, indication = null, role = Role.Tab,
                        onClick = {
                            if (chosen) {
                                openedCard = key
                                manualKey = key
                                onOpen(key, group)
                            } else choose(key)
                        })
                    .motionPress(interaction)
                val emphasis = animateFloatAsState(if (chosen) 1f else 0f,
                    if (motion && !contrast) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
                    label = "novel-cover-selection")
                if (coverGallery) {
                    val frame = Modifier.graphicsLayer {
                        if (motion && !contrast) {
                            scaleX = .93f + .07f * emphasis.value
                            scaleY = scaleX
                        }
                    }.border(2.dp, colors.onSurface.copy(alpha = emphasis.value), RoundedCornerShape(7.dp))
                    Box(Modifier.width(thumbWidth).fillMaxHeight().then(choice)
                        .semantics { contentDescription = work.title }.then(frame).padding(3.dp),
                        contentAlignment = Alignment.Center) {
                        if (novelCoverUrl(work) != null)
                            NovelCover(work, Modifier.fillMaxSize().clip(RoundedCornerShape(5.dp)), ContentScale.Fit)
                        else Text(work.title, Modifier.clearAndSetSemantics {}, maxLines = 3,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    val outline = if (contrast && chosen) Modifier.border(2.dp, colors.onSurface,
                        RoundedCornerShape(8.dp)) else Modifier
                    Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 54.dp else 66.dp).then(choice).then(outline)
                        .background(colors.onSurface.copy(alpha = .13f * emphasis.value),
                            RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        NovelCompactBookCard(group, names, includeChapter = true, compactRail = compact)
                    }
                }
            }
            if (groups.isNotEmpty() && (state.hasMore || state.pending.isNotEmpty())) item(span = { GridItemSpan(maxLineSpan) }) {
                Box(if (coverGallery) Modifier.width(96.dp).fillMaxHeight() else Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center) {
                    NovelPageAction(state.hasMore, state.pending.isNotEmpty(), onLoadMore)
                }
            }
        }
        if (groups.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { QuietLoading("正在查询小说来源") }
        } else if (coverGallery) {
            preview(Modifier.fillMaxSize(), railHeight + side)
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().then(controlInsets).padding(start = side, end = side, bottom = side / 2)
                .height(railHeight).then(selectorArrival).semantics { paneTitle = "作品封面" }, verticalAlignment = Alignment.CenterVertically) {
                val arrows = desktop && (grid.canScrollBackward || grid.canScrollForward)
                if (arrows) MotionIconButton(onClick = { page(-1) }, enabled = grid.canScrollBackward,
                    modifier = Modifier.size(44.dp), tooltip = "向前浏览封面") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "向前浏览封面", Modifier.size(22.dp))
                }
                LazyHorizontalGrid(GridCells.Fixed(1), state = grid,
                    modifier = Modifier.weight(1f).fillMaxHeight().focusGroup().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 9.dp),
                    content = contents)
                if (arrows) MotionIconButton(onClick = { page(1) }, enabled = grid.canScrollForward,
                    modifier = Modifier.size(44.dp), tooltip = "向后浏览封面") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "向后浏览封面", Modifier.size(22.dp))
                }
            }
        } else Row(Modifier.fillMaxSize()) {
            preview(Modifier.weight(1f).fillMaxHeight(), 0.dp)
            Box(Modifier.width(catalogueWidth).fillMaxHeight().then(selectorArrival).semantics { paneTitle = "作品目录" }) {
                LazyVerticalGrid(GridCells.Fixed(columns), state = grid,
                    modifier = Modifier.fillMaxSize().focusGroup().selectableGroup(),
                    contentPadding = PaddingValues(end = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp), content = contents)
                if (desktop) DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
            }
        }
    }
}

@Composable
internal fun NovelWorkPreview(
    book: NovelBook,
    sourceName: String,
    compact: Boolean,
    modifier: Modifier,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
    controls: Modifier = Modifier,
    restoreFocus: Boolean = false,
    onFocusHandled: () -> Unit = {},
    actionLabel: String = "打开目录",
    progressLabel: String? = null,
    onOpen: () -> Unit,
) {
    val backdrop = rememberHazeState()
    val access = LocalPlatformAccessibilityPreferences.current
    val opaque = access.increaseContrast || access.reduceTransparency
    Box(modifier) {
        NovelCoverStage(book, Modifier.matchParentSize().then(if (opaque) Modifier else Modifier.mangaHazeSource(backdrop)),
            topInset, bottomInset)
        NovelStageCaption(book, sourceName, compact, opaque, backdrop,
            Modifier.fillMaxSize().then(controls).padding(top = topInset, bottom = bottomInset),
            restoreFocus, onFocusHandled, actionLabel, progressLabel, onOpen)
    }
}

@Composable
private fun NovelStageCaption(
    book: NovelBook,
    sourceName: String,
    compact: Boolean,
    opaque: Boolean,
    backdrop: HazeState,
    modifier: Modifier,
    restoreFocus: Boolean,
    onFocusHandled: () -> Unit,
    actionLabel: String,
    progressLabel: String?,
    onOpen: () -> Unit,
) {
    val input = LocalInputModeManager.current
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val keyboardMode = LocalDesktopKeyboardFocus.current
    val motion = LocalMotionEnabled.current && !LocalPlatformAccessibilityPreferences.current.increaseContrast
    val arrival = remember(book.key, motion) { Animatable(if (motion) .85f else 1f) }
    LaunchedEffect(arrival) {
        if (motion) arrival.animateTo(1f, tween(MangaMotion.StateSwapEnter, easing = MangaMotion.EnterEasing))
    }
    val inkArrival = Modifier.graphicsLayer {
        alpha = arrival.value
        translationY = 14.dp.toPx() * (1f - arrival.value)
    }
    val focus = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    LaunchedEffect(restoreFocus, window.isWindowFocused) {
        if (restoreFocus && window.isWindowFocused) {
            withFrameNanos {}
            if (input.inputMode == InputMode.Keyboard && keyboardMode?.value != false && window.isWindowFocused)
                runCatching { focus.requestFocus() }
            onFocusHandled()
        }
    }
    BoxWithConstraints(modifier) {
        val width = maxWidth
        val height = maxHeight
        val pad = (width * .046f).coerceIn(12.dp, 54.dp)
        val compactCopy = compact || height < 260.dp || width < 440.dp
        val titleFont = if (compactCopy) 23.sp else if (width < 650.dp) 32.sp else 44.sp
        val scale = density.fontScale.coerceAtLeast(1f)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(if (novelCoverUrl(book) == null) .9f else .55f)
            .padding(start = pad, end = 4.dp, bottom = minOf(pad, height * .08f))
            .verticalScroll(key(book.key) { rememberScrollState() }),
            verticalArrangement = Arrangement.spacedBy(if (compactCopy) 5.dp else 10.dp)) {
            Text(book.title, inkArrival.semantics { heading() }, color = colors.onSurface,
                style = browseTitleStyle(titleFont, (titleFont.value * 1.18f).sp),
                maxLines = if (height >= 142.dp * scale) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (height >= 110.dp * scale) {
                val trail = progressLabel ?: listOf(book.author, sourceName).filter(String::isNotBlank).joinToString(" · ")
                if (trail.isNotBlank()) Text(trail, inkArrival, color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!compactCopy && height >= 300.dp * scale && book.summary.isNotBlank()) {
                Text(book.summary, inkArrival, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            key(book.key) {
                val interaction = remember { MutableInteractionSource() }
                val ink = NovelSceneGround
                val shape = RoundedCornerShape(if (compactCopy) 18.dp else 22.dp)
                Box {
                    val surface = Modifier.matchParentSize().padding(vertical = if (compactCopy && scale <= 1.35f) 6.dp else 0.dp)
                    if (!opaque) LiquidGlassSurface(backdrop, surface, cornerRadius = if (compactCopy) 18.dp else 22.dp,
                        role = GlassSurfaceRole.ARTWORK, elevation = 0.dp, interactionSource = interaction,
                        surfaceColor = NovelSceneInk, contentColor = ink, preferSource = true) {}
                    else Box(surface.background(NovelSceneInk, shape))
                    MaterialTheme(colorScheme = colors.copy(onSurface = ink)) {
                        MotionButton(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp).focusRequester(focus),
                            shape = shape, interactionSource = interaction,
                            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = ink),
                            contentPadding = PaddingValues(
                                horizontal = if (width < 320.dp) 9.dp else if (compactCopy) 14.dp else 19.dp,
                                vertical = 8.dp,
                            )) {
                            Text(actionLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NovelCoverStage(book: NovelBook, modifier: Modifier = Modifier, topInset: Dp = 0.dp, bottomInset: Dp = 0.dp,
    centerCover: Boolean = false) {
    val density = LocalDensity.current
    val access = LocalPlatformAccessibilityPreferences.current
    BoxWithConstraints(modifier) {
        val lowRam = MangaHazeRuntime.isLowRamDevice
        val decodeWidth = with(density) { coverDecodeSize(maxWidth, 1f).width }.coerceAtMost(if (lowRam) 960 else 1408)
        val decodeHeight = with(density) { coverDecodeSize(maxHeight, 1f).height }.coerceAtMost(if (lowRam) 704 else 1024)
        NovelFeaturedScene(book, decodeWidth, decodeHeight, maxWidth / maxHeight.coerceAtLeast(1.dp),
            if (centerCover) minOf(maxWidth * .92f, 300.dp) else maxWidth * .42f,
            (maxWidth * .025f).coerceIn(6.dp, 30.dp), topInset, bottomInset, centerCover,
            LocalMotionEnabled.current, access.reduceTransparency || access.increaseContrast, Modifier.matchParentSize())
    }
}

@Composable
private fun NovelFeaturedScene(
    book: NovelBook,
    decodeWidth: Int,
    decodeHeight: Int,
    viewportRatio: Float,
    posterWidth: Dp,
    padding: Dp,
    topInset: Dp,
    bottomInset: Dp,
    centerCover: Boolean,
    motion: Boolean,
    opaque: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val cover = rememberNovelCoverRequest(book, animate = false)
    val paletteKey = remember(book.sourceId, book.id, book.cover) { novelArtworkPaletteKey(book) }
    val request = remember(cover, paletteKey, decodeWidth, decodeHeight) {
        cover?.newBuilder()?.size(decodeWidth, decodeHeight)?.softwareBitmap()
            ?.memoryCacheKey("$paletteKey:stage")?.placeholderMemoryCacheKey("$paletteKey:cover")?.crossfade(0)?.build()
    }
    var delivered by remember(paletteKey) { mutableStateOf<Painter?>(null) }
    var preview by remember(paletteKey) { mutableStateOf<Painter?>(null) }
    var ready by remember(paletteKey) { mutableStateOf<CoilImage?>(null) }
    var immediate by remember(paletteKey) { mutableStateOf(false) }
    val latestRequest by rememberUpdatedState(request)
    val loadingPainter = key(request) {
        request?.let {
            val loader = rememberAsyncImagePainter(it, contentScale = ContentScale.Fit, onSuccess = { success ->
                if (latestRequest === it) {
                    if (delivered == null) immediate = preview != null || success.result.dataSource == DataSource.MEMORY_CACHE
                    delivered = success.painter
                    ready = success.result.image
                    preview = null
                }
            })
            val state by loader.state.collectAsState()
            (state as? AsyncImagePainter.State.Loading)?.painter
        }
    }
    if (loadingPainter != null && delivered == null) SideEffect { preview = loadingPainter }
    val painter = delivered ?: loadingPainter ?: preview
    var pigment by remember(paletteKey) { mutableStateOf(FeaturedCoverColors.get(paletteKey)) }
    LaunchedEffect(paletteKey, ready, opaque) {
        val pixels = ready ?: return@LaunchedEffect
        if (!opaque) pigment = withContext(Dispatchers.Default) { FeaturedCoverColors.extract(paletteKey, pixels) }
    }
    val sceneColor by animateColorAsState(
        if (opaque) colors.surface else lerp(colors.surface, pigment ?: colors.surfaceVariant, .34f),
        if (motion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(),
        label = "novel-preview-field")
    val dimensions = painter?.intrinsicSize
    val ratio = if (dimensions != null && dimensions.isSpecified && dimensions.width > 0f && dimensions.height > 0f &&
        dimensions.width.isFinite() && dimensions.height.isFinite()) dimensions.width / dimensions.height else 0f
    val image = painter?.takeIf { ratio > 0f }
    val artworkOpacity by key(paletteKey) {
        animateFloatAsState(if (image != null) 1f else 0f,
            if (motion && delivered != null && !immediate) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
            label = "novel-preview-artwork")
    }
    Box(modifier.drawWithCache {
        val rtl = layoutDirection == LayoutDirection.Rtl
        val field = Brush.radialGradient(listOf(sceneColor, colors.surface),
            center = Offset(size.width * (if (centerCover) .5f else if (rtl) .19f else .81f), size.height * .48f),
            radius = (size.width * .88f).coerceAtLeast(1f))
        onDrawBehind { drawRect(field) }
    }) {
        if (image != null) {
            val wide = !centerCover && !opaque && ratio >= 1.42f && ratio / viewportRatio in .75f..1.28f
            if (wide) {
                Image(image, null, Modifier.fillMaxSize().graphicsLayer { alpha = artworkOpacity },
                    contentScale = ContentScale.Crop)
                Box(Modifier.matchParentSize().drawWithCache {
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    val veil = Brush.horizontalGradient(
                        0f to colors.surface.copy(alpha = .95f),
                        .38f to colors.surface.copy(alpha = .82f),
                        .65f to colors.surface.copy(alpha = .13f),
                        1f to Color.Transparent,
                        startX = if (rtl) size.width else 0f, endX = if (rtl) 0f else size.width,
                    )
                    onDrawBehind { drawRect(veil) }
                })
            } else BoxWithConstraints(Modifier.matchParentSize().padding(top = topInset, end = if (centerCover) 0.dp else padding, bottom = bottomInset),
                contentAlignment = if (centerCover) Alignment.Center else Alignment.CenterEnd) {
                val coverHeight = minOf(maxHeight * .88f, posterWidth / ratio).coerceAtLeast(1.dp)
                Image(image, null, Modifier.size(coverHeight * ratio, coverHeight)
                    .mangaCoverCard(9.dp, 8.dp).graphicsLayer { alpha = artworkOpacity },
                    contentScale = ContentScale.Fit)
            }
        }
    }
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
private fun NovelCardNote(book: NovelBook, includeChapter: Boolean) {
    val note = if (includeChapter) book.latest.ifBlank { book.author } else book.author.ifBlank { book.latest }
    if (note.isNotBlank()) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun NovelSourceMarks(books: List<NovelBook>, names: Map<String, String>, compactRail: Boolean = false) {
    val sources = books.distinctBy { it.sourceId }
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        sources.take(2).forEach { book ->
            ChapterSourceLogo(book.sourceId, names[book.sourceId] ?: book.sourceId,
                Modifier.size(if (compactRail) 11.dp else 14.dp), muted = true)
        }
        if (sources.isNotEmpty() && (!compactRail || sources.size > 1)) Text(
            if (sources.size == 1) names[sources.first().sourceId] ?: sources.first().sourceId else "${sources.size} 源",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NovelPageAction(hasMore: Boolean, loading: Boolean, onLoadMore: () -> Unit) {
    if (hasMore) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        MotionTextButton(onLoadMore) { Text("加载更多") }
    } else if (loading) QuietLoading("正在读取其他小说来源")
}

@Composable
internal fun NovelCover(
    book: NovelBook,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    val image = rememberNovelCoverRequest(book)
    Box(modifier.background(containerColor), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f))
        if (image != null) AsyncImage(image, contentDescription = null, modifier = Modifier.fillMaxSize(),
            contentScale = contentScale)
    }
}

@Composable
private fun rememberNovelCoverRequest(book: NovelBook, animate: Boolean = LocalMotionEnabled.current): ImageRequest? {
    val context = LocalMangaContext.current
    val url = remember(book.sourceId, book.cover) { novelCoverUrl(book) }
    return remember(context, book.key, url, animate) {
        url?.let { ImageRequest.Builder(imagePlatformContext(context)).data(it).sourceNetwork(novelRouteId(book.sourceId))
            .memoryCacheKey(novelArtworkPaletteKey(book) + ":cover").crossfade(if (animate) MangaMotion.Quick else 0).build() }
    }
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
    onRefresh: () -> Unit,
    layoutControl: (@Composable () -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop) { dismiss ->
        NovelSheetHeading(if (layoutControl == null) "轻小说来源" else "浏览选项", dismiss) {
            layoutControl?.invoke()
            MotionIconButton(onRefresh, Modifier.size(44.dp), tooltip = "刷新列表") {
                Icon(Icons.Outlined.Refresh, "刷新列表", Modifier.size(19.dp))
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight * .8f).navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        ) {
            if (selected.isNotEmpty()) item {
                MotionTextButton(onReset) { Text("聚合所有来源") }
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
private fun NovelSheetHeading(title: String, onDismiss: () -> Unit, actions: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f).semantics { heading() },
            style = browseTitleStyle(20.sp, 26.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        actions()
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
        ChapterSourceLogo(id, title, Modifier.size(22.dp), muted = !enabled)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (supporting.isNotBlank()) Text(supporting, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (chosen) Icon(Icons.Outlined.Check, "已选择", Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary)
    }
}

private fun novelResultKey(book: NovelBook): String = "${book.sourceId.length}:${book.sourceId}${book.id}"

private fun novelArtworkPaletteKey(book: NovelBook): String = "novel-preview:${novelResultKey(book)}:${book.cover}"
