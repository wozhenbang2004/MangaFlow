package dev.mangaflow.anime.sources

import dev.mangaflow.anime.AnimeSourceTitle
import dev.mangaflow.anime.sources.lanerc.LanercBrowseSection
import dev.mangaflow.anime.sources.lanerc.LanercCapabilityException
import dev.mangaflow.anime.sources.lanerc.LanercCategory
import dev.mangaflow.anime.sources.lanerc.LanercSourceKind
import dev.mangaflow.anime.sources.lanerc.readCategories
import dev.mangaflow.anime.sources.lanerc.readFiltered
import dev.mangaflow.anime.sources.lanerc.readHomeSections
import dev.mangaflow.anime.sources.lanerc.readRelated
import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.experience.contentCachePreferences
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class AnimeBrowseSource(
    val id: String,
    val name: String,
    val revision: String,
    val videoSource: Boolean,
    val capabilities: Set<String>,
)

internal enum class AnimeBrowseRetry { HOME, CATEGORIES, PAGE, MORE }

data class AnimeSourceBrowseState(
    val sources: List<AnimeBrowseSource> = emptyList(),
    val sourceId: String? = null,
    val sourceRevision: String? = null,
    val categoryKey: String? = null,
    val filters: Map<String, String> = emptyMap(),
    val home: List<LanercBrowseSection> = emptyList(),
    val categories: List<LanercCategory> = emptyList(),
    val items: List<AnimeSourceTitle> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = false,
    val homeLoading: Boolean = false,
    val categoriesLoading: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val homeError: String? = null,
    val categoryError: String? = null,
    val error: String? = null,
    val moreError: String? = null,
    val selectedTitle: AnimeSourceTitle? = null,
    val related: List<AnimeSourceTitle> = emptyList(),
    val relatedLoading: Boolean = false,
    val relatedError: String? = null,
    val recentSourceIds: List<String> = emptyList(),
    val categoryNotice: String? = null,
    val categoryRefreshFailed: Boolean = false,
)

data class AnimeSourceLatestState(
    val items: List<AnimeSourceTitle> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val fetchedAt: Long? = null,
)

data class AnimeSourceHomeFeed(
    val source: AnimeBrowseSource,
    val sections: List<LanercBrowseSection> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val fetchedAt: Long? = null,
    val queued: Boolean = false,
)

