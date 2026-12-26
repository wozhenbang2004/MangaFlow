package dev.mangaflow.reader

import androidx.compose.runtime.staticCompositionLocalOf
import dev.mangaflow.experience.AdmissionWaitReason
import dev.mangaflow.experience.PrefetchStage
import dev.mangaflow.experience.PrefetchWorkSnapshot
import dev.mangaflow.storage.DownloadPhase
import dev.mangaflow.storage.DownloadProgress
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.storage.StorageLock
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import dev.mangaflow.experience.PrefetchWork

internal enum class ReaderPreparationPhase { QUEUED, ACTIVE, COMPLETE, DEFERRED, FAILED, SKIPPED }
internal enum class ReaderPreparationRole { VISIBLE, AHEAD, BEHIND, NEARBY }
internal data class ReaderPreparationStep(val phase: ReaderPreparationPhase = ReaderPreparationPhase.SKIPPED,
    val reason: String? = null)
internal data class ReaderPreparationCounts(val queued: Int = 0, val active: Int = 0, val complete: Int = 0,
    val deferred: Int = 0, val failed: Int = 0)
internal data class ReaderPreparationPage(
    val pageIndex: Int, val role: ReaderPreparationRole,
    val resolve: ReaderPreparationStep = ReaderPreparationStep(),
    val original: ReaderPreparationStep = ReaderPreparationStep(),
    val decode: ReaderPreparationStep = ReaderPreparationStep(),
    val originalPresent: Boolean? = null, val previewResident: Boolean? = null,
    val originalBytes: Long? = null, val inspectedAt: Long? = null, val freshUntil: Long? = null,
    val previewInspectedAt: Long? = null, val previewFreshUntil: Long? = null,
    val receivedBytes: Long = 0L, val expectedBytes: Long? = null,
    val promoted: Boolean = false, val joining: Boolean = false,
)
/** Session-local diagnostics contain only counts, revisions and monotonic durations. */
internal data class ReaderObservationScan(
    val round: Long, val startWindow: Long, val endWindow: Long,
    val candidates: Int, val inspected: Int = 0, val elapsedMillis: Long = 0L,
    val interrupted: Boolean = false,
)
internal data class ReaderObservationDiagnostics(
    val unobserved: Int = 0, val expired: Int = 0, val uncertain: Int = 0,
    val absent: Int = 0, val present: Int = 0,
    val scanning: ReaderObservationScan? = null, val recentScans: List<ReaderObservationScan> = emptyList(),
)
internal data class ReaderPreparationState(
    val sourceId: String = "", val pageCount: Int = 0, val firstVisible: Int = 0, val lastVisible: Int = -1,
    val direction: Int = 1, val windowRevision: Long = 0L, val active: Boolean = false,
    val pauseReason: String? = null, val pages: List<ReaderPreparationPage> = emptyList(),
    val observations: ReaderObservationDiagnostics = ReaderObservationDiagnostics(),
    val windowBytesUsed: Long? = null, val windowBytesLimit: Long? = null,
) {
    val aheadTarget get() = pages.count { it.role == ReaderPreparationRole.AHEAD }
    val behindTarget get() = pages.count { it.role == ReaderPreparationRole.BEHIND }
    val aheadReady get() = pages.count { it.role == ReaderPreparationRole.AHEAD && it.originalPresent == true }
    val behindReady get() = pages.count { it.role == ReaderPreparationRole.BEHIND && it.originalPresent == true }
    private fun count(select: (ReaderPreparationPage) -> ReaderPreparationStep): ReaderPreparationCounts {
        var queued = 0
        var active = 0
        var complete = 0
        var deferred = 0
        var failed = 0
        for (page in pages) {
            when (select(page).phase) {
                ReaderPreparationPhase.QUEUED -> queued++
                ReaderPreparationPhase.ACTIVE -> active++
                ReaderPreparationPhase.COMPLETE -> complete++
                ReaderPreparationPhase.DEFERRED -> deferred++
                ReaderPreparationPhase.FAILED -> failed++
                ReaderPreparationPhase.SKIPPED -> Unit
            }
        }
        return ReaderPreparationCounts(queued, active, complete, deferred, failed)
    }
    val resolving get() = count { it.resolve }
    val originals get() = count { it.original }
    val decoding get() = count { it.decode }
}

