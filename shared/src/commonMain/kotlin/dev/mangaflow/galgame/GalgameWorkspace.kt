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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.ui.isCompactLandscapeViewport
import dev.mangaflow.ui.onlineVisible
import dev.mangaflow.ui.rememberGameAgendaInfo
import dev.mangaflow.ui.rememberPersonalPicksEnabled
import dev.mangaflow.ui.TodayKind
import dev.mangaflow.ui.todayVisible
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.localToday
import kotlinx.datetime.TimeZone
import dev.mangaflow.ui.platform.rememberFolderPicker
import dev.mangaflow.ui.platform.rememberOpenDocumentPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

internal enum class ArtTarget { COVER, BACKDROP }
internal enum class GalDiscoveryTool(val provider: GalSource) {
    CALENDAR(GalSource.KUNGAL), KUNGAL_BROWSER(GalSource.KUNGAL), NEXTMOE_RANKINGS(GalSource.NEXTMOE),
}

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
    var locationIssue by mutableStateOf<String?>(null)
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
    val explicitInspection: Boolean = false,
    val inputs: GalEditorInputs = GalEditorInputs(),
)

internal fun GalEditor.identificationChanged(previous: GalGame): Boolean =
    game.engine != previous.engine || game.kirikiriWebCompatible != previous.kirikiriWebCompatible ||
        game.androidEdition != previous.androidEdition

// Compare editable fields only. Session receipts and a background engine check can update
// the stored object while the editor is open without making this a user edit.
private fun GalEditor.hasChanges(original: GalGame): Boolean =
    title != original.title || executable != original.executable.orEmpty() ||
        steam != original.steamId?.toString().orEmpty() || runner != original.runner ||
        cover != original.cover || artwork != original.artwork || synopsis != original.synopsis ||
        bangumiId != original.bangumiId || vndbId != original.vndbId || aliases != original.aliases ||
        game.folderUri != original.folderUri || game.localeLauncherUri != original.localeLauncherUri ||
        game.onlineSource != original.onlineSource || game.onlinePage != original.onlinePage ||
        game.preferEmbeddedWindow != original.preferEmbeddedWindow || game.catalogReference != original.catalogReference ||
        explicitInspection && identificationChanged(original)

internal data class GalDetailVisit(val game: GalOnlineGame, val openingTab: GalDetailTab, val serial: Int,
    val state: GalWorkVisitState = GalWorkVisitState(), val returnToDownloads: Boolean = false,
    val preferredVersion: GalVersionSelection? = null, val fromWorkCentre: Boolean = false)

/** The metadata adapters use the key for state and the page for detail lookups.
 * Refuse a result whose two identities disagree, even when both are well formed. */
internal fun GalOnlineGame.matchesCatalogPage(): Boolean {
    val page = galProviderPage(source, pageUrl) ?: return false
    if ('?' in page || '#' in page || page != pageUrl) return false
    val id = page.substringAfterLast('/').takeIf { it.isNotBlank() } ?: return false
    return when (source) {
        GalSource.VNDB -> key == "vndb:$id" && vndbId == id && normalizedGalVndbId(id) == id
        GalSource.BANGUMI -> key == "bangumi:$id" && bangumiId?.toString() == id
        GalSource.NEXTMOE -> key == "nextmoe:$id"
        GalSource.YMGAL -> key == "ymgal:${id.removePrefix("GA")}"
        GalSource.TWO_D_FAN -> key == "2dfan:$id"
        else -> false
    }
}

private fun GalDetailVisit.forReentry(): GalDetailVisit {
    // A direct download can carry a web session, an archive password or a signed URL.
    // Treat that source as incomplete so it can resolve again with current credentials.
    state.releases.clear()
    state.clearSourceLookup()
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
    // Use an in-memory token so a restored game id cannot attach a new process.
    var frontWindow by mutableStateOf<Any?>(null)
    val editor = mutableStateOf<GalEditor?>(null)
    val batchReview = mutableStateOf<GalBatchReview?>(null)
    val history = mutableStateOf<List<GalDetailVisit>>(emptyList())
    val filters = GalView.entries.associateWith { mutableStateOf(GalLibraryFilter()) }
    // Keep just one refined selection per fixed pane. Tags and visibility never enter the saved-state registry.
    val refinedSelections = mutableStateMapOf<String, Pair<GalLibraryFilter, GalVersionSelection>>()
    val sourcePicker = mutableStateOf(false)
    val libraryTools = mutableStateOf(false)
    val discoveryTool = mutableStateOf<GalDiscoveryTool?>(null)
    val toolMemory = GalToolMemory()
    val catalogueOrigins = mutableStateMapOf<String, String>()
    val queueOpen = mutableStateOf(false)
    var credentials by mutableStateOf(touchGalSessionChanges.value)
    // An account switch invalidates online visits, not notes drafted for a local edition.
    val detachedRecords = mutableMapOf<String, GalRecordState>()
    var searches = GalSearchSession(credentials)
}

