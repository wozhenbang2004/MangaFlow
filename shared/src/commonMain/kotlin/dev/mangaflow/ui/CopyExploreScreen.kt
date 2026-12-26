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
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GridView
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
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.data.copyTagForName
import dev.mangaflow.experience.readerPageCacheKey
import dev.mangaflow.experience.sourceNetwork
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBackHandler
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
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
    modifier: Modifier = Modifier,
    active: Boolean = true,
    visitActive: Boolean = active,
    findRequest: Int = 0,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val backdrop = rememberHazeState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var directoryOpen by rememberSaveable { mutableStateOf(false) }
    var topicQuery by rememberSaveable { mutableStateOf("") }
    val browsingTopics = state.section == CopyExploreSection.TOPICS && state.topic == null
    // A topic directory query survives opening a topic. Searches inside a catalogue belong only
    // to that exact set of remote filters, and never change the controller's pagination cursor.
    var finding by key(state.contentKey) { rememberSaveable { mutableStateOf(false) } }
    var comicQuery by key(state.contentKey) { rememberSaveable { mutableStateOf("") } }
    val filteredTopicsGrid = if (topicQuery.isNotBlank())
        rememberSaveable(topicQuery.trim(), saver = LazyGridState.Saver) { LazyGridState() } else null
    var requestInput by remember(state.contentKey) { mutableStateOf(false) }
    val terms = remember(comicQuery) { readingTerms(comicQuery) }
    val comics = rememberReadingMatches(state.items, terms, keepPrevious = false) {
        it.readingSearchText(it.latestChapter)
    }
    var layout by rememberSaveable { mutableIntStateOf(0) }
    val topicResults = remember(state.topics, topicQuery) { state.topics.matchTopics(topicQuery) }
    var actionsId by remember { mutableStateOf<String?>(null) }
    val positions = rememberSaveable(saver = CopyExplorePositionsSaver) {
        LinkedHashMap<String, LazyGridState>()
    }
    val releaseInput: () -> Unit = { keyboard?.hide(); focus.clearFocus(force = true) }
    val startFind: () -> Unit = {
        if (active && !directoryOpen) {
            actionsId = null
            finding = !browsingTopics
            requestInput = true
        }
    }
    val finishFind: () -> Unit = {
        releaseInput()
        requestInput = false
        actionsId = null
        finding = false
        comicQuery = ""
        if (browsingTopics) topicQuery = ""
    }
    LaunchedEffect(findRequest) { if (findRequest > 0) startFind() }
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
    MotionBackHandler(enabled = active && state.topic != null && !directoryOpen && !finding, state = null, onBack = goBack)
    SearchLayerBackHandler(active && !directoryOpen && actionsId == null &&
        (finding || browsingTopics && topicQuery.isNotEmpty()), finishFind)

    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val desktop = platformKind == PlatformKind.DESKTOP
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val inset = if (desktop && maxWidth >= 680.dp) 24.dp else 14.dp
        val controlsActive = active && !directoryOpen
        val openDirectory = { if (active) { releaseInput(); directoryOpen = true } }
        Column(Modifier.fillMaxSize().screenFitViewport()
            .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
            .mangaHazeSource(backdrop).motionInputGate(active)
            .semantics { paneTitle = state.topic?.title ?: "拷贝漫画" }) {
            CopyExploreHeader(state, backdrop, controlsActive, inset, layout,
                query = if (browsingTopics) topicQuery else comicQuery,
                matches = if (browsingTopics) topicResults.size else comics?.size,
                finding = finding, onFind = startFind, onFinish = finishFind,
                requestInput = requestInput, onFocused = { requestInput = false },
                onBack = if (browsingTopics && topicQuery.isNotEmpty()) finishFind else goBack,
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
                val paneActive = active && pane.contentKey == state.contentKey && !directoryOpen
                val topicList = pane.section == CopyExploreSection.TOPICS && pane.topic == null
                val current = pane.contentKey == state.contentKey
                val query = when {
                    topicList -> topicQuery.trim()
                    current && finding -> comicQuery.trim()
                    else -> ""
                }
                val books = if (current && !topicList) comics else pane.items
                val topics = if (topicList && pane.contentKey != state.contentKey)
                    remember(pane.topics, query) { pane.topics.matchTopics(query) } else topicResults
                val positionKey = pane.contentKey
                val savedGrid = remember(positions, positionKey) { positions.positionFor(positionKey) }
                // Typing a long name must not evict the unfiltered catalogue's scroll position.
                val resultGrid = when {
                    topicList -> filteredTopicsGrid ?: savedGrid
                    query.isEmpty() -> savedGrid
                    else -> key(positionKey, query) { rememberLazyGridState() }
                }
                val initial = books == null || pane.loading && (if (topicList) pane.topics.isEmpty() else pane.items.isEmpty())
                val grid = if (initial) remember(positionKey) { LazyGridState() } else resultGrid
                val list = layout == 2 && !topicList
                val compact = layout == 1 && !topicList
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val indexed = list && fitsDesktopIndex(maxWidth)
                    val gap = when {
                        desktop && !compact -> 18.dp
                        desktop -> 12.dp
                        compact -> 8.dp
                        else -> 10.dp
                    }
                    val minimum = when {
                        topicList -> 286.dp
                        desktop -> if (compact) 132.dp else 172.dp
                        compact -> 76.dp
                        else -> 98.dp
                    }
                    val limit = when {
                        topicList -> 5
                        desktop -> if (compact) 14 else 11
                        compact -> 8
                        else -> 6
                    }
                    val columns = if (list) 1 else MangaLayout.columns(maxWidth, limit, minimum * scale, gap, inset)
                    if (desktop && query.isEmpty()) {
                        val tail = remember(pane.items, topics, topicList) {
                            if (topicList) browsePageTail(topics) { "topic:" + it.path }
                            else browsePageTail(pane.items) { "comic:" + it.id }
                        }
                        BrowseGridPagination(grid, positionKey, pane.updatedAt, if (topicList) topics.size else pane.items.size,
                            tail, if (topicList) "copy-topic" else "copy-comic",
                            enabled = paneActive && actionsId == null && pane.hasMore && !pane.loading &&
                                !pane.refreshing && !pane.loadingMore && pane.error == null && pane.failedPage == null,
                            fillViewport = false, onMore = controller::loadMore)
                    }
                    LazyVerticalGrid(columns = GridCells.Fixed(columns), state = grid,
                        modifier = Modifier.fillMaxSize().motionInputGate(paneActive)
                            .dismissSearchKeyboardOnScroll(paneActive && (topicList || finding))
                            .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Bottom)),
                        contentPadding = PaddingValues(start = inset, end = inset, top = if (list) 4.dp else 12.dp,
                            bottom = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(if (list) 0.dp else if (compact && !topicList) 14.dp else 22.dp)) {
                        pane.topic?.takeUnless { current && query.isNotEmpty() }?.let { topic ->
                            item(key = "topic-heading", span = { GridItemSpan(maxLineSpan) }) {
                                CopyTopicHeading(topic, repository, paneActive)
                            }
                        }
                        if (initial) {
                            item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                                QuietLoading(when {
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
                                    controller.openTopic(topic)
                                }
                            } else items(books.orEmpty(), key = { "comic:" + it.id },
                                contentType = { "copy-comic" }) { manga ->
                                Box {
                                    val open = { if (paneActive) { releaseInput(); onOpen(manga) } }
                                    val placement = "copy-explore-${pane.contentKey}"
                                    val favorite = isFavorite(manga)
                                    val commands = if (desktop) listOf(DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList, onClick = open),
                                        desktopShelfAction(favorite, "加入本机书架", "移出本机书架") {
                                            if (paneActive) onToggleFavorite(manga)
                                        }) else emptyList()
                                    DesktopBrowseActions(commands, paneActive) {
                                        if (indexed) DesktopBrowseIndexRow(manga, repository, placement, saved = favorite,
                                            detail = { DesktopIndexNote(manga.latestChapter.ifBlank { "—" }) },
                                            figure = { MangaMetricBadges(manga, compact = true, plain = true, showMore = false) },
                                            onLongClick = { if (paneActive) actionsId = manga.id }, onOpen = open)
                                        else if (list) CopyCompactRow(manga, repository, placement, favorite, open) {
                                            if (paneActive) actionsId = manga.id
                                        }
                                        else CoverTile(manga, repository, dense = true, narrow = compact || columns >= 4,
                                            placement = placement, desktopCatalogue = desktop, saved = favorite,
                                            onLongClick = { if (paneActive) actionsId = manga.id },
                                            onClick = open)
                                    }
                                    CompactGlassPopover(visible = paneActive && actionsId == manga.id,
                                        backdrop = backdrop, onDismiss = { actionsId = null }) {
                                        Text(manga.title, Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            style = MaterialTheme.typography.bodyMedium)
                                        CompactMenuAction(
                                            if (favorite) Icons.Outlined.BookmarkRemove else Icons.Outlined.BookmarkAdd,
                                            if (favorite) "移出本机书架" else "加入本机书架",
                                            enabled = paneActive,
                                        ) {
                                            if (paneActive) onToggleFavorite(manga)
                                            actionsId = null
                                        }
                                    }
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
                                CopyExploreFooter(pane, empty, paneActive,
                                    onRetry = controller::retry, onMore = controller::loadMore)
                            }
                        }
                    }
                    if (desktop) DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(7.dp))
                }
            }
        }

        CopyDirectoryDialog(visible = directoryOpen && active, state = state,
            backdrop = backdrop, onDismiss = { directoryOpen = false; releaseInput() },
            onChoose = { tag ->
                if (active) { controller.selectTheme(tag); directoryOpen = false; releaseInput() }
            },
            onRetry = { if (active) controller.refreshDirectory() })
    }
}

