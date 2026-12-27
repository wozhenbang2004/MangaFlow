package dev.mangaflow.novel

import dev.mangaflow.data.hexString
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.Preferences
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.addObservedDuration
import dev.mangaflow.storage.readObservedDays
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val NOVEL_TOTAL = "foreground_duration_ms"
private const val NOVEL_DAYS = "daily_v1_"
private const val MAX_BOOKS = 2048
private const val MAX_DATES = 32_768

private fun dayStorageKey(owner: String) = NOVEL_DAYS + sha256(owner.encodeToByteArray()).hexString()

/** Only the lifetime total predates daily accounting. Keep it independent of deletions,
 * without reconstructing reading days from chapter positions or legacy totals. */
internal class NovelReadingActivity(
    context: PlatformContext, scope: CoroutineScope, private val library: NovelLibraryStore,
) {
    private sealed interface Change
    private class Read(val book: NovelBookKey, val millis: Long, val end: Long, val restoreEpoch: Long) : Change
    private class Forget(val books: Set<NovelBookKey>) : Change

    private val changes = Channel<Change>(Channel.UNLIMITED)
    private val mutableDuration = MutableStateFlow(0L)
    val duration = mutableDuration.asStateFlow()
    private val mutableDays = MutableStateFlow<Map<String, Map<String, Long>>>(emptyMap())
    val days = mutableDays.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            try {
                val storage = preferences(context, "mangaflow_novel_reading")
                mutableDuration.value = storage.getLong(NOVEL_TOTAL, 0L).coerceAtLeast(0L)
                library.awaitLoaded()
                record(storage)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // An unreadable preferences file must not be replaced with an empty counter.
            } finally {
                changes.close()
            }
        }
    }

    private suspend fun record(storage: Preferences) {
        val initial = library.state.value
        val rows = linkedMapOf<String, Map<String, Long>>()
        val remove = mutableSetOf<String>()
        var total = mutableDuration.value
        if (!initial.readUnavailable) {
            val stored = storage.all.filterKeys { it.startsWith(NOVEL_DAYS) }
            remove.addAll(stored.keys)
            var remaining = total
            var slots = MAX_DATES
            for (point in initial.progress) {
                if (remove.isEmpty() || remaining <= 0L || slots == 0 || rows.size >= MAX_BOOKS) break
                val owner = point.book.key.homeResumeKey()
                val key = dayStorageKey(owner)
                val raw = (stored[key] as? String)?.takeIf { it.length <= 48 * 1024 } ?: continue
                val json = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                val read = readObservedDays(json, remaining)
                if (read.isEmpty() || read.size > slots) continue
                rows[owner] = read
                slots -= read.size
                remaining -= read.values.sum()
                remove.remove(key)
            }
            // Publish only owners still present in the on-device history.
            if (remove.isNotEmpty()) {
                val edit = storage.edit()
                for (key in remove) edit.remove(key)
                if (edit.commit()) remove.clear()
            }
            mutableDays.value = rows.toMap()
        }
        for (change in changes) {
            val edit = storage.edit()
            when (change) {
                is Forget -> for (book in change.books) {
                    val owner = book.homeResumeKey()
                    rows.remove(owner)
                    remove.add(dayStorageKey(owner))
                }
                is Read -> {
                    val elapsed = minOf(change.millis, Long.MAX_VALUE - total)
                    total += elapsed
                    val snapshot = library.state.value
                    // A closing reader can still contribute real foreground time, but its
                    // last tick must never attach a day to a newly imported history row.
                    if (elapsed > 0L && !snapshot.readUnavailable && snapshot.restoreEpoch == change.restoreEpoch &&
                        snapshot.progress.any { it.book.key == change.book }) {
                        val owner = change.book.homeResumeKey()
                        val key = dayStorageKey(owner)
                        val next = addObservedDuration(rows[owner].orEmpty(), elapsed, change.end)
                        rows[owner] = next
                        remove.remove(key)
                        edit.putString(key, JSONObject(next).toString())
                        if (rows.size > MAX_BOOKS || rows.values.sumOf { it.size } > MAX_DATES) {
                            // Evict the least recently active books only at the global limit.
                            var count = rows.values.sumOf { it.size }
                            for (old in rows.keys.sortedBy { rows[it]?.keys?.maxOrNull() }) {
                                if (count <= MAX_DATES && rows.size <= MAX_BOOKS) break
                                if (old == owner) continue
                                count -= rows.remove(old).orEmpty().size
                                remove.add(dayStorageKey(old))
                            }
                        }
                    }
                }
            }
            for (key in remove) edit.remove(key)
            // Commit the new day and total together. A refused write still hides
            // deleted details in memory and retries their removal on the next tick.
            if (edit.putLong(NOVEL_TOTAL, total).commit()) {
                remove.clear()
                mutableDuration.value = total
                mutableDays.value = rows.toMap()
            } else if (change is Forget) {
                val removed = change.books.mapTo(mutableSetOf()) { it.homeResumeKey() }
                mutableDays.value = mutableDays.value - removed
            }
        }
    }

    fun add(book: NovelBookKey, durationMillis: Long, restoreEpoch: Long) {
        if (durationMillis in 1L..30_000L) changes.trySend(Read(book, durationMillis, wallTimeMillis(), restoreEpoch))
    }

    fun forget(books: Set<NovelBookKey>) {
        if (books.isNotEmpty()) changes.trySend(Forget(books))
    }
}
