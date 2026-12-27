package dev.mangaflow.data

enum class SearchTarget { TITLE, AUTHOR, TAG, TRANSLATION_GROUP }

enum class MangaTagKind { TAG, GENRE, CONVENTION }

data class MangaTag(
    val name: String,
    val path: String,
    val count: Int? = null,
    val kind: MangaTagKind = MangaTagKind.TAG,
    /** Real query identifiers; they are meaningful only to the provider that supplied them. */
    val providerPaths: Map<String, String> = emptyMap(),
    val aliases: List<String> = emptyList(),
)

data class MangaGenreDirectory(val tags: List<MangaTag>, val errors: Map<String, String> = emptyMap())

private val copyGenrePaths = setOf(
    "aiqing", "maoxian", "qihuan", "baihe", "xiaoyuan", "kehuan", "danmei", "shenghuo", "gedou", "xuanyi",
    "shengui", "zhichang", "jingji", "gaoxiao", "rexue", "hougong", "meishi", "zhentan", "mohuan",
    "zhanzheng", "lishi", "yishijie", "jingsong", "jizhan", "dushi", "chuanyue", "kongbu", "chongsheng",
    "shengcun", "wuxia", "zhuansheng", "xianxia",
)
private val conventionPath = Regex("(?:comiket|c)[1-9][0-9]{1,2}", RegexOption.IGNORE_CASE)

fun isCopyConventionTag(path: String): Boolean = conventionPath.matches(path)

/** Use the existing multilingual genre vocabulary and Copy aliases for display grouping only. */
private val localizedGenres by lazy {
    SiteRankingGenre.entries.associate { normalizedBodySourceTitle(it.id) to it.label }
}
private val equivalentGenreLabels = mapOf("恋爱" to "爱情", "日常" to "生活")

private fun catalogueTagName(name: String): String {
    val label = normalizedBodySourceTitle(name)
    val localized = localizedGenres[label] ?: label
    return equivalentGenreLabels[localized] ?: localized
}

/** Copy's path remains the stable selection key when a native genre shares the same label. */
fun combineOrdinarySearchTags(copyTags: List<MangaTag>, genres: List<MangaTag>, copyEnabled: Boolean = true): List<MangaTag> {
    val copy = if (!copyEnabled) emptyList() else copyTags.filter {
        it.name.isNotBlank() && it.path.isNotBlank() && !it.path.startsWith("label:")
    }.distinctBy(MangaTag::path).map { tag ->
        val kind = when {
            isCopyConventionTag(tag.path) -> MangaTagKind.CONVENTION
            tag.path in copyGenrePaths -> MangaTagKind.GENRE
            else -> MangaTagKind.TAG
        }
        tag.copy(kind = kind, providerPaths = mapOf("copy" to tag.path))
    }
    return (copy + genres).distinctBy(MangaTag::path).groupBy { tag ->
        if (tag.kind == MangaTagKind.CONVENTION) "copy-convention:${tag.path}"
        else catalogueTagName(tag.name).ifBlank { tag.path }
    }.values.flatMap { matching ->
        val bindings = matching.flatMap { it.providerPaths.entries }.groupBy({ it.key }, { it.value })
        // Two real IDs with the same label on one provider need to remain individually selectable.
        if (bindings.any { (_, paths) -> paths.distinct().size != 1 }) matching
        else {
            val first = matching.first()
            listOf(first.copy(
                kind = if (matching.any { it.kind == MangaTagKind.GENRE }) MangaTagKind.GENRE else first.kind,
                providerPaths = bindings.mapValues { (_, paths) -> paths.first() },
                aliases = matching.flatMap { it.aliases + it.name }.distinct().filterNot { it == first.name },
            ))
        }
    }
}

internal fun mangaGenreTag(sourceId: String, id: String, name: String): MangaTag {
    val label = localizedGenres[normalizedBodySourceTitle(name)] ?: name
    return MangaTag(label, "label:genre:$sourceId:$id", kind = MangaTagKind.GENRE,
        providerPaths = mapOf(sourceId to id), aliases = listOf(name).filterNot { it == label })
}

internal fun copyGenreDisplayKey(value: String): String = value.trim().lowercase().map { character ->
    val traditional = "愛歡樂嚮險園鬥輕懸職癒條節艦競偽熱勵轉換後偵戰歷異驚機無俠場戀"
    val simplified = "爱欢乐向险园斗轻悬职愈条节舰竞伪热励转换后侦战历异惊机无侠场恋"
    val index = traditional.indexOf(character)
    if (index >= 0) simplified[index] else character
}.filterNot(Char::isWhitespace).joinToString("")

