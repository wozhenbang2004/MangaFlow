package dev.mangaflow.anime.player

import dev.mangaflow.APP_DISPLAY_NAME

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import dev.mangaflow.enhancement.engine.DesktopAnimeJaNai
import dev.mangaflow.enhancement.engine.DesktopRealtimeRifeModels
import dev.mangaflow.enhancement.engine.EnhancementEngineIds
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.LocalWindowFullscreen
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import java.io.File
import jdk.jfr.Enabled
import jdk.jfr.Event
import jdk.jfr.Name
import jdk.jfr.StackTrace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.openani.mediamp.InternalMediampApi
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.mpv.MPVHandle
import org.openani.mediamp.mpv.MpvMediampPlayerFactory
import org.openani.mediamp.mpv.nGetFrameStateD3D11
import org.openani.mediamp.mpv.nGetFrameStateMacos
import org.openani.mediamp.mpv.nGetFrameStateOpenGL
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
    override val supportsDecoderStartup get() = windows && !(wantsVulkanOutput(options) && animeJaNai.canUseCudaVulkan())
    override val onlineStartupWaitMillis = 12_000L.takeIf { windows }
    override val onlineRebufferWaitMillis = 12_000L.takeIf { windows }
    override val streamCache by lazy { DesktopAnimeStreamCache.get(context) }
    private val thumbnailLock = Mutex()
    private val thumbnails = LinkedHashMap<Long, ImageBitmap>()
    private var thumbnailGeneration = -1L

    override suspend fun timelineThumbnail(positionMs: Long): ImageBitmap? {
        if (!windows) return null
        val owner = request ?: return null
        val generation = nativeGeneration
        return thumbnailLock.withLock {
            // A hover or explicit preview may queue behind decoding another
            // frame. Never reinterpret that old position on a replacement line.
            if (!isCurrent(generation) || request !== owner) return@withLock null
            if (thumbnailGeneration != generation) {
                thumbnails.clear()
                thumbnailGeneration = generation
            }
            thumbnails[positionMs]?.let { return@withLock it }
            val localUrl = localPlaybackUrl
            if (owner.localMedia != null && localUrl == null) return@withLock null
            val frame = readDesktopTimelineThumbnail(
                context, owner, localUrl, playerScope, positionMs,
            ) { streamCache } ?: return@withLock null
            if (!isCurrent(generation) || request !== owner) return@withLock null
            if (thumbnails.size >= 32) thumbnails.remove(thumbnails.keys.first())
            thumbnails[positionMs] = frame
            frame
        }
    }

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
    private data class RenderFrame(val generation: Long, val serial: Int, val size: IntSize)
    private class WatchOutput(val frame: RenderFrame?, val videoPts: Double?, val endedAt: Long)
    private data class TrackSelection(val session: Long, val audio: String?, val subtitle: String?)
    private var rendererTracks: TrackSelection? = null
    private var publishedFrame: RenderFrame? = null
    private var publishedFrameCount = 0L
    private class WatchSample(val at: Long, val timeline: Long, val revision: Long, val position: Long,
        val owner: Any, val frame: RenderFrame?, val videoPts: Double?)
    private var watchSample: WatchSample? = null

    // The existing statistics poll is the only sampler. Do not use a seek or playback speed
    // as elapsed time. Both the viewport and decoded output must have advanced continuously.
    private fun watchDelta(at: Long, frame: RenderFrame?, videoPts: Double?, flowing: Boolean): Long {
        val current = state.value
        val owner = viewportOwner
        val previous = watchSample
        watchSample = null
        if (!flowing || owner == null || current.isBuffering || current.awaitingSeek ||
            current.hasVideoTracks == false || frame == null && videoPts == null) return 0L
        watchSample = WatchSample(at, current.timelineGeneration, statisticsRevision, current.positionMs, owner, frame, videoPts)
        if (previous == null || previous.owner !== owner || previous.timeline != current.timelineGeneration ||
            previous.revision != statisticsRevision || current.positionMs <= previous.position) return 0L
        val oldFrame = previous.frame
        val advanced = if (frame != null) oldFrame != null && oldFrame.generation == frame.generation &&
            oldFrame.size == frame.size && oldFrame.serial != frame.serial
        else videoPts != null && previous.videoPts != null && videoPts > previous.videoPts
        return (at - previous.at).takeIf { advanced && it in 1L..1_800L } ?: 0L
    }
    private val videoRenderingActive = MutableStateFlow(false)
    private var windowOwnsVideo = false
    private var viewportSize: IntSize? = null
    private var viewportOwner: Any? = null
    private var rejectedVulkanSession: Long? = null
    private val animeJaNai = DesktopAnimeJaNai(File(context.dataRoot, "enhancement/engines"))
    private val nativeEnhancement = DesktopAnimeJaNaiEnhancement(
        runtime = animeJaNai,
        playbackState = state,
        scope = playerScope,
        renderingActive = videoRenderingActive,
        refreshHz = { context.playbackDisplayRefreshHz?.invoke() },
        observationEpoch = { state.value.timelineGeneration to statisticsRevision },
        onVulkanDecoderUnavailable = { handle ->
            val direct = engine.value as? WindowsVulkanMpvPlayer
            if (direct != null && direct.impl === handle) rejectVulkanSurface(direct.surface)
        },
    ) { generation, quality, motion ->
        publish(generation) { it.copy(videoEnhancement = quality ?: it.videoEnhancement, realtimeMotion = motion) }
    }
    private val wantsNativeModel: Boolean
        get() = usesDirectMlPicture(options)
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
            !usesDirectMlPicture(configuration) -> "auto-copy"
        animeJaNai.usesNativeRuntime() -> "d3d11va"
        else -> "auto"
    }

    private fun usesDirectMlPicture(configuration: AnimePlayerOptions) =
        configuration.enhancementModel?.engineId == EnhancementEngineIds.DESKTOP_REALTIME

    // The qualified CUDA surface reads back at up to 1080p. Keep the native
    // spatial models on the D3D11 route until a CUDA presentation path is verified.
    private fun wantsCudaRife(configuration: AnimePlayerOptions) =
        configuration.realtimeFrames?.model?.id == DesktopRealtimeRifeModels.LITE_ID && !usesDirectMlPicture(configuration)

    private fun wantsVulkanOutput(configuration: AnimePlayerOptions): Boolean =
        windows && context.fullscreenVideoOutput && !state.value.inPictureInPicture &&
            rejectedVulkanSession != state.value.sessionGeneration &&
            configuration.enhancementModel?.id == "animejanai-live:performance" && configuration.realtimeFrames != null

    private suspend fun createMpv(startupByteLimit: Long? = null): MediampPlayer {
        val (cudaAvailable, vulkanAvailable) = withContext(Dispatchers.IO) {
            // Runtime verification and shader/inference library loading stay off Swing.
            animeJaNai.configureProcess()
            animeJaNai.canUseCudaRife() to animeJaNai.canUseCudaVulkan()
        }
        val preroll = startupByteLimit != null
        while (true) {
            val configuration = options
            val cudaRife = cudaAvailable && wantsCudaRife(configuration)
            val vulkan = vulkanAvailable && !preroll && wantsVulkanOutput(configuration)
            val tracks = rendererTracks?.takeIf { !preroll && it.session == state.value.sessionGeneration }
            val surface = if (vulkan) withContext(Dispatchers.Main.immediate) {
                WindowsVulkanVideoSurface.create(::rejectVulkanSurface) {
                    val current = state.value
                    current.isPlaying && !current.playbackSuppressed &&
                        current.hasVideoTracks != false && videoBeforeBackground == null
                }
            } else null
            if (vulkan && surface == null) {
                rejectedVulkanSession = state.value.sessionGeneration
                continue
            }
            val backend = try {
                createMpvBackend(startupByteLimit, configuration, cudaRife, tracks, surface)
            } catch (failure: Throwable) {
                if (!vulkan || failure is CancellationException ||
                    failure !is Exception && failure !is LinkageError) throw failure
                rejectedVulkanSession = state.value.sessionGeneration
                continue
            }
            // A user can change an effect while the first renderer is being constructed.
            if (preroll || vulkan == (vulkanAvailable && wantsVulkanOutput(options)) &&
                (configuration.realtimeMotionIntent == options.realtimeMotionIntent ||
                    cudaRife == (cudaAvailable && wantsCudaRife(options)))) return backend
            backend.close()
        }
    }

    private suspend fun createMpvBackend(startupByteLimit: Long?, configuration: AnimePlayerOptions,
        cudaRife: Boolean, tracks: TrackSelection?, surface: WindowsVulkanVideoSurface?): MediampPlayer {
        var pending: MediampPlayer? = null
        val preroll = startupByteLimit != null
        return try {
            withContext(Dispatchers.IO) {
                val configure: (MPVHandle) -> Unit = { handle ->
                    handle.option("hwdec", if (cudaRife) "nvdec" else hardwareDecoder(configuration))
                    tracks?.audio?.let { handle.option("aid", it) }
                    tracks?.subtitle?.let { handle.option("sid", it) }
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
                }
                val backend = if (surface != null) {
                    WindowsVulkanMpvPlayer(context, playerScope.coroutineContext, surface, configure)
                } else MpvMediampPlayerFactory().create(context, playerScope.coroutineContext, configure)
                backend.also { pending = it }
            }
        } catch (failure: Throwable) {
            runCatching { pending?.close() }
            if (pending == null && surface != null) java.awt.EventQueue.invokeLater { surface.retire() }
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

    fun updateViewport(owner: Any, size: IntSize?) = command(fatal = false) {
        val visibleSize = size?.takeIf { it.width > 0 && it.height > 0 }
        if (visibleSize == null && viewportOwner !== owner) return@command
        viewportOwner = owner.takeIf { visibleSize != null }
        if (viewportSize != visibleSize && (visibleSize == null || engine.value is WindowsVulkanMpvPlayer)) {
            invalidateSpatialReadout()
        }
        viewportSize = visibleSize
        publish(nativeGeneration) { it.copy(playbackViewportSize = viewportSize) }
    }

    fun rejectVulkanSurface(surface: WindowsVulkanVideoSurface) = command(fatal = false) {
        val direct = engine.value as? WindowsVulkanMpvPlayer ?: return@command
        val session = state.value.sessionGeneration
        if (direct.surface !== surface || rejectedVulkanSession == session) return@command
        rejectedVulkanSession = session
        rememberRendererTracks(direct.impl as MPVHandle)
        reopenForRendererChange()
    }

    fun returnVulkanSurfaceToWindow(surface: WindowsVulkanVideoSurface) = command(fatal = false) {
        val direct = engine.value as? WindowsVulkanMpvPlayer ?: return@command
        if (direct.surface !== surface || context.fullscreenVideoOutput) return@command
        val generation = nativeGeneration
        val handle = direct.impl as MPVHandle
        rememberRendererTracks(handle)
        // A queued volume observation can trail a mute. Read this handle before replacing it.
        val volume = try { handle.getPropertyDoubleOrNull("volume") } catch (_: IllegalStateException) { null }
        if (!isCurrent(generation) || engine.value !== direct || context.fullscreenVideoOutput) return@command
        reopenForRendererChange(volume?.takeIf(Double::isFinite)?.let { (it / 100.0).coerceIn(0.0, 1.0).toFloat() })
    }

    private fun rememberRendererTracks(handle: MPVHandle) {
        val session = state.value.sessionGeneration
        val previous = rendererTracks?.takeIf { it.session == session }
        rendererTracks = TrackSelection(session, handle.getPropertyString("aid") ?: previous?.audio,
            handle.getPropertyString("sid") ?: previous?.subtitle)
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

    @OptIn(InternalMediampApi::class)
    @Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
    private fun readRenderedFrame(handle: MPVHandle): RenderFrame? {
        // MediaMP 0.5.1 dispatches each of these queries to the attached native renderer.
        // It only advances the ring serial after a frame is successfully published.
        val packed = when {
            windows -> nGetFrameStateD3D11(handle.ptr)
            System.getProperty("os.name", "").startsWith("Mac", ignoreCase = true) -> nGetFrameStateMacos(handle.ptr)
            else -> nGetFrameStateOpenGL(handle.ptr)
        }
        if ((packed ushr 44 and 0xF) == 0xFL) return null
        val width = (packed ushr 30 and 0x3FFF).toInt()
        val height = (packed ushr 16 and 0x3FFF).toInt()
        if (width == 0 || height == 0) return null
        return RenderFrame(packed ushr 48, (packed and 0xFFFF).toInt(), IntSize(width, height))
    }

    private fun renderedVideoSize(handle: MPVHandle, frame: RenderFrame): IntSize {
        val size = frame.size
        fun dim(name: String) = handle.getPropertyLongOrNull("osd-dimensions/$name")?.toInt()
        if (dim("w") != size.width || dim("h") != size.height) return size
        val left = dim("ml") ?: return size
        val right = dim("mr") ?: return size
        val top = dim("mt") ?: return size
        val bottom = dim("mb") ?: return size
        return IntSize(size.width - left - right, size.height - top - bottom)
            .takeIf { it.width in 1..size.width && it.height in 1..size.height } ?: size
    }

    private fun updateStatisticsObservation(handle: MPVHandle?) {
        val rendering = handle != null && state.value.isPlaying && !state.value.playbackSuppressed &&
            state.value.hasVideoTracks != false && (foreground || state.value.inPictureInPicture)
        videoRenderingActive.value = rendering
        if (!rendering) {
            watchSample = null
            publishedFrame = null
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
                        val frame = if (engine.value is WindowsVulkanMpvPlayer) null
                            else try { readRenderedFrame(handle) } catch (_: LinkageError) { null }
                        val videoPts = if (frame == null && engine.value is WindowsVulkanMpvPlayer)
                            handle.getPropertyDoubleOrNull("video-pts")?.takeIf { it.isFinite() } else null
                        val output = WatchOutput(frame, videoPts, wallTimeMillis())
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
                            renderedVideoSize = frame?.let { renderedVideoSize(handle, it) },
                            avSyncSeconds = handle.getPropertyDoubleOrNull("avsync")?.takeIf(Double::isFinite),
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
                        Triple(fps, statistics, buffers) to output
                    }.getOrNull()
                }
                val backend = engine.value
                if (!isCurrent(generation) || backend?.impl !== handle) break
                if (state.value.timelineGeneration != timeline || statisticsRevision != revision) {
                    if (videoRenderingActive.value) delay(1_000L)
                    continue
                }
                onlinePreparation.expireRetained(state.value.positionMs)
                // The display provider reads AWT state and remains on Main, unlike native properties.
                val refreshHz = context.playbackDisplayRefreshHz?.invoke()
                if (sample != null) {
                    val (fps, drops, buffers) = sample.first
                    val output = sample.second
                    val frame = output.frame
                    val flowing = videoRenderingActive.value && state.value.isPlaying && !state.value.playbackSuppressed
                    val watched = watchDelta(drops.sampledAtMillis, frame, output.videoPts, flowing)
                    val previous = publishedFrame
                    if (flowing && frame != null && previous != null && previous.generation == frame.generation && previous.size == frame.size)
                        publishedFrameCount += (frame.serial - previous.serial) and 0xFFFF
                    publishedFrame = frame.takeIf { flowing }
                    val frames = frameWindow.sample(drops.sampledAtMillis,
                        epoch = listOf(generation, timeline, revision, state.value.speed, frame?.generation, frame?.size),
                        flowing = flowing,
                        outputFrames = publishedFrameCount.takeIf { frame != null },
                        droppedFrames = if (drops.decoderDroppedFrames != null && drops.outputDroppedFrames != null)
                            drops.decoderDroppedFrames + drops.outputDroppedFrames else null,
                        decoderDroppedFrames = drops.decoderDroppedFrames, outputDroppedFrames = drops.outputDroppedFrames,
                    )
                    val resolution = if (videoRenderingActive.value && !windowOwnsVideo) nativeEnhancement.confirmedSpatialOutput(
                        handle, generation, drops.decoderInputSize, drops.filterOutputSize) else null
                    publish(generation) { it.copy(sourceFps = fps, droppedFrames = drops.outputDroppedFrames,
                        nativeVideoStatistics = drops.copy(confirmedSpatialOutputSize = resolution),
                        displayRefreshHz = refreshHz, bufferMetrics = buffers,
                        visibleWatch = AnimeVisibleWatch.advance(it.visibleWatch, watched, drops.sampledAtMillis, output.endedAt),
                        frameMetrics = frames) }
                    if (flowing) {
                        val playback = state.value
                        val event = AnimeVideoSample()
                        if (event.isEnabled) {
                            event.mediaPositionMs = playback.positionMs
                            event.timelineGeneration = timeline
                            event.nativeGeneration = generation
                            event.statisticsRevision = revision
                            val surface = (backend as? WindowsVulkanMpvPlayer)?.surface
                            event.outputBackend = if (surface != null) "windows-native-vulkan" else "mediamp-embedded"
                            event.videoHostHwnd = surface?.hostHwnd ?: 0L
                            event.lastPlacedChildHwnd = surface?.lastPlacedChildHwnd ?: 0L
                            event.playbackSpeed = playback.speed
                            event.publishedFrames = if (frame != null) publishedFrameCount else -1
                            event.decoderDrops = drops.decoderDroppedFrames ?: -1
                            event.outputDrops = drops.outputDroppedFrames ?: -1
                            event.avSyncSeconds = drops.avSyncSeconds ?: Double.NaN
                            event.sourceFps = fps ?: Double.NaN
                            event.targetFps = playback.realtimeMotion?.targetFps ?: Double.NaN
                            event.filterFps = drops.estimatedFilterFps ?: Double.NaN
                            event.rendererFps = frames?.outputFps ?: Double.NaN
                            event.decoder = drops.hardwareDecoder
                            event.output = drops.videoOutput
                            event.motion = playback.realtimeMotion?.detail
                            event.picture = playback.videoEnhancement.detail
                            event.commit()
                        }
                    }
                } else {
                    watchSample = null
                    publishedFrame = null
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
        val current = state.value
        val rendererIntentChanged = wantsVulkanOutput(previous) != wantsVulkanOutput(next) ||
            previous.realtimeMotionIntent != next.realtimeMotionIntent && wantsCudaRife(previous) != wantsCudaRife(next)
        if (windows && rendererIntentChanged && (next.enhancementSessionGeneration ?: current.sessionGeneration) ==
            current.sessionGeneration && current.phase in setOf(AnimePlayerPhase.OPENING, AnimePlayerPhase.READY)) {
            val handle = engine.value?.impl as? MPVHandle
            if (handle != null) {
                val cuda = handle.getPropertyString("hwdec") == "nvdec"
                val desiredVulkan = wantsVulkanOutput(next) && animeJaNai.canUseCudaVulkan()
                val vulkan = engine.value is WindowsVulkanMpvPlayer
                if (vulkan != desiredVulkan || !vulkan && cuda != (wantsCudaRife(next) && animeJaNai.canUseCudaRife())) {
                    rememberRendererTracks(handle)
                    reopenForRendererChange()
                    return
                }
            }
        }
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
            vulkanOutput = engine.value is WindowsVulkanMpvPlayer,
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
        publishedFrame = null
        publishedFrameCount = 0L
        watchSample = null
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

internal fun AnimePlayer.usesWindowsVulkanPresentation(): Boolean =
    (this as? DesktopAnimePlayer)?.engine?.value is WindowsVulkanMpvPlayer

/** Opt-in JFR samples reuse the existing native observation and carry no media paths. */
@Name("dev.mangaflow.AnimeVideoSample")
@Enabled(false)
@StackTrace(false)
private class AnimeVideoSample : Event() {
    @JvmField var mediaPositionMs = 0L
    @JvmField var timelineGeneration = 0L
    // Application observation boundaries, not native swapchain or screen presentation IDs.
    @JvmField var nativeGeneration = 0L
    @JvmField var statisticsRevision = 0L
    @JvmField var outputBackend: String? = null
    // Win32 window identifiers, not swapchain addresses. Zero is unknown/not applicable.
    @JvmField var videoHostHwnd = 0L
    @JvmField var lastPlacedChildHwnd = 0L
    @JvmField var playbackSpeed = Float.NaN
    @JvmField var publishedFrames = -1L
    @JvmField var decoderDrops = -1L
    @JvmField var outputDrops = -1L
    @JvmField var avSyncSeconds = Double.NaN
    @JvmField var sourceFps = Double.NaN
    @JvmField var targetFps = Double.NaN
    @JvmField var filterFps = Double.NaN
    @JvmField var rendererFps = Double.NaN
    @JvmField var decoder: String? = null
    @JvmField var output: String? = null
    @JvmField var motion: String? = null
    @JvmField var picture: String? = null
}

val LocalWindowsNormalAnimeExit = compositionLocalOf { false }

@Composable
actual fun AnimePlayerSurface(player: AnimePlayer, modifier: Modifier) {
    val desktop = player as? DesktopAnimePlayer ?: return
    val owner = remember(desktop) { Any() }
    DisposableEffect(desktop, owner) { onDispose { desktop.updateViewport(owner, null) } }
    val backend by desktop.engine.collectAsState()
    val bounded = modifier.onSizeChanged { desktop.updateViewport(owner, it) }
    val direct = backend as? WindowsVulkanMpvPlayer
    val videoWindow = LocalWindowsVideoOwner.current
    val mountedFullscreen = remember(direct, videoWindow) { booleanArrayOf(false) }
    when {
        direct == null -> NativeAnimeSurface(desktop, bounded)
        LocalWindowFullscreen.current?.active == true -> {
            SideEffect { mountedFullscreen[0] = videoWindow != null && videoWindow.background.alpha < 255 }
            direct.surface.Display(bounded)
        }
        else -> {
            // Only the same main-window surface can leave fullscreen without rejecting the session.
            val normalExit = LocalWindowsNormalAnimeExit.current && mountedFullscreen[0]
            LaunchedEffect(direct) {
                if (normalExit) desktop.returnVulkanSurfaceToWindow(direct.surface)
                else desktop.rejectVulkanSurface(direct.surface)
            }
            androidx.compose.foundation.layout.Box(bounded)
        }
    }
}
