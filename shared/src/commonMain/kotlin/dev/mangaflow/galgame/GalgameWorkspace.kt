package dev.mangaflow.galgame

import dev.mangaflow.ui.MangaFormField
import dev.mangaflow.ui.ManagementResultFilter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.isCompactLandscapeViewport
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.localToday
import kotlinx.datetime.TimeZone
import dev.mangaflow.ui.platform.rememberFolderPicker
import dev.mangaflow.ui.platform.rememberOpenDocumentPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

internal enum class ArtTarget { COVER, BACKDROP }
internal enum class GalDiscoveryTool { CALENDAR, KUNGAL_BROWSER, NEXTMOE_RANKINGS }

// Only the open tool's results survive its child detail. Never save network payloads to the bundle.
internal sealed interface GalToolPage
internal class GalToolMemory {
    var page: GalToolPage? = null
}

internal enum class GalEditorPage { OVERVIEW, EDIT_FROM_OVERVIEW, EDIT }
internal class GalEditorInputs {
    val cover = mutableStateOf("")
    val artwork = mutableStateOf("")
    val editingUrls = mutableStateOf(false)
    val record = GalRecordState()
    var pickingFolder = false
    var pickingArtwork: ArtTarget? = null
    var pickingLocale = false
    var committing by mutableStateOf(false)
}

internal data class GalEditor(
    val game: GalGame,
    val folder: GalFolder? = null,
    val steamOnly: Boolean = false,
    val title: String = game.title,
    val executable: String = game.executable.orEmpty(),
    val steam: String = game.steamId?.toString().orEmpty(),
    val runner: GalRunner = game.runner,
    val cover: String? = game.cover,
    val artwork: String? = game.artwork,
    val synopsis: String = game.synopsis,
    val bangumiId: Int? = game.bangumiId,
    val vndbId: String? = game.vndbId,
    val aliases: List<String> = game.aliases,
    val page: GalEditorPage = GalEditorPage.EDIT,
    val original: GalGame = game,
    val inputs: GalEditorInputs = GalEditorInputs(),
)

// Compare editable fields only. Session receipts and a background engine check can update
// the stored object while the editor is open without making this a user edit.
private fun GalEditor.hasChanges(original: GalGame): Boolean =
    title != original.title || executable != original.executable.orEmpty() ||
        steam != original.steamId?.toString().orEmpty() || runner != original.runner ||
        cover != original.cover || artwork != original.artwork || synopsis != original.synopsis ||
        bangumiId != original.bangumiId || vndbId != original.vndbId || aliases != original.aliases ||
        game.folderUri != original.folderUri || game.localeLauncherUri != original.localeLauncherUri ||
        game.preferEmbeddedWindow != original.preferEmbeddedWindow || game.catalogReference != original.catalogReference

internal data class GalDetailVisit(val game: GalOnlineGame, val openingTab: GalDetailTab, val serial: Int,
    val state: GalWorkVisitState = GalWorkVisitState(), val returnToDownloads: Boolean = false,
    val preferredGameId: String? = null)

private fun GalDetailVisit.forReentry(): GalDetailVisit {
    // A direct download can carry a web session, an archive password or a signed URL.
    // Treat that source as incomplete so it can resolve again with current credentials.
    state.releases.clear()
    state.sourceMatches = emptyMap()
    val keep = setOfNotNull(game.stageId, state.choice?.stageId)
    state.details = state.details.filter { (id, detail) -> id in keep && detail.directFiles.isEmpty() }
    state.completed = state.completed.intersect(state.details.keys)
    state.choice?.takeIf { it.directFiles.isNotEmpty() }?.let { state.choice = it.copy(directFiles = emptyList()) }
    return if (game.directFiles.isEmpty()) this else copy(game = game.copy(directFiles = emptyList()))
}

// Owned by the root composition, never by a process singleton or a saved-state bundle.
// A new library gets its own session even when the shell reuses the navigation owner.
internal class GalNavigationState {
    var workspace by mutableStateOf<GalWorkspaceSession?>(null)
    var canSearch by mutableStateOf(false)
    var storageRequested by mutableStateOf(false)
        private set

    fun requestStorage() { storageRequested = true }
    fun dismissStorage() { storageRequested = false }
}

internal class GalWorkspaceSession(val library: GalGameLibrary) {
    val editor = mutableStateOf<GalEditor?>(null)
    val history = mutableStateOf<List<GalDetailVisit>>(emptyList())
    val filters = GalView.entries.associateWith { mutableStateOf(GalLibraryFilter()) }
    // Keep just one refined selection per fixed pane. Tags and visibility never enter the saved-state registry.
    val refinedSelections = mutableStateMapOf<String, Pair<GalLibraryFilter, String>>()
    val sourcePicker = mutableStateOf(false)
    val libraryTools = mutableStateOf(false)
    val discoveryTool = mutableStateOf<GalDiscoveryTool?>(null)
    val toolMemory = GalToolMemory()
    val catalogueOrigins = mutableStateMapOf<String, String>()
    val queueOpen = mutableStateOf(false)
    val recents = mutableStateOf<List<String>>(emptyList())
    var positions by mutableStateOf(GalSearchPositions())
}

private data class GalLaunchIssue(val game: GalGame, val runner: GalRunner, val result: GalLaunchResult)
private data class GalWindowsEntryChoice(val game: GalGame, val paths: List<String>)
private val galSelectionSaver = mapSaver<SnapshotStateMap<String, String>>(
    save = { it.toMap() },
    restore = { saved -> mutableStateMapOf<String, String>().apply {
        saved.forEach { (view, id) -> if (id is String) put(view, id) }
    } },
)

// Older Windows shells can load a newer Galgame module without rebuilding their renderer.
@Deprecated("Use the workspace overload that accepts home navigation", level = DeprecationLevel.HIDDEN)
@Composable
internal fun GalgameWorkspace(
    library: GalGameLibrary,
    onNavigate: () -> Unit,
    searchRequest: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    GalgameWorkspace(library, onNavigate, searchRequest, active, modifier, homeGameId = null,
        onExitToParent = {}, onNestedBackChange = {})
}

@Deprecated("Use the workspace overload that reports nested navigation", level = DeprecationLevel.HIDDEN)
@Composable
internal fun GalgameWorkspace(
    library: GalGameLibrary,
    onNavigate: () -> Unit,
    searchRequest: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
    homeGameId: String? = null,
    onHomeGameConsumed: () -> Unit = {},
) {
    GalgameWorkspace(library, onNavigate, searchRequest, active, modifier, homeGameId, onHomeGameConsumed,
        onExitToParent = {}, onNestedBackChange = {})
}

@Deprecated("Use the workspace overload that accepts desktop profile navigation", level = DeprecationLevel.HIDDEN)
@Composable
internal fun GalgameWorkspace(
    library: GalGameLibrary,
    onNavigate: () -> Unit,
    searchRequest: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
    homeGameId: String? = null,
    onHomeGameConsumed: () -> Unit = {},
    onExitToParent: () -> Unit = {},
    onNestedBackChange: (Boolean) -> Unit = {},
    onBrowseRoutesVisible: (Boolean) -> Unit = {},
) = GalgameWorkspace(library, onNavigate, searchRequest, active, modifier, homeGameId, onHomeGameConsumed,
    onExitToParent, onNestedBackChange, onBrowseRoutesVisible, desktopProfileNavigation = null)

