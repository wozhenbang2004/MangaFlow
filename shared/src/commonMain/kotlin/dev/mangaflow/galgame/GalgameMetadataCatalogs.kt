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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
private const val VNDB_ROUTE = "galgame-vndb"
private const val YMGAL_ROUTE = "galgame-ymgal"
private const val VNDB_SUMMARY_FIELDS = "title,alttitle,titles{lang,title,latin,official,main},aliases,released,description,platforms," +
    "rating,votecount,image{url,sexual,violence,votecount}"
private const val VNDB_DETAIL_FIELDS = VNDB_SUMMARY_FIELDS + ",olang,languages,devstatus,length_minutes,length_votes," +
    "developers{id,name,original},tags{id,name,category,spoiler,lie,rating},staff{id,role,name,original}," +
    "va.staff{id,name,original},va.character.id,screenshots{url,sexual,violence,votecount}," +
    "relations{id,title,alttitle,released,relation,relation_official},extlinks{url,label,name}"
private const val VNDB_CHARACTER_FIELDS = "name,original,description,image{url,sexual,violence,votecount},vns{id,role,spoiler}"
private const val VNDB_RELEASE_FIELDS = "title,alttitle,released,platforms,languages{lang,title,mtl},vns{id,rtype}," +
    "official,freeware,patch,engine,voiced,minage,producers{name,original,developer,publisher},extlinks{url,label,name}"
private val vndbApi = animePublicUrl("https://api.vndb.org/kana/")
private val ymgalSite = animePublicUrl("https://www.ymgal.games/")
private val vndbIdPattern = Regex("v[1-9][0-9]{0,11}")
private val vndbCharacterId = Regex("c[1-9][0-9]{0,11}")
private val vndbReleaseId = Regex("r[1-9][0-9]{0,11}")
private val vndbStaffId = Regex("s[1-9][0-9]{0,11}")
private val vndbProducerId = Regex("p[1-9][0-9]{0,11}")
private val vndbTagId = Regex("g[1-9][0-9]{0,11}")
private val ymgalIdPattern = Regex("ga[1-9][0-9]{0,17}", RegexOption.IGNORE_CASE)
private val releaseDatePattern = Regex("[0-9]{4}(?:-(?:0[1-9]|1[0-2])(?:-(?:0[1-9]|[12][0-9]|3[01]))?)?")
private val vndbSpoiler = Regex("\\[spoiler\\][\\s\\S]*?(?:\\[/spoiler\\]|$)", RegexOption.IGNORE_CASE)
private val vndbMarkup = Regex("\\[/?(?:url|quote|raw|code|b|i|u|s)(?:=[^\\]\\r\\n]*)?]", RegexOption.IGNORE_CASE)
private val vndbCatalog = GalMetadataCatalogNetwork(VNDB_ROUTE, "VNDB", minGapMillis = 1_600L)
private val ymgalCatalog = GalMetadataCatalogNetwork(YMGAL_ROUTE, "月幕 Galgame", minGapMillis = 850L)

internal fun galVndbWorkPage(raw: String): String? = vndbIdFromPage(raw)?.let { "https://vndb.org/$it" }

private fun vndbIdFromPage(raw: String): String? = raw.toCatalogUrl()?.takeIf { it.host == "vndb.org" }
    ?.encodedPath?.removePrefix("/")?.removeSuffix("/")?.takeIf(vndbIdPattern::matches)

private fun ymgalIdFromPage(raw: String): String? = raw.toCatalogUrl()?.takeIf { it.host in setOf("www.ymgal.games", "ymgal.games") }
    ?.encodedPath?.removePrefix("/")?.removeSuffix("/")?.takeIf(ymgalIdPattern::matches)?.drop(2)

internal fun galYmgalWorkPage(raw: String): String? = ymgalIdFromPage(raw)?.let { "https://www.ymgal.games/GA$it" }

