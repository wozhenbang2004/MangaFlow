package dev.mangaflow.anime

import dev.mangaflow.anime.sources.AnimeMetadataPage
import dev.mangaflow.anime.sources.AnimeMetadataRepository
import dev.mangaflow.anime.sources.AnimeProvider
import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.anime.sources.AnimeSourceReadCache
import dev.mangaflow.anime.sources.AnimeSourceRepository
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.AnimeVerificationRequired
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.anime.sources.DOUBAN_PROVIDER
import dev.mangaflow.anime.sources.DoubanAnimeRepository
import dev.mangaflow.anime.sources.ExpiredAnimeSearchPage
import dev.mangaflow.anime.sources.requiresAccessCheck
import dev.mangaflow.anime.sources.stopsAutomaticDiscovery
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.bodySourceSearchTerms
import dev.mangaflow.data.searchFailureMessage
import dev.mangaflow.data.titleFragments
import dev.mangaflow.experience.ExperienceRuntimePreferences
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.networkFailureKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Presentation grouping only: never grants a canonical binding or an episode mapping. */
data class AnimeSearchGroup(
    val key: String,
    val subject: AnimeSubject? = null,
    val sources: List<AnimeSourceTitle> = emptyList(),
)

/** A single in-memory return point for a temporarily unmounted search. Native URLs never enter saved state. */
internal class AnimeSearchReturn(
    val visit: Pair<Long, Long>, val reference: AnimeSourceTitle?, val referenceDraft: String,
    val query: String, val group: AnimeSearchGroup?, val keyboard: Boolean, val rowOffset: Int?,
)

internal data class AnimeSearchIndex(
    val items: List<AnimeSubject> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val failedPage: Int? = null,
    /** Stable completed prefix; a retried partial page replaces its own rows in remote order. */
    val completedItems: List<AnimeSubject> = emptyList(),
    /** Confirmed rows from a page still being checked cannot establish a unique alias for source searches. */
    val previewItems: List<AnimeSubject>? = null,
    val searchTerms: List<String> = emptyList(),
    val restartRequired: Boolean = false,
    val fromCache: Boolean = false,
) {
    val displayedItems: List<AnimeSubject> get() = previewItems ?: items
    val canLoadMore: Boolean get() = hasMore && !loading && error == null
}

internal val AnimeSourceResult.canLoadMoreSearch: Boolean
    get() = hasMore && !loading && !loadingMore && error == null

internal data class AnimeUnifiedSearchState(
    val query: String = "",
    val indexOnly: Boolean = true,
    val catalogProvider: AnimeDiscoveryProvider = AnimeDiscoveryProvider.DOUBAN,
    val index: AnimeSearchIndex = AnimeSearchIndex(),
    val sources: List<AnimeSourceResult> = emptyList(),
    val groups: List<AnimeSearchGroup> = emptyList(),
    val grouping: Boolean = false,
)

/**
 * The player's browse rail can read the main catalogue, not run playback-source searches
 * or adopt a result as the current detail. Its scope and query are separate from main search.
 */
internal class AnimePlaybackCatalogueSearch(
    private val engine: AnimeUnifiedSearch,
    private val routing: DownloadRoutingStore,
) {
    val state = engine.state

    fun submit(query: String) {
        val keyword = query.trim()
        if (keyword.isNotEmpty()) engine.search(keyword, indexOnly = true)
    }

    fun retry() {
        engine.reconcile()
        if (state.value.index.error != null) engine.retryIndex()
    }

    fun loadMore() {
        engine.reconcile()
        engine.loadMore()
    }

    suspend fun observeRoutes() {
        routing.state.collect { engine.reconcile() }
    }
}

