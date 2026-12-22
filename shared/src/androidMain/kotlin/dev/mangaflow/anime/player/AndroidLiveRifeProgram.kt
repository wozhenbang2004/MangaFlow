@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package dev.mangaflow.anime.player

import android.opengl.GLES20
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.effect.GlShaderProgram
import dev.mangaflow.enhancement.engine.AndroidLiveRifeVulkan
import java.util.concurrent.Executor
import kotlin.math.abs
import kotlin.math.roundToLong

/** Generates frame timestamps against the original stream clock, leaving audio and subtitle ownership in ExoPlayer. */
internal class AndroidLiveRifeProgram(
    private val model: AndroidLiveRifeVulkan,
    private val targetFps: Double?,
    private val automatic: Boolean = false,
    private val seekGeneration: () -> Long,
    private val playbackSpeed: () -> Float,
    private val onSynthesizedFrame: (generation: Long, pts: Long) -> Unit,
    private val onReset: (generation: Long) -> Unit,
    private val onRelease: () -> Unit,
    private val displayRefreshRate: () -> Double? = { null },
    private val report: (RifeSample) -> Unit,
) : GlShaderProgram {
    private var inputListener: GlShaderProgram.InputListener = object : GlShaderProgram.InputListener {}
    private var outputListener: GlShaderProgram.OutputListener = object : GlShaderProgram.OutputListener {}
    private var errorListener: GlShaderProgram.ErrorListener = GlShaderProgram.ErrorListener {}
    private var errorExecutor: Executor = Executor { it.run() }
    private val owner = Any()
    private var output: GlTextureInfo? = null
    // Keep the decoder/effect texture until the last consumer releases this pair.
    // Original frames can then flow straight to the next GL stage with their own PTS.
    private var sourceTexture: GlTextureInfo? = null
    private var outstanding: GlTextureInfo? = null
    private var width = 0
    private var height = 0
    // slot names describe the last committed input and the next texture to replace.
    private var previousSlot = 1
    private var previousInputCaptured = false
    private var currentInputCaptured = false
    private var skipPair = false
    private var interopFailure: String? = null
    private var inputGeneration = NONE
    private var previousTimelinePts = NONE
    private var previousPts = NONE
    private var currentPts = NONE
    private var lastPts = NONE
    private var originPts = NONE
    private var gridIndex = 0L
    private var pairPending = false
    private val inFlight get() = outstanding != null
    private var endRequested = false
    private var ended = false
    private var failed = false
    private var sourceOnly = false
    private var sampleStart = NONE
    private var sampleFrames = 0L
    private var synthesized = 0L
    private var sampledSynthesized = 0L
    private var sampleWallTime = 0L
    private var slowPairs = 0
    private var speed = 1f
    private var displayLimited = false
    private var pairWorkNanos = 0L
    private var pairBudgetNanos = 0L
    private val inputIntervals = LongArray(8)
    private var intervalCount = 0
    private var intervalIndex = 0
    private var observedInputFps: Double? = null
    private var observedDisplayHz: Double? = null
    private var resolvedTargetFps: Double? = if (automatic) null else targetFps
    private var emptyIntervals = 0
    private var detachReason: String? = null
    private var lastInferenceNanos: Long? = null
    private val stageProbe = AndroidLiveRifeStageProbe()

    override fun setInputListener(listener: GlShaderProgram.InputListener) {
        // Media3 can retain this first effect across streams with the same effects.
        // The replacement input is connected after the old stream has drained.
        if (listener !== inputListener && ended && !failed) {
            val generation = seekGeneration()
            val fallback = detachReason.takeIf { inputGeneration == generation }
            endRequested = false
            ended = false
            previousTimelinePts = NONE
            resetHistory(generation)
            detachReason = fallback
            sourceOnly = fallback != null
        }
        inputListener = listener
        listener.onReadyToAcceptInputFrame()
    }

    override fun setOutputListener(listener: GlShaderProgram.OutputListener) { outputListener = listener }

    override fun setErrorListener(executor: Executor, listener: GlShaderProgram.ErrorListener) {
        errorExecutor = executor
        errorListener = listener
    }

    override fun queueInputFrame(provider: GlObjectsProvider, input: GlTextureInfo, presentationTimeUs: Long) = guard {
        check(!inFlight && !pairPending && !endRequested)
        // Size changes may (re)bind GPU output. Keep the entering input's seek owner.
        val generation = seekGeneration()
        if (input.width != width || input.height != height) {
            releaseOutput()
            width = input.width
            height = input.height
            previousPts = NONE
            previousInputCaptured = false
            resetCadence()
            stageProbe.clearWindow()
            interopFailure = try {
                configureOutput(provider)
                null
            } catch (_: LinkageError) {
                "请更新签名 Vulkan 组件至 1.3.1，已保留源帧率"
            } catch (error: Exception) {
                error.message?.takeIf { it.contains("GPU") || it.contains("1080p") }
                    ?: "本机未能建立共享视频纹理，已保留源帧率"
            }
        }
        if (inputGeneration != generation) {
            // A retained shader is not guaranteed a flush before frames from the new position.
            previousTimelinePts = maxOf(previousTimelinePts, currentPts, lastPts)
            resetHistory(generation)
        }
        // A GL input already queued before the seek can follow the generation handoff.
        // More than one seek may also be coalesced by the decoder. A later backward
        // jump beyond one supported frame interval starts another distinct source run.
        val reachedRewind = previousTimelinePts != NONE && presentationTimeUs < previousTimelinePts
        if (currentPts != NONE && presentationTimeUs < currentPts &&
            (reachedRewind || currentPts - presentationTimeUs > MAX_INTERVAL_US)) {
            resetHistory(generation)
        }
        if (reachedRewind) previousTimelinePts = NONE
        if (lastPts != NONE && presentationTimeUs <= lastPts) {
            inputListener.onInputFrameProcessed(input)
            inputListener.onReadyToAcceptInputFrame()
            return@guard
        }
        val currentSpeed = playbackSpeed()
        if (currentSpeed != speed) {
            speed = currentSpeed
            slowPairs = 0
            pairBudgetNanos = 0L
            if (automatic) resetCadence()
        }
        // Account for one whole input interval, including all inserted frames. Waiting
        // for downstream release is excluded; later enhancement has its own budget.
        if (!sourceOnly && pairBudgetNanos > 0L) {
            slowPairs = if (pairWorkNanos > pairBudgetNanos) slowPairs + 1 else 0
            if (slowPairs >= 3 || pairWorkNanos > MAX_PAIR_WORK_NANOS) {
                sourceOnly = true
                detachReason = "共享纹理处理与推理超过实时预算，已恢复源帧率"
            }
        }
        sourceTexture = input
        currentPts = presentationTimeUs
        currentInputCaptured = false
        if (sourceOnly) {
            fallback(checkNotNull(detachReason))
            return@guard
        }
        interopFailure?.let { fallback(it); return@guard }
        pairWorkNanos = 0
        pairBudgetNanos = 0L
        if (previousPts == NONE || currentPts - previousPts !in 1L..MAX_INTERVAL_US) {
            resetCadence()
            if (!automatic && !stage(input)) return@guard
            originPts = currentPts
            gridIndex = 1
            commitInput()
            emit(previousPts, false)
            return@guard
        }
        val interval = currentPts - previousPts
        pairBudgetNanos = (interval * 850.0 / speed).toLong()
        observeInputInterval(interval)
        if (sourceOnly) {
            fallback(checkNotNull(detachReason))
            return@guard
        }
        if (automatic && resolvedTargetFps == null) {
            // AUTO can first interpolate on interval eight. Only its immediate predecessor
            // needs a GPU slot. Earlier full-size copies, fences and comparisons had no reader.
            if (!displayLimited && intervalCount == inputIntervals.lastIndex && !stage(input)) return@guard
            commitInput()
            emit(previousPts, false)
            return@guard
        }
        if (!stage(input)) return@guard
        if (!previousInputCaptured) {
            // The previous original was passed through during a display-limited stretch.
            // Its slot can contain unrelated pixels, including a frame from before a seek.
            originPts = currentPts
            gridIndex = 1L
            commitInput()
            emit(previousPts, false)
            return@guard
        }
        if (skipPair) {
            // Do not resubmit a held drawing at each target tick or show the new
            // shot before its actual PTS. Restart the output grid at this frame.
            originPts = currentPts
            gridIndex = 1L
            commitInput()
            emit(previousPts, false)
            return@guard
        }
        pairPending = true
        drain()
    }

    override fun releaseOutputFrame(outputTexture: GlTextureInfo) = guard {
        if (outputTexture !== outstanding) return@guard
        outstanding = null
        if (inputGeneration != seekGeneration()) pairPending = false
        drain()
    }

    override fun signalEndOfCurrentInputStream() = guard {
        if (endRequested || ended) return@guard
        endRequested = true
        drain()
    }

    override fun flush() {
        if (failed) return
        outstanding = null
        sourceTexture = null
        endRequested = false
        ended = false
        previousTimelinePts = NONE
        resetHistory(seekGeneration())
        inputListener.onFlush()
        inputListener.onReadyToAcceptInputFrame()
    }

    /** Drop frame-pair and rate history on GL. Only a native flush can reclaim a renderer-owned output. */
    private fun resetHistory(generation: Long) {
        inputGeneration = generation
        previousPts = NONE
        currentPts = NONE
        previousInputCaptured = false
        currentInputCaptured = false
        lastPts = NONE
        originPts = NONE
        gridIndex = 0L
        pairPending = false
        sampleStart = NONE
        sampleFrames = 0
        synthesized = 0
        sampledSynthesized = 0
        sampleWallTime = 0
        slowPairs = 0
        // The player owns confirmed failures for this viewing choice. A stale GL
        // decision that never reached it cannot disable the next timeline.
        sourceOnly = false
        detachReason = null
        pairWorkNanos = 0L
        pairBudgetNanos = 0L
        emptyIntervals = 0
        lastInferenceNanos = null
        stageProbe.reset()
        resetCadence()
        onReset(generation)
    }

    private fun configureOutput(provider: GlObjectsProvider) {
        val name = IntArray(1)
        GLES20.glGenTextures(1, name, 0)
        GlUtil.checkGlError()
        val texture = name[0]
        // Native config attaches an EGLImage. No separate glTexImage allocation.
        try {
            model.bind(owner, width, height, texture)
            output = provider.createBuffersForTexture(texture, width, height)
        } catch (error: Throwable) {
            try { if (texture != 0) GlUtil.deleteTexture(texture) }
            finally { model.unbind(owner) }
            throw error
        }
    }

    private fun releaseOutput() {
        val texture = output ?: return
        output = null
        try { texture.release() } finally { model.unbind(owner) }
    }

    override fun release() {
        try { releaseOutput() } finally { onRelease() }
    }

    private fun stage(input: GlTextureInfo): Boolean {
        val start = System.nanoTime()
        val comparablePair = previousInputCaptured && previousPts != NONE &&
            currentPts - previousPts in 1L..MAX_INTERVAL_US
        try {
            val skip = model.push(owner, input.texId, 1 - previousSlot)
            currentInputCaptured = true
            skipPair = comparablePair && skip
            stageProbe.capture(successful = true, comparablePair = comparablePair)
        } catch (_: Exception) {
            val glLate = stageProbe.capture(successful = false)
            fallback(if (glLate) "等待 OpenGL 输入交接超时，已恢复源帧率" else "GPU 共享纹理不可用，保留源帧率")
            return false
        } catch (_: LinkageError) {
            fallback("请更新 Vulkan 组件，保留源帧率")
            return false
        } finally {
            pairWorkNanos += System.nanoTime() - start
        }
        // Capturing on the GPU can outlive a seek, just like interpolation.
        return !retireRevokedInput()
    }

    private fun drain() {
        if (inFlight || ended || failed) return
        if (pairPending) {
            val target = resolvedTargetFps
            val pairDuration = currentPts - previousPts
            // In AUTO 2x, use the true pair midpoint. A grid derived from rounded
            // 23.976/29.97 PTS can otherwise ask RIFE to synthesize the source itself.
            val doubleRate = automatic && target != null && observedInputFps?.let {
                abs(target - 2 * it) < .001
            } == true
            val nextStamp = when {
                sourceOnly -> currentPts
                target == null || doubleRate -> if (lastPts <= previousPts) previousPts + pairDuration / 2 else currentPts
                else -> {
                    val tick = originPts + (gridIndex * (1_000_000.0 / target)).roundToLong()
                    if (abs(tick - currentPts) <= minOf(500L, pairDuration / 64L)) currentPts else tick
                }
            }
            if (nextStamp <= lastPts || nextStamp < previousPts) {
                // A timestamp discontinuity invalidates the previous pair rather than generating across it.
                originPts = currentPts
                gridIndex = 1
                commitInput()
                emit(previousPts, false)
                return
            }
            if (nextStamp > currentPts) {
                if (lastPts <= previousPts) emptyIntervals++ else emptyIntervals = 0
                if (emptyIntervals >= 3) {
                    fallback("当前实际帧间距已达到目标，继续使用源帧率")
                    return
                }
                commitInput()
            } else {
                gridIndex++
                if (nextStamp == currentPts) {
                    commitInput()
                    emit(previousPts, false)
                } else if (nextStamp == previousPts) {
                    emit(nextStamp, false)
                } else {
                    val nanos = System.nanoTime()
                    try {
                        // A half-microsecond cannot be represented in the Media3 PTS.
                        // Keep the model at the exact midpoint; fixed-rate ticks retain their own phase.
                        val fraction = if (target == null || doubleRate) 0.5f
                            else (nextStamp - previousPts).toFloat() / pairDuration
                        model.render(owner, previousSlot, fraction)
                        // A seek can revoke this pair while Vulkan is rendering. No texture was
                        // handed downstream yet, so retire the pair as on a stale output release.
                        if (inputGeneration == seekGeneration()) {
                            stageProbe.output(successful = true)
                            val elapsed = System.nanoTime() - nanos
                            lastInferenceNanos = elapsed
                            pairWorkNanos += elapsed
                            if (pairWorkNanos > MAX_PAIR_WORK_NANOS) {
                                fallback("补帧推理超过实时预算，已恢复源帧率")
                                return
                            }
                            emit(nextStamp, true)
                            return
                        }
                    } catch (_: Exception) {
                        val glLate = stageProbe.output(successful = false)
                        fallback(if (glLate) "等待 OpenGL 输出交接超时，已恢复源帧率" else "本机 Vulkan 补帧中断，已恢复源帧率")
                        return
                    } catch (_: LinkageError) {
                        fallback("Vulkan 补帧组件加载失败，已恢复源帧率")
                        return
                    }
                    pairPending = false
                    drain()
                }
                return
            }
        }
        if (endRequested) {
            // Media3 marks the stream ended once the last original PTS has reached its renderer.
            if (inputGeneration == seekGeneration() && previousPts != NONE && lastPts < previousPts)
                emit(previousPts, false)
            else {
                ended = true
                releaseSource()
                outputListener.onCurrentOutputStreamEnded()
            }
        } else {
            releaseSource()
            inputListener.onReadyToAcceptInputFrame()
        }
    }

    private fun releaseSource() {
        val texture = sourceTexture ?: return
        sourceTexture = null
        inputListener.onInputFrameProcessed(texture)
    }

    // A seek can land during a native call. The current GL input still belongs to
    // Media3: finish it through the normal drain (including EOS), without emitting it.
    private fun retireRevokedInput(): Boolean {
        if (inputGeneration == seekGeneration()) return false
        pairPending = false
        drain()
        return true
    }

    private fun fallback(reason: String) {
        if (retireRevokedInput()) return
        sourceOnly = true
        detachReason = reason
        commitInput()
        emit(previousPts, false)
    }

    private fun commitInput() {
        previousSlot = 1 - previousSlot
        previousPts = currentPts
        previousInputCaptured = currentInputCaptured
        pairPending = false
    }

    private fun emit(pts: Long, interpolated: Boolean) {
        val texture = when {
            interpolated -> checkNotNull(output)
            pts == currentPts && sourceTexture != null -> checkNotNull(sourceTexture)
            else -> {
                // EOS can arrive after the decoder has reclaimed the original.
                // Copy the retained GPU slot without reporting a generated frame.
                if (retireRevokedInput()) return
                try {
                    model.render(owner, previousSlot, 0f)
                } catch (failure: Exception) {
                    if (retireRevokedInput()) return
                    throw failure
                } catch (failure: LinkageError) {
                    if (retireRevokedInput()) return
                    throw failure
                }
                stageProbe.output(successful = true)
                checkNotNull(output)
            }
        }
        // Includes source passthrough, fallback and a retained original copied at EOS.
        if (retireRevokedInput()) return
        lastPts = pts
        outstanding = texture
        val now = System.nanoTime()
        if (sampleStart == NONE) {
            sampleStart = pts
            sampleWallTime = now
        }
        if (interpolated) {
            // A generated frame breaks the empty run even when this pair ends on a source tick.
            emptyIntervals = 0
            synthesized++
            onSynthesizedFrame(inputGeneration, pts)
        }
        sampleFrames++
        val span = pts - sampleStart
        if (detachReason != null || span >= 600_000) {
            val wall = now - sampleWallTime
            report(RifeSample(inputGeneration, synthesized, if (span > 0 && sampleFrames >= 2) (sampleFrames - 1) * 1_000_000.0 / span else null,
                if (wall > 0L) (synthesized - sampledSynthesized) * 1_000_000_000.0 / wall else null,
                lastInferenceNanos.takeIf { synthesized > sampledSynthesized }, detachReason, width, height,
                displayLimited,
                when {
                    sourceOnly || displayLimited -> observedInputFps
                    automatic -> resolvedTargetFps
                    else -> targetFps ?: observedInputFps?.times(2.0)
                }, observedInputFps,
                stageProbe.takeWindow()))
            sampleStart = pts
            sampleFrames = 1
            sampleWallTime = now
            sampledSynthesized = synthesized
        }
        outputListener.onOutputFrameAvailable(texture, pts)
    }

    private fun resetCadence() {
        intervalCount = 0
        intervalIndex = 0
        observedInputFps = null
        observedDisplayHz = null
        emptyIntervals = 0
        displayLimited = false
        resolvedTargetFps = if (automatic) null else targetFps
    }

    private fun observeInputInterval(intervalUs: Long) {
        inputIntervals[intervalIndex] = intervalUs
        intervalIndex = (intervalIndex + 1) % inputIntervals.size
        intervalCount = (intervalCount + 1).coerceAtMost(inputIntervals.size)
        if (intervalCount < inputIntervals.size || intervalIndex != 0) return
        // All eight slots are replaced before the next estimate. Sort the primitive array in place.
        inputIntervals.sort()
        val medianInterval = (inputIntervals[3] + inputIntervals[4]) / 2.0
        val sourceRate = 1_000_000.0 / medianInterval
        observedInputFps = sourceRate
        if (sourceRate > 60.5) {
            sourceOnly = true
            detachReason = "实际输入超过 60 FPS，继续使用源帧率"
            return
        }
        if (!automatic) return
        val displayHz = displayRefreshRate()?.takeIf { it.isFinite() && it in 20.0..480.0 }
            ?: checkNotNull(targetFps)
        val displayChanged = observedDisplayHz != displayHz
        observedDisplayHz = displayHz
        val nextTarget = animeAutomaticCadence(sourceRate, speed, displayHz,
            maximumTimelineFps = minOf(sourceRate * 2.0, 120.0))
        // A display or speed limit is not a model failure. Keep sampling
        // source PTS without copying frames to the interpolation buffers.
        displayLimited = nextTarget == null
        if (nextTarget == null) {
            resolvedTargetFps = null
            emptyIntervals = 0
            return
        }
        val previousTarget = resolvedTargetFps
        if (previousTarget == null || (displayChanged && previousTarget != nextTarget) ||
            abs(nextTarget - previousTarget) / previousTarget > 0.1) {
            resolvedTargetFps = nextTarget
            emptyIntervals = 0
            // Re-anchor only at an input boundary; never generate behind the last output.
            originPts = previousPts
            gridIndex = 1L
        }
    }

    private inline fun guard(action: () -> Unit) {
        if (failed) return
        try { action() }
        catch (failure: Exception) {
            failed = true
            errorExecutor.execute { errorListener.onError(VideoFrameProcessingException.from(failure)) }
        } catch (failure: OutOfMemoryError) {
            failed = true
            errorExecutor.execute { errorListener.onError(VideoFrameProcessingException("实时补帧内存不足", failure)) }
        }
    }

    data class RifeSample(val generation: Long, val synthesized: Long, val graphFps: Double?, val generationFps: Double?,
        val inferenceNanos: Long?, val failure: String?, val inputWidth: Int, val inputHeight: Int,
        val displayLimited: Boolean, val targetFps: Double?, val inputFps: Double?, val stageTimings: AnimeRealtimeStageTimings?)

    companion object {
        private const val MAX_INTERVAL_US = 150_000L
        private const val MAX_PAIR_WORK_NANOS = 200_000_000L
        private const val NONE = Long.MIN_VALUE
    }
}
