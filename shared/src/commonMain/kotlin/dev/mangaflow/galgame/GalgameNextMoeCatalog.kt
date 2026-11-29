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

internal const val NEXT_MOE_SOURCE = "galgame-nextmoe"
private const val NEXT_MOE_DETAIL_BLOCKS = "titles,refs,relations,credits,popularity,ratings,tags,playtimes,series,platforms,intros,covers,screenshots,characters,companies,engines,links"
private const val NEXT_MOE_EDITION_LIMIT = 24
private val nextMoeWorks = animePublicUrl("https://api.nextmoe.dev/v2/catalog/works")
private val nextMoeSite = animePublicUrl("https://developer.nextmoe.dev/")
private val nextMoeId = Regex("[1-9][0-9]{0,18}")
private val nextMoeVndbId = Regex("v[1-9][0-9]{0,12}")
private val nextMoeDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val nextMoeLocales = listOf("zh-Hans", "zh-CN", "zh", "zh-Hant", "zh-TW", "ja", "en")

internal data class GalCatalogEditionsPage(val editions: List<GalWorkEdition>, val nextCursor: String?)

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
    if (game.source != GalSource.NEXTMOE) return null
    val id = galCatalogEditionWorkId(game) ?: return null
    val url = nextMoeWorks.newBuilder().addPathSegment(id)
        .addQueryParameter("include", NEXT_MOE_DETAIL_BLOCKS)
        .addQueryParameter("nsfw", "false").addQueryParameter("spoiler", "none").build()
    return withGalCatalogHttp(context, NEXT_MOE_SOURCE) { http ->
        val data = http.json(url, AnimeSourceStage.METADATA)
        check(data.optString("id") == id) { "未萌返回了其他作品的资料。" }
        withContext(Dispatchers.Default) { listOfNotNull(parseNextMoeWork(data, detailed = true)?.copy(key = game.key)) }
    }.singleOrNull()
}

// Both forum URLs and NextMoe's public catalog use the same work ID. The editions endpoint
// owns publisher release information independently of forum resources and their file URLs.
internal suspend fun loadGalCatalogEditions(
    context: PlatformContext, game: GalOnlineGame, cursor: String? = null,
): GalCatalogEditionsPage {
    val id = requireNotNull(galCatalogEditionWorkId(game)) { "这个作品缺少有效的未萌目录编号。" }
    require(cursor == null || nextMoeCursor(cursor)) { "发行列表的续页标识已失效，请重新读取。" }
    val url = nextMoeWorks.newBuilder().addPathSegment(id).addPathSegment("releases")
        .addQueryParameter("nsfw", "false").addQueryParameter("limit", NEXT_MOE_EDITION_LIMIT.toString())
        .apply { if (cursor != null) addQueryParameter("cursor", cursor) }.build()
    return withGalCatalogHttp(context, NEXT_MOE_SOURCE) { http ->
        val page = http.json(url, AnimeSourceStage.METADATA)
        withContext(Dispatchers.Default) {
            check(page.text("object") == "list") { "未萌没有返回发行列表。" }
            val items = page.optJSONArray("items") ?: error("未萌没有返回发行条目。")
            val rows = items.objects()
            check(rows.size == items.length() && rows.size <= NEXT_MOE_EDITION_LIMIT) { "未萌返回了无效的发行列表。" }
            val next = nextMoePageCursor(page, cursor)
            val editions = rows.map { checkNotNull(nextMoeEdition(it, id)) { "未萌返回了归属无效的发行条目。" } }
            GalCatalogEditionsPage(editions.distinctBy(GalWorkEdition::id), next)
        }
    }
}

