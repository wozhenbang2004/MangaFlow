package dev.mangaflow.galgame

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.formatUiDate
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import dev.mangaflow.ui.platform.plusDays
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn

/** Refresh the visible period at the next real local midnight and on foreground entry. */
@Composable
internal fun rememberGalStatsDay(): LocalDate {
    val foreground = galInForeground()
    var today by remember(foreground) { mutableStateOf(localToday()) }
    LaunchedEffect(foreground) {
        if (!foreground) return@LaunchedEffect
        while (isActive) {
            today = localToday()
            val next = today.plusDays(1).atStartOfDayIn(TimeZone.currentSystemDefault()).toEpochMilliseconds()
            delay((next - wallTimeMillis()).coerceIn(1_000L, 15 * 60_000L))
        }
    }
    return today
}

private data class GalStatsWindow(val year: Int?, val month: Int? = null)
private class GalPlayedEdition(val game: GalGame, val duration: Long, val days: Int)
private class GalPlayedDate(val date: LocalDate) {
    var duration = 0L
    var editions = 0
}

private fun Long.plusPlayTime(elapsed: Long) = this + elapsed.coerceIn(0L, Long.MAX_VALUE - this)

/** One scan of the current, explicitly visible editions. Only checkpoint dates can contribute
 * to a day or a period. Neither the last launch nor a save timestamp is duration evidence. */
private class GalPlayIndex(games: List<GalGame>, today: LocalDate, range: GalStatsWindow, job: Job) {
    val years = mutableSetOf(today.year)
    val months = LongArray(12)
    val dates = mutableMapOf<LocalDate, GalPlayedDate>()
    val editions = mutableListOf<GalPlayedEdition>()
    var lifetime = 0L
    var manual = 0L
    var undated = 0L
    var period = 0L
    var pendingHistory = false

    init {
        val start = today.minusDays(29)
        val parsed = mutableMapOf<String, LocalDate>()
        for (game in games) {
            job.ensureActive()
            val total = game.playtimeMillis.coerceAtLeast(0L)
            val adjustment = game.manualPlaytimeMillis.coerceIn(0L, total)
            lifetime = lifetime.plusPlayTime(total)
            manual = manual.plusPlayTime(adjustment)
            var remaining = total - adjustment
            var time = 0L
            var days = 0
            for ((key, value) in game.playDays) {
                if (value !in 1L..remaining) continue
                val date = parsed[key] ?: runCatching { LocalDate.parse(key) }.getOrNull()
                    ?.takeIf { it.year >= 1970 && it.toString() == key }?.also { parsed[key] = it } ?: continue
                remaining -= value
                if (date > today) {
                    pendingHistory = true
                    continue
                }
                years += date.year
                if (range.year == null) {
                    if (date < start) continue
                } else {
                    if (date.year != range.year) continue
                    val month = date.monthNumber
                    months[month - 1] = months[month - 1].plusPlayTime(value)
                    if (range.month != null && month != range.month) continue
                }
                val row = dates.getOrPut(date) { GalPlayedDate(date) }
                row.duration = row.duration.plusPlayTime(value)
                row.editions++
                time += value
                days++
            }
            undated = undated.plusPlayTime(remaining)
            if (time > 0L) editions += GalPlayedEdition(game, time, days)
            period = period.plusPlayTime(time)
        }
        editions.sortByDescending { it.duration }
    }

    val byDate = dates.values.sortedByDescending { it.date }
    val busiest = byDate.maxByOrNull { it.duration }

