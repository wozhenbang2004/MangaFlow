package dev.mangaflow.ui

import dev.mangaflow.BrowseState
import dev.mangaflow.MangaViewModel
import dev.mangaflow.data.DiscoveryMode
import dev.mangaflow.data.FederatedSearchSource
import dev.mangaflow.data.MangaTag
import dev.mangaflow.data.RankAudience
import dev.mangaflow.data.RankPeriod
import dev.mangaflow.data.SearchTarget
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.SourceStage
import dev.mangaflow.data.sourceFailureSummary
import dev.mangaflow.data.searchFailureMessage
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.data.groupAdultSearch
import dev.mangaflow.data.sources.*
import dev.mangaflow.data.Manga
import dev.mangaflow.data.normalizedBodySourceTitle
import dev.mangaflow.json.JSONArray
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.IO
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** The shared discovery/search view does not own a source or its request lifetime. */
internal interface BrowseUiActions {
    val state: StateFlow<BrowseState>
    fun setActive(active: Boolean)
    fun setQuery(query: String)
    fun submitSearch()
    fun setSearchTarget(target: SearchTarget)
    fun toggleSearchTag(tag: MangaTag)
    fun retrySearchTags()
    fun clearSearch()
    fun suspendBrowseSearch()
    fun resumeBrowseSearch()
    fun selectDiscovery(
        mode: DiscoveryMode, period: RankPeriod? = null,
        audience: RankAudience? = null, clearQuery: Boolean = false,
    )
    fun refresh()
    fun retryBrowse()
    fun retrySearchSource(key: String, shown: List<FederatedSearchSource>)
    fun loadMore()
    fun browseBackground(selection: BrowseState): BrowseState
}

/** Keep the ordinary ViewModel's cache and complete source semantics unchanged. */
internal class StandardBrowseActions(private val model: MangaViewModel) : BrowseUiActions {
    override val state: StateFlow<BrowseState> = model.browse
    private var active = true

    // The ViewModel owns its jobs. This gates new UI requests; it does not cancel those jobs.
    override fun setActive(active: Boolean) { this.active = active }
    override fun setQuery(query: String) { if (active) model.setQuery(query) }
    override fun submitSearch() { if (active) model.submitSearch() }
    override fun setSearchTarget(target: SearchTarget) { if (active) model.setSearchTarget(target) }
    override fun toggleSearchTag(tag: MangaTag) { if (active) model.toggleSearchTag(tag) }
    override fun retrySearchTags() { if (active) model.retrySearchTags() }
    override fun clearSearch() { if (active) model.clearSearch() }
    override fun suspendBrowseSearch() { if (active) model.suspendBrowseSearch() }
    override fun resumeBrowseSearch() { if (active) model.resumeBrowseSearch() }
    override fun selectDiscovery(
        mode: DiscoveryMode, period: RankPeriod?, audience: RankAudience?, clearQuery: Boolean,
    ) {
        if (active) model.selectDiscovery(mode, period ?: state.value.period,
            audience ?: state.value.audience, clearQuery)
    }
    override fun refresh() { if (active) model.refresh() }
    override fun retryBrowse() { if (active) model.retryBrowse() }
    fun resumeDiscovery(request: Long) { if (active) model.resumeDiscovery(request) }
    override fun retrySearchSource(key: String, shown: List<FederatedSearchSource>) { if (active) model.retrySearchSource(key, shown) }
    override fun loadMore() { if (active) model.loadMore() }
    override fun browseBackground(selection: BrowseState): BrowseState = model.browseBackground(selection)
}

data class ScopedSourceControls(
    val sources: List<BodySourceInfo> = emptyList(), val selectedSource: String = "*",
    val capabilities: SourceCapabilities = SourceCapabilities(), val feeds: List<SourceFeed> = emptyList(),
    val feedId: String = "", val options: List<String> = emptyList(), val searchFilters: List<SourceFilter> = emptyList(),
    val loading: Boolean = false, val error: String? = null,
)

private fun RankPeriod.rankChoiceAliases(): List<String> = when (this) {
    RankPeriod.DAY -> listOf("H24", "t", "day", "d")
    RankPeriod.WEEK -> listOf("D7", "w", "week")
    RankPeriod.MONTH -> listOf("D30", "m", "month")
    RankPeriod.TOTAL -> listOf("a", "all", "total")
}

internal fun SourceFeed.nativeRankPeriods(): List<RankPeriod> {
    val filter = filters.firstOrNull { it.id == "period" && !it.multiple } ?: return emptyList()
    return RankPeriod.entries.filter { period -> filter.choices.any { it.id in period.rankChoiceAliases() } }
}

private fun SourceFeed.discoveryMode(): DiscoveryMode = when (kind) {
    SourceFeedKind.RANKING -> DiscoveryMode.RANKING
    SourceFeedKind.LATEST -> DiscoveryMode.LATEST
    else -> DiscoveryMode.RECOMMENDED
}

private fun List<SourceFeed>.defaultFeed(mode: DiscoveryMode): SourceFeed? = when (mode) {
    DiscoveryMode.RECOMMENDED -> firstOrNull { it.kind == SourceFeedKind.EXPLORE }
    else -> firstOrNull { it.discoveryMode() == mode }
}

