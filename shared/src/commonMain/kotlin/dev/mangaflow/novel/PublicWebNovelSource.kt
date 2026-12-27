package dev.mangaflow.novel

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element
import dev.mangaflow.data.SourceException
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.json.JSONArray
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.Request
import io.ktor.http.decodeURLQueryComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class LinovelSource(policy: ExperiencePolicyStore? = null) : NovelSource {
    override val id = "linovel"
    override val label = "轻之文库"
    override val feeds = NovelFeed.entries.toSet()

    private val home = "https://www.linovel.net/".toHttpUrl()
    private val web = PublicNovelWeb(id, label, home, setOf(home.host), policy = policy)
    private val bookPath = Regex("^/book/([1-9][0-9]{0,8})\\.html$")

    override suspend fun search(query: String, page: Int): NovelPage {
        if (query.isBlank() || page != 0) return NovelPage()
        val url = home.resolve("/search/")!!.newBuilder().addQueryParameter("kw", query.trim()).build()
        return list(web.document(url, "搜索"), url, "a.search-book[href]", allowEmpty = true)
    }

    override suspend fun feed(kind: NovelFeed, page: Int): NovelPage {
        require(page in 0..999)
        if (kind != NovelFeed.LATEST && page != 0) return NovelPage()
        val url = when (kind) {
            NovelFeed.DISCOVER -> home.resolve("/home.aspx")!!
            NovelFeed.POPULAR -> home.resolve("/list/top")!!
            NovelFeed.LATEST -> home.resolve("/cat/-1.html")!!.newBuilder()
                .addQueryParameter("sort", "updates").addQueryParameter("page", (page + 1).toString()).build()
        }
        val doc = web.document(url, "浏览")
        val result = list(doc, url, "a[href*=/book/]", allowEmpty = kind == NovelFeed.LATEST)
        val next = kind == NovelFeed.LATEST && result.books.isNotEmpty() && doc.select("a[href]").any { anchor ->
            url.resolve(anchor.attr("href"))?.let { link ->
                link.host == home.host && link.encodedPath in setOf("/cat/-1.html", "/list/cat") &&
                    link.queryParameter("sort") == "updates" && link.queryParameter("page")?.toIntOrNull() == page + 2
            } == true
        }
        return result.copy(hasMore = next, confirmedNextPage = (page + 1).takeIf { next && it <= 999 })
    }

    private fun list(doc: Document, origin: HttpUrl, selector: String, allowEmpty: Boolean = false): NovelPage {
        val values = doc.select(selector).mapNotNull { anchor ->
            val url = origin.resolve(anchor.attr("href"))?.takeIf { it.host == home.host } ?: return@mapNotNull null
            val bookId = bookPath.matchEntire(url.encodedPath)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = novelLinkTitle(anchor)
            val author = anchor.selectFirst(".book-author, .book-extra, .desc p")?.text().orEmpty()
                .removeSuffix("/ 著").trim()
            NovelBook(id, bookId, title, author = author, cover = novelCover(anchor.selectFirst("img"), origin),
                url = bookUrl(bookId).toString())
        }
        return checkPublicNovelList(values, doc, allowEmpty, label)
    }

    private fun bookUrl(bookId: String): HttpUrl {
        require(isPublicNovelId(bookId))
        return home.resolve("/book/$bookId.html")!!
    }

    override suspend fun detail(bookId: String): NovelDetail {
        val url = bookUrl(bookId)
        val doc = web.document(url, "详情")
        val title = doc.selectFirst("h1.book-title")?.text().orEmpty().ifBlank { doc.novelMeta("og:title") }.trim()
        check(title.isNotEmpty()) { "$label 没有返回作品名称。" }
        val seenChapters = mutableSetOf<String>()
        val groups = doc.select(".catalog-list .volume-wrp, .section-list .section[data-index-name]").mapNotNull { node ->
            val chapters = linovelChapters(node, bookId, url).filter { seenChapters.add(it.id) }
            if (chapters.isEmpty()) return@mapNotNull null
            val heading = node.selectFirst(".volume .title, .volume-title")?.text().orEmpty()
            NovelVolume(node.attr("data-index-name").ifBlank { chapters.first().id }, heading.ifBlank { "目录" }, chapters)
        }
        val volumes = if (groups.isNotEmpty()) groups else
            listOf(NovelVolume("toc", "目录", linovelChapters(doc, bookId, url))).filter { it.chapters.isNotEmpty() }
        check(volumes.isNotEmpty()) { "$label 没有返回可识别的卷章目录。" }
        val book = NovelBook(id, bookId, title,
            author = doc.selectFirst(".book-author")?.text().orEmpty().removeSuffix("/ 著").trim(),
            cover = novelMediaUrl(doc.novelMeta("og:image"), url.toString())
                ?: novelCover(doc.selectFirst(".book-cover img"), url),
            summary = doc.selectFirst(".book-intro")?.text().orEmpty().ifBlank { doc.novelMeta("og:description") },
            url = url.toString(), latest = volumes.last().chapters.last().title,
            updated = doc.selectFirst(".book-last-update")?.text().orEmpty())
        return NovelDetail(book, volumes)
    }

    private fun linovelChapters(node: Element, bookId: String, base: HttpUrl): List<NovelChapter> =
        node.select(".chapter-list a[href]").mapNotNull { anchor ->
            val url = base.resolve(anchor.attr("href"))?.takeIf { it.isHttps && it.host == home.host }
                ?: return@mapNotNull null
            val chapterId = chapterId(bookId, url.encodedPath) ?: return@mapNotNull null
            val title = anchor.ownText().ifBlank(anchor::text).trim()
            if (title.isBlank()) return@mapNotNull null
            NovelChapter(chapterId, title, url.encodedPath, anchor.isNovelLocked())
        }.directoryChapters()

    private fun chapterId(bookId: String, path: String): String? =
        Regex("^/book/$bookId/([1-9][0-9]{0,9})\\.html$").matchEntire(path)?.groupValues?.get(1)

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument {
        val book = bookUrl(bookId)
        if (chapter.locked) throw NovelAccessException("$label 的本章访问受限。")
        require(chapterId(bookId, chapter.locator) == chapter.id) { "轻之文库章节标识不匹配。" }
        val url = home.resolve(chapter.locator)!!
        val doc = web.document(url, "章节正文", book.toString())
        val root = doc.selectFirst("#readerArticle .article-text, .article-text")
            ?: doc.selectFirst("#readerArticle, .article-content") ?: error("$label 没有返回正文。")
        restorePublicNovelImages(root, ".l-image a[href]", url)
        return readPublicNovelDocument(root, url, label)
    }
}