@Deprecated("Use the workspace overload with a root navigation owner", level = DeprecationLevel.HIDDEN)
@Composable
internal fun GalgameWorkspace(
    library: GalGameLibrary,
    onNavigate: () -> Unit,
    searchRequest: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
    homeGameId: String? = null,
    onHomeGameConsumed: () -> Unit = {},
    onExitToParent: () -> Unit = {},
    onNestedBackChange: (Boolean) -> Unit = {},
    onBrowseRoutesVisible: (Boolean) -> Unit = {},
    desktopProfileNavigation: (@Composable () -> Unit)? = null,
) = GalgameWorkspace(library, onNavigate, searchRequest, active, modifier, homeGameId, onHomeGameConsumed,
    onExitToParent, onNestedBackChange, onBrowseRoutesVisible, desktopProfileNavigation, navigation = null)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalgameWorkspace(
    library: GalGameLibrary,
    onNavigate: () -> Unit,
    searchRequest: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
    homeGameId: String? = null,
    onHomeGameConsumed: () -> Unit = {},
    onExitToParent: () -> Unit = {},
    onNestedBackChange: (Boolean) -> Unit = {},
    onBrowseRoutesVisible: (Boolean) -> Unit = {},
    desktopProfileNavigation: (@Composable () -> Unit)? = null,
    navigation: GalNavigationState? = null,
) {
    val rootNavigation = navigation ?: remember(library) { GalNavigationState() }
    val session = remember(rootNavigation, library) {
        rootNavigation.workspace?.takeIf { it.library === library } ?: GalWorkspaceSession(library)
    }
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    var viewName by rememberSaveable { mutableStateOf(GalView.DISCOVER.name) }
    val view = GalView.entries.firstOrNull { it.name == viewName } ?: GalView.DISCOVER
    var previousViews by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    fun selectView(target: GalView) {
        if (target.name == viewName) return
        val seen = previousViews.indexOf(target.name)
        previousViews = ArrayList(if (seen >= 0) previousViews.take(seen) else previousViews + viewName)
        viewName = target.name
    }
    fun previousView() {
        val previous = previousViews.lastOrNull() ?: return
        previousViews = ArrayList(previousViews.dropLast(1))
        viewName = previous
    }
    var query by rememberSaveable { mutableStateOf("") }
    var discoverQuery by rememberSaveable { mutableStateOf("") }
    val sourcePrefs = remember(context) { preferences(context, "galgame_discovery_v1") }
    val sourceWrites = remember(sourcePrefs) { Mutex() }
    var sourceName by rememberSaveable { mutableStateOf(sourcePrefs.getString("source", GalSource.KUNGAL.name)) }
    var hiddenSources by remember(sourcePrefs) { mutableStateOf(sourcePrefs.getStringSet("hidden", emptySet()).orEmpty()) }
    var touchGalConfigured by remember(context) { mutableStateOf(false) }
    var touchGalSettings by remember { mutableStateOf(false) }
    LaunchedEffect(context) { touchGalConfigured = hasGalTouchGalToken(context) }
    val enabledSources = remember(hiddenSources, touchGalConfigured) { GalSource.entries.filter { option ->
        option.name !in hiddenSources && (option != GalSource.TOUCHGAL || touchGalConfigured)
    } }
    val queryText = discoverQuery.trim()
    // An online search owns its scope until closed. Even the empty editor is separate from the catalogue.
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchSource by rememberSaveable { mutableStateOf("all") }
    val searching = searchOpen || discoverQuery.isNotEmpty()
    val drafting = searching && queryText.isEmpty()
    val rangeName = if (searching) searchSource else sourceName ?: "all"
    val range = remember(enabledSources, rangeName) { GalCatalogScope(enabledSources, rangeName) }
    val source = range.provider
    val sourceList = range.sources
    var sourcePickerOpen by session.sourcePicker
    var discoveryTool by session.discoveryTool
    val discoveryToolState = rememberSaveableStateHolder()
    var libraryToolsOpen by session.libraryTools
    var downloadQueueOpen by session.queueOpen
    val downloadQueueState = rememberSaveableStateHolder()
    fun dismissDownloads() {
        downloadQueueOpen = false
        downloadQueueState.removeState("queue")
    }
    var website by remember { mutableStateOf<GalWebsitePage?>(null) }
    fun openWebsite(raw: String, title: String): Boolean {
        val url = galWebsiteUrl(raw) ?: return false
        website = GalWebsitePage(url, title)
        return true
    }
    var libraryFilter by session.filters.getValue(view)
    var recentScopeName by rememberSaveable { mutableStateOf(GalRecentScope.ALL.name) }
    val recentScope = GalRecentScope.entries.firstOrNull { it.name == recentScopeName } ?: GalRecentScope.ALL
    var detailHistory by session.history
    var nextDetailSerial by rememberSaveable { mutableStateOf(0) }
    val visit = detailHistory.lastOrNull()
    val selectedOnlineDetail = visit?.game
    val routeArrival = galPaneArrival(visit?.serial, detailHistory.size, 14.dp, active)
    val detailUiState = rememberSaveableStateHolder()
    fun discardDetails(from: Int) {
        detailHistory.drop(from).forEach { detailUiState.removeState("detail:${it.serial}") }
        detailHistory = detailHistory.take(from)
    }
    fun openDetail(game: GalOnlineGame, tab: GalDetailTab = GalDetailTab.OVERVIEW, preferredGameId: String? = null) {
        discardDetails(0)
        detailHistory = listOf(GalDetailVisit(game, tab, nextDetailSerial++, preferredGameId = preferredGameId))
    }
    // The editor can be reached from a related detail or the queue. Opening the local game's
    // editions is a child visit, so closing it restores that route and its source/scroll state.
    fun openLocalEditions(game: GalOnlineGame, preferredId: String) {
        val fromDownloads = downloadQueueOpen
        if (fromDownloads) downloadQueueOpen = false
        detailHistory = detailHistory + GalDetailVisit(game, GalDetailTab.EDITIONS, nextDetailSerial++,
            returnToDownloads = fromDownloads, preferredGameId = preferredId)
    }
    fun closeDetail(closing: GalDetailVisit) {
        if (detailHistory.lastOrNull() !== closing) return
        discardDetails(detailHistory.lastIndex)
        if (closing.returnToDownloads) downloadQueueOpen = true
    }
    fun openRelatedDetail(game: GalOnlineGame) {
        val existing = detailHistory.indexOfLast { it.game.stageId == game.stageId }
        val queueEntry = detailHistory.indexOfLast { it.returnToDownloads }
        if (existing >= 0 && existing >= queueEntry) discardDetails(existing + 1)
        else detailHistory = detailHistory + GalDetailVisit(game, GalDetailTab.OVERVIEW, nextDetailSerial++)
    }
    var accountRevision by remember { mutableStateOf(0) }
    val catalogueScope = remember(context, hiddenSources, accountRevision, touchGalConfigured) { Any() }
    val catalogueName = sourceName ?: "all"
    val selectedDiscoverId = session.catalogueOrigins[catalogueName]
    // Confirmed searches stay in memory across source toggles, but never across accounts.
    var recents by session.recents
    fun recordQuery(text: String) {
        val term = text.take(160).trim()
        if (term.isNotEmpty()) recents = listOf(term) + recents.filterNot { it.equals(term, true) }.take(9)
    }
    val searchPositions = session.positions
    val searchPosition = remember(searchPositions, queryText, rangeName) { searchPositions.position(queryText, rangeName) }
    var selectedSearchId by rememberSaveable(catalogueScope, queryText, rangeName) { mutableStateOf(searchPosition.origin) }
    SideEffect { searchPosition.origin = selectedSearchId }
    DisposableEffect(searchPosition) {
        onDispose { searchPositions.save(queryText, rangeName, searchPosition) }
    }
    val librarySelections = rememberSaveable(saver = galSelectionSaver) { mutableStateMapOf<String, String>() }
    val localSearch = view != GalView.DISCOVER && query.isNotBlank()
    val localKey = libraryFilter.paneKey(view, recentScope)
    val refined = libraryFilter.hasRefinements(view)
    var searchSelection by rememberSaveable(localKey, libraryFilter, query.trim()) { mutableStateOf<String?>(null) }
    val selectedId = when {
        localSearch -> searchSelection
        refined -> session.refinedSelections[localKey]?.takeIf { it.first == libraryFilter }?.second
        else -> librarySelections[localKey]
    }
    var importing by rememberSaveable { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var editor by session.editor
    var launching by remember { mutableStateOf<Pair<String, GalRunner>?>(null) }
    var launchIssue by remember { mutableStateOf<GalLaunchIssue?>(null) }
    var windowsEntryChoice by remember { mutableStateOf<GalWindowsEntryChoice?>(null) }
    var runtimePanelOpen by remember { mutableStateOf(false) }
    var runtimeEntry by remember { mutableStateOf<GalGame?>(null) }
    var appPickerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(library) { library.load(); library.downloads.restore() }
    val items = library.items.orEmpty()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var lastLaunchedId by rememberSaveable { mutableStateOf<String?>(null) }
    val recordsById = remember(items) { items.associateBy(GalGame::id) }
    val currentRecords by rememberUpdatedState(recordsById)
    if (active && lifecycle == Lifecycle.State.RESUMED && library.loaded && !library.unreadable &&
        platformKind == PlatformKind.ANDROID) {
        val lastRequest = remember(items) {
            items.asSequence().filter { it.requestedRunner?.inKayo == true }.maxByOrNull(GalGame::lastRequestAt)?.id
        }
        suspend fun recoverHistory(ids: List<String>) {
            var failed = false
            for (id in ids.distinct()) {
                if (id !in currentRecords) continue
                try {
                    collectGalHostReceipts(context, id, library::recordHosts)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                }
            }
            if (failed) PlatformNotices.show("部分游玩记录尚未写入，已保留会话以便下次恢复。")
        }
        LaunchedEffect(library) {
            galHostFinishes.collect { id -> recoverHistory(listOf(id)) }
        }
        // Finish other interrupted sessions without rescanning every game when keyboard focus moves.
        LaunchedEffect(library, lastLaunchedId, lastRequest) {
            try {
                recoverGalHostPage(context) { pending ->
                    recoverHistory(listOfNotNull(lastLaunchedId, lastRequest) + pending)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                PlatformNotices.show("暂时无法读取待恢复的游玩记录。")
            }
        }
        // Older versions only wrote per-game queues. Keep their targeted fallback.
        val targetId = editor?.game?.id ?: selectedId
        LaunchedEffect(library, targetId) {
            if (targetId != null && targetId != lastRequest && targetId != lastLaunchedId) {
                delay(180)
                recoverHistory(listOf(targetId))
            }
        }
    }
    var playingId by rememberSaveable(library) { mutableStateOf<String?>(null) }
    val playingGame = playingId?.let(recordsById::get)
    val playingSession = playingGame?.let { library.runningGame(it.id) }
    val gameSurface = playingSession?.display
    LaunchedEffect(playingId, playingSession, library.loaded) {
        if (library.loaded && playingId != null) {
            playingSession?.completion?.join()
            playingId = null
        }
    }
    val storageOpen = rootNavigation.storageRequested
    val baseAvailable = gameSurface == null && !importing && editor == null && launchIssue == null && windowsEntryChoice == null &&
        !sourcePickerOpen && discoveryTool == null && !runtimePanelOpen && !appPickerOpen && !libraryToolsOpen &&
        !downloadQueueOpen && website == null && selectedOnlineDetail == null
    val stageVisible = baseAvailable && !storageOpen
    LaunchedEffect(storageOpen, active, gameSurface != null) {
        if (storageOpen && active && gameSurface != null) {
            rootNavigation.dismissStorage()
            PlatformNotices.show("请先退出正在运行的游戏，再管理游戏空间。")
        }
    }
    val acceptsStageInput = active && stageVisible
    SideEffect {
        rootNavigation.workspace = session
        // The root drawer issues its command before it closes. Local panels retain priority.
        rootNavigation.canSearch = stageVisible && !working
    }
    DisposableEffect(rootNavigation, session) {
        onDispose {
            if (rootNavigation.workspace === session) rootNavigation.canSearch = false
            // Drop release links and secondary lookups on leaving the workspace. Retain the
            // selected work, tab and draft, plus a bounded trail for Back.
            val history = session.history.value
            val dropped = history.dropLast(12)
            dropped.forEach { detailUiState.removeState("detail:${it.serial}") }
            session.history.value = history.takeLast(12).mapIndexed { index, visit ->
                val retained = visit.forReentry()
                if (index == 0 && dropped.any { it.returnToDownloads }) retained.copy(returnToDownloads = true)
                else retained
            }
        }
    }
    var stageBack by remember { mutableStateOf(false) }
    val allowsRoutes = acceptsStageInput && !stageBack
    SideEffect { if (active) onBrowseRoutesVisible(allowsRoutes) }
    val hasLocalBack = active && (!allowsRoutes || previousViews.isNotEmpty())
    val reportNestedBack by rememberUpdatedState(onNestedBackChange)
    DisposableEffect(hasLocalBack) {
        reportNestedBack(hasLocalBack)
        onDispose { if (hasLocalBack) reportNestedBack(false) }
    }
    BackHandler(acceptsStageInput && !stageBack && previousViews.isNotEmpty(), onBack = ::previousView)
    val acceptsHomeGame = acceptsStageInput && !working && library.loaded
    val consumeHomeGame by rememberUpdatedState(onHomeGameConsumed)

    LaunchedEffect(library, homeGameId, acceptsHomeGame) {
        val id = homeGameId ?: return@LaunchedEffect
        if (!acceptsHomeGame) return@LaunchedEffect
        // Home opens a library preview; starting the runner is still an explicit stage action.
        if (library.items.orEmpty().any { it.id == id && !it.hidden }) {
            previousViews = arrayListOf()
            viewName = GalView.STAGE.name
            query = ""
            session.filters.getValue(GalView.STAGE).value = GalLibraryFilter()
            librarySelections[GalView.STAGE.name] = id
        }
        consumeHomeGame()
    }

    fun notify(message: String) = PlatformNotices.show(message)

    fun setCatalogue(name: String) {
        if (sourceName == name) return
        sourceName = name
        scope.launch {
            sourceWrites.withLock {
                if (sourceName != name) return@withLock
                val stored = withContext(Dispatchers.IO) { sourcePrefs.edit().putString("source", name).commit() }
                if (!stored) notify("无法保存来源选择。")
            }
        }
    }
    fun chooseScope(name: String) {
        if (!searching) setCatalogue(name)
        else searchSource = name
    }
    fun clearDisabledSource(option: GalSource) {
        session.catalogueOrigins.remove(option.name)
        if (sourceName == option.name) setCatalogue("all")
        // Keep an unavailable search scope explicit. Only a user choice may widen the search.
    }
    fun searchTitle(title: String) {
        searchSource = "all"
        searchOpen = true
        discoverQuery = title.take(160)
        selectView(GalView.DISCOVER)
    }

    suspend fun save(change: suspend () -> Unit): Boolean = try {
        change()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        notify("保存游戏记录失败。请检查存储空间后重试。")
        false
    }

    suspend fun resolveWindowsEntry(game: GalGame, chosen: String? = null, showChoices: Boolean = false): GalGame? {
        val folder = inspectGalFolder(context, checkNotNull(game.folderUri))
        val paths = galWindowsGameCandidates(folder.executables)
        val selected = chosen?.takeIf { it in paths } ?: if (chosen == null && !showChoices)
            folder.preferredWindowsExecutable ?: suggestedGalExecutable(paths, game.title) else null
        if (selected != null) {
            return checkNotNull(library.rememberWindowsEntry(game, selected,
                keepLocale = game.runner == GalRunner.WINDOWS_JAPANESE && game.localeLauncherUri != null)) {
                "这部游戏的目录已变化，请重新选择作品。"
            }
        }
        windowsEntryChoice = GalWindowsEntryChoice(game, paths)
        return null
    }

    val workspaceActive by rememberUpdatedState(active)
    fun play(
        game: GalGame, runner: GalRunner = resolveGalRunner(game),
        windowsEntry: String? = null, showWindowsChoices: Boolean = false,
    ) {
        if (working || !workspaceActive || library.isStarting(game.id)) return
        if (library.runningGame(game.id)?.display != null) {
            playingId = game.id
            return
        }
        if (library.activeSaveGame == game.id || game.id in library.activeSessions) {
            notify("游戏正在运行或正在处理存档。")
            return
        }
        launchIssue = null
        windowsEntryChoice = null
        val onlineSource = game.onlineSource
        val onlinePage = game.onlinePage?.let { url -> onlineSource?.let { galProviderPage(it, url) } }
        if (runner == GalRunner.AUTO && onlinePage != null && game.browserPlayable && game.folderUri == null) {
            if (!openWebsite(onlinePage, game.title)) notify("无法打开此作品的网页游戏。")
            return
        }
        if (runner == GalRunner.AUTO && platformKind == PlatformKind.ANDROID) {
            editor = GalEditor(game)
            return
        }
        working = true
        launching = game.title to runner
        scope.launch {
            try {
                if (platformKind == PlatformKind.ANDROID) {
                    collectGalHostReceipts(context, game.id, library::recordHosts)
                    val prior = game.requestedRunner?.takeIf { it.inKayo } ?: resolveGalRunner(game)
                    if (prior.inKayo && prior != runner) protectGalCoreSwitch(context, game.copy(runner = prior))
                }
                var target = game
                var route = runner
                if (game.hasWindowsFolder) {
                    if (windowsEntry != null || showWindowsChoices ||
                        galRelativePath(game.executable)?.endsWith(".exe", ignoreCase = true) != true) {
                        target = resolveWindowsEntry(game, windowsEntry, showWindowsChoices) ?: return@launch
                    }
                    if (route == GalRunner.AUTO || windowsEntry != null) route = resolveGalRunner(target)
                }
                launching = game.title to route
                suspend fun startTarget(): GalLaunchResult? {
                    currentCoroutineContext().ensureActive()
                    if (!workspaceActive || platformKind == PlatformKind.ANDROID && lifecycle != Lifecycle.State.RESUMED) return null
                    return if (route == GalRunner.WINDOWS) library.startWindowsGame(target, route)
                        else launchGalGame(context, target, route)
                }
                var result = startTarget() ?: return@launch
                if (target.hasWindowsFolder && result.status == GalLaunchStatus.INVALID_ENTRY && windowsEntry == null) {
                    val recovered = resolveWindowsEntry(target) ?: return@launch
                    if (recovered.executable != target.executable) {
                        target = recovered
                        route = resolveGalRunner(recovered)
                        launching = game.title to route
                        result = startTarget() ?: return@launch
                    }
                }
                ensureActive()
                when (result.status) {
                    GalLaunchStatus.STARTED -> {
                        if (route != GalRunner.WINDOWS) {
                            library.trackSession(game.id, result.session)
                            save { library.noteOpened(game.id) }
                        }
                        if (target.preferEmbeddedWindow && result.session?.display != null) playingId = game.id
                        else notify(result.message)
                    }
                    GalLaunchStatus.OPENING, GalLaunchStatus.HANDED_OFF -> {
                        save { library.noteLaunchRequest(game.id, route) }
                        lastLaunchedId = game.id
                        notify(result.message)
                    }
                    else -> launchIssue = GalLaunchIssue(target, route, result)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                launchIssue = GalLaunchIssue(game, runner, GalLaunchResult(GalLaunchStatus.FAILED,
                    failure.message?.take(240) ?: "启动失败。请检查游戏目录和运行方式。"))
            } finally {
                launching = null
                working = false
            }
        }
    }

    val folderPicker = rememberFolderPicker { uri ->
        val target = editor?.inputs
        if (target?.pickingFolder != true && (target != null || !importing)) return@rememberFolderPicker
        target?.pickingFolder = false
        if (uri == null || working || library.unreadable) return@rememberFolderPicker
        working = true
        scope.launch {
            try {
                val folder = inspectGalFolder(context, uri)
                if (editor?.inputs !== target) return@launch
                val previous = editor
                val suggested = folder.preferredWindowsExecutable ?: suggestedGalExecutable(folder.executables, folder.title)
                val original = previous?.game ?: library.matchFolder(folder.uri, suggested) ?: library.newGame(folder.title)
                val detected = original.copy(folderUri = folder.uri, engine = folder.engine,
                    kirikiriWebCompatible = folder.kirikiriWebCompatible, androidEdition = folder.androidEdition,
                    executable = original.executable?.takeIf { it in folder.executables } ?: suggested,
                    cover = original.cover?.takeUnless { it.startsWith("content:") || it.startsWith("file:") } ?: folder.cover,
                    artwork = original.artwork?.takeUnless { it.startsWith("content:") || it.startsWith("file:") } ?: folder.artwork)
                editor = if (previous == null) GalEditor(detected, folder) else previous.copy(
                    game = detected, folder = folder, steamOnly = false,
                    runner = previous.runner.takeIf { it in galRunnersForGame(detected) } ?: GalRunner.AUTO,
                    executable = previous.executable.takeIf { it in folder.executables } ?: detected.executable.orEmpty(),
                    cover = previous.cover ?: folder.cover, artwork = previous.artwork ?: folder.artwork)
                importing = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                importing = false
                notify(error.message?.takeIf { it.length <= 160 } ?: "无法读取这个文件夹。请重新选择游戏目录。")
            } finally {
                working = false
            }
        }
    }
    fun chooseFolder() {
        editor?.inputs?.pickingFolder = true
        folderPicker.launch(null)
    }

    val batchFolderPicker = rememberFolderPicker { uri ->
        if (uri == null || working || library.unreadable) return@rememberFolderPicker
        working = true
        scope.launch {
            try {
                val games = inspectGalBatch(context, uri).filter { library.matchFolder(it.uri) == null }.map { folder ->
                    library.newGame(folder.title).withGalFolder(folder)
                }
                if (games.isEmpty()) notify("没有找到新的游戏目录。")
                else if (save { library.saveBatch(games) }) {
                    notify("已导入 ${games.size} 部游戏。")
                    importing = false
                    selectView(GalView.LIBRARY)
                    session.filters.getValue(GalView.LIBRARY).value = GalLibraryFilter()
                    query = ""
                    librarySelections[GalView.LIBRARY.name] = games.first().id
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notify(failure.message?.take(140) ?: "无法扫描游戏目录。")
            } finally {
                working = false
            }
        }
    }

    val imagePicker = rememberOpenDocumentPicker { uri ->
        val target = editor?.inputs?.pickingArtwork
        editor?.inputs?.pickingArtwork = null
        if (uri == null || target == null) return@rememberOpenDocumentPicker
        try {
            retainGalArtwork(context, uri)
        } catch (_: Exception) {
            notify("无法保留这张图片的读取权限。请重新选择。")
            return@rememberOpenDocumentPicker
        }
        editor = editor?.let { if (target == ArtTarget.COVER) it.copy(cover = uri) else it.copy(artwork = uri) }
    }

    val localePicker = rememberOpenDocumentPicker { uri ->
        val owner = editor?.takeIf { it.inputs.pickingLocale } ?: return@rememberOpenDocumentPicker
        owner.inputs.pickingLocale = false
        if (uri != null) editor = owner.copy(game = owner.game.copy(localeLauncherUri = uri))
    }

    fun addAndroidEntry(load: suspend () -> GalGame) {
        if (working || library.unreadable) return
        working = true
        scope.launch {
            try {
                library.load()
                val game = load()
                appPickerOpen = false
                importing = false
                selectView(GalView.LIBRARY)
                session.filters.getValue(GalView.LIBRARY).value = GalLibraryFilter()
                query = ""
                librarySelections[GalView.LIBRARY.name] = game.id
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notify(failure.message?.take(140) ?: "暂时无法添加这个启动入口。")
            } finally {
                working = false
            }
        }
    }

    val apkPicker = rememberOpenDocumentPicker { uri ->
        if (uri != null) addAndroidEntry {
            val app = readGalApkShortcut(context, uri)
            val game = library.registerAndroidApp(null, app)
            if (!isGalAppShortcutInstalled(context, game.androidPackageName, game.androidSigningKey, game.androidVersionCode) &&
                !openGalInspectedApk(context, app)) notify("已入库。系统暂时无法打开 APK 安装器。")
            game
        }
    }
    val pspPicker = rememberOpenDocumentPicker { uri ->
        if (uri != null) addAndroidEntry {
            val psp = readGalPspShortcut(context, uri)
            val game = library.items.orEmpty().firstOrNull { it.pspDocumentUri == psp.documentUri }
                ?: library.newGame(psp.title).copy(pspDocumentUri = psp.documentUri, runner = GalRunner.PPSSPP)
            library.save(game)
            game
        }
    }

    suspend fun registerArchive(online: GalOnlineGame?, prepared: GalPreparedPackage): String {
        val folder = prepared.folder
        check(folder.hasGalDeviceLaunchTarget()) {
            if (currentGalDownloadPlatform == GalDownloadPlatform.ANDROID) "此压缩包未找到 Kayo 支持的 Android 游戏入口。"
            else "此压缩包未找到 Windows 启动文件。"
        }
        library.load()
        val installed = if (online == null) {
            val entry = folder.preferredWindowsExecutable ?: suggestedGalExecutable(folder.executables)
            val existing = library.matchFolder(folder.uri, entry) ?: library.matchFolder(folder.uri)
            (existing ?: library.newGame(folder.title)).withGalFolder(folder).also { library.save(it) }
        } else library.registerOnlineFolder(online, folder)
        notify(if (installed.hasWindowsFolder && installed.executable != null) "《${installed.title}》已入库，点击「开始游戏」即可游玩。"
            else "《${installed.title}》已解压并加入游戏库。")
        return installed.id
    }

    // Sorting is independent of typing, the status tabs and the history date range.
    val baseFilter = libraryFilter.copy(status = null, period = GalHistoryPeriod.ALL)
    val order = if (view == GalView.RECENT && baseFilter.sort == GalLibrarySort.DEFAULT) recentScope else GalRecentScope.ALL
    val sortedLibrary = remember(items, view, baseFilter, order) {
        galLibraryResults(items, view, "", baseFilter, order)
    }
    val localTerm = query.trim()
    val matches = remember(sortedLibrary, localTerm) { sortedLibrary.filterGalLibraryQuery(localTerm) }
    val statusCounts = remember(matches, view) {
        if (view == GalView.RECENT) emptyMap() else matches.groupingBy { it.playStatus }.eachCount()
    }
    val selectedLibrary = remember(matches, libraryFilter.status) {
        if (libraryFilter.status == null) matches else matches.filter { it.playStatus == libraryFilter.status }
    }
    val period = libraryFilter.period
    val dates = if (view == GalView.RECENT && period != GalHistoryPeriod.ALL) {
        val today = localToday()
        val zone = TimeZone.currentSystemDefault()
        remember(period, today, zone) { period.range(today, zone) }
    } else 1L..Long.MAX_VALUE
    val recentCounts = remember(view, selectedLibrary, dates) {
        if (view == GalView.RECENT) GalRecentScope.entries.map { tab -> selectedLibrary.count { it.activityAt(tab) in dates } }
        else emptyList()
    }
    val filtered = remember(selectedLibrary, view, recentScope, dates) {
        if (view != GalView.RECENT || recentScope == GalRecentScope.ALL && period == GalHistoryPeriod.ALL) selectedLibrary
        else selectedLibrary.filter { it.activityAt(recentScope) in dates }
    }
    val sourceHighlights = remember { galSourceHighlights }
    val highlightsBySource = remember(sourceHighlights) { sourceHighlights.groupBy(GalOnlineGame::source) }
    val highlightsByPage = remember(sourceHighlights) {
        buildMap {
            for (item in sourceHighlights) {
                val key = item.source to item.pageUrl
                if (key !in this) put(key, item)
            }
        }
    }
    val libraryDisplay = remember(filtered, highlightsByPage) {
        filtered.map { game ->
            val known = if (game.onlineSource != null && game.onlinePage != null)
                highlightsByPage[game.onlineSource to game.onlinePage] else null
            if (known == null) game else game.copy(
                cover = if (GalMetadataField.COVER in game.lockedMetadata) game.cover else game.cover ?: known.cover,
                artwork = if (GalMetadataField.ARTWORK in game.lockedMetadata) game.artwork else game.artwork ?: known.artwork,
            )
        }
    }
    val discover = view == GalView.DISCOVER
    val clearFilter = GalLibraryFilter(sort = libraryFilter.sort)
    val resetTimeline = view == GalView.RECENT && filtered.isEmpty() && selectedLibrary.isNotEmpty()
    val resetPeriod = remember(resetTimeline, period, selectedLibrary, recentScope) {
        resetTimeline && period != GalHistoryPeriod.ALL && selectedLibrary.any { it.activityAt(recentScope) > 0L }
    }
    val filtersHideResults = remember(view, items, localTerm, libraryFilter, filtered, resetTimeline) {
        !discover && !resetTimeline && libraryFilter != clearFilter && filtered.isEmpty() && items.isNotEmpty() &&
            items.hasGalLibraryMatch(localTerm, view, clearFilter)
    }
    val results = rememberGalCatalogue(context, catalogueScope, range, queryText, drafting,
        active = discover && active, recents = recents, highlightsBySource = highlightsBySource)
    val groups = results.groups
    val feeds = results.feeds
    val pending = results.pending
    val onlineById = remember(groups) { groups.associateBy(GalCatalogGroup::id) }
    val lookup = remember(library, items) { library.DiscoveryLookup(items) }
    val stageItems = if (discover) rememberGalCatalogCards(groups, lookup, catalogueScope, queryText) else libraryDisplay
    val discoverySelection = if (queryText.isEmpty()) selectedDiscoverId else selectedSearchId
    val groupsByOrigin = remember(groups) {
        buildMap {
            for (group in groups) for (origin in group.origins) {
                if (origin.stageId !in this) put(origin.stageId, group)
            }
        }
    }
    val activeSelection = if (discover) discoverySelection?.let(groupsByOrigin::get)?.id else selectedId
    val stageById = remember(stageItems) { stageItems.associateBy(GalGame::id) }
    val initial = remember(stageItems, discover, searching) {
        if (discover && !searching) stageItems.firstOrNull { it.hasDiscoveryArt } ?: stageItems.firstOrNull()
        else stageItems.firstOrNull()
    }
    val selected = activeSelection?.let(stageById::get) ?: initial
    val selectedGroup = if (discover) selected?.let { onlineById[it.id] } else null
    val installed = remember(lookup, selectedGroup) {
        selectedGroup?.origins.orEmpty().flatMap(lookup::exactEditions).distinctBy(GalGame::id).filter {
            !it.hidden && it.hasGalLaunchTarget() && resolveGalRunner(it) != GalRunner.WINLATOR
        }.singleOrNull()
    }
    val installationChecks = remember(context, lifecycle, active) { GalAppChecks(context) }
    val quickLaunch = if (installed != null && galInstallationState(installed, installationChecks) == true &&
        (installed.id !in library.activeSessions || library.runningGame(installed.id)?.display != null) &&
        installed.id != library.activeSaveGame && !library.isStarting(installed.id)) installed else null
    LaunchedEffect(library, acceptsStageInput, working, discover, selected?.id, selected?.folderUri, selected?.executable) {
        val game = selected ?: return@LaunchedEffect
        if (!acceptsStageInput || working || discover || !game.hasWindowsFolder || game.executable != null) return@LaunchedEffect
        delay(180)
        try {
            val folder = inspectGalFolder(context, checkNotNull(game.folderUri))
            val entry = folder.preferredWindowsExecutable ?: suggestedGalExecutable(folder.executables, game.title)
            if (entry != null) library.rememberWindowsEntry(game, entry, keepLocale = game.localeLauncherUri != null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The primary action will show the directory or storage error if the user tries to play.
        }
    }
    val inspectionGame = (editor?.game ?: selected?.takeUnless { discover })?.takeIf {
        platformKind == PlatformKind.ANDROID && it.folderUri != null &&
            (it.androidEdition == null || it.androidEdition.needsKiri16)
    }
    val inspectedFolders = remember(library, active, lifecycle) { linkedMapOf<String, String>() }
    val inspectingEditor = editor != null
    LaunchedEffect(active, lifecycle, library.loaded, acceptsStageInput, inspectingEditor, working,
        inspectionGame?.id, inspectionGame?.folderUri) {
        val game = inspectionGame ?: return@LaunchedEffect
        if (!active || working || lifecycle != Lifecycle.State.RESUMED || !library.loaded || library.unreadable) return@LaunchedEffect
        if (inspectingEditor && editor?.folder?.uri == game.folderUri) return@LaunchedEffect
        if (!inspectingEditor) {
            if (!acceptsStageInput || inspectedFolders[game.id] == game.folderUri) return@LaunchedEffect
            delay(180)
        }
        try {
            val folder = refreshGalAndroidFolder(context, game) ?: return@LaunchedEffect
            ensureActive()
            if (folder.uri != game.folderUri) return@LaunchedEffect
            library.updateAndroidInspection(game.id, folder)
            inspectedFolders[game.id] = folder.uri
            if (inspectedFolders.size > 16) inspectedFolders.remove(inspectedFolders.keys.first())
            editor?.takeIf { it.game.id == game.id && it.game.folderUri == folder.uri }?.let { draft ->
                editor = draft.copy(folder = folder, game = draft.game.copy(engine = folder.engine,
                    kirikiriWebCompatible = folder.kirikiriWebCompatible, androidEdition = folder.androidEdition))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The editor offers an explicit rescan and folder picker if an old grant was revoked.
        }
    }
    val allDiscoverSourcesFailed = sourceList.isNotEmpty() && pending.isEmpty() &&
        feeds.size == sourceList.size && feeds.values.all { it.error != null }

    val failedCount = feeds.values.count { it.error != null }
    fun retryDiscover(option: GalSource? = null, failuresOnly: Boolean = false) = results.retry(option, failuresOnly)
    val canExpandSearch = discover && queryText.isNotEmpty() && sourceList.isNotEmpty() && sourceList.size < enabledSources.size &&
        pending.isEmpty() && feeds.size == sourceList.size
    val catalogue = GalCatalogControls(
        range = range, catalogueName = catalogueName, searching = searching, position = searchPosition,
        failed = failedCount, waiting = pending.size,
        selectedOrigin = discoverySelection.takeIf { activeSelection != null }, onChoose = ::chooseScope,
        onSearch = { visible ->
            searchOpen = visible
            if (!visible) {
                discoverQuery = ""
                searchSource = "all"
            }
        },
        recents = recents, suggestions = results.suggestions,
        onSubmit = { text ->
            recordQuery(text)
            discoverQuery = text.take(160)
        },
        onRemove = { term ->
            recents = recents.filterNot { it.equals(term, true) }
            searchPositions.forget(term)
            results.forget(term)
        },
        onClear = {
            recents = emptyList()
            searchPositions.forget(null)
            results.forget(null)
        },
    )

    fun openSourcePage(online: GalOnlineGame) {
        val destination = galProviderPage(online.source, online.pageUrl)
        if (destination == null || !openWebsite(destination, online.title)) notify("无法打开这个来源的发行页。")
    }

    fun openLocalOrDetail(game: GalGame, launch: Boolean) {
        if (working) return
        val online = game.storedGalOnlineGame()
        when {
            launch && currentGalDownloadPlatform == GalDownloadPlatform.ANDROID && game.androidPackageName != null && online != null -> {
                working = true
                scope.launch {
                    val ready = try {
                        isGalAppShortcutInstalled(context, game.androidPackageName, game.androidSigningKey, game.androidVersionCode)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        notify("暂时无法核对 Android 应用，请稍后重试。")
                        return@launch
                    } finally {
                        working = false
                    }
                    ensureActive()
                    if (!workspaceActive || lifecycle != Lifecycle.State.RESUMED) return@launch
                    val current = library.items.orEmpty().firstOrNull { it.id == game.id } ?: return@launch
                    if (current.androidPackageName != game.androidPackageName || current.androidSigningKey != game.androidSigningKey ||
                        current.androidVersionCode != game.androidVersionCode || current.runner != game.runner ||
                        current.onlineSource != game.onlineSource || current.onlinePage != game.onlinePage) return@launch
                    if (ready) play(current) else openLocalEditions(online, current.id)
                }
            }
            launch && (game.hasGalLaunchTarget() || game.browserPlayable) -> play(game)
            launch && game.folderUri != null -> editor = GalEditor(game)
            online != null && (launch || !game.hidden) -> openDetail(online, if (launch) GalDetailTab.EDITIONS else GalDetailTab.OVERVIEW, game.id)
            launch && game.onlinePage != null -> searchTitle(game.title)
            else -> editor = GalEditor(game, steamOnly = game.folderUri == null && game.steamId != null,
                page = if (launch) GalEditorPage.EDIT else GalEditorPage.OVERVIEW)
        }
    }

    fun openStageGame(game: GalGame, launch: Boolean) {
        if (!discover) return openLocalOrDetail(game, launch)
        val online = onlineById[game.id]?.main ?: return
        if (queryText.isNotEmpty()) selectedSearchId = online.stageId
        recordQuery(queryText)
        openDetail(online)
    }

    suspend fun addDownloadedApk(owner: GalOnlineGame?, key: String, file: GalDownloadedFile) {
        if (currentGalDownloadPlatform != GalDownloadPlatform.ANDROID || galBinaryPlatform(file.fileName) != GalDownloadPlatform.ANDROID ||
            library.downloads.gameState(key)?.file != file) return
        library.load()
        val app = readGalApkShortcut(context, file)
        if (library.downloads.gameState(key)?.file != file) return
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            val game = library.registerAndroidApp(owner, app)
            save { library.downloads.noteAndroidGame(key, file, game.id) }
        }
        currentCoroutineContext().ensureActive()
        val ready = isGalAppShortcutInstalled(context, app.packageName, app.signingKey, app.versionCode)
        if (!ready && lifecycle == Lifecycle.State.RESUMED && library.downloads.gameState(key)?.file == file &&
            !openGalInspectedApk(context, app)) notify("已入库。系统暂时无法打开 APK 安装器。")
    }

    // The overflow menu can return to a parked process from any tab. A stale click only
    // targets its original live window, never a new launch or a replacement session.
    val stageAvailable by rememberUpdatedState(acceptsStageInput)
    val runningActions = library.activeSessions.mapNotNull { id ->
        val game = recordsById[id]?.takeUnless { it.hidden } ?: return@mapNotNull null
        val live = library.runningGame(id)?.takeIf { it.display != null } ?: return@mapNotNull null
        ActionMenuEntry("回到游戏 · ${game.title}", enabled = !working, icon = Icons.Outlined.SportsEsports) {
            if (stageAvailable && !working) {
                if (library.runningGame(id) === live && currentRecords[id]?.hidden == false) playingId = id
                else notify("原游戏窗口已关闭。")
            }
        }
    }
    val websiteOpener = LocalGalWebsiteOpener provides ::openWebsite
    Box(modifier.fillMaxSize()) {
        GalgameStage(stageItems, selected, view, if (discover) discoverQuery else query, working || (!discover && !library.loaded),
            onNavigate = onNavigate, onView = ::selectView,
            onDownloads = { downloadQueueOpen = true },
            onCalendar = { discoveryTool = GalDiscoveryTool.CALENDAR },
            onRankings = { discoveryTool = GalDiscoveryTool.NEXTMOE_RANKINGS },
            onQuery = { if (discover) discoverQuery = it.take(160) else query = it.take(160) },
            onImport = {
                if (library.unreadable) notify("无法读取既有游戏库，已保留原数据。") else importing = true
            },
            onSelect = { id ->
                if (localSearch) searchSelection = id
                else if (!discover && refined) session.refinedSelections[localKey] = libraryFilter to id
                else if (!discover) librarySelections[localKey] = id
                else if (queryText.isEmpty()) onlineById[id]?.main?.let { session.catalogueOrigins[catalogueName] = it.stageId }
                else selectedSearchId = onlineById[id]?.main?.stageId
            },
            runningActions = runningActions,
            installedRelease = quickLaunch,
            installedAction = quickLaunch?.let { if (library.runningGame(it.id)?.display != null) "回到游戏" else it.playLabel() },
            onPlayInstalled = { game ->
                if (library.items?.any { it == game } == true) openLocalOrDetail(game, launch = true)
            },
            onPlay = { game -> openStageGame(game, launch = true) },
            onDetails = { game -> openStageGame(game, launch = false) },
            onToggleFavorite = { game -> scope.launch { library.load(); save {
                val group = onlineById[game.id].takeIf { discover }
                if (discover && group == null) return@save
                val online = group?.main
                val known = group?.origins.orEmpty().mapNotNull(library::onlineEntry).distinctBy(GalGame::id)
                val existing = known.firstOrNull { it.favorite } ?: known.firstOrNull()
                if (online != null && existing == null) library.addOnline(online, favorite = true)
                else library.toggleFavorite(existing?.id ?: game.id)
            } } }, modifier = Modifier.fillMaxSize().then(if (visit == null) routeArrival else Modifier),
            active = acceptsStageInput, searchRequest = searchRequest, searchBlocked = !stageVisible || working,
            loadingLibrary = !discover && !library.loaded,
            catalogue = catalogue,
            desktopProfileNavigation = desktopProfileNavigation,
            onStageBackChange = { stageBack = it },
            onControllerBack = { if (previousViews.isEmpty()) onExitToParent() else previousView() },
            clearFiltersLabel = when {
                resetPeriod -> "查看全部时间"
                resetTimeline -> "查看最近活动"
                else -> "清除筛选"
            },
            onClearFilters = when {
                resetTimeline -> ({
                    if (!resetPeriod) recentScopeName = GalRecentScope.ALL.name
                    if (resetPeriod || recentCounts[GalRecentScope.ALL.ordinal] == 0)
                        libraryFilter = libraryFilter.copy(period = GalHistoryPeriod.ALL)
                })
                filtersHideResults && library.loaded && !library.unreadable -> ({
                    libraryFilter = clearFilter
                    if (view == GalView.RECENT) recentScopeName = GalRecentScope.ALL.name
                })
                else -> null
            },
            primaryAction = { game ->
                val running = if (discover) null else library.runningGame(game.id)
                val action = when {
                    discover -> GalStageAction("查看详情")
                    running?.display != null -> GalStageAction("回到游戏")
                    running != null -> GalStageAction("游戏运行中", enabled = false)
                    library.isStarting(game.id) -> GalStageAction("正在启动游戏", enabled = false)
                    library.activeSaveGame == game.id -> GalStageAction("正在处理存档", enabled = false)
                    game.id in library.activeSessions -> GalStageAction("正在结算游玩", enabled = false)
                    game.androidPackageName != null && game.onlinePage != null -> when (galInstallationState(game, installationChecks)) {
                        true -> GalStageAction(game.playLabel())
                        false -> GalStageAction("查看安装")
                        null -> GalStageAction("检查安装中", enabled = false)
                    }
                    game.hasGalLaunchTarget() -> GalStageAction(game.playLabel())
                    game.folderUri != null -> GalStageAction("选择运行方式")
                    game.browserPlayable -> GalStageAction("网页版游玩")
                    game.onlinePage != null -> GalStageAction(if (game.storedGalOnlineGame() != null) "查看资源" else "查找资源")
                    else -> GalStageAction("关联游戏目录")
                }
                val summary = if (discover || view == GalView.RECENT && recentScope == GalRecentScope.REQUESTS) null
                    else library.lastPlayLabel(game)
                if (summary != null) action.copy(sessionSummary = summary) else action
            },
            sourceToolsLabel = when {
                discover -> (if (searching) "搜索来源" else "目录来源") + " · " + range.title
                libraryFilter != clearFilter -> "游戏库工具 · 筛选已启用"
                else -> "游戏库工具"
            },
            onSourceTools = { if (discover) sourcePickerOpen = true else libraryToolsOpen = true },
            emptyMessage = if (!discover) {
                when {
                    library.unreadable -> "暂时无法读取本机游戏库，已有数据未改动。"
                    resetPeriod -> "${period.title}没有匹配的记录"
                    resetTimeline && recentScope == GalRecentScope.OPENED -> "暂无确认打开的游戏，启动请求可在最近活动中查看"
                    resetTimeline -> "暂无匹配的启动请求"
                    filtersHideResults -> "当前筛选下没有匹配的游戏"
                    else -> null
                }
            } else when {
                sourceList.isEmpty() -> "当前范围没有可用来源，请选择或启用来源"
                pending.isNotEmpty() || feeds.size < sourceList.size -> "正在加载线上作品…"
                allDiscoverSourcesFailed -> "暂时连不上所选来源"
                failedCount > 0 -> "已响应的来源暂无匹配，另有 $failedCount 个来源异常"
                canExpandSearch -> "${range.title} 没有找到匹配的作品"
                queryText.isEmpty() && source in setOf(GalSource.BANGUMI, GalSource.TWO_D_FAN, GalSource.SAKUGAL, GalSource.TOUCHGAL) -> "搜索标题，查找${source?.title}作品"
                else -> "没有找到匹配的线上作品"
            },
            libraryFilter = libraryFilter,
            onLibraryFilter = { libraryFilter = it },
            statusCounts = statusCounts,
            recentScope = recentScope,
            recentCounts = recentCounts,
            onRecentScope = { recentScopeName = it.name },
            sourceStatus = when {
                !discover -> null
                sourceList.isEmpty() -> "选择来源"
                drafting -> "${sourceList.size} 个来源"
                pending.isNotEmpty() || feeds.size < sourceList.size ->
                    "已响应 ${feeds.keys.count { it !in pending }} / ${sourceList.size} 个来源"
                failedCount > 0 -> "$failedCount 个来源异常"
                else -> "${sourceList.size} 个来源"
            },
            onRefreshSources = if (discover && pending.isEmpty() && feeds.isNotEmpty() &&
                feeds.size == sourceList.size) ({ retryDiscover(failuresOnly = failedCount > 0) }) else null,
            onExpandSearch = if (canExpandSearch) ({ chooseScope("all") }) else null,
            onRetryEmpty = if (discover && failedCount > 0 && pending.isEmpty() && feeds.size == sourceList.size)
                ({ retryDiscover(failuresOnly = true) }) else null)

        visit?.let { visit ->
            val online = visit.game
            val catalogOrigins = groupsByOrigin[online.stageId]?.origins.orEmpty()
            detailUiState.SaveableStateProvider("detail:${visit.serial}") {
                val tabUiState = rememberSaveableStateHolder()
                CompositionLocalProvider(websiteOpener) {
                    GalOnlinePanel(online, visit.openingTab, catalogOrigins, enabledSources, library, library.loaded && !library.unreadable,
                        checks = installationChecks, preferredGameId = visit.preferredGameId,
                        active = active && !storageOpen && gameSurface == null && editor == null && launchIssue == null && website == null &&
                            !downloadQueueOpen && !runtimePanelOpen && !appPickerOpen && windowsEntryChoice == null && !working,
                        state = tabUiState, visitState = visit.state, modifier = routeArrival,
                        onDismiss = { closeDetail(visit) }, onOpen = ::openSourcePage,
                        onRelatedWork = ::openRelatedDetail,
                        onDownload = { owner, item -> library.downloads.startGame(item, owner) { registerArchive(owner, it) } },
                        onPrepare = { owner, downloadKey, password, destination ->
                            library.downloads.prepare(downloadKey, password, destination) { registerArchive(owner, it) }
                        },
                        onApk = ::addDownloadedApk,
                        onPlayInstalled = { play(it) },
                        onBind = { owner ->
                            val game = library.onlineEntry(owner) ?: owner.asGame()
                            editor = GalEditor(game, steamOnly = false)
                            chooseFolder()
                        },
                        onEdit = { game -> editor = GalEditor(game) },
                        onSave = { owner -> scope.launch {
                            if (save { library.addOnline(owner) }) notify("已加入游戏库。")
                        } },
                        onArtwork = { owner, image -> scope.launch {
                            if (save { library.setOnlineArtwork(owner, image) })
                                notify(if (image.kind == GalWorkImageKind.COVER) "已设为库封面。" else "已设为库横版图。")
                        } })
                }
            }
        }
        if (active && gameSurface == null) launching?.let { (title, runner) ->
            var visible by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { delay(220L); visible = true }
            if (visible) Row(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp)
                .widthIn(max = 480.dp).background(MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(18.dp))
                .padding(horizontal = 18.dp, vertical = 12.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val ink = MaterialTheme.colorScheme.inverseOnSurface
                Icon(Icons.Outlined.SportsEsports, null, Modifier.size(22.dp), tint = ink)
                Column(Modifier.weight(1f, fill = false)) {
                    Text("正在启动 · ${runner.displayTitle()}", color = ink, style = MaterialTheme.typography.labelLarge)
                    Text(title, color = ink, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (active && gameSurface != null && playingGame != null) key(playingSession) {
            val release: () -> Unit = {
                if (playingId == playingGame.id && library.runningGame(playingGame.id) === playingSession) playingId = null
            }
            BackHandler(true, onBack = release)
            gameSurface(playingGame.title, release)
        }
    }

    val showSourcePicker = sourcePickerOpen && discoveryTool == null && !downloadQueueOpen && visit == null && website == null
    if (showSourcePicker) GalPanel(if (searching) "本次搜索来源" else "目录来源", { sourcePickerOpen = false },
        maximumWidth = if (platformKind == PlatformKind.DESKTOP) 590.dp else 620.dp) {
        var categoryName by rememberSaveable { mutableStateOf(range.kind?.name) }
        val category = GalSourceKind.entries.firstOrNull { it.name == categoryName }
        val sections = remember { GalSource.entries.groupBy(GalSource::kind) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GalSourceChoice("全部来源", "已启用 ${enabledSources.size} / ${GalSource.entries.size}", range.all, enabled = true, modifier = Modifier.weight(1f)) {
                chooseScope("all")
                sourcePickerOpen = false
            }
            MotionIconButton(onClick = { downloadQueueOpen = true }, tooltip = "下载记录") {
                Icon(Icons.Outlined.Download, contentDescription = "下载记录", modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            GalChoiceMenu("更多浏览工具", overflowGlyph = 18.dp) {
                if (!drafting && sourceList.isNotEmpty()) add(ActionMenuEntry("刷新当前来源",
                    enabled = pending.isEmpty(), icon = Icons.Outlined.Refresh) { retryDiscover() })
                add(ActionMenuEntry("鲲站筛选", icon = Icons.Outlined.Tune) { discoveryTool = GalDiscoveryTool.KUNGAL_BROWSER })
                add(ActionMenuEntry("发行日历", icon = Icons.Outlined.CalendarMonth) { discoveryTool = GalDiscoveryTool.CALENDAR })
                add(ActionMenuEntry("NextMoe 榜单", icon = Icons.Outlined.Leaderboard) { discoveryTool = GalDiscoveryTool.NEXTMOE_RANKINGS })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ManagementResultFilter("全部类型", category == null, true) { categoryName = null }
            GalSourceKind.entries.forEach { kind ->
                ManagementResultFilter(kind.title, category == kind, true) { categoryName = kind.name }
            }
        }
        category?.let { kind ->
            val count = enabledSources.count { it.kind == kind }
            GalSourceChoice("仅看${kind.title}", "已启用 $count 个来源", range.kind == kind, count > 0, Modifier.fillMaxWidth()) {
                chooseScope(kind.name)
                sourcePickerOpen = false
            }
        }
        for (kind in GalSourceKind.entries) {
            if (category != null && category != kind) continue
            val options = sections[kind].orEmpty()
            if (category == null) Text("${kind.title} · ${options.count { it in enabledSources }} / ${options.size}",
                Modifier.padding(start = 10.dp, top = 8.dp).semantics { heading() },
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            for (option in options) key(option) {
                val enabled = option in enabledSources
                val result = feeds[option]
                val status = when {
                    option == GalSource.TOUCHGAL && !touchGalConfigured -> "待配置"
                    !enabled -> "已停用"
                    option in pending -> "读取中"
                    result?.error != null -> result.error
                    result != null -> "${result.games.size} 部"
                    else -> null
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    GalSourceChoice(option.title, status, source == option && enabled, enabled = enabled, modifier = Modifier.weight(1f),
                        alignStatus = result?.error == null) {
                        chooseScope(option.name)
                        sourcePickerOpen = false
                    }
                    if (result?.error != null && enabled && option !in pending) {
                        MotionIconButton(onClick = { retryDiscover(option) }, tooltip = "重试${option.title}") {
                            Icon(Icons.Outlined.Refresh, "重试${option.title}", Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    GalChoiceMenu("${option.title} 操作", overflowGlyph = 18.dp) {
                        add(ActionMenuEntry("打开站点", icon = Icons.Outlined.Language) {
                            if (!openWebsite(option.home, option.title)) notify("无法打开来源网站。")
                        })
                        if (option == GalSource.TOUCHGAL) {
                            add(ActionMenuEntry("授权设置", icon = Icons.Outlined.Lock) { touchGalSettings = !touchGalSettings })
                        }
                        if (option != GalSource.TOUCHGAL || touchGalConfigured) {
                            add(ActionMenuEntry(if (enabled) "停用" else "启用",
                                icon = if (enabled) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility) {
                                val next = if (enabled) hiddenSources + option.name else hiddenSources - option.name
                                hiddenSources = next
                                session.positions = GalSearchPositions()
                                if (enabled) clearDisabledSource(option)
                                scope.launch {
                                    sourceWrites.withLock {
                                        if (hiddenSources != next) return@withLock
                                        val stored = withContext(Dispatchers.IO) {
                                            sourcePrefs.edit().putStringSet("hidden", next).commit()
                                        }
                                        if (!stored) notify("无法保存来源设置。")
                                    }
                                }
                            })
                        }
                    }
                }
                if (option == GalSource.TOUCHGAL && touchGalSettings) CompositionLocalProvider(websiteOpener) {
                    GalTouchGalSettings { configured ->
                        accountRevision++
                        recents = emptyList()
                        session.positions = GalSearchPositions()
                        session.catalogueOrigins.clear()
                        session.toolMemory.page = null
                        touchGalConfigured = configured
                        if (!configured) clearDisabledSource(GalSource.TOUCHGAL)
                    }
                }
            }
        }
    }

    if (selectedOnlineDetail == null) discoveryTool?.let { tool ->
        discoveryToolState.SaveableStateProvider(tool.name) {
            val openWork: (GalOnlineGame) -> Unit = { work ->
                if (discoveryTool == tool && detailHistory.isEmpty()) openDetail(work)
            }
            val dismissTool = {
                if (discoveryTool == tool && detailHistory.isEmpty()) {
                    session.toolMemory.page = null
                    discoveryTool = null
                }
            }
            when (tool) {
                GalDiscoveryTool.CALENDAR -> GalKungalReleaseCalendar(openWork, dismissTool, session.toolMemory)
                GalDiscoveryTool.KUNGAL_BROWSER -> GalKungalDiscovery(openWork, dismissTool, session.toolMemory)
                GalDiscoveryTool.NEXTMOE_RANKINGS -> GalNextMoeRankings(openWork, dismissTool, session.toolMemory)
            }
        }
    }

    if (libraryToolsOpen && !downloadQueueOpen && visit == null) GalPanel("游戏库", { libraryToolsOpen = false }) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = { downloadQueueOpen = true }) { Text("下载记录") }
            MotionTextButton(onClick = {
                libraryToolsOpen = false
                rootNavigation.requestStorage()
            }) { Text("游戏与存档空间") }
        }
        GalLibraryTools(library, libraryFilter, view, recentScope, { recentScopeName = it.name },
            filtered, { libraryFilter = it }, enabled = library.loaded && !library.unreadable && !working)
    }

    if (importing) GalPanel("添加游戏", { importing = false }, dismissEnabled = !working) {
        Text("本地游戏", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        Text("选择解压后的目录，自动查找启动文件和插画。", color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        MotionButton(onClick = { chooseFolder() }, enabled = !working, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("选择游戏目录")
        }
        if (platformKind == PlatformKind.DESKTOP) MotionTextButton(onClick = { batchFolderPicker.launch(null) }, enabled = !working) {
            Text("批量扫描游戏文件夹")
        }
        if (platformKind == PlatformKind.ANDROID) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton(onClick = { importing = false; appPickerOpen = true }, enabled = !working) { Text("添加已安装游戏") }
                MotionTextButton(onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive")) }, enabled = !working) { Text("添加本地 APK") }
                MotionTextButton(onClick = { pspPicker.launch(arrayOf("*/*")) }, enabled = !working) { Text("选择 PSP 游戏文件") }
                MotionTextButton(onClick = { importing = false; runtimeEntry = null; runtimePanelOpen = true }, enabled = !working) { Text("安卓运行工具") }
            }
        }
        Text("线上作品", Modifier.semantics { heading() }.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = { importing = false; selectView(GalView.DISCOVER) }, enabled = !working) {
                Text("从线上来源找游戏")
            }
            MotionTextButton(onClick = { importing = false; downloadQueueOpen = true }, enabled = !working) {
                Text("查看下载与解压记录")
            }
        }
    }

    if (appPickerOpen) GalInstalledAppPicker(onDismiss = { appPickerOpen = false }, busy = working, onSelect = { app ->
        addAndroidEntry { library.registerAndroidApp(null, app) }
    })

    editor?.let { current -> key(current.game.id) {
        val storedGame = recordsById[current.game.id]
        val stored = storedGame != null
        fun showOverview(game: GalGame) {
            editor = GalEditor(game, steamOnly = game.folderUri == null && game.steamId != null, page = GalEditorPage.OVERVIEW)
        }
        if (current.page == GalEditorPage.OVERVIEW && storedGame != null) {
            val mode = galEntryMode(storedGame, library, installationChecks)
            CompositionLocalProvider(LocalGalWebsiteOpener provides ::openWebsite) {
                GalLocalOverview(storedGame, library, mode, working || library.activeSaveGame == storedGame.id,
                    current.inputs.record,
                    onDismiss = { editor = null },
                    onEdit = { editor = GalEditor(storedGame, steamOnly = current.steamOnly, page = GalEditorPage.EDIT_FROM_OVERVIEW) },
                    onPlay = {
                        editor = null
                        openLocalOrDetail(storedGame, launch = true)
                    },
                    onFind = {
                        editor = null
                        val origin = storedGame.storedGalOnlineGame()
                        if (origin != null) openLocalEditions(origin, storedGame.id)
                        else searchTitle(storedGame.title)
                    })
            }
        } else if (current.page == GalEditorPage.OVERVIEW || !library.loaded || library.unreadable) {
            GalPanel("本机作品", { editor = null }) {
                Text(if (!library.loaded) "正在读取游戏库…" else "暂时无法读取这条游戏记录。")
            }
        } else GalgameEditor(current, storedGame, working || current.inputs.committing, metadataLocks = storedGame?.lockedMetadata.orEmpty(),
            openWebsite = ::openWebsite, onChange = {
                if (!working && !current.inputs.committing && editor?.inputs === current.inputs) editor = it
            },
            onDismiss = {
                if (!working) {
                    if (storedGame != null && current.page == GalEditorPage.EDIT_FROM_OVERVIEW) showOverview(storedGame)
                    else editor = null
                }
            }, onFolder = { chooseFolder() },
            onManageCore = { game ->
                runtimeEntry = game
                runtimePanelOpen = true
            },
            onInspect = {
                if (!working) {
                    working = true
                    scope.launch {
                        try {
                            val folder = refreshGalAndroidFolder(context, current.game)
                                ?: error("请先选择游戏目录。")
                            val latest = editor?.takeIf { it.game.id == current.game.id && it.game.folderUri == folder.uri }
                            if (latest != null) {
                                editor = latest.copy(folder = folder, game = latest.game.copy(engine = folder.engine,
                                    androidEdition = folder.androidEdition, kirikiriWebCompatible = folder.kirikiriWebCompatible))
                                if (stored) library.updateAndroidInspection(current.game.id, folder)
                                notify("已重新识别本机发行版。")
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            notify(failure.message?.take(220) ?: "无法读取游戏文件，请重新选择目录。")
                        } finally { working = false }
                    }
                }
            },
            onPickArt = { current.inputs.pickingArtwork = it; imagePicker.launch(arrayOf("image/*")) },
            onPickLocale = { current.inputs.pickingLocale = true; localePicker.launch(null) },
            onOverview = { if (!working && storedGame != null) showOverview(storedGame) },
            onSave = { draft ->
                val matching = draft.game.folderUri?.let { library.matchFolder(it, draft.executable) }
                    ?.takeIf { !stored && it.id != draft.game.id }
                val previous = matching ?: draft.game
                val game = draft.game.copy(id = previous.id, title = draft.title.trim(),
                    executable = galRelativePath(draft.executable), steamId = draft.steam.trim().toIntOrNull(),
                    runner = draft.runner, cover = draft.cover, artwork = draft.artwork,
                    synopsis = draft.synopsis, bangumiId = draft.bangumiId,
                    vndbId = draft.vndbId, aliases = draft.aliases,
                    favorite = previous.favorite, addedAt = previous.addedAt, lastOpenedAt = previous.lastOpenedAt)
                if (!working) {
                    working = true
                    scope.launch {
                        if (draft.inputs.committing || editor?.inputs !== draft.inputs) {
                            working = false
                            return@launch
                        }
                        draft.inputs.committing = true
                        try {
                            val existing = library.items.orEmpty().firstOrNull { it.id == game.id }
                            if (existing != null && !library.canChangeLaunchTarget(existing, game)) {
                                notify("请先退出游戏并等待存档处理完成，再修改启动位置或方式。")
                                return@launch
                            }
                            if (existing != null && platformKind == PlatformKind.ANDROID) {
                                val prior = existing.requestedRunner?.takeIf { it.inKayo } ?: resolveGalRunner(existing)
                                if (prior.inKayo && (existing.folderUri != game.folderUri || prior != resolveGalRunner(game)))
                                    protectGalCoreSwitch(context, existing.copy(runner = prior))
                            }
                            if (save { library.save(game) } && editor?.inputs === draft.inputs) {
                                if (!stored) {
                                    selectView(GalView.STAGE)
                                    session.filters.getValue(GalView.STAGE).value = GalLibraryFilter()
                                    query = ""
                                    librarySelections[GalView.STAGE.name] = game.id
                                }
                                if (stored && draft.page == GalEditorPage.EDIT_FROM_OVERVIEW) showOverview(game)
                                else editor = null
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            notify(failure.message?.take(240) ?: "存档保护未完成，请重试切换。")
                        } finally {
                            draft.inputs.committing = false
                            working = false
                        }
                    }
                }
            },
            onRemove = {
                if (current.game.id in library.activeSessions || library.isStarting(current.game.id) ||
                    current.game.id == library.activeSaveGame || hasLiveGalHost(current.game.id)) {
                    notify("请先退出游戏，等待存档处理完成。")
                }
                else if (current.game.id in library.failedPlaytimes) notify("请先返回作品详情，重试保存游玩时长。")
                else if (!working) {
                    working = true
                    scope.launch {
                        if (current.inputs.committing || editor?.inputs !== current.inputs) {
                            working = false
                            return@launch
                        }
                        current.inputs.committing = true
                        try {
                            if (save { library.remove(current.game.id) } && editor?.inputs === current.inputs) {
                                librarySelections.filterValues { it == current.game.id }.keys.forEach { librarySelections.remove(it) }
                                session.refinedSelections.filterValues { it.second == current.game.id }.keys.forEach {
                                    session.refinedSelections.remove(it)
                                }
                                editor = null
                            }
                        } finally {
                            current.inputs.committing = false
                            working = false
                        }
                    }
                }
            })
    } }

    if (runtimePanelOpen) GalPanel(runtimeEntry?.let { "管理《${it.title}》的运行器" } ?: "安卓运行工具",
        { runtimePanelOpen = false; runtimeEntry = null }) {
        GalRuntimeManagement(context, runtimeEntry, runtimeEntry?.let(::resolveGalRunner), library.downloads, ::notify)
    }

    windowsEntryChoice?.let { choice ->
        GalWindowsEntryPicker(choice, onDismiss = { windowsEntryChoice = null },
            onPlay = { file -> play(choice.game, windowsEntry = file) }, onLocate = {
                windowsEntryChoice = null
                editor = GalEditor(choice.game)
                chooseFolder()
            })
    }

    launchIssue?.let { issue -> GalPanel(
        if (platformKind == PlatformKind.ANDROID && issue.result.status in setOf(GalLaunchStatus.RUNNER_MISSING, GalLaunchStatus.SETUP_REQUIRED))
            "准备运行组件" else "暂时无法启动", { launchIssue = null }) {
        Text(issue.game.title, style = MaterialTheme.typography.titleMedium)
        Text(issue.runner.displayTitle(), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge)
        Text(issue.result.message, Modifier.fillMaxWidth().background(
            MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp)).padding(12.dp),
            color = MaterialTheme.colorScheme.onErrorContainer)
        if (issue.result.status in setOf(GalLaunchStatus.RUNNER_MISSING, GalLaunchStatus.SETUP_REQUIRED)) {
            if (platformKind == PlatformKind.ANDROID) {
                GalRuntimeManagement(context, issue.game, issue.runner, library.downloads, ::notify,
                    onPlayReady = { play(issue.game, issue.runner) })
            }
        }
        val alternatives = remember(issue) { galRunnersForGame(issue.game).filter { it != issue.runner } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (issue.game.hasWindowsFolder) {
                MotionButton(onClick = { play(issue.game, showWindowsChoices = true) }) { Text("查找启动文件") }
                MotionTextButton(onClick = {
                    launchIssue = null
                    editor = GalEditor(issue.game)
                    chooseFolder()
                }) { Text("重新定位游戏目录") }
            } else {
                MotionButton(onClick = { play(issue.game, issue.runner) }) { Text("重试开始游戏") }
                MotionTextButton(onClick = { launchIssue = null; editor = GalEditor(issue.game) }) { Text("管理游戏") }
            }
            alternatives.forEach { runner ->
                MotionTextButton(onClick = { play(issue.game, runner) }) { Text("用 ${runner.displayTitle()} 启动") }
            }
        }
    } }
    if (downloadQueueOpen && editor == null && website == null && windowsEntryChoice == null) {
        downloadQueueState.SaveableStateProvider("queue") {
            GalDownloadQueue(library, onDismiss = ::dismissDownloads,
                onViewWork = { work ->
                    downloadQueueOpen = false
                    val edition = galDirectCatalog.firstOrNull { it.stageId == work.stageId }?.let(::galAuthorGameForDevice) ?: work
                    detailHistory = detailHistory + GalDetailVisit(edition, GalDetailTab.EDITIONS,
                        nextDetailSerial++, returnToDownloads = true)
                },
                onPlay = { game -> dismissDownloads(); openLocalOrDetail(game, launch = true) },
                onEdit = { game -> editor = GalEditor(game) },
                onPrepare = { owner, key, password, destination ->
                    library.downloads.prepare(key, password, destination) { registerArchive(owner, it) }
                },
                onInstallApk = ::addDownloadedApk)
        }
    }
    website?.let { page ->
        key(page) {
            GalWebsitePanel(page, onDismiss = { website = null },
                onDownload = { item -> library.downloads.startGame(item, null) { registerArchive(null, it) } },
                onShowDownloads = {
                    website = null
                    touchGalSettings = false
                    runtimePanelOpen = false
                    downloadQueueOpen = true
                })
        }
    }
    if (storageOpen && active && gameSurface == null) {
        GalStoragePanel(library, canManage = baseAvailable && !working,
            onDismiss = rootNavigation::dismissStorage,
            onDownloads = {
                if (baseAvailable && !working) {
                    rootNavigation.dismissStorage()
                    downloadQueueOpen = true
                }
            })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalWindowsEntryPicker(
    choice: GalWindowsEntryChoice, onDismiss: () -> Unit, onPlay: (String) -> Unit, onLocate: () -> Unit,
) {
    var selection by remember(choice.game.id, choice.paths) { mutableStateOf<String?>(choice.paths.singleOrNull()) }
    var filter by remember(choice) { mutableStateOf("") }
    val matches = remember(choice, filter) {
        if (filter.isBlank()) choice.paths else choice.paths.filter { it.contains(filter.trim(), ignoreCase = true) }
    }
    val visibleChoice = selection?.takeIf { it in matches }
    GalPanel("选择启动文件", onDismiss, footer = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MotionTextButton(onClick = onLocate) { Text("重新定位游戏目录") }
            if (choice.paths.isNotEmpty()) MotionButton(onClick = { visibleChoice?.let(onPlay) }, enabled = visibleChoice != null) {
                Text("记住并开始游戏")
            }
        }
    }) {
        Text(choice.game.title, style = MaterialTheme.typography.titleMedium)
        if (choice.paths.isEmpty()) Text("此目录没有找到游戏的 EXE。若发行版包含安装程序，完成安装后选择安装目录。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (choice.paths.size > 5) {
            MangaFormField(filter, { filter = it.take(160) }, label = { Text("筛选文件名或路径") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            if (matches.isEmpty()) MotionTextButton(onClick = { filter = "" }) { Text("没有匹配的文件，清除筛选") }
        }
        matches.forEach { path -> key(path) {
            val isSelected = selection == path
            MotionTextButton(onClick = { selection = path },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { selected = isSelected }
                    .then(if (isSelected) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = .09f),
                        RoundedCornerShape(12.dp)) else Modifier)) {
                Icon(Icons.Outlined.SportsEsports, null, Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(path.substringAfterLast('/'), style = MaterialTheme.typography.titleSmall)
                    val directory = path.substringBeforeLast('/', "")
                    if (directory.isNotBlank()) Text(directory, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (isSelected) Icon(Icons.Outlined.Check, null, Modifier.size(17.dp))
            }
        } }
    }
}

@Composable
private fun GalSourceChoice(title: String, status: String?, checked: Boolean, enabled: Boolean, modifier: Modifier,
    alignStatus: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val window = LocalMangaWindow.current
    val inline = alignStatus && platformKind == PlatformKind.DESKTOP && window.width >= 420.dp * window.fontScale.coerceAtLeast(1f)
    MotionTextButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp)
        .semantics { selected = checked }
        .then(if (checked) Modifier.background(colors.primary.copy(alpha = .09f), RoundedCornerShape(14.dp)) else Modifier),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = when {
                !enabled -> colors.onSurfaceVariant
                checked -> colors.primary
                else -> colors.onSurface
            })
            if (!inline && status != null) Text(status, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (inline && status != null) Text(status, textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (checked || inline) Box(Modifier.width(23.dp), contentAlignment = Alignment.CenterEnd) {
            if (checked) Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(17.dp), tint = colors.primary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalgameEditor(
    draft: GalEditor,
    storedGame: GalGame?,
    busy: Boolean,
    metadataLocks: Set<GalMetadataField>,
    openWebsite: (String, String) -> Boolean,
    onChange: (GalEditor) -> Unit,
    onDismiss: () -> Unit,
    onFolder: () -> Unit,
    onInspect: () -> Unit,
    onManageCore: (GalGame) -> Unit,
    onPickArt: (ArtTarget) -> Unit,
    onPickLocale: () -> Unit,
    onOverview: () -> Unit,
    onSave: (GalEditor) -> Unit,
    onRemove: () -> Unit,
) {
    val stored = storedGame != null
    val initial = remember(draft.game.id) { storedGame ?: draft.original }
    var discardToOverview by remember(draft.game.id) { mutableStateOf<Boolean?>(null) }
    var deleteConfirmation by remember(draft.game.id) { mutableStateOf(false) }
    var coverUrl by draft.inputs.cover
    var artworkUrl by draft.inputs.artwork
    var editingUrls by draft.inputs.editingUrls
    var urlError by remember(draft.game.id) { mutableStateOf(false) }
    val device = currentGalDownloadPlatform
    val preview = draft.game.copy(runner = draft.runner, steamId = draft.steam.trim().toIntOrNull(),
        executable = galRelativePath(draft.executable))
    val availableRunners = galRunnersForGame(preview)
    val selectedRunner = resolveGalRunner(preview)
    val executableValid = draft.executable.isBlank() || galRelativePath(draft.executable)?.endsWith(".exe", ignoreCase = true) == true
    val canSave = !busy && draft.title.isNotBlank() && executableValid &&
        (stored || preview.folderUri != null || availableRunners.isNotEmpty() || preview.onlinePage != null)
    val urlsPending = coverUrl.isNotBlank() || artworkUrl.isNotBlank()
    fun leave(toOverview: Boolean) {
        if (busy) return
        if (deleteConfirmation) deleteConfirmation = false
        else if (urlsPending || draft.hasChanges(initial)) discardToOverview = toOverview
        else if (toOverview) onOverview() else onDismiss()
    }
    fun withImageUrls(): GalEditor? {
        if (!urlsPending) return draft
        val cover = galGameArt(coverUrl)
        val artwork = galGameArt(artworkUrl)
        urlError = (coverUrl.isNotBlank() && cover == null) || (artworkUrl.isNotBlank() && artwork == null)
        return if (urlError) null else draft.copy(cover = cover ?: draft.cover, artwork = artwork ?: draft.artwork)
    }
    fun closeUrls() {
        editingUrls = false
        urlError = false
        coverUrl = ""
        artworkUrl = ""
    }

    @Composable
    fun RecordDetails() {
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("封面与原画", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (!editingUrls) MotionTextButton(onClick = { editingUrls = true }) { Text("通过网址换图") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GalRecordPreview(draft.cover, "当前封面", Modifier.weight(.31f).height(112.dp))
            GalRecordPreview(draft.artwork, "当前横版原画", Modifier.weight(.69f).height(112.dp))
        }
        if (editingUrls) {
            MangaFormField(coverUrl, { coverUrl = it.take(2048); urlError = false }, enabled = !busy, label = { Text("封面图片网址") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            MangaFormField(artworkUrl, { artworkUrl = it.take(2048); urlError = false }, enabled = !busy, label = { Text("横版图片网址") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            if (urlError) Text("请输入完整的 HTTPS 图片网址。", color = MaterialTheme.colorScheme.error)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton(onClick = {
                    withImageUrls()?.let { updated ->
                        onChange(updated)
                        closeUrls()
                    }
                }, enabled = !busy && urlsPending) { Text("预览图片") }
                MotionTextButton(onClick = ::closeUrls, enabled = !busy) { Text("取消换图") }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton(onClick = { onPickArt(ArtTarget.COVER) }, enabled = !busy) { Text(if (draft.cover == null) "选择封面" else "更换封面") }
                MotionTextButton(onClick = { onPickArt(ArtTarget.BACKDROP) }, enabled = !busy) { Text(if (draft.artwork == null) "选择横版原画" else "更换横版原画") }
                if (draft.cover != null) MotionTextButton(onClick = { onChange(draft.copy(cover = null)) }) { Text("移除封面") }
                if (draft.artwork != null) MotionTextButton(onClick = { onChange(draft.copy(artwork = null)) }) { Text("移除原画") }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text("作品资料", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            draft.game.catalogReference?.let { ref ->
                MotionTextButton(onClick = { openWebsite(ref.page, ref.source.title) }) { Text("查看${ref.source.title}关联资料") }
                MotionTextButton(onClick = { onChange(draft.copy(game = draft.game.copy(catalogReference = null))) }) { Text("取消资料页关联") }
            }
            draft.bangumiId?.let { id ->
                MotionTextButton(onClick = { openWebsite("https://bgm.tv/subject/$id", "Bangumi") }) { Text("查看 Bangumi 条目") }
                MotionTextButton(onClick = { onChange(draft.copy(bangumiId = null)) }) { Text("解除 Bangumi 关联") }
            }
            draft.vndbId?.let { id ->
                MotionTextButton(onClick = { openWebsite("https://vndb.org/$id", "VNDB") }) { Text("查看 VNDB 条目") }
                MotionTextButton(onClick = { onChange(draft.copy(vndbId = null)) }) { Text("解除 VNDB 关联") }
            }
        }
        MangaFormField(draft.synopsis, { onChange(draft.copy(synopsis = it.take(6000))) },
            enabled = !busy, label = { Text("简介") }, maxLines = 4, modifier = Modifier.fillMaxWidth())
        CompositionLocalProvider(LocalGalWebsiteOpener provides openWebsite) {
            GalMetadataPicker(draft.game.id, draft.title) { match ->
                val reference = galProviderPage(match.source, match.pageUrl)?.let { GalCatalogReference(match.source, it) }
                onChange(draft.copy(game = draft.game.copy(catalogReference = reference), title = draft.title.ifBlank { match.title }.take(200),
                    synopsis = if (GalMetadataField.SYNOPSIS in metadataLocks) draft.synopsis else draft.synopsis.ifBlank { match.synopsis }.take(6000),
                    cover = if (GalMetadataField.COVER in metadataLocks) draft.cover else draft.cover ?: match.cover,
                    artwork = if (GalMetadataField.ARTWORK in metadataLocks) draft.artwork else draft.artwork ?: match.artwork,
                    bangumiId = match.bangumiId ?: draft.bangumiId, vndbId = match.vndbId ?: draft.vndbId,
                    aliases = normalizedGalAliases(draft.aliases + match.aliases + listOf(match.title).filterNot { it == draft.title })))
            }
            GalPatchControls(draft.title, draft.vndbId, draft.aliases, draft.bangumiId,
                draft.game.catalogReference?.takeIf { it.source == GalSource.TWO_D_FAN }?.page
                    ?: draft.game.onlinePage.takeIf { draft.game.onlineSource == GalSource.TWO_D_FAN },
                draft.game.onlinePage.takeIf { draft.game.onlineSource == GalSource.KUNGAL })
        }

        if (stored) MotionTextButton(onClick = { deleteConfirmation = true }, enabled = !busy) { Text("移除游戏记录") }
    }

    GalPanel(if (stored) "编辑作品" else "确认导入", { leave(toOverview = false) }, dismissEnabled = !busy,
        maximumWidth = if (deleteConfirmation) 500.dp else 960.dp,
        supportingContent = if (deleteConfirmation) null else ({ RecordDetails() }),
        footerInHeader = !deleteConfirmation,
        footer = {
            if (!deleteConfirmation) {
                MotionButton(onClick = {
                    val changed = withImageUrls()
                    if (changed != null) onSave(changed) else PlatformNotices.show("图片网址无效，请修正或取消换图。")
                }, enabled = canSave) {
                    Text(when {
                        busy -> "处理中…"
                        stored -> "保存修改"
                        else -> "加入游戏库"
                    }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }) {
        if (deleteConfirmation) {
            Text("从漫流移除《${draft.title}》的游戏库记录？本地文件会保留。")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton(onClick = { deleteConfirmation = false }) { Text("返回") }
                MotionButton(onClick = onRemove, enabled = !busy) { Text("移除记录") }
            }
            return@GalPanel
        }
        if (stored && draft.page == GalEditorPage.EDIT) MotionTextButton(onClick = { leave(toOverview = true) }, enabled = !busy) {
            Text("查看本机作品与存档")
        }
        MangaFormField(draft.title, { onChange(draft.copy(title = it.take(200))) },
            enabled = !busy, label = { Text("作品名") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        if (device == GalDownloadPlatform.ANDROID && (draft.game.androidPackageName != null || draft.game.pspDocumentUri != null)) {
            Text(draft.game.androidPackageName ?: "本机 PSP 文件", style = MaterialTheme.typography.bodySmall)
        } else if (draft.steamOnly && draft.game.folderUri == null) {
            MotionTextButton(onClick = onFolder, enabled = !busy) { Text("绑定本地游戏目录") }
        } else {
            Text("游戏位置", style = MaterialTheme.typography.titleSmall)
            Text(draft.folder?.title ?: draft.game.folderUri?.substringAfterLast('/')?.take(140).orEmpty(),
                style = MaterialTheme.typography.bodySmall)
            MotionTextButton(onClick = onFolder, enabled = !busy) { Text(if (draft.game.folderUri == null) "选择目录" else "重新选择目录") }
            if (device == GalDownloadPlatform.ANDROID && preview.folderUri != null) {
                MotionTextButton(onClick = onInspect, enabled = !busy) { Text("重新识别发行版") }
                preview.androidEdition?.limitation?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (draft.folder?.runnerPathAvailable == false && availableRunners.none { it.inKayo })
                    Text("外部运行器需要内部存储或 SD 卡上的本地游戏目录。", style = MaterialTheme.typography.bodySmall)
            }
            if (device == GalDownloadPlatform.ANDROID && preview.engine != GalEngine.UNKNOWN) {
                Text("作品引擎 · " + (preview.androidEdition?.renpyVersion?.let { "Ren’Py $it" } ?: preview.engine.title))
            }
            if (device == GalDownloadPlatform.WINDOWS || preview.folderUri?.startsWith("content:") == true &&
                    preview.androidEdition?.windowsExecutables?.isNotEmpty() == true) {
                MangaFormField(draft.executable, { onChange(draft.copy(executable = it.take(1024))) },
                    enabled = !busy, label = { Text("启动文件 · 相对于游戏目录") }, singleLine = true, isError = !executableValid,
                    supportingText = { if (!executableValid) Text("请输入游戏目录下的 .exe 路径") },
                    modifier = Modifier.fillMaxWidth())
                val choices = if (device == GalDownloadPlatform.ANDROID) preview.androidEdition?.windowsExecutables?.keys.orEmpty()
                    else draft.folder?.executables.orEmpty()
                if (choices.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    choices.forEach { file -> MotionTextButton(onClick = { onChange(draft.copy(executable = file)) }) { Text(file) } }
                }
            }
        }

        if (device == GalDownloadPlatform.ANDROID) {
            GalCompatibilityInfo(preview)
            if (stored) GalLastHostDetails(draft.game)
        }
        if (availableRunners.isNotEmpty()) {
            Text("启动方式", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            if (availableRunners.size == 1 && selectedRunner != GalRunner.AUTO) Text(selectedRunner.displayTitle())
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (draft.runner != GalRunner.AUTO && availableRunners.any { it.inKayo })
                    MotionTextButton(onClick = { onChange(draft.copy(runner = GalRunner.AUTO)) }) { Text("恢复自动选择") }
                if (selectedRunner == GalRunner.AUTO) Text("选择外部运行器后保存即可启用。", style = MaterialTheme.typography.bodySmall)
                availableRunners.forEach { runner ->
                    ManagementResultFilter(runner.displayTitle(), selectedRunner == runner, !busy) {
                        if (selectedRunner != runner) onChange(draft.copy(runner = runner))
                    }
                }
            }
        }
        if (device == GalDownloadPlatform.ANDROID && selectedRunner in setOf(GalRunner.KIRIKIRI_WEB,
                GalRunner.KIRIKIRI_NATIVE, GalRunner.ONS_NATIVE, GalRunner.RENPY, GalRunner.ENGINEHOST,
                GalRunner.PPSSPP, GalRunner.WINLATOR)) {
            MotionTextButton(onClick = { onManageCore(preview) }, enabled = !busy) { Text("管理此作品的运行器") }
        }
        if (selectedRunner == GalRunner.WINDOWS && preview.hasWindowsFolder) {
            val inside = draft.game.preferEmbeddedWindow
            GalSourceChoice("在漫流窗口内游玩", if (inside) "切区时隐藏画面，回到游戏后继续。部分游戏只能独立运行。" else "启动时使用独立窗口",
                inside, !busy, Modifier.fillMaxWidth()) {
                onChange(draft.copy(game = draft.game.copy(preferEmbeddedWindow = !inside)))
            }
        }
        if (selectedRunner == GalRunner.WINDOWS_JAPANESE) {
            val launcherName = draft.game.localeLauncherUri?.substringAfterLast('/') ?: "还未选择"
            Text("日语启动工具 · $launcherName", style = MaterialTheme.typography.bodySmall)
            MotionTextButton(onClick = onPickLocale, enabled = !busy) { Text("选择 LEProc.exe 或 LRProc.exe") }
        }
    }
    discardToOverview?.let { toOverview ->
        GalDiscardChanges("作品资料", onCancel = { discardToOverview = null }, onDiscard = {
            discardToOverview = null
            if (!busy) {
                if (toOverview) onOverview() else onDismiss()
            }
        })
    }
}

@Composable
internal fun GalLastHostDetails(game: GalGame) {
    val context = LocalMangaContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var receipt by remember(context, game.id) { mutableStateOf<GalHostReceipt?>(null) }
    var unreadable by remember(context, game.id) { mutableStateOf(false) }
    LaunchedEffect(context, game.id, lifecycle) {
        if (lifecycle == Lifecycle.State.RESUMED) {
            galHostFinishes.onSubscription { emit(game.id) }.collect { id ->
                if (id != game.id) return@collect
                try {
                    receipt = galReceiptForGame(context, id)
                    unreadable = false
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    unreadable = true
                }
            }
        }
    }
    if (unreadable) {
        Text("暂时无法读取最近的游玩回执。", style = MaterialTheme.typography.bodySmall)
        return
    }
    val last = receipt
    val route = game.requestedRunner
    if (route != null && !route.inKayo && game.lastRequestAt >= (last?.closedAt ?: 0L)) {
        Text("上次已请求 ${route.title} 打开；游玩和存档由外部应用管理。", style = MaterialTheme.typography.bodySmall)
    } else if (route?.inKayo == true && game.lastRequestAt > (last?.closedAt ?: last?.firstFrameAt ?: 0L) &&
        (last == null || last.closedAt != null)) {
        Text("已请求启动 ${route.title}，尚未收到本次游戏画面。", style = MaterialTheme.typography.bodySmall)
    }
    if (last != null) {
        val name = GalRunner.entries.firstOrNull { it.name == last.core }?.title ?: last.core
        val status = if (last.firstFrameAt == null) "未收到首帧" else "已出首帧 · 前台 ${galTrackedTime(last.activeMillis)}"
        Text("最近的游戏会话 · $name\n$status", style = MaterialTheme.typography.bodySmall)
        last.saveResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun GalPanel(
    title: String,
    onDismiss: () -> Unit,
    dismissEnabled: Boolean = true,
    footer: (@Composable () -> Unit)? = null,
    maximumWidth: Dp = 620.dp,
    scrollContent: Boolean = true,
    supportingContent: (@Composable () -> Unit)? = null,
    footerInHeader: Boolean = false,
    content: @Composable () -> Unit,
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val mainContent by rememberUpdatedState(content)
    val secondaryContent by rememberUpdatedState(supportingContent)
    val placeContent = remember { movableContentOf { mainContent() } }
    val placeSupportingContent = remember { movableContentOf { secondaryContent?.invoke() } }
    MotionDialog(visible = true, onDismissRequest = { if (dismissEnabled) onDismiss() }, maximumWidth = maximumWidth,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = isCompactLandscapeViewport(maxWidth, maxHeight)
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val split = supportingContent != null && maxWidth >= (if (compact) 596.dp else 724.dp) * fontScale
            val inlineFooter = footerInHeader && compact && maxWidth >= 480.dp && LocalDensity.current.fontScale <= 1.6f
            val mainScroll = rememberScrollState()
            val secondaryScroll = rememberScrollState()
            val space = if (compact) 5.dp else if (desktop) 8.dp else 10.dp
            GalPanelSurface(compact) {
                Column(Modifier.fillMaxWidth().heightIn(max = 680.dp)
                    .padding(horizontal = if (compact) 12.dp else if (desktop) 18.dp else 22.dp,
                        vertical = if (compact) 5.dp else if (desktop) 14.dp else 22.dp),
                    verticalArrangement = Arrangement.spacedBy(space)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(title, style = if (compact || desktop) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).semantics { heading() })
                        if (inlineFooter && footer != null) footer()
                        GalPanelClose(onDismiss, enabled = dismissEnabled)
                    }
                    if (!compact) Spacer(Modifier.fillMaxWidth().height(1.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f)))
                    if (split) {
                        Row(Modifier.fillMaxWidth().weight(1f, fill = false),
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 18.dp else 24.dp)) {
                            GalPanelColumn(Modifier.weight(1f), mainScroll, space) { placeContent() }
                            GalPanelColumn(Modifier.weight(1f), secondaryScroll, space) { placeSupportingContent() }
                        }
                    } else {
                        GalPanelColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
                            mainScroll.takeIf { scrollContent }, space) {
                            placeContent()
                            if (supportingContent != null) placeSupportingContent()
                        }
                    }
                    if (!inlineFooter && footer != null) {
                        if (desktop) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { footer() }
                        else footer()
                    }
                }
            }
        }
    }
}
