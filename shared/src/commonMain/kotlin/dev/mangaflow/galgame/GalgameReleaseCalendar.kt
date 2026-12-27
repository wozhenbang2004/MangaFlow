@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.mangaflow.galgame

import dev.mangaflow.ui.motion.MotionCheckOption
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.foundation.layout.Spacer
import dev.mangaflow.ui.RecoveryHint
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.isCompactLandscapeViewport
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.useLandscapeDestinationTabs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

private enum class GalCalendarView(val title: String, val endpoint: String, val empty: String, val icon: ImageVector) {
    MONTH("月历", "month", "本月暂无发行记录。", Icons.Outlined.CalendarMonth),
    UPCOMING("即将发售", "upcoming", "暂无即将发售的作品。", Icons.Outlined.NewReleases),
    PENDING("年内待定", "pending", "这一年暂无只确定年份的作品。", Icons.Outlined.HourglassEmpty),
    TBA("日期未定", "tba", "暂无发售日期未定的作品。", Icons.Outlined.HelpOutline),
}

private data class GalCalendarRequest(val view: GalCalendarView, val window: String?, val includeDoujin: Boolean)
private enum class GalReleasePrecision { DAY, MONTH, YEAR, UNKNOWN }

private data class GalCalendarWork(val game: GalOnlineGame, val release: LocalDate?, val precision: GalReleasePrecision)
private data class GalCalendarGroup(val id: String, val title: String?, val works: List<GalCalendarWork>, val truncated: Boolean = false)

private data class GalCalendarData(
    val groups: List<GalCalendarGroup>,
    val window: String? = null,
    val today: LocalDate? = null,
    val previousMonth: String? = null,
    val nextMonth: String? = null,
)

private data class GalCalendarSnapshot(val request: GalCalendarRequest, val data: GalCalendarData) : GalToolPage

private sealed interface GalCalendarResult {
    data class Ready(val data: GalCalendarData) : GalCalendarResult
    data class Failed(val message: String, val connectionIssue: Boolean) : GalCalendarResult
}

private val galCalendarSite = animePublicUrl("https://www.kungal.com/api/v1/release-calendar")
private val galCalendarMonthPattern = Regex("[0-9]{4}-(0[1-9]|1[0-2])")
private val galCalendarDayPattern = Regex("[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])")

// Official anonymous release calendar. Day precision is explicit, even when the date ends in -01.
// https://github.com/KunMoe/kun-galgame-forum/tree/27bb9dc/apps/api/internal/galgame/calendarapiv1
private suspend fun loadGalCalendar(context: PlatformContext, request: GalCalendarRequest): GalCalendarData {
    val url = galCalendarSite.newBuilder().apply {
        if (request.view != GalCalendarView.MONTH) addPathSegment(request.view.endpoint)
        addQueryParameter("include_nsfw", "false")
        addQueryParameter("include_doujin", request.includeDoujin.toString())
        request.window?.let { addQueryParameter(if (request.view == GalCalendarView.MONTH) "month" else "year", it) }
    }.build()
    return readGalKungal(context, url, AnimeSourceStage.CATALOG) { response ->
        check(response.optString("object") == "release_calendar_${request.view.endpoint}") { "鲲 Galgame 返回了其他日历。" }
        when (request.view) {
            GalCalendarView.MONTH -> {
                val month = checkNotNull(galCalendarMonth(response.optString("calendar_month")))
                check(request.window == null || month == request.window)
                GalCalendarData(
                    groups = listOf(response.calendarGroup(month, null, month = month)), window = month,
                    today = galCalendarDate(response.optString("today_date")),
                    previousMonth = galCalendarMonth(response.optString("prev_month"))
                        ?.takeIf { response.optBoolean("has_prev") && it < month },
                    nextMonth = galCalendarMonth(response.optString("next_month"))
                        ?.takeIf { response.optBoolean("has_next") && it > month },
                )
            }
            GalCalendarView.UPCOMING -> {
                val today = checkNotNull(galCalendarDate(response.optString("today_date")))
                val entries = checkNotNull(response.optJSONArray("entries"))
                val groups = entries.objects().mapNotNull { entry ->
                    val month = galCalendarMonth(entry.optString("calendar_month"))
                        ?.takeIf { it >= today.toString().take(7) } ?: return@mapNotNull null
                    val group = entry.calendarGroup(month, galCalendarMonthLabel(month), month = month)
                    group.copy(works = group.works.filter { work ->
                        work.precision != GalReleasePrecision.DAY || work.release?.let { it >= today } == true
                    })
                }.distinctBy(GalCalendarGroup::id)
                GalCalendarData(groups, today = today)
            }
            GalCalendarView.PENDING -> {
                val year = response.optInt("year").takeIf { it in 1..9999 } ?: error("发售年份有误。")
                check(request.window == null || year.toString() == request.window)
                GalCalendarData(listOf(response.calendarGroup(year.toString(), null, year = year)), window = year.toString())
            }
            GalCalendarView.TBA -> GalCalendarData(listOf(response.calendarGroup("tba", null, undated = true)))
        }
    }
}

