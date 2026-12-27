package dev.mangaflow.anime.ui

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.tryAttachedFocus
import kotlinx.coroutines.flow.collect

/** Positions are scoped to one actual filter and sort. A title can move from the
 * grid into the continuation slot, or an episode across dates, during playback. */
internal class AnimeShelfReturn {
    private class Point(val key: String, val y: Int, val keyboard: Boolean = false)

    private val leading = linkedMapOf<String, Point>()
    private var chosen: Pair<String, Point>? = null
    private var attached: Pair<String, LazyGridState>? = null
    private var focusKey by mutableStateOf<String?>(null)
    private val focus = FocusRequester()

    fun leaving(scope: String, key: String, keyboard: Boolean) {
        val position = attached?.takeIf { it.first == scope }?.second ?: return
        val y = position.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset?.y ?: 0
        chosen = scope to Point(key, y.coerceAtLeast(0), keyboard)
    }

    fun focusModifier(key: String): Modifier =
        if (focusKey == key) Modifier.focusRequester(focus) else Modifier

    fun forget(scope: String) {
        leading.remove(scope)
        if (chosen?.first == scope) chosen = null
    }

    private fun rememberTop(scope: String, point: Point?) {
        leading.remove(scope)
        if (point != null) leading[scope] = point
        while (leading.size > 14) leading.remove(leading.keys.first())
    }

    @Composable
    fun Bind(
        scope: String, position: LazyGridState, ready: Boolean, active: Boolean, columns: Int, maxOffset: Int,
        indexOf: (String) -> Int,
    ) {
        val latestIndex by rememberUpdatedState(indexOf)
        val keyboard = rememberKeyboardNavigation()
        DisposableEffect(scope, position, ready, active) {
            val attachment = if (ready && active) scope to position else null
            if (attachment != null) attached = attachment
            onDispose { if (attached === attachment) attached = null }
        }
        LaunchedEffect(scope, position, ready, active, columns) {
            if (!ready || !active) return@LaunchedEffect
            val selected = chosen?.takeIf { it.first == scope }?.second
            if (selected != null) chosen = null
            val selectedIndex = selected?.let { latestIndex(it.key) } ?: -1
            val target = if (selectedIndex >= 0) selected else leading[scope]
            val index = if (selectedIndex >= 0) selectedIndex else target?.let { latestIndex(it.key) } ?: -1
            if (target != null && index >= 0 && !position.isScrollInProgress) {
                val height = position.layoutInfo.viewportSize.height
                val bound = if (height > 0) minOf(height / 2, maxOffset) else maxOffset
                val y = target.y.coerceIn(-bound, bound)
                position.scrollToItem(index, -y)
                if (target.keyboard && target === selected && keyboard()) {
                    focusKey = target.key
                    try {
                        for (attempt in 1..3) {
                            withFrameNanos { }
                            if (!keyboard() || position.isScrollInProgress) break
                            if (position.layoutInfo.visibleItemsInfo.any { it.key == target.key } && focus.tryAttachedFocus()) break
                        }
                    } finally { focusKey = null }
                }
            }
            // Keep one fallback even if an edit removes the selected object. A live
            // progress update never restarts this effect or overrides a user scroll.
            snapshotFlow {
                if (position.isScrollInProgress) return@snapshotFlow null
                val info = position.layoutInfo
                val leading = info.visibleItemsInfo.firstOrNull { item ->
                    item.offset.y < info.viewportEndOffset && item.offset.y + item.size.height > info.viewportStartOffset &&
                        (item.key as? String)?.let { it.startsWith("work:") || it.startsWith("episode:") } == true
                }
                when {
                    info.visibleItemsInfo.isEmpty() -> null
                    position.firstVisibleItemIndex == 0 && position.firstVisibleItemScrollOffset == 0 -> "" to 0
                    leading == null -> null
                    else -> leading.key.toString() to leading.offset.y
                }
            }.collect { row ->
                if (row != null) rememberTop(scope, row.first.takeIf { it.isNotEmpty() }?.let { Point(it, row.second) })
            }
        }
    }

    companion object {
        val Saver = listSaver<AnimeShelfReturn, Any>(
            save = { memory ->
                buildList {
                    memory.leading.forEach { (scope, point) ->
                        add(scope); add(point.key); add(point.y); add(false); add(false)
                    }
                    memory.chosen?.let { (scope, point) ->
                        add(scope); add(point.key); add(point.y); add(true); add(point.keyboard)
                    }
                }
            },
            restore = { values ->
                AnimeShelfReturn().also { memory ->
                    values.chunked(5).forEach { row ->
                        val scope = row[0] as String
                        val point = Point(row[1] as String, row[2] as Int, row[4] as Boolean)
                        if (row[3] == true) memory.chosen = scope to point else memory.rememberTop(scope, point)
                    }
                }
            },
        )
    }
}
