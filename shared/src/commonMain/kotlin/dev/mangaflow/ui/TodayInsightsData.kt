package dev.mangaflow.ui

import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.ReadingActivity
import dev.mangaflow.novel.homeResumeKey
import dev.mangaflow.ui.platform.daysBetween
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

internal data class FootprintBook(val entry: TodayEntry, val duration: Long)
internal data class FootprintVisits(val latest: TodayEntry, val count: Int)

internal data class FootprintPeriod(
    val duration: Long,
    val days: Int,
    val streak: Int,
    val peak: Pair<LocalDate, Long>?,
    val books: Int,
    val leaders: List<FootprintBook>,
    val byKind: Map<TodayKind, Long>,
    val visits: Map<TodayKind, FootprintVisits>,
    val daily: Map<LocalDate, Long>,
) {
    val visitCount get() = visits.values.sumOf { it.count }
}

internal data class FootprintYear(val year: Int, val all: FootprintPeriod, val months: List<FootprintPeriod>)

internal data class FootprintArchive(val years: List<FootprintYear>, val cumulative: Map<TodayKind, Long>)

private fun Long.addDuration(delta: Long): Long = this + delta.coerceIn(0L, Long.MAX_VALUE - this)

private class PeriodBuilder {
    private val kinds = mutableMapOf<TodayKind, Long>()
    private val dates = mutableMapOf<LocalDate, Long>()
    private val books = mutableMapOf<String, FootprintBook>()
    private val visits = mutableMapOf<TodayKind, FootprintVisits>()
    private var duration = 0L

    fun read(entry: TodayEntry, date: LocalDate, millis: Long) {
        kinds[entry.kind] = (kinds[entry.kind] ?: 0L).addDuration(millis)
        dates[date] = (dates[date] ?: 0L).addDuration(millis)
        duration = duration.addDuration(millis)
        val previous = books[entry.key]?.duration ?: 0L
        books[entry.key] = FootprintBook(entry, previous.addDuration(millis))
    }

    fun visit(entry: TodayEntry) {
        val previous = visits[entry.kind]
        val latest = if (previous != null && previous.latest.lastAt >= entry.lastAt) previous.latest else entry
        visits[entry.kind] = FootprintVisits(latest, (previous?.count ?: 0) + 1)
    }

    fun finish(): FootprintPeriod {
        var prior: LocalDate? = null
        var streak = 0
        var longest = 0
        var peak: Pair<LocalDate, Long>? = null
        for (day in dates.keys.sorted()) {
            val millis = dates.getValue(day)
            if (millis > (peak?.second ?: 0L)) peak = day to millis
            streak = if (prior != null && daysBetween(prior, day) == 1L) streak + 1 else 1
            longest = maxOf(longest, streak)
            prior = day
        }
        val leaders = books.values.sortedByDescending { it.duration }.take(3)
        return FootprintPeriod(duration, dates.size, longest, peak, books.size, leaders, kinds.toMap(), visits.toMap(), dates.toMap())
    }
}

private class YearBuilder {
    val all = PeriodBuilder()
    val months = List(12) { PeriodBuilder() }

    inline fun record(day: LocalDate, action: (PeriodBuilder) -> Unit) {
        action(all)
        action(months[day.monthNumber - 1])
    }
}

private fun TodayEntry.observed(novelDays: Map<String, Map<String, Long>>): Map<String, Long> = when {
    anime != null -> anime.visibleWatchDays
    game != null -> game.playDays
    novel != null && resume -> novelDays[novel.key.homeResumeKey()].orEmpty()
    else -> emptyMap()
}

// A day needs only one key per work, not an eagerly materialized second library per date.
internal suspend fun footprintDay(
    entries: List<TodayEntry>, activity: List<ReadingActivity>, day: LocalDate,
    novelDays: Map<String, Map<String, Long>>,
): FootprintPeriod = withContext(Dispatchers.Default) {
    val visible = mutableMapOf<Pair<String, String>, TodayEntry>()
    val result = PeriodBuilder()
    val key = day.toString()
    val now = wallTimeMillis()
    val zone = TimeZone.currentSystemDefault()
    for ((index, entry) in entries.withIndex()) {
        if (index % 64 == 0) currentCoroutineContext().ensureActive()
        entry.manga?.let { visible[it.sourceId to it.id] = entry }
        entry.observed(novelDays)[key]?.takeIf { it > 0L }?.let { result.read(entry, day, it) }
        if (entry.lastAt in 1L..now && Instant.fromEpochMilliseconds(entry.lastAt).toLocalDateTime(zone).date == day)
            result.visit(entry)
    }
    for (record in activity) {
        currentCoroutineContext().ensureActive()
        val entry = visible[record.manga.sourceId to record.manga.id] ?: continue
        record.days[key]?.takeIf { it > 0L }?.let { result.read(entry, day, it) }
    }
    result.finish()
}

/**
 * The catalogue is the visibility boundary. Never recover removed/hidden titles from
 * activity data. Only observed day buckets may contribute time to a year or month.
 * Last access and lifetime counters have distinct units and are kept separately.
 */
internal suspend fun footprintArchive(
    entries: List<TodayEntry>, activity: List<ReadingActivity>, today: LocalDate,
    novelDays: Map<String, Map<String, Long>>,
): FootprintArchive = withContext(Dispatchers.Default) {
    val years = mutableMapOf(today.year to YearBuilder())
    val visible = mutableMapOf<Pair<String, String>, TodayEntry>()
    val cumulative = mutableMapOf<TodayKind, Long>()
    val now = wallTimeMillis()
    val zone = TimeZone.currentSystemDefault()

    fun addTotal(kind: TodayKind, millis: Long) {
        if (millis > 0) cumulative[kind] = (cumulative[kind] ?: 0L).addDuration(millis)
    }

    suspend fun recordDays(entry: TodayEntry, days: Map<String, Long>) {
        if (days.isEmpty()) return
        currentCoroutineContext().ensureActive()
        for ((key, millis) in days) {
            if (millis <= 0L || key.length != 10) continue
            val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: continue
            if (date.year < 1970 || date > today || date.toString() != key) continue
            years.getOrPut(date.year) { YearBuilder() }.record(date) { it.read(entry, date, millis) }
            if (entry.kind == TodayKind.NOVEL) addTotal(entry.kind, millis)
        }
    }
    for ((index, entry) in entries.withIndex()) {
        if (index % 64 == 0) currentCoroutineContext().ensureActive()
        entry.manga?.let { visible[it.sourceId to it.id] = entry }
        recordDays(entry, entry.observed(novelDays))
        if (entry.kind == TodayKind.ANIME || entry.kind == TodayKind.GAME) addTotal(entry.kind, entry.durationMillis)
        if (entry.lastAt !in 1L..now) continue
        val date = Instant.fromEpochMilliseconds(entry.lastAt).toLocalDateTime(zone).date
        if (date <= today) years.getOrPut(date.year) { YearBuilder() }.record(date) { it.visit(entry) }
    }
    for (record in activity) {
        currentCoroutineContext().ensureActive()
        val entry = visible[record.manga.sourceId to record.manga.id] ?: continue
        addTotal(TodayKind.MANGA, record.totalMillis)
        recordDays(entry, record.days)
    }
    FootprintArchive(years.keys.sortedDescending().map { year ->
        val source = years.getValue(year)
        FootprintYear(year, source.all.finish(), source.months.map { it.finish() })
    }, cumulative.toMap())
}
