package dev.mangaflow.anime.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import dev.mangaflow.anime.AnimePlaybackAsset
import dev.mangaflow.enhancement.engine.EngineModel
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.sha256
import dev.mangaflow.storage.addObservedDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone

data class AnimePlayerRequest(
    val asset: AnimePlaybackAsset,
    val positionMs: Long = 0L,
    val playWhenReady: Boolean = true,
    val localMedia: AnimeLocalMedia? = null,
    val bypassMediaCache: Boolean = false,
    /** Rechecked when an online startup stalls or encounters a retryable transport failure. */
    val hasStartupAlternative: (() -> Boolean)? = null,
    /** An opt-in native backend reports an unbroken opening wait, not a transport or decoder error. */
    val onStartupWaitExpired: (suspend (Long, Boolean) -> Unit)? = null,
    val catalogueDurationMs: Long? = null,
    /** Prior playback can expose a station placeholder without defining the end of a different cut. */
    val shortMediaReferenceDurationMs: Long? = catalogueDurationMs,
)

/** EOF can also come from a truncated stream or a server closing the connection early. */
internal fun isNearAnimeEpisodeEnd(positionMs: Long, durationMs: Long, catalogueDurationMs: Long?): Boolean {
    if (positionMs <= 0L || durationMs <= 0L) return false
    if (positionMs < durationMs - (durationMs / 30L).coerceIn(250L, 3_000L)) return false
    val expected = catalogueDurationMs?.takeIf { it > 0L } ?: return true
    return positionMs >= expected - maxOf(60_000L, expected / 5L)
}

/** Native engine construction failed before the source could be evaluated. */
internal class AnimePlayerInitializationException(message: String, cause: Throwable) :
    IllegalStateException(message, cause)

data class AnimeStartupCacheRequest(
    val asset: AnimePlaybackAsset,
    val positionMs: Long,
    val targetDurationMs: Long,
    val maximumBytes: Long,
    val validUntil: Long,
)

/** Resident original-media bytes for the requested range; a transfer count is not a readiness count. */
data class AnimeStartupCacheResult(
    val bytes: Long,
    val bufferedDurationMs: Long? = null,
    val detail: String? = null,
    val retryable: Boolean = true,
)

data class AnimePreparedVideoRequest(
    val asset: AnimePlaybackAsset,
    val sessionGeneration: Long,
    val timelineGeneration: Long,
    val startMs: Long,
    val endMs: Long,
    val width: Int,
    val height: Int,
    val model: EngineModel,
    val maximumSourceBytes: Long,
    val maximumResultBytes: Long,
    /** The configured window before clipping the final interval to the episode duration. */
    val targetWindowMs: Long = endMs - startMs,
)

data class AnimePreparedVideoWindow(
    val startMs: Long,
    val endMs: Long,
    val frames: Int,
    val bytes: Long,
    val modelName: String,
    val outputWidth: Int,
    val outputHeight: Int,
    val processingMillis: Long,
    val framesUsed: Long = 0L,
    val lastUsedAt: Long = 0L,
    val usageIsSampled: Boolean = false,
)

private fun AnimePreparedVideoRequest.sameWindowInputs(previous: AnimePreparedVideoRequest): Boolean =
    asset == previous.asset && sessionGeneration == previous.sessionGeneration && model == previous.model &&
        width == previous.width && height == previous.height && targetWindowMs == previous.targetWindowMs &&
        maximumSourceBytes == previous.maximumSourceBytes && maximumResultBytes == previous.maximumResultBytes

/** In-flight work and speculative forward reuse belong to one timeline. */
internal fun AnimePreparedVideoRequest.canReuse(
    previous: AnimePreparedVideoRequest,
    window: AnimePreparedVideoWindow,
    positionMs: Long,
): Boolean = sameWindowInputs(previous) && timelineGeneration == previous.timelineGeneration &&
    endMs - startMs == previous.endMs - previous.startMs && window.bytes in 1L..maximumResultBytes &&
    window.endMs > maxOf(positionMs, startMs) && window.startMs < endMs

/** Only completed frames covering this playhead can be rebound after a seek. */
internal fun AnimePreparedVideoRequest.canRestoreAt(
    previous: AnimePreparedVideoRequest,
    window: AnimePreparedVideoWindow,
    positionMs: Long,
): Boolean = sameWindowInputs(previous) && timelineGeneration >= previous.timelineGeneration &&
    window.frames > 0 && window.bytes in 1L..maximumResultBytes && positionMs in window.startMs until window.endMs

enum class AnimePlayerPhase { IDLE, OPENING, READY, ENDED, ERROR, RELEASED }

enum class AnimeVideoScale { FIT, FILL, ZOOM }
enum class AnimeTrackKind { AUDIO, SUBTITLE, VIDEO }
enum class AnimePlayerCapability {
    AUDIO_TRACKS, SUBTITLE_TRACKS, VIDEO_TRACKS, AUTOMATIC_AUDIO_TRACK,
    VIDEO_SCALE, VOLUME, PICTURE_IN_PICTURE, BACKGROUND_AUDIO, BUFFER_CONTROL, VIDEO_ENHANCEMENT, MODEL_ENHANCEMENT,
}

data class AnimePlayerTrack(
    val id: String,
    val kind: AnimeTrackKind,
    val label: String,
    val language: String? = null,
    val selected: Boolean = false,
)

/** Menu intent only, kept out of the playback controller's observation stream. */
internal sealed interface AnimeTrackMenuChoice {
    data object Automatic : AnimeTrackMenuChoice
    data class Fixed(val trackId: String) : AnimeTrackMenuChoice
}

internal data class AnimeTrackMenuChoices(val video: AnimeTrackMenuChoice?, val audio: AnimeTrackMenuChoice?)

internal class AnimeTrackMenuChoiceReceipt(snapshot: AnimePlayerState, private val choices: AnimeTrackMenuChoices) {
    private val session = snapshot.sessionGeneration
    private val asset = snapshot.assetKey
    private val episode = snapshot.episodeId
    private val tracks = snapshot.tracks

