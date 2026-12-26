package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.BrowseState
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.storage.ReadingProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress

// At most one missing, extra, swapped or substituted character in an entire name.
// A suggestion never changes the remote request or joins two unrelated records.
internal fun nearbyReadingName(left: String, right: String): Boolean {
    if (left.length !in 3..64 || kotlin.math.abs(left.length - right.length) > 1) return false
    val shorter = if (left.length <= right.length) left else right
    val longer = if (left.length <= right.length) right else left
    var first = 0
    while (first < shorter.length && shorter[first] == longer[first]) first++
    if (first == shorter.length) return true
    val offset = if (shorter.length != longer.length) 1 else 0
    var i = first + 1 - offset
    if (offset == 0 && i < shorter.length && shorter[first] == longer[i] && shorter[i] == longer[first]) i++
    while (i < shorter.length) {
        if (shorter[i] != longer[i + offset]) return false
        i++
    }
    return true
}

internal fun Manga.nearbyReadingTitle(term: String): String? =
    (sequenceOf(title) + alternativeTitles.asSequence()).firstOrNull { name ->
        nearbyReadingName(term, compactReadingName(normalizeNfkc(name).lowercase()))
    }

private enum class ResultGroup(val label: String) {
    ALL("全部"), READING("可续读"), MULTIPLE("多来源")
}

private data class LocalBook(
    val work: Manga, val matches: List<Manga>, val sources: Int, val progress: ReadingProgress?,
) {
    fun satisfies(group: ResultGroup) = when (group) {
        ResultGroup.ALL -> true
        ResultGroup.READING -> progress != null
        ResultGroup.MULTIPLE -> sources > 1
    }
}