internal fun galCatalogEditionWorkId(game: GalOnlineGame): String? = when (game.source) {
    GalSource.NEXTMOE -> galNextMoePageId(game.pageUrl)?.takeIf { id ->
        !game.key.startsWith("nextmoe:") || game.key == "nextmoe:$id"
    }
    GalSource.KUNGAL -> {
        val page = game.pageUrl.toHttpUrlOrNull()
        val path = page?.pathSegments?.dropLastWhile(String::isEmpty).orEmpty()
        path.getOrNull(1)?.takeIf { id ->
            page != null && page.isHttps && page.port == 443 && page.host in setOf("www.kungal.com", "kungal.com") &&
                page.username.isEmpty() && page.password.isEmpty() && page.query == null && page.fragment == null &&
                path.size == 2 && path.first() == "galgame" && nextMoeId.matches(id) && game.key == "kungal:$id"
        }
    }
    else -> null
}

private fun nextMoeCursor(value: String): Boolean = value.length in 5..512 && value.startsWith("cur_") &&
    value.all { it.code in 33..126 }

internal fun nextMoePageCursor(page: JSONObject, previous: String?): String? {
    if (page.isNull("next_cursor")) return null
    val cursor = page.opt("next_cursor") as? String
    check(cursor != null && nextMoeCursor(cursor) && cursor != previous) { "未萌返回了无效的续页标识。" }
    return cursor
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
        rows.objects().mapNotNull { parseNextMoeWork(it) }.distinctBy(GalOnlineGame::key).take(28)
    }
}

internal fun parseNextMoeWork(work: JSONObject, detailed: Boolean = false): GalOnlineGame? {
    if (work.optString("object") != "work" || work.optString("medium") !in setOf("galgame", "doujin_game") ||
        work.optString("content_limit") != "sfw" || work.optString("content_rating") == "r18") return null
    val id = work.optString("id").takeIf(nextMoeId::matches) ?: return null
    val localTitles = nextMoeLocalized(work)
    val title = nextMoeName(work).takeIf(String::isNotEmpty) ?: return null
    val aliases = (localTitles + listOf(work.text("display_name"), work.text("latin")) +
        work.optJSONArray("titles")?.objects().orEmpty().flatMap { listOf(it.text("title"), it.text("latin")) })
        .map { it.take(200) }.filter { it.isNotEmpty() && it != title }.distinct().take(18)
    val refs = work.optJSONArray("refs")?.objects().orEmpty()
    val vndb = refs.filter { it.text("source") == "vndb" }.map { it.text("external_id") }
        .filter(nextMoeVndbId::matches).distinct().singleOrNull()
    val bangumi = refs.filter { it.text("source") == "bangumi" }.mapNotNull { it.text("external_id").toIntOrNull() }
        .filter { it > 0 }.distinct().singleOrNull()
    val companies = nextMoeCompanies(work)
    val scores = work.nextMoeRows("ratings").mapNotNull(::nextMoeScore).distinctBy(GalWorkScore::source)
    val descriptions = nextMoeDescriptions(work)
    val profile = if (detailed) nextMoeProfile(work, companies, scores, descriptions) else GalWorkProfile()

    return GalOnlineGame(
        key = "nextmoe:$id",
        source = GalSource.NEXTMOE,
        title = title,
        pageUrl = nextMoeWorkPage(id),
        cover = nextMoeArt(work.optJSONObject("cover_sfw")) ?: nextMoeArt(work.optJSONObject("cover")),
        artwork = nextMoeArt(work.optJSONObject("banner")),
        synopsis = descriptions.firstOrNull()?.text.orEmpty(),
        platformNote = "未萌 · 多源资料",
        aliases = aliases,
        vndbId = vndb,
        bangumiId = bangumi,
        released = nextMoeReleaseDate(work),
        info = GalWorkInfo(
            developer = listOf("开发", "品牌", "社团").firstNotNullOfOrNull { role ->
                companies.asSequence().filter { role in it.roles }.map(GalWorkCompany::name).distinct().take(3)
                    .joinToString("、").takeIf(String::isNotEmpty)
            },
            tags = profile.tags.map(GalWorkTag::name).take(18),
            credits = profile.credits.map { group -> "${group.role} · ${group.people.take(4).joinToString("、", transform = GalWorkCredit::name)}" }.take(14),
            screenshots = profile.images.filter { it.kind == GalWorkImageKind.SCREENSHOT }.map(GalWorkImage::url).take(8),
            ratings = scores.mapNotNull { score ->
                val scale = score.scale ?: return@mapNotNull null
                val votes = score.votes ?: return@mapNotNull null
                GalWorkRating(score.source, score.value, scale, votes)
            },
        ),
        profile = profile,
    )
}