    fun forSnapshot(snapshot: AnimePlayerState): AnimeTrackMenuChoices? = choices.takeIf {
        session == snapshot.sessionGeneration && asset == snapshot.assetKey &&
            episode == snapshot.episodeId && tracks === snapshot.tracks
    }
}

internal interface AnimeTrackMenuChoiceSource {
    val trackMenuChoices: StateFlow<AnimeTrackMenuChoiceReceipt?>
}

data class AnimeRealtimeFrameRequest(val model: EngineModel, val targetFps: Double?, val automatic: Boolean = false)

/** Observed CPU wall times for the native submission/hand-off stages. */
data class AnimeRealtimeStageTimings(
    val captureSubmitNanos: Long? = null,
    val captureWaitNanos: Long? = null,
    val inferenceRecordNanos: Long? = null,
    val inferenceSubmitWaitNanos: Long? = null,
    val publishSubmitNanos: Long? = null,
    val publishWaitNanos: Long? = null,
    val repeatedInputPairs: Long? = null,
    val hardCutInputPairs: Long? = null,
)

data class AnimeVideoDecoderEvidence(
    val name: String,
    val hardwareAccelerated: Boolean?,
)

data class AnimeRealtimeMotionState(
    val modelName: String,
    val phase: AnimeVideoEnhancementPhase,
    val detail: String,
    val synthesizedFrames: Long = 0L,
    val graphFps: Double? = null,
    val generationFps: Double? = null,
    val inferenceNanos: Long? = null,
    /** Measured at the interpolation program's actual input, before subsequent upscaling. */
    val inputWidth: Int? = null,
    val inputHeight: Int? = null,
    /** Resolved from this program's source timestamps/display ceiling; never an output receipt. */
    val targetFps: Double? = null,
    /** Interpolated PTS matched by the final video-output release callback; not physical Present. */
    val outputInterpolatedFrames: Long? = null,
    val stageTimings: AnimeRealtimeStageTimings? = null,
)

internal fun AnimeRealtimeMotionState.withoutTimelineSamples(): AnimeRealtimeMotionState = copy(
    synthesizedFrames = 0L, graphFps = null, generationFps = null, inferenceNanos = null,
    inputWidth = null, inputHeight = null, targetFps = null, outputInterpolatedFrames = null, stageTimings = null,
)

/** mpv property observations; filter throughput and delayed-frame estimates are not display presentation. */
data class AnimeNativeVideoStatistics(
    val sampledAtMillis: Long,
    val hardwareDecoder: String?,
    val videoOutput: String?,
    val decoderDroppedFrames: Long?,
    val outputDroppedFrames: Long?,
    val estimatedFilterFps: Double?,
    val estimatedDelayedFrames: Long?,
    /** Frame size after the video filters, before the video renderer's scaling and shaders. */
    val filterOutputSize: IntSize? = null,
    /** mpv's decoded input size, without the container-size fallback. */
    val decoderInputSize: IntSize? = null,
    /** DirectML spatial output corroborated by its live model receipt and native filter dimensions. */
    val confirmedSpatialOutputSize: IntSize? = null,
    /** Measured video area in the renderer's published buffer, independent of model scale. */
    val renderedVideoSize: IntSize? = null,
    val avSyncSeconds: Double? = null,
)

/** Native compressed-buffer observations. Missing measurements are deliberately not inferred from targets. */
data class AnimeBufferMetrics(
    val allocatedBytes: Long? = null,
    val forwardBytes: Long? = null,
    val backBytes: Long? = null,
    val targetForwardBytes: Long? = null,
    val targetBackBytes: Long? = null,
    val sampledAtMillis: Long? = null,
    val detail: String? = null,
    val targetDurationMs: Long? = null,
    val refillBelowMs: Long? = null,
    val isLoading: Boolean? = null,
)

/** Buffer times are targets, not a claim about memory use or startup latency. */
data class AnimePlayerOptions(
    val backgroundAudio: Boolean = false,
    val bufferMinMs: Int = 50_000,
    val bufferMaxMs: Int = 120_000,
    val bufferStartMs: Int = 1_500,
    val bufferRebufferMs: Int = 3_000,
    val automaticRecoveryAttempts: Int = 2,
    val videoEnhancement: AnimeVideoEnhancementMode = AnimeVideoEnhancementMode.OFF,
    val enhancementScale: Int = 2,
    val enhancementModel: EngineModel? = null,
    val preparedVideoModel: EngineModel? = null,
    val realtimeFrames: AnimeRealtimeFrameRequest? = null,
    val bufferForwardBytes: Long = 64L * 1024L * 1024L,
    val bufferBackBytes: Long = 8L * 1024L * 1024L,
    val bufferRefillNearTarget: Boolean = true,
    /** Raw user viewing intent; resource-driven projection changes do not increment it. */
    val realtimeMotionIntent: Long = 0L,
    /** A manual 2× choice may run a desktop shader even at the source's display size. */
    val enhanceAtNativeSize: Boolean = false,
    /** Display evidence belongs to this media session. A next-episode configure can precede open. */
    val enhancementSessionGeneration: Long? = null,
    val enhancementProtection: AnimeEnhancementProtection? = null,
    /** The desktop player may switch the built-in medium shader to the light one under load. */
    val allowLightAnime4kFallback: Boolean = false,
    /** Android may restore originals at 1× when the combined preset cannot sustain 2×. */
    val adaptiveVideoScale: Boolean = false,
) {
    /** A small refill band preserves the saved low/high watermarks and bounds request churn. */
    val effectiveBufferRefillMs: Int get() = if (!bufferRefillNearTarget) bufferMinMs else
        maxOf(bufferMinMs, bufferMaxMs - minOf(5_000, maxOf(1_000, bufferMaxMs / 10)))
            .coerceAtMost(bufferMaxMs)

    fun requireValid() {
        require(if (videoEnhancement == AnimeVideoEnhancementMode.MODEL)
            enhancementScale in setOf(1, 2, 4) && enhancementModel?.nativeScale == enhancementScale
        else enhancementScale in 1..2 && enhancementModel == null) { "实时模型与所选倍率不兼容" }
        require(preparedVideoModel == null || preparedVideoModel.nativeScale in setOf(1, 2, 4))
        require(realtimeFrames?.targetFps?.let { it.isFinite() && it in 1.0..240.0 } != false)
        require(bufferStartMs >= 0 && bufferRebufferMs >= 0 && bufferMinMs >= 0 && bufferMaxMs > 0) {
            "缓冲时间不能为负，最大缓冲时间必须大于零"
        }
        require(bufferMinMs >= bufferStartMs && bufferMinMs >= bufferRebufferMs && bufferMaxMs >= bufferMinMs) {
            "最大缓冲须不小于最小缓冲，最小缓冲须不小于起播和恢复缓冲"
        }
        require(automaticRecoveryAttempts >= 0) { "自动恢复次数不能为负" }
        require(bufferForwardBytes > 0L && bufferBackBytes >= 0L) { "前方缓冲容量必须大于零，回看容量不能为负" }
    }
}

