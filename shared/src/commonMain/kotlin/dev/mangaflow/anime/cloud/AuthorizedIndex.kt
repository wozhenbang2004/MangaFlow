package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.*
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

internal class ShareHint(val type: String, val label: String, val url: String, val code: String = "") {
    val host get() = url.toHttpUrlOrNull()?.host.orEmpty()
    override fun toString() = "ShareHint($host)"
}

internal data class IndexState(val saved: List<ShareHint> = emptyList(), val hits: List<ShareHint> = emptyList(),
    val busy: Boolean = false, val error: String? = null, val fromDocuments: List<ShareHint> = emptyList()) {
    val rows = (saved + fromDocuments + hits).distinctBy { it.url }
}

internal fun interface SearchProvider {
    suspend fun find(query: String, refresh: Boolean): List<ShareHint>
}

/** This API only receives catalogue words, never the account list or a file path. */
private class PanSou(private val endpoint: String, private val token: String?) : SearchProvider {
    override suspend fun find(query: String, refresh: Boolean): List<ShareHint> {
        val request = Request.Builder().url(endpoint).post(RequestBody(buildJsonObject {
            put("kw", query)
            put("res", "merge")
            put("refresh", refresh)
        }.toString().encodeToByteArray(), "application/json"))
        if (!token.isNullOrBlank()) request.header("Authorization", "Bearer $token")
        val client = NetworkClient(callTimeoutMillis = 20_000L)
        val response = try { client.execute(request.build(), 3L * 1024 * 1024) } finally { client.close() }
        if (response.code in listOf(401, 403)) error("请更新索引服务的授权")
        check(response.code == 200) { "索引服务返回 HTTP ${response.code}" }
        val root = Json.parseToJsonElement(response.text()).jsonObject
        check(root["code"]?.jsonPrimitive?.intOrNull == 0) { "索引服务未完成搜索" }
        val data = root.getValue("data").jsonObject
        val groups = data["merged_by_type"] as? JsonObject ?: return emptyList()
        return groups.flatMap { (kind, rows) ->
            (rows as? JsonArray).orEmpty().mapNotNull { raw ->
                val row = raw as? JsonObject ?: return@mapNotNull null
                val url = row["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                if (!allowedLink(url)) return@mapNotNull null
                ShareHint(kind.take(24), row["note"]?.jsonPrimitive?.contentOrNull.orEmpty().take(150),
                    url, row["password"]?.jsonPrimitive?.contentOrNull.orEmpty().take(128))
            }
        }.distinctBy { it.url }.take(80)
    }
}

private fun allowedLink(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    return url.length <= 4096 && parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty()
}

/** Optional server. Share codes and the bookmark list stay in protected local storage. */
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

    // Adding a local document must not issue another PanSou query or replace its in-flight results.
    fun watch(detail: AnimeDetail, refresh: Boolean = false): Flow<IndexState> {
        val matches = documents.catalog.map { it.forSubject(detail.subject) }.flowOn(Dispatchers.Default)
            .onStart { emit(emptyList()) }
        return combine(search(detail, refresh), matches) { remote, local -> remote.copy(fromDocuments = local) }
    }

    private class Lookup(val state: MutableStateFlow<IndexState> = MutableStateFlow(IndexState()), var job: Job? = null)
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
            cachedKeys().forEach { deleteSecret(context, it) }
            disk.edit().remove("recent").apply()
            synchronized(guard) {
                recent.values.forEach { it.job?.cancel() }
                recent.clear()
            }
            revision.value++
        }
    }

    private fun search(detail: AnimeDetail, refresh: Boolean): StateFlow<IndexState> = synchronized(guard) {
        val id = detail.subject.id
        val row = recent.remove(id) ?: Lookup()
        recent[id] = row
        while (recent.size > 8) recent.remove(recent.keys.first())?.job?.cancel()
        if (row.job?.isActive != true) {
            val server = endpoint
            row.job = jobs.launch(Dispatchers.IO) {
                row.state.update { it.copy(busy = true, error = null) }
                try {
                    val key = "anime.hints." + animeHash(server + "\u0000" + id)
                    val provider = config.withLock {
                        if (server != endpoint) return@launch
                        val bookmarks = saved(id)
                        val cached = if (server.isNotEmpty() && key in cachedKeys() && row.state.value.hits.isEmpty())
                            runCatching { readHints(key) }.getOrNull() else null
                        row.state.update { it.copy(saved = bookmarks, hits = cached ?: it.hits) }
                        if (server.isEmpty()) return@launch
                        PanSou(server, readSecret(context, serviceKey))
                    }
                    var hits = emptyList<ShareHint>()
                    val names = (listOf(detail.subject.title, detail.subject.originalTitle) + detail.subject.aliases)
                        .filter { it.isNotBlank() }.distinct().take(3)
                    for (name in names) {
                        hits = provider.find(name, refresh)
                        if (hits.isNotEmpty()) break
                    }
                    row.state.update { it.copy(hits = hits) }
                    config.withLock {
                        currentCoroutineContext().ensureActive()
                        if (server == endpoint) {
                            // Sharing URLs may carry access codes. Evict them separately from saved bookmarks.
                            val keys = listOf(key) + (cachedKeys() - key)
                            writeHints(key, hits)
                            keys.drop(8).forEach { deleteSecret(context, it) }
                            disk.edit().putString("recent", keys.take(8).joinToString(",")).apply()
                        }
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) {
                    row.state.update { it.copy(error = if (failure is IllegalStateException) failure.driveMessage()
                        else "索引服务暂不可用，已保留本机结果") }
                } finally { row.state.update { it.copy(busy = false) } }
            }
        }
        row.state.asStateFlow()
    }

    private fun saved(id: String): List<ShareHint> {
        if (!disk.getBoolean("anime.shares." + animeHash(id))) return emptyList()
        return readHints("anime.shares." + animeHash(id))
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

    private fun readHints(key: String): List<ShareHint> {
        val json = readSecret(context, key) ?: return emptyList()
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
