package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import dev.mangaflow.ui.MangaSnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.*
import dev.mangaflow.anime.cloud.IndexState
import dev.mangaflow.anime.downloads.AnimeDownloadStatus
import dev.mangaflow.anime.downloads.represents
import dev.mangaflow.anime.player.AnimePlayerPhase
import dev.mangaflow.data.SearchTarget
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.LocalWindowFullscreen
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.ui.*
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private data class AnimeRoute(
    val key: String,
    val depth: Int,
    val detailState: AnimeScreenState? = null,
    val relatedDepth: Int = 0,
)
private data class AnimeDetailVisit(
    val detail: AnimeDetail, val related: AnimeRelatedState,
    val candidates: List<AnimeSourceTitle>, val scores: List<AnimeSourceScore>,
    val tagQuery: AnimeDiscoveryQuery? = null,
)
private class AnimeAgendaVisit(val visit: Pair<Long, Long>, val target: AnimeAgendaTarget)
private class AnimeReviewVisit(val visit: Pair<Long, Long>, val review: AnimeTrackingReview)
private data class AnimeDetailSearchOrigin(
    val subjectId: String, val query: String, val tagMode: Boolean, val tagDraft: String,
    val choosingTags: Boolean, val candidate: AnimeSourceTitle?, val tagQuery: AnimeDiscoveryQuery?,
)
private data class AnimeSourceAssociation(val title: AnimeSourceTitle, val subjectId: String)
private data class AnimeSearchOpening(val group: AnimeSearchGroup, val version: AnimeSourceTitle?)

private data class AnimeVersionChoice(
    val group: AnimeSearchGroup, val query: String, val catalogProvider: AnimeDiscoveryProvider, val indexOnly: Boolean,
)

private fun AnimeUnifiedSearchState.versionChoice(group: AnimeSearchGroup) =
    AnimeVersionChoice(group, query, catalogProvider, indexOnly)

/** Display enrichment is harmless; work/edition evidence and native ownership must stay exact. */
private fun AnimeSourceTitle.sameSearchReference(other: AnimeSourceTitle): Boolean =
    sourceId == other.sourceId && id == other.id && url == other.url && sourceRevision == other.sourceRevision &&
        title == other.title && year == other.year && episodeCount == other.episodeCount && externalIds == other.externalIds

private fun AnimeUnifiedSearchState.currentReferences(group: AnimeSearchGroup): List<AnimeSourceTitle> {
    val live = sources.associateBy { it.providerId }
    // Source rows can already contain new artwork or a rating while the background group still holds the displayed row.
    return group.sources.mapNotNull { shown -> live[shown.sourceId]?.items?.singleOrNull { it.sameSearchReference(shown) } }
}

private fun AnimeUnifiedSearchState.currentReferences(choice: AnimeVersionChoice): List<AnimeSourceTitle> {
    if (query != choice.query || catalogProvider != choice.catalogProvider || indexOnly != choice.indexOnly)
        return emptyList()
    val original = currentReferences(choice.group)
    if ((platformKind != PlatformKind.ANDROID && !windowsPlatform) || original.isEmpty()) return original

    // A preserved card key can belong to just one half of a split. Require all surviving native anchors.
    val subjectId = choice.group.subject?.id
    val successor = groups.singleOrNull { candidate ->
        (subjectId == null || candidate.subject?.id == subjectId) &&
            original.all { anchor -> candidate.sources.any { it.sameSearchReference(anchor) } }
    } ?: return original
    val added = currentReferences(successor).filterNot { live -> original.any { it.sameSearchReference(live) } }
    return original + added
}

private class AnimeResultVisit(val selection: AnimeVersionChoice, val keyboard: Boolean, val rowOffset: Int?) {
    fun owns(search: AnimeUnifiedSearchState) = search.query == selection.query &&
        search.indexOnly == selection.indexOnly && search.catalogProvider == selection.catalogProvider

    fun groupIn(search: AnimeUnifiedSearchState): AnimeSearchGroup? {
        val group = selection.group
        group.subject?.let { subject -> return search.groups.singleOrNull { it.subject?.id == subject.id } }
        // Group keys can move or split while the detail is open. Require one surviving identity.
        val references = search.currentReferences(group)
        if (references.isEmpty()) return null
        return search.groups.singleOrNull { candidate ->
            references.all { saved -> candidate.sources.any { it.sameSearchReference(saved) } }
        }
    }
}

@Composable
private fun animeResultReturnFocus(visit: AnimeResultVisit?, search: AnimeUnifiedSearchState,
    scroll: LazyListState, twoColumns: Boolean, headings: Int, onHandled: (AnimeResultVisit) -> Unit,
): Pair<String, FocusRequester>? {
    if (visit == null || !visit.owns(search)) return null
    val group = remember(visit, search.groups, search.sources) { visit.groupIn(search) }
    val index = remember(group?.key, search.groups) {
        if (group == null) -1 else search.groups.indexOfFirst { it.key == group.key }
    }
    val columns = if (twoColumns) 2 else 1
    val row = if (index < 0) -1 else index / columns
    val rowKey = search.groups.getOrNull(row * columns)?.key
    val pending = search.grouping || search.searchLoadingFirst || search.sources.any { it.queued }
    val focus = remember(visit) { FocusRequester() }
    val keyboard = rememberKeyboardNavigation()
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val minimum = with(LocalDensity.current) { 48.dp.roundToPx() }
    LaunchedEffect(visit, windowFocused, group?.key, rowKey, row, headings, pending, minimum) {
        if (!windowFocused) return@LaunchedEffect
        if (group == null || rowKey == null) {
            // A slow native source may add the row later. A deliberate scroll takes priority.
            if (pending) snapshotFlow { scroll.isScrollInProgress }.first { it }
            onHandled(visit)
            return@LaunchedEffect
        }
        withFrameNanos { }
        if (!scroll.isScrollInProgress) {
            // A paired row owns its left key, while the exact card owns keyboard focus.
            fun visible(): Boolean {
                val layout = scroll.layoutInfo
                val item = layout.visibleItemsInfo.firstOrNull { it.key == rowKey } ?: return false
                val end = minOf(item.offset + item.size, layout.viewportEndOffset)
                return end - maxOf(item.offset, 0) >= minOf(minimum, item.size)
            }
            if (!visible()) {
                val maxOffset = (scroll.layoutInfo.viewportEndOffset - minimum).coerceAtLeast(0)
                scroll.scrollToItem(headings + row, -(visit.rowOffset ?: 0).coerceIn(0, maxOffset))
                withFrameNanos { }
            }
            if (visit.keyboard && keyboard() && !scroll.isScrollInProgress && visible())
                runCatching { focus.requestFocus() }
        }
        onHandled(visit)
    }
    return group?.key?.takeIf { visit.keyboard }?.let { it to focus }
}

internal enum class AnimeWorkspaceDestination(val label: String, val icon: ImageVector) {
    HOME("发现", Icons.Outlined.Explore), LIBRARY("追番", Icons.Outlined.Bookmarks),
    HISTORY("观看历史", Icons.Outlined.History), RANKING("榜单", Icons.Outlined.Leaderboard),
    SEASON("新番", Icons.Outlined.NewReleases), CALENDAR("放送", Icons.Outlined.CalendarMonth),
    GENRES("标签", Icons.AutoMirrored.Outlined.Label), DIRECTORY("片源目录", Icons.Outlined.Public),
    DOWNLOADS("离线下载", Icons.Outlined.DownloadForOffline), TRACKING("追番账号", Icons.Outlined.AccountCircle),
    SOURCES("管理片源", Icons.Outlined.Tune),
}
private val animePrimaryDestinations = listOf(
    AnimeWorkspaceDestination.HOME, AnimeWorkspaceDestination.CALENDAR, AnimeWorkspaceDestination.RANKING,
)
private val animePrimaryLabels = animePrimaryDestinations.map { it.label }

private enum class AnimeWorkspacePage(val discovery: AnimeDiscoveryTab? = null) {
    HOME(AnimeDiscoveryTab.HOME), SEASON(AnimeDiscoveryTab.SEASON),
    CALENDAR(AnimeDiscoveryTab.CALENDAR), RANKING(AnimeDiscoveryTab.RANKING),
    LIBRARY,
}
private enum class AnimeWorkspacePane { DISCOVERY, DIRECTORY, LIBRARY }
private fun AnimeDiscoveryTab.isBroadcastTab(): Boolean =
    this == AnimeDiscoveryTab.CALENDAR || this == AnimeDiscoveryTab.SEASON

private sealed interface AnimeRecentChoice {
    data class Resume(val subjectId: String, val progress: AnimeWatchProgress, val restoreEpoch: Long,
        val downloadGeneration: String?) : AnimeRecentChoice
    data object FullHistory : AnimeRecentChoice
}

/** The live player may checkpoint during the closing animation. Keep the selected edition. */
private fun AnimeWatchProgress.sameHomeEdition(subjectId: String, shown: AnimeWatchProgress): Boolean =
    belongsToWatchHistory(subjectId) && shown.belongsToWatchHistory(subjectId) &&
        episodeId == shown.episodeId && sourceId == shown.sourceId && assetId == shown.assetId &&
        localDownloadId == shown.localDownloadId && resumeLineKey == shown.resumeLineKey &&
        completed == shown.completed && updatedAt >= shown.updatedAt