/** One shared browse journey; every source retains its own cursor and failure. */
internal class ScopedBrowseController(private val repository: UnifiedMangaRepository, private val scope: CoroutineScope) : BrowseUiActions {
    private val mutableState = MutableStateFlow(emptyState())
    override val state: StateFlow<BrowseState> = mutableState.asStateFlow()
    private val mutableControls = MutableStateFlow(ScopedSourceControls())
    val controls: StateFlow<ScopedSourceControls> = mutableControls.asStateFlow()
    var sourceId: String = ALL
        private set
    private var sources = emptyList<BodySourceInfo>()
    private var unavailableReason: String? = null
    private var active = false
    private var disposed = false
    private var generation = 0L
    private var controlsGeneration = 0L
    private var requestJob: Job? = null
    private var typingDelay: CompletableDeferred<Unit>? = null
    private var controlsJob: Job? = null
    private var controlsOwner: String? = null
    private data class PendingLoad(val force: Boolean, val debounce: Boolean)
    private var pendingLoad: PendingLoad? = null
    private val readyMetadata = mutableSetOf<String>()
    private val feedFilterCache = mutableMapOf<String, List<SourceFilter>>()
    private val snapshots = linkedMapOf<String, BrowseState>()
    private val selections = mutableMapOf<String, BrowseState>()
    private val sourceControls = mutableMapOf<String, ScopedSourceControls>()
    private val optionSelections = mutableMapOf<String, List<String>>()
    private val feedSelections = mutableMapOf<Pair<String, DiscoveryMode>, String>()
    private val suspendedSearches = mutableMapOf<String, BrowseState>()
    private val backgrounds = mutableMapOf<String, BrowseState>()
    // A cancelled generation must settle before another merge uses Default capacity.
    private val resultMergeMutex = Mutex()

    fun savedSelection(): List<String> = state.value.let { listOf(SAVED_SELECTION_V2, sourceId, it.query,
        it.searchTarget.name, it.mode.name, it.period.name, it.audience.name,
        controls.value.feedId, JSONArray(it.selectedTags.map { tag -> listOf(tag.name, tag.path) }).toString()) +
        controls.value.options }

    fun restoreSelection(saved: List<String>) {
        if (disposed || active || sources.isNotEmpty()) return
        // Legacy lists have no tag field: every entry after the feed belongs to its options.
        val versioned = saved.firstOrNull() == SAVED_SELECTION_V2
        val values = if (versioned) saved.drop(1) else saved
        sourceId = values.getOrNull(0).orEmpty().ifBlank { ALL }
        val target = values.getOrNull(2)?.let { runCatching { SearchTarget.valueOf(it) }.getOrNull() }
            ?.takeUnless { it == SearchTarget.TRANSLATION_GROUP } ?: SearchTarget.TITLE
        val tags = if (versioned) restoreTags(values.getOrNull(7)) else emptyList()
        mutableControls.value = ScopedSourceControls(selectedSource = sourceId,
            feedId = values.getOrNull(6).orEmpty(), options = values.drop(if (versioned) 8 else 7))
        val restored = emptyState().copy(query = values.getOrNull(1).orEmpty(),
            searchTarget = target, selectedTags = tags,
            mode = values.getOrNull(3)?.let { runCatching { DiscoveryMode.valueOf(it) }.getOrNull() }
                ?: DiscoveryMode.RECOMMENDED,
            period = values.getOrNull(4)?.let { runCatching { RankPeriod.valueOf(it) }.getOrNull() }
                ?: RankPeriod.WEEK,
            audience = values.getOrNull(5)?.let { runCatching { RankAudience.valueOf(it) }.getOrNull() }
                ?: RankAudience.MALE,
        ).let { it.copy(sourceScope = scopeKey(it.isSearch)) }
        selections[sourceId] = restored
        sourceControls[sourceId] = controls.value
        if (controls.value.feedId.isNotBlank()) feedSelections[sourceId to restored.mode] = controls.value.feedId
        mutableState.value = restored
    }

    fun updateSources(available: List<BodySourceInfo>, unavailableReason: String? = null) {
        if (disposed) return
        val next = available.distinctBy { it.id }
        if (next == sources && unavailableReason == this.unavailableReason) return
        retainCurrent(); cancelRequest(); cancelControls()
        this.unavailableReason = unavailableReason
        val old = sources.associateBy { it.id }
        sources = next
        val invalid = old.keys.filter { id -> next.none { it.id == id && it.revision == old[id]?.revision } }.toSet()
        if (invalid.isNotEmpty()) {
            snapshots.clear(); backgrounds.clear()
            invalid.forEach { id ->
                readyMetadata.removeAll { it.startsWith("$id:") }
                feedFilterCache.keys.filter { it.startsWith("$id:") }.forEach(feedFilterCache::remove)
                if (next.none { it.id == id }) {
                    selections.remove(id); sourceControls.remove(id)
                    feedSelections.keys.filter { it.first == id }.forEach(feedSelections::remove)
                }
            }
        }
        if (sourceId != ALL && next.none { it.id == sourceId }) sourceId = ALL
        mutableControls.value = (sourceControls[sourceId] ?: ScopedSourceControls(selectedSource = sourceId)).copy(sources = sources)
        show(selections[sourceId] ?: emptyState(), retain = false)
    }

