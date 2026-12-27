package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.mangaflow.MangaViewModel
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
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.anime.ui.animeEpisodeLabel
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate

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

private data class AnimeSchedule(
    val owner: String, val follow: AnimeLibraryEntry, val reference: AnimeSubject,
)

private fun AnimeSchedule.events(complete: List<AnimeEpisode>?, today: LocalDate): List<AgendaEvent> {
    // Linked catalogues own their progress under local IDs, even after a metadata refresh.
    // A native episode without an exact mapping can contribute no completion or unread claim.
    val primary = follow.subject.id == reference.id
    val local = follow.catalogDetail?.takeIf { it.subject.id == follow.subject.id }
        ?.episodes.orEmpty().filter {
            it.subjectId == follow.subject.id && it.metadataSubjectId == reference.id &&
                it.kind == AnimeEpisodeKind.MAIN && animeBangumiReferenceId(it.metadataEpisodeId) != null
        }.associateBy { it.metadataEpisodeId }
    val progress = follow.resume
    val visit = progress?.updatedAt?.takeIf { it in 1L..wallTimeMillis() }?.let(::localDateAt)
    val result = mutableListOf<AgendaEvent>()
    val rows = complete ?: local.values
    for (episode in rows) {
        if (episode.kind != AnimeEpisodeKind.MAIN) continue
        if (complete != null && episode.subjectId != reference.id) continue
        val id = if (complete != null) episode.id else episode.metadataEpisodeId ?: continue
        if (animeBangumiReferenceId(id) == null) continue
        val localId = if (primary) id else local[id]?.id
        if (localId != null && (localId in follow.completedEpisodeIds ||
                progress?.completed == true && progress.episodeId == localId)) continue
        val date = episode.airDate?.trim()?.takeIf { it.length == 10 } ?: continue
        // airDate is the catalogue's calendar date, not a UTC instant.
        val day = runCatching { LocalDate.parse(date) }.getOrNull()?.takeIf { it.year > 0 } ?: continue
        val afterVisit = localId != null && visit != null && day > visit && day < today
        val note = when {
            day >= today -> "Bangumi 排期 · 以实际播出为准"
            afterVisit -> "上次观看后已过排期 · 播放待确认"
            else -> "Bangumi 历史排期"
        }
        result += AgendaEvent("episode:${owner.length}:$owner:${reference.id}:$id", owner, day,
            animeEpisodeLabel(episode), if (afterVisit) AgendaType.UPDATE else AgendaType.PREMIERE, note)
    }
    return result
}

private suspend fun AnimeMetadataRepository.scheduleDirectory(
    reference: AnimeSubject, online: Boolean,
): List<AnimeEpisode>? = try {
    if (online) {
        val route = DownloadRoutingStore.activeSourceSnapshot(BANGUMI_PROVIDER, DownloadCategory.ANIME)
        val generation = cacheGeneration
        val fresh = withTimeoutOrNull(30_000L) {
            detail(reference, allowAutoMatch = false, forceRefresh = true)
        }
        fresh?.takeIf { it.subject?.canonicalBangumiId() == reference.canonicalBangumiId() &&
            it.episodeError == null && it.subjectError == null && generation == cacheGeneration &&
            route == DownloadRoutingStore.activeSourceSnapshot(BANGUMI_PROVIDER, DownloadCategory.ANIME) }?.episodes
    } else cachedDetail(reference)?.takeIf {
        it.subject.canonicalBangumiId() == reference.canonicalBangumiId()
    }?.episodes
} catch (failure: Exception) {
    currentCoroutineContext().ensureActive()
    if (!online) throw failure
    null
}

private data class AnimeAgendaResult(val part: AgendaPart, val canRefresh: Boolean, val retry: Set<String> = emptySet())
private data class AnimeAgendaBatch(val events: List<AgendaEvent>, val failed: Int = 0, val retry: String? = null)

