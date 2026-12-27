package dev.mangaflow.anime.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.anime.*
import dev.mangaflow.anime.cloud.CLOUD_SHARE_SOURCE
import dev.mangaflow.anime.cloud.CLOUD_SOURCE
import dev.mangaflow.anime.player.*
import dev.mangaflow.anime.downloads.AnimeDownloadEntry
import dev.mangaflow.anime.downloads.AnimeOfflineSeries
import dev.mangaflow.anime.downloads.represents
import dev.mangaflow.enhancement.ui.AnimeEnhancementDock
import dev.mangaflow.enhancement.ui.AndroidAnimeEnhancementButton
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.LocalWindowFullscreen
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.reader.ReaderWindow
import dev.mangaflow.typography.MangaFontScene
import dev.mangaflow.ui.*
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.glass.DesktopGradientPanel
import dev.mangaflow.ui.glass.LocalDesktopLiveGlass
import dev.mangaflow.ui.motion.*
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Playback facts that can change controls/placement but do not tick with the media clock. */
@Immutable
private data class AnimePlaybackChrome(
    val sessionGeneration: Long, val timelineGeneration: Long, val assetKey: String?, val episodeId: String?,
    val phase: AnimePlayerPhase, val playWhenReady: Boolean, val isBuffering: Boolean,
    val playbackSuppressed: Boolean, val firstFrameRendered: Boolean?, val hasVideoTracks: Boolean?,
    val inPictureInPicture: Boolean, val error: String?, val notice: String?, val recoveryAttempt: Int,
    val hasTimeline: Boolean, val hourTimeline: Boolean,
    val canSourceVideoGlass: Boolean, val supportsVolume: Boolean, val supportsEnhancement: Boolean,
    val subtitleLabel: String?,
    val fittedVideoAspect: Float?,
) {
    constructor(playback: AnimePlayerState, rememberedSubtitles: Boolean) : this(
        playback.sessionGeneration, playback.timelineGeneration, playback.assetKey, playback.episodeId,
        playback.phase, playback.playWhenReady, playback.isBuffering, playback.playbackSuppressed,
        playback.firstFrameRendered, playback.hasVideoTracks, playback.inPictureInPicture, playback.error,
        playback.notice, playback.recoveryAttempt, playback.durationMs > 0L, playback.durationMs >= 3_600_000L,
        playback.canSourceVideoGlass, AnimePlayerCapability.VOLUME in playback.capabilities,
        AnimePlayerCapability.VIDEO_ENHANCEMENT in playback.capabilities,
        when {
            AnimePlayerCapability.SUBTITLE_TRACKS !in playback.capabilities -> null
            playback.tracks.any { it.kind == AnimeTrackKind.SUBTITLE } ->
                playback.tracks.firstOrNull { it.kind == AnimeTrackKind.SUBTITLE && it.selected }?.label ?: "已关闭"
            rememberedSubtitles -> "连播偏好"
            else -> null
        },
        if (playback.videoScale == AnimeVideoScale.FIT && (playback.videoWidth ?: 0) > 0 &&
            (playback.videoHeight ?: 0) > 0) requireNotNull(playback.videoWidth).toFloat() / requireNotNull(playback.videoHeight)
        else null,
    )

    val ended: Boolean get() = phase == AnimePlayerPhase.ENDED
    val isPlaying: Boolean get() = phase == AnimePlayerPhase.READY && playWhenReady && !isBuffering

    fun sameMedia(playback: AnimePlayerState): Boolean = sessionGeneration == playback.sessionGeneration &&
        assetKey == playback.assetKey && episodeId == playback.episodeId

    fun owns(playback: AnimePlayerState): Boolean = sameMedia(playback) && timelineGeneration == playback.timelineGeneration
}

private data class AnimeOpenedMedia(val subjectId: String?, val session: Long, val assetKey: String?, val episodeId: String?)

private data class AnimePanelOrigin(val media: AnimeOpenedMedia, val selected: String?, val target: AnimePlaybackTarget?) {
    fun matches(screen: AnimeScreenState, live: AnimePlayerState): Boolean =
        !live.inPictureInPicture && screen.detail?.subject?.id == media.subjectId &&
            selected == screen.selectedEpisodeId && target == screen.playbackTarget &&
            media.session == live.sessionGeneration && media.assetKey == live.assetKey && media.episodeId == live.episodeId
}

private const val largeSeekMs = 30_000L

/** The slot itself is scoped to one opened medium. A non-UI seek invalidates its exact timeline. */
private class AnimeSeekReturn(val origin: Long, val destination: Long, val timeline: Long, val at: Long) {
    val large = abs(destination - origin) >= largeSeekMs
    fun owns(live: AnimePlayerState): Boolean = live.timelineGeneration == timeline &&
        live.lastUserSeekPositionMs == destination && live.durationMs > 0L && origin in 0L..live.durationMs
}

