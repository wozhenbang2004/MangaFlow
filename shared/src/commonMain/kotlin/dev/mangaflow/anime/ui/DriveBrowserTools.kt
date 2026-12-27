package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.storage.compareByNatural
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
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
    private val directory = LazyListState()
    private val matches = LazyListState()
    val scroll get() = if (query.isBlank()) directory else matches
    var lastOpenedKey by mutableStateOf<String?>(null)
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
        input.editor.replace("") {}
    }

    fun search(value: String) {
        if (!searching) return
        if (value.trim() != query.trim() && value.isNotBlank()) matches.requestScrollToItem(0)
        query = value
    }

    fun clearPrivateState() {
        clearSearch()
        lastOpenedKey = null
        displayed = null
        directory.requestScrollToItem(0)
        matches.requestScrollToItem(0)
    }

    fun change(type: DriveFileType = this.type, order: DriveFileOrder = this.order) {
        if (type == this.type && order == this.order) return
        this.type = type
        this.order = order
        directory.requestScrollToItem(0)
        matches.requestScrollToItem(0)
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
    // Never attach the saved directory position to a shorter list of search matches
    // while the unfiltered rows are still being sorted.
    var result by remember(filters, rows, term.isEmpty()) { mutableStateOf<List<DriveItem<T>>?>(null) }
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
    var focusSearch by remember(filters) { mutableStateOf(false) }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val labels = remember(types) { types.map { it.label } }
    val typeWidth = animeTabWidth(labels)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val menuTypes = maxWidth < typeWidth || maxWidth < 230.dp
        val iconOrder = maxWidth < 184.dp + 172.dp * scale
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (filters.searching) {
                    val focus = LocalFocusManager.current
                    AnimeSearchField(filters.query, filters::search, "筛选文件名",
                        Modifier.weight(1f), enabled = active, onSubmit = { focus.clearFocus() },
                        input = filters.input, emptyHint = "筛选文件名", showLabel = false, directory = true)
                    LaunchedEffect(filters, active) {
                        if (active && focusSearch) filters.input.field.requestSearchFocus { filters.searching }
                        focusSearch = false
                    }
                } else DriveTrail(filters, trail, active, Modifier.weight(1f))
                if (!menuTypes) DriveOrder(filters, active, iconOrder)
                val hint = if (filters.searching) "关闭文件名筛选" else "筛选文件名"
                MotionIconButton({
                    if (filters.searching) filters.clearSearch() else {
                        focusSearch = true
                        filters.searching = true
                    }
                }, Modifier.size(44.dp), active, hint) {
                    Icon(if (filters.searching) Icons.AutoMirrored.Outlined.ArrowBack else Icons.Outlined.Search,
                        hint, Modifier.size(20.dp))
                }
                if (!filters.searching) {
                    if (loading) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                    } else MotionIconButton(refresh, Modifier.size(44.dp), active, "刷新目录") {
                        Icon(Icons.Outlined.Refresh, "刷新目录", Modifier.size(20.dp))
                    }
                }
            }
            if (menuTypes) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                var expanded by remember(filters, active) { mutableStateOf(false) }
                Box(Modifier.weight(1f)) {
                    MotionTextButton({ expanded = true }, Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        enabled = active, contentPadding = PaddingValues(horizontal = 2.dp)) {
                        Text(filters.type.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                        Icon(Icons.Outlined.ExpandMore, "文件类型", Modifier.size(18.dp))
                    }
                    AnchoredActionMenu(expanded, types.map { type ->
                        ActionMenuEntry(type.label, selected = filters.type == type) { if (active) filters.change(type = type) }
                    }, { expanded = false }, alignToStart = true)
                }
                DriveOrder(filters, active, iconOnly = false, modifier = Modifier.weight(1f))
            } else AnimeChoiceStrip(labels, types.indexOf(filters.type), {
                if (active) filters.change(type = types[it])
            }, Modifier.padding(vertical = 4.dp), active = active)
        }
    }
}

/** The current folder remains at the leading edge at every width. A path menu
 * keeps even a deeply nested ancestor reachable without precision horizontal scrolling. */
@Composable
private fun DriveTrail(
    filters: DriveFilters, trail: List<Pair<String, () -> Unit>>, active: Boolean, modifier: Modifier,
) {
    val title = trail.lastOrNull()?.first.orEmpty().ifBlank { "当前目录" }
    var expanded by remember(filters, active) { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        if (trail.size <= 1) {
            Text(title, Modifier.padding(start = 6.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        } else {
            MotionTextButton({ expanded = true }, Modifier.heightIn(min = 44.dp)
                .semantics { contentDescription = "当前目录 $title，选择上级目录" }, enabled = active,
                contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(title, Modifier.weight(1f, fill = false), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
            }
            AnchoredActionMenu(expanded, trail.dropLast(1).mapIndexed { index, (name, open) ->
                val level = when {
                    index == 0 -> "根目录"
                    index == trail.lastIndex - 1 -> "上一级"
                    else -> "第 ${index + 1} 层"
                }
                ActionMenuEntry("$level · $name", icon = Icons.Outlined.FolderOpen) {
                    if (active) open()
                }
            }.asReversed(), { expanded = false }, alignToStart = true)
        }
    }
}

@Composable
private fun DriveOrder(filters: DriveFilters, active: Boolean, iconOnly: Boolean, modifier: Modifier = Modifier) {
    var expanded by remember(filters, active) { mutableStateOf(false) }
    val description = "排序方式，当前" + filters.order.label
    val choices = remember(filters.relevance) {
        DriveFileOrder.entries.filter { it != DriveFileOrder.RELEVANCE || filters.relevance }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (iconOnly) MotionIconButton({ expanded = true }, Modifier.size(44.dp), active, description) {
            Icon(Icons.Outlined.Sort, description, Modifier.size(20.dp))
        } else MotionTextButton({ expanded = true }, Modifier.heightIn(min = 44.dp)
            .semantics { contentDescription = description }, enabled = active,
            contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text(filters.order.label, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
        AnchoredActionMenu(expanded, choices.map { order ->
            ActionMenuEntry(order.label, selected = filters.order == order) { if (active) filters.change(order = order) }
        }, { expanded = false })
    }
}
