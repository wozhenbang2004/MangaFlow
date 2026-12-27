package dev.mangaflow.ui

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Owned by one query in one window. No local library entries, file paths or UI owners are retained. */
internal class WorkCenterState {
    val sourceFilters = mutableStateMapOf<TodayKind, String>()
    var expanded by mutableStateOf(setOf<TodayKind>())
    var showAll by mutableStateOf(false)
    var chosen by mutableStateOf<String?>(null)
    var showLinks by mutableStateOf(false)
    private val positions = mutableMapOf<Int, WorkCenterPosition>()

    var keyboardRow: String? = null
    var interaction = 0
        private set

    fun userInput() {
        keyboardRow = null
        interaction++
    }

    fun leave(scope: Int, grid: LazyGridState, opening: Boolean = false) {
        val index = grid.firstVisibleItemIndex
        val key = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.key as? String
        positions[scope] = WorkCenterPosition(key, index, grid.firstVisibleItemScrollOffset,
            keyboardRow.takeIf { opening })
        keyboardRow = null
    }

    fun position(scope: Int): WorkCenterPosition? = positions.remove(scope)
}

internal class WorkCenterPosition(val key: String?, val index: Int, val offset: Int, val focused: String?)

/** Single-use navigation bookmark, deliberately excluded from saved-state and searches on disk. */
internal class WorkCenterReturn(
    val query: String, val scope: Int, val search: OnlineQuery?, val state: WorkCenterState,
)
