@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.mangaflow.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.CopyExploreController
import dev.mangaflow.CopyExploreSection
import dev.mangaflow.CopyExploreState
import dev.mangaflow.data.CopyCatalogSelection
import dev.mangaflow.data.CopyMangaRepository
import dev.mangaflow.data.CopyTopic
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.data.MangaTag
import dev.mangaflow.data.Page
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.data.copyTagForName
import dev.mangaflow.experience.readerPageCacheKey
import dev.mangaflow.experience.sourceNetwork
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.BottomPullLoadIndicator
import dev.mangaflow.ui.motion.MotionRefreshBox
import dev.mangaflow.ui.motion.bottomPullLoad
import dev.mangaflow.ui.motion.rememberBottomPullLoadState
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBackHandler
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.TabMeasurements
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress

/** Native Copy discovery, composed from the adopted Ovio, PANEL and contextual popover controls. */
@Composable
internal fun CopyExploreScreen(
    controller: CopyExploreController,
    repository: MangaRepository,
    onBack: () -> Unit,
    onOpen: (Manga) -> Unit,
    isFavorite: (Manga) -> Boolean,
    onToggleFavorite: (Manga) -> Unit,
    history: List<ReadingProgress>,
    onContinue: (ReadingProgress) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    visitActive: Boolean = active,
    findRequest: Int = 0,
    onNestedBack: (((() -> Unit)?) -> Unit)? = null,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalMangaContext.current
    val progress = remember(history) {
        buildMap<Pair<String, String>, ReadingProgress> {
            for (record in history) {
                val key = record.manga.sourceId to record.manga.id
                if (key !in this && record.chapterId.isNotBlank()) put(key, record)
            }
        }
    }
    var ratings by remember(state.contentKey, active) { mutableStateOf<Manga?>(null) }
    val backdrop = rememberHazeState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var directoryOpen by rememberSaveable { mutableStateOf(false) }
    var topicQuery by rememberSaveable { mutableStateOf("") }
    val browsingTopics = state.section == CopyExploreSection.TOPICS && state.topic == null
    // A topic directory query survives opening a topic. Searches inside a catalogue belong only
    // to that exact set of remote filters, and never change the controller's pagination cursor.
    var editing by key(state.contentKey) { rememberSaveable { mutableStateOf(false) } }
    val finding = editing || browsingTopics && topicQuery.isNotEmpty()
    var comicQuery by key(state.contentKey) { rememberSaveable { mutableStateOf("") } }
    val filteredTopicsGrid = if (topicQuery.isNotBlank())
        rememberSaveable(topicQuery.trim(), saver = LazyGridState.Saver) { LazyGridState() } else null
    var requestInput by remember(state.contentKey) { mutableStateOf(false) }
    val terms = remember(comicQuery) { readingTerms(comicQuery) }
    val comics = rememberReadingMatches(state.items, terms, keepPrevious = false) {
        it.readingSearchText(it.latestChapter)
    }
    var layout by rememberSaveable { mutableIntStateOf(0) }
    val topicTerms = remember(browsingTopics, topicQuery) {
        if (browsingTopics) readingTerms(topicQuery) else emptyList()
    }
    val topicResults = rememberReadingMatches(state.topics, topicTerms, keepPrevious = false) { topic ->
        listOf(topic.title, topic.brief, topic.period, topic.date).joinToString("\n")
    }
    var actionsId by remember { mutableStateOf<String?>(null) }
    val positions = rememberSaveable(saver = CopyExplorePositionsSaver) {
        LinkedHashMap<String, LazyGridState>()
    }
    val releaseInput: () -> Unit = { keyboard?.hide(); focus.clearFocus(force = true) }
    val startFind: () -> Unit = {
        if (active && !directoryOpen) {
            actionsId = null
            editing = true
            requestInput = true
        }
    }
    val finishFind: () -> Unit = {
        releaseInput()
        requestInput = false
        actionsId = null
        editing = false
        comicQuery = ""
        if (browsingTopics) topicQuery = ""
    }
    var handledFind by remember(controller) { mutableIntStateOf(findRequest) }
    LaunchedEffect(findRequest) {
        if (findRequest > 0 && handledFind != findRequest) startFind()
        handledFind = findRequest
    }
    val nested = active && (ratings != null || directoryOpen || actionsId != null || finding)
    val dismissLayer by rememberUpdatedState<() -> Unit> {
        when {
            ratings != null -> ratings = null
            directoryOpen -> { directoryOpen = false; releaseInput() }
            actionsId != null -> actionsId = null
            finding -> finishFind()
            else -> Unit
        }
    }
    val report by rememberUpdatedState(onNestedBack)
    DisposableEffect(nested) {
        if (nested) report?.invoke { dismissLayer() }
        onDispose { if (nested) report?.invoke(null) }
    }
    val goBack: () -> Unit = {
        if (active) {
            releaseInput()
            if (state.topic != null) controller.closeTopic() else onBack()
        }
    }
    LaunchedEffect(controller, visitActive) {
        if (visitActive) controller.start()
    }
    LaunchedEffect(controller, active) {
        if (!active) {
            directoryOpen = false
            actionsId = null
            releaseInput()
        }
    }
    LaunchedEffect(state.contentKey) { actionsId = null }
    // An inner topic return keeps this route alive; do not complete the outer frame's back state.
    MotionBackHandler(enabled = active && state.topic != null && ratings == null && !directoryOpen && !finding, state = null, onBack = goBack)
    SearchLayerBackHandler(active && ratings == null && !directoryOpen && actionsId == null && finding, finishFind)

    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val desktop = platformKind == PlatformKind.DESKTOP
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val inset = if (desktop && maxWidth >= 680.dp) 24.dp else 14.dp
        val controlsActive = active && !directoryOpen && ratings == null
        val openDirectory = {
            if (active) {
                releaseInput()
                directoryOpen = true
                if (state.directoryIssue() != null) controller.ensureDirectory()
            }
        }
        Column(Modifier.fillMaxSize().screenFitViewport()
            .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
            .mangaHazeSource(backdrop).motionInputGate(active)
            .semantics { paneTitle = state.topic?.title ?: "拷贝漫画" }) {
            CopyExploreHeader(state, backdrop, controlsActive, inset, layout,
                query = if (browsingTopics) topicQuery else comicQuery,
                matches = if (browsingTopics) topicResults?.size else comics?.size,
                finding = finding, onFind = startFind, onFinish = finishFind,
                requestInput = requestInput, onFocused = { requestInput = false },
                onBack = goBack,
                onSection = { section ->
                    releaseInput()
                    if (section == CopyExploreSection.TOPICS && state.topic != null) controller.closeTopic()
                    else controller.selectSection(section)
                },
                onLayout = { actionsId = null; layout = it },
                onQuery = {
                    actionsId = null
                    if (browsingTopics) topicQuery = it else comicQuery = it
                }, onRefresh = controller::refresh)
            if (!finding && state.section == CopyExploreSection.CATALOG) {
                CopyCatalogControls(state, controller, backdrop, controlsActive, inset, openDirectory)
            }
            MotionTabContent(selected = state, modifier = Modifier.weight(1f).fillMaxWidth(),
                contentKey = { it.contentKey }, order = {
                    if (it.section == CopyExploreSection.CATALOG) 0 else if (it.topic == null) 1 else 2
                }, soft = true) { pane ->
                val paneActive = controlsActive && pane.contentKey == state.contentKey
                val topicList = pane.section == CopyExploreSection.TOPICS && pane.topic == null
                val current = pane.contentKey == state.contentKey
                val positionKey = pane.contentKey
                val liveActive by rememberUpdatedState(paneActive)
                fun ownsPage(): Boolean {
                    val live = controller.state.value
                    return liveActive && live.contentKey == positionKey && live.updatedAt == pane.updatedAt &&
                        live.page == pane.page && live.failedPage == pane.failedPage &&
                        !live.loading && !live.refreshing && !live.loadingMore
                }
                val loadNext = { if (ownsPage()) controller.loadMore() }
                // Android keeps the departing page alive during its exit. Bind the same rows to
                // its grid for those frames so the incoming page cannot overwrite the old offset.
                val last = remember(positionKey) { mutableStateOf(CopyGridRows("", pane.items, pane.topics)) }
                val rows = if (current) {
                    val next = if (topicList) CopyGridRows(topicQuery.trim(), emptyList(), topicResults)
                        else CopyGridRows(comicQuery.trim(), comics, emptyList())
                    SideEffect { last.value = next }
                    next
                } else last.value
                val query = rows.query
                val books = rows.books
                val topics = rows.topics.orEmpty()
                val savedGrid = remember(positions, positionKey) { positions.positionFor(positionKey) }
                // Typing a long name must not evict the unfiltered catalogue's scroll position.
                val resultGrid = when {
                    topicList -> filteredTopicsGrid ?: savedGrid
                    query.isEmpty() -> savedGrid
                    else -> key(positionKey, query) { rememberLazyGridState() }
                }
                val initial = books == null || rows.topics == null ||
                    pane.loading && (if (topicList) pane.topics.isEmpty() else pane.items.isEmpty())
                val unavailable = pane.error != null && pane.topics.isEmpty() && pane.items.isEmpty()
                val grid = if (initial || unavailable) remember(positionKey) { LazyGridState() } else resultGrid
                val list = layout == 2 && !topicList
                val compact = layout == 1 && !topicList
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val indexed = list && fitsDesktopIndex(maxWidth)
                    val gap = when {
                        desktop && !compact -> 16.dp
                        desktop -> 12.dp
                        compact -> 8.dp
                        else -> 10.dp
                    }
                    val minimum = when {
                        topicList -> 286.dp
                        desktop -> if (compact) 128.dp else 164.dp
                        compact -> 76.dp
                        else -> 98.dp
                    }
                    val limit = when {
                        topicList -> 5
                        desktop -> if (compact) 16 else 12
                        compact -> 8
                        else -> 6
                    }
                    val columns = if (list) 1 else MangaLayout.columns(maxWidth, limit, minimum * scale, gap, inset)
                    if (desktop && query.isEmpty() && !finding) {
                        val tail = remember(pane.items, topics, topicList) {
                            if (topicList) browsePageTail(topics) { "topic:" + it.path }
                            else browsePageTail(pane.items) { "comic:" + it.id }
                        }
                        BrowseGridPagination(grid, positionKey, pane.updatedAt, if (topicList) topics.size else pane.items.size,
                            tail, if (topicList) "copy-topic" else "copy-comic",
                            enabled = paneActive && actionsId == null && pane.hasMore && !pane.loading &&
                                !pane.refreshing && !pane.loadingMore && pane.error == null && pane.failedPage == null,
                            fillViewport = false, onMore = loadNext)
                    }
                    val gestures = paneActive && actionsId == null && !initial && !pane.loading
                    val pull = rememberBottomPullLoadState(
                        key = grid, enabled = !desktop && gestures && pane.hasMore && !pane.refreshing && pane.error == null,
                        loading = pane.loadingMore, canScrollForward = { grid.canScrollForward },
                        onLoadMore = loadNext,
                        actionLabel = if (topicList) "加载更多专题" else "加载更多漫画",
                    )
                    MotionRefreshBox(enabled = !desktop && gestures && !pane.loadingMore && !finding,
                        refreshing = !desktop && pane.refreshing, indicatorTop = 4.dp, showRefreshingIndicator = false,
                        actionLabel = if (topicList) "刷新专题" else "刷新漫画",
                        onRefresh = { if (ownsPage()) controller.refresh() }) {
                        LazyVerticalGrid(columns = GridCells.Fixed(columns), state = grid,
                            modifier = Modifier.fillMaxSize().motionInputGate(paneActive)
                                .then(if (desktop) Modifier else Modifier.bottomPullLoad(pull))
                                .dismissSearchKeyboardOnScroll(paneActive && (topicList || finding))
                                .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Bottom)),
                            contentPadding = PaddingValues(start = inset, end = inset, top = if (list) 4.dp else 12.dp,
                                bottom = 28.dp),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalArrangement = Arrangement.spacedBy(when {
                                list -> 0.dp
                                topicList -> 20.dp
                                compact -> 8.dp
                                else -> 12.dp
                            })) {
                            pane.topic?.takeUnless { current && query.isNotEmpty() }?.let { topic ->
                                item(key = "topic-heading", span = { GridItemSpan(maxLineSpan) }) {
                                    CopyTopicHeading(topic, repository, paneActive)
                                }
                            }
                            if (initial) {
                                item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                                    QuietLoading(when {
                                        topicList && topicResults == null -> "正在查找已加载专题…"
                                        books == null -> "正在查找已加载漫画…"
                                        topicList -> "正在读取专题…"
                                        else -> "正在读取漫画…"
                                    })
                                }
                            } else {
                                if (topicList) items(topics, key = { "topic:" + it.path },
                                    contentType = { "copy-topic" }) { topic ->
                                    CopyTopicRow(topic, repository, paneActive) {
                                        releaseInput()
                                        if (controller.state.value.contentKey == positionKey) controller.openTopic(topic)
                                    }
                                } else items(books.orEmpty(), key = { "comic:" + it.id },
                                    contentType = { "copy-comic" }) { manga ->
                                    Box {
                                        val open = { if (paneActive) { releaseInput(); onOpen(manga) } }
                                        val placement = "copy-explore-${pane.contentKey}"
                                        val favorite = isFavorite(manga)
                                        val record = progress[manga.sourceId to manga.id]
                                        val continueBook: () -> Unit = {
                                            if (record != null && liveActive && controller.state.value.contentKey == positionKey) {
                                                releaseInput()
                                                onContinue(record)
                                            }
                                        }
                                        val showRatings: () -> Unit = {
                                            if (liveActive && controller.state.value.contentKey == positionKey) {
                                                releaseInput()
                                                ratings = manga
                                            }
                                        }
                                        val menuOpen = paneActive && actionsId == manga.id
                                        val commands = if (desktop || menuOpen) buildList<DesktopMenuAction> {
                                            add(DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList, onClick = open))
                                            if (record != null) add(DesktopMenuAction("续读 · " + record.phoneResumeLocation(),
                                                icon = Icons.Outlined.PlayArrow, onClick = continueBook))
                                            add(DesktopMenuAction("查看各站评分", icon = Icons.Outlined.StarOutline, onClick = showRatings))
                                            add(desktopShelfAction(favorite, "加入本机书架", "移出本机书架") {
                                                if (liveActive) onToggleFavorite(manga)
                                            })
                                            if (manga.title.isNotBlank()) add(DesktopMenuAction("复制作品名",
                                                icon = Icons.Outlined.ContentCopy) {
                                                if (liveActive) copyMediaName(context, manga.title)
                                            })
                                            val author = manga.authors.firstOrNull(String::isNotBlank)?.trim()
                                            if (author != null && !finding) add(DesktopMenuAction("本页查找 · $author",
                                                icon = Icons.Outlined.Search) {
                                                if (liveActive && controller.state.value.contentKey == positionKey) {
                                                    releaseInput()
                                                    requestInput = false
                                                    comicQuery = author
                                                    editing = true
                                                }
                                            })
                                        } else emptyList()
                                        DesktopBrowseActions(commands, paneActive) {
                                            if (indexed) DesktopBrowseIndexRow(manga, repository, placement, saved = favorite,
                                                detail = {
                                                    if (record != null) CopyResumeAction(record, paneActive, continueBook)
                                                    else DesktopIndexNote(manga.latestChapter.ifBlank { "—" })
                                                },
                                                figure = { MangaMetricBadges(manga, compact = true, plain = true,
                                                    showMore = false, onExpand = showRatings) },
                                                onLongClick = { if (paneActive) actionsId = manga.id }, onOpen = open)
                                            else if (list) CopyCompactRow(manga, repository, placement, favorite, open,
                                                record, paneActive, continueBook, showRatings) {
                                                if (paneActive) actionsId = manga.id
                                            }
                                            else Column(Modifier.fillMaxWidth()) {
                                                CoverTile(manga, repository, dense = compact || !desktop,
                                                    narrow = compact || !desktop && columns >= 4,
                                                    placement = placement, desktopCatalogue = desktop, saved = favorite,
                                                    reserveTitle = false, showMetrics = false,
                                                    onLongClick = { if (paneActive) actionsId = manga.id }, onClick = open)
                                                if (record != null) key(record.chapterId, record.updatedAt) {
                                                    CopyResumeAction(record, paneActive, continueBook)
                                                } else CopyCatalogMetrics(manga, paneActive, showRatings)
                                            }
                                        }
                                        AnchoredActionMenu(menuOpen, commands,
                                            onDismiss = { actionsId = null }, backdrop = backdrop)
                                    }
                                }
                                val empty = if (topicList) topics.isEmpty() else books.isNullOrEmpty()
                                if (empty && pane.error == null) item(key = "empty",
                                    span = { GridItemSpan(maxLineSpan) }) {
                                    EmptyMessage(
                                        if (query.isEmpty()) "暂无内容" else if (topicList) "已加载专题中没有匹配项" else "已加载漫画中没有匹配项",
                                        if (query.isNotEmpty()) {
                                            if (pane.hasMore) "继续加载后会保留关键词，自动查找新增内容。" else "可以修改或清除关键词。"
                                        } else if (pane.hasMore) "还有后续页面，可以继续加载。"
                                        else "拷贝暂时没有返回内容，可以稍后刷新。",
                                    )
                                }
                                item(key = "page-footer", span = { GridItemSpan(maxLineSpan) }) {
                                    if (!desktop && pane.error == null && (pane.loadingMore || pull.progress > 0f)) {
                                        Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                                            BottomPullLoadIndicator(pull)
                                        }
                                    } else CopyExploreFooter(pane, empty, paneActive,
                                        onRetry = { if (ownsPage()) controller.retry() }, onMore = loadNext)
                                }
                            }
                        }
                    }
                    if (desktop) DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(7.dp))
                }
            }
        }

        ratings?.let { work -> DetailRatingSheet(work, backdrop) { ratings = null } }
        CopyDirectoryDialog(visible = directoryOpen && active, state = state,
            backdrop = backdrop, onDismiss = { directoryOpen = false; releaseInput() },
            onChoose = { selection ->
                if (active && directoryOpen && controller.state.value.contentKey == state.contentKey) {
                    controller.applyCatalogFilters(selection)
                    directoryOpen = false
                    releaseInput()
                }
            },
            onRetry = { if (active) controller.refreshDirectory() })
    }
}

