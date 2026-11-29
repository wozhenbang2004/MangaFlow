package dev.mangaflow.anime.player

import dev.mangaflow.APP_DISPLAY_NAME

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import dev.mangaflow.enhancement.engine.DesktopAnimeJaNai
import dev.mangaflow.enhancement.engine.DesktopRealtimeRifeModels
import dev.mangaflow.enhancement.engine.EnhancementEngineIds
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.mpv.MPVHandle
import org.openani.mediamp.mpv.MpvMediampPlayerFactory
import kotlin.math.abs

actual fun createAnimePlayer(context: PlatformContext, scope: CoroutineScope): AnimePlayer =
    DesktopAnimePlayer(context, scope)

actual fun initializeAnimeStorage(context: PlatformContext) {
    DesktopAnimeStreamCache.get(context)
    DesktopAnimeWindowFiles.get(context)
}

private class DesktopAnimePlayer(
    private val context: PlatformContext,
    scope: CoroutineScope,
) : RoutedNativeAnimePlayer(scope) {
    override val supportsBufferControl = true
    override val supportsVideoEnhancement = true
    private val windows = System.getProperty("os.name", "").startsWith("Windows", ignoreCase = true)
    override val supportsModelEnhancement = windows
    override val supportsDecoderStartup = windows
    override val onlineStartupWaitMillis = 12_000L.takeIf { windows }
    override val onlineRebufferWaitMillis = 12_000L.takeIf { windows }
    override val streamCache by lazy { DesktopAnimeStreamCache.get(context) }
    private var warming = true
    private var videoBeforeBackground: String? = null
    private var enhancementMediaReady = false
    private var statisticsJob: Job? = null
    private var statisticsHandle: MPVHandle? = null
    private var statisticsRevision = 0L
    private data class BufferTarget(val forwardBytes: Long, val backBytes: Long,
        val durationMs: Int, val refillMs: Int, val pauseWaitMs: Int)
    private var appliedBufferTarget: Pair<MPVHandle, BufferTarget>? = null
    private val frameWindow = AnimePlaybackFrameWindow()
    private val videoRenderingActive = MutableStateFlow(false)
    private var windowOwnsVideo = false
    private var viewportSize: IntSize? = null
    private val animeJaNai = DesktopAnimeJaNai(File(context.dataRoot, "enhancement/engines"))
    private val nativeEnhancement = DesktopAnimeJaNaiEnhancement(
        runtime = animeJaNai,
        scope = playerScope,
        renderingActive = videoRenderingActive,
        refreshHz = { context.playbackDisplayRefreshHz?.invoke() },
        observationEpoch = { state.value.timelineGeneration to statisticsRevision },
    ) { generation, quality, motion ->
        publish(generation) { it.copy(videoEnhancement = quality ?: it.videoEnhancement, realtimeMotion = motion) }
    }
    private val wantsNativeModel: Boolean
        get() = options.enhancementModel?.engineId == EnhancementEngineIds.DESKTOP_REALTIME
    private val enhancement = DesktopAnimeVideoEnhancement(
        context = context,
        scope = playerScope,
        renderingActive = videoRenderingActive,
        playbackState = state,
        isCurrentSession = { handle, generation, mode ->
            isCurrent(generation) && engine.value?.impl === handle && options.videoEnhancement == mode
        },
        update = { generation, value ->
            if (!wantsNativeModel) {
                publish(generation) { it.copy(videoEnhancement = value) }
            }
        },
    )
    private val onlinePreparation by lazy {
        DesktopAnimeOnlinePreparation(context, playerScope, videoRenderingActive,
            current = { window, handle ->
                val snapshot = state.value
                engine.value?.impl === handle && snapshot.sessionGeneration == window.sessionGeneration &&
                    snapshot.timelineGeneration == window.timelineGeneration && options.preparedVideoModel == window.model &&
                    (foreground || snapshot.inPictureInPicture) && request?.localMedia == null &&
                    request?.asset == window.asset
            },
            suspendRealtime = { suspended ->
                if (windowOwnsVideo != suspended) {
                    windowOwnsVideo = suspended
                    invalidateSpatialReadout()
                    val clearConfirmed = applyVideoEnhancement()
                    check(!suspended || clearConfirmed) { "无法确认实时增强已退出，请重新打开视频后再使用增强窗口" }
                }
            },
            update = { window, issue -> mutableState.value = state.value.copy(preparedVideoWindow = window, preparedVideoIssue = issue) },
            updateRetainedBytes = { bytes -> mutableState.value = state.value.copy(preparedVideoRetainedBytes = bytes) },
        )
    }

    override suspend fun prepareVideoWindow(request: AnimePreparedVideoRequest): Boolean {
        val handle = engine.value?.impl as? MPVHandle ?: return false
        animeJaNai.onlineWindowUnavailableReason()?.let { reason ->
            noteVideoPreparationIssue(reason)
            return false
        }
        return onlinePreparation.prepare(request, handle)
    }

    override fun discardPreparedVideo(retainReusable: Boolean) = command(fatal = false) {
        onlinePreparation.clear(retainReusable = retainReusable)
    }

    override fun noteVideoPreparationIssue(detail: String?) = command(fatal = false) {
        mutableState.value = state.value.copy(preparedVideoIssue = detail)
    }

    override fun seekNative(positionMs: Long) {
        frameWindow.reset()
        check(onlinePreparation.clear()) { "增强窗口尚未退出，请重新打开当前视频后定位" }
        super.seekNative(positionMs)
    }

    override fun setPlayingNative(playing: Boolean) {
        if (!playing) {
            invalidateSpatialReadout()
            frameWindow.reset()
            videoRenderingActive.value = false
        }
        super.setPlayingNative(playing)
    }

    override fun setSpeedNative(speed: Float): Float {
        statisticsRevision++
        frameWindow.reset()
        return super.setSpeedNative(speed)
    }

    override suspend fun createBackend(): MediampPlayer = try {
        createMpv()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (failure: LinkageError) {
        throw AnimePlayerInitializationException("本机视频内核无法加载，请重新打开 $APP_DISPLAY_NAME。", failure)
    } catch (failure: Exception) {
        throw AnimePlayerInitializationException("本机视频播放器启动失败，请重试或重新打开 $APP_DISPLAY_NAME。", failure)
    }

    override suspend fun createDecoderStartup(byteLimit: Long): MediampPlayer = createMpv(byteLimit)

    private fun hardwareDecoder(configuration: AnimePlayerOptions): String = when {
        animeJaNai.usesNativeRuntime() && configuration.preparedVideoModel != null && configuration.realtimeFrames == null &&
            configuration.enhancementModel?.engineId != EnhancementEngineIds.DESKTOP_REALTIME -> "auto-copy"
        animeJaNai.usesNativeRuntime() -> "d3d11va"
        else -> "auto"
    }

    private suspend fun createMpv(startupByteLimit: Long? = null): MediampPlayer {
        var pending: MediampPlayer? = null
        val configuration = options
        val preroll = startupByteLimit != null
        return try {
            withContext(Dispatchers.IO) {
                // The shipped platform runtime loads off the Swing UI thread.
                animeJaNai.configureProcess()
                val cudaRife = configuration.realtimeFrames?.model?.id == DesktopRealtimeRifeModels.LITE_ID &&
                    configuration.enhancementModel?.engineId != EnhancementEngineIds.DESKTOP_REALTIME &&
                    animeJaNai.canUseCudaRife()
                MpvMediampPlayerFactory().create(context, playerScope.coroutineContext) { handle ->
                    handle.option("hwdec", if (cudaRife) "nvdec" else hardwareDecoder(configuration))
                    if (windows) {
                        // Mediamp opens with config=no. Give mpv a stable path for the
                        // compiled D3D11 bytecode so changing models can reuse it.
                        handle.option("gpu-shader-cache", "yes")
                        handle.option("gpu-shader-cache-dir", File(context.cacheRoot, "mpv-shaders").absolutePath)
                    }
                    handle.option("cache", "yes")
                    check(handle.option("rebase-start-time", "yes")) { "播放器无法统一视频时间轴" }
                    // Start with a short current-media window; expand only after actual
                    // native readiness and the initial buffering period have completed.
                    handle.option("cache-secs", if (preroll) "0.25" else (configuration.bufferStartMs / 1000.0).toString())
                    handle.option("demuxer-readahead-secs", "0")
                    handle.option("cache-pause", if (preroll) "no" else "yes")
                    handle.option("cache-pause-initial", if (preroll) "no" else "yes")
                    handle.option("cache-pause-wait", (configuration.bufferStartMs / 1000.0).toString())
                    check(handle.option("demuxer-max-bytes", (startupByteLimit ?: configuration.bufferForwardBytes).toString())) {
                        "播放器无法应用前方缓冲容量"
                    }
                    check(handle.option("demuxer-max-back-bytes", if (preroll) "0" else configuration.bufferBackBytes.toString())) {
                        "播放器无法应用回看缓冲容量"
                    }
                    if (preroll) check(handle.option("mute", "yes")) { "预解码播放器无法静音" }
                    handle.option("prefetch-playlist", "no")
                    handle.option("ytdl", "no")
                    check(handle.option("access-references", "no")) { "播放器无法关闭外部资源引用" }
                }.also { pending = it }
            }
        } catch (failure: Throwable) {
            runCatching { pending?.close() }
            throw failure
        }
    }

    override fun hasDecodedStartupFrame(backend: MediampPlayer, positionMs: Long): Boolean {
        val handle = backend.impl as? MPVHandle ?: return false
        val time = handle.getPropertyDoubleOrNull("time-pos")?.takeIf(Double::isFinite) ?: return false
        // libmpv only exposes frame-info after obtaining a current video-output image.
        return abs(time * 1000 - positionMs) <= 500 &&
            handle.getPropertyBooleanOrNull("video-frame-info/interlaced") != null
    }

    override fun activateDecoderStartup(backend: MediampPlayer): Boolean {
        val handle = backend.impl as? MPVHandle ?: return false
        return handle.setPropertyString("demuxer-max-bytes", options.bufferForwardBytes.toString()) &&
            handle.setPropertyString("demuxer-max-back-bytes", options.bufferBackBytes.toString()) &&
            handle.setPropertyBoolean("cache-pause", true) && handle.setPropertyBoolean("cache-pause-initial", true) &&
            handle.setPropertyBoolean("mute", false)
    }

    override fun onMediaOpeningNative() {
        enhancementMediaReady = false
        appliedBufferTarget = null
        onlinePreparation.clear()
        statisticsRevision++
        warming = true
        publish(nativeGeneration) { it.copy(playbackViewportSize = viewportSize, nativeVideoStatistics = null) }
        applyVideoEnhancement()
        applyBufferPolicy()
        setForegroundNative(foreground || state.value.inPictureInPicture, options.backgroundAudio)
    }

    fun updateViewport(size: IntSize?) = command(fatal = false) {
        viewportSize = size?.takeIf { it.width > 0 && it.height > 0 }
        if (viewportSize == null) invalidateSpatialReadout()
        publish(nativeGeneration) { it.copy(playbackViewportSize = viewportSize) }
    }

    private fun invalidateSpatialReadout() {
        statisticsRevision++
        publish(nativeGeneration) { current ->
            val sample = current.nativeVideoStatistics
            if (sample?.confirmedSpatialOutputSize == null) current
            else current.copy(nativeVideoStatistics = sample.copy(confirmedSpatialOutputSize = null))
        }
    }

    override fun onMediaReadyNative() {
        enhancementMediaReady = true
        // Options may have changed while this handle (or a preroll handle) was opening.
        applyHardwareDecoder()
        applyVideoEnhancement()
        onPlaybackStateNative()
    }

    override fun onPlaybackStateNative() {
        val handle = engine.value?.impl as? MPVHandle
        val refreshHz = context.playbackDisplayRefreshHz?.invoke()
        if (state.value.displayRefreshHz != refreshHz) {
            mutableState.value = state.value.copy(displayRefreshHz = refreshHz)
        }
        updateStatisticsObservation(handle)
        if (warming && state.value.phase == AnimePlayerPhase.READY && !state.value.isBuffering) {
            warming = false
            applyBufferPolicy()
        }
    }

    private fun updateStatisticsObservation(handle: MPVHandle?) {
        val rendering = handle != null && state.value.isPlaying && !state.value.playbackSuppressed &&
            state.value.hasVideoTracks != false && (foreground || state.value.inPictureInPicture)
        videoRenderingActive.value = rendering
        if (!rendering) {
            frameWindow.reset()
            if (state.value.frameMetrics != null) mutableState.value = state.value.copy(frameMetrics = null)
        }
        if (handle == null || !enhancementMediaReady) {
            statisticsJob?.cancel()
            statisticsJob = null
            statisticsHandle = null
            return
        }
        if (statisticsHandle === handle && statisticsJob?.isActive == true) return
        statisticsJob?.cancel()
        statisticsHandle = handle
        val generation = nativeGeneration
        statisticsJob = playerScope.launch(Dispatchers.Main.immediate) {
            var initialSample = true
            while (isCurrent(generation) && engine.value?.impl === handle) {
                // A paused opening still needs source metadata once. Afterwards an inactive
                // video suspends on playback state, with no periodic native reads or timer.
                if (!initialSample) videoRenderingActive.first { it }
                initialSample = false
                val timeline = state.value.timelineGeneration
                val revision = statisticsRevision
                val alternateRuntime = animeJaNai.usesNativeRuntime()
                // The pinned native registry retains each read across teardown. A closed Kotlin
                // handle is unavailable; it must not leave stale values on a replacement session.
                val sample = withContext(Dispatchers.IO) {
                    runCatching {
                        fun counter(name: String) = handle.getPropertyLongOrNull(name)?.takeIf { it >= 0L }
                        fun size(property: String): IntSize? {
                            val width = counter("$property/w")?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
                            val height = counter("$property/h")?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
                            return if (width != null && height != null) IntSize(width.toInt(), height.toInt()) else null
                        }
                        val fps = handle.getPropertyDoubleOrNull("container-fps")?.takeIf { it.isFinite() && it > 0 }
                        val statistics = AnimeNativeVideoStatistics(
                            sampledAtMillis = monotonicTimeMillis(),
                            hardwareDecoder = handle.getPropertyString("hwdec-current")?.takeIf { it.isNotBlank() },
                            videoOutput = handle.getPropertyString("current-vo")?.takeIf { it.isNotBlank() },
                            decoderDroppedFrames = counter("decoder-frame-drop-count"),
                            outputDroppedFrames = counter("frame-drop-count"),
                            estimatedFilterFps = handle.getPropertyDoubleOrNull("estimated-vf-fps")?.takeIf { it.isFinite() && it > 0 },
                            estimatedDelayedFrames = counter("vo-delayed-frame-count"),
                            filterOutputSize = size("video-out-params"),
                            // Unlike video-params, video-dec-params does not fall back to container dimensions.
                            decoderInputSize = size("video-dec-params"),
                        )
                        if (alternateRuntime && handle.getPropertyBooleanOrNull("video-frame-info/interlaced") != null)
                            animeJaNai.confirmFirstFrame()
                        val buffers = AnimeBufferMetrics(
                            allocatedBytes = counter("demuxer-cache-state/total-bytes"),
                            forwardBytes = counter("demuxer-cache-state/fw-bytes"),
                            targetForwardBytes = counter("demuxer-max-bytes"),
                            targetBackBytes = counter("demuxer-max-back-bytes"),
                            sampledAtMillis = monotonicTimeMillis(),
                            detail = "原生压缩包缓存估计；回看实际字节未单独公开，不含已解码画面或磁盘缓存",
                            targetDurationMs = handle.getPropertyDoubleOrNull("cache-secs")
                                ?.takeIf { it.isFinite() && it >= 0.0 }?.let { (it * 1_000).toLong() },
                            refillBelowMs = handle.getPropertyDoubleOrNull("demuxer-hysteresis-secs")
                                ?.takeIf { it.isFinite() && it >= 0.0 }?.let { (it * 1_000).toLong() },
                            isLoading = handle.getPropertyBooleanOrNull("demuxer-cache-idle")?.not(),
                        )
                        Triple(fps, statistics, buffers)
                    }.getOrNull()
                }
                if (!isCurrent(generation) || engine.value?.impl !== handle) break
                if (state.value.timelineGeneration != timeline || statisticsRevision != revision) {
                    if (videoRenderingActive.value) delay(1_000L)
                    continue
                }
                onlinePreparation.expireRetained(state.value.positionMs)
                // The display provider reads AWT state and remains on Main, unlike native properties.
                val refreshHz = context.playbackDisplayRefreshHz?.invoke()
                if (sample != null) {
                    val drops = sample.second
                    val frames = frameWindow.sample(monotonicTimeMillis(),
                        epoch = listOf(generation, timeline, revision, state.value.speed),
                        flowing = videoRenderingActive.value && state.value.isPlaying && !state.value.playbackSuppressed,
                        droppedFrames = if (drops.decoderDroppedFrames != null && drops.outputDroppedFrames != null)
                            drops.decoderDroppedFrames + drops.outputDroppedFrames else null,
                        decoderDroppedFrames = drops.decoderDroppedFrames, outputDroppedFrames = drops.outputDroppedFrames,
                    )
                    val resolution = if (videoRenderingActive.value && !windowOwnsVideo) nativeEnhancement.confirmedSpatialOutput(
                        handle, generation, drops.decoderInputSize, drops.filterOutputSize) else null
                    publish(generation) { it.copy(sourceFps = sample.first, droppedFrames = drops.outputDroppedFrames,
                        nativeVideoStatistics = drops.copy(confirmedSpatialOutputSize = resolution),
                        displayRefreshHz = refreshHz, bufferMetrics = sample.third,
                        frameMetrics = frames) }
                } else {
                    frameWindow.reset()
                    publish(generation) { it.copy(sourceFps = null, droppedFrames = null,
                        nativeVideoStatistics = null, displayRefreshHz = refreshHz, bufferMetrics = null, frameMetrics = null) }
                }
                if (videoRenderingActive.value) delay(1_000L)
            }
        }
    }

    override fun configureNative(previous: AnimePlayerOptions, next: AnimePlayerOptions) {
        if (previous.videoEnhancement != next.videoEnhancement || previous.enhancementScale != next.enhancementScale ||
            previous.enhancementModel != next.enhancementModel || previous.realtimeFrames != next.realtimeFrames ||
            previous.preparedVideoModel != next.preparedVideoModel || previous.enhanceAtNativeSize != next.enhanceAtNativeSize ||
            previous.allowLightAnime4kFallback != next.allowLightAnime4kFallback) {
            statisticsRevision++
            frameWindow.reset()
            publish(nativeGeneration) { it.copy(nativeVideoStatistics = null, frameMetrics = null) }
        }
        if (!previous.sameDecoderStartupOptions(next)) discardStartup()
        if (previous.preparedVideoModel != next.preparedVideoModel || previous.enhancementModel != next.enhancementModel ||
            previous.videoEnhancement != next.videoEnhancement || previous.realtimeFrames != next.realtimeFrames)
            onlinePreparation.clear(retainReusable = true)
        if (hardwareDecoder(previous) != hardwareDecoder(next)) applyHardwareDecoder()
        if (previous.preparedVideoModel != next.preparedVideoModel && next.preparedVideoModel != null) {
            val issue = animeJaNai.onlineWindowUnavailableReason()
                ?: "DirectML 实时增强与在线增强窗口暂不能同时启用".takeIf { hardwareDecoder(next) != "auto-copy" }
            if (issue != null) mutableState.value = state.value.copy(preparedVideoIssue = issue)
        }
        applyBufferPolicy()
        applyVideoEnhancement()
    }

    private fun applyHardwareDecoder() {
        val handle = engine.value?.impl as? MPVHandle ?: return
        val currentDecoder = handle.getPropertyString("hwdec")
        // The CUDA producer is an OpenGL instance; changing it to D3D11 would break the current surface.
        if (currentDecoder == "nvdec") return
        val decoder = hardwareDecoder(options)
        if (currentDecoder == decoder) return
        nativeEnhancement.release()
        if (!handle.setPropertyString("hwdec", decoder) && decoder == "auto-copy")
            mutableState.value = state.value.copy(preparedVideoIssue = "当前内核未接受预处理解码方式，请重新打开当前视频")
    }

    private fun applyVideoEnhancement(): Boolean {
        val handle = engine.value?.impl as? MPVHandle
        val nativeHandle = handle.takeUnless { windowOwnsVideo }
        val nativeReady = enhancementMediaReady && !windowOwnsVideo
        val nativeModel = options.enhancementModel.takeIf { wantsNativeModel }
        if ((nativeHandle == null || !nativeReady || options.realtimeFrames == null) && state.value.realtimeMotion != null)
            publish(nativeGeneration) { it.copy(realtimeMotion = null) }
        fun configureNativeGraph() = nativeEnhancement.configure(
            nativeHandle, nativeGeneration, options.videoEnhancement, nativeReady, nativeModel, options.realtimeFrames,
        )
        // Retire the old DirectML spatial graph before accepting a shader install.
        // An independent, requested frame interpolation graph can still coexist.
        if (nativeModel == null) configureNativeGraph()
        val clearConfirmed = enhancement.configure(
            handle = handle,
            generation = nativeGeneration,
            mode = options.videoEnhancement,
            scale = options.enhancementScale,
            enhanceAtNativeSize = windows && options.enhanceAtNativeSize,
            allowLightFallback = options.allowLightAnime4kFallback,
            model = options.enhancementModel.takeIf { nativeModel == null },
            mediaReady = enhancementMediaReady,
            allowShaders = nativeModel == null && !windowOwnsVideo,
        )
        if (nativeModel != null) {
            if (clearConfirmed) configureNativeGraph()
            else {
                nativeEnhancement.release()
                publish(nativeGeneration) { it.copy(videoEnhancement = AnimeVideoEnhancementState(
                    options.videoEnhancement, AnimeVideoEnhancementPhase.FAILED, "无法确认增强已关闭，请重新打开视频",
                ), realtimeMotion = null) }
            }
        }
        return clearConfirmed
    }

    override fun setForegroundNative(foreground: Boolean, backgroundAudio: Boolean) {
        if (!foreground) { invalidateSpatialReadout(); discardStartup(); onlinePreparation.clear() }
        val handle = engine.value?.impl as? MPVHandle ?: return
        if (!foreground && backgroundAudio && videoBeforeBackground == null) {
            val selection = handle.getPropertyString("vid") ?: "auto"
            if (handle.setPropertyString("vid", "no")) videoBeforeBackground = selection
        } else if (foreground || !backgroundAudio) {
            videoBeforeBackground?.let { selection ->
                if (handle.setPropertyString("vid", selection)) videoBeforeBackground = null
            }
        }
        applyBufferPolicy()
        updateStatisticsObservation(handle)
    }

    private fun applyBufferPolicy() {
        val handle = engine.value?.impl as? MPVHandle ?: return
        val inactive = !foreground && !state.value.inPictureInPicture && !options.backgroundAudio
        val target = when {
            inactive -> 0
            warming -> options.bufferStartMs
            else -> options.bufferMaxMs
        }
        val minimum = if (inactive || warming) 0 else options.effectiveBufferRefillMs
        val desired = BufferTarget(options.bufferForwardBytes, options.bufferBackBytes, target, minimum,
            if (warming) options.bufferStartMs else options.bufferRebufferMs)
        // Model-only reconfiguration also invokes the foreground policy. Do not
        // re-enter the native handle on Main for six already accepted buffer values.
        val applied = appliedBufferTarget
        if (applied != null && applied.first === handle && applied.second == desired) return
        val accepted = listOf(
            handle.setPropertyString("demuxer-max-bytes", desired.forwardBytes.toString()),
            handle.setPropertyString("demuxer-max-back-bytes", desired.backBytes.toString()),
            handle.setPropertyDouble("cache-secs", desired.durationMs / 1000.0),
            handle.setPropertyDouble("demuxer-readahead-secs", 0.0),
            handle.setPropertyDouble("demuxer-hysteresis-secs", desired.refillMs / 1000.0),
            handle.setPropertyDouble("cache-pause-wait", desired.pauseWaitMs / 1000.0),
        ).all { it }
        appliedBufferTarget = if (accepted) handle to desired else null
        if (!accepted) mutableState.value = state.value.copy(
            capabilities = state.value.capabilities - AnimePlayerCapability.BUFFER_CONTROL,
            notice = "当前桌面内核未接受全部缓冲参数，仍可继续播放",
        )
    }

    override fun releaseNative() {
        statisticsRevision++
        frameWindow.reset()
        appliedBufferTarget = null
        enhancementMediaReady = false
        enhancement.release()
        // The closing backend cannot be handed back to the realtime consumer.
        windowOwnsVideo = false
        onlinePreparation.clear()
        videoRenderingActive.value = false
        statisticsJob?.cancel()
        statisticsJob = null
        statisticsHandle = null
        nativeEnhancement.release()
        mutableState.value = state.value.copy(nativeVideoStatistics = null, sourceFps = null, droppedFrames = null, bufferMetrics = null,
            frameMetrics = null, playbackViewportSize = null,
            videoEnhancement = AnimeVideoEnhancementState(
            mode = options.videoEnhancement,
            phase = AnimeVideoEnhancementPhase.OFF,
        ))
        videoBeforeBackground = null
        warming = true
        super.releaseNative()
        onlinePreparation.nativeClosed()
    }

}

@Composable
actual fun AnimePlayerSurface(player: AnimePlayer, modifier: Modifier) {
    val desktop = player as? DesktopAnimePlayer ?: return
    DisposableEffect(desktop) { onDispose { desktop.updateViewport(null) } }
    NativeAnimeSurface(desktop, modifier.onSizeChanged { desktop.updateViewport(it) })
}