/** Immutable cumulative sample. StateFlow may conflate intermediate samples, so the
 * current one must also account for every earlier fragment of this session. */
class AnimeVisibleWatch private constructor(
    internal val millis: Long,
    private val tick: Long,
    private val endedAt: Long,
    private val zone: TimeZone,
    private val previousMillis: Long,
    private val previousDays: Map<String, Long>,
) {
    internal fun days(): Map<String, Long> =
        addObservedDuration(previousDays, millis - previousMillis, endedAt, zone)

    internal companion object {
        fun advance(before: AnimeVisibleWatch?, delta: Long, tick: Long, endedAt: Long): AnimeVisibleWatch? {
            if (delta <= 0L || before != null && tick <= before.tick) return before
            // Capture the civil clock with the output, not when the library writer happens
            // to run. Changing system zone must not move previously counted minutes.
            val zone = TimeZone.currentSystemDefault()
            if (before == null) return AnimeVisibleWatch(delta, tick, endedAt, zone, 0L, emptyMap())
            // Both backends report elapsed output time, never a media-position delta.
            // An overlapping sample contributes only the tail after the previous tick.
            val gap = tick - before.tick
            val accepted = minOf(delta, gap, Long.MAX_VALUE - before.millis)
            if (accepted <= 0L) return before
            val elapsed = before.millis + accepted
            val expectedEnd = before.endedAt + accepted
            if (gap == accepted && zone == before.zone && endedAt - expectedEnd in -2L..2L)
                return AnimeVisibleWatch(elapsed, tick, expectedEnd, zone, before.previousMillis, before.previousDays)
            // Close a stall, seek, pause or clock discontinuity on its original date.
            return AnimeVisibleWatch(elapsed, tick, endedAt, zone, before.millis, before.days())
        }
    }
}

data class AnimePlayerState(
    val sessionGeneration: Long = 0L,
    /** Seek invalidates prepared frames and measurements without changing the saved episode identity. */
    val timelineGeneration: Long = 0L,
    val assetKey: String? = null,
    val episodeId: String? = null,
    val phase: AnimePlayerPhase = AnimePlayerPhase.IDLE,
    val playWhenReady: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = -1L,
    /** Absolute end of the buffered timeline. -1 means the backend cannot report it. */
    val bufferedMs: Long = -1L,
    val speed: Float = 1f,
    val error: String? = null,
    val isBuffering: Boolean = false,
    val notice: String? = null,
    /** null means this backend does not expose an actual rendered-frame acknowledgement. */
    val firstFrameRendered: Boolean? = null,
    val firstFrameAtMillis: Long? = null,
    val tracks: List<AnimePlayerTrack> = emptyList(),
    val capabilities: Set<AnimePlayerCapability> = emptySet(),
    val videoScale: AnimeVideoScale = AnimeVideoScale.FIT,
    val volume: Float = 1f,
    val recoveryAttempt: Int = 0,
    val inPictureInPicture: Boolean = false,
    /** Actual received media bytes per second; -1 means unavailable. */
    val downloadBytesPerSecond: Long = -1L,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val videoEnhancement: AnimeVideoEnhancementState = AnimeVideoEnhancementState(),
    /** A local renderer failure is not evidence that another provider should be selected. */
    val sourceRecoveryAllowed: Boolean = true,
    /** The platform observed a first-start failure that can benefit from resolving the same line again. */
    val refreshSourceOnStartupFailure: Boolean = false,
    /** The stream ended before the observed playhead reached the episode end. */
    val prematureEnd: Boolean = false,
    /** null until track discovery; false requires observed audio tracks and no video group. */
    val hasVideoTracks: Boolean? = null,
    /** Native playback is temporarily suppressed, for example by audio focus loss. */
    val playbackSuppressed: Boolean = false,
    val preEnhanced: Boolean = false,
    val sourceFps: Double? = null,
    val displayRefreshHz: Double? = null,
    /** Native decoder output is not a display presentation acknowledgement. */
    val decoderOutputFrames: Long? = null,
    val droppedFrames: Long? = null,
    val presentedFps: Double? = null,
    val presentedFrames: Long? = null,
    val frameMetrics: AnimePlaybackFrameMetrics? = null,
    val preparedVideoWindow: AnimePreparedVideoWindow? = null,
    /** A detached completed window still occupies memory/disk until reused or explicitly evicted. */
    val preparedVideoRetainedBytes: Long = 0L,
    val preparedVideoIssue: String? = null,
    val realtimeMotion: AnimeRealtimeMotionState? = null,
    val nativeVideoStatistics: AnimeNativeVideoStatistics? = null,
    val bufferMetrics: AnimeBufferMetrics? = null,
    /** Measured bounds of the playback surface in pixels, including any letterboxing. */
    val playbackViewportSize: IntSize? = null,
    internal val visibleWatch: AnimeVisibleWatch? = null,
    /** Cumulative upstream bytes for this online media session. Local cache hits are excluded. */
    val receivedNetworkBytes: Long? = null,
    /** Policy actually sent to this session, independent of optional diagnostics and render receipts. */
    val enhancementProtection: AnimeEnhancementProtection? = null,
    val enhancementIntent: Long = 0L,
    val videoDecoder: AnimeVideoDecoderEvidence? = null,
    /** The last explicit replay from EOF whose native playhead left the end, within this media session. */
    val completedReplayTimeline: Long? = null,
    /** Last accepted explicit seek target; a native backend rebuild is not a user seek. */
    internal val lastUserSeekPositionMs: Long? = null,
    /** A seek from this exact timeline, distinct from a carried recovery target. */
    internal val userSeekTimeline: Long? = null,
    /** Requested positions paint immediately. Checkpoints wait for the native command. */
    internal val awaitingSeek: Boolean = false,
    /** Only a controller-issued jump to this episode's end may carry next-episode startup
     * over one seek. A user seek, replay, renderer reopen or session change clears it. */
    internal val endingSkipFromTimeline: Long? = null,
) {
    internal fun ownsNextStartup(timeline: Long): Boolean = timelineGeneration == timeline ||
        endingSkipFromTimeline == timeline && timelineGeneration == timeline + 1L && userSeekTimeline == null &&
            (ended || phase == AnimePlayerPhase.READY && playWhenReady && !playbackSuppressed)

    /** Cumulative elapsed visible video playback in this session; null without native observations. */
    val visibleWatchMillis: Long? get() = visibleWatch?.millis
    val ended: Boolean get() = phase == AnimePlayerPhase.ENDED
    val isPlaying: Boolean get() = phase == AnimePlayerPhase.READY && playWhenReady && !isBuffering
    val bufferedAheadMs: Long get() = if (bufferedMs < 0) -1L else (bufferedMs - positionMs).coerceAtLeast(0L)
}

