package dev.mangaflow.storage

import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.wallTimeMillis
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime

internal const val MAX_OBSERVED_DAYS = 730

/** Split an observed continuous interval at local midnights, including 23/25-hour days.
 * Missing dates stay missing. No estimate is made from a lifetime total or a resume position. */
internal fun addObservedDuration(
    days: Map<String, Long>, millis: Long, endedAt: Long = wallTimeMillis(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Map<String, Long> {
    if (millis <= 0 || endedAt <= 0) return days
    val from = (endedAt - millis).coerceAtLeast(0L)
    val updated = days.toMutableMap()
    var end = endedAt
    var count = 0
    while (end > from && count++ < MAX_OBSERVED_DAYS) {
        val day = Instant.fromEpochMilliseconds(end - 1L).toLocalDateTime(zone).date
        val start = maxOf(from, day.atStartOfDayIn(zone).toEpochMilliseconds())
        if (start >= end) break
        val key = day.toString()
        val old = updated[key] ?: 0L
        updated[key] = old + minOf(end - start, Long.MAX_VALUE - old)
        end = start
    }
    return updated.retainedDays()
}

/** A queued session snapshot subsumes prior snapshots. Consume only the per-day
 * increases since its last successful write, capped by the accepted total delta. */
internal fun mergeObservedDays(
    stored: Map<String, Long>, observed: Map<String, Long>, saved: Map<String, Long>, increment: Long,
): Map<String, Long> {
    if (increment <= 0L || observed.isEmpty()) return stored
    val result = stored.toMutableMap()
    var remaining = increment
    for ((day, total) in observed) {
        val delta = (total - (saved[day] ?: 0L)).coerceIn(0L, remaining)
        if (delta == 0L) continue
        val old = result[day] ?: 0L
        result[day] = old + minOf(delta, Long.MAX_VALUE - old)
        remaining -= delta
        if (remaining == 0L) break
    }
    return result.retainedDays()
}

private fun Map<String, Long>.retainedDays(): Map<String, Long> =
    if (size <= MAX_OBSERVED_DAYS) this else keys.sortedDescending().take(MAX_OBSERVED_DAYS).associateWith { getValue(it) }

/** Incomplete old records contribute only to the cumulative counters. */
internal fun readObservedDays(json: JSONObject?, total: Long): Map<String, Long> {
    if (json == null || total <= 0L) return emptyMap()
    val result = mutableMapOf<String, Long>()
    var remaining = total
    for (key in json.keys().asSequence().filter { it.length == 10 }.sortedDescending()) {
        val value = json.optLong(key)
        if (value !in 1L..remaining) continue
        val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: continue
        if (date.year < 1970 || key != date.toString()) continue
        result[key] = value
        remaining -= value
        if (result.size >= MAX_OBSERVED_DAYS || remaining <= 0L) break
    }
    return result
}
