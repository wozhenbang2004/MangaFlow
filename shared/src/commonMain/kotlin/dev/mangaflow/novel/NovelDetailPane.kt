package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ChapterSearchField
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.DetailAction
import dev.mangaflow.ui.DetailActionDock
import dev.mangaflow.ui.DetailBackground
import dev.mangaflow.ui.DetailDockContent
import dev.mangaflow.ui.DetailDockOption
import dev.mangaflow.ui.DetailForeground
import dev.mangaflow.ui.DetailLine
import dev.mangaflow.ui.DetailSecondary
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.HeaderGlassSurface
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.rememberMatchingChapters
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class NovelDetailSheet { VOLUMES, INTRODUCTION, BOOK_ACTIONS }

private data class NovelDirectoryAnchor(val chapterId: String, val offset: Int)
private val novelDirectorySaver = listSaver<MutableMap<String, NovelDirectoryAnchor>, String>(
    save = { anchors -> anchors.flatMap { (volume, anchor) -> listOf(volume, anchor.chapterId, anchor.offset.toString()) } },
    restore = { saved -> saved.chunked(3).associate { it[0] to NovelDirectoryAnchor(it[1], it[2].toInt()) }.toMutableMap() },
)
private data class NovelDirectoryJump(val volume: String, val chapterId: String? = null, val focus: Boolean = false)

