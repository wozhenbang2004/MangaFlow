package dev.mangaflow.anime.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.catalogueRowFeedback
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

internal enum class WatchPeriod(val label: String, val unit: String, val prefix: Int) {
    DAY("按日", "日", 10), MONTH("按月", "月", 7), YEAR("按年", "年", 4), ALL("累计", "", 0)
}

/** Lives above the lazy item, but never survives a library replacement or leaving History. */
internal class AnimeFootprintVisit {
    var expanded by mutableStateOf(false)
    var period by mutableStateOf(WatchPeriod.MONTH)
    var anchor by mutableStateOf<String?>(null)
    var page by mutableIntStateOf(0)
}

private const val WORKS_PER_PAGE = 3
private class WorkTime(val entry: AnimeLibraryEntry, val duration: Long)
private class WatchCalendar(
    val days: List<String>, val undated: Long, val afterToday: Long, val repeatedTitles: Set<String>,
) {
    // Keep the most recent observed date in each bucket for switching granularity.
    val months = days.distinctBy { it.take(WatchPeriod.MONTH.prefix) }
    val years = days.distinctBy { it.take(WatchPeriod.YEAR.prefix) }
}

private class WatchBreakdown(
    val request: Pair<WatchPeriod, String?>,
    val period: WatchPeriod, val title: String, val older: String?, val newer: String?,
    val timed: Long, val activeDays: Int, val works: List<WorkTime>,
)

private fun Long.addWatch(value: Long): Long = this + value.coerceIn(0L, Long.MAX_VALUE - this)
private fun AnimeLibraryEntry.watchTitle() = subject.title.ifBlank { subject.originalTitle.ifBlank { "未命名番剧" } }

/** Only the unrestricted per-work history can supply these rows. Its newest checkpoint
 * identifies the work to open, never the dates on which its cumulative time was spent. */
private suspend fun watchCalendar(
    entries: List<AnimeLibraryEntry>, today: LocalDate,
): WatchCalendar = withContext(Dispatchers.Default) {
    val cutoff = today.toString()
    val calendar = mutableSetOf<String>()
    val titles = mutableSetOf<String>()
    val repeated = mutableSetOf<String>()
    var undated = 0L
    var afterToday = 0L
    for ((index, entry) in entries.withIndex()) {
        if (index % 32 == 0) currentCoroutineContext().ensureActive()
        val title = entry.watchTitle()
        if (!titles.add(title)) repeated += title
        var remainder = entry.visibleWatchMillis
        // Keys have already been validated as canonical local dates by the library store.
        for ((day, duration) in entry.visibleWatchDays) {
            remainder = (remainder - duration).coerceAtLeast(0L)
            if (day > cutoff) afterToday = afterToday.addWatch(duration)
            else if (duration > 0L) calendar += day
        }
        undated = undated.addWatch(remainder)
    }
    WatchCalendar(calendar.sortedDescending(), undated, afterToday, repeated)
}

private suspend fun breakdown(
    entries: List<AnimeLibraryEntry>, today: LocalDate, calendar: WatchCalendar, scope: WatchPeriod, anchor: String?,
): WatchBreakdown = withContext(Dispatchers.Default) {
    val cutoff = today.toString()
    val period = if (calendar.days.isEmpty()) WatchPeriod.ALL else scope
    val dates = when (period) {
        WatchPeriod.DAY -> calendar.days
        WatchPeriod.MONTH -> calendar.months
        WatchPeriod.YEAR -> calendar.years
        WatchPeriod.ALL -> emptyList()
    }
    val chosen = if (anchor == null) 0 else {
        val wanted = anchor.take(period.prefix)
        dates.indexOfFirst { it.take(period.prefix) == wanted }.coerceAtLeast(0)
    }
    val date = dates.getOrNull(chosen)?.let { LocalDate.parse(it) }
    val prefix = dates.getOrNull(chosen)?.take(period.prefix)
    val title = when {
        date == null -> "累计观看"
        period == WatchPeriod.YEAR -> "${date.year} 年"
        period == WatchPeriod.MONTH -> "${date.year} 年 ${date.monthNumber} 月"
        date == today -> "今天 · ${date.monthNumber} 月 ${date.dayOfMonth} 日"
        else -> "${date.year}/${date.monthNumber}/${date.dayOfMonth}"
    }
    var total = 0L
    val works = mutableListOf<WorkTime>()
    for ((index, entry) in entries.withIndex()) {
        if (index % 32 == 0) currentCoroutineContext().ensureActive()
        val duration = when {
            prefix == null -> entry.visibleWatchMillis
            period == WatchPeriod.DAY -> entry.visibleWatchDays[prefix] ?: 0L
            else -> entry.visibleWatchDays.entries.fold(0L) { sum, (day, value) ->
                if (day <= cutoff && day.startsWith(prefix)) sum.addWatch(value) else sum
            }
        }
        if (duration > 0L) {
            total = total.addWatch(duration)
            works += WorkTime(entry, duration)
        }
    }
    works.sortWith(compareByDescending<WorkTime> { it.duration }.thenBy { it.entry.subject.id })
    WatchBreakdown(scope to anchor, period, title, dates.getOrNull(chosen + 1), dates.getOrNull(chosen - 1), total,
        calendar.days.count { prefix == null || it.startsWith(prefix) }, works)
}

