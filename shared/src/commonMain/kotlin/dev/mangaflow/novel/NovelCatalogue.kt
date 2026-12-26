package dev.mangaflow.novel

import dev.mangaflow.data.titleFragments
import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.experience.ContentCachePreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.normalizeNfkc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The visible workspace owns catalogue operations. Each source owns its own cursor and request. */
internal class NovelCatalogue(
    val query: String,
    private val feed: NovelFeed,
    val sources: List<NovelSource>,
) {
    private val searchFragments by lazy { titleFragments(query).take(3) }
    private val exactTitle by lazy { novelComparisonText(query) }
    private data class SourcePage(val rows: List<Candidate>, val next: Int?, val lastPage: Int,
        val loadedAt: Long, val term: String, val manualOnly: Boolean)
    private data class Failure(val page: Int, val message: String, val failedAt: Long)
    private data class Request(val owner: Any, val job: Job, val refreshing: Boolean)

    private val pages = mutableMapOf<String, SourcePage>()
    private val failures = mutableMapOf<String, Failure>()
    private val requests = mutableMapOf<String, Request>()
    private var lifetime = 0L
    private var rowRevision = 0L
    private var publishedRevision = 0L
    private val projection = Mutex()
    // Maps directly to existing groups. Only a published revision may replace the lookup.
    private var editions: Map<NovelBookKey, List<NovelBook>> = emptyMap()
    fun groupFor(book: NovelBookKey): List<NovelBook>? = editions[book]

    var state by mutableStateOf(NovelBrowseState(pending = sources.mapTo(linkedSetOf(), NovelSource::id)))
        private set

    suspend fun fresh(policy: ContentCachePreferences) = supervisorScope {
        val kind = when {
            query.isNotEmpty() -> ContentCacheKind.SEARCH
            feed == NovelFeed.POPULAR -> ContentCacheKind.RANKING
            else -> ContentCacheKind.DISCOVERY
        }
        val freshFor = minOf(5 * 60_000L, policy.freshMillis(kind))
        val retryAfter = minOf(30_000L, policy.freshMillis(kind, failure = true))
        launch { projectRows() }
        val now = monotonicTimeMillis()
        load(sources.mapNotNull { source ->
            val page = pages[source.id]
            val failed = failures[source.id]
            when {
                failed != null -> (source to failed.page).takeIf { now - failed.failedAt >= retryAfter }
                page == null -> source to 0
                // A background first-page update must not collapse a paged visit on return.
                page.lastPage == 0 && now - page.loadedAt >= freshFor -> source to 0
                else -> null
            }
        })
    }

    suspend fun refresh() {
        // Display the last valid rows while the fresh first pages are in flight.
        // Invalidated requests can neither publish nor remove their replacements.
        invalidateRequests()
        load(sources.map { it to 0 })
    }

    suspend fun more(manual: Boolean) {
        load(sources.mapNotNull { source ->
            pages[source.id]?.takeIf { source.id !in failures && (manual || !it.manualOnly) }
                ?.next?.let { source to it }
        })
    }

    suspend fun retry(sourceId: String) {
        val source = sources.firstOrNull { it.id == sourceId } ?: return
        val failedPage = failures[sourceId]?.page ?: return
        load(listOf(source to failedPage))
    }

    fun cancelRequests() {
        invalidateRequests()
        publish()
    }

    private fun invalidateRequests() {
        lifetime++
        val interrupted = requests.values.toList()
        requests.clear()
        interrupted.forEach { it.job.cancel() }
    }

    private suspend fun load(candidates: List<Pair<NovelSource, Int>>) = supervisorScope {
        val started = candidates.mapNotNull { (source, page) ->
            val id = source.id
            if (id in requests) return@mapNotNull null
            val owner = Any()
            val prior = if (page == 0) emptyList() else pages[id]?.rows.orEmpty()
            val firstTerm = if (page == 0) query else pages[id]?.term ?: query
            val job = launch(start = CoroutineStart.LAZY) {
                try {
                    val (term, result) = withContext(Dispatchers.IO) {
                        var used = firstTerm
                        var found = if (query.isNotBlank()) source.search(used, page) else source.feed(feed, page)
                        if (page == 0 && query.isNotBlank() && found.books.isEmpty()) {
                            currentCoroutineContext().ensureActive()
                            for (fragment in searchFragments) {
                                currentCoroutineContext().ensureActive()
                                used = fragment
                                found = source.search(fragment, page)
                                if (found.books.isNotEmpty()) break
                            }
                        }
                        used to found
                    }
                    val accepted = withContext(Dispatchers.Default) {
                        val existing = prior.mapTo(mutableSetOf()) { it.book.key }
                        val appended = result.books.mapNotNull { book ->
                            book.takeIf {
                                it.sourceId == id && it.id.isNotBlank() && it.title.isNotBlank() && existing.add(it.key)
                            }?.let(::Candidate)
                        }
                        val next = when {
                            !result.hasMore -> null
                            appended.isNotEmpty() -> page + 1
                            // Only a known book from this source plus a real advancing link can
                            // keep the manual action alive after a wholly overlapping page.
                            else -> result.confirmedNextPage?.takeIf { cursor ->
                                cursor > page && result.books.any { it.title.isNotBlank() && it.key in existing }
                            }
                        }
                        val rows = if (appended.isEmpty()) prior else prior + appended
                        SourcePage(rows, next, page, monotonicTimeMillis(), term,
                            manualOnly = next != null && appended.isEmpty())
                    }
                    if (requests[id]?.owner === owner) {
                        val previous = pages.put(id, accepted)
                        failures.remove(id)
                        // Cursor and retry state still publish in finally; unchanged rows need no new grouping.
                        if (previous?.rows !== accepted.rows) rowRevision++
                        projectRows()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (requests[id]?.owner === owner) failures[id] =
                        Failure(page, failure.novelMessage("来源暂时不可用"), monotonicTimeMillis())
                } finally {
                    if (requests[id]?.owner === owner) {
                        requests.remove(id)
                        publish()
                    }
                }
            }
            requests[id] = Request(owner, job, refreshing = page == 0 && pages[id] != null)
            job
        }
        publish()
        started.forEach { it.start() }
    }

    // Network requests remain independent. Concurrent replies share one projection of
    // the newest per-site pages instead of allocating a copy of every row per reply.
    private suspend fun projectRows(): Unit = projection.withLock {
        val revision = rowRevision
        if (revision == publishedRevision) return@withLock
        val owner = lifetime
        val lists = sources.map { pages[it.id]?.rows.orEmpty() }
        val previous = state.groups
        val (groups, lookup) = withContext(Dispatchers.Default) {
            val anchors = buildMap<NovelBookKey, Int> {
                previous.forEachIndexed { index, group -> put(group.first().key, index) }
            }
            val rows = groupNovelResults(lists, anchors, if (query.isNotBlank()) exactTitle else null)
            val index = buildMap<NovelBookKey, List<NovelBook>>(rows.size) {
                for (row in rows) for (book in row) put(book.key, row)
            }
            rows to index
        }
        if (owner == lifetime && revision == rowRevision && publishedRevision != revision) {
            publishedRevision = revision
            editions = lookup
            publish(groups)
        }
    }

    private fun publish(groups: List<List<NovelBook>> = state.groups) {
        val available = pages.filter { (id, page) -> page.next != null && id !in requests && id !in failures }.values
        state = NovelBrowseState(
            groups, requests.keys.toSet(), failures.mapValues { it.value.message },
            hasMore = available.isNotEmpty(), canLoadOnScroll = available.any { !it.manualOnly },
            sourceCounts = pages.mapValues { it.value.rows.size }, refreshing = requests.values.any { it.refreshing },
            partialTerms = pages.filterValues { it.term != query && it.rows.isNotEmpty() }.mapValues { it.value.term },
        )
    }
}

private data class Candidate(val book: NovelBook) {
    val title = novelComparisonText(book.title).ifEmpty { book.sourceId + "/" + book.id }
    val author = novelComparisonText(book.author)
}

/** Share a result row only for a display candidate. Each edition keeps its native identity. */
private fun groupNovelResults(
    lists: List<List<Candidate>>,
    formerRepresentatives: Map<NovelBookKey, Int>,
    exactTitle: String?,
): List<List<NovelBook>> {
    val byTitle = linkedMapOf<String, MutableList<MutableList<Candidate>>>()
    for (index in 0 until (lists.maxOfOrNull { it.size } ?: 0)) {
        for (list in lists) {
            val candidate = list.getOrNull(index) ?: continue
            val groups = byTitle.getOrPut(candidate.title) { mutableListOf() }
            val match = groups.singleOrNull { group ->
                group.none { it.book.sourceId == candidate.book.sourceId } &&
                    (candidate.author.isBlank() || group.all { it.author.isBlank() || it.author == candidate.author })
            }
            if (match != null) match.add(candidate) else groups += mutableListOf(candidate)
        }
    }
    // Only search promotes an exact normalized title. Keep all other titles and each
    // provider's native browse order intact, including editions that could not be merged.
    val exact = exactTitle?.let { byTitle.remove(it) }
    val ordered = if (exact == null) byTitle.values.asSequence()
        else sequenceOf(exact) + byTitle.values.asSequence()
    return buildList(byTitle.size + (exact?.size ?: 0)) {
        for (groups in ordered) for (group in groups) {
            if (group.size == 1) {
                add(listOf(group[0].book))
                continue
            }
            // Retain the earliest former anchor, then the source order of all other editions.
            var first = 0
            var earliest = Int.MAX_VALUE
            for (i in group.indices) {
                val rank = formerRepresentatives[group[i].book.key] ?: continue
                if (rank < earliest) {
                    first = i
                    earliest = rank
                }
            }
            val editions = ArrayList<NovelBook>(group.size)
            editions.add(group[first].book)
            for (i in group.indices) if (i != first) editions.add(group[i].book)
            add(editions)
        }
    }
}

private val novelComparisonSpaces = Regex("[\\s\\u3000]+")
private fun novelComparisonText(value: String) =
    normalizeNfkc(value.trim()).lowercase().replace(novelComparisonSpaces, "")
