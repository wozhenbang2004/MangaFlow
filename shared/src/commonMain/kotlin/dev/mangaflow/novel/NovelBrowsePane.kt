package dev.mangaflow.novel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.Image as CoilImage
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.data.FederatedSearchSource
import dev.mangaflow.experience.sourceNetwork
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.BrowseTabs
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DiscoveryCoverPlaceholder
import dev.mangaflow.ui.DiscoveryLayoutControl
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.ExpandingSearchBar
import dev.mangaflow.ui.FeaturedCoverColors
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.SearchSourceSummary
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.coverDecodeSize
import dev.mangaflow.ui.glass.MangaHazeRuntime
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.platform.softwareBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

@Composable
internal fun NovelWorkspaceHeader(
    tab: NovelTab,
    onTab: (NovelTab) -> Unit,
    onNavigation: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
    backdrop: HazeState = rememberHazeState(),
) {
    val window = LocalMangaWindow.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val platform = platformKind
        val inline = (platform == PlatformKind.ANDROID || platform == PlatformKind.DESKTOP) && window.height < 440.dp &&
            maxWidth > window.height * 1.25f && maxWidth >= 560.dp && window.fontScale <= 1.3f
        val tabs: @Composable (Modifier) -> Unit = { area ->
            BrowseTabs(tab.ordinal, NovelTab.entries.map { it.label }, backdrop, area) { onTab(NovelTab.entries[it]) }
        }
        if (inline) PageTitleHeader("轻小说", backdrop, onNavigation, actions = actions,
            summary = { tabs(Modifier.fillMaxWidth()) })
        else Column {
            PageTitleHeader("轻小说", backdrop, onNavigation, actions = actions)
            tabs(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()))
        }
    }
}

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
) {
    val backdrop = rememberHazeState()
    var editing by rememberSaveable { mutableStateOf(false) }
    var consumedSearchRequest by rememberSaveable { mutableStateOf(0) }
    var sourcesOpen by remember { mutableStateOf(false) }
    var sourceChoices by remember { mutableStateOf<List<NovelBook>?>(null) }
    var pendingOpen by remember { mutableStateOf<NovelBook?>(null) }
    var pendingFeaturedFocus by remember { mutableStateOf<String?>(null) }
    var savedFeaturedFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var featuredFocusRequest by remember { mutableStateOf(savedFeaturedFocus) }
    val positions = rememberSaveableStateHolder()
    var resultFocusRequest by remember { mutableIntStateOf(0) }
    var handledResultFocus by remember { mutableIntStateOf(0) }
    val searchActive = query.isNotBlank()
    val selectedUnavailable = selectedSources.isNotEmpty() &&
        sourceOptions.none { it.available && it.id in selectedSources }
    val desktop = platformKind == PlatformKind.DESKTOP
    val input = LocalInputModeManager.current
    val window = LocalMangaWindow.current
    var discoveryLayout by rememberSaveable { mutableStateOf(if (desktop) 0 else 3) }
    var updatesLayout by rememberSaveable { mutableStateOf(if (desktop) 0 else 3) }
    val layout = if (tab == NovelTab.LATEST) updatesLayout else discoveryLayout
    val actualColumns = if (layout > 0) layout else MangaLayout.automaticDesktopColumns(
        window.width, window.fontScale, 10.dp, MangaLayout.sidePadding(window.width),
    )
    LaunchedEffect(searchRequest) {
        if (searchRequest > 0 && searchRequest != consumedSearchRequest) {
            consumedSearchRequest = searchRequest
            editing = true
        }
    }
    LaunchedEffect(Unit) { savedFeaturedFocus = null }
    val names = remember(sourceOptions) { sourceOptions.associate { it.id to it.label } }
    val activeSources = remember(sourceOptions, selectedSources) {
        sourceOptions.filter { it.available && (selectedSources.isEmpty() || it.id in selectedSources) }
    }
    val marks = remember(activeSources, state.pending, state.errors) {
        activeSources.associate { source ->
            source.id to FederatedSearchSource(source.id, source.label, source.id in state.pending, state.errors[source.id])
        }
    }
    fun openGroup(group: List<NovelBook>, returnFocus: String? = null) {
        val candidates = group.distinctBy { it.sourceId to it.id }
        if (candidates.size == 1) {
            editing = false
            savedFeaturedFocus = returnFocus
            onOpen(candidates.first(), candidates)
        } else if (candidates.isNotEmpty()) {
            pendingFeaturedFocus = returnFocus
            sourceChoices = candidates
        }
    }

    Box(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .onPreviewKeyEvent { event ->
            if (!desktop || event.key != Key.F6 || !searchActive || state.groups.isEmpty() ||
                sourcesOpen || sourceChoices != null) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) {
                editing = false
                resultFocusRequest++
            }
            true
        }) {
        Column(Modifier.fillMaxSize().mangaHazeSource(backdrop)) {
            NovelWorkspaceHeader(
                tab = tab, onTab = {
                    editing = false
                    onTab(it)
                }, onNavigation = onNavigation, backdrop = backdrop,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    .motionInputGate(!editing),
                actions = {
                    if (!searchActive && tab != NovelTab.POPULAR) DiscoveryLayoutControl(
                        columns = layout, actualColumns = actualColumns, backdrop = backdrop, enabled = !editing,
                        onChange = { if (tab == NovelTab.LATEST) updatesLayout = it else discoveryLayout = it },
                        onPresenceChange = {},
                    )
                    MotionIconButton({ sourcesOpen = true }, Modifier.size(44.dp), tooltip = "小说来源") {
                        Icon(Icons.Outlined.Tune, "小说来源", Modifier.size(20.dp))
                    }
                    MotionIconButton(onRefresh, Modifier.size(44.dp), tooltip = "刷新") {
                        Icon(Icons.Outlined.Refresh, "刷新轻小说", Modifier.size(20.dp))
                    }
                    Box(Modifier.size(44.dp))
                },
            )
            if (!editing && searchActive) Row(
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
            if (marks.isNotEmpty()) SearchSourceSummary(
                sources = marks,
                onRetry = { sourcesOpen = true },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).motionInputGate(!editing),
            )
            Box(Modifier.weight(1f).fillMaxWidth().motionInputGate(!editing)) {
                if (!editing || !searchActive) positions.SaveableStateProvider("main") {
                    key(tab, resultQuery.trim(), selectedSources) {
                        NovelBrowseResults(state, names, searchActive, tab == NovelTab.POPULAR, layout,
                            onOpen = { openGroup(it) }, onLoadMore = onLoadMore, onSources = { sourcesOpen = true },
                            onRefresh = onRefresh, selectedUnavailable = selectedUnavailable,
                            onResetSources = onResetSources,
                            discoveryStage = tab == NovelTab.DISCOVER && !editing && !searchActive &&
                                resultQuery.isBlank() && (desktop || platformKind == PlatformKind.ANDROID),
                            featuredFocusRequest = featuredFocusRequest,
                            onFeaturedFocusHandled = { featuredFocusRequest = null },
                            onOpenFeatured = { selection, group ->
                                featuredFocusRequest = null
                                openGroup(group, selection.takeIf { input.inputMode == InputMode.Keyboard })
                            },
                            focusRequest = resultFocusRequest.takeIf { it != handledResultFocus } ?: 0,
                            onFocusHandled = { handledResultFocus = it })
                    }
                }
            }
        }
        ExpandingSearchBar(
            expanded = editing, query = query, active = !sourcesOpen && sourceChoices == null,
            backdrop = backdrop, onExpandedChange = { editing = it }, onPresenceChange = {},
            onForegroundState = {}, onQuery = onQuery, onSearch = { editing = false },
            modifier = Modifier.fillMaxSize().padding(top = 2.dp),
            placeholder = "搜索轻小说", collapsedLabel = "搜索轻小说",
        ) { maxHeight, active ->
            if (query.isNotBlank() && maxHeight > 0.dp) Column(
                Modifier.fillMaxWidth().heightIn(max = maxHeight).motionInputGate(active),
            ) {
                val sourceHeight = if (maxHeight >= 96.dp) 36.dp else 0.dp
                if (sourceHeight > 0.dp) Row(
                    Modifier.fillMaxWidth().height(sourceHeight).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SearchSourceSummary(
                        sources = marks, onRetry = { sourcesOpen = true },
                        modifier = Modifier.weight(1f), showNames = false,
                    )
                    MotionIconButton({ sourcesOpen = true }, Modifier.size(36.dp), tooltip = "小说来源") {
                        Icon(Icons.Outlined.Tune, "选择搜索来源", Modifier.size(17.dp))
                    }
                }
                positions.SaveableStateProvider("search-editor") {
                    key(resultQuery.trim(), selectedSources) {
                        Box(Modifier.heightIn(max = (maxHeight - sourceHeight).coerceAtLeast(0.dp))) {
                            NovelBrowseResults(state, names, searching = true, ranked = false, layout = 1,
                                onOpen = { openGroup(it) }, onLoadMore = onLoadMore, onSources = { sourcesOpen = true },
                                onRefresh = onRefresh, compact = true, selectedUnavailable = selectedUnavailable,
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
    val choices = sourceChoices
    if (choices != null) MotionBottomSheet(
        onDismissRequest = {
            sourceChoices = null
            pendingOpen?.let {
                editing = false
                savedFeaturedFocus = pendingFeaturedFocus
                onOpen(it, choices)
            }
            pendingOpen = null
            pendingFeaturedFocus = null
        },
        backdrop = backdrop,
    ) { dismiss ->
        NovelSheetHeading(choices.first().title, dismiss)
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight * .7f).navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        ) {
            items(choices, key = { novelResultKey(it) }) { book ->
                val name = names[book.sourceId] ?: book.sourceId
                NovelSourceLine(
                    book.sourceId, name, book.author.takeIf { it.isNotBlank() } ?: book.title,
                    chosen = false, enabled = true,
                ) {
                    pendingOpen = book
                    dismiss()
                }
            }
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
    discoveryStage: Boolean = false,
    featuredFocusRequest: String? = null,
    onFeaturedFocusHandled: () -> Unit = {},
    onOpenFeatured: (String, List<NovelBook>) -> Unit = { _, group -> onOpen(group) },
) {
    val groups = state.groups
    val initialLoad = groups.isEmpty() && state.pending.isNotEmpty()
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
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
                        Modifier.fillMaxWidth().heightIn(min = 72.dp).then(targetModifier)
                            .background(if (focused) colors.primary.copy(alpha = .10f) else Color.Transparent,
                                RoundedCornerShape(8.dp))
                            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                                onClickLabel = novelOpenLabel(book, group.size), onClick = { onOpen(group) })
                            .motionPress(interaction).padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NovelCover(book, Modifier.size(50.dp, 72.dp).mangaCoverCard(7.dp, 4.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(book.title, style = browseTitleStyle(15.sp, 21.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            NovelCardNote(book, !searching)
                            NovelSourceMarks(group, names)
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
        val padding = MangaLayout.sidePadding(maxWidth)
        val gap = 10.dp
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val stageGroups = remember(discoveryStage, groups) {
            if (!discoveryStage) emptyList() else groups.asSequence()
                .filter { group -> group.firstOrNull()?.let { it.title.isNotBlank() && novelCoverUrl(it) != null } == true }
                .take(8).toList()
        }
        val window = LocalMangaWindow.current
        val compactStage = maxHeight < 416.dp * scale
        val landscape = desktop || window.width > window.height * 1.18f
        val showStage = stageGroups.isNotEmpty() && (
            landscape && maxWidth >= 550.dp + 110.dp * (scale - 1f) &&
                maxHeight >= 176.dp + 60.dp * (scale - 1f) ||
                maxWidth >= 720.dp * scale && maxHeight >= 420.dp * scale
            )
        val stageHeight = if (compactStage) minOf(maxHeight - 16.dp, maxHeight * .88f)
            else (maxHeight * .66f).coerceIn(270.dp, 420.dp)
        val liveGroups by rememberUpdatedState(groups)
        val columns = if (layout == 0) MangaLayout.automaticDesktopColumns(
            maxWidth, LocalMangaWindow.current.fontScale, gap, padding,
        ) else layout.coerceAtMost(MangaLayout.columns(maxWidth, layout, 72.dp, gap, padding))
        val grid = rememberLazyGridState()
        NovelLoadNearEnd(groups.size, state.hasMore, onLoadMore, { grid.isScrollInProgress }) {
            val index = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            (index - (if (showStage) 1 else 0)).coerceAtLeast(-1)
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), state = grid,
            contentPadding = PaddingValues(horizontal = padding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (showStage) item(key = "novel-discover-artwork", span = { GridItemSpan(maxLineSpan) }) {
                NovelDiscoverArtwork(stageGroups, stageHeight, compactStage, names,
                    featuredFocusRequest, onFeaturedFocusHandled,
                    onOpen = { selected ->
                        liveGroups.firstOrNull { group -> group.any { novelResultKey(it) == selected } }
                            ?.let { onOpenFeatured(selected, it) }
                    })
            }
            if (initialLoad) items(columns * 3) {
                DiscoveryCoverPlaceholder(columns > 3, showMetrics = false, showSource = true, showChapter = true,
                    desktopCatalogue = desktop)
            }
            gridItems(groups, key = { novelResultKey(it.first()) }) { group ->
                val book = group.first()
                val interaction = remember { MutableInteractionSource() }
                val focused = if (desktop) interaction.collectIsFocusedAsState().value else false
                Column(
                    Modifier.fillMaxWidth()
                        .background(if (focused) colors.primary.copy(alpha = .10f) else Color.Transparent,
                            RoundedCornerShape(8.dp))
                        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                            onClickLabel = novelOpenLabel(book, group.size), onClick = { onOpen(group) })
                        .motionPress(interaction),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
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

/** Discovery preview for the current feed; the full directory below owns paging. */
@Composable
private fun NovelDiscoverArtwork(
    groups: List<List<NovelBook>>,
    stageHeight: Dp,
    compact: Boolean,
    names: Map<String, String>,
    focusRequest: String?,
    onFocusHandled: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val books = remember(groups) { groups.map { it.first() } }
    val order = remember(books) { books.map(::novelResultKey) }
    var manualKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedIndex = groups.indexOfFirst { group -> group.any { novelResultKey(it) == manualKey } }.coerceAtLeast(0)
    val group = groups[selectedIndex]
    val book = group.first()
    val selectedKey = order[selectedIndex]
    val motion = LocalMotionEnabled.current
    val access = LocalPlatformAccessibilityPreferences.current
    val opaque = access.increaseContrast || access.reduceTransparency
    val input = LocalInputModeManager.current
    val feedback = rememberFeelFeedback()
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val openFocus = remember { FocusRequester() }
    val rail = rememberLazyListState()
    val select: (String) -> Unit = { target ->
        if (target != selectedKey) {
            manualKey = target
            feedback.perform(FeelEvent.Selection)
        }
    }
    LaunchedEffect(focusRequest, selectedKey) {
        if (focusRequest == null) return@LaunchedEffect
        if (focusRequest == manualKey || focusRequest == selectedKey) {
            withFrameNanos {}
            if (input.inputMode == InputMode.Keyboard) runCatching { openFocus.requestFocus() }
        }
        onFocusHandled()
    }
    LaunchedEffect(selectedKey, order, motion) {
        if (order.size < 2) return@LaunchedEffect
        snapshotFlow { rail.layoutInfo.viewportSize.width }.collectLatest { width ->
            if (width <= 0) return@collectLatest
            withFrameNanos {}
            val layout = rail.layoutInfo
            val tile = layout.visibleItemsInfo.firstOrNull { it.key == selectedKey }
            if (tile == null) {
                if (motion) rail.animateScrollToItem(selectedIndex) else rail.scrollToItem(selectedIndex)
            } else {
                val start = layout.viewportStartOffset + layout.beforeContentPadding
                val end = layout.viewportEndOffset - layout.afterContentPadding
                val overflow = when {
                    tile.offset < start -> tile.offset - start
                    tile.offset + tile.size > end -> tile.offset + tile.size - end
                    else -> 0
                }
                if (overflow != 0) {
                    if (motion) rail.animateScrollBy(overflow.toFloat(), tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing))
                    else rail.scrollBy(overflow.toFloat())
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().height(stageHeight).clip(RoundedCornerShape(if (compact) 12.dp else 20.dp))) {
        val stageBackdrop = rememberHazeState()
        val width = maxWidth
        val height = maxHeight
        val pad = if (compact) 12.dp else 20.dp
        val railHeight = if (compact) 48.dp else 72.dp
        val titleRoom = height - pad * 2 - (if (order.size > 1) railHeight + 8.dp else 0.dp)
        val scale = density.fontScale.coerceAtLeast(1f)
        val inlineAction = titleRoom < 110.dp * scale
        val titleFont = if (inlineAction) 21.sp else if (compact) 28.sp else 37.sp
        val decodeWidth = with(density) { coverDecodeSize(width, 1f).width }
            .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 960 else 1408)
        val decodeHeight = with(density) { coverDecodeSize(height, 1f).height }
            .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 704 else 1024)
        NovelFeaturedScene(book, decodeWidth, decodeHeight, width / height.coerceAtLeast(1.dp), pad,
            motion, opaque, Modifier.matchParentSize().then(
                if (opaque) Modifier else Modifier.mangaHazeSource(stageBackdrop)))
        if (order.size > 1) LazyRow(
            state = rail,
            modifier = Modifier.align(Alignment.TopStart).padding(start = pad, top = pad)
                .fillMaxWidth(if (compact) .62f else .69f).focusGroup().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 3.dp),
        ) {
            items(books, key = ::novelResultKey) { candidate ->
                val candidateKey = novelResultKey(candidate)
                val chosen = candidateKey == selectedKey
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                val hovered by interaction.collectIsHoveredAsState()
                val outline by animateColorAsState(colors.onSurface.copy(alpha = when {
                    chosen -> if (opaque) 1f else .90f
                    focused -> .77f
                    hovered -> .45f
                    else -> if (opaque) .44f else .18f
                }), if (motion) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
                    label = "novel-preview-outline")
                val shape = RoundedCornerShape(7.dp)
                Box(Modifier.size(maxOf(48.dp, railHeight * .85f), railHeight)
                    .onFocusChanged { if (it.isFocused && input.inputMode == InputMode.Keyboard) select(candidateKey) }
                    .selectable(selected = chosen, interactionSource = interaction, indication = null,
                        role = Role.Tab, onClick = { select(candidateKey) })
                    .semantics { contentDescription = candidate.title }
                    .motionPress(interaction, pressedScale = .965f)
                    .clip(shape)
                    .background(colors.surface.copy(alpha = if (opaque) 1f else .86f))
                    .border(if (chosen) 2.dp else 1.dp, outline, shape).padding(3.dp),
                    contentAlignment = Alignment.Center) {
                    NovelCover(candidate, Modifier.fillMaxSize(), ContentScale.Fit, Color.Transparent)
                }
            }
        }

        val action: @Composable () -> Unit = {
            val interaction = remember { MutableInteractionSource() }
            val buttonInk = if (opaque) colors.surface else Color(0xFF171A20)
            Box {
                if (!opaque) LiquidGlassSurface(stageBackdrop, Modifier.matchParentSize(), cornerRadius = 24.dp,
                    role = GlassSurfaceRole.ARTWORK, elevation = 0.dp, interactionSource = interaction,
                    surfaceColor = Color(0xFFF9F7F2), contentColor = buttonInk, preferSource = true) {}
                MaterialTheme(colorScheme = colors.copy(onSurface = buttonInk)) {
                    MotionButton(onClick = { onOpen(selectedKey) },
                        modifier = Modifier.heightIn(min = 48.dp).focusRequester(openFocus),
                        shape = RoundedCornerShape(24.dp), interactionSource = interaction,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (opaque) colors.onSurface else Color.Transparent,
                            contentColor = buttonInk),
                        contentPadding = PaddingValues(horizontal = if (inlineAction) 14.dp else 19.dp, vertical = 8.dp)) {
                        Text("查看详情", maxLines = 1)
                    }
                }
            }
        }
        val text: @Composable (Modifier) -> Unit = { area ->
            Column(area, verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp)) {
                Text(book.title, Modifier.semantics { heading() },
                    style = browseTitleStyle(titleFont, (titleFont.value * 1.15f).sp), color = colors.onSurface,
                    maxLines = if (titleRoom >= 160.dp * scale) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (!inlineAction || titleRoom >= 58.dp * scale) {
                    val byline = listOf(book.author, names[book.sourceId] ?: book.sourceId)
                        .filter(String::isNotBlank).joinToString(" · ")
                    if (byline.isNotBlank()) Text(byline, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (titleRoom >= 193.dp * scale && book.latest.isNotBlank()) {
                    Text(book.latest, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val caption = Modifier.align(Alignment.BottomStart).padding(start = pad, bottom = pad)
            .fillMaxWidth(if (inlineAction) .62f else .58f)
        if (inlineAction) Row(caption, horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
                text(Modifier.weight(1f))
                action()
            }
        else Column(caption, verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
            text(Modifier.fillMaxWidth())
            action()
        }
    }
}

@Composable
private fun NovelFeaturedScene(
    book: NovelBook,
    decodeWidth: Int,
    decodeHeight: Int,
    viewportRatio: Float,
    padding: Dp,
    motion: Boolean,
    opaque: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val cover = rememberNovelCoverRequest(book)
    val request = remember(cover, decodeWidth, decodeHeight) {
        cover?.newBuilder()?.size(decodeWidth, decodeHeight)?.softwareBitmap()?.crossfade(0)?.build()
    }
    val paletteKey = remember(book.sourceId, book.id, book.cover) { "novel-preview:${novelResultKey(book)}:${book.cover}" }
    val (painter, ready) = key(paletteKey, request) {
        var decoded by remember { mutableStateOf<CoilImage?>(null) }
        val rendered = request?.let {
            rememberAsyncImagePainter(it, contentScale = ContentScale.Fit,
                onSuccess = { result -> decoded = result.result.image }, onError = { decoded = null })
        }
        rendered to decoded
    }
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
    val image = painter?.takeIf { ready != null && ratio > 0f }
    val artworkOpacity by key(paletteKey) {
        animateFloatAsState(if (image != null) 1f else 0f,
            if (motion) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
            label = "novel-preview-artwork")
    }
    Box(modifier.drawWithCache {
        val rtl = layoutDirection == LayoutDirection.Rtl
        val field = Brush.radialGradient(listOf(sceneColor, colors.surface),
            center = Offset(size.width * (if (rtl) .19f else .81f), size.height * .48f),
            radius = (size.width * .88f).coerceAtLeast(1f))
        onDrawBehind { drawRect(field) }
    }) {
        if (image != null) {
            val wide = !opaque && ratio >= 1.42f && ratio / viewportRatio in .75f..1.28f
            if (wide) {
                Image(image, null, Modifier.fillMaxSize().graphicsLayer { alpha = artworkOpacity },
                    contentScale = ContentScale.Crop)
                Box(Modifier.matchParentSize().drawWithCache {
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    val veil = Brush.horizontalGradient(
                        0f to colors.surface.copy(alpha = .99f),
                        .53f to colors.surface.copy(alpha = .86f),
                        1f to colors.surface.copy(alpha = .12f),
                        startX = if (rtl) size.width else 0f, endX = if (rtl) 0f else size.width,
                    )
                    onDrawBehind { drawRect(veil) }
                })
            } else Image(image, null, Modifier.align(Alignment.CenterEnd).fillMaxWidth(.48f).fillMaxHeight(.92f)
                .padding(horizontal = padding).graphicsLayer { alpha = artworkOpacity },
                alignment = Alignment.CenterEnd, contentScale = ContentScale.Fit)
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
private fun NovelSourceMarks(books: List<NovelBook>, names: Map<String, String>) {
    val sources = books.distinctBy { it.sourceId }
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        sources.take(2).forEach { book ->
            ChapterSourceLogo(book.sourceId, names[book.sourceId] ?: book.sourceId, Modifier.size(14.dp), muted = true)
        }
        if (sources.isNotEmpty()) Text(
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
private fun rememberNovelCoverRequest(book: NovelBook): ImageRequest? {
    val context = LocalMangaContext.current
    val url = remember(book.sourceId, book.cover) { novelCoverUrl(book) }
    return remember(context, book.sourceId, url) {
        url?.let { ImageRequest.Builder(imagePlatformContext(context)).data(it).sourceNetwork(novelRouteId(book.sourceId)).build() }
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
    onDismiss: () -> Unit,
) {
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop) { dismiss ->
        NovelSheetHeading("轻小说来源", dismiss)
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight * .8f).navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        ) {
            item {
                MotionTextButton(onReset, enabled = selected.isNotEmpty()) {
                    Text(if (selected.isEmpty()) "已聚合所有可用来源" else "聚合所有来源")
                }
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

private fun novelOpenLabel(book: NovelBook, count: Int): String =
    if (count > 1) "选择${book.title}的阅读来源" else "查看${book.title}"

private fun novelResultKey(book: NovelBook): String = "${book.sourceId.length}:${book.sourceId}${book.id}"