internal class SfNovelSource(policy: ExperiencePolicyStore? = null) : NovelSource {
    override val id = "sfacg"
    override val label = "SF 轻小说"
    override val feeds = NovelFeed.entries.toSet()

    private val home = "https://m.sfacg.com/".toHttpUrl()
    private val publicHome = "https://book.sfacg.com/".toHttpUrl()
    private val searchHome = "https://s.sfacg.com/".toHttpUrl()
    private val web = PublicNovelWeb(id, label, home, setOf(home.host, publicHome.host, searchHome.host), policy = policy)
    private val mobileBookPath = Regex("^/b/([1-9][0-9]{0,8})/?$")
    private val desktopBookPath = Regex("^/novel/([1-9][0-9]{0,8})/?$", RegexOption.IGNORE_CASE)
    private val chapterPath = Regex("^/c/([1-9][0-9]{0,9})/?$")

    override suspend fun search(query: String, page: Int): NovelPage {
        if (query.isBlank() || page != 0) return NovelPage()
        val url = searchHome.newBuilder().addQueryParameter("Key", query.trim()).addQueryParameter("S", "1").build()
        return list(web.document(url, "搜索"), url, allowEmpty = true)
    }

    override suspend fun feed(kind: NovelFeed, page: Int): NovelPage {
        require(page in 0..999)
        if (kind == NovelFeed.LATEST && page > 0) return latestPage(page)
        if (page > 0) return NovelPage()
        val url = when (kind) {
            NovelFeed.DISCOVER -> publicHome
            NovelFeed.LATEST -> home.resolve("/lateList/")!!
            NovelFeed.POPULAR -> home.resolve("/rank/original.html")!!
        }
        val result = list(web.document(url, "浏览"), url)
        return result.copy(hasMore = kind == NovelFeed.LATEST && result.books.isNotEmpty())
    }