private fun nextMoeWorkPage(id: String): String = nextMoeSite.newBuilder()
    .addPathSegments("explore/work").addPathSegment(id).build().toString()

private fun nextMoeLocalized(value: JSONObject): List<String> {
    val localized = value.optJSONObject("localized") ?: return emptyList()
    return nextMoeLocales.mapNotNull { localized.optJSONObject(it)?.text("value")?.takeIf(String::isNotEmpty) }
}

private fun nextMoeName(value: JSONObject): String =
    (nextMoeLocalized(value).firstOrNull() ?: value.text("display_name", "latin")).take(200)

private fun nextMoeProfile(
    work: JSONObject, companies: List<GalWorkCompany>, scores: List<GalWorkScore>, descriptions: List<GalWorkDescription>,
): GalWorkProfile {
    val characters = work.nextMoeRows("characters").mapNotNull(::nextMoeCharacter).distinctBy(GalWorkCharacter::id).take(160)
    val namesById = characters.filterNot(GalWorkCharacter::spoiler).associate { it.id to it.name }
    val credits = work.nextMoeRows("credits").mapNotNull { group ->
        val role = group.text("role_name").take(80).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val people = group.nextMoeRows("credits").mapNotNull personRow@{ person ->
            val characterId = person.text("character_id")
            if (characterId.isNotEmpty() && characterId !in namesById) return@personRow null
            val name = nextMoeName(person).takeIf(String::isNotEmpty) ?: return@personRow null
            GalWorkCredit(name, voiced = listOfNotNull(namesById[characterId]))
        }.distinct().take(96)
        people.takeIf { it.isNotEmpty() }?.let { GalWorkCreditGroup(role, it) }
    }.take(56)
    val tags = work.nextMoeRows("tags").asSequence().filter { it.text("spoiler") == "none" && !it.optBoolean("is_sexual") }
        .mapNotNull { tag ->
            val label = nextMoeName(tag).takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val kind = when (tag.text("tag_kind")) { "content" -> "内容"; "meta" -> "作品属性"; else -> null }
            GalWorkTag(label, kind = kind)
        }.distinct().take(120).toList()
    val links = work.nextMoeRows("links").mapNotNull { link ->
        val url = galPublicWorkUrl(link.text("url")) ?: return@mapNotNull null
        GalWorkLink(nextMoeSourceLabel(link.text("source")).ifBlank { "相关链接" }, url,
            "资料档案".takeIf { link.optBoolean("is_identity") })
    }.distinctBy(GalWorkLink::url).take(64)
    return GalWorkProfile(
        titles = nextMoeTitles(work), descriptions = descriptions, facts = nextMoeFacts(work), companies = companies,
        credits = credits, characters = characters, images = nextMoeImages(work), tags = tags,
        relations = work.nextMoeRows("relations").mapNotNull(::nextMoeRelation).distinctBy { Triple(it.page, it.title, it.relation) }.take(72),
        series = nextMoeNamedRefs(work, "series", "member_count", "个作品"),
        engines = nextMoeNamedRefs(work, "engines", "work_count", "个作品使用"),
        links = links, scores = scores,
        playtimes = work.nextMoeRows("playtimes").mapNotNull { playtime ->
            val name = nextMoeSourceLabel(playtime.text("source")).takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val minutes = playtime.nextMoeInt("minutes")?.takeIf { it > 0 } ?: return@mapNotNull null
            GalWorkPlaytime(name, minutes, playtime.nextMoeInt("vote_count"), "来源估计")
        }.distinctBy(GalWorkPlaytime::source).take(20),
    )
}

