package dev.mangaflow.galgame

import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val KUNGAL_NETWORK_SOURCE = "galgame-kungal"
private const val KUNGAL_WORK_KEY = "kungal:"
private val kungalSite = animePublicUrl("https://www.kungal.com/")
private val letmoeSite = animePublicUrl("https://www.letmoe.com/")

// The forum work ID is also the catalog ID and the web's /galgame/{id} identity.
// https://github.com/KunMoe/kun-galgame-forum/blob/5d2b0b70d625f768f782bdd33bd9c344cce468cd/apps/api/internal/galgame/apiv1/register.go
internal suspend fun browseGalKungal(context: PlatformContext, query: String): List<GalOnlineGame> {
    val term = query.trim().take(100)
    val searching = term.isNotEmpty()
    val url = kungalSite.newBuilder().addPathSegments("api/v1")
        .addPathSegment(if (searching) "library-works" else "works")
        .addQueryParameter("limit", "30")
        .addQueryParameter("include_nsfw", "false")
        .apply {
            if (searching) {
                addQueryParameter("q", term)
                addQueryParameter("sort", "relevance_desc")
            } else {
                addQueryParameter("resource_type", "game")
            }
        }.build()
    val stage = if (searching) AnimeSourceStage.SEARCH else AnimeSourceStage.CATALOG
    return readGalKungal(context, url, stage) { response ->
        val rows = response.optJSONArray("items") ?: error("鲲 Galgame 未返回作品列表。")
        rows.objects().mapNotNull(::kungalOnlineGame).distinctBy(GalOnlineGame::key)
    }
}

private fun kungalOnlineGame(work: JSONObject): GalOnlineGame? {
    val id = work.optLong("id").takeIf { it > 0 } ?: return null
    if (work.optBoolean("is_nsfw")) return null
    val localized = work.optJSONObject("localized")
    val title = sequenceOf("zh-Hans", "zh-CN", "zh").mapNotNull { locale ->
        localized?.optJSONObject(locale)?.optString("value")?.trim()?.takeIf(String::isNotEmpty)
    }.firstOrNull() ?: work.optString("display_name").trim().ifEmpty { work.optString("latin").trim() }
    if (title.isEmpty()) return null

    return GalOnlineGame(
        key = "$KUNGAL_WORK_KEY$id",
        source = GalSource.KUNGAL,
        title = title.take(200),
        pageUrl = kungalSite.newBuilder().addPathSegment("galgame").addPathSegment(id.toString()).build().toString(),
        cover = kungalImage(work, "cover_sfw") ?: kungalImage(work, "cover"),
        artwork = kungalImage(work, "banner"),
        platformNote = "鲲 Galgame · 发行资源",
    )
}

private fun kungalImage(work: JSONObject, key: String): String? =
    work.optJSONObject(key)?.optString("url")?.let(::publicKungalUrl)?.toString()

internal suspend fun loadGalKungalReleases(context: PlatformContext, game: GalOnlineGame): List<GalOnlineRelease> {
    require(game.source == GalSource.KUNGAL && game.key.startsWith(KUNGAL_WORK_KEY))
    val workId = game.key.removePrefix(KUNGAL_WORK_KEY).toLongOrNull()?.takeIf { it > 0 } ?: return emptyList()
    val url = kungalSite.newBuilder().addPathSegments("api/v1/works").addPathSegment(workId.toString())
        .addPathSegment("letmoe-resources").build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { response ->
        val rows = response.optJSONArray("items") ?: error("鲲 Galgame 未返回发行资源。")
        rows.objects().mapNotNull { row ->
            val id = row.optLong("id").takeIf { it > 0 } ?: return@mapNotNull null
            if (row.optString("letmoe_type") != "game") return@mapNotNull null
            val page = kungalResourcePage(row, id)
            val platform = kungalDownloadPlatform(row)
            val usable = platform != null && row.optBoolean("has_direct_download") &&
                "direct" in kungalTokens(row, "providers")
            val title = row.optString("title").trim().take(100).ifBlank { "一起萌游戏本体" }
            val size = row.optString("size").trim().take(30).takeIf(String::isNotEmpty)
            val label = listOfNotNull(title, platform?.let(::kungalPlatformName), size).joinToString(" · ")
            GalOnlineRelease(label, page, kungalResourceId = id.takeIf { usable })
        }.distinctBy(GalOnlineRelease::url).take(20)
    }
}

