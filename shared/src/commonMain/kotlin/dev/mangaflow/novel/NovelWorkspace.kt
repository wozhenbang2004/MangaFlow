package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.reader.NovelReaderPane
import dev.mangaflow.ui.BrowseTabs
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.withCutoutRoutes
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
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
private data class NovelVolumeTurn(val volume: NovelVolume, val direction: Int)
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
    onArtworkVisibility: (Boolean) -> Unit = {},
    onSceneVisibility: (Boolean) -> Unit = {},
    onExitHomeResume: (() -> Unit)? = null,
    onBrowseRoutesVisible: (Boolean) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val saveable = rememberSaveableStateHolder()
    val bookBackdrop = rememberHazeState()
    val library by services.library.state.collectAsState()
    val resumableBooks = remember(services, library) {
        services.homeResumeCheckpoints(library).associateBy { it.book.key }
    }
    val transfers by services.downloads.collectAsState()
    val transfersLoading by services.downloadLoading.collectAsState()
    val transferNotice by services.downloadNotice.collectAsState()
    val followedUpdates by services.following.collectAsState()
    val copyProfile by services.copyAccount.profile.collectAsState()
    val trackingState by tracking.state.collectAsState()
    var tabName by rememberSaveable { mutableStateOf(NovelTab.DISCOVER.name) }
    val tab = NovelTab.entries.firstOrNull { it.name == tabName } ?: NovelTab.DISCOVER
    var query by rememberSaveable { mutableStateOf("") }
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
    val eligibleSources = services.online.filter { source ->
        if (requestQuery.isNotBlank()) source.canSearch else (tab.feed ?: NovelFeed.DISCOVER) in source.feeds
    }.map { it.id }
    val scopeKey = NovelCatalogueKey(tab.feed ?: NovelFeed.DISCOVER, requestQuery,
        eligibleSources.filter { selectedSources.isEmpty() || it in selectedSources })
    val sourceOptions = services.online.map { source ->
        NovelSourceOption(source.id, source.label, if (typedQuery.isNotBlank()) source.canSearch else tab.feed in source.feeds)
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
    var pendingVolumeTurn by remember(readingTarget) { mutableStateOf<NovelVolumeTurn?>(null) }
    val current = selection
    val currentKey = current?.book?.key
    var detailResult by remember(currentKey, detailRetry) { mutableStateOf<Result<NovelDetail>?>(null) }
    val offlineVolumes = remember(library.downloads, currentKey) {
        library.downloads.filter { it.book.key == currentKey }.groupBy { it.volumeId }.map { (id, entries) ->
            NovelVolume(id, "已下载 · " + entries.first().chapter.title, entries.map { it.chapter })
        }
    }
    val usingOffline = detailResult?.getOrNull() == null && offlineVolumes.isNotEmpty()
    val detail = detailResult?.getOrNull() ?: current?.book?.takeIf { usingOffline }?.let { NovelDetail(it, offlineVolumes) }
    val volume = detail?.volumes?.firstOrNull { it.id == volumeId }
    var chapterResult by remember(currentKey, volume?.id, chapterRetry) { mutableStateOf<Result<List<NovelChapter>>?>(null) }
    val chapters = chapterResult?.getOrNull().orEmpty()
    var documentResult by remember(readingTarget, readerRetry) { mutableStateOf<Result<NovelDocument>?>(null) }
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
        val loaded = detailResult?.getOrNull() ?: return@LaunchedEffect
        if (loaded.volumes.none { it.id == volumeId }) {
            val lastVolume = library.progress.firstOrNull { it.book.key == work.key }?.volumeId
            volumeId = loaded.volumes.firstOrNull { it.id == lastVolume }?.id ?: loaded.volumes.firstOrNull()?.id
        }
    }
    LaunchedEffect(usingOffline, currentKey) {
        if (usingOffline && offlineVolumes.none { it.id == volumeId }) volumeId = offlineVolumes.firstOrNull()?.id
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
        if (active) chapterResult = if (usingOffline) Result.success(requested.chapters)
            else novelResult { services.chapters(work, requested) }
    }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val trackingReadingTime = active && readingTarget != null && documentResult?.isSuccess == true &&
        lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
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
        if (active) documentResult = novelResult {
            services.read(requested.book, requested.chapter).also { document ->
                require(!requested.requireExactPosition || requested.position in document.blocks.indices) {
                    "这个章节的正文已变化，无法回到上次阅读的位置。"
                }
            }
        }
    }

    fun open(book: NovelBook, alternatives: List<NovelBook> = emptyList()) {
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
        if (selection?.book?.key != book.key) open(book)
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
            query.isNotEmpty() -> query = ""
            tab != NovelTab.DISCOVER -> tabName = NovelTab.DISCOVER.name
        }
    }

    var consumedBack by remember { mutableIntStateOf(backRequest) }
    LaunchedEffect(backRequest, active) {
        if (active && consumedBack != backRequest) {
            consumedBack = backRequest
            goBack()
        }
    }
    SideEffect {
        if (active) {
            val localSurface = historyConfirmation != null || saveConfirmation != null || problem != null ||
                discussion != null || trackingBook != null || personalSheet != null || sourceSheetOwner != null ||
                reading != null || selection != null || browseBack != null || query.isNotEmpty()
            onBrowseRoutesVisible(!localSurface && !importing)
            onNestedBackChange(localSurface || tab != NovelTab.DISCOVER)
            onFindAvailable(if (reading != null) documentResult?.isSuccess == true else detail != null)
        }
    }
    var consumedSearch by remember { mutableIntStateOf(searchRequest) }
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

    val importPicker = rememberOpenDocumentPicker { uri ->
        if (uri != null && !importing) {
            importing = true
            scope.launch {
                try {
                    val book = services.local.importDocument(uri, "")
                    services.library.setSaved(book, true)
                    tabName = NovelTab.SHELF.name
                    open(book)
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
    val launchAdjacent: (Int) -> Unit = adjacent@ { direction ->
        val target = readingTarget ?: return@adjacent
        if (reading !== target) return@adjacent
        val selectedDetail = detail?.takeIf { it.book.key == target.book.key } ?: return@adjacent
        val sameVolume = chapters.takeIf { volume?.id == target.volumeId }.orEmpty()
        val currentChapterIndex = sameVolume.indexOfFirst { it.id == target.chapter.id }
        if (currentChapterIndex < 0) return@adjacent
        val same = sameVolume.getOrNull(currentChapterIndex + direction)
        if (same != null) {
            pendingVolumeTurn = null
            read(target.book, target.volumeId, same)
        } else {
            val index = selectedDetail.volumes.indexOfFirst { it.id == target.volumeId }
            if (index < 0) return@adjacent
            val nextVolume = selectedDetail.volumes.getOrNull(index + direction) ?: return@adjacent
            pendingVolumeTurn = NovelVolumeTurn(nextVolume, direction)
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
        val result = novelResult { if (usingOffline) turn.volume.chapters else services.chapters(target.book, turn.volume) }
        ensureActive()
        if (reading !== target || pendingVolumeTurn != turn) return@LaunchedEffect
        pendingVolumeTurn = null
        result.onSuccess { neighbors ->
            val chapter = if (turn.direction > 0) neighbors.firstOrNull() else neighbors.lastOrNull()
            if (chapter != null) read(target.book, turn.volume.id, chapter)
            else problem = "这一卷没有可阅读的章节。"
        }.onFailure { problem = it.novelMessage("相邻卷目录加载失败") }
    }

    val requestDownload: (NovelBook, String, NovelChapter) -> Unit = { book, fromVolume, chapter ->
        val key = NovelChapterKey(book.key, chapter.id)
        when (transfers[key]?.status) {
            NovelDownloadStatus.PAUSED, NovelDownloadStatus.FAILED -> services.resumeDownload(key)
            NovelDownloadStatus.QUEUED, NovelDownloadStatus.DOWNLOADING -> Unit
            null -> services.download(book, fromVolume, chapter)
        }
    }

    var browseScene by remember(tab) { mutableStateOf(NovelSceneVisibility.HIDDEN) }
    var detailScene by remember(currentKey) { mutableStateOf(NovelSceneVisibility.HIDDEN) }
    val scene = when {
        platformKind != PlatformKind.ANDROID || readingTarget != null -> NovelSceneVisibility.HIDDEN
        current == null && tab.feed != null -> browseScene
        detail != null -> detailScene
        else -> NovelSceneVisibility.HIDDEN
    }
    val darkSceneVisible = scene != NovelSceneVisibility.HIDDEN
    val darkArtworkVisible = scene == NovelSceneVisibility.UNOBSTRUCTED && active &&
        lifecycleState.isAtLeast(Lifecycle.State.RESUMED) && LocalWindowInfo.current.isWindowFocused &&
        personalSheet == null && discussion == null && trackingBook == null &&
        sourceSheetOwner == null && problem == null && saveConfirmation == null && historyConfirmation == null &&
        !importing
    val reportArtwork by rememberUpdatedState(onArtworkVisibility)
    val reportScene by rememberUpdatedState(onSceneVisibility)
    SideEffect {
        reportArtwork(darkArtworkVisible)
        reportScene(darkSceneVisible)
    }
    DisposableEffect(Unit) {
        onDispose {
            reportArtwork(false)
            reportScene(false)
        }
    }
    // Paint before child insets even when Android snapshots an unfocused window for Recents.
    val artworkBackground = if (darkSceneVisible) Modifier.background(NovelSceneGround) else Modifier
    Box(Modifier.fillMaxSize().then(artworkBackground)) {
        if (readingTarget != null) {
            val target = readingTarget
            val document = documentResult?.getOrNull()
            if (document == null) {
                NovelWorkStatus(target.chapter.title, documentResult?.exceptionOrNull()?.novelMessage("正文加载失败"),
                    onBack = ::goBack, onRetry = { readerRetry++ })
            } else {
                val currentIndex = chapters.indexOfFirst { it.id == target.chapter.id }
                val volumeIndex = detail?.volumes?.indexOfFirst { it.id == target.volumeId } ?: -1
                val previous = currentIndex >= 0 && (currentIndex > 0 || volumeIndex > 0)
                val next = currentIndex >= 0 && (currentIndex + 1 < chapters.size ||
                    volumeIndex >= 0 && volumeIndex + 1 < (detail?.volumes?.size ?: 0))
                val canComplete = remember(trackingState, target.book.key, target.volumeId, target.chapter.id) {
                    tracking.canAutoCompleteChapter(target.book.key, target.volumeId, target.chapter.id)
                }
                key(target.book.key, target.chapter.id) { NovelReaderPane(
                    bookTitle = target.book.title, chapterTitle = target.chapter.title, document = document,
                    sourceId = target.book.sourceId,
                    onChapterRead = if (canComplete) ({ tracking.completeChapter(target.book.key, target.volumeId, target.chapter.id) }) else null,
                    position = target.position,
                    onPosition = { services.saveProgress(target.book, target.volumeId, target.chapter, it) },
                    onBack = ::goBack, onDirectory = { reading = null },
                    onPrevious = if (previous) ({ launchAdjacent(-1) }) else null,
                    onNext = if (next) ({ launchAdjacent(1) }) else null,
                    loadingChapterDirection = volumeTurn?.direction ?: 0,
                    onDownload = { requestDownload(target.book, target.volumeId, target.chapter) },
                    canDownload = target.book.sourceId != services.local.id &&
                        library.downloads.none { it.book.key == target.book.key && it.chapter.id == target.chapter.id } &&
                        transfers[NovelChapterKey(target.book.key, target.chapter.id)]?.isActive != true,
                    bookmarkedPositions = library.bookmarks.filter {
                        it.book.key == target.book.key && it.chapter.id == target.chapter.id
                    }.mapTo(mutableSetOf()) { it.blockIndex },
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
                val workTransfers = transfers.filterKeys { it.book == detail.book.key }
                val offline = library.downloads.filter { it.book.key == detail.book.key }.mapTo(mutableSetOf()) { it.chapter.id }
                val local = detail.book.sourceId == services.local.id
                NovelDetailPane(
                    detail = detail, sourceCount = current.alternatives.size, openVolume = volumeId, chapters = chapters,
                    chapterLoading = volume != null && chapterResult == null,
                    chapterError = chapterResult?.exceptionOrNull()?.novelMessage("目录加载失败"),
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
                    onSceneVisibility = { detailScene = it },
                    sourceLabel = services::label,
                    onRetryVolume = { chapterRetry++ },
                    downloadErrors = workTransfers.mapNotNull { (key, job) ->
                        (job.error ?: "下载已暂停".takeIf { job.status == NovelDownloadStatus.PAUSED })?.let { key.chapterId to it }
                    }.toMap(),
                    onDownloadVolume = if (local) null else ({ requested ->
                        volumeId?.let { id -> services.downloadVolume(detail.book, id, requested) }
                    }),
                )
            }
        } else if (tab.feed != null) {
            saveable.SaveableStateProvider("browse/" + tab.name) {
                NovelBrowsePane(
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
                    resultQuery = catalogue.query, onOpen = { book, alternatives -> open(book, alternatives) },
                    onRetry = { id -> scope.launch { catalogue.retry(id) } },
                    onLoadMore = { scope.launch { catalogue.more() } },
                    onRefresh = { scope.launch { catalogue.refresh() } },
                    onNavigation = navigation, searchRequest = pendingBrowseSearch,
                    onSearchRequestHandled = { request -> if (pendingBrowseSearch == request) pendingBrowseSearch = 0 },
                    onBrowseBackChange = { browseBack = it }, active = active,
                    onSceneVisibility = { browseScene = it },
                )
            }
        } else saveable.SaveableStateProvider("personal/" + tab.name) {
            NovelPersonalPane(
                tab = tab, onTab = selectTab, navigation = navigation, library = library, downloads = transfers,
                resumableBooks = resumableBooks,
                transfersLoading = transfersLoading, transferNotice = transferNotice,
                onOpenTools = { personalSheet = NovelPersonalSheet.TOOLS },
                sourceLabel = services::label, onImport = {
                    importPicker.launch(arrayOf("application/epub+zip", "text/plain", "application/octet-stream", "*/*"))
                },
                importing = importing, onOpenBook = { open(it) },
                following = followedUpdates, onCheckFollowing = services::refreshFollowing,
                onOpenBookmark = { read(it.book, it.volumeId, it.chapter, it.blockIndex, requireExactPosition = true) },
                onResume = { resumeBook(it.book.key) },
                onOpenDownload = { read(it.book, it.volumeId, it.chapter) },
                onRemoveDownload = { saveConfirmation = it },
                onRemoveHistory = { historyConfirmation = it },
                onResumeDownload = { services.resumeDownload(NovelChapterKey(it.book.key, it.chapter.id)) },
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
            onSource = { open(it, current.alternatives) },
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
            onOpen = { personalSheet = null; bookOriginSheet = NovelPersonalSheet.COPY_CLOUD; open(it) }, onDismiss = ::goBack)
        NovelPersonalSheet.WENKU_SHELF -> NovelWenkuShelfSheet(services.websiteAccounts,
            onOpen = { personalSheet = null; bookOriginSheet = NovelPersonalSheet.WENKU_SHELF; open(it) }, onDismiss = ::goBack)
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

    problem?.let { message ->
        AlertDialog(onDismissRequest = { problem = null }, title = { Text("轻小说") },
            text = { Text(message) }, confirmButton = { TextButton(onClick = { problem = null }) { Text("知道了") } })
    }
    saveConfirmation?.let { item ->
        NovelRemovalDialog("删除离线章节", item.chapter.title, onDismiss = { saveConfirmation = null }) {
            saveConfirmation = null
            runWork("无法删除离线章节") { services.library.removeDownload(item.book.key, item.chapter.id) }
        }
    }
    historyConfirmation?.let { item ->
        NovelRemovalDialog("删除阅读历史", item.title, onDismiss = { historyConfirmation = null }) {
            historyConfirmation = null
            runWork("无法删除阅读历史") { services.library.removeProgress(item.key) }
        }
    }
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
            else EmptyMessage("轻小说暂时无法打开", error, "重试", onRetry)
        }
    }
}

@Composable
private fun NovelRemovalDialog(title: String, item: String, onDismiss: () -> Unit, onRemove: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(item) },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = { TextButton(onClick = onRemove) { Text("删除") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelPersonalPane(
    tab: NovelTab,
    onTab: (NovelTab) -> Unit,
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
    onPauseDownload: (NovelDownloadJob) -> Unit,
    onDismissFailure: (NovelDownloadJob) -> Unit,
    onCancelDownload: (NovelDownloadJob) -> Unit,
) {
    var downloadFilter by rememberSaveable { mutableIntStateOf(0) }
    var bookmarkTab by rememberSaveable { mutableStateOf(false) }
    val showBookmarks = tab == NovelTab.HISTORY && library.bookmarks.isNotEmpty() &&
        (bookmarkTab || library.progress.isEmpty())
    val gridState = if (tab == NovelTab.HISTORY) {
        val historyGrid = rememberLazyGridState()
        val bookmarkGrid = rememberLazyGridState()
        if (showBookmarks) bookmarkGrid else historyGrid
    } else rememberLazyGridState()
    val backdrop = rememberHazeState()
    val filterLabels = listOf("全部", "未完成", "已下载")
    val pendingDownloads = downloads.takeUnless { downloadFilter == 2 }.orEmpty()
    val savedDownloads = library.downloads.takeUnless { downloadFilter == 1 }.orEmpty()
    val shelfKeys = remember(library.saved) { library.saved.mapTo(mutableSetOf()) { it.key } }
    val latestReading = remember(tab, library.progress, shelfKeys, resumableBooks, showBookmarks) {
        library.progress.firstOrNull {
            !showBookmarks && it.book.key in resumableBooks && (tab == NovelTab.HISTORY || tab == NovelTab.SHELF && it.book.key in shelfKeys)
        }
    }
    val featuredBookmark = library.bookmarks.firstOrNull().takeIf { showBookmarks }
    val featuredBook = latestReading?.book ?: featuredBookmark?.book ?: library.saved.firstOrNull().takeIf { tab == NovelTab.SHELF }
    BoxWithConstraints(Modifier.fillMaxSize()
        .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).withCutoutRoutes())) {
        val width = maxWidth
        val height = maxHeight
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val landscape = isNovelLandscapeWorkspace(width, height, scale)
        val compact = isCompactNovelLandscape(width, height)
        val usesSideFilter = landscape && tab == NovelTab.DOWNLOADS
        val filterWidth = maxOf(100.dp, 84.dp * scale.coerceAtMost(1.5f))
        val showFeaturedBook = featuredBook != null && landscape && !library.readUnavailable && !importing &&
            width >= 960.dp + 130.dp * (scale - 1f) && height >= 414.dp + 40.dp * (scale - 1f)
        val featureWidth = (width * .34f).coerceAtMost(470.dp)
        val laneWidth = when {
            usesSideFilter -> width - filterWidth - 20.dp
            showFeaturedBook -> width - featureWidth
            else -> width
        }
        val shelfTiles = landscape && tab == NovelTab.SHELF && height >= 202.dp + 32.dp * (scale - 1f)
        val coverHeight = (height * .47f).coerceIn(90.dp, if (compact) 166.dp else 206.dp)
        val columns = when {
            shelfTiles -> MangaLayout.columns(laneWidth, 8, 110.dp + 44.dp * (scale - 1f), 12.dp, 12.dp)
            landscape -> MangaLayout.columns(laneWidth, 3,
                if (tab == NovelTab.DOWNLOADS) 274.dp * scale else 242.dp * scale, 12.dp, 12.dp)
            else -> 1
        }
        val actions: (@Composable () -> Unit)? = if (tab == NovelTab.SHELF) ({
            val glyph = if (compact) 16.dp else 24.dp
            val tint = if (compact) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current
            MotionIconButton(onClick = onImport, enabled = !importing, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.FileOpen, "导入 EPUB 或 TXT", Modifier.size(glyph), tint = tint)
            }
            if (library.following.isNotEmpty()) MotionIconButton(onClick = onCheckFollowing, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.Refresh, "检查追更", Modifier.size(glyph), tint = tint)
            }
            MotionIconButton(onClick = onOpenTools, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.MoreVert, "轻小说书架工具", Modifier.size(glyph), tint = tint)
            }
        }) else if (tab == NovelTab.HISTORY && library.progress.isNotEmpty() && library.bookmarks.isNotEmpty()) ({
            BrowseTabs(if (showBookmarks) 1 else 0, listOf("最近", "书签"), backdrop,
                modifier = Modifier.width((114.dp + 42.dp * (scale - 1f)).coerceAtMost(width * .46f)), quiet = true) {
                bookmarkTab = it == 1
            }
        }) else null
        val populated = when (tab) {
            NovelTab.SHELF -> library.saved.isNotEmpty()
            NovelTab.HISTORY -> library.progress.isNotEmpty() || library.bookmarks.isNotEmpty()
            NovelTab.DOWNLOADS -> savedDownloads.isNotEmpty() || pendingDownloads.isNotEmpty()
            else -> false
        }
        val catalogue: @Composable (Modifier) -> Unit = { area ->
            if (library.readUnavailable || importing || !populated) {
                Box(area.fillMaxSize(), contentAlignment = Alignment.Center) {
                    when {
                        library.readUnavailable -> EmptyMessage("小说记录读取失败", "本机保存的记录保留在原处。")
                        importing -> QuietLoading("正在导入轻小说")
                        tab == NovelTab.DOWNLOADS && transfersLoading -> QuietLoading("正在恢复下载队列")
                        tab == NovelTab.SHELF -> EmptyMessage("书架还没有轻小说", "从发现或搜索加入，也可以导入本地文件。",
                            "导入小说".takeUnless { landscape }, onImport)
                        tab == NovelTab.HISTORY -> EmptyMessage("还没有阅读记录", "打开一章后，可以在这里继续阅读。")
                        else -> EmptyMessage(if (downloadFilter == 1) "没有未完成的下载" else "还没有离线章节",
                            "在作品目录里选择要下载的章节。")
                    }
                }
            } else LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = area.widthIn(max = if (landscape) MangaLayout.DesktopWorkspaceWidth else MangaLayout.ListWidth)
                    .fillMaxSize().padding(horizontal = if (landscape) 12.dp else 16.dp),
                state = gridState, verticalArrangement = Arrangement.spacedBy(if (shelfTiles) 12.dp else 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    NovelTab.SHELF -> items(library.saved, key = { "s/" + it.sourceId + "/" + it.id }) { book ->
                        val resume = resumableBooks[book.key]
                        val status = following[book.key].takeIf { book.key in library.following }
                        val tracking = when {
                            status?.checking == true -> "正在检查"
                            status?.problem != null -> status.problem
                            status?.updated == true -> "有更新 · " + book.latest
                            book.key in library.following -> "追更"
                            else -> null
                        }
                        val progress = resume?.let { it.chapter.title + " · 第 " + (it.blockIndex + 1L) + " 段" }
                        val subtitle = listOfNotNull(progress, tracking).joinToString(" · ").ifBlank { book.author }
                        val openBookAction: () -> Unit = { if (resume != null) onResume(resume) else onOpenBook(book) }
                        val label = if (resume != null) "继续阅读" else "打开目录"
                        val directory: (() -> Unit)? = if (resume != null) ({ onOpenBook(book) }) else null
                        if (shelfTiles) NovelShelfTile(book, subtitle, sourceLabel(book.sourceId), coverHeight,
                            label, openBookAction, directory)
                        else if (landscape) NovelPersonalRow(book, subtitle, sourceLabel(book.sourceId), compact,
                            onOpen = openBookAction, onOpenLabel = label) {
                            if (directory != null) NovelShelfDirectoryAction(directory)
                        }
                        else NovelPersonalRow(book, subtitle, sourceLabel(book.sourceId), compact, onOpen = { onOpenBook(book) }) {
                            if (resume != null) MotionTextButton(onClick = { onResume(resume) }) { Text("继续阅读") }
                        }
                    }
                    NovelTab.HISTORY -> {
                        if (!showBookmarks) items(library.progress, key = { "h/" + it.book.sourceId + "/" + it.book.id }) { entry ->
                            val resumable = entry.book.key in resumableBooks
                            val position = if (entry.blockIndex >= 0) " · 第 " + (entry.blockIndex + 1L) + " 段" else ""
                            NovelPersonalRow(entry.book, entry.chapter.title + position, sourceLabel(entry.book.sourceId), compact,
                                onOpen = { if (resumable) onResume(entry) else onOpenBook(entry.book) },
                                onOpenLabel = if (resumable) "继续阅读" else "打开目录") {
                                MotionIconButton(onClick = { onRemoveHistory(entry.book) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Outlined.DeleteOutline, "删除历史", Modifier.size(if (compact) 16.dp else 24.dp),
                                        tint = if (compact) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current)
                                }
                            }
                        }
                        if (showBookmarks) items(library.bookmarks, key = {
                            "b/" + it.book.sourceId + "/" + it.book.id + "/" + it.chapter.id + "/" + it.blockIndex
                        }) { entry ->
                            NovelPersonalRow(entry.book, entry.chapter.title + " · 第 " + (entry.blockIndex + 1) + " 段",
                                sourceLabel(entry.book.sourceId), compact, onOpen = { onOpenBookmark(entry) }, onOpenLabel = "打开书签") { }
                        }
                    }
                    NovelTab.DOWNLOADS -> {
                        val workKeys = (pendingDownloads.values.map { it.book.key } + savedDownloads.map { it.book.key }).distinct()
                        for (key in workKeys) {
                            val workJobs = pendingDownloads.values.filter { it.book.key == key }
                            val workDownloads = savedDownloads.filter { it.book.key == key }
                            items(workJobs, key = { "p/" + it.book.sourceId + "/" + it.book.id + "/" + it.chapter.id }) { job ->
                                val status = when (job.status) {
                                    NovelDownloadStatus.QUEUED -> "排队中"
                                    NovelDownloadStatus.DOWNLOADING -> "正在下载"
                                    NovelDownloadStatus.PAUSED -> "已暂停"
                                    NovelDownloadStatus.FAILED -> job.error ?: "下载失败"
                                }
                                NovelPersonalRow(job.book, job.chapter.title + " · " + status,
                                    sourceLabel(job.book.sourceId), compact, onOpen = { onOpenBook(job.book) }) {
                                    when (job.status) {
                                        NovelDownloadStatus.FAILED, NovelDownloadStatus.PAUSED ->
                                            MotionTextButton(onClick = { onResumeDownload(job) }) {
                                                Text(if (job.status == NovelDownloadStatus.FAILED) "重试" else "继续")
                                            }
                                        NovelDownloadStatus.QUEUED, NovelDownloadStatus.DOWNLOADING ->
                                            MotionTextButton(onClick = { onPauseDownload(job) }) { Text("暂停") }
                                    }
                                    if (job.status == NovelDownloadStatus.FAILED) {
                                        MotionIconButton(onClick = { onDismissFailure(job) }, modifier = Modifier.size(48.dp)) {
                                            Icon(Icons.Outlined.DeleteOutline, "移除失败记录",
                                                Modifier.size(if (compact) 16.dp else 24.dp),
                                                tint = if (compact) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current)
                                        }
                                    } else MotionTextButton(onClick = { onCancelDownload(job) }) { Text("取消") }
                                }
                            }
                            items(workDownloads, key = { "d/" + it.book.sourceId + "/" + it.book.id + "/" + it.chapter.id }) { entry ->
                                NovelPersonalRow(entry.book, entry.chapter.title + " · 已下载",
                                    sourceLabel(entry.book.sourceId), compact, onOpen = { onOpenDownload(entry) }) {
                                    MotionIconButton(onClick = { onRemoveDownload(entry) }, modifier = Modifier.size(48.dp)) {
                                        Icon(Icons.Outlined.DeleteOutline, "删除离线章节",
                                            Modifier.size(if (compact) 16.dp else 24.dp),
                                            tint = if (compact) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current)
                                    }
                                }
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
        Column(Modifier.fillMaxSize().mangaHazeSource(backdrop),
            horizontalAlignment = Alignment.CenterHorizontally) {
            NovelWorkspaceHeader(tab, onTab, navigation,
                modifier = Modifier.padding(horizontal = if (compact) 8.dp else 0.dp), actions = actions,
                backdrop = backdrop, compactLandscape = compact, horizontalWorkspace = landscape)
            if (usesSideFilter) Row(Modifier.weight(1f).fillMaxWidth().padding(start = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.width(filterWidth).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    filterLabels.forEachIndexed { index, label ->
                        MotionTextButton(onClick = { downloadFilter = index },
                            modifier = Modifier.fillMaxWidth().semantics { selected = downloadFilter == index }) {
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (downloadFilter == index) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    transferNotice?.let { Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall) }
                }
                catalogue(Modifier.weight(1f))
            } else if (showFeaturedBook && featuredBook != null) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    NovelLandscapeSceneTheme(true) {
                        val label = when {
                            latestReading != null -> "继续阅读"
                            featuredBookmark != null -> "打开书签"
                            else -> "查看详情"
                        }
                        val note = latestReading?.let { it.chapter.title + " · 第 " + (it.blockIndex + 1L) + " 段" }
                            ?: featuredBookmark?.let { it.chapter.title + " · 第 " + (it.blockIndex + 1L) + " 段" }
                        NovelWorkPreview(featuredBook, sourceLabel(featuredBook.sourceId), compact,
                            Modifier.width(featureWidth).fillMaxHeight(), actionLabel = label, progressLabel = note) {
                            when {
                                latestReading != null -> onResume(latestReading)
                                featuredBookmark != null -> onOpenBookmark(featuredBookmark)
                                else -> onOpenBook(featuredBook)
                            }
                        }
                    }
                    catalogue(Modifier.weight(1f).semantics { paneTitle = tab.label })
                }
            } else {
                if (tab == NovelTab.DOWNLOADS) {
                    BrowseTabs(downloadFilter, filterLabels, backdrop,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { downloadFilter = it }
                    transferNotice?.let { notice ->
                        Text(notice, Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                catalogue(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun NovelShelfTile(book: NovelBook, progress: String, source: String, coverHeight: Dp,
    actionLabel: String, onOpen: () -> Unit, onDirectory: (() -> Unit)?) {
    val interaction = remember(book.key) { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().clickable(interactionSource = interaction, indication = null,
        role = Role.Button, onClickLabel = actionLabel, onClick = onOpen).motionPress(interaction, pressedScale = .98f),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(coverHeight), contentAlignment = Alignment.Center) {
            val bookWidth = minOf(maxWidth, coverHeight * .72f)
            NovelCover(book, Modifier.size(bookWidth, coverHeight).mangaCoverCard(4.dp, shadowRadius = 3.dp),
                contentScale = ContentScale.Fit)
            if (onDirectory != null) NovelShelfDirectoryAction(onDirectory, Modifier.align(Alignment.BottomEnd), overCover = true)
        }
        Text(book.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ChapterSourceLogo(book.sourceId, source, Modifier.size(15.dp), muted = true)
            Text(progress, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NovelShelfDirectoryAction(onClick: () -> Unit, modifier: Modifier = Modifier, overCover: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    MotionIconButton(onClick, modifier = modifier.size(48.dp), tooltip = "打开目录") {
        val plate = if (overCover) Modifier.background(colors.surfaceContainerHigh, CircleShape).padding(5.dp) else Modifier
        Icon(Icons.AutoMirrored.Outlined.MenuBook, "打开目录", plate.size(18.dp), tint = colors.onSurface)
    }
}

@Composable
private fun NovelPersonalRow(book: NovelBook, subtitle: String, source: String, compact: Boolean, onOpen: () -> Unit,
                             onOpenLabel: String? = null, actions: @Composable () -> Unit) {
    val interaction = remember(book.key) { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 48.dp)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = onOpenLabel, onClick = onOpen)
            .motionPress(interaction, pressedScale = .985f)
            .padding(vertical = if (compact) 3.dp else 6.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
            NovelCover(book, Modifier.size(width = if (compact) 35.dp else 44.dp, height = if (compact) 51.dp else 62.dp)
                .mangaCoverCard(6.dp, shadowRadius = 4.dp),
                contentScale = ContentScale.Fit)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold.takeIf { compact })
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChapterSourceLogo(book.sourceId, source, if (compact) Modifier.size(12.dp) else Modifier, muted = compact)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) { actions() }
    }
}