/** Application-main-scope owner. A query has one independent cursor and request per provider. */
internal class AnimeUnifiedSearch(
    private val scope: CoroutineScope,
    private val metadata: AnimeMetadataRepository,
    private val repository: AnimeSourceRepository,
    private val douban: DoubanAnimeRepository,
    private val sourceOrder: (String) -> Double,
    private var observed: Boolean = true,
    private val runtimePreferences: () -> ExperienceRuntimePreferences = { ExperienceRuntimePreferences() },
) {
    private data class Route(val snapshot: DownloadRouteSnapshot?, val error: String? = null) {
        fun requireAvailable() = snapshot ?: throw DownloadRouteException(error ?: "网络线路不可用。")
    }
    private data class Source(val revision: String, val route: Route, val generation: Long, val restoreEpoch: Long)
    private val mutableState = MutableStateFlow(AnimeUnifiedSearchState())
    val state = mutableState.asStateFlow()
    private val sourceJobs = mutableMapOf<String, Job>()
    private val sourceTerms = mutableMapOf<String, String>()
    private data class AliasRetry(val terms: List<String>, val originalError: String?)
    private val aliasRetries = mutableMapOf<String, AliasRetry>()
    private val firstPageAttempts = mutableMapOf<String, Set<String>>()
    private val overlappingPages = mutableSetOf<String>()
    private var sourceKeys = emptyMap<String, Source>()
    private var indexRoute: Route? = null
    private var indexGeneration: Long? = null
    private var indexJob: Job? = null
    private var groupingJob: Job? = null
    private var groupingRevision = 0L
    private var groupingReplacement = 0L
    private var firstPageIndexSubject: AnimeSubject? = null
    private var generation = 0L
    // Route and revision invalidations still retire stale results while a search is
    // hidden. Only the visible query may start their replacements or late aliases.
    private var pendingIndex: Boolean? = null
    private val pendingSources = linkedSetOf<String>()
    private var pendingAliases = false

    internal fun setObserved(value: Boolean) {
        if (observed == value) return
        observed = value
        if (!value || mutableState.value.query.isBlank()) return
        reconcile()
        startPendingReads()
        if (pendingAliases) retryAvailableAliases()
        // Hidden result arrivals only update their independent rows and cursors.
        // Materialize one current grouping when the original query is shown again.
        val latest = mutableState.value
        if (latest.grouping && groupingJob?.isActive != true)
            publish(latest, regroup = true, replacesItems = true)
    }

    private fun startPendingReads() {
        if (pendingIndex == null && pendingSources.isEmpty()) return
        val refresh = pendingIndex
        val ids = pendingSources.toList()
        pendingIndex = null
        pendingSources.clear()
        if (refresh != null) requestIndex(forceRefresh = refresh)
        if (ids.isNotEmpty()) {
            val available = repository.providers.associateBy { it.id }
            ids.forEach { id -> available[id]?.let { requestSource(it) } }
        }
    }

    fun search(query: String, indexOnly: Boolean, provider: AnimeDiscoveryProvider = AnimeDiscoveryProvider.DOUBAN,
        resubmit: Boolean = true) {
        require(provider == AnimeDiscoveryProvider.DOUBAN || provider == AnimeDiscoveryProvider.BANGUMI)
        val current = mutableState.value
        if (query != current.query || provider != current.catalogProvider) {
            generation++
            indexJob?.cancel()
            groupingReplacement = ++groupingRevision
            groupingJob?.cancel()
            sourceJobs.values.forEach { it.cancel() }
            sourceJobs.clear()
            pendingIndex = null
            pendingSources.clear()
            pendingAliases = false
            sourceTerms.clear()
            firstPageAttempts.clear()
            aliasRetries.clear()
            overlappingPages.clear()
            sourceKeys = emptyMap()
            indexRoute = null
            mutableState.value = AnimeUnifiedSearchState(query = query, indexOnly = indexOnly, catalogProvider = provider)
        } else if (indexOnly != current.indexOnly) publish(current.copy(indexOnly = indexOnly), regroup = true, replacesItems = true)
        reconcile()
        // A deliberate submit can precede composition. Restored references wait for
        // their own visible panel, including when a detail closes in the background.
        if (resubmit) startPendingReads()
        // Only a deliberate repeat retries failed or empty reads. Restoring a
        // selection preserves completed pages and never advances another provider.
        if (resubmit && query == current.query && provider == current.catalogProvider && indexOnly == current.indexOnly) {
            if (current.index === mutableState.value.index &&
                (current.index.error != null || current.index.displayedItems.isEmpty())) retryIndex()
            if (!indexOnly) current.sources.filter { it.error != null || it.items.isEmpty() }
                .forEach { lane ->
                    if (mutableState.value.sources.any { it === lane }) retrySource(lane.providerId)
                }
        }
    }

    fun reconcile() {
        val search = mutableState.value
        if (search.query.isBlank()) return
        val route = routeFor(indexId(search.catalogProvider))
        val refreshIndex = indexRoute != route || indexGeneration != metadata.cacheGeneration
        val changedIndexRoute = indexRoute != null && refreshIndex
        if (refreshIndex) {
            indexJob?.cancel()
            indexRoute = route
            indexGeneration = metadata.cacheGeneration
            firstPageIndexSubject = null
        }
        val available = if (search.indexOnly) emptyList() else repository.providers.sortedBy { sourceOrder(it.id) }
        val providers = available.mapNotNull { provider ->
            sourceKey(provider)?.let { provider to it }
        }
        val nextKeys = providers.associate { (provider, key) -> provider.id to key }
        val refreshed = nextKeys.filter { (id, key) -> sourceKeys[id] != key }.keys
        val removed = sourceKeys.keys - nextKeys.keys
        if (!refreshIndex && refreshed.isEmpty() && removed.isEmpty()) return
        (refreshed + removed).forEach {
            sourceJobs.remove(it)?.cancel()
            sourceTerms.remove(it)
            firstPageAttempts.remove(it)
            aliasRetries.remove(it)
        }
        overlappingPages.removeAll(refreshed + removed)
        sourceKeys = nextKeys
        val current = mutableState.value
        val retained = current.sources.associateBy { it.providerId }
        publish(current.copy(index = if (refreshIndex) AnimeSearchIndex() else current.index,
            sources = providers.map { (provider, _) ->
                retained[provider.id]?.takeIf { provider.id !in refreshed }
                    ?: AnimeSourceResult(provider.id, provider.name)
            }), regroup = true, replacesItems = true)
        if (refreshIndex) pendingIndex = changedIndexRoute
        pendingSources.removeAll(removed)
        pendingSources.addAll(refreshed)
        if (observed) startPendingReads()
    }

    fun loadMore(shown: AnimeUnifiedSearchState = mutableState.value) {
        val state = mutableState.value
        if (!observed || state.query != shown.query || state.indexOnly != shown.indexOnly ||
            state.catalogProvider != shown.catalogProvider) return
        val ready = shown.sources.filter { it.canLoadMoreSearch }.associateBy { it.providerId }
        if (state.index === shown.index && state.index.canLoadMore) requestIndex()
        if (state.indexOnly) return
        // Another result may have completed during a wheel gesture. Advance only
        // cursors represented by the exact rows that triggered this request.
        val pages = state.sources.filter { ready[it.providerId] === it }.mapTo(mutableSetOf()) { it.providerId }
        if (pages.isNotEmpty()) repository.providers.filter { it.id in pages }.forEach(::requestSource)
    }

    fun retryIndex() {
        val index = mutableState.value.index
        if (index.error == null && index.displayedItems.isNotEmpty()) return
        requestIndex(forceRefresh = true)
    }

    fun retrySource(sourceId: String) {
        val lane = mutableState.value.sources.firstOrNull { it.providerId == sourceId } ?: return
        if (lane.error == null && lane.items.isNotEmpty()) return
        val provider = repository.provider(sourceId) ?: return reconcile()
        requestSource(provider, aliasRetries[sourceId]?.terms.orEmpty(), forceRefresh = true)
    }

    fun retryFailed(snapshot: AnimeUnifiedSearchState = mutableState.value) {
        // A queued click may cross a routing change, a new query, or another retry.
        if (snapshot.index.error != null && snapshot.index === mutableState.value.index) retryIndex()
        val failed = snapshot.sources.filter { it.error != null }.associateBy { it.providerId }
        mutableState.value.sources.filter { it === failed[it.providerId] }.forEach { retrySource(it.providerId) }
    }

    private fun requestIndex(forceRefresh: Boolean = false) {
        val state = mutableState.value
        val route = indexRoute ?: return
        if (state.query.isBlank() || state.index.loading) return
        val cacheGeneration = metadata.cacheGeneration
        if (indexGeneration != cacheGeneration || route != routeFor(indexId(state.catalogProvider)))
            return reconcile()
        val owner = generation
        val previous = state.index
        val page = when {
            forceRefresh && previous.restartRequired -> 1
            forceRefresh && previous.failedPage != null -> previous.failedPage
            forceRefresh && previous.displayedItems.isEmpty() -> 1
            else -> nextPage(previous.page) ?: return
        }
        val prefix = if (page == 1) emptyList() else previous.completedItems
        publish(state.copy(index = previous.copy(loading = true, error = null, failedPage = null)))
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val requestOwner = coroutineContext[Job]
            fun current(): Boolean {
                if (indexJob !== requestOwner || owner != generation || route != indexRoute) return false
                if (cacheGeneration == metadata.cacheGeneration && route == routeFor(indexId(state.catalogProvider))) return true
                reconcile()
                return false
            }
            val confirmed = mutableMapOf<Int, AnimeSubject>()
            suspend fun showVerified(position: Int, subject: AnimeSubject) = withContext(Dispatchers.Main.immediate) {
                if (!current()) return@withContext
                val live = mutableState.value
                confirmed[position] = subject
                val ordered = confirmed.entries.sortedBy { it.key }.map { it.value }
                val shown = (prefix + ordered + live.index.displayedItems).distinctBy(AnimeSubject::id)
                if (shown == live.index.displayedItems) return@withContext
                publish(live.copy(index = live.index.copy(previewItems = shown)), regroup = true,
                    replacesItems = live.index.displayedItems.any { it.id == subject.id && it != subject })
            }
            // A stale preview may be shown, but never used to infer a unique alias.
            // The repository decodes the record once, including on a fresh cache hit.
            suspend fun showCached(cached: AnimeMetadataPage) = withContext(Dispatchers.Main.immediate) {
                if (!current() || cached.page != page) return@withContext
                val live = mutableState.value
                publish(live.copy(index = live.index.copy(previewItems = cached.items, fromCache = true)), regroup = true)
            }
            val preview: (suspend (AnimeMetadataPage) -> Unit)? =
                if (page == 1 && previous.displayedItems.isEmpty()) ::showCached else null
            try {
                if (!current()) return@launch
                route.requireAvailable()
                val result = readAnimeIndexWithinBudget(state.catalogProvider, runtimePreferences()) {
                    if (state.catalogProvider == AnimeDiscoveryProvider.DOUBAN)
                        douban.searchWithPreview(state.query, page, forceRefresh, preview,
                            onVerified = if (state.indexOnly) null else ::showVerified)
                    else metadata.browse(AnimeBrowseMode.POPULAR, state.query, page, null, "", null,
                        forceRefresh = forceRefresh, onSearchPreview = preview)
                }
                check(result.page == page) { "番剧资料返回了不同页码。" }
                if (!current()) return@launch
                val aliases = if (page == 1 && result.error == null) withContext(Dispatchers.Default) {
                    val subject = exactIndexSubject(state.query, result.items)
                    subject to animeSearchTerms(state.query, subject)
                } else null
                if (!current()) return@launch
                val live = mutableState.value
                val shown = (prefix + result.items).distinctBy(AnimeSubject::id)
                val index = if (result.error != null) {
                    // Keep the old partial page visible until its replacement has actually succeeded.
                    val retained = (shown + live.index.displayedItems).distinctBy(AnimeSubject::id)
                    live.index.copy(loading = false, failedPage = page, previewItems = retained,
                        error = "第 ${page} 页的部分作品尚未核实，已保留可用结果。" +
                            (result.accessNotice ?: "请稍后重试。"))
                } else {
                    if (aliases != null) firstPageIndexSubject = aliases.first
                    AnimeSearchIndex(items = shown, searchTerms = aliases?.second ?: previous.searchTerms,
                        page = page, hasMore = result.hasMore, completedItems = shown,
                        fromCache = result.fromCache || page > 1 && previous.fromCache)
                }
                publish(live.copy(index = index), regroup = index.displayedItems != live.index.displayedItems,
                    replacesItems = live.index.displayedItems.isNotEmpty())
                if (aliases != null) retryAvailableAliases()
            } catch (failure: Exception) {
                // Cancellation of this job belongs to a new query. A still-active owner
                // whose child stopped needs a terminal state instead of an endless spinner.
                if (failure is CancellationException && !isActive) throw failure
                if (current()) {
                    val live = mutableState.value
                    publish(live.copy(index = live.index.copy(loading = false, failedPage = page,
                        restartRequired = previous.restartRequired || failure is ExpiredAnimeSearchPage,
                        error = animeSearchFailure(failure))))
                }
            }
        }
        indexJob = job
        job.start()
    }

    private fun requestSource(provider: AnimeProvider) = requestSource(provider, emptyList())

    private fun retryAvailableAliases() {
        pendingAliases = !observed && firstPageAttempts.isNotEmpty()
        if (!observed || firstPageAttempts.isEmpty()) return
        repository.providers.filter { it.id in firstPageAttempts }.forEach(::retryWithIndexTerms)
    }

    // Publish the source's first page while the index is still loading. A confirmed
    // alternate title can recover an empty first page or a page with only other works.
    private fun retryWithIndexTerms(provider: AnimeProvider) {
        if (provider.id in aliasRetries) return
        val attempted = firstPageAttempts[provider.id] ?: return
        if (!observed) {
            pendingAliases = true
            return
        }
        val previous = mutableState.value.sources.firstOrNull { it.providerId == provider.id } ?: return
        if (previous.error != null || previous.loading || previous.loadingMore) return
        val newTerms = mutableState.value.index.searchTerms.filter { it !in attempted }
        if (newTerms.isEmpty()) return
        if (previous.items.isNotEmpty()) {
            val subject = firstPageIndexSubject ?: return
            if (previous.items.any { autoPlaySubjectCandidate(subject, it) }) return
        }
        requestSource(provider, newTerms)
    }

    private fun requestSource(provider: AnimeProvider, newTerms: List<String>, forceRefresh: Boolean = false) {
        val state = mutableState.value
        val key = sourceKeys[provider.id] ?: return
        val live = state.sources.firstOrNull { it.providerId == provider.id } ?: return
        if (state.query.isBlank() || live.loading || live.loadingMore) return
        if (sourceKey(provider) != key) return reconcile()
        val retry = aliasRetries[provider.id]?.takeIf { forceRefresh && newTerms.isNotEmpty() }
        val previous = if (retry == null) live else live.copy(error = retry.originalError, retryingAlias = false)
        val owner = generation
        val lateRetry = newTerms.isNotEmpty()
        val keepCursor = lateRetry && previous.items.isNotEmpty()
        val page = if (lateRetry || forceRefresh && previous.items.isEmpty()) 1 else nextPage(previous.page) ?: return
        val attempted = if (lateRetry) firstPageAttempts[provider.id].orEmpty().toMutableSet() else mutableSetOf()
        if (retry != null) attempted.removeAll(retry.terms.toSet())
        if (page == 1 && !lateRetry) firstPageAttempts.remove(provider.id)
        val term = sourceTerms[provider.id] ?: state.query
        // Submit all enabled providers together. Identical reads join at the repository,
        // and independent sources never wait on a slower provider's aliases.
        publishSource(previous.copy(loading = page == 1, loadingMore = page > 1, error = null,
            retryingAlias = lateRetry, queued = false))
        // Register the exact job before it can start on the immediate main dispatcher.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val requestOwner = coroutineContext[Job]
            var fromCache = false
            fun current(): Boolean {
                if (sourceJobs[provider.id] !== requestOwner ||
                    owner != generation || sourceKeys[provider.id] != key) return false
                if (repository.provider(provider.id)?.let(::sourceKey) == key) return true
                reconcile()
                return false
            }
            try {
                key.route.requireAvailable()
                suspend fun read(candidate: String, limit: Long): List<AnimeSourceTitle> {
                    if (!current()) throw CancellationException("来源搜索已变化。")
                    attempted += candidate
                    // Each distinct term has its own bounded request after admission.
                    // Waiting on another view of the same source does not exhaust the aliases.
                    return repository.search(provider, candidate, page, forceRefresh, timeoutMillis = limit,
                        onCached = { fromCache = true })
                }
                val terms = if (lateRetry) newTerms else if (page > 1) listOf(term) else {
                    val aliases = mutableState.value.index.searchTerms.takeIf { term == state.query && it.isNotEmpty() }
                    withContext(Dispatchers.Default) {
                        // Use the verified first page once for all providers. Discovery
                        // fragments remain separate from the catalogue's alias set.
                        (aliases.orEmpty().ifEmpty { animeSearchTerms(term, null) } + titleFragments(term).take(3)).distinct()
                    }
                }
                val (matchedTerm, found) = searchAnimeVariants(terms.filterNot { it in attempted }, read = ::read)
                if (!current()) return@launch
                val merged = if (found.isEmpty()) SearchPage(previous.items, added = false, changed = false)
                    else withContext(Dispatchers.Default) {
                        mergeSearchPage(previous.items, found, provider.id, key.revision)
                    }
                if (!current()) return@launch
                if (lateRetry) aliasRetries.remove(provider.id)
                if (lateRetry && found.isEmpty() && (previous.items.isNotEmpty() || previous.error != null)) {
                    publishSource(previous)
                    return@launch
                }
                if (page == 1 && !keepCursor && found.isNotEmpty()) sourceTerms[provider.id] = matchedTerm
                if (merged.added && !keepCursor) overlappingPages.remove(provider.id)
                // A provider may return one overlapping page when new episodes shift its results.
                val hasMore = if (keepCursor) previous.hasMore else provider.supportsSearchPagination &&
                    found.isNotEmpty() && page < Int.MAX_VALUE && (merged.added || overlappingPages.add(provider.id))
                publishSource(previous.copy(items = merged.items, page = if (keepCursor) previous.page else page,
                    hasMore = hasMore, error = if (keepCursor) previous.error else null,
                    fromSearchCache = previous.fromSearchCache || fromCache),
                    regroup = merged.changed, replacesItems = previous.items.isNotEmpty())
            } catch (failure: Exception) {
                if (failure is CancellationException && !isActive) throw failure
                if (current()) {
                    if (lateRetry) aliasRetries[provider.id] = AliasRetry(newTerms, previous.error)
                    publishSource(previous.copy(error = animeSearchFailure(failure), retryingAlias = lateRetry))
                }
            } finally {
                if (isActive && current()) {
                    if (page == 1 && attempted.isNotEmpty()) firstPageAttempts[provider.id] = attempted.toSet()
                    // Metadata can arrive while the user is paging a source. Keep the original cursor.
                    if (!lateRetry || newTerms.any { it in attempted }) retryWithIndexTerms(provider)
                }
            }
        }
        sourceJobs[provider.id] = job
        job.start()
    }

    private fun exactIndexSubject(term: String, index: List<AnimeSubject>): AnimeSubject? {
        val key = animeWorkTitleKey(term)
        if (key.isBlank()) return null
        return index.singleOrNull { subject -> animeCatalogueNames(subject).any { animeWorkTitleKey(it) == key } }
    }

    private fun publishSource(row: AnimeSourceResult, regroup: Boolean = false, replacesItems: Boolean = false) {
        val state = mutableState.value
        publish(state.copy(sources = state.sources.map { if (it.providerId == row.providerId) row else it }), regroup, replacesItems)
    }

    private fun publish(state: AnimeUnifiedSearchState, regroup: Boolean = false, replacesItems: Boolean = false) {
        if (!regroup) {
            mutableState.value = state
            return
        }
        groupingRevision++
        if (replacesItems) groupingReplacement = groupingRevision
        val subjects = state.index.displayedItems
        if (state.indexOnly || subjects.size <= 1 && state.groups.isEmpty() && state.sources.all { it.items.isEmpty() }) {
            groupingJob?.cancel()
            mutableState.value = state.copy(groups = subjects.map { AnimeSearchGroup("subject:${it.id}", it) }, grouping = false)
            return
        }
        mutableState.value = state.copy(grouping = true)
        if (!observed || groupingJob?.isActive == true) return
        // Source and catalogue responses may arrive during a full title match. Keep one worker and
        // pick up the newest snapshot without starting overlapping CPU work for every verified row.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            while (observed) {
                val revision = groupingRevision
                val input = mutableState.value
                val groups = withContext(Dispatchers.Default) {
                    groupAnimeSearch(input.index.displayedItems, input.sources, input.groups, input.query)
                }
                // A newer addition can enrich these cards next pass. A replacement may have
                // withdrawn a card or its identity, so never publish a match predating it.
                if (revision >= groupingReplacement) {
                    val complete = revision == groupingRevision
                    if (complete) groupingJob = null
                    mutableState.value = mutableState.value.copy(groups = groups, grouping = !complete)
                    if (complete) return@launch
                }
            }
        }
        groupingJob = job
        job.start()
    }

    private fun sourceKey(provider: AnimeProvider): Source? = runCatching {
        Source(provider.revision, routeFor(provider.id), metadata.cacheGeneration, repository.restoreEpoch)
    }.getOrNull()

    private fun indexId(provider: AnimeDiscoveryProvider): String = when (provider) {
        AnimeDiscoveryProvider.DOUBAN -> DOUBAN_PROVIDER
        AnimeDiscoveryProvider.BANGUMI -> BANGUMI_PROVIDER
        AnimeDiscoveryProvider.ANILIST -> error("此资料源不支持主目录搜索。")
    }

    private fun routeFor(sourceId: String): Route = try {
        Route(DownloadRoutingStore.activeSourceSnapshot(sourceId, DownloadCategory.ANIME))
    } catch (failure: IllegalStateException) {
        Route(null, failure.message)
    }

    private fun nextPage(page: Int): Int? = page.takeIf { it < Int.MAX_VALUE }?.plus(1)

}

