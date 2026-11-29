package dev.mangaflow.galgame

import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.text
import dev.mangaflow.data.reviewPlainText
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull

private val kungalDecimals = Regex("[1-9][0-9]{0,18}")
private val kungalLocale = Regex("[A-Za-z]{1,8}(?:-[A-Za-z0-9]{1,8})*")
private val kungalDay = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val kungalLocales = listOf("zh-Hans", "zh-CN", "zh", "zh-Hant", "zh-TW", "ja", "en")
private val kungalSpoilers = setOf("none", "minor", "major")

// Forum API v1 is the same projection used by the public work page. Its IDs name
// catalog entities, and related entries have forum routes only for medium=galgame.
internal fun kungalWorkProfile(work: JSONObject): GalWorkProfile = GalWorkProfile(
    titles = kungalTitles(work),
    descriptions = kungalDescriptions(work),
    facts = kungalFacts(work),
    companies = work.kungalRows("companies").mapNotNull(::kungalCompany).distinctBy { it.page ?: it.name },
    credits = work.kungalRows("credits").mapNotNull(::kungalCreditGroup).take(120),
    characters = work.kungalRows("roster").mapNotNull(::kungalCharacter).distinctBy { it.id }.take(180),
    images = kungalGallery(work),
    tags = work.kungalRows("tags").mapNotNull(::kungalTag).distinctBy { it.page ?: it.name }.take(300),
    relations = work.kungalRows("related_works").mapNotNull(::kungalRelation).take(120),
    series = work.kungalRows("series").mapNotNull(::kungalSeries).distinctBy { it.url ?: it.label },
    engines = work.kungalRows("engines").mapNotNull(::kungalEngine).distinctBy { it.url ?: it.label },
    links = work.kungalRows("links").mapNotNull(::kungalExternalLink).distinctBy { it.url }.take(80),
    scores = kungalScores(work),
    playtimes = work.kungalRows("playtimes").mapNotNull(::kungalPlaytime).distinctBy { it.source }.take(16),
)

internal fun kungalLocalizedName(row: JSONObject, limit: Int = 200): String =
    (kungalLocales.firstNotNullOfOrNull { locale ->
        row.optJSONObject("localized")?.optJSONObject(locale)?.text("value")?.takeIf(String::isNotEmpty)
    } ?: row.text("display_name", "latin")).take(limit)

internal fun kungalReleaseDate(row: JSONObject): String? {
    val day = row.text("release_date").takeIf(kungalDay::matches) ?: return null
    return when (row.text("release_date_precision")) {
        "year" -> day.take(4)
        "month" -> day.take(7)
        else -> day
    }
}

internal fun kungalSafeCover(row: JSONObject): String? = row.optJSONObject("cover_sfw")
    ?.takeUnless { it.text("sexual") in setOf("suggestive", "explicit") }
    ?.let(::kungalImageUrl) ?: kungalSafeArt(row.optJSONObject("cover"))

internal fun kungalSafeBanner(row: JSONObject): String? = kungalSafeArt(row.optJSONObject("banner"))

private fun kungalTitles(work: JSONObject): List<GalWorkTitle> = buildList<GalWorkTitle> {
    work.text("display_name").take(220).takeIf(String::isNotEmpty)?.let { add(GalWorkTitle(it, role = "资料库标题")) }
    val localized = work.optJSONObject("localized")
    if (localized != null) {
        localized.keys().asSequence().take(24).forEach { key ->
            val locale = key.takeIf { it.length <= 35 && kungalLocale.matches(it) } ?: return@forEach
            val row = localized.optJSONObject(key) ?: return@forEach
            row.text("value").take(220).takeIf(String::isNotEmpty)?.let { title ->
                add(GalWorkTitle(title, locale, if (row.optBoolean("is_machine")) "机器译名" else "本地化标题"))
            }
        }
    }
    work.text("latin").take(220).takeIf(String::isNotEmpty)?.let { add(GalWorkTitle(it, role = "罗马字")) }
    val known = mapTo(hashSetOf()) { it.name }
    work.kungalStrings("aliases", length = 220, limit = 180).filterNot(known::contains).forEach {
        add(GalWorkTitle(it, role = "别名"))
    }
}.distinctBy { it.name to it.language }

internal fun kungalDescriptions(work: JSONObject): List<GalWorkDescription> = work.kungalRows("intros").asSequence()
    .mapNotNull { row ->
        val text = kungalPlainText(row.text("value"), 12_000).takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val locale = row.text("locale").takeIf { it.length <= 35 && kungalLocale.matches(it) }
        val source = row.text("data_source").takeIf(String::isNotEmpty)?.let { source ->
            if (source == "curated") "鲲站编辑" else kungalSourceLabel(source)
        }
        GalWorkDescription(text, locale, source, row.optBoolean("is_machine"))
    }.distinct().take(30).toList()
    .sortedWith(compareBy<GalWorkDescription> { row -> kungalLanguageOrder(row.language) }.thenBy { it.machine })

