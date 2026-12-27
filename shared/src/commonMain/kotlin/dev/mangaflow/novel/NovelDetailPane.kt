package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import dev.mangaflow.ui.CompactSearchResumeButton
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.ChapterOrderControl
import dev.mangaflow.ui.ChapterSearchField
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.DetailAction
import dev.mangaflow.ui.DetailActionDock
import dev.mangaflow.ui.DetailDockContent
import dev.mangaflow.ui.DetailDockOption
import dev.mangaflow.ui.DetailForeground
import dev.mangaflow.ui.DetailSecondary
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.tryAttachedFocus
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.SearchLayerBackHandler
import dev.mangaflow.ui.dismissSearchKeyboardOnScroll
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.rememberMatchingChapters
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.ui.searchMatchText
import dev.mangaflow.ui.platform.showPlatformMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class NovelChapterFilter(val label: String) {
    ALL("全部"), STARTED("有记录"), NEW("无记录"), MARKED("有书签"), SAVED("已下载")
}

private enum class NovelVolumeFilter(val label: String) {
    ALL("全部"), READ("有记录"), MARKED("有书签"), OFFLINE("已下载")
}

private enum class NovelDetailSheet { VOLUMES, INTRODUCTION, DOWNLOAD }

private sealed interface NovelEditionIntent {
    val edition: NovelBook
    class Open(override val edition: NovelBook) : NovelEditionIntent
    class Resume(override val edition: NovelBook, val point: NovelCheckpoint) : NovelEditionIntent
    class Locate(val comparison: NovelEditionComparison, val match: NovelEditionMatch) : NovelEditionIntent {
        override val edition get() = match.edition
    }
}

private class NovelEditionReview(
    val intent: NovelEditionIntent, val position: NovelCheckpoint?, val baseline: NovelReadingBaseline?,
) {
    val location = intent.location()
}

private fun NovelEditionIntent.location(): NovelReadingLocation? = when (this) {
    is NovelEditionIntent.Open -> null
    is NovelEditionIntent.Resume -> point.location
    is NovelEditionIntent.Locate -> NovelReadingLocation(edition.key, match.volume.id, match.chapter.id)
}

/** Build the shared search rows when ChapterSearchIndex consumes them on its worker.
 * The directory retains native rows and never allocates a parallel catalogue on Main. */
private class NovelSearchRows(private val chapters: List<NovelChapter>, private val volume: String) : AbstractList<Chapter>() {
    override val size get() = chapters.size
    override fun get(index: Int): Chapter {
        val row = chapters[index]
        return Chapter(row.id, row.title, index, volume)
    }
}

private data class NovelDirectoryAnchor(val chapterId: String, val offset: Int)
private val novelDirectorySaver = listSaver<MutableMap<String, NovelDirectoryAnchor>, String>(
    save = { anchors -> anchors.flatMap { (volume, anchor) -> listOf(volume, anchor.chapterId, anchor.offset.toString()) } },
    restore = { saved -> saved.chunked(3).associate { it[0] to NovelDirectoryAnchor(it[1], it[2].toInt()) }.toMutableMap() },
)
private data class NovelDirectoryJump(
    val volume: String, val chapterId: String?, val locator: String?, val focus: Boolean,
)

private fun String.dockTitle(): String =
    if (length <= 48) this else take(48).trimEnd { it.isHighSurrogate() || it.isWhitespace() } + "…"

