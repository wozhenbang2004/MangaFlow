package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
) {
    val backdrop = rememberHazeState()
    var editing by rememberSaveable { mutableStateOf(false) }
    var consumedSearchRequest by rememberSaveable { mutableStateOf(0) }
    var sourcesOpen by remember { mutableStateOf(false) }
    var sourceChoices by remember { mutableStateOf<List<NovelBook>?>(null) }
    var pendingOpen by remember { mutableStateOf<NovelBook?>(null) }
    val searchActive = query.isNotBlank()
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

    Box(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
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
                if (!editing || !searchActive) key(tab, query.trim(), selectedSources) {
                    NovelBrowseResults(state, names, searchActive, tab == NovelTab.POPULAR, layout,
                        onOpen = openGroup, onLoadMore = onLoadMore,
                        onSources = { sourcesOpen = true }, onRefresh = onRefresh)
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
            if (query.isNotBlank() && maxHeight > 0.dp) Box(
                Modifier.fillMaxWidth().heightIn(max = maxHeight).motionInputGate(active),
            ) {
                key(query.trim(), selectedSources) {
                    NovelBrowseResults(state, names, searching = true, ranked = false, layout = 1, onOpen = openGroup,
                        onLoadMore = onLoadMore, onSources = { sourcesOpen = true }, onRefresh = onRefresh,
                        compact = true)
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
) {
    val groups = state.groups.filter { it.isNotEmpty() }
    val initialLoad = groups.isEmpty() && state.pending.isNotEmpty()
    val canAutoPage = state.hasMore && state.pending.isEmpty() && state.errors.isEmpty()
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    if (groups.isEmpty() && !initialLoad) {
        val failed = state.errors.isNotEmpty()
        EmptyMessage(
            title = when {
                failed -> "小说来源未返回内容"
                searching -> "没有找到轻小说"
                else -> "暂没有可显示的轻小说"
            },
            description = if (failed) "可重试失败的来源，或调整参与聚合的来源。"
                else if (searching) "试试其他书名或换一个来源。" else "可刷新，或选择支持此栏目的来源。",
            action = if (failed) "查看来源" else if (searching) null else "刷新",
            onAction = if (failed) onSources else onRefresh,
        )
        return
    }
    if (searching || ranked || layout == 1) {
        val list = rememberLazyListState()
        NovelLoadNearEnd(groups.size, canAutoPage && !compact, onLoadMore) {
            list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }
        Box(Modifier.fillMaxWidth()) {
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                if (initialLoad) item { QuietLoading("正在查询小说来源") }
                items(groups, key = { novelResultKey(it.first()) }) { group ->
                    val book = group.first()
                    val interaction = remember { MutableInteractionSource() }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 72.dp)
                            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                                onClickLabel = "查看${book.title}", onClick = { onOpen(group) })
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
        val columns = if (layout == 0) MangaLayout.automaticDesktopColumns(
            maxWidth, LocalMangaWindow.current.fontScale, gap, padding,
        ) else layout.coerceAtMost(MangaLayout.columns(maxWidth, layout, 72.dp, gap, padding))
        val grid = rememberLazyGridState()
        NovelLoadNearEnd(groups.size, canAutoPage, onLoadMore) {
            grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), state = grid,
            contentPadding = PaddingValues(horizontal = padding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (initialLoad) items(columns * 3) {
                DiscoveryCoverPlaceholder(columns > 3, showMetrics = false, showSource = true, showChapter = true,
                    desktopCatalogue = desktop)
            }
            gridItems(groups, key = { novelResultKey(it.first()) }) { group ->
                val book = group.first()
                val interaction = remember { MutableInteractionSource() }
                Column(
                    Modifier.fillMaxWidth().clickable(interactionSource = interaction, indication = null,
                        role = Role.Button, onClickLabel = "查看${book.title}", onClick = { onOpen(group) })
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

@Composable
private fun NovelLoadNearEnd(count: Int, enabled: Boolean, onLoadMore: () -> Unit, lastVisible: () -> Int) {
    var requestedCount by rememberSaveable { mutableStateOf(-1) }
    val load by rememberUpdatedState(onLoadMore)
    val readLastVisible by rememberUpdatedState(lastVisible)
    LaunchedEffect(count, enabled) {
        if (!enabled || count == 0 || requestedCount == count) return@LaunchedEffect
        snapshotFlow { readLastVisible() }.collect { index ->
            if (requestedCount != count && index >= 0 && index + 4 >= count) {
                requestedCount = count
                load()
            }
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
        sources.take(4).forEach { book ->
            ChapterSourceLogo(book.sourceId, names[book.sourceId] ?: book.sourceId, Modifier.size(14.dp), muted = true)
        }
        if (sources.size == 1 || sources.size > 4) Text(
            if (sources.size == 1) names[sources.first().sourceId] ?: sources.first().sourceId else "共 ${sources.size} 源",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NovelPageAction(hasMore: Boolean, loading: Boolean, onLoadMore: () -> Unit) {
    if (loading) QuietLoading("正在读取小说来源")
    else if (hasMore) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        MotionTextButton(onLoadMore) { Text("加载更多") }
    }
}

@Composable
internal fun NovelCover(book: NovelBook, modifier: Modifier = Modifier) {
    val context = LocalMangaContext.current
    val url = remember(book.sourceId, book.cover) { novelCoverUrl(book) }
    val image = remember(context, book.sourceId, url) {
        url?.let { ImageRequest.Builder(imagePlatformContext(context)).data(it).sourceNetwork(novelRouteId(book.sourceId)).build() }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f))
        if (image != null) AsyncImage(image, contentDescription = null, modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop)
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

private fun novelResultKey(book: NovelBook): String = "${book.sourceId.length}:${book.sourceId}${book.id}"
