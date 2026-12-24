package dev.mangaflow.enhancement

import dev.mangaflow.data.Page
import dev.mangaflow.enhancement.engine.*
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.StorageLock
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.reader.readerFilePath
import dev.mangaflow.storage.ChapterDownloadPostAction
import dev.mangaflow.storage.ChapterOfflineOwner
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.ManualChapterOwnerEvidence
import dev.mangaflow.storage.followsLegacyEnhancement
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ReaderChapterEnhancementTask(
    val id: String,
    val content: EnhancementContent,
    val mangaId: String,
    val chapterId: String,
    val mangaTitle: String,
    val chapterTitle: String,
    val downloadCreatedAt: Long,
    val policy: EnhancementPolicy,
    val totalPages: Int,
    val completedPages: Int = 0,
    val phase: EnhancementTaskPhase = EnhancementTaskPhase.QUEUED,
    val reason: String? = null,
    val generation: Long = 0L,
    val activeTaskId: String? = null,
    val automatic: Boolean = false,
    val createdAt: Long = wallTimeMillis(),
    val offlineDownloadId: String? = null,
    val offlineDownloadGeneration: String? = null,
    val offlineDownloadReceipt: String? = null,
) {
    internal val offlineOwner: ChapterOfflineOwner?
        get() = offlineDownloadId?.let { id -> offlineDownloadGeneration?.let { ChapterOfflineOwner(id, it, offlineDownloadReceipt) } }
}

