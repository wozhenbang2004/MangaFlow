package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.MangaViewModel
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.ShelfState
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

private enum class AgendaMode { BROWSE, PICK, SOURCES }

@Composable
internal fun AgendaPanel(
    model: MangaViewModel, entries: List<TodayEntry>, loading: Boolean, wide: Boolean, agenda: TodayAgenda,
    onOpen: (AgendaEvent) -> Unit,
) {
    val plan = agenda.plan
    val parts = agenda.parts
    val unavailable = agenda.unavailable
    val unread = parts.filterValues { it.readFailed }.keys
    val ready = !loading && plan.ready
    val canEdit = ready && (!plan.alert || unread.isEmpty() && parts.values.none { it.reading })
    val visible = agenda.visible
    val events = agenda.events
    val today = agenda.today
    var selectedDate by remember { mutableStateOf<LocalDate?>(null) }
    val date = selectedDate ?: today
    var month by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(AgendaMode.BROWSE) }
    var query by remember { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val scope = agenda.editScope
    val accepts = LocalMotionSheetAcceptsCallbacks.current
    val position = key(mode) { rememberLazyListState() }
    val eventsByDay = remember(events) { events.groupBy { it.day } }
    val dayEvents = eventsByDay[date].orEmpty()
    val next = remember(events, date) { events.asSequence().filter { it.day > date }.take(5).toList() }
    val prior = remember(events, date) {
        events.asReversed().asSequence().filter { it.day < date && it.type == AgendaType.UPDATE }.take(4).toList()
    }
    val checking = parts.values.any { it.checking }
    val complete = ready && !checking && unread.isEmpty()
    val automatic = remember(events, today) { automaticReminderDays(events) }
    val enableAlerts = rememberAgendaPermission { allowed ->
        if (!accepts()) return@rememberAgendaPermission
        if (!allowed) plan.notice = "未获得通知权限，可稍后在系统设置中为 Kayo 开启。"
        else if (!complete) plan.notice = "请等日程载入完成后再开启提醒。"
        else if (!plan.alert) scope.launch { plan.reminders(true, automatic, visible.keys) }
    }
    LaunchedEffect(complete, automatic, visible.keys, plan.alert) {
        if (complete && plan.alert) {
            try { plan.updateReminderDays(automatic, visible.keys) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { plan.notice = "提醒日期未能保存，请检查存储空间。" }
        }
    }
    fun closeSubview() {
        mode = AgendaMode.BROWSE
        query = ""
        plan.notice = null
    }
    SearchLayerBackHandler(mode != AgendaMode.BROWSE || month) {
        if (mode != AgendaMode.BROWSE) closeSubview() else month = false
    }
    val canAdd = date >= today && date <= today.plusDays(366)
    val action: (AgendaEvent) -> Unit = { row ->
        if (accepts()) onOpen(row)
    }
    val cancel: (AgendaEvent) -> Unit = { row ->
        if (canEdit && plan.plans[row.owner] == row.day && accepts()) scope.launch {
            plan.change(row.owner, null, visible.keys, automatic)
        }
    }
    val matches = if (mode == AgendaMode.PICK) rememberReadingMatches(entries,
        remember(query) { readingTerms(query) }, keepPrevious = false) { it.terms } else null
    val shelf by model.library.shelfStates.collectAsState()
    val padding = if (wide) 28.dp else 16.dp
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = position, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = padding, end = padding, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item("agenda-top") {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (mode != AgendaMode.BROWSE) {
                        MotionIconButton(onClick = ::closeSubview, tooltip = "返回日历", modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.Close, "返回日历", Modifier.size(18.dp))
                        }
                    }
                    Text(when (mode) {
                        AgendaMode.BROWSE -> formatUiDate(date, "yyyy 年 M 月")
                        AgendaMode.PICK -> formatUiDate(date, "M 月 d 日") + " · 安排作品"
                        AgendaMode.SOURCES -> "追更与提醒"
                    }, Modifier.weight(1f).semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (mode == AgendaMode.BROWSE) {
                        MotionTextButton(onClick = { selectedDate = null }, enabled = date != today) { Text("今天") }
                        MotionIconButton(onClick = { mode = AgendaMode.SOURCES }, tooltip = "追更与提醒",
                            modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.Tune, "追更与提醒", Modifier.size(20.dp))
                        }
                    }
                }
            }
            if (plan.notice != null) item("receipt") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(plan.notice.orEmpty(), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = colors.primary)
                    MotionTextButton(onClick = { if (plan.ready) plan.notice = null else scope.launch { plan.load() } }) {
                        Text(if (plan.ready) "知道了" else "重试")
                    }
                }
            }
            if (unread.isNotEmpty()) item("read-failure") {
                val missing = unread.joinToString("、") { it.label }
                Text("${missing}的日程未完整载入。" +
                    (if (plan.alert) "已保留原提醒日期，重新载入后可修改安排。" else "重新载入后可开启提醒。") +
                    (if (mode != AgendaMode.SOURCES && unread.any { it !in unavailable }) "请到「追更与提醒」重试。" else ""),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
                    color = colors.error)
            }
            when (mode) {
                AgendaMode.BROWSE -> {
                    item("calendar") {
                        AgendaDatePicker(date, today, month, eventsByDay,
                            { selectedDate = it.takeUnless { day -> day == today } }, { month = !month })
                    }
                    item("day") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(formatUiDate(date, "M 月 d 日") + "  ·  ${dayEvents.size} 项",
                                Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                            MotionTextButton(onClick = { selectedDate = date; mode = AgendaMode.PICK; plan.notice = null },
                                enabled = canAdd && ready && !plan.sending) {
                                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                                Text("安排作品")
                            }
                        }
                    }
                    if (dayEvents.isEmpty()) item("nothing") {
                        Text(when {
                            checking || !ready -> "正在整理日程…"
                            unread.isNotEmpty() -> "已载入的日程中暂无当天安排"
                            else -> "这天还没有安排"
                        },
                            Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant)
                    }
                    agendaRows("selected", dayEvents, visible, !canEdit || plan.sending, action, cancel)
                    item("controls") {
                        val followed = parts.values.sumOf { it.tracked }
                        val failures = parts.values.sumOf { it.failed }
                        MotionTextButton(onClick = { mode = AgendaMode.SOURCES },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(when {
                                checking -> "正在检查更新 · 查看进度"
                                unread.any { it !in unavailable } -> "日程记录读取失败 · 前往重试"
                                failures > 0 -> "$failures 项待重试 · 查看追更"
                                followed > 0 -> "追更 $followed 部 · 检查更新与提醒"
                                else -> "管理追更和日程提醒"
                            })
                        }
                    }
                    if (next.isNotEmpty()) {
                        item("next") { AgendaSection("接下来") }
                        agendaRows("upcoming", next, visible, !canEdit || plan.sending, action, cancel)
                    }
                    if (prior.isNotEmpty()) {
                        item("recent") { AgendaSection("此前更新") }
                        agendaRows("previous", prior, visible, !canEdit || plan.sending, action, cancel)
                    }
                }
                AgendaMode.PICK -> {
                    item("search") {
                        ReadingQueryField(query, { query = it.take(140) }, "查找书架、追番和游戏",
                            remember { FocusRequester() }, Modifier.fillMaxWidth())
                        Text("同一部作品保留一项个人安排，可更改日期。", Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    if (matches != null && matches.isEmpty()) item("empty") {
                        Text(if (entries.isEmpty()) "先收藏一部作品，或打开一部作品留下进度。" else "暂无匹配作品")
                    }
                    items(matches.orEmpty(), key = { "pick:" + it.key }) { item ->
                        val old = plan.plans[item.key]
                        val comic = item.manga?.takeIf { item.saved && it.sourceUrl != DownloadStore.LOCAL_SOURCE_URL }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleSmall)
                                Text(item.kind.label + (old?.let { " · 已安排 " + formatUiDate(it, "M 月 d 日") }
                                    ?: item.subtitle.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()),
                                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = colors.onSurfaceVariant)
                            }
                            if (comic != null && (shelf[comic.id] ?: ShelfState.NORMAL) in
                                setOf(ShelfState.NORMAL, ShelfState.FOLLOWING)) {
                                val tracked = shelf[comic.id] == ShelfState.FOLLOWING
                                MotionTextButton(onClick = {
                                    if (accepts()) model.library.setShelfState(comic.id,
                                        if (tracked) ShelfState.NORMAL else ShelfState.FOLLOWING)
                                }) { Text(if (tracked) "取消追更" else "追更") }
                            }
                            MotionTextButton(onClick = {
                                if (canEdit && accepts()) scope.launch {
                                    plan.change(item.key, date, visible.keys, automatic)
                                    if (plan.plans[item.key] == date) { mode = AgendaMode.BROWSE; query = "" }
                                }
                            }, enabled = item.eligible && canEdit && canAdd && old != date && !plan.sending) {
                                Text(when (old) { null -> "安排"; date -> "已安排"; else -> "改期" })
                            }
                        }
                    }
                }
                AgendaMode.SOURCES -> {
                    item("sync-help") {
                        Text("分区检查已追作品，保留原有阅读进度。漫画追更可在「安排作品」中设置，下载仍由作品详情控制。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    parts.forEach { (kind, part) ->
                        item("source:$kind") { AgendaSourceRow(kind, part) }
                    }
                    if (platformKind != PlatformKind.IOS) item("remind") {
                        AgendaSection("当日提醒")
                        Text(if (platformKind == PlatformKind.ANDROID)
                            "按日历中已保存的日期，8–21 时之间由系统后台任务提醒，每天一次。仅在检查更新后补充新排期。"
                        else "使用 Kayo 时，8–21 时之间在应用内提醒当天安排，每天一次。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        MotionTextButton(onClick = {
                            if (plan.alert) scope.launch { plan.reminders(false, automatic, visible.keys) }
                            else if (complete) enableAlerts()
                        }, enabled = !plan.sending && (plan.alert || complete)) {
                            Text(if (plan.alert) "关闭日程提醒" else "开启日程提醒")
                        }
                    }
                }
            }
        }
        DesktopVerticalScrollbar(position, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
    }
}