@Composable
internal fun NovelDetailPane(
    detail: NovelDetail,
    sourceCount: Int,
    editionTitles: List<String>,
    openVolume: String?,
    chapters: List<NovelChapter>,
    chapterLoading: Boolean,
    chapterError: String?,
    refreshError: String?,
    records: NovelDetailRecords?,
    offlineCounts: Map<String, Int>,
    onOpenBookmark: (NovelChapter, NovelBookmark) -> Unit,
    explicitVolume: Boolean,
    volumeResume: NovelCheckpoint?,
    saved: Boolean,
    following: Boolean,
    resume: NovelCheckpoint?,
    otherResume: NovelCheckpoint?,
    downloaded: Set<String>,
    downloading: Set<String>,
    localEdition: Boolean,
    onBack: () -> Unit,
    backdrop: HazeState,
    onOpenSources: (() -> Unit)?,
    sourceSheetOpen: Boolean,
    canRestoreFocus: Boolean,
    onVolume: (String) -> Unit,
    onRead: (NovelChapter, NovelCheckpoint?) -> Unit,
    onRestart: (NovelChapter) -> Unit,
    onResume: () -> Unit,
    directoryChapter: String?,
    matchedChapter: String? = null,
    noticeChapter: String? = null,
    onDirectoryLocated: () -> Unit,
    onDownload: (NovelChapter) -> Unit,
    onSave: () -> Unit,
    onFollow: () -> Unit,
    sourceLabel: (String) -> String = { it },
    onRetryVolume: (() -> Unit)? = null,
    retryLabel: String? = "重试",
    retryAt: Long? = null,
    downloadErrors: Map<String, String> = emptyMap(),
    onDownloadVolume: ((List<NovelChapter>) -> Unit)? = null,
    remoteFavorite: Boolean? = null,
    remoteFavoriteLoading: Boolean = false,
    remoteFavoriteRequiresLogin: Boolean = false,
    onRemoteFavorite: (() -> Unit)? = null,
    onOpenComments: (() -> Unit)? = null,
    onOpenTracking: (() -> Unit)? = null,
    findRequest: Int = 0,
    offlineDirectory: Boolean = false,
    offlineVolumesOnly: Boolean = false,
    archiveMode: Boolean = false,
    archiveCount: Int = 0,
    onViewDownloads: (() -> Unit)? = null,
    networkFailure: Boolean = false,
    directoryRefreshPending: Boolean = false,
    onRetryDirectory: (() -> Unit)? = null,
    onLayerBackChange: ((() -> Unit)?) -> Unit = {},
) {
    val book = detail.book
    val context = LocalMangaContext.current
    val sourceName = sourceLabel(book.sourceId)
    val cover = rememberNovelDetailCover(book, cacheOnly = archiveMode)
    val owner = remember(book.key) { "novel:${book.key.homeResumeKey()}" }
    val arrival = rememberNovelArrival(owner, canRestoreFocus && !sourceSheetOpen)
    val volumes = remember(detail.volumes) {
        val native = detail.volumes.distinctBy(NovelVolume::id)
        val names = native.groupingBy { it.title.trim() }.eachCount()
        native.mapIndexed { index, volume ->
            val title = volume.title.trim()
            when {
                title.isEmpty() -> volume.copy(title = "第 ${index + 1} 卷")
                (names[title] ?: 0) > 1 -> volume.copy(title = "${index + 1} · $title")
                else -> volume
            }
        }
    }
    val activeVolume = remember(volumes, openVolume) { volumes.firstOrNull { it.id == openVolume } }
    val chapterPositions: Map<String, NovelCheckpoint> = openVolume?.let { records?.byVolume?.get(it) }.orEmpty()
    val volumeMarks: Map<String, List<NovelBookmark>> = openVolume?.let { records?.marksByVolume?.get(it) }.orEmpty()
    val ordinals = remember(chapters) {
        buildMap<String, Int> { chapters.forEachIndexed { index, chapter -> put(chapter.id, index + 1) } }
    }
    val localCount = if (localEdition) 0 else remember(ordinals, downloaded) { downloaded.count { it in ordinals } }
    val checkpoint = resume?.takeIf(book::acceptsEditionPosition)
    // SaveableStateProvider restores a book, even when the reader crossed into a
    // different volume. The volume must be in the save key, not only in inputs.
    var query by key(owner, openVolume) { rememberSaveable { mutableStateOf("") } }
    var searchOpen by key(owner, openVolume) { rememberSaveable { mutableStateOf(false) } }
    var searchFocus by key(owner, openVolume) { rememberSaveable { mutableIntStateOf(0) } }
    var filterName by key(owner, openVolume) { rememberSaveable { mutableStateOf(NovelChapterFilter.ALL.name) } }
    val searchable: List<Chapter> = if (query.isBlank()) emptyList() else remember(chapters, detail.volumes, openVolume) {
        NovelSearchRows(chapters, detail.volumes.firstOrNull { it.id == openVolume }?.title.orEmpty())
    }
    var consumedFind by remember(owner) { mutableIntStateOf(findRequest) }
    var sheet by remember(owner) { mutableStateOf<NovelDetailSheet?>(null) }
    var downloadVolume by remember(owner) { mutableStateOf<String?>(null) }
    LaunchedEffect(openVolume, sheet) {
        if (sheet == NovelDetailSheet.DOWNLOAD && openVolume != downloadVolume) sheet = null
    }
    val matching = rememberMatchingChapters(searchable, query)
    var reversed by rememberSaveable(owner) { mutableStateOf(false) }
    fun recorded(row: NovelChapter) = !row.ambiguous && chapterPositions[row.id]?.chapter?.locator == row.locator
    fun bookmarked(row: NovelChapter) = !row.ambiguous &&
        volumeMarks[row.id]?.any { it.chapter.locator == row.locator } == true
    val known = remember(chapters, chapterPositions) {
        chapterPositions.keys.count { id -> ordinals[id]?.let { recorded(chapters[it - 1]) } == true }
    }
    val marked = remember(chapters, volumeMarks) {
        volumeMarks.keys.count { id -> ordinals[id]?.let { bookmarked(chapters[it - 1]) } == true }
    }
    val canFilter = !localEdition && !offlineDirectory
    val filterOptions = remember(chapters.size, known, marked, canFilter, localCount) {
        // Membership of a tab may change as the shelf and queue finish reading.
        // Keep the same options and a meaningful empty selection until cleared.
        buildList {
            add(NovelChapterFilter.ALL to chapters.size)
            add(NovelChapterFilter.STARTED to known)
            add(NovelChapterFilter.NEW to chapters.size - known)
            add(NovelChapterFilter.MARKED to marked)
            if (canFilter) add(NovelChapterFilter.SAVED to localCount)
        }
    }
    val filterIndex = filterOptions.indexOfFirst { it.first.name == filterName }.coerceAtLeast(0)
    val filter = filterOptions[filterIndex].first
    val filtered = filter != NovelChapterFilter.ALL
    // Both the native chapter loader and the offline archive already enforce unique IDs.
    val matches = if (query.isBlank()) chapters else remember(matching, chapters) {
        matching.orEmpty().map { chapters[it.index] }
    }
    val waitingForRecords = records == null && filtered && filter != NovelChapterFilter.SAVED
    val subset = if (waitingForRecords) emptyList() else when (filter) {
        NovelChapterFilter.ALL -> matches
        NovelChapterFilter.STARTED -> remember(matches, chapterPositions) { matches.filter(::recorded) }
        NovelChapterFilter.NEW -> remember(matches, chapterPositions) { matches.filterNot(::recorded) }
        NovelChapterFilter.MARKED -> remember(matches, volumeMarks) { matches.filter(::bookmarked) }
        NovelChapterFilter.SAVED -> remember(matches, downloaded) { matches.filter { it.id in downloaded } }
    }
    // Native ordering still owns chapter numbers, downloads and reader adjacency.
    val visible = if (reversed) remember(subset) { subset.asReversed() } else subset
    val savedDirectory = key(owner, openVolume, "chapters") { rememberLazyGridState() }
    val directory = if (chapterLoading && chapters.isEmpty()) remember { LazyGridState() } else savedDirectory
    val catalogueIndex = 1
    val browsing = if (filtered) key(owner, openVolume, filter) {
        val position = rememberLazyGridState(initialFirstVisibleItemIndex = catalogueIndex)
        if (waitingForRecords || chapterLoading && chapters.isEmpty()) remember { LazyGridState(catalogueIndex) } else position
    } else directory
    // An empty search still owns its own viewport. Opening Ctrl+F must not scroll
    // the directory underneath it or erase the selected filter's previous anchor.
    val chapterList = if (searchOpen) key(owner, openVolume, query, filter) {
        val position = rememberLazyGridState(initialFirstVisibleItemIndex = catalogueIndex)
        if (matching == null || chapterLoading && chapters.isEmpty()) remember { LazyGridState(catalogueIndex) } else position
    } else browsing
    val positions = rememberSaveable(owner, saver = novelDirectorySaver) { mutableMapOf<String, NovelDirectoryAnchor>() }
    var jump by remember(owner) { mutableStateOf<NovelDirectoryJump?>(null) }
    val showHeaderTitle by remember(chapterList) { derivedStateOf { chapterList.firstVisibleItemIndex > 0 } }
    val scope = rememberCoroutineScope()
    val motion = LocalMotionEnabled.current
    val feedback = rememberFeelFeedback()
    val keyboardInput = rememberKeyboardNavigation()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val first = remember(chapters, downloaded) { chapters.firstOrNull { !it.ambiguous && (!it.locked || it.id in downloaded) } }
    val allowVolumeDownload = onDownloadVolume != null && !offlineDirectory && !chapterLoading && chapterError == null &&
        refreshError == null && !directoryRefreshPending && filter != NovelChapterFilter.SAVED
    fun canDownload(row: NovelChapter) =
        !row.locked && !row.ambiguous && row.id !in downloaded && row.id !in downloading && row.id !in downloadErrors
    val offerDownload = remember(chapters, downloaded, downloading, downloadErrors, allowVolumeDownload) {
        allowVolumeDownload && chapters.any(::canDownload)
    }
    val readingVolume = remember(volumes, checkpoint?.volumeId) {
        checkpoint?.let { point -> volumes.firstOrNull { it.id == point.volumeId } }
    }
    val canLocate = checkpoint != null && readingVolume != null && (checkpoint.volumeId != openVolume ||
        (ordinals[checkpoint.chapter.id]?.let { position ->
            val row = chapters[position - 1]
            !row.ambiguous && row.locator == checkpoint.chapter.locator
        } ?: directoryRefreshPending))
    val facts = NovelDetailFacts(
        source = sourceName, editions = sourceCount, volumes = volumes.size, volume = activeVolume?.title.orEmpty(),
        otherResume = otherResume, otherSource = otherResume?.let { sourceLabel(it.book.sourceId) }.orEmpty(),
        chapters = chapters.size.takeUnless { chapters.isEmpty() && (chapterLoading || chapterError != null) },
        recorded = known, downloads = localCount, bookmarks = records?.bookmarkCount ?: 0, checkpoint = checkpoint,
        sameVolume = checkpoint?.volumeId == openVolume, complete = !directoryRefreshPending &&
            !offlineDirectory && !chapterLoading && chapterError == null && refreshError == null,
        readingVolume = readingVolume?.title?.takeIf { volumes.size > 1 }?.trim().orEmpty(),
        local = localEdition, partial = offlineDirectory, partialVolumes = offlineVolumesOnly,
    )
    // Latest is an annotation. Only an exact, unique match in the authoritative
    // last volume can act as a jump, and it never changes the reading cursor.
    val latest = remember(chapters, book.latest, volumes.lastOrNull()?.id, openVolume) {
        val label = book.latest.trim()
        if (openVolume == null || openVolume != volumes.lastOrNull()?.id || label.isEmpty() ||
            chapters.lastOrNull()?.title?.trim() != label) null
        else chapters.singleOrNull { it.title.trim() == label }?.takeUnless { it.ambiguous }
    }?.takeIf { !offlineDirectory && !directoryRefreshPending && refreshError == null && chapterError == null }
    val active = canRestoreFocus && sheet == null && !sourceSheetOpen
    var more by remember(owner, active) { mutableStateOf(false) }
    var catalogueMore by remember(owner, active, openVolume) { mutableStateOf(false) }
    val editionFocus = remember(owner) { FocusRequester() }
    val titleFocus = remember(owner) { FocusRequester() }
    val headerTitleFocus = remember(owner) { FocusRequester() }
    val volumeFocus = remember(owner) { FocusRequester() }
    val searchTrigger = remember(owner) { FocusRequester() }
    val downloadFocus = remember(owner) { FocusRequester() }
    val dockFocus = remember(owner) { FocusRequester() }
    val moreFocus = remember(owner) { FocusRequester() }
    var layerFocus by remember(owner) { mutableStateOf<FocusRequester?>(null) }
    fun openSheet(next: NovelDetailSheet, trigger: FocusRequester) {
        if (!active) return
        layerFocus = trigger.takeIf { keyboardInput() }
        sheet = next
    }
    val openSources: (() -> Unit)? = onOpenSources?.let { open ->
        {
            layerFocus = editionFocus.takeIf { keyboardInput() }
            open()
        }
    }

    fun rowKey(chapter: NovelChapter): String {
        val volume = openVolume.orEmpty()
        return "chapter:${volume.length}:$volume${chapter.id}"
    }
    var launchTarget by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    var returnTarget by remember(owner) { mutableStateOf(launchTarget.takeIf { directoryChapter == null }) }
    var focusedChapter by remember(owner, openVolume) { mutableStateOf<String?>(null) }
    var beforeSearch by key(owner, openVolume) { rememberSaveable { mutableStateOf<String?>(null) } }
    val returnFocus = remember(owner) { FocusRequester() }
    fun openChapter(chapter: NovelChapter, target: String, chapterOnly: Boolean = false) {
        if (!active || records == null || chapter.ambiguous) return
        launchTarget = target.takeIf { keyboardInput() }
        if (!chapterOnly && checkpoint != null && checkpoint.volumeId == openVolume &&
            checkpoint.chapter.id == chapter.id && checkpoint.chapter.locator == chapter.locator) onResume()
        else onRead(chapter, chapterPositions[chapter.id])
    }
    val jumpToCatalogue: () -> Unit = {
        jump = null
        val trigger = if (volumes.size > 1) volumeFocus else searchTrigger
        val focusAfterScroll = keyboardInput()
        scope.launch {
            if (motion) chapterList.animateScrollToItem(catalogueIndex)
            else chapterList.scrollToItem(catalogueIndex)
            if (focusAfterScroll && keyboardInput() && sheet == null && jump == null) layerFocus = trigger
        }
    }
    fun beginSearch() {
        jump = null
        if (!searchOpen) beforeSearch = focusedChapter.takeIf { keyboardInput() }
        searchOpen = true
        searchFocus++
    }
    LaunchedEffect(findRequest) {
        if (findRequest != consumedFind) {
            consumedFind = findRequest
            if (!active || more || catalogueMore || openVolume == null || chapters.isEmpty()) return@LaunchedEffect
            beginSearch()
        }
    }
    fun enterVolume(id: String, chapterId: String? = null, locator: String? = null, keyboard: Boolean = keyboardInput()) {
        layerFocus = null
        returnTarget = null
        if (id != openVolume) {
            openVolume?.let { currentVolume ->
                val item = directory.layoutInfo.visibleItemsInfo.firstOrNull { it.index == directory.firstVisibleItemIndex }
                val index = directory.firstVisibleItemIndex - catalogueIndex - 1 - if (chapterError == null) 0 else 1
                val chapter = chapters.getOrNull(if (reversed) chapters.lastIndex - index else index)
                    ?.takeIf { rowKey(it) == item?.key }
                if (chapter != null) positions[currentVolume] = NovelDirectoryAnchor(chapter.id, directory.firstVisibleItemScrollOffset)
                else if (item != null) positions.remove(currentVolume)
            }
            feedback.perform(FeelEvent.Selection)
        }
        onVolume(id)
        searchOpen = false
        beforeSearch = null
        filterName = NovelChapterFilter.ALL.name
        query = ""
        jump = NovelDirectoryJump(id, chapterId, locator, keyboard)
    }
    LaunchedEffect(owner) { launchTarget = null }
    LaunchedEffect(owner, directoryChapter, openVolume, chapterLoading) {
        if (directoryChapter == null || openVolume == null || chapterLoading) return@LaunchedEffect
        // Only an explicit directory or confirmed edition jump follows a specific chapter.
        // Ordinary Back to the same volume keeps its filters, position and keyboard target.
        enterVolume(openVolume, directoryChapter)
        onDirectoryLocated()
    }
    LaunchedEffect(jump, openVolume, directory, visible, chapterLoading, chapterError, directoryRefreshPending,
        searchOpen, query, filterName) {
        val request = jump ?: return@LaunchedEffect
        if (request.volume != openVolume || chapterLoading) return@LaunchedEffect
        // A restored destination volume can still own its previous search. The
        // unfiltered grid, not a hidden subset, must receive a direct location.
        if (searchOpen || query.isNotEmpty() || filterName != NovelChapterFilter.ALL.name) {
            searchOpen = false
            query = ""
            filterName = NovelChapterFilter.ALL.name
            return@LaunchedEffect
        }
        val anchor = positions[request.volume]
        val index = (request.chapterId ?: anchor?.chapterId)?.let { ordinals[it] }?.let { ordinal ->
            val row = chapters.getOrNull(ordinal - 1)
            when {
                row == null || row.ambiguous || request.locator != null && row.locator != request.locator -> -1
                reversed -> visible.size - ordinal
                else -> ordinal - 1
            }
        } ?: -1
        // An interim offline list may omit the current online chapter. Keep it readable
        // while the complete catalogue resolves, even if both lists end up identical.
        if (index < 0 && (request.chapterId != null || anchor != null) && directoryRefreshPending) return@LaunchedEffect
        if (index < 0 || chapterError != null) {
            directory.scrollToItem(catalogueIndex)
            if (request.chapterId != null && chapterError == null)
                showPlatformMessage(context, "本卷缺少对应章节或正文地址已变化，已保留阅读位置。")
        }
        else {
            val offset = if (request.chapterId == null) anchor?.offset ?: 0 else 0
            directory.scrollToItem(catalogueIndex + 1 + index, offset)
        }
        if (request.focus) {
            val target = visible.getOrNull(index)?.takeIf { !it.ambiguous && (!it.locked || it.id in downloaded) }
                ?: first.takeIf { request.chapterId == null }
            if (target != null && chapterError == null) returnTarget = rowKey(target)
            else layerFocus = volumeFocus
        }
        jump = null
    }
    val chooseSearch: () -> Unit = {
        if (!searchOpen) beginSearch() else {
            searchOpen = false
            query = ""
            val previous = beforeSearch.takeIf { keyboardInput() }
            beforeSearch = null
            if (previous != null) returnTarget = previous
            else layerFocus = searchTrigger.takeIf { keyboardInput() }
        }
    }
    val stableRows = !chapterLoading && !directoryRefreshPending && chapterError == null && refreshError == null
    // Never fall through to an unrelated volume when an explicitly selected
    // directory is empty, offline or still loading. The global trail stays available.
    val useVolume = openVolume != null && checkpoint?.volumeId != openVolume &&
        (explicitVolume || checkpoint == null && volumeResume != null)
    val dockPoint = if (useVolume) volumeResume else checkpoint
    val resumeOrdinal = dockPoint?.takeIf { it.volumeId == openVolume }?.let { ordinals[it.chapter.id] }
    val resumeRow = resumeOrdinal?.let { chapters.getOrNull(it - 1) }
        ?.takeIf { stableRows && !it.ambiguous && it.locator == dockPoint?.chapter?.locator &&
            (!it.locked || it.id in downloaded) }
    val knownRow = resumeOrdinal?.let { chapters.getOrNull(it - 1) }
    val staleResume = knownRow != null && dockPoint != null &&
        (knownRow.ambiguous || knownRow.locked && knownRow.id !in downloaded || knownRow.locator != dockPoint.chapter.locator)
    val readTarget = when {
        staleResume -> null
        useVolume -> knownRow ?: first
        else -> checkpoint?.chapter ?: first
    }
    val waitingForVolume = records == null || readTarget == null && chapterLoading ||
        useVolume && (chapterLoading || !offlineDirectory && directoryRefreshPending)
    // The next chapter follows the original order even when the user has
    // reversed or searched the directory. Never skip a locked or missing page.
    val successor = resumeOrdinal?.let { chapters.getOrNull(it) }?.takeIf {
        stableRows && resumeRow != null && !offlineDirectory && !it.ambiguous && (!it.locked || it.id in downloaded)
    }
    val readerAction: () -> Unit = {
        launchTarget = "read".takeIf { keyboardInput() }
        if (active && !waitingForVolume && readTarget != null) {
            if (checkpoint != null && !useVolume) onResume() else openChapter(readTarget, "read")
        }
    }
    val keyboard = keyboardInput()
    LaunchedEffect(layerFocus, active, windowFocused, more, catalogueMore, returnTarget, jump) {
        val trigger = layerFocus ?: return@LaunchedEffect
        if (!active || !windowFocused || more || catalogueMore) return@LaunchedEffect
        if (keyboardInput() && returnTarget == null && jump == null) {
            withFrameNanos {}
            if (keyboardInput() && !trigger.tryAttachedFocus()) dockFocus.tryAttachedFocus()
        }
        layerFocus = null
    }
    LaunchedEffect(returnTarget, keyboard, canRestoreFocus, windowFocused, sheet, sourceSheetOpen, openVolume,
        chapterLoading, chapterError, visible, readTarget, waitingForVolume, matching != null, records != null) {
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
            "read" -> if (waitingForVolume) return@LaunchedEffect else if (readTarget == null) {
                if (!chapterLoading && (openVolume != null || volumes.isEmpty())) returnTarget = null
                return@LaunchedEffect
            }
            else -> {
                if (records == null || chapterLoading || matching == null ||
                    openVolume == null && volumes.isNotEmpty()) return@LaunchedEffect
                val index = visible.indexOfFirst { rowKey(it) == target && !it.ambiguous && (!it.locked || it.id in downloaded) }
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
        if (keyboardInput() && !returnFocus.tryAttachedFocus()) dockFocus.tryAttachedFocus()
        returnTarget = null
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    val dismissLayer: () -> Unit = {
        when {
            sheet != null -> sheet = null
            catalogueMore -> catalogueMore = false
            more -> more = false
            searchOpen -> chooseSearch()
            filtered -> filterName = NovelChapterFilter.ALL.name
        }
    }
    NovelBookBackEffect(sheet != null || more || catalogueMore || searchOpen || filtered, onLayerBackChange, dismissLayer)
    SearchLayerBackHandler((searchOpen || filtered) && sheet == null && !sourceSheetOpen && canRestoreFocus, dismissLayer)

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .windowInsetsPadding(screenFitContentInsets())
            .imePadding().dismissSearchKeyboardOnScroll(searchOpen && canRestoreFocus)
            .onPreviewKeyEvent { event ->
            if (!desktop || !canRestoreFocus || sheet != null || more || catalogueMore || sourceSheetOpen ||
                openVolume == null || chapters.isEmpty() ||
                !event.isCtrlPressed || event.key != Key.F) false
            else {
                if (event.type == KeyEventType.KeyDown) beginSearch()
                true
            }
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        val inset = MangaLayout.sidePadding(maxWidth)
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val short = maxHeight < 462.dp * scale
        val split = minOf(maxWidth, 1440.dp) >= 820.dp * scale && maxHeight >= 372.dp * scale
        val pageWidth = if (split) minOf(1440.dp, 1320.dp * scale) else MangaLayout.DetailWidth
        // Keep the cover and the primary action on one axis while extra width goes to chapters.
        val sideWidth = (minOf(maxWidth, pageWidth) * .40f).coerceIn(332.dp * scale, 492.dp * scale)
        val catalogueWidth = minOf(maxWidth, pageWidth) - (if (split) sideWidth + 1.dp else 0.dp) - inset * 2
        val longTitles = remember(chapters) { chapters.take(24).count { it.title.length > 28 } > 5 }
        val paired = catalogueWidth >= (if (longTitles) 806.dp else 638.dp) * scale
        val rowWidth = if (paired) (catalogueWidth - 10.dp) * .5f else catalogueWidth
        val compactRows = rowWidth < 312.dp * scale
        // Keep a way to unfollow legacy entries. The useful local action is
        // repairing a missing page without first having to navigate to it.
        val canFollow = !localEdition || following
        val repair = onRetryVolume?.takeIf {
            localEdition && chapters.isNotEmpty() && chapterError == null && refreshError == null && retryLabel != null
        }
        val compactHeader = maxWidth < 552.dp * scale
        val focusedSearch = short && searchOpen && directoryChapter == null
        LaunchedEffect(compactHeader) { if (!compactHeader) more = false }
        val identityWidth = ((if (split) sideWidth else minOf(maxWidth, pageWidth)) - inset * 2).coerceAtLeast(1.dp)
        val compact = short || identityWidth < 396.dp * scale || !split && maxHeight < 634.dp * scale
        val small = identityWidth < 298.dp * scale
        val coverHeight = when {
            short -> minOf(identityWidth * .34f, 94.dp)
            small -> minOf(identityWidth * .37f, 112.dp)
            split -> minOf(identityWidth * .48f, maxHeight * .34f, 218.dp)
            compact -> minOf(identityWidth * .43f, maxHeight * .21f, 154.dp)
            else -> minOf(identityWidth * .42f, maxHeight * .23f, 204.dp)
        }
        val synopsisLines = when {
            short -> 1
            split && maxHeight >= 820.dp * scale -> 7
            split -> 4
            maxHeight < 634.dp * scale -> 1
            else -> 2
        }
        val openIntroduction = { openSheet(NovelDetailSheet.INTRODUCTION, titleFocus) }
        val summary: @Composable () -> Unit = {
            NovelDetailHero(
                book, facts, cover, coverHeight, compact, small, short, split, synopsisLines, arrival,
                active = active, onIntroduction = openIntroduction, titleModifier = Modifier.focusRequester(titleFocus),
                onCatalogue = if (split) null else jumpToCatalogue,
                onSources = openSources,
                onLocate = if (canLocate && checkpoint != null) ({
                    enterVolume(checkpoint.volumeId, checkpoint.chapter.id, checkpoint.chapter.locator)
                }) else null,
                onLatest = if (latest != null && openVolume != null) ({
                    enterVolume(openVolume, latest.id, latest.locator)
                }) else null,
                remoteFavorite = remoteFavorite, remoteFavoriteLoading = remoteFavoriteLoading,
                remoteFavoriteRequiresLogin = remoteFavoriteRequiresLogin,
                onRemoteFavorite = onRemoteFavorite,
            )
        }
        val tools: @Composable () -> Unit = {
            val count = when {
                chapterLoading || chapterError != null && chapters.isEmpty() -> null
                records == null -> "正在整理记录"
                query.isBlank() && !filtered -> "${chapters.size} 章"
                matching == null -> "查找中"
                else -> "${visible.size} / ${chapters.size} 章"
            }
            NovelDirectoryToolbar(
                volumes, activeVolume, book.title, count, reversed, chapters.isNotEmpty(), chapters.size > 1, active,
                searchOpen, catalogueMore, { catalogueMore = it }, volumeFocus, searchTrigger, downloadFocus,
                onPick = { openSheet(NovelDetailSheet.VOLUMES, volumeFocus) }, onSelect = { enterVolume(it) },
                onOrder = {
                    reversed = !reversed
                    jump = null
                    chapterList.requestScrollToItem(catalogueIndex)
                }, onSearch = chooseSearch,
                onLocate = if (checkpoint != null && canLocate && !split) ({
                    enterVolume(checkpoint.volumeId, checkpoint.chapter.id, checkpoint.chapter.locator)
                }) else null,
                onDownload = if (offerDownload) ({
                    downloadVolume = openVolume
                    openSheet(NovelDetailSheet.DOWNLOAD, downloadFocus)
                }) else null,
                backdrop = backdrop, modifier = Modifier.sceneArrival(arrival, 3),
            )
            if (chapters.size > 1 || filtered || marked > 0) {
                NovelCollectionBar(filterOptions.map { it.first.label }, filterIndex, { index ->
                    jump = null
                    filterName = filterOptions[index].first.name
                    feedback.perform(FeelEvent.Selection)
                }, 0.dp, filterOptions.map { it.second }.takeIf { records != null }, active, unit = "章")
            }
        }
        val catalogueStatus: @Composable () -> Unit = {
            if (checkpoint != null && checkpoint.volumeId == openVolume && !chapterLoading && !directoryRefreshPending &&
                chapterError == null && checkpoint.chapter.id !in ordinals) {
                Text("本卷目录暂未收录上次阅读的章节", Modifier.padding(vertical = 4.dp),
                    color = DetailSecondary, style = MaterialTheme.typography.bodySmall)
            }
            if (staleResume) Text("续读章节的地址或权限已变化，请从本卷目录选择。",
                Modifier.padding(vertical = 4.dp), color = DetailSecondary, style = MaterialTheme.typography.bodySmall)
            if (offlineDirectory || refreshError != null) {
                val status = when {
                    archiveMode -> "本机目录 · 本版已下载 $archiveCount 章，章节可能不连续"
                    offlineDirectory && refreshError != null -> "仅显示已下载的章节 · $refreshError"
                    offlineDirectory && directoryRefreshPending -> "正在更新完整目录，可先读已下载的章节"
                    offlineDirectory -> "仅显示已下载的章节"
                    else -> "目录更新失败，保留上次目录 · $refreshError"
                }
                Text(status, Modifier.fillMaxWidth().padding(top = 6.dp),
                    color = if (refreshError == null) DetailSecondary else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                RecoveryHint(active && (networkFailure || offlineDirectory))
                if (onRetryDirectory != null && retryLabel != null) {
                    val waiting = rememberNovelRetryTime(retryAt)
                    MotionTextButton(onRetryDirectory, enabled = active && waiting == null) {
                        Text(when {
                            waiting != null -> "$waiting 后可重试"
                            archiveMode -> "查看完整目录"
                            offlineDirectory && retryLabel == "重试" -> "重试完整目录"
                            else -> retryLabel
                        })
                    }
                }
            }
            if (onViewDownloads != null && chapterError == null)
                MotionTextButton(onViewDownloads, enabled = active) { Text("本版已下载 · $archiveCount 章") }
            Spacer(Modifier.height(8.dp))
        }
        val searchField: @Composable () -> Unit = {
            if (searchOpen && directoryChapter == null) {
                val single = visible.singleOrNull()?.takeIf { chapter ->
                    query.isNotBlank() && openVolume != null && records != null && !chapterLoading && !directoryRefreshPending &&
                        chapterError == null && refreshError == null && matching != null && !chapter.ambiguous &&
                        (!chapter.locked || chapter.id in downloaded)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = if (focusedSearch) 2.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (focusedSearch) DetailAction(Icons.AutoMirrored.Outlined.ArrowBack, "关闭卷内查找",
                        enabled = active, onClick = chooseSearch)
                    ChapterSearchField(query, { query = it }, searchFocus, active = active && !more && !catalogueMore,
                        modifier = Modifier.weight(1f),
                        openMatchKey = single?.let { listOf(owner, openVolume, it, chapterPositions[it.id], checkpoint) },
                        acceptNumpadEnter = desktop,
                        placeholder = if (focusedSearch) "本卷章名或章号" else "本卷章名或章号，如 12-20、23",
                        onOpenMatch = single?.let { target -> { openChapter(target, "find") } },
                        submitSingleMatch = single != null && sheet == null,
                        showKeyboardOnOpen = !desktop, showFindShortcut = desktop && !focusedSearch)
                }
            }
        }
        val readingDock: @Composable () -> Unit = {
            if (readTarget != null || waitingForVolume && chapterLoading) {
                val targetTitle = readTarget?.title.orEmpty()
                val actionTitle = when {
                    waitingForVolume -> if (records == null) "核对阅读位置" else "读取章节目录"
                    useVolume -> if (dockPoint != null) "继续本卷" else "开始本卷"
                    checkpoint != null -> "继续阅读"
                    else -> "开始阅读"
                }
                val elsewhere = dockPoint != null && dockPoint.volumeId != openVolume && openVolume != null
                val destination = when {
                    waitingForVolume -> facts.volume.ifBlank { sourceName }
                    dockPoint == null -> targetTitle
                    elsewhere && facts.readingVolume.isNotBlank() -> "${facts.readingVolume} · $targetTitle"
                    else -> "${dockPoint.paragraphPosition()} · $targetTitle"
                }
                val description = if (dockPoint == null || waitingForVolume) destination else listOf(
                    if (useVolume) facts.volume else facts.readingVolume,
                    targetTitle, dockPoint.paragraphPosition(),
                ).filter(String::isNotBlank).joinToString("，")
                val options = buildList {
                    if (useVolume && checkpoint != null) add(DetailDockOption(
                        "继续上次阅读 · ${facts.readingVolume.ifBlank { checkpoint.chapter.title }.dockTitle()}",
                        desktopLabel = "继续上次阅读", desktopIcon = Icons.Outlined.MyLocation,
                    ) {
                        launchTarget = "read".takeIf { keyboardInput() }
                        onResume()
                    })
                    if (successor != null) add(DetailDockOption("打开下一章 · ${successor.title.dockTitle()}",
                        desktopLabel = "打开下一章", desktopIcon = Icons.Outlined.ViewList) {
                        openChapter(successor, "read")
                    })
                    if (resumeRow != null && dockPoint != null && dockPoint.pastStart)
                        add(DetailDockOption("从续读章节开头读", desktopIcon = Icons.Outlined.RestartAlt) {
                            launchTarget = "read".takeIf { keyboardInput() }
                            onRestart(resumeRow)
                        })
                    if (dockPoint != null && first != null && resumeRow != first) {
                        val firstLabel = if (first.id == chapters.firstOrNull()?.id) "从本卷第一章开始" else "从本卷首个可读章节开始"
                        add(DetailDockOption(firstLabel, desktopIcon = Icons.Outlined.RestartAlt) {
                            launchTarget = "read".takeIf { keyboardInput() }
                            onRestart(first)
                        })
                    }
                    if (checkpoint != null && canLocate) {
                        add(DetailDockOption("定位到上次阅读", desktopIcon = Icons.Outlined.MyLocation) {
                            enterVolume(checkpoint.volumeId, checkpoint.chapter.id, checkpoint.chapter.locator)
                        })
                    }
                    if (volumes.size > 1) add(DetailDockOption("分卷目录", desktopIcon = Icons.Outlined.ViewList, opensSheet = true) {
                        openSheet(NovelDetailSheet.VOLUMES, dockFocus)
                    })
                    if (!compactHeader && latest != null && openVolume != null)
                        add(DetailDockOption("定位${facts.latestLabel} · ${latest.title.dockTitle()}", desktopIcon = Icons.Outlined.MyLocation) {
                            enterVolume(openVolume, latest.id, latest.locator)
                        })
                    add(DetailDockOption("回到目录顶部", desktopIcon = Icons.Outlined.ViewList, onClick = jumpToCatalogue))
                }
                val compactTitle = when {
                    waitingForVolume -> "载入中"
                    useVolume -> actionTitle
                    dockPoint != null -> "继续"
                    else -> "阅读"
                }
                key(owner, openVolume, dockPoint, readTarget, useVolume, successor, waitingForVolume) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = if (short) 4.dp else 8.dp)) {
                        DetailActionDock(owner, backdrop,
                            DetailDockContent(actionTitle, compactTitle, destination,
                                "$actionTitle，$description", busy = waitingForVolume, showReadingOptions = true,
                                icon = Icons.AutoMirrored.Outlined.MenuBook),
                            canActivate = !waitingForVolume, active = active && !waitingForVolume, persistent = split || desktop,
                            modifier = Modifier.focusRequester(dockFocus).then(
                                if (returnTarget == "read") Modifier.focusRequester(returnFocus) else Modifier),
                            optionsLabel = "阅读选项", options = options, onActivate = readerAction)
                    }
                }
            }
        }
        Column(Modifier.widthIn(max = pageWidth).fillMaxSize()) {
            if (!focusedSearch) PageTitleHeader(
                title = book.title,
                backdrop = backdrop,
                modifier = Modifier.padding(horizontal = inset, vertical = if (short) 2.dp else 5.dp).sceneArrival(arrival),
                navigation = {
                    val label = when {
                        searchOpen -> "关闭卷内查找"
                        filtered -> "显示全部章节"
                        else -> "返回"
                    }
                    MotionIconButton(if (searchOpen || filtered) dismissLayer else onBack, enabled = active, tooltip = label) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, label, Modifier.size(20.dp))
                    }
                },
                summary = {
                    NovelDetailHeading(book, facts, showTitle = !split && (showHeaderTitle || searchOpen), active = active,
                        editionModifier = Modifier.focusRequester(editionFocus),
                        titleModifier = Modifier.focusRequester(headerTitleFocus),
                        onIntroduction = { openSheet(NovelDetailSheet.INTRODUCTION, headerTitleFocus) }, onSources = openSources)
                },
                actions = {
                    if (!compactHeader && !split && showHeaderTitle)
                        DetailAction(Icons.Outlined.ViewList, "回到目录工具栏", enabled = active, onClick = jumpToCatalogue)
                    DetailAction(
                        if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        if (saved) "移出书架" else "加入书架", selected = saved, enabled = active, onClick = onSave,
                    )
                    if (compactHeader) Box {
                        Box(Modifier.focusRequester(moreFocus)) {
                            DetailAction(Icons.Outlined.MoreHoriz, "更多作品操作", selected = more, enabled = active) { more = !more }
                        }
                        NovelActionMenu(moreFocus, more, active, if (!more) emptyList() else buildList {
                            add(ActionMenuEntry("作品资料与完整简介", icon = Icons.Outlined.ViewList) {
                                openSheet(NovelDetailSheet.INTRODUCTION, moreFocus)
                            })
                            if (canFollow) add(ActionMenuEntry(if (following) "取消追更" else "追更",
                                icon = Icons.Outlined.NotificationsNone, selected = following, onClick = onFollow))
                            if (repair != null && retryLabel != null)
                                add(ActionMenuEntry(retryLabel, icon = Icons.Outlined.FileOpen, onClick = repair))
                            onOpenComments?.let { add(ActionMenuEntry("评论", icon = Icons.Outlined.ChatBubbleOutline, onClick = it)) }
                            onOpenTracking?.let { add(ActionMenuEntry("小说追踪", icon = Icons.Outlined.Sync, onClick = it)) }
                            if (latest != null && openVolume != null)
                                add(ActionMenuEntry("定位${facts.latestLabel} · ${latest.title.dockTitle()}", icon = Icons.Outlined.MyLocation) {
                                    enterVolume(openVolume, latest.id, latest.locator)
                                })
                            if (showHeaderTitle) add(ActionMenuEntry("回到目录工具栏",
                                icon = Icons.Outlined.ViewList, onClick = jumpToCatalogue))
                        }, onDismiss = { more = false }, backdrop = backdrop)
                    } else {
                        if (canFollow) DetailAction(Icons.Outlined.NotificationsNone,
                            if (following) "取消追更" else "追更", selected = following, enabled = active, onClick = onFollow)
                        if (repair != null && retryLabel != null)
                            DetailAction(Icons.Outlined.FileOpen, retryLabel, enabled = active, onClick = repair)
                        onOpenComments?.let { DetailAction(Icons.Outlined.ChatBubbleOutline, "评论", enabled = active, onClick = it) }
                        onOpenTracking?.let { DetailAction(Icons.Outlined.Sync, "小说追踪", enabled = active, onClick = it) }
                    }
                },
            )
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (split) {
                    Column(Modifier.width(sideWidth).fillMaxHeight()) {
                        val scroll = rememberScrollState()
                        Column(Modifier.weight(1f).fillMaxWidth().mangaHazeSource(backdrop).verticalScroll(scroll)
                            .padding(horizontal = inset, vertical = 6.dp)) { summary() }
                        readingDock()
                    }
                    Spacer(Modifier.width(1.dp).fillMaxHeight().background(DetailForeground.copy(alpha = .08f)))
                }
                Column(Modifier.weight(1f).fillMaxHeight().mangaHazeSource(backdrop)) {
                    searchField()
                    // Pin only the two command rows. Errors and retry controls travel with
                    // the chapters, so even a short window has one scrolling directory.
                    if (split && !focusedSearch) Column(Modifier.fillMaxWidth().padding(horizontal = inset)) { tools() }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (paired) 2 else 1),
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            state = chapterList,
                            contentPadding = PaddingValues(start = inset, end = inset, top = 6.dp, bottom = 12.dp),
                        ) {
                            item("summary", span = { GridItemSpan(maxLineSpan) }) {
                                // The same list anchor survives a window crossing the split threshold.
                                if (split || searchOpen) Spacer(Modifier.height(1.dp)) else summary()
                            }
                            item("catalogue", span = { GridItemSpan(maxLineSpan) }) {
                                if (focusedSearch) {
                                    val status = when {
                                        matching == null || chapterLoading || waitingForRecords -> "查找中"
                                        query.isBlank() -> "${visible.size} 章"
                                        else -> "匹配 ${visible.size} 章"
                                    }
                                    Text(listOfNotNull(filter.label.takeIf { filtered }, status, activeVolume?.title)
                                        .filter(String::isNotBlank).joinToString(" · "),
                                        Modifier.padding(vertical = 4.dp), color = DetailSecondary,
                                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                } else Column(Modifier.fillMaxWidth()) {
                                    if (!split) {
                                        Spacer(Modifier.height(if (short) 3.dp else 9.dp))
                                        tools()
                                    }
                                    catalogueStatus()
                                }
                            }
                            if (chapterLoading || chapterError != null || visible.isEmpty()) {
                                item("catalogue-status", span = { GridItemSpan(maxLineSpan) }) {
                                    when {
                                        chapterLoading -> QuietLoading("正在读取${sourceName}目录")
                                        chapterError != null -> {
                                            val retry = onRetryVolume ?: openVolume?.let { id -> { onVolume(id) } }
                                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                                NovelReadingRecovery(
                                                    if (localEdition) "本地目录暂时无法打开" else "章节读取失败",
                                                    chapterError, active && networkFailure,
                                                    retryLabel?.takeIf { retry != null }, { if (active) retry?.invoke() },
                                                    archiveCount, onViewDownloads?.takeIf { active },
                                                    retryAt = retryAt,
                                                )
                                            }
                                        }
                                        archiveMode && chapters.isEmpty() -> EmptyMessage("没有可读的下载",
                                            "本机副本已变化，可返回完整目录查看。")
                                        waitingForRecords -> QuietLoading("正在整理本卷记录")
                                        matching == null -> QuietLoading("正在查找本卷章节")
                                        filtered -> EmptyMessage("“" + filter.label + "”中没有匹配的章节",
                                            if (query.isBlank()) "可查看本卷的其他章节。" else "保留当前关键词，查找整卷。",
                                            "查看全部章节") {
                                                filterName = NovelChapterFilter.ALL.name
                                            }
                                        query.isNotBlank() -> EmptyMessage("本卷没有匹配的章节", "试试章名、章号或其他关键词。",
                                            "清空查找") { query = ""; searchFocus++ }
                                        detail.volumes.isNotEmpty() && openVolume == null ->
                                            EmptyMessage("请选择分卷", "选择后查看对应章节。", "选择分卷") {
                                                openSheet(NovelDetailSheet.VOLUMES, volumeFocus)
                                            }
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
                                    compact = compactRows,
                                    searchTerm = query.trim(), position = chapterPositions[chapter.id],
                                    edition = book,
                                    modifier = Modifier.sceneArrival(if (index < 8) arrival else null, 4 + index / 3, 9.dp),
                                    recent = checkpoint?.takeIf { it.volumeId == openVolume && it.chapter.id == chapter.id },
                                    landing = when (chapter.id) {
                                        matchedChapter -> "跨源定位"
                                        noticeChapter -> "追更定位"
                                        else -> null
                                    },
                                    localEdition = localEdition,
                                    marks = volumeMarks[chapter.id].orEmpty().filter {
                                        it.book.sameReadingEdition(book) && it.chapter.locator == chapter.locator
                                    }, backdrop = backdrop, active = active && records != null,
                                    onOpenMark = { mark ->
                                        launchTarget = rowKey(chapter).takeIf { keyboardInput() }
                                        onOpenBookmark(chapter, mark)
                                    },
                                    onRead = { openChapter(chapter, rowKey(chapter), chapterOnly = true) },
                                    onResume = {
                                        launchTarget = rowKey(chapter).takeIf { keyboardInput() }
                                        onResume()
                                    },
                                    onDownload = { onDownload(chapter) },
                                    onRestart = {
                                        launchTarget = rowKey(chapter).takeIf { keyboardInput() }
                                        onRestart(chapter)
                                    },
                                    readingModifier = Modifier.onFocusChanged { focus ->
                                        val identity = rowKey(chapter)
                                        if (focus.isFocused) focusedChapter = identity
                                        else if (focusedChapter == identity) focusedChapter = null
                                    }.then(if (returnTarget == rowKey(chapter)) Modifier.focusRequester(returnFocus) else Modifier),
                                )
                            }
                        }
                    }
                }
            }
            // Let the keyboard and matches share a short phone viewport without the dock.
            if (!split && !(short && searchOpen)) readingDock()
        }
    }

    if (sheet == NovelDetailSheet.INTRODUCTION) {
        NovelInformationSheet(
            book, facts, backdrop, cover, saved, following, editionTitles, enabled = canRestoreFocus && !sourceSheetOpen,
            onDismiss = { sheet = null }, onEditions = openSources,
            onLocate = if (canLocate) ({ point ->
                enterVolume(point.volumeId, point.chapter.id, point.chapter.locator, layerFocus != null || keyboardInput())
            }) else null,
        )
    } else sheet?.let { current ->
        MotionBottomSheet(onDismissRequest = { sheet = null }, backdrop = backdrop, desktopCloseButton = true) { dismiss ->
            val acceptsCallbacks = LocalMotionSheetAcceptsCallbacks.current
            val keyboardInSheet = rememberKeyboardNavigation()
            val sheetTitle = if (current == NovelDetailSheet.VOLUMES) "分卷目录" else "选择下载章节"
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
                Text(sheetTitle, Modifier.padding(top = 4.dp, bottom = 10.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, color = DetailForeground)
                when (current) {
                    NovelDetailSheet.VOLUMES -> NovelVolumePicker(
                        volumes, openVolume, checkpoint, records, offlineCounts,
                        chapters.size.takeIf { !offlineDirectory && !chapterLoading && chapterError == null },
                        offlineVolumesOnly,
                    ) { chosen, target ->
                        if (acceptsCallbacks() && canRestoreFocus && volumes.any { it.id == chosen } &&
                            (target == null || target.volumeId == chosen && (target == checkpoint ||
                                records?.byVolume?.get(chosen)?.get(target.chapter.id) == target))) {
                            val withKeyboard = keyboardInSheet()
                            dismiss()
                            if (chosen != openVolume || target != null)
                                enterVolume(chosen, target?.chapter?.id, target?.chapter?.locator, withKeyboard)
                        }
                    }
                    NovelDetailSheet.INTRODUCTION -> Unit
                    NovelDetailSheet.DOWNLOAD -> if (downloadVolume == openVolume && openVolume != null && onDownloadVolume != null) {
                        val pendingVolume = remember(chapters, downloaded, downloading, downloadErrors, allowVolumeDownload) {
                            if (allowVolumeDownload) chapters.filter(::canDownload) else emptyList()
                        }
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
    volumes: List<NovelVolume>, current: String?, checkpoint: NovelCheckpoint?, records: NovelDetailRecords?,
    offline: Map<String, Int>, currentCount: Int?, partial: Boolean, onSelect: (String, NovelCheckpoint?) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(NovelVolumeFilter.ALL) }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val room = LocalMangaWindow.current.height >= 420.dp * scale
    val positions = remember(volumes, records, checkpoint) {
        volumes.mapNotNull { volume ->
            val point = checkpoint?.takeIf { it.volumeId == volume.id }
                ?: records?.byVolume?.get(volume.id)?.values?.firstOrNull()
            point?.let { volume.id to it }
        }.toMap()
    }
    fun accepts(option: NovelVolumeFilter, id: String) = when (option) {
        NovelVolumeFilter.ALL -> true
        NovelVolumeFilter.READ -> id in positions
        NovelVolumeFilter.MARKED -> !records?.marksByVolume?.get(id).isNullOrEmpty()
        NovelVolumeFilter.OFFLINE -> id in offline
    }
    val options = remember(volumes, positions, records, offline, filter) {
        NovelVolumeFilter.entries.mapNotNull { option ->
            val count = volumes.count { accepts(option, it.id) }
            if (option == NovelVolumeFilter.ALL || option == filter || volumes.size > 4 && count in 1 until volumes.size)
                option to count else null
        }
    }
    val selected = options.indexOfFirst { it.first == filter }.coerceAtLeast(0)
    val applied = options[selected].first
    val compactFilters = !room && volumes.size > 6 && options.size > 1
    if (volumes.size > 6) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CatalogueKeywordField(query, { query = it }, "查卷名、序号或续读章名", enabled = true, modifier = Modifier.weight(1f))
        if (compactFilters) Box {
            var expanded by remember { mutableStateOf(false) }
            val trigger = remember { FocusRequester() }
            MotionTextButton({ expanded = !expanded }, modifier = Modifier.focusRequester(trigger),
                contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(applied.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ExpandMore, "筛选分卷", Modifier.size(16.dp))
            }
            NovelActionMenu(trigger, expanded, true, if (!expanded) emptyList() else options.map { (option, count) ->
                ActionMenuEntry("${option.label} · $count 卷", selected = option == applied) { filter = option }
            }, onDismiss = { expanded = false })
        }
    }
    if (options.size > 1 && !compactFilters) NovelCollectionBar(options.map { it.first.label }, selected, { filter = options[it].first },
        0.dp, counts = options.map { it.second }, unit = "卷")
    val term = query.trim()
    val rows = remember(volumes, term, applied, positions, records, offline) {
        val ordinal = term.toIntOrNull()
        volumes.withIndex().filter { (index, volume) ->
            accepts(applied, volume.id) && (term.isEmpty() || volume.title.contains(term, ignoreCase = true) ||
                ordinal == index + 1 || positions[volume.id]?.chapter?.title?.contains(term, ignoreCase = true) == true)
        }
    }
    val list = key(term, applied) {
        rememberLazyListState(if (term.isEmpty()) rows.indexOfFirst { it.value.id == current }.coerceAtLeast(0) else 0)
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), state = list,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (rows.isEmpty()) item {
            MotionTextButton(onClick = { query = ""; filter = NovelVolumeFilter.ALL }) { Text("没有匹配的分卷，显示全部") }
        }
        items(rows, key = { it.value.id }) { (index, volume) ->
            val count = if (partial) null else if (volume.id == current) currentCount else volume.chapters.size.takeIf { it > 0 }
            val point = positions[volume.id]
            val marks = records?.marksByVolume?.get(volume.id)?.values?.sumOf { it.size } ?: 0
            val caption = listOfNotNull(count?.let { "$it 章" }, offline[volume.id]?.let { "已存 $it 章" },
                if (marks > 0) "$marks 枚书签" else null).joinToString(" · ")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    NovelDetailChoice(volume.title.ifBlank { "第 ${index + 1} 卷" },
                        point?.let { it.paragraphPosition() + " · " + it.chapter.title },
                        selected = volume.id == current, note = caption,
                        readingVolume = volume.id == checkpoint?.volumeId, onClick = { onSelect(volume.id, null) })
                }
                if (point != null) key(point) {
                    DetailAction(Icons.Outlined.MyLocation, "定位到${volume.title} · ${point.chapter.title}") {
                        onSelect(volume.id, point)
                    }
                }
            }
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

/** The selected volume owns the directory heading. The only tab row below it filters
 * chapters. More space exposes neighbours, never another scrolling navigation axis. */
@Composable
private fun NovelDirectoryToolbar(
    volumes: List<NovelVolume>, current: NovelVolume?, bookTitle: String, count: String?, reversed: Boolean, searchable: Boolean,
    canOrder: Boolean, active: Boolean, searching: Boolean, more: Boolean, onMore: (Boolean) -> Unit,
    volumeFocus: FocusRequester, searchFocus: FocusRequester, downloadFocus: FocusRequester,
    onPick: () -> Unit, onSelect: (String) -> Unit, onOrder: () -> Unit, onSearch: () -> Unit,
    onLocate: (() -> Unit)?, onDownload: (() -> Unit)?, backdrop: HazeState, modifier: Modifier = Modifier,
) {
    val index = remember(volumes, current?.id) { volumes.indexOfFirst { it.id == current?.id } }
    val choose = volumes.size > 1
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val label = if (choose) current?.title ?: "选择分卷"
        else current?.title?.takeUnless { it == bookTitle || it == "目录" || it == "第 1 卷" } ?: "章节目录"
    val ordinal = if (!choose) null else if (index >= 0) "${index + 1} / ${volumes.size} 卷" else "${volumes.size} 卷"
    val context = listOfNotNull(ordinal, count).joinToString(" · ")
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val extras = (if (canOrder) 1 else 0) + (if (onLocate != null) 1 else 0) + (if (onDownload != null) 1 else 0)
        // Reserve the decision for all three optional actions. A download completing
        // or a checkpoint loading must not move search or replace the menu under focus.
        val direct = maxWidth >= (if (choose) 150.dp else 110.dp) * scale + 44.dp * 4
        val arrows = choose && index >= 0 && direct && maxWidth >= 302.dp * scale + 44.dp * 6
        val compact = maxWidth < 450.dp * scale
        val actions = remember { FocusRequester() }
        LaunchedEffect(direct, extras) { if (direct || extras == 0) onMore(false) }
        if (more) DisposableEffect(Unit) {
            // A lazy header can leave composition while an anchored menu is open.
            onDispose { onMore(false) }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
            val selector = if (choose && active) Modifier.focusRequester(volumeFocus)
                .novelAction("查看全部 ${volumes.size} 卷", onPick) else Modifier
            Row(Modifier.weight(1f).heightIn(min = 48.dp).then(selector)
                .padding(end = 4.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(label, Modifier.semantics { heading() }, color = DetailForeground,
                        style = if (choose) MaterialTheme.typography.titleSmall else browseTitleStyle(18.sp, 24.sp),
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (context.isNotBlank()) Text(context, color = DetailSecondary,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (choose) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp), tint = DetailSecondary)
            }
            if (arrows) {
                val previous = volumes.getOrNull(index - 1)
                val next = volumes.getOrNull(index + 1)
                DetailAction(Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    previous?.let { "上一卷 · " + it.title } ?: "上一卷", enabled = active && previous != null) {
                    previous?.let { onSelect(it.id) }
                }
                DetailAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    next?.let { "下一卷 · " + it.title } ?: "下一卷", enabled = active && next != null) {
                    next?.let { onSelect(it.id) }
                }
            }
            if (direct && canOrder) ChapterOrderControl(reversed, active, compact, onOrder)
            if (direct && onLocate != null)
                DetailAction(Icons.Outlined.MyLocation, "定位到上次阅读", enabled = active, onClick = onLocate)
            if (direct && onDownload != null) Box(Modifier.focusRequester(downloadFocus)) {
                DetailAction(Icons.Outlined.Download, "选择下载章节", enabled = active, onClick = onDownload)
            }
            if (!direct && extras > 0) Box(Modifier.focusRequester(downloadFocus)) {
                Box(Modifier.focusRequester(actions)) {
                    DetailAction(Icons.Outlined.MoreHoriz, "更多目录操作", selected = more, enabled = active) { onMore(!more) }
                }
                NovelActionMenu(actions, more, active, if (!more) emptyList() else buildList {
                    if (canOrder) add(ActionMenuEntry(if (reversed) "恢复目录原序" else "倒序查看目录",
                        icon = Icons.Outlined.ViewList, onClick = onOrder))
                    if (onLocate != null) add(ActionMenuEntry("定位到上次阅读", icon = Icons.Outlined.MyLocation, onClick = onLocate))
                    if (onDownload != null) add(ActionMenuEntry("选择下载章节", icon = Icons.Outlined.Download, onClick = onDownload))
                }, onDismiss = { onMore(false) }, backdrop = backdrop)
            }
            Box(Modifier.focusRequester(searchFocus)) {
                DetailAction(Icons.Outlined.Search, if (searching) "关闭查找" else "查找本卷章节",
                    selected = searching, enabled = active && (searchable || searching), onClick = onSearch)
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
    backdrop: HazeState?,
    onSource: (NovelBook) -> Unit,
    onDismiss: () -> Unit,
    progress: Map<NovelBookKey, NovelCheckpoint> = emptyMap(),
    onResumeEdition: ((NovelCheckpoint, NovelReadingBaseline?) -> Unit)? = null,
    currentEdition: NovelBookKey? = null,
    notes: Map<NovelBookKey, String> = emptyMap(),
    ownsSelection: () -> Boolean = { true },
    comparison: NovelEditionComparison? = null,
    fromReader: Boolean = false,
    reviewOwner: Any? = null,
    inspect: ((NovelReadingLocation) -> NovelReadingBaseline)? = null,
    requestedResume: NovelCheckpoint? = null,
) {
    var pending by remember(book.key, currentEdition, reviewOwner) { mutableStateOf<NovelEditionReview?>(null) }
    // A grouped search result can show a cursor from another edition. Its
    // shortcut starts at the same confirmation used by an explicit switch.
    // Capture the actual point once. A later reply must never retarget it.
    var reviewing by remember(book.key, currentEdition, reviewOwner) {
        val point = requestedResume
        val destination = if (point == null) null else sources.singleOrNull {
            it.key != book.key && it.acceptsEditionPosition(point) && book.compatibleWith(it)
        }
        mutableStateOf(if (point != null && destination != null)
            NovelEditionReview(NovelEditionIntent.Resume(destination, point), point, inspect?.invoke(point.location))
            else null)
    }
    val list = rememberLazyListState()
    val context = LocalMangaContext.current
    var comparing by remember(comparison) { mutableStateOf<NovelBook?>(null) }
    var revision by remember(comparison) { mutableIntStateOf(0) }
    var result by remember(comparison) { mutableStateOf<Result<NovelEditionMatch>?>(null) }
    LaunchedEffect(comparison, comparing, revision) {
        val owner = comparison ?: return@LaunchedEffect
        val candidate = comparing ?: return@LaunchedEffect
        val ticket = revision
        val checked = novelResult { owner.compare(candidate) }
        if (ticket == revision && comparing == candidate && ownsSelection()) result = checked
    }
    val window = LocalMangaWindow.current
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val short = window.height < 388.dp * scale
    val narrow = window.width < 370.dp * scale
    val inset = if (narrow) 12.dp else 20.dp
    val sameSource = remember(sources) { sources.groupBy { it.sourceId } }
    fun editionName(edition: NovelBook): String {
        val group = sameSource[edition.sourceId].orEmpty()
        val site = sourceLabel(edition.sourceId)
        if (group.size < 2) return site
        val index = group.indexOfFirst { it.key == edition.key }
        return if (index < 0) site else "${index + 1}/${group.size} · $site"
    }
    fun valid(review: NovelEditionReview): Boolean {
        val choice = review.intent
        if (choice.edition !in sources || progress[choice.edition.key] != review.position) return false
        if (review.baseline != null) {
            val latest = review.location?.let { inspect?.invoke(it) } ?: return false
            if (!review.baseline.unchanged(latest)) return false
        }
        return when (choice) {
            is NovelEditionIntent.Open -> true
            is NovelEditionIntent.Resume -> choice.point == review.position && choice.edition.acceptsEditionPosition(choice.point) &&
                book.compatibleWith(choice.edition) &&
                (review.baseline == null || review.baseline.recent == choice.point)
            is NovelEditionIntent.Locate -> choice.comparison === comparison && choice.match === result?.getOrNull()
        }
    }
    fun stale() {
        reviewing = null
        showPlatformMessage(context, "版本、目录或进度已变化，请重新选择。")
    }
    LaunchedEffect(sources, reviewing) {
        val shown = reviewing ?: return@LaunchedEffect
        if (pending == null && shown.intent.edition !in sources) stale()
    }
    MotionBottomSheet(onDismissRequest = {
        val owned = ownsSelection()
        val chosen = pending
        val accepted = owned && chosen != null && valid(chosen)
        onDismiss()
        // A changed selection can invalidate the requested action while the sheet
        // closes. Never fall back to a different edition or a different kind of action.
        if (accepted && chosen != null) {
            when (val action = chosen.intent) {
                is NovelEditionIntent.Open -> if (action.edition.key != currentEdition) onSource(action.edition)
                is NovelEditionIntent.Resume -> onResumeEdition?.invoke(action.point, chosen.baseline)
                is NovelEditionIntent.Locate -> action.comparison.locate(action.match)
            }
        } else if (owned && chosen != null) stale()
    }, backdrop = backdrop, desktopCloseButton = true) { dismiss ->
        val acceptsCallbacks = LocalMotionSheetAcceptsCallbacks.current
        val keyboard = rememberKeyboardNavigation()
        var restoreEdition by remember(book.key, reviewOwner) { mutableStateOf<NovelBookKey?>(null) }
        val editionRequester = remember { FocusRequester() }
        fun accept(review: NovelEditionReview) {
            if (pending != null || !acceptsCallbacks() || !ownsSelection()) return
            if (!valid(review)) return stale()
            pending = review
            dismiss()
        }
        fun choose(intent: NovelEditionIntent) {
            if (pending != null || reviewing != null || !acceptsCallbacks() || !ownsSelection()) return
            val review = NovelEditionReview(intent, progress[intent.edition.key], intent.location()?.let { inspect?.invoke(it) })
            val anotherResume = intent is NovelEditionIntent.Resume && intent.edition.key != book.key
            if (currentEdition == null && !anotherResume || currentEdition == intent.edition.key) accept(review)
            else {
                if (intent !is NovelEditionIntent.Locate) comparing = null
                if (valid(review)) reviewing = review else stale()
            }
        }
        val review = reviewing
        if (review != null) {
            key(review) {
                NovelEditionConfirmation(review, editionName(book), editionName(review.intent.edition),
                    inset = inset, onCancel = {
                        if (pending == null && acceptsCallbacks()) {
                            restoreEdition = review.intent.edition.key.takeIf { keyboard() }
                            reviewing = null
                        }
                    },
                    onConfirm = { if (reviewing === review) accept(review) })
            }
            return@MotionBottomSheet
        }
        LaunchedEffect(restoreEdition, sources) {
            val target = restoreEdition ?: return@LaunchedEffect
            val index = sources.indexOfFirst { it.key == target }
            if (index >= 0 && keyboard()) {
                if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
                withFrameNanos {}
                if (keyboard() && acceptsCallbacks()) editionRequester.tryAttachedFocus()
            }
            restoreEdition = null
        }
        Column(Modifier.padding(start = inset, end = inset, bottom = if (short) 4.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("阅读版本 · ${sources.size}", Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge, color = DetailForeground)
            if (!short) Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = DetailSecondary)
            if (!short) Text(if (comparison != null) "比对基准 · ${comparison.volumeTitle} · ${comparison.origin.chapter.title}"
                else "各版本单独保存进度和下载", style = MaterialTheme.typography.labelMedium, color = DetailSecondary,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(
            Modifier.heightIn(max = 456.dp).weight(1f, fill = false),
            state = list,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(start = inset, end = inset, bottom = 18.dp),
        ) {
            items(sources, key = { it.key.homeResumeKey() }) { source ->
                val selected = source.key == currentEdition
                val display = if (selected) book else source
                val point = progress[source.key]?.takeIf {
                    source.acceptsEditionPosition(it) && display.sameReadingEdition(it.book) && book.compatibleWith(it.book)
                }
                val title = editionName(source)
                val subtitle = listOfNotNull(display.author.takeIf(String::isNotBlank),
                    display.title.takeIf { it.isNotBlank() && it != book.title },
                    display.latest.ifBlank { display.updated }.takeIf { it.isNotBlank() && point == null }).joinToString(" · ")
                val relation = when {
                    selected -> "当前版"
                    source.key == book.key -> null
                    source.workIdentity.author.isBlank() || book.workIdentity.author.isBlank() -> "同名 · 作者待核对"
                    source.workIdentity.title != book.workIdentity.title -> "异名 · 作者相符"
                    else -> "同名 · 作者相符"
                }
                val note = listOfNotNull(relation, notes[source.key]?.takeIf(String::isNotBlank))
                    .joinToString(" · ")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).then(if (restoreEdition == source.key) Modifier.focusRequester(editionRequester)
                        else Modifier)) {
                        NovelDetailChoice(title, subtitle.takeIf { it.isNotBlank() }, selected, display,
                            showCover = !narrow, note = note, point = point) {
                            choose(NovelEditionIntent.Open(source))
                        }
                    }
                    if (point != null && onResumeEdition != null && !(selected && fromReader)) key(point) {
                        CompactSearchResumeButton(point.chapter.title + " · " + point.paragraphPosition(),
                            "$title · ${source.title}", pending == null, null) { choose(NovelEditionIntent.Resume(source, point)) }
                    }
                }
                if (!selected && comparison != null && comparison.origin.book.sourceId != source.sourceId) {
                    val checking = source == comparing
                    val match = result?.getOrNull()?.takeIf { checking }
                    val error = result?.exceptionOrNull()?.takeIf { checking }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        if (checking) {
                            val status = when {
                                match != null -> "${match.volume.title} · ${match.chapter.title}"
                                error != null -> (error as? NovelMatchRefusal)?.reason ?: "暂时无法读取此版本目录。"
                                else -> "正在比对分卷与章节…"
                            }
                            Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyMedium, color = DetailForeground)
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            val label = when {
                                match != null -> "只定位目录，保留两版进度"
                                point != null -> "本版已有独立进度"
                                else -> "查找对应章节"
                            }
                            Text(label, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall, color = DetailSecondary)
                            if (checking && match == null && error == null) {
                                MotionTextButton(onClick = { comparing = null }) { Text("取消") }
                            } else if (match != null) {
                                MotionTextButton(onClick = {
                                    if (result?.getOrNull() === match)
                                        choose(NovelEditionIntent.Locate(comparison, match))
                                }) { Text("核对并定位") }
                            } else MotionTextButton(onClick = {
                                if (acceptsCallbacks() && ownsSelection()) {
                                    result = null
                                    comparing = source
                                    revision++
                                }
                            }) { Text(if (error != null) "重试比对" else "比对章节") }
                        }
                    }
                }
            }
        }
    }
}

/** Switching editions is a separate decision from inspecting a match. Keep the
 * native target and its observed cursors together through the dismissal animation. */
@Composable
private fun NovelEditionConfirmation(
    review: NovelEditionReview, from: String, to: String, inset: Dp,
    onCancel: () -> Unit, onConfirm: () -> Unit,
) {
    val action = review.intent
    val destination = if (action is NovelEditionIntent.Locate) action.match.detail.book else action.edition
    val colors = MaterialTheme.colorScheme
    val lastVisit = review.baseline?.recent ?: review.position
    val recent = lastVisit?.takeIf { destination.acceptsEditionPosition(it) }
    val recorded = review.baseline?.chapter?.takeIf { destination.acceptsEditionPosition(it) }
    val details = when (action) {
        is NovelEditionIntent.Locate -> "只在目标目录定位，不打开正文。两版进度各自保留。"
        is NovelEditionIntent.Resume -> "从这个版本自己的记录继续。翻页、滚动或朗读后才更新它的进度。"
        is NovelEditionIntent.Open -> "仅打开这个版本的目录。进度、书签和下载各自保留。"
    }
    val confirm = when (action) {
        is NovelEditionIntent.Locate -> "切换并定位"
        is NovelEditionIntent.Resume -> "切换并续读"
        is NovelEditionIntent.Open -> "切换到此目录"
    }
    val back = remember { FocusRequester() }
    val keyboard = rememberKeyboardNavigation()
    LaunchedEffect(review) {
        if (keyboard()) {
            withFrameNanos {}
            if (keyboard()) back.tryAttachedFocus()
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())
        .padding(start = inset, end = inset, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MotionIconButton(onCancel, modifier = Modifier.focusRequester(back).size(44.dp), tooltip = "返回版本列表") {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回版本列表", Modifier.size(20.dp))
            }
            Text("切换阅读版本", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ChapterSourceLogo(destination.sourceId, to, Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("$from → $to", color = colors.primary, style = MaterialTheme.typography.labelLarge)
                Text(destination.title, style = MaterialTheme.typography.titleMedium)
                if (destination.author.isNotBlank()) Text(destination.author, color = DetailSecondary,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        Column(Modifier.fillMaxWidth().background(colors.surfaceContainerHigh, RoundedCornerShape(14.dp))
            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (action is NovelEditionIntent.Locate) {
                val match = action.match
                Text("原版 · ${action.comparison.volumeTitle} · ${action.comparison.origin.chapter.title}",
                    style = MaterialTheme.typography.bodySmall, color = DetailSecondary)
                Text("定位到 · ${match.volume.title} · ${match.chapter.title}",
                    style = MaterialTheme.typography.titleSmall)
            }
            if (recent != null) {
                val recentVolume = if (action is NovelEditionIntent.Locate) {
                    action.match.detail.volumes.singleOrNull { it.id == recent.volumeId }?.title
                        ?.takeIf(String::isNotBlank) ?: "分卷待核对"
                } else null
                Text(listOfNotNull("目标版上次阅读", recentVolume, recent.chapterPosition()).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium)
            } else Text(if (lastVisit == null) "目标版暂无可续读记录" else "目标版记录与当前资料不符，请在目录中核对。",
                style = MaterialTheme.typography.bodyMedium)
            if (recorded != null && recorded != recent) Text("目标章节另有记录 · " + recorded.chapterPosition(),
                style = MaterialTheme.typography.bodySmall, color = DetailSecondary)
            if (action is NovelEditionIntent.Locate && listOfNotNull(recent, recorded).any {
                    it.location == review.location && it.chapter.locator != action.match.chapter.locator
                }) Text("目标章节正文地址已变化，请在目录中核对。", color = colors.error,
                style = MaterialTheme.typography.bodySmall)
        }
        Text(details, style = MaterialTheme.typography.bodyMedium, color = DetailSecondary)
        MotionButton(onClick = onConfirm, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(confirm) }
    }
}

@Composable
private fun NovelDetailChoice(
    title: String,
    subtitle: String?,
    selected: Boolean,
    source: NovelBook? = null,
    readingVolume: Boolean = false,
    showCover: Boolean = true,
    note: String? = null,
    point: NovelCheckpoint? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val highlight = when {
        contrast && (focused || selected) -> Modifier.background(colors.surfaceContainerHigh)
        focused -> Modifier.background(colors.primary.copy(alpha = .18f))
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
        if (source != null && showCover) NovelCover(source, Modifier.size(44.dp, 66.dp).mangaCoverCard(6.dp, 2.dp), miniature = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (source != null) ChapterSourceLogo(source.sourceId, title, Modifier.size(16.dp))
                Text(title, color = if (selected && !contrast) colors.primary else DetailForeground, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (subtitle != null) Text(subtitle, color = DetailSecondary,
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (point != null) Text(point.paragraphPosition() + " · " + point.chapter.title,
                color = DetailForeground, style = MaterialTheme.typography.labelMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!note.isNullOrBlank()) Text(note, color = if (contrast) DetailForeground else colors.primary,
                style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (readingVolume) Icon(Icons.Filled.Bookmark, if (selected) "当前卷 · 上次阅读" else "上次阅读的分卷",
            Modifier.size(16.dp), tint = DetailSecondary)
        else if (selected) Icon(Icons.Outlined.Check, "当前选择", Modifier.size(18.dp), tint = DetailForeground)
    }
}

@Composable
private fun NovelChapterRow(
    chapter: NovelChapter,
    downloaded: Boolean,
    downloading: Boolean,
    downloadError: String?,
    edition: NovelBook,
    number: Int,
    compact: Boolean,
    searchTerm: String,
    position: NovelCheckpoint?,
    marks: List<NovelBookmark>, backdrop: HazeState, active: Boolean, onOpenMark: (NovelBookmark) -> Unit,
    recent: NovelCheckpoint?,
    landing: String?,
    localEdition: Boolean,
    onRead: () -> Unit,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onDownload: () -> Unit,
    readingModifier: Modifier,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val readable = !chapter.ambiguous && (!chapter.locked || downloaded)
    val current = recent?.takeIf { !chapter.ambiguous && it.chapter.locator == chapter.locator && edition.acceptsEditionPosition(it) }
    val held = position?.takeIf { !chapter.ambiguous && it.chapter.locator == chapter.locator && edition.acceptsEditionPosition(it) }
    val isCurrent = current != null
    val separate = held?.takeIf { current != null && !it.sameParagraph(current) }
    val cursor = current ?: held
    val stale = !chapter.ambiguous && cursor == null && (recent != null || position != null)
    val restart = cursor?.pastStart == true
    val shareSlot = compact && readable && !localEdition && (marks.isNotEmpty() || separate != null || restart)
    val menuDownload = shareSlot && !chapter.locked && !downloading && !downloaded && downloadError != NOVEL_ARCHIVE_CONFLICT
    val transfer = when {
        chapter.ambiguous -> "目录中有同号章节，请核对版本"
        downloading -> "下载中"
        downloaded && shareSlot -> "已下载"
        downloadError != null && !downloaded -> downloadError
        !readable -> "来源限制此章"
        else -> null
    }
    val location = when {
        stale -> "章节地址已变化 · 从头阅读"
        cursor != null -> (if (isCurrent) "上次阅读" else "读至") + " · " + cursor.paragraphPosition()
        else -> null
    }
    val note = if (transfer != null && location != null) "$location · $transfer" else transfer ?: location
    val status = listOfNotNull(landing, note, separate?.let { "本章记录 · ${it.paragraphPosition()}" },
        "${marks.size} 枚书签".takeIf { marks.isNotEmpty() }).joinToString(" · ").takeIf { it.isNotBlank() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val highlight = when {
        contrast && (focused || isCurrent || landing != null) -> colors.surfaceContainerHigh
        focused -> colors.primary.copy(alpha = .16f)
        isCurrent -> colors.primary.copy(alpha = .12f)
        landing != null -> colors.tertiary.copy(alpha = .12f)
        readable && hovered -> colors.primary.copy(alpha = .055f)
        else -> Color.Transparent
    }
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).background(highlight, RoundedCornerShape(12.dp)),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).then(readingModifier)
            .clickable(interaction, indication = null, enabled = active && readable, role = Role.Button,
                onClickLabel = (if (stale) "从头阅读" else "阅读") + chapter.title,
                onClick = if (isCurrent) onResume else if (stale) onRestart else onRead)
            .semantics { if (isCurrent) stateDescription = "读到这里" }
            .motionPress(interaction, enabled = active && readable, pressedScale = .985f)
            .padding(horizontal = if (compact) 7.dp else 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!compact && isCurrent) Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterStart) {
                Icon(Icons.Outlined.MyLocation, null, Modifier.size(18.dp), tint = colors.primary)
            } else if (!compact) Text(number.toString().padStart(2, '0'), Modifier.widthIn(min = 26.dp),
                color = DetailSecondary, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                maxLines = 1)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val matched = searchMatchText(chapter.title, searchTerm, colors.primary)
                val numberInk = DetailSecondary
                val title = if (!compact) matched else buildAnnotatedString {
                    withStyle(SpanStyle(color = numberInk, fontSize = 12.sp, fontFeatureSettings = "tnum")) {
                        append(number.toString().padStart(2, '0') + "  ")
                    }
                    append(matched)
                }
                Text(title, color = when {
                    !readable -> DetailSecondary
                    isCurrent && !contrast -> colors.primary
                    else -> DetailForeground
                }, style = MaterialTheme.typography.bodyMedium, maxLines = if (compact) 3 else 2, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal)
                if (status != null) Text(status, color = if (downloadError != null && !downloading && !downloaded) colors.error
                    else DetailSecondary, style = MaterialTheme.typography.labelSmall,
                    maxLines = if (compact && separate != null) 3 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (readable && (marks.isNotEmpty() || separate != null || menuDownload)) Box {
            var menu by remember(chapter, marks, active, current, held, menuDownload, downloadError) { mutableStateOf(false) }
            var page by remember(menu) { mutableIntStateOf(0) }
            val direct = marks.size == 1 && !restart && separate == null && !menuDownload
            val label = when {
                direct -> "打开第 " + (marks.first().blockIndex + 1L) + " 段书签"
                menuDownload -> "本章阅读选项与下载"
                else -> "选择本章记录、书签或起点"
            }
            val trigger = remember(chapter) { FocusRequester() }
            Box(Modifier.focusRequester(trigger)) {
                DetailAction(if (marks.isEmpty() || menuDownload) Icons.Outlined.MoreHoriz else Icons.Filled.Bookmark, label,
                    enabled = active, selected = marks.isNotEmpty()) {
                    if (direct) onOpenMark(marks.first()) else menu = !menu
                }
            }
            val ordered = if (menu) remember(marks) { marks.sortedBy { it.blockIndex } } else emptyList()
            NovelActionMenu(trigger, menu, active, if (!menu) emptyList() else buildList {
                if (separate != null) add(ActionMenuEntry("本章记录 · ${separate.paragraphPosition()}",
                    icon = Icons.Outlined.MyLocation, onClick = onRead))
                if (restart) add(ActionMenuEntry("从本章开头读", icon = Icons.Outlined.RestartAlt, onClick = onRestart))
                if (menuDownload) add(ActionMenuEntry(when {
                    downloadError == null -> "下载本章"
                    downloadError == "下载已暂停" -> "继续下载本章"
                    else -> "重试下载本章"
                }, icon = if (downloadError == null) Icons.Outlined.Download else Icons.Outlined.Refresh, onClick = onDownload))
                val pageSize = 6
                val start = page * pageSize
                val end = minOf(start + pageSize, ordered.size)
                if (start > 0) add(ActionMenuEntry("上一组书签", keepOpen = true) { page = (page - 1).coerceAtLeast(0) })
                for (index in start until end) {
                    val mark = ordered[index]
                    add(ActionMenuEntry("书签 · 第 ${mark.blockIndex + 1L} 段", icon = Icons.Filled.Bookmark) { onOpenMark(mark) })
                }
                if (end < ordered.size) add(ActionMenuEntry("下一组书签 · 余 ${ordered.size - end} 枚", keepOpen = true) {
                    page = (page + 1).coerceAtMost(ordered.lastIndex / pageSize)
                })
            }, onDismiss = { menu = false }, backdrop = backdrop)
        } else if (readable && restart)
            DetailAction(Icons.Outlined.RestartAlt, "从头阅读${chapter.title}", enabled = active, onClick = onRestart)
        when {
            menuDownload || shareSlot && (downloaded || downloading) -> Unit
            downloading -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
            }
            downloaded && !localEdition -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, "已下载，可离线阅读", Modifier.size(17.dp), tint = colors.primary)
            }
            localEdition -> Unit
            chapter.ambiguous || downloadError == NOVEL_ARCHIVE_CONFLICT -> Unit
            chapter.locked -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(17.dp), tint = DetailSecondary)
            }
            downloadError != null -> DetailAction(Icons.Outlined.Refresh,
                if (downloadError == "下载已暂停") "继续下载${chapter.title}" else "重试下载${chapter.title}", enabled = active, onClick = onDownload)
            else -> DetailAction(Icons.Outlined.Download, "下载${chapter.title}", enabled = active, onClick = onDownload)
        }
    }
}
