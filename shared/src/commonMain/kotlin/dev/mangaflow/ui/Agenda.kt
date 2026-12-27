package dev.mangaflow.ui

import androidx.compose.runtime.*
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
)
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
private const val AUTOMATIC_DAYS = "automatic_days"
private const val REMINDER_DAYS = "days"
private val plannerLock = Mutex()
@Composable
internal expect fun rememberAgendaPermission(result: (Boolean) -> Unit): () -> Unit

internal expect suspend fun scheduleAgendaReminders(context: PlatformContext, enabled: Boolean): String?

internal class AgendaPlan(private val context: PlatformContext) {
    var plans by mutableStateOf<Map<String, LocalDate>>(emptyMap())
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

    suspend fun load() = operation({ readPlans() to storage.getBoolean("alerts", false) }) {
        plans = it.first
        alert = it.second
        ready = true
    }

    // The worker still reads the union, so an existing installation can deliver
    // scheduled dates before the first visit to the upgraded calendar.
    private fun reminderDays(rows: Map<String, LocalDate>, visible: Set<String>, automatic: Set<String>) =
        automatic + reminderDates(rows.asSequence().filter { it.key in visible }.map { it.value })

    suspend fun change(id: String, day: LocalDate?, visible: Set<String>, automatic: Set<String>) {
        if (!ready) return
        val expected = plans[id]
        operation({
            val latest = readPlans()
            if (latest[id] != expected) return@operation latest to false
            val revised = if (day == null) latest - id else latest + (id to day)
            val values = revised.mapTo(mutableSetOf()) { (owner, date) -> "$date|$owner" }
            val store = storage
            val editor = store.edit().putStringSet(PLAN_ROWS, values)
            if (store.getBoolean("alerts", false)) {
                // During refresh, automatic events can be incomplete. Keep the last
                // published schedule. In the legacy single-bucket format, subtract
                // old plans and retain known automatic events on those same dates.
                val retained = store.getStringSet(AUTOMATIC_DAYS)
                    ?: (store.getStringSet(REMINDER_DAYS).orEmpty() - reminderDates(latest.values.asSequence()))
                val preserved = retained + automatic
                editor.putStringSet(AUTOMATIC_DAYS, preserved)
                    .putStringSet(REMINDER_DAYS, reminderDays(revised, visible, preserved))
            }
            check(editor.commit())
            revised to true
        }) {
            plans = it.first
            notice = when {
                !it.second -> "这项安排已变化，请重新选择日期。"
                day == null -> "已取消安排"
                else -> "已安排在 ${day.monthNumber} 月 ${day.dayOfMonth} 日"
            }
        }
    }

    suspend fun updateReminderDays(automatic: Set<String>, visible: Set<String>) {
        withContext(Dispatchers.IO) {
            plannerLock.withLock {
                val store = storage
                if (!store.getBoolean("alerts", false)) return@withLock
                // A delayed refresh must never overwrite a plan changed since composition.
                val days = reminderDays(readPlans(), visible, automatic)
                if (store.getStringSet(AUTOMATIC_DAYS) != automatic || store.getStringSet(REMINDER_DAYS) != days)
                    check(store.edit().putStringSet(AUTOMATIC_DAYS, automatic)
                        .putStringSet(REMINDER_DAYS, days).commit())
            }
        }
    }

    suspend fun reminders(enabled: Boolean, automatic: Set<String>, visible: Set<String>) {
        if (!ready) return
        operation({
            withContext(NonCancellable) {
                val store = storage
                if (enabled) check(store.edit().putStringSet(AUTOMATIC_DAYS, automatic)
                    .putStringSet(REMINDER_DAYS, reminderDays(readPlans(), visible, automatic)).commit())
                val result = scheduleAgendaReminders(context, enabled)
                if (result == null || !enabled) {
                    check(storage.edit().putBoolean("alerts", enabled).commit())
                }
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
): Map<TodayKind, AgendaPart> {
    val comics = rememberAgendaPart(TodayKind.MANGA in unavailable) {
        rememberMangaAgenda(model, groups[TodayKind.MANGA].orEmpty())
    }
    val anime = rememberAgendaPart(TodayKind.ANIME in unavailable) {
        rememberAnimeAgenda(model, groups[TodayKind.ANIME].orEmpty())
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
    unavailable: Set<TodayKind>,
): TodayAgenda {
    val plan = rememberAgendaPlan()
    val parts = rememberAgendaParts(model, groups, unavailable)
    val visible = remember(entries) { entries.filter { it.eligible }.associateBy { it.key } }
    // Handle an open sheet crossing midnight, resume from sleep and time-zone changes.
    val today by produceState(localToday()) {
        while (true) {
            delay(60_000L)
            value = localToday()
        }
    }
    val day = today.takeUnless { fullCalendar }
    val events = remember(parts.values.map { it.events }, plan.plans, visible, day) {
        agendaEvents(parts, plan.plans, visible, day)
    }
    return TodayAgenda(plan, parts, visible, events, today, unavailable, rememberCoroutineScope())
}

/** Only calendar dates leave the agenda. Background notices never contain a title or source. */
internal fun automaticReminderDays(events: List<AgendaEvent>): Set<String> =
    reminderDates(events.asSequence().filter { it.type != AgendaType.PLAN }.map { it.day })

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
                store.edit().putString("sent", day).commit()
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
            catch (_: Exception) { false }
            if (!enabled) break
            delay(30L * 60 * 1000)
        } while (true)
    }
}
