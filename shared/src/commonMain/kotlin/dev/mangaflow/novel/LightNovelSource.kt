package dev.mangaflow.novel

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.data.SourceException
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONException
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.MediaType.Companion.toMediaType
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody.Companion.toRequestBody

/** Source-site JSON reader endpoints verified in Shiori v1.4.4. */
internal class LightNovelSource(policy: ExperiencePolicyStore? = null) : NovelSource {
    override val id = "lightnovel"
    override val label = "轻之国度"

    private val http = NovelHttp(novelRouteId(id), policy)

    override suspend fun search(query: String, page: Int): NovelPage {
        require(page in 0..MAX_PAGES) { "轻之国度分页超出范围。" }
        if (query.isBlank()) return NovelPage()
        val data = request(
            "api/bff/apk-search-result-v1",
            JSONObject(mapOf(
                "q" to query.trim(), "page" to page, "pageSize" to SEARCH_PAGE_SIZE, "sort" to "relevance",
                "source" to "", "work_type" to "", "preset" to "", "source_type" to "", "word_count_bucket" to "",
                "scope" to "", "status_bucket" to "", "channel_code" to "", "primary_tag" to "", "filters" to JSONObject(),
            )),
            "小说搜索",
        )
        val result = resultPage(data, page + 1, SEARCH_PAGE_SIZE, "小说搜索")
        when (val flag = data.optInt("has_next", -1)) {
            -1 -> if (!data.isNull("has_next")) malformed("分页状态")
            0, 1 -> if ((flag == 1) != result.hasMore) malformed("分页状态")
            else -> malformed("分页状态")
        }
        val books = List(result.rows.length()) { index -> book(result.rows.optJSONObject(index) ?: malformed("搜索条目")) }
        if (books.map(NovelBook::id).distinct().size != books.size) malformed("小说标识")
        return NovelPage(books, result.hasMore)
    }

    override suspend fun detail(bookId: String): NovelDetail {
        val key = remoteId(bookId)
        val data = request(DETAIL, JSONObject(mapOf("book_id" to key, "with_volumes" to 0)), "小说资料")
        val book = book(data)
        if (book.id != key) malformed("小说标识")
        val volumes = catalog(VOLUMES, mapOf("book_id" to key), "volume_id", "分卷目录").map { row ->
            if (!row.isNull("book_id") && remoteId(row.opt("book_id")) != key) malformed("分卷归属")
            val volumeId = remoteId(row.opt("volume_id"))
            NovelVolume(volumeId, row.optString("title").trim().ifEmpty { "未命名分卷" }, emptyList())
        }
        return NovelDetail(book, volumes)
    }

    override suspend fun chapters(bookId: String, volume: NovelVolume): List<NovelChapter> {
        val book = remoteId(bookId)
        val volumeId = remoteId(volume.id)
        return catalog(CHAPTERS, mapOf("book_id" to book, "volume_id" to volumeId), "chapter_id", "卷内目录").map { row ->
            if (remoteId(row.opt("book_id")) != book || remoteId(row.opt("volume_id")) != volumeId) malformed("章节归属")
            val chapterId = remoteId(row.opt("chapter_id"))
            val title = row.optString("title").trim().ifEmpty { malformed("章节标题") }
            val locked = if (row.isNull("locked")) false else when (row.optInt("locked", -1)) {
                0 -> false
                1 -> true
                else -> malformed("章节权限")
            }
            NovelChapter(chapterId, title, locked = locked)
        }
    }

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument =
        readChapter(bookId, chapter, null)

    override suspend fun readInVolume(bookId: String, volumeId: String, chapter: NovelChapter): NovelDocument =
        readChapter(bookId, chapter, remoteId(volumeId))

    private suspend fun readChapter(bookId: String, chapter: NovelChapter, volumeId: String?): NovelDocument {
        if (chapter.locked) throw NovelAccessException("该章未开放访问，请查看来源权限。")
        val book = remoteId(bookId)
        val chapterId = remoteId(chapter.locator)
        if (chapterId != chapter.id) malformed("章节标识")
        val data = request(CHAPTER, JSONObject(mapOf("book_id" to book, "chapter_id" to chapterId)), "小说正文")
        if (remoteId(data.opt("book_id")) != book || remoteId(data.opt("chapter_id")) != chapterId) malformed("章节归属")
        if (volumeId != null && !data.isNull("volume_id") && remoteId(data.opt("volume_id")) != volumeId)
            malformed("章节所属分卷")
        when (data.optInt("locked", -1)) {
            0 -> Unit
            1 -> throw NovelAccessException("该章未开放访问，请查看来源权限。")
            else -> malformed("章节权限")
        }
        val snapshot = data.optJSONObject("body_snapshot") ?: malformed("章节正文")
        val html = snapshot.opt("body_html") as? String
        val plain = snapshot.opt("body_text") as? String
        val blocks = when {
            !html.isNullOrBlank() -> {
                if (html.length > 2 * 1024 * 1024 || html.count { it == '<' } > 25_000) malformed("章节正文")
                val body = Ksoup.parse(html, ORIGIN).body()
                if (body.selectFirst("form,input[type=password]") != null)
                    throw NovelAccessException("来源要求验证后阅读。")
                novelHtmlBlocks(body, referer = ORIGIN).map { block ->
                    if (block is NovelBlock.Image && sourceImage(block.url) == null)
                        NovelBlock.Text("［来源未提供可读取的插图地址］")
                    else block
                }
            }
            !plain.isNullOrBlank() -> plain.lineSequence().map { NovelBlock.Text(it) }.toList()
            else -> malformed("章节正文")
        }
        if (blocks.isEmpty()) malformed("章节正文")
        return NovelDocument(blocks)
    }