/** A local projection of the current page set. No provider search or pagination side effects. */
@Composable
internal fun SearchWithinResults(
    search: BrowseState, repository: MangaRepository, history: Map<Pair<String, String>, ReadingProgress>,
    backdrop: HazeState?,
    onDismiss: () -> Unit, onReveal: (Manga) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val terms = remember(query) { readingTerms(query) }
    var group by rememberSaveable { mutableStateOf(ResultGroup.ALL) }
    var preferTitle by rememberSaveable { mutableStateOf(false) }
    val catalog = remember(search.items, search.sourceMatches, history) { mutableStateOf<List<LocalBook>?>(null) }
    LaunchedEffect(catalog) {
        catalog.value = withContext(Dispatchers.Default) {
            search.items.map { work ->
                ensureActive()
                // Only real search hits count here, never aligned suggestions from a tag.
                val direct = search.sourceMatches[work.id].orEmpty()
                val sources = direct.mapTo(mutableSetOf()) { it.sourceId }.also { it.add(work.sourceId) }
                LocalBook(work, direct, sources.size, searchResumeRecord(work, direct, history))
            }
        }
    }
    val all = catalog.value
    val found = if (all == null) null else rememberReadingMatches(all, terms, keepPrevious = false) { row ->
        buildString {
            appendLine(row.work.readingSearchText(row.work.tags.joinToString("\n")))
            for (version in row.matches) if (version !== row.work)
                appendLine(version.readingSearchText(version.tags.joinToString("\n")))
        }
    }
    val hits = remember(found, group) {
        if (group == ResultGroup.ALL) found else found?.filter { it.satisfies(group) }
    }
    val phrase = remember(query) { compactReadingName(normalizeNfkc(query).lowercase().trim()) }
    val suggest = hits != null && hits.isEmpty() && phrase.length in 3..64 && phrase.any(Char::isLetter)
    val similar = if (suggest && all != null) {
        val result = remember(all, group, phrase) { mutableStateOf<Map<String, String>?>(null) }
        LaunchedEffect(result) {
            result.value = withContext(Dispatchers.Default) {
                val names = linkedMapOf<String, String>()
                for (row in all) {
                    ensureActive()
                    if (!row.satisfies(group)) continue
                    val name = row.work.nearbyReadingTitle(phrase)
                        ?: row.matches.firstNotNullOfOrNull { it.nearbyReadingTitle(phrase) } ?: continue
                    names[row.work.id] = name
                    if (names.size == 8) break
                }
                names
            }
        }
        result.value
    } else emptyMap()
    val canRank = phrase.isNotEmpty() && (hits?.size ?: 0) > 1
    val ordered = if (canRank && preferTitle && hits != null) {
        val state = remember(hits, phrase) { mutableStateOf<List<LocalBook>?>(null) }
        LaunchedEffect(state) {
            state.value = withContext(Dispatchers.Default) {
                // Stable buckets preserve the provider order within each level.
                val groups = Array(4) { mutableListOf<LocalBook>() }
                for (row in hits) {
                    ensureActive()
                    fun rankFor(book: Manga): Int {
                        val title = compactReadingName(normalizeNfkc(book.title).lowercase())
                        return when {
                            title == phrase -> 0
                            book.alternativeTitles.any { compactReadingName(normalizeNfkc(it).lowercase()) == phrase } -> 1
                            phrase in title -> 2
                            else -> 3
                        }
                    }
                    var rank = rankFor(row.work)
                    for (version in row.matches) {
                        if (rank == 0) break
                        if (version !== row.work) rank = minOf(rank, rankFor(version))
                    }
                    groups[rank].add(row)
                }
                groups.flatMap { it }
            }
        }
        state.value
    } else hits
    val displayed = remember(all, ordered, similar) {
        if (similar.isNullOrEmpty()) ordered.orEmpty() else all.orEmpty().filter { it.work.id in similar }
    }
    val pending = ordered == null || (suggest && similar == null)
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop, desktopWidth = 656.dp) { dismiss ->
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("在结果中查找", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Text(when {
                    pending -> "正在查找…"
                    !similar.isNullOrEmpty() -> "未精确匹配 · 以下为近似书名"
                    else -> "匹配 ${displayed.size} 部 · 已载入 ${search.items.size} 部"
                },
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            if (canRank) MotionTextButton(onClick = { preferTitle = !preferTitle },
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (preferTitle) "恢复原序" else "书名优先", style = MaterialTheme.typography.labelMedium)
            }
            MotionIconButton(onClick = dismiss, modifier = Modifier.size(48.dp), tooltip = "关闭查找") {
                Icon(Icons.Outlined.Close, "关闭查找", Modifier.size(18.dp))
            }
        }
        ReadingQueryField(query, { query = it }, "书名、作者、来源或标签", focus,
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                .background(colors.surfaceContainerLow, RoundedCornerShape(12.dp)).padding(start = 12.dp))
        LaunchedEffect(focus) { focus.requestFocus() }
        MotionTabs(group.ordinal, ResultGroup.entries.map { it.label }, { group = ResultGroup.entries[it] },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            treatment = MotionTabTreatment.Soft, controlHeight = 48.dp)
        if (rememberDelayedBusy(pending)) Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
        val scroll = key(terms, group, preferTitle) { rememberLazyListState() }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 492.dp).weight(1f, fill = false).navigationBarsPadding(),
            state = scroll, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            if (!pending && displayed.isEmpty()) item {
                val label = if (group == ResultGroup.ALL) "当前结果里没有匹配的作品，试试减少关键词。"
                    else "没有符合「${group.label}」的作品，切回全部可保留关键词。"
                Text(label, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant)
            }
            items(displayed, key = { it.work.id }) { row ->
                val book = row.work
                val interaction = remember(book.sourceId, book.id) { MutableInteractionSource() }
                Row(Modifier.fillMaxWidth()
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                        onClickLabel = "定位到${book.title}") {
                        keyboard?.hide()
                        onReveal(book)
                        dismiss()
                    }.motionPress(interaction, pressedScale = .985f).padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    MangaCover(book, repository, Modifier.size(48.dp, 68.dp).mangaCoverCard(6.dp, shadowRadius = 3.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        similar?.get(book.id)?.takeIf { it != book.title }?.let { alias ->
                            Text("近似别名 · $alias", style = MaterialTheme.typography.labelMedium,
                                color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val caption = listOfNotNull(book.authors.firstOrNull(),
                            if (row.sources > 1) "${row.sources} 个来源" else book.sourceName.ifBlank { sourceDisplayName(book.sourceId) },
                            row.progress?.let { recentReadingLocation(it) }).joinToString(" · ")
                        Text(caption, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text("定位", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                }
            }
        }
    }
}