    fun selectSource(id: String, keepSearch: Boolean = false) {
        if (disposed || id == sourceId || id != ALL && sources.none { it.id == id }) return
        val previous = state.value
        retainCurrent(); cancelRequest(); cancelControls()
        sourceControls[sourceId] = controls.value
        sourceId = id
        mutableControls.value = (sourceControls[id] ?: ScopedSourceControls(selectedSource = id)).copy(sources = sources)
        val destination = selections[id] ?: emptyState().copy(mode = previous.mode, period = previous.period,
            audience = previous.audience)
        // A source change from search narrows the current request. Native feed/filters
        // and results still belong to the destination source and its revision.
        val request = if (keepSearch) destination.copy(query = previous.query,
            searchTarget = previous.searchTarget, selectedTags = previous.selectedTags) else destination
        if (request.isSearch != destination.isSearch) {
            val current = controls.value
            val filters = if (request.isSearch) current.searchFilters
                else current.feeds.firstOrNull { it.id == current.feedId }?.filters.orEmpty()
            val options = optionSelections[optionKey(id, current.feedId, request.isSearch)].orEmpty()
            mutableControls.value = current.copy(options = normalizeOptions(filters, options))
        }
        show(request, retain = false)
    }

    fun invalidateSource(id: String) {
        snapshots.keys.filter { it.startsWith("scoped:$id:") || it.startsWith("scoped:$ALL:") }.forEach(snapshots::remove)
        backgrounds.remove(id); backgrounds.remove(ALL)
        readyMetadata.removeAll { it.startsWith("$id:") }
        feedFilterCache.keys.filter { it.startsWith("$id:") }.forEach(feedFilterCache::remove)
        if (sourceId == id || sourceId == ALL) {
            cancelRequest(); cancelControls()
            mutableState.value = state.value.copy(updatedAt = 0)
            if (active) show(selection(state.value), force = true, retain = false)
        }
    }

    fun selectFeed(id: String) {
        val current = controls.value
        val feed = current.feeds.firstOrNull { it.id == id } ?: return
        if (id == current.feedId) return
        retainCurrent(); cancelControls()
        mutableControls.value = current.copy(feedId = id, options = normalizeOptions(feed.filters, optionSelections["$sourceId:$id:false"].orEmpty()))
        val mode = feed.discoveryMode()
        feedSelections[sourceId to mode] = id
        show(homeSelection(state.value).copy(mode = mode), retain = false)
    }

    fun selectOption(index: Int, id: String) {
        val current = controls.value
        if (current.loading) return
        val filters = if (state.value.isSearch) current.searchFilters else current.feeds.firstOrNull { it.id == current.feedId }?.filters.orEmpty()
        val filter = filters.getOrNull(index) ?: return
        if (!filter.accepts(id) || filter.normalize(id) == current.options.getOrNull(index)) return
        retainCurrent()
        val values = filters.mapIndexed { i, item -> item.normalize(if (i == index) id else current.options.getOrNull(i)) }
        optionSelections[optionKey(sourceId, current.feedId, state.value.isSearch)] = values
        mutableControls.value = current.copy(options = values)
        show(selection(state.value), retain = false)
    }

    private fun metadataKey(id: String = sourceId): String = id + ":" + sources.firstOrNull { it.id == id }?.revision.orEmpty()
    private fun controlsKey(revision: String, searching: Boolean): String = "$revision:$searching"
    private fun filterKey(id: String, feed: String): String = metadataKey(id) + ":" + feed
    private fun controlsReady(searching: Boolean): Boolean = sourceId == ALL ||
        controlsKey(metadataKey(), searching) in readyMetadata && (searching || controls.value.feedId.isEmpty() ||
            filterKey(sourceId, controls.value.feedId) in feedFilterCache)
    private fun normalizeOptions(filters: List<SourceFilter>, saved: List<String>): List<String> = filters.mapIndexed { index, filter ->
        filter.normalize(saved.getOrNull(index))
    }
    private fun cancelControls() {
        controlsGeneration++; controlsJob?.cancel(); controlsJob = null; controlsOwner = null; pendingLoad = null
        mutableControls.value = controls.value.copy(loading = false)
    }

