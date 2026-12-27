package dev.mangaflow.novel

import dev.mangaflow.data.hexString
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.Preferences
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.storage.addObservedDuration
import dev.mangaflow.storage.mergeObservedDays
import dev.mangaflow.storage.readObservedDays
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val NOVEL_TOTAL = "foreground_duration_ms"
private const val NOVEL_DAYS = "daily_v1_"
private const val NARRATION_TOTAL = "narration_duration_ms"
private const val NARRATION_DAYS = "narration_daily_v1_"
private const val MAX_BOOKS = 2048
private const val MAX_DATES = 32_768

private fun ownerHash(owner: String) = sha256(owner.encodeToByteArray()).hexString()

private fun savedDays(raw: Any?, remaining: Long): Map<String, Long> {
    val text = (raw as? String)?.takeIf { it.length <= 48 * 1024 } ?: return emptyMap()
    return readObservedDays(runCatching { JSONObject(text) }.getOrNull(), remaining)
}

internal data class NovelReadingSummary(
    val total: Long, val narration: Long,
    val days: Map<String, Map<String, Long>>,
    val spoken: Map<String, Map<String, Long>>,
    val pending: Boolean = false, val unavailable: Boolean = false,
)

/** Both counters are device-local. Narration is a subset of elapsed foreground time.
 * Older totals cannot identify a day, and older days cannot identify spoken sentences. */