    private suspend fun latestPage(page: Int): NovelPage {
        val url = home.resolve("/API/HTML5.ashx")!!.newBuilder().addQueryParameter("op", "latest")
            .addQueryParameter("index", page.toString()).addQueryParameter("sign", "false").build()
        val rows = JSONArray(web.text(url, "最新更新", accept = "application/json, text/plain, */*"))
        val books = (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val bookId = row.optString("NovelID").takeIf(::isPublicNovelId) ?: return@mapNotNull null
            val title = sfValue(row.optString("NovelName"))
            if (title.isBlank()) return@mapNotNull null
            val image = row.optString("NovelCover").takeIf { it.isNotBlank() && '/' !in it && '\\' !in it }
            NovelBook(id, bookId, title, author = sfValue(row.optString("AuthorName")),
                cover = image?.let { filename ->
                    "https://rs.sfacg.com/web/novel/images/NovelCover/Big/".toHttpUrl()
                        .newBuilder().addPathSegment(filename).build().toString()
                }.orEmpty(), url = bookUrl(bookId).toString())
        }
        check(books.isNotEmpty() || rows.length() == 0) { "$label 没有返回可识别的新书条目。" }
        return NovelPage(books.distinctBy { it.id }, books.isNotEmpty())
    }

    private fun sfValue(value: String): String = runCatching { value.decodeURLQueryComponent() }
        .getOrDefault(value).trim()

    private fun list(doc: Document, base: HttpUrl, allowEmpty: Boolean = false): NovelPage {
        val books = doc.select("a[href]").mapNotNull { anchor ->
            val link = base.resolve(anchor.attr("href")) ?: return@mapNotNull null
            val bookId = when (link.host) {
                home.host -> mobileBookPath
                publicHome.host -> desktopBookPath
                else -> return@mapNotNull null
            }.matchEntire(link.encodedPath)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = novelLinkTitle(anchor)
            NovelBook(id, bookId, title,
                cover = novelCover(anchor.selectFirst("img"), base), url = bookUrl(bookId).toString())
        }
        return checkPublicNovelList(books, doc, allowEmpty, label)
    }

    private fun bookUrl(bookId: String): HttpUrl {
        require(isPublicNovelId(bookId))
        return home.resolve("/b/$bookId/")!!
    }

    override suspend fun detail(bookId: String): NovelDetail {
        val url = bookUrl(bookId)
        val doc = web.document(url, "详情")
        val title = doc.selectFirst(".book_newtitle")?.text().orEmpty()
            .ifBlank { doc.novelMeta("og:novel:book_name") }
            .ifBlank { doc.selectFirst("h1")?.text().orEmpty() }.trim()
        check(title.isNotBlank()) { "$label 没有返回作品名称。" }
        val tocUrl = home.resolve("/i/$bookId/")!!
        val toc = web.document(tocUrl, "卷章目录", url.toString())
        val groups = mutableListOf<NovelVolume>()
        for (heading in toc.select("div.mulu")) {
            val sibling = heading.nextElementSibling() ?: continue
            val chapters = sfChapters(sibling, tocUrl)
            if (chapters.isNotEmpty()) groups += NovelVolume(chapters.first().id, heading.text().ifBlank { "目录" }, chapters)
        }
        val allChapters = sfChapters(toc, tocUrl)
        val grouped = groups.flatMap { it.chapters }.mapTo(mutableSetOf()) { it.id }
        val remainder = allChapters.filterNot { it.id in grouped }
        if (remainder.isNotEmpty()) groups += NovelVolume("toc", "目录", remainder)
        check(groups.isNotEmpty()) { "$label 没有返回可识别的卷章目录。" }
        return NovelDetail(
            NovelBook(id, bookId, title, author = doc.novelMeta("og:novel:author")
                .ifBlank { doc.selectFirst(".book_info3")?.ownText().orEmpty().substringBefore('/').trim() },
                cover = novelMediaUrl(doc.novelMeta("og:image"), url.toString())
                    ?: novelCover(doc.selectFirst(".book_info img"), url),
                summary = doc.selectFirst(".book_Profile, .book_profile")?.text().orEmpty().ifBlank { doc.novelMeta("og:description") },
                url = url.toString(), latest = allChapters.lastOrNull()?.title.orEmpty(),
                updated = doc.novelMeta("og:novel:update_time")),
            groups,
        )
    }

