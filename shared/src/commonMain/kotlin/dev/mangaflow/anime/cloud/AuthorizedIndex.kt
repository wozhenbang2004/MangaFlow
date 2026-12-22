package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.storage.*
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

internal class ShareHint(val type: String, val label: String, val url: String, val code: String = "",
    val partialTitle: Boolean = false) {
    fun withPartialTitle(partial: Boolean): ShareHint =
        if (partial == partialTitle) this else ShareHint(type, label, url, code, partial)
    val host get() = url.toHttpUrlOrNull()?.host.orEmpty()
    val website by lazy { resolveWebsite() }
    override fun toString() = "ShareHint($host)"
}

internal data class IndexState(val saved: List<ShareHint> = emptyList(), val hits: List<ShareHint> = emptyList(),
    val busy: Boolean = false, val error: String? = null, val searched: Int = 0, val total: Int = 0,
    val reading: Boolean = false, val scanned: Int = 0) {
    val rows = mergeCloudShares(saved + hits)
}

// Keep the previous page on screen while revalidating. Don't keep a sparse/failed
// search fresh for half an hour, or rerequest it when a short-lived panel remounts.
private const val ResultsFreshMs = 2 * 60_000L
private const val EmptyFreshMs = 20_000L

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
    private val sources = CloudSearchSources()
    val documents = DocumentIndex(context, jobs)

    fun watch(detail: AnimeDetail, refresh: Boolean = false): Flow<IndexState> = flow {
        documents.refreshBuiltIn(force = refresh)
        val matching = CloudShareMatching(detail)
        // WPS publishes overlapping snapshots as it mounts each block. Keep scores for
        // this work and this collection only, independently of URL and access-code edits.
        val matches = flow {
            val scores = mutableMapOf<String, Int>()
            emit(Triple(emptyList<ShareHint>(), false, 0))
            documents.catalog.collect { catalog ->
                emit(Triple(catalog.matching(matching, scores), catalog.unavailable, catalog.scanned))
            }
        }.distinctUntilChanged()
        val refreshOwner = if (refresh) currentCoroutineContext().job else null
        val remote = search(detail, matching, refreshOwner)
        val scores = mutableMapOf<String, Int>()
        emitAll(combine(remote, matches, documents.builtInRead, documents.readError) { search, (local, unavailable, count), scan, issue ->
            // The same share can arrive first online, then with a better title or code locally.
            search.copy(hits = mergeCloudShares(matching.order(local + search.hits, scores)), reading = scan != null,
                scanned = count, error = listOfNotNull(search.error, issue, "本地资源暂时无法读取".takeIf { unavailable })
                    .joinToString("，").ifEmpty { null },
                busy = search.busy || scan != null)
        })
    }.flowOn(Dispatchers.Default)

    private fun providers(server: String): List<SearchProvider> = buildList {
        add(sources.catalogue)
        add(sources.aggregate(BuiltInIndex, null))
        if (server.isNotEmpty() && server != BuiltInIndex) {
            val token = runCatching { readSecret(context, serviceKey) }
            if (token.isSuccess) add(sources.aggregate(server, token.getOrNull()))
        }
    }

    /** Only submitted public title words go to providers. Local rows and share codes never become queries. */
    fun watchQuery(query: String, refresh: Boolean, aliases: Flow<List<String>>): Flow<IndexState> = flow {
        val term = query.trim()
        if (!publicCloudTitle(term)) {
            emit(IndexState())
            return@flow
        }
        val titles = aliases.onStart { emit(emptyList()) }.distinctUntilChanged()
        documents.refreshBuiltIn(force = refresh)
        val terms = titles.map { cloudSearchTerms(listOf(term) + it) }.distinctUntilChanged()
        val network = searchCloudShares(config.withLock { providers(endpoint) }, terms, refresh)
        // Re-rank previous hits too when the catalogue resolves a foreign name.
        // Keep source aliases separate from the fragments used to retrieve candidates.
        val lookups = titles.map { CloudShareMatching(term, it) to mutableMapOf<String, Int>() }
        val local = combine(documents.catalog, lookups) { catalog, lookup ->
            Triple(catalog, lookup.first, catalog.matching(lookup.first, lookup.second))
        }
        val ranks = mutableMapOf<String, Int>()
        var owner: CloudShareMatching? = null
        emitAll(combine(network, local, documents.builtInRead, documents.readError) {
                online, (catalog, matching, rows), scan, issue ->
            if (owner !== matching) {
                ranks.clear()
                owner = matching
            }
            online.copy(hits = mergeCloudShares(matching.order(rows + online.hits, ranks)), reading = scan != null,
                busy = online.busy || scan != null,
                scanned = catalog.scanned, error = listOfNotNull(online.error, issue, "本地资源暂时无法读取".takeIf { catalog.unavailable })
                    .joinToString("，").ifEmpty { null })
        })
    }.flowOn(Dispatchers.IO)

    private class Lookup(val key: String, val state: MutableStateFlow<IndexState> = MutableStateFlow(IndexState())) {
        var job: Job? = null
        // Guarded with the lookup registry, not inferred from the merged document/online status.
        var terminalFailure = false
        var nextRefreshOwner: Job? = null
    }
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

    private fun search(detail: AnimeDetail, matching: CloudShareMatching, refreshOwner: Job?): StateFlow<IndexState> = synchronized(guard) {
        val id = detail.subject.id
        val server = endpoint
        val key = "anime.hints." + animeHash("4\u0000" + server + "\u0000" + id + "\u0000" +
            matching.queries.joinToString("\u0000"))
        val previous = recent.remove(id)
        val row = if (previous != null && previous.key == key) previous else {
            previous?.job?.cancel()
            Lookup(key, MutableStateFlow(IndexState(saved = previous?.state?.value?.saved.orEmpty(),
                hits = matching.order(previous?.state?.value?.hits.orEmpty()), busy = true)))
        }
        recent[id] = row
        while (recent.size > 8) recent.remove(recent.keys.first())?.job?.cancel()
        if (row.job?.isActive == true) {
            // A failed result can be interactive while its previous lookup still saves the cache.
            // Keep one manual retry from this live watcher, without interrupting the writer.
            if (row.terminalFailure && refreshOwner?.isActive == true) row.nextRefreshOwner = refreshOwner
        } else startLookup(id, server, row, matching, refresh = refreshOwner != null)
        row.state.asStateFlow()
    }

    /** Called under guard; do not start the next attempt until the old Job is fully complete. */
    private fun startLookup(id: String, server: String, row: Lookup, matching: CloudShareMatching, refresh: Boolean) {
        row.terminalFailure = false
        row.nextRefreshOwner = null
        val key = row.key
        val job = jobs.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            row.state.update { it.copy(busy = true, error = null, searched = 0, total = 0) }
            try {
                val providers = config.withLock {
                    if (server != endpoint) return@launch
                    val bookmarks = runCatching { saved(id) }.getOrDefault(emptyList())
                    val cachedKey = key in cachedKeys()
                    val cached = if (cachedKey) runCatching { readHints(key) }.getOrNull() else null
                    row.state.update { it.copy(saved = bookmarks, hits = mergeCloudShares(cached.orEmpty() + it.hits)) }
                    val age = wallTimeMillis() - (disk.getString("$key.time")?.toLongOrNull() ?: 0)
                    val incomplete = disk.getBoolean("$key.partial")
                    val lifetime = if (incomplete || row.state.value.hits.isEmpty()) EmptyFreshMs else ResultsFreshMs
                    if (!refresh && !incomplete && cached != null && age in 0L until lifetime) return@launch
                    providers(server)
                }
                val previousHits = row.state.value.hits
                val scores = mutableMapOf<String, Int>()
                searchCloudShares(providers, flowOf(matching.queries), refresh, matching).collect { update ->
                    val visible = if (previousHits.isNotEmpty() && (update.busy || update.error != null))
                        mergeCloudShares(matching.order(update.hits + previousHits, scores)) else update.hits
                    if (!update.busy && update.error != null) synchronized(guard) {
                        if (recent[id] === row) {
                            row.terminalFailure = true
                            row.state.update { update.copy(saved = it.saved, hits = visible) }
                        }
                    } else row.state.update { update.copy(saved = it.saved, hits = visible) }
                }
                val snapshot = row.state.value
                val partial = snapshot.error != null
                val hits = snapshot.hits
                if (snapshot.total == 0 || partial && hits.isEmpty()) return@launch
                config.withLock {
                    currentCoroutineContext().ensureActive()
                    if (server != endpoint) return@withLock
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
        row.job = job
        job.invokeOnCompletion { failure ->
            synchronized(guard) {
                if (recent[id] !== row || row.job !== job) return@synchronized
                val retry = row.nextRefreshOwner
                row.nextRefreshOwner = null
                if (failure == null && retry?.isActive == true)
                    startLookup(id, server, row, matching, refresh = true)
            }
        }
        job.start()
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