private data class CopyGridRows(val query: String, val books: List<Manga>?, val topics: List<CopyTopic>?)

private val copyLayouts = listOf("标准", "紧凑", "列表")

@Composable
private fun CopyExploreHeader(
    state: CopyExploreState, backdrop: HazeState, active: Boolean, inset: Dp, layout: Int,
    query: String, matches: Int?, finding: Boolean, onFind: () -> Unit, onFinish: () -> Unit,
    requestInput: Boolean, onFocused: () -> Unit, onBack: () -> Unit, onSection: (CopyExploreSection) -> Unit,
    onLayout: (Int) -> Unit, onQuery: (String) -> Unit, onRefresh: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val topics = state.section == CopyExploreSection.TOPICS && state.topic == null
    val sections: @Composable (Modifier) -> Unit = { modifier ->
        MotionTabs(state.section.ordinal, listOf("分类", "专题"), { onSection(CopyExploreSection.entries[it]) },
            modifier = modifier, enabled = active, controlHeight = 46.dp, fontSize = 15.sp,
            treatment = MotionTabTreatment.Underline, foreground = colors.primary,
            indicator = colors.primary, selectedFontWeight = FontWeight.SemiBold)
    }
    val keyword: @Composable (Modifier) -> Unit = { modifier ->
        val requester = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        CatalogueKeywordField(query, onQuery, if (topics) "专题名称、日期或拼音" else "书名、作者或拼音",
            active, modifier, requester)
        LaunchedEffect(active, requestInput) {
            if (active && requestInput) {
                if (requester.requestFocus() && platformKind == PlatformKind.ANDROID) keyboard?.show()
                onFocused()
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = (inset - 10.dp).coerceAtLeast(4.dp))) {
        val roomy = maxWidth >= 748.dp * scale
        val overflow = maxWidth < 490.dp * scale
        val showCount = maxWidth >= 622.dp * scale
        val showFindCount = maxWidth >= 48.dp + 338.dp * scale
        val count = when {
            matches == null -> "查找中…"
            finding && query.isNotBlank() && topics -> "$matches / ${state.topics.size} 个专题"
            finding && query.isNotBlank() -> "$matches / ${state.items.size} 部"
            topics -> "$matches 个专题"
            else -> "${state.items.size} 部"
        }
        val showTitle = maxWidth >= 132.dp + 208.dp * scale
        val tabsFit = maxWidth >= 132.dp + 104.dp * scale
        val refreshable = active && !state.loading && !state.refreshing && !state.loadingMore
        val searchLabel = if (topics) "查找已加载专题" else "查找已加载漫画"
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            if (finding) {
                MotionIconButton(onFinish, Modifier.size(44.dp), enabled = active, tooltip = "退出查找") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "退出查找", Modifier.size(21.dp))
                }
                keyword(Modifier.weight(1f).semantics { if (!showFindCount) stateDescription = count })
                if (showFindCount) Text(count, Modifier.width(144.dp * scale).padding(horizontal = 10.dp),
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                return@Row
            }
            val backLabel = if (state.topic != null) "返回专题目录" else "返回"
            MotionIconButton(onBack, Modifier.size(44.dp), enabled = active, tooltip = backLabel) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, backLabel, Modifier.size(21.dp))
            }
            if (showTitle) {
                Column(Modifier.width((if (roomy) 116.dp else 94.dp) * scale).padding(end = 6.dp)) {
                    Text("拷贝漫画", Modifier.semantics { heading() }, style = if (roomy) browseTitleStyle(20.sp, 27.sp)
                        else browseTitleStyle(17.sp, 23.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.section == CopyExploreSection.CATALOG) state.selection.original?.let {
                        Text("原作 · ${it.name}", style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            color = colors.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (tabsFit) {
                sections(Modifier.width((if (roomy) 152.dp else 110.dp) * scale))
                Spacer(Modifier.weight(1f))
            } else CopyChoiceMenu("拷贝漫画", listOf("分类", "专题"), state.section.ordinal, active,
                backdrop, Modifier.weight(1f)) { onSection(CopyExploreSection.entries[it]) }
            if (showCount) {
                Text(count, Modifier.width((if (topics) 124.dp else 92.dp) * scale)
                    .padding(end = 12.dp).semantics { contentDescription = "已加载$count" },
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!topics && !overflow) {
                MotionTabs(layout, copyLayouts, onLayout, modifier = Modifier.width((if (roomy) 186.dp else 148.dp) * scale),
                    enabled = active, controlHeight = 38.dp, fullWidthIndicator = true, indicatorHeight = 32.dp,
                    treatment = MotionTabTreatment.Soft, indicator = colors.primary.copy(alpha = .12f),
                    foreground = colors.primary, selectedFontWeight = FontWeight.SemiBold)
            }
            MotionIconButton(onFind, Modifier.size(44.dp), enabled = active, tooltip = searchLabel) {
                Icon(Icons.Outlined.Search, searchLabel, Modifier.size(20.dp))
            }
            if (overflow && !topics) {
                var more by remember(active, state.contentKey) { mutableStateOf(false) }
                Box {
                    MotionIconButton({ more = !more }, Modifier.size(44.dp).semantics {
                        stateDescription = if (more) "已展开" else "已收起"
                    }, enabled = active, tooltip = "切换视图或刷新") {
                        if (state.refreshing) MotionBusyIndicator(Modifier.size(17.dp)
                            .semantics { contentDescription = "正在刷新" }, strokeWidth = 1.5.dp)
                        else Icon(Icons.Outlined.MoreHoriz, "切换视图或刷新", Modifier.size(21.dp))
                    }
                    AnchoredActionMenu(more && active, copyLayouts.mapIndexed { index, label ->
                        ActionMenuEntry("${label}视图", selected = index == layout, icon = when (index) {
                            2 -> Icons.Outlined.ViewList
                            1 -> Icons.Outlined.Apps
                            else -> Icons.Outlined.GridView
                        }) { if (active) onLayout(index) }
                    } + ActionMenuEntry("刷新当前内容", enabled = refreshable, icon = Icons.Outlined.Refresh) {
                        if (refreshable) onRefresh()
                    }, onDismiss = { more = false }, backdrop = backdrop)
                }
            } else MotionIconButton(onRefresh, Modifier.size(44.dp), enabled = refreshable, tooltip = "刷新当前内容") {
                if (state.refreshing) MotionBusyIndicator(Modifier.size(18.dp)
                    .semantics { contentDescription = "正在刷新，保留当前内容" }, strokeWidth = 1.5.dp)
                else Icon(Icons.Outlined.Refresh, "刷新当前内容", Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun CopyChoiceMenu(
    title: String, options: List<String>, current: Int, enabled: Boolean, backdrop: HazeState,
    modifier: Modifier, onChoose: (Int) -> Unit,
) {
    val active = enabled && options.isNotEmpty()
    var expanded by remember(active) { mutableStateOf(false) }
    val caption = options.getOrNull(current) ?: title
    val label = "$title，当前$caption"
    val colors = MaterialTheme.colorScheme
    Box(modifier.semantics { stateDescription = if (expanded) "已展开" else "已收起" }) {
        MotionTextButton({ expanded = !expanded }, Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .semantics { contentDescription = label }, enabled = active,
            colors = ButtonDefaults.textButtonColors(contentColor = if (expanded) colors.primary else colors.onSurface),
            contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(caption, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.padding(start = 3.dp).size(15.dp))
        }
        AnchoredActionMenu(expanded, options.mapIndexed { index, option ->
            ActionMenuEntry(option, selected = index == current) { if (active && index != current) onChoose(index) }
        }, onDismiss = { expanded = false }, backdrop = backdrop)
    }
}

/** Only complete choices go on the page. The full directory stays in one fixed action.
 * Use the same measured slots for text, hit testing and the moving selection. */
@Composable
private fun CopyThemeChoices(
    labels: List<String>, selected: Int, active: Boolean, backdrop: HazeState,
    modifier: Modifier, onSelect: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp)
    val widths = rememberTabLabelPixels(labels, style.fontSize, FontWeight.SemiBold, FontWeight.Medium, style)
    val cells = remember(widths, density) {
        with(density) { widths.map { maxOf(44.dp, it.toDp() + 20.dp) } }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val room = maxWidth
        val visible = remember(cells, room, selected) {
            val indices = mutableListOf<Int>()
            var remaining = room
            // Reserve the applied theme first, even if it came from the full directory.
            if (selected > 0) {
                remaining -= cells[selected]
                indices.add(selected)
            }
            for (index in cells.indices) {
                if (index == selected && selected > 0) continue
                if (cells[index] > remaining) continue
                remaining -= cells[index]
                indices.add(index)
            }
            indices.sorted()
        }
        if (visible.size < 2 || visible.first() != 0) {
            CopyChoiceMenu("题材", labels, selected, active, backdrop, Modifier.fillMaxWidth(), onSelect)
        } else {
            val titles = remember(visible, labels) { visible.map { labels[it] } }
            val minimum = visible.fold(0.dp) { total, i -> total + cells[i] }
            val gap = ((room - minimum) / visible.size).coerceIn(0.dp, 12.dp)
            val sizes = remember(visible, widths, cells, gap) {
                TabMeasurements(visible.map { widths[it] }, visible.map { cells[it] + gap })
            }
            MotionTabs(visible.indexOf(selected), titles, { i -> if (active) onSelect(visible[i]) },
                modifier = Modifier.width(minimum + gap * visible.size), enabled = active,
                controlHeight = 44.dp, fontSize = style.fontSize, indicatorHeight = with(density) {
                    maxOf(32.dp, style.lineHeight.toDp() + 8.dp)
                }, treatment = MotionTabTreatment.Soft, foreground = colors.primary,
                indicator = colors.primary.copy(alpha = .11f), selectedFontWeight = FontWeight.SemiBold,
                measurements = sizes, tooltips = titles, itemContent = { index, current, ink ->
                    Text(titles[index], color = ink, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium)
                })
        }
    }
}

@Composable
private fun CopyCatalogControls(
    state: CopyExploreState, controller: CopyExploreController, backdrop: HazeState, active: Boolean,
    inset: Dp, onDirectory: () -> Unit,
) {
    val selection = state.selection
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val choices = remember(state.directory.themes, state.themes, selection.theme) {
        val quick = (state.directory.themes.asSequence() + state.themes.asSequence())
            .filter { it.path.isNotBlank() && it.name.isNotBlank() && copyConventionNumber(it) == null }
            .distinctBy(MangaTag::path).take(11).toList()
        val current = selection.theme
        listOf<MangaTag?>(null) + if (current != null && quick.none { it.path == current.path })
            listOf(current) + quick else quick
    }
    val selected = choices.indexOfFirst { it?.path == selection.theme?.path }.coerceAtLeast(0)
    val captions = remember(choices) { choices.map { it?.name ?: "全部" } }
    val scopes = remember(state.directory.scopes) { listOf<MangaTag?>(null) + state.directory.scopes }
    val orders = state.directory.orderings
    val applied = listOfNotNull(selection.theme?.name, selection.scope?.name,
        selection.original?.let { "原作 · ${it.name}" },
        if (selection.ordering != CopyCatalogSelection().ordering)
            orders.firstOrNull { it.path == selection.ordering }?.name ?: "自定排序" else null)
    val issue = state.directoryIssue() != null
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = inset)) {
        val wide = maxWidth >= 688.dp * scale
        val condensed = maxWidth < 184.dp * scale + 116.dp
        val showPins = maxWidth >= 100.dp + 76.dp * scale
        val showChoices = maxWidth >= 60.dp + 72.dp * scale && choices.size > 1
        val label = when {
            issue -> "筛选"
            applied.isEmpty() -> "筛选"
            else -> "筛选 · ${applied.size}"
        }
        val description = "全部题材、展会与筛选" + (if (issue) "，目录更新失败，可进入重试" else "") +
            if (applied.isEmpty()) "" else "，已选" + applied.joinToString("、")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Fixed trailing controls leave the same viewport while loading or clearing a filter.
            if (showChoices) {
                CopyThemeChoices(captions, selected, active, backdrop, Modifier.weight(1f)) { index ->
                    if (active) controller.selectTheme(choices[index])
                }
                Spacer(Modifier.width(4.dp))
            }
            if (showPins) {
                CopyQuickFilters(state, active, backdrop, controller::applyCatalogFilters, onDirectory)
            }
            val filterBounds = when {
                !showChoices -> Modifier.weight(1f)
                condensed -> Modifier.width(44.dp)
                else -> Modifier.width(28.dp + 76.dp * scale)
            }
            MotionTextButton(onDirectory, filterBounds.heightIn(min = 44.dp).semantics { contentDescription = description },
                enabled = active, colors = ButtonDefaults.textButtonColors(contentColor = when {
                    issue -> colors.error
                    applied.isNotEmpty() -> colors.primary
                    else -> colors.onSurface
                }), contentPadding = PaddingValues(horizontal = 4.dp)) {
                if (state.directoryLoading) MotionBusyIndicator(Modifier.size(16.dp)
                    .semantics { contentDescription = "正在读取分类目录" }, strokeWidth = 1.5.dp)
                else Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
                if (!condensed || !showChoices) Text(
                    if (!showChoices) applied.joinToString(" · ").ifBlank { "全部筛选" } else label,
                    Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (wide) {
                val width = Modifier.width(104.dp * scale)
                CopyChoiceMenu("漫画范围", scopes.map { it?.name ?: "全部范围" },
                    scopes.indexOfFirst { it?.path == selection.scope?.path }, active && scopes.size > 1,
                    backdrop, width) { controller.applyScopeAndOrdering(scopes[it], selection.ordering) }
                CopyChoiceMenu("排序", orders.map { it.name }, orders.indexOfFirst { it.path == selection.ordering },
                    active, backdrop, width) { controller.applyScopeAndOrdering(selection.scope, orders[it].path) }
                MotionIconButton(controller::resetFilters, Modifier.size(44.dp), enabled = active && applied.isNotEmpty(),
                    tooltip = "重置全部分类筛选") {
                    Icon(Icons.Outlined.RestartAlt, "重置全部分类筛选", Modifier.size(18.dp),
                        tint = if (applied.isNotEmpty()) colors.primary else colors.onSurface.copy(alpha = .32f))
                }
            }
        }
    }
}

/** Keep the whole caption actionable even while the first remote score is still pending. */
@Composable
private fun CopyCatalogMetrics(manga: Manga, active: Boolean, onOpen: () -> Unit) {
    val metrics = observedMangaMetrics(manga)
    val hasScore = metrics.any { metric -> metric.score?.let { it.isFinite() && it > 0 } == true }
    val hasHeat = manga.popularity != null || manga.rank == null && (
        manga.totalPopularity != null || metrics.any { it.sourceId == "copy" && it.popularity != null })
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val interaction = remember(manga.id) { MutableInteractionSource() }
    val desktop = platformKind == PlatformKind.DESKTOP
    Box(Modifier.fillMaxWidth().heightIn(min = if (desktop) 32.dp else 44.dp)
        .clickable(interactionSource = interaction, indication = null, enabled = active, role = Role.Button,
            onClickLabel = "查看《${manga.title}》各站评分", onClick = onOpen)
        .motionPress(interaction, enabled = active), contentAlignment = Alignment.CenterStart) {
        if (hasScore || hasHeat) SourceMetricBadges(manga.id, metrics, foreground = ink,
            popularity = manga.popularity, totalPopularity = manga.totalPopularity, periodHeat = manga.rank != null,
            compact = true, maxScores = 1, showMore = false, plain = true)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Outlined.StarOutline, null, Modifier.size(16.dp), tint = ink)
            Text("各站评分", color = ink, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CopyResumeAction(record: ReadingProgress, enabled: Boolean, onContinue: () -> Unit) {
    val interaction = remember(record.manga.id, record.chapterId) { MutableInteractionSource() }
    val ink = MaterialTheme.colorScheme.primary
    val label = record.phoneResumeLocation()
    Column(Modifier.fillMaxWidth().heightIn(min = 44.dp)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            enabled = enabled, onClickLabel = "续读《${record.manga.title}》，$label", onClick = onContinue)
        .motionPress(interaction, enabled = enabled).padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp), tint = ink)
            Text(mangaNumberText(label), Modifier.weight(1f), color = ink, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        detailReadingFraction(record)?.let { fraction ->
            ManagementProgressTrack(fraction, "本章阅读进度", ink, Modifier.fillMaxWidth().height(2.dp), interpolateSteps = false)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CopyCompactRow(
    manga: Manga, repository: MangaRepository, placement: String, saved: Boolean, onOpen: () -> Unit,
    record: ReadingProgress?, active: Boolean, onContinue: () -> Unit, onRatings: () -> Unit, onManage: () -> Unit,
) {
    val interaction = remember(manga.id) { MutableInteractionSource() }
    val transition = LocalMangaCoverTransition.current
    Row(Modifier.fillMaxWidth().catalogueRowFeedback(interaction).browseIntentWarmup(manga, repository, interaction)
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "查看${manga.title}", onLongClickLabel = "漫画操作", onLongClick = onManage, onClick = {
                transition?.select?.invoke(MangaCoverKey(manga.id, placement))
                onOpen()
            })
        .motionPress(interaction).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        MangaCover(manga, repository, Modifier.size(64.dp, 94.dp).mangaSharedCover(manga.id, placement).mangaCoverCard(7.dp))
        Column(Modifier.weight(1f).padding(end = if (platformKind == PlatformKind.DESKTOP) 36.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DesktopCardTitle(manga.title, saved, 16.sp, 22.sp)
            if (manga.authors.isNotEmpty()) DesktopIndexNote(manga.authors.take(3).joinToString(" / "))
            if (record != null) CopyResumeAction(record, active, onContinue)
            else if (manga.latestChapter.isNotBlank()) DesktopIndexNote(manga.latestChapter)
            MangaMetricBadges(manga, compact = true, plain = true, showMore = false, onExpand = onRatings)
        }
    }
}

@Composable
private fun CopyDirectoryDialog(
    visible: Boolean,
    state: CopyExploreState,
    backdrop: HazeState,
    onDismiss: () -> Unit,
    onChoose: (CopyCatalogSelection) -> Unit,
    onRetry: () -> Unit,
) {
    val desktop = fitsDesktopIndex(LocalMangaWindow.current.width, 850.dp)
    MotionDialog(visible, onDismissRequest = onDismiss, maximumWidth = if (desktop) 792.dp else 560.dp,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        key(state.contentKey) {
            CopyFilterPanel(visible, state, backdrop, desktop, onDismiss, onChoose, onRetry)
        }
    }
}

@Composable
private fun CopyFilterPanel(
    visible: Boolean, state: CopyExploreState, backdrop: HazeState, desktop: Boolean,
    onDismiss: () -> Unit, onChoose: (CopyCatalogSelection) -> Unit, onRetry: () -> Unit,
) {
    val selected = state.selection
    val defaults = CopyCatalogSelection()
    // Only identifiers survive recreation. Refreshing counts must not overwrite a pending choice.
    var themePath by rememberSaveable { mutableStateOf(selected.theme?.path.orEmpty()) }
    var scopePath by rememberSaveable { mutableStateOf(selected.scope?.path.orEmpty()) }
    var order by rememberSaveable { mutableStateOf(selected.ordering) }
    var keepOriginal by rememberSaveable { mutableStateOf(selected.original != null) }
    var group by rememberSaveable {
        mutableIntStateOf(if (selected.theme?.let(::copyConventionNumber) != null) 1 else 0)
    }
    var themeQuery by rememberSaveable { mutableStateOf("") }
    var conventionQuery by rememberSaveable { mutableStateOf("") }
    val query = if (group == 1) conventionQuery else themeQuery
    val setQuery: (String) -> Unit = { if (group == 1) conventionQuery = it else themeQuery = it }
    val tags = remember(state.themes, state.directory.themes, state.selection.theme) {
        (state.themes + state.directory.themes + listOfNotNull(state.selection.theme)).distinctBy { it.path }
    }
    val conventions = remember(tags) {
        tags.filter { copyConventionNumber(it) != null }.sortedByDescending { copyConventionNumber(it) }
    }
    val ordinary = remember(tags) { tags.filter { copyConventionNumber(it) == null } }
    val all = if (group == 1) conventions else ordinary
    val themeLookup = group != 1 && query.isNotBlank()
    val simplifiedNames = remember(all, themeLookup) {
        if (themeLookup) all.map { simplifiedTagQuery(it.name) } else emptyList()
    }
    val matches = remember(all, query, themeLookup) {
        val text = query.trim()
        val simplified = simplifiedTagQuery(text)
        val resolved = if (themeLookup) copyTagForName(text, all)?.path else null
        all.filterIndexed { index, tag ->
            text.isEmpty() || tag.name.contains(text, true) || tag.path.contains(text, true) || tag.path == resolved ||
                (themeLookup && simplifiedNames[index].contains(simplified, ignoreCase = true))
        }
    }
    val scopes = remember(state.directory.scopes, selected.scope) {
        listOf<MangaTag?>(null) + (state.directory.scopes + listOfNotNull(selected.scope)).distinctBy { it.path }
    }
    val orders = state.directory.orderings
    val scopeIndex = scopes.indexOfFirst { it?.path.orEmpty() == scopePath }
    val orderIndex = orders.indexOfFirst { it.path == order }
    val theme = tags.firstOrNull { it.path == themePath }
    val original = selected.original.takeIf { keepOriginal }
    val valid = (themePath.isEmpty() || theme != null) && scopeIndex >= 0 &&
        (orderIndex >= 0 || order == selected.ordering || order == defaults.ordering)
    val draft = CopyCatalogSelection(theme, scopes.getOrNull(scopeIndex), order, original)
    val draftParts = listOfNotNull(theme?.name, draft.scope?.name, original?.name,
        if (order == defaults.ordering) null else orders.getOrNull(orderIndex)?.name ?: "自定排序")
    val summary = if (valid) draftParts.joinToString(" · ").ifEmpty { "全部题材" }
        else "选项已更新，请重选"
    val issue = state.directoryIssue()
    val themesGrid = rememberLazyGridState()
    val conventionsGrid = rememberLazyGridState()
    val grid = when {
        query.isNotBlank() -> remember(group, query.trim()) { LazyGridState() }
        group == 1 -> conventionsGrid
        else -> themesGrid
    }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.padding(horizontal = 12.dp)) {
        val directoryWidth = maxWidth
        val short = maxHeight < 338.dp * scale
        val scrollOptions = short || maxHeight < 560.dp * scale
        val showCount = directoryWidth >= 340.dp * scale
        val inlineGroup = short && directoryWidth >= 92.dp + 216.dp * scale
        val compactFooter = directoryWidth < 314.dp * scale
        val iconApply = directoryWidth < 100.dp + 76.dp * scale
        val columnCount = MangaLayout.columns(directoryWidth, if (desktop) 5 else 3, 128.dp * scale, 4.dp, 14.dp)
        val height = minOf(maxHeight, 650.dp)
        val options: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CopyChoiceMenu("漫画范围", scopes.map { it?.name ?: "全部范围" }, scopeIndex,
                    visible && scopes.size > 1, backdrop, Modifier.weight(1f)) { scopePath = scopes[it]?.path.orEmpty() }
                CopyChoiceMenu("排序", orders.map { it.name }, orderIndex, visible, backdrop, Modifier.weight(1f)) {
                    order = orders[it].path
                }
            }
            if (original != null) MotionTextButton({ keepOriginal = false }, Modifier.fillMaxWidth(),
                enabled = visible, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("原作 · ${original.name}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.Close, "移除原作条件", Modifier.size(16.dp))
            }
            if (issue != null) CopyExploreNotice("部分筛选项未更新", issue, visible, onRetry)
        }
        FloatingPanel(Modifier.fillMaxWidth().height(height), backdrop, cornerRadius = 24.dp) {
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = if (short) 0.dp else 12.dp)
                .semantics { paneTitle = "分类筛选" }) {
                val close: @Composable () -> Unit = {
                    MotionIconButton(onDismiss, Modifier.size(44.dp), enabled = visible, tooltip = "放弃修改并关闭") {
                        Icon(Icons.Outlined.Close, "放弃修改并关闭", Modifier.size(20.dp))
                    }
                }
                val tabs: @Composable (Modifier) -> Unit = { bounds ->
                    MotionTabs(group, listOf("题材", "展会"), { if (visible) group = it },
                        modifier = bounds, controlHeight = 44.dp, fontSize = 14.sp, enabled = visible,
                        treatment = MotionTabTreatment.Underline, indicator = colors.primary,
                        foreground = colors.primary, selectedFontWeight = FontWeight.SemiBold)
                }
                if (!short) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { tabs(Modifier.width(160.dp * scale)) }
                    if (state.directoryLoading) MotionBusyIndicator(Modifier.size(16.dp)
                        .semantics { contentDescription = "正在读取分类目录" }, strokeWidth = 1.5.dp)
                    else if (showCount) DesktopIndexNote(if (query.isBlank()) "共 ${all.size} 项" else "匹配 ${matches.size} 项")
                    close()
                }
                // The field keeps its composition and input connection when the keyboard shortens the dialog.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (inlineGroup) CopyChoiceMenu("目录", listOf("题材", "展会"), group, visible,
                        backdrop, Modifier.width(78.dp * scale)) { group = it }
                    CatalogueKeywordField(query, setQuery, if (group == 1) "查找展会名称或编号" else "查找题材名称",
                        visible, Modifier.weight(1f).padding(vertical = if (short) 0.dp else 6.dp))
                    if (short) close()
                }
                if (!scrollOptions) options()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    key(grid) {
                        LazyVerticalGrid(columns = GridCells.Fixed(columnCount), state = grid,
                            modifier = Modifier.fillMaxSize().dismissSearchKeyboardOnScroll(visible),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            contentPadding = PaddingValues(end = if (desktop) 8.dp else 0.dp, bottom = 8.dp)) {
                            if (short && !inlineGroup) item(key = "directory-tabs", span = { GridItemSpan(maxLineSpan) }) {
                                tabs(Modifier.fillMaxWidth())
                            }
                            if (scrollOptions && (!short || query.isBlank())) item(key = "options", span = { GridItemSpan(maxLineSpan) }) {
                                Column(Modifier.fillMaxWidth()) { options() }
                            }
                            if (query.isBlank()) item(key = "all") {
                                CopyDirectoryChoice("不限题材", null, themePath.isEmpty(), visible) { themePath = "" }
                            }
                            items(matches, key = { "tag:" + it.path }) { tag ->
                                CopyDirectoryChoice(tag.name, tag.count, themePath == tag.path, visible) {
                                    themePath = if (themePath == tag.path) "" else tag.path
                                }
                            }
                            if (matches.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                                Text(when {
                                    state.directoryLoading -> "正在读取…"
                                    query.isNotBlank() -> "没有匹配的名称，试试更短的关键词"
                                    issue != null -> "目录未能读取，请重试"
                                    else -> "当前目录没有这一类标签"
                                }, Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant)
                            }
                        }
                        if (desktop) DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val reset: () -> Unit = {
                        themePath = ""
                        scopePath = ""
                        order = defaults.ordering
                        keepOriginal = false
                    }
                    val canReset = visible && (!valid || draft != defaults)
                    if (compactFooter) MotionIconButton(reset, Modifier.size(44.dp), enabled = canReset, tooltip = "重置全部筛选") {
                        Icon(Icons.Outlined.RestartAlt, "重置全部筛选", Modifier.size(19.dp))
                    } else MotionTextButton(reset, enabled = canReset) { Text("重置") }
                    // Never remove the pending selection just because the keyboard came up.
                    // Keep both commands reachable; the applied value only changes on confirm.
                    val shortSummary = when {
                        !valid -> "请重选"
                        draftParts.size > 1 && compactFooter -> "${draftParts.first()} 等 ${draftParts.size} 项"
                        else -> summary
                    }
                    Text(shortSummary, Modifier.weight(1f).padding(horizontal = if (compactFooter) 4.dp else 8.dp)
                        .semantics { contentDescription = summary }, style = MaterialTheme.typography.bodySmall,
                        maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis,
                        color = if (valid) colors.onSurfaceVariant else colors.error)
                    MotionButton({ if (visible && valid) onChoose(draft) }, enabled = visible && valid,
                        modifier = Modifier.heightIn(min = 44.dp).semantics { stateDescription = summary },
                        contentPadding = PaddingValues(horizontal = if (compactFooter) 10.dp else 16.dp, vertical = 9.dp)) {
                        if (iconApply) Icon(Icons.Outlined.Check, "应用筛选", Modifier.size(19.dp))
                        else Text(if (!valid) "请重选" else if (compactFooter) "应用" else "应用筛选", maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun CopyExploreState.directoryIssue(): String? = when {
    directoryLoading -> null
    directoryError != null -> directoryError
    directory.orderings.isEmpty() -> "排序选项暂未读取，点右侧按钮重试"
    directory.scopes.isEmpty() -> "漫画范围暂未读取，点右侧按钮重试"
    else -> null
}

@Composable
private fun CopyDirectoryChoice(
    name: String,
    count: Int?,
    chosen: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    MotionTextButton(onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
            selected = chosen
            contentDescription = name + (count?.let { "，$it 部" } ?: "")
        },
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (chosen) colors.primary.copy(alpha = .10f) else Color.Transparent,
            contentColor = if (chosen) colors.primary else colors.onSurface),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
        // A check never takes space from the label after a tap. Keep both lines and the count in place.
        Box(Modifier.width(17.dp), contentAlignment = Alignment.CenterStart) {
            if (chosen) Icon(Icons.Outlined.Check, null, Modifier.size(13.dp))
        }
        Text(name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium)
        if (count != null) Text(count.toString(), Modifier.padding(start = 5.dp),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = mangaMetricValueStyle(), color = colors.onSurfaceVariant)
    }
}

@Composable
private fun CopyTopicRow(topic: CopyTopic, repository: MangaRepository, active: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    MotionTextButton(onClick = { if (active) onClick() },
        modifier = Modifier.fillMaxWidth(), enabled = active,
        colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface),
        contentPadding = PaddingValues(0.dp), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (topic.coverUrl.isNotBlank()) CopyTopicCover(topic, repository,
                Modifier.fillMaxWidth().aspectRatio(3.1f).mangaCoverCard(12.dp, shadowRadius = 8.dp))
            Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(topic.title, style = browseTitleStyle(19.sp, 25.sp), color = colors.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val caption = topic.brief.ifBlank { topic.period }
                if (caption.isNotBlank()) Text(copyTopicPlainText(caption), style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (topic.date.isNotBlank()) Text(topic.date.substringBefore('T').substringBefore(' '),
                    style = mangaMetricValueStyle(), color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CopyTopicHeading(topic: CopyTopic, repository: MangaRepository, active: Boolean) {
    val colors = MaterialTheme.colorScheme
    val description = remember(topic.intro, topic.brief) { copyTopicPlainText(topic.intro.ifBlank { topic.brief }) }
    var expanded by rememberSaveable(topic.path) { mutableStateOf(false) }
    var descriptionOverflows by remember(description) { mutableStateOf(false) }
    val motion = LocalMotionEnabled.current
    val disclosure = animateFloatAsState(if (expanded) 1f else 0f,
        if (motion) spring(MangaMotion.PressDamping, MangaMotion.PressStiffness) else snap(), label = "topic-disclosure")
    val caption: @Composable () -> Unit = {
        SelectionContainer {
            Column(Modifier.animateContentSize(if (motion)
                spring(MangaMotion.NavigationDamping, MangaMotion.GestureStiffness) else snap()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(topic.title, Modifier.semantics { heading() }, style = browseTitleStyle(23.sp, 30.sp))
                if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant, maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) descriptionOverflows = it.hasVisualOverflow })
            }
        }
        if (expanded || descriptionOverflows) MotionTextButton(onClick = { if (active) expanded = !expanded },
            enabled = active, contentPadding = PaddingValues(horizontal = 0.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant)) {
            Text(if (expanded) "收起简介" else "展开简介", style = MaterialTheme.typography.labelSmall)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.padding(start = 4.dp).size(15.dp)
                .graphicsLayer { rotationZ = 180f * disclosure.value })
        }
        Text(listOf(topic.period, "拷贝专题顺序").filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp))
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (topic.coverUrl.isNotBlank() && fitsDesktopIndex(maxWidth, 620.dp)) {
            val artWidth = (maxWidth * .43f).coerceAtMost(450.dp)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
                CopyTopicCover(topic, repository, Modifier.width(artWidth).aspectRatio(2.8f)
                    .mangaCoverCard(6.dp, shadowRadius = 4.dp), scale = ContentScale.Fit)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { caption() }
            }
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (topic.coverUrl.isNotBlank()) CopyTopicCover(topic, repository,
                Modifier.fillMaxWidth().heightIn(max = 236.dp).aspectRatio(2.65f).mangaCoverCard(14.dp, shadowRadius = 9.dp))
            caption()
        }
    }
}

@Composable
private fun CopyExploreFooter(
    state: CopyExploreState,
    empty: Boolean,
    active: Boolean,
    onRetry: () -> Unit,
    onMore: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (state.error != null) {
            if (empty) EmptyMessage("暂时没能读取", state.error)
            else CopyExploreNotice("本次读取未完成", state.error,
                active && !state.refreshing && !state.loadingMore, onRetry)
            if (empty) MotionTextButton(onClick = { if (active) onRetry() },
                enabled = active && !state.loadingMore && !state.refreshing) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(17.dp))
                Text("重试", Modifier.padding(start = 6.dp))
            }
        } else if (state.loadingMore) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                MotionBusyIndicator(Modifier.size(17.dp), strokeWidth = 1.5.dp)
                Text("正在加载", Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (state.hasMore) MotionTextButton(onClick = { if (active) onMore() },
            enabled = active && !state.loading && !state.refreshing,
            modifier = Modifier.heightIn(min = 48.dp)) {
            Text("继续加载", style = MaterialTheme.typography.bodyMedium)
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(start = 6.dp).size(16.dp))
        }
    }
}

@Composable
private fun CopyExploreNotice(title: String, message: String, enabled: Boolean, onRetry: () -> Unit) {
    var expanded by remember(message) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MotionTextButton(onClick = { if (enabled) expanded = !expanded },
                enabled = enabled, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(15.dp))
            }
            MotionIconButton(onClick = { if (enabled) onRetry() }, modifier = Modifier.size(44.dp),
                enabled = enabled, tooltip = "重试") {
                Icon(Icons.Outlined.Refresh, "重试", Modifier.size(17.dp))
            }
        }
        if (expanded) Text(message, Modifier.heightIn(max = 86.dp).verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Topic artwork has its own referer; it never enters the comic identity/header pipeline. */
@Composable
private fun CopyTopicCover(topic: CopyTopic, repository: MangaRepository, modifier: Modifier,
    scale: ContentScale = ContentScale.Crop) {
    val context = LocalMangaContext.current
    val motion = LocalMotionEnabled.current
    val copy = when (repository) {
        is UnifiedMangaRepository -> repository.copy
        is CopyMangaRepository -> repository
        else -> null
    }
    val headers = if (topic.coverUrl.isNotBlank()) copy?.topicImageHeaders(topic.path) else null
    val request = remember(context, topic.coverUrl, headers, motion) {
        if (headers == null || topic.coverUrl.isBlank()) null else {
            val cacheKey = readerPageCacheKey(Page(0, topic.coverUrl), headers, "copy")
            ImageRequest.Builder(imagePlatformContext(context)).data(topic.coverUrl)
                .sourceNetwork("copy")
                .memoryCacheKey("copy-topic-cover:$cacheKey").diskCacheKey(cacheKey)
                .httpHeaders(NetworkHeaders.Builder().apply {
                    headers.forEach { (name, value) -> set(name, value) }
                }.build()).crossfade(if (motion) MangaMotion.Quick else 0).build()
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(25.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .35f))
        if (request != null) AsyncImage(model = request, contentDescription = null,
            contentScale = scale, modifier = Modifier.fillMaxSize())
    }
}

private val CopyConventionPattern = Regex("^C([0-9]+)$", RegexOption.IGNORE_CASE)
private fun copyConventionNumber(tag: MangaTag): Int? =
    (CopyConventionPattern.matchEntire(tag.path.trim()) ?: CopyConventionPattern.matchEntire(tag.name.trim()))
        ?.groupValues?.getOrNull(1)?.toIntOrNull()

private fun copyTopicPlainText(value: String): String = value
    .replace(Regex("(?i)<br\\s*/?>|</p>|</div>"), "\n")
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&#39;", "'").trim()

private const val CopyExplorePositionLimit = 24
private fun LinkedHashMap<String, LazyGridState>.positionFor(key: String): LazyGridState {
    val grid = remove(key) ?: LazyGridState()
    put(key, grid)
    while (size > CopyExplorePositionLimit) remove(keys.first())
    return grid
}
private val CopyExplorePositionsSaver = listSaver<LinkedHashMap<String, LazyGridState>, Any>(
    save = { positions -> positions.entries.flatMap { (key, state) ->
        listOf(key, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
    } },
    restore = { saved -> LinkedHashMap<String, LazyGridState>().apply {
        saved.chunked(3).takeLast(CopyExplorePositionLimit).forEach { entry ->
            if (entry.size == 3) put(entry[0] as String, LazyGridState(entry[1] as Int, entry[2] as Int))
        }
    } },
)
