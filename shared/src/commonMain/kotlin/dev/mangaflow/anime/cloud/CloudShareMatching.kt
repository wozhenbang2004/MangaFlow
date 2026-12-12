package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.animeCatalogueNames
import dev.mangaflow.anime.animeWorkDisplayKeys
import dev.mangaflow.anime.animeWorkTitleKey
import dev.mangaflow.anime.animeWorkTitlesConflict
import dev.mangaflow.anime.animeWrittenSeasonNumber
import dev.mangaflow.data.bodySourceSearchTerms
import dev.mangaflow.data.titleFragments
import dev.mangaflow.platform.normalizeNfkc

private val seasonMarker = Regex(
    """第\s*[一二三四五六七八九十0-9]+\s*(?:[季期]|シーズン)|(?<![a-z0-9])(?:season\s*|シーズン\s*|s)[0-9]{1,2}(?![0-9])|(?<![a-z0-9])[0-9]{1,2}(?:st|nd|rd|th)\s+season""",
    RegexOption.IGNORE_CASE,
)
private val aliases = Regex("""\s*[/／|｜]\s*""")

private val separators = Regex("""[\s:：·・—–_﹣-]+""")
private val privateWords = Regex("""(?i)://|www\.|(?:^|\s)[a-z]:[\\/]|[?&](?:pwd|token|code)=|提取码|提取碼|访问码|访问碼|密码|密碼""")

// Terms come exclusively from submitted public names and the matched catalogue entry.
internal fun publicCloudTitle(text: String): Boolean = text.length in 1..120 &&
    !privateWords.containsMatchIn(text) && text.any(Char::isLetterOrDigit)

private fun seriesName(value: String): String {
    val plain = normalizeNfkc(value).trim()
    val season = seasonMarker.find(plain) ?: return plain
    return plain.substring(0, season.range.first).trimEnd { it.isWhitespace() || it in "-_:：(（[" }
        .takeIf { animeWorkTitleKey(it).length >= 2 } ?: plain
}

/** Prefer unqualified titles as well as the precise edition. Some indexes tokenize punctuation literally. */
internal fun cloudSearchTerms(input: List<String>): List<String> {
    val names = input.map(String::trim).filter(::publicCloudTitle).distinct()
    val primary = names.firstOrNull() ?: return emptyList()
    val base = seriesName(primary)
    val compact = base.replace(separators, "")
    val variants = bodySourceSearchTerms(base)
    val primaryKey = animeWorkTitleKey(primary)
    val alternatives = names.drop(1).filter { animeWorkTitleKey(it) != primaryKey }.distinctBy(::animeWorkTitleKey)
    val tokens = titleFragments(base)
    val otherTokens = alternatives.firstOrNull()?.let { titleFragments(seriesName(it)) }.orEmpty()
    return buildList {
        add(primary)
        add(base)
        alternatives.firstOrNull()?.let { add(seriesName(it)) }
        addAll(tokens.take(2))
        if (compact.any { it in '一'..'鿿' }) add(compact)
        add(base.replace(separators, " "))
        addAll(variants)
        addAll(otherTokens.take(2))
        addAll(tokens)
        addAll(alternatives)
        addAll(names)
    }.map { it.take(60).trim() }.filter(::publicCloudTitle).distinctBy { it.lowercase() }.take(10)
}

internal fun cloudDetailTitles(detail: AnimeDetail): List<String> {
    val entries = listOfNotNull(detail.subject, detail.metadataSubject)
    return (entries.flatMap { listOf(it.title, it.originalTitle) } + entries.flatMap(::animeCatalogueNames))
        .map(String::trim).filter(String::isNotBlank).distinct()
}

/** Rank leads for a work. File-to-episode matching only happens after opening the selected share. */
internal class CloudShareMatching private constructor(
    private val names: List<String>, private val leadingNames: List<String>,
) {
    constructor(detail: AnimeDetail) : this(cloudDetailTitles(detail), listOfNotNull(
        detail.subject.title, detail.subject.originalTitle, detail.metadataSubject?.title,
        detail.metadataSubject?.originalTitle).filter(String::isNotBlank))

    constructor(query: String, aliases: List<String>) : this(
        (listOf(query) + aliases.filter(::publicCloudTitle)).distinct(), listOf(query))

    private val targetSeason = leadingNames.firstNotNullOfOrNull(::cloudTitleSeason)
    private val scopedNames = names.filter { targetSeason != null && cloudTitleSeason(it) == targetSeason }
    private val nameKeys = (names + names.map(::seriesName)).map(::animeWorkTitleKey)
        .filter { it.length >= 3 || it.length == 2 && it.any { c -> c in '一'..'鿿' } }.toSet()
    private val tokens = (leadingNames + names).distinctBy(::animeWorkTitleKey).take(4)
        .flatMap { titleFragments(seriesName(it)) }.map(::animeWorkTitleKey).filter { it.length >= 2 }.distinct()
    private val displayKeys = names.flatMap(::animeWorkDisplayKeys).toSet()
    private val scopedKeys = scopedNames.map(::animeWorkTitleKey).filter(String::isNotBlank).toSet()
    val queries = cloudSearchTerms(names)

    fun score(label: String): Int {
        if (label.isBlank()) return 0
        val normalized = normalizeNfkc(label)
        val key = animeWorkTitleKey(normalized)
        val containsName = nameKeys.any { it in key }
        val fragments = if (containsName) emptyList() else tokens.filter { it in key }
        if (!containsName && fragments.isEmpty() && key !in displayKeys && !aliases.containsMatchIn(normalized)) return 0
        val direct = key in displayKeys || normalized.split(aliases, limit = 8)
            .any { part -> animeWorkDisplayKeys(part).any { it in displayKeys } }
        val scoped = scopedKeys.any { it in key }
        if (!direct && !scoped && !containsName && fragments.isEmpty()) return 0
        val sourceSeason = cloudTitleSeason(normalized)
        if (targetSeason != null && sourceSeason != null && targetSeason != sourceSeason) return 0
        // Captions can contain release tags and a file name. A conflicting film or series edition is still a different work.
        val scope = seasonMarker.find(normalized)
        val title = if (scope == null) normalized else normalized.substring(0, scope.range.last + 1)
        if (animeWorkTitlesConflict(scopedNames.ifEmpty { leadingNames }, listOf(title))) return 0
        if (key in displayKeys || scoped) return 100
        if (direct || key in nameKeys) return 90
        if (containsName) return if (targetSeason == null || sourceSeason == targetSeason) 80 else 70
        // A fragment can recommend a share, never confirm it as this episode.
        // Count distinct evidence rather than letting one long word and its subwords win.
        val distinct = fragments.filter { fragment -> fragments.none { it != fragment && fragment in it } }
        val longest = distinct.maxOfOrNull(String::length) ?: return 0
        if (distinct.size == 1 && longest < 3) return 0
        return (distinct.size * 10 + longest.coerceAtMost(9)).coerceAtMost(60)
    }

    fun order(rows: List<ShareHint>, scores: MutableMap<String, Int> = mutableMapOf()): List<ShareHint> = rows
        .mapNotNull { row ->
            val rank = scores.getOrPut(row.label) { score(row.label) }
            if (rank == 0 || row.website == null) null else row.withPartialTitle(rank < 70) to rank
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
                result[key] = ShareHint(previous.type, label, previous.url, code, previous.partialTitle)
        }
    }
    return result.values.toList()
}