interface AnimePlayer {
    val state: StateFlow<AnimePlayerState>
    suspend fun timelineThumbnail(positionMs: Long): ImageBitmap? = null
    /** Optional original-media bytes confirmed in the backend's playback cache. */
    suspend fun cacheStartup(asset: AnimePlaybackAsset, byteLimit: Long, validUntil: Long): Long = 0L
    suspend fun prepareStartupCache(request: AnimeStartupCacheRequest): AnimeStartupCacheResult =
        AnimeStartupCacheResult(cacheStartup(request.asset, request.maximumBytes, request.validUntil))
    /** Player-thread observations. A native renderer may retire a parked decoder on pause. */
    val startupFrameSupported: Boolean get() = false
    fun retainsStartupFrame(asset: AnimePlaybackAsset): Boolean = false
    /** True requires a retained native backend with a decoded frame for the exact start position. */
    suspend fun prepareStartup(asset: AnimePlaybackAsset, positionMs: Long, byteLimit: Long, validUntil: Long): Boolean =
        false
    fun discardStartup(asset: AnimePlaybackAsset? = null) {}
    suspend fun prepareVideoWindow(request: AnimePreparedVideoRequest): Boolean = false
    /** Player-thread, cache-only handoff. A hit installs a consumer and starts its frame-use count at zero. */
    fun restorePreparedVideoAt(request: AnimePreparedVideoRequest, positionMs: Long): Boolean = false
    fun noteVideoPreparationIssue(detail: String?) {}
    fun discardPreparedVideo(retainReusable: Boolean = false) {}
    fun open(request: AnimePlayerRequest)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long, userInitiated: Boolean = true)
    fun skipEnding(expected: AnimePlayerState)
    fun setSpeed(speed: Float)
    fun configure(options: AnimePlayerOptions)
    fun setVideoScale(scale: AnimeVideoScale)
    fun setVolume(volume: Float)
    /** null disables subtitles; automatic audio/video requires the corresponding capability. */
    fun selectTrack(kind: AnimeTrackKind, id: String?)
    fun setForeground(foreground: Boolean)
    fun enterPictureInPicture()
    fun retry()
    fun stop()
    fun close()
}

expect fun createAnimePlayer(context: PlatformContext, scope: CoroutineScope): AnimePlayer

/** Registers persisted native cache ownership without constructing a playback session. */
expect fun initializeAnimeStorage(context: PlatformContext)

/** Surface only: app-owned playback survives disposal of the screen. */
@Composable
expect fun AnimePlayerSurface(player: AnimePlayer, modifier: Modifier = Modifier)

/**
 * Commands and native observations are confined to Main. Each open owns a fresh
 * backend and generation; no late completion from a replaced source can publish.
 * The supplied application scope is the sole lifetime owner.
 */
internal abstract class SessionAnimePlayer(applicationScope: CoroutineScope) : AnimePlayer {
    protected val playerScope = CoroutineScope(
        applicationScope.coroutineContext + SupervisorJob(applicationScope.coroutineContext[Job]),
    )
    protected val mutableState = MutableStateFlow(AnimePlayerState())
    final override val state: StateFlow<AnimePlayerState> = mutableState.asStateFlow()
    protected var request: AnimePlayerRequest? = null
        private set
    private var opening: Job? = null
    private data class EndReplay(val generation: Long, val timeline: Long, val endPosition: Long, val duration: Long,
        var routedLanding: Long? = null)
    private var endReplay: EndReplay? = null
    private class HeldPlaybackSpeed(val gesture: Any, val resumeSpeed: Float)
    private var heldPlaybackSpeed: HeldPlaybackSpeed? = null
    private var closed = false
    /** Native attempts may be replaced without changing the controller's media-session identity. */
    protected var nativeGeneration = 0L
        private set
    protected var options = AnimePlayerOptions()
        private set
    protected var foreground = true
        private set
    protected open val reportsFirstFrame: Boolean = false

