package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.data.reviewPlainText
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val CNGAL_NETWORK_SOURCE = "galgame-cngal"
private const val CNGAL_KEY = "cngal:"
private val cnGalApi = animePublicUrl("https://api.cngal.org/")
private val cnGalSite = animePublicUrl("https://www.cngal.org/")
private val androidPackageName = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")
private val epicProductSlug = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,127}")
private val appleProductSlug = Regex("(?:[A-Za-z0-9._%-]+/)?id[0-9]+")
private val dlsitePublisherId = Regex("(?:RJ|VJ)[0-9]{6,8}")
private val dlsiteProductFile = Regex("[A-Z]{2}[0-9]{6,8}\\.html")
private val cnGalDatePattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val cnGalAliasSeparator = Regex("[、；;\\r\\n]+")

// The anonymous calls follow CnGal's published HomeQueryService and EntryQueryService.
internal suspend fun browseGalChinese(context: PlatformContext, query: String): List<GalOnlineGame> {
    val keyword = query.trim().take(160)
    val published = keyword.isEmpty()
    val url = cnGalApi.newBuilder().addPathSegments(if (published) "api/home/ListPublishedGames" else "api/home/search")
        .apply {
            if (!published) {
                addQueryParameter("Types", "Game")
                addQueryParameter("Text", keyword)
            }
        }.build()
    val stage = if (published) AnimeSourceStage.CATALOG else AnimeSourceStage.SEARCH

    return cnGalRead(context, url, stage) { body ->
        val entries = if (published) JSONArray(body).objects() else {
            val rows = JSONObject(body).optJSONObject("pagedResultDto")?.optJSONArray("data")
                ?: error("CnGal 没有返回作品列表。")
            rows.objects().mapNotNull { it.optJSONObject("entry") }
        }
        entries.mapNotNull { cnGalGame(it, published) }.distinctBy(GalOnlineGame::key).take(24)
    }
}

private fun cnGalGame(entry: JSONObject, published: Boolean): GalOnlineGame? {
    val id = entry.optInt("id", 0).takeIf { it > 0 } ?: return null
    val name = entry.optString("name").trim().take(160).takeIf(String::isNotEmpty) ?: return null
    val picture = entry.optString(if (published) "image" else "mainImage").trim()
    return GalOnlineGame(
        key = "$CNGAL_KEY$id",
        source = GalSource.CNGAL,
        title = name,
        pageUrl = cnGalEntryPage(id),
        cover = cnGalCover(picture),
        synopsis = Ksoup.parse(entry.optString("briefIntroduction").take(2_000)).text().take(400),
    )
}

private fun cnGalCover(reference: String): String? {
    if (reference.isEmpty() || reference.length > 2048 || reference.substringBefore('?').endsWith("/app.png")
        || reference == "app.png") return null
    val resolved = cnGalSite.resolve(reference)?.toString() ?: return null
    return runCatching { animePublicUrl(resolved).toString() }.getOrNull()
}

private fun cnGalEntryPage(id: Int) = cnGalSite.newBuilder().addPathSegments("entries/index")
    .addPathSegment(id.toString()).build().toString()

private fun cnGalWorkId(game: GalOnlineGame): Int? {
    if (game.source != GalSource.CNGAL) return null
    val page = game.pageUrl.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.port == 443 && it.host in setOf(cnGalSite.host, "cngal.org") &&
            it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
    } ?: return null
    val parts = page.pathSegments.dropLastWhile(String::isEmpty)
    if (parts.size != 3 || parts.take(2) != listOf("entries", "index")) return null
    val id = parts[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
    return id.takeIf { parts[2] == id.toString() && game.key == "$CNGAL_KEY$id" }
}

