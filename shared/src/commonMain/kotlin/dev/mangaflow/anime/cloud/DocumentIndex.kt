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
private const val maxEntries = 24_000
private const val maxCatalogChars = 8_000_000


/** A document contains leads for many works, never an automatic episode binding. */
internal class DocumentSource(val url: String, val title: String = "金山文档", val links: List<ShareHint> = emptyList()) {
    // WPS mounts only part of a long document. A missing row during a scroll is not a deletion.
    fun append(incoming: List<ShareHint>, name: String = title): DocumentSource =
        DocumentRows().merge(this, incoming, name)

    // The web page is untrusted even when the page itself has a valid KDocs address.
    fun capture(raw: String, onDisplay: ((String) -> Unit)? = null, onTruncated: (() -> Unit)? = null): DocumentSource {
        require(raw.length <= 2_000_000)
        val snapshot = Json.parseToJsonElement(raw).jsonObject
        if (snapshot["truncated"]?.jsonPrimitive?.contentOrNull == "true") onTruncated?.invoke()
        when {
            snapshot["canvas"]?.jsonPrimitive?.booleanOrNull == true ->
                onDisplay?.invoke("内置文档使用画布显示，未读到可识别的分享链接，请刷新重试")
            snapshot["isolated"]?.jsonPrimitive?.booleanOrNull == true ->
                onDisplay?.invoke("内置文档正文未能直接读取，请检查分享权限后刷新")
        }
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

/** Reuse the lookup for overlapping viewports. Only immutable lists leave a read. */
private class DocumentRows {
    private val rows = linkedMapOf<Pair<String, String>, ShareHint>()
    private var owner: DocumentSource? = null
    private var chars = 0
    private val ShareHint.length get() = type.length + label.length + url.length + code.length + 16

    fun merge(source: DocumentSource, incoming: List<ShareHint>, name: String): DocumentSource {
        if (incoming.isEmpty()) return source
        if (owner !== source) {
            rows.clear()
            source.links.associateByTo(rows) { it.url to it.label }
            chars = rows.values.sumOf { it.length }
            owner = source
        }
        var changed = source.title != name
        for (link in incoming) {
            val key = link.url to link.label
            val old = rows[key]
            if (old == null) {
                require(rows.size < maxEntries && chars + link.length <= maxCatalogChars) { "文档索引已满" }
                rows[key] = link
                chars += link.length
            } else {
                val type = link.type.takeUnless { it == "金山文档" } ?: old.type
                val code = link.code.ifBlank { old.code }
                if (old.type == type && old.code == code) continue
                val updated = ShareHint(type, link.label, link.url, code)
                rows[key] = updated
                chars += updated.length - old.length
            }
            changed = true
        }
        if (!changed) return source
        return DocumentSource(source.url, name, rows.values.toList()).also { owner = it }
    }
}

internal class DocumentCatalog(val sources: List<DocumentSource> = emptyList(), val unavailable: Boolean = false) {
    val scanned = sources.sumOf { it.links.size }
    fun matching(matching: CloudShareMatching, scores: MutableMap<String, Int> = mutableMapOf()): List<ShareHint> =
        mergeCloudShares(matching.order(sources.flatMap { it.links }, scores))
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
    private val scanLock = StorageLock()
    private val scan = MutableStateFlow<BuiltInCatalogRead?>(null)
    val builtInRead = scan.asStateFlow()
    private val scanError = MutableStateFlow<String?>(null)
    val readError = scanError.asStateFlow()
    private var lastAttempt = -1L
    private var completedRead = false
    private var cacheDirty = false
    private var parts: CacheParts? = null
    // The protected cache may span dozens of credential entries. Ordinary poster
    // browsing and player setup do not need it. Both writers join this same load.
    private val restore = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
        try {
            val raw = loadCache() ?: return@launch
            state.value = DocumentCatalog(Json.parseToJsonElement(raw).jsonArray.map { DocumentSource.decode(it) })
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { state.value = DocumentCatalog(unavailable = true) }
    }
    val catalog by lazy {
        restore.start()
        state.asStateFlow()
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
        var titled = false
        var displayIssue: String? = null
        val rows = DocumentRows()
        try {
            restore.join()
            // A slow first page has a different deadline from a long virtualised document.
            // A partial sweep may add results but cannot claim a fresh 30-minute cache.
            withTimeoutOrNull(240_000L) sweep@{
                var first = true
                while (true) {
                    val result = if (first) {
                        first = false
                        withTimeoutOrNull(30_000L) { read.snapshots.receiveCatching() } ?: return@sweep null
                    } else read.snapshots.receiveCatching()
                    val raw = result.getOrNull() ?: break
                    val part = runCatching {
                        DocumentSource(DefaultResourceDocument).capture(raw, onDisplay = { displayIssue = it }) {
                            read.report("内嵌资源较多，部分内容未读完")
                        }
                    }.getOrNull()
                    if (part == null) {
                        read.report("部分网盘资源未能解析，请重试")
                        continue
                    }
                    if (part.links.isEmpty()) continue
                    arrived = true
                    if (!titled) titled = part.links.any { it.label.isNotBlank() }
                    mutex.withLock {
                        val current = state.value
                        val before = current.sources.firstOrNull { it.url == DefaultResourceDocument }
                        val after = if (before == null) part else rows.merge(before, part.links, part.title)
                        if (after !== before) {
                            cacheDirty = true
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
                mutex.withLock {
                    val current = state.value
                    if (cacheDirty && !current.unavailable) runCatching { persist(current.sources) }
                        .onFailure { read.report("已找到资源，本次未能更新本地缓存") }
                }
            } finally {
                synchronized(scanLock) {
                    lastAttempt = monotonicTimeMillis()
                    scanError.value = read.error ?: when {
                        !read.reachedEnd -> "网盘资源读取中断，已保留找到的结果"
                        !arrived -> displayIssue ?: "未从内置文档读到分享链接，请检查网络或分享权限后刷新"
                        !titled -> "已读到分享链接，但未识别作品名称，请刷新重试"
                        else -> null
                    }
                    completedRead = scanError.value == null
                    if (scan.value == read) scan.value = null
                }
            }
        }
    }

    // The Windows credential backend has a per-value size ceiling. Write the inactive
    // set in full, then publish one protected pointer. Existing small indexes stay valid.
    private class CacheParts(val slot: Int, val count: Int) {
        init { require(slot in 0..1 && count in 1..40) }
        fun key(index: Int) = "$storageKey.$slot.$index"
    }

    private fun loadCache(): String? {
        val head = readSecret(context, storageKey) ?: return null
        if (!head.startsWith("{")) return head
        val pointer = Json.parseToJsonElement(head).jsonObject
        val saved = CacheParts(pointer.getValue("slot").jsonPrimitive.int, pointer.getValue("count").jsonPrimitive.int)
        parts = saved
        return buildString {
            repeat(saved.count) {
                append(checkNotNull(readSecret(context, saved.key(it))))
                require(length <= maxCatalogChars)
            }
        }
    }

    private fun discard(saved: CacheParts) {
        repeat(saved.count) { runCatching { deleteSecret(context, saved.key(it)) } }
    }

    private fun persist(sources: List<DocumentSource>) {
        val old = parts
        var next: CacheParts? = null
        if (sources.isEmpty()) deleteSecret(context, storageKey)
        else {
            val json = buildJsonArray { sources.forEach { add(it.encode()) } }.toString()
            require(json.length <= maxCatalogChars) { "文档索引已满" }
            if (json.encodeToByteArray().size <= 700 * 1024) writeSecret(context, storageKey, json)
            else {
                // At most three UTF-8 bytes per UTF-16 unit; never split a surrogate pair.
                val chunks = buildList {
                    var from = 0
                    while (from < json.length) {
                        var end = minOf(from + 230_000, json.length)
                        if (json[end - 1].isHighSurrogate()) end--
                        add(json.substring(from, end))
                        from = end
                    }
                }
                val target = CacheParts(if (old?.slot == 0) 1 else 0, chunks.size)
                try {
                    chunks.forEachIndexed { index, value -> writeSecret(context, target.key(index), value) }
                    writeSecret(context, storageKey, buildJsonObject {
                        put("slot", target.slot)
                        put("count", target.count)
                    }.toString())
                    next = target
                } catch (failure: Exception) {
                    discard(target)
                    throw failure
                }
            }
        }
        parts = next
        cacheDirty = false
        if (old != null) discard(old)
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
