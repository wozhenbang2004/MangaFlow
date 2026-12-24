package dev.mangaflow.ui

import dev.mangaflow.data.CopyMangaRepository
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaDetail
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.ReadingProgress

private const val CopyNumberedMojibakePrefix = "\u00e7\u00ac\u00ac" // UTF-8 for 第 read as single-byte text.
private val CopyNumberedChapter = Regex("""^\s*第\s*[0-9０-９零〇一二三四五六七八九十百千两兩]+(?:[.．][0-9０-９]+)?\s*[話话章卷回集節节]""")
// Windows-1252's 0x80..0x9F range. Unassigned slots have no recoverable glyph.
private const val Windows1252C1 = "\u20ac\u0000\u201a\u0192\u201e\u2026\u2020\u2021" +
    "\u02c6\u2030\u0160\u2039\u0152\u0000\u017d\u0000" +
    "\u0000\u2018\u2019\u201c\u201d\u2022\u2013\u2014" +
    "\u02dc\u2122\u0161\u203a\u0153\u0000\u017e\u0178"

private fun decodeCopyShelfCaption(value: String, windows1252: Boolean): String? {
    val bytes = ByteArray(value.length)
    for ((index, character) in value.withIndex()) {
        val code = character.code
        val byte = if (!windows1252) code.takeIf { it <= 0xff } ?: return null
        else if (code < 0x80 || code in 0xa0..0xff) code
        else Windows1252C1.indexOf(character).takeIf { it >= 0 }?.plus(0x80) ?: return null
        bytes[index] = byte.toByte()
    }
    val decoded = try {
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (_: Exception) {
        return null
    }
    return decoded.takeIf { it.encodeToByteArray().contentEquals(bytes) }
}

/** Only the Copy shelf's numbered chapter caption. A lost byte cannot reconstruct a name. */
internal fun copyShelfChapterCaption(value: String, exactCatalogTitle: () -> String? = { null }): String {
    if (!value.trimStart().startsWith(CopyNumberedMojibakePrefix)) return value
    val decoded = decodeCopyShelfCaption(value, windows1252 = false) ?: decodeCopyShelfCaption(value, windows1252 = true)
    if (decoded != null && '\uFFFD' !in decoded)
        return decoded.takeIf(CopyNumberedChapter::containsMatchIn) ?: value
    return exactCatalogTitle()?.takeIf {
        it.isNotBlank() && '\uFFFD' !in it && !it.trimStart().startsWith(CopyNumberedMojibakePrefix)
    } ?: "已保存章节"
}

private fun Manga.hasNativeCopyCaption(chapterId: String): Boolean =
    sourceId == "copy" && !SourceKeys.isEncoded(id) && !SourceKeys.isEncoded(chapterId)

/** Repair only a native Copy progress label, without reading a catalog or changing the saved record. */
internal fun ReadingProgress.continueChapterCaption(): String {
    if (!chapterTitle.trimStart().startsWith(CopyNumberedMojibakePrefix)) return chapterTitle
    if (manga.id.isBlank() || chapterId.isBlank() || !manga.hasNativeCopyCaption(chapterId) ||
        manga.id.startsWith("local:") || chapterId.startsWith("local:") ||
        manga.sourceUrl == DownloadStore.LOCAL_SOURCE_URL ||
        (manga.sourceMangaId.isNotBlank() && manga.sourceMangaId != manga.id)
    ) return chapterTitle
    return copyShelfChapterCaption(chapterTitle).takeIf(CopyNumberedChapter::containsMatchIn) ?: chapterTitle
}

/** Match the shown lossless caption as well as the original text, without consulting a catalog. */
internal fun copyShelfChapterFindText(manga: Manga, chapterId: String, value: String): String {
    if (chapterId.isBlank() || !manga.hasNativeCopyCaption(chapterId)) return value
    val caption = copyShelfChapterCaption(value)
    // A generic display fallback is not evidence of a chapter title.
    return if (caption != value && CopyNumberedChapter.containsMatchIn(caption)) "$value\n$caption" else value
}

/** A visible native cloud label, without promoting a generic fallback or consulting the catalog. */
internal fun copyShelfCloudCaptionAlias(manga: Manga, chapterId: String, value: String): String? {
    if (chapterId.isBlank() || !manga.hasNativeCopyCaption(chapterId)) return null
    return copyShelfChapterCaption(value).takeIf {
        it.isNotBlank() && it != "已保存章节" && '\uFFFD' !in it && !it.trimStart().startsWith(CopyNumberedMojibakePrefix)
    }
}

internal fun copyShelfChapterCaption(source: CopyMangaRepository, manga: Manga, chapterId: String, value: String): String {
    if (!manga.hasNativeCopyCaption(chapterId)) return value
    return copyShelfChapterCaption(value) {
        // Memory-only, only after failed lossless repair. A title is not chapter evidence.
        if (!source.isExactPublicChapterKey(manga.id, chapterId)) null
        else exactCopyShelfChapterTitle(source.cachedDetail(manga.id), manga.id, chapterId)
    }
}

internal fun exactCopyShelfChapterTitle(cached: MangaDetail?, mangaId: String, chapterId: String): String? =
    cached?.takeIf {
        it.manga.sourceId == "copy" && it.manga.id == mangaId &&
            (it.manga.sourceMangaId.isBlank() || it.manga.sourceMangaId == mangaId)
    }?.chapters?.singleOrNull { chapter ->
        chapter.sourceId == "copy" && chapter.id == chapterId &&
            (chapter.sourceMangaId.isBlank() || chapter.sourceMangaId == mangaId) &&
            (chapter.sourceChapterId.isBlank() || chapter.sourceChapterId == chapterId)
    }?.title
