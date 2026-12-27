package dev.mangaflow.ui

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.MangaViewModel
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import dev.mangaflow.ui.platform.plusDays
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

internal enum class AgendaType(val label: String) { UPDATE("更新"), PREMIERE("排期"), PLAN("安排") }
internal data class AgendaEvent(
    val key: String, val owner: String, val day: LocalDate, val title: String,
    val type: AgendaType, val note: String = "", val opensProgress: Boolean = false,
    val anime: AnimeAgendaTarget? = null, val comic: MangaAgendaTarget? = null,
) {
    val receipt by lazy {
        // Confirmed editions can take turns providing the best route to the same episode.
        if (anime != null) agendaReceipt(day, "bangumi:${anime.referenceId}", anime.episodeId)
        else agendaReceipt(day, owner, key)
    }
}

// Keep only the date and a digest. Moving a release to a different date
// makes it actionable again, even if its provider reused the episode ID.
private fun agendaReceipt(day: LocalDate, owner: String, key: String) =
    "$day|" + mangaAgendaId(owner, key)

internal class AgendaMarks(val rows: Set<String> = emptySet()) {
    private val days = rows.mapTo(mutableSetOf()) { it.take(10) }
    operator fun contains(event: AgendaEvent) = days.isNotEmpty() &&
        event.day.toString() in days && event.receipt in rows
    fun pending(id: String, day: LocalDate) = days.isEmpty() || day.toString() !in days ||
        agendaReceipt(day, id, "personal:$id") !in rows
}
internal data class AgendaPart(
    val events: List<AgendaEvent> = emptyList(), val tracked: Int = 0, val checking: Boolean = false,
    val message: String? = null, val failed: Int = 0, val refresh: (() -> Unit)? = null,
    // A failed provider check can retain a complete local snapshot. An unread
    // journal or catalogue cannot authorize replacing the worker's saved dates.
    val readFailed: Boolean = false, val reading: Boolean = false,
)

internal fun readingAgenda(message: String, tracked: Int = 0) =
    AgendaPart(tracked = tracked, checking = true, message = message, reading = true)

private const val PLAN_STORE = "personal_agenda_v1"
private const val PLAN_ROWS = "plans"
private const val DONE_ROWS = "handled_v1"
private const val AUTOMATIC_DAYS = "automatic_days"
private const val REMINDER_DAYS = "days"
private val plannerLock = Mutex()
@Composable
internal expect fun rememberAgendaPermission(result: (Boolean) -> Unit): () -> Unit

internal expect suspend fun scheduleAgendaReminders(context: PlatformContext, enabled: Boolean): String?

internal enum class AgendaDelivery(val message: String) {
    AVAILABLE(""), MUTED("系统通知或「追更日历」类别已关闭，本机无法弹出提醒。"),
    MISSING("本机没有正在运行的日程提醒任务。"), UNKNOWN("暂时无法核对系统提醒状态。"),
}

internal expect suspend fun agendaDelivery(context: PlatformContext, enabled: Boolean): AgendaDelivery
internal expect fun openAgendaNotifications(context: PlatformContext): Boolean

internal class AgendaPlan(private val context: PlatformContext) {
    var plans by mutableStateOf<Map<String, LocalDate>>(emptyMap())
        private set
    var marks by mutableStateOf(AgendaMarks())
        private set
    var ready by mutableStateOf(false)
        private set
    var alert by mutableStateOf(false)
        private set
    var sending by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
    private val storage get() = preferences(context, PLAN_STORE)

    // Use a fixed date prefix rather than splitting the opaque work identity.
    private fun readPlans(): Map<String, LocalDate> {
        val floor = localToday().minusDays(366)
        return buildMap {
            for (line in storage.getStringSet(PLAN_ROWS, emptySet()).orEmpty()) {
                if (line.length < 12 || line[10] != '|') continue
                val day = runCatching { LocalDate.parse(line.take(10)) }.getOrNull() ?: continue
                if (day >= floor) put(line.substring(11), day)
            }
        }
    }

    private fun readMarks(): AgendaMarks {
        val floor = localToday().minusDays(366).toString()
        return AgendaMarks(storage.getStringSet(DONE_ROWS).orEmpty().filterTo(mutableSetOf()) {
            it.length == 75 && it[10] == '|' && it.take(10) >= floor
        })
    }

