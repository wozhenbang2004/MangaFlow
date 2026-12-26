package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.ui.semantics.selected
import dev.mangaflow.ui.searchMatchText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.PhoneHistoryDate
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.paneChange
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.readingHistoryDay
import dev.mangaflow.ui.rememberReadingMatches
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

private data class NovelHistoryItem(
    val key: String, val book: NovelBook, val chapter: NovelChapter, val position: Int, val time: Long,
    val point: NovelCheckpoint? = null, val bookmark: NovelBookmark? = null,
)

@Composable
internal fun NovelHistory(
    library: NovelLibraryState, positions: Map<NovelBookKey, NovelCheckpoint>,
    sourceLabel: (String) -> String, terms: List<String>, inset: Dp, clear: () -> Unit,
    onOpen: (NovelBook) -> Unit, onBookmark: (NovelBookmark) -> Unit, onChapter: (NovelCheckpoint) -> Unit,
    onResume: (NovelCheckpoint) -> Unit, onRemove: (NovelBook) -> Unit,
) {
    var scope by rememberSaveable { mutableIntStateOf(if (library.progress.isEmpty() && library.bookmarks.isNotEmpty()) 2 else 0) }
    fun historyKey(book: NovelBook, chapter: NovelChapter): String {
        val owner = book.key.homeResumeKey()
        return "${owner.length}:$owner${chapter.id.length}:${chapter.id}"
    }
    val records = remember(scope, library.progress, library.chapterProgress, library.bookmarks) {
        if (scope == 2) library.bookmarks.map {
            NovelHistoryItem("b/" + historyKey(it.book, it.chapter) + "/" + it.blockIndex,
                it.book, it.chapter, it.blockIndex, it.savedAt, bookmark = it)
        } else (if (scope == 1) library.chapterProgress else library.progress).map {
            val prefix = if (scope == 1) "c/" else "h/"
            NovelHistoryItem(prefix + historyKey(it.book, it.chapter),
                it.book, it.chapter, it.blockIndex, it.updatedAt, point = it)
        }
    }
    var savedOnly by rememberSaveable { mutableStateOf(false) }
    val saved = remember(library.saved) { library.saved.mapTo(hashSetOf()) { it.key } }
    val highlight = remember(terms) { terms.joinToString(" ") }
    val matches = rememberReadingMatches(records, terms, keepPrevious = false) {
        it.book.searchFields(sourceLabel(it.book.sourceId), it.chapter)
    }
    val results = if (!savedOnly) matches else remember(matches, saved) {
        matches?.filter { it.book.key in saved }
    }
    val today = localToday()
    val days = remember(results, today) {
        val zone = TimeZone.currentSystemDefault()
        results.orEmpty().sortedByDescending { it.time }.groupBy {
            if (it.time > 0L) Instant.fromEpochMilliseconds(it.time).toLocalDateTime(zone).date else null
        }
    }
    val recentList = rememberLazyListState()
    val chapterList = rememberLazyListState()
    val bookmarkList = rememberLazyListState()
    val list = when {
        terms.isNotEmpty() || savedOnly -> key(scope, terms, savedOnly) { rememberLazyListState() }
        scope == 0 -> recentList
        scope == 1 -> chapterList
        else -> bookmarkList
    }
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    Column(Modifier.fillMaxSize()) {
        NovelCollectionBar(listOf("最近", "章节", "书签"), scope, { scope = it }, inset) {
            val label = if (savedOnly) "取消仅看书架作品" else "仅看书架作品"
            MotionIconButton({ savedOnly = !savedOnly }, Modifier.size(44.dp).semantics { selected = savedOnly }, tooltip = label) {
                Icon(if (savedOnly) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, label, Modifier.size(20.dp),
                    tint = if (savedOnly) colors.primary else colors.onSurfaceVariant)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).paneChange(scope), contentAlignment = Alignment.Center) {
            val wide = maxWidth >= 550.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            when {
                results == null -> QuietLoading("正在查找阅读记录")
                results.isEmpty() && savedOnly -> EmptyMessage("没有匹配的书架作品",
                    "可保留当前查找条件，查看所有作品。", "查看全部") { savedOnly = false }
                results.isEmpty() && terms.isNotEmpty() -> NovelNoMatches(clear)
                results.isEmpty() && scope == 2 -> EmptyMessage("还没有书签", "阅读时添加书签，就能从这里回到原文。")
                results.isEmpty() -> EmptyMessage("还没有阅读记录", "读过的作品和章节会按日期显示在这里。")
                else -> {
                    LazyColumn(Modifier.fillMaxSize(), state = list,
                        contentPadding = PaddingValues(start = inset, end = inset, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        days.forEach { (day, rows) ->
                            item("day/$day", contentType = "date") {
                                val label = readingHistoryDay(day, today)
                                if (!desktop && scope == 0) PhoneHistoryDate(label, rows.size)
                                else Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(label, style = MaterialTheme.typography.titleSmall)
                                    Spacer(Modifier.weight(1f).height(1.dp).background(colors.outlineVariant.copy(alpha = .54f)))
                                    Text(rows.size.toString() + when (scope) { 0 -> " 部"; 1 -> " 章"; else -> " 枚" },
                                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                }
                            }
                            items(rows, key = { it.key }, contentType = { "record" }) { row ->
                                val book = row.book
                                val point = row.point
                                val bookmark = row.bookmark
                                val resumable = book.key in positions && scope == 0
                                val action = when {
                                    bookmark != null -> "打开书签"
                                    scope == 1 -> "从本章上次位置继续"
                                    resumable -> "继续阅读"
                                    else -> "打开作品目录"
                                }
                                val time = remember(row.time) {
                                    if (row.time > 0) formatInstantMillis(row.time, "HH:mm") else ""
                                }
                                val size = if (wide) 64.dp else 50.dp
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Row(Modifier.weight(1f).novelAction(action) {
                                        when {
                                            bookmark != null -> onBookmark(bookmark)
                                            point != null && scope == 1 -> onChapter(point)
                                            point != null && resumable -> onResume(point)
                                            else -> onOpen(book)
                                        }
                                    }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        if (wide && time.isNotBlank()) Text(time, Modifier.widthIn(min = 56.dp),
                                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                                        NovelCover(book, Modifier.size(size, size * 1.48f).mangaCoverCard(8.dp, 4.dp), miniature = true)
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(searchMatchText(book.title, highlight, colors.primary), style = if (wide) MaterialTheme.typography.titleMedium
                                                else MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text(searchMatchText(novelChapterLocation(row.chapter, row.position), highlight, colors.primary),
                                                color = if (highlight.isBlank()) colors.primary else colors.onSurface,
                                                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text(listOf(if (wide) book.author else time, sourceLabel(book.sourceId))
                                                .filter(String::isNotBlank).joinToString(" · "),
                                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (resumable || scope != 0) MotionIconButton({ onOpen(book) },
                                        Modifier.size(44.dp), tooltip = "查看作品目录") {
                                        Icon(Icons.AutoMirrored.Outlined.MenuBook, "查看作品目录", Modifier.size(19.dp))
                                    }
                                    if (scope == 0) MotionIconButton({ onRemove(book) }, Modifier.size(44.dp), tooltip = "删除阅读历史") {
                                        Icon(Icons.Outlined.DeleteOutline, "删除阅读历史", Modifier.size(19.dp), tint = colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    if (desktop) DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
                }
            }
        }
    }
}