/** One selected chapter's live window, never an application-wide hit/transfer counter. */
internal class ReaderPreparationTracker(private val sourceId: String, private val pageCount: Int) {
    private val lock = StorageLock()
    private var next = 0L
    private var owner: Any? = null
    private var snapshot = ReaderPreparationState(sourceId, pageCount)
    private val rows = mutableMapOf<Int, ReaderPreparationPage>()
    // Only window() changes membership. Transfer and decoder callbacks update existing rows.
    private var orderedPages = emptyList<Int>()
    private val tickets = mutableMapOf<Pair<Int, PrefetchStage>, Long>()
    private val activeTickets = mutableSetOf<Long>()
    private val ticketOwners = mutableMapOf<Long, Any?>()
    private var scanRound = 0L
    private var scanStartedAt = 0L
    private var scanning: ReaderObservationScan? = null
    private var recentScans = emptyList<ReaderObservationScan>()
    private var sampleChanged = false
    private var firstExpiry = Long.MAX_VALUE
    private val mutableState = MutableStateFlow(snapshot)
    val state = mutableState.asStateFlow()

    // The chapter owns only keys of real decodes. A hover may use one still-resident
    // image. It must never resolve a URL, warm a second cache, or retain a bitmap.
    private val decodedPreviews = linkedMapOf<Int, coil3.memory.MemoryCache.Key>()

    fun decodedPreview(index: Int) = synchronized(lock) { decodedPreviews[index] }

    fun recordPreview(index: Int, key: coil3.memory.MemoryCache.Key?) {
        if (index !in 0 until pageCount) return
        synchronized(lock) {
            decodedPreviews.remove(index)
            if (key != null) {
                if (decodedPreviews.size >= 96) decodedPreviews.remove(decodedPreviews.keys.first())
                decodedPreviews[index] = key
            }
        }
    }

    private var activeNetwork: Set<Int>? = null
    private var activeDecode: Set<Int>? = null
    private var activeAhead: List<Int>? = null
    private var activeBehind: List<Int>? = null
    private var activeNearby: Set<Int>? = null

