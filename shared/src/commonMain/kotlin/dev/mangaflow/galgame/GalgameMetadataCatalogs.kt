package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.text
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.SourceHttp
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.MediaType.Companion.toMediaType
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody.Companion.toRequestBody
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

private const val CATALOG_PAGE_LIMIT = 24
private const val MAX_CATALOG_BYTES = 1024L * 1024L
private const val CATALOG_USER_AGENT = "MangaFlow/1.0 (+https://github.com/wozhenbang2004/MangaFlow)"
private const val VNDB_SUMMARY_FIELDS = "title,alttitle,titles{lang,title,latin},aliases,released,description,platforms," +
    "rating,votecount,image{url,sexual,violence,votecount}"
private const val VNDB_DETAIL_FIELDS = VNDB_SUMMARY_FIELDS + ",developers{name,original}," +
    "tags{name,category,spoiler,lie,rating},staff{role,name,original},va.staff.name,va.staff.original," +
    "screenshots{url,sexual,violence,votecount}"
private val vndbSearchUrl = animePublicUrl("https://api.vndb.org/kana/vn")
private val ymgalSite = animePublicUrl("https://www.ymgal.games/")
private val vndbIdPattern = Regex("v[1-9][0-9]{0,11}")
private val ymgalIdPattern = Regex("ga[1-9][0-9]{0,17}", RegexOption.IGNORE_CASE)
private val releaseDatePattern = Regex("[0-9]{4}(?:-(?:0[1-9]|1[0-2])(?:-(?:0[1-9]|[12][0-9]|3[01]))?)?")
private val vndbSpoiler = Regex("\\[spoiler\\][\\s\\S]*?(?:\\[/spoiler\\]|$)", RegexOption.IGNORE_CASE)
private val vndbMarkup = Regex("\\[/?(?:url|quote|raw|code|b|i|u|s)(?:=[^\\]\\r\\n]*)?]", RegexOption.IGNORE_CASE)
private val vndbCatalog = GalMetadataCatalogNetwork("galgame-vndb", "VNDB", minGapMillis = 1_600L)
private val ymgalCatalog = GalMetadataCatalogNetwork("galgame-ymgal", "月幕 Galgame", minGapMillis = 850L)

internal fun galVndbWorkPage(raw: String): String? = vndbIdFromPage(raw)?.let { "https://vndb.org/$it" }

private fun vndbIdFromPage(raw: String): String? = raw.toCatalogUrl()?.takeIf { it.host == "vndb.org" }
    ?.encodedPath?.removePrefix("/")?.removeSuffix("/")?.takeIf(vndbIdPattern::matches)

private fun ymgalIdFromPage(raw: String): String? = raw.toCatalogUrl()?.takeIf { it.host in setOf("www.ymgal.games", "ymgal.games") }
    ?.encodedPath?.removePrefix("/")?.removeSuffix("/")?.takeIf(ymgalIdPattern::matches)?.drop(2)

internal fun galYmgalWorkPage(raw: String): String? = ymgalIdFromPage(raw)?.let { "https://www.ymgal.games/GA$it" }

// VNDB Kana's public visual novel query: https://api.vndb.org/kana#post-vn
internal suspend fun browseGalVndb(context: PlatformContext, query: String): List<GalOnlineGame> =
    queryGalVndb(context, query, includeDetail = false)

internal suspend fun loadGalVndbDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame {
    require(game.source == GalSource.VNDB)
    val id = requireNotNull(vndbIdFromPage(game.pageUrl)) { "VNDB 作品地址无效。" }
    val fresh = queryGalVndb(context, id, includeDetail = true).singleOrNull() ?: error("VNDB 未返回这部作品的资料。")
    return fresh.copy(key = game.key, aliases = catalogAliases(fresh.title, game.aliases + fresh.aliases))
}