/** One application owner retains source browsing when a screen or title preview is dismissed. */
class AnimeSourceBrowseController(
    private val context: PlatformContext,
    private val scope: CoroutineScope,
    private val sources: AnimeSourceRepository,
) {
    private val routing = DownloadRoutingStore.get(context)
    private val homeCache = AnimeSourceHomeCache(context)
    private val mutableState = MutableStateFlow(initialState())
    val state: StateFlow<AnimeSourceBrowseState> = mutableState.asStateFlow()
    // Retain the existing observation API; source-specific sections are the authoritative home state.
    private val mutableLatest = MutableStateFlow(AnimeSourceLatestState())
    private var latestSections = emptyList<List<LanercBrowseSection>>()
    val latest: StateFlow<AnimeSourceLatestState> = mutableLatest.asStateFlow()
    private val mutableHomeFeeds = MutableStateFlow<Map<String, AnimeSourceHomeFeed>>(emptyMap())
    val homeFeeds: StateFlow<Map<String, AnimeSourceHomeFeed>> = mutableHomeFeeds.asStateFlow()

    private var activated = false
    private var visible = false
    // Empty pages and failures are settled results. Only interrupted initial reads need
    // resuming. Appends remain user-controlled and keep the last completed page.
    private data class PendingReads(
        val categories: Boolean = true, val home: Boolean = true,
        val firstPage: Boolean = true, val related: Boolean = false,
    )
    private var pendingReads: PendingReads? = null
    private var sourceGeneration = 0L
    private var homeGeneration = 0L
    private var categoryGeneration = 0L
    private var pageGeneration = 0L
    private var relatedGeneration = 0L
    private var homeJob: Job? = null
    private var categoryJob: Job? = null
    private var pageJob: Job? = null
    private var relatedJob: Job? = null
    private var browseRoute = mutableState.value.sourceId?.let(::routeFor)
    private var homeFeedsRequested = false
    private val feedRoutes = mutableMapOf<String, DownloadRouteSnapshot?>()
    private val feedGenerations = mutableMapOf<String, Long>()
    private val feedRequests = mutableMapOf<String, HomeFeedRequest>()
    private class HomeAdmission(var foreground: Boolean, var force: Boolean, var shared: Boolean)

    private data class HomeFeedRequest(
        val admission: HomeAdmission,
        val job: Deferred<Result<List<LanercBrowseSection>>>,
    )

    private data class Selection(
        val source: AnimeBrowseSource,
        val generation: Long,
        val route: DownloadRouteSnapshot?,
    )

    init {
        scope.launch(Dispatchers.Main.immediate) {
            sources.extensions.ready.await()
            sources.extensions.state.collect {
                val available = availableSources()
                val before = mutableState.value
                val previous = before.sources.firstOrNull { it.id == before.sourceId }
                val current = available.firstOrNull { it.id == before.sourceId }
                mutableState.value = before.copy(sources = available)
                val changed = reconcileHomeFeeds()
                if (homeFeedsRequested) changed.forEach { source -> homeFeed(source) }
                if (current == null || current != previous) {
                    switchSource(current ?: preferredSource(available))
                }
            }
        }
        scope.launch(Dispatchers.Main.immediate) {
            routing.state.collect {
                val changed = reconcileHomeFeeds()
                if (homeFeedsRequested) changed.forEach { source -> homeFeed(source) }
                val selected = selectedSource()
                if (selected != null && routeFor(selected.id) != browseRoute) {
                    switchSource(selected, keepQuery = true)
                }
            }
        }
    }

    fun activate(sourceId: String? = null) = command {
        val available = availableSources()
        val selected = sourceId?.let { id -> available.firstOrNull { it.id == id } }
            ?: available.firstOrNull { it.id == mutableState.value.sourceId }
            ?: preferredSource(available)
        visitSource(selected, available)
    }

    internal fun setVisible(value: Boolean) = command {
        if (visible == value) return@command
        visible = value
        if (!value) {
            val before = mutableState.value
            val awaitingCategory = before.categoriesLoading && before.categoryKey != null && before.page == 0
            pendingReads = PendingReads(
                categories = (before.categoriesLoading && before.categories.isEmpty()) || awaitingCategory,
                home = before.homeLoading && before.home.isEmpty(),
                firstPage = (before.loading && before.page == 0) || awaitingCategory,
                related = before.relatedLoading && before.related.isEmpty(),
            )
            stopDirectoryReads()
            mutableState.value = before.copy(categoriesLoading = false, homeLoading = false,
                loading = false, loadingMore = false, relatedLoading = false)
        } else if (!activated) {
            val available = availableSources()
            visitSource(available.firstOrNull { it.id == mutableState.value.sourceId }
                ?: preferredSource(available), available)
        } else resumeDirectoryReads()
    }

    private fun resumeDirectoryReads() {
        if (!visible || !activated) return
        val reads = pendingReads ?: return
        val selected = selection() ?: return
        if (!current(selected)) return
        pendingReads = null
        val shown = mutableState.value
        val category = shown.categoryKey
        val validateQuery = reads.categories && category != null && "categories" in selected.source.capabilities
        if (reads.categories) loadCategories(selected, readPage = reads.firstPage && validateQuery)
        if (reads.home && category == null && "latest" !in selected.source.capabilities) loadHome(selected)
        if (reads.firstPage && !validateQuery && (category != null || "latest" in selected.source.capabilities)) loadPage(1)
        if (reads.related) shown.selectedTitle?.let { loadRelated(selected, it) }
    }

    fun selectSource(id: String) = selectSource(id, null)

    internal fun selectSource(id: String, revision: String?) = command {
        val available = availableSources()
        val selected = available.firstOrNull { it.id == id && (revision == null || it.revision == revision) }
            ?: return@command
        visitSource(selected, available)
    }

    private fun visitSource(selected: AnimeBrowseSource?, available: List<AnimeBrowseSource>) {
        val previous = mutableState.value
        val changed = !activated || selected?.id != previous.sourceId || selected?.revision != previous.sourceRevision
        val recent = if (selected == null || previous.recentSourceIds.firstOrNull() == selected.id)
            previous.recentSourceIds else (listOf(selected.id) + (previous.recentSourceIds - selected.id)).take(4)
        activated = true
        mutableState.value = previous.copy(sources = available, recentSourceIds = recent)
        if (changed) switchSource(selected)
    }

    fun selectCategory(key: String?) = command { changeCategory(key) }

    /** Apply all edits as one request, only to the catalogue that supplied the options. */
    internal fun applyCatalogueFilters(shown: AnimeSourceBrowseState, requested: Map<String, String>) = command {
        val source = selection() ?: return@command
        val before = mutableState.value
        if (!current(source) || before.sourceId != shown.sourceId || before.sourceRevision != shown.sourceRevision ||
            before.selectedTitle != null || before.categoryKey != shown.categoryKey || before.filters != shown.filters ||
            before.filters == requested) return@command
        val category = before.categories.singleOrNull { it.key == before.categoryKey } ?: return@command
        if (shown.categories.singleOrNull { it.key == shown.categoryKey } != category) return@command
        val filters = buildMap<String, String> {
            for (filter in category.filters) {
                val value = requested[filter.key] ?: continue
                if (filter.options.any { it.value == value }) put(filter.key, value)
            }
        }
        if (filters != requested) return@command
        resetPage()
        mutableState.value = mutableState.value.copy(filters = filters)
        loadPage(1)
    }

    /** Refresh replaces the first page only after success; failed refreshes retain useful content. */
    fun refresh() = command {
        val selection = selection() ?: return@command
        if (!current(selection)) return@command
        val filtered = mutableState.value.categoryKey != null
        val validateQuery = filtered && "categories" in selection.source.capabilities
        loadCategories(selection, readPage = validateQuery)
        if (!validateQuery) {
            if (filtered || "latest" in selection.source.capabilities) loadPage(1, force = true)
            else loadHome(selection, force = true)
        }
    }

    fun loadMore() = command { loadNextPage() }

    internal fun retryPage(shown: AnimeSourceBrowseState, part: AnimeBrowseRetry) = command {
        val selection = selection() ?: return@command
        val before = mutableState.value
        if (!current(selection) || before.selectedTitle != null || before.sourceId != shown.sourceId ||
            before.sourceRevision != shown.sourceRevision || before.categoryKey != shown.categoryKey ||
            before.filters != shown.filters) return@command
        when (part) {
            AnimeBrowseRetry.HOME -> if (!before.homeLoading && before.homeError != null &&
                shown.homeError == before.homeError) loadHome(selection, force = true)
            AnimeBrowseRetry.CATEGORIES -> if (!before.categoriesLoading && before.categoryError != null &&
                shown.categoryError == before.categoryError && shown.categoryRefreshFailed == before.categoryRefreshFailed)
                loadCategories(selection, readPage = before.categoryRefreshFailed)
            AnimeBrowseRetry.PAGE -> if (!before.loading && !before.loadingMore && !before.categoryRefreshFailed &&
                !(before.categoriesLoading && before.categoryKey != null) && before.error != null &&
                shown.error == before.error && before.page == shown.page) loadPage(1, force = true)
            AnimeBrowseRetry.MORE -> if (before.moreError != null && shown.moreError == before.moreError &&
                before.page == shown.page) loadNextPage()
        }
    }

    fun openTitle(title: AnimeSourceTitle) = command {
        val selection = selection() ?: return@command
        if (!current(selection) || title.sourceId != selection.source.id ||
            title.sourceRevision != selection.source.revision || title.id.isBlank()) return@command
        clearTitle()
        mutableState.value = mutableState.value.copy(selectedTitle = title)
        loadRelated(selection, title)
    }

    fun closeTitle() = command { clearTitle() }

    fun retryRelated() = command {
        val selection = selection() ?: return@command
        if (!current(selection)) return@command
        val title = mutableState.value.selectedTitle ?: return@command
        loadRelated(selection, title)
    }

    /** Each available source publishes independently; opening Home does not choose a playback source. */
    fun refreshLatest(force: Boolean = false) = command {
        homeFeedsRequested = true
        reconcileHomeFeeds()
        homeSources().forEach { homeFeed(it, force) }
    }

    fun refreshHomeSource(id: String) = refreshHomeSources(setOf(id))

    fun refreshHomeSources(ids: Set<String>) = command {
        val changed = reconcileHomeFeeds()
        if (homeFeedsRequested) changed.filter { it.id !in ids }.forEach { homeFeed(it) }
        homeSources().filter { it.id in ids }.forEach { homeFeed(it, force = true, foreground = ids.size == 1) }
    }

    fun prioritizeHomeSource(id: String) = command {
        homeSources().firstOrNull { it.id == id }?.let { homeFeed(it, foreground = true) }
    }

    private fun command(action: () -> Unit) {
        scope.launch(Dispatchers.Main.immediate) { action() }
    }

    private fun initialState(): AnimeSourceBrowseState {
        val available = availableSources()
        val first = preferredSource(available)
        return AnimeSourceBrowseState(sources = available, sourceId = first?.id, sourceRevision = first?.revision)
    }

    private fun availableSources(): List<AnimeBrowseSource> =
        sources.providers.filter { it.supportsLatest }.map {
            AnimeBrowseSource(it.id, it.name, it.revision, true, setOf("latest"))
        } + sources.extensions.state.value.filter {
            it.installed && it.enabled && it.revision != null &&
                it.kind in setOf(LanercSourceKind.VIDEO, LanercSourceKind.BROWSE) &&
                it.capabilities.any { capability -> capability in BROWSE_CAPABILITIES }
        }.map {
            AnimeBrowseSource(it.id, it.name, requireNotNull(it.revision), it.kind == LanercSourceKind.VIDEO, it.capabilities)
        }

    private fun preferredSource(available: List<AnimeBrowseSource>) = available.firstOrNull()

    private fun selectedSource() = mutableState.value.let { value ->
        value.sources.firstOrNull { it.id == value.sourceId && it.revision == value.sourceRevision }
    }

    private fun selection(): Selection? = selectedSource()?.let {
        Selection(it, sourceGeneration, routeFor(it.id))
    }

    // Invalid configured routes stay failed; observing them must not crash the discovery owner.
    private fun routeFor(id: String): DownloadRouteSnapshot? = runCatching { routing.sourceSnapshot(id, DownloadCategory.ANIME) }.getOrNull()

    private fun requireRoute(selection: Selection) {
        if (routing.sourceSnapshot(selection.source.id, DownloadCategory.ANIME) != selection.route)
            throw CancellationException("Anime source route changed")
    }

    private fun current(selection: Selection): Boolean =
        visible && sourceGeneration == selection.generation && mutableState.value.sourceId == selection.source.id &&
            mutableState.value.sourceRevision == selection.source.revision &&
            browseRoute == selection.route &&
            routeFor(selection.source.id) == selection.route &&
            availableSources().any { it == selection.source }

    private fun stopDirectoryReads() {
        sourceGeneration++
        homeGeneration++
        categoryGeneration++
        pageGeneration++
        relatedGeneration++
        homeJob?.cancel()
        categoryJob?.cancel()
        pageJob?.cancel()
        relatedJob?.cancel()
        homeJob = null
        categoryJob = null
        pageJob = null
        relatedJob = null
        // awaitHomeFeed uses an application-owned Deferred. Cancelling just the waiter
        // would keep fetching after every source switch. Keep true shared reads alive.
        // Once published the only remaining work is writing the public cache.
        feedRequests.filter { (id, request) ->
            !request.admission.shared && mutableHomeFeeds.value[id]?.loading == true
        }.forEach { (id, request) ->
            feedGenerations[id] = (feedGenerations[id] ?: 0L) + 1L
            feedRequests.remove(id)
            request.job.cancel()
            mutableHomeFeeds.value[id]?.takeIf { it.loading || it.queued }?.let {
                publishFeed(it.copy(loading = false, queued = false))
            }
        }
    }

    private fun switchSource(source: AnimeBrowseSource?, keepQuery: Boolean = false) {
        val before = mutableState.value
        stopDirectoryReads()
        browseRoute = source?.id?.let(::routeFor)
        mutableState.value = AnimeSourceBrowseState(
            sources = before.sources, sourceId = source?.id, sourceRevision = source?.revision,
            categoryKey = if (keepQuery) before.categoryKey else null,
            filters = if (keepQuery) before.filters else emptyMap(),
            recentSourceIds = before.recentSourceIds,
        )
        pendingReads = PendingReads()
        resumeDirectoryReads()
    }

    private fun changeCategory(key: String?) {
        val selection = selection() ?: return
        val before = mutableState.value
        if (!current(selection) || before.categoryKey == key) return
        if (key != null && ("searchFiltered" !in selection.source.capabilities || before.categories.none { it.key == key })) return
        resetPage()
        mutableState.value = mutableState.value.copy(categoryKey = key, filters = emptyMap())
        if (key != null || "latest" in selection.source.capabilities) loadPage(1)
        else if (mutableState.value.home.isEmpty() && !mutableState.value.homeLoading) loadHome(selection)
    }

    private fun resetPage() {
        pageGeneration++
        pageJob?.cancel()
        clearTitle()
        mutableState.value = mutableState.value.copy(items = emptyList(), page = 0, hasMore = false,
            loading = false, loadingMore = false, error = null, moreError = null,
            categoryNotice = null, categoryRefreshFailed = false)
    }

    private fun loadHome(selection: Selection, force: Boolean = false) {
        if ("homeSections" !in selection.source.capabilities) return
        val request = ++homeGeneration
        homeJob?.cancel()
        mutableState.value = mutableState.value.copy(homeLoading = true, homeError = null)
        homeJob = scope.launch(Dispatchers.Main.immediate) {
            try {
                requireRoute(selection)
                val sections = awaitHomeFeed(selection.source, force) { cached ->
                    if (current(selection) && request == homeGeneration) {
                        mutableState.value = mutableState.value.copy(home = cached)
                    }
                }
                currentCoroutineContext().ensureActive()
                if (current(selection) && request == homeGeneration) {
                    mutableState.value = mutableState.value.copy(home = sections, homeLoading = false, homeError = null)
                }
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (current(selection) && request == homeGeneration)
                    mutableState.value = mutableState.value.copy(homeLoading = false, homeError = sourceError(failure))
            }
        }
    }

    private fun loadCategories(selection: Selection, readPage: Boolean = false) {
        if ("categories" !in selection.source.capabilities) return
        val query = mutableState.value
        val originalPage = pageGeneration
        val request = ++categoryGeneration
        categoryJob?.cancel()
        mutableState.value = query.copy(categoriesLoading = true, categoryError = null,
            categoryNotice = null, categoryRefreshFailed = false,
            error = query.error.takeUnless { readPage }, moreError = query.moreError.takeUnless { readPage })
        categoryJob = scope.launch(Dispatchers.Main.immediate) {
            try {
                requireRoute(selection)
                val categories = sources.extensions.readCategories(selection.source.id, selection.source.revision)
                currentCoroutineContext().ensureActive()
                if (current(selection) && request == categoryGeneration) {
                    val before = mutableState.value
                    val selected = before.categoryKey
                    val category = categories.firstOrNull { it.key == selected }
                    val filters = if (category == null) before.filters else before.filters.filter { (key, value) ->
                        category.filters.any { filter -> filter.key == key && filter.options.any { it.value == value } }
                    }
                    val filtersChanged = filters != before.filters
                    if (filtersChanged) resetPage()
                    mutableState.value = mutableState.value.copy(categories = categories, filters = filters,
                        categoriesLoading = false, categoryNotice = if (filtersChanged)
                            "来源筛选已变化，已移除失效选项并重新读取。" else null)
                    if (selected != null && category == null) {
                        changeCategory(null)
                        mutableState.value = mutableState.value.copy(categoryNotice = "来源分类已变化，已移除失效分类及其筛选。")
                    } else if (filtersChanged || originalPage == pageGeneration && selected != null && selected == query.categoryKey &&
                        before.filters == query.filters && (readPage || before.page == 0 && !before.loading &&
                            before.error == null)) loadPage(1, force = readPage)
                    if (mutableState.value.categoryKey == null && "homeSections" !in selection.source.capabilities &&
                        "latest" !in selection.source.capabilities &&
                        "searchFiltered" in selection.source.capabilities) categories.firstOrNull()?.let { changeCategory(it.key) }
                }
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (current(selection) && request == categoryGeneration)
                    mutableState.value = mutableState.value.copy(categoriesLoading = false, categoryError = sourceError(failure),
                        categoryRefreshFailed = readPage && originalPage == pageGeneration)
            }
        }
    }

    private fun loadNextPage() {
        val before = mutableState.value
        if (!before.loading && !before.loadingMore && before.error == null && !before.categoryRefreshFailed &&
            !(before.categoriesLoading && before.categoryKey != null) && before.hasMore && before.page in 1 until Int.MAX_VALUE)
            loadPage(before.page + 1)
    }

    private fun loadPage(page: Int, force: Boolean = false) {
        val selection = selection() ?: return
        if (!current(selection)) return
        val before = mutableState.value
        val category = before.categoryKey
        val filters = before.filters.toMap()
        val native = category == null && "latest" in selection.source.capabilities
        if (!native && (category == null || "searchFiltered" !in selection.source.capabilities)) return
        val append = page > 1
        val request = ++pageGeneration
        pageJob?.cancel()
        mutableState.value = before.copy(loading = !append, loadingMore = append,
            error = if (append) before.error else null, moreError = null)
        pageJob = scope.launch(Dispatchers.Main.immediate) {
            fun ownsPage() = current(selection) && request == pageGeneration &&
                mutableState.value.categoryKey == category && mutableState.value.filters == filters
            try {
                requireRoute(selection)
                val latestProvider = if (native) {
                    sources.provider(selection.source.id)
                        ?.takeIf { it.supportsLatest && it.revision == selection.source.revision }
                        ?: throw LanercCapabilityException("所选来源已改变，请重新选择来源。")
                } else null
                val morePages = latestProvider?.supportsLatestPagination ?: true
                val cards = if (latestProvider != null) {
                    if (page == 1) {
                        awaitHomeFeed(selection.source, force) { cached ->
                            if (ownsPage() && before.page <= 1) {
                                val initial = cached.single().items
                                mutableState.value = mutableState.value.copy(
                                    items = initial, page = 1, hasMore = morePages && initial.isNotEmpty())
                            }
                        }.single().items
                    } else {
                        sources.latest(latestProvider, page)
                    }
                } else {
                    val encoded = JSONObject().also { json -> filters.forEach { (key, value) -> json.put(key, value) } }.toString()
                    sources.extensions.readFiltered(selection.source.id, requireNotNull(category), encoded, page, selection.source.revision)
                }
                currentCoroutineContext().ensureActive()
                if (ownsPage()) {
                    val existing = if (append) before.items else emptyList()
                    // The shared first page is already identity-checked and deduplicated
                    // before either the disk snapshot or the network feed is published.
                    val merged = if (latestProvider != null && page == 1) cards else withContext(Dispatchers.Default) {
                        checkCards(selection.source, cards)
                        val seen = HashSet<String>(existing.size + cards.size)
                        buildList<AnimeSourceTitle>(existing.size + cards.size) {
                            for (item in existing) if (seen.add(item.id)) add(item)
                            for (item in cards) if (seen.add(item.id)) add(item)
                        }
                    }
                    if (!ownsPage()) return@launch
                    mutableState.value = mutableState.value.copy(items = merged, page = page,
                        // These source contracts expose a page list, not an authoritative total.
                        // A changing catalogue can repeat IDs without exhausting later pages.
                        hasMore = morePages && cards.isNotEmpty(),
                        loading = false, loadingMore = false, error = null, moreError = null)
                }
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (ownsPage()) mutableState.value = mutableState.value.copy(loading = false, loadingMore = false,
                    error = if (append) mutableState.value.error else sourceError(failure),
                    moreError = if (append) sourceError(failure) else null)
            }
        }
    }

    private fun clearTitle() {
        relatedGeneration++
        relatedJob?.cancel()
        mutableState.value = mutableState.value.copy(selectedTitle = null, related = emptyList(),
            relatedLoading = false, relatedError = null)
    }

    private fun loadRelated(selection: Selection, title: AnimeSourceTitle) {
        if ("related" !in selection.source.capabilities) return
        val request = ++relatedGeneration
        relatedJob?.cancel()
        mutableState.value = mutableState.value.copy(relatedLoading = true, relatedError = null)
        relatedJob = scope.launch(Dispatchers.Main.immediate) {
            fun ownsTitle() = current(selection) && request == relatedGeneration && mutableState.value.selectedTitle == title
            try {
                requireRoute(selection)
                val related = sources.extensions.readRelated(selection.source.id, title.id, selection.source.revision)
                currentCoroutineContext().ensureActive()
                if (ownsTitle()) {
                    checkCards(selection.source, related)
                    mutableState.value = mutableState.value.copy(related = related.filter { it.id != title.id }.distinctBy { it.id },
                        relatedLoading = false, relatedError = null)
                }
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (ownsTitle()) mutableState.value = mutableState.value.copy(relatedLoading = false, relatedError = sourceError(failure))
            }
        }
    }

    private fun homeSources(): List<AnimeBrowseSource> = availableSources().filter {
        "latest" in it.capabilities || "homeSections" in it.capabilities
    }.distinctBy { it.id }

    /** A changed source/revision/route invalidates only that source's observation and request. */
    private fun reconcileHomeFeeds(): List<AnimeBrowseSource> {
        val available = homeSources()
        val ids = available.mapTo(mutableSetOf()) { it.id }
        val before = mutableHomeFeeds.value
        (before.keys + feedRequests.keys).filter { it !in ids }.forEach { id ->
            feedGenerations[id] = (feedGenerations[id] ?: 0L) + 1L
            feedRequests.remove(id)?.job?.cancel()
            feedRoutes.remove(id)
        }
        val changed = mutableListOf<AnimeBrowseSource>()
        val next = available.associate { source ->
            val route = routeFor(source.id)
            val previous = before[source.id]
            if (previous?.source != source || feedRoutes[source.id] != route) {
                feedGenerations[source.id] = (feedGenerations[source.id] ?: 0L) + 1L
                feedRequests.remove(source.id)?.job?.cancel()
                feedRoutes[source.id] = route
                changed += source
                source.id to AnimeSourceHomeFeed(source)
            } else source.id to requireNotNull(previous)
        }
        mutableHomeFeeds.value = next
        publishLatest()
        return changed
    }

    private fun publishFeed(value: AnimeSourceHomeFeed) {
        mutableHomeFeeds.value = mutableHomeFeeds.value + (value.source.id to value)
        publishLatest()
    }

    private fun publishLatest() {
        val feeds = mutableHomeFeeds.value.values.filter { it.source.videoSource }
        val complete = feeds.isNotEmpty() && feeds.all { it.fetchedAt != null && !it.loading && it.error == null }
        // A queue/error change leaves the immutable section snapshots intact.
        val sections = feeds.map { it.sections }
        val unchanged = sections.size == latestSections.size && sections.indices.all { sections[it] === latestSections[it] }
        val items = if (unchanged) mutableLatest.value.items else sections.asSequence()
            .flatten().flatMap { it.items.asSequence() }.distinctBy { it.sourceId to it.id }.toList()
        latestSections = sections
        mutableLatest.value = AnimeSourceLatestState(
            items = items,
            loading = feeds.any { it.loading },
            error = feeds.firstOrNull { it.error != null }?.let { "${it.source.name}：${it.error}" },
            fetchedAt = if (complete) feeds.mapNotNull { it.fetchedAt }.minOrNull() else null,
        )
    }

    private fun isFresh(feed: AnimeSourceHomeFeed): Boolean {
        val age = feed.fetchedAt?.let { wallTimeMillis() - it } ?: return false
        return feed.error == null && age in 0 until contentCachePreferences(context).freshMillis(ContentCacheKind.DISCOVERY)
    }

    private suspend fun awaitHomeFeed(
        source: AnimeBrowseSource,
        force: Boolean,
        onSnapshot: (List<LanercBrowseSection>) -> Unit,
    ): List<LanercBrowseSection> = coroutineScope {
        val request = homeFeed(source, force, foreground = true, directoryOnly = true)
        val observer = launch(start = CoroutineStart.UNDISPATCHED) {
            var last: List<LanercBrowseSection>? = null
            homeFeeds.collect { feeds ->
                val feed = feeds[source.id]
                if (feed != null && feed.source == source && feed.fetchedAt != null && feed.sections !== last) {
                    last = feed.sections
                    onSnapshot(feed.sections)
                }
            }
        }
        try {
            request.await().getOrThrow()
        } finally {
            observer.cancel()
        }
    }

    /** Home and the selected source browser share the same first-page request and cache. */
    private fun homeFeed(source: AnimeBrowseSource, force: Boolean = false,
        foreground: Boolean = false, directoryOnly: Boolean = false): Deferred<Result<List<LanercBrowseSection>>> {
        val id = source.id
        val route = routeFor(id)
        val before = mutableHomeFeeds.value[id]
        if (before?.source != source || feedRoutes[id] != route) {
            feedGenerations[id] = (feedGenerations[id] ?: 0L) + 1L
            feedRequests.remove(id)?.job?.cancel()
            feedRoutes[id] = route
            publishFeed(AnimeSourceHomeFeed(source))
        }
        val running = feedRequests[id]?.takeIf { it.job.isActive }
        if (running != null) {
            if (foreground) running.admission.foreground = true
            if (force) running.admission.force = true
            if (!directoryOnly) running.admission.shared = true
            return running.job
        }
        val cached = requireNotNull(mutableHomeFeeds.value[id])
        if (!force && isFresh(cached)) return CompletableDeferred(Result.success(cached.sections))
        val request = (feedGenerations[id] ?: 0L) + 1L
        feedGenerations[id] = request
        val admission = HomeAdmission(foreground, force, shared = !directoryOnly)
        val cacheGeneration = homeCache.generation
        publishFeed(cached.copy(loading = true, error = null, queued = false))
        val deferred = scope.async(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
            fun ownsFeed() = request == feedGenerations[id] && route == feedRoutes[id] &&
                route == routeFor(id) && homeSources().any { it == source }
            try {
                val currentRoute = routing.sourceSnapshot(id, DownloadCategory.ANIME)
                if (currentRoute != route)
                    throw CancellationException("Anime home source route changed")
                if (cached.fetchedAt == null) {
                    val stored = homeCache.read(source, currentRoute)
                    currentCoroutineContext().ensureActive()
                    if (!ownsFeed()) throw CancellationException("Anime home source changed")
                    if (stored != null && cacheGeneration == homeCache.generation) {
                        val refresh = admission.force || !isFresh(stored)
                        publishFeed(stored.copy(loading = refresh))
                        if (!refresh) return@async Result.success(stored.sections)
                    }
                }
                val native = "latest" in source.capabilities
                suspend fun loadSections(): List<LanercBrowseSection> {
                    if (!native) return sources.extensions.readHomeSections(id, source.revision)
                    val provider = sources.provider(id)?.takeIf { it.supportsLatest && it.revision == source.revision }
                        ?: throw LanercCapabilityException("所选来源已改变，请刷新来源内容。")
                    return listOf(LanercBrowseSection("latest", "最近更新", sources.latest(provider, 1)))
                }
                // Each source has one home request shared by the feed and selected browser.
                // Moving it to the foreground extends that request instead of restarting it.
                if (!ownsFeed()) throw CancellationException("Anime home source changed")
                val loaded = if (admission.foreground) loadSections() else coroutineScope {
                    val remote = async { loadSections() }
                    val withinBudget = withTimeoutOrNull(BACKGROUND_HOME_TIMEOUT_MILLIS) { remote.await() }
                    withinBudget ?: if (admission.foreground) remote.await()
                    else throw LanercCapabilityException("来源更新等待过久，可单独重试。")
                }
                currentCoroutineContext().ensureActive()
                if (!ownsFeed()) throw CancellationException("Anime home source changed")
                val sections = withContext(Dispatchers.Default) {
                    loaded.map { section ->
                        checkCards(source, section.items)
                        section.copy(items = section.items.distinctBy { it.id })
                    }
                }
                if (!ownsFeed()) throw CancellationException("Anime home source changed")
                if (sections.all { it.items.isEmpty() } &&
                    mutableHomeFeeds.value[id]?.sections?.any { it.items.isNotEmpty() } == true)
                    throw LanercCapabilityException("来源暂未返回条目，已保留上次列表。")
                val observed = AnimeSourceHomeFeed(source, sections, fetchedAt = wallTimeMillis())
                publishFeed(observed)
                homeCache.write(observed, currentRoute, cacheGeneration)
                Result.success(sections)
            } catch (failure: Exception) {
                // A provider timeout may cancel its own child while this request still owns the page.
                currentCoroutineContext().ensureActive()
                if (ownsFeed()) mutableHomeFeeds.value[id]?.let {
                    publishFeed(it.copy(loading = false, error = sourceError(failure), queued = false))
                }
                // A failed source is data for its observer, not cancellation of sibling feeds.
                Result.failure(failure)
            } finally {
                if (request == feedGenerations[id]) feedRequests.remove(id)
            }
        }
        feedRequests[id] = HomeFeedRequest(admission, deferred)
        deferred.start()
        return deferred
    }

    private fun checkCards(source: AnimeBrowseSource, cards: List<AnimeSourceTitle>) {
        if (cards.any { it.sourceId != source.id || it.sourceRevision != source.revision || it.id.isBlank() })
            throw LanercCapabilityException("来源条目的身份或版本已变化，请刷新后重新选择。")
    }

    private fun sourceError(failure: Exception): String = when (failure) {
        is CancellationException -> "片源读取中断，请重试。"
        is AnimeSourceException, is LanercCapabilityException, is DownloadRouteException ->
            failure.message ?: "来源内容暂时无法读取，请重试。"
        else -> "来源内容未能完成读取或解析，请重试或更新来源。"
    }

    private companion object {
        val BROWSE_CAPABILITIES = setOf("homeSections", "categories", "searchFiltered")
        const val BACKGROUND_HOME_TIMEOUT_MILLIS = 15_000L
    }
}
