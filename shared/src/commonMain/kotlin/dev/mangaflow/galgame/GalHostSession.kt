package dev.mangaflow.galgame

import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.storage.Preferences
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.addObservedDuration
import dev.mangaflow.storage.readObservedDays
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal data class GalHostReceipt(
    val sessionId: String,
    val gameId: String,
    val editionId: String,
    val core: String,
    val firstFrameAt: Long?,
    val activeMillis: Long,
    val closedAt: Long?,
    val saveResult: String?,
    val evidenceGroup: String? = null,
    val directoryBinding: String? = null,
    val previousClosedFrame: Boolean = false,
    val playDays: Map<String, Long> = emptyMap(),
    // Set only by recovery when this process has no live owner. A live, paused host
    // also lacks a close time and must never appear as an interrupted session.
    val interrupted: Boolean = false,
)

private const val RECEIPTS = "galgame_host_receipts_v1"
private const val RECOVERY_HEAD = "recovery/head"
private const val RECOVERY_TAIL = "recovery/tail"
private const val RECOVERY_PAGE = 16
private val receiptLock = SynchronizedObject()
private val liveHosts = mutableMapOf<String, GalHostSession>()
private val collectLock = Mutex()
// A companion can return the launcher to RESUMED before its final write-back arrives.
// The receipt queue remains authoritative if there is no active listener.
private val hostFinishes = MutableSharedFlow<String>(extraBufferCapacity = RECOVERY_PAGE, onBufferOverflow = BufferOverflow.DROP_OLDEST)
internal val galHostFinishes = hostFinishes.asSharedFlow()

// Pausing a host stops its clock but does not hand its save files back to the library.
internal fun hasLiveGalHost(gameId: String): Boolean = synchronized(receiptLock) {
    liveHosts.values.any { it.gameId == gameId }
}

// A host may have completed between the last UI refresh and the removal transaction.
internal fun hasPendingGalHost(context: PlatformContext, gameId: String): Boolean = synchronized(receiptLock) {
    liveHosts.values.any { it.gameId == gameId } ||
        !preferences(context, RECEIPTS).getStringSet("pending/$gameId").isNullOrEmpty()
}

/** Drivers report a presented game frame and foreground activity separately from opening a host. */
internal class GalHostSession(context: PlatformContext, val gameId: String, editionId: String, core: String,
    evidenceGroup: String? = null, directoryBinding: String? = null) {
    private val prefs = preferences(context, RECEIPTS)
    private var receipt = GalHostReceipt(randomUuid(), gameId, editionId, core, null, 0, null, null,
        evidenceGroup, directoryBinding)
    private var foreground = false
    private var since: TimeMark? = null
    private var startedAt = 0L
    private var segmentZone = TimeZone.currentSystemDefault()

    private fun startSegment() {
        segmentZone = TimeZone.currentSystemDefault()
        startedAt = wallTimeMillis()
        since = TimeSource.Monotonic.markNow()
    }

    init {
        synchronized(receiptLock) {
            receipt = receipt.copy(previousClosedFrame = evidenceGroup != null && prefs.contains("completed/$evidenceGroup"))
            val pending = prefs.getStringSet("pending/$gameId").orEmpty()
            val previous = prefs.getString("latest/$gameId")
            val update = prefs.edit().putString("latest/$gameId", receipt.sessionId)
                .putStringSet("pending/$gameId", pending + receipt.sessionId)
                .putString("session/" + receipt.sessionId, receipt.encode())
            // Index one slot per game, atomically with its first pending receipt. Starting a game
            // does not require reading or serialising the remaining recovery queue.
            if (!prefs.contains("recovery/queued/$gameId")) {
                val next = prefs.getLong(RECOVERY_TAIL)
                update.putString("recovery/item/$next", gameId).putLong(RECOVERY_TAIL, next + 1L)
                    .putBoolean("recovery/queued/$gameId", true)
            }
            if (previous != null && previous !in pending) update.remove("session/$previous")
            update.apply()
            liveHosts[receipt.sessionId] = this
        }
    }

    fun firstFrame(): Unit = synchronized(receiptLock) {
        if (receipt.closedAt == null && receipt.firstFrameAt == null) {
            receipt = receipt.copy(firstFrameAt = wallTimeMillis())
            if (foreground) startSegment()
            persist()
        }
    }

    fun setForeground(value: Boolean): Unit = synchronized(receiptLock) {
        if (value != foreground && receipt.closedAt == null) {
            foreground = value
            if (value && receipt.firstFrameAt != null) startSegment()
            if (!value && since != null) {
                receipt = current()
                since = null
                persist()
            }
        }
    }

    fun checkpoint(): Unit = synchronized(receiptLock) {
        if (since != null && receipt.closedAt == null) {
            receipt = current()
            startSegment()
            persist()
        }
    }

    fun finish(saveResult: String): Unit = synchronized(receiptLock) {
        if (receipt.closedAt == null) {
            receipt = current().copy(closedAt = wallTimeMillis(), saveResult = saveResult.take(240))
            since = null
            persist()
            liveHosts.remove(receipt.sessionId)
            hostFinishes.tryEmit(receipt.gameId)
        }
    }

    // Menus pause the clock before reading. Opening a host or waiting for its first
    // presentation is not playtime, including after a failed launch.
    fun timeLabel(): String = synchronized(receiptLock) {
        if (receipt.firstFrameAt == null) "等待游戏画面，尚未开始计时"
        else "本次前台游玩 ${galTrackedTime(receipt.activeMillis + increment())}"
    }

    private fun increment() =
        (since?.elapsedNow()?.inWholeMilliseconds ?: 0L).coerceIn(0L, Long.MAX_VALUE - receipt.activeMillis)

    // A sample may be read repeatedly before a checkpoint. Anchor each
    // foreground interval independently, excluding pauses and delayed receipt delivery.
    internal fun current(): GalHostReceipt {
        val elapsed = increment()
        if (elapsed == 0L) return receipt
        val end = if (startedAt in 1L..(Long.MAX_VALUE - elapsed)) startedAt + elapsed else 0L
        return receipt.copy(activeMillis = receipt.activeMillis + elapsed,
            playDays = addObservedDuration(receipt.playDays, elapsed, end, segmentZone))
    }

    private fun persist() {
        val update = prefs.edit().putString("session/" + receipt.sessionId, receipt.encode())
        if (receipt.closedAt != null && receipt.firstFrameAt != null) {
            receipt.evidenceGroup?.let { update.putBoolean("completed/$it", true) }
        }
        update.apply()
    }
}