    /** Resolve only the selected feed. A list request never races its unfinished optionLoader. */
    private fun prepareControls() {
        if (!active || disposed || sourceId == ALL || sources.none { it.id == sourceId }) return
        val searching = state.value.isSearch
        val requestedFeed = controls.value.feedId
        val id = sourceId
        val revision = metadataKey(id)
        val owner = revision + ":" + requestedFeed + ":" + searching
        if (controlsOwner == owner && controlsJob?.isActive == true) return
        controlsGeneration++; controlsJob?.cancel()
        val expected = controlsGeneration
        controlsOwner = owner
        mutableControls.value = controls.value.copy(loading = true, error = null)
        fun current(): Boolean = expected == controlsGeneration && active && !disposed &&
            sourceId == id && metadataKey(id) == revision && controls.value.feedId == requestedFeed && state.value.isSearch == searching
        controlsJob = scope.launch {
            try {
                val old = controls.value
                val browseReady = controlsKey(revision, false) in readyMetadata
                val searchReady = controlsKey(revision, true) in readyMetadata
                val capabilities = if (browseReady || searchReady) old.capabilities else repository.sourceCapabilities(id)
                // Keyword search does not need the site's browsing menus or recommendations.
                val feeds = if (searching || browseReady) old.feeds else if (capabilities.supports(SourceFeature.DISCOVERY) ||
                    capabilities.supports(SourceFeature.CATEGORIES) || capabilities.supports(SourceFeature.RANKING)) repository.sourceFeeds(id) else emptyList()
                val searchFilters = if (!searching || searchReady) old.searchFilters else if (capabilities.supports(SourceFeature.SEARCH))
                    repository.sourceSearchFilters(id) else emptyList()
                if (!current()) return@launch
                val mode = state.value.mode
                val remembered = feedSelections[id to mode] ?: requestedFeed
                val feed = if (searching) null else {
                    feeds.firstOrNull { it.id == remembered && it.discoveryMode() == mode } ?: feeds.defaultFeed(mode)
                }
                val feedId = if (searching) requestedFeed else feed?.id.orEmpty()
                val feedKey = feed?.let { filterKey(id, it.id) }
                val selectedFilters = if (feed == null) emptyList() else
                    feedFilterCache[filterKey(id, feed.id)] ?: if (feed.filters.isNotEmpty()) feed.filters else repository.sourceFeedFilters(id, feed.id)
                if (!current()) return@launch
                // Cache actual resolved choices only after the exact source/feed request survives cancellation.
                if (feedKey != null) feedFilterCache[feedKey] = selectedFilters
                val resolvedFeeds = feeds.map { item ->
                    val known = feedFilterCache[filterKey(id, item.id)]
                    if (known == null) item else item.copy(filters = known)
                }
                val filters = if (searching) searchFilters else selectedFilters
                val saved = optionSelections[optionKey(id, feedId, searching)]
                    ?: old.options.takeIf { old.feedId == feedId }.orEmpty()
                val options = normalizeOptions(filters, saved)
                // Publish metadata and the selected feed atomically; then send its one intended list request.
                retainCurrent()
                mutableControls.value = old.copy(capabilities = capabilities, feeds = resolvedFeeds, searchFilters = searchFilters,
                    feedId = feedId, options = options, loading = false, error = null)
                sourceControls[id] = controls.value
                if (feed != null) feedSelections[id to mode] = feed.id
                optionSelections[optionKey(id, feedId, searching)] = options
                readyMetadata.add(controlsKey(revision, searching))
                val pending = pendingLoad ?: PendingLoad(false, false)
                pendingLoad = null
                show(selection(state.value), force = pending.force, debounce = pending.debounce, retain = false)
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                if (current()) {
                    mutableControls.value = controls.value.copy(loading = false, error = "来源筛选读取失败，可重试")
                    mutableState.value = state.value.copy(loading = false, refreshing = false, loadingMore = false,
                        error = if (state.value.items.isEmpty()) "来源筛选未能读取，请重试。" else state.value.error)
                }
            } finally { if (expected == controlsGeneration) { controlsJob = null; controlsOwner = null } }
        }
    }

    override fun setActive(active: Boolean) {
        if (disposed || this.active == active) return
        this.active = active
        if (!active) { retainCurrent(); cancelRequest(); cancelControls() }
        else show(selection(state.value), retain = false)
    }
    fun dispose() { if (!disposed) { setActive(false); disposed = true; snapshots.clear(); selections.clear(); sourceControls.clear() } }
    override fun setQuery(query: String) {
        if (disposed || query == state.value.query) return
        if (state.value.searchTarget == SearchTarget.TAG) {
            mutableState.value = state.value.copy(query = query)
            return
        }
        val wasSearch = state.value.isSearch
        val isSearch = query.isNotBlank() || state.value.searchTarget != SearchTarget.TITLE ||
            state.value.selectedTags.isNotEmpty()
        if (wasSearch != isSearch) {
            retainCurrent(); cancelControls()
            val current = controls.value
            optionSelections[optionKey(sourceId, current.feedId, wasSearch)] = current.options
            val filters = if (isSearch) current.searchFilters else current.feeds.firstOrNull { it.id == current.feedId }?.filters.orEmpty()
            mutableControls.value = current.copy(options = normalizeOptions(filters,
                optionSelections[optionKey(sourceId, current.feedId, isSearch)].orEmpty()))
        }
        show(selection(state.value).copy(query = query), debounce = query.isNotBlank(), retain = wasSearch == isSearch)
    }
    override fun submitSearch() {
        val current = state.value
        if (current.searchTarget == SearchTarget.TAG && current.query.isNotBlank()) {
            val label = current.query.trim().take(120)
            if (label.isNotBlank()) toggleSearchTag(MangaTag(label, "label:" + normalizedBodySourceTitle(label)))
        } else if (current.hasSearchInput) {
            val pending = pendingLoad
            when {
                pending != null -> pendingLoad = pending.copy(debounce = false)
                typingDelay?.complete(Unit) != true -> retryBrowse()
            }
        }
    }
    override fun setSearchTarget(target: SearchTarget) {
        if (target == SearchTarget.TRANSLATION_GROUP) {
            cancelRequest()
            mutableState.value = state.value.copy(error = "汉化组搜索仅在普通漫画区的拷贝来源可用。")
            return
        }
        val current = state.value
        if (target != current.searchTarget) {
            val tags = current.selectedTags.takeIf { target == SearchTarget.TAG }.orEmpty()
            openSearch(target, current.query, tags)
        }
    }

