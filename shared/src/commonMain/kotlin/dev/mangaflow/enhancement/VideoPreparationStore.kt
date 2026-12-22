package dev.mangaflow.enhancement

import dev.mangaflow.anime.downloads.AnimeDownloadEnhancementOutcome
import dev.mangaflow.anime.downloads.AnimeDownloadEntry
import dev.mangaflow.anime.downloads.AnimeDownloadPostAction
import dev.mangaflow.anime.downloads.AnimeDownloadStore
import dev.mangaflow.anime.downloads.AnimeDownloadStatus
import dev.mangaflow.anime.downloads.AnimeDownloadedPlayback
import dev.mangaflow.anime.downloads.ExplicitDownloadPreparationSuperseded
import dev.mangaflow.anime.downloads.LegacyAutomaticPreparationSuperseded
import dev.mangaflow.anime.downloads.readAnimeManifest
import dev.mangaflow.anime.player.AnimeLocalMedia
import dev.mangaflow.anime.player.AnimeLocalMediaLease
import dev.mangaflow.anime.player.AnimeLocalResource
import dev.mangaflow.enhancement.engine.*
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.*
import dev.mangaflow.platform.storage.*
import dev.mangaflow.storage.AuxiliaryCacheEntry
import dev.mangaflow.storage.AuxiliaryCacheRemovalException
import dev.mangaflow.storage.AuxiliaryDiskCacheOwner
import dev.mangaflow.storage.StorageCacheStore
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class VideoDownloadHandoff internal constructor(val receipt: String, val completedGeneration: String)

private class IncompatibleDownloadHandoff(message: String) : IllegalStateException(message)

data class VideoEnhancementVersion(
    val id: String,
    val downloadId: String,
    val sourceIdentity: String,
    val sourceDigest: String,
    val sourceStamp: String,
    val modelId: String?,
    val modelDigest: String,
    val engineVersion: String,
    val tier: QualityTier,
    val scale: Int,
    val frameMode: FrameMode,
    val frameQuality: FrameQuality,
    val customFps: Int,
    val detectScenes: Boolean,
    val phase: EnhancementTaskPhase,
    val generation: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Double? = null,
    val durationMillis: Long? = null,
    val bytes: Long = 0,
    val outputDigest: String? = null,
    val outputModifiedAt: Long = 0L,
    val progress: EngineProgress? = null,
    val reason: String? = null,
    val container: EngineVideoContainer = EngineVideoContainer.MATROSKA,
    val interpolatedFrames: Int? = null,
    val downloadHandoff: VideoDownloadHandoff? = null,
    internal val registeringHandoff: Boolean = false,
) {
    val label: String get() = listOfNotNull(width?.let { w -> height?.let { "$w × $it" } },
        fps?.let { "${(it * 100).toInt() / 100.0} FPS" }, interpolatedFrames?.let { "推理 $it 帧" })
        .joinToString(" · ").ifEmpty { "${scale}× · ${frameMode.label}" }
    internal val canCancel: Boolean get() = when (phase) {
        EnhancementTaskPhase.QUEUED, EnhancementTaskPhase.WAITING,
        EnhancementTaskPhase.RUNNING, EnhancementTaskPhase.PAUSED -> true
        else -> false
    }

    /** A derivative with an exact owner must not appear below a replacement original. */
    internal fun belongsToOriginal(entry: AnimeDownloadEntry): Boolean = downloadId == entry.id &&
        (downloadHandoff?.let { handoff -> entry.status == AnimeDownloadStatus.COMPLETED &&
            entry.completedGeneration == handoff.completedGeneration &&
            (entry.postAction as? AnimeDownloadPostAction.Enhance)?.receipt == handoff.receipt } ?: true)

    fun policy() = EnhancementPolicy(tier = tier, scale = scale, modelId = modelId, frameMode = frameMode,
        frameQuality = frameQuality, customFps = customFps, detectScenes = detectScenes,
        preparation = setOf(PreparationMode.COMPLETE))
}
data class VideoPreparationState(val entries: List<VideoEnhancementVersion> = emptyList(), val loading: Boolean = true,
    val notice: String? = null)