    fun window(owner: Any, first: Int, last: Int, direction: Int, ahead: List<Int>, behind: List<Int>,
        network: Set<Int>, decoded: Set<Int>, nearby: Set<Int>, active: Boolean, reason: String?,
        windowBytesUsed: Long? = null, windowBytesLimit: Long? = null) = synchronized(lock) {
        // Immutable lists and sets are shared by one cursor plan. Transfer events
        // update their own rows, so there is no reason to reclassify every page.
        if (this.owner === owner && activeNetwork === network && activeDecode === decoded &&
            activeAhead === ahead && activeBehind === behind && activeNearby === nearby &&
            snapshot.firstVisible == first && snapshot.lastVisible == last &&
            snapshot.direction == direction && snapshot.active == active) {
            if (snapshot.windowBytesUsed != windowBytesUsed || snapshot.windowBytesLimit != windowBytesLimit ||
                snapshot.pauseReason != reason) {
                snapshot = snapshot.copy(windowBytesUsed = windowBytesUsed, windowBytesLimit = windowBytesLimit,
                    pauseReason = reason)
                sampleChanged = true
            }
            return@synchronized
        }
        activeNetwork = network
        activeDecode = decoded
        activeAhead = ahead
        activeBehind = behind
        activeNearby = nearby
        if (this.owner !== owner) finishScanLocked(interrupted = true)
        this.owner = owner
        val roles = linkedMapOf<Int, ReaderPreparationRole>()
        (first..last).filter { it in 0 until pageCount }.forEach { roles[it] = ReaderPreparationRole.VISIBLE }
        ahead.forEach { roles[it] = ReaderPreparationRole.AHEAD }; behind.forEach { roles[it] = ReaderPreparationRole.BEHIND }
        // Decode-only neighbours are observable without inflating original-window readiness.
        nearby.filter { it in 0 until pageCount && it !in roles }.forEach { roles[it] = ReaderPreparationRole.NEARBY }
        if (rows.keys != roles.keys) {
            rows.keys.retainAll(roles.keys)
            orderedPages = roles.keys.sorted()
        }
        tickets.filterKeys { it.first !in roles }.values.forEach { activeTickets.remove(it); ticketOwners.remove(it) }
        tickets.keys.removeAll { it.first !in roles }
        roles.forEach { (index, role) ->
            val previous = rows[index] ?: ReaderPreparationPage(index, role)
            fun requested(step: ReaderPreparationStep, wanted: Boolean) = when {
                !wanted && role != ReaderPreparationRole.VISIBLE && step.phase != ReaderPreparationPhase.COMPLETE ->
                    ReaderPreparationStep()
                wanted && step.phase == ReaderPreparationPhase.SKIPPED -> ReaderPreparationStep(ReaderPreparationPhase.QUEUED)
                else -> step
            }
            val resolve = requested(previous.resolve, index in network || index in decoded)
            val original = requested(previous.original, index in network)
            val decode = requested(previous.decode, index in decoded)
            val promoted = role == ReaderPreparationRole.VISIBLE && active
            rows[index] = if (previous.role == role && previous.resolve == resolve && previous.original == original &&
                previous.decode == decode && previous.promoted == promoted) previous
            else previous.copy(role = role, resolve = resolve, original = original, decode = decode, promoted = promoted)
        }
        val changed = snapshot.firstVisible != first || snapshot.lastVisible != last ||
            snapshot.direction != direction || snapshot.pages.size != roles.size ||
            snapshot.pages.any { roles[it.pageIndex] != it.role }
        snapshot = snapshot.copy(firstVisible = first, lastVisible = last, direction = direction,
            windowRevision = snapshot.windowRevision + if (changed) 1 else 0, active = active, pauseReason = reason,
            windowBytesUsed = windowBytesUsed, windowBytesLimit = windowBytesLimit)
        publishLocked()
    }
    /** Resolution already supplied a local original, so no transfer will be queued.
     * Cache presence/bytes still come from artifact inspection, not this task outcome. */
    fun localOriginal(index: Int, owner: Any) = synchronized(lock) {
        if (this.owner !== owner || tickets[index to PrefetchStage.DOWNLOADING]?.let { it in activeTickets } == true)
            return@synchronized
        updateStep(index, PrefetchStage.DOWNLOADING,
            ReaderPreparationStep(ReaderPreparationPhase.COMPLETE, "复用本地原图，无需网络请求"))
        publishLocked()
    }
    fun missingOriginal(index: Int, owner: Any, retry: Boolean) = synchronized(lock) {
        if (this.owner !== owner || tickets[index to PrefetchStage.DOWNLOADING]?.let { it in activeTickets } == true)
            return@synchronized
        updateStep(index, PrefetchStage.DOWNLOADING, if (retry)
            ReaderPreparationStep(ReaderPreparationPhase.QUEUED, "原图已不在缓存，重新准备本页")
        else ReaderPreparationStep(ReaderPreparationPhase.DEFERRED, "原图未能留在缓存，翻到本页时读取"))
        publishLocked()
    }
    fun close(owner: Any) = synchronized(lock) {
        // A layout/window effect can restart while the same visible image keeps transferring.
        // Retire that effect's work only; the foreground attempt owns its own ticket lifetime.
        val owned = ticketOwners.filterValues { it === owner }.keys.toSet()
        activeTickets.removeAll(owned)
        owned.forEach { ticketOwners.remove(it) }
        tickets.entries.removeAll { it.value in owned }
        if (this.owner === owner) {
            finishScanLocked(interrupted = true)
            this.owner = null
            activeNetwork = null
            activeDecode = null
            activeAhead = null
            activeBehind = null
            activeNearby = null
            // Layout effects can restart without changing this tracker's exact chapter,
            // page list or headers. Keep only their still-expiring artifact observations;
            // retiring a job must not erase a separately verified cached original.
            rows.toMap().forEach { (index, row) ->
                fun retained(stage: PrefetchStage, step: ReaderPreparationStep) =
                    if (tickets[index to stage]?.let { it in activeTickets } == true) step else ReaderPreparationStep()
                rows[index] = row.copy(resolve = retained(PrefetchStage.RESOLVING, row.resolve),
                    original = retained(PrefetchStage.DOWNLOADING, row.original),
                    decode = retained(PrefetchStage.CHECKING, row.decode))
            }
            snapshot = snapshot.copy(active = false, windowBytesUsed = null, windowBytesLimit = null)
            publishLocked()
        }
    }
    fun begin(index: Int, stage: PrefetchStage, owner: Any? = null): Long = synchronized(lock) {
        val id = ++next
        activeTickets += id
        ticketOwners[id] = owner
        val previous = tickets.put(index to stage, id)
        if (previous != null && previous !in tickets.values) { activeTickets.remove(previous); ticketOwners.remove(previous) }
        updateStep(index, stage, ReaderPreparationStep(ReaderPreparationPhase.QUEUED))
        id
    }
    fun observe(index: Int, ticket: Long, value: PrefetchWorkSnapshot) = synchronized(lock) {
        if (ticket !in activeTickets || value.stage == PrefetchStage.QUEUED || index !in rows) return@synchronized
        val key = index to value.stage
        if ((tickets[key] ?: Long.MIN_VALUE) > ticket) return@synchronized
        // A terminal foreground callback knows why a request stopped. The sampler's
        // settled-failure transport summary cannot replace that diagnosis with
        // a generic deferred state. A new active attempt or a newer ticket may proceed.
        if (tickets[key] == ticket && value.settled && value.succeeded != true) {
            val row = rows[index]
            val previous = when (value.stage) {
                PrefetchStage.RESOLVING -> row?.resolve
                PrefetchStage.DOWNLOADING -> row?.original
                PrefetchStage.CHECKING -> row?.decode
                else -> null
            }
            if (previous?.reason != null && previous.phase in setOf(
                    ReaderPreparationPhase.FAILED, ReaderPreparationPhase.DEFERRED)) return@synchronized
        }
        tickets[key] = ticket
        val phase = when {
            value.settled && value.succeeded == true -> ReaderPreparationPhase.COMPLETE
            value.settled -> ReaderPreparationPhase.DEFERRED
            value.admitted -> ReaderPreparationPhase.ACTIVE
            else -> ReaderPreparationPhase.QUEUED
        }
        if (updateStep(index, value.stage, ReaderPreparationStep(phase, value.wait?.reason?.let(::preparationWaitLabel))))
            publishLocked()
    }
    fun end(index: Int, ticket: Long, stage: PrefetchStage, phase: ReaderPreparationPhase,
        reason: String? = null) = synchronized(lock) {
        if (ticket in activeTickets && (tickets[index to stage] ?: Long.MIN_VALUE) <= ticket) {
            tickets[index to stage] = ticket
            val result = ReaderPreparationStep(phase, reason)
            updateStep(index, stage, result)
            // A source may restore its original under CHECKING on this same request.
            // Keep an independent preview's ticket and any more specific stage outcome.
            if (stage == PrefetchStage.DOWNLOADING && reason != null &&
                (phase == ReaderPreparationPhase.DEFERRED || phase == ReaderPreparationPhase.FAILED) &&
                tickets[index to PrefetchStage.CHECKING] == ticket) {
                val decode = rows[index]?.decode
                if (decode?.phase == ReaderPreparationPhase.DEFERRED && decode.reason == null)
                    updateStep(index, PrefetchStage.CHECKING, result)
            }
            publishLocked()
        }
    }
    fun finish(ticket: Long) = synchronized(lock) { activeTickets.remove(ticket); ticketOwners.remove(ticket) }
    fun retire(index: Int) = synchronized(lock) {
        tickets.filterKeys { it.first == index }.values.forEach { activeTickets.remove(it); ticketOwners.remove(it) }
        tickets.keys.removeAll { it.first == index }
    }
    /** Layout sizes changed, not original identity or the time of its last verification. */
    fun invalidateLayoutPreviews(retiredChecks: Set<Long>) = synchronized(lock) {
        activeDecode = null
        rows.toMap().forEach { (index, row) ->
            val key = index to PrefetchStage.CHECKING
            val ticket = tickets[key]
            // CHECKING also describes source-native original materialization (for
            // example JM descrambling), not just viewport-sized preview checks. Only
            // retire the exact preview tickets cancelled by the layout host. Independent
            // original/foreground work retains its real stage, even outside visibility.
            val independent = ticket != null && ticket !in retiredChecks
            if (!independent) {
                tickets.remove(key)?.let { activeTickets.remove(it); ticketOwners.remove(it) }
            }
            rows[index] = row.copy(previewResident = null, previewInspectedAt = null, previewFreshUntil = null,
                decode = if (independent) row.decode else ReaderPreparationStep())
        }
        publishLocked()
    }
    fun transfer(index: Int, ticket: Long, value: PrefetchWorkSnapshot) = synchronized(lock) {
        if (value.stage != PrefetchStage.DOWNLOADING || ticket !in activeTickets ||
            tickets[index to PrefetchStage.DOWNLOADING] != ticket) return@synchronized
        recordBytes(index, value.receivedBytes, value.expectedBytes)
    }
    /** This flow is already pinned by DownloadStore to the visible page's exact transfer. */
    fun download(index: Int, ticket: Long, progress: DownloadProgress) = synchronized(lock) {
        if (ticket !in activeTickets || (tickets[index to PrefetchStage.DOWNLOADING] ?: Long.MIN_VALUE) > ticket) return@synchronized
        tickets[index to PrefetchStage.DOWNLOADING] = ticket
        val phase = when (progress.phase) {
            DownloadPhase.CONNECTING, DownloadPhase.FIRST_BYTE_WAIT, DownloadPhase.TRANSFERRING -> ReaderPreparationPhase.ACTIVE
            DownloadPhase.COMPLETED -> ReaderPreparationPhase.COMPLETE
            DownloadPhase.FAILED -> ReaderPreparationPhase.FAILED
            DownloadPhase.PAUSED, DownloadPhase.WAITING -> ReaderPreparationPhase.DEFERRED
            else -> ReaderPreparationPhase.QUEUED
        }
        updateStep(index, PrefetchStage.DOWNLOADING, ReaderPreparationStep(phase,
            progress.waitingReason?.label ?: when (progress.phase) {
                DownloadPhase.VERIFYING -> "原图正在验证"; DownloadPhase.COMMITTING -> "原图正在保存"; else -> null
            }))
        recordBytes(index, progress.transferredBytes, progress.expectedBytes.takeIf { progress.receivedBytes == progress.transferredBytes })
    }
    fun handoff(index: Int, joining: Boolean) = synchronized(lock) {
        val row = rows[index] ?: return@synchronized
        if (row.joining != joining) {
            rows[index] = row.copy(joining = joining)
            publishLocked()
        }
    }
    fun artifact(index: Int, original: Boolean?, bytes: Long?, preview: Boolean?,
        freshnessMillis: Long = 4_000L, owner: Any? = null,
        startedAt: Long = monotonicTimeMillis(),
    ) = synchronized(lock) {
        if (owner != null && this.owner !== owner) return@synchronized
        val now = monotonicTimeMillis()
        val previous = rows[index] ?: return@synchronized
        val originalNew = startedAt >= (previous.inspectedAt ?: Long.MIN_VALUE) &&
            (original != null || previous.originalPresent == null || now > (previous.freshUntil ?: Long.MIN_VALUE))
        val previewNew = preview != null && startedAt >= (previous.previewInspectedAt ?: Long.MIN_VALUE)
        val withOriginal = if (originalNew) previous.copy(originalPresent = original, originalBytes = bytes,
            inspectedAt = startedAt, freshUntil = now + freshnessMillis) else previous
        val next = if (previewNew) withOriginal.copy(previewResident = preview,
            previewInspectedAt = startedAt, previewFreshUntil = now + freshnessMillis) else withOriginal
        if (next != previous) { rows[index] = next; sampleChanged = true }
    }
    fun beginObservationScan(owner: Any, candidates: Int): Long? = synchronized(lock) {
        if (this.owner !== owner) return@synchronized null
        finishScanLocked(interrupted = true)
        scanStartedAt = monotonicTimeMillis()
        scanning = ReaderObservationScan(++scanRound, snapshot.windowRevision, snapshot.windowRevision, candidates)
        publishLocked()
        scanRound
    }
    fun inspectedObservation(owner: Any, round: Long?) = synchronized(lock) {
        if (this.owner === owner && round != null && scanning?.round == round)
            scanning = scanning?.let { it.copy(inspected = it.inspected + 1) }
    }
    fun finishObservationScan(owner: Any, round: Long?, interrupted: Boolean) = synchronized(lock) {
        if (this.owner === owner && round != null && scanning?.round == round) {
            finishScanLocked(interrupted)
            publishLocked()
        }
    }
    private fun finishScanLocked(interrupted: Boolean) {
        scanning?.let { scan ->
            recentScans = (recentScans + scan.copy(endWindow = snapshot.windowRevision,
                elapsedMillis = (monotonicTimeMillis() - scanStartedAt).coerceAtLeast(0L),
                interrupted = interrupted)).takeLast(8)
        }
        scanning = null
    }
    fun sample() = synchronized(lock) {
        if (sampleChanged || scanning != null || monotonicTimeMillis() > firstExpiry) publishLocked()
    }
    private fun recordBytes(index: Int, received: Long, expected: Long?) {
        val row = rows[index] ?: return
        if (row.receivedBytes != received || row.expectedBytes != expected) {
            rows[index] = row.copy(receivedBytes = received, expectedBytes = expected)
            sampleChanged = true
        }
    }
    private fun updateStep(index: Int, stage: PrefetchStage, step: ReaderPreparationStep): Boolean {
        val row = rows[index] ?: return false
        rows[index] = when (stage) {
            PrefetchStage.RESOLVING -> if (row.resolve == step) return false else row.copy(resolve = step)
            PrefetchStage.DOWNLOADING -> if (row.original == step) return false else row.copy(original = step)
            PrefetchStage.CHECKING -> if (row.decode == step) return false else row.copy(decode = step)
            PrefetchStage.QUEUED -> return false
        }
        sampleChanged = true
        return true
    }
    private fun publishLocked() {
        val now = monotonicTimeMillis()
        var unobserved = 0
        var expired = 0
        var uncertain = 0
        var absent = 0
        var present = 0
        firstExpiry = Long.MAX_VALUE
        val pages = orderedPages.map { index ->
            val row = rows.getValue(index)
            val freshOriginal = row.freshUntil?.takeIf { it >= now }
            val freshPreview = row.previewFreshUntil?.takeIf { it >= now }
            if (row.role == ReaderPreparationRole.AHEAD || row.role == ReaderPreparationRole.BEHIND) {
                when {
                    row.inspectedAt == null -> unobserved++
                    freshOriginal == null -> expired++
                    row.originalPresent == null -> uncertain++
                    row.originalPresent == true -> present++
                    else -> absent++
                }
            }
            firstExpiry = minOf(firstExpiry, freshOriginal ?: Long.MAX_VALUE, freshPreview ?: Long.MAX_VALUE)
            val original = if (freshOriginal != null || row.originalPresent == null && row.originalBytes == null) row
                else row.copy(originalPresent = null, originalBytes = null)
            if (freshPreview != null || original.previewResident == null) original else original.copy(previewResident = null)
        }
        val observations = ReaderObservationDiagnostics(unobserved, expired, uncertain, absent, present,
            scanning?.copy(endWindow = snapshot.windowRevision,
                elapsedMillis = (now - scanStartedAt).coerceAtLeast(0L)), recentScans)
        snapshot = snapshot.copy(observations = observations, pages = pages)
        sampleChanged = false
        mutableState.value = snapshot
    }
}

internal class ReaderPreparationWorkContext(val work: PrefetchWork) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ReaderPreparationWorkContext>
}

internal val LocalReaderPreparationTracker = staticCompositionLocalOf<ReaderPreparationTracker?> { null }
internal fun preparationWaitLabel(reason: AdmissionWaitReason): String = when (reason) {
    AdmissionWaitReason.NO_NETWORK -> "网络未连接"; AdmissionWaitReason.STORAGE_LOW -> "存储空间保护"
    AdmissionWaitReason.THERMAL -> "设备温度保护"; AdmissionWaitReason.MEMORY_PRESSURE -> "内存保护"
    AdmissionWaitReason.BACKGROUND_RESTRICTED -> "应用不在前台"; AdmissionWaitReason.READING_PRIORITY -> "当前页优先"
    AdmissionWaitReason.SOURCE_BACKOFF -> "来源冷却中"; AdmissionWaitReason.SOURCE_LIMIT -> "来源并发上限"
    AdmissionWaitReason.GLOBAL_LIMIT -> "等待处理名额"; AdmissionWaitReason.CHAPTER_LIMIT -> "等待章节名额"
    AdmissionWaitReason.FAIR_QUEUE -> "等待其他来源轮次"
}
