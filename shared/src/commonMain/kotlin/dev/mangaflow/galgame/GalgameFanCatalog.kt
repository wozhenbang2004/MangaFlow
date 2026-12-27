package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.AnimeVerificationRequired
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

// Current mirrors are published by 2DFan at https://github.com/2dfan/domains.
private val galFanSite = animePublicUrl("https://fan2d.top/")
private val galFanPublicHosts = setOf(galFanSite.host, "2dfan.com", "2dfdf.de", "2dfmax.top", "acgfan.top")
private val fanSubjectPath = Regex("/subjects/([1-9][0-9]{0,17})/?")
private val fanCatalog = GalMetadataCatalogNetwork("galgame-2dfan", "2DFan", minGapMillis = 1_000L)
private var fanPause: GalRetryWindow? = null // Owned by fanCatalog's request mutex.
private val fanCompanyLabels = mapOf("品牌" to "品牌", "开发商" to "开发", "发行商" to "发行", "发行" to "发行", "发行品牌" to "发行")
private val fanCreditLabels = mapOf("原画" to "原画", "声优" to "声优", "配音" to "声优", "剧本" to "剧本", "脚本" to "剧本",
    "剧本／脚本" to "剧本", "剧本/脚本" to "剧本", "音乐" to "音乐", "歌手" to "演唱")
private val fanExternalLabels = setOf("官网", "官方网站", "官网链接", "官网地址", "相关网站", "VNDB", "Bangumi", "番组计划")
private val fanAgeRatingLabels = setOf("年龄分级", "年龄区分", "年龄限制", "分级", "限制等级")
private val fanUnrestrictedLabels = setOf("全年龄", "全年龄向", "全年齡", "全年齡向", "一般向", "all ages")

private data class FanFact(val label: String, val value: String, val links: List<GalWorkLink>)

internal fun gal2DFanWorkPage(raw: String): String? {
    val url = raw.takeIf { it.length in 1..2048 }?.toHttpUrlOrNull()?.takeIf(::isGalFanUrl) ?: return null
    val id = fanSubjectId(url) ?: return null
    return "https://${url.host}/subjects/$id"
}

internal fun isGalFanUrl(url: HttpUrl): Boolean = url.isHttps && url.port == 443 && url.host in galFanPublicHosts &&
    url.username.isEmpty() && url.password.isEmpty()

private fun fanSubjectId(url: HttpUrl): String? = fanSubjectPath.matchEntire(url.encodedPath)?.groupValues?.get(1)

// The public subject search is also used by GalGear. Search headings own the work identity;
// sidebar links and patch cards on the same page do not.
internal suspend fun browseGal2DFan(context: PlatformContext, query: String): List<GalOnlineGame> {
    val keyword = query.trim().take(160)
    if (keyword.isEmpty()) return emptyList()
    val exactPage = gal2DFanWorkPage(keyword)
    if (exactPage != null) {
        val url = animePublicUrl(exactPage)
        val game = fanGame(requireNotNull(fanSubjectId(url)), url.host, "2DFan")
        return listOf(loadGal2DFanDetail(context, game))
    }
    val search = galFanSite.newBuilder().addPathSegment("search").addQueryParameter("keyword", keyword).build()
    val (finalUrl, body) = readGalFanPage(context, search)
    return withContext(Dispatchers.Default) {
        val document = Ksoup.parse(body)
        if (document.selectFirst("form#challenge-form, script[src*='challenge-platform']") != null)
            throw AnimeVerificationRequired("galgame-2dfan", AnimeSourceStage.SEARCH, "2DFan 要求在原站验证。")
        document.select(".subject-card-title a[href]").asSequence().mapNotNull { element ->
            val title = element.text().trim().take(200).takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val link = finalUrl.resolve(element.attr("href"))?.takeIf(::isGalFanUrl) ?: return@mapNotNull null
            val id = fanSubjectId(link) ?: return@mapNotNull null
            fanGame(id, finalUrl.host, title)
        }.distinctBy(GalOnlineGame::key).take(28).toList()
    }
}

