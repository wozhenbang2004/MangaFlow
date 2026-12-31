package dev.mangaflow.novel

import dev.mangaflow.data.titleFragments
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.searchFailureMessage
import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.experience.ContentCachePreferences
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.DiscoveryRequestGate
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRoutingSettings
import dev.mangaflow.net.NetworkFailureKind
import dev.mangaflow.net.networkFailureKind
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.normalizeNfkc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** A returning root can recover its last settled page without keeping its
 * composition, requests, image painters or inactive source results alive.
 * Issued and consumed on Main. Nothing in this slot goes to saved state. */
internal class NovelCatalogueReturn(
    private val scope: CoroutineScope,
    private val policy: ExperiencePolicyStore,
    private val routes: Flow<DownloadRoutingSettings>,
    private val login: Flow<Long>,
) {
    private class Visit(val owner: String, val rows: NovelCatalogue, val expires: Long, val policy: ContentCachePreferences)
    private var last: Visit? = null
    private var expiry: Job? = null

    fun leave(owner: String, catalogue: NovelCatalogue?, versions: Map<String, NovelSourceVersion>) {
        expiry?.cancel()
        last = null
        expiry = null
        if (catalogue == null || !catalogue.owns(versions) || policy.usage.value.resources.memoryPressure == true) return
        val preferences = policy.overrides.value.contentCache
        val (snapshot, lifetime) = catalogue.detached(preferences) ?: return
        val saved = Visit(owner, snapshot, monotonicTimeMillis() + lifetime, preferences)
        last = saved
        expiry = scope.launch {
            try {
                withTimeoutOrNull(lifetime) {
                    // Route fingerprints are computed only on route/login changes,
                    // never on each device resource sample.
                    val ownership = combine(routes, login) { _, _ -> snapshot.isCurrent() }
                    combine(policy.overrides, policy.usage, ownership) { settings, usage, current ->
                        settings.contentCache != preferences || usage.resources.memoryPressure == true || !current
                    }.first { it }
                }
            } finally {
                if (last === saved) last = null
            }
        }
    }

    fun take(owner: String, term: String, feed: NovelFeed, versions: Map<String, NovelSourceVersion>): NovelCatalogue? {
        val saved = last?.takeIf { it.owner == owner } ?: return null
        last = null
        expiry?.cancel()
        expiry = null
        return saved.rows.takeIf {
            monotonicTimeMillis() < saved.expires && saved.policy == policy.overrides.value.contentCache &&
                policy.usage.value.resources.memoryPressure != true && it.query == term && it.feed == feed &&
                it.owns(versions) && it.isCurrent()
        }
    }
}

