package dev.mangaflow.anime.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.storage.compareByNatural
import dev.mangaflow.ui.requestSearchFocus
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal enum class DriveFileType(val label: String) {
    ALL("全部"), DIRECTORY("目录"), VIDEO("视频"), SUBTITLE("字幕"), OTHER("其他"),
}

internal enum class DriveFileOrder(val label: String) {
    RELEVANCE("推荐"), NAME("名称 ↑"), REVERSED("名称 ↓"), SIZE("大小 ↓"),
}

/** Each visited folder owns its search text, type and exact return position. */
internal class DriveFilters(val relevance: Boolean = false) {
    val scroll = LazyListState()
    val input = AnimeSearchInput("", limit = 120)
    var searching by mutableStateOf(false)
    var query by mutableStateOf("")
    var type by mutableStateOf(DriveFileType.ALL)
    var order by mutableStateOf(if (relevance) DriveFileOrder.RELEVANCE else DriveFileOrder.NAME)
    val criteria get() = Triple(query.trim(), type, order)
    var displayed by mutableStateOf<Triple<String, DriveFileType, DriveFileOrder>?>(null)
    val ready by derivedStateOf { displayed == criteria }

    fun clearSearch() {
        searching = false
        query = ""
        scroll.requestScrollToItem(0)
    }
}

internal class DriveItem<T>(
    val item: T, val name: String, val type: DriveFileType, val size: Long?,
)

private val driveWhitespace = Regex("\\s+")

/** Filter only the loaded rows. Never send filter text to the cloud or load
 * additional share pages in the background. Sorting runs off the UI thread. */
@Composable
internal fun <T> rememberDriveItems(
    rows: List<T>, filters: DriveFilters, project: (T) -> DriveItem<T>,
): List<DriveItem<T>>? {
    val order = filters.order
    val type = filters.type
    val term = filters.query.trim()
    var result by remember(filters, rows) { mutableStateOf<List<DriveItem<T>>?>(null) }
    LaunchedEffect(rows, filters, order, type, term) {
        val filtered = withContext(Dispatchers.Default) {
            val words = term.split(driveWhitespace).filter(String::isNotEmpty)
            val matches = rows.mapNotNull { row ->
                currentCoroutineContext().ensureActive()
                project(row).takeIf { entry ->
                    (type == DriveFileType.ALL || entry.type == type) &&
                        words.all { entry.name.contains(it, ignoreCase = true) }
                }
            }
            val natural = compareByNatural<DriveItem<T>> { it.name }
            val folders = compareBy<DriveItem<T>> { it.type != DriveFileType.DIRECTORY }
            when (order) {
                DriveFileOrder.RELEVANCE -> matches
                DriveFileOrder.NAME -> matches.sortedWith(folders.then(natural))
                DriveFileOrder.REVERSED -> matches.sortedWith(folders.then(natural.reversed()))
                DriveFileOrder.SIZE -> matches.sortedWith(folders.thenByDescending { it.size ?: -1L }.then(natural))
            }
        }
        val requested = Triple(term, type, order)
        if (filters.criteria == requested) {
            filters.displayed = requested
            result = filtered
        }
    }
    return result
}

@Composable
internal fun DriveBrowserTools(
    filters: DriveFilters, trail: List<Pair<String, () -> Unit>>, types: List<DriveFileType>,
    active: Boolean, loading: Boolean, refresh: () -> Unit,
) {
    val scroll = rememberScrollState()
    var focusSearch by remember(filters) { mutableStateOf(false) }
    LaunchedEffect(trail.size, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            trail.forEachIndexed { index, (title, open) ->
                if (index != 0) Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (index == trail.lastIndex) Text(title,
                    Modifier.widthIn(max = 172.dp).padding(horizontal = 8.dp), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                else MotionTextButton(open, enabled = active) {
                    Text(title, Modifier.widthIn(max = 120.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        MotionTextButton({
            filters.order = when (filters.order) {
                DriveFileOrder.RELEVANCE -> DriveFileOrder.NAME
                DriveFileOrder.NAME -> DriveFileOrder.REVERSED
                DriveFileOrder.REVERSED -> DriveFileOrder.SIZE
                DriveFileOrder.SIZE -> if (filters.relevance) DriveFileOrder.RELEVANCE else DriveFileOrder.NAME
            }
            filters.scroll.requestScrollToItem(0)
        }, Modifier.semantics { contentDescription = "切换排序，当前" + filters.order.label }, enabled = active) {
            Text(filters.order.label)
        }
        val hint = if (filters.searching) "清除并关闭筛选" else "筛选文件名"
        MotionIconButton({
            if (filters.searching) filters.clearSearch() else {
                focusSearch = true
                filters.searching = true
            }
        }, Modifier.size(44.dp), active, hint) {
            Icon(if (filters.searching) Icons.Outlined.Close else Icons.Outlined.Search, hint, Modifier.size(20.dp))
        }
        if (loading) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
        } else MotionIconButton(refresh, Modifier.size(44.dp), active, "刷新目录") {
            Icon(Icons.Outlined.Refresh, "刷新目录", Modifier.size(20.dp))
        }
    }
    if (filters.searching) {
        val focus = LocalFocusManager.current
        AnimeSearchField(filters.query, {
            filters.query = it
            filters.scroll.requestScrollToItem(0)
        }, "筛选已加载的文件名", enabled = active, emptyHint = "筛选已加载的文件名",
            onSubmit = { focus.clearFocus() }, input = filters.input, showLabel = false)
        LaunchedEffect(filters, active) {
            if (active && focusSearch) filters.input.field.requestSearchFocus { filters.searching }
            focusSearch = false
        }
    }
    AnimeChoiceStrip(types.map { it.label }, types.indexOf(filters.type), {
        filters.type = types[it]
        filters.scroll.requestScrollToItem(0)
    }, Modifier.padding(vertical = 4.dp), active = active)
}