private suspend fun readAnimeSchedules(
    context: PlatformContext, active: List<TodayEntry>, today: LocalDate, online: Boolean,
    previous: List<AgendaEvent>, retry: Set<String>, progress: suspend (Int, Int) -> Unit,
): AnimeAgendaResult = withContext(Dispatchers.IO) {
    val library = AnimeLibraryStore.get(context)
    val repository = AnimeMetadataRepository(context)
    val schedules = active.mapNotNull { entry ->
        val row = entry.anime ?: return@mapNotNull null
        row.scheduleSubject()?.let { AnimeSchedule(entry.key, row, it) }
    }
    val fallback = previous.groupBy { it.owner }
    val events = mutableListOf<AgendaEvent>()
    var failed = 0
    val failedIds = mutableSetOf<String>()
    val all = schedules.groupBy { it.reference.id }
    val groups = if (online && retry.isNotEmpty()) {
        for ((id, items) in all) if (id !in retry) {
            for (item in items) events += fallback[item.owner].orEmpty()
        }
        all.filterKeys { it in retry }.values
    } else all.values
    suspend fun read(group: List<AnimeSchedule>): AnimeAgendaBatch {
        currentCoroutineContext().ensureActive()
        val reference = group.first().reference
        val snapshot = library.state.value
        check(!snapshot.readUnavailable)
        val visible = group.filter { item ->
            val current = snapshot.entries[item.follow.subject.id]
            current != null && current.activeFollow() && current.scheduleSubject()?.id == reference.id
        }
        if (visible.isEmpty()) return AnimeAgendaBatch(emptyList())
        val directory = repository.scheduleDirectory(reference, online)
        currentCoroutineContext().ensureActive()
        val retain = online && directory == null
        val after = library.state.value
        check(!after.readUnavailable)
        val rows = visible.flatMap { item ->
            val id = item.follow.subject.id
            if (after.entries[id] !== snapshot.entries[id]) emptyList()
            else if (retain) fallback[item.owner] ?: item.events(null, today)
            else item.events(directory, today)
        }
        return if (retain) AnimeAgendaBatch(rows, visible.size, reference.id) else AnimeAgendaBatch(rows)
    }
    // One lookup for linked editions. Limit parallelism and don't allocate a
    // separate network coroutine for every show on a large shelf at once.
    var finished = 0
    for (chunk in groups.chunked(2)) {
        val batch = coroutineScope { chunk.map { async { read(it) } }.awaitAll() }
        for (row in batch) {
            events += row.events
            failed += row.failed
            row.retry?.let { failedIds.add(it) }
        }
        finished += chunk.size
        if (online && finished < groups.size) progress(finished, groups.size)
    }
    val missing = active.size - schedules.size
    val message = when {
        failed > 0 -> "仅重试失败的 $failed 部，保留已有排期"
        missing > 0 -> "$missing 部待关联 Bangumi 资料"
        events.isEmpty() -> "暂无可列出的正片排期"
        online -> "已核对 Bangumi 正片排期"
        else -> "本机目录 · 仅列标明日期的正片"
    }
    AnimeAgendaResult(AgendaPart(events, active.size, message = message, failed = failed), all.isNotEmpty(), failedIds)
}

@Composable
internal fun rememberAnimeAgenda(model: MangaViewModel, entries: List<TodayEntry>): AgendaPart {
    val active = remember(entries) { entries.filter { it.eligible && it.anime?.activeFollow() == true } }
    if (active.isEmpty()) return AgendaPart()
    val context = LocalMangaContext.current
    val today = localToday()
    var request by remember(context, model, active, today) { mutableStateOf<Any?>(null) }
    var retry by remember(context, model, active, today) { mutableStateOf(emptySet<String>()) }
    var canCheck by remember(context, model, active, today) { mutableStateOf(false) }
    var result by remember(context, model, active, today) {
        mutableStateOf(readingAgenda("正在读取本机目录", active.size))
    }
    LaunchedEffect(context, model, active, today, request) {
        try {
            val records = readAnimeSchedules(context, active, today, request != null, result.events, retry) { done, total ->
                withContext(Dispatchers.Main) { result = result.copy(message = "正在核对排期 · $done / $total") }
            }
            result = records.part
            canCheck = records.canRefresh
            retry = records.retry
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            canCheck = true
            result = result.copy(checking = false, reading = false, readFailed = true, message = "暂时无法读取本机排期，请重试")
        }
    }
    return result.copy(refresh = if (!canCheck) null else ({
        if (!result.checking) {
            result = result.copy(checking = true, failed = 0, message = "正在核对 Bangumi 排期")
            request = Any()
        }
    }))
}
