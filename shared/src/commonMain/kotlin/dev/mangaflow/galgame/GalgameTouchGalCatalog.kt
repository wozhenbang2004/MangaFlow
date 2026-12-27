package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.text
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.deleteSecret
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.writeSecret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val touchGalSession = kotlinx.coroutines.flow.MutableStateFlow(Any())
private val touchGalCredentials = Mutex()
internal val touchGalSessionChanges: kotlinx.coroutines.flow.StateFlow<Any> get() = touchGalSession

private const val TOUCHGAL_SOURCE = "galgame-touchgal"
private const val TOUCHGAL_SECRET = "galgame_touchgal_api_token_v1"
internal const val TOUCHGAL_DEVELOPER_PAGE = "https://developer.touchgal.com/"
private val touchGalSite = animePublicUrl("https://www.touchgal.ink/")
private val touchGalApi = animePublicUrl("https://developer.touchgal.com/api/v1/games")
private val touchGalId = Regex("[A-Za-z0-9]{8}")
private val touchGalResourceId = Regex("[1-9][0-9]{0,18}")
private val touchGalDate = Regex("[0-9]{4}(?:-[0-9]{2}(?:-[0-9]{2})?)?")
private val touchGalSize = Regex("[0-9]+(?:[.,][0-9]+)?\\s*(?:[kmgt]i?b|b|字节)", RegexOption.IGNORE_CASE)
private val touchGalTokenPattern = Regex("tgal_live_[-A-Za-z0-9._~+/]{1,480}=*")

internal fun isGalTouchGalToken(value: String): Boolean = value.length in 11..500 && touchGalTokenPattern.matches(value)

internal suspend fun hasGalTouchGalToken(context: PlatformContext): Boolean = readGalTouchGalToken(context) != null

internal suspend fun saveGalTouchGalToken(context: PlatformContext, token: String) {
    require(isGalTouchGalToken(token)) { "请输入有效格式的 TouchGal API Token。" }
    withContext(Dispatchers.IO) {
        touchGalCredentials.withLock {
            writeSecret(context, TOUCHGAL_SECRET, token)
            touchGalSession.value = Any()
        }
    }
}

internal suspend fun clearGalTouchGalToken(context: PlatformContext) = withContext(Dispatchers.IO) {
    touchGalCredentials.withLock {
        deleteSecret(context, TOUCHGAL_SECRET)
        touchGalSession.value = Any()
    }
}

private suspend fun readGalTouchGalToken(context: PlatformContext, owner: Any? = null): String? = withContext(Dispatchers.IO) {
    touchGalCredentials.withLock {
        if (owner != null && owner !== touchGalSession.value) return@withLock null
        readSecret(context, TOUCHGAL_SECRET)?.takeIf(::isGalTouchGalToken)
    }
}

// Public business endpoints documented by developer.touchgal.com; empty queries have no catalog endpoint.
internal suspend fun browseGalTouchGal(context: PlatformContext, query: String, owner: Any): List<GalOnlineGame> {
    val keyword = query.trim()
    val letters = keyword.count { it.code !in 0xdc00..0xdfff }
    if (letters !in 3..100) return emptyList()
    val url = touchGalApi.newBuilder().addPathSegment("search").addQueryParameter("keyword", keyword)
        .addQueryParameter("limit", "24").addQueryParameter("allowNsfw", "false").build()
    val data = readTouchGal(context, url, AnimeSourceStage.SEARCH, owner)
    val rows = data.optJSONArray("items") ?: error("TouchGal 没有返回搜索列表。")
    return withContext(Dispatchers.Default) {
        rows.objects().mapNotNull(::touchGalGame).distinctBy(GalOnlineGame::key).take(24)
    }
}