    fun openSearch(target: SearchTarget, query: String = "", tags: List<MangaTag> = emptyList()) {
        if (disposed) return
        suspendedSearches.remove(sourceId)
        val current = state.value
        val next = selection(current).copy(searchTarget = target, query = query, selectedTags = tags)
        if (current.isSearch != next.isSearch) {
            retainCurrent(); cancelControls()
            val control = controls.value
            optionSelections[optionKey(sourceId, control.feedId, current.isSearch)] = control.options
            val filters = if (next.isSearch) control.searchFilters else control.feeds.firstOrNull { it.id == control.feedId }?.filters.orEmpty()
            mutableControls.value = control.copy(options = normalizeOptions(filters,
                optionSelections[optionKey(sourceId, control.feedId, next.isSearch)].orEmpty()))
        }
        show(next, retain = current.isSearch == next.isSearch)
    }
    override fun toggleSearchTag(tag: MangaTag) {
        if (tag.name.isBlank() || tag.name.length > 120) return
        val current = state.value
        val chosen = if (current.selectedTags.any { it.path == tag.path })
            current.selectedTags.filterNot { it.path == tag.path }
        else (current.selectedTags + tag).take(12)
        openSearch(SearchTarget.TAG, tags = chosen)
    }
    override fun retrySearchTags() = Unit
    override fun clearSearch() {
        openSearch(SearchTarget.TITLE)
    }
    override fun suspendBrowseSearch() {
        if (state.value.isSearch) {
            val saved = selection(state.value)
            openSearch(SearchTarget.TITLE)
            suspendedSearches[sourceId] = saved
        }
    }
    override fun resumeBrowseSearch() {
        suspendedSearches.remove(sourceId)?.let { openSearch(it.searchTarget, it.query, it.selectedTags) }
    }
    override fun selectDiscovery(mode: DiscoveryMode, period: RankPeriod?, audience: RankAudience?, clearQuery: Boolean) {
        if (disposed || !active) return
        val before = state.value
        if (clearQuery && before.isSearch) openSearch(SearchTarget.TITLE)
        val currentSelection = state.value
        if (clearQuery) suspendedSearches.remove(sourceId)
        val next = currentSelection.copy(
            mode = mode, period = period ?: before.period, audience = audience ?: before.audience)
        if (currentSelection.mode == next.mode && currentSelection.period == next.period &&
            currentSelection.audience == next.audience) return
        retainCurrent()
        if (sourceId != ALL && !next.isSearch) {
            val current = controls.value
            val remembered = feedSelections[sourceId to mode]
            val chosen = current.feeds.firstOrNull { it.id == remembered && it.discoveryMode() == mode }
                ?: current.feeds.defaultFeed(mode)
            if (chosen?.id.orEmpty() != current.feedId) {
                cancelControls()
                mutableControls.value = controls.value.copy(feedId = chosen?.id.orEmpty(),
                    options = normalizeOptions(chosen?.filters.orEmpty(),
                        optionSelections["$sourceId:${chosen?.id.orEmpty()}:false"].orEmpty()))
            }
        }
        show(selection(next), retain = false)
    }
    override fun refresh() { if (active && !disposed && requestJob?.isActive != true) show(selection(state.value), force = true) }
    override fun retryBrowse() {
        if (!active || disposed || requestJob?.isActive == true) return
        val failed = state.value.searchSources.values.filter { it.error != null }.associate { it.sourceId to (it.failedPage ?: 0) }
        if (failed.isEmpty()) refresh() else startLoad(state.value, failed, force = true)
    }
    override fun retrySearchSource(key: String, shown: List<FederatedSearchSource>) {
        val current = state.value
        if (!active || disposed || requestJob?.isActive == true || current.cacheKey != key) return
        val failed = shown.filter { it.error != null && !it.loading && current.searchSources[it.sourceId] == it }
            .associate { it.sourceId to (it.failedPage ?: 0) }
        if (failed.isNotEmpty()) startLoad(current, failed, force = true)
    }
    fun retrySource(id: String) {
        if (!active || disposed) return
        val lane = state.value.searchSources[id] ?: return
        if (lane.error != null && !lane.loading && requestJob?.isActive != true) startLoad(state.value, mapOf(id to (lane.failedPage ?: 0)), force = true)
    }
    override fun loadMore() {
        val current = state.value
        if (!active || disposed || requestJob?.isActive == true || current.loading || current.refreshing || current.loadingMore) return
        val pages = current.searchSources.values.filter { it.error == null && it.hasMore }.associate { it.sourceId to (it.nextPage ?: 0) }
        if (pages.isNotEmpty()) startLoad(current, pages)
    }
    override fun browseBackground(selection: BrowseState): BrowseState = if (!selection.isSearch) selection else backgrounds[sourceId] ?: homeSelection(selection)
    private fun selection(value: BrowseState) = BrowseState(query = value.query, searchTarget = value.searchTarget,
        selectedTags = value.selectedTags, mode = value.mode, period = value.period, audience = value.audience,
        availableTags = value.availableTags, loading = false, sourceScope = scopeKey(value.isSearch))
    private fun homeSelection(value: BrowseState) = selection(value).copy(query = "")
    private fun optionKey(id: String, feedId: String, searching: Boolean) =
        if (searching) "$id::true" else "$id:$feedId:false"

    private fun scopeKey(searching: Boolean = state.value.isSearch): String {
        val controls = controls.value
        val feedId = controls.feedId.takeUnless { searching }.orEmpty()
        return "scoped:$sourceId:$feedId:" + controls.options.joinToString("\u001f")
    }
    private fun key(value: BrowseState): String {
        val nativeOrder = if (sourceId == ALL && !value.isSearch && value.mode == DiscoveryMode.RANKING)
            optionSelections.entries.filter { it.key.endsWith(":false") }.sortedBy { it.key }
                .joinToString("|") { (key, options) -> key + options.joinToString(prefix = "[", postfix = "]") }
        else ""
        return scopeKey(value.isSearch) + ":" + sources.joinToString("|") { it.id + ":" + it.revision } + ":" + value.cacheKey + ":" + nativeOrder
    }
    private fun selectedSources() = if (sourceId == ALL) sources else sources.filter { it.id == sourceId }