// VNDB Kana's public visual novel query: https://api.vndb.org/kana#post-vn
internal suspend fun browseGalVndb(context: PlatformContext, query: String): List<GalOnlineGame> {
    val term = query.trim().take(160)
    val id = term.lowercase().takeIf(vndbIdPattern::matches) ?: vndbIdFromPage(term)
    val filter = when {
        id != null -> JSONArray(listOf("id", "=", id))
        term.isNotEmpty() -> JSONArray(listOf("search", "~", term))
        else -> JSONArray(listOf("votecount", ">", 0))
    }
    val sort = if (term.isEmpty()) "votecount" else if (id == null) "searchrank" else "id"
    val rows = vndbRows(context, "vn", filter, VNDB_SUMMARY_FIELDS, if (id == null) CATALOG_PAGE_LIMIT else 1, sort,
        reverse = term.isEmpty())
    return withContext(Dispatchers.Default) {
        rows.mapNotNull(::vndbGame).filter { id == null || it.vndbId == id }.distinctBy(GalOnlineGame::key)
    }
}

internal suspend fun loadGalVndbDetail(
    context: PlatformContext, game: GalOnlineGame, onPartial: (GalOnlineGame) -> Unit = {},
): GalOnlineGame = coroutineScope {
    require(game.source == GalSource.VNDB)
    val id = requireNotNull(vndbIdFromPage(game.pageUrl)) { "VNDB 作品地址无效。" }
    val routes = DownloadRoutingStore.get(context)
    val route = routes.sourceSnapshot(VNDB_ROUTE)
    val exactId = JSONArray(listOf("id", "=", id))
    val work = vndbRows(context, "vn", exactId, VNDB_DETAIL_FIELDS, 1, "id", pinnedRoute = route)
        .singleOrNull()?.takeIf { it.text("id") == id } ?: error("VNDB 未返回这部作品的资料。")
    val base = withContext(Dispatchers.Default) {
        val fresh = vndbGame(work) ?: error("VNDB 作品缺少标题。")
        fresh.copy(key = game.key, aliases = catalogAliases(fresh.title, game.aliases + fresh.aliases),
            profile = vndbProfile(work, fresh).copy(characters = game.profile.characters,
                editions = game.profile.editions, engines = game.profile.engines))
    }
    check(routes.sourceSnapshot(VNDB_ROUTE) == route) { "网络线路已变更，请重新加载 VNDB。" }
    onPartial(base)
    val selectedWork = JSONArray(listOf("vn", "=", exactId))
    val cast = async {
        galOptionalWorkSection {
            val rows = vndbRows(context, "character", selectedWork, VNDB_CHARACTER_FIELDS, 36, "id", pinnedRoute = route)
            withContext(Dispatchers.Default) { vndbCast(id, rows, work) }
        }
    }
    val editions = async {
        galOptionalWorkSection {
            val rows = vndbRows(context, "release", selectedWork, VNDB_RELEASE_FIELDS, 40, "released", pinnedRoute = route)
            withContext(Dispatchers.Default) { vndbEditions(id, rows) }
        }
    }
    val characters = cast.await()
    val withCast = base.copy(profile = base.profile.copy(characters = characters ?: base.profile.characters,
        credits = characters?.let { appendGalCastCredits(base.profile.credits, it) } ?: base.profile.credits))
    check(routes.sourceSnapshot(VNDB_ROUTE) == route) { "网络线路已变更，请重新加载 VNDB。" }
    if (characters != null) onPartial(withCast)
    val releases = editions.await()
    check(routes.sourceSnapshot(VNDB_ROUTE) == route) { "网络线路已变更，请重新加载 VNDB。" }
    withCast.copy(profile = withCast.profile.copy(editions = releases?.first ?: withCast.profile.editions,
        engines = releases?.second ?: withCast.profile.engines, warnings = listOfNotNull(
            "VNDB 角色资料暂不可用。".takeIf { characters == null },
            "VNDB 发行版本暂不可用。".takeIf { releases == null },
        )))
}