private fun List<CopyTopic>.matchTopics(query: String): List<CopyTopic> {
    if (query.isBlank()) return this
    val words = readingTerms(query)
    return filter { topic ->
        words.all { word ->
            topic.title.contains(word, true) || topic.brief.contains(word, true) ||
                topic.period.contains(word, true) || topic.date.contains(word, true)
        }
    }
}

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
        CatalogueKeywordField(query, onQuery, if (topics) "查找已加载专题" else "查找已加载漫画 · 书名、作者或拼音",
            active, modifier, requester)
        LaunchedEffect(active, requestInput) {
            if (active && requestInput) {
                if (requester.requestFocus() && platformKind == PlatformKind.ANDROID) keyboard?.show()
                onFocused()
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = (inset - 10.dp).coerceAtLeast(4.dp))) {
        val stacked = maxWidth < 176.dp + 212.dp * scale
        val roomy = maxWidth >= 754.dp * scale
        val showCount = maxWidth >= 556.dp * scale
        val showFindCount = maxWidth >= 48.dp + 338.dp * scale
        val count = when {
            matches == null -> "查找中…"
            finding && query.isNotBlank() -> "$matches / ${state.items.size} 部"
            !topics -> "${state.items.size} 部"
            query.isBlank() -> "$matches 个专题"
            else -> "$matches / ${state.topics.size} 个专题"
        }
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                if (finding) {
                    MotionIconButton(onFinish, Modifier.size(44.dp), enabled = active, tooltip = "退出查找") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "退出查找", Modifier.size(21.dp))
                    }
                    keyword(Modifier.weight(1f).semantics { if (!showFindCount) stateDescription = count })
                    if (showFindCount) Text(count, Modifier.width(134.dp * scale).padding(horizontal = 10.dp),
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    return@Row
                }
                val backLabel = when {
                    topics && query.isNotEmpty() -> "清除专题查找"
                    state.topic != null -> "返回专题目录"
                    else -> "返回"
                }
                MotionIconButton(onBack, Modifier.size(44.dp), enabled = active, tooltip = backLabel) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, backLabel, Modifier.size(21.dp))
                }
                Column((if (stacked) Modifier.weight(1f) else Modifier.width((if (roomy) 118.dp else 92.dp) * scale))
                    .padding(end = 8.dp)) {
                    Text("拷贝漫画", Modifier.semantics { heading() }, style = if (roomy) browseTitleStyle(20.sp, 27.sp)
                        else browseTitleStyle(17.sp, 23.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.section == CopyExploreSection.CATALOG) state.selection.original?.let {
                        Text("原作 · ${it.name}", style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            color = colors.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!stacked) sections(Modifier.width((if (roomy) 152.dp else 112.dp) * scale))
                if (!stacked) Spacer(Modifier.weight(1f))
                if (showCount) {
                    Text(count, Modifier.width((if (topics) 138.dp else 96.dp) * scale)
                        .padding(end = 12.dp).semantics { contentDescription = "已加载$count" },
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1)
                }
                if (topics) {
                    if (roomy) keyword(Modifier.width(232.dp * scale))
                } else if (roomy) {
                    MotionTabs(layout, copyLayouts, onLayout, modifier = Modifier.width(186.dp * scale),
                        enabled = active, controlHeight = 38.dp, fullWidthIndicator = true, indicatorHeight = 32.dp,
                        treatment = MotionTabTreatment.Soft, indicator = colors.primary.copy(alpha = .12f),
                        foreground = colors.primary, selectedFontWeight = FontWeight.SemiBold)
                } else CopyChoiceMenu("视图", copyLayouts, layout, active, backdrop, Modifier.size(44.dp),
                    iconOnly = true, onChoose = onLayout)
                if (!topics) MotionIconButton(onFind, Modifier.size(44.dp), enabled = active,
                    tooltip = "查找已加载漫画") {
                    Icon(Icons.Outlined.Search, "查找已加载漫画", Modifier.size(20.dp))
                }
                MotionIconButton(onRefresh, Modifier.size(44.dp),
                    enabled = active && !state.loading && !state.refreshing && !state.loadingMore,
                    tooltip = "刷新当前内容") {
                    if (state.refreshing) MotionBusyIndicator(Modifier.size(18.dp)
                        .semantics { contentDescription = "正在刷新，保留当前内容" }, strokeWidth = 1.5.dp)
                    else Icon(Icons.Outlined.Refresh, "刷新当前内容", Modifier.size(20.dp))
                }
            }
            if (stacked && !finding) sections(Modifier.fillMaxWidth())
            if (topics && !roomy) Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                keyword(Modifier.weight(1f).semantics { if (!showFindCount) stateDescription = count })
                if (!showCount && showFindCount) Text(count, Modifier.width(118.dp * scale).padding(start = 8.dp),
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CopyChoiceMenu(
    title: String, options: List<String>, current: Int, enabled: Boolean, backdrop: HazeState,
    modifier: Modifier, iconOnly: Boolean = false, onChoose: (Int) -> Unit,
) {
    val active = enabled && options.isNotEmpty()
    var expanded by remember(active) { mutableStateOf(false) }
    val caption = options.getOrNull(current) ?: title
    val label = "$title，当前$caption"
    val colors = MaterialTheme.colorScheme
    Box(modifier.semantics { stateDescription = if (expanded) "已展开" else "已收起" }) {
        if (iconOnly) MotionIconButton({ expanded = !expanded }, enabled = active, tooltip = label) {
            Icon(when (current) {
                2 -> Icons.Outlined.ViewList
                1 -> Icons.Outlined.Apps
                else -> Icons.Outlined.GridView
            }, label, Modifier.size(19.dp))
        } else MotionTextButton({ expanded = !expanded }, Modifier.fillMaxWidth().heightIn(min = 44.dp)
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

@Composable
private fun CopyCatalogControls(
    state: CopyExploreState, controller: CopyExploreController, backdrop: HazeState, active: Boolean,
    inset: Dp, onDirectory: () -> Unit,
) {
    val selection = state.selection
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val ordinary = remember(state.directory.themes, state.themes) {
        (state.directory.themes.asSequence() + state.themes.asSequence())
            .filter { it.path.isNotBlank() && it.name.isNotBlank() && copyConventionNumber(it) == null }
            .distinctBy { it.path }.take(11).toList()
    }
    val scopes = remember(state.directory.scopes) { listOf<MangaTag?>(null) + state.directory.scopes }
    val orders = state.directory.orderings
    val changed = selection != CopyCatalogSelection()
    val menus: @Composable RowScope.(Boolean) -> Unit = { stretch ->
        val width = if (stretch) Modifier.weight(1f) else Modifier.width(104.dp * scale)
        CopyChoiceMenu("漫画范围", scopes.map { it?.name ?: "全部范围" },
            scopes.indexOfFirst { it?.path == selection.scope?.path }, active && scopes.size > 1,
            backdrop, width) { controller.applyScopeAndOrdering(scopes[it], selection.ordering) }
        CopyChoiceMenu("排序", orders.map { it.name }, orders.indexOfFirst { it.path == selection.ordering },
            active, backdrop, width) { controller.applyScopeAndOrdering(selection.scope, orders[it].path) }
        MotionIconButton(controller::resetFilters, Modifier.size(44.dp), enabled = active && changed,
            tooltip = "重置全部分类筛选") {
            Icon(Icons.Outlined.RestartAlt, "重置全部分类筛选", Modifier.size(18.dp),
                tint = if (changed) colors.primary else colors.onSurface.copy(alpha = .32f))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = inset)) {
        val stacked = maxWidth < 554.dp * scale
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    val directoryWidth = 126.dp * scale
                    val slots = ((maxWidth - directoryWidth) / (68.dp * scale)).toInt().coerceIn(0, 12)
                    val theme = selection.theme
                    val choices: List<MangaTag?> = remember(ordinary, theme, slots) {
                        if (slots < 2) emptyList() else {
                            val first = ordinary.take(slots - 1)
                            val tags = if (theme == null || first.any { it.path == theme.path }) first
                                else first.take(slots - 2) + theme
                            listOf<MangaTag?>(null) + tags
                        }
                    }
                    val quick = choices.size > 1
                    val moreWidth = if (quick) directoryWidth else maxWidth
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (quick) MotionTabs(choices.indexOfFirst { it?.path == theme?.path }.coerceAtLeast(0),
                            choices.map { it?.name ?: "全部" },
                            { controller.selectTheme(choices[it]) },
                            modifier = Modifier.width(68.dp * scale * choices.size), enabled = active,
                            controlHeight = 44.dp, fontSize = 13.sp, fullWidthIndicator = true, indicatorHeight = 32.dp,
                            treatment = MotionTabTreatment.Soft, foreground = colors.primary,
                            indicator = colors.primary.copy(alpha = .11f), selectedFontWeight = FontWeight.SemiBold)
                        val label = if (quick) "更多题材与展会" else theme?.name ?: "题材与展会"
                        MotionTextButton(onDirectory, Modifier.width(moreWidth)
                            .heightIn(min = 44.dp).semantics {
                                contentDescription = "全部题材与展会，当前${theme?.name ?: "不限题材"}"
                            }, enabled = active, colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
                            contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text(label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(4.dp))
                            if (state.directoryLoading) MotionBusyIndicator(Modifier.size(15.dp)
                                .semantics { contentDescription = "正在读取分类目录" }, strokeWidth = 1.5.dp)
                            else Icon(Icons.Outlined.ExpandMore, null, Modifier.size(15.dp))
                        }
                    }
                }
                if (!stacked) menus(false)
            }
            if (stacked) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { menus(true) }
            val directoryIssue = state.directoryError ?: when {
                state.directoryLoading -> null
                orders.isEmpty() -> "暂未读取到排序选项"
                scopes.size == 1 -> "暂未读取到漫画范围"
                else -> null
            }
            if (directoryIssue != null) CopyExploreNotice("目录未更新", directoryIssue,
                active && !state.directoryLoading, controller::refreshDirectory)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CopyCompactRow(
    manga: Manga, repository: MangaRepository, placement: String, saved: Boolean, onOpen: () -> Unit, onManage: () -> Unit,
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
            if (manga.latestChapter.isNotBlank()) DesktopIndexNote(manga.latestChapter)
            MangaMetricBadges(manga, compact = true, plain = true, showMore = false)
        }
    }
}

@Composable
private fun CopyDirectoryDialog(
    visible: Boolean,
    state: CopyExploreState,
    backdrop: HazeState,
    onDismiss: () -> Unit,
    onChoose: (MangaTag?) -> Unit,
    onRetry: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableIntStateOf(0) }
    val tags = remember(state.themes, state.directory.themes) {
        (state.themes + state.directory.themes).distinctBy { it.path }
    }
    val conventions = remember(tags) {
        tags.filter { copyConventionNumber(it) != null }.sortedByDescending { copyConventionNumber(it) }
    }
    val ordinary = remember(tags) { tags.filter { copyConventionNumber(it) == null } }
    LaunchedEffect(visible) {
        if (visible && query.isBlank()) group = if (state.selection.theme?.let(::copyConventionNumber) != null) 1 else 0
    }
    val all = if (group == 1) conventions else ordinary
    val themeLookup = group != 1 && query.isNotBlank()
    val simplifiedNames = remember(all, themeLookup) {
        if (themeLookup) all.map { simplifiedTagQuery(it.name) } else emptyList()
    }
    val matches = remember(all, query, themeLookup) {
        val text = query.trim()
        val simplified = simplifiedTagQuery(text)
        val resolved = copyTagForName(text, all)?.path
        all.filterIndexed { index, tag ->
            text.isEmpty() || tag.name.contains(text, true) || tag.path.contains(text, true) || tag.path == resolved ||
                (themeLookup && simplifiedNames[index].contains(simplified, ignoreCase = true))
        }
    }
    val desktop = fitsDesktopIndex(LocalMangaWindow.current.width, 850.dp)
    val positions = rememberSaveable(saver = CopyExplorePositionsSaver) { LinkedHashMap<String, LazyGridState>() }
    MotionDialog(visible, onDismissRequest = onDismiss, maximumWidth = if (desktop) 792.dp else 560.dp,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.padding(horizontal = 12.dp)) {
            // Capture the outer BoxWithConstraints receiver before entering the glass lambda.
            val directoryWidth = maxWidth
            FloatingPanel(Modifier.fillMaxWidth().height(minOf(maxHeight, 650.dp)), backdrop, cornerRadius = 24.dp) {
                Column(Modifier.fillMaxSize().padding(14.dp).semantics { paneTitle = "拷贝题材与展会目录" }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        MotionTabs(group, listOf("题材", "展会"),
                            onSelect = { if (visible) group = it }, modifier = Modifier.width(160.dp),
                            controlHeight = 40.dp, fontSize = 12.sp, fullWidthIndicator = true)
                        Spacer(Modifier.weight(1f))
                        if (desktop && !state.directoryLoading) DesktopIndexNote(if (query.isBlank()) "共 ${all.size} 项"
                            else "匹配 ${matches.size} 项")
                        MotionIconButton(onDismiss, Modifier.size(44.dp), enabled = visible, tooltip = "关闭目录") {
                            Icon(Icons.Outlined.Close, "关闭目录", Modifier.size(20.dp))
                        }
                    }
                    CatalogueKeywordField(query, { query = it }, "查找名称或编号", visible,
                        Modifier.padding(vertical = 8.dp))
                    if (state.directoryLoading) MotionBusyIndicator(
                        Modifier.padding(vertical = 4.dp).size(16.dp)
                            .semantics { contentDescription = "正在读取分类目录" }, strokeWidth = 1.5.dp)
                    state.directoryError?.let { message ->
                        CopyExploreNotice("目录更新失败", message, visible && !state.directoryLoading, onRetry)
                    }
                    val keyword = query.trim()
                    val compactAndroid = !desktop && platformKind == PlatformKind.ANDROID
                    val grid = when {
                        desktop -> {
                            val positionKey = "$group:$keyword"
                            remember(positions, positionKey) { positions.positionFor(positionKey) }
                        }
                        compactAndroid -> {
                            val themesGrid = remember { LazyGridState() }
                            val conventionsGrid = remember { LazyGridState() }
                            if (keyword.isEmpty()) {
                                if (group == 1) conventionsGrid else themesGrid
                            } else remember(group, keyword) { LazyGridState() }
                        }
                        else -> rememberLazyGridState()
                    }
                    val columnCount = if (desktop) MangaLayout.columns(directoryWidth, 5,
                        140.dp * LocalDensity.current.fontScale.coerceAtLeast(1f), 4.dp, 14.dp)
                        else if (directoryWidth >= 440.dp) 3 else 2
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        // Retire the previous grid's scroll scope when its Android position owner changes.
                        key(if (compactAndroid) grid else Unit) {
                            LazyVerticalGrid(columns = GridCells.Fixed(columnCount),
                                state = grid, modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                contentPadding = PaddingValues(end = if (desktop) 8.dp else 0.dp, bottom = 10.dp)) {
                                if (state.selection.theme != null || state.selection.original != null) item(
                                    key = "current-selection", span = { GridItemSpan(maxLineSpan) }) {
                                    SelectionContainer {
                                        Text(listOfNotNull(state.selection.original?.let { "原作：${it.name}" },
                                            state.selection.theme?.let { "已选：${it.name}" }).joinToString("\n"),
                                            Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                item(key = "all") {
                                    CopyDirectoryChoice("不限题材", null, state.selection.theme == null, visible) { onChoose(null) }
                                }
                                items(matches, key = { "tag:" + it.path }) { tag ->
                                    CopyDirectoryChoice(tag.name, tag.count, state.selection.theme?.path == tag.path, visible) {
                                        onChoose(tag)
                                    }
                                }
                                if (matches.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                                    Text(when {
                                        state.directoryLoading -> "正在读取…"
                                        query.isNotBlank() -> "没有匹配的名称"
                                        state.directoryError != null -> "目录未能读取，请重试"
                                        else -> "当前目录没有这一类标签"
                                    }, Modifier.padding(vertical = 24.dp), style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (desktop) DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
                        }
                    }
                }
            }
        }
    }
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
        if (chosen) Icon(Icons.Outlined.Check, null, Modifier.size(13.dp))
        Text(name, Modifier.weight(1f).padding(start = if (chosen) 4.dp else 0.dp),
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        if (count != null) Text(count.toString(), Modifier.padding(start = 5.dp),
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
