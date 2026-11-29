package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val CNGAL_NETWORK_SOURCE = "galgame-cngal"
private const val CNGAL_KEY = "cngal:"
private val cnGalApi = animePublicUrl("https://api.cngal.org/")
private val cnGalSite = animePublicUrl("https://www.cngal.org/")
private val androidPackageName = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")
private val epicProductSlug = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,127}")
private val appleProductSlug = Regex("(?:[A-Za-z0-9._%-]+/)?id[0-9]+")
private val dlsitePublisherId = Regex("(?:RJ|VJ)[0-9]{6,8}")
private val dlsiteProductFile = Regex("[A-Z]{2}[0-9]{6,8}\\.html")

// The anonymous calls follow CnGal's published HomeQueryService and EntryQueryService.
internal suspend fun browseGalChinese(context: PlatformContext, query: String): List<GalOnlineGame> {
    val keyword = query.trim().take(160)
    val published = keyword.isEmpty()
    val url = cnGalApi.newBuilder().addPathSegments(if (published) "api/home/ListPublishedGames" else "api/home/search")
        .apply {
            if (!published) {
                addQueryParameter("Types", "Game")
                addQueryParameter("Text", keyword)
            }
        }.build()
    val stage = if (published) AnimeSourceStage.CATALOG else AnimeSourceStage.SEARCH

    return cnGalRead(context, url, stage) { body ->
        val entries = if (published) JSONArray(body).objects() else {
            val rows = JSONObject(body).optJSONObject("pagedResultDto")?.optJSONArray("data")
                ?: error("CnGal 没有返回作品列表。")
            rows.objects().mapNotNull { it.optJSONObject("entry") }
        }
        entries.mapNotNull { cnGalGame(it, published) }.distinctBy(GalOnlineGame::key).take(24)
    }
}

private fun cnGalGame(entry: JSONObject, published: Boolean): GalOnlineGame? {
    val id = entry.optInt("id", 0).takeIf { it > 0 } ?: return null
    val name = entry.optString("name").trim().take(160).takeIf(String::isNotEmpty) ?: return null
    val picture = entry.optString(if (published) "image" else "mainImage").trim()
    return GalOnlineGame(
        key = "$CNGAL_KEY$id",
        source = GalSource.CNGAL,
        title = name,
        pageUrl = cnGalSite.newBuilder().addPathSegments("entries/index").addPathSegment(id.toString()).build().toString(),
        cover = cnGalCover(picture),
        synopsis = Ksoup.parse(entry.optString("briefIntroduction").take(2_000)).text().take(400),
    )
}

private fun cnGalCover(reference: String): String? {
    if (reference.isEmpty() || reference.length > 2048 || reference.substringBefore('?').endsWith("/app.png")
        || reference == "app.png") return null
    val resolved = cnGalSite.resolve(reference)?.toString() ?: return null
    return runCatching { animePublicUrl(resolved).toString() }.getOrNull()
}

internal suspend fun loadGalChineseReleases(context: PlatformContext, game: GalOnlineGame): List<GalOnlineRelease> {
    require(game.source == GalSource.CNGAL && game.key.startsWith(CNGAL_KEY))
    val id = game.key.removePrefix(CNGAL_KEY).toIntOrNull()?.takeIf { it > 0 } ?: return emptyList()
    val url = cnGalApi.newBuilder().addPathSegments("api/entries/GetEntryView").addPathSegment(id.toString())
        .addQueryParameter("renderMarkdown", "false").build()

    return cnGalRead(context, url, AnimeSourceStage.METADATA) { body ->
        val entry = JSONObject(body)
        if (entry.optInt("id", 0) != id || entry.optBoolean("isHidden") || entry.optBoolean("isHideOutlink")) {
            return@cnGalRead emptyList()
        }
        entry.optJSONArray("releases")?.objects().orEmpty()
            .mapNotNull(::cnGalRelease).distinctBy(GalOnlineRelease::url).take(16)
    }
}