    private suspend fun <T> operation(body: suspend () -> T, publish: (T) -> Unit) {
        if (sending) return
        sending = true
        notice = null
        try {
            publish(withContext(Dispatchers.IO) { plannerLock.withLock { body() } })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            notice = "未能保存或读取日程，请检查本机存储后重试。"
        } finally {
            sending = false
        }
    }

    suspend fun load() = operation({ Triple(readPlans(), storage.getBoolean("alerts", false), readMarks()) }) {
        plans = it.first
        alert = it.second
        marks = it.third
        ready = true
    }

    // The worker still reads the union, so an existing installation can deliver
    // scheduled dates before the first visit to the upgraded calendar.
    private fun reminderDays(
        rows: Map<String, LocalDate>, visible: Set<String>, automatic: Set<String>, marks: AgendaMarks,
    ) = automatic + reminderDates(rows.asSequence().filter {
        it.key in visible && marks.pending(it.key, it.value)
    }.map { it.value })

    // Commit local handling and the notification calendar together. A stale panel must
    // never re-enable a handled date or erase a newer mark from another window.
    suspend fun toggle(row: AgendaEvent, visible: Set<String>, events: List<AgendaEvent>) {
        if (!ready || row.owner !in visible || row !in events || row.day > localToday()) return
        val before = marks
        val expected = plans
        operation({
            val latest = readMarks()
            val saved = readPlans()
            if (latest.rows != before.rows || saved != expected)
                return@operation Triple(saved, latest, false)
            val next = AgendaMarks(if (row in latest) latest.rows - row.receipt else latest.rows + row.receipt)
            val store = storage
            val editor = store.edit().putStringSet(DONE_ROWS, next.rows)
            if (store.getBoolean("alerts", false)) {
                val dates = automaticReminderDays(events.asSequence(), next)
                editor.putStringSet(AUTOMATIC_DAYS, dates)
                    .putStringSet(REMINDER_DAYS, reminderDays(saved, visible, dates, next))
            }
            check(editor.commit())
            Triple(saved, next, true)
        }) {
            plans = it.first
            marks = it.second
            notice = when {
                !it.third -> "日程已变化，已重新载入，请再选一次。"
                row in it.second -> "已标记处理，阅读和游玩进度保持不变。"
                else -> "已取消处理标记"
            }
        }
    }

    suspend fun change(id: String, day: LocalDate?, visible: Set<String>, automatic: Set<String>) {
        if (!ready) return
        val expected = plans[id]
        val previous = marks
        operation({
            val latest = readPlans()
            val checked = readMarks()
            if (latest[id] != expected || checked.rows != previous.rows)
                return@operation Triple(latest, checked, false)
            val revised = if (day == null) latest - id else latest + (id to day)
            val values = revised.mapTo(mutableSetOf()) { (owner, date) -> "$date|$owner" }
            val store = storage
            val reset = listOfNotNull(expected, day).map { agendaReceipt(it, id, "personal:$id") }
            val next = AgendaMarks(checked.rows - reset.toSet())
            val editor = store.edit().putStringSet(PLAN_ROWS, values).putStringSet(DONE_ROWS, next.rows)
            if (store.getBoolean("alerts", false)) {
                // During refresh, automatic events can be incomplete. Keep the last
                // published schedule. In the legacy single-bucket format, subtract
                // old plans and retain known automatic events on those same dates.
                val retained = store.getStringSet(AUTOMATIC_DAYS)
                    ?: (store.getStringSet(REMINDER_DAYS).orEmpty() - reminderDates(latest.values.asSequence()))
                val preserved = retained + automatic
                editor.putStringSet(AUTOMATIC_DAYS, preserved)
                    .putStringSet(REMINDER_DAYS, reminderDays(revised, visible, preserved, next))
            }
            check(editor.commit())
            Triple(revised, next, true)
        }) {
            plans = it.first
            marks = it.second
            notice = when {
                !it.third -> "这项安排已变化，请重新选择日期。"
                day == null -> "已取消安排"
                else -> "已安排在 ${day.monthNumber} 月 ${day.dayOfMonth} 日"
            }
        }
    }

    suspend fun updateReminderDays(automatic: Set<String>, visible: Set<String>, expected: AgendaMarks) {
        withContext(Dispatchers.IO) {
            plannerLock.withLock {
                val store = storage
                if (!store.getBoolean("alerts", false)) return@withLock
                // A delayed refresh must never overwrite a plan changed since composition.
                if (readMarks().rows != expected.rows) return@withLock
                val days = reminderDays(readPlans(), visible, automatic, expected)
                if (store.getStringSet(AUTOMATIC_DAYS) != automatic || store.getStringSet(REMINDER_DAYS) != days)
                    check(store.edit().putStringSet(AUTOMATIC_DAYS, automatic)
                        .putStringSet(REMINDER_DAYS, days).commit())
            }
        }
    }