    private data class ResultPage(val rows: JSONArray, val page: Int, val pages: Int, val total: Int) {
        val hasMore: Boolean get() = page < pages
    }

    private fun resultPage(data: JSONObject, requested: Int, size: Int, section: String): ResultPage {
        val rows = data.optJSONArray("list") ?: malformed(section)
        val pagination = data.optJSONObject("pagination") ?: malformed("分页信息")
        val page = pagination.optInt("page", -1)
        val count = pagination.optInt("page_count", -1)
        val total = pagination.optInt("total", -1)
        if (page != requested || count < page || total < rows.length() ||
            pagination.optInt("page_size", -1) != size || rows.length() > size ||
            (rows.length() == 0 && (total != 0 || page < count))) malformed("分页信息")
        return ResultPage(rows, page, count, total)
    }

    private suspend fun catalog(
        endpoint: String, fields: Map<String, String>, idKey: String, operation: String,
    ): List<JSONObject> {
        val rows = mutableListOf<JSONObject>()
        val identities = mutableSetOf<String>()
        var total: Int? = null
        var count: Int? = null
        for (page in 1..MAX_PAGES) {
            val payload = JSONObject(fields).put("page", page).put("pageSize", CATALOG_PAGE_SIZE)
            val result = resultPage(request(endpoint, payload, operation), page, CATALOG_PAGE_SIZE, operation)
            if (result.pages > MAX_PAGES || result.total > MAX_PAGES * CATALOG_PAGE_SIZE ||
                total?.let { it != result.total } == true || count?.let { it != result.pages } == true) malformed("目录分页")
            total = result.total
            count = result.pages
            for (index in 0 until result.rows.length()) {
                val row = result.rows.optJSONObject(index) ?: malformed(operation)
                if (!identities.add(remoteId(row.opt(idKey)))) malformed("目录条目标识")
                rows += row
            }
            if (!result.hasMore) {
                if (rows.size != result.total) malformed("目录条目数量")
                return rows
            }
        }
        malformed("目录分页")
    }

    private fun book(data: JSONObject): NovelBook {
        val book = remoteId(data.opt("book_id"))
        val title = (data.opt("title") as? String)?.trim().orEmpty().ifEmpty { malformed("小说标题") }
        val author = (data.opt("author_name") as? String)?.trim().orEmpty()
        val summary = (data.opt("summary_short") as? String)?.takeIf(String::isNotBlank)?.let {
            Ksoup.parse(it, ORIGIN).body().text()
        }.orEmpty()
        return NovelBook(id, book, title, author, sourceImage(data.optString("cover_url")).orEmpty(), summary,
            "${ORIGIN}book/$book", topics = data.novelTopics("primary_tag", "tags"))
    }

    private fun sourceImage(raw: String): String? {
        val url = novelMediaUrl(raw, ORIGIN) ?: return null
        val target = url.toHttpUrl()
        if (target.port != 443) return null
        val host = target.host
        return url.takeIf { host == "lightnovel.fun" || host.endsWith(".lightnovel.fun") }
    }

    private suspend fun request(path: String, body: JSONObject, operation: String): JSONObject {
        val request = Request.Builder().url("${ORIGIN}api/pc-proxy/$path")
            .header("Accept", "application/json")
            .header("Origin", ORIGIN.trimEnd('/'))
            .header("Referer", ORIGIN)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val raw = http.request(request, operation, ORIGIN).text
        val response = try { JSONObject(raw) } catch (_: JSONException) { malformed(operation) }
        if (response.optInt("code", -1) != 0) throw SourceException("$operation 暂时无法读取，请重试或查看原站。", ORIGIN)
        return response.optJSONObject("data") ?: malformed(operation)
    }

    private fun remoteId(value: Any?): String {
        val key = when (value) {
            is Long -> value.toString()
            is Int -> value.toString()
            is String -> value
            else -> malformed("来源标识")
        }
        if (!isLightNovelId(key)) malformed("来源标识")
        return key
    }

    private fun malformed(part: String): Nothing = throw SourceException("轻之国度返回的${part}格式异常。", ORIGIN)

    private companion object {
        const val ORIGIN = "https://www.lightnovel.fun/"
        const val DETAIL = "api/new-content-read/get-book-detail"
        const val VOLUMES = "api/new-content-read/get-book-volumes"
        const val CHAPTERS = "api/new-content-read/get-volume-chapters"
        const val CHAPTER = "api/new-content-read/get-chapter-detail"
        const val SEARCH_PAGE_SIZE = 20
        const val CATALOG_PAGE_SIZE = 50
        const val MAX_PAGES = 100
    }
}

private val lightNovelId = Regex("[1-9][0-9]{0,31}")
internal fun isLightNovelId(value: String): Boolean = lightNovelId.matches(value)
