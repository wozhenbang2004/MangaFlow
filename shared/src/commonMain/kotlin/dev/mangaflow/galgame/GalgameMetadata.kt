package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.BANGUMI_API
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.anime.sources.bangumiCover
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.requiredArray
import dev.mangaflow.anime.sources.text
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class GalMetadata(
    val id: Int,
    val title: String,
    val originalTitle: String,
    val synopsis: String,
    val coverUrl: String?,
    val releaseDate: String?,
) {
    val sourceUrl: String get() = "https://bgm.tv/subject/$id"
}

private const val GAME_SUBJECT_TYPE = 4
private const val GAME_METADATA_SOURCE = "galgame-bangumi"
private val bangumiReleaseDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val bangumiSubjectPath = Regex("/subject/([1-9][0-9]{0,9})/?")
private val bangumiSpoiler = Regex("\\[spoiler(?:=[^\\]]*)?][\\s\\S]*?(?:\\[/spoiler]|$)", RegexOption.IGNORE_CASE)
private val bangumiCompanyFields = mapOf(
    "开发" to "开发", "开发商" to "开发", "开发公司" to "开发", "制作" to "制作", "制作公司" to "制作",
    "品牌" to "品牌", "发行" to "发行", "发行商" to "发行", "发行公司" to "发行", "发行品牌" to "发行",
)
private val bangumiStaffFields = setOf("原画", "作画", "人物设定", "角色设计", "声优", "配音", "脚本", "剧本", "编剧",
    "导演", "监督", "音乐", "作曲", "作词", "歌手", "企划", "制作人", "程序", "翻译")

internal fun galBangumiWorkId(value: String): Int? {
    val url = value.takeIf { it.length in 1..2048 }?.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.port == 443 && it.host in setOf("bgm.tv", "bangumi.tv", "chii.in") &&
            it.username.isEmpty() && it.password.isEmpty()
    } ?: return null
    return bangumiSubjectPath.matchEntire(url.encodedPath)?.groupValues?.get(1)?.toIntOrNull()
}

internal suspend fun browseGalBangumi(context: PlatformContext, query: String): List<GalOnlineGame> =
    searchGalMetadata(context, query).map { match ->
        GalOnlineGame(
            key = "bangumi:${match.id}", source = GalSource.BANGUMI, title = match.title,
            pageUrl = match.sourceUrl, cover = match.coverUrl, synopsis = match.synopsis,
            aliases = listOf(match.originalTitle).filter { it.isNotBlank() && it != match.title },
            bangumiId = match.id, released = match.releaseDate,
        )
    }

internal suspend fun loadGalBangumiDetail(
    context: PlatformContext, game: GalOnlineGame, onPartial: (GalOnlineGame) -> Unit = {},
): GalOnlineGame? = coroutineScope {
    require(game.source == GalSource.BANGUMI)
    val id = requireNotNull(galBangumiWorkId(game.pageUrl)) { "Bangumi 作品地址无效。" }
    val routes = DownloadRoutingStore.get(context)
    val route = routes.sourceSnapshot(GAME_METADATA_SOURCE)
    fun requireRoute() = check(routes.sourceSnapshot(GAME_METADATA_SOURCE) == route) {
        "网络线路已变更，请重新加载 Bangumi。"
    }
    val root = BANGUMI_API.newBuilder().addPathSegment("subjects").addPathSegment(id.toString()).build()
    val http = AnimeHttp(BANGUMI_PROVIDER, route)
    try {
        val response = http.request(root, AnimeSourceStage.METADATA, allowNotFound = true, sameOriginRedirects = true)
        if (response.code == 404) return@coroutineScope null
        check(response.url.encodedPath.trimEnd('/') == root.encodedPath.trimEnd('/')) { "Bangumi 返回了另一部作品的资料。" }
        val row = withContext(Dispatchers.Default) { JSONObject(response.text) }
        if (row.text("id").toIntOrNull() != id || row.text("type").toIntOrNull() != GAME_SUBJECT_TYPE) return@coroutineScope null
        val base = withContext(Dispatchers.Default) { bangumiGameDetail(row, game) } ?: return@coroutineScope null
        requireRoute()
        onPartial(base)
        suspend fun related(segment: String): List<JSONObject> {
            requireRoute()
            val url = root.newBuilder().addPathSegment(segment).build()
            val result = http.request(url, AnimeSourceStage.METADATA, sameOriginRedirects = true)
            check(result.url.encodedPath.trimEnd('/') == url.encodedPath.trimEnd('/')) { "Bangumi 关联资料的地址已变更。" }
            return withContext(Dispatchers.Default) { JSONArray(result.text).objects().take(96) }
        }
        val people = async { galOptionalWorkSection { related("persons") } }
        val characters = async { galOptionalWorkSection { related("characters") } }
        val relations = async { galOptionalWorkSection { related("subjects") } }
        val peopleRows = people.await()
        val credits = withContext(Dispatchers.Default) {
            peopleRows?.let { bangumiEnrichCredits(base.profile, it) } ?: base.profile
        }
        val withPeople = base.copy(profile = credits)
        requireRoute()
        if (peopleRows != null) onPartial(withPeople)
        val characterRows = characters.await()
        val cast = withContext(Dispatchers.Default) {
            characterRows?.let { bangumiCharacters(it, unrestricted = !row.optBoolean("nsfw", true)) }
        }
        val withCast = withPeople.copy(profile = withPeople.profile.copy(characters = cast ?: withPeople.profile.characters,
            credits = cast?.let { appendGalCastCredits(withPeople.profile.credits, it) } ?: withPeople.profile.credits))
        requireRoute()
        if (cast != null) onPartial(withCast)
        val relationRows = relations.await()
        val related = withContext(Dispatchers.Default) { relationRows?.let { bangumiRelations(id, it) } }
        requireRoute()
        withCast.copy(profile = withCast.profile.copy(relations = related ?: withCast.profile.relations,
            warnings = listOfNotNull(
                "Bangumi 制作人员暂不可用。".takeIf { peopleRows == null },
                "Bangumi 角色资料暂不可用。".takeIf { characterRows == null },
                "Bangumi 关联作品暂不可用。".takeIf { relationRows == null },
            )))
    } finally {
        http.close()
    }
}

