package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal enum class NovelLibraryChoice(val label: String) {
    ANY("不限"), RESUME("可续读"), SAVED("在书架")
}

internal enum class NovelSourceCount(val label: String) {
    ANY("不限"), SINGLE("单来源"), MULTIPLE("多来源")
}

/** Filter whole rows only. A match never changes the representative or transfers its cursor. */
internal data class NovelBrowseFilter(
    val library: NovelLibraryChoice = NovelLibraryChoice.ANY,
    val sources: NovelSourceCount = NovelSourceCount.ANY,
    val author: String = "",
) {
    val needsLibrary get() = library != NovelLibraryChoice.ANY
    val applied get() = needsLibrary || sources != NovelSourceCount.ANY || author.isNotBlank()
    val summary get() = listOfNotNull(library.label.takeIf { needsLibrary },
        sources.label.takeIf { sources != NovelSourceCount.ANY }, author.takeIf { it.isNotBlank() }?.let { "作者 · $it" })
        .joinToString("  ·  ")

    fun accepts(group: List<NovelBook>, reading: NovelBrowseReading?): Boolean {
        // NovelCatalogue permits at most one edition per source in a row.
        if (sources == NovelSourceCount.SINGLE && group.size != 1 ||
            sources == NovelSourceCount.MULTIPLE && group.size < 2) return false
        return group.any { book ->
            (author.isEmpty() || book.author.contains(author, ignoreCase = true)) && when (library) {
                NovelLibraryChoice.ANY -> true
                NovelLibraryChoice.RESUME -> reading?.positions?.containsKey(book.key) == true
                NovelLibraryChoice.SAVED -> reading?.saved?.contains(book.key) == true
            }
        }
    }
}

private val NovelBrowseFilterSaver = listSaver<NovelBrowseFilter, String>(
    save = { listOf(it.library.name, it.sources.name, it.author) },
    restore = { NovelBrowseFilter(NovelLibraryChoice.valueOf(it[0]), NovelSourceCount.valueOf(it[1]), it[2]) }
)

@Composable
internal fun rememberNovelBrowseFilter(initial: NovelBrowseFilter = NovelBrowseFilter()) =
    rememberSaveable(stateSaver = NovelBrowseFilterSaver) { mutableStateOf(initial) }

internal class NovelBrowseView(
    val state: NovelBrowseState, val loaded: Int, val filter: NovelBrowseFilter,
    val checking: Boolean = false, val recordsUnavailable: Boolean = false,
)

@Composable
internal fun rememberNovelBrowseView(
    state: NovelBrowseState, filter: NovelBrowseFilter, libraryReady: Boolean, readUnavailable: Boolean,
): NovelBrowseView {
    val rows = state.groups
    if (!filter.applied || rows.isEmpty()) return remember(state, filter) { NovelBrowseView(state, rows.size, filter) }
    val reading = LocalNovelBrowseReading.current.takeIf { filter.needsLibrary }
    val unavailable = filter.needsLibrary && (readUnavailable || reading == null)
    val waiting = filter.needsLibrary && !libraryReady
    // Never retain clickable rows from a former query, login or route while filtering a long visit.
    var matches by remember(rows, filter, reading, unavailable, waiting) {
        mutableStateOf<List<List<NovelBook>>?>(when {
            unavailable -> emptyList()
            waiting || rows.size > 300 -> null
            else -> rows.filter { filter.accepts(it, reading) }
        })
    }
    if (matches == null && !waiting) LaunchedEffect(rows, filter, reading) {
        matches = withContext(Dispatchers.Default) { rows.filter { filter.accepts(it, reading) } }
    }
    // Filtering does not request extra pages, even if it shrinks a scrolling viewport to one row.
    return remember(state, matches, filter, unavailable) {
        NovelBrowseView(state.copy(groups = matches.orEmpty(), canLoadOnScroll = false), rows.size,
            filter, checking = matches == null, recordsUnavailable = unavailable)
    }
}

@Composable
internal fun NovelFilterControl(view: NovelBrowseView, enabled: Boolean, onOpen: () -> Unit) {
    val selected = view.filter.applied
    val label = if (selected) "修改筛选 · ${view.filter.summary}" else "筛选已载入作品"
    MotionIconButton(onOpen, Modifier.size(44.dp), enabled = enabled && (selected || view.loaded > 0), tooltip = label) {
        Icon(Icons.Outlined.FilterList, label, Modifier.size(20.dp),
            tint = if (selected) MaterialTheme.colorScheme.primary else LocalContentColor.current)
    }
}

@Composable
internal fun NovelFilterSummary(
    view: NovelBrowseView, enabled: Boolean, onOpen: () -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier,
) {
    if (!view.checking && view.loaded > 0 && view.state.groups.isEmpty()) return
    val count = when {
        view.checking -> "筛选中"
        else -> "${view.state.groups.size} / ${view.loaded} 本"
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MotionTextButton(onOpen, enabled = enabled, modifier = Modifier.weight(1f, fill = false),
            contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text("$count  ·  ${view.filter.summary}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge)
        }
        MotionTextButton(onClear, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text("清空筛选", maxLines = 1, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun NovelBrowseFilterSheet(
    rows: List<List<NovelBook>>, initial: NovelBrowseFilter, backdrop: HazeState, recordsReady: Boolean,
    onApply: (NovelBrowseFilter) -> Unit, onDismiss: () -> Unit,
) {
    var draft by rememberNovelBrowseFilter(initial)
    val choice = draft.copy(author = draft.author.trim())
    val reading = LocalNovelBrowseReading.current
    val valid = !choice.needsLibrary || recordsReady && reading != null
    var count by remember(rows, choice, reading, valid) { mutableStateOf<Int?>(null) }
    LaunchedEffect(rows, choice, reading, valid) {
        if (!valid) return@LaunchedEffect
        if (choice.author.isNotEmpty()) delay(120)
        count = withContext(Dispatchers.Default) { rows.count { choice.accepts(it, reading) } }
    }
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop) { dismiss ->
        NovelSheetHeading("筛选已载入作品", dismiss)
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight * .8f)
            .imePadding().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val colors = MaterialTheme.colorScheme
            Text("已载入 ${rows.size} 本。仅在本机筛选，加载下一页后会继续应用。", style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            Text("阅读状态", style = MaterialTheme.typography.titleSmall)
            if (recordsReady) CollectionTabs(NovelLibraryChoice.entries.map { it.label }, draft.library.ordinal,
                { draft = draft.copy(library = NovelLibraryChoice.entries[it]) })
            else {
                Text("本机记录暂不可用，可按来源数量和作者筛选。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (draft.needsLibrary) MotionTextButton({ draft = draft.copy(library = NovelLibraryChoice.ANY) }) {
                    Text("清除阅读状态")
                }
            }
            Text("来源数量", style = MaterialTheme.typography.titleSmall)
            CollectionTabs(NovelSourceCount.entries.map { it.label }, draft.sources.ordinal,
                { draft = draft.copy(sources = NovelSourceCount.entries[it]) })
            CatalogueKeywordField(draft.author, { if (it.length <= 80) draft = draft.copy(author = it) },
                "作者名或其中几个字", enabled = true)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                MotionTextButton({ draft = NovelBrowseFilter() }, enabled = draft.applied) { Text("重置") }
                MotionButton({ onApply(choice); dismiss() }, enabled = valid) {
                    Text(count?.let { "应用筛选（$it）" } ?: "应用筛选")
                }
            }
        }
    }
}