private data class NovelBookAction(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val selected: Boolean = false,
    val busy: Boolean = false,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NovelDetailPane(
    detail: NovelDetail,
    sourceCount: Int,
    openVolume: String?,
    chapters: List<NovelChapter>,
    chapterLoading: Boolean,
    chapterError: String?,
    saved: Boolean,
    following: Boolean,
    resume: NovelCheckpoint?,
    downloaded: Set<String>,
    downloading: Set<String>,
    localEdition: Boolean,
    onBack: () -> Unit,
    backdrop: HazeState,
    onOpenSources: (() -> Unit)?,
    sourceSheetOpen: Boolean,
    canRestoreFocus: Boolean,
    onVolume: (String) -> Unit,
    onRead: (NovelChapter) -> Unit,
    onResume: () -> Unit,
    onDownload: (NovelChapter) -> Unit,
    onSave: () -> Unit,
    onFollow: () -> Unit,
    sourceLabel: (String) -> String = { it },
    onRetryVolume: (() -> Unit)? = null,
    downloadErrors: Map<String, String> = emptyMap(),
    onDownloadVolume: ((List<NovelChapter>) -> Unit)? = null,
    remoteFavorite: Boolean? = null,
    remoteFavoriteLoading: Boolean = false,
    onRemoteFavorite: (() -> Unit)? = null,
    onOpenComments: (() -> Unit)? = null,
    onOpenTracking: (() -> Unit)? = null,
    findRequest: Int = 0,
    onSceneVisibility: (NovelSceneVisibility) -> Unit = {},
) {
    val book = detail.book
    val sourceName = sourceLabel(book.sourceId)
    val owner = remember(book.sourceId, book.id) { "novel:${book.sourceId}:${book.id}" }
    val activeVolume = detail.volumes.firstOrNull { it.id == openVolume }
    val volumes = remember(detail.volumes) { detail.volumes.distinctBy(NovelVolume::id) }
    val checkpoint = resume?.takeIf { it.book.sourceId == book.sourceId && it.book.id == book.id }
    // The shared catalogue matcher uses only display titles and ordinals. The
    // novel controller stays authoritative for opening and downloading chapters.
    val searchable = remember(chapters, activeVolume?.title) {
        chapters.mapIndexed { index, chapter -> Chapter(chapter.id, chapter.title, index, activeVolume?.title.orEmpty()) }
    }
    var query by rememberSaveable(owner, openVolume) { mutableStateOf("") }
    var searchOpen by rememberSaveable(owner) { mutableStateOf(false) }
    var searchFocus by rememberSaveable(owner) { mutableIntStateOf(0) }
    var consumedFind by remember(owner) { mutableIntStateOf(findRequest) }
    var sheet by remember(owner) { mutableStateOf<NovelDetailSheet?>(null) }
    var pendingBookAction by remember(owner) { mutableStateOf<(() -> Unit)?>(null) }
    val matching = rememberMatchingChapters(searchable, query)
    val visible = remember(query, matching, chapters) {
        (if (query.isBlank()) chapters else matching.map { chapters[it.index] }).distinctBy(NovelChapter::id)
    }
    val keyboardInput = rememberKeyboardNavigation()
    val window = LocalWindowInfo.current
    val motion = LocalMotionEnabled.current
    val feedback = rememberFeelFeedback()
    fun rowKey(chapter: NovelChapter): String {
        val volume = openVolume.orEmpty()
        return "chapter:${volume.length}:$volume${chapter.id}"
    }
    var launchTarget by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    var returnTarget by remember(owner) { mutableStateOf(launchTarget) }
    val returnFocus = remember(owner) { FocusRequester() }
    LaunchedEffect(owner) { launchTarget = null }
    fun openChapter(chapter: NovelChapter, target: String) {
        launchTarget = target.takeIf { keyboardInput() }
        onRead(chapter)
    }
    val scope = rememberCoroutineScope()
    val first = chapters.firstOrNull { !it.locked || it.id in downloaded }
    val pendingVolume = if (onDownloadVolume == null) emptyList() else chapters.filter {
        !it.locked && it.id !in downloaded && it.id !in downloading
    }
    val chooseSearch: () -> Unit = {
        searchOpen = !searchOpen
        if (searchOpen) searchFocus++ else query = ""
    }
    val readTarget = checkpoint?.chapter ?: first
    val readerAction: () -> Unit = {
        launchTarget = "read".takeIf { keyboardInput() }
        if (checkpoint != null) onResume() else first?.let(onRead)
    }
    val bookActions = buildList {
        add(NovelBookAction(if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
            if (saved) "移出本机书架" else "加入本机书架", onSave, selected = saved))
        add(NovelBookAction(Icons.Outlined.NotificationsNone,
            if (following) "取消追更" else "追更", onFollow, selected = following))
        onOpenComments?.let { add(NovelBookAction(Icons.Outlined.ChatBubbleOutline, "作品评论", it)) }
        onOpenTracking?.let { add(NovelBookAction(Icons.Outlined.Sync, "阅读进度追踪", it)) }
        onRemoteFavorite?.let {
            val label = when {
                remoteFavoriteLoading -> "正在读取拷贝收藏"
                remoteFavorite == null -> "查询拷贝云收藏"
                remoteFavorite == true -> "移出拷贝云收藏"
                else -> "加入拷贝云收藏"
            }
            add(NovelBookAction(Icons.Outlined.CloudSync, label, it,
                selected = remoteFavorite == true, busy = remoteFavoriteLoading))
        }
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    BackHandler(searchOpen && sheet == null && !sourceSheetOpen) { chooseSearch() }

    val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val compactLandscape = isCompactNovelLandscape(maxWidth, maxHeight)
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val short = maxHeight < 416.dp
        // Decide from the safe viewport before IME padding. The same keyed chapter
        // list stays beside the stage and retains its query and scroll position.
        val split = isNovelLandscapeWorkspace(maxWidth, maxHeight, scale)
        val width = if (split) maxWidth else minOf(maxWidth, MangaLayout.DetailWidth)
        val compactIdentity = split && (width < 686.dp * scale.coerceAtMost(1.65f) ||
            maxHeight < 270.dp * scale.coerceAtMost(1.4f) && width < 1000.dp)
        val compactStage = compactLandscape && split
        PublishNovelSceneVisibility(
            hasBackdrop = split,
            unobstructed = !compactIdentity && novelCoverUrl(book) != null && sheet == null && !sourceSheetOpen && !searchOpen,
            onSceneVisibility = onSceneVisibility,
        )
        val workspaceMaxWidth = if (split) maxWidth else MangaLayout.DetailWidth
        val inset = if (split) (width * .014f).coerceIn(7.dp, 20.dp) else if (compactLandscape) 10.dp else MangaLayout.sidePadding(width)
        val overviewWidth = when {
            compactIdentity || !split -> 0.dp
            volumes.size > 1 -> (width * .33f).coerceAtMost(480.dp * scale.coerceAtMost(1.3f))
            else -> (width * .44f).coerceAtMost(620.dp * scale.coerceAtMost(1.3f))
        }
        val useVolumeRail = split && volumes.size > 1
        val volumeWidth = if (useVolumeRail) ((width - overviewWidth) * .28f)
            .coerceIn(96.dp * scale.coerceAtMost(1.3f), 212.dp * scale.coerceAtMost(1.35f)) else 0.dp
        val catalogueWidth = width - overviewWidth - volumeWidth - inset * 2
        val compactTools = catalogueWidth < 435.dp * scale
        val wideArtwork = !split && !short && width >= 740.dp * scale
        val catalogueIndex = if (split) 0 else 1
        val directory = key(owner, openVolume, "chapters") { rememberLazyListState() }
        val chapterList = if (searchOpen && query.isNotBlank()) key(owner, openVolume, query) {
            rememberLazyListState(initialFirstVisibleItemIndex = catalogueIndex)
        } else directory
        val positions = rememberSaveable(owner, saver = novelDirectorySaver) { mutableMapOf<String, NovelDirectoryAnchor>() }
        var jump by remember(owner) { mutableStateOf<NovelDirectoryJump?>(null) }
        var initialDirectory by rememberSaveable(owner) { mutableStateOf(true) }
        var volumeFocus by remember(owner) { mutableStateOf(false) }
        val towardVolumes = if (LocalLayoutDirection.current == LayoutDirection.Ltr) Key.DirectionLeft else Key.DirectionRight
        val showHeaderTitle by remember(chapterList, split) {
            derivedStateOf { !split && chapterList.firstVisibleItemIndex > 0 }
        }
        val jumpToCatalogue: () -> Unit = {
            scope.launch {
                if (motion) chapterList.animateScrollToItem(catalogueIndex)
                else chapterList.scrollToItem(catalogueIndex)
            }
        }
        LaunchedEffect(findRequest, catalogueIndex) {
            if (findRequest != consumedFind) {
                consumedFind = findRequest
                searchOpen = true
                searchFocus++
                if (!split) jumpToCatalogue()
            }
        }
        fun saveDirectoryPosition() {
            if (split && openVolume != null && query.isBlank()) {
                val firstKey = directory.layoutInfo.visibleItemsInfo.firstOrNull()?.key
                visible.firstOrNull { rowKey(it) == firstKey }?.let {
                    positions[openVolume] = NovelDirectoryAnchor(it.id, directory.firstVisibleItemScrollOffset)
                }
            }
        }
        val pickVolume: (String) -> Unit = { id ->
            if (id != openVolume) {
                initialDirectory = false
                saveDirectoryPosition()
                query = ""
                feedback.perform(FeelEvent.Selection)
                jump = NovelDirectoryJump(id)
                onVolume(id)
            }
        }
        fun enterVolume(id: String, chapterId: String? = null, focus: Boolean = keyboardInput()) {
            if (id != openVolume) pickVolume(id) else if (chapterId == null) saveDirectoryPosition()
            initialDirectory = false
            searchOpen = false
            query = ""
            jump = NovelDirectoryJump(id, chapterId, focus)
        }
        LaunchedEffect(split, openVolume, chapterLoading, chapters, checkpoint) {
            if (!split || !initialDirectory || openVolume == null || chapterLoading || chapters.isEmpty()) return@LaunchedEffect
            initialDirectory = false
            if (jump == null && returnTarget == null && !searchOpen && checkpoint != null && checkpoint.volumeId == openVolume &&
                directory.firstVisibleItemIndex == 0 && directory.firstVisibleItemScrollOffset == 0) {
                val index = visible.indexOfFirst { it.id == checkpoint.chapter.id }
                if (index > 0) directory.scrollToItem(index)
            }
        }
        LaunchedEffect(jump, openVolume, directory, visible, chapterLoading, chapterError, split) {
            val request = jump ?: return@LaunchedEffect
            if (request.volume != openVolume) return@LaunchedEffect
            if (!split) { directory.scrollToItem(catalogueIndex); jump = null; return@LaunchedEffect }
            if (chapterLoading) return@LaunchedEffect
            if (chapterError != null || visible.isEmpty()) { jump = null; return@LaunchedEffect }
            val anchor = positions[request.volume]
            val index = visible.indexOfFirst { it.id == (request.chapterId ?: anchor?.chapterId) }.coerceAtLeast(0)
            val offset = anchor?.takeIf { request.chapterId == null && visible[index].id == it.chapterId }?.offset ?: 0
            directory.scrollToItem(index, offset)
            if (request.focus && keyboardInput()) {
                val target = visible[index].takeIf { !it.locked || it.id in downloaded }
                    ?: visible.drop(index).firstOrNull { !it.locked || it.id in downloaded } ?: first
                if (target != null) returnTarget = rowKey(target)
            }
            jump = null
        }
        val keyboard = keyboardInput()
        LaunchedEffect(returnTarget, keyboard, canRestoreFocus, window.isWindowFocused, sheet, sourceSheetOpen, openVolume,
            chapterLoading, visible, readTarget, split) {
            val target = returnTarget ?: return@LaunchedEffect
            if (!keyboard) { returnTarget = null; return@LaunchedEffect }
            if (!canRestoreFocus || !window.isWindowFocused || sheet != null || sourceSheetOpen) return@LaunchedEffect
            when (target) {
                "find" -> {
                    if (searchOpen) searchFocus++
                    returnTarget = null
                    return@LaunchedEffect
                }
                "read" -> if (readTarget == null) {
                    if (!chapterLoading && (openVolume != null || detail.volumes.isEmpty())) returnTarget = null
                    return@LaunchedEffect
                }
                else -> {
                    if (chapterLoading || openVolume == null && detail.volumes.isNotEmpty()) return@LaunchedEffect
                    val index = visible.indexOfFirst { rowKey(it) == target && (!it.locked || it.id in downloaded) }
                    if (index < 0) {
                        returnTarget = "read".takeIf { readTarget != null }
                        return@LaunchedEffect
                    }
                    val viewport = snapshotFlow { chapterList.layoutInfo.visibleItemsInfo }.first { it.isNotEmpty() }
                    if (viewport.none { it.key == target }) {
                        val preceding = (if (split) 0 else 2) + (if (chapterError == null) 0 else 1)
                        chapterList.scrollToItem(preceding + index)
                    }
                }
            }
            withFrameNanos {}
            if (keyboardInput() && window.isWindowFocused) runCatching { returnFocus.requestFocus() }
            returnTarget = null
        }
        val coverHeight = when {
            compactLandscape -> (maxHeight * .29f).coerceIn(56.dp, 104.dp)
            short -> 100.dp
            wideArtwork && maxHeight >= 630.dp -> 226.dp
            wideArtwork -> 176.dp
            else -> 142.dp
        }
        val readDock: @Composable (Modifier) -> Unit = { area ->
            if (readTarget != null) {
                val actionTitle = if (checkpoint != null) "继续阅读" else "开始阅读"
                val collapsedTitle = when {
                    compactLandscape && scale <= 1.4f -> actionTitle
                    checkpoint != null -> "继续"
                    else -> "阅读"
                }
                val options = buildList {
                    if (checkpoint != null && first != null && (openVolume != checkpoint.volumeId || first.id != checkpoint.chapter.id)) {
                        add(DetailDockOption("从本卷第一章开始", onClick = { openChapter(first, "read") }))
                    }
                    if (split && checkpoint != null && volumes.any { it.id == checkpoint.volumeId }) {
                        add(DetailDockOption("定位到上次阅读", onClick = { enterVolume(checkpoint.volumeId, checkpoint.chapter.id) }))
                    }
                    add(DetailDockOption("章节列表", onClick = {
                        if (split && openVolume != null) enterVolume(openVolume) else jumpToCatalogue()
                    }))
                }
                DetailActionDock(owner, backdrop,
                    DetailDockContent(actionTitle, collapsedTitle, readTarget.title,
                        "$actionTitle，${readTarget.title}"),
                    canActivate = true, active = sheet == null && !sourceSheetOpen, persistent = desktop,
                    compactLandscape = compactLandscape || compactIdentity, scenePrimary = split,
                    modifier = area.then(if (returnTarget == "read") Modifier.focusRequester(returnFocus) else Modifier),
                    collapseProgress = { if (compactLandscape || compactIdentity) 1f else 0f },
                    optionsLabel = "阅读选项", options = options, onActivate = readerAction)
            }
        }
        val openBookActions: () -> Unit = { sheet = NovelDetailSheet.BOOK_ACTIONS }
        val detailHeader: @Composable (Modifier) -> Unit = { placement ->
            PageTitleHeader(
                title = book.title,
                backdrop = backdrop,
                modifier = placement,
                navigation = {
                    MotionIconButton(onBack, Modifier.size(44.dp), tooltip = "返回") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回",
                            Modifier.size(if (compactStage) 17.dp else 20.dp))
                    }
                },
                actions = if (split) ({
                    NovelDetailTool(Icons.Outlined.MoreHoriz, "作品操作", onClick = openBookActions)
                }) else null,
                summary = if (showHeaderTitle) ({
                    Text(book.title, color = DetailForeground, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }) else null,
            )
        }
        val overview: @Composable () -> Unit = {
            NovelDetailHero(
                book, sourceName, sourceCount, coverHeight, wideArtwork, short, compactLandscape,
                onSources = onOpenSources,
                onIntroduction = { sheet = NovelDetailSheet.INTRODUCTION },
            ) {
                if (compactLandscape) Row(horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (readTarget != null) readDock(Modifier.weight(1f, fill = false)
                        .widthIn(max = 104.dp * scale.coerceAtMost(1.6f)))
                    DetailAction(Icons.Outlined.MoreHoriz, "作品操作", onClick = openBookActions)
                } else {
                    HeaderGlassSurface(backdrop, Modifier.widthIn(max = width - inset * 2)) {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            bookActions.forEach { action ->
                                if (action.busy) MotionIconButton(action.onClick, Modifier.size(44.dp),
                                    enabled = false, tooltip = action.label) {
                                    MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                                } else DetailAction(action.icon, action.label, selected = action.selected, onClick = action.onClick)
                            }
                        }
                    }
                }
            }
        }
        val catalogueTools: @Composable () -> Unit = {
            if (!split) HorizontalDivider(
                Modifier.padding(top = if (compactLandscape) 7.dp else 15.dp, bottom = 4.dp), color = DetailLine)
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (split) 48.dp else 44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val chapterHeading = if (split) activeVolume?.title?.takeIf(String::isNotBlank) ?: "章节" else "章节"
                Text(chapterHeading, Modifier.then(if (split) Modifier.weight(1f) else Modifier).semantics { heading() },
                    color = DetailForeground, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = if (split && !short) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (chapters.isNotEmpty() && (!split || catalogueWidth > 285.dp * scale)) {
                    Text(if (split) "${chapters.size} 章" else chapters.size.toString(), color = DetailSecondary,
                        style = MaterialTheme.typography.labelSmall)
                }
                if (!split) Spacer(Modifier.weight(1f))
                if (!split && detail.volumes.size > 1) {
                    MotionTextButton(onClick = { sheet = NovelDetailSheet.VOLUMES },
                        modifier = Modifier.widthIn(max = if (compactTools) 108.dp else 176.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(activeVolume?.title?.ifBlank { "分卷" } ?: "选择分卷",
                            Modifier.weight(1f, fill = false), color = DetailSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = DetailSecondary)
                    }
                } else if (!split && activeVolume?.title?.isNotBlank() == true) {
                    Text(activeVolume.title, Modifier.widthIn(max = if (compactTools) 92.dp else 138.dp),
                        color = DetailSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                }
                if (split && checkpoint != null && catalogueWidth >= 305.dp * scale && volumes.any { it.id == checkpoint.volumeId }) {
                    NovelDetailTool(Icons.Filled.Bookmark, "定位到上次阅读", quiet = true,
                        onClick = { enterVolume(checkpoint.volumeId, checkpoint.chapter.id) })
                }
                NovelDetailTool(Icons.Outlined.Search, "查找章节", quiet = split, selected = searchOpen,
                    enabled = chapters.isNotEmpty() || searchOpen, onClick = chooseSearch)
                if (onDownloadVolume != null && pendingVolume.isNotEmpty()) {
                    NovelDetailTool(Icons.Outlined.Download, "下载本卷", quiet = split,
                        onClick = { onDownloadVolume(pendingVolume) })
                }
            }
            if (searchOpen) {
                val firstMatch = visible.firstOrNull { !it.locked || it.id in downloaded }
                ChapterSearchField(query, { query = it }, searchFocus, active = true,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    onOpenMatch = firstMatch?.let { target -> { openChapter(target, "find") } },
                    showKeyboardOnOpen = !desktop, showFindShortcut = desktop)
            }
        }
        NovelLandscapeSceneTheme(split) {
            Box(Modifier.matchParentSize().background(DetailBackground))
            Column(Modifier.widthIn(max = workspaceMaxWidth).fillMaxSize().then(if (split) Modifier else Modifier.windowInsetsPadding(safe))
                .imePadding().onPreviewKeyEvent { event ->
                if (!desktop || !event.isCtrlPressed || event.key != Key.F) false
                else {
                    if (event.type == KeyEventType.KeyDown) {
                        searchOpen = true
                        searchFocus++
                        if (!split) jumpToCatalogue()
                    }
                    true
                }
            }) {
                if (compactIdentity) {
                    NovelCompactIdentity(book, onBack, { sheet = NovelDetailSheet.INTRODUCTION }, openBookActions,
                        readDock.takeIf { readTarget != null }, minOf(width * .32f, 176.dp * scale),
                        Modifier.windowInsetsPadding(safe.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)))
                } else if (!split) {
                    detailHeader(Modifier.padding(horizontal = inset, vertical = if (compactLandscape) 2.dp else 6.dp))
                }
                Row(Modifier.weight(1f).fillMaxWidth().then(if (split) Modifier else Modifier.mangaHazeSource(backdrop))) {
                    if (split && !compactIdentity) {
                        key(owner) {
                            NovelLandscapeDetailStage(book, Modifier.width(overviewWidth).fillMaxHeight(),
                                safe.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical), backdrop, detailHeader,
                                onIntroduction = { sheet = NovelDetailSheet.INTRODUCTION },
                                readDock = if (readTarget == null) null else readDock)
                        }
                    }
                    if (useVolumeRail) {
                        val railInsets = if (compactIdentity) safe.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom)
                            else safe.only(WindowInsetsSides.Vertical)
                        Box(Modifier.fillMaxHeight().windowInsetsPadding(railInsets).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                            NovelVolumeNavigator(volumes, openVolume, checkpoint?.volumeId, volumeWidth,
                                focusActive = volumeFocus && keyboard && canRestoreFocus && window.isWindowFocused && sheet == null && !sourceSheetOpen,
                                onFocusHandled = { volumeFocus = false },
                                onSelect = pickVolume, onEnter = { enterVolume(it, focus = true) },
                                onShowAll = { sheet = NovelDetailSheet.VOLUMES })
                        }
                        VerticalDivider(color = DetailLine)
                    }
                    val catalogueSides = when {
                        !compactIdentity -> WindowInsetsSides.End + WindowInsetsSides.Vertical
                        useVolumeRail -> WindowInsetsSides.End + WindowInsetsSides.Bottom
                        else -> WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                    }
                    val catalogueInsets = if (split) Modifier.windowInsetsPadding(safe.only(catalogueSides)) else Modifier
                    Column(Modifier.weight(1f).fillMaxHeight().then(catalogueInsets).semantics { paneTitle = "章节目录" }) {
                        if (split) Column(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 2.dp)) { catalogueTools() }
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(
                                Modifier.weight(1f).fillMaxHeight(),
                                state = chapterList,
                                contentPadding = PaddingValues(start = inset, end = inset,
                                    top = if (compactLandscape) 2.dp else 6.dp, bottom = 12.dp),
                            ) {
                                if (!split) item("summary") { overview() }
                                if (!split) item("catalogue") { catalogueTools() }
                                if (chapterLoading || chapterError != null || visible.isEmpty()) {
                                    item("catalogue-status") {
                                        when {
                                            chapterLoading -> QuietLoading("正在读取${sourceName}目录")
                                            chapterError != null -> {
                                                val retry = onRetryVolume ?: openVolume?.let { id -> { onVolume(id) } }
                                                EmptyMessage("章节读取失败", chapterError, "重试".takeIf { retry != null }) { retry?.invoke() }
                                            }
                                            query.isNotBlank() -> EmptyMessage("未匹配到章节", "试试卷号、章号或其他标题关键词。")
                                            detail.volumes.isNotEmpty() && openVolume == null ->
                                                EmptyMessage("请选择分卷", "选择后查看对应章节。",
                                                    "选择分卷".takeIf { detail.volumes.size == 1 }) { sheet = NovelDetailSheet.VOLUMES }
                                            else -> EmptyMessage("暂无章节", "${sourceName}暂未提供这一卷的章节。")
                                        }
                                    }
                                }
                                items(visible, key = { chapter -> rowKey(chapter) }) { chapter ->
                                    val isDownloaded = chapter.id in downloaded
                                    val isDownloading = chapter.id in downloading
                                    val error = downloadErrors[chapter.id]
                                    NovelChapterRow(
                                        chapter, isDownloaded, isDownloading, error,
                                        isCurrent = checkpoint?.volumeId == openVolume && checkpoint?.chapter?.id == chapter.id,
                                        compact = compactLandscape, localEdition = localEdition,
                                        onRead = { openChapter(chapter, rowKey(chapter)) }, onDownload = { onDownload(chapter) },
                                        readingModifier = (if (returnTarget == rowKey(chapter)) Modifier.focusRequester(returnFocus) else Modifier)
                                            .then(if (!useVolumeRail) Modifier else Modifier.onPreviewKeyEvent { event ->
                                                if (event.key != towardVolumes) false else {
                                                    if (event.type == KeyEventType.KeyDown) volumeFocus = true
                                                    true
                                                }
                                            }),
                                    )
                                }
                            }
                            if (desktop && split) DesktopVerticalScrollbar(chapterList, Modifier.fillMaxHeight().width(10.dp))
                        }
                    }
                }
                if (!split && !compactLandscape) readDock(Modifier.padding(horizontal = inset, vertical = 6.dp))
            }

            sheet?.let { current ->
                MotionBottomSheet(onDismissRequest = {
                    val action = pendingBookAction
                    pendingBookAction = null
                    sheet = null
                    action?.invoke()
                }, backdrop = backdrop, desktopCloseButton = true) { dismiss ->
                    val sheetTitle = when (current) {
                        NovelDetailSheet.VOLUMES -> "分卷目录"
                        NovelDetailSheet.INTRODUCTION -> if (split) "作品资料" else "作品简介"
                        NovelDetailSheet.BOOK_ACTIONS -> "作品操作"
                    }
                    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
                        Text(sheetTitle, Modifier.padding(top = 4.dp, bottom = 10.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleLarge, color = DetailForeground)
                        when (current) {
                            NovelDetailSheet.VOLUMES -> LazyColumn(Modifier.heightIn(max = 416.dp),
                                state = rememberLazyListState(initialFirstVisibleItemIndex = volumes.indexOfFirst { it.id == openVolume }.coerceAtLeast(0))) {
                                itemsIndexed(volumes, key = { _, volume -> volume.id }) { index, volume ->
                                    val selected = volume.id == openVolume
                                    NovelDetailChoice(volume.title.ifBlank { "第 ${index + 1} 卷" },
                                        volume.chapters.takeIf { it.isNotEmpty() }?.let { "${it.size} 章" }, selected,
                                        onClick = {
                                            dismiss()
                                            pickVolume(volume.id)
                                        })
                                }
                            }
                            NovelDetailSheet.INTRODUCTION -> Column(
                                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (split) {
                                    Text(book.title, color = DetailForeground, style = MaterialTheme.typography.titleMedium)
                                    if (book.author.isNotBlank()) Text(book.author, color = DetailSecondary,
                                        style = MaterialTheme.typography.bodyMedium)
                                    val sourceCaption = if (sourceCount > 1) "$sourceName · $sourceCount 个来源" else sourceName
                                    if (onOpenSources == null) Text(sourceCaption, color = DetailSecondary,
                                        style = MaterialTheme.typography.labelMedium)
                                    else MotionTextButton(onClick = { pendingBookAction = onOpenSources; dismiss() },
                                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                                        ChapterSourceLogo(book.sourceId, sourceName, Modifier.size(16.dp), muted = true)
                                        Text(sourceCaption, Modifier.padding(start = 6.dp))
                                        Icon(Icons.Outlined.ChevronRight, "选择来源", Modifier.size(16.dp))
                                    }
                                }
                                if ((compactLandscape || split) && book.latest.isNotBlank()) Text("更新 · ${book.latest}",
                                    color = DetailSecondary, style = MaterialTheme.typography.labelMedium)
                                if (book.summary.isNotBlank()) SelectionContainer {
                                    Text(book.summary, Modifier.fillMaxWidth(), color = DetailForeground,
                                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp))
                                }
                            }
                            NovelDetailSheet.BOOK_ACTIONS -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                                items(bookActions, key = { it.icon.name }) { action ->
                                    MotionTextButton(
                                        onClick = { pendingBookAction = action.onClick; dismiss() },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !action.busy,
                                    ) {
                                        Icon(action.icon, null, Modifier.size(18.dp))
                                        Text(action.label, Modifier.weight(1f).padding(start = 10.dp))
                                        if (action.selected) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelLandscapeDetailStage(
    book: NovelBook,
    modifier: Modifier,
    safeInsets: WindowInsets,
    backdrop: HazeState,
    header: @Composable (Modifier) -> Unit,
    onIntroduction: () -> Unit,
    readDock: (@Composable (Modifier) -> Unit)?,
) {
    val interaction = remember(book.key) { MutableInteractionSource() }
    BoxWithConstraints(modifier.semantics { paneTitle = "作品详情" }) {
        val inset = (maxWidth * .055f).coerceIn(10.dp, 26.dp)
        val short = maxHeight < 395.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val hasArt = novelCoverUrl(book) != null
        Column(Modifier.fillMaxSize().windowInsetsPadding(safeInsets).padding(horizontal = inset, vertical = 3.dp)) {
            header(Modifier.fillMaxWidth())
            Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(9.dp))
                .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                    onClickLabel = "查看作品资料", onClick = onIntroduction).motionPress(interaction, pressedScale = .995f),
                verticalArrangement = if (hasArt) Arrangement.Top else Arrangement.Center) {
                if (hasArt) {
                    NovelCoverStage(book, Modifier.weight(1f).fillMaxWidth().mangaHazeSource(backdrop), centerCover = true)
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(book.title, Modifier.semantics { heading() }, color = DetailForeground,
                            style = if (short) browseTitleStyle(19.sp, 23.sp) else browseTitleStyle(26.sp, 32.sp),
                            maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis)
                        if (!short && book.author.isNotBlank()) Text(book.author, color = DetailSecondary,
                            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = DetailSecondary)
                }
            }
            readDock?.invoke(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = if (short) 2.dp else 10.dp))
        }
    }
}

@Composable
private fun NovelDetailHero(
    book: NovelBook,
    sourceName: String,
    sourceCount: Int,
    coverHeight: Dp,
    wideArtwork: Boolean,
    short: Boolean,
    compactLandscape: Boolean,
    onSources: (() -> Unit)?,
    onIntroduction: () -> Unit,
    actions: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val cover: @Composable () -> Unit = {
        NovelCover(book, Modifier.size(width = coverHeight * (2f / 3f), height = coverHeight)
            .mangaCoverCard(8.dp, shadowRadius = 6.dp), contentScale = ContentScale.Fit)
    }
    val tonalField = if (wideArtwork) Modifier.background(Brush.horizontalGradient(listOf(
        colors.background, lerp(colors.background, colors.surfaceVariant, .46f), colors.background,
    ))).padding(horizontal = 18.dp, vertical = 12.dp) else Modifier
    Column(Modifier.fillMaxWidth().then(tonalField),
        verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 5.dp else 8.dp)) {
        Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else if (wideArtwork) 24.dp else 12.dp),
            verticalAlignment = if (wideArtwork) Alignment.CenterVertically else Alignment.Top) {
            if (!wideArtwork) cover()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (short) 3.dp else 5.dp)) {
                Text(book.title, Modifier.semantics { heading() }, color = DetailForeground,
                    style = if (compactLandscape) browseTitleStyle(20.sp, 24.sp)
                        else if (wideArtwork) browseTitleStyle(32.sp, 39.sp)
                        else browseTitleStyle(22.sp, 28.sp),
                    maxLines = if (short) 2 else 3, overflow = TextOverflow.Ellipsis)
                if (book.author.isNotBlank()) {
                    Text(book.author, color = DetailSecondary, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val sourceText = if (!compactLandscape && sourceCount > 1) "$sourceName · $sourceCount 个来源" else sourceName
                val sourceBadge: @Composable RowScope.() -> Unit = {
                    ChapterSourceLogo(book.sourceId, sourceName, Modifier.size(if (compactLandscape) 12.dp else 15.dp),
                        muted = compactLandscape)
                    Text(sourceText, Modifier.weight(1f, fill = false).padding(start = 5.dp), color = DetailSecondary,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (onSources != null) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(15.dp), tint = DetailSecondary)
                }
                if (onSources == null) Row(verticalAlignment = Alignment.CenterVertically) { sourceBadge() }
                else MotionTextButton(onSources, contentPadding = PaddingValues(horizontal = 0.dp)) { sourceBadge() }
                if (!compactLandscape && book.latest.isNotBlank()) {
                    Text("更新 · ${book.latest}", color = DetailSecondary, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (wideArtwork) cover()
        }
        actions()
        if (book.summary.isNotBlank() || compactLandscape && book.latest.isNotBlank()) {
            val interaction = remember { MutableInteractionSource() }
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
                .clickable(interaction, indication = null, role = Role.Button, onClickLabel = "展开简介", onClick = onIntroduction)
                .motionPress(interaction, pressedScale = .985f),
                verticalAlignment = Alignment.CenterVertically) {
                Text(book.summary.ifBlank { book.latest }, Modifier.weight(1f), color = DetailSecondary,
                    style = MaterialTheme.typography.bodySmall, maxLines = if (short) 1 else if (wideArtwork) 3 else 2,
                    overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(if (compactLandscape) 13.dp else 16.dp),
                    tint = DetailSecondary)
            }
        }
    }
}

/** The same source chooser serves a loaded book and a failed or pending edition. */
@Composable
internal fun NovelBookSourceSheet(
    book: NovelBook,
    sources: List<NovelBook>,
    sourceLabel: (String) -> String,
    backdrop: HazeState,
    onSource: (NovelBook) -> Unit,
    onDismiss: () -> Unit,
) {
    var pendingSource by remember(book.key) { mutableStateOf<NovelBook?>(null) }
    MotionBottomSheet(onDismissRequest = {
        val selected = pendingSource
        onDismiss()
        if (selected != null) onSource(selected)
    }, backdrop = backdrop, desktopCloseButton = true) { dismiss ->
        Text("阅读来源", Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, color = DetailForeground)
        LazyColumn(
            Modifier.heightIn(max = 384.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 18.dp),
        ) {
            items(sources, key = { it.key.homeResumeKey() }) { source ->
                val selected = source.key == book.key
                val subtitle = if (source.title != book.title) source.title
                    else if (sources.count { it.sourceId == source.sourceId } > 1)
                        listOf(source.author, source.latest).filter(String::isNotBlank).joinToString(" · ").ifBlank { null }
                    else null
                NovelDetailChoice(sourceLabel(source.sourceId), subtitle, selected, source.sourceId, onClick = {
                    pendingSource = source.takeUnless { selected }
                    dismiss()
                })
            }
        }
    }
}

@Composable
private fun NovelDetailChoice(
    title: String,
    subtitle: String?,
    selected: Boolean,
    sourceId: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(9.dp))
        .selectable(selected, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
        .motionPress(interaction, pressedScale = .99f)
        .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (sourceId != null) ChapterSourceLogo(sourceId, title, Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (selected) colors.primary else DetailForeground, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) Text(subtitle, color = DetailSecondary,
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Outlined.Check, "当前选择", Modifier.size(18.dp), tint = colors.primary)
    }
}

