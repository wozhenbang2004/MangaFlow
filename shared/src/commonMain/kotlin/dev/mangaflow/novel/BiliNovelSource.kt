package dev.mangaflow.novel

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import dev.mangaflow.data.SourceException
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.Request
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Public lists, catalogue, and readable pages of 哔哩轻小说. Search keeps the site's browser verification. */
internal class BiliNovelSource(policy: ExperiencePolicyStore? = null) : NovelSource {
    override val id = "bilinovel"
    override val label = "哔哩轻小说"
    override val feeds = setOf(NovelFeed.LATEST, NovelFeed.POPULAR)
    override val canSearch = false
    private val origin = "https://www.bilinovel.net/".toHttpUrl()
    private val http = NovelHttp(novelRouteId(id), policy)
    private val bookPath = Regex("^/novel/([0-9]{1,18})[.]html$")
    private val chapterPath = Regex("^/novel/([0-9]{1,18})/([0-9]{1,18})(?:_([0-9]{1,3}))?[.]html$")
    private val sourceId = Regex("^[0-9]{1,18}$")
    private val nextPageMetadata = Regex("""\burl_next\s*:\s*['"]([^'"]+)['"]""")
    private val blockedNotice = Regex("""[（(]\s*(?:內容加載失敗|内容加载失败)""")

    override suspend fun search(query: String, page: Int): NovelPage =
        throw NovelAccessException("哔哩轻小说的搜索需要在原站完成验证。可从最新或热门列表进入。")

    override suspend fun feed(kind: NovelFeed, page: Int): NovelPage = withContext(Dispatchers.Default) {
        if (kind !in feeds) return@withContext NovelPage()
        require(page in 0 until Int.MAX_VALUE - 1)
        fun path(number: Int): String = when (kind) {
            NovelFeed.LATEST -> "/wenku/lastupdate_0_0_0_0_0_0_0_${number}_0.html"
            NovelFeed.POPULAR -> "/top/monthvisit/$number.html"
            NovelFeed.DISCOVER -> error("哔哩轻小说未声明发现列表。")
        }
        val url = origin.resolve(path(page + 1)) ?: error("哔哩轻小说列表地址无效。")
        val document = html(url, "轻小说列表")
        val books = document.select(".book-ol li.book-li, ol.jsBooks > li.book-li").mapNotNull { row ->
            val anchor = row.selectFirst("a.book-layout[href], a[href^=/novel/]") ?: return@mapNotNull null
            val target = ownedLink(url, anchor.attr("href")) ?: return@mapNotNull null
            val bookId = bookPath.matchEntire(target.encodedPath)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = row.selectFirst(".book-title")?.text().orEmpty().trim()
            if (title.isEmpty()) return@mapNotNull null
            NovelBook(
                sourceId = id,
                id = bookId,
                title = title,
                author = row.selectFirst(".book-author")?.ownText().orEmpty(),
                cover = novelCover(row.selectFirst(".book-cover img"), url),
                summary = row.selectFirst(".book-desc, .book-intro")?.text().orEmpty(),
                url = bookUrl(bookId).toString(),
            )
        }.distinctBy { it.id }
        if (page == 0 && books.isEmpty()) {
            throw SourceException("哔哩轻小说未返回书目列表。", url.toString())
        }
        val nextPath = path(page + 2)
        val hasMore = books.isNotEmpty() && document.select("a[href]").any {
            ownedLink(url, it.attr("href"))?.encodedPath == nextPath
        }
        NovelPage(books, hasMore, confirmedNextPage = (page + 1).takeIf { hasMore && it < Int.MAX_VALUE - 1 })
    }