/** The outer directory budget must not silently truncate the existing configured Douban verification. */
internal fun animeIndexSearchBudgetMillis(provider: AnimeDiscoveryProvider, runtime: ExperienceRuntimePreferences): Long =
    when (provider) {
        AnimeDiscoveryProvider.DOUBAN -> maxOf(24L, runtime.doubanSearchBudgetSeconds.toLong() + 6L) * 1_000L
        else -> runtime.animeIndexSearchBudgetSeconds.toLong() * 1_000L
    }

internal suspend fun <T : Any> readAnimeIndexWithinBudget(
    provider: AnimeDiscoveryProvider, runtime: ExperienceRuntimePreferences, load: suspend () -> T,
): T = withTimeoutOrNull(animeIndexSearchBudgetMillis(provider, runtime)) { load() }
    ?: error("番剧资料搜索超时，请重试。")

internal fun animeSearchFailure(failure: Exception): String {
    if (failure is ExpiredAnimeSearchPage) return "分页已过期。重新查找会从第一页更新这份目录。"
    if (failure is TimeoutCancellationException) return searchFailureMessage(failure)
    if (failure is CancellationException) return "查询中断，已保留当前结果。"
    val response = (failure as? AnimeSourceException)?.takeIf { it.httpStatus != null || it.retryAfterSeconds > 0 }
        ?: (failure.cause as? AnimeSourceException) ?: (failure as? AnimeSourceException)
        ?: return searchFailureMessage(failure)
    if (response is AnimeVerificationRequired) return "请先在原站完成验证或登录。"
    if (response.httpStatus == 401 || response.stage == AnimeSourceStage.AUTH &&
        response.httpStatus == null && response.retryAfterSeconds <= 0L)
        return "来源要求登录或授权已失效，请先在原站确认访问权限。"
    if (response.httpStatus != 429 && !response.requiresAccessCheck && response.retryAfterSeconds in 1L..86_400L)
        return "来源暂时不可用，建议间隔 ${response.retryAfterSeconds} 秒再试。"
    return searchFailureMessage(SourceException(response.message.orEmpty(),
        retryAfterSeconds = response.retryAfterSeconds, httpStatus = response.httpStatus))
}