@Composable
private fun NovelDetailTool(
    icon: ImageVector,
    label: String,
    quiet: Boolean = true,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    if (quiet) {
        val colors = MaterialTheme.colorScheme
        MotionIconButton(onClick, Modifier.size(44.dp), enabled = enabled, tooltip = label) {
            Icon(icon, label, Modifier.size(if (selected) 18.dp else 16.dp),
                tint = if (selected) colors.primary else DetailSecondary)
        }
    } else DetailAction(icon, label, selected = selected, enabled = enabled, onClick = onClick)
}

@Composable
private fun NovelChapterRow(
    chapter: NovelChapter,
    downloaded: Boolean,
    downloading: Boolean,
    downloadError: String?,
    isCurrent: Boolean,
    compact: Boolean,
    localEdition: Boolean,
    onRead: () -> Unit,
    onDownload: () -> Unit,
    readingModifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val readable = !chapter.locked || downloaded
    val status = when {
        downloading -> "下载中"
        downloadError != null && !downloaded -> downloadError
        !readable -> "来源限制此章"
        isCurrent -> "读到这里"
        downloaded && !localEdition && !compact -> "已下载，可离线阅读"
        else -> null
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(9.dp))
            .then(readingModifier)
            .clickable(interaction, indication = null, enabled = readable, role = Role.Button,
                onClickLabel = "阅读${chapter.title}", onClick = onRead)
            .motionPress(interaction, enabled = readable, pressedScale = .99f)
            .then(if (compact && isCurrent) Modifier.background(colors.primary.copy(alpha = .09f)) else Modifier)
            .padding(start = if (compact) 6.dp else 0.dp, top = if (compact) 4.dp else 8.dp,
                bottom = if (compact) 4.dp else 8.dp),
            verticalArrangement = Arrangement.Center) {
            Text(chapter.title, color = when {
                !readable -> DetailSecondary
                isCurrent -> colors.primary
                else -> DetailForeground
            }, style = MaterialTheme.typography.bodyMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal)
            if (status != null) Text(status, color = if (downloadError != null && !downloading && !downloaded) colors.error
                else DetailSecondary, style = MaterialTheme.typography.labelSmall,
                maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
        }
        when {
            downloading -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
            }
            downloaded && !localEdition -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, "已下载，可离线阅读", Modifier.size(if (compact) 15.dp else 17.dp),
                    tint = if (compact) DetailSecondary else colors.primary)
            }
            localEdition -> Unit
            chapter.locked -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(17.dp), tint = DetailSecondary)
            }
            downloadError != null -> NovelDetailTool(Icons.Outlined.Refresh,
                "重试下载${chapter.title}", quiet = compact, onClick = onDownload)
            else -> NovelDetailTool(Icons.Outlined.Download, "下载${chapter.title}", quiet = compact, onClick = onDownload)
        }
    }
    HorizontalDivider(color = DetailLine)
}