@Composable
internal fun AnimeWatchFootprints(
    visit: AnimeFootprintVisit, entries: List<AnimeLibraryEntry>, total: Long, today: LocalDate, backdrop: HazeState,
    active: Boolean, visible: Boolean, onHistory: (AnimeLibraryEntry) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val expanded = visit.expanded
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).catalogueRowFeedback(interaction)
            .clickable(interactionSource = interaction, indication = null, enabled = active, role = Role.Button,
                onClickLabel = if (expanded) "收起观看足迹" else "查看观看足迹") { visit.expanded = !expanded }
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .motionPress(interaction, enabled = active, pressedScale = .99f)
            .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(Icons.Outlined.BarChart, null, Modifier.size(20.dp), tint = colors.primary)
            BoxWithConstraints(Modifier.weight(1f)) {
                val caption = if (total > 0L) "累计 " + animeWatchElapsed(total) else "暂无计时"
                val label: @Composable () -> Unit = {
                    Text("观看足迹", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                }
                if (expanded) label()
                else if (maxWidth < 236.dp * scale) Column { label(); AnimeQuietLabel(caption) }
                else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) { label(); AnimeQuietLabel(caption) }
            }
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null,
                Modifier.size(19.dp), tint = colors.onSurfaceVariant)
        }
        if (!expanded) return@Column
        if (total <= 0L) {
            AnimeQuietLabel("仅统计可见画面的实际播放时间，旧进度不补算。", Modifier.padding(4.dp))
            return@Column
        }
        val period = visit.period
        val anchor = visit.anchor
        // Keep the controls mounted while changing dates, never across library or history changes.
        var index by remember(visit, entries, today) { mutableStateOf<WatchCalendar?>(null) }
        var report by remember(visit, entries, today) { mutableStateOf<WatchBreakdown?>(null) }
        LaunchedEffect(active, visible, visit, entries, today, period, anchor) {
            if (!active || !visible || report?.request == (period to anchor)) return@LaunchedEffect
            val source = index ?: watchCalendar(entries, today).also { index = it }
            report = breakdown(entries, today, source, period, anchor)
        }
        val calendar = index
        val current = report
        if (current == null || calendar == null) {
            AnimeQuietLabel("正在整理观看足迹", Modifier.padding(4.dp))
            return@Column
        }
        fun navigate(date: String?) {
            if (!active) return
            visit.anchor = date
            visit.page = 0
        }
        val choose: (Int) -> Unit = { i ->
            if (active && i != visit.period.ordinal) {
                visit.period = WatchPeriod.entries[i]
                visit.page = 0
            }
        }
        val labels = remember { WatchPeriod.entries.map { it.label } }
        if (current.activeDays == 0) AnimeQuietLabel(current.title, Modifier.padding(start = 4.dp))
        else BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 194.dp * scale)
                AnimeHomeChoice(current.period.label, labels, current.period.ordinal, active, backdrop, onSelect = choose)
            else CollectionTabs(labels, current.period.ordinal, choose, enabled = active)
        }
        if (current.period != WatchPeriod.ALL) {
            val hasPages = current.older != null || current.newer != null
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stack = hasPages && maxWidth < 108.dp + 210.dp * scale
                Column {
                    if (stack) Text(current.title, Modifier.padding(start = 4.dp, top = 5.dp),
                        style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!stack) Text(current.title, Modifier.weight(1f).padding(start = 4.dp),
                            style = MaterialTheme.typography.titleSmall)
                        if (hasPages) {
                            MotionTextButton(onClick = { navigate(null) }, enabled = active && current.newer != null,
                                modifier = if (stack) Modifier.weight(1f) else Modifier,
                                contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text("最近")
                            }
                            val back = "查看更早的${current.period.unit}记录"
                            val next = "查看较新的${current.period.unit}记录"
                            MotionIconButton({ current.older?.let(::navigate) }, Modifier.size(44.dp),
                                enabled = active && current.older != null, tooltip = back) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, back, Modifier.size(18.dp))
                            }
                            MotionIconButton({ current.newer?.let(::navigate) }, Modifier.size(44.dp),
                                enabled = active && current.newer != null, tooltip = next) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowForward, next, Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
        val days = when {
            current.period == WatchPeriod.DAY || current.activeDays == 0 -> null
            current.period == WatchPeriod.ALL -> "有日期记录 ${current.activeDays} 天"
            else -> "${current.activeDays} 天"
        }
        val subtitle = listOfNotNull("${current.works.size} 部", days).joinToString(" · ")
        Text(animeWatchElapsed(current.timed) + " · " + subtitle,
            Modifier.padding(horizontal = 4.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = colors.primary, fontWeight = FontWeight.SemiBold)
        val count = (current.works.size + WORKS_PER_PAGE - 1) / WORKS_PER_PAGE
        val page = visit.page.coerceIn(0, (count - 1).coerceAtLeast(0))
        val offset = page * WORKS_PER_PAGE
        for (i in offset until minOf(offset + WORKS_PER_PAGE, current.works.size)) {
            val work = current.works[i]
            key(work.entry.subject.id) {
                WatchTimeRow(work, work.entry.watchTitle() in calendar.repeatedTitles, active, onHistory)
            }
        }
        if (count > 1) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AnimeQuietLabel("第 ${page + 1} / $count 页", Modifier.weight(1f).padding(start = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite })
            MotionIconButton({ visit.page = page - 1 }, Modifier.size(44.dp),
                enabled = active && page > 0, tooltip = "上一页番剧") {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一页番剧", Modifier.size(18.dp))
            }
            MotionIconButton({ visit.page = page + 1 }, Modifier.size(44.dp),
                enabled = active && page < count - 1, tooltip = "下一页番剧") {
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, "下一页番剧", Modifier.size(18.dp))
            }
        }
        val footnote = listOfNotNull(
            calendar.undated.takeIf { it > 0L }?.let { "${animeWatchElapsed(it)} 没有日期明细" },
            calendar.afterToday.takeIf { it > 0L }?.let { "${animeWatchElapsed(it)} 的日期晚于今天" },
        ).joinToString("，").let { excluded ->
            when {
                excluded.isNotEmpty() -> "$excluded，仅计入累计。"
                current.period != WatchPeriod.ALL -> "按播放当日的可见时长统计，点击作品查看逐集记录。"
                else -> "只计画面实际播放时间，不按倍速或播放位置换算。"
            }
        }
        Text(footnote, Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant)
    }
}

@Composable
private fun WatchTimeRow(
    work: WorkTime, repeated: Boolean, active: Boolean, onHistory: (AnimeLibraryEntry) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val entry = work.entry
    val interaction = remember { MutableInteractionSource() }
    val subject = entry.subject
    val title = entry.watchTitle()
    val summary = animeSubjectSummary(subject).takeUnless { it == title || it.isBlank() }
    // Never expose a native source ID or an asset path to distinguish duplicate titles.
    val edition = if (!repeated) null else {
        subject.canonicalBangumiId()?.let { "Bangumi $it" }
            ?: subject.canonicalDoubanId()?.let { "豆瓣 $it" }
            ?: subject.originalTitle.takeUnless { it.isBlank() || it == title || it == summary }
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).catalogueRowFeedback(interaction)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, enabled = active,
            onClickLabel = "查看逐集记录") { onHistory(entry) }
        .motionPress(interaction, enabled = active, pressedScale = .99f)
        .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            AnimeQuietLabel(listOfNotNull(animeWatchElapsed(work.duration), summary, edition).joinToString(" · "))
        }
        Icon(Icons.Outlined.History, "逐集记录", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}
