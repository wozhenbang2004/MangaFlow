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
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val TOUCHGAL_SOURCE = "galgame-touchgal"
internal const val TOUCHGAL_DEVELOPER_PAGE = "https://developer.touchgal.com/"
private val touchGalSite = animePublicUrl("https://www.touchgal.ink/")
private val touchGalApi = animePublicUrl("https://developer.touchgal.com/api/v1/games")
private val touchGalId = Regex("[A-Za-z0-9]{8}")
private val touchGalResourceId = Regex("[1-9][0-9]{0,18}")
private val touchGalDate = Regex("[0-9]{4}(?:-[0-9]{2}(?:-[0-9]{2})?)?")
private val touchGalSize = Regex("[0-9]+(?:[.,][0-9]+)?\\s*(?:[kmgt]i?b|b|字节)", RegexOption.IGNORE_CASE)
private val touchGalTokenPattern = Regex("tgal_live_[-A-Za-z0-9._~+/]{1,480}=*")

internal fun isGalTouchGalToken(value: String): Boolean = value.length in 11..500 && touchGalTokenPattern.matches(value)

// Public business endpoints documented by developer.touchgal.com; empty queries have no catalog endpoint.
internal suspend fun browseGalTouchGal(context: PlatformContext, query: String, owner: Any): List<GalOnlineGame> {
    val keyword = query.trim()
    val letters = keyword.count { it.code !in 0xdc00..0xdfff }
    if (letters !in 3..100) return emptyList()
    val url = touchGalApi.newBuilder().addPathSegment("search").addQueryParameter("keyword", keyword)
        .addQueryParameter("limit", "24").addQueryParameter("allowNsfw", "false").build()
    return readTouchGal(context, url, AnimeSourceStage.SEARCH, owner) { data ->
        val rows = data.optJSONArray("items") ?: error("TouchGal 没有返回搜索列表。")
        rows.objects().mapNotNull(::touchGalGame).distinctBy(GalOnlineGame::key).take(24)
    }
}

internal suspend fun readGalTouchGalDetail(context: PlatformContext, game: GalOnlineGame, owner: Any): GalOnlineGame? {
    val id = touchGalWorkId(game) ?: return null
    val url = touchGalApi.newBuilder().addPathSegment(id).addQueryParameter("allowNsfw", "false").build()
    return readTouchGal(context, url, AnimeSourceStage.METADATA, owner) { data ->
        check(data.optString("uniqueId") == id && galTouchGalPageId(data.text("touchgalUrl")) == id) {
            "TouchGal 返回了其他作品的资料。"
        }
        val updated = checkNotNull(touchGalGame(data))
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

internal suspend fun loadGalTouchGalReleases(context: PlatformContext, game: GalOnlineGame, owner: Any): List<GalOnlineRelease> =
    loadTouchGalReleases(context, game, TouchGalReleaseKind.GAME, owner)

internal suspend fun loadGalTouchGalPatchReleases(context: PlatformContext, game: GalOnlineGame, owner: Any): List<GalOnlineRelease> =
    loadTouchGalReleases(context, game, TouchGalReleaseKind.PATCH, owner)

private enum class TouchGalReleaseKind(val endpoint: String, val section: String, val label: String) {
    GAME("resources", "galgame", "发行资源"),
    PATCH("patches", "patch", "补丁"),
}

private suspend fun loadTouchGalReleases(
    context: PlatformContext,
    game: GalOnlineGame,
    kind: TouchGalReleaseKind,
    owner: Any,
): List<GalOnlineRelease> {
    val id = touchGalWorkId(game) ?: return emptyList()
    val device = currentGalDownloadPlatform ?: return emptyList()
    val url = touchGalApi.newBuilder().addPathSegment(id).addPathSegment(kind.endpoint)
        .addQueryParameter("allowNsfw", "false").build()
    return readTouchGal(context, url, AnimeSourceStage.METADATA, owner) { data ->
        val rows = data.optJSONArray("items") ?: error("TouchGal 没有返回${kind.label}列表。")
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

private suspend fun <T : Any> readTouchGal(
    context: PlatformContext, url: HttpUrl, stage: AnimeSourceStage, owner: Any, parse: (JSONObject) -> T,
): T {
    val routing = DownloadRoutingStore.get(context)
    val route = routing.sourceSnapshot(TOUCHGAL_SOURCE)
    val request = beginTouchGalRequest(context, owner)
    var received = false
    fun currentRoute() = route == routing.sourceSnapshot(TOUCHGAL_SOURCE)
    val result = try {
        withGalCatalogHttp(context, TOUCHGAL_SOURCE) { http ->
            check(owner === touchGalSessionChanges.value && currentRoute())
            val response = http.request(url, stage, token = request.token, sameOriginRedirects = true)
            received = true
            check(response.url.encodedPath.trimEnd('/') == url.encodedPath.trimEnd('/'))
            withContext(Dispatchers.Default) {
                val payload = JSONObject(response.text)
                check(payload.optBoolean("success"))
                parse(checkNotNull(payload.optJSONObject("data")))
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        currentCoroutineContext().ensureActive()
        if (!currentRoute()) throw failure
        val http = failure as? AnimeSourceException
        val state = when {
            http?.httpStatus == 401 -> TouchGalState.REJECTED
            http?.httpStatus == 403 -> TouchGalState.FORBIDDEN
            http?.httpStatus == 503 -> TouchGalState.UNAVAILABLE
            http?.httpStatus == 429 || (http?.retryAfterSeconds ?: 0L) > 0L -> TouchGalState.LIMITED
            (http?.httpStatus ?: 0) >= 500 -> TouchGalState.UNAVAILABLE
            !received && http?.httpStatus == null -> TouchGalState.CONNECTION
            else -> TouchGalState.RESPONSE
        }
        request.finish(context, state, ::currentRoute)
        if (state == TouchGalState.REJECTED || state == TouchGalState.FORBIDDEN)
            throw GalTouchGalAccessDenied(state, failure.galRetryWindow())
        throw failure
    }
    request.finish(context, TouchGalState.ACCEPTED, ::currentRoute)
    return result
}

private fun JSONArray?.touchGalStrings(maxLength: Int, limit: Int): List<String> = if (this == null) emptyList() else
    (0 until length()).map { optString(it).trim().take(maxLength) }.filter(String::isNotEmpty).distinct().take(limit)
