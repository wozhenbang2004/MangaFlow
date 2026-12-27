package dev.mangaflow.anime.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.*
import dev.mangaflow.anime.player.AnimePlayerPhase
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.*
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.launch

private data class EpisodeMappingDraft(val sourceId: String, val catalogKey: String, val episode: AnimeSourceEpisode)

private fun episodeRangeLabel(localNumber: Int, endpoint: AnimeController.EpisodeRangeEndpoint): String =
    "本番第 $localNumber 集 → 来源第 ${endpoint.number} 集" +
        endpoint.caption.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()

private enum class AnimeSourceTools { CANDIDATES, SEARCH, DIAGNOSTICS }

private class SourceSearchSection(val result: AnimeSourceResult,
    val matching: List<AnimeSourceTitle>, val others: List<AnimeSourceTitle>) {
    val hasRows get() = matching.isNotEmpty() || others.isNotEmpty()
}

private enum class AnimeBoundSourceMark { CURRENT, READY, AUTOMATIC, LOADING, ISSUE }

private fun AnimeSourceTitle.referenceKey(): String = "$sourceId:${id.length}:$id:$url"

/** Desktop history buttons arrive outside the dialog's platform BackHandler chain. */
internal class AnimeSourcePanelBack {
    private var step: (() -> Unit)? = null

    fun dispatch(fallback: () -> Unit) = (step ?: fallback).invoke()

    @Composable
    fun Bind(enabled: Boolean, onBack: () -> Unit) {
        val current = rememberUpdatedState(onBack)
        DisposableEffect(this, enabled) {
            val owner: () -> Unit = { current.value() }
            if (enabled) step = owner
            onDispose { if (step === owner) step = null }
        }
    }
}

/** A focused dialog can receive the shortcut instead of the workspace. Editors get first refusal. */
internal fun Modifier.animeSourceBackKeys(onBack: () -> Unit): Modifier {
    if (platformKind != PlatformKind.DESKTOP) return this
    return onKeyEvent { event ->
        val shortcut = if (event.isAltPressed) event.key == Key.DirectionLeft else event.key == Key.Escape
        if (!shortcut || event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed) false
        else {
            if (event.type == KeyEventType.KeyUp) onBack()
            true
        }
    }
}

