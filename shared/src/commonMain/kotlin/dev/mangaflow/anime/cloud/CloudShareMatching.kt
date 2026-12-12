package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.animeCatalogueNames
import dev.mangaflow.anime.animeWorkDisplayKeys
import dev.mangaflow.anime.animeWorkTitleKey
import dev.mangaflow.anime.animeWorkTitlesConflict
import dev.mangaflow.anime.animeWrittenSeasonNumber
import dev.mangaflow.platform.normalizeNfkc

private val seasonMarker = Regex(
    """第\s*[一二三四五六七八九十0-9]+\s*(?:[季期]|シーズン)|(?<![a-z0-9])(?:season\s*|シーズン\s*|s)[0-9]{1,2}(?![0-9])|(?<![a-z0-9])[0-9]{1,2}(?:st|nd|rd|th)\s+season""",
    RegexOption.IGNORE_CASE,
)
private val aliases = Regex("""\s*[/／|｜]\s*""")

/** Rank leads for a work. File-to-episode matching only happens after opening the selected share. */
internal class CloudShareMatching(detail: AnimeDetail) {
    private val names = listOfNotNull(detail.subject, detail.metadataSubject).flatMap(::animeCatalogueNames).distinct()
    private val leadingNames = listOfNotNull(detail.subject.title, detail.subject.originalTitle,
        detail.metadataSubject?.title, detail.metadataSubject?.originalTitle).filter(String::isNotBlank)
    private val targetSeason = leadingNames.firstNotNullOfOrNull(::cloudTitleSeason)
    private val scopedNames = names.filter { targetSeason != null && cloudTitleSeason(it) == targetSeason }
    private val nameKeys = names.map(::animeWorkTitleKey).filter { it.length >= 3 || it.length == 2 && it.any { c -> c in '一'..'鿿' } }.toSet()
    private val displayKeys = names.flatMap(::animeWorkDisplayKeys).toSet()
    private val scopedKeys = scopedNames.map(::animeWorkTitleKey).toSet()

    val queries = (listOf(detail.subject.title) + scopedNames + listOfNotNull(detail.metadataSubject?.title) + names)
        .map { it.trim().take(60) }.filter(String::isNotBlank).distinctBy(::animeWorkTitleKey).take(4)

    fun score(label: String): Int {
        if (label.isBlank()) return 0
        val normalized = normalizeNfkc(label)
        val key = animeWorkTitleKey(normalized)
        val display = (listOf(normalized) + normalized.split(aliases, limit = 8)).flatMap(::animeWorkDisplayKeys)
        val direct = display.any { it in displayKeys }
        val scoped = scopedKeys.any { it.isNotBlank() && it in key }
        val containsName = nameKeys.any { it in key }
        if (!direct && !scoped && !containsName) return 0
        val sourceSeason = cloudTitleSeason(normalized)
        if (targetSeason != null && sourceSeason != null && targetSeason != sourceSeason) return 0
        // Captions can contain release tags and a file name. A conflicting film or series edition is still a different work.
        val scope = seasonMarker.find(normalized)
        val title = if (scope == null) normalized else normalized.substring(0, scope.range.last + 1)
        if (animeWorkTitlesConflict(scopedNames.ifEmpty { leadingNames }, listOf(title))) return 0
        if (scoped) return 4
        if (direct && (targetSeason == null || sourceSeason == targetSeason)) return 4
        if (direct && key in nameKeys) return 3
        if (!containsName) return 0
        return if (targetSeason == null || sourceSeason == targetSeason) 2 else 1
    }

    fun order(rows: List<ShareHint>, scores: MutableMap<String, Int> = mutableMapOf()): List<ShareHint> = rows
        .mapNotNull { row ->
            val rank = scores.getOrPut(row.label) { score(row.label) }
            if (rank == 0 || row.website == null) null else row to rank
        }.sortedByDescending { it.second }.map { it.first }
}

private fun cloudTitleSeason(title: String): Int? {
    val text = normalizeNfkc(title)
    val marker = seasonMarker.find(text) ?: return null
    return animeWrittenSeasonNumber(text.substring(0, marker.range.last + 1))
}

/** Different listings of a share can supply its title or its missing access code. */
internal fun mergeCloudShares(rows: List<ShareHint>): List<ShareHint> {
    val result = linkedMapOf<String, ShareHint>()
    for (row in rows) {
        val key = row.website?.identity ?: row.url
        val previous = result[key]
        if (previous == null) {
            result[key] = row
        } else {
            val label = previous.label.ifBlank { row.label }
            // A second listing can carry the extraction code only in the share URL.
            val code = previous.website?.code?.takeIf(String::isNotEmpty)
                ?: row.website?.code?.takeIf(String::isNotEmpty) ?: previous.code.ifBlank { row.code }
            if (label != previous.label || code != previous.code)
                result[key] = ShareHint(previous.type, label, previous.url, code)
        }
    }
    return result.values.toList()
}