private fun kungalLanguageOrder(language: String?): Int = when {
    language == null -> 4
    language.equals("zh-Hant", true) || language.equals("zh-TW", true) -> 1
    language.equals("zh", true) || language.startsWith("zh-", true) -> 0
    language.equals("ja", true) || language.startsWith("ja-", true) -> 2
    language.equals("en", true) || language.startsWith("en-", true) -> 3
    else -> 4
}

private fun kungalFacts(work: JSONObject): List<GalWorkFact> = buildList {
    fun fact(label: String, value: String?) {
        if (!value.isNullOrBlank()) add(GalWorkFact(label, value))
    }
    val originalLanguage = work.text("original_language").takeIf { it.length <= 35 && kungalLocale.matches(it) }
    fact("原始语言", originalLanguage?.let(::kungalLanguageLabel))
    fact("首次发售", kungalReleaseDate(work))
    fact("年龄分级", when (work.text("content_rating")) {
        "all_ages" -> "全年龄"
        "sensitive" -> "敏感"
        "r18" -> "R18"
        else -> null
    })
    fact("资源平台", work.kungalStrings("resource_platforms").map(::kungalPlatformLabel).distinct().joinToString(" · "))
    fact("资源语言", work.kungalStrings("resource_languages").map(::kungalLanguageLabel).distinct().joinToString(" · "))
    fact("资源类别", work.kungalStrings("resource_types").map { kind ->
        when (kind) {
            "game" -> "游戏本体"
            "patch" -> "补丁"
            "collection" -> "合集"
            "crack_fix" -> "运行修正"
            "mod" -> "模组"
            "tool" -> "工具"
            "walkthrough" -> "攻略"
            "ost" -> "原声带"
            "voice" -> "语音"
            "image", "cg" -> "鉴赏 CG"
            "wallpaper" -> "壁纸"
            "artbook" -> "设定资料"
            "ai" -> "AI 相关"
            "video" -> "视频相关"
            "other", "others" -> "其他"
            else -> kind
        }
    }.distinct().joinToString(" · "))
    fact("资源更新", work.text("resource_updated_at").take(10).takeIf(kungalDay::matches))
    fact("资料更新", work.text("updated_at").take(10).takeIf(kungalDay::matches))
    fact("鲲站浏览", work.optLong("view_count").takeIf { it > 0 }?.toString())
    fact("鲲站点赞", work.optLong("like_count").takeIf { it > 0 }?.toString())
    fact("NextMoe 收藏", work.optLong("favorite_count").takeIf { it > 0 }?.toString())
}

private fun kungalCompany(row: JSONObject): GalWorkCompany? {
    val name = kungalLocalizedName(row).takeIf(String::isNotEmpty) ?: return null
    val roles = row.kungalStrings("attribution_roles").map { role ->
        when (role) {
            "developer" -> "开发"
            "publisher" -> "发行"
            "circle" -> "同人社团"
            "brand" -> "品牌"
            else -> role
        }
    }
    return GalWorkCompany(name, roles, kungalEntityPage("official", row), row.optJSONObject("logo")?.let(::kungalImageUrl))
}

private fun kungalCreditGroup(row: JSONObject): GalWorkCreditGroup? {
    val role = row.text("display_name", "role_key").take(80).takeIf(String::isNotEmpty) ?: return null
    val people = row.kungalRows("people").mapNotNull(::kungalCredit).distinctBy { it.page ?: it.name }.take(180)
    return people.takeIf { it.isNotEmpty() }?.let { GalWorkCreditGroup(role, it) }
}

private fun kungalCredit(row: JSONObject): GalWorkCredit? {
    val name = kungalLocalizedName(row, limit = 140).takeIf(String::isNotEmpty) ?: return null
    return GalWorkCredit(name, kungalEntityPage("staff", row), row.kungalStrings("voiced_characters", length = 140, limit = 24))
}

