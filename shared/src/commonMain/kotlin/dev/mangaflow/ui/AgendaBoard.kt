package dev.mangaflow.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.*
import kotlinx.datetime.LocalDate

internal enum class AgendaView(val label: String) { DATE("日历"), DUE("待处理"), HANDLED("已处理") }

@Composable
internal fun AgendaKindTabs(
    kinds: List<TodayKind>, filter: TodayKind?, narrow: (TodayKind?) -> Unit,
) {
    CollectionTabs(listOf("全部") + kinds.map { it.label }, kinds.indexOfFirst { it == filter } + 1,
        { narrow(kinds.getOrNull(it - 1)) }, modifier = Modifier.fillMaxWidth())
}

@Composable
internal fun AgendaBoard(
    agenda: TodayAgenda, wide: Boolean, date: LocalDate, month: Boolean,
    board: AgendaView, filter: TodayKind?, ready: Boolean, canEdit: Boolean, canHandle: Boolean,
    select: (LocalDate) -> Unit, toggleMonth: () -> Unit, view: (AgendaView) -> Unit,
    narrow: (TodayKind?) -> Unit, manage: () -> Unit, pick: () -> Unit,
    open: (AgendaEvent) -> Unit, cancel: (AgendaEvent) -> Unit, toggle: (AgendaEvent) -> Unit,
    status: @Composable () -> Unit,
) {
    val today = agenda.today
    val plan = agenda.plan
    val marks = plan.marks
    val colors = MaterialTheme.colorScheme
    val parts = agenda.parts
    val visible = agenda.visible
    val kinds = parts.keys.toList()
    val selected = remember(agenda.events, filter, visible) {
        if (filter == null) agenda.events else agenda.events.filter { visible[it.owner]?.kind == filter }
    }
    val days = remember(selected) { selected.groupBy { it.day } }
    val day = days[date].orEmpty()
    val recent = today.minusDays(6)
    val (handled, due) = remember(selected, marks, today) {
        val floor = today.minusDays(366)
        // A newly linked catalogue may contain an entire year of historical releases.
        // Avoid turning that back catalogue into a year of apparent overdue tasks.
        // Group dates in reverse order while preserving the provider order within a date.
        selected.filter { it.day in floor..today && (it.type != AgendaType.PREMIERE || it.day >= recent || it in marks) }
            .sortedByDescending { it.day }.partition { it in marks }
    }
    val rows = when (board) {
        AgendaView.DATE -> day
        AgendaView.DUE -> due
        AgendaView.HANDLED -> handled
    }
    val next = remember(days, date, today) {
        days.keys.firstOrNull { it > date && it <= today.plusDays(366) }
    }
    val previous = remember(days, date, today) {
        days.keys.lastOrNull { it < date && it >= today.minusDays(366) }
    }
    val checking = parts.values.any { it.checking }
    val unread = parts.values.any { it.readFailed }
    val failures = parts.values.sumOf { it.failed }
    val tracked = parts.values.sumOf { it.tracked }
    val position = remember(board, filter, date) { LazyListState() }
    val canAdd = date in today..today.plusDays(366)
    val sidebar: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AgendaSummary(date, today, board, rows.size, tracked,
                when {
                    checking -> "正在检查更新"
                    unread -> "记录未完整载入"
                    failures > 0 -> "$failures 项待重试"
                    plan.alert -> "已开启本机提醒"
                    else -> "管理追更与提醒"
                }, checking, unread || failures > 0, manage, { select(today) })
            CollectionTabs(AgendaView.entries.map { it.label }, board.ordinal,
                { view(AgendaView.entries[it]) }, Modifier.fillMaxWidth(),
                counts = listOf(day.size, due.size, handled.size), unit = "项")
            if (board == AgendaView.DATE || wide) {
                AgendaDatePicker(date, today, month, days, select, toggleMonth)
            }
            if (wide) {
                DayNavigation(previous, next, select)
                if (platformKind == PlatformKind.DESKTOP)
                    Text("Ctrl + ← / → 切换日期，Ctrl + Home 回到今天",
                        Modifier.padding(start = 8.dp, top = 4.dp),
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
    }
    val canChangeDate = platformKind == PlatformKind.DESKTOP
    Row(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        if (!canChangeDate || !event.isCtrlPressed || event.isAltPressed || event.isShiftPressed)
            return@onPreviewKeyEvent false
        val target = when (event.key) {
            Key.DirectionLeft -> date.minusDays(1)
            Key.DirectionRight -> date.plusDays(1)
            Key.MoveHome -> today
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown && target in today.minusDays(366)..today.plusDays(366)) select(target)
        true
    }.padding(horizontal = if (wide) 24.dp else 16.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        if (wide) {
            val side = rememberLazyListState()
            Box(Modifier.weight(.44f).fillMaxHeight()) {
                LazyColumn(state = side, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                    item("calendar") { sidebar() }
                }
                DesktopVerticalScrollbar(side, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
            }
        }
        Box(Modifier.weight(.56f).fillMaxHeight()) {
            LazyColumn(state = position, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!wide) item("calendar") { sidebar() }
                item("kinds") { AgendaKindTabs(kinds, filter, narrow) }
                item("status") { Column { status() } }
                item("list-heading") {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        val label = if (board == AgendaView.DATE) formatUiDate(date, "M 月 d 日") else board.label
                        Text("$label · ${rows.size} 项", Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (board == AgendaView.DATE && canAdd) {
                            MotionOutlinedButton(onClick = pick, enabled = canEdit,
                                modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                                Text("安排作品")
                            }
                        } else if (board != AgendaView.DATE) {
                            MotionTextButton(onClick = { select(today) }) { Text("回到今天") }
                        }
                    }
                    if (board != AgendaView.DATE && rows.isNotEmpty()) Text(
                        if (board == AgendaView.DUE) "近一年更新和个人安排，另含最近 7 天的排期。"
                        else "近一年的处理标记仅存在本机，不影响作品进度。",
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                if (rows.isEmpty()) item("empty") {
                    Text(when {
                        checking || !ready && plan.sending -> "正在整理日程…"
                        !ready && !plan.ready -> "尚未读取个人安排"
                        !ready || unread -> "已载入的日程中暂无匹配记录"
                        board == AgendaView.HANDLED -> "还没有标记过的日程。点日程旁的勾选按钮即可处理。"
                        board == AgendaView.DUE -> "已到期的日程都处理完了"
                        filter != null -> filter.label + "在这天没有日程"
                        else -> "这天还没有安排"
                    }, Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                }
                if (!wide && board == AgendaView.DATE) item("jump") { DayNavigation(previous, next, select) }
                items(rows, key = { "event:${it.day}:${it.owner.length}:${it.owner}:${it.key}" },
                    contentType = { "agenda" }) { row ->
                    val work = visible[row.owner] ?: return@items
                    val done = row in marks
                    val fill = if (done) colors.surfaceContainerLow else colors.surfaceContainer
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(fill)
                        .padding(start = 6.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        AgendaWorkRow(row, work, Modifier.weight(1f)) { open(row) }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (row.day <= today && (done || row.type != AgendaType.PREMIERE || row.day >= recent)) {
                                val label = if (done) "取消处理标记" else "标记已处理"
                                MotionIconButton(onClick = { toggle(row) }, enabled = canHandle,
                                    modifier = Modifier.size(48.dp).semantics {
                                        stateDescription = if (done) "已处理" else "待处理"
                                    }, tooltip = label) {
                                    Icon(if (done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                        label, Modifier.size(22.dp), tint = if (done) colors.primary else colors.onSurfaceVariant)
                                }
                            }
                            if (row.type == AgendaType.PLAN) {
                                MotionIconButton(onClick = { cancel(row) }, enabled = canEdit,
                                    modifier = Modifier.size(48.dp), tooltip = "取消安排") {
                                    Icon(Icons.Outlined.Close, "取消安排", Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
                item("sources") {
                    MotionTextButton(onClick = manage, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("检查更新与提醒")
                    }
                }
            }
            DesktopVerticalScrollbar(position, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp))
        }
    }
}

@Composable
private fun DayNavigation(previous: LocalDate?, next: LocalDate?, select: (LocalDate) -> Unit) {
    if (previous == null && next == null) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (previous != null) MotionTextButton(onClick = { select(previous) }) {
            Icon(Icons.Outlined.KeyboardArrowLeft, null, Modifier.size(16.dp))
            Text("上次 " + formatUiDate(previous, "M/d"))
        }
        Spacer(Modifier.weight(1f))
        if (next != null) MotionTextButton(onClick = { select(next) }) {
            Text("下次 " + formatUiDate(next, "M/d"))
            Icon(Icons.Outlined.KeyboardArrowRight, null, Modifier.size(16.dp))
        }
    }
}

@Composable
private fun AgendaSummary(
    date: LocalDate, today: LocalDate, board: AgendaView, count: Int, tracked: Int,
    message: String, checking: Boolean, warning: Boolean,
    manage: () -> Unit, jump: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val gradient = Brush.linearGradient(listOf(colors.primaryContainer, colors.surfaceContainerHigh))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(gradient)
        .padding(start = 16.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val caption = if (board == AgendaView.DATE) formatUiDate(date, "yyyy 年 M 月 d 日") else board.label
            Text("$caption · $count 项",
                Modifier.semantics { heading() }, color = colors.onPrimaryContainer, fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("追更 $tracked 部 · $message", color = if (warning) colors.error else colors.onPrimaryContainer,
                style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (date != today) MotionTextButton(onClick = jump) { Text("今天") }
        MotionIconButton(onClick = manage, tooltip = "追更与提醒", modifier = Modifier.size(48.dp)) {
            if (checking) MotionBusyIndicator(Modifier.size(18.dp).semantics { contentDescription = "查看检查进度" },
                strokeWidth = 2.dp)
            else Icon(Icons.Outlined.Tune, "追更与提醒", Modifier.size(22.dp))
        }
    }
}
