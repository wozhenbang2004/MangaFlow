package dev.mangaflow.anime.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.canonicalDoubanId

// Some catalogues append the Japanese text after an inline heading, even in cached entries.
private val originalSynopsisHeading = Regex(
    """[\[［【(（]\s*(?:简介原文|原文简介|日[文语](?:原文|简介)|日本語|原文)\s*[\]］】)）]|(?:^|[\r\n])\s*(?:简介原文|原文简介|日[文语](?:原文|简介)|日本語)\s*[:：]""",
)
private val chineseSynopsisHeading = Regex(
    """^\s*(?:[\[［【(（]\s*(?:中文(?:简介|翻译)|剧情简介)\s*[\]］】)）]|(?:中文(?:简介|翻译)|剧情简介)\s*[:：])\s*""",
)
private val kana = Regex("[ぁ-ゖァ-ヺゝゞヽヾｦ-ﾟ]")
// A literal empty-state label from the playback site must not mask a verified synopsis.
private val missingSynopsis = Regex(
    """(?:暂无(?:中文|相关|本片)?(?:剧情|内容|介绍|简介|描述|资料|剧情简介)?|(?:简介|剧情|介绍|资料)?(?:待补充|更新中|待更新)|null|n/a|no (?:description|synopsis)(?: available)?)[。.…！!]*""",
    RegexOption.IGNORE_CASE,
)

internal data class AnimeSynopsisText(val text: String, val original: Boolean = false, val fromBoundSource: Boolean = false) {
    val heading: String get() = if (original) "剧情简介 · 原文" else "剧情简介"
    val attribution: String? get() = if (fromBoundSource) "来自已关联的播放来源" else null
    val excerpt: String = attribution?.let { "$it · $text" } ?: text
}

/** A manually confirmed ID outranks automatic matches. Accept its hydrated copy on every surface. */
internal fun AnimeDetail.linkedAnimeMetadata(entry: AnimeLibraryEntry?): AnimeSubject? {
    if ("native-source" !in subject.externalIds && subject.canonicalDoubanId() == null) return null
    val saved = entry?.takeIf { it.subject.id == subject.id }
    val manual = saved?.nativeMetadata
    val reference = if (manual != null) {
        metadataSubject?.takeIf { it.id == manual.id && it.description.isNotBlank() } ?: manual
    } else metadataSubject.takeUnless { saved?.metadataAutoMatchDisabled == true }
    return reference?.takeIf { it.canonicalBangumiId() != null }
}

/** Only a verified binding on the same open work can supplement missing copy.
 * It is presentation text, never a new metadata or discussion reference. */
@Composable
internal fun rememberAnimeWorkSynopsis(subject: AnimeSubject, metadata: AnimeSubject?, state: AnimeScreenState): AnimeSynopsisText {
    val confirmed = remember(subject.description, metadata?.description) { animeSynopsisText(subject, metadata) }
    if (confirmed.text.isNotBlank() || state.detail?.subject?.id != subject.id || state.libraryReadUnavailable) return confirmed
    return remember(subject, state.sourceBindings, state.sourceCatalogs) {
        val copy = state.boundWorkSynopsis
        if (copy.isBlank()) confirmed else {
            val source = animeSynopsisText(subject.copy(description = copy), null)
            if (source.text.isBlank()) confirmed else source.copy(fromBoundSource = true)
        }
    }
}

/** Prefer Chinese from either confirmed catalogue. A translation can be missing while
 * the source still supplies a complete original. Keep that text explicitly labelled. */
internal fun animeSynopsisText(subject: AnimeSubject, metadata: AnimeSubject?): AnimeSynopsisText {
    val localized = animeChineseSynopsis(subject, metadata)
    if (localized.isNotBlank()) return AnimeSynopsisText(localized)
    val original = sequenceOf(subject.description, metadata?.description.orEmpty())
        .map { raw ->
            raw.replace(originalSynopsisHeading, "\n").replaceFirst(chineseSynopsisHeading, "")
                .lineSequence().map { it.trim().trimStart(':', '：').trimStart() }
                .filter { line -> line.any(Char::isLetter) && !missingSynopsis.matches(line) }.joinToString("\n\n")
        }.firstOrNull(String::isNotBlank).orEmpty()
    return AnimeSynopsisText(original, original.isNotBlank())
}

internal fun animeChineseSynopsis(subject: AnimeSubject, metadata: AnimeSubject?): String {
    return sequenceOf(subject.description, metadata?.description.orEmpty())
        .map { raw ->
            val text = raw.trim().replaceFirst(chineseSynopsisHeading, "")
            val original = originalSynopsisHeading.find(text)
            val localized = if (original == null) text else text.substring(0, original.range.first)
                .trimEnd(' ', '\n', '\r', ':', '：')
            localized.lineSequence().map(String::trim).filterNot(missingSynopsis::matches).filter { line ->
                val han = line.count { it in '\u3400'..'\u9fff' }
                val japanese = kana.findAll(line).count()
                han > 0 && (japanese < 4 || japanese * 5 < han)
            }.joinToString("\n\n")
        }
        .firstOrNull(String::isNotBlank)
        .orEmpty()
}