internal suspend fun readGalTouchGalDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame? {
    val id = touchGalWorkId(game) ?: return null
    val url = touchGalApi.newBuilder().addPathSegment(id).addQueryParameter("allowNsfw", "false").build()
    val data = readTouchGal(context, url, AnimeSourceStage.METADATA)
    check(data.optString("uniqueId") == id && galTouchGalPageId(data.text("touchgalUrl")) == id) {
        "TouchGal 返回了其他作品的资料。"
    }
    return withContext(Dispatchers.Default) {
        val updated = touchGalGame(data) ?: return@withContext null
        val image = data.text("bannerUrl").takeIf { it.length in 1..2048 }
            ?.let { runCatching { animePublicUrl(it).takeIf { art -> art.port == 443 }?.toString() }.getOrNull() }
        val intro = touchGalText(data.text("introduction"), 2_000).ifBlank { game.synopsis }
        val aliases = data.optJSONArray("aliases").touchGalStrings(200, 18).filter { it != updated.title }
        val platforms = data.optJSONArray("platform").touchGalStrings(48, 8)
        val languages = data.optJSONArray("language").touchGalStrings(36, 12)
        val types = data.optJSONArray("type").touchGalStrings(48, 8)
        val tags = data.optJSONArray("tags").touchGalStrings(64, 24)
        val rating = data.optJSONObject("rating")
        val score = touchGalRating(rating)
        val companyNames = data.optJSONArray("companies")?.objects().orEmpty()
            .map { it.text("name").take(100) }.filter(String::isNotEmpty).distinct().take(12)

        updated.copy(
            cover = image ?: game.cover,
            artwork = game.artwork,
            synopsis = intro,
            platformNote = (platforms.take(3) + languages.take(3)).joinToString(" · ").ifBlank { updated.platformNote.orEmpty() },
            aliases = aliases,
            released = data.text("releaseDate").takeIf(touchGalDate::matches),
            info = GalWorkInfo(
                developer = companyNames.take(3).joinToString("、").takeIf(String::isNotEmpty),
                tags = tags,
                ratings = listOfNotNull(score),
            ),
            profile = GalWorkProfile(
                titles = listOf(GalWorkTitle(updated.title)) + aliases.map { GalWorkTitle(it, role = "别名") },
                descriptions = listOfNotNull(intro.takeIf(String::isNotEmpty)?.let { GalWorkDescription(it, source = "TouchGal") }),
                companies = companyNames.map { GalWorkCompany(it, emptyList()) },
                images = listOfNotNull(image?.let { GalWorkImage(it, GalWorkImageKind.COVER, source = "TouchGal") }),
                tags = tags.map { GalWorkTag(it) },
                facts = listOfNotNull(
                    touchGalFact("作品类型", types), touchGalFact("平台", platforms), touchGalFact("语言", languages),
                    touchGalFact("推荐度", touchGalRecommendations(rating)),
                ),
                scores = listOfNotNull(score?.let { GalWorkScore(it.source, it.value, it.scale, it.votes) }),
            ),
        )
    }
}

internal suspend fun loadGalTouchGalReleases(context: PlatformContext, game: GalOnlineGame): List<GalOnlineRelease> =
    loadTouchGalReleases(context, game, TouchGalReleaseKind.GAME)

internal suspend fun loadGalTouchGalPatchReleases(context: PlatformContext, game: GalOnlineGame): List<GalOnlineRelease> =
    loadTouchGalReleases(context, game, TouchGalReleaseKind.PATCH)

private enum class TouchGalReleaseKind(val endpoint: String, val section: String, val label: String) {
    GAME("resources", "galgame", "发行资源"),
    PATCH("patches", "patch", "补丁"),
}

private suspend fun loadTouchGalReleases(
    context: PlatformContext,
    game: GalOnlineGame,
    kind: TouchGalReleaseKind,
): List<GalOnlineRelease> {
    val id = touchGalWorkId(game) ?: return emptyList()
    val device = currentGalDownloadPlatform ?: return emptyList()
    val url = touchGalApi.newBuilder().addPathSegment(id).addPathSegment(kind.endpoint)
        .addQueryParameter("allowNsfw", "false").build()
    val data = readTouchGal(context, url, AnimeSourceStage.METADATA)
    val rows = data.optJSONArray("items") ?: error("TouchGal 没有返回${kind.label}列表。")
    return withContext(Dispatchers.Default) {
        rows.objects().mapNotNull { row ->
            // Its public resource API only exposes title, description, categories, sizes and the resource page.
            // A work's supported platforms do not describe the files in a particular resource or patch.
            val name = row.text("name").takeIf { it.length in 1..512 } ?: return@mapNotNull null
            if (galNamedResourcePlatform(name) != device) return@mapNotNull null
            val page = touchGalResourcePage(row.text("deepLink"), id, kind.section) ?: return@mapNotNull null
            val resourceId = page.queryParameter("resourceId") ?: return@mapNotNull null
            val title = name.take(120)
            val sizes = row.optJSONArray("sizes").touchGalStrings(30, 3).filter(touchGalSize::matches)
            GalOnlineRelease((listOf(title) + sizes).joinToString(" · "), page.toString(), platforms = setOf(device), edition = GalWorkEdition(
                id = "touchgal-${kind.section}:$id:$resourceId", title = title,
                released = row.text("publishTime").substringBefore('T').takeIf(touchGalDate::matches),
                platforms = listOf(device.title),
                kind = kind.label,
                notes = sizes,
            ))
        }.distinctBy(GalOnlineRelease::url).take(24)
    }
}

internal fun galTouchGalPageId(url: String): String? {
    val parsed = url.toHttpUrlOrNull()?.takeIf { it.query == null } ?: return null
    return touchGalPageId(parsed)
}

