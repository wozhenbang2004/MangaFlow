package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.mangaflow.MangaViewModel
import dev.mangaflow.data.hexString
import dev.mangaflow.galgame.GalGame
import dev.mangaflow.galgame.GalGameLibrary
import dev.mangaflow.galgame.GalOnlineGame
import dev.mangaflow.galgame.GalPlayStatus
import dev.mangaflow.galgame.GalSource
import dev.mangaflow.galgame.galCatalogIdentityConflict
import dev.mangaflow.galgame.galPlatformAvailable
import dev.mangaflow.galgame.hasGalTouchGalToken
import dev.mangaflow.galgame.normalizedGalVndbId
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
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

private data class GameReleaseTarget(val owner: String, val work: GalOnlineGame, val touchGal: Boolean) {
    // A re-linked title must never inherit another catalogue entry's release day.
    val key = sha256(listOf(owner, work.stageId, work.vndbId.orEmpty(), work.bangumiId?.toString().orEmpty())
        .joinToString("") { "${it.length}:$it" }.encodeToByteArray()).hexString()
}

private data class GameRelease(val day: LocalDate?, val checked: Long, val attempted: Long) {
    val failed get() = attempted > checked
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

private fun releaseTargets(
    active: List<TodayEntry>, rows: List<GalGame>, access: GameAccess,
): List<GameReleaseTarget> {
    val current = rows.associateBy { it.id }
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
    val candidates = active.mapNotNull { entry ->
        val game = entry.game ?: return@mapNotNull null
        if (entry.key != "game:${game.id}" || current[game.id] != game ||
            !game.todayVisible(access.disabled, access.touchGal)) return@mapNotNull null
        val work = game.agendaWork(access.disabled) ?: return@mapNotNull null
        if (work.stageId in hidden || work.pageUrl in hidden ||
            work.vndbId?.let { "VNDB:vndb:$it" in hidden } == true ||
            work.bangumiId?.let { "BANGUMI:bangumi:$it" in hidden } == true) return@mapNotNull null
        GameReleaseTarget(entry.key, work, game.needsTouchGal())
    }
    return candidates.groupBy { it.work.stageId }.values.mapNotNull { group ->
        // Prefer the most completely linked edition, then a stable local owner.
        val selected = group.minWith(compareByDescending<GameReleaseTarget> {
            (if (it.work.bangumiId != null) 1 else 0) + (if (it.work.vndbId != null) 1 else 0)
        }.thenBy { it.owner })
        selected.takeUnless { group.any { it.work.galCatalogIdentityConflict(selected.work) } }
    }
}

/** Local journal contains only a digest, two timestamps and the exact calendar day.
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
            runCatching { LocalDate.parse(parts[3]) }.getOrNull()?.takeIf {
                checked > 0L && it.year in 1..9999 && it.toString() == parts[3]
            } ?: continue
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
            "$id|${row.attempted}|${row.checked}|${row.day?.toString().orEmpty()}"
        }
        currentCoroutineContext().ensureActive()
        check(prefs.edit().putStringSet("dates", lines).commit())
    }
    records
}

private suspend fun checkRelease(
    context: PlatformContext, target: GameReleaseTarget, previous: GameRelease?, current: suspend () -> Boolean,
): GameRelease {
    val now = wallTimeMillis()
    try {
        val result = withTimeoutOrNull(18_000L) {
            withGalSourceRequest(target.work.source) {
                // Re-check after the provider queue, before sending even an opaque ID.
                check(current())
                GameRelease(target.work.agendaRelease(context), now, now)
            }
        }
        if (result != null) return result
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
    }
    return GameRelease(previous?.day, previous?.checked ?: 0L, now)
}

private suspend fun readGameAgenda(
    context: PlatformContext, library: GalGameLibrary, rows: List<GalGame>, active: List<TodayEntry>, online: Boolean,
    progress: (Int, Int) -> Unit,
): AgendaPart = withContext(Dispatchers.IO) {
    val needsTouchGal = active.any { it.game?.needsTouchGal() == true }
    val access = gameAccess(context, needsTouchGal)
    val targets = releaseTargets(active, rows, access)
    if (targets.isEmpty()) return@withContext AgendaPart(message = "关联已启用的游戏资料页后可查询发售日")
    suspend fun current(checkAccount: Boolean = needsTouchGal): Boolean {
        if (library.items !== rows) return false
        val actual = gameAccess(context, checkAccount)
        return actual.disabled == access.disabled && (!checkAccount || actual.touchGal == access.touchGal)
    }
    var records = gameReleaseJournal(context)
    if (online) {
        // Reserve room for retries without allowing one failing site to block
        // every previously unchecked entry in a large collection.
        val ordered = targets.sortedBy { records[it.key]?.attempted ?: 0L }
        val retry = ordered.filter { records[it.key]?.failed == true }
        val batch = (ordered.take(1) + retry.take(GAME_BATCH / 2) + ordered).distinctBy { it.key }.take(GAME_BATCH)
        val start = monotonicTimeMillis()
        var completed = 0
        val checks = coroutineScope {
            batch.groupBy { it.work.source }.values.map { lane ->
                async {
                    lane.mapNotNull { target ->
                        agendaGameRequests.withPermit {
                            currentCoroutineContext().ensureActive()
                            if (monotonicTimeMillis() - start >= 30_000L) return@withPermit null
                            val result = checkRelease(context, target, records[target.key]) { current(target.touchGal) }
                            withContext(Dispatchers.Main) { progress(++completed, batch.size) }
                            target.key to result
                        }
                    }
                }
            }.awaitAll().flatten().toMap()
        }
        check(current())
        records = gameReleaseJournal(context, checks)
    }
    check(current())
    val today = localToday()
    val window = today.minusDays(366)..today.plusDays(366)
    val events = targets.mapNotNull { target ->
        val row = records[target.key] ?: return@mapNotNull null
        val day = row.day?.takeIf { it in window } ?: return@mapNotNull null
        val label = if (day > today) "预计发售" else "发售日"
        val status = if (row.failed) "上次记录 · 待重试" else "核对"
        AgendaEvent("release:${target.key}", target.owner, day, label, AgendaType.PREMIERE,
            "${target.work.source.title} · ${localDateAt(row.checked)} $status")
    }
    val failed = targets.count { records[it.key]?.failed == true }
    val pending = targets.count { it.key !in records }
    val message = when {
        failed > 0 && pending > 0 -> "$failed 部待重试 · $pending 部待首次核对"
        failed > 0 -> "$failed 部暂未核实，保留已有记录"
        pending > 0 -> "收藏与想玩 · $pending 部待核对" + if (targets.size > GAME_BATCH) " · 每次最多 $GAME_BATCH 部" else ""
        events.isEmpty() && targets.any { records[it.key]?.day != null } -> "已知发售日均在日历范围外"
        events.isEmpty() -> "资料页尚未标明具体发售日"
        targets.size > GAME_BATCH -> "已标明发售日 ${events.size} 部 · 每次轮查 $GAME_BATCH 部"
        else -> "已标明发售日 ${events.size} 部 · 以实际发行安排为准"
    }
    AgendaPart(events, targets.size, message = message, failed = failed)
}

@Composable
internal fun rememberGameAgenda(model: MangaViewModel, entries: List<TodayEntry>): AgendaPart {
    if (!galPlatformAvailable || entries.isEmpty()) return AgendaPart()
    val context = LocalMangaContext.current
    val library = model.galLibrary.value
    val rows = library.items ?: return AgendaPart(message = "游戏库暂不可用", readFailed = true)
    val active = remember(entries) { entries.filter {
        it.eligible && it.game?.let { game ->
            !game.hidden && (game.favorite || game.playStatus == GalPlayStatus.WANT_TO_PLAY)
        } == true
    } }
    if (active.isEmpty()) return AgendaPart(message = "收藏或标为想玩的游戏可查询发售日")
    var permissions by remember(context) { mutableStateOf(Any()) }
    DisposableEffect(context) {
        val store = preferences(context, "galgame_discovery_v1")
        val listener = PreferenceChangeListener { _, name ->
            if (name == null || name == "hidden") permissions = Any()
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        onDispose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    // A changed library starts with a local read. A previous refresh ticket
    // cannot authorize a request for a newly visible or re-linked game.
    val owner = remember(context, library, rows, active, permissions) { Any() }
    var ticket by remember(owner) { mutableStateOf<Any?>(null) }
    var result by remember(owner) {
        mutableStateOf(readingAgenda("正在读取本机发售记录"))
    }
    LaunchedEffect(owner, ticket) {
        try {
            result = readGameAgenda(context, library, rows, active, ticket != null) { done, total ->
                result = result.copy(message = "已核对 $done / $total 部")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            result = AgendaPart(tracked = result.tracked, message = "请重新读取游戏库与发售记录", readFailed = true)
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
