package dev.mangaflow.galgame

import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val KUNGAL_NETWORK_SOURCE = "galgame-kungal"
private const val KUNGAL_WORK_KEY = "kungal:"
private const val KUNGAL_RELEASE_LIMIT = 20
private const val KUNGAL_FORUM_PAGE_SIZE = 100
private const val KUNGAL_FORUM_MAX_PAGE = 10_000 / KUNGAL_FORUM_PAGE_SIZE
private val kungalSite = animePublicUrl("https://www.kungal.com/")
private val letmoeSite = animePublicUrl("https://www.letmoe.com/")

internal fun galKungalWorkPageId(pageUrl: String): String? {
    val url = pageUrl.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() &&
            it.host in setOf("www.kungal.com", "kungal.com") && it.query == null && it.fragment == null
    } ?: return null
    val parts = url.pathSegments.dropLastWhile(String::isEmpty)
    if (parts.size != 2 || parts[0] != "galgame") return null
    return parts[1].takeIf { raw -> raw.toLongOrNull()?.let { it > 0 && it.toString() == raw } == true }
}

// The forum work ID is also the catalog ID and the web's /galgame/{id} identity.
// https://github.com/KunMoe/kun-galgame-forum/blob/5d2b0b70d625f768f782bdd33bd9c344cce468cd/apps/api/internal/galgame/apiv1/register.go
internal suspend fun browseGalKungal(context: PlatformContext, query: String): List<GalOnlineGame> {
    val term = query.trim().take(100)
    val searching = term.isNotEmpty()
    val device = if (searching) null else (currentGalDownloadPlatform ?: return emptyList())
    val url = kungalSite.newBuilder().addPathSegments("api/v1")
        .addPathSegment(if (searching) "library-works" else "works")
        .addQueryParameter("limit", "30")
        .addQueryParameter("include_nsfw", "false")
        .apply {
            if (device == null) {
                addQueryParameter("q", term)
                addQueryParameter("sort", "relevance_desc")
            } else {
                addQueryParameter("resource_type", "game")
                addQueryParameter("resource_platforms", device.kungalPlatformKey)
            }
        }.build()
    val stage = if (searching) AnimeSourceStage.SEARCH else AnimeSourceStage.CATALOG
    return readGalKungal(context, url, stage) { response ->
        val rows = response.optJSONArray("items") ?: error("鲲 Galgame 未返回作品列表。")
        rows.objects().asSequence().filter { device == null || it.hasKungalBrowsePlatform(device) }
            .mapNotNull(::kungalOnlineGame).distinctBy(GalOnlineGame::key).toList()
    }
}

internal val GalDownloadPlatform.kungalPlatformKey: String
    get() = when (this) {
        GalDownloadPlatform.WINDOWS -> "win"
        GalDownloadPlatform.ANDROID -> "and"
    }

internal fun JSONObject.hasKungalBrowsePlatform(device: GalDownloadPlatform): Boolean =
    device.kungalPlatformKey in kungalTokens(this, "resource_platforms")

internal fun kungalOnlineGame(work: JSONObject): GalOnlineGame? {
    val wireId = work.optString("id")
    val id = wireId.toLongOrNull()?.takeIf { it > 0 && it.toString() == wireId } ?: return null
    if (work.optBoolean("is_nsfw")) return null
    val title = kungalLocalizedName(work).takeIf(String::isNotEmpty) ?: return null

    return GalOnlineGame(
        key = "$KUNGAL_WORK_KEY$id",
        source = GalSource.KUNGAL,
        title = title,
        pageUrl = kungalSite.newBuilder().addPathSegment("galgame").addPathSegment(id.toString()).build().toString(),
        cover = kungalSafeCover(work),
        artwork = kungalSafeBanner(work),
        platformNote = "鲲 Galgame · 发行资源",
        released = kungalReleaseDate(work),
        info = GalWorkInfo(developer = work.optJSONObject("maker")?.let { kungalLocalizedName(it) }?.takeIf(String::isNotEmpty)),
    )
}