internal fun animeSearchTerms(query: String, subject: AnimeSubject?): List<String> {
    val names = subject?.let(::animeCatalogueNames).orEmpty()
    val key = animeWorkTitleKey(query)
    val confirmed = names.takeIf { key.isNotBlank() && it.any { name -> animeWorkTitleKey(name) == key } }
        .orEmpty().filterNot { it == query }
    return (listOf(query) + bodySourceSearchTerms(query, confirmed) + confirmed.filter { it.length <= 120 })
        .filter(String::isNotBlank).distinct().take(6)
}

/** Search hits are for browsing. Automatic association still verifies the work and its catalogue separately. */
internal suspend fun searchAnimeVariants(terms: List<String>, target: AnimeSubject? = null,
    read: suspend (String, Long) -> List<AnimeSourceTitle>): Pair<String, List<AnimeSourceTitle>> {
    var failure: Exception? = null
    var firstResult: Pair<String, List<AnimeSourceTitle>>? = null
    for ((index, term) in terms.withIndex()) {
        val found = try {
            read(term, if (index == 0) 15_000L else 9_000L)
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            val refused = when (error) {
                is AnimeSourceException -> error.stopsAutomaticDiscovery
                is SourceException -> error.httpStatus in setOf(209, 210, 401, 403, 429, 503) || error.retryAfterSeconds > 0
                else -> false
            }
            if (refused) throw error
            // A failed route or transport timeout affects every spelling of this work.
            if (error is DownloadRouteException || error is AnimeSourceReadCache.ReadTimeout ||
                networkFailureKind(error) != null) {
                firstResult?.let { return it }
                throw error
            }
            failure = error
            continue
        }
        if (found.isEmpty()) continue
        if (target == null || found.any { autoPlaySubjectCandidate(target, it) }) return term to found
        if (firstResult == null) firstResult = term to found
    }
    firstResult?.let { return it }
    failure?.let { throw it }
    return terms.firstOrNull().orEmpty() to emptyList()
}

