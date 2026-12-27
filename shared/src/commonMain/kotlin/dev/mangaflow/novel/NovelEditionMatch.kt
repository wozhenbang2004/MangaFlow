package dev.mangaflow.novel

import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A mixed search is a flat set of public results. Do not let a missing author
 * bridge different works, or choose between two plausible ids on one site. */
internal suspend fun NovelServices.workCenterEditions(
    selected: NovelBook, results: List<NovelBook>,
): List<NovelBook> = withContext(Dispatchers.Default) {
    val single = listOf(selected)
    if (selected !in results || !canOpenOnlineBook(selected)) return@withContext single
    val title = novelComparisonText(selected.title)
    if (title.isBlank()) return@withContext single
    val available = results.filter { canOpenOnlineBook(it) }.groupBy(NovelBook::key)
    val candidates = available.values.mapNotNull { it.distinct().singleOrNull() }
        .filter { novelComparisonText(it.title) == title }
    val bylines = candidates.associate { it.key to novelComparisonText(it.author) }
    val author = bylines[selected.key] ?: return@withContext single
    val conflict = bylines.values.filter(String::isNotBlank).distinct().size > 1
    if (author.isBlank() && conflict) return@withContext single
    val compatible = candidates.filter { !conflict || bylines[it.key] == author }
        .groupBy(NovelBook::sourceId)
    if (compatible[selected.sourceId]?.singleOrNull() != selected) return@withContext single
    single + compatible.values.mapNotNull { it.singleOrNull() }.filter { it.key != selected.key }
}

/** Directory metadata can be richer than a search card. Recheck it when showing
 * other editions, without giving the same title permission to redirect progress. */
internal fun NovelBook.compatibleWith(other: NovelBook): Boolean {
    val titleKey = novelComparisonText(title)
    return titleKey.isNotBlank() && titleKey == novelComparisonText(other.title) &&
        (author.isBlank() || other.author.isBlank() || novelComparisonText(author) == novelComparisonText(other.author))
}

internal fun NovelBook.acceptsEditionPosition(point: NovelCheckpoint): Boolean =
    sameDownloadEdition(point.book) && !point.chapter.ambiguous && point.chapter.locator.isNotBlank() &&
        compatibleWith(point.book)

/** A directory suggestion, never a progress mapping. Keep the target's native locators. */
internal class NovelEditionMatch(
    val edition: NovelBook, val detail: NovelDetail, val volume: NovelVolume,
    val chapters: List<NovelChapter>, val chapter: NovelChapter,
    val loadedAt: Long = monotonicTimeMillis(),
)

internal class NovelEditionLanding(
    val book: NovelBook, val volumeId: String, val volumeTitle: String, val chapter: NovelChapter,
    val version: NovelSourceVersion, val copyUser: String?,
) {
    // With caching disabled the destination can be newer than the proposal.
    suspend fun matches(detail: NovelDetail, rows: List<NovelChapter>): Boolean = withContext(Dispatchers.Default) {
        try {
            detail.book.sameDownloadEdition(book) && (book.remoteUuid.isBlank() || detail.book.remoteUuid == book.remoteUuid) &&
                label(detail.book.title) == label(book.title) &&
                label(detail.book.author) == label(book.author) &&
                detail.volumes.matchingVolume(heading(volumeTitle, true)).id == volumeId &&
                rows.matchingChapter(heading(chapter.title, false)) == chapter
        } catch (_: NovelMatchRefusal) { false }
    }
}

internal data class NovelEditionOrigin(val book: NovelBook, val volumeId: String, val chapter: NovelChapter)

internal class NovelEditionComparison(
    val origin: NovelEditionOrigin,
    val volumeTitle: String,
    val compare: suspend (NovelBook) -> NovelEditionMatch,
    val locate: (NovelEditionMatch) -> Unit,
)

internal class NovelMatchRefusal(val reason: String) : Exception(reason)

private fun label(value: String) = novelComparisonText(value)
private val ordinal = Regex("^第?([0-9]+(?:\\.[0-9]+)?|[零〇一二三四五六七八九十百千]{1,7})(卷|巻|册|冊|章|话|話|回)")

// Accept explicit places only. 一百零一 and 一百一十 are distinct, while
// the colloquial 一百一 remains unparsed rather than guessing 101 or 110.
private fun chineseOrdinal(token: String): String? {
    if (token == "零" || token == "〇") return "0"
    var index = 0
    var previous = 0
    var number = 0
    while (index < token.length) {
        val zero = token[index] == '零' || token[index] == '〇'
        if (zero) index++
        val first = token.getOrNull(index) ?: return null
        val digit = if (index == 0 && first == '十') 1 else {
            index++
            "零一二三四五六七八九".indexOf(first).takeIf { it > 0 } ?: return null
        }
        val place = when (token.getOrNull(index)) {
            '千' -> 1000
            '百' -> 100
            '十' -> 10
            null -> 1
            else -> return null
        }
        if (place != 1) index++
        if (previous != 0 && place >= previous || zero != (previous > place * 10)) return null
        number += digit * place
        previous = place
    }
    return number.toString()
}

