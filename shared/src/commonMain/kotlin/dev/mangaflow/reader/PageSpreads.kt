package dev.mangaflow.reader

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.unit.IntSize
import dev.mangaflow.data.Page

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
        val first = pages[index]
        val second = pages.getOrNull(index + 1)
        if (second != null && !(index == 0 && coverAlone) && !single(index) && !single(index + 1) &&
            !wideReaderImage(first.width, first.height) && !wideReaderImage(second.width, second.height)) {
            result += PageSpread(index, index + 1)
            index += 2
        } else {
            result += PageSpread(index)
            index++
        }
    }
    return result
}