private fun bangumiGameDetail(entry: JSONObject, original: GalOnlineGame): GalOnlineGame? {
    val game = gameMetadata(entry) ?: return null
    val unrestricted = !entry.optBoolean("nsfw", true)
    val cover = if (unrestricted) bangumiProfileImage(entry.optJSONObject("images")) else null
    val infobox = entry.optJSONArray("infobox")?.objects().orEmpty().mapNotNull { row ->
        val key = row.text("key").trimEnd(':', '：').trim().take(40).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val values = bangumiWikiValues(row.opt("value"))
        if (values.isEmpty()) null else key to values
    }
    val companyNames = infobox.mapNotNull { (field, values) -> bangumiCompanyFields[field]?.let { role -> role to values } }
    val companies = companyNames.flatMap { (role, values) -> values.map { it to role } }.groupBy({ it.first }, { it.second })
        .map { (name, roles) -> GalWorkCompany(name, roles.distinct()) }.take(24)
    val staff = infobox.filter { it.first in bangumiStaffFields }.flatMap { (role, values) ->
        values.flatMap { it.split('、', '\n') }.map { it.trim().take(100) }.filter(String::isNotEmpty)
            .map { bangumiCreditRole(role) to GalWorkCredit(it) }
    }
    val names = listOfNotNull(
        entry.text("name").take(200).takeIf(String::isNotEmpty)?.let { GalWorkTitle(it, role = "原名") },
        entry.text("name_cn").take(200).takeIf(String::isNotEmpty)?.let { GalWorkTitle(it, "中文") },
    ) + infobox.filter { it.first in setOf("别名", "中文名", "简体中文名", "英文名", "日文名") }.flatMap { (role, values) ->
        values.map { GalWorkTitle(it.take(200), when (role) {
            "中文名", "简体中文名" -> "中文"
            "英文名" -> "英语"
            "日文名" -> "日语"
            else -> null
        }, role) }
    }
    val facts = listOfNotNull(entry.text("platform").take(50).takeIf(String::isNotEmpty)?.let { GalWorkFact("条目类别", it) }) +
        infobox.filter { it.first in setOf("平台", "游戏平台", "游戏类型", "类型", "游戏人数", "发行地区", "语言") }
            .map { GalWorkFact(it.first, it.second.joinToString(" / ").take(280)) }
    val tags = (entry.optJSONArray("meta_tags")?.let { list ->
        (0 until list.length()).mapNotNull { (list.opt(it) as? String)?.trim()?.take(80)?.takeIf(String::isNotEmpty) }
            .map { GalWorkTag(it, "条目标签") }
    }.orEmpty() + entry.optJSONArray("tags")?.objects().orEmpty().mapNotNull { row ->
        val tag = row.text("name").take(80).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        GalWorkTag(tag, "用户标签")
    }).distinctBy(GalWorkTag::name).take(40)
    val links = infobox.filter { it.first in setOf("官网", "官方网站", "官网链接", "官网地址") || it.first.equals("VNDB", true) }.flatMap { (label, values) ->
        values.mapNotNull { catalogExternalLink(it)?.let { url -> GalWorkLink(label, url) } }
    }.distinctBy(GalWorkLink::url).take(20)
    val rating = bangumiProfileScore(entry.optJSONObject("rating"))
    val developer = companies.firstOrNull { "开发" in it.roles || "制作" in it.roles }?.name ?: original.info.developer
    val synopsis = bangumiPlain(entry.text("summary"), 3_000)
    return original.copy(title = game.title, pageUrl = game.sourceUrl, cover = cover, synopsis = synopsis,
        aliases = normalizedGalAliases((original.aliases + names.map(GalWorkTitle::name)).filter { it != game.title }),
        bangumiId = game.id, released = game.releaseDate,
        vndbId = links.firstNotNullOfOrNull { link -> link.url?.takeIf { link.label.equals("VNDB", true) }
            ?.let(::galVndbWorkPage)?.substringAfterLast('/') } ?: original.vndbId,
        info = GalWorkInfo(developer = developer, tags = tags.map(GalWorkTag::name).take(16),
            credits = staff.map { "${it.first} · ${it.second.name}" }.distinct().take(24),
            ratings = listOfNotNull(rating?.let { GalWorkRating("Bangumi", it.value, 10, it.votes ?: 0) })),
        profile = GalWorkProfile(
            titles = names.distinctBy { it.name.lowercase() }.take(32),
            descriptions = listOfNotNull(synopsis.takeIf(String::isNotEmpty)?.let { GalWorkDescription(it, source = "Bangumi") }),
            facts = facts.distinct().take(16),
            companies = companies.ifEmpty { original.profile.companies },
            credits = groupGalWorkCredits(staff).ifEmpty { original.profile.credits },
            characters = original.profile.characters,
            images = listOfNotNull(cover?.let { GalWorkImage(it, GalWorkImageKind.COVER, source = "Bangumi") }),
            tags = tags,
            relations = original.profile.relations,
            links = links,
            scores = listOfNotNull(rating),
        ),
    )
}

