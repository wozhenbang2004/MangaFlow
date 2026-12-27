package dev.mangaflow.galgame

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first

// One viewport scan per lazy layout. A re-ordered item at the same index must not inherit
// another game's permission to fetch a jacket. Pixel-only scrolling keeps the same key set.
@Composable
internal fun rememberGalViewport(grid: LazyGridState) = remember(grid) {
    derivedStateOf(structuralEqualityPolicy<Set<Any>>()) {
        val layout = grid.layoutInfo
        buildSet {
            for (item in layout.visibleItemsInfo) if (item.offset.y < layout.viewportEndOffset &&
                item.offset.y + item.size.height > layout.viewportStartOffset) add(item.key)
        }
    }
}

@Composable
internal fun rememberGalViewport(list: LazyListState) = remember(list) {
    derivedStateOf(structuralEqualityPolicy<Set<Any>>()) {
        val layout = list.layoutInfo
        buildSet {
            for (item in layout.visibleItemsInfo) if (item.offset < layout.viewportEndOffset &&
                item.offset + item.size > layout.viewportStartOffset) add(item.key)
        }
    }
}

@Composable
internal fun rememberGalViewport(pager: PagerState) = remember(pager) {
    derivedStateOf(structuralEqualityPolicy<Set<Any>>()) {
        val layout = pager.layoutInfo
        buildSet {
            for (page in layout.visiblePagesInfo) if (page.offset < layout.viewportEndOffset &&
                page.offset + layout.pageSize > layout.viewportStartOffset) add(page.key)
        }
    }
}

@Composable
internal fun State<Set<Any>>.showsGalRow(id: String): Boolean =
    remember(this, id) { derivedStateOf { id in value } }.value

// A nested poster pager can have a full local viewport while the outer header is off screen.
internal val LocalGalFeatureVisible = compositionLocalOf { true }

// Keep an edition identity, not a LazyListState with its last layout and image requests.
// A library edit can insert or reorder rows while a details screen covers the browser.
internal class GalLocalPosition(val filter: GalLibraryFilter, val privatePane: Boolean) {
    var first: GalVersionSelection? = null
    var offset = 0
    var selected: GalVersionSelection? = null
    var selectedDistance: Int? = null
    var layout: String? = null
}

@Composable
internal fun rememberGalLocalPosition(
    input: GalSearchInput, pane: String, filter: GalLibraryFilter, view: GalView,
): GalLocalPosition {
    val query = input.term.isNotBlank()
    val refined = filter.hasRefinements(view)
    val revision = input.revision
    val position = remember(input, pane, filter, revision) { input.position(pane, filter, query, refined) }
    SideEffect { input.retain(pane, query, refined, revision, position) }
    return position
}

/** Restore before first measure. Ongoing gestures remain entirely owned by the lazy layout.
 * Only ordinary panes have a process fallback, consisting of two numbers, never a private id. */
