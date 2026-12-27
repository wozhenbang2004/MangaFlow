package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.ManagementProgressTrack
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import dev.mangaflow.ui.platform.withDayOfYear
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

private enum class Metric(val label: String) {
    BOOK("作品"), DATE("逐日"), TOPIC("题材"), CHAPTER("章节"), MARK("书签"), FILE("离线");
    val timed get() = this == BOOK || this == DATE || this == TOPIC
}

private enum class Period(val label: String) {
    TODAY("今天"), WEEK("近 7 天"), MONTH("近 30 天"), YEAR("今年"), RETAINED("保留的日期");
    fun start(today: LocalDate) = when (this) {
        TODAY -> today
        WEEK -> today.minusDays(6L)
        MONTH -> today.minusDays(29L)
        YEAR -> today.withDayOfYear(1)
        RETAINED -> LocalDate(1970, 1, 1)
    }.toString()
}

private fun durationLabel(millis: Long): String {
    val minutes = millis / 60_000L
    return when {
        millis in 1L..999L -> "不足 1 秒"
        millis < 60_000L -> "${millis / 1000} 秒"
        minutes < 60 -> "$minutes 分钟"
        minutes % 60 == 0L -> "${minutes / 60} 小时"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分钟"
    }
}

private fun elapsedLabel(millis: Long, spoken: Long) = durationLabel(millis) +
    if (spoken > 0L) " · 其中朗读 ${durationLabel(spoken)}" else ""

private class BookRow(val book: NovelBook, var amount: Long = 0L, val spoken: Long = 0L)
private class Group(val label: String, var count: Int = 0, var amount: Long = 0L, var spoken: Long = 0L)
private class Ranking(
    val total: Long, val spoken: Long, val count: Int, val books: List<BookRow>, val groups: List<Group>,
)

/** The same source and native id must own the cursor, dates and any richer shelf metadata.
 * A title or chapter timestamp is never evidence of time spent on a particular book. */
private suspend fun ranking(
    library: NovelLibraryState, summary: NovelReadingSummary?, readable: Map<NovelBookKey, NovelCheckpoint>,
    metric: Metric, period: Period, today: LocalDate, selection: String?,
): Ranking {
    val context = currentCoroutineContext()
    if (!metric.timed) {
        val records = when (metric) {
            Metric.CHAPTER -> library.chapterProgress.asSequence().map { it.book }
            Metric.MARK -> library.bookmarks.asSequence().map { it.book }
            else -> library.downloads.asSequence().map { it.book }
        }
        val rows = linkedMapOf<NovelBookKey, BookRow>()
        for ((index, book) in records.withIndex()) {
            if (index % 128 == 0) context.ensureActive()
            rows.getOrPut(book.key) { BookRow(book) }.amount++
        }
        val sorted = rows.values.sortedByDescending { it.amount }
        return Ranking(sorted.sumOf { it.amount }, 0L, sorted.size, sorted, emptyList())
    }

    val first = period.start(today)
    val last = today.toString()
    val days = summary?.days.orEmpty()
    val speech = summary?.spoken.orEmpty()
    val shelf = if (metric == Metric.TOPIC) library.saved.associateBy { it.key } else emptyMap()
    val groups = linkedMapOf<String, Group>()
    val rows = mutableListOf<BookRow>()
    var total = 0L
    var spoken = 0L
    var titles = 0
    for ((key, point) in readable) {
        context.ensureActive()
        val owner = key.homeResumeKey()
        val dates = days[owner] ?: continue
        val topics = if (metric == Metric.TOPIC)
            point.book.topics.ifEmpty { shelf[key]?.topics.orEmpty() }.distinct() else emptyList()
        if (metric == Metric.TOPIC && (topics.isEmpty() || selection != null && selection !in topics)) continue
        var time = 0L
        var voice = 0L
        for ((day, millis) in dates) {
            if (day < first || day > last || metric == Metric.DATE && selection != null && selection != day) continue
            val narrated = speech[owner]?.get(day) ?: 0L
            time += millis
            voice += narrated
            if (metric == Metric.DATE && selection == null) {
                val group = groups.getOrPut(day) { Group(day) }
                group.count++
                group.amount += millis
                group.spoken += narrated
            }
        }
        if (time <= 0L) continue
        total += time
        spoken += voice
        titles++
        if (metric == Metric.BOOK || selection != null) rows += BookRow(point.book, time, voice)
        else for (topic in topics) groups.getOrPut(topic) { Group(topic) }.count++
    }
    val ordered = if (metric == Metric.DATE) groups.values.sortedByDescending { it.label }
        else groups.values.sortedByDescending { it.count }
    return Ranking(total, spoken, titles, rows.sortedByDescending { it.amount }, ordered)
}

