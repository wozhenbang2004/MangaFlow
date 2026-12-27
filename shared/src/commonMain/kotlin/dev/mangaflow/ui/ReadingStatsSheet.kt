package dev.mangaflow.ui

import dev.mangaflow.typography.MangaFontScene

import dev.mangaflow.platform.*

import dev.mangaflow.ui.platform.*

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.ReadingActivity
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.rememberDelayedBusy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlin.math.roundToInt

private enum class ReadingPeriod(val label: String) {
    DAY("今天"), WEEK("本周"), MONTH("本月"), YEAR("今年"), ALL("全部"),
}

private fun Long.plusReading(amount: Long) = this + amount.coerceIn(0L, Long.MAX_VALUE - this)
private val longestReadingFirst = compareByDescending<RankedWork> { it.duration }
    .thenByDescending { it.entry.lastReadAt }

/** Build all period rankings once off Main. A hover, sort or tab change never walks
 * the dated history again. Lifetime-only minutes remain outside the calendar. */
private class ReadingCalendar(
    val activity: List<ReadingActivity>, val today: LocalDate, worker: kotlin.coroutines.CoroutineContext,
) {
    val millis = mutableMapOf<String, Long>()
    val books = mutableMapOf<String, Int>()
    val dates: List<LocalDate>
    private val ranks = ReadingPeriod.entries.associateWith { mutableListOf<RankedWork>() }
    val undated: Long
    private val monday = today.minusDays(today.dayOfWeek.isoDayNumber - 1L)
    private val month = today.withDayOfMonth(1)
    private val year = today.withDayOfYear(1)

    init {
        val calendar = mutableMapOf<String, LocalDate>()
        val start = ReadingPeriod.entries.map { when (it) {
            ReadingPeriod.DAY -> today
            ReadingPeriod.WEEK -> monday
            ReadingPeriod.MONTH -> month
            ReadingPeriod.YEAR -> year
            ReadingPeriod.ALL -> LocalDate(1970, 1, 1)
        } }
        var unmatched = 0L
        var samples = 0
        for (entry in activity) {
            worker.ensureActive()
            val times = LongArray(start.size)
            val counts = IntArray(start.size)
            for ((key, duration) in entry.days) {
                if (samples++ % 256 == 0) worker.ensureActive()
                if (duration <= 0L || key.length != 10) continue
                val date = calendar[key] ?: runCatching { LocalDate.parse(key) }.getOrNull()
                    ?.takeIf { it.year >= 1970 && it <= today && it.toString() == key }
                    ?.also { calendar[key] = it } ?: continue
                millis[key] = (millis[key] ?: 0L).plusReading(duration)
                books[key] = (books[key] ?: 0) + 1
                for (i in start.indices) if (date >= start[i]) {
                    times[i] = times[i].plusReading(duration)
                    counts[i]++
                }
            }
            for (period in ReadingPeriod.entries) {
                val duration = if (period == ReadingPeriod.ALL) entry.totalMillis else times[period.ordinal]
                if (duration > 0L) ranks.getValue(period).add(RankedWork(entry, duration, counts[period.ordinal]))
            }
            unmatched = unmatched.plusReading(entry.totalMillis - times[ReadingPeriod.ALL.ordinal])
        }
        undated = unmatched
        for (rows in ranks.values) rows.sortWith(longestReadingFirst)
        dates = calendar.values.sorted()
    }

    fun start(period: ReadingPeriod): LocalDate = when (period) {
        ReadingPeriod.DAY -> today
        ReadingPeriod.WEEK -> monday
        ReadingPeriod.MONTH -> month
        ReadingPeriod.YEAR -> year
        ReadingPeriod.ALL -> dates.firstOrNull() ?: today
    }

    fun ranking(period: ReadingPeriod, day: LocalDate?): List<RankedWork> {
        if (day == null) return ranks.getValue(period)
        val key = day.toString()
        if (key !in millis) return emptyList()
        return activity.mapNotNull { entry ->
            entry.days[key]?.takeIf { it > 0L }?.let { RankedWork(entry, it, 1) }
        }.sortedWith(longestReadingFirst)
    }

    fun adjacent(day: LocalDate, start: LocalDate, previous: Boolean): LocalDate? {
        val hit = dates.binarySearch(day)
        val index = if (hit < 0) -(hit + 1) else hit
        val target = when {
            previous -> index - 1
            hit >= 0 -> index + 1
            else -> index
        }
        return dates.getOrNull(target)?.takeIf { it >= start }
    }

    fun highlights(start: LocalDate): ReadingHighlights {
        var previous: LocalDate? = null
        var streak = 0
        var longest = 0
        var active = 0
        var peak: LocalDate? = null
        var maximum = 0L
        for (date in dates) {
            if (date < start) continue
            active++
            streak = if (previous != null && daysBetween(previous, date) == 1L) streak + 1 else 1
            longest = maxOf(longest, streak)
            previous = date
            val duration = millis.getValue(date.toString())
            // Ascending dates choose the latest day when two totals tie.
            if (duration >= maximum) {
                peak = date
                maximum = duration
            }
        }
        return ReadingHighlights(active, longest, peak, maximum)
    }
}

private data class RankedWork(val entry: ReadingActivity, val duration: Long, val readingDays: Int)

private data class ReadingHighlights(val active: Int, val longest: Int, val peak: LocalDate?, val peakMillis: Long)

