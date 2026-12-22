package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.data.Chapter
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val chapterSearchNumbers = Regex("""\d+(?:\.\d+)?""")
private val chapterSearchOrdinal = Regex("""(?:第\s*)?(\d+(?:\.\d+)?)\s*([话章回卷册集期])""")
private val chapterSearchSpaces = Regex("""\s+""")
private val chapterSearchRange = Regex("""([0-9]+)\s*[-~至–—]\s*([0-9]+)""")
private val leadingChapterNumber = Regex(
    """^(?:第\s*|(?:vol(?:ume)?|ch(?:apter)?|ep(?:isode)?)\.?\s*|#)?([0-9]+(?:\.[0-9]+)?)(?=$|[话章回卷册集期\s:·、(])""",
)
private class SearchableChapter(val chapter: Chapter, val title: String, val group: String,
    val numbers: Set<String>, val ordinal: Double?)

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

private class ChapterSearchIndex(chapters: List<Chapter>, private val allowRange: Boolean = false) {
    private val rows = chapters.run {
        val labels = mutableMapOf<String, String>()
        map { chapter ->
            val title = chapterSearchLabel(chapter.title).trim()
            val group = labels.getOrPut(chapter.group) { chapterSearchLabel(chapterGroupLabel(chapter.group)) }
            val ordinal = if (allowRange) leadingChapterNumber.find(title)?.groupValues?.get(1)?.toDoubleOrNull() else null
            SearchableChapter(chapter, title, group, chapterSearchNumbers.findAll(title)
                .map { it.value.chapterNumberKey() }.toSet(), ordinal)
        }
    }

    fun find(query: String): List<Chapter> {
        val normalized = chapterSearchLabel(query).trim()
        if (allowRange) chapterSearchRange.matchEntire(normalized)?.let { match ->
            val start = match.groupValues[1].toIntOrNull()
            val end = match.groupValues[2].toIntOrNull()
            if (start != null && end != null && start <= end) {
                // A range refers to the displayed leading ordinal, never a row index or a number
                // buried in the subtitle. Preserve source order, groups and fractional chapters.
                return rows.mapNotNull { row ->
                    val number = row.ordinal
                    if (row.title == normalized || number != null && number >= start && number <= end) row.chapter else null
                }
            }
        }
        val terms = normalized.split(chapterSearchSpaces).filter(String::isNotBlank)
        val numbers = terms.filter(chapterSearchNumbers::matches).map { it.chapterNumberKey() }
        val words = terms.filterNot(chapterSearchNumbers::matches)
        return rows.mapNotNull { entry ->
            entry.chapter.takeIf { entry.numbers.containsAll(numbers) && words.all { it in entry.title || it in entry.group } }
        }
    }
}

@Composable
internal fun rememberMatchingChapters(chapters: List<Chapter>, query: String): List<Chapter> {
    val index = remember(chapters) { lazy { ChapterSearchIndex(chapters) } }
    if (query.isBlank()) return emptyList()
    return remember(index, query) { index.value.find(query) }
}

/** A replacement catalogue cannot expose the preceding catalogue's results to Enter or downloads. */
@Composable
internal fun rememberDetailMatches(chapters: List<Chapter>, query: String): List<Chapter>? {
    var index by remember(chapters) { mutableStateOf<ChapterSearchIndex?>(null) }
    if (query.isBlank() || chapters.isEmpty()) return emptyList()
    if (index == null) LaunchedEffect(chapters) {
        index = withContext(Dispatchers.Default) { ChapterSearchIndex(chapters, allowRange = true) }
    }
    return remember(index, query) { index?.find(query) }
}

@Composable
internal fun ChapterSearchField(
    query: String,
    onQuery: (String) -> Unit,
    focusRequest: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
    onOpenMatch: (() -> Unit)? = null,
    showKeyboardOnOpen: Boolean = false,
    showFindShortcut: Boolean = false,
    placeholder: String = if (showKeyboardOnOpen) "输入卷号、话号或标题" else "查找章节",
    acceptNumpadEnter: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val style = if (showKeyboardOnOpen) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var appliedRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(focusRequest, active) {
        if (active && focusRequest > 0 && appliedRequest != focusRequest) {
            withFrameNanos { }
            requester.requestFocus()
            if (showKeyboardOnOpen) keyboard?.show()
            appliedRequest = focusRequest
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
        Icon(Icons.Outlined.Search, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        BasicTextField(query, onValueChange = onQuery, enabled = active, singleLine = true,
            textStyle = style.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
            keyboardOptions = if (showKeyboardOnOpen) KeyboardOptions(imeAction = ImeAction.Search)
                else KeyboardOptions.Default,
            keyboardActions = if (showKeyboardOnOpen) KeyboardActions(onSearch = { keyboard?.hide() })
                else KeyboardActions.Default,
            modifier = Modifier.weight(1f).heightIn(min = if (showKeyboardOnOpen) 48.dp else 0.dp)
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .focusRequester(requester).onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    val opensMatch = event.key == Key.Enter ||
                        (desktop && acceptNumpadEnter && event.key == Key.NumPadEnter)
                    if (!active || !opensMatch || onOpenMatch == null) false
                    else {
                        if (event.type == KeyEventType.KeyUp) onOpenMatch()
                        true
                    }
                }
                .semantics { contentDescription = if (showFindShortcut) "查找章节，Ctrl+F" else "查找章节" },
            decorationBox = { input ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(placeholder,
                        color = colors.onSurfaceVariant, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
            })
        if (desktop && showFindShortcut && query.isEmpty() && !focused) {
            DesktopShortcutHint("Ctrl+F", Modifier.padding(end = 5.dp))
        } else if (query.isNotEmpty()) MotionIconButton(onClick = {
            onQuery("")
            requester.requestFocus()
            if (showKeyboardOnOpen) keyboard?.show()
        }, enabled = active, modifier = Modifier.size(if (showKeyboardOnOpen) 48.dp else 30.dp),
            tooltip = "清除章节搜索") {
            Icon(Icons.Outlined.Close, "清除章节搜索", Modifier.size(16.dp))
        }
    }
}
