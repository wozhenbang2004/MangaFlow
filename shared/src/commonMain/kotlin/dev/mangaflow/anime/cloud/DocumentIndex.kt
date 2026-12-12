package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.animeWorkTitleKey
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.storage.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

private const val storageKey = "anime.documents.v1"
private const val maxEntries = 5000


/** A document contains leads for many works, never an automatic episode binding. */
internal class DocumentSource(val url: String, val title: String = "金山文档", val links: List<ShareHint> = emptyList()) {
    // WPS mounts only part of a long document. A missing row during a scroll is not a deletion.
    fun append(incoming: List<ShareHint>, name: String = title): DocumentSource {
        if (incoming.isEmpty()) return this
        val rows = links.associateByTo(linkedMapOf<Pair<String, String>, ShareHint>()) { it.url to it.label }
        var changed = name != title
        for (link in incoming) {
            val key = link.url to link.label
            val old = rows[key]
            if (old == null) {
                require(rows.size < maxEntries) { "文档条目已满，请移除后重新收录需要的章节" }
                rows[key] = link
            } else {
                val type = link.type.takeUnless { it == "金山文档" } ?: old.type
                val code = link.code.ifBlank { old.code }
                if (old.type == type && old.code == code) continue
                rows[key] = ShareHint(type, link.label, link.url, code)
            }
            changed = true
        }
        return if (changed) DocumentSource(url, name, rows.values.toList()) else this
    }

    // The web page is untrusted even when the page itself has a valid KDocs address.
    fun capture(raw: String, onTruncated: (() -> Unit)? = null): DocumentSource {
        require(raw.length <= 2_000_000)
        val snapshot = Json.parseToJsonElement(raw).jsonObject
        if (snapshot["truncated"]?.jsonPrimitive?.contentOrNull == "true") onTruncated?.invoke()
        val name = snapshot["title"]?.jsonPrimitive?.contentOrNull?.trim()?.take(100).orEmpty()
        val incoming = snapshot.getValue("links").jsonArray.take(DOCUMENT_LINK_LIMIT).mapNotNull { row ->
            val fields = row as? JsonArray ?: return@mapNotNull null
            if (fields.size != 4 || fields.any { it !is JsonPrimitive || !it.isString }) return@mapNotNull null
            val (label, address, section, code) = fields.map { it.jsonPrimitive.content.trim() }
            if (!isDocumentShare(address) || code.length > 128) return@mapNotNull null
            ShareHint(section.take(46).ifBlank { "金山文档" }, label.take(180), address, code)
        }
        return append(incoming, name.ifBlank { title })
    }

    fun filtered(query: String): List<ShareHint> {
        if (query.isBlank()) return links
        val key = animeWorkTitleKey(query)
        val hostFilter = query.trim().takeIf { '.' in it }
        return links.filter { link ->
            (key.isNotEmpty() && (key in animeWorkTitleKey(link.label) || key in animeWorkTitleKey(link.type))) ||
                (hostFilter != null && link.host.contains(hostFilter, ignoreCase = true))
        }
    }

    fun encode() = buildJsonArray {
        add(url)
        add(title)
        add(buildJsonArray {
            links.forEach { link -> add(buildJsonArray {
                add(link.type); add(link.label); add(link.url); add(link.code)
            }) }
        })
    }

    companion object {
        fun decode(value: JsonElement): DocumentSource {
            val data = value.jsonArray
            val url = data[0].jsonPrimitive.content
            require(isDocumentPage(url))
            val links = data[2].jsonArray.mapNotNull { entry ->
                val (section, label, address, code) = entry.jsonArray.map { it.jsonPrimitive.content }
                if (isDocumentShare(address)) ShareHint(section, label, address, code) else null
            }
            return DocumentSource(url, data[1].jsonPrimitive.content, links)
        }
    }
}

internal class DocumentCatalog(val sources: List<DocumentSource> = emptyList(), val unavailable: Boolean = false) {
    fun matching(matching: CloudShareMatching, scores: MutableMap<String, Int> = mutableMapOf()): List<ShareHint> =
        mergeCloudShares(matching.order(sources.flatMap { it.links }, scores)).take(80)
}

/** One read of the bundled catalogue, shared across work changes. */
internal class BuiltInCatalogRead {
    internal val snapshots = Channel<String>(48)

    private val problem = MutableStateFlow<String?>(null)
    private val finished = MutableStateFlow(false)
    val reachedEnd get() = finished.value
    val error get() = problem.value
    fun report(message: String) { problem.value = message }
    fun accept(json: String) {
        if (snapshots.trySend(json).isFailure) report("部分网盘资源未能处理，请重试")
    }
    fun finish() { finished.value = true; close() }
    fun close() { snapshots.close() }
}

