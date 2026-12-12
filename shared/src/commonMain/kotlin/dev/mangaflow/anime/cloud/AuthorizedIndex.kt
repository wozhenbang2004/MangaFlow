package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.animeWorkTitleKey
import dev.mangaflow.data.bodySourceSearchTerms
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.storage.*
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

internal class ShareHint(val type: String, val label: String, val url: String, val code: String = "") {
    val host get() = url.toHttpUrlOrNull()?.host.orEmpty()
    val website by lazy { resolveWebsite() }
    override fun toString() = "ShareHint($host)"
}

internal data class IndexState(val saved: List<ShareHint> = emptyList(), val hits: List<ShareHint> = emptyList(),
    val busy: Boolean = false, val error: String? = null) {
    val rows = mergeCloudShares(saved + hits)
}

internal fun interface SearchProvider {
    suspend fun find(query: String, refresh: Boolean): List<ShareHint>
}

/** This API only receives catalogue words, never the account list or a file path. */
private class PanSou(private val endpoint: String, private val token: String?) : SearchProvider {
    override suspend fun find(query: String, refresh: Boolean): List<ShareHint> {
        val request = Request.Builder().url(endpoint).post(RequestBody(buildJsonObject {
            put("kw", query)
            put("refresh", refresh)
        }.toString().encodeToByteArray(), "application/json"))
        if (!token.isNullOrBlank()) request.header("Authorization", "Bearer $token")
        val client = NetworkClient(callTimeoutMillis = 10_000L)
        val response = try { client.execute(request.build(), 3L * 1024 * 1024) } finally { client.close() }
        check(response.code == 200) { "网盘搜索暂不可用" }
        val root = Json.parseToJsonElement(response.text()).jsonObject
        check(root["code"]?.jsonPrimitive?.intOrNull == 0) { "网盘搜索暂不可用" }
        val data = root["data"] as? JsonObject ?: return emptyList()
        val groups = data["merged_by_type"] as? JsonObject ?: return emptyList()
        return groups.flatMap { (kind, rows) ->
            (rows as? JsonArray).orEmpty().mapNotNull { raw ->
                val row = raw as? JsonObject ?: return@mapNotNull null
                val url = (row["url"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                if (!allowedLink(url)) return@mapNotNull null
                ShareHint(kind.take(24), (row["note"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim().take(150),
                    url, (row["password"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim().take(128))
            }
        }.distinctBy { it.url }
    }
}

/** Anonymous, documented search at https://www.pansousuo.com/api-docs. */
private object PublicCloudSearch : SearchProvider {
    override suspend fun find(query: String, refresh: Boolean): List<ShareHint> {
        val url = "https://www.pansousuo.com/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query).addQueryParameter("sort", "hot").build()
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        val client = NetworkClient(callTimeoutMillis = 9_000L)
        val response = try { client.execute(request, 2L * 1024 * 1024) } finally { client.close() }
        check(response.code == 200)
        val results = Json.parseToJsonElement(response.text()).jsonObject["items"] as? JsonArray
            ?: error("网盘搜索暂不可用")
        return results.mapNotNull { raw ->
            val row = raw as? JsonObject ?: return@mapNotNull null
            val link = (row["share_url"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            if (!allowedLink(link)) return@mapNotNull null
            ShareHint((row["pan"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                (row["title"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim().take(180), link,
                (row["access_code"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim().take(128))
        }
    }
}

private fun allowedLink(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    return url.length <= 4096 && parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty()
}

// The service documents unauthenticated search at https://pansou.app/api.
private const val BuiltInIndex = "https://pansou.app/api/search"
private const val ResultsFreshMs = 30 * 60 * 1000L
private const val EmptyFreshMs = 3 * 60 * 1000L

/** Share codes and bookmarks stay in protected local storage. */
internal class AuthorizedIndex(private val context: PlatformContext) {
    private val disk = preferences(context, "anime_authorized_index")
    private val config = Mutex()
    private val revision = MutableStateFlow(0)
    val changes = revision.asStateFlow()
    val endpoint get() = disk.getString("endpoint").orEmpty()
    private val serviceKey get() = "anime.index." + animeHash(endpoint)
    private val guard = StorageLock()
    private val jobs = dev.mangaflow.background.ApplicationOperations.get(context).scope
    val documents = DocumentIndex(context, jobs)

    fun watch(detail: AnimeDetail, refresh: Boolean = false): Flow<IndexState> {
        documents.refreshBuiltIn(force = refresh)
        val matching = CloudShareMatching(detail)
        // WPS publishes overlapping snapshots as it mounts each block. Keep scores for
        // this work and this collection only, independently of URL and access-code edits.
        val matches = flow {
            val scores = mutableMapOf<String, Int>()
            emit(emptyList<ShareHint>() to false)
            documents.catalog.collect { catalog ->
                emit(catalog.matching(matching, scores) to catalog.unavailable)
            }
        }.distinctUntilChanged()
        val remote = search(detail, matching, refresh)
        return flow {
            val scores = mutableMapOf<String, Int>()
            combine(remote, matches, documents.builtInRead, documents.readError) { search, (local, unavailable), scan, issue ->
                // At equal relevance, a full remote result page should not displace the user's documents.
                search.copy(hits = mergeCloudShares(matching.order(local + search.hits, scores)).take(80),
                    error = listOfNotNull(search.error, issue, "本地资源暂时无法读取".takeIf { unavailable })
                        .joinToString("，").ifEmpty { null },
                    busy = search.busy || scan != null)
            }.collect { emit(it) }
        }.flowOn(Dispatchers.Default)
    }

    private fun providers(server: String): List<SearchProvider> = buildList {
        add(PublicCloudSearch)
        add(PanSou(BuiltInIndex, null))
        if (server.isNotEmpty() && server != BuiltInIndex) {
            val token = runCatching { readSecret(context, serviceKey) }
            if (token.isSuccess) add(PanSou(server, token.getOrNull()))
        }
    }

    /** Only submitted public title words go to providers. Local rows and share codes never become queries. */
    fun watchQuery(query: String, refresh: Boolean, aliases: Flow<List<String>>): Flow<IndexState> = flow {
        val term = query.trim()
        fun publicTitle(value: String) = value.length in 1..120 && !value.contains("://") &&
            !value.contains("提取码") && !value.contains("访问码") && !value.contains("密码")
        if (!publicTitle(term) || animeWorkTitleKey(term).isBlank()) {
            emit(IndexState())
            return@flow
        }
        val initial = bodySourceSearchTerms(term)
        val terms = aliases.distinctUntilChanged().map { names ->
            (initial + names.filter(::publicTitle)).distinct()
        }.distinctUntilChanged()
        documents.refreshBuiltIn(force = refresh)
        val remote = config.withLock { providers(endpoint) }.map { provider ->
            flow {
                emit(IndexState(busy = true))
                val searched = mutableSetOf<String>()
                var missed = false
                var hits = emptyList<ShareHint>()
                terms.collect { names ->
                    // A late original name can rescue a miss without restarting a successful provider.
                    if (hits.isNotEmpty()) return@collect
                    val extra = names.filterNot { it in searched }
                    if (extra.isEmpty()) return@collect
                    emit(IndexState(busy = true))
                    for (name in extra) {
                        searched += name
                        try {
                            hits = provider.find(name, refresh).filter { it.website != null }
                            if (hits.isNotEmpty()) break
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { missed = true }
                    }
                    emit(IndexState(hits = hits, error = "部分网盘来源未响应".takeIf { missed && hits.isEmpty() }))
                }
            }
        }
        val network = combine(remote) { results ->
            IndexState(hits = results.flatMap { it.hits }, busy = results.any { it.busy },
                error = results.firstNotNullOfOrNull { it.error })
        }
        val labels = mutableMapOf<String, String>()
        val local = combine(documents.catalog, terms) { catalog, names ->
            val keys = names.map(::animeWorkTitleKey).filter(String::isNotBlank).distinct()
            val found = catalog.sources.flatMap { it.links }.filter { row ->
                val title = labels.getOrPut(row.label) { animeWorkTitleKey(row.label) }
                keys.any { it in title } && row.website != null
            }
            found to catalog.unavailable
        }.distinctUntilChanged()
        emitAll(combine(network, local, documents.builtInRead, documents.readError) { online, (rows, unavailable), scan, issue ->
            IndexState(hits = mergeCloudShares(rows + online.hits),
                busy = online.busy || scan != null,
                error = listOfNotNull(online.error, issue, "本地资源暂时无法读取".takeIf { unavailable })
                    .joinToString("，").ifEmpty { null })
        })
    }.flowOn(Dispatchers.IO)

    private class Lookup(val key: String, val state: MutableStateFlow<IndexState> = MutableStateFlow(IndexState()), var job: Job? = null)
    private val recent = linkedMapOf<String, Lookup>()

    suspend fun configure(input: String, token: String) = withContext(Dispatchers.IO) {
        val base = input.trim().trimEnd('/')
        val address = if (base.isBlank()) "" else {
            val url = base.toHttpUrlOrNull()
            require(allowedLink(base) && url?.query == null && url?.fragment == null) { "请填写索引服务的 HTTPS 根地址" }
            if (base.endsWith("/api/search")) base else "$base/api/search"
        }
        config.withLock {
            val old = serviceKey
            val key = "anime.index." + animeHash(address)
            if (address.isNotEmpty() && token.isNotBlank()) writeSecret(context, key, token.trim())
            else deleteSecret(context, key)
            disk.edit().putString("endpoint", address).apply()
            if (old != key) deleteSecret(context, old)
            val edit = disk.edit()
            cachedKeys().forEach {
                deleteSecret(context, it)
                edit.remove("$it.time").remove("$it.partial")
            }
            edit.remove("recent").apply()
            synchronized(guard) {
                recent.values.forEach { it.job?.cancel() }
                recent.clear()
            }
            revision.value++
        }
    }

    private fun search(detail: AnimeDetail, matching: CloudShareMatching, refresh: Boolean): StateFlow<IndexState> = synchronized(guard) {
        val id = detail.subject.id
        val server = endpoint
        val key = "anime.hints." + animeHash("3\u0000" + server + "\u0000" + id + "\u0000" +
            matching.queries.joinToString("\u0000"))
        val previous = recent.remove(id)
        val row = if (previous != null && previous.key == key) previous else {
            previous?.job?.cancel()
            Lookup(key)
        }
        recent[id] = row
        while (recent.size > 8) recent.remove(recent.keys.first())?.job?.cancel()
        if (row.job?.isActive != true) {
            row.job = jobs.launch(Dispatchers.IO) {
                row.state.update { it.copy(busy = true, error = null) }
                try {
                    val providers = config.withLock {
                        if (server != endpoint) return@launch
                        val bookmarks = runCatching { saved(id) }.getOrDefault(emptyList())
                        val cachedKey = key in cachedKeys()
                        val cached = if (cachedKey && row.state.value.hits.isEmpty())
                            runCatching { readHints(key) }.getOrNull() else null
                        row.state.update { it.copy(saved = bookmarks, hits = cached ?: it.hits) }
                        val age = wallTimeMillis() - (disk.getString("$key.time")?.toLongOrNull() ?: 0)
                        val incomplete = disk.getBoolean("$key.partial")
                        val lifetime = if (incomplete || row.state.value.hits.isEmpty()) EmptyFreshMs else ResultsFreshMs
                        val usable = cached != null || row.state.value.hits.isNotEmpty()
                        if (!refresh && usable && cachedKey && age in 0L until lifetime) {
                            if (incomplete) row.state.update { it.copy(error = "部分搜索来源未响应") }
                            return@launch
                        }
                        providers(server)
                    }
                    val results = coroutineScope {
                        providers.map { provider ->
                            async {
                                var failed = false
                                var found = emptyList<ShareHint>()
                                for (name in matching.queries) {
                                    try {
                                        found = matching.order(provider.find(name, refresh))
                                        if (found.isNotEmpty()) break
                                    } catch (cancel: CancellationException) { throw cancel }
                                    catch (_: Exception) { failed = true }
                                }
                                if (found.isNotEmpty()) row.state.update {
                                    it.copy(hits = mergeCloudShares(matching.order(found + it.hits)).take(80))
                                }
                                if (found.isEmpty() && failed) null else found
                            }
                        }.awaitAll()
                    }
                    check(results.any { it != null }) { "网盘搜索暂不可用" }
                    val partial = results.any { it == null }
                    val retained = if (partial) row.state.value.hits else emptyList()
                    val hits = mergeCloudShares(matching.order(results.filterNotNull().flatten() + retained)).take(80)
                    config.withLock {
                        currentCoroutineContext().ensureActive()
                        if (server != endpoint) return@withLock
                        row.state.update { it.copy(hits = hits, error = "部分搜索来源未响应".takeIf { partial }) }
                        val keys = listOf(key) + (cachedKeys() - key)
                        // On a locked device the UI can still use the live search and document data.
                        if (runCatching { writeHints(key, hits) }.isSuccess) {
                            val edit = disk.edit()
                            keys.drop(8).forEach {
                                runCatching { deleteSecret(context, it) }
                                edit.remove("$it.time").remove("$it.partial")
                            }
                            // A partial search must not suppress another attempt for the full freshness window.
                            edit.putString("$key.time", wallTimeMillis().toString()).putBoolean("$key.partial", partial)
                                .putString("recent", keys.take(8).joinToString(",")).apply()
                        }
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) {
                    row.state.update { it.copy(error = "网盘搜索暂不可用") }
                } finally { row.state.update { it.copy(busy = false) } }
            }
        }
        row.state.asStateFlow()
    }

    private fun saved(id: String): List<ShareHint> {
        if (!disk.getBoolean("anime.shares." + animeHash(id))) return emptyList()
        return readHints("anime.shares." + animeHash(id)).orEmpty()
    }

    private fun cachedKeys() = disk.getString("recent").orEmpty().split(',').filter {
        it.startsWith("anime.hints.") && it.length == 76 && it.drop(12).all { ch -> ch in "0123456789abcdef" }
    }

    private fun writeHints(key: String, rows: List<ShareHint>) {
        writeSecret(context, key, buildJsonArray {
            rows.forEach { row -> add(buildJsonArray {
                add(row.type); add(row.label); add(row.url); add(row.code)
            }) }
        }.toString())
    }

    // Missing protected data requires a new search. A stored [] is a legitimate negative cache.
    private fun readHints(key: String): List<ShareHint>? {
        val json = readSecret(context, key) ?: return null
        return Json.parseToJsonElement(json).jsonArray.map {
            val row = it.jsonArray
            ShareHint(row[0].jsonPrimitive.content, row[1].jsonPrimitive.content, row[2].jsonPrimitive.content, row[3].jsonPrimitive.content)
        }
    }

    suspend fun bookmark(id: String, hint: ShareHint, remove: Boolean = false) = withContext(Dispatchers.IO) {
        require(allowedLink(hint.url) && hint.code.length <= 128) { "请填写有效的 HTTPS 分享链接" }
        config.withLock {
            val rest = saved(id).filterNot { it.url == hint.url }
            val rows = if (remove) rest else listOf(hint) + rest
            require(rows.size <= 30) { "本作已保存 30 条分享，请先移除不用的链接" }
            val key = "anime.shares." + animeHash(id)
            if (rows.isEmpty()) {
                deleteSecret(context, key)
                disk.edit().remove(key).apply()
            } else {
                writeHints(key, rows)
                disk.edit().putBoolean(key, true).apply()
            }
            synchronized(guard) { recent[id]?.state?.update { it.copy(saved = rows) } }
        }
    }
}