    /** Rankings are independent source-native lists. Never mix their score scales or cursors. */
    private fun nativeRankingOptions(feed: SourceFeed, period: RankPeriod, remembered: List<String>): List<String>? {
        val periods = feed.nativeRankPeriods()
        if (periods.isNotEmpty() && period !in periods) return null
        val normalized = mutableListOf<String>()
        feed.filters.forEachIndexed { index, filter ->
            val choice = if (filter.id == "period" && periods.isNotEmpty())
                filter.choices.firstOrNull { it.id in period.rankChoiceAliases() }?.id
            else remembered.getOrNull(index)
            normalized += filter.normalize(choice)
        }
        return normalized
    }

    private fun supportedRankingSelection(value: BrowseState): BrowseState {
        if (value.isSearch || value.mode != DiscoveryMode.RANKING || sourceId == ALL || !controlsReady(false)) return value
        val current = controls.value
        val feed = current.feeds.firstOrNull { it.id == current.feedId && it.kind == SourceFeedKind.RANKING }
            ?: return value
        val periods = feed.nativeRankPeriods()
        if (periods.isEmpty() || value.period in periods) return value
        val fallback = feed.filters.first { it.id == "period" }.normalize()
        return value.copy(period = periods.firstOrNull { fallback in it.rankChoiceAliases() } ?: periods.first())
    }

    private fun show(value: BrowseState, debounce: Boolean = false, force: Boolean = false, retain: Boolean = true) {
        if (disposed) return
        if (retain) retainCurrent()
        cancelRequest()
        val configured = selection(supportedRankingSelection(value))
        if (sources.isEmpty()) { mutableState.value = configured.copy(error = unavailableReason ?: "本分区暂无已启用的来源。"); return }
        val cached = snapshots[key(configured)]
        mutableState.value = cached?.copy(query = configured.query, searchTarget = configured.searchTarget,
            selectedTags = configured.selectedTags, loading = false, loadingMore = false, refreshing = false,
            sourceScope = scopeKey(configured.isSearch)) ?: configured
        if (!active) return
        if (configured.isSearch && configured.selectedTags.isEmpty() &&
            (configured.query.isBlank() || configured.searchTarget == SearchTarget.TAG)) return
        if (!controlsReady(configured.isSearch)) {
            pendingLoad = PendingLoad(force, debounce)
            mutableState.value = state.value.copy(loading = state.value.items.isEmpty(), refreshing = state.value.items.isNotEmpty())
            prepareControls()
            return
        }
        if (configured.isSearch && !force && cached != null && cached.updatedAt > 0 &&
            wallTimeMillis() - cached.updatedAt in 0L until 60_000L) {
            val failed = cached.searchSources.values.filter { it.error != null }
            if (failed.isEmpty() && cached.error == null) return
            if (failed.isNotEmpty()) {
                startLoad(state.value, failed.associate { it.sourceId to (it.failedPage ?: 0) },
                    debounce = debounce, force = true)
                return
            }
        }
        startLoad(state.value, selectedSources().associate { it.id to 0 }, reset = true, debounce = debounce, force = force)
    }

