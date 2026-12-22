package dev.mangaflow.anime.cloud

import dev.mangaflow.data.titleFragments
import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.AnimeDiscoveryFormat
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeEpisodeKind
import dev.mangaflow.anime.animeCatalogueNames
import dev.mangaflow.anime.animeDeclaredHeight
import dev.mangaflow.anime.animeEpisodeCaption
import dev.mangaflow.anime.animeWorkTitleKey
import dev.mangaflow.anime.animeWrittenSeasonNumber
import dev.mangaflow.anime.sources.sourceEpisodeKind
import dev.mangaflow.anime.sources.sourceEpisodeMarker
import dev.mangaflow.anime.uniqueAnimeEpisodeCaptions
import dev.mangaflow.platform.normalizeNfkc

private val seasonLabel = Regex(
    """第\s*[零〇一二三四五六七八九十0-9]{1,3}\s*(?:季|期|シーズン)|(?<![a-z])(?:season[ ._-]*|s|シーズン)(\d{1,2})(?!\d)|\d{1,2}(?:st|nd|rd|th)\s+season""",
    RegexOption.IGNORE_CASE,
)
private val episodeLabel = Regex(
    """第\s*[零〇一二三四五六七八九十百千0-9.]+\s*[话話回集]|s\d{1,2}[ ._-]*ep?\.?\s*\d{1,4}(?:\.\d+)?|(?<![a-z])(?:ep(?:isode)?|e|#)[ ._-]*\d{1,4}(?:\.\d+)?""",
    RegexOption.IGNORE_CASE,
)
private val specialLabel = Regex(
    """(?<![a-z])(ova|oad|specials?|sp|ncop|nced|op|ed|pv|trailer)(?![a-z])|特别篇|特別篇|番外|特典|总集篇|總集篇""",
    RegexOption.IGNORE_CASE,
)
private val episodeIndex = Regex("""(?:^|[\[【(\s._-])(\d{1,4}(?:\.\d+)?)(?:v\d+)?(?=$|[\]】)\s._-])""", RegexOption.IGNORE_CASE)
private val episodeSpan = Regex("""(?:^|[^0-9])\d{1,4}\s*(?:~|～|至|到|–|-)\s*(?:ep?)?\d{1,4}(?![\dp])""", RegexOption.IGNORE_CASE)
private val splitPart = Regex("""[上下][集篇部]|[前後后]篇|(?:\d|\s|\[)[上下](?:$|[\s\]）)])|(?:part|pt)[ ._-]*\d+""", RegexOption.IGNORE_CASE)
private val movieLabel = Regex("""剧场版|劇場版|电影版|電影版|(?<![a-z])movie(?![a-z])""", RegexOption.IGNORE_CASE)
private val idLabel = Regex("""(?:bangumi|bgm)[ ._:=#-]*(\d+)""", RegexOption.IGNORE_CASE)
private val yearLabel = Regex("""(?:^|[\[( ＿._-])((?:19|20)\d{2})(?=$|[\]) ＿._-])""")
private val subtitleDir = Regex("""(?:subs?|subtitles?|字幕|外挂字幕|字幕文件)(?:[ ._-].*)?""", RegexOption.IGNORE_CASE)
private val initialTag = Regex("""^[\[【]([^\]】]{1,70})[\]】]""")
private val qualityTags = Regex("""(?:\d{3,4}p|\d+x\d+|[48]k|hevc|avc|av1|[hx]\.?26[45]|web(?:-?dl|rip)?|bd(?:rip)?|blu-?ray|\d+bit|hdr\d*|aac|flac|chs|cht|简体|繁体|中字)(?![a-z])""", RegexOption.IGNORE_CASE)
private val codecLabel = Regex("""(?<![a-z0-9])(?:[hx]\.?26[45]|hevc|avc|av1)(?![a-z0-9])""", RegexOption.IGNORE_CASE)
private val depthLabel = Regex("""(?<!\d)(8|10|12)[ -]?bit""", RegexOption.IGNORE_CASE)
private val rangeLabel = Regex("""(?<![a-z])(?:hdr10\+?|hdr|sdr|hlg|dolby[ ._-]?vision)(?![a-z])""", RegexOption.IGNORE_CASE)
private val bdLabel = Regex("""(?<![a-z])(?:bd(?:rip|remux)?|blu[ ._-]?ray)(?![a-z])""", RegexOption.IGNORE_CASE)
private val webLabel = Regex("""(?<![a-z])web(?:[ ._-]?dl|rip)?(?![a-z])""", RegexOption.IGNORE_CASE)
private val languages = listOf(
    "简中" to Regex("""简体|簡體|简中|简繁|简日|(?<![a-z])(?:chs|zh[._-]?(?:cn|hans)|sc)(?![a-z])""", RegexOption.IGNORE_CASE),
    "繁中" to Regex("""繁[体體中日]|[简簡]繁|(?<![a-z])(?:cht|zh[._-]?(?:tw|hant)|tc)(?![a-z])""", RegexOption.IGNORE_CASE),
    "日文" to Regex("""日[文语語]|中日|[简繁]日|(?<![a-z])(?:ja|jp|jpn)(?![a-z])""", RegexOption.IGNORE_CASE),
    "英文" to Regex("""英[文语語]|中英|(?<![a-z])(?:en|eng)(?![a-z])""", RegexOption.IGNORE_CASE),
    "中文" to Regex("""中字|中文|(?<![a-z])(?:zh|chi|zho)(?![a-z-])""", RegexOption.IGNORE_CASE),
)

