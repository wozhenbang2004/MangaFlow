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
    point.book.key == key && !point.chapter.ambiguous && point.chapter.locator.isNotBlank() &&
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
            detail.book.key == book.key && label(detail.book.title) == label(book.title) &&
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
private val ordinal = Regex("^第?([0-9]+(?:\\.[0-9]+)?|[一二三四五六七八九十]{1,3})(卷|巻|册|冊|章|话|話|回)")
private val chineseOrdinals = buildMap {
    val digits = "零一二三四五六七八九"
    for (value in 1..99) {
        val tens = value / 10
        val ones = value % 10
        val name = (if (tens > 1) digits[tens].toString() else "") +
            (if (tens > 0) "十" else "") + (if (ones > 0) digits[ones].toString() else "")
        put(name, value.toString())
    }
}

private data class Heading(val number: String?, val name: String)
private fun heading(title: String, volume: Boolean): Heading {
    val text = label(title)
    val match = ordinal.find(text)?.takeIf { (it.groupValues[2] in setOf("卷", "巻", "册", "冊")) == volume }
        ?: return Heading(null, text)
    val raw = match.groupValues[1]
    val number = chineseOrdinals[raw] ?: if (raw.first().isDigit()) raw.trimStart('0').ifEmpty { "0" }
        else return Heading(null, text)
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
    if (candidate.id.isBlank() || candidate.locator.isBlank() || count { it.id == candidate.id } != 1 ||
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
    if (from.book.key != origin.book.key || from.book.sourceId == candidate.sourceId ||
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
