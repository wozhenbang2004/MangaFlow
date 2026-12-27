package dev.mangaflow.novel

import dev.mangaflow.data.SourceException
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.Request
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.time.Instant

/** Novelia's public ranking and web-novel routes. The live instance may require its own account. */
internal class NoveliaSource(policy: ExperiencePolicyStore? = null) : NovelSource {
    override val id = "novelia"
    override val label = "Novelia"
    override val feeds = setOf(NovelFeed.POPULAR)
    private val origin = "https://n.novelia.cc/".toHttpUrl()
    private val http = NovelHttp(novelRouteId(id), policy)
    private val providers = setOf("syosetu", "kakuyomu", "novelup", "hameln", "alphapolis")
    private val remoteId = Regex("^[A-Za-z0-9_-]{1,100}$")

    override suspend fun feed(kind: NovelFeed, page: Int): NovelPage = withContext(Dispatchers.Default) {
        if (kind !in feeds) return@withContext NovelPage()
        require(page in 0 until Int.MAX_VALUE - 1)
        val url = origin.newBuilder().addPathSegments("api/novel/rank/syosetu")
            .addQueryParameter("type", "综合").addQueryParameter("range", "每日")
            .addQueryParameter("status", "全部").addQueryParameter("page", (page + 1).toString()).build()
        list(json(url, "轻小说日榜"), url, page)
    }

    override suspend fun search(query: String, page: Int): NovelPage = withContext(Dispatchers.Default) {
        require(page >= 0)
        if (query.isBlank()) return@withContext NovelPage()
        val url = origin.newBuilder().addPathSegments("api/novel")
            .addQueryParameter("page", page.toString()).addQueryParameter("pageSize", "20")
            .addQueryParameter("provider", providers.joinToString(","))
            .addQueryParameter("level", "1").addQueryParameter("sort", "2")
            .addQueryParameter("query", query.trim()).build()
        list(json(url, "轻小说搜索"), url, page)
    }

    override suspend fun detail(bookId: String): NovelDetail = withContext(Dispatchers.Default) {
        val (provider, novelId) = splitBookId(bookId)
        val url = apiBook(provider, novelId)
        val data = json(url, "轻小说详情")
        val toc = data.optJSONArray("toc") ?: throw SourceException("Novelia 未返回卷章目录。", url.toString())
        val sections = mutableListOf<NovelVolume>()
        val seen = mutableSetOf<String>()
        val occurrences = mutableMapOf<String, Int>()
        var name = "正文"
        val chapters = mutableListOf<NovelChapter>()
        fun flush() {
            if (chapters.isEmpty()) return
            val rows = chapters.directoryChapters().filter { seen.add(it.id) }
            chapters.clear()
            if (rows.isEmpty()) return
            val occurrence = (occurrences[name] ?: 0) + 1
            occurrences[name] = occurrence
            sections += NovelVolume("section:$occurrence:$name", name, rows)
        }
        for (index in 0 until toc.length()) {
            val entry = toc.optJSONObject(index) ?: continue
            val chapterId = entry.opt("chapterId") as? String
            val title = title(entry)
            if (chapterId.isNullOrBlank()) {
                flush()
                name = title.ifBlank { "正文" }
            } else if (remoteId.matches(chapterId) && title.isNotBlank()) {
                chapters += NovelChapter(chapterId, title)
            }
        }
        flush()
        if (toc.length() > 0 && sections.isEmpty()) throw SourceException("Novelia 卷章目录缺失或格式已变化。", url.toString())
        val book = book(data, provider, novelId)
            ?: throw SourceException("Novelia 未返回书名。", url.toString())
        NovelDetail(book.copy(latest = sections.lastOrNull()?.chapters?.lastOrNull()?.title.orEmpty()), sections)
    }

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument = withContext(Dispatchers.Default) {
        val (provider, novelId) = splitBookId(bookId)
        require(remoteId.matches(chapter.id))
        if (chapter.locked) throw NovelAccessException("此章节需要 Novelia 原站权限。")
        val url = apiBook(provider, novelId).newBuilder().addPathSegment("chapter").addPathSegment(chapter.id).build()
        val data = json(url, "章节正文")
        val original = data.optJSONArray("paragraphs")
            ?: throw SourceException("Novelia 未返回章节正文。", url.toString())
        val translated = listOf("sakuraParagraphs", "gptParagraphs", "youdaoParagraphs", "baiduParagraphs")
            .mapNotNull { key -> data.optJSONArray(key)?.takeIf { it.length() == original.length() } }
        val referer = workUrl(provider, novelId)
        val blocks = (0 until original.length()).mapNotNull { index ->
            val source = (original.opt(index) as? String).orEmpty().trim()
            val translation = translated.firstNotNullOfOrNull {
                (it.opt(index) as? String)?.trim()?.takeIf(String::isNotEmpty)
            }
            val text = if (source.startsWith("<图片>")) source else translation ?: source
            when {
                text.isEmpty() -> null
                text.startsWith("<图片>") -> novelMediaUrl(text.removePrefix("<图片>").trim(), referer)
                    ?.let { NovelBlock.Image(it, referer) }
                else -> NovelBlock.Text(text)
            }
        }
        if (blocks.isEmpty()) throw SourceException("Novelia 返回了空章节。", url.toString())
        NovelDocument(blocks)
    }