// This is the anonymous EntryIndexViewModel used by CnGal's detail page. With renderMarkdown enabled,
// the main article is delivered as HTML and reduced to text by the reader.
// https://github.com/CnGal/CnGalWebSite/blob/31bd831c09569f22313e3a1324a4619ba12ff32a/CnGalWebSite/CnGalWebSite.APIServer/Controllers/EntriesAPIController.cs#L120
internal suspend fun loadGalChineseDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame? {
    val id = cnGalWorkId(game) ?: return null
    return cnGalEntry(context, id, renderMarkdown = true) { entry ->
        val title = entry.cnGalText("name", 160) ?: game.title
        val brief = entry.cnGalText("briefIntroduction", 2_000)
        val article = entry.optString("mainPage").take(48_000).takeIf(String::isNotBlank)
            ?.let(::reviewPlainText)?.take(6_000)?.takeIf(String::isNotBlank)
        val cover = cnGalCover(entry.optString("mainPicture").trim()) ?: game.cover
        val artwork = cnGalCover(entry.optString("backgroundPicture").trim()) ?: game.artwork
        val aliases = normalizedGalAliases(game.aliases + listOfNotNull(game.title, entry.cnGalText("uniqueName", 160)) +
            entry.optString("anotherName").take(4_000).split(cnGalAliasSeparator).map { text -> Ksoup.parse(text).text() })
            .filterNot { it.equals(title, ignoreCase = true) }
        val facts = entry.cnGalRows("information").mapNotNull { info ->
            val label = info.cnGalText("name", 60)?.takeUnless { it == "别称" } ?: return@mapNotNull null
            info.cnGalText("value", 240)?.let { GalWorkFact(label, it) }
        }.distinct().take(32)
        val releaseDay = facts.firstNotNullOfOrNull { fact ->
            fact.value.take(10).takeIf { fact.label in setOf("发行日期", "发售日期", "发行时间", "发售时间") && cnGalDatePattern.matches(it) }
        } ?: game.released
        val companies = cnGalCompanies(entry)
        val credits = cnGalCredits(entry)
        val characters = entry.cnGalRows("roles").mapNotNull(::cnGalCharacter).distinctBy(GalWorkCharacter::id).take(80)
        val tags = entry.cnGalRows("tags").mapNotNull { tag ->
            val name = tag.cnGalText("name", 80) ?: return@mapNotNull null
            val page = tag.optInt("id").takeIf { it > 0 }?.let {
                cnGalSite.newBuilder().addPathSegments("tags/index").addPathSegment(it.toString()).build().toString()
            }
            GalWorkTag(name, page = page)
        }.distinctBy(GalWorkTag::name).take(72)
        val images = cnGalImages(entry, cover, artwork)
        val relations = entry.cnGalRows("entryRelevances").filter(::cnGalIsGame).mapNotNull { row ->
            cnGalGame(row, published = false)?.takeIf { it.key != game.key }?.let { related ->
                val released = row.cnGalDate("publishTime")
                GalWorkRelation(related.title, "相关作品", target = related.copy(released = released),
                    page = related.pageUrl, cover = related.cover, released = released)
            }
        }.distinctBy(GalWorkRelation::page).take(40)
        val releaseRows = entry.cnGalRows("releases").filterNot(::cnGalSteamRelease)
        val engines = releaseRows.mapNotNull { it.cnGalText("engine", 80) }.distinct().take(12).map { GalWorkLink(it, null) }
        val hideLinks = entry.optBoolean("isHideOutlink")
        val editions = releaseRows.mapNotNull { cnGalEdition(it, id, hideLinks) }.distinctBy(GalWorkEdition::id).take(48)
        val links = if (hideLinks) emptyList() else entry.cnGalRows("otherRelevances").mapNotNull(::cnGalWorkLink)
            .distinctBy(GalWorkLink::url).take(24)
        val profile = GalWorkProfile(
            titles = aliases.map { GalWorkTitle(it, role = "别称") },
            descriptions = listOfNotNull((article ?: brief)?.let { GalWorkDescription(it, source = GalSource.CNGAL.title) }),
            facts = facts,
            companies = companies,
            credits = credits,
            characters = characters,
            images = images,
            tags = tags,
            relations = relations,
            engines = engines,
            links = listOf(GalWorkLink("CnGal 作品页", game.pageUrl)) + links,
            editions = editions,
        )
        game.copy(title = title, synopsis = (brief ?: article)?.take(2_000) ?: game.synopsis, cover = cover, artwork = artwork,
            aliases = aliases, released = releaseDay, profile = profile,
            info = game.info.copy(developer = companies.firstOrNull { "制作组" in it.roles }?.name ?: game.info.developer,
                tags = tags.map(GalWorkTag::name)))
    }
}

private fun cnGalCompanies(entry: JSONObject): List<GalWorkCompany> = listOf("productionGroups" to "制作组", "publishers" to "发行商")
    .flatMap { (field, role) -> entry.cnGalRows(field).mapNotNull { row ->
        cnGalCredit(row)?.let { GalWorkCompany(it.name, listOf(role), page = it.page) }
    } }.groupBy { it.page ?: it.name }.values.map { group -> group.first().copy(roles = group.flatMap(GalWorkCompany::roles).distinct()) }
    .take(32)

