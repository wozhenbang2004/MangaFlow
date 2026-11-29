package dev.mangaflow.novel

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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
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
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.SearchSourceSummary
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.flow.collect

@Composable
internal fun NovelWorkspaceHeader(
    tab: NovelTab,
    onTab: (NovelTab) -> Unit,
    onNavigation: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
    backdrop: HazeState = rememberHazeState(),
) {
    Column(modifier.fillMaxWidth()) {
        PageTitleHeader("轻小说", backdrop, onNavigation, actions = actions)
        BrowseTabs(
            selected = tab.ordinal,
            labels = NovelTab.entries.map { it.label },
            backdrop = backdrop,
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) { onTab(NovelTab.entries[it]) }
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
    val positions = rememberSaveableStateHolder()
    var resultFocusRequest by remember { mutableIntStateOf(0) }
    var handledResultFocus by remember { mutableIntStateOf(0) }
    val searchActive = query.isNotBlank()
    val selectedUnavailable = selectedSources.isNotEmpty() &&
        sourceOptions.none { it.available && it.id in selectedSources }
    val desktop = platformKind == PlatformKind.DESKTOP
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
    val names = remember(sourceOptions) { sourceOptions.associate { it.id to it.label } }
    val activeSources = remember(sourceOptions, selectedSources) {
        sourceOptions.filter { it.available && (selectedSources.isEmpty() || it.id in selectedSources) }
    }
    val marks = remember(activeSources, state.pending, state.errors) {
        activeSources.associate { source ->
            source.id to FederatedSearchSource(source.id, source.label, source.id in state.pending, state.errors[source.id])
        }
    }
    val openGroup: (List<NovelBook>) -> Unit = { group ->
        val candidates = group.distinctBy { it.sourceId to it.id }
        if (candidates.size == 1) {
            editing = false
            onOpen(candidates.first(), candidates)
        } else if (candidates.isNotEmpty()) sourceChoices = candidates
    }

    Box(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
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
                            onOpen = openGroup, onLoadMore = onLoadMore, onSources = { sourcesOpen = true },
                            onRefresh = onRefresh, selectedUnavailable = selectedUnavailable,
                            onResetSources = onResetSources,
                            discoveryStage = tab == NovelTab.DISCOVER && !editing && !searchActive &&
                                resultQuery.isBlank() && (desktop || platformKind == PlatformKind.ANDROID),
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
                                onOpen = openGroup, onLoadMore = onLoadMore, onSources = { sourcesOpen = true },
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
                onOpen(it, choices)
            }
            pendingOpen = null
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
        val showStage = stageGroups.size >= 2 && maxWidth >= 720.dp * scale && maxHeight >= 420.dp * scale
        val stageArtHeight = (maxHeight * .48f).coerceIn(220.dp, 340.dp)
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
                NovelDiscoverArtwork(stageGroups, stageArtHeight, names, onOpen = { selected ->
                    liveGroups.firstOrNull { novelResultKey(it.first()) == selected }?.let(onOpen)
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

/** A preview of the loaded discovery feed. The original grouped directory keeps owning discovery and paging. */
@Composable
private fun NovelDiscoverArtwork(
    groups: List<List<NovelBook>>,
    artworkHeight: Dp,
    names: Map<String, String>,
    onOpen: (String) -> Unit,
) {
    val books = remember(groups) { groups.map { it.first() } }
    val order = remember(books) { books.map(::novelResultKey) }
    var manualKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedIndex = order.indexOf(manualKey).coerceAtLeast(0)
    val book = books[selectedIndex]
    val selectedKey = order[selectedIndex]
    val colors = MaterialTheme.colorScheme
    val rail = rememberLazyListState()
    val motion = LocalMotionEnabled.current
    LaunchedEffect(selectedKey, order, motion) {
        if (rail.layoutInfo.visibleItemsInfo.none { it.key == selectedKey }) {
            if (motion && rail.layoutInfo.visibleItemsInfo.isNotEmpty()) rail.animateScrollToItem(selectedIndex)
            else rail.scrollToItem(selectedIndex)
        }
    }
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(
        listOf(colors.surface, colors.surfaceVariant.copy(alpha = .69f), colors.surface),
    )).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(artworkHeight),
            horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(.48f).padding(start = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("发现选读", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                Text(book.title, Modifier.semantics { heading() }, style = browseTitleStyle(32.sp, 39.sp),
                    color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val byline = listOf(book.author, names[book.sourceId] ?: book.sourceId)
                    .filter(String::isNotBlank).joinToString(" · ")
                if (byline.isNotBlank()) Text(byline, color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                MotionButton(onClick = { onOpen(selectedKey) }, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.onSurface, contentColor = colors.surface)) {
                    Text("查看详情")
                }
            }
            NovelCover(book, Modifier.weight(.52f).fillMaxHeight().clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Fit, containerColor = Color.Transparent)
        }
        LazyRow(state = rail, modifier = Modifier.fillMaxWidth().focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
            items(books, key = ::novelResultKey) { candidate ->
                val candidateKey = novelResultKey(candidate)
                val chosen = candidateKey == selectedKey
                val interaction = remember { MutableInteractionSource() }
                Column(Modifier.width(54.dp).clip(RoundedCornerShape(6.dp))
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                        onClickLabel = "预览", onClick = { manualKey = candidateKey })
                    .motionPress(interaction)
                    .semantics { selected = chosen; contentDescription = candidate.title },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    NovelCover(candidate, Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(5.dp)),
                        contentScale = ContentScale.Fit)
                    Spacer(Modifier.padding(top = 4.dp).width(20.dp).height(2.dp)
                        .background(if (chosen) colors.onSurface else Color.Transparent, RoundedCornerShape(1.dp)))
                }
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
    val context = LocalMangaContext.current
    val url = remember(book.sourceId, book.cover) { novelCoverUrl(book) }
    val image = remember(context, book.sourceId, url) {
        url?.let { ImageRequest.Builder(imagePlatformContext(context)).data(it).sourceNetwork(novelRouteId(book.sourceId)).build() }
    }
    Box(modifier.background(containerColor), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f))
        if (image != null) AsyncImage(image, contentDescription = null, modifier = Modifier.fillMaxSize(),
            contentScale = contentScale)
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
