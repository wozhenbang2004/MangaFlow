package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.mangaflow.MangaViewModel
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.animeAuthoritativeIds
import dev.mangaflow.anime.animeSubjectIds
import dev.mangaflow.anime.animeWorkTitlesConflict
import dev.mangaflow.anime.conflictingAnimeIds
import dev.mangaflow.anime.ui.AnimePoster
import dev.mangaflow.data.searchFailureMessage
import dev.mangaflow.data.SourceException
import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.anime.sources.readPause
import dev.mangaflow.anime.sources.requiresAccessCheck
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.galgame.GalOnlineThumb
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.novel.NovelCover
import dev.mangaflow.novel.sameReadingEdition
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.normalizeNfkc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.IO
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val SOURCE_LIMIT = 18
private const val FIRST_SOURCES = 2
// Reserve room for a first answer from every section, even when extra catalogues are slow.
private val onlineRequests = Semaphore(6)
private val extraRequests = Semaphore(2)

private fun OnlineWork.sameResult(other: OnlineWork): Boolean = when (this) {
    is OnlineWork.Comic -> other is OnlineWork.Comic && manga.sameTodayEdition(other.manga)
    is OnlineWork.Book -> other is OnlineWork.Book && book.sameReadingEdition(other.book)
    is OnlineWork.Show -> other is OnlineWork.Show && subject.sameWorkEdition(other.subject)
    is OnlineWork.Game -> other is OnlineWork.Game && game.pageUrl == other.game.pageUrl &&
        (game.bangumiId == null || other.game.bangumiId == null || game.bangumiId == other.game.bangumiId) &&
        (game.catalogVndbId == null || other.game.catalogVndbId == null || game.catalogVndbId == other.game.catalogVndbId)
}

internal fun AnimeSubject.sameWorkEdition(other: AnimeSubject): Boolean =
    id == other.id && !conflictingAnimeIds(animeAuthoritativeIds(animeSubjectIds(this)),
        animeAuthoritativeIds(animeSubjectIds(other))) &&
        !animeWorkTitlesConflict(listOf(title, originalTitle), listOf(other.title, other.originalTitle))

/** Stable order within the same evidence level. Titles guide presentation only. */
private fun OnlineAnswer.ranked(query: String, limit: Int): OnlineAnswer {
    val term = compactReadingName(normalizeNfkc(query).lowercase())
    fun relevance(item: OnlineWork): Int {
        if (term.isBlank()) return 0
        val title = compactReadingName(normalizeNfkc(item.title).lowercase())
        return when {
            title == term -> 0
            item.aliases.take(12).any { compactReadingName(normalizeNfkc(it).lowercase()) == term } -> 1
            title.startsWith(term) -> 2
            term in title -> 3
            else -> 4
        }
    }
    // A sparse first record cannot bridge a pair of contradictory upstream
    // identities. Compare within a provider, and never expose raw ids in errors.
    val buckets = linkedMapOf<String, MutableList<OnlineWork>>()
    val rejected = mutableSetOf<String>()
    for (row in rows) {
        if (row.title.isBlank() || row.key in rejected || buckets.size >= 160 && row.key !in buckets) continue
        val bucket = buckets.getOrPut(row.key) { mutableListOf() }
        if (row in bucket) continue
        if (bucket.size >= 8 || bucket.any { !row.sameResult(it) }) rejected += row.key
        else bucket += row
    }
    val ranked = buckets.asSequence().filterNot { it.key in rejected }.map { it.value.first() }
        .map { relevance(it) to it }.sortedBy { it.first }.take(limit).map { it.second }.toList()
    if (rejected.isEmpty()) return copy(rows = ranked)
    val message = "已隐藏 ${rejected.size} 个版本不明确的条目"
    return copy(rows = ranked, problem = listOfNotNull(problem, message).joinToString(" · "), excluded = rejected)
}