private fun nextMoeCompanies(work: JSONObject): List<GalWorkCompany> = work.nextMoeRows("companies")
    .groupBy { it.text("id") }.entries.mapNotNull { (id, rows) ->
        if (!nextMoeId.matches(id)) return@mapNotNull null
        val first = rows.first()
        val name = nextMoeName(first).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val roles = rows.mapNotNull { row ->
            when (row.text("attribution_role")) {
                "developer" -> "开发"
                "brand" -> "品牌"
                "circle" -> "社团"
                "publisher" -> "发行"
                else -> null
            }
        }.distinct()
        GalWorkCompany(name, roles, image = nextMoeArt(first.optJSONObject("logo")))
    }.take(48)

private fun nextMoeCharacter(value: JSONObject): GalWorkCharacter? {
    if (value.text("object") != "character") return null
    val id = value.text("id").takeIf(nextMoeId::matches) ?: return null
    val name = nextMoeName(value).takeIf(String::isNotEmpty) ?: return null
    val voices = value.nextMoeRows("voices").mapNotNull { person ->
        val voice = nextMoeName(person).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val note = person.text("note").take(72).takeIf(String::isNotEmpty)
        GalWorkCredit(note?.let { "$voice（$it）" } ?: voice)
    }.distinct().take(32)
    val role = when (value.text("roster_role")) { "main" -> "主角"; "secondary" -> "配角"; "appears" -> "登场"; else -> null }
    fun characterArt(key: String) = value.optJSONObject(key)?.takeIf {
        it.text("sexual") in setOf("", "safe") && it.text("violence") in setOf("", "tame")
    }?.let(::nextMoeArt)
    return GalWorkCharacter(
        id = id, name = name, original = value.text("display_name").take(200).takeIf { it.isNotEmpty() && it != name }, role = role,
        portrait = characterArt("image"), figure = characterArt("figure"),
        voices = voices, spoiler = value.text("spoiler") != "none",
    )
}

private fun nextMoeRelation(relation: JSONObject): GalWorkRelation? {
    val target = relation.optJSONObject("work") ?: return null
    if (target.text("object") != "work" || target.text("content_limit") != "sfw" || target.text("content_rating") == "r18") return null
    if (!nextMoeId.matches(target.text("id"))) return null
    val title = nextMoeName(target).takeIf(String::isNotEmpty) ?: return null
    val label = relation.text("phrase", "relation_type").take(100).takeIf(String::isNotEmpty) ?: return null
    // The official explorer only links related Galgame works. Other media remain named relationships.
    val game = target.takeIf { it.text("medium") == "galgame" }?.let { parseNextMoeWork(it) }
    val medium = when (target.text("medium")) {
        "anime" -> "动画"
        "manga" -> "漫画"
        "novel" -> "小说"
        "doujin_game" -> "同人游戏"
        "music" -> "音乐"
        "asmr" -> "ASMR"
        else -> null
    }
    return GalWorkRelation(title, listOfNotNull(label, medium).joinToString(" · "), target = game, page = game?.pageUrl,
        cover = nextMoeArt(target.optJSONObject("cover")), released = nextMoeReleaseDate(target))
}

private fun nextMoeNamedRefs(work: JSONObject, field: String, count: String, unit: String): List<GalWorkLink> =
    work.nextMoeRows(field).distinctBy { it.text("id") }.mapNotNull { item ->
        if (!nextMoeId.matches(item.text("id"))) return@mapNotNull null
        val name = nextMoeName(item).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        GalWorkLink(name, null, item.nextMoeInt(count)?.let { "$it $unit" })
    }.take(48)

