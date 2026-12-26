package dev.mangaflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Manga
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.rememberDelayedBusy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val readingTermBreak = Regex("\\s+")

internal fun readingTerms(query: String): List<String> =
    normalizeNfkc(query).lowercase().split(readingTermBreak).filter(String::isNotBlank).distinct()

// Keep field boundaries. A title suffix and the first word of an author never form a single name.
internal fun compactReadingName(normalized: String): String = normalized.filterNot {
    it == ' ' || it == '\t' || it in "・·-‐–—_《》「」『』"
}

private class ReadingTextIndex(val literal: String) {
    private val folded = compactReadingName(literal)
    fun contains(term: String, compact: String): Boolean =
        term in literal || (compact.length >= 2 && compact in folded)
}

internal fun Manga.readingSearchText(chapter: String): String = buildString {
    appendLine(title)
    for (alias in alternativeTitles) appendLine(alias)
    for (name in authors) appendLine(name)
    for (alias in authorAliases) appendLine(alias)
    appendLine(sourceName.ifBlank { sourceDisplayName(sourceId) })
    append(chapter)
}

/** The index belongs to one immutable, already scoped list. Never pair old offsets with new books. */
@Composable
internal fun <T> rememberReadingMatches(
    records: List<T>, terms: List<String>, vararg indexKeys: Any?,
    matchExtraTerm: ((T, String) -> Boolean)? = null, keepPrevious: Boolean = true, text: (T) -> String,
): List<T>? {
    if (records.isEmpty() || terms.isEmpty()) return records
    val index = remember(records, *indexKeys) { mutableStateOf<List<ReadingTextIndex>?>(null) }
    LaunchedEffect(index) {
        index.value = withContext(Dispatchers.Default) {
            records.map { item ->
                ensureActive()
                ReadingTextIndex(normalizeNfkc(text(item)).lowercase())
            }
        }
    }
    val entries = index.value ?: return null
    val folded = remember(terms) { terms.map(::compactReadingName) }
    fun matchesTerms(i: Int, record: T) = terms.indices.all { j ->
        entries[i].contains(terms[j], folded[j]) || matchExtraTerm?.invoke(record, terms[j]) == true
    }
    if (records.size < 256) return remember(index, terms, matchExtraTerm) {
        records.filterIndexed(::matchesTerms)
    }
    // Keep the last complete results mounted while the next keystroke is processed.
    // Replacing the shelf or search index always retires the old results.
    var matches by remember(index, if (keepPrevious) null else terms, if (keepPrevious) null else matchExtraTerm) {
        mutableStateOf<List<T>?>(null)
    }
    LaunchedEffect(index, terms, matchExtraTerm) {
        matches = withContext(Dispatchers.Default) {
            records.filterIndexed { i, record ->
                if (i % 64 == 0) ensureActive()
                matchesTerms(i, record)
            }
        }
    }
    return matches
}

/** Shared with the recent-reading sheet. Keep the same input mounted across width changes. */
@Composable
internal fun ReadingQueryField(
    query: String, onQuery: (String) -> Unit, hint: String,
    requester: FocusRequester, modifier: Modifier, active: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val emphasis = if (focused && active) 1f else 0f
    val focusInk = if (LocalMotionEnabled.current)
        animateFloatAsState(emphasis, tween(MangaMotion.Quick), label = "reading-query-focus") else null
    Box(modifier) {
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp)
            .graphicsLayer { alpha = focusInk?.value ?: emphasis }
            .background(colors.primary, RoundedCornerShape(2.dp)))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(query, onValueChange = onQuery, singleLine = true, enabled = active, interactionSource = interaction,
            modifier = Modifier.weight(1f).focusRequester(requester).semantics { contentDescription = hint },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
            decorationBox = { input ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
            })
        if (query.isNotEmpty()) MotionIconButton(onClick = { onQuery(""); requester.requestFocus() },
            enabled = active, modifier = Modifier.size(48.dp), tooltip = "清除搜索") {
            Icon(Icons.Outlined.Close, "清除搜索", Modifier.size(18.dp))
        }
    }
    }
}

@Composable
internal fun LibraryFindToolbar(
    scope: String, history: Boolean, query: String, onQuery: (String) -> Unit,
    selected: Int, onSelect: (Int) -> Unit, count: Int?, partial: Boolean,
    active: Boolean, requestFocus: Boolean, onFocused: () -> Unit, onClose: () -> Unit,
    backdrop: HazeState, modifier: Modifier, phone: Boolean = false,
) {
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val desktop = platformKind == PlatformKind.DESKTOP
    BoxWithConstraints(modifier.widthIn(max = 920.dp).fillMaxWidth().semantics { paneTitle = "查找$scope" }) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val inline = maxWidth >= 640.dp * scale
        val countWidth = maxWidth * if (inline) .22f else .32f
        val besideFilters = phone && !inline && maxWidth >= (if (history) 216.dp else 264.dp) * scale
        val options = if (history) listOf("全部", "本机收藏") else listOf("全部", "可续读", "从头读")
        val resultCount: @Composable () -> Unit = {
            if (count != null) {
                val label = when {
                    !partial -> "$count 部"
                    besideFilters -> "已载入\n$count 部"
                    else -> "$count 部 · 已载入"
                }
                Text(mangaNumberText(label), Modifier.padding(start = 4.dp, end = 12.dp).widthIn(max = countWidth)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (besideFilters) 2 else 1, overflow = TextOverflow.Ellipsis)
            } else if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.padding(end = 12.dp).size(14.dp), strokeWidth = 1.5.dp)
        }
        val filters: @Composable (Modifier) -> Unit = { placement ->
            MotionTabs(selected, options, onSelect, modifier = placement,
                treatment = MotionTabTreatment.Soft, controlHeight = if (desktop) 36.dp else 44.dp,
                enabled = active, role = Role.RadioButton)
        }
        LiquidGlassSurface(backdrop, role = GlassSurfaceRole.SEARCH, materialExpansion = { 1f }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    MotionIconButton(onClick = onClose, enabled = active, modifier = Modifier.size(44.dp),
                        tooltip = "返回$scope") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回$scope", Modifier.size(20.dp))
                    }
                    val hint = if (phone && !inline && !besideFilters) "查找$scope" else "查找$scope · 书名、作者或章节"
                    ReadingQueryField(query, onQuery, hint, requester, Modifier.weight(1f), active)
                    LaunchedEffect(requestFocus, active) {
                        if (requestFocus && active) {
                            requester.requestFocus()
                            if (!desktop) keyboard?.show()
                            onFocused()
                        }
                    }
                    if (!besideFilters) resultCount()
                    if (inline) filters(Modifier.width((options.size * 88).dp * scale))
                }
                if (besideFilters) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    filters(Modifier.weight(1f))
                    Box(Modifier.width(72.dp * scale), contentAlignment = Alignment.CenterEnd) { resultCount() }
                } else if (!inline) filters(Modifier.fillMaxWidth().padding(bottom = 4.dp))
            }
        }
    }
}
