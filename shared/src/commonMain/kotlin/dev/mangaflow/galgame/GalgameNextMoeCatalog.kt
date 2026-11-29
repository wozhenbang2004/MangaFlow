package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.text
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val NEXT_MOE_SOURCE = "galgame-nextmoe"
private val nextMoeWorks = animePublicUrl("https://api.nextmoe.dev/v2/catalog/works")
private val nextMoeSite = animePublicUrl("https://developer.nextmoe.dev/")
private val nextMoeId = Regex("[1-9][0-9]{0,18}")
private val nextMoeVndbId = Regex("v[1-9][0-9]{0,12}")
private val nextMoeDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val nextMoeLocales = listOf("zh-Hans", "zh-CN", "zh", "zh-Hant", "zh-TW", "ja", "en")

// https://developer.nextmoe.dev/docs/v2/listCatalogWorks
internal suspend fun browseGalNextMoe(context: PlatformContext, query: String): List<GalOnlineGame> {
    val keyword = query.trim().take(100)
    val url = nextMoeRequest().addQueryParameter("limit", "28").apply {
        if (keyword.isEmpty()) addQueryParameter("sort", "rating_vndb")
        else addQueryParameter("q", keyword)
    }.build()
    val stage = if (keyword.isEmpty()) AnimeSourceStage.CATALOG else AnimeSourceStage.SEARCH
    return readNextMoeWorks(context, url, stage)
}

internal suspend fun readGalNextMoeGame(context: PlatformContext, vndbId: String): GalOnlineGame? {
    val id = vndbId.trim().lowercase().takeIf(nextMoeVndbId::matches) ?: return null
    val url = nextMoeRequest().addQueryParameter("refs", "vndb:$id").build()
    return readNextMoeWorks(context, url, AnimeSourceStage.METADATA).singleOrNull { it.vndbId == id }
}

internal suspend fun readGalNextMoeDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame? {
    val id = galNextMoePageId(game.pageUrl) ?: return null
    if (game.source != GalSource.NEXTMOE || game.key != "nextmoe:$id") return null
    val url = nextMoeWorks.newBuilder().addPathSegment(id)
        .addQueryParameter("include", "titles,refs,intros,companies,credits,ratings,tags,screenshots")
        .addQueryParameter("nsfw", "false").addQueryParameter("spoiler", "none").build()
    return withGalCatalogHttp(context, NEXT_MOE_SOURCE) { http ->
        val data = http.json(url, AnimeSourceStage.METADATA, sameOriginRedirects = true)
        check(data.optString("id") == id) { "未萌返回了其他作品的资料。" }
        withContext(Dispatchers.Default) { listOfNotNull(parseNextMoeWork(data)) }
    }.singleOrNull()
}

internal fun galNextMoePageId(url: String): String? {
    val page = url.toHttpUrlOrNull() ?: return null
    if (!page.isHttps || page.port != 443 || page.host != nextMoeSite.host || page.username.isNotEmpty() ||
        page.password.isNotEmpty() || page.query != null || page.fragment != null) return null
    val segments = page.pathSegments.dropLastWhile(String::isEmpty)
    return segments.getOrNull(2)?.takeIf { segments.size == 3 &&
        segments.take(2) == listOf("explore", "work") && nextMoeId.matches(it) }
}

private fun nextMoeRequest() = nextMoeWorks.newBuilder()
    .addQueryParameter("include", "titles,refs,intros,companies,ratings")
    .addQueryParameter("nsfw", "false")
    .addQueryParameter("content_limit", "sfw")

private suspend fun readNextMoeWorks(
    context: PlatformContext,
    url: HttpUrl,
    stage: AnimeSourceStage,
): List<GalOnlineGame> = withGalCatalogHttp(context, NEXT_MOE_SOURCE) { http ->
    val response = http.json(url, stage, sameOriginRedirects = true)
    withContext(Dispatchers.Default) {
        check(response.optString("object") == "list") { "未萌没有返回作品集合。" }
        val rows = response.optJSONArray("items") ?: error("未萌没有返回作品列表。")
        rows.objects().mapNotNull(::parseNextMoeWork).distinctBy(GalOnlineGame::key).take(28)
    }
}

