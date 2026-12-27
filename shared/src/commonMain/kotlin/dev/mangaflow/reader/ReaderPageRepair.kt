package dev.mangaflow.reader

import androidx.compose.runtime.staticCompositionLocalOf
import coil3.Image
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.ChapterVariant
import dev.mangaflow.data.Page
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.data.approximateReaderPage
import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.data.foregroundRequest
import dev.mangaflow.data.plugins.resolveScriptPage
import dev.mangaflow.data.plugins.materializeScriptPage
import dev.mangaflow.data.plugins.invalidateScriptImage
import dev.mangaflow.data.plugins.scriptSourceImageEpoch
import dev.mangaflow.data.sources.materializeJmPage
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.PrefetchImageInactivityException
import dev.mangaflow.experience.ExperienceAdmissionDeferred
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.identity
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.sha256
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.ReaderPageAlignment
import dev.mangaflow.storage.ReaderPageRepairStore
import dev.mangaflow.storage.StorageCacheStore
import dev.mangaflow.storage.DownloadProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Hash-only complete native manifest identity; no URL, token or cookie is persisted in alignments. */
fun readerManifestFingerprint(pages: List<Page>): String = repairDigest(buildString {
    fun field(value: String) { append(value.length).append(':').append(value) }
    field("reader-manifest-v2")
    field(pages.size.toString())
    pages.forEach { page ->
        field(page.index.toString()); field(page.url); field(page.width.toString()); field(page.height.toString())
        field(page.sourceRevision); field(page.sourceSessionEpoch); field(page.sourceImageToken); field(page.sourceRouteId)
        field(page.transform); field(page.headerSecretRef); field(page.headerSecretBinding)
        field(page.headers.size.toString())
        page.headers.entries.sortedBy { it.key.lowercase() }.forEach { (key, value) -> field(key.lowercase()); field(value) }
    }
})

private fun repairDigest(value: String): String = sha256(value.encodeToByteArray())
    .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal enum class ReaderRepairPhase { IDLE, DIRECTORY, IMAGE, READY, SAVING, ERROR, DEFERRED }
internal data class ReaderRepairPreview(val page: Page, val image: Image)
internal data class ReaderPageReplacement(
    val alignment: ReaderPageAlignment,
    val variant: ChapterVariant,
    val page: Page,
    val headers: Map<String, String>,
    val preparedPage: Page,
)
internal data class PendingReaderRepairTarget(val pageIndex: Int, val environment: String)

internal data class ReaderRepairSelection(
    val primaryIndex: Int,
    val variant: ChapterVariant,
    val phase: ReaderRepairPhase = ReaderRepairPhase.DIRECTORY,
    val pages: List<Page> = emptyList(),
    val targetIndex: Int = 0,
    val headers: Map<String, String> = emptyMap(),
    val preview: ReaderRepairPreview? = null,
    val reason: String? = null,
    val reviewed: ReaderPageAlignment? = null,
    val environment: String = "",
    val pendingTarget: PendingReaderRepairTarget? = null,
    val estimateFromNearby: Boolean = false,
)
internal data class ReaderRepairState(
    val replacements: Map<Int, ReaderPageReplacement> = emptyMap(),
    val primaryReferences: Map<Int, Page> = emptyMap(),
    val selection: ReaderRepairSelection? = null,
    val busy: Boolean = false,
    val reason: String? = null,
    val switchReady: ReaderPageReplacement? = null,
    val nextFailure: Int? = null,
    val lastConfirmed: Int? = null,
    val undoing: Int? = null,
)

internal data class ReaderRepairRenderContext(
    val state: ReaderRepairState,
    val controller: ReaderPageRepairController,
    val onRescue: (Int, Boolean) -> Unit,
)
internal val LocalReaderPageRepair = staticCompositionLocalOf<ReaderRepairRenderContext?> { null }

/**
 * This owner has exactly the live reading session's lifetime. The application image loader and
 * repository still own bytes and manifests; this owner only prepares and applies explicit relations.
 */
