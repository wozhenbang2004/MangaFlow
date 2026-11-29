package dev.mangaflow.galgame

import dev.mangaflow.anime.sources.animePublicUrl

internal data class GalWorkProfile(
    val titles: List<GalWorkTitle> = emptyList(),
    val descriptions: List<GalWorkDescription> = emptyList(),
    val facts: List<GalWorkFact> = emptyList(),
    val companies: List<GalWorkCompany> = emptyList(),
    val credits: List<GalWorkCreditGroup> = emptyList(),
    val characters: List<GalWorkCharacter> = emptyList(),
    val images: List<GalWorkImage> = emptyList(),
    val tags: List<GalWorkTag> = emptyList(),
    val relations: List<GalWorkRelation> = emptyList(),
    val series: List<GalWorkLink> = emptyList(),
    val engines: List<GalWorkLink> = emptyList(),
    val links: List<GalWorkLink> = emptyList(),
    val scores: List<GalWorkScore> = emptyList(),
    val playtimes: List<GalWorkPlaytime> = emptyList(),
    val editions: List<GalWorkEdition> = emptyList(),
    val warnings: List<String> = emptyList(),
)

internal data class GalWorkFact(val label: String, val value: String)
internal data class GalWorkTitle(val name: String, val language: String? = null, val role: String? = null)
internal data class GalWorkDescription(val text: String, val language: String? = null, val source: String? = null, val machine: Boolean = false)
internal data class GalWorkLink(val label: String, val url: String?, val note: String? = null)
internal data class GalWorkCompany(val name: String, val roles: List<String>, val page: String? = null, val image: String? = null)
internal data class GalWorkCredit(val name: String, val page: String? = null, val voiced: List<String> = emptyList())
internal data class GalWorkCreditGroup(val role: String, val people: List<GalWorkCredit>)
internal data class GalWorkCharacter(
    val id: String,
    val name: String,
    val original: String? = null,
    val role: String? = null,
    val portrait: String? = null,
    val figure: String? = null,
    val page: String? = null,
    val voices: List<GalWorkCredit> = emptyList(),
    val spoiler: Boolean = false,
    val description: String? = null,
    val spoilerLevel: String? = null,
)

internal enum class GalWorkImageKind(val title: String) { ARTWORK("横版原画"), COVER("封面"), SCREENSHOT("游戏截图"), GALLERY("图片") }

internal data class GalWorkImage(val url: String, val kind: GalWorkImageKind, val label: String? = null,
    val source: String? = null, val referer: String? = null)
internal data class GalWorkTag(val name: String, val kind: String? = null, val page: String? = null,
    val spoiler: Boolean = false, val spoilerLevel: String? = null)
internal data class GalWorkRelation(val title: String, val relation: String, val target: GalOnlineGame? = null,
    val page: String? = null, val cover: String? = null, val released: String? = null, val types: List<String> = emptyList())
internal data class GalWorkScore(val source: String, val value: Double, val scale: Int? = null, val votes: Int? = null,
    val rank: Int? = null, val histogram: List<GalWorkScoreBucket> = emptyList(), val note: String? = null)
internal data class GalWorkScoreBucket(val value: Double, val votes: Int)
internal data class GalWorkPlaytime(val source: String, val minutes: Int, val samples: Int? = null, val kind: String? = null)
internal data class GalWorkEdition(
    val id: String,
    val title: String,
    val released: String? = null,
    val platforms: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val kind: String? = null,
    val companies: List<String> = emptyList(),
    val links: List<GalWorkLink> = emptyList(),
    val notes: List<String> = emptyList(),
)

internal fun galPublicWorkUrl(value: String?): String? = value?.trim()?.takeIf { it.length in 1..2048 }
    ?.let { runCatching { animePublicUrl(it).toString() }.getOrNull() }
