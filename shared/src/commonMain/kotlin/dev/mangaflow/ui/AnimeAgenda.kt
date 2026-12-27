package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.mangaflow.MangaViewModel
import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeEpisodeKind
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeLibraryStore
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.AnimeWatchStatus
import dev.mangaflow.anime.animeBangumiReferenceId
import dev.mangaflow.anime.animeMetadataSubjectsMatch
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.sources.AnimeMetadataRepository
import dev.mangaflow.anime.sources.AnimeScheduleDirectory
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.anime.ui.animeEpisodeLabel
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import dev.mangaflow.ui.platform.plusDays
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

private fun AnimeLibraryEntry.activeFollow() =
    followed && (status == AnimeWatchStatus.WATCHING || status == AnimeWatchStatus.WISH)

// A provider hint in externalIds, a matching title or a weekday is never a schedule.
private fun AnimeLibraryEntry.scheduleSubject(): AnimeSubject? {
    if (subject.canonicalBangumiId() != null) return subject
    if (metadataAutoMatchDisabled) return null
    nativeMetadata?.let { return it.takeIf { reference -> reference.canonicalBangumiId() != null } }
    val detail = catalogDetail?.takeIf { it.subject.id == subject.id } ?: return null
    return detail.metadataSubject?.takeIf { reference ->
        animeMetadataSubjectsMatch(detail.subject, reference) && detail.episodes.any {
            it.subjectId == subject.id && it.metadataSubjectId == reference.id &&
                animeBangumiReferenceId(it.metadataEpisodeId) != null
        }
    }
}

/** The calendar may reveal a row, never authorize playback or a title/number-based match. */
internal data class AnimeAgendaTarget(val subjectId: String, val referenceId: String, val episodeId: String) {
    fun accepts(entry: AnimeLibraryEntry): Boolean = entry.subject.id == subjectId && entry.activeFollow() &&
        entry.scheduleSubject()?.id == referenceId && animeBangumiReferenceId(episodeId) != null

    fun locate(detail: AnimeDetail): AnimeEpisode? {
        if (detail.subject.id != subjectId || animeBangumiReferenceId(referenceId) == null ||
            animeBangumiReferenceId(episodeId) == null) return null
        if (subjectId == referenceId && detail.subject.canonicalBangumiId() == null) return null
        if (subjectId != referenceId && detail.metadataSubject?.id?.let { it != referenceId } == true) return null
        return detail.episodes.singleOrNull { it.bangumiKey(subjectId, referenceId) == episodeId }
    }
}

private fun AnimeEpisode.bangumiKey(owner: String, reference: String): String? {
    if (subjectId != owner || kind != AnimeEpisodeKind.MAIN) return null
    val key = if (owner == reference) id else metadataEpisodeId?.takeIf { metadataSubjectId == reference }
    return key?.takeIf { animeBangumiReferenceId(it) != null }
}

private data class Airing(val id: String, val day: LocalDate, val label: String)
private data class Schedule(val rows: List<Airing>, val fresh: Boolean)

private fun AnimeEpisode.airing(key: String): Airing? {
    val date = airDate?.trim()?.takeIf { it.length == 10 } ?: return null
    // Bangumi supplies a calendar date. Only a user's viewing instant needs a time zone.
    val day = runCatching { LocalDate.parse(date) }.getOrNull()?.takeIf { it.year > 0 } ?: return null
    return Airing(key, day, animeEpisodeLabel(this))
}

private fun AnimeScheduleDirectory.schedule(id: String): Schedule = Schedule(
    episodes.mapNotNull { episode -> episode.bangumiKey(id, id)?.let { episode.airing(it) } }, fresh,
)

private data class ScheduleOwner(val key: String, val subjectId: String, val reference: AnimeSubject)
private class ScheduleRequest(val route: DownloadRouteSnapshot?, val generation: Long, val offline: Boolean)
private class ScheduleRead(
    val request: ScheduleRequest?,
    val owners: List<ScheduleOwner>,
    val schedules: Map<String, Schedule>,
    val failed: Set<String>,
    val offline: Boolean,
)

private fun agendaRoute() = try {
    DownloadRoutingStore.activeSourceSnapshot(BANGUMI_PROVIDER, DownloadCategory.ANIME)
} catch (_: Exception) { null }

