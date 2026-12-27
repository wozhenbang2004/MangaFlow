package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.*
import dev.mangaflow.anime.sources.AnimeBrowseRetry
import dev.mangaflow.anime.sources.AnimeSourceBrowseState
import dev.mangaflow.anime.sources.lanerc.LanercCategory
import dev.mangaflow.anime.sources.lanerc.LanercFilter
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.*
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.PlatformNotices

private fun AnimeSourceBrowseState.sameCatalogue(shown: AnimeSourceBrowseState) =
    sourceId == shown.sourceId && sourceRevision == shown.sourceRevision && categoryKey == shown.categoryKey &&
        filters == shown.filters && selectedTitle == shown.selectedTitle

private class CatalogueEditor(val shown: AnimeSourceBrowseState, val category: LanercCategory) {
    var draft by mutableStateOf(shown.filters)
}

/** Only disclosure and scroll live here; the application owner retains requests and native identities. */
@Composable
internal fun AnimeSourceBrowsePane(controller: AnimeController, backdrop: HazeState,
    scrolls: AnimeDiscoveryScrolls, columns: Int?, active: Boolean,
    onChooseTitle: (AnimeSourceTitle, Boolean) -> Unit, contentBottomPadding: Dp = 24.dp) {
    val owner = controller.sourceBrowse
    val state = owner.state.collectAsStateWithLifecycle().value
    val source = state.sources.firstOrNull { it.id == state.sourceId && it.revision == state.sourceRevision }
    var sourcePresent by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<CatalogueEditor?>(null) }
    val filtersPresent = editor != null
    var filtersVisible by remember { mutableStateOf(false) }
    val category = state.categories.firstOrNull { it.key == state.categoryKey }
    val applied = remember(category, state.filters) {
        category?.filters.orEmpty().mapNotNull { filter ->
            val option = filter.options.firstOrNull { it.value == state.filters[filter.key] } ?: return@mapNotNull null
            filter.key to (filter.title + " · " + option.label.ifBlank { "不限" })
        }
    }
    val appliedFilters = applied.size
    val defaultSection = if (source?.capabilities?.contains("latest") == true) "更新" else "推荐"
    val editing = editor
    val validEditor = active && editing != null && editing.category == category && state.sameCatalogue(editing.shown)
    LaunchedEffect(editing, validEditor) {
        if (!validEditor && filtersVisible && editing != null) {
            filtersVisible = false
            if (active) PlatformNotices.show("目录或筛选选项已变化，请重新选择。")
        }
    }
    val contentActive = active && !sourcePresent && !filtersPresent
    fun applyFilters(filters: Map<String, String>) {
        if (contentActive && owner.state.value.sameCatalogue(state)) owner.applyCatalogueFilters(state, filters)
    }
    Column(Modifier.fillMaxSize().motionInputGate(active)) {
        if (state.selectedTitle == null && state.sources.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AnimeDirectoryPicker(controller, state.sources, source, state.recentSourceIds, backdrop,
                    active = active && !filtersPresent, modifier = Modifier.weight(1f),
                    onPresenceChange = { sourcePresent = it })
                AnimeCatalogueGridActions(LocalMangaWindow.current.width, columns, backdrop, contentActive,
                    controller::setDiscoveryColumns)
                if (category != null && category.filters.isNotEmpty()) {
                    val filterLabel = if (appliedFilters > 0) "目录筛选，已选 $appliedFilters 项" else "目录筛选"
                    MotionIconButton(onClick = {
                        if (owner.state.value.sameCatalogue(state)) {
                            editor = CatalogueEditor(state, category)
                            filtersVisible = true
                        }
                    }, enabled = contentActive,
                        modifier = Modifier.size(44.dp), tooltip = filterLabel) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                            val ink = if (appliedFilters > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            Icon(Icons.Outlined.FilterList, filterLabel, Modifier.size(18.dp), tint = ink)
                            if (appliedFilters > 0) Text(appliedFilters.toString(), Modifier.clearAndSetSemantics { },
                                style = MaterialTheme.typography.labelSmall, color = ink)
                        }
                    }
                }
                if (source != null) MotionIconButton(onClick = {
                    if (contentActive && owner.state.value.sameCatalogue(state)) owner.refresh()
                },
                    enabled = contentActive && !state.loading && !state.loadingMore && !state.homeLoading && !state.categoriesLoading,
                    modifier = Modifier.size(44.dp), tooltip = "刷新当前片源") {
                    Icon(Icons.Outlined.Refresh, "刷新当前片源", Modifier.size(20.dp))
                }
            }
        }
        if (state.selectedTitle == null && state.categories.isNotEmpty()) {
            val sections = remember(state.categories, source) {
                buildList<Pair<String?, String>> {
                    if (source?.capabilities?.any { it == "homeSections" || it == "latest" } == true) add(null to defaultSection)
                    addAll(state.categories.map { it.key to it.title })
                }
            }
            key(state.sourceId, state.sourceRevision) {
                AnimeCatalogueChoices(sections, state.categoryKey, contentActive, Modifier.padding(horizontal = 12.dp)) {
                    if (contentActive && owner.state.value.sameCatalogue(state)) owner.selectCategory(it)
                }
                if (applied.isNotEmpty()) AnimeAppliedCatalogueFilters(applied, contentActive,
                    remove = { applyFilters(state.filters - it) }, clear = { applyFilters(emptyMap()) })
            }
        }
        if (source == null && state.sources.isEmpty()) AnimeMessage("暂无可浏览的片源", "可以在侧边栏管理片源。")
        else if (source == null) AnimeDiscoveryLoading("正在打开片源目录")
        else MotionTabContent(source to state,
            contentKey = { (selected, snapshot) -> Triple(selected.id, selected.revision, snapshot.selectedTitle?.id) },
            order = { (_, snapshot) -> if (snapshot.selectedTitle == null) 0 else 1 }, modifier = Modifier.weight(1f).motionInputGate(contentActive)) { (shownSource, snapshot) ->
            val title = snapshot.selectedTitle
            val current = contentActive && state.sameCatalogue(snapshot)
            val openTitle: (AnimeSourceTitle) -> Boolean = chooseTitle@{ candidate ->
                val live = owner.state.value
                if (!current || !live.sameCatalogue(snapshot) || candidate.sourceId != live.sourceId ||
                    candidate.sourceRevision != live.sourceRevision) return@chooseTitle false
                val present = when {
                    title != null -> candidate in live.related
                    live.categoryKey != null || "latest" in shownSource.capabilities -> candidate in live.items
                    else -> live.home.any { candidate in it.items }
                }
                if (!present) return@chooseTitle false
                if (!shownSource.videoSource && candidate.sourceId in setOf("anime-douban", "anime-lanerc-douban"))
                    onChooseTitle(candidate, false)
                else if (shownSource.videoSource && "related" !in shownSource.capabilities) onChooseTitle(candidate, true)
                else owner.openTitle(candidate)
                true
            }
            if (title != null) AnimeSourcePreview(title, shownSource.name, shownSource.videoSource,
                "related" in shownSource.capabilities, snapshot,
                columns, scrolls, contentBottomPadding, current, onChooseTitle = { chosen, video ->
                    if (current && owner.state.value.sameCatalogue(snapshot) && chosen == title) onChooseTitle(chosen, video)
                }, onOpen = { openTitle(it) }, onRetry = {
                    if (current && owner.state.value.sameCatalogue(snapshot)) owner.retryRelated()
                })
            else AnimeSourceCatalogue(snapshot, columns, scrolls, contentBottomPadding, current, onOpen = openTitle,
                onRetry = { part -> if (current) owner.retryPage(snapshot, part) },
                onReset = { if (current) applyFilters(emptyMap()) },
                onMore = {
                    val live = owner.state.value
                    if (current && live.sameCatalogue(snapshot) && live.page == snapshot.page) owner.loadMore()
                })
        }
    }
    if (editing != null) AnimeSourceFilters(filtersVisible && validEditor, editing, backdrop,
        onDismiss = { filtersVisible = false }, onClosed = { if (editor === editing) editor = null },
        onApply = {
            if (validEditor && editor === editing && filtersVisible) {
                owner.applyCatalogueFilters(editing.shown, editing.draft)
                filtersVisible = false
            }
        })
}