private fun nextMoeImages(work: JSONObject): List<GalWorkImage> = buildList<GalWorkImage> {
    fun include(image: JSONObject?, kind: GalWorkImageKind, label: String? = null) {
        val url = nextMoeArt(image) ?: return
        add(GalWorkImage(url, kind, label, image?.text("source")?.let(::nextMoeSourceLabel)?.takeIf(String::isNotEmpty)))
    }
    val banner = work.optJSONObject("banner")
    include(banner, if (banner?.text("origin") == "screenshot") GalWorkImageKind.SCREENSHOT else GalWorkImageKind.ARTWORK)
    include(work.optJSONObject("cover_sfw")?.takeIf { nextMoeArt(it) != null } ?: work.optJSONObject("cover"), GalWorkImageKind.COVER)
    work.nextMoeRows("covers").asSequence().filter { it.text("sexual") == "safe" }.take(80).forEach { image ->
        val label = when (image.text("cover_kind")) {
            "main" -> "主封面"
            "dig" -> "数字版封面"
            "pkgfront" -> "包装正面"
            "pkgback" -> "包装背面"
            else -> null
        }
        include(image, GalWorkImageKind.COVER, label)
    }
    work.nextMoeRows("screenshots").asSequence().filter { it.text("sexual") == "safe" }.take(128).forEach { image ->
        include(image, GalWorkImageKind.SCREENSHOT, image.text("caption").take(200).takeIf(String::isNotEmpty))
    }
}.distinctBy(GalWorkImage::url)

private fun nextMoeFacts(work: JSONObject): List<GalWorkFact> = buildList {
    val medium = when (work.text("medium")) { "galgame" -> "视觉小说"; "doujin_game" -> "同人游戏"; else -> null }
    val release = when (work.text("release_status")) {
        "released" -> "已发售"
        "dated" -> "已定档"
        "announced" -> "已公布"
        "cancelled" -> "发行取消"
        else -> null
    }
    val age = when (work.text("content_rating")) { "all_ages" -> "全年龄"; "sensitive" -> "敏感内容"; "r18" -> "R18"; else -> null }
    val platforms = work.nextMoeRows("platforms").mapNotNull { nextMoePlatform(it.text("platform")) }.distinct().take(18)
    medium?.let { add(GalWorkFact("类型", it)) }
    release?.let { add(GalWorkFact("发行状态", it)) }
    age?.let { add(GalWorkFact("内容分级", it)) }
    nextMoeLanguage(work.text("olang"))?.let { add(GalWorkFact("原始语言", it)) }
    if (platforms.isNotEmpty()) add(GalWorkFact("发行平台", platforms.joinToString(" / ")))
    if (work.optBoolean("single_ending")) add(GalWorkFact("结局", "单结局"))
    work.nextMoeRows("popularity").mapNotNull { row ->
        val origin = nextMoeSourceLabel(row.text("source")).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val metric = when (row.text("metric")) {
            "favorites" -> "收藏"
            "downloads" -> "下载量"
            "wishlist" -> "愿望单"
            "reviews" -> "评论数"
            "bgm_wish" -> "想玩"
            "bgm_collect" -> "玩过"
            "bgm_doing" -> "在玩"
            "bgm_on_hold" -> "搁置"
            "bgm_dropped" -> "抛弃"
            else -> return@mapNotNull null
        }
        val value = row.optLong("value", -1L).takeIf { it >= 0 } ?: return@mapNotNull null
        GalWorkFact("$origin · $metric", value.toString())
    }.distinctBy(GalWorkFact::label).take(20).forEach { add(it) }
}

