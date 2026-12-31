package dev.mangaflow.data

import dev.mangaflow.platform.*
import dev.mangaflow.experience.ContentCacheKind
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

import dev.mangaflow.experience.DiscoveryRequestGate
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

import dev.mangaflow.data.sources.*
import dev.mangaflow.data.sources.BodySourceInfo
import dev.mangaflow.data.sources.SourceBrowserAccount
import dev.mangaflow.data.sources.KomiicBodySource
import dev.mangaflow.data.sources.MangaDexBodySource
import dev.mangaflow.data.sources.createJmDownloadSession
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.checked
import dev.mangaflow.data.plugins.sourceImageRevisions
import dev.mangaflow.data.plugins.ScriptBodySource
import dev.mangaflow.storage.UnifiedChapterStore
import dev.mangaflow.storage.BodySourceRegistryEntry
import dev.mangaflow.storage.BodySourceRegistry
import dev.mangaflow.storage.UnifiedWorkSettings
import dev.mangaflow.storage.ReaderCatalogStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import dev.mangaflow.data.plugins.scriptImageEvents
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext

/**
 * A work keeps its existing storage identity. Source-qualified chapter IDs route
 * actual bytes, and the store projects retained raw catalogs into logical chapters.
 */
class UnifiedMangaRepository(
    val copy: CopyMangaRepository,
    val unified: UnifiedChapterStore,
    bodySources: List<BodySource> = listOf(KomiicBodySource(), MangaDexBodySource()),
    private val catalogStore: ReaderCatalogStore? = null,
    private val storageCache: dev.mangaflow.storage.StorageCacheStore? = null,
) : MangaRepository {
    private fun freshNanos(kind: ContentCacheKind, failure: Boolean = false): Long =
        copy.contentCachePolicy().freshMillis(kind, failure).coerceIn(0L, Long.MAX_VALUE / 1_000_000L) * 1_000_000L
    private fun useDiskCache(): Boolean = copy.contentCachePolicy().let { it.enabled && it.storeOnDisk }
    private val diagnostics = SourceDiagnostics()
    val sourceHealth = diagnostics.state
    private val builtinAdapters = bodySources.associateBy { it.info.id }
    private val copyInfo = BodySourceInfo("copy", "拷贝", "简中", "https://www.copy3000.com", "")
    private data class SourceSnapshot(val adapters: Map<String, BodySource>, val infos: List<BodySourceInfo>,
        val importedDigests: Map<String, String>)
    @Volatile private var sourceSnapshot = SourceSnapshot(builtinAdapters, listOf(copyInfo) + bodySources.map { it.info }, emptyMap())
    private val adapters: Map<String, BodySource> get() = sourceSnapshot.adapters
    val sources: List<BodySourceInfo> get() = sourceSnapshot.infos
    private data class SourceEligibility(val ids: Set<String>, val profiles: Map<String, Boolean>, val generation: Long,
        val registration: List<BodySourceRegistryEntry>? = null) {
        fun sharesProfile(workSourceId: String, sourceId: String): Boolean =
            profiles[workSourceId]?.let { it == profiles[sourceId] } == true
    }
    @Volatile private var sourceEligibility = SourceEligibility(sources.map { it.id }.toSet(),
        sources.associate { it.id to it.adult }, 0L)
    @Volatile private var sourceRegistry: BodySourceRegistry? = null
    private val rawCatalogs = LinkedHashMap<String, MangaDetail>()
    // Restored projections may be displayed, but only adapter-loaded directories can prove numbering.
    private val nativeCatalogIds = mutableSetOf<String>()
    private data class CatalogStamp(val generation: Long, val at: Long)
    private val catalogFetchedAt = LinkedHashMap<String, CatalogStamp>()
    private class CatalogGate(val mutex: Mutex = Mutex(), var users: Int = 0)
    private val catalogGates = mutableMapOf<String, CatalogGate>()
    private data class SearchKey(val source: String, val query: String?, val page: Int, val adult: Boolean,
        val target: SearchTarget? = null, val tags: List<MangaTag> = emptyList(),
        val feed: SourceBrowseRequest? = null, val options: List<String> = emptyList(),
        val network: String = DownloadRoutingStore.sourceRevision(source))
    private data class CachedSearch(val storedAt: Long, val generation: Long, val page: MangaPage)
    private class MissingCopySearchTag : Exception()
    private class TitleQuery(text: String) {
        val key = normalizedBodySourceTitle(text)
        val terms = (bodySourceSearchTerms(text) + titleFragments(text).take(3)).distinct()
    }
    private fun Exception.stopsSourceSearch(): Boolean = this is DownloadRouteException ||
        this is SourceException && (retryAfterSeconds > 0L || httpStatus in setOf(209, 210, 401, 403, 429))
    private val sourceSearchCache = LinkedHashMap<SearchKey, CachedSearch>()
    private class ListingRequest(val generation: Long, val result: Deferred<MangaPage>, var readers: Int = 0)
    private val listingRequests = mutableMapOf<SearchKey, ListingRequest>()
    private data class GenreSource(val adapter: BodySource, val info: BodySourceInfo, val route: String) {
        val key: String get() = "${info.id}:${info.revision}:${info.homeUrl}:$route"
    }
    private data class CachedGenres(val observedAt: Long, val tags: List<MangaTag>)
    private val genreCache = LinkedHashMap<String, CachedGenres>()
    private data class CachedChapterPages(val storedAtNanos: Long, val pages: List<Page>)
    private val pageCache = LinkedHashMap<String, CachedChapterPages>()
    private class ChapterPageRequest(val generation: Long, val result: Deferred<List<Page>>, var readers: Int = 0)
    // Only an identical chapter shares work; unrelated chapter/cover requests never share a stripe.
    private val pageRequests = mutableMapOf<String, ChapterPageRequest>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private data class RefreshRun(val eligibilityGeneration: Long, val job: Deferred<Unit>)
    private val refreshes = mutableMapOf<String, RefreshRun>()
    private val refreshedAt = mutableMapOf<String, Long>()
    @Volatile private var sourceCheckPreferences = SourceCheckPreferences()
    private var admittedSourceChecks = 0
    private class SourceCheckTicket(val workId: String)
    private val sourceCheckQueue = mutableListOf<SourceCheckTicket>()
    private var foregroundCheckWork: String? = null
    private val sourceCheckPulse = MutableStateFlow(0L)
    private val mutableSourceCheckActive = MutableStateFlow(0)
    val sourceCheckActive = mutableSourceCheckActive.asStateFlow()
    private val _catalogRevision = MutableStateFlow(0L)
    val catalogRevision = _catalogRevision.asStateFlow()
    private val _sourceErrors = MutableStateFlow<Map<String, Map<String, String>>>(emptyMap())
    val sourceErrors = _sourceErrors.asStateFlow()
    private val _sourceDiscovery = MutableStateFlow<Map<String, Map<String, SourceDiscoveryResult>>>(emptyMap())
    val sourceDiscovery = _sourceDiscovery.asStateFlow()
    private data class DiscoveryRun(val signature: String, val generation: Long,
        val eligibilityGeneration: Long, val configuration: String, val cacheEpoch: Long,
        val sourceIds: Set<String>, val job: Deferred<Unit>)
    private val discoveries = mutableMapOf<String, DiscoveryRun>()
    private data class DiscoveryIdentity(val work: Manga, val aliases: List<String>, val conflictingIds: Set<String>)
    private val discoveryIdentities = LinkedHashMap<String, DiscoveryIdentity>()
    private data class IdentityCatalogAttempt(val workId: String, val mangaId: String,
        val eligibilityGeneration: Long, val sourceGeneration: Long)
    private val identityCatalogAttempts = linkedSetOf<IdentityCatalogAttempt>()
    private val discoveryGenerations = mutableMapOf<String, Long>()
    private val discoveryCompleted = mutableMapOf<String, Pair<String, Long>>()
    private var discoveryCacheEpoch = 0L
    private val pageCacheGenerations = mutableMapOf<String, Long>()

    init {
        scope.launch {
            scriptImageEvents.collect { event ->
                if (sourceSnapshot.adapters.containsKey(event.sourceId)) diagnostics.imageResult(event.sourceId,
                    when (event.stage) { "decode" -> SourceStage.IMAGE_DECODE; "image" -> SourceStage.IMAGE_READ; else -> SourceStage.IMAGE_RESOLVE },
                    event.success, event.at)
            }
        }
    }

    /** Installed sources remain readable; this eligibility controls search and automatic matching. */
    fun enabledSources(adult: Boolean = false): Set<String> {
        val eligibility = sourceEligibility
        return eligibility.ids.filterTo(mutableSetOf()) { eligibility.profiles[it] == adult }
    }

    internal fun isAdultSource(sourceId: String): Boolean =
        sourceRegistry?.entries?.value?.firstOrNull { it.source.id == sourceId }?.adult
            ?: (sourceEligibility.profiles[sourceId] == true)

    internal fun sharesSourceProfile(workSourceId: String, sourceId: String): Boolean =
        sourceEligibility.let { registrationCurrent(it) && it.sharesProfile(workSourceId, sourceId) }

    internal fun canAssociateWorkSource(work: Manga, sourceId: String): Boolean {
        val eligibility = sourceEligibility
        return registrationCurrent(eligibility) && validWorkIdentity(work) && sourceId in eligibility.ids &&
            eligibility.sharesProfile(work.sourceId, sourceId)
    }

    internal fun canScheduleSourceCheck(work: Manga): Boolean =
        validWorkIdentity(work) && work.title.isNotBlank() && sources.any { it.id == work.sourceId } &&
            enabledSources(isAdultSource(work.sourceId)).isNotEmpty()

    internal fun confirmedLinkedWorks(work: Manga): List<Manga> = if (!validWorkIdentity(work)) emptyList()
        else profileLinks(work.id).filter { it.confirmedAt > 0L }.map { it.manga }

    private fun profileLinks(workId: String,
        eligibility: SourceEligibility = sourceEligibility): List<dev.mangaflow.storage.LinkedMangaSource> {
        if (!registrationCurrent(eligibility)) return emptyList()
        val primaryId = runCatching { SourceKeys.decodeManga(workId).sourceId }.getOrNull() ?: return emptyList()
        return unified.linkedSources(workId).filter { link ->
            validWorkIdentity(link.manga) && eligibility.sharesProfile(primaryId, link.manga.sourceId)
        }
    }

    private fun validWorkIdentity(work: Manga): Boolean =
        work.id.isNotBlank() && work.sourceUrl != dev.mangaflow.storage.DownloadStore.LOCAL_SOURCE_URL &&
            runCatching { SourceKeys.decodeManga(work.id) }.getOrNull()?.let {
                it.sourceId == work.sourceId && (work.sourceMangaId.isBlank() || work.sourceMangaId == it.mangaId)
            } == true

    fun sourceConfigurationKey(adult: Boolean? = null): String {
        val snapshot = sourceSnapshot
        val eligibility = sourceEligibility
        val value = if (adult == null) eligibility.profiles.entries.sortedBy { it.key }.joinToString("|") { (id, restricted) ->
            "$id:$restricted:${id in eligibility.ids}:${snapshot.importedDigests[id].orEmpty()}:" +
                (if (id in eligibility.ids) DownloadRoutingStore.sourceRevision(id) else "")
        } else eligibility.ids.filter { eligibility.profiles[it] == adult }.sorted().joinToString("|") { id ->
            "$id:${snapshot.importedDigests[id].orEmpty()}:${DownloadRoutingStore.sourceRevision(id)}"
        }
        return sha256(value.encodeToByteArray())
            .joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
    }

    fun replaceImportedSources(adapters: List<BodySource>) {
        require(adapters.size <= 64 && adapters.map { it.info.id }.distinct().size == adapters.size) { "导入源数量或身份无效。" }
        require(adapters.all { it is ScriptBodySource && it.info.id.matches(Regex("js_[a-f0-9]{36}")) &&
            it.info.id !in builtinAdapters && it.info.id != "copy" && it.info.id != "local" }) { "导入源不能覆盖内置来源。" }
        // Keep unchanged adapters: their opaque pagination belongs to the still-visible feed.
        val previous = sourceSnapshot.adapters
        val imported = adapters.associate { source ->
            val retained = (previous[source.info.id] as? ScriptBodySource)?.takeIf { it.digest == (source as ScriptBodySource).digest }
            source.info.id to (retained ?: source)
        }
        val digests = adapters.associate { it.info.id to (it as ScriptBodySource).digest }
        val next = SourceSnapshot(builtinAdapters + imported, listOf(copyInfo) + builtinAdapters.values.map { it.info } +
            adapters.map { it.info }, digests)
        val changed = synchronized(unifiedMangaRepositoryStateLock) {
            val old = sourceSnapshot
            if (old.importedDigests == digests) return
            val changed = (old.importedDigests.keys + digests.keys).filter {
                old.importedDigests[it] != digests[it]
            }.toSet()
            // Pair replacement with the content-generation fence before new calls can cache it.
            synchronized(unifiedMangaRepositoryStateLock) {
                sourceSnapshot = next
                changed.forEach { id ->
                    pageCacheGenerations[id] = (pageCacheGenerations[id] ?: 0L) + 1L
                    pageCache.keys.removeAll { it.startsWith("@source/$id/") }
                    val obsolete = pageRequests.filterKeys { it.startsWith("@source/$id/") }
                    obsolete.keys.forEach(pageRequests::remove)
                    obsolete.values.forEach { it.result.cancel() }
                }
            }
            applyEnabledSources(sourceEligibility.ids, sourceEligibility.profiles, sourceEligibility.registration,
                forceConfiguration = true)
            changed
        }
        synchronized(unifiedMangaRepositoryStateLock) { sourceSearchCache.keys.removeAll { it.source in changed } }
        synchronized(unifiedMangaRepositoryStateLock) {
            catalogFetchedAt.keys.removeAll { SourceKeys.decodeManga(it).sourceId in changed }
            nativeCatalogIds.removeAll { SourceKeys.decodeManga(it).sourceId in changed }
        }
        _catalogRevision.update { it + 1L }
    }

    internal fun bindSourceRegistry(registry: BodySourceRegistry) {
        sourceRegistry = registry
        setSourceAvailability(registry.entries.value)
    }

    internal fun setSourceAvailability(entries: List<BodySourceRegistryEntry>) = applyEnabledSources(
        entries.filter { it.enabled && !it.removed && it.isInstalled }.mapTo(mutableSetOf()) { it.source.id },
        entries.associate { it.source.id to it.adult }, entries,
        forceConfiguration = false,
    )

    private fun applyEnabledSources(ids: Set<String>, profiles: Map<String, Boolean>,
        registration: List<BodySourceRegistryEntry>?, forceConfiguration: Boolean) {
        synchronized(unifiedMangaRepositoryStateLock) {
            val registered = sources
            val next = ids.intersect(registered.mapTo(mutableSetOf()) { it.id })
            val nextProfiles = profiles + registered.associate { it.id to (it.adult || profiles[it.id] == true) }
            if (!forceConfiguration && sourceEligibility.ids == next && sourceEligibility.profiles == nextProfiles) {
                sourceEligibility = sourceEligibility.copy(registration = registration)
                return
            }
            sourceEligibility = SourceEligibility(next, nextProfiles, sourceEligibility.generation + 1L, registration)
            val obsolete = discoveries.values.toList()
            discoveries.keys.forEach { workId ->
                discoveryGenerations[workId] = (discoveryGenerations[workId] ?: 0L) + 1L
            }
            discoveries.clear()
            discoveryCacheEpoch += 1L
            discoveryCompleted.clear()
            discoveryIdentities.clear()
            identityCatalogAttempts.clear()
            _sourceDiscovery.value = emptyMap()
            obsolete.forEach { it.job.cancel() }
        }
        synchronized(unifiedMangaRepositoryStateLock) {
            val obsolete = refreshes.filterValues { it.eligibilityGeneration != sourceEligibility.generation }.toList()
            obsolete.forEach { (workId, run) ->
                refreshes.remove(workId)
                run.job.cancel()
            }
            refreshedAt.clear()
            _sourceErrors.value = emptyMap()
        }
        _catalogRevision.update { it + 1L }
    }

    private fun registrationCurrent(eligibility: SourceEligibility): Boolean =
        sourceRegistry?.let { it.entries.value === eligibility.registration } ?: true

    private fun ensureEligibility(expected: SourceEligibility, sourceId: String? = null) {
        val current = sourceEligibility
        if (!registrationCurrent(current) || current.generation != expected.generation ||
            sourceId != null && sourceId !in expected.ids)
            throw CancellationException("来源搜索配置已更改。")
    }

    override suspend fun discover(page: Int): MangaPage = copy.discover(page)
    override suspend fun search(query: String, page: Int): MangaPage = copy.search(query, page)
    suspend fun search(query: String, target: SearchTarget, selectedTags: List<MangaTag>, page: Int): MangaPage {
        val eligibility = sourceEligibility.takeIf { target == SearchTarget.TRANSLATION_GROUP }
        if (eligibility != null && "copy" !in eligibility.ids)
            throw SourceException("拷贝来源已停用，请先启用拷贝再搜索汉化组。")
        val result = copy.search(query, target, selectedTags, page)
        if (eligibility != null) ensureEligibility(eligibility, "copy")
        return result
    }

    internal fun sourceRequestAllowed(id: String, adult: Boolean): Boolean {
        val current = sourceEligibility
        return id in current.ids && current.profiles[id] == adult && registrationCurrent(current)
    }

    /** Join only identical requests. Hash collisions between unrelated providers must never
     * serialize their transports. A listener can time out without aborting another live reader. */
    private suspend fun listing(key: SearchKey, cacheTitle: Boolean = false, forceRefresh: Boolean = false,
        fetch: suspend () -> MangaPage): MangaPage {
        val source = key.source
        fun requireCurrent() {
            if (!sourceRequestAllowed(source, key.adult) || key.network != DownloadRoutingStore.sourceRevision(source))
                throw SourceException("来源设置已经变化，请刷新列表。")
        }
        currentCoroutineContext().ensureActive()
        requireCurrent()
        val request = synchronized(unifiedMangaRepositoryStateLock) {
            val generation = pageCacheGenerations[source] ?: 0L
            if (cacheTitle && !forceRefresh) sourceSearchCache[key]?.takeIf {
                it.generation == generation && repositoryNanoTime() - it.storedAt in
                    0L until freshNanos(ContentCacheKind.SEARCH, it.page.items.isEmpty())
            }?.let { return it.page }
            val shared = listingRequests[key]?.takeIf {
                it.generation == generation && !it.result.isCompleted && !it.result.isCancelled
            } ?: ListingRequest(generation, scope.async(start = CoroutineStart.LAZY) {
                requireCurrent()
                val result = fetch()
                val owner = currentCoroutineContext()
                owner.ensureActive()
                requireCurrent()
                synchronized(unifiedMangaRepositoryStateLock) {
                    owner.ensureActive()
                    if ((pageCacheGenerations[source] ?: 0L) != generation)
                        throw SourceException("来源已更新，请刷新列表。")
                    if (cacheTitle && listingRequests[key]?.result === owner[Job]) {
                        sourceSearchCache.remove(key)
                        if (result.items.size <= MAX_SEARCH_CACHE_HITS)
                            sourceSearchCache[key] = CachedSearch(repositoryNanoTime(), generation, result)
                        while (sourceSearchCache.size > MAX_SEARCH_CACHE_PAGES ||
                            sourceSearchCache.values.sumOf { it.page.items.size } > MAX_SEARCH_CACHE_HITS)
                            sourceSearchCache.remove(sourceSearchCache.keys.first())
                    }
                }
                result
            }).also { listingRequests[key] = it }
            shared.readers++
            shared
        }
        try {
            request.result.start()
            val result = request.result.await()
            requireCurrent()
            return result
        } finally {
            synchronized(unifiedMangaRepositoryStateLock) {
                request.readers--
                if (request.readers == 0) {
                    if (listingRequests[key] === request) listingRequests.remove(key)
                    if (!request.result.isCompleted) request.result.cancel()
                }
            }
        }
    }

    suspend fun searchSource(sourceId: String, query: String, page: Int = 0, forceRefresh: Boolean = false,
        adult: Boolean = isAdultSource(sourceId)): MangaPage {
        val text = query.trim()
        return listing(SearchKey(sourceId, text, page, adult), cacheTitle = true, forceRefresh = forceRefresh) {
            diagnostics.track(sourceId, SourceStage.SEARCH) {
                if (sourceId == "copy") copy.search(text, page) else adapter(sourceId).search(text, page)
            }
        }
    }

    /** Explicit private-source browsing does not add the adapter to global search/matching. */
    suspend fun browseSource(sourceId: String, page: Int = 0, request: SourceBrowseRequest? = null,
        adult: Boolean = isAdultSource(sourceId)): MangaPage {
        require(page in 0..100_000) { "页码无效。" }
        val feed = request?.copy(page = page, options = request.options.toList())
        return listing(SearchKey(sourceId, null, page, adult, feed = feed)) {
            diagnostics.track(sourceId, SourceStage.CATALOGUE) {
                if (sourceId == "copy") copy.discover(page)
                else if (feed == null) adapter(sourceId).discover(page) else adapter(sourceId).browse(feed)
            }
        }
    }

    suspend fun sourceCapabilities(id: String): SourceCapabilities = if (id == "copy") SourceCapabilities() else adapter(id).capabilities()

    /** The reviewed web destinations carry no app session or script runtime authority. */
    internal fun reviewedProfileBrowserAccount(source: BodySourceInfo): SourceBrowserAccount? {
        val eligibility = sourceEligibility
        if (source.id !in eligibility.ids || eligibility.profiles[source.id] != true || !registrationCurrent(eligibility))
            return null
        val installed = sourceSnapshot.adapters[source.id] as? ScriptBodySource ?: return null
        if (installed.info.revision != source.revision) return null
        val account = installed.reviewedBrowserAccount() ?: return null
        return account.takeIf {
            sourceEligibility === eligibility && registrationCurrent(eligibility) &&
                sourceSnapshot.adapters[source.id] === installed
        }
    }
    suspend fun sourceFeeds(id: String): List<SourceFeed> = if (id == "copy") emptyList() else adapter(id).feeds()
    suspend fun primarySourceFeed(id: String, kind: SourceFeedKind): SourceFeed? =
        if (id == "copy") null else adapter(id).primaryFeed(kind)
    suspend fun sourceFeedFilters(id: String, feedId: String): List<SourceFilter> = if (id == "copy") emptyList() else adapter(id).feedFilters(feedId)
    suspend fun sourceSearchFilters(id: String): List<SourceFilter> = if (id == "copy") emptyList() else adapter(id).searchFilters()
    suspend fun sourceHotTags(id: String): List<String> = if (id == "copy") emptyList() else adapter(id).hotTags()

    private fun genreSources(eligibility: SourceEligibility): List<GenreSource> = adapters.values.mapNotNull { source ->
        if (!source.supportsNativeGenres) return@mapNotNull null
        val info = source.info
        if (eligibility.profiles[info.id] != false || info.id !in eligibility.ids) null
        else GenreSource(source, info, DownloadRoutingStore.sourceRevision(info.id))
    }.sortedBy { it.info.id }

    fun ordinaryGenreScope(): String {
        val current = sourceEligibility
        return genreSources(current).joinToString("|", prefix = "ordinary-genres:v1:copy=${"copy" in current.ids}|") { it.key }
    }

    /** Read only declared genre directories, once per active provider and route, without browsing works. */
    suspend fun ordinarySearchGenres(forceRefresh: Boolean = false): MangaGenreDirectory = supervisorScope {
        val eligibility = sourceEligibility
        val scope = ordinaryGenreScope()
        fun ensureCurrent(sourceId: String? = null) {
            ensureEligibility(eligibility, sourceId)
            if (scope != ordinaryGenreScope()) throw CancellationException("漫画类型目录的来源或线路已更改。")
        }
        val directoryGate = DiscoveryRequestGate()
        val runtime = copy.networkRuntime()
        val results = genreSources(eligibility).map { source -> async {
            val sourceId = source.info.id
            ensureCurrent(sourceId)
            val key = source.key
            val cached = if (copy.contentCachePolicy().enabled)
                synchronized(unifiedMangaRepositoryStateLock) { genreCache[key] } else null
            if (!forceRefresh && cached != null &&
                repositoryNanoTime() - cached.observedAt in 0 until freshNanos(ContentCacheKind.DISCOVERY)) {
                return@async Triple(sourceId, cached.tags, null)
            }
            try {
                val choices = directoryGate.read(runtime.mangaSearchParallelism) {
                    ensureCurrent(sourceId)
                    withTimeoutOrNull(runtime.mangaGenreReadSeconds.toLong() * 1_000L) {
                        diagnostics.track(sourceId, SourceStage.CATALOGUE) { source.adapter.genreDirectory() }
                    }
                } ?: throw SourceException("读取类型目录超时，请重试。")
                val tags = choices.asSequence().filter { it.id.isNotBlank() && it.title.isNotBlank() }
                    .distinctBy(SourceChoice::id).take(1_000).map { mangaGenreTag(sourceId, it.id, it.title) }.toList()
                ensureCurrent(sourceId)
                if (copy.contentCachePolicy().enabled) synchronized(unifiedMangaRepositoryStateLock) {
                    genreCache.remove(key)
                    genreCache[key] = CachedGenres(repositoryNanoTime(), tags)
                    while (genreCache.size > 12) genreCache.remove(genreCache.keys.first())
                }
                Triple(sourceId, tags, null)
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                Triple(sourceId, cached?.tags.orEmpty(), failure.message ?: "类型目录暂时无法读取。")
            }
        } }.map { it.await() }
        ensureCurrent()
        MangaGenreDirectory(results.flatMap { it.second }, results.mapNotNull { (id, _, error) -> error?.let { id to it } }.toMap())
    }

    suspend fun sourceTargetSearch(id: String, query: String, target: SearchTarget, page: Int,
        adult: Boolean = isAdultSource(id)): MangaPage =
        if (target == SearchTarget.TRANSLATION_GROUP) throw SourceException("汉化组仅支持拷贝专用检索。")
        else listing(SearchKey(id, query, page, adult, target = target)) {
            require(id != "copy") { "请走拷贝专用检索接口。" }
            diagnostics.track(id, SourceStage.SEARCH) { adapter(id).searchTarget(query, target, page) }
        }
    suspend fun sourceFilteredSearch(id: String, query: String, page: Int, options: List<String>,
        forceRefresh: Boolean = false, adult: Boolean = isAdultSource(id)): MangaPage =
        if (options.isEmpty()) searchSource(id, query, page, forceRefresh, adult)
        else listing(SearchKey(id, query, page, adult, options = options.toList())) {
            diagnostics.track(id, SourceStage.SEARCH) { adapter(id).searchFiltered(query, page, options) }
        }
    suspend fun sourceSettings(id: String): List<SourceSetting> = if (id == "copy") emptyList() else adapter(id).settings()
    suspend fun saveSourceSetting(id: String, key: String, value: String) { adapter(id).saveSetting(key, value); invalidatePageCache(id) }
    // Serialize local session receipts and user-initiated changes for the same source.
    // Some providers do not expose account ids, even after replacing the credential.
    private class AccountGate {
        val lock = Mutex()
        val revisions = mutableMapOf<String, Long>()
    }
    private val accountGates = List(16) { AccountGate() }
    private fun accountGate(id: String): AccountGate = accountGates[id.hashCode() and 15]

    suspend fun sourceAccountState(id: String): SourceAccountState {
        val gate = accountGate(id)
        return gate.lock.withLock {
            val current = adapter(id)
            val receipt = current.accountState()
            if (current !== adapter(id)) throw SourceException("来源已更新，请重新打开账号设置。")
            receipt.copy(revision = gate.revisions[id] ?: 0L)
        }
    }
    suspend fun sourceLogin(id: String, user: String, password: String) = diagnostics.track(id, SourceStage.ACCOUNT) {
        commitSourceAccountChange(id) { adapter(id).login(user, password) }
        Unit
    }
    /** Account creation does not sign in, change stored credentials or clear anonymous caches. */
    suspend fun sourceRegister(id: String, request: dev.mangaflow.data.sources.SourceRegistrationRequest) =
        diagnostics.track(id, SourceStage.ACCOUNT) { adapter(id).register(request) }
    suspend fun sourceLoginCookies(id: String, values: List<String>) = diagnostics.track(id, SourceStage.ACCOUNT) {
        commitSourceAccountChange(id) { adapter(id).loginWithCookies(values) }
        Unit
    }
    internal suspend fun sourceWebsiteLogin(source: BodySourceInfo, account: SourceBrowserAccount,
        routeRevision: String, values: List<String>): SourceAccountState = diagnostics.track(source.id, SourceStage.ACCOUNT) {
        val signedInSource = adapter(source.id) as? ScriptBodySource
            ?: throw SourceException("该来源已变化，请重新打开官网登录。")
        fun ownsAttempt() = sourceSnapshot.adapters[source.id] === signedInSource &&
            reviewedProfileBrowserAccount(source) == account &&
            DownloadRoutingStore.sourceRevision(source.id) == routeRevision &&
            runCatching { DownloadRoutingStore.activeSourceSnapshot(source.id).mode == DownloadRouteMode.SYSTEM }
                .getOrDefault(false)
        if (!ownsAttempt()) throw SourceException("来源或网络设置已变化，请重新打开官网登录。")
        val revision = commitSourceAccountChange(source.id) {
            if (!ownsAttempt()) throw SourceException("来源或网络设置已变化，请重新打开官网登录。")
            signedInSource.loginFromOfficialWebsite(account, values, ::ownsAttempt)
        }
        if (!ownsAttempt()) throw CancellationException("来源或登录网络已变化。")
        SourceAccountState(signedIn = true, revision = revision)
    }

    internal class AccountUpdated : IllegalStateException("来源或账号已变化，请重新确认。")
    suspend fun sourceLogout(source: BodySourceInfo, expected: SourceAccountState) =
        diagnostics.track(source.id, SourceStage.ACCOUNT) {
            val id = source.id
            commitSourceAccountChange(id) {
                val current = adapter(id)
                val revision = accountGate(id).revisions[id] ?: 0L
                if (revision != expected.revision || sources.none { it.id == id && it.revision == source.revision } ||
                    current.accountState().copy(revision = revision) != expected || adapter(id) !== current) {
                    throw AccountUpdated()
                }
                current.logout()
            }
            Unit
        }

    private suspend fun commitSourceAccountChange(id: String, action: suspend () -> Unit): Long {
        val gate = accountGate(id)
        return gate.lock.withLock {
            val next = (gate.revisions[id] ?: 0L) + 1L
            // The adapter can have committed a credential even on cancellation or a
            // subsequent cleanup error. Invalidate earlier confirmations in all cases.
            try { changeAndInvalidate(id, action) }
            finally { gate.revisions[id] = next }
            next
        }
    }

    private suspend fun changeAndInvalidate(id: String, action: suspend () -> Unit) {
        try { action() }
        catch (committed: SourceAccountCleanupException) {
            try { invalidatePageCache(id) }
            catch (cancel: CancellationException) {
                cancel.addSuppressed(committed)
                throw cancel
            }
            catch (cleanup: Exception) { if (cleanup !== committed) committed.addSuppressed(cleanup) }
            throw committed
        }
        invalidatePageCache(id)
    }
    suspend fun sourceFavoriteFolders(id: String): List<SourceFavoriteFolder> = diagnostics.track(id, SourceStage.FAVORITES) {
        adapter(id).favoriteFolders()
    }
    suspend fun sourceFavorites(id: String, folder: String, page: Int): MangaPage = diagnostics.track(id, SourceStage.FAVORITES) {
        adapter(id).favorites(folder, page)
    }
    suspend fun sourceSetFavorite(id: String, mangaId: String, folder: String, favorite: Boolean,
        expectedAccount: String? = null) = diagnostics.track(id, SourceStage.FAVORITES) {
        val ref = SourceKeys.decodeManga(mangaId)
        require(ref.sourceId == id) { "作品和站点收藏来源不一致。" }
        val source = adapter(id)
        if (expectedAccount == null) source.setFavorite(ref.mangaId, folder, favorite)
        else source.setFavoriteForAccount(ref.mangaId, folder, favorite, expectedAccount)
    }
    suspend fun sourceComments(id: String, mangaId: String, page: Int): SourceCommentPage = diagnostics.track(id, SourceStage.COMMENTS) {
        val ref = SourceKeys.decodeManga(mangaId)
        require(ref.sourceId == id) { "作品和评论来源不一致。" }
        adapter(id).comments(ref.mangaId, page)
    }
    suspend fun sourceCommentReplies(id: String, mangaId: String, parentId: String, page: Int): SourceCommentPage =
        diagnostics.track(id, SourceStage.COMMENTS) {
            val ref = SourceKeys.decodeManga(mangaId)
            require(ref.sourceId == id) { "作品和评论来源不一致。" }
            adapter(id).commentReplies(ref.mangaId, parentId, page)
        }
    /** Explicit user action; no scheduler, automatic availability probe or account retry. */
    internal fun sourceProbeIdentity(id: String): String = if (id == "copy") "anonymous-catalogue"
        else (adapter(id) as? dev.mangaflow.data.sources.BodySourceProbeIdentity)?.connectionProbeIdentity().orEmpty()

    /** Script preferences and authenticated native clients share mutable sessions; keep their lanes serialized. */
    internal fun sourceProbeParallelRoutes(id: String): Boolean = !id.startsWith("js_") && id !in setOf("picacg", "jmcomic")

    suspend fun sourceProbe(id: String, route: DownloadRouteSnapshot? = null) {
        check(sourceProbeObserved(id, route)) { "来源仅返回了缓存目录，尚未验证真实响应。" }
    }

    internal suspend fun sourceProbeObserved(id: String, route: DownloadRouteSnapshot? = null): Boolean {
        require(sources.any { it.id == id }) { "这个漫画源尚未安装。" }
        val selected = (route ?: DownloadRoutingStore.activeSourceSnapshot(id)).checked()
        val client = NetworkClient(route = selected, observeRelayTraffic = false)
        val observed = kotlinx.coroutines.flow.MutableStateFlow(false)
        try {
            withContext(Dispatchers.IO + ChapterDownloadTransport(selected, client, connectionCheck = true,
                onProbeResponse = { observed.value = true })) {
                diagnostics.track(id, SourceStage.CATALOGUE) {
                    if (id == "copy") copy.discover(0)
                    else {
                        val installed = adapter(id)
                        val isolated = if (installed is ScriptBodySource) installed.forDownload() else installed
                        isolated.discover(0)
                    }
                }
            }
            return observed.value
        } finally { client.close() }
    }

    /** Each callback is an immutable cumulative snapshot of this requested batch only. */
    suspend fun searchAll(query: String, pages: Map<String, Int>? = null, forceRefresh: Boolean = false,
        target: SearchTarget = SearchTarget.TITLE, selectedTags: List<MangaTag> = emptyList(),
        revalidateThrough: Int = 0, titleVariants: Map<String, Int> = emptyMap(),
        onUpdate: (FederatedSearchPage) -> Unit = {}): FederatedSearchPage {
        val window = FederatedSearchWindow(0, 0, "", pages?.keys)
        return try {
            searchAllWithRetries(window, query, pages, forceRefresh, target, selectedTags,
                revalidateThrough, titleVariants, onUpdate)
        } finally { window.close() }
    }

    internal suspend fun searchAllWithRetries(window: FederatedSearchWindow, query: String, pages: Map<String, Int>?,
        forceRefresh: Boolean, target: SearchTarget, selectedTags: List<MangaTag>,
        revalidateThrough: Int, titleVariants: Map<String, Int>,
        onUpdate: (FederatedSearchPage) -> Unit): FederatedSearchPage = withContext(Dispatchers.IO) {
        if (target == SearchTarget.TRANSLATION_GROUP)
            throw SourceException("汉化组仅支持拷贝专用检索。")
        val text = query.trim()
        val tags = selectedTags.distinctBy(MangaTag::path).take(12)
        require(text.length in 1..120 || text.isEmpty() && tags.isNotEmpty()) {
            "请输入 1–120 个字的搜索内容或选择标签。"
        }
        val eligibility = sourceEligibility
        // This is a *query boundary*, not a UI-only hide rule. Adult sources cannot
        // receive ordinary queries even when the user enabled both source groups.
        val ordinary = sources.filter { eligibility.profiles[it.id] == false }.associateBy(BodySourceInfo::id)
        val allowed = eligibility.ids.intersect(ordinary.keys)
        if (allowed.isEmpty()) throw SourceException("普通漫画区没有已启用的来源")
        val requested = (pages?.toMap() ?: ordinary.keys.associateWith { 0 }).filterKeys { it in allowed }
        val infos = ordinary
        val states = LinkedHashMap<String, FederatedSearchSource>()
        requested.forEach { (id, _) ->
            states[id] = FederatedSearchSource(id, infos[id]?.name ?: sourceDisplayName(id), loading = true)
        }
        val hits = LinkedHashMap<Pair<String, String>, Manga>()
        val rounds = mutableMapOf<String, Int>()
        fun snapshot() = FederatedSearchPage(hits.values.toList(), states.toMap(), rounds.values.maxOrNull() ?: 0)
        ensureEligibility(eligibility)
        onUpdate(snapshot())
        // Unicode folding/transliteration are query work, not per-adapter work.
        val title = if (target == SearchTarget.TITLE && tags.isEmpty())
            TitleQuery(text) else null
        // Different sources start independently by default; an optional user budget queues requests without dropping providers.
        val runtime = copy.networkRuntime()
        val searchGate = DiscoveryRequestGate()
        kotlinx.coroutines.coroutineScope {
            var running = 0
            fun start(sourceId: String, initialPage: Int, refresh: Boolean, attempt: Int = 0) {
                running++
                launch {
                    var page = initialPage
                    // Belongs to this search, never to a mutable repository-wide last request.
                    var variant = if (initialPage > 0) titleVariants[sourceId] ?: 0 else 0
                    var round = 0
                    val found = LinkedHashMap<Pair<String, String>, Manga>()
                    val state = try {
                        require(sourceId in infos && !infos.getValue(sourceId).adult) {
                            "普通漫画检索禁止访问成人来源。"
                        }
                        require(page >= 0) { "搜索分页无效。" }
                        // Each provider follows only its own cursor. A slow first page on one
                        // site must not stall the next page of every other site.
                        var next: Int?
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            ensureEligibility(eligibility, sourceId)
                            val cursor = page
                            val result = searchGate.read(runtime.mangaSearchParallelism) {
                                ensureEligibility(eligibility, sourceId)
                                withTimeout(runtime.mangaSearchPageReadSeconds.toLong() * 1_000L) {
                                    if (title != null) {
                                        if (cursor == 0) firstTitlePage(sourceId, title, refresh) { variant = it }
                                        else searchSource(sourceId, title.terms.getOrNull(variant)
                                            ?: throw SourceException("搜索条件已变化，请重新搜索。"),
                                            cursor, forceRefresh = refresh, adult = false)
                                    } else listing(SearchKey(sourceId, text, cursor, adult = false, target = target, tags = tags)) {
                                        searchSourceFields(sourceId, text, cursor, target, tags)
                                    }
                                }
                            }
                            next = if (result.hasMore) result.nextPage ?: (cursor + 1) else null
                            require(next == null || next > cursor) { "该来源没有返回有效的下一页。" }
                            val batch = result.items.associateBy(::federatedMangaIdentity)
                            require(batch.all { (key, work) -> key.first == sourceId && work.sourceId == sourceId }) {
                                "作品与当前来源不一致。"
                            }
                            found.putAll(batch)
                            if (next == null || round >= revalidateThrough) break
                            page = next
                            round++
                        }
                        FederatedSearchSource(sourceId, infos.getValue(sourceId).name,
                            hasMore = next != null, nextPage = next, titleVariant = variant)
                    } catch (cancel: CancellationException) {
                        currentCoroutineContext().ensureActive()
                        FederatedSearchSource(sourceId, infos[sourceId]?.name ?: sourceDisplayName(sourceId),
                            error = if (cancel is kotlinx.coroutines.TimeoutCancellationException) "该来源搜索超时，请重试。"
                                else "该来源搜索已中断，请重试。", failedPage = page,
                            titleVariant = variant, replayRange = revalidateThrough > 0)
                    } catch (failure: Exception) {
                        FederatedSearchSource(sourceId, infos[sourceId]?.name ?: sourceDisplayName(sourceId),
                            error = if (failure is MissingCopySearchTag) "拷贝未收录所选标签，请调整标签或查看其他来源。"
                                else searchFailureMessage(failure), failedPage = page,
                            titleVariant = variant, replayRange = revalidateThrough > 0)
                    }
                    currentCoroutineContext().ensureActive()
                    window.events.send(FederatedSearchWindow.Event.Finished(state.copy(retryAttempt = attempt), found, round))
                }
            }
            requested.forEach { (id, page) -> start(id, page, forceRefresh) }
            // Status, hits and retries share one collector. Other sources retain their cursor,
            // page order and in-flight work when a failed source starts again.
            while (running > 0 || !window.closeIfIdle()) {
                when (val event = window.events.receive()) {
                    is FederatedSearchWindow.Event.Finished -> {
                        running--
                        val id = event.source.sourceId
                        ensureEligibility(eligibility, id)
                        rounds[id] = event.round
                        hits.putAll(event.hits)
                        states[id] = event.source
                        // Never publish idle before closing the retry gate. A queued retry
                        // must not be superseded by automatic pagination.
                        if (running > 0) onUpdate(snapshot())
                    }
                    is FederatedSearchWindow.Event.Retry -> {
                        val previous = event.failure
                        val id = previous.sourceId
                        val initial = requested[id]
                        if (states[id] === previous && previous.error != null && !previous.loading && initial != null) {
                            ensureEligibility(eligibility, id)
                            // Rebuild this exact range, including the original title spelling
                            // and cursor on a failed append. Never mix two partial replays.
                            hits.keys.removeAll { it.first == id }
                            rounds.remove(id)
                            states[id] = previous.copy(loading = true, error = null, failedPage = null)
                            onUpdate(snapshot())
                            start(id, initial, refresh = true, attempt = previous.retryAttempt + 1)
                        }
                        window.consumed(id)
                    }
                }
            }
        }
        ensureEligibility(eligibility)
        snapshot().also { if (requested.isNotEmpty()) onUpdate(it) }
    }

    private suspend fun searchSourceFields(sourceId: String, query: String, page: Int,
        target: SearchTarget, selectedTags: List<MangaTag>): MangaPage {
        if (sourceId == "copy") {
            // Tags from another source carry only a display name, never its foreign path.
            val mapped = selectedTags.map { tag ->
                val boundPath = tag.providerPaths["copy"]
                if (boundPath != null) tag.copy(path = boundPath)
                else if (tag.path.startsWith("label:")) copyTagForName(tag.name)
                else tag.takeIf { it.path.isNotBlank() }
            }
            if (target == SearchTarget.TAG && mapped.any { it == null }) {
                throw MissingCopySearchTag()
            }
            val copyTags = mapped.filterNotNull().distinctBy(MangaTag::path)
            if (target == SearchTarget.TAG && copyTags.isEmpty()) {
                val mapped = copyTagForName(query)
                if (mapped != null) return copy.search("", SearchTarget.TAG, listOf(mapped), page)
                throw MissingCopySearchTag()
            }
            return copy.search(query, target, copyTags, page)
        }
        val term = if (target == SearchTarget.TAG)
            selectedTags.firstOrNull()?.name?.trim().orEmpty().ifBlank { query }
        else query
        val adapter = adapter(sourceId)
        val paths = selectedTags.mapNotNull { it.providerPaths[sourceId] }
        if (target == SearchTarget.TAG && adapter.supportsNativeGenres &&
            paths.isNotEmpty() && paths.size == selectedTags.size) {
            val result = adapter.searchGenres(paths, page)
            return result.copy(items = result.items.filter { manga -> paths.all { it in manga.tagPaths.values } })
        }
        val result = adapter.searchTarget(term, target, page)
        if (selectedTags.isEmpty()) return result
        val required = selectedTags.map { tag ->
            (tag.aliases + tag.name).map(::normalizedBodySourceTitle).filter(String::isNotBlank).toSet()
        }.filter { it.isNotEmpty() }
        return result.copy(items = result.items.filter { manga ->
            val actual = (manga.tags + manga.tagPaths.keys)
                .map(::normalizedBodySourceTitle).toSet()
            required.all { group -> group.any(actual::contains) }
        })
    }

    private suspend fun firstTitlePage(sourceId: String, spelling: TitleQuery, forceRefresh: Boolean,
        chooseVariant: (Int) -> Unit): MangaPage {
        val titleKey = spelling.key
        var chosen: Pair<String, MangaPage>? = null
        var empty: MangaPage? = null
        var emptyWithNext: Pair<String, MangaPage>? = null
        var failure: Exception? = null
        for ((index, term) in spelling.terms.withIndex()) {
            currentCoroutineContext().ensureActive()
            val result = try {
                withTimeoutOrNull(copy.networkRuntime().let { runtime ->
                    (if (index == 0) runtime.mangaTitleReadSeconds else runtime.mangaAliasReadSeconds).toLong() * 1_000L
                }) {
                    searchSource(sourceId, term, 0, forceRefresh = forceRefresh, adult = false)
                } ?: throw SourceException("该来源搜索超时，请重试。")
            } catch (cancel: CancellationException) {
                if (cancel !is kotlinx.coroutines.TimeoutCancellationException) throw cancel
                currentCoroutineContext().ensureActive()
                failure = cancel
                continue
            } catch (error: Exception) {
                if (error.stopsSourceSearch()) {
                    if (chosen == null) throw error
                    break
                }
                failure = error
                continue
            }
            if (result.items.isEmpty()) {
                // A source may advertise another page before yielding its first work.
                if (result.hasMore && emptyWithNext == null) emptyWithNext = term to result
                empty = result
                continue
            }
            val exact = titleKey.isNotBlank() && result.items.any { manga ->
                normalizedBodySourceTitle(manga.title) == titleKey ||
                    manga.alternativeTitles.any { normalizedBodySourceTitle(it) == titleKey }
            }
            if (exact) {
                chosen = term to result.copy(items = (result.items + chosen?.second?.items.orEmpty())
                    .distinctBy(::federatedMangaIdentity))
                break
            }
            // A split title can hit different catalogues. Preserve one real page cursor
            // and fold in the other first pages without changing work identity.
            val preferred = chosen
            chosen = if (preferred == null) term to result else preferred.first to preferred.second.copy(
                items = (preferred.second.items + result.items).distinctBy(::federatedMangaIdentity))
        }
        val match = chosen ?: emptyWithNext ?: run {
            empty?.let { return it }
            failure?.let { throw it }
            return MangaPage(emptyList(), false)
        }
        chooseVariant(spelling.terms.indexOf(match.first))
        return match.second
    }

    fun configureSourceChecks(preferences: SourceCheckPreferences) {
        require(preferences.concurrency > 0 && preferences.timeoutSeconds > 0 &&
            preferences.intervalMinutes > 0 && preferences.retries >= 0)
        synchronized(unifiedMangaRepositoryStateLock) {
            sourceCheckPreferences = preferences
            sourceCheckPulse.value += 1L
        }
    }

    /** A restored library cannot inherit automatic writes from a pre-restore source batch. */
    fun invalidateSourceChecks() {
        synchronized(unifiedMangaRepositoryStateLock) {
            discoveryCacheEpoch++
            discoveries.values.toList().forEach { it.job.cancel() }
            discoveries.clear()
            discoveryCompleted.clear()
            discoveryIdentities.clear()
            identityCatalogAttempts.clear()
            refreshes.values.toList().forEach { it.job.cancel() }
            refreshes.clear()
            refreshedAt.clear()
            _sourceDiscovery.value = emptyMap()
            _sourceErrors.value = emptyMap()
        }
    }

    /** The work being opened takes the next available slot ahead of scheduled library
     * checks. Preserve the user's ceiling, FIFO within a priority, and admitted requests. */
    private suspend fun <T> withSourceCheckSlot(workId: String, block: suspend () -> T): T {
        val ticket = SourceCheckTicket(workId)
        var admitted = false
        synchronized(unifiedMangaRepositoryStateLock) { sourceCheckQueue += ticket }
        try {
            while (!admitted) {
                currentCoroutineContext().ensureActive()
                val pulse = sourceCheckPulse.value
                synchronized(unifiedMangaRepositoryStateLock) {
                    if (admittedSourceChecks < sourceCheckPreferences.concurrency) {
                        val next = sourceCheckQueue.firstOrNull { it.workId == foregroundCheckWork }
                            ?: sourceCheckQueue.firstOrNull()
                        if (next === ticket) {
                            sourceCheckQueue.remove(ticket)
                            admitted = true
                            admittedSourceChecks++
                            mutableSourceCheckActive.value = admittedSourceChecks
                            if (sourceCheckQueue.isNotEmpty() && admittedSourceChecks < sourceCheckPreferences.concurrency)
                                sourceCheckPulse.value++
                        }
                    }
                }
                if (!admitted) sourceCheckPulse.first { it != pulse }
            }
            currentCoroutineContext().ensureActive()
            return block()
        } finally {
            synchronized(unifiedMangaRepositoryStateLock) {
                if (admitted) admittedSourceChecks-- else sourceCheckQueue.remove(ticket)
                mutableSourceCheckActive.value = admittedSourceChecks
                sourceCheckPulse.value += 1L
            }
        }
    }

    /** Start independent source discovery; the existing work and readable directory stay visible. */
    fun discoverSources(work: Manga, aliases: List<String> = emptyList(), force: Boolean = false,
        conflictingIds: Set<String> = emptySet()): Unit {
        startDiscovery(work, aliases, force, conflictingIds, cachedOnly = false)
    }

    /** The OS/app scheduler awaits this same owner; it never launches an unobserved second scan. */
    suspend fun checkSources(work: Manga, aliases: List<String> = emptyList(), force: Boolean = true,
        failedOnly: Boolean = false, includePrimary: Boolean = true) {
        startDiscovery(work, aliases, force, emptySet(), cachedOnly = false,
            failedOnly = failedOnly, includePrimary = includePrimary, preserveIdentity = true)?.await()
    }

    fun retryFailedSources(work: Manga, aliases: List<String> = emptyList(),
        conflictingIds: Set<String> = emptySet(), sourceId: String? = null,
        failedSourceIds: Set<String> = emptySet()) {
        startDiscovery(work, aliases, true, conflictingIds, cachedOnly = false,
            failedOnly = true, includePrimary = true, onlySourceId = sourceId, failedSourceIds = failedSourceIds)
    }

    /** A READY identity callback only reconsiders retained candidates, never searches every source again. */
    fun reconsiderSourceCandidates(work: Manga, aliases: List<String> = emptyList(),
        conflictingIds: Set<String> = emptySet()) =
        startDiscovery(work, aliases, false, conflictingIds, cachedOnly = true)

    private fun discoverySignature(identity: DiscoveryIdentity): String {
        val work = identity.work
        val baseline = loadedSourceDetail(work.id) ?: if (work.sourceId == "copy") copy.cachedDetail(work.id) else null
        return SourceDiscoveryIdentity.signature(work, identity.aliases, baseline) +
            "\u0000" + identity.conflictingIds.sorted().joinToString("|") + "\u0000" + sourceConfigurationKey()
    }

    private fun startDiscovery(work: Manga, aliases: List<String>, force: Boolean,
        conflictingIds: Set<String>, cachedOnly: Boolean, failedOnly: Boolean = false,
        includePrimary: Boolean = false, onlySourceId: String? = null,
        preserveIdentity: Boolean = false, failedSourceIds: Set<String> = emptySet(),
        onlySourceIds: Set<String>? = null): Deferred<Unit>? {
        if (!validWorkIdentity(work) || work.title.isBlank()) return null
        reconcileSourceDiscovery(work.id)
        var identity = DiscoveryIdentity(work, (work.alternativeTitles + aliases).distinct(), conflictingIds)
        var signature = discoverySignature(identity)
        synchronized(unifiedMangaRepositoryStateLock) {
            val eligibility = sourceEligibility
            if (!registrationCurrent(eligibility) || eligibility.ids.isEmpty()) return null
            if (!preserveIdentity && !cachedOnly && foregroundCheckWork != work.id) {
                foregroundCheckWork = work.id
                sourceCheckPulse.value++
            }
            if (preserveIdentity) discoveryIdentities[work.id]?.let { known ->
                identity = known
                signature = discoverySignature(known)
            }
            // Late metadata joins this foreground generation; it must not restart source requests.
            discoveryIdentities[work.id] = identity
            if (force) identityCatalogAttempts.removeAll { it.workId == work.id }
            while (discoveryIdentities.size > 64) discoveryIdentities.remove(discoveryIdentities.keys.first())
            if (cachedOnly && discoveries[work.id] == null && discoveryCompleted[work.id]?.first == signature) return null
            if (cachedOnly && _sourceDiscovery.value[work.id].isNullOrEmpty()) return null
            val active = discoveries[work.id]
            val live = active?.takeIf { it.job.isActive && it.configuration == sourceConfigurationKey() &&
                it.cacheEpoch == discoveryCacheEpoch }
            if (cachedOnly && live != null) return live.job
            val completed = discoveryCompleted[work.id]
            val previous = _sourceDiscovery.value[work.id].orEmpty()
            val now = wallTimeMillis()
            val targets = sources.filter { info ->
                info.id in eligibility.ids && eligibility.sharesProfile(work.sourceId, info.id) &&
                    (previous[info.id]?.nextRetryAt ?: 0L) <= now &&
                    (includePrimary || info.id != work.sourceId) &&
                    (onlySourceId == null || info.id == onlySourceId) &&
                    (onlySourceIds == null || info.id in onlySourceIds) &&
                    (!failedOnly || onlySourceId != null || info.id in failedSourceIds ||
                        previous[info.id]?.status == SourceDiscoveryStatus.FAILED) &&
                    (force || completed?.first != signature || previous[info.id]?.let { row ->
                        row.checkedAt <= 0L || now - row.checkedAt !in 0L until
                            copy.contentCachePolicy().freshMillis(ContentCacheKind.DISCOVERY,
                                row.status == SourceDiscoveryStatus.FAILED)
                    } != false)
            }
            if (live != null) {
                val missing = targets.mapTo(mutableSetOf()) { it.id } - live.sourceIds
                if (missing.isEmpty()) return live.job
                // Join the current owner first, then acquire only genuinely uncovered targets.
                // In particular, a catalogue-only foreground scan cannot certify the primary.
                return scope.async {
                    live.job.await()
                    val followup = synchronized(unifiedMangaRepositoryStateLock) {
                        if (live.cacheEpoch != discoveryCacheEpoch || live.configuration != sourceConfigurationKey() ||
                            live.eligibilityGeneration != sourceEligibility.generation)
                            throw CancellationException("来源检查上下文已更新。")
                        startDiscovery(work, aliases, true, conflictingIds, cachedOnly = false,
                            failedOnly = failedOnly, includePrimary = includePrimary, onlySourceId = onlySourceId,
                            preserveIdentity = true, failedSourceIds = failedSourceIds, onlySourceIds = missing)
                    }
                    followup?.await()
                    Unit
                }
            }
            if (!cachedOnly && targets.isEmpty()) return null
            active?.job?.cancel()
            val generation = (discoveryGenerations[work.id] ?: 0L) + 1L
            discoveryGenerations[work.id] = generation
            val cacheEpoch = discoveryCacheEpoch
            val configuration = sourceConfigurationKey()
            var processedSignature = signature
            val job = scope.async(start = CoroutineStart.LAZY) {
                if (!cachedOnly) supervisorScope {
                    val terms = lazy { bodySourceSearchTerms(work.title, identity.aliases) }
                    targets.map { info ->
                        async {
                            ensureEligibility(eligibility, info.id)
                            publishDiscovery(work.id, generation,
                                SourceDiscoveryResult(info.id, info.name, SourceDiscoveryStatus.QUEUED))
                            checkOneSource(work, identity.aliases, terms, info, generation, force, eligibility)
                        }
                    }.forEach { it.await() }
                }
                val latest = synchronized(unifiedMangaRepositoryStateLock) { discoveryIdentities[work.id] } ?: identity
                reconsiderCachedCandidates(latest, generation, eligibility)
                processedSignature = discoverySignature(latest)
            }
            discoveries[work.id] = DiscoveryRun(signature, generation, eligibility.generation,
                configuration, cacheEpoch, targets.mapTo(mutableSetOf()) { it.id }, job)
            job.invokeOnCompletion { failure ->
                val lateIdentity = synchronized(unifiedMangaRepositoryStateLock) {
                    if (discoveries[work.id]?.job !== job) return@synchronized null
                    discoveries.remove(work.id)
                    if (failure != null || cacheEpoch != discoveryCacheEpoch || configuration != sourceConfigurationKey() ||
                        eligibility.generation != sourceEligibility.generation) {
                        _sourceDiscovery.update { current ->
                            val rows = current[work.id] ?: return@update current
                            current + (work.id to rows.mapValues { (_, row) ->
                                if (row.status in setOf(SourceDiscoveryStatus.QUEUED, SourceDiscoveryStatus.SEARCHING,
                                        SourceDiscoveryStatus.RETRYING)) row.copy(status = SourceDiscoveryStatus.FAILED,
                                    message = "检查已中断，已保留上次目录；可单独重试。") else row
                            })
                        }
                        return@synchronized null
                    }
                    discoveryCompleted[work.id] = processedSignature to repositoryNanoTime()
                    while (discoveryCompleted.size > 64) discoveryCompleted.remove(discoveryCompleted.keys.first())
                    // Coalesce a real metadata revision that arrived during the bounded cache pass.
                    discoveryIdentities[work.id]?.takeIf { discoverySignature(it) != processedSignature }
                }
                lateIdentity?.let { reconsiderSourceCandidates(it.work, it.aliases, it.conflictingIds) }
            }
            job.start()
            return job
        }
    }

    private suspend fun reconsiderCachedCandidates(identity: DiscoveryIdentity, generation: Long,
        eligibility: SourceEligibility) {
        val work = identity.work
        val pending = _sourceDiscovery.value[work.id].orEmpty().values.filter {
            it.status == SourceDiscoveryStatus.NEEDS_CONFIRMATION && it.sourceId in eligibility.ids &&
                eligibility.sharesProfile(work.sourceId, it.sourceId)
        }
        suspend fun reconsider(result: SourceDiscoveryResult) {
            currentCoroutineContext().ensureActive()
            ensureEligibility(eligibility, result.sourceId)
            if (!isCurrentDiscovery(work.id, generation)) return
            val settings = unified.settings(work.id)
            if (result.sourceId in settings.excludedSources || settings.links.any {
                it.manga.sourceId == result.sourceId && it.confirmedAt > 0L
            }) {
                reconcileSourceDiscovery(work.id)
                return
            }
            val info = sources.firstOrNull { it.id == result.sourceId } ?: return
            if (result.candidates.size !in 1..4 || identity.conflictingIds.isNotEmpty()) return
            val exact = result.candidates.filter { discoveryTitleMatches(work, it, identity.aliases) }
            if (exact.isEmpty()) return
            if (exact.size == 1 && loadedSourceDetail(exact.single().id) == null &&
                SourceDiscoveryIdentity.authorEvidence(work, exact.single()) != SourceDiscoveryIdentity.AuthorEvidence.CONFLICT) {
                val candidate = exact.single()
                val attempt = synchronized(unifiedMangaRepositoryStateLock) {
                    if (!isCurrentDiscovery(work.id, generation)) return
                    val fresh = unified.settings(work.id)
                    if (info.id in fresh.excludedSources || fresh.links.any {
                        it.manga.sourceId == info.id && it.confirmedAt > 0L
                    }) return
                    val key = IdentityCatalogAttempt(work.id, candidate.id, eligibility.generation,
                        pageCacheGenerations[info.id] ?: 0L)
                    identityCatalogAttempts.add(key).also {
                        while (identityCatalogAttempts.size > 256)
                            identityCatalogAttempts.remove(identityCatalogAttempts.first())
                    }
                }
                if (attempt) try {
                    // Only the retained, newly identifiable candidate needs its native directory.
                    // Existing catalog stripes/TTL coalesce it; no source search is restarted.
                    withSourceCheckSlot(work.id) { withTimeout(sourceCheckPreferences.timeoutSeconds.toLong() * 1_000L) {
                        ensureEligibility(eligibility, info.id)
                        detailSource(info.id, candidate.id)
                    } }
                } catch (cancel: CancellationException) {
                    if (cancel !is kotlinx.coroutines.TimeoutCancellationException) throw cancel
                } catch (_: Exception) {
                    // Keep the genuine unresolved candidate. Only explicit retry/configuration
                    // change permits another directory attempt; metadata callbacks never loop.
                }
            }
            currentCoroutineContext().ensureActive()
            ensureEligibility(eligibility, result.sourceId)
            val loaded = exact.mapNotNull { loadedSourceDetail(it.id) }
            if (loaded.size != exact.size) return
            associateCandidates(identity, loaded, info, generation, eligibility)
        }
        supervisorScope { pending.map { async { reconsider(it) } }.forEach { it.await() } }
    }

    /** Origin/settings changes must not reuse a chapter URL from the previous source session. */
    fun invalidatePageCache(sourceId: String) {
        if (sourceId == "copy") copy.invalidateCaches()
        synchronized(unifiedMangaRepositoryStateLock) {
            pageCacheGenerations[sourceId] = (pageCacheGenerations[sourceId] ?: 0L) + 1L
            pageCache.keys.removeAll { it.startsWith("@source/$sourceId/") }
            val obsolete = pageRequests.filterKeys { it.startsWith("@source/$sourceId/") }
            obsolete.keys.forEach(pageRequests::remove)
            obsolete.values.forEach { it.result.cancel() }
        }
        synchronized(unifiedMangaRepositoryStateLock) {
            catalogFetchedAt.keys.removeAll { SourceKeys.decodeManga(it).sourceId == sourceId }
            nativeCatalogIds.removeAll { SourceKeys.decodeManga(it).sourceId == sourceId }
        }
        synchronized(unifiedMangaRepositoryStateLock) { sourceSearchCache.keys.removeAll { it.source == sourceId } }
        synchronized(unifiedMangaRepositoryStateLock) {
            // Completion TTL is work-wide; an in-flight scan of the former origin
            // must not refill it after this explicit source configuration change.
            discoveryCacheEpoch += 1L
            discoveryCompleted.clear()
            identityCatalogAttempts.removeAll { SourceKeys.decodeManga(it.mangaId).sourceId == sourceId }
        }
    }

    private fun retainedSourceCount(workId: String, sourceId: String): Int =
        if (SourceKeys.decodeManga(workId).sourceId == sourceId)
            (cachedSourceDetail(workId) ?: if (sourceId == "copy") copy.cachedDetail(workId) else null)?.chapters?.size ?: 0
        else profileLinks(workId).filter { it.manga.sourceId == sourceId }.sumOf {
            cachedSourceDetail(it.manga.id)?.chapters?.size ?: 0
        }

    private suspend fun checkOneSource(work: Manga, aliases: List<String>, terms: Lazy<List<String>>, info: BodySourceInfo,
        generation: Long, force: Boolean, eligibility: SourceEligibility) {
        val preferences = sourceCheckPreferences
        val started = repositoryNanoTime()
        var attempt = 1L
        while (true) {
            currentCoroutineContext().ensureActive()
            ensureEligibility(eligibility, info.id)
            if (!isCurrentDiscovery(work.id, generation)) throw CancellationException("来源配置已改变。")
            try {
                withSourceCheckSlot(work.id) {
                    if (!isCurrentDiscovery(work.id, generation)) throw CancellationException("来源配置已改变。")
                    publishDiscovery(work.id, generation, SourceDiscoveryResult(info.id, info.name,
                        SourceDiscoveryStatus.SEARCHING, attempt = attempt.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()))
                    withTimeout(preferences.timeoutSeconds.toLong() * 1_000L) {
                        discoverOneSource(work, aliases, terms, info, generation, force || attempt > 1L, eligibility)
                    }
                }
                _sourceDiscovery.value[work.id]?.get(info.id)?.let { result ->
                    publishDiscovery(work.id, generation, result.copy(
                        attempt = attempt.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                        elapsedMillis = (repositoryNanoTime() - started) / 1_000_000L))
                }
                return
            } catch (failure: Exception) {
                if (failure is CancellationException && failure !is kotlinx.coroutines.TimeoutCancellationException) throw failure
                currentCoroutineContext().ensureActive()
                val response = failure as? SourceException
                val retryable = failure !is DownloadRouteException &&
                    response?.httpStatus !in setOf(209, 210, 400, 401, 403, 404, 410, 422, 429) &&
                    (response?.retryAfterSeconds ?: 0L) == 0L &&
                    listOf("验证", "登录", "登陆", "付费", "不兼容", "尚未安装", "已移除").none {
                        failure.message?.contains(it) == true
                    }
                val message = if (failure is kotlinx.coroutines.TimeoutCancellationException)
                    "该来源响应超时，已保留上次可用章节。"
                    else failure.message ?: "该来源暂时不可用，已保留上次可用章节。"
                val elapsed = (repositoryNanoTime() - started) / 1_000_000L
                if (!retryable || attempt > preferences.retries.toLong()) {
                    val cooldown = (response?.retryAfterSeconds ?: 0L).coerceIn(0L, (Long.MAX_VALUE - wallTimeMillis()) / 1_000L)
                    publishDiscovery(work.id, generation, SourceDiscoveryResult(info.id, info.name,
                        SourceDiscoveryStatus.FAILED, retainedSourceCount(work.id, info.id), message,
                        attempt = attempt.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), elapsedMillis = elapsed,
                        nextRetryAt = if (cooldown > 0L) wallTimeMillis() + cooldown * 1_000L else 0L))
                    return
                }
                // Backoff owns no admission slot, so another source can make progress immediately.
                publishDiscovery(work.id, generation, SourceDiscoveryResult(info.id, info.name,
                    SourceDiscoveryStatus.RETRYING, retainedSourceCount(work.id, info.id), message,
                    attempt = attempt.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), elapsedMillis = elapsed))
                delay(1_000L)
                attempt++
            }
        }
    }

    private fun discoveryTitleMatches(work: Manga, candidate: Manga, aliases: List<String>): Boolean =
        if (isAdultSource(work.sourceId)) SourceDiscoveryIdentity.adultTitleMatches(work, candidate, aliases)
        else SourceDiscoveryIdentity.titleMatches(work, candidate, aliases)

    private fun chapterSystemMatches(base: MangaDetail?, candidate: MangaDetail, adult: Boolean): Boolean =
        if (adult) SourceDiscoveryIdentity.adultChapterSystemMatches(base, candidate)
        else SourceDiscoveryIdentity.chapterSystemMatches(base, candidate)

    internal fun attachWorkSource(work: Manga, catalogue: MangaDetail, configuration: String, isCurrent: () -> Boolean) {
        synchronized(unifiedMangaRepositoryStateLock) {
            val candidate = catalogue.manga
            require(isCurrent() && sourceConfigurationKey() == configuration &&
                canAssociateWorkSource(work, candidate.sourceId) && validWorkIdentity(candidate) &&
                loadedSourceDetail(candidate.id) === catalogue) { "来源设置已变化，请重新选择版本。" }
            require(catalogue.chapters.isNotEmpty()) { "这个版本暂时没有可读章节。" }
            val baseline = loadedSourceDetail(work.id)
            val variants = catalogue.chapters.flatMap { it.variants }
            val nativeEdition = variants.map { it.edition }.filter(String::isNotBlank).distinct().singleOrNull()
            val nativeLanguage = variants.map { it.language }.filter(String::isNotBlank).distinct().singleOrNull()
            val volume = catalogue.chapters.all { ChapterSemantics.parse(it)?.system?.startsWith("volume") == true }
            unified.attach(work.id, candidate,
                language = nativeLanguage ?: sources.firstOrNull { it.id == candidate.sourceId }?.language.orEmpty(),
                edition = nativeEdition ?: if (volume) "单行本" else "连载版",
                sameChapterSystem = chapterSystemMatches(baseline, catalogue, isAdultSource(work.sourceId)))
        }
    }

    private suspend fun discoverOneSource(work: Manga, aliases: List<String>, terms: Lazy<List<String>>,
        info: BodySourceInfo, generation: Long, force: Boolean, eligibility: SourceEligibility) {
        ensureEligibility(eligibility, info.id)
        fun report(status: SourceDiscoveryStatus, message: String = "", candidates: List<Manga> = emptyList(), chapters: Int = 0) =
            publishDiscovery(work.id, generation, SourceDiscoveryResult(info.id, info.name, status, chapters, message, candidates))
        val settings = unified.settings(work.id)
        if (info.id == work.sourceId) {
            val loaded = detailSource(info.id, work.id, forceRefresh = force)
            ensureEligibility(eligibility, info.id)
            report(SourceDiscoveryStatus.LINKED, chapters = loaded.chapters.size)
            _catalogRevision.update { it + 1L }
            return
        }
        if (info.id in settings.excludedSources) {
            report(SourceDiscoveryStatus.DISABLED, "已由你移除此来源，不会自动重新关联。")
            return
        }
        val linked = settings.links.filter { it.manga.sourceId == info.id && it.confirmedAt > 0L }
        if (linked.isNotEmpty()) {
            var count = 0
            linked.forEach { link ->
                ensureEligibility(eligibility, info.id)
                if (useDiskCache() && cachedSourceDetail(link.manga.id) == null) catalogStore?.read(link.manga.id)?.let {
                    ensureEligibility(eligibility, info.id)
                    rememberRaw(it)
                    _catalogRevision.update { revision -> revision + 1L }
                }
                val loaded = detailSource(info.id, link.manga.id, forceRefresh = force)
                ensureEligibility(eligibility, info.id)
                // Only upgrade automatically created links; a user's independent numbering stays theirs.
                if (isCurrentDiscovery(work.id, generation) && link.association == "automatic" && !link.sameChapterSystem &&
                    chapterSystemMatches(loadedSourceDetail(work.id), loaded, eligibility.profiles[work.sourceId] == true))
                    unified.confirmChapterSystem(work.id, link)
                count += loaded.chapters.size
                _sourceErrors.update { errors ->
                    errors + (work.id to (errors[work.id].orEmpty() - link.manga.id))
                }
                _catalogRevision.update { revision -> revision + 1L }
            }
            if (info.id in unified.settings(work.id).excludedSources) report(SourceDiscoveryStatus.DISABLED)
            else report(SourceDiscoveryStatus.LINKED, chapters = count)
            return
        }

        if (eligibility.profiles[work.sourceId] == true && !sourceCapabilities(info.id).supports(SourceFeature.SEARCH)) {
            report(SourceDiscoveryStatus.DISABLED, "此来源未提供标题检索。")
            return
        }
        var results: List<Manga> = emptyList()
        var searchFailure: Exception? = null
        for (query in terms.value) {
            currentCoroutineContext().ensureActive()
            ensureEligibility(eligibility, info.id)
            val found = try { searchSource(info.id, query, forceRefresh = force,
                adult = eligibility.profiles[work.sourceId] == true).items }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (failure.stopsSourceSearch()) throw failure
                searchFailure = failure
                continue
            }
            require(found.all { it.sourceId == info.id && validWorkIdentity(it) }) { "来源返回了不一致的作品编号。" }
            results = (results + found).distinctBy(Manga::id)
            ensureEligibility(eligibility, info.id)
            // A broad upstream search may return unrelated hits for the first spelling.
            // Continue the existing bounded alias list until a full-title match is present.
            if (results.any { discoveryTitleMatches(work, it, aliases) }) break
        }
        if (results.isEmpty()) {
            searchFailure?.let { throw it }
            report(SourceDiscoveryStatus.NO_MATCH, "该来源暂未找到这部作品。")
            return
        }
        val exact = results.filter { discoveryTitleMatches(work, it, aliases) }
        if (exact.isEmpty()) {
            report(SourceDiscoveryStatus.NEEDS_CONFIRMATION, "搜索到相近作品，完整标题尚未对应。", results.take(6))
            return
        }
        if (exact.size > 4) {
            report(SourceDiscoveryStatus.NEEDS_CONFIRMATION, "存在多个同名版本，请确认具体作品。", exact.take(6))
            return
        }
        val loadedCandidates = mutableListOf<MangaDetail>()
        var catalogueIncomplete = false
        for (candidate in exact.sortedBy(Manga::id)) {
            ensureEligibility(eligibility, info.id)
            try { loadedCandidates += detailSource(info.id, candidate.id, forceRefresh = force) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { catalogueIncomplete = true }
            ensureEligibility(eligibility, info.id)
        }
        if (catalogueIncomplete) {
            report(SourceDiscoveryStatus.NEEDS_CONFIRMATION, "已找到作品候选，部分目录暂未读完，可重试或手动核对。", exact)
            return
        }
        val identity = synchronized(unifiedMangaRepositoryStateLock) { discoveryIdentities[work.id] }
            ?: DiscoveryIdentity(work, aliases, emptySet())
        associateCandidates(identity, loadedCandidates, info, generation, eligibility)
    }

    private fun associateCandidates(identity: DiscoveryIdentity, candidates: List<MangaDetail>,
        info: BodySourceInfo, generation: Long, eligibility: SourceEligibility) {
        val work = identity.work
        ensureEligibility(eligibility, info.id)
        if (!eligibility.sharesProfile(work.sourceId, info.id)) return
        val adult = eligibility.profiles[work.sourceId] == true
        val baseline = loadedSourceDetail(work.id) ?: if (work.sourceId == "copy") copy.cachedDetail(work.id) else null
        val chapterMatches = candidates.associate { it.manga.id to chapterSystemMatches(baseline, it, adult) }
        // Recheck the latest identity while committing. Manual exclusion/link changes and source
        // generations use these same guards; stale metadata cannot overwrite a user's choice.
        val outcome = synchronized(unifiedMangaRepositoryStateLock) {
            if (!isCurrentDiscovery(work.id, generation)) return
            ensureEligibility(eligibility, info.id)
            val current = discoveryIdentities[work.id] ?: identity
            val verified = candidates.filter {
                current.conflictingIds.isEmpty() && if (adult) {
                    baseline != null && baseline.chapters.isNotEmpty() && it.chapters.isNotEmpty() &&
                        SourceDiscoveryIdentity.adultWorkMatches(baseline.manga, it.manga, current.aliases)
                } else SourceDiscoveryIdentity.workMatches(
                    current.work, it.manga, current.aliases, chapterMatches[it.manga.id] == true)
            }
            val plausible = if (adult) candidates.count {
                SourceDiscoveryIdentity.authorEvidence(baseline?.manga ?: current.work, it.manga) !=
                    SourceDiscoveryIdentity.AuthorEvidence.CONFLICT
            } else verified.size
            if (verified.size != 1 || plausible > 1) {
                publishDiscovery(work.id, generation, SourceDiscoveryResult(info.id, info.name,
                    SourceDiscoveryStatus.NEEDS_CONFIRMATION,
                    message = if (plausible > 1) "同名候选存在多个版本，请确认作品、分册及语言。"
                        else if (adult && baseline == null) "主来源目录暂未核对，请在目录可用后重试，或手动确认版本。"
                        else "已找到相近条目，作品身份仍需确认。",
                    candidates = candidates.map { it.manga }.distinctBy(Manga::id).take(6)))
                return
            }
            val selected = verified.single()
            val numbered = chapterMatches[selected.manga.id] == true
            val variant = selected.chapters.firstNotNullOfOrNull { it.variants.firstOrNull() }
            val added = unified.attachAutomatically(work.id, selected.manga,
                language = variant?.language ?: info.language, edition = variant?.edition ?: "连载版", sameChapterSystem = numbered,
                evidence = if (adult && numbered) "完整标题、创作者、语言及原生章节目录对应。"
                    else if (adult) "完整标题及创作者对应；各站目录独立保留。"
                    else if (numbered) "完整上游书名别名及独立身份/正常话号证据对应。"
                    else "完整上游书名与作者或已确认关系ID对应；章节体系独立保留。")
            Triple(selected, numbered, added)
        }
        val (selected, numbered, added) = outcome
        val fresh = unified.settings(work.id)
        val result = when {
            info.id in fresh.excludedSources -> SourceDiscoveryResult(info.id, info.name, SourceDiscoveryStatus.DISABLED)
            added || fresh.links.any { it.manga.sourceId == info.id && it.confirmedAt > 0L } ->
                SourceDiscoveryResult(info.id, info.name, SourceDiscoveryStatus.LINKED,
                    if (added) selected.chapters.size else retainedSourceCount(work.id, info.id),
                    if (numbered) "作品已关联，已核对章节体系。" else "作品已关联，保留独立章节体系。")
            else -> SourceDiscoveryResult(info.id, info.name, SourceDiscoveryStatus.NEEDS_CONFIRMATION,
                message = "来源关联已更改，请重新确认。", candidates = listOf(selected.manga))
        }
        publishDiscovery(work.id, generation, result)
        if (added) _catalogRevision.update { it + 1L }
    }

    private fun isCurrentDiscovery(workId: String, generation: Long): Boolean = synchronized(unifiedMangaRepositoryStateLock) {
        discoveryGenerations[workId] == generation &&
            discoveries[workId]?.eligibilityGeneration == sourceEligibility.generation &&
            discoveries[workId]?.configuration == sourceConfigurationKey() &&
            discoveries[workId]?.cacheEpoch == discoveryCacheEpoch &&
            discoveries[workId]?.job?.isActive == true
    }

    /** Saved work associations are authoritative; a cached or late search cannot reopen their confirmation. */
    fun reconcileSourceDiscovery(workId: String) {
        val settings = unified.settings(workId)
        synchronized(unifiedMangaRepositoryStateLock) {
            val current = _sourceDiscovery.value[workId] ?: return
            val updated = current.mapValues { (_, result) -> associatedDiscovery(workId, result, settings) }
            if (updated != current) _sourceDiscovery.update { it + (workId to updated) }
        }
    }

    private fun associatedDiscovery(workId: String, result: SourceDiscoveryResult,
        settings: UnifiedWorkSettings): SourceDiscoveryResult {
        if (result.sourceId == SourceKeys.decodeManga(workId).sourceId) return result
        if (result.sourceId in settings.excludedSources) return result.copy(
            status = SourceDiscoveryStatus.DISABLED, message = "已由你移除此来源，不会自动重新关联。",
            candidates = emptyList())
        val linked = settings.links.any { it.manga.sourceId == result.sourceId && it.confirmedAt > 0L }
        if (!linked) return if (result.status == SourceDiscoveryStatus.LINKED) result.copy(
            status = SourceDiscoveryStatus.NO_MATCH, chapters = 0, message = "尚未关联", candidates = emptyList())
            else result
        val retained = retainedSourceCount(workId, result.sourceId)
        return when (result.status) {
            SourceDiscoveryStatus.QUEUED, SourceDiscoveryStatus.SEARCHING, SourceDiscoveryStatus.RETRYING, SourceDiscoveryStatus.FAILED ->
                result.copy(chapters = retained, candidates = emptyList())
            else -> result.copy(status = SourceDiscoveryStatus.LINKED, chapters = retained,
                message = if (result.status == SourceDiscoveryStatus.LINKED) result.message else "已关联此来源。",
                candidates = emptyList())
        }
    }

    private fun publishDiscovery(workId: String, generation: Long, result: SourceDiscoveryResult) {
        synchronized(unifiedMangaRepositoryStateLock) {
            if (discoveryGenerations[workId] != generation ||
                discoveries[workId]?.eligibilityGeneration != sourceEligibility.generation ||
                discoveries[workId]?.configuration != sourceConfigurationKey() ||
                discoveries[workId]?.cacheEpoch != discoveryCacheEpoch ||
                !registrationCurrent(sourceEligibility) || result.sourceId !in sourceEligibility.ids ||
                !sourceEligibility.sharesProfile(SourceKeys.decodeManga(workId).sourceId, result.sourceId)) return
            val old = _sourceDiscovery.value[workId]?.get(result.sourceId)
            val pending = result.status in setOf(SourceDiscoveryStatus.QUEUED, SourceDiscoveryStatus.SEARCHING,
                SourceDiscoveryStatus.RETRYING)
            val success = result.status in setOf(SourceDiscoveryStatus.LINKED, SourceDiscoveryStatus.NO_MATCH,
                SourceDiscoveryStatus.NEEDS_CONFIRMATION)
            val stamped = result.copy(checkedAt = if (pending) old?.checkedAt ?: 0L else wallTimeMillis(),
                lastSuccessAt = if (success) wallTimeMillis() else old?.lastSuccessAt ?: 0L,
                attempt = result.attempt.takeIf { it > 0 } ?: old?.attempt ?: 0,
                chapters = if (pending) maxOf(result.chapters, old?.chapters ?: 0) else result.chapters)
            val associated = if (result.sourceId == SourceKeys.decodeManga(workId).sourceId) stamped
                else associatedDiscovery(workId, stamped, unified.settings(workId))
            _sourceDiscovery.update { current ->
                LinkedHashMap(current).apply {
                    remove(workId)
                    put(workId, current[workId].orEmpty() + (associated.sourceId to associated))
                    while (size > 64) remove(keys.first())
                }
            }
        }
    }

    /** Native or qualified source IDs are accepted; no inferred title association occurs here. */
    suspend fun detailSource(sourceId: String, mangaId: String, forceRefresh: Boolean = false): MangaDetail {
        val ref = SourceKeys.decodeManga(mangaId)
        require(!SourceKeys.isEncoded(mangaId) || ref.sourceId == sourceId) { "作品和所选来源不一致。" }
        val id = SourceKeys.manga(sourceId, ref.mangaId)
        val requestedAt = repositoryNanoTime()
        val gate = synchronized(unifiedMangaRepositoryStateLock) {
            catalogGates.getOrPut(id) { CatalogGate() }.also { it.users++ }
        }
        try {
            return gate.mutex.withLock {
                val generation = synchronized(unifiedMangaRepositoryStateLock) { pageCacheGenerations[sourceId] ?: 0L }
                synchronized(unifiedMangaRepositoryStateLock) {
                    rawCatalogs[id]?.takeIf { catalogFetchedAt[id]?.let { stamp ->
                        stamp.generation == generation && (stamp.at >= requestedAt || !forceRefresh &&
                            repositoryNanoTime() - stamp.at in 0L until freshNanos(ContentCacheKind.DETAILS))
                    } == true }
                }?.let { return@withLock it }
                val loaded = diagnostics.track(sourceId, SourceStage.DETAIL) {
                    if (sourceId == "copy") copy.detail(id) else adapter(sourceId).detail(id)
                }
                synchronized(unifiedMangaRepositoryStateLock) {
                    if ((pageCacheGenerations[sourceId] ?: 0L) != generation)
                        throw CancellationException("来源已更新或移除，请重新打开作品。")
                    rememberRaw(loaded, native = true)
                    catalogFetchedAt[id] = CatalogStamp(generation, repositoryNanoTime())
                    _catalogRevision.update { it + 1L }
                }
                // Usable source data is published independently of disposable cache persistence.
                scope.launch {
                    if (useDiskCache()) catalogStore?.save(loaded) {
                        useDiskCache() && synchronized(unifiedMangaRepositoryStateLock) {
                            (pageCacheGenerations[sourceId] ?: 0L) == generation && rawCatalogs[id] === loaded
                        }
                    }
                }
                loaded
            }
        } finally {
            synchronized(unifiedMangaRepositoryStateLock) {
                gate.users--
                if (gate.users == 0 && catalogGates[id] === gate) catalogGates.remove(id)
            }
        }
    }

    /**
     * A bounded browse intent may prepare only this exact owning catalogue.
     * The caller owns optional admission/cancellation; linked-source discovery,
     * projections and source choices still belong to an actual detail opening.
     */
    suspend fun prewarmDetail(mangaId: String): Boolean {
        val ref = SourceKeys.decodeManga(mangaId)
        return detailSource(ref.sourceId, mangaId).chapters.isNotEmpty()
    }

    override suspend fun detail(mangaId: String): MangaDetail = detail(mangaId) {}

    suspend fun detail(mangaId: String, onMetadata: (Manga) -> Unit): MangaDetail {
        // Linked catalogues refresh even when the primary source is unavailable.
        startRefresh(mangaId, force = false)
        val ref = SourceKeys.decodeManga(mangaId)
        val generation = synchronized(unifiedMangaRepositoryStateLock) { pageCacheGenerations[ref.sourceId] ?: 0L }
        val loaded = if (ref.sourceId == "copy") copy.detail(ref.mangaId, onMetadata)
        else detailSource(ref.sourceId, mangaId, forceRefresh = true).also { onMetadata(it.manga) }
        synchronized(unifiedMangaRepositoryStateLock) {
            if ((pageCacheGenerations[ref.sourceId] ?: 0L) != generation)
                throw CancellationException("来源已更新或移除，请重新打开作品。")
            if (ref.sourceId == "copy") {
                // A later shared refresh may already have completed before this caller resumes.
                val latest = copy.cachedDetail(ref.mangaId) ?: loaded
                if (rawCatalogs[mangaId] !== latest) rememberRaw(latest, native = true)
                catalogFetchedAt[mangaId] = CatalogStamp(generation, repositoryNanoTime())
                _catalogRevision.update { it + 1L }
            }
            // Foreign success was stamped by detailSource; do not replace a newer queued result.
        }
        val result = withContext(Dispatchers.Default) { project(loaded) }
        // A slow/refused additional source cannot block the available base catalog.
        startRefresh(mangaId, force = false)
        return result
    }

    internal data class CatalogSnapshot(val detail: MangaDetail, val fresh: Boolean)

    /** A visible detail/reader can consume live associations even with reusable caching disabled. */
    internal fun activeCatalog(mangaId: String): CatalogSnapshot? {
        if (!registrationCurrent(sourceEligibility)) return null
        return cachedCatalog(mangaId)
            ?: cachedSourceDetail(mangaId)?.takeIf { isAdultSource(it.manga.sourceId) }
                ?.let { CatalogSnapshot(project(it), fresh = false) }
    }

    fun cachedDetail(mangaId: String): MangaDetail? = cachedCatalog(mangaId)?.detail

    /** Freshness belongs to the raw directory that was projected, not a later cache entry. */
    internal fun cachedCatalog(mangaId: String): CatalogSnapshot? {
        val policy = copy.contentCachePolicy()
        if (!policy.enabled) return null
        val ref = SourceKeys.decodeManga(mangaId)
        // Copy publishes its complete native catalog before its awaiting callers resume.
        val nativeCopy = if (ref.sourceId == "copy") copy.cachedDetail(ref.mangaId) else null
        val (raw, fresh) = if (nativeCopy != null) nativeCopy to true else synchronized(unifiedMangaRepositoryStateLock) {
            val retained = rawCatalogs[mangaId] ?: return@synchronized null
            val stamp = catalogFetchedAt[mangaId]
            val age = stamp?.let { repositoryNanoTime() - it.at }
            if (storageCache?.protectedCatalog(mangaId) != true &&
                (age == null || age !in 0L..policy.retentionMillis * 1_000_000L)) return@synchronized null
            val fresh = ref.sourceId != "copy" && mangaId in nativeCatalogIds && retained.chapters.isNotEmpty() &&
                stamp?.generation == (pageCacheGenerations[ref.sourceId] ?: 0L) &&
                age != null && age in 0L until
                    policy.freshMillis(ContentCacheKind.DETAILS).coerceIn(0L, Long.MAX_VALUE / 1_000_000L) * 1_000_000L
            retained to fresh
        } ?: return null
        return CatalogSnapshot(project(raw), fresh)
    }

    /** Stale catalogues remain readable; only proven fresh data may skip revalidation. */
    fun isCatalogFresh(mangaId: String): Boolean {
        val ref = SourceKeys.decodeManga(mangaId)
        // Copy owns its source catalogue; explicit invalidation clears it too.
        if (ref.sourceId == "copy") return copy.cachedDetail(ref.mangaId)?.chapters?.isNotEmpty() == true
        return synchronized(unifiedMangaRepositoryStateLock) {
            val generation = pageCacheGenerations[ref.sourceId] ?: 0L
            mangaId in nativeCatalogIds && rawCatalogs[mangaId]?.chapters?.isNotEmpty() == true &&
                catalogFetchedAt[mangaId]?.let { stamp ->
                    stamp.generation == generation && repositoryNanoTime() - stamp.at in 0L until
                        freshNanos(ContentCacheKind.DETAILS)
                } == true
        }
    }

    fun cachedSourceDetail(mangaId: String): MangaDetail? = synchronized(unifiedMangaRepositoryStateLock) { rawCatalogs[mangaId] }

    fun loadedSourceDetail(mangaId: String): MangaDetail? = synchronized(unifiedMangaRepositoryStateLock) {
        rawCatalogs[mangaId]?.takeIf { mangaId in nativeCatalogIds }
    }

    /** A retained directory can fill a missing base, including while a source request is in flight. */
    fun retainWork(detail: MangaDetail) {
        synchronized(unifiedMangaRepositoryStateLock) {
            if (detail.manga.id !in nativeCatalogIds) rememberRaw(detail)
        }
    }

    /** Explicit retry after linking a source; failures are kept per linked entry. */
    suspend fun refreshLinked(workId: String) {
        startRefresh(workId, force = true)?.await()
    }

    fun rebuild(workId: String): MangaDetail? = cachedDetail(workId)

    override fun cachedPages(mangaId: String, chapterId: String): List<Page>? {
        val ref = runCatching { SourceKeys.decodeChapter(mangaId, chapterId) }.getOrNull() ?: return null
        if (ref.sourceId == "copy") return copy.cachedPages(ref.mangaId, ref.chapterId)
        val imageRevision = sourceImageRevisions.value[ref.sourceId] ?: 0L
        val key = SourceKeys.chapter(ref.sourceId, ref.mangaId, ref.chapterId) + "@network/" + DownloadRoutingStore.sourceRevision(ref.sourceId) + "@image/" + imageRevision
        return synchronized(unifiedMangaRepositoryStateLock) {
            val now = repositoryNanoTime()
            pageCache[key]?.takeIf { (sourceImageRevisions.value[ref.sourceId] ?: 0L) == imageRevision && now - it.storedAtNanos in 0L until freshNanos(ContentCacheKind.PAGE_MANIFEST) }?.pages
        }
    }

    override suspend fun pages(mangaId: String, chapterId: String, forceRefresh: Boolean): List<Page> {
        val loaded = readerPages(mangaId, chapterId, forceRefresh)
        storageCache?.registerPages(mangaId, chapterId, SourceKeys.decodeChapter(mangaId, chapterId).sourceId,
            loaded, imageHeaders(mangaId, chapterId))
        return loaded
    }

    override suspend fun readerPages(mangaId: String, chapterId: String, forceRefresh: Boolean): List<Page> {
        currentCoroutineContext().ensureActive()
        val ref = SourceKeys.decodeChapter(mangaId, chapterId)
        if (ref.sourceId == "copy") return copy.pages(ref.mangaId, ref.chapterId, forceRefresh)
        val imageRevision = sourceImageRevisions.value[ref.sourceId] ?: 0L
        val key = SourceKeys.chapter(ref.sourceId, ref.mangaId, ref.chapterId) + "@network/" + DownloadRoutingStore.sourceRevision(ref.sourceId) + "@image/" + imageRevision
        val request = synchronized(unifiedMangaRepositoryStateLock) {
            if ((sourceImageRevisions.value[ref.sourceId] ?: 0L) != imageRevision)
                throw CancellationException("来源图片会话已变化，请刷新本章。")
            val generation = pageCacheGenerations[ref.sourceId] ?: 0L
            val now = repositoryNanoTime()
            val ttl = freshNanos(ContentCacheKind.PAGE_MANIFEST)
            pageCache.entries.removeAll { now - it.value.storedAtNanos !in 0L until ttl }
            if (forceRefresh) pageCache.remove(key)
            else pageCache.remove(key)?.let { cached ->
                pageCache[key] = cached
                if ((sourceImageRevisions.value[ref.sourceId] ?: 0L) != imageRevision)
                    throw CancellationException("来源图片会话已变化，请刷新本章。")
                return cached.pages
            }
            // Match Copy's reader/download handoff: refresh may join a live fetch, never a completed one.
            val shared = pageRequests[key]?.takeIf { it.generation == generation && !it.result.isCompleted }
                ?: ChapterPageRequest(generation, scope.async(start = CoroutineStart.LAZY) {
                    val loaded = diagnostics.track(ref.sourceId, SourceStage.PAGES) { adapter(ref.sourceId).pages(
                        SourceKeys.manga(ref.sourceId, ref.mangaId), SourceKeys.chapter(ref.sourceId, ref.mangaId, ref.chapterId), forceRefresh,
                    ).toList() }
                    if (loaded.isEmpty()) throw SourceException("这个来源没有返回本章图片，请重试或选择其他来源。")
                    val requestContext = currentCoroutineContext()
                    requestContext.ensureActive()
                    synchronized(unifiedMangaRepositoryStateLock) {
                        requestContext.ensureActive()
                        if ((pageCacheGenerations[ref.sourceId] ?: 0L) != generation ||
                            (sourceImageRevisions.value[ref.sourceId] ?: 0L) != imageRevision)
                            throw CancellationException("来源已更新或移除，请重新打开章节。")
                        if (pageRequests[key]?.result === requestContext[Job]) {
                            pageCache.remove(key)
                            pageCache[key] = CachedChapterPages(repositoryNanoTime(), loaded)
                            while (pageCache.size > 32) pageCache.remove(pageCache.keys.first())
                        }
                    }
                    loaded
                }).also { pageRequests[key] = it }
            shared.readers++
            shared
        }
        try {
            request.result.start()
            val loaded = request.result.await()
            if ((sourceImageRevisions.value[ref.sourceId] ?: 0L) != imageRevision)
                throw CancellationException("来源图片会话已变化，请刷新本章。")
            return loaded
        } finally {
            synchronized(unifiedMangaRepositoryStateLock) {
                request.readers--
                if (request.readers == 0) {
                    if (pageRequests[key] === request) pageRequests.remove(key)
                    // A disappearing preview must not cancel a reader/download that adopted this fetch.
                    if (!request.result.isCompleted) request.result.cancel()
                }
            }
        }
    }

    /** One task owns metadata, redirects and page bytes on the same frozen route. */
    override suspend fun prepareDownload(
        context: PlatformContext,
        mangaId: String,
        chapterId: String,
        route: DownloadRouteSnapshot,
        forceRefresh: Boolean,
    ): PreparedChapterDownload {
        val selected = route.checked()
        val ref = SourceKeys.decodeChapter(mangaId, chapterId)
        val snapshot = sourceSnapshot
        val installed = if (ref.sourceId == "copy") null else (snapshot.adapters[ref.sourceId]
            ?: throw SourceException("这个正文来源尚未安装或已移除。"))
        // Script header caches belong to this request, even while the reader uses the same script.
        val source = if (installed is ScriptBodySource) installed.forDownload() else installed
        val client = NetworkClient(route = selected)
        try {
            return withContext(Dispatchers.IO + ChapterDownloadTransport(selected, client)) {
                currentCoroutineContext().ensureActive()
                val owner = SourceKeys.manga(ref.sourceId, ref.mangaId)
                val pages = when (ref.sourceId) {
                    "copy" -> copy.downloadPages(ref.mangaId, ref.chapterId)
                    "jmcomic" -> {
                        val session = createJmDownloadSession(context, mangaId, chapterId, selected)
                            ?: throw DownloadRouteException("当前平台不支持这个来源的下载。")
                        try { session.pages() } finally { session.close() }
                    }
                    else -> requireNotNull(source).pages(owner, chapterId, forceRefresh)
                }.toList()
                currentCoroutineContext().ensureActive()
                if (ref.sourceId != "copy" && sourceSnapshot.adapters[ref.sourceId] !== installed)
                    throw CancellationException("来源已更新或移除，请重新开始下载。")
                if (pages.isEmpty()) throw SourceException("这个来源没有返回本章图片，请重试或选择其他来源。")
                val headers = if (ref.sourceId == "copy") copy.imageHeaders(ref.mangaId, ref.chapterId)
                    else requireNotNull(source).imageHeaders(owner, chapterId)
                PreparedChapterDownload(pages, headers.toMap())
            }
        } finally {
            client.close()
        }
    }

    override fun imageHeaders(mangaId: String, chapterId: String): Map<String, String> {
        // Imported chapters read files and have no provider request context.
        if (mangaId.startsWith("local:")) return emptyMap()
        if (chapterId.isBlank()) {
            val cover = SourceKeys.decodeManga(mangaId)
            if (cover.sourceId == "copy") return copy.imageHeaders(cover.mangaId, "")
            val installed = adapters[cover.sourceId] ?: return emptyMap()
            (installed as? ScriptBodySource)?.let { return it.imageHeaders(mangaId, "") }
            if (installed is PicacgBodySource) return installed.imageHeaders(mangaId, "")
            return mapOf(
                "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/124.0.0.0 Mobile Safari/537.36",
                "Referer" to installed.info.homeUrl.trimEnd('/') + "/",
                "Accept" to "image/avif,image/webp,image/*,*/*;q=0.8",
            )
        }
        val ref = SourceKeys.decodeChapter(mangaId, chapterId)
        return if (ref.sourceId == "copy") copy.imageHeaders(ref.mangaId, ref.chapterId)
        else adapters[ref.sourceId]?.imageHeaders(SourceKeys.manga(ref.sourceId, ref.mangaId), chapterId).orEmpty()
    }

    suspend fun coverPage(mangaId: String, chapterId: String, forceRefresh: Boolean = false): Page {
        val ref = SourceKeys.decodeChapter(mangaId, chapterId)
        return if (ref.sourceId == "copy") copy.coverPage(ref.mangaId, ref.chapterId, forceRefresh)
        else pages(mangaId, chapterId, forceRefresh).firstOrNull()
            ?: throw SourceException("该来源暂未返回本章封面页。")
    }

    suspend fun searchTagsFor(manga: Manga): List<MangaTag> =
        if (SourceKeys.decodeManga(manga.id).sourceId == "copy") copy.searchTagsFor(manga)
        else emptyList()

    suspend fun byAuthor(manga: Manga, author: String, page: Int = 0): MangaPage =
        if (SourceKeys.decodeManga(manga.id).sourceId == "copy") copy.byAuthor(manga, author, page)
        else throw SourceException("这个来源暂不支持按作者目录查找。", manga.sourceUrl)

    suspend fun comicUuid(mangaId: String): String {
        val ref = SourceKeys.decodeManga(mangaId)
        require(ref.sourceId == "copy") { "只有拷贝作品可以同步到拷贝账号。" }
        return copy.comicUuid(ref.mangaId)
    }

    fun close() = scope.cancel()

    private fun adapter(id: String): BodySource = adapters[id]
        ?: throw SourceException(if (id.startsWith("js_")) "此来源已移除，请重新导入该源。" else "这个正文来源尚未安装或当前版本不兼容。")

    private fun rememberRaw(detail: MangaDetail, native: Boolean = false) {
        synchronized(unifiedMangaRepositoryStateLock) {
            if (native) nativeCatalogIds.add(detail.manga.id) else nativeCatalogIds.remove(detail.manga.id)
            catalogFetchedAt.remove(detail.manga.id)
            rawCatalogs.remove(detail.manga.id)
            rawCatalogs[detail.manga.id] = detail
            while (rawCatalogs.size > 96) {
                val oldest = rawCatalogs.keys.first()
                rawCatalogs.remove(oldest)
                catalogFetchedAt.remove(oldest)
                nativeCatalogIds.remove(oldest)
            }
        }
    }

    private fun project(base: MangaDetail): MangaDetail {
        val links = profileLinks(base.manga.id)
        val adult = isAdultSource(base.manga.sourceId)
        val baseline = loadedSourceDetail(base.manga.id)
            ?: if (base.manga.sourceId == "copy") copy.cachedDetail(base.manga.id) else null
        if (baseline != null) links.filter { it.association == "automatic" && !it.sameChapterSystem && it.confirmedAt > 0L }.forEach { link ->
            val candidate = loadedSourceDetail(link.manga.id) ?: return@forEach
            if (chapterSystemMatches(baseline, candidate, adult))
                unified.confirmChapterSystem(base.manga.id, link)
        }
        val linked = links.mapNotNull { link ->
            synchronized(unifiedMangaRepositoryStateLock) { rawCatalogs[link.manga.id] }
        }
        return base.copy(chapters = unified.build(base.manga, base.chapters, linked, adultProfile = adult))
    }

    private fun startRefresh(workId: String, force: Boolean): Deferred<Unit>? = synchronized(unifiedMangaRepositoryStateLock) {
        val eligibility = sourceEligibility
        discoveries[workId]?.takeIf { it.eligibilityGeneration == eligibility.generation &&
            it.configuration == sourceConfigurationKey() && it.cacheEpoch == discoveryCacheEpoch && it.job.isActive }
            ?.let { return@synchronized it.job }
        refreshes[workId]?.takeIf { it.eligibilityGeneration == eligibility.generation && it.job.isActive }
            ?.let { return@synchronized it.job }
        refreshes[workId]?.job?.cancel()
        if (!force && wallTimeMillis() - (refreshedAt[workId] ?: 0L) in 0L until
                copy.contentCachePolicy().freshMillis(ContentCacheKind.DETAILS)) return@synchronized null
        val links = profileLinks(workId, eligibility).filter {
            it.confirmedAt > 0L && it.manga.sourceId in eligibility.ids
        }
        if (links.isEmpty()) {
            if (eligibility.generation == sourceEligibility.generation) _sourceErrors.update { it - workId }
            return@synchronized null
        }
        val job = scope.async(start = CoroutineStart.LAZY) {
            ensureEligibility(eligibility)
            val errors = supervisorScope {
                links.map { link ->
                    async {
                        try {
                            withSourceCheckSlot(workId) {
                                ensureEligibility(eligibility, link.manga.sourceId)
                                if (useDiskCache() && cachedSourceDetail(link.manga.id) == null) {
                                    catalogStore?.read(link.manga.id)?.let {
                                        ensureEligibility(eligibility, link.manga.sourceId)
                                        rememberRaw(it)
                                        _catalogRevision.update { value -> value + 1 }
                                    }
                                }
                                withTimeout(sourceCheckPreferences.timeoutSeconds.toLong() * 1_000L) {
                                    detailSource(link.manga.sourceId, link.manga.id, forceRefresh = force)
                                }
                                ensureEligibility(eligibility, link.manga.sourceId)
                            }
                            null
                        } catch (cancel: CancellationException) {
                            // A source timeout is a reported failure; external cancellation propagates.
                            if (cancel is kotlinx.coroutines.TimeoutCancellationException)
                                link.manga.id to "这个来源响应超时，保留上次可用目录。"
                            else throw cancel
                        } catch (failure: Exception) {
                            link.manga.id to (failure.message ?: "这个来源暂时不可用，保留上次目录。")
                        }
                    }
                }.mapNotNull { it.await() }.toMap()
            }
            synchronized(unifiedMangaRepositoryStateLock) {
                ensureEligibility(eligibility)
                _sourceErrors.update { current -> current + (workId to errors) }
                refreshedAt[workId] = wallTimeMillis()
                _catalogRevision.update { it + 1 }
            }
        }
        refreshes[workId] = RefreshRun(eligibility.generation, job)
        job.invokeOnCompletion { synchronized(unifiedMangaRepositoryStateLock) { if (refreshes[workId]?.job === job) refreshes.remove(workId) } }
        job.start()
        job
    }

    private companion object {
        const val MAX_SEARCH_CACHE_PAGES = 64
        const val MAX_SEARCH_CACHE_HITS = 1_200
    }
}

private val unifiedMangaRepositoryStateLock = SynchronizedObject()

// Nanosecond precision also orders overlapping forced refreshes within the same millisecond.
private val repositoryTimeOrigin = TimeSource.Monotonic.markNow()
private fun repositoryNanoTime(): Long = repositoryTimeOrigin.elapsedNow().inWholeNanoseconds