@Composable
private fun AnimeSourceCatalogue(state: AnimeSourceBrowseState, preferred: Int?, scrolls: AnimeDiscoveryScrolls,
    contentBottomPadding: Dp, active: Boolean, onOpen: (AnimeSourceTitle) -> Boolean,
    onRetry: (AnimeBrowseRetry) -> Unit, onReset: () -> Unit, onMore: () -> Unit) {
    val source = state.sources.firstOrNull { it.id == state.sourceId && it.revision == state.sourceRevision }
    val latest = source?.capabilities?.contains("latest") == true
    val scrollKey = remember(state.sourceId, state.sourceRevision, state.categoryKey, state.filters) {
        // Provider keys and values may contain separators. Keep distinct queries' scroll positions independent.
        buildString {
            append("source:")
            fun part(value: String?) { append(value?.length ?: -1).append(':').append(value.orEmpty()) }
            part(state.sourceId); part(state.sourceRevision); part(state.categoryKey)
            state.filters.entries.sortedBy { it.key }.forEach { part(it.key); part(it.value) }
        }
    }
    val retained = remember(scrollKey, scrolls) { scrolls.grid(scrollKey) }
    val paged = latest || state.categoryKey != null
    val home = remember(state.home, paged) {
        if (paged) emptyList() else state.home.map { it.items }
    }
    val hasCards = if (paged) state.items.isNotEmpty() else home.any { it.isNotEmpty() }
    // During a filter switch, a one-row loader must not measure a saved deep grid.
    val scroll = if (hasCards) retained else remember(scrollKey) { LazyGridState() }
    val keyboard = rememberKeyboardNavigation()
    var returning by remember(active, retained) {
        mutableStateOf(if (active) scrolls.returnTargets[retained] else null)
    }
    val target = returning
    val requester = remember(target) { FocusRequester() }
    fun focusFor(key: String): Modifier =
        if (target?.keyboard == true && target.itemKey == key) Modifier.focusRequester(requester) else Modifier
    fun openCard(title: AnimeSourceTitle, key: String) {
        if (!active) return
        val offset = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset?.y ?: 0
        if (onOpen(title)) scrolls.returnTargets[retained] = AnimeDiscoveryReturn(key, keyboard(), offset)
    }
    if (target != null && hasCards && LocalWindowInfo.current.isWindowFocused) {
        val minimum = with(LocalDensity.current) { 48.dp.roundToPx() }
        LaunchedEffect(target, scroll, state.items, home, state.categoryError, state.categoryNotice, state.error, state.homeError) {
            fun visible(): Boolean {
                val layout = scroll.layoutInfo
                val item = layout.visibleItemsInfo.firstOrNull { it.key == target.itemKey } ?: return false
                val end = minOf(item.offset.y + item.size.height, layout.viewportEndOffset)
                return end - maxOf(item.offset.y, 0) >= minOf(minimum, item.size.height)
            }
            withFrameNanos { }
            if (scrolls.returnTargets[retained] !== target) return@LaunchedEffect
            if (!scroll.isScrollInProgress && !visible()) {
                var prefix = if (state.categoryError == null && state.categoryNotice == null) 0 else 1
                val index = if (paged) {
                    if (state.error != null) prefix++
                    state.items.indexOfFirst { target.itemKey == it.sourceId + ":" + it.id }
                        .takeIf { it >= 0 }?.plus(prefix)
                } else {
                    if (state.homeError != null) prefix++
                    home.indices.firstNotNullOfOrNull { section ->
                        prefix++
                        val rows = home[section]
                        val row = rows.indexOfFirst { target.itemKey == "section:$section:${it.sourceId}:${it.id}" }
                        val found = row.takeIf { it >= 0 }?.plus(prefix)
                        prefix += rows.size
                        found
                    }
                }
                if (index != null) {
                    val offset = target.offset.coerceIn(0, (scroll.layoutInfo.viewportEndOffset - minimum).coerceAtLeast(0))
                    scroll.scrollToItem(index, -offset)
                    withFrameNanos { }
                }
            }
            if (scrolls.returnTargets[retained] === target) {
                if (target.keyboard && keyboard() && !scroll.isScrollInProgress && visible())
                    runCatching { requester.requestFocus() }
                scrolls.returnTargets.remove(retained)
                returning = null
            }
        }
    }
    val artwork = rememberDiscoveryArtwork(active, scroll)
    val desktop = platformKind == PlatformKind.DESKTOP
    val checkingFilters = state.categoriesLoading && state.categoryKey != null
    val canPage = state.hasMore && !state.categoryRefreshFailed && !checkingFilters && state.error == null
    val paging = active && target == null && canPage && !state.loading && !state.loadingMore &&
        state.moreError == null && state.items.isNotEmpty()
    val pull = rememberBottomPullLoadState(key = scrollKey, enabled = paging && !desktop, loading = state.loadingMore,
        canScrollForward = { scroll.canScrollForward }, onLoadMore = onMore, actionLabel = "加载更多番剧")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = animeDiscoveryColumns(maxWidth, preferred)
        val inset = animeDiscoveryInset(maxWidth, preferred, columns)
        if (desktop) AnimeBrowsePagination(scroll, state.loading, state.items.size, paging, nearEnd = {
            val info = scroll.layoutInfo
            scroll.isScrollInProgress && scroll.lastScrolledForward && !scroll.lastScrolledBackward &&
                (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - columns - 1
        }, onMore = onMore)
        LazyVerticalGrid(GridCells.Fixed(columns), state = scroll, userScrollEnabled = active, modifier = Modifier.fillMaxSize()
            .then(if (desktop) Modifier else Modifier.bottomPullLoad(pull)),
            contentPadding = PaddingValues(start = inset, end = inset, top = 8.dp, bottom = contentBottomPadding),
            horizontalArrangement = Arrangement.spacedBy(animeDiscoveryGap(columns)), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state.categoryError != null) item(key = "category-error", span = { GridItemSpan(maxLineSpan) }) {
                AnimeDiscoveryInlineStatus(state.categoryError, { onRetry(AnimeBrowseRetry.CATEGORIES) },
                    retryLabel = if (state.categoryRefreshFailed) "重试刷新" else "重试分类", networkRetry = active)
            } else if (state.categoryNotice != null) item(key = "category-notice", span = { GridItemSpan(maxLineSpan) }) {
                AnimeDiscoveryInlineStatus(state.categoryNotice)
            }
            if (paged) {
                if (state.error != null) item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                    AnimeDiscoveryInlineStatus(if (state.items.isEmpty()) "暂时无法读取片源目录" else "更新失败，保留上次结果",
                        { onRetry(AnimeBrowseRetry.PAGE) }, detail = state.error, networkRetry = active)
                }
                if (state.items.isEmpty() && state.error == null && state.categoryError == null) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    if (checkingFilters) AnimeDiscoveryLoading("正在核对分类和筛选")
                    else if (state.loading) AnimeDiscoveryLoading("正在载入番剧")
                    else AnimeMessage("没有符合当前条件的番剧",
                        if (state.filters.isEmpty()) null else "可调整当前分类的筛选条件。",
                        action = "清空筛选".takeIf { state.filters.isNotEmpty() }, onAction = onReset)
                }
                else items(state.items, key = { it.sourceId + ":" + it.id }) { title ->
                    val key = title.sourceId + ":" + title.id
                    AnimeSourceDiscoveryCard(title, focusFor(key), list = columns == 1,
                        loadArtwork = artwork.shows(key), onOpen = { openCard(title, key) })
                }
                if ((state.loading || checkingFilters) && state.items.isNotEmpty()) item(key = "refresh", span = { GridItemSpan(maxLineSpan) }) {
                    AnimeQuietLabel("更新中")
                }
                if (canPage && state.moreError != null) item(key = "more-error", span = { GridItemSpan(maxLineSpan) }) {
                    AnimeDiscoveryInlineStatus("暂时无法取得更多番剧", { onRetry(AnimeBrowseRetry.MORE) },
                        retryLabel = "重试本页", detail = state.moreError, networkRetry = active)
                }
                if (canPage && state.moreError == null) item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                    MotionTextButton(onClick = onMore, enabled = paging,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        if (!desktop && pull.progress > 0f && !state.loadingMore) BottomPullLoadIndicator(pull, Modifier.size(32.dp))
                        else Text(if (state.loadingMore) "正在加载" else "加载更多")
                    }
                }
            } else {
                if (state.homeError != null) item(key = "home-error", span = { GridItemSpan(maxLineSpan) }) {
                    AnimeDiscoveryInlineStatus(if (home.isEmpty()) "暂时无法读取片源目录" else "更新失败，保留上次目录",
                        { onRetry(AnimeBrowseRetry.HOME) }, detail = state.homeError, networkRetry = active)
                }
                if (state.home.isEmpty() && state.homeError == null && state.categoryError == null) item(
                    key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    if (state.homeLoading || state.categoriesLoading) AnimeDiscoveryLoading("正在载入番剧")
                    else AnimeMessage(if (state.categories.isNotEmpty()) "选择分类继续浏览" else "此片源暂无推荐")
                }
                state.home.forEachIndexed { index, section ->
                    item(key = "heading:$index", span = { GridItemSpan(maxLineSpan) }) {
                        AnimeDiscoverySectionHeading(section.title, "", refreshing = state.homeLoading)
                    }
                    items(home[index], key = { "section:$index:${it.sourceId}:${it.id}" }) { title ->
                        val key = "section:$index:${title.sourceId}:${title.id}"
                        AnimeSourceDiscoveryCard(title, focusFor(key), list = columns == 1, cardKey = key,
                            loadArtwork = artwork.shows(key), onOpen = { openCard(title, key) })
                    }
                }
            }
        }
        DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun AnimeSourcePreview(title: AnimeSourceTitle, sourceName: String, videoSource: Boolean, supportsRelated: Boolean,
    state: AnimeSourceBrowseState, preferred: Int?, scrolls: AnimeDiscoveryScrolls,
    contentBottomPadding: Dp, active: Boolean, onChooseTitle: (AnimeSourceTitle, Boolean) -> Unit,
    onOpen: (AnimeSourceTitle) -> Unit, onRetry: () -> Unit) {
    // Use the current catalogue capability, not the arrival of the first result, to reserve the related pane.
    val related = supportsRelated || state.related.isNotEmpty() || state.relatedLoading || state.relatedError != null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val desktop = platformKind == PlatformKind.DESKTOP
        val compact = maxHeight < 410.dp * scale
        val wide = related && maxWidth >= (if (desktop) 802.dp else 824.dp) * scale &&
            maxHeight >= 240.dp * scale && maxWidth >= maxHeight * 1.20f
        val sideWidth = (maxWidth * .30f).coerceIn(230.dp, 350.dp)
        val catalogueWidth = if (wide) maxWidth - sideWidth - 28.dp else maxWidth
        val columns = animeDiscoveryColumns(catalogueWidth, preferred)
        val scrollKey = "preview:${title.sourceId}:${title.sourceRevision}:${title.id}"
        val grid = remember(scrolls, wide, scrollKey) { scrolls.grid(if (wide) "$scrollKey:related" else scrollKey) }
        val artwork = rememberDiscoveryArtwork(active, grid)
        val choose = { onChooseTitle(title, videoSource) }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 0.dp)) {
            if (wide) {
                val sideScroll = rememberScrollState()
                Box(Modifier.width(sideWidth).fillMaxHeight().padding(start = 12.dp, top = 8.dp, bottom = 12.dp)) {
                    Column(Modifier.fillMaxWidth().verticalScroll(sideScroll)
                        .padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 16.dp)) {
                        AnimeSourcePreviewHeading(title, sourceName, videoSource, true, compact, artwork.active, choose)
                    }
                    DesktopVerticalScrollbar(sideScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                LazyVerticalGrid(GridCells.Fixed(columns), state = grid, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = if (wide) 2.dp else 12.dp, end = 12.dp,
                        top = 8.dp, bottom = contentBottomPadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!wide) item(key = "subject", span = { GridItemSpan(maxLineSpan) }) {
                        AnimeSourcePreviewHeading(title, sourceName, videoSource, false, compact, artwork.shows("subject"), choose)
                    }
                    if (related) {
                        item(key = "related-heading", span = { GridItemSpan(maxLineSpan) }) {
                            AnimeDiscoverySectionHeading("相关番剧", "", refreshing = state.relatedLoading)
                        }
                        if (state.relatedError != null) item(key = "related-error", span = { GridItemSpan(maxLineSpan) }) {
                            AnimeDiscoveryInlineStatus("暂时无法读取相关番剧", onRetry, detail = state.relatedError,
                                networkRetry = active)
                        } else if (!state.relatedLoading && state.related.isEmpty()) item(key = "related-empty",
                            span = { GridItemSpan(maxLineSpan) }) {
                            AnimeQuietLabel("此来源暂无相关番剧")
                        }
                        items(state.related, key = { "related:${it.sourceId}:${it.id}" }) { item ->
                            AnimeSourceDiscoveryCard(item, list = columns == 1,
                                loadArtwork = artwork.shows("related:${item.sourceId}:${item.id}"), onOpen = { onOpen(item) })
                        }
                    }
                }
                DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun AnimeSourcePreviewHeading(title: AnimeSourceTitle, sourceName: String, video: Boolean,
    side: Boolean, compact: Boolean, loadArtwork: Boolean, onChoose: () -> Unit) {
    val identity: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnimeSourceMark(title.sourceId, sourceName, size = 20.dp)
            AnimeQuietLabel(sourceName)
        }
        Text(title.title, Modifier.semantics { heading() }, style = animeWorkTitleStyle(large = true),
            maxLines = if (side && !compact) 4 else 3, overflow = TextOverflow.Ellipsis)
        listOfNotNull(title.year?.toString(), title.updateText.takeIf(String::isNotBlank),
            title.ratingText.takeIf(String::isNotBlank)).joinToString(" · ").takeIf(String::isNotBlank)
            ?.let { AnimeQuietLabel(it) }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
        if (side && !compact) {
            AnimePoster(title.coverUrl, Modifier.size(144.dp, 216.dp), title.sourceId, title = title.title,
                contentScale = ContentScale.Fit, loadArtwork = loadArtwork)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { identity() }
        } else Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AnimePoster(title.coverUrl, if (compact) Modifier.size(72.dp, 108.dp) else Modifier.size(104.dp, 156.dp),
                title.sourceId, title = title.title, contentScale = ContentScale.Fit, loadArtwork = loadArtwork)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { identity() }
        }
        MotionButton(onClick = onChoose, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (video) "查看详情" else "匹配对应番剧")
            Spacer(Modifier.width(8.dp))
            Icon(if (video) Icons.AutoMirrored.Outlined.ArrowForward else Icons.Outlined.Search, null, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun AnimeSourceFilters(visible: Boolean, editor: CatalogueEditor, backdrop: HazeState,
    onDismiss: () -> Unit, onClosed: () -> Unit, onApply: () -> Unit) {
    MotionDialog(visible, onDismissRequest = onDismiss, maximumWidth = animePanelWidth(760.dp, 480.dp),
        properties = animePanelDialogProperties, onClosed = onClosed) {
        AnimePanelSurface(backdrop) {
            val category = editor.category
            val filters = category.filters
            var currentKey by remember(editor) { mutableStateOf<String?>(null) }
            val current = filters.firstOrNull { it.key == currentKey } ?: filters.firstOrNull()
            val selected = editor.draft
            fun choose(filter: LanercFilter, value: String?) {
                if (visible) editor.draft = if (value == null) editor.draft - filter.key
                    else editor.draft + (filter.key to value)
            }
            Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)) {
                AnimeSectionTitle(category.title, subtitle = "已选 ${selected.size} 项 · 应用后更新目录",
                    modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), action = {
                        MotionIconButton(onClick = onDismiss, modifier = Modifier.size(44.dp), tooltip = "取消筛选") {
                            Icon(Icons.Outlined.Close, "取消筛选", Modifier.size(20.dp))
                        }
                    })
                AnimePaneLayout(Modifier.weight(1f, fill = false), minimumWidth = 604.dp, selectionKey = current?.key, sidebar = {
                    AnimeScrollableList(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(filters, key = { it.key }) { filter ->
                            val value = selected[filter.key]
                            val label = filter.options.firstOrNull { it.value == value }?.label
                            AnimePaneChoice(filter.title, current?.key == filter.key, { currentKey = filter.key },
                                detail = label?.ifBlank { "不限" }, enabled = visible)
                        }
                    }
                }) { wide ->
                    if (wide && current != null) key(current.key) {
                        // Some providers return hundreds of years, regions or tags in one field.
                        val options = remember(current) { current.choices() }
                        val selectedIndex = options.indexOfFirst { it.first == selected[current.key] }.coerceAtLeast(0)
                        val list = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex / 2)
                        AnimeSectionTitle(current.title, modifier = Modifier.padding(horizontal = 8.dp))
                        AnimeScrollableList(Modifier.fillMaxWidth().weight(1f), state = list,
                            contentPadding = PaddingValues(end = 16.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items((options.size + 1) / 2) { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (index in row * 2..row * 2 + 1) {
                                        val option = options.getOrNull(index)
                                        if (option == null) Spacer(Modifier.weight(1f))
                                        else Box(Modifier.weight(1f)) {
                                            AnimeSelection(option.second, selected = index == selectedIndex,
                                                enabled = visible, onClick = { choose(current, option.first) })
                                        }
                                    }
                                }
                            }
                        }
                    } else AnimeScrollableList(Modifier.fillMaxWidth().weight(1f, fill = false),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(filters, key = { it.key }) { filter ->
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                AnimeQuietLabel(filter.title, Modifier.padding(start = 4.dp).semantics { heading() })
                                AnimeCatalogueChoices(remember(filter) { filter.choices() }, selected[filter.key], visible) {
                                    choose(filter, it)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    MotionTextButton({ editor.draft = emptyMap() }, enabled = visible && selected.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("重置") }
                    Spacer(Modifier.weight(1f))
                    MotionButton(onClick = onApply, enabled = visible, modifier = Modifier.widthIn(min = 120.dp)
                        .heightIn(min = 48.dp)) { Text(if (selected == editor.shown.filters) "完成" else "应用筛选") }
                }
            }
        }
    }
}

private fun LanercFilter.choices(): List<Pair<String?, String>> = buildList {
    add(null to "默认")
    addAll(options.distinctBy { it.value }.map { it.value to it.label.ifBlank { "不限" } })
}

@Composable
private fun AnimeCatalogueChoices(options: List<Pair<String?, String>>, selected: String?, active: Boolean,
    modifier: Modifier = Modifier, onSelect: (String?) -> Unit) {
    if (options.isEmpty()) return
    val index = remember(options, selected) { options.indexOfFirst { it.first == selected } }
    val labels = remember(options) { options.map { it.second } }
    val choose: (Int) -> Unit = { position ->
        if (active && index != position && position in options.indices) onSelect(options[position].first)
    }
    key(options) {
        // Bound text measurement for providers with long tag catalogues. Every option
        // stays reachable in a vertical menu, with the selected value on its trigger.
        if (labels.size > 20) ChoiceMenu(labels, index, choose, active, modifier.fillMaxWidth())
        else CollectionTabs(labels, index, choose, modifier.fillMaxWidth(), enabled = active)
    }
}

@Composable
private fun AnimeAppliedCatalogueFilters(
    applied: List<Pair<String, String>>, active: Boolean, remove: (String) -> Unit, clear: () -> Unit,
) {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        val compact = applied.size > 1 && maxWidth < (130.dp * applied.size + 72.dp) * scale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (compact) Box(Modifier.weight(1f)) {
                var open by remember(applied, active) { mutableStateOf(false) }
                MotionTextButton({ open = true }, enabled = active, modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("${applied.first().second} · 共 ${applied.size} 项", Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.ExpandMore, "逐项移除筛选条件", Modifier.size(18.dp))
                }
                AnchoredActionMenu(open, if (!open) emptyList() else applied.map { (key, label) ->
                    ActionMenuEntry("移除 · $label") { if (active) remove(key) }
                }, { open = false }, alignToStart = true)
            } else applied.forEach { (key, text) ->
                MotionTextButton({ remove(key) }, enabled = active,
                    modifier = Modifier.weight(1f, fill = false).widthIn(max = 216.dp * scale).heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.Close, "移除条件", Modifier.padding(start = 4.dp).size(16.dp))
                }
            }
            if (applied.size > 1) MotionTextButton(clear, enabled = active,
                modifier = Modifier.heightIn(min = 44.dp)) { Text("清空") }
        }
    }
}