internal suspend fun resolveGalKungalDownload(context: PlatformContext, resourceId: Long): GalKungalResolved {
    require(resourceId > 0)
    val resourceUrl = kungalSite.newBuilder().addPathSegments("api/v1/letmoe-resources")
        .addPathSegment(resourceId.toString()).build()
    val resource = readGalKungal(context, resourceUrl, AnimeSourceStage.METADATA) { it }
    val page = kungalResourcePage(resource, resourceId)
    val platform = kungalDownloadPlatform(resource)
    if (resource.optLong("id") != resourceId || resource.optString("letmoe_type") != "game" ||
        platform == null || !resource.optBoolean("has_direct_download") ||
        "direct" !in kungalTokens(resource, "providers")) return GalKungalResolved(pageUrl = page)

    // This POST is called only by the explicit download action. The public API counts
    // one download and the resolved URL is not a stable release identifier.
    val downloads = resourceUrl.newBuilder().addPathSegment("downloads").build()
    return readGalKungal(context, downloads, AnimeSourceStage.RESOLVE, method = "POST") { response ->
        require(response.optLong("resource_id") == resourceId) { "下载链接与所选版本不一致。" }
        val file = response.optJSONArray("mirrors")?.objects().orEmpty().firstNotNullOfOrNull { mirror ->
            if (!mirror.optBoolean("is_hosted") || mirror.optString("archive_password").isNotBlank()) null
            else kungalHostedFile(mirror.optString("url"))
        }
        if (file == null) GalKungalResolved(pageUrl = page)
        else {
            val fileName = file.pathSegments.lastOrNull()?.takeIf {
                it.endsWith(".zip", ignoreCase = true) && it.length in 5..180 &&
                    it != "." && it != ".." && it.none { char -> char.isISOControl() || char in "/\\:*?\"<>|" }
            } ?: "LetMoe-$resourceId.zip"
            val title = resource.optString("title").trim().take(120).ifBlank { "一起萌游戏本体" }
            GalKungalResolved(
                download = GalDirectDownload(title, file.toString(), fileName, platform, keyHint = "kungal-letmoe:$resourceId"),
                pageUrl = page,
            )
        }
    }
}

private fun kungalTokens(entry: JSONObject, key: String): Set<String> {
    val values = entry.optJSONArray(key) ?: return emptySet()
    return (0 until values.length()).map { values.optString(it) }.toSet()
}

private fun kungalDownloadPlatform(resource: JSONObject): GalDownloadPlatform? {
    val platforms = kungalTokens(resource, "platforms")
    val windows = "win" in platforms
    val android = "and" in platforms
    return when {
        windows && android -> if (platformKind == PlatformKind.ANDROID) GalDownloadPlatform.ANDROID else GalDownloadPlatform.WINDOWS
        windows -> GalDownloadPlatform.WINDOWS
        android -> GalDownloadPlatform.ANDROID
        else -> null
    }
}

private fun kungalPlatformName(platform: GalDownloadPlatform): String = when (platform) {
    GalDownloadPlatform.WINDOWS -> "Windows"
    GalDownloadPlatform.ANDROID -> "Android"
}

private fun kungalResourcePage(resource: JSONObject, id: Long): String {
    val url = publicKungalUrl(resource.optString("web_url"))
    return if (url != null && url.host == letmoeSite.host && url.pathSegments.filter(String::isNotEmpty) == listOf("resource", id.toString())) {
        url.toString()
    } else letmoeSite.newBuilder().addPathSegment("resource").addPathSegment(id.toString()).build().toString()
}

private fun kungalHostedFile(raw: String): HttpUrl? = publicKungalUrl(raw)?.takeIf {
    // Domain used by the provider's hosted-file contract, not links uploaded by users.
    it.host == "dl.imoe.uk" && it.pathSegments.any(String::isNotEmpty)
}

private fun publicKungalUrl(raw: String): HttpUrl? = raw.takeIf { it.length in 1..2048 }?.let {
    runCatching { animePublicUrl(it) }.getOrNull()?.takeIf { url -> url.port == 443 }
}

private suspend fun <T> readGalKungal(
    context: PlatformContext,
    url: HttpUrl,
    stage: AnimeSourceStage,
    method: String = "GET",
    parse: (JSONObject) -> T,
): T {
    val routing = DownloadRoutingStore.get(context)
    val route = routing.sourceSnapshot(KUNGAL_NETWORK_SOURCE)
    return withTimeoutOrNull(12_000L) {
        val http = AnimeHttp(KUNGAL_NETWORK_SOURCE, route)
        try {
            val response = http.request(url, stage, method = method, sameOriginRedirects = true)
            val result = withContext(Dispatchers.Default) { parse(JSONObject(response.text)) }
            check(routing.sourceSnapshot(KUNGAL_NETWORK_SOURCE) == route) { "网络线路已变更，请重新读取鲲 Galgame。" }
            result
        } finally {
            http.close()
        }
    } ?: error("鲲 Galgame 读取超时，请稍后重试。")
}