@Composable
private fun AnimeAdjacentButton(episode: AnimeEpisode, forward: Boolean, upcoming: Boolean, desktop: Boolean,
    onEpisode: (AnimeEpisode) -> Unit, centered: Boolean = false, showTarget: Boolean = false,
    preparation: AnimeNextEpisodePreparation? = null) {
    val target = animeEpisodeLabel(episode)
    val label = buildList {
        add(if (forward) "下一集" else "上一集")
        add(target)
        animeEpisodeSubtitle(episode)?.let { add(it) }
        if (upcoming) add("尚未放送")
        else if (preparation?.episodeId == episode.id) add(animePreparationLabel(preparation))
        if (desktop) add(if (forward) "N" else "P")
    }.joinToString(" · ")
    val side = when { centered -> 48.dp; desktop -> 40.dp; else -> 44.dp }
    MotionIconButton(onClick = { onEpisode(episode) }, tooltip = label,
        modifier = Modifier.width(if (showTarget) 108.dp else side).height(side)) {
        Row(Modifier.padding(horizontal = if (showTarget) 6.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val caption: @Composable () -> Unit = {
                AnimeGlassLabel(target, Modifier.weight(1f, fill = false).clearAndSetSemantics { },
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (showTarget && forward) caption()
            val icon = if (forward) Icons.Outlined.SkipNext else Icons.Outlined.SkipPrevious
            AnimeGlassIcon(icon, label, Modifier.size(if (centered) 23.dp else 21.dp))
            if (showTarget && !forward) caption()
        }
    }
}

/** A non-inline restart scope keeps the subscription's fast reads out of the player layout. */
@Composable
private fun AnimePlaybackObservation(observations: State<AnimePlayerState>, content: @Composable (AnimePlayerState) -> Unit) {
    content(observations.value)
}

/** Keep the ticking label in its own restart scope. The two decisions are independent:
 * watching the credits can still lead to autoplay, and cancelling autoplay keeps the skip. */
@Composable
private fun AnimeBoundaryActions(countdown: State<Int?>, next: AnimeEpisode?, skipping: Boolean, held: Boolean,
    room: Dp, fontScale: Float, onKeep: () -> Unit, onToggleAdvance: () -> Unit) {
    val seconds = countdown.value ?: return
    val compact = room < 304.dp * fontScale
    val showNext = !held && room >= 364.dp * fontScale
    val tight = skipping && next != null && room < 236.dp * fontScale
    val padding = PaddingValues(horizontal = if (tight) 4.dp else 9.dp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        val label = when {
            skipping && compact && next != null -> "$seconds 秒"
            skipping && showNext && next != null -> "$seconds 秒后跳片尾 · ${animeEpisodeLabel(next)}"
            skipping -> "$seconds 秒后跳片尾"
            held -> "$seconds 秒后停播"
            compact -> "$seconds 秒后播下集"
            next != null -> "$seconds 秒后 · ${animeEpisodeLabel(next)}"
            else -> return@Row
        }
        AnimeGlassLabel(label, Modifier.weight(1f, fill = false).padding(start = if (tight) 5.dp else 14.dp, end = 3.dp)
            .widthIn(max = (if (skipping && !showNext) 96.dp else 170.dp) * fontScale),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (skipping) MotionTextButton(onClick = onKeep, modifier = Modifier.heightIn(min = 48.dp)
            .semantics { contentDescription = "保留片尾" },
            contentPadding = padding) { AnimeGlassLabel(if (tight) "看片尾" else "保留片尾", maxLines = 1) }
        if (next != null) {
            val action = if (held) "恢复连播" else "取消连播"
            MotionTextButton(onClick = onToggleAdvance, modifier = Modifier.heightIn(min = 48.dp)
                .semantics { contentDescription = action }, contentPadding = padding) {
                AnimeGlassLabel(if (!tight) action else if (held) "连播" else "不连播", maxLines = 1)
            }
        }
    }
}

// Effects are owned by the window UI thread. An outgoing pane can dispose after its replacement.
private val animeWindowTitleOwners = mutableMapOf<(String?) -> Unit, Any>()

@Composable
private fun DesktopAnimeWindowTitle(update: (String?) -> Unit, title: String?) {
    val owner = remember(update) { Any() }
    DisposableEffect(owner) {
        animeWindowTitleOwners[update] = owner
        onDispose {
            if (animeWindowTitleOwners[update] === owner) {
                animeWindowTitleOwners.remove(update)
                update(null)
            }
        }
    }
    LaunchedEffect(owner, title) {
        if (animeWindowTitleOwners[update] === owner) update(title)
    }
}

@Composable
internal fun AnimePlayerPane(
    controller: AnimeController,
    state: AnimeScreenState,
    backdrop: HazeState,
    active: Boolean,
    fullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    onFullscreenOrientationChange: (Boolean) -> Unit,
    obscured: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onKeepPlayback: () -> Unit,
    onRestorePlayback: () -> Unit,
    onPlayDownload: (AnimeDownloadSelection) -> Unit,
    onSources: (AnimeEpisode?) -> Unit,
    onCloudSources: (AnimeEpisode) -> Unit,
    onEpisode: (AnimeEpisode) -> Unit,
    modifier: Modifier = Modifier,
    videoAttached: Boolean = true,
    onStorage: () -> Unit = {},
    browseVisit: AnimePlayerBrowseVisit? = null,
    browseRequest: Int = 0,
    onBrowseOpen: (AnimePlayerBrowseVisit) -> Unit = {},
    onBrowseClose: (AnimePlayerBrowseVisit) -> Unit = {},
    onBrowseRequestConsumed: (Int) -> Unit = {},
) {
    val player = controller.player
    val observations = player.state.collectAsStateWithLifecycle()
    val subtitleChoice = controller.subtitleChoice.collectAsStateWithLifecycle()
    val playback = remember(observations, subtitleChoice) {
        derivedStateOf(structuralEqualityPolicy()) { AnimePlaybackChrome(observations.value, subtitleChoice.value != null) }
    }.value
    val fillVideo = fullscreen || playback.inPictureInPicture
    val desktop = platformKind == PlatformKind.DESKTOP
    val headerOverVideo = fillVideo || desktop
    val detail = state.detail
    val activeId = state.selectedEpisodeId ?: playback.episodeId
    val activeEpisode = remember(detail?.episodes, activeId) { detail?.episodes?.firstOrNull { it.id == activeId } }
        ?: detail?.let { controller.currentPlaybackEpisode(it.subject.id, state.selectedEpisodeId) }
    val target = state.playbackTarget
    val episode = target?.episode ?: activeEpisode
    val series = controller.offlineSeries(state)
    // Keep progress samples from unrelated downloads out of the player composition.
    val local = if (series == null || detail == null) null else {
        val originals by controller.downloads.playable.collectAsStateWithLifecycle()
        remember(series, detail, originals) {
            series.choices(originals).filter { (id, row) ->
                detail.episodesById[id]?.let(row::represents) == true
            }
        }
    }
    val offeredPosition by controller.resumeOffer.collectAsStateWithLifecycle()
    val pendingHandoff by controller.handoffOffer.collectAsStateWithLifecycle()
    val handoff = pendingHandoff?.takeIf { offer ->
        target == null && !state.resolving && state.pendingPlayback == null && detail?.subject?.id == offer.subjectId &&
            state.selectedEpisodeId == offer.episodeId && playback.episodeId == offer.episodeId &&
            playback.assetKey == offer.assetId && playback.sessionGeneration == offer.session &&
            (playback.phase == AnimePlayerPhase.READY || playback.ended)
    }
    val resumeOffer = offeredPosition?.takeIf { offer ->
        target == null && !state.resolving && detail?.subject?.id == offer.subjectId &&
            state.selectedEpisodeId == offer.episodeId && playback.episodeId == offer.episodeId &&
            playback.assetKey == offer.assetId && playback.sessionGeneration == offer.sessionGeneration &&
            playback.timelineGeneration == offer.timelineGeneration && playback.phase == AnimePlayerPhase.READY
    }
    val resolutionError = target?.error
    val awaitingVideo = playback.firstFrameRendered == false && playback.hasVideoTracks != false
    val keepingCurrentVideo = (state.resolving || state.pendingPlayback != null) && target != null &&
        (target.manualOption != null || target.requestedSourceId != null || target.sourceId == CLOUD_SOURCE) &&
        target.episode.id == state.selectedEpisodeId && target.episode.id == playback.episodeId &&
        playback.phase == AnimePlayerPhase.READY &&
        !playback.isBuffering && !awaitingVideo
    val blockingResolution = state.resolving && !keepingCurrentVideo
    val recoveryRequested = blockingResolution && target?.recoveringPlayback == true
    // Native open and controller selection advance independently. Keep their two phases
    // in the same compact recovery presentation until the new episode surface is ready.
    var recoverySession by remember(player, detail?.subject?.id, episode?.id) { mutableStateOf<Long?>(null) }
    val awaitingNativeOpen = recoverySession == playback.sessionGeneration && playback.phase == AnimePlayerPhase.ERROR
    val recoveryOpening = recoverySession != null && target == null && state.playbackRecoveryStopReason == null &&
        episode != null && episode.id == state.selectedEpisodeId && episode.id == playback.episodeId &&
        (awaitingNativeOpen || playback.phase == AnimePlayerPhase.OPENING ||
            playback.phase == AnimePlayerPhase.READY && awaitingVideo)
    val recoveringHere = recoveryRequested || recoveryOpening
    LaunchedEffect(recoveryRequested, recoveryOpening, awaitingNativeOpen, playback.sessionGeneration, playback.phase) {
        if (recoveryRequested) {
            if (recoverySession == null) recoverySession = playback.sessionGeneration
        } else if (!recoveryOpening) {
            recoverySession = null
        } else if (awaitingNativeOpen) {
            withFrameNanos { }
            val live = player.state.value
            if (live.sessionGeneration == recoverySession && live.phase == AnimePlayerPhase.ERROR) recoverySession = null
        }
    }
    val showingCurrentPlayback = (target == null || keepingCurrentVideo) && playback.assetKey != null &&
        playback.episodeId == state.selectedEpisodeId
    val currentOption = state.selectedPlaybackOption.takeIf {
        showingCurrentPlayback && episode != null && state.selectedEpisodeId == episode.id
    }
    val hasAudioAlternative = if (episode != null && playback.phase == AnimePlayerPhase.READY && playback.hasVideoTracks == false)
        remember(episode.id, state, currentOption) {
            controller.confirmedPlaybackLines(episode.id, state).any { candidate ->
                (currentOption == null || !controller.samePlaybackLine(candidate, currentOption)) &&
                    controller.canAttemptPlaybackLine(episode.id, candidate, state)
            }
        } else false
    val ordered = remember(detail?.episodes, episode?.kind) { detail?.episodes.orEmpty().filter { it.kind == episode?.kind } }
    val index = remember(ordered, episode?.id) { ordered.indexOfFirst { it.id == episode?.id } }
    val queueCurrent = if (detail?.isLocalVideo == true) {
        val selection by controller.localVideos.queue.collectAsStateWithLifecycle()
        selection != null && selection === controller.playingLocalQueue
    } else true
    val previous = ordered.getOrNull(index - 1).takeIf { index > 0 && queueCurrent }
    val next = ordered.getOrNull(index + 1).takeIf { index >= 0 && queueCurrent }
    fun upcoming(candidate: AnimeEpisode?): Boolean = candidate != null && !candidate.airDate.isNullOrBlank() &&
        local?.containsKey(candidate.id) != true && controller.episodeAvailability(candidate.id, state) == AnimeEpisodeAvailability.UPCOMING
    val nextUpcoming = remember(next, state, local, playback.ended) { upcoming(next) }
    val previousUpcoming = remember(previous, state, local) { upcoming(previous) }
    val consecutiveNext = remember(episode, next, detail, queueCurrent, series, local) {
        next?.takeIf { candidate ->
            when {
                episode == null || detail == null || detail.nextForPlayback(episode) != candidate -> false
                detail.isLocalVideo -> queueCurrent && controller.playingLocalQueue?.consecutive(episode, candidate) == true
                series != null -> local?.containsKey(candidate.id) == true && series.canAdvance(candidate, detail.episodes)
                else -> true
            }
        }
    }
    val failureSource = if (target != null) target.sourceId else state.selectedPlaybackOption?.sourceId
    val renewableShare = failureSource == CLOUD_SHARE_SOURCE && episode != null && controller.canRenewQuarkVideo(episode)
    val playerFailure = when {
        playback.phase != AnimePlayerPhase.ERROR && playback.error == null -> null
        detail?.isLocalVideo == true -> "请检查文件是否可读、设备是否支持该格式。重新选择原文件可接回进度。"
        renewableShare -> "可重新获取夸克原文件的播放地址，无需再次转存。"
        failureSource == CLOUD_SHARE_SOURCE -> "分享视频无法播放。请重新打开分享，选择本集文件。"
        failureSource == CLOUD_SOURCE -> "可重新获取当前文件的播放地址，或为本集选择其他网盘文件。"
        else -> playback.error ?: "播放器未能准备视频，请重试或选择其他来源。"
    }
    val playbackSource = currentOption?.sourceName ?: if (!showingCurrentPlayback) null else
        series?.original?.let { row -> listOf("离线", row.sourceName, row.edition)
            .filter { it.isNotBlank() }.distinct().joinToString(" · ") } ?: "本机视频"
    val incident = target?.failure ?: playerFailure?.let { message -> currentOption?.let {
        AnimePlaybackFailure(it.sourceId, it.sourceName, "播放视频", message)
    } }
    val error = incident?.reason ?: resolutionError ?: playerFailure
    val failure = error?.let { listOfNotNull(it, state.playbackRecoveryStopReason).joinToString("\n") }
    // Retrying a failed lookup is useful even before any source has delivered a line.
    val canRetry = episode != null || playback.phase == AnimePlayerPhase.ERROR
    val focus = remember { FocusRequester() }
    val chromeFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val watchingFocus = remember { FocusRequester() }
    val timeFocus = remember { FocusRequester() }
    val browseFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val windowInfo = LocalWindowInfo.current
    val touchExploration = LocalTouchExplorationEnabled.current
    var videoWorkspaceFocused by remember { mutableStateOf(false) }
    var playerContainsFocus by remember { mutableStateOf(false) }
    var assignedInitialFocus by remember { mutableStateOf(false) }
    val mouseVideoBounds = remember { mutableStateOf(Rect.Zero) }
    var controlsVisible by remember { mutableStateOf(true) }
    var desktopChromeHidden by remember { mutableStateOf(false) }
    var interactionEpoch by remember { mutableIntStateOf(0) }
    var chromeContacts by remember { mutableIntStateOf(0) }
    val onChromeContact: (Boolean) -> Unit = remember {
        { pressed ->
            chromeContacts += if (pressed) 1 else -1
            if (pressed) {
                if (desktop) { desktopChromeHidden = false; interactionEpoch++ }
                controlsVisible = true
            }
        }
    }
    var readingsHeld by remember { mutableStateOf(false) }
    var effectsHeld by remember { mutableStateOf(false) }
    var speedHeld by remember { mutableStateOf(false) }
    var volumeHeld by remember { mutableStateOf(false) }
    var headerFocused by remember { mutableStateOf(false) }
    var transportFocused by remember { mutableStateOf(false) }
    var centerFocused by remember { mutableStateOf(false) }
    var readingsFocused by remember { mutableStateOf(false) }
    var focusChromeOnReveal by remember { mutableStateOf<FocusRequester?>(null) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var episodesVisible by rememberSaveable { mutableStateOf(true) }
    var watchingTab by rememberSaveable(detail?.subject?.id) { mutableIntStateOf(0) }
    val episodeListState = key(detail?.subject?.id) { rememberSaveableStateHolder() }
    var watchPanelOpen by remember { mutableStateOf(false) }
    var watchPanelPresent by remember { mutableStateOf(false) }
    val episodeOwner = controller.relatedSourceVisit
    var queuedEpisode by remember(episodeOwner) { mutableStateOf<AnimeEpisode?>(null) }
    var queuedSeries by remember(episodeOwner) { mutableStateOf<AnimeOfflineSeries?>(null) }
    var queuedOriginal by remember(episodeOwner) { mutableStateOf<AnimeDownloadEntry?>(null) }
    fun selectEpisode(candidate: AnimeEpisode, owner: AnimeOfflineSeries?, original: AnimeDownloadEntry?) {
        if (controller.offlineSeries(controller.state.value) !== owner) return
        if (detail?.isLocalVideo == true) {
            controller.playAdjacentLocalVideo(candidate, episodeOwner)
            return
        }
        if (controller.keepPlayerEpisode(candidate, original)) return
        when {
            owner == null -> onEpisode(candidate)
            original == null -> onSources(candidate)
            else -> controller.playOfflineEpisode(owner, candidate, original)
        }
    }
    var queuedOrigin by remember(episodeOwner) { mutableStateOf<AnimePanelOrigin?>(null) }
    var queuedLine by remember(episodeOwner) { mutableStateOf<AnimeEpisode?>(null) }
    var readingsVisible by rememberSaveable { mutableStateOf(false) }
    var holdingFast by remember { mutableStateOf(false) }
    var settingsStart by remember { mutableStateOf(AnimePlayerPanel.GENERAL) }
    var settingsVisible by remember { mutableStateOf(false) }
    var settingsPresent by remember { mutableStateOf(false) }
    var hadBrowseVisit by remember { mutableStateOf(false) }
    val panelPresent = settingsPresent || watchPanelPresent
    val subject = detail?.subject
    // Only acknowledge the selected session. A same-episode switch deliberately keeps
    // the previous film visible, so its first frame cannot complete the pending request.
    val delivery = when {
        !state.resolving && (target?.error != null || target?.failure != null) -> AnimeEpisodeDelivery.FAILED
        state.pendingPlayback != null -> AnimeEpisodeDelivery.CONFIRM
        state.resolving || target != null -> when {
            keepingCurrentVideo || recoveryRequested -> AnimeEpisodeDelivery.SWITCHING
            state.autoMatching -> AnimeEpisodeDelivery.SEARCHING
            else -> AnimeEpisodeDelivery.OPENING
        }
        failure != null -> AnimeEpisodeDelivery.FAILED
        !showingCurrentPlayback || episode == null || episode.subjectId != subject?.id ||
            episode.id != playback.episodeId -> null
        playback.ended -> AnimeEpisodeDelivery.ENDED
        playback.phase == AnimePlayerPhase.OPENING || awaitingVideo -> AnimeEpisodeDelivery.OPENING
        playback.phase != AnimePlayerPhase.READY -> null
        playback.hasVideoTracks == false -> AnimeEpisodeDelivery.AUDIO
        playback.isBuffering -> AnimeEpisodeDelivery.BUFFERING
        playback.playbackSuppressed -> null
        !player.state.value.let { playback.owns(it) && controller.ownsVideoReadout(episode.subjectId, it, includePaused = true) } -> null
        playback.firstFrameRendered == true -> AnimeEpisodeDelivery.FRAME
        else -> AnimeEpisodeDelivery.READY
    }
    val ready = delivery == AnimeEpisodeDelivery.FRAME || delivery == AnimeEpisodeDelivery.READY
    val media = AnimeOpenedMedia(subject?.id, playback.sessionGeneration, playback.assetKey, playback.episodeId)
    var timeJump by remember(player, media, episodeOwner, state.libraryRestoreEpoch) { mutableStateOf<AnimeTimeJump?>(null) }
    var timeReturn by remember(player, media, episodeOwner, state.libraryRestoreEpoch) { mutableStateOf<FocusRequester?>(null) }
    fun panelOrigin() = AnimePanelOrigin(media, state.selectedEpisodeId, target)
    fun selectShown(candidate: AnimeEpisode, sources: Boolean = false) {
        val screen = controller.state.value
        if (!active || obscured || controller.relatedSourceVisit != episodeOwner ||
            !panelOrigin().matches(screen, player.state.value) ||
            screen.detail?.episodes?.singleOrNull { it.id == candidate.id } != candidate) return
        if (sources) onSources(candidate) else selectEpisode(candidate, series, local?.get(candidate.id))
    }
    // Remember the last accepted media across a lookup. Cancellation, buffering and
    // ordinary seeks can all return to that same open session without a second receipt.
    var acknowledged by remember(player) { mutableStateOf<AnimeOpenedMedia?>(if (ready) media else null) }
    val showingArrival = remember(player, media) { mutableStateOf(false) }
    val showArrivalHere = active && videoAttached && !obscured && !locked && !playback.inPictureInPicture
    LaunchedEffect(player, media, ready, showArrivalHere) {
        if (!ready || acknowledged == media) return@LaunchedEffect
        acknowledged = media
        if (!showArrivalHere) return@LaunchedEffect
        showingArrival.value = true
        try { delay(1_650L) } finally { showingArrival.value = false }
    }
    val essentialControls = blockingResolution || failure != null || awaitingVideo ||
        playback.phase != AnimePlayerPhase.READY || obscured || panelPresent || touchExploration
    val requiredControls = essentialControls || keepingCurrentVideo || showingArrival.value ||
        !desktop && (!playback.playWhenReady || state.notice != null)
    val chromeHasFocus = headerFocused || transportFocused || centerFocused || readingsFocused
    val latestChromeFocus by rememberUpdatedState(chromeHasFocus)
    val keyboardFocus = if (desktop) LocalDesktopKeyboardFocus.current?.value == true
        else LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val focusKeepsControls = chromeHasFocus && keyboardFocus
    val heldTools = readingsHeld || effectsHeld || speedHeld || volumeHeld || timeJump != null
    val forceControls = requiredControls || chromeContacts > 0 || focusKeepsControls || heldTools
    val latestForceControls by rememberUpdatedState(forceControls)
    val showChrome = !playback.inPictureInPicture && !panelPresent && !(obscured && headerOverVideo) && (!locked || touchExploration) &&
        (if (desktopChromeHidden) essentialControls else controlsVisible || forceControls)
    val motion = LocalMotionEnabled.current
    val reveal = animateFloatAsState(if (showChrome) 1f else 0f,
        if (!motion) snap() else if (showChrome) spring(MangaMotion.PressDamping, MangaMotion.PressStiffness)
        else spring(MangaMotion.NavigationDamping, MangaMotion.PressStiffness),
        label = "anime-player-controls")
    // Only the small chrome layers observe the spring on each frame. Native video and its
    // sampling source need to know only when those layers actually mount or leave.
    val stillRevealed by remember(reveal) { derivedStateOf { reveal.value > .001f } }
    val chromeMounted = !playback.inPictureInPicture && (showChrome || motion && stillRevealed)
    fun chromeOpacity() = if (motion) reveal.value.coerceIn(0f, 1f) else if (showChrome) 1f else 0f
    val feedbackNotice = remember(player, playback.sessionGeneration, playback.assetKey, playback.episodeId) {
        mutableStateOf<AnimePlayerCue?>(null)
    }
    var lastDesktopSeek by remember(feedbackNotice) { mutableStateOf<AnimePlayerCue.Seek?>(null) }
    var lastSeek by remember(player, media, episodeOwner) { mutableStateOf<AnimeSeekReturn?>(null) }
    val returnPoint = lastSeek?.takeIf {
        it.large && it.timeline == playback.timelineGeneration && target == null && !state.resolving &&
            state.pendingPlayback == null && showingCurrentPlayback && failure == null
    }
    var returnFocused by remember(player, media) { mutableStateOf(false) }
    var undoPressed by remember(returnPoint, active, panelPresent, obscured, windowInfo.isWindowFocused) { mutableStateOf(false) }
    var adjacentPressed by remember(media, episodeOwner, active, panelPresent, obscured, windowInfo.isWindowFocused,
        playback.timelineGeneration, locked, state.resolving, state.pendingPlayback, target) {
        mutableStateOf<AnimeEpisode?>(null)
    }
    var heldArrow by remember(feedbackNotice) { mutableStateOf<Key?>(null) }
    var lastArrowStep by remember(feedbackNotice) { mutableLongStateOf(0L) }
    val touchFeedback = rememberFeelFeedback()
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val safeInsets = screenFitContentInsets()
    val insetPadding = safeInsets.asPaddingValues()
    val topInset = insetPadding.calculateTopPadding()
    val bottomInset = insetPadding.calculateBottomPadding()
    val horizontalInsets = insetPadding.calculateLeftPadding(LayoutDirection.Ltr) +
        insetPadding.calculateRightPadding(LayoutDirection.Ltr)
    var headerHeight by remember(density, topInset) { mutableStateOf(56.dp + topInset) }
    var footerHeight by remember(density) { mutableStateOf(56.dp) }
    val canControl = showingCurrentPlayback && !blockingResolution && failure == null &&
        (playback.phase == AnimePlayerPhase.READY || playback.ended)
    val hoverEnabled = active && !locked && !obscured && !panelPresent && !playback.inPictureInPicture
    val chromeInputActive = hoverEnabled && (!desktop || windowInfo.isWindowFocused)
    val desktopMouseActivity = desktop && chromeInputActive
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState = lifecycle.currentStateAsState().value
    val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    var findEpisodes by remember(media, episodeOwner, active, resumed, obscured, locked) { mutableStateOf(false) }
    val stableMedia = canControl && hoverEnabled && videoAttached && target == null && !state.resolving &&
        state.pendingPlayback == null && lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val seekable = stableMedia && resumed && windowInfo.isWindowFocused && timeJump == null
    val timelineInteractive = seekable && showChrome
    val seekEdit = remember(player, media, episodeOwner, playback.timelineGeneration, fullscreen, timelineInteractive) {
        AnimeTimelineEdit()
    }
    val scrubbing by remember(seekEdit) { derivedStateOf { seekEdit.busy } }
    var cancelledWithEscape by remember(media, active, panelPresent, windowInfo.isWindowFocused) { mutableStateOf(false) }
    val holdReturn = returnFocused || touchExploration || !seekable || playback.isBuffering ||
        scrubbing || undoPressed || chromeContacts > 0
    LaunchedEffect(lastSeek, holdReturn) {
        val pending = lastSeek ?: return@LaunchedEffect
        if (pending.large && holdReturn) return@LaunchedEffect
        delay(if (pending.large) 12_000L else 1_500L)
        if (lastSeek === pending) lastSeek = null
    }
    var remoteKey by remember(media, active, panelPresent, obscured, resumed, windowInfo.isWindowFocused,
        videoWorkspaceFocused, episodeOwner) {
        mutableStateOf<Key?>(null)
    }
    if (desktop && active) LocalWindowFullscreen.current?.onPlaybackTitleChange?.let { update ->
        val windowTitle = remember(showingCurrentPlayback, subject?.id, subject?.title, playback.episodeId, activeEpisode) {
            if (showingCurrentPlayback && subject != null && activeEpisode != null &&
                activeEpisode.subjectId == subject.id && activeEpisode.id == playback.episodeId) {
                val work = subject.title.substringBefore('\n').trim()
                val episodeLabel = animeEpisodeLabel(activeEpisode).substringBefore('\n').trim()
                val shortLabel = if (episodeLabel.length > 44) episodeLabel.take(43) + "…" else episodeLabel
                work.takeIf { it.isNotEmpty() }?.let {
                    listOf(it, shortLabel).filter(String::isNotEmpty).distinct().joinToString(" · ")
                }
            } else null
        }
        DesktopAnimeWindowTitle(update, windowTitle)
    }
    val opening = playback.phase == AnimePlayerPhase.IDLE || playback.phase == AnimePlayerPhase.OPENING || awaitingVideo
    val showStage = blockingResolution || failure != null || opening
    val showArtwork = showStage && !recoveringHere && subject?.coverUrl?.isNotBlank() == true &&
        !(playback.firstFrameRendered == true && playback.episodeId == episode?.id) && !playback.inPictureInPicture
    val posterLoaded = remember(player, subject?.id, subject?.coverUrl, episode?.id) { mutableStateOf(false) }
    val revealFrame = motion && posterLoaded.value && showingCurrentPlayback && !showStage && !recoveringHere &&
        !playback.inPictureInPicture && (playback.firstFrameRendered == true || playback.canSourceVideoGlass)
    val posterOpacity = key(player, subject?.id, subject?.coverUrl, episode?.id) {
        animateFloatAsState(if (showArtwork) 1f else 0f,
            if (revealFrame) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
            label = "anime-artwork-to-frame")
    }
    val posterVisible by remember(posterOpacity) { derivedStateOf { posterOpacity.value > .001f } }
    val keepPoster = showArtwork || revealFrame && posterVisible
    val posterSource = if (keepPoster && subject != null) animePosterSourceId(subject) else null
    val posterLayer = if (keepPoster) key(subject?.id, subject?.coverUrl, episode?.id, posterSource) { rememberHazeState() } else null
    val glassAccessibility = LocalGlassAccessibilitySettings.current
    val artwork = posterLayer?.takeIf { showArtwork && active && posterLoaded.value &&
        !glassAccessibility.reduceTransparency && !glassAccessibility.increaseContrast }
    val windowsDockRenderer = LocalWindowsVideoDock.current
    // Desktop has no firstFrameRendered acknowledgement. Use its current libmpv decoder
    // observations to admit the live Canvas, not a CPU snapshot or a synthetic frame.
    val glassOverlay = desktop && panelPresent && headerOverVideo
    val videoDockSource = if (windowsDockRenderer && active && !obscured && !locked &&
        (glassOverlay || !panelPresent && chromeMounted) && !showStage && showingCurrentPlayback && canControl && playback.canSourceVideoGlass &&
        playback.assetKey != null && playback.episodeId != null &&
        !glassAccessibility.reduceTransparency && !glassAccessibility.increaseContrast) {
        key(player, playback.sessionGeneration, playback.timelineGeneration, playback.assetKey, playback.episodeId) {
            val haze = rememberHazeState()
            remember(haze) {
                AnimeVideoGlassSource(haze, player, playback.sessionGeneration, playback.timelineGeneration,
                    playback.assetKey, playback.episodeId)
            }
        }
    } else null
    val controlBackdrop = videoDockSource?.haze ?: artwork
    fun interact() {
        desktopChromeHidden = false
        controlsVisible = true
        interactionEpoch++
    }
    fun hideControls() {
        if (desktop && latestChromeFocus && windowInfo.isWindowFocused) focus.requestFocus()
        controlsVisible = false
    }
    fun toggleDesktopControls() {
        if (!showChrome) interact()
        else if (!essentialControls && chromeContacts == 0 && !heldTools && !scrubbing) {
            focusChromeOnReveal = null
            desktopChromeHidden = true
            hideControls()
        }
    }
    val desktopNotice = state.notice.takeIf { desktop }
    LaunchedEffect(resumeOffer, handoff, desktopNotice, hoverEnabled) {
        if ((resumeOffer != null || handoff != null || desktopNotice != null) && hoverEnabled) interact()
    }
    fun browseBack(): Boolean {
        val visit = browseVisit?.takeIf { active && it.subjectId == subject?.id } ?: return false
        if (!visit.returnToResults()) onBrowseClose(visit)
        interact()
        return true
    }
    fun showSources() { interact(); onSources(episode) }
    fun retryShown() {
        val screen = controller.state.value
        if (!active || obscured || controller.relatedSourceVisit != episodeOwner ||
            !panelOrigin().matches(screen, player.state.value) || screen.resolving ||
            screen.playbackTarget !== target || screen.selectedPlaybackOption != state.selectedPlaybackOption) return
        onRetry()
    }
    fun showCloudFiles() {
        val shown = episode ?: return
        val screen = controller.state.value
        if (!active || obscured || controller.relatedSourceVisit != episodeOwner ||
            !panelOrigin().matches(screen, player.state.value) || screen.resolving) return
        val current = screen.detail?.episodes?.singleOrNull {
            it.id == shown.id && it.subjectId == shown.subjectId
        } ?: return
        interact()
        onCloudSources(current)
    }
    fun openSettings(start: AnimePlayerPanel) {
        settingsStart = start
        interact()
        if (desktop || headerFocused || transportFocused) focusChromeOnReveal = settingsFocus
        settingsPresent = true
        settingsVisible = true
    }
    fun showSettings() = openSettings(AnimePlayerPanel.GENERAL)
    fun showSubtitles() {
        val live = player.state.value
        if (chromeInputActive && panelOrigin().matches(controller.state.value, live) &&
            (controller.subtitleChoice.value != null || live.tracks.any { it.kind == AnimeTrackKind.SUBTITLE }) &&
            AnimePlayerCapability.SUBTITLE_TRACKS in live.capabilities) openSettings(AnimePlayerPanel.SUBTITLES)
    }
    fun toggleFullscreen() { interact(); onFullscreenChange(!fullscreen) }
    fun openWatching() {
        queuedEpisode = null
        queuedLine = null
        queuedOrigin = null
        queuedSeries = null
        queuedOriginal = null
        if (desktop || transportFocused) focusChromeOnReveal = watchingFocus
        watchPanelPresent = true
        watchPanelOpen = true
        interact()
    }
    fun ownsSeek(live: AnimePlayerState, dialog: AnimeTimeJump? = null): Boolean {
        val screen = controller.state.value
        // A modal edit has its own focused window. Never relax the parent focus check
        // for a pointer release, transport shortcut or an obsolete confirmation.
        val ownsInput = if (dialog == null) seekable && windowInfo.isWindowFocused && timeJump == null
            else stableMedia && timeJump === dialog && dialog.owns(live) && playback.owns(live)
        val minimumState = if (dialog == null) Lifecycle.State.RESUMED else Lifecycle.State.STARTED
        return ownsInput && lifecycle.currentState.isAtLeast(minimumState) &&
            controller.relatedSourceVisit == episodeOwner && screen.libraryRestoreEpoch == state.libraryRestoreEpoch &&
            controller.playbackPresentation.value == AnimePlaybackPresentation.FULL &&
            subject != null && screen.detail?.subject?.id == subject.id && screen.selectedEpisodeId == live.episodeId &&
            playback.sameMedia(live) && !screen.resolving && screen.pendingPlayback == null && screen.playbackTarget == null &&
            !live.inPictureInPicture && live.error == null && (live.phase == AnimePlayerPhase.READY || live.ended)
    }
    fun openTimeJump(shortcut: Boolean) {
        val live = player.state.value
        if (seekEdit.busy || !ownsSeek(live) || !playback.owns(live) || live.durationMs <= 0L || live.awaitingSeek) return
        timeReturn = if (shortcut) focus else if (keyboardFocus && !touchExploration) timeFocus else null
        timeJump = AnimeTimeJump(live)
        interact()
    }
    fun dismissTimeJump() {
        if (timeJump == null) return
        timeJump = null
        if (stableMedia) {
            focusChromeOnReveal = timeReturn
            interact()
        }
        timeReturn = null
    }
    if (timeJump != null) {
        val request = timeJump
        val valid by remember(observations, request) { derivedStateOf { request?.owns(observations.value) == true } }
        if (!stableMedia || !valid) SideEffect { if (timeJump === request) dismissTimeJump() }
    }
    fun movePlayhead(current: AnimePlayerState, origin: Long, destination: Long, forward: Boolean?, point: Offset?,
        dragStart: Long = origin, returning: Boolean = false, dialog: AnimeTimeJump? = null) {
        if (!ownsSeek(current, dialog) || current !== player.state.value) return
        val difference = destination - origin
        if (difference != 0L) player.seekTo(destination)
        val after = player.state.value
        if (!playback.sameMedia(after) || after.phase == AnimePlayerPhase.ERROR || after.error != null) return
        val now = monotonicTimeMillis()
        val expected = if (difference == 0L) current.timelineGeneration else current.timelineGeneration + 1L
        if (!returning && difference != 0L && after.timelineGeneration == expected &&
            after.lastUserSeekPositionMs == destination && current.durationMs > 0L) {
            // Repeated taps and a quick precision correction return to the start of the journey.
            val prior = lastSeek?.takeIf { it.owns(current) && (now - it.at in 0L..1_300L ||
                it.large && abs(destination - dragStart) < largeSeekMs) }
            lastSeek = AnimeSeekReturn(prior?.origin ?: dragStart.coerceIn(0L, current.durationMs), destination, expected, now)
        }
        // Direct timeline edits already show their target under the pointer.
        if (desktop || forward != null || returning) {
            val previous = feedbackNotice.value as? AnimePlayerCue.Seek
            val distance = if (forward != null && difference != 0L && previous != null &&
                previous.forward == forward && previous.canContinue(current.timelineGeneration, now))
                previous.distanceMs + difference else difference
            val cue = AnimePlayerCue.Seek(destination, forward, distance, atLimit = difference == 0L && forward != null,
                point = point, inputTimeline = playback.timelineGeneration, requestedTimeline = expected,
                acceptedTimeline = after.timelineGeneration.takeIf { it == expected }, inputTime = now)
            if (desktop) lastDesktopSeek = cue
            feedbackNotice.value = cue.takeIf {
                forward != null || returning && after.timelineGeneration == expected && after.lastUserSeekPositionMs == destination
            }
        }
        interact()
    }
    fun acceptResume(offer: AnimeResumeOffer) {
        val current = player.state.value
        if (!ownsSeek(current) || !playback.owns(current) || seekEdit.busy) return
        controller.resumeAtOfferedPosition(offer)
        val after = player.state.value
        if (playback.sameMedia(after) && after.timelineGeneration == current.timelineGeneration + 1 &&
            after.lastUserSeekPositionMs == offer.positionMs && after.phase != AnimePlayerPhase.ERROR) {
            lastSeek = AnimeSeekReturn(current.positionMs, offer.positionMs, after.timelineGeneration, monotonicTimeMillis())
            interact()
        }
    }
    fun chooseHandoff(offer: AnimeHandoffOffer, action: AnimeHandoffAction) {
        val current = player.state.value
        if (!ownsSeek(current) || !playback.owns(current) || seekEdit.busy || !showChrome) return
        controller.chooseHandoff(offer, current, action)
        val after = player.state.value
        val targetMs = offer.positionMs
        if (action == AnimeHandoffAction.SEEK && targetMs != null && playback.sameMedia(after) &&
            after.timelineGeneration == current.timelineGeneration + 1 &&
            after.lastUserSeekPositionMs == targetMs && after.phase != AnimePlayerPhase.ERROR)
            lastSeek = AnimeSeekReturn(current.positionMs, targetMs, after.timelineGeneration, monotonicTimeMillis())
        interact()
    }
    fun returnFromSeek(point: AnimeSeekReturn) {
        val live = player.state.value
        if (point !== lastSeek || !ownsSeek(live) || !point.owns(live) || !playback.owns(live) || seekEdit.busy) return
        lastSeek = null
        if (returnFocused) runCatching { focus.requestFocus() }
        feedbackNotice.value = null
        movePlayhead(live, live.positionMs, point.origin, null, null, returning = true)
    }
    fun jump(current: AnimePlayerState, delta: Long, point: Offset?, keyRepeat: Boolean = false) {
        val previous = feedbackNotice.value as? AnimePlayerCue.Seek
        val limit = if (delta > 0L) current.durationMs else 0L
        val last = lastDesktopSeek
        val sameLimit = desktop && last != null && last.acceptedTimeline == current.timelineGeneration &&
            last.forward == (delta > 0L) && last.positionMs == limit
        // A held arrow at the head must not restart the decoder for each subsecond clock tick.
        // A new tap still acts on the exact live position; holding acts again once a second is visible.
        if (keyRepeat && sameLimit && abs(current.positionMs - limit) < 1_000L &&
            (current.positionMs == limit || current.isPlaying && !current.playbackSuppressed)) return
        val origin = if (desktop && !sameLimit && previous != null &&
            previous.canContinue(current.timelineGeneration, monotonicTimeMillis())) previous.positionMs else current.positionMs
        val requested = (origin + delta).coerceAtLeast(0L)
        val destination = if (current.durationMs > 0L) requested.coerceAtMost(current.durationMs) else requested
        movePlayhead(current, origin, destination, delta > 0L, point)
    }
    fun ownsPlaybackInput(owner: AnimePlaybackChrome, live: AnimePlayerState): Boolean {
        if (!desktop) return owner.owns(live)
        val screen = controller.state.value
        if (!owner.sameMedia(live) || screen.selectedEpisodeId != live.episodeId ||
            screen.playbackTarget?.episode?.let { it.id != live.episodeId } == true) return false
        if (owner.owns(live)) return true
        // Pause or mute may replace the visual receipt before Compose has drawn our seek.
        val last = lastDesktopSeek ?: return false
        return screen.playbackTarget == null && !screen.resolving && screen.pendingPlayback == null &&
            last.ownsInput(owner.timelineGeneration, live.timelineGeneration, monotonicTimeMillis())
    }
    fun chooseAdjacent(candidate: AnimeEpisode): Boolean {
        val live = player.state.value
        val screen = controller.state.value
        val owner = screen.detail ?: return false
        if (!ownsSeek(live) || !playback.owns(live) || seekEdit.busy || owner.subject.id != candidate.subjectId) return false
        val siblings = owner.episodes.filter { it.subjectId == owner.subject.id && it.kind == candidate.kind }
        val current = siblings.indexOfFirst { it.id == live.episodeId }
        val neighbor = if (current < 0) null else when (candidate.id) {
            previous?.id -> siblings.getOrNull(current - 1)
            next?.id -> siblings.getOrNull(current + 1)
            else -> null
        }
        if (neighbor == null || neighbor != candidate) return false
        interact()
        selectShown(neighbor)
        return true
    }
    fun seek(delta: Long, keyRepeat: Boolean = false) {
        val current = player.state.value
        if (!ownsSeek(current) || seekEdit.busy || !ownsPlaybackInput(playback, current) || current.durationMs <= 0L) return
        jump(current, delta, null, keyRepeat)
    }
    var audibleVolume by remember(player) { mutableFloatStateOf(1f) }
    fun changeVolume(requested: Float?, showReceipt: Boolean, fromPopup: Boolean = false): Boolean {
        val live = player.state.value
        if (!desktop || !active || locked || obscured || panelPresent || (!fromPopup && !windowInfo.isWindowFocused) ||
            live.inPictureInPicture || !canControl || !ownsPlaybackInput(playback, live) ||
            live.phase != AnimePlayerPhase.READY && !live.ended ||
            AnimePlayerCapability.VOLUME !in live.capabilities) return false
        val level = requested?.coerceIn(0f, 1f) ?: if (live.volume > 0f) 0f else audibleVolume
        if (level != live.volume) {
            if (level == 0f && live.volume > 0f) audibleVolume = live.volume
            player.setVolume(level)
        }
        val after = player.state.value
        if (showReceipt && playback.sameMedia(after) && after.phase != AnimePlayerPhase.ERROR &&
            (after.volume == level || after.notice == null && after.error == null))
            feedbackNotice.value = AnimePlayerCue.Volume((level * 100f).roundToInt())
        else if (feedbackNotice.value is AnimePlayerCue.Volume) feedbackNotice.value = null
        return true
    }
    fun toggle(showCue: Boolean = false): Boolean {
        val current = player.state.value
        if (!canControl || !ownsPlaybackInput(playback, current) || current.phase != AnimePlayerPhase.READY && !current.ended) return false
        interact()
        val resume = current.ended || !current.playWhenReady
        if (resume) player.play() else player.pause()
        val after = player.state.value
        if (showCue && desktop && playback.sameMedia(after) && after.phase != AnimePlayerPhase.ERROR && after.error == null) {
            val generation = current.timelineGeneration + if (current.ended) 1L else 0L
            feedbackNotice.value = AnimePlayerCue.Transport(resume, current.ended, generation)
        } else if (!showCue) feedbackNotice.value = null
        return true
    }
    fun stepDesktopArrow(event: KeyEvent, seekArrow: Boolean, fromPopup: Boolean = false): Boolean {
        if (event.type == KeyEventType.KeyDown) {
            val now = monotonicTimeMillis()
            val repeated = heldArrow == event.key
            if (!repeated || now - lastArrowStep >= (if (seekArrow) 240L else 95L)) {
                heldArrow = event.key
                lastArrowStep = now
                if (seekArrow) seek(controller.playbackSeekDelta(forward = event.key == Key.DirectionRight), keyRepeat = repeated)
                else {
                    val level = player.state.value.volume + if (event.key == Key.DirectionUp) .05f else -.05f
                    if (changeVolume(level, showReceipt = true, fromPopup = fromPopup)) interact()
                }
            }
        } else if (event.type == KeyEventType.KeyUp && heldArrow == event.key) heldArrow = null
        return true
    }
    fun desktopTransportShortcut(event: KeyEvent, fromPopup: Boolean = false): Boolean {
        if (!desktop || !hoverEnabled || !canControl || event.isCtrlPressed || event.isAltPressed ||
            event.isMetaPressed || event.isShiftPressed) return false
        return when (event.key) {
            Key.Spacebar -> {
                if (event.type == KeyEventType.KeyDown) remoteKey = event.key
                else if (event.type == KeyEventType.KeyUp && remoteKey == event.key) {
                    remoteKey = null
                    toggle(showCue = true)
                }
                true
            }
            Key.DirectionLeft, Key.DirectionRight -> playback.hasTimeline && stepDesktopArrow(event, seekArrow = true)
            Key.DirectionUp, Key.DirectionDown ->
                playback.supportsVolume && stepDesktopArrow(event, seekArrow = false, fromPopup = fromPopup)
            else -> false
        }
    }
    LaunchedEffect(active, windowInfo.isWindowFocused, panelPresent, obscured, browseVisit, touchExploration) {
        if (assignedInitialFocus || !active || !windowInfo.isWindowFocused || panelPresent || obscured ||
            browseVisit != null || playback.inPictureInPicture || touchExploration) return@LaunchedEffect
        // Panel dismissal has its own return target. Later pointer motion never claims keyboard focus.
        assignedInitialFocus = true
        if (!playerContainsFocus && focusChromeOnReveal == null) focus.requestFocus()
    }
    LaunchedEffect(fullscreen) {
        desktopChromeHidden = false
        controlsVisible = true
        if (!fullscreen) locked = false
    }
    LaunchedEffect(playback.sessionGeneration, playback.assetKey) {
        if (desktop) interact()
    }
    LaunchedEffect(touchExploration) {
        if (touchExploration) { locked = false; controlsVisible = true }
    }
    LaunchedEffect(canControl) { if (!canControl) { transportFocused = false; centerFocused = false } }
    LaunchedEffect(playback.inPictureInPicture, active) {
        if (playback.inPictureInPicture || !active) {
            settingsVisible = false
            queuedEpisode = null
            queuedLine = null
            queuedOrigin = null
            queuedSeries = null
            queuedOriginal = null
            watchPanelOpen = false
            locked = false
            if (playback.inPictureInPicture) {
                settingsPresent = false
                watchPanelPresent = false
                focusChromeOnReveal = null
            }
        }
    }
    MotionBackHandler(active && locked && !obscured, state = null, onBack = { locked = false; interact() })
    MotionBackHandler(timelineInteractive && scrubbing, state = null, onBack = {
        seekEdit.cancel()
        interact()
    })
    LaunchedEffect(controlsVisible, forceControls, interactionEpoch, active, scrubbing) {
        if (active && controlsVisible && !forceControls && !scrubbing) {
            val lastInteraction = interactionEpoch
            delay(3_500L)
            if (controlsVisible && interactionEpoch == lastInteraction && chromeContacts == 0 && !latestForceControls)
                hideControls()
        }
    }
    val requestsLandscape = active && fullscreen && !playback.inPictureInPicture
    val reportFullscreenOrientation by rememberUpdatedState(onFullscreenOrientationChange)
    DisposableEffect(requestsLandscape) {
        if (requestsLandscape) reportFullscreenOrientation(true)
        onDispose { if (requestsLandscape) reportFullscreenOrientation(false) }
    }
    // This shared window policy restores the previous flags on UI disposal without stopping playback.
    if (active) ReaderWindow(
        keepScreenOn = state.resolving || playback.playWhenReady &&
            playback.phase in listOf(AnimePlayerPhase.OPENING, AnimePlayerPhase.READY),
        controlsVisible = !fillVideo || showChrome || panelPresent || obscured,
        lightChrome = !headerOverVideo && colors.background.luminance() > .5f,
    )
    val videoColors = colors.copy(
        background = Color(0xFF101014), surface = Color(0xFF1C1D23),
        onSurface = Color(0xFFFAF8FF), onSurfaceVariant = Color(0xFFC6C1CD),
        primary = Color(0xFFF5EEFF), onPrimary = Color(0xFF241C31), outline = Color.White.copy(alpha = .30f),
        inverseSurface = Color(0xFFF5EEFF), inverseOnSurface = Color(0xFF241C31),
    )
    val windowGlass = LocalDesktopLiveGlass.current && !fullscreen && !playback.inPictureInPicture
    CompositionLocalProvider(LocalContentColor provides colors.onSurface, LocalDesktopTooltipOverMedia provides desktop) {
        BoxWithConstraints(modifier.fillMaxSize().background(
            if (windowGlass) Color.Transparent else if (headerOverVideo) videoColors.background else colors.surface)
            .focusRequester(focus)
            .onFocusChanged {
                playerContainsFocus = it.hasFocus
                videoWorkspaceFocused = it.isFocused
                if (!it.hasFocus) { heldArrow = null; adjacentPressed = null; undoPressed = false; remoteKey = null }
            }
            .onPreviewKeyEvent { event ->
                if (timeJump != null) return@onPreviewKeyEvent false
                if (seekEdit.consumeCancelledKey(event.key, released = event.type == KeyEventType.KeyUp))
                    return@onPreviewKeyEvent true
                if (event.key == Key.Escape && (cancelledWithEscape || timelineInteractive && seekEdit.busy)) {
                    if (event.type == KeyEventType.KeyDown && !cancelledWithEscape) {
                        cancelledWithEscape = true
                        seekEdit.cancel()
                        interact()
                    } else if (event.type == KeyEventType.KeyUp) {
                        if (seekEdit.busy) seekEdit.cancel()
                        cancelledWithEscape = false
                    }
                    return@onPreviewKeyEvent true
                }
                val ownsVideoKeys = videoWorkspaceFocused || chromeHasFocus
                val ownsDesktopKeys = desktopMouseActivity && ownsVideoKeys
                // A focused slider owns its small increments. Space activates the focused
                // button instead of toggling playback behind it.
                if (ownsDesktopKeys && videoWorkspaceFocused && desktopTransportShortcut(event))
                    return@onPreviewKeyEvent true
                if (ownsDesktopKeys && videoWorkspaceFocused && !scrubbing && resumed &&
                    event.key == Key.F && (event.isCtrlPressed || remoteKey == Key.F) &&
                    !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed &&
                    detail != null && !detail.isLocalVideo && detail.episodes.size > 1) {
                    if (event.type == KeyEventType.KeyDown) remoteKey = Key.F
                    else if (event.type == KeyEventType.KeyUp && remoteKey == Key.F) {
                        remoteKey = null
                        if (controller.relatedSourceVisit == episodeOwner &&
                            controller.state.value.detail?.subject?.id == detail.subject.id) {
                            watchingTab = 0
                            findEpisodes = true
                            interact()
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                // Shortcuts belong to the focused video, never to an episode search or a field in another pane.
                if (ownsDesktopKeys && videoWorkspaceFocused && !scrubbing && !event.isCtrlPressed &&
                    !event.isShiftPressed && !event.isAltPressed && !event.isMetaPressed &&
                    ((event.key == Key.T && seekable && playback.hasTimeline) ||
                        (event.key == Key.C && target == null && canControl && playback.subtitleLabel != null) ||
                        (event.key == Key.S && episode != null && detail?.isLocalVideo != true))) {
                    if (event.type == KeyEventType.KeyDown) remoteKey = event.key
                    else if (event.type == KeyEventType.KeyUp && remoteKey == event.key) {
                        remoteKey = null
                        if (event.key == Key.T) openTimeJump(shortcut = true)
                        else if (event.key == Key.C) showSubtitles()
                        else if (episode != null) selectShown(episode, sources = true)
                    }
                    return@onPreviewKeyEvent true
                }
                if (ownsDesktopKeys && returnPoint != null &&
                    (event.isCtrlPressed || undoPressed) && !event.isShiftPressed && !event.isAltPressed && !event.isMetaPressed &&
                    event.key == Key.Z) {
                    if (event.type == KeyEventType.KeyDown) undoPressed = true
                    else if (event.type == KeyEventType.KeyUp && undoPressed) {
                        undoPressed = false
                        returnFromSeek(returnPoint)
                    }
                    return@onPreviewKeyEvent true
                }
                val transportKey = !desktop && videoWorkspaceFocused && hoverEnabled &&
                    canControl && !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed
                if (transportKey && (event.key == Key.Spacebar || playback.hasTimeline &&
                    (event.key == Key.DirectionLeft || event.key == Key.DirectionRight))) {
                    if (event.type == KeyEventType.KeyDown) remoteKey = event.key
                    else if (event.type == KeyEventType.KeyUp && remoteKey == event.key) {
                        remoteKey = null
                        if (event.key == Key.Spacebar) toggle(showCue = true)
                        else seek(controller.playbackSeekDelta(forward = event.key == Key.DirectionRight))
                    }
                    return@onPreviewKeyEvent true
                }
                if (ownsDesktopKeys && !touchExploration && !event.isCtrlPressed &&
                    !event.isAltPressed && !event.isMetaPressed && event.key == Key.H) {
                    if (event.type == KeyEventType.KeyUp) toggleDesktopControls()
                    true
                } else if (hoverEnabled && ownsVideoKeys && (!desktop || ownsDesktopKeys) && event.type == KeyEventType.KeyDown &&
                    (event.key == Key.Tab || !desktop && videoWorkspaceFocused && !showChrome &&
                        (event.key == Key.DirectionUp || event.key == Key.DirectionDown))) {
                    if (desktop && showChrome) interactionEpoch++
                    if (showChrome) false else {
                        focusChromeOnReveal = chromeFocus
                        interact()
                        true
                    }
                } else false
            }
            .onKeyEvent { event ->
                // Editors and controls own both halves of a keystroke, even if
                // they only consume KeyDown and leave KeyUp unhandled.
                if (!active || timeJump != null || !(videoWorkspaceFocused || chromeHasFocus || locked && event.key == Key.Escape) ||
                    desktop && !windowInfo.isWindowFocused ||
                    event.isCtrlPressed || event.isAltPressed || event.isMetaPressed ||
                    obscured || settingsPresent || watchPanelPresent || playback.inPictureInPicture) false
                else if (desktop && !locked && canControl && !event.isShiftPressed &&
                    (event.key == Key.N || event.key == Key.P)) {
                    val neighbor = if (event.key == Key.N) next else previous
                    val pressed = adjacentPressed
                    if (event.type == KeyEventType.KeyDown && pressed == null) adjacentPressed = neighbor
                    else if (event.type == KeyEventType.KeyUp) {
                        adjacentPressed = null
                        if (pressed != null && neighbor == pressed) chooseAdjacent(pressed)
                    }
                    neighbor != null || pressed != null
                }
                else if (event.type != KeyEventType.KeyUp) false
                else if (locked) { if (event.key == Key.Escape) { locked = false; true } else false }
                else when (event.key) {
                    Key.M -> {
                        if (desktop && changeVolume(null, showReceipt = true)) { interact(); true } else false
                    }
                    Key.F -> { toggleFullscreen(); true }
                    Key.Escape -> if (fullscreen) { onFullscreenChange(false); true } else browseBack()
                    else -> false
                }
            }.revealOnMouseActivity(chromeInputActive && (desktop || fullscreen), mouseVideoBounds, ::interact).focusable()) {
            val videoTop = if (headerOverVideo) 0.dp else headerHeight
            val room = (maxHeight - videoTop - bottomInset).coerceAtLeast(1.dp)
            val desktopScale = density.fontScale.coerceAtLeast(1f)
            val widePlayer = if (desktop) maxWidth >= 820.dp * desktopScale && room >= 360.dp * desktopScale
                else maxWidth >= 680.dp
            val browseFits = desktop && active && !fillVideo && widePlayer
            val browsing = browseVisit != null && browseFits
            val browseInteractive = active && !obscured && !locked && !panelPresent
            fun openBrowse() {
                val subjectId = subject?.id ?: return
                if (!browseFits || !browseInteractive) return
                val live = player.state.value
                if (!playback.owns(live)) return
                if (browsing && browseVisit != null) browseVisit.focusSearch()
                else if (controller.ownsVideoReadout(subjectId, live, includePaused = true)) {
                    onBrowseOpen(AnimePlayerBrowseVisit(subjectId))
                }
                interact()
            }
            LaunchedEffect(browseVisit, browseFits, active) {
                if (active && browseVisit != null && !browseFits) onBrowseClose(browseVisit)
                if (active && hadBrowseVisit && browseVisit == null && browseInteractive && !fillVideo) {
                    focusChromeOnReveal = browseFocus
                    interact()
                }
                hadBrowseVisit = active && browseVisit != null
            }
            LaunchedEffect(browseRequest, active) {
                if (!active || browseRequest == 0) return@LaunchedEffect
                onBrowseRequestConsumed(browseRequest)
                openBrowse()
            }
            val sideBySide = browsing || episodesVisible && widePlayer &&
                (desktop || maxWidth >= 900.dp || maxHeight < 540.dp)
            val railWidth = if (desktop) (maxWidth * .28f).coerceIn(280.dp * desktopScale, 356.dp * desktopScale)
                else (maxWidth * .29f).coerceIn(234.dp, 340.dp)
            val videoWidth = if (fillVideo || !sideBySide) maxWidth else maxWidth - railWidth
            val inlineWatching = !browsing && !fillVideo && episodesVisible && (sideBySide || !desktop && room >= 380.dp)
            LaunchedEffect(findEpisodes, inlineWatching, watchPanelOpen, panelPresent, windowInfo.isWindowFocused) {
                if (!findEpisodes) return@LaunchedEffect
                if (!windowInfo.isWindowFocused || panelPresent && !watchPanelOpen || detail == null ||
                    detail.isLocalVideo || detail.episodes.size <= 1) findEpisodes = false
                else if (!inlineWatching && !watchPanelOpen) openWatching()
            }
            // A local episode list is self-contained. Fetch optional comments and
            // related information only when the viewer actually opens those tabs.
            val wantsInformation = detail?.isLocalVideo != true &&
                (series == null || watchingTab != 0 && (inlineWatching || watchPanelOpen))
            LaunchedEffect(controller, detail?.subject?.id, episodeOwner, active, wantsInformation, state.libraryReadUnavailable) {
                if (active && detail != null && wantsInformation && !state.libraryReadUnavailable)
                    controller.ensureDetailInformation(detail.subject.id)
            }
            LaunchedEffect(active, showChrome, focusChromeOnReveal, chromeMounted, panelPresent, obscured, windowInfo.isWindowFocused,
                playback.inPictureInPicture, inlineWatching, detail == null) {
                val destination = focusChromeOnReveal ?: return@LaunchedEffect
                if (!active || obscured || playback.inPictureInPicture) focusChromeOnReveal = null
                else if (showChrome && chromeMounted && !panelPresent && windowInfo.isWindowFocused) {
                    withFrameNanos { }
                    val targetFocus = when {
                        destination == watchingFocus && (inlineWatching || detail == null) -> chromeFocus
                        destination == browseFocus && (!browseFits || detail == null || !browseInteractive ||
                            !showingCurrentPlayback || !canControl || showStage) -> chromeFocus
                        else -> destination
                    }
                    if (!runCatching { targetFocus.requestFocus() }.getOrDefault(false))
                        runCatching { focus.requestFocus() }
                    focusChromeOnReveal = null
                }
            }
            val videoHeight = when {
                fillVideo -> maxHeight
                sideBySide || !inlineWatching -> room
                else -> minOf((videoWidth * 9f / 16f).coerceAtLeast(204.dp), room - 156.dp)
            }
            val sourceAspect = playback.fittedVideoAspect.takeIf { windowGlass }
            val frameWidth = sourceAspect?.let { minOf(videoWidth, videoHeight * it) } ?: videoWidth
            val frameHeight = sourceAspect?.let { minOf(videoHeight, videoWidth / it) } ?: videoHeight
            val frameMargin = (videoHeight - frameHeight) / 2
            val headerOverWindow = windowGlass && headerHeight > 0.dp && frameMargin >= headerHeight
            val footerOverWindow = windowGlass && footerHeight > 0.dp && frameMargin >= footerHeight
            val showCenter = !desktop && (fillVideo || sideBySide) && canControl && !playback.ended &&
                !playback.isBuffering && !awaitingVideo && playback.hasVideoTracks != false &&
                state.notice == null && playback.notice == null &&
                videoHeight >= 250.dp * density.fontScale.coerceAtLeast(1f)
            // A buffering transition can move transport buttons into the dock. Keep the
            // thumb's width and row stable until Material finishes the current gesture.
            var centerBeforePress by remember(media, videoWidth, videoHeight) { mutableStateOf(showCenter) }
            val holdingLayout = chromeContacts > 0 || scrubbing
            val centralTransport = if (holdingLayout) centerBeforePress else showCenter
            if (!holdingLayout && centerBeforePress != showCenter) SideEffect { centerBeforePress = showCenter }
            val controlsTop = videoTop + videoHeight
            val statusBottom = if (chromeMounted) footerHeight else 0.dp
            val statusTop = if (headerOverVideo && chromeMounted) headerHeight else 0.dp
            val compactStage = videoHeight - (if (headerOverVideo) headerHeight else 0.dp) - footerHeight < 108.dp
            val pointerMedia = playback
            val latestChrome by rememberUpdatedState(playback)
            val latestRequiredControls by rememberUpdatedState(requiredControls)
            val latestChromeVisible by rememberUpdatedState(showChrome)
            // One native surface keeps its composition identity through fullscreen and size changes.
            Box(Modifier.padding(top = videoTop).width(videoWidth).height(videoHeight)
                .onGloballyPositioned { mouseVideoBounds.value = it.boundsInParent() }
                .background(if (windowGlass) Color.Transparent else Color.Black).clipToBounds()
                .pointerInput(pointerMedia.sessionGeneration, pointerMedia.assetKey, episodeOwner, active, locked, fullscreen, canControl,
                    seekable,
                    state.settings.longPressSpeed, obscured, settingsPresent, watchPanelPresent, playback.inPictureInPicture) {
                    if (!active || locked || obscured || settingsPresent || watchPanelPresent || playback.inPictureInPicture) return@pointerInput
                    var accelerated = false
                    // Children consume their own buttons; blank video and passive status layers
                    // share this parent gesture instead of competing full-size sibling hit targets.
                    detectTapGestures(
                        onTap = {
                            if (!accelerated) {
                                if (desktop) {
                                    focus.requestFocus()
                                    interact()
                                } else {
                                    if (latestRequiredControls) controlsVisible = true
                                    else {
                                        val revealControls = !latestChromeVisible
                                        focusManager.clearFocus()
                                        focus.requestFocus()
                                        controlsVisible = revealControls
                                    }
                                    interactionEpoch++
                                }
                            }
                        },
                        onDoubleTap = if (desktop) null else { point ->
                            val current = player.state.value
                            if (canControl && pointerMedia.sameMedia(current) && latestChrome.owns(current) &&
                                (current.phase == AnimePlayerPhase.READY || current.ended)) {
                                val delta = controller.playbackSeekDelta(forward = point.x >= size.width / 2f)
                                jump(current, delta, Offset(point.x / size.width.coerceAtLeast(1),
                                    point.y / size.height.coerceAtLeast(1)))
                            }
                        },
                        onPress = press@{
                            accelerated = false
                            val current = player.state.value
                            val expected = latestChrome
                            if (!canControl || !pointerMedia.sameMedia(current) || !expected.owns(current) ||
                                !current.isPlaying || current.playbackSuppressed) return@press
                            val originalSpeed = current.speed
                            val heldSpeedOwner = if (platformKind == PlatformKind.ANDROID) player as? SessionAnimePlayer else null
                            val gesture = Any()
                            coroutineScope {
                                val fast = launch {
                                    delay(viewConfiguration.longPressTimeoutMillis)
                                    val live = player.state.value
                                    if (expected.owns(live) && live.isPlaying && !live.playbackSuppressed) {
                                        accelerated = true
                                        holdingFast = true
                                        if (heldSpeedOwner != null) heldSpeedOwner.beginHeldPlaybackSpeed(
                                            gesture, live, state.settings.longPressSpeed)
                                        else player.setSpeed(state.settings.longPressSpeed)
                                        if (state.settings.longPressSpeed != originalSpeed) touchFeedback.perform(FeelEvent.Threshold)
                                    }
                                }
                                try { tryAwaitRelease() }
                                finally {
                                    fast.cancel()
                                    if (accelerated) {
                                        if (heldSpeedOwner != null) heldSpeedOwner.endHeldPlaybackSpeed(gesture)
                                        else if (expected.sameMedia(player.state.value)) player.setSpeed(originalSpeed)
                                    }
                                    holdingFast = false
                                }
                            }
                        },
                    )
                }, contentAlignment = Alignment.Center) {
                if (videoAttached) CompositionLocalProvider(LocalAnimeVideoGlassSource provides videoDockSource) {
                    AnimePlayerSurface(player, Modifier.size(frameWidth, frameHeight).background(Color.Black))
                }
                if (detail?.isLocalVideo != true) AnimePlaybackObservation(observations) { current ->
                    AnimeDanmakuOverlay(controller, current, visible = playback.owns(current) &&
                        active && !obscured && (!panelPresent || headerOverVideo) && !blockingResolution && failure == null,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 12.dp))
                }
                if (posterLayer != null && subject != null) key(posterLayer) {
                    val context = LocalMangaContext.current
                    val request = remember(context, subject.coverUrl, posterSource) {
                        ImageRequest.Builder(imagePlatformContext(context))
                            .animeArtwork(subject.coverUrl, posterSource).build()
                    }
                    DisposableEffect(posterLayer, posterLoaded) { onDispose { posterLoaded.value = false } }
                    AsyncImage(request, contentDescription = null, contentScale = ContentScale.Crop,
                        onSuccess = { posterLoaded.value = true }, onError = { posterLoaded.value = false },
                        onLoading = { posterLoaded.value = false },
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = posterOpacity.value }
                            .then(if (artwork != null) Modifier.mangaHazeSource(artwork) else Modifier))
                }
                if (!playback.inPictureInPicture) Box(Modifier.fillMaxSize()
                    .padding(top = statusTop, bottom = statusBottom)
                    .motionInputGate(active && !locked && !obscured && !settingsPresent && !watchPanelPresent),
                    contentAlignment = if (recoveringHere) Alignment.BottomCenter else Alignment.Center) {
                    val status: @Composable () -> Unit = {
                        AnimeVideoStatus(
                            resolving = blockingResolution, recoveringHere = recoveringHere, autoMatching = state.autoMatching,
                            sourceName = if (target == null) playbackSource else target.sourceName,
                            failure = failure, incident = incident, playback = playback,
                            pausedInBackground = target?.pausedInBackground == true,
                            networkRetry = active && !obscured && detail?.isLocalVideo != true &&
                                (target != null || currentOption != null) && incident?.unsupported != true,
                            hasAudioAlternative = hasAudioAlternative,
                            localVideo = detail?.isLocalVideo == true,
                            nextVideoName = controller.playingLocalQueue?.file(next?.id)?.label?.substringAfterLast('/'),
                            canChooseSource = episode != null && !compactStage && detail?.isLocalVideo != true, canRetry = canRetry,
                            compact = videoHeight - statusTop - statusBottom < 196.dp,
                            next = next, nextUpcoming = nextUpcoming, nextLocal = next?.let { local?.containsKey(it.id) },
                            failureSource = failureSource, renewableShare = renewableShare, onCloudFiles = ::showCloudFiles,
                            onRetry = ::retryShown, onSources = ::showSources, onEpisode = { chooseAdjacent(it) },
                            onKeepPlayback = onKeepPlayback,
                            canKeepPlayback = playback.phase == AnimePlayerPhase.READY && (state.resolving || resolutionError != null),
                            onRestorePlayback = onRestorePlayback, canRestorePlayback = state.canRestorePlayback,
                        )
                    }
                    val audioOnly = playback.phase == AnimePlayerPhase.READY && !playback.isBuffering && playback.hasVideoTracks == false
                    if (showStage || audioOnly) {
                        AnimePlaybackSurface(artwork, Modifier.padding(horizontal = 10.dp,
                            vertical = if (recoveringHere) 8.dp else 0.dp).widthIn(max = 452.dp),
                            panel = !recoveringHere, cornerRadius = 21.dp) {
                            Box(Modifier.padding(horizontal = 6.dp, vertical = 7.dp), contentAlignment = Alignment.Center) { status() }
                        }
                    } else {
                        status()
                    }
                }
                if (holdingFast && !playback.inPictureInPicture)
                    AnimePlaybackObservation(observations) { current ->
                        if (playback.owns(current) && !current.inPictureInPicture)
                            AnimePlaybackSurface(artwork, Modifier.align(Alignment.TopCenter).padding(top = statusTop + 6.dp)) {
                                AnimeGlassLabel(animeSpeedLabel(current.speed), Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    style = MaterialTheme.typography.labelLarge)
                            }
                    }
                val readingsRoom = videoHeight - statusTop - statusBottom - 16.dp
                val readingsHeight = minOf(160.dp, if (centralTransport && chromeMounted)
                    (readingsRoom - 64.dp) * .5f else readingsRoom * .5f)
                val showVideoReadings = readingsVisible && !panelPresent && !playback.inPictureInPicture &&
                    showingCurrentPlayback && failure == null && !blockingResolution && !awaitingVideo && readingsHeight >= 44.dp
                if (showVideoReadings) {
                    AnimePlaybackObservation(observations) { current ->
                        if (!playback.owns(current) || current.inPictureInPicture) return@AnimePlaybackObservation
                        MaterialTheme(colorScheme = videoColors) {
                            AnimePlaybackStatus(current, quiet = !showChrome,
                                observing = active && !obscured && !settingsPresent && !watchPanelPresent,
                                interactive = active && showChrome && !locked && !obscured && !settingsPresent && !watchPanelPresent,
                                maximumHeight = readingsHeight,
                                onInteraction = ::interact,
                                onHoldControls = { readingsHeld = it },
                                modifier = Modifier.align(Alignment.TopStart)
                                    .padding(start = 14.dp, end = 14.dp, top = statusTop + 8.dp)
                                    .widthIn(max = 320.dp)
                                    .then(if (desktop) Modifier.onFocusChanged { readingsFocused = it.hasFocus }.focusGroup()
                                        else Modifier),
                                nextPreparation = state.nextEpisodePreparation,
                                nextPreparationEnabled = state.settings.prepareNextEpisode)
                        }
                    }
                }
                val quietFontScale = density.fontScale.coerceAtLeast(1f)
                // Optional diagnostics retain their own left-hand panel. Reserve its height on
                // smaller desktop players rather than letting the passive right label cover it.
                val resolutionTop = maxOf(statusTop, topInset) + 8.dp +
                    if (showVideoReadings && videoWidth < 630.dp * quietFontScale) readingsHeight + 4.dp else 0.dp
                val protectionTop = maxOf(statusTop, if (headerOverVideo) topInset else 0.dp) + 8.dp +
                    if (showVideoReadings && videoWidth < 690.dp * quietFontScale) readingsHeight + 4.dp else 0.dp
                val canShowProtection = active && showingCurrentPlayback && !showStage && !obscured && !panelPresent &&
                    !playback.inPictureInPicture && !holdingFast && !scrubbing && !playback.ended &&
                    playback.hasVideoTracks != false && videoHeight - protectionTop - statusBottom >= 44.dp * quietFontScale
                val protectionNotice by rememberAnimeEnhancementNotice(observations, playback.sessionGeneration,
                    playback.assetKey, playback.episodeId, canShowProtection)
                if (canShowProtection) {
                    val noticeAlignment = if (showVideoReadings && videoWidth >= 690.dp * quietFontScale)
                        Alignment.TopEnd else Alignment.TopStart
                    AnimeEnhancementNoticeChip(protectionNotice, Modifier.align(noticeAlignment)
                        .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Horizontal))
                        .padding(start = 12.dp, end = 12.dp, top = protectionTop).widthIn(max = 360.dp))
                }
                val ending by controller.endingOffer.collectAsStateWithLifecycle()
                val openingOffer by controller.openingOffer.collectAsStateWithLifecycle()
                val hold by controller.advanceHold.collectAsStateWithLifecycle()
                val held = hold == playback.sessionGeneration
                val actionRoom = videoWidth - horizontalInsets - (if (showVideoReadings &&
                    videoWidth >= 630.dp * quietFontScale) 346.dp else 0.dp)
                val canShowActions = canShowProtection && protectionNotice == null && seekable && !locked &&
                    !awaitingVideo && !playback.playbackSuppressed && actionRoom >= 220.dp * quietFontScale &&
                    (if (centralTransport && chromeMounted) readingsHeight else readingsRoom) >=
                        resolutionTop - statusTop + 48.dp * quietFontScale
                val offer = ending?.takeIf { canShowActions && subject?.id == it.subjectId &&
                    state.selectedEpisodeId == it.episodeId && playback.sessionGeneration == it.sessionGeneration &&
                    playback.timelineGeneration == it.timelineGeneration }
                val replay = openingOffer?.takeIf { canShowActions && subject?.id == it.subjectId &&
                    state.selectedEpisodeId == it.episodeId && playback.sessionGeneration == it.sessionGeneration &&
                    playback.timelineGeneration == it.timelineGeneration }
                val autoNext = consecutiveNext?.takeIf {
                    canShowActions && state.settings.autoPlayNext && !state.sleepAtEpisodeEnd &&
                        !nextUpcoming && pendingHandoff == null && offeredPosition == null
                }
                // Clock ticks only change the button text. Mount the overlay on the window boundary.
                val countdown = remember(observations, offer, autoNext, media, playback.timelineGeneration) {
                    derivedStateOf<Int?>(structuralEqualityPolicy()) {
                        if (offer == null && autoNext == null) return@derivedStateOf null
                        val live = observations.value
                        when {
                            !playback.owns(live) -> null
                            offer != null -> offer.countdown(live)
                            autoNext != null -> live.animeEndCountdown()
                            else -> null
                        }
                    }
                }
                val showEnding by remember(countdown) {
                    derivedStateOf(structuralEqualityPolicy()) { countdown.value != null }
                }
                val showOpening by remember(observations, replay) {
                    derivedStateOf(structuralEqualityPolicy()) { replay?.matches(observations.value) == true }
                }
                val nextAction = autoNext?.takeIf { showEnding && controller.canOfferAutoAdvance(playback.sessionGeneration) }
                val showCountdown = showEnding && (offer != null || nextAction != null)
                if (showCountdown || showOpening) {
                    AnimePlaybackSurface(controlBackdrop, Modifier.align(Alignment.TopEnd)
                        .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Horizontal))
                        .padding(top = resolutionTop, end = 12.dp), cornerRadius = 22.dp) {
                        if (showCountdown) AnimeBoundaryActions(countdown, nextAction, offer != null, held,
                            room = actionRoom, fontScale = quietFontScale,
                            onKeep = {
                                val live = player.state.value
                                if (offer != null && ownsSeek(live) && !seekEdit.busy && playback.owns(live))
                                    controller.keepCurrentEnding(offer)
                            },
                            onToggleAdvance = {
                                val live = player.state.value
                                if (nextAction != null && ownsSeek(live) && !seekEdit.busy && playback.owns(live) &&
                                    (controller.advanceHold.value == playback.sessionGeneration) == held)
                                    controller.holdAutoAdvance(live, !held, nextAction)
                            })
                        else if (replay != null) MotionTextButton(onClick = {
                            val live = player.state.value
                            if (controller.openingOffer.value == replay && replay.matches(live) && !seekEdit.busy &&
                                playback.owns(live) && ownsSeek(live)) movePlayhead(live, live.positionMs, 0L, null, null)
                        }, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 14.dp)) {
                            AnimeGlassLabel("已跳过片头 · 重看片头", maxLines = 1)
                        }
                    }
                } else if (desktop && protectionNotice == null && active && !locked && !obscured && !panelPresent && !holdingFast &&
                    !playback.inPictureInPicture && !showStage && showingCurrentPlayback &&
                    playback.phase == AnimePlayerPhase.READY && !playback.isBuffering && !playback.playbackSuppressed &&
                    playback.hasVideoTracks != false && videoWidth >= 200.dp * quietFontScale &&
                    videoHeight - resolutionTop - statusBottom >= 32.dp * quietFontScale && subject != null) {
                    AnimePlaybackObservation(observations) { current ->
                        if (playback.owns(current) && controller.ownsVideoReadout(subject.id, current, includePaused = true))
                            AnimeDesktopVideoResolution(current, Modifier.align(Alignment.TopEnd)
                                .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Horizontal))
                                .padding(top = resolutionTop, end = 12.dp).widthIn(max = videoWidth * .82f))
                    }
                } else if (!desktop && protectionNotice == null && active && !chromeMounted && !locked && !obscured && !panelPresent &&
                    !readingsVisible && !holdingFast && !playback.inPictureInPicture && !showStage &&
                    showingCurrentPlayback && playback.isPlaying && !playback.playbackSuppressed &&
                    playback.hasVideoTracks != false && videoWidth >= 220.dp * quietFontScale &&
                    videoHeight - (if (headerOverVideo) topInset else 0.dp) >= 90.dp * quietFontScale && subject != null) {
                    val insetSides = if (headerOverVideo) WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                        else WindowInsetsSides.Horizontal
                    AnimePlaybackObservation(observations) { current ->
                        if (playback.owns(current) && controller.ownsVideoReadout(subject.id, current))
                            AnimeInlineVideoQuality(current, Modifier.align(Alignment.TopEnd)
                                .windowInsetsPadding(safeInsets.only(insetSides)).padding(top = 8.dp, end = 10.dp)
                                .widthIn(max = videoWidth * .75f))
                    }
                }
                if (centralTransport && showCenter && chromeMounted) {
                    val centerInteractions = remember { MutableInteractionSource() }
                    Box(Modifier.fillMaxSize().padding(top = statusTop, bottom = statusBottom), contentAlignment = Alignment.Center) {
                        AnimePlaybackSurface(controlBackdrop, Modifier.graphicsLayer {
                            val amount = chromeOpacity()
                            alpha = amount
                            scaleX = .92f + .08f * amount
                            scaleY = scaleX
                        }
                            .playerChromeContact(hoverEnabled && showChrome, onChromeContact, centerInteractions)
                            // This group lives inside the bare video's gesture detector. Its gaps
                            // can consume an unclaimed tap after the actual buttons have seen it.
                            .pointerInput(Unit) { detectTapGestures { } }
                            .onFocusChanged { centerFocused = it.hasFocus }.focusGroup()
                            .motionInputGate(active && showChrome && !obscured && !settingsPresent && !watchPanelPresent),
                            cornerRadius = 32.dp, interactionSource = centerInteractions) {
                            Row(Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                                val targetsFit = videoWidth >= 340.dp * desktopScale
                                if (previous != null) AnimeAdjacentButton(previous, false, previousUpcoming, desktop,
                                    { chooseAdjacent(it) }, centered = true, showTarget = targetsFit)
                                val playLabel = if (playback.playWhenReady) "暂停" else "播放"
                                MotionIconButton(onClick = { toggle() }, modifier = Modifier.size(52.dp), tooltip = "$playLabel · 空格") {
                                    AnimePlayFace(Modifier.size(44.dp)) { glyph ->
                                        AnimeTransportGlyph(playback.playWhenReady, playLabel, glyph,
                                            Modifier.size(27.dp))
                                    }
                                }
                                if (next != null) AnimeAdjacentButton(next, true, nextUpcoming, desktop,
                                    { chooseAdjacent(it) }, centered = true, showTarget = targetsFit,
                                    preparation = state.nextEpisodePreparation)
                            }
                        }
                    }
                }
                AnimePlayerFeedback(feedbackNotice, active && !obscured && !locked && !panelPresent && !scrubbing &&
                    !playback.inPictureInPicture && showingCurrentPlayback && failure == null, desktop, observations)
            }

            val headerInteractive = !headerOverVideo || showChrome
            if (!playback.inPictureInPicture && (!headerOverVideo || chromeMounted)) {
                val headerBackdrop = controlBackdrop.takeIf { headerOverVideo }
                val headerShell = Modifier.align(Alignment.TopStart)
                    .width(if (!fillVideo && headerOverVideo) videoWidth else maxWidth)
                    .onSizeChanged { headerHeight = with(density) { it.height.toDp() } }
                    .graphicsLayer {
                        val amount = if (headerOverVideo) chromeOpacity() else 1f
                        alpha = amount
                        transformOrigin = TransformOrigin(.5f, 0f)
                        scaleY = .99f + .01f * amount
                        translationY = (1f - amount) * -8.dp.toPx()
                    }
                    .motionInputGate(active && headerInteractive && !obscured && !settingsPresent && !watchPanelPresent)
                    .onFocusChanged { headerFocused = it.hasFocus }.focusGroup()
                    .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 8.dp, vertical = 5.dp)
                Row(headerShell, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    val titleInteractions = remember { MutableInteractionSource() }
                    AnimePlaybackSurface(headerBackdrop, Modifier.weight(1f, fill = false).widthIn(max = 440.dp)
                        .playerChromeContact(chromeInputActive && headerInteractive, onChromeContact, titleInteractions),
                        overVideo = headerOverVideo, cornerRadius = if (desktop) 18.dp else 26.dp,
                        throughWindow = headerOverWindow, interactionSource = titleInteractions) {
                        Row(Modifier.heightIn(min = 46.dp).padding(start = 2.dp, end = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val backLabel = when {
                                fullscreen -> "退出全屏"
                                browsing && browseVisit?.previewId != null -> "返回搜索结果"
                                browsing -> "收起边看边逛"
                                else -> "缩小播放器"
                            }
                            MotionIconButton(onClick = {
                                if (fullscreen) onFullscreenChange(false)
                                else if (!browseBack()) onBack()
                            }, modifier = Modifier.size(44.dp).focusRequester(chromeFocus), tooltip = backLabel) {
                                AnimeGlassIcon(Icons.AutoMirrored.Outlined.ArrowBack, backLabel, Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f, fill = false).padding(vertical = 3.dp)) {
                                val file = if (detail?.isLocalVideo == true)
                                    controller.playingLocalQueue?.file(episode?.id) else null
                                AnimeGlassLabel(file?.label?.substringAfterLast('/') ?: subject?.title ?: "播放",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (episode != null) AnimePlaybackCaption(episode, delivery, showingArrival,
                                    if (target != null) target.sourceName ?: target.manualOption?.sourceName else playbackSource)
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    val showMiniAction = !fullscreen && showingCurrentPlayback &&
                        (playback.phase == AnimePlayerPhase.READY || playback.phase == AnimePlayerPhase.OPENING)
                    val hasHeaderActions = showMiniAction || !desktop || fullscreen && canControl && !touchExploration ||
                        !fillVideo && widePlayer && detail != null
                    if (hasHeaderActions) {
                        val actionInteractions = remember { MutableInteractionSource() }
                        AnimePlaybackSurface(headerBackdrop,
                            Modifier.playerChromeContact(chromeInputActive && headerInteractive, onChromeContact, actionInteractions),
                            overVideo = headerOverVideo, throughWindow = headerOverWindow, interactionSource = actionInteractions) {
                            Row(Modifier.padding(horizontal = 2.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (showMiniAction) {
                                    val label = "小窗继续播放"
                                    if (desktop && widePlayer) MotionTextButton(
                                        onClick = onBack, modifier = Modifier.heightIn(min = 44.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                    ) {
                                        AnimeGlassIcon(Icons.Outlined.PictureInPictureAlt, label, Modifier.size(17.dp))
                                        Spacer(Modifier.width(5.dp))
                                        AnimeGlassLabel("小窗", style = MaterialTheme.typography.labelMedium)
                                    } else MotionIconButton(onClick = onBack, modifier = Modifier.size(44.dp), tooltip = label) {
                                        AnimeGlassIcon(Icons.Outlined.PictureInPictureAlt, label, Modifier.size(19.dp))
                                    }
                                }
                                if (fullscreen && canControl && !touchExploration) MotionIconButton(onClick = { locked = true },
                                    modifier = Modifier.size(44.dp), tooltip = "锁定触控") {
                                    AnimeGlassIcon(Icons.Outlined.LockOpen, "锁定触控", Modifier.size(20.dp))
                                }
                                if (desktop && !fillVideo && widePlayer && detail != null) {
                                    val label = when {
                                        browsing -> "收起边看边逛"
                                        !browseFits -> "扩大窗口后可边看边逛"
                                        else -> "边看边逛 · Ctrl+K"
                                    }
                                    MotionIconButton(onClick = {
                                        if (browsing && browseVisit != null) onBrowseClose(browseVisit) else openBrowse()
                                    },
                                        enabled = browseFits && browseInteractive &&
                                            (browsing || showingCurrentPlayback && canControl && !showStage),
                                        modifier = Modifier.size(44.dp).focusRequester(browseFocus), tooltip = label) {
                                        AnimeGlassIcon(if (browsing) Icons.Outlined.Close else Icons.Outlined.Search,
                                            label, Modifier.size(20.dp))
                                    }
                                }
                                if (desktop && !browsing && !fillVideo && widePlayer && detail != null &&
                                    (sideBySide || !episodesVisible)) {
                                    val label = if (episodesVisible) "收起选集、评论与简介" else "展开选集、评论与简介"
                                    MotionIconButton(onClick = { episodesVisible = !episodesVisible; interact() },
                                        modifier = Modifier.size(44.dp).semantics {
                                            stateDescription = if (episodesVisible) "选集、评论与简介已展开" else "选集、评论与简介已收起"
                                        }, tooltip = label) {
                                        AnimeGlassIcon(Icons.Outlined.ViewSidebar, label, Modifier.size(20.dp))
                                    }
                                }
                                if (platformKind == PlatformKind.ANDROID && canControl && playback.supportsEnhancement &&
                                    playback.hasVideoTracks != false) {
                                    AndroidAnimeEnhancementButton(observations,
                                        "anime:${playback.assetKey}:${playback.sessionGeneration}") {
                                        openSettings(AnimePlayerPanel.VIDEO)
                                    }
                                }
                                if (!desktop) MotionIconButton(onClick = ::showSettings, modifier = Modifier.size(44.dp).focusRequester(settingsFocus),
                                    tooltip = "播放设置") {
                                    AnimeGlassIcon(Icons.Outlined.MoreHoriz, "播放设置", Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (chromeMounted) {
                val dockInteractions = remember { MutableInteractionSource() }
                val transportPlacement = if (fillVideo) Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    else Modifier.align(Alignment.BottomStart).offset(y = controlsTop - maxHeight).width(videoWidth)
                Box(transportPlacement
                    .onSizeChanged { footerHeight = with(density) { it.height.toDp() } }
                    .graphicsLayer {
                        val amount = chromeOpacity()
                        alpha = amount
                        transformOrigin = TransformOrigin(.5f, 1f)
                        scaleX = .995f + .005f * amount
                        scaleY = .985f + .015f * amount
                        translationY = (1f - amount) * 10.dp.toPx()
                    }
                    .motionInputGate(active && showChrome && !locked && !obscured && !settingsPresent && !watchPanelPresent)
                    .onFocusChanged { transportFocused = it.hasFocus }.focusGroup()
                    .then(if (fillVideo) Modifier.windowInsetsPadding(
                        safeInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)) else Modifier)
                    .padding(horizontal = if (desktop) 20.dp else 8.dp, vertical = if (desktop) 10.dp else 4.dp),
                    contentAlignment = Alignment.BottomCenter) {
                    val hasTimeline = canControl && playback.hasTimeline
                    val hasNotice = handoff != null || resumeOffer != null || state.notice != null || playback.notice != null
                    val canOpenSources = episode != null && detail?.isLocalVideo != true && !inlineWatching && (!showStage || compactStage)
                    val canOpenWatching = !inlineWatching && detail != null
                    val dockWidth = when {
                        desktop && (hasTimeline || hasNotice) -> 956.dp
                        desktop -> 420.dp
                        hasTimeline || hasNotice -> 800.dp
                        canControl -> 340.dp
                        else -> 18.dp + 44.dp * (1 + (if (canOpenSources) 1 else 0) + (if (canOpenWatching) 1 else 0))
                    }
                    AnimePlaybackSurface(controlBackdrop,
                        Modifier.widthIn(max = dockWidth).fillMaxWidth()
                            .playerChromeContact(chromeInputActive && showChrome, onChromeContact, dockInteractions),
                        cornerRadius = if (desktop) 19.dp else 23.dp, throughWindow = footerOverWindow,
                        interactionSource = dockInteractions) {
                        AnimePlayerControls(player, playback, observations,
                            previous, next, { chooseAdjacent(it) }, onToggle = { toggle() },
                            returnPoint = returnPoint, onReturn = ::returnFromSeek, onReturnFocus = { returnFocused = it },
                            previousUpcoming = previousUpcoming, nextUpcoming = nextUpcoming,
                            onSeekTo = { current, requested ->
                                if (playback.owns(current) && current.durationMs > 0 &&
                                    requested.positionMs in 0L..current.durationMs)
                                    movePlayhead(current, current.positionMs, requested.positionMs, null, null,
                                        dragStart = requested.originMs)
                            },
                            onInteraction = ::interact, seekPreview = seekEdit, timelineInteractive = timelineInteractive,
                            timeFocus = timeFocus, onTimeJump = { openTimeJump(shortcut = false) },
                            nextPreparation = state.nextEpisodePreparation,
                            workspaceNotice = state.notice, onDismissNotice = controller::dismissNotice,
                            resumeOffer = resumeOffer, onResume = ::acceptResume,
                            handoff = handoff, onHandoff = ::chooseHandoff,
                            centralTransport = centralTransport, canControl = canControl, desktop = desktop,
                            videoRoom = videoHeight - statusTop - (if (fillVideo) bottomInset else 0.dp),
                            sourceName = playbackSource,
                            onSources = if (canOpenSources) ::showSources else null,
                            onSubtitles = if (canControl && target == null && playback.subtitleLabel != null) ::showSubtitles else null,
                            fullscreen = fullscreen, onFullscreen = ::toggleFullscreen,
                            onWatching = if (canOpenWatching) ::openWatching else null,
                            watchingFocus = watchingFocus, settingsFocus = settingsFocus,
                            onSettings = ::showSettings, onEffects = { openSettings(AnimePlayerPanel.VIDEO) },
                            onVolume = { changeVolume(it, showReceipt = it == null) },
                            effectsBackdrop = controlBackdrop ?: backdrop,
                            effectsInteractive = active && showChrome && !locked && !obscured && !panelPresent,
                            onHoldEffects = { effectsHeld = it },
                            onHoldSpeed = { speedHeld = it },
                            onHoldVolume = { volumeHeld = it },
                            onPopupShortcut = { desktopTransportShortcut(it, fromPopup = true) },
                            modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = if (desktop) 12.dp else 9.dp, vertical = if (desktop) 3.dp else 0.dp))
                    }
                }
            }
            if (browsing && browseVisit != null) key(browseVisit) {
                val rail = Modifier.align(Alignment.TopEnd).width(railWidth).height(room)
                    .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Top))
                if (desktop) DesktopGradientPanel(rail.padding(start = 6.dp, end = 10.dp, top = 8.dp, bottom = 9.dp),
                    cornerRadius = 19.dp, inWorkspace = windowGlass) {
                    AnimePlayerBrowseRail(controller, browseVisit,
                        active = browseInteractive, onClose = { onBrowseClose(browseVisit) },
                        modifier = Modifier.fillMaxSize())
                } else AnimePlayerBrowseRail(controller, browseVisit,
                    active = browseInteractive, onClose = { onBrowseClose(browseVisit) },
                    modifier = rail.background(colors.surface))
            } else if (desktop && widePlayer && !fillVideo && !watchPanelPresent) {
                val end = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
                // The native surface gets its final bounds once. Only the episode rail
                // animates over those bounds, and gives up input as soon as it closes.
                AnimatedVisibility(visible = inlineWatching,
                    modifier = Modifier.align(Alignment.TopEnd).offset(y = videoTop).width(railWidth).height(room).clipToBounds(),
                    enter = if (motion) fadeIn(tween(MangaMotion.Quick)) +
                        slideInHorizontally(tween(MangaMotion.Content, easing = MangaMotion.EnterEasing)) { end * it / 9 }
                        else EnterTransition.None,
                    exit = if (motion) fadeOut(tween(MangaMotion.Quick)) +
                        slideOutHorizontally(tween(MangaMotion.Quick, easing = MangaMotion.ExitEasing)) { end * it / 11 }
                        else ExitTransition.None) {
                    DesktopGradientPanel(Modifier.fillMaxSize().windowInsetsPadding(safeInsets.only(WindowInsetsSides.Top))
                        .padding(start = 6.dp, end = 10.dp, top = 8.dp, bottom = 9.dp), cornerRadius = 19.dp,
                        inWorkspace = windowGlass) {
                        AnimeWatchingPane(state, episode, delivery, playbackSource, controller, backdrop, watchingTab,
                            { watchingTab = it }, episodeListState, local?.keys, { selectShown(it) }, { selectShown(it, sources = true) },
                            active && inlineWatching && !obscured && !settingsPresent, true, Modifier.fillMaxSize(),
                            requestFind = findEpisodes, onFindHandled = { findEpisodes = false })
                    }
                }
            } else if (inlineWatching && !watchPanelPresent) {
                val episodePanel = if (sideBySide) Modifier.align(Alignment.TopEnd).offset(y = videoTop)
                    .width(railWidth).height(room).windowInsetsPadding(safeInsets.only(WindowInsetsSides.Top))
                else Modifier.offset(y = controlsTop).fillMaxWidth()
                    .height((maxHeight - controlsTop - bottomInset).coerceAtLeast(0.dp))
                if (desktop) DesktopGradientPanel(episodePanel.padding(horizontal = 9.dp, vertical = 5.dp), cornerRadius = 19.dp,
                    inWorkspace = windowGlass) {
                    AnimeWatchingPane(state, episode, delivery, playbackSource, controller, backdrop, watchingTab, { watchingTab = it },
                        episodeListState, local?.keys, { selectShown(it) }, { selectShown(it, sources = true) }, active && !obscured && !settingsPresent,
                        sideBySide, Modifier.fillMaxSize(), requestFind = findEpisodes, onFindHandled = { findEpisodes = false })
                } else AnimeWatchingPane(state, episode, delivery, playbackSource, controller, backdrop, watchingTab, { watchingTab = it },
                    episodeListState, local?.keys, { selectShown(it) }, { selectShown(it, sources = true) }, active && !obscured && !settingsPresent,
                    false, episodePanel.background(colors.surface))
            }
            if (locked && !playback.inPictureInPicture) AnimePlaybackSurface(artwork, Modifier.align(Alignment.CenterStart)
                .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Horizontal)).padding(start = 10.dp)) {
                MotionIconButton(onClick = { locked = false; interact() }, modifier = Modifier.size(48.dp), tooltip = "解除触控锁定") {
                    AnimeGlassIcon(Icons.Outlined.Lock, "解除触控锁定", Modifier.size(23.dp))
                }
            }
        }
        if (active && videoAttached && !playback.inPictureInPicture) {
            AnimeTimeJumpDialog(timeJump, player, backdrop, ::dismissTimeJump) { request, position ->
                val live = player.state.value
                if (timeJump === request) {
                    if (position in 0L until live.durationMs)
                        movePlayhead(live, live.positionMs, position, null, null, dialog = request)
                    dismissTimeJump()
                }
            }
        }
        if (settingsPresent && !playback.inPictureInPicture) AnimePlaybackObservation(observations) { current ->
            AnimePlayerSettings(settingsVisible, settingsStart, controller, player, state, current, backdrop,
                artwork = controlBackdrop.takeIf { headerOverVideo }, overVideo = headerOverVideo,
                pictureInPictureFullscreen = fullscreen.takeIf { active && !obscured },
                onDismiss = { settingsVisible = false; interact() }, onClosed = { settingsPresent = false },
                onPlayDownload = onPlayDownload, onSources = onSources,
                onStorage = onStorage, countdownPaneActive = active && !obscured,
                readingsVisible = readingsVisible, onReadingsVisible = { readingsVisible = it })
        }
        if (watchPanelPresent && !playback.inPictureInPicture) AnimePlaybackPanel(watchPanelOpen, headerOverVideo,
            controlBackdrop.takeIf { headerOverVideo }, onDismiss = { watchPanelOpen = false; interact() }, onClosed = {
                val wasPresent = watchPanelPresent
                watchPanelPresent = false
                // A restore, replacement catalogue or different visit can finish while
                // the sheet is leaving. Resolve only the requested native episode.
                val screen = controller.state.value
                val catalogue = screen.detail?.takeIf {
                    controller.relatedSourceVisit == episodeOwner && it.subject.id == detail?.subject?.id &&
                        queuedOrigin?.matches(screen, player.state.value) == true
                }
                fun resolve(request: AnimeEpisode) = catalogue?.episodes?.singleOrNull { it.id == request.id }
                    ?.takeIf { it == request }
                val requestedLine = queuedLine?.let(::resolve)
                val requestedEpisode = queuedEpisode?.let(::resolve)
                val selectedSeries = queuedSeries
                val selectedOriginal = queuedOriginal
                queuedSeries = null
                queuedOriginal = null
                queuedOrigin = null
                queuedLine = null
                queuedEpisode = null
                if (active && !obscured && !playback.inPictureInPicture) {
                    if (requestedLine != null) onSources(requestedLine)
                    else if (requestedEpisode != null) selectEpisode(requestedEpisode, selectedSeries, selectedOriginal)
                    else if (wasPresent) interact()
                }
            }, maximumWidth = 456.dp, onWindowBack = { watchPanelOpen = false; interact() }, inlineDesktop = desktop) {
            AnimeWatchingPane(state, episode, delivery, playbackSource, controller, backdrop, watchingTab, { watchingTab = it },
                episodeListState, local?.keys,
                onEpisode = { if (watchPanelOpen && controller.relatedSourceVisit == episodeOwner) {
                    queuedOrigin = panelOrigin()
                    queuedSeries = series
                    queuedOriginal = local?.get(it.id)
                    queuedEpisode = it
                    watchPanelOpen = false
                } },
                onSources = { if (watchPanelOpen && controller.relatedSourceVisit == episodeOwner) {
                    queuedOrigin = panelOrigin()
                    queuedLine = it
                    watchPanelOpen = false
                } },
                active = active && watchPanelOpen && !obscured, rail = desktop,
                modifier = Modifier.fillMaxWidth().height(LocalMangaWindow.current.height)
                    .semantics { paneTitle = if (detail?.isLocalVideo == true) "本机播放列表" else "选集、本集评论与简介" },
                queuedEpisode = queuedEpisode,
                requestFind = findEpisodes, onFindHandled = { findEpisodes = false },
                onClose = { watchPanelOpen = false; interact() })
        }
    }
}

@Composable
private fun Modifier.revealOnMouseActivity(enabled: Boolean, videoBounds: State<Rect>, onActivity: () -> Unit): Modifier {
    val currentOnActivity by rememberUpdatedState(onActivity)
    return if (!enabled) this else pointerInput(videoBounds) {
        awaitPointerEventScope {
            var previous: Offset? = null
            var inside = false
            var lastRevealMs = -1L
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                val inVideo = event.type != PointerEventType.Exit && videoBounds.value.contains(mouse.position)
                val moved = mouse.position != previous &&
                    (event.type == PointerEventType.Move || event.type == PointerEventType.Enter)
                val contact = event.type == PointerEventType.Press || event.type == PointerEventType.Scroll
                val now = monotonicTimeMillis()
                // A moving toolbar can generate hover changes under a stationary cursor. Only a real
                // input inside the video wakes it; browsing episodes alongside it keeps the video quiet.
                if (inVideo && (contact || moved && (!inside || now - lastRevealMs >= MangaMotion.Quick))) {
                    currentOnActivity()
                    lastRevealMs = now
                }
                previous = mouse.position
                inside = inVideo
            }
        }
    }
}

// The whole visible control owns its hit area, including labels and padding. Observe contact
// before children handle it so holding a stationary thumb also suspends auto-hide.
private fun Modifier.playerChromeContact(enabled: Boolean, onContact: (Boolean) -> Unit,
    glass: MutableInteractionSource? = null): Modifier =
    if (!enabled) this else pointerInput(onContact, glass) {
        val pointers = mutableSetOf<PointerId>()
        var held = false
        var lens: PressInteraction.Press? = null
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    for (change in event.changes) {
                        if (change.pressed && !change.previousPressed && !change.isConsumed) pointers.add(change.id)
                        else if (!change.pressed) pointers.remove(change.id)
                    }
                    val down = pointers.isNotEmpty()
                    if (held != down) {
                        held = down
                        if (glass != null) {
                            if (down) {
                                val hit = event.changes.firstOrNull { it.id in pointers }
                                if (hit != null) lens = PressInteraction.Press(hit.position).also { glass.tryEmit(it) }
                            } else {
                                lens?.let { glass.tryEmit(PressInteraction.Release(it)) }
                                lens = null
                            }
                        }
                        onContact(down)
                    }
                }
            }
        } finally {
            lens?.let { glass?.tryEmit(PressInteraction.Cancel(it)) }
            if (held) onContact(false)
        }
    }

@Composable
private fun AnimePlaybackCaption(episode: AnimeEpisode, delivery: AnimeEpisodeDelivery?,
    arrival: State<Boolean>, source: String?) {
    val stage = when (delivery) {
        AnimeEpisodeDelivery.READY, AnimeEpisodeDelivery.FRAME -> delivery.takeIf { arrival.value }
        AnimeEpisodeDelivery.ENDED -> null
        else -> delivery
    }
    val line = listOfNotNull(stage?.label, animeEpisodeLabel(episode),
        if (stage == null) animeEpisodeSubtitle(episode) else source).joinToString(" · ")
    if (line.isBlank()) return
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    MotionSwap(stage to line, Modifier.clearAndSetSemantics {
        contentDescription = line
        if (stage != null && stage != AnimeEpisodeDelivery.BUFFERING) liveRegion = LiveRegionMode.Polite
    }, scaleContent = false) { (status, text) ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (status?.waiting == true) MotionBusyIndicator(Modifier.size(12.dp), ink, 1.5.dp)
            else if (status == AnimeEpisodeDelivery.FRAME) AnimeGlassIcon(Icons.Outlined.Check, null, Modifier.size(15.dp))
            else if (status == AnimeEpisodeDelivery.READY) AnimeGlassIcon(Icons.Outlined.PlayArrow, null, Modifier.size(15.dp))
            AnimeGlassLabel(text, style = MaterialTheme.typography.labelSmall, color = ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AnimeWatchingPane(
    state: AnimeScreenState, episode: AnimeEpisode?, delivery: AnimeEpisodeDelivery?,
    sourceName: String?, controller: AnimeController, backdrop: HazeState,
    tab: Int, onTabChange: (Int) -> Unit, episodeListState: SaveableStateHolder, localEpisodes: Set<String>?,
    onEpisode: (AnimeEpisode) -> Unit, onSources: (AnimeEpisode) -> Unit, active: Boolean,
    rail: Boolean, modifier: Modifier = Modifier, queuedEpisode: AnimeEpisode? = null, onClose: (() -> Unit)? = null,
    requestFind: Boolean = false, onFindHandled: () -> Unit = {},
) {
    val detail = state.detail
    if (detail?.isLocalVideo == true) {
        val queue = controller.playingLocalQueue?.takeIf { it.detail.subject.id == detail.subject.id } ?: return
        val current by controller.localVideos.queue.collectAsStateWithLifecycle()
        if (current !== queue) {
            Column(modifier.motionInputGate(active).verticalScroll(rememberScrollState())) {
                if (onClose != null) MotionIconButton(onClose, Modifier.align(Alignment.End).size(48.dp), tooltip = "关闭选集") {
                    Icon(Icons.Outlined.Close, "关闭选集", Modifier.size(18.dp))
                }
                AnimeMessage(if (current == null) "本次列表已清空" else "本机列表已更新",
                    "当前视频继续播放，选择文件后可切换。", action = "打开本机视频",
                    icon = Icons.Outlined.VideoLibrary, onAction = { if (active && !state.resolving && episode != null) onSources(episode) })
            }
            return
        }
        val progress by controller.localVideos.positions.collectAsStateWithLifecycle()
        AnimeLocalQueueRail(queue, episode, progress, active && !state.resolving, onEpisode, onClose, modifier)
        return
    }
    val entry = remember(detail?.subject?.id, state.library) {
        state.library.firstOrNull { it.subject.id == detail?.subject?.id }
    }
    val colors = MaterialTheme.colorScheme
    Column(modifier.motionInputGate(active)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = if (rail) 6.dp else 3.dp)) {
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val showSourceName = onClose == null && maxWidth >= 404.dp * fontScale
            val sourceWidth = if (episode == null) 0.dp else if (showSourceName) 132.dp else 52.dp
            val tabSpace = maxWidth - sourceWidth - (if (onClose == null) 0.dp else 52.dp)
            val fullLabels = listOf("选集", "本集评论", "简介")
            val fullMinimum = animeTabWidth(fullLabels, 15.sp)
            val shortLabels = tabSpace < fullMinimum
            val tabs = if (shortLabels) listOf("选集", "评论", "简介") else fullLabels
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.weight(1f)) {
                    FittedChoiceTabs(tabs, tab, onTabChange, active,
                        Modifier.widthIn(max = minOf(tabSpace.coerceAtLeast(1.dp), 282.dp * fontScale)).fillMaxWidth(),
                        height = 48.dp, fontSize = if (shortLabels) 13.sp else 15.sp,
                        indicator = colors.primary.copy(alpha = .18f), captions = listOf("选集", "本集评论", "作品简介"))
                }
                if (episode != null && tab == 0) {
                    val sourceLabel = (sourceName?.let { "切换本集来源，当前 $it" } ?: "选择本集来源") +
                        if (platformKind == PlatformKind.DESKTOP) " · S" else ""
                    if (showSourceName) MotionTextButton(onClick = { onSources(episode) },
                        modifier = Modifier.widthIn(max = 128.dp).heightIn(min = 48.dp)
                            .semantics { stateDescription = sourceLabel },
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Icon(Icons.Outlined.SwapHoriz, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        Text(sourceName ?: "选来源", style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else MotionIconButton(onClick = { onSources(episode) },
                        modifier = Modifier.size(48.dp), tooltip = sourceLabel) {
                        Icon(Icons.Outlined.SwapHoriz, sourceLabel, Modifier.size(18.dp))
                    }
                }
                if (onClose != null) MotionIconButton(onClick = onClose, modifier = Modifier.size(44.dp),
                    tooltip = "关闭选集、评论与简介") {
                    Icon(Icons.Outlined.Close, "关闭选集、评论与简介", Modifier.size(20.dp))
                }
            }
        }
        if (rail) Spacer(Modifier.height(8.dp))
        MotionTabContent(tab, Modifier.weight(1f).fillMaxWidth(), soft = true) { item ->
            episodeListState.SaveableStateProvider(item) {
                val paneActive = active && item == tab
                val queued = queuedEpisode?.takeIf { it.subjectId == detail?.subject?.id }
                if (item == 0) AnimePlayerEpisodes(detail?.episodes.orEmpty(), queued?.id ?: episode?.id,
                    if (queued != null) AnimeEpisodeDelivery.REQUESTED else delivery,
                    entry?.completedEpisodeIds.orEmpty(), onEpisode, episodeProgress = state.episodeProgress, localEpisodes = localEpisodes,
                    episodeAvailability = { controller.episodeAvailability(it, state) },
                    preparation = state.nextEpisodePreparation.takeIf { queued == null && state.playbackTarget == null },
                    onRetry = { if (paneActive) controller.retryNextPreparation(controller.player.state.value, it) },
                    requestFind = requestFind, onFindHandled = onFindHandled,
                    onSources = onSources, active = paneActive, desktopRail = rail, modifier = Modifier.fillMaxSize())
                else if (item == 2) AnimeWatchingSynopsis(state, episode, entry, controller, paneActive)
                else if (episode != null) {
                    val focusedDetail = detail?.takeIf { it.subject.id == episode.subjectId }
                    val reference = focusedDetail?.let { shown ->
                        shown.subject.takeIf { it.canonicalBangumiId() != null }
                            ?: shown.linkedAnimeMetadata(entry)
                    }
                    val canRecheck = focusedDetail != null && entry?.metadataAutoMatchDisabled != true &&
                        state.nativeMetadataSearch == null && controller.canReadDetailRelated(episode.subjectId)
                    AnimeEpisodeDiscussionContent(paneActive, episode, focusedDetail?.episodes.orEmpty(), reference,
                        backdrop, controller, Modifier.fillMaxSize(), canRecheck = canRecheck,
                        checkingReference = canRecheck && (state.detailInformationLoading ||
                            state.detailLoading && state.nativeMetadataError == null),
                        referenceError = when {
                            state.libraryReadUnavailable -> "本机资料关联暂不可读取。"
                            entry?.metadataAutoMatchDisabled == true -> "已解除关联，可在作品简介中手动关联同一季度的资料。"
                            else -> state.nativeMetadataError
                        })
                } else Box(Modifier.fillMaxSize().padding(16.dp)) {
                    AnimeQuietLabel("选一集后可以查看本集评论。")
                }
            }
        }
    }
}

/** The rail stays scoped to the watched subject. A browse preview has its own metadata request. */
@Composable
private fun AnimeWatchingSynopsis(state: AnimeScreenState, episode: AnimeEpisode?, entry: AnimeLibraryEntry?,
    controller: AnimeController, active: Boolean) {
    val detail = state.detail?.takeIf { episode == null || it.subject.id == episode.subjectId }
    if (detail == null) {
        if (state.detailLoading) AnimeDiscoveryLoading("正在读取作品资料")
        else AnimeMessage("当前播放暂无作品资料", icon = Icons.Outlined.Info)
        return
    }
    val subject = detail.subject
    val synopsis = rememberAnimeWorkSynopsis(subject, detail.linkedAnimeMetadata(entry), state)
    val loading = state.detailInformationLoading || state.detailLoading
    val allowRefresh = active && !loading && state.nativeMetadataSearch == null &&
        controller.canReadDetailRelated(subject.id) &&
        !("native-source" in subject.externalIds && entry?.nativeMetadata == null && entry?.metadataAutoMatchDisabled == true)
    val refresh: (() -> Unit)? = if (allowRefresh) ({ controller.retryDetailInformation(subject.id) }) else null
    val error = state.nativeMetadataError ?: state.detailError
    AnimeScrollableList(Modifier.fillMaxSize().motionInputGate(active), userScrollEnabled = active,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "work") {
            AnimeSectionTitle(subject.title.ifBlank { subject.originalTitle }, animeSubjectSummary(subject).ifBlank { null },
                modifier = Modifier.semantics { heading() })
        }
        if (synopsis.text.isNotBlank()) item(key = "synopsis") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(synopsis.heading, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                synopsis.attribution?.let { AnimeQuietLabel(it) }
                SelectionContainer {
                    Text(synopsis.text, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp))
                }
            }
        }
        if (synopsis.text.isBlank()) item(key = "status") {
            when {
                loading -> AnimeDiscoveryLoading("正在读取简介")
                error != null -> AnimeDiscoveryInlineStatus("简介暂未载入", detail = error, retry = refresh)
                else -> AnimeDiscoveryInlineStatus("当前资料没有提供简介", retry = refresh,
                    retryLabel = "重新查找", showIssue = false)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimeVideoStatus(
    resolving: Boolean, recoveringHere: Boolean, autoMatching: Boolean, sourceName: String?, failure: String?,
    incident: AnimePlaybackFailure?, pausedInBackground: Boolean, networkRetry: Boolean,
    playback: AnimePlaybackChrome, hasAudioAlternative: Boolean, canChooseSource: Boolean, canRetry: Boolean,
    compact: Boolean, next: AnimeEpisode?, nextUpcoming: Boolean, nextLocal: Boolean?,
    localVideo: Boolean, nextVideoName: String?,
    failureSource: String?, renewableShare: Boolean, onCloudFiles: () -> Unit,
    onRetry: () -> Unit, onSources: () -> Unit, onEpisode: (AnimeEpisode) -> Unit,
    onKeepPlayback: () -> Unit, canKeepPlayback: Boolean, onRestorePlayback: () -> Unit, canRestorePlayback: Boolean,
) {
    val shape = RoundedCornerShape(14.dp)
    val awaitingVideo = playback.firstFrameRendered == false && playback.hasVideoTracks != false
    val rebuffering = playback.phase == AnimePlayerPhase.READY && playback.playWhenReady &&
        playback.isBuffering && !awaitingVideo && !resolving && failure == null
    var showBuffering by remember(playback.sessionGeneration, rebuffering) { mutableStateOf(false) }
    LaunchedEffect(playback.sessionGeneration, rebuffering) {
        if (rebuffering) {
            delay(700L)
            showBuffering = true
        }
    }
    when {
        recoveringHere -> Row(Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (LocalMotionEnabled.current) CircularProgressIndicator(Modifier.size(14.dp),
                color = MaterialTheme.colorScheme.primary, strokeWidth = 1.5.dp)
            Column(Modifier.weight(1f, fill = false)) {
                Text("正在恢复本集播放", style = MaterialTheme.typography.labelLarge)
                if (!sourceName.isNullOrBlank()) Text(sourceName, style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (canChooseSource) MotionIconButton(onClick = onSources, modifier = Modifier.size(44.dp),
                tooltip = "选择本集来源") { Icon(Icons.Outlined.SwapHoriz, "选择本集来源", Modifier.size(18.dp)) }
        }
        resolving -> Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PlayerStageMessage(if (autoMatching) "正在查找本集来源" else "正在打开本集", sourceName, loading = true)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                if (canChooseSource) PlayerSwitchSource(onSources)
                if (canKeepPlayback) MotionTextButton(onClick = onKeepPlayback, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("继续当前播放")
                }
            }
        }
        failure != null -> Column(Modifier.widthIn(max = 500.dp).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val desktop = platformKind == PlatformKind.DESKTOP
            PlayerStageMessage(if (pausedInBackground) "本集准备已暂停" else "本集暂时无法播放",
                failure.takeUnless { desktop }, maxLines = if (compact) 3 else 5,
                incident = incident)
            var expanded by remember(playback.sessionGeneration, failure) { mutableStateOf(false) }
            var clipped by remember(playback.sessionGeneration, failure) { mutableStateOf(false) }
            if (desktop && !expanded) Text(failure, Modifier.widthIn(max = 440.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                onTextLayout = { clipped = it.hasVisualOverflow })
            RecoveryHint(active = !pausedInBackground && networkRetry && canRetry)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (canRetry) {
                    val temporaryShare = failureSource == CLOUD_SHARE_SOURCE && !renewableShare
                    MotionButton(onClick = if (temporaryShare) onCloudFiles else onRetry, shape = shape,
                        modifier = Modifier.heightIn(min = 44.dp)) {
                        Text(when (failureSource) {
                            CLOUD_SHARE_SOURCE -> if (renewableShare) "重试夸克" else "重新选择分享"
                            CLOUD_SOURCE -> "重试网盘"
                            else -> "重试本集"
                        })
                    }
                    if (failureSource == CLOUD_SOURCE || renewableShare) {
                        MotionTextButton(onClick = onCloudFiles, modifier = Modifier.heightIn(min = 44.dp)) {
                            Text(if (renewableShare) "网盘资源" else "更换网盘文件")
                        }
                    }
                    if (canChooseSource || localVideo) MotionTextButton(onClick = onSources, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text(if (localVideo) "重新选择文件" else "选择来源")
                    }
                } else if (canChooseSource) {
                    MotionButton(onClick = onSources, shape = shape, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text("查看来源")
                    }
                }
                if (canKeepPlayback || canRestorePlayback) MotionTextButton(
                    onClick = if (canKeepPlayback) onKeepPlayback else onRestorePlayback,
                    modifier = Modifier.heightIn(min = 44.dp),
                ) { Text(if (canKeepPlayback) "继续当前播放" else "返回上次播放") }
            }
            if (desktop && (clipped || expanded)) {
                MotionTextButton({ expanded = !expanded }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
                    Text(if (expanded) "收起故障详情" else "完整故障详情", style = MaterialTheme.typography.labelMedium)
                }
                if (expanded) SelectionContainer {
                    Text(failure, Modifier.widthIn(max = 440.dp).padding(bottom = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        playback.phase == AnimePlayerPhase.IDLE || playback.phase == AnimePlayerPhase.OPENING ||
            playback.phase == AnimePlayerPhase.READY && awaitingVideo ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val paused = playback.phase == AnimePlayerPhase.READY && !playback.playWhenReady
                val stage = when {
                    playback.recoveryAttempt > 0 -> "正在恢复本集"
                    paused -> "已暂停"
                    playback.phase == AnimePlayerPhase.READY -> "正在加载画面"
                    else -> "正在准备播放"
                }
                PlayerStageMessage(stage, sourceName, loading = !paused)
                if (canChooseSource) PlayerSwitchSource(onSources)
            }
        playback.phase == AnimePlayerPhase.READY && !playback.isBuffering && playback.hasVideoTracks == false ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PlayerStageMessage(if (localVideo) "当前文件仅检测到音频" else "这条线路只有音频", null)
                if (hasAudioAlternative || localVideo) MotionTextButton(onClick = onSources,
                    modifier = Modifier.heightIn(min = 44.dp)) {
                    Text(if (localVideo) "选择其他文件" else "选择来源")
                }
            }
        showBuffering -> AnimePlaybackSurface(null, cornerRadius = 18.dp) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp).semantics { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                if (LocalMotionEnabled.current) CircularProgressIndicator(Modifier.size(12.dp), color = MaterialTheme.colorScheme.onSurface, strokeWidth = 1.5.dp)
                AnimeGlassLabel("正在缓冲", style = MaterialTheme.typography.labelMedium)
            }
        }
        playback.ended -> AnimePlaybackSurface(null, cornerRadius = 20.dp) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                PlayerStageMessage("本集已播完", null)
                if (next != null) MotionButton(onClick = { onEpisode(next) }, shape = shape,
                    modifier = Modifier.heightIn(min = 44.dp)) {
                    Icon(Icons.Outlined.SkipNext, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(when {
                        nextVideoName != null -> "播放下一集 · $nextVideoName"
                        nextUpcoming -> "查看${animeEpisodeLabel(next)} · 尚未放送"
                        nextLocal == false -> "为${animeEpisodeLabel(next)}选择来源"
                        nextLocal == true -> "离线播放${animeEpisodeLabel(next)}"
                        else -> "播放${animeEpisodeLabel(next)}"
                    }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PlayerSwitchSource(onSources: () -> Unit) {
    MotionTextButton(onClick = onSources, modifier = Modifier.heightIn(min = 44.dp)) {
        Icon(Icons.Outlined.SwapHoriz, null, Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("换来源")
    }
}

@Composable
private fun PlayerStageMessage(title: String, detail: String?, maxLines: Int = 2,
    incident: AnimePlaybackFailure? = null, loading: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.widthIn(max = 460.dp).padding(horizontal = 6.dp, vertical = 5.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (loading && LocalMotionEnabled.current) CircularProgressIndicator(Modifier.size(15.dp),
                color = colors.primary, strokeWidth = 1.5.dp)
            AnimeGlassLabel(title, color = colors.onSurface, style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center))
        }
        if (incident != null) Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AnimeSourceMark(incident.sourceId, incident.sourceName, size = 16.dp, ink = colors.onSurfaceVariant)
            AnimeGlassLabel("${incident.sourceName} · ${incident.stage}", color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!detail.isNullOrBlank()) AnimeGlassLabel(detail, color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall.copy(textAlign = TextAlign.Center),
            maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** Only this row follows the clock. Both time slots reserve their width before any seek. */
@Composable
private fun AnimePlayerTimeline(
    player: AnimePlayer, state: AnimePlaybackChrome, observations: State<AnimePlayerState>,
    editor: AnimeTimelineEdit, interactive: Boolean, desktop: Boolean, trackOutline: Color,
    timeFocus: FocusRequester, onTimeJump: () -> Unit,
    returnPoint: AnimeSeekReturn?, onReturn: (AnimeSeekReturn) -> Unit, onReturnFocus: (Boolean) -> Unit,
    onInteraction: () -> Unit, onSeek: (AnimePlayerState, AnimeSeekPreview) -> Unit, modifier: Modifier,
) {
    val window = LocalWindowInfo.current
    val keyboard = rememberKeyboardNavigation()
    val preview = editor.preview
    val editGeneration = editor.generation
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val timelineFocus = remember(state.sessionGeneration, state.assetKey, state.episodeId) { FocusRequester() }
    var timelineFocused by remember(timelineFocus) { mutableStateOf(false) }
    val timeStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = mangaFontFamily(MangaFontScene.NUMBERS),
        fontFeatureSettings = "tnum", fontSize = 12.sp, lineHeight = 18.sp)
    val currentStyle = timeStyle.copy(fontSize = if (desktop) 12.sp else 14.sp, fontWeight = FontWeight.Medium)
    val height = if (desktop) 36.dp else 48.dp
    val gap = if (desktop) 8.dp else 4.dp
    BoxWithConstraints(modifier) {
        val rowWidth = maxWidth
        AnimePlaybackObservation(observations) { current ->
            // Keep the painted row when a seek beats the chrome snapshot. Only its exact
            // timeline can take input, and hiding or moving the slider cancels the draft.
            if (!state.sameMedia(current) || current.durationMs <= 0L) return@AnimePlaybackObservation
            val duration = current.durationMs
            val enabled = interactive && state.owns(current)
            val bufferedRange = current.bufferedMs.takeIf {
                current.phase == AnimePlayerPhase.READY && current.assetKey != null &&
                    current.positionMs in 0L until duration && it > current.positionMs
            }?.let { current.positionMs.toFloat()..it.coerceAtMost(duration).toFloat() }
            val draft = preview.value.takeIf { enabled }
            val position = draft?.positionMs ?: current.positionMs
            // Keep a one-minute window through our own edits, never across a new
            // source, duration, automatic seek or a different timeline owner.
            var magnified by remember(timelineFocus, duration) {
                mutableStateOf<Pair<Long, AnimeTimelineWindow>?>(null)
            }
            val zoom = magnified?.takeIf { it.first == current.timelineGeneration }?.second
            val precision = zoom?.takeIf { draft != null || current.positionMs in it.startMs..it.endMs }
            if (enabled && magnified != null && precision == null) SideEffect {
                if (player.state.value.timelineGeneration == current.timelineGeneration) magnified = null
            }
            val bounds = precision ?: remember(duration) { AnimeTimelineWindow(0L, duration) }
            val template = remember(duration) { animeTime(duration).map { if (it.isDigit()) '8' else it }.joinToString("") }
            val clock = metricSlotWidth(template, currentStyle)
            val slot = maxOf(44.dp, clock + 22.dp)
            // Keep both commands reachable before adding a second string of digits.
            // A change from duration to undo must never move the thumb's endpoints.
            val trackMinimum = (rowWidth - gap * 2 - slot - 44.dp).coerceIn(56.dp, 84.dp)
            val room = rowWidth - gap * 2 - trackMinimum
            val endWidth = when {
                room >= slot * 2 -> slot
                room >= maxOf(44.dp, clock) + 44.dp -> 44.dp
                else -> 0.dp
            }
            val startWidth = minOf(slot, (room - endWidth).coerceAtLeast(0.dp))
            val undo = returnPoint?.takeIf { it.owns(current) }
            val undoButton: @Composable (Dp) -> Unit = { width ->
                if (undo != null) {
                    val description = "返回跳转前 ${animeTime(undo.origin)}"
                    DisposableEffect(undo) { onDispose { onReturnFocus(false) } }
                    MotionIconButton(onClick = { onReturn(undo) }, enabled = enabled && !editor.busy,
                        modifier = Modifier.width(width).height(height).onFocusChanged { onReturnFocus(it.hasFocus) }
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        tooltip = if (desktop) "$description · Ctrl+Z" else description) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            AnimeGlassIcon(Icons.Outlined.Undo, description, Modifier.size(17.dp))
                            if (width >= slot) AnimeGlassLabel(animeTime(undo.origin), style = timeStyle, maxLines = 1)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gap)) {
                val jumpButton: @Composable (Dp) -> Unit = { width ->
                    val action = "跳到时间" + if (desktop) " · T" else ""
                    MotionIconButton(onClick = onTimeJump, enabled = enabled && !editor.busy && !current.awaitingSeek,
                        modifier = Modifier.width(width).height(height).focusRequester(timeFocus).semantics {
                            contentDescription = action
                            stateDescription = "总长 ${animeTime(duration)}"
                        }, tooltip = action) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (endWidth > 0.dp || width >= slot || width < clock)
                                AnimeGlassIcon(Icons.Outlined.Schedule, null, Modifier.size(16.dp))
                            if (endWidth == 0.dp && width >= clock) AnimeGlassLabel(animeTime(position), style = currentStyle, maxLines = 1)
                            else if (width >= slot) AnimeGlassLabel(if (precision != null) "精调" else animeTime(duration),
                                style = timeStyle, maxLines = 1)
                        }
                    }
                }
                if (endWidth == 0.dp && undo != null) undoButton(startWidth)
                else if (endWidth == 0.dp) jumpButton(startWidth)
                else if (duration > AnimeTimelineWindow.PRECISION_MS) {
                    val action = if (precision != null) "显示完整进度" else "放大当前一分钟，精细调节进度"
                    MotionIconButton(onClick = {
                        val live = player.state.value
                        if (interactive && state.owns(live) && live.durationMs == duration && !live.inPictureInPicture &&
                            !editor.busy && window.isWindowFocused) {
                            magnified = if (precision == null) live.timelineGeneration to
                                AnimeTimelineWindow.around(live.positionMs, duration) else null
                            onInteraction()
                        }
                    }, enabled = enabled && !editor.busy,
                        modifier = Modifier.width(startWidth).height(height).semantics {
                            contentDescription = action
                            stateDescription = if (precision == null) "已播 ${animeTime(position)}"
                                else "已播 ${animeTime(position)}，精调 ${animeTime(precision.startMs)} 至 ${animeTime(precision.endMs)}"
                        }, tooltip = action) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (startWidth >= slot || startWidth < clock)
                                AnimeGlassIcon(if (precision == null) Icons.Outlined.ZoomIn else Icons.Outlined.ZoomOut,
                                    null, Modifier.size(15.dp))
                            if (startWidth >= clock) AnimeGlassLabel(animeTime(position), style = currentStyle, maxLines = 1)
                        }
                    }
                } else Box(Modifier.width(startWidth).height(height), contentAlignment = Alignment.Center) {
                    AnimeGlassLabel(animeTime(position), style = currentStyle, maxLines = 1)
                }
                MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(surface = MaterialTheme.colorScheme.onSurface)) {
                    val restoreFocus = timelineFocused
                    key(editor, editGeneration, bounds) {
                        var mounted by remember { mutableStateOf(true) }
                        DisposableEffect(Unit) {
                            onDispose {
                                mounted = false
                                if (editor.generation == editGeneration) editor.clear()
                            }
                        }
                        LaunchedEffect(timelineFocus) {
                            if (restoreFocus && interactive && keyboard()) {
                                withFrameNanos { }
                                if (mounted && window.isWindowFocused && keyboard()) runCatching { timelineFocus.requestFocus() }
                            }
                        }
                        fun valid(live: AnimePlayerState): Boolean =
                            mounted && editor.generation == editGeneration && interactive && window.isWindowFocused &&
                                state.owns(live) && !live.inPictureInPicture && live.durationMs == duration &&
                                (live.phase == AnimePlayerPhase.READY || live.ended)

                        fun finish() {
                            if (!mounted || editor.generation != editGeneration) return
                            val requested = preview.value
                            val live = player.state.value
                            editor.clear()
                            if (requested == null || !valid(live)) {
                                if (window.isWindowFocused) onInteraction()
                                return
                            }
                            onSeek(live, requested)
                            val after = player.state.value
                            if (precision != null && state.sameMedia(after) &&
                                after.timelineGeneration == live.timelineGeneration + 1L &&
                                after.lastUserSeekPositionMs == requested.positionMs && after.phase != AnimePlayerPhase.ERROR) {
                                magnified = after.timelineGeneration to precision
                            }
                        }

                        AnimeTimelineSlot(desktop && enabled, bounds, preview,
                            Modifier.weight(1f).height(height), loadThumbnail = player::timelineThumbnail) { track ->
                            MotionSlider(value = position.toFloat(), enabled = enabled,
                                onValueChange = { requested ->
                                    val live = player.state.value
                                    if (valid(live) && editor.adjustment == null) {
                                        val origin = preview.value?.originMs ?: live.positionMs
                                        preview.value = AnimeSeekPreview(origin,
                                            requested.toLong().coerceIn(bounds.startMs, bounds.endMs), fine = precision != null)
                                    }
                                }, valueRange = bounds.range, bufferedRange = bufferedRange, trackOutline = trackOutline,
                                showValueBubble = false, timeline = true,
                                onValueChangeFinished = { if (editor.adjustment == null) finish() },
                                formatValue = { animeSeekTime(it.toLong(), precision != null || draft?.fine == true) },
                                modifier = track.focusRequester(timelineFocus)
                                    .onFocusChanged {
                                        timelineFocused = it.hasFocus
                                        if (!it.hasFocus && mounted && editor.generation == editGeneration &&
                                            editor.adjustment != null) editor.cancel()
                                    }
                                    .timelineCancellation(editor, editGeneration)
                                    .onPreviewKeyEvent { event ->
                                        if (!timelineAdjustmentKey(event.key)) return@onPreviewKeyEvent false
                                        if (event.type == KeyEventType.KeyUp && editor.adjustment == event.key) {
                                            finish()
                                        } else if (event.type == KeyEventType.KeyDown && !editor.touching &&
                                            !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed &&
                                            (editor.adjustment == null || editor.adjustment == event.key)) {
                                            val live = player.state.value
                                            if (valid(live)) {
                                                editor.adjustment = event.key
                                                val origin = preview.value?.originMs ?: live.positionMs
                                                val target = bounds.adjusted(preview.value?.positionMs ?: origin,
                                                    event.key, rtl, event.isShiftPressed)
                                                preview.value = AnimeSeekPreview(origin, target,
                                                    fine = event.isShiftPressed || precision != null, keyboard = true)
                                            }
                                        }
                                        true
                                    }.focusGroup()
                                    .semantics {
                                        contentDescription = if (precision == null) "播放进度，总长 ${animeTime(duration)}"
                                            else "精调 ${animeTime(precision.startMs)} 至 ${animeTime(precision.endMs)}"
                                        stateDescription = animeSeekTime(position, precision != null || draft?.fine == true)
                                    })
                        }
                    }
                }
                if (endWidth > 0.dp) {
                    if (undo != null) undoButton(endWidth)
                    else jumpButton(endWidth)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimeHandoffControls(offer: AnimeHandoffOffer, observations: State<AnimePlayerState>, width: Dp,
    choose: (AnimeHandoffOffer, AnimeHandoffAction) -> Unit) {
    // The timeline already displays the local clock. Reading it here would recompose
    // the entire choice row on every player tick.
    val duration by remember(observations) { derivedStateOf { observations.value.durationMs } }
    val seeking by remember(observations) { derivedStateOf { observations.value.awaitingSeek } }
    val position = offer.positionMs
    val fits = position != null && position in 1L until duration
    val origin = if (offer.change == AnimeHandoffChange.VERSION) "另一版本" else "接力"
    val message = when {
        offer.kept -> "已保留原记录 · 本集暂停保存"
        position != null && !fits -> "$origin ${animeTime(position)} 超出片长或片长未知 · 暂停保存"
        position != null -> {
            val cut = offer.durationMs?.takeIf { kotlin.math.abs(it - duration) > 1_000L }
            if (cut == null) "$origin · 请核对版本，本集暂停保存"
            else "$origin 片长 ${animeTime(cut)}，剪辑可能不同 · 暂停保存"
        }
        offer.change == AnimeHandoffChange.DIFFERENT_EPISODE -> {
            val next = offer.otherEpisode?.let(::animeEpisodeLabel) ?: "另一集"
            val clock = offer.otherPositionMs?.let { " ${animeTime(it)}" }.orEmpty()
            "暂停保存 · 续播已改为 $next$clock"
        }
        offer.change == AnimeHandoffChange.UNVERIFIED -> "集数或类型不符 · 本集暂停保存"
        offer.change == AnimeHandoffChange.WATCHED -> "本集已标为看完 · 暂停保存"
        offer.change == AnimeHandoffChange.UNWATCHED -> "已取消看完标记 · 暂停保存"
        offer.change == AnimeHandoffChange.DRIVE_FILE -> "本集网盘对应已变更 · 暂停保存"
        else -> "续播位置已清除 · 本集暂停保存"
    }
    val actions: @Composable () -> Unit = {
        FlowRow {
            val action: @Composable (String, AnimeHandoffAction) -> Unit = { label, value ->
                MotionTextButton(onClick = { choose(offer, value) }, enabled = !seeking,
                    modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    AnimeGlassLabel(label, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (offer.kept) action("重新选择", AnimeHandoffAction.REVIEW)
            else {
                action("保留记录", AnimeHandoffAction.KEEP)
                action("存本机位置", AnimeHandoffAction.LOCAL)
                if (position != null && fits) action("接回 ${animeTime(position)}", AnimeHandoffAction.SEEK)
            }
        }
    }
    val inline = width >= (if (offer.kept) 292.dp else if (fits) 524.dp else 418.dp)
    if (inline) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AnimeGlassLabel(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        actions()
    } else {
        AnimeGlassLabel(message, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimePlayerControls(player: AnimePlayer, state: AnimePlaybackChrome, observations: State<AnimePlayerState>,
    previous: AnimeEpisode?, next: AnimeEpisode?, onEpisode: (AnimeEpisode) -> Unit,
    onToggle: () -> Unit, onInteraction: () -> Unit,
    previousUpcoming: Boolean, nextUpcoming: Boolean,
    returnPoint: AnimeSeekReturn?, onReturn: (AnimeSeekReturn) -> Unit, onReturnFocus: (Boolean) -> Unit,
    onSeekTo: (AnimePlayerState, AnimeSeekPreview) -> Unit,
    seekPreview: AnimeTimelineEdit, timelineInteractive: Boolean,
    timeFocus: FocusRequester, onTimeJump: () -> Unit,
    workspaceNotice: String?, onDismissNotice: () -> Unit,
    resumeOffer: AnimeResumeOffer?, onResume: (AnimeResumeOffer) -> Unit,
    handoff: AnimeHandoffOffer?, onHandoff: (AnimeHandoffOffer, AnimeHandoffAction) -> Unit,
    nextPreparation: AnimeNextEpisodePreparation?, centralTransport: Boolean, canControl: Boolean, desktop: Boolean, videoRoom: Dp,
    sourceName: String?, onSources: (() -> Unit)?, onSubtitles: (() -> Unit)?,
    fullscreen: Boolean, onFullscreen: () -> Unit, onWatching: (() -> Unit)?, watchingFocus: FocusRequester,
    settingsFocus: FocusRequester, onSettings: () -> Unit, onEffects: () -> Unit, onVolume: (Float?) -> Unit,
    effectsBackdrop: HazeState, effectsInteractive: Boolean, onHoldEffects: (Boolean) -> Unit,
    onHoldSpeed: (Boolean) -> Unit,
    onHoldVolume: (Boolean) -> Unit,
    onPopupShortcut: (KeyEvent) -> Boolean,
    modifier: Modifier = Modifier) {
    val canSeek = canControl && state.hasTimeline
    val trackOutline = if (LocalClearVideoGlass.current) Color.White else Color.Unspecified
    BoxWithConstraints(modifier) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val textWidth = maxWidth / fontScale
        val wide = textWidth >= 380.dp
        val compactDock = videoRoom < 312.dp * fontScale || textWidth < 408.dp
        // The small player has room for one transport row. Reserve the actual
        // episode chooser, settings and fullscreen before adding shortcuts.
        val playButton = !centralTransport && canControl
        val fixedButtons = 1 + listOf(playButton, onWatching != null, desktop).count { it }
        val nextButton = playButton && next != null && !state.ended &&
            maxWidth >= 44.dp * (fixedButtons + 1)
        val previousButton = !centralTransport && canControl && previous != null &&
            (if (desktop) textWidth >= 428.dp && !state.ended else wide)
        val toolSpace = maxWidth - 44.dp * (fixedButtons + listOf(previousButton, nextButton).count { it })
        val showSources = onSources != null && (!compactDock || !canControl || toolSpace >= 44.dp)
        val namedSource = showSources && sourceName != null && textWidth >= (if (desktop) 608.dp else 520.dp)
        val sourceWidth = if (namedSource) 138.dp else if (showSources) 44.dp else 0.dp
        val showSubtitles = onSubtitles != null && (!compactDock || toolSpace >= sourceWidth + 44.dp)
        val actionWidth = maxWidth - toolSpace + sourceWidth + if (showSubtitles) 44.dp else 0.dp
        val timelineWidth = (if (state.hourTimeline) 244.dp else 206.dp) * fontScale
        val showVolume = desktop && canControl && state.supportsVolume && (!compactDock || maxWidth >= actionWidth + 44.dp)
        val speedWidth = 84.dp * fontScale
        val beforeSpeed = actionWidth + if (showVolume) 44.dp else 0.dp
        val showSpeed = desktop && canControl && (!compactDock || maxWidth >= beforeSpeed + speedWidth)
        val desktopActions = beforeSpeed + if (showSpeed) speedWidth else 0.dp
        val effectsKey = state.assetKey?.takeIf {
            desktop && canControl && state.supportsEnhancement && state.hasVideoTracks != false
        }?.let { "anime:$it:${state.sessionGeneration}" }
        val effectsWidth = (187.dp + 142.dp * fontScale).takeIf { effectsKey != null } ?: 0.dp
        val effectsInline = effectsKey != null && maxWidth >= desktopActions + effectsWidth + 18.dp
        val effectsBelow = effectsKey != null && !effectsInline && !compactDock
        val effectsFit = maxWidth >= effectsWidth
        val effects: @Composable () -> Unit = {
            effectsKey?.let {
                AnimeEnhancementDock(observations, it, effectsBackdrop, effectsInteractive, onInteraction, onHoldEffects, onPopupShortcut)
            }
        }
        val inlineTimeline = !desktop && canSeek && maxWidth >= actionWidth + timelineWidth + 6.dp
        val separateTools = desktop && (showSpeed || showVolume) && maxWidth < desktopActions
        val separateUtilities = maxWidth < actionWidth
        val volumeSliderMinimumWidth = desktopActions + (if (effectsInline) effectsWidth else 0.dp) + 112.dp * fontScale
        val showVolumeSlider = showVolume && maxWidth >= volumeSliderMinimumWidth
        val timeline: @Composable (Modifier) -> Unit = { placement ->
            AnimePlayerTimeline(player, state, observations, seekPreview, timelineInteractive, desktop, trackOutline, timeFocus, onTimeJump,
                returnPoint, onReturn, onReturnFocus, onInteraction, onSeekTo, placement)
        }
        val nextEpisode: @Composable () -> Unit = {
            if (nextButton && next != null) AnimeAdjacentButton(next, true, nextUpcoming, desktop,
                onEpisode, preparation = nextPreparation)
        }
        val transport: @Composable () -> Unit = {
            if (!desktop && previousButton && previous != null)
                AnimeAdjacentButton(previous, false, previousUpcoming, desktop, onEpisode)
            if (playButton) {
                val playLabel = if (state.ended) "重播" else if (state.playWhenReady) "暂停" else "播放"
                MotionIconButton(onClick = onToggle, modifier = Modifier.size(44.dp),
                    tooltip = if (desktop) "$playLabel · 空格" else playLabel) {
                    AnimePlayFace(Modifier.size(if (desktop) 34.dp else 33.dp)) { glyph ->
                        if (state.ended) Icon(Icons.Outlined.Replay, playLabel, Modifier.size(22.dp),
                            tint = glyph)
                        else AnimeTransportGlyph(state.playWhenReady, playLabel, glyph,
                            Modifier.size(22.dp))
                    }
                }
            }
            if (desktop && previousButton && previous != null)
                AnimeAdjacentButton(previous, false, previousUpcoming, desktop, onEpisode)
            if (!desktop) nextEpisode()
        }
        val reserve = (if (desktop) 76.dp else 56.dp) +
            (if (canSeek && !inlineTimeline) 48.dp else 0.dp) +
            (if (separateTools || separateUtilities || effectsBelow) 48.dp else 0.dp)
        Column {
            val notice = workspaceNotice ?: state.notice
            if (handoff != null || resumeOffer != null || notice != null) key(handoff, resumeOffer, notice) {
                // A handoff with large text can require several lines. Only the
                // messages may scroll; controls always stay on the video surface.
                Column(Modifier.fillMaxWidth().heightIn(max = (videoRoom - reserve).coerceAtLeast(48.dp))
                    .verticalScroll(rememberScrollState())) {
                    if (handoff != null && canControl) {
                        AnimeHandoffControls(handoff, observations, textWidth, onHandoff)
                    } else if (resumeOffer != null && canSeek) {
                        FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
                            AnimeGlassLabel("新片源的时间轴尚未确认", Modifier.padding(vertical = 9.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            MotionTextButton(onClick = { onInteraction(); onResume(resumeOffer) },
                                modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                                AnimeGlassLabel("接回 ${animeTime(resumeOffer.positionMs)}", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    if (notice != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        AnimeGlassLabel(notice, Modifier.weight(1f).wrapContentWidth(Alignment.Start),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (workspaceNotice != null) MotionIconButton(onClick = { onInteraction(); onDismissNotice() },
                            modifier = Modifier.size(44.dp), tooltip = "关闭提示") {
                            AnimeGlassIcon(Icons.Outlined.Close, "关闭提示", Modifier.size(18.dp))
                        }
                    }
                }
            }
            val playbackTools: @Composable () -> Unit = {
                if (showVolume) key(state.sessionGeneration, state.assetKey, state.episodeId) {
                    DesktopAnimeVolume(observations, showVolumeSlider, effectsBackdrop, effectsInteractive,
                        onVolume, onHoldVolume, onInteraction, trackOutline)
                }
                if (showSpeed) key(state.sessionGeneration, state.assetKey, state.episodeId) {
                    DesktopAnimeSpeed(observations, effectsBackdrop, effectsInteractive, onHoldSpeed, onInteraction, onPopupShortcut) { speed ->
                        if (state.sameMedia(player.state.value)) player.setSpeed(speed)
                    }
                }
            }
            val utilities: @Composable () -> Unit = {
                if (showSources && onSources != null) {
                    val sourceLabel = (sourceName?.let { "切换来源，当前 $it" } ?: "选择播放来源") +
                        if (desktop) " · S" else ""
                    if (namedSource && sourceName != null) MotionTextButton(onClick = onSources,
                        modifier = Modifier.widthIn(max = 138.dp).heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 7.dp),
                    ) {
                        AnimeGlassIcon(Icons.Outlined.SwapHoriz, sourceLabel, Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        AnimeGlassLabel(sourceName, style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else MotionIconButton(onClick = onSources, modifier = Modifier.size(44.dp), tooltip = sourceLabel) {
                        AnimeGlassIcon(Icons.Outlined.SwapHoriz, sourceLabel, Modifier.size(20.dp))
                    }
                }
                if (showSubtitles && onSubtitles != null && state.subtitleLabel != null) {
                    val label = "字幕 · ${state.subtitleLabel}" + if (desktop) " · C" else ""
                    MotionIconButton(onClick = onSubtitles, modifier = Modifier.size(44.dp), tooltip = label) {
                        AnimeGlassIcon(Icons.Outlined.Subtitles, label, Modifier.size(20.dp))
                    }
                }
                if (onWatching != null) MotionIconButton(onClick = onWatching,
                    modifier = Modifier.size(44.dp).focusRequester(watchingFocus), tooltip = "选集、评论与简介") {
                    AnimeGlassIcon(Icons.Outlined.List, "选集、评论与简介", Modifier.size(22.dp))
                }
                if (effectsInline) effects()
                if (desktop) MotionIconButton(onClick = onSettings,
                    modifier = Modifier.size(42.dp).focusRequester(settingsFocus), tooltip = "播放设置") {
                    AnimeGlassIcon(Icons.Outlined.Settings, "播放设置", Modifier.size(19.dp))
                }
            }
            if (canSeek && !inlineTimeline) timeline(Modifier.fillMaxWidth()
                .then(if (desktop) Modifier.padding(horizontal = 6.dp) else Modifier))
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                // Keep transport and fullscreen together. Secondary commands wrap as whole buttons.
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    transport()
                    if (desktop) {
                        nextEpisode()
                        if (!separateTools) playbackTools()
                    }
                    if (inlineTimeline) timeline(Modifier.weight(1f).padding(horizontal = 3.dp))
                    if (!separateUtilities) {
                        if (!inlineTimeline) Spacer(Modifier.weight(1f))
                        utilities()
                    }
                }
                val fullscreenLabel = if (fullscreen) "退出全屏" else "全屏播放"
                MotionIconButton(onClick = onFullscreen, modifier = Modifier.size(44.dp),
                    tooltip = if (desktop) "$fullscreenLabel · F" else fullscreenLabel) {
                    MotionSwap(fullscreen, Modifier.size(24.dp).clearAndSetSemantics { contentDescription = fullscreenLabel }) { expanded ->
                        AnimeGlassIcon(if (expanded) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                            null, Modifier.fillMaxSize())
                    }
                }
            }
            if (separateUtilities || separateTools || effectsBelow) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (separateUtilities) utilities()
                    if (separateTools) playbackTools()
                    if (effectsBelow) {
                        if (effectsFit) effects()
                        else MotionIconButton(onClick = onEffects, modifier = Modifier.size(44.dp), tooltip = "视频增强") {
                            AnimeGlassIcon(Icons.Outlined.Tune, "视频增强", Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopAnimeSpeed(
    observations: State<AnimePlayerState>, backdrop: HazeState, interactive: Boolean,
    onHold: (Boolean) -> Unit, onInteraction: () -> Unit, onPopupShortcut: (KeyEvent) -> Boolean,
    onSpeed: (Float) -> Unit,
) {
    val speed by remember(observations) { derivedStateOf { observations.value.speed } }
    val label = animeSpeedLabel(speed)
    var expanded by remember { mutableStateOf(false) }
    val reportHold by rememberUpdatedState(onHold)
    LaunchedEffect(interactive) { if (!interactive) expanded = false }
    DisposableEffect(interactive && expanded) {
        reportHold(interactive && expanded)
        onDispose { reportHold(false) }
    }
    Box {
        MotionTextButton(onClick = { onInteraction(); expanded = !expanded }, enabled = interactive,
            modifier = Modifier.heightIn(min = 44.dp).widthIn(min = 56.dp)
                .semantics { contentDescription = "播放速度，当前 $label" },
            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) {
            AnimeGlassLabel(label, style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), maxLines = 1)
            AnimeGlassIcon(Icons.Outlined.ExpandMore, null, Modifier.size(15.dp))
        }
        CompactGlassPopover(expanded && interactive, backdrop, onDismiss = { expanded = false },
            aboveAnchor = true, maximumWidth = 188.dp, maximumHeight = 320.dp, onPopupShortcut = onPopupShortcut) {
            Text("播放速度", Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelLarge)
            val speeds = if (speed in animePlaybackSpeedPresets) animePlaybackSpeedPresets
                else (animePlaybackSpeedPresets + speed).sorted()
            speeds.forEach { requested ->
                val current = requested == speed
                MotionTextButton(onClick = {
                    if (interactive && expanded) {
                        onSpeed(requested)
                        onInteraction()
                        expanded = false
                    }
                }, enabled = interactive, modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)
                    .semantics { role = Role.RadioButton; selected = current },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp)) {
                    AnimeGlassLabel(animeSpeedLabel(requested), Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            fontFeatureSettings = "tnum"))
                    if (current) AnimeGlassIcon(Icons.Outlined.Check, null, Modifier.size(16.dp))
                }
            }
        }
    }
}

/** Volume is observed independently of transport and media-time updates. */
@Composable
private fun DesktopAnimeVolume(observations: State<AnimePlayerState>, wide: Boolean,
    backdrop: HazeState, interactive: Boolean, onVolume: (Float?) -> Unit,
    onHold: (Boolean) -> Unit, onInteraction: () -> Unit, trackOutline: Color) {
    val level by remember(observations) { derivedStateOf { observations.value.volume } }
    val percent = (level * 100f).roundToInt()
    val label = if (level == 0f) "取消静音" else "静音"
    val trigger = remember { MutableInteractionSource() }
    val popup = remember { MutableInteractionSource() }
    val triggerHovered by trigger.collectIsHoveredAsState()
    val popupHovered by popup.collectIsHoveredAsState()
    val focused by trigger.collectIsFocusedAsState()
    val keyboardFocus = focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var adjusting by remember { mutableStateOf(false) }
    val contact = remember { { pressed: Boolean -> adjusting = pressed } }
    var expanded by remember { mutableStateOf(false) }
    val wantsPopover = triggerHovered || popupHovered || keyboardFocus || adjusting
    LaunchedEffect(interactive, wide, wantsPopover, keyboardFocus) {
        when {
            wide || !interactive -> expanded = false
            wantsPopover -> {
                if (!expanded && !keyboardFocus) delay(135)
                expanded = true
            }
            else -> {
                delay(240)
                expanded = false
            }
        }
    }
    val visible = expanded && interactive && !wide
    val reportHold by rememberUpdatedState(onHold)
    DisposableEffect(visible) {
        reportHold(visible)
        onDispose { reportHold(false) }
    }

    @Composable
    fun Slider(modifier: Modifier) = MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(surface = MaterialTheme.colorScheme.onSurface),
    ) {
        MotionSlider(level, onValueChange = { onVolume(it) }, onValueChangeFinished = onInteraction, trackOutline = trackOutline,
            formatValue = { "${(it * 100).roundToInt()}%" },
            modifier = modifier.semantics { contentDescription = "播放音量" })
    }
    Box {
        MotionIconButton(onClick = { onVolume(null); onInteraction() }, modifier = Modifier.size(42.dp)
            .semantics { stateDescription = "音量 $percent%" },
            tooltip = if (wide) "$label · M，↑ ↓ 调音量" else null, interactionSource = trigger) {
            VolumeGlyph(level, label)
        }
        if (!wide) CompactGlassPopover(visible, backdrop, onDismiss = { expanded = false },
            aboveAnchor = true, alignToStart = true, maximumWidth = 178.dp,
            scrollContent = false, focusable = false) {
            Column(Modifier.fillMaxWidth().hoverable(popup).playerChromeContact(visible, contact)
                .padding(horizontal = 7.dp, vertical = 3.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    AnimeGlassLabel("音量", style = MaterialTheme.typography.labelMedium)
                    AnimeGlassLabel("$percent%", style = mangaMetricValueStyle(12.sp, 16.sp))
                }
                Slider(Modifier.fillMaxWidth())
            }
        }
    }
    if (wide) Slider(Modifier.width(94.dp).padding(end = 8.dp))
}

internal fun animePreparationLabel(preparation: AnimeNextEpisodePreparation): String = when {
    preparation.phase == AnimePreparationPhase.WAITING && preparation.addressResolved -> "地址已备，等待预读"
    preparation.phase == AnimePreparationPhase.WAITING -> "等待准备资源"
    preparation.phase == AnimePreparationPhase.RESOLVING -> "正在解析地址"
    preparation.phase == AnimePreparationPhase.CACHING -> "正在预读原片"
    preparation.phase == AnimePreparationPhase.DECODING -> "正在准备首帧"
    preparation.phase == AnimePreparationPhase.FAILED -> if (preparation.canRetryAddress) "未取到地址" else "准备未完成"
    preparation.startupFramePrepared -> "首帧已备"
    preparation.bufferedDurationMs != null && preparation.bufferedDurationMs > 0L ->
        "原片已备 ${animeTime(preparation.bufferedDurationMs)}"
    preparation.cachedBytes > 0L -> "原片已备 ${animeBytes(preparation.cachedBytes)}"
    preparation.addressResolved -> "播放地址已解析"
    else -> "等待准备"
}

internal fun animeBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> dev.mangaflow.platform.formatDecimal(bytes / (1024.0 * 1024.0 * 1024.0), 1) + " GiB"
    bytes >= 1024L * 1024L -> dev.mangaflow.platform.formatDecimal(bytes / (1024.0 * 1024.0), 1) + " MiB"
    bytes >= 1024L -> dev.mangaflow.platform.formatDecimal(bytes / 1024.0, 1) + " KiB"
    else -> "$bytes B"
}

@Composable
private fun AnimePlayerEpisodes(
    episodes: List<AnimeEpisode>, currentId: String?, delivery: AnimeEpisodeDelivery?, completed: Set<String>,
    onEpisode: (AnimeEpisode) -> Unit, episodeProgress: Map<String, AnimeWatchProgress>, localEpisodes: Set<String>?,
    episodeAvailability: (String) -> AnimeEpisodeAvailability,
    preparation: AnimeNextEpisodePreparation?, onRetry: (AnimeNextEpisodePreparation) -> Unit,
    requestFind: Boolean, onFindHandled: () -> Unit,
    onSources: (AnimeEpisode) -> Unit,
    active: Boolean, desktopRail: Boolean, modifier: Modifier = Modifier,
) {
    val subjectId = episodes.firstOrNull()?.subjectId
    var group by rememberSaveable(subjectId) { mutableIntStateOf(0) }
    var watchFilter by rememberSaveable(subjectId) { mutableIntStateOf(0) }
    var reversed by rememberSaveable(subjectId) { mutableStateOf(false) }
    var query by rememberSaveable(subjectId) { mutableStateOf("") }
    var searchVisible by rememberSaveable(subjectId) { mutableStateOf(false) }
    var lastSelectedEpisodeId by rememberSaveable(subjectId) { mutableStateOf<String?>(null) }
    var lastScrolledEpisodeId by rememberSaveable(subjectId) { mutableStateOf<String?>(null) }
    var browsingGroup by rememberSaveable(subjectId) { mutableStateOf(false) }
    var locateFocus by remember(subjectId, currentId, active) { mutableStateOf(false) }
    val selectedFocus = remember(subjectId, currentId) { FocusRequester() }
    val touchExploration = LocalTouchExplorationEnabled.current
    val catalogueScroll = rememberLazyGridState()
    val resultScroll = rememberLazyGridState()
    val episodeFinder = remember { DesktopSearchFocus() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val usingKeys = rememberKeyboardNavigation()
    val window = LocalWindowInfo.current
    val toggleFocus = remember(subjectId) { FocusRequester() }
    var requestInput by rememberSaveable(subjectId) { mutableIntStateOf(0) }
    var returnToToggle by remember(subjectId) { mutableStateOf(false) }
    fun openSearch() {
        locateFocus = false
        returnToToggle = false
        requestInput++
        searchVisible = true
    }
    LaunchedEffect(active, requestFind) {
        if (active && requestFind) {
            if (episodes.size > 1 && window.isWindowFocused) openSearch()
            onFindHandled()
        }
    }
    fun dismissSearch(restoreFocus: Boolean = false) {
        if (searchVisible) {
            focus.clearFocus()
            keyboard?.hide()
        }
        returnToToggle = restoreFocus && usingKeys()
        searchVisible = false
        query = ""
    }
    LaunchedEffect(returnToToggle, active) {
        if (returnToToggle && active && !searchVisible) {
            withFrameNanos { }
            if (window.isWindowFocused && usingKeys()) runCatching { toggleFocus.requestFocus() }
        }
        returnToToggle = false
    }
    SearchLayerBackHandler(active && searchVisible && platformKind == PlatformKind.ANDROID) { dismissSearch(true) }
    val native = subjectId?.startsWith("native:") == true
    val (main, extra) = remember(episodes, native) {
        if (native) episodes to emptyList() else episodes.partition { it.kind == AnimeEpisodeKind.MAIN }
    }
    val selectedGroup = if (main.isEmpty() && extra.isNotEmpty()) 1 else if (extra.isEmpty()) 0 else group
    var rangeChoice by rememberSaveable(subjectId, selectedGroup) { mutableIntStateOf(-1) }
    val currentEpisode = remember(episodes, currentId) { episodes.firstOrNull { it.id == currentId } }
    LaunchedEffect(active, currentId, episodes) {
        if (!active || currentId == lastSelectedEpisodeId || browsingGroup) return@LaunchedEffect
        currentEpisode?.let {
            group = if (native || it.kind == AnimeEpisodeKind.MAIN) 0 else 1
            rangeChoice = -1
            lastSelectedEpisodeId = it.id
        }
    }
    val catalogue = if (selectedGroup == 1) extra else main
    val started = remember(subjectId, completed, episodeProgress) {
        episodeProgress.values.asSequence().filter { it.subjectId == subjectId && !it.completed &&
            it.positionMs > 0L && it.episodeId !in completed }.map { it.episodeId }.toSet()
    }
    val filterLabels = listOf("全部", "未看", "在看", "已看")
    fun switchFilter(nextGroup: Int, nextWatch: Int) {
        if (!active || searchVisible || nextGroup == selectedGroup && nextWatch == watchFilter) return
        group = nextGroup
        watchFilter = nextWatch
        rangeChoice = -1
        locateFocus = false
        browsingGroup = true
        catalogueScroll.requestScrollToItem(0)
    }
    // Filter the whole season, before pagination. Explicit search still covers every episode and special.
    val selected = remember(catalogue, watchFilter, completed, started) {
        when (watchFilter) {
            1 -> catalogue.filter { it.id !in completed && it.id !in started }
            2 -> catalogue.filter { it.id in started }
            3 -> catalogue.filter { it.id in completed }
            else -> catalogue
        }
    }
    val term = query.trim()
    val ranges = remember(selected) { if (selected.size > 30) selected.chunked(30) else emptyList() }
    val currentRange = remember(ranges, currentId) {
        ranges.indexOfFirst { range -> range.any { it.id == currentId } }.coerceAtLeast(0)
    }
    val shownRange = rangeChoice.takeIf { it in ranges.indices } ?: currentRange
    val lookup = rememberAnimeEpisodeLookup(episodes, active && searchVisible)
    val visibleEpisodes = if (searchVisible) episodes else ranges.getOrNull(shownRange) ?: selected
    val shown = remember(visibleEpisodes, reversed, term, lookup) {
        val matches = if (term.isBlank()) visibleEpisodes else lookup?.find(term).orEmpty()
        if (reversed) matches.asReversed() else matches
    }
    val scroll = if (searchVisible) resultScroll else catalogueScroll
    val hasGroups = !searchVisible && main.isNotEmpty() && extra.isNotEmpty()
    // Keep a stable header when the first position checkpoint arrives mid-gesture.
    val hasWatchFilter = !searchVisible && (watchFilter != 0 || catalogue.size > 1)
    val hasRanges = !searchVisible && ranges.size > 1
    val preparing = remember(episodes, currentEpisode, preparation?.episodeId, searchVisible) {
        if (searchVisible || currentEpisode == null || preparation == null) null else
            episodes.singleOrNull { it.id == preparation.episodeId && it.subjectId == currentEpisode.subjectId &&
                it.id != currentEpisode.id }
    }
    val rangeOrder = remember(ranges, reversed) {
        if (reversed) ranges.indices.reversed().toList() else ranges.indices.toList()
    }
    val rangeLabels = remember(ranges, rangeOrder) {
        rangeOrder.map { index ->
            val range = ranges[index]
            val first = range.first().number
            val last = range.last().number
            when {
                first <= 0 || last <= 0 || !first.isFinite() || !last.isFinite() || first > last -> "第 ${index + 1} 组"
                first == last -> animeEpisodeNumber(first)
                else -> "${animeEpisodeNumber(first)}–${animeEpisodeNumber(last)}"
            }
        }
    }
    fun play(chosen: AnimeEpisode) {
        if (!active || query.trim() != term || chosen.subjectId != subjectId) return
        browsingGroup = false
        if (searchVisible) {
            group = if (native || chosen.kind == AnimeEpisodeKind.MAIN) 0 else 1
            watchFilter = 0
            rangeChoice = -1
            lastScrolledEpisodeId = null
            dismissSearch()
        }
        onEpisode(chosen)
    }
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier.motionInputGate(active).animeLocalFind(active, searchVisible, episodes.size > 1,
        onFind = ::openSearch, onDismiss = { dismissSearch(true) })) {
        val narrow = maxWidth < 340.dp * fontScale
        val panelPadding = if (narrow) 9.dp else 16.dp
        val listRows = desktopRail || term.isNotBlank() || maxWidth < 226.dp * fontScale
        val columns = if (listRows) 1 else animeEpisodeGridColumns(maxWidth - panelPadding * 2, fontScale)
        val compactFilter = (hasGroups || hasWatchFilter) && (narrow || maxHeight < 406.dp * fontScale)
        val showFilterCount = maxWidth >= 152.dp + (if (hasGroups) 147.dp else 110.dp) * fontScale
        val filterHeight = (if (!compactFilter && hasGroups) 44.dp else 0.dp) + (if (hasRanges) 52.dp else 0.dp) +
            (if (!compactFilter && hasWatchFilter) 52.dp else 0.dp) + (if (preparing != null) 44.dp else 0.dp)
        // The portrait split can leave less than 110dp for this whole pane. Let the filters
        // scroll away in that case, always keeping the search and locate actions in reach.
        val scrollFilters = filterHeight > 0.dp && maxHeight < (filterHeight + 140.dp) * fontScale
        val countInList = narrow && term.isNotEmpty() && shown.isNotEmpty() && maxHeight >= 132.dp * fontScale
        val offset = if (scrollFilters || countInList) 1 else 0
        LaunchedEffect(active, currentId, shown, lastScrolledEpisodeId, searchVisible, offset, browsingGroup, locateFocus) {
            if (!active || searchVisible || browsingGroup || currentId == lastScrolledEpisodeId && !locateFocus)
                return@LaunchedEffect
            val index = shown.indexOfFirst { it.id == currentId }
            if (index >= 0) {
                withFrameNanos { }
                val viewport = scroll.layoutInfo
                val item = viewport.visibleItemsInfo.firstOrNull { it.key == currentId }
                if (!scroll.isScrollInProgress && (item == null || item.offset.y < 0 ||
                        item.offset.y + item.size.height > viewport.viewportEndOffset)) {
                    scroll.scrollToItem(index + offset)
                }
                if (locateFocus) {
                    withFrameNanos { }
                    if (locateFocus && usingKeys() && window.isWindowFocused && !touchExploration &&
                        !scroll.isScrollInProgress && scroll.layoutInfo.visibleItemsInfo.any { it.key == currentId })
                        runCatching { selectedFocus.requestFocus() }
                    locateFocus = false
                }
                lastScrolledEpisodeId = currentId
            }
        }
        val filters: @Composable () -> Unit = {
            val inset = if (scrollFilters) 0.dp else panelPadding
            if (preparation != null && preparing != null) {
                val phase = animePreparationLabel(preparation)
                val title = animeEpisodeLabel(preparing)
                val source = preparation.sourceName?.takeIf { it.isNotBlank() }
                val summary = listOfNotNull(title, phase, source).joinToString(" · ")
                Row(Modifier.fillMaxWidth().padding(horizontal = inset).heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (narrow) "下一集 · $phase" else summary,
                        Modifier.weight(1f).semantics { contentDescription = summary },
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (preparation.canRetryAddress || preparation.canRetryMedia) {
                        val action = if (preparation.canRetryAddress) "重试原线路" else "重试预读"
                        MotionTextButton({ onRetry(preparation) }, enabled = active,
                            modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = "$title · $action" },
                            contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text(if (narrow) "重试" else action, maxLines = 1)
                        }
                    }
                }
            }
            if (!compactFilter && hasGroups) FittedChoiceTabs(listOf("正片", "特别篇等"), selectedGroup,
                choose = { switchFilter(it, watchFilter) },
                modifier = Modifier.padding(horizontal = inset).widthIn(max = 280.dp), enabled = active)
            if (!compactFilter && hasWatchFilter) FittedChoiceTabs(filterLabels, watchFilter,
                choose = { switchFilter(selectedGroup, it) },
                modifier = Modifier.padding(horizontal = inset, vertical = 4.dp), enabled = active)
            if (hasRanges) FittedChoiceTabs(rangeLabels, rangeOrder.indexOf(shownRange), choose = { index ->
                if (active) {
                    browsingGroup = true
                    locateFocus = false
                    rangeChoice = rangeOrder[index]
                    catalogueScroll.requestScrollToItem(offset)
                }
            }, modifier = Modifier.padding(horizontal = inset, vertical = 4.dp), enabled = active)
        }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = panelPadding, end = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (searchVisible) {
                    val match = shown.singleOrNull()?.takeIf { term.isNotEmpty() }
                    val count = when {
                        term.isBlank() -> "共 ${episodes.size} 集"
                        lookup == null && episodes.isNotEmpty() -> "查找中"
                        else -> "${shown.size} / ${episodes.size} 集"
                    }
                    ChapterSearchField(query, {
                        if (active && searchVisible && it != query) {
                            query = it
                            resultScroll.requestScrollToItem(0)
                        }
                    }, requestInput, active, Modifier.weight(1f).semantics { stateDescription = count },
                        onOpenMatch = match?.let { single -> { play(single) } },
                        openMatchKey = match, acceptNumpadEnter = true, submitSingleMatch = true,
                        showKeyboardOnOpen = platformKind == PlatformKind.ANDROID,
                        showFindShortcut = !narrow, subject = "剧集",
                        placeholder = if (narrow) "集号或标题" else "搜索全部剧集", paneFocus = episodeFinder)
                    if (!narrow) Text(count, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                } else if (compactFilter) {
                    // One stable selector covers both episode kind and progress. A new
                    // checkpoint can change the count, but must not dismiss an open menu.
                    val labels = remember(hasGroups) {
                        if (!hasGroups) filterLabels else listOf("正片", "正片未看", "正片在看", "正片已看",
                            "特别篇", "特别篇未看", "特别篇在看", "特别篇已看")
                    }
                    val captions = remember(hasGroups) {
                        if (hasGroups) listOf("正片", "特别篇等").flatMap { kind -> filterLabels.map { "$kind · $it" } }
                        else filterLabels.map { "$it · 剧集" }
                    }
                    val selectedIndex = if (hasGroups) selectedGroup * filterLabels.size + watchFilter else watchFilter
                    val count = "${selected.size} 集"
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        ChoiceMenu(labels, selectedIndex, { index ->
                            switchFilter(if (hasGroups) index / filterLabels.size else selectedGroup, index % filterLabels.size)
                        }, enabled = active, modifier = Modifier.weight(1f, fill = false).semantics {
                            stateDescription = "${captions[selectedIndex]}，共 $count"
                        }, captions = captions)
                        if (showFilterCount) Text(count,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                } else if (watchFilter == 0) AnimeEpisodeCount(selected, completed, Modifier.weight(1f))
                else Text("${filterLabels[watchFilter]} · ${selected.size} 集", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (currentEpisode != null && !searchVisible) {
                    val label = "定位当前集 · " + animeEpisodeLabel(currentEpisode)
                    MotionIconButton(onClick = {
                        group = if (native || currentEpisode.kind == AnimeEpisodeKind.MAIN) 0 else 1
                        browsingGroup = false
                        locateFocus = usingKeys() && !touchExploration
                        watchFilter = 0
                        rangeChoice = -1
                        lastScrolledEpisodeId = null
                    }, enabled = active, modifier = Modifier.size(44.dp), tooltip = label) {
                        Icon(Icons.Outlined.MyLocation, label, Modifier.size(18.dp))
                    }
                }
                if (episodes.size > 1 || searchVisible) {
                    val searchLabel = if (searchVisible) "退出剧集查找"
                        else if (platformKind == PlatformKind.DESKTOP) "查找剧集 · Ctrl+F" else "查找剧集"
                    MotionIconButton(onClick = { if (searchVisible) dismissSearch(true) else openSearch() },
                        enabled = active, modifier = Modifier.size(44.dp).focusRequester(toggleFocus), tooltip = searchLabel) {
                        Icon(if (searchVisible) Icons.AutoMirrored.Outlined.ArrowBack else Icons.Outlined.Search,
                            searchLabel, Modifier.size(19.dp))
                    }
                    ChapterOrderControl(reversed, active, compact = narrow || searchVisible) {
                        val visible = scroll.layoutInfo.visibleItemsInfo
                        val anchor = visible.firstOrNull { it.key == currentId }
                            ?: visible.firstOrNull { it.key is String }
                        val index = anchor?.index?.minus(offset)
                        val target = if (index != null && index in shown.indices) shown.lastIndex - index + offset else 0
                        reversed = !reversed
                        scroll.requestScrollToItem(target)
                    }
                }
            }
            if (!scrollFilters) filters()
            AnimeFindResultsBox(episodeFinder, active && searchVisible, Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize().dismissSearchKeyboardOnScroll(active && searchVisible),
                    state = scroll, userScrollEnabled = active,
                    contentPadding = PaddingValues(start = panelPadding, end = panelPadding, top = 4.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(if (listRows) 3.dp else 8.dp)) {
                    if (scrollFilters) item(key = Long.MIN_VALUE, span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth()) { filters() }
                    }
                    if (countInList) item(key = Long.MAX_VALUE, span = { GridItemSpan(maxLineSpan) }) {
                        val hint = if (shown.size == 1 && platformKind == PlatformKind.DESKTOP) " · 回车选择" else ""
                        Text("匹配 ${shown.size} / ${episodes.size} 集$hint",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        if (term.isNotBlank() && lookup == null && episodes.isNotEmpty()) AnimeDiscoveryLoading("正在查找集数")
                        else if (!searchVisible && watchFilter != 0) AnimeMessage("当前分组没有${filterLabels[watchFilter]}的剧集",
                            action = "查看全部", onAction = {
                                watchFilter = 0
                                rangeChoice = -1
                                lastScrolledEpisodeId = null
                            })
                        else AnimeMessage(if (term.isBlank()) "暂无集数" else "没有匹配的集数",
                            action = if (term.isNotBlank()) "清除查找" else null, onAction = { query = "" })
                    }
                    items(shown, key = { it.id }, contentType = { "episode" }) { episode ->
                        val saved = localEpisodes?.contains(episode.id)
                        AnimeEpisodeTile(episode, availability = if (saved == true) AnimeEpisodeAvailability.MATCHED
                            else episodeAvailability(episode.id), localAvailable = saved,
                            progress = episodeProgress[episode.id]?.takeIf { it.subjectId == episode.subjectId },
                            watched = episode.id in completed,
                            selectionLabel = (delivery?.label ?: "当前集").takeIf { episode.id == currentId },
                            delivery = delivery.takeIf { episode.id == currentId },
                            modifier = if (!searchVisible && episode.id == currentId) Modifier.focusRequester(selectedFocus) else Modifier,
                            enabled = active, listRow = listRows, titleFirst = term.isNotBlank(),
                            mobileDirectory = listRows && !desktopRail, narrowIdentity = listRows && narrow,
                            onPlay = { play(episode) },
                            onSources = {
                                if (searchVisible) { keyboard?.hide(); focus.clearFocus() }
                                onSources(episode)
                            })
                    }
                }
                if (desktopRail) DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}
