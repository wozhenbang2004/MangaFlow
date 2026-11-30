package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.anime.*
import dev.mangaflow.anime.player.AnimePlayerPhase
import dev.mangaflow.data.SearchTarget
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.LocalWindowFullscreen
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.*
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.flow.collect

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
private data class AnimeDetailSearchOrigin(
    val subjectId: String, val query: String, val tagMode: Boolean, val tagDraft: String,
    val choosingTags: Boolean, val candidate: AnimeSourceTitle?, val tagQuery: AnimeDiscoveryQuery?,
)
private data class AnimeSourceAssociation(val title: AnimeSourceTitle, val subjectId: String)
private data class AnimeSearchOpening(val group: AnimeSearchGroup, val version: AnimeSourceTitle?)

/** Display enrichment is harmless; work/edition evidence and native ownership must stay exact. */
private fun AnimeSourceTitle.sameSearchReference(other: AnimeSourceTitle): Boolean =
    sourceId == other.sourceId && id == other.id && url == other.url && sourceRevision == other.sourceRevision &&
        title == other.title && year == other.year && episodeCount == other.episodeCount && externalIds == other.externalIds

private fun AnimeUnifiedSearchState.currentReferences(group: AnimeSearchGroup): List<AnimeSourceTitle> {
    val live = sources.associateBy { it.providerId }
    // Source rows can already contain new artwork or a rating while the background group still holds the displayed row.
    return group.sources.mapNotNull { shown -> live[shown.sourceId]?.items?.singleOrNull { it.sameSearchReference(shown) } }
}

internal enum class AnimeWorkspaceDestination(val label: String, val icon: ImageVector) {
    HOME("发现", Icons.Outlined.Explore), LIBRARY("追番", Icons.Outlined.Bookmarks),
    HISTORY("观看历史", Icons.Outlined.History), RANKING("榜单", Icons.Outlined.Leaderboard),
    SEASON("新番", Icons.Outlined.NewReleases), CALENDAR("放送", Icons.Outlined.CalendarMonth),
    GENRES("标签", Icons.AutoMirrored.Outlined.Label), DIRECTORY("片源目录", Icons.Outlined.Public),
    DOWNLOADS("离线下载", Icons.Outlined.DownloadForOffline), TRACKING("追番账号", Icons.Outlined.AccountCircle),
    SOURCES("管理片源", Icons.Outlined.Tune),
}
private val animePrimaryDestinations = listOf(AnimeWorkspaceDestination.HOME, AnimeWorkspaceDestination.CALENDAR)
    .map { GlassTabChoice(it.label, it.icon) }
private val animePrimaryLabels = animePrimaryDestinations.map(GlassTabChoice::label)
private val animePrimaryTypeSize = 13.sp

private val animeBrowseRoutes = listOf(
    AnimeWorkspaceDestination.HOME, AnimeWorkspaceDestination.CALENDAR, AnimeWorkspaceDestination.RANKING,
    AnimeWorkspaceDestination.LIBRARY, AnimeWorkspaceDestination.HISTORY, AnimeWorkspaceDestination.DIRECTORY,
)
private val animeBrowseTabs = animeBrowseRoutes.map {
    GlassTabChoice(when (it) {
        AnimeWorkspaceDestination.HISTORY -> "历史"
        AnimeWorkspaceDestination.DIRECTORY -> "片源"
        else -> it.label
    }, it.icon)
}