private fun kungalCharacter(row: JSONObject): GalWorkCharacter? {
    val id = row.text("id").takeIf(kungalDecimals::matches) ?: return null
    val name = kungalLocalizedName(row, limit = 140).takeIf(String::isNotEmpty) ?: return null
    val spoiler = row.text("spoiler").takeIf(kungalSpoilers::contains)
    val role = when (row.text("character_kind")) {
        "main" -> "主要角色"
        "secondary" -> "配角"
        "appears" -> "登场角色"
        else -> null
    }
    return GalWorkCharacter(
        id = "kungal:$id",
        name = name,
        original = row.text("display_name").take(140).takeIf { it.isNotEmpty() && it != name },
        role = role,
        portrait = kungalSafeArt(row.optJSONObject("image")),
        figure = kungalSafeArt(row.optJSONObject("figure")),
        page = kungalEntityPage("character", row),
        voices = row.kungalRows("voices").mapNotNull(::kungalCredit).distinctBy { it.page ?: it.name }.take(24),
        spoiler = spoiler != "none",
        spoilerLevel = spoiler,
    )
}

private fun kungalGallery(work: JSONObject): List<GalWorkImage> = buildList<GalWorkImage> {
    kungalSafeBanner(work)?.let { add(GalWorkImage(it, GalWorkImageKind.ARTWORK, source = "鲲 Galgame")) }
    work.kungalRows("covers").mapNotNullTo(this) { row ->
        val url = kungalSafeArt(row.optJSONObject("image")) ?: return@mapNotNullTo null
        val face = when (row.text("cover_slot")) {
            "main" -> "主封面"
            "pkgfront" -> "包装正面"
            "dig" -> "数字版封面"
            "pkgback" -> "包装背面"
            "pkgcontent" -> "包装内页"
            "pkgside" -> "包装侧面"
            "pkgmed" -> "发行介质"
            else -> null
        }
        val votes = row.optInt("vote_count").takeIf { it > 0 }?.let { "$it 票" }
        val label = listOfNotNull(face, votes).joinToString(" · ").ifEmpty { null }
        GalWorkImage(url, GalWorkImageKind.COVER, label, row.text("site").takeIf(String::isNotEmpty)?.let(::kungalSourceLabel))
    }
    val cover = kungalSafeCover(work)
    if (cover != null && none { it.kind == GalWorkImageKind.COVER && it.url == cover }) {
        add(GalWorkImage(cover, GalWorkImageKind.COVER, label = "当前封面", source = "鲲 Galgame"))
    }
    work.kungalRows("screenshots").mapNotNullTo(this) { row ->
        val url = kungalSafeArt(row.optJSONObject("image")) ?: return@mapNotNullTo null
        val source = row.text("site").takeIf(String::isNotEmpty)?.let(::kungalSourceLabel)
        GalWorkImage(url, GalWorkImageKind.SCREENSHOT, row.text("caption").take(160).ifEmpty { null }, source)
    }
}.distinctBy { Triple(it.kind, it.url, it.source) }.take(180)

private fun kungalTag(row: JSONObject): GalWorkTag? {
    if (row.optBoolean("is_sexual")) return null
    val name = kungalLocalizedName(row, limit = 90).takeIf(String::isNotEmpty) ?: return null
    val spoiler = row.text("spoiler").takeIf(kungalSpoilers::contains)
    val kind = when (row.text("tag_kind")) {
        "content" -> "游戏内容"
        "meta" -> "作品属性"
        else -> null
    }
    return GalWorkTag(name, kind, kungalEntityPage("tag", row), spoiler = spoiler != "none",
        spoilerLevel = spoiler)
}

private fun kungalRelation(row: JSONObject): GalWorkRelation? {
    if (row.text("object") != "work" || row.optBoolean("is_nsfw")) return null
    val name = kungalLocalizedName(row).takeIf(String::isNotEmpty) ?: return null
    val edges = row.kungalRows("relations")
    val relation = edges.map { it.text("phrase", "relation_type").take(100) }.filter(String::isNotEmpty).distinct()
        .joinToString(" · ").ifBlank { return null }
    val medium = row.text("medium")
    val mediumLabel = when (medium) {
        "manga" -> "漫画"
        "novel" -> "小说"
        "anime" -> "动画"
        "asmr" -> "音声"
        "doujin_game" -> "同人游戏"
        "music" -> "音乐"
        else -> null
    }
    val target = if (medium == "galgame") kungalOnlineGame(row) else null
    return GalWorkRelation(
        title = mediumLabel?.let { "$name（$it）" } ?: name,
        relation = relation,
        target = target,
        page = target?.pageUrl,
        cover = kungalSafeCover(row),
        released = kungalReleaseDate(row),
        types = edges.map { it.text("relation_type").take(64) }.filter(String::isNotEmpty).distinct(),
    )
}

