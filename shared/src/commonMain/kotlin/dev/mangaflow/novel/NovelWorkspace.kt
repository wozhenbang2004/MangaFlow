package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.account.CopySessionAccess
import dev.mangaflow.anime.cloud.DriveBook
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.contentCachePreferences
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.reader.NovelReaderPane
import dev.mangaflow.reader.NovelTextRuler
import dev.mangaflow.ui.ActionPrompt
import dev.mangaflow.ui.ActionPromptDialog
import dev.mangaflow.ui.DriveBookPicker
import dev.mangaflow.ui.storageBytes
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.MangaSnackbarHost
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.onlineNovelSources
import dev.mangaflow.ui.TodayKind
import dev.mangaflow.ui.rememberPersonalPicksEnabled
import dev.mangaflow.ui.platform.showPlatformMessage
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.ui.searchKeyboardVisible
import dev.mangaflow.ui.motion.MotionBackHandler
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.platform.rememberMultipleDocumentPicker
import dev.mangaflow.ui.platform.rememberOpenDocumentPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private data class NovelSelection(
    val book: NovelBook, val alternatives: List<NovelBook>, val versions: Map<String, NovelSourceVersion>,
    val landing: NovelEditionLanding? = null,
    val notice: NovelNotice? = null,
)
private enum class NovelReaderOrigin { LIST, DIRECTORY, HOME, OFFLINE }
private class NovelOpenedChapter(
    val ruler: NovelTextRuler, val position: Int, val offset: Int,
    val session: NovelReadingSession, val allowEntrySave: Boolean, val warning: String? = null,
) {
    val document get() = ruler.document
}
private class NovelEntry(
    val position: Int? = null, val checkpoint: NovelCheckpoint? = null,
    val observed: NovelReadingBaseline? = null, val restart: Boolean = false,
    val allowEntrySave: Boolean = true,
)
private class NovelGrantedRead(val visit: Any, val account: Long, val number: Int) {
    var started = false
}
private class NovelReadingTarget(
    val book: NovelBook,
    val volumeId: String,
    val chapter: NovelChapter,
    val entry: NovelEntry,
    val origin: NovelReaderOrigin,
    val opened: NovelOpenedChapter? = null,
    val archive: NovelDownload? = null,
    listen: Boolean = false,
    val reconnect: NovelGrantedRead? = null,
) {
    private var startPending = listen
    fun takeListeningIntent(): Boolean {
        val once = startPending
        startPending = false
        return once
    }
}
private class NovelChapterTurn(
    val directory: NovelReadingDirectory, val direction: Int, val listen: Boolean,
    val displayed: NovelCheckpoint?, val known: Boolean,
    val retryDirectory: NovelTurnDirectory? = null,
    val retryChapter: NovelChapter? = null,
    val choice: NovelChapterChoice? = null,
) {
    var review by mutableStateOf<NovelResumeReview?>(null)
    var landing: NovelTurnLanding? = null
}
private class NovelTurnFailure(
    val retry: NovelChapterTurn, val error: String, val network: Boolean, val retryAt: Long?,
    val checkAccount: Boolean,
)
private class NovelTurnLanding(val next: NovelReadingTarget, val fetched: NovelTurnDirectory?)
private class NovelTurnDirectory(
    val volumeId: String, val chapters: List<NovelChapter>, val receivedAt: Long = monotonicTimeMillis(),
)
// A workspace retains a few successful catalogues, never documents or failed requests.
// Native locators and access flags belong to the exact route, account and volume snapshot.
private class NovelDirectoryVisit(val seed: NovelBook, val route: String?, val account: String?) {
    var detail: NovelDetail? = null
    var loadedAt: Long? = null
    val volumes = linkedMapOf<String, NovelVolumeVisit>()

    fun publish(volume: NovelVolume, chapters: List<NovelChapter>, receivedAt: Long) {
        volumes.remove(volume.id)
        if (chapters.isEmpty()) return
        volumes[volume.id] = NovelVolumeVisit(volume, chapters, receivedAt)
        if (volumes.size > 5) volumes.remove(volumes.keys.first())
    }
}
private class NovelVolumeVisit(val volume: NovelVolume, val chapters: List<NovelChapter>, val loadedAt: Long)
private class NovelReadingDirectory(
    val volumes: List<NovelVolume>, val volumeIndex: Int,
    val chapters: List<NovelChapter>, val chapterIndex: Int, val offline: Boolean,
    val archive: Map<NovelReadingLocation, NovelDownload> = emptyMap(),
) {
    fun neighbour(direction: Int): NovelVolume? =
        volumes.getOrNull(if (chapterIndex + direction in chapters.indices) volumeIndex else volumeIndex + direction)

    fun adjacent(direction: Int): NovelChapter? = chapters.getOrNull(chapterIndex + direction)
        ?: neighbour(direction)?.chapters?.let { if (direction > 0) it.firstOrNull() else it.lastOrNull() }

    // An offline list can have gaps or be ordered only by completion time.
    // It does not establish the next narrated chapter without source ordinals.
    fun continuous(target: NovelReadingTarget, direction: Int): Boolean {
        if (!offline) return true
        val neighbour = chapters.getOrNull(chapterIndex + direction) ?: return false
        fun order(row: NovelChapter) = archive[NovelReadingLocation(target.book.key, target.volumeId, row.id)]?.order
        val from = order(target.chapter) ?: return false
        val to = order(neighbour) ?: return false
        return from.volume == to.volume && to.chapter - from.chapter == direction
    }
}

internal const val NOVEL_ARCHIVE_CONFLICT = "请在下载页核对同号章节"

private class NovelAdjacentRecord(val point: NovelCheckpoint?, val downloaded: Boolean)

/** Read the neighbouring cursor off Main without collecting the whole pending history in the reader. */
@Composable
private fun chapterAction(
    services: NovelServices, target: NovelReadingTarget, directory: NovelReadingDirectory?, direction: Int,
    launch: (NovelChapterTurn) -> Boolean,
): NovelAdjacentChapter? {
    val volume = directory?.neighbour(direction) ?: return null
    val chapter = directory.adjacent(direction)
    val across = target.volumeId != volume.id
    val heading = chapter?.title?.takeIf { it.isNotBlank() } ?: when {
        !across -> if (direction > 0) "下一章" else "上一章"
        direction > 0 -> "下一卷首章"
        else -> "上一卷末章"
    }
    val record = if (chapter == null) null else key(directory, direction) {
        val location = remember(target, chapter, volume.id) {
            NovelReadingLocation(target.book.key, volume.id, chapter.id)
        }
        val info by produceState<NovelAdjacentRecord?>(null, services, location) {
            withContext(Dispatchers.Default) {
                var files: List<NovelDownload>? = null
                var downloaded = false
                services.library.state.collect { state ->
                    val point = services.currentBaseline(location).chapter
                    val previous = this@produceState.value
                    if (files !== state.downloads) {
                        files = state.downloads
                        downloaded = state.downloads.any {
                            it.chapter.id == location.chapterId && it.volumeId == location.volumeId &&
                                it.book.sameReadingEdition(target.book) && it.chapter.locator == chapter.locator
                        }
                    }
                    if (previous == null || previous.point != point || previous.downloaded != downloaded)
                        this@produceState.value = NovelAdjacentRecord(point, downloaded)
                }
            }
        }
        info
    }
    val point = record?.point
    val denied = chapter?.locked == true && record?.downloaded == false
    val continuous = directory.continuous(target, direction)
    val detail = listOfNotNull(
        volume.title.takeIf { across && it.isNotBlank() },
        when {
            chapter?.ambiguous == true -> "章节标识重复"
            denied -> "需授权"
            !continuous -> "已下载 · 可能不连续"
            directory.offline -> "离线目录"
            record?.downloaded == true -> "已下载"
            else -> null
        },
        when {
            point == null -> null
            !point.book.sameReadingEdition(target.book) -> "正文版本已变化"
            point.chapter.locator != chapter?.locator -> "正文地址已变化"
            else -> "续读 " + point.paragraphPosition()
        },
    ).joinToString(" · ")
    val canListen = continuous && chapter?.ambiguous != true && (chapter?.locked != true || record?.downloaded == true) &&
        (point == null || point.book.sameReadingEdition(target.book) && point.chapter.locator == chapter?.locator)
    return NovelAdjacentChapter(heading, detail, canListen) { listen ->
        launch(NovelChapterTurn(directory, direction, listen, point, record != null))
    }
}
private data class NovelCatalogueKey(val feed: NovelFeed, val query: String)
internal val NovelSourceFilterSaver = Saver<Set<String>, ArrayList<String>>(
    save = { ArrayList(it) }, restore = { it.toSet() },
)

@Composable
private fun rememberNovelSourceFilter(): MutableState<Set<String>> =
    rememberSaveable(stateSaver = NovelSourceFilterSaver) { mutableStateOf(emptySet<String>()) }

private enum class NovelPersonalSheet(val parent: NovelPersonalSheet? = null) {
    TOOLS, SOURCES(TOOLS), COPY_CLOUD(TOOLS), WENKU_SHELF(SOURCES), STATISTICS(TOOLS),
    BROWSE_ACCOUNT, BROWSE_WENKU(BROWSE_ACCOUNT), WORK_ACCOUNT,
}

private class NovelImportChoice(val expectedId: String?, val drive: Boolean)

/** Preserve the source boundary even when two providers use the same ID or an ID contains punctuation. */
internal fun NovelBookKey.homeResumeKey(): String = "${sourceId.length}:$sourceId$id"

/** Decode once instead of constructing a key string for every shelf/history row.
 * Only the existing canonical representation may select a locally known book. */
private fun String.homeNovelOwner(): NovelBookKey? {
    val separator = indexOf(':')
    if (separator !in 1..10) return null
    val width = substring(0, separator).toIntOrNull() ?: return null
    val first = separator + 1
    if (width <= 0 || width >= length - first) return null
    val key = NovelBookKey(substring(first, first + width), substring(first + width))
    return key.takeIf { it.homeResumeKey() == this }
}

internal fun NovelServices.canOpenOnlineBook(book: NovelBook): Boolean =
    book.title.isNotBlank() && book.sourceId in onlineNovelSources &&
        online.any { it.id == book.sourceId && it.canSearch } && when (book.sourceId) {
            "copy" -> isCopyNovelSegment(book.id)
            "lightnovel" -> isLightNovelId(book.id)
            "sfacg", "linovel" -> isPublicNovelId(book.id)
            else -> false
        }

internal fun NovelServices.homeResumeCheckpoints(snapshot: NovelLibraryState): List<NovelCheckpoint> =
    readableCheckpoints(snapshot, snapshot.progress)

private fun NovelServices.readableCheckpoints(
    snapshot: NovelLibraryState, records: List<NovelCheckpoint>,
    checkActive: () -> Unit = {},
): List<NovelCheckpoint> {
    if (snapshot.readUnavailable || records.isEmpty()) return emptyList()
    val sources = (online + local).mapTo(mutableSetOf(), NovelSource::id)
    fun needsFile(point: NovelCheckpoint) = point.chapter.locked || point.book.sourceId !in sources
    // Index only the requested locked/missing editions. One locked chapter in
    // a long history shouldn't allocate a map entry for every downloaded file.
    val offline by lazy {
        val needed = records.filter(::needsFile).associateBy { it.location }
        buildMap<NovelReadingLocation, NovelDownload> {
            for ((index, file) in snapshot.downloads.withIndex()) {
                if (index % 128 == 0) checkActive()
                val point = needed[file.location] ?: continue
                if (file.matches(point)) put(point.location, file)
                if (size == needed.size) break
            }
        }
    }
    return records.filterIndexed { index, point ->
        if (index % 128 == 0) checkActive()
        point.book.sourceId.isNotBlank() && point.book.id.isNotBlank() && point.volumeId.isNotBlank() &&
            point.chapter.id.isNotBlank() && point.blockIndex >= 0 &&
            (!needsFile(point) || if (records.size > 1) offline[point.location]?.matches(point) == true
                else snapshot.downloads.any { it.matches(point) })
    }
}

/** Only records that depend on a downloaded copy observe archive changes.
 * Keep a settled index during unrelated download and catalogue updates. */
@Composable
private fun NovelServices.rememberReadableIndex(
    snapshot: NovelLibraryState, records: List<NovelCheckpoint>,
): Map<NovelBookKey, NovelCheckpoint>? {
    if (snapshot.readUnavailable || records.isEmpty()) return emptyMap()
    val sources = remember(this) { (online + local).mapTo(mutableSetOf(), NovelSource::id) }
    val needsFiles = rememberNovelProjection(records.size, sources, records) {
        records.any { it.chapter.locked || it.book.sourceId !in sources }
    } ?: return null
    val files = snapshot.downloads.takeIf { needsFiles }
    return rememberNovelProjection(records.size + files.orEmpty().size, this, records, files, snapshot.restoreEpoch) { worker ->
        readableCheckpoints(snapshot, records) { worker?.ensureActive() }.associateBy { it.book.key }
    }
}

/** Desktop history buttons go through the workspace, outside the platform BackHandler chain. */
@Composable
internal fun NovelBookBackEffect(
    enabled: Boolean,
    onBackChange: ((() -> Unit)?) -> Unit,
    dismiss: () -> Unit,
) {
    val report by rememberUpdatedState(onBackChange)
    val close by rememberUpdatedState(dismiss)
    DisposableEffect(enabled) {
        if (enabled) report { close() }
        onDispose { if (enabled) report(null) }
    }
}

