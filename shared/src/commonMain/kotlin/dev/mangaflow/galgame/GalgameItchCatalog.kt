package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.parser.Parser
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.SourceHttp
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.Request
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val ITCH_ROUTE = "galgame-itch"
private const val ITCH_BROWSE = "https://itch.io/games/free/genre-visual-novel/html5/input-phone/platform-web"
private const val ITCH_CACHE_MILLIS = 180_000L
private const val ITCH_FEED_LIMIT = 1_250_000L

private data class ItchFeedCache(
    val route: DownloadRouteSnapshot,
    val fetchedAtMillis: Long,
    val items: List<GalOnlineGame>,
)

private val itchHttp = SourceHttp(sourceId = ITCH_ROUTE)
private val itchFeedMutex = Mutex()
private var itchFeedCache: ItchFeedCache? = null

/**
 * itch.io publishes RSS by appending .xml to a browse URL. This feed is limited to
 * free browser visual novels with phone input. Search filters the fetched catalogue.
 * https://itch.io/docs/api/overview
 */
internal suspend fun browseGalItch(context: PlatformContext, query: String, refresh: Boolean = false): List<GalOnlineGame> {
    val keyword = query.trim()
    require(keyword.length <= 200) { "请输入不超过 200 字的游戏标题。" }
    val routes = DownloadRoutingStore.get(context)
    val entries = itchFeedMutex.withLock {
        val route = routes.sourceSnapshot(ITCH_ROUTE)
        val cached = itchFeedCache
        if (!refresh && cached != null && cached.route == route &&
            wallTimeMillis() - cached.fetchedAtMillis in 0L until ITCH_CACHE_MILLIS
        ) {
            cached.items
        } else {
            val request = Request.Builder()
                .url("${ITCH_BROWSE}.xml")
                .header("Accept", "application/rss+xml, application/xml, text/xml")
                .build()
            val items = withTimeoutOrNull(12_000L) {
                val response = itchHttp.request(request, "itch.io 网页游戏目录", ITCH_BROWSE,
                    pinnedRoute = route, maximumBytes = ITCH_FEED_LIMIT)
                withContext(Dispatchers.Default) { readItchFeed(response.text) }
            } ?: throw SourceException("itch.io 网页游戏目录加载超时，请稍后重试。", ITCH_BROWSE)
            check(routes.sourceSnapshot(ITCH_ROUTE) == route) { "网络线路已变更，请刷新游戏目录。" }
            itchFeedCache = ItchFeedCache(route, wallTimeMillis(), items)
            items
        }
    }
    if (keyword.isEmpty()) return entries
    val words = keyword.split(Regex("\\s+"))
    return entries.filter { game ->
        words.all { word -> game.title.contains(word, ignoreCase = true) || game.synopsis.contains(word, ignoreCase = true) }
    }
}

private fun readItchFeed(xml: String): List<GalOnlineGame> {
    val document = Ksoup.parse(xml, parser = Parser.xmlParser())
    val channel = document.children().firstOrNull { it.tagName().equals("rss", ignoreCase = true) }
        ?.children()?.firstOrNull { it.tagName().equals("channel", ignoreCase = true) }
        ?: throw SourceException("itch.io 没有返回可识别的游戏目录，请重试或查看原站。", ITCH_BROWSE)
    return channel.children().asSequence()
        .filter { it.tagName().equals("item", ignoreCase = true) }
        .take(60)
        .mapNotNull(::readItchGame)
        .distinctBy(GalOnlineGame::key)
        .toList()
}

private fun readItchGame(item: Element): GalOnlineGame? {
    val page = itchCreatorPage(item.feedText("link"))
        ?: itchCreatorPage(item.feedText("guid")) ?: return null
    val title = item.feedText("plainTitle").ifBlank { item.feedText("title") }.take(240)
    if (title.isBlank()) return null
    val description = Ksoup.parseBodyFragment(item.feedText("description").take(8_192))
    val cover = itchImage(item.feedText("imageurl"))
        ?: itchImage(description.selectFirst("img[src]")?.attr("src").orEmpty())
    return GalOnlineGame(
        key = "itch:$page",
        source = GalSource.ITCH,
        title = title,
        pageUrl = page,
        cover = cover,
        synopsis = description.text().trim().take(650),
        browserPlayable = true,
        platformNote = "网页 · 作者标注手机输入",
    )
}

private fun Element.feedText(tag: String): String =
    children().firstOrNull { it.tagName().equals(tag, ignoreCase = true) }?.text().orEmpty().trim()

private fun itchCreatorPage(raw: String): String? {
    val url = raw.toHttpUrlOrNull() ?: return null
    val creator = url.host.removeSuffix(".itch.io")
    if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty() ||
        creator == url.host || creator.isEmpty() || creator == "www" || '.' in creator ||
        url.encodedPath.length > 200 || !url.encodedPath.matches(Regex("/[a-zA-Z0-9][a-zA-Z0-9_.~-]*/?"))
    ) return null
    return "https://${url.host}${url.encodedPath.trimEnd('/')}"
}

private fun itchImage(raw: String): String? =
    raw.toHttpUrlOrNull()?.takeIf { url ->
        url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
            (url.host == "img.itch.zone" || url.host == "img.itch.io")
    }?.toString()