private fun bangumiEnrichCredits(profile: GalWorkProfile, rows: List<JSONObject>): GalWorkProfile {
    val creators = rows.mapNotNull { row ->
        val id = row.text("id").toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        val name = row.text("name").take(100).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val role = row.text("relation").take(50).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        Triple(role, GalWorkCredit(name, "https://bgm.tv/person/$id"), row.optInt("type"))
    }
    val groupedCompany = creators.filter { it.third in setOf(2, 3) }.groupBy({ it.second }, { bangumiCompanyFields[it.first] ?: it.first })
        .map { (person, roles) -> GalWorkCompany(person.name, roles.distinct(), person.page) }
    val staff = creators.filterNot { it.third in setOf(2, 3) }.map { bangumiCreditRole(it.first) to it.second }
    val staffKeys = staff.mapTo(hashSetOf()) { (role, person) -> role to person.name.lowercase() }
    val unmatchedStaff = profile.credits.flatMap { group -> group.people.map { group.role to it } }
        .filterNot { (role, person) -> (role to person.name.lowercase()) in staffKeys }
    val companyNames = groupedCompany.mapTo(hashSetOf()) { it.name.lowercase() }
    return profile.copy(companies = (groupedCompany + profile.companies.filterNot { it.name.lowercase() in companyNames }).take(24),
        credits = groupGalWorkCredits(staff + unmatchedStaff))
}

private fun bangumiCharacters(rows: List<JSONObject>, unrestricted: Boolean): List<GalWorkCharacter> = rows.mapNotNull { row ->
    val id = row.text("id").toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
    val name = row.text("name").take(100).takeIf(String::isNotEmpty) ?: return@mapNotNull null
    val actors = row.optJSONArray("actors")?.objects().orEmpty().mapNotNull { actor ->
        val actorId = actor.text("id").toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        val actorName = actor.text("name").take(100).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        GalWorkCredit(actorName, "https://bgm.tv/person/$actorId", listOf(name))
    }.distinctBy(GalWorkCredit::page).take(12)
    GalWorkCharacter("bangumi:$id", name, role = row.text("relation").take(60).takeIf(String::isNotEmpty),
        portrait = if (unrestricted) bangumiProfileImage(row.optJSONObject("images")) else null,
        page = "https://bgm.tv/character/$id", voices = actors,
        description = bangumiPlain(row.text("summary"), 700).takeIf(String::isNotEmpty))
}.distinctBy(GalWorkCharacter::id).take(36)

