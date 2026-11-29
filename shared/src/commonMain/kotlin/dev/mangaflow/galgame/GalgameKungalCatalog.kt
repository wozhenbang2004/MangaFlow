package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
        released = work.optString("release_date", "").takeIf(String::isNotBlank)?.let { date ->
            when (work.optString("release_date_precision")) {
                "year" -> date.take(4)
                "month" -> date.take(7)
                else -> date.take(10)
            }
        },
        info = GalWorkInfo(developer = work.optJSONObject("maker")?.optString("display_name")?.takeIf(String::isNotBlank)),
    )
}

private fun kungalImage(work: JSONObject, key: String): String? =
    work.optJSONObject(key)?.optString("url")?.let(::publicKungalUrl)?.toString()

internal suspend fun loadGalKungalDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame {
    val id = game.key.removePrefix(KUNGAL_WORK_KEY).toLongOrNull()?.takeIf { it > 0 }
    require(game.source == GalSource.KUNGAL && id != null)
    val url = kungalSite.newBuilder().addPathSegments("api/v1/works").addPathSegment(id.toString())
        .addQueryParameter("include_nsfw", "false").build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { response ->
        check(response.optLong("id") == id) { "鲲站返回了其他作品。" }
        val item = checkNotNull(kungalOnlineGame(response)) { "鲲站没有返回可显示的资料。" }
        val links = response.optJSONArray("links")?.objects().orEmpty().filter { it.optBoolean("is_identity") }
        fun reference(site: String, source: GalSource) = links.asSequence().filter { it.optString("site") == site }
            .mapNotNull { link ->
                val page = galProviderPage(source, link.optString("url")) ?: return@mapNotNull null
                val idOnPage = page.trimEnd('/').substringAfterLast('/')
                idOnPage.takeIf { it == link.optString("page_id") }
            }.distinct().toList().singleOrNull()
        val aliases = response.optJSONArray("aliases")
        val intros = response.optJSONArray("intros")?.objects().orEmpty().sortedBy { intro ->
            when (intro.optString("locale")) { "zh-Hans", "zh-CN", "zh" -> 0; "ja" -> 1; else -> 2 }
        }
        val intro = intros.firstNotNullOfOrNull { it.optString("value").takeIf(String::isNotBlank) }
        val screenshots = response.optJSONArray("screenshots")?.objects().orEmpty().mapNotNull { kungalImage(it, "image") }
        val tags = response.optJSONArray("tags")?.objects().orEmpty().filterNot { it.optBoolean("is_sexual") }
            .mapNotNull { it.optString("display_name").trim().take(40).takeIf(String::isNotEmpty) }
        val score = response.optDouble("rating_score", -1.0)
        val votes = response.optInt("rating_count")
        val ratings = if (score in 0.0..10.0 && votes > 0) listOf(GalWorkRating("NextMoe", score, 10, votes)) else emptyList()
        item.copy(
            cover = game.cover ?: item.cover,
            artwork = game.artwork ?: item.artwork,
            synopsis = intro?.let { Ksoup.parse(it.take(12_000)).text().take(6000) }.orEmpty().ifBlank { game.synopsis },
            vndbId = normalizedGalVndbId(reference("vndb", GalSource.VNDB)),
            bangumiId = reference("bangumi", GalSource.BANGUMI)?.toIntOrNull()?.takeIf { it > 0 },
            aliases = normalizedGalAliases(List(aliases?.length()?.coerceAtMost(24) ?: 0) { index ->
                aliases?.optString(index).orEmpty()
            }.filterNot { it == item.title }),
            info = item.info.copy(tags = tags.distinct().take(16), screenshots = screenshots.distinct().take(8), ratings = ratings),
        )
    }
}

