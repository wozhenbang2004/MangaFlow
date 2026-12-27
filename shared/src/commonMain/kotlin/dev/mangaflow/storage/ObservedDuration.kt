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
): Map<String, Long> {
    if (millis <= 0 || endedAt <= 0) return days
    val zone = TimeZone.currentSystemDefault()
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
    if (updated.size <= MAX_OBSERVED_DAYS) return updated
    return updated.keys.sortedDescending().take(MAX_OBSERVED_DAYS).associateWith { updated.getValue(it) }
}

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