private class SearchPage(val items: List<AnimeSourceTitle>, val added: Boolean, val changed: Boolean)

/** Keep native identities and order stable when a later page or alternate title enriches a row.
 * This worker owns no mutable cursor. Only the original request can publish the resulting list. */
private fun mergeSearchPage(previous: List<AnimeSourceTitle>, found: List<AnimeSourceTitle>,
    providerId: String, revision: String): SearchPage {
    val byIdentity = previous.associateByTo(linkedMapOf()) { it.id to it.url }
    var added = false
    for (incoming in found) {
        check(incoming.sourceId == providerId && (incoming.sourceRevision == null || incoming.sourceRevision == revision)) {
            "来源返回的条目身份已变化，请重试。"
        }
        val identity = incoming.id to incoming.url
        val existing = byIdentity[identity]
        if (existing == null) added = true
        byIdentity[identity] = incoming.copy(
            coverUrl = incoming.coverUrl.ifBlank { existing?.coverUrl.orEmpty() },
            year = incoming.year ?: existing?.year,
            episodeCount = incoming.episodeCount ?: existing?.episodeCount,
            externalIds = existing?.externalIds.orEmpty() + incoming.externalIds
                .mapValues { it.value.trim() }.filterValues(String::isNotBlank),
            updateText = incoming.updateText.ifBlank { existing?.updateText.orEmpty() },
            ratingText = incoming.ratingText.ifBlank { existing?.ratingText.orEmpty() },
            sourceRevision = revision,
        )
    }
    val items = byIdentity.values.toList()
    val changed = added || previous != items
    return SearchPage(if (changed) items else previous, added, changed)
}

