package dev.mangaflow.anime.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeEpisodeAvailability
import dev.mangaflow.anime.AnimeEpisodeKind
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeNativeMetadataSearch
import dev.mangaflow.anime.AnimeRelatedSourceRequest
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.anime.AnimeSourceScore
import dev.mangaflow.anime.AnimeSourceTitle
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.anime.AnimeWatchStatus
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.anime.sources.isRetiredAnimeSource
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.CompactGlassPopover
import dev.mangaflow.ui.CompactMenuAction
import dev.mangaflow.ui.CommunityPanel
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DesktopSectionTabs
import dev.mangaflow.ui.desktopTabContentWidth
import dev.mangaflow.ui.rememberSearchReceipt
import dev.mangaflow.ui.searchReceipt
import dev.mangaflow.ui.SearchLayerBackHandler
import dev.mangaflow.ui.dismissSearchKeyboardOnScroll
import dev.mangaflow.ui.ChapterOrderControl
import dev.mangaflow.ui.ChapterSearchField
import dev.mangaflow.ui.DetailAction
import dev.mangaflow.ui.DetailTag
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.data.ReviewPage
import dev.mangaflow.data.ReviewStatus
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.platform.softwareBitmap
import coil3.Image as CoilImage
import dev.mangaflow.ui.motion.*
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnimeDetailPane(
    detail: AnimeDetail,
    state: AnimeScreenState,
    controller: AnimeController,
    backdrop: HazeState,
    scroll: LazyListState,
    onPlay: (AnimeEpisode) -> Unit,
    onOpenRelated: (AnimeSubject) -> Unit,
    onTag: (AnimeSubject, String) -> Unit,
    onOpenSourceRelated: (AnimeRelatedSourceRequest, AnimeSourceTitle) -> Unit,
    onSources: (AnimeEpisode?) -> Unit,
    onCloudSources: (AnimeEpisode?) -> Unit,
    onTracking: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    onHeroCollapsed: (Boolean) -> Unit = {},
    registerEpisodeSearchExit: ((() -> Unit)?) -> Unit = {},
    contentTopPadding: Dp = 0.dp,
) {
    val subject = detail.subject
    // One clock for this work. Episodes, ratings, tab data and the collapsing header change independently.
    val arrival = rememberDetailEntrance(subject.id, active)
    val nativeSource = subject.externalIds["native-source"]
    val native = nativeSource != null
    val retiredNativeSource = nativeSource?.let(::isRetiredAnimeSource) == true
    val douban = subject.canonicalDoubanId() != null
    val supportsMetadataLink = native || douban
    val entry = state.library.firstOrNull { it.subject.id == subject.id }
    val manual = entry?.nativeMetadata.takeIf { supportsMetadataLink }
    val linkedMetadata = detail.linkedAnimeMetadata(entry)
    val canonicalInfo = subject.takeIf { it.canonicalBangumiId() != null } ?: linkedMetadata
    val tagOwner = subject.takeIf { it.tags.any(String::isNotBlank) }
        ?: canonicalInfo?.takeIf { it.tags.any(String::isNotBlank) }
    val workReferenceId = canonicalInfo?.canonicalBangumiId()
    val currentDiscussion by controller.discussion.state.collectAsStateWithLifecycle()
    val observedWork = currentDiscussion.workContext?.takeIf {
        it.subjectId == subject.id && it.referenceId == workReferenceId
    }
    val canMatchCommentWork = supportsMetadataLink && entry?.metadataAutoMatchDisabled != true && !state.libraryReadUnavailable
    val confirmingWork = currentDiscussion.subjectId == subject.id && currentDiscussion.workReferencePending
    val readingInformation = state.detailInformationLoading || state.detailLoading && state.nativeMetadataError == null
    val checkingCommentWork = canMatchCommentWork && workReferenceId == null &&
        (confirmingWork || readingInformation)
    val canReadRelated = controller.canReadDetailRelated(subject.id)
    val canRetryInformation = canReadRelated && state.nativeMetadataSearch == null && !state.detailInformationLoading &&
        !(native && manual == null && entry?.metadataAutoMatchDisabled == true)
    val synopsisInfo = rememberAnimeWorkSynopsis(subject, canonicalInfo, state)
    val synopsis = synopsisInfo.text
    var detailTab by rememberSaveable(subject.id, "detail-sections") { mutableIntStateOf(0) }
    var discussionFilter by remember(subject.id) { mutableStateOf(false) }
    var discussionFilterChanged by remember(subject.id) { mutableStateOf(false) }
    var discussionChecksPresent by remember(subject.id) { mutableStateOf(false) }
    var discussionOpenRevision by rememberSaveable(subject.id) { mutableIntStateOf(0) }
    var statusPresent by remember(subject.id) { mutableStateOf(false) }
    var episodeMenuOwner by remember(subject.id) { mutableStateOf<String?>(null) }
    val sections = rememberSaveableStateHolder()
    val groups = rememberSaveableStateHolder()
    val detailTabs = listOf("选集", "简介", "评论", "相关")
    LaunchedEffect(controller, subject.id, controller.relatedSourceVisit, active, detailTab, canReadRelated) {
        if (active && canReadRelated) controller.ensureDetailInformation(subject.id)
    }
    fun retryInformation() {
        if (active && canRetryInformation && controller.state.value.detail?.subject?.id == subject.id)
            controller.retryDetailInformation(subject.id)
    }
    fun selectDetailTab(index: Int) {
        if (index == 2) discussionOpenRevision++
        discussionFilter = false
        detailTab = index
    }
    val commentsVisible = active && detailTab == 2 && observedWork != null
    DisposableEffect(controller, observedWork, commentsVisible) {
        if (commentsVisible && observedWork != null) controller.discussion.setVisible(observedWork, true)
        onDispose { if (commentsVisible && observedWork != null) controller.discussion.setVisible(observedWork, false) }
    }
    val relatedRoutes by controller.relatedSourceRoutes.collectAsStateWithLifecycle()
    val (liveRelatedRequests, availableRelatedRequests) = remember(controller, subject.id, state.sourceBindings,
        state.sourceCatalogs, state.sourceExtensions, state.sourceAggregation, state.detail,
        state.libraryReadUnavailable, relatedRoutes, controller.relatedSourceVisit) {
        val live = controller.relatedSourceRequests(state)
        live to (live + controller.retainedRelatedSourceRequests(state)).distinct()
    }
    var leavingRelatedRequests by remember(subject.id) { mutableStateOf(emptyList<AnimeRelatedSourceRequest>()) }
    SideEffect { if (active) leavingRelatedRequests = availableRelatedRequests }
    val relatedRequests = if (active) availableRelatedRequests else leavingRelatedRequests
    var selectedRelatedSource by rememberSaveable(subject.id, "related-source") { mutableStateOf<String?>(null) }
    val relatedSourceResults = remember(controller, subject.id) {
        mutableStateMapOf<AnimeRelatedSourceRequest, AnimeDetailRecommendations>()
    }
    val relatedRequest = relatedRequests.firstOrNull { detailRelatedSourceKey(it) == selectedRelatedSource }
        ?: relatedRequests.firstOrNull { !relatedSourceResults[it]?.items.isNullOrEmpty() }
        ?: relatedRequests.firstOrNull()
    val retainedRecommendations = remember(controller, relatedRequest) {
        relatedRequest?.let(controller::cachedDetailSourceRelated)
    }
    val sourceRecommendations = relatedRequest?.let { request ->
        relatedSourceResults[request] ?: AnimeDetailRecommendations(
            result = retainedRecommendations?.let { Result.success(it) }, items = retainedRecommendations.orEmpty())
    }
    val ownsRecommendations = relatedRequest?.let(controller::ownsRelatedSource) == true
    val relatedLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(active, availableRelatedRequests) {
        if (active) relatedSourceResults.keys.filterNot { it in availableRelatedRequests }.forEach { relatedSourceResults.remove(it) }
    }
    // Each confirmed catalogue owns one read per visit. Switching tabs or selecting
    // another source does not cancel its siblings, and retry only restarts that source.
    liveRelatedRequests.forEach { request ->
        key(request) {
            val revision = relatedSourceResults[request]?.revision ?: 0
            LaunchedEffect(controller, revision, relatedLifecycle, active) {
                if (!active) return@LaunchedEffect
                relatedLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    if (!controller.ownsRelatedSource(request)) return@repeatOnLifecycle
                    val reading = relatedSourceResults[request] ?: AnimeDetailRecommendations(
                        items = controller.cachedDetailSourceRelated(request).orEmpty())
                    if (!reading.pending) return@repeatOnLifecycle
                    val result = try { Result.success(controller.readDetailSourceRelated(request)) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (failure: Exception) { Result.failure(failure) }
                    if (controller.ownsRelatedSource(request)) {
                        val current = relatedSourceResults[request] ?: reading
                        if (current.revision == revision) relatedSourceResults[request] = current.copy(
                            result = result, items = result.getOrNull() ?: current.items, completedRevision = revision)
                    }
                }
            }
        }
    }
    val metadataSearch = state.nativeMetadataSearch?.takeIf { it.subjectId == subject.id }
    var metadataQuery by rememberSaveable(subject.id, "metadata-query") {
        mutableStateOf(subject.title.ifBlank { subject.originalTitle })
    }
    var reviewedMetadata by rememberSaveable(subject.id, "metadata-candidate") { mutableStateOf<String?>(null) }
    var unlinkMetadata by rememberSaveable(subject.id, "metadata-unlink") { mutableStateOf(false) }
    fun LazyListScope.metadataPicker(paneActive: Boolean, forComments: Boolean = false, forRelated: Boolean = false) {
        val linked = linkedMetadata.takeUnless { forComments }
        val provenance = if (!forComments && !forRelated && (platformKind == PlatformKind.ANDROID || windowsPlatform)) {
            linked?.canonicalBangumiId()?.let { id ->
                val method = when {
                    // A restore can leave the old detail visible until this work is reopened.
                    !canReadRelated -> "详情参考"
                    manual?.canonicalBangumiId() == id -> "手动确认"
                    else -> "已关联"
                }
                "Bangumi #$id · $method"
            }
        } else null
        nativeMetadataPicker(linked, provenance, metadataSearch, paneActive,
            metadataQuery, reviewedMetadata, unlinkMetadata && !forComments,
            onQueryChange = {
                metadataQuery = it
                reviewedMetadata = null
            },
            onSearch = {
                reviewedMetadata = null
                unlinkMetadata = false
                controller.searchNativeMetadata(subject.id, metadataQuery)
            },
            onReview = { reviewedMetadata = it },
            onRequestUnlink = { unlinkMetadata = it },
            onSave = { controller.setNativeMetadata(subject.id, it) },
            onClose = {
                unlinkMetadata = false
                reviewedMetadata = null
                if (metadataQuery.isBlank()) metadataQuery = subject.title.ifBlank { subject.originalTitle }
                controller.dismissNativeMetadataSearch(subject.id)
            }, forComments = forComments, forRelated = forRelated,
            automaticPending = checkingCommentWork,
            automaticError = state.nativeMetadataError.takeIf { canMatchCommentWork },
            onRetryAutomatic = if (canRetryInformation) ::retryInformation else null)
    }
    val completed = entry?.completedEpisodeIds.orEmpty()
    var episodeTab by rememberSaveable(subject.id) { mutableIntStateOf(0) }
    var episodeReversed by rememberSaveable(subject.id) { mutableStateOf(false) }
    var episodeQuery by rememberSaveable(subject.id) { mutableStateOf("") }
    var episodeSearch by rememberSaveable(subject.id) { mutableStateOf(false) }
    var episodeListChoice by rememberSaveable(subject.id) { mutableStateOf<Boolean?>(null) }
    var episodeInputRequest by rememberSaveable(subject.id) { mutableIntStateOf(0) }
    val keyboardInput = rememberKeyboardNavigation()
    var launchEpisode by rememberSaveable(subject.id) { mutableStateOf<String?>(null) }
    var launchKeyboard by rememberSaveable(subject.id) { mutableStateOf(false) }
    var returningEpisode by remember(subject.id) { mutableStateOf(launchEpisode) }
    val episodeFocus = remember(subject.id) { FocusRequester() }
    LaunchedEffect(active) {
        if (!active && launchEpisode != null) returningEpisode = launchEpisode
    }
    fun forgetEpisodeReturn() {
        launchEpisode = null
        returningEpisode = null
    }
    val header = key(subject.id) { rememberTopAppBarState(initialHeightOffsetLimit = 0f) }
    var beforeSearch by rememberSaveable(subject.id) { mutableStateOf<Float?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun closeEpisodeSearch() {
        if (episodeSearch) {
            focus.clearFocus()
            keyboard?.hide()
            beforeSearch?.let { header.heightOffset = it.coerceIn(header.heightOffsetLimit, 0f) }
            beforeSearch = null
        }
        episodeSearch = false
        episodeQuery = ""
        forgetEpisodeReturn()
    }
    var locateRevision by rememberSaveable(subject.id) { mutableIntStateOf(0) }
    var appliedLocate by rememberSaveable(subject.id) { mutableIntStateOf(0) }
    var locateTargetId by rememberSaveable(subject.id) { mutableStateOf<String?>(null) }
    val (main, extra) = remember(detail.episodes, native) {
        if (native) detail.episodes to emptyList() else detail.episodes.partition { it.kind == AnimeEpisodeKind.MAIN }
    }
    val selectedTab = if (main.isEmpty() && extra.isNotEmpty()) 1 else if (extra.isEmpty()) 0 else episodeTab
    val selectedEpisodes = if (selectedTab == 0) main else extra
    val namedCatalogue = remember(selectedEpisodes, native) {
        val sample = selectedEpisodes.take(24)
        native || sample.isNotEmpty() && sample.count { animeEpisodeSubtitle(it) != null } * 2 >= sample.size
    }
    val listPreference = episodeListChoice ?: (namedCatalogue || selectedTab != 0)
    val search = episodeQuery.trim().takeIf { episodeSearch }.orEmpty()
    val android = platformKind == PlatformKind.ANDROID
    val episodeIndex = rememberAnimeEpisodeLookup(detail.episodes, episodeSearch)
    val episodes = remember(selectedEpisodes, episodeIndex, episodeReversed, search) {
        val matches = if (search.isEmpty()) selectedEpisodes else episodeIndex?.find(search).orEmpty()
        if (episodeReversed) matches.asReversed() else matches
    }
    SearchLayerBackHandler(android && active && detailTab == 0 && episodeSearch && !statusPresent && episodeMenuOwner == null) {
        closeEpisodeSearch()
    }
    val reportSearchExit by rememberUpdatedState(registerEpisodeSearchExit)
    val exitEpisodeSearch by rememberUpdatedState(::closeEpisodeSearch)
    val searchingEpisodes = active && detailTab == 0 && episodeSearch
    DisposableEffect(subject.id, searchingEpisodes) {
        if (searchingEpisodes) reportSearchExit { exitEpisodeSearch() }
        onDispose { if (searchingEpisodes) reportSearchExit(null) }
    }
    val savedProgress = entry?.resume
    val savedLineEpisode = savedProgress?.let { controller.savedResumeEpisode(detail, it) }
    // The catalogue may have replaced its row ID. Only the controller can prove a remap.
    val savedEpisode = (savedLineEpisode?.id ?: savedProgress?.episodeId)?.let { id ->
        detail.episodesById[id]?.takeIf { it.subjectId == subject.id }
    }
    val savedNext = if (savedProgress?.completed == true && savedProgress.localDownloadId != null) {
        val originals by controller.downloads.playable.collectAsStateWithLifecycle()
        remember(controller, originals, savedProgress, detail, state.episodeProgress, entry?.completedEpisodeIds) {
            controller.offlineContinuation(subject.id, savedProgress, originals)
        }
    } else null
    val playTarget = detailPlayTarget(controller, state, detail, savedProgress)
    val stockFirst = playTarget?.episode
    val followsCompleted = playTarget?.followsCompleted == true
    val first = stockFirst ?: savedLineEpisode
    // A completed finale (or the last aired episode) replays through the ordinary Play path.
    // The saved-line shortcut only accepts unfinished checkpoints.
    val offeredSavedLine = savedProgress?.completed == false && savedLineEpisode != null && savedLineEpisode.id == first?.id
    val driveResults = controller.driveResults.collectAsStateWithLifecycle()
    val confirmedDriveEpisodes by remember(driveResults, subject.id) {
        derivedStateOf { driveResults.value?.takeIf { it.first == subject.id }?.second?.confirmedEpisodes.orEmpty() }
    }
    val firstAvailability = first?.let { controller.episodeAvailability(it.id, state, confirmedDriveEpisodes) }
    val bindings = remember(state.sourceBindings, subject.id) { state.sourceBindings.filter { it.subjectId == subject.id } }
    val firstLines = first?.let { controller.confirmedPlaybackLines(it.id, state) }.orEmpty()
    val firstSourceCount = if (first == null) 0 else firstLines.fold(mutableSetOf<String>()) { ready, line ->
        if (line.sourceId !in ready && controller.recentPlaybackLineFailure(first.id, line, state) == null)
            ready.add(line.sourceId)
        ready
    }.size
    val firstCanRetry = first != null && firstAvailability == AnimeEpisodeAvailability.RECENTLY_FAILED &&
        firstLines.any { controller.canAttemptPlaybackLine(first.id, it, state) }
    val lastSource = firstLines.firstOrNull {
        !followsCompleted && savedEpisode?.id == first?.id && savedProgress?.sourceId == it.sourceId
    }?.let { it.sourceId to it.sourceName }
    val hasSourceIssues = state.sourceError != null || state.sourceCatalogErrors.isNotEmpty()
    val sourceSearchInProgress = state.sourceAggregationRunning || state.episodeOptionsLoading
    val resumeCheckpoint = savedProgress?.let { detailResumeCheckpoint(state, subject.id, it) ?: it.takeIf { offeredSavedLine } }
    val offlineProgress = detailOfflineProgress(state, subject.id, first, savedProgress, followsCompleted)
    val offline = if (followsCompleted && savedNext != null && savedNext.next.episode.id == first?.id) {
        AnimeDetailOffline.READY
    } else if (followsCompleted && savedProgress?.localDownloadId != null && first != null &&
        first.id !in state.episodeProgress) {
        AnimeDetailOffline.MISSING
    } else if (offlineProgress != null) {
        val downloads = controller.downloads.state
        val projection = remember(downloads, subject.id, offlineProgress.localDownloadId,
            offlineProgress.episodeId, offlineProgress.assetId, offlineProgress.sourceId) {
            downloads.map { animeDetailOffline(it, subject.id, offlineProgress) }.distinctUntilChanged()
        }
        projection.collectAsStateWithLifecycle(initialValue = animeDetailOffline(downloads.value, subject.id, offlineProgress)).value
    } else AnimeDetailOffline.MISSING.takeIf { savedProgress?.localDownloadId != null && !savedProgress.completed &&
        !followsCompleted }
    val checkingSavedEpisode = savedProgress != null && state.pendingHistoryEpisodeId == savedProgress.episodeId
    val cataloguePlay = rememberCataloguePlayAction(controller, subject.id,
        active = active && detailTab == 0 && !statusPresent && !discussionChecksPresent && !discussionFilter && episodeMenuOwner == null,
        awaitingCatalogue = first == null && savedProgress == null && !state.libraryReadUnavailable && detail.episodes.isEmpty() &&
            (state.detailLoading || sourceSearchInProgress))
    val playControl = cataloguePlay?.control ?: animeDetailPlayControl(first, savedProgress, firstAvailability,
        checkingSavedEpisode, firstCanRetry, offline, resumeCheckpoint, offeredSavedLine, followsCompleted)
    val pendingNativeCatalog = state.sourceCatalogs.firstOrNull {
        it.title.sourceId == nativeSource && !it.notice.isNullOrBlank() && detail.episodes.isEmpty()
    }
    val missingSelectedGroup = pendingNativeCatalog?.let { catalog ->
        bindings.firstOrNull { it.catalog.sourceId == catalog.title.sourceId && it.catalog.id == catalog.title.id &&
            it.catalog.url == catalog.title.url }?.selectedGroup?.let { group -> catalog.episodes.none { it.group == group } }
    } == true
    val detailScores = (state.detailScores + animeSubjectRatingSeeds(subject).filter {
        state.detailScoreChecks[it.provider] == null
    }).distinctBy { it.provider }
    val liveScores = observedAnimeRatingSnapshot(subject, detailScores, enabled = active).scores
    val motion = LocalMotionEnabled.current
    val scope = rememberCoroutineScope()
    var catalogueHeaderOffset by remember(subject.id) { mutableFloatStateOf(0f) }
    var informationOwnsHeader by remember(subject.id) { mutableStateOf(false) }
    var measuredHero by remember(subject.id) { mutableIntStateOf(0) }
    var activeCatalogScroll by remember(subject.id) { mutableStateOf(scroll) }
    var contentsRequested by remember(subject.id) { mutableStateOf(false) }
    var headerJump by remember(subject.id) { mutableStateOf<Job?>(null) }
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val reportHeroCollapsed by rememberUpdatedState(onHeroCollapsed)
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // The paper sits above the window wallpaper and below the artwork and scrolling content.
        Box(Modifier.matchParentSize().mangaHazeSource(backdrop, zIndex = -.5f)
            .background(colors.surface.copy(alpha = .94f)))
        val fontScale = density.fontScale.coerceAtLeast(1f)
        val roomHeight = (maxHeight - contentTopPadding).coerceAtLeast(0.dp)
        val compactHero = roomHeight < 450.dp * fontScale
        val toolbarPixels = with(density) { contentTopPadding.roundToPx() }
        val desktop = platformKind == PlatformKind.DESKTOP
        val wide = if (compactHero) {
            roomHeight >= 220.dp * fontScale && maxWidth >= (if (desktop) 740.dp else 650.dp) * fontScale &&
                maxWidth >= roomHeight * 1.30f
        } else maxWidth >= (if (desktop) 780.dp else 840.dp) * fontScale
        val width = minOf(maxWidth, if (wide) 1400.dp else 1080.dp)
        val phone = android && !wide && width < 650.dp
        val landscapeStage = wide && roomHeight >= 460.dp * fontScale
        val compactStage = roomHeight < 620.dp * fontScale
        val stageHeight = if (compactStage || (subject.coverUrl.isBlank() && canonicalInfo?.coverUrl.isNullOrBlank())) 0.dp
        else (roomHeight * .54f + contentTopPadding)
            .coerceAtMost(480.dp).coerceAtMost(width * .44f)
        val roomForPortraitCover = !wide && !compactHero && roomHeight >= 510.dp * fontScale
        // Preserve the full tab targets on phones instead of letting the comments actions shrink them.
        val workWidth = if (desktop) (width * .32f).coerceIn(244.dp * fontScale, 382.dp * fontScale)
            else if (compactHero) (width * .34f).coerceIn(224.dp * fontScale, 320.dp * fontScale)
            else (width * .36f).coerceIn(280.dp, 420.dp)
        val sectionWidth = if (wide && !landscapeStage) width - workWidth - 68.dp else width
        val separateCommentTools = sectionWidth < (if (landscapeStage) 690.dp else 568.dp) * fontScale
        val collapsingHero = !wide || landscapeStage
        val stageCollapsed by remember(header, landscapeStage) { derivedStateOf {
            landscapeStage && header.heightOffsetLimit < 0f && header.heightOffset <= header.heightOffsetLimit + 1f
        } }
        val horizontal = if (wide) 24.dp else 16.dp
        val toolsWidth = if (state.detailError == null) 144.dp else 188.dp
        val compactTools = phone || sectionWidth - horizontal * 2 < toolsWidth + 240.dp * fontScale
        val locateInMenu = compactTools && detail.episodes.size > 1 && savedProgress != null &&
            main.isNotEmpty() && extra.isNotEmpty() && sectionWidth - horizontal * 2 < toolsWidth + 156.dp * fontScale
        val contentInsets = screenFitContentInsets()
        val bottomInset = contentInsets.asPaddingValues().calculateBottomPadding()
        val showDock = playControl != null && !(episodeSearch && detailTab == 0 && !wide) &&
            WindowInsets.ime.getBottom(density) == 0
        val dockTransfer = remember(subject.id, landscapeStage, showDock) { AnimeDetailDockTransfer() }
        val dockTransferFraction = remember(dockTransfer, toolbarPixels, header) {
            { dockTransfer.toolbarFraction(toolbarPixels, header.heightOffsetLimit < 0f &&
                header.heightOffset <= header.heightOffsetLimit + 1f) }
        }
        val toolbarOwnsPlay by remember(dockTransferFraction) { derivedStateOf { dockTransferFraction() >= .5f } }
        val movePlay = motion && !LocalTouchExplorationEnabled.current
        var measuredDock by remember(subject.id, width, density, compactHero) { mutableIntStateOf(0) }
        // Lists draw edge-to-edge, but their last row must scroll completely clear of the dock.
        val dockClearance = if (showDock && !wide) maxOf((38f * fontScale + 10f).coerceAtLeast(56f).dp,
            with(density) { measuredDock.toDp() }) + 16.dp else 0.dp
        val listEnd = 18.dp + bottomInset + dockClearance
        // On a short screen the artwork already collapses. Let source status and ranges
        // scroll too, reserving space for the section tabs, tools and a playable row.
        val shortCatalogue = roomHeight - listEnd < 270.dp * fontScale
        val orderInMenu = compactTools && sectionWidth - horizontal * 2 <
            (if (main.isNotEmpty() && extra.isNotEmpty()) 166.dp else 104.dp) * fontScale + toolsWidth +
                (if (savedProgress != null && !locateInMenu) 48.dp else 0.dp)
        fun startEpisodeSearch() {
            appliedLocate = locateRevision
            if (!episodeSearch && collapsingHero) {
                headerJump?.cancel()
                beforeSearch = header.heightOffset
                header.heightOffset = header.heightOffsetLimit
            }
            episodeSearch = true
            episodeInputRequest++
        }
        fun locateSavedEpisode() {
            val alreadyInCatalogue = detailTab == 0
            savedEpisode?.let { episodeTab = if (native || it.kind == AnimeEpisodeKind.MAIN) 0 else 1 }
            closeEpisodeSearch()
            locateTargetId = savedProgress?.episodeId
            locateRevision++
            contentsRequested = true
            selectDetailTab(0)
            if (collapsingHero && alreadyInCatalogue) {
                headerJump?.cancel()
                headerJump = scope.launch {
                    if (motion) Animatable(header.heightOffset).animateTo(header.heightOffsetLimit,
                        tween(320, easing = MangaMotion.EnterEasing)) { header.heightOffset = value }
                    else header.heightOffset = header.heightOffsetLimit
                    contentsRequested = false
                }
            } else if (!collapsingHero) contentsRequested = false
        }
        val dockTravel = with(density) { 96.dp.toPx() }
        val dockCollapse by remember(header, subject.id, detailTab, wide, dockTravel) {
            derivedStateOf {
                if (wide || detailTab != 0) 0f else {
                    val coverTravel = (-header.heightOffset).coerceIn(0f, measuredHero.toFloat())
                    val listTravel = if (activeCatalogScroll.firstVisibleItemIndex > 0) 1f
                        else (activeCatalogScroll.firstVisibleItemScrollOffset / dockTravel).coerceIn(0f, 1f)
                    maxOf((coverTravel / dockTravel).coerceIn(0f, 1f), listTravel)
                }
            }
        }
        val playDock: @Composable (Modifier, Boolean) -> Unit = { dockModifier, visible ->
            playControl?.let { control ->
                val dockActive = visible && active && !statusPresent && !discussionChecksPresent && !discussionFilter && episodeMenuOwner == null
                val opensSources = control.mode == AnimeDetailPlayMode.SOURCES || control.mode == AnimeDetailPlayMode.UPCOMING
                AnimeDetailPlayAction(subject.id, control, backdrop = backdrop, active = dockActive,
                    persistent = wide, collapseProgress = { dockCollapse },
                    modifier = if (landscapeStage) dockModifier else dockModifier.detailEntrance(arrival, DetailBeat.Play),
                    onHeightChanged = { measuredDock = maxOf(measuredDock, it) },
                    onEpisodes = {
                        if (dockActive && controller.state.value.detail?.subject?.id == subject.id) locateSavedEpisode()
                    },
                    onWorkSources = if (opensSources && first == null) null else ({
                        if (dockActive && controller.state.value.detail?.subject?.id == subject.id) onSources(null)
                    }),
                    onLines = stockFirst?.takeUnless { opensSources || state.resolving || state.playbackTarget != null }?.let { target ->
                        {
                            val latest = controller.state.value
                            val current = latest.detail?.takeIf { it.subject.id == subject.id }
                            if (dockActive && current != null && !latest.resolving && latest.playbackTarget == null) {
                                val previous = latest.library.firstOrNull { it.subject.id == subject.id }?.resume
                                val episode = detailPlayTarget(controller, latest, current, previous)?.episode
                                if (episode != null && episode.id == target.id) onSources(episode)
                            }
                        }
                    },
                    onActivate = play@{
                        val latest = controller.state.value
                        val liveDetail = latest.detail?.takeIf { it.subject.id == subject.id } ?: return@play
                        if (!dockActive || latest.resolving || latest.playbackTarget != null) return@play
                        if (cataloguePlay != null) {
                            cataloguePlay.activate()
                            return@play
                        }
                        val liveProgress = latest.library.firstOrNull { it.subject.id == subject.id }?.resume
                        if (offeredSavedLine && offline == null && control.mode == AnimeDetailPlayMode.PLAY) {
                            if (liveProgress != null && liveProgress == savedProgress && !liveProgress.completed &&
                                controller.savedResumeEpisode(liveDetail, liveProgress)?.id == first?.id)
                                controller.resumeSavedEpisode(subject.id, liveProgress)
                            return@play
                        }
                        val liveTarget = detailPlayTarget(controller, latest, liveDetail, liveProgress)
                        val liveEpisode = liveTarget?.episode
                        if ((liveTarget?.followsCompleted == true) != followsCompleted) return@play
                        // No old visible title may start another episode (e.g. history was just edited).
                        if (liveEpisode?.id != first?.id || liveProgress?.episodeId != savedProgress?.episodeId ||
                            liveProgress?.completed != savedProgress?.completed || liveProgress?.assetId != savedProgress?.assetId ||
                            liveProgress?.localDownloadId != savedProgress?.localDownloadId) return@play
                        when (control.mode) {
                            AnimeDetailPlayMode.WAIT -> Unit
                            AnimeDetailPlayMode.SOURCES, AnimeDetailPlayMode.UPCOMING -> onSources(liveEpisode)
                            AnimeDetailPlayMode.PLAY, AnimeDetailPlayMode.FIND -> {
                                if (followsCompleted && savedNext != null) {
                                    if (savedNext.previous != liveProgress || savedNext.next.episode.id != liveEpisode?.id ||
                                        offline != AnimeDetailOffline.READY) return@play
                                    controller.dismissNotice()
                                    controller.resumeOfflineContinuation(savedNext)
                                    return@play
                                }
                                val liveOffline = detailOfflineProgress(latest, subject.id, liveEpisode, liveProgress, followsCompleted)
                                if (liveOffline != null) {
                                    if (offline != AnimeDetailOffline.READY ||
                                        liveOffline.localDownloadId != offlineProgress?.localDownloadId ||
                                        liveOffline.assetId != offlineProgress?.assetId ||
                                        animeDetailOffline(controller.downloads.state.value, subject.id, liveOffline) != AnimeDetailOffline.READY)
                                        return@play
                                } else if (offline != null || liveEpisode == null ||
                                    controller.episodeAvailability(liveEpisode.id, latest) == AnimeEpisodeAvailability.UPCOMING) return@play
                                if (liveProgress != null) {
                                    val liveCheckpoint = detailResumeCheckpoint(latest, subject.id, liveProgress)
                                    if ((resumeCheckpoint != null) != (liveCheckpoint != null)) return@play
                                    // A remapped list ID identifies the row, never the original offline file.
                                    val exactEpisode = liveOffline?.episodeId ?: liveEpisode?.id ?: return@play
                                    controller.dismissNotice()
                                    controller.resumeEpisode(subject.id, exactEpisode)
                                } else liveEpisode?.let(onPlay)
                            }
                        }
                    })
            }
        }
        LaunchedEffect(subject.id, header, collapsingHero) {
            snapshotFlow { collapsingHero && header.heightOffsetLimit < 0f && header.heightOffset <= header.heightOffsetLimit + 1f }
                .collect { reportHeroCollapsed(it) }
        }
        LaunchedEffect(detailTab, measuredHero, collapsingHero, motion) {
            if (!collapsingHero || measuredHero <= 0) return@LaunchedEffect
            if (detailTab != 0 && !informationOwnsHeader) {
                catalogueHeaderOffset = header.heightOffset
                informationOwnsHeader = true
            }
            if (detailTab == 0 && !informationOwnsHeader && !contentsRequested) return@LaunchedEffect
            val target = (if (detailTab != 0 || contentsRequested) header.heightOffsetLimit
                else catalogueHeaderOffset).coerceIn(header.heightOffsetLimit, 0f)
            if (motion) Animatable(header.heightOffset).animateTo(target,
                spring(dampingRatio = MangaMotion.NavigationDamping, stiffness = 240f)) {
                header.heightOffset = value.coerceIn(header.heightOffsetLimit, 0f)
            } else header.heightOffset = target
            if (detailTab == 0) { informationOwnsHeader = false; contentsRequested = false }
        }
        val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
            state = header, snapAnimationSpec = null, flingAnimationSpec = rememberSplineBasedDecay())
        val scrolling = remember(behavior) { object : NestedScrollConnection by behavior.nestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) headerJump?.cancel()
                return behavior.nestedScrollConnection.onPreScroll(available, source)
            }
        } }
        val follow: @Composable () -> Unit = {
            AnimeDetailFollow(entry, backdrop, !state.libraryReadUnavailable, active && !stageCollapsed, native,
                modifier = Modifier.detailEntrance(arrival, DetailBeat.Play),
                iconsOnly = landscapeStage || phone && width < 280.dp * fontScale,
                onFollow = { controller.setFollowed(subject, entry?.followed != true) },
                onStatus = { controller.setWatchStatus(subject.id, it) }, onTracking = onTracking,
                onPresence = { statusPresent = it })
        }
        val hero: @Composable () -> Unit = {
            if (landscapeStage) {
                val primary: (@Composable (Modifier) -> Unit)? = if (showDock) ({ slot ->
                    playDock(slot.onGloballyPositioned(dockTransfer::recordHome)
                        .detailEntrance(arrival, DetailBeat.Play)
                        .animeDetailDockPresence(false, !toolbarOwnsPlay, movePlay, dockTransferFraction), !toolbarOwnsPlay)
                }) else null
                AnimeDetailStage(subject, canonicalInfo, synopsisInfo.excerpt, liveScores, backdrop, contentTopPadding,
                    stageHeight, compactStage, active && !statusPresent && !discussionChecksPresent && episodeMenuOwner == null,
                    stageCollapsed, primary, follow, arrival, onSummary = { selectDetailTab(1) })
            } else AnimeDetailHero(subject, canonicalInfo, liveScores, wide, compactHero, active, backdrop,
                contentTopPadding = contentTopPadding + if (wide) 8.dp else 0.dp,
                roomForCover = roomForPortraitCover, arrival = arrival, followAction = follow)
        }
        val commentControls: @Composable () -> Unit = {
            if (detailTab == 2 && observedWork != null) {
                AnimeDiscussionSourcesStrip(subject.id, currentDiscussion.checks, backdrop,
                    enabled = active && !statusPresent, canRetry = true,
                    onRetry = { controller.discussion.retry(observedWork, it) },
                    onPresence = { discussionChecksPresent = it }, compact = true)
                DetailAction(Icons.Outlined.Refresh, "刷新评论",
                    enabled = active && !statusPresent && !discussionChecksPresent &&
                        !currentDiscussion.matching && currentDiscussion.sources.none { it.loadingMore },
                    onClick = {
                        currentDiscussion.sources.forEach { controller.discussion.retry(observedWork, it.id) }
                        controller.discussion.retryMatch(observedWork)
                    })
                DetailAction(Icons.Outlined.FilterList, "筛选评论",
                    selected = discussionFilter || discussionFilterChanged,
                    enabled = active && !statusPresent && !discussionChecksPresent,
                    onClick = { discussionFilter = !discussionFilter })
            }
        }
        // Observe availability outside the tab content. Re-opening a tab, appending
        // comments or picking a different recommendation source is not a new arrival.
        val showReceipts = active && !statusPresent && !discussionChecksPresent && episodeMenuOwner == null
        val synopsisArrival = rememberSearchReceipt(subject.id,
            Unit.takeIf { synopsis.isNotBlank() }, showReceipts)
        val commentArrival = rememberSearchReceipt(subject.id,
            observedWork?.referenceId?.takeIf {
                currentDiscussion.sources.any { source ->
                    source.status == ReviewStatus.READY && source.hasWorkReviews && source.reviews.isNotEmpty()
                }
            }, showReceipts)
        val relatedArrival = rememberSearchReceipt(subject.id, Unit.takeIf {
            canonicalInfo != null && state.related.referenceId == canonicalInfo.id && state.related.items.isNotEmpty() ||
                relatedRequests.any { request -> !relatedSourceResults[request]?.items.isNullOrEmpty() }
        }, showReceipts)
        val sectionPane: @Composable (Modifier) -> Unit = { paneModifier ->
            Column(paneModifier) {
                Row(Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 4.dp).heightIn(min = 48.dp)
                    .motionInputGate(active && !statusPresent && !discussionChecksPresent && episodeMenuOwner == null),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).detailEntrance(arrival, DetailBeat.Episodes)) {
                        val minimum = if (desktop && wide) desktopTabContentWidth(detailTabs) else 0.dp
                        val arrivals = Modifier.detailTabArrivals(synopsisArrival, commentArrival, relatedArrival,
                            minimum, MaterialTheme.colorScheme.primary)
                        if (desktop && wide) DesktopSectionTabs(detailTab, detailTabs, ::selectDetailTab,
                            Modifier.widthIn(max = 340.dp * fontScale).fillMaxWidth().then(arrivals), minimumWidth = minimum)
                        else LiquidGlassSurface(backdrop, Modifier.widthIn(max = 320.dp * fontScale.coerceAtMost(1.4f)).fillMaxWidth(),
                            cornerRadius = 24.dp, role = GlassSurfaceRole.NAVIGATION, elevation = 1.dp) {
                            MotionTabs(detailTab, detailTabs, ::selectDetailTab, modifier = arrivals, controlHeight = 48.dp,
                                fontSize = 13.sp, fullWidthIndicator = true)
                        }
                    }
                    if (landscapeStage && showDock) playDock(Modifier.padding(start = 8.dp).width(206.dp * fontScale)
                        .animeDetailDockPresence(true, toolbarOwnsPlay, movePlay, dockTransferFraction), toolbarOwnsPlay)
                    if (!separateCommentTools) commentControls()
                }
                if (separateCommentTools && detailTab == 2 && observedWork != null) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = horizontal).heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("作品评论", Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        commentControls()
                    }
                }
                MotionTabContent(detailTab, Modifier.weight(1f).fillMaxWidth(), soft = true) { target ->
                    sections.SaveableStateProvider(target) {
                        val paneOwnsContent = active && target == detailTab && !statusPresent && episodeMenuOwner == null
                        val paneActive = paneOwnsContent && !discussionChecksPresent
                        when (target) {
                            2 -> if (workReferenceId == null) {
                                if (supportsMetadataLink && !state.libraryReadUnavailable) {
                                    val position = rememberLazyListState()
                                    Box(Modifier.fillMaxSize()) {
                                        LazyColumn(Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(paneActive),
                                            state = position, userScrollEnabled = paneActive,
                                            contentPadding = PaddingValues(start = horizontal, top = 8.dp,
                                                end = horizontal, bottom = listEnd)) {
                                            metadataPicker(paneActive, forComments = true)
                                        }
                                        if (wide) DesktopVerticalScrollbar(position, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                                    }
                                } else AnimeMessage("作品评论暂不可用",
                                    if (state.libraryReadUnavailable) "本机资料关联无法读取，暂不能关联评论。"
                                    else "没有可核对的作品评论来源。", icon = Icons.Outlined.Info)
                            } else if (observedWork == null) {
                                val opening = confirmingWork || readingInformation
                                if (opening) AnimeDiscoveryLoading("正在核对作品评论来源")
                                else AnimeMessage("作品评论尚未载入", detail = state.nativeMetadataError,
                                    action = if (paneActive && canRetryInformation) "重新读取" else null,
                                    onAction = ::retryInformation, icon = Icons.Outlined.Info)
                            } else CommunityPanel(mangaId = "anime:${observedWork.subjectId}:${observedWork.referenceId}",
                                sources = currentDiscussion.sources, loading = currentDiscussion.matching,
                                onMore = { controller.discussion.loadMore(observedWork, it) },
                                onRetry = { controller.discussion.retry(observedWork, it) },
                                onMatch = { _, _ -> }, onRelink = {}, loadReplies = { _, _, _ -> ReviewPage(emptyList()) },
                                modifier = Modifier.fillMaxSize().motionInputGate(paneActive),
                                backdrop = backdrop, active = paneOwnsContent, inputBlocked = discussionChecksPresent,
                                bottomPadding = listEnd,
                                openRevision = discussionOpenRevision,
                                filterOpen = discussionFilter, onFilterDismiss = { discussionFilter = false },
                                onFilterChanged = { discussionFilterChanged = it })
                            1 -> {
                                val position = rememberLazyListState()
                                Box(Modifier.fillMaxSize()) {
                                    LazyColumn(Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(paneActive),
                                        state = position, userScrollEnabled = paneActive,
                                        contentPadding = PaddingValues(start = horizontal, end = horizontal, bottom = listEnd)) {
                                        item(key = "description") {
                                            if (synopsis.isNotBlank() || tagOwner != null) AnimeDetailDescription(
                                                subject.id, synopsisInfo, tagOwner, paneActive, onTag)
                                            if (synopsis.isBlank() && !checkingCommentWork) {
                                                val issue = state.nativeMetadataError ?: state.detailError
                                                val retry = if (paneActive && canRetryInformation) ::retryInformation else null
                                                when {
                                                    readingInformation -> AnimeDetailStatus("正在读取简介", Icons.Outlined.Info, loading = true)
                                                    metadataSearch != null -> Unit
                                                    issue != null && canMatchCommentWork && state.nativeMetadataError != null -> Unit
                                                    issue != null -> AnimeDiscoveryInlineStatus("简介暂未载入", detail = issue,
                                                        retry = retry)
                                                    else -> AnimeDiscoveryInlineStatus("当前资料没有提供简介", retry = retry,
                                                        retryLabel = "重新查找", showIssue = false)
                                                }
                                            }
                                        }
                                        if (supportsMetadataLink && !state.libraryReadUnavailable) metadataPicker(paneActive)
                                    }
                                    if (wide) DesktopVerticalScrollbar(position, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                                }
                            }
                            3 -> {
                                val position = rememberLazyListState()
                                val relatedReferenceId = canonicalInfo?.id
                                val related = state.related.takeIf { it.referenceId == relatedReferenceId }
                                val relatedItems = related?.items.orEmpty()
                                val relatedGroups = remember(relatedItems) {
                                    val grouped = relatedItems.groupBy { detailRelatedSection(it.relation) }
                                    listOf("前作", "后续", "本篇与番外", "其他版本", "其他关联").mapNotNull { label ->
                                        grouped[label]?.let { label to it }
                                    }
                                }
                                val sourceRows = sourceRecommendations?.items.orEmpty()
                                val checkingSources = state.detailLoading || sourceSearchInProgress
                                val awaitingRelations = !state.libraryReadUnavailable && relatedItems.isEmpty() &&
                                    (relatedReferenceId == null && checkingCommentWork || related?.loading == true)
                                val awaitingRecommendations = if (relatedRequest != null)
                                    sourceRecommendations?.result == null && (ownsRecommendations || checkingSources)
                                else checkingSources
                                var listShown by remember { mutableStateOf(false) }
                                val restoringPosition = position.firstVisibleItemIndex > 0 || position.firstVisibleItemScrollOffset > 0
                                BoxWithConstraints(Modifier.fillMaxSize()) {
                                    val columns = animeDiscoveryColumns(maxWidth, state.discoveryColumns)
                                    val gap = animeDiscoveryGap(columns)
                                    val inset = maxOf(horizontal, animeDiscoveryInset(maxWidth, state.discoveryColumns, columns))
                                    val relationColumns = if (desktop && wide && maxWidth - inset * 2 >= 600.dp * fontScale) 2 else 1
                                    val relationRows = remember(relatedGroups, relationColumns) {
                                        relatedGroups.map { (label, group) -> label to group.chunked(relationColumns) }
                                    }
                                    val recommendationRows = remember(sourceRows, columns) { sourceRows.chunked(columns) }
                                    // Status and choice slots keep their indices while refreshing either section.
                                    val itemCount = 5 + relationRows.sumOf { it.second.size + 1 } + recommendationRows.size
                                    val waitForRestore = !listShown && restoringPosition && sourceRows.isEmpty() && relatedItems.isEmpty() &&
                                        position.firstVisibleItemIndex >= itemCount && (awaitingRelations || awaitingRecommendations)
                                    if (waitForRestore) {
                                        Box(Modifier.fillMaxSize().padding(horizontal = inset, vertical = 8.dp)) {
                                            AnimeDetailStatus("正在恢复相关番剧", Icons.Outlined.Info, loading = true)
                                        }
                                    } else {
                                        SideEffect { listShown = true }
                                        LazyColumn(Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(paneActive),
                                            state = position, userScrollEnabled = paneActive,
                                            contentPadding = PaddingValues(start = inset, end = inset, bottom = listEnd)) {
                                            item(key = "related-heading") {
                                                AnimeSectionTitle("作品关联", subtitle = "Bangumi",
                                                    modifier = Modifier.semantics { heading() })
                                            }
                                            item(key = "related-status") {
                                                when {
                                                    state.libraryReadUnavailable && relatedItems.isEmpty() ->
                                                        AnimeQuietLabel("本机资料关联暂不可读取")
                                                    relatedReferenceId == null && supportsMetadataLink -> Unit
                                                    !canReadRelated && relatedItems.isEmpty() || relatedReferenceId == null ->
                                                        AnimeDiscoveryInlineStatus("关联资料尚未载入",
                                                            retry = if (paneActive && canRetryInformation) ::retryInformation else null)
                                                    related?.loading == true ->
                                                        AnimeDetailStatus(if (relatedItems.isEmpty()) "正在读取关联动画" else "正在更新关联动画",
                                                        Icons.Outlined.Info, loading = true)
                                                    related?.error != null ->
                                                        AnimeDiscoveryInlineStatus(if (relatedItems.isEmpty()) "关联动画暂未载入" else "关联动画更新失败",
                                                        detail = related.error,
                                                        retry = if (paneActive && canReadRelated) controller::retryDetailRelated else null)
                                                    related?.loaded != true -> AnimeDiscoveryInlineStatus("关联动画尚未载入",
                                                        retry = if (paneActive && canReadRelated) controller::retryDetailRelated else null)
                                                    relatedItems.isEmpty() -> AnimeDiscoveryInlineStatus("Bangumi 暂未收录关联动画",
                                                        retry = if (paneActive && canReadRelated) controller::retryDetailRelated else null,
                                                        retryLabel = "刷新", showIssue = false)
                                                    else -> Unit
                                                }
                                            }
                                            if (relatedReferenceId == null && supportsMetadataLink && !state.libraryReadUnavailable)
                                                metadataPicker(paneActive, forRelated = true)
                                            relationRows.forEach { (label, rows) ->
                                                item(key = "related-group:$label") {
                                                    AnimeSectionTitle(label, modifier = Modifier.semantics { heading() })
                                                }
                                                items(rows, key = { "related:${it.first().subject.id}:${it.first().relation}" }) { row ->
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                                                        row.forEach { entry -> key(entry.subject.id, entry.relation) {
                                                            val summary = animeSubjectSummary(entry.subject)
                                                            AnimeSubjectRow(entry.subject,
                                                                listOf(entry.relation, summary).filter(String::isNotBlank).joinToString(" · "),
                                                                modifier = Modifier.weight(1f),
                                                                onOpen = { if (paneActive) onOpenRelated(entry.subject) })
                                                        } }
                                                        if (row.size < relationColumns) Spacer(Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                            item(key = "source-related-heading") {
                                                AnimeSectionTitle("你可能也喜欢",
                                                    subtitle = relatedRequest?.sourceName?.let { "来自 $it" },
                                                    modifier = Modifier.padding(top = 12.dp).semantics { heading() })
                                            }
                                            item(key = "source-related-choices") {
                                                if (relatedRequests.size > 1) AnimeChoiceStrip(relatedRequests.map { source ->
                                                    val count = relatedSourceResults[source]?.items?.size ?: 0
                                                    if (count > 0) "${source.sourceName} · $count" else source.sourceName
                                                },
                                                    relatedRequests.indexOfFirst { it == relatedRequest }, active = paneActive,
                                                    onSelect = { index ->
                                                        if (paneActive) relatedRequests.getOrNull(index)?.let {
                                                            selectedRelatedSource = detailRelatedSourceKey(it)
                                                        }
                                                    })
                                            }
                                            val recommendation = sourceRecommendations
                                            item(key = "source-related-status") {
                                                val retryRecommendations: (() -> Unit)? = if (paneActive && relatedRequest != null &&
                                                    recommendation != null && ownsRecommendations && !recommendation.pending) ({
                                                    if (controller.ownsRelatedSource(relatedRequest)) {
                                                        val current = relatedSourceResults[relatedRequest] ?: recommendation
                                                        if (!current.pending) relatedSourceResults[relatedRequest] =
                                                            current.copy(revision = current.revision + 1)
                                                    }
                                                }) else null
                                                when {
                                                    relatedRequest == null -> {
                                                        if (state.libraryReadUnavailable) AnimeQuietLabel("本机来源关联暂不可读取")
                                                        else if (checkingSources) AnimeDetailStatus("正在核对推荐来源", Icons.Outlined.Search, loading = true)
                                                        else AnimeDiscoveryInlineStatus("当前来源暂不提供相关推荐",
                                                            retry = if (paneActive) ({ onSources(null) }) else null,
                                                            retryLabel = "查看来源", showIssue = false)
                                                    }
                                                    !ownsRecommendations -> {
                                                        if (checkingSources) AnimeDetailStatus("正在核对推荐来源", Icons.Outlined.Search, loading = true)
                                                        else AnimeDiscoveryInlineStatus("推荐来源暂不可用",
                                                        retry = if (paneActive) ({ onSources(null) }) else null,
                                                        retryLabel = "查看来源", showIssue = false)
                                                    }
                                                    recommendation?.pending == true ->
                                                        AnimeDetailStatus(if (sourceRows.isEmpty()) "正在读取来源推荐" else "正在更新来源推荐",
                                                        Icons.Outlined.Info, loading = true)
                                                    recommendation?.result?.isFailure == true ->
                                                        AnimeDiscoveryInlineStatus(if (sourceRows.isEmpty()) "来源推荐暂未载入" else "来源推荐更新失败",
                                                        detail = recommendation.result?.exceptionOrNull()?.message,
                                                        retry = retryRecommendations)
                                                    recommendation?.result?.isSuccess == true && sourceRows.isEmpty() ->
                                                        AnimeDiscoveryInlineStatus("这个来源暂时没有推荐", retry = retryRecommendations,
                                                            retryLabel = "刷新", showIssue = false)
                                                    else -> Unit
                                                }
                                            }
                                            if (relatedRequest != null) items(recommendationRows,
                                                key = { row -> "source-related:${detailRelatedSourceKey(relatedRequest)}:${row.first().id}" }) { row ->
                                                Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(gap)) {
                                                    row.forEach { title -> key(title.sourceId, title.id) {
                                                        AnimeSourceDiscoveryCard(title,
                                                            modifier = Modifier.weight(1f).then(if (ownsRecommendations) Modifier
                                                                else Modifier.semantics { disabled() }),
                                                            list = columns == 1,
                                                            onOpen = {
                                                                if (paneActive && controller.canOpenDetailSourceRelated(relatedRequest, title))
                                                                    onOpenSourceRelated(relatedRequest, title)
                                                            })
                                                    } }
                                                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                                }
                                            }
                                        }
                                        if (wide) DesktopVerticalScrollbar(position, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                                    }
                                }
                            }
                            else -> Column(Modifier.fillMaxSize()
                                .dismissSearchKeyboardOnScroll(paneActive && episodeSearch)
                                .animeLocalFind(paneActive, episodeSearch, detail.episodes.size > 1, ::startEpisodeSearch, ::closeEpisodeSearch)) {
                                fun activateEpisode(episode: AnimeEpisode, sources: Boolean) {
                                    val latest = controller.state.value
                                    if (!active || target != detailTab || statusPresent || discussionChecksPresent ||
                                        latest.resolving || latest.playbackTarget != null ||
                                        episodeQuery.trim().takeIf { episodeSearch }.orEmpty() != search) return
                                    val current = latest.detail?.takeIf { it.subject.id == subject.id }
                                        ?.episodesById?.get(episode.id)?.takeIf { it.subjectId == subject.id } ?: return
                                    launchEpisode = current.id
                                    launchKeyboard = keyboardInput()
                                    returningEpisode = null
                                    if (episodeSearch) { keyboard?.hide(); focus.clearFocus() }
                                    if (sources) onSources(current) else onPlay(current)
                                }
                                val sourceRow: @Composable (Modifier) -> Unit = { rowModifier ->
                                    AnimeDetailSourceRow(first, firstAvailability, firstSourceCount, firstCanRetry, lastSource,
                                        sourceSearchInProgress, hasSourceIssues, paneActive,
                                        rowModifier.detailEntrance(arrival, DetailBeat.Episodes),
                                        checked = state.sourceAggregationCompleted, total = state.sourceAggregationTotal,
                                        driveMatched = first != null && first.id in confirmedDriveEpisodes,
                                        compact = landscapeStage || compactHero, phone = phone, managementInDock = phone && showDock,
                                        onOpen = { onSources(first) },
                                        cloudAction = if (controller.cloud == null) null else ({ short ->
                                            AnimeDetailCloudAction(controller, subject.id, first, short, paneActive) { onCloudSources(first) }
                                        }),
                                        onManage = { onSources(null) })
                                }
                                val scrollSource = !episodeSearch && shortCatalogue
                                if (!episodeSearch && !scrollSource) sourceRow(Modifier.padding(horizontal = horizontal))
                                if (episodeSearch) {
                                    val match = episodes.singleOrNull()?.takeIf { search.isNotEmpty() && paneActive }
                                    Row(Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ChapterSearchField(episodeQuery, {
                                            forgetEpisodeReturn()
                                            episodeQuery = it
                                        }, episodeInputRequest, paneActive, Modifier.weight(1f),
                                            showKeyboardOnOpen = android, showFindShortcut = desktop && wide,
                                            placeholder = "查找全部剧集 · 集号或标题", subject = "剧集",
                                            openMatchKey = match?.let { subject.id to it.id },
                                            onOpenMatch = match?.let { { activateEpisode(it, sources = false) } },
                                            submitSingleMatch = true,
                                            acceptNumpadEnter = true)
                                        if (search.isNotEmpty() && episodeIndex != null &&
                                            sectionWidth >= 352.dp * fontScale) AnimeQuietLabel("${episodes.size} 集")
                                        DetailAction(Icons.Outlined.Close, "收起集数查找", enabled = paneActive,
                                            hitSize = 48.dp, onClick = ::closeEpisodeSearch)
                                    }
                                } else Row(Modifier.fillMaxWidth().heightIn(min = if (phone) 48.dp else 44.dp).padding(horizontal = horizontal)
                                    .detailEntrance(arrival, DetailBeat.Episodes).motionInputGate(paneActive),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    if (main.isNotEmpty() && extra.isNotEmpty()) MotionTabs(selectedTab,
                                        if (desktop && wide) listOf("正片 · ${main.size}", "特别篇 · ${extra.size}") else listOf("正片", "特别篇"),
                                        onSelect = { episodeTab = it }, modifier = Modifier.weight(1f), compact = true,
                                        controlHeight = if (phone) 48.dp else 44.dp, treatment = MotionTabTreatment.Soft)
                                    else AnimeEpisodeCount(selectedEpisodes, completed, Modifier.weight(1f))
                                    if (detail.episodes.isNotEmpty() && state.detailError != null)
                                        AnimeDetailRefreshNotice(state.detailError, backdrop, paneActive, controller::retryCurrentDetail)
                                    if (savedProgress != null && !locateInMenu) DetailAction(Icons.Outlined.MyLocation, "定位上次观看集",
                                        enabled = paneActive, hitSize = if (phone) 48.dp else 44.dp, onClick = ::locateSavedEpisode)
                                    if (detail.episodes.size > 1) {
                                        DetailAction(Icons.Outlined.Search, "查找全部剧集",
                                            enabled = paneActive, hitSize = if (phone) 48.dp else 44.dp,
                                            onClick = ::startEpisodeSearch)
                                        if (!orderInMenu) ChapterOrderControl(episodeReversed, paneActive,
                                            compact = compactTools || sectionWidth < 560.dp * fontScale) {
                                            episodeReversed = !episodeReversed
                                        }
                                        if (compactTools) Box {
                                            var menu by remember { mutableStateOf(false) }
                                            LaunchedEffect(active, detailTab) { if (!active || detailTab != 0) menu = false }
                                            DetailAction(Icons.Outlined.MoreHoriz, "剧集排序与布局", selected = menu,
                                                hitSize = if (desktop) 36.dp else 48.dp, enabled = paneActive, onClick = { menu = true })
                                            AnchoredActionMenu(menu, if (!menu) emptyList() else buildList {
                                                if (locateInMenu) add(ActionMenuEntry("定位上次观看集",
                                                    icon = Icons.Outlined.MyLocation, onClick = ::locateSavedEpisode))
                                                if (orderInMenu) add(ActionMenuEntry(if (episodeReversed) "恢复目录原序" else "倒序查看目录",
                                                    icon = Icons.Outlined.SwapVert) { episodeReversed = !episodeReversed })
                                                add(ActionMenuEntry(if (listPreference) "集数网格" else "分集列表",
                                                    icon = if (listPreference) Icons.Outlined.GridView else Icons.Outlined.ViewList) {
                                                    episodeListChoice = !listPreference
                                                })
                                            }, onDismiss = { menu = false }, backdrop = backdrop, maximumWidth = 194.dp)
                                        } else {
                                            DetailAction(if (listPreference) Icons.Outlined.GridView else Icons.Outlined.ViewList,
                                                if (listPreference) "切换为集数网格" else "切换为分集列表", enabled = paneActive,
                                                onClick = { episodeListChoice = !listPreference })
                                        }
                                    }
                                }
                                groups.SaveableStateProvider("$selectedTab:${search.isNotEmpty()}:$episodeReversed") {
                                    val position = if (selectedTab == 0 && search.isEmpty() && !episodeReversed) scroll
                                        else rememberLazyListState()
                                    SideEffect { if (target == detailTab) activeCatalogScroll = position }
                                    var lastSearch by rememberSaveable(subject.id) { mutableStateOf("") }
                                    LaunchedEffect(search, paneActive) {
                                        if (paneActive && search.isNotEmpty() && lastSearch != search) {
                                            position.requestScrollToItem(0); lastSearch = search
                                        }
                                    }
                                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                                        val freeWidth = maxWidth - horizontal * 2
                                        val listRows = search.isNotEmpty() || listPreference
                                        val columns = if (listRows && phone) 1
                                            else if (listRows) ((freeWidth + 8.dp) / (282.dp * fontScale + 8.dp)).toInt().coerceIn(1, 3)
                                            else animeEpisodeGridColumns(freeWidth, fontScale, wide)
                                        val rows = remember(episodes, columns) { episodes.chunked(columns) }
                                        val showStatus = episodes.isEmpty()
                                        val missingResume = savedProgress != null && savedEpisode == null && !state.detailLoading
                                        val showRanges = !episodeSearch && !native && selectedTab == 0 && rows.size > 9 &&
                                            (!phone || !listRows || episodes.size > 24)
                                        val scrollRanges = showRanges && shortCatalogue
                                        val prefix = (if (state.libraryReadUnavailable) 1 else 0) + (if (showStatus) 1 else 0) +
                                            (if (missingResume) 1 else 0) + (if (scrollSource) 1 else 0) + (if (scrollRanges) 1 else 0)
                                        var anchorEpisode by rememberSaveable(position, selectedTab, search, episodeReversed) {
                                            mutableStateOf<String?>(null)
                                        }
                                        var anchorColumns by rememberSaveable(position, selectedTab, search, episodeReversed) {
                                            mutableIntStateOf(columns)
                                        }
                                        var anchorOffset by rememberSaveable(position, selectedTab, search, episodeReversed) {
                                            mutableIntStateOf(0)
                                        }
                                        val returning = returningEpisode
                                        val windowFocused = LocalWindowInfo.current.isWindowFocused
                                        LaunchedEffect(position, returning, windowFocused, episodes, columns, prefix, paneActive,
                                            state.detailLoading, episodeIndex, search) {
                                            if (!paneActive || returning == null || !windowFocused) return@LaunchedEffect
                                            val index = episodes.indexOfFirst { it.id == returning && it.subjectId == subject.id }
                                            if (index < 0 && (state.detailLoading || search.isNotEmpty() && episodeIndex == null))
                                                return@LaunchedEffect
                                            if (index >= 0 && locateRevision == appliedLocate) {
                                                val row = index / columns
                                                val rowKey = "episodes:" + rows[row].first().id
                                                withFrameNanos { }
                                                if (!position.isScrollInProgress) {
                                                    if (position.layoutInfo.visibleItemsInfo.none { it.key == rowKey }) {
                                                        position.scrollToItem(prefix + row)
                                                        withFrameNanos { }
                                                    }
                                                    if (launchKeyboard && keyboardInput() && returningEpisode == returning &&
                                                        position.layoutInfo.visibleItemsInfo.any { it.key == rowKey })
                                                        runCatching { episodeFocus.requestFocus() }
                                                }
                                                anchorColumns = columns
                                            }
                                            if (returningEpisode == returning) forgetEpisodeReturn()
                                        }
                                        LaunchedEffect(position, columns, episodes, prefix, paneActive, returning) {
                                            if (!paneActive || episodes.isEmpty() || returning != null) return@LaunchedEffect
                                            val anchor = anchorEpisode
                                            if (anchorColumns != columns && anchor != null && locateRevision == appliedLocate) {
                                                val index = episodes.indexOfFirst { it.id == anchor }
                                                if (index >= 0) position.scrollToItem(prefix + index / columns, anchorOffset)
                                            }
                                            anchorColumns = columns
                                            snapshotFlow {
                                                if (position.isScrollInProgress) return@snapshotFlow null
                                                val first = position.firstVisibleItemIndex
                                                val key = position.layoutInfo.visibleItemsInfo.firstOrNull { it.index == first }?.key as? String
                                                key?.let { it to position.firstVisibleItemScrollOffset }
                                            }.collect { visible ->
                                                if (visible != null) {
                                                    anchorEpisode = visible.first.takeIf { it.startsWith("episodes:") }?.removePrefix("episodes:")
                                                    anchorOffset = visible.second
                                                }
                                            }
                                        }
                                        val locateMotion = motion && !LocalTouchExplorationEnabled.current
                                        val landing = remember(position) { Animatable(0f) }
                                        var locatedId by remember(position) { mutableStateOf<String?>(null) }
                                        val landingInk = MaterialTheme.colorScheme.onPrimaryContainer
                                        LaunchedEffect(locateRevision, selectedTab, episodes, columns, paneActive, prefix, position,
                                            savedEpisode?.id, state.detailLoading, locateMotion) {
                                            if (!paneActive || locateRevision == appliedLocate || search.isNotEmpty()) return@LaunchedEffect
                                            val id = locateTargetId ?: return@LaunchedEffect
                                            if (controller.state.value.library.firstOrNull { it.subject.id == subject.id }?.resume?.episodeId != id) {
                                                appliedLocate = locateRevision
                                                return@LaunchedEffect
                                            }
                                            val saved = savedEpisode
                                            if (saved == null) {
                                                if (!state.detailLoading) {
                                                    appliedLocate = locateRevision
                                                    if (missingResume) position.scrollToItem(prefix - 1)
                                                }
                                                return@LaunchedEffect
                                            }
                                            val group = if (native || saved.kind == AnimeEpisodeKind.MAIN) 0 else 1
                                            if (selectedTab != group) {
                                                episodeTab = group
                                                return@LaunchedEffect
                                            }
                                            val index = episodes.indexOfFirst { it.id == saved.id }
                                            if (index < 0) return@LaunchedEffect
                                            appliedLocate = locateRevision
                                            val row = prefix + index / columns
                                            val visibleRows = position.layoutInfo.visibleItemsInfo.size
                                            if (locateMotion && visibleRows > 0 && abs(row - position.firstVisibleItemIndex) <= visibleRows)
                                                position.animateScrollToItem(row)
                                            else position.scrollToItem(row)
                                            if (locateMotion) {
                                                locatedId = episodes[index].id
                                                try {
                                                    landing.snapTo(1f)
                                                    landing.animateTo(0f, tween(550, easing = MangaMotion.ExitEasing))
                                                } finally {
                                                    locatedId = null
                                                }
                                            }
                                        }
                                        Column(Modifier.fillMaxSize().detailEntrance(arrival, DetailBeat.Episodes)) {
                                            if (showRanges && !scrollRanges) {
                                                AnimeEpisodeRanges(rows, position, prefix, paneActive, horizontal)
                                            }
                                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                                LazyColumn(Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(paneActive),
                                                    state = position, userScrollEnabled = paneActive,
                                                    contentPadding = PaddingValues(start = horizontal, end = horizontal, top = 4.dp, bottom = listEnd),
                                                    verticalArrangement = Arrangement.spacedBy(if (listRows && phone) 2.dp else 8.dp)) {
                                                    if (scrollSource) item(key = "source-status") { sourceRow(Modifier) }
                                                    if (scrollRanges) item(key = "episode-ranges") {
                                                        AnimeEpisodeRanges(rows, position, prefix, paneActive, 0.dp, inline = true)
                                                    }
                                                    if (state.libraryReadUnavailable) item(key = "library-read-warning") {
                                                        AnimeDetailStatus("临时浏览 · 不保存进度", Icons.Outlined.Info,
                                                            detail = "本地追番记录未能读取，原收藏与观看记录已保留。")
                                                    }
                                                    if (showStatus) item(key = "episode-status") {
                                                        when {
                                                            state.detailLoading -> AnimeDetailStatus(if (detail.episodes.isEmpty()) "正在加载集数" else "正在更新集数",
                                                                Icons.Outlined.Info, loading = true)
                                                            state.detailError != null && detail.episodes.isEmpty() -> AnimeDetailStatus("集数暂不可用",
                                                                Icons.Outlined.CloudOff, detail = state.detailError,
                                                                actionLabel = "重新加载".takeUnless { retiredNativeSource },
                                                                onAction = controller::retryCurrentDetail)
                                                            pendingNativeCatalog != null -> AnimeDetailStatus(if (missingSelectedGroup) "原线路暂不可用" else "原线路尚未加载完整",
                                                                Icons.Outlined.Info, detail = pendingNativeCatalog.notice,
                                                                actionLabel = if (missingSelectedGroup) null else "继续加载原线路",
                                                                onAction = { controller.refreshSource(pendingNativeCatalog.title.sourceId) })
                                                            search.isNotEmpty() && episodeIndex == null && detail.episodes.isNotEmpty() ->
                                                                AnimeDetailStatus("正在查找集数", Icons.Outlined.Search, loading = true)
                                                            search.isNotEmpty() -> AnimeDetailStatus("没有匹配的集数", Icons.Outlined.Search,
                                                                actionLabel = "清除查找", actionIcon = Icons.Outlined.Close, onAction = { episodeQuery = "" })
                                                            else -> AnimeDetailStatus("暂无集数", Icons.Outlined.Info)
                                                        }
                                                    }
                                                    if (missingResume) item(key = "missing-resume") {
                                                        AnimeDetailStatus("上次观看记录已保留", Icons.Outlined.History,
                                                            detail = "当前目录尚未找到对应剧集，不会用其他集替代。",
                                                            actionLabel = "查看作品来源", actionIcon = Icons.Outlined.Link, onAction = { onSources(null) })
                                                    }
                                                    items(rows, key = { row -> "episodes:" + row.first().id }) { row ->
                                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            row.forEach { episode -> key(episode.id) {
                                                                AnimeEpisodeCell(episode, episode.id in completed,
                                                                    episode.id == savedEpisode?.id,
                                                                    state.episodeProgress[episode.id]?.takeIf { it.subjectId == subject.id },
                                                                    controller.episodeAvailability(episode.id, state, confirmedDriveEpisodes),
                                                                    sources = { animeEpisodeSources(episode.id,
                                                                        controller.confirmedPlaybackLines(episode.id, state), controller, state) },
                                                                    backdrop = backdrop, active = active && target == detailTab &&
                                                                        !statusPresent && !discussionChecksPresent &&
                                                                        (episodeMenuOwner == null || episodeMenuOwner == episode.id),
                                                                    libraryAvailable = !state.libraryReadUnavailable,
                                                                    onPlay = { activateEpisode(episode, false) }, onSources = { activateEpisode(episode, true) },
                                                                    onCompleted = { controller.setEpisodeCompleted(episode.id, episode.id !in completed) },
                                                                    listRow = listRows, mobileDirectory = phone,
                                                                    onMenuPresenceChange = { present -> if (present) episodeMenuOwner = episode.id
                                                                        else if (episodeMenuOwner == episode.id) episodeMenuOwner = null },
                                                                    modifier = Modifier.weight(1f)
                                                                        .then(if (episode.id == returning && launchKeyboard)
                                                                            Modifier.focusRequester(episodeFocus) else Modifier)
                                                                        .then(if (episode.id == locatedId) Modifier.drawWithContent {
                                                                        drawContent()
                                                                        val amount = landing.value.coerceIn(0f, 1f)
                                                                        val width = size.width * (.18f + .44f * amount)
                                                                        val stroke = 2.dp.toPx()
                                                                        drawRoundRect(landingInk, Offset((size.width - width) / 2f, size.height - stroke * 2f),
                                                                            Size(width, stroke), CornerRadius(stroke / 2f), alpha = amount)
                                                                    } else Modifier))
                                                            } }
                                                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                                        }
                                                    }
                                                }
                                                if (wide) DesktopVerticalScrollbar(position, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (wide && !landscapeStage) Row(Modifier.width(width).fillMaxHeight().padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.width(workWidth).fillMaxHeight()) {
                val summaryPosition = rememberScrollState()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.fillMaxSize().verticalScroll(summaryPosition)
                        .padding(end = 12.dp, bottom = if (showDock) 8.dp else listEnd)) {
                        hero()
                        val summary = synopsisInfo.excerpt
                        if (desktop && detailTab != 1 && summary.isNotBlank()) {
                            var clipped by remember(summary) { mutableStateOf(false) }
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp).detailEntrance(arrival, DetailBeat.Episodes)) {
                                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = if (compactHero) 3 else 5, overflow = TextOverflow.Ellipsis,
                                    onTextLayout = { clipped = it.hasVisualOverflow })
                                if (clipped) MotionTextButton(onClick = { selectDetailTab(1) }, enabled = active,
                                    contentPadding = PaddingValues(0.dp)) { Text("完整简介") }
                            }
                        }
                    }
                    DesktopVerticalScrollbar(summaryPosition, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                if (showDock)
                    playDock(Modifier.fillMaxWidth().padding(top = 6.dp, end = 12.dp, bottom = bottomInset + 4.dp), true)
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(top = contentTopPadding + 8.dp)) {
                sectionPane(Modifier.fillMaxSize())
            }
        } else Box(Modifier.widthIn(max = if (landscapeStage) 1400.dp else 1080.dp).fillMaxSize()
            .then(if (landscapeStage) Modifier.onGloballyPositioned(dockTransfer::recordPage) else Modifier)) {
            // Like the manga detail, drags outside a tile share the current catalogue's scroll owner.
            val catalogueDrag = Modifier.scrollable(activeCatalogScroll, Orientation.Vertical, reverseDirection = true,
                enabled = active && detailTab == 0 && !statusPresent && !discussionChecksPresent &&
                    !discussionFilter && episodeMenuOwner == null)
            Column(Modifier.fillMaxSize().then(if (detailTab == 0) Modifier.nestedScroll(scrolling) else Modifier)) {
                Box(Modifier.fillMaxWidth().clipToBounds().then(catalogueDrag)
                    .layout { measurable, constraints ->
                        val content = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                        val expanded = content.height
                        if (measuredHero != expanded) measuredHero = expanded
                        val limit = -expanded.toFloat()
                        if (header.heightOffsetLimit != limit) {
                            val previousLimit = header.heightOffsetLimit
                            val fullyCollapsed = previousLimit < 0f && header.heightOffset <= previousLimit + 1f
                            header.heightOffsetLimit = limit
                            header.heightOffset = if (fullyCollapsed) limit else header.heightOffset.coerceIn(limit, 0f)
                        }
                        val offset = header.heightOffset.roundToInt().coerceIn(-expanded, 0)
                        // The artwork moves under Back; only the pinned section controls need a safe floor.
                        val visible = maxOf(toolbarPixels, expanded + offset).coerceIn(constraints.minHeight, constraints.maxHeight)
                        layout(content.width, visible) {
                            content.placeRelative(0, offset)
                        }
                    }) { hero() }
                sectionPane(Modifier.weight(1f).fillMaxWidth().then(catalogueDrag))
            }
            if (showDock && !landscapeStage) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.BottomCenter) {
                playDock(Modifier.fillMaxWidth(), true)
            }
        }
    }
}

/** A short stroke at the tab edge. Never guess a cell in a scrolled desktop rail. */
private fun Modifier.detailTabArrivals(synopsis: State<Float>, comments: State<Float>, related: State<Float>,
    minimum: Dp, tint: Color): Modifier = drawWithContent {
    drawContent()
    if (size.width < minimum.toPx() || size.width < 160.dp.toPx()) return@drawWithContent
    val cell = size.width / 4f
    fun mark(index: Int, phase: Float) {
        if (phase <= 0f || phase >= 1f) return
        val slot = if (layoutDirection == LayoutDirection.Rtl) 3 - index else index
        val width = minOf(cell * .44f, 28.dp.toPx()) * MangaMotion.EnterEasing.transform(phase)
        val stroke = 2.dp.toPx()
        val strength = minOf(phase / .20f, (1f - phase) / .80f)
        drawRoundRect(tint, Offset((slot + .5f) * cell - width / 2f, size.height - 2f * stroke),
            Size(width, stroke), cornerRadius = CornerRadius(stroke / 2f), alpha = strength)
    }
    mark(1, synopsis.value)
    mark(2, comments.value)
    mark(3, related.value)
}

/** Keep a failed refresh beside the last real rows, with one read revision per catalogue. */
private data class AnimeDetailRecommendations(
    val result: Result<List<AnimeSourceTitle>>? = null,
    val items: List<AnimeSourceTitle> = emptyList(),
    val revision: Int = 0,
    val completedRevision: Int = -1,
) {
    val pending: Boolean get() = revision != completedRevision
}

private fun detailRelatedSourceKey(request: AnimeRelatedSourceRequest): String =
    "${request.sourceId}:${request.titleId}:${request.titleUrl}"

private fun detailRelatedSection(relation: String): String = when (relation) {
    "前传" -> "前作"
    "续集" -> "后续"
    "主线故事", "番外篇", "衍生" -> "本篇与番外"
    "总集篇", "全集", "不同演绎" -> "其他版本"
    else -> "其他关联"
}

/** Use the current same-kind continuation; do not advance a completed watch into a known future release. */
private fun detailPlayTarget(controller: AnimeController, state: AnimeScreenState, detail: AnimeDetail,
    progress: AnimeWatchProgress?): AnimeController.ContinuationTarget? {
    val subjectId = detail.subject.id
    val target = controller.continuationTarget(subjectId, progress) ?: return null
    val candidate = detail.episodesById[target.episode.id]?.takeIf { it.subjectId == subjectId } ?: return null
    if (progress != null && target.followsCompleted &&
        controller.episodeAvailability(candidate.id, state) == AnimeEpisodeAvailability.UPCOMING &&
        state.episodeProgress[candidate.id]?.let { controller.historyDownloadGeneration(subjectId, it) } == null &&
        (progress.localDownloadId == null ||
            controller.offlineContinuation(subjectId, progress, controller.downloads.state.value.entries) == null)) {
        val saved = controller.savedResumeEpisode(detail, progress) ?: return null
        return detail.episodesById[saved.id]?.takeIf { it.subjectId == subjectId }
            ?.let { AnimeController.ContinuationTarget(it) }
    }
    return AnimeController.ContinuationTarget(candidate, target.followsCompleted)
}

private fun detailResumeCheckpoint(state: AnimeScreenState, subjectId: String,
    saved: AnimeWatchProgress): AnimeWatchProgress? = state.episodeProgress[saved.episodeId]?.takeIf {
    it.subjectId == subjectId && it.updatedAt == saved.updatedAt && it.assetId == saved.assetId &&
        it.localDownloadId == saved.localDownloadId && it.completed == saved.completed && it.positionMs == saved.positionMs
}

/** Only the native per-episode checkpoint can reopen a proven offline target. */
private fun detailOfflineProgress(state: AnimeScreenState, subjectId: String, episode: AnimeEpisode?,
    previous: AnimeWatchProgress?, followsCompleted: Boolean): AnimeWatchProgress? {
    if (previous == null) return null
    val progress = if (!followsCompleted && (!previous.completed || episode != null))
        detailResumeCheckpoint(state, subjectId, previous)
        else episode?.let { state.episodeProgress[it.id]?.takeIf { row -> row.subjectId == subjectId } }
    return progress?.takeIf { it.localDownloadId != null }
}

private fun LazyListScope.nativeMetadataPicker(
    linked: AnimeSubject?,
    provenance: String?,
    search: AnimeNativeMetadataSearch?,
    active: Boolean,
    query: String,
    reviewedId: String?,
    unlink: Boolean,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onReview: (String) -> Unit,
    onRequestUnlink: (Boolean) -> Unit,
    onSave: (String?) -> Unit,
    onClose: () -> Unit,
    forComments: Boolean,
    forRelated: Boolean,
    automaticPending: Boolean,
    automaticError: String?,
    onRetryAutomatic: (() -> Unit)?,
) {
    item(key = "native-metadata") {
        if (automaticPending && search == null && linked == null) {
            AnimeDetailStatus(when {
                forComments -> "正在核对作品评论来源"
                forRelated -> "正在核对前作与续集"
                else -> "正在查找简介与作品资料"
            }, Icons.Outlined.Search, loading = true)
            return@item
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AnimeSectionTitle(
                when {
                    forComments -> "查找作品评论"
                    forRelated -> "查找前作与续集"
                    else -> "补充资料"
                },
                when {
                    forComments -> "确认同一部番剧和季度后，可读取 Bangumi 等来源的作品评论。"
                    forRelated -> "确认同一季度的作品后，可查看前作、续集与番外。"
                    else -> linked?.let {
                        val work = listOfNotNull(it.title, it.year?.toString()).joinToString(" · ")
                        if (provenance == null) work else listOfNotNull(work.takeIf(String::isNotBlank), provenance).joinToString("\n")
                    }
                },
            ) {
                if (search == null) MotionTextButton(onClick = onSearch,
                    enabled = active && query.isNotBlank(), modifier = Modifier.heightIn(min = 44.dp)) {
                    Text(if (linked == null) "关联 Bangumi" else "更换关联")
                } else {
                    MotionIconButton(onClick = onClose, enabled = active && !search.saving,
                        modifier = Modifier.size(44.dp), tooltip = "关闭资料选择") {
                        Icon(Icons.Outlined.Close, null, Modifier.size(18.dp))
                    }
                }
            }
            if (search == null && automaticError != null)
                AnimeDiscoveryInlineStatus(automaticError, retry = onRetryAutomatic.takeIf { active })
            if (search == null && remember { query.isBlank() })
                AnimeTextField(query, onQueryChange, "全名或原名", enabled = active)
            if (search != null) {
                val editable = active && !search.saving
                if (unlink && linked != null) {
                    Text("解除 ${linked.title} 的资料与评论关联？", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MotionTextButton(onClick = { onRequestUnlink(false) }, enabled = editable) { Text("保留关联") }
                        MotionButton(onClick = { onSave(null) }, enabled = editable) { Text("解除关联") }
                    }
                } else {
                    AnimeTextField(query, onQueryChange, "全名或原名", enabled = editable,
                        onSubmit = { if (editable && query.isNotBlank()) onSearch() })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MotionTextButton(onClick = onSearch, enabled = editable && query.isNotBlank()) { Text("搜索 Bangumi") }
                        if (linked != null) MotionTextButton(onClick = { onRequestUnlink(true) }, enabled = editable) {
                            Text("解除关联")
                        }
                    }
                }
                when {
                    search.saving -> AnimeDetailStatus("正在保存资料关联", Icons.Outlined.Info, loading = true)
                    search.loading -> AnimeDetailStatus("正在查找 ${search.query}", Icons.Outlined.Search, loading = true)
                    search.error != null -> AnimeDetailStatus("资料操作未完成", Icons.Outlined.Info, detail = search.error)
                    !unlink && search.candidates.isEmpty() -> AnimeQuietLabel("未找到 ${search.query} 的资料，可用原名或加上季度再搜索。")
                    !unlink -> AnimeQuietLabel("选择相同作品与季度，补充剧集与评论资料。")
                }
            }
        }
    }
    if (search != null && !unlink) items(search.candidates, key = { "metadata:${it.id}" }) { candidate ->
        val reviewed = candidate.id == reviewedId
        val enabled = active && !search.saving
        Column(Modifier.motionInputGate(enabled)) {
            AnimeSubjectRow(candidate, subtitle = listOfNotNull(
                candidate.year?.toString(), candidate.episodeCount?.let { "$it 集" },
                "#${candidate.id.substringAfter(':')}",
                candidate.originalTitle.takeIf { it.isNotBlank() && it != candidate.title },
            ).joinToString(" · "), onOpen = { if (enabled) onReview(candidate.id) }, trailing = {
                if (reviewed || candidate.id == linked?.id) Icon(Icons.Outlined.Check, "已选择", Modifier.size(18.dp))
            })
            if (reviewed && candidate.id != linked?.id) {
                Column(Modifier.padding(start = 68.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(candidate.title, style = MaterialTheme.typography.bodyMedium)
                    MotionButton(onClick = { onSave(candidate.id) }, enabled = enabled,
                        modifier = Modifier.heightIn(min = 44.dp)) { Text("确认关联") }
                }
            }
        }
    }
}

/** Keep a short subtitle together when the break after a full-width colon still fits in two lines. */
@Composable
private fun phoneAnimeHeading(title: String, style: TextStyle, width: Dp): String {
    val split = title.indexOf('：')
    if (split !in 2 until title.lastIndex || '\n' in title) return title
    val measurer = rememberTextMeasurer()
    val room = with(LocalDensity.current) { width.roundToPx() }
    return remember(measurer, room, style, title) {
        if (measurer.measure(title, style, maxLines = 1).size.width <= room) return@remember title
        val candidate = title.take(split + 1) + "\n" + title.drop(split + 1).trimStart()
        if (measurer.measure(candidate, style, maxLines = 2).size.width <= room) candidate else title
    }
}

@Composable
private fun AnimeDetailHero(
    subject: AnimeSubject,
    metadata: AnimeSubject?,
    scores: List<AnimeSourceScore>,
    wide: Boolean,
    compact: Boolean,
    active: Boolean,
    backdrop: HazeState,
    contentTopPadding: Dp,
    roomForCover: Boolean,
    arrival: State<Float>?,
    followAction: @Composable () -> Unit,
) {
    val surface = MaterialTheme.colorScheme.surface
    val colors = MaterialTheme.colorScheme
    val facts = animeDetailFacts(subject, metadata)
    val alternateTitle = listOfNotNull(subject.originalTitle, metadata?.originalTitle, metadata?.title)
        .firstOrNull { it.isNotBlank() && it != subject.title }
    val artwork = metadata?.takeIf { subject.coverUrl.isBlank() && it.coverUrl.isNotBlank() } ?: subject
    val context = LocalMangaContext.current
    val motion = LocalMotionEnabled.current
    val accessibility = LocalGlassAccessibilitySettings.current
    val opaque = accessibility.reduceTransparency || accessibility.increaseContrast
    val density = LocalDensity.current
    val desktop = platformKind == PlatformKind.DESKTOP
    val posterPanel = desktop && wide && !compact
    BoxWithConstraints(Modifier.fillMaxWidth().clip(if (wide) RoundedCornerShape(20.dp) else RoundedCornerShape(0.dp))) {
        val phone = platformKind == PlatformKind.ANDROID && !wide && maxWidth < 650.dp
        val gutter = if (phone) 16.dp else if (compact) 12.dp else 18.dp
        val bottomGutter = if (phone) 8.dp else if (compact) 6.dp else 14.dp
        val innerWidth = (maxWidth - gutter * 2).coerceAtLeast(1.dp)
        val stacked = wide && !compact || innerWidth < 245.dp * density.fontScale.coerceAtLeast(1f)
        val posterWidth = when {
            posterPanel -> minOf(innerWidth * .64f, 184.dp)
            phone && compact -> minOf(innerWidth * .25f, 72.dp)
            phone -> minOf(innerWidth * .32f, if (roomForCover) 124.dp else 104.dp)
            stacked -> minOf(innerWidth * .58f, if (wide) 200.dp else 120.dp)
            compact -> minOf(innerWidth * .28f, 82.dp)
            roomForCover -> minOf(innerWidth * .39f, 164.dp)
            else -> minOf(innerWidth * .34f, 128.dp)
        }
        val imageWidth = with(density) { (posterWidth.roundToPx() * (if (phone) 2 else 3)).coerceIn(1, 1200) }
        val source = animePosterSourceId(artwork)
        var decoded by remember(source, artwork.coverUrl) { mutableStateOf<CoilImage?>(null) }
        val request = remember(context, artwork.coverUrl, source, imageWidth, motion) {
            artwork.coverUrl.takeIf(String::isNotBlank)?.let { url -> ImageRequest.Builder(imagePlatformContext(context)).animeArtwork(url, source)
                .softwareBitmap().size(imageWidth, imageWidth * 3 / 2).crossfade(if (motion) MangaMotion.Quick else 0).build()
            }
        }
        val painter = key(source, artwork.coverUrl) {
            rememberAsyncImagePainter(request, contentScale = ContentScale.Fit, onSuccess = { decoded = it.result.image })
        }
        val hue = rememberAnimePosterTint(artwork.coverUrl, source, decoded)
        val washTone = hue?.takeUnless { posterPanel || opaque }
        val washAmount = animateFloatAsState(if (washTone == null) 0f else 1f,
            if (motion && !opaque) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(),
            label = "anime-poster-wash")
        Box(Modifier.matchParentSize().mangaHazeSource(backdrop).background(surface).drawWithCache {
            val x = gutter.toPx() + posterWidth.toPx() * .48f
            val origin = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - x else x, size.height * .36f)
            val radius = maxOf(size.width * (if (phone) .94f else .54f), size.height * .68f, 1f)
            val wash = washTone?.let { Brush.radialGradient(
                0f to lerp(surface, it, .25f), .56f to lerp(surface, it, .12f),
                1f to surface.copy(alpha = 0f), center = origin, radius = radius) }
            // Bring the poster tint behind the follow control, then match the paper at the tab rail.
            val fade = if (phone && wash != null) Brush.verticalGradient(
                .80f to surface.copy(alpha = 0f), 1f to surface) else null
            onDrawBehind {
                if (wash != null) drawCircle(wash, radius, origin, alpha = washAmount.value)
                if (fade != null) drawRect(fade)
            }
        })
        val poster: @Composable () -> Unit = {
            Box(Modifier.width(posterWidth).aspectRatio(2f / 3f).detailEntrance(arrival, DetailBeat.Title).mangaCoverCard(
                if (posterPanel) 7.dp else 12.dp, shadowRadius = if (posterPanel) 5.dp else 8.dp)
                .background(hue?.takeUnless { opaque }?.let { lerp(surface, it, .18f) } ?: colors.surfaceContainerLow),
                contentAlignment = Alignment.Center) {
                if (decoded == null) Icon(Icons.Outlined.Tv, null, Modifier.size(26.dp), tint = colors.onSurfaceVariant)
                if (artwork.coverUrl.isNotBlank()) Image(painter, contentDescription = null,
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().mangaHazeSource(backdrop))
            }
        }
        if (phone) {
            // Use the same vertical space for artwork, identity and follow controls. A missing
            // poster should not reserve a blank third of the viewport or push episodes below it.
            val hasCover = artwork.coverUrl.isNotBlank()
            val shortTitle = compact || density.fontScale > 1.2f
            val titleStyle = animeWorkTitleStyle(large = true).copy(
                fontSize = if (shortTitle) 20.sp else 23.sp, lineHeight = if (shortTitle) 25.sp else 29.sp)
            val headingText = phoneAnimeHeading(subject.title.ifBlank { subject.originalTitle }, titleStyle,
                if (hasCover) innerWidth - posterWidth - 14.dp else innerWidth)
            Row(Modifier.fillMaxWidth().padding(start = gutter, end = gutter,
                top = contentTopPadding + if (compact) 4.dp else 10.dp, bottom = bottomGutter),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (hasCover) poster()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(headingText, Modifier.detailEntrance(arrival, DetailBeat.Title).semantics { heading() },
                        style = titleStyle, maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
                    if (!shortTitle && alternateTitle != null) Text(alternateTitle, Modifier.detailEntrance(arrival, DetailBeat.Title),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (facts.isNotBlank()) Text(facts, Modifier.detailEntrance(arrival, DetailBeat.Title),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    AnimeDetailRatingLinks(subject, metadata, scores, active,
                        (if (scores.isEmpty()) Modifier else Modifier.fillMaxWidth()).detailEntrance(arrival, DetailBeat.Title))
                    followAction()
                }
            }
            return@BoxWithConstraints
        }
        val information: @Composable (Modifier) -> Unit = { infoModifier ->
            Column(infoModifier, verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp)) {
                Text(subject.title.ifBlank { subject.originalTitle }, Modifier.detailEntrance(arrival, DetailBeat.Title).semantics { heading() },
                    style = animeWorkTitleStyle(large = true).copy(fontSize = if (posterPanel) 30.sp else if (compact) 20.sp else 25.sp,
                        lineHeight = if (posterPanel) 37.sp else if (compact) 25.sp else 31.sp),
                    maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
                if (alternateTitle != null && !compact) Text(alternateTitle, Modifier.detailEntrance(arrival, DetailBeat.Title),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (facts.isNotBlank()) Text(facts, Modifier.detailEntrance(arrival, DetailBeat.Title),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                AnimeDetailRatingLinks(subject, metadata, scores, active,
                    (if (scores.isEmpty()) Modifier else Modifier.fillMaxWidth()).detailEntrance(arrival, DetailBeat.Title))
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = gutter, end = gutter,
            top = contentTopPadding + if (compact) 6.dp else 18.dp, bottom = bottomGutter),
            verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 14.dp)) {
            if (stacked) {
                if (posterPanel) Box(Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center) { poster() }
                else Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) { poster() }
                information(Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically) { poster(); information(Modifier.weight(1f)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) { followAction() }
        }
    }
}

/** A candidate can be a whole-season share, not a verified playback line for the current episode. */
@Composable
private fun AnimeDetailCloudAction(controller: AnimeController, subjectId: String, focus: AnimeEpisode?,
    short: Boolean, active: Boolean, onOpen: () -> Unit) {
    val projected by controller.driveResults.collectAsStateWithLifecycle()
    val indexed by controller.indexResults.collectAsStateWithLifecycle()
    val files = projected?.takeIf { it.first == subjectId }?.second
    val index = indexed?.takeIf { it.first == subjectId }?.second
    val fileCount = remember(files?.items, focus?.id) { files?.cloudMatchCount(focus) ?: 0 }
    val shares = remember(index?.rows) { index?.cloudShareCount ?: 0 }
    val count = fileCount + shares
    val scanning = !files?.running.isNullOrEmpty()
    val failed = !files?.failures.isNullOrEmpty()
    val busy = index == null || index.busy || scanning
    val progress = index?.takeIf { it.busy && it.total > 0 && it.searched in 1 until it.total }
    val result = rememberSearchReceipt(subjectId to focus?.id, Unit.takeIf { count > 0 }, active)
    val status = remember(index, fileCount, scanning, failed) {
        index?.cloudStatus(fileCount, scanning, failed) ?: "查找中"
    }
    MotionTextButton(onOpen, enabled = active,
        modifier = Modifier.heightIn(min = 48.dp).semantics { stateDescription = status },
        contentPadding = PaddingValues(horizontal = if (short) 4.dp else 8.dp)) {
        if (!short) {
            Box(Modifier.size(17.dp).searchReceipt(result), contentAlignment = Alignment.Center) {
                when {
                    active && progress != null -> MotionBusyIndicator({ progress.searched.toFloat() / progress.total },
                        Modifier.size(15.dp), strokeWidth = 1.5.dp)
                    active && busy -> MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
                    !busy && (index?.error != null || failed) && count == 0 ->
                        Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                    else -> Icon(Icons.Outlined.Cloud, null)
                }
            }
            Spacer(Modifier.width(5.dp))
        }
        Text("网盘", maxLines = 1, softWrap = false)
        if (count > 0 && !short) Text(if (count > 99) "99+" else count.toString(),
            Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            maxLines = 1, softWrap = false)
    }
}

@Composable
private fun AnimeDetailSourceRow(
    episode: AnimeEpisode?,
    availability: AnimeEpisodeAvailability?,
    sourceCount: Int,
    canRetry: Boolean,
    lastSource: Pair<String, String>?,
    looking: Boolean,
    hasIssues: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    phone: Boolean = false,
    managementInDock: Boolean = false,
    driveMatched: Boolean,
    checked: Int,
    total: Int,
    onOpen: () -> Unit,
    cloudAction: (@Composable (short: Boolean) -> Unit)?,
    onManage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val checking = if (total > 0 && checked < total) "正在核对 $checked/$total" else "正在核对本集"
    val matched = availability == AnimeEpisodeAvailability.MATCHED
    val problem = availability == AnimeEpisodeAvailability.RECENTLY_FAILED
    val caption = when (availability) {
        AnimeEpisodeAvailability.MATCHED -> listOfNotNull(
            "$sourceCount 个在线来源".takeIf { sourceCount > 0 }, "网盘已匹配".takeIf { driveMatched }
        ).joinToString(" · ").ifBlank { "本集已匹配" }
        AnimeEpisodeAvailability.CHECKING -> checking
        AnimeEpisodeAvailability.UNMATCHED -> "暂无匹配 · 查找来源"
        AnimeEpisodeAvailability.RECENTLY_FAILED -> if (canRetry) "播放失败 · 可重试" else "来源暂不可用"
        AnimeEpisodeAvailability.UPCOMING -> episode?.let { upcomingEpisodeLabel(it, fullDate = true) } ?: "尚未放送"
        null -> when {
            looking -> "正在查找播放来源"
            hasIssues -> "部分来源暂不可用"
            else -> "查看作品来源"
        }
    }
    val context = if (matched) listOfNotNull(lastSource?.let { "上次用 ${it.second}" },
        checking.takeIf { looking }).joinToString(" · ") else ""
    val interaction = remember { MutableInteractionSource() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val inline = maxWidth >= 564.dp * scale
        val shortCloud = maxWidth < (if (managementInDock) 286.dp else 340.dp) * scale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(15.dp))
                .background(when {
                    problem -> colors.errorContainer
                    matched -> colors.secondaryContainer
                    else -> colors.surfaceContainerLow
                })
                .clickable(enabled = active, role = Role.Button, interactionSource = interaction, indication = null,
                    onClickLabel = "查看播放来源", onClick = onOpen)
                .motionPress(interaction, enabled = active)
                .heightIn(min = if (phone) 48.dp else if (compact) 44.dp else 50.dp)
                .padding(horizontal = if (compact || phone) 8.dp else 12.dp, vertical = 6.dp)
                .semantics(mergeDescendants = true) { },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    availability == AnimeEpisodeAvailability.CHECKING || availability == null && looking ->
                        MotionBusyIndicator(Modifier.size(16.dp), color = colors.onSurfaceVariant, strokeWidth = 1.5.dp)
                    problem -> Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(19.dp), tint = colors.error)
                    matched && lastSource != null -> AnimeSourceMark(lastSource.first, lastSource.second, size = 17.dp)
                    else -> Icon(Icons.Outlined.SwapHoriz, null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
                }
                val target = episode?.let(::animeEpisodeLabel)
                val named = episode?.subjectId?.startsWith("native:") == true
                val primary = if (target != null && !named) "$target · $caption" else caption
                val supporting = listOfNotNull(target?.takeIf { named }, context.takeIf(String::isNotBlank)).joinToString(" · ")
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(primary, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold, color = when {
                            problem -> colors.onErrorContainer
                            matched -> colors.onSecondaryContainer
                            else -> colors.onSurface
                        },
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!inline && supporting.isNotBlank()) Text(supporting, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (inline && supporting.isNotBlank()) Text(supporting, Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
            }
            cloudAction?.invoke(shortCloud)
            if (episode != null && !managementInDock)
                DetailAction(Icons.Outlined.Link, "管理作品来源", enabled = active, onClick = onManage)
        }
    }
}

@Composable
private fun AnimeDetailRefreshNotice(error: String, backdrop: HazeState, active: Boolean, onRetry: () -> Unit) {
    var noticeOpen by remember(error) { mutableStateOf(false) }
    LaunchedEffect(active) { if (!active) noticeOpen = false }
    Box {
        DetailAction(Icons.Outlined.CloudOff, "资料刷新失败，查看原因", enabled = active, onClick = { noticeOpen = true })
        CompactGlassPopover(noticeOpen && active, backdrop, onDismiss = { noticeOpen = false }, actionNavigation = true) {
            AnimeQuietLabel(error, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            CompactMenuAction(Icons.Outlined.Refresh, "重新加载资料", onClick = { noticeOpen = false; onRetry() })
        }
    }
}

@Composable
private fun AnimeEpisodeRanges(
    rows: List<List<AnimeEpisode>>,
    position: LazyListState,
    prefix: Int,
    active: Boolean,
    horizontal: Dp,
    inline: Boolean = false,
) {
    val groupHeight = 6
    val scope = rememberCoroutineScope()
    val ranges = remember(rows) { rows.chunked(groupHeight) }
    val motion = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
    val feedback = rememberFeelFeedback()
    var jump by remember(position) { mutableStateOf<Job?>(null) }
    DisposableEffect(position, rows, prefix, active) { onDispose { jump?.cancel() } }
    val selected by remember(position, prefix) {
        derivedStateOf {
            val lastRangeReached = position.canScrollBackward && !position.canScrollForward
            val visibleIndex = if (lastRangeReached) position.layoutInfo.totalItemsCount - 1 else position.firstVisibleItemIndex
            (visibleIndex - prefix).coerceAtLeast(0) / groupHeight
        }
    }
    val rangePosition = rememberLazyListState()
    LaunchedEffect(selected, ranges.size, active) {
        if (active && selected in ranges.indices &&
            rangePosition.layoutInfo.visibleItemsInfo.none { it.index == selected }) {
            rangePosition.scrollToItem(selected)
        }
    }
    LazyRow(Modifier.fillMaxWidth().motionInputGate(active), state = rangePosition,
        contentPadding = PaddingValues(start = horizontal, end = horizontal, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(ranges, key = { _, range -> range.first().first().id }) { index, range ->
            val first = range.first().first()
            val last = range.last().last()
            val label = if (first.id == last.id) animeEpisodeNumber(first.number)
                else "${animeEpisodeNumber(first.number)}–${animeEpisodeNumber(last.number)}"
            val interaction = remember { MutableInteractionSource() }
            val colors = MaterialTheme.colorScheme
            val current = index == selected
            val fill = animateFloatAsState(if (current) 1f else 0f,
                if (motion) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
                label = "episode-range-selection")
            Box(Modifier.clip(RoundedCornerShape(12.dp))
                .drawBehind { drawRect(colors.primaryContainer, alpha = fill.value) }
                .clickable(enabled = active, role = Role.Button, onClickLabel = "跳到第 $label 集",
                    interactionSource = interaction, indication = null,
                    onClick = {
                        jump?.cancel()
                        val target = prefix + index * groupHeight
                        val distance = abs(target - position.firstVisibleItemIndex)
                        if (distance > 0 || position.firstVisibleItemScrollOffset != 0) {
                            if (motion && !current) feedback.perform(FeelEvent.Selection)
                            val nearby = distance <= position.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1) * 2
                            if (inline) position.requestScrollToItem(target)
                            else jump = scope.launch {
                                if (motion && nearby) position.animateScrollToItem(target)
                                else position.scrollToItem(target)
                            }
                        }
                    })
                .motionPress(interaction, enabled = active).heightIn(min = 44.dp)
                .semantics { this.selected = current }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (current) colors.onPrimaryContainer else colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AnimeDetailFollow(
    entry: AnimeLibraryEntry?,
    backdrop: HazeState,
    libraryAvailable: Boolean,
    active: Boolean,
    native: Boolean,
    modifier: Modifier,
    iconsOnly: Boolean,
    onFollow: () -> Unit,
    onStatus: (AnimeWatchStatus) -> Unit,
    onTracking: () -> Unit,
    onPresence: (Boolean) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var trackingAfterStatus by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (!active) {
            open = false
            trackingAfterStatus = false
        }
    }
    val followed = entry?.followed == true
    val status = entry?.takeIf { it.followed }?.status
    val motion = LocalMotionEnabled.current
    val touchExploration = LocalTouchExplorationEnabled.current
    val feedback = rememberFeelFeedback()
    val statusReceipt = rememberSearchReceipt("watch-status", status, active)
    val fill = animateFloatAsState(if (followed) 1f else 0f,
        if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else snap(),
        label = "anime-follow-bookmark")
    Box(modifier) {
        LiquidGlassSurface(backdrop, cornerRadius = 22.dp, role = GlassSurfaceRole.ARTWORK,
            contentColor = MaterialTheme.colorScheme.onSurface, trackPointer = active && libraryAvailable,
            preferSource = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val followLabel = if (followed) "取消追番" else "加入追番"
                MotionTextButton(onClick = {
                    if (motion && !touchExploration) feedback.perform(FeelEvent.Selection)
                    onFollow()
                }, enabled = libraryAvailable && active,
                    modifier = Modifier.heightIn(min = 48.dp).semantics {
                        contentDescription = followLabel
                        stateDescription = if (followed) "已追番" else "未追番"
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                    Box(Modifier.size(17.dp).searchReceipt(statusReceipt).graphicsLayer {
                        val amount = fill.value.coerceIn(0f, 1f)
                        translationY = 2.dp.toPx() * 4f * amount * (1f - amount)
                    }) {
                        Icon(Icons.Outlined.BookmarkBorder, null, Modifier.matchParentSize())
                        Icon(Icons.Filled.Bookmark, null, Modifier.matchParentSize().drawWithContent {
                            val edge = size.height * fill.value.coerceIn(0f, 1f)
                            if (edge > 0f) clipRect(bottom = edge) { this@drawWithContent.drawContent() }
                        }, tint = MaterialTheme.colorScheme.primary)
                    }
                    if (!iconsOnly) {
                        Spacer(Modifier.width(4.dp))
                        val measure = rememberTextMeasurer()
                        val style = LocalTextStyle.current
                        val density = LocalDensity.current
                        val labelWidth = remember(measure, style, density) {
                            with(density) { measure.measure("已追番", style, maxLines = 1).size.width.toDp() }
                        }
                        MotionSwap(followed, Modifier.widthIn(min = labelWidth), scaleContent = false) { saved ->
                            Text(if (saved) "已追番" else "追番", maxLines = 1)
                        }
                    }
                }
                // Anchor the popup to its own trigger rather than the middle of the whole capsule.
                Box {
                    val label = status?.let { "追番状态 · " + animeStatusLabel(it) } ?: "追番状态"
                    val showStatus = !iconsOnly && status != null && LocalDensity.current.fontScale <= 1.3f &&
                        LocalMangaWindow.current.width >= 332.dp * LocalDensity.current.fontScale
                    val triggerSize = if (showStatus) Modifier.size(56.dp, 48.dp)
                        else Modifier.size(if (iconsOnly) 44.dp else 48.dp)
                    MotionIconButton(onClick = { open = true }, enabled = libraryAvailable && active,
                        modifier = triggerSize.semantics {
                            contentDescription = label
                            stateDescription = if (open) "已展开" else "已收起"
                        }, tooltip = label.takeUnless { open }) {
                        if (showStatus) Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
                            MotionSwap(status, scaleContent = false) { choice ->
                                Text(animeStatusLabel(choice), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                            MotionSwap(open) { expanded ->
                                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(15.dp))
                            }
                        } else MotionSwap(open, Modifier.size(20.dp)) { expanded ->
                            Icon(if (expanded) Icons.Outlined.Close else Icons.Outlined.MoreHoriz, null, Modifier.size(18.dp))
                        }
                    }
                    WatchStatusPicker(open, status, native, backdrop,
                        onDismiss = { open = false; trackingAfterStatus = false },
                        onSelect = { option ->
                            if (active && libraryAvailable && status != option) {
                                if (motion && !touchExploration) feedback.perform(FeelEvent.Selection)
                                onStatus(option)
                            }
                        },
                        onTrack = { trackingAfterStatus = true },
                        onPresence = { present ->
                            onPresence(present)
                            if (!present && trackingAfterStatus) {
                                trackingAfterStatus = false
                                if (active) onTracking()
                            }
                        })
                }
            }
        }
    }
}

private fun watchStatusIcon(option: AnimeWatchStatus): ImageVector = when (option) {
    AnimeWatchStatus.WISH -> Icons.Outlined.BookmarkBorder
    AnimeWatchStatus.WATCHING -> Icons.Outlined.PlayArrow
    AnimeWatchStatus.COMPLETED -> Icons.Outlined.DoneAll
    AnimeWatchStatus.ON_HOLD -> Icons.Outlined.Pause
    AnimeWatchStatus.DROPPED -> Icons.Outlined.Block
}

@Composable
private fun WatchStatusPicker(open: Boolean, status: AnimeWatchStatus?, native: Boolean, backdrop: HazeState,
    onDismiss: () -> Unit, onSelect: (AnimeWatchStatus) -> Unit, onTrack: () -> Unit, onPresence: (Boolean) -> Unit) {
    // The popover leaves 48dp outside and 14dp inside. Keep one full touch target per choice.
    val options = AnimeWatchStatus.entries
    val strip = platformKind == PlatformKind.ANDROID && !LocalTouchExplorationEnabled.current &&
        LocalDensity.current.fontScale <= 1.3f && LocalMangaWindow.current.width >= 62.dp + 48.dp * options.size
    if (!strip) {
        AnchoredActionMenu(open, if (!open) emptyList() else buildList {
            options.forEach { option ->
                add(ActionMenuEntry(animeStatusLabel(option), icon = watchStatusIcon(option),
                    selected = option == status) { onSelect(option) })
            }
            if (!native) add(ActionMenuEntry("核对追番进度", icon = Icons.Outlined.Sync, onClick = onTrack))
        }, onDismiss = onDismiss, backdrop = backdrop, onPresenceChange = onPresence)
        return
    }
    CompactGlassPopover(open, backdrop, onDismiss, onPresenceChange = onPresence, maximumWidth = 292.dp,
        initialRevealWidth = 92.dp) {
        val colors = MaterialTheme.colorScheme
        Column(Modifier.fillMaxWidth().semantics { paneTitle = "追番状态" }) {
            Text("追番状态", Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)
                .semantics { heading() }, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                options.forEach { option ->
                    val interaction = remember { MutableInteractionSource() }
                    val current = status == option
                    val ink = if (current) colors.onPrimaryContainer else colors.onSurface
                    Column(Modifier.weight(1f).heightIn(min = 54.dp).clip(RoundedCornerShape(14.dp))
                        .then(if (current) Modifier.background(colors.primaryContainer) else Modifier)
                        .selectable(current, interactionSource = interaction, indication = null, enabled = open,
                            role = Role.RadioButton, onClick = { onDismiss(); onSelect(option) })
                        .motionPress(interaction, enabled = open, pressedScale = .94f)
                        .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                            Icon(watchStatusIcon(option), null, Modifier.size(18.dp), tint = ink)
                            if (current) Box(Modifier.align(Alignment.TopEnd).size(5.dp)
                                .background(ink, CircleShape))
                        }
                        Text(animeStatusLabel(option), color = ink, style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
            if (!native) {
                Spacer(Modifier.height(8.dp))
                CompactMenuAction(Icons.Outlined.Sync, "核对追番进度", enabled = open) {
                    onDismiss()
                    onTrack()
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimeDetailDescription(subjectId: String, synopsis: AnimeSynopsisText, tagOwner: AnimeSubject?,
    active: Boolean, onTag: (AnimeSubject, String) -> Unit) {
    val description = synopsis.text
    val tags = remember(tagOwner?.tags) { tagOwner?.tags.orEmpty().map(String::trim).filter(String::isNotBlank).distinct() }
    var allTags by rememberSaveable(subjectId, tagOwner?.id) { mutableStateOf(false) }
    val duration = if (LocalMotionEnabled.current) MangaMotion.Content else 0
    val tag: @Composable (Int, String, Boolean) -> Unit = { index, label, enabled ->
        DetailTag(label, index, enabled = enabled, largeTouchTarget = true,
            onClickLabel = "搜索${label}番剧", onClick = tagOwner?.let { owner -> ({ onTag(owner, label) }) })
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val alongside = maxWidth >= 748.dp * scale && tags.isNotEmpty() && description.isNotBlank()
        val visibleTags = if (alongside || maxWidth >= 524.dp * scale) 8 else 5
        val summary: @Composable (Modifier) -> Unit = { placement ->
            Column(placement, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(synopsis.heading, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    synopsis.attribution?.let { AnimeQuietLabel(it) }
                }
                Text(description, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp),
                    color = MaterialTheme.colorScheme.onSurface)
            }
        }
        val topics: @Composable (Modifier) -> Unit = { placement ->
            Column(placement) {
                if (alongside) Text("相关标签", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.take(visibleTags).forEachIndexed { index, label -> key(label) { tag(index, label, active) } }
                    if (tags.size > visibleTags) DetailTag(if (allTags) "收起" else "+${tags.size - visibleTags}", tags.size,
                        enabled = active, largeTouchTarget = true,
                        onClickLabel = if (allTags) "收起更多标签" else "展开全部标签", onClick = { allTags = !allTags })
                }
                AnimatedVisibility(allTags && tags.size > visibleTags,
                    enter = expandVertically(tween(duration)) + fadeIn(tween(duration)),
                    exit = shrinkVertically(tween(duration)) + fadeOut(tween(duration))) {
                    FlowRow(Modifier.fillMaxWidth().motionInputGate(active && allTags),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tags.drop(visibleTags).forEachIndexed { index, label ->
                            key(label) { tag(index + visibleTags, label, active && allTags) }
                        }
                    }
                }
            }
        }
        if (alongside) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            summary(Modifier.weight(2f))
            topics(Modifier.weight(1f))
        } else Column(Modifier.widthIn(max = 760.dp * scale).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (tags.isNotEmpty()) topics(Modifier.fillMaxWidth())
            if (description.isNotBlank()) summary(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun AnimeDetailStatus(
    title: String,
    icon: ImageVector,
    detail: String? = null,
    loading: Boolean = false,
    actionLabel: String? = null,
    actionIcon: ImageVector = Icons.Outlined.Refresh,
    onAction: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember(detail) { mutableStateOf(false) }
    val motion = LocalMotionEnabled.current
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (loading) MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
            else Icon(icon, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
            Text(title, Modifier.weight(1f).padding(vertical = 4.dp), style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
            if (!detail.isNullOrBlank()) {
                val label = if (expanded) "收起原因" else "查看原因"
                val angle = animateFloatAsState(if (expanded) 180f else 0f,
                    if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else snap(),
                    label = "anime-detail-disclosure")
                MotionIconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(44.dp), tooltip = label) {
                    Icon(Icons.Outlined.ExpandMore, label, Modifier.size(18.dp).graphicsLayer { rotationZ = angle.value })
                }
            }
            if (actionLabel != null) {
                MotionIconButton(onClick = onAction, modifier = Modifier.size(44.dp), tooltip = actionLabel) {
                    Icon(actionIcon, actionLabel, Modifier.size(18.dp))
                }
            }
        }
        if (!detail.isNullOrBlank()) {
            AnimatedVisibility(expanded, modifier = Modifier.motionInputGate(expanded),
                enter = expandVertically(if (motion) spring(MangaMotion.PanelDamping, MangaMotion.PanelStiffness) else snap(),
                    expandFrom = Alignment.Top),
                exit = shrinkVertically(if (motion) spring(MangaMotion.PanelDamping, MangaMotion.PanelStiffness) else snap(),
                    shrinkTowards = Alignment.Top)) {
                Text(detail, Modifier.padding(start = 24.dp, end = 8.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

private fun upcomingEpisodeLabel(episode: AnimeEpisode, fullDate: Boolean = false): String {
    val date = episode.airDate?.takeIf { it.isNotBlank() } ?: return "尚未放送"
    return "预计 ${if (fullDate) date else date.substringAfter('-')}"
}

@Composable
private fun AnimeEpisodeCell(
    episode: AnimeEpisode,
    completed: Boolean,
    resume: Boolean,
    progress: AnimeWatchProgress?,
    availability: AnimeEpisodeAvailability,
    sources: () -> AnimeEpisodeSources,
    backdrop: HazeState,
    active: Boolean,
    libraryAvailable: Boolean,
    onPlay: () -> Unit,
    onSources: () -> Unit,
    onCompleted: () -> Unit,
    onMenuPresenceChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    listRow: Boolean = false,
    mobileDirectory: Boolean = false,
) {
    var menuVisible by remember(episode.id) { mutableStateOf(false) }
    var menuMounted by remember(episode.id) { mutableStateOf(false) }
    var sourcesAfterMenu by remember(episode.id) { mutableStateOf(false) }
    val feedback = rememberFeelFeedback()
    val acknowledge = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
    val selectEpisode = {
        if (active && !menuMounted) {
            if (acknowledge) feedback.perform(FeelEvent.Selection)
            onPlay()
        }
    }
    val selectSources = { if (active && !menuMounted) onSources() }
    LaunchedEffect(active) { if (!active) { menuVisible = false; sourcesAfterMenu = false } }
    Box(modifier) {
        val openMenu = { if (active && !menuMounted) { menuMounted = true; menuVisible = true } }
        if (listRow) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AnimeEpisodeTile(episode, availability, progress, completed, "上次观看".takeIf { resume },
                active && !menuMounted, selectEpisode, selectSources, modifier = Modifier.weight(1f), listRow = true,
                onMore = openMenu, titleFirst = true, mobileDirectory = mobileDirectory)
            if (mobileDirectory) MotionIconButton(onClick = selectSources, enabled = active && !menuMounted,
                modifier = Modifier.size(48.dp), tooltip = "选择本集来源") {
                Icon(Icons.Outlined.SwapHoriz, "${animeEpisodeLabel(episode)}的播放来源", Modifier.size(19.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            } else MotionIconButton(onClick = openMenu, enabled = active && !menuMounted,
                modifier = Modifier.size(44.dp), tooltip = "本集操作") {
                Icon(Icons.Outlined.MoreHoriz, "本集操作", Modifier.size(18.dp))
            }
        } else AnimeEpisodeTile(episode, availability, progress, completed, "上次观看".takeIf { resume },
            active && !menuMounted, selectEpisode, selectSources, onMore = openMenu, mobileDirectory = mobileDirectory, numberGrid = true)
        if (menuMounted) CompactGlassPopover(menuVisible, backdrop, actionNavigation = true,
            onDismiss = { menuVisible = false; sourcesAfterMenu = false },
            onPresenceChange = { present ->
                onMenuPresenceChange(present)
                if (!present && !menuVisible) {
                    menuMounted = false
                    if (sourcesAfterMenu) { sourcesAfterMenu = false; if (active) onSources() }
                }
            }) {
            val options = sources()
            val openLines = { sourcesAfterMenu = true; menuVisible = false }
            val label = listOfNotNull(animeEpisodeLabel(episode), animeEpisodeSubtitle(episode)).joinToString(" · ")
            AnimeQuietLabel(label, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            if (options.sources.isNotEmpty()) {
                AnimeEpisodeSourceBadges(options, Modifier.padding(horizontal = 10.dp).fillMaxWidth(),
                    enabled = active, onOpen = openLines)
            }
            val status = when {
                options.sources.isNotEmpty() -> "${options.sources.size} 个来源"
                availability == AnimeEpisodeAvailability.UPCOMING -> upcomingEpisodeLabel(episode, fullDate = true)
                else -> null
            }
            AnimeQuietLabel(listOfNotNull(animeWatchProgressDescription(progress, completed), status).joinToString(" · "),
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            CompactMenuAction(if (completed) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                if (completed) "取消已看" else "标记已看", enabled = libraryAvailable,
                onClick = { menuVisible = false; onCompleted() })
            CompactMenuAction(Icons.Outlined.SwapHoriz, "本集播放来源", onClick = openLines)
        }
    }
}