private fun bangumiRelations(subjectId: Int, rows: List<JSONObject>): List<GalWorkRelation> = rows.mapNotNull { row ->
    val id = row.text("id").toIntOrNull()?.takeIf { it > 0 && it != subjectId } ?: return@mapNotNull null
    val title = row.text("name_cn", "name").take(200).takeIf(String::isNotEmpty) ?: return@mapNotNull null
    val relation = row.text("relation").take(60).takeIf(String::isNotEmpty) ?: return@mapNotNull null
    val page = "https://bgm.tv/subject/$id"
    val game = if (row.optInt("type") == GAME_SUBJECT_TYPE) {
        GalOnlineGame("bangumi:$id", GalSource.BANGUMI, title, page, bangumiId = id)
    } else null
    GalWorkRelation(title, relation, game, page)
}.distinctBy { it.page to it.relation }.take(36)

private fun bangumiProfileScore(row: JSONObject?): GalWorkScore? {
    if (row == null) return null
    val score = row.optDouble("score").takeIf { it in 1.0..10.0 } ?: return null
    val votes = row.optInt("total").takeIf { it > 0 } ?: return null
    val counts = row.optJSONObject("count")
    val histogram = if (counts == null) emptyList() else (1..10).mapNotNull { level ->
        counts.optInt(level.toString(), -1).takeIf { it >= 0 }?.let { GalWorkScoreBucket(level.toDouble(), it) }
    }
    return GalWorkScore("Bangumi", score, scale = 10, votes = votes, rank = row.optInt("rank").takeIf { it > 0 }, histogram = histogram)
}

private fun bangumiWikiValues(value: Any?): List<String> = when (value) {
    is String -> listOf(value)
    is JSONArray -> value.objects().map { it.text("v") }
    else -> emptyList()
}.map { it.trim().take(280) }.filter(String::isNotEmpty).distinct().take(20)

private fun bangumiCreditRole(role: String): String = when (role) {
    "脚本", "编剧" -> "剧本"
    "配音" -> "声优"
    "监督" -> "导演"
    "人物设定" -> "角色设计"
    else -> role
}

private fun bangumiPlain(value: String, limit: Int): String =
    Ksoup.parseBodyFragment(value.take(8_000).replace(bangumiSpoiler, "")).text().take(limit)

private fun bangumiProfileImage(images: JSONObject?): String? = bangumiCover(images).toHttpUrlOrNull()?.takeIf {
    it.isHttps && it.port == 443 && it.host == "lain.bgm.tv" && it.username.isEmpty() && it.password.isEmpty() &&
        it.encodedPath.startsWith("/pic/")
}?.toString()

/** Public candidate lookup. Only the user's explicit selection can associate a local game. */
internal suspend fun searchGalMetadata(context: PlatformContext, query: String): List<GalMetadata> {
    val keyword = query.trim()
    if (keyword.isEmpty()) return emptyList()
    require(keyword.length <= 200) { "请输入不超过 200 字的游戏标题。" }

    val routes = DownloadRoutingStore.get(context)
    val route = routes.sourceSnapshot(GAME_METADATA_SOURCE)
    val url = BANGUMI_API.newBuilder().addPathSegments("search/subjects")
        .addQueryParameter("limit", "20").build()
    val payload = JSONObject().put("keyword", keyword)
        .put("filter", JSONObject().put("type", JSONArray(listOf(GAME_SUBJECT_TYPE))))

    return withTimeoutOrNull(15_000L) {
        // Share Bangumi's application user agent and anonymous HTTP handling. The
        // route belongs to this operation and does not depend on anime settings.
        val http = AnimeHttp(BANGUMI_PROVIDER, route)
        try {
            val response = http.json(url, AnimeSourceStage.METADATA, method = "POST", payload = payload)
            val candidates = withContext(Dispatchers.Default) {
                if (response.optInt("total", -1) == 0 && response.isNull("data")) emptyList()
                else response.requiredArray("data", GAME_METADATA_SOURCE, AnimeSourceStage.METADATA)
                    .objects().mapNotNull(::gameMetadata).distinctBy(GalMetadata::id)
            }
            check(routes.sourceSnapshot(GAME_METADATA_SOURCE) == route) { "网络线路已变更，请重新搜索 Bangumi。" }
            candidates
        } finally {
            http.close()
        }
    } ?: error("Bangumi 游戏资料搜索超时，请稍后重试。")
}

private fun gameMetadata(item: JSONObject): GalMetadata? {
    if (item.optString("type").toIntOrNull() != GAME_SUBJECT_TYPE) return null
    val id = item.optString("id").toIntOrNull()?.takeIf { it > 0 } ?: return null
    val title = item.text("name_cn", "name").takeIf(String::isNotBlank) ?: return null
    return GalMetadata(
        id = id,
        title = title,
        originalTitle = item.text("name"),
        synopsis = bangumiPlain(item.text("summary", "short_summary"), 1_500),
        coverUrl = bangumiCover(item.optJSONObject("images")).takeIf(String::isNotBlank),
        releaseDate = item.text("date").takeIf(bangumiReleaseDate::matches),
    )
}