    private fun sfChapters(node: Element, origin: HttpUrl): List<NovelChapter> =
        node.select(".mulu_list a[href]").mapNotNull { anchor ->
            val url = origin.resolve(anchor.attr("href"))?.takeIf { it.isHttps && it.host == home.host }
                ?: return@mapNotNull null
            val chapterId = chapterPath.matchEntire(url.encodedPath)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = anchor.text().trim()
            if (title.isBlank()) return@mapNotNull null
            NovelChapter(chapterId, title, "$chapterId", anchor.isNovelLocked())
        }.directoryChapters()

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument {
        val book = bookUrl(bookId)
        if (chapter.locked) throw NovelAccessException("$label 的本章访问受限，请在原站订阅后阅读。")
        val chapterId = chapter.locator
        require(chapterId == chapter.id && chapterId.matches(Regex("[1-9][0-9]{0,9}"))) { "SF 轻小说章节标识不匹配。" }
        val url = home.resolve("/c/$chapterId/")!!
        val doc = web.document(url, "章节正文", book.toString())
        if (doc.selectFirst(".yuedu")?.text()?.contains("本章为VIP章节") == true) {
            throw NovelAccessException("$label 的本章访问受限，请在原站订阅后阅读。")
        }
        val root = doc.selectFirst(".yuedu.Content_Frame > div") ?: doc.selectFirst(".yuedu")
            ?: error("$label 没有返回正文。")
        return readPublicNovelDocument(root, url, label)
    }
}

internal class PublicNovelWeb(
    sourceId: String,
    private val label: String,
    private val origin: HttpUrl,
    private val allowedHosts: Set<String>,
    private val decode: ((ByteArray) -> String)? = null,
    private val authFor: ((HttpUrl, WenkuOwner?) -> NovelWebsiteRequestAuth?)? = null,
    policy: ExperiencePolicyStore? = null,
) {
    private val http = NovelHttp(novelRouteId(sourceId), policy)

    suspend fun text(
        url: HttpUrl,
        operation: String,
        referer: String = origin.toString(),
        accept: String = "text/html,application/xhtml+xml",
    ): String = fetch(url, operation, referer, authFor?.invoke(url, null), accept)

    private suspend fun fetch(
        url: HttpUrl, operation: String, referer: String, auth: NovelWebsiteRequestAuth?,
        accept: String = "text/html,application/xhtml+xml",
    ): String {
        require(url.isHttps && url.host in allowedHosts && url.port == 443 &&
            url.username.isEmpty() && url.password.isEmpty())
        auth?.requireCurrent()
        val request = Request.Builder().url(url)
            .header("Accept", accept)
            .header("User-Agent", "Mozilla/5.0")
            .header("Referer", referer)
            .apply { if (auth != null) header("Cookie", auth.cookie) }
            .build()
        return try {
            val response = http.request(request, "$label $operation", url.toString(), pinnedRoute = auth?.route, decodeText = decode)
            auth?.requireCurrent()
            response.text
        } catch (error: SourceException) {
            auth?.requireCurrent()
            if (error.httpStatus == 401) {
                auth?.rejected?.invoke()
                throw NovelAccessException("$label 要求在原站登录。", signInRequired = true)
            }
            // Retain 403 and Retry-After as response data. Only 401 rejects a login.
            throw error
        }
    }

    private fun NovelWebsiteRequestAuth.requireCurrent() {
        if (!current()) throw NovelAccessException("$label 账号或线路已变化，请重新读取。")
    }

    suspend fun document(
        url: HttpUrl, operation: String, referer: String = origin.toString(),
        owner: WenkuOwner? = null,
    ): Document {
        val auth = authFor?.invoke(url, owner)
        val source = fetch(url, operation, referer, auth)
        return withContext(Dispatchers.Default) {
            val doc = Ksoup.parse(source, url.toString())
            auth?.requireCurrent()
            if (doc.novelChallenge()) throw NovelAccessException("$label 要求在原站完成访问验证。", providerDenied = true)
            val loginPage = if (authFor == null) doc.novelLoginPage() else doc.wenkuLoginPage()
            if (loginPage) {
                auth?.rejected?.invoke()
                throw NovelAccessException("$label 要求在原站登录。", signInRequired = true)
            }
            doc
        }
    }
}