private fun nextMoeScore(value: JSONObject): GalWorkScore? {
    val source = value.text("source")
    val label = nextMoeSourceLabel(source).takeIf(String::isNotEmpty) ?: return null
    val scale = when (source) {
        "nextmoe", "vndb", "bangumi" -> 10
        "dlsite" -> 5
        "erogamescape", "howlongtobeat" -> 100
        else -> null
    }
    fun validScore(score: Double): Boolean = score.isFinite() && score >= 0.0 && (scale == null || score <= scale)
    val score = value.optDouble("score").takeIf(::validScore) ?: return null
    val votes = value.nextMoeInt("vote_count")
    val histogram = value.nextMoeRows("distribution").mapNotNull { row ->
        val bucket = row.optDouble("score").takeIf(::validScore) ?: return@mapNotNull null
        val count = row.nextMoeInt("count")?.takeIf { it > 0 } ?: return@mapNotNull null
        GalWorkScoreBucket(bucket, count)
    }.distinctBy(GalWorkScoreBucket::value).sortedBy(GalWorkScoreBucket::value).take(128)
    val stats = value.optJSONObject("stats")
    val note = listOf("average" to "均值", "stdev" to "标准差", "min" to "最低", "max" to "最高").mapNotNull { (key, title) ->
        stats?.optDouble(key)?.takeIf { it.isFinite() && it >= 0.0 }?.let { "$title $it" }
    }.joinToString(" · ").takeIf(String::isNotEmpty)
    return GalWorkScore(label, score, scale, votes, value.nextMoeInt("rank")?.takeIf { it > 0 }, histogram, note)
}

private fun nextMoeArt(image: JSONObject?): String? {
    val art = image ?: return null
    if (art.optString("sexual") == "explicit" || art.optString("origin") == "censored" || art.optString("source") == "censored") return null
    val url = art.text("url").takeIf { it.length in 1..512 } ?: return null
    return runCatching { animePublicUrl(url).takeIf { it.port == 443 }?.toString() }.getOrNull()
}