private suspend fun OnlineProvider.request(query: String, limit: Int, retry: Boolean): OnlineAnswer {
    if (route == null) return OnlineAnswer(problem = "请检查来源线路设置")
    return try {
        onlineRequests.withPermit {
            withTimeoutOrNull(timeoutMillis) {
                withContext(Dispatchers.IO) {
                    check(current())
                    val answer = read(retry).ranked(query, limit)
                    check(current())
                    answer
                }
            } ?: OnlineAnswer(problem = "查询超时")
        }
    } catch (cancelled: CancellationException) {
        // A cancelled shared transport can outlive its own cache entry. Only
        // surface that as an error if this search itself is still active.
        currentCoroutineContext().ensureActive()
        OnlineAnswer(problem = "查询中断")
    } catch (failure: Exception) {
        currentCoroutineContext().ensureActive()
        val status = when (failure) {
            is SourceException -> failure.httpStatus
            is AnimeSourceException -> failure.httpStatus
            else -> null
        }
        val deadline = when (failure) {
            is SourceException -> failure.retryAfterSeconds.takeIf { it > 0L }
                ?.let { monotonicTimeMillis() + it.coerceAtMost(86_400L) * 1000L }
            is AnimeSourceException -> failure.readPause()?.until ?: failure.retryAfterSeconds
                .takeIf { it > 0L && failure.requiresAccessCheck }
                ?.let { failure.receivedAt + it.coerceAtMost(86_400L) * 1000L }
            else -> null
        }
        val denied = status in setOf(209, 210, 401, 403, 407) ||
            failure is AnimeSourceException && failure.requiresAccessCheck
        val detail = when (status) {
            401 -> "请检查登录状态后重新搜索"
            407 -> "请检查代理授权后重新搜索"
            209, 210, 403 -> "请到原站确认访问要求后重新搜索"
            429 -> "来源限制请求频率"
            503 -> "来源暂时繁忙"
            else -> when {
                denied -> "请到原站确认访问要求后重新搜索"
                deadline != null -> "来源要求稍后再试"
                else -> searchFailureMessage(failure)
            }
        }
        OnlineAnswer(problem = detail, retryAt = deadline, accessDenied = denied)
    }
}

private enum class SearchConnection { ACTIVE, BACKGROUND, OFFLINE }

private class OnlineSection(val kind: TodayKind) {
    var group by mutableStateOf(OnlineGroup(kind, emptyList(), loading = true))
        private set
    var attempt by mutableIntStateOf(0)
        private set
    private var choose: ((String?) -> Unit)? = null
    private var retained: OnlineGroup? = null

    fun refreshSources(shown: OnlineGroup) {
        if (shown !== group || shown.loading || !shown.sourcesChanged) return
        // Refreshing a directory is not consent to search its new providers.
        retained = shown
        group = shown.copy(loading = true, sourcesChanged = false)
        attempt++
    }

    fun request(shown: OnlineGroup, id: String?) {
        if (shown !== group || shown.offline) return
        val active = choose
        if (active != null && shown.sources.isNotEmpty()) return active(id)
        if (id != null || shown.loading || shown.error == null) return
        retained = null
        group = shown.copy(loading = true, error = null)
        attempt++
    }