@Composable
private fun AgendaSection(title: String) {
    Text(title, Modifier.padding(top = 14.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun AgendaSourceRow(kind: TodayKind, part: AgendaPart) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${kind.label} · ${part.tracked} 部", style = MaterialTheme.typography.titleSmall)
            Text(part.message ?: if (part.tracked == 0) "还没有可检查的作品" else "${part.events.size} 条记录",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
                color = if (part.readFailed || part.failed > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (part.checking) MotionBusyIndicator(Modifier.padding(end = 12.dp).size(18.dp), strokeWidth = 2.dp)
        else part.refresh?.let { refresh ->
            MotionTextButton(onClick = refresh) { Text(when {
                part.readFailed -> "重新读取"
                part.failed == 0 -> "检查更新"
                kind == TodayKind.GAME -> "重试并继续"
                else -> "重试"
            }) }
        }
    }
}

@Composable
private fun AgendaDatePicker(
    chosenDate: LocalDate, today: LocalDate, month: Boolean, events: Map<LocalDate, List<AgendaEvent>>,
    select: (LocalDate) -> Unit, toggleMonth: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val first = if (month) chosenDate.withDayOfMonth(1) else chosenDate
    val monday = first.minusDays(first.dayOfWeek.ordinal.toLong())
    val nextMonth = first.withDayOfMonth(1).plus(1, DateTimeUnit.MONTH)
    val weeks = if (month) (daysBetween(monday, nextMonth).toInt() + 6) / 7 else 1
    val labels = listOf("一", "二", "三", "四", "五", "六", "日")
    val earliest = today.minusDays(366)
    val latest = today.plusDays(366)
    fun move(by: Int) = if (month) chosenDate.plus(by, DateTimeUnit.MONTH) else chosenDate.plusDays(7L * by)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
        .background(colors.surfaceContainer).padding(horizontal = 4.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val back = if (month) "上个月" else "上一周"
            val ahead = if (month) "下个月" else "下一周"
            MotionIconButton(onClick = { select(move(-1).coerceAtLeast(earliest)) }, enabled = chosenDate > earliest,
                tooltip = back, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.KeyboardArrowLeft, back)
            }
            MotionTextButton(onClick = toggleMonth) {
                Text(if (month) "收起月历" else "展开月历")
                Icon(if (month) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
            }
            MotionIconButton(onClick = { select(move(1).coerceAtMost(latest)) }, enabled = chosenDate < latest,
                tooltip = ahead, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.KeyboardArrowRight, ahead)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEach { label ->
                Box(Modifier.weight(1f).padding(bottom = 6.dp), contentAlignment = Alignment.Center) {
                    Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        repeat(weeks) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { day ->
                    val date = monday.plusDays((week * 7 + day).toLong())
                    val chosen = date == chosenDate
                    val enabled = date in earliest..latest
                    val count = events[date]?.size ?: 0
                    val ink = when {
                        chosen -> colors.onPrimary
                        date == today -> colors.primary
                        !enabled || month && date.monthNumber != chosenDate.monthNumber -> colors.onSurfaceVariant
                        else -> colors.onSurface
                    }
                    val interaction = remember(date) { MutableInteractionSource() }
                    Column(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                        .then(if (chosen) Modifier.background(colors.primary) else Modifier)
                        .semantics(mergeDescendants = true) {
                            this.selected = chosen
                            contentDescription = formatUiDate(date, "yyyy 年 M 月 d 日") + "，星期${labels[day]}，$count 项"
                        }
                        .clickable(interaction, null, enabled = enabled, role = Role.Button) { select(date) }
                        .motionPress(interaction, enabled), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Text(date.dayOfMonth.toString(), color = ink, style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (date == today || chosen) FontWeight.Bold else FontWeight.Normal)
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.height(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            repeat(minOf(count, 3)) {
                                Box(Modifier.size(4.dp).background(if (chosen) ink else colors.primary, RoundedCornerShape(50)))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.agendaRows(
    area: String, rows: List<AgendaEvent>, visible: Map<String, TodayEntry>, busy: Boolean,
    open: (AgendaEvent) -> Unit, cancel: (AgendaEvent) -> Unit,
) {
    items(rows, key = { "$area:${it.day}:${it.owner.length}:${it.owner}:${it.key}" }) { row ->
        val work = visible[row.owner] ?: return@items
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AgendaWorkRow(row, work, Modifier.weight(1f)) { open(row) }
            if (row.type == AgendaType.PLAN) MotionTextButton(onClick = { cancel(row) }, enabled = !busy) {
                Text("取消")
            }
        }
    }
}

@Composable
internal fun AgendaWorkRow(row: AgendaEvent, work: TodayEntry, modifier: Modifier, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(modifier.clip(RoundedCornerShape(12.dp)).preferencePointerSurface(interaction)
        .clickable(interaction, null, role = Role.Button,
            onClickLabel = if (row.opensProgress) work.action else "查看详情") { onOpen() }
        .motionPress(interaction).padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        TodayCover(work, Modifier.width(58.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(7.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(formatUiDate(row.day, "M/d") + "  ·  ${work.kind.label}  ·  ${row.type.label}",
                color = colors.primary, style = MaterialTheme.typography.labelMedium)
            Text(work.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(row.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (row.note.isNotBlank() && row.type != AgendaType.PLAN) Text(row.note, maxLines = 2,
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, overflow = TextOverflow.Ellipsis)
        }
    }
}
