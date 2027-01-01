package dev.mangaflow.anime.sources

import dev.mangaflow.anime.AnimeDiscoveryFormat
import dev.mangaflow.anime.AnimeDiscoveryOrder
import dev.mangaflow.anime.AnimeDiscoveryPage
import dev.mangaflow.anime.AnimeDiscoveryProvider
import dev.mangaflow.anime.AnimeDiscoveryQuery
import dev.mangaflow.anime.AnimeDocumentCodec
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.animeDoubanGenreLabels
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.anime.selectedTags
import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.NetworkFailureKind
import dev.mangaflow.net.NetworkTransferException
import dev.mangaflow.net.identity
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.DiscoveryRequestGate
import kotlinx.coroutines.withTimeoutOrNull

const val DOUBAN_PROVIDER = "anime-douban"
internal const val DOUBAN_BROWSE_PAGE_SIZE = 20

/** A successful but empty transport or a known missing catalogue page. No auth or schema failures. */
internal class IncompleteDoubanCatalogue : AnimeSourceException(
    DOUBAN_PROVIDER, AnimeSourceStage.METADATA, "豆瓣返回的动画目录不完整，请稍后重试。",
)

internal class ExpiredAnimeSearchPage : AnimeSourceException(
    DOUBAN_PROVIDER, AnimeSourceStage.SEARCH, "搜索分页已过期，请从第一页重新查找。",
)

/** The verified classification used by search and detail is disposable metadata. Publish
 * its exact encoded value before waiting on a slow backing-file write. */
internal suspend fun AnimeMetadataCache.publishDoubanSubjectForDisplay(
    key: String, result: DoubanSubjectDocument, generation: Long,
) {
    val encoded = JSONObject().put("subject", AnimeDocumentCodec.subject(result.subject))
        .put("animation", result.animation).toString()
    writeForDisplay(key, encoded, generation)
}

/** A Douban subject owns one main view; playable sources are matched by the existing source layer. */
class DoubanAnimeRepository(private val context: PlatformContext) {
    private var discoveryGate = DiscoveryRequestGate()
    internal constructor(context: PlatformContext, gate: DiscoveryRequestGate) : this(context) { discoveryGate = gate }
    init { DownloadRoutingStore.get(context) }
    private val cache = AnimeMetadataCache.get(context)
    private val cursorMutex = Mutex()
    // Pagination state remains available when the user disables the disposable metadata cache.
    private val cursors = LinkedHashMap<String, SearchCursor>()

    internal fun route(): DownloadRouteSnapshot =
        DownloadRoutingStore.activeSourceSnapshot(DOUBAN_PROVIDER, DownloadCategory.ANIME)

    internal fun browseRoute(): DownloadRouteSnapshot = route()

    suspend fun cachedSearch(query: String, page: Int): AnimeMetadataPage? = withContext(Dispatchers.Default) {
        val keyword = validateSearch(query, page)
        val requestedRoute = route()
        val generation = cache.generation
        val record = readSearch(searchKey(keyword, page, requestedRoute), page, freshOnly = false)
        checkScope(requestedRoute, generation)
        record?.value
    }

    suspend fun search(query: String, page: Int = 1, forceRefresh: Boolean = false,
        onVerified: (suspend (position: Int, subject: AnimeSubject) -> Unit)? = null): AnimeMetadataPage =
        searchWithPreview(query, page, forceRefresh, null, onVerified)