    fun onDate(date: LocalDate): List<GalPlayedEdition> {
        val key = date.toString()
        return editions.mapNotNull { row ->
            row.game.playDays[key]?.takeIf { it > 0L }?.let { GalPlayedEdition(row.game, it, 1) }
        }.sortedByDescending { it.duration }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalPlayInsights(
    library: GalGameLibrary, games: List<GalGame>, scope: String, enabled: Boolean, onOpen: (GalGame) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // Keep the chosen range across a background refresh, never across an account switch.
    val owner by touchGalSessionChanges.collectAsState()
    val today = rememberGalStatsDay()
    var window by remember(today.year, owner) { mutableStateOf(GalStatsWindow(today.year)) }
    var daysFirst by remember(owner) { mutableStateOf(false) }
    var chosen by remember(window, owner) { mutableStateOf<LocalDate?>(null) }
    var page by remember(window, daysFirst, owner) { mutableIntStateOf(0) }
    var detailPage by remember(chosen, owner) { mutableIntStateOf(0) }
    if (!library.loaded || library.unreadable || games.isEmpty()) {
        Text(when {
            library.unreadable -> "暂时无法读取游戏库，已有记录已保留。"
            !library.loaded || !enabled -> "正在整理游玩记录…"
            else -> "当前结果中没有可统计的游戏。可调整筛选，隐藏作品和不可用来源不计入统计。"
        }, style = MaterialTheme.typography.bodyMedium)
        return
    }
    val foreground = galInForeground()
    var index by remember(games, today, window, owner) { mutableStateOf<GalPlayIndex?>(null) }
    if (foreground && index == null) LaunchedEffect(games, today, window, owner) {
        val selection = window
        index = withContext(Dispatchers.Default) {
            GalPlayIndex(games, today, selection, currentCoroutineContext().job)
        }
    }
    val stats = index
    if (stats == null) {
        Text("正在整理游玩记录…", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val year = window.year
    if (year != null && year !in stats.years) {
        LaunchedEffect(stats) { window = GalStatsWindow(today.year) }
        return
    }
    val selected = chosen?.let(stats.dates::get)
    val entries = remember(stats, selected) { if (selected == null) stats.editions else stats.onDate(selected.date) }
    val listingDates = daysFirst && selected == null
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        if (selected != null) MotionTextButton({ chosen = null }, enabled = enabled) {
            Text(if (daysFirst) "返回日期列表" else "返回时段汇总")
        } else {
            GalChoiceMenu(window.year?.let { "$it 年" } ?: "近 30 天", enabled) {
                add(ActionMenuEntry("近 30 天", selected = window.year == null) { window = GalStatsWindow(null) })
                for (year in stats.years.sortedDescending())
                    add(ActionMenuEntry("$year 年", selected = window.year == year) { window = GalStatsWindow(year) })
            }
            if (window.year != null && stats.months.any { it > 0L }) {
                GalChoiceMenu(window.month?.let { "$it 月" } ?: "全年", enabled) {
                    add(ActionMenuEntry("全年", selected = window.month == null) { window = window.copy(month = null) })
                    stats.months.forEachIndexed { i, duration ->
                        if (duration > 0L) add(ActionMenuEntry("${i + 1} 月 · ${galTrackedTime(duration)}",
                            selected = window.month == i + 1) { window = window.copy(month = i + 1) })
                    }
                }
            }
            if (stats.period > 0L) MotionTextButton({ daysFirst = !daysFirst }, enabled = enabled) {
                Text(if (daysFirst) "按游戏看" else "按日期看")
            }
        }
    }
    val elapsed = selected?.duration ?: stats.period
    Text(galTrackedTime(elapsed), Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    val details = if (selected != null) "${formatUiDate(selected.date, "yyyy/M/d")} · ${selected.editions} 个版本"
        else "$scope · 玩过 ${stats.editions.size} / ${games.size} 个可见版本 · ${stats.dates.size} 天" +
            if (stats.dates.size > 1) " · 游玩日均 ${galTrackedTime(elapsed / stats.dates.size)}" else ""
    Text(details, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    if (stats.period == 0L) {
        Text("这段时间没有已写入的按日记录。启动请求、补记和导入时长不会生成游玩日期。",
            style = MaterialTheme.typography.bodyMedium)
    } else if (selected == null && !listingDates) {
        if (stats.dates.size > 1) stats.busiest?.let { peak ->
            MotionTextButton({ chosen = peak.date }, enabled = enabled, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("最长一天 · ${formatUiDate(peak.date, "M/d")} · ${galTrackedTime(peak.duration)}",
                    Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
            }
        }
    }

    val size = if (listingDates) stats.byDate.size else entries.size
    val last = ((size - 1) / 5).coerceAtLeast(0)
    val current = (if (selected == null) page else detailPage).coerceIn(0, last)
    for (i in current * 5 until minOf(size, current * 5 + 5)) {
        if (listingDates) {
            val date = stats.byDate[i]
            key(date.date) {
                GalPlayRow(formatUiDate(date.date, "yyyy/M/d"), "${date.editions} 个版本",
                    date.duration, "查看当天游玩", enabled) { chosen = date.date }
            }
        } else {
            val row = entries[i]
            val game = row.game
            val label = listOfNotNull(
                "${row.days} 天".takeIf { selected == null },
                game.androidVersionCode?.let { "当前版本号 $it" }
                    ?: game.executable?.substringAfterLast('/')?.substringAfterLast('\\')?.let { "当前入口 $it" },
                game.onlineSource?.title ?: game.engine.takeUnless { it == GalEngine.UNKNOWN }?.title,
                game.playStatus.takeUnless { it == GalPlayStatus.UNMARKED }?.title,
            ).joinToString(" · ")
            key(game.id, game.addedAt) {
                GalPlayRow(game.title, label, row.duration, "查看此版本", enabled) { onOpen(game) }
            }
        }
    }
    if (last > 0) {
        fun change(next: Int) { if (selected == null) page = next else detailPage = next }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically) {
            MotionTextButton({ change(current - 1) }, enabled = enabled && current > 0) { Text("上一页") }
            Text("${current + 1} / ${last + 1}", style = MaterialTheme.typography.labelMedium)
            MotionTextButton({ change(current + 1) }, enabled = enabled && current < last) { Text("下一页") }
        }
    }
    val failed = library.failedPlaytimes
    val waiting = library.pendingHostWrites
    val pending = remember(games, failed, waiting) {
        (failed.isNotEmpty() || waiting.isNotEmpty()) && games.any { it.id in failed || it.id in waiting }
    }
    if (pending) Text("部分游玩记录尚未写入，可在「管理 → 待处理」中核对。",
        color = colors.error, style = MaterialTheme.typography.bodySmall)
    val totals = listOfNotNull(
        "可见版本累计 ${galTrackedTime(stats.lifetime)}",
        "含补记 ${galTrackedTime(stats.manual)}".takeIf { stats.manual > 0L },
        "未分日 ${galTrackedTime(stats.undated)}".takeIf { stats.undated > 0L },
    )
    Text(totals.joinToString(" · "), style = MaterialTheme.typography.labelMedium)
    Text("按游戏库条目相加，同一条目升级前后的时长合计。未分日含导入和早期累计。" +
        if (stats.pendingHistory) "已排除晚于今天的日期。" else "",
        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
}

@Composable
private fun GalPlayRow(
    title: String, detail: String, time: Long, action: String, enabled: Boolean, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    MotionTextButton(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp),
        enabled = enabled, shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(6.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(galTrackedTime(time), detail.takeIf { it.isNotBlank() }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Outlined.ChevronRight, action, Modifier.size(18.dp))
    }
}
