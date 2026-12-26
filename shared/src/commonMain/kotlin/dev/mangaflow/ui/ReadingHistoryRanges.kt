package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus

/** Match the existing sheet's saved All, Last week and Earlier indices. */
internal enum class ReadingRange(val label: String, val empty: String) {
    ALL("全部", "还没有阅读记录"),
    WEEK("近 7 天", "近 7 天没有阅读记录"),
    EARLIER("更早", "没有更早的阅读记录"),
    UNFINISHED("本话未完", "没有读到一半的章节"),
    SAVED("本机收藏", "本机收藏中还没有阅读记录"),
}

internal class ReadingHistoryRanges(val rows: List<List<ReadingProgress>>) {
    val counts = rows.map { it.size }
    val useful = counts.any { it in 1 until counts.first() }
}

/** Only the two day boundaries require timezone conversion. Keep source order, including ties.
 * Undated and future entries stay reachable in All, but never enter either date bucket. */
@Composable
internal fun rememberReadingRanges(
    records: List<ReadingProgress>, localKeys: Set<Pair<String, String>>,
): ReadingHistoryRanges {
    val today = localToday()
    val zone = TimeZone.currentSystemDefault()
    val (start, end) = remember(today, zone) {
        today.minusDays(6).atStartOfDayIn(zone).toEpochMilliseconds() to
            today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone).toEpochMilliseconds()
    }
    return remember(records, localKeys, start, end) {
        val week = mutableListOf<ReadingProgress>()
        val earlier = mutableListOf<ReadingProgress>()
        val unfinished = mutableListOf<ReadingProgress>()
        val saved = mutableListOf<ReadingProgress>()
        for (record in records) {
            when (record.updatedAt) {
                in start until end -> week.add(record)
                in 1L until start -> earlier.add(record)
            }
            if ((record.remainingChapterPages() ?: 0) > 0) unfinished.add(record)
            if ((record.manga.sourceId to record.manga.id) in localKeys) saved.add(record)
        }
        ReadingHistoryRanges(listOf(records, week, earlier, unfinished, saved))
    }
}

@Composable
internal fun ReadingRangeTabs(
    ranges: ReadingHistoryRanges, selected: Int, enabled: Boolean, modifier: Modifier, onSelect: (Int) -> Unit,
) {
    CollectionTabs(ReadingRange.entries.map { it.label }, selected, onSelect, modifier,
        enabled = enabled, counts = ranges.counts)
}