    private fun list(data: JSONObject, url: HttpUrl, page: Int): NovelPage {
        val items = data.optJSONArray("items") ?: throw SourceException("Novelia 未返回书目列表。", url.toString())
        val books = (0 until items.length()).mapNotNull { index ->
            val row = items.optJSONObject(index) ?: return@mapNotNull null
            book(row, row.optString("providerId"), row.optString("novelId"))
        }.distinctBy { it.id }
        if (items.length() > 0 && books.isEmpty()) throw SourceException("Novelia 书目格式异常。", url.toString())
        return NovelPage(books, books.isNotEmpty() && page.toLong() + 1 < data.optInt("pageNumber", 0).toLong())
    }

    private fun book(data: JSONObject, provider: String, novelId: String): NovelBook? {
        if (provider !in providers || !remoteId.matches(novelId)) return null
        val title = title(data)
        if (title.isEmpty()) return null
        val authors = data.optJSONArray("authors")
        val author = if (authors == null) "" else (0 until authors.length()).mapNotNull { index ->
            authors.optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
        }.joinToString("、")
        val description = (data.opt("introductionZh") as? String).orEmpty().ifBlank {
            (data.opt("introductionJp") as? String).orEmpty()
        }
        val updated = data.optLong("updateAt", data.optLong("syncAt", 0))
        return NovelBook(
            sourceId = id,
            id = "$provider/$novelId",
            title = title,
            author = author,
            aliases = data.novelAliases(title, "titleZh", "titleJp"),
            summary = "日文网文的中文机器翻译，缺译段落显示原文。".let { notice ->
                if (description.isBlank()) notice else "$notice\n\n$description"
            },
            url = workUrl(provider, novelId),
            updated = updated.takeIf { it in 1..253402300799L }
                ?.let { Instant.fromEpochSeconds(it).toString() }.orEmpty(),
        )
    }

    private fun title(value: JSONObject): String = (value.opt("titleZh") as? String).orEmpty().trim()
        .ifBlank { (value.opt("titleJp") as? String).orEmpty().trim() }

    private fun apiBook(provider: String, novelId: String): HttpUrl =
        origin.newBuilder().addPathSegments("api/novel").addPathSegment(provider).addPathSegment(novelId).build()

    private fun workUrl(provider: String, novelId: String): String =
        origin.newBuilder().addPathSegment("novel").addPathSegment(provider).addPathSegment(novelId).build().toString()

    private fun splitBookId(bookId: String): Pair<String, String> {
        val values = bookId.split('/')
        require(values.size == 2 && values[0] in providers && remoteId.matches(values[1]))
        return values[0] to values[1]
    }

    private suspend fun json(url: HttpUrl, operation: String): JSONObject {
        val request = Request.Builder().url(url).header("Accept", "application/json")
            .header("Referer", origin.toString()).build()
        val response = try {
            http.request(request, operation, url.toString())
        } catch (failure: SourceException) {
            if (failure.httpStatus == 401) throw NovelAccessException("Novelia 的此项功能需要在原站登录。", signInRequired = true)
            throw failure
        }
        return runCatching { JSONObject(response.text) }.getOrElse {
            throw SourceException("Novelia 返回的数据无法读取。", url.toString(), cause = it)
        }
    }
}
