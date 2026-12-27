package dev.mangaflow.novel

import dev.mangaflow.data.ChapterDownloadTransport
import dev.mangaflow.data.CopyAnonymousIdentity
import dev.mangaflow.data.CopyMangaConfig
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.SourceHttp
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.experience.ContentCachePreferences
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.Request
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.sha256
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

internal fun isCopyNovelSegment(value: String): Boolean =
    value.length in 1..256 && value != "." && value != ".." &&
        value.none { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f || it in "/?#:\\" }

/** Public novel contract documented by Kira at 480ddf3. Account and asset requests stay separate. */
internal class CopyNovelSource(
    private val identityProvider: (() -> CopyAnonymousIdentity)? = null,
    config: CopyMangaConfig = CopyMangaConfig(),
    private val cachePreferences: () -> ContentCachePreferences = { ContentCachePreferences() },
    policy: ExperiencePolicyStore? = null,
) : NovelSource {
    override val id = "copy"
    override val label = "拷贝小说"
    override val feeds = setOf(NovelFeed.DISCOVER, NovelFeed.LATEST, NovelFeed.POPULAR)

    private val apiOrigin = config.apiOrigin.toHttpUrl()
    private val webOrigin = config.websiteOrigin.toHttpUrl()
    private val http = NovelHttp(novelRouteId(id), policy)
    private val volumeCacheLock = SynchronizedObject()
    private val volumeGates = mutableMapOf<VolumeKey, VolumeGate>()
    private val catalogs = LinkedHashMap<VolumeKey, CachedCatalog>()
    private val texts = LinkedHashMap<VolumeKey, CachedText>()

    override suspend fun feed(kind: NovelFeed, page: Int): NovelPage = list(
        path = "books",
        page = page,
        label = "小说列表",
        query = mapOf("ordering" to if (kind == NovelFeed.LATEST) "-datetime_updated" else "-popular"),
    )

    override suspend fun search(query: String, page: Int): NovelPage {
        if (query.isBlank()) return NovelPage()
        return list("search/books", page, "小说搜索", mapOf("q" to query.trim(), "q_type" to ""))
    }

    override suspend fun detail(bookId: String): NovelDetail {
        val result = json(bookUrl(bookId, detailParameters = true), "小说资料")
        val book = book(result.optJSONObject("book") ?: malformed("小说资料"))
        if (book.id != bookId) malformed("小说标识")
        val response = json(bookUrl(bookId, "volumes"), "分卷目录")
        val rows = response.optJSONArray("list") ?: malformed("分卷目录")
        val volumes = List(rows.length()) { index ->
            val row = rows.optJSONObject(index) ?: malformed("分卷目录")
            verifyOwner(row, "book_path_word", bookId)
            val volumeId = segment(row.optString("id"))
            NovelVolume(volumeId, row.optString("name").trim().ifEmpty { "第 ${index + 1} 卷" }, emptyList())
        }
        if (volumes.map(NovelVolume::id).distinct().size != volumes.size) malformed("分卷标识")
        return NovelDetail(book, volumes)
    }

    override suspend fun chapters(bookId: String, volume: NovelVolume): List<NovelChapter> =
        withVolume(bookId, volume.id, reloadCatalog = true) { catalog, _ ->
            catalog.entries.map(Entry::chapter)
        }

    override suspend fun readInVolume(bookId: String, volumeId: String, chapter: NovelChapter): NovelDocument {
        require(chapter.locator.substringBefore(':') == volumeId) { "本章所属分卷已变化，请重新选择。" }
        return read(bookId, chapter)
    }

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument {
        if (chapter.locked) throw NovelAccessException("本卷未开放访问，请查看来源权限。")
        val volumeId = chapter.locator.substringBefore(':')
        return withVolume(bookId, volumeId, reloadCatalog = false) { catalog, key ->
            if (catalog.locked) throw NovelAccessException("本卷未开放访问，请查看来源权限。")
            val current = catalog.entries.firstOrNull { it.chapter.locator == chapter.locator && it.chapter.id == chapter.id }
                ?: throw SourceException("卷内目录已更新，请重新选择章节。", webOrigin.toString())
            if (current.type == IMAGE) {
                val image = novelMediaUrl(current.image, webOrigin.toString()) ?: malformed("插图地址")
                return@withVolume NovelDocument(listOf(NovelBlock.Image(image)))
            }
            val cached = key?.let { cachedText(it, catalog) }
            val body = cached ?: loadText(catalog)
            val document = try {
                readText(body, current)
            } catch (invalid: SourceException) {
                if (cached != null && key != null) synchronized(volumeCacheLock) { texts.remove(key) }
                throw invalid
            }
            if (cached == null && key != null) {
                verifyAccess(key)
                cacheText(key, catalog, body)
            }
            document
        }
    }

    private suspend fun list(path: String, page: Int, label: String, query: Map<String, String>): NovelPage {
        require(page in 0..1000) { "小说分页超出范围。" }
        val offset = page * PAGE_SIZE
        val url = apiOrigin.newBuilder().addPathSegments("api/v3/$path")
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("offset", offset.toString())
            .apply { query.forEach { (name, value) -> addQueryParameter(name, value) } }
            .build()
        val data = json(url, label)
        val rows = data.optJSONArray("list") ?: malformed(label)
        val total = data.optLong("total", -1)
        if (rows.length() > PAGE_SIZE || total < rows.length() ||
            (!data.isNull("offset") && data.optInt("offset", -1) != offset) ||
            (rows.length() == 0 && offset.toLong() < total)) malformed(label)
        val items = List(rows.length()) { index -> book(rows.optJSONObject(index) ?: malformed(label)) }
        return NovelPage(items.distinctBy(NovelBook::id), items.isNotEmpty() && offset.toLong() + items.size < total)
    }

    private fun book(row: JSONObject): NovelBook {
        val key = segment(row.optString("path_word"))
        val title = row.optString("name").trim().ifEmpty { malformed("小说标题") }
        val author = row.optJSONArray("author")
        val authors = if (author == null) "" else (0 until author.length()).mapNotNull { i ->
            author.optJSONObject(i)?.optString("name")?.trim()?.takeIf(String::isNotEmpty)
        }.distinct().joinToString("、")
        val updated = row.optString("datetime_updated")
        val latest = row.optJSONObject("last_chapter")?.optString("name").orEmpty()
            .ifEmpty { row.optString("last_chapter_name") }
        return NovelBook(id, key, title, authors, novelMediaUrl(row.optString("cover"), webOrigin.toString()).orEmpty(),
            row.optString("brief").trim(), webOrigin.newBuilder().addPathSegment("book").addPathSegment(key).build().toString(),
            latest, updated, remoteUuid = row.optString("uuid").trim(), topics = row.novelTopics("theme", "tags"),
            aliases = row.novelAliases(title, "alias"))
    }

    private data class VolumeKey(
        val bookId: String,
        val volumeId: String,
        val identity: CopyAnonymousIdentity?,
        val network: String,
    )

    private class VolumeGate(val mutex: Mutex = Mutex(), var readers: Int = 0)
    private data class CachedCatalog(val catalog: VolumeCatalog, val observedAt: Long)
    private data class CachedText(val catalog: VolumeCatalog, val body: String, val observedAt: Long)
    private data class VolumeCatalog(
        val locked: Boolean,
        val entries: List<Entry>,
        val address: String,
        val encoding: String,
        val bookRevision: String,
        val volumeRevision: String,
    ) {
        fun cacheable(): Boolean = !locked && entries.size <= MAX_VOLUME_ENTRIES &&
            address.length + encoding.length + bookRevision.length + volumeRevision.length +
            entries.sumOf { it.chapter.title.length + it.chapter.id.length + it.image.length } <= MAX_CATALOG_CHARS
    }

    /**
     * Only concurrent callers of this exact volume serialize. Network work belongs to the current
     * caller, so cancellation releases the gate and lets the next reader try again.
     */
    private suspend fun <T> withVolume(
        bookId: String, volumeId: String, reloadCatalog: Boolean, action: suspend (VolumeCatalog, VolumeKey?) -> T,
    ): T {
        segment(bookId)
        segment(volumeId)
        val caller = currentCoroutineContext()
        caller.ensureActive()
        val identity = identityProvider?.invoke()
        // A download's frozen transport can own an explicit route and connection probe.
        // Neither cached data nor ordinary reader requests participate in that transport.
        if (caller[ChapterDownloadTransport] != null) {
            return action(loadCatalog(bookId, volumeId, identity, reloadCatalog), null)
        }
        val key = VolumeKey(bookId, volumeId, identity, DownloadRoutingStore.sourceRevision(id))
        val (gate, observed) = synchronized(volumeCacheLock) {
            val gate = volumeGates.getOrPut(key) { VolumeGate() }
            gate.readers++
            gate to catalogs[key]
        }
        try {
            return gate.mutex.withLock {
                verifyAccess(key)
                val freshMillis = cacheFreshMillis()
                val cached = synchronized(volumeCacheLock) {
                    trimCaches(monotonicTimeMillis(), freshMillis)
                    val candidate = catalogs[key]
                    // A refresh may share a fetch that just finished while it waited, but cannot reuse
                    // a directory that was already cached when the refresh started.
                    candidate?.takeIf { !reloadCatalog || it !== observed }?.also {
                        catalogs.remove(key)
                        catalogs[key] = it
                    }
                }
                val catalog = cached?.catalog ?: try {
                    loadCatalog(bookId, volumeId, identity, reloadCatalog).also { fetched ->
                        verifyAccess(key)
                        val now = monotonicTimeMillis()
                        val currentFresh = cacheFreshMillis()
                        synchronized(volumeCacheLock) {
                            catalogs.remove(key)
                            if (texts[key]?.catalog != fetched) texts.remove(key)
                            if (currentFresh > 0 && fetched.cacheable()) catalogs[key] = CachedCatalog(fetched, now)
                            trimCaches(now, currentFresh)
                        }
                    }
                } catch (failed: Exception) {
                    // Keep the original expiry across an interrupted refresh. A refusal,
                    // changed locator or malformed reply invalidates the old access.
                    val transient = failed is kotlinx.coroutines.CancellationException || failed.novelConnectionFailure() ||
                        failed is SourceException && (failed.httpStatus == 429 || failed.httpStatus == 503 ||
                            failed.httpStatus == null && failed.retryAfterSeconds > 0L)
                    if (!transient) synchronized(volumeCacheLock) { catalogs.remove(key); texts.remove(key) }
                    throw failed
                }
                action(catalog, key).also { verifyAccess(key) }
            }
        } finally {
            synchronized(volumeCacheLock) {
                if (--gate.readers == 0) volumeGates.remove(key)
            }
        }
    }

    private suspend fun verifyAccess(key: VolumeKey) {
        currentCoroutineContext().ensureActive()
        if (identityProvider?.invoke() != key.identity || DownloadRoutingStore.sourceRevision(id) != key.network) {
            throw SourceException("来源设置已变更，请重新打开章节。", webOrigin.toString())
        }
    }

    private fun cacheFreshMillis(): Long = cachePreferences().freshMillis(ContentCacheKind.PAGE_MANIFEST)

    private fun trimCaches(now: Long, freshMillis: Long) {
        catalogs.entries.removeAll { now - it.value.observedAt !in 0L until minOf(freshMillis, CATALOG_FRESH_MS) }
        texts.entries.removeAll { now - it.value.observedAt !in 0L until minOf(freshMillis, TEXT_FRESH_MS) }
        while (catalogs.size > MAX_CACHED_CATALOGS) catalogs.remove(catalogs.keys.first())
        while (texts.size > MAX_CACHED_TEXTS || texts.values.sumOf { it.body.length } > MAX_CACHED_TEXT_CHARS) {
            texts.remove(texts.keys.first())
        }
    }

    private fun cachedText(key: VolumeKey, catalog: VolumeCatalog): String? {
        val now = monotonicTimeMillis()
        val freshMillis = cacheFreshMillis()
        return synchronized(volumeCacheLock) {
            trimCaches(now, freshMillis)
            val cached = texts.remove(key)?.takeIf { it.catalog == catalog }
            if (cached != null) texts[key] = cached
            cached?.body
        }
    }

    private fun cacheText(key: VolumeKey, catalog: VolumeCatalog, body: String) {
        val now = monotonicTimeMillis()
        val freshMillis = cacheFreshMillis()
        synchronized(volumeCacheLock) {
            if (freshMillis > 0 && catalog.cacheable() && body.length <= MAX_CACHED_TEXT_CHARS) {
                texts[key] = CachedText(catalog, body, now)
            }
            trimCaches(now, freshMillis)
        }
    }

    private suspend fun loadCatalog(
        bookId: String, volumeId: String, identity: CopyAnonymousIdentity?, listLocked: Boolean,
    ): VolumeCatalog {
        val response = json(bookUrl(bookId, "volume", volumeId, detailParameters = true), "卷内目录", identity)
        val volume = response.optJSONObject("volume")
        val locked = response.optBoolean("is_lock") || response.optInt("is_lock") == 1
        if (volume == null && locked) throw NovelAccessException("本卷未开放访问，请查看来源权限。")
        val resolved = volume ?: malformed("卷内目录")
        if (resolved.optString("id") != volumeId) malformed("分卷标识")
        verifyOwner(resolved, "book_path_word", bookId)
        val book = response.optJSONObject("book")
        book?.let { verifyOwner(it, "path_word", bookId) }
        val rows = if (!locked || listLocked) {
            val contents = resolved.optJSONArray("contents")
            if (contents == null && locked) throw NovelAccessException("本卷未开放访问，请查看来源权限。")
            entries(volumeId, contents ?: malformed("卷内目录"), locked)
        } else emptyList()
        return VolumeCatalog(
            locked, rows, resolved.optString("txt_addr"), resolved.optString("txt_encoding").trim(),
            book?.optString("datetime_updated").orEmpty(), resolved.optString("datetime_updated"),
        )
    }

    private suspend fun loadText(catalog: VolumeCatalog): String {
        val address = novelMediaUrl(catalog.address, webOrigin.toString()) ?: malformed("卷正文地址")
        val encoding = catalog.encoding.ifEmpty { malformed("卷正文编码") }
        // The asset URL is owned by the response. Do not send identity headers or the account session to it.
        return http.request(Request.Builder().url(address).header("Accept", "*/*").build(), "小说正文",
            webOrigin.toString(), maximumBytes = SourceHttp.MAX_TEXT_BYTES,
            decodeText = { bytes -> decodeNovelText(bytes, encoding) }).text
    }

    private suspend fun readText(body: String, entry: Entry): NovelDocument {
        val start = entry.startLine
        val end = entry.endLine
        if (start !in 0 until end) malformed("正文目录行号")
        val caller = currentCoroutineContext()
        // Scan past earlier lines without allocating them. Keep CRLF and the final empty line
        // exactly as the old split did, because chapter ranges and saved positions are line-based.
        val blocks = ArrayList<NovelBlock.Text>(minOf(end - start, 256))
        var offset = 0
        for (line in 0 until end) {
            if (line % 256 == 0) caller.ensureActive()
            if (offset > body.length) malformed("正文目录行号")
            val newline = body.indexOfAny(lineBreaks, offset)
            if (line >= start) {
                val content = body.substring(offset, if (newline == -1) body.length else newline)
                blocks.add(NovelBlock.Text(KsText.references(content)))
            }
            offset = when {
                newline == -1 -> body.length + 1
                body[newline] == '\r' && body.getOrNull(newline + 1) == '\n' -> newline + 2
                else -> newline + 1
            }
        }
        if (blocks.none { it.text.isNotBlank() }) malformed("章节正文")
        return NovelDocument(blocks)
    }

    private data class Entry(
        val type: Int, val chapter: NovelChapter, val startLine: Int, val endLine: Int, val image: String,
    )

    private fun entries(volumeId: String, rows: JSONArray, locked: Boolean): List<Entry> = buildList {
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: malformed("卷内条目")
            val type = row.optInt("content_type")
            if (type != TEXT && type != IMAGE) continue
            val title = row.optString("name").trim().ifEmpty {
                if (type == IMAGE) "插图" else malformed("章节标题")
            }
            val start = row.optInt("start_lines", -1)
            val end = row.optInt("end_lines", -1)
            val image = if (type == IMAGE) row.optString("content") else ""
            val contentIdentity = if (type == TEXT) "$start:$end" else image.substringBefore('?').substringBefore('#')
            // The source exposes no per-entry ID. Keep raw ordinals and verify their entry descriptor
            // before using saved positions, so catalog edits cannot send a reader into a different chapter.
            val hash = sha256("$type\u0000$title\u0000$contentIdentity".encodeToByteArray())
                .take(10).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
            val identity = "$volumeId:$index:$hash"
            add(Entry(type, NovelChapter(identity, title, locked = locked), start, end, image))
        }
    }

    private fun bookUrl(bookId: String, vararg suffix: String, detailParameters: Boolean = false): HttpUrl =
        apiOrigin.newBuilder().addPathSegments("api/v3/book").addPathSegment(segment(bookId)).apply {
            suffix.forEach { addPathSegment(it) }
            if (detailParameters) {
                addQueryParameter("in_mainland", "true")
                addQueryParameter("request_id", buildString(10) { repeat(10) { append(Random.nextInt(36).toString(36)) } })
            }
        }.build()

    private suspend fun json(
        url: HttpUrl, operation: String, identity: CopyAnonymousIdentity? = identityProvider?.invoke(),
    ): JSONObject {
        val request = Request.Builder().url(url.newBuilder().setQueryParameter("platform", "3").build())
        val publicHeaders = identity?.headers() ?: mapOf(
            "Accept" to "application/json",
            "User-Agent" to "COPY/3.1.1",
            "source" to "copyApp",
            "platform" to "3",
            "version" to "3.1.1",
            "Referer" to "com.copymanga.app-3.1.1",
        )
        publicHeaders.forEach { (name, value) -> request.header(name, value) }
        val response = http.request(request.build(), operation, webOrigin.toString())
        val envelope = try { JSONObject(response.text) } catch (_: dev.mangaflow.json.JSONException) { malformed(operation) }
        val code = envelope.optInt("code", -1)
        if (code != 200) http.rejectCopy(url, code, response)
        return envelope.optJSONObject("results") ?: malformed(operation)
    }

    private fun segment(value: String): String {
        if (!isCopyNovelSegment(value)) malformed("来源标识")
        return value
    }

    private fun verifyOwner(data: JSONObject, key: String, expected: String) {
        val owner = data.optString(key)
        if (owner.isNotEmpty() && owner != expected) malformed("小说归属")
    }

    private fun malformed(part: String): Nothing = throw SourceException("拷贝小说返回的${part}格式异常。", webOrigin.toString())

    private companion object {
        const val PAGE_SIZE = 20
        const val TEXT = 1
        const val IMAGE = 2
        const val CATALOG_FRESH_MS = 12_000L
        const val TEXT_FRESH_MS = 90_000L
        const val MAX_CACHED_CATALOGS = 8
        const val MAX_CACHED_TEXTS = 2
        const val MAX_CACHED_TEXT_CHARS = 8 * 1024 * 1024
        const val MAX_VOLUME_ENTRIES = 2_048
        const val MAX_CATALOG_CHARS = 256 * 1024
        val lineBreaks = charArrayOf('\r', '\n')
    }
}

private object KsText {
    private val references = Regex("&#(?:([0-9]+)|[xX]([0-9a-fA-F]+));")
    fun references(text: String): String = references.replace(text) { match ->
        val hex = match.groups[2]?.value
        val code = if (hex != null) hex.toIntOrNull(16) else match.groups[1]?.value?.toIntOrNull()
        when {
            code == null || code < 0x20 || code in 0x7f..0x9f || code in 0xd800..0xdfff ||
                code in 0x2028..0x2029 || code > 0x10ffff -> match.value
            code <= 0xffff -> code.toChar().toString()
            else -> {
                val plane = code - 0x10000
                buildString(2) {
                    append((0xd800 + (plane shr 10)).toChar())
                    append((0xdc00 + (plane and 0x3ff)).toChar())
                }
            }
        }
    }
}
