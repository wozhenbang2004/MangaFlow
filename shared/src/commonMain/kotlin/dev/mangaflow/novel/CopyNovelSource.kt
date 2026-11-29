package dev.mangaflow.novel

import dev.mangaflow.data.CopyAnonymousIdentity
import dev.mangaflow.data.CopyMangaConfig
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.SourceHttp
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.Request
import dev.mangaflow.platform.sha256
import kotlin.random.Random

/** Public novel contract documented by Kira at 480ddf3. Account and asset requests stay separate. */
internal class CopyNovelSource(
    identityProvider: (() -> CopyAnonymousIdentity)? = null,
    config: CopyMangaConfig = CopyMangaConfig(),
) : NovelSource {
    override val id = "copy"
    override val label = "拷贝小说"
    override val feeds = setOf(NovelFeed.DISCOVER, NovelFeed.LATEST, NovelFeed.POPULAR)

    private val apiOrigin = config.apiOrigin.toHttpUrl()
    private val webOrigin = config.websiteOrigin.toHttpUrl()
    private val http = SourceHttp(sourceId = id)
    private val identity by lazy { identityProvider?.invoke() }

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

    override suspend fun chapters(bookId: String, volume: NovelVolume): List<NovelChapter> {
        val data = volumeResponse(bookId, volume.id)
        val rows = data.volume.optJSONArray("contents")
        if (rows == null && data.locked) throw NovelAccessException("本卷未开放访问，请查看来源权限。")
        return entries(volume.id, rows ?: malformed("卷内目录"), data.locked).map { it.chapter }
    }

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument {
        if (chapter.locked) throw NovelAccessException("本卷未开放访问，请查看来源权限。")
        val volumeId = chapter.locator.substringBefore(':')
        val data = volumeResponse(bookId, volumeId)
        if (data.locked) throw NovelAccessException("本卷未开放访问，请查看来源权限。")
        val rows = data.volume.optJSONArray("contents") ?: malformed("卷内目录")
        val current = entries(volumeId, rows, locked = false)
            .firstOrNull { it.chapter.locator == chapter.locator && it.chapter.id == chapter.id }
            ?: throw SourceException("卷内目录已更新，请重新选择章节。", webOrigin.toString())
        if (current.type == IMAGE) {
            val image = novelMediaUrl(current.row.optString("content"), webOrigin.toString()) ?: malformed("插图地址")
            return NovelDocument(listOf(NovelBlock.Image(image)))
        }

        val address = novelMediaUrl(data.volume.optString("txt_addr"), webOrigin.toString()) ?: malformed("卷正文地址")
        val encoding = data.volume.optString("txt_encoding").trim().ifEmpty { malformed("卷正文编码") }
        // The asset URL is owned by the response. Do not send identity headers or the account session to it.
        val body = http.request(Request.Builder().url(address).header("Accept", "*/*").build(), "小说正文",
            webOrigin.toString(), maximumBytes = 8L * 1024 * 1024,
            decodeText = { bytes -> decodeNovelText(bytes, encoding) }).text
        val lines = body.split(lineBreak)
        val start = current.row.optInt("start_lines", -1)
        val end = current.row.optInt("end_lines", -1)
        if (start !in 0 until end || end > lines.size) malformed("正文目录行号")
        val blocks = lines.subList(start, end).map { NovelBlock.Text(KsText.references(it)) }
        if (blocks.none { it.text.isNotBlank() }) malformed("章节正文")
        return NovelDocument(blocks)
    }

    /** Public discussion page. Existing Copy account credentials are never sent here. */
    suspend fun comments(book: NovelBook): List<NovelComment> {
        require(book.sourceId == id) { "小说评论与当前来源不匹配。" }
        val bookUuid = book.remoteUuid.takeIf(copyUuid::matches) ?: malformed("小说评论标识")
        val url = apiOrigin.newBuilder().addPathSegments("api/v3/bookcomments")
            .addQueryParameter("book_id", bookUuid)
            .addQueryParameter("reply_id", "")
            .addQueryParameter("limit", "10")
            .addQueryParameter("offset", "0")
            .build()
        val rows = json(url, "小说评论", publicDiscussion = true).optJSONArray("list") ?: malformed("评论列表")
        if (rows.length() > 10) malformed("评论分页")
        return List(rows.length()) { index ->
            val row = rows.optJSONObject(index) ?: malformed("评论条目")
            val key = row.optString("id").trim().ifEmpty { malformed("评论标识") }
            val author = (row.opt("user_name") as? String)?.trim().orEmpty().ifEmpty { "未署名" }
            val text = (row.opt("comment") as? String)?.trim()?.takeIf(String::isNotEmpty) ?: malformed("评论正文")
            NovelComment(key, author, text, row.optString("create_at"))
        }.distinctBy(NovelComment::id)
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
            latest, updated, remoteUuid = row.optString("uuid").trim())
    }

    private data class VolumeResponse(val volume: JSONObject, val locked: Boolean)

    private suspend fun volumeResponse(bookId: String, volumeId: String): VolumeResponse {
        val response = json(bookUrl(bookId, "volume", segment(volumeId), detailParameters = true), "卷内目录")
        val volume = response.optJSONObject("volume")
        val locked = response.optBoolean("is_lock") || response.optInt("is_lock") == 1
        if (volume == null && locked) throw NovelAccessException("本卷未开放访问，请查看来源权限。")
        val resolved = volume ?: malformed("卷内目录")
        if (resolved.optString("id") != volumeId) malformed("分卷标识")
        verifyOwner(resolved, "book_path_word", bookId)
        response.optJSONObject("book")?.let { verifyOwner(it, "path_word", bookId) }
        return VolumeResponse(resolved, locked)
    }

    private data class Entry(val type: Int, val row: JSONObject, val chapter: NovelChapter)

    private fun entries(volumeId: String, rows: JSONArray, locked: Boolean): List<Entry> = buildList {
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: malformed("卷内条目")
            val type = row.optInt("content_type")
            if (type != TEXT && type != IMAGE) continue
            val title = row.optString("name").trim().ifEmpty {
                if (type == IMAGE) "插图" else malformed("章节标题")
            }
            val contentIdentity = if (type == TEXT) "${row.optInt("start_lines", -1)}:${row.optInt("end_lines", -1)}"
                else row.optString("content").substringBefore('?').substringBefore('#')
            // The source exposes no per-entry ID. Keep raw ordinals and verify their entry descriptor
            // before using saved positions, so catalog edits cannot send a reader into a different chapter.
            val hash = sha256("$type\u0000$title\u0000$contentIdentity".encodeToByteArray())
                .take(10).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
            val identity = "$volumeId:$index:$hash"
            add(Entry(type, row, NovelChapter(identity, title, locked = locked)))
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

    private suspend fun json(url: HttpUrl, operation: String, publicDiscussion: Boolean = false): JSONObject {
        val request = Request.Builder().url(url.newBuilder().setQueryParameter("platform", "3").build())
        val publicHeaders = (if (publicDiscussion) null else identity?.headers()) ?: mapOf(
            "Accept" to "application/json",
            "User-Agent" to "COPY/3.1.1",
            "source" to "copyApp",
            "platform" to "3",
            "version" to "3.1.1",
            "Referer" to "com.copymanga.app-3.1.1",
        )
        publicHeaders.forEach { (name, value) -> request.header(name, value) }
        if (publicDiscussion) {
            request.header("Origin", webOrigin.toString().trimEnd('/'))
                .header("Referer", webOrigin.toString())
                .header("sec-fetch-site", "same-site")
        }
        val body = http.request(request.build(), operation, webOrigin.toString()).text
        val envelope = try { JSONObject(body) } catch (_: dev.mangaflow.json.JSONException) { malformed(operation) }
        when (envelope.optInt("code", -1)) {
            200 -> return envelope.optJSONObject("results") ?: malformed(operation)
            401, 403 -> throw NovelAccessException("来源限制访问，请在原站查看账号或作品权限。")
            else -> throw SourceException("$operation 暂时无法读取，请重试或查看原站。", webOrigin.toString())
        }
    }

    private fun segment(value: String): String {
        if (value.length !in 1..256 || value == "." || value == ".." ||
            value.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f || it in "/?#:\\" }) malformed("来源标识")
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
        val lineBreak = Regex("\\r\\n|\\n|\\r")
        val copyUuid = Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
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
