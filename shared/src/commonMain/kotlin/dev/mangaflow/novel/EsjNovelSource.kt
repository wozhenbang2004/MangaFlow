package dev.mangaflow.novel

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element
import dev.mangaflow.data.SourceException
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.Request
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** ESJ Zone's public book and forum pages. Account and password gates remain with the source. */
internal class EsjNovelSource(policy: ExperiencePolicyStore? = null) : NovelSource {
    override val id = "esjzone"
    override val label = "ESJ Zone"
    override val feeds = setOf(NovelFeed.DISCOVER)
    private val origin = "https://www.esjzone.one/".toHttpUrl()
    private val http = NovelHttp(novelRouteId(id), policy)
    private val bookPath = Regex("^/detail/([0-9]{1,18})[.]html$")
    private val chapterPath = Regex("^/forum/([0-9]{1,18})/([0-9]{1,18})[.]html$")
    private val sourceId = Regex("^[0-9]{1,18}$")
    private val siteHosts = setOf("www.esjzone.one", "esjzone.one", "www.esjzone.cc", "esjzone.cc")

    override suspend fun feed(kind: NovelFeed, page: Int): NovelPage = withContext(Dispatchers.Default) {
        if (kind !in feeds) return@withContext NovelPage()
        require(page in 0 until Int.MAX_VALUE - 1)
        val url = origin.newBuilder().addPathSegments("list-01/${page + 1}.html").build()
        val document = html(url, "轻小说发现")
        val books = books(document, url)
        if (page == 0 && books.isEmpty()) throw SourceException("ESJ Zone 未返回书目列表。", url.toString())
        val nextPath = "/list-01/${page + 2}.html"
        val hasMore = books.isNotEmpty() && document.select("a[href]").any {
            ownedLink(url, it.attr("href"))?.encodedPath == nextPath
        }
        NovelPage(books, hasMore)
    }

    override suspend fun search(query: String, page: Int): NovelPage = withContext(Dispatchers.Default) {
        if (page != 0 || query.isBlank()) return@withContext NovelPage()
        val url = origin.newBuilder().addPathSegment("tags").addPathSegment(query.trim()).addPathSegment("").build()
        val document = html(url, "轻小说搜索")
        val books = books(document, url)
        if (books.isEmpty() && document.selectFirst(".card-body .card-title a[href]") != null && !document.hasNovelNoResults()) {
            throw SourceException("ESJ Zone 书目格式异常。", url.toString())
        }
        NovelPage(books)
    }

    override suspend fun detail(bookId: String): NovelDetail = withContext(Dispatchers.Default) {
        val url = bookUrl(bookId)
        val document = html(url, "轻小说详情")
        val root = document.selectFirst("#chapterList")
            ?: throw SourceException("ESJ Zone 未返回卷章目录。", url.toString())
        val title = document.selectFirst("h2.text-normal")?.text().orEmpty().trim()
        if (title.isEmpty()) throw SourceException("ESJ Zone 未返回书名。", url.toString())
        val sections = volumes(root, url, bookId)
        if (sections.isEmpty()) throw SourceException("ESJ Zone 卷章目录缺失或格式已变化。", url.toString())
        val book = NovelBook(
            sourceId = id,
            id = bookId,
            title = title,
            author = document.select("li").firstOrNull { row ->
                row.selectFirst("strong")?.text()?.startsWith("作者") == true
            }?.selectFirst("a")?.text().orEmpty(),
            cover = novelCover(document.selectFirst(".product-gallery img"), url),
            summary = document.select(".description p").joinToString("\n") { it.text() }
                .ifBlank { document.selectFirst(".description")?.text().orEmpty() },
            url = url.toString(),
            latest = sections.lastOrNull()?.chapters?.lastOrNull()?.title.orEmpty(),
            updated = document.select("li").firstOrNull { row ->
                row.selectFirst("strong")?.text()?.let { it.startsWith("更新日期") || it.startsWith("更新時間") } == true
            }?.ownText().orEmpty(),
        )
        NovelDetail(book, sections)
    }

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument = withContext(Dispatchers.Default) {
        require(sourceId.matches(bookId) && sourceId.matches(chapter.id))
        if (chapter.locked) throw NovelAccessException("此章节需要 ESJ Zone 原站权限。")
        val url = origin.newBuilder().addPathSegments("forum/$bookId/${chapter.id}.html").build()
        val document = html(url, "章节正文")
        if (document.selectFirst("#btn-send-pw") != null) {
            throw NovelAccessException("此章节需要在 ESJ Zone 原站输入章节密码。")
        }
        val body = document.selectFirst(".forum-content")
        if (body == null) {
            if (document.selectFirst(".page-title h1")?.text() in setOf("論壇", "论坛")) {
                throw NovelAccessException("请在 ESJ Zone 原站登录后阅读此章节。")
            }
            throw SourceException("ESJ Zone 未返回章节正文。", url.toString())
        }
        val blocks = novelHtmlBlocks(body, url.toString())
        if (blocks.isEmpty()) throw SourceException("ESJ Zone 返回了空章节。", url.toString())
        NovelDocument(blocks)
    }