private data class GalLaunchIssue(val game: GalGame, val runner: GalRunner, val result: GalLaunchResult)
private data class GalWindowsEntryChoice(
    val game: GalGame, val paths: List<String>, val suggested: String?, val occupied: Set<String>,
    val issue: String? = null,
)
private val galSelectionSaver = mapSaver<SnapshotStateMap<String, GalVersionSelection>>(
    save = { entries -> buildMap<String, Any?> {
        entries.forEach { (pane, choice) ->
            put(pane, choice.id)
            put("$pane:added", choice.addedAt)
        }
    } },
    restore = { saved -> mutableStateMapOf<String, GalVersionSelection>().apply {
        saved.forEach { (pane, id) ->
            val added = saved["$pane:added"] as? Long
            if (id is String && added != null) put(pane, GalVersionSelection(id, added))
        }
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
    homeOnlineGame: GalOnlineGame? = null,
    homeDownloads: Boolean = false,
    onNestedContentChange: (Boolean) -> Unit = {},
    onHomeOpenRejected: () -> Unit = {},
    homeGameAddedAt: Long? = null,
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
    val sourcePrefs = remember(context) { preferences(context, "galgame_discovery_v1") }
    val sourceWrites = remember(sourcePrefs) { Mutex() }
    var sourceName by rememberSaveable { mutableStateOf(sourcePrefs.getString("source", GalSource.KUNGAL.name)) }
    var hiddenSources by remember(sourcePrefs) { mutableStateOf(sourcePrefs.getStringSet("hidden", emptySet()).orEmpty()) }
    val touchGal = rememberTouchGalAccount()
    // Capture a value, not a delegate that might resolve to the next account on click.
    val accountRevision = touchGal.owner
    val searches = remember(session, accountRevision) {
        session.searches.takeIf { it.owner === accountRevision } ?: GalSearchSession(accountRevision)
    }
    SideEffect { session.searches = searches }
    val input = searches.inputs.getValue(view)
    val query = if (view == GalView.DISCOVER) "" else input.term
    val onlineInput = searches.online
    val touchGalConfigured = touchGal.configured && !touchGal.rejected
    val touchGalReadFailed = touchGal.failed
    val touchGalLoaded = !touchGal.reading && !touchGalReadFailed
    val enabledSources = remember(hiddenSources, touchGalConfigured) { GalSource.entries.filter { option ->
        option.name !in hiddenSources && (option != GalSource.TOUCHGAL || touchGalConfigured)
    } }
    val queryText = onlineInput.term.trim()
    // An online search owns its scope until closed. Even the empty editor is separate from the catalogue.
    var searchSource by searches.range
    val searching = onlineInput.open || onlineInput.term.isNotEmpty()
    val drafting = searching && queryText.isEmpty()
    val rangeName = if (searching) searchSource else sourceName ?: "all"
    val range = remember(enabledSources, rangeName) { GalCatalogScope(enabledSources, rangeName) }
    val source = range.provider
    val sourceList = remember(range, queryText, drafting) {
        if (drafting) range.sources else range.sources.filter { it.queryHint(queryText) == null }
    }
    var sourcePickerOpen by session.sourcePicker
    var discoveryTool by session.discoveryTool
    val discoveryToolState = rememberSaveableStateHolder()
    var libraryToolsOpen by session.libraryTools
    var libraryFiltersFirst by remember(view) { mutableStateOf(false) }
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
    var nextDetailSerial by rememberSaveable { mutableStateOf((detailHistory.maxOfOrNull { it.serial } ?: -1) + 1) }
    val visit = detailHistory.lastOrNull()
    val selectedOnlineDetail = visit?.game
    val routeArrival = galPaneArrival(visit?.serial, detailHistory.size, 14.dp, active)
    val detailUiState = rememberSaveableStateHolder()
    fun discardDetails(from: Int) {
        detailHistory.drop(from).forEach { detailUiState.removeState("detail:${it.serial}") }
        detailHistory = detailHistory.take(from)
    }
    fun openDetail(game: GalOnlineGame, tab: GalDetailTab = GalDetailTab.OVERVIEW, preferred: GalGame? = null) {
        discardDetails(0)
        detailHistory = listOf(GalDetailVisit(game, tab, nextDetailSerial++, preferredVersion = preferred?.let(::GalVersionSelection)))
    }
    // The editor can be reached from a related detail or the queue. Opening the local game's
    // editions is a child visit, so closing it restores that route and its source/scroll state.
    fun openLocalEditions(game: GalOnlineGame, preferred: GalGame, tab: GalDetailTab = GalDetailTab.EDITIONS) {
        val fromDownloads = downloadQueueOpen
        val owner = detailHistory.lastOrNull()
        val origin = owner?.state?.choice ?: owner?.game
        if (!fromDownloads && owner != null && origin != null && origin.stageId == game.stageId && origin.pageUrl == game.pageUrl &&
            !origin.galCatalogIdentityConflict(game) && !owner.state.record.changed && !owner.state.record.saving) {
            owner.state.record.draft = null
            owner.state.selectedBuilds[game.stageId] = GalVersionSelection(preferred)
            owner.state.requestedTab = tab
            return
        }
        if (fromDownloads) downloadQueueOpen = false
        detailHistory = detailHistory + GalDetailVisit(game, tab, nextDetailSerial++,
            returnToDownloads = fromDownloads, preferredVersion = GalVersionSelection(preferred))
    }
    fun closeDetail(closing: GalDetailVisit) {
        if (detailHistory.lastOrNull() !== closing) return
        discardDetails(detailHistory.lastIndex)
        if (closing.returnToDownloads) downloadQueueOpen = true
    }
    fun openRelatedDetail(game: GalOnlineGame) {
        if (game.source !in enabledSources || !game.validWorkPage()) return
        val existing = detailHistory.indexOfLast {
            val current = it.state.choice ?: it.game
            current.stageId == game.stageId && current.sameGalWork(game) &&
                it.state.details[current.stageId]?.sameGalWork(game) != false
        }
        val queueEntry = detailHistory.indexOfLast { it.returnToDownloads }
        if (existing >= 0 && existing >= queueEntry) discardDetails(existing + 1)
        else detailHistory = detailHistory + GalDetailVisit(game, GalDetailTab.OVERVIEW, nextDetailSerial++)
    }
    val catalogueScope = searches
    val catalogueName = sourceName ?: "all"
    var homeFilter by searches.homeFilter
    val discoveryFilter = if (searching) GalDiscoveryFilter.ALL else homeFilter
    val catalogueKey = if (discoveryFilter == GalDiscoveryFilter.ALL) catalogueName
        else "$catalogueName:${discoveryFilter.name}"
    val selectedDiscoverId = session.catalogueOrigins[catalogueKey]
    // Confirmed searches stay in memory across source toggles, but never across accounts.
    var recents by searches.recents
    fun recordQuery(text: String) {
        val term = text.take(160).trimEnd { it.isHighSurrogate() }.trim()
        if (term.isNotEmpty()) recents = listOf(term) + recents.filterNot { it.equals(term, true) }.take(9)
    }
    LaunchedEffect(session, accountRevision) {
        if (session.credentials !== accountRevision) {
            session.catalogueOrigins.clear()
            session.toolMemory.page = null
            val boundary = detailHistory.indexOfFirst {
                it.game.source == GalSource.TOUCHGAL || it.state.choice?.source == GalSource.TOUCHGAL
            }
            if (boundary >= 0) {
                for (detail in detailHistory.drop(boundary)) {
                    val record = detail.state.record
                    val draft = record.draft ?: continue
                    if (record.changed || record.saving) session.detachedRecords[draft.gameId] = record
                }
                discardDetails(boundary)
            }
            for (detail in detailHistory) {
                val state = detail.state
                state.details = state.details.filterValues { it.source != GalSource.TOUCHGAL }
                state.completed = state.completed.intersect(state.details.keys)
                // The user's previous cross-site query must not run against new credentials.
                state.clearSourceLookup()
                state.versionOrders.clear()
                state.selectedBuilds.keys.filter { it.startsWith("${GalSource.TOUCHGAL.name}:") }.forEach {
                    state.selectedBuilds.remove(it)
                }
                state.releases.clear()
            }
            session.credentials = accountRevision
        }
    }
    val searchPositions = searches.positions
    val searchPosition = remember(searchPositions, queryText, rangeName) { searchPositions.position(queryText, rangeName) }
    var selectedSearchId by remember(searchPosition) { mutableStateOf(searchPosition.origin) }
    SideEffect { searchPosition.origin = selectedSearchId }
    DisposableEffect(searchPosition) {
        onDispose { searchPositions.save(queryText, rangeName, searchPosition) }
    }
    val browseSnapshot = library.browseSnapshot
    val items = browseSnapshot.items
    val recordsById = browseSnapshot.byId
    val librarySelections = rememberSaveable(saver = galSelectionSaver) { mutableStateMapOf<String, GalVersionSelection>() }
    val localSearch = view != GalView.DISCOVER && query.isNotBlank()
    val localKey = libraryFilter.paneKey(view, recentScope)
    val refined = libraryFilter.hasRefinements(view)
    val selectedVersion = when {
        localSearch -> input.selection(localKey, libraryFilter)
        refined -> session.refinedSelections[localKey]?.takeIf { it.first.sameScope(libraryFilter) }?.second
        else -> librarySelections[localKey]
    }
    val selectedId = selectedVersion?.takeIf { entry -> recordsById[entry.id]?.let(entry::matches) == true }?.id
    var importing by rememberSaveable { mutableStateOf(false) }
    var batchReview by session.batchReview
    var folderWork by remember(library) { mutableStateOf<GalFolderWork?>(null) }
    var importIssue by remember(library) { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var editor by session.editor
    var launching by remember(library, accountRevision, enabledSources) { mutableStateOf<Pair<String, GalRunner>?>(null) }
    var launchIssue by remember(library, accountRevision, enabledSources) { mutableStateOf<GalLaunchIssue?>(null) }
    var windowsEntryChoice by remember(library, accountRevision, enabledSources) { mutableStateOf<GalWindowsEntryChoice?>(null) }
    val reviewAccount = accountRevision
    var appReview by remember(library, reviewAccount) { mutableStateOf<GalAppLinkReview?>(null) }
    DisposableEffect(library, reviewAccount) { onDispose { appReview?.result?.cancel() } }
    var runtimePanelOpen by remember { mutableStateOf(false) }
    var runtimeEntry by remember { mutableStateOf<GalGame?>(null) }
    var appPickerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(library) { library.load(); library.downloads.restore() }
    val launchLifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycle by launchLifecycle.currentStateAsState()
    // Personal shelves are opt-in. Leaving this view/account discards their selection.
    val personalPicks by rememberUpdatedState(rememberPersonalPicksEnabled(TodayKind.GAME))
    var shelf by remember(library, view, active, catalogueScope, range) { mutableStateOf<GalShelfPage?>(null) }
    LaunchedEffect(lifecycle, personalPicks, shelf, input.open) {
        if (!lifecycle.isAtLeast(Lifecycle.State.STARTED) || !personalPicks && shelf == GalShelfPage.PICKS)
            shelf = null
    }
    var lastLaunchedId by rememberSaveable { mutableStateOf<String?>(null) }
    val currentRecords by rememberUpdatedState(recordsById)
    if (active && lifecycle == Lifecycle.State.RESUMED && library.loaded && !library.unreadable &&
        platformKind == PlatformKind.ANDROID) {
        val lastRequest = browseSnapshot.lookup.lastHostRequest
        suspend fun recoverHistory(ids: List<String>) {
            var failed = false
            for (id in ids.distinct()) {
                if (id !in currentRecords) continue
                try {
                    if (!library.syncHostHistory(id)) failed = true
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
    val displayedSessions = library.sessionSnapshot
    val windowToken = session.frontWindow
    val playingId = windowToken?.let { owner ->
        displayedSessions.entries.firstOrNull { it.value.windowToken === owner }?.key
    }
    val playingGame = playingId?.let(recordsById::get)
    val playingSession = playingGame?.let { library.runningGame(it.id) }
    val gameSurface = playingSession?.display
    LaunchedEffect(windowToken, playingSession, library.loaded) {
        if (!library.loaded || windowToken == null) return@LaunchedEffect
        playingSession?.completion?.join()
        if (session.frontWindow === windowToken) session.frontWindow = null
    }
    val storageOpen = rootNavigation.storageRequested
    val toolsClosed = gameSurface == null && !importing && batchReview == null && editor == null && launchIssue == null && windowsEntryChoice == null &&
        !sourcePickerOpen && discoveryTool == null && !runtimePanelOpen && !appPickerOpen && !libraryToolsOpen &&
        !downloadQueueOpen && website == null && appReview == null
    val canOpenDetail = toolsClosed && shelf == null
    val baseAvailable = canOpenDetail && selectedOnlineDetail == null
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
    // Detail ownership survives its child sheets. A search field, filter or queue can
    // also intercept Back, but must not claim the work centre's return destination.
    val nestedContent = visit != null || editor?.game?.let { recordsById[it.id]?.addedAt == it.addedAt } == true
    SideEffect {
        if (active) {
            onBrowseRoutesVisible(allowsRoutes)
            onNestedContentChange(nestedContent)
        }
    }
    val hasLocalBack = active && (!allowsRoutes || previousViews.isNotEmpty())
    val reportNestedBack by rememberUpdatedState(onNestedBackChange)
    DisposableEffect(hasLocalBack) {
        reportNestedBack(hasLocalBack)
        onDispose { if (hasLocalBack) reportNestedBack(false) }
    }
    BackHandler(acceptsStageInput && !stageBack && previousViews.isNotEmpty(), onBack = ::previousView)
    val consumeHomeGame by rememberUpdatedState(onHomeGameConsumed)
    val rejectHomeOpen by rememberUpdatedState(onHomeOpenRejected)

    LaunchedEffect(library, homeGameId, homeGameAddedAt, homeOnlineGame, homeDownloads, active, stageVisible, working, library.loaded,
        touchGalLoaded, touchGalReadFailed, touchGalConfigured, hiddenSources) {
        if (!active || !library.loaded) return@LaunchedEffect
        fun reject(message: String) {
            rejectHomeOpen()
            consumeHomeGame()
            PlatformNotices.show(message)
        }
        if (homeDownloads) {
            if (!downloadQueueOpen) {
                if (stageVisible && !working) downloadQueueOpen = true
                else return@LaunchedEffect reject("请先完成当前游戏操作，再打开下载记录。")
            }
            consumeHomeGame()
            return@LaunchedEffect
        }
        if (homeOnlineGame != null) {
            when {
                working || storageOpen || !canOpenDetail || visit?.state?.record?.saving == true ->
                    return@LaunchedEffect reject("请先完成当前游戏操作，再重新选择作品。")
                homeOnlineGame.source !in enabledSources || !homeOnlineGame.onlineVisible(library.items, hiddenSources) ->
                    return@LaunchedEffect reject("游戏或来源已变化，请重新选择作品。")
                // A previously visited detail can own an unsaved draft. Keep it on Back.
                else -> detailHistory = detailHistory + GalDetailVisit(homeOnlineGame, GalDetailTab.OVERVIEW,
                    nextDetailSerial++, fromWorkCentre = true)
            }
            consumeHomeGame()
            return@LaunchedEffect
        }
        val id = homeGameId ?: return@LaunchedEffect
        val game = library.currentGame(id)
        if (homeGameAddedAt != null && game?.addedAt != homeGameAddedAt)
            return@LaunchedEffect reject("这条游戏记录已变化，请返回作品中心重新选择。")
        val needsAccount = game?.onlineSource == GalSource.TOUCHGAL || game?.catalogReference?.source == GalSource.TOUCHGAL
        if (needsAccount && !touchGalLoaded && !touchGalReadFailed) return@LaunchedEffect
        // Open the exact library record. Starting a runner still requires a separate action.
        if (!stageVisible || working) {
            return@LaunchedEffect reject("请先完成当前游戏操作，再重新选择作品。")
        } else if (game == null || !game.todayVisible(hiddenSources, touchGalConfigured)) {
            return@LaunchedEffect reject("游戏或来源已变化，请重新选择作品。")
        } else {
            previousViews = arrayListOf()
            viewName = GalView.STAGE.name
            searches.inputs.getValue(GalView.STAGE).dismiss()
            session.filters.getValue(GalView.STAGE).value = GalLibraryFilter()
            librarySelections[GalView.STAGE.name] = GalVersionSelection(game)
            editor = GalEditor(game, steamOnly = game.folderUri == null && game.steamId != null, page = GalEditorPage.OVERVIEW)
        }
        consumeHomeGame()
    }

    fun notify(message: String) = PlatformNotices.show(message)

    fun setCatalogue(name: String) {
        if (sourceName == name) return
        homeFilter = GalDiscoveryFilter.ALL
        sourceName = name
        scope.launch {
            sourceWrites.withLock {
                if (sourceName != name) return@withLock
                val stored = try {
                    withContext(Dispatchers.IO) { sourcePrefs.edit().putString("source", name).commit() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                if (!stored && sourceName == name) notify("已切换来源，暂时无法保存选择。")
            }
        }
    }
    fun chooseScope(name: String) {
        if (searching) searchSource = name else {
            setCatalogue(name)
            // A search-only provider has no home feed. Give it an editable query immediately.
            val chosen = enabledSources.firstOrNull { it.name == name }
            if (chosen?.queryHint("") != null) {
                searchSource = name
                onlineInput.openEditor()
            }
        }
    }
    fun clearDisabledSource(option: GalSource) {
        val prefix = "${option.name}:"
        session.catalogueOrigins.toMap().forEach { (key, origin) ->
            if (key == option.name || key.startsWith(prefix) || origin.startsWith(prefix)) session.catalogueOrigins.remove(key)
        }
        searchPositions.forgetProvider(option)
        if (searchPosition.firstOrigin?.startsWith(prefix) == true) searchPosition.firstOrigin = null
        if (selectedSearchId?.startsWith(prefix) == true) selectedSearchId = null
        // Keep both scopes explicit. Disabling one site should never submit a query to other sites.
    }
    suspend fun save(change: suspend () -> Unit): Boolean = try {
        change()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (conflict: GalLibraryConflict) {
        notify(conflict.message ?: "游戏库已变化，请重新打开作品。")
        false
    } catch (_: Exception) {
        notify("保存游戏记录失败。请检查存储空间后重试。")
        false
    }

    val workspaceActive by rememberUpdatedState(active)
    // Returning to the same workspace must not re-authorize a preflight from the last visit.
    val launchOwner = remember(session, active, enabledSources, accountRevision,
        platformKind != PlatformKind.ANDROID || lifecycle == Lifecycle.State.RESUMED) { Any() }
    val currentLaunchOwner by rememberUpdatedState(launchOwner)
    fun ownsLaunch() = currentLaunchOwner === launchOwner && workspaceActive &&
        accountRevision === touchGalSessionChanges.value &&
        (platformKind != PlatformKind.ANDROID || launchLifecycle.currentState == Lifecycle.State.RESUMED)

    suspend fun resolveWindowsEntry(game: GalGame, chosen: String? = null, decision: GalSaveLinkDecision? = null): GalGame? {
        val uri = checkNotNull(game.folderUri)
        // The picker already scanned this folder. Recheck just the chosen path here. The launcher
        // opens only a verified regular child again, even if the directory changes during persistence.
        if (chosen != null && validGalWindowsEntry(uri, chosen)) {
            currentCoroutineContext().ensureActive()
            if (!ownsLaunch()) return null
            return checkNotNull(library.rememberWindowsEntry(game, chosen, decision)) {
                "这部游戏的目录已变化，请重新选择作品。"
            }
        }
        val work = GalFolderWork("查找《${game.title}》的启动文件…")
        work.job = currentCoroutineContext()[Job]
        folderWork = work
        val folder = try {
            inspectGalFolder(context, uri)
        } catch (_: IllegalArgumentException) {
            null
        } finally {
            if (folderWork === work) folderWork = null
        }
        currentCoroutineContext().ensureActive()
        if (!ownsLaunch()) return null
        val key = uri.galFolderKey()
        if (folder == null || key != folder.uri.galFolderKey()) {
            val message = if (folder == null) "无法访问原目录。请检查磁盘连接与读取权限，或重新定位游戏目录。"
                else "原目录现在指向其他位置，请确认并重新选择实际目录。"
            windowsEntryChoice = GalWindowsEntryChoice(game, emptyList(), null, emptySet(), message)
            return null
        }
        val paths = folder.entriesForDevice()
        val peers = library.items.orEmpty().filter { it.id != game.id && it.folderUri?.galFolderKey() == key }
        val occupied = paths.filterTo(mutableSetOf()) { game.copy(executable = it).folderConflict(peers) != null }
        // A fresh choice is mandatory after a missing executable, even if only one EXE remains.
        windowsEntryChoice = GalWindowsEntryChoice(game, paths, folder.preferredWindowsExecutable, occupied)
        return null
    }

    fun play(
        game: GalGame, requested: GalRunner? = null,
        windowsEntry: String? = null, showWindowsChoices: Boolean = false, decision: GalSaveLinkDecision? = null,
        prepareEngineCore: Boolean = false,
    ) {
        if (working || !ownsLaunch() || library.isStarting(game.id)) return
        val current = library.currentGame(game.id)
        if (current == null || !current.sameSaveLink(game)) {
            notify("版本、来源或存档设置已变化，请重新选择游戏。")
            return
        }
        // A delayed “回到游戏” must neither open another process nor create a new one.
        val displayed = displayedSessions[game.id]
        if (displayed !== library.runningGame(game.id)) {
            notify("游戏窗口已变化，请核对当前状态后再操作。")
            return
        }
        if (displayed?.display != null) {
            session.frontWindow = displayed.windowToken
            return
        }
        if (library.activeSaveGame == game.id || game.id in library.activeSessions || hasLiveGalHost(game.id)) {
            notify("游戏正在运行或正在处理存档。")
            return
        }
        launchIssue = null
        windowsEntryChoice = null
        val runner = requested ?: resolveGalRunner(game)
        if (requested == null && game.needsRunnerSetup(runner)) {
            editor = GalEditor(game)
            return
        }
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
            var target = game
            var route = runner
            try {
                if (game.hasWindowsFolder) {
                    if (windowsEntry != null || showWindowsChoices ||
                        galRelativePath(game.executable)?.endsWith(".exe", ignoreCase = true) != true) {
                        target = resolveWindowsEntry(game, windowsEntry, decision) ?: return@launch
                    }
                    if (route == GalRunner.AUTO || windowsEntry != null) route = resolveGalRunner(target)
                }
                launching = game.title to route
                suspend fun startTarget(): GalLaunchResult? {
                    currentCoroutineContext().ensureActive()
                    if (!ownsLaunch()) return null
                    return library.startGame(context, target, route, prepareEngineCore, ::ownsLaunch)
                }
                val result = startTarget() ?: return@launch
                if (target.hasWindowsFolder && result.status == GalLaunchStatus.INVALID_ENTRY && windowsEntry == null && ownsLaunch()) {
                    resolveWindowsEntry(target)
                    return@launch
                }
                ensureActive()
                when (result.status) {
                    GalLaunchStatus.STARTED -> {
                        if (target.preferEmbeddedWindow && result.session?.display != null &&
                            library.runningGame(target.id) === result.session && ownsLaunch())
                            session.frontWindow = result.session.windowToken
                        else notify(result.message)
                    }
                    GalLaunchStatus.OPENING, GalLaunchStatus.HANDED_OFF -> {
                        lastLaunchedId = game.id
                        notify(result.message)
                    }
                    else -> if (ownsLaunch()) launchIssue = GalLaunchIssue(target, route, result)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (ownsLaunch()) launchIssue = GalLaunchIssue(target, route, GalLaunchResult(GalLaunchStatus.FAILED,
                    failure.galRuntimeMessage("启动失败。请检查游戏目录、权限和运行方式。")))
            } finally {
                launching = null
                working = false
            }
        }
    }

    fun scanFolder(name: String, owner: GalEditorInputs?, scan: suspend (GalFolderWork) -> Unit) {
        if (working || library.unreadable) return
        val work = GalFolderWork(name)
        folderWork = work
        working = true
        importIssue = null
        owner?.locationIssue = null
        work.job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                library.load()
                check(!library.unreadable)
                scan(work)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                val message = if (library.unreadable) "无法读取既有游戏库，已保留原数据。"
                    else "无法读取目录。请检查磁盘和读取授权，再重新选择。"
                if (owner != null) owner.locationIssue = message
                else if (batchReview != null) { batchReview?.issue = message; notify(message) }
                else importIssue = message
            } finally {
                if (folderWork === work) {
                    working = false
                    folderWork = null
                }
            }
        }
    }
    val folderPicker = rememberFolderPicker { uri ->
        val target = editor?.inputs
        if (target?.pickingFolder != true && (target != null || !importing)) return@rememberFolderPicker
        target?.pickingFolder = false
        if (uri == null) return@rememberFolderPicker
        scanFolder("查找启动文件与插画…", target) {
            val folder = inspectGalFolder(context, uri)
            currentCoroutineContext().ensureActive()
            if (editor?.inputs !== target || target == null && !importing) return@scanFolder
            val previous = editor
            // A new import has its own identity. Only an explicit edit may relocate an existing record.
            editor = if (previous != null) previous.withLocation(folder)
                else {
                    val draft = GalEditor(library.newGame(folder.title)).withLocation(folder)
                    GalEditor(draft.game.copy(cover = draft.cover, artwork = draft.artwork), folder)
                }
            importing = false
        }
    }
    fun chooseFolder() {
        editor?.inputs?.pickingFolder = true
        folderPicker.launch(null)
    }

    val batchFolderPicker = rememberFolderPicker { uri ->
        if (uri == null || !importing || editor != null) return@rememberFolderPicker
        scanFolder("读取总目录…", null) { work ->
            val entries = library.items.orEmpty()
            val registered = withContext(Dispatchers.Default) {
                entries.mapNotNullTo(hashSetOf()) { it.folderUri?.galFolderKey() }
            }
            val scan = inspectGalBatch(context, uri, registered) { progress ->
                withContext(Dispatchers.Main) { if (folderWork === work) work.progress = progress }
            }
            val next = withContext(Dispatchers.Default) {
                val titles = entries.asSequence().filterNot(GalGame::hidden).map { it.title.trim().lowercase() }.toSet()
                GalBatchReview(scan, titles)
            }
            currentCoroutineContext().ensureActive()
            if (importing && editor == null) batchReview = next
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
                searches.inputs.getValue(GalView.LIBRARY).dismiss()
                librarySelections[GalView.LIBRARY.name] = GalVersionSelection(game)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notify(failure.message?.take(140) ?: "暂时无法添加这个启动入口。")
            } finally {
                working = false
            }
        }
    }

    // Ask before registering an APK upgrade. No library, download or save lock is held here.
    suspend fun reviewApp(app: GalAppShortcut): GalSaveLinkDecision? {
        val review = library.reviewAppUpgrade(app) ?: return null
        if (!workspaceActive || appReview != null || reviewAccount !== touchGalSessionChanges.value)
            throw CancellationException("当前无法核对应用版本")
        appReview = review
        return try {
            val decision = review.result.await()
            if (!workspaceActive || reviewAccount !== touchGalSessionChanges.value || appReview !== review)
                throw CancellationException("应用版本核对已过期")
            decision
        } finally {
            if (appReview === review) appReview = null
        }
    }

    val apkPicker = rememberOpenDocumentPicker { uri ->
        if (uri != null) addAndroidEntry {
            val app = readGalApkShortcut(context, uri)
            val game = library.registerAndroidApp(null, app, reviewApp(app))
            if (!isGalAppShortcutInstalled(context, game.androidPackageName, game.androidSigningKey, game.androidVersionCode) &&
                !openGalInspectedApk(context, app)) notify("已入库。系统暂时无法打开 APK 安装器。")
            game
        }
    }
    val pspPicker = rememberOpenDocumentPicker { uri ->
        if (uri != null) addAndroidEntry {
            val psp = readGalPspShortcut(context, uri)
            library.items.orEmpty().firstOrNull { it.pspDocumentUri == psp.documentUri }
                ?: library.newGame(psp.title).copy(pspDocumentUri = psp.documentUri, runner = GalRunner.PPSSPP)
                    .also { library.save(it, inserting = true) }
        }
    }

    fun sourceAllowed(source: GalSource) = source.name !in hiddenSources &&
        (source != GalSource.TOUCHGAL || touchGalConfigured && touchGalAccessCurrent(accountRevision))

    suspend fun registerArchive(online: GalOnlineGame?, prepared: GalPreparedPackage): GalGame {
        val folder = prepared.folder
        check(folder.hasGalDeviceLaunchTarget()) {
            if (currentGalDownloadPlatform == GalDownloadPlatform.ANDROID) "此压缩包未找到 Kayo 支持的 Android 游戏入口。"
            else "此压缩包未找到 Windows 启动文件。"
        }
        library.load()
        if (online != null && !sourceAllowed(online.source)) throw CancellationException("来源已停用")
        val installed = if (online == null) {
            val game = library.newGame(folder.title).withGalFolder(folder)
            library.matchFolder(folder.uri, game.executable) ?: game.also { library.save(it, inserting = true) }
        } else library.registerOnlineFolder(online, folder)
        // A dismissed window must not turn a committed registration into an extraction rollback.
        if (!installed.hidden && (online == null || sourceAllowed(online.source))) runCatching {
            notify(if (installed.hasWindowsFolder && installed.executable != null) "《${installed.title}》已入库，点击「开始游戏」即可游玩。"
                else "《${installed.title}》已解压并加入游戏库。")
        }
        return installed
    }

    // Sorting is independent of typing, the status tabs and the history date range.
    val baseFilter = libraryFilter.copy(status = null, period = GalHistoryPeriod.ALL)
    val order = if (view == GalView.RECENT && baseFilter.sort == GalLibrarySort.DEFAULT) recentScope else GalRecentScope.ALL
    val localResults = rememberGalLibraryMatches(browseSnapshot, view, baseFilter, order, input,
        active = active && (stageVisible || libraryToolsOpen) && lifecycle.isAtLeast(Lifecycle.State.STARTED))
    val matches = localResults?.games.orEmpty()
    val statusCounts = localResults?.statusCounts.orEmpty()
    val selectedStatus = libraryFilter.status
    val selectedLibrary = remember(matches, selectedStatus) {
        if (selectedStatus == null) matches else matches.filter { it.playStatus == selectedStatus }
    }
    val period = libraryFilter.period
    val dates = if (view == GalView.RECENT && period != GalHistoryPeriod.ALL) {
        val today = localToday()
        val zone = TimeZone.currentSystemDefault()
        remember(period, today, zone) { period.range(today, zone) }
    } else 1L..Long.MAX_VALUE
    val recentCounts = remember(view, selectedLibrary, dates) {
        if (view != GalView.RECENT) return@remember emptyList()
        val counts = IntArray(GalRecentScope.entries.size)
        for (game in selectedLibrary) {
            val opened = game.lastOpenedAt
            val request = game.activityAt(GalRecentScope.REQUESTS)
            if (opened in dates) counts[GalRecentScope.OPENED.ordinal]++
            if (request in dates) counts[GalRecentScope.REQUESTS.ordinal]++
            if (maxOf(opened, request) in dates) counts[GalRecentScope.ALL.ordinal]++
        }
        counts.toList()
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
        var patched: MutableList<GalGame>? = null
        for ((index, game) in filtered.withIndex()) {
            if (game.onlineSource == null || game.onlinePage == null) continue
            val jacket = game.cover == null && GalMetadataField.COVER !in game.lockedMetadata
            val scene = game.artwork == null && GalMetadataField.ARTWORK !in game.lockedMetadata
            if (!jacket && !scene) continue
            val known = highlightsByPage[game.onlineSource to game.onlinePage] ?: continue
            val cover = if (jacket) known.cover else game.cover
            val artwork = if (scene) known.artwork else game.artwork
            if (cover == game.cover && artwork == game.artwork) continue
            val copy = patched ?: filtered.toMutableList().also { patched = it }
            copy[index] = game.copy(cover = cover, artwork = artwork)
        }
        patched ?: filtered
    }
    val discover = view == GalView.DISCOVER
    val clearFilter = GalLibraryFilter(sort = libraryFilter.sort)
    val resetTimeline = view == GalView.RECENT && filtered.isEmpty() && selectedLibrary.isNotEmpty()
    val resetPeriod = remember(resetTimeline, period, selectedLibrary, recentScope) {
        resetTimeline && period != GalHistoryPeriod.ALL && selectedLibrary.any { it.activityAt(recentScope) > 0L }
    }
    val filtersHideResults = !discover && !resetTimeline && libraryFilter != clearFilter && filtered.isEmpty() &&
        localResults != null && (!localSearch || localResults.hasVisibleMatch)
    val showSourcePicker = sourcePickerOpen && discoveryTool == null && !downloadQueueOpen && visit == null && website == null
    val results = rememberGalCatalogue(context, catalogueScope, range, sourceList, queryText, drafting,
        project = discover || visit != null || showSourcePicker,
        active = discover && active && !onlineInput.composing && (stageVisible || showSourcePicker) &&
            lifecycle.isAtLeast(Lifecycle.State.STARTED),
        recents = recents, highlightsBySource = highlightsBySource)
    val groups = results.groups
    val feeds = results.feeds
    val pending = results.pending
    val slow = results.slow
    val waitingLabel = when (slow.size) {
        0 -> null
        1 -> "${slow.first().title} 仍在响应"
        else -> "${slow.size} 个来源响应较慢"
    }
    val lookup = browseSnapshot.lookup
    val currentLookup by rememberUpdatedState(lookup)
    val catalogCards = if (discover)
        rememberGalCatalogCards(groups, lookup, catalogueScope, queryText, hiddenSources, touchGalConfigured) else null
    val stageItems = if (catalogCards == null) libraryDisplay else remember(catalogCards, discoveryFilter) {
        catalogCards.select(discoveryFilter)
    }
    val discoverySelection = if (queryText.isEmpty()) selectedDiscoverId else selectedSearchId
    val deck = remember(catalogueScope, enabledSources, catalogueName) { GalDiscoveryDeck() }
    val firstOrigin = deck.first.takeIf { discover && !searching && discoveryFilter == GalDiscoveryFilter.ALL }
    val groupsByOrigin: Map<String, GalCatalogGroup> = if (visit == null && discoverySelection == null) emptyMap() else remember(groups) {
        buildMap {
            for (group in groups) for (origin in group.origins) {
                if (origin.stageId !in this) put(origin.stageId, group)
            }
        }
    }
    val activeSelection = if (discover) discoverySelection?.let(groupsByOrigin::get)?.id?.takeIf { id ->
        discoveryFilter == GalDiscoveryFilter.ALL || catalogCards?.byId?.get(id)?.let(discoveryFilter::accepts) == true
    } else selectedId
    val stageRows = remember(stageItems) { GalStageRows(stageItems) }
    val currentDisplay by rememberUpdatedState(stageRows)
    val currentCards by rememberUpdatedState(catalogCards)
    val initial = remember(stageItems, discover, searching, discoveryFilter) {
        if (discover && !searching && discoveryFilter == GalDiscoveryFilter.ALL)
            stageItems.firstOrNull { it.hasDiscoveryArt } ?: stageItems.firstOrNull()
        else stageItems.firstOrNull()
    }
    // The ordinary first poster needs a single match near the front of the catalogue,
    // not the full source index used by explicit picks and online details.
    val selected = activeSelection?.let(stageRows::get) ?: remember(firstOrigin, groups, stageRows) {
        val group = if (firstOrigin == null) null else groups.firstOrNull { row ->
            row.origins.any { it.stageId == firstOrigin }
        }
        group?.id?.let(stageRows::get)?.takeIf { it.hasDiscoveryArt }
    } ?: initial
    val localSelection = !discover && selectedId != null && selectedId == selected?.id
    // Opening the shell drawer only gates input. It cannot change a package or grant.
    // Drop presentation hints at real lifecycle and owner boundaries. Launch rechecks independently.
    val installationChecks = remember(context, library, lifecycle, accountRevision) { GalAppChecks(context) }
    @Composable
    fun stageInstallation(game: GalGame): Boolean? =
        if (acceptsStageInput && lifecycle == Lifecycle.State.RESUMED) galInstallationState(game, installationChecks)
        else installationChecks.cached(game)

    val currentShortcut by rememberUpdatedState(selected?.let { catalogCards?.byId?.get(it.id)?.quickLaunch })
    // Windows launchers are inspected only on request. Browsing a tile never changes its entry.
    // A provisional first result during local typing is not a request to scan its
    // installation. Inspect the visible stage, an explicit choice or the open editor.
    val inspectionGame = (editor?.game ?: selected?.takeIf {
        !input.composing && (localSelection || view == GalView.STAGE && !input.open)
    })?.takeIf {
        platformKind == PlatformKind.ANDROID && it.folderUri != null &&
            (it.androidEdition == null || it.androidEdition.needsKiri16)
    }
    // One bounded inspection per visible session and folder. Opening the editor reuses the
    // result, including failures, until a manual re-check or a lifecycle change.
    val inspectedFolders = remember(context, library, lifecycle, accountRevision) {
        linkedMapOf<Pair<GalVersionSelection, String>, GalFolder?>()
    }
    fun recordInspection(game: GalGame, uri: String, folder: GalFolder?) {
        inspectedFolders[GalVersionSelection(game) to uri] = folder
        if (inspectedFolders.size > 16) inspectedFolders.remove(inspectedFolders.keys.first())
    }
    val inspectionOwner = editor?.inputs
    LaunchedEffect(active, lifecycle, library.loaded, acceptsStageInput, inspectionOwner, working,
        inspectionGame?.id, inspectionGame?.addedAt, inspectionGame?.folderUri) {
        val game = inspectionGame ?: return@LaunchedEffect
        val uri = game.folderUri ?: return@LaunchedEffect
        if (!active || working || lifecycle != Lifecycle.State.RESUMED || !library.loaded || library.unreadable) return@LaunchedEffect
        if (inspectionOwner != null && editor?.folder?.uri == uri) return@LaunchedEffect
        if (inspectionOwner == null && !acceptsStageInput) return@LaunchedEffect
        val key = GalVersionSelection(game) to uri
        val folder = if (key in inspectedFolders) inspectedFolders[key] else {
            delay(180)
            val found = try {
                refreshGalAndroidFolder(context, game)?.takeIf { it.uri == uri }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            ensureActive()
            recordInspection(game, uri, found)
            found
        }
        if (folder == null) {
            inspectionOwner?.locationIssue = "上次读取目录失败，请检查读取授权或重新定位目录。"
            return@LaunchedEffect
        }
        val inspected = game.copy(engine = folder.engine, kirikiriWebCompatible = folder.kirikiriWebCompatible,
            androidEdition = folder.androidEdition)
        if (game.needsSaveLinkDecision(inspected)) {
            inspectionOwner?.locationIssue = "检测到运行环境变化，原设置已保留。保存修改时请核对存档关联。"
        } else if (game != inspected && (inspectionOwner == null || editor?.page == GalEditorPage.OVERVIEW)) {
            try {
                library.updateAndroidInspection(game, folder)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Retain the previous durable inspection and allow an explicit re-check.
            }
        }
        ensureActive()
        editor?.takeIf { it.inputs === inspectionOwner && it.game.id == game.id && it.game.folderUri == uri }?.let { draft ->
            editor = draft.copy(folder = folder, game = draft.game.copy(engine = folder.engine,
                kirikiriWebCompatible = folder.kirikiriWebCompatible, androidEdition = folder.androidEdition))
        }
    }
    val allDiscoverSourcesFailed = sourceList.isNotEmpty() && pending.isEmpty() &&
        feeds.size == sourceList.size && feeds.values.all { it.error != null }

    val failed = results.failed
    val failedCount = failed.size
    val retryCount = results.retryCount
    val retainedCount = results.retainedCount
    val unsupported = range.sources.size - sourceList.size
    fun retryDiscover(option: GalSource? = null, failuresOnly: Boolean = false) = results.retry(option, failuresOnly)
    val canExpandSearch = discover && queryText.isNotEmpty() && !range.all &&
        !results.offline &&
        enabledSources.any { it !in range.sources && it.queryHint(queryText) == null } &&
        (slow.isNotEmpty() || pending.isEmpty() && feeds.size == sourceList.size)
    val catalogue = GalCatalogControls(
        offline = results.offline, connectionIssue = results.connectionIssue,
        onLocalGames = {
            if (discover && viewName == view.name && workspaceActive && !working && !input.composing &&
                (stageVisible || showSourcePicker) && accountRevision === touchGalSessionChanges.value) {
                sourcePickerOpen = false
                shelf = GalShelfPage.LOCAL
            }
        },
        range = range, deck = deck, catalogueName = catalogueKey, searching = searching, position = searchPosition,
        failed = failedCount, waiting = pending.size, slow = slow.size, sourceCount = sourceList.size,
        selectedOrigin = discoverySelection.takeIf { activeSelection != null }, onChoose = ::chooseScope,
        onSearch = { visible ->
            if (visible && !searching && sourceList.isEmpty() && range.sources.isNotEmpty()) searchSource = range.name
            if (visible) onlineInput.openEditor() else {
                onlineInput.dismiss()
                searchSource = "all"
            }
        },
        recents = recents, suggestions = results.suggestions,
        onSubmit = { text ->
            onlineInput.replace(text)
            recordQuery(onlineInput.term)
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
        val online = game.storedGalOnlineGame()?.takeIf { it.source in enabledSources }
        when {
            !launch && (game.hasGalLaunchTarget() || game.folderUri != null || game.saveFolderUri != null ||
                game.id in session.detachedRecords) ->
                editor = GalEditor(game, steamOnly = game.folderUri == null && game.steamId != null,
                    page = GalEditorPage.OVERVIEW)
            launch && currentGalDownloadPlatform == GalDownloadPlatform.ANDROID && game.androidPackageName != null && online != null -> {
                val origin = editor?.inputs
                working = true
                launching = game.title to GalRunner.AUTO
                scope.launch {
                    val ready = try {
                        isGalAppShortcutInstalled(context, game.androidPackageName, game.androidSigningKey, game.androidVersionCode)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        notify("暂时无法核对 Android 应用，请稍后重试。")
                        return@launch
                    } finally {
                        launching = null
                        working = false
                    }
                    ensureActive()
                    if (!ownsLaunch() || editor?.inputs !== origin) return@launch
                    val current = library.currentGame(game.id) ?: return@launch
                    if (!current.sameSaveLink(game) || !current.sourcesAvailable(enabledSources) ||
                        touchGalSessionChanges.value !== accountRevision) return@launch
                    if (ready) play(current) else {
                        if (editor?.game?.id == current.id && editor?.page == GalEditorPage.OVERVIEW) editor = null
                        openLocalEditions(online, current)
                    }
                }
            }
            launch && game.hasGalLaunchTarget() -> play(game)
            launch && game.onlineSource != null && game.onlineSource !in enabledSources && game.folderUri == null ->
                notify("此来源暂不可用，请检查来源设置和账号授权。")
            launch && game.browserPlayable -> play(game)
            launch && game.folderUri != null -> editor = GalEditor(game)
            online != null && (launch || !game.hidden) -> {
                if (launch && editor?.game?.id == game.id && editor?.page == GalEditorPage.OVERVIEW) {
                    editor = null
                    openLocalEditions(online, game)
                } else openDetail(online, if (launch) GalDetailTab.EDITIONS else GalDetailTab.OVERVIEW, game)
            }
            launch && game.onlinePage != null -> {
                editor = GalEditor(game, page = GalEditorPage.OVERVIEW)
                notify("原作品页无法核对，请在本机作品中查找版本。")
            }
            else -> editor = GalEditor(game, steamOnly = game.folderUri == null && game.steamId != null,
                page = if (launch) GalEditorPage.EDIT else GalEditorPage.OVERVIEW)
        }
    }

    val stageAvailable by rememberUpdatedState(acceptsStageInput)
    val rowRevision = input.revision
    val rowFilter = libraryFilter
    fun ownsRows() = stageAvailable && !working && viewName == view.name && !input.composing &&
        searches.owner === touchGalSessionChanges.value && input.revision === rowRevision &&
        library.browseSnapshot === browseSnapshot && libraryFilter == rowFilter &&
        (view != GalView.RECENT || recentScopeName == recentScope.name) &&
        (!discover || onlineInput.open == searching && (searching || discoveryFilter == homeFilter) &&
            (if (onlineInput.open) searchSource else sourceName ?: "all") == rangeName)

    fun showDiscoveryTool(tool: GalDiscoveryTool) {
        if (!workspaceActive || working || viewName != view.name || !discover || discoveryTool != null ||
            detailHistory.isNotEmpty() || !(stageAvailable || sourcePickerOpen) ||
            touchGalSessionChanges.value !== accountRevision) return
        if (sourceAllowed(tool.provider)) discoveryTool = tool
        else notify("${tool.provider.title} 已停用，请先在目录来源中启用。")
    }

    fun openStageGame(game: GalGame, launch: Boolean, tab: GalDetailTab = GalDetailTab.OVERVIEW) {
        if (!ownsRows()) return
        if (!discover) {
            val current = currentDisplay[game.id]?.takeIf {
                it.addedAt == game.addedAt && it.sameLaunchSettings(game) && it.hidden == game.hidden
            } ?: return
            // Display-only fallback artwork must not enter the editor baseline.
            return openLocalOrDetail(currentRecords[current.id] ?: return, launch)
        }
        val online = currentCards?.byId?.get(game.id)?.group?.main?.takeIf {
            sourceAllowed(it.source) && it.source == game.onlineSource && it.pageUrl == game.onlinePage
        } ?: return
        if (queryText.isNotEmpty()) selectedSearchId = online.stageId
        recordQuery(queryText)
        openDetail(online, tab)
    }

    suspend fun addDownloadedApk(owner: GalOnlineGame?, key: String, file: GalDownloadedFile) {
        fun stillAllowed() = workspaceActive && reviewAccount === touchGalSessionChanges.value &&
            (owner == null || sourceAllowed(owner.source)) && library.downloads.gameState(key)?.file == file
        if (currentGalDownloadPlatform != GalDownloadPlatform.ANDROID || galBinaryPlatform(file.fileName) != GalDownloadPlatform.ANDROID ||
            !stillAllowed()) return
        library.load()
        val app = readGalApkShortcut(context, file)
        if (!stillAllowed()) return
        val decision = reviewApp(app)
        if (!stillAllowed()) return
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            val game = library.registerAndroidApp(owner, app, decision)
            save { library.downloads.noteAndroidGame(key, file, game) }
        }
        currentCoroutineContext().ensureActive()
        val ready = isGalAppShortcutInstalled(context, app.packageName, app.signingKey, app.versionCode)
        if (!ready && lifecycle == Lifecycle.State.RESUMED && stillAllowed() &&
            !openGalInspectedApk(context, app)) notify("已入库。系统暂时无法打开 APK 安装器。")
    }

    // The public catalogue keeps window titles behind a deliberate “本机续玩” action.
    // Library tabs can return to their original window, never a replacement process.
    val runningPanelActions = mutableListOf<GalWindowLink>()
    // The explicit running panel is also reachable from Discover without exposing titles there.
    val runningActionOwner = remember(shelf, stageAvailable, view, accountRevision) { Any() }
    val currentRunningActionOwner by rememberUpdatedState(runningActionOwner)
    fun ownsRunningActions() = currentRunningActionOwner === runningActionOwner &&
        workspaceActive && !working && viewName == view.name &&
        (stageAvailable || shelf == GalShelfPage.RUNNING && toolsClosed && !storageOpen &&
            selectedOnlineDetail == null && lifecycle.isAtLeast(Lifecycle.State.STARTED))
    for (id in library.activeSessions) {
        val game = recordsById[id]?.takeIf { it.todayVisible(hiddenSources, touchGalConfigured) } ?: continue
        val live = library.runningGame(id)?.takeIf { it.display != null } ?: continue
        val identity = listOfNotNull(game.title, game.libraryBuildLabel()).joinToString(" · ")
        val closing = key(live.windowToken) { live.exit?.pending?.collectAsState()?.value == true }
        val close = live.exit?.let { exit ->
            {
                if (ownsRunningActions() && !exit.pending.value && library.runningGame(id) === live &&
                    currentRecords[id] == game && touchGalSessionChanges.value === accountRevision &&
                    game.todayVisible(hiddenSources, touchGalConfigured)) {
                    // Only this session is busy. The library and other games remain usable
                    // while this engine presents its own save/exit dialog.
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            when (exit.request()) {
                                GalSessionExitResult.EXITED -> notify("「$identity」进程已退出，正在结算本次游玩与存档。")
                                GalSessionExitResult.STILL_RUNNING -> notify("「$identity」仍在运行。可在游戏窗口保存并确认退出。")
                                GalSessionExitResult.ALREADY_REQUESTED -> Unit
                            }
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { notify("未能确认「$identity」退出。请在游戏窗口保存并退出。") }
                    }
                }
                Unit
            }
        }
        runningPanelActions += GalWindowLink(live, identity, enabled = !working, closing = closing, close = close) {
            if (ownsRunningActions()) {
                if (library.runningGame(id) === live && currentRecords[id] == game && touchGalSessionChanges.value === accountRevision &&
                    game.todayVisible(hiddenSources, touchGalConfigured)) {
                    shelf = null
                    session.frontWindow = live.windowToken
                }
                else notify("原游戏窗口已关闭。")
            }
        }
    }
    val websiteOpener = LocalGalWebsiteOpener provides ::openWebsite
    var retryingLibrary by remember(library) { mutableStateOf(false) }
    fun retryLibrary() {
        if (!workspaceActive || working || retryingLibrary || !library.unreadable) return
        retryingLibrary = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                library.retryLoad()
                if (workspaceActive && library.unreadable) notify("仍无法读取游戏库，请检查本机存储后重试。")
            } finally {
                retryingLibrary = false
            }
        }
    }
    Box(modifier.fillMaxSize()) {
        GalgameStage(stageRows, selected, view, input, working || (!discover && !library.loaded),
            onNavigate = onNavigate, onView = ::selectView,
            onDownloads = { downloadQueueOpen = true },
            onCalendar = { showDiscoveryTool(GalDiscoveryTool.CALENDAR) },
            onRankings = { showDiscoveryTool(GalDiscoveryTool.NEXTMOE_RANKINGS) },
            onImport = {
                if (library.unreadable) notify("无法读取既有游戏库，已保留原数据。") else { importIssue = null; importing = true }
            },
            onSelect = select@{ id ->
                if (!ownsRows() || id !in currentDisplay) return@select false
                if (!discover) {
                    val target = currentDisplay[id]?.let(::GalVersionSelection) ?: return@select false
                    if (localSearch) input.select(localKey, libraryFilter, target)
                    else if (refined) session.refinedSelections[localKey] = libraryFilter to target
                    else librarySelections[localKey] = target
                } else {
                    val origin = currentCards?.byId?.get(id)?.group?.main ?: return@select false
                    if (!sourceAllowed(origin.source) || origin.stageId != catalogCards?.byId?.get(id)?.group?.main?.stageId)
                        return@select false
                    if (queryText.isEmpty()) session.catalogueOrigins[catalogueKey] = origin.stageId
                    else selectedSearchId = origin.stageId
                }
                true
            },
            runningActions = if (discover) emptyList() else runningPanelActions,
            runningCount = runningPanelActions.size,
            onRunningGames = { if (stageAvailable && !working) shelf = GalShelfPage.RUNNING },
            catalogCards = catalogCards, localSelection = localSelection,
            shelfLabels = localResults?.shelfLabels.orEmpty(),
            discoveryFilter = discoveryFilter,
            onDiscoveryFilter = { homeFilter = it },
            onRecentGames = { if (ownsRows() && !input.open && input.term.isEmpty()) shelf = GalShelfPage.RECENT },
            onPicks = if (personalPicks) ({
                if (personalPicks && ownsRows() && !input.open && input.term.isEmpty()) shelf = GalShelfPage.PICKS
            }) else null,
            onVersions = { game -> openStageGame(game, launch = false, tab = GalDetailTab.EDITIONS) },
            // Check the APK only while this card actually has a visible action strip.
            installedAction = { installed ->
                val running = library.runningGame(installed.id)
                when {
                    installed.id == library.activeSaveGame || library.isStarting(installed.id) -> null
                    running?.display != null -> "回到游戏"
                    running != null || installed.id in library.activeSessions -> null
                    stageInstallation(installed) == true -> installed.playLabel()
                    else -> null
                }
            },
            onPlayInstalled = { game ->
                if (ownsRows() && currentShortcut == game && currentRecords[game.id] == game &&
                    game.id != library.activeSaveGame && !library.isStarting(game.id) &&
                    (game.id !in library.activeSessions || library.runningGame(game.id)?.display != null)) {
                    openLocalOrDetail(game, launch = true)
                }
            },
            onPlay = { game -> openStageGame(game, launch = true) },
            onDetails = { game -> openStageGame(game, launch = false) },
            onToggleFavorite = { game -> scope.launch { library.load(); save {
                if (!ownsRows()) return@save
                val group = currentCards?.byId?.get(game.id)?.group
                if (discover && (group == null || group != catalogCards?.byId?.get(game.id)?.group ||
                        group.main.source != game.onlineSource || group.main.pageUrl != game.onlinePage ||
                        group.origins.any { !sourceAllowed(it.source) }))
                    return@save
                val online = group?.main
                val origins = group?.origins.orEmpty()
                val index = currentLookup
                val visible = index.visibleEditions(origins)
                val known = origins.mapNotNull(index::existingEntry).distinctBy(GalGame::id)
                val eligible = known.filter { it in visible && it.todayVisible(hiddenSources, touchGalConfigured) }
                val existing = eligible.singleOrNull()
                if (online != null && (visible.size > 1 ||
                        existing != null && !index.automaticEdition(online, origins, existing))) {
                    if (!working && ownsRows()) openDetail(online, GalDetailTab.EDITIONS)
                    notify("请先选择要更改收藏的版本。")
                    return@save
                }
                if (online != null && existing == null && (known.isNotEmpty() || visible.isNotEmpty())) {
                    notify("请先在游戏库中确认作品的版本和可见性。")
                    return@save
                }
                if (online != null && existing == null) library.addOnline(online, favorite = true, origins = origins)
                else {
                    val target = existing ?: currentRecords[game.id]?.takeIf {
                        it.addedAt == game.addedAt && it.hidden == game.hidden && it.sameLaunchSettings(game)
                    } ?: return@save
                    if (target.favorite != game.favorite) {
                        notify("收藏状态已变化，请重新确认。")
                        return@save
                    }
                    library.toggleFavorite(target, origins, automatic = online != null)
                }
            } } }, modifier = Modifier.fillMaxSize().then(if (visit == null) routeArrival else Modifier),
            active = acceptsStageInput, searchRequest = searchRequest, searchBlocked = !stageVisible || working,
            loadingLibrary = !discover && (!library.loaded || retryingLibrary), filteringLibrary = localResults == null,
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
            primaryAction = { game, inspectAction ->
                val running = if (discover) null else library.runningGame(game.id)
                val action = when {
                    discover || !inspectAction -> GalStageAction("查看详情")
                    running?.display != null -> GalStageAction("回到游戏")
                    running != null -> GalStageAction("游戏运行中", enabled = false)
                    library.isStarting(game.id) -> GalStageAction("正在启动游戏", enabled = false)
                    library.activeSaveGame == game.id -> GalStageAction("正在处理存档", enabled = false)
                    game.id in library.activeSessions -> GalStageAction("正在结算游玩", enabled = false)
                    game.androidPackageName != null && game.onlinePage != null -> when (stageInstallation(game)) {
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
                val summary = when {
                    discover -> null
                    game.id in library.pendingHostWrites || game.id in library.failedPlaytimes -> "游玩记录待同步"
                    view == GalView.RECENT && game.showsRequest(recentScope) -> null
                    running != null -> "本次运行 ${rememberGalElapsed(running.elapsedMillis, acceptsStageInput)}"
                    else -> library.lastPlayLabel(game)
                }
                if (summary != null) action.copy(sessionSummary = summary) else action
            },
            onSourceTools = { filtersFirst ->
                if (discover) sourcePickerOpen = true else {
                    libraryFiltersFirst = filtersFirst
                    libraryToolsOpen = true
                }
            },
            emptyMessage = if (!discover) {
                when {
                    retryingLibrary -> "正在重新读取游戏库…"
                    library.unreadable -> "暂时无法读取本机游戏库，已有数据未改动。"
                    localResults == null -> if (localSearch) "正在搜索${view.title}…" else "正在整理${view.title}…"
                    resetPeriod -> "${period.title}没有匹配的记录"
                    resetTimeline && recentScope == GalRecentScope.OPENED -> "暂无确认打开的游戏，启动请求可在最近活动中查看"
                    resetTimeline -> "暂无匹配的启动请求"
                    filtersHideResults -> "当前筛选下没有匹配的游戏"
                    else -> null
                }
            } else when {
                range.sources.isEmpty() -> "当前范围没有可用来源，请选择或启用来源"
                sourceList.isEmpty() -> source?.let { selectedSource ->
                    selectedSource.queryHint(queryText)?.let { "${selectedSource.title} · $it" }
                }
                    ?: if (queryText.isEmpty()) "请输入标题搜索这些来源" else "请缩短关键词或切换来源"
                results.offline -> "当前范围没有可显示的本机目录或缓存作品"
                results.deferredCount > 0 -> "还有 ${results.deferredCount} 个来源尚未读取，可手动重试"
                waitingLabel != null -> "已响应 ${sourceList.size - pending.size} / ${sourceList.size} · $waitingLabel"
                pending.isNotEmpty() || feeds.size < sourceList.size -> "正在加载线上作品…"
                allDiscoverSourcesFailed -> failed.values.singleOrNull()?.error ?: "所选来源暂时不可用，可在来源中查看原因"
                failedCount > 0 -> "已响应的来源暂无匹配，另有 $failedCount 个来源异常"
                canExpandSearch -> "${range.title} 没有找到匹配的作品"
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
                range.sources.isEmpty() -> "选择来源"
                sourceList.isEmpty() -> if (queryText.isEmpty()) "仅搜索" else "调整关键词"
                drafting -> "${sourceList.size} 个来源"
                results.offline -> "离线 · 本机目录与缓存"
                results.deferredCount > 0 -> "${results.deferredCount} 个来源待读取"
                waitingLabel != null -> "${sourceList.size - pending.size}/${sourceList.size} · $waitingLabel"
                pending.isNotEmpty() -> "已响应 ${sourceList.size - pending.size} / ${sourceList.size}" +
                    if (failedCount > 0) " · $failedCount 异常" else ""
                results.paused.isNotEmpty() -> "${results.paused.size} 个来源等待重试"
                retainedCount > 0 -> "$failedCount 异常 · 已保留结果"
                failedCount > 0 -> "$failedCount 个来源异常"
                unsupported > 0 && queryText.isNotEmpty() -> "${sourceList.size} 已查 · $unsupported 跳过"
                else -> "${sourceList.size} 个来源"
            },
            onRefreshSources = when {
                !discover || drafting || results.offline -> null
                retryCount > 0 -> ({ retryDiscover(failuresOnly = true) })
                pending.isEmpty() && failedCount == 0 && feeds.keys.any(results::bulkEligible) -> ({ retryDiscover() })
                else -> null
            },
            onExpandSearch = if (canExpandSearch) ({ chooseScope("all") }) else null,
            onRetryEmpty = when {
                !discover && library.unreadable -> ::retryLibrary
                discover && retryCount > 0 && !results.offline -> ({ retryDiscover(failuresOnly = true) })
                else -> null
            })

        visit?.takeIf { session.credentials === accountRevision }?.let { visit ->
            val online = visit.game
            val catalogOrigins = groupsByOrigin[online.stageId]?.origins.orEmpty().let { group ->
                if (visit.fromWorkCentre) group.filter(online::sameGalWork) else group
            }
            detailUiState.SaveableStateProvider("detail:${visit.serial}") {
                val centreGame = visit.state.details[online.stageId] ?: online
                if (visit.fromWorkCentre && (!online.onlineVisible(library.items, hiddenSources) ||
                    !centreGame.onlineVisible(library.items, hiddenSources))) {
                    GalPanel("作品暂不可用", onDismiss = { closeDetail(visit) }) {
                        Text("游戏或来源已变化，请返回作品中心重新选择。")
                    }
                    return@SaveableStateProvider
                }
                val tabUiState = rememberSaveableStateHolder()
                CompositionLocalProvider(websiteOpener) {
                    val chosenSource = (visit.state.choice ?: online).source
                    val detailActive = active && !storageOpen && gameSurface == null && editor == null && launchIssue == null &&
                        website == null && !downloadQueueOpen && !runtimePanelOpen && !appPickerOpen &&
                        windowsEntryChoice == null && !working
                    if (chosenSource == GalSource.TOUCHGAL && !touchGalConfigured) {
                        if (!detailActive) return@CompositionLocalProvider
                        val record = visit.state.record
                        GalPanel("TouchGal 授权", onDismiss = {
                            if (detailHistory.lastOrNull() === visit && !record.saving) {
                                record.draft?.takeIf { record.changed }?.let { session.detachedRecords[it.gameId] = record }
                                closeDetail(visit)
                            }
                        }, dismissEnabled = !record.saving) {
                            if (record.changed) Text("未提交的游玩记录会保留，可回游戏库继续编辑。")
                            GalTouchGalSettings(enabled = active && !record.saving, account = touchGal,
                                ownsPage = { detailHistory.lastOrNull() === visit && workspaceActive && !record.saving })
                        }
                        return@CompositionLocalProvider
                    }
                    GalOnlinePanel(online, visit.openingTab, catalogOrigins, enabledSources, library, library.loaded && !library.unreadable,
                        account = accountRevision,
                        checks = installationChecks, lookup = lookup, preferredVersion = visit.preferredVersion,
                        ownsVisit = { detailHistory.lastOrNull() === visit && session.credentials === touchGalSessionChanges.value },
                        active = detailActive,
                        state = tabUiState, visitState = visit.state, modifier = routeArrival,
                        onDismiss = { closeDetail(visit) }, onOpen = ::openSourcePage,
                        onRelatedWork = ::openRelatedDetail,
                        onDownload = { owner, item ->
                            library.downloads.startGame(item, owner, allowed = { sourceAllowed(owner.source) }) {
                                registerArchive(owner, it)
                            }
                        },
                        onPrepare = { owner, downloadKey, password, destination ->
                            library.downloads.prepare(downloadKey, password, destination) { registerArchive(owner, it) }
                        },
                        onApk = ::addDownloadedApk,
                        onPlayInstalled = { play(it) },
                        onBind = { owner, selectedBuild ->
                            val game = selectedBuild ?: owner.asGame()
                            editor = GalEditor(game, steamOnly = false)
                            chooseFolder()
                        },
                        onEdit = { game -> editor = GalEditor(game) },
                        onLocal = { game ->
                            if (detailHistory.lastOrNull() === visit && editor == null && !working &&
                                game.todayVisible(hiddenSources, touchGalConfigured) && library.currentGame(game.id) == game)
                                editor = GalEditor(game, steamOnly = game.folderUri == null && game.steamId != null,
                                    page = GalEditorPage.OVERVIEW)
                        },
                        onSave = { owner, origins -> scope.launch {
                            if (detailHistory.lastOrNull() !== visit || !workspaceActive ||
                                touchGalSessionChanges.value !== accountRevision || library.items !== items) return@launch
                            if (save { library.addOnline(owner, origins = origins) }) notify("已加入游戏库。")
                        } },
                        onArtwork = { owner, image, edition, origins -> scope.launch {
                            if (detailHistory.lastOrNull() !== visit || !workspaceActive ||
                                touchGalSessionChanges.value !== accountRevision || library.items !== items) return@launch
                            if (save { library.setOnlineArtwork(owner, image, edition, origins) })
                                notify(if (image.kind == GalWorkImageKind.COVER) "已设为库封面。" else "已设为库横版图。")
                        } })
                }
            }
        }
        if (active && gameSurface == null && folderWork == null) launching?.let { (title, runner) ->
            Row(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp)
                .widthIn(max = 480.dp).background(MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(18.dp))
                .padding(horizontal = 18.dp, vertical = 12.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val ink = MaterialTheme.colorScheme.inverseOnSurface
                MotionBusyIndicator(Modifier.size(20.dp), color = ink, strokeWidth = 2.dp)
                Column(Modifier.weight(1f, fill = false)) {
                    Text(if (runner == GalRunner.AUTO) "正在核对游戏入口" else "正在启动 · ${runner.displayTitle()}",
                        color = ink, style = MaterialTheme.typography.labelLarge)
                    Text(title, color = ink, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (active && gameSurface != null && playingGame != null && playingSession != null) key(playingSession) {
            DisposableEffect(library, playingGame.id, playingSession) {
                onDispose { library.checkpointParked(playingGame.id, playingSession) }
            }
            val release: () -> Unit = {
                if (session.frontWindow === playingSession.windowToken) session.frontWindow = null
            }
            BackHandler(true, onBack = release)
            gameSurface(playingGame.title, release)
        }
    }

    val page = shelf
    val recentAvailable = page != null && (page != GalShelfPage.PICKS || personalPicks) &&
        active && toolsClosed && !storageOpen && selectedOnlineDetail == null &&
        lifecycle.isAtLeast(Lifecycle.State.STARTED)
    // A panel reopened on the same tab has a different owner, even if its data is identical.
    val panelOwner = remember(recentAvailable, page, library, view, range, accountRevision) { Any() }
    val currentPanel by rememberUpdatedState(panelOwner)
    if (recentAvailable && page != null) {
        val owner = accountRevision
        fun canChoose() = currentPanel === panelOwner && shelf == page && !working && viewName == view.name &&
            touchGalSessionChanges.value === owner &&
            (platformKind != PlatformKind.ANDROID || lifecycle == Lifecycle.State.RESUMED)
        val offered = if (discover && !searching && discoveryFilter == GalDiscoveryFilter.ALL) groups else emptyList()
        GalRecentPanel(library, installationChecks, hiddenSources, touchGalConfigured, enabled = canChoose(),
            page = page, personalPicks = personalPicks, catalog = offered,
            runningActions = runningPanelActions,
            retrying = retryingLibrary, onRetry = { if (canChoose()) retryLibrary() },
            onPage = { if (canChoose() && (it != GalShelfPage.PICKS || personalPicks)) shelf = it },
            onDismiss = { if (currentPanel === panelOwner) shelf = null },
            onLibrary = if (view == GalView.LIBRARY) null else ({
                if (canChoose()) {
                    shelf = null
                    selectView(GalView.LIBRARY)
                }
            }),
            onCatalog = { group ->
                if (canChoose() && page == GalShelfPage.PICKS && library.items === items &&
                    currentCards?.byId?.get(group.id)?.group == group && group in offered && group.origins.all {
                        sourceAllowed(it.source) && it.source in sourceList && !currentLookup.mayContain(it)
                    }) {
                    shelf = null
                    openDetail(group.main)
                }
            },
            onChoose = choose@{ game, expected, launch ->
                if (!canChoose() || library.items !== items || !game.todayVisible(hiddenSources, touchGalConfigured) ||
                    library.currentGame(game.id) != game) return@choose
                // A stale window action must never start a replacement process, even for the same edition.
                if (launch && (page == GalShelfPage.PICKS || library.runningGame(game.id) !== expected ||
                        expected != null && expected.display == null ||
                        expected == null && (!game.hasGalLaunchTarget() || game.id in library.activeSessions ||
                            library.isStarting(game.id) || library.activeSaveGame == game.id))) return@choose
                shelf = null
                when {
                    !launch -> editor = GalEditor(game, steamOnly = game.folderUri == null && game.steamId != null,
                        page = GalEditorPage.OVERVIEW)
                    expected != null -> session.frontWindow = expected.windowToken
                    else -> play(game)
                }
            })
    }
    val sourcePickerState = rememberSaveableStateHolder()
    if (showSourcePicker) sourcePickerState.SaveableStateProvider("providers") {
        CompositionLocalProvider(websiteOpener) {
            GalSourceCenter(catalogue, results, queryText, touchGal,
                ownsPage = { sourcePickerOpen && workspaceActive && detailHistory.isEmpty() && website == null &&
                    discoveryTool == null && !downloadQueueOpen && !working },
                onToggle = toggle@{ option, enabled ->
                    if (!sourcePickerOpen || !workspaceActive || touchGalSessionChanges.value !== accountRevision ||
                        enabled != sourceAllowed(option) ||
                        option == GalSource.TOUCHGAL && !touchGalAccessCurrent(accountRevision)) return@toggle
                    val next = if (enabled) hiddenSources + option.name else hiddenSources - option.name
                    hiddenSources = next
                    if (enabled) clearDisabledSource(option)
                    scope.launch {
                        sourceWrites.withLock {
                            if (hiddenSources != next) return@withLock
                            val stored = try {
                                withContext(Dispatchers.IO) {
                                    sourcePrefs.edit().putStringSet("hidden", next).commit()
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                false
                            }
                            if (!stored && hiddenSources == next) notify("本次启用设置已生效，暂时无法保存。")
                        }
                    }
                },
                onDownloads = { downloadQueueOpen = true },
                onTool = ::showDiscoveryTool,
                onDismiss = {
                    sourcePickerOpen = false
                    sourcePickerState.removeState("providers")
                })
        }
    }

    if (selectedOnlineDetail == null && active) discoveryTool?.let { tool ->
        discoveryToolState.SaveableStateProvider(tool.name) {
            val openWork: (GalOnlineGame) -> Unit = { work ->
                if (discoveryTool == tool && workspaceActive && detailHistory.isEmpty() &&
                    work.source == tool.provider && sourceAllowed(work.source) &&
                    touchGalSessionChanges.value === accountRevision) openDetail(work)
            }
            val dismissTool = {
                if (discoveryTool == tool && detailHistory.isEmpty()) {
                    session.toolMemory.page = null
                    discoveryTool = null
                }
            }
            if (!sourceAllowed(tool.provider)) {
                GalPanel("来源已停用", dismissTool) { Text("请先在目录来源中启用${tool.provider.title}。") }
            } else CompositionLocalProvider(LocalGalDetailReads provides lifecycle.isAtLeast(Lifecycle.State.STARTED)) {
                when (tool) {
                    GalDiscoveryTool.CALENDAR -> GalKungalReleaseCalendar(openWork, dismissTool, session.toolMemory)
                    GalDiscoveryTool.KUNGAL_BROWSER -> GalKungalDiscovery(openWork, dismissTool, session.toolMemory)
                    GalDiscoveryTool.NEXTMOE_RANKINGS -> GalNextMoeRankings(openWork, dismissTool, session.toolMemory)
                }
            }
        }
    }

    if (libraryToolsOpen && !downloadQueueOpen && visit == null) {
        // The management and explicit backup tools can include private rows. Never let
        // that selection broaden the scope of a chart, ranking, or lifetime total.
        val statsRows = remember(filtered, hiddenSources, touchGalConfigured, accountRevision, workspaceActive) {
            if (!workspaceActive) emptyList() else filtered.filter { it.todayVisible(hiddenSources, touchGalConfigured) }
        }
        GalLibraryTools(library, libraryFilter, view, recentScope, { recentScopeName = it.name },
            filtered, statsRows, { libraryFilter = it }, enabled = library.loaded && localResults != null && !library.unreadable && !working,
            filtersFirst = libraryFiltersFirst,
            filtering = localResults == null || retryingLibrary,
            filtersEnabled = workspaceActive && library.loaded && !library.unreadable && !working,
            onRetryRead = if (workspaceActive && library.unreadable && !retryingLibrary && !working) ::retryLibrary else null,
            onDismiss = { libraryToolsOpen = false }, onDownloads = { downloadQueueOpen = true },
            onStorage = {
                libraryToolsOpen = false
                rootNavigation.requestStorage()
            },
            onManage = { game, fromStats ->
                // Never follow a title or a sibling edition into another record.
                if (libraryToolsOpen && workspaceActive && !working && editor == null && detailHistory.isEmpty() &&
                    (!fromStats || accountRevision === touchGalSessionChanges.value &&
                        game.todayVisible(hiddenSources, touchGalConfigured && touchGalAccessCurrent(accountRevision))) &&
                    !downloadQueueOpen && game.id in currentDisplay && currentRecords[game.id] == game &&
                    library.currentGame(game.id) == game) {
                    libraryToolsOpen = false
                    editor = GalEditor(game, steamOnly = game.folderUri == null && game.steamId != null,
                        page = GalEditorPage.OVERVIEW)
                }
            })
    }

    if (importing && batchReview == null) GalImportMenu(working, importIssue, { importing = false }) { option ->
        if (!working) when (option) {
            GalImportOption.FOLDER -> chooseFolder()
            GalImportOption.BATCH -> batchFolderPicker.launch(null)
            GalImportOption.APPS -> { importing = false; appPickerOpen = true }
            GalImportOption.APK -> apkPicker.launch(arrayOf("application/vnd.android.package-archive"))
            GalImportOption.PSP -> pspPicker.launch(arrayOf("*/*"))
            GalImportOption.RUNTIME -> { importing = false; runtimeEntry = null; runtimePanelOpen = true }
            GalImportOption.DISCOVER -> { importing = false; selectView(GalView.DISCOVER) }
            GalImportOption.DOWNLOADS -> { importing = false; downloadQueueOpen = true }
        }
    }

    batchReview?.let { review ->
        fun finishBatch(game: GalGame? = null) {
            if (working || review.saving || batchReview !== review) return
            batchReview = null
            if (review.added == null) return
            importing = false
            selectView(GalView.LIBRARY)
            session.filters.getValue(GalView.LIBRARY).value = GalLibraryFilter()
            searches.inputs.getValue(GalView.LIBRARY).dismiss()
            val target = game ?: review.added?.firstOrNull()
            if (target != null) librarySelections[GalView.LIBRARY.name] = GalVersionSelection(target)
            if (game != null) library.currentGame(game.id)?.takeIf { it.addedAt == game.addedAt }?.let {
                editor = GalEditor(it, page = GalEditorPage.OVERVIEW)
            }
        }
        GalBatchPanel(review, busy = working || review.saving, onDismiss = { finishBatch() },
            onChooseRoot = { importing = true; batchFolderPicker.launch(null) },
            onOpen = { finishBatch(it) }, onImport = {
                if (!working && !review.saving && batchReview === review && review.added == null && review.selection.isNotEmpty()) {
                    working = true
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            review.submit(library)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            review.issue = "写入游戏库失败。已保留勾选，请检查存储空间后重试。"
                            notify("游戏库写入失败，已保留本次勾选。")
                        } finally {
                            working = false
                        }
                    }
                }
            })
    }

    if (appPickerOpen) GalInstalledAppPicker(onDismiss = { appPickerOpen = false }, busy = working, onSelect = { app ->
        addAndroidEntry { library.registerAndroidApp(null, app, reviewApp(app)) }
    })

    // Keep the originating edition and record state while a child owns the screen.
    // On park, exit or a cancelled entry selection, return to that same overview.
    val overviewCovered = gameSurface != null || launching != null || windowsEntryChoice != null || launchIssue != null
    editor?.takeUnless { it.page == GalEditorPage.OVERVIEW && overviewCovered }?.let { current -> key(current.game.id) {
        val storedGame = recordsById[current.game.id]
        val stored = storedGame != null
        val initiallyStored = remember(current.inputs, library.loaded) { stored }
        fun showOverview(game: GalGame) {
            editor = GalEditor(game, steamOnly = game.folderUri == null && game.steamId != null, page = GalEditorPage.OVERVIEW)
        }
        if (storedGame != null && (storedGame.addedAt != current.original.addedAt ||
            storedGame.hidden && !current.original.hidden)) {
            GalPanel("记录已变化", { if (editor?.inputs === current.inputs) editor = null }) {
                Text("请返回游戏库，重新选择需要查看的记录。")
            }
        } else if (current.page == GalEditorPage.OVERVIEW && storedGame != null) {
            val detached = session.detachedRecords[storedGame.id]
            LaunchedEffect(current.inputs, storedGame.id, detached?.saving) {
                val record = detached ?: return@LaunchedEffect
                val draft = record.draft
                if (draft == null) session.detachedRecords.remove(storedGame.id)
                else if (draft.original.addedAt == storedGame.addedAt && current.inputs.record.draft == null && !record.saving) {
                    current.inputs.record.draft = draft
                    session.detachedRecords.remove(storedGame.id)
                }
            }
            val mode = galEntryMode(storedGame, library, installationChecks)
            var reviewSearch by remember(current.inputs, accountRevision, enabledSources) { mutableStateOf(false) }
            val linked = remember(storedGame, enabledSources) { storedGame.linkedCatalogue(enabledSources) }
            val release = rememberGameAgendaInfo(library, storedGame)?.takeIf {
                storedGame.sourcesAvailable(enabledSources) && it.work.source in enabledSources
            }
            fun acceptsLocal() = editor?.inputs === current.inputs && workspaceActive && !working &&
                !current.inputs.record.changed && !current.inputs.record.saving &&
                library.currentGame(storedGame.id) == storedGame && touchGalSessionChanges.value === accountRevision
            val visible = active && gameSurface == null && website == null && launchIssue == null && !reviewSearch
            CompositionLocalProvider(LocalGalWebsiteOpener provides ::openWebsite,
                LocalGalDetailReads provides (visible && lifecycle.isAtLeast(Lifecycle.State.STARTED))) {
                GalLocalOverview(storedGame, library, mode, working || library.activeSaveGame == storedGame.id,
                    current.inputs.record, current.inputs.locationIssue,
                    onlineEnabled = storedGame.sourcesAvailable(enabledSources),
                    catalogSource = linked?.source,
                    release = release,
                    onRelease = {
                        if (release != null && acceptsLocal() && sourceAllowed(release.work.source) &&
                            storedGame.sourcesAvailable(enabledSources)) {
                            editor = null
                            openLocalEditions(release.work, storedGame, GalDetailTab.OVERVIEW)
                        }
                    },
                    onCatalog = {
                        if (linked != null && acceptsLocal()) {
                            editor = null
                            openLocalEditions(linked, storedGame, GalDetailTab.OVERVIEW)
                        }
                    },
                    onDismiss = { if (editor?.inputs === current.inputs) editor = null },
                    onEdit = { if (acceptsLocal()) editor = GalEditor(storedGame, steamOnly = current.steamOnly, page = GalEditorPage.EDIT_FROM_OVERVIEW) },
                    onRelocate = relocate@{
                        if (!acceptsLocal()) return@relocate
                        editor = GalEditor(storedGame, page = GalEditorPage.EDIT_FROM_OVERVIEW)
                        chooseFolder()
                    },
                    onPlay = launchLocal@{
                        if (!acceptsLocal()) return@launchLocal
                        openLocalOrDetail(storedGame, launch = true)
                    },
                    onFind = editions@{
                        if (!acceptsLocal() || !storedGame.sourcesAvailable(enabledSources)) return@editions
                        val origin = storedGame.storedGalOnlineGame()?.takeIf {
                            it.source in enabledSources && it.validWorkPage() && !storedGame.hasOnlineIdConflict(it)
                        } ?: linked
                        if (origin == null) reviewSearch = true
                        else {
                            editor = null
                            openLocalEditions(origin, storedGame)
                        }
                    })
                if (reviewSearch) GalLocalSearchReview(storedGame, rangeName, enabledSources, { reviewSearch = false }) { title, source ->
                    if (reviewSearch && acceptsLocal() && storedGame.sourcesAvailable(enabledSources) &&
                        detailHistory.none { it.state.record.changed || it.state.record.saving }) {
                        reviewSearch = false
                        editor = null
                        if (downloadQueueOpen) dismissDownloads()
                        discardDetails(0)
                        searchSource = source
                        onlineInput.openEditor(focus = false)
                        onlineInput.replace(title)
                        selectView(GalView.DISCOVER)
                    }
                }
            }
        } else if (current.page == GalEditorPage.OVERVIEW || !library.loaded || library.unreadable) {
            GalPanel("本机作品", { editor = null }) {
                Text(if (!library.loaded) "正在读取游戏库…" else "暂时无法读取这条游戏记录。")
            }
        } else GalgameEditor(current, storedGame, library, items, working || current.inputs.committing,
            enabledSources = enabledSources, lookup = lookup,
            metadataCurrent = { workspaceActive && !working && website == null && !runtimePanelOpen &&
                editor === current && library.items === items &&
                touchGalSessionChanges.value === accountRevision && !current.inputs.committing },
            metadataLocks = storedGame?.lockedMetadata.orEmpty(),
            onUseExisting = { existing, bind ->
                if (!working && editor?.inputs === current.inputs && !current.inputs.committing &&
                    library.currentGame(existing.id) == existing && !existing.hidden) {
                    if (bind) current.folder?.let { editor = GalEditor(existing).withLocation(it).copy(executable = current.executable) }
                    else showOverview(existing)
                }
            },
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
                current.game.folderUri?.let { location ->
                    scanFolder("核对游戏目录…", current.inputs) {
                        val folder = inspectGalFolder(context, location)
                        currentCoroutineContext().ensureActive()
                        check(folder.uri.galFolderKey() == location.galFolderKey())
                        editor?.takeIf { it.inputs === current.inputs && it.game.folderUri == location }?.let { latest ->
                            editor = latest.withLocation(folder)
                            if (platformKind == PlatformKind.ANDROID) recordInspection(latest.game, location, folder)
                        }
                    }
                }
            },
            onPickArt = { current.inputs.pickingArtwork = it; imagePicker.launch(arrayOf("image/*")) },
            onPickLocale = { current.inputs.pickingLocale = true; localePicker.launch(null) },
            onOverview = { if (!working && storedGame != null) showOverview(storedGame) },
            onSave = { draft, decision ->
                val game = draft.game.copy(title = draft.title.trim(),
                    executable = galRelativePath(draft.executable), steamId = draft.steam.trim().toIntOrNull(),
                    runner = draft.runner, cover = draft.cover, artwork = draft.artwork,
                    synopsis = draft.synopsis, bangumiId = draft.bangumiId,
                    vndbId = draft.vndbId, aliases = draft.aliases)
                if (!working) {
                    working = true
                    scope.launch {
                        if (draft.inputs.committing || editor?.inputs !== draft.inputs) {
                            working = false
                            return@launch
                        }
                        draft.inputs.committing = true
                        try {
                            val records = library.items.orEmpty()
                            val existing = records.firstOrNull { it.id == game.id }
                            if ((existing != null) != initiallyStored || existing != null && !existing.sameEditorFields(draft.original)) {
                                notify("这条记录的资料或启动设置已变化，请重新打开作品。")
                                return@launch
                            }
                            if (existing?.sameFolderEntry(game) != true && game.folderConflict(records) != null) {
                                notify("此入口已经关联其他作品，原记录已保留。")
                                return@launch
                            }
                            if (existing != null && !library.canChangeLaunchTarget(existing, game)) {
                                notify("请先退出游戏，完成存档和游玩记录写入，再修改启动位置或方式。")
                                return@launch
                            }
                            val folder = game.folderUri
                            val exe = game.executable
                            if (game.hasWindowsFolder && folder != null && exe != null && existing?.sameFolderEntry(game) != true &&
                                !validGalWindowsEntry(folder, exe)) {
                                notify("未能读取该目录内的 EXE。请核对相对路径或重新查找启动文件。")
                                return@launch
                            }
                            if (editor?.inputs !== draft.inputs || !workspaceActive) return@launch
                            if (existing != null && platformKind == PlatformKind.ANDROID) {
                                val prior = existing.requestedRunner?.takeIf { it.inKayo } ?: resolveGalRunner(existing)
                                if (prior.inKayo && (existing.folderUri != game.folderUri || prior != resolveGalRunner(game)))
                                    protectGalCoreSwitch(context, existing.copy(runner = prior))
                            }
                            if (save { library.save(game, expected = existing, inserting = !initiallyStored,
                                    inspected = draft.folder != null, decision = decision) } && editor?.inputs === draft.inputs) {
                                if (!stored) {
                                    selectView(GalView.STAGE)
                                    session.filters.getValue(GalView.STAGE).value = GalLibraryFilter()
                                    searches.inputs.getValue(GalView.STAGE).dismiss()
                                    librarySelections[GalView.STAGE.name] = GalVersionSelection(game)
                                }
                                if (draft.page == GalEditorPage.EDIT_FROM_OVERVIEW ||
                                    visit == null && !downloadQueueOpen && (!stored || draft.explicitInspection ||
                                        existing?.folderUri != game.folderUri || existing?.executable != game.executable)) {
                                    showOverview(library.currentGame(game.id) ?: game)
                                } else editor = null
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
            onRemove = { reviewed ->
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
                            if (save { library.remove(reviewed) } && editor?.inputs === current.inputs) {
                                librarySelections.filterValues { it.matches(current.game) }.keys.forEach { librarySelections.remove(it) }
                                session.refinedSelections.filterValues { it.second.matches(current.game) }.keys.forEach {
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

    folderWork?.let { work -> GalScanPanel(work) }

    if (runtimePanelOpen) GalPanel(runtimeEntry?.let { "管理《${it.title}》的运行器" } ?: "安卓运行工具",
        { runtimePanelOpen = false; runtimeEntry = null }) {
        val preview = runtimeEntry
        val target = preview?.let { row -> library.currentGame(row.id)?.takeIf {
            it.addedAt == row.addedAt && it.sameLaunchSettings(row) && it.sameSaveLink(row) &&
                !it.needsRunnerSetup() && editor?.hasChanges(it) == false
        } }
        GalRuntimeManagement(context, preview, preview?.let(::resolveGalRunner), library, ::notify,
            onPlayReady = target?.let { stored -> { prepare: Boolean ->
                if (runtimePanelOpen && runtimeEntry === preview && !working && workspaceActive &&
                    library.currentGame(stored.id) == stored && editor?.hasChanges(stored) == false) {
                    runtimePanelOpen = false
                    runtimeEntry = null
                    play(stored, prepareEngineCore = prepare)
                }
            } })
    }

    windowsEntryChoice?.let { choice ->
        GalWindowsEntryPicker(choice, onDismiss = { if (windowsEntryChoice === choice) windowsEntryChoice = null },
            onRetry = { if (windowsEntryChoice === choice) play(choice.game, showWindowsChoices = true) },
            onPlay = { file, decision ->
                if (windowsEntryChoice === choice) play(choice.game, windowsEntry = file, decision = decision)
            }, onLocate = {
                if (windowsEntryChoice === choice && ownsLaunch() && !working) {
                    windowsEntryChoice = null
                    if (library.currentGame(choice.game.id)?.sameSaveLink(choice.game) == true) {
                        editor = GalEditor(choice.game)
                        chooseFolder()
                    } else notify("版本或存档设置已变化，请重新选择游戏。")
                }
            })
    }

    launchIssue?.let { issue -> GalPanel(
        if (platformKind == PlatformKind.ANDROID && issue.result.status in setOf(GalLaunchStatus.RUNNER_MISSING, GalLaunchStatus.SETUP_REQUIRED))
            "准备运行组件" else "暂时无法启动", { if (launchIssue === issue) launchIssue = null }) {
        fun manageIssue(target: GalEditor, locate: Boolean = false) {
            if (launchIssue !== issue || working || !ownsLaunch()) return
            launchIssue = null
            if (library.currentGame(issue.game.id)?.sameSaveLink(issue.game) != true) {
                notify("版本或存档设置已变化，请重新选择游戏。")
                return
            }
            editor = target
            if (locate) chooseFolder()
        }
        Text(issue.game.title, style = MaterialTheme.typography.titleMedium)
        Text(issue.runner.displayTitle(), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge)
        Text(issue.result.message, Modifier.fillMaxWidth().background(
            MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp)).padding(12.dp),
            color = MaterialTheme.colorScheme.onErrorContainer)
        if (issue.result.status in setOf(GalLaunchStatus.RUNNER_MISSING, GalLaunchStatus.SETUP_REQUIRED)) {
            if (platformKind == PlatformKind.ANDROID) {
                GalRuntimeManagement(context, issue.game, issue.runner, library, ::notify,
                    onPlayReady = { prepare ->
                        if (launchIssue === issue) play(issue.game, issue.runner, prepareEngineCore = prepare)
                    })
            }
        }
        val alternatives = remember(issue) { galRunnersForGame(issue.game).filter { it != issue.runner } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (issue.game.hasWindowsFolder) {
                if (issue.runner == GalRunner.WINDOWS_JAPANESE && issue.result.status == GalLaunchStatus.SETUP_REQUIRED) {
                    MotionButton(onClick = {
                        manageIssue(GalEditor(issue.game, runner = GalRunner.WINDOWS_JAPANESE))
                    }) { Text("配置日语启动工具") }
                } else MotionButton(onClick = {
                    if (launchIssue === issue) play(issue.game, showWindowsChoices = true)
                }) { Text("查找启动文件") }
                MotionTextButton(onClick = {
                    manageIssue(GalEditor(issue.game, page = GalEditorPage.OVERVIEW))
                }) { Text("查看作品与存档") }
                MotionTextButton(onClick = {
                    manageIssue(GalEditor(issue.game), locate = true)
                }) { Text("重新定位游戏目录") }
            } else {
                if (issue.result.status == GalLaunchStatus.INVALID_ENTRY && issue.game.folderUri != null) {
                    MotionButton(onClick = {
                        manageIssue(GalEditor(issue.game), locate = true)
                    }) { Text("重新授权或定位目录") }
                    MotionTextButton(onClick = { if (launchIssue === issue) play(issue.game, issue.runner) }) { Text("重试启动") }
                } else if (issue.runner !in setOf(GalRunner.ENGINEHOST, GalRunner.PPSSPP, GalRunner.WINLATOR) ||
                    issue.result.status !in setOf(GalLaunchStatus.RUNNER_MISSING, GalLaunchStatus.SETUP_REQUIRED)) {
                    MotionButton(onClick = { if (launchIssue === issue) play(issue.game, issue.runner) }) { Text("重试启动") }
                }
                MotionTextButton(onClick = { manageIssue(GalEditor(issue.game)) }) { Text("管理游戏") }
            }
            alternatives.forEach { runner ->
                val confirm = issue.game.needsSaveLinkDecision(issue.game.copy(runner = runner))
                MotionTextButton(onClick = {
                    if (launchIssue === issue) {
                        if (confirm) {
                            manageIssue(GalEditor(issue.game, runner = runner))
                        } else play(issue.game, runner)
                    }
                }) {
                    Text(if (confirm) "改用 ${runner.displayTitle()} · 核对存档" else "用 ${runner.displayTitle()} 启动")
                }
            }
        }
    } }
    // Playing a just-installed game temporarily covers its queue. Preserve the
    // original group, query and scroll until the user actually closes the queue.
    if (downloadQueueOpen && editor == null && website == null && !overviewCovered) {
        downloadQueueState.SaveableStateProvider("queue") {
            fun ownsQueue() = downloadQueueOpen && workspaceActive && !working && editor == null &&
                session.frontWindow == null && launchIssue == null && launching == null &&
                website == null && windowsEntryChoice == null && lifecycle.isAtLeast(Lifecycle.State.STARTED) &&
                (platformKind != PlatformKind.ANDROID || lifecycle == Lifecycle.State.RESUMED) &&
                touchGalSessionChanges.value === accountRevision
            GalDownloadQueue(library, installationChecks, enabledSources, onDismiss = { if (ownsQueue()) dismissDownloads() },
                onViewWork = viewWork@{ work ->
                    if (!ownsQueue()) return@viewWork
                    if (!sourceAllowed(work.source)) {
                        notify("此来源暂不可用，请先核对来源设置和授权。")
                        return@viewWork
                    }
                    downloadQueueOpen = false
                    val edition = galDirectCatalog.firstOrNull { it.stageId == work.stageId }?.let(::galAuthorGameForDevice) ?: work
                    detailHistory = detailHistory + GalDetailVisit(edition, GalDetailTab.EDITIONS,
                        nextDetailSerial++, returnToDownloads = true)
                },
                onPlay = { game ->
                    if (ownsQueue() && !game.hidden && game.sourcesAvailable(enabledSources) && library.currentGame(game.id) == game) {
                        openLocalOrDetail(game, launch = true)
                    }
                },
                onEdit = { game ->
                    if (ownsQueue() && !game.hidden && game.sourcesAvailable(enabledSources) &&
                        library.currentGame(game.id) == game) editor = GalEditor(game)
                },
                onRetry = retry@{ owner, asset ->
                    if (!ownsQueue() || !sourceAllowed(owner.source) || galOffline(context)) return@retry
                    val state = library.downloads.gameState(asset.key) ?: return@retry
                    if (state.work != owner || state.authorRetry(asset.key) != asset) return@retry
                    val work = galDirectCatalog.singleOrNull { it.stageId == owner.stageId && it.pageUrl == owner.pageUrl }
                        ?.let(::galAuthorGameForDevice) ?: return@retry
                    library.downloads.startGame(asset, work, allowed = { sourceAllowed(work.source) }) { registerArchive(work, it) }
                },
                onPrepare = { owner, key, password, destination ->
                    if (ownsQueue() && (owner == null || sourceAllowed(owner.source)))
                        library.downloads.prepare(key, password, destination) { registerArchive(owner, it) }
                },
                onInstallApk = { owner, key, file ->
                    if (ownsQueue() && (owner == null || sourceAllowed(owner.source))) addDownloadedApk(owner, key, file)
                })
        }
    }
    website?.let { page ->
        key(page) {
            GalWebsitePanel(page, onDismiss = { website = null },
                onDownload = { item -> library.downloads.startGame(item, null) { registerArchive(null, it) } },
                onShowDownloads = {
                    website = null
                    runtimePanelOpen = false
                    downloadQueueOpen = true
                })
        }
    }
    appReview?.let { review ->
        LaunchedEffect(active, review) { if (!active) review.result.cancel() }
        if (active) GalSaveLinkPanel(review.before, review.after, launching = false,
            onCancel = { review.result.cancel() }, onDecide = { review.result.complete(it) })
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
    choice: GalWindowsEntryChoice, onDismiss: () -> Unit, onRetry: () -> Unit,
    onPlay: (String, GalSaveLinkDecision?) -> Unit, onLocate: () -> Unit,
) {
    var selection by remember(choice) { mutableStateOf<String?>(null) }
    var reviewing by remember(choice) { mutableStateOf<String?>(null) }
    var filter by remember(choice) { mutableStateOf("") }
    val matches = remember(choice, filter) {
        if (filter.isBlank()) choice.paths else choice.paths.filter { it.contains(filter.trim(), ignoreCase = true) }
    }
    val visibleChoice = selection?.takeIf { it in matches && it !in choice.occupied }
    GalPanel(if (choice.issue == null) "选择启动文件" else "检查游戏位置", onDismiss, footer = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (choice.occupied.size == choice.paths.size) {
                MotionTextButton(onClick = onRetry) { Text("重新检查") }
                MotionButton(onClick = onLocate) { Text("重新定位游戏目录") }
            } else {
                val review = visibleChoice != null && choice.game.needsSaveLinkDecision(choice.game.copy(executable = visibleChoice))
                key(visibleChoice) {
                    MotionButton(onClick = {
                        if (visibleChoice != null && selection == visibleChoice && reviewing == null) {
                            if (review) reviewing = visibleChoice else onPlay(visibleChoice, null)
                        }
                    }, enabled = visibleChoice != null) {
                        Text(if (review) "核对存档并启动" else "记住并启动")
                    }
                }
                MotionTextButton(onClick = onLocate) { Text("重新定位") }
            }
        }
    }) {
        Text(choice.game.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(choice.game.locationDetail(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        choice.game.executable?.let { previous ->
            Text("原启动文件 · $previous", style = MaterialTheme.typography.bodySmall)
        }
        if (choice.paths.isNotEmpty() && choice.paths.size == choice.occupied.size) {
            Text("检测到的入口均已关联其他作品，请核对游戏目录。", color = MaterialTheme.colorScheme.error)
        }
        if (choice.issue != null) Text(choice.issue, color = MaterialTheme.colorScheme.error)
        else if (choice.paths.isEmpty()) Text("此目录没有找到游戏的 EXE。若发行版包含安装程序，完成安装后选择安装目录。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (choice.paths.size > 5) {
            MangaFormField(filter, {
                filter = it.take(160)
                if (selection?.contains(filter.trim(), ignoreCase = true) == false) selection = null
            }, label = { Text("筛选 ${choice.paths.size} 个启动文件") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            if (matches.isEmpty()) MotionTextButton(onClick = { filter = "" }) { Text("没有匹配的文件，清除筛选") }
        }
        GalEntryOptions(matches, selection, choice.suggested, choice.occupied, enabled = true) { selection = it }
    }
    reviewing?.let { file ->
        GalSaveLinkPanel(choice.game, choice.game.copy(executable = file), launching = true,
            onCancel = { reviewing = null }, onDecide = { decision ->
                if (reviewing == file && file == visibleChoice) onPlay(file, decision)
                reviewing = null
            })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalgameEditor(
    draft: GalEditor,
    storedGame: GalGame?,
    library: GalGameLibrary,
    records: List<GalGame>,
    busy: Boolean,
    enabledSources: List<GalSource>,
    lookup: GalGameLibrary.DiscoveryLookup,
    metadataCurrent: () -> Boolean,
    onUseExisting: (GalGame, Boolean) -> Unit,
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
    onSave: (GalEditor, GalSaveLinkDecision?) -> Unit,
    onRemove: (GalGame) -> Unit,
) {
    val stored = storedGame != null
    val initiallyStored = remember(draft.inputs) { stored }
    val initial = remember(draft.inputs) { storedGame ?: draft.original }
    var discardToOverview by remember(draft.game.id) { mutableStateOf<Boolean?>(null) }
    var removal by remember(draft.inputs) { mutableStateOf<GalGame?>(null) }
    val deleteConfirmation = removal != null
    var linkReview by remember(draft.inputs) { mutableStateOf<Pair<GalGame, GalEditor>?>(null) }
    var coverUrl by draft.inputs.cover
    var artworkUrl by draft.inputs.artwork
    var editingUrls by draft.inputs.editingUrls
    var urlError by remember(draft.game.id) { mutableStateOf(false) }
    val device = currentGalDownloadPlatform
    val preview = draft.game.copy(runner = draft.runner, steamId = draft.steam.trim().toIntOrNull(),
        executable = galRelativePath(draft.executable))
    val availableRunners = galRunnersForGame(preview)
    val selectedRunner = resolveGalRunner(preview)
    val peers: List<GalGame> = remember(records, preview.folderUri, preview.id) {
        val folder = preview.folderUri?.galFolderKey()
        if (folder == null) emptyList() else records.filter { it.id != preview.id && it.folderUri?.galFolderKey() == folder }
    }
    val titles: Map<String, List<GalGame>> = remember(records, stored) {
        if (stored) emptyMap() else records.filterNot(GalGame::hidden).groupBy { it.title.trim().lowercase() }
    }
    val titleMatches = titles[draft.title.trim().lowercase()].orEmpty()
    val location = remember(storedGame, peers, preview.folderUri, preview.runner, draft.folder,
        preview.androidEdition, draft.executable) { reviewGalLocation(draft, preview, storedGame, peers) }
    val editConflict = initiallyStored != stored || storedGame?.sameEditorFields(draft.original) == false
    val canSave = !busy && !editConflict && draft.title.isNotBlank() && location.pathIssue == null && location.conflict == null &&
        (selectedRunner != GalRunner.WINDOWS_JAPANESE || preview.localeLauncherUri != null || storedGame?.sameLaunchSettings(preview) == true) &&
        (stored || preview.folderUri != null || availableRunners.isNotEmpty() || preview.onlinePage != null)
    val urlsPending = coverUrl.isNotBlank() || artworkUrl.isNotBlank()
    fun leave(toOverview: Boolean) {
        if (busy) return
        if (deleteConfirmation) removal = null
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
        val reads = metadataCurrent() && galInForeground()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GalRecordPreview(draft.cover, "当前封面", Modifier.weight(.31f).height(112.dp), reads)
            GalRecordPreview(draft.artwork, "当前横版原画", Modifier.weight(.69f).height(112.dp), reads)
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
                if (ref.source in enabledSources) MotionTextButton(onClick = { openWebsite(ref.page, ref.source.title) }) {
                    Text("查看${ref.source.title}关联资料")
                }
                MotionTextButton(onClick = { onChange(draft.copy(game = draft.game.copy(catalogReference = null))) }) { Text("取消资料页关联") }
            }
            draft.bangumiId?.let { id ->
                if (GalSource.BANGUMI in enabledSources) MotionTextButton(onClick = { openWebsite("https://bgm.tv/subject/$id", "Bangumi") }) { Text("查看 Bangumi 条目") }
                MotionTextButton(onClick = { onChange(draft.copy(bangumiId = null)) }) { Text("解除 Bangumi 关联") }
            }
            draft.vndbId?.let { id ->
                if (GalSource.VNDB in enabledSources) MotionTextButton(onClick = { openWebsite("https://vndb.org/$id", "VNDB") }) { Text("查看 VNDB 条目") }
                MotionTextButton(onClick = { onChange(draft.copy(vndbId = null)) }) { Text("解除 VNDB 关联") }
            }
        }
        MangaFormField(draft.synopsis, { onChange(draft.copy(synopsis = it.take(6000))) },
            enabled = !busy, label = { Text("简介") }, maxLines = 4, modifier = Modifier.fillMaxWidth())
        CompositionLocalProvider(LocalGalWebsiteOpener provides openWebsite, LocalGalDetailReads provides reads) {
            GalMetadataPicker(draft, enabledSources, lookup, { !editConflict && metadataCurrent() }) { match, replace ->
                val reference = GalCatalogReference(match.source, match.pageUrl)
                // Preserve download sources. A conflicting metadata-only origin must not
                // continue to attach this edition to the old work after explicit relinking.
                val linked = if (replace && draft.game.onlineSource?.kind == GalSourceKind.METADATA)
                    draft.game.copy(onlineSource = match.source, onlinePage = match.pageUrl) else draft.game
                onChange(draft.copy(game = linked.copy(catalogReference = reference), title = draft.title.ifBlank { match.title }.take(200),
                    synopsis = if (GalMetadataField.SYNOPSIS in metadataLocks) draft.synopsis else draft.synopsis.ifBlank { match.synopsis }.take(6000),
                    cover = if (GalMetadataField.COVER in metadataLocks) draft.cover else draft.cover ?: match.cover,
                    artwork = if (GalMetadataField.ARTWORK in metadataLocks) draft.artwork else draft.artwork ?: match.artwork,
                    bangumiId = match.bangumiId ?: draft.bangumiId.takeUnless { replace },
                    vndbId = match.vndbId ?: draft.vndbId.takeUnless { replace },
                    aliases = normalizedGalAliases(draft.aliases + match.lookupNames()
                        .filterNot { it.equals(draft.title.trim(), ignoreCase = true) })))
            }
            GalPatchControls(draft.title, enabledSources, draft.vndbId, draft.aliases, draft.bangumiId,
                draft.game.catalogReference?.takeIf { it.source == GalSource.TWO_D_FAN }?.page
                    ?: draft.game.onlinePage.takeIf { draft.game.onlineSource == GalSource.TWO_D_FAN },
                draft.game.onlinePage.takeIf { draft.game.onlineSource == GalSource.KUNGAL })
        }

        if (storedGame != null) MotionTextButton(onClick = { removal = storedGame }, enabled = !busy && !editConflict) { Text("移除游戏记录") }
    }

    GalPanel(if (stored) "编辑作品" else "确认导入", { leave(toOverview = false) }, dismissEnabled = !busy,
        maximumWidth = if (deleteConfirmation) 500.dp else 960.dp,
        supportingContent = if (deleteConfirmation) null else ({ RecordDetails() }),
        footerInHeader = !deleteConfirmation,
        footer = {
            if (!deleteConfirmation) {
                MotionButton(onClick = {
                    val changed = withImageUrls()
                    if (changed == null) PlatformNotices.show("图片网址无效，请修正或取消换图。")
                    else if (storedGame != null && storedGame.needsSaveLinkDecision(preview)) linkReview = storedGame to changed
                    else onSave(changed, null)
                }, enabled = canSave) {
                    Text(when {
                        busy -> "处理中…"
                        location.moved -> "保存新位置"
                        stored -> "保存修改"
                        else -> "加入游戏库"
                    }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }) {
        if (deleteConfirmation) {
            val reviewed = removal ?: return@GalPanel
            val pending = reviewed.id in library.pendingHostWrites
            val unsaved = reviewed.id in library.failedPlaytimes
            val stale = editConflict || reviewed != storedGame
            Text("从游戏库移除《${reviewed.title}》？游玩记录和笔记将一并移除，游戏文件和存档会保留。")
            Text("累计游玩 ${galTrackedTime(reviewed.playtimeMillis)}", style = MaterialTheme.typography.bodyMedium)
            if (stale) Text("记录已有变化，请返回核对后重新确认。", color = MaterialTheme.colorScheme.error)
            if (pending) GalLastHostDetails(reviewed, library)
            if (unsaved) GalLastPlaySummary(reviewed, library, !busy)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton(onClick = { removal = null }, enabled = !busy) { Text("返回") }
                MotionButton(onClick = { onRemove(reviewed) }, enabled = !busy && !stale && !pending && !unsaved) { Text("移除记录") }
            }
            return@GalPanel
        }
        if (stored && draft.page == GalEditorPage.EDIT) MotionTextButton(onClick = { leave(toOverview = true) }, enabled = !busy) {
            Text("查看本机作品与存档")
        }
        MangaFormField(draft.title, { onChange(draft.copy(title = it.take(200))) },
            enabled = !busy, label = { Text("作品名") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        if (editConflict) Text("作品资料或启动设置已变化。请先复制需要保留的内容，再重新打开作品。", color = MaterialTheme.colorScheme.error)
        val canSwitchRecord = !stored && !busy && !urlsPending &&
            !draft.copy(executable = initial.executable.orEmpty()).hasChanges(initial) &&
            draft.folder != null && draft.game.onlineSource == null
        if (location.conflict != null) {
            val owner = location.conflict
            Text(if (owner.hidden) "这个入口已关联隐藏作品。请从游戏库管理原记录，或改选其他入口。"
                else if (owner.executable == null && preview.hasWindowsFolder) "《${owner.title}》尚未指定启动文件，请先为它选择入口。"
                else "此入口已关联《${owner.title}》。请编辑原记录，或改选其他入口。", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium)
            if (canSwitchRecord && !owner.hidden) MotionTextButton(onClick = { onUseExisting(owner, false) }) {
                Text("查看原作品与存档")
            }
        } else if (titleMatches.isNotEmpty()) {
            Text("库中已有 ${titleMatches.size} 条同名记录。本次将单独建档。", style = MaterialTheme.typography.bodySmall)
            val unbound = titleMatches.singleOrNull()?.takeIf { it.folderUri == null && it.androidPackageName == null &&
                it.pspDocumentUri == null && it.steamId == null }
            if (unbound != null && canSwitchRecord) MotionTextButton(onClick = { onUseExisting(unbound, true) }) {
                Text("改为关联已有记录" + (unbound.onlineSource?.title?.let { " · $it" } ?: ""))
            }
        }

        if (device == GalDownloadPlatform.ANDROID && (draft.game.androidPackageName != null || draft.game.pspDocumentUri != null)) {
            Text(draft.game.androidPackageName ?: "本机 PSP 文件", style = MaterialTheme.typography.bodySmall)
        } else if (draft.steamOnly && draft.game.folderUri == null) {
            MotionTextButton(onClick = onFolder, enabled = !busy) { Text("绑定本地游戏目录") }
        } else GalLocationFields(draft, preview, location, busy, onFolder, onInspect, onChange)

        if (device == GalDownloadPlatform.ANDROID) {
            GalCompatibilityInfo(preview)
            if (storedGame != null) GalLastHostDetails(storedGame, library)
        }
        if (availableRunners.isNotEmpty()) {
            Text("启动方式", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            val unavailable = draft.runner != GalRunner.AUTO && draft.runner !in availableRunners
            if (unavailable) Text("原运行方式已不可用，请重新选择。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
            if (!unavailable && availableRunners.size == 1 && selectedRunner != GalRunner.AUTO) Text(selectedRunner.displayTitle())
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (draft.runner != GalRunner.AUTO && availableRunners.any { it.inKayo })
                    MotionTextButton(onClick = { onChange(draft.copy(runner = GalRunner.AUTO)) }) { Text("恢复自动选择") }
                if (selectedRunner == GalRunner.AUTO) Text("选择外部运行器后保存即可启用。", style = MaterialTheme.typography.bodySmall)
                availableRunners.forEach { runner ->
                    ManagementResultFilter(runner.displayTitle(), !unavailable && selectedRunner == runner, !busy) {
                        if (unavailable || selectedRunner != runner) onChange(draft.copy(runner = runner))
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
    linkReview?.let { (before, changed) ->
        GalSaveLinkPanel(before, preview, launching = false, onCancel = { linkReview = null }, onDecide = { decision ->
            if (canSave && linkReview?.second === changed && storedGame?.sameSaveLink(before) == true) onSave(changed, decision)
            else PlatformNotices.show("入口或存档设置已变化，请重新核对。")
            linkReview = null
        })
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
internal fun GalLastHostDetails(game: GalGame, library: GalGameLibrary) {
    if (platformKind != PlatformKind.ANDROID) return
    val context = LocalMangaContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val scope = rememberCoroutineScope()
    val id = game.id
    val pending = id in library.pendingHostWrites
    var receipt by remember(context, id) { mutableStateOf<GalHostReceipt?>(null) }
    var unreadable by remember(context, id) { mutableStateOf(false) }
    var retrying by remember(context, id) { mutableStateOf(false) }
    var refresh by remember(context, id) { mutableStateOf(0) }
    var resolved by remember(context, id) { mutableStateOf(false) }
    LaunchedEffect(context, id, lifecycle, refresh) {
        if (lifecycle == Lifecycle.State.RESUMED) {
            galHostFinishes.onSubscription { emit(id) }.collect { finished ->
                if (finished != id) return@collect
                try {
                    receipt = galReceiptForGame(context, id, reportUnreadable = true)
                    unreadable = false
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    unreadable = true
                }
                resolved = true
            }
        }
    }
    if (unreadable || pending) {
        Text(if (unreadable) "暂时无法读取最近的游玩记录。" else "部分游玩时长尚未写入游戏库，原记录已保留。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        MotionTextButton(enabled = !retrying && lifecycle == Lifecycle.State.RESUMED, onClick = {
            if (!retrying) {
                retrying = true
                scope.launch {
                    try {
                        if (!library.syncHostHistory(id)) PlatformNotices.show("仍有记录无法读取，已保留以便稍后再试。")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        PlatformNotices.show("游玩记录尚未写入，请检查可用空间。")
                    } finally {
                        retrying = false
                        refresh++
                    }
                }
            }
        }) { Text(if (retrying) "正在核对…" else "重试同步游玩记录") }
    }
    if (unreadable || !resolved) return
    val sample = receipt
    val last = remember(game, sample) { sample?.takeIf(game::matchesHostEntry) }
    val route = game.requestedRunner
    val recent = sample?.closedAt ?: sample?.firstFrameAt ?: 0L
    if (route != null && !route.inKayo && game.lastRequestAt >= recent) {
        Text(if (game.requestRetired) "历史启动请求 · ${route.title}，无法确认当前入口的游玩和存档。"
            else "上次已请求 ${route.title} 打开，游玩和存档由外部应用管理。", style = MaterialTheme.typography.bodySmall)
    } else if (route?.inKayo == true && route == resolveGalRunner(game) && game.lastRequestAt > recent &&
        (last == null || last.closedAt != null || last.interrupted)) {
        Text("已请求启动 ${route.title}，尚未收到本次游戏画面。", style = MaterialTheme.typography.bodySmall)
    }
    if (sample != null && last == null) Text("历史会话与当前入口或版本无法核对，未展示旧存档结果。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (last != null) {
        val name = GalRunner.entries.firstOrNull { it.name == last.core }?.title ?: last.core
        val whenPlayed = last.firstFrameAt?.let { formatInstantMillis(it, "M/d HH:mm") }
        val duration = galTrackedTime(last.activeMillis)
        val status = when {
            last.firstFrameAt == null -> "尚未收到游戏画面，未计时"
            last.interrupted -> "中断前已记录前台游玩 $duration"
            last.closedAt == null -> "游戏尚未退出 · 前台 $duration"
            else -> "本次前台游玩 $duration"
        }
        Text(listOfNotNull("最近的内置游戏会话", whenPlayed, name).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(status, style = MaterialTheme.typography.bodySmall)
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
