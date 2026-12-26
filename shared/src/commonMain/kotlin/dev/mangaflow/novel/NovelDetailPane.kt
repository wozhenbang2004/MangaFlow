package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ChapterSearchField
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.DetailAction
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DetailActionDock
import dev.mangaflow.ui.DetailBackground
import dev.mangaflow.ui.DetailDockContent
import dev.mangaflow.ui.DetailDockOption
import dev.mangaflow.ui.DetailForeground
import dev.mangaflow.ui.DetailSecondary
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.rememberMatchingChapters
import dev.mangaflow.ui.screenFitContentInsets
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class NovelDetailSheet { VOLUMES, INTRODUCTION }

private data class NovelDirectoryAnchor(val chapterId: String, val offset: Int)
private val novelDirectorySaver = listSaver<MutableMap<String, NovelDirectoryAnchor>, String>(
    save = { anchors -> anchors.flatMap { (volume, anchor) -> listOf(volume, anchor.chapterId, anchor.offset.toString()) } },
    restore = { saved -> saved.chunked(3).associate { it[0] to NovelDirectoryAnchor(it[1], it[2].toInt()) }.toMutableMap() },
)
private data class NovelDirectoryJump(val volume: String, val chapterId: String? = null, val focus: Boolean = false)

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
    offlineDirectory: Boolean = false,
    onRetryDirectory: (() -> Unit)? = null,
) {
    val book = detail.book
    val sourceName = sourceLabel(book.sourceId)
    val owner = remember(book.sourceId, book.id) { "novel:${book.sourceId}:${book.id}" }
    val arrival = rememberSceneArrival(owner, canRestoreFocus && !sourceSheetOpen)
    val volumes = remember(detail.volumes) { detail.volumes.distinctBy(NovelVolume::id) }
    val activeVolume = detail.volumes.firstOrNull { it.id == openVolume }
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
    val matching = rememberMatchingChapters(searchable, query)
    val visible = remember(query, matching, chapters) {
        (if (query.isBlank()) chapters else matching.orEmpty().map { chapters[it.index] }).distinctBy(NovelChapter::id)
    }
    val directory = key(owner, openVolume, "chapters") { rememberLazyListState() }
    val catalogueIndex = 1
    val chapterList = if (searchOpen && query.isNotBlank()) key(owner, openVolume, query) {
        val position = rememberLazyListState(initialFirstVisibleItemIndex = catalogueIndex)
        // Measuring just the header and status must not consume a restored result position.
        if (matching == null || chapterLoading && chapters.isEmpty()) {
            remember { LazyListState(catalogueIndex) }
        } else position
    } else directory
    val positions = rememberSaveable(owner, saver = novelDirectorySaver) { mutableMapOf<String, NovelDirectoryAnchor>() }
    var jump by remember(owner) { mutableStateOf<NovelDirectoryJump?>(null) }
    val showHeaderTitle by remember(chapterList) { derivedStateOf { chapterList.firstVisibleItemIndex > 0 } }
    val scope = rememberCoroutineScope()
    val motion = LocalMotionEnabled.current
    val feedback = rememberFeelFeedback()
    val keyboardInput = rememberKeyboardNavigation()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val first = remember(chapters, downloaded) { chapters.firstOrNull { !it.locked || it.id in downloaded } }
    val allowVolumeDownload = onDownloadVolume != null
    val pendingVolume = remember(chapters, downloaded, downloading, allowVolumeDownload) {
        if (!allowVolumeDownload) emptyList() else chapters.filter {
            !it.locked && it.id !in downloaded && it.id !in downloading
        }
    }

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
    val jumpToCatalogue: () -> Unit = {
        scope.launch {
            if (motion) chapterList.animateScrollToItem(catalogueIndex)
            else chapterList.scrollToItem(catalogueIndex)
        }
    }
    LaunchedEffect(findRequest) {
        if (findRequest != consumedFind) {
            consumedFind = findRequest
            searchOpen = true
            searchFocus++
            jumpToCatalogue()
        }
    }
    fun enterVolume(id: String, chapterId: String? = null) {
        if (id != openVolume) {
            openVolume?.let { currentVolume ->
                val item = directory.layoutInfo.visibleItemsInfo.firstOrNull { it.index == directory.firstVisibleItemIndex }
                val chapter = chapters.firstOrNull { rowKey(it) == item?.key }
                if (chapter != null) positions[currentVolume] = NovelDirectoryAnchor(chapter.id, directory.firstVisibleItemScrollOffset)
                else if (item != null) positions.remove(currentVolume)
            }
            feedback.perform(FeelEvent.Selection)
            onVolume(id)
        }
        searchOpen = false
        query = ""
        jump = NovelDirectoryJump(id, chapterId, keyboardInput())
    }
    LaunchedEffect(jump, openVolume, directory, visible, chapterLoading, chapterError) {
        val request = jump ?: return@LaunchedEffect
        if (request.volume != openVolume || chapterLoading) return@LaunchedEffect
        val anchor = positions[request.volume]
        val index = visible.indexOfFirst { it.id == (request.chapterId ?: anchor?.chapterId) }
        if (index < 0 || chapterError != null) directory.scrollToItem(catalogueIndex)
        else {
            val offset = if (request.chapterId == null) anchor?.offset ?: 0 else 0
            directory.scrollToItem(catalogueIndex + 1 + index, offset)
        }
        if (request.focus && keyboardInput()) {
            val target = visible.getOrNull(index)?.takeIf { !it.locked || it.id in downloaded } ?: first
            if (target != null) returnTarget = rowKey(target)
        }
        jump = null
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
    val keyboard = keyboardInput()
    LaunchedEffect(returnTarget, keyboard, canRestoreFocus, windowFocused, sheet, sourceSheetOpen, openVolume,
        chapterLoading, chapterError, visible, readTarget, matching != null) {
        val target = returnTarget ?: return@LaunchedEffect
        if (!canRestoreFocus || !windowFocused || sheet != null || sourceSheetOpen) return@LaunchedEffect
        if (!keyboard) {
            returnTarget = null
            return@LaunchedEffect
        }
        when (target) {
            "find" -> {
                if (searchOpen) searchFocus++
                returnTarget = null
                return@LaunchedEffect
            }
            "read" -> if (readTarget == null) {
                if (!chapterLoading && (openVolume != null || volumes.isEmpty())) returnTarget = null
                return@LaunchedEffect
            }
            else -> {
                if (chapterLoading || matching == null || openVolume == null && volumes.isNotEmpty()) return@LaunchedEffect
                val index = visible.indexOfFirst { rowKey(it) == target && (!it.locked || it.id in downloaded) }
                if (index < 0) {
                    returnTarget = "read".takeIf { readTarget != null }
                    return@LaunchedEffect
                }
                val viewport = snapshotFlow { chapterList.layoutInfo.visibleItemsInfo }.first { it.isNotEmpty() }
                if (viewport.none { it.key == target }) {
                    chapterList.scrollToItem(catalogueIndex + 1 + index + (if (chapterError == null) 0 else 1))
                }
            }
        }
        withFrameNanos {}
        if (keyboardInput()) runCatching { returnFocus.requestFocus() }
        returnTarget = null
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    BackHandler(searchOpen && sheet == null && !sourceSheetOpen && canRestoreFocus) { chooseSearch() }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(DetailBackground)
            .windowInsetsPadding(screenFitContentInsets())
            .imePadding().onPreviewKeyEvent { event ->
            if (!desktop || !canRestoreFocus || sheet != null || sourceSheetOpen ||
                !event.isCtrlPressed || event.key != Key.F) false
            else {
                if (event.type == KeyEventType.KeyDown) {
                    searchOpen = true
                    searchFocus++
                    jumpToCatalogue()
                }
                true
            }
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        val inset = MangaLayout.sidePadding(maxWidth)
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val short = maxHeight < 416.dp
        val split = maxWidth >= 860.dp * scale && maxHeight >= 480.dp * scale
        val wideArtwork = !short && !split && maxWidth >= 740.dp * scale
        val pageWidth = if (split) 1180.dp else MangaLayout.DetailWidth
        val sideWidth = minOf(maxWidth, pageWidth) * .34f
        val catalogueWidth = minOf(maxWidth, pageWidth) - (if (split) sideWidth else 0.dp) - inset * 2
        val compactTools = catalogueWidth < (if (volumes.isNotEmpty()) 402.dp else 284.dp) * scale
        val coverHeight = when {
            short -> 100.dp
            split -> (maxHeight * .32f).coerceIn(156.dp, 268.dp)
            wideArtwork && maxHeight >= 630.dp -> 226.dp
            wideArtwork -> 176.dp
            else -> 142.dp
        }
        val summary: @Composable () -> Unit = {
            NovelDetailHero(
                book, sourceName, sourceCount, coverHeight, wideArtwork, short, arrival,
                stacked = split || maxWidth - inset * 2 < 218.dp * scale,
                onSources = onOpenSources,
                onIntroduction = { sheet = NovelDetailSheet.INTRODUCTION },
                remoteFavorite = remoteFavorite, remoteFavoriteLoading = remoteFavoriteLoading,
                onRemoteFavorite = onRemoteFavorite,
            )
        }
        Column(Modifier.widthIn(max = pageWidth).fillMaxSize()) {
            PageTitleHeader(
                title = book.title,
                backdrop = backdrop,
                modifier = Modifier.padding(horizontal = inset, vertical = 6.dp).sceneArrival(arrival),
                navigation = {
                    MotionIconButton(onBack, tooltip = "返回") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(20.dp))
                    }
                },
                summary = if (!split && showHeaderTitle) ({
                    Text(book.title, color = DetailForeground, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }) else null,
                actions = {
                    DetailAction(
                        if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        if (saved) "移出书架" else "加入书架", selected = saved, onClick = onSave,
                    )
                    DetailAction(
                        Icons.Outlined.NotificationsNone,
                        if (following) "取消追更" else "追更", selected = following, onClick = onFollow,
                    )
                    onOpenTracking?.let { action ->
                        DetailAction(Icons.Outlined.Sync, "小说追踪", onClick = action)
                    }
                },
            )
            Row(Modifier.weight(1f).fillMaxWidth().mangaHazeSource(backdrop)) {
                if (split) Column(Modifier.width(sideWidth).fillMaxHeight().verticalScroll(rememberScrollState())
                    .padding(start = inset, end = 12.dp, top = 12.dp, bottom = 24.dp)) { summary() }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = chapterList,
                        contentPadding = PaddingValues(start = inset, end = inset, top = 6.dp, bottom = 12.dp),
                    ) {
                        item("summary") {
                            // The same list anchor survives a window crossing the split threshold.
                            if (split) Spacer(Modifier.height(1.dp)) else summary()
                        }
                        item("catalogue") {
                            if (!split) Spacer(Modifier.height(24.dp))
                            val catalogueActions: @Composable () -> Unit = {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    onOpenComments?.let { action ->
                                        DetailAction(Icons.Outlined.ChatBubbleOutline, "评论", onClick = action)
                                    }
                                    DetailAction(Icons.Outlined.Search, "查找章节", selected = searchOpen,
                                        enabled = chapters.isNotEmpty() || searchOpen, onClick = chooseSearch)
                                    if (onDownloadVolume != null && pendingVolume.isNotEmpty()) {
                                        DetailAction(Icons.Outlined.Download, "下载本卷", onClick = { onDownloadVolume(pendingVolume) })
                                    }
                                }
                            }
                            // Let measured labels and tools choose their line instead of making the
                            // last action absorb the excess width of a long volume name or chapter count.
                            FlowRow(
                                Modifier.fillMaxWidth().heightIn(min = 44.dp).sceneArrival(arrival, 3),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("章节", Modifier.semantics { heading() }, color = DetailForeground,
                                        style = MaterialTheme.typography.titleMedium)
                                    if (chapters.isNotEmpty()) {
                                        Text(when {
                                            query.isBlank() -> chapters.size.toString()
                                            matching == null -> "查找中"
                                            else -> "${visible.size} / ${chapters.size}"
                                        },
                                            color = DetailSecondary, style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (volumes.size > 1) {
                                    MotionTextButton(onClick = { sheet = NovelDetailSheet.VOLUMES },
                                        modifier = Modifier.widthIn(max = minOf(190.dp, catalogueWidth * .50f)),
                                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                                        Text(activeVolume?.title?.ifBlank { "分卷" } ?: "选择分卷",
                                            Modifier.weight(1f, fill = false), color = DetailForeground,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Spacer(Modifier.width(4.dp))
                                        Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = DetailSecondary)
                                    }
                                } else if (activeVolume?.title?.isNotBlank() == true) {
                                    Text(activeVolume.title, Modifier.widthIn(max = 138.dp), color = DetailSecondary,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                                }
                                if (!compactTools) catalogueActions()
                            }
                            if (compactTools) FlowRow(Modifier.fillMaxWidth().sceneArrival(arrival, 3),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically) {
                                if (checkpoint != null && volumes.any { it.id == checkpoint.volumeId }) {
                                    MotionTextButton(onClick = { enterVolume(checkpoint.volumeId, checkpoint.chapter.id) },
                                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Text("定位上次阅读", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                catalogueActions()
                            }
                            if (offlineDirectory) {
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(if (onRetryDirectory == null) "已显示离线章节，正在更新目录" else "仅显示已下载的章节",
                                        Modifier.weight(1f), color = DetailSecondary, style = MaterialTheme.typography.bodySmall)
                                    if (onRetryDirectory != null) MotionTextButton(onClick = onRetryDirectory) { Text("重试完整目录") }
                                }
                            }
                            if (searchOpen) {
                                val firstMatch = visible.firstOrNull { !it.locked || it.id in downloaded }
                                ChapterSearchField(query, { query = it }, searchFocus,
                                    active = canRestoreFocus && sheet == null && !sourceSheetOpen,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    openMatchKey = firstMatch?.let { owner to rowKey(it) }, acceptNumpadEnter = desktop,
                                    placeholder = "卷名、章号或 12-20、23",
                                    onOpenMatch = firstMatch?.let { target -> { openChapter(target, "find") } },
                                    showKeyboardOnOpen = !desktop, showFindShortcut = desktop)
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        if (chapterLoading || chapterError != null || visible.isEmpty()) {
                            item("catalogue-status") {
                                when {
                                    chapterLoading -> QuietLoading("正在读取${sourceName}目录")
                                    chapterError != null -> {
                                        val retry = onRetryVolume ?: openVolume?.let { id -> { onVolume(id) } }
                                        EmptyMessage("章节读取失败", chapterError, "重试".takeIf { retry != null }) { retry?.invoke() }
                                    }
                                    matching == null -> QuietLoading("正在查找本卷章节")
                                    query.isNotBlank() -> EmptyMessage("未匹配到章节", "试试卷号、章号或其他标题关键词。")
                                    detail.volumes.isNotEmpty() && openVolume == null ->
                                        EmptyMessage("请选择分卷", "选择后查看对应章节。", "选择分卷") { sheet = NovelDetailSheet.VOLUMES }
                                    else -> EmptyMessage("暂无章节", "${sourceName}暂未提供这一卷的章节。")
                                }
                            }
                        }
                        itemsIndexed(visible, key = { _, chapter -> rowKey(chapter) }) { index, chapter ->
                            val isDownloaded = chapter.id in downloaded
                            val isDownloading = chapter.id in downloading
                            val error = downloadErrors[chapter.id]
                            NovelChapterRow(
                                chapter, isDownloaded, isDownloading, error,
                                modifier = Modifier.sceneArrival(if (index < 8) arrival else null, 4 + index / 3, 9.dp),
                                isCurrent = checkpoint?.volumeId == openVolume && checkpoint?.chapter?.id == chapter.id,
                                localEdition = localEdition,
                                onRead = { openChapter(chapter, rowKey(chapter)) }, onDownload = { onDownload(chapter) },
                                readingModifier = if (returnTarget == rowKey(chapter)) Modifier.focusRequester(returnFocus) else Modifier,
                            )
                        }
                    }
                    if (desktop) DesktopVerticalScrollbar(chapterList, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
                }
            }
            if (readTarget != null) {
                val actionTitle = if (checkpoint != null) "继续阅读" else "开始阅读"
                val destination = if (checkpoint != null) "第 ${checkpoint.blockIndex + 1L} 段 · ${readTarget.title}" else readTarget.title
                val options = buildList {
                    if (checkpoint != null && first != null && (openVolume != checkpoint.volumeId || first.id != checkpoint.chapter.id)) {
                        add(DetailDockOption("从本卷第一章开始", desktopIcon = Icons.Outlined.RestartAlt) { openChapter(first, "read") })
                    }
                    if (checkpoint != null && volumes.any { it.id == checkpoint.volumeId }) {
                        add(DetailDockOption("定位到上次阅读", desktopIcon = Icons.Outlined.MyLocation) {
                            enterVolume(checkpoint.volumeId, checkpoint.chapter.id)
                        })
                    }
                    add(DetailDockOption("章节列表", desktopIcon = Icons.Outlined.ViewList, onClick = jumpToCatalogue))
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 6.dp)) {
                    DetailActionDock(owner, backdrop,
                        DetailDockContent(actionTitle, if (checkpoint != null) "继续" else "阅读", destination,
                            "$actionTitle，$destination"),
                        canActivate = true, active = sheet == null && !sourceSheetOpen, persistent = desktop,
                        modifier = if (returnTarget == "read") Modifier.focusRequester(returnFocus) else Modifier,
                        optionsLabel = "阅读选项", options = options, onActivate = readerAction)
                }
            }
        }
    }

    sheet?.let { current ->
        MotionBottomSheet(onDismissRequest = { sheet = null }, backdrop = backdrop, desktopCloseButton = true) { dismiss ->
            val sheetTitle = when (current) {
                NovelDetailSheet.VOLUMES -> "分卷目录"
                NovelDetailSheet.INTRODUCTION -> "作品简介"
            }
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
                Text(sheetTitle, Modifier.padding(top = 4.dp, bottom = 10.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, color = DetailForeground)
                when (current) {
                    NovelDetailSheet.VOLUMES -> LazyColumn(
                        Modifier.heightIn(max = 416.dp),
                        state = rememberLazyListState(volumes.indexOfFirst { it.id == openVolume }.coerceAtLeast(0)),
                    ) {
                        itemsIndexed(volumes, key = { _, volume -> volume.id }) { index, volume ->
                            NovelDetailChoice(
                                volume.title.ifBlank { "第 ${index + 1} 卷" },
                                volume.chapters.takeIf { it.isNotEmpty() }?.let { "${it.size} 章" },
                                selected = volume.id == openVolume, readingVolume = volume.id == checkpoint?.volumeId,
                                onClick = {
                                    dismiss()
                                    enterVolume(volume.id)
                                },
                            )
                        }
                    }
                    NovelDetailSheet.INTRODUCTION -> SelectionContainer {
                        Text(book.summary, Modifier.fillMaxWidth().heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()), color = DetailForeground,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp))
                    }
                }
            }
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
    arrival: State<Float>?,
    stacked: Boolean,
    onSources: (() -> Unit)?,
    onIntroduction: () -> Unit,
    remoteFavorite: Boolean?,
    remoteFavoriteLoading: Boolean,
    onRemoteFavorite: (() -> Unit)?,
) {
    val cover: @Composable () -> Unit = {
        NovelCover(book, Modifier.size(width = coverHeight * (2f / 3f), height = coverHeight)
            .sceneArrival(arrival, 1).mangaCoverCard(8.dp, shadowRadius = 6.dp), contentScale = ContentScale.Fit)
    }
    val identity: @Composable (Modifier) -> Unit = { placement ->
        Column(placement.sceneArrival(arrival, 2), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.title, Modifier.semantics { heading() }, color = DetailForeground,
                    style = if (wideArtwork) browseTitleStyle(30.sp, 38.sp) else browseTitleStyle(22.sp, 28.sp),
                    maxLines = if (short) 2 else 3, overflow = TextOverflow.Ellipsis)
                if (book.author.isNotBlank()) {
                    Text(book.author, color = DetailSecondary, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val sourceText = if (sourceCount > 1) "$sourceName · $sourceCount 个来源" else sourceName
                val sourceBadge: @Composable RowScope.() -> Unit = {
                    ChapterSourceLogo(book.sourceId, sourceName, Modifier.size(16.dp))
                    Text(sourceText, Modifier.weight(1f, fill = false).padding(start = 4.dp), color = DetailSecondary,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (onSources != null) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = DetailSecondary)
                    }
                }
                if (onSources == null) Row(verticalAlignment = Alignment.CenterVertically) { sourceBadge() }
                else MotionTextButton(onSources, contentPadding = PaddingValues(horizontal = 0.dp)) { sourceBadge() }
                if (book.latest.isNotBlank()) {
                    Text("更新 · ${book.latest}", color = DetailSecondary, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (onRemoteFavorite != null) {
                    val favoriteStatus = when {
                        remoteFavoriteLoading -> "正在同步"
                        remoteFavorite == true -> "已收藏"
                        remoteFavorite == false -> "未收藏"
                        else -> "状态不可用"
                    }
                    MotionTextButton(
                        onRemoteFavorite,
                        enabled = !remoteFavoriteLoading,
                        modifier = Modifier.semantics { stateDescription = favoriteStatus },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        if (remoteFavoriteLoading) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                        else Icon(if (remoteFavorite == true) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            null, Modifier.size(16.dp))
                        Text(if (remoteFavorite == null && !remoteFavoriteLoading) "查询拷贝收藏" else "拷贝收藏",
                            Modifier.padding(start = 4.dp), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    val synopsis: @Composable () -> Unit = {
        if (book.summary.isNotBlank()) {
            val interaction = remember { MutableInteractionSource() }
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).sceneArrival(arrival, 2)
                .clickable(interaction, indication = null, role = Role.Button, onClickLabel = "展开简介", onClick = onIntroduction)
                .motionPress(interaction, pressedScale = .985f),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(book.summary, Modifier.weight(1f), color = DetailSecondary,
                    style = MaterialTheme.typography.bodySmall, maxLines = if (short) 1 else if (wideArtwork) 3 else 2,
                    overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = DetailSecondary)
            }
        }
    }
    // Keep the book's identity and synopsis together, but do not squeeze the synopsis
    // into the narrow strip beside a portrait cover. Both layouts stay in the original list slot.
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (stacked) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { cover() }
            identity(Modifier.fillMaxWidth())
        } else Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (wideArtwork) 24.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            cover()
            identity(Modifier.weight(1f))
        }
        synopsis()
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
    readingVolume: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val highlight = if (selected) Modifier.background(DetailForeground.copy(alpha = .07f)) else Modifier
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
        .then(highlight)
        .selectable(selected, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
        .motionPress(interaction, pressedScale = .985f)
        .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (sourceId != null) ChapterSourceLogo(sourceId, title, Modifier.size(18.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = DetailForeground, style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (subtitle != null) Text(subtitle, color = DetailSecondary,
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (readingVolume) Icon(Icons.Filled.Bookmark, "上次阅读的分卷", Modifier.size(16.dp), tint = DetailSecondary)
        if (selected) Icon(Icons.Outlined.Check, "当前选择", Modifier.size(18.dp), tint = DetailForeground)
    }
}

@Composable
private fun NovelChapterRow(
    chapter: NovelChapter,
    downloaded: Boolean,
    downloading: Boolean,
    downloadError: String?,
    isCurrent: Boolean,
    localEdition: Boolean,
    onRead: () -> Unit,
    onDownload: () -> Unit,
    readingModifier: Modifier,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val readable = !chapter.locked || downloaded
    val status = when {
        downloading -> "下载中"
        downloadError != null && !downloaded -> downloadError
        !readable -> "来源限制此章"
        isCurrent -> "读到这里"
        downloaded && !localEdition -> "已下载，可离线阅读"
        else -> null
    }
    val markerInk = DetailForeground
    val highlight = if (isCurrent) Modifier.background(markerInk.copy(alpha = .07f), RoundedCornerShape(12.dp)) else Modifier
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).then(highlight),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).then(readingModifier)
            .clickable(interaction, indication = null, enabled = readable, role = Role.Button,
                onClickLabel = "阅读${chapter.title}", onClick = onRead)
            .semantics { if (isCurrent) stateDescription = "读到这里" }
            .motionPress(interaction, enabled = readable, pressedScale = .985f)
            .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp)) {
                if (isCurrent) Spacer(Modifier.fillMaxSize().background(markerInk, RoundedCornerShape(2.dp)))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(chapter.title, color = if (readable) DetailForeground else DetailSecondary,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal)
                if (status != null) Text(status, color = if (downloadError != null && !downloading && !downloaded) colors.error
                    else DetailSecondary, style = MaterialTheme.typography.labelSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        when {
            downloading -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
            }
            downloaded && !localEdition -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, "已下载，可离线阅读", Modifier.size(17.dp), tint = colors.primary)
            }
            localEdition -> Unit
            chapter.locked -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(17.dp), tint = DetailSecondary)
            }
            downloadError != null -> DetailAction(Icons.Outlined.Refresh, "重试下载${chapter.title}", onClick = onDownload)
            else -> DetailAction(Icons.Outlined.Download, "下载${chapter.title}", onClick = onDownload)
        }
    }
    Spacer(Modifier.height(4.dp))
}
