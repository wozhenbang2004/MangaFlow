package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.MangaViewModel
import dev.mangaflow.data.hexString
import dev.mangaflow.galgame.GalGame
import dev.mangaflow.galgame.GalGameLibrary
import dev.mangaflow.galgame.GalOnlineGame
import dev.mangaflow.galgame.GalPlayStatus
import dev.mangaflow.galgame.GalSource
import dev.mangaflow.galgame.galPlatformAvailable
import dev.mangaflow.galgame.groupGalCatalog
import dev.mangaflow.galgame.hasGalTouchGalToken
import dev.mangaflow.galgame.normalizedGalVndbId
import dev.mangaflow.galgame.touchGalSessionChanges
import dev.mangaflow.galgame.withGalSourceRequest
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.PreferenceChangeListener
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import dev.mangaflow.ui.platform.plusDays
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate

private const val GAME_BATCH = 12
private val agendaGameWriter = Mutex()
private val agendaGameRequests = Semaphore(2)

private fun releaseDigest(vararg fields: String) =
    sha256(fields.joinToString("") { "${it.length}:$it" }.encodeToByteArray()).hexString()

private class GameReleaseEdition(game: GalGame, val work: GalOnlineGame) {
    val owner = "game:${game.id}"
    val touchGal = game.needsTouchGal()
    private val addedAt = game.addedAt
    private val previous = releaseDigest(owner, work.stageId, work.vndbId.orEmpty(), work.bangumiId?.toString().orEmpty())
    val key = releaseDigest(previous, work.pageUrl, addedAt.toString())

    // Before Kayo stored an edition binding, the latest successful lookup (or a
    // first failed attempt) must at least postdate the current library record.
    fun read(records: Map<String, GameRelease>) = records[key] ?: records[previous]?.takeIf {
        addedAt > 0 && (if (it.checked > 0) it.checked else it.attempted) >= addedAt
    }
}

private class GameReleaseTarget(
    val editions: List<GameReleaseEdition>, val work: GalOnlineGame,
) {
    val touchGal = editions.any { it.touchGal }
    fun latest(records: Map<String, GameRelease>) =
        editions.mapNotNull { it.read(records) }.maxByOrNull { it.attempted }
}

private data class GameRelease(val date: AgendaReleaseDate?, val checked: Long, val attempted: Long) {
    val failed get() = attempted > checked
    fun stale(today: LocalDate) = checked > 0 && localDateAt(checked) <= today.minusDays(7)
}
private data class GameAccess(val disabled: Set<String>, val touchGal: Boolean)

private fun GalGame.needsTouchGal() = onlineSource == GalSource.TOUCHGAL || catalogReference?.source == GalSource.TOUCHGAL