internal suspend fun loadGalKungalReleases(context: PlatformContext, game: GalOnlineGame): List<GalOnlineRelease> = coroutineScope {
    require(game.source == GalSource.KUNGAL && game.key.startsWith(KUNGAL_WORK_KEY))
    val workId = game.key.removePrefix(KUNGAL_WORK_KEY).toLongOrNull()?.takeIf { it > 0 }
        ?: return@coroutineScope emptyList()
    val hostedRequest = async { readKungalReleaseList { loadKungalHostedReleases(context, workId) } }
    val forumRequest = async { readKungalReleaseList { loadKungalForumReleases(context, workId) } }
    val hosted = hostedRequest.await()
    val forum = forumRequest.await()
    val versions = hosted.getOrDefault(emptyList()) + forum.getOrDefault(emptyList())
    if (versions.isEmpty()) {
        (hosted.exceptionOrNull() ?: forum.exceptionOrNull())?.let { throw it }
    }
    versions
}

private suspend fun readKungalReleaseList(block: suspend () -> List<GalOnlineRelease>): Result<List<GalOnlineRelease>> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

private suspend fun loadKungalHostedReleases(context: PlatformContext, workId: Long): List<GalOnlineRelease> {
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

private suspend fun loadKungalForumReleases(context: PlatformContext, workId: Long): List<GalOnlineRelease> {
    val url = kungalSite.newBuilder().addPathSegments("api/v1/works").addPathSegment(workId.toString())
        .addPathSegment("resources").addQueryParameter("limit", "50").addQueryParameter("state", "valid").build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { response ->
        val rows = response.optJSONArray("items") ?: error("鲲站未返回发行资源。")
        rows.objects().mapNotNull { row ->
            val id = row.optLong("id").takeIf { it > 0 } ?: return@mapNotNull null
            val work = row.optJSONObject("work") ?: return@mapNotNull null
            if (work.optLong("id") != workId || work.optBoolean("is_nsfw") ||
                row.optString("resource_type") != "game" || row.optString("state") != "valid") return@mapNotNull null
            val title = row.optString("title").trim().take(100).ifBlank { "鲲站游戏本体" }
            val size = row.optString("size").trim().take(30).takeIf(String::isNotEmpty)
            val platforms = kungalTokens(row, "resource_platforms")
            val platformLabel = listOfNotNull("Windows".takeIf { "win" in platforms },
                "Android".takeIf { "and" in platforms }).joinToString(" / ").ifEmpty { null }
            val version = when (row.optString("version_label")) {
                "official_latest" -> "上传者标注为最新版"
                "stable" -> "稳定版"
                "mirror" -> "镜像版"
                "localized" -> "本地化版"
                else -> null
            }
            val providers = kungalTokens(row, "provider_names").mapNotNull { name ->
                name.trim().take(24).takeIf(String::isNotEmpty)
            }.take(3).joinToString(" / ").ifEmpty { null }
            GalOnlineRelease(
                listOfNotNull(title, platformLabel, version, size, providers).joinToString(" · "),
                kungalForumPage(id),
                kungalResourceId = id,
                kungalKind = GalKungalKind.FORUM,
            )
        }.distinctBy(GalOnlineRelease::url).take(20)
    }
}

internal fun kungalKey(resourceId: Long, kind: GalKungalKind): String = when (kind) {
    GalKungalKind.HOSTED -> "kungal-letmoe:$resourceId"
    GalKungalKind.FORUM -> "kungal-forum:$resourceId"
}

internal suspend fun resolveGalKungalDownload(
    context: PlatformContext,
    resourceId: Long,
    kind: GalKungalKind = GalKungalKind.HOSTED,
): GalKungalResolved {
    require(resourceId > 0)
    return when (kind) {
        GalKungalKind.HOSTED -> resolveKungalHostedDownload(context, resourceId)
        GalKungalKind.FORUM -> resolveKungalForumDownload(context, resourceId)
    }
}

private suspend fun resolveKungalHostedDownload(context: PlatformContext, resourceId: Long): GalKungalResolved {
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
                download = GalDirectDownload(title, file.toString(), fileName, platform, keyHint = kungalKey(resourceId, GalKungalKind.HOSTED)),
                pageUrl = page,
            )
        }
    }
}

