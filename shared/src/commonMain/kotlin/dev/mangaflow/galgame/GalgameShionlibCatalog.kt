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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
    val document = withGalCatalogHttp(context, SHIONLIB_SOURCE) { http ->
        coroutineScope {
            val header = async { shionlibGameBlock(http, id, "header") }
            val details = async { shionlibGameBlock(http, id, "details") }
            val characters = async { optionalShionlibData(http, "game/$id/characters") }
            val vndb = async { optionalShionlibScore(http, id, "vndb") { header.await().text("v_id").takeIf(shionlibVndbId::matches) } }
            val bangumi = async { optionalShionlibScore(http, id, "bangumi") { header.await().text("b_id").takeIf(::shionlibPositiveId) } }
            ShionlibDetail(header.await(), details.await(), characters.await(), listOfNotNull(vndb.await(), bangumi.await()))
        }
    }
    return withContext(Dispatchers.Default) {
        val (header, details, characters, scores) = document
        if (details.optBoolean("nsfw")) return@withContext null
        val card = parseShionlibGame(header) ?: return@withContext null
        check(game.vndbId == null || card.vndbId == null || game.vndbId == card.vndbId) { "书音的 VNDB 关联已变更。" }
        check(game.bangumiId == null || card.bangumiId == null || game.bangumiId == card.bangumiId) { "书音的 Bangumi 关联已变更。" }
        val tags = shionlibDetailTags(details)
        val credits = shionlibCredits(details)
        val screenshots = details.optJSONArray("images")?.objects().orEmpty().take(80)
            .mapNotNull { image -> shionlibCover(image)?.let { image to it } }.distinctBy { it.second }.take(16)
        val images = screenshots.map { (_, url) -> GalWorkImage(url, GalWorkImageKind.SCREENSHOT, source = "书音") }
        val screenshotHero = screenshots.firstOrNull { (image, _) ->
            val dims = image.optJSONArray("dims")
            val width = dims?.optInt(0) ?: 0
            val height = dims?.optInt(1) ?: 0
            height > 0 && width > height
        }?.second
        val descriptions = shionlibDescriptions(details)
        val links = details.optJSONArray("link")?.objects().orEmpty().take(48).mapNotNull { row ->
            val url = galPublicWorkUrl(row.text("url")) ?: return@mapNotNull null
            GalWorkLink(row.text("label", "name").take(70).ifBlank { "作品链接" }, url)
        }.distinctBy { it.url }
        card.copy(
            cover = card.cover ?: game.cover,
            artwork = game.artwork ?: screenshotHero,
            synopsis = descriptions.firstOrNull()?.text ?: game.synopsis,
            info = card.info.copy(
                tags = tags.map(GalWorkTag::name).ifEmpty { game.info.tags },
                credits = credits.flatMap { group -> group.people.map { "${group.role} · ${it.name}" } }.take(24),
                screenshots = images.map(GalWorkImage::url),
                ratings = scores.mapNotNull { score ->
                    val scale = score.scale ?: return@mapNotNull null
                    val votes = score.votes ?: return@mapNotNull null
                    GalWorkRating(score.source, score.value, scale, votes)
                },
            ),
            profile = card.profile.copy(
                descriptions = descriptions,
                facts = (card.profile.facts + shionlibExtraInfo(header) + shionlibExtraInfo(details)).distinct().take(36),
                tags = tags,
                credits = credits,
                characters = characters?.optJSONArray("characters")?.objects().orEmpty().take(100)
                    .mapNotNull(::shionlibCharacter).distinctBy { it.id }.take(28),
                images = (card.profile.images + images).distinctBy { it.url },
                links = (card.profile.links + links).distinctBy { it.url },
                relations = shionlibRelations(details, id),
                scores = scores,
            ),
        )
    }
}

private data class ShionlibDetail(val header: JSONObject, val details: JSONObject, val characters: JSONObject?, val scores: List<GalWorkScore>)

