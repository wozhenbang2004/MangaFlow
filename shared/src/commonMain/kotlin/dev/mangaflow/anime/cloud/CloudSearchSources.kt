package dev.mangaflow.anime.cloud

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

internal const val BuiltInIndex = "https://pansou.app/api/search"

internal fun allowedLink(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    return url.length <= 4096 && parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty()
}

private fun JsonObject.text(field: String) = (this[field] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

private fun JsonObject.share(kind: String, label: String, link: String, access: String): ShareHint? {
    val url = text(link)
    if (!allowedLink(url)) return null
    return ShareHint(kind.take(24), label.trim().take(180), url, text(access).take(128))
        .takeIf { it.website != null }
}

/** A query can publish several pages. A later failed page must not erase an earlier batch. */
internal fun interface SearchProvider {
    suspend fun find(query: String, refresh: Boolean, publish: suspend (List<ShareHint>) -> Unit)
}

/** Application lifetime. Share connection pools and fair per-service slots across detail and search. */
internal class CloudSearchSources {
    private val client by lazy { NetworkClient(connectTimeoutMillis = 6_000, callTimeoutMillis = 14_000) }
    private val catalogueSlots = Semaphore(3)
    private val aggregateSlots = Semaphore(3)
    private val configuredSlots = Semaphore(3)

    private suspend fun load(request: Request, slots: Semaphore): JsonObject = slots.withPermit {
        val response = client.execute(request, 8L * 1024 * 1024)
        check(response.code == 200) { "网盘搜索暂不可用" }
        Json.parseToJsonElement(response.text()).jsonObject
    }

    // https://www.pansousuo.com/api-docs — start with the fast local index, then fold in
    // the real-time collector when the service advertises it. Follow its actual page count.
    val catalogue = SearchProvider { query, refresh, publish ->
        var page = 1
        var aggregate = refresh
        var previousPage: List<String>? = null
        while (true) {
            val url = "https://www.pansousuo.com/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", query).addQueryParameter("sort", "hot")
                .addQueryParameter("p", page.toString())
            if (aggregate && page == 1) url.addQueryParameter("src", "remote")
            val root = load(Request.Builder().url(url.build()).header("Accept", "application/json").build(), catalogueSlots)
            check(root.text("blocked") !in listOf("1", "true")) { "该来源未提供结果" }
            val results = root["items"] as? JsonArray ?: error("网盘索引格式已变化")
            if (results.isNotEmpty()) {
                val rows = results.mapNotNull { raw ->
                    val row = raw as? JsonObject ?: return@mapNotNull null
                    row.share(row.text("pan"), row.text("title"), "share_url", "access_code")
                }
                val ids = results.mapNotNull { (it as? JsonObject)?.text("share_url") }
                check(previousPage != ids) { "网盘索引重复返回了同一页" }
                previousPage = ids
                if (rows.isNotEmpty()) publish(rows)
            }
            if (page == 1 && !aggregate && root.text("aggregateEnabled") == "true") {
                aggregate = true
                previousPage = null
                continue
            }
            val size = root.text("pageSize").toIntOrNull()?.takeIf { it > 0 }
            val total = root.text("total").toLongOrNull()
            val more = root.text("totalPages").toIntOrNull()?.let { page < it }
                ?: (size != null && total != null && page.toLong() * size < total)
            if (!more || results.isEmpty()) break
            page++
        }
    }

    // https://pansou.app/api — a grouped note may omit the work's title. Retain
    // the source post and its own links as well, then deduplicate after ranking.
    fun aggregate(endpoint: String, token: String?) = SearchProvider { query, refresh, publish ->
        val request = Request.Builder().url(endpoint).post(RequestBody(buildJsonObject {
            put("kw", query)
            put("src", "all")
            put("res", "all")
            put("refresh", refresh)
        }.toString().encodeToByteArray(), "application/json"))
        if (!token.isNullOrBlank()) request.header("Authorization", "Bearer $token")
        val root = load(request.build(), if (endpoint == BuiltInIndex) aggregateSlots else configuredSlots)
        check(root.text("code") == "0") { "网盘搜索暂不可用" }
        val data = root["data"] as? JsonObject ?: error("网盘搜索响应不完整")
        val groups = data["merged_by_type"] as? JsonObject
        val posts = data["results"] as? JsonArray
        check(groups != null || posts != null || data.text("total") == "0") { "网盘搜索格式已变化" }
        val rows = buildList {
            for ((kind, group) in groups.orEmpty()) for (entry in (group as? JsonArray).orEmpty()) {
                val row = entry as? JsonObject ?: continue
                row.share(kind, row.text("note").ifBlank { row.text("title") }, "url", "password")?.let { add(it) }
            }
            for (raw in posts.orEmpty()) {
                val post = raw as? JsonObject ?: continue
                val title = post.text("title").ifBlank { post.text("content").lineSequence().firstOrNull().orEmpty() }
                for (rawLink in (post["links"] as? JsonArray).orEmpty()) {
                    val link = rawLink as? JsonObject ?: continue
                    val caption = listOf(title, link.text("note")).filter(String::isNotBlank).distinct().joinToString(" · ")
                    link.share(link.text("type"), caption, "url", "password")?.let { add(it) }
                }
            }
        }
        if (rows.isNotEmpty()) publish(rows)
    }
}

private sealed interface Batch {
    class Start(val count: Int) : Batch
    class Rows(val values: List<ShareHint>) : Batch
    class End(val source: Int, val failed: Boolean) : Batch
}

/** Late verified names extend the same search. All updates are folded by one collector. */
internal fun searchCloudShares(
    providers: List<SearchProvider>,
    terms: Flow<List<String>>,
    refresh: Boolean,
    matching: CloudShareMatching? = null,
): Flow<IndexState> = flow {
    val pending = IntArray(providers.size)
    val scores = mutableMapOf<String, Int>()
    var hits = emptyList<ShareHint>()
    var failed = false
    var succeeded = false
    channelFlow<Batch> {
        val started = mutableSetOf<String>()
        terms.collect { names ->
            val added = names.filter { started.add(it.lowercase()) }
            if (added.isEmpty()) return@collect
            send(Batch.Start(added.size))
            for (query in added) providers.forEachIndexed { index, provider ->
                launch {
                    val success = try {
                        withTimeoutOrNull(45_000L) {
                            provider.find(query, refresh) { send(Batch.Rows(it)) }
                            true
                        } == true
                    } catch (cancel: CancellationException) {
                        currentCoroutineContext().ensureActive()
                        false
                    } catch (_: Exception) { false }
                    send(Batch.End(index, failed = !success))
                }
            }
        }
    }.collect { batch ->
        when (batch) {
            is Batch.Start -> pending.indices.forEach { pending[it] += batch.count }
            is Batch.Rows -> {
                val combined = hits + batch.values
                hits = mergeCloudShares(matching?.order(combined, scores) ?: combined)
            }
            is Batch.End -> {
                pending[batch.source]--
                if (batch.failed) failed = true else succeeded = true
            }
        }
        val complete = pending.count { it == 0 }
        val busy = complete < providers.size
        val issue = when {
            !failed || busy -> null
            !succeeded && hits.isEmpty() -> "网络搜索暂不可用"
            else -> "部分网络搜索未完成"
        }
        emit(IndexState(hits = hits, busy = busy, error = issue, searched = complete, total = providers.size))
    }
}