private suspend fun resolveKungalForumDownload(context: PlatformContext, resourceId: Long): GalKungalResolved {
    val detail = kungalSite.newBuilder().addPathSegments("api/v1/galgame-resources")
        .addPathSegment(resourceId.toString()).build()
    val page = kungalForumPage(resourceId)
    val resource = readGalKungal(context, detail, AnimeSourceStage.METADATA) { it }
    if (resource.optLong("id") != resourceId || resource.optString("resource_type") != "game" ||
        resource.optString("state") != "valid" || resource.optJSONObject("work")?.optBoolean("is_nsfw") != false) {
        return GalKungalResolved(pageUrl = page)
    }

    val title = resource.optString("title").trim().take(120).ifBlank { "鲲站游戏本体" }
    val platform = kungalDownloadPlatform(resource, "resource_platforms")
    val downloads = detail.newBuilder().addPathSegment("downloads").build()
    // The forum counts one download when issuing these links. Keep link discovery
    // out of the release listing and keep share and archive codes separate.
    return readGalKungal(context, downloads, AnimeSourceStage.RESOLVE, method = "POST") { response ->
        require(response.optString("object") == "galgame_resource_download") { "鲲站未返回可识别的下载信息。" }
        val expired = kungalTokens(response, "expired_download_urls").map(String::trim).toSet()
        val files = kungalTokens(response, "download_urls").map(String::trim)
            .filterNot { it in expired }.mapNotNull(::publicKungalUrl).distinct()
        val direct = files.firstNotNullOfOrNull { file -> kungalForumFile(resourceId, title, platform, file) }
        GalKungalResolved(
            download = direct,
            pageUrl = page,
            links = files.map { GalKungalLink(kungalLinkLabel(it.host), it.toString()) },
            extractionCode = response.optString("extraction_code").takeIf(String::isNotBlank),
            archivePassword = response.optString("archive_password").takeIf(String::isNotBlank),
        )
    }
}

private fun kungalForumPage(resourceId: Long): String =
    kungalSite.newBuilder().addPathSegments("galgame/resource").addPathSegment(resourceId.toString()).build().toString()

private fun kungalLinkLabel(host: String): String = when (host) {
    "pan.baidu.com" -> "百度网盘"
    "pan.quark.cn" -> "夸克网盘"
    "www.123pan.com", "123pan.com", "www.123865.com" -> "123 云盘"
    "dl.imoe.uk" -> "一起萌文件"
    "github.com" -> "GitHub"
    else -> host
}

private fun kungalForumFile(
    resourceId: Long,
    title: String,
    platform: GalDownloadPlatform?,
    url: HttpUrl,
): GalDirectDownload? {
    val path = url.pathSegments
    val trustedFileRoute = url.host == "dl.imoe.uk" ||
        url.host == "github.com" && path.size == 6 && path.subList(2, 4) == listOf("releases", "download")
    if (!trustedFileRoute) return null
    val name = path.lastOrNull()?.takeIf {
        it.length in 5..160 && it.none { char -> char.isISOControl() || char in "/\\:*?\"<>|" }
    } ?: return null
    val target = when (name.substringAfterLast('.').lowercase()) {
        "apk" -> GalDownloadPlatform.ANDROID
        "zip", "7z", "rar" -> platform
        else -> null
    } ?: return null
    return GalDirectDownload(title, url.toString(), name, target,
        keyHint = kungalKey(resourceId, GalKungalKind.FORUM)).takeIf(GalDirectDownload::isUsable)
}

private fun kungalTokens(entry: JSONObject, key: String): Set<String> {
    val values = entry.optJSONArray(key) ?: return emptySet()
    return (0 until values.length()).map { values.optString(it) }.toSet()
}

private fun kungalDownloadPlatform(resource: JSONObject, platformField: String = "platforms"): GalDownloadPlatform? {
    val platforms = kungalTokens(resource, platformField)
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