@Composable
private fun NovelWorkspaceBody(coversAttached: Boolean, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    CompositionLocalProvider(LocalNovelCoversAttached provides coversAttached) {
        Box(modifier, content = content)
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
    resumeFromHome: Boolean = true,
    homeOnlineBook: NovelBook? = null,
    homeOnlineEditions: List<NovelBook> = emptyList(),
    homeResumePosition: NovelCheckpoint? = null,
    onHomeOpenRejected: () -> Unit = {},
    homeAgendaEventKey: String? = null,
) {
    val scope = rememberCoroutineScope()
    val saveable = rememberSaveableStateHolder()
    val searchHistory = rememberNovelSearchHistory()
    val bookBackdrop = rememberHazeState()
    val library by services.library.state.collectAsState()
    // Capture the displayed generation, including for callbacks which outlive composition.
    // A restore retires book visits and pending edits but leaves discovery and downloads intact.
    val restoreEpoch = library.restoreEpoch
    var libraryReady by remember(services) { mutableStateOf(services.library.isLoaded) }
    LaunchedEffect(services) {
        services.library.awaitLoaded()
        libraryReady = true
    }
    val copyProfile by services.copyAccount.profile.collectAsState()
    val copyAccess by services.copyAccount.access.collectAsState()
    val copyVersion = services.copyAccount.sessionVersion
    val copyUsername = copyProfile?.username
    var tabName by rememberSaveable { mutableStateOf(NovelTab.DISCOVER.name) }
    val tab = NovelTab.entries.firstOrNull { it.name == tabName } ?: NovelTab.DISCOVER
    var consumedDestination by rememberSaveable { mutableIntStateOf(0) }
    val pendingDestination = requestedDestination != null && destinationRequest != 0 && consumedDestination != destinationRequest
    // A work-center handoff can suspend while checking candidates or awaiting
    // the library. Do not start a feed or refresh the outgoing work in between.
    val openingFromHome = homeOnlineBook != null || homeResumeBookKey != null
    val contentActive = active && !openingFromHome
    val pageActive = contentActive && !pendingDestination
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val fetchActive = pageActive && lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val fetchCurrent by rememberUpdatedState(fetchActive)
    // A repeat tap exits the current layer without restarting the same feed.
    val tabVisible = contentActive && (!pendingDestination || requestedDestination == tab)
    var query by rememberSaveable { mutableStateOf("") }
    var collectionQuery by rememberSaveable(tab) { mutableStateOf<String?>(null) }
    var historyBook by rememberSaveable(tab) { mutableStateOf<String?>(null) }
    var bookQuery by rememberSaveable(historyBook) { mutableStateOf<String?>(null) }
    val queryOwner = historyBook
    val personalQuery = if (queryOwner == null) collectionQuery else bookQuery
    fun editPersonalQuery(value: String?) {
        if (historyBook != queryOwner || tabName != tab.name) return
        if (queryOwner == null) collectionQuery = value else bookQuery = value
    }
    var personalFocus by rememberSaveable { mutableIntStateOf(0) }
    fun showPersonalSearch() {
        if (personalQuery == null) editPersonalQuery("")
        personalFocus++
    }
    var pendingBrowseSearch by remember { mutableIntStateOf(0) }
    var browseBack by remember { mutableStateOf<(() -> Unit)?>(null) }
    var bookBack by remember(restoreEpoch) { mutableStateOf<(() -> Unit)?>(null) }
    var committedQuery by rememberSaveable { mutableStateOf(query.trim()) }
    var personalSheet by remember { mutableStateOf<NovelPersonalSheet?>(null) }
    var wenkuShelfOwner by remember(services) { mutableStateOf<WenkuOwner?>(null) }
    var copyShelfVersion by remember(services) { mutableStateOf<Long?>(null) }
    var copyShelfRoute by remember(services) { mutableStateOf<String?>(null) }
    var bookOriginSheet by remember(restoreEpoch) { mutableStateOf<NovelPersonalSheet?>(null) }
    var discussion by remember(restoreEpoch) { mutableStateOf<NovelBook?>(null) }
    var trackingBook by remember(restoreEpoch) { mutableStateOf<NovelBook?>(null) }
    var readingShelfRequested by rememberSaveable { mutableStateOf(false) }
    // A reading site may offer search and updates but have no popularity feed.
    val discoverySources = rememberNovelSourceFilter()
    val updateSources = rememberNovelSourceFilter()
    val rankingSources = rememberNovelSourceFilter()
    val searchSources = rememberNovelSourceFilter()
    var selection by remember(restoreEpoch) { mutableStateOf<NovelSelection?>(null) }
    var sourceSheetOwner by remember(restoreEpoch) { mutableStateOf<NovelBookKey?>(null) }
    var chosenVolume by remember(restoreEpoch) { mutableStateOf<String?>(null) }
    val recentDirectories = remember(services, restoreEpoch) { linkedMapOf<NovelBookKey, NovelDirectoryVisit>() }
    var reading by remember(restoreEpoch) { mutableStateOf<NovelReadingTarget?>(null) }
    // A direct handoff waits for its exact library/source generation. Don't briefly
    // mount and index a completely different saved tab while resolving it. Keep a
    // reader that was already on screen alive until the handoff is accepted.
    val preparingEntry = selection == null && reading == null &&
        (openingFromHome || pendingDestination && requestedDestination != tab)
    var problem by remember(restoreEpoch) { mutableStateOf<String?>(null) }
    val imports = remember(services, scope) { NovelImportQueue(services, scope) }
    var saveConfirmation by remember { mutableStateOf<NovelOfflineRemoval?>(null) }
    var historyConfirmation by remember(restoreEpoch) { mutableStateOf<NovelHistorySelection?>(null) }
    var shelfBatch by remember(restoreEpoch, tab, collectionQuery, library.saved, library.following) {
        mutableStateOf<NovelShelfBatch?>(null)
    }
    var detailRetry by remember { mutableIntStateOf(0) }
    var chapterRetry by remember { mutableIntStateOf(0) }
    var readerRetry by remember { mutableIntStateOf(0) }

    val typedQuery = query.trim()
    val requestQuery = if (typedQuery.isBlank()) "" else committedQuery
    val feedFilter = when (tab.feed) {
        NovelFeed.LATEST -> updateSources
        NovelFeed.POPULAR -> rankingSources
        else -> discoverySources
    }
    val filter = if (typedQuery.isNotEmpty()) searchSources else feedFilter
    val selectedSources = filter.value
    // Source choices belong to the public catalogue. The personal reading list is opt-in
    // and remains reachable even when the selected providers are offline.
    val readingShelf = readingShelfRequested && tab == NovelTab.DISCOVER && typedQuery.isEmpty()
    // Keep consent stable over a detail visit. A return must not briefly
    // restore keyboard focus to a public row while the poster is being ranked.
    val picksEnabled = active && !preparingEntry && tab == NovelTab.DISCOVER && typedQuery.isEmpty() && !readingShelf &&
        rememberPersonalPicksEnabled(TodayKind.NOVEL)
    val requestedSources = if (requestQuery.isNotEmpty()) searchSources.value else feedFilter.value
    val searchOptions = remember(services.online) {
        services.online.map { NovelSourceOption(it.id, it.label, it.canSearch) }
    }
    val routes by DownloadRoutingStore.get(LocalMangaContext.current).state.collectAsState()
    val wenkuRevision by services.websiteAccounts.wenkuRevision.collectAsState()
    fun versionFor(id: String) = services.catalogueVersion(id)
    val versions = remember(services, routes, wenkuRevision) { services.online.associate { it.id to versionFor(it.id) } }
    val searchPositions = remember(services, versions) { NovelSearchPositions() }
    val feed = if (requestQuery.isNotBlank()) NovelFeed.DISCOVER else tab.feed ?: NovelFeed.DISCOVER
    val scopeKey = NovelCatalogueKey(feed, requestQuery)
    val selectedVersions = remember(versions, feed, requestQuery.isNotBlank(), requestedSources) {
        services.online.filter { source ->
            (if (requestQuery.isNotBlank()) source.canSearch else feed in source.feeds) &&
                (requestedSources.isEmpty() || source.id in requestedSources)
        }.associate { it.id to versions.getValue(it.id) }
    }
    val sourceOptions = if (typedQuery.isNotBlank()) searchOptions else remember(services.online, tab.feed) {
        services.online.map { source -> NovelSourceOption(source.id, source.label, tab.feed in source.feeds) }
    }
    val discoveryPolicy = ExperiencePolicyStore.get(LocalMangaContext.current)
    LaunchedEffect(typedQuery) {
        if (typedQuery == committedQuery) return@LaunchedEffect
        if (typedQuery.isNotBlank()) delay(discoveryPolicy.state.value.runtime.novelSearchDebounceMillis.toLong())
        if (query.trim() == typedQuery) committedQuery = typedQuery
    }
    val workspaceOwner = rememberSaveable(services) { randomUuid() }
    val catalogues = remember(services) { linkedMapOf<NovelCatalogueKey, NovelCatalogue>() }
    val catalogue = remember(services, scopeKey) {
        // Prefer evicting an old search over the paged discovery visit behind the editor.
        val cached = catalogues.remove(scopeKey)
        // A long paginated search can weigh more than many short searches.
        // Limit inactive results as well as the number of distinct visits.
        while (catalogues.size >= 12 || catalogues.values.sumOf { it.cachedBooks } > 1_600) {
            val oldest = catalogues.keys.firstOrNull { it.query.isNotBlank() } ?: catalogues.keys.firstOrNull() ?: break
            catalogues.remove(oldest)?.cancelRequests()
        }
        (cached ?: services.catalogueReturn.take(workspaceOwner, scopeKey.query, scopeKey.feed, selectedVersions)
            ?: NovelCatalogue(scopeKey.query, scopeKey.feed, services.online, services::catalogueVersion,
                runtimePreferences = { discoveryPolicy.state.value.runtime }))
            .also { catalogues[scopeKey] = it }
    }
    LaunchedEffect(versions, catalogue) {
        // The visible scope prunes only affected sites in place. A hidden
        // search never needs to retain entries for a retired login or route.
        val retired = catalogues.filterValues { it !== catalogue && it.hasStaleSource(versions) }.keys
        for (visit in retired) catalogues.remove(visit)?.cancelRequests()
    }
    val returnable by rememberUpdatedState(catalogue.takeIf {
        tab.feed != null && !readingShelf && !pendingDestination && typedQuery == requestQuery
    })
    val requestedVersions by rememberUpdatedState(selectedVersions)
    DisposableEffect(services, workspaceOwner) {
        onDispose { services.catalogueReturn.leave(workspaceOwner, returnable, requestedVersions) }
    }
    val readingTarget = reading
    val offlineReader = readingTarget?.origin == NovelReaderOrigin.OFFLINE || readingTarget?.archive != null
    val overlay = if (!preparingEntry && libraryReady && readingTarget == null && selection == null && tab.feed == null) {
        key(services, restoreEpoch) {
            val initial = remember { services.initialLibrary() }
            services.displayLibrary.collectAsState(initial).value
        }
    } else library
    val personalLibrary = overlay ?: library
    val shelfIndex = if (!preparingEntry && readingTarget == null && (tab == NovelTab.SHELF || tab.feed != null))
        rememberNovelShelfIndex(personalLibrary, services.local.id) else null
    val current = selection
    val observeRecent = !preparingEntry &&
        (sourceSheetOwner != null || readingTarget == null && (current != null || tab.feed != null))
    val observedProgress = if (observeRecent) {
        if (current != null) {
            val owners = remember(current) { current.alternatives.mapTo(mutableSetOf(current.book.key)) { it.key } }
            key(services, restoreEpoch, owners) {
                val initial = remember { services.editionProgress(owners) }
                val updates = remember { services.displayEditionProgress(owners) }
                updates.collectAsState(initial).value
            }
        } else key(services, restoreEpoch) {
            val initial = remember { services.initialProgress() }
            services.displayProgress.collectAsState(initial).value
        }
    } else personalLibrary.progress
    val recent = observedProgress.orEmpty()
    val indexed = if (preparingEntry || readingTarget != null && sourceSheetOwner == null) emptyMap()
        else if (overlay == null || observedProgress == null) null else services.rememberReadableIndex(personalLibrary, recent)
    // A direct detail jump must never offer "start" just because a long
    // collection is still being indexed. Resolve its own editions immediately.
    val resumableBooks = indexed ?: if (current == null) emptyMap() else
        remember(current, recent, personalLibrary.downloads, personalLibrary.readUnavailable) {
            services.readableCheckpoints(personalLibrary, recent).associateBy { it.book.key }
        }
    val recentShelf = if (readingShelf && selection == null) remember(recent, resumableBooks) {
        // Each exact edition owns one tile. No title-based joining or substitute source.
        // Keep the home surface bounded. Older chapters and bookmarks remain in History.
        NovelBrowseState(groups = resumableBooks.values.take(NovelRecentLimit).map { listOf(it.book) })
    } else null
    val currentKey = current?.book?.key
    // Byte counters do not affect a shelf/history visit, nor do unrelated
    // follow checks affect the open book. Subscribe only on their owners.
    val downloadsPage = !preparingEntry && current == null && readingTarget == null && tab == NovelTab.DOWNLOADS
    val observeTransfers = current != null || readingTarget != null || downloadsPage
    val transfers = if (observeTransfers) services.downloads.collectAsState().value else emptyMap()
    val transfersLoading = downloadsPage && services.downloadLoading.collectAsState().value
    val transferNotice = if (downloadsPage || readingTarget != null) services.downloadNotice.collectAsState().value else null
    val followedUpdates = if (!preparingEntry && current == null && tab == NovelTab.SHELF)
        services.following.collectAsState().value else emptyMap()
    var archiveMode by remember(current, restoreEpoch) { mutableStateOf(false) }
    val archiveOnly = archiveMode || offlineReader
    // Switching editions keeps the visit and the user's chosen volume for each
    // source. A new book visit retires these temporary choices.
    val editionVolumes = remember(current?.alternatives) { mutableMapOf<NovelBookKey, String>() }
    var directoryTarget by remember(currentKey) { mutableStateOf<Pair<String, String>?>(null) }
    val route = if (currentKey != null && currentKey.sourceId != services.local.id) {
        remember(routes, currentKey.sourceId) { DownloadRoutingStore.sourceRevision(novelRouteId(currentKey.sourceId)) }
    } else null
    val account = when (currentKey?.sourceId) {
        "copy" -> copyProfile?.username
        "wenku8" -> "wenku8/$wenkuRevision"
        else -> null
    }
    val visit = remember(services, current, route, account, restoreEpoch) { Any() }
    val currentVisit by rememberUpdatedState(visit)
    val directoryMemory = remember(visit) {
        current?.book?.let { seed ->
            val old = recentDirectories.remove(seed.key)
            val reusable = current?.notice == null && old != null && old.seed == seed && old.route == route && old.account == account &&
                services.canReuseDirectory(old.loadedAt) && services.following.value[seed.key]?.updated != true
            val entry = old?.takeIf { reusable } ?: NovelDirectoryVisit(seed, route, account)
            if (seed.sourceId != services.local.id && services.canReuseDirectory(monotonicTimeMillis())) {
                recentDirectories[seed.key] = entry
                if (recentDirectories.size > 4) recentDirectories.remove(recentDirectories.keys.first())
            }
            entry
        }
    }
    val historyAtEntry = remember(visit, libraryReady) { currentKey?.let { library.followHistory[it] } }
    val updateAtEntry = currentKey?.let { owner ->
        key(services, owner) {
            val updates = remember { services.following.map { it[owner] }.distinctUntilChanged() }
            updates.collectAsState(services.following.value[owner]).value
        }
    }?.takeIf { it.updated && !it.checking && it.history === historyAtEntry }
    var pendingTurn by remember(readingTarget, visit) { mutableStateOf<NovelChapterTurn?>(null) }
    var turnFailure by remember(readingTarget, visit) { mutableStateOf<NovelTurnFailure?>(null) }
    var turnDirectory by remember(visit, chapterRetry) { mutableStateOf<NovelTurnDirectory?>(null) }
    var detailResult by remember(visit) {
        val changed = currentKey?.sourceId == "wenku8" &&
            current?.versions?.get("wenku8")?.session?.let { it != wenkuRevision } == true
        // A login made from a failed book or reader must not issue a new request
        // for this title on the new owner's behalf until the user chooses retry.
        mutableStateOf<Result<NovelDetail>?>(when {
            changed -> Result.failure(NovelAccessException("文库账号已变化，请确认后重新读取目录。"))
            else -> directoryMemory?.detail?.let { Result.success(it) }
        })
    }
    val detailRetryAt = remember(detailResult?.exceptionOrNull()) { detailResult?.exceptionOrNull().novelRetryAt() }
    // The public catalogue does not read download progress. For an open
    // book, changes to the job queue need only revisit this edition's files.
    val storedFiles = remember(library.downloads, currentKey) {
        if (currentKey == null) emptyList() else library.downloads.filter {
            it.book.id == currentKey.id && it.book.sourceId == currentKey.sourceId
        }
    }
    val onlineDetail = detailResult?.getOrNull() ?: directoryMemory?.detail
    val archiveOwner = if (archiveOnly) current?.book else onlineDetail?.book ?: current?.book
    val archiveFiles: Map<NovelReadingLocation, NovelDownload> =
        if (storedFiles.isEmpty() || archiveOwner == null) emptyMap() else remember(storedFiles, transfers.keys, archiveOwner) {
            storedFiles.asSequence().filter { it.downloadKey !in transfers && it.book.sameReadingEdition(archiveOwner) }
                .associateBy { it.location }
        }
    // A connected chapter with a complete online directory needs no sorted
    // offline catalogue. Keep its exact archive map for checkpoints and turns.
    val offlineVolumes by remember(archiveFiles) { lazy { archiveFiles.values.toList().offlineVolumes() } }
    val availableEditions = remember(current, versions, onlineDetail?.book) {
        if (current == null) emptyList() else {
            val seed = current.book
            val confirmed = onlineDetail?.book ?: seed
            val currentRoute = current.versions[seed.sourceId] == versions[seed.sourceId]
            if (current.alternatives.size < 2 || !currentRoute || !seed.compatibleWith(confirmed)) listOf(seed)
            else listOf(seed) + current.alternatives.filter { candidate ->
                candidate.sourceId != seed.sourceId &&
                    versions[candidate.sourceId] != null &&
                    current.versions[candidate.sourceId] == versions[candidate.sourceId] &&
                    candidate.compatibleWith(seed) && candidate.compatibleWith(confirmed)
            }
        }
    }
    val liveEditions by rememberUpdatedState(availableEditions)
    val usingOffline = archiveOnly || onlineDetail?.volumes.isNullOrEmpty() && archiveFiles.isNotEmpty()
    val detail = when {
        current == null -> null
        usingOffline -> NovelDetail(archiveOwner ?: current.book, offlineVolumes)
        else -> onlineDetail ?: NovelDetail(current.book, emptyList())
    }
    // Only a real action owns chosenVolume. An incomplete offline catalogue may supply
    // a provisional default, but must not override the saved volume when the site arrives.
    val volume = remember(detail?.volumes, detail?.book, chosenVolume, readingTarget, libraryReady, currentKey) {
        val volumes = detail?.volumes.orEmpty()
        val requested = readingTarget?.volumeId ?: chosenVolume
        volumes.firstOrNull { it.id == requested } ?: if (!libraryReady || readingTarget != null) null else {
            val saved = detail?.book?.let { book ->
                services.recentFor(book.key)?.takeIf { book.sameReadingEdition(it.book) }?.volumeId
            }
            volumes.firstOrNull { it.id == saved } ?: volumes.firstOrNull()
        }
    }
    val volumeId = volume?.id
    val volumeVisit = remember(visit, volume, usingOffline, onlineDetail?.book?.latest, onlineDetail?.book?.updated) { Any() }
    val volumeMemory = remember(volumeVisit) {
        if (volume == null || usingOffline) null else directoryMemory?.volumes?.get(volume.id)
            ?.takeIf { it.volume == volume && services.canReuseDirectory(it.loadedAt) }
    }
    var lastChapters by remember(volumeVisit) { mutableStateOf(volumeMemory?.loadedAt) }
    // A changed latest-title string should refresh, but not erase, the
    // currently visible rows for the exact same native volume.
    var retainedChapters by remember(visit, volume, usingOffline) { mutableStateOf(volumeMemory?.chapters) }
    var chapterResult by remember(volumeVisit) {
        mutableStateOf<Result<List<NovelChapter>>?>(volumeMemory?.let { Result.success(it.chapters) })
    }
    val volumeRetryAt = remember(chapterResult?.exceptionOrNull()) { chapterResult?.exceptionOrNull().novelRetryAt() }
    val onlineChapters = chapterResult?.getOrNull() ?: retainedChapters
    val offlineVolume = if (usingOffline || onlineChapters.isNullOrEmpty())
        offlineVolumes.firstOrNull { it.id == volumeId } else null
    val offlineDirectory = usingOffline || (offlineVolume != null && onlineChapters.isNullOrEmpty())
    val chapters = if (offlineDirectory) offlineVolume?.chapters.orEmpty() else onlineChapters.orEmpty()
    val directoryToken = remember(volumeVisit, chapters, offlineDirectory) { Any() }
    val liveDirectory by rememberUpdatedState(directoryToken)
    // An unrelated archive finishing must not cancel a pending turn online.
    val connectedDirectory = remember(readingTarget, visit, onlineDetail, volume?.id, onlineChapters, archiveOnly) {
        val target = readingTarget ?: return@remember null
        if (archiveOnly || currentKey != target.book.key) return@remember null
        val online = onlineDetail?.takeIf { it.book.sameReadingEdition(target.book) }?.volumes.orEmpty()
        val onlineIndex = online.indexOfFirst { it.id == target.volumeId }
        if (onlineIndex < 0 || volume?.id != target.volumeId || online.count { it.id == target.volumeId } != 1)
            return@remember null
        val rows = onlineChapters.orEmpty()
        val index = rows.indexOfFirst { it.id == target.chapter.id && it.locator == target.chapter.locator && !it.ambiguous }
        if (index < 0) null else NovelReadingDirectory(online, onlineIndex, rows, index, offline = false)
    }
    val readingDirectory = connectedDirectory ?: remember(readingTarget, visit, archiveFiles) {
        val target = readingTarget ?: return@remember null
        if (currentKey != target.book.key) return@remember null
        // A retained download for some other chapter does not make this page
        // an offline visit. Prove ownership before sorting an entire archive.
        val installed = archiveFiles[NovelReadingLocation(target.book.key, target.volumeId, target.chapter.id)]
            ?: return@remember null
        if (target.archive != null && installed !== target.archive || !installed.book.sameReadingEdition(target.book) ||
            installed.chapter.locator != target.chapter.locator) return@remember null
        val localIndex = offlineVolumes.indexOfFirst { it.id == target.volumeId }
        val rows = offlineVolumes.getOrNull(localIndex)?.chapters ?: return@remember null
        val index = rows.indexOfFirst { it.id == target.chapter.id && it.locator == target.chapter.locator }
        if (index < 0) null else NovelReadingDirectory(offlineVolumes, localIndex, rows, index, offline = true,
            archive = archiveFiles)
    }
    var documentResult by remember(readingTarget, readerRetry) {
        mutableStateOf<Result<NovelOpenedChapter>?>(readingTarget?.opened?.let { Result.success(it) })
    }
    val bodyRetryAt = remember(documentResult?.exceptionOrNull()) { documentResult?.exceptionOrNull().novelRetryAt() }
    val requestedVisit = remember(readingTarget, readerRetry) { visit }
    fun accountGeneration(sourceId: String?) = when (sourceId) {
        "wenku8" -> services.websiteAccounts.wenku8State.value.generation
        "copy" -> services.copyAccount.sessionVersion
        else -> 0L
    }
    val requestedAccount = remember(readingTarget, readerRetry) { accountGeneration(readingTarget?.book?.sourceId) }
    var restartChapter by remember(readingTarget, readerRetry) { mutableStateOf(false) }
    val copyRejected = copyAccess == CopySessionAccess.REJECTED
    // Retain cloud pages only for this account's sheet and the book launched
    // from it. Closing the route drops the in-memory query and private rows.
    val cloudPath = bookOriginSheet ?: personalSheet
    val copyVisit = if (cloudPath == NovelPersonalSheet.COPY_CLOUD)
        remember(services, copyShelfVersion, copyUsername, copyVersion, copyRejected, versions["copy"]) {
            NovelCopyCloudVisit(copyShelfRoute)
        } else null
    val wenkuVisit = if (cloudPath == NovelPersonalSheet.BROWSE_WENKU || cloudPath == NovelPersonalSheet.WENKU_SHELF)
        remember(services, wenkuShelfOwner, versions["wenku8"]) { NovelWenkuShelfVisit() }
        else null
    var remoteFavorite by remember(visit, copyVersion, copyRejected) { mutableStateOf<Boolean?>(null) }
    var remoteFavoriteLoading by remember(visit, copyVersion, copyRejected) { mutableStateOf(false) }
    val browseReady = tabVisible && tab.feed != null && current == null && typedQuery == requestQuery
    val browseVisible = browseReady && lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val catalogueVisible = browseVisible && !readingShelf
    val showRecent by rememberUpdatedState(browseVisible && readingShelf)
    val visibleCatalogue by rememberUpdatedState(catalogue.takeIf { catalogueVisible })
    fun ownsCatalogue() = visibleCatalogue === catalogue && requestedVersions == selectedVersions && catalogue.owns(selectedVersions)
    if (catalogueVisible) DisposableEffect(catalogue) {
        onDispose { catalogue.cancelRequests() }
    }
    val browseContext = LocalMangaContext.current
    val resources = remember(browseContext) { ExperiencePolicyStore.get(browseContext) }
    LaunchedEffect(resources, catalogue, visit) {
        // Trim detached visits only. The active projection holds the scroll anchor,
        // and the reader still owns its chapter, directory and restoration checks.
        resources.usage.map { it.resources.memoryPressure == true }.distinctUntilChanged().collect { pressed ->
            if (pressed) {
                val inactive = catalogues.filterValues { it !== catalogue }.keys
                for (key in inactive) catalogues.remove(key)?.cancelRequests()
                recentDirectories.clear()
                directoryMemory?.volumes?.clear()
            }
        }
    }
    val activeNow by rememberUpdatedState(active)
    // remember(restoreEpoch) retires the old surface and all of its callbacks. Keep only
    // the generation across that boundary so a background restore can be explained on return.
    var readerEpoch by remember(services) { mutableStateOf<Long?>(null) }
    SideEffect {
        if (readingTarget != null) readerEpoch = restoreEpoch
        else if (readerEpoch == restoreEpoch) readerEpoch = null
    }
    LaunchedEffect(restoreEpoch, pageActive, lifecycleState) {
        if (pageActive && lifecycleState.isAtLeast(Lifecycle.State.RESUMED) &&
            readerEpoch != null && readerEpoch != restoreEpoch) {
            readerEpoch = null
            val next = if (library.progress.isEmpty()) "暂无续读记录。" else "可从历史重新打开。"
            showPlatformMessage(browseContext, "轻小说记录已从备份恢复，原阅读页已关闭。$next")
        }
    }
    var landing by remember(current) { mutableStateOf(current?.landing) }
    var matchedChapter by remember(directoryToken) { mutableStateOf<String?>(null) }
    var noticeTarget by remember(current) { mutableStateOf(current?.notice) }
    var noticeChapter by remember(directoryToken) { mutableStateOf<String?>(null) }
    LaunchedEffect(visit, directoryToken, detailResult, chapterResult, chosenVolume, readingTarget, contentActive) {
        val target = noticeTarget ?: return@LaunchedEffect
        val entry = current ?: return@LaunchedEffect
        if (!contentActive) return@LaunchedEffect
        if (readingTarget != null || chosenVolume != target.volumeId) {
            noticeTarget = null
            return@LaunchedEffect
        }
        val loaded = detailResult ?: return@LaunchedEffect
        val fetched = loaded.getOrNull()
        if (fetched != null && volumeId == target.volumeId && !usingOffline && chapterResult == null)
            return@LaunchedEffect
        val valid = fetched != null && !offlineDirectory && chapterResult?.isSuccess == true &&
            volumeId == target.volumeId && withContext(Dispatchers.Default) { target.locates(entry.book, fetched, chapters) }
        ensureActive()
        if (!activeNow || liveDirectory !== directoryToken || selection !== entry || reading != null ||
            chosenVolume != target.volumeId) return@LaunchedEffect
        noticeTarget = null
        val shelf = services.library.state.value
        if (valid && entry.versions[entry.book.sourceId] == versionFor(entry.book.sourceId) &&
            target in shelf.followHistory[entry.book.key]?.notices.orEmpty()) {
            noticeChapter = target.chapterId
            directoryTarget = target.volumeId to target.chapterId
        } else showPlatformMessage(browseContext, "追更目录暂时无法核对，已打开本版详情。")
    }
    LaunchedEffect(visit, directoryToken, detailResult, chapterResult, chosenVolume, readingTarget, active) {
        val target = landing ?: return@LaunchedEffect
        if (!active || readingTarget != null || chosenVolume != target.volumeId) {
            landing = null
            return@LaunchedEffect
        }
        val loaded = detailResult ?: return@LaunchedEffect
        val fetched = loaded.getOrNull()
        if (fetched != null && volumeId == target.volumeId && !usingOffline && chapterResult == null)
            return@LaunchedEffect
        val valid = fetched != null && !offlineDirectory && chapterResult?.isSuccess == true &&
            volumeId == target.volumeId && target.matches(fetched, chapters)
        landing = null
        if (valid && target.version == versionFor(target.book.key.sourceId) &&
            (target.book.sourceId != "copy" || target.copyUser == services.copyAccount.profile.value?.username)) {
            matchedChapter = target.chapter.id
            directoryTarget = target.volumeId to target.chapter.id
        } else showPlatformMessage(browseContext, "目标目录已变化，请在该版本中自行选择章节。")
    }
    LaunchedEffect(catalogue, catalogueVisible, selectedVersions) {
        if (!catalogueVisible) return@LaunchedEffect
        // The catalogue cancels only deselected or invalidated providers. An
        // unchanged source may finish while the user adjusts the scope.
        scope.launch {
            if (visibleCatalogue === catalogue && requestedVersions == selectedVersions)
                catalogue.fresh(contentCachePreferences(browseContext), selectedVersions)
        }
    }
    fun ownsBookVisit() = fetchCurrent && currentVisit === visit && selection === current &&
        services.library.state.value.restoreEpoch == restoreEpoch &&
        (archiveOnly || currentKey == null || currentKey.sourceId !in versions ||
            versions[currentKey.sourceId] == versionFor(currentKey.sourceId))
    fun retryDetail() {
        if (detailResult == null && currentKey?.sourceId != services.local.id) return
        directoryMemory?.loadedAt = null
        detailResult = null
        detailRetry++
    }
    fun retryVolume() {
        if (chapterResult == null) return
        lastChapters = null
        chapterResult = null
        chapterRetry++
    }
    // A direct resume already has an exact body address. Give it the source permit
    // before looking up neighbouring chapters. Failed or unconfirmed bodies should
    // not start a second request. Keep an already mounted directory in flight.
    val sameReaderOwner = readingTarget == null ||
        requestedVisit === visit && requestedAccount == accountGeneration(readingTarget.book.sourceId)
    val fetchDirectory = fetchActive && !archiveOnly && sameReaderOwner && (readingTarget == null ||
        readingTarget.origin == NovelReaderOrigin.DIRECTORY && onlineDetail != null ||
        documentResult?.getOrNull()?.let { it.warning == null || restartChapter } == true)
    val directoryAllowed by rememberUpdatedState(fetchDirectory)
    // A stopped owner can resume an unfinished read. A completed failure
    // waits for its own explicit retry instead of firing on every foreground.
    LaunchedEffect(fetchDirectory, visit, detailRetry) {
        val work = current?.book ?: return@LaunchedEffect
        val memory = directoryMemory ?: return@LaunchedEffect
        if (!fetchDirectory || detailResult?.isFailure == true || detailResult?.getOrNull()?.volumes?.isEmpty() == true ||
            detailResult != null && services.canReuseDirectory(memory.loadedAt)) return@LaunchedEffect
        detailResult = null
        val result = novelReadResult {
            val fresh = services.detail(work)
            if (work.sourceId != services.local.id && fresh.volumes.isEmpty() && !memory.detail?.volumes.isNullOrEmpty())
                error("来源本次没有返回分卷。")
            fresh
        }
        ensureActive()
        if (!directoryAllowed || !ownsBookVisit()) return@LaunchedEffect
        val next = result.getOrNull()
        memory.loadedAt = monotonicTimeMillis().takeIf { !next?.volumes.isNullOrEmpty() }
        if (next != null) {
            if (next != memory.detail) memory.volumes.clear()
            memory.detail = next
        }
        detailResult = result
    }
    LaunchedEffect(fetchDirectory, volumeVisit, chapterRetry, detailResult?.isSuccess) {
        val work = detail?.book ?: return@LaunchedEffect
        val requested = volume ?: return@LaunchedEffect
        if (fetchDirectory && !usingOffline) {
            val handed = turnDirectory?.takeIf { it.volumeId == requested.id }
            // Returning after both TTLs expired must not launch a second request
            // from the old detail while that detail is being checked or refused.
            if (handed == null && detailResult?.isSuccess != true) return@LaunchedEffect
            turnDirectory = null
            if (handed == null && (chapterResult?.isFailure == true || chapterResult?.getOrNull()?.isEmpty() == true ||
                    chapterResult != null && services.canReuseDirectory(lastChapters)))
                return@LaunchedEffect
            chapterResult = null
            val result = if (handed != null) Result.success(handed.chapters)
                else novelReadResult {
                    val fresh = services.chapters(work, requested)
                    if (work.sourceId != services.local.id && fresh.isEmpty() && !retainedChapters.isNullOrEmpty())
                        error("来源本次没有返回本卷章节。")
                    fresh
                }
            ensureActive()
            if (!directoryAllowed || !ownsBookVisit()) return@LaunchedEffect
            val receivedAt = handed?.receivedAt ?: monotonicTimeMillis()
            result.getOrNull()?.let { rows ->
                retainedChapters = rows
                if (resources.usage.value.resources.memoryPressure != true)
                    directoryMemory?.publish(requested, rows, receivedAt)
            }
            lastChapters = receivedAt.takeIf { !result.getOrNull().isNullOrEmpty() }
            chapterResult = result
        }
    }
    // A shelf update belongs to the specific observation shown. A failed fetch,
    // offline fallback or a direct jump into an older chapter must not consume it.
    LaunchedEffect(visit, contentActive, readingTarget, detailResult, chapterResult, directoryToken, updateAtEntry) {
        val update = updateAtEntry ?: return@LaunchedEffect
        val observed = update.observed ?: return@LaunchedEffect
        val pending = update.history?.pendingNotice() ?: return@LaunchedEffect
        val complete = detailResult?.getOrNull() ?: return@LaunchedEffect
        if (!contentActive || reading != null || offlineDirectory || chapterResult?.isSuccess != true ||
            current?.notice?.let { it != pending } == true || volumeId != pending.volumeId ||
            complete.volumes.lastOrNull()?.id != volumeId || chapters.lastOrNull()?.id != pending.chapterId) return@LaunchedEffect
        val verified = withContext(Dispatchers.Default) { pending.locates(observed, complete, chapters) }
        if (verified && activeNow && reading == null && selection === current && liveDirectory === directoryToken &&
            current?.versions?.get(observed.sourceId) == versionFor(observed.sourceId))
            services.acknowledgeUpdate(update)
    }
    val opened = documentResult?.getOrNull()
    val needsRestart = !restartChapter && opened?.warning != null
    val saveIssue = opened?.session?.let { session -> key(session) { session.issue.collectAsState().value } }
    LaunchedEffect(opened?.session, library.positionRevisions, saveIssue) {
        val session = opened?.session ?: return@LaunchedEffect
        // Detect a handoff even with a stationary page or a sleeping reader. A pending
        // adjacent turn, including a "restart chapter" review, cannot adopt the new branch.
        session.checkAdoption(services.library.state.value)
        if (session.issue.value?.changed != null) {
            pendingTurn = null
            turnFailure = null
        }
    }
    val saveFailure by services.lastSaveIssue.collectAsState()
    LaunchedEffect(saveFailure, active, lifecycleState, restoreEpoch) {
        val session = saveFailure ?: return@LaunchedEffect
        if (!active || !lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        if (services.lastSaveIssue.compareAndSet(session, null) && session !== opened?.session &&
            session.restoreEpoch == restoreEpoch) {
            session.issue.value?.let { showPlatformMessage(browseContext, it.message) }
        }
    }
    suspend fun loadChapter(
        book: NovelBook, volume: String, chapter: NovelChapter, entry: NovelEntry, archive: NovelDownload?,
    ): NovelOpenedChapter {
        // Reading already waits for the offline index. Resolve implicit resumes against that
        // loaded snapshot too, including when an online catalogue won the cold-start race.
        services.library.awaitLoaded()
        val location = NovelReadingLocation(book.key, volume, chapter.id)
        val original = entry.observed ?: services.currentBaseline(location)
        val body = if (offlineReader || archive != null) {
            checkNotNull(archive) { "离线版本已变化，请返回下载页重新选择。" }
            services.library.downloaded(NovelChapterKey(book.key, volume, chapter.id), expected = archive)
                ?: error("本章的离线正文或插图不完整。可联网补下，阅读位置会保留。")
        } else services.read(book, chapter, volume)
        val ruler = withContext(Dispatchers.Default) { NovelTextRuler(body, coroutineContext) }
        val cursor = entry.checkpoint ?: original.chapter.takeIf { entry.position == null }
        val block = cursor?.blockIndex ?: entry.position ?: 0
        val offset = if (cursor != null && cursor.location == location && cursor.chapter.locator == chapter.locator &&
            cursor.book.sameReadingEdition(book))
            cursor.anchor?.resolve(body.blocks.getOrNull(block)) ?: 0 else 0
        // A short visit to a bookmark or a separate recent/chapter branch should
        // not make either cursor silently replace the other, even after a dwell.
        val firstVisit = entry.position == null && cursor == null
        val matchesEntry = listOfNotNull(original.recent, original.chapter).all { point ->
            if (point.location != location) firstVisit else point.blockIndex == block &&
                (point.anchor?.offset ?: 0) == offset && point.chapter.locator == chapter.locator && point.book.sameReadingEdition(book)
        }
        val session = NovelReadingSession(location, original, book, chapter)
        val current = services.currentBaseline(location)
        if (!original.unchanged(current) || current.refusal(book, location, chapter) != null)
            session.issue.value = session.conflict(current)
        val mismatch = if (cursor != null) original.refusal(book, location, chapter) else null
        return NovelOpenedChapter(ruler, block, offset, session, entry.allowEntrySave && (entry.restart || matchesEntry),
            mismatch ?: novelResumeWarning(body, chapter, block, cursor, offset))
    }
    val readerWindow = LocalWindowInfo.current
    val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val grant = readingTarget?.reconnect?.takeIf { it.number == readerRetry }
    val readVisible = fetchActive && (grant == null || resumed && readerWindow.isWindowFocused)
    LaunchedEffect(readVisible, visit, readingTarget, readerRetry) {
        val requested = readingTarget ?: return@LaunchedEffect
        if (documentResult != null) return@LaunchedEffect
        fun granted() = grant == null || (grant.visit === currentVisit && grant.account == accountGeneration(requested.book.sourceId) &&
            readerRetry == grant.number && reading === requested && requested.book.key == currentKey &&
            ownsBookVisit() && readerWindow.isWindowFocused && requested.entry.observed?.unchanged(
                services.currentBaseline(NovelReadingLocation(requested.book.key, requested.volumeId, requested.chapter.id))) == true)
        // A stopped, superseded or already-started reconnect is spent. Unlike
        // an unfinished ordinary read it cannot trigger a second attempt.
        if (grant != null && (!readVisible || grant.started || !granted())) {
            documentResult = Result.failure(NovelReadInterrupted())
            return@LaunchedEffect
        }
        if (!readVisible) return@LaunchedEffect
        if (!offlineReader && (requestedVisit !== visit || requestedAccount != accountGeneration(requested.book.sourceId))) {
            documentResult = Result.failure(NovelAccessException("账号或线路已变化，请核对来源后重新读取。"))
            return@LaunchedEffect
        }
        grant?.started = true
        val result = novelReadResult {
            loadChapter(requested.book, requested.volumeId, requested.chapter, requested.entry, requested.archive)
        }
        ensureActive()
        if (reading === requested && ownsBookVisit())
            documentResult = if (result.isFailure || granted()) result else Result.failure(NovelReadInterrupted())
    }

    fun openBook(book: NovelBook, alternatives: List<NovelBook> = emptyList(), notice: NovelNotice? = null) {
        archiveMode = false
        val matching = (listOf(book) + alternatives).distinctBy(NovelBook::key)
        if (notice != null || selection?.book?.sameReadingEdition(book) != true) chosenVolume = notice?.volumeId
        val lookupKey = book.key
        // A filtered result carries its complete edition list. Never append excluded sites
        // from another query. Personal entries can still use the most recent cached match.
        val known = if (alternatives.isNotEmpty()) emptyList() else
            catalogues.values.toList().asReversed().firstNotNullOfOrNull { catalogue ->
                catalogue.groupFor(lookupKey)?.takeIf { group -> group.any { it.sameReadingEdition(book) } }
            }.orEmpty()
        val candidates = (matching + known).distinctBy(NovelBook::key)
        selection = NovelSelection(book, candidates, versions.filterKeys { id -> candidates.any { it.sourceId == id } },
            notice = notice)
        sourceSheetOwner = null
        reading = null
    }

    fun read(book: NovelBook, volumeKey: String, chapter: NovelChapter, position: Int? = null,
             origin: NovelReaderOrigin? = null, archive: NovelDownload? = null,
             checkpoint: NovelCheckpoint? = null, restart: Boolean = false, allowEntrySave: Boolean = true,
             reviewed: NovelReadingBaseline? = null, editions: List<NovelBook> = emptyList()) {
        val location = NovelReadingLocation(book.key, volumeKey, chapter.id)
        if (checkpoint != null && (checkpoint.location != location || !book.acceptsEditionPosition(checkpoint) ||
                checkpoint.chapter.locator != chapter.locator || chapter.ambiguous)) {
            problem = "版本、分卷或正文位置已变化，请在目录重新选择。"
            return
        }
        // Bind visible offline rows to the archived generation the user chose.
        // A deleted or damaged copy must never silently become an online request.
        val archiveRow = archive == null && origin == null && reading == null && selection === current &&
            currentKey == book.key && (archiveMode || offlineDirectory && volumeKey == volumeId &&
                archiveFiles[location]?.chapter?.locator == chapter.locator)
        val file = if (archiveRow) archiveFiles[location] else archive
        if ((archiveRow && file == null) || file != null && (!file.book.sameReadingEdition(book) || file.location != location ||
                file.chapter.locator != chapter.locator || file.downloadKey in services.downloads.value ||
                services.library.state.value.downloads.none { it === file })) {
            problem = "离线章节已变化，请在本机目录重新选择。"
            return
        }
        val observed = reviewed ?: if (services.library.isLoaded) services.currentBaseline(location) else null
        if (checkpoint != null && observed != null && checkpoint != observed.recent && checkpoint != observed.chapter) {
            problem = "阅读位置已变化，请重新选择。"
            return
        }
        val hasDirectory = selection?.book?.sameReadingEdition(book) == true
        val source = origin ?: reading?.takeIf { it.book.sameReadingEdition(book) }?.origin
            ?: if (hasDirectory) NovelReaderOrigin.DIRECTORY else NovelReaderOrigin.LIST
        if (!hasDirectory) {
            // A result's resume owns the same source selection as its detail button.
            // Do not re-expand a filtered row from a different cached search.
            val chosen = editions.singleOrNull { it.sameReadingEdition(book) }
            openBook(chosen ?: book, editions)
        }
        chosenVolume = volumeKey
        directoryTarget = null
        reading = NovelReadingTarget(file?.book ?: book, volumeKey, file?.chapter ?: chapter,
            NovelEntry(position, checkpoint, observed, restart, allowEntrySave), source, archive = file)
    }

    fun resumeBook(key: NovelBookKey, offered: NovelCheckpoint?, allowEntrySave: Boolean = true,
                   editions: List<NovelBook> = emptyList()) {
        val latest = services.recentFor(key)
        if (latest == null || services.readableCheckpoints(services.library.state.value, listOf(latest)).isEmpty()) {
            problem = "这部轻小说的上次阅读位置已不可用。"
        } else if (offered != null && (!offered.sameParagraph(latest) || offered.updatedAt != latest.updatedAt ||
                offered.chapter.locked != latest.chapter.locked) ||
            editions.isNotEmpty() && editions.none { it.acceptsEditionPosition(latest) }) {
            problem = "上次阅读位置已变化，请重新选择。"
        } else read(latest.book, latest.volumeId, latest.chapter, checkpoint = latest, allowEntrySave = allowEntrySave,
            editions = editions)
    }

    fun leaveBook() {
        selection = null
        chosenVolume = null
        personalSheet = bookOriginSheet
        bookOriginSheet = null
    }

    fun viewDownloads() {
        if (!ownsBookVisit() || reading !== readingTarget || currentKey == null || archiveFiles.isEmpty()) return
        val target = readingTarget
        val wanted = target?.volumeId ?: volumeId
        val selected = offlineVolumes.firstOrNull { it.id == wanted } ?: offlineVolumes.firstOrNull() ?: return
        val exact = target?.let { archiveFiles[NovelReadingLocation(currentKey, it.volumeId, it.chapter.id)] }
        archiveMode = true
        chosenVolume = selected.id
        directoryTarget = if (target != null && exact?.chapter?.locator == target.chapter.locator)
            target.volumeId to target.chapter.id else null
        pendingTurn = null
        turnFailure = null
        reading = null
    }

    // A new visit retires unconfirmed choices, including late picker callbacks.
    // An accepted job is application-owned, but must not navigate a different visit.
    val importOrigin = remember(pageActive, destinationRequest, tab, visit, readingTarget, personalSheet,
        personalQuery, query, shelfBatch) { Any() }
    val liveImportOrigin by rememberUpdatedState(importOrigin)
    var importChoice by remember(importOrigin) { mutableStateOf<NovelImportChoice?>(null) }
    fun goBack() {
        when {
            shelfBatch?.review != null -> shelfBatch?.review = null
            historyConfirmation != null -> historyConfirmation = null
            saveConfirmation != null -> saveConfirmation = null
            turnFailure != null -> turnFailure = null
            problem != null -> problem = null
            imports.reportOpen -> imports.reportOpen = false
            importChoice != null -> importChoice = null
            discussion != null -> discussion = null
            trackingBook != null -> trackingBook = null
            sourceSheetOwner != null -> sourceSheetOwner = null
            personalSheet != null -> personalSheet = personalSheet?.parent
            pendingTurn != null -> pendingTurn = null
            bookBack != null -> bookBack?.invoke()
            reading != null -> {
                val origin = reading?.origin
                reading = null
                if (origin != NovelReaderOrigin.DIRECTORY) leaveBook()
                if (origin == NovelReaderOrigin.HOME) onExitHomeResume?.invoke()
            }
            selection != null -> leaveBook()
            browseBack != null -> browseBack?.invoke()
            shelfBatch != null -> shelfBatch = null
            personalQuery != null -> editPersonalQuery(null)
            historyBook != null -> historyBook = null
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
    val dialogOpen = turnFailure != null || pendingTurn?.review != null || historyConfirmation != null || shelfBatch?.review != null ||
        saveConfirmation != null || problem != null || imports.reportOpen || importChoice != null || discussion != null ||
        trackingBook != null || personalSheet != null || sourceSheetOwner != null
    val localSurface = bookOpen || browseBack != null || dialogOpen || query.isNotEmpty() ||
        personalQuery != null || historyBook != null || shelfBatch != null
    val nestedBack = localSurface || (navigationVisible && tab != NovelTab.DISCOVER)
    // These pages swap inside one live root. A completed outer route preview would
    // gate that same root before it could handle the return to the directory.
    val keyboardOwnsBack = platformKind == PlatformKind.ANDROID && nestedBack && searchKeyboardVisible()
    MotionBackHandler(enabled = active && platformKind != PlatformKind.DESKTOP && nestedBack && !keyboardOwnsBack,
        state = null, onBack = ::goBack)
    val destinationReady = !pendingDestination && searchRequest == consumedSearch
    val findAvailable = destinationReady && !dialogOpen && shelfBatch == null && when {
        reading != null -> opened != null && !needsRestart && pendingTurn == null
        selection != null -> volumeId != null && chapters.isNotEmpty()
        else -> tab.feed == null && libraryReady && !library.readUnavailable
    }
    SideEffect {
        if (active) {
            onNestedBackChange(nestedBack)
            onNestedContentChange(bookOpen)
            if (destinationReady) onDestinationChange(tab)
            onFindAvailable(findAvailable)
        }
    }
    var previousFind by remember { mutableIntStateOf(findRequest) }
    LaunchedEffect(findRequest) {
        if (previousFind == findRequest) return@LaunchedEffect
        previousFind = findRequest
        // Consume shortcuts at the owning page, never replay one after a modal or load.
        if (active && findAvailable && !bookOpen) showPersonalSearch()
    }
    LaunchedEffect(searchRequest, active) {
        if (active && searchRequest != consumedSearch) {
            consumedSearch = searchRequest
            imports.reportOpen = false
            importChoice = null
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
    val homeVisit = remember(services, homeResumeBookKey, homeResumePosition, homeOnlineBook, homeOnlineEditions,
        resumeFromHome, homeAgendaEventKey) { Any() }
    val liveHomeVisit by rememberUpdatedState(homeVisit)
    val requestedEpoch = remember(homeVisit) { restoreEpoch }
    var handledHomeResume by remember(homeVisit) { mutableStateOf(false) }
    fun clearBookOverlays() {
        archiveMode = false
        pendingTurn = null
        turnFailure = null
        imports.reportOpen = false
        importChoice = null
        personalSheet = null
        bookOriginSheet = null
        discussion = null
        trackingBook = null
        sourceSheetOwner = null
        historyConfirmation = null
        shelfBatch = null
        saveConfirmation = null
        problem = null
    }
    LaunchedEffect(homeVisit, active, destinationReady, restoreEpoch) {
        if (!active || !destinationReady || handledHomeResume ||
            homeOnlineBook == null && homeResumeBookKey == null) return@LaunchedEffect
        fun currentRequest() = activeNow && liveHomeVisit === homeVisit &&
            services.library.state.value.restoreEpoch == restoreEpoch
        fun reject(message: String) {
            // The parent uses the still-pending visit to restore the exact search page.
            handledHomeResume = true
            showPlatformMessage(browseContext, message)
            onHomeOpenRejected()
            onHomeResumeConsumed()
        }
        if (requestedEpoch != restoreEpoch) {
            reject("轻小说记录已恢复，请重新选择。")
            return@LaunchedEffect
        }
        if (homeOnlineBook != null) {
            val editions = services.workCenterEditions(homeOnlineBook, homeOnlineEditions)
            ensureActive()
            if (!currentRequest()) return@LaunchedEffect
            if (!services.canOpenOnlineBook(homeOnlineBook) ||
                versions[homeOnlineBook.sourceId] != versionFor(homeOnlineBook.sourceId)) {
                reject("这部轻小说的书源已变化，请重新搜索。")
                return@LaunchedEffect
            }
            clearBookOverlays()
            // Even a singleton must opt out of candidates from previous workspace searches.
            val others = editions.filter { versions[it.sourceId] == versionFor(it.sourceId) }
            openBook(homeOnlineBook, others.ifEmpty { listOf(homeOnlineBook) })
            handledHomeResume = true
            onHomeResumeConsumed()
            return@LaunchedEffect
        }
        val requested = homeResumeBookKey ?: return@LaunchedEffect
        services.library.awaitLoaded()
        ensureActive()
        if (!currentRequest()) return@LaunchedEffect
        // A home action never needs to merge all pending chapter positions. Resolve
        // only its own book and recent cursor, then recheck the generation before use.
        val snapshot = services.library.state.value
        val owner = requested.homeNovelOwner()
        if (owner == null) {
            reject("轻小说作品标识已变化，请重新选择。")
            return@LaunchedEffect
        }
        val (point, saved, readable) = withContext(Dispatchers.Default) {
            val shelfBook = snapshot.saved.firstOrNull { it.id == owner.id && it.sourceId == owner.sourceId }
            val recentPoint = services.recentFor(owner)
            val available = resumeFromHome && recentPoint != null &&
                services.readableCheckpoints(snapshot, listOf(recentPoint)).isNotEmpty()
            Triple(recentPoint, shelfBook, available)
        }
        ensureActive()
        if (!currentRequest()) return@LaunchedEffect
        val book = saved ?: point?.book
        val live = services.library.state.value
        if (live.readUnavailable || book == null) {
            reject(if (live.readUnavailable) "暂时无法读取轻小说书架。" else "这部轻小说已从书架和历史移除。")
            return@LaunchedEffect
        }
        if (live.saved !== snapshot.saved && live.saved.firstOrNull { it.key == owner } != saved ||
            !resumeFromHome && saved == null && services.recentFor(owner) != point) {
            reject("作品记录已变化，请重新选择。")
            return@LaunchedEffect
        }
        if (resumeFromHome) {
            val available = if (live.downloads === snapshot.downloads) readable
                else point != null && services.readableCheckpoints(live, listOf(point)).isNotEmpty()
            if (point == null || !available || !book.acceptsEditionPosition(point)) {
                reject("这部轻小说的上次阅读位置已不可用。")
                return@LaunchedEffect
            }
            val baseline = services.currentBaseline(point.location)
            if (baseline.restoreEpoch != restoreEpoch || baseline.recent != point ||
                homeResumePosition != null && (!homeResumePosition.sameParagraph(point) ||
                    homeResumePosition.updatedAt != point.updatedAt || homeResumePosition.chapter.locked != point.chapter.locked)) {
                reject("这部轻小说的阅读位置已变化，请重新选择。")
                return@LaunchedEffect
            }
            clearBookOverlays()
            read(point.book, point.volumeId, point.chapter, origin = NovelReaderOrigin.HOME,
                checkpoint = point, reviewed = baseline)
        } else {
            val event = homeAgendaEventKey?.takeIf { it.startsWith("novel2:") }
            val history = snapshot.followHistory[book.key]
            val notice = if (event == null) null else withContext(Dispatchers.Default) { history?.resolve(book, event) }
            ensureActive()
            if (!currentRequest()) return@LaunchedEffect
            val shelf = services.library.state.value
            if (event != null && (notice == null || shelf.saved.none { it === book } || book.key !in shelf.following ||
                    shelf.followHistory[book.key] !== history)) {
                reject("这条追更记录已变化，请重新选择。")
                return@LaunchedEffect
            }
            clearBookOverlays()
            openBook(book, notice = notice)
        }
        handledHomeResume = true
        onHomeResumeConsumed()
    }

    fun runWork(fallback: String, task: suspend () -> Unit) {
        scope.launch {
            novelResult(task).exceptionOrNull()?.let { problem = it.novelMessage(fallback) }
        }
    }

    val importPicker = rememberMultipleDocumentPicker { imports.selected(it, repair = false) }
    val repairPicker = rememberOpenDocumentPicker { imports.selected(listOfNotNull(it), repair = true) }
    val importReady by rememberUpdatedState(pageActive && resumed && libraryReady && !library.readUnavailable)
    fun ownsImport() = platformKind != PlatformKind.IOS && importReady && liveImportOrigin === importOrigin &&
        services.library.state.value.restoreEpoch == restoreEpoch
    fun chooseImport(expectedId: String? = null, fromDrive: Boolean = false) {
        if (!ownsImport() || imports.busy || importChoice != null) return
        imports.reportOpen = false
        importChoice = NovelImportChoice(expectedId, fromDrive)
    }
    fun acceptImport(choice: NovelImportChoice, drive: DriveBook?) {
        if (importChoice !== choice || choice.drive != (drive != null) || !ownsImport()) return
        importChoice = null
        val expectedId = choice.expectedId
        imports.choose(if (expectedId == null) importPicker else repairPicker, expectedId, drive, restoreEpoch,
            current = { liveImportOrigin === importOrigin && activeNow },
            failed = { message -> if (ownsImport() && problem == null) problem = message }) { book ->
            if (ownsImport() && drive?.isCurrent() != false && problem == null &&
                importChoice == null && !imports.reportOpen) {
                if (expectedId == null && tabName == NovelTab.SHELF.name && personalQuery == null &&
                    selection == null && reading == null && personalSheet == null &&
                    services.library.state.value.saved.any { it.key == book.key }) {
                    openBook(book)
                } else if (expectedId == book.id && selection?.book?.key == book.key && reading === readingTarget) {
                    retryDetail()
                    if (readingTarget != null) readerRetry++
                }
            }
        }
    }
    val recovering = imports.repairing
    val stopImport = imports.cancelAction()
    fun repairLocal(book: NovelBook) {
        if (liveImportOrigin !== importOrigin || !activeNow || selection?.book?.key != book.key ||
            book.sourceId != services.local.id) return
        if (recovering == book.id) stopImport?.invoke() else chooseImport(book.id)
    }
    fun repairLabel(book: NovelBook): String? = when {
        imports.repairing == book.id && imports.status?.canStop == false -> null
        imports.repairing == book.id -> "停止恢复"
        platformKind == PlatformKind.IOS || imports.busy || !libraryReady || library.readUnavailable -> null
        else -> "选择原件恢复"
    }
    fun repairMessage(book: NovelBook) = when {
        platformKind == PlatformKind.IOS -> "请在 Android 或 Windows 上用原件恢复本地副本。"
        imports.repairing == book.id -> imports.status?.summary ?: "正在核对原件、章节和阅读位置。"
        imports.busy -> "正在处理其他文件，完成后可重新选择本书原件。"
        library.readUnavailable -> "请先恢复本机阅读记录。"
        else -> "暂时无法核对本机副本。重新选择同一份 TXT 或 EPUB，保留阅读进度和书签。"
    }

    val selectTab: (NovelTab) -> Unit = { target ->
        // Re-selecting Discover leaves its nested reading list. Returning from
        // a book or stepping back through History keeps that list and its scroll.
        if (target == NovelTab.DISCOVER && target == tab) readingShelfRequested = false
        pendingBrowseSearch = 0
        query = ""
        committedQuery = ""
        collectionQuery = null
        historyBook = null
        tabName = target.name
    }
    LaunchedEffect(destinationRequest, requestedDestination, active) {
        if (!active || !pendingDestination || requestedDestination == null) return@LaunchedEffect
        consumedDestination = destinationRequest
        clearBookOverlays()
        reading = null
        selection = null
        selectTab(requestedDestination)
    }
    val currentDirectory by rememberUpdatedState(readingDirectory)
    val pageCurrent by rememberUpdatedState(pageActive)
    val canNavigate by rememberUpdatedState(pageActive && resumed)
    fun ownsReaderPosition() = opened?.session?.mayContinue(services.library.state.value) == true
    fun readerSourceCurrent() = offlineReader ||
        requestedVisit === visit && requestedAccount == accountGeneration(readingTarget?.book?.sourceId)
    val launchAdjacent: (NovelChapterTurn) -> Boolean = { proposed ->
        if (canNavigate && reading === readingTarget && currentVisit === visit && ownsReaderPosition() && readerWindow.isWindowFocused &&
            !dialogOpen && pendingTurn == null && currentDirectory === proposed.directory && ownsBookVisit() && readerSourceCurrent()) {
            pendingTurn = proposed
            true
        } else {
            if (proposed.choice == null && canNavigate && reading === readingTarget && !dialogOpen && !readerSourceCurrent())
                showPlatformMessage(browseContext, "账号或线路已变化，请返回目录后重新打开。")
            false
        }
    }
    val currentLaunch by rememberUpdatedState(launchAdjacent)
    val turn = pendingTurn
    fun installTurn(request: NovelChapterTurn, landing: NovelTurnLanding, restart: Boolean) {
        if (pendingTurn !== request || reading !== readingTarget || !ownsBookVisit() ||
            !pageCurrent || !restart && !canNavigate) return
        pendingTurn = null
        val next = landing.next
        val ready = next.opened ?: return
        if (!readerSourceCurrent() || !ownsReaderPosition() || currentDirectory !== request.directory ||
            !ready.session.committed.unchanged(services.currentBaseline(ready.session.location)) ||
            ready.session.issue.value != null ||
            (request.choice?.archive ?: next.archive)?.let { file -> file.downloadKey in services.downloads.value ||
                services.library.state.value.downloads.none { it === file } } == true) {
            problem = "目录、下载或阅读位置已变化，请重新选择。"
            return
        }
        turnDirectory = landing.fetched
        chosenVolume = next.volumeId
        reading = if (!restart) next else {
            // Restarting after an uncertain match never opts the user into audio or a dwell write.
            val start = NovelOpenedChapter(ready.ruler, 0, 0, ready.session, allowEntrySave = false)
            NovelReadingTarget(next.book, next.volumeId, next.chapter, next.entry, next.origin, start, next.archive)
        }
    }
    val turnFocused = turn != null && readerWindow.isWindowFocused
    LaunchedEffect(readingTarget, turn, pageActive, resumed, turnFocused, readingDirectory, sameReaderOwner) {
        val target = readingTarget ?: return@LaunchedEffect
        if (turn == null) return@LaunchedEffect
        if (!pageActive || !readerSourceCurrent() || !ownsReaderPosition() || turn.directory !== readingDirectory) {
            pendingTurn = null
            if (pageActive && resumed) {
                if (!readerSourceCurrent()) problem = "账号或线路已变化，请返回目录后重新打开。"
                else if (turn.directory !== readingDirectory) problem = "目录或离线章节已变化，已保留本章，请重新选择。"
            }
            return@LaunchedEffect
        }
        // A review owns its own window. Losing focus during loading instead withdraws the request.
        if (turn.review != null) return@LaunchedEffect
        if (!resumed || !turnFocused) {
            pendingTurn = null
            return@LaunchedEffect
        }
        val directory = turn.directory
        var nextVolume = target.volumeId
        var fetched: NovelTurnDirectory? = null
        fun ownsTurn() = reading === target && pendingTurn === turn && ownsBookVisit() && readerSourceCurrent() && ownsReaderPosition() &&
            currentDirectory === directory && canNavigate && readerWindow.isWindowFocused
        var expectedChapter = turn.retryChapter
        var expectedPoint = turn.displayed
        val result = novelReadResult {
            val chosen = turn.choice
            if (chosen != null) check(!turn.listen && chosen.blocked == null &&
                chosen.index == directory.chapterIndex + turn.direction &&
                directory.chapters.getOrNull(chosen.index) === chosen.chapter) {
                "目录已变化，请重新选择。"
            }
            val chapter = directory.chapters.getOrNull(directory.chapterIndex + turn.direction) ?: run {
                val neighbor = directory.volumes[directory.volumeIndex + turn.direction]
                nextVolume = neighbor.id
                val cached = turn.retryDirectory?.takeIf {
                    it.volumeId == neighbor.id && services.canReuseDirectory(it.receivedAt)
                }
                val chapters = when {
                    directory.offline -> neighbor.chapters
                    cached != null -> cached.chapters.also { fetched = cached }
                    else -> services.chapters(target.book, neighbor).also {
                        fetched = NovelTurnDirectory(neighbor.id, it)
                    }
                }
                ensureActive()
                if (!ownsTurn()) {
                    if (pendingTurn === turn) pendingTurn = null
                    throw CancellationException()
                }
                (if (turn.direction > 0) chapters.firstOrNull() else chapters.lastOrNull())
                    ?: error("这一卷没有可阅读的章节。")
            }
            val advertised = directory.adjacent(turn.direction)
            val sourceChapter = directory.chapters[directory.chapterIndex]
            check(!chapter.ambiguous && !sourceChapter.ambiguous && sourceChapter.locator == target.chapter.locator &&
                (advertised == null || advertised == chapter) &&
                (turn.retryChapter == null || turn.retryChapter == chapter) &&
                directory.volumes.count { it.id == nextVolume } == 1) {
                "卷章信息已变化或存在重复标识，请在目录中核对。"
            }
            val location = NovelReadingLocation(target.book.key, nextVolume, chapter.id)
            val archive = directory.archive[location]?.takeIf {
                it.book.sameReadingEdition(target.book) && it.chapter == chapter && it.downloadKey !in services.downloads.value
            }
            check(!directory.offline || archive != null) { "离线版本已变化，请在目录中重新选择。" }
            val baseline = services.currentBaseline(location)
            check((!turn.known || baseline.chapter == turn.displayed) &&
                (chosen == null || services.library.state.value.positionRevisions.chapters[location] == chosen.revision)) {
                "目标章节进度已变化，请重新选择。"
            }
            expectedChapter = chapter
            expectedPoint = baseline.chapter
            val entry = NovelEntry(observed = baseline)
            // A picker entry advertised as downloaded is a choice of that exact
            // copy. Losing it must not silently retry online or change catalogue mode.
            val selectedFile = chosen?.archive
            if (selectedFile != null) check(selectedFile.location == location &&
                selectedFile.chapter.locator == chapter.locator && selectedFile.book.sameReadingEdition(target.book) &&
                selectedFile.downloadKey !in services.downloads.value && (archive == null || selectedFile === archive)) {
                "所选离线副本已变化，请重新选择。"
            }
            val ready = loadChapter(target.book, nextVolume, chapter, entry, selectedFile ?: archive)
            val next = NovelReadingTarget(target.book, nextVolume, chapter, entry, target.origin,
                ready, archive, listen = turn.listen)
            NovelTurnLanding(next, fetched)
        }
        ensureActive()
        if (!ownsTurn()) {
            if (pendingTurn === turn) pendingTurn = null
            return@LaunchedEffect
        }
        result.onSuccess { landing ->
            val next = landing.next
            val ready = checkNotNull(next.opened)
            val conflict = ready.session.issue.value
            if (conflict != null) {
                pendingTurn = null
                problem = (conflict.refusal ?: "目标进度已变化。") + " 已保留当前章，请在目录核对。"
            } else if (ready.warning == null) installTurn(turn, landing, restart = false)
            else {
                val volumeTitle = directory.neighbour(turn.direction)?.title.orEmpty()
                turn.landing = landing
                turn.review = NovelResumeReview(listOf(volumeTitle, next.chapter.title)
                    .filter { it.isNotBlank() }.joinToString(" · "), ready.warning, ready.session.committed.chapter)
            }
        }.onFailure {
            pendingTurn = null
            val network = it.novelConnectionFailure()
            val retryAt = it.novelRetryAt()
            val checkAccount = it.needsNovelAccount(target.book.sourceId)
            if (!directory.offline && target.book.sourceId != services.local.id &&
                (network || checkAccount || retryAt != null || it is NovelReadInterrupted)) {
                // Retrying the read is not permission to restart narration.
                val retry = NovelChapterTurn(directory, turn.direction, false, expectedPoint,
                    turn.known || expectedChapter != null, fetched, expectedChapter, turn.choice)
                turnFailure = NovelTurnFailure(retry, it.novelReadMessage("章节加载失败"), network, retryAt, checkAccount)
            } else {
                problem = if (target.book.sourceId == services.local.id)
                    "目标章节暂时无法打开。已保留当前页面，可在作品目录选择原件恢复。"
                else it.novelReadMessage("章节加载失败")
            }
        }
    }
    NovelResumeDialog(turn?.review, cancel = {
        if (pendingTurn === turn) pendingTurn = null
    }, restart = { shown ->
        if (turn != null && turn.review === shown) turn.landing?.let { installTurn(turn, it, restart = true) }
    })

    fun queueChapters(book: NovelBook, fromVolume: String, selected: List<NovelChapter>) {
        if (services.downloadNotice.value == NovelDownloadQueue.QUEUE_UNAVAILABLE) {
            problem = "下载队列暂时不可用，请在下载页重新读取。"
            return
        }
        val source = onlineDetail?.takeIf { it.book.key == book.key && volume?.id == fromVolume && !offlineDirectory }
        if (selected.any { it.ambiguous } || source != null &&
            (!source.book.sameReadingEdition(book) || source.volumes.count { it.id == fromVolume } != 1)) {
            problem = "卷章标识重复或版本已变化，请从最新目录重新选择。"
            return
        }
        val index = source?.volumes?.indexOfFirst { it.id == fromVolume } ?: -1
        services.downloadVolume(book, fromVolume, selected, index, volume?.takeIf { source != null }?.copy(chapters = chapters))
    }
    val requestDownload: (NovelBook, String, NovelChapter) -> Unit = { book, fromVolume, chapter ->
        val key = NovelChapterKey(book.key, fromVolume, chapter.id)
        val job = services.downloads.value[key]
        val file = storedFiles.firstOrNull { it.downloadKey == key } ?: library.damaged.firstOrNull { it.downloadKey == key }
        when {
            file != null && (!file.book.sameReadingEdition(book) || file.chapter.locator != chapter.locator) ||
                job != null && (!job.book.sameReadingEdition(book) || job.chapter.locator != chapter.locator ||
                    job.issue == NovelTransferIssue.CONFLICT) ->
                problem = "同号章节的地址已变化。请先在下载页核对原件，不会覆盖已有文件。"
            job == null -> queueChapters(book, fromVolume, listOf(chapter))
            job.volumeId != fromVolume -> Unit
            job.retryAt != null && job.retryAt > monotonicTimeMillis() ->
                problem = "来源仍在限制请求，请于 ${novelRetryTime(job.retryAt)} 后重试。"
            job.status == NovelDownloadStatus.PAUSED -> services.changeDownloads(NovelDownloadCommand.RESUME, listOf(job))
            job.status == NovelDownloadStatus.FAILED -> services.changeDownloads(NovelDownloadCommand.RETRY, listOf(job))
            else -> Unit
        }
    }

    val artworkAttached = fetchActive && (sameReaderOwner || offlineReader)
    NovelWorkspaceBody(artworkAttached,
        Modifier.fillMaxSize().then(if (readingTarget != null || selection != null)
            Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 1f)) else Modifier)) {
        if (preparingEntry) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                QuietLoading(if (openingFromHome) "正在核对作品" else "正在切换书库")
            }
        } else if (readingTarget != null) {
            val target = readingTarget
            if (opened == null) {
                val damaged = if (offlineReader && documentResult?.isFailure == true &&
                    transferNotice != NovelDownloadQueue.QUEUE_UNAVAILABLE) library.damaged.firstOrNull {
                    it === target.archive && !it.chapter.locked && it.book.sourceId != services.local.id &&
                        it.downloadKey !in transfers
                } else null
                val localFailure = !offlineReader && target.book.sourceId == services.local.id && documentResult?.isFailure == true
                val failure = documentResult?.exceptionOrNull()
                val checkAccount = requestedVisit === visit && failure.needsNovelAccount(target.book.sourceId)
                val network = remember(target, failure) {
                    target.book.sourceId != services.local.id && !offlineReader && failure.novelConnectionFailure()
                }
                val retryNumber = readerRetry
                val baseline = target.entry.observed
                val location = remember(target) { NovelReadingLocation(target.book.key, target.volumeId, target.chapter.id) }
                val canWait = network && grant == null && baseline != null && !dialogOpen &&
                    pageActive && resumed && readerWindow.isWindowFocused && requestedVisit === visit &&
                    requestedAccount == accountGeneration(target.book.sourceId)
                val returnLabel = if (target.origin == NovelReaderOrigin.OFFLINE) "返回下载" else "返回目录"
                key(target, failure, requestedVisit) { NovelWorkStatus(target.chapter.title, when {
                    localFailure -> repairMessage(target.book)
                    failure != null && requestedVisit !== visit && !offlineReader -> "账号或线路已变化，请确认后重新读取。"
                    else -> failure?.novelReadMessage("正文加载失败")
                }, retryAt = bodyRetryAt.takeIf { requestedVisit === visit },
                    network = network, offlineCount = archiveFiles.size,
                    request = if (canWait) retryNumber.toLong() else null,
                    onReconnect = { ticket ->
                        // A one-shot grant is for this read, not a delayed turn,
                        // a new account, a new cursor, narration or a dwell save.
                        if (canWait && ticket == retryNumber.toLong() && retryNumber == readerRetry &&
                            reading === target && ownsBookVisit() && canNavigate && readerWindow.isWindowFocused &&
                            requestedVisit === currentVisit && documentResult?.exceptionOrNull() === failure &&
                            requestedAccount == accountGeneration(target.book.sourceId) &&
                            baseline != null && baseline.unchanged(services.currentBaseline(location))) {
                            val entry = target.entry
                            reading = NovelReadingTarget(target.book, target.volumeId, target.chapter,
                                NovelEntry(entry.position, entry.checkpoint, baseline, entry.restart, allowEntrySave = false),
                                target.origin, reconnect = NovelGrantedRead(visit, requestedAccount, retryNumber))
                        }
                    },
                    onOffline = if (!offlineReader && archiveFiles.isNotEmpty()) ::viewDownloads else null,
                    onBack = ::goBack, onRetry = {
                        if (ownsBookVisit() && reading === target && readerRetry == retryNumber &&
                            documentResult?.exceptionOrNull() === failure && failure != null) {
                            if (localFailure) repairLocal(target.book)
                            else if (checkAccount) personalSheet = NovelPersonalSheet.WORK_ACCOUNT
                            else if (!offlineReader) readerRetry++
                            else {
                                if (damaged != null && damaged.downloadKey !in services.downloads.value &&
                                    services.library.state.value.damaged.any { it === damaged })
                                    services.repairDownloads(listOf(damaged))
                                if (target.origin == NovelReaderOrigin.OFFLINE) goBack() else reading = null
                            }
                        }
                    }, actionLabel = when {
                        localFailure -> repairLabel(target.book)
                        checkAccount -> "核对文库账号"
                        damaged != null -> "补下本章并$returnLabel"
                        offlineReader -> returnLabel
                        else -> "重试"
                    }) }
            } else if (needsRestart) {
                NovelWorkStatus(target.chapter.title, opened.warning,
                    onBack = ::goBack, onRetry = { restartChapter = true }, actionLabel = "从本章开头读")
            } else {
                val readableDirectory = readingDirectory.takeIf { sameReaderOwner || offlineReader }
                val previous = chapterAction(services, target, readableDirectory, -1, launchAdjacent)
                val next = chapterAction(services, target, readableDirectory, 1, launchAdjacent)
                val choices = readableDirectory?.let { directory ->
                    remember(target, directory) {
                        val name = directory.volumes[directory.volumeIndex].title
                        NovelReaderChapters(name, directory.chapterIndex, directory.offline, target.book,
                            target.volumeId, directory.chapters, services::readingSnapshot) { choice ->
                            val delta = choice.index - directory.chapterIndex
                            delta != 0 && choice.blocked == null &&
                                directory.chapters.getOrNull(choice.index) === choice.chapter &&
                                currentLaunch(NovelChapterTurn(directory, delta, false, choice.point, true, choice = choice))
                        }
                    }
                }
                val trackingState by tracking.state.collectAsState()
                val canComplete = remember(trackingState, target.book.key, target.volumeId, target.chapter.id) {
                    tracking.canAutoCompleteChapter(target.book.key, target.volumeId, target.chapter.id)
                }
                val bookmarks = library.bookmarks
                val chapterMarks = rememberNovelProjection(bookmarks.size, bookmarks, target) { worker ->
                    buildMap<Int, NovelBookmark> {
                        for ((index, mark) in bookmarks.withIndex()) {
                            if (index % 128 == 0) worker?.ensureActive()
                            if (mark.volumeId == target.volumeId && mark.chapter.id == target.chapter.id &&
                                mark.chapter.locator == target.chapter.locator && mark.book.sameReadingEdition(target.book))
                                put(mark.blockIndex, mark)
                        }
                    }
                }
                val downloadKey = NovelChapterKey(target.book.key, target.volumeId, target.chapter.id)
                val chapterJob = transfers[downloadKey]
                val archived = remember(storedFiles, downloadKey, target) {
                    storedFiles.any { it.downloadKey == downloadKey && it.book.sameReadingEdition(target.book) &&
                        it.chapter.locator == target.chapter.locator }
                }
                val readerReady by rememberUpdatedState(pageActive && !dialogOpen && lifecycleState.isAtLeast(Lifecycle.State.RESUMED))
                fun ownsChapter() = readerReady && reading === target && services.library.state.value.restoreEpoch == restoreEpoch
                val savedLanding = remember(saveIssue, opened.session) {
                    saveIssue?.landing(opened.session.location, opened.document)
                }
                fun useSaved(issue: NovelSaveIssue) {
                    val saved = savedLanding ?: return
                    val reviewed = issue.changed ?: return
                    val session = opened.session
                    if (!ownsChapter() || session.issue.value !== issue || issue.saving.value || pendingTurn != null) return
                    val state = services.library.state.value
                    if (state.readUnavailable || !offlineReader && (requestedVisit !== currentVisit ||
                            requestedAccount != accountGeneration(target.book.sourceId)) ||
                        target.archive?.let { file -> state.downloads.none { it === file } } == true) {
                        showPlatformMessage(browseContext, "版本或来源已变化，请返回目录核对。")
                        return
                    }
                    val latest = services.currentBaseline(session.location)
                    if (!reviewed.unchanged(latest)) {
                        session.issue.compareAndSet(issue, session.conflict(latest))
                        showPlatformMessage(browseContext, "阅读位置再次变化，请重新核对。")
                        return
                    }
                    // Replace the cursor owner as well as the initial list position. The old
                    // inspector's disposal cannot save, and the new body never requests audio
                    // or promotes the chosen position merely because the reader stays open.
                    val fresh = NovelReadingSession(session.location, reviewed, target.book, target.chapter)
                    val restored = NovelOpenedChapter(opened.ruler, saved.point.blockIndex, saved.offset, fresh,
                        allowEntrySave = false)
                    reading = NovelReadingTarget(target.book, target.volumeId, target.chapter,
                        NovelEntry(checkpoint = saved.point, observed = reviewed, allowEntrySave = false),
                        target.origin, restored, target.archive)
                }
                key(target, opened.session) { NovelReaderPane(
                    readingClock = remember(services, opened.session) { services.readingClock(opened.session) },
                    bookTitle = target.book.title, chapterTitle = target.chapter.title, document = opened.document,
                    prepared = opened.ruler,
                    active = readerReady,
                    sourceId = target.book.sourceId,
                    onChapterRead = if (canComplete && saveIssue == null) ({
                        if (ownsChapter() && opened.session.ownsPosition(services.library.state.value))
                            tracking.completeChapter(target.book.key, target.volumeId, target.chapter.id)
                    }) else null,
                    position = if (restartChapter) 0 else opened.position,
                    textOffset = if (restartChapter) 0 else opened.offset,
                    allowEntrySave = !restartChapter && opened.allowEntrySave,
                    saveIssue = saveIssue,
                    onUseSaved = if (savedLanding == null) null else ::useSaved,
                    ownsPosition = { ownsChapter() && ownsReaderPosition() },
                    // The disposal checkpoint still belongs to the outgoing chapter.
                    onPosition = { block, offset, retry ->
                        if (block !in opened.document.blocks.indices || retry != null && !ownsChapter()) false
                        else {
                            val anchor = NovelTextAnchor.capture(opened.document.blocks[block], offset)
                            services.saveProgress(opened.session, target.book, target.volumeId, target.chapter, block, anchor, retry)
                        }
                    },
                    onBack = { if (ownsChapter()) goBack() }, onDirectory = {
                        if (ownsChapter()) {
                            if (offlineReader) archiveMode = true
                            directoryTarget = target.volumeId to target.chapter.id
                            reading = null
                        }
                    },
                    onOpenEditions = if (current != null && current.book.key == target.book.key &&
                        availableEditions.size > 1 && !offlineReader) ({
                        if (ownsChapter() && selection === current && pendingTurn == null &&
                            liveEditions == availableEditions) sourceSheetOwner = target.book.key
                    }) else null,
                    onLayerBackChange = {
                        // Opening an inspector or illustration is a new reading intent.
                        if (it != null) pendingTurn = null
                        bookBack = it
                    },
                    onPrevious = previous, onNext = next,
                    chapters = choices, loadingChoice = turn?.choice?.chapter?.title,
                    startListening = { target.takeListeningIntent() && ownsChapter() && ownsReaderPosition() },
                    loadingChapterDirection = turn?.direction ?: 0,
                    offlineDirectory = readingDirectory?.offline == true,
                    onDownload = {
                        if (ownsChapter() && requestedVisit === currentVisit &&
                            services.downloads.value[downloadKey] === chapterJob)
                            requestDownload(target.book, target.volumeId, target.chapter)
                    },
                    canDownload = !offlineReader && requestedVisit === visit && target.book.sourceId != services.local.id &&
                        !archived && !target.chapter.ambiguous && !target.chapter.locked &&
                        (chapterJob == null || chapterJob.volumeId == target.volumeId && !chapterJob.isActive),
                    bookmarkedPositions = chapterMarks?.keys.orEmpty(),
                    onBookmark = if (chapterMarks == null) null else ({ index, marked ->
                        // A late button release or LAN replacement must not remove a
                        // different chapter's bookmark, even at an identical block.
                        if (ownsChapter() && opened.document.blocks.getOrNull(index) is NovelBlock.Text) {
                            val original = chapterMarks[index]
                            runWork("无法保存书签") {
                                if (marked) services.library.setBookmark(target.book, target.volumeId, target.chapter, index, true, restoreEpoch)
                                else if (original != null) services.library.removeBookmark(original, restoreEpoch)
                            }
                        }
                    }),
                    findRequest = findRequest,
                ) }
                // Stay in the reader's window to preserve focus, scroll and the
                // original session. Recovery does not rerun the completion action.
                val failed = turnFailure
                if (failed != null && pageActive) {
                    val retry = failed.retry
                    val nextLabel = if (retry.choice != null) "所选章节" else if (retry.direction > 0) "下一章" else "上一章"
                    val same = readingDirectory === retry.directory
                    val stay: () -> Unit = { if (turnFailure === failed) turnFailure = null }
                    Surface(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(screenFitContentInsets())
                        .padding(12.dp).widthIn(max = 420.dp).heightIn(max = LocalMangaWindow.current.panelHeight),
                        shape = MaterialTheme.shapes.extraLarge, tonalElevation = 5.dp, shadowElevation = 6.dp) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            NovelReadingRecovery(
                                title = "未能打开$nextLabel",
                                error = if (same) failed.error else "目录已变化，请重新选择。当前页已保留。",
                                network = same && failed.network, actionLabel = when {
                                    !same -> null
                                    failed.checkAccount -> "核对文库账号"
                                    else -> "重试$nextLabel"
                                },
                                onRetry = {
                                    if (turnFailure === failed && reading === target && canNavigate && ownsBookVisit() &&
                                        readerWindow.isWindowFocused && currentDirectory === retry.directory) {
                                        turnFailure = null
                                        if (failed.checkAccount) personalSheet = NovelPersonalSheet.WORK_ACCOUNT
                                        else pendingTurn = retry
                                    }
                                },
                                offlineCount = archiveFiles.size,
                                onOffline = { if (turnFailure === failed) viewDownloads() },
                                onStay = stay,
                                retryAt = failed.retryAt,
                            )
                        }
                    }
                }
            }
        } else if (current != null) {
            val openSources: (() -> Unit)? = if (!archiveMode && availableEditions.size > 1) ({
                if (activeNow && selection === current && reading == null) sourceSheetOwner = current.book.key
            }) else null
            if (detail != null) saveable.SaveableStateProvider(
                (if (archiveMode) "archive/" else "detail/") + detail.book.sourceId + "/" + detail.book.id
            ) {
                val resume = resumableBooks[detail.book.key]?.takeIf {
                    detail.book.acceptsEditionPosition(it) && (!archiveMode || archiveFiles[it.location]?.matches(it) == true)
                }
                val otherResume = if (archiveMode || resume != null || availableEditions.size < 2) null else
                    remember(availableEditions, detail.book, resumableBooks) {
                        availableEditions.mapNotNull { edition ->
                            if (edition.key == detail.book.key) null else resumableBooks[edition.key]?.takeIf {
                                detail.book.workIdentity.author.isNotBlank() && edition.workIdentity.author.isNotBlank() &&
                                    edition.acceptsEditionPosition(it) && detail.book.compatibleWith(it.book)
                            }
                        }.maxByOrNull { it.updatedAt }
                    }
                val directoryRows = remember(directoryToken) { chapters.associateBy(NovelChapter::id) }
                val workTransfers = remember(transfers, detail.book, volumeId, directoryToken) {
                    transfers.filter { (key, task) -> task.volumeId == volumeId &&
                        directoryRows[key.chapterId]?.locator == task.chapter.locator && task.book.sameReadingEdition(detail.book) }
                }
                val offline = remember(archiveFiles, directoryToken, detail.book) {
                    archiveFiles.values.asSequence().filter {
                        it.volumeId == volumeId && it.book.sameReadingEdition(detail.book) &&
                            directoryRows[it.chapter.id]?.locator == it.chapter.locator
                    }
                        .mapTo(mutableSetOf()) { it.chapter.id }
                }
                val damaged = remember(library.damaged, storedFiles, transfers.keys, workTransfers.keys, offline,
                    directoryToken, detail.book) {
                    buildMap {
                        library.damaged.forEach {
                            if (it.book.key == detail.book.key && it.volumeId == volumeId && it.chapter.id in directoryRows)
                                put(it.chapter.id, if (it.book.sameReadingEdition(detail.book) &&
                                    directoryRows[it.chapter.id]?.locator == it.chapter.locator) "离线文件不完整"
                                else NOVEL_ARCHIVE_CONFLICT)
                        }
                        storedFiles.forEach {
                            if (it.volumeId == volumeId &&
                                it.chapter.id in directoryRows && it.chapter.id !in offline)
                                put(it.chapter.id, NOVEL_ARCHIVE_CONFLICT)
                        }
                        transfers.keys.forEach { key ->
                            if (key.book == detail.book.key && key.volumeId == volumeId && key.chapterId in directoryRows &&
                                key !in workTransfers) put(key.chapterId, NOVEL_ARCHIVE_CONFLICT)
                        }
                    }
                }
                val records = rememberNovelDetailRecords(detail.book, library, recent, services)
                val offlineCounts = remember(archiveFiles) { archiveFiles.values.groupingBy { it.volumeId }.eachCount() }
                val intent = chosenVolume
                fun ownsDirectory() = ownsBookVisit() && reading == null &&
                    liveDirectory === directoryToken && chosenVolume == intent
                val explicitVolume = intent != null && intent == volumeId
                val volumeResume = if (volumeId != null && resume?.volumeId != volumeId)
                    remember(records, volumeId, directoryRows, offline, detail.book) {
                        // The position queue prepends the newest unsaved cursor. Only
                        // choose a chapter this specific live volume can still open.
                        records?.byVolume?.get(volumeId)?.values?.firstOrNull { point ->
                            val row = directoryRows[point.chapter.id]
                            row != null && detail.book.sameReadingEdition(point.book) &&
                                row.locator == point.chapter.locator && (!row.locked || row.id in offline)
                        }
                    } else null
                fun ownsChapter(chapter: NovelChapter) = ownsDirectory() && directoryRows[chapter.id] == chapter
                // Provider detail responses sometimes omit the artwork and byline already
                // present on the search result. Keep them for display only, never as locators.
                val displayDetail = remember(detail, current.book) {
                    val book = detail.book
                    val seed = current.book
                    if (!seed.sameReadingEdition(book)) detail else detail.copy(book = book.copy(
                        title = book.title.ifBlank { seed.title }, author = book.author.ifBlank { seed.author },
                        aliases = (book.aliases + seed.aliases).distinctBy(::novelComparisonText).take(6),
                        cover = book.cover.ifBlank { seed.cover }, summary = book.summary.ifBlank { seed.summary },
                        latest = book.latest.ifBlank { seed.latest }, updated = book.updated.ifBlank { seed.updated },
                    ))
                }
                val editionTitles = remember(availableEditions, current.book, displayDetail.book) {
                    val title = displayDetail.book.title.trim()
                    (displayDetail.book.aliases +
                        availableEditions.filter { it.key != current.book.key }.map { it.title.trim() })
                        .filter { it.isNotBlank() && it != title }.distinctBy(::novelComparisonText)
                }
                val held = remember(shelfIndex, library.saved, detail.book) {
                    if (shelfIndex != null) shelfIndex.owners[detail.book.key]?.takeIf { it.sameReadingEdition(detail.book) }
                    else library.saved.firstOrNull { it.sameReadingEdition(detail.book) }
                }
                val detailError = detailResult?.exceptionOrNull()?.takeUnless { archiveMode }?.novelReadMessage("作品加载失败")
                val volumeError = chapterResult?.exceptionOrNull()?.takeUnless { archiveMode }?.novelReadMessage("目录加载失败")
                val pendingDetail = !archiveMode && (detailResult == null || (!libraryReady && volume == null))
                val pendingRows = !usingOffline && volume != null && chapterResult == null && detailError == null
                val local = detail.book.sourceId == services.local.id
                val failure = (detailError ?: volumeError)?.let { if (local) repairMessage(detail.book) else it }
                val checkAccount = !archiveMode && (detailResult?.exceptionOrNull() ?: chapterResult?.exceptionOrNull())
                    .needsNovelAccount(detail.book.sourceId)
                val retryLabel = when {
                    local -> repairLabel(detail.book)
                    checkAccount -> "核对文库账号"
                    else -> "重试"
                }
                fun restoreDirectory() {
                    if (!ownsDirectory()) return
                    archiveMode = false
                    if (detailResult?.isFailure == true || onlineDetail?.volumes?.isEmpty() == true) retryDetail()
                }
                val shownFavorite = remoteFavorite
                NovelDetailPane(
                    detail = displayDetail, sourceCount = availableEditions.size, openVolume = volumeId, chapters = chapters,
                    editionTitles = editionTitles,
                    chapterLoading = chapters.isEmpty() && (pendingDetail || pendingRows),
                    directoryRefreshPending = pendingDetail || pendingRows,
                    chapterError = failure?.takeIf { chapters.isEmpty() },
                    refreshError = failure?.takeIf { chapters.isNotEmpty() },
                    networkFailure = !local && !archiveMode &&
                        (detailResult?.exceptionOrNull() ?: chapterResult?.exceptionOrNull()).novelConnectionFailure(),
                    archiveMode = archiveMode, archiveCount = archiveFiles.size,
                    onViewDownloads = if (!archiveMode && archiveFiles.isNotEmpty() &&
                        (archiveFiles.size > offline.size || failure != null || pendingDetail || pendingRows)) ({
                        if (ownsDirectory()) viewDownloads()
                    }) else null,
                    retryLabel = retryLabel,
                    retryAt = if (archiveMode || local) null else if (detailError != null) detailRetryAt else volumeRetryAt,
                    records = records, offlineCounts = offlineCounts, onOpenBookmark = { chapter, mark ->
                        if (volumeId != null && ownsChapter(chapter)) {
                            val latest = services.library.state.value
                            val available = !chapter.locked || latest.downloads.any {
                                it.book.sameReadingEdition(detail.book) && it.volumeId == volumeId && it.chapter.id == chapter.id &&
                                    it.chapter.locator == chapter.locator
                            }
                            if (!available || mark !in latest.bookmarks || !mark.book.sameReadingEdition(detail.book) ||
                                chapter.locator != mark.chapter.locator ||
                                mark.volumeId != volumeId || mark.chapter.id != chapter.id || mark.blockIndex < 0)
                                problem = "这枚书签已变化或章节暂不可读，请重新选择。"
                            else read(detail.book, volumeId, chapter, mark.blockIndex)
                        }
                    },
                    explicitVolume = explicitVolume, volumeResume = volumeResume,
                    offlineDirectory = offlineDirectory, offlineVolumesOnly = usingOffline,
                    onRetryDirectory = when {
                        archiveMode -> ::restoreDirectory
                        checkAccount -> ({ if (ownsDirectory()) personalSheet = NovelPersonalSheet.WORK_ACCOUNT })
                        local && failure != null -> ({ if (ownsDirectory()) repairLocal(detail.book) })
                        detailError != null || usingOffline && detailResult != null -> ({ if (ownsDirectory()) retryDetail() })
                        volumeError != null || !usingOffline && offlineDirectory && chapterResult != null ->
                            ({ if (ownsDirectory()) retryVolume() })
                        else -> null
                    },
                    saved = held != null, following = held != null && detail.book.key in library.following,
                    resume = resume, otherResume = otherResume, downloaded = if (local) directoryRows.keys else offline,
                    downloading = workTransfers.filterValues { it.isActive }.keys.mapTo(mutableSetOf()) { it.chapterId },
                    localEdition = local,
                    onBack = ::goBack, backdrop = bookBackdrop, onOpenSources = openSources,
                    onLayerBackChange = { bookBack = it },
                    sourceSheetOpen = sourceSheetOwner == current.book.key,
                    canRestoreFocus = pageActive && !dialogOpen && lifecycleState.isAtLeast(Lifecycle.State.RESUMED),
                    onVolume = { next ->
                        if (ownsDirectory() && detail.volumes.any { it.id == next }) {
                            chosenVolume = next
                            if (directoryTarget?.first != next) directoryTarget = null
                        }
                    },
                    onRead = { chapter, expected ->
                        if (volumeId != null && ownsChapter(chapter)) {
                            val location = NovelReadingLocation(detail.book.key, volumeId, chapter.id)
                            val point = services.currentBaseline(location).chapter
                            if (point != expected || point != null && (!point.book.sameReadingEdition(detail.book) ||
                                point.chapter.locator != chapter.locator)) {
                                problem = "本章记录或正文位置已变化，请重新选择章节或从头阅读。"
                            } else read(detail.book, volumeId, chapter, checkpoint = point)
                        }
                    },
                    onResume = {
                        if (ownsDirectory() && resume != null) {
                            val point = services.currentBaseline(resume.location).recent
                            if (point != resume) problem = "上次阅读位置已变化，请重新选择。"
                            else resumeBook(detail.book.key, resume)
                        }
                    },
                    onRestart = { chapter ->
                        if (volumeId != null && records != null && ownsChapter(chapter)) {
                            val location = NovelReadingLocation(detail.book.key, volumeId, chapter.id)
                            val point = services.currentBaseline(location).chapter
                            if (point != records.byVolume[volumeId]?.get(chapter.id))
                                problem = "本章记录已变化，请重新选择。"
                            else read(detail.book, volumeId, chapter, position = 0, restart = true)
                        }
                    },
                    directoryChapter = directoryTarget?.takeIf { it.first == volumeId }?.second,
                    matchedChapter = matchedChapter,
                    noticeChapter = noticeChapter,
                    onDirectoryLocated = { directoryTarget = null },
                    onDownload = { chapter ->
                        if (volumeId != null && ownsChapter(chapter)) {
                            val key = NovelChapterKey(detail.book.key, volumeId, chapter.id)
                            if (workTransfers[key] === services.downloads.value[key]) requestDownload(detail.book, volumeId, chapter)
                        }
                    },
                    onSave = { runWork("无法保存书架") {
                        services.library.setSaved(detail.book, held == null, restoreEpoch)
                    } },
                    onFollow = {
                        val adding = detail.book.key !in library.following
                        val fetched = detailResult?.getOrNull()
                        val tail = fetched?.volumes?.lastOrNull()
                        val rows = if (tail?.id == volumeId && chapterResult?.isSuccess == true && !offlineDirectory)
                            chapters else tail?.chapters.orEmpty()
                        runWork("无法保存追更") {
                            // Use only the directory already opened by the user. A sparse
                            // catalogue will establish its baseline on the first manual check.
                            val baseline = if (adding && fetched != null && tail != null && rows.isNotEmpty())
                                withContext(Dispatchers.Default) {
                                    runCatching { fetched.observeFollow(tail, rows.directoryChapters(), null) }.getOrNull()
                                } else null
                            if (selection === current && activeNow && reading == null)
                                services.library.setFollowing(detail.book, adding, restoreEpoch, baseline)
                        }
                    },
                    remoteFavorite = shownFavorite,
                    remoteFavoriteLoading = remoteFavoriteLoading,
                    remoteFavoriteRequiresLogin = copyRejected,
                    onRemoteFavorite = if (!archiveMode && detail.book.sourceId == "copy" && copyUsername != null && detail.book.remoteUuid.isNotBlank()) ({
                        val repo = services.copyAccount
                        fun ownsFavorite() = activeNow && selection === current && reading == null &&
                            repo.ownsShelfDisplaySession(copyUsername, copyVersion) &&
                            route == DownloadRoutingStore.sourceRevision("copy")
                        if (ownsFavorite() && copyRejected && repo.access.value == CopySessionAccess.REJECTED) {
                            onOpenCopyAccount()
                        } else if (ownsFavorite() && !copyRejected && !remoteFavoriteLoading && remoteFavorite == shownFavorite) {
                            val known = shownFavorite
                            remoteFavoriteLoading = true
                            remoteFavorite = null
                            scope.launch {
                                try {
                                    // The first explicit action reads only. A write returns
                                    // whether readback matched, not the new favorite value.
                                    val result = novelResult {
                                        check(ownsFavorite() && repo.access.value != CopySessionAccess.REJECTED)
                                        if (known == null) repo.novelFavorite(detail.book.id)
                                        else {
                                            val target = !known
                                            copyVisit?.shelf?.invalidate()
                                            val confirmed = repo.setNovelFavorite(detail.book.id, detail.book.remoteUuid, target) {
                                                withContext(Dispatchers.Main.immediate) {
                                                    check(ownsFavorite() && repo.access.value != CopySessionAccess.REJECTED)
                                                }
                                            }
                                            check(confirmed)
                                            target
                                        }
                                    }
                                    if (ownsFavorite()) {
                                        remoteFavorite = result.getOrNull()
                                        if (result.isFailure) problem = repo.access.value.takeIf { it.needsAttention }?.detail
                                            ?: "未能核对拷贝云收藏，请重新查看。本机书架未更改。"
                                    }
                                } finally { remoteFavoriteLoading = false }
                            }
                        }
                    }) else null,
                    onOpenComments = if (!archiveMode && detail.book.sourceId == "copy" && detail.book.remoteUuid.isNotBlank()) ({
                        discussion = detail.book
                    }) else null,
                    onOpenTracking = if (volume == null) null else ({ trackingBook = detail.book }),
                    findRequest = findRequest,
                    sourceLabel = services::label,
                    onRetryVolume = {
                        if (ownsDirectory()) {
                            if (archiveMode) restoreDirectory()
                            else if (checkAccount) personalSheet = NovelPersonalSheet.WORK_ACCOUNT
                            else if (local) repairLocal(detail.book)
                            else if (detailError != null || detail.volumes.isEmpty()) retryDetail() else retryVolume()
                        }
                    },
                    downloadErrors = damaged + workTransfers.mapNotNull { (key, job) ->
                        (if (job.issue == NovelTransferIssue.CONFLICT) NOVEL_ARCHIVE_CONFLICT else
                            job.error ?: "下载已暂停".takeIf { job.status == NovelDownloadStatus.PAUSED })?.let { key.chapterId to it }
                    }.toMap(),
                    onDownloadVolume = if (local) null else ({ requested ->
                        if (volumeId != null && !offlineDirectory && ownsDirectory() && requested.isNotEmpty() &&
                            requested.all { directoryRows[it.id] == it })
                            queueChapters(detail.book, volumeId, requested)
                    }),
                )
            }
        } else if (tab.feed != null) {
            saveable.SaveableStateProvider("browse/" + tab.name) {
                val browse = recentShelf ?: if (typedQuery == requestQuery && !readingShelf) catalogue.presentation(selectedVersions)
                    else NovelBrowseState(pending = selectedVersions.keys)
                val continueFromFeed by rememberUpdatedState<(NovelBookKey, NovelCheckpoint) -> Unit> { row, point ->
                    val key = point.book.key
                    val editions = if (!readingShelf && ownsCatalogue()) catalogue.groupFor(key) else null
                    val represented = if (readingShelf) {
                        showRecent && recentShelf?.groups?.any { it.first().sameReadingEdition(point.book) } == true
                    } else editions?.let { group ->
                        group.firstOrNull()?.key == row && group.any { it.sameReadingEdition(point.book) }
                    } == true
                    if (active && represented && selection == null && resumableBooks[key] == point)
                        resumeBook(key, point, allowEntrySave = row == key, editions = editions.orEmpty())
                }
                val savedEditions = if (library.readUnavailable) emptyMap() else shelfIndex?.owners
                val positionsReady = libraryReady && indexed != null && (readingShelf || savedEditions != null)
                val canAdd = positionsReady && !library.readUnavailable && !readingShelf
                val pickShelf = if (canAdd && tab == NovelTab.DISCOVER && typedQuery.isEmpty()) library.saved else emptyList()
                val quickRead = remember(catalogue, selectedVersions, readingShelf, resumableBooks, savedEditions, pickShelf, canAdd, browseContext, restoreEpoch) {
                    NovelBrowseReading(resumableBooks, savedEditions.orEmpty(), savedBooks = pickShelf,
                        inspect = services::currentBaseline, add = if (canAdd) ({ offered ->
                        if (activeNow && selection == null && reading == null && ownsCatalogue()) {
                            val edition = catalogue.groupFor(offered.key)?.firstOrNull()
                            if (edition != null && edition.sameReadingEdition(offered) && edition.sourceId != services.local.id) {
                                runWork("加入书架失败") {
                                    services.library.addFromCatalogue(edition, restoreEpoch)
                                    val latest = services.library.state.value
                                    if (activeNow && !latest.readUnavailable && latest.restoreEpoch == restoreEpoch) {
                                        val held = latest.saved.firstOrNull { it.key == edition.key }
                                        if (held != null) showPlatformMessage(browseContext,
                                            if (held.sameReadingEdition(edition)) "已加入书架 · ${services.label(edition.sourceId)}"
                                            else "书架已有同号旧版，已保留原记录。")
                                    }
                                }
                            }
                        }
                    }) else null) { row, point ->
                        val visible = if (readingShelf) showRecent else ownsCatalogue()
                        if (visible) continueFromFeed(row, point)
                    }
                }
                CompositionLocalProvider(LocalNovelBrowseReading provides quickRead) {
                    NovelBrowsePane(
                        searchHistory = searchHistory,
                        picksEnabled = picksEnabled,
                        searchPositions = searchPositions,
                        readingShelf = readingShelf, libraryReady = positionsReady,
                        readUnavailable = library.readUnavailable,
                        localSource = services.local.id to services.local.label,
                        onReadingShelf = { enabled ->
                            if (browseVisible && tab == NovelTab.DISCOVER && typedQuery.isEmpty()) {
                                readingShelfRequested = enabled
                            }
                        },
                        onSubmitQuery = { submitted ->
                            if (submitted == catalogue.query && submitted == query.trim() && ownsCatalogue()) {
                                scope.launch { if (ownsCatalogue()) catalogue.repeatSearch() }
                            }
                            query = submitted
                            committedQuery = submitted
                        },
                        navigationVisible = navigationVisible, navigationRequest = consumedDestination,
                        tab = tab, onTab = selectTab, query = query, onQuery = { query = it },
                        sourceOptions = sourceOptions,
                        searchOptions = searchOptions, searchSources = searchSources.value,
                        onApplySearchSources = { searchSources.value = it },
                        selectedSources = selectedSources,
                        onApplySources = { filter.value = it },
                        onResetSources = { filter.value = emptySet() },
                        state = browse,
                        resultQuery = catalogue.query,
                        onOpen = { book, offered ->
                            if (readingShelf) {
                                if (showRecent && selection == null) services.recentFor(book.key)
                                    ?.takeIf { it.book.sameReadingEdition(book) }?.let { openBook(it.book) }
                            } else if (ownsCatalogue()) catalogue.groupFor(book.key)?.let { current ->
                                // Only the exact edition shown in this group may open. A late
                                // regroup must not redirect an old click to a new representative.
                                if (offered.firstOrNull()?.sameReadingEdition(current.first()) == true &&
                                    offered.any { it.sameReadingEdition(book) })
                                    current.firstOrNull { it.sameReadingEdition(book) }?.let { openBook(it, current) }
                            }
                        },
                        onRetry = { id -> browse.errors[id]?.let { issue ->
                            scope.launch { if (ownsCatalogue()) catalogue.retry(id, issue) }
                        } },
                        onSourceAccount = { if (ownsCatalogue()) personalSheet = NovelPersonalSheet.BROWSE_ACCOUNT },
                        onLoadMore = { manual -> scope.launch { if (ownsCatalogue()) catalogue.more(manual) } },
                        onRefresh = { scope.launch { if (ownsCatalogue()) catalogue.refresh() } },
                        onNavigation = navigation, searchRequest = pendingBrowseSearch,
                        onSearchRequestHandled = { request -> if (pendingBrowseSearch == request) pendingBrowseSearch = 0 },
                        onBrowseBackChange = { browseBack = it }, active = pageActive && personalSheet == null,
                    )
                }
            }
        } else saveable.SaveableStateProvider("personal/" + tab.name) {
            NovelPersonalPane(
                navigationVisible = navigationVisible,
                tab = tab, onTab = selectTab, navigation = navigation, library = personalLibrary, downloads = transfers,
                libraryReady = libraryReady && indexed != null, shelfIndex = shelfIndex,
                batch = shelfBatch, onBatch = { next ->
                    if (activeNow && liveImportOrigin === importOrigin && selection == null && reading == null &&
                        tabName == NovelTab.SHELF.name && shelfBatch?.review == null) shelfBatch = next
                },
                query = personalQuery, onQuery = ::editPersonalQuery, onFind = ::showPersonalSearch,
                historyBook = historyBook, collectionQuery = collectionQuery,
                onHistoryBook = { next ->
                    if (historyBook == queryOwner && tabName == NovelTab.HISTORY.name &&
                        reading == null && selection == null) historyBook = next
                },
                focusRequest = personalFocus, active = pageActive && !dialogOpen,
                resumableBooks = resumableBooks,
                transfersLoading = transfersLoading, transferNotice = transferNotice,
                onOpenTools = { personalSheet = NovelPersonalSheet.TOOLS },
                onDiscover = {
                    if (activeNow && tabName == NovelTab.SHELF.name && selection == null && reading == null) {
                        readingShelfRequested = false
                        selectTab(NovelTab.DISCOVER)
                    }
                },
                localSourceId = services.local.id, sourceLabel = services::label,
                onImport = { chooseImport() }, imports = imports,
                onRepairLocal = { id -> chooseImport(id) },
                onRestoreShelf = { book ->
                    if (activeNow && liveImportOrigin === importOrigin && book.sourceId == services.local.id &&
                        services.library.state.value.saved.none { it.key == book.key }) runWork("无法加入书架") {
                        val copy = services.local.detail(book.id).book
                        check(copy == book) { "本地副本已变化，请重新打开下载页。" }
                        services.library.recordLocalImports(listOf(copy), addToShelf = true,
                            initiallySaved = emptySet(), restoreEpoch = restoreEpoch)
                    }
                },
                onOpenBook = { book ->
                    if (activeNow && liveImportOrigin === importOrigin && selection == null && reading == null) {
                        val notice = if (tab == NovelTab.SHELF) personalLibrary.followHistory[book.key]?.pendingNotice() else null
                        openBook(book, notice = notice)
                    }
                },
                following = followedUpdates, onCheckFollowing = {
                    if (activeNow && tabName == NovelTab.SHELF.name && selection == null && reading == null)
                        services.refreshFollowing(personalLibrary)
                },
                onRetryFollowing = {
                    if (activeNow && tabName == NovelTab.SHELF.name && selection == null && reading == null)
                        services.refreshFollowing(personalLibrary, retry = it)
                },
                onOpenBookmark = { bookmark ->
                    val latest = services.library.state.value
                    val point = NovelCheckpoint(bookmark.book, bookmark.volumeId, bookmark.chapter,
                        bookmark.blockIndex, bookmark.savedAt)
                    if (bookmark !in latest.bookmarks || services.readableCheckpoints(latest, listOf(point)).isEmpty()) {
                        problem = "这枚书签已变化或章节暂不可读，请从作品目录重新选择。"
                    } else read(point.book, point.volumeId, point.chapter, point.blockIndex)
                },
                onRemoveBookmark = { bookmark ->
                    novelResult { services.library.removeBookmark(bookmark, restoreEpoch) }.exceptionOrNull()?.let {
                        problem = it.novelMessage("无法移除书签")
                    }
                },
                onOpenChapterHistory = { entry ->
                    val latest = services.readingSnapshot()
                    val point = latest.chapterProgress.firstOrNull {
                        it.book.key == entry.book.key && it.volumeId == entry.volumeId && it.chapter.id == entry.chapter.id
                    }
                    if (point == null || point != entry || services.readableCheckpoints(latest, listOf(point)).isEmpty()) {
                        problem = "该章节的阅读位置已不可用，可从作品目录重新选择。"
                    } else read(point.book, point.volumeId, point.chapter, checkpoint = point)
                },
                onResume = { resumeBook(it.book.key, it) },
                onOpenDownload = { entry, position ->
                    val latest = services.readingSnapshot()
                    val cursor = latest.progress.firstOrNull(entry::matches)
                        ?: latest.chapterProgress.firstOrNull(entry::matches)
                    if (entry.downloadKey in services.downloads.value ||
                        latest.downloads.none { it === entry } || latest.readUnavailable || cursor != position) {
                        problem = "离线章节或阅读位置已变化，请重新选择。"
                    } else read(entry.book, entry.volumeId, entry.chapter, origin = NovelReaderOrigin.OFFLINE,
                        archive = entry, checkpoint = cursor)
                },
                onRemoveDownload = {
                    if (activeNow && tabName == NovelTab.DOWNLOADS.name && reading == null && selection == null &&
                        saveConfirmation == null) saveConfirmation = it
                },
                onInspectDownloads = services.library::inspectDownloads,
                onRepairDownloads = {
                    if (activeNow && tabName == NovelTab.DOWNLOADS.name && reading == null && selection == null &&
                        saveConfirmation == null) services.repairDownloads(it)
                },
                onRemoveHistory = { historyConfirmation = it },
                onChangeDownloads = services::changeDownloads,
                onRestartDownloads = services::retryDownloadSchedule,
            )
        }
        if (pageActive && currentKey != null && currentKey.sourceId == services.local.id && !imports.running) {
            val receipt = imports.status
            if (receipt != null && receipt.epoch == restoreEpoch && receipt.installedId == currentKey.id) {
                val messages = remember(receipt) { SnackbarHostState() }
                LaunchedEffect(receipt) {
                    messages.showSnackbar(receipt.summary)
                    imports.dismiss(receipt)
                }
                MangaSnackbarHost(messages, Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(screenFitContentInsets()).padding(12.dp))
            }
        }
    }

    if (current != null && sourceSheetOwner == current.book.key) {
        val snapshot = library
        val shownBooks = remember(availableEditions, detail?.book) {
            availableEditions.associate { item ->
                item.key to (detail?.book?.takeIf { it.sameReadingEdition(item) } ?: item)
            }
        }
        val notes by key(shownBooks) {
            produceState<Map<NovelBookKey, String>>(emptyMap(), snapshot.saved, snapshot.downloads, snapshot.bookmarks) {
                value = withContext(Dispatchers.Default) {
                    fun visible(book: NovelBook) = shownBooks[book.key]?.sameReadingEdition(book) == true
                    val shelf = snapshot.saved.filter { visible(it) }.mapTo(mutableSetOf(), NovelBook::key)
                    val files = snapshot.downloads.asSequence().filter { visible(it.book) }.groupingBy { it.book.key }.eachCount()
                    val marks = snapshot.bookmarks.asSequence().filter { visible(it.book) }.groupingBy { it.book.key }.eachCount()
                    shownBooks.keys.associateWith { book ->
                        listOfNotNull("已在书架".takeIf { book in shelf },
                            files[book]?.let { "已存 $it 章" }, marks[book]?.let { "$it 个书签" }).joinToString(" · ")
                    }
                }
            }
        }
        val copyUser = copyProfile?.username
        val sheetActive by rememberUpdatedState(pageActive && resumed && !pendingDestination)
        fun ownsVisit() = sheetActive && activeNow && selection === current && reading === readingTarget &&
            currentVisit === visit && services.library.state.value.restoreEpoch == restoreEpoch &&
            liveEditions == availableEditions
        fun ownsEdition(edition: NovelBook): Boolean {
            val providers = listOf(current.book.sourceId, edition.sourceId)
            return ownsVisit() && edition in availableEditions && providers.all { current.versions[it] == versionFor(it) } &&
                ("copy" !in providers || services.copyAccount.profile.value?.username == copyUser)
        }
        fun rememberVolume() {
            (readingTarget?.volumeId ?: chosenVolume ?: volumeId)?.let { editionVolumes[current.book.key] = it }
        }
        fun switchTo(edition: NovelBook) {
            if (edition.key == current.book.key) return
            rememberVolume()
            reading = null
            chosenVolume = editionVolumes[edition.key]
            selection = current.copy(book = edition, landing = null, notice = null)
        }
        // The open chapter can be a bookmark or a short visit with no saved position.
        // Compare its real directory row without inventing a checkpoint or moving either cursor.
        val savedOrigin = if (readingTarget == null) resumableBooks[current.book.key]?.takeIf {
            shownBooks[current.book.key]?.acceptsEditionPosition(it) == true
        } else null
        val origin = if (readingTarget != null) NovelEditionOrigin(
            readingTarget.book, readingTarget.volumeId, readingTarget.chapter)
        else savedOrigin?.let { NovelEditionOrigin(it.book, it.volumeId, it.chapter) }
        val canCompare = sheetActive && !offlineDirectory && !offlineReader &&
            detailResult?.isSuccess == true && chapterResult?.isSuccess == true && current.book.sourceId != services.local.id
        val comparison = remember(visit, directoryToken, readingTarget, origin, savedOrigin, canCompare,
            versions, copyUser, availableEditions) {
            if (!canCompare || origin == null || volume == null || origin.volumeId != volume.id ||
                onlineDetail == null) return@remember null
            fun owns(edition: NovelBook): Boolean {
                return ownsEdition(edition) && liveDirectory === directoryToken &&
                    (readingTarget != null ||
                        services.recentFor(origin.book.key) == savedOrigin)
            }
            // Do not discard a byline verified by the search when the directory omits it.
            val from = if (onlineDetail.book.author.isBlank() && current.book.author.isNotBlank())
                onlineDetail.copy(book = onlineDetail.book.copy(author = current.book.author)) else onlineDetail
            NovelEditionComparison(origin, volume.title, compare = { edition ->
                services.compareEdition(origin, from, chapters, edition) { owns(edition) }
            }, locate = { match ->
                val edition = match.edition
                if (!owns(edition)) {
                    showPlatformMessage(browseContext, "阅读位置或来源已变化，请重新比对。")
                } else {
                    val version = versions.getValue(edition.sourceId)
                    val next = NovelEditionLanding(match.detail.book, match.volume.id, match.volume.title,
                        match.chapter, version, copyUser)
                    // Seed only the exact target catalogue and obey its normal cache policy.
                    if (services.canReuseDirectory(match.loadedAt)) {
                        val targetAccount = when (edition.sourceId) {
                            "copy" -> copyUser
                            "wenku8" -> "wenku8/${version.session}"
                            else -> null
                        }
                        recentDirectories[edition.key] = NovelDirectoryVisit(edition, version.route, targetAccount).also {
                            it.loadedAt = match.loadedAt
                            it.detail = match.detail
                            it.publish(match.volume, match.chapters, match.loadedAt)
                        }
                    }
                    rememberVolume()
                    reading = null
                    chosenVolume = next.volumeId
                    selection = current.copy(book = edition, landing = next, notice = null)
                }
            })
        }
        CompositionLocalProvider(LocalNovelCoversAttached provides artworkAttached) {
            NovelBookSourceSheet(
                book = detail?.book?.takeIf { it.key == current.book.key } ?: current.book,
                sources = availableEditions,
                sourceLabel = services::label,
                backdrop = bookBackdrop.takeIf { readingTarget == null },
                currentEdition = current.book.key, progress = resumableBooks, notes = notes,
                comparison = comparison, fromReader = readingTarget != null,
                reviewOwner = remember(visit, readingTarget, sheetActive, copyUser) { Any() },
                inspect = services::currentBaseline,
                ownsSelection = { ownsVisit() && sourceSheetOwner == current.book.key },
                onSource = { chosen ->
                    if (ownsEdition(chosen)) switchTo(chosen)
                },
                onResumeEdition = { point, reviewed ->
                    if (ownsVisit()) {
                        val candidate = availableEditions.singleOrNull { it.key == point.book.key }
                        val baseline = services.currentBaseline(point.location)
                        if (candidate == null || !ownsEdition(candidate) || baseline.recent != point ||
                            baseline.restoreEpoch != restoreEpoch || reviewed == null || !reviewed.unchanged(baseline) ||
                            !candidate.acceptsEditionPosition(point) || !current.book.compatibleWith(point.book) ||
                            services.readableCheckpoints(services.library.state.value, listOf(point)).isEmpty()) {
                            problem = "此版本的阅读位置已变化，请重新选择。"
                        } else {
                            switchTo(candidate)
                            read(point.book, point.volumeId, point.chapter, origin = NovelReaderOrigin.DIRECTORY,
                                checkpoint = point, allowEntrySave = candidate.key == current.book.key, reviewed = reviewed)
                        }
                    }
                },
                onDismiss = { if (selection === current) sourceSheetOwner = null },
            )
        }
    }

    when (val panel = personalSheet) {
        NovelPersonalSheet.WORK_ACCOUNT -> NovelSourceAccountsSheet(services.websiteAccounts,
            onOpenWenkuShelf = null, onDismiss = ::goBack)
        NovelPersonalSheet.BROWSE_ACCOUNT -> NovelSourceAccountsSheet(services.websiteAccounts,
            onOpenWenkuShelf = { owner ->
                if (activeNow && personalSheet == NovelPersonalSheet.BROWSE_ACCOUNT && services.websiteAccounts.current(owner)) {
                    wenkuShelfOwner = owner
                    personalSheet = NovelPersonalSheet.BROWSE_WENKU
                }
            }, onDismiss = ::goBack)
        NovelPersonalSheet.BROWSE_WENKU, NovelPersonalSheet.WENKU_SHELF ->
            CompositionLocalProvider(LocalNovelCoversAttached provides artworkAttached) {
                if (wenkuVisit != null) NovelWenkuShelfSheet(services.websiteAccounts, wenkuShelfOwner, wenkuVisit,
                    active = fetchActive,
                    onOpen = { book ->
                        if (personalSheet == panel && fetchCurrent) {
                            personalSheet = null
                            bookOriginSheet = panel
                            openBook(book)
                        }
                    }, onDismiss = ::goBack)
            }
        NovelPersonalSheet.TOOLS -> NovelLibraryTools(
            onSync = { personalSheet = null; onOpenLanSync() },
            onSources = { personalSheet = NovelPersonalSheet.SOURCES },
            onCopyCloud = {
                if (copyUsername == null || copyRejected || !services.copyAccount.ownsShelfDisplaySession(copyUsername, copyVersion)) {
                    personalSheet = null
                    onOpenCopyAccount()
                } else {
                    copyShelfVersion = copyVersion
                    copyShelfRoute = DownloadRoutingStore.sourceRevision("copy")
                    personalSheet = NovelPersonalSheet.COPY_CLOUD
                }
            },
            onStats = { personalSheet = NovelPersonalSheet.STATISTICS },
            onDismiss = { personalSheet = null },
        )
        NovelPersonalSheet.SOURCES -> NovelSourceAccountsSheet(services.websiteAccounts,
            onOpenWenkuShelf = { owner ->
                if (activeNow && personalSheet == NovelPersonalSheet.SOURCES && services.websiteAccounts.current(owner)) {
                    wenkuShelfOwner = owner
                    personalSheet = NovelPersonalSheet.WENKU_SHELF
                }
            }, onDismiss = ::goBack)
        NovelPersonalSheet.COPY_CLOUD -> CompositionLocalProvider(LocalNovelCoversAttached provides artworkAttached) {
            if (copyVisit != null) NovelCopyCloudSheet(services.copyAccount, copyShelfVersion, copyVisit, active = fetchActive,
                onOpen = { personalSheet = null; bookOriginSheet = NovelPersonalSheet.COPY_CLOUD; openBook(it) }, onDismiss = ::goBack)
        }
        NovelPersonalSheet.STATISTICS -> saveable.SaveableStateProvider("personal/statistics") {
            val ready by rememberUpdatedState(pageActive && resumed && selection == null && reading == null)
            fun openStatisticsEntry(book: NovelBook, position: NovelCheckpoint?) {
                if (!ready || personalSheet != NovelPersonalSheet.STATISTICS || selection != null || reading != null) return
                val live = services.readingSnapshot()
                if (live.restoreEpoch != restoreEpoch || live.readUnavailable) return
                if (position != null) {
                    if (live.progress.firstOrNull { it.book.key == book.key } != position ||
                        services.readableCheckpoints(live, listOf(position)).isEmpty()) {
                        problem = "该版本的续读位置已变化，请重新选择。"
                        return
                    }
                } else if (live.progress.none { it.book == book } && live.chapterProgress.none { it.book == book } &&
                    live.bookmarks.none { it.book == book } && live.downloads.none { it.book == book }) {
                    problem = "本机记录已更新，请重新选择。"
                    return
                }
                personalSheet = null
                bookOriginSheet = NovelPersonalSheet.STATISTICS
                if (position == null) openBook(book) else resumeBook(book.key, position)
            }
            key(restoreEpoch) {
                CompositionLocalProvider(LocalNovelCoversAttached provides artworkAttached) {
                    NovelStatsSheet(personalLibrary, readingActivity, resumableBooks, services::label, ready,
                        onOpen = { openStatisticsEntry(it, null) }, onResume = { openStatisticsEntry(it.book, it) },
                        onDismiss = ::goBack)
                }
            }
        }
        null -> Unit
    }
    if (pageActive && platformKind != PlatformKind.IOS) {
        if (imports.reportOpen) NovelImportReport(imports, ::chooseImport)
        importChoice?.let { choice ->
            fun dismiss() { if (importChoice === choice) importChoice = null }
            key(choice) {
                if (choice.drive) DriveBookPicker(novel = true, onDismiss = ::dismiss,
                    onSelect = { book -> acceptImport(choice, book) })
                else NovelImportOptions(repair = choice.expectedId != null, onDismiss = ::dismiss,
                    onDevice = { acceptImport(choice, null) }, onDrive = {
                        if (importChoice === choice && ownsImport() && !imports.busy)
                            importChoice = NovelImportChoice(choice.expectedId, drive = true)
                    })
            }
        }
    }
    discussion?.let { book -> NovelCopyDiscussionSheet(book, services.copyAccount, onDismiss = { discussion = null }) }
    trackingBook?.takeIf { detail?.book?.sameReadingEdition(it) == true }?.let { book ->
        val resume = library.progress.firstOrNull { book.acceptsEditionPosition(it) }
        NovelTrackingSheet(tracking, book, volume, chapters, resume,
            onContinueReading = { targetVolumeId, chapterId ->
                val targetVolume = detail?.volumes?.singleOrNull { it.id == targetVolumeId }
                if (targetVolume != null) runWork("无法打开对应的本机章节") {
                    val sourceChapters = if (volume?.id == targetVolumeId) chapters else services.chapters(book, targetVolume)
                    val chapter = sourceChapters.singleOrNull { it.id == chapterId }?.takeUnless { it.ambiguous }
                        ?: error("这条章节位置已变化或存在同号章节。")
                    if (selection?.book?.sameReadingEdition(book) == true && trackingBook?.sameReadingEdition(book) == true) {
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
    val removal = shelfBatch?.review
    val liveRemoval by rememberUpdatedState(removal)
    val offline = saveConfirmation
    val message = problem
    val prompt = when {
        !active -> null
        removal != null -> {
            val count = removal.books.size
            val stop = if (removal.following.isEmpty()) "" else "同时停止 ${removal.following.size} 本追更。"
            val titles = removal.books.take(2).joinToString("\n") { "${it.title} · ${services.label(it.sourceId)}" }
            ActionPrompt("从本机书架移出 $count 本？",
                "${stop}保留阅读记录、书签、离线章节和导入副本。站点收藏不变。",
                subject = if (count > 2) "$titles\n另有 ${count - 2} 本" else titles, removeLabel = "移出 $count 本")
        }
        history != null -> ActionPrompt("删除阅读历史？",
            "清除最近阅读、${history.chapters.size} 条章节进度和本书的逐日时长（含朗读）。保留累计时长、书签和离线内容。",
            subject = "${history.book.title} · ${services.label(history.book.sourceId)}\n" +
                history.recent.chapterPosition())
        offline != null -> {
            val book = offline.first.book
            val count = offline.entries.size
            val area = if (count == 1) "本章" else if (offline.filtered) "本卷匹配的 $count 章" else "本卷的 $count 章"
            val size = offline.bytes?.let { "，预计释放 ${storageBytes(it)}" }.orEmpty()
            val point = resumableBooks[book.key]
            val resume = if (point != null && offline.entries.any { it.matches(point) })
                "包含上次读到的章节，续读可能需要联网。" else ""
            ActionPrompt("删除离线章节？", "仅删除${area}的下载文件$size。\n${resume}保留进度、书签和本地导入副本。",
                subject = "${book.title} · ${services.label(book.sourceId)}\n${offline.scope}",
                removeLabel = if (count == 1) "删除" else "删除 $count 章")
        }
        else -> message?.let { ActionPrompt("轻小说", it) }
    }
    ActionPromptDialog(prompt, onDismiss = {
        when {
            removal != null && shelfBatch?.review === removal -> shelfBatch?.review = null
            history != null && historyConfirmation === history -> historyConfirmation = null
            offline != null && saveConfirmation === offline -> saveConfirmation = null
            history == null && offline == null && problem == message -> problem = null
        }
    }, onRemove = when {
        removal != null -> ({
            if (activeNow && liveRemoval === removal && shelfBatch?.review === removal) {
                shelfBatch = null
                runWork("无法移出书架") { services.library.removeFromShelf(removal) }
            }
        })
        history != null -> ({
            if (historyConfirmation === history) {
                historyConfirmation = null
                runWork("无法删除阅读历史") { services.removeProgress(history) }
            }
        })
        offline != null -> ({
            if (saveConfirmation === offline) {
                saveConfirmation = null
                runWork("无法删除离线章节") { services.removeDownloads(offline) }
            }
        })
        else -> null
    })
}

@Composable
private fun NovelWorkStatus(
    title: String,
    error: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    backdrop: HazeState = rememberHazeState(),
    actionLabel: String? = "重试",
    network: Boolean = false,
    offlineCount: Int = 0,
    onOffline: (() -> Unit)? = null,
    request: Long? = null,
    onReconnect: ((Long) -> Unit)? = null,
    retryAt: Long? = null,
) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(screenFitContentInsets()).padding(16.dp)) {
        PageTitleHeader(title, backdrop, navigation = {
            MotionIconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.ArrowBack, "返回")
            }
        }, summary = {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        })
        Box(Modifier.fillMaxSize().mangaHazeSource(backdrop), contentAlignment = Alignment.Center) {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                if (error == null) {
                    QuietLoading("正在载入轻小说")
                    if (onOffline != null && offlineCount > 0)
                        MotionTextButton(onOffline) { Text("查看本版已下载的 $offlineCount 章") }
                } else NovelReadingRecovery("轻小说暂时无法打开", error, network, actionLabel, onRetry,
                    offlineCount, onOffline, request = request, onReconnect = onReconnect, retryAt = retryAt)
            }
        }
    }
}
