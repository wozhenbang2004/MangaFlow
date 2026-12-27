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

internal data class FootprintTopic(
    val name: String, val titles: Int, val duration: Long, val highlights: List<FootprintBook>,
)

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
    val topics: List<FootprintTopic>,
) {
    val visitCount get() = visits.values.sumOf { it.count }
}

internal data class FootprintYear(val year: Int, val all: FootprintPeriod, val months: List<FootprintPeriod>)

internal data class FootprintArchive(
    val years: List<FootprintYear>, val cumulative: Map<TodayKind, Long>,
    val byKind: Map<TodayKind, List<FootprintYear>>,
)

private val emptyPeriod = FootprintPeriod(0L, 0, 0, null, 0, emptyList(), emptyMap(),
    emptyMap(), emptyMap(), emptyList())

/** Compare only matching calendar dates. A missing year carries no information about usage. */
internal fun FootprintYear.previousDuration(month: Int, today: LocalDate): Long? {
    if (year >= today.year) return null
    val limit = if (year == today.year - 1) today.monthNumber * 100 + today.dayOfMonth else 1231
    val period = months.getOrNull(month - 1) ?: all
    var amount = 0L
    for ((date, millis) in period.daily) {
        if (date.monthNumber * 100 + date.dayOfMonth <= limit) amount = amount.addDuration(millis)
    }
    return amount.takeIf { it > 0L }
}

private fun Long.addDuration(delta: Long): Long = this + delta.coerceIn(0L, Long.MAX_VALUE - this)

// A title can belong to several topics. Durations are never added back into the
// period total. Each edition contributes its observed time once per normalized tag.
private fun observedTopics(ordered: List<FootprintBook>): List<FootprintTopic> {
    if (ordered.size < 2) return emptyList()
    val matches = mutableMapOf<String, MutableList<FootprintBook>>()
    val labels = mutableMapOf<String, String>()
    for (item in ordered) {
        val seen = mutableSetOf<String>()
        for (tag in item.entry.tags) {
            val key = tag.interestLabel() ?: continue
            if (!seen.add(key)) continue
            if (key !in labels) labels[key] = tag.trim()
            matches.getOrPut(key) { mutableListOf() }.add(item)
            if (seen.size >= 12) break
        }
    }
    return matches.mapNotNull { (key, rows) ->
        if (rows.size < 2) return@mapNotNull null
        // Alternate editions of one work alone do not establish a recurring interest.
        val works = rows.distinctBy { it.entry.kind to it.entry.title.trim().lowercase().filterNot(Char::isWhitespace) }
        if (works.size < 2) return@mapNotNull null
        val millis = rows.fold(0L) { sum, item -> sum.addDuration(item.duration) }
        FootprintTopic(labels.getValue(key), works.size, millis, works.take(3))
    }.sortedWith(compareByDescending<FootprintTopic> { it.titles }.thenByDescending { it.duration }
        .thenBy { it.name }).take(4)
}

private class PeriodBuilder {
    private val kinds = mutableMapOf<TodayKind, Long>()
    private val dates = mutableMapOf<LocalDate, Long>()
    private val perKind = mutableMapOf<TodayKind, MutableMap<LocalDate, Long>>()
    private val books = mutableMapOf<String, FootprintBook>()
    private val visits = mutableMapOf<TodayKind, FootprintVisits>()
    private var duration = 0L

    fun read(entry: TodayEntry, date: LocalDate, millis: Long) {
        kinds[entry.kind] = (kinds[entry.kind] ?: 0L).addDuration(millis)
        dates[date] = (dates[date] ?: 0L).addDuration(millis)
        val series = perKind.getOrPut(entry.kind) { mutableMapOf() }
        series[date] = (series[date] ?: 0L).addDuration(millis)
        duration = duration.addDuration(millis)
        val previous = books[entry.key]?.duration ?: 0L
        books[entry.key] = FootprintBook(entry, previous.addDuration(millis))
    }

    fun visit(entry: TodayEntry) {
        val previous = visits[entry.kind]
        val latest = if (previous != null && previous.latest.lastAt >= entry.lastAt) previous.latest else entry
        visits[entry.kind] = FootprintVisits(latest, (previous?.count ?: 0) + 1)
    }

    fun finish(kind: TodayKind? = null): FootprintPeriod {
        val daily = if (kind == null) dates else perKind[kind].orEmpty()
        val recent = if (kind == null) visits else visits.filterKeys { it == kind }
        if (daily.isEmpty() && recent.isEmpty()) return emptyPeriod
        val totals = if (kind == null) kinds else kinds.filterKeys { it == kind }
        var prior: LocalDate? = null
        var streak = 0
        var longest = 0
        var peak: Pair<LocalDate, Long>? = null
        for (day in daily.keys.sorted()) {
            val millis = daily.getValue(day)
            if (millis > (peak?.second ?: 0L)) peak = day to millis
            streak = if (prior != null && daysBetween(prior, day) == 1L) streak + 1 else 1
            longest = maxOf(longest, streak)
            prior = day
        }
        val ordered = books.values.asSequence().filter { kind == null || it.entry.kind == kind }
            .sortedByDescending { it.duration }.toList()
        return FootprintPeriod(if (kind == null) duration else kinds[kind] ?: 0L, daily.size, longest, peak,
            ordered.size, ordered.take(10), totals.toMap(), recent.toMap(), daily.toMap(), observedTopics(ordered))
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
    novelDays: Map<String, Map<String, Long>>, kind: TodayKind? = null,
): FootprintPeriod = withContext(Dispatchers.Default) {
    val visible = mutableMapOf<Pair<String, String>, TodayEntry>()
    val result = PeriodBuilder()
    val key = day.toString()
    val now = wallTimeMillis()
    val zone = TimeZone.currentSystemDefault()
    for ((index, entry) in entries.withIndex()) {
        if (index % 64 == 0) currentCoroutineContext().ensureActive()
        if (kind != null && kind != entry.kind) continue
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
    // A single pass over the daily records feeds the whole report. Retain the same
    // calendar axis for all areas, including months where a particular area has no data.
    val orderedYears = years.keys.sortedDescending()
    val worker = currentCoroutineContext()
    fun project(kind: TodayKind?): List<FootprintYear> = orderedYears.map { year ->
        worker.ensureActive()
        val source = years.getValue(year)
        FootprintYear(year, source.all.finish(kind), source.months.map { it.finish(kind) })
    }
    FootprintArchive(project(null), cumulative.toMap(), TodayKind.entries.associateWith { project(it) })
}