private fun seasonOf(text: String): Int? = seasonLabel.findAll(text).lastOrNull()?.let { m ->
    m.groupValues[1].toIntOrNull() ?: animeWrittenSeasonNumber(m.value)
}

private fun episodeOf(stem: String, special: MatchResult?): Double? {
    val marked = episodeLabel.find(stem)?.value?.uppercase()
    if (marked != null) return sourceEpisodeMarker(marked)?.number
        ?: marked.substringAfterLast('E', "").trimStart('P', '.', ' ').toDoubleOrNull()
        ?: marked.trimStart('e','E','p','P','#',' ','.','_','-').toDoubleOrNull()
    val withoutSeason = seasonLabel.replace(stem, " ")
    val bare = special?.let { stem.substring(it.range.last + 1).trimStart('.', ' ', '_', '-') } ?: withoutSeason
    return episodeIndex.findAll(qualityTags.replace(bare, " ")).mapNotNull { it.groupValues[1].toDoubleOrNull() }
        .filterNot { it in 1900.0..2099.0 }.lastOrNull()
}

private fun inferredQuality(file: CloudFile, subs: List<CloudFile>): MediaQuality {
    val text = normalizeNfkc(file.name)
    val release = text + " " + file.path.substringBeforeLast('/').substringAfterLast('/')
    val codec = when (codecLabel.find(release)?.value?.lowercase()?.replace(".", "")) {
        "hevc", "h265", "x265" -> "HEVC"
        "avc", "h264", "x264" -> "AVC"
        "av1" -> "AV1"
        else -> ""
    }
    val labels = (listOf(text) + subs.map { it.name }).joinToString(" ")
    val subsLabel = languages.filter { it.second.containsMatchIn(labels) }.joinToString("/") { it.first }
    return MediaQuality(
        height = animeDeclaredHeight(text) ?: animeDeclaredHeight(release), codec = codec,
        release = when {
            bdLabel.containsMatchIn(release) -> "BD"
            webLabel.containsMatchIn(release) -> "WEB"
            else -> ""
        },
        subtitle = subsLabel, bitDepth = depthLabel.find(release)?.groupValues?.get(1)?.toIntOrNull(),
        dynamicRange = rangeLabel.find(release)?.value?.uppercase().orEmpty(),
        group = initialTag.find(text)?.groupValues?.get(1)?.takeIf { tag ->
            tag.any(Char::isLetter) && !qualityTags.containsMatchIn(tag) && !episodeLabel.matches(tag)
        }.orEmpty(),
    )
}

private fun CloudFile.parentDirectory(): String = path.substringBeforeLast('/').ifEmpty { "/" }
private fun CloudFile.stem(evidenceName: String = name) = normalizeNfkc(evidenceName.substringBeforeLast('.')).trim()
private fun CloudFile.sidecarOwner(): String {
    val directory = parentDirectory()
    val above = directory.substringBeforeLast('/').ifEmpty { "/" }
    return when {
        subtitleDir.matches(directory.substringAfterLast('/')) -> above
        subtitleDir.matches(above.substringAfterLast('/')) -> above.substringBeforeLast('/').ifEmpty { "/" }
        else -> directory
    }
}

