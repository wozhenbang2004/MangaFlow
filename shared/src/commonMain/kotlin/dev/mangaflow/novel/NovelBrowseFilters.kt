package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.ChoiceMenu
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
    labels: List<String>, index: Int, modifier: Modifier = Modifier,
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
            val captions = remember(labels, counts) {
                labels.mapIndexed { i, name -> counts?.getOrNull(i)?.let { "$name · $it 本" } ?: name }
            }
            ChoiceMenu(short, index, choose, enabled, Modifier.fillMaxWidth(), captions)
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
internal fun NovelFilterControl(view: NovelBrowseView, enabled: Boolean, onOpen: () -> Unit,
                               labelled: Boolean = false, modifier: Modifier = Modifier) {
    val selected = view.filter.applied
    val label = if (selected) "修改分类筛选 · ${view.filter.summary}" else "分类筛选已载入作品"
    val available = enabled && (selected || view.loaded > 0)
    if (labelled) MotionTextButton(onOpen, enabled = available,
        modifier = modifier.heightIn(min = 44.dp).semantics { contentDescription = label },
        contentPadding = PaddingValues(horizontal = 6.dp)) {
        Icon(Icons.Outlined.FilterList, null, Modifier.size(17.dp))
        Text(if (selected) "已筛" else "分类", Modifier.padding(start = 4.dp), maxLines = 1)
    } else MotionIconButton(onOpen, modifier.size(44.dp), enabled = available, tooltip = label) {
        Icon(if (selected) Icons.Filled.FilterAlt else Icons.Outlined.FilterList, label, Modifier.size(20.dp),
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
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val showCount = maxWidth >= 246.dp * scale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MotionTextButton(onOpen, enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                .semantics { contentDescription = "修改筛选，${view.filter.summary}，$count" },
                contentPadding = PaddingValues(horizontal = 4.dp)) {
                if (showIcon) Icon(Icons.Outlined.FilterList, null, Modifier.size(16.dp))
                Text(view.filter.summary, modifier = Modifier.weight(1f).padding(start = 4.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                if (showCount) Box(Modifier.width(94.dp * scale).padding(start = 6.dp),
                    contentAlignment = Alignment.CenterEnd) {
                    Text(count, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            MotionIconButton(onClear, enabled = enabled, modifier = Modifier.size(44.dp), tooltip = "清空本机筛选") {
                Icon(Icons.Outlined.Close, "清空本机筛选", Modifier.size(18.dp))
            }
        }
    }
}

/** Keep the two fixed choices above any source-dependent facets. A short
 * window can use one line per choice without reducing the target height. */
@Composable
private fun NovelFilterChoice(
    name: String, labels: List<String>, selected: Int, enabled: Boolean, inline: Boolean,
    labelWidth: Dp, choose: (Int) -> Unit,
) {
    val nameContent: @Composable (Modifier) -> Unit = { bounds ->
        Text(name, bounds.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface)
    }
    if (inline) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            nameContent(Modifier.width(labelWidth))
            NovelDiscoveryTabs(labels, selected, Modifier.weight(1f), enabled, choose = choose)
        }
    } else {
        nameContent(Modifier.fillMaxWidth())
        NovelDiscoveryTabs(labels, selected, Modifier.fillMaxWidth(), enabled, choose = choose)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelFilterFields(draft: NovelBrowseFilter, onTitle: (String) -> Unit, onAuthor: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val gap = 8.dp
        val paired = maxWidth >= 436.dp * scale
        val left = if (paired) (maxWidth - gap) * .58f else maxWidth
        // FlowRow keeps each field in one composition when a window resizes.
        // Reserve a pixel of slack so rounding cannot unexpectedly wrap the second.
        val right = if (paired) maxWidth - gap - left - 1.dp else maxWidth
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap)) {
            CatalogueKeywordField(draft.title, { if (it.length <= 120) onTitle(it) },
                "书名、别名或卷次", enabled = true, modifier = Modifier.width(left))
            CatalogueKeywordField(draft.author, { if (it.length <= 80) onAuthor(it) },
                "作者", enabled = true, modifier = Modifier.width(right))
        }
    }
}

/** Only labels explicitly supplied on loaded editions can become categories.
 * The sheet owns this projection, so a closed filter never scans the catalogue. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelTopicChoices(rows: List<List<NovelBook>>, value: String, onSelect: (String) -> Unit) {
    var limit by rememberSaveable { mutableIntStateOf(8) }
    var shown by remember { mutableStateOf(emptyList<String>()) }
    val previous = remember(rows) { shown }
    // An arriving source may change the representative of an edition group.
    // Preserve visible labels in their existing order, but keep only names
    // actually present in the new snapshot. Sort large sets off the UI thread.
    fun collect(maximum: Int, worker: kotlin.coroutines.CoroutineContext? = null): List<String> {
        val labels = linkedMapOf<String, String>()
        for (index in 0 until minOf(maximum, rows.size)) {
            if (index % 64 == 0) worker?.ensureActive()
            for (book in rows[index]) for (label in book.topics) {
                if (label.isNotBlank()) labels.getOrPut(label.lowercase()) { label }
            }
        }
        return buildList {
            for (topic in previous) labels.remove(topic.lowercase())?.let { add(it) }
            addAll(labels.values)
        }
    }
    val initial = remember(rows) { collect(48) }
    var choices by remember(rows) { mutableStateOf(initial.takeIf { rows.size <= 48 }) }
    if (choices == null) LaunchedEffect(rows) {
        choices = withContext(Dispatchers.Default) { collect(rows.size, coroutineContext) }
    }
    val topics = choices ?: initial
    if (topics.isEmpty() && value.isEmpty()) return
    val visible = remember(topics, limit) { topics.take(limit) }
    if (choices != null && shown != visible) SideEffect { shown = visible }
    val displayed = remember(visible, value) {
        if (value.isEmpty() || visible.any { it.equals(value, true) }) visible else visible + value
    }
    val colors = MaterialTheme.colorScheme
    val missing = remember(choices, value) {
        value.isNotEmpty() && choices?.none { it.equals(value, ignoreCase = true) } == true
    }
    Text("题材", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (topic in listOf("") + displayed) key(topic) {
            val chosen = topic.equals(value, ignoreCase = true)
            MotionTextButton({ onSelect(if (chosen) "" else topic) }, Modifier.heightIn(min = 44.dp).semantics {
                selected = chosen
            },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = colors.primary.copy(alpha = if (chosen) .10f else 0f),
                    contentColor = if (chosen) colors.primary else colors.onSurfaceVariant)) {
                Text(if (missing && chosen) "$topic · 当前未载入" else topic.ifEmpty { "不限" },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        if (topics.size > limit) MotionTextButton({ limit += 12 }) { Text("更多题材") }
        if (limit > 8) MotionTextButton({ limit = 8 }) { Text("收起题材") }
    }
}

@Composable
internal fun NovelBrowseFilterSheet(
    rows: List<List<NovelBook>>, initial: NovelBrowseFilter, backdrop: HazeState, recordsReady: Boolean,
    onApply: (NovelBrowseFilter) -> Unit, onDismiss: () -> Unit,
) {
    var draft by rememberNovelBrowseFilter(initial)
    // A provider reply may add rows while a setting is under the pointer.
    // Decide the initial number of topic lines once, not on every count update.
    val topicRoom = remember { initial.topic.isNotBlank() || rows.asSequence().take(48).any { group ->
        group.any { it.topics.isNotEmpty() }
    } }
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
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val colors = MaterialTheme.colorScheme
        val window = LocalMangaWindow.current
        BoxWithConstraints(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
            .padding(horizontal = if (window.width < 380.dp * scale) 12.dp else 20.dp)
            .heightIn(max = minOf(448.dp * scale, window.panelHeight * .85f))) {
            val inline = maxWidth >= 264.dp * scale + 22.dp
            val showTotal = maxWidth >= 310.dp * scale
            val available = maxWidth
            val commands = if (inline) 100.dp else 100.dp + 58.dp * scale
            val fields = if (available >= 436.dp * scale) 54.dp else 106.dp
            val desired = commands + fields + 64.dp + 48.dp * scale + if (topicRoom) 116.dp else 0.dp
            val height = minOf(maxHeight, desired)
            Column(Modifier.fillMaxWidth().height(height)) {
                // Fixed filters and keyboard fields precede the expandable labels.
                // Late topic replies cannot move the controls the user is editing.
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                    .padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    NovelFilterChoice("阅读状态", NovelLibraryChoice.entries.map { it.label },
                        draft.library.ordinal, recordsReady, inline, 72.dp * scale) {
                        draft = draft.copy(library = NovelLibraryChoice.entries[it])
                    }
                    NovelFilterChoice("来源数量", NovelSourceCount.entries.map { it.label },
                        draft.sources.ordinal, true, inline, 72.dp * scale) {
                        draft = draft.copy(sources = NovelSourceCount.entries[it])
                    }
                    NovelFilterFields(draft, onTitle = { draft = draft.copy(title = it) },
                        onAuthor = { draft = draft.copy(author = it) })
                    if (!recordsReady) {
                        Text("本机记录暂不可用，仍可选择其他条件。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        if (draft.needsLibrary) MotionTextButton({ draft = draft.copy(library = NovelLibraryChoice.ANY) }) {
                            Text("清除阅读状态")
                        }
                    }
                    Text("仅筛选已载入的 ${rows.size} 本。各条件须在同一版本中满足，翻页后继续生效。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    NovelTopicChoices(rows, draft.topic) { draft = draft.copy(topic = it) }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionTextButton({ draft = NovelBrowseFilter() }, enabled = draft.applied ||
                        draft.author.isNotEmpty() || draft.title.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text("重置", maxLines = 1)
                    }
                    val matches = when {
                        !valid -> "记录不可用"
                        count == null -> "筛选中"
                        showTotal -> "符合 $count / ${rows.size} 本"
                        else -> "$count 本"
                    }
                    Text(matches, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant)
                    MotionButton({ onApply(choice); dismiss() }, enabled = valid,
                        modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = "应用筛选，$matches" },
                        contentPadding = PaddingValues(horizontal = if (available < 244.dp * scale) 10.dp else 18.dp,
                            vertical = 8.dp)) { Text("应用", maxLines = 1) }
                }
            }
        }
    }
}
