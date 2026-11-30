package dev.mangaflow.galgame

import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.storage.Preferences
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
)

private const val RECEIPTS = "galgame_host_receipts_v1"
private val receiptLock = SynchronizedObject()
private val liveHosts = mutableMapOf<String, GalHostSession>()
private val collectLock = Mutex()

/** Drivers report a presented game frame and foreground activity separately from opening a host. */
internal class GalHostSession(context: PlatformContext, gameId: String, editionId: String, core: String,
    evidenceGroup: String? = null, directoryBinding: String? = null) {
    private val prefs = preferences(context, RECEIPTS)
    private var receipt = GalHostReceipt(randomUuid(), gameId, editionId, core, null, 0, null, null,
        evidenceGroup, directoryBinding)
    private var foreground = false
    private var since: TimeMark? = null

    init {
        synchronized(receiptLock) {
            receipt = receipt.copy(previousClosedFrame = evidenceGroup != null && prefs.contains("completed/$evidenceGroup"))
            val pending = prefs.getStringSet("pending/$gameId").orEmpty()
            val previous = prefs.getString("latest/$gameId")
            val update = prefs.edit().putString("latest/$gameId", receipt.sessionId)
                .putStringSet("pending/$gameId", pending + receipt.sessionId)
                .putString("session/" + receipt.sessionId, receipt.encode())
            if (previous != null && previous !in pending) update.remove("session/$previous")
            update.apply()
            liveHosts[receipt.sessionId] = this
        }
    }

    fun firstFrame(): Unit = synchronized(receiptLock) {
        if (receipt.closedAt == null && receipt.firstFrameAt == null) {
            receipt = receipt.copy(firstFrameAt = wallTimeMillis())
            if (foreground) since = TimeSource.Monotonic.markNow()
            persist()
        }
    }

    fun setForeground(value: Boolean): Unit = synchronized(receiptLock) {
        if (value != foreground && receipt.closedAt == null) {
            foreground = value
            if (value && receipt.firstFrameAt != null) since = TimeSource.Monotonic.markNow()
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
            since = TimeSource.Monotonic.markNow()
            persist()
        }
    }

    fun finish(saveResult: String): Unit = synchronized(receiptLock) {
        if (receipt.closedAt == null) {
            receipt = current().copy(closedAt = wallTimeMillis(), saveResult = saveResult.take(240))
            since = null
            persist()
            liveHosts.remove(receipt.sessionId)
        }
    }

    internal fun current() = receipt.copy(activeMillis = receipt.activeMillis +
        (since?.elapsedNow()?.inWholeMilliseconds ?: 0L).coerceIn(0, Long.MAX_VALUE - receipt.activeMillis))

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
    .put("closed", closedAt).put("save", saveResult).put("group", evidenceGroup)
    .put("binding", directoryBinding).put("earlier", previousClosedFrame).toString()

private fun Preferences.receipt(gameId: String, id: String): GalHostReceipt? =
    liveHosts[id]?.current()?.takeIf { it.gameId == gameId } ?: getString("session/$id")?.let { raw ->
        runCatching {
            val json = JSONObject(raw)
            require(json.getString("game") == gameId && json.getString("session") == id)
            val closed = json.optLong("closed").takeIf { it > 0 }
            GalHostReceipt(id, gameId, json.getString("edition"), json.getString("core"),
                json.optLong("frame").takeIf { it > 0 }, json.optLong("active").coerceAtLeast(0), closed,
                if (closed == null) "会话已中断，未收到退出和存档回执。" else json.optString("save", null),
                json.optString("group", null), json.optString("binding", null), json.optBoolean("earlier"))
        }.getOrNull()
    }

internal suspend fun galReceiptForGame(context: PlatformContext, gameId: String): GalHostReceipt? = synchronized(receiptLock) {
    val prefs = preferences(context, RECEIPTS)
    prefs.getString("latest/$gameId")?.let { prefs.receipt(gameId, it) }
}

internal fun pendingGalHostSessions(context: PlatformContext, gameId: String): Set<String> = synchronized(receiptLock) {
    preferences(context, RECEIPTS).getStringSet("pending/$gameId").orEmpty().toSet()
}

/** Keep completed sessions through a direct second launch, process death or a failed library write. */
internal suspend fun collectGalHostReceipts(context: PlatformContext, gameId: String, record: suspend (GalHostReceipt) -> Unit) {
    collectLock.withLock {
        val prefs = preferences(context, RECEIPTS)
        val key = "pending/$gameId"
        val samples = synchronized(receiptLock) {
            prefs.getStringSet(key).orEmpty().mapNotNull { id ->
                prefs.receipt(gameId, id)?.let { it to (id !in liveHosts) }
            }.sortedBy { it.first.firstFrameAt ?: 0L }
        }
        for ((sample, terminal) in samples) {
            record(sample)
            if (terminal) synchronized(receiptLock) {
                val remaining = prefs.getStringSet(key).orEmpty() - sample.sessionId
                val update = prefs.edit().putStringSet(key, remaining)
                if (prefs.getString("latest/$gameId") != sample.sessionId) update.remove("session/" + sample.sessionId)
                update.apply()
            }
        }
    }
}