private suspend fun vndbRows(
    context: PlatformContext, endpoint: String, filter: JSONArray, fields: String, limit: Int, sort: String,
    reverse: Boolean = false, pinnedRoute: DownloadRouteSnapshot? = null,
): List<JSONObject> = vndbCatalog.read(context, pinnedRoute) { route ->
    val payload = JSONObject().put("filters", filter).put("fields", fields).put("results", limit)
        .put("sort", sort).put("reverse", reverse)
    val url = vndbApi.newBuilder().addPathSegment(endpoint).build()
    val request = metadataRequest(url).post(payload.toString().toRequestBody("application/json".toMediaType())).build()
    val body = vndbCatalog.http.request(request, "VNDB 查询", pinnedRoute = route, maximumBytes = MAX_CATALOG_BYTES).text
    withContext(Dispatchers.Default) {
        JSONObject(body).optJSONArray("results")?.objects()?.take(limit) ?: error("VNDB 没有返回资料列表。")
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
    val platforms = vndbPlatforms(entry.optJSONArray("platforms")).take(4).joinToString(" / ").takeIf(String::isNotEmpty)
    return GalOnlineGame(
        key = "vndb:$id",
        source = GalSource.VNDB,
        title = title,
        pageUrl = "https://vndb.org/$id",
        cover = entry.optJSONObject("image")?.let(::vndbPublicArtwork),
        synopsis = vndbPlain(entry.text("description"), 1_500),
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
        val role = vndbCreditRole(person.text("role")) ?: return@mapNotNull null
        vndbCredit(person)?.let { "$role · ${it.name}" }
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

private fun vndbProfile(entry: JSONObject, game: GalOnlineGame): GalWorkProfile {
    val titles = entry.catalogRows("titles").flatMap { row ->
        val lang = catalogLanguage(row.text("lang"))
        listOfNotNull(
            row.text("title").take(200).takeIf(String::isNotEmpty)?.let {
                GalWorkTitle(it, lang, if (row.optBoolean("main")) "原名" else if (row.optBoolean("official")) "官方名" else null)
            },
            row.text("latin").take(200).takeIf { it.isNotEmpty() && it != row.text("title") }
                ?.let { GalWorkTitle(it, lang, "罗马字") },
        )
    } + entry.optJSONArray("aliases").strings().map { GalWorkTitle(it.take(200), role = "别名") }
    val platforms = vndbPlatforms(entry.optJSONArray("platforms"))
    val languages = entry.optJSONArray("languages").strings().mapNotNull(::catalogLanguage).distinct().take(24)
    val status = when (entry.optInt("devstatus", -1)) {
        0 -> "已完成"
        1 -> "开发中"
        2 -> "已取消"
        else -> null
    }
    val tags = entry.catalogRows("tags").filter {
        it.optInt("spoiler", -1) == 0 && !it.optBoolean("lie") && it.text("category") in setOf("cont", "tech")
    }.sortedByDescending { it.optDouble("rating", 0.0) }.mapNotNull { row ->
        val name = row.text("name").take(80).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val page = row.text("id").takeIf(vndbTagId::matches)?.let { "https://vndb.org/$it" }
        GalWorkTag(name, if (row.text("category") == "tech") "玩法与技术" else "内容", page)
    }.distinctBy(GalWorkTag::name).take(40)
    val staff = entry.catalogRows("staff").mapNotNull { row ->
        val role = vndbCreditRole(row.text("role")) ?: return@mapNotNull null
        vndbCredit(row)?.let { role to it }
    }
    val actors = entry.catalogRows("va").mapNotNull { it.optJSONObject("staff")?.let(::vndbCredit) }
    val relations = entry.catalogRows("relations").mapNotNull { row ->
        val id = row.text("id").takeIf { vndbIdPattern.matches(it) && it != game.vndbId } ?: return@mapNotNull null
        val relation = row.text("relation").takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val name = row.text("alttitle", "title").take(200).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val page = "https://vndb.org/$id"
        val released = row.text("released").takeIf(releaseDatePattern::matches)
        val target = GalOnlineGame("vndb:$id", GalSource.VNDB, name, page, vndbId = id, released = released)
        val label = vndbRelationship(relation) + if (!row.optBoolean("relation_official", true)) " · 非官方" else ""
        GalWorkRelation(name, label, target, page, released = released)
    }.distinctBy { it.page to it.relation }.take(32)
    return GalWorkProfile(
        titles = titles.filter { it.name.isNotBlank() }.distinctBy { it.name.lowercase() to it.language }.take(32),
        descriptions = listOfNotNull(vndbPlain(entry.text("description"), 3_000).takeIf(String::isNotEmpty)
            ?.let { GalWorkDescription(it, source = "VNDB") }),
        facts = listOfNotNull(
            status?.let { GalWorkFact("开发状态", it) },
            catalogLanguage(entry.text("olang"))?.let { GalWorkFact("原作语言", it) },
            platforms.takeIf { it.isNotEmpty() }?.let { GalWorkFact("发行平台", it.joinToString(" / ")) },
            languages.takeIf { it.isNotEmpty() }?.let { GalWorkFact("可用语言", it.joinToString(" / ")) },
        ),
        companies = entry.catalogRows("developers").mapNotNull { row ->
            val name = row.text("original", "name").take(100).takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val page = row.text("id").takeIf(vndbProducerId::matches)?.let { "https://vndb.org/$it" }
            GalWorkCompany(name, listOf("开发"), page)
        }.distinctBy(GalWorkCompany::name).take(16),
        credits = groupGalWorkCredits(staff + actors.map { "声优" to it }),
        images = listOfNotNull(game.cover?.let { GalWorkImage(it, GalWorkImageKind.COVER, source = "VNDB") }) +
            game.info.screenshots.map { GalWorkImage(it, GalWorkImageKind.SCREENSHOT, source = "VNDB") },
        tags = tags,
        relations = relations,
        links = vndbLinks(entry),
        scores = game.info.ratings.map { GalWorkScore(it.source, it.value, it.scale, it.votes, note = "贝叶斯评分") },
        playtimes = listOfNotNull(entry.optInt("length_minutes").takeIf { it > 0 && entry.optInt("length_votes") > 0 }
            ?.let { GalWorkPlaytime("VNDB", it, entry.optInt("length_votes"), "用户记录均值") }),
    )
}

private fun vndbCast(id: String, rows: List<JSONObject>, work: JSONObject): List<GalWorkCharacter> {
    val voices = work.catalogRows("va").mapNotNull { row ->
        val character = row.optJSONObject("character")?.text("id")?.takeIf(vndbCharacterId::matches) ?: return@mapNotNull null
        row.optJSONObject("staff")?.let(::vndbCredit)?.let { character to it }
    }.groupBy({ it.first }, { it.second })
    val roleNames = mapOf("main" to "主角", "primary" to "主要角色", "side" to "配角", "appears" to "客串")
    return rows.mapNotNull { row ->
        val character = row.text("id").takeIf(vndbCharacterId::matches) ?: return@mapNotNull null
        val name = row.text("name", "original").take(100).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val roles = row.catalogRows("vns").filter { it.text("id") == id && it.optInt("spoiler", -1) == 0 }
            .map { it.text("role") }
        val role = roleNames.keys.firstOrNull { it in roles } ?: return@mapNotNull null
        GalWorkCharacter(character, name, row.text("original").take(100).takeIf { it.isNotEmpty() && it != name },
            roleNames[role], portrait = row.optJSONObject("image")?.let(::vndbPublicArtwork), page = "https://vndb.org/$character",
            voices = voices[character].orEmpty().distinct().take(8).map { it.copy(voiced = listOf(name)) },
            description = vndbPlain(row.text("description"), 700).takeIf(String::isNotEmpty))
    }.distinctBy(GalWorkCharacter::id).sortedBy { roleNames.values.indexOf(it.role.orEmpty()) }.take(32)
}

private fun vndbEditions(id: String, rows: List<JSONObject>): Pair<List<GalWorkEdition>, List<GalWorkLink>> {
    val engines = linkedSetOf<String>()
    val editions = rows.mapNotNull { row ->
        val release = row.text("id").takeIf(vndbReleaseId::matches) ?: return@mapNotNull null
        val owner = row.catalogRows("vns").firstOrNull { it.text("id") == id } ?: return@mapNotNull null
        val languages = row.catalogRows("languages")
        val localized = languages.firstOrNull { it.text("lang").startsWith("zh", ignoreCase = true) && it.text("title").isNotEmpty() }
        val title = (localized?.text("title") ?: row.text("alttitle", "title")).take(200)
            .takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val kind = when {
            row.optBoolean("patch") -> "补丁"
            owner.text("rtype") == "trial" -> "试玩版"
            owner.text("rtype") == "partial" -> "部分内容"
            owner.text("rtype") == "complete" -> "完整版"
            else -> null
        }
        val engine = row.text("engine").take(80).takeIf(String::isNotEmpty)?.also { engines += it }
        GalWorkEdition(
            id = "vndb:$release", title = title, released = row.text("released").takeIf(releaseDatePattern::matches),
            platforms = vndbPlatforms(row.optJSONArray("platforms")),
            languages = languages.mapNotNull { language -> catalogLanguage(language.text("lang"))?.let {
                if (language.optBoolean("mtl")) "$it（机翻）" else it
            } }.distinct().take(24),
            kind = kind,
            companies = row.catalogRows("producers").filter { it.optBoolean("developer") || it.optBoolean("publisher") }
                .map { it.text("original", "name").take(100) }.filter(String::isNotEmpty).distinct().take(10),
            links = listOf(GalWorkLink("VNDB 发行档案", "https://vndb.org/$release")) + vndbLinks(row),
            notes = listOfNotNull(
                "官方发行".takeIf { row.optBoolean("official") }, "免费版".takeIf { row.optBoolean("freeware") }, engine,
                row.optInt("minage", -1).takeIf { it in 0..21 }?.let { if (it == 0) "全年龄" else "$it+" },
                when (row.optInt("voiced")) {
                    1 -> "无配音"
                    3 -> "部分配音"
                    4 -> "全配音"
                    else -> null
                },
            ),
        )
    }.distinctBy(GalWorkEdition::id)
    return editions to engines.map { GalWorkLink(it, null) }
}

private fun vndbCredit(row: JSONObject): GalWorkCredit? {
    val name = row.text("original", "name").take(100).takeIf(String::isNotEmpty) ?: return null
    val page = row.text("id").takeIf(vndbStaffId::matches)?.let { "https://vndb.org/$it" }
    return GalWorkCredit(name, page)
}

private fun vndbCreditRole(code: String): String? = when (code) {
    "scenario" -> "剧本"
    "art" -> "原画"
    "chardesign" -> "角色设计"
    "music" -> "作曲"
    "songs" -> "演唱"
    "director" -> "导演"
    "translator" -> "翻译"
    "editor" -> "编辑"
    "qa" -> "测试"
    "staff" -> "制作人员"
    else -> null
}

private fun vndbRelationship(code: String) = when (code) {
    "seq" -> "续作"
    "preq" -> "前作"
    "set" -> "同世界观"
    "side" -> "外传"
    "par" -> "本篇"
    "alt" -> "平行版本"
    "char" -> "共通角色"
    "ser" -> "同系列"
    "fan" -> "同人作品"
    "orig" -> "原作"
    else -> "关联作品"
}

private fun vndbLinks(row: JSONObject): List<GalWorkLink> = row.catalogRows("extlinks").mapNotNull { link ->
    val url = catalogExternalLink(link.text("url")) ?: return@mapNotNull null
    val name = link.text("label", "name").take(100).takeIf(String::isNotEmpty) ?: return@mapNotNull null
    GalWorkLink(name, url)
}.distinctBy(GalWorkLink::url).take(18)

private fun vndbPlatforms(entries: JSONArray?): List<String> = entries.strings().mapNotNull { code ->
    when (code) {
        "win" -> "Windows"
        "and" -> "Android"
        "ios" -> "iOS"
        "mac" -> "macOS"
        "lin" -> "Linux"
        "web" -> "网页版"
        "swi" -> "Switch"
        "ps1", "ps2", "ps3", "ps4", "ps5", "psp", "psv", "dos" -> code.uppercase()
        "x360" -> "Xbox 360"
        else -> code.takeIf { it.length in 1..24 }
    }
}.distinct().take(24)

private fun vndbPlain(value: String, limit: Int): String =
    value.take(8_000).replace(vndbSpoiler, "").replace(vndbMarkup, "").trim().take(limit)

// 月幕 Galgame public game archives v1: https://www.ymgal.games/developer
internal suspend fun browseGalYmgal(context: PlatformContext, query: String): List<GalOnlineGame> {
    val term = query.trim().take(95)
    val id = term.takeIf(ymgalIdPattern::matches)?.drop(2) ?: ymgalIdFromPage(term)
    val searching = term.isNotEmpty()
    return ymgalCatalog.read(context) { route ->
        if (id != null) {
            val archive = requestYmgalArchive(route, id)
            return@read withContext(Dispatchers.Default) { listOfNotNull(archive.optJSONObject("game")?.let { ymgalGame(it) }) }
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

internal suspend fun loadGalYmgalDetail(
    context: PlatformContext, game: GalOnlineGame, onPartial: (GalOnlineGame) -> Unit = {},
): GalOnlineGame {
    require(game.source == GalSource.YMGAL)
    val id = requireNotNull(ymgalIdFromPage(game.pageUrl)) { "月幕 Galgame 作品地址无效。" }
    val routes = DownloadRoutingStore.get(context)
    val route = routes.sourceSnapshot(YMGAL_ROUTE)
    val archive = ymgalCatalog.read(context, route) { requestYmgalArchive(it, id) }
    val row = archive.getJSONObject("game")
    val base = withContext(Dispatchers.Default) {
        val fresh = ymgalGame(row) ?: error("月幕 Galgame 作品资料暂不可用。")
        fresh.copy(
            key = game.key,
            aliases = catalogAliases(fresh.title, game.aliases + fresh.aliases),
            info = fresh.info.copy(developer = fresh.info.developer ?: game.info.developer),
            profile = ymgalProfile(row, archive, fresh),
        )
    }
    val orgId = ymgalNumericId(row.text("developerId")) ?: return base
    check(routes.sourceSnapshot(YMGAL_ROUTE) == route) { "网络线路已变更，请重新加载月幕资料。" }
    onPartial(base.copy(profile = base.profile.copy(companies = base.profile.companies.ifEmpty { game.profile.companies })))
    val org = galOptionalWorkSection {
        ymgalCatalog.read(context, route) {
            val url = ymgalSite.newBuilder().addPathSegments("open/archive").addQueryParameter("orgId", orgId).build()
            val response = requestYmgalData(it, url) as? JSONObject ?: error("月幕 Galgame 没有返回制作机构。")
            val data = response.optJSONObject("org")?.takeIf { result -> result.text("orgId") == orgId }
                ?: error("月幕 Galgame 制作机构不匹配。")
            val name = data.text("chineseName", "name").take(100).takeIf(String::isNotEmpty)
                ?: error("月幕 Galgame 制作机构缺少名称。")
            GalWorkCompany(name, listOf("开发"), "https://www.ymgal.games/OA$orgId", ymgalArtwork(data.text("mainImg")))
        }
    }
    check(routes.sourceSnapshot(YMGAL_ROUTE) == route) { "网络线路已变更，请重新加载月幕资料。" }
    return base.copy(
        info = base.info.copy(developer = org?.name ?: base.info.developer),
        profile = base.profile.copy(companies = listOfNotNull(org).ifEmpty { base.profile.companies.ifEmpty { game.profile.companies } },
            warnings = listOfNotNull("月幕 Galgame 制作机构资料暂不可用。".takeIf { org == null })),
    )
}

private suspend fun requestYmgalArchive(route: DownloadRouteSnapshot, id: String): JSONObject {
    val url = ymgalSite.newBuilder().addPathSegments("open/archive").addQueryParameter("gid", id).build()
    val data = requestYmgalData(route, url) as? JSONObject ?: error("月幕 Galgame 没有返回作品资料。")
    check(data.optJSONObject("game")?.text("gid") == id) { "月幕 Galgame 返回了另一部作品的资料。" }
    return data
}

private fun ymgalGame(entry: JSONObject): GalOnlineGame? {
    val id = entry.text("gid", "id").takeIf { it.toLongOrNull()?.let { number -> number > 0 } == true && "ga$it".matches(ymgalIdPattern) }
        ?: return null
    val title = entry.text("chineseName", "name").take(200).takeIf(String::isNotBlank) ?: return null
    val developer = entry.text("orgName").take(80).takeIf(String::isNotEmpty)
    // The search summary has no age classification. Only show artwork marked unrestricted.
    val cover = if (entry.optBoolean("restricted", true)) null else ymgalArtwork(entry.text("mainImg"))
    val links = entry.optJSONArray("website")?.objects().orEmpty()
    val vndb = links.firstNotNullOfOrNull { link ->
        link.text("link").let(::vndbIdFromPage).takeIf {
            link.text("title").lowercase() in setOf("vndb", "visual novel database")
        }
    }
    val bangumi = links.firstNotNullOfOrNull { link ->
        val url = link.text("link").toCatalogUrl() ?: return@firstNotNullOfOrNull null
        galBangumiWorkId(url.toString())?.takeIf { link.text("title").lowercase() in setOf("bangumi", "番组计划", "bangumi 番组计划") }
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
                val role = person.text("jobName", "job_name").take(36).takeIf(String::isNotEmpty) ?: return@mapNotNull null
                val name = person.text("empName", "emp_name").take(80).takeIf(String::isNotEmpty) ?: return@mapNotNull null
                "$role · $name"
            }.distinct().take(24),
        ),
    )
}

private fun ymgalProfile(entry: JSONObject, archive: JSONObject, game: GalOnlineGame): GalWorkProfile {
    val people = archive.optJSONObject("pidMapping")
    val characters = archive.optJSONObject("cidMapping")
    val restricted = entry.optBoolean("restricted", true)
    val actorNames = entry.catalogRows("characters").mapNotNull { row ->
        val id = ymgalNumericId(row.text("cid")) ?: return@mapNotNull null
        val record = characters?.optJSONObject(id)?.takeIf { it.text("cid") == id && !it.optBoolean("freeze") }
            ?: return@mapNotNull null
        val name = record.text("chineseName", "name").take(100).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val voiceId = ymgalNumericId(row.text("cvId", "cvid"))
        val actor = voiceId?.let { key -> people?.optJSONObject(key)?.takeIf { it.text("pid") == key && !it.optBoolean("freeze") } }
        val voices = listOfNotNull(actor?.text("chineseName", "name")?.take(100)?.takeIf(String::isNotEmpty)
            ?.let { GalWorkCredit(it, "https://www.ymgal.games/PA$voiceId", listOf(name)) })
        val role = when (row.optInt("characterPosition")) {
            1 -> "主角"
            2 -> "配角"
            else -> null
        }
        GalWorkCharacter("ymgal:$id", name, record.text("name").take(100).takeIf { it.isNotEmpty() && it != name }, role,
            portrait = if (restricted) null else ymgalArtwork(record.text("mainImg")), page = "https://www.ymgal.games/CA$id",
            voices = voices)
    }.groupBy(GalWorkCharacter::id).values.map { candidates ->
        candidates.first().copy(voices = candidates.flatMap(GalWorkCharacter::voices).distinct().take(12))
    }.take(32)
    val staff = entry.catalogRows("staff").mapNotNull { row ->
        val role = row.text("jobName", "job_name").take(50).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val pid = ymgalNumericId(row.text("pid"))
        val archiveName = pid?.let { key -> people?.optJSONObject(key)?.takeIf { it.text("pid") == key && !it.optBoolean("freeze") } }
            ?.text("name").orEmpty()
        val name = row.text("empName", "emp_name").ifBlank { archiveName }
            .take(100).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        role to GalWorkCredit(name, pid?.let { "https://www.ymgal.games/PA$it" })
    }
    val editions = entry.catalogRows("releases").mapNotNull { row ->
        val id = ymgalNumericId(row.text("id")) ?: return@mapNotNull null
        val title = row.text("releaseName", "release_name").take(200).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val platform = row.text("platform").take(80).takeIf(String::isNotEmpty)
        val language = catalogLanguage(row.text("releaseLanguage", "release_language"))
        val rating = row.text("restrictionLevel", "restriction_level").take(40).takeIf(String::isNotEmpty)
        val url = catalogExternalLink(row.text("relatedLink", "related_link"))
        GalWorkEdition("ymgal:$id", title, row.text("releaseDate", "release_date").takeIf(releaseDatePattern::matches),
            platforms = listOfNotNull(platform), languages = listOfNotNull(language),
            links = listOfNotNull(url?.let { GalWorkLink("版本页面", it) }), notes = listOfNotNull(rating))
    }.distinctBy(GalWorkEdition::id).take(40)
    val genre = entry.text("typeDesc").take(100).takeIf(String::isNotEmpty)
    val orgId = ymgalNumericId(entry.text("developerId"))
    val links = entry.catalogRows("website").mapNotNull { row ->
        val url = catalogExternalLink(row.text("link")) ?: return@mapNotNull null
        GalWorkLink(row.text("title").take(100).ifBlank { "相关网站" }, url)
    }.distinctBy(GalWorkLink::url).take(18)
    return GalWorkProfile(
        titles = (listOfNotNull(
            entry.text("name").take(200).takeIf(String::isNotEmpty)?.let { GalWorkTitle(it, role = "原名") },
            entry.text("chineseName").take(200).takeIf(String::isNotEmpty)?.let { GalWorkTitle(it, "中文") },
        ) + entry.catalogRows("extensionName").mapNotNull { row ->
            row.text("name").take(200).takeIf(String::isNotEmpty)?.let { GalWorkTitle(it, role = "别名") }
        }).distinctBy { it.name.lowercase() }.take(32),
        descriptions = listOfNotNull(game.synopsis.takeIf(String::isNotEmpty)?.let { GalWorkDescription(it, source = "月幕 Galgame") }),
        facts = listOfNotNull(genre?.let { GalWorkFact("游戏类型", it) },
            "有中文版".takeIf { entry.optBoolean("haveChinese") }?.let { GalWorkFact("版本语言", it) }),
        companies = listOfNotNull(game.info.developer?.let { GalWorkCompany(it, listOf("开发"), orgId?.let { id -> "https://www.ymgal.games/OA$id" }) }),
        credits = groupGalWorkCredits(staff + actorNames.flatMap { item -> item.voices.map { "声优" to it } }),
        characters = actorNames,
        images = listOfNotNull(game.cover?.let { GalWorkImage(it, GalWorkImageKind.COVER, source = "月幕 Galgame") }),
        tags = listOfNotNull(genre?.let { GalWorkTag(it, "类型") }),
        links = links + listOfNotNull(orgId?.let { GalWorkLink("开发机构档案", "https://www.ymgal.games/OA$it") }),
        editions = editions,
    )
}

private fun ymgalArtwork(value: String): String? = value.toCatalogUrl()?.takeIf { it.host == "store.ymgal.games" }?.toString()

private fun ymgalNumericId(value: String): String? = value.takeIf { "ga$it".matches(ymgalIdPattern) }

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
        val seconds = ymgalCatalog.http.rememberPause(url, 60L, 429)
        throw SourceException("月幕 Galgame 请求过于频繁。", httpStatus = 429, retryAfterSeconds = seconds)
    }
    if (code == 401 || code == 403) throw SourceException("月幕 Galgame 拒绝了本次访问。", httpStatus = code)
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

    suspend fun <T : Any> read(
        context: PlatformContext, pinnedRoute: DownloadRouteSnapshot? = null, block: suspend (DownloadRouteSnapshot) -> T,
    ): T {
        val routing = DownloadRoutingStore.get(context)
        val route = pinnedRoute ?: routing.sourceSnapshot(sourceId)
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

internal suspend fun <T : Any> galOptionalWorkSection(block: suspend () -> T): T? = try {
    withTimeoutOrNull(6_000L) { block() }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

internal fun groupGalWorkCredits(entries: List<Pair<String, GalWorkCredit>>): List<GalWorkCreditGroup> =
    entries.groupBy({ it.first }, { it.second }).map { (role, people) ->
        val merged = people.groupBy { it.page ?: it.name.lowercase() }.values.map { matches ->
            matches.first().copy(voiced = matches.flatMap(GalWorkCredit::voiced).distinct().take(24))
        }
        GalWorkCreditGroup(role, merged.take(24))
    }.take(24)

internal fun appendGalCastCredits(credits: List<GalWorkCreditGroup>, cast: List<GalWorkCharacter>): List<GalWorkCreditGroup> =
    groupGalWorkCredits(credits.flatMap { group -> group.people.map { group.role to it } } +
        cast.flatMap { character -> character.voices.map { "声优" to it } })

private fun JSONObject.catalogRows(name: String): List<JSONObject> = optJSONArray(name)?.objects().orEmpty()

private fun catalogLanguage(value: String): String? = when (value.lowercase()) {
    "ja", "japanese" -> "日语"
    "zh", "chinese" -> "中文"
    "zh-cn", "zh-hans", "simplified chinese" -> "简体中文"
    "zh-tw", "zh-hant", "traditional chinese" -> "繁体中文"
    "en", "english" -> "英语"
    "ko", "korean" -> "韩语"
    "ru", "russian" -> "俄语"
    "fr", "french" -> "法语"
    "de", "german" -> "德语"
    "es", "spanish" -> "西班牙语"
    "it", "italian" -> "意大利语"
    "pt", "pt-br", "portuguese" -> "葡萄牙语"
    else -> value.take(40).takeIf(String::isNotEmpty)
}

internal fun catalogExternalLink(value: String): String? {
    val url = value.toCatalogUrl() ?: return null
    if (url.host in setOf("store.steampowered.com", "steamcommunity.com", "steamdb.info")) return null
    return galPublicWorkUrl(url.toString())
}

private fun String.toCatalogUrl(): HttpUrl? = takeIf { length in 1..2_048 }?.toHttpUrlOrNull()?.takeIf {
    it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty()
}

private fun JSONArray?.strings(): List<String> = (0 until (this?.length() ?: 0)).mapNotNull { opt ->
    this?.opt(opt) as? String
}

private fun catalogAliases(title: String, names: List<String>): List<String> = names.asSequence().map { it.trim().take(200) }
    .filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }.distinctBy(String::lowercase).take(24).toList()