private fun cnGalCredits(entry: JSONObject): List<GalWorkCreditGroup> = entry.cnGalRows("staffs").flatMap { group ->
    val heading = group.cnGalText("modifier", 80)
    group.cnGalRows("staffList").mapNotNull { staff ->
        val role = listOfNotNull(heading, staff.cnGalText("modifier", 80)).distinct().joinToString(" · ").ifBlank { "制作人员" }
        val people = staff.cnGalRows("names").mapNotNull(::cnGalCredit).distinct().take(60)
        if (people.isEmpty()) null else GalWorkCreditGroup(role, people)
    }
}.take(64)

private fun cnGalCredit(row: JSONObject): GalWorkCredit? {
    val name = row.cnGalText("displayName", 120) ?: return null
    return GalWorkCredit(name, row.optInt("id").takeIf { it > 0 }?.let(::cnGalEntryPage))
}

private fun cnGalCharacter(row: JSONObject): GalWorkCharacter? {
    val id = row.optInt("id").takeIf { it > 0 } ?: return null
    val name = row.cnGalText("name", 160) ?: return null
    val cast = row.cnGalRows("addInfors").filter { it.optString("modifier") == "配音" }
        .flatMap { it.cnGalRows("contents") }.mapNotNull(::cnGalCredit).distinct()
        .ifEmpty { row.cnGalText("cv", 250)?.split('、').orEmpty().mapNotNull { value ->
            value.trim().takeIf(String::isNotEmpty)?.let { GalWorkCredit(it) }
        } }.take(24)
    val thumb = row.optString("mainImage").trim().takeUnless { it.substringBefore('?').substringAfterLast('/') == "user.png" }
    return GalWorkCharacter("$CNGAL_KEY$id", name, role = row.cnGalText("roleIdentity", 100),
        portrait = thumb?.let(::cnGalCover), figure = cnGalCover(row.optString("standingPainting").trim()),
        page = cnGalEntryPage(id), voices = cast, description = row.cnGalText("briefIntroduction", 1_500))
}

private fun cnGalImages(entry: JSONObject, cover: String?, artwork: String?): List<GalWorkImage> {
    val supplemental = entry.cnGalRows("pictures").flatMap { group ->
        val category = group.cnGalText("modifier", 120)
        group.cnGalRows("pictures").mapNotNull { picture ->
            val url = cnGalCover(picture.optString("url").trim()) ?: return@mapNotNull null
            val note = picture.cnGalText("note", 160)
            val kind = if (listOfNotNull(category, note).any { "截图" in it || "截屏" in it }) GalWorkImageKind.SCREENSHOT
                else GalWorkImageKind.GALLERY
            GalWorkImage(url, kind, label = note ?: category, source = GalSource.CNGAL.title)
        }
    }
    val primary = listOfNotNull(artwork?.let { GalWorkImage(it, GalWorkImageKind.ARTWORK, source = GalSource.CNGAL.title) },
        cover?.let { GalWorkImage(it, GalWorkImageKind.COVER, source = GalSource.CNGAL.title) })
    return (primary + supplemental).distinctBy(GalWorkImage::url).take(72)
}

private fun cnGalWorkLink(row: JSONObject): GalWorkLink? {
    val link = galPublicWorkUrl(row.optString("link")) ?: return null
    val url = link.toHttpUrlOrNull() ?: return null
    if (url.port != 443 || cnGalSteamHost(url.host)) return null
    val label = row.cnGalText("displayName", 120) ?: url.host
    return GalWorkLink(label, link, note = row.cnGalText("displayValue", 240))
}