/** Validated offline originals stay leased; every enhanced version has a separate atomic manifest and file. */
class VideoPreparationStore(
    context: PlatformContext,
    private val downloads: AnimeDownloadStore,
    private val center: EnhancementCenter,
) : AuxiliaryDiskCacheOwner {
    private val app = applicationContext(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val root = StorageFile(cacheDirectory(app), "enhanced-video-v1")
    private val lock = StorageLock()
    private val records = linkedMapOf<String, VideoEnhancementVersion>()
    private val readers = mutableMapOf<String, Int>()
    private class HandoffRegistration(val generation: Long) { val cancelled = atomic(false) }
    private val activeJobs = mutableSetOf<String>()
    private val registeringHandoffs = mutableMapOf<String, HandoffRegistration>()
    private val pendingHandoffs = mutableSetOf<Pair<String, VideoDownloadHandoff>>()
    private val verifiedOutputs = mutableMapOf<String, String>()
    private val ready = CompletableDeferred<Unit>()
    private val mutableState = MutableStateFlow(VideoPreparationState())
    private val storage = StorageCacheStore.get(app)
    val state: StateFlow<VideoPreparationState> = mutableState.asStateFlow()
    override val ownerId = "enhanced-video-v1"

    init {
        storage.registerAuxiliaryOwner(this)
        scope.launch {
            try {
                root.listFiles().orEmpty().filter { it.isDirectory && it.name.matches(DIGEST) }.forEach { folder ->
                    runCatching {
                        val file = StorageFile(folder, "manifest.json")
                        val old = decode(readAnimeManifest(file, 32_768L, "downloadHandoff", 512L) { file.readText() })
                        require(old.id == folder.name)
                        val output = output(old)
                        val valid = old.phase == EnhancementTaskPhase.COMPLETED && output.isFile && output.length() == old.bytes
                        val explicitlyCancelled = old.downloadHandoff != null && old.phase == EnhancementTaskPhase.CANCELLED
                        val row = if (valid || explicitlyCancelled) old else old.copy(phase = EnhancementTaskPhase.PAUSED,
                            reason = if (old.container == EngineVideoContainer.MATROSKA) "上次处理已中断，点击继续可复用通过校验的片段"
                                else "上次处理已中断，继续时将从原视频重新处理")
                        synchronized(lock) { records[row.id] = row }
                    }.onFailure { synchronized(lock) { publish("部分增强记录无法读取；原视频与已有文件已保留") } }
                }
                // Reconcile a saved version before cache operations can remove the evidence.
                val recovered = synchronized(lock) { records.values.filter { it.downloadHandoff != null } }
                for (row in recovered) {
                    val handoff = checkNotNull(row.downloadHandoff)
                    try {
                        downloads.recordEnhancementOutcome(row.downloadId, handoff.receipt, handoff.completedGeneration,
                            AnimeDownloadEnhancementOutcome.Accepted(row.id))
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { synchronized(lock) { publish("部分增强交接尚未确认，原视频仍可播放") } }
                }
            } finally { synchronized(lock) { publish() }; ready.complete(Unit) }
            // Verification is deliberately off the opening path. Raw playback never waits for a multi-GB hash.
            val verify = synchronized(lock) { records.values.filter { it.phase == EnhancementTaskPhase.COMPLETED } }
            verify.forEach { row ->
                val file = output(row)
                val held = synchronized(lock) {
                    if (file.isFile && file.length() == row.bytes) {
                        readers[row.id] = (readers[row.id] ?: 0) + 1; true
                    } else false
                }
                if (held) try {
                    if (sha256File(file.path) == row.outputDigest) synchronized(lock) {
                        if (records[row.id]?.copy(downloadHandoff = row.downloadHandoff) == row)
                            verifiedOutputs[row.id] = outputStamp(file, row.outputDigest.orEmpty())
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* The original remains immediately usable. */ }
                finally { synchronized(lock) { release(row.id) } }
            }
        }
        scope.launch {
            ready.await()
            center.scheduler.state.collect { jobs -> synchronized(lock) {
                var changed = false
                jobs.filter { it.id.startsWith(PREFIX) }.forEach { task ->
                    val id = task.id.removePrefix(PREFIX)
                    val old = records[id] ?: return@forEach
                    if (old.generation != task.generation || old.phase == EnhancementTaskPhase.COMPLETED) return@forEach
                    val next = old.copy(phase = task.phase, progress = task.progress, reason = task.reason,
                        updatedAt = wallTimeMillis())
                    records[id] = next; changed = true
                    if (old.phase != next.phase) runCatching { save(next) }
                        .onFailure { publish("增强任务状态未能保存，原视频保留") }
                }
                if (changed) publish()
            } }
        }
        scope.launch {
            ready.await()
            var initial = true
            var complete = emptySet<String>()
            downloads.state.filter { !it.loading }.collect { snapshot ->
                val finished = snapshot.entries.filter { it.status == AnimeDownloadStatus.COMPLETED }
                val now = finished.mapTo(linkedSetOf()) { it.id }
                if (!initial && center.settings.policy(EnhancementContent.ANIME).enhanceAfterDownload) {
                    finished.forEach { row ->
                        if (row.id !in complete && row.postAction == null) enqueue(row.id, automatic = true)
                    }
                }
                initial = false; complete = now
                // An explicitly pending receipt, unlike the legacy preference, survives process restarts.
                for (request in downloads.pendingEnhancements()) {
                    val handoff = VideoDownloadHandoff(request.receipt, request.completedGeneration)
                    val key = request.downloadId to handoff
                    if (synchronized(lock) { pendingHandoffs.add(key) }) {
                        enqueuePreparation(request.downloadId, request.recipe.offlinePolicy(), automatic = true, handoff = handoff)
                            .invokeOnCompletion { synchronized(lock) { pendingHandoffs.remove(key) } }
                    }
                }
            }
        }
    }

    /** A user-selected target remains unchanged when the device or engine cannot run it. */
    fun enqueue(downloadId: String, policy: EnhancementPolicy = center.settings.policy(EnhancementContent.ANIME),
        automatic: Boolean = false): Job = enqueuePreparation(downloadId, policy, automatic)

    private fun enqueuePreparation(downloadId: String, policy: EnhancementPolicy, automatic: Boolean,
        handoff: VideoDownloadHandoff? = null, resume: VideoEnhancementVersion? = null): Job = scope.launch {
        ready.await()
        suspend fun acknowledge(versionId: String) {
            if (handoff != null && !downloads.recordEnhancementOutcome(downloadId, handoff.receipt,
                    handoff.completedGeneration, AnimeDownloadEnhancementOutcome.Accepted(versionId)))
                throw ExplicitDownloadPreparationSuperseded()
        }
        try {
            if (handoff != null && resume == null) {
                val accepted = synchronized(lock) { records.values.firstOrNull {
                    it.downloadId == downloadId && it.downloadHandoff == handoff
                } }
                if (accepted != null) {
                    acknowledge(accepted.id)
                    return@launch
                }
            }
            val explicitOriginal = handoff?.let {
                downloads.playbackForExplicitPreparation(downloadId, it.receipt, it.completedGeneration).playback
            }
            policy.checked()
            require(policy.tier != QualityTier.ORIGINAL || policy.frameMode != FrameMode.ORIGINAL) { "请选择画质增强或运动补帧" }
            require(policy.frameMode != FrameMode.AUTO) {
                "尚未取得当前播放显示器的实际刷新率；请明确选择 2×、60 FPS、120 FPS 或自定义目标"
            }
            val inventory = center.engine.inspect()
            val engines = inventory.engines.filter { it.videoOutput != null }
            val models = inventory.models.filter { model -> EngineContent.VIDEO in model.contents && engines.any { it.id == model.engineId } }
            val preset = policy.animePresetModels[policy.tier]
            val presetModel = models.firstOrNull { it.id == preset && it.nativeScale == policy.scale }
            if (handoff != null && policy.tier != QualityTier.ORIGINAL && policy.modelId == null &&
                preset != null && presetModel == null)
                throw IncompatibleDownloadHandoff("所选档位的指定模型不可用，原视频仍可播放")
            val model = when {
                policy.tier == QualityTier.ORIGINAL -> null
                policy.modelId != null -> models.firstOrNull { it.id == policy.modelId }
                presetModel != null -> presetModel
                policy.tier in setOf(QualityTier.AUTO, QualityTier.BALANCED) -> models.firstOrNull { candidate ->
                    candidate.nativeScale == policy.scale && engines.any { engine -> engine.id == candidate.engineId &&
                        engine.readiness in setOf(EngineReadiness.BUILT_IN, EngineReadiness.READY_FOR_TRIAL) }
                }
                else -> null
            }
            require(policy.tier == QualityTier.ORIGINAL || model != null) { "请在画质与性能中选择已安装的离线视频模型" }
            val descriptor = if (model == null) engines.firstOrNull() else engines.firstOrNull { it.id == model.engineId }
            require(descriptor != null && descriptor.readiness in setOf(EngineReadiness.BUILT_IN, EngineReadiness.READY_FOR_TRIAL)) {
                descriptor?.detail ?: "当前平台尚无可执行的离线视频增强引擎"
            }
            val container = checkNotNull(descriptor.videoOutput)
            require(policy.frameMode == FrameMode.ORIGINAL || descriptor.supportsInterpolation) {
                "当前离线引擎仅支持画质增强，请选择原始帧率"
            }
            val scale = if (policy.tier == QualityTier.ORIGINAL) 1 else policy.scale
            require(scale in descriptor.supportedScales) { "该引擎不支持所选倍率" }
            require(model == null || model.nativeScale == scale) { "所选倍率与视频模型原生倍率不一致" }
            suspend fun openOriginal() = when {
                handoff != null -> downloads.playbackForExplicitPreparation(downloadId, handoff.receipt,
                    handoff.completedGeneration).playback
                automatic -> downloads.playbackForLegacyAutomaticPreparation(downloadId)
                else -> downloads.playback(downloadId)
            }
            val original = explicitOriginal ?: openOriginal()
            val lease = original.localMedia.acquire(original.asset)
            val (inputStamp, digest) = lease.use {
                if (container == EngineVideoContainer.MP4) require(it.resources.size == 1 && it.entry.mimeType == "video/mp4") {
                    "当前 Android 支持已下载的单文件 MP4 增强；原下载仍可播放"
                }
                val stamp = sourceStamp(it)
                stamp to sourceDigest(it).also { _ -> check(sourceStamp(it) == stamp) { "原视频仍在变化" } }
            }
            val source = sourceIdentity(original)
            val rifeVersion = when (policy.frameQuality) {
                FrameQuality.LIGHT -> "4.25-lite"
                FrameQuality.BALANCED, FrameQuality.FINE -> "4.22"
                FrameQuality.ULTRA -> "4.26"
            }
            val ensemble = policy.frameQuality in setOf(FrameQuality.FINE, FrameQuality.ULTRA)
            val rifeName = "rife_v${rifeVersion.replace("-lite", "_lite")}${if (ensemble) "_ensemble" else ""}.onnx"
            val rife = if (policy.frameMode == FrameMode.ORIGINAL) null
                else inventory.offlineVideoFrameModel(descriptor, policy.frameQuality)
            require(policy.frameMode == FrameMode.ORIGINAL || rife != null) {
                if (container == EngineVideoContainer.MP4) "请先导入 RIFE $rifeVersion 的官方 FP32 v2 模型"
                else "所选补帧档位需要 $rifeName，请先安装对应模型"
            }
            val modelDigest = EnhancedAssetIdentity.digest("${model?.sha256.orEmpty()}|${rife?.sha256.orEmpty()}")
            val parameters = listOf(descriptor.version, policy.tier, scale, policy.frameMode, policy.frameQuality,
                policy.customFps, true, model?.id, modelDigest).joinToString("|")
            val recipeId = EnhancedAssetIdentity.digest("${source.length}:$source|$digest|$parameters")
            // Two originals can have the same public ID and bytes. The explicit receipt owns a separate output.
            // A version already stored with the earlier recipe-only ID can still be explicitly continued.
            val id = if (handoff == null || resume?.id == recipeId) recipeId else
                EnhancedAssetIdentity.digest("explicit-download-video-v1:$recipeId:${handoff.completedGeneration}:${handoff.receipt}")
            if (resume != null && (id != resume.id || inputStamp != resume.sourceStamp))
                throw IncompatibleDownloadHandoff("原视频或增强组件已变化，请为当前原片重新选择增强")
            val (row, start, registration) = synchronized(lock) {
                val old = records[id]
                if (resume != null && (old == null || old.generation != resume.generation ||
                        old.downloadHandoff != handoff || old.phase == EnhancementTaskPhase.CANCELLED ||
                        old.phase == EnhancementTaskPhase.COMPLETED || id in activeJobs))
                    throw ExplicitDownloadPreparationSuperseded()
                if (handoff != null && old != null && old.downloadId != downloadId)
                    throw IncompatibleDownloadHandoff("同一增强版本属于另一份下载，原视频仍可播放")
                if (old != null && (id in activeJobs || old.phase == EnhancementTaskPhase.COMPLETED && output(old).isFile)) {
                    if (handoff == null) return@launch
                    // An active version without this receipt has not proved it owns this completion.
                    if (id in activeJobs && old.downloadHandoff != handoff)
                        throw IncompatibleDownloadHandoff("已有同配方增强在处理，可从下载列表查看")
                    if (old.sourceStamp != inputStamp)
                        throw IncompatibleDownloadHandoff("已有增强版本来自之前的原文件，请从下载列表手动增强")
                    val adopted = old.copy(downloadHandoff = handoff)
                    save(adopted); records[id] = adopted; publish()
                    return@synchronized Triple(adopted, false, null)
                }
                val queued = VideoEnhancementVersion(id, downloadId, source, digest, inputStamp, model?.id, modelDigest, descriptor.version,
                    policy.tier, scale, policy.frameMode, policy.frameQuality, policy.customFps, true,
                    EnhancementTaskPhase.QUEUED, (old?.generation ?: 0L) + 1,
                    old?.createdAt ?: wallTimeMillis(), wallTimeMillis(), container = container,
                    downloadHandoff = handoff)
                check((readers[id] ?: 0) == 0) { "该增强版本正在播放" }
                if (output(queued).exists()) check(output(queued).delete()) { "无法清理未发布的增强输出" }
                val registering = handoff?.let { HandoffRegistration(queued.generation) }
                save(queued); records[id] = queued; activeJobs += id
                registering?.let { registeringHandoffs[id] = it }
                publish()
                Triple(queued, true, registering)
            }
            if (!start) {
                acknowledge(id)
                return@launch
            }
            val superseded = atomic(false)
            fun schedule() = center.scheduler.submit(PREFIX + id, EnhancementContent.ANIME,
                if (automatic) EnhancementPriority.P3 else EnhancementPriority.P2,
                generation = row.generation, estimatedBytes = 128L * 1024 * 1024,
                isCurrent = { !superseded.value && registration?.cancelled?.value != true &&
                    synchronized(lock) {
                        records[id]?.generation == row.generation && records[id]?.phase != EnhancementTaskPhase.CANCELLED
                    } },
                title = "${original.subject.title} · ${original.episode.title}") { job ->
                val leaseForWork = try {
                    val current = openOriginal()
                    check(sourceIdentity(current) == source) { "原视频的来源身份已改变" }
                    current.localMedia.acquire(current.asset)
                } catch (retired: CancellationException) {
                    // These ownership changes are terminal, not a scheduler resource wait.
                    if (retired is LegacyAutomaticPreparationSuperseded || retired is ExplicitDownloadPreparationSuperseded)
                        superseded.value = true
                    throw retired
                }
                leaseForWork.use { originalLease ->
                    check(sourceDigest(originalLease) == digest) { "原视频内容已改变，请重新创建增强任务" }
                    check(sourceStamp(originalLease) == inputStamp) { "原视频资源已更新，请重新创建增强任务" }
                    job.checkpoint()
                    val folder = directory(id)
                    val temp = StorageFile(folder, "output-${randomUuid()}.${container.extension}")
                    try {
                        val result = center.engine.processVideo(EngineVideoRequest(
                            sourcePath = originalLease.entry.file.path, destinationPath = temp.path,
                            workDirectory = StorageFile(folder, "segments").path, model = model, scale = scale,
                            targetFps = when (policy.frameMode) { FrameMode.FPS60 -> 60.0; FrameMode.FPS120 -> 120.0
                                FrameMode.CUSTOM -> policy.customFps.toDouble(); else -> null },
                            frameMultiplier = if (policy.frameMode == FrameMode.DOUBLE) 2 else null,
                            rifeVersion = rifeVersion, rifeEnsemble = ensemble, expectedRifeSha256 = rife?.sha256,
                            // Scene protection is mandatory. Threshold zero treats nearly every change as a cut.
                            sceneThreshold = .15,
                            segmentSeconds = if (container == EngineVideoContainer.MATROSKA) 60 else 0,
                        ), job.progress)
                        job.checkpoint()
                        checkNotNull(result.video) { "视频输出缺少时间轴与音轨校验回执" }
                        check(result.sha256 == sha256File(temp.path)) { "视频输出摘要不一致" }
                        check(result.modelSha256 == row.modelDigest && result.engineVersion == row.engineVersion && result.engineId == descriptor.id) {
                            "输出所用模型或引擎与任务身份不一致"
                        }
                        check(sourceStamp(originalLease) == inputStamp && sourceDigest(originalLease) == digest) {
                            "处理期间原视频资源发生变化，结果不再发布"
                        }
                        synchronized(lock) {
                            if (registration?.cancelled?.value == true) throw CancellationException("用户取消")
                            check(records[id]?.generation == row.generation) { "处理任务已改变" }
                            check((readers[id] ?: 0) == 0 && !output(row).exists()) { "已有增强版本仍在使用" }
                            syncStorageFile(temp)
                            check(temp.renameTo(output(row))) { "增强视频无法原子发布" }
                            val done = row.copy(phase = EnhancementTaskPhase.COMPLETED,
                                downloadHandoff = records.getValue(id).downloadHandoff, width = result.width,
                                height = result.height, fps = result.video.fps, durationMillis = result.video.durationMillis,
                                interpolatedFrames = result.video.interpolatedFrames,
                                bytes = result.bytes, outputDigest = result.sha256,
                                outputModifiedAt = output(row).lastModified(), updatedAt = wallTimeMillis())
                            save(done); records[id] = done; publish()
                            verifiedOutputs[id] = outputStamp(output(row), result.sha256)
                        }
                        StorageFile(folder, "segments").deleteRecursively()
                        result.copy(path = output(row).path)
                    } finally { temp.delete() }
                }
            }
            var submitted = false
            try {
                // No new engine run precedes a durable acknowledgement of the saved version.
                acknowledge(id)
                if (registration?.cancelled?.value == true) throw CancellationException("用户取消")
                val task = schedule()
                submitted = true
                synchronized(lock) {
                    if (registration != null && registeringHandoffs[id] === registration) {
                        registeringHandoffs.remove(id)
                        publish()
                    }
                }
                task.await()
            } catch (cancel: ExplicitDownloadPreparationSuperseded) {
                superseded.value = true
                throw cancel
            } finally {
                synchronized(lock) {
                    activeJobs.remove(id)
                    if (registration != null && registeringHandoffs[id] === registration)
                        registeringHandoffs.remove(id)
                    if (!submitted && handoff != null) records[id]?.takeIf {
                        it.generation == row.generation && it.phase == EnhancementTaskPhase.QUEUED
                    }?.let { pending ->
                        val next = when {
                            registration?.cancelled?.value == true ->
                                pending.copy(phase = EnhancementTaskPhase.CANCELLED, reason = "用户取消")
                            superseded.value ->
                                pending.copy(phase = EnhancementTaskPhase.CANCELLED, reason = "原下载已变化")
                            else -> pending.copy(phase = EnhancementTaskPhase.PAUSED, reason = "本次交接未启动，可手动继续")
                        }
                        runCatching { save(next) }
                            .onFailure { publish("增强任务状态未能保存，原视频保留") }
                        records[id] = next; publish()
                    }
                }
                storage.cacheWorkFinished()
            }
        } catch (cancel: ExplicitDownloadPreparationSuperseded) {
            // A cold/manual continue never borrows a replacement original for the old version.
            if (resume != null) synchronized(lock) {
                records[resume.id]?.takeIf { it.generation == resume.generation &&
                    it.downloadHandoff == handoff && it.phase != EnhancementTaskPhase.CANCELLED &&
                    it.phase != EnhancementTaskPhase.COMPLETED && resume.id !in activeJobs }?.let { old ->
                    val next = old.copy(reason = "这次增强对应的原下载已变化；可对当前原片重新选择增强")
                    runCatching { save(next) }.onFailure { publish("增强任务状态未能保存，原视频保留") }
                    records[old.id] = next; publish()
                }
            }
            throw cancel
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            if (handoff != null) {
                val alreadySaved = synchronized(lock) { records.values.any {
                    it.downloadId == downloadId && it.downloadHandoff == handoff
                } }
                if (!alreadySaved) try {
                    downloads.recordEnhancementOutcome(downloadId, handoff.receipt, handoff.completedGeneration,
                        AnimeDownloadEnhancementOutcome.Rejected((error as? IncompatibleDownloadHandoff)?.message
                            ?: "所选离线增强暂不可用，原视频仍可播放"))
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* Leave the explicit receipt pending if its outcome cannot be saved. */ }
            }
            synchronized(lock) { publish(error.message ?: "增强未完成，原视频仍可播放") }
        }
    }

    fun pause(id: String) = center.scheduler.pause(PREFIX + id)
    fun resume(id: String) {
        val (row, running) = synchronized(lock) { records[id]?.let { it to (id in activeJobs) } } ?: return
        if (running) center.scheduler.resume(PREFIX + id)
        else if (row.downloadHandoff == null) enqueue(row.downloadId, row.policy())
        else if (row.phase != EnhancementTaskPhase.CANCELLED && row.phase != EnhancementTaskPhase.COMPLETED)
            enqueuePreparation(row.downloadId, row.policy(), automatic = false, handoff = row.downloadHandoff, resume = row)
    }
    fun cancel(id: String) {
        if (synchronized(lock) { records[id]?.downloadHandoff != null }) return
        center.scheduler.cancel(PREFIX + id)
        scope.launch { ready.await(); synchronized(lock) { records[id]?.takeIf { it.downloadHandoff == null }?.let {
            val cancelled = it.copy(phase = EnhancementTaskPhase.CANCELLED, generation = it.generation + 1, reason = "用户取消")
            save(cancelled); records[id] = cancelled; publish()
        } } }
    }

    internal fun cancelVersion(request: VideoEnhancementVersion) {
        if (request.downloadHandoff == null) {
            cancel(request.id)
            return
        }
        if (!request.canCancel) return
        fun current() = records[request.id]?.takeIf {
            it.generation == request.generation && it.downloadHandoff == request.downloadHandoff && it.canCancel
        }
        if (!synchronized(lock) { current() != null }) return
        scope.launch {
            ready.await()
            val cancelled = synchronized(lock) {
                // The same lock guards the final saved output. An already completed version wins.
                val row = current() ?: return@synchronized false
                val next = row.copy(phase = EnhancementTaskPhase.CANCELLED,
                    generation = row.generation + 1, reason = "用户取消")
                try { save(next) }
                catch (_: Exception) {
                    publish("取消未能保存，增强任务状态未改动")
                    return@synchronized false
                }
                records[row.id] = next
                registeringHandoffs[row.id]?.takeIf { it.generation == row.generation }?.cancelled?.value = true
                publish()
                true
            }
            // A pre-registration cancel already fenced the callback; a registered one also stops its exact scheduler attempt.
            if (cancelled) center.scheduler.cancelGeneration(PREFIX + request.id, request.generation)
        }
    }

    /** Read/verify before issuing a native capability; deletion and acquisition share the same lock. */
    suspend fun playback(original: AnimeDownloadedPlayback, versionId: String? = null,
        viewingPolicy: EnhancementPolicy? = null): AnimeDownloadedPlayback = withContext(Dispatchers.IO) {
        ready.await()
        val inventory = center.inventory.value
        val desired = (viewingPolicy ?: center.settings.policy(EnhancementContent.ANIME)).forAnimePlayback(inventory)
        val row = synchronized(lock) { records.values.filter { it.downloadId == original.localMedia.downloadId &&
            (it.downloadHandoff?.let { handoff ->
                original.localMedia.matchesDownloadHandoff(handoff.receipt, handoff.completedGeneration)
            } ?: true) && it.phase == EnhancementTaskPhase.COMPLETED && if (versionId != null) it.id == versionId else {
                val picture = if (desired.realtimeEnhancementEnabled) desired.tier else QualityTier.ORIGINAL
                val frames = if (desired.realtimeInterpolationEnabled) desired.frameMode else FrameMode.ORIGINAL
                (picture != QualityTier.ORIGINAL || frames != FrameMode.ORIGINAL) &&
                    it.tier == picture &&
                    it.scale == (if (picture == QualityTier.ORIGINAL) 1 else desired.scale) &&
                    it.frameMode == frames &&
                    (it.frameMode == FrameMode.ORIGINAL || it.frameQuality == desired.frameQuality && it.detectScenes) &&
                    (it.frameMode != FrameMode.CUSTOM || it.customFps == desired.customFps) &&
                    (picture == QualityTier.ORIGINAL || desired.modelId == null || desired.modelId == it.modelId) &&
                    matchesInstalledRecipe(it, inventory)
            } }
            .maxByOrNull { it.updatedAt } } ?: return@withContext original
        if (row.sourceIdentity != sourceIdentity(original)) return@withContext original
        val source = original.localMedia.acquire(original.asset)
        val validSource = try { sourceStamp(source) == row.sourceStamp } finally { source.close() }
        if (!validSource) return@withContext original
        val file = output(row)
        val valid = synchronized(lock) {
            file.isFile && file.length() == row.bytes &&
                records[row.id]?.copy(downloadHandoff = row.downloadHandoff) == row &&
                verifiedOutputs[row.id] == outputStamp(file, row.outputDigest.orEmpty())
        }
        if (!valid) return@withContext original
        val asset = original.asset.copy(url = file.toURI(), mimeType = row.container.mimeType, subtitles = emptyList())
        val capability = AnimeLocalMedia(original.localMedia.downloadId, asset.id, asset.episodeId, asset.sourceId,
            asset.sourceEpisodeId, asset.sourceRevision, asset.sessionEpoch, asset.edition, enhancedVersion = true) {
            synchronized(lock) {
                check(records[row.id]?.outputDigest == row.outputDigest && file.isFile && file.length() == row.bytes &&
                    (row.downloadHandoff == null || records[row.id]?.downloadHandoff == row.downloadHandoff) &&
                    verifiedOutputs[row.id] == outputStamp(file, row.outputDigest.orEmpty())) {
                    "增强缓存已清理，请重新打开原视频"
                }
                readers[row.id] = (readers[row.id] ?: 0) + 1
                AnimeLocalMediaLease(file.name, mapOf(file.name to AnimeLocalResource(file, row.container.mimeType, row.bytes))) {
                    synchronized(lock) { release(row.id) }
                }
            }
        }
        original.copy(asset = asset, localMedia = capability)
    }

    /** A reused name must not silently select pixels produced by older weights or another runtime. */
    private fun matchesInstalledRecipe(row: VideoEnhancementVersion, inventory: EngineInventory): Boolean {
        val model = if (row.tier == QualityTier.ORIGINAL) null else {
            inventory.models.firstOrNull { it.id == row.modelId && it.nativeScale == row.scale } ?: return false
        }
        val engine = inventory.engines.firstOrNull {
            it.videoOutput == row.container && it.version == row.engineVersion &&
                (model == null || it.id == model.engineId) &&
                (row.frameMode == FrameMode.ORIGINAL || it.supportsInterpolation)
        } ?: return false
        val rife = if (row.frameMode == FrameMode.ORIGINAL) null
            else inventory.offlineVideoFrameModel(engine, row.frameQuality) ?: return false
        return row.modelDigest == EnhancedAssetIdentity.digest("${model?.sha256.orEmpty()}|${rife?.sha256.orEmpty()}")
    }

    override suspend fun snapshot(): List<AuxiliaryCacheEntry> = withContext(Dispatchers.IO) {
        ready.await(); synchronized(lock) {
            val entries = records.values.mapNotNull(::cacheEntry)
            // Interrupted output and unknown manifests still occupy space. Only the owner can classify them.
            val unclassified = (directoryBytes(root) - entries.sumOf { it.bytes }).coerceAtLeast(0L)
            if (unclassified == 0L) entries else entries + AuxiliaryCacheEntry("@unclassified", unclassified,
                root.lastModified(), "unclassified:$unclassified:${root.lastModified()}", protected = true)
        }
    }
    override suspend fun remove(expected: AuxiliaryCacheEntry, canRemove: () -> Boolean): Long? = withContext(Dispatchers.IO) {
        ready.await(); synchronized(lock) {
            val row = records[expected.key] ?: return@synchronized null
            if (expected.protected || !canRemove() || (readers[row.id] ?: 0) > 0 || row.id in activeJobs || cacheEntry(row) != expected) return@synchronized null
            val folder = directory(row.id)
            val removed = folder.deleteRecursively()
            val freed = (expected.bytes - directoryBytes(folder)).coerceAtLeast(0L)
            if (!removed) throw AuxiliaryCacheRemovalException(freed)
            records.remove(row.id); verifiedOutputs.remove(row.id); publish(); storage.cacheWorkFinished(); freed
        }
    }
    fun removeVersion(id: String): Job = scope.launch {
        ready.await()
        val entry = synchronized(lock) { records[id]?.let(::cacheEntry) } ?: return@launch
        try {
            if (remove(entry) { true } == null) synchronized(lock) { publish("该版本正在播放或处理，稍后再清理") }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { synchronized(lock) { publish("增强版本未完全清理，请刷新用量后重试") } }
    }

    suspend fun usage(): EnhancedAssetUsage = withContext(Dispatchers.IO) {
        ready.await(); synchronized(lock) {
            val completed = records.values.filter { it.phase == EnhancementTaskPhase.COMPLETED }
                .sumOf { output(it).takeIf { file -> file.isFile }?.length() ?: 0L }
            val total = directoryBytes(root)
            EnhancedAssetUsage(completed, (total - completed).coerceAtLeast(0L),
                records.values.count { it.phase == EnhancementTaskPhase.COMPLETED }, readers.count { it.value > 0 })
        }
    }
    suspend fun clear(): Long = withContext(Dispatchers.IO) {
        ready.await(); synchronized(lock) {
            var freed = 0L
            records.values.toList().filter { (readers[it.id] ?: 0) == 0 && it.id !in activeJobs }.forEach { row ->
                val folder = directory(row.id)
                val bytes = directoryBytes(folder)
                val removed = folder.deleteRecursively()
                freed += (bytes - directoryBytes(folder)).coerceAtLeast(0L)
                if (removed) { records.remove(row.id); verifiedOutputs.remove(row.id) }
            }
            publish(); storage.cacheWorkFinished(); freed
        }
    }

    private fun cacheEntry(row: VideoEnhancementVersion): AuxiliaryCacheEntry? {
        val folder = directory(row.id)
        if (!folder.isDirectory) return null
        var bytes = 0L
        var modified = 0L
        val stamp = buildString {
            append(row.generation).append(':').append(row.phase).append(':').append(row.outputDigest)
            fun visit(file: StorageFile, path: String) {
                if (file.isFile) {
                    val size = file.length()
                    val time = file.lastModified()
                    bytes += size; modified = maxOf(modified, time)
                    append('|').append(path.length).append(':').append(path).append(':').append(size).append(':').append(time)
                } else file.listFiles().orEmpty().sortedBy { it.name }.forEach { visit(it, "$path/${it.name}") }
            }
            visit(folder, "")
        }
        if (bytes <= 0L) return null
        val original = downloads.state.value.entries.firstOrNull { it.id == row.downloadId }
        return AuxiliaryCacheEntry(row.id, bytes, modified, EnhancedAssetIdentity.digest(stamp),
            protected = (readers[row.id] ?: 0) > 0 || row.id in activeJobs,
            content = "anime", workId = original?.subject?.id.orEmpty(), partId = original?.episode?.id.orEmpty(),
            sourceId = original?.sourceId.orEmpty(), workTitle = original?.subject?.title.orEmpty(),
            partTitle = original?.episode?.title.orEmpty(), temporary = row.phase != EnhancementTaskPhase.COMPLETED)
    }
    private fun release(id: String) {
        val n = (readers[id] ?: 1) - 1
        if (n <= 0) { readers.remove(id); storage.cacheWorkFinished() } else readers[id] = n
    }
    private fun directory(id: String) = StorageFile(root, id.also { require(it.matches(DIGEST)) })
    private fun output(row: VideoEnhancementVersion) = StorageFile(directory(row.id), "enhanced.${row.container.extension}")
    private fun publish(notice: String? = mutableState.value.notice) {
        val sorted = records.values.sortedByDescending { it.createdAt }
        val entries = if (registeringHandoffs.isEmpty()) sorted else sorted.map { row ->
            if (row.phase == EnhancementTaskPhase.QUEUED && registeringHandoffs[row.id]?.generation == row.generation)
                row.copy(registeringHandoff = true)
            else row
        }
        mutableState.value = VideoPreparationState(entries, loading = false, notice = notice)
    }
    private fun sourceIdentity(value: AnimeDownloadedPlayback): String = with(value.asset) {
        listOf(sourceId, sourceRevision, sessionEpoch.toString(), id, sourceEpisodeId, episodeId,
            edition, value.subject.id).joinToString("") { "${it.length}:$it" }
    }
    private fun sourceDigest(lease: AnimeLocalMediaLease): String = EnhancedAssetIdentity.digest(
        lease.resources.entries.sortedBy { it.key }.map { (name, resource) ->
            "$name:${resource.size}:${sha256File(resource.file.path)}"
        }.joinToString("\n"))
    private fun sourceStamp(lease: AnimeLocalMediaLease): String = EnhancedAssetIdentity.digest(
        lease.resources.entries.sortedBy { it.key }.joinToString("\n") { (name, resource) ->
            "$name:${resource.size}:${resource.file.length()}:${resource.file.lastModified()}"
        })
    private fun outputStamp(file: StorageFile, digest: String) = "$digest:${file.length()}:${file.lastModified()}"
    private fun directoryBytes(file: StorageFile): Long = if (file.isFile) file.length()
        else file.listFiles().orEmpty().sumOf(::directoryBytes)
    private fun save(row: VideoEnhancementVersion) {
        val folder = directory(row.id)
        check(folder.isDirectory || folder.mkdirs()) { "无法保存增强版本" }
        val atomic = StorageAtomicFile(StorageFile(folder, "manifest.json"))
        val stream = atomic.startWrite()
        try { stream.write(encode(row).toString().encodeToByteArray()); atomic.finishWrite(stream) }
        catch (error: Exception) { atomic.failWrite(stream); throw error }
    }
    private fun encode(r: VideoEnhancementVersion) = JSONObject().put("schema", 1).put("id", r.id).put("download", r.downloadId)
        .put("source", r.sourceIdentity).put("sourceDigest", r.sourceDigest).put("sourceStamp", r.sourceStamp).put("modelId", r.modelId ?: "")
        .put("modelDigest", r.modelDigest).put("engine", r.engineVersion).put("tier", r.tier.name).put("scale", r.scale)
        .put("frameMode", r.frameMode.name).put("frameQuality", r.frameQuality.name).put("customFps", r.customFps)
        .put("scene", r.detectScenes).put("phase", r.phase.name).put("generation", r.generation)
        .put("created", r.createdAt).put("updated", r.updatedAt).put("width", r.width ?: 0).put("height", r.height ?: 0)
        .put("fps", r.fps ?: -1.0).put("duration", r.durationMillis ?: -1).put("bytes", r.bytes)
        .put("outputDigest", r.outputDigest ?: "").put("outputModified", r.outputModifiedAt).put("reason", r.reason ?: "")
        .put("container", r.container.name).put("interpolatedFrames", r.interpolatedFrames ?: -1)
        .put("downloadHandoff", r.downloadHandoff?.let {
            JSONObject().put("receipt", it.receipt).put("completedGeneration", it.completedGeneration)
        })
    private fun decode(j: JSONObject): VideoEnhancementVersion {
        require(j.optInt("schema") == 1)
        return VideoEnhancementVersion(j.getString("id"), j.getString("download"), j.getString("source"), j.getString("sourceDigest"), j.optString("sourceStamp"),
            j.optString("modelId").takeIf { it.isNotBlank() }, j.getString("modelDigest"), j.getString("engine"),
            QualityTier.valueOf(j.getString("tier")), j.getInt("scale"), FrameMode.valueOf(j.getString("frameMode")),
            FrameQuality.valueOf(j.getString("frameQuality")), j.getInt("customFps"), j.optBoolean("scene", true),
            EnhancementTaskPhase.valueOf(j.getString("phase")), j.getLong("generation"), j.getLong("created"), j.getLong("updated"),
            j.optInt("width").takeIf { it > 0 }, j.optInt("height").takeIf { it > 0 }, j.optDouble("fps", -1.0).takeIf { it > 0 },
            j.optLong("duration", -1).takeIf { it >= 0 }, j.optLong("bytes"), j.optString("outputDigest").takeIf { it.isNotBlank() },
            outputModifiedAt = j.optLong("outputModified"), reason = j.optString("reason").takeIf { it.isNotBlank() },
            container = EngineVideoContainer.valueOf(j.optString("container", EngineVideoContainer.MATROSKA.name)),
            interpolatedFrames = j.optInt("interpolatedFrames", -1).takeIf { it >= 0 },
            downloadHandoff = j.optJSONObject("downloadHandoff")?.let {
                val receipt = it.optString("receipt").takeIf(HANDOFF_ID::matches)
                val generation = it.optString("completedGeneration").takeIf(HANDOFF_ID::matches)
                if (receipt != null && generation != null) VideoDownloadHandoff(receipt, generation) else null
            })
    }
    private companion object {
        val DIGEST = Regex("[a-f0-9]{64}")
        val HANDOFF_ID = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
        const val PREFIX = "video-enhance:"
    }
}