private fun cnGalRelease(release: JSONObject): GalOnlineRelease? {
    val link = release.optString("link").trim().takeIf { it.isNotEmpty() && it.length <= 2048 } ?: return null
    val platform = release.optString("publishPlatformType").lowercase()
    val url = link.toHttpUrlOrNull() ?: when (platform) {
        "steam", "0" -> positiveStoreId(link)?.let { animePublicUrl("https://store.steampowered.com/app/$it/") }
        "taptap", "1" -> positiveStoreId(link)?.let { animePublicUrl("https://www.taptap.cn/app/$it") }
        "epic", "2" -> link.takeIf(epicProductSlug::matches)?.let { animePublicUrl("https://store.epicgames.com/zh-CN/p/$it") }
        "appstore", "3" -> link.takeIf(appleProductSlug::matches)?.let { animePublicUrl("https://apps.apple.com/cn/app/$it") }
        "googleplay", "4" -> link.takeIf(androidPackageName::matches)?.let {
            animePublicUrl("https://play.google.com/store/apps/details").newBuilder().addQueryParameter("id", it).build()
        }
        "dlsite", "6" -> link.uppercase().takeIf(dlsitePublisherId::matches)?.let { id ->
            animePublicUrl("https://www.dlsite.com/home/work/=/product_id/$id.html")
        }
        else -> null
    } ?: return null

    if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    val parts = url.pathSegments.filter(String::isNotEmpty)
    val label = when (url.host.lowercase()) {
        "store.steampowered.com" -> "Steam 商店".takeIf {
            parts.firstOrNull() == "app" && positiveStoreId(parts.getOrNull(1).orEmpty()) != null
        }
        "www.taptap.cn", "taptap.cn", "www.taptap.io", "taptap.io" -> "TapTap".takeIf {
            parts.firstOrNull() == "app" && positiveStoreId(parts.getOrNull(1).orEmpty()) != null
        }
        "play.google.com" -> "Google Play".takeIf {
            parts == listOf("store", "apps", "details") && url.queryParameter("id")?.let(androidPackageName::matches) == true
        }
        "store.epicgames.com" -> "Epic 商店".takeIf { parts.indexOf("p") in 0..1 && parts.lastOrNull()?.let(epicProductSlug::matches) == true }
        "apps.apple.com" -> "App Store".takeIf { "app" in parts && parts.lastOrNull()?.let(appleProductSlug::matches) == true }
        "www.dlsite.com" -> "DLsite".takeIf {
            parts.size == 5 && (parts[1] == "work" || parts[1] == "announce") &&
                parts[2] == "=" && parts[3] == "product_id" && dlsiteProductFile.matches(parts[4])
        }
        "www.gog.com" -> "GOG".takeIf { "game" in parts && parts.lastOrNull() != "game" }
        else -> "itch.io".takeIf { url.host.endsWith(".itch.io") && parts.size == 1 }
    } ?: return null
    val edition = when (release.optString("type").lowercase()) {
        "demo", "1" -> "试玩版"
        "ea", "2" -> "抢先体验"
        else -> null
    }
    val platformTypes = release.optJSONArray("gamePlatformTypes")
    val systems = (0 until (platformTypes?.length() ?: 0)).mapNotNull { index ->
        cnGalReleaseSystem(platformTypes?.optString(index).orEmpty())
    }.distinct().joinToString("/").takeIf(String::isNotEmpty)
    return GalOnlineRelease(listOfNotNull(label, edition, systems).joinToString(" · "), url.toString())
}

private fun cnGalReleaseSystem(value: String): String? = when (value.lowercase()) {
    "windows", "0" -> "Windows"
    "linux", "1" -> "Linux"
    "mac", "2" -> "macOS"
    "ios", "3" -> "iOS"
    "android", "4" -> "Android"
    "harmonyos", "8" -> "HarmonyOS"
    "h5", "9" -> "网页"
    else -> null
}

private fun positiveStoreId(value: String): String? = value.toIntOrNull()?.takeIf { it > 0 }?.toString()

private suspend fun <T> cnGalRead(
    context: PlatformContext,
    url: HttpUrl,
    stage: AnimeSourceStage,
    parse: (String) -> T,
): T {
    val routing = DownloadRoutingStore.get(context)
    val route = routing.sourceSnapshot(CNGAL_NETWORK_SOURCE)
    return withTimeoutOrNull(14_000L) {
        val http = AnimeHttp(CNGAL_NETWORK_SOURCE, route)
        try {
            val response = http.request(url, stage, sameOriginRedirects = true)
            val result = withContext(Dispatchers.Default) { parse(response.text) }
            check(routing.sourceSnapshot(CNGAL_NETWORK_SOURCE) == route) { "网络线路已变更，请重新加载 CnGal。" }
            result
        } finally {
            http.close()
        }
    } ?: error("CnGal 读取超时，请稍后重试。")
}