private fun touchGalWorkId(game: GalOnlineGame): String? = galTouchGalPageId(game.pageUrl)
    ?.takeIf { game.source == GalSource.TOUCHGAL && game.key == "touchgal:$it" }

private fun touchGalPageId(page: HttpUrl): String? {
    if (!page.isHttps || page.port != 443 || page.host !in setOf("www.touchgal.ink", "touchgal.ink") ||
        page.username.isNotEmpty() || page.password.isNotEmpty() || page.fragment != null) return null
    return page.pathSegments.dropLastWhile(String::isEmpty).singleOrNull()?.takeIf(touchGalId::matches)
}

private fun touchGalResourcePage(raw: String, workId: String, section: String): HttpUrl? {
    val page = raw.toHttpUrlOrNull()?.takeIf { touchGalPageId(it) == workId } ?: return null
    if (page.querySize != 3 || page.queryParameterNames != setOf("tab", "resourceId", "resourceSection") ||
        page.queryParameter("tab") != "resources" || page.queryParameter("resourceSection") != section) return null
    val resourceId = page.queryParameter("resourceId")?.takeIf(touchGalResourceId::matches) ?: return null
    return touchGalSite.newBuilder().addPathSegment(workId).addQueryParameter("tab", "resources")
        .addQueryParameter("resourceId", resourceId).addQueryParameter("resourceSection", section).build()
}

private fun touchGalGame(row: JSONObject): GalOnlineGame? {
    if (row.text("contentLimit").equals("nsfw", ignoreCase = true)) return null
    val id = row.optString("uniqueId").takeIf(touchGalId::matches) ?: return null
    val title = row.text("name").take(200).takeIf(String::isNotEmpty) ?: return null
    return GalOnlineGame("touchgal:$id", GalSource.TOUCHGAL, title,
        touchGalSite.newBuilder().addPathSegment(id).build().toString(), platformNote = "TouchGal · 发行资源")
}

private fun touchGalRating(value: JSONObject?): GalWorkRating? {
    val rating = value ?: return null
    val average = rating.optDouble("average").takeIf { it in 1.0..10.0 } ?: return null
    val count = rating.optLong("count").takeIf { it > 0 } ?: return null
    return GalWorkRating("TouchGal", average, 10, count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
}

private fun touchGalRecommendations(value: JSONObject?): List<String> {
    val recommendation = value?.optJSONObject("recommend") ?: return emptyList()
    val labels = listOf("strongYes" to "强烈推荐", "yes" to "推荐", "neutral" to "一般", "no" to "不推荐", "strongNo" to "强烈不推荐")
    return labels.mapNotNull { (key, label) ->
        recommendation.optLong(key, -1L).takeIf { it >= 0L }?.let { "$label $it" }
    }
}

private fun touchGalFact(label: String, values: List<String>): GalWorkFact? =
    values.takeIf { it.isNotEmpty() }?.let { GalWorkFact(label, it.joinToString(" · ")) }

private fun touchGalText(raw: String, limit: Int): String = raw.take(16_384).takeIf(String::isNotEmpty)
    ?.let { Ksoup.parse(it).text().take(limit) }.orEmpty()

internal class GalTouchGalAccessDenied(message: String) : IllegalStateException(message)

private suspend fun readTouchGal(
    context: PlatformContext, url: HttpUrl, stage: AnimeSourceStage, owner: Any = touchGalSession.value,
): JSONObject {
    val token = readGalTouchGalToken(context, owner) ?: throw GalTouchGalAccessDenied("请先在来源设置中保存 TouchGal API Token。")
    return withGalCatalogHttp(context, TOUCHGAL_SOURCE) { http ->
        val response = try {
            http.json(url, stage, token = token, sameOriginRedirects = true)
        } catch (failure: AnimeSourceException) {
            when (failure.httpStatus) {
                401 -> throw GalTouchGalAccessDenied("TouchGal API Token 无效、已被撤销或所属应用不可用。")
                403 -> throw GalTouchGalAccessDenied("TouchGal 拒绝了当前应用的访问。")
                else -> throw failure
            }
        }
        check(readGalTouchGalToken(context, owner) == token) { "TouchGal 凭据已更新，请重新加载。" }
        check(response.optBoolean("success")) { "TouchGal 没有返回有效数据。" }
        response.optJSONObject("data") ?: error("TouchGal 没有返回有效数据。")
    }
}

private fun JSONArray?.touchGalStrings(maxLength: Int, limit: Int): List<String> = if (this == null) emptyList() else
    (0 until length()).map { optString(it).trim().take(maxLength) }.filter(String::isNotEmpty).distinct().take(limit)
