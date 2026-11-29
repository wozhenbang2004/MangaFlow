package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val STEAM_CATALOG_ROUTE = "galgame-steam"
private const val STEAM_VISUAL_NOVEL_TAG = "3799"
private const val STEAM_ANIME_TAG = "4085"
private const val STEAM_GAME_CATEGORY = "998"
private const val STEAM_RESULTS_LIMIT = 24
private val steamStore = "https://store.steampowered.com/".toHttpUrl()
private val steamFullScreenshot = Regex(
    """(?:&quot;|")full(?:&quot;|")\s*:\s*(?:&quot;|")(https:[^"&<>\s]{1,768})(?:&quot;|")""",
)

/** Public Steam storefront browse and search. See https://store.steampowered.com/search/?tags=3799. */
internal suspend fun browseGalSteam(context: PlatformContext, query: String): List<GalOnlineGame> {
    val term = query.trim()
    require(term.length <= 160) { "Steam 搜索词不能超过 160 个字符。" }
    val stage = if (term.isEmpty()) AnimeSourceStage.CATALOG else AnimeSourceStage.SEARCH
    val url = steamStore.newBuilder()
        .addPathSegment("search")
        .addPathSegment("")
        .addQueryParameter("l", "schinese")
        .addQueryParameter("category1", STEAM_GAME_CATEGORY)
        .addQueryParameter("tags", if (term.isEmpty()) "$STEAM_VISUAL_NOVEL_TAG,$STEAM_ANIME_TAG" else STEAM_VISUAL_NOVEL_TAG)
        .apply { if (term.isNotEmpty()) addQueryParameter("term", term) }
        .build()
    return readSteamStore(context, url, stage) { html ->
        val rows = Ksoup.parse(html).selectFirst("#search_resultsRows")
            ?: error("Steam 暂未返回可读取的游戏列表。")
        rows.select("a.search_result_row").asSequence()
            .mapNotNull(::steamSearchGame)
            .distinctBy(GalOnlineGame::key)
            .take(STEAM_RESULTS_LIMIT)
            .toList()
    }
}

/** Fetch artwork and publisher description only for the currently selected Steam work. */
internal suspend fun enrichGalSteam(context: PlatformContext, game: GalOnlineGame): GalOnlineGame {
    val appId = game.steamId ?: return game
    require(game.source == GalSource.STEAM && appId > 0)
    val url = steamProductPage(appId).newBuilder().addQueryParameter("l", "schinese").build()
    return readSteamStore(context, url, AnimeSourceStage.METADATA) { html ->
        val page = Ksoup.parse(html)
        val header = page.selectFirst("img.game_header_image_full")
            ?.attr("src")?.let { steamArtwork(it, appId) }
        val screenshot = steamFullScreenshot.findAll(html).mapNotNull { match ->
            steamArtwork(match.groupValues[1], appId)
        }.firstOrNull { image -> steamStore.resolve(image)?.pathSegments?.lastOrNull()?.startsWith("ss_") == true }
        val platforms = page.select(".game_area_sys_req[data-os]").map { it.attr("data-os") }.toSet()
        val synopsis = page.selectFirst(".game_description_snippet")?.text().orEmpty().trim().take(1_600)
        game.copy(
            cover = header ?: game.cover,
            artwork = screenshot ?: header ?: game.artwork,
            synopsis = synopsis.ifEmpty { game.synopsis },
            platformNote = steamPlatformNote("win" in platforms, "mac" in platforms, "linux" in platforms)
                ?: game.platformNote,
        )
    }
}

private fun steamSearchGame(row: Element): GalOnlineGame? {
    val product = steamStore.resolve(row.attr("href")) ?: return null
    if (!product.isHttps || product.host != steamStore.host || product.port != 443 ||
        product.username.isNotEmpty() || product.password.isNotEmpty() || product.pathSegments.firstOrNull() != "app") return null
    val appId = product.pathSegments.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 } ?: return null
    val title = row.selectFirst(".title")?.text().orEmpty().trim().take(200)
    if (title.isEmpty()) return null
    val image = row.selectFirst(".search_capsule img") ?: row.selectFirst("img")
    val cover = image?.let { steamArtwork(it.attr("data-src"), appId) ?: steamArtwork(it.attr("src"), appId) }
    return GalOnlineGame(
        key = "steam:$appId",
        source = GalSource.STEAM,
        title = title,
        pageUrl = steamProductPage(appId).toString(),
        cover = cover,
        steamId = appId,
        platformNote = steamPlatformNote(
            row.selectFirst(".platform_img.win") != null,
            row.selectFirst(".platform_img.mac") != null,
            row.selectFirst(".platform_img.linux") != null,
        ),
    )
}

private fun steamProductPage(appId: Int): HttpUrl =
    steamStore.newBuilder().addPathSegment("app").addPathSegment(appId.toString()).addPathSegment("").build()

private fun steamArtwork(value: String, appId: Int): String? {
    val text = value.trim()
    if (text.isEmpty() || text.length > 768) return null
    val url = steamStore.resolve(text.replace("\\/", "/")) ?: return null
    if (!url.isHttps || !url.host.endsWith(".steamstatic.com") || url.port != 443 ||
        url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    val appsIndex = url.pathSegments.indexOf("apps")
    if (appsIndex < 0 || url.pathSegments.getOrNull(appsIndex + 1) != appId.toString()) return null
    return url.toString()
}

private fun steamPlatformNote(windows: Boolean, mac: Boolean, linux: Boolean): String? =
    listOfNotNull("Windows".takeIf { windows }, "macOS".takeIf { mac }, "Linux".takeIf { linux })
        .joinToString(" / ").ifBlank { null }

private suspend fun <T> readSteamStore(
    context: PlatformContext,
    url: HttpUrl,
    stage: AnimeSourceStage,
    read: (String) -> T,
): T {
    val routes = DownloadRoutingStore.get(context)
    val route = routes.sourceSnapshot(STEAM_CATALOG_ROUTE)
    return withTimeoutOrNull(14_000L) {
        val http = AnimeHttp(STEAM_CATALOG_ROUTE, route)
        try {
            val response = http.request(url, stage, sameOriginRedirects = true)
            val result = withContext(Dispatchers.Default) { read(response.text) }
            check(routes.sourceSnapshot(STEAM_CATALOG_ROUTE) == route) { "网络线路已变更，请重新读取 Steam。" }
            result
        } finally {
            http.close()
        }
    } ?: error("读取 Steam 超时，请稍后重试。")
}
