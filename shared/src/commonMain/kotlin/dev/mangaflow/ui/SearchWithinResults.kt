package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ExpandLess
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.LocalMotionEnabled
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.ui.draw.clip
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
import kotlinx.coroutines.currentCoroutineContext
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

private fun String.editionSymbols() = filter { it.isDigit() || it in "≡∞×+" }

// Two edits only for long names. Outside the five-cell diagonal band every path
// already costs more than two edits. Reuse three rows for adjacent transpositions.
private fun withinTwoEdits(term: String, title: String): Boolean {
    if (term.length !in 8..64 || title.length < 8 || kotlin.math.abs(term.length - title.length) > 2) return false
    var earlier = IntArray(title.length + 1)
    var last = IntArray(title.length + 1) { it }
    var cost = IntArray(title.length + 1)
    for (i in 1..term.length) {
        val start = maxOf(1, i - 2)
        val stop = minOf(title.length, i + 2)
        cost[start - 1] = if (start == 1) i else 3
        if (stop < title.length) cost[stop + 1] = 3
        for (j in start..stop) {
            val replace = last[j - 1] + if (term[i - 1] == title[j - 1]) 0 else 1
            cost[j] = minOf(last[j] + 1, cost[j - 1] + 1, replace)
            if (i > 1 && j > 1 && term[i - 1] == title[j - 2] && term[i - 2] == title[j - 1])
                cost[j] = minOf(cost[j], earlier[j - 2] + 1)
        }
        val spare = earlier
        earlier = last
        last = cost
        cost = spare
    }
    return last[title.length] <= 2
}

internal fun Manga.nearbyReadingTitle(term: String, relaxed: Boolean = false): String? =
    (sequenceOf(title) + alternativeTitles.asSequence()).firstOrNull { name ->
        val other = compactReadingName(normalizeNfkc(name).lowercase())
        val near = if (relaxed) withinTwoEdits(term, other) else nearbyReadingName(term, other)
        near && term.editionSymbols() == other.editionSymbols()
    }

/** Suggestions are scoped to the active history snapshot. Only the caller decides whether
 * local suggestions are appropriate for the current profile and completed remote request. */
internal suspend fun rankedReadingHistory(
    term: String, records: Collection<ReadingProgress>,
): Pair<Boolean, List<ReadingProgress>> {
    val exact = mutableListOf<ReadingProgress>()
    val prefixes = mutableListOf<ReadingProgress>()
    val candidates = mutableListOf<ReadingProgress>()
    val names = mutableListOf<String>()
    val phonetic = isReadingPinyin(term)
    for (record in records) {
        currentCoroutineContext().ensureActive()
        val book = record.manga
        val titles = (listOf(book.title) + book.alternativeTitles).map {
            compactReadingName(normalizeNfkc(it).lowercase().trim())
        }
        when {
            term in titles -> exact.add(record)
            exact.isNotEmpty() -> continue
            titles.any { it.startsWith(term) } -> prefixes.add(record)
            else -> {
                candidates.add(record)
                if (phonetic) names.add(titles.joinToString("\n"))
            }
        }
    }
    fun List<ReadingProgress>.recent() = sortedByDescending { it.updatedAt }.take(5)
    if (exact.isNotEmpty()) return true to exact.recent()
    val ranked = prefixes.recent().toMutableList()
    if (ranked.size == 5) return false to ranked
    val readings = if (phonetic) readingPinyinIndex(names) else null
    val prefix = "\n$term"
    val sounding = mutableListOf<ReadingProgress>()
    val nearby = mutableListOf<ReadingProgress>()
    for ((i, record) in candidates.withIndex()) {
        currentCoroutineContext().ensureActive()
        if (readings != null && prefix in readings[i]) sounding.add(record)
        else if (record.manga.nearbyReadingTitle(term) != null) nearby.add(record)
    }
    ranked.addAll(sounding.recent())
    if (ranked.size < 5) ranked.addAll(nearby.recent())
    if (ranked.isEmpty() && term.length >= 8) {
        for (record in candidates) {
            currentCoroutineContext().ensureActive()
            if (record.manga.nearbyReadingTitle(term, relaxed = true) != null) nearby.add(record)
        }
        return false to nearby.recent()
    }
    return false to ranked.take(5)
}

private enum class ResultField(val label: String, val hint: String) {
    ALL("综合", "书名、作者、标签或来源"),
    TITLE("书名", "书名、别名或拼音"),
    AUTHOR("作者", "作者姓名或别名"),
    TAG("标签", "作品标签"),
    SOURCE("来源", "来源名称");

    val includesTitle get() = this == ALL || this == TITLE