internal class ReaderPageRepairController(
    private val context: PlatformContext,
    private val workId: String,
    private var chapter: Chapter,
    private val primaryPages: List<Page>,
    private val primaryHeaders: Map<String, String>,
    private val repository: MangaRepository,
    private val downloads: DownloadStore,
    private val scope: CoroutineScope,
    private var viewportWidth: Int,
    private var viewportHeight: Int,
    private val onManualResult: (ReaderCommandReceipt) -> Unit,
    private val isCurrent: () -> Boolean,
) {
    private val policy = ExperiencePolicyStore.get(context)
    private val store = ReaderPageRepairStore(context)
    // Normal chapter opens never need a digest of every page and header. Both consumers
    // run this lazy computation off the UI thread and share it for this immutable manifest.
    private val primaryManifest by lazy { readerManifestFingerprint(primaryPages) }
    private val primaryOwner = chapterSourceMangaId(workId, chapter)
    private val primaryEnvironment = environment(chapter.sourceId, primaryOwner, chapter.id, primaryHeaders).orEmpty()
    private val failureWindow = ReaderSourceFailureWindow()
    private val attempted = mutableSetOf<Int>()
    private val manuallyRepaired = mutableSetOf<Int>()
    private val leases = mutableMapOf<Int, () -> Unit>()
    private val mutableState = MutableStateFlow(ReaderRepairState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var revision = 0L
    private var lastSwitchAt: Long? = null
    private var closed = false
    private val foreground = MutableStateFlow(true)
    private val saving get() = mutableState.value.let { it.selection?.phase == ReaderRepairPhase.SAVING || it.undoing != null }
    private var selectionLease: (() -> Unit)? = null

    fun updatePresentation(updated: Chapter, width: Int, height: Int) {
        if (closed || updated.id != chapter.id || chapterSourceMangaId(workId, updated) != primaryOwner) return
        chapter = updated; viewportWidth = width; viewportHeight = height
    }

    private fun valid(): Boolean {
        if (closed || !isCurrent() || primaryEnvironment.isEmpty()) return false
        val headers = runCatching { repository.imageHeaders(primaryOwner, chapter.id) }.getOrNull() ?: return false
        return primaryEnvironment == environment(chapter.sourceId, primaryOwner, chapter.id, headers)
    }

    private fun environment(source: String, owner: String, chapterId: String, headers: Map<String, String>): String? = runCatching { repairDigest(buildString {
        append(source).append('\u0000').append(owner).append('\u0000').append(chapterId).append('\u0000')
        append(scriptSourceImageEpoch(context, source)).append('\u0000')
        append(DownloadRoutingStore.get(context).sourceSnapshot(source).identity()).append('\u0000')
        headers.entries.sortedBy { it.key.lowercase() }.forEach { (name, value) ->
            append(name.length).append(':').append(name.lowercase()).append(value.length).append(':').append(value)
        }
    }) }.getOrNull()

    fun close() {
        closed = true; revision++; job?.cancel(); leases.values.forEach { it() }; leases.clear()
        selectionLease?.invoke(); selectionLease = null
    }
    fun dismiss() {
        if (saving) return
        revision++; job?.cancel(); job = null
        mutableState.value = mutableState.value.copy(selection = null, busy = false)
    }
    fun selectionClosed() {
        if (mutableState.value.selection == null) { selectionLease?.invoke(); selectionLease = null }
    }
    fun setForeground(active: Boolean) {
        if (closed || foreground.value == active) return
        foreground.value = active
        if (active || saving) return
        revision++; job?.cancel(); job = null; attempted.clear()
        mutableState.value = mutableState.value.copy(busy = false, switchReady = null,
            selection = mutableState.value.selection?.let { selection ->
                if (selection.phase == ReaderRepairPhase.ERROR || selection.phase == ReaderRepairPhase.READY) selection
                else selection.copy(phase = ReaderRepairPhase.DEFERRED, reason = "准备已暂停，可重试")
            })
    }
    fun suspendAutomatic() {
        if (closed || saving || mutableState.value.selection != null) return
        revision++; job?.cancel(); job = null; attempted.clear()
        mutableState.value = mutableState.value.copy(busy = false, switchReady = null)
    }
    fun succeeded(index: Int) {
        failureWindow.succeeded(index); attempted.remove(index)
        val current = mutableState.value
        if (current.nextFailure == index && current.selection != null)
            mutableState.value = current.copy(nextFailure = failureWindow.nextFailure(current.selection.primaryIndex, current.replacements.keys))
        if (mutableState.value.switchReady?.alignment?.primaryIndex == index)
            mutableState.value = mutableState.value.copy(switchReady = null)
    }
    fun failed(index: Int) {
        if (index !in primaryPages.indices) return
        failureWindow.failed(index)
        val current = mutableState.value
        if (current.selection != null && current.nextFailure == null && index != current.selection.primaryIndex &&
            index !in current.replacements) mutableState.value = current.copy(nextFailure = index)
    }
    fun primaryResource(index: Int, native: Page, resource: Page) {
        if (valid() && primaryPages.getOrNull(index) == native && mutableState.value.primaryReferences[index] != resource)
            mutableState.value = mutableState.value.copy(primaryReferences = mutableState.value.primaryReferences + (index to resource))
    }

    /** A cache miss supplies no new evidence. When a different immutable manifest
     * is available, verify all pages off Main and recheck ownership on return. */
    private suspend fun targetCurrent(
        variant: ChapterVariant, expectedEnvironment: String, expectedManifest: String,
        reviewed: List<Page>? = null,
    ): Boolean {
        val owner = SourceKeys.manga(variant.sourceId, variant.mangaId)
        val id = variant.storageId
        val cached = repository.cachedPages(owner, id)
        if (cached != null && cached !== reviewed &&
            withContext(Dispatchers.Default) { readerManifestFingerprint(cached) } != expectedManifest) return false
        if (saving) foreground.first { it }
        if (!valid() || chapter.variants.none { it.storageId == id }) return false
        val latest = repository.cachedPages(owner, id)
        if (latest != null && latest !== cached && latest !== reviewed) return false
        val headers = runCatching { repository.imageHeaders(owner, id) }.getOrNull() ?: return false
        return expectedEnvironment == environment(variant.sourceId, owner, id, headers)
    }

    /** Verify a shared backup once per sample, even after many pages were repaired.
     * A comparison that finishes late cannot remove a newer manual replacement. */
    suspend fun inspectOwnership() {
        if (closed) return
        if (!valid()) {
            revision++; job?.cancel(); leases.values.forEach { it() }; leases.clear()
            selectionLease?.invoke(); selectionLease = null
            mutableState.value = ReaderRepairState(reason = "来源或目录已变化，请重新打开这一章")
            return
        }
        val observed = mutableState.value.replacements
        if (observed.isEmpty()) return
        val invalid = mutableSetOf<Int>()
        val groups = observed.entries.groupBy { (_, replacement) ->
            val a = replacement.alignment
            Triple(a.targetVariantId, a.targetEnvironment, a.targetManifest)
        }
        for ((key, entries) in groups) {
            if (!targetCurrent(entries.first().value.variant, key.second, key.third))
                entries.forEach { invalid += it.key }
        }
        if (closed || !valid()) return
        val current = mutableState.value
        val stale = invalid.filter { observed[it] === current.replacements[it] }
        if (stale.isNotEmpty()) {
            stale.forEach { leases.remove(it)?.invoke(); attempted.remove(it); manuallyRepaired.remove(it) }
            mutableState.value = current.copy(replacements = current.replacements - stale,
                switchReady = current.switchReady?.takeUnless { it.alignment.primaryIndex in stale },
                lastConfirmed = current.lastConfirmed?.takeUnless { it in stale },
                reason = "备用版本已更新，已恢复原页，请重新对齐")
        }
    }

    fun observeTransfer(replacement: ReaderPageReplacement): Flow<DownloadProgress?> =
        downloads.observePageTransfer(workId, replacement.variant.storageId, replacement.page.index, expectedPage = replacement.page)

    suspend fun resolveReplacement(replacement: ReaderPageReplacement, retry: Boolean, onBytes: ((Long) -> Unit)?): Page {
        check(valid()) { "阅读版本已变化，请重新打开这一章。" }
        val variant = replacement.variant
        val owner = SourceKeys.manga(variant.sourceId, variant.mangaId)
        check(replacement.alignment.targetEnvironment == environment(variant.sourceId, owner, variant.storageId,
            repository.imageHeaders(owner, variant.storageId))) { "备用来源已变化，请重新对齐。" }
        if (retry) invalidateScriptImage(owner, variant.storageId, replacement.page.sourceImageToken)
        val token = currentCoroutineContext()[ReaderPreparationWorkContext]?.work
        val local = if (retry) downloads.retryReaderPage(workId, variant.storageId, replacement.page)
            else downloads.resolveReaderPage(workId, variant.storageId, replacement.page)
        if (local.url.startsWith("file:")) return local
        val script = resolveScriptPage(context, owner, variant.storageId, local, work = token)
        val materialized = materializeScriptPage(context, owner, variant.storageId, script, onBytes = onBytes, work = token, retry = retry)
        return if (variant.sourceId == "jmcomic")
            materializeJmPage(context, owner, variant.storageId, materialized, onBytes = onBytes, retry = retry) ?: materialized
        else materialized
    }

    /** Automatic work is allowed only for an already confirmed exact relation. */
    fun recoverVisible(indices: List<Int>) {
        for (index in indices) {
            if (job?.isActive == true) return
            recover(index)
        }
    }

    fun recover(index: Int) {
        if (!valid() || index !in primaryPages.indices || !failureWindow.isFailed(index) ||
            mutableState.value.selection != null || job?.isActive == true ||
            chapter.variants.none { it.storageId != chapter.id }) return
        val settings = policy.state.value.recovery
        if (settings.sourceLocked || !settings.autoRepair && !failureWindow.shouldSwitch(index, settings)) return
        val existing = mutableState.value.replacements[index]
        if (existing != null) { offerSwitch(index, existing); return }
        if (!attempted.add(index)) return
        val generation = ++revision
        job = scope.launch {
            mutableState.value = mutableState.value.copy(busy = true, reason = null)
            try {
                val saved = withContext(Dispatchers.IO) { store.read(workId, chapter.id, index) }
                if (generation != revision || !valid() || !failureWindow.isFailed(index)) return@launch
                if (saved == null) {
                    mutableState.value = mutableState.value.copy(reason = "这页还未确认备用画面，可以手动对齐")
                    return@launch
                }
                val fingerprint = withContext(Dispatchers.Default) { primaryManifest }
                if (generation != revision || !valid() || !failureWindow.isFailed(index)) return@launch
                if (saved.workId != workId || saved.primaryChapterId != chapter.id || saved.primaryIndex != index ||
                    saved.primaryManifest != fingerprint || saved.primaryEnvironment != primaryEnvironment ||
                    saved.logicalChapterId != chapter.logicalId.ifBlank { chapter.id }) {
                    mutableState.value = mutableState.value.copy(reason = "原版本已变化，请重新对齐这一页")
                    return@launch
                }
                val variant = chapter.variants.firstOrNull { it.storageId == saved.targetVariantId } ?: return@launch
                val replacement = automaticRetry(generation) { retryImage ->
                    val pages = manifest(variant)
                    val owner = SourceKeys.manga(variant.sourceId, variant.mangaId)
                    val headers = repository.imageHeaders(owner, variant.storageId).toMap()
                    val backupFingerprint = withContext(Dispatchers.Default) { readerManifestFingerprint(pages) }
                    if (backupFingerprint != saved.targetManifest ||
                        environment(variant.sourceId, owner, variant.storageId, headers) != saved.targetEnvironment) {
                        mutableState.value = mutableState.value.copy(reason = "备用版本已变化，请重新对齐这一页")
                        return@automaticRetry null
                    }
                    val page = pages.getOrNull(saved.targetIndex) ?: return@automaticRetry null
                    val prepared = prepare(variant, page, headers, retryImage)
                    if (generation != revision || !failureWindow.isFailed(index)) return@automaticRetry null
                    // A successful original, undo or restore during a slow backup request wins.
                    val confirmed = withContext(Dispatchers.IO) { store.read(workId, saved.primaryChapterId, index) }
                    if (confirmed != saved || generation != revision || policy.state.value.recovery.sourceLocked)
                        return@automaticRetry null
                    if (!targetCurrent(variant, saved.targetEnvironment, saved.targetManifest, pages)) {
                        if (generation == revision) mutableState.value = mutableState.value.copy(reason = "备用目录已更新，请重新对齐这一页")
                        return@automaticRetry null
                    }
                    ReaderPageReplacement(saved, variant, page, headers, prepared.page)
                } ?: return@launch
                if (generation != revision || !valid() || !failureWindow.isFailed(index) ||
                    policy.state.value.recovery.sourceLocked) return@launch
                if (policy.state.value.recovery.autoRepair) applyReplacement(index, replacement)
                offerSwitch(index, replacement)
            } catch (timeout: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                if (generation == revision) mutableState.value = mutableState.value.copy(reason = "补页超时，可手动重试")
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Throwable) {
                if (generation == revision) mutableState.value = mutableState.value.copy(reason =
                    if (isReaderPrefetchFailure(failure)) "已对齐的备用页暂不可用" else "资源暂缓，可手动准备备用页")
            } finally {
                if (generation == revision) mutableState.value = mutableState.value.copy(busy = false)
            }
        }
    }

    private suspend fun <T> automaticRetry(generation: Long, block: suspend (Boolean) -> T): T {
        var retries = 0L
        var retryImage = false
        while (true) {
            try { return block(retryImage) }
            catch (timeout: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                if (retries >= policy.state.value.recovery.standbyRetryCount.toLong()) throw timeout
                retryImage = false
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (retries >= policy.state.value.recovery.standbyRetryCount.toLong() ||
                    !isReaderPrefetchFailure(failure) && failure !is PrefetchImageInactivityException &&
                    failure !is ExperienceAdmissionDeferred) throw failure
                retryImage = isReaderPrefetchFailure(failure)
            }
            if (generation != revision || !valid() || policy.state.value.recovery.sourceLocked)
                throw CancellationException("单页补图意图已结束")
            retries++
            mutableState.value = mutableState.value.copy(reason = "已对齐备用页等待重试 · $retries")
            delay(policy.state.value.recovery.standbyRetryDelaySeconds.coerceAtLeast(0).toLong() * 1000L)
        }
    }

    fun select(index: Int, variant: ChapterVariant) = select(index, variant, forceRefresh = false, preferredTarget = null)

    private fun select(index: Int, variant: ChapterVariant, forceRefresh: Boolean,
        preferredTarget: Int?, requiredTargetEnvironment: String? = null, lastConfirmed: Int? = null) {
        if (saving || !valid() || index !in primaryPages.indices || chapter.variants.none { it.storageId == variant.storageId }) return
        val generation = ++revision
        job?.cancel()
        selectionLease?.invoke()
        val owner = SourceKeys.manga(variant.sourceId, variant.mangaId)
        selectionLease = StorageCacheStore.get(context).protectReading(workId, variant.storageId, owner)
        val pending = preferredTarget?.let { target ->
            runCatching {
                environment(variant.sourceId, owner, variant.storageId, repository.imageHeaders(owner, variant.storageId))
            }.getOrNull()?.takeIf { requiredTargetEnvironment == null || it == requiredTargetEnvironment }
                ?.let { PendingReaderRepairTarget(target, it) }
        }
        mutableState.value = mutableState.value.copy(
            selection = ReaderRepairSelection(index, variant, pendingTarget = pending), busy = false, reason = null,
            nextFailure = failureWindow.nextFailure(index, mutableState.value.replacements.keys), switchReady = null,
            lastConfirmed = lastConfirmed ?: mutableState.value.takeIf { it.selection?.primaryIndex == index }?.lastConfirmed)
        job = scope.launch {
            try {
                val nearby = withContext(Dispatchers.IO) { store.readNearby(workId, chapter.id, index) }
                val saved = nearby[index]
                val pages = manifest(variant, forceRefresh)
                require(pages.isNotEmpty()) { "这一版本没有返回图片" }
                val headers = repository.imageHeaders(owner, variant.storageId).toMap()
                if (generation != revision || !valid()) return@launch
                val resolvedEnvironment = requireNotNull(environment(variant.sourceId, owner, variant.storageId, headers)) { "线路配置不可用" }
                // Check again after the network refresh. Only the new carry-over is pinned;
                // the ordinary first retry still handles the page of its loaded selection.
                val retainedTarget = preferredTarget?.takeIf {
                    requiredTargetEnvironment == null || pending?.environment == resolvedEnvironment
                }
                val logical = chapter.logicalId.ifBlank { chapter.id }
                val compatible = if (nearby.isEmpty() || retainedTarget != null) emptyMap() else withContext(Dispatchers.Default) {
                    val backup = readerManifestFingerprint(pages)
                    nearby.filterValues {
                        it.logicalChapterId == logical && it.primaryEnvironment == primaryEnvironment &&
                            it.targetVariantId == variant.storageId && it.targetEnvironment == resolvedEnvironment &&
                            it.primaryManifest == primaryManifest && it.targetManifest == backup && it.targetIndex in pages.indices
                    }
                }
                if (generation != revision || !valid()) return@launch
                // A pair of consistent, bracketing anchors can seed the comparison. A cover,
                // extra ad or conflicting offset falls back to the ordinary proportional estimate.
                val estimate = if (index !in compatible && compatible.keys.any { it < index } &&
                    compatible.keys.any { it > index }) compatible.values.map { it.targetIndex - it.primaryIndex }
                    .distinct().singleOrNull()?.let { index + it }?.takeIf { it in pages.indices } else null
                val target = retainedTarget?.coerceIn(pages.indices) ?: compatible[index]?.targetIndex
                    ?: estimate ?: approximateReaderPage(index, primaryPages.size, pages.size)
                mutableState.value = mutableState.value.copy(selection = ReaderRepairSelection(index, variant,
                    ReaderRepairPhase.IMAGE, pages, target, headers, reviewed = saved,
                    environment = resolvedEnvironment, estimateFromNearby = estimate != null))
                loadSelection(generation, retryImage = forceRefresh)
            } catch (timeout: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive(); selectionFailure(generation, "备用目录准备超时", false)
            } catch (cancel: CancellationException) {
                currentCoroutineContext().ensureActive()
                selectionFailure(generation, "备用目录请求已中断，请重新读取", false)
            } catch (failure: Throwable) { selectionFailure(generation, readerPrefetchErrorLabel(failure), !isReaderPrefetchFailure(failure)) }
        }
    }

    fun retrySelection() {
        val selection = mutableState.value.selection ?: return
        // Another failed directory refresh should not lose the already chosen backup page.
        val loadedTarget = selection.targetIndex.takeIf { selection.pages.isNotEmpty() }
        val pendingTarget = selection.pendingTarget.takeIf { loadedTarget == null }
        select(selection.primaryIndex, selection.variant, forceRefresh = true,
            preferredTarget = loadedTarget ?: pendingTarget?.pageIndex, requiredTargetEnvironment = pendingTarget?.environment)
    }

    fun moveTo(index: Int) {
        val selection = mutableState.value.selection ?: return
        if (saving || selection.pages.isEmpty() || !valid()) return
        val target = index.coerceIn(selection.pages.indices)
        val generation = ++revision
        job?.cancel()
        mutableState.value = mutableState.value.copy(selection = selection.copy(targetIndex = target,
            estimateFromNearby = selection.estimateFromNearby && target == selection.targetIndex,
            preview = null, phase = ReaderRepairPhase.IMAGE, reason = null))
        job = scope.launch { loadSelection(generation, retryImage = target == selection.targetIndex && selection.phase == ReaderRepairPhase.ERROR) }
    }

    private suspend fun loadSelection(generation: Long, retryImage: Boolean = false) {
        val selection = mutableState.value.selection ?: return
        try {
            val prepared = prepare(selection.variant, selection.pages[selection.targetIndex], selection.headers, retryImage)
            if (generation == revision && valid()) mutableState.value = mutableState.value.copy(
                selection = selection.copy(preview = prepared, phase = ReaderRepairPhase.READY))
        } catch (timeout: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive(); selectionFailure(generation, "备用页准备超时", false)
        } catch (cancel: CancellationException) {
            currentCoroutineContext().ensureActive()
            selectionFailure(generation, "备用图片请求已中断，请重新读取", false)
        } catch (failure: Throwable) { selectionFailure(generation, readerPrefetchErrorLabel(failure), !isReaderPrefetchFailure(failure)) }
    }

    private fun selectionFailure(generation: Long, reason: String, deferred: Boolean) {
        if (generation != revision || !valid()) return
        mutableState.value = mutableState.value.copy(selection = mutableState.value.selection?.copy(
            phase = if (deferred) ReaderRepairPhase.DEFERRED else ReaderRepairPhase.ERROR, reason = reason))
    }

    /** A storage commit is synchronous once admitted. A temporary pause waits for
     * foreground ownership instead of dropping the result of a completed write. */
    private suspend fun ownsCommit(generation: Long): Boolean {
        foreground.first { it }
        if (generation != revision || closed || !saving) return false
        if (valid()) return true
        inspectOwnership()
        return false
    }

    /** The user confirms only this artwork pair. Neighbouring page numbers are never inferred. */
    fun confirm(selection: ReaderRepairSelection, reviewNext: Int? = null) {
        if (mutableState.value.selection !== selection) return
        if (reviewNext != null && mutableState.value.nextFailure != reviewNext) return
        val prepared = selection.preview ?: return
        if (saving || selection.phase != ReaderRepairPhase.READY || !valid()) return
        val generation = ++revision
        job?.cancel()
        mutableState.value = mutableState.value.copy(selection = selection.copy(phase = ReaderRepairPhase.SAVING))
        job = scope.launch {
            try {
                val (original, backup) = withContext(Dispatchers.Default) {
                    primaryManifest to readerManifestFingerprint(selection.pages)
                }
                if (!ownsCommit(generation)) return@launch
                check(targetCurrent(selection.variant, selection.environment, backup, selection.pages)) {
                    "备用版本或线路已变化，请重试并重新核对。"
                }
                if (!ownsCommit(generation)) return@launch
                val candidate = ReaderPageAlignment(workId, chapter.logicalId.ifBlank { chapter.id }, chapter.id,
                    original, primaryEnvironment, selection.primaryIndex, selection.variant.storageId, backup,
                    selection.environment, selection.targetIndex)
                val saved = withContext(Dispatchers.IO) { store.save(candidate, selection.reviewed) }
                if (!ownsCommit(generation)) return@launch
                val persisted = withContext(Dispatchers.IO) {
                    store.read(workId, saved.primaryChapterId, saved.primaryIndex)
                }
                if (!ownsCommit(generation)) return@launch
                check(persisted == saved) { "已保存的对齐刚刚发生变化，请重新核对。" }
                check(targetCurrent(selection.variant, selection.environment, backup, selection.pages)) {
                    "已记录本次对齐，备用来源已变化，暂不替换原页"
                }
                if (!ownsCommit(generation)) return@launch
                applyReplacement(selection.primaryIndex, ReaderPageReplacement(saved, selection.variant,
                    selection.pages[selection.targetIndex], selection.headers, prepared.page))
                manuallyRepaired += selection.primaryIndex
                selectionLease?.invoke(); selectionLease = null
                mutableState.value = mutableState.value.copy(selection = null, reason = null, nextFailure = null, lastConfirmed = null)
                // Never silently advance to a different page. The exact offered failure must
                // still be outstanding after the disk write. A new pair needs a fresh review.
                if (reviewNext != null && reviewNext != selection.primaryIndex && failureWindow.isFailed(reviewNext) &&
                    reviewNext !in mutableState.value.replacements && foreground.value) {
                    job = null
                    select(reviewNext, selection.variant, forceRefresh = false, preferredTarget = null,
                        lastConfirmed = selection.primaryIndex)
                    if (mutableState.value.selection != null) return@launch
                }
                onManualResult(ReaderCommandReceipt(ReaderCommandKind.REPAIR,
                    "已替换第 ${selection.primaryIndex + 1} 页 · ${selection.variant.sourceName.ifBlank { selection.variant.sourceId }}"))
            } catch (cancel: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (ownsCommit(generation)) selectionFailure(generation, "保存中断，请重试并核对当前记录", false)
            } catch (failure: Exception) {
                if (ownsCommit(generation)) selectionFailure(generation, failure.message ?: "对齐未能保存", false)
            }
        }
    }

    fun undo(index: Int) {
        if (saving || !valid()) return
        val before = mutableState.value
        if (before.selection != null && before.selection.primaryIndex != index) return
        val replacement = before.replacements[index] ?: return
        val generation = ++revision
        job?.cancel()
        // Protect the same compare-and-remove operation while a dialog is present and
        // when undo came directly from the page. No automatic switch may race it.
        mutableState.value = before.copy(undoing = index, busy = true, switchReady = null, reason = null)
        job = scope.launch {
            try {
                check(withContext(Dispatchers.IO) { store.remove(replacement.alignment) }) { "对齐已被更新，请重新打开。" }
                if (!ownsCommit(generation)) return@launch
                leases.remove(index)?.invoke()
                manuallyRepaired.remove(index)
                attempted.remove(index)
                val current = mutableState.value
                mutableState.value = current.copy(replacements = current.replacements - index, undoing = null, busy = false,
                    selection = null, switchReady = null, reason = null, nextFailure = null, lastConfirmed = null)
                onManualResult(ReaderCommandReceipt(ReaderCommandKind.REPAIR, "已撤回第 ${index + 1} 页的替换"))
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (!ownsCommit(generation)) return@launch
                val reason = if (failure is CancellationException) "撤回中断，请重新核对本页" else failure.message ?: "暂未撤回本页替换"
                val current = mutableState.value
                mutableState.value = current.copy(undoing = null, busy = false, reason = reason,
                    selection = current.selection?.copy(phase = ReaderRepairPhase.ERROR, reason = reason))
                if (current.selection == null) onManualResult(ReaderCommandReceipt(ReaderCommandKind.ISSUE, reason))
            }
        }
    }

    suspend fun consumeSwitch(index: Int): ReaderPageReplacement? {
        val ready = mutableState.value.switchReady ?: return null
        if (ready.alignment.primaryIndex != index) return null
        val current = targetCurrent(ready.variant, ready.alignment.targetEnvironment, ready.alignment.targetManifest)
        if (mutableState.value.switchReady !== ready) return null
        val validTarget = current && failureWindow.shouldSwitch(index, policy.state.value.recovery)
        mutableState.value = mutableState.value.copy(switchReady = null,
            reason = if (validTarget) mutableState.value.reason else "备用版本或线路已变化，请重新对齐")
        if (!validTarget) return null
        lastSwitchAt = monotonicTimeMillis()
        return ready
    }
    private fun offerSwitch(index: Int, replacement: ReaderPageReplacement) {
        val config = policy.state.value.recovery
        if (index in manuallyRepaired || !failureWindow.shouldSwitch(index, config)) return
        if (lastSwitchAt?.let { monotonicTimeMillis() - it < config.switchCooldownSeconds.coerceAtLeast(0).toLong() * 1000L } == true) return
        mutableState.value = mutableState.value.copy(switchReady = replacement)
    }

    private fun applyReplacement(index: Int, replacement: ReaderPageReplacement) {
        leases.remove(index)?.invoke()
        leases[index] = StorageCacheStore.get(context).protectReading(workId, replacement.variant.storageId,
            SourceKeys.manga(replacement.variant.sourceId, replacement.variant.mangaId))
        mutableState.value = mutableState.value.copy(replacements = mutableState.value.replacements + (index to replacement), reason = null)
    }

    private suspend fun manifest(variant: ChapterVariant, forceRefresh: Boolean = false): List<Page> = withTimeout(
        policy.state.value.recovery.manifestTimeoutSeconds.coerceAtLeast(1).toLong() * 1000L) {
        val owner = SourceKeys.manga(variant.sourceId, variant.mangaId)
        check(chapter.variants.any { it.storageId == variant.storageId }) { "备用章节已变化，请重新选择。" }
        (if (forceRefresh) null else repository.cachedPages(owner, variant.storageId)) ?: policy.withResolveAdmission({ true }) {
            policy.withImageAdmission(reader = true, source = variant.sourceId) {
                foregroundRequest("准备单页对齐") { repository.pages(owner, variant.storageId, forceRefresh = forceRefresh) }
            }
        }
    }

    private suspend fun prepare(variant: ChapterVariant, page: Page, headers: Map<String, String>, retry: Boolean = false): ReaderRepairPreview {
        val owner = SourceKeys.manga(variant.sourceId, variant.mangaId)
        val expected = environment(variant.sourceId, owner, variant.storageId, headers)
        var image: Image? = null
        val prepared = prepareReaderSourcePage(context, workId, variant, page, headers, downloads,
            viewportWidth, viewportHeight, retry = retry, onPreview = { image = it })
        currentCoroutineContext().ensureActive()
        check(valid() && chapter.variants.any { it.storageId == variant.storageId } &&
            expected == environment(variant.sourceId, owner, variant.storageId,
            repository.imageHeaders(owner, variant.storageId))) { "来源、线路或阅读位置已变化。" }
        return ReaderRepairPreview(prepared, requireNotNull(image) { "备用图片尚不可读" })
    }
}