    /** Keep successful provider results and completion order. A return from detail
     * is local-only, including when the last provider was interrupted on the way out. */
    private suspend fun fetch(
        sources: List<OnlineProvider>, connection: Flow<SearchConnection>, previous: OnlineGroup?, query: String,
        changes: Flow<Set<String>>,
    ) = coroutineScope {
        val revoked = withContext(Dispatchers.IO) {
            sources.filterNot { it.current() }.mapTo(mutableSetOf()) { it.id }
        }
        val tasks = mutableMapOf<String, Job>()
        val requested = linkedSetOf<String>()
        val running = mutableSetOf<String>()
        val answers = linkedMapOf<String, OnlineAnswer>()
        // Never substitute a third provider for one revoked after submission.
        val initial = sources.filterNot { it.manual }.take(FIRST_SOURCES).filterNot { it.id in revoked }
        val interrupted = OnlineAnswer(problem = "查询已暂停，点按重试")
        if (previous != null) {
            val old = previous.sources.filter { it.requested }
            if (old.isEmpty()) initial.forEach { requested += it.id; answers[it.id] = interrupted }
            for (status in old.sortedBy { state ->
                previous.rows.indexOfFirst { it.key in state.keys.orEmpty() }.let { if (it < 0) Int.MAX_VALUE else it }
            }) {
                val provider = sources.firstOrNull { it.id == status.id && it.id !in revoked } ?: continue
                requested += status.id
                answers[status.id] = if (status.route != provider.route) OnlineAnswer(problem = "线路已变化，请重新搜索")
                else OnlineAnswer(previous.rows.filter { it.key in status.keys.orEmpty() },
                    if (status.loading) interrupted.problem else status.problem, retryAt = status.retryAt,
                    accessDenied = status.accessDenied)
            }
        }
        fun publish(offline: Boolean = false) {
            val rows = answers.values.flatMap { it.rows }.distinctBy { it.key }
            val states = sources.filterNot { it.id in revoked }.map { source ->
                val answer = answers[source.id]
                OnlineSourceStatus(source.id, source.label, source.id in requested,
                    answer?.rows?.mapTo(mutableSetOf()) { it.key },
                    answer?.problem?.takeUnless { source.id in running }, source.route, source.id in running,
                    answer?.retryAt, answer?.accessDenied == true)
            }
            val problems = states.mapNotNull { state -> state.problem?.let { state.name + " · " + it } }
            group = OnlineGroup(kind, rows, loading = running.isNotEmpty(),
                error = when {
                    states.isEmpty() -> "来源或线路已变化，请重新搜索"
                    !offline -> problems.joinToString("  ").ifBlank { null }
                    rows.isEmpty() -> "设备离线，联网后可重试"
                    else -> "设备离线，已保留返回的作品"
                },
                sources = states, offline = offline, sourcesChanged = revoked.isNotEmpty())
        }
        // Only the affected sources lose authority. Do not interrupt, re-send
        // or reorder any neighbouring requests. All mutations run on the owner UI scope.
        var offline = false
        launch {
            changes.collect { invalid ->
                val removed = invalid - revoked
                if (removed.isNotEmpty()) {
                    revoked.addAll(removed)
                    for (id in removed) {
                        requested.remove(id)
                        running.remove(id)
                        answers.remove(id)
                        tasks.remove(id)?.cancel()
                    }
                    publish(offline)
                }
            }
        }
        var first = previous == null
        connection.collectLatest { state ->
            offline = state == SearchConnection.OFFLINE
            if (state != SearchConnection.ACTIVE) {
                // A stopped window must release its permits and never restart the
                // search automatically. Results already returned remain selectable.
                if (first) requested.addAll(initial.map { it.id }.filterNot { it in revoked })
                first = false
                for (id in requested) {
                    if (id in running || id !in answers)
                        answers[id] = OnlineAnswer(answers[id]?.rows.orEmpty(),
                            if (offline) "查询已中断" else "查询已暂停")
                }
                running.clear()
                tasks.clear()
                publish(offline = offline)
            } else coroutineScope {
                fun start(source: OnlineProvider) {
                    if (source.id in running || source.id in revoked) return
                    val retry = !requested.add(source.id)
                    val saved = answers[source.id]
                    if ((retry && saved?.problem == null) || saved?.accessDenied == true) return
                    if (saved?.retryAt?.let { it > monotonicTimeMillis() } == true) return
                    running += source.id
                    tasks[source.id] = launch {
                        val refresh = retry || attempt > 0
                        val answer = if (source === initial.firstOrNull()) source.request(query, SOURCE_LIMIT, refresh)
                            else extraRequests.withPermit { source.request(query, SOURCE_LIMIT, refresh) }
                        currentCoroutineContext().ensureActive()
                        if (source.id in revoked) return@launch
                        tasks.remove(source.id)
                        running.remove(source.id)
                        answers[source.id] = if (!answer.accessDenied && answer.problem != null && saved != null && saved.rows.isNotEmpty())
                            answer.copy(rows = (answer.rows + saved.rows.filterNot { it.key in answer.excluded })
                                .distinctBy { it.key }.take(SOURCE_LIMIT))
                        else answer
                        publish()
                    }
                }
                if (first) initial.forEach(::start)
                first = false
                publish()
                choose = { id ->
                    if (isActive) {
                        if (id == null) sources.filter { answers[it.id]?.problem != null }.forEach(::start)
                        else sources.firstOrNull { it.id == id }?.let(::start)
                        publish()
                    }
                }
                try { awaitCancellation() } finally { choose = null }
            }
        }
    }

