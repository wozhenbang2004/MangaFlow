package dev.mangaflow.anime.player

import androidx.compose.ui.unit.IntSize
import dev.mangaflow.enhancement.engine.DesktopAnimeJaNai
import dev.mangaflow.enhancement.engine.DesktopRealtimeRifeModels
import dev.mangaflow.enhancement.engine.EngineModel
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import org.openani.mediamp.mpv.MPVHandle
import kotlin.math.abs
import kotlin.math.roundToInt

/** The filter stays in the current player's graph; audio, subtitles, seeking and track ownership stay with mpv. */
internal class DesktopAnimeJaNaiEnhancement(
    private val runtime: DesktopAnimeJaNai,
    private val playbackState: StateFlow<AnimePlayerState>,
    private val scope: CoroutineScope,
    private val renderingActive: StateFlow<Boolean>,
    private val refreshHz: () -> Double?,
    private val observationEpoch: () -> Pair<Long, Long>,
    private val update: (Long, AnimeVideoEnhancementState?, AnimeRealtimeMotionState?) -> Unit,
) {
    private data class Target(
        val handle: MPVHandle,
        val generation: Long,
        val mode: AnimeVideoEnhancementMode,
        val model: EngineModel?,
        val frames: AnimeRealtimeFrameRequest?,
    )

    private var target: Target? = null
    private var job: Job? = null
    private var filter: DesktopAnimeJaNai.FilterSession? = null
    private data class SpatialReceipt(
        val epoch: Pair<Long, Long>, val input: IntSize, val output: IntSize, val observedAt: Long,
    )
    private var spatialReceipt: SpatialReceipt? = null

    fun confirmedSpatialOutput(handle: MPVHandle, generation: Long, input: IntSize?, output: IntSize?): IntSize? {
        val owner = target ?: return null
        val receipt = spatialReceipt ?: return null
        return receipt.output.takeIf {
            owner.handle === handle && owner.generation == generation && renderingActive.value &&
                receipt.epoch == observationEpoch() && receipt.input == input && it == output &&
                monotonicTimeMillis() - receipt.observedAt in 0L until 1_800L
        }
    }

    fun configure(handle: MPVHandle?, generation: Long, mode: AnimeVideoEnhancementMode,
        mediaReady: Boolean, model: EngineModel?, frames: AnimeRealtimeFrameRequest?) {
        val next = handle?.takeIf { mediaReady && (model != null || frames != null) }
            ?.let { Target(it, generation, if (model == null) AnimeVideoEnhancementMode.OFF else mode, model, frames) }
        if (target == next) return
        release()
        target = next
        if (next == null) return

        job = scope.launch(Dispatchers.Main.immediate) {
            var inputWidth: Int? = null
            var inputHeight: Int? = null
            var targetFps: Double? = null
            var motionIssue: String? = null
            val frames = next.frames
            val lite = frames?.model?.id == DesktopRealtimeRifeModels.LITE_ID
            fun state(phase: AnimeVideoEnhancementPhase, detail: String, width: Int? = null, height: Int? = null,
                outputFps: Double? = null, pictureObserved: Boolean = false, motionObserved: Boolean = false) {
                if (target != next) return
                val confirmingOutput = phase == AnimeVideoEnhancementPhase.ACTIVE
                val quality = next.model?.let { model ->
                    val awaitingPicture = confirmingOutput && !pictureObserved
                    val picturePhase = if (awaitingPicture) AnimeVideoEnhancementPhase.CONFIGURED else phase
                    val pictureDetail = if (awaitingPicture) "DirectML 已挂载，等待画质增强输出" else detail
                    AnimeVideoEnhancementState(next.mode, picturePhase, pictureDetail, inputWidth, inputHeight, width, height,
                        modelName = model.title.takeIf { pictureObserved || picturePhase == AnimeVideoEnhancementPhase.CONFIGURED })
                }
                val motion = frames?.let { request ->
                    val noTarget = motionIssue != null || targetFps == null && confirmingOutput
                    val awaitingMotion = confirmingOutput && !motionObserved
                    val motionPhase = when {
                        noTarget -> AnimeVideoEnhancementPhase.UNAVAILABLE
                        awaitingMotion -> AnimeVideoEnhancementPhase.CONFIGURED
                        else -> phase
                    }
                    val motionDetail = when {
                        noTarget -> motionIssue ?: "目标帧率未落在当前源帧率的可补帧范围"
                        awaitingMotion -> "补帧已挂载，等待输出帧率确认"
                        else -> detail
                    }
                    AnimeRealtimeMotionState(request.model.title, motionPhase, motionDetail,
                        graphFps = outputFps, inputWidth = inputWidth, inputHeight = inputHeight, targetFps = targetFps)
                }
                update(generation, quality, motion)
            }
            try {
                if (!runtime.usesNativeRuntime()) {
                    state(AnimeVideoEnhancementPhase.UNAVAILABLE, runtime.unavailableReason())
                    return@launch
                }
                var initialPts: Double? = null
                var outputDeadlineNanos = Long.MAX_VALUE
                var lastDropCount: Long? = null
                var overloadSamples = 0
                var precedingSpatialPosition: Pair<Pair<Long, Long>, Double>? = null
                var precedingActivationPosition: Pair<Pair<Long, Long>, Double>? = null
                var liteSizeSupportedAtAttach: Boolean? = null
                var settleUntil = 0L
                var sampleEpoch = observationEpoch()
                var sampleSpeed = playbackState.value.speed
                var keepPictureOnly = false
                var autoFactorAtAttach: Double? = null
                suspend fun waitForInput(phase: AnimeVideoEnhancementPhase, detail: String) {
                    clearFilter()
                    targetFps = null
                    motionIssue = null
                    liteSizeSupportedAtAttach = null
                    lastDropCount = null
                    overloadSamples = 0
                    precedingSpatialPosition = null
                    precedingActivationPosition = null
                    state(phase, detail)
                    delay(if (phase == AnimeVideoEnhancementPhase.WAITING) 400L else 2_000L)
                    renderingActive.first { it }
                }
                while (target == next) {
                    val backend = next.handle
                    val epoch = observationEpoch()
                    val sampledAt = monotonicTimeMillis()
                    val inspectOutput = filter != null
                    val observation = withContext(Dispatchers.IO) { readObservation(backend, inspectOutput) }
                    if (target != next) return@launch
                    if (observationEpoch() != epoch) continue
                    val playback = playbackState.value
                    val flowing = renderingActive.value && playback.isPlaying &&
                        !playback.playbackSuppressed && !observation.paused && !observation.seeking
                    if (sampleEpoch != epoch || sampleSpeed != playback.speed || !flowing) {
                        sampleEpoch = epoch
                        sampleSpeed = playback.speed
                        lastDropCount = null
                        overloadSamples = 0
                        initialPts = observation.position
                        precedingActivationPosition = null
                        precedingSpatialPosition = null
                        spatialReceipt = null
                        outputDeadlineNanos = System.nanoTime() + 12_000_000_000L
                        settleUntil = maxOf(settleUntil, sampledAt + 1_500L)
                    }
                    inputWidth = observation.width
                    inputHeight = observation.height
                    val color = observation.color
                    val sourceFps = observation.sourceFps
                    val width = inputWidth
                    val height = inputHeight
                    val format = observation.hardwareDecoder
                    val paused = observation.paused
                    val cuda = lite && next.model == null && format == "nvdec"
                    when {
                        width == null || height == null || color.isNullOrBlank() || color in setOf("auto", "unknown") -> {
                            waitForInput(AnimeVideoEnhancementPhase.WAITING, "等待解码画面与色彩信息")
                            continue
                        }
                        sourceFps == null || format.isNullOrBlank() -> {
                            waitForInput(AnimeVideoEnhancementPhase.WAITING, "等待片源帧率与解码器就绪")
                            continue
                        }
                        color !in sdr || width.toLong() * height > 1920L * 1080L || sourceFps !in 12.0..61.0 -> {
                            waitForInput(AnimeVideoEnhancementPhase.UNAVAILABLE, "当前片源不在 SDR 1080p 与 12–61 FPS 的试用范围")
                            continue
                        }
                        !cuda && format != "d3d11va" && !(lite && next.model == null && format == "no") -> {
                            // Lite alone can let the pinned native filter auto-upload software-decoded frames.
                            // Other graphs keep the existing hardware decoder requirement.
                            waitForInput(AnimeVideoEnhancementPhase.UNAVAILABLE,
                                if (lite && format == "no") "轻量补帧可使用软件解码，组合实时超分需要 Direct3D 11 硬解"
                                else "当前视频未使用 Direct3D 11 硬件解码")
                            continue
                        }
                    }
                    val liteSizeSupported = !lite || if (cuda) {
                        maxOf(width, height) <= 1920 && minOf(width, height) <= 1080
                    } else maxOf(width, height) <= 1280 && minOf(width, height) <= 720
                    val sizeIssue = if (cuda) "NVIDIA 轻量补帧支持 1920×1080 以内的片源"
                    else "DirectML 轻量补帧支持 720p 以内，1080p 需使用 NVIDIA 硬解路径"
                    if (!liteSizeSupported && next.model == null) {
                        waitForInput(AnimeVideoEnhancementPhase.UNAVAILABLE, sizeIssue)
                        continue
                    }
                    val autoFactor = if (frames?.automatic == true && liteSizeSupported && !keepPictureOnly) {
                        val ceiling = (playback.displayRefreshHz ?: refreshHz())?.takeIf { it.isFinite() && it > 0 } ?: 240.0
                        minOf(2.0, ceiling / (sourceFps * playback.speed))
                    } else null
                    val changedCadence = autoFactor != null && autoFactorAtAttach?.let { old ->
                        // Rebuild only for a meaningful rate change or crossing the native cadence.
                        abs(old - autoFactor) > .02 || (old <= 1.01) != (autoFactor <= 1.01)
                    } == true
                    if (filter != null && (lite && liteSizeSupportedAtAttach != liteSizeSupported ||
                            flowing && changedCadence)) {
                        check(clearFilter()) { "旧滤镜未释放" }
                        precedingActivationPosition = null
                        precedingSpatialPosition = null
                        lastDropCount = null
                        overloadSamples = 0
                        targetFps = null
                    }
                    if (filter == null) {
                        val requestedFps = frames?.let { request ->
                            if (request.automatic) autoFactor?.times(sourceFps)
                            else request.targetFps ?: sourceFps * 2
                        }
                        val requestedRatio = requestedFps?.let { rationalFactor(it, sourceFps) }
                        motionIssue = when {
                            keepPictureOnly -> "组合处理持续丢帧，已暂停补帧并保留画质增强"
                            !liteSizeSupported -> sizeIssue
                            autoFactor != null && autoFactor <= 1.01 -> "当前倍速已达到屏幕刷新率，暂停插帧"
                            lite && requestedFps != null && requestedFps > sourceFps * 2 ->
                                "轻量补帧最多支持源帧率的 2×，请选择 2× 或自动"
                            frames != null && requestedRatio == null -> "目标帧率未落在当前源帧率的可补帧范围"
                            else -> null
                        }
                        val issue = motionIssue
                        if (issue != null && next.model == null) {
                            if (autoFactor != null && autoFactor <= 1.01) {
                                waitForInput(AnimeVideoEnhancementPhase.WAITING, issue)
                                continue
                            }
                            state(AnimeVideoEnhancementPhase.UNAVAILABLE, issue)
                            return@launch
                        }
                        val ratio = requestedRatio.takeIf { issue == null }
                        // Adding a filter while paused makes mpv refresh by decoding from an exact
                        // seek. Wait for playback time to advance on this timeline before attaching.
                        val position = observation.position?.takeIf {
                            !paused && !observation.seeking && renderingActive.value && observationEpoch() == epoch
                        }
                        val precedingActivation = precedingActivationPosition
                        precedingActivationPosition = position?.let { epoch to it }
                        if (position == null || precedingActivation == null ||
                            precedingActivation.first != epoch || position <= precedingActivation.second) {
                            state(AnimeVideoEnhancementPhase.WAITING, "等待播放继续后启用增强")
                            if (renderingActive.value) delay(150L) else renderingActive.first { it }
                            continue
                        }
                        val current = withContext(Dispatchers.IO) {
                            val prepared = runtime.session(next.model, frames?.model?.takeIf { ratio != null }, ratio, cuda)
                            var attached = false
                            try {
                                // Preparation may outlive a new pause, seek or playback target.
                                val canAttach = !isPaused(backend) && !isSeeking(backend)
                                withContext(Dispatchers.Main.immediate) {
                                    if (target != next || !canAttach || !renderingActive.value ||
                                        observationEpoch() != epoch) false
                                    else {
                                        if (prepared != null) {
                                            check(backend.command("vf", "add", prepared.filter)) { "原生滤镜无法加载" }
                                            filter = prepared
                                            attached = true
                                        }
                                        true
                                    }
                                }
                            } finally {
                                if (!attached) prepared?.close()
                            }
                        }
                        if (target != next) return@launch
                        if (!current) {
                            precedingActivationPosition = null
                            continue
                        }
                        if (filter == null) {
                            state(AnimeVideoEnhancementPhase.UNAVAILABLE, runtime.unavailableReason())
                            return@launch
                        }
                        liteSizeSupportedAtAttach = liteSizeSupported
                        autoFactorAtAttach = autoFactor
                        targetFps = ratio?.let { (numerator, denominator) -> sourceFps * numerator / denominator }
                        initialPts = position
                        outputDeadlineNanos = System.nanoTime() + 12_000_000_000L
                        settleUntil = monotonicTimeMillis() + if (cuda) 6_000L else 1_500L
                        state(AnimeVideoEnhancementPhase.CONFIGURED,
                            if (cuda) "NVIDIA 补帧正在预热，等待实际输出" else "DirectML 已配置，等待实际输出")
                    }
                    val native = checkNotNull(filter)
                    val receipt = withContext(Dispatchers.IO) {
                        runCatching { native.stats.takeIf { it.isFile && it.length() in 1L..32768L }?.readText() }.getOrNull()
                    }
                    if (target != next || filter !== native || observationEpoch() != epoch) continue
                    val outWidth = observation.outputWidth
                    val outHeight = observation.outputHeight
                    val position = observation.position
                    val filteredFps = observation.filteredFps
                    val modelReceipt = if (native.temporal) "Applied Temporal Model: ${native.weightName} ("
                        else "Applied Model: ${native.weightName};"
                    // The graph can produce enhanced pictures before mpv has an interpolation
                    // rate estimate. Each effect owns its own execution receipt.
                    val advanced = flowing && position != null && position != initialPts
                    val pictureObserved = advanced && native.weightName != null && receipt?.contains(modelReceipt) == true &&
                        outWidth == width * native.scale && outHeight == height * native.scale
                    val rifeCode = native.rifeCode
                    val motionObserved = advanced && rifeCode != null &&
                        receipt?.contains("applied RIFE v$rifeCode Interpolation ", ignoreCase = true) == true &&
                        filteredFps != null && filteredFps > sourceFps * 1.07
                    val spatialPosition = position?.takeIf {
                        pictureObserved && !paused && renderingActive.value && observationEpoch() == epoch
                    }
                    val preceding = precedingSpatialPosition
                    if (spatialPosition == null || preceding == null || preceding.first != epoch) spatialReceipt = null
                    else if (spatialPosition > preceding.second && outWidth != null && outHeight != null) {
                        spatialReceipt = SpatialReceipt(epoch, IntSize(width, height),
                            IntSize(outWidth, outHeight), sampledAt)
                    }
                    precedingSpatialPosition = spatialPosition?.let { epoch to it }
                    if (pictureObserved || motionObserved) {
                        val dropped = observation.droppedFrames
                        val previousDrops = lastDropCount
                        if (sampledAt >= settleUntil && dropped != null &&
                            previousDrops != null && dropped - previousDrops >= 4) overloadSamples++
                        else overloadSamples = 0
                        lastDropCount = dropped
                        // GLSL has its own cost-based downshift. Give it a full output
                        // window before withdrawing the independent motion filter.
                        val shaderPhase = playback.videoEnhancement.phase
                        val shaders = next.model == null && (shaderPhase == AnimeVideoEnhancementPhase.ACTIVE ||
                            shaderPhase == AnimeVideoEnhancementPhase.CONFIGURED)
                        val threshold = if (shaders) 12 else 3
                        if (overloadSamples >= threshold) {
                            check(clearFilter()) { "旧滤镜未释放" }
                            if (next.model != null && native.rifeCode != null && !keepPictureOnly) {
                                keepPictureOnly = true
                                waitForInput(AnimeVideoEnhancementPhase.WAITING, "组合处理持续丢帧，正在保留画质增强")
                                continue
                            }
                            state(AnimeVideoEnhancementPhase.UNAVAILABLE, if (next.model == null)
                                "补帧持续丢帧，已恢复源帧率" else "画面处理持续丢帧，已恢复原画")
                            return@launch
                        }
                        val nativePasses = receipt?.lineSequence()?.any { "Native kernels:" in it } == true
                        val directMlPasses = receipt?.contains("; using DirectML") == true
                        val executedBackend = when {
                            cuda -> "NVIDIA CUDA 补帧已输出"
                            nativePasses && directMlPasses -> "原生 GPU Kernel / DirectML 已输出"
                            nativePasses -> "原生 GPU Kernel 已输出"
                            else -> "DirectML 已输出"
                        }
                        val detail = listOfNotNull(executedBackend,
                            if (pictureObserved) "${outWidth}×$outHeight" else null,
                            filteredFps?.takeIf { motionObserved }?.let { "滤镜输出估计 ${(it * 10).roundToInt() / 10.0} FPS" })
                        state(AnimeVideoEnhancementPhase.ACTIVE, detail.joinToString(" · "),
                            outWidth.takeIf { pictureObserved }, outHeight.takeIf { pictureObserved },
                            filteredFps.takeIf { motionObserved }, pictureObserved = pictureObserved, motionObserved = motionObserved)
                        outputDeadlineNanos = System.nanoTime() + 12_000_000_000L
                    } else if (!flowing) {
                        outputDeadlineNanos = System.nanoTime() + 12_000_000_000L
                    } else if (System.nanoTime() >= outputDeadlineNanos) {
                        clearFilter()
                        state(AnimeVideoEnhancementPhase.UNAVAILABLE, "未观察到模型输出，已恢复原画与源帧率")
                        return@launch
                    }
                    delay(600)
                    if (!renderingActive.value) {
                        renderingActive.first { it }
                        outputDeadlineNanos = System.nanoTime() + 12_000_000_000L
                        lastDropCount = null
                        overloadSamples = 0
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                if (target == next) {
                    clearFilter()
                    state(AnimeVideoEnhancementPhase.FAILED, "原生增强暂不可用，已请求恢复原画与源帧率")
                }
            }
        }
    }

    fun release() {
        job?.cancel()
        job = null
        clearFilter()
        target = null
    }

    private fun clearFilter(): Boolean {
        spatialReceipt = null
        val prepared = filter ?: return true
        filter = null
        val removed = runCatching { target?.handle?.command("vf", "remove", "@mangaflow-aji") }.getOrNull()
        prepared.close()
        return removed == true
    }

    private fun dimension(handle: MPVHandle, property: String): Int? =
        handle.getPropertyLongOrNull(property)?.takeIf { it in 1..32768 }?.toInt()

    private data class Observation(
        val width: Int?, val height: Int?, val color: String?, val sourceFps: Double?,
        val hardwareDecoder: String?, val paused: Boolean, val seeking: Boolean,
        val outputWidth: Int?, val outputHeight: Int?,
        val position: Double?, val filteredFps: Double?, val droppedFrames: Long?,
    )

    private fun isPaused(handle: MPVHandle): Boolean =
        handle.getPropertyBooleanOrNull("pause") == true || handle.getPropertyBooleanOrNull("paused-for-cache") == true

    private fun isSeeking(handle: MPVHandle): Boolean = handle.getPropertyBooleanOrNull("seeking") == true

    /** Native property reads may wait for mpv; their registry-owned lifetime is safe off the UI thread. */
    private fun readObservation(handle: MPVHandle, inspectOutput: Boolean) = Observation(
        width = dimension(handle, "video-dec-params/w"),
        height = dimension(handle, "video-dec-params/h"),
        color = handle.getPropertyString("video-params/gamma")?.lowercase(),
        sourceFps = (handle.getPropertyDoubleOrNull("container-fps")?.takeIf { it.isFinite() && it > 0 } ?:
            handle.getPropertyDoubleOrNull("current-tracks/video/demux-fps")?.takeIf { it.isFinite() && it > 0 }),
        hardwareDecoder = handle.getPropertyString("hwdec-current"),
        paused = isPaused(handle),
        seeking = isSeeking(handle),
        outputWidth = if (inspectOutput) dimension(handle, "video-out-params/w") else null,
        outputHeight = if (inspectOutput) dimension(handle, "video-out-params/h") else null,
        position = handle.getPropertyDoubleOrNull("time-pos")?.takeIf(Double::isFinite),
        filteredFps = if (inspectOutput) handle.getPropertyDoubleOrNull("estimated-vf-fps")
            ?.takeIf { it.isFinite() && it in 1.0..240.0 } else null,
        droppedFrames = if (inspectOutput) handle.getPropertyLongOrNull("frame-drop-count")?.takeIf { it >= 0L } else null,
    )

    private fun rationalFactor(target: Double, source: Double): Pair<Int, Int>? {
        val ratio = target / source
        if (ratio <= 1.01 || ratio > 8) return null
        var nearest = Double.MAX_VALUE
        var selected: Pair<Int, Int>? = null
        for (denominator in 1..1001) {
            val numerator = (denominator * ratio).roundToInt()
            val error = abs(numerator.toDouble() / denominator - ratio)
            if (error < nearest) {
                nearest = error
                selected = numerator to denominator
                if (error < 0.0000001) break
            }
        }
        return selected
    }

    private companion object {
        val sdr = setOf("bt.1886", "srgb", "gamma1.8", "gamma2.0", "gamma2.2", "gamma2.4", "gamma2.8", "prophoto")
    }
}