private suspend fun queryGalVndb(context: PlatformContext, query: String, includeDetail: Boolean): List<GalOnlineGame> {
    val term = query.trim().take(160)
    val id = term.lowercase().takeIf(vndbIdPattern::matches) ?: vndbIdFromPage(term)
    val filter = when {
        id != null -> JSONArray(listOf("id", "=", id))
        term.isNotEmpty() -> JSONArray(listOf("search", "~", term))
        else -> JSONArray(listOf("votecount", ">", 0))
    }
    val payload = JSONObject().put("filters", filter)
        .put("fields", if (includeDetail) VNDB_DETAIL_FIELDS else VNDB_SUMMARY_FIELDS)
        .put("results", if (id == null) CATALOG_PAGE_LIMIT else 1)
        .put("sort", if (term.isEmpty()) "votecount" else if (id == null) "searchrank" else "id")
        .put("reverse", term.isEmpty())
    return vndbCatalog.read(context) { route ->
        val request = metadataRequest(vndbSearchUrl)
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        val body = vndbCatalog.http.request(request, "VNDB 查询", pinnedRoute = route, maximumBytes = MAX_CATALOG_BYTES).text
        withContext(Dispatchers.Default) {
            val entries = JSONObject(body).optJSONArray("results") ?: error("VNDB 没有返回作品列表。")
            entries.objects().mapNotNull(::vndbGame).filter { id == null || it.vndbId == id }.distinctBy(GalOnlineGame::key)
        }
    }
}

private fun vndbGame(entry: JSONObject): GalOnlineGame? {
    val id = entry.text("id").takeIf(vndbIdPattern::matches) ?: return null
    val names = entry.optJSONArray("titles")?.objects().orEmpty()
    val chinese = names.firstOrNull {
        it.text("lang").lowercase() in setOf("zh-hans", "zh-cn", "zh") && it.text("title").isNotEmpty()
    } ?: names.firstOrNull { it.text("lang").startsWith("zh", ignoreCase = true) && it.text("title").isNotEmpty() }
    val title = (chinese?.text("title") ?: entry.text("title", "alttitle")).take(200).takeIf(String::isNotBlank) ?: return null
    val aliases = catalogAliases(title, listOf(entry.text("title"), entry.text("alttitle")) +
        names.flatMap { listOf(it.text("title"), it.text("latin")) } + entry.optJSONArray("aliases").strings())
    val platforms = entry.optJSONArray("platforms").strings().mapNotNull { code ->
        when (code) {
            "win" -> "Windows"
            "and" -> "Android"
            "ios" -> "iOS"
            "mac" -> "macOS"
            "lin" -> "Linux"
            "web" -> "网页版"
            "swi" -> "Switch"
            else -> null
        }
    }.take(4).joinToString(" / ").takeIf(String::isNotEmpty)
    return GalOnlineGame(
        key = "vndb:$id",
        source = GalSource.VNDB,
        title = title,
        pageUrl = "https://vndb.org/$id",
        cover = entry.optJSONObject("image")?.let(::vndbPublicArtwork),
        synopsis = entry.text("description").take(6_000).replace(vndbSpoiler, "").replace(vndbMarkup, "").trim().take(1_500),
        platformNote = platforms,
        aliases = aliases,
        vndbId = id,
        released = entry.text("released").takeIf(releaseDatePattern::matches),
        info = vndbWorkInfo(entry),
    )
}

private fun vndbPublicArtwork(image: JSONObject): String? = image.takeIf {
    it.optInt("votecount") > 0 && it.optDouble("sexual") in 0.0..<1.0 && it.optDouble("violence") in 0.0..<1.0
}?.text("url")?.toCatalogUrl()?.takeIf { it.host in setOf("t.vndb.org", "s.vndb.org") }?.toString()