/** The root owns one controller/player. Pane identity never follows the player's ticking position. */
@Composable
internal fun AnimeWorkspace(
    controller: AnimeController,
    backdrop: HazeState,
    navigation: @Composable () -> Unit,
    navigationVisible: Boolean = true,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    searchRequest: Int = 0,
    backRequest: Int = 0,
    browseRequest: Int = 0,
    onBrowseRequestConsumed: () -> Unit = {},
    onPlaybackVisibility: (Boolean) -> Unit = {},
    requestedDestination: AnimeWorkspaceDestination = AnimeWorkspaceDestination.HOME,
    navigationRequest: Int = 0,
    onDestinationChange: (AnimeWorkspaceDestination) -> Unit = {},
    onOpenMangaDownloads: () -> Unit = {},
    onNestedBackChange: (Boolean) -> Unit = {},
    homeResumeId: String? = null,
    onHomeResumeConsumed: () -> Unit = {},
    onFullscreenOrientationChange: (Boolean) -> Unit = {},
    onNestedContentChange: (Boolean) -> Unit = {},
    resumeFromHome: Boolean = true,
    homeOnlineSubject: AnimeSubject? = null,
    homeResumeProgress: AnimeWatchProgress? = null,
    homeContinuationId: String? = null,
    onHomeOpenRejected: () -> Unit = {},
    returningToWorks: Boolean = false,
    homeAgendaEvent: AgendaEvent? = null,
) {
    val catalogueOwner = remember(controller) { Any() }
    DisposableEffect(controller, active) {
        if (active) controller.observeCatalogue(catalogueOwner, true)
        onDispose { if (active) controller.observeCatalogue(catalogueOwner, false) }
    }
    // A drawer or predictive back gesture still shows the underlying artwork.
    val lifecycle = LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val started by remember(lifecycle) { derivedStateOf { lifecycle.value.isAtLeast(Lifecycle.State.STARTED) } }
    // Only a submitted public title or a work lookup requests the document. The
    // host survives search -> detail -> playback without starting a WebView at home.
    if (started) controller.cloud?.index?.documents?.let { BuiltInResourceCatalog(it) }
    CompositionLocalProvider(LocalAnimeWindowStarted provides started) {
        AnimeRatingHost(controller, backdrop, active,
            listOf(navigationRequest, searchRequest, backRequest, requestedDestination)) {
            AnimeWorkspaceContent(controller, backdrop, navigation, navigationVisible, modifier, active,
                searchRequest, backRequest, browseRequest, onBrowseRequestConsumed, onPlaybackVisibility,
                requestedDestination, navigationRequest, onDestinationChange, onOpenMangaDownloads, onNestedBackChange,
                homeResumeId, onHomeResumeConsumed, onFullscreenOrientationChange, onNestedContentChange,
                resumeFromHome, homeOnlineSubject, homeResumeProgress, homeContinuationId, onHomeOpenRejected, returningToWorks,
                homeAgendaEvent)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimeWorkspaceContent(
    controller: AnimeController,
    backdrop: HazeState,
    navigation: @Composable () -> Unit,
    navigationVisible: Boolean = true,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    searchRequest: Int = 0,
    backRequest: Int = 0,
    browseRequest: Int = 0,
    onBrowseRequestConsumed: () -> Unit = {},
    onPlaybackVisibility: (Boolean) -> Unit = {},
    requestedDestination: AnimeWorkspaceDestination = AnimeWorkspaceDestination.HOME,
    navigationRequest: Int = 0,
    onDestinationChange: (AnimeWorkspaceDestination) -> Unit = {},
    onOpenMangaDownloads: () -> Unit = {},
    onNestedBackChange: (Boolean) -> Unit = {},
    homeResumeId: String? = null,
    onHomeResumeConsumed: () -> Unit = {},
    onFullscreenOrientationChange: (Boolean) -> Unit = {},
    onNestedContentChange: (Boolean) -> Unit = {},
    resumeFromHome: Boolean = true,
    homeOnlineSubject: AnimeSubject? = null,
    homeResumeProgress: AnimeWatchProgress? = null,
    homeContinuationId: String? = null,
    onHomeOpenRejected: () -> Unit = {},
    returningToWorks: Boolean = false,
    homeAgendaEvent: AgendaEvent? = null,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val desktopSectionNavigation = platformKind == PlatformKind.DESKTOP && !navigationVisible
    val playbackPhase by controller.playbackPhase.collectAsStateWithLifecycle()
    val playbackPresentation by controller.playbackPresentation.collectAsStateWithLifecycle()
    val restoringPlayback by controller.restorePlaybackView.collectAsStateWithLifecycle()
    val compactPlayback = playbackPresentation != AnimePlaybackPresentation.FULL
    var browseWithMini by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(compactPlayback) { if (!compactPlayback) browseWithMini = false }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var directoryOpen by rememberSaveable { mutableStateOf(false) }
    // Paging and category metadata belong to the directory body. Only a change of
    // the selected work affects workspace navigation and its shared title bar.
    val directoryTitle = if (directoryOpen) {
        val snapshot = controller.sourceBrowse.state.collectAsStateWithLifecycle()
        remember(snapshot) { derivedStateOf(structuralEqualityPolicy()) { snapshot.value.selectedTitle } }.value
    } else null
    var lastBroadcastTab by rememberSaveable { mutableStateOf(AnimeDiscoveryTab.CALENDAR.name) }
    var consumedNavigationRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(active, restoringPlayback, navigationRequest) {
        if (active && restoringPlayback) {
            consumedNavigationRequest = navigationRequest
            controller.restoreFullPlayback()
        }
    }
    var handledHomeResumeRequest by rememberSaveable { mutableIntStateOf(0) }
    val page = if (tab == 1) AnimeWorkspacePage.LIBRARY else
        AnimeWorkspacePage.entries.firstOrNull { it.discovery == state.discoveryTab } ?: AnimeWorkspacePage.HOME
    val pane = when {
        directoryOpen -> AnimeWorkspacePane.DIRECTORY
        tab == 1 -> AnimeWorkspacePane.LIBRARY
        else -> AnimeWorkspacePane.DISCOVERY
    }
    val discoveryScrolls = remember(controller, state.libraryRestoreEpoch) {
        AnimeDiscoveryScrolls(controller.catalogueMemory)
    }
    DisposableEffect(discoveryScrolls) { onDispose { discoveryScrolls.retainPositions() } }
    // The preference belongs to this visit. Re-reading it during a detail return would
    // first mount the public grid before restoring the selected recommendations.
    val picksEnabled = rememberPersonalPicksEnabled(TodayKind.ANIME)
    val watchingShelf = pane == AnimeWorkspacePane.DISCOVERY && page == AnimeWorkspacePage.HOME &&
        discoveryScrolls.watchingEpoch == state.libraryRestoreEpoch
    LaunchedEffect(active, pane, page, state.libraryRestoreEpoch, picksEnabled) {
        if (!active || pane != AnimeWorkspacePane.DISCOVERY || page != AnimeWorkspacePage.HOME ||
            discoveryScrolls.watchingEpoch != state.libraryRestoreEpoch ||
            !picksEnabled && discoveryScrolls.picks != null) discoveryScrolls.watchingEpoch = null
    }
    val libraryScroll = key(state.libraryRestoreEpoch) { rememberLazyGridState() }
    val historyScroll = key(state.libraryRestoreEpoch) { rememberLazyGridState() }
    val libraryViewState = rememberAnimeLibraryViewState(state.libraryRestoreEpoch)
    val baseDestination = when {
        directoryOpen -> AnimeWorkspaceDestination.DIRECTORY
        tab == 1 -> if (libraryViewState.filter == 2) AnimeWorkspaceDestination.HISTORY else AnimeWorkspaceDestination.LIBRARY
        else -> when (page) {
            AnimeWorkspacePage.HOME -> AnimeWorkspaceDestination.HOME
            AnimeWorkspacePage.SEASON, AnimeWorkspacePage.CALENDAR -> AnimeWorkspaceDestination.CALENDAR
            AnimeWorkspacePage.RANKING -> AnimeWorkspaceDestination.RANKING
            AnimeWorkspacePage.LIBRARY -> AnimeWorkspaceDestination.LIBRARY
        }
    }
    val directoryDetailOpen = directoryTitle != null
    val detailState = rememberSaveableStateHolder()
    val detailHistory = remember(controller, state.libraryRestoreEpoch) { mutableStateListOf<AnimeDetailVisit>() }
    val recentDetailIds = rememberSaveable { arrayListOf<String>() }
    LaunchedEffect(state.detail?.subject?.id, detailHistory.size) {
        val currentId = state.detail?.subject?.id
        if (currentId != null) {
            recentDetailIds.remove(currentId)
            recentDetailIds.add(currentId)
        }
        // Navigating through related works must preserve every reachable parent.
        while (recentDetailIds.size > 8) {
            val old = recentDetailIds.firstOrNull { id ->
                id != currentId && detailHistory.none { it.detail.subject.id == id }
            } ?: break
            recentDetailIds.remove(old)
            detailState.removeState("detail:$old")
        }
    }
    val keyboardInput = rememberKeyboardNavigation()
    var returnToSearch by rememberSaveable { mutableStateOf(false) }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var searchPresent by remember { mutableStateOf(false) }
    var tagSearchMode by rememberSaveable { mutableStateOf(false) }
    val savedSearch = remember(controller) {
        controller.searchReturn?.takeIf { (returnToSearch || searchExpanded) && it.visit == controller.relatedSourceVisit }
    }
    val titleResults = rememberLazyListState()
    val referenceResults = rememberLazyListState()
    val resultColumns = remember(controller) { mutableIntStateOf(1) }
    var browseCandidate by remember(controller) { mutableStateOf(savedSearch?.reference) }
    fun currentSearch() = controller.searchStateFor(browseCandidate != null).value
    val searchFlow = controller.searchStateFor(browseCandidate != null)
    val showingCatalogue = active && (searchExpanded || searchPresent) && (!tagSearchMode || browseCandidate != null)
    val search = if (showingCatalogue) key(searchFlow) { searchFlow.collectAsStateWithLifecycle() }.value
        else searchFlow.value
    var titleDraft by rememberSaveable {
        mutableStateOf(controller.searchState.value.takeUnless { it.indexOnly }?.query.orEmpty())
    }
    var referenceDraft by remember(controller) { mutableStateOf(savedSearch?.referenceDraft.orEmpty()) }
    var resultVisit by remember(controller) {
        val restored = savedSearch?.takeIf { it.query == currentSearch().query }
        mutableStateOf(restored?.group?.let {
            AnimeResultVisit(currentSearch().versionChoice(it), restored.keyboard, restored.rowOffset)
        })
    }
    fun currentQuery(): String = if (browseCandidate == null) titleDraft else referenceDraft
    fun updateDraft(text: String) {
        if (browseCandidate == null) titleDraft = text else referenceDraft = text
    }
    var tagDraft by rememberSaveable { mutableStateOf("") }
    var tagChoicesOpen by rememberSaveable { mutableStateOf(false) }
    var consumedSearchRequest by rememberSaveable { mutableIntStateOf(0) }
    var consumedBackRequest by rememberSaveable { mutableIntStateOf(0) }
    DisposableEffect(controller) {
        controller.searchReturn = null
        onDispose {
            val live = currentSearch()
            val visit = resultVisit?.takeIf { it.owns(live) }
            controller.searchReturn = if (!searchExpanded && !returnToSearch || tagSearchMode && browseCandidate == null) null
            else {
                // A delayed exact hit may have moved the visible work while a different section was open.
                val scroll = if (browseCandidate == null) titleResults else referenceResults
                val first = scroll.layoutInfo.visibleItemsInfo.firstOrNull()
                val anchor = visit?.selection?.group ?: live.groups.firstOrNull {
                    it.key == first?.key && live.query == currentQuery().trim()
                }
                AnimeSearchReturn(controller.relatedSourceVisit, browseCandidate,
                    if (browseCandidate == null) "" else referenceDraft, live.query, anchor, visit?.keyboard == true,
                    if (visit != null) visit.rowOffset else first?.offset)
            }
        }
    }
    // Retain the last display while the panel closes, but cancel the subscription immediately.
    // A refresh belongs to one live query and service revision, never the next opening.
    val shareIndex = if (showingCatalogue && !search.indexOnly &&
        search.catalogProvider == AnimeDiscoveryProvider.DOUBAN && search.query.isNotBlank()) controller.cloud?.index else null
    val submittedTitle = search.query
    val serviceRevision = shareIndex?.changes?.collectAsStateWithLifecycle()?.value
    val watchingShares = active && LocalAnimeWindowStarted.current && searchExpanded && browseCandidate == null && !tagSearchMode &&
        shareIndex != null && search.query == titleDraft.trim()
    var publicShares by remember(shareIndex, serviceRevision, search.query) {
        mutableStateOf(IndexState(busy = shareIndex != null))
    }
    var shareRefresh by remember(shareIndex, serviceRevision, search.query, watchingShares) { mutableIntStateOf(0) }
    LaunchedEffect(shareIndex, submittedTitle, serviceRevision, watchingShares, shareRefresh) {
        if (!watchingShares || shareIndex == null || shareIndex.changes.value != serviceRevision) return@LaunchedEffect
        val aliases = controller.searchState.map { current ->
            if (current.query == submittedTitle && !current.indexOnly && current.catalogProvider == AnimeDiscoveryProvider.DOUBAN)
                current.index.searchTerms else emptyList()
        }
        shareIndex.watchQuery(submittedTitle, shareRefresh > 0, aliases).collect { value ->
            if (shareIndex.changes.value == serviceRevision) publicShares = value
        }
    }
    var followSearchStart by rememberSaveable { mutableStateOf(true) }
    var focusSearchInput by rememberSaveable { mutableStateOf(true) }
    var searchForeground by remember { mutableStateOf<State<Float>?>(null) }
    val resultsReady by remember { derivedStateOf { searchExpanded && (searchForeground?.value ?: 0f) > .98f } }
    var sourcesVisible by remember { mutableStateOf(false) }
    var sourcesStartWithCloud by remember { mutableStateOf(false) }
    var sourcesOverVideo by remember { mutableStateOf(false) }
    var sourceManagerVisible by remember { mutableStateOf(false) }
    var downloadsVisible by remember { mutableStateOf(false) }
    var storageVisible by remember { mutableStateOf(false) }
    var storagePresent by remember { mutableStateOf(false) }
    var storageModelsVisible by remember { mutableStateOf(false) }
    var storageDestination by remember { mutableStateOf<String?>(null) }
    var detailSearchOrigin by remember(controller) { mutableStateOf<AnimeDetailSearchOrigin?>(null) }
    var pendingSearchRestore by remember(controller) { mutableStateOf<AnimeDetailSearchOrigin?>(null) }
    val retainingReference = browseCandidate != null || detailSearchOrigin?.candidate != null ||
        pendingSearchRestore?.candidate != null
    LaunchedEffect(controller, retainingReference) {
        if (!retainingReference && browseCandidate == null) controller.releaseReferenceSearch()
    }
    val tagSearch = tagSearchMode && browseCandidate == null
    val choosingTags = tagChoicesOpen || tagDraft.isNotBlank()
    var searchVersionChoice by remember { mutableStateOf<AnimeVersionChoice?>(null) }
    var searchProgressVisible by remember(active, searchExpanded, search.query, search.indexOnly, search.catalogProvider) {
        mutableStateOf(false)
    }
    var pendingAssociation by remember { mutableStateOf<AnimeSourceAssociation?>(null) }
    var sourceEpisode by remember { mutableStateOf<AnimeEpisode?>(null) }
    var downloadSources by remember { mutableStateOf<AnimeDownloadSelection.Sources?>(null) }
    var trackingVisible by remember { mutableStateOf(false) }
    var reviewsVisible by remember { mutableStateOf(false) }
    var recentWatchingOpen by remember { mutableStateOf(false) }
    var homeHistoryId by remember(controller, state.libraryRestoreEpoch) { mutableStateOf<String?>(null) }
    var pendingRecentChoice by remember { mutableStateOf<AnimeRecentChoice?>(null) }
    var actionSubject by remember { mutableStateOf<AnimeSubject?>(null) }
    var pendingWorkAction by remember { mutableStateOf<AnimeWorkAction?>(null) }
    val ratingUi = LocalAnimeRatings.current
    val snackbar = remember { SnackbarHostState() }
    var openingSubject by remember { mutableStateOf<AnimeSubject?>(null) }
    var openingReference by remember { mutableStateOf<AnimeSourceTitle?>(null) }
    var openingSearch by remember { mutableStateOf<AnimeSearchOpening?>(null) }
    val windowFullscreen = LocalWindowFullscreen.current
    var layoutFullscreen by rememberSaveable { mutableStateOf(false) }
    val playerFullscreen = windowFullscreen?.active ?: layoutFullscreen
    fun setPlayerFullscreen(enabled: Boolean) {
        if (windowFullscreen != null) windowFullscreen.setActive(enabled)
        else layoutFullscreen = enabled
    }
    var recheckRequest by remember(controller) { mutableStateOf<AnimeReviewVisit?>(null) }
    val playing = !compactPlayback && (state.playbackTarget != null || state.resolving ||
        playbackPhase != AnimePlayerPhase.IDLE && playbackPhase != AnimePlayerPhase.RELEASED)
    // Entering the player can unmount the search shell before its animation reports a final frame.
    LaunchedEffect(playing, state.detail?.isLocalVideo) {
        if (playing) {
            searchPresent = false
            searchForeground = null
            // A local queue has no detail destination. Retire hidden search and source
            // navigation only after the exact video is opened, never on a failed probe.
            if (state.detail?.isLocalVideo == true) {
                searchExpanded = false
                focusSearchInput = false
                detailSearchOrigin = null
                pendingSearchRestore = null
                returnToSearch = false
                detailHistory.clear()
                pendingAssociation = null
                browseCandidate = null
                openingSubject = null
                openingReference = null
                openingSearch = null
            }
        }
    }
    val browseVisitState = remember(controller) { mutableStateOf<AnimePlayerBrowseVisit?>(null) }
    val browseRequestState = remember(controller) { mutableIntStateOf(0) }
    var playbackBrowseVisit by browseVisitState
    var playbackBrowseRequest by browseRequestState
    val playbackSubjectId = state.detail?.subject?.id
    val browseVisit = playbackBrowseVisit?.takeIf { active && playing && it.subjectId == playbackSubjectId }
    fun closePlaybackBrowse(visit: AnimePlayerBrowseVisit) {
        if (playbackBrowseVisit === visit) {
            playbackBrowseVisit = null
            playbackBrowseRequest = 0
        }
    }
    PlaybackBrowseVisitEffect(active, playing, playbackSubjectId, browseVisit, browseVisitState, browseRequestState)
    val route = when {
        playing -> AnimeRoute("player", 2, relatedDepth = detailHistory.size)
        !(compactPlayback && browseWithMini) && state.detail?.isLocalVideo != true &&
            (state.detail != null || state.detailLoading || state.detailError != null) ->
            AnimeRoute("detail:" + (state.detail?.subject?.id ?: openingSubject?.id.orEmpty()), 1, state, detailHistory.size)
        else -> AnimeRoute("home", 0)
    }
    val searchingDetail = route.depth == 1 && detailSearchOrigin?.subjectId == state.detail?.subject?.id &&
        detailSearchOrigin != null
    val searchRouteActive = route.depth == 0 || searchingDetail
    val homeHistory = homeHistoryId?.takeIf { active && route.depth == 0 &&
        baseDestination == AnimeWorkspaceDestination.HOME && !state.libraryReadUnavailable }?.let { id ->
        state.library.firstOrNull { it.subject.id == id && it.resume?.belongsToWatchHistory(id) == true }
    }
    LaunchedEffect(homeHistoryId, homeHistory == null) {
        if (homeHistory == null) homeHistoryId = null
    }
    val overlayVisible = downloadsVisible || sourcesVisible || sourceManagerVisible || trackingVisible || reviewsVisible ||
        homeHistory != null || storagePresent || storageModelsVisible || ratingUi.obscured || recentWatchingOpen ||
        actionSubject != null || searchVersionChoice != null || searchProgressVisible || state.pendingPlayback != null
    val displayedDestination = when {
        sourceManagerVisible -> AnimeWorkspaceDestination.SOURCES
        downloadsVisible -> AnimeWorkspaceDestination.DOWNLOADS
        trackingVisible -> AnimeWorkspaceDestination.TRACKING
        else -> baseDestination
    }
    val currentDestinationChange by rememberUpdatedState(onDestinationChange)
    val nestedBackChange by rememberUpdatedState(onNestedBackChange)
    val nestedContentChange by rememberUpdatedState(onNestedContentChange)
    // A root search owns Back, but its anchor lives below the desktop navigation.
    // Keep that row mounted from the first open frame until the last exit frame.
    val searchMounted = searchExpanded || searchPresent
    val nestedRoute = route.depth > 0 || directoryDetailOpen
    val findingInLibrary = pane == AnimeWorkspacePane.LIBRARY && libraryViewState.searchQuery != null
    val nestedBack = active && (nestedRoute || overlayVisible || searchMounted || findingInLibrary || watchingShelf)
    // Dialogs and search own Back, but none of them replaces the root route.
    // Removing the navigation row during a dialog-to-search handoff moves the entire content area.
    val nestedContent = active && nestedRoute
    LaunchedEffect(nestedBack) { nestedBackChange(nestedBack) }
    LaunchedEffect(nestedContent) { nestedContentChange(nestedContent) }
    DisposableEffect(controller) {
        onDispose {
            nestedBackChange(false)
            nestedContentChange(false)
        }
    }
    LaunchedEffect(active, displayedDestination, navigationRequest, consumedNavigationRequest) {
        if (active && navigationRequest == consumedNavigationRequest) currentDestinationChange(displayedDestination)
    }
    val rootActive = active && route.depth == 0 && !searchMounted && !overlayVisible
    LaunchedEffect(active, route.key, page, directoryOpen, state.libraryRestoreEpoch) {
        searchVersionChoice = null
        searchProgressVisible = false
        recentWatchingOpen = false
        homeHistoryId = null
        pendingRecentChoice = null
        actionSubject = null
        pendingWorkAction = null
        if (!active) { storageVisible = false; storageModelsVisible = false; storageDestination = null }
    }
    LaunchedEffect(active, state.notice) {
        val message = state.notice
        if (!active || message == null) {
            snackbar.currentSnackbarData?.dismiss()
            return@LaunchedEffect
        }
        snackbar.showSnackbar(message, withDismissAction = true, duration = SnackbarDuration.Short)
        if (controller.state.value.notice == message) controller.dismissNotice()
    }
    val currentPlaybackVisibility by rememberUpdatedState(onPlaybackVisibility)
    LaunchedEffect(playing) { currentPlaybackVisibility(playing) }
    DisposableEffect(controller) {
        onDispose { currentPlaybackVisibility(false) }
    }
    val reportWindowPlayback = windowFullscreen?.onPlaybackVisibilityChange
    DisposableEffect(reportWindowPlayback, playing) {
        if (playing) reportWindowPlayback?.invoke(true)
        onDispose { if (playing) reportWindowPlayback?.invoke(false) }
    }
    val discoveryVisible = rootActive && !searchExpanded && pane == AnimeWorkspacePane.DISCOVERY && !watchingShelf
    val tagResultsVisible = active && searchRouteActive && searchExpanded && tagSearch && !choosingTags &&
        !overlayVisible
    DisposableEffect(controller, discoveryVisible, tagResultsVisible) {
        if (discoveryVisible || tagResultsVisible) controller.setDiscoveryVisible(discoveryVisible, showTags = tagResultsVisible)
        onDispose { if (discoveryVisible || tagResultsVisible) controller.setDiscoveryVisible(false) }
    }
    val directoryVisible = active && directoryOpen && route.depth == 0 && !searchMounted && !overlayVisible
    DisposableEffect(controller, directoryVisible) {
        if (directoryVisible) controller.setDirectoryVisible(true)
        onDispose { if (directoryVisible) controller.setDirectoryVisible(false) }
    }
    val observedReference = (browseCandidate != null).takeIf {
        showingCatalogue && searchExpanded && searchRouteActive && search.query.isNotBlank() &&
            search.query == currentQuery().trim()
    }
    val searchHistory = rememberAnimeSearchHistory(controller, state, showingCatalogue &&
        !search.indexOnly && browseCandidate == null && search.groups.isNotEmpty() && search.query == currentQuery().trim())
    DisposableEffect(controller, observedReference) {
        if (observedReference != null) controller.observeCatalogueSearch(observedReference)
        onDispose { if (observedReference != null) controller.observeCatalogueSearch(null) }
    }
    LaunchedEffect(browseRequest) {
        if (browseRequest != 0) {
            discoveryScrolls.watchingEpoch = null
            layoutFullscreen = false
            pendingAssociation = null
            browseCandidate = null
            tab = 0
            directoryOpen = false
            searchExpanded = false
            detailSearchOrigin = null
            pendingSearchRestore = null
            returnToSearch = false
            detailHistory.clear()
            sourcesVisible = false
            sourceManagerVisible = false
            downloadsVisible = false
            trackingVisible = false
            reviewsVisible = false
            homeHistoryId = null
            onBrowseRequestConsumed()
        }
    }
    LaunchedEffect(state.discoveryTab) {
        val selected = state.discoveryTab
        if (selected.isBroadcastTab()) lastBroadcastTab = selected.name
        else if (selected == AnimeDiscoveryTab.SOURCES || selected == AnimeDiscoveryTab.GENRES)
            controller.selectDiscoveryTab(AnimeDiscoveryTab.HOME)
    }
    LaunchedEffect(searchRequest, active) {
        if (active && searchRequest != consumedSearchRequest) {
            consumedSearchRequest = searchRequest
            val live = controller.state.value
            val livePhase = controller.playbackPhase.value
            if (!compactPlayback && platformKind == PlatformKind.DESKTOP && (playing || live.resolving || live.playbackTarget != null ||
                    livePhase != AnimePlayerPhase.IDLE && livePhase != AnimePlayerPhase.RELEASED)) {
                // Desktop search can browse beside the same video; it must not close it.
                playbackBrowseRequest = searchRequest
                return@LaunchedEffect
            }
            // Reuse the open search field. Re-running root navigation here clears
            // source association, the detail return target and any live tag draft.
            if (searchExpanded && searchRouteActive) {
                if (!overlayVisible && !tagSearch) focusSearchInput = true
                return@LaunchedEffect
            }
            if (pendingSearchRestore != null) return@LaunchedEffect
            resultVisit = null
            if (route.depth == 0 && !overlayVisible) {
                // Preserve the directory, scroll position and any mini player beneath the overlay.
                // This is the same operation as tapping the inline magnifier on compact screens.
                focusSearchInput = true
                tagSearchMode = false
                searchExpanded = true
                return@LaunchedEffect
            }
            layoutFullscreen = false
            if (controller.minimizePlayback()) browseWithMini = true
            else controller.closeDetail()
            sourcesVisible = false
            sourceManagerVisible = false
            downloadsVisible = false
            browseCandidate = null
            pendingAssociation = null
            trackingVisible = false
            reviewsVisible = false
            directoryOpen = false
            detailSearchOrigin = null
            pendingSearchRestore = null
            returnToSearch = false
            detailHistory.clear()
            tagSearchMode = false
            focusSearchInput = true
            searchExpanded = true
        }
    }
    LaunchedEffect(state.detail?.subject?.id) {
        sourceEpisode = null
        sourcesVisible = false
    }

    fun closePlayback() {
        setPlayerFullscreen(false)
        playbackBrowseVisit = null
        playbackBrowseRequest = 0
        if (!controller.minimizePlayback()) controller.closePlayback()
    }
    fun submitSearch(term: String, userSubmission: Boolean = true) {
        if (userSubmission) resultVisit = null
        val next = term.trim()
        if (next.isEmpty()) return
        val matchingReference = browseCandidate != null
        val provider = if (matchingReference) AnimeDiscoveryProvider.BANGUMI else AnimeDiscoveryProvider.DOUBAN
        val previous = currentSearch()
        if (previous.query != next || previous.indexOnly != matchingReference || previous.catalogProvider != provider) {
            followSearchStart = resultVisit == null
            (if (matchingReference) referenceResults else titleResults).requestScrollToItem(0)
        }
        if (userSubmission && !matchingReference && previous.query == next && watchingShares) shareRefresh++
        if (userSubmission) controller.search(next, indexOnly = matchingReference, provider = provider)
        else controller.searchWithoutHistory(next, indexOnly = matchingReference, provider = provider)
    }
    fun openTagSearch() {
        tagSearchMode = true
        focusSearchInput = false
        searchExpanded = true
    }
    fun closeSearch() {
        if (route.depth == 0) resultVisit = null
        searchExpanded = false
        focusSearchInput = false
        val origin = detailSearchOrigin
        if (origin != null) {
            pendingSearchRestore = origin
            detailSearchOrigin = null
        }
    }
    // Keep the tag results intact through the shell's exit, then restore the outer search.
    LaunchedEffect(searchPresent, searchExpanded, pendingSearchRestore) {
        val previous = pendingSearchRestore
        if (searchPresent || searchExpanded) return@LaunchedEffect
        if (previous != null) {
            pendingSearchRestore = null
            tagSearchMode = previous.tagMode
            tagDraft = previous.tagDraft
            tagChoicesOpen = previous.choosingTags
            browseCandidate = previous.candidate
            updateDraft(previous.query)
            previous.tagQuery?.let(controller::configureDiscoveryTags)
        } else if (!returnToSearch) browseCandidate = null
    }
    fun openDetailTagSearch(subjectId: String, next: AnimeDiscoveryQuery) {
        if (!active || playing || controller.state.value.detail?.subject?.id != subjectId) return
        val previous = controller.state.value.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.GENRES)]?.query
        if (detailSearchOrigin == null) detailSearchOrigin = AnimeDetailSearchOrigin(subjectId, currentQuery(),
            tagSearchMode, tagDraft, tagChoicesOpen || tagSearchMode && previous == null, browseCandidate, previous)
        controller.configureDiscoveryTags(next)
        browseCandidate = null
        tagDraft = ""
        tagChoicesOpen = false
        openTagSearch()
    }
    fun searchDetailTag(subjectId: String, owner: AnimeSubject, label: String) {
        val nativeTag = animeDiscoveryTagInput(AnimeDiscoveryProvider.DOUBAN, label)
            .takeIf { owner.canonicalDoubanId() != null }
        // Unsupported catalogue types remain literal tag searches in Bangumi's free-tag catalogue.
        // This chooses a search destination; it never links or changes the current work's identity.
        val provider = if (nativeTag != null) AnimeDiscoveryProvider.DOUBAN else AnimeDiscoveryProvider.BANGUMI
        val tag = nativeTag ?: animeDiscoveryTagInput(provider, label) ?: return
        openDetailTagSearch(subjectId, AnimeDiscoveryQuery(provider = provider, tag = tag))
    }
    fun beginDetailNavigation(searchGroup: AnimeSearchGroup? = null, subjectId: String? = null) {
        openingReference = null
        openingSearch = null
        val latest = controller.state.value
        val origin = detailSearchOrigin
        val current = latest.detail
        if (origin != null && current != null && current.subject.id == origin.subjectId) {
            detailHistory += AnimeDetailVisit(current, latest.related, latest.groupSourceCandidates,
                latest.detailScores, latest.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.GENRES)]?.query)
            closeSearch()
        }
        if (route.depth == 0) {
            detailHistory.clear()
            returnToSearch = searchExpanded
            val results = currentSearch()
            resultVisit = if (!searchExpanded || tagSearch || results.query != currentQuery().trim()) null else {
                val chosen = searchGroup ?: subjectId?.let { id -> results.groups.singleOrNull { it.subject?.id == id } }
                chosen?.let { group ->
                    val scroll = if (browseCandidate == null) titleResults else referenceResults
                    val index = results.groups.indexOfFirst { it.key == group.key }
                    val columns = resultColumns.intValue
                    val rowKey = if (index < 0) null else results.groups[index - index % columns].key
                    val offset = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == rowKey }?.offset
                    AnimeResultVisit(results.versionChoice(group), keyboardInput(), offset)
                }
            }
            if (resultVisit != null) followSearchStart = false
        }
        layoutFullscreen = false
        searchExpanded = false
    }
    fun open(subject: AnimeSubject) {
        if (pendingAssociation?.subjectId != subject.id) pendingAssociation = null
        beginDetailNavigation(subjectId = subject.id)
        openingSubject = subject
        controller.open(subject)
    }
    fun openRelated(subject: AnimeSubject, checkpoint: AnimeWatchProgress?) {
        val latest = controller.state.value
        val current = latest.detail ?: return
        if (!active || current.subject.id == subject.id || latest.related.items.none { it.subject == subject }) return
        detailHistory += AnimeDetailVisit(current, latest.related, latest.groupSourceCandidates, latest.detailScores)
        if (checkpoint == null) open(subject) else {
            pendingAssociation = null
            beginDetailNavigation(subjectId = subject.id)
            openingSubject = subject
            controller.resumeEpisode(subject.id, checkpoint.episodeId)
        }
    }
    fun openSourceRelated(request: AnimeRelatedSourceRequest, title: AnimeSourceTitle) {
        if (!active || !controller.canOpenDetailSourceRelated(request, title)) return
        val latest = controller.state.value
        val current = latest.detail?.takeIf { it.subject.id == request.subjectId } ?: return
        detailHistory += AnimeDetailVisit(current, latest.related, latest.groupSourceCandidates, latest.detailScores)
        pendingAssociation = null
        // A related work is nested under the same search, including a pending catalogue match.
        beginDetailNavigation()
        openingSubject = controller.sourceSubject(title)
        controller.openSourceTitle(title)
    }
    fun returnFromDetail() {
        pendingAssociation = null
        // A cancelled offline open can leave its parent visible. Never push that same page back onto itself.
        while (detailHistory.lastOrNull()?.let {
                it.tagQuery == null && it.detail.subject.id == controller.state.value.detail?.subject?.id
            } == true) detailHistory.removeAt(detailHistory.lastIndex)
        if (detailHistory.isNotEmpty()) {
            val previous = detailHistory.removeAt(detailHistory.lastIndex)
            openingSubject = previous.detail.subject
            controller.returnToVisitedDetail(previous.detail, previous.related, previous.candidates, previous.scores)
            previous.tagQuery?.let { openDetailTagSearch(previous.detail.subject.id, it) }
            val candidates = currentSearch().groups
                .firstOrNull { returnToSearch && it.subject?.id == previous.detail.subject.id }?.sources.orEmpty()
            if (candidates.isNotEmpty()) controller.stageSearchCandidates(previous.detail.subject.id, candidates)
        } else {
            openingSubject = null
            openingSearch = null
            if (controller.minimizePlayback()) browseWithMini = true
            else controller.closeDetail()
            if (returnToSearch) {
                focusSearchInput = false
                searchExpanded = true
                if (!tagSearchMode || browseCandidate != null) {
                    val current = currentSearch()
                    val indexOnly = browseCandidate != null
                    val provider = if (indexOnly) AnimeDiscoveryProvider.BANGUMI else AnimeDiscoveryProvider.DOUBAN
                    val term = currentQuery().trim()
                    if (term.isNotEmpty() && (current.query != term || current.indexOnly != indexOnly ||
                            current.catalogProvider != provider)) submitSearch(term, userSubmission = false)
                }
            }
            returnToSearch = false
        }
    }
    fun resume(entry: AnimeLibraryEntry) {
        val record = entry.resume
        if (record != null && !controller.historyChoiceCurrent(entry.subject.id, record, state.libraryRestoreEpoch, latest = true)) {
            PlatformNotices.show("观看记录已变化，请重新选择。")
            return
        }
        pendingAssociation = null
        browseCandidate = null
        beginDetailNavigation(subjectId = entry.subject.id)
        openingSubject = entry.subject
        controller.resume(entry.subject.id)
    }
    fun resumeEpisode(entry: AnimeLibraryEntry, progress: AnimeWatchProgress) {
        if (!controller.historyChoiceCurrent(entry.subject.id, progress, state.libraryRestoreEpoch)) {
            PlatformNotices.show("观看记录已变化，请重新选择。")
            return
        }
        pendingAssociation = null
        browseCandidate = null
        beginDetailNavigation()
        openingSubject = entry.subject
        if (controller.restoreCompactCheckpoint(entry.subject.id, progress)) return
        if (progress.localDownloadId == null) controller.restoreFullPlayback()
        controller.resumeEpisode(entry.subject.id, progress.episodeId)
    }
    fun performWorkAction(subject: AnimeSubject, action: AnimeWorkAction) {
        if (!active || !searchRouteActive) return
        when (action) {
            AnimeWorkAction.OPEN -> open(subject)
            AnimeWorkAction.FOLLOW -> controller.setFollowed(subject, true)
            AnimeWorkAction.UNFOLLOW -> controller.setFollowed(subject, false)
            AnimeWorkAction.RATINGS -> ratingUi.open(AnimeRatingRequest(subject.id, subject.title, subject,
                animeSubjectRatingSeeds(subject)))
        }
    }
    fun completeWorkActions() {
        val subject = actionSubject
        val action = pendingWorkAction
        actionSubject = null
        pendingWorkAction = null
        if (subject != null && action != null) performWorkAction(subject, action)
    }
    fun requestWorkAction(subject: AnimeSubject, action: AnimeWorkAction?) {
        if (!active || !searchRouteActive || actionSubject != null) return
        focusSearchInput = false
        if (action != null) performWorkAction(subject, action)
        else {
            pendingWorkAction = null
            actionSubject = subject
        }
    }
    val followedIds = remember(state.library, state.libraryReadUnavailable) {
        if (platformKind != PlatformKind.DESKTOP || state.libraryReadUnavailable) null
        else state.library.asSequence().filter { it.followed }.map { it.subject.id }.toSet()
    }
    val requestAction by rememberUpdatedState(::requestWorkAction)
    val workActions = remember(followedIds) {
        AnimeWorkActions(followedIds) { subject, action -> requestAction(subject, action) }
    }
    fun playDownload(selection: AnimeDownloadSelection) {
        downloadsVisible = false
        if (!active) return
        if (selection is AnimeDownloadSelection.Local) {
            if (selection.queue !== controller.localVideos.queue.value || selection.visit != controller.localVideoVisit) {
                PlatformNotices.show("本机视频或当前播放已变化，请重新选择。")
                return
            }
            controller.playSelectedVideo(selection.queue, selection.episode, selection.visit, selection.fromStart)
            return
        }
        if (selection is AnimeDownloadSelection.Sources) {
            val failed = selection.failed
            val live = controller.state.value
            val current = live.detail?.takeIf { it.subject.id == failed.subject.id }
            if (!selection.current(controller) || live.resolving || live.playbackTarget != null ||
                live.selectedEpisodeId != null && current?.episodesById?.get(failed.episode.id)?.let(failed::represents) != true) {
                PlatformNotices.show("下载任务或播放剧集已变化，请重新选择。")
                return
            }
            if (current == null) {
                pendingAssociation = null
                browseCandidate = null
                open(failed.subject)
            }
            downloadSources = selection.copy(visit = controller.relatedSourceVisit)
            return
        }
        if (selection !is AnimeDownloadSelection.Play) return
        // A retained settings dialog hands off after its exit animation. A replacement
        // should not take over the active player or even enter the detail back stack.
        val selected = controller.downloads.state.value.entries.firstOrNull {
            it.id == selection.downloadId && it.status == AnimeDownloadStatus.COMPLETED &&
                it.completedGeneration == selection.completedGeneration
        }
        if (selected == null) {
            PlatformNotices.show("离线文件已变化，请重新选择剧集。")
            return
        }
        controller.restoreFullPlayback()
        beginDetailNavigation()
        pendingAssociation = null
        browseCandidate = null
        openingSubject = selected.subject
        controller.playShownDownload(selection.downloadId, selection.completedGeneration,
            selection.versionId, selection.originalOnly)
    }
    fun chooseReference(title: AnimeSourceTitle, videoSource: Boolean) {
        if (!videoSource && title.sourceId in setOf("anime-douban", "anime-lanerc-douban")) {
            pendingAssociation = null
            browseCandidate = null
            beginDetailNavigation()
            openingSubject = null
            openingReference = title
            controller.openCatalogueReference(title)
            return
        }
        controller.knownDiscoverySubject(title, allowIndexIdentity = !videoSource)?.let { known ->
            browseCandidate = null
            pendingAssociation = if (videoSource && known.externalIds["native-source"] == null &&
                !controller.stillBound(known.id, title))
                AnimeSourceAssociation(title, known.id) else null
            open(known)
            return
        }
        if (videoSource) {
            pendingAssociation = null
            browseCandidate = null
            beginDetailNavigation()
            openingSubject = controller.sourceSubject(title)
            controller.openSourceTitle(title)
            return
        }
        browseCandidate = title
        referenceDraft = title.title
        submitSearch(title.title, userSubmission = false)
        focusSearchInput = true
        searchExpanded = true
    }
    fun openDiscoveryItem(item: AnimeDiscoveryItem) {
        val subject = item.subject
        if (subject != null) {
            pendingAssociation = null
            browseCandidate = null
            beginDetailNavigation()
            openingSubject = subject
            controller.openDiscoveryItem(item)
        } else item.reference?.let { chooseReference(it, false) }
    }
    fun resumeSearchResult(group: AnimeSearchGroup, shown: AnimeController.CatalogueCheckpoint, version: AnimeSourceTitle?) {
        if (!active || !searchExpanded || !searchRouteActive || tagSearchMode || browseCandidate != null) return
        val current = currentSearch()
        if (current.indexOnly || current.catalogProvider != AnimeDiscoveryProvider.DOUBAN ||
            current.query != currentQuery().trim() || current.query != search.query) return
        val id = shown.entry.subject.id
        val owner = if (version == null) {
            current.groups.singleOrNull { it.subject?.id == id }?.takeIf {
                group.subject?.id == id && current.index.displayedItems.any { item -> item.id == id }
            }
        } else {
            current.groups.singleOrNull { item -> item.sources.any { it.sameSearchReference(version) } }
                ?.takeIf { item -> current.currentReferences(item).any { it.sameSearchReference(version) } }
                ?.copy(subject = null, sources = listOf(version))
        }
        val live = controller.catalogueCheckpoint(id, shown.epoch, version)
        if (owner == null || live == null || live.issue != null || live.row != shown.row ||
            live.fileGeneration != shown.fileGeneration || live.next != shown.next || live.nextGeneration != shown.nextGeneration) {
            PlatformNotices.show("版本或观看记录已变化，请重新选择。")
            return
        }
        focusSearchInput = false
        pendingAssociation = null
        beginDetailNavigation(searchGroup = owner)
        openingSubject = live.entry.subject
        if (!controller.restoreCompactCheckpoint(id, live.row)) controller.resume(id)
    }
    fun openSearchResult(
        visibleGroup: AnimeSearchGroup, chosenVersion: AnimeSourceTitle? = null, chooseVersion: Boolean = false,
        choice: AnimeVersionChoice? = null,
    ) {
        if (!active || !searchExpanded || !searchRouteActive) return
        val current = currentSearch()
        val matchingReference = browseCandidate != null
        val provider = if (matchingReference) AnimeDiscoveryProvider.BANGUMI else AnimeDiscoveryProvider.DOUBAN
        if (tagSearchMode && !matchingReference || current.query != currentQuery().trim() ||
            current.indexOnly != matchingReference || current.catalogProvider != provider) return
        if (choice != null && (choice.query != current.query || choice.indexOnly != current.indexOnly ||
                choice.catalogProvider != current.catalogProvider)) return
        // The sheet dismisses asynchronously. A newly offered version may have changed cards in the meantime.
        if (choice != null && chosenVersion != null && choice.group.sources.none { it.sameSearchReference(chosenVersion) } &&
            current.currentReferences(choice).none { it.sameSearchReference(chosenVersion) }) return
        fun stale() { PlatformNotices.show("当前搜索结果已更新，请重新选择。") }
        val matched = when {
            chosenVersion != null -> current.groups.singleOrNull { group ->
                group.sources.any { it.sameSearchReference(chosenVersion) }
            }
            visibleGroup.subject != null -> current.groups.firstOrNull { it.subject?.id == visibleGroup.subject.id }
            // Merging or splitting can transfer the old key to a different version. A native
            // card displays its first catalogue, so resolve the tap using that exact identity.
            else -> visibleGroup.sources.firstOrNull()?.let { displayed ->
                current.groups.singleOrNull { group -> group.sources.any { it.sameSearchReference(displayed) } }
                    ?.takeIf { group -> current.currentReferences(group).any { it.sameSearchReference(displayed) } }
            }
        } ?: return stale()
        // A withdrawn metadata row may still be present while regrouping runs.
        // Opening an explicit version only requires that exact native row.
        val catalogue = matched.subject?.let { shown -> current.index.displayedItems.singleOrNull { it.id == shown.id } }
        if (visibleGroup.subject != null && catalogue == null && chosenVersion == null && !chooseVersion) return stale()
        val group = matched.copy(subject = catalogue, sources = current.currentReferences(matched))
        if (chooseVersion || chosenVersion == null && visibleGroup.subject == null && visibleGroup.sources.size > 1) {
            if (!current.indexOnly && controller.currentVideoCandidates(group.sources).isNotEmpty()) {
                focusSearchInput = false
                searchVersionChoice = current.versionChoice(group)
            } else stale()
            return
        }
        pendingAssociation = null
        if (current.indexOnly) {
            group.subject?.let(::open)
            return
        }
        val selected = chosenVersion ?: visibleGroup.sources.singleOrNull()?.takeIf { visibleGroup.subject == null }
        val version = selected?.let { chosen ->
            controller.currentVideoCandidates(group.sources).firstOrNull { it.sameSearchReference(chosen) } ?: return stale()
        }
        // Keep an explicitly chosen native version even if metadata arrived while the picker was closing.
        val requestedGroup = if (version == null) group else group.copy(subject = null)
        val primary = version ?: controller.searchOpeningReference(requestedGroup)
        val subject = primary?.let(controller::sourceSubject) ?: requestedGroup.subject
        if (subject == null) {
            if (controller.currentVideoCandidates(group.sources).isNotEmpty()) {
                focusSearchInput = false
                searchVersionChoice = current.versionChoice(group)
            }
            return
        }
        // An explicitly selected version can split off a card while the detail is open.
        // Restore the row carrying that exact version, even when the original row kept its key.
        beginDetailNavigation(searchGroup = if (version == null) matched else
            matched.copy(subject = null, sources = listOf(version)))
        openingSubject = subject
        openingSearch = AnimeSearchOpening(requestedGroup, primary)
        controller.openSearchGroup(requestedGroup, preferredReference = primary)
    }
    fun dismissSources() {
        sourcesVisible = false
        sourcesStartWithCloud = false
        controller.dismissSourcePreview()
    }
    fun showSources(episode: AnimeEpisode? = null) {
        if (controller.state.value.detail?.isLocalVideo == true) {
            downloadsVisible = true
            return
        }
        sourcesStartWithCloud = false
        controller.cancelPendingResume()
        sourceEpisode = episode
        sourcesOverVideo = playing
        sourcesVisible = true
    }
    // The exit animation, the detail load and source aggregation can finish in
    // different orders. Open a picker only for the same failed attempt and exact episode.
    LaunchedEffect(downloadSources, active, state.detail, state.detailLoading, state.sourceAggregationRunning,
        state.episodeOptionsLoading, controller.relatedSourceVisit, overlayVisible) {
        val request = downloadSources ?: return@LaunchedEffect
        val failed = request.failed
        val live = controller.state.value
        val detail = live.detail?.takeIf { it.subject.id == failed.subject.id }
        if (!active || overlayVisible || !request.current(controller) || detail == null || live.resolving ||
            live.playbackTarget != null) {
            downloadSources = null
            return@LaunchedEffect
        }
        val episode = detail.episodes.singleOrNull { it.id == failed.episode.id }?.takeIf(failed::represents)
        if (live.detailLoading || episode == null && (live.episodeOptionsLoading || live.sourceAggregationRunning))
            return@LaunchedEffect
        downloadSources = null
        if (episode == null) PlatformNotices.show("当前目录中找不到原下载的剧集，请核对来源。")
        else showSources(episode)
    }
    fun showCloudSources(episode: AnimeEpisode?) {
        showSources(episode)
        sourcesStartWithCloud = true
    }
    fun requestPlayback(episode: AnimeEpisode) {
        if (!active) return
        val detail = controller.state.value.detail?.takeIf { it.subject.id == episode.subjectId } ?: return
        val current = detail.episodes.singleOrNull { it.id == episode.id && it.subjectId == episode.subjectId } ?: return
        if (detail.isLocalVideo) {
            controller.playAdjacentLocalVideo(current, controller.relatedSourceVisit)
            return
        }
        if (controller.episodeAvailability(episode.id) == AnimeEpisodeAvailability.UPCOMING) {
            showSources(current)
            return
        }
        controller.dismissNotice()
        controller.play(episode.id)
    }
    fun openDirectory(sourceId: String? = null) {
        controller.sourceBrowse.activate(sourceId)
        directoryOpen = true
    }
    fun selectDiscovery(destination: AnimeDiscoveryTab) {
        if (destination == AnimeDiscoveryTab.GENRES) { openTagSearch(); return }
        discoveryScrolls.watchingEpoch = null
        val current = controller.state.value.discoveryTab
        if (destination.isBroadcastTab()) lastBroadcastTab = destination.name
        else if (current.isBroadcastTab()) lastBroadcastTab = current.name
        directoryOpen = false
        tab = 0
        controller.selectDiscoveryTab(destination)
    }
    fun openToday() {
        if (controller.state.value.discoveryTab != AnimeDiscoveryTab.HOME) return
        // The calendar is also reachable from the private home shelves. Apply
        // the same leave rule as selecting 放送 before switching the feed.
        discoveryScrolls.watchingEpoch = null
        lastBroadcastTab = AnimeDiscoveryTab.CALENDAR.name
        directoryOpen = false
        tab = 0
        discoveryScrolls.openToday(controller)
    }
    fun selectBroadcast() {
        val current = controller.state.value.discoveryTab
        val selected = current.takeIf { it.isBroadcastTab() } ?: when (lastBroadcastTab) {
            AnimeDiscoveryTab.SEASON.name -> AnimeDiscoveryTab.SEASON
            else -> AnimeDiscoveryTab.CALENDAR
        }
        selectDiscovery(selected)
    }
    fun selectLibrary(history: Boolean = false) {
        directoryOpen = false
        tab = 1
        if (history) libraryViewState.filter = 2
    }
    fun openAllHistory() {
        selectLibrary(history = true)
        libraryViewState.searchQuery = null
        libraryViewState.historyMode = 0
        libraryViewState.resetHistoryFilters()
    }
    fun returnFromDirectory() {
        if (controller.sourceBrowse.state.value.selectedTitle != null) controller.sourceBrowse.closeTitle()
        else directoryOpen = false
    }
    val exitEpisodeSearch = remember(controller) { mutableStateOf<(() -> Unit)?>(null) }
    val sourcePanelBack = remember(controller) { AnimeSourcePanelBack() }
    fun back() {
        val liveBrowse = playbackBrowseVisit?.takeIf {
            active && it.subjectId == controller.state.value.detail?.subject?.id
        }
        when {
            state.pendingPlayback != null -> controller.dismissPlaybackChoice()
            reviewsVisible -> reviewsVisible = false
            storageModelsVisible -> storageModelsVisible = false
            storageVisible -> { storageDestination = null; storageVisible = false }
            storagePresent || ratingUi.obscured -> Unit
            sourceManagerVisible -> sourceManagerVisible = false
            downloadsVisible -> downloadsVisible = false
            sourcesVisible -> sourcePanelBack.dispatch(::dismissSources)
            trackingVisible -> trackingVisible = false
            recentWatchingOpen -> { recentWatchingOpen = false; pendingRecentChoice = null }
            homeHistoryId != null -> homeHistoryId = null
            actionSubject != null -> { actionSubject = null; pendingWorkAction = null }
            searchVersionChoice != null -> searchVersionChoice = null
            searchProgressVisible -> searchProgressVisible = false
            searchExpanded -> closeSearch()
            searchPresent || pendingSearchRestore != null -> Unit
            playing && playerFullscreen -> setPlayerFullscreen(false)
            liveBrowse != null -> if (!liveBrowse.returnToResults()) closePlaybackBrowse(liveBrowse)
            playing -> closePlayback()
            route.depth == 1 -> exitEpisodeSearch.value?.invoke() ?: returnFromDetail()
            directoryOpen -> returnFromDirectory()
            findingInLibrary -> libraryViewState.searchQuery = null
            watchingShelf -> discoveryScrolls.watchingEpoch = null
            baseDestination != AnimeWorkspaceDestination.HOME -> selectDiscovery(AnimeDiscoveryTab.HOME)
        }
    }

    fun leaveWorkForDestination() {
        resultVisit = null
        setPlayerFullscreen(false)
        if (controller.minimizePlayback()) browseWithMini = true
        else controller.closeDetail()
        pendingAssociation = null
        browseCandidate = null
        searchVersionChoice = null
        sourceEpisode = null
        openingSubject = null
        openingSearch = null
        recheckRequest = null
        searchExpanded = false
        detailSearchOrigin = null
        pendingSearchRestore = null
        returnToSearch = false
        detailHistory.clear()
        sourcesVisible = false
        sourceManagerVisible = false
        downloadsVisible = false
        trackingVisible = false
        reviewsVisible = false
        recentWatchingOpen = false
        homeHistoryId = null
        pendingRecentChoice = null
        actionSubject = null
        pendingWorkAction = null
    }
    fun openBrowseRoute(destination: AnimeWorkspaceDestination) {
        when (destination) {
            AnimeWorkspaceDestination.GENRES -> {
                controller.sourceBrowse.closeTitle()
                openTagSearch()
            }
            AnimeWorkspaceDestination.DIRECTORY -> {
                controller.sourceBrowse.closeTitle()
                openDirectory()
            }
            AnimeWorkspaceDestination.LIBRARY, AnimeWorkspaceDestination.HISTORY -> {
                directoryOpen = false
                tab = 1
                libraryViewState.filter = if (destination == AnimeWorkspaceDestination.HISTORY) 2 else libraryViewState.libraryTab
            }
            AnimeWorkspaceDestination.HOME -> selectDiscovery(AnimeDiscoveryTab.HOME)
            AnimeWorkspaceDestination.CALENDAR -> selectBroadcast()
            AnimeWorkspaceDestination.SEASON -> selectDiscovery(AnimeDiscoveryTab.SEASON)
            AnimeWorkspaceDestination.RANKING -> selectDiscovery(AnimeDiscoveryTab.RANKING)
            else -> Unit
        }
    }
    LaunchedEffect(navigationRequest, active) {
        if (!active || navigationRequest == 0 || navigationRequest == consumedNavigationRequest) return@LaunchedEffect
        consumedNavigationRequest = navigationRequest
        sourceManagerVisible = requestedDestination == AnimeWorkspaceDestination.SOURCES
        downloadsVisible = requestedDestination == AnimeWorkspaceDestination.DOWNLOADS
        trackingVisible = requestedDestination == AnimeWorkspaceDestination.TRACKING
        if (sourceManagerVisible || downloadsVisible || trackingVisible) {
            // Tools cover the current page. Closing one must reveal its search, work, or player again.
            reviewsVisible = false
            recentWatchingOpen = false
            homeHistoryId = null
            pendingRecentChoice = null
            return@LaunchedEffect
        }
        leaveWorkForDestination()
        openBrowseRoute(requestedDestination)
    }

    // Wait for the destination reset above to finish before opening the chosen work.
    val homeResumeReady = rootActive && !searchExpanded &&
        requestedDestination == AnimeWorkspaceDestination.HOME && displayedDestination == AnimeWorkspaceDestination.HOME &&
        navigationRequest != 0 && navigationRequest == consumedNavigationRequest &&
        searchRequest == consumedSearchRequest && backRequest == consumedBackRequest
    val homeContext = LocalMangaContext.current
    var agendaVisit by remember(controller, navigationRequest, state.libraryRestoreEpoch) {
        mutableStateOf<AnimeAgendaVisit?>(null)
    }
    val consumeHomeResume by rememberUpdatedState(onHomeResumeConsumed)
    val rejectHomeOpen by rememberUpdatedState(onHomeOpenRejected)
    // A minimized player keeps its old view while a selected download acquires its lease.
    // If that fails without opening a page, retire only the matching work-centre return.
    var pendingCompactOpen by remember(controller, navigationRequest) { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(pendingCompactOpen, active, returningToWorks, route.depth, state.resolving) {
        val reject = pendingCompactOpen ?: return@LaunchedEffect
        if (active && returningToWorks && route.depth == 0) {
            if (controller.state.value.resolving) return@LaunchedEffect
            if (controller.playbackPresentation.value != AnimePlaybackPresentation.FULL) reject()
        }
        pendingCompactOpen = null
    }
    LaunchedEffect(controller, homeContext, navigationRequest, homeResumeId, homeOnlineSubject, homeResumeReady,
        resumeFromHome, homeResumeProgress, homeContinuationId, homeAgendaEvent) {
        if (homeOnlineSubject == null && homeResumeId == null) return@LaunchedEffect
        if (!homeResumeReady || handledHomeResumeRequest == navigationRequest) return@LaunchedEffect
        handledHomeResumeRequest = navigationRequest
        consumeHomeResume()
        val live = controller.state.value
        val phase = controller.playbackPhase.value
        val compact = controller.playbackPresentation.value != AnimePlaybackPresentation.FULL
        if (!compact && (live.detail != null || live.detailLoading || live.detailError != null || live.resolving ||
            live.playbackTarget != null || phase != AnimePlayerPhase.IDLE && phase != AnimePlayerPhase.RELEASED)) {
            rejectHomeOpen()
            PlatformNotices.show("当前播放状态已变化，请重新选择作品。")
            return@LaunchedEffect
        }
        if (homeOnlineSubject != null) {
            // A catalogue visit opens the exact provider edition. Only the separate
            // local resume action is allowed to start or restore playback.
            if ((homeOnlineSubject.canonicalBangumiId() != null || homeOnlineSubject.canonicalDoubanId() != null) &&
                (homeOnlineSubject.title.isNotBlank() || homeOnlineSubject.originalTitle.isNotBlank())) {
                // A new visit should not reopen a former episode query, comment tab or series filter.
                detailState.removeState("detail:${homeOnlineSubject.id}")
                open(homeOnlineSubject)
            } else {
                rejectHomeOpen()
                PlatformNotices.show("番剧条目已变化，请重新搜索。")
            }
            return@LaunchedEffect
        }
        val subjectId = homeResumeId ?: return@LaunchedEffect
        // Recheck source visibility, file ownership and the latest live checkpoint after
        // the sheet closes. The catalogue's card can already be obsolete at this point.
        val target = AnimeLibraryStore.get(homeContext).loadedReadableSnapshot()?.let { library ->
            todayAnimeEntry(subjectId, library, controller.builtInVideoSources,
                controller.extensions.state.value, controller.downloads.playable.value)
        }
        val entry = target?.anime
        if (target == null || entry == null || resumeFromHome && !target.resume) {
            rejectHomeOpen()
            if (!returningToWorks) selectLibrary(history = resumeFromHome)
            PlatformNotices.show(if (resumeFromHome && !returningToWorks) "上次观看记录暂不可用，已打开观看历史。"
                else "作品、记录或片源已变化，请重新选择。")
            return@LaunchedEffect
        }
        val scheduled = homeAgendaEvent?.anime
        if (scheduled != null && (homeAgendaEvent?.owner != target.key || !scheduled.accepts(entry))) {
            rejectHomeOpen()
            PlatformNotices.show("排期或关联作品已变化，请重新选择。")
            return@LaunchedEffect
        }
        if (!resumeFromHome || scheduled != null) {
            detailState.removeState("detail:$subjectId")
            open(entry.subject)
            if (scheduled != null) agendaVisit = AnimeAgendaVisit(controller.relatedSourceVisit, scheduled)
            return@LaunchedEffect
        }
        val progress = entry.resume
        if (progress == null || homeResumeProgress == null || !progress.sameHomeEdition(subjectId, homeResumeProgress) ||
            !controller.historyChoiceCurrent(subjectId, progress, state.libraryRestoreEpoch, latest = true) ||
            !controller.historyChoiceCurrent(subjectId, progress, state.libraryRestoreEpoch) ||
            target.animeContinuationId != homeContinuationId || progress.completed && (homeContinuationId == null ||
                controller.continuationTarget(subjectId, progress)?.takeIf { it.followsCompleted }?.episode?.id != homeContinuationId)) {
            rejectHomeOpen()
            if (!returningToWorks) selectLibrary(history = true)
            PlatformNotices.show("续播剧集或版本已变化，请重新选择。")
            return@LaunchedEffect
        }
        // An offline completion cannot authorize a stream or a different edition
        // just because the public catalogue lists a following episode.
        if (progress.completed && progress.localDownloadId != null &&
            controller.offlineContinuation(subjectId, progress, controller.downloads.playable.value)
                ?.next?.episode?.id != homeContinuationId) {
            rejectHomeOpen()
            if (!returningToWorks) selectLibrary(history = true)
            PlatformNotices.show("未找到同版本的下一集离线文件，请重新选集。")
            return@LaunchedEffect
        }
        if (compact && live.detail?.subject?.id == subjectId) {
            if (controller.restoreCompactCheckpoint(subjectId, progress)) return@LaunchedEffect
            if (!progress.completed || live.resolving || live.pendingPlayback != null || live.playbackTarget != null) {
                rejectHomeOpen()
                if (!returningToWorks) homeHistoryId = subjectId
                PlatformNotices.show("小窗播放与续播记录不一致，请核对剧集和版本。")
                return@LaunchedEffect
            }
            if (progress.localDownloadId == null) controller.restoreFullPlayback()
        }
        resume(entry)
        val opened = controller.state.value
        if (returningToWorks && compact && controller.playbackPresentation.value != AnimePlaybackPresentation.FULL) {
            if (opened.resolving) pendingCompactOpen = rejectHomeOpen else rejectHomeOpen()
        } else if (opened.detail == null && !opened.resolving && opened.playbackTarget == null) rejectHomeOpen()
    }

    LaunchedEffect(backRequest, active) {
        if (active && backRequest != consumedBackRequest) { consumedBackRequest = backRequest; back() }
    }
    LaunchedEffect(active, reviewsVisible, state.detail, state.detailLoading, state.detailError, state.reviews, recheckRequest) {
        val pending = recheckRequest ?: return@LaunchedEffect
        val review = pending.review
        if (!active || !reviewsVisible || controller.relatedSourceVisit != pending.visit ||
            controller.reviewSubject(review) == null) {
            recheckRequest = null
        } else if (state.detail?.subject?.id == review.subjectId && !state.detailLoading) {
            recheckRequest = null
            if (state.detailError == null) controller.reviewTracking(review.providerId, review.remoteSubjectId)
        }
    }
    LaunchedEffect(state.detail?.subject?.id, state.detailLoading, pendingAssociation) {
        val association = pendingAssociation ?: return@LaunchedEffect
        if (state.detail?.subject?.id == association.subjectId && !state.detailLoading) {
            pendingAssociation = null
            sourceEpisode = null
            controller.previewSource(association.title)
            sourcesOverVideo = false
            sourcesVisible = true
        }
    }

    val canGoBack = route.depth > 0 || baseDestination != AnimeWorkspaceDestination.HOME
    val libraryKeyboard = findingInLibrary && platformKind == PlatformKind.ANDROID && searchKeyboardVisible()
    MotionBackHandler(active && canGoBack && !overlayVisible && !searchExpanded && !searchPresent && !libraryKeyboard,
        state = null, onBack = ::back)

    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            MotionTabContent(selected = route, contentKey = { it.key }, order = { it.depth + it.relatedDepth },
                modifier = Modifier.fillMaxSize()) { shown ->
                if (shown.depth == 2) {
                    AnimePlayerPane(controller, state, backdrop,
                        active = active && shown.key == route.key, fullscreen = playerFullscreen,
                        videoAttached = shown.key == route.key && !compactPlayback,
                        onFullscreenChange = ::setPlayerFullscreen,
                        onFullscreenOrientationChange = onFullscreenOrientationChange,
                        obscured = overlayVisible || state.pendingPlayback != null,
                        onBack = ::closePlayback,
                        onRetry = controller::retryPlayback,
                        onKeepPlayback = controller::cancelPlaybackResolution,
                        onRestorePlayback = controller::restorePreviousPlayback,
                        onPlayDownload = ::playDownload,
                        onSources = ::showSources,
                        onCloudSources = ::showCloudSources,
                        onEpisode = ::requestPlayback, modifier = Modifier.fillMaxSize(),
                        onStorage = { storagePresent = true; storageVisible = true },
                        browseVisit = browseVisit, browseRequest = playbackBrowseRequest,
                        onBrowseOpen = { visit ->
                            if (active && shown.key == route.key && playbackBrowseVisit == null &&
                                controller.state.value.detail?.subject?.id == visit.subjectId) playbackBrowseVisit = visit
                        },
                        onBrowseClose = ::closePlaybackBrowse,
                        onBrowseRequestConsumed = { request ->
                            if (playbackBrowseRequest == request) playbackBrowseRequest = 0
                        })
                } else {
                    // Keep the departing route frozen. The visible route needs every later
                    // metadata, discussion and recommendation publication for the same ID.
                    val shownState = if (shown.depth == 1 && shown.key == route.key) state else shown.detailState
                    val shownDetail = shownState?.detail
                    var heroCollapsed by remember(shown.key) { mutableStateOf(false) }
                    var openInformation by remember(shown.key) { mutableStateOf<(() -> Unit)?>(null) }
                    AnimeHeaderViewport(header = {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val root = shown.depth == 0 && !directoryDetailOpen
                            val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
                            val wide = maxWidth >= 600.dp * scale && maxHeight >= 230.dp * scale
                            val showSearchSlot = !desktopSectionNavigation
                            val title = when {
                                shown.depth != 0 -> (shownDetail?.subject ?: openingSubject)?.let {
                                    it.title.ifBlank { it.originalTitle }
                                }?.takeIf(String::isNotBlank) ?: "番剧详情"
                                directoryDetailOpen -> directoryTitle?.title.orEmpty()
                                !desktopSectionNavigation -> "番剧 · ${baseDestination.label}"
                                baseDestination == AnimeWorkspaceDestination.HOME -> "发现番剧"
                                baseDestination == AnimeWorkspaceDestination.CALENDAR -> "放送日历"
                                baseDestination == AnimeWorkspaceDestination.RANKING -> "番剧榜单"
                                else -> baseDestination.label
                            }
                            val returnLabel = when {
                                shown.depth == 0 && directoryDetailOpen -> "返回片源目录"
                                shown.relatedDepth > 0 && detailHistory.lastOrNull()?.tagQuery != null -> "返回标签结果"
                                shown.relatedDepth > 0 -> "返回上一部番剧"
                                returnToSearch -> "返回搜索结果"
                                returningToWorks && shown.depth == 1 -> "返回作品中心"
                                else -> "返回${baseDestination.label}"
                            }
                            AnimeWorkspaceHeader(root = root, title = title, backdrop = backdrop,
                                navigationVisible = navigationVisible, artworkHeader = shownDetail != null && wide,
                                showTitle = shownDetail == null || heroCollapsed,
                                onInformation = openInformation?.takeIf { shownDetail != null && active && shown.key == route.key },
                                isDetail = shownDetail != null,
                                selectedTab = if (root && !desktopSectionNavigation)
                                    animePrimaryDestinations.indexOf(baseDestination) else -1,
                                tabEnabled = rootActive,
                                onTab = { index ->
                                    val destination = animePrimaryDestinations[index]
                                    if (rootActive && destination != baseDestination) openBrowseRoute(destination)
                                },
                                actionsWidth = if (showSearchSlot) 88.dp else 44.dp,
                                controlsAlpha = { 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f) },
                                quietDiscoveryInk = platformKind == PlatformKind.ANDROID && !wide,
                                navigation = if (root) navigation else ({
                                    MotionIconButton(onClick = ::back,
                                        enabled = active && shown.key == route.key && !searchMounted && !overlayVisible,
                                        modifier = Modifier.size(44.dp), tooltip = returnLabel) {
                                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, returnLabel, Modifier.size(20.dp))
                                    }
                                }),
                                actions = if (!root) null else ({
                                    Row(Modifier.heightIn(min = 44.dp).motionInputGate(rootActive),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        MotionIconButton(modifier = Modifier.size(44.dp), enabled = rootActive,
                                            tooltip = "最近观看", onClick = {
                                                pendingRecentChoice = null
                                                recentWatchingOpen = true
                                            }) {
                                            HistoryActionIcon(active = recentWatchingOpen, description = "最近观看",
                                                modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface)
                                        }
                                        if (showSearchSlot) Spacer(Modifier.size(44.dp))
                                    }
                                }))
                        }
                    }) { headerInset ->
                        if (shown.depth == 0) {
                            MotionTabContent(pane, Modifier.fillMaxSize().motionInputGate(rootActive),
                                contentKey = { it }, order = { it.ordinal }) { shownPane ->
                                val paneActive = rootActive && shownPane == pane
                                when (shownPane) {
                                    AnimeWorkspacePane.DISCOVERY -> AnimeDiscovery(state, controller, backdrop, discoveryScrolls,
                                        personalized = picksEnabled,
                                        onOpenItem = ::openDiscoveryItem,
                                        workActions = workActions, active = paneActive,
                                        onOpenFollowed = {
                                            if (paneActive) {
                                                libraryViewState.filter = 1
                                                selectLibrary()
                                            }
                                        },
                                        onResume = ::resume, onOpenHistory = { if (paneActive) openAllHistory() },
                                        onEpisodeHistory = { if (paneActive) homeHistoryId = it.subject.id },
                                        onOpenSchedule = { if (paneActive) openToday() },
                                        onOpenRanking = { if (paneActive) openBrowseRoute(AnimeWorkspaceDestination.RANKING) },
                                        contentTopPadding = headerInset,
                                        contentBottomPadding = 32.dp + screenFitSceneInsets().asPaddingValues().calculateBottomPadding())
                                    AnimeWorkspacePane.DIRECTORY -> Box(Modifier.fillMaxSize()
                                        .padding(top = headerInset).mangaHazeSource(backdrop)) {
                                        AnimeSourceBrowsePane(controller, backdrop, discoveryScrolls,
                                            columns = state.discoveryColumns, active = paneActive,
                                            onChooseTitle = ::chooseReference, contentBottomPadding = 24.dp)
                                    }
                                    AnimeWorkspacePane.LIBRARY -> Box(Modifier.fillMaxSize().padding(top = headerInset)) {
                                        AnimeLibrary(state,
                                            if (libraryViewState.filter == 2) historyScroll else libraryScroll, controller, backdrop,
                                            onOpen = ::open, onResume = ::resume,
                                            onResumeEpisode = ::resumeEpisode,
                                            onDiscover = { tab = 0; controller.selectDiscoveryTab(AnimeDiscoveryTab.HOME) },
                                            onReview = { reviewsVisible = true }, viewState = libraryViewState,
                                            active = paneActive, contentBottomPadding = 24.dp)
                                    }
                                }
                            }
                        } else if (shownState != null && shownDetail != null) {
                            Box(Modifier.fillMaxSize()) {
                                detailState.SaveableStateProvider(shown.key) {
                                    val agenda = agendaVisit?.takeIf { it.visit == controller.relatedSourceVisit &&
                                        it.target.subjectId == shownDetail.subject.id }
                                    AnimeDetailPane(shownDetail, shownState, controller, backdrop,
                                        rememberLazyListState(),
                                        onPlay = ::requestPlayback, onOpenRelated = ::openRelated,
                                        onTag = { owner, label -> searchDetailTag(shownDetail.subject.id, owner, label) },
                                        onOpenSourceRelated = ::openSourceRelated, onSources = ::showSources,
                                        onCloudSources = ::showCloudSources,
                                        onTracking = { trackingVisible = true }, modifier = Modifier.fillMaxSize(),
                                        onHeroCollapsed = { heroCollapsed = it }, contentTopPadding = headerInset,
                                        registerEpisodeSearchExit = { exitEpisodeSearch.value = it },
                                        registerInformationOpen = { openInformation = it },
                                        agendaTarget = agenda?.target,
                                        onAgendaHandled = { if (agendaVisit === agenda) agendaVisit = null },
                                        active = active && shown.key == route.key && !overlayVisible && !searchExpanded && !searchPresent)
                                }
                            }
                        } else Box(Modifier.fillMaxSize()
                            .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Horizontal))
                            .padding(top = headerInset)) {
                            AnimeMessage(if (state.detailLoading) "正在载入番剧" else "番剧详情未取得",
                                state.detailError ?: openingSubject?.title ?: openingReference?.title,
                                action = if (state.detailLoading) null else "重试",
                                onAction = {
                                    val result = openingSearch
                                    if (result != null) controller.openSearchGroup(result.group, preferredReference = result.version)
                                    else openingReference?.let(controller::openCatalogueReference)
                                        ?: openingSubject?.let(controller::open)
                                })
                        }
                    }
                }
            }
            fun applyTagQuery(next: AnimeDiscoveryQuery) {
                if (!active || !searchRouteActive || !searchExpanded || !tagSearchMode || browseCandidate != null) return
                controller.configureDiscoveryTags(next)
                tagDraft = ""
                tagChoicesOpen = false
            }
            val inputOwner = browseCandidate
            fun ownsInput() = searchExpanded && active && searchRouteActive && !overlayVisible &&
                inputOwner === browseCandidate && tagSearch == (tagSearchMode && browseCandidate == null)
            if (!playing && (route.depth == 0 && !directoryDetailOpen && !desktopSectionNavigation ||
                    searchExpanded || searchPresent)) ExpandingSearchBar(
                expanded = searchExpanded, query = if (tagSearch) tagDraft else currentQuery(),
                queryLimit = if (tagSearch) 80 else Int.MAX_VALUE,
                externalTrigger = desktopSectionNavigation,
                active = active && searchRouteActive && (!directoryDetailOpen || searchExpanded || searchPresent) &&
                    !overlayVisible, backdrop = backdrop,
                onExpandedChange = {
                    if (it) {
                        focusSearchInput = true
                        searchExpanded = true
                        tagSearchMode = false
                    } else closeSearch()
                },
                onPresenceChange = { searchPresent = it },
                onForegroundState = { searchForeground = it },
                onQuery = {
                    if (ownsInput()) {
                        if (tagSearch) { tagDraft = it.take(80); tagChoicesOpen = true }
                        else { resultVisit = null; updateDraft(it) }
                    }
                },
                onSearch = submit@{ submitted ->
                    if (!ownsInput()) return@submit
                    if (tagSearch) {
                        val current = controller.state.value.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.GENRES)]?.query
                            ?: AnimeDiscoveryQuery(provider = AnimeDiscoveryProvider.DOUBAN)
                        animeDiscoveryTagInput(current.provider, submitted.take(80))?.let { applyTagQuery(current.withTags(current.selectedTags + it)) }
                    } else submitSearch(submitted)
                },
                placeholder = if (tagSearch) "筛选标签" else "搜索番剧",
                searchTarget = if (browseCandidate != null || searchingDetail || pendingSearchRestore != null) null
                    else if (tagSearch) SearchTarget.TAG else SearchTarget.TITLE,
                onSearchTarget = {
                    if (!searchingDetail && browseCandidate == null) {
                        focusSearchInput = it == SearchTarget.TITLE
                        tagSearchMode = it == SearchTarget.TAG
                    }
                },
                titleAndTagsOnly = true, collapsedLabel = "搜索番剧或标签",
                showEmptyResults = true, focusInputOnExpand = focusSearchInput, focusRequest = consumedSearchRequest,
                modifier = Modifier.fillMaxSize()
                    .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(vertical = 2.dp)) { height, editorActive ->
                if (height <= 0.dp) return@ExpandingSearchBar
                val inputActive = editorActive && resultsReady
                val keyboard = LocalSoftwareKeyboardController.current
                val focus = LocalFocusManager.current
                fun releaseSearchInput() {
                    focusSearchInput = false
                    keyboard?.hide()
                    focus.clearFocus(force = true)
                }
                if (tagSearch) {
                    AnimeTagSearch(state, controller, backdrop, discoveryScrolls, tagDraft, choosingTags,
                        active = inputActive, maxHeight = height,
                        onChoosingChange = { choosing ->
                            if (inputActive) {
                                tagDraft = ""
                                tagChoicesOpen = choosing
                            }
                        }, onPrepareFilters = ::releaseSearchInput, onConfigure = {
                            if (inputActive) { releaseSearchInput(); applyTagQuery(it) }
                        }, onOpen = { releaseSearchInput(); openDiscoveryItem(it) }, workActions = workActions)
                    return@ExpandingSearchBar
                }
                val matchingReference = browseCandidate != null
                val catalogProvider = if (matchingReference) AnimeDiscoveryProvider.BANGUMI else AnimeDiscoveryProvider.DOUBAN
                val term = currentQuery().trim()
                val searchScroll = if (matchingReference) referenceResults else titleResults
                val ownsResults = term.isNotEmpty() && term == search.query &&
                    search.catalogProvider == catalogProvider && search.indexOnly == matchingReference
                val returning = resultVisit?.takeIf { inputActive && ownsResults && !returnToSearch && it.owns(search) }
                if (inputActive && ownsResults && returning == null) {
                    val firstKey = search.groups.firstOrNull()?.key
                    LaunchedEffect(searchScroll) {
                        snapshotFlow { searchScroll.isScrollInProgress }.collect { scrolling ->
                            if (scrolling) followSearchStart = false
                        }
                    }
                    // The ordinary manga search follows incrementally inserted exact hits only
                    // while the reader has not deliberately taken over the viewport.
                    LaunchedEffect(firstKey, search.query, followSearchStart) {
                        if (followSearchStart && !searchScroll.isScrollInProgress &&
                            searchScroll.firstVisibleItemIndex == 0 && searchScroll.firstVisibleItemScrollOffset == 0)
                            searchScroll.requestScrollToItem(0)
                    }
                }
                val desktop = platformKind == PlatformKind.DESKTOP
                val canPage = inputActive && ownsResults && returning == null && !matchingReference && search.canPageSearch && search.groups.isNotEmpty()
                val searchPull = rememberBottomPullLoadState(
                    key = listOf(search.query, search.catalogProvider, search.indexOnly),
                    enabled = !desktop && canPage, loading = search.searchLoadingMore,
                    canScrollForward = { searchScroll.canScrollForward }, onLoadMore = { controller.loadMoreCatalog(search) },
                    actionLabel = "加载更多番剧")
                val trailingKeys = remember(desktop, search.groups) {
                    if (desktop) search.groups.takeLast(4).map { it.key }.toSet() else emptySet()
                }
                if (desktop) AnimeBrowsePagination(
                    key = listOf(search.query, search.catalogProvider, search.indexOnly), refreshKey = Unit,
                    itemCount = search.groups.size, enabled = canPage && !search.grouping && !search.searchLoadingFirst,
                    nearEnd = {
                        val info = searchScroll.layoutInfo
                        searchScroll.isScrollInProgress && searchScroll.lastScrolledForward &&
                            !searchScroll.lastScrolledBackward &&
                            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 5 &&
                            info.visibleItemsInfo.any { it.key in trailingKeys }
                    }, onMore = { controller.loadMoreCatalog(search) })
                BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = height)) {
                val searchScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val twoColumns = mediaSearchFitsTwoColumns(maxWidth, height, searchScale)
                if (inputActive && ownsResults) SideEffect { resultColumns.intValue = if (twoColumns) 2 else 1 }
                val headingCount = if (matchingReference || shareIndex != null) 2 else 1
                val focusTarget = animeResultReturnFocus(returning, search, searchScroll, twoColumns, headingCount) {
                    if (resultVisit === it) resultVisit = null
                }
                // Register only a visible card. Updating the target never moves focus by itself.
                val cardRequester = remember(searchScroll) { FocusRequester() }
                // Read the preferred key inside each lazy row, not in the whole search pane.
                // A keyboard return can target the right card even though the left one owns the row.
                val returnKey = focusTarget?.first
                val visibleCard = remember(searchScroll, headingCount, returnKey) {
                    derivedStateOf(structuralEqualityPolicy<String?>()) {
                        if (returnKey != null) return@derivedStateOf returnKey
                        val layout = searchScroll.layoutInfo
                        layout.visibleItemsInfo.firstOrNull {
                            it.index >= headingCount && it.offset < layout.viewportEndOffset &&
                                it.offset + it.size > layout.viewportStartOffset
                        }?.key as? String
                    }
                }
                val cardTarget = if (inputActive && ownsResults && search.groups.isNotEmpty())
                    visibleCard to (focusTarget?.second ?: cardRequester) else null
                // LazyColumn pairs use the left card's key. A late exact match can
                // move that key to a right-hand slot, where lazy key anchoring alone
                // loses it. Capture the current work before measuring the new pairs.
                val anchor = remember(searchScroll, search.query, ownsResults, headingCount, twoColumns, search.groups) {
                    if (!ownsResults || returning != null || searchScroll.isScrollInProgress) null else {
                        val first = searchScroll.firstVisibleItemIndex
                        val key = searchScroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == first }?.key
                        val columns = if (twoColumns) 2 else 1
                        val expected = search.groups.getOrNull((first - headingCount) * columns)?.key
                        if (key == null || key == expected || first < headingCount) null else {
                            val index = search.groups.indexOfFirst { it.key == key }
                            if (index < 0) null else (headingCount + index / columns) to searchScroll.firstVisibleItemScrollOffset
                        }
                    }
                }
                if (anchor != null) LaunchedEffect(anchor, searchScroll, search.groups) {
                    if (returning == null && !searchScroll.isScrollInProgress)
                        searchScroll.requestScrollToItem(anchor.first, anchor.second)
                }
                val searchFocus = LocalDesktopSearchFocus.current
                // A draft or a loader during source replacement must not measure and clamp a deep list.
                val replacing = ownsResults && search.groups.isEmpty() &&
                    (search.grouping || search.searchLoadingFirst || search.sources.any { it.queued })
                val visibleScroll = if (ownsResults && !replacing) searchScroll
                    else remember(term, matchingReference) { LazyListState() }
                val artwork = rememberDiscoveryArtwork(inputActive && ownsResults, visibleScroll)
                LazyColumn(Modifier.align(Alignment.TopCenter).widthIn(max = if (twoColumns) 1100.dp else MangaLayout.ListWidth)
                    .desktopSearchResultsGroup(inputActive, preferred = cardTarget?.second)
                    .fillMaxWidth().heightIn(max = height).motionInputGate(inputActive)
                    .then(if (desktop) Modifier else Modifier.bottomPullLoad(searchPull)),
                    state = visibleScroll, userScrollEnabled = inputActive,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    browseCandidate?.let { candidate -> item(key = "source-association") {
                        AnimeSectionTitle("选择对应番剧", candidate.title + " · " +
                            if (candidate.sourceId in setOf("anime-anilist", "anime-bangumi")) animeProviderName(candidate.sourceId)
                            else animeSourceName(candidate.sourceId, state), action = {
                            MotionIconButton(onClick = {
                                if (inputActive && ownsInput() && browseCandidate === candidate) {
                                    browseCandidate = null
                                    resultVisit = null
                                }
                            }, enabled = inputActive, modifier = Modifier.size(44.dp),
                                tooltip = "取消来源关联") { Icon(Icons.Outlined.Close, "取消来源关联", Modifier.size(18.dp)) }
                        })
                    } }
                    when {
                        !ownsResults -> item(key = "search-draft") {
                            if (term.isNotEmpty() && search.query.isNotBlank() && search.indexOnly == matchingReference &&
                                search.catalogProvider == catalogProvider &&
                                (matchingReference || !state.libraryReadUnavailable && search.query in state.searchHistory)) {
                                MotionTextButton(onClick = {
                                    if (inputActive && ownsInput() && currentQuery().trim() == term &&
                                        currentSearch().query == search.query) {
                                        if (!desktop) releaseSearchInput()
                                        updateDraft(search.query)
                                    }
                                }, enabled = inputActive, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("返回「${search.query}」的结果", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            AnimeSearchDraft(term, state.searchHistory,
                                state.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.HOME)]?.items.orEmpty(),
                                matchingReference, inputActive, onSubmit = { keyword ->
                                    if (inputActive && ownsInput() && currentQuery().trim() == term) {
                                        if (desktop) searchFocus?.field?.requestFocus() else releaseSearchInput()
                                        updateDraft(keyword)
                                        submitSearch(keyword)
                                    }
                                }, onClear = controller::clearSearchHistory,
                                onRemove = controller::removeSearchHistory)
                        }
                        else -> animeSearchResults(search, controller, matchingReference, inputActive, artwork,
                            shares = publicShares.takeIf { shareIndex != null && !matchingReference },
                            onRetryShares = {
                                if (inputActive && ownsInput() && watchingShares && currentQuery().trim() == submittedTitle)
                                    shareRefresh++
                            }, backdrop = backdrop,
                            onOpenGroup = { group ->
                                if (inputActive && ownsInput()) {
                                    if (platformKind == PlatformKind.ANDROID) releaseSearchInput()
                                    openSearchResult(group)
                                }
                            },
                            workActions = workActions.forCurrent { subject ->
                                val current = currentSearch()
                                if (inputActive && ownsInput() && !current.indexOnly &&
                                    current.query == currentQuery().trim() && current.catalogProvider == search.catalogProvider)
                                    current.groups.firstOrNull { it.subject?.id == subject.id }?.subject
                                else null
                            },
                            onShowSources = {
                                if (inputActive && ownsInput()) {
                                    if (!desktop) releaseSearchInput()
                                    searchProgressVisible = true
                                }
                            }, pull = searchPull,
                            history = searchHistory, onResume = { group, checkpoint, version ->
                                if (inputActive && ownsInput()) {
                                    releaseSearchInput()
                                    resumeSearchResult(group, checkpoint, version)
                                }
                            },
                            onBrowseVersions = if (matchingReference) null else { selected ->
                                if (inputActive && ownsInput()) {
                                    if (!desktop) releaseSearchInput()
                                    openSearchResult(selected, chooseVersion = true)
                                }
                            },
                            twoColumns = twoColumns, focusTarget = cardTarget)
                    }
                }
                if (desktop) Box(Modifier.matchParentSize()) {
                    DesktopVerticalScrollbar(visibleScroll,
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp))
                }
                }
            }
            if (active && !playing) MangaSnackbarHost(snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }

    searchVersionChoice?.let { choice ->
        val references = remember(search, choice) { search.currentReferences(choice) }
        AnimeSearchVersionSheet(controller.currentVideoCandidates(references), controller,
            sourceName = { animeSourceName(it, state) }, backdrop = backdrop,
            onDismiss = {
                searchVersionChoice = null
                if (keyboardInput() && active && searchExpanded && search.query == choice.query)
                    resultVisit = AnimeResultVisit(choice, keyboard = true, rowOffset = null)
            },
            onChoose = { openSearchResult(choice.group, it, choice = choice) },
            history = searchHistory, onResume = { version, checkpoint ->
                if (choice.query == currentSearch().query) resumeSearchResult(choice.group, checkpoint, version)
            })
    }

    if (active && searchRouteActive && searchExpanded && searchProgressVisible) {
        AnimeSearchProgressSheet(search, controller, backdrop, onDismiss = { searchProgressVisible = false })
    }

    homeHistory?.let { entry ->
        val expectedEpoch = state.libraryRestoreEpoch
        AnimeEpisodeHistorySheet(entry, state, controller, backdrop,
            onDismiss = { homeHistoryId = null },
            onContinue = { choice ->
                if (active && route.depth == 0 && baseDestination == AnimeWorkspaceDestination.HOME)
                    controller.state.value.playCurrentHistoryEpisode(entry.subject.id, choice, expectedEpoch, ::resumeEpisode)
            })
    }
    if (recentWatchingOpen) AnimeRecentWatchingSheet(state, controller, backdrop,
        continuationLabel = { entry -> animeContinuationLabel(entry, controller) },
        onChoose = { entry, generation ->
            val progress = entry.resume
            if (pendingRecentChoice == null && progress != null && progress.belongsToWatchHistory(entry.subject.id))
                pendingRecentChoice = AnimeRecentChoice.Resume(entry.subject.id, progress, state.libraryRestoreEpoch, generation)
        },
        onOpenHistory = { if (pendingRecentChoice == null) pendingRecentChoice = AnimeRecentChoice.FullHistory },
        onDismiss = {
            val choice = pendingRecentChoice
            pendingRecentChoice = null
            recentWatchingOpen = false
            if (active && route.depth == 0) when (choice) {
                is AnimeRecentChoice.Resume -> {
                    val live = controller.state.value
                    val current = live.library.firstOrNull { it.subject.id == choice.subjectId }
                    val progress = current?.resume
                    if (!live.libraryReadUnavailable && current != null && progress != null &&
                        live.libraryRestoreEpoch == choice.restoreEpoch && progress == choice.progress &&
                        progress.belongsToWatchHistory(choice.subjectId) &&
                        choice.downloadGeneration == controller.historyDownloadGeneration(choice.subjectId, progress)) {
                        resume(current)
                    } else PlatformNotices.show("观看记录已变化，请重新选择。")
                }
                AnimeRecentChoice.FullHistory -> openAllHistory()
                null -> Unit
            }
        })
    actionSubject?.let { subject ->
        AnimeWorkActionsSheet(subject, state.library.firstOrNull { it.subject.id == subject.id }?.followed == true,
            backdrop, onDismiss = ::completeWorkActions, onChoose = { pendingWorkAction = it })
    }

    if (storagePresent) {
        val context = dev.mangaflow.platform.LocalMangaContext.current
        val services = remember(context) { dev.mangaflow.MangaApplicationServices.get(context) }
        StorageManagementDialog(storageVisible, backdrop, services.library, services.repository, active,
            onDismiss = { storageVisible = false },
            onDownloads = { storageDestination = "manga"; storageVisible = false },
            onAnimeDownloads = { storageDestination = "anime"; storageVisible = false },
            onModels = { storageDestination = "models"; storageVisible = false },
            onClosed = {
                val destination = storageDestination
                storageDestination = null
                storagePresent = false
                if (active) when (destination) {
                    "anime" -> downloadsVisible = true
                    "models" -> storageModelsVisible = true
                    "manga" -> onOpenMangaDownloads()
                    else -> Unit
                }
            })
    }
    dev.mangaflow.reader.panels.PanelModelsDialog(storageModelsVisible, backdrop) { storageModelsVisible = false }
    AnimeDownloadsPanel(downloadsVisible, controller, state, backdrop,
        onDismiss = { downloadsVisible = false }, onPlay = ::playDownload)
    AnimeSourceManager(sourceManagerVisible, state, controller, backdrop,
        onDismiss = { sourceManagerVisible = false }, onBrowse = { provider ->
            if (active) {
                leaveWorkForDestination()
                directoryOpen = false
                tab = 0
                controller.selectRankingProvider(provider)
            }
        })
    val pickerSubjectId = state.detail?.subject?.id
    val pickerEpisode = sourceEpisode
    val pickerVisit = controller.relatedSourceVisit
    fun currentPickerEpisode(id: String): AnimeEpisode? {
        if (!active || !sourcesVisible || controller.relatedSourceVisit != pickerVisit ||
            pickerEpisode?.id != sourceEpisode?.id ||
            pickerEpisode != null && (pickerEpisode.id != id || pickerEpisode.subjectId != pickerSubjectId)) return null
        val live = controller.state.value.detail?.takeIf { it.subject.id == pickerSubjectId } ?: return null
        return live.episodes.firstOrNull { it.id == id && it.subjectId == live.subject.id }
    }
    AnimeSourcesPanel(sourcesVisible, state, controller, backdrop, pickerEpisode,
        overVideo = sourcesOverVideo, openCloud = sourcesStartWithCloud, panelBack = sourcePanelBack,
        recovering = playbackPhase == AnimePlayerPhase.ERROR || state.playbackTarget?.error != null,
        isPickerCurrent = { active && sourcesVisible && controller.relatedSourceVisit == pickerVisit &&
            sourceEpisode?.id == pickerEpisode?.id && sourceEpisode?.subjectId == pickerEpisode?.subjectId },
        onDismiss = ::dismissSources, onAutomaticPlay = { shown, keepSource ->
            currentPickerEpisode(shown.id)?.takeIf { it.subjectId == shown.subjectId }?.let { episode ->
                if (controller.playAutomaticFromPicker(episode, pickerVisit, pickerEpisode == null, keepSource)) dismissSources()
            }
        }, onPlaySource = { episodeId, sourceId ->
            currentPickerEpisode(episodeId)?.let { episode ->
                if (controller.playFromSource(episode.id, sourceId, episode.subjectId)) dismissSources()
            }
        }, onPlay = { episodeId, option ->
            currentPickerEpisode(episodeId)?.let { episode ->
                if (controller.playSelectedLine(episode.subjectId, episode.id, option)) dismissSources()
            }
        }, onOpenSourceWork = { chooseReference(it, true) })
    AnimeTrackingPanel(trackingVisible, state, controller, backdrop,
        onDismiss = { trackingVisible = false }, onReview = { reviewsVisible = true })
    AnimeProgressReviewPanel(reviewsVisible, state, controller, backdrop, onDismiss = { reviewsVisible = false },
        onConnect = { reviewsVisible = false; trackingVisible = true },
        onRecheck = retry@ { review ->
            if (!active || !reviewsVisible || controller.state.value.syncing) return@retry
            val subject = controller.reviewSubject(review) ?: return@retry
            if (state.detail?.subject?.id == review.subjectId && !state.detailLoading)
                controller.reviewTracking(review.providerId, review.remoteSubjectId)
            else {
                open(subject)
                recheckRequest = AnimeReviewVisit(controller.relatedSourceVisit, review)
            }
        })
    AnimeResumePanel(state.pendingPlayback, backdrop, onChoose = controller::confirmPlayback,
        onDismiss = controller::dismissPlaybackChoice)
}