private suspend fun readAnimeSchedules(
    context: PlatformContext, active: List<TodayEntry>, library: AnimeLibraryStore, epoch: Long,
    source: Lazy<AnimeMetadataRepository>, request: ScheduleRequest?, previous: ScheduleRead?,
    progress: suspend (Int, Int) -> Unit,
): ScheduleRead = withContext(Dispatchers.IO) {
    val owners = active.mapNotNull { entry ->
        val row = entry.anime ?: return@mapNotNull null
        row.scheduleSubject()?.let { ScheduleOwner(entry.key, row.subject.id, it) }
    }
    val known = previous?.schedules.orEmpty().toMutableMap()
    val failed = mutableSetOf<String>()
    val retry = previous?.failed.orEmpty()
    val groups = owners.groupBy { it.reference.id }.filterKeys { retry.isEmpty() || it in retry }.values.toList()
    if (groups.isEmpty()) return@withContext ScheduleRead(request, owners, known, failed, offline = false)
    val repository = source.value
    val network = if (request != null) ExperiencePolicyStore.get(context).usage else null
    val interrupted = atomic(request?.offline == true)
    fun allowed(): Boolean {
        if (request == null || interrupted.value) return false
        if (network?.value?.resources?.networkAvailable == false || request.generation != repository.cacheGeneration ||
            request.route == null || request.route != agendaRoute()) interrupted.value = true
        return !interrupted.value
    }
    fun current(group: List<ScheduleOwner>): Boolean {
        val snapshot = library.state.value
        return !snapshot.readUnavailable && snapshot.restoreEpoch == epoch && group.any { item ->
            val entry = snapshot.entries[item.subjectId]
            entry != null && entry.activeFollow() && entry.scheduleSubject()?.id == item.reference.id
        }
    }
    suspend fun read(group: List<ScheduleOwner>): Pair<String, Schedule?> {
        currentCoroutineContext().ensureActive()
        val reference = group.first().reference
        val id = reference.id
        if (interrupted.value || !current(group)) return id to null
        val directory = try {
            if (request == null) repository.cachedSchedule(reference)
            else if (request.route == null || !allowed()) null
            else withTimeoutOrNull(30_000L) {
                repository.refreshSchedule(reference, request.route) { allowed() && current(group) }
            }
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            null
        }
        return id to directory?.takeIf { current(group) }?.schedule(id)
    }
    // Keep at most two lookups active. A slow catalogue must not hold up an unrelated one.
    val cursor = atomic(0)
    val publish = Mutex()
    var done = 0
    coroutineScope {
        repeat(minOf(groups.size, 2)) {
            launch {
                while (true) {
                    val group = groups.getOrNull(cursor.getAndIncrement()) ?: break
                    val (id, schedule) = read(group)
                    publish.withLock {
                        if (schedule != null) known[id] = schedule
                        else if (request != null) failed += id
                        done++
                        if (request != null && !interrupted.value && done < groups.size) progress(done, groups.size)
                    }
                }
            }
        }
    }
    check(!library.state.value.readUnavailable && library.state.value.restoreEpoch == epoch)
    ScheduleRead(request, owners, known, failed, request?.offline == true || network?.value?.resources?.networkAvailable == false)
}

private data class ScheduledChoice(
    val owner: ScheduleOwner, val airing: Airing, val mapped: Boolean, val watching: Boolean,
    val visit: Long, val localLabel: String?,
)

private val editionPriority = compareByDescending<ScheduledChoice> { it.mapped }
    .thenByDescending { it.watching }.thenByDescending { it.visit }
    .thenByDescending { it.owner.subjectId == it.owner.reference.id }.thenBy { it.owner.key }