@Composable
internal fun NovelStatsSheet(
    library: NovelLibraryState, activity: NovelReadingActivity, readable: Map<NovelBookKey, NovelCheckpoint>,
    sourceLabel: (String) -> String, active: Boolean, onOpen: (NovelBook) -> Unit,
    onResume: (NovelCheckpoint) -> Unit, onDismiss: () -> Unit,
) {
    val summary by activity.summary.collectAsStateWithLifecycle()
    var today by remember { mutableStateOf(localToday()) }
    LaunchedEffect(active) {
        while (active) {
            today = localToday()
            delay(60_000L)
        }
    }
    var category by rememberSaveable { mutableIntStateOf(Metric.BOOK.ordinal) }
    var window by rememberSaveable { mutableIntStateOf(Period.WEEK.ordinal) }
    var selection by rememberSaveable { mutableStateOf<String?>(null) }
    val metric = Metric.entries[category]
    val period = Period.entries[window]
    val filter = selection
    val data = summary
    val usable = !library.readUnavailable && (!metric.timed || data != null && !data.unavailable)
    // Drop the previous result immediately on a restore or deletion. Work never mutates
    // library lists or publishes an old ranking into a newer request.
    val result = remember(library, readable, data.takeIf { metric.timed }, metric, period, today, filter) {
        mutableStateOf<Ranking?>(null)
    }
    LaunchedEffect(active, usable, result) {
        if (active && usable && result.value == null) result.value = withContext(Dispatchers.Default) {
            ranking(library, data, readable, metric, period, today, filter)
        }
    }
    val report = result.value
    val backdrop = rememberHazeState()
    val mainList = rememberLazyListState()
    val details = key(filter) { rememberLazyListState() }
    // Do not clamp a restored position to the size of the loading placeholder.
    val list = if (report == null) rememberLazyListState() else if (filter == null) mainList else details
    val colors = MaterialTheme.colorScheme
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 566.dp) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        val enabled = active && accepts()
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
            .padding(horizontal = 18.dp, vertical = 8.dp)) {
            NovelPanelHeading("阅读统计", "本机轻小说", onClose = dismiss)
            if (library.readUnavailable) {
                EmptyMessage("本机记录暂不可读", "恢复读取后会显示真实的统计数据。")
                return@Column
            }
            NovelDiscoveryTabs(Metric.entries.map { it.label }, category, backdrop, Modifier.fillMaxWidth(), enabled) {
                if (active && it != category && accepts()) {
                    selection = null
                    category = it
                    mainList.requestScrollToItem(0)
                }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).mangaHazeSource(backdrop),
                state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item("overview") {
                    Column(Modifier.fillMaxWidth().background(colors.primary.copy(alpha = .07f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (metric.timed) {
                            var expanded by remember(enabled, filter) { mutableStateOf(false) }
                            Box {
                                MotionTextButton({
                                    if (filter == null) expanded = true else selection = null
                                }, enabled = enabled, contentPadding = PaddingValues(horizontal = 2.dp)) {
                                    Text(if (filter == null) period.label else "返回${metric.label}列表",
                                        Modifier.weight(1f, fill = false))
                                    if (filter == null) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                                }
                                AnchoredActionMenu(expanded && enabled, Period.entries.map { option ->
                                    ActionMenuEntry(option.label, selected = period == option) {
                                        if (active && accepts()) window = option.ordinal
                                    }
                                }, onDismiss = { expanded = false }, backdrop = backdrop, alignToStart = true)
                            }
                        }
                        val headline = when {
                            metric.timed && data?.unavailable == true -> "时长记录暂不可读"
                            report == null -> "正在整理记录…"
                            metric.timed -> elapsedLabel(report.total, report.spoken)
                            metric == Metric.MARK -> "${report.total} 枚书签"
                            metric == Metric.FILE -> "${report.total} 章离线内容"
                            else -> "${report.total} 章阅读记录"
                        }
                        if (filter != null && report != null && report.count > 0) {
                            Text("$filter · ${period.label}", style = MaterialTheme.typography.titleSmall)
                        }
                        Text(headline, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        if (report != null) {
                            val scope = when (metric) {
                                Metric.TOPIC -> "有来源标签的可续读版本，每个标签按版本计数"
                                Metric.DATE, Metric.BOOK -> "按本机日期统计可续读版本"
                                else -> "不同来源分别统计"
                            }
                            Text("${report.count} 本 · $scope", color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall)
                            if (report.count == 0) Text(when {
                                filter != null -> "这条记录已变化，请返回列表查看。"
                                metric == Metric.TOPIC -> "这段时间没有带题材标签的记录。"
                                metric.timed -> "这段时间没有逐日记录，可换个时间范围查看。"
                                else -> "暂无记录"
                            }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        if (data != null && !data.unavailable) {
                            Text("累计前台 ${elapsedLabel(data.total, data.narration)}",
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                            if (data.pending) Text("部分统计更改尚未保存，下次记录时会重试。",
                                color = colors.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (report != null) {
                    items(report.groups, key = { "group/${it.label}" }) { group ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).novelAction("查看${group.label}的作品") {
                            if (active && accepts() && selection == null) selection = group.label
                        }.padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${group.label} · ${group.count} 本", style = MaterialTheme.typography.titleSmall)
                                if (metric == Metric.DATE) Text(elapsedLabel(group.amount, group.spoken),
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                val share = if (metric == Metric.DATE) group.amount.toFloat() / report.total
                                    else group.count.toFloat() / report.count
                                ManagementProgressTrack(share, group.label, colors.primary,
                                    Modifier.fillMaxWidth().height(4.dp), interpolateSteps = false)
                            }
                            Icon(Icons.Outlined.ChevronRight, null, tint = colors.onSurfaceVariant)
                        }
                    }
                    items(report.books, key = { it.book.key.homeResumeKey() }) { row ->
                        val book = row.book
                        val point = readable[book.key]
                        val label = when {
                            metric.timed -> elapsedLabel(row.amount, row.spoken)
                            metric == Metric.MARK -> "${row.amount} 枚"
                            else -> "${row.amount} 章"
                        }
                        val id = book.key.homeResumeKey()
                        val visible by remember(list, id) {
                            derivedStateOf { list.layoutInfo.visibleItemsInfo.any { it.key == id } }
                        }
                        StatisticBook(book, point, sourceLabel(book.sourceId), label, row.amount.toFloat() / report.total,
                            enabled, visible, onOpen = { if (active && accepts()) onOpen(book) },
                            onResume = { if (active && accepts()) onResume(it) })
                    }
                }
                item("lifetime") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("书架 ${library.saved.size} · 追更 ${library.following.size} · 有记录 ${library.progress.size}",
                            style = MaterialTheme.typography.labelLarge)
                        if (data != null && !data.unavailable) {
                            Text("系统语音确认开始后才计入朗读。锁屏或切到后台会暂停。清除历史后保留累计，早期累计不补算到具体日期。",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatisticBook(
    book: NovelBook, point: NovelCheckpoint?, source: String, label: String, share: Float, enabled: Boolean,
    visible: Boolean, onOpen: () -> Unit, onResume: (NovelCheckpoint) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 280.dp * scale
        val iconOnly = maxWidth < 214.dp * scale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).novelAction("查看${book.title}目录", onOpen)
                .padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (wide) NovelCover(book, Modifier.size(36.dp, 54.dp).clip(RoundedCornerShape(6.dp)),
                    miniature = true, load = enabled && visible, cacheOnly = true)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(book.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val at = point?.let { " · ${it.chapter.title} · ${it.paragraphPosition()}" }.orEmpty()
                    Text(source + at, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(label, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    ManagementProgressTrack(share, label, colors.primary, Modifier.fillMaxWidth().height(4.dp),
                        interpolateSteps = false)
                }
            }
            val action = "续读${book.title} · $source"
            if (point == null) Icon(Icons.Outlined.ChevronRight, null, tint = colors.onSurfaceVariant)
            else if (iconOnly) MotionIconButton({ onResume(point) }, Modifier.size(44.dp), enabled, tooltip = action) {
                Icon(Icons.AutoMirrored.Outlined.MenuBook, action, Modifier.size(20.dp), tint = colors.primary)
            } else MotionTextButton({ onResume(point) }, Modifier.semantics { contentDescription = action },
                enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("续读") }
        }
    }
}