internal suspend fun loadGal2DFanDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame {
    require(game.source == GalSource.TWO_D_FAN)
    val page = requireNotNull(gal2DFanWorkPage(game.pageUrl)) { "2DFan 作品地址无效。" }
    val (finalUrl, body) = readGalFanPage(context, animePublicUrl(page))
    return withContext(Dispatchers.Default) {
        val document = Ksoup.parse(body)
        if (document.selectFirst("form#challenge-form, script[src*='challenge-platform']") != null)
            throw AnimeVerificationRequired("galgame-2dfan", AnimeSourceStage.METADATA, "2DFan 要求在原站验证。")
        val story = document.selectFirst(".intro-content, .subject-description")
        val metadata = document.selectFirst(".subject-meta-list")
        check(story != null || metadata != null || document.selectFirst(".subject-cover") != null) {
            "2DFan 未返回这个作品的资料。"
        }
        val title = document.selectFirst("h1")?.text()?.trim()?.take(200)?.takeIf(String::isNotEmpty)
            ?: error("2DFan 未返回这个作品的标题。")
        val fields = metadata?.select(".meta-row").orEmpty().mapNotNull { row ->
            val label = row.selectFirst("dt")?.text()?.trim()?.trimEnd(':', '：')?.trim()?.take(40)?.takeIf(String::isNotEmpty)
                ?: return@mapNotNull null
            val definition = row.selectFirst("dd") ?: return@mapNotNull null
            val value = definition.text().trim().take(280).takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val linked = definition.select(if (label in fanExternalLabels) "a[href]" else "a.nexus-inline-link[href]").mapNotNull linked@ { link ->
                val name = link.text().trim().take(100).takeIf(String::isNotEmpty) ?: return@linked null
                val address = finalUrl.resolve(link.attr("href"))?.let { url ->
                    if (label in fanExternalLabels) catalogExternalLink(url.toString()) else fanMetadataLink(url)
                }
                GalWorkLink(name, address)
            }.distinct().take(24)
            FanFact(label, value, linked)
        }.take(64)
        fun field(vararg names: String): String? = fields.firstOrNull { it.label in names }?.value
        val date = field("发售日期", "发行日期")?.let { value ->
            runCatching { LocalDate.parse(value).toString() }.getOrNull()
        }
        val names = fields.filter { it.label in setOf("别名", "原名", "中文名", "日文名", "英文名") }.flatMap { entry ->
            fanNames(entry).map { GalWorkTitle(it.label, when (entry.label) {
                "中文名" -> "中文"
                "日文名" -> "日语"
                "英文名" -> "英语"
                else -> null
            }, entry.label) }
        }.distinctBy { it.name.lowercase() }.take(32)
        val aliases = normalizedGalAliases((game.aliases + names.map(GalWorkTitle::name) + game.title)
            .filterNot { it.equals(title, ignoreCase = true) })
        val tags = document.select(".subject-tags-inline > a.nexus-tag").asSequence().mapNotNull { node ->
            val name = node.text().trim().take(80).takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val link = node.attr("href").takeIf(String::isNotBlank)?.let(finalUrl::resolve)?.let(::fanMetadataLink)
            GalWorkTag(name, page = link)
        }.distinctBy(GalWorkTag::name).take(40).toList()
        val staff = fields.flatMap { entry ->
            val role = fanCreditLabels[entry.label] ?: return@flatMap emptyList()
            fanNames(entry).map { role to GalWorkCredit(it.label, it.url) }
        }
        val companies = fields.flatMap { entry ->
            val role = fanCompanyLabels[entry.label] ?: return@flatMap emptyList()
            fanNames(entry).map { it to role }
        }.groupBy({ it.first }, { it.second }).map { (link, roles) ->
            GalWorkCompany(link.label, roles.distinct(), link.url)
        }.take(20)
        val links = fields.filter { it.label in fanExternalLabels }.flatMap { entry ->
            entry.links.filter { it.url != null }.map { it.copy(note = entry.label) }.ifEmpty {
                listOfNotNull(catalogExternalLink(entry.value)?.let { GalWorkLink(entry.label, it) })
            }
        }.distinctBy(GalWorkLink::url).take(16)
        val synopsis = story?.let { description ->
            description.select("p").joinToString("\n\n") { it.text().trim() }.ifBlank { description.text().trim() }.take(2_800)
        } ?: game.synopsis
        val canonicalPage = requireNotNull(gal2DFanWorkPage(finalUrl.toString()))
        val covers = if (fields.any { it.label in fanAgeRatingLabels && it.value.lowercase() in fanUnrestrictedLabels }) {
            document.select("img.subject-cover-img[src], .subject-cover img[src]").asSequence()
                .mapNotNull { node -> finalUrl.resolve(node.attr("src"))?.let(::fanCoverImage) }
                .distinct().take(1).map { GalWorkImage(it, GalWorkImageKind.COVER, source = "2DFan", referer = canonicalPage) }.toList()
        } else emptyList()
        game.copy(
            title = title,
            pageUrl = canonicalPage,
            synopsis = synopsis,
            aliases = aliases,
            released = date ?: game.released,
            vndbId = links.firstNotNullOfOrNull { link -> link.url?.takeIf { link.label == "VNDB" || link.note == "VNDB" }
                ?.let(::galVndbWorkPage)?.substringAfterLast('/') } ?: game.vndbId,
            bangumiId = links.firstNotNullOfOrNull { link -> link.url?.takeIf {
                link.label in setOf("Bangumi", "番组计划") || link.note in setOf("Bangumi", "番组计划")
            }?.let(::galBangumiWorkId) } ?: game.bangumiId,
            info = game.info.copy(developer = field("开发商", "品牌") ?: game.info.developer,
                tags = tags.map(GalWorkTag::name).take(16), credits = staff.map { "${it.first} · ${it.second.name}" }.distinct().take(24)),
            profile = GalWorkProfile(
                titles = names,
                descriptions = listOfNotNull(synopsis.takeIf(String::isNotEmpty)?.let { GalWorkDescription(it, source = "2DFan") }),
                facts = fields.filter { it.label in setOf("游戏平台", "平台", "游戏类型", "类型", "语言", "发行语言", "年龄分级", "制品类型") }
                    .map { GalWorkFact(it.label, it.value) }.distinct().take(12),
                companies = companies,
                credits = groupGalWorkCredits(staff),
                images = covers,
                tags = tags,
                links = links,
                series = fields.filter { it.label in setOf("系列", "游戏系列") }.flatMap(::fanNames).distinct().take(12),
                engines = fields.filter { it.label in setOf("引擎", "游戏引擎") }.flatMap(::fanNames).distinct().take(12),
            ),
        )
    }
}