private fun vndbWorkInfo(entry: JSONObject): GalWorkInfo {
    val developers = entry.optJSONArray("developers")?.objects().orEmpty().asSequence()
        .map { it.text("original", "name").take(80) }.filter(String::isNotEmpty).distinct().take(4).toList()
    val tags = entry.optJSONArray("tags")?.objects().orEmpty().asSequence().filter {
        it.optInt("spoiler", -1) == 0 && !it.optBoolean("lie") && it.text("category") in setOf("cont", "tech")
    }.sortedByDescending { it.optDouble("rating", 0.0) }.map { it.text("name").take(80) }
        .filter(String::isNotEmpty).distinct().take(16).toList()
    val staff = entry.optJSONArray("staff")?.objects().orEmpty().mapNotNull { person ->
        val name = person.text("original", "name").take(80).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val role = when (person.text("role")) {
            "scenario" -> "剧本"
            "art" -> "原画"
            "chardesign" -> "角色设计"
            "music" -> "作曲"
            "songs" -> "演唱"
            "director" -> "导演"
            else -> return@mapNotNull null
        }
        "$role · $name"
    }
    val voices = entry.optJSONArray("va")?.objects().orEmpty().mapNotNull { actor ->
        actor.optJSONObject("staff")?.text("original", "name")?.take(80)?.takeIf(String::isNotEmpty)?.let { "声优 · $it" }
    }
    val votes = entry.optInt("votecount")
    val rating = entry.optDouble("rating").takeIf { it in 10.0..100.0 && votes > 0 }
    return GalWorkInfo(
        developer = developers.joinToString(" / ").takeIf(String::isNotEmpty),
        tags = tags,
        credits = (staff.distinct().take(12) + voices.distinct().take(12)),
        screenshots = entry.optJSONArray("screenshots")?.objects().orEmpty().asSequence()
            .mapNotNull(::vndbPublicArtwork).distinct().take(12).toList(),
        ratings = listOfNotNull(rating?.let { GalWorkRating("VNDB", it, 100, votes) }),
    )
}

// 月幕 Galgame public game archives v1: https://www.ymgal.games/developer
internal suspend fun browseGalYmgal(context: PlatformContext, query: String): List<GalOnlineGame> {
    val term = query.trim().take(95)
    val id = term.takeIf(ymgalIdPattern::matches)?.drop(2) ?: ymgalIdFromPage(term)
    val searching = term.isNotEmpty()
    return ymgalCatalog.read(context) { route ->
        if (id != null) {
            return@read listOfNotNull(requestYmgalGame(route, id)?.let(::ymgalGame))
        }
        val url = ymgalSite.newBuilder().apply {
            if (searching) {
                addPathSegments("open/archive/search-game")
                addQueryParameter("mode", "list")
                addQueryParameter("keyword", term)
                addQueryParameter("pageNum", "1")
                addQueryParameter("pageSize", "20")
            } else {
                val today = Instant.fromEpochMilliseconds(wallTimeMillis()).toLocalDateTime(TimeZone.of("Asia/Shanghai")).date
                addPathSegments("open/archive/game")
                addQueryParameter("releaseStartDate", today.minus(35, DateTimeUnit.DAY).toString())
                addQueryParameter("releaseEndDate", today.plus(7, DateTimeUnit.DAY).toString())
            }
        }.build()
        val response = requestYmgalData(route, url)
        withContext(Dispatchers.Default) {
            val entries = (if (searching) (response as? JSONObject)?.optJSONArray("result") else response as? JSONArray)
                ?: error("月幕 Galgame 没有返回作品列表。")
            val games = entries.objects().mapNotNull(::ymgalGame).distinctBy(GalOnlineGame::key)
            (if (searching) games else games.sortedByDescending { it.released }).take(CATALOG_PAGE_LIMIT)
        }
    }
}

internal suspend fun loadGalYmgalDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame {
    require(game.source == GalSource.YMGAL)
    val id = requireNotNull(ymgalIdFromPage(game.pageUrl)) { "月幕 Galgame 作品地址无效。" }
    return ymgalCatalog.read(context) { route ->
        val fresh = requestYmgalGame(route, id)?.let(::ymgalGame) ?: error("月幕 Galgame 作品资料暂不可用。")
        fresh.copy(
            key = game.key,
            aliases = catalogAliases(fresh.title, game.aliases + fresh.aliases),
            info = fresh.info.copy(developer = fresh.info.developer ?: game.info.developer),
        )
    }
}