private data class Heading(val number: String?, val name: String)
private fun heading(title: String, volume: Boolean): Heading {
    val text = label(title)
    val match = ordinal.find(text)?.takeIf { (it.groupValues[2] in setOf("卷", "巻", "册", "冊")) == volume }
        ?: return Heading(null, text)
    val raw = match.groupValues[1]
    val number = if (raw.first().isDigit()) raw.trimStart('0').ifEmpty { "0" }
        else chineseOrdinal(raw) ?: return Heading(null, text)
    // Preserve subtitles, split chapters, side stories and decimal volume suffixes.
    return Heading(number, text.substring(match.value.length).trimStart(':', '·', '、', '-'))
}

private fun refuse(message: String): Nothing = throw NovelMatchRefusal(message)
private val genericChapters = setOf("番外", "番外篇", "特典", "序章", "终章", "後記", "后记", "插画", "插圖", "插图", "正文", "附录")
private val genericVolumes = setOf("目录", "目錄", "正文", "未命名分卷")

private fun List<NovelVolume>.matchingVolume(key: Heading): NovelVolume {
    val candidate = singleOrNull { heading(it.title, true) == key }
        ?: refuse("未找到唯一同名分卷，请自行查看目录。")
    if (candidate.id.isBlank() || count { it.id == candidate.id } != 1 ||
        key.number == null && (key.name.isBlank() || key.name in genericVolumes && size != 1))
        refuse("分卷信息不足，请自行查看目录。")
    return candidate
}

private fun List<NovelChapter>.matchingChapter(key: Heading): NovelChapter {
    if (any { it.ambiguous }) refuse("这一卷有重复且不一致的章节标识，请手动核对目录。")
    val candidate = singleOrNull { heading(it.title, false) == key }
        ?: refuse("本卷没有唯一对应的章节，请自行查看目录。")
    if (candidate.id.isBlank() || candidate.locator.isBlank() ||
        count { it.id == candidate.id || it.locator == candidate.locator } != 1 ||
        key.number == null && (key.name.isBlank() || key.name in genericChapters))
        refuse("章名过于笼统，请自行查看目录。")
    return candidate
}

internal suspend fun NovelServices.compareEdition(
    origin: NovelEditionOrigin, from: NovelDetail, currentRows: List<NovelChapter>, candidate: NovelBook,
    stillCurrent: () -> Boolean,
): NovelEditionMatch {
    val volume = from.volumes.singleOrNull { it.id == origin.volumeId } ?: refuse("原分卷已变化。")
    val volumeKey = heading(volume.title, true)
    val chapterKey = heading(origin.chapter.title, false)
    if (!from.book.sameDownloadEdition(origin.book) || from.book.sourceId == candidate.sourceId ||
        origin.chapter.ambiguous || from.book.sourceId == local.id || candidate.sourceId == local.id)
        refuse("无法跨版本比对。")
    withContext(Dispatchers.Default) {
        val row = currentRows.matchingChapter(chapterKey)
        if (from.volumes.matchingVolume(volumeKey).id != volume.id ||
            row.id != origin.chapter.id || row.locator != origin.chapter.locator || row.locked != origin.chapter.locked)
            refuse("原章节已变化，请重新定位。")
        if (!from.book.compatibleWith(candidate) || !origin.book.compatibleWith(candidate))
            refuse("作品名称或作者不一致，请核对版本。")
    }
    if (!stillCurrent()) refuse("阅读位置或来源已变化，请重试。")
    val target = detail(candidate)
    val chosen = withContext(Dispatchers.Default) {
        if (candidate.remoteUuid.isNotBlank() && target.book.remoteUuid != candidate.remoteUuid)
            refuse("目标作品标识已变化，请重新核对版本。")
        val books = listOf(from.book, origin.book, candidate, target.book)
        val name = label(from.book.title)
        if (name.isBlank() || books.any { label(it.title) != name }) refuse("作品名称不一致，请核对版本。")
        val authors = books.map { label(it.author) }.filter { it.isNotBlank() }.distinct()
        if (authors.size > 1) refuse("作者信息不一致，请核对版本。")
        val byline = books.take(2).any { it.author.isNotBlank() } && books.takeLast(2).any { it.author.isNotBlank() }
        if (!byline && (chapterKey.name.length < 2 || chapterKey.name in genericChapters ||
                chapterKey.name.all { it.isDigit() })) refuse("缺少作者与明确章名，不能只凭编号比对。")
        target.volumes.matchingVolume(volumeKey)
    }
    if (!stillCurrent()) refuse("阅读位置或来源已变化，请重试。")
    val rows = chapters(target.book, chosen)
    val row = withContext(Dispatchers.Default) { rows.matchingChapter(chapterKey) }
    if (row.locked) refuse("对应章节受来源限制，请在该版本查看权限。")
    if (!stillCurrent()) refuse("阅读位置或来源已变化，请重试。")
    return NovelEditionMatch(candidate, target, chosen, rows, row)
}
