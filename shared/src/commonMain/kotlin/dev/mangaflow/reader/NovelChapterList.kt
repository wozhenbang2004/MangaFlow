package dev.mangaflow.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.novel.NovelChapterChoice
import dev.mangaflow.novel.NovelReaderChapters
import dev.mangaflow.novel.novelAction
import dev.mangaflow.novel.paragraphPosition
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.readingTerms
import dev.mangaflow.ui.rememberReadingMatches
import dev.mangaflow.ui.tryAttachedFocus
import kotlinx.coroutines.launch

@Composable
internal fun NovelChapterPicker(
    choices: NovelReaderChapters, active: Boolean, onChoose: (NovelChapterChoice) -> Unit,
    onDirectory: () -> Unit, onClose: () -> Unit,
) {
    val entries by produceState<List<NovelChapterChoice>?>(null, choices) { value = choices.read() }
    val all = entries.orEmpty()
    var query by remember { mutableStateOf("") }
    val terms = remember(query) { readingTerms(query) }
    val matches = rememberReadingMatches(all, terms, keepPrevious = false) { "${it.index + 1}\n${it.chapter.title}" }
    val base = rememberLazyListState(choices.current)
    val filtered = key(terms) { rememberLazyListState() }
    val scope = rememberCoroutineScope()
    val keyboard = rememberKeyboardNavigation()
    val current = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    val unique = matches?.singleOrNull()?.takeIf { it.blocked == null || it.index == choices.current }
    var enter by remember(active, unique, query, window.isWindowFocused) { mutableStateOf<NovelChapterChoice?>(null) }
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val numerals = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    LaunchedEffect(entries) {
        if (entries != null && active && keyboard() && terms.isEmpty()) {
            withFrameNanos { }
            current.tryAttachedFocus()
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(horizontal = 10.dp, vertical = 6.dp)) {
        val short = maxHeight < 234.dp * scale
        // Keep the editor mounted as the IME changes the available height.
        val search = all.size > 8
        val combined = short && search
        val tight = maxWidth < 290.dp * scale
        val numberWidth = ((all.size.toString().length * 8 + 4).dp * scale).coerceAtMost(maxWidth / 4)
        val actions: @Composable () -> Unit = {
            if (!combined || !tight) MotionIconButton(onClick = {
                query = ""
                scope.launch {
                    withFrameNanos { }
                    base.scrollToItem(choices.current)
                    if (keyboard()) current.tryAttachedFocus()
                }
            }, modifier = Modifier.size(ReaderDockActionSize), enabled = active && entries != null, tooltip = "定位本章") {
                Icon(Icons.Outlined.MyLocation, "定位本章", Modifier.size(20.dp))
            }
            if (!combined && !tight) MotionTextButton(onDirectory, enabled = active,
                contentPadding = PaddingValues(horizontal = 6.dp)) { Text("完整目录", maxLines = 1) }
            else MotionIconButton(onDirectory, Modifier.size(ReaderDockActionSize), enabled = active, tooltip = "查看完整目录") {
                Icon(Icons.AutoMirrored.Outlined.MenuBook, "查看完整目录", Modifier.size(20.dp))
            }
            MotionIconButton(onClose, Modifier.size(ReaderDockActionSize), enabled = active, tooltip = "返回正文") {
                Icon(Icons.Outlined.Close, "返回正文", Modifier.size(20.dp))
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!combined) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                    Text(if (choices.offline) "本卷离线章节" else "本卷选章", Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!short && choices.volume.isNotBlank()) Text(choices.volume, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                actions()
            }
            if (search) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CatalogueKeywordField(query, { query = it }, if (combined) "搜本卷" else "按序号或章节名查找",
                    active, Modifier.weight(1f), shortcut = handle@{ event ->
                        if (!active || !window.isWindowFocused || unique == null || event.isAltPressed || event.isCtrlPressed ||
                            event.isMetaPressed || event.isShiftPressed || event.key != Key.Enter && event.key != Key.NumPadEnter)
                            return@handle false
                        if (event.type == KeyEventType.KeyDown) enter = unique
                        if (event.type == KeyEventType.KeyUp) {
                            val confirmed = enter === unique
                            enter = null
                            if (confirmed) {
                                if (unique.index == choices.current) onClose() else onChoose(unique)
                            }
                        }
                        true
                    })
                if (combined) actions()
            }
            if (entries == null || matches.isNullOrEmpty()) Text(
                if (entries == null) "正在整理章节…" else if (matches == null) "查找中…" else "本卷没有匹配的章节",
                Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
                state = if (terms.isEmpty()) base else filtered) {
                items(matches, key = { it.index }) { item ->
                    val here = item.index == choices.current
                    val title = item.chapter.title.ifBlank { "第 ${item.index + 1} 章" }
                    val label = when {
                        here -> "正在阅读"
                        item.blocked != null -> item.blocked
                        else -> listOfNotNull(if (item.archive != null) "已下载" else null,
                            item.point?.paragraphPosition()).joinToString(" · ")
                    }
                    val surface = if (here) Modifier.focusRequester(current)
                        .background(colors.primary.copy(alpha = .1f), RoundedCornerShape(12.dp)) else Modifier
                    val action = if (active && (here || item.blocked == null)) Modifier.novelAction(
                        if (here) "返回正文" else "打开$title") { if (here) onClose() else onChoose(item) }
                    else Modifier
                    Row(surface.fillMaxWidth().semantics { selected = here }.then(action)
                        .heightIn(min = ReaderDockActionSize).padding(horizontal = 8.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        val ink = if (here) colors.primary else colors.onSurfaceVariant
                        Text((item.index + 1).toString(), Modifier.width(numberWidth), style = numerals,
                            textAlign = TextAlign.End, maxLines = 1, color = ink)
                        Column(Modifier.weight(1f)) {
                            Text(title, color = if (here) colors.primary else colors.onSurface,
                                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (here) FontWeight.SemiBold else FontWeight.Normal)
                            if (label.isNotBlank()) Text(label, color = ink, style = numerals,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