    suspend fun reminders(enabled: Boolean, automatic: Set<String>, visible: Set<String>) {
        if (!ready) return
        val expected = marks
        operation({
            withContext(NonCancellable) {
                if (enabled && readMarks().rows != expected.rows)
                    return@withContext "处理记录已变化，请重新打开日历再开启提醒。"
                val store = storage
                if (!enabled) {
                    // Stop delivery before trying to cancel system work. A delayed worker
                    // will also observe the disabled preference under the planner lock.
                    check(store.edit().putBoolean("alerts", false).commit())
                    return@withContext try { scheduleAgendaReminders(context, false) }
                    catch (_: Exception) { "已关闭日程提醒，旧的系统任务暂未清理。" }
                }
                check(store.edit().putStringSet(AUTOMATIC_DAYS, automatic)
                    .putStringSet(REMINDER_DAYS, reminderDays(readPlans(), visible, automatic, expected)).commit())
                val result = scheduleAgendaReminders(context, true)
                if (result == null) check(store.edit().putBoolean("alerts", true).commit())
                result
            }
        }) { problem ->
            if (problem == null || !enabled) alert = enabled
            notice = problem ?: if (enabled) "已开启本机日程提醒" else "已关闭提醒"
        }
    }
}

@Composable
internal fun rememberAgendaPlan(): AgendaPlan {
    val context = LocalMangaContext.current
    val plan = remember(context) { AgendaPlan(context) }
    LaunchedEffect(plan) { plan.load() }
    return plan
}

@Composable
private fun rememberAgendaPart(
    unavailable: Boolean, read: @Composable () -> AgendaPart,
): AgendaPart {
    if (unavailable) return AgendaPart(message = "请在顶部重新载入作品库", readFailed = true)
    var attempt by remember { mutableIntStateOf(0) }
    val snapshot = key(attempt) { read() }
    // A retry here only re-reads this journal. Never turn a failed local read
    // into consent for a full online refresh.
    return if (snapshot.readFailed) snapshot.copy(refresh = { attempt++ }) else snapshot
}

@Composable
private fun rememberAgendaParts(
    model: MangaViewModel, groups: Map<TodayKind, List<TodayEntry>>, unavailable: Set<TodayKind>,
    today: LocalDate, zone: TimeZone,
): Map<TodayKind, AgendaPart> {
    val comics = rememberAgendaPart(TodayKind.MANGA in unavailable) {
        rememberMangaAgenda(model, groups[TodayKind.MANGA].orEmpty())
    }
    val anime = rememberAgendaPart(TodayKind.ANIME in unavailable) {
        rememberAnimeAgenda(model, groups[TodayKind.ANIME].orEmpty(), today, zone)
    }
    val novels = if (platformKind != PlatformKind.IOS) rememberAgendaPart(TodayKind.NOVEL in unavailable) {
        rememberNovelAgenda(model, groups[TodayKind.NOVEL].orEmpty())
    } else null
    val games = if (dev.mangaflow.galgame.galPlatformAvailable) rememberAgendaPart(TodayKind.GAME in unavailable) {
        rememberGameAgenda(model, groups[TodayKind.GAME].orEmpty())
    } else null
    return buildMap {
        put(TodayKind.MANGA, comics)
        put(TodayKind.ANIME, anime)
        if (novels != null) put(TodayKind.NOVEL, novels)
        if (games != null) put(TodayKind.GAME, games)
    }
}

private fun agendaEvents(
    parts: Map<TodayKind, AgendaPart>, planned: Map<String, LocalDate>, visible: Map<String, TodayEntry>,
    onlyDay: LocalDate?,
): List<AgendaEvent> {
    val personal = planned.asSequence().mapNotNull { (id, day) ->
        if (onlyDay != null && day != onlyDay) return@mapNotNull null
        val work = visible[id] ?: return@mapNotNull null
        AgendaEvent("personal:$id", id, day, work.position.ifBlank { work.action }, AgendaType.PLAN,
            "个人安排", opensProgress = work.resume)
    }
    // Home only needs today's events. Don't allocate or sort the whole release history.
    val releases = parts.values.asSequence().flatMap { it.events.asSequence() }
        .filter { (onlyDay == null || it.day == onlyDay) && it.owner in visible }
    val rows = (personal + releases).distinctBy { Triple(it.owner, it.day, it.key) }.toList()
    return if (onlyDay == null) rows.sortedBy { it.day } else rows
}

