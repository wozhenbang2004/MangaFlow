package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.text
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

private const val SHIONLIB_SOURCE = "galgame-shionlib"
private val shionlibSite = animePublicUrl("https://shionlib.com/")
private val shionlibImageBed = animePublicUrl("https://t.shionlib.com/")
private val shionlibVndbId = Regex("v[1-9][0-9]{0,12}")
private val shionlibDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

// Production site search: apps/api/internal/transport/http/searchhttp and apps/web/app/features/search.
internal suspend fun browseGalShionlib(context: PlatformContext, query: String): List<GalOnlineGame> {
    val keyword = query.trim().take(100)
    return withGalCatalogHttp(context, SHIONLIB_SOURCE) { http ->
        val rows = if (keyword.isEmpty()) {
            val url = shionlibSite.newBuilder().addPathSegments("api/game/list")
                .addQueryParameter("pageSize", "24").build()
            val data = shionlibData(http.json(url, AnimeSourceStage.CATALOG, sameOriginRedirects = true))
            data.optJSONArray("items") ?: error("书音没有返回作品列表。")
        } else shionlibSearch(http, keyword, allowLegacy = true)

        withContext(Dispatchers.Default) {
            rows.objects().take(24).mapNotNull(::parseShionlibGame).distinctBy(GalOnlineGame::key)
        }
    }
}

internal suspend fun readGalShionlibGame(context: PlatformContext, vndbId: String): GalOnlineGame? {
    val id = vndbId.trim().lowercase().takeIf(shionlibVndbId::matches) ?: return null
    return withGalCatalogHttp(context, SHIONLIB_SOURCE) { http ->
        val candidate = withContext(Dispatchers.Default) {
            shionlibSearch(http, "vid:$id", allowLegacy = false).objects().mapNotNull(::parseShionlibGame).singleOrNull()
        } ?: return@withGalCatalogHttp emptyList()
        val gameId = galShionlibPageId(candidate.pageUrl) ?: return@withGalCatalogHttp emptyList()
        val data = shionlibGameBlock(http, gameId, "header")
        if (data.text("v_id") != id) emptyList()
        else listOf(candidate.copy(vndbId = id, bangumiId = data.text("b_id").toIntOrNull()?.takeIf { it > 0 }))
    }.singleOrNull()
}

internal suspend fun readGalShionlibDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame? {
    val id = galShionlibPageId(game.pageUrl) ?: return null
    if (game.source != GalSource.SHIONLIB || game.key != "shionlib:$id") return null
    val (header, details) = withGalCatalogHttp(context, SHIONLIB_SOURCE) { http ->
        coroutineScope {
            val header = async { shionlibGameBlock(http, id, "header") }
            val details = shionlibGameBlock(http, id, "details")
            header.await() to details
        }
    }
    return withContext(Dispatchers.Default) {
        if (details.optBoolean("nsfw")) return@withContext null
        val card = parseShionlibGame(header) ?: return@withContext null
        val tags = details.optJSONArray("tags")?.objects().orEmpty().mapNotNull { tag ->
            tag.text("tag_alias").ifBlank { tag.optJSONObject("tag")?.text("name").orEmpty() }
                .take(60).takeIf(String::isNotEmpty)
        }.distinct().take(18)
        val credits = details.optJSONArray("staffs")?.objects().orEmpty().mapNotNull { staff ->
            val role = staff.text("role").take(45)
            val name = staff.text("name").take(80)
            if (role.isBlank() || name.isBlank()) null else "$role · $name"
        }.distinct().take(14)
        val images = details.optJSONArray("images")?.objects().orEmpty().asSequence()
            .mapNotNull(::shionlibCover).distinct().take(8).toList()
        card.copy(
            cover = card.cover ?: game.cover,
            artwork = images.firstOrNull() ?: game.artwork,
            synopsis = shionlibSynopsis(details).ifBlank { game.synopsis },
            info = card.info.copy(tags = tags.ifEmpty { game.info.tags }, credits = credits, screenshots = images),
        )
    }
}