private fun GalHostReceipt.encode() = JSONObject().put("session", sessionId).put("game", gameId)
    .put("edition", editionId).put("core", core).put("active", activeMillis).put("frame", firstFrameAt)
    .apply { if (playDays.isNotEmpty()) put("playDays", JSONObject(playDays)) }
    .put("closed", closedAt).put("save", saveResult).put("group", evidenceGroup)
    .put("binding", directoryBinding).put("earlier", previousClosedFrame).toString()

private fun Preferences.receipt(gameId: String, id: String): GalHostReceipt? =
    liveHosts[id]?.current()?.takeIf { it.gameId == gameId } ?: getString("session/$id")?.let { raw ->
        runCatching {
            val json = JSONObject(raw)
            require(json.getString("game") == gameId && json.getString("session") == id)
            val closed = json.optLong("closed").takeIf { it > 0 }
            val active = json.optLong("active").coerceAtLeast(0L)
            GalHostReceipt(id, gameId, json.getString("edition"), json.getString("core"),
                json.optLong("frame").takeIf { it > 0 }, active, closed,
                if (closed == null) "会话已中断，未收到退出和存档回执。" else json.optString("save", null),
                json.optString("group", null), json.optString("binding", null), json.optBoolean("earlier"),
                playDays = readObservedDays(json.optJSONObject("playDays"), active), interrupted = closed == null)
        }.getOrNull()
    }

internal suspend fun galReceiptForGame(
    context: PlatformContext, gameId: String, reportUnreadable: Boolean = false,
): GalHostReceipt? = withContext(Dispatchers.IO) {
    synchronized(receiptLock) {
        val prefs = preferences(context, RECEIPTS)
        prefs.getString("latest/$gameId")?.let { id ->
            val sample = prefs.receipt(gameId, id)
            if (reportUnreadable) checkNotNull(sample) { "无法读取本次游玩记录。" }
            sample
        }
    }
}

/** Read one bounded page per resume. Only retire games with no remaining receipts. Live, unreadable
 * or failed entries move behind the other games. Cancellation before advancement leaves the page intact. */
internal suspend fun recoverGalHostPage(context: PlatformContext, recover: suspend (List<String>) -> Unit) {
    val prefs = preferences(context, RECEIPTS)
    val (head, page) = withContext(Dispatchers.IO) {
        synchronized(receiptLock) {
            val first = prefs.getLong(RECOVERY_HEAD)
            val count = (prefs.getLong(RECOVERY_TAIL) - first).coerceIn(0L, RECOVERY_PAGE.toLong()).toInt()
            first to List(count) { index -> prefs.getString("recovery/item/${first + index}") }
        }
    }
    recover(page.filterNotNull())
    if (page.isEmpty()) return
    withContext(Dispatchers.IO) {
        synchronized(receiptLock) {
            if (prefs.getLong(RECOVERY_HEAD) != head) return@synchronized
            var next = prefs.getLong(RECOVERY_TAIL)
            val update = prefs.edit()
            page.forEachIndexed { index, id ->
                update.remove("recovery/item/${head + index}")
                if (id != null) {
                    if (prefs.getStringSet("pending/$id").isNullOrEmpty()) update.remove("recovery/queued/$id")
                    else {
                        update.putString("recovery/item/$next", id)
                        next++
                    }
                }
            }
            update.putLong(RECOVERY_HEAD, head + page.size).putLong(RECOVERY_TAIL, next).apply()
        }
    }
}

/** Commit one library update per game. Only retire terminal entries included in that
 * exact sample. New sessions or hosts that closed while the write was in flight remain
 * pending for the next pass. Unreadable rows are never acknowledged. */
internal suspend fun collectGalHostReceipts(
    context: PlatformContext, gameId: String,
    record: suspend (List<GalHostReceipt>, Set<String>) -> Unit,
): Boolean {
    return collectLock.withLock {
        val prefs = preferences(context, RECEIPTS)
        val key = "pending/$gameId"
        val terminal = mutableSetOf<String>()
        val (pending, samples) = withContext(Dispatchers.IO) {
            synchronized(receiptLock) {
                val ids = prefs.getStringSet(key).orEmpty().toSet()
                ids to ids.mapNotNull { id ->
                    prefs.receipt(gameId, id)?.also { if (id !in liveHosts) terminal.add(id) }
                }
            }
        }
        val readable = samples.size == pending.size
        if (samples.isEmpty()) return@withLock readable
        record(samples, pending)
        if (terminal.isEmpty()) return@withLock readable
        withContext(Dispatchers.IO) {
            synchronized(receiptLock) {
                val remaining = prefs.getStringSet(key).orEmpty() - terminal
                val update = prefs.edit().putStringSet(key, remaining)
                val latest = prefs.getString("latest/$gameId")
                terminal.forEach { id -> if (id != latest) update.remove("session/$id") }
                update.apply()
            }
        }
        readable
    }
}