internal suspend fun loadGalKungalDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame {
    val id = galKungalWorkPageId(game.pageUrl)
    require(game.source == GalSource.KUNGAL && id != null && game.key == "$KUNGAL_WORK_KEY$id")
    val url = kungalSite.newBuilder().addPathSegments("api/v1/works").addPathSegment(id)
        .addQueryParameter("include_nsfw", "false").build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { response ->
        check(response.optString("object") == "work" && response.optString("id") == id) { "鲲站返回了其他作品。" }
        val item = checkNotNull(kungalOnlineGame(response)) { "鲲站没有返回可显示的资料。" }
        val links = response.optJSONArray("links")?.objects().orEmpty().filter { it.optBoolean("is_identity") }
        fun reference(site: String, source: GalSource) = links.asSequence().filter { it.optString("site") == site }
            .mapNotNull { link ->
                val page = galProviderPage(source, link.optString("url")) ?: return@mapNotNull null
                val idOnPage = page.trimEnd('/').substringAfterLast('/')
                idOnPage.takeIf { it == link.optString("page_id") }
            }.distinct().toList().singleOrNull()
        val profile = kungalWorkProfile(response)
        val ratings = profile.scores.mapNotNull { score ->
            val scale = score.scale ?: return@mapNotNull null
            val votes = score.votes ?: return@mapNotNull null
            GalWorkRating(score.source, score.value, scale, votes)
        }
        val screenshots = profile.images.filter { it.kind == GalWorkImageKind.SCREENSHOT }.map { it.url }.distinct().take(8)
        item.copy(
            cover = game.cover ?: item.cover,
            artwork = game.artwork ?: item.artwork,
            synopsis = profile.descriptions.firstOrNull()?.text.orEmpty().ifBlank { game.synopsis },
            vndbId = normalizedGalVndbId(reference("vndb", GalSource.VNDB)),
            bangumiId = reference("bangumi", GalSource.BANGUMI)?.toIntOrNull()?.takeIf { it > 0 },
            aliases = normalizedGalAliases(profile.titles.map { it.name }.filterNot { it == item.title }),
            info = item.info.copy(tags = profile.tags.filterNot { it.spoiler }.map { it.name }.distinct().take(16),
                screenshots = screenshots, ratings = ratings),
            profile = profile,
        )
    }
}

internal suspend fun loadGalKungalReleases(
    context: PlatformContext, game: GalOnlineGame, partial: (String, Exception) -> Unit,
): List<GalOnlineRelease> = coroutineScope {
    val device = currentGalDownloadPlatform ?: return@coroutineScope emptyList()
    val workId = kungalResourceWorkId(game)
    val hostedRequest = async { readKungalReleaseList { loadKungalHostedReleases(context, workId, device) } }
    val forumRequest = async { readKungalReleaseList { loadKungalForumReleases(context, workId, device) } }
    val hosted = hostedRequest.await()
    val forum = forumRequest.await()
    val versions = hosted.getOrDefault(emptyList()) + forum.getOrDefault(emptyList())
    if (versions.isEmpty()) {
        val failures = listOfNotNull(hosted.exceptionOrNull(), forum.exceptionOrNull()).filterIsInstance<Exception>()
        (failures.firstOrNull { it.galAccessDenied() } ?: failures.firstOrNull { it.galRetryWindow() != null }
            ?: failures.firstOrNull())?.let { throw it }
    } else {
        (hosted.exceptionOrNull() as? Exception)?.let { partial("托管资源", it) }
        (forum.exceptionOrNull() as? Exception)?.let { partial("论坛资源", it) }
    }
    versions
}

private fun kungalResourceWorkId(game: GalOnlineGame): Long {
    val id = galKungalWorkPageId(game.pageUrl)
    require(game.source == GalSource.KUNGAL && id != null && game.key == "$KUNGAL_WORK_KEY$id")
    return id.toLong()
}