internal fun copyGenreLookupKey(name: String) = when (val value = copyGenreDisplayKey(name)) {
    "romance", "恋爱" -> "爱情"
    "comedy" -> "搞笑"
    "fantasy" -> "奇幻"
    "schoollife" -> "校园"
    "sliceoflife" -> "生活"
    "horror" -> "恐怖"
    "mystery" -> "悬疑"
    "sci-fi", "scifi", "sciencefiction" -> "科幻"
    else -> value
}

/** Map display names to real Copy identifiers; another source's native path is never reused. */
fun copyTagForName(name: String, tags: List<MangaTag> = CopySearchTags): MangaTag? {
    val requested = copyGenreLookupKey(name)
    return tags.firstOrNull { copyGenreDisplayKey(it.name) == requested }
}

/**
 * Copy theme paths from Venera's public source configuration, pinned to
 * a04e05591f7832f7166d6660546613c114d6738a / copy_manga.js category_param_dict.
 * A known directory of actual source identifiers, not romanized display text.
 * Current comic metadata can add further source-returned names/paths.
 * C102-C108 identifiers are also present in CopyManga_Neo's ComicFilterDefaults
 * at 36ec484fb6ee166456f8025917963fcf8e9e2ce8 and Copy's public theme directory.
 */
val CopySearchTags: List<MangaTag> = listOf(
    MangaTag("愛情", "aiqing"),
    MangaTag("歡樂向", "huanlexiang"),
    MangaTag("冒險", "maoxian"),
    MangaTag("奇幻", "qihuan"),
    MangaTag("百合", "baihe"),
    MangaTag("校园", "xiaoyuan"),
    MangaTag("科幻", "kehuan"),
    MangaTag("東方", "dongfang"),
    MangaTag("耽美", "danmei"),
    MangaTag("生活", "shenghuo"),
    MangaTag("格鬥", "gedou"),
    MangaTag("轻小说", "qingxiaoshuo"),
    MangaTag("悬疑", "xuanyi"),
    MangaTag("其他", "qita"),
    MangaTag("神鬼", "shengui"),
    MangaTag("职场", "zhichang"),
    MangaTag("TL", "teenslove"),
    MangaTag("萌系", "mengxi"),
    MangaTag("治愈", "zhiyu"),
    MangaTag("長條", "changtiao"),
    MangaTag("四格", "sige"),
    MangaTag("节操", "jiecao"),
    MangaTag("舰娘", "jianniang"),
    MangaTag("竞技", "jingji"),
    MangaTag("搞笑", "gaoxiao"),
    MangaTag("伪娘", "weiniang"),
    MangaTag("热血", "rexue"),
    MangaTag("励志", "lizhi"),
    MangaTag("性转换", "xingzhuanhuan"),
    MangaTag("彩色", "COLOR"),
    MangaTag("後宮", "hougong"),
    MangaTag("美食", "meishi"),
    MangaTag("侦探", "zhentan"),
    MangaTag("AA", "aa"),
    MangaTag("音乐舞蹈", "yinyuewudao"),
    MangaTag("魔幻", "mohuan"),
    MangaTag("战争", "zhanzheng"),
    MangaTag("历史", "lishi"),
    MangaTag("异世界", "yishijie"),
    MangaTag("惊悚", "jingsong"),
    MangaTag("机战", "jizhan"),
    MangaTag("都市", "dushi"),
    MangaTag("穿越", "chuanyue"),
    MangaTag("恐怖", "kongbu"),
    MangaTag("C100", "comiket100"),
    MangaTag("重生", "chongsheng"),
    MangaTag("C99", "comiket99"),
    MangaTag("C101", "comiket101"),
    MangaTag("C102", "comiket102"),
    MangaTag("C103", "comiket103"),
    MangaTag("C104", "comiket104"),
    MangaTag("C105", "comiket105"),
    MangaTag("C106", "comiket106"),
    MangaTag("C107", "comiket107"),
    MangaTag("C108", "comiket108"),
    MangaTag("C97", "comiket97"),
    MangaTag("C96", "comiket96"),
    MangaTag("生存", "shengcun"),
    MangaTag("宅系", "zhaixi"),
    MangaTag("武侠", "wuxia"),
    MangaTag("C98", "C98"),
    MangaTag("C95", "comiket95"),
    MangaTag("FATE", "fate"),
    MangaTag("转生", "zhuansheng"),
    MangaTag("無修正", "Uncensored"),
    MangaTag("仙侠", "xianxia"),
    MangaTag("LoveLive", "loveLive"),
)
