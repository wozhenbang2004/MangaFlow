package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

// Current mirrors are published by 2DFan at https://github.com/2dfan/domains.
private val galFanSite = animePublicUrl("https://fan2d.top/")
private val galFanPublicHosts = setOf(galFanSite.host, "2dfan.com", "2dfdf.de", "2dfmax.top", "acgfan.top")
private val fanSubjectPath = Regex("/subjects/([1-9][0-9]{0,17})/?")
private val fanCatalog = GalMetadataCatalogNetwork("galgame-2dfan", "2DFan", minGapMillis = 1_000L)
private var fanRetryAt = 0L // Owned by fanCatalog's request mutex.

internal fun gal2DFanWorkPage(raw: String): String? {
    val url = raw.takeIf { it.length in 1..2048 }?.toHttpUrlOrNull()?.takeIf(::isGalFanUrl) ?: return null
    val id = fanSubjectId(url) ?: return null
    return "https://${url.host}/subjects/$id"
}

internal fun isGalFanUrl(url: HttpUrl): Boolean = url.isHttps && url.port == 443 && url.host in galFanPublicHosts &&
    url.username.isEmpty() && url.password.isEmpty()

private fun fanSubjectId(url: HttpUrl): String? = fanSubjectPath.matchEntire(url.encodedPath)?.groupValues?.get(1)

// The public subject search is also used by GalGear. Search headings own the work identity;
// sidebar links and patch cards on the same page do not.
internal suspend fun browseGal2DFan(context: PlatformContext, query: String): List<GalOnlineGame> {
    val keyword = query.trim().take(160)
    if (keyword.isEmpty()) return emptyList()
    val exactPage = gal2DFanWorkPage(keyword)
    if (exactPage != null) {
        val url = animePublicUrl(exactPage)
        val game = fanGame(requireNotNull(fanSubjectId(url)), url.host, "2DFan")
        return listOf(loadGal2DFanDetail(context, game))
    }
    val search = galFanSite.newBuilder().addPathSegment("search").addQueryParameter("keyword", keyword).build()
    val (finalUrl, body) = readGalFanPage(context, search)
    return withContext(Dispatchers.Default) {
        val document = Ksoup.parse(body)
        check(document.selectFirst("form#challenge-form, script[src*='challenge-platform']") == null) {
            "2DFan 当前需要从原站完成验证。"
        }
        document.select(".subject-card-title a[href]").asSequence().mapNotNull { element ->
            val title = element.text().trim().take(200).takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val link = finalUrl.resolve(element.attr("href"))?.takeIf(::isGalFanUrl) ?: return@mapNotNull null
            val id = fanSubjectId(link) ?: return@mapNotNull null
            fanGame(id, finalUrl.host, title)
        }.distinctBy(GalOnlineGame::key).take(28).toList()
    }
}

internal suspend fun loadGal2DFanDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame {
    require(game.source == GalSource.TWO_D_FAN)
    val page = requireNotNull(gal2DFanWorkPage(game.pageUrl)) { "2DFan 作品地址无效。" }
    val (finalUrl, body) = readGalFanPage(context, animePublicUrl(page))
    return withContext(Dispatchers.Default) {
        val document = Ksoup.parse(body)
        val story = document.selectFirst(".intro-content, .subject-description")
        val metadata = document.selectFirst(".subject-meta-list")
        check(story != null || metadata != null || document.selectFirst(".subject-cover") != null) {
            "2DFan 未返回这个作品的资料。"
        }
        val title = document.selectFirst("h1")?.text()?.trim()?.take(200)?.takeIf(String::isNotEmpty)
            ?: error("2DFan 未返回这个作品的标题。")
        val fields = metadata?.select(".meta-row").orEmpty().mapNotNull { row ->
            val label = row.selectFirst("dt")?.text()?.trim()?.trimEnd(':', '：')?.trim() ?: return@mapNotNull null
            val value = row.selectFirst("dd")?.text()?.trim()?.take(200)?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            label to value
        }.toMap()
        val date = (fields["发售日期"] ?: fields["发行日期"])?.let { value ->
            runCatching { LocalDate.parse(value).toString() }.getOrNull()
        }
        val aliases = (game.aliases + listOfNotNull(game.title, fields["别名"], fields["原名"], fields["中文名"], fields["日文名"]))
            .filter { !it.equals(title, ignoreCase = true) && it.isNotBlank() }.distinctBy(String::lowercase).take(24)
        val tags = document.select(".subject-tags-inline > a.nexus-tag").asSequence().map { it.text().trim().take(80) }
            .filter(String::isNotEmpty).distinct().take(16).toList()
        val credits = listOf("原画", "声优", "配音", "剧本", "脚本", "音乐", "歌手").mapNotNull { role ->
            fields[role]?.let { "$role · $it" }
        }.distinct()
        game.copy(
            title = title,
            pageUrl = requireNotNull(gal2DFanWorkPage(finalUrl.toString())),
            synopsis = story?.text()?.trim()?.take(1_500) ?: game.synopsis,
            aliases = aliases,
            released = date ?: game.released,
            info = game.info.copy(developer = fields["开发商"] ?: fields["品牌"] ?: game.info.developer, tags = tags, credits = credits),
        )
    }
}

private fun fanGame(id: String, host: String, title: String): GalOnlineGame = GalOnlineGame(
    key = "2dfan:$id", source = GalSource.TWO_D_FAN, title = title, pageUrl = "https://$host/subjects/$id",
)

internal suspend fun readGalFanPage(context: PlatformContext, page: HttpUrl): Pair<HttpUrl, String> = fanCatalog.read(context) { route ->
    require(isGalFanUrl(page)) { "2DFan 页面地址无效。" }
    check(monotonicTimeMillis() >= fanRetryAt) { "2DFan 请求过于频繁，请稍后重试。" }
    val client = NetworkClient(route = route, connectTimeoutMillis = 7_000L, callTimeoutMillis = 10_000L)
    try {
        var url = page
        repeat(3) {
            val request = Request.Builder().url(url).header("Accept", "text/html")
                .header("User-Agent", "MangaFlow/1.0 (+https://github.com/wozhenbang2004/MangaFlow)").build()
            val response = client.execute(request, maximumBytes = 2L * 1024L * 1024L)
            when (response.code) {
                in 200..299 -> return@read url to response.text()
                301, 302, 303, 307, 308 -> {
                    val destination = response.header("Location")?.let(url::resolve)?.takeIf(::isGalFanUrl)
                    check(destination != null && destination != url && destination.encodedPath.trimEnd('/') == page.encodedPath.trimEnd('/') &&
                        destination.querySize == page.querySize && destination.queryParameterNames == page.queryParameterNames &&
                        page.queryParameterNames.all { destination.queryParameter(it) == page.queryParameter(it) }) {
                        "2DFan 当前需要从原站访问。"
                    }
                    url = destination
                }
                429 -> {
                    fanRetryAt = monotonicTimeMillis() + (retryAfterMillis(response.header("Retry-After")) ?: 60_000L)
                    error("2DFan 请求过于频繁，请稍后重试。")
                }
                401, 403 -> error("2DFan 当前需要从原站访问。")
                else -> error("2DFan 暂时不可用（HTTP ${response.code}）。")
            }
        }
        error("2DFan 镜像跳转暂不可用。")
    } finally {
        client.close()
    }
}