private fun parseNextMoeWork(work: JSONObject): GalOnlineGame? {
    if (work.optString("object") != "work" || work.optString("medium") !in setOf("galgame", "doujin_game") ||
        work.optString("content_limit") != "sfw" || work.optString("content_rating") == "r18") return null
    val id = work.optString("id").takeIf(nextMoeId::matches) ?: return null
    val localTitles = nextMoeLocalized(work)
    val title = (localTitles.firstOrNull() ?: work.text("display_name", "latin")).take(200).takeIf(String::isNotEmpty)
        ?: return null
    val aliases = (localTitles + listOf(work.text("display_name"), work.text("latin")) +
        work.optJSONArray("titles")?.objects().orEmpty().flatMap { listOf(it.text("title"), it.text("latin")) })
        .map { it.take(200) }.filter { it.isNotEmpty() && it != title }.distinct().take(18)
    val refs = work.optJSONArray("refs")?.objects().orEmpty()
    val vndb = refs.filter { it.text("source") == "vndb" }.map { it.text("external_id") }
        .filter(nextMoeVndbId::matches).distinct().singleOrNull()
    val bangumi = refs.filter { it.text("source") == "bangumi" }.mapNotNull { it.text("external_id").toIntOrNull() }
        .filter { it > 0 }.distinct().singleOrNull()

    return GalOnlineGame(
        key = "nextmoe:$id",
        source = GalSource.NEXTMOE,
        title = title,
        pageUrl = nextMoeSite.newBuilder().addPathSegments("explore/work").addPathSegment(id).build().toString(),
        cover = nextMoeArt(work.optJSONObject("cover")),
        artwork = nextMoeArt(work.optJSONObject("banner")),
        synopsis = nextMoeIntro(work),
        platformNote = "未萌 · 多源资料",
        aliases = aliases,
        vndbId = vndb,
        bangumiId = bangumi,
        released = nextMoeReleaseDate(work),
        info = nextMoeWorkInfo(work),
    )
}

private fun nextMoeLocalized(value: JSONObject): List<String> {
    val localized = value.optJSONObject("localized") ?: return emptyList()
    return nextMoeLocales.mapNotNull { localized.optJSONObject(it)?.text("value")?.takeIf(String::isNotEmpty) }
}

private fun nextMoeName(value: JSONObject): String =
    (nextMoeLocalized(value).firstOrNull() ?: value.text("display_name")).take(120)

private fun nextMoeWorkInfo(work: JSONObject): GalWorkInfo {
    val companies = work.optJSONArray("companies")?.objects().orEmpty()
    val developer = listOf("developer", "brand", "circle").firstNotNullOfOrNull { role ->
        companies.filter { it.text("attribution_role") == role }.map(::nextMoeName)
            .filter(String::isNotEmpty).distinct().take(3).joinToString("、").takeIf(String::isNotEmpty)
    }
    val tags = work.optJSONArray("tags")?.objects().orEmpty().asSequence()
        .filter { it.text("spoiler") == "none" && !it.optBoolean("is_sexual") }
        .map(::nextMoeName).filter(String::isNotEmpty).distinct().take(18).toList()
    val credits = work.optJSONArray("credits")?.objects().orEmpty().asSequence().mapNotNull { group ->
        val role = group.text("role_name").take(40).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val names = group.optJSONArray("credits")?.objects().orEmpty().map(::nextMoeName)
            .filter(String::isNotEmpty).distinct().take(4).joinToString("、")
        names.takeIf(String::isNotEmpty)?.let { "$role · $it" }
    }.take(14).toList()
    val screenshots = work.optJSONArray("screenshots")?.objects().orEmpty().asSequence()
        .filter { it.text("sexual") == "safe" }.mapNotNull(::nextMoeArt).distinct().take(8).toList()
    val ratings = work.optJSONArray("ratings")?.objects().orEmpty().mapNotNull(::nextMoeRating).distinctBy { it.source }
    return GalWorkInfo(developer = developer, tags = tags, credits = credits, screenshots = screenshots, ratings = ratings)
}

private fun nextMoeRating(value: JSONObject): GalWorkRating? {
    val (label, scale) = when (value.text("source")) {
        "nextmoe" -> "未萌" to 10
        "vndb" -> "VNDB" to 10
        "bangumi" -> "Bangumi" to 10
        "dlsite" -> "DLsite" to 5
        "erogamescape" -> "ErogameScape" to 100
        "howlongtobeat" -> "HowLongToBeat" to 100
        else -> return null
    }
    val score = value.optDouble("score").takeIf { it > 0.0 && it <= scale.toDouble() } ?: return null
    val votes = value.optLong("vote_count", -1L).takeIf { it >= 0 } ?: return null
    return GalWorkRating(label, score, scale, votes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
}

private fun nextMoeArt(image: JSONObject?): String? {
    val art = image ?: return null
    if (art.optString("sexual") == "explicit" || art.optString("origin") == "censored") return null
    val url = art.text("url").takeIf { it.length in 1..512 } ?: return null
    return runCatching { animePublicUrl(url).takeIf { it.port == 443 }?.toString() }.getOrNull()
}

private fun nextMoeIntro(work: JSONObject): String {
    val intros = work.optJSONArray("intros")?.objects().orEmpty().filter { it.text("value").isNotEmpty() }
    val intro = nextMoeLocales.firstNotNullOfOrNull { locale ->
        intros.filter { it.text("lang") == locale }.minByOrNull { if (it.optBoolean("is_machine")) 1 else 0 }
    } ?: intros.firstOrNull() ?: return ""
    return Ksoup.parse(intro.text("value").take(16_384)).text().take(2_000)
}

private fun nextMoeReleaseDate(work: JSONObject): String? {
    val date = work.text("release_date").takeIf(nextMoeDate::matches) ?: return null
    return when (work.text("release_date_precision")) {
        "year" -> date.take(4)
        "month" -> date.take(7)
        else -> date
    }
}
