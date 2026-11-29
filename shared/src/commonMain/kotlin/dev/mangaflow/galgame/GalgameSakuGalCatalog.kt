package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

private const val SAKUGAL_SOURCE = "galgame-sakugal"
private val sakuGalSite = animePublicUrl("https://game.sakugal.one/")
private val sakuGalAllAges = animePublicUrl("https://game.sakugal.one/tag/%E5%85%A8%E5%B9%B4%E9%BE%84/")
private val sakuGalFile = Regex("([1-9][0-9]{0,10})\\.html")
private val sakuGalPlatform = Regex("^〖([^〗]{1,40})〗")
private val sakuGalVndbId = Regex("v[1-9][0-9]{0,12}")
private val sakuGalExternalRef = Regex("""https://(?:vndb\.org/v[1-9][0-9]{0,12}|bgm\.tv/subject/[1-9][0-9]{0,9})(?![0-9A-Za-z_./-])""")

private data class SakuGalPage(val id: String, val title: String, val url: String)

// Same public search request as github.com/Moe-Sakura/SearchGal/blob/43ba596cd02f8c27037ca12e6bf8101d8611382d/src/platforms/gal/SakuGal.ts.
internal suspend fun browseGalSakuGal(context: PlatformContext, query: String): List<GalOnlineGame> {
    val keyword = query.trim().take(100)
    val url = if (keyword.isEmpty()) sakuGalAllAges else sakuGalSite.newBuilder()
        .addQueryParameter("s", keyword).build()
    val stage = if (keyword.isEmpty()) AnimeSourceStage.CATALOG else AnimeSourceStage.SEARCH
    return withGalCatalogHttp(context, SAKUGAL_SOURCE) { http ->
        val response = http.request(url, stage, sameOriginRedirects = true)
        val pages = withContext(Dispatchers.Default) {
            val index = Ksoup.parse(response.text)
            val candidates = index.select("a.card-title.font-semibold[href]").mapNotNull { link ->
                val page = response.url.resolve(link.attr("href"))?.toString() ?: return@mapNotNull null
                val id = galSakuGalPageId(page) ?: return@mapNotNull null
                val title = link.text().trim().takeIf { it.length in 1..260 } ?: return@mapNotNull null
                SakuGalPage(id, title, page)
            }.distinctBy(SakuGalPage::id).take(8)
            check(candidates.isNotEmpty() || keyword.isNotEmpty() && index.select("h1,h2").any {
                val title = it.text()
                title.contains("找到 0") || title.contains("未找到") || title.contains("没有找到")
            }) { "樱之歌暂时没有返回可读取的目录。" }
            candidates
        }
        // The site can give an article both the all-ages and adult tag. Check the
        // article's own tags before returning art or binding external catalog IDs.
        pages.chunked(4).flatMap { batch ->
            coroutineScope { batch.map { page -> async { readSakuGalPage(http, page) } }.awaitAll().filterNotNull() }
        }
    }
}

internal fun galSakuGalPageId(url: String): String? {
    val page = url.toHttpUrlOrNull() ?: return null
    if (!page.isHttps || page.port != 443 || page.host != sakuGalSite.host || page.username.isNotEmpty() ||
        page.password.isNotEmpty() || page.query != null || page.fragment != null) return null
    val segments = page.pathSegments
    if (segments.size != 2 || segments.first() != "game") return null
    return sakuGalFile.matchEntire(segments[1])?.groupValues?.get(1)
}

private suspend fun readSakuGalPage(http: AnimeHttp, page: SakuGalPage): GalOnlineGame? {
    val response = http.request(animePublicUrl(page.url), AnimeSourceStage.METADATA,
        allowNotFound = true, sameOriginRedirects = true)
    if (response.code == 404 || galSakuGalPageId(response.url.toString()) != page.id) return null
    return withContext(Dispatchers.Default) {
        val document = Ksoup.parse(response.text)
        val titleHeading = document.select("h1").firstOrNull { it.text().trim() == page.title }
            ?: return@withContext null
        if (!isSakuGalAllAges(titleHeading)) return@withContext null
        val platform = sakuGalPlatform.find(page.title)?.groupValues?.get(1)
        val fullTitle = page.title.replaceFirst(sakuGalPlatform, "").trim()
        val names = if ("//" in fullTitle) listOf(fullTitle) else fullTitle.split('/', limit = 2).map(String::trim)
        val title = names.first().take(200).takeIf(String::isNotEmpty) ?: return@withContext null
        val external = document.select("h2,h3").firstOrNull { it.text().trim().trimEnd(':', '：') == "外部资料" }
            ?.nextElementSiblings()?.firstOrNull()?.takeIf { it.tagName() == "ul" }
        val refs = external?.select("a[href]").orEmpty().map { it.attr("href") } +
            sakuGalExternalRef.findAll(external?.text().orEmpty().take(2000)).map { it.value }.toList()
        val vndb = refs.mapNotNull { link ->
            val url = link.toHttpUrlOrNull()?.takeIf { it.isHttps && it.port == 443 && it.host == "vndb.org" }
            url?.pathSegments?.singleOrNull()?.takeIf(sakuGalVndbId::matches)
        }.distinct().singleOrNull()
        val bangumi = refs.mapNotNull { link ->
            val url = link.toHttpUrlOrNull()?.takeIf { it.isHttps && it.port == 443 && it.host == "bgm.tv" }
            val path = url?.pathSegments ?: return@mapNotNull null
            path.getOrNull(1)?.toIntOrNull()?.takeIf { path.size == 2 && path.first() == "subject" && it > 0 }
        }.distinct().singleOrNull()
        val cover = document.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.length in 1..2048 }
            ?.toHttpUrlOrNull()?.takeIf { it.isHttps && it.port == 443 && it.host == "img.sakugal.one" &&
                it.username.isEmpty() && it.password.isEmpty() }?.toString()
        GalOnlineGame(
            key = "sakugal:${page.id}",
            source = GalSource.SAKUGAL,
            title = title,
            pageUrl = page.url,
            cover = cover,
            platformNote = listOfNotNull(platform, "樱之歌 · 在原站领取").joinToString(" · "),
            aliases = names.drop(1).filter(String::isNotEmpty).map { it.take(200) },
            vndbId = vndb,
            bangumiId = bangumi,
        )
    }
}

private fun isSakuGalAllAges(heading: Element): Boolean {
    return generateSequence(heading.parent()) { it.parent() }.take(3)
        .takeWhile { it.tagName() !in setOf("html", "body") }
        .map { container ->
            container.select("a[href]").mapNotNull { link ->
                sakuGalSite.resolve(link.attr("href"))?.takeIf { url -> url.host == sakuGalSite.host }
                    ?.encodedPath?.trimEnd('/')
            }
        }.firstOrNull { paths -> paths.any { it.startsWith("/tag/") } }
        ?.let { paths ->
            paths.any { it == "/tag/全年龄" || it.equals(sakuGalAllAges.encodedPath.trimEnd('/'), ignoreCase = true) } &&
                paths.none { it.equals("/tag/R18", ignoreCase = true) }
        } == true
}
