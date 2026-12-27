package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.data.Chapter
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

private val chapterSearchNumbers = Regex("""\d+(?:\.\d+)?""")
private val chapterSearchOrdinal = Regex("""(?:第\s*)?(\d+(?:\.\d+)?)\s*([话章回卷册集期])""")
private val chapterSearchSpaces = Regex("""\s+""")
private val chapterSearchRange = Regex(
    """(?:第\s*)?([0-9]+(?:\.[0-9]+)?)\s*([话章回卷册集期]?)(?:\s*[-~至–—]\s*(?:第\s*)?([0-9]+(?:\.[0-9]+)?)\s*([话章回卷册集期]?))?""",
)
private const val chapterSearchHint = "查标题、分组或 12-20、23"
private val leadingChapterNumber = Regex(
    """^(?:第\s*|(?:vol(?:ume)?|ch(?:apter)?|ep(?:isode)?)\.?\s*|#)?([0-9]+(?:\.[0-9]+)?)(?=$|[话章回卷册集期\s:·、(])""",
)
private class SearchableChapter(val chapter: Chapter, val title: String, val group: String,
    val numbers: Set<String>, val ordinal: Double?, val unit: Char?)

private fun String.chapterNumberKey(): String {
    val integer = substringBefore('.').trimStart('0').ifEmpty { "0" }
    val decimal = substringAfter('.', "")
    return if (decimal.isEmpty()) integer else "$integer.$decimal"
}

private fun chapterSearchLabel(text: String): String {
    val normalized = normalizeNfkc(text).lowercase().replace('話', '话').replace('巻', '卷').replace('冊', '册')
    return chapterSearchOrdinal.replace(normalized) { match ->
        "第" + match.groupValues[1].chapterNumberKey() + match.groupValues[2]
    }
}

// Only an entire numeric expression opts into ordinal matching. A lone number
// retains the existing token search, including numbers inside a subtitle.
private typealias ChapterInterval = ClosedFloatingPointRange<Double>

private fun chapterIntervals(query: String): Map<Char?, List<ChapterInterval>>? {
    if (query.none { it in ",、-~至–—" }) return null
    val grouped = mutableMapOf<Char?, MutableList<ChapterInterval>>()
    for (part in query.splitToSequence(',', '、')) {
        val match = chapterSearchRange.matchEntire(part.trim()) ?: return null
        val (_, startText, firstUnit, endText, lastUnit) = match.groupValues
        if (firstUnit.isNotEmpty() && lastUnit.isNotEmpty() && firstUnit != lastUnit) return null
        val start = startText.toDoubleOrNull() ?: return null
        val end = endText.ifEmpty { startText }.toDoubleOrNull() ?: return null
        if (!end.isFinite() || start > end) return null
        val unit = firstUnit.ifEmpty { lastUnit }.singleOrNull()
        grouped.getOrPut(unit) { mutableListOf() }.add(start..end)
    }
    return grouped.mapValues { (_, ranges) ->
        if (ranges.size == 1) return@mapValues ranges
        ranges.sortBy { it.start }
        val merged = mutableListOf<ChapterInterval>()
        for (range in ranges) {
            val last = merged.lastOrNull()
            if (last == null || range.start > last.endInclusive) merged.add(range)
            else if (range.endInclusive > last.endInclusive) merged[merged.lastIndex] = last.start..range.endInclusive
        }
        merged
    }
}

private fun List<ChapterInterval>?.covers(number: Double): Boolean {
    if (this == null) return false
    if (size == 1) return number in first()
    return binarySearch { range ->
        when {
            range.endInclusive < number -> -1
            range.start > number -> 1
            else -> 0
        }
    } >= 0
}

private class ChapterSearchIndex(chapters: List<Chapter>, context: CoroutineContext) {
    private val rows = chapters.run {
        val labels = mutableMapOf<String, String>()
        mapIndexed { i, chapter ->
            if (i % 64 == 0) context.ensureActive()
            val title = chapterSearchLabel(chapter.title).trim()
            val group = labels.getOrPut(chapter.group) { chapterSearchLabel(chapterGroupLabel(chapter.group)) }
            val prefix = leadingChapterNumber.find(title)
            val ordinal = prefix?.groupValues?.get(1)?.toDoubleOrNull()
            val unit = prefix?.let { match ->
                title.getOrNull(match.range.last + 1)?.takeIf { it in "话章回卷册集期" }
                    ?: if (title.startsWith("vol")) '卷' else null
            }
            SearchableChapter(chapter, title, group, chapterSearchNumbers.findAll(title)
                .map { it.value.chapterNumberKey() }.toSet(), ordinal, unit)
        }
    }