/** Hash the sidecar stems once per listing. A prefix such as 1 must not match 10 or 1.5. */
private class Sidecars(files: Collection<CloudFile>) {
    private val exact = mutableMapOf<Pair<String, String>, MutableList<CloudFile>>()
    private val numbered = mutableMapOf<Triple<String, Int?, Double>, MutableList<CloudFile>>()
    init {
        for (sub in files) {
            if (!sub.isSubtitle) continue
            val directory = sub.sidecarOwner()
            val stem = sub.stem().lowercase()
            val base = stem.substringBeforeLast('.', stem).takeIf {
                val suffix = stem.substringAfterLast('.')
                suffix.isNotBlank() && !suffix.first().isDigit()
            } ?: stem
            exact.getOrPut(directory to stem) { mutableListOf() }.add(sub)
            if (base != stem) exact.getOrPut(directory to base) { mutableListOf() }.add(sub)
            if (base.toDoubleOrNull() == null && !episodeLabel.matches(base)) continue
            val number = episodeOf(base, null) ?: continue
            numbered.getOrPut(Triple(directory, seasonOf(base), number)) { mutableListOf() }.add(sub)
        }
    }

    fun forVideo(file: CloudFile): List<CloudFile> {
        val directory = file.parentDirectory()
        val stem = file.stem().lowercase()
        val direct = exact[directory to stem].orEmpty()
        if (specialLabel.containsMatchIn(stem)) return direct
        val number = episodeOf(stem, null) ?: return direct
        val season = seasonOf(stem) ?: seasonOf(directory)
        val sameSeason = numbered[Triple(directory, season, number)].orEmpty()
        val unscoped = if (season == null) emptyList() else numbered[Triple(directory, null, number)].orEmpty()
        return (direct + sameSeason + unscoped).distinctBy { it.path }
    }
}

/** All work/episode decisions are projections onto the real catalogue, never synthetic episode numbers. */
internal class DriveMatching(private val detail: AnimeDetail) {
    private val subjects = listOfNotNull(detail.subject, detail.metadataSubject)
    private val names = subjects.flatMap(::animeCatalogueNames).distinct()
    private val fullKeys = names.map(::animeWorkTitleKey).filter(String::isNotBlank).toSet()
    private val roots = names.map { animeWorkTitleKey(seasonLabel.replace(it, "")) }.filter { it.length >= 2 }.toSet()
    private val season = names.mapNotNull(::seasonOf).distinct().singleOrNull()
    private val specialWork = subjects.any { it.format == AnimeDiscoveryFormat.SPECIAL } || names.any(specialLabel::containsMatchIn)
    private val bangumi = subjects.mapNotNull { it.externalIds["bangumi"] ?: it.id.takeIf { id -> id.startsWith("bangumi:") }?.substringAfter(':') }.toSet()
    private val episodes = detail.episodes.filter { it.subjectId == detail.subject.id }
    private val byNumber = episodes.flatMap { e -> setOfNotNull(e.number, e.numberInSubject).map { n -> (e.kind to n) to e } }
        .groupBy({ it.first }, { it.second })
    private val byCaption = uniqueAnimeEpisodeCaptions(episodes, AnimeEpisode::title)
    private val movie = subjects.any { it.format == AnimeDiscoveryFormat.MOVIE } || names.any(movieLabel::containsMatchIn)

    private val fragments by lazy {
        subjects.flatMap { listOf(it.title, it.originalTitle) }.distinct()
            .flatMap(::titleFragments).map(::animeWorkTitleKey).filter { it.length >= 3 }.distinct()
    }

    fun relevant(path: String): Boolean {
        if (hasWorkName(path)) return true
        val key = animeWorkTitleKey(path)
        return fragments.any { it in key }
    }

    private fun hasWorkName(path: String): Boolean {
        if (idLabel.find(path)?.groupValues?.get(1)?.let(bangumi::contains) == true) return true
        val key = animeWorkTitleKey(path)
        return roots.any { key.contains(it) } || fullKeys.any { it.length >= 2 && key.contains(it) } ||
            path.split('/').any { animeWorkTitleKey(it) in fullKeys }
    }

    fun match(files: Collection<CloudFile>, pinned: Set<String>, selected: (CloudFile) -> Boolean): List<MediaAsset> =
        match(files, pinned, CloudFile::name, selected)

    /** A provider can supply a text view for episode parsing without rewriting the file identity. */
    fun match(files: Collection<CloudFile>, pinned: Set<String>, evidenceName: (CloudFile) -> String,
        selected: (CloudFile) -> Boolean): List<MediaAsset> {
        val subs = Sidecars(files)
        return files.filter { it.isVideo }.mapNotNull { file ->
            val forced = pinned.any { file.path.startsWith(it.trimEnd('/') + "/") }
            if (!forced && !hasWorkName(file.path) && !selected(file)) {
                val key = animeWorkTitleKey(file.path)
                if (fragments.none { it in key }) return@mapNotNull null
                // An episode number from a partial title is never a playback selection.
                return@mapNotNull identify(file, subs.forVideo(file), evidenceName(file))
                    .copy(episodeId = null, confidence = Confidence.LOW)
            }
            identify(file, subs.forVideo(file), evidenceName(file))
        }
    }

