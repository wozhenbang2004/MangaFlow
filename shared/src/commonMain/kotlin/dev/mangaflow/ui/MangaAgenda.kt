package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.mangaflow.MangaViewModel
import dev.mangaflow.data.Manga
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.plugins.scriptSourceImageEpoch
import dev.mangaflow.data.plugins.sourceImageRevisions
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.storage.BodySourceRegistryEntry
import dev.mangaflow.storage.ShelfState
import dev.mangaflow.storage.UnifiedWorkSettings
import dev.mangaflow.ui.platform.localDateAt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val CHECK_WORKERS = 3
private val mangaChecks = Semaphore(CHECK_WORKERS)

private data class FollowedComic(val owner: String, val work: Manga, val addedAt: Long)

private data class AgendaComic(
    val followed: FollowedComic, val selected: Manga, val key: String, val label: String,
    val session: String,
)

private data class ComicStatus(
    val target: AgendaComic,
    val snapshot: MangaAgendaSnapshot,
    val failed: Boolean = false,
    val pauseSource: Boolean = false,
)

private fun FollowedComic.target(
    context: PlatformContext, model: MangaViewModel, sources: List<BodySourceRegistryEntry>, settings: UnifiedWorkSettings,
): AgendaComic? {
    if (!work.todayVisible(sources, emptyList())) return null
    val id = settings.preferredSources.firstOrNull() ?: work.sourceId
    if (id in settings.excludedSources) return null
    // A disabled or ambiguous preference stays dormant. Do not silently forward
    // this user's check to another provider or discover works by title.
    val selected = if (work.sourceId == id) work else settings.links.singleOrNull {
        it.manga.sourceId == id && it.sameChapterSystem && it.confirmedAt > 0L
    }?.manga ?: return null
    if (!selected.todayVisible(sources, emptyList())) return null
    val source = sources.singleOrNull { it.source.id == id }?.source ?: return null
    val key = mangaAgendaId(owner, addedAt.toString(), id, selected.id,
        scriptSourceImageEpoch(context, work.sourceId), scriptSourceImageEpoch(context, id))
    return AgendaComic(this, selected, key, source.name, model.repository.sourceProbeIdentity(id))
}