/** The chosen date range owns the time summary, actual daily heatmap and work ranking. */
@Composable
internal fun ReadingStatsSheet(
    activity: List<ReadingActivity>,
    repository: MangaRepository,
    onDismiss: () -> Unit,
    onOpenManga: (Manga) -> Unit,
) {
    val today = localToday()
    val data = remember(activity, today) { mutableStateOf<ReadingCalendar?>(null) }
    LaunchedEffect(data) {
        data.value = withContext(Dispatchers.Default) { ReadingCalendar(activity, today, coroutineContext) }
    }
    // Keep a single sheet throughout the projection. Never show titles from a previous scope.
    val period = remember { mutableIntStateOf(ReadingPeriod.YEAR.ordinal) }
    MotionBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        desktopWidth = 980.dp) { dismiss ->
        val calendar = data.value
        if (calendar != null) ReadingStatsPane(calendar, period, repository, onOpenManga, dismiss)
        else Box(Modifier.fillMaxWidth().heightIn(min = 220.dp), contentAlignment = Alignment.Center) {
            if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.size(22.dp))
            MotionIconButton(onClick = dismiss, modifier = Modifier.align(Alignment.TopEnd).size(48.dp)) {
                Icon(Icons.Outlined.Close, "关闭阅读统计", Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun ColumnScope.ReadingStatsPane(
    calendarData: ReadingCalendar, choice: androidx.compose.runtime.MutableIntState,
    repository: MangaRepository, onOpenManga: (Manga) -> Unit, dismiss: () -> Unit,
) {
    var periodIndex by choice
    val period = ReadingPeriod.entries[periodIndex]
    val today = calendarData.today
    val activity = calendarData.activity
    val rangeStart = calendarData.start(period)
    // A hover only previews the cell. An explicit date selection owns both totals and ranking.
    var focusedDay by remember(period, rangeStart, today) { mutableStateOf<LocalDate?>(null) }
    var showPeakRanking by remember(period, rangeStart, today) { mutableStateOf(false) }
    var weekdayChart by remember(period, rangeStart, today) { mutableStateOf(false) }
    val day = focusedDay
    val rangeLabel = if (day != null) readingHistoryDay(day, today) else period.label
    val durationRank = remember(calendarData, period, day) { calendarData.ranking(period, day) }
    val visibleTotal = remember(durationRank) { durationRank.fold(0L) { sum, row -> sum.plusReading(row.duration) } }
    val highlights = remember(calendarData, rangeStart) { calendarData.highlights(rangeStart) }
    val activeDays = if (day == null) highlights.active else if (visibleTotal > 0L) 1 else 0
    var preferDays by remember { mutableStateOf(false) }
    val offerDayRanking = activeDays > 1 && durationRank.size > 1 && durationRank.any { it.readingDays > 0 }
    val byDays = offerDayRanking && preferDays
    val ordered = if (byDays) remember(durationRank) {
        durationRank.filter { it.readingDays > 0 }.sortedByDescending { it.readingDays }
    } else durationRank
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val rankMeasurer = rememberTextMeasurer()
    val rankStyle = mangaMetricValueStyle()
    val rankDigits = ordered.size.toString().length
    val rankWidth = remember(rankMeasurer, rankStyle, rankDigits) {
        rankMeasurer.measure("8".repeat(rankDigits), style = rankStyle).size.width
    }
    val rankGutter = with(LocalDensity.current) { rankWidth.toDp() + 8.dp }

    var journalBook by remember { mutableStateOf<Pair<String, String>?>(null) }
    val journal = remember(activity, journalBook) {
        val id = journalBook
        if (id == null) null else activity.firstOrNull { it.manga.sourceId == id.first && it.manga.id == id.second }
    }
    val narrowList = rememberLazyListState()
    val wideList = rememberLazyListState()
    val wideMetrics = rememberScrollState()
    LaunchedEffect(period, day) { wideList.requestScrollToItem(0) }
    LaunchedEffect(showPeakRanking, day) {
        if (!showPeakRanking) return@LaunchedEffect
        // Three sections precede the ranking: periods, summary and calendar.
        narrowList.requestScrollToItem(if (day != null) 3 else 0)
        if (day == null) showPeakRanking = false
    }

    BackHandler(journal != null) { journalBook = null }
    if (journal != null) {
        WorkReadingJournal(journal, period.label, rangeStart, today, repository, onBack = { journalBook = null },
            onDay = { date ->
                journalBook = null
                focusedDay = date
                showPeakRanking = true
                narrowList.requestScrollToItem(3)
                wideList.requestScrollToItem(0)
            })
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("阅读统计",
            color = colors.onSurface, style = MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (day != null) MotionTextButton(onClick = { focusedDay = null }) {
            Text("返回${period.label}", maxLines = 1)
        }
        MotionIconButton(onClick = dismiss, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Close, "关闭阅读统计", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
    }
    val periods: @Composable () -> Unit = {
        MotionTabs(periodIndex, ReadingPeriod.entries.map { it.label }, {
            showPeakRanking = false
            focusedDay = null
            periodIndex = it
        },
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            treatment = MotionTabTreatment.Soft, controlHeight = 44.dp,
            fontSize = 12.sp, muted = colors.onSurfaceVariant)
    }
    val summary: @Composable () -> Unit = {
        ReadingTimeSummary(visibleTotal, activeDays, durationRank.size,
            rangeLabel, longest = highlights.longest.takeIf { day == null && it >= 2 },
            average = if (day == null && period != ReadingPeriod.ALL && period != ReadingPeriod.DAY)
                visibleTotal / (daysBetween(rangeStart, today) + 1L) else null)
        if (period == ReadingPeriod.ALL && day == null && calendarData.undated > 0L)
            Text("总计中有 ${readingDuration(calendarData.undated)} 缺少有效日期，不计入日历与阅读天数。",
                Modifier.padding(bottom = 12.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        val peak = highlights.peak
        if (day == null && rangeStart < today && peak != null) {
            ReadingPeak(peak, today, highlights.peakMillis) {
                showPeakRanking = true
                focusedDay = peak
            }
        }
    }
    val calendar: @Composable () -> Unit = {
        val datePattern = if (rangeStart.year != today.year) "yyyy/M/d" else "M/d"
        val format = datePattern
        Text(if (rangeStart == today) "今天" else "${formatUiDate(rangeStart, format)} – ${formatUiDate(today, format)}",
            color = colors.onSurfaceVariant, fontSize = 11.sp,
            modifier = Modifier.padding(bottom = 8.dp))
        val offerWeekdays = daysBetween(rangeStart, today) >= 7L && highlights.active > 1 && day == null
        if (offerWeekdays) MotionTabs(if (weekdayChart) 1 else 0, listOf("阅读日历", "按星期看"),
            { weekdayChart = it == 1 }, Modifier.fillMaxWidth().padding(bottom = 8.dp),
            treatment = MotionTabTreatment.Soft, controlHeight = 48.dp)
        if (offerWeekdays && weekdayChart) ReadingWeekdays(calendarData, rangeStart, today) { date ->
            focusedDay = date
            showPeakRanking = true
        } else ReadingHeatmap(calendarData, rangeStart, today, day) { date ->
            if (rangeStart < today) {
                showPeakRanking = false
                focusedDay = date
            }
        }
    }
    val ranks: LazyListScope.() -> Unit = {
        if (day != null || ordered.isNotEmpty()) item(key = "ranking-heading") {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${rangeLabel}排行", Modifier.weight(1f), color = colors.onSurface,
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (day != null && highlights.active > 0) {
                    for (previous in listOf(true, false)) {
                        val target = calendarData.adjacent(day, rangeStart, previous)
                        val direction = if (previous) "上一个阅读日" else "下一个阅读日"
                        val label = target?.let { "$direction，${readingHistoryDay(it, today)}" } ?: direction
                        MotionIconButton(onClick = {
                            if (target != null) {
                                showPeakRanking = true
                                focusedDay = target
                            }
                        }, enabled = target != null, modifier = Modifier.size(48.dp), tooltip = label) {
                            Icon(if (previous) Icons.AutoMirrored.Outlined.ArrowBack else Icons.AutoMirrored.Outlined.ArrowForward,
                                label, Modifier.size(19.dp))
                        }
                    }
                }
            }
        }
        if (offerDayRanking) item(key = "ranking-choice") {
            MotionTabs(if (byDays) 1 else 0, listOf("阅读时长", "阅读天数"), { preferDays = it == 1 },
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                treatment = MotionTabTreatment.Underline, controlHeight = 48.dp)
        }
        if (ordered.isEmpty()) item(key = "empty") {
            Row(Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                Text(when {
                    activity.isEmpty() && desktop -> "当前分区暂无阅读时长记录。阅读后会自动更新。"
                    activity.isEmpty() -> "从下一次阅读开始记录"
                    day == null && period == ReadingPeriod.ALL -> "暂无阅读时长"
                    else -> "${rangeLabel}暂无阅读记录"
                }, color = colors.onSurfaceVariant, fontSize = 13.sp)
            }
        }
        itemsIndexed(ordered, key = { _, row ->
            val book = row.entry.manga
            "rank:${book.sourceId.length}:${book.sourceId}${book.id}"
        }, contentType = { _, _ -> "time-row" }) { index, row ->
            val (entry, duration) = row
            val share = if (byDays) row.readingDays.toFloat() / activeDays
                else if (visibleTotal > 0L) (duration.toDouble() / visibleTotal).toFloat().coerceIn(0f, 1f) else 0f
            ReadingTimeRow(entry, duration, share, index + 1, rankGutter, today, day != null, repository,
                dayCount = row.readingDays.takeIf { byDays },
                onJournal = if (entry.days.isEmpty()) null else ({
                    journalBook = entry.manga.sourceId to entry.manga.id
                })) {
                onOpenManga(entry.manga)
                dismiss()
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
        val wide = desktop && maxWidth >= 710.dp * LocalDensity.current.fontScale.coerceAtLeast(1f) && maxHeight >= 310.dp
        if (wide) {
            Column(Modifier.fillMaxWidth().height(maxHeight.coerceAtMost(548.dp)).padding(horizontal = 20.dp)) {
                periods()
                Row(Modifier.weight(1f).fillMaxWidth().padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val metricsScroll = wideMetrics
                    Box(Modifier.weight(1.15f).fillMaxHeight()) {
                        Column(Modifier.fillMaxSize().padding(end = 10.dp).verticalScroll(metricsScroll)) {
                            summary()
                            calendar()
                        }
                        DesktopVerticalScrollbar(metricsScroll, Modifier.align(Alignment.CenterEnd))
                    }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(colors.outlineVariant.copy(alpha = .45f)))
                    val rankingScroll = wideList
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        LazyColumn(Modifier.fillMaxSize().padding(end = 8.dp), state = rankingScroll, content = ranks)
                        DesktopVerticalScrollbar(rankingScroll, Modifier.align(Alignment.CenterEnd))
                    }
                }
            }
        } else {
            val list = narrowList
            LazyColumn(
                state = list, modifier = Modifier.fillMaxWidth().heightIn(max = 620.dp).navigationBarsPadding(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
            ) {
                item(key = "period") { periods() }
                item(key = "summary") { summary() }
                item(key = "daily-time") { calendar() }
                ranks()
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ReadingTimeSummary(millis: Long, activeDays: Int, books: Int, range: String, longest: Int?, average: Long?) {
    val colors = MaterialTheme.colorScheme
    val duration = mangaNumberText(readingDuration(millis))
    val display = remember(duration) {
        buildAnnotatedString {
            append(duration)
            duration.text.forEachIndexed { i, char ->
                if (char.isDigit()) addStyle(SpanStyle(fontSize = 34.sp, fontWeight = FontWeight.SemiBold), i, i + 1)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 20.dp).clearAndSetSemantics {
        contentDescription = "${range}阅读 ${duration.text}，活跃 $activeDays 天，$books 部作品。" +
            (average?.let { "日均 ${readingDuration(it)}。" } ?: "") +
            (longest?.let { "最长连续阅读 $it 天。" } ?: "") + "仅累计前台阅读时间。"
    }) {
        Text("${range}阅读", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(display, color = colors.primary, fontSize = 17.sp, lineHeight = 42.sp)
        FlowRow(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(mangaNumberText("活跃 $activeDays 天"), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(mangaNumberText("$books 部作品"), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            if (longest != null) Text(mangaNumberText("最长连读 $longest 天"), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
            if (average != null) Text(mangaNumberText("日均 ${readingDuration(average)}"), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ReadingPeak(date: LocalDate, today: LocalDate, millis: Long, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(date) { MutableInteractionSource() }
    val label = formatUiDate(date, if (date.year == today.year) "M月d日" else "yyyy/M/d")
    val duration = readingDuration(millis)
    key(date) {
        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp).clip(RoundedCornerShape(14.dp))
            .background(colors.secondaryContainer)
            .clickable(interactionSource = interaction, indication = null, role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = "查看$label 的阅读排行", onClick = onSelect)
            .motionPress(interaction, pressedScale = .99f)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("读得最久的一天", style = MaterialTheme.typography.labelMedium, color = colors.onSecondaryContainer)
                Text(mangaNumberText("$label · $duration"), style = MaterialTheme.typography.titleMedium,
                    color = colors.onSecondaryContainer)
            }
            Text("看排行", style = MaterialTheme.typography.labelLarge, color = colors.onSecondaryContainer)
        }
    }
}

private data class WeekdayReading(val days: Int, val millis: Long, val latest: LocalDate?)

@Composable
private fun ReadingWeekdays(calendar: ReadingCalendar, start: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit) {
    val weekdays = remember(calendar, start) {
        val totals = MutableList(7) { WeekdayReading(0, 0L, null) }
        for (date in calendar.dates) {
            if (date < start) continue
            val index = date.dayOfWeek.isoDayNumber - 1
            val previous = totals[index]
            val duration = calendar.millis.getValue(date.toString())
            totals[index] = WeekdayReading(previous.days + 1,
                previous.millis + duration.coerceAtMost(Long.MAX_VALUE - previous.millis), date)
        }
        totals
    }
    val names = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    val peak = weekdays.indices.maxByOrNull { weekdays[it].millis } ?: 0
    val maximum = weekdays[peak].millis.coerceAtLeast(1L)
    var picked by remember(start, today) { mutableIntStateOf(-1) }
    val choice = picked.takeIf { it in weekdays.indices && weekdays[it].days > 0 } ?: peak
    val colors = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    val feedback = rememberFeelFeedback()
    val motion = LocalMotionEnabled.current
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Keep the whole week visible. Below seven complete targets, turn the
        // same values into labelled rows instead of hiding days off the edge.
        val stacked = maxWidth < maxOf(44.dp, 34.dp * scale) * 7
        val item: @Composable (Int, WeekdayReading, Modifier) -> Unit = { index, reading, bounds ->
            val chosen = choice == index
            val interaction = remember { MutableInteractionSource() }
            val ink = animateFloatAsState(if (chosen) 1f else 0f,
                if (motion) tween(MangaMotion.Quick) else snap(), label = "weekday")
            val label = names[index]
            val action = bounds.clip(RoundedCornerShape(10.dp))
                .clickable(interactionSource = interaction, indication = null, enabled = reading.days > 0,
                    role = androidx.compose.ui.semantics.Role.RadioButton, onClick = {
                        if (!chosen) {
                            picked = index
                            feedback.perform(FeelEvent.Selection)
                        }
                    })
                .semantics(mergeDescendants = true) {
                    selected = chosen
                    stateDescription = "读过 ${reading.days} 天，共 ${readingDuration(reading.millis)}"
                }
                .motionPress(interaction, enabled = reading.days > 0, pressedScale = if (stacked) .99f else .96f)
            if (stacked) Row(action.heightIn(min = 44.dp).padding(horizontal = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodyMedium,
                    color = if (chosen) colors.primary else colors.onSurfaceVariant,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal)
                Canvas(Modifier.weight(1f).height(10.dp)) {
                    val radius = CornerRadius(5.dp.toPx())
                    drawRoundRect(colors.surfaceVariant, cornerRadius = radius)
                    if (reading.millis > 0L) {
                        val width = size.width * (reading.millis.toDouble() / maximum).toFloat()
                        val muted = if (access.increaseContrast) colors.onSurfaceVariant else
                            lerp(colors.surface, colors.primary, .42f)
                        val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl)
                            size.width - width else 0f
                        drawRoundRect(lerp(muted, colors.primary, ink.value), Offset(x, 0f), Size(width, size.height), radius)
                    }
                }
                Text(if (reading.millis > 0L) readingDuration(reading.millis) else "—",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (chosen) colors.primary else colors.onSurfaceVariant)
            } else Column(action.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Canvas(Modifier.width(18.dp).height(86.dp)) {
                    val radius = CornerRadius(5.dp.toPx())
                    drawRoundRect(colors.surfaceVariant, cornerRadius = radius)
                    if (reading.millis > 0L) {
                        val height = size.height * (reading.millis.toDouble() / maximum).toFloat()
                        val muted = if (access.increaseContrast) colors.onSurfaceVariant else
                            lerp(colors.surface, colors.primary, .42f)
                        drawRoundRect(lerp(muted, colors.primary, ink.value),
                            Offset(0f, size.height - height), Size(size.width, height), radius)
                    }
                }
                Text(label, color = if (chosen) colors.primary else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal)
            }
        }
        if (stacked) Column(Modifier.fillMaxWidth()) {
            weekdays.forEachIndexed { index, reading -> item(index, reading, Modifier.fillMaxWidth()) }
        } else Row(Modifier.fillMaxWidth()) {
            weekdays.forEachIndexed { index, reading -> item(index, reading, Modifier.weight(1f)) }
        }
    }
    val selectedDay = weekdays[choice].latest
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        MotionSwap(choice, scaleContent = false) { index ->
            val value = weekdays[index]
            Text(mangaNumberText("${names[index]} · 读过 ${value.days} 天 · 共 ${readingDuration(value.millis)}"),
                style = MaterialTheme.typography.titleSmall)
        }
        if (selectedDay != null) MotionTextButton(onClick = { onDay(selectedDay) },
            modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text("最近一次 · ${readingHistoryDay(selectedDay, today)}排行")
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(start = 6.dp).size(16.dp))
        }
    }
}

/**
 * Adapt react-activity-calendar's continuous dates, weekday padding and week-column layout.
 * The foreground-time store supplies every value; fixed time levels never fabricate activity.
 */
@Composable
private fun ReadingHeatmap(
    calendar: ReadingCalendar, firstDay: LocalDate, today: LocalDate,
    focusedDay: LocalDate?, onSelectDay: (LocalDate) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val density = androidx.compose.ui.platform.LocalDensity.current
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val measurer = rememberTextMeasurer()
    val daily = calendar.millis
    // Monday-first, with missing dates at level zero and out-of-range padding left blank.
    val calendarStart = remember(firstDay) { firstDay.minusDays(firstDay.dayOfWeek.isoDayNumber - 1L) }
    val dayCount = daysBetween(calendarStart, today).toInt() + 1
    val weeks = (dayCount + 6) / 7
    // Day/week/month views use a familiar seven-column calendar; long ranges keep GitHub weeks.
    val compactCalendar = daysBetween(firstDay, today) < 32L
    val monthLabels = remember(calendarStart, firstDay, weeks) {
        buildList {
            var previousMonth = -1
            repeat(weeks) { week ->
                val date = maxOf(firstDay, calendarStart.plusWeeks(week.toLong()))
                if (date.monthNumber != previousMonth) {
                    add(week to ("${date.monthNumber}月"))
                    previousMonth = date.monthNumber
                }
            }
        }
    }
    val selectedDay = focusedDay ?: today
    val selectDate by rememberUpdatedState(onSelectDay)
    var previewDay by remember(firstDay, today) { mutableStateOf<LocalDate?>(null) }
    val booksByDay = calendar.books
    val motion = LocalMotionEnabled.current
    val feedback = rememberFeelFeedback()
    fun selectDay(date: LocalDate) {
        previewDay = null
        if (date == focusedDay || firstDay == today) return
        selectDate(date)
        feedback.perform(FeelEvent.Selection)
    }
    val selectedMillis = daily[selectedDay.toString()] ?: 0L
    val displayDay = previewDay ?: selectedDay
    val displayKey = displayDay.toString()
    val displayBooks = booksByDay[displayKey] ?: 0
    val scroll = rememberScrollState()
    val desktop = platformKind == PlatformKind.DESKTOP
    val chartFocus = remember { FocusRequester() }
    var chartFocused by remember { mutableStateOf(false) }
    val ink = lerp(colors.primary, mangaStatusColors().activity, .38f)
    val strong = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val levels = listOf(lerp(colors.surface, colors.onSurface, if (strong) .12f else .065f),
        lerp(colors.surface, ink, .27f), lerp(colors.surface, ink, .47f), lerp(colors.surface, ink, .72f), ink)
    fun level(millis: Long): Int = when {
        millis <= 0L -> 0
        millis < 15 * 60_000L -> 1
        millis < 30 * 60_000L -> 2
        millis < 60 * 60_000L -> 3
        else -> 4
    }
    val cellLevels = remember(calendarStart, firstDay, dayCount, daily) {
        IntArray(dayCount) { index ->
            val date = calendarStart.plusDays(index.toLong())
            if (date.isBefore(firstDay)) -1 else level(daily[date.toString()] ?: 0L)
        }
    }
    val labelHeight = 20.dp * fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val weekdayWidth = if (compactCalendar) 0.dp else 22.dp * fontScale
        val viewport = (maxWidth - weekdayWidth).coerceAtLeast(1.dp)
        val gap = if (compactCalendar) 6.dp else 3.dp
        val block = if (compactCalendar) (viewport / 7f - gap).coerceIn(20.dp, 40.dp)
            else if (weeks > 16) 14.dp else
            (viewport / weeks.coerceAtLeast(1).toFloat() - 3.dp).coerceIn(12.dp, 22.dp)
        val step = block + gap
        val columns = if (compactCalendar) 7 else weeks
        val rows = if (compactCalendar) weeks else 7
        val chartWidth = step * columns - gap
        val chartHeight = labelHeight + step * rows - gap
        val stepPx = with(density) { step.toPx() }
        val blockPx = with(density) { block.toPx() }
        val labelPx = with(density) { labelHeight.toPx() }
        fun hitDay(point: Offset): LocalDate? {
            val y = point.y - labelPx
            if (point.x < 0f || y < 0f || point.x % stepPx >= blockPx || y % stepPx >= blockPx) return null
            val col = (point.x / stepPx).toInt()
            val row = (y / stepPx).toInt()
            if (col !in 0 until columns || row !in 0 until rows) return null
            val index = if (compactCalendar) row * 7L + col else col * 7L + row
            return calendarStart.plusDays(index).takeIf { it in firstDay..today }
        }
        val hover = if (!desktop) Modifier else Modifier.pointerInput(firstDay, today, stepPx, blockPx, labelPx) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Exit || event.type == PointerEventType.Scroll) previewDay = null
                    else if (event.type == PointerEventType.Move || event.type == PointerEventType.Enter) {
                        val cursor = event.changes.firstOrNull { it.type == PointerType.Mouse && !it.pressed }
                        previewDay = if (scroll.isScrollInProgress) null else cursor?.let { hitDay(it.position) }
                    }
                }
            }
        }
        val selectedIndex = daysBetween(calendarStart, selectedDay).toInt()
        val target = if (compactCalendar) Offset((selectedIndex % 7).toFloat(), (selectedIndex / 7).toFloat())
            else Offset((selectedIndex / 7).toFloat(), (selectedIndex % 7).toFloat())
        val marker = remember(firstDay, today) { Animatable(target, Offset.VectorConverter) }
        val strength = remember(firstDay, today) { Animatable(1f) }
        LaunchedEffect(target, motion) {
            if (!motion) {
                marker.snapTo(target)
                strength.snapTo(1f)
            } else if ((marker.value - target).getDistanceSquared() <= 2.05f) {
                strength.snapTo(1f)
                marker.animateTo(target, spring(MangaMotion.NavigationDamping, MangaMotion.PanelStiffness))
            } else {
                // A tap on a distant date should not trail across unrelated weeks.
                marker.snapTo(target)
                strength.snapTo(.4f)
                strength.animateTo(1f, tween(MangaMotion.Quick))
            }
        }
        LaunchedEffect(firstDay, today, scroll.maxValue, selectedDay) {
            if (!desktop && focusedDay == null) scroll.scrollTo(scroll.maxValue) else {
                val left = with(density) { (step * target.x).roundToPx() }
                val right = left + with(density) { block.roundToPx() }
                val available = with(density) { viewport.roundToPx() }
                val next = if (left < scroll.value) left else if (right > scroll.value + available) right - available else scroll.value
                if (next != scroll.value) scroll.scrollTo(next.coerceIn(0, scroll.maxValue))
            }
        }
        val keyboard = if (!desktop) Modifier else Modifier.focusRequester(chartFocus).onFocusChanged { chartFocused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false else {
                    val date = when (event.key) {
                        Key.MoveHome -> firstDay
                        Key.MoveEnd -> today
                        Key.DirectionLeft -> selectedDay.minusDays(if (compactCalendar) 1L else 7L)
                        Key.DirectionRight -> selectedDay.plusDays(if (compactCalendar) 1L else 7L)
                        Key.DirectionUp -> selectedDay.minusDays(if (compactCalendar) 7L else 1L)
                        Key.DirectionDown -> selectedDay.plusDays(if (compactCalendar) 7L else 1L)
                        else -> null
                    }
                    if (date == null) false else {
                        val destination = date.coerceIn(firstDay, today)
                        val explicitBoundary = event.key == Key.MoveHome || event.key == Key.MoveEnd
                        // A blocked arrow moves nothing; it must not drill the overview into that day.
                        if (explicitBoundary || destination != selectedDay) selectDay(destination)
                        else previewDay = null
                        true
                    }
                }
            }.focusable()
        Row(Modifier.fillMaxWidth()) {
            if (!compactCalendar) Canvas(Modifier.width(weekdayWidth).height(chartHeight)) {
                listOf(0 to "一", 2 to "三", 4 to "五").forEach { (row, label) ->
                    drawText(measurer.measure(label, TextStyle(fontSize = 10.sp, color = colors.onSurfaceVariant)),
                        topLeft = Offset(0f, labelHeight.toPx() + row * step.toPx() + (block.toPx() - 10.sp.toPx()) / 2f))
                }
            }
            Box(Modifier.weight(1f).horizontalScroll(scroll)) {
                Canvas(Modifier.width(chartWidth).height(chartHeight).then(keyboard).then(hover)
                    .pointerInput(firstDay, today, stepPx, blockPx, labelPx, feedback, focusedDay) {
                        detectTapGestures { position ->
                            hitDay(position)?.let { date ->
                                if (desktop) chartFocus.requestFocus()
                                selectDay(date)
                            }
                        }
                    }.semantics {
                        contentDescription = "每日阅读时长热力图。颜色由少至多：0、少于15分钟、15至30分钟、30至60分钟、至少60分钟。"
                        stateDescription = "${selectedDay.year}年${selectedDay.monthNumber}月${selectedDay.dayOfMonth}日 ${readingDuration(selectedMillis)}"
                        onClick("查看今天") { selectDay(today); true }
                        customActions = listOf(
                            CustomAccessibilityAction("前一天") {
                                if (selectedDay.isAfter(firstDay)) { selectDay(selectedDay.minusDays(1)); true } else false
                            },
                            CustomAccessibilityAction("后一天") {
                                if (selectedDay.isBefore(today)) { selectDay(selectedDay.plusDays(1)); true } else false
                            })
                    }) {
                    if (compactCalendar) listOf("一", "二", "三", "四", "五", "六", "日").forEachIndexed { column, label ->
                        val text = measurer.measure(label, TextStyle(fontSize = 10.sp, color = colors.onSurfaceVariant))
                        drawText(text, topLeft = Offset(column * step.toPx() + (block.toPx() - text.size.width) / 2f, 0f))
                    } else monthLabels.forEach { (column, label) ->
                        drawText(measurer.measure(label, TextStyle(fontSize = 10.sp, color = colors.onSurfaceVariant)),
                            topLeft = Offset(column * step.toPx(), 0f))
                    }
                    repeat(dayCount) { index ->
                        val intensity = cellLevels[index]
                        if (intensity >= 0) {
                            val column = if (compactCalendar) index % 7 else index / 7
                            val row = if (compactCalendar) index / 7 else index % 7
                            val point = Offset(column * step.toPx(), labelHeight.toPx() + row * step.toPx())
                            drawRoundRect(levels[intensity], point,
                                Size(block.toPx(), block.toPx()), CornerRadius(2.dp.toPx()))
                        }
                    }
                }
                Canvas(Modifier.width(chartWidth).height(chartHeight)) {
                    previewDay?.takeIf { it != selectedDay }?.let { date ->
                        val index = daysBetween(calendarStart, date).toInt()
                        val col = if (compactCalendar) index % 7 else index / 7
                        val row = if (compactCalendar) index / 7 else index % 7
                        drawRoundRect(colors.onSurface.copy(alpha = if (strong) .36f else .18f),
                            Offset(col * stepPx, labelPx + row * stepPx), Size(blockPx, blockPx), CornerRadius(2.dp.toPx()))
                    }
                    val stroke = if (strong || chartFocused) 2.dp.toPx() else 1.3.dp.toPx()
                    val position = marker.value * step.toPx() + Offset(stroke / 2f, labelHeight.toPx() + stroke / 2f)
                    val side = block.toPx() - stroke
                    drawRoundRect(colors.onSurface.copy(alpha = .9f * strength.value), position,
                        Size(side, side), CornerRadius(2.dp.toPx()), style = Stroke(stroke))
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val dayLabel = when {
            displayDay == today -> "今天"
            displayDay.year != today.year -> formatUiDate(displayDay, "yyyy/M/d")
            else -> "${displayDay.monthNumber}月${displayDay.dayOfMonth}日"
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(mangaNumberText(dayLabel), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            Text(if (displayBooks > 0) "$displayBooks 部作品" else "暂无记录", fontSize = 12.sp, color = colors.onSurfaceVariant)
        }
        Text(mangaNumberText(readingDuration(daily[displayKey] ?: 0L)), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.onSurface)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        if (firstDay < today) Text(when {
            desktop -> "悬停预览 · 点击查看当天排行"
            firstDay.isBefore(today.minusDays(112)) -> "左右滑动 · 点日期看排行"
            else -> "点日期看当天排行"
        }, Modifier.weight(1f), fontSize = 10.sp, color = colors.onSurfaceVariant)
        else Spacer(Modifier.weight(1f))
        Text("少", fontSize = 10.sp, color = colors.onSurfaceVariant)
        Canvas(Modifier.width(62.dp).height(10.dp).clearAndSetSemantics { }) {
            levels.forEachIndexed { index, color ->
                drawRoundRect(color, Offset(index * 13.dp.toPx(), 0f),
                    Size(10.dp.toPx(), 10.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
        }
        Text("多", fontSize = 10.sp, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun WorkReadingJournal(
    entry: ReadingActivity, period: String, start: LocalDate, today: LocalDate, repository: MangaRepository,
    onBack: () -> Unit, onDay: (LocalDate) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dates = remember(entry.days, start, today) {
        entry.days.mapNotNull { (key, millis) ->
            if (millis <= 0L) return@mapNotNull null
            val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
            if (date in start..today && date.toString() == key) date to millis else null
        }.sortedByDescending { it.first }
    }
    var longestFirst by remember { mutableStateOf(false) }
    val shown = remember(dates, longestFirst) { if (longestFirst) dates.sortedByDescending { it.second } else dates }
    val sum = remember(dates) { dates.fold(0L) { total, row -> total.plusReading(row.second) } }
    val max = remember(dates) { dates.maxOfOrNull { it.second } ?: 1L }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        MotionIconButton(onClick = onBack, modifier = Modifier.size(48.dp), tooltip = "返回阅读统计") {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回阅读统计", Modifier.size(20.dp))
        }
        Text("$period · 阅读日记", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
    }
    val list = key(longestFirst) { rememberLazyListState() }
    Box(Modifier.fillMaxWidth().heightIn(max = 520.dp).navigationBarsPadding()) {
        LazyColumn(Modifier.fillMaxWidth(), state = list, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)) {
            item("journal-heading") {
                Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    MangaCover(entry.manga, repository, Modifier.width(58.dp).height(82.dp).mangaCoverCard(8.dp, shadowRadius = 4.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(entry.manga.title, style = MaterialTheme.typography.titleLarge, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(mangaNumberText("${dates.size} 个阅读日 · ${readingDuration(sum)}"),
                            style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                    }
                }
                if (dates.size > 1) MotionTabs(if (longestFirst) 1 else 0, listOf("最近阅读", "用时最多"),
                    { longestFirst = it == 1 }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    treatment = MotionTabTreatment.Soft, controlHeight = 48.dp)
                Text(if (dates.isEmpty()) "该时段暂无按日记录" else "点日期查看当天全部作品排行",
                    Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            itemsIndexed(shown, key = { _, pair -> pair.first.toString() }) { _, pair ->
                val (date, time) = pair
                Column(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button,
                    onClickLabel = "查看当天排行", onClick = { onDay(date) }).heightIn(min = 56.dp).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(mangaNumberText(readingHistoryDay(date, today)), Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium)
                        Text(mangaNumberText(readingDuration(time)), style = mangaMetricValueStyle(), color = colors.primary)
                    }
                    Box(Modifier.fillMaxWidth().height(3.dp).background(colors.surfaceVariant)) {
                        Box(Modifier.fillMaxWidth(time.toFloat() / max).fillMaxHeight().background(colors.primary))
                    }
                }
            }
        }
        if (platformKind == PlatformKind.DESKTOP) Box(Modifier.matchParentSize()) {
            DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun ReadingTimeRow(
    entry: ReadingActivity,
    duration: Long,
    share: Float,
    rank: Int,
    rankGutter: Dp,
    today: LocalDate,
    singleDay: Boolean,
    repository: MangaRepository,
    dayCount: Int?,
    onJournal: (() -> Unit)?,
    onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember(entry.manga.id) { MutableInteractionSource() }
    val fill = animateFloatAsState(share, if (LocalMotionEnabled.current) tween(MangaMotion.Content) else snap(),
        label = "rank-fraction")
    val shareLabel = if (share > 0f && share < .01f) "不足1%" else "${(share * 100f).roundToInt()}%"
    Row(Modifier.fillMaxWidth()
        .clickable(interactionSource = interactions, indication = null,
            onClickLabel = "打开作品 ${entry.manga.title}", onClick = onOpen)
        .semantics(mergeDescendants = true) {
            stateDescription = if (dayCount != null) "占所选时段活跃日的 $shareLabel" else "占所选时段阅读时间 $shareLabel"
        }
        .motionPress(interactions, pressedScale = .99f).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(rank.toString(), style = mangaMetricValueStyle(), color = colors.onSurfaceVariant,
            modifier = Modifier.width(rankGutter).clearAndSetSemantics { })
        MangaCover(entry.manga, repository, Modifier.width(38.dp).height(52.dp).mangaCoverCard(7.dp, shadowRadius = 5.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(entry.manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), color = colors.onSurface,
                    fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                Text(mangaNumberText(if (dayCount == null) readingDuration(duration) else "$dayCount 天"),
                    color = colors.onSurface, fontSize = 12.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.weight(1f).height(3.dp)) {
                    val radius = CornerRadius(size.height * .5f)
                    drawRoundRect(colors.onSurface.copy(alpha = .055f), cornerRadius = radius)
                    val extent = fill.value.coerceIn(0f, 1f)
                    if (extent > 0f) drawRoundRect(colors.primary.copy(alpha = .54f),
                        size = Size(size.width * extent, size.height), cornerRadius = radius)
                }
                Text(when {
                    dayCount != null -> readingDuration(duration)
                    singleDay -> shareLabel
                    else -> lastReadLabel(entry.lastReadAt, today)
                }, color = colors.onSurfaceVariant,
                    fontSize = 10.sp, lineHeight = 14.sp, maxLines = 1)
            }
        }
        if (onJournal != null) {
            val label = "查看《${entry.manga.title}》阅读日记"
            MotionIconButton(onClick = onJournal, modifier = Modifier.size(48.dp), tooltip = label) {
                Icon(Icons.Outlined.Schedule, label, Modifier.size(18.dp), tint = colors.primary)
            }
        }
    }
}

private fun readingDuration(millis: Long): String {
    if (millis <= 0L) return "0 分钟"
    val minutes = millis / 60_000L
    if (minutes == 0L) return "不足 1 分钟"
    if (minutes < 60L) return "$minutes 分钟"
    val hours = minutes / 60L
    val rest = minutes % 60L
    return if (rest == 0L) "$hours 小时" else "$hours 小时 $rest 分"
}

private fun lastReadLabel(timestamp: Long, today: LocalDate): String {
    if (timestamp <= 0L) return "暂无"
    val date = localDateAt(timestamp)
    return when (val days = daysBetween(date, today)) {
        0L -> "今天"
        1L -> "昨天"
        in 2L..13L -> "$days 天前"
        else -> formatUiDate(date, "yyyy/M/d")
    }
}