/** The visible workspace owns catalogue operations. Each source owns its own cursor and request. */
internal class NovelCatalogue(
    val query: String,
    val feed: NovelFeed,
    private val providers: List<NovelSource>,
    private val versionFor: (String) -> NovelSourceVersion,
    private val runtimePreferences: () -> dev.mangaflow.experience.ExperienceRuntimePreferences = { dev.mangaflow.experience.ExperienceRuntimePreferences() },
) {
    private val searchFragments by lazy { titleFragments(query).take(3) }
    private val fragmentSlots = DiscoveryRequestGate()
    private val discoverySlots = DiscoveryRequestGate()
    private val exactTitle by lazy { novelComparisonText(query) }
    private data class SourcePage(val rows: List<NovelBook>, val next: Int?, val lastPage: Int,
        val loadedAt: Long, val term: String, val manualOnly: Boolean)
    private data class Failure(val issue: NovelSourceFailure, val failedAt: Long)
    private class Request(val owner: Any, val job: Job, val page: Int) {
        var supplemental = false
        var slow = false
    }

    private var sources = emptyList<NovelSource>()
    private var attached = false
    private var selected by mutableStateOf<Map<String, NovelSourceVersion>>(emptyMap())
    private val versions = mutableMapOf<String, NovelSourceVersion>()
    private val pages = mutableMapOf<String, SourcePage>()
    private val failures = mutableMapOf<String, Failure>()
    private val requests = mutableMapOf<String, Request>()
    private var lifetime = 0L
    private var rowRevision = 0L
    private var publishedRevision = 0L
    private val projection = Mutex()
    private var projecting: Job? = null
    // The first frame and the subsequent request effect inspect the same
    // source change. Keep just that one strictly pruned interim presentation.
    private class Preview(
        val before: NovelBrowseState, val scope: Map<String, NovelSourceVersion>, val visible: NovelBrowseState,
    )
    private var preview: Preview? = null

    val cachedBooks get() = pages.values.sumOf { it.rows.size }
    fun hasStaleSource(live: Map<String, NovelSourceVersion>) = versions.any { (id, version) -> live[id] != version }

    fun groupFor(book: NovelBookKey): List<NovelBook>? {
        val groups = state.groups
        val group = groups.getOrNull(groups.novelRowOf(book)) ?: return null
        return group.takeIf { row -> row.all { selected[it.sourceId] == versionFor(it.sourceId) } }
    }

    var state by mutableStateOf(NovelBrowseState())
        private set

    fun owns(scope: Map<String, NovelSourceVersion>) = selected == scope
    fun isCurrent() = selected.all { (id, version) -> versionFor(id) == version }

    fun detached(policy: ContentCachePreferences): Pair<NovelCatalogue, Long>? {
        if (policy.freshMillis(cacheKind) <= 0 || publishedRevision != rowRevision ||
            state.groups.isEmpty() || !isCurrent()) return null
        val now = monotonicTimeMillis()
        val successful = pages.filterKeys { it in selected }
        val failed = failures.filterKeys { it in selected }
        // Don't create a process-sized history of deep paginated searches.
        if (successful.isEmpty() || successful.values.sumOf { it.rows.size } > 800) return null
        var lifetime = minOf(90_000L, policy.memoryIdleMinutes.takeIf { it > 0 }?.times(60_000L) ?: Long.MAX_VALUE)
        for (page in successful.values) {
            lifetime = minOf(lifetime, minOf(300_000L, policy.freshMillis(cacheKind)) - (now - page.loadedAt))
        }
        for (failure in failed.values) {
            lifetime = minOf(lifetime, minOf(30_000L, policy.freshMillis(cacheKind, failure = true)) - (now - failure.failedAt))
        }
        if (lifetime <= 0L) return null
        val copy = NovelCatalogue(query, feed, providers, versionFor, runtimePreferences)
        copy.selected = selected
        copy.versions.putAll(selected)
        copy.sources = sources
        copy.pages.putAll(successful)
        copy.failures.putAll(failed)
        copy.publish(state.groups)
        copy.state = copy.state.copy(pending = selected.keys - successful.keys - failed.keys)
        return copy to lifetime
    }

    private val cacheKind get() = when {
        query.isNotEmpty() -> ContentCacheKind.SEARCH
        feed == NovelFeed.POPULAR -> ContentCacheKind.RANKING
        else -> ContentCacheKind.DISCOVERY
    }

    private fun retained(scope: Map<String, NovelSourceVersion>) =
        selected.filter { (id, version) -> scope[id] == version }.keys

    // Apply the new ownership fence immediately, before the next frame's
    // request effect. An unrelated route change must not blank the grid.
    fun presentation(scope: Map<String, NovelSourceVersion>): NovelBrowseState {
        if (owns(scope)) return state
        preview?.takeIf { it.before === state && it.scope == scope }?.let { return it.visible }
        val retained = retained(scope)
        val groups = when {
            retained.isEmpty() -> emptyList()
            retained.size == selected.size -> state.groups
            else -> state.groups.mapNotNull { group ->
                when {
                    group.size == 1 -> group.takeIf { it.first().sourceId in retained }
                    group.all { it.sourceId in retained } -> group
                    else -> group.filter { it.sourceId in retained }.takeIf { it.isNotEmpty() }
                }
            }
        }
        return NovelBrowseState(
            groups = groups,
            pending = state.pending.intersect(retained) + (scope.keys - retained),
            errors = state.errors.filterKeys { it in retained },
            sourceCounts = state.sourceCounts.filterKeys { it in retained },
            partialTerms = state.partialTerms.filterKeys { it in retained },
            loadingPages = state.loadingPages.filterKeys { it in retained },
            supplemental = state.supplemental.intersect(retained),
            slow = state.slow.intersect(retained),
        ).also { preview = Preview(state, scope, it) }
    }

    // One query can visit several source selections. Keep inactive pages in this
    // bounded catalogue, without projecting them or letting their jobs publish.
    private fun select(scope: Map<String, NovelSourceVersion>) {
        if (selected == scope) return
        lifetime++
        val retained = retained(scope)
        val visible = presentation(scope).groups
        for (id in requests.keys - retained) requests.remove(id)?.job?.cancel()
        for ((id, version) in scope) {
            if (versions.put(id, version) != version) {
                pages.remove(id)
                failures.remove(id)
            }
        }
        selected = scope
        sources = providers.filter { it.id in scope }
        // Keep only still-owned editions on screen while the full merged index
        // is being rebuilt off Main. In particular, never display a prior login.
        rowRevision++
        publish(visible)
    }

    suspend fun fresh(policy: ContentCachePreferences, scope: Map<String, NovelSourceVersion>) = supervisorScope {
        val unchanged = if (attached) retained(scope) else emptySet()
        select(scope)
        attached = true
        val kind = cacheKind
        val freshFor = minOf(5 * 60_000L, policy.freshMillis(kind))
        val retryAfter = minOf(30_000L, policy.freshMillis(kind, failure = true))
        launch { projectRows() }
        val now = monotonicTimeMillis()
        load(sources.mapNotNull { source ->
            val page = pages[source.id]
            val failed = failures[source.id]
            when {
                source.id in unchanged && (failed != null || page != null) -> null
                failed != null -> (source to failed.issue.page).takeIf {
                    failed.issue.automatic && !failed.issue.network && now - failed.failedAt >= retryAfter
                }
                page == null -> source to 0
                // A background first-page update must not collapse a paged visit on return.
                page.lastPage == 0 && now - page.loadedAt >= freshFor -> source to 0
                else -> null
            }
        })
    }

    suspend fun refresh() = supervisorScope {
        if (state.refreshing || state.groups.isEmpty() && requests.isNotEmpty()) return@supervisorScope
        // A slow source keeps its pending request. Refreshing all providers is not
        // permission to repeat an authorization challenge or ignore a server pause.
        val candidates = sources.filter { it.id !in requests && failures[it.id]?.issue?.automatic != false }
        if (candidates.isEmpty()) return@supervisorScope
        // A previous response may have reached the page cache while its
        // projection was still in progress. Keep it even if every refresh fails.
        launch { projectRows() }
        load(candidates.map { it to 0 })
    }

    suspend fun more(manual: Boolean) {
        load(sources.mapNotNull { source ->
            pages[source.id]?.takeIf { source.id !in failures && (manual || !it.manualOnly) }
                ?.next?.let { source to it }
        })
    }

    suspend fun retry(sourceId: String, offered: NovelSourceFailure) {
        val source = sources.firstOrNull { it.id == sourceId } ?: return
        if (failures[sourceId]?.issue !== offered) return
        load(listOf(source to offered.page))
    }

    // Repeating the same search keeps successful pages, including sites that
    // returned a genuine empty result. Recheck empties only if all sites were empty.
    suspend fun repeatSearch() {
        if (query.isBlank()) return
        val failed = sources.mapNotNull { source ->
            // Resubmitting a term is not permission to retry an access or rate limit.
            failures[source.id]?.issue?.takeIf { it.automatic }?.let { source to it.page }
        }
        if (failed.isNotEmpty()) load(failed)
        else if (requests.isEmpty() && sources.none { it.id in failures || pages[it.id]?.rows?.isNotEmpty() == true }) {
            load(sources.map { it to 0 })
        }
    }

    fun cancelRequests() {
        attached = false
        invalidateRequests()
        publish()
    }

    private fun invalidateRequests() {
        lifetime++
        val interrupted = requests.values.toList()
        requests.clear()
        // Also retire the standalone catch-up projection launched on fresh/refresh.
        projecting?.cancel()
        interrupted.forEach { it.job.cancel() }
    }

    private suspend fun supplement(source: NovelSource, empty: NovelPage): Pair<String, NovelPage> = withContext(Dispatchers.IO) {
        val runtime = runtimePreferences()
        withTimeout(runtime.novelFragmentBudgetSeconds.toLong() * 1_000L) {
            var failure: Exception? = null
            for (fragment in searchFragments) {
                currentCoroutineContext().ensureActive()
                try {
                    val found = fragmentSlots.read(runtime.novelFragmentParallelism) {
                        currentCoroutineContext().ensureActive()
                        withTimeout(runtime.novelFragmentReadSeconds.toLong() * 1_000L) { source.search(fragment, 0) }
                    }
                    if (found.books.isNotEmpty()) return@withTimeout fragment to found
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    // A different spelling cannot repair an unavailable route.
                    if (!sourceFailure(source.id, 0, error).automatic || error is DownloadRouteException ||
                        error is kotlinx.coroutines.TimeoutCancellationException || networkFailureKind(error) != null) throw error
                    failure = error
                }
            }
            failure?.let { throw it }
            query to empty
        }
    }

    private suspend fun load(candidates: List<Pair<NovelSource, Int>>) = supervisorScope {
        val started = candidates.mapNotNull { (source, page) ->
            val id = source.id
            if (id in requests) return@mapNotNull null
            // A manual refresh shares the failed attempt's Retry-After with a
            // direct retry. Keep successful sibling sources independently usable.
            val retryAt = failures[id]?.issue?.retryAt
            if (retryAt != null && monotonicTimeMillis() < retryAt) return@mapNotNull null
            val version = selected[id]?.takeIf { it == versionFor(id) } ?: return@mapNotNull null
            val owner = Any()
            fun current() = requests[id]?.owner === owner && versionFor(id) == version
            val previousRows = pages[id]?.rows.orEmpty()
            val prior = if (page == 0) emptyList() else previousRows
            val firstTerm = if (page == 0) query else pages[id]?.term ?: query
            val job = launch(start = CoroutineStart.LAZY) {
                val requestScope = this
                val runtime = runtimePreferences()
                var tryingFragments = false
                var slow: Job? = null
                try {
                    val (original, canSupplement) = withContext(Dispatchers.IO) {
                        val found = discoverySlots.read(runtime.novelDiscoveryParallelism) {
                            if (query.isNotEmpty()) slow = requestScope.launch {
                                // The configured admission queue is not a slow network response.
                                delay(runtime.novelSlowMillis.toLong())
                                if (current()) { requests[id]?.slow = true; publish() }
                            }
                            withTimeout(runtime.novelFeedReadSeconds.toLong() * 1_000L) {
                                if (query.isNotBlank()) source.search(firstTerm, page) else source.feed(feed, page)
                            }
                        }
                        found to (page == 0 && query.isNotBlank() && found.books.isEmpty() && searchFragments.isNotEmpty())
                    }
                    if (!current()) return@launch
                    val (term, result) = if (canSupplement) {
                        tryingFragments = true
                        requests[id]?.supplemental = true
                        publish()
                        supplement(source, original)
                    } else firstTerm to original
                    slow?.cancel()
                    if (!current()) return@launch
                    // Share the published lookup only when it includes every cached
                    // page. A concurrent reply may still be waiting for projection.
                    val committed = if (page != 0 && publishedRevision == rowRevision)
                        state.groups as? NovelCatalogueRows else null
                    val accepted = withContext(Dispatchers.Default) {
                        val existing = mutableSetOf<NovelBookKey>()
                        if (committed == null) for ((index, candidate) in prior.withIndex()) {
                            if (index % 128 == 0) ensureActive()
                            existing.add(candidate.key)
                        }
                        fun known(key: NovelBookKey) = key.sourceId == id &&
                            (key in existing || committed != null && committed.rowOf(key) >= 0)
                        // Reuse normalization only within the same source version and for a
                        // complete book match. A changed jacket, chapter or URL must propagate.
                        var acceptedCount = 0
                        val appended = result.books.mapIndexedNotNull { index, book ->
                            if (index % 128 == 0) ensureActive()
                            if (book.sourceId != id || book.id.isBlank() || book.title.isBlank()) return@mapIndexedNotNull null
                            val key = book.key
                            if (committed != null && committed.rowOf(key) >= 0 || !existing.add(key))
                                return@mapIndexedNotNull null
                            val old = if (page == 0) previousRows.getOrNull(acceptedCount++) else null
                            if (old != null && old == book) old else book
                        }
                        if (result.books.isNotEmpty() && appended.isEmpty() &&
                            result.books.none { it.title.isNotBlank() && known(it.key) }) {
                            throw SourceException("作品条目格式异常。")
                        }
                        val next = when {
                            !result.hasMore -> null
                            appended.isNotEmpty() -> result.confirmedNextPage?.takeIf { it > page } ?: page + 1
                            // Only a known book from this source plus a real advancing link can
                            // keep the manual action alive after a wholly overlapping page.
                            else -> result.confirmedNextPage?.takeIf { cursor ->
                                cursor > page && result.books.any { it.title.isNotBlank() && known(it.key) }
                            }
                        }
                        val rows = when {
                            appended.isEmpty() -> prior
                            page == 0 && appended.size == previousRows.size &&
                                appended.indices.all { appended[it] === previousRows[it] } -> previousRows
                            prior.isEmpty() -> appended
                            else -> prior + appended
                        }
                        SourcePage(rows, next, page, monotonicTimeMillis(), term,
                            manualOnly = next != null && appended.isEmpty())
                    }
                    if (current()) {
                        val previous = pages.put(id, accepted)
                        failures.remove(id)
                        // Cursor and retry state still publish in finally; unchanged rows need no new grouping.
                        if (previous?.rows.orEmpty() !== accepted.rows) rowRevision++
                        projectRows()
                    }
                } catch (failure: Exception) {
                    // A transport timeout is a failure of this source. Cancellation of
                    // this screen or query must still propagate without a failure row.
                    currentCoroutineContext().ensureActive()
                    if (current()) failures[id] = Failure(sourceFailure(id, page, failure, tryingFragments), monotonicTimeMillis())
                } finally {
                    slow?.cancel()
                    if (requests[id]?.owner === owner) {
                        requests.remove(id)
                        publish()
                    }
                }
            }
            requests[id] = Request(owner, job, page)
            job
        }
        publish()
        started.forEach { it.start() }
    }

    // Network requests remain independent. Concurrent replies share one projection of
    // the newest per-site pages instead of allocating a copy of every row per reply.
    private suspend fun projectRows(): Unit = projection.withLock {
        val revision = rowRevision
        if (!attached || revision == publishedRevision) return@withLock
        projecting = currentCoroutineContext()[Job]
        try {
            publishRows(revision)
        } finally {
            projecting = null
        }
    }

    private suspend fun publishRows(revision: Long) {
        val owner = lifetime
        val lists = sources.map { pages[it.id]?.rows.orEmpty() }
        val previous = state.groups
        val groups = withContext(Dispatchers.Default) {
            val context = coroutineContext
            // Ordinary pages already carry the edition index. A temporary, source-pruned
            // presentation may lack it until the new projection is published.
            val anchors = if (previous is NovelCatalogueRows) null else buildMap<NovelBookKey, Int> {
                previous.forEachIndexed { index, group ->
                    if (index % 128 == 0) context.ensureActive()
                    put(group.first().key, index)
                }
            }
            val rows = groupNovelResults(lists, if (query.isNotBlank()) exactTitle else null) { key ->
                if (anchors != null) anchors[key]
                else previous.novelRowOf(key).takeIf { it >= 0 && previous[it].first().key == key }
            }
            indexedNovelRows(rows, previous)
        }
        if (owner == lifetime && revision == rowRevision && publishedRevision != revision) {
            publishedRevision = revision
            publish(groups)
        }
    }

    private fun publish(groups: List<List<NovelBook>> = state.groups) {
        preview = null
        val displayed = pages.filterKeys { it in selected }
        val available = displayed.filter { (id, page) -> page.next != null && id !in requests && id !in failures }.values
        state = NovelBrowseState(
            groups, requests.keys.toSet(), failures.filterKeys { it in selected }.mapValues { it.value.issue },
            hasMore = available.isNotEmpty(), canLoadOnScroll = available.any { !it.manualOnly },
            sourceCounts = displayed.mapValues { it.value.rows.size },
            refreshing = requests.any { (id, request) -> request.page == 0 && id in displayed },
            partialTerms = displayed.filterValues { it.term != query && it.rows.isNotEmpty() }.mapValues { it.value.term },
            loadingPages = requests.mapValues { it.value.page },
            grouping = rowRevision != publishedRevision && displayed.values.any { it.rows.isNotEmpty() },
            supplemental = requests.filterValues { it.supplemental }.keys,
            slow = requests.filterValues { it.slow }.keys,
        )
    }
}

