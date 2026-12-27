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
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.novel.NovelCover
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val GROUP_LIMIT = 12
private val onlineRequests = Semaphore(5)

private data class OnlineAnswer(val rows: List<OnlineWork> = emptyList(), val problem: String? = null)

private suspend fun OnlineProvider.request(limit: Int): OnlineAnswer {
    if (route == null) return OnlineAnswer(problem = "请检查来源线路设置")
    return try {
        onlineRequests.withPermit {
            withTimeoutOrNull(18_000L) {
                withContext(Dispatchers.IO) {
                    check(current())
                    val rows = read().asSequence().filter { it.title.isNotBlank() }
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
    private val successful = mutableMapOf<Pair<String, DownloadRouteSnapshot>, OnlineAnswer>()

    fun retry(shown: OnlineGroup) {
        if (shown !== group || shown.loading || shown.error == null) return
        group = shown.copy(loading = true, error = null)
        attempt++
    }

    private suspend fun fetch(sources: List<OnlineProvider>) = coroutineScope {
        val answers = linkedMapOf<String, OnlineAnswer>()
        val names = sources.map { it.label }
        val limit = GROUP_LIMIT / sources.size
        for (source in sources) {
            val route = source.route ?: continue
            successful[source.id to route]?.let { answers[source.id] = it }
        }
        fun publish() {
            // Keep visible rows in place as slower catalogues finish. Reserve
            // space for each rather than replacing the first result page.
            val rows = answers.values.flatMap { it.rows.take(limit) }.distinctBy { it.key }
            val problems = sources.mapNotNull { source ->
                answers[source.id]?.problem?.let { source.label + " · " + it }
            }
            group = OnlineGroup(kind, rows, loading = answers.size < sources.size,
                error = problems.joinToString("  ").ifBlank { null }, sources = names)
        }
        publish()
        for (source in sources) {
            if (source.id in answers) continue
            launch {
                val answer = source.request(limit)
                currentCoroutineContext().ensureActive()
                val route = source.route
                if (answer.problem == null && route != null) {
                    successful[source.id to route] = answer
                }
                answers[source.id] = answer
                publish()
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
                store to onlineProviders(kind, context, model, query, retry = attempt > 0)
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
            var revoked = false
            var interrupted = false
            combine(routing.state, availability, connection) { _, _, offline ->
                sources.all { it.current() } to offline
            }.distinctUntilChanged().flowOn(Dispatchers.IO).collectLatest { (valid, offline) ->
                // collectLatest cancels pending transfers first. Keep successful visible rows,
                // but never send a previous term again just because connectivity came back.
                if (!valid) revoked = true
                when {
                    revoked -> {
                        successful.clear()
                        group = OnlineGroup(kind, emptyList(), false, "来源或线路已变化，请重新搜索")
                    }
                    offline && (group.loading || interrupted) -> {
                        interrupted = true
                        group = group.copy(loading = false, error = "网络已断开，可先查看本机内容")
                    }
                    interrupted -> group = group.copy(error = "联网后点重试可补齐结果")
                    !started -> {
                        started = true
                        fetch(sources)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            successful.clear()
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
        OnlineCatalog(groups) { kind ->
            val index = sections.indexOfFirst { it.kind == kind }
            if (index >= 0) sections[index].retry(groups[index])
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