private suspend fun requestYmgalGame(route: DownloadRouteSnapshot, id: String): JSONObject? {
    val url = ymgalSite.newBuilder().addPathSegments("open/archive").addQueryParameter("gid", id).build()
    val data = requestYmgalData(route, url) as? JSONObject ?: error("月幕 Galgame 没有返回作品资料。")
    return data.optJSONObject("game")?.takeIf { it.text("gid") == id }
}

private fun ymgalGame(entry: JSONObject): GalOnlineGame? {
    val id = entry.text("gid", "id").takeIf { it.toLongOrNull()?.let { number -> number > 0 } == true && "ga$it".matches(ymgalIdPattern) }
        ?: return null
    val title = entry.text("chineseName", "name").take(200).takeIf(String::isNotBlank) ?: return null
    val developer = entry.text("orgName").take(80).takeIf(String::isNotEmpty)
    // The search summary has no age classification. Only show artwork marked unrestricted.
    val cover = entry.text("mainImg").toCatalogUrl()?.takeIf { url ->
        !entry.optBoolean("restricted", true) && url.host == "store.ymgal.games"
    }?.toString()
    val links = entry.optJSONArray("website")?.objects().orEmpty()
    val vndb = links.firstNotNullOfOrNull { link ->
        link.text("link").let(::vndbIdFromPage).takeIf {
            link.text("title").lowercase() in setOf("vndb", "visual novel database")
        }
    }
    val bangumi = links.firstNotNullOfOrNull { link ->
        val url = link.text("link").toCatalogUrl() ?: return@firstNotNullOfOrNull null
        url.encodedPath.removeSuffix("/").removePrefix("/subject/").toIntOrNull()?.takeIf {
            it > 0 && url.encodedPath.startsWith("/subject/") && url.host in setOf("bgm.tv", "bangumi.tv", "chii.in") &&
                link.text("title").lowercase() in setOf("bangumi", "番组计划", "bangumi 番组计划")
        }
    }
    return GalOnlineGame(
        key = "ymgal:$id",
        source = GalSource.YMGAL,
        title = title,
        pageUrl = "https://www.ymgal.games/GA$id",
        cover = cover,
        synopsis = Ksoup.parse(entry.text("introduction").take(8_000)).text().take(1_500),
        platformNote = "有中文版".takeIf { entry.optBoolean("haveChinese") },
        aliases = catalogAliases(title, listOf(entry.text("name")) + entry.optJSONArray("extensionName")?.objects().orEmpty().map { it.text("name") }),
        vndbId = vndb,
        bangumiId = bangumi,
        released = entry.text("releaseDate").takeIf(releaseDatePattern::matches),
        info = GalWorkInfo(
            developer = developer,
            tags = listOfNotNull(entry.text("typeDesc").take(80).takeIf(String::isNotEmpty)),
            credits = entry.optJSONArray("staff")?.objects().orEmpty().mapNotNull { person ->
                val role = person.text("jobName").take(36).takeIf(String::isNotEmpty) ?: return@mapNotNull null
                val name = person.text("empName").take(80).takeIf(String::isNotEmpty) ?: return@mapNotNull null
                "$role · $name"
            }.distinct().take(24),
        ),
    )
}

// Read/written only under ymgalCatalog's request mutex. Never persisted or logged.
private class YmgalToken(val value: String, val expiresAt: Long, val route: DownloadRouteSnapshot)
private var ymgalToken: YmgalToken? = null

