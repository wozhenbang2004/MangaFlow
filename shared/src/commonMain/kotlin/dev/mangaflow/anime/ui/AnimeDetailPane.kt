package dev.mangaflow.anime.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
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
import dev.mangaflow.anime.AnimeRelatedSubject
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.anime.AnimeSourceScore
import dev.mangaflow.anime.AnimeSourceTitle
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.anime.AnimeWatchStatus
import dev.mangaflow.anime.blocksReview
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.anime.matchesEpisode
import dev.mangaflow.anime.sources.isRetiredAnimeSource
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnimeAgendaTarget
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.CompactGlassPopover
import dev.mangaflow.ui.CompactMenuAction
import dev.mangaflow.ui.CommunityPanel
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.DesktopSearchFocus
import dev.mangaflow.ui.DesktopSectionTabs
import dev.mangaflow.ui.ChoiceMenu
import dev.mangaflow.ui.FittedChoiceTabs
import dev.mangaflow.ui.rememberSearchReceipt
import dev.mangaflow.ui.requestSearchFocus
import dev.mangaflow.ui.searchReceipt
import dev.mangaflow.ui.SearchLayerBackHandler
import dev.mangaflow.ui.dismissSearchKeyboardOnScroll
import dev.mangaflow.ui.ChapterOrderControl
import dev.mangaflow.ui.ChapterSearchField
import dev.mangaflow.ui.DetailAction
import dev.mangaflow.ui.DetailTag
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.MediaDetailTitle
import dev.mangaflow.ui.MediaDetailSynopsis
import dev.mangaflow.ui.ProfileSynopsis
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.data.ReviewPage
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.PlatformNotices
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class AnimeDetailOverlay { INFORMATION, HISTORY }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnimeDetailPane(
    detail: AnimeDetail,
    state: AnimeScreenState,
    controller: AnimeController,
    backdrop: HazeState,
    scroll: LazyListState,
    onPlay: (AnimeEpisode) -> Unit,
    onOpenRelated: (AnimeSubject, AnimeWatchProgress?) -> Unit,
    onTag: (AnimeSubject, String) -> Unit,
    onOpenSourceRelated: (AnimeRelatedSourceRequest, AnimeSourceTitle) -> Unit,
    onSources: (AnimeEpisode?) -> Unit,
    onCloudSources: (AnimeEpisode?) -> Unit,
    onTracking: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    onHeroCollapsed: (Boolean) -> Unit = {},
    registerEpisodeSearchExit: ((() -> Unit)?) -> Unit = {},
    registerInformationOpen: ((() -> Unit)?) -> Unit = {},
    contentTopPadding: Dp = 0.dp,
    agendaTarget: AnimeAgendaTarget? = null,
    onAgendaHandled: () -> Unit = {},
) {
    val subject = detail.subject
    val visit = controller.relatedSourceVisit
    var overlay by remember(controller, subject.id, visit, active) { mutableStateOf<AnimeDetailOverlay?>(null) }
    val interactive = active && overlay == null
    val pageActive by rememberUpdatedState(active)
    fun ownsWork() = pageActive && controller.relatedSourceVisit == visit &&
        controller.state.value.detail?.subject?.id == subject.id
    fun showInformation() {
        if (ownsWork() && overlay == null) overlay = AnimeDetailOverlay.INFORMATION
    }
    // One clock for this work. Episodes, ratings, tab data and the collapsing header change independently.
    val arrival = rememberDetailEntrance(subject.id, active)
    val nativeSource = subject.externalIds["native-source"]
    val native = nativeSource != null
    val retiredNativeSource = nativeSource?.let(::isRetiredAnimeSource) == true
    val douban = subject.canonicalDoubanId() != null
    val supportsMetadataLink = native || douban
    val entry = remember(state.library, subject.id) { state.library.firstOrNull { it.subject.id == subject.id } }
    val hasHistory = !state.libraryReadUnavailable && entry?.resume?.belongsToWatchHistory(subject.id) == true
    fun showHistory() {
        if (ownsWork() && hasHistory && !controller.state.value.libraryReadUnavailable)
            overlay = AnimeDetailOverlay.HISTORY
    }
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
    var showMetadataPicker by remember(subject.id, visit) { mutableStateOf(false) }
    var discussionFilter by remember(subject.id) { mutableStateOf(false) }
    var discussionFilterChanged by remember(subject.id) { mutableStateOf(false) }
    var discussionChecksPresent by remember(subject.id) { mutableStateOf(false) }
    var discussionOpenRevision by rememberSaveable(subject.id) { mutableIntStateOf(0) }
    var statusPresent by remember(subject.id) { mutableStateOf(false) }
    var episodeMenuOwner by remember(subject.id) { mutableStateOf<String?>(null) }
    val sections = rememberSaveableStateHolder()
    val groups = rememberSaveableStateHolder()
    val hasSeries = remember(canonicalInfo?.id, state.related) {
        canonicalInfo != null && state.related.referenceId == canonicalInfo.id &&
            state.related.items.any { it.relation == "前传" || it.relation == "续集" }
    }
    val detailTabs = listOf("选集", "简介", "评论", if (hasSeries) "系列" else "相关")
    LaunchedEffect(controller, subject.id, controller.relatedSourceVisit, active, detailTab, canReadRelated) {
        if (active && canReadRelated) controller.ensureDetailInformation(subject.id)
    }
    fun retryInformation() {
        if (active && canRetryInformation && controller.state.value.detail?.subject?.id == subject.id)
            controller.retryDetailInformation(subject.id)
    }
    fun selectDetailTab(index: Int) {
        if (index != 1) showMetadataPicker = false
        if (index == 2) discussionOpenRevision++
        discussionFilter = false
        detailTab = index
    }
    LaunchedEffect(overlay, hasHistory) {
        if (overlay == AnimeDetailOverlay.HISTORY && !hasHistory) overlay = null
    }
    val commentsVisible = interactive && detailTab == 2 && observedWork != null
    DisposableEffect(controller, observedWork, commentsVisible) {
        if (commentsVisible && observedWork != null) controller.discussion.setVisible(observedWork, true)
        onDispose { if (commentsVisible && observedWork != null) controller.discussion.setVisible(observedWork, false) }
    }
    val inspectRelated = interactive && detailTab == 3
    val relatedRoutes = if (inspectRelated) controller.relatedSourceRoutes.collectAsStateWithLifecycle().value else null
    val (liveRelatedRequests, availableRelatedRequests) = remember(controller, subject.id, inspectRelated, state.sourceBindings,
        state.sourceCatalogs, state.sourceExtensions, state.sourceAggregation, state.detail,
        state.libraryReadUnavailable, relatedRoutes, controller.relatedSourceVisit) {
        if (inspectRelated) {
            val live = controller.relatedSourceRequests(state)
            live to (live + controller.retainedRelatedSourceRequests(state)).distinct()
        } else emptyList<AnimeRelatedSourceRequest>() to emptyList<AnimeRelatedSourceRequest>()
    }
    var leavingRelatedRequests by remember(subject.id) { mutableStateOf(emptyList<AnimeRelatedSourceRequest>()) }
    SideEffect { if (inspectRelated) leavingRelatedRequests = availableRelatedRequests }
    val relatedRequests = if (inspectRelated) availableRelatedRequests else leavingRelatedRequests
    val relatedKeys = remember(relatedRequests) { relatedRequests.associateWith(::detailRelatedSourceKey) }
    var selectedRelatedSource by rememberSaveable(subject.id, "related-source") { mutableStateOf<String?>(null) }
    val relatedSourceResults = remember(controller, subject.id, visit) {
        mutableStateMapOf<AnimeRelatedSourceRequest, AnimeDetailRecommendations>()
    }
    // Keep the displayed catalogue fixed even if another provider becomes ready
    // first. A missing selection can be replaced explicitly from the same section.
    val relatedRequest = if (selectedRelatedSource == null) relatedRequests.firstOrNull()
        else relatedRequests.firstOrNull { relatedKeys[it] == selectedRelatedSource }
    SideEffect {
        if (inspectRelated && relatedRequest != null && selectedRelatedSource == null)
            selectedRelatedSource = relatedKeys[relatedRequest]
    }
    val retainedRecommendations = remember(controller, relatedRequest) {
        relatedRequest?.let(controller::cachedDetailSourceRelated)
    }
    val sourceRecommendations = relatedRequest?.let { request ->
        relatedSourceResults[request] ?: AnimeDetailRecommendations(
            result = retainedRecommendations?.let { Result.success(it) }, items = retainedRecommendations.orEmpty(),
            completedRevision = if (retainedRecommendations != null) 0 else -1)
    }
    val ownsRecommendations = inspectRelated && relatedRequest != null && relatedRequest in liveRelatedRequests &&
        controller.ownsRelatedSource(relatedRequest)
    val relatedLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(inspectRelated, availableRelatedRequests) {
        if (inspectRelated) relatedSourceResults.keys.filterNot { it in availableRelatedRequests }.forEach { relatedSourceResults.remove(it) }
    }
    // Keep every completed selection for this visit. Only the visible confirmed
    // catalogue owns an in-flight request, including after a manual retry.
    if (relatedRequest != null && sourceRecommendations != null && sourceRecommendations.pending &&
        inspectRelated && relatedRequest in liveRelatedRequests) {
        val request = relatedRequest
        val reading = sourceRecommendations
        LaunchedEffect(controller, request, reading.revision, relatedLifecycle) {
            relatedLifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (!controller.ownsRelatedSource(request)) return@repeatOnLifecycle
                val result: Result<List<AnimeSourceTitle>> = try { Result.success(controller.readDetailSourceRelated(request)) }
                catch (cancel: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    Result.failure(IllegalStateException("来源读取已中断，请重试。"))
                }
                catch (failure: Exception) { Result.failure(failure) }
                currentCoroutineContext().ensureActive()
                if (!controller.ownsRelatedSource(request)) return@repeatOnLifecycle
                val current = relatedSourceResults[request] ?: reading
                if (current.revision == reading.revision) relatedSourceResults[request] = current.copy(
                    result = result, items = result.getOrNull() ?: current.items, completedRevision = reading.revision)
            }
        }
    }
    val metadataSearch = state.nativeMetadataSearch?.takeIf { it.subjectId == subject.id }
    var metadataQuery by rememberSaveable(subject.id, "metadata-query") {
        mutableStateOf(subject.title.ifBlank { subject.originalTitle })
    }
    var reviewedMetadata by rememberSaveable(subject.id, "metadata-candidate") { mutableStateOf<String?>(null) }
    var unlinkMetadata by rememberSaveable(subject.id, "metadata-unlink") { mutableStateOf(false) }
    val metadataInput = remember(subject.id) { AnimeSearchInput(metadataQuery, limit = 160) }
    val scope = rememberCoroutineScope()
    fun LazyListScope.metadataPicker(paneActive: Boolean, position: LazyListState,
        forComments: Boolean = false, forRelated: Boolean = false) {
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
            metadataQuery, reviewedMetadata, unlinkMetadata && !forComments, metadataInput, position, scope,
            onQueryChange = {
                metadataQuery = it
                reviewedMetadata = null
            },
            onSearch = {
                reviewedMetadata = null
                unlinkMetadata = false
                controller.searchNativeMetadata(subject.id, metadataQuery)
            },
            onReview = {
                if (metadataSearch != null && controller.state.value.nativeMetadataSearch === metadataSearch &&
                    metadataQuery.trim().take(160) == metadataSearch.query) reviewedMetadata = it
            },
            onRequestUnlink = { unlinkMetadata = it },
            onSave = {
                if (controller.state.value.nativeMetadataSearch === metadataSearch &&
                    (it == null || it == reviewedMetadata && metadataQuery.trim().take(160) == metadataSearch?.query))
                    controller.setNativeMetadata(subject.id, it)
            },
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
    var episodeFilter by rememberSaveable(subject.id, state.libraryRestoreEpoch) { mutableIntStateOf(0) }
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
    var locatePlayable by rememberSaveable(subject.id) { mutableStateOf(false) }
    var locateKeyboard by remember(subject.id, visit) { mutableStateOf(false) }
    var locatingAgenda by remember(subject.id, visit) { mutableStateOf<AnimeAgendaTarget?>(null) }
    val catalogue = remember(detail.episodes, subject.id) {
        if (detail.episodes.all { it.subjectId == subject.id }) detail.episodes
        else detail.episodes.filter { it.subjectId == subject.id }
    }
    val (main, extra) = remember(catalogue, native) {
        if (native) catalogue to emptyList() else catalogue.partition { it.kind == AnimeEpisodeKind.MAIN }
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
    val episodeIndex = rememberAnimeEpisodeLookup(catalogue, episodeSearch)
    val filterAvailable = !state.libraryReadUnavailable && catalogue.size > 1
    val watchFilter = if (filterAvailable && !episodeSearch) EpisodeView.entries.getOrNull(episodeFilter) ?: EpisodeView.ALL
        else EpisodeView.ALL
    val episodeViews = remember(selectedEpisodes, completed, state.episodeProgress) {
        EpisodeViews(selectedEpisodes, completed, state.episodeProgress)
    }
    val filtered = episodeViews.rows(watchFilter)
    val episodes = remember(filtered, episodeIndex, episodeReversed, search) {
        val matches = if (search.isEmpty()) filtered else episodeIndex?.find(search).orEmpty()
        if (episodeReversed) matches.asReversed() else matches
    }
    SearchLayerBackHandler(android && interactive && detailTab == 0 && episodeSearch && !statusPresent && episodeMenuOwner == null) {
        closeEpisodeSearch()
    }
    val reportInformation by rememberUpdatedState(registerInformationOpen)
    val acceptsInformation = interactive && !statusPresent && !discussionChecksPresent &&
        !discussionFilter && episodeMenuOwner == null
    DisposableEffect(subject.id, visit, acceptsInformation, focus, keyboard) {
        if (acceptsInformation) reportInformation {
            focus.clearFocus()
            keyboard?.hide()
            showInformation()
        }
        onDispose { if (acceptsInformation) reportInformation(null) }
    }
    val reportSearchExit by rememberUpdatedState(registerEpisodeSearchExit)
    val exitEpisodeSearch by rememberUpdatedState(::closeEpisodeSearch)
    val searchingEpisodes = interactive && detailTab == 0 && episodeSearch
    DisposableEffect(subject.id, visit, searchingEpisodes, overlay) {
        if (overlay != null) reportSearchExit { overlay = null }
        else if (searchingEpisodes) reportSearchExit { exitEpisodeSearch() }
        val registered = overlay != null || searchingEpisodes
        onDispose { if (registered) reportSearchExit(null) }
    }
    val savedProgress = entry?.resume
    // A source can reuse an opaque row id when a season is renumbered. Keep
    // the history accessible without putting its play mark on a different episode.
    val knownSaved = savedProgress?.let { detail.episodesById[it.episodeId] }
    val contradicted = knownSaved != null && savedProgress != null &&
        (knownSaved.subjectId != subject.id || !savedProgress.matchesEpisode(knownSaved, legacyOwnerVerified =
            state.episodeProgress[knownSaved.id]?.subjectId == subject.id))
    val savedLineEpisode = if (contradicted) null else savedProgress?.let { controller.savedResumeEpisode(detail, it) }
    // The catalogue may have replaced its row ID. Only the controller can prove a remap.
    val savedEpisode = (savedLineEpisode?.id ?: savedProgress?.episodeId)?.let { id ->
        detail.episodesById[id]?.takeIf { !contradicted && it.subjectId == subject.id }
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
    val successorCheckpoint = detailSuccessorCheckpoint(state, subject.id, first, followsCompleted)
    // A completed finale (or the last aired episode) replays through the ordinary Play path.
    // The saved-line shortcut only accepts unfinished checkpoints.
    val offeredSavedLine = savedProgress?.completed == false && savedLineEpisode != null && savedLineEpisode.id == first?.id
    val driveResults = controller.driveResults.collectAsStateWithLifecycle()
    val confirmedDriveEpisodes by remember(driveResults, subject.id) {
        derivedStateOf { driveResults.value?.takeIf { it.first == subject.id }?.second?.confirmedEpisodes.orEmpty() }
    }
    val bindings = remember(state.sourceBindings, subject.id) { state.sourceBindings.filter { it.subjectId == subject.id } }
    val hasSourceIssues = state.sourceError != null || state.sourceCatalogErrors.isNotEmpty()
    val sourceSearchInProgress = state.sourceAggregationRunning || state.episodeOptionsLoading
    val fixedSource = controller.explicitPlaybackSource(subject.id)
    val playbackSource = detailPlaybackSource(controller, state, first, confirmedDriveEpisodes, fixedSource,
        if (followsCompleted) successorCheckpoint else savedProgress?.takeIf { savedEpisode?.id == first?.id })
    val resumeCheckpoint = savedProgress?.let { detailResumeCheckpoint(state, subject.id, it) ?: it.takeIf { offeredSavedLine } }
    val offlineProgress = detailOfflineProgress(state, subject.id, first, savedProgress, followsCompleted)
    val targetDownload = rememberDetailDownload(controller, subject.id, offlineProgress)
    val offline = if (followsCompleted && savedNext != null && savedNext.next.episode.id == first?.id) {
        AnimeDetailOffline.READY
    } else if (followsCompleted && savedProgress?.localDownloadId != null && first != null &&
        first.id !in state.episodeProgress) {
        val downloads = controller.downloads.state
        val loading = remember(downloads) { downloads.map { it.loading }.distinctUntilChanged() }
        if (loading.collectAsStateWithLifecycle(initialValue = downloads.value.loading).value)
            AnimeDetailOffline.CHECKING else AnimeDetailOffline.MISSING
    } else targetDownload?.availability ?: AnimeDetailOffline.MISSING.takeIf {
        savedProgress?.localDownloadId != null && !followsCompleted
    }
    val checkingSavedEpisode = savedProgress != null && state.pendingHistoryEpisodeId == savedProgress.episodeId
    val cataloguePlay = rememberCataloguePlayAction(controller, subject.id,
        active = interactive && detailTab == 0 && !statusPresent && !discussionChecksPresent && !discussionFilter && episodeMenuOwner == null,
        awaitingCatalogue = first == null && savedProgress == null && !state.libraryReadUnavailable && detail.episodes.isEmpty() &&
            (state.detailLoading || sourceSearchInProgress))
    val playControl = cataloguePlay?.control ?: animeDetailPlayControl(first, savedProgress, playbackSource.availability,
        checkingSavedEpisode, playbackSource.canRetry, offline, resumeCheckpoint, offeredSavedLine, followsCompleted, successorCheckpoint)
    val pendingNativeCatalog = state.sourceCatalogs.firstOrNull {
        it.title.sourceId == nativeSource && !it.notice.isNullOrBlank() && detail.episodes.isEmpty()
    }
    val missingSelectedGroup = pendingNativeCatalog?.let { catalog ->
        bindings.firstOrNull { it.catalog.sourceId == catalog.title.sourceId && it.catalog.id == catalog.title.id &&
            it.catalog.url == catalog.title.url }?.selectedGroup?.let { group -> catalog.episodes.none { it.group == group } }
    } == true
    val detailScores = remember(subject, state.detailScores, state.detailScoreChecks) {
        (state.detailScores + animeSubjectRatingSeeds(subject).filter {
            state.detailScoreChecks[it.provider] == null
        }).distinctBy { it.provider }
    }
    val liveScores = observedAnimeRatingSnapshot(subject, detailScores, enabled = active).scores
    val motion = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
    var catalogueHeaderOffset by remember(subject.id) { mutableFloatStateOf(0f) }
    var informationOwnsHeader by remember(subject.id) { mutableStateOf(false) }
    var measuredHero by remember(subject.id) { mutableIntStateOf(0) }
    var activeCatalogScroll by remember(subject.id) { mutableStateOf(scroll) }
    var contentsRequested by remember(subject.id) { mutableStateOf(false) }
    var headerJump by remember(subject.id) { mutableStateOf<Job?>(null) }
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val reportHeroCollapsed by rememberUpdatedState(onHeroCollapsed)
    val contentInsets = screenFitContentInsets()
    BoxWithConstraints(modifier.fillMaxSize().windowInsetsPadding(contentInsets.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter) {
        // The paper sits above the window wallpaper and below the artwork and scrolling content.
        Box(Modifier.matchParentSize().mangaHazeSource(backdrop, zIndex = -.5f)
            .background(colors.surface.copy(alpha = .94f)))
        val fontScale = density.fontScale.coerceAtLeast(1f)
        val bottomInset = contentInsets.asPaddingValues().calculateBottomPadding()
        val roomHeight = (maxHeight - contentTopPadding - bottomInset).coerceAtLeast(0.dp)
        val compactHero = roomHeight < 550.dp * fontScale
        val toolbarPixels = with(density) { contentTopPadding.roundToPx() }
        val desktop = platformKind == PlatformKind.DESKTOP
        val wide = if (compactHero) {
            roomHeight >= 220.dp * fontScale && maxWidth >= (if (desktop) 740.dp else 650.dp) * fontScale &&
                maxWidth >= roomHeight * 1.30f
        } else maxWidth >= (if (desktop) 780.dp else 840.dp) * fontScale
        // Keep a readable maximum without making an enlarged desktop layout
        // narrower than the breakpoint that selected its two columns.
        val width = minOf(maxWidth, if (wide) maxOf(1400.dp, 860.dp * fontScale)
            else maxOf(1080.dp, 650.dp * fontScale))
        val phone = !wide && width < 650.dp * fontScale
        val landscapeStage = wide && roomHeight >= 520.dp * fontScale
        // In a very short pane the header and transport must scroll away with the directory.
        val inlineHero = !wide && roomHeight < 430.dp * fontScale
        val compactStage = roomHeight < 638.dp * fontScale
        val art = rememberAnimeDetailArt(subject, canonicalInfo, landscapeStage, compactStage, phone)
        val stageHeight = minOf(roomHeight * (if (compactStage) .30f else .36f) + contentTopPadding,
            346.dp * fontScale, width * .40f)
        val roomForPortraitCover = !wide && !compactHero
        // Preserve the full tab targets on phones instead of letting the comments actions shrink them.
        val workWidth = if (desktop) (width * .32f).coerceIn(244.dp * fontScale, 382.dp * fontScale)
            else if (compactHero) (width * .34f).coerceIn(224.dp * fontScale, 320.dp * fontScale)
            else (width * .36f).coerceIn(280.dp, 420.dp)
        val sectionWidth = if (wide && !landscapeStage) width - workWidth - 68.dp else width
        val separateCommentTools = sectionWidth < (if (landscapeStage) 690.dp else 568.dp) * fontScale
        val collapsingHero = !inlineHero && (!wide || landscapeStage)
        val stageCollapsed by remember(header, collapsingHero) { derivedStateOf {
            collapsingHero && header.heightOffsetLimit < 0f && header.heightOffset <= header.heightOffsetLimit + 1f
        } }
        val horizontal = if (wide) 24.dp else if (sectionWidth < 340.dp * fontScale) 10.dp else 16.dp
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
        val dockClearance = if (showDock && !wide && !inlineHero) maxOf((38f * fontScale + 10f).coerceAtLeast(56f).dp,
            with(density) { measuredDock.toDp() }) + 16.dp else 0.dp
        val listEnd = 18.dp + bottomInset + dockClearance
        // On a short screen the artwork already collapses. Let source status and ranges
        // scroll too, reserving space for the section tabs, tools and a playable row.
        // Base this on the fully expanded header, never on every scroll frame.
        // On a short screen source tools must not pin the first episode below the dock.
        val heroSpace = if (!collapsingHero) 0.dp else if (measuredHero > toolbarPixels) with(density) {
            (measuredHero - toolbarPixels).toDp()
        } else if (landscapeStage) stageHeight - contentTopPadding else 192.dp * fontScale
        val shortCatalogue = inlineHero || roomHeight - dockClearance - heroSpace < 294.dp * fontScale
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
        fun locateEpisode(playable: Boolean, schedule: AnimeAgendaTarget? = null) {
            if (!ownsWork()) return
            locateKeyboard = schedule == null && keyboardInput()
            val target = when {
                schedule != null -> schedule.locate(detail) ?: return
                playable -> stockFirst
                else -> savedEpisode
            }
            target?.let { episodeTab = if (native || it.kind == AnimeEpisodeKind.MAIN) 0 else 1 }
            closeEpisodeSearch()
            episodeFilter = 0
            locatePlayable = playable
            locatingAgenda = schedule
            locateTargetId = if (playable || schedule != null) target?.id else savedProgress?.episodeId
            locateRevision++
            contentsRequested = collapsingHero
            selectDetailTab(0)
        }
        if (agendaTarget != null) {
            val moving = activeCatalogScroll.isScrollInProgress
            LaunchedEffect(agendaTarget, interactive, detailTab, episodeTab, episodeSearch, episodeFilter, episodeReversed,
                moving, visit, detail, state.detailLoading, state.detailInformationLoading, canonicalInfo?.id) {
                if (!ownsWork()) return@LaunchedEffect
                // A late metadata response cannot override a scroll, filter or another manual choice.
                if (moving || !interactive || detailTab != 0 || episodeTab != 0 || episodeSearch || episodeFilter != 0 ||
                    episodeReversed || locateRevision != 0) {
                    onAgendaHandled()
                    return@LaunchedEffect
                }
                if (canonicalInfo?.id == agendaTarget.referenceId && agendaTarget.locate(detail) != null) {
                    locateEpisode(playable = false, schedule = agendaTarget)
                } else if (state.detailLoading || state.detailInformationLoading) return@LaunchedEffect
                else PlatformNotices.show("本机目录尚未匹配这集，已打开番剧详情。")
                onAgendaHandled()
            }
        }
        fun locateSavedEpisode() = locateEpisode(playable = false)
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
                val dockActive = visible && interactive && !statusPresent && !discussionChecksPresent && !discussionFilter && episodeMenuOwner == null
                val opensSources = control.mode == AnimeDetailPlayMode.SOURCES || control.mode == AnimeDetailPlayMode.UPCOMING
                AnimeDetailPlayAction(subject.id, control, backdrop = backdrop, active = dockActive,
                    persistent = wide || inlineHero, collapseProgress = { dockCollapse },
                    modifier = if (landscapeStage) dockModifier else dockModifier.detailEntrance(arrival, DetailBeat.Play),
                    onHeightChanged = { measuredDock = maxOf(measuredDock, it) },
                    episodeActionLabel = when {
                        stockFirst == null -> "集数列表"
                        followsCompleted -> "定位下一集"
                        stockFirst.id == savedEpisode?.id -> "定位上次观看集"
                        else -> "定位待播集"
                    },
                    onEpisodes = { if (dockActive) locateEpisode(playable = stockFirst != null) },
                    onInformation = { if (dockActive) showInformation() },
                    onHistory = if (hasHistory) ({ if (dockActive) showHistory() }) else null,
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
                        if (!dockActive || !ownsWork() || latest.resolving || latest.playbackTarget != null ||
                            latest.pendingPlayback != null || controller.explicitPlaybackSource(subject.id) != fixedSource) return@play
                        if (cataloguePlay != null) {
                            cataloguePlay.activate()
                            return@play
                        }
                        val liveProgress = latest.library.firstOrNull { it.subject.id == subject.id }?.resume
                        if (liveProgress != savedProgress || latest.libraryRestoreEpoch != state.libraryRestoreEpoch ||
                            liveProgress != null && !controller.historyChoiceCurrent(subject.id, liveProgress,
                                state.libraryRestoreEpoch, latest = true)) return@play
                        if (offeredSavedLine && offline == null && control.mode == AnimeDetailPlayMode.PLAY) {
                            if (liveProgress != null && !liveProgress.completed &&
                                controller.savedResumeEpisode(liveDetail, liveProgress)?.id == first?.id)
                                controller.resumeSavedEpisode(subject.id, liveProgress)
                            return@play
                        }
                        val liveTarget = detailPlayTarget(controller, latest, liveDetail, liveProgress)
                        val liveEpisode = liveTarget?.episode
                        if ((liveTarget?.followsCompleted == true) != followsCompleted ||
                            detailSuccessorCheckpoint(latest, subject.id, liveEpisode, followsCompleted) != successorCheckpoint) return@play
                        if (successorCheckpoint != null &&
                            !controller.historyChoiceCurrent(subject.id, successorCheckpoint, state.libraryRestoreEpoch)) return@play
                        // No old visible title may start another episode (e.g. history was just edited).
                        if (liveEpisode?.id != first?.id) return@play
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
                                        targetDownload?.generation == null || animeDetailDownload(
                                            controller.downloads.state.value, subject.id, liveOffline) != targetDownload)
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
        LaunchedEffect(subject.id, header, collapsingHero, inlineHero) {
            snapshotFlow {
                if (inlineHero) detailTab != 0 || episodeSearch || activeCatalogScroll.firstVisibleItemIndex > 0
                else collapsingHero && header.heightOffsetLimit < 0f && header.heightOffset <= header.heightOffsetLimit + 1f
            }
                .collect { reportHeroCollapsed(it) }
        }
        // A section change and an explicit locate share one header motion. Stop
        // writing the offset at the first user drag, including a quick tab reversal.
        var previousViewport by remember(subject.id) { mutableStateOf(width to roomHeight) }
        LaunchedEffect(detailTab, measuredHero, collapsingHero, motion, episodeSearch, locateRevision, width,
            roomHeight, interactive) {
            val resized = previousViewport != (width to roomHeight)
            previousViewport = width to roomHeight
            if (!collapsingHero) {
                contentsRequested = false
                return@LaunchedEffect
            }
            if (!interactive || measuredHero <= 0) return@LaunchedEffect
            if (detailTab == 0 && episodeSearch) {
                if (beforeSearch == null) beforeSearch = header.heightOffset
                header.heightOffset = header.heightOffsetLimit
                return@LaunchedEffect
            }
            if (detailTab != 0 && !informationOwnsHeader) {
                catalogueHeaderOffset = header.heightOffset
                informationOwnsHeader = true
            }
            if (detailTab == 0 && !informationOwnsHeader && !contentsRequested) return@LaunchedEffect
            val target = (if (detailTab != 0 || contentsRequested) header.heightOffsetLimit
                else catalogueHeaderOffset).coerceIn(header.heightOffsetLimit, 0f)
            val job = currentCoroutineContext()[Job]
            headerJump = job
            try {
                if (motion && !resized && header.heightOffset != target) Animatable(header.heightOffset).animateTo(target,
                    tween(MangaMotion.Content, easing = MangaMotion.EnterEasing)) {
                    header.heightOffset = value.coerceIn(header.heightOffsetLimit, 0f)
                } else header.heightOffset = target
                if (detailTab == 0) { informationOwnsHeader = false; contentsRequested = false }
            } finally {
                if (headerJump === job) headerJump = null
            }
        }
        val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
            state = header, snapAnimationSpec = null, flingAnimationSpec = rememberSplineBasedDecay())
        val scrolling = remember(behavior) { object : NestedScrollConnection by behavior.nestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f && headerJump != null) {
                    headerJump?.cancel()
                    contentsRequested = false
                    informationOwnsHeader = false
                }
                return behavior.nestedScrollConnection.onPreScroll(available, source)
            }
        } }
        val trackingLabel = when {
            !state.trackingAccountsLoaded -> "追番账号"
            state.accounts.any { state.trackingHealth[it.providerId]?.access?.blocksReview != true } -> "核对追番进度"
            state.trackingHealth.values.any { it.access.blocksReview } -> "检查追番授权"
            else -> "连接追番账号"
        }
        val follow: @Composable () -> Unit = {
            AnimeDetailFollow(entry, backdrop, !state.libraryReadUnavailable, interactive && !stageCollapsed, native,
                modifier = Modifier.detailEntrance(arrival, DetailBeat.Play),
                iconsOnly = if (landscapeStage) width < 940.dp * fontScale
                    else (if (wide) workWidth else width) < 288.dp * fontScale,
                trackingLabel = trackingLabel,
                onFollow = { controller.setFollowed(subject, entry?.followed != true) },
                onStatus = { controller.setWatchStatus(subject.id, it) }, onTracking = onTracking,
                onPresence = { statusPresent = it })
        }
        val hero: @Composable () -> Unit = {
            val heroEnabled = interactive && !stageCollapsed && !statusPresent && !discussionChecksPresent &&
                episodeMenuOwner == null
            val showProgress = savedEpisode != null || completed.isNotEmpty()
            val trail: (@Composable () -> Unit)? = if (stockFirst != null &&
                (inlineHero || showProgress && (wide || !compactHero || !showDock))) ({
                val regular = native || stockFirst.kind == AnimeEpisodeKind.MAIN
                AnimeDetailTrail(stockFirst, if (followsCompleted) successorCheckpoint else resumeCheckpoint,
                    next = followsCompleted, saved = savedEpisode?.id == stockFirst.id,
                    group = if (regular) main else extra,
                    groupLabel = if (native) "目录" else if (regular) "正片" else "特别篇",
                    completed = completed, enabled = heroEnabled,
                    modifier = Modifier.detailEntrance(arrival, DetailBeat.Episodes)) {
                    if (heroEnabled) locateEpisode(playable = true)
                }
            }) else null
            if (landscapeStage) {
                val primary: (@Composable (Modifier) -> Unit)? = if (showDock) ({ slot ->
                    playDock(slot.onGloballyPositioned(dockTransfer::recordHome)
                        .detailEntrance(arrival, DetailBeat.Play)
                        .animeDetailDockPresence(false, !toolbarOwnsPlay, movePlay, dockTransferFraction), !toolbarOwnsPlay)
                }) else null
                AnimeDetailStage(subject, canonicalInfo, synopsisInfo.excerpt, liveScores, backdrop, contentTopPadding,
                    stageHeight, compactStage, interactive && !statusPresent && !discussionChecksPresent && episodeMenuOwner == null,
                    stageCollapsed, primary, follow, arrival, art, trail, onSummary = ::showInformation)
            } else AnimeDetailHero(subject, canonicalInfo, liveScores, wide, compactHero,
                heroEnabled, backdrop,
                contentTopPadding = if (inlineHero) 0.dp else contentTopPadding + if (wide) 8.dp else 0.dp,
                roomForCover = roomForPortraitCover, arrival = arrival, followAction = follow,
                art = art, synopsis = synopsisInfo.excerpt,
                showSynopsis = synopsisInfo.excerpt.isNotBlank() && trail == null &&
                    (wide || roomHeight >= 620.dp * fontScale),
                inlinePlay = if (inlineHero && showDock) ({ playDock(Modifier.fillMaxWidth(), true) }) else null,
                trail = trail, onInformation = ::showInformation)
        }
        val commentControls: @Composable () -> Unit = {
            if (detailTab == 2 && observedWork != null) {
                AnimeDiscussionSourcesStrip(subject.id, currentDiscussion.checks, backdrop,
                    enabled = interactive && !statusPresent, canRetry = true,
                    onRetry = { controller.discussion.retry(observedWork, it) },
                    onPresence = { discussionChecksPresent = it }, compact = true)
                DetailAction(Icons.Outlined.Refresh, "刷新评论",
                    enabled = interactive && !statusPresent && !discussionChecksPresent &&
                        !currentDiscussion.matching && currentDiscussion.sources.none { it.loadingMore },
                    onClick = {
                        currentDiscussion.sources.forEach { controller.discussion.retry(observedWork, it.id) }
                        controller.discussion.retryMatch(observedWork)
                    })
                DetailAction(Icons.Outlined.FilterList, "筛选评论",
                    selected = discussionFilter || discussionFilterChanged,
                    enabled = interactive && !statusPresent && !discussionChecksPresent,
                    onClick = { discussionFilter = !discussionFilter })
            }
        }
        val sectionPane: @Composable (Modifier) -> Unit = { paneModifier ->
            Column(paneModifier) {
                val searchOnly = episodeSearch && detailTab == 0 && roomHeight < 225.dp * fontScale
                if (!searchOnly) Row(Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 4.dp).heightIn(min = 48.dp)
                    .motionInputGate(interactive && !statusPresent && !discussionChecksPresent && episodeMenuOwner == null),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).detailEntrance(arrival, DetailBeat.Episodes)) {
                        if (desktop && wide) DesktopSectionTabs(detailTab, detailTabs, ::selectDetailTab,
                            Modifier.widthIn(max = 340.dp * fontScale).fillMaxWidth())
                        else LiquidGlassSurface(backdrop, Modifier.widthIn(max = 320.dp * fontScale.coerceAtMost(1.4f)).fillMaxWidth(),
                            cornerRadius = 24.dp, role = GlassSurfaceRole.NAVIGATION, elevation = 1.dp) {
                            FittedChoiceTabs(detailTabs, detailTab, ::selectDetailTab,
                                interactive && !statusPresent && !discussionChecksPresent && episodeMenuOwner == null,
                                Modifier.fillMaxWidth(), height = 48.dp, treatment = MotionTabTreatment.Capsule)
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
                        val paneOwnsContent = interactive && target == detailTab && !statusPresent && episodeMenuOwner == null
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
                                            metadataPicker(paneActive, position, forComments = true)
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
                                LaunchedEffect(paneActive, showMetadataPicker, supportsMetadataLink, state.libraryReadUnavailable) {
                                    if (paneActive && showMetadataPicker) {
                                        if (supportsMetadataLink && !state.libraryReadUnavailable) position.requestScrollToItem(1)
                                        showMetadataPicker = false
                                    }
                                }
                                Box(Modifier.fillMaxSize()) {
                                    LazyColumn(Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(paneActive),
                                        state = position, userScrollEnabled = paneActive,
                                        contentPadding = PaddingValues(start = horizontal, end = horizontal, bottom = listEnd)) {
                                        item(key = "description") {
                                            if (synopsis.isNotBlank() || tagOwner != null) AnimeDetailDescription(
                                                subject.id, synopsisInfo, tagOwner, paneActive, onTag, ::showInformation)
                                            if (synopsis.isBlank()) {
                                                val issue = state.nativeMetadataError ?: state.detailError
                                                val retry = if (paneActive && canRetryInformation) ::retryInformation else null
                                                when {
                                                    readingInformation || checkingCommentWork ->
                                                        AnimeDetailStatus("正在读取简介", Icons.Outlined.Info, loading = true)
                                                    metadataSearch != null -> Unit
                                                    issue != null && canMatchCommentWork && state.nativeMetadataError != null -> Unit
                                                    issue != null -> AnimeDiscoveryInlineStatus("简介暂未载入", detail = issue,
                                                        retry = retry)
                                                    else -> AnimeDiscoveryInlineStatus("当前资料没有提供简介", retry = retry,
                                                        retryLabel = "重新查找", showIssue = false)
                                                }
                                            }
                                        }
                                        if (supportsMetadataLink && !state.libraryReadUnavailable) metadataPicker(paneActive, position)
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
                                val editions = rememberRelatedEditions(relatedItems, state, controller)
                                var chosenRelation by rememberSaveable(relatedReferenceId) { mutableStateOf<String?>(null) }
                                val relationFilter = chosenRelation?.takeIf { label ->
                                    relatedGroups.size > 1 && relatedGroups.any { it.first == label }
                                }
                                fun openEdition(item: AnimeRelatedSubject,
                                    checkpoint: AnimeWatchProgress?, generation: String?) {
                                    val live = controller.state.value.related
                                    if (!paneActive || !ownsWork() || detailTab != 3 || relatedReferenceId == null ||
                                        live.referenceId != relatedReferenceId || item !in live.items ||
                                        item.subject.canonicalBangumiId() == null) return
                                    if (!controller.canOpenDetailRelated(item)) {
                                        PlatformNotices.show("关联资料已变化，请刷新作品关联。")
                                        return
                                    }
                                    if (checkpoint != null && !controller.canResumeRelated(item.subject.id, checkpoint,
                                            generation, state.libraryRestoreEpoch)) {
                                        PlatformNotices.show("观看记录或片源已变化，请打开详情核对。")
                                        return
                                    }
                                    onOpenRelated(item.subject, checkpoint)
                                }
                                val sourceRows = sourceRecommendations?.items.orEmpty()
                                val retryRecommendations: (() -> Unit)? = if (paneActive && relatedRequest != null &&
                                    sourceRecommendations != null && ownsRecommendations && !sourceRecommendations.pending) ({
                                    if (ownsWork() && detailTab == 3 && controller.ownsRelatedSource(relatedRequest) &&
                                        selectedRelatedSource == relatedKeys[relatedRequest]) {
                                        val current = relatedSourceResults[relatedRequest] ?: sourceRecommendations
                                        if (!current.pending) relatedSourceResults[relatedRequest] =
                                            current.copy(revision = current.revision + 1)
                                    }
                                }) else null
                                val checkingSources = state.detailLoading || sourceSearchInProgress
                                val awaitingRelations = !state.libraryReadUnavailable && relatedItems.isEmpty() &&
                                    (relatedReferenceId == null && checkingCommentWork || related?.loading == true)
                                val awaitingRecommendations = if (relatedRequest != null)
                                    sourceRecommendations?.result == null && (ownsRecommendations || checkingSources)
                                else checkingSources
                                var listShown by remember { mutableStateOf(false) }
                                val restoringPosition = !listShown &&
                                    (position.firstVisibleItemIndex > 0 || position.firstVisibleItemScrollOffset > 0)
                                BoxWithConstraints(Modifier.fillMaxSize()) {
                                    val columns = animeDiscoveryColumns(maxWidth, state.discoveryColumns)
                                    val gap = animeDiscoveryGap(columns)
                                    val inset = maxOf(horizontal, animeDiscoveryInset(maxWidth, state.discoveryColumns, columns))
                                    val relationColumns = if (desktop && wide && maxWidth - inset * 2 >= 600.dp * fontScale) 2 else 1
                                    val relationRows = remember(relatedGroups, relationColumns, relationFilter) {
                                        relatedGroups.filter { relationFilter == null || it.first == relationFilter }
                                            .map { (label, group) -> label to group.chunked(relationColumns) }
                                    }
                                    val sourceKey = relatedRequest?.let { relatedKeys[it] }
                                    val recommendationRows = remember(sourceRows, columns, sourceKey) {
                                        sourceRows.chunked(columns).map { row ->
                                            val first = row.first()
                                            val identity = animeHash("${first.id.length}:${first.id}${first.url}")
                                            "source-related:$sourceKey:$identity" to row
                                        }
                                    }
                                    // Status and choice slots keep their indices while refreshing either section.
                                    val itemCount = 5 + relationRows.sumOf { it.second.size + 1 } + recommendationRows.size
                                    val waitForRestore = restoringPosition && sourceRows.isEmpty() && relatedItems.isEmpty() &&
                                        position.firstVisibleItemIndex >= itemCount && (awaitingRelations || awaitingRecommendations)
                                    if (waitForRestore) {
                                        Box(Modifier.fillMaxSize().padding(horizontal = inset, vertical = 8.dp)) {
                                            AnimeDetailStatus("正在恢复相关番剧", Icons.Outlined.Info, loading = true)
                                        }
                                    } else {
                                        SideEffect { listShown = true }
                                        val artwork = rememberDiscoveryArtwork(paneActive, position)
                                        LazyColumn(Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(paneActive),
                                            state = position, userScrollEnabled = paneActive,
                                            contentPadding = PaddingValues(start = inset, end = inset, bottom = listEnd)) {
                                            item(key = "related-heading") {
                                                Column(Modifier.fillMaxWidth()) {
                                                    AnimeRelatedHeading("作品关联", "Bangumi", refresh = if (paneActive &&
                                                        relatedItems.isNotEmpty() && canReadRelated && related?.loading != true &&
                                                        related?.error == null) ({
                                                            if (ownsWork() && detailTab == 3 && controller.state.value.related.referenceId == relatedReferenceId)
                                                                controller.retryDetailRelated()
                                                        }) else null)
                                                    if (relatedGroups.size > 1) AnimeChoiceStrip(
                                                        labels = listOf("全部") + relatedGroups.map { (label, items) ->
                                                            "$label ${items.size}"
                                                        },
                                                        selected = relatedGroups.indexOfFirst { it.first == relationFilter } + 1,
                                                        active = paneActive, onSelect = { index ->
                                                            if (paneActive && ownsWork() && detailTab == 3) {
                                                                chosenRelation = relatedGroups.getOrNull(index - 1)?.first
                                                                position.requestScrollToItem(0)
                                                            }
                                                        })
                                                }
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
                                                        detail = related.error, networkRetry = paneActive,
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
                                                metadataPicker(paneActive, position, forRelated = true)
                                            relationRows.forEach { (label, rows) ->
                                                item(key = "related-group:$label") {
                                                    AnimeSectionTitle(label, modifier = Modifier.semantics { heading() })
                                                }
                                                items(rows, key = { "related:${it.first().subject.id}:${it.first().relation}" }) { row ->
                                                    val loadArtwork = artwork.shows("related:${row.first().subject.id}:${row.first().relation}")
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                                                        row.forEach { entry -> key(entry.subject.id, entry.relation) {
                                                            val edition = editions[entry.subject.id]
                                                            AnimeRelatedEditionRow(entry, edition, paneActive, loadArtwork,
                                                                modifier = Modifier.weight(1f)) { checkpoint ->
                                                                openEdition(entry, checkpoint, edition?.generation)
                                                            }
                                                        } }
                                                        if (row.size < relationColumns) Spacer(Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                            item(key = "source-related-heading") {
                                                AnimeRelatedHeading("你可能也喜欢", relatedRequest?.sourceName?.let { name ->
                                                    if (sourceRows.isNotEmpty()) "$name · ${sourceRows.size} 部" else name
                                                }, modifier = Modifier.padding(top = 12.dp),
                                                    refresh = retryRecommendations?.takeIf {
                                                        sourceRows.isNotEmpty() && sourceRecommendations?.result?.isSuccess == true
                                                    })
                                            }
                                            item(key = "source-related-choices") {
                                                if (relatedRequests.size > 1) AnimeChoiceStrip(remember(relatedRequests) {
                                                    val names = relatedRequests.groupingBy { it.sourceName }.eachCount()
                                                    val seen = mutableMapOf<String, Int>()
                                                    relatedRequests.map { request ->
                                                        val name = request.sourceName
                                                        val number = (seen[name] ?: 0) + 1
                                                        seen[name] = number
                                                        if (names[name] == 1) name else "$name · $number"
                                                    }
                                                },
                                                    relatedRequests.indexOfFirst { it == relatedRequest }, active = paneActive,
                                                    onSelect = { index ->
                                                        if (paneActive && ownsWork() && detailTab == 3) relatedRequests.getOrNull(index)?.let {
                                                            selectedRelatedSource = relatedKeys[it]
                                                        }
                                                    })
                                            }
                                            val recommendation = sourceRecommendations
                                            item(key = "source-related-status") {
                                                when {
                                                    relatedRequest == null -> {
                                                        if (state.libraryReadUnavailable) AnimeQuietLabel("本机来源关联暂不可读取")
                                                        else if (relatedRequests.isNotEmpty()) AnimeDiscoveryInlineStatus("原推荐来源已变化",
                                                            retry = if (paneActive && relatedRequests.size == 1) ({
                                                                if (ownsWork() && detailTab == 3)
                                                                    selectedRelatedSource = relatedKeys[relatedRequests.first()]
                                                            }) else null, retryLabel = "切换来源", showIssue = false)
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
                                                        retry = retryRecommendations, networkRetry = paneActive)
                                                    recommendation?.result?.isSuccess == true && sourceRows.isEmpty() ->
                                                        AnimeDiscoveryInlineStatus("这个来源暂时没有推荐", retry = retryRecommendations,
                                                            retryLabel = "刷新", showIssue = false)
                                                    else -> Unit
                                                }
                                            }
                                            if (relatedRequest != null) items(recommendationRows,
                                                key = { it.first }) { (rowKey, row) ->
                                                val loadArtwork = artwork.shows(rowKey)
                                                Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(gap)) {
                                                    row.forEach { title -> key(title.sourceId, title.id, title.url) {
                                                        AnimeSourceDiscoveryCard(title,
                                                            modifier = Modifier.weight(1f).then(if (ownsRecommendations) Modifier
                                                                else Modifier.semantics { disabled() }),
                                                            list = columns == 1, loadArtwork = loadArtwork,
                                                            onOpen = {
                                                                if (paneActive && ownsWork() && detailTab == 3 &&
                                                                    selectedRelatedSource == sourceKey) {
                                                                    if (controller.canOpenDetailSourceRelated(relatedRequest, title))
                                                                        onOpenSourceRelated(relatedRequest, title)
                                                                    else PlatformNotices.show("推荐目录已变化，请刷新后重试。")
                                                                }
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
                                .animeLocalFind(paneActive, episodeSearch, catalogue.size > 1, ::startEpisodeSearch, ::closeEpisodeSearch)) {
                                val episodeFinder = remember(subject.id) { DesktopSearchFocus() }
                                fun activateEpisode(episode: AnimeEpisode, sources: Boolean, shown: EpisodeSelection) {
                                    val latest = controller.state.value
                                    if (!ownsWork() || !interactive || target != detailTab || statusPresent || discussionChecksPresent ||
                                        latest.resolving || latest.playbackTarget != null || latest.pendingPlayback != null ||
                                        latest.libraryRestoreEpoch != state.libraryRestoreEpoch ||
                                        episodeQuery.trim().takeIf { episodeSearch }.orEmpty() != search) return
                                    val current = latest.detail?.takeIf { it.subject.id == subject.id }
                                        ?.episodesById?.get(episode.id)?.takeIf { it.subjectId == subject.id &&
                                            it.kind == episode.kind && it.number == episode.number } ?: return
                                    val checkpoint = shown.progress
                                    if (!sources) {
                                        if (latest.episodeProgress[current.id] != state.episodeProgress[current.id] ||
                                            controller.explicitPlaybackSource(subject.id) != fixedSource ||
                                            latest.library.firstOrNull { it.subject.id == subject.id }?.resume != savedProgress) return
                                        if (checkpoint != null && !controller.historyChoiceCurrent(subject.id, checkpoint,
                                                state.libraryRestoreEpoch)) return
                                        if (checkpoint?.localDownloadId != null &&
                                            controller.historyDownloadGeneration(subject.id, checkpoint) != shown.generation) return
                                    }
                                    launchEpisode = current.id
                                    launchKeyboard = keyboardInput()
                                    returningEpisode = null
                                    if (episodeSearch) { keyboard?.hide(); focus.clearFocus() }
                                    when {
                                        sources || shown.offlineReady == false -> onSources(current)
                                        shown.successor != null -> controller.resumeOfflineContinuation(shown.successor)
                                        checkpoint != null -> controller.resumeEpisode(subject.id, checkpoint.episodeId)
                                        else -> onPlay(current)
                                    }
                                }
                                val selection: @Composable (AnimeEpisode) -> EpisodeSelection = { episode ->
                                    rememberEpisodeSelection(controller, state, episode, savedProgress, savedEpisode?.id,
                                        if (followsCompleted) stockFirst?.id else null, savedNext)
                                }
                                fun openTargetSources(cloud: Boolean) {
                                    val latest = controller.state.value
                                    if (!paneActive || !ownsWork() || latest.resolving || latest.playbackTarget != null ||
                                        latest.pendingPlayback != null || latest.libraryRestoreEpoch != state.libraryRestoreEpoch) return
                                    val live = latest.detail?.takeIf { it.subject.id == subject.id } ?: return
                                    val previous = latest.library.firstOrNull { it.subject.id == subject.id }?.resume
                                    val episode = detailPlayTarget(controller, latest, live, previous)?.episode
                                    if (episode?.id != stockFirst?.id) return
                                    if (cloud) onCloudSources(episode) else onSources(episode)
                                }
                                val sourceRow: @Composable (Modifier) -> Unit = { rowModifier ->
                                    AnimeDetailSourceRow(first, playbackSource, offline,
                                        sourceSearchInProgress, hasSourceIssues, paneActive,
                                        rowModifier.detailEntrance(arrival, DetailBeat.Episodes),
                                        checked = state.sourceAggregationCompleted, total = state.sourceAggregationTotal,
                                        compact = landscapeStage || compactHero, phone = phone, managementInDock = phone && showDock,
                                        onOpen = { openTargetSources(false) },
                                        cloudAction = if (controller.cloud == null) null else ({ short ->
                                            AnimeDetailCloudAction(controller, subject.id, stockFirst, short, paneActive) {
                                                openTargetSources(true)
                                            }
                                        }),
                                        onManage = { if (paneActive && ownsWork()) onSources(null) })
                                }
                                val scrollSource = !episodeSearch && shortCatalogue
                                if (!episodeSearch && !scrollSource) sourceRow(Modifier.padding(horizontal = horizontal))
                                if (episodeSearch) {
                                    val match = episodes.singleOrNull()?.takeIf { search.isNotEmpty() && paneActive }
                                    val matchSelection = if (match == null) null else selection(match)
                                    Row(Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ChapterSearchField(episodeQuery, {
                                            forgetEpisodeReturn()
                                            episodeQuery = it
                                        }, episodeInputRequest, paneActive, Modifier.weight(1f),
                                            showKeyboardOnOpen = android, showFindShortcut = desktop && wide,
                                            placeholder = if (extra.isEmpty()) "集号或标题" else "集号、标题或 SP1", subject = "剧集",
                                            openMatchKey = match?.let { Triple(subject.id, it.id, matchSelection) },
                                            onOpenMatch = if (match != null && matchSelection != null)
                                                ({ activateEpisode(match, false, matchSelection) }) else null,
                                            submitSingleMatch = true,
                                            acceptNumpadEnter = true, paneFocus = episodeFinder)
                                        if (search.isNotEmpty() && episodeIndex != null &&
                                            sectionWidth >= 352.dp * fontScale) AnimeQuietLabel("${episodes.size} 集")
                                        DetailAction(Icons.Outlined.Close, "收起集数查找", enabled = paneActive,
                                            hitSize = 48.dp, onClick = ::closeEpisodeSearch)
                                    }
                                }
                                // In a short landscape or split window even a wrapped tool row can
                                // consume the whole viewport. Let it scroll with the episodes.
                                val hasToolbar = !episodeSearch && (catalogue.isNotEmpty() || savedProgress != null)
                                val scrollToolbar = hasToolbar && inlineHero && roomHeight < 225.dp * fontScale
                                val toolbar: @Composable (Dp) -> Unit = { inset ->
                                    AnimeEpisodeToolbar(
                                        subject.id, main.size, extra.size, selectedTab, selectedEpisodes, completed,
                                        episodeViews, watchFilter, filterAvailable, episodeReversed, listPreference,
                                        state.detailError, phone, paneActive, backdrop,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = inset)
                                            .detailEntrance(arrival, DetailBeat.Episodes).motionInputGate(paneActive),
                                        onGroup = { tab ->
                                            if (paneActive && ownsWork() && tab != selectedTab) {
                                                appliedLocate = locateRevision
                                                forgetEpisodeReturn()
                                                episodeTab = tab
                                            }
                                        },
                                        onFilter = { selected ->
                                            if (paneActive && ownsWork() && watchFilter != selected) {
                                                appliedLocate = locateRevision
                                                forgetEpisodeReturn()
                                                episodeFilter = selected.ordinal
                                            }
                                        },
                                        onRetry = controller::retryCurrentDetail,
                                        onLocate = if (savedProgress != null) ::locateSavedEpisode else null,
                                        onSearch = ::startEpisodeSearch,
                                        onReverse = { episodeReversed = !episodeReversed },
                                        onLayout = { episodeListChoice = !listPreference })
                                }
                                if (hasToolbar && !scrollToolbar) toolbar(horizontal)
                                groups.SaveableStateProvider("$selectedTab:${search.isNotEmpty()}:$episodeReversed:${watchFilter.ordinal}") {
                                    val position = if (selectedTab == 0 && search.isEmpty() && !episodeReversed && watchFilter == EpisodeView.ALL) scroll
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
                                        val narrowIdentity = listRows &&
                                            (freeWidth - 8.dp * (columns - 1)) / columns < 248.dp * fontScale
                                        val rowCount = (episodes.size + columns - 1) / columns
                                        val showStatus = episodes.isEmpty()
                                        val missingResume = savedProgress != null && savedEpisode == null && !state.detailLoading
                                        val showRanges = watchFilter == EpisodeView.ALL && !episodeSearch && !native &&
                                            selectedTab == 0 && rowCount > 9 &&
                                            (!phone || !listRows || episodes.size > 24)
                                        val scrollRanges = showRanges && shortCatalogue
                                        val scrollHero = inlineHero && !episodeSearch
                                        val prefix = (if (scrollHero) 1 else 0) + (if (scrollToolbar) 1 else 0) +
                                            (if (state.libraryReadUnavailable) 1 else 0) + (if (showStatus) 1 else 0) +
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
                                        val footerPixels = with(density) { (dockClearance + bottomInset).roundToPx() }
                                        LaunchedEffect(position, returning, windowFocused, episodes, columns, prefix, paneActive,
                                            state.detailLoading, episodeIndex, search, footerPixels) {
                                            if (!paneActive || returning == null || !windowFocused) return@LaunchedEffect
                                            val index = episodes.indexOfFirst { it.id == returning && it.subjectId == subject.id }
                                            if (index < 0 && (state.detailLoading || search.isNotEmpty() && episodeIndex == null))
                                                return@LaunchedEffect
                                            if (index >= 0 && locateRevision == appliedLocate) {
                                                val row = index / columns
                                                val rowKey = "episodes:" + episodes[row * columns].id
                                                withFrameNanos { }
                                                if (!position.isScrollInProgress) {
                                                    val layout = position.layoutInfo
                                                    val visible = layout.visibleItemsInfo.firstOrNull { it.key == rowKey }
                                                    if (visible == null || visible.offset < layout.viewportStartOffset ||
                                                        visible.offset + visible.size > layout.viewportEndOffset - footerPixels) {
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
                                            savedEpisode?.id, stockFirst?.id, state.detailLoading, locateMotion) {
                                            if (!paneActive || locateRevision == appliedLocate || search.isNotEmpty()) return@LaunchedEffect
                                            val id = locateTargetId
                                            if (id == null) {
                                                appliedLocate = locateRevision
                                                if (episodes.isNotEmpty()) position.scrollToItem(prefix)
                                                return@LaunchedEffect
                                            }
                                            val latest = controller.state.value
                                            val resume = latest.library.firstOrNull { it.subject.id == subject.id }?.resume
                                            val current = latest.detail?.takeIf { it.subject.id == subject.id }
                                            val schedule = locatingAgenda
                                            val confirmed = when {
                                                schedule != null -> current?.let(schedule::locate)?.id
                                                locatePlayable -> current?.let {
                                                    detailPlayTarget(controller, latest, it, resume)?.episode?.id
                                                }
                                                else -> resume?.episodeId
                                            }
                                            if (!ownsWork() || confirmed != id) {
                                                appliedLocate = locateRevision
                                                return@LaunchedEffect
                                            }
                                            val saved = when {
                                                schedule != null -> schedule.locate(detail)
                                                locatePlayable -> stockFirst?.takeIf { it.id == id }
                                                else -> savedEpisode
                                            }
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
                                            if (schedule != null && ownsWork())
                                                PlatformNotices.show("已定位排期 · ${animeEpisodeLabel(saved)}")
                                            val focusLocated = locateKeyboard && keyboardInput()
                                            if (locateMotion || focusLocated) {
                                                locatedId = episodes[index].id
                                                try {
                                                    if (focusLocated) {
                                                        withFrameNanos { }
                                                        val rowKey = "episodes:" + episodes[index / columns * columns].id
                                                        if (ownsWork() && keyboardInput() && !position.isScrollInProgress &&
                                                            position.layoutInfo.visibleItemsInfo.any { it.key == rowKey })
                                                            runCatching { episodeFocus.requestFocus() }
                                                    }
                                                    if (locateMotion) {
                                                        landing.snapTo(1f)
                                                        landing.animateTo(0f, tween(480, easing = MangaMotion.ExitEasing))
                                                    }
                                                } finally {
                                                    locatedId = null
                                                }
                                            }
                                        }
                                        Column(Modifier.fillMaxSize().detailEntrance(arrival, DetailBeat.Episodes)) {
                                            if (showRanges && !scrollRanges) {
                                                AnimeEpisodeRanges(episodes, columns, position, prefix, paneActive, horizontal)
                                            }
                                            AnimeFindResultsBox(episodeFinder, paneActive && episodeSearch,
                                                Modifier.weight(1f).fillMaxWidth()) {
                                                LazyColumn(Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(paneActive),
                                                    state = position, userScrollEnabled = paneActive,
                                                    contentPadding = PaddingValues(start = horizontal, end = horizontal, top = 4.dp, bottom = listEnd),
                                                    verticalArrangement = Arrangement.spacedBy(if (listRows && phone) 2.dp else 8.dp)) {
                                                    if (scrollHero) item(key = "directory-header") { hero() }
                                                    if (scrollSource) item(key = "source-status") { sourceRow(Modifier) }
                                                    if (scrollToolbar) item(key = "episode-tools") { toolbar(0.dp) }
                                                    if (scrollRanges) item(key = "episode-ranges") {
                                                        AnimeEpisodeRanges(episodes, columns, position, prefix, paneActive, 0.dp, inline = true)
                                                    }
                                                    if (state.libraryReadUnavailable) item(key = "library-read-warning") {
                                                        AnimeDetailStatus("临时浏览 · 不保存进度", Icons.Outlined.Info,
                                                            detail = "本地追番记录未能读取，原收藏与观看记录已保留。")
                                                    }
                                                    if (showStatus) item(key = "episode-status") {
                                                        when {
                                                            state.detailLoading -> AnimeDetailStatus(if (detail.episodes.isEmpty()) "正在加载集数" else "正在更新集数",
                                                                Icons.Outlined.Info, loading = true)
                                                            state.detailError != null && detail.episodes.isEmpty() -> Column {
                                                                AnimeDetailStatus("集数暂不可用", Icons.Outlined.CloudOff,
                                                                    detail = state.detailError,
                                                                    actionLabel = "重新加载".takeUnless { retiredNativeSource },
                                                                    onAction = controller::retryCurrentDetail)
                                                                RecoveryHint(active = paneActive && !retiredNativeSource)
                                                            }
                                                            pendingNativeCatalog != null -> AnimeDetailStatus(if (missingSelectedGroup) "原线路暂不可用" else "原线路尚未加载完整",
                                                                Icons.Outlined.Info, detail = pendingNativeCatalog.notice,
                                                                actionLabel = if (missingSelectedGroup) null else "继续加载原线路",
                                                                onAction = { controller.refreshSource(pendingNativeCatalog.title.sourceId) })
                                                            search.isNotEmpty() && episodeIndex == null && catalogue.isNotEmpty() ->
                                                                AnimeDetailStatus("正在查找集数", Icons.Outlined.Search, loading = true)
                                                            search.isNotEmpty() -> AnimeDetailStatus("没有匹配的集数", Icons.Outlined.Search,
                                                                actionLabel = "清除查找", actionIcon = Icons.Outlined.Close, onAction = { episodeQuery = "" })
                                                            watchFilter != EpisodeView.ALL -> AnimeDetailStatus("当前分组没有${watchFilter.caption}的剧集",
                                                                Icons.Outlined.FilterList, actionLabel = "显示全部剧集",
                                                                actionIcon = Icons.Outlined.Close, onAction = { if (paneActive) episodeFilter = 0 })
                                                            else -> AnimeDetailStatus("当前目录未提供剧集", Icons.Outlined.Info,
                                                                actionLabel = "刷新目录".takeIf { paneActive && !retiredNativeSource },
                                                                onAction = { if (paneActive && ownsWork()) controller.retryCurrentDetail() })
                                                        }
                                                    }
                                                    if (missingResume) item(key = "missing-resume") {
                                                        AnimeDetailStatus("上次观看记录已保留", Icons.Outlined.History,
                                                            detail = "当前目录尚未找到对应剧集，不会用其他集替代。",
                                                            actionLabel = "查看作品来源", actionIcon = Icons.Outlined.Link, onAction = { onSources(null) })
                                                    }
                                                    items(rowCount, key = { index -> "episodes:" + episodes[index * columns].id }) { index ->
                                                        val row = episodes.subList(index * columns, minOf(episodes.size, (index + 1) * columns))
                                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            row.forEach { episode -> key(episode.id) {
                                                                val shown = selection(episode)
                                                                AnimeEpisodeCell(episode, episode.id in completed,
                                                                    if (followsCompleted) "下一集".takeIf { episode.id == stockFirst?.id }
                                                                    else "上次观看".takeIf { episode.id == savedEpisode?.id },
                                                                    shown.progress, shown.offlineReady,
                                                                    if (shown.offlineReady == true) AnimeEpisodeAvailability.MATCHED
                                                                    else controller.episodeAvailability(episode.id, state,
                                                                        confirmedDriveEpisodes, fixedSource),
                                                                    sources = { animeEpisodeSources(episode.id,
                                                                        controller.confirmedPlaybackLines(episode.id, state), controller, state) },
                                                                    backdrop = backdrop, active = interactive && target == detailTab &&
                                                                        !statusPresent && !discussionChecksPresent &&
                                                                        (episodeMenuOwner == null || episodeMenuOwner == episode.id),
                                                                    libraryAvailable = !state.libraryReadUnavailable,
                                                                    onPlay = { activateEpisode(episode, false, shown) },
                                                                    onSources = { activateEpisode(episode, true, shown) },
                                                                    onCompleted = {
                                                                        if (ownsWork() && controller.state.value.libraryRestoreEpoch == state.libraryRestoreEpoch)
                                                                            controller.setEpisodeCompleted(episode.id, episode.id !in completed)
                                                                    },
                                                                    listRow = listRows, mobileDirectory = phone, narrowIdentity = narrowIdentity,
                                                                    onMenuPresenceChange = { present -> if (present) episodeMenuOwner = episode.id
                                                                        else if (episodeMenuOwner == episode.id) episodeMenuOwner = null },
                                                                    modifier = Modifier.weight(1f)
                                                                        .then(if (episode.id == returning && launchKeyboard ||
                                                                            episode.id == locatedId && locateKeyboard)
                                                                            Modifier.focusRequester(episodeFocus) else Modifier)
                                                                        .then(if (episode.id == locatedId && locateMotion) Modifier.drawWithContent {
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
                    }
                    DesktopVerticalScrollbar(summaryPosition, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                if (showDock)
                    playDock(Modifier.fillMaxWidth().padding(top = 6.dp, end = 12.dp, bottom = bottomInset + 4.dp), true)
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(top = contentTopPadding + 8.dp)) {
                sectionPane(Modifier.fillMaxSize())
            }
        } else Box(Modifier.widthIn(max = width).fillMaxSize()
            .then(if (landscapeStage) Modifier.onGloballyPositioned(dockTransfer::recordPage) else Modifier)) {
            // Like the manga detail, drags outside a tile share the current catalogue's scroll owner.
            val catalogueDrag = Modifier.scrollable(activeCatalogScroll, Orientation.Vertical, reverseDirection = true,
                enabled = interactive && detailTab == 0 && !statusPresent && !discussionChecksPresent &&
                    !discussionFilter && episodeMenuOwner == null)
            Column(Modifier.fillMaxSize().then(if (detailTab == 0 && collapsingHero) Modifier.nestedScroll(scrolling) else Modifier)) {
                if (inlineHero) Spacer(Modifier.height(contentTopPadding))
                else Box(Modifier.fillMaxWidth().clipToBounds().then(catalogueDrag)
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
                sectionPane(Modifier.weight(1f).fillMaxWidth().then(if (inlineHero) Modifier else catalogueDrag))
            }
            if (showDock && !landscapeStage && !inlineHero) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.BottomCenter) {
                playDock(Modifier.fillMaxWidth(), true)
            }
        }
        val profileCover: @Composable (Modifier) -> Unit = { slot ->
            if (art.image != null) art.ProfilePoster(slot)
            else art.Placeholder(subject.title.ifBlank { subject.originalTitle }, active, slot.clip(RoundedCornerShape(8.dp)))
        }
        when (overlay) {
            AnimeDetailOverlay.INFORMATION -> AnimeDetailInformation(subject, canonicalInfo, synopsisInfo,
                tagOwner, state, entry, savedEpisode, liveScores, backdrop, if (art.visible) profileCover else null,
                pigment = art.hue,
                onDismiss = { overlay = null },
                onHistory = if (hasHistory) ::showHistory else null,
                onMetadata = if (!supportsMetadataLink || state.libraryReadUnavailable) null else ({
                    if (ownsWork() && !controller.state.value.libraryReadUnavailable) {
                        showMetadataPicker = true
                        selectDetailTab(1)
                    }
                }),
                onTag = { owner, label -> if (ownsWork()) onTag(owner, label) })
            AnimeDetailOverlay.HISTORY -> if (hasHistory && entry != null) {
                AnimeEpisodeHistorySheet(entry, state, controller, backdrop, onDismiss = { overlay = null },
                    onContinue = { progress ->
                        val live = controller.state.value
                        if (ownsWork() && !live.resolving && live.playbackTarget == null &&
                            controller.historyChoiceCurrent(subject.id, progress, state.libraryRestoreEpoch)) {
                            controller.dismissNotice()
                            controller.resumeEpisode(subject.id, progress.episodeId)
                        }
                    }, cover = profileCover)
            }
            null -> Unit
        }
    }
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
    animeHash(listOf(request.sourceId, request.revision, request.titleId, request.titleUrl)
        .joinToString("") { "${it.length}:$it" })

private fun detailRelatedSection(relation: String): String = when (relation.trim()) {
    "前传", "前作", "前篇" -> "前作"
    "续集", "续作", "后篇" -> "后续"
    "主线故事", "本篇", "正篇", "番外篇", "番外", "外传", "特别篇", "衍生" -> "本篇与番外"
    "总集篇", "全集", "不同演绎", "其他版本" -> "其他版本"
    else -> "其他关联"
}

/** Use the current same-kind continuation; do not advance a completed watch into a known future release. */
private fun detailPlayTarget(controller: AnimeController, state: AnimeScreenState, detail: AnimeDetail,
    progress: AnimeWatchProgress?): AnimeController.ContinuationTarget? {
    val subjectId = detail.subject.id
    val target = controller.continuationTarget(subjectId, progress) ?: return null
    val candidate = detail.episodesById[target.episode.id]?.takeIf { it.subjectId == subjectId } ?: return null
    if (progress != null && target.followsCompleted &&
        controller.episodeAvailability(candidate.id, state,
            fixedSource = controller.explicitPlaybackSource(subjectId)) == AnimeEpisodeAvailability.UPCOMING &&
        state.episodeProgress[candidate.id]?.let { controller.historyDownloadGeneration(subjectId, it) } == null &&
        (progress.localDownloadId == null ||
            controller.offlineContinuation(subjectId, progress, controller.downloads.state.value.entries) == null)) {
        val saved = controller.savedResumeEpisode(detail, progress) ?: return null
        return detail.episodesById[saved.id]?.takeIf { it.subjectId == subjectId }
            ?.let { AnimeController.ContinuationTarget(it) }
    }
    return AnimeController.ContinuationTarget(candidate, target.followsCompleted)
}

private fun detailSuccessorCheckpoint(state: AnimeScreenState, subjectId: String, target: AnimeEpisode?,
    followsCompleted: Boolean): AnimeWatchProgress? {
    if (!followsCompleted || target == null || target.subjectId != subjectId) return null
    return state.episodeProgress[target.id]?.takeIf { it.matchesEpisode(target) }
}

private fun detailResumeCheckpoint(state: AnimeScreenState, subjectId: String,
    saved: AnimeWatchProgress): AnimeWatchProgress? = state.episodeProgress[saved.episodeId]?.takeIf {
    it.subjectId == subjectId && it.episodeId == saved.episodeId && it.sourceId == saved.sourceId &&
        it.updatedAt == saved.updatedAt && it.assetId == saved.assetId &&
        it.localDownloadId == saved.localDownloadId && it.completed == saved.completed && it.positionMs == saved.positionMs
}

@Composable
private fun rememberDetailDownload(controller: AnimeController, subjectId: String,
    offlineProgress: AnimeWatchProgress?): AnimeDetailDownload? {
    if (offlineProgress == null) return null
    val downloads = controller.downloads.state
    return key(subjectId, offlineProgress.localDownloadId, offlineProgress.episodeId, offlineProgress.assetId, offlineProgress.sourceId) {
        val projection = remember(downloads) {
            downloads.map { animeDetailDownload(it, subjectId, offlineProgress) }.distinctUntilChanged()
        }
        val initial = remember(downloads) { animeDetailDownload(downloads.value, subjectId, offlineProgress) }
        projection.collectAsStateWithLifecycle(initialValue = initial).value
    }
}

/** Only the native per-episode checkpoint can reopen a proven offline target. */
private fun detailOfflineProgress(state: AnimeScreenState, subjectId: String, episode: AnimeEpisode?,
    previous: AnimeWatchProgress?, followsCompleted: Boolean): AnimeWatchProgress? {
    if (previous == null) return null
    val progress = if (!followsCompleted) {
        detailResumeCheckpoint(state, subjectId, previous) ?: previous.takeIf {
            it.completed && it.episodeId == episode?.id && it.subjectId == subjectId &&
                it.episodeId !in state.episodeProgress
        }
    } else detailSuccessorCheckpoint(state, subjectId, episode, followsCompleted)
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
    input: AnimeSearchInput,
    position: LazyListState,
    scope: CoroutineScope,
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
    val editing = search != null && query.trim().take(160) != search.query
    val showCandidates = search != null && !unlink && !editing
    // Only this field and its contiguous candidate rows belong to the metadata picker.
    val fieldIndex = when { forComments -> 0; forRelated -> 2; else -> 1 }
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
                AnimeSearchField(query, onQueryChange, "全名或原名", enabled = active, input = input, onSubmit = onSearch)
            if (search != null) {
                val editable = active && !search.saving
                if (unlink && linked != null) {
                    Text("解除 ${linked.title} 的资料与评论关联？", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MotionTextButton(onClick = { onRequestUnlink(false) }, enabled = editable) { Text("保留关联") }
                        MotionButton(onClick = { onSave(null) }, enabled = editable) { Text("解除关联") }
                    }
                } else {
                    AnimeSearchField(query, onQueryChange, "全名或原名", enabled = editable, input = input,
                        onSubmit = onSearch, revealResults = if (showCandidates && search.candidates.isNotEmpty()) ({
                            scope.launch {
                                position.scrollToItem(fieldIndex + 1)
                                input.results.requestSearchFocus { editable && !input.composing }
                            }
                        }) else null)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MotionTextButton(onClick = onSearch, enabled = editable && query.isNotBlank() && !input.composing) {
                            Text("搜索 Bangumi")
                        }
                        if (linked != null) MotionTextButton(onClick = { onRequestUnlink(true) }, enabled = editable) {
                            Text("解除关联")
                        }
                    }
                }
                when {
                    search.saving -> AnimeDetailStatus("正在保存资料关联", Icons.Outlined.Info, loading = true)
                    editing && !unlink -> MotionTextButton(onClick = { onQueryChange(search.query) }, enabled = editable) {
                        Text("返回「${search.query}」的结果", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    search.loading -> AnimeDetailStatus("正在查找 ${search.query}", Icons.Outlined.Search, loading = true)
                    search.error != null -> AnimeDetailStatus("资料操作未完成", Icons.Outlined.Info, detail = search.error)
                    !unlink && search.candidates.isEmpty() -> AnimeQuietLabel("未找到 ${search.query} 的资料，可用原名或加上季度再搜索。")
                    !unlink -> AnimeQuietLabel("选择相同作品与季度，补充剧集与评论资料。")
                }
            }
        }
    }
    if (search != null && showCandidates) items(search.candidates, key = { "metadata:${it.id}" }) { candidate ->
        val reviewed = candidate.id == reviewedId
        val enabled = active && !search.saving && !input.composing
        Column(Modifier.motionInputGate(enabled).animeSearchResults(input, enabled) {
            scope.launch {
                position.scrollToItem(fieldIndex)
                input.field.requestSearchFocus { enabled }
            }
        }) {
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
    art: AnimeDetailArt,
    synopsis: String,
    showSynopsis: Boolean,
    inlinePlay: (@Composable () -> Unit)?,
    trail: (@Composable () -> Unit)?,
    onInformation: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surface = colors.surface
    val facts = remember(subject, metadata) { animeDetailFacts(subject, metadata) }
    val title = subject.title.ifBlank { subject.originalTitle }
    val alternate = remember(title, subject.originalTitle, metadata?.originalTitle, metadata?.title) {
        listOfNotNull(subject.originalTitle, metadata?.originalTitle, metadata?.title)
            .firstOrNull { it.isNotBlank() && it != title }
    }
    val motion = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
    val accessibility = LocalGlassAccessibilitySettings.current
    val opaque = accessibility.reduceTransparency || accessibility.increaseContrast
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val hue = art.hue
    val paper = animeDetailPaper(hue, .20f)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(if (wide) RoundedCornerShape(20.dp) else RoundedCornerShape(0.dp))) {
        val phone = !wide && maxWidth < 650.dp * scale
        val gutter = if (inlinePlay != null || wide) 8.dp else if (maxWidth < 340.dp) 12.dp else 16.dp
        val innerWidth = (maxWidth - gutter * 2).coerceAtLeast(1.dp)
        val gap = if (compact || scale > 1.2f) 8.dp else 12.dp
        // Keep a useful title measure. At large font scales the image is available in
        // the work profile; the first screen must still expose the list and play target.
        val posterWidth = when {
            compact || wide -> minOf(innerWidth * .24f, 72.dp)
            phone -> minOf(innerWidth * .29f, if (roomForCover) 108.dp else 82.dp)
            else -> minOf(innerWidth * .30f, 156.dp)
        }
        val showPoster = innerWidth - posterWidth - gap >= 148.dp * scale
        val inlineFollow = showPoster && !compact && roomForCover &&
            innerWidth - posterWidth - gap >= 184.dp * scale
        val shortTitle = compact || scale > 1.2f || !roomForCover
        val washTone = paper.takeUnless { opaque || it == surface }
        val washAmount = animateFloatAsState(if (washTone == null) 0f else 1f,
            if (motion && !opaque) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(),
            label = "anime-poster-wash")
        Box(Modifier.matchParentSize().mangaHazeSource(backdrop).background(surface).drawWithCache {
            val x = gutter.toPx() + posterWidth.toPx() * .48f
            val tintEnd = phone && showPoster
            val origin = Offset(if ((layoutDirection == LayoutDirection.Rtl) != tintEnd) size.width - x else x, size.height * .36f)
            val radius = maxOf(size.width * (if (phone) .94f else .54f), size.height * .68f, 1f)
            val wash = washTone?.let { Brush.radialGradient(
                0f to it, .56f to lerp(surface, it, .48f),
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
                if (compact) 8.dp else 12.dp, shadowRadius = if (opaque) 0.dp else if (compact) 5.dp else 8.dp)
                .background(hue?.takeUnless { opaque }?.let { lerp(surface, it, .18f) } ?: colors.surfaceContainerLow),
                contentAlignment = Alignment.Center) {
                if (art.image == null) art.Placeholder(title, active, Modifier.fillMaxSize())
                else Image(art.painter, contentDescription = null,
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().mangaHazeSource(backdrop))
            }
        }
        val identity: @Composable (Modifier) -> Unit = { slot ->
            Column(slot, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MediaDetailTitle(title, Modifier.fillMaxWidth().detailEntrance(arrival, DetailBeat.Title),
                    enabled = active, compact = shortTitle, maxLines = if (shortTitle || phone && !showSynopsis) 2 else 3,
                    style = animeWorkTitleStyle(large = true).copy(
                        fontSize = if (shortTitle) 20.sp else if (phone) 24.sp else 27.sp,
                        lineHeight = if (shortTitle) 26.sp else if (phone) 30.sp else 34.sp),
                    onOpen = onInformation)
                if (!phone && !shortTitle && alternate != null) Text(alternate,
                    Modifier.detailEntrance(arrival, DetailBeat.Title),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (facts.isNotBlank()) Text(facts, Modifier.detailEntrance(arrival, DetailBeat.Title),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (accessibility.increaseContrast) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = if (shortTitle) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (inlineFollow) {
                    followAction()
                    AnimeDetailRatingLinks(subject, metadata, scores, active,
                        (if (scores.isEmpty()) Modifier else Modifier.fillMaxWidth()).detailEntrance(arrival, DetailBeat.Title))
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = gutter, end = gutter,
            top = contentTopPadding + if (compact) 4.dp else 12.dp, bottom = if (compact) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = if (showPoster) Alignment.Top else Alignment.CenterVertically) {
                if (showPoster && !phone) poster()
                identity(Modifier.weight(1f))
                if (showPoster && phone) poster()
            }
            inlinePlay?.invoke()
            if (!inlineFollow) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                followAction()
                Box(Modifier.weight(1f)) {
                    AnimeDetailRatingLinks(subject, metadata, scores, active,
                        (if (scores.isEmpty()) Modifier else Modifier.fillMaxWidth()).detailEntrance(arrival, DetailBeat.Title))
                }
            }
            trail?.invoke()
            if (showSynopsis) MediaDetailSynopsis(synopsis, Modifier.detailEntrance(arrival, DetailBeat.Episodes),
                lines = if (wide) 3 else 2, enabled = active, onOpen = onInformation)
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
    val fileCount = remember(subjectId, files?.items, focus?.id) { files?.cloudMatchCount(focus) ?: 0 }
    val shares = remember(index?.rows) { index?.cloudShareCount ?: 0 }
    val count = fileCount + shares
    val scanning = !files?.running.isNullOrEmpty()
    val failed = !files?.failures.isNullOrEmpty()
    val busy = index == null || index.busy || scanning
    val progress = index?.takeIf { it.busy && it.total > 0 && it.searched in 1 until it.total }
    val result = rememberSearchReceipt(subjectId to focus?.id, Unit.takeIf { count > 0 }, active)
    val status = remember(index, fileCount, scanning, failed) {
        index?.cloudStatus(fileCount, scanning, failed)
            ?: if (fileCount == 0) "查找中" else "$fileCount 个文件 · 分享查找中"
    }
    if (short) {
        MotionIconButton(onOpen, Modifier.size(48.dp).semantics { stateDescription = status },
            enabled = active, tooltip = "网盘来源 · $status") {
            Icon(Icons.Outlined.Cloud, "查看网盘来源", Modifier.size(20.dp).searchReceipt(result),
                tint = if (!busy && (index?.error != null || failed) && count == 0)
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
        return
    }
    MotionTextButton(onOpen, enabled = active,
        modifier = Modifier.heightIn(min = 48.dp).semantics { stateDescription = status },
        contentPadding = PaddingValues(horizontal = 8.dp)) {
        Box(Modifier.size(20.dp).searchReceipt(result), contentAlignment = Alignment.Center) {
            when {
                active && progress != null -> MotionBusyIndicator({ progress.searched.toFloat() / progress.total },
                    Modifier.size(15.dp), strokeWidth = 1.5.dp)
                active && busy -> MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
                !busy && (index?.error != null || failed) && count == 0 ->
                    Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                else -> Icon(Icons.Outlined.Cloud, null)
            }
        }
        Spacer(Modifier.width(4.dp))
        Text("网盘", maxLines = 1, softWrap = false)
        // Keep the neighboring source selector still as files and share hints arrive.
        Box(Modifier.width(32.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)).clearAndSetSemantics { },
            contentAlignment = Alignment.Center) {
            Text(when {
                count > 99 -> "99+"
                count > 0 -> count.toString()
                busy -> "…"
                else -> "—"
            }, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                maxLines = 1, softWrap = false)
        }
    }
}

private data class AnimeDetailPlaybackSource(
    val availability: AnimeEpisodeAvailability? = null,
    val onlineCount: Int = 0,
    val canRetry: Boolean = false,
    val fixed: Pair<String, String>? = null,
    val previous: Pair<String, String>? = null,
    val driveMatched: Boolean = false,
)

/** Count providers once, preserving a user's pinned source. A good line at
 * another provider must not make an unavailable pinned line look playable. */
private fun detailPlaybackSource(controller: AnimeController, state: AnimeScreenState, episode: AnimeEpisode?,
    driveEpisodes: Set<String>, fixed: String?, checkpoint: AnimeWatchProgress?): AnimeDetailPlaybackSource {
    if (episode == null) return AnimeDetailPlaybackSource()
    val id = episode.id
    val lines = controller.confirmedPlaybackLines(id, state)
    val drive = id in driveEpisodes
    val ready = mutableSetOf<String>()
    var eligible = false
    var retry = false
    for (line in lines) {
        val relevant = fixed == null || line.sourceId == fixed
        if (relevant) eligible = true
        if (line.sourceId in ready) continue
        if (controller.recentPlaybackLineFailure(id, line, state) == null) ready += line.sourceId
        else if (relevant && !retry) retry = controller.canAttemptPlaybackLine(id, line, state)
    }
    val availability = when {
        (if (fixed != null) fixed in ready else ready.isNotEmpty() || drive) -> AnimeEpisodeAvailability.MATCHED
        lines.isEmpty() && (!drive || fixed == null) -> controller.episodeAvailability(id, state, driveEpisodes)
        state.detailLoading || state.sourceAggregationRunning || state.episodeOptionsLoading ->
            AnimeEpisodeAvailability.CHECKING
        eligible -> AnimeEpisodeAvailability.RECENTLY_FAILED
        else -> AnimeEpisodeAvailability.UNMATCHED
    }
    val preferred = fixed?.let { source ->
        source to (lines.firstOrNull { it.sourceId == source }?.sourceName ?: animeSourceName(source, state))
    }
    val previous = lines.firstOrNull { it.sourceId == checkpoint?.sourceId && it.sourceId in ready }
        ?.let { it.sourceId to it.sourceName }
    return AnimeDetailPlaybackSource(availability, ready.size, retry, preferred, previous, drive)
}

@Composable
private fun AnimeDetailSourceRow(
    episode: AnimeEpisode?,
    source: AnimeDetailPlaybackSource,
    offline: AnimeDetailOffline?,
    looking: Boolean,
    hasIssues: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    phone: Boolean = false,
    managementInDock: Boolean = false,
    checked: Int,
    total: Int,
    onOpen: () -> Unit,
    cloudAction: (@Composable (short: Boolean) -> Unit)?,
    onManage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val availability = source.availability
    val checking = if (total > 0 && checked in 0 until total) "核对来源 $checked/$total" else "正在核对来源"
    val matched = offline == AnimeDetailOffline.READY || offline == null && availability == AnimeEpisodeAvailability.MATCHED
    val problem = offline == AnimeDetailOffline.MISSING || offline == null &&
        (availability == AnimeEpisodeAvailability.RECENTLY_FAILED ||
            source.fixed != null && availability == AnimeEpisodeAvailability.UNMATCHED)
    val busy = offline == AnimeDetailOffline.CHECKING || offline == null &&
        (availability == AnimeEpisodeAvailability.CHECKING || availability == null && looking)
    val online = listOfNotNull(
        "${source.onlineCount} 个在线来源".takeIf { source.onlineCount > 0 },
        "网盘已匹配".takeIf { source.driveMatched }
    ).joinToString(" · ")
    val pinned = source.fixed
    val badge = pinned ?: source.previous
    val caption = when {
        offline == AnimeDetailOffline.READY -> "离线已就绪"
        offline == AnimeDetailOffline.CHECKING -> "核对离线文件"
        offline == AnimeDetailOffline.MISSING -> "离线文件暂不可用"
        availability == AnimeEpisodeAvailability.UPCOMING -> episode?.let { upcomingEpisodeLabel(it, fullDate = true) } ?: "尚未放送"
        pinned != null -> "固定 · ${pinned.second}"
        matched -> online.ifBlank { "本集已匹配" }
        busy -> checking
        problem -> if (source.canRetry) "播放失败 · 可重试" else "来源暂不可用"
        availability == AnimeEpisodeAvailability.UNMATCHED -> "查找本集来源"
        hasIssues -> "部分来源暂不可用"
        else -> "查看作品来源"
    }
    val context = when {
        offline == AnimeDetailOffline.MISSING -> online.ifBlank { "查看其他来源" }
        offline != null -> online
        pinned != null && busy -> checking
        pinned != null && problem -> listOfNotNull(if (source.canRetry) "可重试" else "本集暂不可用",
            online.takeIf(String::isNotBlank)).joinToString(" · ")
        pinned != null && matched -> online
        matched -> listOfNotNull(source.previous?.let { "上次用 ${it.second}" },
            checking.takeIf { looking }).joinToString(" · ")
        else -> ""
    }
    val interaction = remember { MutableInteractionSource() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val inline = maxWidth >= 564.dp * scale
        val shortCloud = maxWidth < (if (managementInDock) 312.dp else 364.dp) * scale
        val showChevron = maxWidth >= 260.dp * scale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .background(if (problem) colors.errorContainer.copy(alpha = .62f) else colors.surfaceContainerLow)
                .clickable(enabled = active, role = Role.Button, interactionSource = interaction, indication = null,
                    onClickLabel = if (episode == null) "查看作品来源" else "查看本集来源", onClick = onOpen)
                .motionPress(interaction, enabled = active, pressedScale = 1f)
                .heightIn(min = if (inline) 48.dp else 16.dp + 40.dp * scale)
                .padding(horizontal = if (compact || phone) 8.dp else 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    when {
                        busy && offline == null && total > 0 && checked in 1 until total ->
                            MotionBusyIndicator({ checked.toFloat() / total }, Modifier.size(16.dp), strokeWidth = 1.5.dp)
                        busy -> MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                        problem -> Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(20.dp), tint = colors.error)
                        offline == AnimeDetailOffline.READY -> Icon(Icons.Outlined.DownloadDone, null,
                            Modifier.size(20.dp), tint = colors.primary)
                        badge != null -> AnimeSourceMark(badge.first, badge.second, size = 20.dp)
                        else -> Icon(Icons.Outlined.SwapHoriz, null, Modifier.size(20.dp),
                            tint = if (matched) colors.primary else colors.onSurfaceVariant)
                    }
                }
                val target = episode?.let(::animeEpisodeLabel)
                val named = episode?.subjectId?.startsWith("native:") == true
                val inlineNumber = inline && target != null && !named
                val primary = if (inlineNumber) "$target · $caption" else caption
                val supporting = when {
                    inlineNumber || target == null -> context
                    context.isBlank() -> target
                    problem || busy -> "$context · $target"
                    else -> "$target · $context"
                }
                val ink = if (problem) colors.onErrorContainer else colors.onSurfaceVariant
                Column(Modifier.weight(1f)) {
                    Text(primary, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold, color = if (problem) colors.onErrorContainer else colors.onSurface,
                        maxLines = if (inline || supporting.isNotBlank()) 1 else 2, overflow = TextOverflow.Ellipsis)
                    if (!inline && supporting.isNotBlank()) Text(supporting, color = ink,
                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (inline && supporting.isNotBlank()) Text(supporting, Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (showChevron)
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = ink)
            }
            cloudAction?.invoke(shortCloud)
            if (episode != null && !managementInDock)
                DetailAction(Icons.Outlined.Link, "管理作品来源", enabled = active, onClick = onManage)
        }
    }
}

private enum class EpisodeView(val caption: String) { ALL("全部"), NEW("未看"), STARTED("在看"), FINISHED("已看") }

private fun AnimeEpisode.viewState(completed: Set<String>, progress: Map<String, AnimeWatchProgress>): EpisodeView {
    if (id in completed) return EpisodeView.FINISHED
    val row = progress[id]
    return if (row != null && row.matchesEpisode(this) && !row.completed && row.positionMs > 0L)
        EpisodeView.STARTED else EpisodeView.NEW
}

/** A filter menu and repeated changes of view share a single scan. The normal catalogue needs none. */
private class EpisodeViews(
    private val episodes: List<AnimeEpisode>,
    completed: Set<String>,
    progress: Map<String, AnimeWatchProgress>,
) {
    private val grouped by lazy(LazyThreadSafetyMode.NONE) {
        episodes.groupBy { it.viewState(completed, progress) }
    }
    fun rows(view: EpisodeView): List<AnimeEpisode> =
        if (view == EpisodeView.ALL) episodes else grouped[view].orEmpty()
}

/** Use the remaining catalogue width, including the side-by-side desktop layout.
 * Both weights participate before deciding whether to display counts or extra tools.
 * A new selection never changes the widths assigned to its neighbours. */
@Composable
private fun AnimeEpisodeToolbar(
    subjectId: String, main: Int, extra: Int, selectedTab: Int, episodes: List<AnimeEpisode>,
    completed: Set<String>, views: EpisodeViews, selected: EpisodeView, available: Boolean,
    reversed: Boolean, list: Boolean, error: String?, phone: Boolean, active: Boolean,
    backdrop: HazeState, modifier: Modifier, onGroup: (Int) -> Unit, onFilter: (EpisodeView) -> Unit,
    onRetry: () -> Unit, onLocate: (() -> Unit)?, onSearch: () -> Unit, onReverse: () -> Unit, onLayout: () -> Unit,
) {
    val multiple = main + extra > 1
    val groups = main > 0 && extra > 0
    val labels = remember { listOf("正片", "特别篇") }
    val counted = remember(main, extra) { listOf("正片 · $main", "特别篇 · $extra") }
    val filters = remember { EpisodeView.entries.map { it.caption } }
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val target = if (phone) 48.dp else 44.dp
    val retry = error != null && main + extra > 0
    // Match FittedChoiceTabs' two font weights and 14dp cell padding. Round
    // outward for density rounding and always let the shared tabs verify the fit.
    val texts = (if (groups) labels + counted else emptyList()) + (if (available) filters else emptyList())
    val ink = if (texts.isNotEmpty()) rememberTabLabelPixels(texts, 13.sp, FontWeight.SemiBold, FontWeight.Medium)
        else emptyList()
    fun rowWidth(widths: List<Float>) = widths.fold(0.dp) { width, pixels ->
        width + maxOf(44.dp, with(density) { pixels.toDp() } + 15.dp)
    }
    val headingWidth = if (groups) rowWidth(ink.take(2)) else 96.dp * scale
    val headingsWithCounts = if (groups) rowWidth(ink.drop(2).take(2)) else headingWidth
    val filterWidth = if (available) rowWidth(ink.takeLast(filters.size)) else 0.dp
    BoxWithConstraints(modifier) {
        val width = maxWidth
        val required = (if (retry) 44.dp else 0.dp) + (if (multiple) 96.dp else 0.dp)
        // Only the tiniest windows need a second line. Preserve the group name
        // and search target even when a failed refresh also needs a retry.
        val stacked = width < minOf(headingWidth, 48.dp + 45.dp * scale) + required +
            (if (!multiple && onLocate != null) target else 0.dp)
        val tools = (width - if (stacked) 0.dp else headingWidth).coerceAtLeast(0.dp)
        val locateMenu = multiple && onLocate != null && tools < required + target
        val occupied = required + if (!locateMenu && onLocate != null) target else 0.dp
        val orderMenu = multiple && tools < occupied + 44.dp
        val compact = orderMenu || locateMenu || tools < occupied + 88.dp
        val inline = !compact && available && tools >= occupied + 88.dp + filterWidth - 48.dp + 12.dp
        val expandedOrder = !compact && tools >= occupied + 88.dp + 48.dp * scale +
            (if (inline) filterWidth - 48.dp else 0.dp)
        val title: @Composable (Modifier) -> Unit = { slot ->
            if (groups) BoxWithConstraints(slot) {
                val showCounts = maxWidth >= headingsWithCounts
                FittedChoiceTabs(if (showCounts) counted else labels, selectedTab, onGroup, active,
                    Modifier.widthIn(max = maxOf(headingWidth, headingsWithCounts, 248.dp * scale)).fillMaxWidth(),
                    height = target, captions = counted)
            } else if (selected == EpisodeView.ALL) AnimeEpisodeCount(episodes, completed, slot)
            else Text("${selected.caption} · ${views.rows(selected).size} 集", slot.semantics { heading() },
                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val actions: @Composable () -> Unit = {
            if (retry && error != null) AnimeDetailRefreshNotice(error, backdrop, active, onRetry)
            if (onLocate != null && !locateMenu) DetailAction(Icons.Outlined.MyLocation, "定位上次观看集",
                enabled = active, hitSize = target, onClick = onLocate)
            if (multiple) {
                DetailAction(Icons.Outlined.Search, "查找全部剧集", enabled = active, hitSize = 48.dp, onClick = onSearch)
                if (!orderMenu) ChapterOrderControl(reversed, active, compact = !expandedOrder, onToggle = onReverse)
                AnimeEpisodeViewOptions(subjectId, views, selected, filters, available, compact,
                    filterWidth.takeIf { inline }, active, backdrop, onFilter,
                    onLocate.takeIf { locateMenu }, onReverse.takeIf { orderMenu }, reversed, list, onLayout)
            }
        }
        if (stacked) Column(Modifier.fillMaxWidth()) {
            title(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().heightIn(min = target), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) { actions() }
        } else Row(Modifier.fillMaxWidth().heightIn(min = target), verticalAlignment = Alignment.CenterVertically) {
            title(Modifier.weight(1f))
            actions()
        }
    }
}

@Composable
private fun AnimeEpisodeViewOptions(
    subjectId: String, views: EpisodeViews, selected: EpisodeView, labels: List<String>, available: Boolean,
    compact: Boolean, inlineWidth: Dp?, active: Boolean, backdrop: HazeState,
    onFilter: (EpisodeView) -> Unit, locate: (() -> Unit)?, reverse: (() -> Unit)?,
    reversed: Boolean, list: Boolean, onLayout: () -> Unit,
) {
    if (inlineWidth != null) {
        FittedChoiceTabs(labels, selected.ordinal, { onFilter(EpisodeView.entries[it]) }, active,
            Modifier.width(inlineWidth))
    } else if (compact || available) Box {
        var menu by remember(subjectId, compact, active) { mutableStateOf(false) }
        val filtered = selected != EpisodeView.ALL
        val title = if (compact) "剧集筛选、排序与布局" else "筛选剧集"
        if (filtered && LocalDensity.current.fontScale <= 1.3f) MotionTextButton({ menu = true }, enabled = active,
            contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp).semantics { stateDescription = title }) {
            Text(selected.caption, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        } else DetailAction(if (compact) Icons.Outlined.MoreHoriz else Icons.Outlined.FilterList,
            if (filtered) "$title · ${selected.caption}" else title, selected = menu || filtered,
            hitSize = 48.dp, enabled = active, onClick = { menu = true })
        AnchoredActionMenu(menu, if (!menu) emptyList() else buildList {
            if (available) EpisodeView.entries.forEach { view ->
                add(ActionMenuEntry("${view.caption} · ${views.rows(view).size} 集", selected = view == selected) { onFilter(view) })
            }
            if (compact) {
                if (locate != null) add(ActionMenuEntry("定位上次观看集", icon = Icons.Outlined.MyLocation, onClick = locate))
                if (reverse != null) add(ActionMenuEntry(if (reversed) "恢复目录原序" else "倒序查看目录",
                    icon = Icons.Outlined.SwapVert, onClick = reverse))
                add(ActionMenuEntry(if (list) "集数网格" else "分集列表",
                    icon = if (list) Icons.Outlined.GridView else Icons.Outlined.ViewList, onClick = onLayout))
            }
        }, onDismiss = { menu = false }, backdrop = backdrop, maximumWidth = 208.dp)
    }
    if (!compact) DetailAction(if (list) Icons.Outlined.GridView else Icons.Outlined.ViewList,
        if (list) "切换为集数网格" else "切换为分集列表", enabled = active, onClick = onLayout)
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
    episodes: List<AnimeEpisode>,
    columns: Int,
    position: LazyListState,
    prefix: Int,
    active: Boolean,
    horizontal: Dp,
    inline: Boolean = false,
) {
    val groupHeight = 6
    val scope = rememberCoroutineScope()
    val groupSize = groupHeight * columns
    val rangeCount = (episodes.size + groupSize - 1) / groupSize
    val motion = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
    var jump by remember(position) { mutableStateOf<Job?>(null) }
    DisposableEffect(position, episodes, columns, prefix, active) { onDispose { jump?.cancel() } }
    val selected by remember(position, prefix) {
        derivedStateOf {
            val lastRangeReached = position.canScrollBackward && !position.canScrollForward
            val visibleIndex = if (lastRangeReached) position.layoutInfo.totalItemsCount - 1 else position.firstVisibleItemIndex
            (visibleIndex - prefix).coerceAtLeast(0) / groupHeight
        }
    }
    if (rangeCount == 0) return
    val labels = remember(episodes, groupSize) {
        List(rangeCount) { index ->
            val first = episodes[index * groupSize]
            val last = episodes[minOf(episodes.size, (index + 1) * groupSize) - 1]
            when {
                first.number <= 0 || last.number <= 0 || !first.number.isFinite() || !last.number.isFinite() -> "第 ${index + 1} 组"
                first.id == last.id -> animeEpisodeNumber(first.number)
                first.number == last.number -> "第 ${index + 1} 组"
                else -> "${animeEpisodeNumber(first.number)}–${animeEpisodeNumber(last.number)}"
            }
        }
    }
    val range = selected.coerceIn(labels.indices)
    fun go(index: Int) {
        if (!active || index !in labels.indices) return
        jump?.cancel()
        val target = prefix + index * groupHeight
        val distance = abs(target - position.firstVisibleItemIndex)
        if (distance == 0 && position.firstVisibleItemScrollOffset == 0) return
        val nearby = distance <= position.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1) * 2
        if (inline) position.requestScrollToItem(target)
        else jump = scope.launch {
            if (motion && nearby) position.animateScrollToItem(target)
            else position.scrollToItem(target)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().motionInputGate(active)
        .padding(start = horizontal, end = horizontal, bottom = 2.dp)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val arrows = rangeCount > 4 && maxWidth >= 244.dp * scale && maxWidth < 86.dp * scale * rangeCount
        if (arrows) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MotionIconButton({ go(range - 1) }, enabled = active && range > 0,
                modifier = Modifier.size(44.dp), tooltip = "上一组剧集") {
                Icon(Icons.Outlined.ChevronLeft, "上一组剧集", Modifier.size(18.dp))
            }
            ChoiceMenu(labels, range, ::go, active, Modifier.weight(1f))
            MotionIconButton({ go(range + 1) }, enabled = active && range < labels.lastIndex,
                modifier = Modifier.size(44.dp), tooltip = "下一组剧集") {
                Icon(Icons.Outlined.ChevronRight, "下一组剧集", Modifier.size(18.dp))
            }
        } else FittedChoiceTabs(labels, range, ::go, active, Modifier.fillMaxWidth())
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
    trackingLabel: String,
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
                    val statusSpace = !iconsOnly && LocalDensity.current.fontScale <= 1.3f &&
                        LocalMangaWindow.current.width >= 332.dp * LocalDensity.current.fontScale
                    val showStatus = statusSpace && status != null
                    val triggerSize = if (statusSpace) Modifier.size(56.dp, 48.dp)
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
                    WatchStatusPicker(open, status, native, trackingLabel, backdrop,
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
private fun WatchStatusPicker(open: Boolean, status: AnimeWatchStatus?, native: Boolean, trackingLabel: String, backdrop: HazeState,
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
            if (!native) add(ActionMenuEntry(trackingLabel, icon = Icons.Outlined.Sync, onClick = onTrack))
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
                CompactMenuAction(Icons.Outlined.Sync, trackingLabel, enabled = open) {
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
    active: Boolean, onTag: (AnimeSubject, String) -> Unit, onInformation: () -> Unit) {
    val description = synopsis.text
    val tags = remember(tagOwner?.tags) { tagOwner?.tags.orEmpty().map(String::trim).filter(String::isNotBlank).distinct() }
    var allTags by rememberSaveable(subjectId, tagOwner?.id) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val alongside = maxWidth >= 748.dp * scale && tags.isNotEmpty() && description.isNotBlank()
        val visibleTags = if (alongside || maxWidth >= 524.dp * scale) 8 else 5
        val summary: @Composable (Modifier) -> Unit = { placement ->
            Column(placement) {
                ProfileSynopsis(description, split = alongside,
                    heading = listOfNotNull(synopsis.heading, synopsis.attribution).joinToString(" · "), active = active)
            }
        }
        val topics: @Composable (Modifier) -> Unit = { placement ->
            Column(placement) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (tags.isNotEmpty()) Text("相关标签", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    MotionTextButton(onInformation, enabled = active, modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text("作品资料", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp))
                    }
                }
                if (tagOwner != null && tags.isNotEmpty()) FlowRow(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Keep the disclosure in the same slot. Removing extra nodes at
                    // collapse also removes their focus and activation immediately.
                    val count = if (allTags) tags.size else minOf(visibleTags, tags.size)
                    for (index in 0 until count) {
                        val label = tags[index]
                        key(label) {
                            DetailTag(label, index, enabled = active, largeTouchTarget = true,
                                onClickLabel = "搜索${label}番剧", onClick = { if (active) onTag(tagOwner, label) })
                        }
                        if (index + 1 == visibleTags && tags.size > visibleTags)
                            DetailTag(if (allTags) "收起" else "+${tags.size - visibleTags}", tags.size,
                                enabled = active, largeTouchTarget = true,
                                onClickLabel = if (allTags) "收起更多标签" else "展开全部标签", onClick = { allTags = !allTags })
                    }
                }
            }
        }
        if (alongside) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            summary(Modifier.weight(2f))
            topics(Modifier.weight(1f))
        } else Column(Modifier.widthIn(max = 720.dp * scale).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (description.isNotBlank()) summary(Modifier.fillMaxWidth())
            topics(Modifier.fillMaxWidth())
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
    val motion = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
    BoxWithConstraints(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val below = actionLabel != null && maxWidth < (if (detail.isNullOrBlank()) 284.dp else 336.dp) * scale
        val action: @Composable () -> Unit = {
            if (actionLabel != null) MotionTextButton(onClick = onAction, modifier = Modifier.heightIn(min = 44.dp),
                contentPadding = PaddingValues(horizontal = 6.dp)) {
                Icon(actionIcon, null, Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text(actionLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (loading) MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
                else Icon(icon, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                Text(title, Modifier.weight(1f).padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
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
                if (!below) action()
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
            if (below) action()
        }
    }
}

private fun upcomingEpisodeLabel(episode: AnimeEpisode, fullDate: Boolean = false): String {
    val date = episode.airDate?.takeIf { it.isNotBlank() } ?: return "尚未放送"
    return "预计 ${if (fullDate) date else date.substringAfter('-')}"
}

/** Search submission and the corresponding cell carry the same checked offline generation. */
private data class EpisodeSelection(
    val progress: AnimeWatchProgress?,
    val generation: String? = null,
    val successor: AnimeController.OfflineContinuation? = null,
    val offlineReady: Boolean? = null,
)

@Composable
private fun rememberEpisodeSelection(
    controller: AnimeController,
    state: AnimeScreenState,
    episode: AnimeEpisode,
    previous: AnimeWatchProgress?,
    previousId: String?,
    nextId: String?,
    next: AnimeController.OfflineContinuation?,
): EpisodeSelection {
    val progress = state.episodeProgress[episode.id]?.takeIf { it.matchesEpisode(episode) }
        ?: previous?.takeIf { it.subjectId == episode.subjectId && previousId == episode.id &&
            (it.episodeId != episode.id || it.matchesEpisode(episode)) }
    if (progress?.localDownloadId != null) {
        val originals by controller.downloads.playable.collectAsStateWithLifecycle()
        return remember(episode.subjectId, progress, originals) {
            val generation = controller.historyDownloadGeneration(episode.subjectId, progress, originals)
            EpisodeSelection(progress, generation, offlineReady = generation != null)
        }
    }
    if (progress == null && nextId == episode.id && previous?.localDownloadId != null && previous.completed) {
        val confirmed = next?.takeIf { it.previous == previous && it.next.episode.id == episode.id &&
            it.next.subject.id == episode.subjectId }
        return EpisodeSelection(null, successor = confirmed, offlineReady = confirmed != null)
    }
    return EpisodeSelection(progress)
}

@Composable
private fun AnimeEpisodeCell(
    episode: AnimeEpisode,
    completed: Boolean,
    selectionLabel: String?,
    progress: AnimeWatchProgress?,
    offlineReady: Boolean?,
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
    narrowIdentity: Boolean = false,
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
            AnimeEpisodeTile(episode, availability, progress, completed, selectionLabel,
                active && !menuMounted, selectEpisode, selectSources, modifier = Modifier.weight(1f), listRow = true,
                onMore = openMenu, titleFirst = true, mobileDirectory = mobileDirectory, localAvailable = offlineReady,
                narrowIdentity = narrowIdentity)
            if (mobileDirectory) MotionIconButton(onClick = selectSources, enabled = active && !menuMounted,
                modifier = Modifier.size(48.dp), tooltip = "选择本集来源") {
                Icon(Icons.Outlined.SwapHoriz, "${animeEpisodeLabel(episode)}的播放来源", Modifier.size(19.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            } else MotionIconButton(onClick = openMenu, enabled = active && !menuMounted,
                modifier = Modifier.size(44.dp), tooltip = "本集操作") {
                Icon(Icons.Outlined.MoreHoriz, "本集操作", Modifier.size(18.dp))
            }
        } else AnimeEpisodeTile(episode, availability, progress, completed, selectionLabel,
            active && !menuMounted, selectEpisode, selectSources, onMore = openMenu, mobileDirectory = mobileDirectory,
            numberGrid = true, localAvailable = offlineReady)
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
