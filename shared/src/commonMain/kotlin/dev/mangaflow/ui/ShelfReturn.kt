package dev.mangaflow.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import dev.mangaflow.data.Manga
import dev.mangaflow.storage.ReadingProgress

/** Lazy grids retain keys while mounted. After a saved screen is recreated only a row
 * number survives, and a newly read book may now be first in the recent-reading order. */
internal class ShelfReturn private constructor(
    private val shelf: String, private var work: String = "", private var after: String = "",
    private var before: String = "", private var top: Int = 0, private var keyboard: Boolean = false,
    private var restoring: Boolean = false,
) {
    private var attached: FocusRequester? = null

    fun opening(item: Manga, books: List<Manga>, index: Int, grid: LazyGridState, focused: Boolean) {
        restoring = false
        work = item.gridKey()
        after = books.getOrNull(index + 1)?.gridKey().orEmpty()
        before = books.getOrNull(index - 1)?.gridKey().orEmpty()
        top = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == work }?.offset?.y ?: 0
        keyboard = focused
    }

    fun openingHistory(item: Manga) {
        restoring = false
        work = item.gridKey()
    }

    /** The index includes one heading per date. Desktop merges notices, phone stacks them. */
    @Composable
    fun RestoreHistory(list: LazyListState, records: List<ReadingProgress>, leading: Int, ready: Boolean) {
        LaunchedEffect(list) {
            snapshotFlow { list.isScrollInProgress }.collect { moving ->
                if (moving && !restoring && work.isNotBlank()) clear()
            }
        }
        if (!restoring || !ready || records.isEmpty()) return
        LaunchedEffect(list, records, leading) {
            withFrameNanos { }
            if (!restoring) return@LaunchedEffect
            val wanted = work
            clear()
            if (list.isScrollInProgress) return@LaunchedEffect
            val layout = list.layoutInfo
            var row = leading
            for (group in readingHistoryByDay(records).values) {
                row++
                val item = group.indexOfFirst { it.historyBookKey() == wanted }
                if (item >= 0) {
                    val index = row + item
                    val shown = layout.visibleItemsInfo.firstOrNull { it.index == index }
                    if (shown == null || shown.offset < 0 ||
                        shown.offset + shown.size > layout.viewportEndOffset - layout.afterContentPadding) {
                        // Include the day heading when returning to its first work.
                        list.scrollToItem(if (item == 0) index - 1 else index)
                    }
                    break
                }
                row += group.size
            }
        }
    }

    @Composable
    fun focusTarget(item: Manga): Modifier {
        if (!restoring || !keyboard || work != item.gridKey()) return Modifier
        val focus = androidx.compose.runtime.remember(this, work) { FocusRequester() }
        DisposableEffect(focus) {
            attached = focus
            onDispose { if (attached === focus) attached = null }
        }
        return Modifier.focusRequester(focus)
    }

    @Composable
    fun Restore(grid: LazyGridState, books: List<Manga>, footer: Boolean, ready: Boolean) {
        LaunchedEffect(grid) {
            snapshotFlow { grid.isScrollInProgress }.collect { moving ->
                if (moving && !restoring && work.isNotBlank()) clear()
            }
        }
        if (!restoring || !ready || books.isEmpty()) return
        LaunchedEffect(grid, books, footer) {
            // Wait for the actual full-span header count, including a late sync notice.
            withFrameNanos { }
            if (!restoring) return@LaunchedEffect
            if (grid.isScrollInProgress) {
                clear()
                return@LaunchedEffect
            }
            val layout = grid.layoutInfo
            val first = layout.totalItemsCount - books.size - if (footer) 1 else 0
            val index = listOf(work, after, before).firstNotNullOfOrNull { key ->
                if (key.isBlank()) null else books.indexOfFirst { it.gridKey() == key }.takeIf { it >= 0 }
            }
            if (first < 0 || index == null) {
                clear()
                return@LaunchedEffect
            }
            val target = books[index].gridKey()
            val here = layout.visibleItemsInfo.firstOrNull { it.key == target }
            val bottom = layout.viewportEndOffset - layout.afterContentPadding
            if (here == null || here.offset.y < 0 || here.offset.y + here.size.height > bottom) {
                val y = top.coerceIn(0, (bottom / 2).coerceAtLeast(0))
                grid.scrollToItem(first + index, -y)
            }
            if (keyboard && target == work) {
                withFrameNanos { }
                if (restoring && !grid.isScrollInProgress && grid.layoutInfo.visibleItemsInfo.any { it.key == work })
                    attached?.requestFocus()
            }
            if (restoring) clear()
        }
    }

    private fun clear() {
        restoring = false
        work = ""
        after = ""
        before = ""
        keyboard = false
    }

    private fun Manga.gridKey() = "$sourceId:$id"

    companion object {
        private fun saver(shelf: String) = listSaver<ShelfReturn, Any>(
            save = { listOf(it.shelf, it.work, it.after, it.before, it.top, it.keyboard) },
            restore = { if (it[0] != shelf) null else ShelfReturn(shelf, it[1] as String,
                it[2] as String, it[3] as String, it[4] as Int, it[5] as Boolean,
                restoring = (it[1] as String).isNotBlank()) },
        )

        @Composable
        fun rememberFor(shelf: String, query: String): ShelfReturn {
            return rememberSaveable(shelf, query, saver = saver(shelf)) { ShelfReturn(shelf) }
        }
    }
}