private suspend fun optionalShionlibData(http: AnimeHttp, path: String): JSONObject? = try {
    withTimeoutOrNull(3_500L) {
        val url = shionlibSite.newBuilder().addPathSegment("api").addPathSegments(path).build()
        val response = http.json(url, AnimeSourceStage.METADATA, sameOriginRedirects = true)
        response.optJSONObject("data").takeIf { response.optInt("code", -1) == 0 }
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

private suspend fun optionalShionlibScore(
    http: AnimeHttp,
    id: String,
    source: String,
    externalId: suspend () -> String?,
): GalWorkScore? = withTimeoutOrNull(4_000L) {
    val expected = externalId() ?: return@withTimeoutOrNull null
    val data = optionalShionlibData(http, "game/score/$source/$id") ?: return@withTimeoutOrNull null
    if (data.text("id") != expected) return@withTimeoutOrNull null
    if (source == "vndb") {
        val rating = data.optDouble("rating").takeIf { it in 1.0..100.0 } ?: return@withTimeoutOrNull null
        val votes = data.optInt("votecount").takeIf { it > 0 } ?: return@withTimeoutOrNull null
        GalWorkScore("VNDB", rating, 100, votes)
    } else {
        val rating = data.optJSONObject("rating") ?: return@withTimeoutOrNull null
        val score = rating.optDouble("score").takeIf { it in 1.0..10.0 } ?: return@withTimeoutOrNull null
        val total = rating.optInt("total").takeIf { it > 0 } ?: return@withTimeoutOrNull null
        val count = rating.optJSONObject("count")
        val histogram = if (count == null) emptyList() else (1..10).map { value ->
            GalWorkScoreBucket(value.toDouble(), count.optInt(value.toString()).coerceAtLeast(0))
        }
        GalWorkScore("Bangumi", score, 10, total, rating.optInt("rank").takeIf { it > 0 }, histogram)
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
    val device = currentGalDownloadPlatform ?: return emptyList()
    val url = shionlibSite.newBuilder().addPathSegments("api/game").addPathSegment(id)
        .addPathSegment("download-source").build()
    return withGalCatalogHttp(context, SHIONLIB_SOURCE) { http ->
        val response = http.json(url, AnimeSourceStage.METADATA, sameOriginRedirects = true)
        withContext(Dispatchers.Default) {
            check(response.optInt("code", -1) == 0) { "书音没有返回发行资源。" }
            val rows = response.optJSONArray("data") ?: error("书音没有返回版本列表。")
            rows.objects().mapNotNull { parseShionlibRelease(it, device) }.distinctBy(GalOnlineRelease::url).take(24)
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
    val companies = shionlibCompanies(card)
    val developers = companies.take(3).joinToString("、", transform = GalWorkCompany::name)
    val tags = card.optJSONArray("tags")?.objects().orEmpty().map { it.text("name").take(60) }
        .filter(String::isNotEmpty).distinct().take(12)
    val coverImages = covers.take(40).mapNotNull { row ->
        shionlibCover(row)?.let { GalWorkImage(it, GalWorkImageKind.COVER, row.text("language").take(15).takeIf(String::isNotEmpty), "书音") }
    }.distinctBy { it.url }.take(12)
    val platforms = card.optJSONArray("platform").strings().take(12)
    val languages = card.optJSONObject("resources")?.optJSONArray("languages").strings().take(12)
    val descriptions = shionlibDescriptions(card)
    val vndbId = card.text("v_id").takeIf(shionlibVndbId::matches)
    val bangumiId = card.text("b_id").toIntOrNull()?.takeIf { it > 0 }
    return GalOnlineGame(
        key = "shionlib:$id",
        source = GalSource.SHIONLIB,
        title = title,
        pageUrl = shionlibSite.newBuilder().addPathSegments("zh/game").addPathSegment(id).build().toString(),
        cover = covers.sortedBy { if (it.text("language") == "zh") 0 else 1 }.firstNotNullOfOrNull(::shionlibCover),
        synopsis = descriptions.firstOrNull()?.text.orEmpty(),
        platformNote = "书音 · 发行资源",
        aliases = aliases,
        vndbId = vndbId,
        bangumiId = bangumiId,
        released = card.text("release_date").substringBefore('T').takeIf(shionlibDate::matches),
        info = GalWorkInfo(developer = developers.takeIf(String::isNotEmpty), tags = tags),
        profile = GalWorkProfile(
            titles = listOf("zh" to titles[0], "ja" to titles[1], "en" to titles[2]).mapNotNull { (lang, value) ->
                value.take(200).takeIf(String::isNotEmpty)?.let { GalWorkTitle(it, lang) }
            } + card.optJSONArray("aliases").strings().take(12).map { GalWorkTitle(it, role = "别名") },
            descriptions = descriptions,
            facts = listOfNotNull(
                card.text("type").take(60).takeIf(String::isNotEmpty)?.let { GalWorkFact("作品类型", it) },
                platforms.takeIf { it.isNotEmpty() }?.let { GalWorkFact("平台", it.joinToString("、")) },
                languages.takeIf { it.isNotEmpty() }?.let { GalWorkFact("资源语言", it.joinToString("、")) },
                GalWorkFact("发售日", "待定").takeIf { card.optBoolean("release_date_tba") },
            ),
            companies = companies,
            images = coverImages,
            tags = tags.map { GalWorkTag(it) },
            links = listOfNotNull(
                vndbId?.let { GalWorkLink("VNDB", "https://vndb.org/$it") },
                bangumiId?.let { GalWorkLink("Bangumi", "https://bgm.tv/subject/$it") },
            ),
        ),
    )
}

private fun shionlibDescriptions(row: JSONObject): List<GalWorkDescription> =
    listOf("intro_zh" to "zh", "intro_jp" to "ja", "intro_en" to "en").mapNotNull { (key, language) ->
        shionlibText(row.text(key), 2_000).takeIf(String::isNotEmpty)?.let { GalWorkDescription(it, language, "书音") }
    }

private fun shionlibCompanies(row: JSONObject): List<GalWorkCompany> =
    row.optJSONArray("developers")?.objects().orEmpty().take(48).mapNotNull { credit ->
        val company = credit.optJSONObject("developer") ?: return@mapNotNull null
        val name = company.text("name").take(100).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val id = company.text("id").takeIf(::shionlibPositiveId)
        val page = id?.let { shionlibSite.newBuilder().addPathSegments("zh/developer").addPathSegment(it).build().toString() }
        val role = credit.text("role").take(30).takeIf(String::isNotEmpty)
        GalWorkCompany(name, listOfNotNull(role), page)
    }.groupBy { it.page ?: it.name }.values.map { entries ->
        entries.first().copy(roles = entries.flatMap(GalWorkCompany::roles).distinct())
    }.take(18)

private fun shionlibExtraInfo(row: JSONObject): List<GalWorkFact> =
    row.optJSONArray("extra_info")?.objects().orEmpty().take(25).mapNotNull { info ->
        val name = info.text("key").take(70).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val value = shionlibText(info.text("value"), 220).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        GalWorkFact(name, value)
    }

private fun shionlibDetailTags(data: JSONObject): List<GalWorkTag> =
    data.optJSONArray("tags")?.objects().orEmpty().take(90).mapNotNull { row ->
        val tag = row.optJSONObject("tag")
        val name = row.text("tag_alias").ifBlank { tag?.text("name").orEmpty() }.take(60)
            .takeIf(String::isNotEmpty) ?: return@mapNotNull null
        GalWorkTag(name)
    }.distinctBy { it.name }.take(28)

private fun shionlibCredits(data: JSONObject): List<GalWorkCreditGroup> =
    data.optJSONArray("staffs")?.objects().orEmpty().take(100).mapNotNull { staff ->
        val role = staff.text("role").take(45).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val name = staff.text("name").take(80).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        role to GalWorkCredit(name)
    }.groupBy({ it.first }, { it.second }).map { (role, people) ->
        GalWorkCreditGroup(role, people.distinct().take(16))
    }.take(24)

private fun shionlibCharacter(row: JSONObject): GalWorkCharacter? {
    val character = row.optJSONObject("character") ?: return null
    val id = character.text("id").takeIf(::shionlibPositiveId) ?: return null
    val name = character.text("name_zh", "name_jp", "name_en").take(120).takeIf(String::isNotEmpty) ?: return null
    val original = character.text("name_jp").take(120).takeIf { it.isNotEmpty() && it != name }
    val role = when (val value = row.text("role")) {
        "main" -> "主角"
        "primary" -> "主要角色"
        "side" -> "配角"
        "appears" -> "出场角色"
        else -> value.take(32).takeIf(String::isNotEmpty)
    }
    val portrait = shionlibImageUrl(row.text("image").ifBlank { character.text("image") })
    val page = shionlibSite.newBuilder().addPathSegments("zh/character").addPathSegment(id).build().toString()
    val actor = row.text("actor").take(90).takeIf(String::isNotEmpty)
    val description = shionlibText(character.text("intro_zh", "intro_jp", "intro_en"), 1_000).takeIf(String::isNotEmpty)
    return GalWorkCharacter("shionlib:$id", name, original, role, portrait = portrait, page = page,
        voices = listOfNotNull(actor?.let { GalWorkCredit(it, voiced = listOf(name)) }), description = description)
}

private fun shionlibRelations(data: JSONObject, currentId: String): List<GalWorkRelation> =
    data.optJSONArray("relations_from")?.objects().orEmpty().take(60).mapNotNull { relation ->
        val row = relation.optJSONObject("to_game") ?: return@mapNotNull null
        val id = row.text("id").takeIf { shionlibPositiveId(it) && it != currentId } ?: return@mapNotNull null
        if (relation.text("to_game_id") != id) return@mapNotNull null
        val target = parseShionlibGame(row) ?: return@mapNotNull null
        val kind = when (val label = relation.text("relation")) {
            "PREQUEL" -> "前作"
            "SEQUEL" -> "续作"
            "MAIN_STORY" -> "本篇"
            "SIDE_STORY" -> "外传"
            "EXPANSION" -> "扩展"
            "VARIANT" -> "其他版本"
            "MAIN_VERSION" -> "原版"
            "COLLECTION" -> "合集"
            "COLLECTED_WORK" -> "收录作品"
            "SAME_UNIVERSE" -> "同一世界观"
            "DIFFERENT_ADAPTATION" -> "其他改编"
            "SHARED_CHARACTERS" -> "共享角色"
            "FAN_DISC" -> "Fan Disc"
            else -> label.take(45).ifBlank { "关联作品" }
        }
        GalWorkRelation(target.title, kind, target, target.pageUrl, target.cover, target.released)
    }.distinctBy { it.relation to it.target?.key }.take(20)

private fun shionlibText(raw: String, limit: Int): String = raw.take(16_384).takeIf(String::isNotEmpty)
    ?.let { Ksoup.parse(it).text().take(limit) }.orEmpty()

private fun shionlibCover(cover: JSONObject): String? {
    if (cover.optInt("sexual", -1) != 0 || cover.optBoolean("masked")) return null
    return shionlibImageUrl(cover.text("url"))
}

private fun shionlibImageUrl(raw: String): String? {
    val value = raw.takeIf { it.length in 1..2048 } ?: return null
    val url = shionlibImageBed.resolve(value) ?: return null
    if (!url.isHttps || url.port != 443 || url.host !in setOf(shionlibImageBed.host, "images.vndb.org") ||
        url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    return url.newBuilder().fragment(null).build().toString()
}

private fun parseShionlibRelease(row: JSONObject, device: GalDownloadPlatform): GalOnlineRelease? {
    val id = row.optString("id").takeIf(::shionlibPositiveId) ?: return null
    if (row.has("published_at") && row.isNull("published_at")) return null
    val platformField = row.optJSONArray("platform") ?: return null
    val platformCodes = (0 until platformField.length()).map { platformField.optString(it).trim().lowercase() }
    // The release contract uses individual platform codes. A browser-only resource with mixed
    // platform files cannot be split into independent release rows before authorization.
    if (platformCodes.any { it != "win" && it != "and" } || galDeclaredPlatforms(platformCodes) != setOf(device)) return null
    val files = row.optJSONArray("files")?.objects().orEmpty()
    val available = files.filter { file ->
        if (file.has("stage")) file.text("stage") == "stored" else file.optInt("file_status") == 3
    }
    if (available.isEmpty()) return null
    val fileNames = available.flatMap { listOf(it.text("file_name"), it.text("original_name")) }
    if (fileNames.any { name ->
            galBinaryPlatform(name)?.let { it != device } == true || galNamedResourcePlatform(name)?.let { it != device } == true
        }) return null
    val name = (listOf(row.text("edition_name")) + fileNames).firstOrNull { galNamedResourcePlatform(it) == device }?.take(120)
        ?: "书音发行资源 $id"
    val languages = row.optJSONArray("language").strings().filter { it in setOf("en", "zh", "zh-hant", "jp") }.distinct()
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
    val label = listOf(name, device.title, languages.joinToString(" / "), form, translation)
        .filter(String::isNotEmpty).joinToString(" · ")
    val page = shionlibSite.newBuilder().addPathSegments("zh/resource").addPathSegment(id).build().toString()
    val translators = row.optJSONArray("translators")?.objects().orEmpty().mapNotNull { translator ->
        translator.text("name").take(80).takeIf(String::isNotEmpty)
    }.distinct().take(8)
    val simulator = row.text("simulator").takeIf { device == GalDownloadPlatform.ANDROID && it in setOf("KRKR", "ONS", "ARTEMIS") }
    val notes = listOfNotNull(
        translation.takeIf(String::isNotEmpty),
        simulator?.let { "运行环境 $it" },
        "文件 ${available.size} 项",
    )
    return GalOnlineRelease(label, page, platforms = setOf(device), edition = GalWorkEdition(
        id = "shionlib-resource:$id", title = name,
        released = row.text("published_at").substringBefore('T').takeIf(shionlibDate::matches),
        platforms = listOf(device.title), languages = languages, kind = form.takeIf(String::isNotEmpty), companies = translators,
        notes = notes,
    ))
}

private fun shionlibPositiveId(value: String): Boolean = value.toIntOrNull()?.let {
    it > 0 && it.toString() == value
} == true

private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else
    (0 until length()).map { optString(it).trim().take(200) }.filter(String::isNotEmpty)
