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
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.mangaflow.MangaViewModel
import dev.mangaflow.anime.ui.AnimePoster
import dev.mangaflow.data.searchFailureMessage
import dev.mangaflow.galgame.GalOnlineThumb
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.novel.NovelCover
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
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

private const val GROUP_LIMIT = 12
private const val FIRST_SOURCES = 2
private val onlineRequests = Semaphore(5)

private data class OnlineAnswer(val rows: List<OnlineWork> = emptyList(), val problem: String? = null)

private suspend fun OnlineProvider.request(limit: Int, retry: Boolean): OnlineAnswer {
    if (route == null) return OnlineAnswer(problem = "请检查来源线路设置")
    return try {
        onlineRequests.withPermit {
            withTimeoutOrNull(18_000L) {
                withContext(Dispatchers.IO) {
                    check(current())
                    val rows = read(retry).asSequence().filter { it.title.isNotBlank() }
                        .distinctBy { it.key }.take(limit).toList()
                    check(current())
                    OnlineAnswer(rows)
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
        OnlineAnswer(problem = searchFailureMessage(failure))
    }
}

private class OnlineSection(val kind: TodayKind) {
    var group by mutableStateOf(OnlineGroup(kind, emptyList(), loading = true))
        private set
    var attempt by mutableIntStateOf(0)
        private set
    private var choose: ((String?) -> Unit)? = null

    fun request(shown: OnlineGroup, id: String?) {
        if (shown !== group || shown.offline) return
        val active = choose
        if (active != null) return active(id)
        if (id != null || shown.loading || shown.error == null) return
        group = shown.copy(loading = true, error = null)
        attempt++
    }

    private suspend fun fetch(sources: List<OnlineProvider>, connection: Flow<Boolean>) {
        val requested = mutableSetOf<String>()
        val answers = linkedMapOf<String, OnlineAnswer>()
        val limit = GROUP_LIMIT / minOf(FIRST_SOURCES, sources.size)
        fun publish() {
            // Keep visible rows in place as slower catalogues finish. Reserve
            // space for each rather than replacing the first result page.
            val rows = answers.values.flatMap { it.rows.take(limit) }.distinctBy { it.key }
            val states = sources.map { source ->
                val answer = answers[source.id]
                OnlineSourceStatus(source.id, source.label, source.id in requested,
                    answer?.rows?.mapTo(mutableSetOf()) { it.key }, answer?.problem)
            }
            val problems = states.mapNotNull { state -> state.problem?.let { state.name + " · " + it } }
            group = OnlineGroup(kind, rows, loading = answers.size < requested.size,
                error = problems.joinToString("  ").ifBlank { null }, sources = states)
        }
        var first = true
        connection.collectLatest { offline ->
            // Cancelling only this online interval leaves complete rows and the explicit
            // list of requested sources intact. Reconnection must not resubmit a term.
            if (offline) {
                if (first) requested.addAll(sources.take(FIRST_SOURCES).map { it.id })
                first = false
                for (id in requested) if (id !in answers) answers[id] = OnlineAnswer(problem = "联网后可重试")
                publish()
                group = group.copy(error = "网络已断开，已保留返回的结果", offline = true)
            } else coroutineScope {
                fun start(source: OnlineProvider) {
                    val retry = !requested.add(source.id)
                    if (retry && answers[source.id]?.problem == null) return
                    answers.remove(source.id)
                    launch {
                        val answer = source.request(limit, retry || attempt > 0)
                        currentCoroutineContext().ensureActive()
                        answers[source.id] = answer
                        publish()
                    }
                }
                if (first) sources.take(FIRST_SOURCES).forEach(::start)
                first = false
                publish()
                choose = { id ->
                    if (isActive) {
                        if (id == null) sources.filter { answers[it.id]?.problem != null }.forEach(::start)
                        else sources.firstOrNull { it.id == id }?.let(::start)
                        publish()
                    }
                }
                try {
                    awaitCancellation()
                } finally {
                    choose = null
                }
            }
        }
    }

    suspend fun load(context: PlatformContext, model: MangaViewModel, query: String) {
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
            val availability: Flow<Unit> = when (kind) {
                TodayKind.MANGA -> model.bodySources.entries.map { Unit }
                TodayKind.GAME -> combine(snapshotFlow { model.galLibrary.value.items },
                    context.observeHiddenGameSources()) { _, _ -> Unit }
                else -> flowOf(Unit)
            }
            // Changing settings may revoke a source mid-request. Drop the old
            // results and require another tap before sending a term elsewhere.
            val connection = ExperiencePolicyStore.get(context).usage
                .map { it.resources.networkAvailable == false }.distinctUntilChanged()
            var started = false
            combine(routing.state, availability) { _, _ -> sources.all { it.current() } }
                .distinctUntilChanged().flowOn(Dispatchers.IO).collectLatest { valid ->
                    val first = !started
                    started = true
                    if (first && valid) fetch(sources, connection)
                    else group = OnlineGroup(kind, emptyList(), false, "来源或线路已变化，请重新搜索")
                }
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
        sections.forEach { section ->
            LaunchedEffect(section, section.attempt) { section.load(context, model, request.query.trim()) }
        }
        val groups = sections.map { it.group }
        OnlineCatalog(groups) { kind, id ->
            val index = sections.indexOfFirst { it.kind == kind }
            if (index >= 0) sections[index].request(groups[index], id)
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