private fun JSONObject.calendarGroup(id: String, header: String?, month: String? = null, year: Int? = null,
    undated: Boolean = false): GalCalendarGroup {
    val rows = checkNotNull(optJSONArray("items"))
    val works = rows.objects().mapNotNull(::calendarWork).filter { entry ->
        when {
            month != null -> when (entry.precision) {
                GalReleasePrecision.UNKNOWN -> true
                GalReleasePrecision.YEAR -> entry.release?.year == month.take(4).toInt()
                else -> entry.release.toString().startsWith("$month-")
            }
            year != null -> entry.precision == GalReleasePrecision.YEAR && entry.release?.year == year
            undated -> entry.precision == GalReleasePrecision.UNKNOWN
            else -> true
        }
    }.distinctBy { it.game.stageId }
    return GalCalendarGroup(id, header, works, optBoolean("is_truncated"))
}

private fun calendarWork(row: JSONObject): GalCalendarWork? {
    if (row.optString("object") != "work") return null
    val game = kungalOnlineGame(row) ?: return null
    if (galKungalWorkPageId(game.pageUrl)?.let { game.key == "kungal:$it" } != true) return null
    val day = galCalendarDate(row.optString("release_date"))
    val precision = when (row.optString("release_date_precision")) {
        "day" -> GalReleasePrecision.DAY
        "month" -> GalReleasePrecision.MONTH
        "year" -> GalReleasePrecision.YEAR
        else -> GalReleasePrecision.UNKNOWN
    }.takeIf { day != null } ?: GalReleasePrecision.UNKNOWN
    val released = when (precision) {
        GalReleasePrecision.DAY -> day.toString()
        GalReleasePrecision.MONTH -> day.toString().take(7)
        GalReleasePrecision.YEAR -> day?.year?.toString()
        GalReleasePrecision.UNKNOWN -> null
    }
    return GalCalendarWork(game.copy(released = released), day.takeUnless { precision == GalReleasePrecision.UNKNOWN }, precision)
}

private fun galCalendarMonth(value: String): String? = value.takeIf {
    galCalendarMonthPattern.matches(it) && it.take(4).toIntOrNull()?.let { year -> year in 1..9999 } == true
}

private fun galCalendarDate(value: String): LocalDate? = value.takeIf(galCalendarDayPattern::matches)
    ?.let { runCatching { LocalDate.parse(it) }.getOrNull()?.takeIf { date -> date.year in 1..9999 } }

private fun galCalendarMonthLabel(month: String): String = "${month.take(4).trimStart('0')} 年 ${month.takeLast(2).toInt()} 月"