    fun index(book: Manga): String = when (this) {
        ALL -> book.readingSearchText(book.tags.joinToString("\n"))
        TITLE -> (listOf(book.title) + book.alternativeTitles).joinToString("\n")
        AUTHOR -> (book.authors + book.authorAliases).joinToString("\n")
        TAG -> book.tags.joinToString("\n")
        SOURCE -> book.sourceName.ifBlank { sourceDisplayName(book.sourceId) }
    }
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

/** Explain actual displayed text. A folded hit is never evidence of an association. */
private fun LocalBook.matchCaption(field: ResultField, terms: List<String>): String? {
    if (terms.isEmpty()) return null
    fun containsTerm(value: String) = terms.any { value.contains(it, ignoreCase = true) }
    if (field.includesTitle && terms.all { work.title.contains(it, ignoreCase = true) }) return null
    for (entry in sequenceOf(work) + matches.asSequence().filter { it !== work }) {
        val site = entry.sourceName.ifBlank { sourceDisplayName(entry.sourceId) }
        if (field.includesTitle) {
            if (entry.title != work.title && containsTerm(entry.title)) return "$site · " + entry.title
            entry.alternativeTitles.firstOrNull(::containsTerm)?.let { return "别名 · $it" }
        }
        if (field == ResultField.ALL || field == ResultField.AUTHOR) {
            val author = entry.authors.firstOrNull(::containsTerm) ?: entry.authorAliases.firstOrNull(::containsTerm)
            if (author != null && author != work.authors.firstOrNull()) return "作者 · $author"
        }
        if (field == ResultField.ALL || field == ResultField.TAG)
            entry.tags.firstOrNull(::containsTerm)?.let { return "标签 · $it" }
        if ((field == ResultField.SOURCE || field == ResultField.ALL) && sources > 1 && containsTerm(site))
            return "来源 · $site"
    }
    return null
}

/** Derive completions from the currently filtered works only. Titles and aliases are
 * preserved exactly as supplied, so selecting one only changes this sheet's text. */
private suspend fun resultCompletions(hits: List<LocalBook>, phrase: String): List<String> {
    val suggestions = linkedMapOf<String, String>()
    for (row in hits) {
        currentCoroutineContext().ensureActive()
        for (book in sequenceOf(row.work) + row.matches.asSequence().filter { it !== row.work }) {
            for (raw in sequenceOf(book.title) + book.alternativeTitles.asSequence()) {
                val name = raw.trim()
                if (name.length !in 2..96 || '\n' in name || '\r' in name) continue
                val normalized = compactReadingName(normalizeNfkc(name).lowercase())
                if (normalized.length > phrase.length && normalized.startsWith(phrase)) {
                    suggestions.getOrPut(normalized) { name }
                    if (suggestions.size == 3) return suggestions.values.toList()
                }
            }
        }
    }
    return suggestions.values.toList()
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
    var field by rememberSaveable { mutableStateOf(ResultField.ALL) }
    var pickingField by remember { mutableStateOf(false) }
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
    val scope = field
    val found = if (all == null) null else rememberReadingMatches(all, terms, scope, keepPrevious = false) { row ->
        buildString {
            appendLine(scope.index(row.work))
            for (version in row.matches) if (version !== row.work)
                appendLine(scope.index(version))
        }
    }
    val hits = remember(found, group) {
        if (group == ResultGroup.ALL) found else found?.filter { it.satisfies(group) }
    }
    val phrase = remember(query) { compactReadingName(normalizeNfkc(query).lowercase().trim()) }
    val suggest = field.includesTitle && hits != null && hits.isEmpty() && phrase.length in 3..64 && phrase.any(Char::isLetter)
    val similar = if (suggest && all != null) {
        val result = remember(all, group, phrase) { mutableStateOf<Map<String, String>?>(null) }
        LaunchedEffect(result) {
            result.value = withContext(Dispatchers.Default) {
                val names = linkedMapOf<String, String>()
                for (relaxed in listOf(false, true)) {
                    if (relaxed && (names.isNotEmpty() || phrase.length < 8)) break
                    for (row in all) {
                        ensureActive()
                        if (!row.satisfies(group)) continue
                        val name = row.work.nearbyReadingTitle(phrase, relaxed)
                            ?: row.matches.firstNotNullOfOrNull { it.nearbyReadingTitle(phrase, relaxed) } ?: continue
                        names[row.work.id] = name
                        if (names.size == 8) break
                    }
                }
                names
            }
        }
        result.value
    } else emptyMap()
    val canRank = field.includesTitle && phrase.isNotEmpty() && (hits?.size ?: 0) > 1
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
    val completions = if (scope.includesTitle && ordered != null && ordered.isNotEmpty() &&
        phrase.length in 2..64 && phrase.any(Char::isLetter)) {
        val choices = remember(ordered, phrase) { mutableStateOf<List<String>>(emptyList()) }
        LaunchedEffect(choices) {
            choices.value = withContext(Dispatchers.Default) { resultCompletions(ordered, phrase) }
        }
        choices.value
    } else emptyList()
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
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .background(colors.surfaceContainerLow, RoundedCornerShape(16.dp)),
            verticalAlignment = Alignment.CenterVertically) {
            MotionTextButton(onClick = { pickingField = !pickingField },
                modifier = Modifier.heightIn(min = 48.dp).semantics {
                    contentDescription = if (pickingField) "收起查找范围" else "查找范围，${field.label}"
                }) {
                Text(field.label, style = MaterialTheme.typography.labelLarge)
                Icon(if (pickingField) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    null, Modifier.size(16.dp))
            }
            ReadingQueryField(query, { query = it }, field.hint, focus, Modifier.weight(1f))
        }
        LaunchedEffect(focus) { focus.requestFocus() }
        MotionTabContent(pickingField, Modifier.fillMaxWidth(), contentKey = { it },
            order = { if (it) 1 else 0 }, fillContent = false, soft = true) { choosing ->
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val width = maxOf(maxWidth, (if (choosing) 284.dp else 224.dp) * scale)
                Box(Modifier.horizontalScroll(rememberScrollState())) {
                    if (choosing) MotionTabs(field.ordinal, ResultField.entries.map { it.label }, {
                        if (pickingField) {
                            field = ResultField.entries[it]
                            pickingField = false
                        }
                    }, modifier = Modifier.width(width), enabled = pickingField,
                        treatment = MotionTabTreatment.Underline, controlHeight = 48.dp)
                    else MotionTabs(group.ordinal, ResultGroup.entries.map { it.label }, {
                        if (!pickingField) group = ResultGroup.entries[it]
                    }, modifier = Modifier.width(width), enabled = !pickingField,
                        treatment = MotionTabTreatment.Soft, controlHeight = 48.dp)
                }
            }
        }
        if (rememberDelayedBusy(pending)) Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
        val motion = LocalMotionEnabled.current
        val scroll = key(terms, group, field) { rememberLazyListState() }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 492.dp).weight(1f, fill = false).navigationBarsPadding(),
            state = scroll, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            if (completions.isNotEmpty()) item(contentType = "title-completions") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("补全", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    for (name in completions) androidx.compose.runtime.key(name) {
                        MotionTextButton(onClick = {
                            query = name
                            pickingField = false
                            keyboard?.hide()
                        }, modifier = Modifier.heightIn(min = 48.dp).widthIn(max = 184.dp)) {
                            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (!pending && displayed.isEmpty()) item {
                val label = if (group == ResultGroup.ALL) "当前结果里没有匹配的作品，试试减少关键词。"
                    else "没有符合「${group.label}」的作品，切回全部可保留关键词。"
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    if (group != ResultGroup.ALL || scope != ResultField.ALL) {
                        MotionTextButton(onClick = {
                            field = ResultField.ALL
                            group = ResultGroup.ALL
                            pickingField = false
                        }, modifier = Modifier.heightIn(min = 48.dp)) { Text("保留关键词，查找全部") }
                    } else if (query.isNotEmpty()) {
                        MotionTextButton(onClick = {
                            query = ""
                            focus.requestFocus()
                            keyboard?.show()
                        }, modifier = Modifier.heightIn(min = 48.dp)) { Text("重新输入") }
                    }
                }
            }
            items(displayed, key = { it.work.id }, contentType = { "result-work" }) { row ->
                val book = row.work
                val interaction = remember(book.sourceId, book.id) { MutableInteractionSource() }
                val placement = if (motion) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier
                Row(placement.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                        onClickLabel = "定位到${book.title}") {
                        keyboard?.hide()
                        onReveal(book)
                        dismiss()
                    }.motionPress(interaction, pressedScale = .985f).padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    MangaCover(book, repository, Modifier.size(60.dp, 84.dp).mangaCoverCard(8.dp, shadowRadius = 3.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(searchMatchText(book.title, query, colors.primary),
                            style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val alias = similar?.get(book.id)?.takeIf { it != book.title }
                        val clue = remember(row, scope, terms, alias) {
                            if (alias != null) "近似别名 · $alias" else row.matchCaption(scope, terms)
                        }
                        if (clue != null) Text(searchMatchText(clue, query, colors.primary),
                            style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val source = if (row.sources > 1) row.sources.toString() + " 个来源"
                            else book.sourceName.ifBlank { sourceDisplayName(book.sourceId) }
                        val caption = listOfNotNull(book.authors.firstOrNull(), source).joinToString(" · ")
                        Text(searchMatchText(caption, query, colors.primary),
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        row.progress?.let { progress ->
                            val site = progress.manga.sourceName.ifBlank { sourceDisplayName(progress.manga.sourceId) }
                            val location = recentReadingLocation(progress)
                            Text(if (row.sources > 1) "$site · $location" else location,
                                style = MaterialTheme.typography.labelMedium, color = colors.primary,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            detailReadingFraction(progress)?.let { fraction ->
                                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                                    .background(colors.surfaceContainerHighest)) {
                                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.primary))
                                }
                            }
                        }
                    }
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(18.dp),
                        tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}