private suspend fun gameAccess(context: PlatformContext, needsTouchGal: Boolean): GameAccess {
    val hidden = preferences(context, "galgame_discovery_v1").getStringSet("hidden", emptySet()).orEmpty().toSet()
    val authorized = try {
        needsTouchGal && GalSource.TOUCHGAL.name !in hidden && hasGalTouchGalToken(context)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
    return GameAccess(hidden, authorized)
}

private fun GalGame.followsRelease() = !hidden && (favorite || playStatus == GalPlayStatus.WANT_TO_PLAY)

private fun releaseTargets(active: List<GalGame>, rows: List<GalGame>, access: GameAccess): List<GameReleaseTarget> {
    val current = rows.associateBy { it.id }
    // The parent combines four independently refreshed catalogues. A lagging
    // projection cannot replace the reminder schedule with a partial game list.
    check(active.all { current[it.id] == it })
    // Index hidden editions once. A second installed copy or mirror can refer to
    // the same catalogue identity under a different local ID.
    val hidden = buildSet<String> {
        for (other in rows) if (other.hidden) {
            add(other.id)
            other.onlinePage?.trimEnd('/')?.let { add(it) }
            other.catalogReference?.page?.trimEnd('/')?.let { add(it) }
            normalizedGalVndbId(other.vndbId)?.let { add("VNDB:vndb:$it") }
            other.bangumiId?.let { add("BANGUMI:bangumi:$it") }
        }
    }
    val candidates = active.mapNotNull { game ->
        if (!game.followsRelease() ||
            !game.todayVisible(access.disabled, access.touchGal)) return@mapNotNull null
        val work = game.agendaWork(access.disabled) ?: return@mapNotNull null
        if (work.stageId in hidden || work.pageUrl in hidden ||
            work.vndbId?.let { "VNDB:vndb:$it" in hidden } == true ||
            work.bangumiId?.let { "BANGUMI:bangumi:$it" in hidden } == true) return@mapNotNull null
        GameReleaseEdition(game, work)
    }
    return candidates.groupBy { it.work.stageId }.values.mapNotNull { group ->
        // Check the whole group, including conflicts masked by an incomplete first row.
        val vn = group.mapNotNull { it.work.vndbId }.distinct()
        val bgm = group.mapNotNull { it.work.bangumiId }.distinct()
        if (vn.size > 1 || bgm.size > 1 || group.any { it.work.pageUrl != group.first().work.pageUrl })
            return@mapNotNull null
        val editions = group.sortedWith(compareByDescending<GameReleaseEdition> {
            (if (it.work.bangumiId != null) 1 else 0) + (if (it.work.vndbId != null) 1 else 0)
        }.thenBy { it.owner })
        GameReleaseTarget(editions, editions.first().work.copy(vndbId = vn.singleOrNull(), bangumiId = bgm.singleOrNull()))
    }
}

/** Local journal contains only a digest, two timestamps and the provider's date.
 * A successful undated response withdraws an old date. A failed lookup keeps it. */
private suspend fun gameReleaseJournal(
    context: PlatformContext, changes: Map<String, GameRelease> = emptyMap(),
): Map<String, GameRelease> = agendaGameWriter.withLock {
    val prefs = preferences(context, "game_agenda_v1")
    val records = mutableMapOf<String, GameRelease>()
    val now = wallTimeMillis()
    for (line in prefs.getStringSet("dates", emptySet()).orEmpty()) {
        val parts = line.split('|', limit = 4)
        if (parts.size != 4 || parts[0].length != 64) continue
        val attempted = parts[1].toLongOrNull()?.takeIf { it in 1L..now } ?: continue
        val checked = parts[2].toLongOrNull()?.takeIf { it in 0L..attempted } ?: continue
        val date = if (parts[3].isEmpty()) null else {
            AgendaReleaseDate.parse(parts[3])?.takeIf { checked > 0L } ?: continue
        }
        records[parts[0]] = GameRelease(date, checked, attempted)
    }
    if (changes.isNotEmpty()) {
        for ((id, row) in changes) {
            val stored = records[id]
            if (stored != null && stored.attempted > row.attempted) continue
            records[id] = if (stored != null && stored.checked > row.checked) stored.copy(attempted = row.attempted) else row
        }
        val lines = records.entries.sortedByDescending { it.value.attempted }.take(4096).mapTo(mutableSetOf()) { (id, row) ->
            "$id|${row.attempted}|${row.checked}|${row.date?.value.orEmpty()}"
        }
        currentCoroutineContext().ensureActive()
        check(prefs.edit().putStringSet("dates", lines).commit())
    }
    records
}

private suspend fun checkRelease(
    context: PlatformContext, target: GameReleaseTarget, previous: GameRelease?, remaining: Long,
    current: suspend () -> Boolean,
): GameRelease? {
    var attempted = 0L
    try {
        val result = withTimeoutOrNull(minOf(18_000L, remaining)) {
            withGalSourceRequest(target.work.source) {
                // Waiting for a busy source does not count as a failed release lookup.
                check(current())
                attempted = wallTimeMillis()
                val date = target.work.agendaRelease(context)
                val checked = maxOf(attempted, wallTimeMillis())
                GameRelease(date, checked, checked)
            }
        }
        if (result != null) return result
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
    }
    if (attempted == 0L) return null
    return GameRelease(previous?.date, previous?.checked ?: 0L, maxOf(attempted, wallTimeMillis()))
}

private fun GameRelease.status(today: LocalDate): String = when {
    checked == 0L -> "核对失败 · 请在日历重试"
    failed -> "${localDateAt(checked)} 记录 · 待重试"
    stale(today) -> "${localDateAt(checked)} 记录 · 待更新"
    else -> "${localDateAt(checked)} 核对"
}

private fun releaseSummary(
    targets: List<GameReleaseTarget>, records: Map<String, GameRelease>, today: LocalDate,
    requested: Int, completed: Int,
): AgendaPart {
    val byStage = targets.associateBy { it.work.stageId }
    val rows = byStage.mapValues { it.value.latest(records) }
    val groups = groupGalCatalog(targets.map { it.work })
    val window = today.minusDays(366)..today.plusDays(366)
    // Independently linked sources can report the same calendar event. Merge only
    // catalogue-confirmed works on the same day. Each different date keeps its owner.
    val events = buildList {
        for (group in groups) {
            val dated = group.origins.mapNotNull { work ->
                val row = rows[work.stageId] ?: return@mapNotNull null
                val day = row.date?.day?.takeIf { it in window } ?: return@mapNotNull null
                day to work
            }.groupBy({ it.first }, { it.second })
            for ((day, sources) in dated) {
                // The event receipt includes this owner's key. Refresh completion order
                // must not make an already handled date reappear in the reminders.
                val source = sources.minBy { it.stageId }
                val target = byStage.getValue(source.stageId)
                val row = checkNotNull(rows[source.stageId])
                // A newly linked sibling may not yet have a receipt of its own.
                // Open the edition whose local detail actually has this date.
                val version = target.editions.first { it.read(records) === row }
                val label = if (day > today) "预计发售" else "发售日"
                val detail = listOfNotNull(
                    if (sources.size > 1) "${source.source.title} 等 ${sources.size} 个来源" else source.source.title,
                    row.status(today), "另有不同日期".takeIf { dated.size > 1 },
                ).joinToString(" · ")
                add(AgendaEvent("release:${version.key}", version.owner, day, label, AgendaType.PREMIERE, detail))
            }
        }
    }
    val failed = targets.filter { rows[it.work.stageId]?.failed == true }
    val pending = rows.values.count { it == null }
    val checked = rows.values.filterNotNull().filterNot { it.failed }
    val stale = checked.count { it.stale(today) }
    val partial = checked.count { it.date != null && it.date.day == null }
    val missing = checked.count { it.date == null }
    val message = buildList {
        if (requested > 0) add("本次完成 $completed / $requested 项")
        if (events.isNotEmpty()) add("日历内 ${events.size} 项")
        else if (checked.any { it.date?.day != null }) add("已知日期在日历范围外")
        if (failed.isNotEmpty()) {
            val names = failed.map { it.work.source.title }.distinct()
            add("${names.take(2).joinToString("、")}${if (names.size > 2) "等" else ""} ${failed.size} 项待重试")
        }
        if (pending > 0) add("$pending 项待首次核对")
        if (stale > 0) add("$stale 项已满 7 天")
        if (partial > 0) add("$partial 项仅有年份或月份")
        if (missing > 0) add("$missing 项未定日期")
        if (requested > completed) add("未完成项可继续检查")
        else if (targets.size > GAME_BATCH) add("每次最多 $GAME_BATCH 项")
    }.joinToString(" · ")
    return AgendaPart(events, groups.size, message = message, failed = failed.size)
}

private suspend fun readGameAgenda(
    context: PlatformContext, library: GalGameLibrary, rows: List<GalGame>, active: List<GalGame>,
    account: Any, online: Boolean, progress: (Int, Int) -> Unit,
): AgendaPart = withContext(Dispatchers.IO) {
    val needsTouchGal = active.any { it.needsTouchGal() }
    val access = gameAccess(context, needsTouchGal)
    val targets = releaseTargets(active, rows, access)
    if (targets.isEmpty()) return@withContext AgendaPart(message = "请先在游戏库核对作品关联及资料来源")
    suspend fun current(checkAccount: Boolean = needsTouchGal): Boolean {
        if (library.items !== rows || touchGalSessionChanges.value !== account) return false
        val actual = gameAccess(context, checkAccount)
        return library.items === rows && touchGalSessionChanges.value === account &&
            actual.disabled == access.disabled && (!checkAccount || actual.touchGal == access.touchGal)
    }
    var records = gameReleaseJournal(context)
    val done = mutableMapOf<GameReleaseTarget, GameRelease>()
    var requested = 0
    if (online) {
        val prior = targets.associateWith { it.latest(records) }
        val ordered = targets.sortedBy { prior[it]?.attempted ?: 0L }
        val retry = ordered.filter { prior[it]?.failed == true }
        val today = localToday()
        val pool = if (retry.isEmpty()) ordered else ordered.filter { target ->
            prior[target]?.let { it.failed || it.stale(today) } != false
        }
        val batch = (pool.take(1) + retry.take(GAME_BATCH / 2) + pool).distinct().take(GAME_BATCH)
        requested = batch.size
        val start = monotonicTimeMillis()
        try {
            coroutineScope {
                batch.groupBy { it.work.source }.values.map { lane ->
                    async {
                        for (target in lane) {
                            val row = agendaGameRequests.withPermit {
                                currentCoroutineContext().ensureActive()
                                val remaining = 30_000L - (monotonicTimeMillis() - start)
                                if (remaining <= 0L) return@withPermit null
                                checkRelease(context, target, prior[target], remaining) { current(target.touchGal) }
                            } ?: break
                            withContext(Dispatchers.Main) {
                                done[target] = row
                                progress(done.size, batch.size)
                            }
                        }
                    }
                }.awaitAll()
            }
        } finally {
            // All lanes have stopped. Closing the calendar can keep completed work,
            // but a replacement library, provider permission or account cannot.
            if (done.isNotEmpty()) withContext(NonCancellable) {
                if (current()) {
                    val changes = buildMap {
                        for ((target, result) in done) for (edition in target.editions) put(edition.key, result)
                    }
                    records = gameReleaseJournal(context, changes)
                }
            }
        }
    }
    check(current())
    releaseSummary(targets, records, localToday(), requested, done.size)
}

@Composable
private fun rememberReleaseOwner(
    context: PlatformContext, library: GalGameLibrary, rows: List<GalGame>, account: Any, observeDates: Boolean,
): Any {
    var permissions by remember(context) { mutableStateOf(Any()) }
    DisposableEffect(context, observeDates) {
        val store = preferences(context, "galgame_discovery_v1")
        val dates = if (observeDates) preferences(context, "game_agenda_v1") else null
        val listener = PreferenceChangeListener { _, name ->
            if (name == null || name == "hidden" || name == "dates") permissions = Any()
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        dates?.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            store.unregisterOnSharedPreferenceChangeListener(listener)
            dates?.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val foreground = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    val day by produceState(localToday(), foreground) {
        while (foreground) {
            value = localToday()
            delay(60_000L)
        }
    }
    return remember(context, library, rows, permissions, account, day, foreground) { Any() }
}

internal class GameAgendaInfo(val work: GalOnlineGame, val summary: String)

/** The local game page can explain a calendar entry without requesting the catalogue.
 * Only an explicit click on the named provider opens its online detail. */
@Composable
internal fun rememberGameAgendaInfo(library: GalGameLibrary, game: GalGame): GameAgendaInfo? {
    if (!game.followsRelease()) return null
    val context = LocalMangaContext.current
    val rows = library.items ?: return null
    val account = touchGalSessionChanges.collectAsState().value
    val owner = rememberReleaseOwner(context, library, rows, account, observeDates = true)
    var info by remember(owner, game) { mutableStateOf<GameAgendaInfo?>(null) }
    LaunchedEffect(owner, game) {
        try {
            info = withContext(Dispatchers.IO) {
                val access = gameAccess(context, game.needsTouchGal())
                val target = releaseTargets(listOf(game), rows, access).singleOrNull() ?: return@withContext null
                val row = target.latest(gameReleaseJournal(context))
                val today = localToday()
                if (library.items !== rows || touchGalSessionChanges.value !== account) return@withContext null
                val label = when {
                    row == null -> "发售日待核对 · 可在日历手动检查"
                    row.checked == 0L -> "发售日核对失败 · 可在日历重试"
                    row.date == null -> "发售日未定 · ${row.status(today)}"
                    row.date.day == null -> "发售资料 ${row.date.label} · 未公布具体日期 · ${row.status(today)}"
                    row.date.day > today -> "预计发售 ${row.date.label} · ${row.status(today)}"
                    else -> "发售日 ${row.date.label} · ${row.status(today)}"
                }
                GameAgendaInfo(target.work.copy(title = game.title, cover = game.cover, artwork = game.artwork,
                    synopsis = game.synopsis, aliases = game.aliases), label)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            info = null
        }
    }
    return info
}

@Composable
internal fun rememberGameAgenda(model: MangaViewModel, entries: List<TodayEntry>): AgendaPart {
    if (!galPlatformAvailable || entries.isEmpty()) return AgendaPart()
    val context = LocalMangaContext.current
    val library = model.galLibrary.value
    val rows = library.items ?: return AgendaPart(message = "游戏库暂不可用", readFailed = true)
    val active = remember(entries) { entries.mapNotNull { entry ->
        entry.game?.takeIf { entry.eligible && entry.key == "game:${it.id}" && it.followsRelease() }
    } }
    if (active.isEmpty()) return AgendaPart(message = "收藏或标为想玩的游戏可查询发售日")
    val account = touchGalSessionChanges.collectAsState().value
    val access = rememberReleaseOwner(context, library, rows, account, observeDates = false)
    // A changed library starts with a local read. A previous refresh ticket
    // cannot authorize a request for a newly visible or re-linked game.
    val owner = remember(access, active) { Any() }
    var ticket by remember(owner) { mutableStateOf<Any?>(null) }
    var result by remember(owner) {
        mutableStateOf(readingAgenda("正在读取本机发售记录"))
    }
    LaunchedEffect(owner, ticket) {
        try {
            result = readGameAgenda(context, library, rows, active, account, ticket != null) { done, total ->
                result = result.copy(message = "已核对 $done / $total 项")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            result = result.copy(checking = false, reading = false, message = "请重新读取游戏库与发售记录", readFailed = true)
        }
    }
    val shown = result
    return shown.copy(refresh = if (shown.checking || shown.tracked == 0 && shown.failed == 0) null else ({
        if (result === shown) {
            result = shown.copy(checking = true, failed = 0, message = "正在核对游戏发售日")
            ticket = Any()
        }
    }))
}