private fun fanNames(field: FanFact): List<GalWorkLink> = field.links.ifEmpty {
    field.value.split('、', '\n').mapNotNull { raw ->
        raw.trim().take(100).takeIf(String::isNotEmpty)?.let { GalWorkLink(it, null) }
    }.take(24)
}

private fun fanMetadataLink(url: HttpUrl): String? = url.takeIf {
    isGalFanUrl(it) && it.encodedPath.startsWith("/tags/") && it.encodedPath.removePrefix("/tags/").trimEnd('/')
        .let { slug -> slug.isNotBlank() && '/' !in slug }
}?.let { galPublicWorkUrl(it.toString()) }

private fun fanCoverImage(url: HttpUrl): String? = url.takeIf {
    (isGalFanUrl(it) || it.host == "img.achost.top" && it.isHttps && it.port == 443 &&
        it.username.isEmpty() && it.password.isEmpty()) && it.encodedPath.startsWith("/uploads/subjects/")
}?.let { galPublicWorkUrl(it.toString()) }

private fun fanGame(id: String, host: String, title: String): GalOnlineGame = GalOnlineGame(
    key = "2dfan:$id", source = GalSource.TWO_D_FAN, title = title, pageUrl = "https://$host/subjects/$id",
)

internal suspend fun readGalFanPage(context: PlatformContext, page: HttpUrl): Pair<HttpUrl, String> = fanCatalog.read(context) { route ->
    require(isGalFanUrl(page)) { "2DFan 页面地址无效。" }
    fanPause?.takeIf { it.active }?.let { throw GalHttpFailure(it.code, it) }
    val client = NetworkClient(route = route, connectTimeoutMillis = 7_000L, callTimeoutMillis = 10_000L)
    try {
        var url = page
        repeat(3) {
            val request = Request.Builder().url(url).header("Accept", "text/html")
                .header("User-Agent", "MangaFlow/1.0 (+https://github.com/wozhenbang2004/MangaFlow)").build()
            val response = client.execute(request, maximumBytes = 2L * 1024L * 1024L)
            when (response.code) {
                209, 210 -> throw galHttpFailure(response.code, response.header("Retry-After"), response.header("Date"))
                in 200..299 -> return@read url to response.text()
                301, 302, 303, 307, 308 -> {
                    val destination = response.header("Location")?.let(url::resolve)?.takeIf(::isGalFanUrl)
                    check(destination != null && destination != url && destination.encodedPath.trimEnd('/') == page.encodedPath.trimEnd('/') &&
                        destination.querySize == page.querySize && destination.queryParameterNames == page.queryParameterNames &&
                        page.queryParameterNames.all { destination.queryParameter(it) == page.queryParameter(it) }) {
                        "2DFan 当前需要从原站访问。"
                    }
                    url = destination
                }
                else -> {
                    val failure = galHttpFailure(response.code, response.header("Retry-After"), response.header("Date"))
                    fanPause = failure.window
                    throw failure
                }
            }
        }
        error("2DFan 镜像跳转暂不可用。")
    } finally {
        client.close()
    }
}