@Composable
internal fun AnimeSourcesPanel(
    visible: Boolean,
    state: AnimeScreenState,
    controller: AnimeController,
    backdrop: HazeState,
    focusEpisode: AnimeEpisode?,
    overVideo: Boolean,
    recovering: Boolean,
    isPickerCurrent: () -> Boolean,
    panelBack: AnimeSourcePanelBack,
    onDismiss: () -> Unit,
    onPlay: (String, AnimeEpisodeOption) -> Unit,
    onPlaySource: (String, String) -> Unit,
    onAutomaticPlay: (AnimeEpisode, String?) -> Unit,
    onOpenSourceWork: ((AnimeSourceTitle) -> Unit)? = null,
    openCloud: Boolean = false,
) {
    val subject = state.detail?.subject
    LaunchedEffect(visible, subject?.id, focusEpisode?.id) {
        if (visible && subject != null) controller.verifyEpisodeSources(focusEpisode?.id)
    }
    // Direct entry owns one sheet from the first frame. Inside the source picker and
    // over playback keep navigating in the existing host, without stacking a second sheet.
    if (visible && openCloud && !overVideo && state.detail != null && controller.cloud != null) {
        CloudSourceSheet(controller, state.detail, focusEpisode, controller.cloud, backdrop, isPickerCurrent,
            panelBack, onDismiss)
        return
    }
    val uriHandler = LocalUriHandler.current
    var websiteError by remember { mutableStateOf<String?>(null) }
    val openWebsite: (String) -> Unit = { sourceId ->
        val url = controller.sourceHomes[sourceId]
        if (url != null) runCatching { uriHandler.openUri(url) }.onFailure {
            websiteError = "无法打开来源网站，请在浏览器访问 " + url
        }
    }
    val detailVisit = controller.relatedSourceVisit
    val submittedTerm = state.sourceSearchTerm
    var query by remember(subject?.id, detailVisit) { mutableStateOf(submittedTerm.ifBlank { subject?.title.orEmpty() }) }
    val searchInput = remember(subject?.id, detailVisit) { AnimeSearchInput(query) }
    val searchScope = rememberCoroutineScope()
    val editingSearch = query.trim() != submittedTerm
    var mapping by remember(subject?.id, focusEpisode?.id) { mutableStateOf<EpisodeMappingDraft?>(null) }
    var rangeReview by remember(subject?.id, focusEpisode?.id, visible) { mutableStateOf<AnimeController.EpisodeRangeReview?>(null) }
    var expandedSource by remember(subject?.id, focusEpisode?.id) { mutableStateOf<String?>(null) }
    var sourceDetails by remember(subject?.id, focusEpisode?.id) { mutableStateOf<String?>(null) }
    var lineDetails by remember(subject?.id, focusEpisode?.id, sourceDetails) { mutableStateOf<AnimeEpisodeOption?>(null) }
    var groupDetails by remember(subject?.id, focusEpisode?.id, sourceDetails) { mutableStateOf(false) }
    var tools by remember(subject?.id, focusEpisode?.id) { mutableStateOf<AnimeSourceTools?>(null) }
    val manageExpanded = tools == AnimeSourceTools.SEARCH
    val aggregationExpanded = tools == AnimeSourceTools.DIAGNOSTICS
    var searchDiagnosticsExpanded by remember(detailVisit, submittedTerm) { mutableStateOf(false) }
    var expandedResults by remember(detailVisit, submittedTerm) { mutableStateOf(emptySet<String>()) }
    var episodeQuery by remember(focusEpisode?.id) { mutableStateOf("") }
    var mappingLimit by remember(expandedSource, episodeQuery) { mutableIntStateOf(40) }
    val preview = state.previewCatalog
    val subjectId = subject?.id
    var requestedPreview by remember(subjectId) { mutableStateOf<AnimeSourceTitle?>(null) }
    var pendingSourceWork by remember(subjectId, detailVisit) { mutableStateOf<AnimeSourceTitle?>(null) }
    var presentedOwner by remember { mutableStateOf<String?>(null) }
    SideEffect { if (visible) presentedOwner = subjectId }
    val presenting = visible || presentedOwner != null
    fun closePreview() {
        requestedPreview = null
        controller.dismissSourcePreview()
    }
    val previewKey = preview?.title?.referenceKey()
    var allPreviewEpisodes by remember(previewKey) { mutableStateOf(false) }
    // The same tab owns its scroll position in the desktop rail and in the compact player sheet.
    val pageScrolls = remember(subjectId, detailVisit, focusEpisode?.id) { mutableMapOf<AnimeSourceTools?, LazyListState>() }
    val searchScroll = remember(detailVisit, submittedTerm) { LazyListState() }
    val draftScroll = remember(detailVisit) { LazyListState() }
    val previewScroll = key(previewKey) { rememberLazyListState() }
    val bindings = remember(presenting, state.sourceBindings, subjectId) {
        if (presenting) state.sourceBindings.filter { it.subjectId == subjectId }.distinctBy { it.catalog.sourceId }
        else emptyList()
    }
    val linkedKeys = remember(bindings) { bindings.map { it.catalog.referenceKey() }.toSet() }
    val boundIds = remember(bindings) { bindings.map { it.catalog.sourceId }.toSet() }
    val catalogs = remember(presenting, state.sourceCatalogs) {
        if (presenting) state.sourceCatalogs.associateBy { it.title.referenceKey() } else emptyMap()
    }
    val excludedSourceIds = state.library.firstOrNull { it.subject.id == subjectId }?.excludedSourceIds.orEmpty()
    val pending = remember(presenting, state.groupSourceCandidates, state.associationChoices, boundIds, excludedSourceIds) {
        if (!presenting) emptyList() else
        (state.groupSourceCandidates + state.associationChoices.values.flatten()).distinctBy { it.referenceKey() }.filterNot {
            it.sourceId in boundIds || it.sourceId in excludedSourceIds
        }
    }
    val candidateKeys = remember(pending) { pending.map { it.referenceKey() }.toSet() }
    val candidateSourceIds = remember(pending) { pending.map { it.sourceId }.toSet() }
    val previewLinked = previewKey != null && previewKey in linkedKeys
    val previousBinding = preview?.let { candidate -> bindings.firstOrNull {
        it.catalog.sourceId == candidate.title.sourceId && it.catalog.referenceKey() != candidate.title.referenceKey()
    } }
    val nativeSourceId = subject?.externalIds?.get("native-source")
    val openAsNative = preview?.title?.let { title ->
        nativeSourceId != null && when (title.sourceId) {
            nativeSourceId -> controller.sourceSubject(title).id != subjectId
            else -> nativeSourceId !in boundIds
        }
    } == true
    val failedPreview = requestedPreview?.takeIf { preview == null && !state.previewLoading && state.sourceError != null }
    val previewing = preview != null || state.previewLoading || failedPreview != null
    val episodeLines = focusEpisode?.takeIf { presenting }?.let { controller.confirmedPlaybackLines(it.id, state) }.orEmpty()
        .filter { it.catalog.referenceKey() in linkedKeys }
    val workSamples = if (visible && focusEpisode == null) controller.workPlaybackMeasurements(state) else emptyMap()
    val rankedOptions = if (presenting) focusEpisode?.let { controller.rankedPlaybackLines(it.id) }.orEmpty() else emptyList()
    val rankedLines = remember(episodeLines, rankedOptions) {
        val confirmed = episodeLines.associateBy(controller::optionKey)
        rankedOptions.mapNotNull { confirmed[controller.optionKey(it)] }
    }
    val recommendedLine = rankedLines.firstOrNull()
    val activeLine = state.selectedPlaybackOption.takeIf { state.selectedEpisodeId == focusEpisode?.id }?.let { current ->
        episodeLines.singleOrNull { controller.samePlaybackLine(it, current) }
    }
    val focusId = focusEpisode?.id
    val fixedSourceId = subjectId?.let(controller::explicitPlaybackSource)
    val fixedSourceLabel = fixedSourceId?.let { "本剧固定 · " + animeSourceName(it, state) }
    fun useAutomaticSource(): Boolean =
        visible && isPickerCurrent() && subjectId != null && controller.useAutomaticPlaybackSource(subjectId, detailVisit)
    var coverageExpanded by remember(subjectId, detailVisit) { mutableStateOf(false) }
    val playbackTarget = state.playbackTarget?.takeIf { it.episode.subjectId == subjectId && it.episode.id == focusId }
    val manualLine = playbackTarget?.manualOption?.let { requested ->
        episodeLines.singleOrNull { controller.samePlaybackLine(it, requested) }
    }
    val openingSourceId = if (state.resolving && playbackTarget?.error == null)
        playbackTarget?.sourceId ?: manualLine?.sourceId ?: playbackTarget?.requestedSourceId else null
    // A selection is published before the native player opens. Observe only changes
    // to its verified output, never the moving playhead or the download counters.
    val output = if (overVideo && presenting && !recovering && activeLine != null && focusEpisode != null) {
        val observations = controller.player.state.collectAsStateWithLifecycle()
        val signal by remember(observations, activeLine, focusEpisode.subjectId, focusEpisode.id) {
            derivedStateOf(structuralEqualityPolicy()) {
                val live = observations.value
                when {
                    live.episodeId != focusEpisode.id || live.assetKey == null -> null
                    live.error != null || live.phase == AnimePlayerPhase.ERROR -> AnimeBoundSourceMark.ISSUE
                    live.phase == AnimePlayerPhase.OPENING -> AnimeBoundSourceMark.LOADING
                    live.phase != AnimePlayerPhase.READY || live.playbackSuppressed || live.hasVideoTracks == false -> null
                    live.isBuffering || live.firstFrameRendered == false -> AnimeBoundSourceMark.LOADING
                    !controller.isPlayingVideoFromSource(focusEpisode.subjectId, focusEpisode.id, activeLine.sourceId) -> null
                    live.firstFrameRendered == true -> AnimeBoundSourceMark.CURRENT
                    else -> AnimeBoundSourceMark.READY
                }
            }
        }
        signal
    } else null
    val linesBySource = remember(rankedLines, episodeLines) {
        (rankedLines + episodeLines).distinctBy(controller::optionKey).groupBy { it.sourceId }
    }
    val matchedSources = linesBySource.keys
    val rankedSources = remember(rankedLines) { rankedLines.mapTo(mutableSetOf()) { it.sourceId } }
    var showOtherProviders by remember(subjectId, focusId) { mutableStateOf(false) }
    val pinnedSources = listOfNotNull(activeLine?.sourceId?.takeUnless { recovering },
        openingSourceId, fixedSourceId, recommendedLine?.sourceId).distinct()
    // Keep the remaining providers in catalogue order as individual line measurements arrive.
    val orderedBindings = remember(bindings, focusId, pinnedSources, rankedSources, matchedSources, state.preferredSourceId) {
        if (focusId == null) bindings.sortedBy { it.catalog.sourceId != state.preferredSourceId }
        else bindings.sortedBy { binding ->
            val id = binding.catalog.sourceId
            val priority = pinnedSources.indexOf(id)
            when {
                priority >= 0 -> priority
                id in rankedSources -> pinnedSources.size
                id in matchedSources -> pinnedSources.size + 1
                else -> pinnedSources.size + 2
            }
        }
    }
    val matchesBySource = remember(state.episodeOptions, linkedKeys, focusEpisode == null) {
        if (linkedKeys.isEmpty() || focusEpisode != null) emptyMap() else state.episodeOptions.values.flatMap { lines ->
            lines.filter { it.confirmed && it.catalog.referenceKey() in linkedKeys }.map { it.sourceId }.distinct()
        }.groupingBy { it }.eachCount()
    }
    val workLineCounts = remember(state.episodeOptions, linkedKeys, focusEpisode == null) {
        if (linkedKeys.isEmpty() || focusEpisode != null) emptyMap() else
        state.episodeOptions.values.flatten().filter { it.confirmed && it.catalog.referenceKey() in linkedKeys }
            .map { Triple(it.sourceId, it.catalog.referenceKey(), it.episode.group) }
            .distinct().groupingBy { it.first }.eachCount()
    }
    val associationIssues = state.sourceAggregation.filter { (id, progress) ->
        id !in boundIds && id !in candidateSourceIds && progress.phase != AnimeAssociationPhase.LINKED
    }
    val automaticEpisode = if (presenting) focusEpisode ?: subjectId?.let(controller::continuationEpisode) else null
    val canAutoPlay = if (focusEpisode != null) rankedLines.isNotEmpty()
        else automaticEpisode?.let { controller.hasAutomaticPlaybackLine(it.id) } == true
    val attemptingAutomaticPlayback = state.playbackTarget?.let { target ->
        automaticEpisode != null && target.episode.subjectId == subjectId && target.episode.id == automaticEpisode.id &&
            target.manualOption == null && target.requestedSourceId == null && target.error == null && (state.autoMatching || state.resolving)
    } == true
    val associating = state.sourceAggregationRunning || state.episodeOptionsLoading
    val measurementBatch = state.sourceMeasurements?.takeIf {
        it.subjectId == subjectId && it.episodeId == focusEpisode?.id
    }
    // A refreshed catalogue can replace a provider's line token during a batch.
    // Use the current confirmed lines to associate a result with the visible row.
    val currentLineMeasurements = remember(episodeLines, measurementBatch) {
        episodeLines.mapNotNull { line ->
            measurementBatch?.sources?.get(line.sourceId)?.lineMeasurements?.entries
                ?.lastOrNull { controller.samePlaybackLine(it.key, line) }?.value?.let { line to it }
        }.toMap()
    }
    val measuring = measurementBatch?.running == true
    val motion = LocalMotionEnabled.current
    LaunchedEffect(visible, subjectId, detailVisit, manageExpanded) {
        if (visible && manageExpanded && subjectId != null && state.sourceResults.isEmpty() &&
            submittedTerm.isBlank() && isPickerCurrent())
            controller.searchSources()
    }
    fun ownsSearch() = visible && manageExpanded && tools == AnimeSourceTools.SEARCH && isPickerCurrent() &&
        controller.relatedSourceVisit == detailVisit && controller.state.value.sourceSearchTerm == submittedTerm
    fun ownsResult(result: AnimeSourceResult) = ownsSearch() && !searchInput.composing && query.trim() == submittedTerm &&
        controller.state.value.sourceResults.any { it == result }
    fun Modifier.sourceSearchTarget() = animeSearchResults(searchInput, visible) {
        searchScope.launch {
            if (!ownsSearch()) return@launch
            (if (editingSearch) draftScroll else searchScroll).scrollToItem(0)
            searchInput.field.requestSearchFocus { ownsSearch() }
        }
    }
    // A provider finishing another page should not reclassify all the other sites.
    val searchSections = if (!manageExpanded || !presenting) emptyList() else state.sourceResults.map { result ->
        key(result.providerId) {
            remember(subject, result, candidateKeys, linkedKeys) {
                val (matching, others) = result.items.distinctBy { it.referenceKey() }.filterNot { title ->
                    val id = title.referenceKey()
                    id in candidateKeys || id in linkedKeys
                }.partition { title -> subject?.let { autoPlayTitleCandidate(it, title) } == true }
                SourceSearchSection(result, matching, others)
            }
        }
    }
    LaunchedEffect(previewKey, requestedPreview?.referenceKey()) {
        if (previewKey != null && previewKey == requestedPreview?.referenceKey()) requestedPreview = null
    }
    LaunchedEffect(state.episodeOptions, focusEpisode?.id) {
        val draft = mapping ?: return@LaunchedEffect
        if (focusEpisode?.let { state.episodeOptions[it.id] }.orEmpty().any {
                it.catalog.referenceKey() == draft.catalogKey && it.episode == draft.episode && it.confirmed
            }) mapping = null
    }
    var cloudPage by remember(subjectId, focusEpisode?.id) { mutableStateOf<CloudNavigation?>(null) }
    val firstCloudPage = if (visible && openCloud && controller.cloud != null && cloudPage == null)
        remember(subjectId, focusEpisode?.id) { CloudNavigation() } else null
    if (firstCloudPage != null) SideEffect { cloudPage = firstCloudPage }
    fun goBack() {
        val page = cloudPage
        if (page != null) {
            if (!page.back()) {
                if (openCloud) onDismiss() else cloudPage = null
            }
        } else when {
            previewing -> closePreview()
            tools != null -> tools = null
            else -> onDismiss()
        }
    }
    fun backIfCurrent() {
        if (visible && isPickerCurrent()) goBack()
    }
    panelBack.Bind(visible, ::backIfCurrent)
    AnimeLinePanel(visible, overVideo, backdrop, onDismiss = ::goBack,
        onClosed = {
            val requested = pendingSourceWork
            val owner = presentedOwner
            cloudPage = null
            pendingSourceWork = null
            presentedOwner = null
            mapping = null
            rangeReview = null
            expandedSource = null
            sourceDetails = null
            tools = null
            showOtherProviders = false
            coverageExpanded = false
            searchDiagnosticsExpanded = false
            websiteError = null
            if (owner != null && owner == controller.state.value.detail?.subject?.id && detailVisit == controller.relatedSourceVisit) {
                controller.cancelEpisodeSourceMeasurements(clearProgress = true)
                closePreview()
                if (requested != null && controller.currentVideoCandidates(listOf(requested)).isNotEmpty()) {
                    onOpenSourceWork?.invoke(requested)
                }
            }
        }) {
            val window = LocalMangaWindow.current
            val phone = platformKind == PlatformKind.ANDROID && window.width < 650.dp
            // Only the controller's current ranked lines are confirmed and retry-free. Keep
            // active, fixed and expanded providers visible even if their status changes.
            val quickSources = if (focusId != null && rankedSources.isNotEmpty())
                rankedSources + pinnedSources + listOfNotNull(sourceDetails, expandedSource, activeLine?.sourceId) else emptySet()
            val eligibleBindings = if (quickSources.isEmpty()) orderedBindings
                else orderedBindings.filter { it.catalog.sourceId in quickSources }
            val otherCount = orderedBindings.size - eligibleBindings.size
            val page = cloudPage ?: firstCloudPage
            if (page != null && state.detail != null && controller.cloud != null) {
                val frame = when {
                    overVideo -> Modifier.height(window.height)
                    page.website != null || page.folder != null || page.transfer != null || page.accountSettings != null -> Modifier.height(window.panelHeight)
                    else -> Modifier.heightIn(max = minOf(540.dp, window.panelHeight))
                }
                Column(Modifier.fillMaxWidth().imePadding().then(frame)
                    .motionInputGate(visible).animeSourceBackKeys(::backIfCurrent)) {
                    CloudSourceBrowser(controller, state.detail, focusEpisode, controller.cloud, page, visible,
                        back = ::goBack, dismiss = onDismiss, direct = openCloud, isPickerCurrent = isPickerCurrent)
                }
                return@AnimeLinePanel
            }
            val keyboardInput = rememberKeyboardNavigation()
            val windowInfo = LocalWindowInfo.current
            var keyboardOrigin by remember(visible, subjectId, detailVisit, focusEpisode?.id, tools, submittedTerm) {
                mutableStateOf<AnimeSourceTitle?>(null)
            }
            val focus = remember { FocusRequester() }
            fun openPreview(title: AnimeSourceTitle) {
                if (!visible || !isPickerCurrent()) return
                if (!previewing) keyboardOrigin = title.takeIf { keyboardInput() }
                rangeReview = null
                requestedPreview = title
                controller.previewSource(title)
            }
            // The back button and the originating row never coexist. Restore only an exact
            // still-present title in this visit, never a new result occupying its old index.
            fun previewFocus(title: AnimeSourceTitle): Modifier =
                if (keyboardOrigin == title) Modifier.focusRequester(focus) else Modifier
            val origin = keyboardOrigin
            if (visible && origin != null && (previewing || requestedPreview == null)) LaunchedEffect(previewing, origin) {
                withFrameNanos {}
                val live = controller.state.value
                if (!previewing && (live.previewLoading || live.previewCatalog != null)) return@LaunchedEffect
                if (keyboardOrigin == origin && isPickerCurrent() && windowInfo.isWindowFocused && keyboardInput()) {
                    runCatching { focus.requestFocus() }
                }
                if (!previewing && keyboardOrigin == origin) keyboardOrigin = null
            }
            Column(Modifier.fillMaxWidth().then(if (overVideo) Modifier.height(window.height)
                else Modifier.heightIn(max = window.panelHeight)).animeSourceBackKeys(::backIfCurrent)) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val backLabel = when {
                        previewing && manageExpanded -> "返回查找结果"
                        previewing && tools == AnimeSourceTools.CANDIDATES -> "返回候选片源"
                        previewing || tools != null -> "返回来源"
                        else -> null
                    }
                    if (backLabel != null) MotionIconButton(onClick = ::backIfCurrent, enabled = visible,
                        modifier = Modifier.size(44.dp).then(if (previewing && origin != null)
                            Modifier.focusRequester(focus) else Modifier), tooltip = backLabel) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, backLabel, Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = if (backLabel != null) 2.dp else 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(when {
                            previewLinked || openAsNative || state.previewLoading || failedPreview != null -> "来源目录"
                            previewing -> "确认作品关联"
                            manageExpanded -> "查找片源"
                            aggregationExpanded -> "核对详情"
                            tools == AnimeSourceTools.CANDIDATES -> "候选片源"
                            focusEpisode != null && phone && overVideo -> "切换片源"
                            focusEpisode != null -> "播放来源"
                            else -> "作品来源"
                        }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val context = if (previewing) subject?.title else if (overVideo) focusEpisode?.let(::animeEpisodeLabel) else listOfNotNull(
                            focusEpisode?.let(::animeEpisodeLabel), subject?.title).joinToString(" · ")
                        if (!context.isNullOrBlank()) Text(context, style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // The extra back action must leave room for the page name on short, large-type screens.
                    // The overview retains its original actions.
                    val compactTool = tools != null && window.width < 202.dp + 112.dp * window.fontScale
                    if (!previewing && subjectId != null && !(compactTool && aggregationExpanded)) MotionIconButton(
                        onClick = { controller.retrySourceAggregation(); controller.refreshDrives() }, enabled = visible,
                        modifier = Modifier.size(44.dp), tooltip = "刷新来源",
                    ) { Icon(Icons.Outlined.Refresh, "刷新来源", Modifier.size(20.dp)) }
                    if (!previewing && subjectId != null && (!compactTool || aggregationExpanded) &&
                        (focusEpisode == null || episodeLines.isNotEmpty() || aggregationExpanded)) {
                        val probeLabel = if (focusEpisode != null) "探测本集各来源的画质和速度" else "探测各来源的一集，不开始播放"
                        if (measuring && measurementBatch?.manual == true) Box(Modifier.size(44.dp).semantics { contentDescription = "正在探测来源画质与媒体网络" },
                            contentAlignment = Alignment.Center) { MotionBusyIndicator(Modifier.size(17.dp), strokeWidth = 1.5.dp) }
                        else MotionIconButton(onClick = {
                            controller.verifyEpisodeSources(focusEpisode?.id, retryFailed = true)
                            if (focusEpisode != null) controller.measureEpisodeSources(focusEpisode.id, force = true)
                            else controller.measureWorkSources(force = true)
                        },
                            enabled = visible,
                            modifier = Modifier.size(44.dp), tooltip = probeLabel) {
                            Icon(Icons.Outlined.Speed, probeLabel, Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    MotionIconButton(onClick = onDismiss, modifier = Modifier.size(44.dp), tooltip = "关闭来源面板") {
                        Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                    }
                }
                if (previewing) {
                    AnimeScrollableList(Modifier.weight(1f, fill = false), state = previewScroll, contentPadding = PaddingValues(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (state.previewLoading && preview == null) item {
                            AnimeMessage("正在读取来源目录")
                        }
                        if (preview != null) {
                            val previewDetail = state.detail
                            val identityIssue = if (previewDetail == null) "当前作品资料尚未取得。"
                                else animeCatalogIdentityIssue(previewDetail, preview)
                            val routeCount = preview.episodes.map { it.group }.distinct().size
                            val multiEpisodeWork = subject?.format == AnimeDiscoveryFormat.SERIES ||
                                subject?.format != AnimeDiscoveryFormat.MOVIE &&
                                maxOf(subject?.episodeCount ?: 0,
                                    previewDetail?.episodes?.count { it.kind == AnimeEpisodeKind.MAIN } ?: 0) > 1
                            val unnumberedSeries = multiEpisodeWork && preview.episodes.isNotEmpty() &&
                                preview.episodes.all { it.number == null }
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        val nativeSource = subject?.externalIds?.get("native-source")
                                        AnimeQuietLabel(when {
                                            nativeSource != null -> "当前作品 · ${animeSourceName(nativeSource, state)}"
                                            subject?.id?.startsWith("bangumi:") == true -> "作品资料 · Bangumi"
                                            else -> "当前作品"
                                        })
                                        Text(subject?.title.orEmpty(), style = MaterialTheme.typography.titleSmall)
                                        AnimeQuietLabel(subject?.let(::animeSubjectSummary).orEmpty())
                                    }
                                    Icon(Icons.Outlined.Link, null, Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        AnimeQuietLabel(state.sourceResults.firstOrNull {
                                            it.providerId == preview.title.sourceId }?.name ?: animeSourceName(preview.title.sourceId, state))
                                        Text(preview.title.title, style = MaterialTheme.typography.titleSmall)
                                        AnimeQuietLabel(listOfNotNull(preview.title.year?.toString(),
                                            preview.title.episodeCount?.let { it.toString() + " 集" }).joinToString(" · "))
                                    }
                                }
                            }
                            if (!preview.notice.isNullOrBlank() && state.sourceError == null) item(key = "preview-partial") {
                                AnimeCatalogNotice(preview, retryEnabled = !state.previewLoading,
                                    onRetry = { controller.previewSource(preview.title) })
                            }
                            if (previousBinding != null && !openAsNative) item {
                                AnimeSectionTitle("这将替换原来的来源关联", previousBinding.catalog.title)
                                Text("替换后重新核对线路与集数映射；观看记录会保留，关联改动可以撤销。",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (!openAsNative && (!previewLinked || unnumberedSeries)) item {
                                val explanation = listOfNotNull(
                                    (identityIssue ?: "作品身份已核对，可对应的集数与线路会自动整理。").takeIf { !previewLinked },
                                    "来源目录未标注集号，暂时无法对应到本番的具体集。".takeIf { unnumberedSeries },
                                ).joinToString(" ")
                                Text(explanation,
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            item { AnimeSectionTitle("来源目录", "$routeCount 条线路 · ${preview.episodes.size} 条播放记录") }
                            items(preview.episodes.take(if (allPreviewEpisodes) Int.MAX_VALUE else 10),
                                key = { it.group + "|" + it.id }) { episode ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(episode.title, style = MaterialTheme.typography.bodyMedium)
                                    AnimeQuietLabel(animeSourceEpisodeSummary(episode))
                                }
                            }
                            if (preview.episodes.size > 10) item {
                                MotionTextButton(onClick = { allPreviewEpisodes = !allPreviewEpisodes }) {
                                    Text(if (allPreviewEpisodes) "收起目录" else "查看全部 " + preview.episodes.size + " 条播放记录")
                                }
                            }
                        }
                        if (state.sourceError != null) item {
                            if (preview == null) {
                                AnimeMessage("来源目录未取得", state.sourceError, icon = Icons.Outlined.ErrorOutline)
                                if (failedPreview != null) MotionTextButton(onClick = { openPreview(failedPreview) }) {
                                    Text("重试此来源目录")
                                }
                            } else AnimeDiscoveryInlineStatus("目录更新未完成，仍显示上次目录",
                                retry = { controller.previewSource(preview.title) })
                        }
                    }
                    if (preview != null && openAsNative && onOpenSourceWork != null) {
                        MotionButton(onClick = {
                            pendingSourceWork = preview.title
                            onDismiss()
                        }, enabled = visible && !state.previewLoading,
                            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 48.dp)) { Text("打开此来源的目录") }
                    } else if (preview != null && !openAsNative && !previewLinked) {
                        MotionButton(onClick = controller::bindPreviewSource, enabled = !state.previewLoading,
                            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 48.dp)) {
                            Text(if (previousBinding != null) "确认替换来源关联" else "确认关联此作品")
                        }
                    }
                } else {
                    val canInspect = focusEpisode != null || associationIssues.isNotEmpty() ||
                        state.sourceAggregationTotal > 0 || state.sourceError != null || state.detailFirstConfirmedLineMs != null
                    val entries: LazyListScope.() -> Unit = sourceItems@{
                        val overview = tools == null
                        if (overview && state.sourceAggregationRunning && state.sourceAggregationTotal > 0) item(key = "source-progress") {
                            val checked = state.sourceAggregationCompleted
                            val total = state.sourceAggregationTotal
                            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("核对来源 $checked/$total", style = MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                AnimeProgressTrack(checked.toFloat() / total, Modifier.weight(1f))
                            }
                        }
                        if (overview && fixedSourceLabel != null) item(key = "fixed-playback-source") {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                AnimeQuietLabel(fixedSourceLabel, Modifier.weight(1f))
                                MotionTextButton(onClick = { useAutomaticSource() },
                                    enabled = visible, modifier = Modifier.heightIn(min = 44.dp)) {
                                    Text("恢复自动选源")
                                }
                            }
                        }
                        if (overview && focusEpisode != null) {
                            item(key = "episode-auto") {
                                val availability = if (canAutoPlay) AnimeEpisodeAvailability.MATCHED
                                    else controller.episodeAvailability(focusEpisode.id, state)
                                val retry = (recovering && (activeLine != null || playbackTarget != null)) ||
                                    availability == AnimeEpisodeAvailability.RECENTLY_FAILED
                                fun currentSourceIsRecommended(): Boolean {
                                    val sourceId = recommendedLine?.sourceId ?: return false
                                    return overVideo && !recovering && !state.resolving && playbackTarget == null &&
                                        activeLine?.sourceId == sourceId &&
                                        controller.isPlayingVideoFromSource(focusEpisode.subjectId, focusEpisode.id, sourceId)
                                }
                                val currentRecommended = currentSourceIsRecommended()
                                val status = when {
                                    availability == AnimeEpisodeAvailability.UPCOMING -> "本集尚未放送"
                                    attemptingAutomaticPlayback && canAutoPlay -> "正在打开本集"
                                    attemptingAutomaticPlayback -> "找到本集后自动播放"
                                    retry && canAutoPlay -> "尝试同一集的其他来源"
                                    retry -> "重新查找本集可用来源"
                                    currentRecommended -> "当前来源 · ${activeLine?.sourceName.orEmpty()}"
                                    recommendedLine != null -> "优先尝试 ${recommendedLine.sourceName}"
                                    availability == AnimeEpisodeAvailability.CHECKING -> "正在核对哪些来源有本集"
                                    else -> "查找有本集的来源"
                                }
                                AnimeAutomaticSourceChoice(
                                    title = if (retry) "自动重试播放" else "自动选择来源",
                                    detail = status,
                                    icon = if (retry) Icons.Outlined.Refresh else Icons.Outlined.AutoAwesome,
                                    busy = attemptingAutomaticPlayback,
                                    enabled = !attemptingAutomaticPlayback && availability != AnimeEpisodeAvailability.UPCOMING,
                                    onClick = {
                                        if (isPickerCurrent()) onAutomaticPlay(focusEpisode,
                                            if (currentSourceIsRecommended()) activeLine?.sourceId else null)
                                    },
                                )
                            }
                        }
                        if (overview && visible && controller.cloud != null) state.detail?.let { detail ->
                            item(key = "cloud-" + detail.subject.id) {
                                CloudSourceSection(controller, detail, focusEpisode, onDismiss) { cloudPage = CloudNavigation() }
                            }
                        }
                        if (overview && focusEpisode == null && bindings.isNotEmpty()) item(key = "source-availability") {
                            val sourceCount = matchesBySource.size
                            val lineCount = workLineCounts.values.sum()
                            AnimeQuietLabel(when {
                                sourceCount > 0 -> "已对应 $sourceCount 个来源 · $lineCount 条线路"
                                else -> "已关联 ${bindings.size} 个来源 · 选集待对应"
                            }, Modifier.padding(start = 8.dp, bottom = 2.dp))
                        }
                        if ((overview || aggregationExpanded) && measurementBatch != null && measurementBatch.sources.isNotEmpty() &&
                            (measurementBatch.manual || aggregationExpanded)) item(key = "probe-coverage") {
                            val progress = measurementBatch.sources.values
                            val counts = progress.groupingBy { it.phase }.eachCount()
                            val hasLineBatch = progress.any { it.lineMeasurements.isNotEmpty() }
                            val lineResults = currentLineMeasurements.values
                            val lineCounts = lineResults.groupingBy { it.phase }.eachCount()
                            val scope = if (focusEpisode == null) "媒体探测 · 各源采样一集" else "本集媒体探测"
                            val testedLines = currentLineMeasurements.filterValues { it.phase.evidencePriority > 0 }
                            val testedSources = if (hasLineBatch) testedLines.keys.map { it.sourceId }.distinct().size
                                else progress.count { it.phase.evidencePriority > 0 }
                            val summary = when {
                                !hasLineBatch -> "$scope · 已测 $testedSources 个来源"
                                lineResults.isEmpty() -> "$scope · 线路已更新，可重新探测"
                                else -> "$scope · 已测 $testedSources 个来源 · ${testedLines.size}/${lineResults.size} 条线路"
                            }
                            val status = when {
                                measuring -> " · 探测中"
                                state.sourceAggregationRunning && focusEpisode != null -> " · 正在找片源"
                                else -> ""
                            }
                            AnimeQuietLabel(summary + status,
                                Modifier.padding(start = 8.dp, bottom = 2.dp))
                            val outcomes = listOf(
                                AnimeSourceMeasurementPhase.COMPLETE to if (measurementBatch.manual) "样本可读" else "已有媒体证据",
                                AnimeSourceMeasurementPhase.MANIFEST_ONLY to "仅清单",
                                AnimeSourceMeasurementPhase.ADDRESS_ONLY to "仅取址",
                                AnimeSourceMeasurementPhase.FAILED to "失败",
                                AnimeSourceMeasurementPhase.WAITING_CATALOG to "待目录",
                                AnimeSourceMeasurementPhase.NO_EPISODE to "尚无对应集",
                                AnimeSourceMeasurementPhase.UNAVAILABLE to "待重试",
                                AnimeSourceMeasurementPhase.CANCELLED to "已停止",
                            ).mapNotNull { (phase, label) ->
                                val perSource = !hasLineBatch || phase == AnimeSourceMeasurementPhase.WAITING_CATALOG ||
                                    phase == AnimeSourceMeasurementPhase.NO_EPISODE
                                val count = if (perSource) counts[phase] else lineCounts[phase]
                                count?.let { "$label $it" + if (perSource) " 源" else " 条" }
                            }
                            if (outcomes.isNotEmpty()) AnimeQuietLabel(outcomes.joinToString(" · "),
                                Modifier.padding(start = 8.dp, bottom = 2.dp))
                        }
                        if (overview && focusEpisode == null && automaticEpisode != null) item(key = "automatic-play") {
                            val availability = if (canAutoPlay) AnimeEpisodeAvailability.MATCHED
                                else controller.episodeAvailability(automaticEpisode.id, state)
                            when {
                                availability == AnimeEpisodeAvailability.UPCOMING -> AnimeQuietLabel("本集尚未放送", Modifier.padding(8.dp))
                                else -> MotionTextButton(
                                    onClick = { if (isPickerCurrent()) onAutomaticPlay(automaticEpisode, null) },
                                    enabled = !attemptingAutomaticPlayback, modifier = Modifier.heightIn(min = 44.dp)) {
                                    if (attemptingAutomaticPlayback) MotionBusyIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp)
                                    else Icon(if (availability == AnimeEpisodeAvailability.RECENTLY_FAILED)
                                        Icons.Outlined.Refresh else Icons.Outlined.PlayArrow, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    val action = when {
                                        attemptingAutomaticPlayback && canAutoPlay -> "正在开播"
                                        attemptingAutomaticPlayback -> "正在查找线路"
                                        availability == AnimeEpisodeAvailability.RECENTLY_FAILED -> "重试播放"
                                        canAutoPlay -> "自动选源播放"
                                        else -> "找源并播放"
                                    }
                                    Text("$action · ${animeEpisodeLabel(automaticEpisode)}",
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        } else if (overview && focusEpisode == null && bindings.isEmpty()) item(key = "no-bindings") {
                            AnimeQuietLabel(if (state.sourceAggregationRunning) "正在核对片源" else "暂无已关联的片源",
                                Modifier.padding(8.dp))
                        }
                        if (overview && focusId != null && bindings.isNotEmpty()) item(key = "source-matches") {
                            val message = when {
                                rankedSources.isNotEmpty() -> "本集可选 ${rankedSources.size} 个在线片源 · ${rankedLines.size} 条线路"
                                associating -> "正在核对本集片源"
                                matchedSources.isNotEmpty() -> "本集暂无可自动播放的线路"
                                else -> "还没匹配到在线片源，可展开目录手动选择"
                            }
                            AnimeQuietLabel(message, Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                        }
                        val shownBindings = if (showOtherProviders) orderedBindings else eligibleBindings
                        items(if (overview) shownBindings else emptyList(), key = { "bound:" + it.catalog.sourceId }) { binding ->
                            val title = binding.catalog
                            val sourceId = title.sourceId
                            val name = animeSourceName(sourceId, state)
                            val catalog = catalogs[title.referenceKey()]
                            val selectedGroup = binding.selectedGroup
                            val expanded = sourceDetails == sourceId
                            val lines = linesBySource[sourceId].orEmpty()
                            val sourceGroups = remember(catalog, expanded) {
                                if (expanded) catalog?.episodes.orEmpty().groupBy { it.group } else emptyMap()
                            }
                            val catalogScope = if (expanded && focusEpisode != null && lines.isEmpty() && !state.episodeOptionsLoading) {
                                remember(sourceGroups, catalog, selectedGroup, focusEpisode.kind) {
                                    val entries = selectedGroup?.let(sourceGroups::get) ?: sourceGroups.values.singleOrNull()
                                        ?: catalog?.takeIf { it.sameWorkRoutes }?.episodes
                                    if (entries != null) sourceEpisodeCoverage(entries, focusEpisode.kind)
                                    else "${sourceGroups.size} 个目录分组"
                                }
                            } else ""
                            val lineFailures = focusEpisode?.let { episode ->
                                lines.associateWith { controller.recentPlaybackLineFailure(episode.id, it, state) }
                            }.orEmpty()
                            val attemptable = focusEpisode?.let { episode ->
                                lines.filter { controller.canAttemptPlaybackLine(episode.id, it, state) }.toSet()
                            }.orEmpty()
                            val available = lines.filter { it in attemptable && lineFailures[it] == null }
                            val current = activeLine?.takeIf { it in lines }
                            val manual = manualLine?.takeIf { it in lines }
                            val recommendation = recommendedLine?.takeIf { it in attemptable }
                            val error = state.sourceCatalogErrors[sourceId]
                            val association = state.sourceAggregation[sourceId]
                            val extension = state.sourceExtensions.firstOrNull { it.id == sourceId }
                            val sourceDisabled = extension != null && (!extension.installed || !extension.enabled)
                            val opening = openingSourceId == sourceId && !sourceDisabled
                            val currentMark = output.takeIf { current != null && !sourceDisabled }
                            val showCurrent = currentMark == AnimeBoundSourceMark.CURRENT || currentMark == AnimeBoundSourceMark.READY
                            val line = manual?.takeIf { opening && it in attemptable } ?: current?.takeIf { showCurrent }
                                ?: available.firstOrNull() ?: lines.firstOrNull { it in attemptable }
                            val reading = association?.phase?.checking == true
                            val issue = sourceDisabled || (error != null && available.isEmpty()) ||
                                (lines.isNotEmpty() && available.isEmpty())
                            val stateLabel = when {
                                extension != null && !extension.installed -> "来源已移除"
                                sourceDisabled -> "来源已停用"
                                opening -> "正在打开此来源"
                                currentMark == AnimeBoundSourceMark.LOADING -> "正在准备本集"
                                currentMark == AnimeBoundSourceMark.CURRENT -> "当前来源 · 画面已显示"
                                currentMark == AnimeBoundSourceMark.READY -> "当前来源 · 播放器就绪"
                                currentMark == AnimeBoundSourceMark.ISSUE -> "本集播放未完成 · 可重试"
                                lines.isNotEmpty() && attemptable.isEmpty() -> "本集暂不可播"
                                lines.isNotEmpty() && available.isEmpty() -> "最近播放失败 · 可重试"
                                current != null && recovering -> "上次使用"
                                lines.size > 1 -> "本集 ${lines.size} 条线路 · 自动选线"
                                lines.size == 1 -> "已对应本集"
                                association?.superseded == true -> "来源设置已变更"
                                error != null -> if (catalog == null) "目录读取失败" else "目录更新失败"
                                association?.phase == AnimeAssociationPhase.QUEUED && catalog == null -> "等待目录"
                                reading && catalog == null -> "正在读取目录"
                                association?.phase == AnimeAssociationPhase.UNAVAILABLE && catalog == null -> "来源暂未响应 · 可刷新"
                                catalog == null -> "目录尚未读取"
                                focusEpisode != null && (reading || state.episodeOptionsLoading) -> "正在核对本集"
                                focusEpisode != null && !catalog.notice.isNullOrBlank() -> "目录未读全 · 本集待对应"
                                focusEpisode != null && catalog.episodes.isEmpty() -> "来源目录暂无集数"
                                focusEpisode != null && catalogScope.isNotEmpty() -> "$catalogScope · 可直接选集"
                                focusEpisode != null -> "可从来源目录选集"
                                (matchesBySource[sourceId] ?: 0) > 0 ->
                                    "已对应 ${matchesBySource.getValue(sourceId)} 集 · ${workLineCounts[sourceId] ?: 0} 条线路"
                                else -> "作品已关联 · 选集待对应"
                            }
                            val mark = when {
                                opening -> AnimeBoundSourceMark.LOADING
                                currentMark != null -> currentMark
                                issue -> AnimeBoundSourceMark.ISSUE
                                recommendation != null -> AnimeBoundSourceMark.AUTOMATIC
                                reading && line == null -> AnimeBoundSourceMark.LOADING
                                else -> null
                            }
                            val sample = workSamples[sourceId]
                            val measurementProgress = measurementBatch?.sources?.get(sourceId)
                            val hasMappings = if (focusEpisode == null) (matchesBySource[sourceId] ?: 0) > 0 else lines.isNotEmpty()
                            val displayedMeasurement = measurementProgress?.takeUnless { hasMappings &&
                                it.phase in setOf(AnimeSourceMeasurementPhase.WAITING_CATALOG, AnimeSourceMeasurementPhase.NO_EPISODE) }
                            val sampleEpisode = sample?.let { animeEpisodeLabel(it.episode) }
                            val measurements = if (focusEpisode == null) sample?.measurements
                                else line?.let { controller.playbackMeasurements(focusEpisode.id, it) }
                            val rowProgress = if (focusEpisode == null) displayedMeasurement?.let { AnimeSourceLineMeasurement(it.phase, it.reason) }
                                else line?.let(currentLineMeasurements::get)
                            val routeLabel = when (state.sourceRoutes[sourceId]) {
                                DownloadRouteMode.DIRECT -> "直连"
                                DownloadRouteMode.PROXY -> "代理"
                                DownloadRouteMode.SYSTEM -> "跟随系统"
                                else -> null
                            }
                            val canSelectSource = focusEpisode != null && attemptable.isNotEmpty() && !sourceDisabled
                            Column {
                                AnimeBoundSourceRow(sourceId, name, stateLabel, mark, expanded,
                                    selectLabel = if (available.isEmpty()) "重试${name}的本集播放" else "使用${name}播放本集",
                                    onExpand = {
                                        sourceDetails = if (expanded) null else sourceId
                                        expandedSource = null
                                        mapping = null
                                        rangeReview = null
                                        episodeQuery = ""
                                    }, onSelect = if (focusEpisode != null && canSelectSource && !opening) ({
                                        onPlaySource(focusEpisode.id, sourceId)
                                    }) else null,
                                    metrics = {
                                        if (measurements != null || rowProgress != null)
                                            AnimeSourceMetricsStrip(measurements, episodeLabel = sampleEpisode, progress = rowProgress)
                                    })
                                AnimatedVisibility(expanded,
                                    enter = expandVertically(tween(if (motion) MangaMotion.Content else 0)) +
                                        fadeIn(tween(if (motion) MangaMotion.Quick else 0)),
                                    exit = shrinkVertically(tween(if (motion) MangaMotion.Content else 0)) +
                                        fadeOut(tween(if (motion) MangaMotion.Quick else 0))) {
                                    Column(Modifier.fillMaxWidth().motionInputGate(expanded)
                                        .padding(start = 12.dp, end = 4.dp, bottom = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                val alternateName = title.title.takeIf { it.isNotBlank() && it != subject?.title }
                                                Text(alternateName ?: "来源设置", style = MaterialTheme.typography.labelLarge,
                                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                if (focusEpisode == null) matchesBySource[sourceId]?.let { AnimeQuietLabel("已对应 $it 集") }
                                            }
                                            AnimeSourceMenu(sourceId, binding.subjectId, detailVisit, state, controller,
                                                backdrop, onWebsite = { openWebsite(sourceId) })
                                        }
                                        if (focusEpisode == null) {
                                            sample?.option?.episode?.let { sampledLine ->
                                                val description = listOfNotNull(sampledLine.group.takeIf(String::isNotBlank)?.let(::animeSourceGroupLabel),
                                                    sampledLine.edition.takeIf(String::isNotBlank)).distinct().joinToString(" · ")
                                                if (description.isNotBlank()) AnimeQuietLabel(description)
                                            }
                                            if (sample?.measurements != null) {
                                                AnimeSourceMetricsDetails(sample.measurements, episodeLabel = sampleEpisode,
                                                    routeLabel = routeLabel,
                                                    progress = displayedMeasurement?.let { AnimeSourceLineMeasurement(it.phase, it.reason) })
                                            } else if (displayedMeasurement?.phase?.checking == true) {
                                                AnimeQuietLabel("正在读取媒体数据")
                                            } else displayedMeasurement?.takeUnless {
                                                it.phase in setOf(AnimeSourceMeasurementPhase.WAITING_CATALOG, AnimeSourceMeasurementPhase.NO_EPISODE)
                                            }?.reason?.let { AnimeQuietLabel("媒体探测：$it") }
                                        }
                                        if (focusEpisode != null) displayedMeasurement?.reason
                                            ?.takeUnless { lines.size == 1 && it == measurements?.mediaFailure }
                                            ?.let { AnimeQuietLabel(it) }
                                        if (sourceDisabled) AnimeQuietLabel("启用此来源后可读取目录。")
                                        if (error != null) AnimeQuietLabel(error)
                                        if (error == null && catalog?.notice.isNullOrBlank() &&
                                            (if (focusEpisode == null) (matchesBySource[sourceId] ?: 0) == 0 else lines.isEmpty()))
                                            association?.message?.let { AnimeQuietLabel(it) }
                                        if (!sourceDisabled && (error != null || catalog == null)) {
                                            MotionTextButton(onClick = { controller.refreshSource(sourceId) },
                                                modifier = Modifier.heightIn(min = 44.dp)) {
                                                Text(if (error == null) "读取目录" else "重试目录")
                                            }
                                        }
                                        if (catalog != null && error == null) AnimeCatalogNotice(catalog,
                                            retryEnabled = !sourceDisabled, onRetry = { controller.refreshSource(sourceId) })
                                        if (focusEpisode != null) {
                                            lines.forEachIndexed { index, option ->
                                                val failure = lineFailures[option]
                                                val canPlay = !sourceDisabled && option in attemptable
                                                val showDetails = lineDetails?.let { controller.samePlaybackLine(option, it) } == true
                                                val lineName = option.episode.group.takeIf { lines.size > 1 && it.isNotBlank() }
                                                    ?.let(::animeSourceGroupLabel)
                                                val summary = listOfNotNull(option.episode.edition.takeIf(String::isNotBlank),
                                                    if (option == manual && recovering && option != current) "上次手动指定" else null,
                                                    if (option == current && recovering) "上次使用" else null,
                                                    if (failure != null && canPlay) "近期失败" else null,
                                                    if (!canPlay) "暂不可用" else null).distinct().joinToString(" · ")
                                                val optionName = lineName ?: option.episode.title.ifBlank { "线路 ${index + 1}" }
                                                val optionMeasurements = controller.playbackMeasurements(focusEpisode.id, option)
                                                val lineProgress = currentLineMeasurements[option]
                                                val action = if (failure == null) "播放${optionName}" else "重试${optionName}"
                                                AnimeSourceProviderRow(sourceId, optionName, summary,
                                                    onClickLabel = if (showDetails) "收起线路数据" else "查看线路数据",
                                                    detailsExpanded = showDetails,
                                                    onClick = { lineDetails = if (showDetails) null else option },
                                                    supporting = if (!showDetails && (optionMeasurements != null || lineProgress != null)) ({
                                                        AnimeSourceMetricsStrip(optionMeasurements, progress = lineProgress)
                                                    }) else null,
                                                    trailing = if (canPlay) ({
                                                        MotionIconButton(onClick = { onPlay(focusEpisode.id, option) },
                                                            modifier = Modifier.size(44.dp), tooltip = action) {
                                                            Icon(if (failure == null) Icons.Outlined.PlayArrow else Icons.Outlined.Refresh,
                                                                action, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        }
                                                    }) else null, showMark = false,
                                                    signal = when {
                                                        opening && option == manual -> AnimeBoundSourceMark.LOADING
                                                        option == current && currentMark != null -> currentMark
                                                        option == recommendation && !showCurrent -> AnimeBoundSourceMark.AUTOMATIC
                                                        else -> null
                                                    })
                                                if (showDetails) {
                                                    AnimeSourceMetricsDetails(optionMeasurements, modifier = Modifier.padding(start = 8.dp),
                                                        routeLabel = routeLabel, progress = lineProgress)
                                                    if (failure != null && failure != optionMeasurements?.mediaFailure)
                                                        AnimeQuietLabel(failure, Modifier.padding(start = 8.dp))
                                                    if (!sourceDisabled && (optionMeasurements?.mediaVerified != true ||
                                                            optionMeasurements.mediaFailure != null))
                                                        MotionTextButton(onClick = {
                                                            controller.measureEpisodeSources(focusEpisode.id, force = true, onlyLine = option)
                                                        }, enabled = !measuring && !state.resolving,
                                                            modifier = Modifier.heightIn(min = 44.dp)) {
                                                            Text(if (optionMeasurements?.mediaObservedAt == null) "探测此线路" else "重新探测此线路")
                                                        }
                                                }
                                            }
                                        }
                                        if (sourceGroups.isNotEmpty() && (selectedGroup == null || sourceGroups.size > 1)) {
                                            val groupLabel = selectedGroup?.let(::animeSourceGroupLabel)
                                            AnimeSourceDisclosure(groupDetails, groupLabel?.let { "默认分组 · $it" } ?: "选择来源分组 · ${sourceGroups.size}") {
                                                groupDetails = !groupDetails
                                            }
                                            if (groupDetails) sourceGroups.forEach { (group, episodes) ->
                                                AnimeSourceProviderRow(sourceId, animeSourceGroupLabel(group),
                                                    remember(episodes) { sourceEpisodeCoverage(episodes) } + if (selectedGroup == group) " · 当前分组" else "",
                                                    onClickLabel = "设为默认分组", enabled = !sourceDisabled, onClick = {
                                                        expandedSource = null
                                                        mapping = null
                                                        rangeReview = null
                                                        controller.selectSourceGroup(sourceId, group)
                                                    }, showMark = false)
                                            }
                                        }
                                        if (focusEpisode != null && sourceGroups.isNotEmpty() && !sourceDisabled) {
                                            MotionTextButton(onClick = {
                                                expandedSource = if (expandedSource == sourceId) null else sourceId
                                                mapping = null
                                                rangeReview = null
                                                episodeQuery = ""
                                            }, modifier = Modifier.heightIn(min = 44.dp)) {
                                                Text(if (expandedSource == sourceId) "收起集数映射" else
                                                    if (lines.isEmpty()) "从来源选集" else "调整本集对应")
                                            }
                                            if (expandedSource == sourceId) {
                                                val offeredRange = if (visible && !overVideo && lines.isEmpty() && catalog != null) {
                                                    val entryRevision = state.library.firstOrNull { it.subject.id == subjectId }?.revision
                                                    remember(binding, catalog, state.detail, state.sourceCatalogs, state.sourceAggregation,
                                                        state.sourceRoutes, state.sourceCatalogErrors, entryRevision, state.resolving, state.playbackTarget) {
                                                        state.detail?.let { controller.reviewEpisodeRange(it, binding, catalog) }
                                                    }
                                                } else null
                                                val selectedRange = rangeReview?.takeIf { it.binding.catalog.sourceId == sourceId }
                                                if (selectedRange == null && offeredRange != null) {
                                                    MotionTextButton(onClick = {
                                                        mapping = null
                                                        rangeReview = state.detail?.let {
                                                            controller.reviewEpisodeRange(it, binding, offeredRange.catalog)
                                                        }
                                                    },
                                                        modifier = Modifier.heightIn(min = 44.dp)) { Text("核对当前可见区间") }
                                                } else if (selectedRange != null && selectedRange != offeredRange) {
                                                    AnimeQuietLabel("原集数或线路已变化，未应用任何对应。")
                                                    MotionTextButton(onClick = { rangeReview = null }) { Text("返回核对") }
                                                } else if (selectedRange != null) {
                                                    val count = selectedRange.mappings.size
                                                    AnimeSectionTitle("核对当前可见区间", "$name · ${animeSourceGroupLabel(selectedRange.binding.selectedGroup.orEmpty())}")
                                                    AnimeQuietLabel("来源作品：${selectedRange.catalog.title.title}")
                                                    AnimeQuietLabel(episodeRangeLabel(1, selectedRange.first))
                                                    AnimeQuietLabel(episodeRangeLabel(count, selectedRange.last))
                                                    AnimeQuietLabel("两边各有 $count 个连续、不重复的正片编号。只保存这条线路组，不开始播放。")
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        MotionTextButton(onClick = { rangeReview = null },
                                                            modifier = Modifier.heightIn(min = 44.dp)) { Text("取消") }
                                                        MotionButton(onClick = {
                                                            rangeReview = null
                                                            controller.applyEpisodeRange(selectedRange)
                                                        }, modifier = Modifier.heightIn(min = 48.dp)) { Text("应用 $count 集对应") }
                                                    }
                                                }
                                                val episodeInput = remember(title.referenceKey()) { AnimeSearchInput(episodeQuery) }
                                                AnimeSearchField(episodeQuery, { episodeQuery = it }, "筛选来源集名或编号",
                                                    input = episodeInput)
                                                val sourceEpisodes = selectedGroup?.let(sourceGroups::get) ?: sourceGroups.values.flatten()
                                                val matchingEpisodes = sourceEpisodes.filter { episode ->
                                                    episodeQuery.isBlank() || episode.title.contains(episodeQuery, ignoreCase = true) ||
                                                        episode.number?.let(::animeEpisodeNumber)?.contains(episodeQuery) == true
                                                }
                                                matchingEpisodes.take(mappingLimit).forEach { episode ->
                                                    val selected = mapping?.catalogKey == title.referenceKey() && mapping?.episode == episode
                                                    val summary = animeSourceEpisodeSummary(episode) + if (selected) " · 待应用" else ""
                                                    AnimeSourceProviderRow(sourceId, episode.title, summary,
                                                        modifier = Modifier.animeSearchResults(episodeInput),
                                                        onClickLabel = "选择此映射",
                                                        onClick = {
                                                            rangeReview = null
                                                            mapping = EpisodeMappingDraft(sourceId, title.referenceKey(), episode)
                                                        },
                                                        showMark = false)
                                                }
                                                if (matchingEpisodes.size > mappingLimit) MotionTextButton(onClick = { mappingLimit += 40 }) {
                                                    Text("再显示 40 集 · 共 ${matchingEpisodes.size} 集")
                                                }
                                                if (matchingEpisodes.isEmpty()) AnimeQuietLabel("没有符合筛选条件的集数")
                                                mapping?.takeIf { it.catalogKey == title.referenceKey() && it.episode in matchingEpisodes }?.let { draft ->
                                                    AnimeSectionTitle("确认本集映射", animeEpisodeLabel(focusEpisode) + " · " + draft.episode.title)
                                                    MotionButton(onClick = {
                                                        controller.mapEpisode(focusEpisode.id, draft.sourceId, draft.episode,
                                                            onReady = if (overVideo) ({ option -> onPlay(focusEpisode.id, option) }) else null)
                                                        mapping = null
                                                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                                        Text(if (overVideo) "使用这集播放" else "保存本集对应")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (overview && otherCount > 0) item(key = "other-providers") {
                            AnimeSourceDisclosure(showOtherProviders,
                                if (showOtherProviders) "收起其他来源" else "查看其他 $otherCount 个来源及目录") {
                                showOtherProviders = !showOtherProviders
                            }
                        }
                        if (overview && state.sourceAggregationTotal > 0) item(key = "source-coverage") {
                            val outcomes = state.sourceAggregation.values
                            val changed = outcomes.count { it.superseded }
                            val failed = outcomes.count { it.phase == AnimeAssociationPhase.UNAVAILABLE && !it.superseded }
                            val counts = "${state.sourceAggregationCompleted}/${state.sourceAggregationTotal}"
                            val label = when {
                                state.sourceAggregationRunning -> "正在查找来源 · $counts"
                                changed > 0 -> "本次来源核对结束 · $counts"
                                else -> "来源已核对 · $counts"
                            }
                            val summary = listOfNotNull(label, "$failed 个暂未响应".takeIf { failed > 0 },
                                "$changed 个来源设置已变更".takeIf { changed > 0 }).joinToString(" · ")
                            AnimeSourceDisclosure(coverageExpanded, summary) {
                                coverageExpanded = !coverageExpanded
                            }
                        }
                        val candidatesExpanded = tools == AnimeSourceTools.CANDIDATES ||
                            (tools == null && focusEpisode == null && bindings.isEmpty())
                        val visibleCandidates = when {
                            candidatesExpanded -> pending
                            overview && coverageExpanded -> pending
                            else -> emptyList()
                        }
                        if (tools == AnimeSourceTools.CANDIDATES && visibleCandidates.isEmpty()) {
                            item { AnimeMessage("暂时没有待核对的候选", action = "查找片源", icon = Icons.Outlined.Search,
                                onAction = { tools = AnimeSourceTools.SEARCH }) }
                        }
                        if (visibleCandidates.isNotEmpty()) {
                            item(key = "pending-heading") {
                                Text("候选片源", Modifier.padding(start = 8.dp, top = 6.dp),
                                    style = MaterialTheme.typography.labelLarge)
                            }
                            items(visibleCandidates, key = { "pending:" + it.referenceKey() }) { title ->
                                val name = animeSourceName(title.sourceId, state)
                                val progress = state.sourceAggregation[title.sourceId]
                                val check = progress?.candidateChecks?.firstOrNull { it.title.referenceKey() == title.referenceKey() }
                                val retryable = check?.phase == AnimeAssociationPhase.UNAVAILABLE
                                AnimeSourceProviderRow(title.sourceId, name,
                                    listOfNotNull(title.title, title.year?.toString()).joinToString(" · "),
                                    modifier = previewFocus(title),
                                    onClickLabel = "核对${name}的目录", onClick = { openPreview(title) },
                                    supporting = {
                                        if (check != null) AnimeQuietLabel(check.message)
                                    },
                                    trailing = {
                                        if (retryable) MotionIconButton(onClick = {
                                            controller.refreshSource(title.sourceId)
                                        }, modifier = Modifier.size(44.dp), tooltip = "重试${name}的核对") {
                                            Icon(Icons.Outlined.Refresh, "重试来源核对", Modifier.size(18.dp))
                                        } else Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    })
                            }
                        }
                        val showDiagnostics = canInspect && aggregationExpanded
                        if (aggregationExpanded && !canInspect) item {
                            AnimeMessage("暂无来源核对记录", icon = Icons.Outlined.Info)
                        }
                        if (showDiagnostics) {
                            state.detailFirstConfirmedLineMs?.let { elapsed ->
                                item(key = "first-confirmed-line") {
                                    AnimeQuietLabel("打开详情 → 首条已确认线路 · $elapsed ms", Modifier.padding(start = 8.dp))
                                }
                            }
                            state.sourceError?.let { error -> item(key = "source-error") { AnimeQuietLabel(error) } }
                        }
                        val visibleIssues = when {
                            showDiagnostics -> associationIssues
                            overview && coverageExpanded -> associationIssues
                            else -> emptyMap()
                        }
                        if (visibleIssues.isNotEmpty()) {
                            items(visibleIssues.entries.toList(), key = { "aggregation-result:" + it.key }) { (sourceId, progress) ->
                                Row(Modifier.fillMaxWidth().heightIn(min = 38.dp).padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val name = animeSourceName(sourceId, state)
                                    Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) { AnimeSourceMark(sourceId, name, size = 15.dp) }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        AnimeQuietLabel(progress.message ?: animeAssociationPhaseLabel(progress.phase))
                                    }
                                    if (progress.phase == AnimeAssociationPhase.UNAVAILABLE)
                                        MotionIconButton(onClick = {
                                            controller.refreshSource(sourceId)
                                        }, modifier = Modifier.size(44.dp), tooltip = "重试${name}的核对") {
                                            Icon(Icons.Outlined.Refresh, "重试来源核对", Modifier.size(18.dp))
                                        }
                                }
                            }
                        }
                        if (manageExpanded) {
                            val results = searchSections.filter { it.hasRows || it.result.hasMore || it.result.loadingMore }
                            val searching = searchSections.count { it.result.loading || it.result.loadingMore }
                            val failed = searchSections.map { it.result }.filter { !it.loading && !it.loadingMore && it.error != null }
                            val target = when {
                                editingSearch -> 1.takeIf { submittedTerm.isNotBlank() }
                                failed.isNotEmpty() -> if (searching > 0) 2 else 1
                                results.isNotEmpty() -> if (searching > 0) 3 else 2
                                else -> null
                            }
                            item(key = "search-sources") {
                                val focusManager = LocalFocusManager.current
                                val keyboard = LocalSoftwareKeyboardController.current
                                fun submit() {
                                    if (!ownsSearch() || query.isBlank() || searchInput.composing) return
                                    if (platformKind == PlatformKind.ANDROID) {
                                        focusManager.clearFocus()
                                        keyboard?.hide()
                                    }
                                    controller.searchSources(query)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AnimeSearchField(query, { if (ownsSearch()) query = it }, "番剧原名、别名或关键词",
                                        Modifier.weight(1f), input = searchInput,
                                        revealResults = if (target == null) null else ({
                                            searchScope.launch {
                                                if (!ownsSearch()) return@launch
                                                (if (editingSearch) draftScroll else searchScroll).scrollToItem(target)
                                                searchInput.results.requestSearchFocus { ownsSearch() && !searchInput.composing }
                                            }
                                        }),
                                        enabled = visible, showLabel = false, emptyHint = "番剧原名、别名或关键词", onSubmit = ::submit)
                                    MotionIconButton(onClick = ::submit, enabled = visible && query.isNotBlank() && !searchInput.composing,
                                        modifier = Modifier.size(48.dp), tooltip = "搜索播放来源") {
                                        Icon(Icons.Outlined.Search, "搜索来源", Modifier.size(21.dp))
                                    }
                                }
                            }
                            if (editingSearch) {
                                if (submittedTerm.isNotBlank()) item(key = "restore-source-search") {
                                    MotionTextButton(onClick = { if (ownsSearch()) query = submittedTerm },
                                        enabled = visible, modifier = Modifier.heightIn(min = 48.dp).sourceSearchTarget()) {
                                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("返回「$submittedTerm」的结果", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                return@sourceItems
                            }
                            val empty = searchSections.filter { !it.hasRows && !it.result.hasMore && !it.result.loading &&
                                !it.result.loadingMore && it.result.error == null && it.result.items.isEmpty() && it.result.page > 0 }
                            if (searching > 0) item(key = "search-progress") { AnimeQuietLabel("$searching 个来源正在搜索") }
                            if (failed.size > 1) item(key = "search-diagnostics-toggle") {
                                AnimeSourceDisclosure(searchDiagnosticsExpanded, "${failed.size} 个来源未完成",
                                    modifier = Modifier.sourceSearchTarget()) {
                                    searchDiagnosticsExpanded = !searchDiagnosticsExpanded
                                }
                            }
                            if (failed.size == 1 || searchDiagnosticsExpanded) {
                                items(failed, key = { "search-diagnostics:" + it.providerId }) { result ->
                                    val available = controller.sourceHomes[result.providerId] != null
                                    Column(Modifier.sourceSearchTarget(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        AnimeSectionTitle(result.name,
                                            if (available) result.error else "请在管理片源中检查安装与启用状态。")
                                        if (available) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            MotionTextButton(onClick = {
                                                if (ownsResult(result)) controller.retrySourceSearch(result.providerId)
                                            }, enabled = visible) {
                                                val page = result.failedPage
                                                Text(if (page != null && page > 1) "重试第 $page 页" else "重试搜索")
                                            }
                                            MotionTextButton(onClick = { if (ownsResult(result)) openWebsite(result.providerId) }) {
                                                Text("打开来源网站")
                                            }
                                        }
                                    }
                                }
                            }
                            results.forEach { section ->
                                val result = section.result
                                val site = result.providerId
                                val expanded = site in expandedResults
                                item(key = "search:$site", contentType = "source-heading") {
                                    AnimeSectionTitle(result.name,
                                        if (section.matching.isNotEmpty()) "${section.matching.size} 个同名候选"
                                        else "没有可靠的同名候选")
                                }
                                fun candidates(titles: List<AnimeSourceTitle>) {
                                    items(titles, key = { "source-hit:" + it.referenceKey() }, contentType = { "source-hit" }) { title ->
                                        val detail = listOfNotNull(title.year?.toString(),
                                            title.episodeCount?.let { "$it 集" },
                                            "已排除自动关联".takeIf { title.sourceId in excludedSourceIds }).joinToString(" · ")
                                        AnimeSourceProviderRow(site, title.title, detail,
                                            modifier = previewFocus(title).sourceSearchTarget(),
                                            onClickLabel = "核对${result.name}的目录",
                                            onClick = { if (ownsResult(result)) openPreview(title) },
                                            trailing = { Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant) })
                                    }
                                }
                                candidates(section.matching)
                                if (section.others.isNotEmpty()) item(key = "search-disclosure:$site") {
                                    AnimeSourceDisclosure(expanded, "其他搜索结果 · ${section.others.size}",
                                        modifier = Modifier.sourceSearchTarget()) {
                                        if (ownsResult(result))
                                            expandedResults = if (expanded) expandedResults - site else expandedResults + site
                                    }
                                }
                                if (expanded) candidates(section.others)
                                if (result.error != null || result.hasMore) item(key = "search-more:$site") {
                                    Column(Modifier.sourceSearchTarget()) {
                                        if (result.error != null) {
                                            MotionTextButton(onClick = {
                                                if (ownsResult(result)) controller.retrySourceSearch(site)
                                            }, enabled = visible && !result.loading && !result.loadingMore) {
                                                val page = result.failedPage
                                                Text(if (page != null && page > 1) "重试第 $page 页" else "重试搜索")
                                            }
                                        }
                                        if (result.hasMore && result.error == null) MotionTextButton(onClick = {
                                            if (ownsResult(result)) controller.loadMoreSourceSearch(site)
                                        }, enabled = visible && !result.loading && !result.loadingMore,
                                            modifier = Modifier.heightIn(min = 44.dp)) {
                                            Text(if (result.loadingMore) "正在加载" else "更多候选")
                                        }
                                    }
                                }
                            }
                            if (searching == 0 && results.isEmpty() && failed.isEmpty()) item {
                                AnimeMessage("没有其他候选片源", "可更换作品原名或别名再查找。", icon = Icons.Outlined.Search)
                            }
                            if (empty.isNotEmpty()) item(key = "search-empty") {
                                AnimeQuietLabel("未找到候选 · " + empty.joinToString("、") { it.result.name })
                            }
                        }
                    }
                    AnimePaneLayout(Modifier.weight(1f, fill = false), minimumWidth = 712.dp, selectionKey = tools,
                        showSidebar = !overVideo && subjectId != null,
                        compactHeader = {
                            if (subjectId != null) BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                                val pages = buildList<AnimeSourceTools?> {
                                    add(null)
                                    if (pending.isNotEmpty() || tools == AnimeSourceTools.CANDIDATES) add(AnimeSourceTools.CANDIDATES)
                                    add(AnimeSourceTools.SEARCH)
                                    if (canInspect || aggregationExpanded) add(AnimeSourceTools.DIAGNOSTICS)
                                }
                                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                                val undoWidth = if (state.canUndo) 48.dp else 0.dp
                                val showCount = maxWidth - undoWidth >= 76.dp * pages.size * scale
                                val labels = pages.map { page -> when (page) {
                                    null -> if (focusEpisode == null) "来源" else "本集"
                                    AnimeSourceTools.CANDIDATES -> if (showCount) "候选 ${pending.size}" else "候选"
                                    AnimeSourceTools.SEARCH -> "查找"
                                    AnimeSourceTools.DIAGNOSTICS -> "核对"
                                } }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    val selected = pages.indexOf(tools)
                                    val minimum = maxOf(48.dp, 26.dp * scale + 14.dp) * pages.size + 8.dp
                                    val choose: (Int) -> Unit = { if (visible && isPickerCurrent()) tools = pages[it] }
                                    SectionTabViewport(selected, labels, minimum, Modifier.weight(1f),
                                        enabled = visible, choose = choose, overflowHeight = 48.dp) { width ->
                                        MotionTabs(selected, labels, onSelect = choose,
                                            modifier = Modifier.width(width), controlHeight = 48.dp,
                                            enabled = visible, treatment = MotionTabTreatment.Soft)
                                    }
                                    if (state.canUndo) MotionIconButton(onClick = controller::undo, enabled = visible,
                                        modifier = Modifier.size(48.dp), tooltip = "撤销上次改动") {
                                        Icon(Icons.Outlined.Undo, "撤销上次改动", Modifier.size(18.dp))
                                    }
                                }
                            }
                        }, sidebar = {
                            AnimeScrollableList(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                item {
                                    AnimePaneChoice(if (focusEpisode == null) "作品来源" else "本集来源",
                                        tools == null, { tools = null }, Icons.Outlined.PlayArrow,
                                        count = if (focusEpisode == null) bindings.size.toString() else matchedSources.size.toString())
                                }
                                if (pending.isNotEmpty() || tools == AnimeSourceTools.CANDIDATES) item {
                                    AnimePaneChoice("候选片源", tools == AnimeSourceTools.CANDIDATES,
                                        { tools = AnimeSourceTools.CANDIDATES }, Icons.Outlined.Link, count = pending.size.toString())
                                }
                                item {
                                    AnimePaneChoice("查找片源", manageExpanded, { tools = AnimeSourceTools.SEARCH }, Icons.Outlined.Search)
                                }
                                if (canInspect || aggregationExpanded) item {
                                    AnimePaneChoice("核对详情", aggregationExpanded, { tools = AnimeSourceTools.DIAGNOSTICS },
                                        Icons.Outlined.Info, detail = if (state.sourceAggregationRunning)
                                            "${state.sourceAggregationCompleted} / ${state.sourceAggregationTotal}" else null)
                                }
                                if (state.canUndo) item {
                                    MotionTextButton(onClick = controller::undo, enabled = visible,
                                        modifier = Modifier.heightIn(min = 44.dp)) {
                                        Icon(Icons.Outlined.Undo, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("撤销改动")
                                    }
                                }
                            }
                        }) { wide ->
                        val listState = if (manageExpanded) {
                            if (editingSearch) draftScroll else searchScroll
                        } else pageScrolls.getOrPut(tools) { LazyListState() }
                        AnimeScrollableList(Modifier.weight(1f, fill = false)
                            .dismissSearchKeyboardOnScroll(visible && manageExpanded), state = listState,
                            contentPadding = PaddingValues(start = if (wide) 3.dp else 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            entries()
                        }
                    }
                }
                if (websiteError != null) Text(websiteError.orEmpty(), Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.notice != null) Text(state.notice,
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
    }
}

@Composable
private fun AnimeLinePanel(visible: Boolean, overVideo: Boolean, backdrop: HazeState,
    onDismiss: () -> Unit, onClosed: () -> Unit, content: @Composable () -> Unit) {
    if (overVideo) AnimePlaybackPanel(visible, true, null, onDismiss, onClosed, content)
    else MotionDialog(visible, onDismiss, maximumWidth = animePanelWidth(916.dp, 720.dp), properties = animePanelDialogProperties, onClosed = onClosed) {
        AnimePanelSurface(backdrop) { content() }
    }
}

@Composable
private fun AnimeAutomaticSourceChoice(
    title: String,
    detail: String,
    icon: ImageVector,
    enabled: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp))
        .background(colors.primary.copy(alpha = .08f))
        .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .motionPress(interaction, enabled = enabled, pressedScale = .985f)
        .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (busy) MotionBusyIndicator(Modifier.size(20.dp), strokeWidth = 1.5.dp)
        else Icon(icon, null, Modifier.size(20.dp), tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Text(detail, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AnimeBoundSourceRow(sourceId: String, title: String, detail: String?, signal: AnimeBoundSourceMark?,
    expanded: Boolean, selectLabel: String, onExpand: () -> Unit, onSelect: (() -> Unit)?, metrics: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(sourceId) { MutableInteractionSource() }
    val window = LocalMangaWindow.current
    val detailLabel = if (expanded) "收起${title}详情" else "查看${title}的线路与目录"
    val motion = LocalMotionEnabled.current
    val current = signal == AnimeBoundSourceMark.CURRENT || signal == AnimeBoundSourceMark.READY
    val accent = animateFloatAsState(
        when {
            current -> 1f
            signal == AnimeBoundSourceMark.LOADING -> .55f
            expanded -> .35f
            else -> 0f
        }, if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else snap(),
        label = "anime-source-state")
    val disclosure = animateFloatAsState(if (expanded) 1f else 0f,
        if (motion) spring(MangaMotion.PressDamping, MangaMotion.PressStiffness) else snap(),
        label = "anime-source-disclosure")
    val identity: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                signal?.let { AnimeSourceSignal(it) }
            }
            if (detail != null) Text(detail, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inlineMetrics = maxWidth >= 480.dp * window.fontScale
        val roomForAction = maxWidth >= 254.dp * window.fontScale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp))
                .drawBehind { drawRect(colors.primary, alpha = accent.value * .095f) }
                .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                    onClickLabel = if (onSelect == null) detailLabel else selectLabel, onClick = onSelect ?: onExpand)
                .motionPress(interaction, pressedScale = .99f)
                .then(if (onSelect == null) Modifier.semantics {
                    stateDescription = if (expanded) "已展开" else "已收起"
                } else Modifier)
                .padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).graphicsLayer {
                    scaleX = 1f + .08f * accent.value
                    scaleY = scaleX
                }.background(colors.surfaceContainerLow, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center) { AnimeSourceMark(sourceId, title, size = 18.dp) }
                val content = Modifier.weight(1f).padding(start = 11.dp, top = 6.dp, bottom = 6.dp)
                if (inlineMetrics) Row(content, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { identity() }
                    metrics()
                } else Column(content, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    identity()
                    metrics()
                }
                if (onSelect != null && roomForAction && !current && signal != AnimeBoundSourceMark.LOADING) {
                    Text(if (signal == AnimeBoundSourceMark.ISSUE) "重试" else "播放",
                        Modifier.padding(start = 6.dp).clearAndSetSemantics { },
                        style = MaterialTheme.typography.labelMedium, color = colors.primary, maxLines = 1)
                }
                if (onSelect == null) Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp).graphicsLayer {
                        rotationZ = 180f * disclosure.value
                    }, tint = colors.onSurfaceVariant)
                }
            }
            if (onSelect != null) MotionIconButton(onClick = onExpand, modifier = Modifier.size(
                if (platformKind == PlatformKind.ANDROID) 48.dp else 44.dp)
                .semantics { stateDescription = if (expanded) "已展开" else "已收起" }, tooltip = detailLabel) {
                MotionSwap(expanded, Modifier.size(19.dp).clearAndSetSemantics { contentDescription = detailLabel }) { open ->
                    Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.MoreHoriz, null,
                        Modifier.fillMaxSize(), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun AnimeSourceSignal(signal: AnimeBoundSourceMark) {
    val palette = mangaStatusColors()
    val primary = MaterialTheme.colorScheme.primary
    val label = when (signal) {
        AnimeBoundSourceMark.CURRENT -> "当前来源，画面已显示"
        AnimeBoundSourceMark.READY -> "当前来源，播放器就绪"
        AnimeBoundSourceMark.AUTOMATIC -> "自动首选"
        AnimeBoundSourceMark.ISSUE -> "来源或线路暂不可用"
        AnimeBoundSourceMark.LOADING -> "正在准备来源"
    }
    MotionSwap(signal, Modifier.size(16.dp).clearAndSetSemantics { contentDescription = label }) { mark ->
        when (mark) {
            AnimeBoundSourceMark.CURRENT -> Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = primary)
            AnimeBoundSourceMark.READY -> Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp), tint = primary)
            AnimeBoundSourceMark.AUTOMATIC -> Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(14.dp), tint = primary)
            AnimeBoundSourceMark.ISSUE -> Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(14.dp), tint = palette.waiting)
            AnimeBoundSourceMark.LOADING -> MotionBusyIndicator(Modifier.size(14.dp), color = palette.activity, strokeWidth = 1.5.dp)
        }
    }
}

@Composable
private fun AnimeSourceProviderRow(sourceId: String, title: String, detail: String, onClickLabel: String,
    onClick: () -> Unit, enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null,
    showMark: Boolean = true, supporting: (@Composable () -> Unit)? = null, signal: AnimeBoundSourceMark? = null,
    detailsExpanded: Boolean? = null, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, interactionSource = interaction, indication = null,
                role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
            .motionPress(interaction, enabled = enabled, pressedScale = .98f)
            .then(if (detailsExpanded != null) Modifier.semantics {
                stateDescription = if (detailsExpanded) "已展开" else "已收起"
            } else Modifier)
            .padding(horizontal = 6.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            if (showMark) Box(Modifier.size(34.dp).background(colors.surfaceContainerLow, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center) {
                AnimeSourceMark(sourceId, title)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, color = colors.onSurface.copy(alpha = if (enabled) 1f else .55f))
                    signal?.let { AnimeSourceSignal(it) }
                }
                if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                supporting?.invoke()
            }
            if (detailsExpanded != null) Icon(if (detailsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

@Composable
private fun AnimeSourceDisclosure(expanded: Boolean, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    MotionTextButton(onClick = onClick, modifier = modifier.heightIn(min = 44.dp).semantics {
        stateDescription = if (expanded) "已展开" else "已收起"
    }) {
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
}

private fun animeAssociationPhaseLabel(phase: AnimeAssociationPhase): String = when (phase) {
    AnimeAssociationPhase.QUEUED -> "等待核对"
    AnimeAssociationPhase.SEARCHING -> "正在搜索并核对"
    AnimeAssociationPhase.LINKED -> "作品已关联"
    AnimeAssociationPhase.NO_MATCH -> "来源没有搜到这个作品"
    AnimeAssociationPhase.NEEDS_SELECTION -> "待确认作品或版本"
    AnimeAssociationPhase.UNAVAILABLE -> "来源暂未响应，可重试"
    AnimeAssociationPhase.EXCLUDED -> "已排除自动关联"
}

internal fun animeSourceEpisodeSummary(episode: AnimeSourceEpisode): String =
    listOfNotNull(episode.group.takeIf { it.isNotBlank() }, episode.edition.takeIf { it.isNotBlank() },
        episode.number?.let { "编号 " + animeEpisodeNumber(it) } ?: "未标集号",
        sourceEpisodeKindLabel(episode.kind)).joinToString(" · ")

private fun sourceEpisodeKindLabel(kind: AnimeEpisodeKind) = when (kind) {
    AnimeEpisodeKind.MAIN -> "正片"
    AnimeEpisodeKind.SPECIAL -> "特别篇"
    AnimeEpisodeKind.OPENING -> "片头"
    AnimeEpisodeKind.ENDING -> "片尾"
    AnimeEpisodeKind.TRAILER -> "预告"
    AnimeEpisodeKind.OTHER -> "其他"
}

@Composable
private fun AnimeSourceMenu(sourceId: String, subjectId: String, visit: Pair<Long, Long>,
    state: AnimeScreenState, controller: AnimeController, backdrop: HazeState, onWebsite: () -> Unit) {
    var expanded by remember(sourceId) { mutableStateOf(false) }
    val route = when (state.sourceRoutes[sourceId]) {
        DownloadRouteMode.DIRECT -> "直连"
        DownloadRouteMode.PROXY -> "代理"
        else -> "跟随全局"
    }
    Box {
        MotionIconButton(onClick = { expanded = true }, modifier = Modifier.size(44.dp), tooltip = "来源设置") {
            Icon(Icons.Outlined.MoreHoriz, "来源设置", Modifier.size(19.dp))
        }
        CompactGlassPopover(expanded, backdrop, onDismiss = { expanded = false },
            sizeToContent = platformKind == PlatformKind.DESKTOP, actionNavigation = true) {
            AnimeQuietLabel("后续请求 · " + route, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            if (controller.explicitPlaybackSource(subjectId) != sourceId)
                CompactMenuAction(Icons.Outlined.StarOutline, "设为本剧固定来源", onClick = {
                    expanded = false
                    controller.setPreferredSource(sourceId, subjectId, visit)
                })
            ActionMenuRow(ActionMenuEntry("使用直连", icon = Icons.Outlined.Language,
                selected = state.sourceRoutes[sourceId] == DownloadRouteMode.DIRECT) {
                expanded = false; controller.setSourceRoute(sourceId, DownloadRouteMode.DIRECT)
            })
            ActionMenuRow(ActionMenuEntry("使用代理", icon = Icons.Outlined.Public,
                selected = state.sourceRoutes[sourceId] == DownloadRouteMode.PROXY) {
                expanded = false; controller.setSourceRoute(sourceId, DownloadRouteMode.PROXY)
            })
            if (controller.sourceHomes[sourceId] != null) {
                CompactMenuAction(Icons.Outlined.OpenInNew, "打开来源网站", onClick = {
                    expanded = false
                    onWebsite()
                })
            }
            CompactMenuAction(Icons.Outlined.LinkOff, "解除作品关联", destructive = true, onClick = {
                expanded = false; controller.unlinkSource(sourceId)
            })
        }
    }
}

/** A partial catalogue is usable content with a local retry, never a failed whole-screen state. */
@Composable
internal fun AnimeCatalogNotice(catalog: AnimeSourceCatalog, retryEnabled: Boolean = true, onRetry: () -> Unit) {
    val notice = catalog.notice?.takeIf { it.isNotBlank() } ?: return
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.Info, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(notice, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (catalog.episodes.isNotEmpty()) AnimeQuietLabel("已加载的集数仍可选择")
        }
        MotionIconButton(onClick = onRetry, enabled = retryEnabled, modifier = Modifier.size(44.dp),
            tooltip = "重新读取此来源目录") {
            Icon(Icons.Outlined.Refresh, "重试未完整加载的目录", Modifier.size(18.dp))
        }
    }
}

private fun sourceEpisodeCoverage(episodes: List<AnimeSourceEpisode>, kind: AnimeEpisodeKind = AnimeEpisodeKind.MAIN): String {
    if (kind != AnimeEpisodeKind.MAIN) {
        val count = episodes.count { it.kind == kind }
        val label = sourceEpisodeKindLabel(kind)
        return if (count == 0) "目录暂无${label}标记" else "目录有 $count 条${label}记录"
    }
    val numbers = episodes.asSequence().filter { it.kind == AnimeEpisodeKind.MAIN }
        .mapNotNull { it.number }.filter { it.isFinite() && it > 0 }.toSet()
    if (numbers.isEmpty()) return "目录 ${episodes.size} 条记录"
    if (numbers.size == 1) return "来源第 ${animeEpisodeNumber(numbers.first())} 集"
    val first = numbers.min()
    val last = numbers.max()
    if (numbers.all { it % 1.0 == 0.0 } && last - first == (numbers.size - 1).toDouble())
        return "来源第 ${animeEpisodeNumber(first)}–${animeEpisodeNumber(last)} 集"
    return "目录含 ${numbers.size} 个正片集号"
}

private fun animeSourceGroupLabel(group: String): String = when {
    group.startsWith("cht [") -> "繁体线路 · " + group
    group.startsWith("chs [") -> "简体线路 · " + group
    else -> group.ifBlank { "默认线路" }
}