@Composable
internal fun <T : Any> rememberGalLocalViewport(
    position: GalLocalPosition, games: List<GalGame>, indices: Map<String, Int>, selectedIndex: Int,
    layout: String, create: (Int, Int) -> T, location: (T) -> Pair<Int, Int>,
): Pair<T, MutableState<String?>> {
    fun initial(fallback: List<Int>? = null): T {
        val first = position.first
        if (first != null) {
            val index = indices[first.id]?.takeIf { first.matches(games[it]) }
            val changed = position.layout != layout
            val distance = position.selectedDistance
            // Keep an explicit, visible edition after a sort or relayout. If the user
            // scrolled past it, preserve the first visible record instead.
            if (distance != null && position.selected?.matches(games[selectedIndex]) == true &&
                (changed || index == null || selectedIndex - index != distance)) return create(selectedIndex, 0)
            if (index != null) return create(index, if (changed) 0 else position.offset)
        } else if (fallback != null && fallback.size == 2 && fallback[0] in games.indices && fallback[1] >= 0) {
            return create(fallback[0], fallback[1])
        }
        return create(selectedIndex, 0)
    }
    val state = if (position.privatePane) remember(position) { initial() }
    else rememberSaveable(position, saver = listSaver<T, Int>(
        save = { location(it).toList() }, restore = { initial(it) },
    )) { initial() }
    val last = remember(position) {
        mutableStateOf(position.selected?.takeIf { it.matches(games[selectedIndex]) }?.id)
    }
    val rows by rememberUpdatedState(games)
    val currentIndex by rememberUpdatedState(selectedIndex)
    fun capture() {
        val (index, offset) = location(state)
        val first = rows.getOrNull(index) ?: return
        val selected = rows.getOrNull(currentIndex)?.takeIf { it.id == last.value }
        fun shown(id: String, at: Int) = when (state) {
            is LazyListState -> state.layoutInfo.visibleItemsInfo.any { it.index == at && it.key == id }
            is LazyGridState -> state.layoutInfo.visibleItemsInfo.any { it.index == at && it.key == id }
            else -> false
        }
        if (!shown(first.id, index)) return
        position.first = GalVersionSelection(first)
        position.offset = offset
        position.selected = selected?.let(::GalVersionSelection)
        position.selectedDistance = if (selected != null && shown(selected.id, currentIndex)) currentIndex - index else null
        position.layout = layout
    }
    // An immediate grid/list switch creates the replacement before the old layout
    // is disposed. Track item changes in memory, without observing scroll pixels in UI.
    LaunchedEffect(position, state, games) {
        snapshotFlow {
            val first = when (state) {
                is LazyListState -> state.firstVisibleItemIndex
                is LazyGridState -> state.firstVisibleItemIndex
                else -> location(state).first
            }
            Triple(first, currentIndex, last.value)
        }.collect { capture() }
    }
    DisposableEffect(position, state) {
        onDispose { capture() }
    }
    return state to last
}

/** A partial first response can clamp the saved grid index to the end of a short page.
 * Restore once by the original provider key, never by title. A gesture or a fresh selection
 * immediately wins. No grid state, painter or provider response leaves this composition. */
@Composable
internal fun GalSearchViewport(
    position: GalSearchPosition, state: LazyGridState, lastSelection: State<String?>, cards: GalCatalogCards,
    selectedOrigin: String?, waiting: Boolean, enabled: Boolean,
) {
    val latest by rememberUpdatedState(cards)
    var pending by remember { mutableStateOf(position.firstOrigin) }
    DisposableEffect(position, state) {
        onDispose {
            position.lastSelection = lastSelection.value
            if (pending == null) {
                val index = state.firstVisibleItemIndex
                val id = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.key as? String
                position.index = index
                position.offset = state.firstVisibleItemScrollOffset
                position.firstOrigin = if (id != null && index > 0)
                    latest.byId[id]?.group?.main?.takeUnless { it.source == GalSource.TOUCHGAL }?.stageId
                else null
            }
        }
    }
    val origin = pending ?: return
    // The anchor belongs to this search scope and credential generation only.
    val target = remember(cards, origin) {
        cards.byId.values.indexOfFirst { card -> card.group.origins.any { it.stageId == origin } }
    }
    LaunchedEffect(state, origin) {
        snapshotFlow { state.isScrollInProgress }.first { it }
        pending = null
    }
    LaunchedEffect(state, target, selectedOrigin, waiting, enabled) {
        if (!enabled) return@LaunchedEffect
        if (position.firstOrigin != origin || selectedOrigin != null && selectedOrigin != lastSelection.value) {
            pending = null
            return@LaunchedEffect
        }
        if (target < 0 && waiting) return@LaunchedEffect
        withFrameNanos { }
        if (pending == origin && target >= 0 && !state.isScrollInProgress &&
            (target != state.firstVisibleItemIndex || position.offset != state.firstVisibleItemScrollOffset) &&
            position.firstOrigin == origin) {
            state.scrollToItem(target, position.offset)
        }
        pending = null
    }
}