internal fun galShionlibPageId(url: String): String? {
    val page = url.toHttpUrlOrNull() ?: return null
    if (!page.isHttps || page.port != 443 || page.host != shionlibSite.host || page.username.isNotEmpty() ||
        page.password.isNotEmpty() || page.query != null || page.fragment != null) return null
    val segments = page.pathSegments.dropLastWhile(String::isEmpty)
    val path = if (segments.firstOrNull() in setOf("zh", "ja", "en")) segments.drop(1) else segments
    return path.getOrNull(1)?.takeIf { path.size == 2 && path.first() == "game" && shionlibPositiveId(it) }
}

internal suspend fun loadGalShionlibReleases(context: PlatformContext, game: GalOnlineGame): List<GalOnlineRelease> {
    val id = galShionlibPageId(game.pageUrl) ?: return emptyList()
    if (game.source != GalSource.SHIONLIB || game.key != "shionlib:$id") return emptyList()
    val url = shionlibSite.newBuilder().addPathSegments("api/game").addPathSegment(id)
        .addPathSegment("download-source").build()
    return withGalCatalogHttp(context, SHIONLIB_SOURCE) { http ->
        val response = http.json(url, AnimeSourceStage.METADATA, sameOriginRedirects = true)
        withContext(Dispatchers.Default) {
            check(response.optInt("code", -1) == 0) { "书音没有返回发行资源。" }
            val rows = response.optJSONArray("data") ?: error("书音没有返回版本列表。")
            rows.objects().mapNotNull(::parseShionlibRelease).distinctBy(GalOnlineRelease::url).take(24)
        }
    }
}

private suspend fun shionlibSearch(http: AnimeHttp, query: String, allowLegacy: Boolean): JSONArray {
    val base = shionlibSite.newBuilder().addPathSegments("api/search").build()
    val current = base.newBuilder().addQueryParameter("q", query).addQueryParameter("types", "game")
        .addQueryParameter("pageSize", "24").addQueryParameter("resources", "required").build()
    val primary = http.request(current, AnimeSourceStage.SEARCH, allowNotFound = allowLegacy,
        sameOriginRedirects = true)
    if (primary.code != 404) {
        return withContext(Dispatchers.Default) {
            val data = shionlibData(JSONObject(primary.text)).optJSONObject("games")
                ?: error("书音没有返回作品分组。")
            data.optJSONArray("items") ?: error("书音没有返回搜索结果。")
        }
    }
    // Older published web clients use /search/games. A login, challenge or quota response is never retried here.
    val legacy = base.newBuilder().addPathSegment("games").addQueryParameter("q", query)
        .addQueryParameter("pageSize", "24").build()
    val data = shionlibData(http.json(legacy, AnimeSourceStage.SEARCH, sameOriginRedirects = true))
    return data.optJSONArray("items") ?: error("书音没有返回搜索结果。")
}

private fun shionlibData(response: JSONObject): JSONObject {
    check(response.optInt("code", -1) == 0) { "书音暂时无法提供作品资料。" }
    return response.optJSONObject("data") ?: error("书音没有返回作品资料。")
}

private suspend fun shionlibGameBlock(http: AnimeHttp, id: String, block: String): JSONObject {
    val url = shionlibSite.newBuilder().addPathSegments("api/game").addPathSegment(id).addPathSegment(block).build()
    val data = shionlibData(http.json(url, AnimeSourceStage.METADATA, sameOriginRedirects = true))
    check(data.optString("id") == id) { "书音返回了其他作品的资料。" }
    return data
}

