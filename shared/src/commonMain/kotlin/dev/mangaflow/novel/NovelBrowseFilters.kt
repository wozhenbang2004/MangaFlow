package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal enum class NovelLibraryChoice(val label: String) {
    ANY("不限"), RESUME("可续读"), SAVED("在书架")
}

internal enum class NovelSourceCount(val label: String) {
    ANY("不限"), SINGLE("单来源"), MULTIPLE("多来源")
}

/** One lookup over the existing indices. A reused public ID with a conflicting
 * provider UUID is neither the saved edition nor a safe resume target. */
internal data class NovelEligibleEditions(
    val saved: Map<NovelBookKey, NovelBook> = emptyMap(),
    val positions: Map<NovelBookKey, NovelCheckpoint> = emptyMap(),
) {
    operator fun contains(book: NovelBook): Boolean {
        val point = positions[book.key]
        return if (point != null) book.acceptsEditionPosition(point)
            else saved[book.key]?.sameReadingEdition(book) == true
    }
}

/** Filter whole rows only. A match never changes the representative or transfers its cursor. */
internal data class NovelBrowseFilter(
    val library: NovelLibraryChoice = NovelLibraryChoice.ANY,
    val sources: NovelSourceCount = NovelSourceCount.ANY,
    val author: String = "",
    val topic: String = "",
    val title: String = "",
) {
    val nameKey by lazy { novelComparisonText(title) }
    private val authorKey by lazy { novelComparisonText(author) }
    val needsLibrary get() = library != NovelLibraryChoice.ANY
    val applied get() = needsLibrary || sources != NovelSourceCount.ANY || author.isNotBlank() ||
        title.isNotBlank() || topic.isNotBlank()
    val summary get() = listOfNotNull(title.takeIf { it.isNotBlank() }?.let { "书名 · $it" },
        topic.takeIf { it.isNotBlank() }, library.label.takeIf { needsLibrary },
        sources.label.takeIf { sources != NovelSourceCount.ANY }, author.takeIf { it.isNotBlank() }?.let { "作者 · $it" })
        .joinToString("  ·  ")

    fun eligible(reading: NovelBrowseReading?): NovelEligibleEditions? = when (library) {
        NovelLibraryChoice.ANY -> null
        NovelLibraryChoice.RESUME -> NovelEligibleEditions(positions = reading?.positions.orEmpty())
        NovelLibraryChoice.SAVED -> NovelEligibleEditions(saved = reading?.saved.orEmpty())
    }

    fun accepts(group: List<NovelBook>, eligible: NovelEligibleEditions?): Boolean {
        // NovelCatalogue permits at most one edition per source in a row.
        if (sources == NovelSourceCount.SINGLE && group.size != 1 ||
            sources == NovelSourceCount.MULTIPLE && group.size < 2) return false
        if (title.isEmpty() && author.isEmpty() && topic.isEmpty() && eligible == null) return true
        // The same native edition must satisfy all selected conditions.
        return group.any { matches(it, eligible) }
    }

    fun matches(book: NovelBook, eligible: NovelEligibleEditions?): Boolean =
        (eligible == null || book in eligible) &&
            (topic.isEmpty() || book.topics.any { it.equals(topic, ignoreCase = true) }) &&
            (author.isEmpty() || authorKey in book.workIdentity.author) &&
            (title.isEmpty() || nameKey in book.workIdentity.title || book.workIdentity.aliases.any { nameKey in it })
}

private val NovelBrowseFilterSaver = listSaver<NovelBrowseFilter, String>(
    save = { listOf(it.library.name, it.sources.name, it.author, it.topic, it.title) },
    restore = { NovelBrowseFilter(NovelLibraryChoice.valueOf(it[0]), NovelSourceCount.valueOf(it[1]),
        it[2], it.getOrNull(3).orEmpty(), it.getOrNull(4).orEmpty()) }
)

@Composable
internal fun rememberNovelBrowseFilter(initial: NovelBrowseFilter = NovelBrowseFilter()) =
    rememberSaveable(stateSaver = NovelBrowseFilterSaver) { mutableStateOf(initial) }

