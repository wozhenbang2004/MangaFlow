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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.reader.NovelReaderPane
import dev.mangaflow.ui.ActionPrompt
import dev.mangaflow.ui.ActionPromptDialog
import dev.mangaflow.ui.BrowseTabs
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.paneChange
import dev.mangaflow.ui.motion.GlyphMotion
import dev.mangaflow.ui.platform.rememberOpenDocumentPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private data class NovelSelection(val book: NovelBook, val alternatives: List<NovelBook>)
private enum class NovelReaderOrigin { LIST, DIRECTORY, HOME }
private data class NovelReadingTarget(
    val book: NovelBook,
    val volumeId: String,
    val chapter: NovelChapter,
    val position: Int,
    val requireExactPosition: Boolean,
    val origin: NovelReaderOrigin,
)
private data class NovelVolumeTurn(val volume: NovelVolume, val direction: Int, val offline: Boolean)
private class NovelReadingDirectory(
    val volumes: List<NovelVolume>, val volumeIndex: Int,
    val chapters: List<NovelChapter>, val chapterIndex: Int, val offline: Boolean,
) {
    fun hasAdjacent(direction: Int) =
        chapterIndex + direction in chapters.indices || volumeIndex + direction in volumes.indices
}
private data class NovelCatalogueKey(val feed: NovelFeed, val query: String, val sourceIds: List<String>)
private enum class NovelPersonalSheet(val parent: NovelPersonalSheet? = null) {
    TOOLS, SOURCES(TOOLS), COPY_CLOUD(TOOLS), WENKU_SHELF(SOURCES), STATISTICS(TOOLS),
}

/** Preserve the source boundary even when two providers use the same ID or an ID contains punctuation. */
internal fun NovelBookKey.homeResumeKey(): String = "${sourceId.length}:$sourceId$id"

internal fun NovelServices.homeResumeCheckpoints(snapshot: NovelLibraryState): List<NovelCheckpoint> {
    if (snapshot.readUnavailable) return emptyList()
    val sources = (online + local).mapTo(mutableSetOf(), NovelSource::id)
    val offline = snapshot.downloads.mapTo(mutableSetOf()) { NovelChapterKey(it.book.key, it.chapter.id) }
    return snapshot.progress.filter { point ->
        point.book.sourceId.isNotBlank() && point.book.id.isNotBlank() && point.volumeId.isNotBlank() &&
            point.chapter.id.isNotBlank() && point.blockIndex >= 0 &&
            (NovelChapterKey(point.book.key, point.chapter.id) in offline ||
                !point.chapter.locked && point.book.sourceId in sources)
    }
}