    override suspend fun detail(bookId: String): NovelDetail = withContext(Dispatchers.Default) {
        val url = bookUrl(bookId)
        val document = html(url, "轻小说详情")
        val title = document.selectFirst("#bookDetailWrapper h1.book-title, h1.book-title")
            ?.text().orEmpty().trim()
        if (title.isEmpty()) throw SourceException("哔哩轻小说未返回书名。", url.toString())
        val path = "/novel/$bookId/catalog"
        val linkedCatalog = document.selectFirst("#btnReadBook[href]")?.attr("href")
            ?.let { ownedLink(url, it) }
            ?.takeIf { it.encodedPath.trimEnd('/') in setOf(path, "$path.html") }
        val catalog = linkedCatalog ?: origin.resolve(path) ?: error("哔哩轻小说目录地址无效。")
        val sections = volumes(html(catalog, "轻小说目录"), catalog, bookId)
        if (sections.isEmpty()) throw SourceException("哔哩轻小说未返回卷章目录。", catalog.toString())
        val book = NovelBook(
            sourceId = id,
            id = bookId,
            title = title,
            author = document.selectFirst(".book-rand-a .authorname, .authorname")?.text().orEmpty(),
            cover = novelCover(document.selectFirst(".module-item-cover img.book-cover, img.book-cover"), url),
            summary = document.selectFirst("#bookSummary content, #bookSummary")?.text().orEmpty(),
            url = url.toString(),
            latest = document.selectFirst(".book-status .book-meta-r p")?.text().orEmpty()
                .ifBlank { sections.last().chapters.last().title },
            updated = document.selectFirst(".book-status .book-meta-l")?.text().orEmpty()
                .replaceFirst(Regex("^最後更新[·:： ]*|^最后更新[·:： ]*"), ""),
        )
        NovelDetail(book, sections)
    }

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument = withContext(Dispatchers.Default) {
        require(sourceId.matches(bookId) && sourceId.matches(chapter.id))
        if (chapter.locked) throw NovelAccessException("此章节需要哔哩轻小说原站权限。")
        var url = origin.newBuilder().addPathSegments("novel/$bookId/${chapter.id}.html").build()
        val blocks = mutableListOf<NovelBlock>()
        repeat(24) {
            val document = html(url, "章节正文")
            val root = document.selectFirst("#acontent")
                ?: throw SourceException("哔哩轻小说未返回章节正文。", url.toString())
            if (blockedNotice.containsMatchIn(root.text())) {
                throw NovelAccessException("哔哩轻小说只返回了部分正文，请前往原站阅读。")
            }
            val section = novelHtmlBlocks(root, origin.toString())
            if (section.isEmpty()) throw SourceException("哔哩轻小说返回了空白正文。", url.toString())
            blocks += section
            url = nextPage(document, url, bookId, chapter.id)
                ?: return@withContext NovelDocument(blocks.toList())
        }
        throw SourceException("哔哩轻小说章节页数超出读取范围。", url.toString())
    }

    private fun nextPage(document: Document, current: HttpUrl, bookId: String, chapterId: String): HttpUrl? {
        val currentPart = chapterPath.matchEntire(current.encodedPath)?.groupValues?.get(3)?.toIntOrNull() ?: 1
        val raw = document.select("script").asSequence().mapNotNull { script ->
            nextPageMetadata.find(script.data())?.groupValues?.get(1)
        }.firstOrNull()
        val candidates = listOfNotNull(raw) + document.select("a[rel=next][href]").map { it.attr("href") }
        return candidates.asSequence().mapNotNull { ownedLink(current, it) }.firstOrNull { target ->
            val match = chapterPath.matchEntire(target.encodedPath) ?: return@firstOrNull false
            match.groupValues[1] == bookId && match.groupValues[2] == chapterId &&
                match.groupValues[3].toIntOrNull() == currentPart + 1
        }
    }

    private fun volumes(document: Document, url: HttpUrl, bookId: String): List<NovelVolume> {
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
        for (item in document.select(".chapter-bar, .chapter-li.jsChapter")) {
            if (item.hasClass("chapter-bar")) {
                flush()
                name = item.selectFirst("h3")?.text().orEmpty().trim().ifBlank { item.text().trim() }
                    .ifBlank { "正文" }
                continue
            }
            val anchor = item.selectFirst("a[href]") ?: continue
            val target = ownedLink(url, anchor.attr("href")) ?: continue
            val match = chapterPath.matchEntire(target.encodedPath) ?: continue
            val title = anchor.text().trim()
            val chapterId = match.groupValues[2]
            if (match.groupValues[1] != bookId || title.isEmpty()) continue
            chapters += NovelChapter(chapterId, title)
        }
        flush()
        return sections
    }

    private fun bookUrl(bookId: String): HttpUrl {
        require(sourceId.matches(bookId))
        return origin.newBuilder().addPathSegments("novel/$bookId.html").build()
    }

    private suspend fun html(url: HttpUrl, operation: String): Document {
        val request = Request.Builder().url(url).header("Accept", "text/html")
            .header("Referer", origin.toString()).build()
        val text = http.request(request, operation, url.toString()).text
        val document = Ksoup.parse(text, url.toString())
        if (document.selectFirst("#challenge-form") != null) {
            throw NovelAccessException("哔哩轻小说要求在原站完成访问验证。", providerDenied = true)
        }
        return document
    }

    private fun ownedLink(base: HttpUrl, href: String): HttpUrl? = base.resolve(href)?.takeIf {
        href.isNotBlank() && it.isHttps && it.port == 443 && it.host == origin.host &&
            it.username.isEmpty() && it.password.isEmpty()
    }
}