    fun find(query: String, context: CoroutineContext = EmptyCoroutineContext): List<Chapter> {
        val normalized = chapterSearchLabel(query).trim()
        val ranges = chapterIntervals(normalized)
        if (ranges != null) {
            // One pass keeps source order and group identity, even for overlapping intervals.
            return rows.mapIndexedNotNull { i, row ->
                if (i % 64 == 0) context.ensureActive()
                val number = row.ordinal
                if (row.title == normalized || number != null && (ranges[null].covers(number) ||
                    row.unit != null && ranges[row.unit].covers(number))) row.chapter else null
            }
        }
        val terms = normalized.split(chapterSearchSpaces).filter(String::isNotBlank).distinct()
        // A range may narrow a group or title. Repeated range terms are alternatives,
        // other keywords keep their AND semantics. Keep literal hyphenated names intact.
        val parts = if (terms.size > 1) terms.mapNotNull { word ->
            chapterIntervals(word)?.let { word to it }
        } else emptyList()
        val filters = if (parts.isEmpty()) terms else terms - parts.map { it.first }.toSet()
        val numbers = filters.filter(chapterSearchNumbers::matches).map { it.chapterNumberKey() }
        val words = filters.filterNot(chapterSearchNumbers::matches)
        val intervals = if (parts.isEmpty()) null else chapterIntervals(parts.joinToString(",") { it.first })
        return rows.mapIndexedNotNull { i, entry ->
            if (i % 64 == 0) context.ensureActive()
            val number = entry.ordinal
            val inRange = intervals == null || number != null && (intervals[null].covers(number) ||
                entry.unit != null && intervals[entry.unit].covers(number))
            entry.chapter.takeIf { inRange && entry.numbers.containsAll(numbers) &&
                words.all { it in entry.title || it in entry.group } }
        }
    }
}

/** Null is pending. A new directory or query immediately retires the previous action targets. */
@Composable
internal fun rememberMatchingChapters(chapters: List<Chapter>, query: String): List<Chapter>? {
    val index = remember(chapters) { mutableStateOf<ChapterSearchIndex?>(null) }
    val search = query.trim()
    if (search.isEmpty() || chapters.isEmpty()) return emptyList()
    val ready = index.value
    if (ready == null) {
        LaunchedEffect(index) {
            index.value = withContext(Dispatchers.Default) { ChapterSearchIndex(chapters, coroutineContext) }
        }
        return null
    }
    // Follow the shelf's threshold for small, already indexed lists.
    if (chapters.size < 256 && search.length <= 64) return remember(ready, search) { ready.find(search) }
    val result = remember(ready, search) { mutableStateOf<List<Chapter>?>(null) }
    LaunchedEffect(result) {
        result.value = withContext(Dispatchers.Default) { ready.find(search, coroutineContext) }
    }
    return result.value
}

