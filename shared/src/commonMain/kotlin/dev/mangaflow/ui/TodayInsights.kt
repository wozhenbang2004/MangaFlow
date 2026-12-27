package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.MangaViewModel
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.platform.localToday
import kotlinx.datetime.LocalDate

@Composable
internal fun TodayFootprint(
    model: MangaViewModel, entries: List<TodayEntry>, modifier: Modifier = Modifier,
    onOpen: ((TodayEntry) -> Unit)? = null,
) {
    val activity by model.library.readingActivity.collectAsStateWithLifecycle()
    val novelDays = if (dev.mangaflow.platform.platformKind == dev.mangaflow.platform.PlatformKind.IOS) emptyMap()
        else model.services.novelReadingActivity.days.collectAsStateWithLifecycle().value
    val today = localToday()
    // Switching catalogues drops the previous display before the asynchronous calculation starts.
    val state = remember(entries, activity, today, novelDays) { mutableStateOf<FootprintArchive?>(null) }
    LaunchedEffect(state) { state.value = footprintArchive(entries, activity, today, novelDays) }
    val archive = state.value
    val scroll = rememberScrollState()
    var selectedYear by rememberSaveable { mutableIntStateOf(today.year) }
    var selectedMonth by rememberSaveable { mutableIntStateOf(0) }
    var selectedDay by rememberSaveable { mutableIntStateOf(0) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        if (archive == null) {
            if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.align(Alignment.Center).size(22.dp))
            return@BoxWithConstraints
        }
        val index = archive.years.indexOfFirst { it.year == selectedYear }.coerceAtLeast(0)
        val year = archive.years[index]
        val month = selectedMonth.takeIf { year.year == selectedYear && it in 1..12 } ?: 0
        val overview = year.months.getOrNull(month - 1) ?: year.all
        val day = if (month == 0 || selectedDay == 0) null else
            overview.daily.keys.firstOrNull { it.dayOfMonth == selectedDay }
        val details = remember(state, day) { mutableStateOf<FootprintPeriod?>(null) }
        LaunchedEffect(details) {
            if (day != null) details.value = footprintDay(entries, activity, day, novelDays)
        }
        val wide = maxWidth >= 720.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val side = if (wide) 28.dp else 16.dp
        val hasActivity = archive.years.any { it.all.duration > 0L || it.all.visitCount > 0 }
        if (!hasActivity && archive.cumulative.isEmpty()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("还没有足迹", style = MaterialTheme.typography.titleMedium)
                Text("阅读、观看或游玩后，可在这里回顾本机记录。", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@BoxWithConstraints
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = side, end = side, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            FootprintChart(year, month, overview, wide,
                earlier = archive.years.getOrNull(index + 1)?.year,
                later = archive.years.getOrNull(index - 1)?.year,
                currentMonth = if (year.year == today.year) today.monthNumber else 12,
                onYear = { selectedYear = it; selectedMonth = 0; selectedDay = 0 },
                onMonth = { selectedMonth = it; selectedDay = 0 })
            if (month != 0 && overview.daily.isNotEmpty()) {
                FootprintDates(LocalDate(year.year, month, 1), overview.daily, day) { selectedDay = it?.dayOfMonth ?: 0 }
            }
            val scope = when {
                day != null -> "$month 月 ${day.dayOfMonth} 日"
                month == 0 -> "全年"
                else -> "$month 月"
            }
            val period = if (day == null) overview else details.value
            // Keep the previous height, never the old rows, while the new date is projected.
            var occupied by remember(state, month, wide) { mutableIntStateOf(0) }
            if (period == null) {
                val reserved = with(LocalDensity.current) { occupied.toDp() }
                Box(Modifier.fillMaxWidth().heightIn(min = reserved), contentAlignment = Alignment.TopCenter) {
                    if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.size(22.dp))
                }
            } else Column(Modifier.fillMaxWidth().onSizeChanged { occupied = it.height },
                verticalArrangement = Arrangement.spacedBy(20.dp)) {
                if (period.byKind.isNotEmpty()) FootprintBreakdown(scope, period)
                if (wide && period.leaders.isNotEmpty() && period.visits.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                        Column(Modifier.weight(1f)) { ReadingLeaders(scope, period, onOpen) }
                        Column(Modifier.weight(1f)) { LastVisits(scope, period, onOpen) }
                    }
                } else {
                    if (period.leaders.isNotEmpty()) ReadingLeaders(scope, period, onOpen)
                    if (period.visits.isNotEmpty()) LastVisits(scope, period, onOpen)
                }
                if (hasActivity && period.duration == 0L && period.visitCount == 0) {
                    Text("这段时间没有记录，可切换月份或年份。", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FootprintTotals(archive.cumulative)
        }
        DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
    }
}

@Composable
private fun FootprintChart(
    year: FootprintYear, month: Int, period: FootprintPeriod, wide: Boolean, earlier: Int?, later: Int?,
    currentMonth: Int, onYear: (Int) -> Unit, onMonth: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val reading = year.all.duration > 0
    val brush = Brush.linearGradient(listOf(colors.primary.copy(alpha = .16f),
        colors.primary.copy(alpha = .055f), colors.tertiary.copy(alpha = .10f)))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(brush)
        .padding(horizontal = if (wide) 24.dp else 14.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (month != 0) "${year.year} 年 $month 月" else "${year.year} 年度足迹",
                Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            if (month != 0) MotionTextButton(onClick = { onMonth(0) }) { Text("全年") }
            if (earlier != null || later != null) {
                val previous = earlier?.let { "查看 $it 年" } ?: "更早一年"
                val next = later?.let { "查看 $it 年" } ?: "更新一年"
                MotionIconButton(onClick = { earlier?.let(onYear) }, enabled = earlier != null,
                    tooltip = previous, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, previous, Modifier.size(18.dp))
                }
                MotionIconButton(onClick = { later?.let(onYear) }, enabled = later != null,
                    tooltip = next, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, next, Modifier.size(18.dp))
                }
            }
        }
        Text(if (reading) "有日期记录的使用时长" else "最后一次访问落在这段时间的作品",
            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Text(if (reading) footprintDuration(period.duration) else "${period.visitCount} 部",
            style = if (wide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold, color = colors.primary)
        if (reading) Text("${period.books} 部作品  ·  活跃 ${period.days} 天  ·  最长连续 ${period.streak} 天",
            style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(14.dp))
        val values = year.months.map { if (reading) it.duration else it.visitCount.toLong() }
        val peak = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // A single strip on desktop. Wrap complete rows on compact windows so every month
            // stays keyboard-accessible and touch targets do not shrink to narrow bar widths.
            val cell = maxOf(44.dp, 28.dp * LocalDensity.current.fontScale) + 4.dp
            val columns = listOf(12, 6, 4, 3, 2).firstOrNull { cell * it.toFloat() <= maxWidth + 4.dp } ?: 1
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(12 / columns) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(columns) { column ->
                            val number = row * columns + column + 1
                            val amount = values[number - 1]
                            val label = if (reading) footprintDuration(amount) else "$amount 部作品"
                            MonthBar(number, label, amount.toFloat() / peak.toFloat(), number == month,
                                number <= currentMonth, Modifier.weight(1f)) { onMonth(if (month == number) 0 else number) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val best = period.peak
        val note = when {
            !reading -> "按最后一次访问归类，选择月份查看明细。"
            best != null && period.days > 1 ->
                "最活跃的一天  ·  ${best.first.monthNumber} 月 ${best.first.dayOfMonth} 日  ·  ${footprintDuration(best.second)}"
            else -> "按每日时长记录统计，选择月份查看明细。"
        }
        Text(note, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun MonthBar(
    number: Int, label: String, fraction: Float, active: Boolean, available: Boolean, modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val ink = when {
        !available -> colors.onSurfaceVariant.copy(alpha = .45f)
        active -> colors.onPrimary
        else -> colors.onSurface
    }
    Column(modifier.clip(RoundedCornerShape(9.dp))
        .background(if (active) colors.primary else colors.surface.copy(alpha = .38f))
        .preferencePointerSurface(interaction)
        .semantics {
            contentDescription = if (available) "$number 月，$label" else "$number 月，尚未开始"
            selected = active
        }
        .clickable(interactionSource = interaction, indication = null, enabled = available, role = Role.Button,
            onClickLabel = if (active) "回到全年" else "查看当月", onClick = onClick)
        .motionPress(interaction, available, pressedScale = .97f)
        .padding(horizontal = 6.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.BottomCenter) {
            if (fraction > 0f) Box(Modifier.fillMaxWidth(.62f).height(maxOf(3.dp, 32.dp * fraction))
                .background(if (active) ink else colors.primary, RoundedCornerShape(5.dp)))
        }
        Spacer(Modifier.height(4.dp))
        Text(number.toString(), Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.labelMedium, color = ink)
    }
}

@Composable
private fun ReadingLeaders(scope: String, period: FootprintPeriod, onOpen: ((TodayEntry) -> Unit)?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeading("$scope · 停留最久的作品")
        period.leaders.forEachIndexed { index, item ->
            FootprintLine(item.entry, "0${index + 1}", item.entry.kind.label + "  ·  " + footprintDuration(item.duration), onOpen)
        }
    }
}

@Composable
private fun LastVisits(scope: String, period: FootprintPeriod, onOpen: ((TodayEntry) -> Unit)?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeading("$scope · 各区最后访问")
        Text("按每部作品最后访问的时间归类，列出各区最近一部。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (kind in TodayKind.entries) {
            val group = period.visits[kind] ?: continue
            val day = formatInstantMillis(group.latest.lastAt, "M月d日")
            FootprintLine(group.latest, kind.label, "${group.count} 部  ·  最近 $day", onOpen)
        }
    }
}

@Composable
private fun FootprintLine(entry: TodayEntry, prefix: String, detail: String, onOpen: ((TodayEntry) -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(entry.key) { MutableInteractionSource() }
    val active = onOpen != null && entry.eligible
    val action = if (active) Modifier.preferencePointerSurface(interaction)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = entry.action, onClick = { onOpen?.invoke(entry) })
        .motionPress(interaction, pressedScale = .99f) else Modifier
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(action)
        .heightIn(min = 60.dp).padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(prefix, style = MaterialTheme.typography.labelLarge, color = colors.primary, fontWeight = FontWeight.SemiBold)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (active) Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun FootprintBreakdown(scope: String, period: FootprintPeriod) {
    val colors = MaterialTheme.colorScheme
    val tones = listOf(colors.primary, colors.tertiary, colors.secondary, colors.onSurfaceVariant)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeading("$scope · 各区时长")
        for ((kind, value) in period.byKind.toList().sortedByDescending { it.second }) {
            val fraction = (value.toDouble() / period.duration.coerceAtLeast(1L)).coerceIn(0.0, 1.0).toFloat()
            val percent = (fraction * 100f + .5f).toInt().let { if (it == 0) "不足 1%" else "$it%" }
            val elapsed = footprintDuration(value)
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(kind.label, Modifier.widthIn(min = 52.dp), style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(50))
                    .background(colors.surfaceContainerHighest)) {
                    Spacer(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(tones[kind.ordinal], RoundedCornerShape(50)))
                }
                Text("$elapsed · $percent", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun FootprintTotals(cumulative: Map<TodayKind, Long>) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (cumulative.isNotEmpty()) {
            SectionHeading("当前可见作品的时长记录")
            for (kind in TodayKind.entries) {
                val millis = cumulative[kind] ?: continue
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(kind.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(footprintDuration(millis), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        Text("年报只使用有日期的时长，重叠使用的各区分别计时。漫画、番剧的旧累计和游戏手动补记只计入合计。轻小说仅汇总可续读作品的逐日记录，旧累计可在小说统计查看。番剧、小说和游戏每部各保留最近 730 个有记录的日期。",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SectionHeading(title: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold)
}

internal fun footprintDuration(millis: Long): String {
    val minutes = millis / 60_000L
    return when {
        millis <= 0L -> "0 分钟"
        minutes == 0L -> "不足 1 分钟"
        minutes < 60L -> "$minutes 分钟"
        minutes % 60L == 0L -> "${minutes / 60} 小时"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分"
    }
}