private fun ScheduleRead.project(active: List<TodayEntry>, today: LocalDate, zone: TimeZone): AgendaPart {
    val current = active.associateBy { it.key }
    val now = wallTimeMillis()
    val range = today.minusDays(366)..today.plusDays(366)
    val choices = linkedMapOf<Pair<String, String>, ScheduledChoice>()
    val stale = mutableSetOf<String>()
    val noDirectory = mutableSetOf<String>()
    for (owner in owners) {
        val follow = current[owner.key]?.anime ?: continue
        val reference = owner.reference.id
        val primary = owner.subjectId == reference
        val directory = schedules[reference]?.takeIf { it.fresh || it.rows.isNotEmpty() }
        val local = if (primary && directory != null) emptyMap() else buildMap<String, AnimeEpisode> {
            val detail = follow.catalogDetail?.takeIf { it.subject.id == owner.subjectId } ?: return@buildMap
            for (episode in detail.episodes) episode.bangumiKey(owner.subjectId, reference)?.let { put(it, episode) }
        }
        if (directory == null && local.isEmpty()) noDirectory += reference
        else if (directory?.fresh != true) stale += reference
        // A saved primary catalogue uses its own IDs, without supplementary metadata IDs.
        val rows = directory?.rows ?: local.mapNotNull { (key, episode) -> episode.airing(key) }
        val progress = follow.resume
        val visit = progress?.updatedAt?.takeIf { it in 1L..now } ?: 0L
        for (row in rows) {
            if (row.day !in range) continue
            val localId = if (primary) row.id else local[row.id]?.id
            if (localId != null && (localId in follow.completedEpisodeIds ||
                    progress?.completed == true && progress.episodeId == localId)) continue
            val key = reference to row.id
            val candidate = ScheduledChoice(owner, row, localId != null, follow.status == AnimeWatchStatus.WATCHING,
                visit, local[row.id]?.let(::animeEpisodeLabel))
            val old = choices[key]
            if (old == null || editionPriority.compare(candidate, old) < 0) choices[key] = candidate
        }
    }
    val events = choices.values.map { choice ->
        val owner = choice.owner
        val reference = owner.reference.id
        val row = choice.airing
        val day = row.day
        val visit = choice.visit.takeIf { it > 0L }?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(zone).date }
        val afterVisit = choice.mapped && visit != null && day > visit && day < today &&
            reference !in stale && reference !in failed
        val note = when {
            reference in failed -> "核对失败 · 保留原排期"
            reference in stale -> "本机排期 · 待核对"
            !choice.mapped -> "Bangumi 排期 · 本机剧集待匹配"
            day >= today -> "Bangumi 排期 · 以实际播出为准"
            afterVisit -> "上次观看后已过排期 · 播放待确认"
            else -> "Bangumi 历史排期"
        }
        AgendaEvent("episode:${owner.key.length}:${owner.key}:$reference:${row.id}", owner.key, day,
            choice.localLabel ?: row.label, if (afterVisit) AgendaType.UPDATE else AgendaType.PREMIERE, note,
            anime = AnimeAgendaTarget(owner.subjectId, reference, row.id))
    }
    val missing = active.size - owners.size
    val message = buildList {
        when {
            failed.isNotEmpty() -> add(when {
                offline -> "当前离线 · 保留已有排期"
                request?.route == null -> "请检查 Bangumi 线路"
                else -> "${failed.size} 个目录未核实 · 仅重试失败项"
            })
            request != null -> add("已核对 Bangumi 正片排期")
            noDirectory.isNotEmpty() || stale.isNotEmpty() -> add("${(noDirectory + stale).size} 个目录待核对")
            events.isEmpty() && owners.isNotEmpty() -> add("暂无可列出的正片排期")
            owners.isNotEmpty() -> add("本机目录 · 仅列有日期的正片")
        }
        if (missing > 0) add("$missing 部待关联 Bangumi 资料")
    }.joinToString(" · ")
    return AgendaPart(events, active.size, message = message, failed = failed.size)
}

@Composable
internal fun rememberAnimeAgenda(
    model: MangaViewModel, entries: List<TodayEntry>, today: LocalDate = localToday(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): AgendaPart {
    val active = remember(entries) { entries.filter { it.eligible && it.anime?.activeFollow() == true } }
    if (active.isEmpty()) return AgendaPart()
    val context = LocalMangaContext.current
    val library = remember(context) { AnimeLibraryStore.get(context) }
    val repository = remember(context) { lazy { AnimeMetadataRepository(context) } }
    val epoch = library.state.value.restoreEpoch
    // Position checkpoints update the visible dates, never repeat or cancel a consented online read.
    val scope = remember(active) {
        active.associate { item ->
            val row = requireNotNull(item.anime)
            item.key to Triple(row.subject, row.nativeMetadata.takeUnless { row.metadataAutoMatchDisabled },
                row.catalogDetail.takeUnless { row.metadataAutoMatchDisabled })
        }
    }
    val session = remember(context, model, scope, epoch) { Any() }
    var request by remember(session) { mutableStateOf<ScheduleRequest?>(null) }
    var read by remember(session) { mutableStateOf<ScheduleRead?>(null) }
    var part by remember(session) { mutableStateOf(readingAgenda("正在读取本机目录", active.size)) }
    var fault by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session, request) {
        try {
            read = readAnimeSchedules(context, active, library, epoch, repository, request, read) { done, total ->
                withContext(Dispatchers.Main) { part = part.copy(message = "正在核对排期 · $done / $total") }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            fault = true
        }
    }
    val snapshot = read
    LaunchedEffect(session, snapshot, active, today, zone) {
        if (snapshot != null) {
            try {
                val projected = withContext(Dispatchers.Default) { snapshot.project(active, today, zone) }
                part = if (snapshot.request === request) projected
                    else projected.copy(checking = true, failed = 0, message = part.message)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                fault = true
            }
        }
    }
    if (fault) return part.copy(checking = false, reading = false, readFailed = true, message = "暂时无法读取本机排期，请重试")
    if (part.checking || snapshot == null || snapshot.owners.isEmpty()) return part
    return part.copy(refresh = {
        if (!part.checking && !fault && read === snapshot) {
            part = part.copy(checking = true, failed = 0, message = "正在核对 Bangumi 排期")
            request = ScheduleRequest(agendaRoute(), repository.value.cacheGeneration,
                ExperiencePolicyStore.get(context).usage.value.resources.networkAvailable == false)
        }
    })
}