/** Display order only. Reading, cross-chapter navigation and downloads keep their native order. */
@Composable
internal fun ChapterOrderControl(reversed: Boolean, enabled: Boolean, compact: Boolean, onToggle: () -> Unit) {
    val label = if (reversed) "倒序" else "原序"
    val action = if (reversed) "恢复目录原序" else "倒序查看目录"
    val target = Modifier.heightIn(min = 44.dp).semantics {
        contentDescription = action
        stateDescription = label
    }
    val glyph: @Composable () -> Unit = {
        Icon(Icons.AutoMirrored.Outlined.Sort, null,
            Modifier.size(18.dp).graphicsLayer { scaleY = if (reversed) 1f else -1f },
            tint = if (reversed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (compact) MotionIconButton(onToggle, target.size(44.dp), enabled = enabled, tooltip = action) { glyph() }
    else MotionTextButton(onToggle, target, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) {
        glyph()
        Text(label, Modifier.padding(start = 5.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

private data class ChapterEnterPress(val key: Key, val query: String, val target: Any?)

@Composable
internal fun ChapterSearchField(
    query: String,
    onQuery: (String) -> Unit,
    focusRequest: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
    onOpenMatch: (() -> Unit)? = null,
    openMatchKey: Any? = null,
    showKeyboardOnOpen: Boolean = false,
    showFindShortcut: Boolean = false,
    placeholder: String = chapterSearchHint,
    acceptNumpadEnter: Boolean = false,
    submitSingleMatch: Boolean = false,
    subject: String = "章节",
    paneFocus: DesktopSearchFocus? = null,
    refreshingDirectory: Boolean = false,
    shortcut: ((KeyEvent) -> Boolean)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val style = if (showKeyboardOnOpen) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val editor = remember(subject) { SearchEditBuffer(query, Int.MAX_VALUE) }
    val shown = editor.display(query)
    SideEffect { editor.acknowledge(query) }
    LaunchedEffect(active) { if (!active) editor.cancelComposition() }
    var pressedEnter by remember(active, focused) { mutableStateOf<ChapterEnterPress?>(null) }
    var appliedRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(focusRequest, active) {
        if (active && focusRequest > 0 && appliedRequest != focusRequest) {
            withFrameNanos { }
            if (requester.requestSearchFocus { active }) {
                if (showKeyboardOnOpen) keyboard?.show()
                appliedRequest = focusRequest
            }
        }
    }
    val shape = RoundedCornerShape(10.dp)
    val desktop = platformKind == PlatformKind.DESKTOP
    val fieldSurface = if (desktop) Modifier.background(colors.surfaceContainerLow, shape)
        .desktopFieldFocusLine(focused && active, colors.primary)
    else Modifier.background(if (focused && active) colors.primary.copy(alpha = .13f)
        else colors.onSurface.copy(alpha = .055f), shape)
    Row(modifier.heightIn(min = if (showKeyboardOnOpen) 48.dp else 36.dp)
        .then(fieldSurface)
        .padding(start = 10.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (refreshingDirectory) dev.mangaflow.ui.motion.MotionBusyIndicator(
            Modifier.size(17.dp).semantics { contentDescription = "正在更新目录" }, strokeWidth = 1.6.dp)
        else Icon(Icons.Outlined.Search, null, Modifier.size(17.dp),
            tint = if (active && (focused || query.isNotEmpty())) colors.primary else colors.onSurfaceVariant)
        BasicTextField(shown, onValueChange = {
            if (it.composition != null || it.text != editor.value.text) pressedEnter = null
            if (active) editor.edit(it, onQuery)
        }, enabled = active, singleLine = true,
            textStyle = style.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
            keyboardOptions = if (showKeyboardOnOpen) KeyboardOptions(imeAction = ImeAction.Search)
                else KeyboardOptions.Default,
            keyboardActions = if (showKeyboardOnOpen) KeyboardActions(onSearch = {
                val composing = editor.composing
                if (active && composing && !desktop) editor.edit(editor.value.copy(composition = null), onQuery)
                if (!desktop || !composing) keyboard?.hide()
                if (submitSingleMatch && active && !composing && query.isNotBlank() &&
                    editor.value.text == query && openMatchKey != null) onOpenMatch?.invoke()
            })
                else KeyboardActions.Default,
            modifier = Modifier.weight(1f).heightIn(min = if (showKeyboardOnOpen) 48.dp else 0.dp)
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .searchPaneInput(paneFocus, requester, active, shortcut) { editor.composing }
                .focusRequester(requester).onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    val opensMatch = event.key == Key.Enter ||
                        (desktop && acceptNumpadEnter && event.key == Key.NumPadEnter)
                    if (!active || !opensMatch) return@onPreviewKeyEvent false
                    if (editor.composing || editor.value.text != query) {
                        pressedEnter = null
                        return@onPreviewKeyEvent false
                    }
                    if (event.isAltPressed || event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed) {
                        pressedEnter = null
                        return@onPreviewKeyEvent false
                    }
                    // Key repeat must not arm a target that arrived after the first key-down.
                    val press = pressedEnter
                    if (event.type == KeyEventType.KeyDown && press == null) {
                        pressedEnter = ChapterEnterPress(event.key, query, openMatchKey)
                    } else if (event.type == KeyEventType.KeyUp) {
                        pressedEnter = null
                        if (press != null && press.key == event.key && press.query == query && editor.value.text == query &&
                            press.target != null && press.target == openMatchKey) onOpenMatch?.invoke()
                    }
                    onOpenMatch != null || press?.target != null
                }
                .semantics { contentDescription = if (showFindShortcut) "查找$subject，Ctrl+F" else "查找$subject" },
            decorationBox = { input ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    if (shown.text.isEmpty()) Text(if (focused && placeholder == chapterSearchHint)
                        "例如 番外 1-5 或 第2卷至第4卷" else placeholder,
                        color = colors.onSurfaceVariant, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
            })
        if (desktop && showFindShortcut && shown.text.isEmpty()) {
            DesktopShortcutHint("Ctrl+F", Modifier.padding(end = 5.dp))
        }
        if (desktop && showFindShortcut && focused && active && onOpenMatch != null &&
            shown.text.isNotEmpty() && !editor.composing && shown.text == query)
            DesktopShortcutHint("Enter", Modifier.padding(end = 4.dp))
        if (shown.text.isEmpty() && !desktop && showKeyboardOnOpen) Box(Modifier.size(48.dp))
        if (shown.text.isNotEmpty()) MotionIconButton(onClick = {
            editor.replace("", onQuery)
            if (requester.tryAttachedFocus() && showKeyboardOnOpen) keyboard?.show()
        }, enabled = active, modifier = Modifier.size(if (showKeyboardOnOpen) 48.dp else 30.dp),
            tooltip = "清除${subject}搜索") {
            Icon(Icons.Outlined.Close, "清除${subject}搜索", Modifier.size(16.dp))
        }
    }
}