    init {
        playerScope.launch(Dispatchers.Main.immediate) {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    closed = true
                    nativeGeneration++
                    opening?.cancel()
                    onPlaybackEnding(null)
                    releaseNative()
                    mutableState.value = mutableState.value.copy(
                        sessionGeneration = mutableState.value.sessionGeneration + 1,
                        phase = AnimePlayerPhase.RELEASED, playWhenReady = false, isBuffering = false,
                        enhancementProtection = null, enhancementIntent = 0L,
                        videoEnhancement = AnimeVideoEnhancementState(options.videoEnhancement),
                    )
                }
            }
        }
    }

    final override fun open(request: AnimePlayerRequest) = command {
        val asset = request.asset.copy(
            headers = request.asset.headers.toMap(),
            subtitles = request.asset.subtitles.map { it.copy(headers = it.headers.toMap()) },
        )
        openNow(request.copy(asset = asset, positionMs = request.positionMs.coerceAtLeast(0L)))
    }

    private fun openNow(next: AnimePlayerRequest, sameSession: Boolean = false, rendererVolume: Float? = null) {
        val previous = mutableState.value
        val generation = ++nativeGeneration
        endReplay = null
        opening?.cancel()
        onPlaybackEnding(next)
        releaseNative()
        val speed = finishHeldPlaybackSpeed(previous.speed)
        request = next
        val session = previous.sessionGeneration + if (sameSession) 0 else 1
        val viewing = options.takeIf { it.enhancementSessionGeneration == session }
        mutableState.value = AnimePlayerState(
            sessionGeneration = session,
            timelineGeneration = previous.timelineGeneration + 1,
            assetKey = next.asset.id,
            episodeId = next.asset.episodeId, phase = AnimePlayerPhase.OPENING,
            playWhenReady = next.playWhenReady && (foreground || previous.inPictureInPicture || options.backgroundAudio),
            positionMs = next.positionMs,
            speed = speed, isBuffering = true,
            firstFrameRendered = if (reportsFirstFrame) false else null,
            capabilities = previous.capabilities,
            videoScale = previous.videoScale, volume = rendererVolume?.takeIf { sameSession } ?: previous.volume,
            inPictureInPicture = previous.inPictureInPicture,
            preEnhanced = next.localMedia?.enhancedVersion == true,
            enhancementProtection = viewing?.enhancementProtection.takeUnless { next.localMedia?.enhancedVersion == true },
            enhancementIntent = viewing?.realtimeMotionIntent ?: 0L,
            videoEnhancement = AnimeVideoEnhancementState(options.videoEnhancement,
                if (options.videoEnhancement == AnimeVideoEnhancementMode.OFF) AnimeVideoEnhancementPhase.OFF
                else AnimeVideoEnhancementPhase.WAITING),
            visibleWatch = previous.visibleWatch.takeIf { sameSession },
            completedReplayTimeline = previous.completedReplayTimeline.takeIf { sameSession },
            lastUserSeekPositionMs = previous.lastUserSeekPositionMs.takeIf { sameSession },
        )
        opening = playerScope.launch(Dispatchers.Main.immediate) {
            try {
                openNative(next, generation)
                if (isCurrent(generation)) applyForegroundPolicy()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                if (isCurrent(generation)) {
                    onPlaybackEnding(null)
                    releaseNative()
                    fail(generation, failure,
                        sourceRecoveryAllowed = failure !is AnimePlayerInitializationException)
                }
            }
        }
    }

    /** Rebuild the native renderer within the current episode and source. */
    protected fun reopenForRendererChange(rendererVolume: Float? = null) {
        val current = state.value
        val media = request ?: return
        openNow(media.copy(positionMs = current.positionMs, playWhenReady = current.playWhenReady,
            onStartupWaitExpired = null), sameSession = true, rendererVolume = rendererVolume)
    }

    /** A truncated online stream gets one uncached reopen at its last observed position. */
    protected fun retryPrematureEnd(generation: Long): Boolean {
        val media = request ?: return false
        val current = state.value
        if (media.localMedia != null || media.bypassMediaCache ||
            options.automaticRecoveryAttempts == 0 || !current.playWhenReady) return false
        playerScope.launch(Dispatchers.Main) {
            if (!isCurrent(generation) || request !== media ||
                state.value.timelineGeneration != current.timelineGeneration) return@launch
            openNow(media.copy(positionMs = current.positionMs, playWhenReady = state.value.playWhenReady,
                bypassMediaCache = true, onStartupWaitExpired = null), sameSession = true)
        }
        return true
    }

    final override fun play() = command {
        val current = mutableState.value
        if (current.phase == AnimePlayerPhase.ERROR) {
            request?.let { openNow(it.copy(positionMs = current.positionMs, playWhenReady = true), sameSession = true) }
        } else if (current.phase == AnimePlayerPhase.ENDED) {
            endReplay = EndReplay(nativeGeneration, current.timelineGeneration + 1,
                current.positionMs, current.durationMs).takeIf {
                isNearAnimeEpisodeEnd(current.positionMs, current.durationMs, request?.catalogueDurationMs)
            }
            submitSeek(0L, playWhenReady = true, explicit = false)
            setPlayingNative(true)
        } else if (request != null) {
            mutableState.value = current.copy(playWhenReady = true)
            setPlayingNative(true)
        }
    }

    private fun endReplayBeforeTail(generation: Long, positionMs: Long): EndReplay? = endReplay?.takeIf {
        it.generation == generation && it.timeline == state.value.timelineGeneration &&
            positionMs in 0L until it.endPosition && !isNearAnimeEpisodeEnd(positionMs, it.duration, null)
    }

    protected fun noteRoutedReplayLanding(generation: Long, positionMs: Long) {
        endReplayBeforeTail(generation, positionMs)?.routedLanding = positionMs
    }

    /** Called only with a position from the current ready native backend, never the optimistic seek target. */
    protected fun confirmEndReplay(generation: Long, positionMs: Long, routed: Boolean = false): Long? {
        val replay = endReplayBeforeTail(generation, positionMs) ?: return null
        if (positionMs <= 0L || routed && positionMs <= (replay.routedLanding ?: return null)) return null
        endReplay = null
        return replay.timeline
    }

    final override fun pause() = command {
        mutableState.value = mutableState.value.copy(playWhenReady = false, frameMetrics = null)
        setPlayingNative(false)
    }

    final override fun seekTo(positionMs: Long, userInitiated: Boolean) = command {
        if (request == null) return@command
        val current = state.value
        val duration = current.durationMs
        val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        submitSeek(target, current.playWhenReady,
            explicit = userInitiated && (current.phase == AnimePlayerPhase.READY || current.ended))
    }

    final override fun skipEnding(expected: AnimePlayerState) = command {
        val live = state.value
        if (request == null || live !== expected || live.durationMs <= 0L || !live.isPlaying ||
            live.awaitingSeek || live.playbackSuppressed) return@command
        submitSeek(live.durationMs, playWhenReady = true, explicit = false, endingSkip = true)
    }

    protected open val waitingForNativeSeek: Boolean get() = false

    private fun submitSeek(target: Long, playWhenReady: Boolean, explicit: Boolean, endingSkip: Boolean = false) {
        val generation = nativeGeneration
        val timeline = state.value.timelineGeneration + 1
        beginPlaybackSeek(target, playWhenReady, awaitingSeek = true, endingSkip = endingSkip)
        seekNative(target)
        publish(generation) {
            if (it.timelineGeneration != timeline || it.phase == AnimePlayerPhase.ERROR) it
            else it.copy(
                awaitingSeek = waitingForNativeSeek,
                lastUserSeekPositionMs = if (explicit) target else it.lastUserSeekPositionMs,
                userSeekTimeline = timeline.takeIf { explicit },
            )
        }
    }

    /** Application and native media controls start the same timeline before consuming its frames. */
    protected fun beginPlaybackSeek(positionMs: Long, playWhenReady: Boolean = state.value.playWhenReady,
        confirmedUserSeek: Boolean = false, awaitingSeek: Boolean = false, endingSkip: Boolean = false) {
        val current = state.value
        mutableState.value = current.copy(
            positionMs = positionMs, playWhenReady = playWhenReady,
            timelineGeneration = current.timelineGeneration + 1,
            lastUserSeekPositionMs = if (confirmedUserSeek) positionMs else current.lastUserSeekPositionMs,
            userSeekTimeline = (current.timelineGeneration + 1).takeIf { confirmedUserSeek },
            endingSkipFromTimeline = current.timelineGeneration.takeIf { endingSkip && !confirmedUserSeek },
            awaitingSeek = awaitingSeek,
            bufferedMs = -1L, bufferMetrics = null, nativeVideoStatistics = null,
            sourceFps = null, decoderOutputFrames = null, droppedFrames = null,
            presentedFps = null, presentedFrames = null, frameMetrics = null,
            preparedVideoWindow = null, preparedVideoIssue = null,
            videoEnhancement = current.videoEnhancement.copy(observation = null),
            realtimeMotion = current.realtimeMotion?.withoutTimelineSamples()?.let { motion ->
                // Active details can include the previous timeline's measured rate. Keep the
                // engine phase and failure reasons, but wait for this timeline's new detail.
                if (motion.phase == AnimeVideoEnhancementPhase.ACTIVE)
                    motion.copy(detail = "进度已变更，等待新的补帧输出") else motion
            },
            phase = if (current.ended) AnimePlayerPhase.READY else current.phase,
        )
    }

    final override fun setSpeed(speed: Float) = command(fatal = false) {
        setAndPublishSpeed(speed) { heldPlaybackSpeed = null }
    }

    internal fun beginHeldPlaybackSpeed(gesture: Any, owner: AnimePlayerState, speed: Float) = command(fatal = false) {
        val live = state.value
        if (!live.isPlaying || live.playbackSuppressed || live.sessionGeneration != owner.sessionGeneration ||
            live.timelineGeneration != owner.timelineGeneration || live.assetKey != owner.assetKey ||
            live.episodeId != owner.episodeId) return@command
        val previous = heldPlaybackSpeed
        val hold = HeldPlaybackSpeed(gesture, previous?.resumeSpeed ?: live.speed)
        heldPlaybackSpeed = hold
        try {
            setAndPublishSpeed(speed) {}
        } catch (failure: Throwable) {
            if (heldPlaybackSpeed === hold) heldPlaybackSpeed = previous
            throw failure
        }
    }

    internal fun endHeldPlaybackSpeed(gesture: Any) = command(fatal = false) {
        val hold = heldPlaybackSpeed?.takeIf { it.gesture === gesture } ?: return@command
        setAndPublishSpeed(hold.resumeSpeed) {
            if (heldPlaybackSpeed === hold) heldPlaybackSpeed = null
        }
    }

    protected fun acceptControllerPlaybackSpeed(generation: Long, speed: Float) {
        if (heldPlaybackSpeed == null || !isCurrent(generation) || !speed.isFinite() || speed <= 0f) return
        heldPlaybackSpeed = null
        publish(generation) { if (it.speed == speed) it else it.copy(speed = speed, frameMetrics = null) }
    }

    private fun finishHeldPlaybackSpeed(liveSpeed: Float): Float {
        // The outgoing decoder may still be at the held rate while the new episode starts.
        val resumeSpeed = heldPlaybackSpeed?.resumeSpeed ?: liveSpeed
        heldPlaybackSpeed = null
        return resumeSpeed
    }

    private fun setAndPublishSpeed(speed: Float, onAccepted: () -> Unit) {
        require(speed.isFinite() && speed > 0f) { "播放速度必须大于零" }
        val generation = nativeGeneration
        val accepted = setSpeedNative(speed)
        check(accepted.isFinite() && accepted > 0f) { "播放器没有接受这个倍速，请选择其他速度" }
        if (!isCurrent(generation)) return
        onAccepted()
        publish(generation) { it.copy(speed = accepted, frameMetrics = null) }
    }

    final override fun configure(options: AnimePlayerOptions) {
        options.requireValid()
        command(fatal = false) {
            val previous = this.options
            val protection = applicableProtection(previous, options, mutableState.value)
            this.options = options
            if (previous.videoEnhancement != options.videoEnhancement || previous.enhancementScale != options.enhancementScale ||
                previous.adaptiveVideoScale != options.adaptiveVideoScale ||
                previous.enhancementModel != options.enhancementModel || previous.realtimeFrames != options.realtimeFrames ||
                previous.preparedVideoModel != options.preparedVideoModel ||
                previous.realtimeMotionIntent != options.realtimeMotionIntent)
                mutableState.value = mutableState.value.copy(frameMetrics = null)
            if (previous.videoEnhancement != options.videoEnhancement || previous.enhancementScale != options.enhancementScale ||
                previous.adaptiveVideoScale != options.adaptiveVideoScale ||
                previous.enhancementModel != options.enhancementModel) {
                mutableState.value = mutableState.value.copy(videoEnhancement = AnimeVideoEnhancementState(
                    options.videoEnhancement,
                    if (options.videoEnhancement == AnimeVideoEnhancementMode.OFF) AnimeVideoEnhancementPhase.OFF
                    else AnimeVideoEnhancementPhase.WAITING,
                ))
            }
            configureNative(previous, options)
            val live = mutableState.value
            if (request != null && options.enhancementSessionGeneration == live.sessionGeneration &&
                live.phase != AnimePlayerPhase.ERROR && live.phase != AnimePlayerPhase.RELEASED) {
                if (live.enhancementProtection != protection || live.enhancementIntent != options.realtimeMotionIntent)
                    mutableState.value = live.copy(enhancementProtection = protection, enhancementIntent = options.realtimeMotionIntent)
            }
            applyForegroundPolicy()
        }
    }

    /** Keep an existing renderer failure distinct from a resource gate, including later samples
     * taken after the gate has detached that renderer and cleared its native status. */
    private fun applicableProtection(previous: AnimePlayerOptions, next: AnimePlayerOptions,
        live: AnimePlayerState): AnimeEnhancementProtection? {
        val wanted = next.enhancementProtection ?: return null
        if (live.preEnhanced || live.hasVideoTracks == false || live.videoEnhancement.renderedOriginalFallback) return null
        if (previous.enhancementSessionGeneration != live.sessionGeneration ||
            previous.realtimeMotionIntent != next.realtimeMotionIntent) return wanted
        val previousGate = previous.enhancementProtection?.takeUnless { it.cause == AnimeEnhancementProtectionCause.GPU_BUDGET }
        fun eligible(phase: AnimeVideoEnhancementPhase?) =
            phase != AnimeVideoEnhancementPhase.UNAVAILABLE && phase != AnimeVideoEnhancementPhase.FAILED
        val picture = wanted.picture && if (previousGate?.picture == true) live.enhancementProtection?.picture == true
            else eligible(live.videoEnhancement.phase)
        val motion = wanted.motion && if (previousGate?.motion == true) live.enhancementProtection?.motion == true
            else eligible(live.realtimeMotion?.phase)
        return when {
            picture == wanted.picture && motion == wanted.motion -> wanted
            picture || motion -> wanted.copy(picture = picture, motion = motion)
            else -> null
        }
    }

    final override fun setVideoScale(scale: AnimeVideoScale) = command(fatal = false) {
        check(AnimePlayerCapability.VIDEO_SCALE in state.value.capabilities) { "当前播放器不支持调整画幅" }
        setVideoScaleNative(scale)
        mutableState.value = mutableState.value.copy(videoScale = scale)
    }

    final override fun setVolume(volume: Float) = command(fatal = false) {
        require(volume.isFinite() && volume in 0f..1f) { "音量须在 0 到 100% 之间" }
        check(AnimePlayerCapability.VOLUME in state.value.capabilities) { "当前播放器不支持调整音量" }
        setVolumeNative(volume)
        mutableState.value = mutableState.value.copy(volume = volume)
    }

    final override fun selectTrack(kind: AnimeTrackKind, id: String?) = command(fatal = false) {
        if (id != null) check(state.value.tracks.any { it.kind == kind && it.id == id }) {
            "这条轨道已变化，请重新打开轨道列表"
        }
        selectTrackNative(kind, id)
    }

    final override fun setForeground(foreground: Boolean) = command(fatal = false) {
        this.foreground = foreground
        if (!foreground) cancelStartupWait()
        applyForegroundPolicy()
    }

    private fun applyForegroundPolicy() {
        if (!foreground && !state.value.inPictureInPicture && !options.backgroundAudio) {
            // Returning to the foreground must not undo an intentional or system pause.
            mutableState.value = mutableState.value.copy(playWhenReady = false)
            setPlayingNative(false)
        }
        setForegroundNative(foreground || state.value.inPictureInPicture, options.backgroundAudio)
    }

    final override fun enterPictureInPicture() = command(fatal = false) {
        check(AnimePlayerCapability.PICTURE_IN_PICTURE in state.value.capabilities) { "当前设备无法开启画中画" }
        enterPictureInPictureNative()
    }

    protected fun pictureInPictureChanged(enabled: Boolean) {
        mutableState.value = mutableState.value.copy(inPictureInPicture = enabled)
        applyForegroundPolicy()
    }

    final override fun retry() = command {
        request?.let {
            openNow(it.copy(positionMs = mutableState.value.positionMs, playWhenReady = mutableState.value.playWhenReady),
                sameSession = true)
        }
    }

    final override fun stop() = command {
        nativeGeneration++
        opening?.cancel()
        onPlaybackEnding(null)
        releaseNative()
        request = null
        mutableState.value = AnimePlayerState(
            sessionGeneration = mutableState.value.sessionGeneration + 1,
            speed = finishHeldPlaybackSpeed(mutableState.value.speed),
            capabilities = mutableState.value.capabilities,
            videoScale = mutableState.value.videoScale, volume = mutableState.value.volume,
            inPictureInPicture = mutableState.value.inPictureInPicture,
            videoEnhancement = AnimeVideoEnhancementState(options.videoEnhancement,
                if (options.videoEnhancement == AnimeVideoEnhancementMode.OFF) AnimeVideoEnhancementPhase.OFF
                else AnimeVideoEnhancementPhase.WAITING),
        )
    }

    final override fun close() {
        playerScope.launch(Dispatchers.Main.immediate) {
            if (closed) return@launch
            closed = true
            nativeGeneration++
            opening?.cancel()
            onPlaybackEnding(null)
            releaseNative()
            request = null
            mutableState.value = mutableState.value.copy(
                sessionGeneration = mutableState.value.sessionGeneration + 1,
                phase = AnimePlayerPhase.RELEASED, playWhenReady = false, isBuffering = false,
                enhancementProtection = null, enhancementIntent = 0L,
                videoEnhancement = AnimeVideoEnhancementState(options.videoEnhancement),
            )
            playerScope.cancel()
        }
    }

    protected fun isCurrent(generation: Long): Boolean =
        !closed && generation == nativeGeneration

    protected fun publish(generation: Long, update: (AnimePlayerState) -> AnimePlayerState) {
        if (isCurrent(generation)) mutableState.value = update(mutableState.value)
    }

    protected fun fail(generation: Long, failure: Throwable, sourceRecoveryAllowed: Boolean = true,
        refreshSourceOnStartupFailure: Boolean = false, prematureEnd: Boolean = false) {
        publish(generation) {
            it.copy(phase = AnimePlayerPhase.ERROR, isBuffering = false, awaitingSeek = false, error = readablePlayerError(failure),
                enhancementProtection = null,
                sourceRecoveryAllowed = sourceRecoveryAllowed, refreshSourceOnStartupFailure = refreshSourceOnStartupFailure,
                prematureEnd = prematureEnd)
        }
    }

    protected fun command(fatal: Boolean = true, action: () -> Unit) {
        playerScope.launch(Dispatchers.Main.immediate) {
            if (closed) return@launch
            try {
                action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                if (fatal) fail(nativeGeneration, failure)
                else mutableState.value = mutableState.value.copy(notice = readablePlayerError(failure))
            }
        }
    }

    protected open fun cancelStartupWait() {}
    protected abstract suspend fun openNative(request: AnimePlayerRequest, generation: Long)
    protected abstract fun setPlayingNative(playing: Boolean)
    protected abstract fun seekNative(positionMs: Long)
    protected abstract fun setSpeedNative(speed: Float): Float
    protected abstract fun releaseNative()
    protected open fun onPlaybackEnding(next: AnimePlayerRequest?) {
        if (next == null) discardStartup()
    }
    protected open fun configureNative(previous: AnimePlayerOptions, next: AnimePlayerOptions) {}
    protected open fun setVideoScaleNative(scale: AnimeVideoScale) {}
    protected open fun setVolumeNative(volume: Float) { error("当前播放器不支持调整音量") }
    protected open fun selectTrackNative(kind: AnimeTrackKind, id: String?) { error("当前播放器不支持选择轨道") }
    protected open fun setForegroundNative(foreground: Boolean, backgroundAudio: Boolean) {}
    protected open fun enterPictureInPictureNative() { error("当前设备无法开启画中画") }
}

