package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreHoriz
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import dev.mangaflow.ui.CompactSearchResumeButton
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
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.ChapterOrderControl
import dev.mangaflow.ui.ChapterSearchField
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.DetailAction
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DetailActionDock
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
import dev.mangaflow.ui.SearchLayerBackHandler
import dev.mangaflow.ui.dismissSearchKeyboardOnScroll
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.rememberMatchingChapters
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.ui.searchMatchText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class NovelDetailSheet { VOLUMES, INTRODUCTION, DOWNLOAD }

private data class NovelDirectoryAnchor(val chapterId: String, val offset: Int)
private val novelDirectorySaver = listSaver<MutableMap<String, NovelDirectoryAnchor>, String>(
    save = { anchors -> anchors.flatMap { (volume, anchor) -> listOf(volume, anchor.chapterId, anchor.offset.toString()) } },
    restore = { saved -> saved.chunked(3).associate { it[0] to NovelDirectoryAnchor(it[1], it[2].toInt()) }.toMutableMap() },
)
private data class NovelDirectoryJump(val volume: String, val chapterId: String? = null, val focus: Boolean = false)

@Composable
internal fun NovelDetailPane(
    detail: NovelDetail,
    sourceCount: Int,
    openVolume: String?,
    chapters: List<NovelChapter>,
    chapterLoading: Boolean,
    chapterError: String?,
    refreshError: String?,
    chapterPositions: Map<String, Int>,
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
    onRestart: (NovelChapter) -> Unit,
    onResume: () -> Unit,
    directoryChapter: String?,
    onDirectoryLocated: () -> Unit,
    onDownload: (NovelChapter) -> Unit,
    onSave: () -> Unit,
    onFollow: () -> Unit,
    sourceLabel: (String) -> String = { it },
    onRetryVolume: (() -> Unit)? = null,
    retryLabel: String? = "重试",
    downloadErrors: Map<String, String> = emptyMap(),
    onDownloadVolume: ((List<NovelChapter>) -> Unit)? = null,
    remoteFavorite: Boolean? = null,
    remoteFavoriteLoading: Boolean = false,
    onRemoteFavorite: (() -> Unit)? = null,
    onOpenComments: (() -> Unit)? = null,
    onOpenTracking: (() -> Unit)? = null,
    findRequest: Int = 0,
    offlineDirectory: Boolean = false,
    offlineVolumesOnly: Boolean = false,
    directoryRefreshPending: Boolean = false,
    onRetryDirectory: (() -> Unit)? = null,
    onLayerBackChange: ((() -> Unit)?) -> Unit = {},
) {
    val book = detail.book
    val sourceName = sourceLabel(book.sourceId)
    val owner = remember(book.key) { "novel:${book.key.homeResumeKey()}" }
    val arrival = rememberSceneArrival(owner, canRestoreFocus && !sourceSheetOpen)
    val volumes = remember(detail.volumes) { detail.volumes.distinctBy(NovelVolume::id) }
    val activeVolume = volumes.firstOrNull { it.id == openVolume }
    val ordinals = remember(chapters) { chapters.withIndex().associate { (i, chapter) -> chapter.id to i + 1 } }
    val localCount = remember(chapters, downloaded) { chapters.count { it.id in downloaded } }
    val checkpoint = resume?.takeIf { it.book.sourceId == book.sourceId && it.book.id == book.id }
    // SaveableStateProvider restores a book, even when the reader crossed into a
    // different volume. The volume must be in the save key, not only in inputs.
    var query by key(owner, openVolume) { rememberSaveable { mutableStateOf("") } }
    var searchOpen by key(owner, openVolume) { rememberSaveable { mutableStateOf(false) } }
    var searchFocus by key(owner, openVolume) { rememberSaveable { mutableIntStateOf(0) } }
    var historyOnly by key(owner, openVolume) { rememberSaveable { mutableStateOf(false) } }
    var offlineOnly by key(owner, openVolume) { rememberSaveable { mutableStateOf(false) } }
    val searchable = if (query.isBlank()) emptyList() else remember(chapters, activeVolume?.title) {
        chapters.mapIndexed { index, chapter -> Chapter(chapter.id, chapter.title, index, activeVolume?.title.orEmpty()) }
    }
    var consumedFind by remember(owner) { mutableIntStateOf(findRequest) }
    var sheet by remember(owner) { mutableStateOf<NovelDetailSheet?>(null) }
    var downloadVolume by remember(owner) { mutableStateOf<String?>(null) }
    LaunchedEffect(openVolume, sheet) {
        if (sheet == NovelDetailSheet.DOWNLOAD && openVolume != downloadVolume) sheet = null
    }
    val matching = rememberMatchingChapters(searchable, query)
    var reversed by rememberSaveable(owner) { mutableStateOf(false) }
    val canFilter = !localEdition && !offlineDirectory && localCount > 0
    val known = remember(chapters, chapterPositions) { chapters.count { it.id in chapterPositions } }
    val showingHistory = known > 0 && historyOnly
    val filtered = canFilter && offlineOnly || showingHistory
    val matches = remember(query, matching, chapters) {
        (if (query.isBlank()) chapters else matching.orEmpty().map { chapters[it.index] }).distinctBy(NovelChapter::id)
    }
    val subset = when {
        showingHistory -> remember(matches, chapterPositions) { matches.filter { it.id in chapterPositions } }
        filtered -> remember(matches, downloaded) { matches.filter { it.id in downloaded } }
        else -> matches
    }
    // Native ordering still owns chapter numbers, downloads and reader adjacency.
    val visible = if (reversed) remember(subset) { subset.asReversed() } else subset
    val savedDirectory = key(owner, openVolume, "chapters") { rememberLazyGridState() }
    val directory = if (chapterLoading && chapters.isEmpty()) remember { LazyGridState() } else savedDirectory
    val catalogueIndex = 1
    val chapterList = if (filtered || searchOpen && query.isNotBlank()) key(owner, openVolume, query, offlineOnly, historyOnly) {
        val position = rememberLazyGridState(initialFirstVisibleItemIndex = catalogueIndex)
        if (matching == null || chapterLoading && chapters.isEmpty()) remember { LazyGridState(catalogueIndex) } else position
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
    val allowVolumeDownload = onDownloadVolume != null && !offlineDirectory && !chapterLoading && chapterError == null &&
        refreshError == null && !directoryRefreshPending && !(canFilter && offlineOnly)
    val pendingVolume = remember(chapters, downloaded, downloading, downloadErrors, allowVolumeDownload) {
        if (!allowVolumeDownload) emptyList() else chapters.filter {
            !it.locked && it.id !in downloaded && it.id !in downloading && it.id !in downloadErrors
        }.distinctBy(NovelChapter::id)
    }
    val canLocate = checkpoint != null && volumes.any { it.id == checkpoint.volumeId }
    val active = canRestoreFocus && sheet == null && !sourceSheetOpen
    var more by remember(owner, active) { mutableStateOf(false) }

    fun rowKey(chapter: NovelChapter): String {
        val volume = openVolume.orEmpty()
        return "chapter:${volume.length}:$volume${chapter.id}"
    }
    var launchTarget by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    var returnTarget by remember(owner) { mutableStateOf(launchTarget.takeIf { directoryChapter == null }) }
    val returnFocus = remember(owner) { FocusRequester() }
    fun openChapter(chapter: NovelChapter, target: String) {
        launchTarget = target.takeIf { keyboardInput() }
        onRead(chapter)
    }
    val jumpToCatalogue: () -> Unit = {
        jump = null
        scope.launch {
            if (motion) chapterList.animateScrollToItem(catalogueIndex)
            else chapterList.scrollToItem(catalogueIndex)
        }
    }
    LaunchedEffect(findRequest) {
        if (findRequest != consumedFind) {
            consumedFind = findRequest
            if (!active || more || openVolume == null || chapters.isEmpty()) return@LaunchedEffect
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
        }
        onVolume(id)
        searchOpen = false
        historyOnly = false
        offlineOnly = false
        query = ""
        jump = NovelDirectoryJump(id, chapterId, keyboardInput())
    }
    LaunchedEffect(owner) { launchTarget = null }
    LaunchedEffect(owner, directoryChapter, openVolume, chapterLoading) {
        if (directoryChapter == null || openVolume == null || chapterLoading) return@LaunchedEffect
        // Only the explicit directory button follows the reader across chapters and volumes.
        // Ordinary Back to the same volume keeps its filters, position and keyboard target.
        enterVolume(openVolume, directoryChapter)
        onDirectoryLocated()
    }
    LaunchedEffect(jump, openVolume, directory, visible, chapterLoading, chapterError, directoryRefreshPending) {
        val request = jump ?: return@LaunchedEffect
        if (request.volume != openVolume || chapterLoading) return@LaunchedEffect
        val anchor = positions[request.volume]
        val index = visible.indexOfFirst { it.id == (request.chapterId ?: anchor?.chapterId) }
        // An interim offline list may omit the current online chapter. Keep it readable
        // while the complete catalogue resolves, even if both lists end up identical.
        if (index < 0 && (request.chapterId != null || anchor != null) && directoryRefreshPending) return@LaunchedEffect
        if (index < 0 || chapterError != null) directory.scrollToItem(catalogueIndex)
        else {
            val offset = if (request.chapterId == null) anchor?.offset ?: 0 else 0
            directory.scrollToItem(catalogueIndex + 1 + index, offset)
        }
        if (request.focus && keyboardInput()) {
            val target = visible.getOrNull(index)?.takeIf { !it.locked || it.id in downloaded }
                ?: first.takeIf { request.chapterId == null }
            if (target != null) returnTarget = rowKey(target)
        }
        jump = null
    }
    val chooseSearch: () -> Unit = {
        jump = null
        searchOpen = !searchOpen
        if (searchOpen) {
            searchFocus++
            jumpToCatalogue()
        } else query = ""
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
    val dismissLayer: () -> Unit = {
        when {
            sheet != null -> sheet = null
            more -> more = false
            searchOpen -> chooseSearch()
            filtered -> {
                offlineOnly = false
                historyOnly = false
            }
        }
    }
    NovelBookBackEffect(sheet != null || more || searchOpen || filtered, onLayerBackChange, dismissLayer)
    SearchLayerBackHandler((searchOpen || filtered) && sheet == null && !sourceSheetOpen && canRestoreFocus, dismissLayer)

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .windowInsetsPadding(screenFitContentInsets())
            .imePadding().dismissSearchKeyboardOnScroll(searchOpen && canRestoreFocus)
            .onPreviewKeyEvent { event ->
            if (!desktop || !canRestoreFocus || sheet != null || more || sourceSheetOpen || openVolume == null || chapters.isEmpty() ||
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
        val split = maxWidth >= 888.dp * scale && maxHeight >= 500.dp * scale
        val wideArtwork = !short && maxWidth >= 664.dp * scale
        val pageWidth = if (split) 1320.dp else MangaLayout.DetailWidth
        val sideWidth = minOf(maxWidth, pageWidth) * .42f
        val catalogueWidth = minOf(maxWidth, pageWidth) - (if (split) sideWidth + 1.dp else 0.dp) - inset * 2
        val narrowTools = catalogueWidth < 420.dp * scale
        val longTitles = remember(chapters) { chapters.take(24).count { it.title.length > 28 } > 5 }
        val paired = !short && catalogueWidth >= (if (longTitles) 820.dp else 658.dp) * scale
        // Keep a way to unfollow legacy entries. The useful local action is
        // repairing a missing page without first having to navigate to it.
        val canFollow = !localEdition || following
        val repair = onRetryVolume?.takeIf {
            localEdition && chapters.isNotEmpty() && chapterError == null && refreshError == null && retryLabel != null
        }
        val compactHeader = maxWidth < 530.dp * scale && (canFollow || onOpenTracking != null || onOpenComments != null)
        val focusedSearch = short && searchOpen && query.isNotBlank()
        LaunchedEffect(compactHeader) { if (!compactHeader) more = false }
        val stackArtwork = (if (split) sideWidth else maxWidth) - inset * 2 < 264.dp * scale
        val coverHeight = when {
            short -> 106.dp
            split -> (sideWidth * .51f).coerceIn(186.dp, 268.dp)
            wideArtwork -> 222.dp
            else -> ((maxWidth - inset * 2) * .46f).coerceIn(120.dp, 194.dp)
        }
        val summary: @Composable () -> Unit = {
            NovelDetailHero(
                book, sourceName, sourceCount, coverHeight, wideArtwork, short, arrival,
                stacked = stackArtwork, split = split, volumeCount = volumes.size, offline = offlineVolumesOnly,
                currentVolume = activeVolume?.title.orEmpty(), chapterCount = chapters.size, recorded = known,
                onCatalogue = if (split) null else jumpToCatalogue,
                onSources = onOpenSources,
                onIntroduction = { sheet = NovelDetailSheet.INTRODUCTION },
                remoteFavorite = remoteFavorite, remoteFavoriteLoading = remoteFavoriteLoading,
                onRemoteFavorite = onRemoteFavorite,
            )
        }
        val tools: @Composable () -> Unit = {
            val count = when {
                chapterLoading || chapterError != null && chapters.isEmpty() -> null
                query.isBlank() && !filtered -> "${chapters.size} 章"
                matching == null -> "查找中"
                else -> "${visible.size} / ${chapters.size} 章"
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).sceneArrival(arrival, 3),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("目录", Modifier.semantics { heading() }, color = DetailForeground,
                        style = browseTitleStyle(20.sp, 26.sp))
                    if (count != null) Text(count,
                        color = DetailSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium)
                }
                if (chapters.size > 1) ChapterOrderControl(reversed, active, narrowTools) {
                    reversed = !reversed
                    jump = null
                    chapterList.requestScrollToItem(catalogueIndex)
                }
                if (checkpoint != null && canLocate) {
                    DetailAction(Icons.Outlined.MyLocation, "定位到上次阅读") {
                        enterVolume(checkpoint.volumeId, checkpoint.chapter.id)
                    }
                }
                DetailAction(Icons.Outlined.Search, if (searchOpen) "关闭查找" else "查找本卷章节",
                    selected = searchOpen, enabled = chapters.isNotEmpty() || searchOpen, onClick = chooseSearch)
                if (pendingVolume.isNotEmpty()) {
                    DetailAction(Icons.Outlined.Download, "选择下载章节") {
                        downloadVolume = openVolume
                        sheet = NovelDetailSheet.DOWNLOAD
                    }
                }
            }
            if (canFilter || known > 0) {
                val labels = buildList {
                    add("全部")
                    if (known > 0) add("有记录")
                    if (canFilter) add("已下载")
                }
                val totals = buildList {
                    add(chapters.size)
                    if (known > 0) add(known)
                    if (canFilter) add(localCount)
                }
                val selected = if (showingHistory) 1 else if (filtered) labels.lastIndex else 0
                NovelCollectionBar(labels, selected, { index ->
                    historyOnly = known > 0 && index == 1
                    offlineOnly = canFilter && index == labels.lastIndex
                    feedback.perform(FeelEvent.Selection)
                }, 0.dp, totals, active, unit = "章")
            }
            if (volumes.size > 1) NovelDetailVolumes(volumes, activeVolume?.id, checkpoint?.volumeId,
                onSelect = { enterVolume(it) }, onAll = { sheet = NovelDetailSheet.VOLUMES })
            else if (activeVolume?.title?.isNotBlank() == true) {
                Text(activeVolume.title, Modifier.padding(vertical = 6.dp), color = DetailSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            }
            if (checkpoint != null && checkpoint.volumeId == openVolume && !chapterLoading && !directoryRefreshPending &&
                chapterError == null && checkpoint.chapter.id !in ordinals) {
                Text("本卷目录暂未收录上次阅读的章节", Modifier.padding(vertical = 4.dp),
                    color = DetailSecondary, style = MaterialTheme.typography.bodySmall)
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
            if (refreshError != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("目录更新失败 · $refreshError", Modifier.weight(1f), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (onRetryDirectory != null && retryLabel != null)
                    MotionTextButton(onRetryDirectory, enabled = active) { Text(retryLabel) }
            }
            Spacer(Modifier.height(8.dp))
        }
        val searchField: @Composable () -> Unit = {
            if (searchOpen && directoryChapter == null) {
                val single = visible.singleOrNull()?.takeIf { chapter ->
                    query.isNotBlank() && openVolume != null && !chapterLoading && !directoryRefreshPending &&
                        chapterError == null && refreshError == null && matching != null && (!chapter.locked || chapter.id in downloaded)
                }
                ChapterSearchField(query, { query = it }, searchFocus, active = active && !more,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 4.dp),
                    openMatchKey = single?.let { owner to rowKey(it) }, acceptNumpadEnter = desktop,
                    placeholder = "本卷章名或章号，如 12-20、23",
                    onOpenMatch = single?.let { target -> { openChapter(target, "find") } },
                    submitSingleMatch = single != null && sheet == null,
                    showKeyboardOnOpen = !desktop, showFindShortcut = desktop)
            }
        }
        val readingDock: @Composable () -> Unit = {
            if (readTarget != null) {
                val actionTitle = if (checkpoint != null) "继续阅读" else "开始阅读"
                val destination = if (checkpoint != null) "章内位置 ${checkpoint.blockIndex + 1L} · ${readTarget.title}" else readTarget.title
                val options = buildList {
                    if (checkpoint != null && first != null) {
                        val firstLabel = if (first.id == chapters.firstOrNull()?.id) "从本卷第一章开始" else "从本卷首个可读章节开始"
                        add(DetailDockOption(firstLabel, desktopIcon = Icons.Outlined.RestartAlt) {
                            launchTarget = "read".takeIf { keyboardInput() }
                            onRestart(first)
                        })
                    }
                    if (checkpoint != null && canLocate) {
                        add(DetailDockOption("定位到上次阅读", desktopIcon = Icons.Outlined.MyLocation) {
                            enterVolume(checkpoint.volumeId, checkpoint.chapter.id)
                        })
                    }
                    if (volumes.size > 1) add(DetailDockOption("分卷目录", desktopIcon = Icons.Outlined.ViewList, opensSheet = true) {
                        sheet = NovelDetailSheet.VOLUMES
                    })
                    add(DetailDockOption("回到目录顶部", desktopIcon = Icons.Outlined.ViewList, onClick = jumpToCatalogue))
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 8.dp)) {
                    DetailActionDock(owner, backdrop,
                        DetailDockContent(actionTitle, if (checkpoint != null) "继续" else "阅读", destination,
                            "$actionTitle，$destination", showReadingOptions = true),
                        canActivate = true, active = active, persistent = split || desktop,
                        modifier = if (returnTarget == "read") Modifier.focusRequester(returnFocus) else Modifier,
                        optionsLabel = "阅读选项", options = options, onActivate = readerAction)
                }
            }
        }
        Column(Modifier.widthIn(max = pageWidth).fillMaxSize()) {
            PageTitleHeader(
                title = book.title,
                backdrop = backdrop,
                modifier = Modifier.padding(horizontal = inset, vertical = 6.dp).sceneArrival(arrival),
                navigation = {
                    val label = if (searchOpen) "关闭卷内查找" else "返回"
                    MotionIconButton(if (searchOpen) dismissLayer else onBack, tooltip = label) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, label, Modifier.size(20.dp))
                    }
                },
                summary = if (!split && showHeaderTitle) ({
                    Text(book.title, color = DetailForeground, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }) else null,
                actions = {
                    if (!split && showHeaderTitle) {
                        DetailAction(Icons.Outlined.ViewList, "回到目录工具栏", onClick = jumpToCatalogue)
                    }

                    DetailAction(
                        if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        if (saved) "移出书架" else "加入书架", selected = saved, onClick = onSave,
                    )
                    if (compactHeader) Box {
                        DetailAction(Icons.Outlined.MoreHoriz, "更多作品操作", selected = more, enabled = active) { more = !more }
                        AnchoredActionMenu(more, if (!more) emptyList() else buildList {
                            if (canFollow) add(ActionMenuEntry(if (following) "取消追更" else "追更",
                                icon = Icons.Outlined.NotificationsNone, selected = following, onClick = onFollow))
                            if (repair != null && retryLabel != null)
                                add(ActionMenuEntry(retryLabel, icon = Icons.Outlined.FileOpen, onClick = repair))
                            onOpenComments?.let { add(ActionMenuEntry("评论", icon = Icons.Outlined.ChatBubbleOutline, onClick = it)) }
                            onOpenTracking?.let { add(ActionMenuEntry("小说追踪", icon = Icons.Outlined.Sync, onClick = it)) }
                        }, onDismiss = { more = false }, backdrop = backdrop)
                    } else {
                        if (canFollow) DetailAction(Icons.Outlined.NotificationsNone,
                            if (following) "取消追更" else "追更", selected = following, onClick = onFollow)
                        if (repair != null && retryLabel != null)
                            DetailAction(Icons.Outlined.FileOpen, retryLabel, onClick = repair)
                        onOpenComments?.let { DetailAction(Icons.Outlined.ChatBubbleOutline, "评论", onClick = it) }
                        onOpenTracking?.let { DetailAction(Icons.Outlined.Sync, "小说追踪", onClick = it) }
                    }
                },
            )
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (split) {
                    Column(Modifier.width(sideWidth).fillMaxHeight()) {
                        val scroll = rememberScrollState()
                        Box(Modifier.weight(1f).fillMaxWidth().mangaHazeSource(backdrop)) {
                            Column(Modifier.fillMaxWidth().verticalScroll(scroll)
                                .padding(horizontal = inset, vertical = 8.dp)) { summary() }
                            if (desktop) DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                        readingDock()
                    }
                    Spacer(Modifier.width(1.dp).fillMaxHeight().background(DetailForeground.copy(alpha = .08f)))
                }
                Column(Modifier.weight(1f).fillMaxHeight().mangaHazeSource(backdrop)) {
                    searchField()
                    if (split) Column(Modifier.padding(horizontal = inset)) { tools() }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (paired) 2 else 1),
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            state = chapterList,
                            contentPadding = PaddingValues(start = inset, end = inset, top = 6.dp, bottom = 12.dp),
                        ) {
                            item("summary", span = { GridItemSpan(maxLineSpan) }) {
                                // The same list anchor survives a window crossing the split threshold.
                                if (split) Spacer(Modifier.height(1.dp)) else summary()
                            }
                            item("catalogue", span = { GridItemSpan(maxLineSpan) }) {
                                if (split) Spacer(Modifier.height(1.dp))
                                else if (focusedSearch) {
                                    val status = if (matching == null || chapterLoading) "查找中"
                                        else "匹配 ${visible.size} 章"
                                    Text(listOf(status, activeVolume?.title.orEmpty()).filter(String::isNotBlank).joinToString(" · "),
                                        Modifier.padding(vertical = 4.dp), color = DetailSecondary,
                                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                } else {
                                    Spacer(Modifier.height(16.dp))
                                    tools()
                                }
                            }
                            if (chapterLoading || chapterError != null || visible.isEmpty()) {
                                item("catalogue-status", span = { GridItemSpan(maxLineSpan) }) {
                                    when {
                                        chapterLoading -> QuietLoading("正在读取${sourceName}目录")
                                        chapterError != null -> {
                                            val retry = onRetryVolume ?: openVolume?.let { id -> { onVolume(id) } }
                                            EmptyMessage(if (localEdition) "本地目录暂时无法打开" else "章节读取失败",
                                                chapterError, retryLabel?.takeIf { retry != null }) { retry?.invoke() }
                                        }
                                        matching == null -> QuietLoading("正在查找本卷章节")
                                        showingHistory -> EmptyMessage("阅读记录中没有匹配项", "保留当前关键词，查找整卷。",
                                            "查看全部章节") { historyOnly = false }
                                        filtered -> EmptyMessage("已下载章节中没有匹配项", "保留当前关键词，查找整卷。",
                                            "查看全部章节") { offlineOnly = false }
                                        query.isNotBlank() -> EmptyMessage("本卷没有匹配的章节", "试试章名、章号或其他关键词。",
                                            "清空查找") { query = ""; searchFocus++ }
                                        detail.volumes.isNotEmpty() && openVolume == null ->
                                            EmptyMessage("请选择分卷", "选择后查看对应章节。", "选择分卷") { sheet = NovelDetailSheet.VOLUMES }
                                        else -> EmptyMessage("暂无章节", "${sourceName}暂未提供这一卷的章节。",
                                            "重试".takeIf { onRetryVolume != null }) { onRetryVolume?.invoke() }
                                    }
                                }
                            }
                            gridItemsIndexed(visible, key = { _, chapter -> rowKey(chapter) }) { index, chapter ->
                                val isDownloaded = chapter.id in downloaded
                                val isDownloading = chapter.id in downloading
                                val error = downloadErrors[chapter.id]
                                NovelChapterRow(
                                    chapter, isDownloaded, isDownloading, error,
                                    number = ordinals[chapter.id] ?: index + 1,
                                    searchTerm = query.trim(), savedBlock = chapterPositions[chapter.id],
                                    modifier = Modifier.sceneArrival(if (index < 8) arrival else null, 4 + index / 3, 9.dp),
                                    isCurrent = checkpoint?.volumeId == openVolume && checkpoint?.chapter?.id == chapter.id,
                                    localEdition = localEdition,
                                    onRead = { openChapter(chapter, rowKey(chapter)) }, onDownload = { onDownload(chapter) },
                                    onRestart = {
                                        launchTarget = rowKey(chapter).takeIf { keyboardInput() }
                                        onRestart(chapter)
                                    },
                                    readingModifier = if (returnTarget == rowKey(chapter)) Modifier.focusRequester(returnFocus) else Modifier,
                                )
                            }
                        }
                        if (desktop) DesktopVerticalScrollbar(chapterList, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
                    }
                }
            }
            // Let the keyboard and matches share a short phone viewport without the dock.
            if (!split && !(short && searchOpen)) readingDock()
        }
    }

    sheet?.let { current ->
        MotionBottomSheet(onDismissRequest = { sheet = null }, backdrop = backdrop, desktopCloseButton = true) { dismiss ->
            val acceptsCallbacks = LocalMotionSheetAcceptsCallbacks.current
            val sheetTitle = when (current) {
                NovelDetailSheet.VOLUMES -> "分卷目录"
                NovelDetailSheet.INTRODUCTION -> "作品简介"
                NovelDetailSheet.DOWNLOAD -> "选择下载章节"
            }
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
                Text(sheetTitle, Modifier.padding(top = 4.dp, bottom = 10.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, color = DetailForeground)
                when (current) {
                    NovelDetailSheet.VOLUMES -> NovelVolumePicker(
                        volumes, openVolume, checkpoint, chapters.size.takeIf { !chapterLoading && chapterError == null },
                    ) { chosen ->
                        if (acceptsCallbacks() && canRestoreFocus && volumes.any { it.id == chosen }) {
                            dismiss()
                            enterVolume(chosen)
                        }
                    }
                    NovelDetailSheet.INTRODUCTION -> SelectionContainer {
                        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(book.title, style = MaterialTheme.typography.titleMedium, color = DetailForeground)
                            Text(listOf(book.author, sourceName).filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.labelLarge, color = DetailSecondary)
                            Text(book.summary.trim(), color = DetailForeground, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp))
                        }
                    }
                    NovelDetailSheet.DOWNLOAD -> if (downloadVolume == openVolume && openVolume != null && onDownloadVolume != null) {
                        NovelDetailDownloads(activeVolume?.title.orEmpty(), pendingVolume,
                            if (query.isBlank() && !filtered) null else subset, enabled = canRestoreFocus && !sourceSheetOpen) { chosen ->
                            onDownloadVolume(chosen)
                            dismiss()
                        }
                    } else Unit
                }
            }
        }
    }
}