private fun sourceFailure(id: String, page: Int, failure: Exception, supplemental: Boolean = false): NovelSourceFailure {
    val response = failure as? SourceException
    val status = response?.httpStatus
    val restricted = failure is NovelAccessException || status == 401 || status == 403
    val limited = status == 209 || status == 210 || status == 429 || status == 503 ||
        (response?.retryAfterSeconds ?: 0L) > 0L
    val login = failure.needsNovelAccount(id) || id == "wenku8" && status == 401
    val message = when {
        login -> failure.message?.takeIf { failure is NovelAccessException } ?: "请检查文库账号连接。"
        status == 401 -> "来源要求登录，请在原站核对账号。"
        status == 403 -> "来源拒绝访问，请在原站核对权限。"
        limited -> failure.novelReadMessage("来源限制本次查询。")
        failure is NovelAccessException && failure.signInRequired -> "请前往原站登录后再试。"
        failure is NovelAccessException -> "请前往原站确认访问或验证要求。"
        networkFailureKind(failure) == NetworkFailureKind.NO_NETWORK -> "设备当前离线，联网后可手动重试。"
        failure is CancellationException && failure !is kotlinx.coroutines.TimeoutCancellationException ->
            "来源查询中断，请重新尝试。"
        else -> searchFailureMessage(failure)
    }
    val reason = when {
        restricted || limited -> "受限"
        failure is kotlinx.coroutines.TimeoutCancellationException -> "超时"
        else -> "失败"
    }
    val detail = if (supplemental) "原词没有匹配，分词检索未完成。$message" else message
    return NovelSourceFailure(page, detail, automatic = !restricted && !limited, account = login, reason = reason,
        network = !restricted && !limited && failure.novelConnectionFailure(),
        retryAt = failure.novelRetryAt())
}