internal class NovelBrowseView(
    val state: NovelBrowseState, val loaded: Int, val filter: NovelBrowseFilter,
    val checking: Boolean = false, val recordsUnavailable: Boolean = false, val updating: Boolean = false,
)

private class NovelFilterWindow(val ticket: Any, val visible: List<List<NovelBook>>)

/** Whole labels at the actual font size. At very large scales offer the same
 * complete choices in a keyboard-accessible menu instead of clipping a tab. */
@Composable
internal fun NovelDiscoveryTabs(
    labels: List<String>, index: Int, backdrop: HazeState, modifier: Modifier = Modifier,
    enabled: Boolean = true, short: List<String> = labels, counts: List<Int?>? = null, choose: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val pixels = rememberTabLabelPixels(if (labels == short) labels else labels + short,
        14.sp, FontWeight.SemiBold, FontWeight.Medium)
    val widths = remember(pixels, density) {
        with(density) { pixels.map { maxOf(44.dp, it.toDp() + 12.dp) } }
    }
    val regular = widths.take(labels.size).fold(0.dp) { sum, cell -> sum + cell }
    val minimum = widths.takeLast(labels.size).fold(0.dp) { sum, cell -> sum + cell }
    BoxWithConstraints(modifier) {
        if (maxWidth >= minimum) {
            CollectionTabs(if (maxWidth >= regular) labels else short, index, choose, enabled = enabled,
                counts = counts, unit = "本", descriptions = labels)
        } else {
            var expanded by remember(enabled) { mutableStateOf(false) }
            Box {
                MotionTextButton({ expanded = true }, enabled = enabled, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(short[index], Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                }
                AnchoredActionMenu(expanded && enabled, labels.mapIndexed { i, name ->
                    val label = counts?.getOrNull(i)?.let { "$name · $it 本" } ?: name
                    ActionMenuEntry(label, selected = i == index) { if (enabled && index != i) choose(i) }
                }, onDismiss = { expanded = false }, backdrop = backdrop, alignToStart = true, maximumWidth = 224.dp)
            }
        }
    }
}

@Composable
internal fun rememberNovelBrowseView(
    state: NovelBrowseState, filter: NovelBrowseFilter, libraryReady: Boolean, readUnavailable: Boolean,
): NovelBrowseView {
    val rows = state.groups
    if (!filter.applied || rows.isEmpty()) return remember(state, filter) { NovelBrowseView(state, rows.size, filter) }
    val reading = if (filter.needsLibrary) LocalNovelBrowseReading.current else null
    val eligible = filter.eligible(reading)
    val unavailable = filter.needsLibrary && (readUnavailable || reading == null)
    val waiting = filter.needsLibrary && !libraryReady
    // Keep the grid mounted during pagination only for an unchanged filter and
    // membership, with a proven continuation of the exact catalogue snapshot.
    var window by remember(filter, eligible, unavailable, waiting) { mutableStateOf<NovelFilterWindow?>(null) }
    val indexed = rows as? NovelCatalogueRows
    val snapshot = indexed?.ticket ?: rows
    var matches by remember(snapshot, filter, eligible, unavailable, waiting) {
        mutableStateOf<List<List<NovelBook>>?>(when {
            unavailable -> emptyList()
            waiting || rows.size > 300 -> null
            else -> rows.filter { filter.accepts(it, eligible) }
        })
    }
    val accepted = matches
    val visible = accepted ?: window?.takeIf { it.ticket === indexed?.continuedFrom }?.visible
    if (accepted == null && !waiting) LaunchedEffect(snapshot, filter, eligible) {
        matches = withContext(Dispatchers.Default) { filterNovelRows(rows, filter, eligible) }
    }
    if (accepted != null && accepted.isNotEmpty() && indexed != null) {
        val current = remember(indexed.ticket, accepted) { NovelFilterWindow(indexed.ticket, accepted) }
        SideEffect { window = current }
    } else if (visible.isNullOrEmpty()) SideEffect { window = null }
    // Filtering does not request extra pages, even if it shrinks a scrolling viewport to one row.
    return remember(state, visible, accepted == null, filter, unavailable) {
        NovelBrowseView(state.copy(groups = visible.orEmpty(), canLoadOnScroll = false,
            grouping = state.grouping || accepted == null, hasMore = accepted != null && state.hasMore), rows.size,
            filter, checking = visible == null, recordsUnavailable = unavailable, updating = accepted == null)
    }
}

@Composable
internal fun NovelFilterControl(view: NovelBrowseView, enabled: Boolean, onOpen: () -> Unit, labelled: Boolean = false) {
    val selected = view.filter.applied
    val label = if (selected) "修改分类筛选 · ${view.filter.summary}" else "分类筛选已载入作品"
    val available = enabled && (selected || view.loaded > 0)
    if (labelled) MotionTextButton(onOpen, enabled = available,
        modifier = Modifier.semantics { contentDescription = label }, contentPadding = PaddingValues(horizontal = 6.dp)) {
        Icon(Icons.Outlined.FilterList, null, Modifier.size(17.dp))
        Text("分类", Modifier.padding(start = 4.dp), maxLines = 1)
    } else MotionIconButton(onOpen, Modifier.size(44.dp), enabled = available, tooltip = label) {
        Icon(Icons.Outlined.FilterList, label, Modifier.size(20.dp),
            tint = if (selected) MaterialTheme.colorScheme.primary else LocalContentColor.current)
    }
}

@Composable
internal fun NovelFilterSummary(
    view: NovelBrowseView, enabled: Boolean, onOpen: () -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier,
    showIcon: Boolean = false,
) {
    val count = when {
        view.checking -> "筛选中"
        view.updating -> "更新中"
        else -> "${view.state.groups.size} / ${view.loaded} 本"
    }
    BoxWithConstraints(modifier) {
        val showCount = maxWidth >= 220.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            MotionTextButton(onOpen, enabled = enabled, modifier = Modifier.weight(1f, fill = false)
                .semantics { contentDescription = "修改筛选，${view.filter.summary}，$count" },
                contentPadding = PaddingValues(horizontal = 4.dp)) {
                if (showIcon) Icon(Icons.Outlined.FilterList, null, Modifier.size(16.dp))
                Text(view.filter.summary, modifier = Modifier.weight(1f, fill = false).padding(start = 4.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                if (showCount) Text(count, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            MotionIconButton(onClear, enabled = enabled, modifier = Modifier.size(44.dp), tooltip = "清空本机筛选") {
                Icon(Icons.Outlined.Close, "清空本机筛选", Modifier.size(18.dp))
            }
        }
    }
}

/** Only labels explicitly supplied on loaded editions can become categories.
 * The sheet owns this projection, so a closed filter never scans the catalogue. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelTopicChoices(rows: List<List<NovelBook>>, value: String, onSelect: (String) -> Unit) {
    val initial = remember(rows) {
        rows.asSequence().take(48).flatten().flatMap { it.topics.asSequence() }
            .filter(String::isNotBlank).distinctBy { it.lowercase() }.toList()
    }
    var choices by remember(rows) { mutableStateOf(initial.takeIf { rows.size <= 48 }) }
    if (choices == null) LaunchedEffect(rows) {
        choices = withContext(Dispatchers.Default) {
            val labels = linkedMapOf<String, String>()
            rows.forEachIndexed { index, group ->
                if (index % 64 == 0) ensureActive()
                for (book in group) for (label in book.topics) {
                    if (label.isNotBlank()) labels.getOrPut(label.lowercase()) { label }
                }
            }
            labels.values.toList()
        }
    }
    val topics = choices ?: initial
    if (topics.isEmpty() && value.isEmpty()) return
    var limit by rememberSaveable { mutableIntStateOf(8) }
    val displayed = remember(topics, value, limit) {
        val shown = topics.take(limit)
        if (value.isEmpty() || shown.any { it.equals(value, true) }) shown else listOf(value) + shown
    }
    val colors = MaterialTheme.colorScheme
    val missing = remember(choices, value) {
        value.isNotEmpty() && choices?.none { it.equals(value, ignoreCase = true) } == true
    }
    Text("题材", style = MaterialTheme.typography.titleSmall)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (topic in listOf("") + displayed) key(topic) {
            val chosen = topic.equals(value, ignoreCase = true)
            MotionTextButton({ onSelect(if (chosen) "" else topic) }, Modifier.semantics { selected = chosen },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = colors.primary.copy(alpha = if (chosen) .10f else 0f),
                    contentColor = if (chosen) colors.primary else colors.onSurfaceVariant)) {
                Text(if (missing && chosen) "$topic · 当前未载入" else topic.ifEmpty { "不限" },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        if (topics.size > limit) MotionTextButton({ limit += 12 }) { Text("更多题材") }
    }
}

@Composable
internal fun NovelBrowseFilterSheet(
    rows: List<List<NovelBook>>, initial: NovelBrowseFilter, backdrop: HazeState, recordsReady: Boolean,
    onApply: (NovelBrowseFilter) -> Unit, onDismiss: () -> Unit,
) {
    var draft by rememberNovelBrowseFilter(initial)
    val choice = remember(draft) { draft.copy(author = draft.author.trim(), title = draft.title.trim()) }
    val reading = if (choice.needsLibrary) LocalNovelBrowseReading.current else null
    val eligible = choice.eligible(reading)
    val valid = !choice.needsLibrary || recordsReady && reading != null
    var count by remember(rows, choice, eligible, valid) { mutableStateOf(rows.size.takeUnless { choice.applied }) }
    LaunchedEffect(rows, choice, eligible, valid) {
        if (!valid || !choice.applied) return@LaunchedEffect
        if (choice.author.isNotEmpty() || choice.title.isNotEmpty()) delay(120)
        count = withContext(Dispatchers.Default) {
            var index = 0
            rows.count { group ->
                if (index++ % 128 == 0) ensureActive()
                choice.accepts(group, eligible)
            }
        }
    }
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop) { dismiss ->
        NovelSheetHeading("分类筛选", dismiss)
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight * .8f)
            .imePadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
            val colors = MaterialTheme.colorScheme
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("仅筛选已载入的 ${rows.size} 本，同一版本需同时符合条件。下一页沿用筛选。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                CatalogueKeywordField(draft.title, { if (it.length <= 120) draft = draft.copy(title = it) },
                    "书名、别名或标题中的卷次", enabled = true)
                CatalogueKeywordField(draft.author, { if (it.length <= 80) draft = draft.copy(author = it) },
                    "作者名或其中几个字", enabled = true)
                NovelTopicChoices(rows, draft.topic) { draft = draft.copy(topic = it) }
                Text("阅读状态", style = MaterialTheme.typography.titleSmall)
                if (recordsReady) NovelDiscoveryTabs(NovelLibraryChoice.entries.map { it.label }, draft.library.ordinal,
                    backdrop, Modifier.fillMaxWidth()) { draft = draft.copy(library = NovelLibraryChoice.entries[it]) }
                else {
                    Text("本机记录暂不可用，仍可选择其他条件。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (draft.needsLibrary) MotionTextButton({ draft = draft.copy(library = NovelLibraryChoice.ANY) }) {
                        Text("清除阅读状态")
                    }
                }
                Text("来源数量", style = MaterialTheme.typography.titleSmall)
                NovelDiscoveryTabs(NovelSourceCount.entries.map { it.label }, draft.sources.ordinal,
                    backdrop, Modifier.fillMaxWidth()) { draft = draft.copy(sources = NovelSourceCount.entries[it]) }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MotionTextButton({ draft = NovelBrowseFilter() }, enabled = draft.applied,
                    contentPadding = PaddingValues(horizontal = 6.dp)) { Text("重置") }
                Text(count?.let { "$it 本" }.orEmpty(), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                MotionButton({ onApply(choice); dismiss() }, enabled = valid,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
                    Text("应用", maxLines = 1)
                }
            }
        }
    }
}