/** Both views use a single local snapshot. Network refresh stays in the calendar controls. */
internal class TodayAgenda(
    val plan: AgendaPlan,
    val parts: Map<TodayKind, AgendaPart>,
    val visible: Map<String, TodayEntry>,
    val events: List<AgendaEvent>,
    val today: LocalDate,
    val unavailable: Set<TodayKind>,
    // A committed edit must still reach the shared plan when switching to the overview.
    val editScope: CoroutineScope,
)

@Composable
internal fun rememberTodayAgenda(
    model: MangaViewModel, entries: List<TodayEntry>, groups: Map<TodayKind, List<TodayEntry>>, fullCalendar: Boolean,
    unavailable: Set<TodayKind>, loading: Boolean,
): TodayAgenda {
    val plan = rememberAgendaPlan()
    val visible = remember(entries) { entries.filter { it.eligible }.associateBy { it.key } }
    // Re-read local timestamps after a zone change, including when resuming from sleep.
    fun calendarClock(): Pair<TimeZone, LocalDate> {
        val zone = TimeZone.currentSystemDefault()
        return zone to Clock.System.now().toLocalDateTime(zone).date
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val foreground = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    val clock by produceState(remember { calendarClock() }, foreground) {
        while (foreground) {
            value = calendarClock()
            delay(60_000L)
        }
    }
    val (zone, today) = clock
    val parts = key(zone) { rememberAgendaParts(model, groups, unavailable, today, zone) }
    val day = today.takeUnless { fullCalendar }
    val events = remember(parts.values.map { it.events }, plan.plans, visible, day) {
        agendaEvents(parts, plan.plans, visible, day)
    }
    // Keep the reminder calendar fresh even when the user only opens today's summary.
    // Never publish a partial catalogue or use the current UI filter to schedule alerts.
    val complete = foreground && !loading && plan.ready && plan.alert && unavailable.isEmpty() &&
        parts.values.none { it.checking || it.readFailed || it.reading }
    val marks = plan.marks
    LaunchedEffect(complete, plan, parts.values.map { it.events }, visible.keys, clock, marks) {
        if (!complete) return@LaunchedEffect
        try {
            val automatic = withContext(Dispatchers.Default) {
                automaticReminderDays(parts.values.asSequence().flatMap { it.events.asSequence() }
                    .filter { it.owner in visible }, marks)
            }
            plan.updateReminderDays(automatic, visible.keys, marks)
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { plan.notice = "提醒日期未能保存，请检查存储空间。" }
    }
    return TodayAgenda(plan, parts, visible, events, today, unavailable, rememberCoroutineScope())
}

/** Only calendar dates leave the agenda. Background notices never contain a title or source. */
internal fun automaticReminderDays(events: Sequence<AgendaEvent>, marks: AgendaMarks): Set<String> {
    val today = localToday()
    val end = today.plusDays(366)
    return events.filter { it.type != AgendaType.PLAN && it.day in today..end && it !in marks }
        .map { it.day.toString() }.toSet()
}

private fun reminderDates(dates: Sequence<LocalDate>): Set<String> {
    val today = localToday()
    val end = today.plusDays(366)
    return dates.filter { it in today..end }.map { it.toString() }.toSet()
}

internal suspend fun showDueAgendaReminder(context: PlatformContext, show: () -> Boolean): Boolean =
    withContext(Dispatchers.IO) {
        plannerLock.withLock {
            val store = preferences(context, PLAN_STORE)
            if (!store.getBoolean("alerts", false)) return@withLock false
            val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
            val day = now.date.toString()
            if (now.hour in 8..21 && store.getString("sent") != day &&
                day in store.getStringSet(REMINDER_DAYS, emptySet()).orEmpty() && show()) {
                check(store.edit().putString("sent", day).commit())
            }
            true
        }
    }

@Composable
internal fun DesktopAgendaReminder(allowed: Boolean) {
    if (!allowed || platformKind != PlatformKind.DESKTOP) return
    val context = LocalMangaContext.current
    LaunchedEffect(context) {
        do {
            val enabled = try {
                showDueAgendaReminder(context) {
                    PlatformNotices.show("今天有追更或阅读安排，打开「我的今天」查看。")
                    true
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { true }
            if (!enabled) break
            delay(30L * 60 * 1000)
        } while (true)
    }
}