internal fun groupAnimeSearch(
    subjects: List<AnimeSubject>, results: List<AnimeSourceResult>,
    previous: List<AnimeSearchGroup> = emptyList(), query: String = "",
): List<AnimeSearchGroup> = groupAnimeWorks(subjects, results.flatMap { it.items }, previous,
    keepPreviousOrder = true, query = query)

internal fun groupAnimeTitles(
    titles: List<AnimeSourceTitle>, previous: List<AnimeSearchGroup> = emptyList(),
): List<AnimeSearchGroup> = groupAnimeWorks(emptyList(), titles, previous, keepPreviousOrder = false)

private fun groupAnimeWorks(
    subjects: List<AnimeSubject>, titles: List<AnimeSourceTitle>, previous: List<AnimeSearchGroup>,
    keepPreviousOrder: Boolean, query: String = "",
): List<AnimeSearchGroup> {
    fun AnimeSourceTitle.identity() = Triple(sourceId, id, url)
    val names = mutableMapOf<String, String>()
    fun normalized(title: String) = names.getOrPut(title) { animeWorkTitleKey(title) }
    val displayNames = mutableMapOf<String, Set<String>>()
    fun displayKeys(title: String) = displayNames.getOrPut(title) { animeWorkDisplayKeys(title) }
    val nativeNames = mutableMapOf<String, String>()
    // Only strip a trailing codec/resolution from a native label. Keep original
    // names and URLs intact on the selectable version and on playback requests.
    fun nativeName(title: AnimeSourceTitle) = nativeNames.getOrPut(title.title) { sourceWorkName(title.title) }
    val titleComparison = AnimeTitleComparison()
    val authoritative = mutableMapOf<Map<String, String>, Set<Pair<String, String>>>()
    fun identifiers(ids: Map<String, String>): Set<Pair<String, String>> =
        if (ids.isEmpty()) emptySet() else authoritative.getOrPut(ids) { animeAuthoritativeIds(ids) }
    val oldSourceOrder = mutableMapOf<Triple<String, String, String>, Int>()
    val oldBySource = mutableMapOf<Triple<String, String, String>, String>()
    val oldBySubject = mutableMapOf<String, String>()
    val order = mutableMapOf<String, Int>()
    var position = 0
    previous.forEachIndexed { index, group ->
        order[group.key] = index
        group.subject?.let { oldBySubject[it.id] = group.key }
        for (source in group.sources) {
            val identity = source.identity()
            oldSourceOrder[identity] = position++
            oldBySource[identity] = group.key
        }
    }
    // Establish known identities and their aliases before attaching title-only records.
    // Within that evidence level, an arriving duplicate must not displace an older match.
    val distinctTitles = titles.distinctBy { it.identity() }.sortedWith(
        compareByDescending<AnimeSourceTitle> { identifiers(it.externalIds).isNotEmpty() }
            .thenByDescending { it.year != null }
            .thenBy { oldSourceOrder[it.identity()] ?: Int.MAX_VALUE },
    )
    val groups = subjects.distinctBy { it.id }.map { AnimeSearchGroup("subject:${it.id}", it) }.toMutableList()
    val mergedGroups = mutableSetOf<Int>()
    val groupsByName = mutableMapOf<String, MutableSet<Int>>()
    val groupsById = mutableMapOf<Pair<String, String>, MutableSet<Int>>()
    fun addName(index: Int, name: String) {
        displayKeys(name).forEach { groupsByName.getOrPut(it) { linkedSetOf() }.add(index) }
    }
    fun addIdentities(index: Int, ids: Map<String, String>) {
        identifiers(ids).forEach { identity ->
            groupsById.getOrPut(identity) { linkedSetOf() }.add(index)
        }
    }
    if (distinctTitles.isNotEmpty()) groups.forEachIndexed { index, group ->
        val subject = requireNotNull(group.subject)
        addName(index, subject.title)
        addName(index, subject.originalTitle)
        addIdentities(index, animeSubjectIds(subject))
    }
    fun groupNames(group: AnimeSearchGroup) =
        listOfNotNull(group.subject?.title, group.subject?.originalTitle) + group.sources.map(::nativeName)
    fun groupIds(group: AnimeSearchGroup) =
        (listOfNotNull(group.subject?.let(::animeSubjectIds)) + group.sources.map { it.externalIds })
            .flatMapTo(mutableSetOf(), ::identifiers)
    fun groupYears(group: AnimeSearchGroup) = listOfNotNull(group.subject?.year) + group.sources.mapNotNull { it.year }
    fun canShareCard(title: AnimeSourceTitle, group: AnimeSearchGroup): Boolean {
        val titleIds = identifiers(title.externalIds)
        val identities = groupIds(group)
        if (conflictingAnimeIds(titleIds, identities)) return false
        if (title.year != null && groupYears(group).any { it != title.year }) return false
        val sharedId = titleIds.any { it in identities }
        // An update count is not a season total. A clearly multi-episode native
        // catalogue cannot attach to a film on the strength of its name alone.
        if (!sharedId && group.subject?.format == AnimeDiscoveryFormat.MOVIE && (title.episodeCount ?: 0) > 1)
            return false
        val workNames = groupNames(group)
        val name = nativeName(title)
        if (titleComparison.conflicts(workNames, listOf(name), requireMatchingEdition = !sharedId)) return false
        // Multiple native catalogues from one source remain distinct below this card.
        // Full-title display grouping never creates an episode or playback binding.
        return sharedId || workNames.any { label -> displayKeys(label).any { it in displayKeys(name) } }
    }
    distinctTitles.forEach { title ->
        val identified = identifiers(title.externalIds).flatMap { groupsById[it].orEmpty() }
            .distinct().filterNot(mergedGroups::contains)
        val candidates = identified.ifEmpty { displayKeys(nativeName(title)).flatMap { groupsByName[it].orEmpty() }.distinct() }
            .filter { it !in mergedGroups && canShareCard(title, groups[it]) }
        val canonical = candidates.filter { groups[it].subject != null }
        // An ID bridge can connect previously separate language aliases. Merge the whole
        // component only when every identity, known year and explicit version agrees.
        val bridge = identified.isNotEmpty() && candidates.size > 1 && canonical.size <= 1 &&
            !conflictingAnimeIds(candidates.flatMap { groupIds(groups[it]) }.toSet(), emptySet()) &&
            candidates.flatMap { groupYears(groups[it]) }.distinct().size <= 1 &&
            candidates.all { left -> candidates.all { right ->
                !titleComparison.conflicts(groupNames(groups[left]), groupNames(groups[right]))
            } }
        val index = if (bridge) canonical.singleOrNull() ?: candidates.first()
            else if (canonical.isEmpty()) candidates.singleOrNull() else canonical.singleOrNull()
        if (bridge && index != null) {
            val sources = candidates.flatMap { groups[it].sources }.distinctBy { it.identity() }
            groups[index] = groups[index].copy(sources = sources)
            candidates.filterNot { it == index }.forEach(mergedGroups::add)
            sources.forEach { source -> addName(index, nativeName(source)); addIdentities(index, source.externalIds) }
        }
        val target = index ?: groups.size
        if (index == null)
            groups += AnimeSearchGroup("source:${title.sourceId}:${title.id.length}:${title.id}:${title.url}", sources = listOf(title))
        else groups[index] = groups[index].copy(sources = groups[index].sources + title)
        addName(target, nativeName(title))
        addIdentities(target, title.externalIds)
    }
    // When a later response enriches a visible native card, keep its key and position.
    // If a group splits, only one successor can keep its old key.
    val activeGroups = groups.filterIndexed { index, _ -> index !in mergedGroups }
    val baselineKeys = activeGroups.mapTo(mutableSetOf()) { it.key }
    fun existingCanonicalKey(group: AnimeSearchGroup) = group.subject?.id?.let(oldBySubject::get)
        ?.takeIf { it == group.key || it !in baselineKeys }
    val canonicalKeys = activeGroups.mapNotNull(::existingCanonicalKey).toSet()
    val claimed = mutableSetOf<String>()
    val retained = activeGroups.map { group ->
        val inherited = existingCanonicalKey(group) ?: group.sources.mapNotNull { oldBySource[it.identity()] }
            .filter { it !in canonicalKeys && (it == group.key || it !in baselineKeys) && it !in claimed }
            .minByOrNull { order.getValue(it) }
        val key = inherited?.takeIf(claimed::add) ?: group.key
        val sources = if (oldSourceOrder.isEmpty() || group.sources.size < 2) group.sources
            else group.sources.sortedBy { oldSourceOrder[it.identity()] ?: Int.MAX_VALUE }
        // Stable UI keys never authorize reusing an outdated provider object or its metadata.
        val old = order[key]?.let { previous[it] }
        when {
            old != null && old.subject === group.subject && old.sources.size == sources.size &&
                sources.indices.all { old.sources[it] === sources[it] } -> old
            group.key == key && group.sources === sources -> group
            else -> group.copy(key = key, sources = sources)
        }
    }
    if (!keepPreviousOrder) return retained
    val exactQuery = normalized(query)
    val matchRank = retained.associate { group ->
        val subject = group.subject
        group.key to when {
            exactQuery.isBlank() -> 0
            subject != null && (normalized(subject.title) == exactQuery || normalized(subject.originalTitle) == exactQuery) -> 2
            group.sources.any { normalized(it.title) == exactQuery } -> 2
            subject?.aliases?.any { normalized(it) == exactQuery } == true -> 1
            else -> 0
        }
    }
    return retained.sortedWith(compareByDescending<AnimeSearchGroup> { matchRank.getValue(it.key) }
        .thenBy { order[it.key] ?: Int.MAX_VALUE })
}