private suspend fun readKungalReleaseList(block: suspend () -> List<GalOnlineRelease>): Result<List<GalOnlineRelease>> =
    try {
        Result.success(withGalReadLimit(GalSource.KUNGAL, read = block))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

private suspend fun readKungalHostedResources(context: PlatformContext, workId: Long): List<JSONObject> {
    val url = kungalSite.newBuilder().addPathSegments("api/v1/works").addPathSegment(workId.toString())
        .addPathSegment("letmoe-resources").build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { response ->
        response.optJSONArray("items")?.objects() ?: error("一起萌未返回发行资源。")
    }
}

private suspend fun loadKungalHostedReleases(
    context: PlatformContext,
    workId: Long,
    device: GalDownloadPlatform,
): List<GalOnlineRelease> = readKungalHostedResources(context, workId).asSequence().mapNotNull { row ->
    val id = kungalResourceId(row) ?: return@mapNotNull null
    val target = kungalHostedTarget(row, device) ?: return@mapNotNull null
    if (!target.exclusive && !canIssueKungalHostedDownload(row)) return@mapNotNull null
    val title = row.optString("title").trim().take(100).ifBlank { "一起萌游戏本体" }
    val size = row.optString("size").trim().take(30).takeIf(String::isNotEmpty)
    GalOnlineRelease(
        listOfNotNull(title, device.title, size).joinToString(" · "),
        kungalHostedPage(id),
        kungalResourceId = id,
        platforms = setOf(device),
    )
}.distinctBy(GalOnlineRelease::url).take(KUNGAL_RELEASE_LIMIT).toList()

private suspend fun loadKungalForumReleases(
    context: PlatformContext,
    workId: Long,
    device: GalDownloadPlatform,
): List<GalOnlineRelease> {
    val url = kungalSite.newBuilder().addPathSegments("api/v1/works").addPathSegment(workId.toString())
        .addPathSegment("resources").addQueryParameter("limit", KUNGAL_FORUM_PAGE_SIZE.toString())
        .addQueryParameter("state", "valid").build()
    val releases = linkedMapOf<Long, GalOnlineRelease>()
    // This listing supports pagination and state, with platform tags on each resource.
    for (page in 1..KUNGAL_FORUM_MAX_PAGE) {
        val request = url.newBuilder().addQueryParameter("page", page.toString()).build()
        val (rows, total) = readGalKungal(context, request, AnimeSourceStage.METADATA) { response ->
            val items = response.optJSONArray("items") ?: error("鲲站未返回发行资源。")
            items.objects() to response.optLong("total", -1)
        }
        for (row in rows) {
            val id = kungalResourceId(row) ?: continue
            if (kungalForumTarget(row, workId, device) == null || id in releases) continue
            val title = row.optString("title").trim().take(100).ifBlank { "鲲站游戏本体" }
            val size = row.optString("size").trim().take(30).takeIf(String::isNotEmpty)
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
            releases[id] = GalOnlineRelease(
                listOfNotNull(title, device.title, version, size, providers).joinToString(" · "),
                kungalForumPage(id),
                kungalResourceId = id,
                kungalKind = GalKungalKind.FORUM,
                platforms = setOf(device),
            )
            if (releases.size == KUNGAL_RELEASE_LIMIT) return releases.values.toList()
        }
        if (rows.isEmpty() || page.toLong() * KUNGAL_FORUM_PAGE_SIZE >= total) break
    }
    return releases.values.toList()
}

internal fun kungalKey(resourceId: Long, kind: GalKungalKind): String = when (kind) {
    GalKungalKind.HOSTED -> "kungal-letmoe:$resourceId"
    GalKungalKind.FORUM -> "kungal-forum:$resourceId"
}

internal suspend fun resolveGalKungalDownload(
    context: PlatformContext,
    game: GalOnlineGame,
    resourceId: Long,
    kind: GalKungalKind = GalKungalKind.HOSTED,
): GalKungalResolved {
    require(resourceId > 0)
    val device = checkNotNull(currentGalDownloadPlatform)
    val workId = kungalResourceWorkId(game)
    return when (kind) {
        GalKungalKind.HOSTED -> resolveKungalHostedDownload(context, workId, resourceId, device)
        GalKungalKind.FORUM -> resolveKungalForumDownload(context, workId, resourceId, device)
    }
}

private suspend fun resolveKungalHostedDownload(
    context: PlatformContext,
    workId: Long,
    resourceId: Long,
    device: GalDownloadPlatform,
): GalKungalResolved = coroutineScope {
    val resourceUrl = kungalSite.newBuilder().addPathSegments("api/v1/letmoe-resources")
        .addPathSegment(resourceId.toString()).build()
    // The public detail omits work_id; validate membership in the work's listing
    // and check its revision against the uncached resource before issuing links.
    val detail = async { readGalKungal(context, resourceUrl, AnimeSourceStage.METADATA) { it } }
    val listing = readKungalHostedResources(context, workId).singleOrNull { kungalResourceId(it) == resourceId }
    val resource = detail.await()
    val revision = resource.optString("updated_at")
    check(kungalResourceId(resource) == resourceId && listing != null && revision.isNotBlank() &&
        revision == listing.optString("updated_at") && kungalHostedTarget(listing, device) != null) {
        "一起萌资源已变更，请重新读取发行版本。"
    }
    val target = checkNotNull(kungalHostedTarget(resource, device)) { "一起萌资源未确认支持当前设备。" }
    val page = kungalHostedPage(resourceId)
    if (!canIssueKungalHostedDownload(resource)) {
        return@coroutineScope GalKungalResolved(pageUrl = page.takeIf { target.exclusive })
    }

    // This POST is called only by the explicit download action. The public API counts
    // one download and the resolved URL is not a stable release identifier.
    val downloads = resourceUrl.newBuilder().addPathSegment("downloads").build()
    readGalKungal(context, downloads, AnimeSourceStage.RESOLVE, method = "POST") { response ->
        check(response.optString("object") == "letmoe_resource_download" &&
            kungalResourceId(response, "resource_id") == resourceId) { "下载链接与所选版本不一致。" }
        val title = resource.optString("title").trim().take(120).ifBlank { "一起萌游戏本体" }
        val mirrors = response.optJSONArray("mirrors")?.objects().orEmpty()
        val file = mirrors.firstNotNullOfOrNull { mirror ->
            if (mirror.optString("object") != "letmoe_mirror" || !mirror.optBoolean("is_hosted")) return@firstNotNullOfOrNull null
            val url = publicKungalUrl(mirror.optString("url")) ?: return@firstNotNullOfOrNull null
            val item = kungalDirectDownload(resourceId, GalKungalKind.HOSTED, title, target, url)
                ?: return@firstNotNullOfOrNull null
            GalKungalResolved(download = item, archivePassword = mirror.optString("archive_password").takeIf(String::isNotBlank))
        }
        if (file != null) return@readGalKungal file
        val composites = response.optJSONArray("composites")?.objects().orEmpty()
        val safePage = target.exclusive && mirrors.isNotEmpty() && mirrors.all { mirror ->
            publicKungalUrl(mirror.optString("url"))?.let(target::acceptsLink) == true
        } && composites.all { composite ->
            target.acceptsName(composite.optString("filename")) &&
                publicKungalUrl(composite.optString("url"))?.let(target::acceptsLink) == true
        }
        GalKungalResolved(pageUrl = page.takeIf { safePage })
    }
}

private suspend fun resolveKungalForumDownload(
    context: PlatformContext,
    workId: Long,
    resourceId: Long,
    device: GalDownloadPlatform,
): GalKungalResolved {
    val detail = kungalSite.newBuilder().addPathSegments("api/v1/galgame-resources")
        .addPathSegment(resourceId.toString()).build()
    val page = kungalForumPage(resourceId)
    val resource = readGalKungal(context, detail, AnimeSourceStage.METADATA) { it }
    check(kungalResourceId(resource) == resourceId) { "下载链接与所选版本不一致。" }
    val target = checkNotNull(kungalForumTarget(resource, workId, device)) {
        "鲲站资源未确认属于所选作品并支持当前设备。"
    }

    val title = resource.optString("title").trim().take(120).ifBlank { "鲲站游戏本体" }
    val downloads = detail.newBuilder().addPathSegment("downloads").build()
    // The forum counts one download when issuing these links. Keep link discovery
    // out of the release listing and keep share and archive codes separate.
    return readGalKungal(context, downloads, AnimeSourceStage.RESOLVE, method = "POST") { response ->
        require(response.optString("object") == "galgame_resource_download") { "鲲站未返回可识别的下载信息。" }
        val expired = kungalTokens(response, "expired_download_urls").map(String::trim).toSet()
        val urls = kungalTokens(response, "download_urls").map(String::trim)
        val files = urls.filterNot { it in expired }.mapNotNull(::publicKungalUrl).filter(target::acceptsLink).distinct()
        val direct = files.firstNotNullOfOrNull { kungalDirectDownload(resourceId, GalKungalKind.FORUM, title, target, it) }
        // Forum codes apply to the entire row. Carry them only if every link
        // can be attributed to its single supported platform.
        val safePage = target.exclusive && urls.isNotEmpty() &&
            urls.all { publicKungalUrl(it)?.let(target::acceptsLink) == true }
        val safeCodes = safePage && files.isNotEmpty()
        GalKungalResolved(
            download = direct,
            pageUrl = page.takeIf { safePage },
            links = files.map { GalKungalLink(kungalLinkLabel(it.host), it.toString()) },
            extractionCode = response.optString("extraction_code").takeIf { safeCodes && it.isNotBlank() },
            archivePassword = response.optString("archive_password").takeIf { safeCodes && it.isNotBlank() },
        )
    }
}

private fun kungalForumPage(resourceId: Long): String =
    kungalSite.newBuilder().addPathSegments("galgame/resource").addPathSegment(resourceId.toString()).build().toString()

private fun kungalHostedPage(resourceId: Long): String =
    letmoeSite.newBuilder().addPathSegment("resource").addPathSegment(resourceId.toString()).build().toString()

private fun kungalLinkLabel(host: String): String = when (host) {
    "pan.baidu.com" -> "百度网盘"
    "pan.quark.cn" -> "夸克网盘"
    "www.123pan.com", "123pan.com", "www.123865.com" -> "123 云盘"
    "dl.imoe.uk" -> "一起萌文件"
    "github.com" -> "GitHub"
    else -> host
}

private fun kungalDirectDownload(
    resourceId: Long,
    kind: GalKungalKind,
    title: String,
    target: KungalResourceTarget,
    url: HttpUrl,
): GalDirectDownload? {
    val path = url.pathSegments
    val trustedFileRoute = url.host == "dl.imoe.uk" ||
        kind == GalKungalKind.FORUM && url.host == "github.com" &&
        path.size == 6 && path.subList(2, 4) == listOf("releases", "download")
    if (!trustedFileRoute || !target.acceptsLink(url)) return null
    val name = kungalUrlName(url) ?: return null
    return GalDirectDownload(title, url.toString(), name, target.platform, keyHint = kungalKey(resourceId, kind))
        .takeIf(GalDirectDownload::isUsable)
}

private fun kungalUrlName(url: HttpUrl): String? = url.pathSegments.lastOrNull()?.let { segment ->
    runCatching { segment.decodeURLPart() }.getOrNull()
}?.takeIf { name ->
    name.length in 1..160 && name != "." && name != ".." &&
        name.none { char -> char.isISOControl() || char in "/\\:*?\"<>|" }
}

private fun kungalResourceId(resource: JSONObject, field: String = "id"): Long? {
    val raw = resource.optString(field)
    return raw.toLongOrNull()?.takeIf { it > 0 && it.toString() == raw }
}

private fun kungalTokens(entry: JSONObject, key: String): Set<String> {
    val values = entry.optJSONArray(key) ?: return emptySet()
    return (0 until values.length()).map { values.optString(it) }.toSet()
}

private val kungalUrlFileNames = setOf("file", "name", "filename", "response-content-disposition")

private data class KungalResourceTarget(val platform: GalDownloadPlatform, val exclusive: Boolean) {
    fun acceptsName(name: String): Boolean = platform.acceptsGalResourceName(name) &&
        when (name.substringAfterLast('.', "").lowercase()) {
            "ipa", "dmg", "pkg", "deb", "rpm", "appimage" -> false
            "xapk", "apks", "aab" -> platform == GalDownloadPlatform.ANDROID
            "msix", "msixbundle", "appx", "appxbundle" -> platform == GalDownloadPlatform.WINDOWS
            else -> true
        }

    fun acceptsLink(url: HttpUrl): Boolean {
        val name = kungalUrlName(url) ?: return false
        if (!acceptsName(name)) return false
        if (url.queryParameterNames.any { key ->
                key.lowercase() in kungalUrlFileNames && !acceptsName(url.queryParameter(key).orEmpty())
            }) return false
        return exclusive || (galNamedResourcePlatform(name) == platform && platform.canDownloadGalFile(name))
    }
}

private fun kungalResourceTarget(
    device: GalDownloadPlatform,
    platforms: Set<String>,
    runtimes: Set<String>,
): KungalResourceTarget? {
    if (device.kungalPlatformKey !in platforms) return null
    val native = "native-${device.kungalPlatformKey}"
    if (runtimes.isNotEmpty() && native !in runtimes &&
        !(device == GalDownloadPlatform.ANDROID && runtimes == setOf("renpy-android"))) return null
    return KungalResourceTarget(device, exclusive = platforms.size == 1 && runtimes.all { it == native })
}

private fun kungalHostedTarget(resource: JSONObject, device: GalDownloadPlatform): KungalResourceTarget? {
    if (resource.optString("object") != "letmoe_resource" || resource.optString("letmoe_type") != "game") return null
    return kungalResourceTarget(device, kungalTokens(resource, "platforms"), kungalTokens(resource, "runtimes"))
}

private fun canIssueKungalHostedDownload(resource: JSONObject): Boolean =
    resource.optBoolean("has_direct_download") && "direct" in kungalTokens(resource, "providers")

private fun kungalForumTarget(resource: JSONObject, workId: Long, device: GalDownloadPlatform): KungalResourceTarget? {
    val work = resource.optJSONObject("work") ?: return null
    if (resource.optString("object") != "galgame_resource" || resource.optString("resource_type") != "game" ||
        resource.optString("state") != "valid" || kungalResourceId(work) != workId || work.optBoolean("is_nsfw", true)) return null
    return kungalResourceTarget(device, kungalTokens(resource, "resource_platforms"), kungalTokens(resource, "resource_runtimes"))
}

private fun publicKungalUrl(raw: String): HttpUrl? = raw.takeIf { it.length in 1..2048 }?.let {
    runCatching { animePublicUrl(it) }.getOrNull()?.takeIf { url -> url.port == 443 }
}

internal suspend fun <T> readGalKungal(
    context: PlatformContext,
    url: HttpUrl,
    stage: AnimeSourceStage,
    method: String = "GET",
    parse: (JSONObject) -> T,
): T {
    require(url.isHttps && url.port == 443 && url.host == kungalSite.host)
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