@Composable
internal fun NovelWorkspace(
    services: NovelServices,
    tracking: NovelTrackingController,
    readingActivity: NovelReadingActivity,
    onOpenLanSync: () -> Unit,
    onManageTrackingAccounts: () -> Unit,
    onOpenCopyAccount: () -> Unit,
    active: Boolean,
    backRequest: Int,
    searchRequest: Int,
    findRequest: Int,
    navigation: @Composable () -> Unit,
    onNestedBackChange: (Boolean) -> Unit,
    onFindAvailable: (Boolean) -> Unit,
    homeResumeBookKey: String? = null,
    onHomeResumeConsumed: () -> Unit = {},
    onExitHomeResume: (() -> Unit)? = null,
    navigationVisible: Boolean = true,
    requestedDestination: NovelTab? = null,
    destinationRequest: Int = 0,
    onDestinationChange: (NovelTab) -> Unit = {},
    onNestedContentChange: (Boolean) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val saveable = rememberSaveableStateHolder()
    val bookBackdrop = rememberHazeState()
    val library by services.library.state.collectAsState()
    val transfers by services.downloads.collectAsState()
    val transfersLoading by services.downloadLoading.collectAsState()
    val transferNotice by services.downloadNotice.collectAsState()
    val followedUpdates by services.following.collectAsState()
    val copyProfile by services.copyAccount.profile.collectAsState()
    val trackingState by tracking.state.collectAsState()
    var tabName by rememberSaveable { mutableStateOf(NovelTab.DISCOVER.name) }
    val tab = NovelTab.entries.firstOrNull { it.name == tabName } ?: NovelTab.DISCOVER
    var consumedDestination by rememberSaveable { mutableIntStateOf(0) }
    val pendingDestination = requestedDestination != null && destinationRequest != 0 && consumedDestination != destinationRequest
    var query by rememberSaveable { mutableStateOf("") }
    var personalQuery by rememberSaveable(tab) { mutableStateOf<String?>(null) }
    var personalFocus by remember { mutableIntStateOf(0) }
    fun showPersonalSearch() {
        if (personalQuery == null) personalQuery = ""
        personalFocus++
    }
    var pendingBrowseSearch by remember { mutableIntStateOf(0) }
    var browseBack by remember { mutableStateOf<(() -> Unit)?>(null) }
    var committedQuery by rememberSaveable { mutableStateOf(query.trim()) }
    var personalSheet by remember { mutableStateOf<NovelPersonalSheet?>(null) }
    var bookOriginSheet by remember { mutableStateOf<NovelPersonalSheet?>(null) }
    var discussion by remember { mutableStateOf<NovelBook?>(null) }
    var trackingBook by remember { mutableStateOf<NovelBook?>(null) }
    var selectedSources by remember { mutableStateOf(emptySet<String>()) }
    var selection by remember { mutableStateOf<NovelSelection?>(null) }
    var sourceSheetOwner by remember { mutableStateOf<NovelBookKey?>(null) }
    var volumeId by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf<NovelReadingTarget?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var saveConfirmation by remember { mutableStateOf<NovelDownload?>(null) }
    var historyConfirmation by remember { mutableStateOf<NovelBook?>(null) }
    var detailRetry by remember { mutableIntStateOf(0) }
    var chapterRetry by remember { mutableIntStateOf(0) }
    var readerRetry by remember { mutableIntStateOf(0) }

    val typedQuery = query.trim()
    val requestQuery = if (typedQuery.isBlank()) "" else committedQuery
    val scopeKey = remember(services.online, tab.feed, requestQuery, selectedSources) {
        val feed = tab.feed ?: NovelFeed.DISCOVER
        val ids = services.online.mapNotNull { source ->
            val available = if (requestQuery.isNotBlank()) source.canSearch else feed in source.feeds
            source.id.takeIf { available && (selectedSources.isEmpty() || it in selectedSources) }
        }
        NovelCatalogueKey(feed, requestQuery, ids)
    }
    val sourceOptions = remember(services.online, tab.feed, typedQuery.isNotBlank()) {
        services.online.map { source ->
            NovelSourceOption(source.id, source.label, if (typedQuery.isNotBlank()) source.canSearch else tab.feed in source.feeds)
        }
    }
    LaunchedEffect(typedQuery) {
        if (typedQuery.isNotBlank() && typedQuery != committedQuery) delay(300)
        committedQuery = typedQuery
    }
    val catalogues = remember(services) { linkedMapOf<NovelCatalogueKey, NovelCatalogue>() }
    val catalogue = remember(scopeKey) {
        catalogues.getOrPut(scopeKey) {
            if (catalogues.size >= 12) catalogues.remove(catalogues.keys.first())?.cancelRequests()
            NovelCatalogue(scopeKey.query, scopeKey.feed, services.online.filter { it.id in scopeKey.sourceIds })
        }
    }
    val readingTarget = reading
    val resumableBooks: Map<NovelBookKey, NovelCheckpoint> =
        if (readingTarget != null || library.progress.isEmpty()) emptyMap()
        else remember(services, library.progress, library.downloads, library.readUnavailable) {
            services.homeResumeCheckpoints(library).associateBy { it.book.key }
        }
    var pendingVolumeTurn by remember(readingTarget) { mutableStateOf<NovelVolumeTurn?>(null) }
    val current = selection
    val currentKey = current?.book?.key
    var detailResult by remember(currentKey, detailRetry) { mutableStateOf<Result<NovelDetail>?>(null) }
    val offlineVolumes = remember(library.downloads, currentKey) {
        if (currentKey == null) emptyList() else library.downloads.filter { it.book.key == currentKey }.offlineVolumes()
    }
    val onlineDetail = detailResult?.getOrNull()
    val usingOffline = onlineDetail?.volumes.isNullOrEmpty() && offlineVolumes.isNotEmpty()
    val detail = if (usingOffline && current != null) NovelDetail(current.book, offlineVolumes) else onlineDetail
    val volume = detail?.volumes?.firstOrNull { it.id == volumeId }
    var chapterResult by remember(currentKey, volume?.id, usingOffline, chapterRetry) {
        mutableStateOf<Result<List<NovelChapter>>?>(null)
    }
    val offlineVolume = offlineVolumes.firstOrNull { it.id == volume?.id }
    val offlineDirectory = usingOffline || (offlineVolume != null && chapterResult?.getOrNull().isNullOrEmpty())
    val chapters = if (offlineDirectory) offlineVolume?.chapters.orEmpty() else chapterResult?.getOrNull().orEmpty()
    // A non-empty online catalogue can still have withdrawn this exact volume or chapter.
    val readingDirectory = remember(readingTarget, currentKey, onlineDetail, volume?.id, chapterResult, offlineVolumes) {
        val target = readingTarget ?: return@remember null
        if (currentKey != target.book.key) return@remember null
        val online = onlineDetail?.takeIf { it.book.key == target.book.key }?.volumes.orEmpty()
        val onlineIndex = online.indexOfFirst { it.id == target.volumeId }
        if (onlineIndex >= 0 && volume?.id == target.volumeId) {
            val rows = chapterResult?.getOrNull().orEmpty()
            val index = rows.indexOfFirst { it.id == target.chapter.id }
            if (index >= 0) return@remember NovelReadingDirectory(online, onlineIndex, rows, index, offline = false)
        }
        val localIndex = offlineVolumes.indexOfFirst { it.id == target.volumeId }
        val rows = offlineVolumes.getOrNull(localIndex)?.chapters ?: return@remember null
        val index = rows.indexOfFirst { it.id == target.chapter.id }
        if (index >= 0) NovelReadingDirectory(offlineVolumes, localIndex, rows, index, offline = true) else null
    }
    var documentResult by remember(readingTarget, readerRetry) { mutableStateOf<Result<NovelDocument>?>(null) }
    var restartChapter by remember(readingTarget, readerRetry) { mutableStateOf(false) }
    var remoteFavorite by remember(currentKey, copyProfile?.username) { mutableStateOf<Boolean?>(null) }
    var remoteFavoriteLoading by remember(currentKey, copyProfile?.username) { mutableStateOf(false) }
    val catalogueVisible = active && tab.feed != null && current == null && typedQuery == requestQuery
    DisposableEffect(catalogue, catalogueVisible) {
        onDispose { catalogue.cancelRequests() }
    }
    LaunchedEffect(catalogue, catalogueVisible) {
        if (catalogueVisible) catalogue.fresh()
    }
    LaunchedEffect(active, currentKey, detailRetry) {
        val work = current?.book ?: return@LaunchedEffect
        if (!active) return@LaunchedEffect
        detailResult = novelResult { services.detail(work) }
    }
    LaunchedEffect(currentKey, detail?.volumes, readingTarget != null) {
        // Only the book page may choose a default volume. The reader owns its exact target.
        val volumes = detail?.volumes.orEmpty()
        if (reading == null && volumes.isNotEmpty() && volumes.none { it.id == volumeId }) {
            val latest = library.progress.firstOrNull { it.book.key == currentKey }?.volumeId
            volumeId = volumes.firstOrNull { it.id == latest }?.id ?: volumes.first().id
        }
    }
    LaunchedEffect(active, tab, library.following) {
        if (active && tab == NovelTab.SHELF) services.refreshFollowing()
    }
    LaunchedEffect(active, currentKey, copyProfile?.username) {
        if (active && currentKey?.sourceId == "copy" && copyProfile != null) {
            remoteFavoriteLoading = true
            try {
                remoteFavorite = novelResult { services.copyAccount.novelFavorite(currentKey.id) }.getOrNull()
            } finally { remoteFavoriteLoading = false }
        }
    }
    LaunchedEffect(active, currentKey, volume?.id, chapterRetry, usingOffline) {
        val work = detail?.book ?: return@LaunchedEffect
        val requested = volume ?: return@LaunchedEffect
        if (active && !usingOffline) chapterResult = novelResult { services.chapters(work, requested) }
    }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val document = documentResult?.getOrNull()
    val needsRestart = readingTarget?.requireExactPosition == true && !restartChapter && document != null &&
        readingTarget.position !in document.blocks.indices
    val trackingReadingTime = active && readingTarget != null && documentResult?.isSuccess == true &&
        !needsRestart && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(readingTarget, trackingReadingTime) {
        if (!trackingReadingTime) return@LaunchedEffect
        var since = monotonicTimeMillis()
        try {
            while (true) {
                delay(15_000)
                val now = monotonicTimeMillis()
                readingActivity.add(now - since)
                since = now
            }
        } finally {
            readingActivity.add(monotonicTimeMillis() - since)
        }
    }
    LaunchedEffect(active, readingTarget, readerRetry) {
        val requested = readingTarget ?: return@LaunchedEffect
        // Returning from another workspace must not replace the open text or reset its scroll position.
        if (active && documentResult?.isSuccess != true) documentResult = novelResult {
            services.read(requested.book, requested.chapter)
        }
    }

    fun openBook(book: NovelBook, alternatives: List<NovelBook> = emptyList()) {
        val matching = (listOf(book) + alternatives).distinctBy(NovelBook::key)
        if (selection?.book?.key != book.key) volumeId = null
        val known = catalogues.values.asSequence().flatMap { it.state.groups.asSequence() }
            .firstOrNull { group -> group.any { it.key == book.key } }.orEmpty()
        selection = NovelSelection(book, (matching + known).distinctBy(NovelBook::key))
        sourceSheetOwner = null
        services.acknowledgeUpdate(book.key)
        reading = null
    }

    fun read(book: NovelBook, volumeKey: String, chapter: NovelChapter, position: Int? = null,
             requireExactPosition: Boolean = false, origin: NovelReaderOrigin? = null) {
        val history = library.chapterProgress.firstOrNull { it.book.key == book.key && it.chapter.id == chapter.id }
        val source = origin ?: reading?.takeIf { it.book.key == book.key }?.origin
            ?: if (selection?.book?.key == book.key) NovelReaderOrigin.DIRECTORY else NovelReaderOrigin.LIST
        if (selection?.book?.key != book.key) openBook(book)
        volumeId = volumeKey
        reading = NovelReadingTarget(book, volumeKey, chapter, position ?: history?.blockIndex ?: 0,
            requireExactPosition, source)
    }

    fun resumeBook(key: NovelBookKey) {
        val latest = services.homeResumeCheckpoints(services.library.state.value).firstOrNull { it.book.key == key }
        if (latest == null) problem = "这部轻小说的上次阅读位置已不可用。"
        else read(latest.book, latest.volumeId, latest.chapter, latest.blockIndex, requireExactPosition = true)
    }

    fun leaveBook() {
        selection = null
        volumeId = null
        personalSheet = bookOriginSheet
        bookOriginSheet = null
    }

    fun goBack() {
        when {
            historyConfirmation != null -> historyConfirmation = null
            saveConfirmation != null -> saveConfirmation = null
            problem != null -> problem = null
            discussion != null -> discussion = null
            trackingBook != null -> trackingBook = null
            sourceSheetOwner != null -> sourceSheetOwner = null
            personalSheet != null -> personalSheet = personalSheet?.parent
            reading != null -> {
                val origin = reading?.origin
                reading = null
                if (origin != NovelReaderOrigin.DIRECTORY) leaveBook()
                if (origin == NovelReaderOrigin.HOME) onExitHomeResume?.invoke()
            }
            selection != null -> leaveBook()
            browseBack != null -> browseBack?.invoke()
            personalQuery != null -> personalQuery = null
            query.isNotEmpty() -> query = ""
            navigationVisible && tab != NovelTab.DISCOVER -> tabName = NovelTab.DISCOVER.name
        }
    }

    var consumedSearch by rememberSaveable { mutableIntStateOf(0) }
    var consumedBack by remember { mutableIntStateOf(backRequest) }
    LaunchedEffect(backRequest, active) {
        if (active && consumedBack != backRequest) {
            consumedBack = backRequest
            goBack()
        }
    }
    // Observe child-owned layers in composition, including a blank search field and the source sheet.
    val bookOpen = reading != null || selection != null
    val localSurface = bookOpen || browseBack != null || historyConfirmation != null || saveConfirmation != null ||
        problem != null || discussion != null || trackingBook != null || personalSheet != null ||
        sourceSheetOwner != null || query.isNotEmpty() || personalQuery != null
    val destinationReady = !pendingDestination && searchRequest == consumedSearch
    val findAvailable = when {
        reading != null -> document != null && !needsRestart
        selection != null -> detail != null
        else -> tab.feed == null && personalSheet == null && !importing
    }
    SideEffect {
        if (active) {
            onNestedBackChange(localSurface || (navigationVisible && tab != NovelTab.DISCOVER))
            onNestedContentChange(bookOpen)
            if (destinationReady) onDestinationChange(tab)
            onFindAvailable(findAvailable)
        }
    }
    var previousFind by remember { mutableIntStateOf(findRequest) }
    LaunchedEffect(findRequest) {
        if (previousFind != findRequest && active && tab.feed == null && selection == null && personalSheet == null) {
            showPersonalSearch()
        }
        previousFind = findRequest
    }
    LaunchedEffect(searchRequest, active) {
        if (active && searchRequest != consumedSearch) {
            consumedSearch = searchRequest
            personalSheet = null
            bookOriginSheet = null
            discussion = null
            trackingBook = null
            sourceSheetOwner = null
            reading = null
            selection = null
            if (tab.feed == null) tabName = NovelTab.DISCOVER.name
            pendingBrowseSearch = searchRequest
        }
    }
    val activeNow by rememberUpdatedState(active)
    val homeResumeKeyNow by rememberUpdatedState(homeResumeBookKey)
    val consumeHomeResume by rememberUpdatedState(onHomeResumeConsumed)
    var handledHomeResume by remember(services) { mutableStateOf<String?>(null) }
    LaunchedEffect(services, active, homeResumeBookKey) {
        val requested = homeResumeBookKey
        if (requested == null) {
            handledHomeResume = null
            return@LaunchedEffect
        }
        if (!active || requested == handledHomeResume) return@LaunchedEffect
        services.library.awaitLoaded()
        if (!activeNow || homeResumeKeyNow != requested) return@LaunchedEffect
        val snapshot = services.library.state.value
        val point = services.homeResumeCheckpoints(snapshot).firstOrNull { it.book.key.homeResumeKey() == requested }
        handledHomeResume = requested
        if (point != null) {
            personalSheet = null
            bookOriginSheet = null
            discussion = null
            trackingBook = null
            sourceSheetOwner = null
            problem = null
            read(point.book, point.volumeId, point.chapter, point.blockIndex,
                requireExactPosition = true, origin = NovelReaderOrigin.HOME)
        } else {
            problem = if (snapshot.readUnavailable) "暂时无法读取轻小说的阅读记录。"
                else "这部轻小说的上次阅读位置已不可用。"
        }
        consumeHomeResume()
    }

    fun runWork(fallback: String, task: suspend () -> Unit) {
        scope.launch {
            novelResult(task).exceptionOrNull()?.let { problem = it.novelMessage(fallback) }
        }
    }

    val currentDestinationRequest by rememberUpdatedState(destinationRequest)
    var importOrigin by remember { mutableIntStateOf(0) }
    val importPicker = rememberOpenDocumentPicker { uri ->
        if (uri != null && !importing) {
            importing = true
            scope.launch {
                try {
                    val book = services.local.importDocument(uri, "")
                    services.library.setSaved(book, true)
                    // A completed import belongs to the shelf even if its owner has navigated away.
                    if (activeNow && importOrigin == currentDestinationRequest && tabName == NovelTab.SHELF.name &&
                        selection == null && reading == null && personalSheet == null && personalQuery == null) {
                        openBook(book)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    problem = failure.novelMessage("小说文件导入失败")
                } finally { importing = false }
            }
        }
    }

    val selectTab: (NovelTab) -> Unit = { target ->
        if (tab != target) {
            pendingBrowseSearch = 0
            tabName = target.name
            query = ""
        }
    }
    LaunchedEffect(destinationRequest, requestedDestination, active) {
        if (!active || !pendingDestination || requestedDestination == null) return@LaunchedEffect
        consumedDestination = destinationRequest
        personalSheet = null
        bookOriginSheet = null
        discussion = null
        trackingBook = null
        sourceSheetOwner = null
        reading = null
        selection = null
        personalQuery = null
        historyConfirmation = null
        saveConfirmation = null
        problem = null
        pendingBrowseSearch = 0
        query = ""
        selectTab(requestedDestination)
    }
    val launchAdjacent: (Int) -> Unit = adjacent@ { direction ->
        val target = readingTarget ?: return@adjacent
        if (reading !== target) return@adjacent
        val directory = readingDirectory ?: return@adjacent
        val same = directory.chapters.getOrNull(directory.chapterIndex + direction)
        if (same != null) {
            pendingVolumeTurn = null
            read(target.book, target.volumeId, same)
        } else {
            val nextVolume = directory.volumes.getOrNull(directory.volumeIndex + direction) ?: return@adjacent
            pendingVolumeTurn = NovelVolumeTurn(nextVolume, direction, directory.offline)
        }
    }
    val volumeTurn = pendingVolumeTurn
    LaunchedEffect(readingTarget, volumeTurn, active) {
        val target = readingTarget ?: return@LaunchedEffect
        val turn = volumeTurn ?: return@LaunchedEffect
        if (!active) {
            pendingVolumeTurn = null
            return@LaunchedEffect
        }
        val result = novelResult { if (turn.offline) turn.volume.chapters else services.chapters(target.book, turn.volume) }
        ensureActive()
        if (reading !== target || pendingVolumeTurn != turn) return@LaunchedEffect
        pendingVolumeTurn = null
        result.onSuccess { neighbors ->
            val chapter = if (turn.direction > 0) neighbors.firstOrNull() else neighbors.lastOrNull()
            if (chapter != null) read(target.book, turn.volume.id, chapter)
            else problem = "这一卷没有可阅读的章节。"
        }.onFailure { problem = it.novelMessage("相邻卷目录加载失败") }
    }

    fun queueChapters(book: NovelBook, fromVolume: String, selected: List<NovelChapter>) {
        val source = onlineDetail?.takeIf { it.book.key == book.key && volume?.id == fromVolume && !offlineDirectory }
        val index = source?.volumes?.indexOfFirst { it.id == fromVolume } ?: -1
        services.downloadVolume(book, fromVolume, selected, index, volume?.copy(chapters = chapters))
    }
    val requestDownload: (NovelBook, String, NovelChapter) -> Unit = { book, fromVolume, chapter ->
        val key = NovelChapterKey(book.key, chapter.id)
        when (transfers[key]?.status) {
            NovelDownloadStatus.PAUSED, NovelDownloadStatus.FAILED -> services.resumeDownload(key)
            NovelDownloadStatus.QUEUED, NovelDownloadStatus.DOWNLOADING -> Unit
            null -> queueChapters(book, fromVolume, listOf(chapter))
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (readingTarget != null) {
            val target = readingTarget
            if (document == null) {
                NovelWorkStatus(target.chapter.title, documentResult?.exceptionOrNull()?.novelMessage("正文加载失败"),
                    onBack = ::goBack, onRetry = { readerRetry++ })
            } else if (needsRestart) {
                NovelWorkStatus(target.chapter.title, "这一章的正文已变化，原来的段落不在当前版本中。",
                    onBack = ::goBack, onRetry = { restartChapter = true }, actionLabel = "从本章开头读")
            } else {
                val previous = readingDirectory?.hasAdjacent(-1) == true
                val next = readingDirectory?.hasAdjacent(1) == true
                val canComplete = remember(trackingState, target.book.key, target.volumeId, target.chapter.id) {
                    tracking.canAutoCompleteChapter(target.book.key, target.volumeId, target.chapter.id)
                }
                key(target.book.key, target.chapter.id) { NovelReaderPane(
                    bookTitle = target.book.title, chapterTitle = target.chapter.title, document = document,
                    sourceId = target.book.sourceId,
                    onChapterRead = if (canComplete) ({ tracking.completeChapter(target.book.key, target.volumeId, target.chapter.id) }) else null,
                    position = if (restartChapter) 0 else target.position,
                    onPosition = { services.saveProgress(target.book, target.volumeId, target.chapter, it) },
                    onBack = ::goBack, onDirectory = { reading = null },
                    onPrevious = if (previous) ({ launchAdjacent(-1) }) else null,
                    onNext = if (next) ({ launchAdjacent(1) }) else null,
                    loadingChapterDirection = volumeTurn?.direction ?: 0,
                    offlineDirectory = readingDirectory?.offline == true,
                    onDownload = { requestDownload(target.book, target.volumeId, target.chapter) },
                    canDownload = target.book.sourceId != services.local.id &&
                        library.downloads.none { it.book.key == target.book.key && it.chapter.id == target.chapter.id } &&
                        transfers[NovelChapterKey(target.book.key, target.chapter.id)]?.isActive != true,
                    bookmarkedPositions = remember(library.bookmarks, target.book.key, target.chapter.id) {
                        library.bookmarks.asSequence().filter {
                            it.book.key == target.book.key && it.chapter.id == target.chapter.id
                        }.mapTo(mutableSetOf()) { it.blockIndex }
                    },
                    onBookmark = { index, marked -> runWork("无法保存书签") {
                        services.library.setBookmark(target.book, target.volumeId, target.chapter, index, marked)
                    } },
                    findRequest = findRequest,
                ) }
            }
        } else if (current != null) {
            val openSources: (() -> Unit)? = if (current.alternatives.size > 1)
                ({ sourceSheetOwner = current.book.key }) else null
            if (detail == null) {
                NovelWorkStatus(current.book.title, detailResult?.exceptionOrNull()?.novelMessage("作品加载失败"),
                    onBack = ::goBack, onRetry = { detailRetry++ }, backdrop = bookBackdrop,
                    onOpenSources = openSources)
            } else saveable.SaveableStateProvider("detail/" + detail.book.sourceId + "/" + detail.book.id) {
                val resume = resumableBooks[detail.book.key]
                val workTransfers = remember(transfers, detail.book.key) { transfers.filterKeys { it.book == detail.book.key } }
                val offline = remember(library.downloads, detail.book.key) {
                    library.downloads.asSequence().filter { it.book.key == detail.book.key }.mapTo(mutableSetOf()) { it.chapter.id }
                }
                val local = detail.book.sourceId == services.local.id
                NovelDetailPane(
                    detail = detail, sourceCount = current.alternatives.size, openVolume = volumeId, chapters = chapters,
                    chapterLoading = volume != null && !offlineDirectory && chapterResult == null,
                    chapterError = chapterResult?.exceptionOrNull()?.novelMessage("目录加载失败")?.takeUnless { offlineDirectory },
                    offlineDirectory = offlineDirectory,
                    onRetryDirectory = when {
                        usingOffline && detailResult != null -> ({ detailRetry += 1 })
                        !usingOffline && offlineDirectory && chapterResult != null -> ({ chapterRetry += 1 })
                        else -> null
                    },
                    saved = library.saved.any { it.key == detail.book.key }, following = detail.book.key in library.following,
                    resume = resume, downloaded = if (local) chapters.mapTo(mutableSetOf(), NovelChapter::id) else offline,
                    downloading = workTransfers.filterValues { it.isActive }.keys.mapTo(mutableSetOf()) { it.chapterId },
                    localEdition = local,
                    onBack = ::goBack, backdrop = bookBackdrop, onOpenSources = openSources,
                    sourceSheetOpen = sourceSheetOwner == current.book.key,
                    canRestoreFocus = active && lifecycleState.isAtLeast(Lifecycle.State.RESUMED) &&
                        discussion == null && trackingBook == null && personalSheet == null && problem == null,
                    onVolume = {
                        if (volumeId == it) chapterRetry++ else volumeId = it
                    },
                    onRead = { chapter -> volumeId?.let { read(detail.book, it, chapter) } },
                    onResume = { resumeBook(detail.book.key) },
                    onDownload = { chapter -> volumeId?.let { requestDownload(detail.book, it, chapter) } },
                    onSave = { runWork("无法保存书架") {
                        services.library.setSaved(detail.book, library.saved.none { it.key == detail.book.key })
                    } },
                    onFollow = { runWork("无法保存追更") {
                        services.library.setFollowing(detail.book, detail.book.key !in library.following)
                    } },
                    remoteFavorite = remoteFavorite,
                    remoteFavoriteLoading = remoteFavoriteLoading,
                    onRemoteFavorite = if (detail.book.sourceId == "copy" && copyProfile != null && detail.book.remoteUuid.isNotBlank()) ({
                        if (!remoteFavoriteLoading) {
                            remoteFavoriteLoading = true
                            runWork("拷贝收藏状态无法更新") {
                                try {
                                    val known = remoteFavorite
                                    remoteFavorite = if (known == null) services.copyAccount.novelFavorite(detail.book.id)
                                        else services.copyAccount.setNovelFavorite(detail.book.id, detail.book.remoteUuid, !known)
                                } finally { remoteFavoriteLoading = false }
                            }
                        }
                    }) else null,
                    onOpenComments = if (detail.book.sourceId == "copy" && detail.book.remoteUuid.isNotBlank()) ({
                        discussion = detail.book
                    }) else null,
                    onOpenTracking = { trackingBook = detail.book },
                    findRequest = findRequest,
                    sourceLabel = services::label,
                    onRetryVolume = { chapterRetry++ },
                    downloadErrors = workTransfers.mapNotNull { (key, job) ->
                        (job.error ?: "下载已暂停".takeIf { job.status == NovelDownloadStatus.PAUSED })?.let { key.chapterId to it }
                    }.toMap(),
                    onDownloadVolume = if (local) null else ({ requested ->
                        volumeId?.let { id -> queueChapters(detail.book, id, requested) }
                    }),
                )
            }
        } else if (tab.feed != null) {
            saveable.SaveableStateProvider("browse/" + tab.name) {
                val continueFromFeed by rememberUpdatedState<(NovelBookKey) -> Unit> { key ->
                    if (active && selection == null && key in resumableBooks) resumeBook(key)
                }
                val quickRead = remember(resumableBooks) { NovelBrowseReading(resumableBooks) { continueFromFeed(it) } }
                CompositionLocalProvider(LocalNovelBrowseReading provides quickRead) {
                    NovelBrowsePane(
                        navigationVisible = navigationVisible, navigationRequest = consumedDestination,
                        tab = tab, onTab = selectTab, query = query, onQuery = { query = it },
                        sourceOptions = sourceOptions,
                        selectedSources = selectedSources,
                        onSelectSource = { id ->
                            selectedSources = when {
                                selectedSources.isEmpty() -> sourceOptions.filter(NovelSourceOption::available)
                                    .mapTo(linkedSetOf()) { it.id }.minus(id)
                                id !in selectedSources -> selectedSources + id
                                selectedSources.size > 1 -> selectedSources - id
                                else -> selectedSources
                            }
                        },
                        onResetSources = { selectedSources = emptySet() },
                        state = if (catalogueVisible) catalogue.state else NovelBrowseState(pending = scopeKey.sourceIds.toSet()),
                        resultQuery = catalogue.query, onOpen = { book, alternatives -> openBook(book, alternatives) },
                        onRetry = { id -> scope.launch { catalogue.retry(id) } },
                        onLoadMore = { manual -> scope.launch { catalogue.more(manual) } },
                        onRefresh = { scope.launch { catalogue.refresh() } },
                        onNavigation = navigation, searchRequest = pendingBrowseSearch,
                        onSearchRequestHandled = { request -> if (pendingBrowseSearch == request) pendingBrowseSearch = 0 },
                        onBrowseBackChange = { browseBack = it }, active = active,
                    )
                }
            }
        } else saveable.SaveableStateProvider("personal/" + tab.name) {
            NovelPersonalPane(
                navigationVisible = navigationVisible,
                tab = tab, onTab = selectTab, navigation = navigation, library = library, downloads = transfers,
                query = personalQuery, onQuery = { personalQuery = it }, onFind = ::showPersonalSearch,
                focusRequest = personalFocus, active = active && personalSheet == null,
                resumableBooks = resumableBooks,
                transfersLoading = transfersLoading, transferNotice = transferNotice,
                onOpenTools = { personalSheet = NovelPersonalSheet.TOOLS },
                sourceLabel = services::label, onImport = {
                    importOrigin = destinationRequest
                    importPicker.launch(arrayOf("application/epub+zip", "text/plain", "application/octet-stream", "*/*"))
                },
                importing = importing, onOpenBook = { openBook(it) },
                following = followedUpdates, onCheckFollowing = services::refreshFollowing,
                onOpenBookmark = { read(it.book, it.volumeId, it.chapter, it.blockIndex, requireExactPosition = true) },
                onResume = { resumeBook(it.book.key) },
                onOpenDownload = { read(it.book, it.volumeId, it.chapter) },
                onRemoveDownload = { saveConfirmation = it },
                onRemoveHistory = { historyConfirmation = it },
                onResumeDownload = { services.resumeDownload(NovelChapterKey(it.book.key, it.chapter.id)) },
                onRetryFailures = services::retryFailedDownloads,
                onPauseDownload = { services.pauseDownload(NovelChapterKey(it.book.key, it.chapter.id)) },
                onDismissFailure = { services.dismissFailure(NovelChapterKey(it.book.key, it.chapter.id)) },
                onCancelDownload = { services.cancelDownload(NovelChapterKey(it.book.key, it.chapter.id)) },
            )
        }
    }

    if (current != null && sourceSheetOwner == current.book.key && readingTarget == null) {
        NovelBookSourceSheet(
            book = detail?.book?.takeIf { it.key == current.book.key } ?: current.book,
            sources = current.alternatives,
            sourceLabel = services::label,
            backdrop = bookBackdrop,
            onSource = { openBook(it, current.alternatives) },
            onDismiss = { sourceSheetOwner = null },
        )
    }

    when (personalSheet) {
        NovelPersonalSheet.TOOLS -> NovelLibraryTools(
            onSync = { personalSheet = null; onOpenLanSync() },
            onSources = { personalSheet = NovelPersonalSheet.SOURCES },
            onCopyCloud = {
                if (copyProfile == null) { personalSheet = null; onOpenCopyAccount() }
                else personalSheet = NovelPersonalSheet.COPY_CLOUD
            },
            onStats = { personalSheet = NovelPersonalSheet.STATISTICS },
            onDismiss = { personalSheet = null },
        )
        NovelPersonalSheet.SOURCES -> NovelSourceAccountsSheet(services.websiteAccounts,
            onOpenWenkuShelf = { personalSheet = NovelPersonalSheet.WENKU_SHELF }, onDismiss = ::goBack)
        NovelPersonalSheet.COPY_CLOUD -> NovelCopyCloudSheet(services.copyAccount,
            onOpen = { personalSheet = null; bookOriginSheet = NovelPersonalSheet.COPY_CLOUD; openBook(it) }, onDismiss = ::goBack)
        NovelPersonalSheet.WENKU_SHELF -> NovelWenkuShelfSheet(services.websiteAccounts,
            onOpen = { personalSheet = null; bookOriginSheet = NovelPersonalSheet.WENKU_SHELF; openBook(it) }, onDismiss = ::goBack)
        NovelPersonalSheet.STATISTICS -> NovelStatsSheet(library, readingActivity, onDismiss = ::goBack)
        null -> Unit
    }
    discussion?.let { book -> NovelCopyDiscussionSheet(book, services.copyAccount, onDismiss = { discussion = null }) }
    trackingBook?.takeIf { it.key == detail?.book?.key }?.let { book ->
        val resume = library.progress.firstOrNull { it.book.key == book.key }
        NovelTrackingSheet(tracking, book, volume, chapters, resume,
            onContinueReading = { targetVolumeId, chapterId ->
                val targetVolume = detail?.volumes?.firstOrNull { it.id == targetVolumeId }
                if (targetVolume != null) runWork("无法打开对应的本机章节") {
                    val sourceChapters = if (volume?.id == targetVolumeId) chapters else services.chapters(book, targetVolume)
                    val chapter = sourceChapters.firstOrNull { it.id == chapterId } ?: error("这条章节位置已变化。")
                    if (selection?.book?.key == book.key && trackingBook?.key == book.key) {
                        trackingBook = null
                        read(book, targetVolumeId, chapter)
                    }
                }
            },
            onManageAccounts = { trackingBook = null; onManageTrackingAccounts() },
            onDismiss = { trackingBook = null },
        )
    }

    // Match the Back stack. A late error waits behind the decision about this exact edition.
    val history = historyConfirmation
    val offline = saveConfirmation
    val message = problem
    val prompt = when {
        !active -> null
        history != null -> ActionPrompt("删除阅读历史？", "清除这本书和各章节的阅读进度，保留书签和离线内容。",
            subject = "${history.title} · ${services.label(history.sourceId)}")
        offline != null -> ActionPrompt("删除离线章节？", "仅删除本章的离线文件，保留阅读进度。",
            subject = "${offline.book.title} · ${services.label(offline.book.sourceId)}\n${offline.chapter.title}")
        else -> message?.let { ActionPrompt("轻小说", it) }
    }
    ActionPromptDialog(prompt, onDismiss = {
        when {
            history != null && historyConfirmation === history -> historyConfirmation = null
            offline != null && saveConfirmation === offline -> saveConfirmation = null
            history == null && offline == null && problem == message -> problem = null
        }
    }, onRemove = when {
        history != null -> ({
            if (historyConfirmation === history) {
                historyConfirmation = null
                runWork("无法删除阅读历史") { services.library.removeProgress(history.key) }
            }
        })
        offline != null -> ({
            if (saveConfirmation === offline) {
                saveConfirmation = null
                runWork("无法删除离线章节") { services.library.removeDownload(offline.book.key, offline.chapter.id) }
            }
        })
        else -> null
    })
}

internal suspend fun <T> novelResult(task: suspend () -> T): Result<T> = try {
    Result.success(task())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}

@Composable
private fun NovelWorkStatus(
    title: String,
    error: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    backdrop: HazeState = rememberHazeState(),
    onOpenSources: (() -> Unit)? = null,
    actionLabel: String = "重试",
) {
    val actions: (@Composable () -> Unit)? = if (onOpenSources != null) ({
        MotionIconButton(onOpenSources, Modifier.size(44.dp), tooltip = "切换阅读来源") {
            Icon(Icons.Outlined.Tune, "切换阅读来源")
        }
    }) else null
    Column(Modifier.fillMaxSize().windowInsetsPadding(screenFitContentInsets()).padding(16.dp)) {
        PageTitleHeader(title, backdrop, navigation = {
            MotionIconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.ArrowBack, "返回")
            }
        }, summary = {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }, actions = actions)
        Box(Modifier.fillMaxSize().mangaHazeSource(backdrop), contentAlignment = Alignment.Center) {
            if (error == null) QuietLoading("正在载入轻小说")
            else EmptyMessage("轻小说暂时无法打开", error, actionLabel, onRetry)
        }
    }
}