@Composable
private fun NovelVolumePicker(
    volumes: List<NovelVolume>, current: String?, checkpoint: NovelCheckpoint?, currentCount: Int?, onSelect: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    if (volumes.size > 6) CatalogueKeywordField(query, { query = it }, "输入卷名或序号", enabled = true,
        modifier = Modifier.padding(bottom = 8.dp))
    val term = query.trim()
    val rows = remember(volumes, term) {
        volumes.withIndex().filter { (index, volume) ->
            term.isEmpty() || volume.title.contains(term, ignoreCase = true) || term.toIntOrNull() == index + 1
        }
    }
    val list = key(term) {
        rememberLazyListState(if (term.isEmpty()) rows.indexOfFirst { it.value.id == current }.coerceAtLeast(0) else 0)
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp), state = list,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (rows.isEmpty()) item {
            Text("没有匹配的分卷", Modifier.padding(vertical = 20.dp), style = MaterialTheme.typography.bodyMedium,
                color = DetailSecondary)
        }
        items(rows, key = { it.value.id }) { (index, volume) ->
            val count = if (volume.id == current) currentCount else volume.chapters.size.takeIf { it > 0 }
            val caption = listOfNotNull(count?.let { "$it 章" },
                checkpoint?.takeIf { it.volumeId == volume.id }?.let { "读至 · ${it.chapter.title}" })
            NovelDetailChoice(volume.title.ifBlank { "第 ${index + 1} 卷" },
                caption.joinToString(" · ").takeIf { it.isNotBlank() }, selected = volume.id == current,
                readingVolume = volume.id == checkpoint?.volumeId, onClick = { onSelect(volume.id) })
        }
    }
}