private suspend fun requestYmgalData(route: DownloadRouteSnapshot, url: HttpUrl): Any? {
    suspend fun request(token: YmgalToken): JSONObject {
        val headers = metadataRequest(url).header("version", "1").header("Authorization", "Bearer ${token.value}").build()
        val body = ymgalCatalog.http.request(headers, "月幕 Galgame 查询", pinnedRoute = route, maximumBytes = MAX_CATALOG_BYTES).text
        return withContext(Dispatchers.Default) { JSONObject(body) }
    }
    val token = ymgalAccessToken(route)
    val first = try {
        request(token)
    } catch (failure: SourceException) {
        if (failure.httpStatus != 401) throw failure
        null
    }
    val response = if (first == null || first.optInt("code", -1) == 401) {
        ymgalToken = null
        request(ymgalAccessToken(route))
    } else first

    val code = response.optInt("code", -1)
    if (code == 429) {
        ymgalCatalog.http.rememberPause(url, 60L)
        error("月幕 Galgame 请求过于频繁，请稍后重试。")
    }
    check(response.optBoolean("success") && code == 0) { "月幕 Galgame 未能返回资料。" }
    return response.opt("data")
}

private suspend fun ymgalAccessToken(route: DownloadRouteSnapshot): YmgalToken {
    ymgalToken?.takeIf { it.route == route && it.expiresAt > monotonicTimeMillis() }?.let { return it }
    // This is the anonymous public client published in the API reference.
    val url = ymgalSite.newBuilder().addPathSegments("oauth/token")
        .addQueryParameter("grant_type", "client_credentials")
        .addQueryParameter("client_id", "ymgal")
        .addQueryParameter("client_secret", "luna0327")
        .addQueryParameter("scope", "public").build()
    val request = metadataRequest(url).build()
    val payload = ymgalCatalog.http.request(request, "月幕 Galgame 公共访问", pinnedRoute = route, maximumBytes = 32L * 1024L).text
    val response = withContext(Dispatchers.Default) { JSONObject(payload) }
    val token = response.text("access_token").takeIf { it.length in 1..1024 && it.all { char -> char.code in 33..126 } }
        ?: error("月幕 Galgame 公共访问暂不可用。")
    val ttl = response.optLong("expires_in").coerceIn(0, 3_600)
    check(ttl > 0 && response.text("token_type").equals("Bearer", ignoreCase = true)) { "月幕 Galgame 公共访问已失效。" }
    return YmgalToken(token, monotonicTimeMillis() + (ttl - 15L).coerceAtLeast(0L) * 1_000L, route).also { ymgalToken = it }
}

private fun metadataRequest(url: HttpUrl) = Request.Builder().url(url)
    .header("Accept", "application/json;charset=utf-8")
    .header("User-Agent", CATALOG_USER_AGENT)

internal class GalMetadataCatalogNetwork(private val sourceId: String, private val owner: String, private val minGapMillis: Long) {
    val http = SourceHttp(sourceId = sourceId)
    private val requestLock = Mutex()
    private var nextRequestAt = 0L

    suspend fun <T : Any> read(context: PlatformContext, block: suspend (DownloadRouteSnapshot) -> T): T {
        val routing = DownloadRoutingStore.get(context)
        val route = routing.sourceSnapshot(sourceId)
        return withTimeoutOrNull(15_000L) {
            requestLock.withLock {
                delay((nextRequestAt - monotonicTimeMillis()).coerceAtLeast(0L))
                check(routing.sourceSnapshot(sourceId) == route) { "网络线路已变更，请重新加载 $owner。" }
                nextRequestAt = monotonicTimeMillis() + minGapMillis
                block(route).also {
                    check(routing.sourceSnapshot(sourceId) == route) { "网络线路已变更，请重新加载 $owner。" }
                }
            }
        } ?: error("$owner 连接超时，请稍后重试。")
    }
}

private fun String.toCatalogUrl(): HttpUrl? = takeIf { length in 1..2_048 }?.toHttpUrlOrNull()?.takeIf {
    it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty()
}

private fun JSONArray?.strings(): List<String> = (0 until (this?.length() ?: 0)).mapNotNull { opt ->
    this?.opt(opt) as? String
}

private fun catalogAliases(title: String, names: List<String>): List<String> = names.asSequence().map { it.trim().take(200) }
    .filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }.distinctBy(String::lowercase).take(24).toList()