    private fun bookUrl(bookId: String): HttpUrl {
        require(sourceId.matches(bookId))
        return origin.newBuilder().addPathSegments("detail/$bookId.html").build()
    }

    private suspend fun html(url: HttpUrl, operation: String): Document {
        val request = Request.Builder().url(url).header("Accept", "text/html")
            .header("Referer", origin.toString()).build()
        val page = try {
            http.request(request, operation, url.toString()).text
        } catch (failure: SourceException) {
            if (failure.httpStatus == 401) {
                throw NovelAccessException("ESJ Zone 要求在原站登录。", signInRequired = true)
            }
            throw failure
        }
        val document = Ksoup.parse(page, url.toString())
        if (document.selectFirst("#challenge-form") != null) {
            throw NovelAccessException("ESJ Zone 要求在原站完成访问验证。", providerDenied = true)
        }
        return document
    }

    private fun books(document: Document, url: HttpUrl): List<NovelBook> =
        document.select(".card-body").mapNotNull { row ->
            val anchor = row.selectFirst(".card-title a[href]") ?: return@mapNotNull null
            val target = ownedLink(url, anchor.attr("href")) ?: return@mapNotNull null
            val bookId = bookPath.matchEntire(target.encodedPath)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = anchor.text().trim()
            if (title.isEmpty()) return@mapNotNull null
            val artwork = row.parent()?.selectFirst(".card-img-tiles img, .card-img-top img, img.card-img-top")
                ?: row.parent()?.selectFirst(".card-img-tiles [data-src], .card-img-tiles[data-src]")
            NovelBook(
                sourceId = id,
                id = bookId,
                title = title,
                author = row.selectFirst(".card-author a, .card-author")?.text().orEmpty(),
                cover = novelCover(artwork, url),
                url = bookUrl(bookId).toString(),
                latest = row.selectFirst(".card-ep a, .card-ep")?.text().orEmpty(),
            )
        }.distinctBy { it.id }

    private fun volumes(root: Element, url: HttpUrl, bookId: String): List<NovelVolume> {
        val result = mutableListOf<NovelVolume>()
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
            result += NovelVolume("section:$occurrence:$name", name, rows)
        }
        fun walk(node: Element) {
            when (node.tagName()) {
                "script", "style", "link", "meta" -> return
                "details" -> {
                    flush()
                    val parentName = name
                    name = node.children().firstOrNull { it.tagName() == "summary" }?.text().orEmpty()
                        .trim().ifBlank { parentName }
                    node.children().filter { it.tagName() != "summary" }.forEach(::walk)
                    flush()
                    name = parentName
                }
                "h1", "h2", "h3", "h4", "h5", "h6", "summary" -> {
                    val heading = node.text().trim()
                    if (heading.isNotEmpty()) {
                        flush()
                        name = heading
                    }
                }
                "a" -> {
                    val path = ownedLink(url, node.attr("href"))?.encodedPath ?: return
                    val match = chapterPath.matchEntire(path) ?: return
                    if (match.groupValues[1] != bookId) return
                    val chapterId = match.groupValues[2]
                    val title = node.attr("data-title").trim().ifBlank { node.text().trim() }
                    if (title.isNotEmpty()) {
                        chapters += NovelChapter(chapterId, title)
                    }
                }
                else -> node.children().forEach(::walk)
            }
        }
        walk(root)
        flush()
        return result
    }

    private fun ownedLink(base: HttpUrl, href: String): HttpUrl? = base.resolve(href)?.takeIf {
        href.isNotBlank() && it.isHttps && it.port == 443 && it.host in siteHosts &&
            it.username.isEmpty() && it.password.isEmpty()
    }
}