private fun kungalSeries(row: JSONObject): GalWorkLink? {
    val name = kungalLocalizedName(row).takeIf(String::isNotEmpty) ?: return null
    val listed = row.optInt("listed_work_count").takeIf { it > 0 }?.let { "鲲站收录 $it 部" }
    val works = row.kungalRows("sample_works").filterNot { it.optBoolean("is_nsfw") }.map { kungalLocalizedName(it, 90) }
        .filter(String::isNotEmpty).distinct().take(5).joinToString("、").ifEmpty { null }
    val note = listOfNotNull(listed, works).joinToString(" · ").ifEmpty { null }
    return GalWorkLink(name, kungalEntityPage("series", row), note)
}

private fun kungalEngine(row: JSONObject): GalWorkLink? {
    val name = kungalLocalizedName(row).takeIf(String::isNotEmpty) ?: return null
    val description = kungalPlainText(row.text("description"), 200).ifEmpty { null }
    val count = row.optInt("catalog_work_count").takeIf { it > 0 }?.let { "$it 部作品使用" }
    return GalWorkLink(name, kungalEntityPage("engine", row), listOfNotNull(description, count).joinToString(" · ").ifEmpty { null })
}

private fun kungalExternalLink(row: JSONObject): GalWorkLink? {
    val url = galPublicWorkUrl(row.text("url")) ?: return null
    val site = row.text("site").takeIf(String::isNotEmpty) ?: return null
    val label = when (site) {
        "official_site" -> "官方网站"
        "steam" -> "Steam 资料页"
        "dlsite" -> "DLsite 资料页"
        "wikipedia" -> "维基百科"
        "wikidata" -> "Wikidata"
        "twitter" -> "X / Twitter"
        else -> kungalSourceLabel(site)
    }
    val id = row.text("page_id").take(32).takeIf { row.optBoolean("is_identity") && it.isNotEmpty() }
    return GalWorkLink(label, url, id)
}