private enum class AnimeWorkspacePage(val discovery: AnimeDiscoveryTab? = null) {
    HOME(AnimeDiscoveryTab.HOME), SEASON(AnimeDiscoveryTab.SEASON),
    CALENDAR(AnimeDiscoveryTab.CALENDAR), RANKING(AnimeDiscoveryTab.RANKING),
    LIBRARY,
}
private enum class AnimeWorkspacePane { DISCOVERY, DIRECTORY, LIBRARY }
private fun AnimeDiscoveryTab.isBroadcastTab(): Boolean =
    this == AnimeDiscoveryTab.CALENDAR || this == AnimeDiscoveryTab.SEASON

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
    onArtworkVisibility: (Boolean) -> Unit = {},
    onBrowseRoutesVisible: (Boolean) -> Unit = {},
) {
    AnimeRatingHost(controller, backdrop, active,
        listOf(navigationRequest, searchRequest, backRequest, requestedDestination)) {
        AnimeWorkspaceContent(controller, backdrop, navigation, navigationVisible, modifier, active,
            searchRequest, backRequest, browseRequest, onBrowseRequestConsumed, onPlaybackVisibility,
            requestedDestination, navigationRequest, onDestinationChange, onOpenMangaDownloads, onNestedBackChange,
            homeResumeId, onHomeResumeConsumed, onArtworkVisibility, onBrowseRoutesVisible)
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
    onArtworkVisibility: (Boolean) -> Unit = {},
    onBrowseRoutesVisible: (Boolean) -> Unit = {},
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val playbackPhase by controller.playbackPhase.collectAsStateWithLifecycle()
    val sourceBrowseState by controller.sourceBrowse.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var directoryOpen by rememberSaveable { mutableStateOf(false) }
    var discoveryCatalogue by rememberSaveable { mutableStateOf(false) }
    var discoveryStagePresent by remember(controller) { mutableStateOf(false) }
    var lastBroadcastTab by rememberSaveable { mutableStateOf(AnimeDiscoveryTab.CALENDAR.name) }
    var consumedNavigationRequest by rememberSaveable { mutableIntStateOf(0) }
    var handledHomeResumeRequest by rememberSaveable { mutableIntStateOf(0) }
    val page = if (tab == 1) AnimeWorkspacePage.LIBRARY else
        AnimeWorkspacePage.entries.firstOrNull { it.discovery == state.discoveryTab } ?: AnimeWorkspacePage.HOME
    val pane = when {
        directoryOpen -> AnimeWorkspacePane.DIRECTORY
        tab == 1 -> AnimeWorkspacePane.LIBRARY
        else -> AnimeWorkspacePane.DISCOVERY
    }
    val discoveryScrolls = remember { AnimeDiscoveryScrolls() }
    val libraryScroll = rememberLazyListState()
    val historyScroll = rememberLazyListState()
    val libraryViewState = rememberAnimeLibraryViewState()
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
    val directoryDetailOpen = directoryOpen && sourceBrowseState.selectedTitle != null
    val detailState = rememberSaveableStateHolder()
    val detailInspectorBack = remember { mutableStateMapOf<String, () -> Unit>() }
    val detailScrolls = remember { mutableMapOf<String, LazyListState>() }
    val detailHistory = remember(controller) { mutableStateListOf<AnimeDetailVisit>() }
    val searchScroll = rememberLazyListState()
    val search by controller.searchState.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(controller.searchState.value.query) }
    var tagSearchMode by rememberSaveable { mutableStateOf(false) }
    var tagDraft by rememberSaveable { mutableStateOf("") }
    var tagChoicesOpen by rememberSaveable { mutableStateOf(false) }
    var consumedSearchRequest by rememberSaveable { mutableIntStateOf(0) }
    var consumedBackRequest by rememberSaveable { mutableIntStateOf(0) }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var followSearchStart by rememberSaveable { mutableStateOf(true) }
    var returnToSearch by rememberSaveable { mutableStateOf(false) }
    var focusSearchInput by rememberSaveable { mutableStateOf(true) }
    var searchPresent by remember { mutableStateOf(false) }
    var searchForeground by remember { mutableStateOf<State<Float>?>(null) }
    var sourcesVisible by remember { mutableStateOf(false) }
    var sourcesOverVideo by remember { mutableStateOf(false) }
    var sourceManagerVisible by remember { mutableStateOf(false) }
    var downloadsVisible by remember { mutableStateOf(false) }
    var storageVisible by remember { mutableStateOf(false) }
    var storagePresent by remember { mutableStateOf(false) }
    var storageModelsVisible by remember { mutableStateOf(false) }
    var storageDestination by remember { mutableStateOf<String?>(null) }
    var browseCandidate by remember { mutableStateOf<AnimeSourceTitle?>(null) }
    var detailSearchOrigin by remember(controller) { mutableStateOf<AnimeDetailSearchOrigin?>(null) }
    var pendingSearchRestore by remember(controller) { mutableStateOf<AnimeDetailSearchOrigin?>(null) }
    val tagSearch = tagSearchMode && browseCandidate == null
    val choosingTags = tagChoicesOpen || tagDraft.isNotBlank()
    var searchVersionChoice by remember { mutableStateOf<AnimeSearchGroup?>(null) }
    var searchProgressVisible by remember(active, searchExpanded, search.query, search.indexOnly, search.catalogProvider) {
        mutableStateOf(false)
    }
    var pendingAssociation by remember { mutableStateOf<AnimeSourceAssociation?>(null) }
    var sourceEpisode by remember { mutableStateOf<AnimeEpisode?>(null) }
    var trackingVisible by remember { mutableStateOf(false) }
    var reviewsVisible by remember { mutableStateOf(false) }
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
    var recheckRequest by remember { mutableStateOf<AnimeTrackingReview?>(null) }
    val playing = state.playbackTarget != null || state.resolving ||
        playbackPhase != AnimePlayerPhase.IDLE && playbackPhase != AnimePlayerPhase.RELEASED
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
        state.detail != null || state.detailLoading || state.detailError != null ->
            AnimeRoute("detail:" + (state.detail?.subject?.id ?: openingSubject?.id.orEmpty()), 1, state, detailHistory.size)
        else -> AnimeRoute("home", 0)
    }
    val searchingDetail = route.depth == 1 && detailSearchOrigin?.subjectId == state.detail?.subject?.id &&
        detailSearchOrigin != null
    val searchRouteActive = route.depth == 0 || searchingDetail
    val overlayVisible = downloadsVisible || sourcesVisible || sourceManagerVisible || trackingVisible || reviewsVisible ||
        storagePresent || storageModelsVisible || ratingUi.obscured || actionSubject != null ||
        searchVersionChoice != null || searchProgressVisible || state.pendingPlayback != null
    val discoveryScene = discoveryStagePresent && route.depth == 0 && baseDestination == AnimeWorkspaceDestination.HOME &&
        !discoveryCatalogue && !directoryDetailOpen
    val artworkVisible = active && discoveryScene && !playing && !overlayVisible && !searchExpanded && !searchPresent
    val reportArtworkVisibility by rememberUpdatedState(onArtworkVisibility)
    LaunchedEffect(artworkVisible) { reportArtworkVisibility(artworkVisible) }
    DisposableEffect(controller) { onDispose { reportArtworkVisibility(false) } }
    val displayedDestination = when {
        sourceManagerVisible -> AnimeWorkspaceDestination.SOURCES
        downloadsVisible -> AnimeWorkspaceDestination.DOWNLOADS
        trackingVisible -> AnimeWorkspaceDestination.TRACKING
        else -> baseDestination
    }
    val currentDestinationChange by rememberUpdatedState(onDestinationChange)
    val nestedBackChange by rememberUpdatedState(onNestedBackChange)
    val catalogueBack = route.depth == 0 && baseDestination == AnimeWorkspaceDestination.HOME && discoveryCatalogue
    val localSurface = route.depth > 0 || directoryDetailOpen || overlayVisible || searchExpanded || searchPresent
    val nestedBack = active && (localSurface || catalogueBack)
    SideEffect { if (active) onBrowseRoutesVisible(!localSurface) }
    LaunchedEffect(nestedBack) { nestedBackChange(nestedBack) }
    DisposableEffect(controller) { onDispose { nestedBackChange(false) } }
    LaunchedEffect(active, displayedDestination, navigationRequest, consumedNavigationRequest) {
        if (active && navigationRequest == consumedNavigationRequest) currentDestinationChange(displayedDestination)
    }
    val rootActive = active && route.depth == 0 && !searchPresent && !overlayVisible
    LaunchedEffect(active, route.key, page, directoryOpen) {
        searchVersionChoice = null
        searchProgressVisible = false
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
    val discoveryVisible = rootActive && !searchExpanded && pane == AnimeWorkspacePane.DISCOVERY
    val tagResultsVisible = active && searchRouteActive && searchExpanded && tagSearch && !choosingTags &&
        !overlayVisible
    DisposableEffect(controller, discoveryVisible, tagResultsVisible) {
        if (discoveryVisible || tagResultsVisible) controller.setDiscoveryVisible(discoveryVisible, showTags = tagResultsVisible)
        onDispose { if (discoveryVisible || tagResultsVisible) controller.setDiscoveryVisible(false) }
    }
    LaunchedEffect(controller, directoryOpen) {
        if (directoryOpen) controller.sourceBrowse.activate()
    }
    LaunchedEffect(browseRequest) {
        if (browseRequest != 0) {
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
            if (platformKind == PlatformKind.DESKTOP && (playing || live.resolving || live.playbackTarget != null ||
                    livePhase != AnimePlayerPhase.IDLE && livePhase != AnimePlayerPhase.RELEASED)) {
                // Desktop search can browse beside the same video; it must not close it.
                playbackBrowseRequest = searchRequest
                return@LaunchedEffect
            }
            layoutFullscreen = false
            controller.closePlayback()
            controller.closeDetail()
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
        layoutFullscreen = false
        playbackBrowseVisit = null
        playbackBrowseRequest = 0
        controller.closePlayback()
    }
    fun submitSearch(term: String) {
        val next = term.trim()
        val matchingReference = browseCandidate != null
        val provider = if (matchingReference) AnimeDiscoveryProvider.BANGUMI else AnimeDiscoveryProvider.DOUBAN
        val previous = controller.searchState.value
        if (previous.query != next || previous.indexOnly != matchingReference || previous.catalogProvider != provider) {
            followSearchStart = true
            searchScroll.requestScrollToItem(0)
        }
        controller.search(next, indexOnly = matchingReference, provider = provider)
    }
    fun openTagSearch() {
        tagSearchMode = true
        focusSearchInput = false
        searchExpanded = true
    }
    fun closeSearch() {
        searchExpanded = false
        focusSearchInput = false
        val origin = detailSearchOrigin
        if (origin != null) {
            pendingSearchRestore = origin
            detailSearchOrigin = null
        } else browseCandidate = null
    }
    // Keep the tag results intact through the shell's exit, then restore the outer search.
    LaunchedEffect(searchPresent, searchExpanded, pendingSearchRestore) {
        val previous = pendingSearchRestore
        if (!searchPresent && !searchExpanded && previous != null) {
            pendingSearchRestore = null
            query = previous.query
            tagSearchMode = previous.tagMode
            tagDraft = previous.tagDraft
            tagChoicesOpen = previous.choosingTags
            browseCandidate = previous.candidate
            previous.tagQuery?.let(controller::configureDiscoveryTags)
        }
    }
    fun openDetailTagSearch(subjectId: String, next: AnimeDiscoveryQuery) {
        if (!active || playing || controller.state.value.detail?.subject?.id != subjectId) return
        val previous = controller.state.value.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.GENRES)]?.query
        if (detailSearchOrigin == null) detailSearchOrigin = AnimeDetailSearchOrigin(subjectId, query,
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
    fun beginDetailNavigation() {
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
        }
        layoutFullscreen = false
        searchExpanded = false
    }
    fun open(subject: AnimeSubject) {
        if (pendingAssociation?.subjectId != subject.id) pendingAssociation = null
        beginDetailNavigation()
        openingSubject = subject
        controller.open(subject)
    }
    fun openRelated(subject: AnimeSubject) {
        val latest = controller.state.value
        val current = latest.detail ?: return
        if (current.subject.id == subject.id) return
        detailHistory += AnimeDetailVisit(current, latest.related, latest.groupSourceCandidates, latest.detailScores)
        open(subject)
    }
    fun openSourceRelated(request: AnimeRelatedSourceRequest, title: AnimeSourceTitle) {
        if (!active || !controller.canOpenDetailSourceRelated(request, title)) return
        val latest = controller.state.value
        val current = latest.detail?.takeIf { it.subject.id == request.subjectId } ?: return
        detailHistory += AnimeDetailVisit(current, latest.related, latest.groupSourceCandidates, latest.detailScores)
        pendingAssociation = null
        browseCandidate = null
        beginDetailNavigation()
        openingSubject = controller.sourceSubject(title)
        controller.openSourceTitle(title)
    }
    fun returnFromDetail() {
        pendingAssociation = null
        if (detailHistory.isNotEmpty()) {
            val previous = detailHistory.removeAt(detailHistory.lastIndex)
            openingSubject = previous.detail.subject
            controller.returnToVisitedDetail(previous.detail, previous.related, previous.candidates, previous.scores)
            previous.tagQuery?.let { openDetailTagSearch(previous.detail.subject.id, it) }
            val candidates = controller.searchState.value.groups
                .firstOrNull { returnToSearch && it.subject?.id == previous.detail.subject.id }?.sources.orEmpty()
            if (candidates.isNotEmpty()) controller.stageSearchCandidates(previous.detail.subject.id, candidates)
        } else {
            openingSubject = null
            openingSearch = null
            controller.closeDetail()
            if (returnToSearch) {
                focusSearchInput = false
                searchExpanded = true
                if (!tagSearchMode || browseCandidate != null) {
                    val current = controller.searchState.value
                    val indexOnly = browseCandidate != null
                    val provider = if (indexOnly) AnimeDiscoveryProvider.BANGUMI else AnimeDiscoveryProvider.DOUBAN
                    if (query.isNotBlank() && (current.query != query.trim() || current.indexOnly != indexOnly ||
                            current.catalogProvider != provider)) submitSearch(query)
                }
            }
            returnToSearch = false
        }
    }
    fun resume(entry: AnimeLibraryEntry) {
        pendingAssociation = null
        browseCandidate = null
        beginDetailNavigation()
        openingSubject = entry.subject
        controller.resume(entry.subject.id)
    }
    fun resumeEpisode(entry: AnimeLibraryEntry, progress: AnimeWatchProgress) {
        pendingAssociation = null
        browseCandidate = null
        beginDetailNavigation()
        openingSubject = entry.subject
        controller.resumeEpisode(entry.subject.id, progress.episodeId)
    }
    fun showWorkActions(subject: AnimeSubject) {
        if (!active || !searchRouteActive || actionSubject != null) return
        focusSearchInput = false
        pendingWorkAction = null
        actionSubject = subject
    }
    fun completeWorkActions() {
        val subject = actionSubject
        val action = pendingWorkAction
        actionSubject = null
        pendingWorkAction = null
        if (!active || !searchRouteActive || subject == null || action == null) return
        when (action) {
            AnimeWorkAction.OPEN -> open(subject)
            AnimeWorkAction.FOLLOW -> controller.setFollowed(subject, true)
            AnimeWorkAction.UNFOLLOW -> controller.setFollowed(subject, false)
            AnimeWorkAction.RATINGS -> ratingUi.open(AnimeRatingRequest(subject.id, subject.title, subject,
                animeSubjectRatingSeeds(subject)))
        }
    }
    fun playDownload(selection: AnimeDownloadSelection) {
        downloadsVisible = false
        beginDetailNavigation()
        pendingAssociation = null
        browseCandidate = null
        openingSubject = controller.downloads.state.value.entries.firstOrNull { it.id == selection.downloadId }?.subject
        when {
            selection.originalOnly -> controller.playOriginalDownload(selection.downloadId)
            selection.versionId != null -> controller.playEnhancedDownload(selection.downloadId, selection.versionId)
            else -> controller.playDownload(selection.downloadId)
        }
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
        query = title.title
        submitSearch(title.title)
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
    fun openSearchResult(visibleGroup: AnimeSearchGroup, chosenVersion: AnimeSourceTitle? = null) {
        if (!active || !searchExpanded || !searchRouteActive) return
        val current = controller.searchState.value
        if (current.query != query.trim() || current.indexOnly != (browseCandidate != null)) return
        val matched = when {
            chosenVersion != null -> current.groups.singleOrNull { group ->
                group.sources.any { it.sameSearchReference(chosenVersion) }
            }
            visibleGroup.subject != null -> current.groups.firstOrNull { it.subject?.id == visibleGroup.subject.id }
            else -> current.groups.firstOrNull { it.key == visibleGroup.key && it.sources.any { source ->
                visibleGroup.sources.any { source.sameSearchReference(it) }
            } }
        } ?: return
        val group = matched.copy(sources = current.currentReferences(matched))
        pendingAssociation = null
        if (current.indexOnly) {
            group.subject?.let(::open)
            return
        }
        val version = chosenVersion?.let { chosen ->
            controller.currentVideoCandidates(group.sources).firstOrNull { it.sameSearchReference(chosen) } ?: return
        }
        // Keep an explicitly chosen native version even if metadata arrived while the picker was closing.
        val requestedGroup = if (version == null) group else group.copy(subject = null)
        val primary = version ?: controller.searchOpeningReference(requestedGroup)
        val subject = primary?.let(controller::sourceSubject) ?: requestedGroup.subject
        if (subject == null) {
            if (controller.currentVideoCandidates(group.sources).isNotEmpty()) {
                focusSearchInput = false
                searchVersionChoice = group
            }
            return
        }
        beginDetailNavigation()
        openingSubject = subject
        openingSearch = AnimeSearchOpening(requestedGroup, primary)
        controller.openSearchGroup(requestedGroup, preferredReference = primary)
    }
    fun dismissSources() {
        sourcesVisible = false
        controller.dismissSourcePreview()
    }
    fun showSources(episode: AnimeEpisode? = null) {
        controller.cancelPendingResume()
        sourceEpisode = episode
        sourcesOverVideo = playing
        sourcesVisible = true
    }
    fun requestPlayback(episode: AnimeEpisode, option: AnimeEpisodeOption?) {
        if (option == null && controller.episodeAvailability(episode.id) == AnimeEpisodeAvailability.UPCOMING) {
            showSources(episode)
            return
        }
        controller.dismissNotice()
        controller.play(episode.id, option)
    }
    fun openDirectory(sourceId: String? = null) {
        controller.sourceBrowse.activate(sourceId)
        directoryOpen = true
    }
    fun selectDiscovery(destination: AnimeDiscoveryTab) {
        if (destination == AnimeDiscoveryTab.GENRES) { openTagSearch(); return }
        val current = controller.state.value.discoveryTab
        if (destination.isBroadcastTab()) lastBroadcastTab = destination.name
        else if (current.isBroadcastTab()) lastBroadcastTab = current.name
        directoryOpen = false
        tab = 0
        controller.selectDiscoveryTab(destination)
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
    fun returnFromDirectory() {
        if (controller.sourceBrowse.state.value.selectedTitle != null) controller.sourceBrowse.closeTitle()
        else directoryOpen = false
    }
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
            sourcesVisible -> dismissSources()
            trackingVisible -> trackingVisible = false
            actionSubject != null -> { actionSubject = null; pendingWorkAction = null }
            searchVersionChoice != null -> searchVersionChoice = null
            searchProgressVisible -> searchProgressVisible = false
            searchExpanded -> closeSearch()
            searchPresent || pendingSearchRestore != null -> Unit
            playing && playerFullscreen -> setPlayerFullscreen(false)
            liveBrowse != null -> if (!liveBrowse.returnToResults()) closePlaybackBrowse(liveBrowse)
            playing -> closePlayback()
            route.depth == 1 -> detailInspectorBack[route.key]?.invoke() ?: returnFromDetail()
            directoryOpen -> returnFromDirectory()
            catalogueBack -> discoveryCatalogue = false
            baseDestination != AnimeWorkspaceDestination.HOME -> selectDiscovery(AnimeDiscoveryTab.HOME)
        }
    }

    fun leaveWorkForDestination() {
        layoutFullscreen = false
        controller.closeDetail()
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
                libraryViewState.filter = if (destination == AnimeWorkspaceDestination.HISTORY) 2 else 1
            }
            AnimeWorkspaceDestination.HOME -> {
                discoveryCatalogue = false
                selectDiscovery(AnimeDiscoveryTab.HOME)
            }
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
            return@LaunchedEffect
        }
        leaveWorkForDestination()
        openBrowseRoute(requestedDestination)
    }

    // A Home tile is an explicit resume, not a second player or a detail link. Wait for the
    // destination reset above: otherwise it can close the newly resumed work.
    val homeResumeReady = rootActive && !searchExpanded &&
        requestedDestination == AnimeWorkspaceDestination.HOME && displayedDestination == AnimeWorkspaceDestination.HOME &&
        navigationRequest != 0 && navigationRequest == consumedNavigationRequest &&
        searchRequest == consumedSearchRequest && backRequest == consumedBackRequest
    val homeContext = LocalMangaContext.current
    val consumeHomeResume by rememberUpdatedState(onHomeResumeConsumed)
    LaunchedEffect(controller, homeContext, navigationRequest, homeResumeId, homeResumeReady) {
        val subjectId = homeResumeId?.takeIf(String::isNotBlank) ?: return@LaunchedEffect
        if (!homeResumeReady || handledHomeResumeRequest == navigationRequest) return@LaunchedEffect
        handledHomeResumeRequest = navigationRequest
        consumeHomeResume()
        val live = controller.state.value
        val phase = controller.playbackPhase.value
        if (live.detail != null || live.detailLoading || live.detailError != null || live.resolving ||
            live.playbackTarget != null || phase != AnimePlayerPhase.IDLE && phase != AnimePlayerPhase.RELEASED) return@LaunchedEffect

        // Re-read the same loaded library used by the controller, not the Home card's old checkpoint.
        val library = AnimeLibraryStore.get(homeContext).loadedReadableSnapshot()
        val entry = library?.entries?.get(subjectId)
        val progress = entry?.resume
        if (library != null && entry != null && progress != null && entry.subject.id == subjectId &&
            progress.belongsToWatchHistory(subjectId) && progress.updatedAt > (library.clearedHistoryAt[subjectId] ?: -1L) &&
            progress.updatedAt > (library.dismissedResume[subjectId] ?: -1L)) {
            resume(entry)
        } else {
            selectLibrary(history = true)
            PlatformNotices.show("上次观看记录暂不可用，已打开观看历史。")
        }
    }

    LaunchedEffect(backRequest, active) {
        if (active && backRequest != consumedBackRequest) { consumedBackRequest = backRequest; back() }
    }
    LaunchedEffect(state.detail, state.detailLoading, state.detailError, recheckRequest) {
        val review = recheckRequest
        if (review != null && state.detail?.subject?.id == review.subjectId && !state.detailLoading) {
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

    val canGoBack = route.depth > 0 || baseDestination != AnimeWorkspaceDestination.HOME || catalogueBack
    MotionBackHandler(active && canGoBack && !overlayVisible && !searchExpanded && !searchPresent,
        state = null, onBack = ::back)

    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            MotionTabContent(selected = route, contentKey = { it.key }, order = { it.depth + it.relatedDepth },
                modifier = Modifier.fillMaxSize()) { shown ->
                if (shown.depth == 2) {
                    AnimePlayerPane(controller, state, backdrop,
                        active = active && shown.key == route.key, fullscreen = playerFullscreen,
                        onFullscreenChange = ::setPlayerFullscreen,
                        obscured = overlayVisible || state.pendingPlayback != null,
                        onBack = ::closePlayback,
                        onRetry = controller::retryPlayback,
                        onKeepPlayback = controller::cancelPlaybackResolution,
                        onRestorePlayback = controller::restorePreviousPlayback,
                        onPlayDownload = ::playDownload,
                        onSources = ::showSources,
                        onEpisode = { requestPlayback(it, null) }, modifier = Modifier.fillMaxSize(),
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
                    val shownState = shown.detailState
                    val shownDetail = shownState?.detail
                    var heroCollapsed by remember(shown.key) { mutableStateOf(false) }
                    val window = LocalMangaWindow.current
                    val showBrowseRoutes = platformKind == PlatformKind.ANDROID && useLandscapeDestinationTabs() &&
                        shown.depth == 0 && !directoryDetailOpen && !(baseDestination == AnimeWorkspaceDestination.HOME && discoveryCatalogue)
                    val libraryHeader = !showBrowseRoutes && shown.depth == 0 && pane == AnimeWorkspacePane.LIBRARY &&
                        window.width > window.height * 1.1f && window.width >= 500.dp * window.fontScale.coerceIn(1f, 1.35f)
                    AnimeHeaderViewport(header = {
                        if (showBrowseRoutes) {
                            AnimeBrowseRouteHeader(baseDestination, rootActive && !searchExpanded && shown.key == route.key,
                                overArtwork = shown.key == route.key && discoveryScene,
                                navigation = navigation.takeIf { navigationVisible },
                                onSelect = ::openBrowseRoute, onDownloads = { downloadsVisible = true },
                                contentAlpha = { 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f) })
                        } else if (libraryHeader) Spacer(Modifier.size(0.dp)) else BoxWithConstraints(Modifier.fillMaxWidth()
                            .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Horizontal))) {
                            val fromBroadcast = baseDestination == AnimeWorkspaceDestination.CALENDAR
                            val rankingPage = shown.depth == 0 && baseDestination == AnimeWorkspaceDestination.RANKING
                            val cataloguePage = shown.depth == 0 && baseDestination == AnimeWorkspaceDestination.HOME && discoveryCatalogue
                            val workspaceTabs = shown.depth == 0 && !cataloguePage &&
                                (baseDestination == AnimeWorkspaceDestination.HOME || fromBroadcast)
                            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                            val compactHeader = useQuietLandscapeHeader() && maxWidth >= 272.dp
                            val iconHeader = useLandscapeDestinationTabs()
                            val actionsWidth = 44.dp // The overlaid search trigger owns this slot.
                            val headerRoom = maxWidth - 16.dp - actionsWidth - if (navigationVisible) 56.dp else 6.dp
                            val tabsWidth = if (iconHeader) minOf(headerRoom.coerceAtLeast(0.dp), destinationTabsWidth(animePrimaryLabels))
                                else headerRoom.coerceIn(112.dp * fontScale, 184.dp * fontScale)
                            val sceneHeader = shown.key == route.key && discoveryScene
                            val wideHeader = maxWidth >= 490.dp && maxHeight >= 198.dp && maxWidth >= maxHeight * 1.14f
                            val discoveryHeader = wideHeader && shown.depth == 0 && !cataloguePage &&
                                baseDestination == AnimeWorkspaceDestination.HOME && !directoryDetailOpen
                            val artworkHeader = discoveryHeader || wideHeader && shownDetail != null
                            val desktopBar = platformKind == PlatformKind.DESKTOP && !navigationVisible && !artworkHeader
                            val stackDesktopTabs = workspaceTabs && !navigationVisible &&
                                (headerRoom < tabsWidth || desktopBar && headerRoom < tabsWidth + 100.dp * fontScale)
                            val controlsAlpha = {
                                1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f)
                            }
                            val returnLabel = when {
                                shown.depth == 1 && detailInspectorBack.containsKey(shown.key) -> "返回作品封面"
                                shown.depth == 0 && directoryDetailOpen -> "返回片源目录"
                                cataloguePage -> "返回发现"
                                rankingPage -> "返回发现"
                                shown.relatedDepth > 0 && detailHistory.lastOrNull()?.tagQuery != null -> "返回标签结果"
                                shown.relatedDepth > 0 -> "返回上一部番剧"
                                returnToSearch -> "返回搜索结果"
                                else -> "返回${baseDestination.label}"
                            }
                            val primaryTabs: @Composable () -> Unit = {
                                val select: (Int) -> Unit = { index ->
                                    if (rootActive) when (index) {
                                        0 -> { discoveryCatalogue = false; selectDiscovery(AnimeDiscoveryTab.HOME) }
                                        1 -> selectBroadcast()
                                        else -> Unit
                                    }
                                }
                                if (iconHeader) {
                                    val colors = MaterialTheme.colorScheme
                                    AnimeDestinationRail(animePrimaryDestinations, if (fromBroadcast) 1 else 0, rootActive, select,
                                        foreground = if (sceneHeader) AnimeStageInk else colors.onSurface,
                                        muted = if (sceneHeader) AnimeStageInk.copy(alpha = .72f) else colors.onSurfaceVariant,
                                        solidGround = if (sceneHeader) AnimeStageGround else colors.surface)
                                } else BrowseTabs(if (fromBroadcast) 1 else 0, animePrimaryLabels, backdrop,
                                    Modifier.motionInputGate(rootActive), fontSize = animePrimaryTypeSize,
                                    overArtwork = sceneHeader, onSelect = select)
                            }
                            Column {
                                AnimeWorkspaceHeader(root = shown.depth == 0 && !directoryDetailOpen && !rankingPage && !cataloguePage,
                                    title = if (shown.depth == 0) (if (directoryDetailOpen) sourceBrowseState.selectedTitle?.title.orEmpty()
                                        else if (cataloguePage) "番剧目录"
                                        else if (desktopBar) (if (workspaceTabs) "番剧" else baseDestination.label)
                                        else "番剧 · ${baseDestination.label}") else
                                        shownDetail?.subject?.title ?: openingSubject?.title ?: "番剧详情",
                                    backdrop = backdrop, navigationVisible = navigationVisible, artworkHeader = artworkHeader,
                                    sceneHeader = sceneHeader, compact = compactHeader,
                                    primary = primaryTabs.takeIf { workspaceTabs && !stackDesktopTabs },
                                    showTitle = (shownDetail == null || heroCollapsed) && !(compactHeader && shown.depth == 0 &&
                                        pane == AnimeWorkspacePane.LIBRARY),
                                    tabsWidth = tabsWidth, actionsWidth = actionsWidth, controlsAlpha = controlsAlpha,
                                    navigation = {
                                        if (shown.depth == 0 && !directoryDetailOpen && !rankingPage && !cataloguePage) navigation()
                                        else MotionIconButton(onClick = {
                                            when {
                                                cataloguePage -> if (rootActive) discoveryCatalogue = false
                                                rankingPage -> if (rootActive) selectDiscovery(AnimeDiscoveryTab.HOME)
                                                shown.depth == 0 -> returnFromDirectory()
                                                else -> back()
                                            }
                                        }, enabled = active && shown.key == route.key && !searchExpanded && !searchPresent &&
                                            !overlayVisible && (!(rankingPage || cataloguePage) || rootActive),
                                            modifier = Modifier.size(44.dp), tooltip = returnLabel) {
                                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, returnLabel,
                                                Modifier.size(if (compactHeader) 17.dp else 20.dp))
                                        }
                                    },
                                    actions = if (shown.depth != 0 || directoryDetailOpen) null else ({
                                        Spacer(Modifier.size(actionsWidth))
                                    }))
                                if (stackDesktopTabs && desktopBar) Box(Modifier.fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surface).padding(horizontal = 20.dp)
                                    .graphicsLayer { alpha = controlsAlpha() }) { primaryTabs() }
                                else if (stackDesktopTabs) HeaderGlassSurface(backdrop,
                                    Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                                        .graphicsLayer { alpha = controlsAlpha() },
                                    quietShadow = true, ink = rememberBrowseTabInk(animePrimaryLabels, animePrimaryTypeSize, 0.dp)) {
                                    primaryTabs()
                                }
                            }
                        }
                    }) { headerInset ->
                        if (shown.depth == 0) {
                            MotionTabContent(pane, Modifier.fillMaxSize().motionInputGate(rootActive),
                                contentKey = { it }, order = { it.ordinal }) { shownPane ->
                                val paneActive = rootActive && shownPane == pane
                                when (shownPane) {
                                    AnimeWorkspacePane.DISCOVERY -> AnimeDiscovery(state, controller, backdrop, discoveryScrolls,
                                        onOpenItem = ::openDiscoveryItem,
                                        onManage = ::showWorkActions, active = paneActive,
                                        onResume = ::resume,
                                        catalogueVisible = discoveryCatalogue,
                                        onOpenCatalogue = { if (paneActive) discoveryCatalogue = true },
                                        onStagePresence = { discoveryStagePresent = it },
                                        onOpenRanking = { if (paneActive) selectDiscovery(AnimeDiscoveryTab.RANKING) },
                                        contentTopPadding = headerInset,
                                        contentBottomPadding = 32.dp + screenFitContentInsets().asPaddingValues().calculateBottomPadding())
                                    AnimeWorkspacePane.DIRECTORY -> Box(Modifier.fillMaxSize()
                                        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Horizontal))
                                        .padding(top = headerInset).mangaHazeSource(backdrop)) {
                                        AnimeSourceBrowsePane(controller, backdrop, discoveryScrolls,
                                            columns = state.discoveryColumns, active = paneActive,
                                            onChooseTitle = ::chooseReference, contentBottomPadding = 24.dp)
                                    }
                                    AnimeWorkspacePane.LIBRARY -> Box(Modifier.fillMaxSize()
                                        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Horizontal))
                                        .padding(top = headerInset)) {
                                        AnimeLibrary(state,
                                            if (libraryViewState.filter == 2) historyScroll else libraryScroll, controller, backdrop,
                                            onOpen = ::open, onResume = ::resume,
                                            onResumeEpisode = ::resumeEpisode,
                                            onDiscover = { tab = 0; controller.selectDiscoveryTab(AnimeDiscoveryTab.HOME) },
                                            onReview = { reviewsVisible = true }, viewState = libraryViewState,
                                            active = paneActive, contentBottomPadding = 24.dp,
                                            inlineHeader = libraryHeader, historyInWorkspaceHeader = showBrowseRoutes,
                                            navigation = navigation.takeIf { libraryHeader && navigationVisible })
                                    }
                                }
                            }
                        } else if (shownState != null && shownDetail != null) {
                            Box(Modifier.fillMaxSize()) {
                                detailState.SaveableStateProvider(shown.key) {
                                    AnimeDetailPane(shownDetail, shownState, controller, backdrop,
                                        remember(shownDetail.subject.id) {
                                            detailScrolls.getOrPut(shownDetail.subject.id) { LazyListState() }
                                        },
                                        onPlay = { requestPlayback(it, null) }, onOpenRelated = ::openRelated,
                                        onTag = { owner, label -> searchDetailTag(shownDetail.subject.id, owner, label) },
                                        onOpenSourceRelated = ::openSourceRelated, onSources = ::showSources,
                                        onTracking = { trackingVisible = true }, modifier = Modifier.fillMaxSize(),
                                        onInspectorBack = { dismiss ->
                                            if (dismiss == null) detailInspectorBack.remove(shown.key)
                                            else detailInspectorBack[shown.key] = dismiss
                                        },
                                        onHeroCollapsed = { heroCollapsed = it }, contentTopPadding = headerInset,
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
            val window = LocalMangaWindow.current
            val compactSearchWorkspace = platformKind == PlatformKind.ANDROID && isCompactLandscapeViewport(window.width, window.height)
            if (!playing && (route.depth == 0 && !directoryDetailOpen || searchExpanded || searchPresent)) ExpandingSearchBar(
                expanded = searchExpanded, query = if (tagSearch) tagDraft else query,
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
                onQuery = { if (tagSearch) { tagDraft = it.take(80); tagChoicesOpen = true } else query = it },
                onSearch = {
                    if (tagSearch) {
                        val current = controller.state.value.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.GENRES)]?.query
                            ?: AnimeDiscoveryQuery(provider = AnimeDiscoveryProvider.DOUBAN)
                        animeDiscoveryTagInput(current.provider, tagDraft)?.let { applyTagQuery(current.withTags(current.selectedTags + it)) }
                    } else submitSearch(query)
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
                landscapeWorkspace = compactSearchWorkspace,
                collapsedTriggerInk = AnimeStageInk.takeIf { discoveryScene },
                showEmptyResults = true, focusInputOnExpand = focusSearchInput,
                modifier = Modifier.fillMaxSize()
                    .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(vertical = 2.dp)) { height, inputActive ->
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
                        }, onOpen = { releaseSearchInput(); openDiscoveryItem(it) }, onManage = ::showWorkActions)
                    return@ExpandingSearchBar
                }
                val matchingReference = browseCandidate != null
                val catalogProvider = if (matchingReference) AnimeDiscoveryProvider.BANGUMI else AnimeDiscoveryProvider.DOUBAN
                val term = query.trim()
                val ownsResults = term.isNotEmpty() && term == search.query &&
                    search.catalogProvider == catalogProvider && search.indexOnly == matchingReference
                LaunchedEffect(searchExpanded, matchingReference, catalogProvider, search.query, search.indexOnly, search.catalogProvider) {
                    if (searchExpanded && search.query.isNotBlank() && search.query == query.trim() &&
                        (search.indexOnly != matchingReference || search.catalogProvider != catalogProvider)) submitSearch(search.query)
                }
                if (inputActive && ownsResults) {
                    val keys = remember(search.groups) { search.groups.map { it.key } }
                    LaunchedEffect(searchScroll) {
                        snapshotFlow { searchScroll.isScrollInProgress }.collect { scrolling ->
                            if (scrolling) followSearchStart = false
                        }
                    }
                    // The ordinary manga search follows incrementally inserted exact hits only
                    // while the reader has not deliberately taken over the viewport.
                    LaunchedEffect(keys, followSearchStart) {
                        if (followSearchStart && !searchScroll.isScrollInProgress) searchScroll.requestScrollToItem(0)
                    }
                }
                val desktop = platformKind == PlatformKind.DESKTOP
                val canPage = inputActive && ownsResults && !matchingReference && search.canPageSearch && search.groups.isNotEmpty()
                val searchPull = rememberBottomPullLoadState(
                    key = listOf(search.query, search.catalogProvider, search.indexOnly),
                    enabled = !desktop && canPage, loading = search.searchLoadingMore,
                    canScrollForward = { searchScroll.canScrollForward }, onLoadMore = controller::loadMoreCatalog,
                    actionLabel = "加载更多番剧")
                if (desktop) AnimeBrowsePagination(
                    key = listOf(search.query, search.catalogProvider, search.indexOnly), refreshKey = Unit,
                    itemCount = search.groups.size, enabled = canPage && !search.grouping && !search.searchLoadingFirst,
                    nearEnd = {
                        val info = searchScroll.layoutInfo
                        val trailingKeys = search.groups.takeLast(4).map { it.key }.toSet()
                        info.visibleItemsInfo.any { it.key in trailingKeys } &&
                            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 5
                    }, onMore = controller::loadMoreCatalog)
                BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = height)) {
                val searchScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val shortResults = animeCompactControlRail(maxWidth, maxHeight) &&
                    maxWidth >= 536.dp + 112.dp * (searchScale - 1f)
                val twoColumns = shortResults || desktop && maxWidth >= 720.dp * searchScale && height >= 246.dp * searchScale
                val previousColumns = remember(searchScroll, search.query) { mutableStateOf(twoColumns) }
                val anchor = remember(twoColumns, searchScroll, search.query) {
                    if (!ownsResults || previousColumns.value == twoColumns) null else {
                        val first = searchScroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == searchScroll.firstVisibleItemIndex }
                        val index = search.groups.indexOfFirst { it.key == first?.key }
                        if (index < 0) null else {
                            val headingCount = if (matchingReference) 2 else 1
                            val columns = if (twoColumns) 2 else 1
                            (headingCount + index / columns) to searchScroll.firstVisibleItemScrollOffset
                        }
                    }
                }
                LaunchedEffect(twoColumns, searchScroll, search.query) {
                    previousColumns.value = twoColumns
                    anchor?.let { (row, offset) -> searchScroll.requestScrollToItem(row, offset) }
                }
                LazyColumn(Modifier.align(Alignment.TopCenter).widthIn(max = if (twoColumns) 1100.dp else MangaLayout.ListWidth)
                    .fillMaxWidth().heightIn(max = height).motionInputGate(inputActive)
                    .then(if (desktop) Modifier else Modifier.bottomPullLoad(searchPull)),
                    state = searchScroll, userScrollEnabled = inputActive,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = if (shortResults) 4.dp else 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    browseCandidate?.let { candidate -> item(key = "source-association") {
                        AnimeSectionTitle("选择对应番剧", candidate.title + " · " +
                            if (candidate.sourceId in setOf("anime-anilist", "anime-bangumi")) animeProviderName(candidate.sourceId)
                            else animeSourceName(candidate.sourceId, state), action = {
                            MotionIconButton(onClick = { browseCandidate = null }, modifier = Modifier.size(44.dp),
                                tooltip = "取消来源关联") { Icon(Icons.Outlined.Close, "取消来源关联", Modifier.size(18.dp)) }
                        })
                    } }
                    when {
                        term.isEmpty() || term != search.query -> item(key = "search-draft") {
                            AnimeSearchDraft(term, state.searchHistory,
                                state.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.HOME)]?.items.orEmpty(),
                                matchingReference, inputActive, onSubmit = { keyword ->
                                    releaseSearchInput()
                                    query = keyword
                                    submitSearch(keyword)
                                }, onClear = controller::clearSearchHistory)
                        }
                        !ownsResults -> item(key = "search-awaiting-scope") {
                            AnimeDiscoveryLoading("正在查找番剧")
                        }
                        else -> animeSearchResults(search, controller, matchingReference, inputActive,
                            onOpenGroup = { openSearchResult(it) }, onManage = ::showWorkActions,
                            onShowSources = { releaseSearchInput(); searchProgressVisible = true }, pull = searchPull,
                            twoColumns = twoColumns, compact = shortResults)
                    }
                }
                if (desktop) Box(Modifier.matchParentSize()) {
                    DesktopVerticalScrollbar(searchScroll,
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp))
                }
                }
            }
            if (active && !playing) MangaSnackbarHost(snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }

    searchVersionChoice?.let { choice ->
        AnimeSearchVersionSheet(controller.currentVideoCandidates(search.currentReferences(choice)), controller,
            sourceName = { animeSourceName(it, state) }, backdrop = backdrop,
            onDismiss = { searchVersionChoice = null },
            onChoose = { openSearchResult(choice, it) })
    }

    if (active && searchRouteActive && searchExpanded && searchProgressVisible) {
        AnimeSearchProgressSheet(search, controller, backdrop, onDismiss = { searchProgressVisible = false })
    }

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
    val pickerVisit = controller.lineLookupDetailVisit
    fun currentPickerEpisode(id: String): AnimeEpisode? {
        if (!active || !sourcesVisible || controller.lineLookupDetailVisit != pickerVisit ||
            pickerEpisode?.id != sourceEpisode?.id ||
            pickerEpisode != null && (pickerEpisode.id != id || pickerEpisode.subjectId != pickerSubjectId)) return null
        val live = controller.state.value.detail?.takeIf { it.subject.id == pickerSubjectId } ?: return null
        return live.episodes.firstOrNull { it.id == id && it.subjectId == live.subject.id }
    }
    AnimeSourcesPanel(sourcesVisible, state, controller, backdrop, pickerEpisode,
        overVideo = sourcesOverVideo,
        recovering = playbackPhase == AnimePlayerPhase.ERROR || state.playbackTarget?.error != null,
        onDismiss = ::dismissSources, onAutomaticPlay = { shown ->
            currentPickerEpisode(shown.id)?.takeIf { it.subjectId == shown.subjectId }?.let { episode ->
                dismissSources()
                requestPlayback(episode, null)
            }
        }, onPlaySource = { episodeId, sourceId ->
            currentPickerEpisode(episodeId)?.let { episode ->
                if (controller.playFromSource(episode.id, sourceId, episode.subjectId)) dismissSources()
            }
        }, onPlay = { episodeId, option ->
            currentPickerEpisode(episodeId)?.let { episode ->
                dismissSources()
                requestPlayback(episode, option)
            }
        }, onOpenSourceWork = { chooseReference(it, true) })
    AnimeTrackingPanel(trackingVisible, state, controller, backdrop,
        onDismiss = { trackingVisible = false }, onReview = { reviewsVisible = true })
    AnimeProgressReviewPanel(reviewsVisible, state, controller, backdrop, onDismiss = { reviewsVisible = false },
        onConnect = { reviewsVisible = false; trackingVisible = true },
        onRecheck = { review ->
            if (state.detail?.subject?.id == review.subjectId && !state.detailLoading)
                controller.reviewTracking(review.providerId, review.remoteSubjectId)
            else {
                recheckRequest = review
                open(state.library.firstOrNull { it.subject.id == review.subjectId }?.subject ?:
                    AnimeSubject(review.subjectId, review.subjectTitle))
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

@Composable
private fun AnimeBrowseRouteHeader(
    current: AnimeWorkspaceDestination, active: Boolean, overArtwork: Boolean,
    navigation: (@Composable () -> Unit)?, onSelect: (AnimeWorkspaceDestination) -> Unit,
    onDownloads: () -> Unit, contentAlpha: () -> Float,
) {
    val colors = MaterialTheme.colorScheme
    val ink = if (overArtwork) AnimeStageInk else colors.onSurface
    Row(Modifier.fillMaxWidth()
        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(horizontal = 8.dp, vertical = 2.dp).graphicsLayer { alpha = contentAlpha() }
        .semantics { paneTitle = "番剧 · ${current.label}" },
        verticalAlignment = Alignment.CenterVertically) {
        if (navigation != null) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { navigation() }
        AnimeDestinationRail(animeBrowseTabs, animeBrowseRoutes.indexOf(current).coerceAtLeast(0), active,
            onSelect = { index -> animeBrowseRoutes.getOrNull(index)?.takeIf { active && it != current }?.let(onSelect) },
            modifier = Modifier.weight(1f), foreground = ink,
            muted = if (overArtwork) AnimeStageInk.copy(alpha = .78f) else colors.onSurfaceVariant,
            solidGround = if (overArtwork) AnimeStageGround else colors.surface)
        MotionIconButton(onClick = onDownloads, enabled = active, modifier = Modifier.size(48.dp), tooltip = "离线下载") {
            Icon(AnimeWorkspaceDestination.DOWNLOADS.icon, "离线下载", Modifier.size(18.dp), tint = ink)
        }
        // The expanding search surface above this header owns the final hit target.
        Spacer(Modifier.width(48.dp))
    }
}

/** Desktop has a permanent navigation rail, so it must not receive an empty menu surface. */
@Composable
private fun AnimeWorkspaceHeader(root: Boolean, title: String, backdrop: HazeState,
    navigationVisible: Boolean, artworkHeader: Boolean, sceneHeader: Boolean, compact: Boolean,
    navigation: @Composable () -> Unit,
    primary: (@Composable () -> Unit)?, showTitle: Boolean,
    tabsWidth: Dp, actionsWidth: Dp, controlsAlpha: () -> Float,
    actions: (@Composable () -> Unit)?) {
    val headerModifier = Modifier.windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
        .padding(horizontal = 8.dp, vertical = 2.dp)
    if (compact) {
        val showNavigation = !root || navigationVisible
        val colors = MaterialTheme.colorScheme
        Box(headerModifier.fillMaxWidth().heightIn(min = 44.dp).semantics { paneTitle = title }) {
            if (showNavigation) AnimeCompactHeaderControl(backdrop, sceneHeader, Modifier.align(Alignment.CenterStart), navigation)
            if (primary != null) Box(Modifier.align(Alignment.Center).width(tabsWidth)
                .graphicsLayer { alpha = controlsAlpha() }) { primary() }
            else if (showTitle) Text(title, Modifier.align(Alignment.CenterStart)
                .padding(start = if (showNavigation) 46.dp else 2.dp, end = if (actions != null) actionsWidth + 4.dp else 4.dp),
                style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (actions != null) AnimeCompactHeaderControl(backdrop, sceneHeader,
                Modifier.align(Alignment.CenterEnd).graphicsLayer { alpha = controlsAlpha() }, actions)
        }
        return
    }
    if (sceneHeader) {
        val accessibility = LocalGlassAccessibilitySettings.current
        val chip = AnimeStageGround.copy(alpha = if (accessibility.reduceTransparency || accessibility.increaseContrast) 1f else .42f)
        Box(headerModifier.fillMaxWidth().heightIn(min = 44.dp).semantics { paneTitle = title }) {
            if (navigationVisible) Box(Modifier.align(Alignment.CenterStart).background(chip, CircleShape)) {
                CompositionLocalProvider(LocalContentColor provides AnimeStageInk) { navigation() }
            }
            if (primary != null) Box(Modifier.align(Alignment.Center).width(tabsWidth)
                .graphicsLayer { alpha = controlsAlpha() }) { primary() }
            if (actions != null) Box(Modifier.align(Alignment.CenterEnd).width(actionsWidth)
                .graphicsLayer { alpha = controlsAlpha() }.background(chip, CircleShape)) { actions() }
        }
        return
    }
    if (artworkHeader) {
        Box(headerModifier.fillMaxWidth().heightIn(min = 44.dp).semantics { paneTitle = title }) {
            if (!root || navigationVisible) HeaderGlassSurface(backdrop, Modifier.align(Alignment.CenterStart),
                quietShadow = true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    navigation()
                    if (!root && showTitle) Text(title, Modifier.widthIn(max = 320.dp).padding(end = 16.dp),
                        style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (primary != null) HeaderGlassSurface(backdrop,
                Modifier.align(Alignment.Center).width(tabsWidth).graphicsLayer { alpha = controlsAlpha() },
                quietShadow = true, ink = rememberBrowseTabInk(animePrimaryLabels, animePrimaryTypeSize, 0.dp)) {
                primary()
            }
            // The collapsed trigger is a glyph; its expanded shell takes over this glass during the reveal.
            if (actions != null) HeaderGlassSurface(backdrop,
                Modifier.align(Alignment.CenterEnd).width(actionsWidth).graphicsLayer { alpha = controlsAlpha() },
                quietShadow = true, ink = rememberHeaderActionInk(actionsWidth)) { actions() }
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
            if (primary != null) {
                DesktopPageHeading(title)
                Box(Modifier.weight(1f).graphicsLayer { alpha = controlsAlpha() }) { primary() }
            } else Box(Modifier.weight(1f)) {
                if (root || showTitle) DesktopPageHeading(title)
            }
            if (actions != null) Box(Modifier.graphicsLayer { alpha = controlsAlpha() }) { actions() }
        }
        return
    }
    if (root && primary != null && actions != null) {
        val tabInk = rememberBrowseTabInk(animePrimaryLabels, animePrimaryTypeSize, 0.dp)
        if (navigationVisible) {
            SegmentedGlassHeader(backdrop, navigation, headerModifier.semantics { paneTitle = title },
                controlsWidth = tabsWidth, actionsWidth = actionsWidth, controlsAlpha = controlsAlpha,
                quietShadow = true, actions = actions, tabInk = tabInk) { primary() }
        } else Box(headerModifier.semantics { paneTitle = title }) {
            GlassControlGroup(backdrop, tabsWidth, actionsWidth, controlsAlpha, actions,
                content = { primary() }, quietShadow = true, tabInk = tabInk, actionInk = rememberHeaderActionInk(actionsWidth))
        }
        return
    }
    val heading: @Composable () -> Unit = {
        if (showTitle) Text(title,
            style = if (root) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val fadingActions: @Composable () -> Unit = {
        Box(Modifier.graphicsLayer { alpha = controlsAlpha() }) { actions?.invoke() }
    }
    if (root && !navigationVisible) {
        Row(headerModifier.fillMaxWidth().heightIn(min = 44.dp).semantics { paneTitle = title }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).padding(start = 8.dp)) { heading() }
            if (actions != null) LiquidGlassSurface(backdrop, cornerRadius = 22.dp, role = GlassSurfaceRole.NAVIGATION) {
                fadingActions()
            }
        }
    } else PageTitleHeader(title, backdrop, navigation, modifier = headerModifier,
        summary = heading, actions = if (actions == null) null else fadingActions)
}

@Composable
private fun AnimeCompactHeaderControl(backdrop: HazeState, overArtwork: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val accessibility = LocalGlassAccessibilitySettings.current
    val flat = accessibility.reduceTransparency || accessibility.increaseContrast
    val colors = MaterialTheme.colorScheme
    val ink = if (overArtwork) AnimeStageInk else colors.onSurface
    Box(modifier.size(44.dp), contentAlignment = Alignment.Center) {
        val face = Modifier.size(28.dp)
        if (overArtwork) Box(face.background(AnimeStageGround.copy(alpha = if (flat) 1f else .58f), CircleShape))
        else LiquidGlassSurface(backdrop, face, cornerRadius = 14.dp, role = GlassSurfaceRole.NAVIGATION,
            elevation = 0.dp, softCard = false) { }
        CompositionLocalProvider(LocalContentColor provides ink) { content() }
    }
}

internal fun animeSubjectSummary(subject: AnimeSubject): String =
    listOfNotNull(subject.year?.toString(), subject.episodeCount?.takeIf { it > 0 }?.let { it.toString() + " 集" })
        .joinToString(" · ").ifBlank { subject.originalTitle }