/** Local only. Never forward document URLs, contents or codes to the external search service. */
internal class DocumentIndex(private val context: PlatformContext, private val scope: CoroutineScope) {
    private val mutex = Mutex()
    private val state = MutableStateFlow(DocumentCatalog())
    val catalog = state.asStateFlow()
    private val scanLock = StorageLock()
    private val scan = MutableStateFlow<BuiltInCatalogRead?>(null)
    val builtInRead = scan.asStateFlow()
    private val scanError = MutableStateFlow<String?>(null)
    val readError = scanError.asStateFlow()
    private var lastAttempt = -1L
    private var completedRead = false
    private val restore = scope.launch(Dispatchers.IO) {
        try {
            val raw = readSecret(context, storageKey) ?: return@launch
            state.value = DocumentCatalog(Json.parseToJsonElement(raw).jsonArray.map { DocumentSource.decode(it) })
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { state.value = DocumentCatalog(unavailable = true) }
    }

    fun refreshBuiltIn(force: Boolean = false) = synchronized(scanLock) {
        val interval = if (completedRead) 30 * 60_000L else 5_000L
        if (scan.value != null || !force && lastAttempt >= 0L &&
            monotonicTimeMillis() - lastAttempt < interval) return@synchronized
        val read = BuiltInCatalogRead()
        scanError.value = null
        scan.value = read
        scope.launch(Dispatchers.IO) { collectBuiltIn(read) }
    }

    private suspend fun collectBuiltIn(read: BuiltInCatalogRead) {
        var arrived = false
        var changed = false
        try {
            restore.join()
            // The visible reader owns the scan. Stop at the actual end or at a bounded wall clock,
            // never treat a partial virtualised document as a complete 30-minute cache.
            withTimeoutOrNull(120_000L) {
                for (raw in read.snapshots) {
                    val part = runCatching {
                        DocumentSource(DefaultResourceDocument).capture(raw) {
                            read.report("内嵌资源较多，部分内容未读完")
                        }
                    }.getOrNull()
                    if (part == null) {
                        read.report("部分网盘资源未能解析，请重试")
                        continue
                    }
                    if (part.links.isEmpty()) continue
                    arrived = true
                    mutex.withLock {
                        val current = state.value
                        val before = current.sources.firstOrNull { it.url == DefaultResourceDocument }
                        val after = before?.append(part.links, part.title) ?: part
                        if (after !== before) {
                            changed = true
                            state.value = DocumentCatalog(listOf(after) + current.sources.filterNot { it.url == after.url },
                                unavailable = current.unavailable)
                        }
                    }
                }
                true
            } ?: read.report("网盘资源读取超时，已保留找到的结果")
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { read.report("部分网盘资源未能读取，请重试") }
        finally {
            read.close()
            try {
                if (changed) mutex.withLock {
                    val current = state.value
                    if (!current.unavailable) runCatching { persist(current.sources) }
                        .onFailure { read.report("已找到资源，本次未能更新本地缓存") }
                }
            } finally {
                synchronized(scanLock) {
                    lastAttempt = monotonicTimeMillis()
                    scanError.value = read.error ?: when {
                        !read.reachedEnd -> "网盘资源读取中断，已保留找到的结果"
                        !arrived -> "未能读取内嵌资源，请检查网络或分享权限"
                        else -> null
                    }
                    completedRead = scanError.value == null
                    if (scan.value == read) scan.value = null
                }
            }
        }
    }

    private fun persist(sources: List<DocumentSource>) {
        if (sources.isEmpty()) deleteSecret(context, storageKey)
        else {
            val json = buildJsonArray { sources.forEach { add(it.encode()) } }.toString()
            // Leave room for the Windows protected value and its Base64 envelope.
            require(json.encodeToByteArray().size <= 700 * 1024) { "文档索引已满" }
            writeSecret(context, storageKey, json)
        }
    }

    suspend fun save(source: DocumentSource, remove: Boolean = false, existingOnly: Boolean = false) =
        withContext(Dispatchers.IO) {
            restore.join()
            mutex.withLock {
                check(!state.value.unavailable) { "无法读取文档索引，请解锁系统凭据后重启漫流" }
                require(isDocumentPage(source.url)) { "请填写有效的金山文档分享地址" }
                val all = state.value.sources.toMutableList()
                val index = all.indexOfFirst { it.url == source.url }
                when {
                    index < 0 && (remove || existingOnly) -> return@withLock
                    remove -> all.removeAt(index)
                    index < 0 -> all.add(0, source)
                    else -> {
                        val old = all[index]
                        val updated = old.append(source.links, source.title)
                        if (old === updated) return@withLock
                        all[index] = updated
                    }
                }
                persist(all)
                state.value = DocumentCatalog(all)
            }
        }
}