@Composable
private fun NovelPersonalPane(
    navigationVisible: Boolean,
    tab: NovelTab,
    onTab: (NovelTab) -> Unit,
    query: String?,
    onQuery: (String?) -> Unit,
    onFind: () -> Unit,
    focusRequest: Int,
    active: Boolean,
    navigation: @Composable () -> Unit,
    library: NovelLibraryState,
    resumableBooks: Map<NovelBookKey, NovelCheckpoint>,
    downloads: Map<NovelChapterKey, NovelDownloadJob>,
    transfersLoading: Boolean,
    transferNotice: String?,
    onOpenTools: () -> Unit,
    sourceLabel: (String) -> String,
    onImport: () -> Unit,
    importing: Boolean,
    following: Map<NovelBookKey, NovelFollowResult>,
    onCheckFollowing: () -> Unit,
    onOpenBookmark: (NovelBookmark) -> Unit,
    onOpenBook: (NovelBook) -> Unit,
    onResume: (NovelCheckpoint) -> Unit,
    onOpenDownload: (NovelDownload) -> Unit,
    onRemoveDownload: (NovelDownload) -> Unit,
    onRemoveHistory: (NovelBook) -> Unit,
    onResumeDownload: (NovelDownloadJob) -> Unit,
    onRetryFailures: (List<NovelDownloadJob>) -> Unit,
    onPauseDownload: (NovelDownloadJob) -> Unit,
    onDismissFailure: (NovelDownloadJob) -> Unit,
    onCancelDownload: (NovelDownloadJob) -> Unit,
) {
    var downloadFilter by rememberSaveable { mutableIntStateOf(0) }
    var bookmarkTab by rememberSaveable { mutableStateOf(false) }
    val showBookmarks = tab == NovelTab.HISTORY && library.bookmarks.isNotEmpty() &&
        (bookmarkTab || library.progress.isEmpty())
    val primaryList = rememberLazyListState()
    val bookmarkList = rememberLazyListState()
    val pendingList = rememberLazyListState()
    val downloadedList = rememberLazyListState()
    val term = query?.trim().orEmpty()
    val listState = when {
        term.isNotEmpty() -> key(term, showBookmarks, downloadFilter) { rememberLazyListState() }
        showBookmarks -> bookmarkList
        downloadFilter == 1 -> pendingList
        downloadFilter == 2 -> downloadedList
        else -> primaryList
    }
    val backdrop = rememberHazeState()
    fun matches(book: NovelBook, chapter: NovelChapter? = null): Boolean =
        book.title.contains(term, ignoreCase = true) || book.author.contains(term, ignoreCase = true) ||
            chapter?.title?.contains(term, ignoreCase = true) == true
    val savedBooks = remember(tab, library.saved, term) {
        if (tab != NovelTab.SHELF || term.isEmpty()) library.saved else library.saved.filter { matches(it) }
    }
    val bookmarks = remember(showBookmarks, library.bookmarks, term) {
        if (!showBookmarks || term.isEmpty()) library.bookmarks else library.bookmarks.filter { matches(it.book, it.chapter) }
    }
    val recentBooks = remember(tab, showBookmarks, library.progress, term) {
        if (tab != NovelTab.HISTORY || showBookmarks || term.isEmpty()) library.progress
        else library.progress.filter { matches(it.book, it.chapter) }
    }
    val pendingDownloads = remember(tab, downloads, downloadFilter, term) {
        if (tab != NovelTab.DOWNLOADS || downloadFilter == 2) emptyList()
        else downloads.values.filter { term.isEmpty() || matches(it.book, it.chapter) }
    }
    val failed = remember(pendingDownloads) { pendingDownloads.filter { it.status == NovelDownloadStatus.FAILED } }
    val jobsByBook = remember(pendingDownloads) { pendingDownloads.groupBy { it.book.key } }
    val savedByBook = remember(tab, library.downloads, downloadFilter, term) {
        if (tab != NovelTab.DOWNLOADS || downloadFilter == 1) emptyMap()
        else library.downloads.filter { term.isEmpty() || matches(it.book, it.chapter) }.groupBy { it.book.key }
    }
    val workKeys = remember(jobsByBook, savedByBook) { jobsByBook.keys + savedByBook.keys }
    val arrival = rememberSceneArrival(tab, active)
    Column(Modifier.fillMaxSize().windowInsetsPadding(
        screenFitContentInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Bottom)).imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally) {
        NovelWorkspaceHeader(tab, onTab, navigation, navigationVisible = navigationVisible,
            modifier = Modifier.widthIn(max = MangaLayout.ListWidth).padding(
                horizontal = if (navigationVisible) 8.dp else 16.dp, vertical = 2.dp),
            backdrop = backdrop, arrival = arrival, actions = {
            if (tab == NovelTab.SHELF) {
                MotionIconButton(onClick = onImport, enabled = !importing, modifier = Modifier.size(44.dp), tooltip = "导入 EPUB 或 TXT") {
                    Icon(Icons.Outlined.FileOpen, "导入 EPUB 或 TXT")
                }
                if (library.following.isNotEmpty()) MotionIconButton(onClick = onCheckFollowing,
                    modifier = Modifier.size(44.dp), tooltip = "检查追更", glyphMotion = GlyphMotion.Rotate) {
                    Icon(Icons.Outlined.Refresh, "检查追更")
                }
                MotionIconButton(onClick = onOpenTools, modifier = Modifier.size(44.dp), tooltip = "轻小说书架工具") {
                    Icon(Icons.Outlined.MoreVert, "轻小说书架工具")
                }
            }
            val searchLabel = if (query == null) "查找${tab.label}" else "关闭查找"
            MotionIconButton(onClick = { if (query == null) onFind() else onQuery(null) },
                modifier = Modifier.size(44.dp), tooltip = searchLabel,
                glyphMotion = if (query == null) GlyphMotion.Search else GlyphMotion.Lift) {
                Icon(if (query == null) Icons.Outlined.Search else Icons.Outlined.Close, searchLabel)
            }
        })
        if (query != null) {
            val requester = remember { FocusRequester() }
            var appliedFocus by rememberSaveable { mutableIntStateOf(0) }
            LaunchedEffect(focusRequest, active) {
                if (active && focusRequest != 0 && appliedFocus != focusRequest) {
                    withFrameNanos { }
                    requester.requestFocus()
                    appliedFocus = focusRequest
                }
            }
            CatalogueKeywordField(query, { onQuery(it) },
                if (tab == NovelTab.SHELF) "查找书名或作者" else "查找书名、作者或章节",
                enabled = active, modifier = Modifier.widthIn(max = MangaLayout.ListWidth)
                    .padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(requester))
        }
        if (tab == NovelTab.HISTORY && library.progress.isNotEmpty() && library.bookmarks.isNotEmpty()) {
            BrowseTabs(if (showBookmarks) 1 else 0, listOf("最近", "书签"), backdrop,
                modifier = Modifier.widthIn(max = 304.dp).fillMaxWidth().padding(horizontal = 16.dp).sceneArrival(arrival, 2)) { bookmarkTab = it == 1 }
        }
        if (tab == NovelTab.DOWNLOADS) {
            BrowseTabs(downloadFilter, listOf("全部", "未完成", "已下载"), backdrop,
                modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth().padding(horizontal = 16.dp).sceneArrival(arrival, 2)) { downloadFilter = it }
            if (failed.size > 1) MotionTextButton(onClick = { onRetryFailures(failed) }) {
                Text("重试这 ${failed.size} 个失败章节")
            }
            transferNotice?.let { notice ->
                Text(notice, Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        val populated = when (tab) {
            NovelTab.SHELF -> savedBooks.isNotEmpty()
            NovelTab.HISTORY -> if (showBookmarks) bookmarks.isNotEmpty() else recentBooks.isNotEmpty()
            NovelTab.DOWNLOADS -> workKeys.isNotEmpty()
            else -> false
        }
        val collection = Modifier.paneChange(if (tab == NovelTab.HISTORY) bookmarkTab else downloadFilter)
        if (library.readUnavailable || importing || !populated) {
            Box(Modifier.fillMaxSize().then(collection).sceneArrival(arrival, 4), contentAlignment = Alignment.Center) {
                when {
                    library.readUnavailable -> EmptyMessage("小说记录读取失败", "本机保存的记录保留在原处。")
                    importing -> QuietLoading("正在导入轻小说")
                    tab == NovelTab.DOWNLOADS && transfersLoading -> QuietLoading("正在恢复下载队列")
                    term.isNotEmpty() -> EmptyMessage("没有匹配的记录", "换个关键词，或回到原来的列表。",
                        "清除查找") { onQuery(null) }
                    tab == NovelTab.SHELF -> EmptyMessage("书架还没有轻小说", "从发现或搜索加入，也可以导入本地文件。", "导入小说", onImport)
                    tab == NovelTab.HISTORY -> EmptyMessage("还没有阅读记录", "打开一章后，可以在这里继续阅读。")
                    else -> EmptyMessage(if (downloadFilter == 1) "没有未完成的下载" else "还没有离线章节",
                        "在作品目录里选择要下载的章节。")
                }
            }
        } else LazyColumn(
            Modifier.widthIn(max = MangaLayout.ListWidth).fillMaxSize().mangaHazeSource(backdrop)
                .padding(horizontal = 16.dp).then(collection).sceneArrival(arrival, 4),
            state = listState, verticalArrangement = Arrangement.spacedBy(if (tab == NovelTab.DOWNLOADS) 4.dp else 8.dp),
        ) {
            when (tab) {
                NovelTab.SHELF -> items(savedBooks, key = { "s/" + it.key.homeResumeKey() }) { book ->
                    val resume = resumableBooks[book.key]
                    val status = following[book.key].takeIf { book.key in library.following }
                    val tracking = when {
                        status?.checking == true -> "正在检查"
                        status?.problem != null -> status.problem
                        status?.updated == true -> "有更新 · " + book.latest
                        book.key in library.following -> "追更"
                        else -> null
                    }
                    NovelPersonalRow(book, sourceLabel(book.sourceId), onOpen = { onOpenBook(book) },
                        location = resume?.let { "上次读到 · " + novelChapterLocation(it.chapter, it.blockIndex) },
                        status = tracking, statusError = status?.checking != true && status?.problem != null,
                        onOpenLabel = "打开作品目录", hasActions = resume != null) {
                        if (resume != null) MotionButton(onClick = { onResume(resume) },
                            shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                            Icon(Icons.Outlined.AutoStories, null, Modifier.size(16.dp))
                            Text("继续阅读", Modifier.padding(start = 4.dp))
                        }
                    }
                }
                NovelTab.HISTORY -> {
                    if (showBookmarks) {
                        items(bookmarks, key = {
                            "b/" + it.book.key.homeResumeKey() + "/" + it.chapter.id + "/" + it.blockIndex
                        }) { entry ->
                            NovelPersonalRow(entry.book, sourceLabel(entry.book.sourceId),
                                onOpen = { onOpenBookmark(entry) },
                                location = "书签 · " + novelChapterLocation(entry.chapter, entry.blockIndex),
                                onOpenLabel = "打开书签")
                        }
                    } else {
                        items(recentBooks, key = { "h/" + it.book.key.homeResumeKey() }) { entry ->
                            val resumable = entry.book.key in resumableBooks
                            NovelPersonalRow(entry.book, sourceLabel(entry.book.sourceId),
                                onOpen = { if (resumable) onResume(entry) else onOpenBook(entry.book) },
                                location = "上次读到 · " + novelChapterLocation(entry.chapter, entry.blockIndex),
                                onOpenLabel = if (resumable) "继续阅读" else "打开目录", hasActions = true) {
                                if (resumable) MotionTextButton(onClick = { onOpenBook(entry.book) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) { Text("详情") }
                                MotionIconButton(onClick = { onRemoveHistory(entry.book) }, modifier = Modifier.size(48.dp), tooltip = "删除阅读历史") {
                                    Icon(Icons.Outlined.DeleteOutline, "删除阅读历史")
                                }
                            }
                        }
                    }
                }
                NovelTab.DOWNLOADS -> {
                    for (key in workKeys) {
                        val workJobs = jobsByBook[key].orEmpty()
                        val workDownloads = savedByBook[key].orEmpty()
                        val id = "${key.id.length}:" + key.homeResumeKey()
                        val book = workJobs.firstOrNull()?.book ?: workDownloads.first().book
                        item(key = "g/" + id) {
                            val summary = listOfNotNull(
                                "${workJobs.size} 项未完成".takeIf { workJobs.isNotEmpty() },
                                "${workDownloads.size} 章已下载".takeIf { workDownloads.isNotEmpty() },
                            ).joinToString(" · ")
                            NovelPersonalRow(book, sourceLabel(book.sourceId), onOpen = { onOpenBook(book) },
                                status = summary, onOpenLabel = "打开作品目录", modifier = Modifier.padding(top = 8.dp))
                        }
                        items(workJobs, key = { "p/" + id + "/" + it.chapter.id }) { job ->
                            val status = when (job.status) {
                                NovelDownloadStatus.QUEUED -> "排队中"
                                NovelDownloadStatus.DOWNLOADING -> "正在下载"
                                NovelDownloadStatus.PAUSED -> "已暂停"
                                NovelDownloadStatus.FAILED -> job.error ?: "下载失败"
                            }
                            NovelDownloadChapterRow(job.chapter.title, status, onOpen = { onOpenBook(job.book) },
                                onOpenLabel = "打开作品目录", statusError = job.status == NovelDownloadStatus.FAILED) {
                                when (job.status) {
                                    NovelDownloadStatus.FAILED, NovelDownloadStatus.PAUSED ->
                                        MotionTextButton(onClick = { onResumeDownload(job) }) {
                                            Text(if (job.status == NovelDownloadStatus.FAILED) "重试" else "继续")
                                        }
                                    NovelDownloadStatus.QUEUED, NovelDownloadStatus.DOWNLOADING ->
                                        MotionTextButton(onClick = { onPauseDownload(job) }) { Text("暂停") }
                                }
                                if (job.status == NovelDownloadStatus.FAILED) {
                                    MotionIconButton(onClick = { onDismissFailure(job) }, modifier = Modifier.size(48.dp), tooltip = "移除失败记录") {
                                        Icon(Icons.Outlined.DeleteOutline, "移除失败记录")
                                    }
                                } else MotionTextButton(onClick = { onCancelDownload(job) }) { Text("取消") }
                            }
                        }
                        items(workDownloads, key = { "d/" + id + "/" + it.chapter.id }) { entry ->
                            val resume = resumableBooks[key]?.takeIf { it.chapter.id == entry.chapter.id }
                            val status = if (resume == null) "已下载" else "继续阅读 · 章内位置 ${resume.blockIndex + 1L}"
                            NovelDownloadChapterRow(entry.chapter.title, status, onOpen = {
                                if (resume != null) onResume(resume) else onOpenDownload(entry)
                            }, onOpenLabel = if (resume != null) "继续阅读" else "阅读离线章节") {
                                MotionIconButton(onClick = { onRemoveDownload(entry) }, modifier = Modifier.size(48.dp), tooltip = "删除离线章节") {
                                    Icon(Icons.Outlined.DeleteOutline, "删除离线章节")
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
    }
}

/** The durable position indexes document blocks, which can also be illustrations. */
private fun novelChapterLocation(chapter: NovelChapter, blockIndex: Int): String =
    if (blockIndex < 0) chapter.title else chapter.title + " · 章内位置 " + (blockIndex + 1L)

@Composable
private fun NovelPersonalRow(
    book: NovelBook,
    source: String,
    onOpen: () -> Unit,
    location: String? = null,
    status: String? = null,
    statusError: Boolean = false,
    onOpenLabel: String? = null,
    hasActions: Boolean = false,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    NovelPersonalEntry(
        onOpen = onOpen,
        onOpenLabel = onOpenLabel,
        hasActions = hasActions,
        modifier = modifier,
        actions = actions,
    ) { placement ->
        Row(placement, horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            NovelCover(book, Modifier.size(width = 52.dp, height = 74.dp).mangaCoverCard(8.dp, shadowRadius = 5.dp),
                contentScale = ContentScale.Fit, miniature = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val identity = listOf(source, book.author).filter(String::isNotBlank).joinToString(" · ")
                if (identity.isNotBlank()) Text(identity, color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!location.isNullOrBlank()) Text(location, color = colors.onSurface, style = MaterialTheme.typography.bodySmall)
                if (!status.isNullOrBlank()) Text(status, color = if (statusError) colors.error else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun NovelDownloadChapterRow(
    title: String,
    status: String,
    onOpen: () -> Unit,
    onOpenLabel: String,
    statusError: Boolean = false,
    actions: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    NovelPersonalEntry(onOpen, onOpenLabel, hasActions = true,
        modifier = Modifier.padding(start = 12.dp), chapter = true, actions = actions) { placement ->
        Column(placement, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(status, color = if (statusError) colors.error else colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelPersonalEntry(
    onOpen: () -> Unit,
    onOpenLabel: String?,
    hasActions: Boolean,
    modifier: Modifier = Modifier,
    chapter: Boolean = false,
    actions: @Composable () -> Unit,
    information: @Composable (Modifier) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    BoxWithConstraints(modifier.fillMaxWidth().clip(shape)
        .background(if (chapter) colors.surfaceContainerLowest else colors.surfaceContainerLow)
        .padding(horizontal = 8.dp, vertical = 4.dp)) {
        val narrow = maxWidth < 480.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val actionWidth = maxWidth * .42f
        val target = Modifier.heightIn(min = 48.dp).clip(shape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = onOpenLabel, onClick = onOpen)
            .motionPress(interaction, pressedScale = .985f)
            .padding(vertical = 4.dp)
        if (!hasActions) {
            information(target.fillMaxWidth())
        } else if (narrow) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                information(target.fillMaxWidth())
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) { actions() }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                information(target.weight(1f))
                FlowRow(Modifier.widthIn(max = actionWidth), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) { actions() }
            }
        }
    }
}