private fun nextMoeDescriptions(work: JSONObject): List<GalWorkDescription> = work.nextMoeRows("intros").sortedWith(
    compareBy<JSONObject> { nextMoeLocales.indexOf(it.text("lang")).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
        .thenBy { it.optBoolean("is_machine") },
).mapNotNull { intro ->
    val raw = intro.text("value").take(24_000).takeIf(String::isNotEmpty) ?: return@mapNotNull null
    val text = if ('<' in raw) {
        val document = Ksoup.parse(raw)
        val paragraphs = document.select("p").map { it.text().trim() }.filter(String::isNotEmpty)
        if (paragraphs.isEmpty()) document.text() else paragraphs.joinToString("\n\n")
    } else raw
    if (text.isBlank()) return@mapNotNull null
    GalWorkDescription(text.take(8_000), nextMoeLanguage(intro.text("lang")),
        nextMoeSourceLabel(intro.text("source")).takeIf(String::isNotEmpty), intro.optBoolean("is_machine"))
}.distinct().take(32)

private fun nextMoeTitles(work: JSONObject): List<GalWorkTitle> = buildList<GalWorkTitle> {
    work.nextMoeRows("titles").forEach { row ->
        val title = row.text("title").take(200).takeIf(String::isNotEmpty) ?: return@forEach
        val language = nextMoeLanguage(row.text("lang"))
        val kind = when (row.text("title_kind")) { "official" -> "正式名"; "alias" -> "别名"; "abbreviation" -> "简称"; else -> null }
        val role = listOfNotNull(kind, "机翻".takeIf { row.optBoolean("is_machine") }).joinToString(" · ").takeIf(String::isNotEmpty)
        add(GalWorkTitle(title, language, role))
        row.text("latin").take(200).takeIf { it.isNotEmpty() && it != title }?.let { add(GalWorkTitle(it, language, "罗马字")) }
    }
    if (isEmpty()) {
        work.text("display_name").take(200).takeIf(String::isNotEmpty)?.let { add(GalWorkTitle(it)) }
    }
}.distinct().take(64)

private fun nextMoeEdition(release: JSONObject, workId: String): GalWorkEdition? {
    if (release.text("object") != "release" || !release.isNull("work_id") && release.text("work_id") != workId) return null
    val id = release.text("id").takeIf(nextMoeId::matches) ?: return null
    val kind = when (release.text("release_kind")) {
        "default" -> "通常版"
        "digital" -> "数字版"
        "physical" -> "实体版"
        "trial" -> "试玩版"
        "patch" -> "补丁"
        else -> null
    }
    val title = release.text("title").take(200).ifEmpty { kind ?: "发行记录" }
    val notes = buildList {
        when (release.opt("official")) {
            true -> add("官方发行")
            false -> add("非官方发行")
        }
        when (release.opt("freeware")) {
            true -> add("免费发行")
            false -> add("付费发行")
        }
        release.nextMoeInt("min_age")?.takeIf { it in 0..18 }?.let { add(if (it == 0) "全年龄" else "$it+") }
        nextMoeLanguage(release.text("lang"))?.let { add("原始语言 · $it") }
        release.optJSONObject("engine")?.let(::nextMoeName)?.takeIf(String::isNotEmpty)?.let { add("引擎 · $it") }
    }
    // A VNDB release ID is a typed page identity. Other upstream references sometimes
    // use non-page codes so remain metadata until the catalog supplies a URL for them.
    val links = release.nextMoeRows("refs").mapNotNull { ref ->
        val external = ref.text("external_id")
        if (ref.text("source") == "vndb" && nextMoeVndbReleaseId.matches(external))
            GalWorkLink("VNDB 发行档案", "https://vndb.org/$external")
        else null
    }.distinctBy(GalWorkLink::url).take(12)
    return GalWorkEdition(
        id = id, title = title, released = release.text("date").takeIf(nextMoeDate::matches),
        platforms = (release.nextMoeStrings("platforms") + release.text("platform")).mapNotNull(::nextMoePlatform).distinct().take(20),
        languages = release.nextMoeStrings("languages").mapNotNull(::nextMoeLanguage).distinct().take(24),
        kind = kind, links = links, notes = notes,
    )
}

private val nextMoeVndbReleaseId = Regex("r[1-9][0-9]{0,12}")

private fun nextMoeLanguage(value: String): String? = when (value.lowercase()) {
    "zh" -> "中文"
    "zh-cn", "zh-hans" -> "简体中文"
    "zh-tw", "zh-hk", "zh-hant" -> "繁体中文"
    "ja" -> "日语"
    "en" -> "英语"
    "ko" -> "韩语"
    "fr" -> "法语"
    "de" -> "德语"
    "es" -> "西班牙语"
    "ru" -> "俄语"
    else -> value.take(32).takeIf(String::isNotEmpty)
}

private fun nextMoePlatform(value: String): String? = when (value.lowercase()) {
    "win", "windows" -> "Windows"
    "and", "android" -> "Android"
    "ios" -> "iOS"
    "mac", "macos" -> "macOS"
    "lin", "linux" -> "Linux"
    "web" -> "网页"
    "swi", "switch" -> "Switch"
    else -> value.take(64).takeIf(String::isNotEmpty)
}

internal fun nextMoeSourceLabel(value: String): String = when (value) {
    "nextmoe" -> "未萌"
    "vndb" -> "VNDB"
    "bangumi" -> "Bangumi"
    "dlsite" -> "DLsite"
    "erogamescape" -> "批评空间"
    "howlongtobeat" -> "HowLongToBeat"
    "getchu" -> "Getchu"
    "cien" -> "Ci-en"
    "steam" -> "Steam"
    "official", "homepage" -> "官网"
    "ai_redraw" -> "AI 重绘"
    else -> value.take(64)
}

private fun JSONObject.nextMoeRows(key: String): List<JSONObject> = optJSONArray(key)?.objects().orEmpty()

private fun JSONObject.nextMoeStrings(key: String): List<String> {
    val values = optJSONArray(key) ?: return emptyList()
    return (0 until values.length()).mapNotNull { index -> (values.opt(index) as? String)?.trim()?.takeIf(String::isNotEmpty) }
}

private fun JSONObject.nextMoeInt(key: String): Int? = optLong(key, -1L).takeIf { it in 0L..Int.MAX_VALUE.toLong() }?.toInt()

private fun nextMoeReleaseDate(work: JSONObject): String? {
    val date = work.text("release_date").takeIf(nextMoeDate::matches) ?: return null
    return when (work.text("release_date_precision")) {
        "year" -> date.take(4)
        "month" -> date.take(7)
        else -> date
    }
}