    suspend fun load(context: PlatformContext, model: MangaViewModel, request: OnlineQuery, lifecycle: Lifecycle) {
        val query = request.query.trim()
        if (query.length !in 1..120) {
            group = OnlineGroup(kind, emptyList(), false, "请输入 1 至 120 个字")
            return
        }
        try {
            val (routing, sources) = withContext(Dispatchers.IO) {
                val store = DownloadRoutingStore.get(context)
                store to onlineProviders(kind, context, model, query)
            }
            if (sources.isEmpty()) {
                group = OnlineGroup(kind, emptyList(), false, when (kind) {
                    TodayKind.MANGA -> "请在漫画区启用公开搜索来源"
                    TodayKind.GAME -> "请在游戏区启用支持该关键词的作品资料来源"
                    else -> "当前没有可用的公开搜索来源"
                })
                return
            }
            val restore = retained ?: if (attempt == 0 && request.returning != null)
                request.returning.firstOrNull { it.kind == kind } ?: OnlineGroup(kind, emptyList(), false)
            else null
            val previous = if (restore != null) withContext(Dispatchers.IO) {
                val old = restore
                // Check current visibility, including hidden games and manga profiles, before the first paint.
                old.copy(rows = old.rows.filter { row -> row.kind == kind && row.canVisit(model, context) })
            } else null
            val availability: Flow<Unit> = when (kind) {
                TodayKind.MANGA -> model.bodySources.entries.map { Unit }
                TodayKind.GAME -> combine(snapshotFlow { model.galLibrary.value.items },
                    context.observeHiddenGameSources()) { _, _ -> Unit }
                else -> flowOf(Unit)
            }
            // Changing settings may revoke a source mid-request. Drop the old
            // results and require another tap before sending a term elsewhere.
            val connection = combine(ExperiencePolicyStore.get(context).usage
                .map { it.resources.networkAvailable == false }.distinctUntilChanged(),
                lifecycle.currentStateFlow) { offline, state ->
                when {
                    !state.isAtLeast(Lifecycle.State.STARTED) -> SearchConnection.BACKGROUND
                    offline -> SearchConnection.OFFLINE
                    else -> SearchConnection.ACTIVE
                }
            }.distinctUntilChanged()
            val changes = combine(routing.state, availability) { _, _ ->
                sources.filterNot { it.current() }.mapTo(mutableSetOf()) { it.id }.toSet()
            }.distinctUntilChanged().flowOn(Dispatchers.IO)
            fetch(sources, connection, previous, query, changes)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            group = OnlineGroup(kind, emptyList(), false, "暂时无法读取来源设置，请重试")
        }
    }
}

/** The caller owns the explicit submission. Leaving the panel or replacing the
 * request cancels all active providers and discards the in-memory retry state. */
@Composable
internal fun rememberOnlineCatalog(model: MangaViewModel, request: OnlineQuery): OnlineCatalog {
    val context = LocalMangaContext.current
    return key(model, context, request) {
        val sections = remember {
            TodayKind.entries.filter { it in request.kinds }.map { OnlineSection(it) }
        }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        sections.forEach { section ->
            LaunchedEffect(section, section.attempt, lifecycle) { section.load(context, model, request, lifecycle) }
        }
        val groups = sections.map { it.group }
        OnlineCatalog(groups, refreshSources = { kind ->
            val index = sections.indexOfFirst { it.kind == kind }
            if (index >= 0 && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                sections[index].refreshSources(groups[index])
        }) { kind, id ->
            val index = sections.indexOfFirst { it.kind == kind }
            if (index >= 0 && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) sections[index].request(groups[index], id)
        }
    }
}

@Composable
internal fun OnlineCover(work: OnlineWork, model: MangaViewModel, modifier: Modifier) {
    val poster = modifier.clearAndSetSemantics { }
    key(work.key) {
        when (work) {
            is OnlineWork.Comic -> if (model.repository.sourceRequestAllowed(work.manga.sourceId, adult = false)) {
                MangaCover(work.manga, model.repository, poster)
            }
            is OnlineWork.Show -> AnimePoster(work.subject, poster)
            is OnlineWork.Book -> NovelCover(work.book, poster, MediaJacketScale, miniature = true)
            is OnlineWork.Game -> if (model.galLibrary.isInitialized()) {
                val items = model.galLibrary.value.items
                if (remember(work.game, items) { work.game.onlineVisible(items, emptySet()) }) {
                    GalOnlineThumb(work.game, poster)
                }
            }
        }
    }
}
