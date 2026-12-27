package dev.mangaflow.novel

import com.fleeksoft.ksoup.nodes.Document
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl

/** Wenku8's public web pages. Restricted works retain their original access state. */
internal class WenkuNovelSource(
    private val websiteAccounts: NovelWebsiteAccounts? = null, policy: ExperiencePolicyStore? = null,
) : NovelSource {
    override val id = "wenku8"
    override val label = "轻小说文库"
    override val feeds = NovelFeed.entries.toSet()

    private val home = "https://www.wenku8.net/".toHttpUrl()
    private val web = PublicNovelWeb(id, label, home, setOf(home.host), decode = ::decodeWenkuWebsiteText,
        authFor = { url, owner -> websiteAccounts?.wenkuRequestAuth(url, owner) }, policy = policy)
    private val bookPath = Regex("^/book/([1-9][0-9]{0,8})\\.htm$")

    override suspend fun search(query: String, page: Int): NovelPage {
        val word = query.trim()
        if (word.isEmpty()) return NovelPage()
        require(page in 0..999)
        val key = encodeNovelQuery(word, "GBK")
        val url = "${home}modules/article/search.php?searchtype=articlename&searchkey=$key&page=${page + 1}&charset=gbk".toHttpUrl()
        return parseList(web.document(url, "搜索"), url, allowEmpty = true)
    }

    override suspend fun feed(kind: NovelFeed, page: Int): NovelPage {
        require(page in 0..999)
        val sort = when (kind) {
            NovelFeed.DISCOVER -> "postdate"
            NovelFeed.LATEST -> "lastupdate"
            NovelFeed.POPULAR -> "allvisit"
        }
        val url = home.resolve("modules/article/toplist.php?sort=$sort&page=${page + 1}&charset=gbk")!!
        return parseList(web.document(url, "浏览"), url, allowEmpty = false)
    }

    private fun parseList(doc: Document, origin: HttpUrl, allowEmpty: Boolean): NovelPage {
        val books = doc.select("table.grid a[href], .grid a[href]").mapNotNull { link ->
            val url = origin.resolve(link.attr("href")) ?: return@mapNotNull null
            val bookId = if (url.host == home.host) {
                bookPath.matchEntire(url.encodedPath)?.groupValues?.get(1)
                    ?: url.takeIf { it.encodedPath == "/modules/article/articleinfo.php" }
                        ?.queryParameter("id")?.takeIf(::isPublicNovelId)
            } else null
            if (bookId == null) return@mapNotNull null
            val title = link.attr("title").ifBlank { link.text() }.trim()
            NovelBook(id, bookId, title, cover = novelCover(link.selectFirst("img"), origin), url = bookUrl(bookId).toString())
        }.mergeNovelArtwork()
        if (books.isEmpty() && !(allowEmpty && doc.hasNovelNoResults())) {
            val book = bookFromSearchLanding(doc)
            if (book != null) return NovelPage(listOf(book))
            error("$label 没有返回可识别的小说列表。")
        }
        val pages = doc.selectFirst("#pagestats")?.text()?.split('/')
        val current = pages?.getOrNull(0)?.trim()?.toIntOrNull()
        val last = pages?.getOrNull(1)?.trim()?.toIntOrNull()
        val hasMore = current != null && last != null && current < last
        return NovelPage(books, hasMore)
    }

    private fun bookFromSearchLanding(doc: Document): NovelBook? {
        val origin = doc.selectFirst("link[rel=canonical]")?.attr("href")?.let(home::resolve) ?: return null
        val bookId = bookPath.matchEntire(origin.encodedPath)?.groupValues?.get(1) ?: return null
        if (origin.host != home.host) return null
        val title = doc.selectFirst("#content table span b")?.text().orEmpty().trim()
        if (title.isEmpty()) return null
        return NovelBook(id, bookId, title, url = bookUrl(bookId).toString())
    }

    private fun bookUrl(bookId: String): HttpUrl {
        require(isPublicNovelId(bookId))
        return home.resolve("/modules/article/articleinfo.php?id=$bookId&charset=gbk")!!
    }

    private fun catalogPath(bookId: String) = "/novel/${bookId.toLong() / 1_000}/$bookId/index.htm"
    private fun chapterPath(bookId: String) = Regex("^/novel/[0-9]+/$bookId/([1-9][0-9]{0,9})\\.htm$")

    override suspend fun detail(bookId: String): NovelDetail {
        val url = bookUrl(bookId)
        val owner = websiteAccounts?.owner()
        val doc = web.document(url, "详情", owner = owner)
        val metadata = doc.selectFirst("#content") ?: error("$label 没有返回可识别的作品详情。")
        val title = metadata.selectFirst("table span b, h1")?.text().orEmpty().trim()
        check(title.isNotEmpty()) { "$label 没有返回作品名称。" }
        val cover = novelCover(metadata.selectFirst("img[src*=/image/]"), url)
        val summary = metadata.selectFirst(".book_description, .intro, [itemprop=description]")?.text().orEmpty()
            .ifBlank { metadata.select("span").firstNotNullOfOrNull { span ->
                span.text().takeIf { it.startsWith("内容简介") || it.startsWith("內容簡介") }
                    ?.substringAfter('：', "")?.trim()?.takeIf(String::isNotBlank)
            }.orEmpty() }
        val catalog = metadata.select("a[href]").firstNotNullOfOrNull { anchor ->
            url.resolve(anchor.attr("href"))?.takeIf {
                it.isHttps && it.host == home.host && it.encodedPath == catalogPath(bookId)
            }
        } ?: home.resolve(catalogPath(bookId))!!
        val volumes = parseCatalog(bookId, catalog, owner)
        return NovelDetail(
            NovelBook(id, bookId, title, author = metadata.metadataValue("小说作者", "小說作者"),
                cover = cover, summary = summary, url = url.toString(),
                latest = volumes.lastOrNull()?.chapters?.lastOrNull()?.title.orEmpty(),
                updated = metadata.metadataValue("最后更新", "最後更新")),
            volumes,
        )
    }

    private suspend fun parseCatalog(bookId: String, url: HttpUrl, owner: WenkuOwner?): List<NovelVolume> {
        // Revalidate both the destination and the original login before the second request.
        val doc = web.document(url, "卷章目录", owner = owner)
        val table = doc.selectFirst("table.css") ?: error("$label 没有返回可识别的卷章目录。")
        val volumes = mutableListOf<NovelVolume>()
        var title = "目录"
        var volumeId = "toc:0"
        var chapters = mutableListOf<NovelChapter>()
        fun finishVolume() {
            if (chapters.isNotEmpty()) volumes += NovelVolume(volumeId, title, chapters.directoryChapters())
        }
        for (row in table.select("tr")) {
            val heading = row.selectFirst("td.vcss")
            if (heading != null) {
                finishVolume()
                title = heading.text().trim().ifBlank { "第 ${volumes.size + 1} 卷" }
                volumeId = heading.attr("vid").takeIf { it.isNotBlank() } ?: "toc:${volumes.size}"
                chapters = mutableListOf()
            }
            row.select("td.ccss a[href]").mapNotNullTo(chapters) { anchor ->
                val chapterUrl = url.resolve(anchor.attr("href")) ?: return@mapNotNullTo null
                if (!chapterUrl.isHttps || chapterUrl.host != home.host) return@mapNotNullTo null
                val chapterId = chapterPath(bookId).matchEntire(chapterUrl.encodedPath)?.groupValues?.get(1)
                    ?: return@mapNotNullTo null
                val chapterTitle = anchor.text().trim()
                if (chapterTitle.isBlank()) return@mapNotNullTo null
                NovelChapter(chapterId, chapterTitle, chapterUrl.encodedPath, locked = anchor.isNovelLocked())
            }
        }
        finishVolume()
        check(volumes.isNotEmpty()) { "$label 没有返回可识别的章节。" }
        return volumes
    }

    override suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument {
        require(isPublicNovelId(bookId))
        if (chapter.locked) throw NovelAccessException("$label 的本章访问受限。")
        require(chapterPath(bookId).matchEntire(chapter.locator)?.groupValues?.get(1) == chapter.id) { "轻小说文库章节标识不匹配。" }
        val url = home.resolve(chapter.locator)!!
        val doc = web.document(url, "章节正文", bookUrl(bookId).toString())
        val root = doc.selectFirst("#content") ?: error("$label 没有返回正文。")
        root.select("#contentdp").remove()
        restorePublicNovelImages(root, ".divimage a[href]", url)
        return readPublicNovelDocument(root, url, label)
    }
}

private fun com.fleeksoft.ksoup.nodes.Element.metadataValue(vararg names: String): String =
    select("td").firstNotNullOfOrNull { cell ->
        val text = cell.ownText().trim()
        val name = names.firstOrNull { text.startsWith(it) } ?: return@firstNotNullOfOrNull null
        text.removePrefix(name).trimStart('：', ':', ' ').trim().takeIf(String::isNotBlank)
    }.orEmpty()
