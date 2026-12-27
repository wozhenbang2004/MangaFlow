package dev.mangaflow.novel

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Keep the lookup in the very same snapshot as the displayed books. Temporary
 * source-pruned and local shelf rows can still be searched without an index. */
internal fun List<List<NovelBook>>.novelRowOf(key: NovelBookKey): Int = when (this) {
    is NovelCatalogueRows -> rowOf(key)
    is NovelFilteredRows -> rowOf(key)
    else -> indexOfFirst { group -> group.any { it.sourceId == key.sourceId && it.id == key.id } }
}

internal class NovelCatalogueRows(
    private val rows: List<List<NovelBook>>,
    private val byEdition: Map<NovelBookKey, Int>,
    val continuedFrom: Any?,
) : AbstractList<List<NovelBook>>() {
    val ticket = Any()
    override val size get() = rows.size
    override fun get(index: Int) = rows[index]
    fun rowOf(key: NovelBookKey): Int = byEdition[key] ?: -1
}

internal suspend fun indexedNovelRows(
    rows: List<List<NovelBook>>, previous: List<List<NovelBook>>,
): List<List<NovelBook>> {
    if (rows.isEmpty()) return emptyList()
    val context = currentCoroutineContext()
    var kept = 0
    val index = buildMap<NovelBookKey, Int>(rows.size) {
        for ((i, row) in rows.withIndex()) {
            if (i % 128 == 0) context.ensureActive()
            for (book in row) put(book.key, i)
            if (kept < previous.size && previous[kept] == row) kept++
        }
    }
    // New entries may be interleaved by source. Allow the previous filtered viewport
    // only if every edition in every old row still matches, in order. Keep no list chain.
    val continued = (previous as? NovelCatalogueRows)?.takeIf { kept == previous.size }
    if (continued != null && kept == rows.size) return continued
    return NovelCatalogueRows(rows, index, continued?.ticket)
}

/** Monotonic indices let filtered search share its source's edition lookup. */
private class NovelFilteredRows(
    private val source: List<List<NovelBook>>,
    private val indicesInSource: IntArray,
) : AbstractList<List<NovelBook>>() {
    override val size get() = indicesInSource.size
    override fun get(index: Int) = source[indicesInSource[index]]
    fun rowOf(key: NovelBookKey): Int {
        val target = source.novelRowOf(key)
        if (target < 0) return -1
        var low = 0
        var high = indicesInSource.lastIndex
        while (low <= high) {
            val mid = low + (high - low) / 2
            val row = indicesInSource[mid]
            when {
                row < target -> low = mid + 1
                row > target -> high = mid - 1
                else -> return mid
            }
        }
        return -1
    }
}

internal suspend fun filterNovelRows(
    rows: List<List<NovelBook>>, filter: NovelBrowseFilter, eligible: NovelEligibleEditions?,
): List<List<NovelBook>> {
    val context = currentCoroutineContext()
    val indices = IntArray(rows.size)
    var count = 0
    rows.forEachIndexed { index, group ->
        if (index % 128 == 0) context.ensureActive()
        if (filter.accepts(group, eligible)) indices[count++] = index
    }
    return when (count) {
        0 -> emptyList()
        rows.size -> rows
        else -> NovelFilteredRows(rows, indices.copyOf(count))
    }
}
