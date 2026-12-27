package dev.mangaflow.galgame

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos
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
