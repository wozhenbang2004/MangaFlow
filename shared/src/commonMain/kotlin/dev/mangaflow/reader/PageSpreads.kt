package dev.mangaflow.reader

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.unit.IntSize
import dev.mangaflow.data.Page
import dev.mangaflow.data.ReaderOpeningLayout

internal fun wideReaderImage(width: Int, height: Int): Boolean =
    width > 0 && height > 0 && width.toFloat() / height >= 1.25f

/** Original header sizes supplied by foreground and preflight for this exact source manifest. */
internal class ReaderChapterMeasurements {
    val dimensions = mutableStateMapOf<Int, IntSize>()

    fun additionalSingles(pages: List<Page>): Set<Int> = buildSet {
        for ((index, size) in dimensions) {
            val page = pages.getOrNull(index) ?: continue
            if (!wideReaderImage(page.width, page.height) && wideReaderImage(size.width, size.height)) add(index)
        }
    }
}

/** Indexes are always the original zero-based image indexes, never UI spread indexes. */
data class PageSpread(val first: Int, val second: Int? = null) {
    val last: Int get() = second ?: first
    fun contains(index: Int): Boolean = index == first || index == second
}

/** The pager's spreads partition the manifest in ascending original-page order, including in RTL. */
internal fun List<PageSpread>.indexOfReaderPage(page: Int): Int = binarySearch { spread ->
    when {
        spread.last < page -> -1
        spread.first > page -> 1
        else -> 0
    }
}.coerceAtLeast(-1)

/**
 * Treat the cover, declared full-width artwork, and user-marked correction pages as single.
 * A single inserted page flips the pairing of everything that follows without reordering images.
 * The source order remains authoritative; RTL changes only which side is drawn first.
 */
fun pageSpreads(
    pages: List<Page>,
    coverAlone: Boolean,
    manuallySingle: Set<Int>,
): List<PageSpread> = spreadWindow(pages, coverAlone, 0, pages.size) { it in manuallySingle }

/** Start at a known spread boundary so a correction preview only visits the nearby originals. */
internal inline fun spreadWindow(
    pages: List<Page>, coverAlone: Boolean, firstPage: Int, limit: Int, single: (Int) -> Boolean,
): List<PageSpread> {
    val result = ArrayList<PageSpread>(minOf(limit, pages.size))
    var index = firstPage
    while (index in pages.indices && result.size < limit) {
        val pair = startsReaderPair(pages, index, coverAlone, single)
        result += PageSpread(index, if (pair) index + 1 else null)
        index += if (pair) 2 else 1
    }
    return result
}

private inline fun startsReaderPair(
    pages: List<Page>, index: Int, coverAlone: Boolean, single: (Int) -> Boolean,
): Boolean {
    val second = pages.getOrNull(index + 1) ?: return false
    if (index == 0 && coverAlone || single(index) || single(index + 1)) return false
    val first = pages[index]
    return !wideReaderImage(first.width, first.height) && !wideReaderImage(second.width, second.height)
}

/** The same partition as the foreground pager, without allocating all earlier spreads. */
internal fun openingSpread(
    pages: List<Page>, landing: Int, layout: ReaderOpeningLayout, singles: Set<Int>,
): PageSpread {
    if (layout == ReaderOpeningLayout.SINGLE) return PageSpread(landing)
    val coverAlone = layout == ReaderOpeningLayout.COVER_ALONE
    var index = 0
    while (index <= landing) {
        val pair = startsReaderPair(pages, index, coverAlone) { it in singles }
        if (index == landing || pair && index + 1 == landing)
            return PageSpread(index, if (pair) index + 1 else null)
        index += if (pair) 2 else 1
    }
    return PageSpread(landing)
}

/** The explicit page limit counts originals, even when there is only room for half a pair.
 * Resume at the saved page first, then its companion, then read ahead and fill from behind. */
internal fun PageSpread.upcomingOriginals(
    landing: Int, pageCount: Int, limit: Int,
): IntArray {
    val count = minOf(pageCount, limit)
    val indices = IntArray(count)
    var next = 0
    if (next < count) indices[next++] = landing
    if (next < count && second != null) indices[next++] = if (first == landing) second else first
    var after = last + 1
    while (next < count && after < pageCount) indices[next++] = after++
    var before = first - 1
    while (next < count) indices[next++] = before--
    return indices
}