internal class NovelReadingActivity(
    context: PlatformContext, scope: CoroutineScope, private val library: NovelLibraryStore,
) {
    private sealed interface Change
    private class Read(
        val location: NovelReadingLocation?, val intervals: List<NovelObservedInterval>, val observed: NovelReadingBaseline,
    ) : Change
    private class Forget(val books: Set<NovelBookKey>) : Change

    private val changes = Channel<Change>(Channel.UNLIMITED)
    private val mutableSummary = MutableStateFlow<NovelReadingSummary?>(null)
    val summary = mutableSummary.asStateFlow()
    private val mutableDays = MutableStateFlow<Map<String, Map<String, Long>>>(emptyMap())
    val days = mutableDays.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            try {
                val storage = preferences(context, "mangaflow_novel_reading")
                library.awaitLoaded()
                record(storage)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // An unreadable preferences file must not be replaced with an empty counter.
                mutableDays.value = emptyMap()
                mutableSummary.value = NovelReadingSummary(0L, 0L, emptyMap(), emptyMap(), unavailable = true)
            } finally {
                changes.close()
            }
        }
    }

    private suspend fun record(storage: Preferences) {
        val initial = library.state.value
        val rows = linkedMapOf<String, Map<String, Long>>()
        val spoken = mutableMapOf<String, Map<String, Long>>()
        val remove = mutableSetOf<String>()
        val dirty = mutableSetOf<String>()
        var total = storage.getLong(NOVEL_TOTAL, 0L).coerceAtLeast(0L)
        var narration = storage.getLong(NARRATION_TOTAL, 0L).coerceIn(0L, total)
        if (!initial.readUnavailable) {
            val stored = storage.all.filterKeys { it.startsWith(NOVEL_DAYS) || it.startsWith(NARRATION_DAYS) }
            remove.addAll(stored.keys)
            var remaining = total
            var speechRemaining = narration
            var slots = MAX_DATES
            for (point in initial.progress) {
                if (remove.isEmpty() || remaining <= 0L || slots == 0 || rows.size >= MAX_BOOKS) break
                val owner = point.book.key.homeResumeKey()
                if (owner in rows) continue
                val hash = ownerHash(owner)
                val read = savedDays(stored[NOVEL_DAYS + hash], remaining)
                if (read.isEmpty() || read.size > slots) continue
                rows[owner] = read
                slots -= read.size
                remaining -= read.values.sum()
                remove.remove(NOVEL_DAYS + hash)
                val speech = savedDays(stored[NARRATION_DAYS + hash], speechRemaining)
                    .filter { (date, amount) -> amount <= (read[date] ?: 0L) }
                if (speech.isNotEmpty()) {
                    spoken[owner] = speech
                    speechRemaining -= speech.values.sum()
                    remove.remove(NARRATION_DAYS + hash)
                }
            }
            if (remove.isNotEmpty()) {
                val edit = storage.edit()
                for (key in remove) edit.remove(key)
                if (edit.commit()) remove.clear()
            }
        }
        fun publish() {
            val dates = rows.toMap()
            mutableDays.value = dates
            mutableSummary.value = NovelReadingSummary(total, narration, dates, spoken.toMap(), pending = remove.isNotEmpty())
        }
        fun erase(owner: String) {
            rows.remove(owner)
            spoken.remove(owner)
            dirty.add(owner)
        }
        publish()
        for (change in changes) {
            when (change) {
                is Forget -> for (book in change.books) erase(book.homeResumeKey())
                is Read -> {
                    val snapshot = library.state.value
                    // The activity writer is a second queue. A position can be removed
                    // and re-created under the same native ID while this batch waits.
                    val owner = change.location?.takeIf { location ->
                        !snapshot.readUnavailable && change.observed.current(snapshot, location) &&
                            snapshot.progress.any { it.book.key == location.owner }
                    }?.owner?.homeResumeKey()
                    // Accumulate one small batch before copying up to two years of stored days.
                    var elapsed = 0L
                    var voiced = 0L
                    var observed = emptyMap<String, Long>()
                    var heard = emptyMap<String, Long>()
                    for (part in change.intervals) {
                        val millis = minOf(part.millis, Long.MAX_VALUE - total)
                        if (millis <= 0L) continue
                        total += millis
                        elapsed += millis
                        if (owner != null) observed = addObservedDuration(observed, millis, part.end, part.zone)
                        if (part.narration) {
                            narration += millis
                            voiced += millis
                            if (owner != null) heard = addObservedDuration(heard, millis, part.end, part.zone)
                        }
                    }
                    if (owner != null && observed.isNotEmpty()) {
                        val next = mergeObservedDays(rows[owner].orEmpty(), observed, emptyMap(), elapsed)
                        rows[owner] = next
                        val speech = mergeObservedDays(spoken[owner].orEmpty(), heard, emptyMap(), voiced)
                        if (speech.isNotEmpty()) spoken[owner] = speech.filterKeys { it in next }
                        dirty.add(owner)
                        var count = rows.values.sumOf { it.size }
                        if (rows.size > MAX_BOOKS || count > MAX_DATES) {
                            for (old in rows.keys.sortedBy { rows[it]?.keys?.maxOrNull() }) {
                                if (count <= MAX_DATES && rows.size <= MAX_BOOKS) break
                                if (old == owner) continue
                                count -= rows[old].orEmpty().size
                                erase(old)
                            }
                        }
                    }
                }
            }
            // A failed edit is retried as a unit, including changes to other editions.
            // Apply removals first so a fresh reading after deletion can own a new row.
            val edit = storage.edit()
            for (key in remove) edit.remove(key)
            for (owner in dirty) {
                val hash = ownerHash(owner)
                val read = rows[owner]
                val speech = spoken[owner]
                if (read.isNullOrEmpty()) edit.remove(NOVEL_DAYS + hash)
                else edit.putString(NOVEL_DAYS + hash, JSONObject(read).toString())
                if (speech.isNullOrEmpty()) edit.remove(NARRATION_DAYS + hash)
                else edit.putString(NARRATION_DAYS + hash, JSONObject(speech).toString())
            }
            if (edit.putLong(NOVEL_TOTAL, total).putLong(NARRATION_TOTAL, narration).commit()) {
                remove.clear()
                dirty.clear()
                publish()
            } else {
                val saved = checkNotNull(mutableSummary.value)
                val removed = dirty.filterNot { it in rows }.toSet()
                val visible = saved.days - removed
                mutableDays.value = visible
                mutableSummary.value = saved.copy(days = visible, spoken = saved.spoken - removed, pending = true)
            }
        }
    }

    fun add(location: NovelReadingLocation?, intervals: List<NovelObservedInterval>, observed: NovelReadingBaseline) {
        if (intervals.isNotEmpty()) changes.trySend(Read(location, intervals, observed))
    }

    fun forget(books: Set<NovelBookKey>) {
        if (books.isNotEmpty()) changes.trySend(Forget(books))
    }
}