private fun cnGalEdition(row: JSONObject, workId: Int, hideLinks: Boolean): GalWorkEdition? {
    val released = row.cnGalDate("time")
    val kind = when (row.optString("type").lowercase()) {
        "official", "0" -> "正式版"
        "demo", "1" -> "试玩版"
        "ea", "2" -> "抢先体验"
        else -> null
    }
    val name = row.cnGalText("name", 160)
    val platform = row.cnGalText("publishPlatformName", 80) ?: when (row.optString("publishPlatformType").lowercase()) {
        "taptap", "1" -> "TapTap"
        "epic", "2" -> "Epic 商店"
        "appstore", "3" -> "App Store"
        "googleplay", "4" -> "Google Play"
        "ns", "5" -> "Nintendo Switch"
        "dlsite", "6" -> "DLsite"
        else -> null
    }
    val systems = cnGalReleaseSystems(row)
    val release = if (hideLinks) null else cnGalRelease(row, systems)
    val launch = release?.forGalDevice()
    val editionSystems = systems.ifEmpty { release?.platforms.orEmpty().map(GalDownloadPlatform::title) }
    val title = name ?: platform ?: kind ?: return null
    // The edition identity is based on the source, without device-specific filtering.
    val identity = listOfNotNull(title, platform, kind, released, row.optString("link").take(2_048)).plus(systems).joinToString("\n")
    val engine = row.cnGalText("engine", 80)
    return GalWorkEdition("$CNGAL_KEY$workId:${animeHash(identity).take(24)}", title, released, platforms = editionSystems, kind = kind,
        links = listOfNotNull(launch?.let { GalWorkLink(it.label, it.url) }),
        notes = listOfNotNull(platform?.takeUnless { it == title }, row.cnGalText("timeNote", 240), engine?.let { "引擎 · $it" }))
}

private fun cnGalSteamRelease(row: JSONObject): Boolean = row.optString("publishPlatformType").lowercase() in setOf("steam", "0") ||
    row.optString("link").toHttpUrlOrNull()?.host?.let(::cnGalSteamHost) == true

private fun cnGalSteamHost(host: String): Boolean = host == "steampowered.com" || host.endsWith(".steampowered.com") ||
    host == "steamcommunity.com" || host.endsWith(".steamcommunity.com")

private fun cnGalIsGame(row: JSONObject): Boolean = row.optString("type").lowercase() in setOf("game", "0")

private fun JSONObject.cnGalRows(field: String): List<JSONObject> = optJSONArray(field)?.objects().orEmpty()

private fun JSONObject.cnGalText(field: String, length: Int): String? = optString(field).take(length * 3).trim()
    .takeIf(String::isNotEmpty)?.let { Ksoup.parse(it).text().take(length).takeIf(String::isNotEmpty) }

private fun JSONObject.cnGalDate(field: String): String? = optString(field).take(10).takeIf(cnGalDatePattern::matches)

internal suspend fun loadGalChineseReleases(context: PlatformContext, game: GalOnlineGame): List<GalOnlineRelease> {
    if (currentGalDownloadPlatform == null) return emptyList()
    val id = cnGalWorkId(game) ?: return emptyList()
    return cnGalEntry(context, id, renderMarkdown = false) { entry ->
        if (entry.optBoolean("isHideOutlink")) emptyList() else entry.cnGalRows("releases")
            .filterNot(::cnGalSteamRelease).mapNotNull { cnGalRelease(it)?.forGalDevice() }.distinctBy(GalOnlineRelease::url).take(16)
    }.orEmpty()
}

private suspend fun <T> cnGalEntry(
    context: PlatformContext,
    id: Int,
    renderMarkdown: Boolean,
    parse: (JSONObject) -> T,
): T? {
    val url = cnGalApi.newBuilder().addPathSegments("api/entries/GetEntryView").addPathSegment(id.toString())
        .addQueryParameter("renderMarkdown", renderMarkdown.toString()).build()

    return cnGalRead(context, url, AnimeSourceStage.METADATA) { body ->
        val entry = JSONObject(body)
        entry.takeIf { it.optInt("id", 0) == id && !it.optBoolean("isHidden") && cnGalIsGame(it) }?.let(parse)
    }
}