private val publicBookId = Regex("[1-9][0-9]{0,8}")
private val novelNoResults = Regex("暂无(?:相关|搜索)?(?:作品|结果|小说)|没有找到|沒有找到|未搜索到|无搜索结果|無搜索結果")
private val novelLockText = Regex("本章为\\s*VIP\\s*章节|本章為\\s*VIP\\s*章節|请登录后阅读|請登入後閱讀|订阅后可立即阅读|訂閱後可立即閱讀")

internal fun isPublicNovelId(value: String): Boolean = value.matches(publicBookId)
internal fun Document.hasNovelNoResults(): Boolean = novelNoResults.containsMatchIn(text())
private fun Document.novelMeta(key: String): String = selectFirst("meta[property='$key']")?.attr("content").orEmpty().trim()

internal fun Element.isNovelLocked(): Boolean =
    hasClass("vip") || hasClass("locked") || hasClass("icon-lock") || hasClass("icon-lock2") ||
        selectFirst(".vip, .locked, .icon-lock, .icon-lock2, [title=付费章节]") != null

private fun novelLinkTitle(anchor: Element): String =
    anchor.selectFirst(".book-title, .book-name, #listtitle, h2, h3, h4")?.text().orEmpty()
        .ifBlank { anchor.attr("title") }.ifBlank(anchor::ownText).ifBlank {
            anchor.selectFirst("img[alt]")?.attr("alt").orEmpty()
        }.ifBlank(anchor::text).trim()

internal fun novelCover(image: Element?, origin: HttpUrl): String {
    if (image == null) return ""
    val lazy = sequenceOf("data-original", "data-src", "data-lazy-src", "data-lazy", "data-url")
        .map(image::attr)
    val responsive = sequenceOf("data-srcset", "srcset").flatMap { name ->
        image.attr(name).splitToSequence(',').map { it.trim().substringBefore(' ') }
    }
    return (lazy + responsive + sequenceOf(image.attr("src"))).firstNotNullOfOrNull { raw ->
        val path = raw.trim()
        if (path.isEmpty() || path == "#" || path.startsWith("data:", ignoreCase = true)) return@firstNotNullOfOrNull null
        // Some legacy cards still emit an HTTP image URL. Try its public HTTPS counterpart only.
        val secure = if (path.startsWith("http://", ignoreCase = true)) "https://" + path.drop(7) else path
        novelMediaUrl(secure, origin.toString())
    }.orEmpty()
}

/** A source may link a book once as bare artwork and again by name. Never join different editions by title. */
internal fun List<NovelBook>.mergeNovelArtwork(): List<NovelBook> {
    val artwork = mutableMapOf<NovelBookKey, String>()
    val named = linkedMapOf<NovelBookKey, NovelBook>()
    for (book in this) {
        if (book.cover.isNotBlank()) artwork.getOrPut(book.key) { book.cover }
        if (book.title.isNotBlank()) named.getOrPut(book.key) { book }
    }
    return named.values.map { book ->
        val cover = artwork[book.key]
        if (book.cover.isNotBlank() || cover == null) book else book.copy(cover = cover)
    }
}

private fun checkPublicNovelList(books: List<NovelBook>, doc: Document, allowEmpty: Boolean, label: String): NovelPage {
    val merged = books.mergeNovelArtwork()
    check(merged.isNotEmpty() || allowEmpty && doc.hasNovelNoResults()) { "$label 没有返回可识别的小说列表。" }
    return NovelPage(merged)
}

internal fun restorePublicNovelImages(root: Element, selector: String, url: HttpUrl) {
    for (link in root.select(selector)) {
        val image = novelMediaUrl(link.attr("href"), url.toString()) ?: continue
        val element = link.selectFirst("img") ?: link.appendElement("img")
        element.attr("data-src", image)
    }
}

internal fun readPublicNovelDocument(root: Element, url: HttpUrl, label: String): NovelDocument {
    if (novelLockText.containsMatchIn(root.text())) throw NovelAccessException("$label 的本章访问受限。")
    root.select("script, style, noscript, #ad, ins, iframe").remove()
    val blocks = novelHtmlBlocks(root, url.toString())
    check(blocks.isNotEmpty()) { "$label 没有返回可阅读的图文正文。" }
    return NovelDocument(blocks)
}