    internal suspend fun searchWithPreview(query: String, page: Int, forceRefresh: Boolean,
        onPreview: (suspend (AnimeMetadataPage) -> Unit)?,
        onVerified: (suspend (position: Int, subject: AnimeSubject) -> Unit)?): AnimeMetadataPage =
        withContext(Dispatchers.Default) {
            val runtime = ExperiencePolicyStore.get(context).state.value.runtime
            val startedAt = monotonicTimeMillis()
            val keyword = validateSearch(query, page)
            val requestedRoute = route()
            val generation = cache.generation
            val key = searchKey(keyword, page, requestedRoute)
            val requestUrl = searchPageUrl(keyword, page, requestedRoute, generation)
                ?: return@withContext AnimeMetadataPage(emptyList(), page, false)
            if (!forceRefresh) readSearch(key, page, freshOnly = onPreview == null)
                ?.takeIf { it.requestUrl == requestUrl.toString() }?.let {
                    checkScope(requestedRoute, generation)
                    if (it.fresh && it.value.error == null) {
                        rememberCursor(key, it.nextUrl, generation)
                        return@withContext it.value
                    }
                    if (it.value.items.isNotEmpty()) onPreview?.invoke(it.value)
                }
            val response = read(requestUrl, AnimeSourceStage.SEARCH, requestedRoute,
                referer = "https://www.douban.com/", timeoutMillis = runtime.doubanSearchReadSeconds.toLong() * 1_000L)
            checkScope(requestedRoute, generation)
            val document = DoubanAnimeParser.search(response.text, response.url, keyword)
            val permits = Semaphore(runtime.doubanDetailParallelism)
            val resultMutex = Mutex()
            val completed = MutableList<Result<AnimeSubject?>?>(document.candidates.size) { null }
            var stopped: AnimeSourceException? = null
            var retryAt: Long? = null
            // Return verified rows even if another detail stalls; unknown genres never become non-animation.
            withTimeoutOrNull((runtime.doubanSearchBudgetSeconds.toLong() * 1_000L - (monotonicTimeMillis() - startedAt)).coerceAtLeast(1L)) {
                coroutineScope {
                    document.candidates.mapIndexed { index, candidate -> async {
                        val result = permits.withPermit {
                            try {
                                // Retrying an incomplete page must progress past already verified subjects.
                                // Explicit subject refresh remains available through detail(forceRefresh = true).
                                val detail = readSubject(candidate.canonicalDoubanId()!!.toString(), requestedRoute,
                                    generation, forceRefresh = false) {
                                    // A denied response stops the queued HTTP fan-out. Fresh verified
                                    // local documents and already-running reads can still contribute.
                                    resultMutex.withLock { stopped }?.let { throw it }
                                }
                                Result.success(if (detail.animation) detail.subject.retainObservedMetadata(candidate) else null)
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (failure: DownloadRouteException) { throw failure }
                            catch (failure: Exception) {
                                if (failure is AnimeSourceException && failure.stopsAutomaticDiscovery) {
                                    resultMutex.withLock {
                                        // The other in-flight candidate may establish a stricter access
                                        // boundary or a later deadline. Preserve both independently.
                                        if (stopped == null || failure.requiresAccessCheck) stopped = failure
                                        failure.readPause()?.let { retryAt = maxOf(retryAt ?: it.until, it.until) }
                                    }
                                }
                                Result.failure(failure)
                            }
                        }
                        resultMutex.withLock { completed[index] = result }
                        val subject = result.getOrNull()
                        if (subject != null && onVerified != null) {
                            checkScope(requestedRoute, generation)
                            onVerified(index, subject)
                        }
                    } }.awaitAll()
                }
            }
            checkScope(requestedRoute, generation)
            val details = completed.map { it ?: Result.failure(AnimeSourceException(DOUBAN_PROVIDER,
                AnimeSourceStage.METADATA, "确认动画资料超时，请重试本页。")) }
            val items = details.mapNotNull { it.getOrNull() }.distinctBy { it.id }
            val failures = details.mapNotNull { it.exceptionOrNull() }
            val restriction = resultMutex.withLock { stopped }
            if (items.isEmpty() && restriction != null) throw restriction
            val notice = restriction?.let { dev.mangaflow.anime.animeSearchFailure(it) }
            val errors = listOfNotNull(document.error, notice ?: failures.firstOrNull()?.let {
                "${failures.size} 部作品的动画类型尚未核实，请稍后重试。"
            })
            if (items.isEmpty() && errors.isNotEmpty()) throw AnimeSourceException(DOUBAN_PROVIDER,
                AnimeSourceStage.SEARCH, errors.joinToString("\n"), cause = failures.firstOrNull())
            val value = AnimeMetadataPage(items, page, document.nextUrl != null,
                error = errors.takeIf { it.isNotEmpty() }?.joinToString("\n"), accessNotice = notice,
                retryAt = retryAt?.takeIf { it > monotonicTimeMillis() },
                accessDenied = restriction?.requiresAccessCheck == true)
            if (value.error != null) {
                // A partial verification cannot replace a completed page or its cursor.
                val previous = readSearch(key, page, freshOnly = false)?.takeIf { it.requestUrl == requestUrl.toString() }
                checkScope(requestedRoute, generation)
                if (previous != null && (previous.value.error == null || previous.value.items.size >= items.size))
                    return@withContext value
            }
            val encoded = JSONObject().put("page", page).put("url", requestUrl.toString())
                .put("next", document.nextUrl).put("error", value.error?.let { "部分资料未核实。" })
                .put("items", JSONArray(items.map(AnimeDocumentCodec::subject))).toString()
            checkScope(requestedRoute, generation)
            cache.writeForDisplay(key, encoded, generation)
            rememberCursor(key, document.nextUrl, generation)
            checkScope(requestedRoute, generation)
            value
        }

    suspend fun cachedDetail(subject: AnimeSubject): AnimeSubject? = withContext(Dispatchers.Default) {
        val id = requireSubjectId(subject)
        val requestedRoute = route()
        val generation = cache.generation
        val result = cachedSubject(id, requestedRoute, freshOnly = false)
            ?.takeIf { it.animation }?.subject
        checkScope(requestedRoute, generation)
        result?.retainObservedMetadata(subject)
    }

    suspend fun detail(subject: AnimeSubject, forceRefresh: Boolean = false): AnimeSubject = withContext(Dispatchers.Default) {
        val id = requireSubjectId(subject)
        val requestedRoute = route()
        val generation = cache.generation
        val result = readSubject(id, requestedRoute, generation, forceRefresh, needSynopsis = true)
        if (!result.animation) throw AnimeMetadataIdentityException("该豆瓣条目的真实类型不是动画，请重新选择番剧。")
        checkScope(requestedRoute, generation)
        result.subject.retainObservedMetadata(subject)
    }

    internal suspend fun cachedBrowse(query: AnimeDiscoveryQuery, page: Int, requestedRoute: DownloadRouteSnapshot?,
        freshOnly: Boolean): AnimeCachedDiscoveryPage? =
        withContext(Dispatchers.Default) {
            validateBrowse(query, page)
            val selectedRoute = requestedRoute ?: return@withContext null
            val generation = cache.generation
            val document = cache.read(browseKey(query, page, selectedRoute)) ?: return@withContext null
            if (freshOnly && !cache.isFresh(document, browseKind(query))) return@withContext null
            val result = decodeBrowse(document.text, query, page) ?: return@withContext null
            if (freshOnly && !cache.isFresh(result.fetchedAt, browseKind(query))) return@withContext null
            checkScope(selectedRoute, generation, catalogue = true)
            AnimeCachedDiscoveryPage(result, document.savedAt, selectedRoute)
        }

    internal suspend fun browse(query: AnimeDiscoveryQuery, page: Int, forceRefresh: Boolean,
        requestedRoute: DownloadRouteSnapshot): AnimeDiscoveryPage = withContext(Dispatchers.Default) {
        validateBrowse(query, page)
        val generation = cache.generation
        val key = browseKey(query, page, requestedRoute)
        checkScope(requestedRoute, generation, catalogue = true)
        if (!forceRefresh) cache.read(key)?.takeIf { cache.isFresh(it, browseKind(query)) }
            ?.let { decodeBrowse(it.text, query, page) }?.takeIf { cache.isFresh(it.fetchedAt, browseKind(query)) }?.let {
                checkScope(requestedRoute, generation, catalogue = true)
                return@withContext it
            }
        val kind = if (query.format == AnimeDiscoveryFormat.MOVIE) "movie" else "tv"
        val tags = (listOf("动画", regionTag(query.region)) + query.selectedTags + listOfNotNull(query.year?.toString()))
            .filter(String::isNotBlank).distinct()
        val sort = when (query.order) {
            AnimeDiscoveryOrder.POPULARITY -> "U"
            AnimeDiscoveryOrder.NEWEST -> "R"
            AnimeDiscoveryOrder.SCORE -> "S"
            else -> error("豆瓣不支持所选排序。")
        }
        val url = animePublicUrl("https://m.douban.com/rexxar/api/v2/$kind/recommend").newBuilder()
            .addQueryParameter("refresh", "0").addQueryParameter("start", ((page - 1L) * DOUBAN_BROWSE_PAGE_SIZE).toString())
            .addQueryParameter("count", DOUBAN_BROWSE_PAGE_SIZE.toString()).addQueryParameter("tags", tags.joinToString(","))
            .addQueryParameter("sort", sort).build()
        val runtime = ExperiencePolicyStore.get(context).state.value.runtime
        val response = discoveryGate.read(runtime.animeDiscoveryParallelism) {
            checkScope(requestedRoute, generation, catalogue = true)
            read(url, AnimeSourceStage.METADATA, requestedRoute, referer = "https://movie.douban.com/explore",
                timeoutMillis = runtime.doubanDetailReadSeconds.toLong() * 1_000L, catalogue = true)
        }
        checkScope(requestedRoute, generation, catalogue = true)
        if (response.code == 200 && response.text.isBlank()) throw IncompleteDoubanCatalogue()
        val payload = try { JSONObject(response.text) } catch (failure: Exception) {
            throw AnimeSourceException(DOUBAN_PROVIDER, AnimeSourceStage.METADATA,
                "豆瓣没有返回动画目录，可能需要原站验证，请稍后重试。", cause = failure)
        }
        val fetchedAt = wallTimeMillis()
        val result = parseBrowse(payload, query, page, fetchedAt)
        cache.writeForDisplay(key, JSONObject().put("payload", payload).put("fetchedAt", fetchedAt).toString(), generation)
        checkScope(requestedRoute, generation, catalogue = true)
        result
    }

    internal fun validateBrowse(query: AnimeDiscoveryQuery, page: Int) {
        require(query.provider == AnimeDiscoveryProvider.DOUBAN)
        require(page > 0 && (page - 1L) * DOUBAN_BROWSE_PAGE_SIZE <= Int.MAX_VALUE) { "分页位置无效。" }
        require(!query.calendar && query.weekday == null && query.season == null) { "豆瓣动画目录支持年份筛选，不提供季度或每日番表。" }
        require(query.year == null || query.year in 1..9998) { "请输入有效年份。" }
        require(query.format == null || query.format in setOf(AnimeDiscoveryFormat.SERIES, AnimeDiscoveryFormat.MOVIE)) {
            "豆瓣动画目录暂不支持这个作品形式筛选。"
        }
        require(query.region.trim() in setOf("", "日本", "大陆", "中国大陆")) { "请选择豆瓣动画目录支持的地区。" }
        require(query.selectedTags.all { it in animeDoubanGenreLabels }) { "请选择豆瓣动画目录支持的题材。" }
        require(query.order in setOf(AnimeDiscoveryOrder.POPULARITY, AnimeDiscoveryOrder.NEWEST, AnimeDiscoveryOrder.SCORE)) {
            "豆瓣动画目录支持热度、最新和评分排序。"
        }
    }

    private suspend fun readSubject(id: String, requestedRoute: DownloadRouteSnapshot, generation: Long,
        forceRefresh: Boolean, needSynopsis: Boolean = false, beforeFetch: (suspend () -> Unit)? = null): DoubanSubjectDocument {
        checkScope(requestedRoute, generation)
        if (!forceRefresh) cachedSubject(id, requestedRoute, freshOnly = true)?.takeIf {
            !needSynopsis || !it.animation || it.subject.description.isNotBlank()
        }?.let {
            checkScope(requestedRoute, generation)
            return it
        }
        beforeFetch?.invoke()
        val response = read(animePublicUrl("https://movie.douban.com/subject/$id/"), AnimeSourceStage.METADATA,
            requestedRoute, referer = "https://movie.douban.com/")
        checkScope(requestedRoute, generation)
        val result = DoubanAnimeParser.detail(response.text, response.url, id)
        cache.publishDoubanSubjectForDisplay(detailKey(id, requestedRoute), result, generation)
        checkScope(requestedRoute, generation)
        return result
    }

    private suspend fun cachedSubject(id: String, requestedRoute: DownloadRouteSnapshot, freshOnly: Boolean): DoubanSubjectDocument? {
        val document = cache.read(detailKey(id, requestedRoute)) ?: return null
        if (freshOnly && !cache.isFresh(document, ContentCacheKind.DETAILS)) return null
        return runCatching {
            val json = JSONObject(document.text)
            val subject = AnimeDocumentCodec.subject(json.getJSONObject("subject"))
            require(subject.canonicalDoubanId()?.toString() == id && subject.tags.isNotEmpty())
            DoubanSubjectDocument(subject, json.getBoolean("animation"))
        }.getOrNull()
    }

    private suspend fun read(url: HttpUrl, stage: AnimeSourceStage, requestedRoute: DownloadRouteSnapshot,
        referer: String, timeoutMillis: Long = ExperiencePolicyStore.get(context).state.value.runtime.doubanDetailReadSeconds.toLong() * 1_000L, catalogue: Boolean = false): AnimeHttpResponse {
        if ((if (catalogue) browseRoute() else route()) != requestedRoute) throw DownloadRouteException("豆瓣资料的网络线路已更改，请按当前线路重新读取。")
        val http = AnimeHttp(DOUBAN_PROVIDER, requestedRoute)
        return try {
            withTimeoutOrNull(timeoutMillis) {
                http.request(url, stage, referer = referer, sameOriginRedirects = true)
            } ?: throw AnimeSourceException(DOUBAN_PROVIDER, stage, "等待读取豆瓣资料超时，请稍后重试。",
                cause = NetworkTransferException(NetworkFailureKind.RESPONSE_TIMEOUT, "等待读取豆瓣资料超时"))
        } finally { http.close() }
    }

    private suspend fun readSearch(key: String, page: Int, freshOnly: Boolean): SearchRecord? {
        val document = cache.read(key) ?: return null
        val fresh = cache.isFresh(document, ContentCacheKind.SEARCH)
        if (freshOnly && !fresh) return null
        return runCatching {
            val json = JSONObject(document.text)
            require(json.getInt("page") == page)
            val rows = json.getJSONArray("items")
            val subjects = (0 until rows.length()).map { AnimeDocumentCodec.subject(rows.getJSONObject(it)) }
            require(subjects.all { it.canonicalDoubanId() != null &&
                it.tags.any { tag -> tag == "动画" || tag.equals("Animation", ignoreCase = true) } })
            val next = json.optString("next").takeIf { it.isNotBlank() }
            SearchRecord(AnimeMetadataPage(subjects, page, next != null,
                error = json.optString("error").takeIf { it.isNotBlank() }, fromCache = true), json.getString("url"), next, fresh)
        }.getOrNull()
    }

    private suspend fun searchPageUrl(query: String, page: Int, requestedRoute: DownloadRouteSnapshot, generation: Long): HttpUrl? {
        if (page == 1) return DoubanAnimeParser.searchUrl(query)
        val previousKey = searchKey(query, page - 1, requestedRoute)
        val previous = cursorMutex.withLock { cursors[previousKey]?.takeIf { it.generation == generation } }
            ?: readSearch(previousKey, page - 1, freshOnly = false)?.let { SearchCursor(it.nextUrl, generation) }
            ?: throw ExpiredAnimeSearchPage()
        checkScope(requestedRoute, generation)
        return previous.nextUrl?.let { value ->
            val url = animePublicUrl(value)
            val start = url.queryParameter("start")?.toLongOrNull()
            if (url.host != "www.douban.com" || url.port != 443 || url.encodedPath.trimEnd('/') != "/search" ||
                url.queryParameter("q") != query || url.queryParameter("cat") != "1002" || start == null || start <= 0L)
                throw ExpiredAnimeSearchPage()
            DoubanAnimeParser.searchUrl(query, start)
        }
    }

    private suspend fun rememberCursor(key: String, nextUrl: String?, generation: Long) = cursorMutex.withLock {
        cursors.entries.removeAll { it.value.generation != generation }
        cursors.remove(key)
        cursors[key] = SearchCursor(nextUrl, generation)
        while (cursors.size > 64) cursors.remove(cursors.keys.first())
    }

    private fun parseBrowse(payload: JSONObject, query: AnimeDiscoveryQuery, page: Int, fetchedAt: Long): AnimeDiscoveryPage {
        // An empty unfiltered directory is a failed refresh, including old empty cache
        // entries. Empty filtered searches and the actual end of a list remain valid.
        val unfiltered = page == 1 && query.year == null && query.region.isBlank() &&
            query.format == null && query.selectedTags.isEmpty()
        return DoubanAnimeParser.browse(payload, page, fetchedAt, requireItems = unfiltered)
    }

    private fun decodeBrowse(text: String, query: AnimeDiscoveryQuery, page: Int): AnimeDiscoveryPage? = runCatching {
        val document = JSONObject(text)
        val fetchedAt = document.getLong("fetchedAt")
        require(fetchedAt > 0L)
        parseBrowse(document.getJSONObject("payload"), query, page, fetchedAt)
    }.getOrNull()

    private fun requireSubjectId(subject: AnimeSubject): String = subject.canonicalDoubanId()?.toString()
        ?: throw AnimeMetadataIdentityException("请选择具有真实豆瓣身份的番剧条目。")

    private fun AnimeSubject.retainObservedMetadata(previous: AnimeSubject): AnimeSubject =
        copy(externalIds = previous.externalIds + externalIds,
            description = description.ifBlank { previous.description },
            originalTitle = originalTitle.ifBlank { previous.originalTitle },
            year = year ?: previous.year, format = format ?: previous.format,
            coverUrl = coverUrl.ifBlank { previous.coverUrl })

    private fun validateSearch(query: String, page: Int): String {
        require(page > 0) { "分页位置无效。" }
        return query.trim().also { require(it.isNotBlank() && it.length <= 180) { "请输入 1 至 180 个字的番剧名称。" } }
    }

    private fun checkScope(requestedRoute: DownloadRouteSnapshot, generation: Long, catalogue: Boolean = false) {
        if ((if (catalogue) browseRoute() else route()) != requestedRoute) throw DownloadRouteException("豆瓣资料的网络线路已更改，请按当前线路重新读取。")
        if (cache.generation != generation) throw AnimeSourceException(DOUBAN_PROVIDER, AnimeSourceStage.METADATA,
            "番剧资料缓存已更新，请重新读取。")
    }

    private fun searchKey(query: String, page: Int, route: DownloadRouteSnapshot): String =
        "douban-search:v1:${animeHash(query)}:$page:${animeHash(route.identity())}"
    private fun detailKey(id: String, route: DownloadRouteSnapshot): String = "douban-detail:v1:$id:${animeHash(route.identity())}"
    private fun browseKey(query: AnimeDiscoveryQuery, page: Int, route: DownloadRouteSnapshot): String =
        "douban-browse:v2:${JSONObject().put("order", query.order.name).put("year", query.year)
            .put("region", regionTag(query.region)).put("format", query.format?.name)
            .put("tags", JSONArray(query.selectedTags.sorted()))}:$page:${animeHash(route.identity())}"
    private fun browseKind(query: AnimeDiscoveryQuery): ContentCacheKind =
        if (query.year != null) ContentCacheKind.DISCOVERY else ContentCacheKind.RANKING
    private fun regionTag(region: String): String = if (region.trim() == "中国大陆") "大陆" else region.trim()

    private data class SearchRecord(val value: AnimeMetadataPage, val requestUrl: String, val nextUrl: String?, val fresh: Boolean)
    private data class SearchCursor(val nextUrl: String?, val generation: Long)
}