/** Delimit and hash every identity field; tokens and headers never appear in file names or UI. */
internal fun AnimePlaybackAsset.playbackIdentity(): String {
    val pieces = listOf(sourceId, sourceRevision, sessionEpoch.toString(), id, edition, route.toString())
    val identity = pieces.joinToString("") { "${it.length}:$it" }
    return sha256(identity.encodeToByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
}

internal fun isAnimeStartupVideoPrefix(bytes: ByteArray, size: Int = bytes.size): Boolean {
    val mp4 = size >= 8 && bytes.decodeToString(4, 8) in setOf("ftyp", "styp", "moof", "sidx", "moov")
    val transport = size >= 5 * 188 && (0 until 5).all { bytes[it * 188] == 0x47.toByte() }
    val matroska = size >= 4 && bytes[0] == 0x1a.toByte() && bytes[1] == 0x45.toByte() &&
        bytes[2] == 0xdf.toByte() && bytes[3] == 0xa3.toByte()
    return mp4 || transport || matroska
}

internal const val ANIME_STARTUP_MEDIA_PREFIX_BYTES = 5 * 188

/** Optional preparation accepts the same proved container/audio headers on every platform. */
internal fun isAnimeStartupMediaPrefix(
    bytes: ByteArray,
    size: Int = bytes.size,
    audio: Boolean = false,
    mp4Only: Boolean = false,
    imagePrefixedTransport: Boolean = false,
): Boolean {
    if (mp4Only) return size >= 8 && bytes.decodeToString(4, 8) in setOf("ftyp", "styp", "moof", "sidx", "moov")
    if (isAnimeStartupVideoPrefix(bytes, size)) return true
    if (imagePrefixedTransport && animeHlsTransportOffset(bytes, size) > 0) return true
    if (!audio) return false
    var offset = 0
    if (size >= 10 && bytes.decodeToString(0, 3) == "ID3") {
        if ((6..9).any { bytes[it].toInt() and 0x80 != 0 }) return false
        val tagSize = (6..9).fold(0) { value, index -> (value shl 7) or (bytes[index].toInt() and 0x7f) }
        offset = 10 + tagSize
    }
    if (offset < 0 || size - offset < 7) return false
    val first = bytes[offset].toInt() and 0xff
    val second = bytes[offset + 1].toInt() and 0xff
    val adts = first == 0xff && second and 0xf6 == 0xf0
    val ac3 = first == 0x0b && second == 0x77
    return adts || ac3
}

internal fun readablePlayerError(failure: Throwable): String {
    val message = failure.message?.takeIf { it.isNotBlank() } ?: "播放器暂时无法打开这个资源，请重试或换一条线路"
    return message.replace(Regex("https?://[^\\s]+"), "来源地址")
        .replace(Regex("file://[^\\s]+"), "离线文件").take(240)
}