/** An explicit subset of the current volume. A late catalogue update can remove choices, never add them silently. */
@Composable
private fun NovelDetailDownloads(
    title: String, pending: List<NovelChapter>, matches: List<NovelChapter>?, enabled: Boolean,
    onQueue: (List<NovelChapter>) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val initial = remember(matches, pending) {
        val keep = matches?.mapTo(mutableSetOf()) { it.id }
        pending.filter { keep == null || it.id in keep }.mapTo(mutableSetOf()) { it.id }
    }
    var chosen by remember { mutableStateOf<Set<String>>(initial) }
    var queued by remember { mutableStateOf(false) }
    val selected = remember(chosen, pending) { pending.filter { it.id in chosen } }
    val all = selected.size == pending.size
    val acceptsCallbacks = LocalMotionSheetAcceptsCallbacks.current
    val actionable = enabled && !queued
    Column(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title.ifBlank { "本卷" }, Modifier.weight(1f), color = DetailSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            if (matches != null) MotionTextButton({ chosen = initial }, enabled = actionable) { Text("查找结果") }
            MotionTextButton({
                chosen = if (all) emptySet() else pending.mapTo(mutableSetOf()) { it.id }
            }, enabled = actionable && pending.isNotEmpty()) { Text(if (all) "清空" else "全选") }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            if (pending.isEmpty()) item {
                Text("本卷暂无可新增的下载", Modifier.padding(vertical = 16.dp), color = DetailSecondary)
            }
            items(pending, key = { it.id }) { chapter ->
                val checked = chapter.id in chosen
                val interaction = remember { MutableInteractionSource() }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(value = checked, interactionSource = interaction, indication = null,
                        enabled = actionable, role = Role.Checkbox, onValueChange = {
                            chosen = if (it) chosen + chapter.id else chosen - chapter.id
                        }).motionPress(interaction, enabled = actionable).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                        null, Modifier.size(20.dp), tint = if (checked) colors.primary else DetailSecondary)
                    Text(chapter.title, Modifier.weight(1f), color = DetailForeground,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        MotionButton(onClick = {
            if (actionable && !queued && acceptsCallbacks() && selected.isNotEmpty()) {
                queued = true
                onQueue(selected)
            }
        }, enabled = actionable && selected.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text("下载所选 ${selected.size} 章")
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
    split: Boolean,
    volumeCount: Int,
    offline: Boolean,
    currentVolume: String,
    chapterCount: Int,
    recorded: Int,
    onCatalogue: (() -> Unit)?,
    onSources: (() -> Unit)?,
    onIntroduction: () -> Unit,
    remoteFavorite: Boolean?,
    remoteFavoriteLoading: Boolean,
    onRemoteFavorite: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val paper = colors.surface.copy(alpha = 1f)
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val background = remember(paper, colors.primary, colors.secondary, contrast) {
        if (contrast) Brush.horizontalGradient(listOf(paper, paper))
        else Brush.horizontalGradient(listOf(lerp(paper, colors.primary, .055f), lerp(paper, colors.secondary, .15f)))
    }
    val inset = if (wideArtwork) 20.dp else 14.dp
    val cover: @Composable () -> Unit = {
        NovelCover(book, Modifier.size(coverHeight * (2f / 3f), coverHeight)
            .sceneArrival(arrival, 1).mangaCoverCard(10.dp, shadowRadius = 12.dp),
            contentScale = ContentScale.Fit, containerColor = paper)
    }
    val identity: @Composable (Modifier) -> Unit = { placement ->
        Column(placement.sceneArrival(arrival, 2), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val sourceText = if (sourceCount > 1) "$sourceName · $sourceCount 个来源" else sourceName
            val sourceBadge: @Composable RowScope.() -> Unit = {
                ChapterSourceLogo(book.sourceId, sourceName, Modifier.size(16.dp))
                Text(sourceText, Modifier.weight(1f, fill = false).padding(start = 6.dp), color = colors.primary,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (onSources != null) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = colors.primary)
            }
            if (onSources == null) Row(verticalAlignment = Alignment.CenterVertically) { sourceBadge() }
            else MotionTextButton(onSources, contentPadding = PaddingValues(horizontal = 0.dp)) { sourceBadge() }
            Text(book.title, Modifier.semantics { heading() }, color = DetailForeground,
                style = when {
                    wideArtwork && !split -> browseTitleStyle(30.sp, 38.sp)
                    split -> browseTitleStyle(26.sp, 33.sp)
                    else -> browseTitleStyle(22.sp, 29.sp)
                }, maxLines = if (short) 2 else 4, overflow = TextOverflow.Ellipsis)
            if (book.author.isNotBlank()) Text(book.author, color = DetailSecondary, style = MaterialTheme.typography.bodyMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (volumeCount > 0 || onCatalogue != null) {
                val caption = buildList {
                    if (volumeCount > 1) add(if (offline) "离线 $volumeCount 卷" else "$volumeCount 卷")
                    if (chapterCount > 0) add(if (volumeCount > 1) "本卷 $chapterCount 章" else "$chapterCount 章")
                    if (recorded > 0) add("$recorded 章有记录")
                }.joinToString(" · ").ifBlank { "章节目录" }
                val target = if (onCatalogue == null) Modifier else Modifier.heightIn(min = 44.dp)
                    .novelAction("转到章节目录", onCatalogue)
                Row(target, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Column(Modifier.weight(1f, fill = false)) {
                        if (split && currentVolume.isNotBlank() && volumeCount > 1)
                            Text(currentVolume, style = MaterialTheme.typography.labelLarge, color = DetailForeground,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(caption, color = if (onCatalogue != null) colors.primary else DetailSecondary,
                            style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (onCatalogue != null) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = colors.primary)
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 12.dp)) {
        // The tint sits behind text and artwork. The original poster is decoded just once at its card size.
        Box(Modifier.fillMaxWidth().background(background, RoundedCornerShape(20.dp)).padding(inset)) {
            if (stacked) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { cover() }
                identity(Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(inset),
                verticalAlignment = Alignment.CenterVertically) {
                identity(Modifier.weight(1f))
                cover()
            }
        }
        if (book.latest.isNotBlank() || book.updated.isNotBlank() || onRemoteFavorite != null) {
            Row(Modifier.fillMaxWidth().sceneArrival(arrival, 2), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (book.latest.isNotBlank()) Text("更新 · ${book.latest}", color = DetailForeground,
                        style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (book.updated.isNotBlank() && book.updated != book.latest) Text(book.updated, color = DetailSecondary,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (onRemoteFavorite != null) {
                    val favorite = when {
                        remoteFavoriteLoading -> "正在同步"
                        remoteFavorite == true -> "拷贝已收藏"
                        remoteFavorite == false -> "拷贝收藏"
                        else -> "查询拷贝收藏"
                    }
                    MotionTextButton(onRemoteFavorite, enabled = !remoteFavoriteLoading,
                        modifier = Modifier.semantics { stateDescription = favorite },
                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                        if (remoteFavoriteLoading) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                        else Icon(if (remoteFavorite == true) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            null, Modifier.size(16.dp))
                        Text(favorite, Modifier.padding(start = 4.dp), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        if (book.summary.isNotBlank()) {
            val interaction = remember { MutableInteractionSource() }
            Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).sceneArrival(arrival, 2)
                .clickable(interaction, indication = null, role = Role.Button, onClickLabel = "展开简介", onClick = onIntroduction)
                .motionPress(interaction, pressedScale = .985f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("简介", Modifier.weight(1f), color = DetailForeground, style = MaterialTheme.typography.titleSmall)
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp), tint = DetailSecondary)
                }
                Text(book.summary.trim(), color = DetailSecondary, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 23.sp),
                    maxLines = when { short -> 1; split -> 7; else -> 3 }, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun NovelDetailVolumes(
    volumes: List<NovelVolume>, activeId: String?, resumeId: String?,
    onSelect: (String) -> Unit, onAll: () -> Unit,
) {
    val selected = volumes.indexOfFirst { it.id == activeId }
    val rail = rememberLazyListState(selected.coerceAtLeast(0))
    val motion = LocalMotionEnabled.current
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(rail, selected, activeId, motion) {
        if (selected < 0) return@LaunchedEffect
        val bounds = rail.layoutInfo
        val visible = bounds.visibleItemsInfo.any { it.key == activeId &&
            it.offset >= bounds.viewportStartOffset && it.offset + it.size <= bounds.viewportEndOffset }
        if (!visible) {
            if (motion && bounds.visibleItemsInfo.isNotEmpty()) rail.animateScrollToItem(selected)
            else rail.scrollToItem(selected)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), state = rail, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(volumes, key = { _, volume -> volume.id }) { index, volume ->
                val chosen = volume.id == activeId
                val interaction = remember { MutableInteractionSource() }
                Row(Modifier.widthIn(max = 180.dp).heightIn(min = 46.dp)
                    .selectable(chosen, interactionSource = interaction, indication = null,
                        role = Role.Tab, onClick = { onSelect(volume.id) })
                    .motionPress(interaction).padding(vertical = 5.dp)
                    .background(if (chosen) colors.primary.copy(alpha = .13f) else Color.Transparent, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (volume.id == resumeId) Icon(Icons.Filled.Bookmark, "上次阅读的分卷", Modifier.size(14.dp), tint = colors.primary)
                    Text(volume.title.ifBlank { "第 ${index + 1} 卷" }, color = if (chosen) colors.primary else DetailSecondary,
                        style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        DetailAction(Icons.Outlined.ExpandMore, "全部 ${volumes.size} 卷", onClick = onAll)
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
    progress: Map<NovelBookKey, NovelCheckpoint> = emptyMap(),
    onResumeEdition: ((NovelCheckpoint) -> Unit)? = null,
) {
    val choosing = onResumeEdition != null
    var pendingSource by remember(book.key) { mutableStateOf<NovelBook?>(null) }
    var pendingResume by remember(book.key) { mutableStateOf<NovelCheckpoint?>(null) }
    MotionBottomSheet(onDismissRequest = {
        val selected = sources.firstOrNull { it.key == pendingSource?.key && (choosing || it.key != book.key) }
        val resume = pendingResume?.takeIf { point -> sources.any { it.key == point.book.key } }
        onDismiss()
        if (resume != null) onResumeEdition?.invoke(resume)
        else if (selected != null) onSource(selected)
    }, backdrop = backdrop, desktopCloseButton = true) { dismiss ->
        val acceptsCallbacks = LocalMotionSheetAcceptsCallbacks.current
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("阅读来源", Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge, color = DetailForeground)
            Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = DetailSecondary)
            Text("各来源单独保存阅读位置和下载", style = MaterialTheme.typography.labelMedium, color = DetailSecondary)
        }
        LazyColumn(
            Modifier.heightIn(max = 384.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 18.dp),
        ) {
            items(sources, key = { it.key.homeResumeKey() }) { source ->
                val selected = !choosing && source.key == book.key
                val point = progress[source.key]
                val subtitle = listOf(point?.let { "读至 · " + novelChapterLocation(it.chapter, it.blockIndex) }.orEmpty(),
                    source.title.takeIf { it != book.title }.orEmpty(), source.author,
                    source.latest.ifBlank { source.updated }).filter(String::isNotBlank).joinToString(" · ")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        NovelDetailChoice(sourceLabel(source.sourceId), subtitle.takeIf { it.isNotBlank() }, selected, source) {
                            if (acceptsCallbacks()) {
                                pendingSource = source.takeUnless { selected }
                                dismiss()
                            }
                        }
                    }
                    if (point != null && choosing) CompactSearchResumeButton(
                        novelChapterLocation(point.chapter, point.blockIndex), source.title, true, null,
                    ) {
                        if (acceptsCallbacks()) {
                            pendingResume = point
                            dismiss()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelDetailChoice(
    title: String,
    subtitle: String?,
    selected: Boolean,
    source: NovelBook? = null,
    readingVolume: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val hovered by interaction.collectIsHoveredAsState()
    val highlight = when {
        selected -> Modifier.background(colors.primary.copy(alpha = .12f))
        hovered -> Modifier.background(colors.primary.copy(alpha = .05f))
        else -> Modifier
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
        .then(highlight)
        .selectable(selected, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
        .motionPress(interaction, pressedScale = .985f)
        .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (source != null) NovelCover(source, Modifier.size(44.dp, 66.dp).mangaCoverCard(6.dp, 2.dp), miniature = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (source != null) ChapterSourceLogo(source.sourceId, title, Modifier.size(16.dp))
                Text(title, color = if (selected) colors.primary else DetailForeground, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            }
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
    number: Int,
    searchTerm: String,
    savedBlock: Int?,
    isCurrent: Boolean,
    localEdition: Boolean,
    onRead: () -> Unit,
    onRestart: () -> Unit,
    onDownload: () -> Unit,
    readingModifier: Modifier,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val readable = !chapter.locked || downloaded
    val transfer = when {
        downloading -> "下载中"
        downloadError != null && !downloaded -> downloadError
        !readable -> "来源限制此章"
        else -> null
    }
    val location = savedBlock?.let { (if (isCurrent) "上次阅读" else "读至") + " · 章内位置 ${it + 1L}" }
    val status = if (transfer != null && location != null) "$location · $transfer" else transfer ?: location
    val hovered by interaction.collectIsHoveredAsState()
    val highlight = when {
        isCurrent -> colors.primary.copy(alpha = .12f)
        readable && hovered -> colors.primary.copy(alpha = .055f)
        else -> colors.onSurface.copy(alpha = .032f)
    }
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).background(highlight, RoundedCornerShape(12.dp)),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).then(readingModifier)
            .clickable(interaction, indication = null, enabled = readable, role = Role.Button,
                onClickLabel = "阅读${chapter.title}", onClick = onRead)
            .semantics { if (isCurrent) stateDescription = "读到这里" }
            .motionPress(interaction, enabled = readable, pressedScale = .985f)
            .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (isCurrent) Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterStart) {
                Icon(Icons.Filled.Bookmark, null, Modifier.size(18.dp), tint = colors.primary)
            } else Text(number.toString().padStart(2, '0'), Modifier.widthIn(min = 26.dp),
                color = DetailSecondary, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                maxLines = 1)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(searchMatchText(chapter.title, searchTerm, colors.primary), color = when {
                    !readable -> DetailSecondary
                    isCurrent -> colors.primary
                    else -> DetailForeground
                }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal)
                if (status != null) Text(status, color = if (downloadError != null && !downloading && !downloaded) colors.error
                    else DetailSecondary, style = MaterialTheme.typography.labelSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (readable && savedBlock != null && savedBlock > 0)
            DetailAction(Icons.Outlined.RestartAlt, "从头阅读${chapter.title}", onClick = onRestart)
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
            downloadError != null -> DetailAction(Icons.Outlined.Refresh,
                if (downloadError == "下载已暂停") "继续下载${chapter.title}" else "重试下载${chapter.title}", onClick = onDownload)
            else -> DetailAction(Icons.Outlined.Download, "下载${chapter.title}", onClick = onDownload)
        }
    }
}