@Composable
private fun PlaybackBrowseVisitEffect(
    active: Boolean,
    playing: Boolean,
    subjectId: String?,
    browseVisit: AnimePlayerBrowseVisit?,
    visitState: MutableState<AnimePlayerBrowseVisit?>,
    requestState: MutableIntState,
) {
    LaunchedEffect(active, playing, subjectId) {
        if (!active || !playing || visitState.value != null && browseVisit == null) {
            visitState.value = null
            requestState.intValue = 0
        }
    }
}

/** Measures the floating chrome without reducing the page viewport. */
@Composable
private fun AnimeHeaderViewport(header: @Composable () -> Unit, content: @Composable (Dp) -> Unit) {
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val toolbar = subcompose("header", header).single().measure(constraints.copy(minHeight = 0))
        val inset = toolbar.height.toDp()
        val body = subcompose("page") { Box(Modifier.fillMaxSize()) { content(inset) } }
            .single().measure(constraints)
        layout(body.width, body.height) {
            body.placeRelative(0, 0)
            toolbar.placeRelative(0, 0, zIndex = 1f)
        }
    }
}

/** Desktop has a permanent navigation rail, so it must not receive an empty menu surface. */
@Composable
private fun AnimeWorkspaceHeader(root: Boolean, title: String, backdrop: HazeState,
    navigationVisible: Boolean, artworkHeader: Boolean, navigation: @Composable () -> Unit,
    showTitle: Boolean, isDetail: Boolean, onInformation: (() -> Unit)?,
    selectedTab: Int, tabEnabled: Boolean, onTab: (Int) -> Unit,
    actionsWidth: Dp, controlsAlpha: () -> Float,
    quietDiscoveryInk: Boolean, actions: (@Composable () -> Unit)?) {
    val headerModifier = Modifier.windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
        .padding(horizontal = 8.dp, vertical = 2.dp)
    if (root && selectedTab >= 0 && actions != null) {
        // All discovery destinations keep this one host, including the wide featured carousel.
        // Stable geometry lets the indicator travel without moving history or the search trigger.
        val ink = rememberBrowseTabInk(animePrimaryLabels).let {
            if (quietDiscoveryInk) it.copy(compactGuardInset = DpSize(1.25.dp, 4.dp)) else it
        }
        val labelWidth = ink.ink.maxOf { it.width }
        val minimum = maxOf(44.dp, labelWidth + 8.dp) * animePrimaryLabels.size + ink.inset * 2
        BoxWithConstraints(headerModifier.fillMaxWidth().semantics { paneTitle = title }) {
            val quiet = useQuietLandscapeHeader()
            val leading = if (quiet && navigation === EdgeHostedNavigation) 6.dp else 56.dp
            val room = maxWidth - actionsWidth - leading
            // Fit a complete label and chevron between the fixed navigation and search
            // targets before asking the shared header to move the controls to row two.
            val trigger = maxOf(64.dp, labelWidth + 34.dp)
            val collapse = room < minimum && room >= trigger
            val rail = if (collapse) trigger else room.coerceIn(minimum, maxOf(minimum, 240.dp))
            val guard = if (collapse || maxWidth < minimum) ink.copy(inset = 0.dp,
                ink = listOf(DpSize(labelWidth + 18.dp, ink.ink.maxOf { it.height }))) else ink
            val centered = !quiet && maxWidth >= rail + (actionsWidth + 8.dp) * 2
            SegmentedGlassHeader(backdrop, navigation, controlsWidth = rail, actionsWidth = actionsWidth,
                controlsAlpha = controlsAlpha, quietShadow = true, actions = actions, tabInk = guard,
                centeredTabs = centered) {
                val tabs: @Composable () -> Unit = {
                    SectionTabViewport(selectedTab, animePrimaryLabels, minimum,
                        Modifier.fillMaxWidth().motionInputGate(tabEnabled), enabled = tabEnabled, choose = onTab) { width ->
                        BrowseTabs(selectedTab, animePrimaryLabels, backdrop,
                            Modifier.width(width).padding(horizontal = ink.inset), onSelect = onTab)
                    }
                }
                // Centered controls have no shared glass group. Keep their labels readable on artwork.
                if (centered) HeaderGlassSurface(backdrop, Modifier.fillMaxWidth(), quietShadow = true, ink = guard) { tabs() }
                else tabs()
            }
        }
        return
    }
    if (artworkHeader) {
        Box(headerModifier.fillMaxWidth().heightIn(min = 44.dp).semantics { paneTitle = title }) {
            HeaderGlassSurface(backdrop, Modifier.align(Alignment.CenterStart), quietShadow = true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    navigation()
                    if (showTitle) MediaDetailTitle(title, Modifier.widthIn(max = 320.dp).padding(end = 16.dp),
                        style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        enabled = onInformation != null, onOpen = { onInformation?.invoke() })
                }
            }
        }
        return
    }
    if (platformKind == PlatformKind.DESKTOP && !navigationVisible) {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
            .heightIn(min = 48.dp).padding(start = if (root) 20.dp else 8.dp, end = 8.dp)
            .semantics { paneTitle = title }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!root) navigation()
            Box(Modifier.weight(1f).graphicsLayer { alpha = controlsAlpha() }) {
                if (isDetail && showTitle) MediaDetailTitle(title, style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, enabled = onInformation != null, onOpen = { onInformation?.invoke() })
                else if (root || showTitle) DesktopPageHeading(title)
            }
            if (actions != null) Box(Modifier.graphicsLayer { alpha = controlsAlpha() }) { actions() }
        }
        return
    }
    val heading: @Composable () -> Unit = {
        if (isDetail && showTitle) MediaDetailTitle(title, style = MaterialTheme.typography.titleSmall,
            maxLines = 1, enabled = onInformation != null, onOpen = { onInformation?.invoke() })
        else if (showTitle) Text(title,
            style = if (root) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val fadingActions: @Composable () -> Unit = {
        Box(Modifier.graphicsLayer { alpha = controlsAlpha() }) { actions?.invoke() }
    }
    if (root && !navigationVisible) {
        Row(headerModifier.fillMaxWidth().heightIn(min = 44.dp).semantics { paneTitle = title }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).padding(start = 8.dp).graphicsLayer { alpha = controlsAlpha() }) { heading() }
            if (actions != null) LiquidGlassSurface(backdrop, cornerRadius = 22.dp, role = GlassSurfaceRole.NAVIGATION) {
                fadingActions()
            }
        }
    } else PageTitleHeader(title, backdrop, navigation, modifier = headerModifier,
        summary = { Box(Modifier.graphicsLayer { alpha = controlsAlpha() }) { heading() } },
        actions = if (actions == null) null else fadingActions)
}

internal fun animeSubjectSummary(subject: AnimeSubject): String =
    listOfNotNull(subject.year?.toString(), subject.episodeCount?.takeIf { it > 0 }?.let { it.toString() + " 集" })
        .joinToString(" · ").ifBlank { subject.originalTitle }
