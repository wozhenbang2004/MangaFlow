package dev.mangaflow.anime.ui

import dev.mangaflow.anime.AnimeSubject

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
    """(?:暂无(?:中文|相关|本片)?(?:剧情|内容|介绍|简介|描述|资料|剧情简介)?|(?:简介|剧情|介绍|资料)?(?:待补充|更新中|待更新))[。.…！!]*""",
)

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
