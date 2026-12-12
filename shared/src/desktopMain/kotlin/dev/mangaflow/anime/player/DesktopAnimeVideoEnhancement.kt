package dev.mangaflow.anime.player

import dev.mangaflow.enhancement.engine.DesktopArtCnn
import dev.mangaflow.enhancement.engine.EngineModel
import dev.mangaflow.enhancement.engine.EnhancementEngineIds
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.formatDecimal
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import org.openani.mediamp.mpv.MPVHandle
import java.io.File

/** Owns only this player's shader list. Revisions and publication stay on Main. */
internal class DesktopAnimeVideoEnhancement(
    private val context: PlatformContext,
    private val scope: CoroutineScope,
    private val renderingActive: StateFlow<Boolean>,
    private val playbackState: StateFlow<AnimePlayerState>,
    private val isCurrentSession: (MPVHandle, Long, AnimeVideoEnhancementMode) -> Boolean,
    private val update: (Long, AnimeVideoEnhancementState) -> Unit,
) {
    private data class Selection(
        val owner: ShaderOwner?, val generation: Long, val mode: AnimeVideoEnhancementMode,
        val mediaReady: Boolean, val scale: Int, val enhanceAtNativeSize: Boolean,
        val model: EngineModel?, val allowShaders: Boolean, val allowLightFallback: Boolean,
    )

    private data class ShaderProfile(
        val mode: AnimeVideoEnhancementMode,
        val scale: Int,
        val model: EngineModel?,
        val enhanceAtNativeSize: Boolean,
    ) {
        val cascade = model?.engineId == EnhancementEngineIds.DESKTOP_ANIME4K_CASCADE
        val anime4kSize = when {
            model != null && Anime4KOptionalModels.supports(model.engineId) ->
                model.title.substringAfter(' ').substringBefore('/')
            mode == AnimeVideoEnhancementMode.FAST -> "S"
            mode == AnimeVideoEnhancementMode.QUALITY -> "M"
            else -> null
        }
        val modelName = model?.title ?: anime4kSize?.let { "Anime4K $it/$it" }
        val label = listOfNotNull(modelName, "${scale}×").joinToString(" ")

        fun lowerCost(allowLightFallback: Boolean): ShaderProfile? = when {
            model?.id == DesktopArtCnn.detail.id -> copy(model = DesktopArtCnn.light)
            model?.id == DesktopArtCnn.light.id ->
                ShaderProfile(AnimeVideoEnhancementMode.FAST, 2, null, enhanceAtNativeSize = true)
            cascade -> ShaderProfile(AnimeVideoEnhancementMode.QUALITY, 2, null, enhanceAtNativeSize = true)
            !enhanceAtNativeSize || scale != 2 || anime4kSize == null -> null
            allowLightFallback && mode == AnimeVideoEnhancementMode.QUALITY && model == null ->
                copy(mode = AnimeVideoEnhancementMode.FAST)
            else -> copy(scale = 1, enhanceAtNativeSize = false)
        }
    }

    /** One lock for each actual mpv handle, retained across toggles on that handle. */
    private class ShaderOwner(val handle: MPVHandle) {
        @Volatile var ticket: Any? = null
        private var ownsList = false

        fun replace(current: Any, argument: String, expected: String): Boolean = synchronized(this) {
            if (current !== ticket) return@synchronized false
            // One native publication, not a transient empty graph or an incomplete preset.
            // Keep ownership even if the mutation succeeds but its readback fails.
            ownsList = true
            check(handle.command("raw", "no-osd", "change-list", "glsl-shaders", "set", argument)) {
                "The renderer did not accept the enhancement shader list"
            }
            if (current !== ticket) return@synchronized false
            check(handle.getPropertyString("glsl-shaders") == expected) {
                "The renderer did not confirm the complete shader list"
            }
            true
        }

        /** Without a ticket, this is the same-handle boundary before a different native consumer. */
        fun clear(current: Any? = null): Boolean = synchronized(this) {
            if (current != null && current !== ticket) return@synchronized false
            if (!ownsList) return@synchronized true
            val cleared = try {
                if (handle.command("raw", "no-osd", "change-list", "glsl-shaders", "clr", "") &&
                    handle.getPropertyString("glsl-shaders") == "") true
                else handle.setPropertyString("glsl-shaders", "") && handle.getPropertyString("glsl-shaders") == ""
            } catch (_: Exception) { false }
            if (cleared) ownsList = false
            cleared
        }
    }

    private var selection: Selection? = null
    private var monitoring: Job? = null
    private var cleanupConfirmed = true

    fun configure(handle: MPVHandle?, generation: Long, mode: AnimeVideoEnhancementMode, mediaReady: Boolean,
        scale: Int, enhanceAtNativeSize: Boolean, model: EngineModel?, allowShaders: Boolean,
        allowLightFallback: Boolean): Boolean {
        val previous = selection
        val oldOwner = previous?.owner
        val owner = handle?.let { if (oldOwner != null && oldOwner.handle === it) oldOwner else ShaderOwner(it) }
        val next = Selection(owner, generation, mode, mediaReady, scale, enhanceAtNativeSize, model, allowShaders,
            allowLightFallback)
        if (next == previous) return cleanupConfirmed

        oldOwner?.ticket = null
        monitoring?.cancel()
        monitoring = null
        selection = next
        val wantsShaders = mediaReady && allowShaders && mode != AnimeVideoEnhancementMode.OFF
        val sameHandleBoundary = owner != null && owner === oldOwner &&
            (!wantsShaders || previous?.generation != generation || !cleanupConfirmed)
        // A native graph handoff or a new media open must not overtake a queued
        // shader command. The ordinary eligible GLSL -> GLSL switch skips this fence.
        cleanupConfirmed = !sameHandleBoundary || checkNotNull(owner).clear()
        if (!cleanupConfirmed) {
            update(generation, state(mode, AnimeVideoEnhancementPhase.FAILED,
                "无法确认增强已关闭，请重新打开视频"))
            return false
        }
        if (mode == AnimeVideoEnhancementMode.OFF) {
            update(generation, state(mode, AnimeVideoEnhancementPhase.OFF))
            return true
        }
        val ticket = if (owner != null && wantsShaders) Any() else null
        owner?.ticket = ticket
        update(generation, state(mode, AnimeVideoEnhancementPhase.WAITING, "等待视频画面"))
        if (owner == null || ticket == null || owner.ticket !== ticket) return true

        monitoring = scope.launch(Dispatchers.Main.immediate) {
            fun current() = owner.ticket === ticket && isCurrentSession(owner.handle, generation, mode)
            suspend fun clearCurrent(): Boolean = withContext(Dispatchers.IO) { owner.clear(ticket) }
            suspend fun prepare(profile: ShaderProfile) = withContext(Dispatchers.IO) {
                DesktopAnime4KShaderStore.prepare(context, profile.mode, profile.scale, profile.model,
                    profile.enhanceAtNativeSize).also { check(it.isNotEmpty()) { "No enhancement shader was prepared" } }
            }
            try {
                var profile = ShaderProfile(mode, scale, model, enhanceAtNativeSize)
                var paths = prepare(profile)
                // mpv's OPT_PATHLIST parser only unescapes the native separator.
                // Preserve Windows drive colons and path backslashes; the getter prints unescaped paths.
                val separator = File.pathSeparator
                var expectedList = paths.joinToString(separator)
                var configured = false
                var configuredAt = 0L
                var timeline = playbackState.value.timelineGeneration
                var speed = playbackState.value.speed
                var postInterpolation = false
                var lastSampleTime: Double? = null
                var budgetOverruns = 0
                var fallbackReason: String? = null
                while (current()) {
                    // Property reads synchronize with mpv's engine and may wait behind GPU work.
                    val observed = withContext(Dispatchers.IO) {
                        val playing = playbackState.value
                        readObservation(owner.handle, profile.anime4kSize, profile.model, inspectGraph = configured,
                            inspectPasses = renderingActive.value && playing.isPlaying && !playing.playbackSuppressed)
                    }
                    if (!current()) return@launch
                    val playback = playbackState.value
                    val interpolatedFps = playback.realtimeMotion?.takeIf {
                        it.phase == AnimeVideoEnhancementPhase.ACTIVE
                    }?.graphFps?.takeIf { it.isFinite() && it > 0.0 }
                    val timelineChanged = timeline != playback.timelineGeneration ||
                        playback.speed != speed || postInterpolation != (interpolatedFps != null)
                    val flowing = renderingActive.value && playback.isPlaying && !playback.playbackSuppressed
                    if (timelineChanged || !flowing) {
                        timeline = playback.timelineGeneration
                        speed = playback.speed
                        postInterpolation = interpolatedFps != null
                        configuredAt = monotonicTimeMillis()
                        lastSampleTime = null
                        budgetOverruns = 0
                    }
                    val width = observed.width
                    val height = observed.height
                    val gamma = observed.gamma
                    val output = observed.output
                    val unavailable = when {
                        width == null || height == null -> AnimeVideoEnhancementPhase.WAITING to "等待视频画面"
                        gamma in HDR_TRANSFERS -> AnimeVideoEnhancementPhase.UNAVAILABLE to
                            "HDR 视频使用原始画质，保留原生色彩处理"
                        gamma.isNullOrBlank() || gamma == "auto" || gamma == "unknown" ->
                            AnimeVideoEnhancementPhase.UNAVAILABLE to "当前视频色彩信息尚未明确，保持原始画质"
                        gamma !in SDR_TRANSFERS -> AnimeVideoEnhancementPhase.UNAVAILABLE to
                            "当前色彩格式暂不启用增强，保持原始画质"
                        output.isNullOrBlank() -> AnimeVideoEnhancementPhase.WAITING to "等待视频渲染表面"
                        output != "libmpv" -> AnimeVideoEnhancementPhase.UNAVAILABLE to
                            "当前渲染内核不支持这组增强配置，保持原始画质"
                        profile.cascade && !DesktopAnime4KShaderStore.cascadeSupportsSource(width, height) ->
                            AnimeVideoEnhancementPhase.UNAVAILABLE to "双阶段 4× 支持 720p 及以下的 SDR 片源，当前播放原画"
                        else -> null
                    }
                    if (unavailable != null) {
                        val cleared = clearCurrent()
                        if (!current()) return@launch
                        check(cleared) { "Cannot clear the current shader list" }
                        configured = false
                        lastSampleTime = null
                        budgetOverruns = 0
                        update(generation, state(mode, unavailable.first, unavailable.second, width, height))
                    } else {
                        // The pre-swap observation can belong to the previous graph.
                        val sample = observed.shaderPasses.takeIf { configured && !timelineChanged && flowing }
                        if (!configured) {
                            val argument = paths.joinToString(separator) { it.replace(separator, "\\$separator") }
                            val replaced = withContext(Dispatchers.IO) { owner.replace(ticket, argument, expectedList) }
                            if (!replaced || !current()) return@launch
                            configured = true
                            configuredAt = monotonicTimeMillis()
                        } else {
                            check(observed.shaderList == expectedList) {
                                "The renderer did not confirm the complete shader list"
                            }
                        }
                        // Decode drops can originate upstream of the shader. Use a fresh VO
                        // window collected entirely after the current graph has settled.
                        val now = monotonicTimeMillis()
                        val settledAt = configuredAt + SHADER_SETTLE_MS
                        val frames = playback.frameMetrics
                        val sampledAt = playback.nativeVideoStatistics?.sampledAtMillis
                        val drops = frames?.recentOutputDroppedFrames
                        val outputOverBudget = flowing &&
                            frames != null && sampledAt != null && drops != null &&
                            frames.windowDurationMs >= 3_000L && now - sampledAt in 0L..1_800L &&
                            sampledAt - settledAt >= frames.windowDurationMs && run {
                                val motionTarget = playback.realtimeMotion?.targetFps
                                    ?.takeIf { interpolatedFps != null }?.times(speed)
                                val output = frames.outputFps
                                val combinationOverBudget = motionTarget != null && output != null &&
                                    output < motionTarget * 0.98 &&
                                    drops > motionTarget * frames.windowDurationMs / 1_000.0 * 0.01
                                combinationOverBudget || (profile.enhanceAtNativeSize || profile.cascade) &&
                                    drops * 1_000L >= frames.windowDurationMs * 4L
                            }
                        val frameTime = observed.videoPts
                        val sourceFps = observed.sourceFps
                        val shaderNanos = sample?.nanos
                        // libmpv runs these GLSL passes *after* the video filter. A 24 Hz
                        // source filtered at 60 Hz no longer has 41 ms for each shader.
                        // Use observed graph output, never the requested synthesis rate.
                        val shaderFps = interpolatedFps ?: sourceFps
                        val frameBudgetNanos = shaderFps?.let { 1_000_000_000.0 / (it * speed) * .85 }
                        if (shaderNanos == null) budgetOverruns = 0
                        else if (now >= settledAt && frameTime != null && frameTime != lastSampleTime &&
                            frameBudgetNanos != null) {
                            lastSampleTime = frameTime
                            budgetOverruns = if (shaderNanos > frameBudgetNanos) budgetOverruns + 1 else 0
                        }
                        val overBudget = when {
                            outputOverBudget -> "播放持续丢帧"
                            budgetOverruns >= 3 && shaderNanos != null && frameBudgetNanos != null ->
                                "GPU 单帧 ${formatDecimal(shaderNanos / 1_000_000.0, 1)} ms，预算 ${formatDecimal(frameBudgetNanos / 1_000_000.0, 1)} ms"
                            else -> null
                        }
                        if (overBudget != null) {
                            val fallback = profile.lowerCost(allowLightFallback)
                            if (fallback != null) {
                                paths = prepare(fallback)
                                if (!current()) return@launch
                                profile = fallback
                                expectedList = paths.joinToString(separator)
                                configured = false
                                lastSampleTime = null
                                budgetOverruns = 0
                                fallbackReason = overBudget
                                update(generation, state(mode, AnimeVideoEnhancementPhase.WAITING,
                                    "$overBudget，正在切换至 ${profile.label}", width, height))
                                continue
                            }
                            val cleared = clearCurrent()
                            if (!current()) return@launch
                            check(cleared) { "无法关闭已超出预算的模型" }
                            update(generation, state(mode, AnimeVideoEnhancementPhase.UNAVAILABLE,
                                "$overBudget，已恢复原始画质", width, height))
                            return@launch
                        }
                        if (sample == null) {
                            val detail = if (fallbackReason != null)
                                "$fallbackReason，已切换至 ${profile.label}。内核未报告着色器执行记录。"
                            else "${profile.label} 着色器已挂载。内核未报告着色器执行记录。"
                            update(generation, state(mode, AnimeVideoEnhancementPhase.CONFIGURED,
                                detail, width, height)
                                .copy(modelName = profile.modelName))
                        } else {
                            val confirmedScale = minOf(profile.scale, sample.scale)
                            val effect = when {
                                confirmedScale == 4 -> "${profile.modelName} 4× 放大 · M 与 S 均已执行"
                                confirmedScale == 2 && profile.cascade -> "${profile.modelName} 2× 放大 · 已确认一段"
                                confirmedScale == 2 -> "${profile.modelName} 2× 放大"
                                profile.scale == 1 -> "${profile.modelName} 1× 修复"
                                else -> "${profile.modelName} 1× 修复 · 当前帧未观测到 2× 放大"
                            }
                            val detail = shaderNanos?.let { "$effect · ${(it / 10_000L) / 100.0} ms" } ?: effect
                            update(generation, state(mode, AnimeVideoEnhancementPhase.ACTIVE,
                                fallbackReason?.let { "$it，已降档 · $detail" } ?: detail, width, height)
                                .copy(modelName = profile.modelName, shaderScale = confirmedScale))
                        }
                    }
                    // Keep HDR / video-track changes gated without replacing the
                    // event listener owned by Mediamp's playback state machine.
                    delay(500L)
                    if (!renderingActive.value) {
                        renderingActive.first { it }
                        configuredAt = monotonicTimeMillis()
                        lastSampleTime = null
                        budgetOverruns = 0
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                if (current()) {
                    val restored = clearCurrent()
                    if (!current()) return@launch
                    update(generation, state(mode, AnimeVideoEnhancementPhase.FAILED,
                        if (restored) "画质模型暂不可用，已恢复原始画质"
                        else "无法确认增强已关闭，请重新打开视频"))
                }
            }
        }
        return true
    }

    fun release() {
        // This exact backend is about to close. Don't enqueue a second native mutation.
        // MediaMP's registry keeps an already entered JNI call safe across that close;
        // queued work loses its ticket, which cannot apply to a new handle.
        selection?.owner?.ticket = null
        selection = null
        monitoring?.cancel()
        monitoring = null
        cleanupConfirmed = true
    }

    private fun positiveDimension(handle: MPVHandle, property: String): Int? =
        handle.getPropertyLongOrNull(property)?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()

    private data class ShaderPasses(val nanos: Long?, val scale: Int)

    private data class Observation(
        val width: Int?, val height: Int?, val gamma: String?, val output: String?,
        val shaderList: String?, val shaderPasses: ShaderPasses?, val videoPts: Double?, val sourceFps: Double?,
    )

    private fun readObservation(handle: MPVHandle, anime4kSize: String?, model: EngineModel?,
        inspectGraph: Boolean, inspectPasses: Boolean): Observation {
        val width = positiveDimension(handle, "video-params/w")
        val height = positiveDimension(handle, "video-params/h")
        val gamma = handle.getPropertyString("video-params/gamma")?.lowercase()
        val output = handle.getPropertyString("current-vo")
        val shaderList = if (inspectGraph) handle.getPropertyString("glsl-shaders") else null
        val passes = if (inspectPasses && width != null && height != null &&
            gamma in SDR_TRANSFERS && output == "libmpv" && !shaderList.isNullOrBlank()) {
            val fresh = readFreshPasses(handle)
            when {
                model?.engineId == EnhancementEngineIds.DESKTOP_ANIME4K_CASCADE -> readCascadePasses(fresh)
                anime4kSize != null -> readAnime4KPasses(fresh, anime4kSize)
                else -> model?.let { readArtCnnPasses(fresh, it.title) }
            }
        } else null
        return Observation(width, height, gamma, output, shaderList, passes,
            if (passes != null) handle.getPropertyDoubleOrNull("time-pos")?.takeIf(Double::isFinite) else null,
            if (passes != null) handle.getPropertyDoubleOrNull("container-fps")?.takeIf { it.isFinite() && it > 0 } else null)
    }

    private data class RenderPass(val description: String, val nanos: Long?)

    /** Mediamp reads raw string properties. mpv serializes this node as JSON and rejects scalar subkeys. */
    private fun readFreshPasses(handle: MPVHandle): List<RenderPass> {
        val payload = handle.getPropertyString("vo-passes") ?: return emptyList()
        // Skip redraws and per-pass sample histories without allocating a JSON tree.
        return runCatching {
            JsonReader(payload.reader()).use { input ->
                input.strictness = Strictness.STRICT
                val passes = mutableListOf<RenderPass>()
                input.beginObject()
                while (input.hasNext()) {
                    if (input.nextName() != "fresh") {
                        input.skipValue()
                        continue
                    }
                    passes.clear()
                    input.beginArray()
                    while (input.hasNext()) {
                        if (input.peek() != JsonToken.BEGIN_OBJECT) {
                            input.skipValue()
                            continue
                        }
                        input.beginObject()
                        var description: String? = null
                        var nanos: Long? = null
                        while (input.hasNext()) {
                            when (input.nextName()) {
                                "desc" -> description = when (input.peek()) {
                                    JsonToken.STRING, JsonToken.NUMBER -> input.nextString()
                                    else -> { input.skipValue(); null }
                                }
                                "last" -> nanos = when (input.peek()) {
                                    JsonToken.NUMBER, JsonToken.STRING -> input.nextString().toLongOrNull()
                                    else -> { input.skipValue(); null }
                                }
                                else -> input.skipValue()
                            }
                        }
                        input.endObject()
                        description?.let { passes.add(RenderPass(it, nanos?.takeIf { n -> n in 1..1_000_000_000 })) }
                    }
                    input.endArray()
                }
                input.endObject()
                check(input.peek() == JsonToken.END_DOCUMENT)
                passes
            }
        }.getOrElse { emptyList() }
    }

    private fun readArtCnnPasses(passes: List<RenderPass>, name: String): ShaderPasses? {
        val timings = linkedMapOf<String, Long?>()
        for ((desc, nanos) in passes) {
            val start = desc.indexOf("$name (")
            if (start < 0) continue
            val pass = desc.substring(start + name.length + 2).substringBefore(')')
            timings[pass] = nanos
        }
        if (timings.size != 8 || "Depth-To-Space" !in timings) return null
        return ShaderPasses(timings.values.sumWhenTimed(), scale = 2)
    }

    private fun readCascadePasses(passes: List<RenderPass>): ShaderPasses? {
        val medium = DesktopAnime4KShaderStore.CASCADE_MEDIUM_PASS
        val small = DesktopAnime4KShaderStore.CASCADE_SMALL_PASS
        val cascadePasses = passes.filter { medium in it.description || small in it.description }
        val stages = cascadePasses.filter { it.description.contains("Depth-to-Space", ignoreCase = true) }
        val mediumExecuted = stages.any { "$medium Anime4K-v3.2-Upscale-CNN-x2-(M)-Depth-to-Space" in it.description }
        val smallExecuted = stages.any { "$small Anime4K-v3.2-Upscale-CNN-x2-(S)-Depth-to-Space" in it.description }
        val scale = when {
            mediumExecuted && smallExecuted -> 4
            mediumExecuted || smallExecuted -> 2
            else -> return null
        }
        return ShaderPasses(cascadePasses.map { it.nanos }.sumWhenTimed(), scale)
    }

    private fun readAnime4KPasses(passes: List<RenderPass>, size: String): ShaderPasses? {
        val modelPasses = passes.filter {
            "Anime4K" in it.description && "($size)" in it.description &&
                ("Restore-CNN" in it.description || "Upscale-CNN" in it.description)
        }
        val restores = modelPasses.any { "Restore-CNN" in it.description }
        val upscales = modelPasses.any {
            "Upscale-CNN" in it.description && it.description.contains("Depth-to-Space", ignoreCase = true)
        }
        return if (restores || upscales) ShaderPasses(modelPasses.map { it.nanos }.sumWhenTimed(),
            scale = if (upscales) 2 else 1) else null
    }

    private fun Collection<Long?>.sumWhenTimed(): Long? {
        var total = 0L
        for (nanos in this) total += nanos ?: return null
        return total
    }

    private fun state(
        mode: AnimeVideoEnhancementMode,
        phase: AnimeVideoEnhancementPhase,
        detail: String? = null,
        width: Int? = null,
        height: Int? = null,
    ) = AnimeVideoEnhancementState(mode, phase, detail, width, height)

    private companion object {
        const val SHADER_SETTLE_MS = 1_500L
        val HDR_TRANSFERS = setOf("pq", "hlg", "smpte2084", "arib-std-b67")
        val SDR_TRANSFERS = setOf("bt.1886", "srgb", "gamma1.8", "gamma2.0", "gamma2.2",
            "gamma2.4", "gamma2.6", "gamma2.8", "prophoto")
    }
}