private fun parseShionlibGame(card: JSONObject): GalOnlineGame? {
    val id = card.optString("id").takeIf(::shionlibPositiveId) ?: return null
    val covers = card.optJSONArray("covers")?.objects().orEmpty()
    if (card.optBoolean("nsfw") || covers.any { it.optBoolean("masked") }) return null
    val titles = listOf(card.text("title_zh"), card.text("title_jp"), card.text("title_en"))
    val title = titles.firstOrNull(String::isNotEmpty)?.take(200) ?: return null
    val aliases = (titles + card.optJSONArray("aliases").strings()).map { it.take(200) }
        .filter { it.isNotEmpty() && it != title }.distinct().take(18)
    val developers = card.optJSONArray("developers")?.objects().orEmpty().mapNotNull { credit ->
        credit.optJSONObject("developer")?.text("name")?.take(100)?.takeIf(String::isNotEmpty)
    }.distinct().take(3).joinToString("、")
    val tags = card.optJSONArray("tags")?.objects().orEmpty().map { it.text("name").take(60) }
        .filter(String::isNotEmpty).distinct().take(12)
    return GalOnlineGame(
        key = "shionlib:$id",
        source = GalSource.SHIONLIB,
        title = title,
        pageUrl = shionlibSite.newBuilder().addPathSegments("zh/game").addPathSegment(id).build().toString(),
        cover = covers.sortedBy { if (it.text("language") == "zh") 0 else 1 }.firstNotNullOfOrNull(::shionlibCover),
        synopsis = shionlibSynopsis(card),
        platformNote = "书音 · 发行资源",
        aliases = aliases,
        vndbId = card.text("v_id").takeIf(shionlibVndbId::matches),
        bangumiId = card.text("b_id").toIntOrNull()?.takeIf { it > 0 },
        released = card.text("release_date").substringBefore('T').takeIf(shionlibDate::matches),
        info = GalWorkInfo(developer = developers.takeIf(String::isNotEmpty), tags = tags),
    )
}

private fun shionlibSynopsis(card: JSONObject): String {
    val synopsis = card.text("intro_zh", "intro_jp", "intro_en").take(16_384)
    return if (synopsis.isEmpty()) "" else Ksoup.parse(synopsis).text().take(2_000)
}

private fun shionlibCover(cover: JSONObject): String? {
    if (cover.optInt("sexual", -1) != 0 || cover.optBoolean("masked")) return null
    val raw = cover.text("url").takeIf { it.length in 1..2048 } ?: return null
    val url = shionlibImageBed.resolve(raw) ?: return null
    if (!url.isHttps || url.port != 443 || url.host !in setOf(shionlibImageBed.host, "images.vndb.org") ||
        url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    return url.newBuilder().fragment(null).build().toString()
}

private fun parseShionlibRelease(row: JSONObject): GalOnlineRelease? {
    val id = row.optString("id").takeIf(::shionlibPositiveId) ?: return null
    if (row.has("published_at") && row.isNull("published_at")) return null
    val files = row.optJSONArray("files")?.objects().orEmpty()
    val available = files.filter { file ->
        if (file.has("stage")) file.text("stage") == "stored" else file.optInt("file_status") == 3
    }
    if (available.isEmpty()) return null
    val name = row.text("edition_name").take(96).ifBlank { available.first().text("file_name").take(120) }
    val platforms = row.optJSONArray("platform").strings().take(3).joinToString(" / ")
    val languages = row.optJSONArray("language").strings().take(3).joinToString(" / ")
    val form = when (row.text("form")) {
        "disc" -> "光盘镜像"
        "installer" -> "安装包"
        "portable" -> "免安装"
        else -> ""
    }
    val translation = when (row.text("translation")) {
        "official" -> "官方译制"
        "group" -> "团队译制"
        "machine" -> "机器翻译"
        else -> ""
    }
    val label = listOf(name, platforms, languages, form, translation).filter(String::isNotEmpty).joinToString(" · ")
    val page = shionlibSite.newBuilder().addPathSegments("zh/resource").addPathSegment(id).build().toString()
    return GalOnlineRelease(label.ifBlank { "书音发行版本 $id" }, page)
}

private fun shionlibPositiveId(value: String): Boolean = value.toIntOrNull()?.let {
    it > 0 && it.toString() == value
} == true

private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else
    (0 until length()).map { optString(it).trim().take(200) }.filter(String::isNotEmpty)