private fun kungalScores(work: JSONObject): List<GalWorkScore> {
    val external = work.kungalRows("external_ratings").mapNotNull(::kungalScore)
    val count = work.optLong("rating_count").takeIf { it > 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()
    val value = work.optDouble("rating_score").takeIf { it in 0.0..10.0 }
    val local = external.firstOrNull { it.source == "NextMoe" }
        ?: if (count != null && value != null) GalWorkScore("NextMoe", value, 10, count, note = "贝叶斯评分") else null
    return (listOfNotNull(local) + external).distinctBy { it.source }.take(16)
}

private fun kungalScore(row: JSONObject): GalWorkScore? {
    val site = row.text("site").takeIf(String::isNotEmpty) ?: return null
    val scale = when (site) {
        "nextmoe", "vndb", "bangumi" -> 10
        "erogamescape", "howlongtobeat" -> 100
        "dlsite" -> 5
        else -> null
    }
    val value = row.optDouble("rating_value").takeIf { it.isFinite() && it >= 0 && (scale == null || it <= scale) }
        ?: return null
    val votes = row.optLong("vote_count").takeIf { it > 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()
    val rank = row.optInt("source_rank").takeIf { it > 0 }
    val buckets = row.kungalRows("buckets").mapNotNull { bucket ->
        val score = bucket.optDouble("bucket").takeIf { it.isFinite() && it >= 0 && (scale == null || it <= scale) }
            ?: return@mapNotNull null
        val count = bucket.optLong("vote_count", -1).takeIf { it >= 0 } ?: return@mapNotNull null
        GalWorkScoreBucket(score, count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    }.distinctBy { it.value }.sortedBy { it.value }.take(150)
    if (votes == null && buckets.isEmpty()) return null
    val stats = row.optJSONObject("stats")
    val note = buildList {
        when (site) {
            "nextmoe" -> add("贝叶斯评分")
            "vndb" -> add("加权平均 · 公开投票分布")
            "bangumi", "dlsite" -> add("平均分")
            "erogamescape" -> add("中位数 · 评分分布来自独立评论样本")
        }
        for ((key, label) in listOf("mean" to "平均", "stdev" to "标准差", "lowest" to "最低", "highest" to "最高")) {
            stats?.optDouble(key)?.takeIf { it.isFinite() && it >= 0 }?.let { add("$label $it") }
        }
    }.joinToString(" · ").ifEmpty { null }
    return GalWorkScore(kungalSourceLabel(site), value, scale, votes, rank, buckets, note)
}

private fun kungalPlaytime(row: JSONObject): GalWorkPlaytime? {
    val site = row.text("site").takeIf(String::isNotEmpty) ?: return null
    val minutes = row.optInt("minutes").takeIf { it > 0 } ?: return null
    val samples = row.optInt("vote_count").takeIf { it > 0 }
    val kind = when (site) {
        "nextmoe", "vndb", "erogamescape" -> "中位数"
        else -> null
    }
    return GalWorkPlaytime(kungalSourceLabel(site), minutes, samples, kind)
}

private fun kungalEntityPage(section: String, row: JSONObject): String? = row.text("id").takeIf(kungalDecimals::matches)
    ?.let { "https://www.kungal.com/galgame/$section/$it" }

private fun kungalSafeArt(row: JSONObject?): String? = row?.takeIf { it.text("sexual") == "safe" }?.let(::kungalImageUrl)

private fun kungalImageUrl(row: JSONObject): String? = galPublicWorkUrl(row.text("url"))
    ?.takeIf { it.toHttpUrlOrNull()?.port == 443 }

private fun kungalPlainText(raw: String, limit: Int): String = if (raw.isBlank()) "" else
    reviewPlainText(raw.take(limit * 2)).take(limit)

private fun JSONObject.kungalRows(key: String): List<JSONObject> = optJSONArray(key)?.objects().orEmpty()

private fun JSONObject.kungalStrings(key: String, length: Int = 80, limit: Int = 30): List<String> {
    val rows = optJSONArray(key) ?: return emptyList()
    return (0 until rows.length()).asSequence().mapNotNull { index ->
        (rows.opt(index) as? String)?.trim()?.take(length)?.takeIf(String::isNotEmpty)
    }.distinct().take(limit).toList()
}

private fun kungalSourceLabel(key: String): String = when (key) {
    "nextmoe" -> "NextMoe"
    "kungal" -> "鲲 Galgame"
    "vndb" -> "VNDB"
    "bangumi" -> "Bangumi"
    "erogamescape" -> "批评空间"
    "dlsite" -> "DLsite"
    "getchu" -> "Getchu"
    "cien", "ci-en" -> "Ci-en"
    "howlongtobeat" -> "HowLongToBeat"
    "ymgal" -> "月幕 Galgame"
    "official_site" -> "官方网站"
    "curated" -> "鲲站收录"
    "user" -> "用户上传"
    "upscale" -> "AI 超分"
    "ai_redraw" -> "AI 重绘"
    else -> key.take(64)
}

private fun kungalPlatformLabel(key: String): String = when (key) {
    "win", "windows" -> "Windows"
    "and", "android", "app" -> "Android"
    "ios" -> "iOS"
    "mac" -> "macOS"
    "lin", "linux" -> "Linux"
    "web" -> "网页版"
    "mob" -> "功能机"
    "emulator" -> "模拟器"
    "swi" -> "Nintendo Switch"
    "sw2" -> "Nintendo Switch 2"
    "n3d" -> "Nintendo 3DS"
    "nds" -> "Nintendo DS"
    "wii" -> "Wii"
    "wiu" -> "Wii U"
    "gba" -> "Game Boy Advance"
    "gbc" -> "Game Boy Color"
    "nes" -> "Famicom"
    "sfc" -> "Super Famicom"
    "ps1" -> "PlayStation"
    "ps2", "ps3", "ps4", "ps5" -> "PlayStation ${key.last()}"
    "psp" -> "PSP"
    "psv" -> "PlayStation Vita"
    "xb1" -> "Xbox"
    "xb3" -> "Xbox 360"
    "xbo" -> "Xbox One"
    "xxs" -> "Xbox Series X/S"
    "sat" -> "Saturn"
    "smd" -> "Mega Drive"
    "scd" -> "Mega-CD"
    "drc" -> "Dreamcast"
    "pce" -> "PC Engine"
    "pcf" -> "PC-FX"
    "tdo" -> "3DO"
    "p88" -> "PC-88"
    "p98" -> "PC-98"
    "x1s" -> "Sharp X1"
    "x68" -> "Sharp X68000"
    "fm7" -> "FM-7"
    "fm8" -> "FM-8"
    "fmt" -> "FM Towns"
    "msx" -> "MSX"
    "dos" -> "DOS"
    "dvd" -> "DVD 播放机"
    "bdp" -> "蓝光播放机"
    "vnd" -> "VNDS"
    "oth", "other", "others" -> "其他平台"
    else -> key
}

private fun kungalLanguageLabel(raw: String): String = when (raw.lowercase()) {
    "zh", "zh-hans", "zh-cn" -> "简体中文"
    "zh-hant", "zh-tw", "zh-hk" -> "繁体中文"
    "ja", "ja-jp" -> "日语"
    "en", "en-us", "en-gb" -> "英语"
    "ko", "ko-kr" -> "韩语"
    "ru" -> "俄语"
    "es" -> "西班牙语"
    "fr" -> "法语"
    "de" -> "德语"
    "other", "others" -> "其他语言"
    else -> raw
}