    private fun identify(file: CloudFile, subs: List<CloudFile>, evidenceName: String): MediaAsset {
        val stem = file.stem(evidenceName)
        val path = file.parentDirectory() + "/" + stem
        val special = specialLabel.find(stem)
        val actualSeason = seasonOf(path)
        val kind = when (special?.value?.lowercase()) {
            "op", "ncop" -> AnimeEpisodeKind.OPENING
            "ed", "nced" -> AnimeEpisodeKind.ENDING
            "trailer", "pv" -> AnimeEpisodeKind.TRAILER
            null -> if (actualSeason == 0 || specialLabel.containsMatchIn(file.parentDirectory().substringAfterLast('/')))
                AnimeEpisodeKind.SPECIAL else sourceEpisodeKind(stem)
            else -> AnimeEpisodeKind.SPECIAL
        }
        val raw = episodeOf(stem, special)
        val number = raw?.takeUnless { animeWorkTitleKey(stem) in fullKeys }
        val numberMatches = number?.let { byNumber[kind to it] }.orEmpty()
        val caption = animeEpisodeCaption(stem)?.takeIf { it !in fullKeys }?.let { byCaption[it] }?.takeIf { it.kind == kind }
        val feature = when {
            movie && number == null && kind == AnimeEpisodeKind.MAIN -> episodes.singleOrNull { it.kind == kind }
            specialWork && kind == AnimeEpisodeKind.SPECIAL -> episodes.singleOrNull()?.takeIf {
                number == null || it.number == number || it.numberInSubject == number
            }
            else -> null
        }
        val row = numberMatches.singleOrNull() ?: caption ?: feature

        val id = idLabel.find(path)?.groupValues?.get(1)
        val year = yearLabel.find(path)?.groupValues?.get(1)?.toIntOrNull()
        val titlePart = yearLabel.replace(qualityTags.replace(seasonLabel.replace(episodeLabel.replace(stem, ""), ""), ""), " ")
        val exact = id != null && id in bangumi || (file.parentDirectory().split('/') +
            listOf(titlePart, titlePart.replace(initialTag, "").replace(episodeIndex, ""))).any {
            val key = animeWorkTitleKey(seasonLabel.replace(it, ""))
            key in fullKeys || key in roots
        }
        val conflict = id != null && bangumi.isNotEmpty() && id !in bangumi ||
            year != null && detail.subject.year != null && year != detail.subject.year ||
            season != null && actualSeason != null && actualSeason != 0 && actualSeason != season ||
            !movie && movieLabel.containsMatchIn(path) || caption != null && caption != row
        val ambiguous = episodeSpan.containsMatchIn(stem) || splitPart.containsMatchIn(stem) ||
            (actualSeason != 0 && (season ?: 1) != (actualSeason ?: 1)) || numberMatches.size > 1
        val confidence = when {
            conflict -> Confidence.LOW
            exact && !ambiguous && row != null -> Confidence.HIGH
            exact || row != null -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
        return MediaAsset(file, row?.id, confidence, inferredQuality(file, subs), subs)
    }
}

internal fun rankedCloudMedia(
    items: List<MediaAsset>, preference: CloudPreference, accounts: List<CloudAccount>,
): List<MediaAsset> {
    val preferredAccount = preference.accountId.takeIf { id -> accounts.any { it.id == id } } ?: accounts.firstOrNull()?.id
    val language = languages.firstOrNull { it.second.containsMatchIn(preference.subtitle) }?.first ?: preference.subtitle
    return items.sortedWith(compareByDescending<MediaAsset> { it.confirmed }
        .thenBy { it.confidence.ordinal }
        .thenByDescending { it.episodeId != null }
        .thenByDescending { it.file.accountId == preferredAccount && preference.accountId.isNotBlank() }
        .thenByDescending { language.isNotBlank() && it.quality.subtitle.contains(language, ignoreCase = true) }
        .thenByDescending { it.quality.codec.equals(preference.codec, ignoreCase = true) && preference.codec.isNotBlank() }
        .thenByDescending { it.quality.release.equals(preference.release, ignoreCase = true) && preference.release.isNotBlank() }
        .thenBy { if (preference.fast) it.file.size ?: Long.MAX_VALUE else 0L }
        .thenByDescending { it.quality.height ?: 0 }
        .thenByDescending { it.file.accountId == preferredAccount }
        .thenBy { it.file.path })
}