@Composable
internal fun GalKungalReleaseCalendar(onOpen: (GalOnlineGame) -> Unit, onDismiss: () -> Unit, memory: GalToolMemory) {
    val context = LocalMangaContext.current
    var view by rememberSaveable { mutableStateOf(GalCalendarView.MONTH) }
    var month by rememberSaveable { mutableStateOf<String?>(null) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    var doujin by rememberSaveable { mutableStateOf(false) }
    var focusedDay by rememberSaveable { mutableIntStateOf(0) }
    val window = when (view) {
        GalCalendarView.MONTH -> month
        GalCalendarView.PENDING -> year?.toString()
        else -> null
    }
    val request = GalCalendarRequest(view, window, doujin)
    val results = remember(context, memory) {
        mutableStateMapOf<GalCalendarRequest, GalCalendarResult>().apply {
            (memory.page as? GalCalendarSnapshot)?.let { put(it.request, GalCalendarResult.Ready(it.data)) }
        }
    }
    var refresh by remember(request) { mutableIntStateOf(0) }
    val offline = rememberGalOffline(context)
    val foreground = galInForeground()
    val pause = rememberGalSourceLimits(touchGalSessionChanges.value)[GalSource.KUNGAL]
    LaunchedEffect(context, request, refresh, offline, foreground) {
        if (!foreground || request in results) return@LaunchedEffect
        val result = if (offline || galOffline(context)) {
            GalCalendarResult.Failed("尚未读取本期发售日历。", true)
        } else try {
            GalCalendarResult.Ready(withGalReadLimit(GalSource.KUNGAL) { loadGalCalendar(context, request) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            GalCalendarResult.Failed(galSourceFailure(failure), failure.galConnectionFailure())
        }
        currentCoroutineContext().ensureActive()
        if (results.size >= 16) {
            // Prefer replacing an error over a readable month.
            val victim = results.keys.firstOrNull { results[it] is GalCalendarResult.Failed }
                ?: results.keys.firstOrNull()
            if (victim != null) results.remove(victim)
        }
        results[request] = result
    }
    val result = results[request]
    val ready = (result as? GalCalendarResult.Ready)?.data
    val onWork: (GalOnlineGame) -> Unit = { game ->
        if (ready != null) {
            memory.page = GalCalendarSnapshot(request, ready)
            onOpen(game)
        }
    }

    val monthWindow = ready?.window?.takeIf { view == GalCalendarView.MONTH }
    val monthWorks = ready?.groups?.firstOrNull()?.works.orEmpty()
    val selectedDay = focusedDay.takeIf { day -> monthWorks.any {
        it.precision == GalReleasePrecision.DAY && it.release?.dayOfMonth == day
    } } ?: 0

    @Composable
    fun CalendarOptions() {
        GalCalendarToolbar(view, ready, request.window, doujin, { doujin = it; focusedDay = 0 },
            onMonth = { month = it; focusedDay = 0 }, onYear = { year = it })
        if (monthWindow != null) GalCalendarMonthGrid(monthWindow, ready?.today, monthWorks, selectedDay) { day ->
            focusedDay = if (selectedDay == day) 0 else day
        }
    }

    val desktop = platformKind == PlatformKind.DESKTOP
    MotionDialog(visible = true, onDismissRequest = onDismiss,
        maximumWidth = if (desktop && view == GalCalendarView.MONTH) 896.dp else 680.dp,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = isCompactLandscapeViewport(maxWidth, maxHeight)
            val split = view == GalCalendarView.MONTH && if (desktop) {
                maxWidth >= 740.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            } else maxWidth >= 525.dp && maxWidth >= maxHeight * 1.25f
            val inlineTabs = compact && maxWidth >= 500.dp
            val listState = key(request, if (split) selectedDay else 0) { rememberLazyListState() }
            val calendarScroll = key(request) { rememberScrollState() }
            @Composable
            fun Tabs(modifier: Modifier) {
                val views = GalCalendarView.entries
                val labels = views.map(GalCalendarView::title)
                if (useLandscapeDestinationTabs()) {
                    GalgameIconRail(view.ordinal, labels, views.map(GalCalendarView::icon), { view = views[it] },
                        modifier = modifier)
                } else {
                    CollectionTabs(labels, view.ordinal, { view = views[it] }, modifier = modifier,
                        accent = MaterialTheme.colorScheme.primary)
                }
            }
            @Composable
            fun ReleaseList() {
                val lane = if (desktop) 12.dp else 0.dp
                LazyColumn(Modifier.fillMaxWidth().padding(end = lane), state = listState,
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (!split) item("calendar-controls") { Column { CalendarOptions() } }
                    when (result) {
                        null -> item { GalLoadingLine("正在读取鲲 Galgame 日历…") }
                        is GalCalendarResult.Failed -> item {
                            Text(result.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            RecoveryHint(active = result.connectionIssue || offline)
                            MotionTextButton(onClick = {
                                if (results[request] === result) { results.remove(request); refresh++ }
                            }, enabled = foreground && !offline && pause == null) { Text("重试本期日历") }
                        }
                        is GalCalendarResult.Ready -> {
                            val data = result.data
                            val visible = if (monthWindow == null) data.groups else calendarMonthGroups(data, selectedDay)
                            if (visible.none { it.works.isNotEmpty() }) item {
                                Text(view.empty, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            visible.forEach { group ->
                                group.title?.takeIf { group.works.isNotEmpty() }?.let { title ->
                                    item(key = "heading:${group.id}") { GalCalendarGroupTitle(title) }
                                }
                                items(group.works, key = { "row:${group.id}:${it.game.stageId}" }) { entry ->
                                    GalCalendarWorkRow(entry, data.today, showDate = view == GalCalendarView.UPCOMING, onWork = onWork)
                                }
                                if (group.truncated) item(key = "limit:${group.id}") {
                                    Text("该时间段已达到来源的返回上限。", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            @Composable
            fun Releases(modifier: Modifier) {
                Box(modifier) {
                    ReleaseList()
                    if (desktop) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                        DesktopVerticalScrollbar(listState)
                    }
                }
            }
            GalPanelSurface(compact) {
                Column(Modifier.fillMaxWidth().heightIn(max = 740.dp)
                    .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 5.dp else 10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("发售日历", Modifier.weight(1f).semantics { heading() },
                            style = if (desktop) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                        if (inlineTabs) Tabs(Modifier.weight(2.8f))
                        GalPanelClose(onDismiss)
                    }
                    if (!inlineTabs) Tabs(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    if (split) {
                        Row(Modifier.fillMaxWidth().weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            GalPanelColumn(Modifier.weight(1.2f), calendarScroll) { CalendarOptions() }
                            Releases(Modifier.weight(1f))
                        }
                    } else {
                        Releases(Modifier.fillMaxWidth().weight(1f, fill = false))
                    }
                }
            }
        }
    }
}

@Composable
private fun GalCalendarToolbar(view: GalCalendarView, data: GalCalendarData?, requestedWindow: String?, doujin: Boolean, onDoujin: (Boolean) -> Unit,
    onMonth: (String?) -> Unit, onYear: (Int?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            when (view) {
                GalCalendarView.MONTH -> {
                    val calendarMonth = data?.window ?: requestedWindow
                    val previous = data?.previousMonth
                    val next = data?.nextMonth
                    MotionTextButton(onClick = { onMonth(previous) }, enabled = previous != null) { Text("上月") }
                    if (calendarMonth != null) Text(galCalendarMonthLabel(calendarMonth), style = MaterialTheme.typography.titleSmall)
                    MotionTextButton(onClick = { onMonth(next) }, enabled = next != null) { Text("下月") }
                    if (requestedWindow != null) {
                        MotionTextButton(onClick = { onMonth(null) }) { Text("回到本月") }
                    }
                }
                GalCalendarView.PENDING -> {
                    val year = (data?.window ?: requestedWindow)?.toIntOrNull()
                    MotionTextButton(onClick = { year?.let { onYear(it - 1) } }, enabled = year != null && year > 1) { Text("上一年") }
                    if (year != null) Text("$year 年", style = MaterialTheme.typography.titleSmall)
                    MotionTextButton(onClick = { year?.let { onYear(it + 1) } }, enabled = year != null && year < 9999) { Text("下一年") }
                    if (requestedWindow != null) MotionTextButton(onClick = { onYear(null) }) { Text("回到今年") }
                }
                else -> Unit
            }
            MotionCheckOption("包含同人作品", doujin, onChange = onDoujin)
        }
        Text("鲲 Galgame 收录的日语原作 · 日期按日本时间", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun calendarMonthGroups(data: GalCalendarData, selectedDay: Int): List<GalCalendarGroup> {
    val group = data.groups.firstOrNull() ?: return emptyList()
    val (exact, pending) = group.works.partition { it.precision == GalReleasePrecision.DAY && it.release != null }
    val groups = exact.groupBy { requireNotNull(it.release) }.entries.sortedWith(
        compareByDescending<Map.Entry<LocalDate, List<GalCalendarWork>>> { it.key == data.today }.thenBy { it.key },
    ).filter { selectedDay == 0 || it.key.dayOfMonth == selectedDay }.map { (day, works) ->
        val label = "${day.monthNumber} 月 ${day.dayOfMonth} 日" + if (day == data.today) " · 今日（日本时间）" else ""
        GalCalendarGroup(day.toString(), label, works)
    }
    if (selectedDay != 0) return groups.map { it.copy(truncated = group.truncated) }
    val (scheduledThisMonth, unconfirmed) = pending.partition { it.precision == GalReleasePrecision.MONTH }
    return groups + GalCalendarGroup("month-only", "确定月份 · 日期待定", scheduledThisMonth) +
        GalCalendarGroup("imprecise", "日期待定", unconfirmed, truncated = group.truncated)
}

@Composable
private fun GalCalendarMonthGrid(month: String, today: LocalDate?, works: List<GalCalendarWork>, focusedDay: Int, onDay: (Int) -> Unit) {
    val first = remember(month) { LocalDate.parse("$month-01") }
    val dates = remember(works) { works.filter { it.precision == GalReleasePrecision.DAY }.groupingBy { it.release?.dayOfMonth }.eachCount() }
    val offset = first.dayOfWeek.ordinal
    val days = first.daysUntil(first.plus(1, DateTimeUnit.MONTH))
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { weekDay ->
                Text(weekDay, Modifier.weight(1f), color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
        repeat((offset + days + 6) / 7) { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(7) { column ->
                    val day = week * 7 + column - offset + 1
                    val count = dates[day] ?: 0
                    val cell = Modifier.weight(1f).heightIn(min = 44.dp)
                    if (day !in 1..days) Box(cell)
                    else {
                        val active = focusedDay == day
                        val current = today != null && today.toString().take(7) == month && today.dayOfMonth == day
                        val background = when {
                            active -> colors.primaryContainer
                            current -> colors.secondaryContainer
                            else -> Color.Transparent
                        }
                        val interaction = remember(month, day) { MutableInteractionSource() }
                        Box(cell.clip(RoundedCornerShape(8.dp)).background(background)
                            .semantics { if (active) selected = true }
                            .clickable(interaction, indication = null, enabled = count > 0, role = Role.Button,
                                onClickLabel = "${day} 日的 $count 部作品") { onDay(day) }
                            .motionPress(interaction, enabled = count > 0),
                            contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(day.toString(), style = MaterialTheme.typography.labelLarge,
                                    color = if (active) colors.onPrimaryContainer else if (count > 0 || current) colors.onSurface else colors.onSurfaceVariant)
                                if (count > 0) Box(Modifier.width(11.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(colors.primary))
                            }
                        }
                    }
                }
            }
        }
        if (focusedDay != 0) MotionTextButton(onClick = { onDay(focusedDay) }) { Text("查看整月") }
    }
}

@Composable
private fun GalCalendarGroupTitle(title: String) {
    Text(title, Modifier.padding(top = 8.dp, bottom = 2.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun GalCalendarWorkRow(entry: GalCalendarWork, today: LocalDate?, showDate: Boolean, onWork: (GalOnlineGame) -> Unit) {
    val game = entry.game
    val date = entry.release
    val label = if (!showDate) "" else when (entry.precision) {
        GalReleasePrecision.DAY -> date?.let { if (it == today) "今日（日本时间）" else "${it.monthNumber} 月 ${it.dayOfMonth} 日" }.orEmpty()
        GalReleasePrecision.MONTH -> "日期待定"
        GalReleasePrecision.YEAR -> date?.let { "${it.year} 年" }.orEmpty()
        GalReleasePrecision.UNKNOWN -> ""
    }
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
        .clickable(interaction, indication = null, role = Role.Button, onClickLabel = "查看作品") { onWork(game) }
        .motionPress(interaction, pressedScale = .99f).padding(vertical = 5.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        GalOnlineThumb(game, Modifier.width(41.dp).height(56.dp).clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(game.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val details = listOfNotNull(game.info.developer?.takeIf(String::isNotBlank), label.takeIf(String::isNotBlank)).joinToString(" · ")
            if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