private fun cnGalRelease(release: JSONObject, systems: List<String> = cnGalReleaseSystems(release)): GalOnlineRelease? {
    val link = release.optString("link").trim().takeIf { it.isNotEmpty() && it.length <= 2048 } ?: return null
    val platform = release.optString("publishPlatformType").lowercase()
    val url = link.toHttpUrlOrNull() ?: when (platform) {
        "taptap", "1" -> positiveStoreId(link)?.let { animePublicUrl("https://www.taptap.cn/app/$it") }
        "epic", "2" -> link.takeIf(epicProductSlug::matches)?.let { animePublicUrl("https://store.epicgames.com/zh-CN/p/$it") }
        "appstore", "3" -> link.takeIf(appleProductSlug::matches)?.let { animePublicUrl("https://apps.apple.com/cn/app/$it") }
        "googleplay", "4" -> link.takeIf(androidPackageName::matches)?.let {
            animePublicUrl("https://play.google.com/store/apps/details").newBuilder().addQueryParameter("id", it).build()
        }
        "dlsite", "6" -> link.uppercase().takeIf(dlsitePublisherId::matches)?.let { id ->
            animePublicUrl("https://www.dlsite.com/home/work/=/product_id/$id.html")
        }
        else -> null
    } ?: return null

    if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    val parts = url.pathSegments.filter(String::isNotEmpty)
    val label = when (url.host.lowercase()) {
        "www.taptap.cn", "taptap.cn", "www.taptap.io", "taptap.io" -> "TapTap".takeIf {
            parts.firstOrNull() == "app" && positiveStoreId(parts.getOrNull(1).orEmpty()) != null
        }
        "play.google.com" -> "Google Play".takeIf {
            parts == listOf("store", "apps", "details") && url.queryParameter("id")?.let(androidPackageName::matches) == true
        }
        "store.epicgames.com" -> "Epic 商店".takeIf { parts.indexOf("p") in 0..1 && parts.lastOrNull()?.let(epicProductSlug::matches) == true }
        "apps.apple.com" -> "App Store".takeIf { "app" in parts && parts.lastOrNull()?.let(appleProductSlug::matches) == true }
        "www.dlsite.com" -> "DLsite".takeIf {
            parts.size == 5 && (parts[1] == "work" || parts[1] == "announce") &&
                parts[2] == "=" && parts[3] == "product_id" && dlsiteProductFile.matches(parts[4])
        }
        "www.gog.com" -> "GOG".takeIf { "game" in parts && parts.lastOrNull() != "game" }
        else -> "itch.io".takeIf { url.host.endsWith(".itch.io") && parts.size == 1 }
    } ?: return null
    val edition = when (release.optString("type").lowercase()) {
        "demo", "1" -> "试玩版"
        "ea", "2" -> "抢先体验"
        else -> null
    }
    val declared = galDeclaredPlatforms(systems)
    val targets = when (url.host) {
        "apps.apple.com" -> emptySet()
        "play.google.com" -> {
            // A verified Google Play package page identifies an Android app. Explicit CnGal
            // declarations still constrain the handoff when present.
            val android = setOf(GalDownloadPlatform.ANDROID)
            val undeclared = release.isNull("gamePlatformTypes") || release.optJSONArray("gamePlatformTypes")?.length() == 0
            if (undeclared) android else declared.intersect(android)
        }
        else -> declared
    }
    return GalOnlineRelease(listOfNotNull(label, edition).joinToString(" · "), url.toString(), platforms = targets)
}

private fun cnGalReleaseSystems(row: JSONObject): List<String> {
    val systems = row.optJSONArray("gamePlatformTypes") ?: return emptyList()
    return (0 until systems.length()).mapNotNull { index -> cnGalReleaseSystem(systems.optString(index)) }.distinct()
}

private fun cnGalReleaseSystem(value: String): String? = when (value.lowercase()) {
    "windows", "0" -> "Windows"
    "linux", "1" -> "Linux"
    "mac", "2" -> "macOS"
    "ios", "3" -> "iOS"
    "android", "4" -> "Android"
    "ps", "5" -> "PlayStation"
    "ns", "6" -> "Nintendo Switch"
    "dos", "7" -> "DOS"
    "harmonyos", "8" -> "HarmonyOS"
    "h5", "9" -> "网页"
    else -> null
}

private fun positiveStoreId(value: String): String? = value.toIntOrNull()?.takeIf { it > 0 }?.toString()

private suspend fun <T> cnGalRead(
    context: PlatformContext,
    url: HttpUrl,
    stage: AnimeSourceStage,
    parse: (String) -> T,
): T {
    val routing = DownloadRoutingStore.get(context)
    val route = routing.sourceSnapshot(CNGAL_NETWORK_SOURCE)
    return withTimeoutOrNull(14_000L) {
        val http = AnimeHttp(CNGAL_NETWORK_SOURCE, route)
        try {
            val response = http.request(url, stage, sameOriginRedirects = true)
            val result = withContext(Dispatchers.Default) { parse(response.text) }
            check(routing.sourceSnapshot(CNGAL_NETWORK_SOURCE) == route) { "网络线路已变更，请重新加载 CnGal。" }
            result
        } finally {
            http.close()
        }
    } ?: error("CnGal 读取超时，请稍后重试。")
}