private data class NativeTitle(val name: String, val edition: Set<String>)
private data class AttributedTitle(val title: NativeTitle, val author: String)

private class AttributedGroup(val books: List<NovelBook>) {
    var alternative: AttributedGroup? = null
    var ambiguous = false

    fun consider(other: AttributedGroup) {
        if (alternative == null) alternative = other
        else if (alternative !== other) ambiguous = true
    }
}

private suspend fun groupNovelResults(
    lists: List<List<NovelBook>>,
    exactTitle: String?,
    formerRank: (NovelBookKey) -> Int?,
): List<List<NovelBook>> {
    val ordered = ArrayList<NovelBook>(lists.sumOf { it.size })
    for (index in 0 until (lists.maxOfOrNull { it.size } ?: 0)) {
        if (index % 64 == 0) currentCoroutineContext().ensureActive()
        for (list in lists) list.getOrNull(index)?.let { ordered.add(it) }
    }
    return groupNovelEditions(ordered, exactTitle, formerRank)
}

/** Both entry points supply one already-authorized, deduplicated snapshot.
 * Inspect the whole title bucket before assigning an uncredited card. A late
 * arrival must be able to undo an earlier apparent match. Never compare each
 * same-named item against an ever-growing list of tentative groups. */
internal suspend fun groupNovelEditions(
    ordered: List<NovelBook>, query: String? = null, formerRank: (NovelBookKey) -> Int? = { null },
): List<List<NovelBook>> {
    val context = currentCoroutineContext()
    val buckets = linkedMapOf<NativeTitle, MutableList<NovelBook>>()
    var aliasesPresent = false
    ordered.forEachIndexed { index, book ->
        if (index % 128 == 0) context.ensureActive()
        val identity = book.workIdentity
        if (identity.usable) {
            buckets.getOrPut(NativeTitle(identity.title, identity.edition)) { ArrayList(1) }.add(book)
            if (identity.confirmedAliases.isNotEmpty()) aliasesPresent = true
        }
    }
    val byEdition = mutableMapOf<NovelBookKey, List<NovelBook>>()
    val attributed = mutableMapOf<AttributedTitle, AttributedGroup>()
    for ((title, namesakes) in buckets) {
        context.ensureActive()
        if (namesakes.size == 1) {
            if (aliasesPresent) {
                val writer = namesakes.first().workIdentity.author
                if (writer.isNotEmpty()) attributed[AttributedTitle(title, writer)] = AttributedGroup(namesakes)
            }
            continue
        }
        val writers = namesakes.mapNotNullTo(mutableSetOf()) { it.workIdentity.author.takeIf(String::isNotBlank) }
        val conflict = writers.size > 1
        val byWriter = if (conflict) namesakes.groupBy { it.workIdentity.author }
            else mapOf(writers.singleOrNull().orEmpty() to namesakes)
        for ((writer, group) in byWriter) {
            if (writer.isEmpty() && (conflict || title.name.length < 4)) continue
            val sites = group.groupingBy(NovelBook::sourceId).eachCount()
            val distinct = group.filter {
                sites[it.sourceId] == 1 && (title.name.length >= 4 || it.workIdentity.author.isNotEmpty())
            }
            if (distinct.size > 1) for (book in distinct) byEdition[book.key] = distinct
            // An alternate name needs the complete byline on every card, a
            // unique id per site and a direct link to another displayed name.
            if (aliasesPresent && writer.isNotEmpty() && distinct.size == group.size &&
                group.all { it.workIdentity.author == writer }) {
                attributed[AttributedTitle(title, writer)] = AttributedGroup(group)
            }
        }
    }
    for ((name, group) in attributed) {
        context.ensureActive()
        for (alias in group.books.first().workIdentity.confirmedAliases) {
            if (group.books.any { alias !in it.workIdentity.confirmedAliases }) continue
            val other = attributed[AttributedTitle(NativeTitle(alias, name.title.edition), name.author)] ?: continue
            if (other === group || other.books.any { left -> group.books.any { it.sourceId == left.sourceId } }) continue
            group.consider(other)
            other.consider(group)
        }
    }
    // Pair a unique reciprocal proposal once. A↔B↔C does not establish A↔C.
    for (group in attributed.values) {
        val other = group.alternative ?: continue
        if (group.ambiguous || other.ambiguous || other.alternative !== group) continue
        val joined = group.books + other.books
        for (book in joined) byEdition[book.key] = joined
        other.alternative = null
    }

    // Stable bands keep native order among equally relevant works. Discovery
    // never changes rank because a card happens to have a translated name.
    val term = query?.takeIf(String::isNotEmpty)
    val bands = Array(if (term == null) 1 else 6) { mutableListOf<List<NovelBook>>() }
    val handled = mutableSetOf<NovelBookKey>()
    ordered.forEachIndexed { index, book ->
        if (index % 128 == 0) context.ensureActive()
        if (book.key in handled) return@forEachIndexed
        val group = byEdition[book.key]
        val row = if (group == null) listOf(book) else {
            var anchor = book
            var best = Int.MAX_VALUE
            for (edition in group) {
                val rank = formerRank(edition.key) ?: continue
                if (rank < best) {
                    best = rank
                    anchor = edition
                }
            }
            buildList(group.size) {
                add(anchor)
                for (edition in group) {
                    handled.add(edition.key)
                    if (edition !== anchor) add(edition)
                }
            }
        }
        val band = if (term == null) 0 else row.minOf { edition ->
            val identity = edition.workIdentity
            when {
                identity.title == term -> 0
                term in identity.aliases -> 1
                identity.title.startsWith(term) -> 2
                identity.author == term || '、' in identity.author && term in identity.author.split('、') -> 3
                term in identity.title || identity.aliases.any { term in it } -> 4
                else -> 5
            }
        }
        bands[band].add(row)
    }
    return if (bands.size == 1) bands[0] else bands.flatMap { it }
}

private val novelComparisonSpaces = Regex("[\\s\\u3000]+")
internal fun novelComparisonText(value: String) =
    normalizeNfkc(value.trim()).lowercase().replace(novelComparisonSpaces, "")