    private fun startLoad(value: BrowseState, pages: Map<String, Int>, reset: Boolean = false, debounce: Boolean = false, force: Boolean = false) {
        if (!active || disposed || pages.isEmpty()) return
        if (!controlsReady(value.isSearch)) { show(selection(value), force = force, debounce = debounce, retain = false); return }
        cancelRequest()
        val expected = generation; val owner = scopeKey(value.isSearch); val selectedKey = key(value)
        val selectedSource = sourceId; val selectedControls = controls.value
        val rememberedOptions = optionSelections.toMap()
        val infos = selectedSources().associateBy { it.id }
        val requested = pages.filterKeys { it in infos }
        if (requested.isEmpty()) return
        val retrying = !reset && requested.keys.all { value.searchSources[it]?.error != null }
        val logicalPage = when {
            reset -> 0
            retrying -> value.page
            else -> value.page + 1
        }
        val keepAge = retrying && value.updatedAt > 0L && value.searchSources.keys.any { it !in requested }
        val existingRows = if (value.isSearch) value.items.flatMap { manga ->
            value.sourceMatches[manga.id].orEmpty().ifEmpty { listOf(manga) }
        } else value.items
        val rows = existingRows.toMutableList()
        val lanes = (if (reset) emptyMap() else value.searchSources).toMutableMap()
        requested.forEach { (id, _) -> lanes[id] = (lanes[id] ?: FederatedSearchSource(id, infos.getValue(id).name)).copy(loading = true, error = null) }
        val publicationBase = selection(value)
        val sourceOrder = sources.withIndex().associate { it.value.id to it.index }
        var publicationRevision = 0L
        suspend fun publish() {
            val revision = ++publicationRevision
            resultMergeMutex.withLock {
                if (expected != generation || !active || owner != scopeKey() || revision != publicationRevision) return@withLock
                // All source callbacks mutate rows/lanes on the owner context. Only these
                // detached snapshots cross to Default; queued obsolete merges are skipped.
                val sourceRows = rows.toList()
                val sourceLanes = lanes.toMap()
                val previousMatches = state.value.sourceMatches
                val merged = withContext(Dispatchers.Default) {
                    val computation = currentCoroutineContext()
                    val loading = sourceLanes.values.any { it.loading }
                    val successes = sourceLanes.values.any { !it.loading && it.error == null }
                    val distinct = sourceRows.distinctBy { computation.ensureActive(); it.id }
                    val groups = if (value.isSearch) groupAdultSearch(distinct, previousMatches) else emptyList()
                    computation.ensureActive()
                    val visible = if (value.isSearch) groups.map { it.manga } else if (value.mode == DiscoveryMode.RANKING)
                        distinct.sortedBy { sourceOrder[it.sourceId] ?: Int.MAX_VALUE } else distinct
                    val observedTags = (value.availableTags.asSequence() + sourceRows.asSequence().flatMap { it.tags.asSequence() }
                        .filter { it.length in 1..48 }
                        .map { name ->
                            computation.ensureActive()
                            MangaTag(name, "label:" + normalizedBodySourceTitle(name))
                        }).distinctBy { computation.ensureActive(); normalizedBodySourceTitle(it.name) }.take(160).toList()
                    publicationBase.copy(items = visible, availableTags = observedTags,
                        page = logicalPage, loading = loading && sourceRows.isEmpty(),
                        refreshing = loading && (reset || retrying) && sourceRows.isNotEmpty(),
                        loadingMore = loading && !reset && !retrying,
                        hasMore = sourceLanes.values.any { it.error == null && it.hasMore },
                        error = if (!loading && !successes && sourceRows.isEmpty()) when {
                            sourceLanes.isNotEmpty() -> "当前来源暂时无法读取，请查看来源状态并重试。"
                            value.mode == DiscoveryMode.RANKING && !value.isSearch -> null
                            else -> "当前选择的来源未提供此列表。"
                        } else null,
                        failedPage = if (!loading && sourceLanes.values.any { it.error != null }) 0 else null,
                        searchSources = sourceLanes,
                        sourceNextPages = sourceLanes.mapNotNull { (id, lane) -> lane.nextPage?.let { id to it } }.toMap(),
                        sourceMatches = groups.associate { it.manga.id to it.matches },
                        sourceChoiceIds = groups.filter { it.needsChoice }.map { it.manga.id }.toSet())
                }
                currentCoroutineContext().ensureActive()
                if (expected == generation && active && owner == scopeKey() && revision == publicationRevision)
                    mutableState.value = merged.copy(query = state.value.query,
                        updatedAt = when {
                            sourceLanes.values.any { it.loading } -> 0L
                            keepAge -> value.updatedAt
                            else -> wallTimeMillis()
                        })
            }
        }
        // Mark the request immediately without regrouping already-published content on UI.
        // New source results replace these lanes only after their bounded merge finishes.
        mutableState.value = publicationBase.copy(items = value.items, sourceMatches = value.sourceMatches,
            sourceChoiceIds = value.sourceChoiceIds, page = logicalPage,
            loading = rows.isEmpty(), refreshing = (reset || retrying) && rows.isNotEmpty(), loadingMore = !reset && !retrying,
            hasMore = lanes.values.any { it.error == null && it.hasMore }, updatedAt = 0L,
            searchSources = lanes.toMap(),
            sourceNextPages = lanes.mapNotNull { (id, lane) -> lane.nextPage?.let { id to it } }.toMap())
        val submit = if (debounce) CompletableDeferred<Unit>() else null
        typingDelay = submit
        requestJob = scope.launch {
            try {
                if (submit != null) withTimeoutOrNull(320L) { submit.await() }
                if (expected != generation || !active || owner != scopeKey()) return@launch
                typingDelay = null
                supervisorScope {
                    // Launch every eligible adapter before waiting for a network reply. Native
                    // session locks, source cooldowns and the transport still own admission.
                    requested.map { (id, page) -> async {
                        var coverage = lanes[id]?.coverage
                        try {
                            val result = withContext(Dispatchers.IO) { withTimeout(25_000L) {
                                if (!repository.sourceRequestAllowed(id, adult = true)) return@withTimeout null
                                val required = when {
                                    value.isSearch -> SourceFeature.SEARCH
                                    value.mode == DiscoveryMode.RANKING -> SourceFeature.RANKING
                                    selectedControls.feeds.any { it.id == selectedControls.feedId && it.kind == SourceFeedKind.CATEGORY } -> SourceFeature.CATEGORIES
                                    else -> SourceFeature.DISCOVERY
                                }
                                val capabilities = repository.sourceCapabilities(id)
                                if (!capabilities.supports(required)) return@withTimeout null
                                coverage = when (value.searchTarget) {
                                    SearchTarget.AUTHOR -> capabilities.authorSearch
                                    SearchTarget.TAG -> capabilities.tagSearch
                                    else -> null
                                }
                                if (value.isSearch) {
                                    val phrase = if (value.searchTarget == SearchTarget.TAG)
                                        value.selectedTags.firstOrNull()?.name.orEmpty().ifBlank { value.query.trim() }
                                    else value.query.trim()
                                    if (phrase.isBlank()) return@withTimeout null
                                    val found = if (value.searchTarget == SearchTarget.TITLE &&
                                        value.selectedTags.isEmpty())
                                        repository.sourceFilteredSearch(id, phrase, page,
                                            if (selectedSource == ALL) emptyList() else selectedControls.searchFilters.mapIndexed { index, filter ->
                                                filter.normalize(selectedControls.options.getOrNull(index).takeUnless { filter.id == "target" }) },
                                            forceRefresh = force, adult = true)
                                    else repository.sourceTargetSearch(id, phrase, value.searchTarget, page, adult = true)
                                    if (value.selectedTags.size <= 1) found
                                    else {
                                        val names = value.selectedTags.drop(1).map { normalizedBodySourceTitle(it.name) }.toSet()
                                        found.copy(items = found.items.filter { manga ->
                                            val actual = (manga.tags + manga.tagPaths.keys)
                                                .map(::normalizedBodySourceTitle).toSet()
                                            names.all { it in actual }
                                        })
                                    }
                                } else {
                                    val request = when (value.mode) {
                                        DiscoveryMode.RECOMMENDED -> if (selectedSource != ALL) {
                                            selectedControls.feedId.takeIf(String::isNotEmpty)
                                                ?.let { SourceBrowseRequest(it, page, selectedControls.options) }
                                        } else {
                                            repository.primarySourceFeed(id, SourceFeedKind.EXPLORE)
                                                ?.let { SourceBrowseRequest(it.id, page, it.filters.map { filter -> filter.normalize() }) }
                                        }
                                        DiscoveryMode.RANKING, DiscoveryMode.LATEST -> {
                                            val kind = if (value.mode == DiscoveryMode.RANKING)
                                                SourceFeedKind.RANKING else SourceFeedKind.LATEST
                                            val feeds = selectedControls.feeds
                                                .takeIf { selectedSource != ALL && it.isNotEmpty() }
                                            val feed = (if (feeds == null) repository.primarySourceFeed(id, kind)
                                                else feeds.firstOrNull { it.id == selectedControls.feedId && it.kind == kind }
                                                    ?: feeds.firstOrNull { it.kind == kind }) ?: return@withTimeout null
                                            val remembered = if (selectedSource != ALL && selectedControls.feedId == feed.id)
                                                selectedControls.options else rememberedOptions["$id:${feed.id}:false"].orEmpty()
                                            val options = if (kind == SourceFeedKind.RANKING)
                                                nativeRankingOptions(feed, value.period, remembered) ?: return@withTimeout null
                                            else feed.filters.mapIndexed { index, filter -> filter.normalize(remembered.getOrNull(index)) }
                                            SourceBrowseRequest(feed.id, page, options)
                                        }
                                    }
                                    repository.browseSource(id, page, request, adult = true)
                                }
                            } }
                            currentCoroutineContext().ensureActive()
                            if (expected != generation || !active || owner != scopeKey()) return@async
                            if (result == null || !repository.sourceRequestAllowed(id, adult = true)) {
                                lanes.remove(id)
                                rows.removeAll { it.sourceId == id }
                                publish()
                                return@async
                            }
                            require(result.items.all { it.sourceId == id }) { "作品与当前来源不一致。" }
                            val next = result.nextPage ?: page + 1
                            require(!result.hasMore || next > page) { "来源返回的下一页无效。" }
                            if (reset || page == 0) rows.removeAll { it.sourceId == id }
                            rows.addAll(result.items)
                            lanes[id] = FederatedSearchSource(id, infos.getValue(id).name, hasMore = result.hasMore,
                                nextPage = next.takeIf { result.hasMore }, coverage = coverage)
                        } catch (failure: Exception) {
                            currentCoroutineContext().ensureActive()
                            if (expected != generation || !active || owner != scopeKey()) return@async
                            if (!repository.sourceRequestAllowed(id, adult = true)) {
                                lanes.remove(id)
                                rows.removeAll { it.sourceId == id }
                                publish()
                                return@async
                            }
                            val message = if (value.isSearch) searchFailureMessage(failure)
                                else sourceFailureSummary(SourceStage.CATALOGUE, failure).message
                            lanes[id] = FederatedSearchSource(id, infos.getValue(id).name, error = message, failedPage = page,
                                coverage = coverage)
                        }
                        publish()
                    } }.awaitAll()
                }
                if (expected == generation && owner == scopeKey()) { snapshots[selectedKey] = state.value; retainCurrent() }
            } finally { if (expected == generation) requestJob = null }
        }
    }
    private fun retainCurrent() {
        selections[sourceId] = selection(state.value)
        sourceControls[sourceId] = controls.value
        // Leaving mid-request must not turn partial results into a fresh, complete snapshot.
        val value = state.value
        val pending = value.loading || value.loadingMore || value.refreshing || value.searchSources.values.any { it.loading }
        val current = value.copy(loading = false, loadingMore = false, refreshing = false,
            updatedAt = if (pending) 0L else value.updatedAt,
            searchSources = value.searchSources.mapValues { (_, lane) -> lane.copy(loading = false) })
        if (current.items.isEmpty() && current.updatedAt <= 0 && current.error == null) return
        if (!current.isSearch) backgrounds[sourceId] = current
        snapshots[key(current)] = current
        while (snapshots.size > 16) snapshots.remove(snapshots.keys.first())
    }
    private fun cancelRequest() {
        typingDelay = null
        generation++; requestJob?.cancel(); requestJob = null
        mutableState.value = state.value.copy(loading = false, refreshing = false, loadingMore = false)
    }
    private companion object {
        const val ALL = "*"
        const val SAVED_SELECTION_V2 = "scoped-browse-selection:v2"
        fun restoreTags(encoded: String?): List<MangaTag> = runCatching {
            val value = encoded?.takeIf { it.length <= 8192 } ?: return@runCatching emptyList()
            val tags = JSONArray(value)
            (0 until minOf(tags.length(), 12)).mapNotNull { index ->
                val entry = tags.optJSONArray(index) ?: return@mapNotNull null
                val name = entry.opt(0) as? String ?: return@mapNotNull null
                val path = entry.opt(1) as? String ?: return@mapNotNull null
                if (name.isBlank() || name.length > 120 || name.any { it.code < 0x20 || it.code in 0x7f..0x9f })
                    return@mapNotNull null
                val label = normalizedBodySourceTitle(name)
                if (label.isBlank() || path != "label:$label") return@mapNotNull null
                MangaTag(name, path)
            }.distinctBy(MangaTag::path)
        }.getOrDefault(emptyList())
        fun emptyState() = BrowseState(availableTags = emptyList(), loading = false)
    }
}