private class ComicAgenda(
    val context: PlatformContext, val model: MangaViewModel, val followed: List<FollowedComic>,
    val sources: List<BodySourceRegistryEntry>, val revision: Long, val restore: Long,
) {
    var part by mutableStateOf(AgendaPart(checking = true, message = "正在读取漫画记录"))
        private set
    private val records = linkedMapOf<String, ComicStatus>()
    private var loaded = false

    private fun current(target: AgendaComic): Boolean {
        val library = model.library
        val work = target.followed.work
        val source = target.selected.sourceId
        return library.ready.value && library.restoreError.value == null &&
            library.backupRestored.value == restore && model.unifiedChapters.revision.value == revision &&
            library.shelfStates.value[work.id] == ShelfState.FOLLOWING &&
            (library.favoriteAddedAt(work.id) ?: 0L) == target.followed.addedAt &&
            library.favorites.value.any { it.id == work.id && it.sourceId == work.sourceId } &&
            model.bodySources.entries.value == sources &&
            model.repository.sourceRequestAllowed(work.sourceId, adult = false) &&
            model.repository.sourceRequestAllowed(source, adult = false) &&
            model.repository.sourceProbeIdentity(source) == target.session
    }

    private fun status(): AgendaPart {
        val failed = records.values.count { it.failed }
        val baseline = records.values.count { it.snapshot.checkedAt > 0L }
        val latest = records.values.maxOfOrNull { it.snapshot.checkedAt } ?: 0L
        val skipped = followed.size - records.size
        val message = when {
            failed > 0 -> "$failed 部待重试，已保留原有记录"
            records.isEmpty() -> "请检查追更作品的首选来源是否已启用"
            skipped > 0 -> "$skipped 部首选来源暂不可用"
            baseline == 0 -> "首次检查只记录当前目录"
            baseline < records.size -> "还有 ${records.size - baseline} 部待首次检查"
            else -> "已检查 $baseline 部 · 最近 " + localDateAt(latest)
        }
        return AgendaPart(records.values.flatMap { it.snapshot.events }, records.size, message = message, failed = failed)
    }

    suspend fun load() {
        try {
            val existing = withContext(Dispatchers.IO) {
                val choices = model.unifiedChapters.sourceChoices(followed.mapTo(mutableSetOf()) { it.work.id })
                val saved = model.library.favorites.value.associateBy { it.id }
                followed.mapNotNull { item ->
                    currentCoroutineContext().ensureActive()
                    if (saved[item.work.id]?.sourceId != item.work.sourceId) return@mapNotNull null
                    val target = try {
                        item.target(context, model, sources, choices[item.work.id] ?: UnifiedWorkSettings())
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    } ?: return@mapNotNull null
                    try {
                        ComicStatus(target, mangaAgendaSnapshot(context, target.key, item.owner, target.label))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        ComicStatus(target, MangaAgendaSnapshot(0L, emptyList()), failed = true)
                    }
                }
            }
            existing.associateByTo(records) { it.target.key }
            part = status()
            loaded = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            part = AgendaPart(message = "漫画追更记录读取失败，请重试", failed = followed.size)
        }
    }

    private suspend fun checkOne(row: ComicStatus, timeout: Long): ComicStatus {
        val target = row.target
        val selected = target.selected
        return try {
            withContext(Dispatchers.IO) {
                DownloadRoutingStore.get(context)
                val route = DownloadRoutingStore.sourceRevision(selected.sourceId)
                fun valid() = model.detail.value == null && model.reading.value == null &&
                    current(target) && DownloadRoutingStore.sourceRevision(selected.sourceId) == route
                val detail = mangaChecks.withPermit {
                    check(valid())
                    withTimeout(timeout) {
                        // Read just the selected native directory. No merged-source
                        // discovery, page lookup, download, or reading progress write.
                        model.repository.detailSource(selected.sourceId, selected.id, forceRefresh = true)
                    }
                }
                check(detail.manga.sourceId == selected.sourceId && detail.manga.id == selected.id &&
                    detail.manga.todayVisible(sources, emptyList()) && valid())
                val snapshot = mangaAgendaSnapshot(context, target.key, target.followed.owner, target.label,
                    detail, ::valid)
                ComicStatus(target, snapshot)
            }
        } catch (failure: Exception) {
            // A provider may cancel its own stale request. A cancelled panel or
            // superseded source selection cancels the whole batch instead.
            currentCoroutineContext().ensureActive()
            val pause = failure is DownloadRouteException || failure is TimeoutCancellationException ||
                failure is SourceException && (failure.retryAfterSeconds > 0L ||
                    failure.httpStatus in setOf(209, 210, 401, 403, 429, 503))
            row.copy(failed = true, pauseSource = pause)
        }
    }

    private suspend fun runChecks() {
        if (!loaded) return load()
        val requested = records.values.filter { it.failed }.ifEmpty { records.values.toList() }
        val prefs = model.services.sourceChecks.preferences.value
        val timeout = prefs.timeoutSeconds.coerceIn(1, 45) * 1_000L
        val providers = requested.groupBy { it.target.selected.sourceId }.values
        val pending = providers.iterator()
        var completed = 0
        // The iterator and publication stay on the composition dispatcher. All
        // IO runs in checkOne, with one serial queue per provider.
        coroutineScope {
            repeat(minOf(providers.size, prefs.concurrency.coerceIn(1, CHECK_WORKERS))) {
                launch {
                    while (pending.hasNext()) {
                        var paused = false
                        for (row in pending.next()) {
                            currentCoroutineContext().ensureActive()
                            // A rate limit or authorization error applies to the
                            // whole provider. Keep the unattempted rows retryable.
                            val result = if (paused) row.copy(failed = true) else checkOne(row, timeout)
                            paused = paused || result.pauseSource
                            records[row.target.key] = result
                            completed++
                            part = part.copy(
                                events = if (result.snapshot.events == row.snapshot.events) part.events
                                    else records.values.flatMap { it.snapshot.events },
                                message = "已处理 $completed / ${requested.size} 部",
                            )
                        }
                    }
                }
            }
        }
        part = status()
    }

    fun view(scope: CoroutineScope): AgendaPart {
        val shown = part
        if (shown.checking || shown.tracked == 0 && shown.failed == 0) return shown
        return shown.copy(refresh = {
            if (part === shown) {
                part = shown.copy(checking = true, message = if (loaded) "正在检查漫画目录" else "正在读取漫画记录")
                scope.launch { runChecks() }
            }
        })
    }
}

@Composable
internal fun rememberMangaAgenda(model: MangaViewModel, entries: List<TodayEntry>): AgendaPart {
    val context = LocalMangaContext.current
    val states by model.library.shelfStates.collectAsState()
    val added by model.library.favoriteAddedTimes.collectAsState()
    val followed = remember(entries, states, added) {
        entries.mapNotNull { entry ->
            val work = entry.manga ?: return@mapNotNull null
            if (!entry.saved || !entry.eligible || work.id.startsWith("local:") ||
                states[work.id] != ShelfState.FOLLOWING) return@mapNotNull null
            FollowedComic(entry.key, work, added[work.id] ?: 0L)
        }.distinctBy { it.owner }
    }
    if (followed.isEmpty()) return AgendaPart(message = "可为书架中的漫画开启追更")
    val sources by model.bodySources.entries.collectAsState()
    val revision by model.unifiedChapters.revision.collectAsState()
    val restore by model.library.backupRestored.collectAsState()
    val sessions by sourceImageRevisions.collectAsState()
    val agenda = remember(context, model, followed, sources, revision, restore, sessions) {
        ComicAgenda(context, model, followed, sources, revision, restore)
    }
    return key(agenda) {
        val scope = rememberCoroutineScope()
        LaunchedEffect(agenda) { agenda.load() }
        agenda.view(scope)
    }
}