/** Durable page-boundary recovery. Completed pages use the same verified cache as the live reader. */
class ReaderChapterEnhancementStore(context: PlatformContext, private val center: EnhancementCenter) {
    private val app = applicationContext(context)
    private val cache = EnhancedAssetCache.get(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = StorageLock()
    private val diskWriter = Mutex()
    private val persistedChapters = mutableMapOf<Pair<EnhancementContent, Boolean>, String>()
    private val writes = Channel<Unit>(Channel.CONFLATED)
    private val records = linkedMapOf<String, ReaderChapterEnhancementTask>()
    private val jobs = mutableMapOf<String, Job>()
    private val pendingExactResumes = mutableSetOf<Pair<String, Long>>()
    private val handoffsInFlight = MutableStateFlow<Set<ChapterOfflineOwner>>(emptySet())
    internal val handoffInFlight: StateFlow<Set<ChapterOfflineOwner>> = handoffsInFlight.asStateFlow()
    private val mutableHandoffProblems = MutableStateFlow<Map<ChapterOfflineOwner, String>>(emptyMap())
    internal val handoffProblems: StateFlow<Map<ChapterOfflineOwner, String>> = mutableHandoffProblems.asStateFlow()
    private var attached = false
    private var downloads: DownloadStore? = null
    private var explicitContentFor: ((DownloadEntry) -> EnhancementContent?)? = null
    private val mutableState = MutableStateFlow<List<ReaderChapterEnhancementTask>>(emptyList())
    val state: StateFlow<List<ReaderChapterEnhancementTask>> = mutableState.asStateFlow()

    init {
        readTasks().forEach { records[it.id] = it }
        publishLocked()
        scope.launch { for (ignored in writes) {
            runCatching { persist() }
            runCatching { persist(explicit = true) }
        } }
        scope.launch { center.scheduler.state.collect { tasks ->
            synchronized(lock) {
                var changed = false
                records.entries.forEach { (id, record) ->
                    if (record.phase in TERMINAL) return@forEach
                    val active = tasks.firstOrNull { it.id == record.activeTaskId } ?: return@forEach
                    val phase = active.phase.takeIf { it !in TERMINAL } ?: record.phase
                    if (phase != record.phase || record.reason != active.reason) {
                        records[id] = record.copy(phase = phase, reason = active.reason); changed = true
                    }
                }
                if (changed) publishLocked()
            }
        } }
    }

    /** The caller supplies the authoritative content namespace from the registered source. */
    fun attach(downloadStore: DownloadStore, explicitContentFor: (DownloadEntry) -> EnhancementContent?,
        contentFor: (DownloadEntry) -> EnhancementContent?) {
        synchronized(lock) {
            if (attached) return
            attached = true; downloads = downloadStore; this.explicitContentFor = explicitContentFor
        }
        scope.launch {
            downloadStore.awaitReady()
            var previous: Set<String>? = null
            val attempted = mutableSetOf<ChapterOfflineOwner>()
            downloadStore.queue.map { it.directory }.distinctUntilChanged { old, new -> old === new }.collect { entries ->
                val complete = entries.filter { it.status == DownloadStatus.COMPLETED }
                val ids = complete.map { "${it.id}:${it.createdAt}" }.toSet()
                val prior = previous
                previous = ids
                if (prior != null) complete.filter {
                    it.postAction.followsLegacyEnhancement && "${it.id}:${it.createdAt}" !in prior
                }.forEach { entry ->
                    val content = contentFor(entry) ?: return@forEach
                    val policy = center.settings.policyForWork(content, entry.manga.id, entry.manga.sourceId)
                    if (policy.enhanceAfterDownload && policy.tier != QualityTier.ORIGINAL && policy.cacheMiB > 0)
                        enqueue(entry, content, policy, automatic = true)
                }
                val pending = complete.mapNotNull { entry ->
                    val action = entry.postAction as? ChapterDownloadPostAction.Enhance ?: return@mapNotNull null
                    val owner = ChapterOfflineOwner(entry.id, entry.progress.generation, action.receipt)
                    if (action.acceptedGeneration == owner.generation || !owner.matches(entry)) return@mapNotNull null
                    Triple(entry, action, owner)
                }
                val waiting = pending.mapTo(mutableSetOf()) { it.third }
                attempted.retainAll(waiting)
                synchronized(lock) { mutableHandoffProblems.value = mutableHandoffProblems.value.filterKeys { it in waiting } }
                pending.forEach { (entry, action, owner) ->
                    if (attempted.add(owner)) requestOfflineHandoff(downloadStore, entry, action, owner)
                }
            }
        }
    }

    internal fun retryOfflineHandoff(entry: DownloadEntry, content: EnhancementContent) {
        val store = downloads ?: return
        val action = entry.postAction as? ChapterDownloadPostAction.Enhance ?: return
        val owner = ChapterOfflineOwner(entry.id, entry.progress.generation, action.receipt)
        val current = store.entries.value.firstOrNull { owner.matches(it) } ?: return
        if (explicitContentFor?.invoke(current) != content) {
            setHandoffProblem(owner, "当前页面不能启动此来源的增强，原图保留")
            return
        }
        val latest = current.postAction as? ChapterDownloadPostAction.Enhance ?: return
        if (latest.acceptedGeneration != owner.generation)
            requestOfflineHandoff(store, current, latest, owner, requestedContent = content)
    }

    private fun setHandoffProblem(owner: ChapterOfflineOwner, message: String?) = synchronized(lock) {
        val existing = mutableHandoffProblems.value
        mutableHandoffProblems.value = if (message == null) existing - owner else existing + (owner to message)
    }

    private fun requestOfflineHandoff(store: DownloadStore, entry: DownloadEntry,
        action: ChapterDownloadPostAction.Enhance, owner: ChapterOfflineOwner,
        requestedContent: EnhancementContent? = null) {
        if (!synchronized(lock) {
                if (owner in handoffsInFlight.value) false else {
                    handoffsInFlight.value += owner
                    true
                }
            }) return
        scope.launch {
            val current = store.entries.value.firstOrNull { owner.matches(it) } ?: return@launch
            val content = explicitContentFor?.invoke(current)
            if (content == null || requestedContent != null && requestedContent != content) {
                setHandoffProblem(owner, "当前页面不能启动此来源的增强，原图保留")
                return@launch
            }
            setHandoffProblem(owner, null)
            if (store.completedChapterForOffline(owner) == null) {
                setHandoffProblem(owner, "本章原图未能完整核对；原图未被改动，可检查下载后重试增强")
                return@launch
            }
            val checked = store.entries.value.firstOrNull { owner.matches(it) } ?: return@launch
            if (explicitContentFor?.invoke(checked) != content) return@launch
            val id = "chapter-enhancement:${content.directory}:" + EnhancedAssetIdentity.digest(
                listOf("explicit-download", owner.downloadId, owner.generation, action.receipt).joinToString("\u0000"))
            val row = ReaderChapterEnhancementTask(id, content, entry.manga.id, entry.chapter.id,
                entry.manga.title, entry.chapter.title, entry.createdAt, action.recipe.offlinePolicy(), entry.totalPages,
                reason = "等待核对本机原图", automatic = true,
                offlineDownloadId = owner.downloadId, offlineDownloadGeneration = owner.generation,
                offlineDownloadReceipt = owner.receipt)
            if (synchronized(lock) { records[id] == null && !fitsExplicitLedger(row) })
                reclaimRetiredExplicitRows(store, content)
            val admitted = synchronized(lock) {
                val existing = records[id]
                if (existing != null) {
                    if (existing.offlineOwner != owner || jobs[id]?.isCompleted == false) return@launch
                    if (requestedContent != null && existing.phase == EnhancementTaskPhase.FAILED) {
                        val retry = existing.copy(phase = EnhancementTaskPhase.QUEUED, reason = null,
                            generation = existing.generation + 1, activeTaskId = null)
                        records[id] = retry
                        publishLocked()
                        retry to true
                    } else existing to false
                } else {
                    if (!fitsExplicitLedger(row)) return@synchronized null
                    records[id] = row
                    publishLocked()
                    row to true
                }
            } ?: run {
                setHandoffProblem(owner, "本机离线增强队列已满。本次未开始，原图保留，可手动增强")
                return@launch
            }
            if (admitted.second) start(id, admitted.first.generation)?.join() else {
                // A saved row is an acknowledgement candidate, not authorization to rerun a paused/cancelled task.
                persist(confirming = admitted.first)
                val latest = store.entries.value.firstOrNull { owner.matches(it) } ?: return@launch
                if (explicitContentFor?.invoke(latest) != content || !store.acknowledgeChapterOffline(owner))
                    setHandoffProblem(owner, "本次离线增强尚未确认；未启动处理，可重试增强")
            }
        }.invokeOnCompletion { failure ->
            if (failure != null && failure !is CancellationException)
                setHandoffProblem(owner, "本次离线增强记录未确认；原图仍可阅读，可重试增强")
            synchronized(lock) { handoffsInFlight.value -= owner }
        }
    }

    /** Called under the enhancement owner lock; ordinary/manual rows do not consume this bank. */
    private fun fitsExplicitLedger(candidate: ReaderChapterEnhancementTask): Boolean {
        val candidates = records.values.filter { it.content == candidate.content && it.offlineDownloadReceipt != null } + candidate
        return candidates.size <= MAX_RESTORED_TASKS && encodeTasks(candidates).length <= MAX_RESTORED_CHARS
    }

    private suspend fun reclaimRetiredExplicitRows(store: DownloadStore, content: EnhancementContent) {
        val candidates = synchronized(lock) { records.values.mapNotNull { task ->
            if (task.content != content || task.phase !in TERMINAL || jobs[task.id]?.isCompleted == false) null
            else task.offlineOwner?.takeIf { it.receipt != null }?.let { task to it }
        } }
        val retired = store.retiredChapterOfflineOwners(candidates.map { it.second })
        if (retired.isEmpty()) return
        val changed = synchronized(lock) {
            val removed = candidates.filter { (task, owner) ->
                owner in retired && records[task.id] === task && jobs[task.id]?.isCompleted != false
            }
            // Only queue metadata is removed; neither original photos nor enhanced caches are deleted.
            removed.forEach { (task, _) -> records.remove(task.id) }
            if (removed.isNotEmpty()) publishLocked()
            removed.isNotEmpty()
        }
        if (changed) persist(explicit = true)
    }

    fun enqueue(entry: DownloadEntry, content: EnhancementContent,
        policy: EnhancementPolicy = center.settings.policyForWork(content, entry.manga.id, entry.manga.sourceId), automatic: Boolean = false): String =
        enqueueInternal(entry, content, policy, automatic)

    /** A fresh, explicit single-chapter choice may safely use the exact-reader path. */
    internal fun enqueueManualOfflineChoice(entry: DownloadEntry, content: EnhancementContent,
        policy: EnhancementPolicy): String {
        // Existing explicitly owned tasks and the old automatic/bulk routes retain
        // their existing semantics. Never assign an owner to an earlier legacy row.
        if (!entry.postAction.followsLegacyEnhancement) return enqueue(entry, content, policy)
        val store = downloads ?: DownloadStore.get(app)
        val evidence = store.manualChapterOwnerEvidence(entry)
        check(evidence is ManualChapterOwnerEvidence.Current) { "原始下载已变化，请重新选择章节" }
        val owner = evidence.durableOwner?.takeIf { explicitContentFor?.invoke(evidence.entry) == content }
        return enqueueInternal(evidence.entry, content, policy, automatic = false,
            verifiedManualOwner = owner, admissionStore = store)
    }

    private fun enqueueInternal(entry: DownloadEntry, content: EnhancementContent,
        policy: EnhancementPolicy, automatic: Boolean, verifiedManualOwner: ChapterOfflineOwner? = null,
        admissionStore: DownloadStore? = null): String {
        require(content != EnhancementContent.ANIME)
        require(entry.status == DownloadStatus.COMPLETED && entry.totalPages > 0 && entry.completedPages == entry.totalPages) {
            "原始下载完成并校验后才能整章增强"
        }
        require(policy.tier != QualityTier.ORIGINAL) { "请先在画质与性能选择增强档位" }
        policy.checked()
        val owner = verifiedManualOwner ?: if (!automatic && !entry.postAction.followsLegacyEnhancement)
            ChapterOfflineOwner(entry.id, entry.progress.generation).also {
                require(it.matches(entry)) { "原始下载已变化，请重新选择章节" }
            } else null
        val key = listOf(entry.id, entry.createdAt, policy.tier, policy.scale, policy.style, policy.modelId) +
            mangaStyles.mapNotNull { style -> policy.activeMangaModels[style]?.let { "${style.name}=$it" } } +
            listOfNotNull(owner?.let { "manual-generation:${it.generation}" })
        val id = "chapter-enhancement:${content.directory}:" + EnhancedAssetIdentity.digest(key.joinToString("\u0000"))
        val record = synchronized(lock) {
            // Recheck the live published selection before admission, without taking
            // the original-store lock while holding the enhancement-store lock.
            if (admissionStore != null) {
                val expected = ChapterOfflineOwner(entry.id, entry.progress.generation)
                check(admissionStore.entries.value.any { current ->
                    expected.matches(current) && current.createdAt == entry.createdAt &&
                        current.totalPages == entry.totalPages && current.manga.id == entry.manga.id &&
                        current.manga.sourceId == entry.manga.sourceId && current.chapter.id == entry.chapter.id &&
                        current.chapter.sourceId == entry.chapter.sourceId &&
                        current.chapter.sourceMangaId == entry.chapter.sourceMangaId &&
                        current.chapter.sourceChapterId == entry.chapter.sourceChapterId
                }) { "原始下载已变化，请重新选择章节" }
            }
            val existing = records[id]
            if (jobs[id]?.isActive == true || owner != null && jobs[id]?.isCompleted == false) return id
            val row = ReaderChapterEnhancementTask(id, content, entry.manga.id, entry.chapter.id,
                entry.manga.title, entry.chapter.title, entry.createdAt, policy, entry.totalPages,
                completedPages = existing?.completedPages ?: 0, generation = (existing?.generation ?: -1L) + 1,
                automatic = automatic, offlineDownloadId = owner?.downloadId, offlineDownloadGeneration = owner?.generation)
            records[id] = row
            trimLocked(); publishLocked()
            row
        }
        start(id, record.generation.takeIf { owner != null })
        return id
    }

    fun pause(id: String) = stop(id, EnhancementTaskPhase.PAUSED, "已暂停；继续时复用已完成页面")
    fun cancel(id: String) = stop(id, EnhancementTaskPhase.CANCELLED, "已取消；原文件与已完成增强结果保留")

    fun resume(id: String, download: DownloadEntry) {
        val old = synchronized(lock) { records[id] } ?: return
        if (old.phase == EnhancementTaskPhase.COMPLETED) return
        require(old.mangaId == download.manga.id && old.chapterId == download.chapter.id &&
            old.downloadCreatedAt == download.createdAt) {
            "原始下载已变化，请重新选择章节"
        }
        val owner = old.offlineOwner
        require(owner == null || owner.matches(download)) { "这份增强对应旧原图，可为当前下载重新增强" }
        if (owner == null && !download.postAction.followsLegacyEnhancement) {
            // Explicitly resuming enhancement is separate from automatically enhancing this download.
            enqueue(download, old.content, old.policy)
            return
        }
        if (owner != null) {
            resumeExact(old, owner)
            return
        }
        synchronized(lock) {
            if (records[id] !== old || jobs[id]?.isActive == true) return
            records[id] = old.copy(phase = EnhancementTaskPhase.QUEUED, reason = null,
                generation = old.generation + 1, activeTaskId = null)
            publishLocked()
        }
        start(id)
    }

    private fun resumeExact(previous: ReaderChapterEnhancementTask, owner: ChapterOfflineOwner) {
        val key = previous.id to previous.generation
        val retiring = synchronized(lock) {
            if (records[previous.id] !== previous || !pendingExactResumes.add(key)) return
            jobs[previous.id]?.takeIf { !it.isCompleted }
        }
        scope.launch {
            // A pause changes the row immediately, but its old writer may still be persisting.
            // Keep the paused row until that job has ended rather than publish an unstartable queue entry.
            retiring?.join()
            val current = downloads?.entries?.value?.firstOrNull { owner.matches(it) } ?: return@launch
            if (explicitContentFor?.invoke(current) != previous.content) return@launch
            val next = synchronized(lock) {
                if (records[previous.id] !== previous || jobs[previous.id]?.isCompleted == false) return@launch
                previous.copy(phase = EnhancementTaskPhase.QUEUED, reason = null,
                    generation = previous.generation + 1, activeTaskId = null).also {
                    records[it.id] = it
                    publishLocked()
                }
            }
            start(next.id, next.generation)
        }.invokeOnCompletion { synchronized(lock) { pendingExactResumes.remove(key) } }
    }

    private fun stop(id: String, phase: EnhancementTaskPhase, reason: String) {
        val target = synchronized(lock) {
            val old = records[id] ?: return
            if (old.phase == EnhancementTaskPhase.COMPLETED) return
            records[id] = old.copy(phase = phase, reason = reason, generation = old.generation + 1, activeTaskId = null)
            publishLocked()
            jobs[id] to old.activeTaskId
        }
        target.first?.cancel()
        target.second?.let(center.scheduler::cancel)
        writes.trySend(Unit)
    }

    private fun start(id: String, expectedGeneration: Long? = null): Job? {
        val job = synchronized(lock) {
            if (jobs[id]?.isActive == true) return null
            val record = records[id] ?: return null
            if (expectedGeneration != null && (record.generation != expectedGeneration ||
                    record.phase != EnhancementTaskPhase.QUEUED || jobs[id]?.isCompleted == false)) return null
            scope.launch(start = CoroutineStart.LAZY) { process(record) }.also { jobs[id] = it }
        }
        job.start()
        return job
    }

    private fun isCurrent(id: String, generation: Long): Boolean {
        val task = state.value.firstOrNull { it.id == id } ?: return false
        if (task.generation != generation || task.phase in TERMINAL) return false
        // Read the published download snapshot, never take a download lock from a queue callback.
        val current = (downloads ?: DownloadStore.get(app)).entries.value.firstOrNull {
            it.manga.id == task.mangaId && it.chapter.id == task.chapterId
        } ?: return false
        val owner = task.offlineOwner
        return current.status == DownloadStatus.COMPLETED && current.createdAt == task.downloadCreatedAt &&
            current.totalPages == task.totalPages && current.completedPages == task.totalPages &&
            (if (owner == null) !task.automatic || current.postAction.followsLegacyEnhancement
                else owner.matches(current) && explicitContentFor?.invoke(current) == task.content)
    }

    private suspend fun process(task: ReaderChapterEnhancementTask) {
        val ownerJob = currentCoroutineContext()[Job]
        try {
            val owner = task.offlineOwner
            if (owner?.receipt == null) persist() // Preserve the existing legacy/manual admission order.
            val store = downloads ?: DownloadStore.get(app)
            store.awaitReady()
            val entry = store.entryFor(task.mangaId, task.chapterId)
            check(entry != null && entry.status == DownloadStatus.COMPLETED && entry.createdAt == task.downloadCreatedAt) {
                "原始下载已改变或不再完整，请重新选择章节"
            }
            if (owner == null && task.automatic && !entry.postAction.followsLegacyEnhancement)
                throw CancellationException("已选择本次下载的离线处理方式")
            if (owner != null && !isCurrent(task.id, task.generation))
                throw CancellationException("原始下载或来源分区已变化，离线增强未启动")
            val pages = if (owner == null) store.storedPages(task.mangaId, task.chapterId)
                else store.completedChapterForOffline(owner)
            check(pages != null && pages.size == task.totalPages) { "原始下载目录不完整或已改变" }
            check(task.policy.cacheMiB > 0) { "整章预处理需要保存增强页。当前增强缓存为 0 MiB，可在阅读时即时增强。" }
            if (owner?.receipt != null) {
                currentCoroutineContext().ensureActive()
                if (!isCurrent(task.id, task.generation)) throw CancellationException("原始下载或来源分区已变化")
                persist(confirming = task) // No explicit job may start if its row cannot be recovered.
                if (!isCurrent(task.id, task.generation) || !store.acknowledgeChapterOffline(owner))
                    throw CancellationException("原始下载或增强任务已变化，离线增强未启动")
            }
            center.awaitImageInventory()
            update(task) { it.copy(completedPages = 0, phase = EnhancementTaskPhase.QUEUED, reason = null) }
            var completedPages = 0
            var skippedPages = 0
            var firstSkippedPage: String? = null
            for ((index, page) in pages.withIndex()) {
                currentCoroutineContext().ensureActive()
                check(isCurrent(task.id, task.generation)) { "任务已改变" }
                val currentDownload = store.entryFor(task.mangaId, task.chapterId)
                check(currentDownload?.status == DownloadStatus.COMPLETED && currentDownload.createdAt == task.downloadCreatedAt) {
                    "原始下载已改变；已完成增强结果保留"
                }
                if (owner == null && task.automatic && !currentDownload.postAction.followsLegacyEnhancement)
                    throw CancellationException("已选择本次下载的离线处理方式")
                val resolved = if (owner == null) store.resolvePrefetchPage(task.mangaId, task.chapterId, page)
                    else store.chapterPageForOffline(owner, index)
                val local = resolved ?: error("第 ${index + 1} 页原始文件校验未通过，请先修复下载")
                val path = readerFilePath(local.url) ?: error("第 ${index + 1} 页原图尚未完成下载")
                val engineTask = "${task.id}:${task.generation}:$index"
                update(task) { it.copy(activeTaskId = engineTask, phase = EnhancementTaskPhase.QUEUED, reason = null) }
                try {
                    center.scheduler.submit(engineTask, task.content,
                        if (task.automatic) EnhancementPriority.P3 else EnhancementPriority.P2,
                        sessionKey = task.id, generation = task.generation, estimatedBytes = 16L * 1024 * 1024,
                        isCurrent = { isCurrent(task.id, task.generation) },
                        title = "${task.mangaTitle} · ${task.chapterTitle} · 第 ${index + 1} 页") { work ->
                        processPage(task, local, path, local.sourceRouteId.ifBlank { entry.chapter.sourceId }, index, work)
                    }.await()
                    completedPages++
                    cache.trimToBytes(task.policy.cacheMiB.toLong() * 1024 * 1024, task.content.directory)
                } catch (incompatible: IncompatibleReaderModel) {
                    if (!incompatible.pageSpecific) throw incompatible
                    skippedPages++
                    if (firstSkippedPage == null) firstSkippedPage = "第 ${index + 1} 页：${incompatible.message}"
                } finally {
                    if (!currentCoroutineContext().isActive) center.scheduler.cancel(engineTask)
                }
                update(task) { it.copy(completedPages = completedPages, activeTaskId = null) }
                persist(explicit = owner?.receipt != null) // Only page boundaries are durable resume points.
            }
            update(task) {
                if (skippedPages == 0) it.copy(phase = EnhancementTaskPhase.COMPLETED,
                    reason = "本章各页已处理，增强结果按缓存预算保留", activeTaskId = null)
                else it.copy(phase = EnhancementTaskPhase.FAILED, activeTaskId = null,
                    reason = "已增强 ${completedPages}/${task.totalPages} 页，${skippedPages} 页与所选模型不兼容。$firstSkippedPage")
            }
        } catch (cancelled: CancellationException) {
            markUnconfirmedHandoff(task)
            if (currentCoroutineContext().isActive) update(task) { it.copy(phase = EnhancementTaskPhase.CANCELLED,
                reason = "原始下载或处理任务已改变；原图与已完成结果保留", activeTaskId = null) }
            throw cancelled
        }
        catch (error: Exception) {
            markUnconfirmedHandoff(task)
            update(task) { it.copy(phase = EnhancementTaskPhase.FAILED,
                reason = error.message ?: "增强未完成，原始下载保留", activeTaskId = null) }
        } finally {
            withContext(NonCancellable) { runCatching { persist(explicit = task.offlineDownloadReceipt != null) } }
            synchronized(lock) { if (jobs[task.id] === ownerJob) jobs.remove(task.id) }
        }
    }

    private fun markUnconfirmedHandoff(task: ReaderChapterEnhancementTask) {
        val owner = task.offlineOwner?.takeIf { it.receipt != null } ?: return
        val current = downloads?.entries?.value?.firstOrNull { owner.matches(it) } ?: return
        if ((current.postAction as? ChapterDownloadPostAction.Enhance)?.acceptedGeneration != owner.generation)
            setHandoffProblem(owner, "本次离线增强尚未确认；原图仍可阅读，可重试增强")
    }

    private suspend fun processPage(task: ReaderChapterEnhancementTask, page: Page, sourcePath: String,
        sourceId: String, index: Int, job: EnhancementJobContext): EngineOutput {
        job.checkpoint()
        val source = StorageFile(sourcePath)
        val (identity, content, model, parameters, width, height) = preparedMangaPageKey(center, task, page, source, sourceId, index)
        val digest = identity.originalDigest
        fun checkRetainedSize(bytes: Long) {
            check(bytes <= task.policy.cacheMiB.toLong() * 1024 * 1024) {
                "第 ${index + 1} 页的增强结果超出 ${task.policy.cacheMiB} MiB 的缓存预算。可增加预算后重新准备，或在阅读时即时增强。"
            }
        }
        cache.acquire(identity)?.use { lease ->
            job.checkpoint()
            val bytes = lease.file.length()
            checkRetainedSize(bytes)
            center.telemetry.recordCacheLookup(task.id, task.content, true)
            return EngineOutput(lease.file.path, lease.width, lease.height, lease.outputDigest, bytes,
                model.engine, parameters.engineVersion, identity.modelDigest, 0L, originalUnchanged = lease.originalUnchanged)
        }
        center.telemetry.recordCacheLookup(task.id, task.content, false)
        val temporary = cache.prepare(identity)
        try {
            val input = StorageFile(temporary.directory, "original.${source.extension.takeIf { it.isNotBlank() } ?: "image"}")
            copyReaderEnhancementInput(source, input, digest)
            job.checkpoint()
            val workingBytes = readerEnhancementWorkingBytes(center)
            job.checkpoint()
            val output = center.engine.processImage(EngineImageRequest(input.path, temporary.output.path,
                model.engine, content, model.scale, model.model,
                tileSize = parameters.tileSize, overlap = parameters.overlap,
                maximumOutputBytes = center.resources.state.value.runtime.maxImageBytes,
                maximumWorkingBytes = workingBytes, expectedSourceSha256 = digest), job.progress)
            job.checkpoint()
            check(output.engineId == parameters.engineId &&
                output.modelSha256 == identity.modelDigest && StorageFile(output.path) == temporary.output &&
                output.width.toLong() == width.toLong() * model.scale &&
                output.height.toLong() == height.toLong() * model.scale) { "增强输出身份或倍率不符" }
            checkRetainedSize(output.bytes)
            cache.publish(temporary, output.width, output.height, originalUnchanged = output.originalUnchanged) {
                isCurrent(task.id, task.generation)
            }.close()
            center.telemetry.recordImage(task.id, task.content, output)
            return output
        } finally { withContext(NonCancellable) { cache.abandon(temporary) } }
    }

    private fun update(task: ReaderChapterEnhancementTask, transform: (ReaderChapterEnhancementTask) -> ReaderChapterEnhancementTask) {
        synchronized(lock) {
            val old = records[task.id] ?: return
            if (old.generation != task.generation) return
            records[task.id] = transform(old); publishLocked()
        }
        // Processing persists at page boundaries and on exit. Active task IDs are transient.
    }

    private fun publishLocked() { mutableState.value = records.values.toList().sortedByDescending { it.createdAt } }
    private fun trimLocked() {
        for (content in listOf(EnhancementContent.MANGA, EnhancementContent.ADULT_MANGA)) {
            records.values.filter { it.content == content && it.offlineDownloadReceipt == null && it.phase in TERMINAL }
                .sortedByDescending { it.createdAt }.drop(80).forEach { records.remove(it.id) }
        }
    }

    private fun encodeTasks(tasks: List<ReaderChapterEnhancementTask>): String = JSONArray().apply {
        tasks.forEach { item ->
            put(JSONObject().put("id", item.id).put("mangaId", item.mangaId).put("chapterId", item.chapterId)
                .put("mangaTitle", item.mangaTitle).put("chapterTitle", item.chapterTitle)
                .put("downloadCreatedAt", item.downloadCreatedAt).put("totalPages", item.totalPages)
                .put("completedPages", item.completedPages).put("phase", item.phase.name)
                .put("reason", item.reason).put("generation", item.generation).put("automatic", item.automatic)
                .put("createdAt", item.createdAt).put("tier", item.policy.tier.name).put("scale", item.policy.scale)
                .put("mangaPresetModels", item.policy.encodeMangaPresets())
                .put("style", item.policy.style.name).put("modelId", item.policy.modelId).put("cacheMiB", item.policy.cacheMiB)
                .put("offlineDownloadId", item.offlineDownloadId).put("offlineDownloadGeneration", item.offlineDownloadGeneration)
                .put("offlineDownloadReceipt", item.offlineDownloadReceipt))
        }
    }.toString()

    private suspend fun persist(confirming: ReaderChapterEnhancementTask? = null,
        explicit: Boolean = confirming != null) = diskWriter.withLock {
        val snapshot = synchronized(lock) { records.values.toList() }
        for (content in listOf(EnhancementContent.MANGA, EnhancementContent.ADULT_MANGA)) {
            if (confirming != null && confirming.content != content) continue
            val tasks = snapshot.filter { it.content == content && (it.offlineDownloadReceipt != null) == explicit }
            val encoded = encodeTasks(tasks)
            if (explicit) {
                // Never replace a recoverable receipt bank with data its own reader cannot restore.
                check(tasks.size <= MAX_RESTORED_TASKS && encoded.length <= MAX_RESTORED_CHARS) {
                    "离线增强记录未能保存，已保留此前状态与原图"
                }
                if (confirming != null) check(tasks.any {
                    it.id == confirming.id && it.generation == confirming.generation && it.offlineOwner == confirming.offlineOwner
                }) { "本次增强记录已变化，原图仍可阅读" }
            }
            val cacheKey = content to explicit
            if (persistedChapters[cacheKey] == encoded) continue
            val preferences = preferences(app, "enhancement_chapters_${content.directory}")
            val storageKey = if (explicit) EXPLICIT_KEY else LEGACY_TASKS_KEY
            val prior = preferences.getString(storageKey, null)
            if (!(explicit && prior == null && tasks.isEmpty()) &&
                (persistedChapters.containsKey(cacheKey) || prior != encoded))
                check(preferences.edit().putString(storageKey, encoded).commit()) { "增强任务未能保存，请检查存储空间" }
            persistedChapters[cacheKey] = encoded
        }
    }

    private fun readTasks(): List<ReaderChapterEnhancementTask> = buildList {
        for (content in listOf(EnhancementContent.MANGA, EnhancementContent.ADULT_MANGA)) for (explicit in listOf(false, true)) {
            val key = if (explicit) EXPLICIT_KEY else LEGACY_TASKS_KEY
            val raw = preferences(app, "enhancement_chapters_${content.directory}").getString(key, null) ?: continue
            if (raw.length > MAX_RESTORED_CHARS) continue
            runCatching {
                val array = JSONArray(raw)
                repeat(minOf(array.length(), MAX_RESTORED_TASKS)) { index -> runCatching {
                    val item = array.getJSONObject(index)
                    val savedPhase = EnhancementTaskPhase.valueOf(item.getString("phase"))
                    val interrupted = savedPhase !in TERMINAL && savedPhase != EnhancementTaskPhase.PAUSED
                    val policy = EnhancementPolicy(tier = QualityTier.valueOf(item.getString("tier")),
                        scale = item.getInt("scale"), style = ImageStyle.valueOf(item.getString("style")),
                        mangaPresetModels = item.decodeMangaPresets(),
                        modelId = item.optString("modelId").takeIf { it.isNotBlank() && it != "null" },
                        preparation = setOf(PreparationMode.COMPLETE), cacheMiB = item.optInt("cacheMiB", 1024)).checked()
                    val downloadId = item.opt("offlineDownloadId") as? String
                    val downloadGeneration = item.opt("offlineDownloadGeneration") as? String
                    val downloadReceipt = item.opt("offlineDownloadReceipt") as? String
                    require((downloadReceipt != null) == explicit)
                    if (item.has("offlineDownloadId") || item.has("offlineDownloadGeneration") || item.has("offlineDownloadReceipt")) {
                        require(!downloadId.isNullOrBlank() && !downloadGeneration.isNullOrBlank() &&
                            (!item.optBoolean("automatic") || !downloadReceipt.isNullOrBlank()))
                    }
                    ReaderChapterEnhancementTask(item.getString("id"), content, item.getString("mangaId"),
                        item.getString("chapterId"), item.optString("mangaTitle"), item.optString("chapterTitle"),
                        item.getLong("downloadCreatedAt"), if (downloadId == null) policy else policy.copy(
                            realtimeEnhancementEnabled = false, realtimeInterpolationEnabled = false),
                        item.getInt("totalPages"), item.optInt("completedPages"),
                        phase = if (interrupted) EnhancementTaskPhase.PAUSED else savedPhase,
                        reason = if (interrupted) "应用曾退出；可从已完成页面继续" else item.optString("reason").takeIf { it.isNotBlank() },
                        generation = item.optLong("generation") + 1L, automatic = item.optBoolean("automatic"),
                        createdAt = item.optLong("createdAt"), offlineDownloadId = downloadId,
                        offlineDownloadGeneration = downloadGeneration, offlineDownloadReceipt = downloadReceipt)
                }.getOrNull()?.let(::add) }
            }
        }
    }

    private companion object {
        const val LEGACY_TASKS_KEY = "tasks_v1"
        const val EXPLICIT_KEY = "offline_receipts_v1"
        const val MAX_RESTORED_TASKS = 240
        const val MAX_RESTORED_CHARS = 2_000_000
        val TERMINAL = setOf(EnhancementTaskPhase.COMPLETED, EnhancementTaskPhase.FAILED, EnhancementTaskPhase.CANCELLED)
    }
}
