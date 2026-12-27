package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ActionMenuEntry
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import dev.mangaflow.ui.DesktopContextMenuArea
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.MangaSnackbarHost
import dev.mangaflow.ui.PhoneHistoryDate
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.copyMediaName
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.paneChange
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.readingHistoryDay
import dev.mangaflow.ui.readingTerms
import dev.mangaflow.ui.rememberReadingMatches
import dev.mangaflow.ui.searchMatchText
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.coroutines.CoroutineContext
import kotlin.time.Instant

private enum class HistoryView(val label: String, val unit: String) {
    RECENT("最近", "部"), CHAPTERS("章节", "章"), BOOKMARKS("书签", "枚"),
}

// Reading can reorder a long timeline while the page is detached. Prefer the
// previously visible row, then fall back to the saved offset if it was removed.
private class HistoryViewport(val list: LazyListState = LazyListState(), var anchor: String? = null) {
    fun restore(days: Map<LocalDate?, List<NovelHistoryItem>>) {
        val key = anchor ?: return
        anchor = null
        if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) return
        var index = 0
        for ((day, rows) in days) {
            if (key == "day/$day") break
            val row = rows.indexOfFirst { it.key == key }
            if (row >= 0) {
                index += row + 1
                break
            }
            index += rows.size + 1
        }
        if (index < days.values.sumOf { it.size + 1 } && index != list.firstVisibleItemIndex)
            list.requestScrollToItem(index, list.firstVisibleItemScrollOffset)
    }

    companion object {
        val saver = listSaver<HistoryViewport, Any>(
            save = { viewport ->
                val list = viewport.list
                val index = list.firstVisibleItemIndex
                val anchor = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.key as? String
                listOf(index, list.firstVisibleItemScrollOffset, anchor ?: viewport.anchor.orEmpty())
            },
            restore = {
                HistoryViewport(LazyListState(it[0] as Int, it[1] as Int), (it[2] as String).takeIf(String::isNotEmpty))
            },
        )
    }
}

@Composable
private fun rememberHistoryViewport() = rememberSaveable(saver = HistoryViewport.saver) { HistoryViewport() }

private class NovelHistoryItem(
    val key: String, val book: NovelBook, val chapter: NovelChapter, val position: Int, val time: Long,
    zone: TimeZone, val point: NovelCheckpoint? = null, val bookmark: NovelBookmark? = null,
) {
    val day = if (time > 0L) Instant.fromEpochMilliseconds(time).toLocalDateTime(zone).date else null
}

// Compute chronology and calendar dates once for the chosen projection. Searching
// or toggling the saved-only filter then preserves this ordering.
@Composable
private fun historyRecords(
    library: NovelLibraryState, view: HistoryView, owner: NovelBook?, zone: TimeZone,
): List<NovelHistoryItem>? {
    val positions = when (view) {
        HistoryView.RECENT -> library.progress
        HistoryView.CHAPTERS -> library.chapterProgress
        HistoryView.BOOKMARKS -> emptyList()
    }
    val bookmarks = if (view == HistoryView.BOOKMARKS) library.bookmarks else emptyList()
    fun build(context: CoroutineContext? = null): List<NovelHistoryItem> {
        val rows = ArrayList<NovelHistoryItem>()
        for ((i, point) in positions.withIndex()) {
            if (i % 64 == 0) context?.ensureActive()
            if (owner != null && !owner.sameReadingEdition(point.book)) continue
            val book = point.book.key.homeResumeKey()
            val key = if (view == HistoryView.RECENT) "h/$book"
                else "c/${book.length}:$book${point.volumeId.length}:${point.volumeId}${point.chapter.id}"
            rows.add(NovelHistoryItem(key, point.book, point.chapter, point.blockIndex,
                point.updatedAt, zone, point = point))
        }
        for ((i, mark) in bookmarks.withIndex()) {
            if (i % 64 == 0) context?.ensureActive()
            if (owner != null && !owner.sameReadingEdition(mark.book)) continue
            val book = mark.book.key.homeResumeKey()
            val key = "b/${book.length}:$book${mark.volumeId.length}:${mark.volumeId}${mark.chapter.id}/${mark.blockIndex}"
            rows.add(NovelHistoryItem(key,
                mark.book, mark.chapter, mark.blockIndex, mark.savedAt, zone, bookmark = mark))
        }
        rows.sortByDescending { it.time }
        return rows
    }
    if (positions.size + bookmarks.size < 256) return remember(view, positions, bookmarks, owner, zone) { build() }
    val result = remember(view, positions, bookmarks, owner, zone) { mutableStateOf<List<NovelHistoryItem>?>(null) }
    LaunchedEffect(result) { result.value = withContext(Dispatchers.Default) { build(coroutineContext) } }
    return result.value
}

@Composable
internal fun NovelHistory(
    library: NovelLibraryState, positions: Map<NovelBookKey, NovelCheckpoint>,
    sourceLabel: (String) -> String, terms: List<String>, inset: Dp, clear: () -> Unit,
    onOpen: (NovelBook) -> Unit, onBookmark: (NovelBookmark) -> Unit, onChapter: (NovelCheckpoint) -> Unit,
    onResume: (NovelCheckpoint) -> Unit, onRemove: (NovelHistorySelection) -> Unit,
    onRemoveBookmark: suspend (NovelBookmark) -> Unit, historyBook: String?, onHistoryBook: (String?) -> Unit,
    collectionQuery: String?, active: Boolean, backdrop: HazeState,
) {
    var scope by rememberSaveable {
        mutableIntStateOf(if (library.progress.isEmpty() && library.bookmarks.isNotEmpty()) 2 else 0)
    }
    var savedOnly by rememberSaveable { mutableStateOf(false) }
    val saved = if (savedOnly) library.saved else null
    val owner = remember(historyBook, library.progress) {
        if (historyBook == null) null else library.progress.firstOrNull { it.book.key.homeResumeKey() == historyBook }?.book
    }
    LaunchedEffect(historyBook, owner) {
        if (historyBook != null && owner == null) onHistoryBook(null)
    }

    // Keep both the unfiltered and the searched parent mounted while a phone
    // shows one book. Each destination restores its own search term and offset.
    val collectionTerms = remember(collectionQuery) { readingTerms(collectionQuery.orEmpty()) }
    val lists = List(HistoryView.entries.size) { rememberHistoryViewport() }
    val list = if (collectionTerms.isEmpty() && !savedOnly) lists[scope]
        else key(scope, collectionTerms, savedOnly) { rememberHistoryViewport() }
    val bookViews = rememberSaveableStateHolder()
    var visits by rememberSaveable { mutableStateOf(listOf<String>()) }
    LaunchedEffect(historyBook) {
        if (historyBook != null) {
            val next = (visits - historyBook) + historyBook
            if (next.size > 6) bookViews.removeState(next.first())
            visits = next.takeLast(6)
        }
    }
    val view = HistoryView.entries[scope]
    val messages = remember(library.restoreEpoch) { SnackbarHostState() }
    val actions = key(library.restoreEpoch) { rememberCoroutineScope() }
    var pending by remember(library.restoreEpoch) { mutableStateOf(emptySet<NovelBookmark>()) }
    fun remove(mark: NovelBookmark) {
        if (!active || mark in pending || mark !in library.bookmarks) return
        pending += mark
        messages.currentSnackbarData?.dismiss()
        actions.launch(start = CoroutineStart.UNDISPATCHED) {
            var undone = false
            try {
                undone = messages.showSnackbar("已移除书签 · 章内位置 ${mark.blockIndex + 1L}", "撤销",
                    withDismissAction = true, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
            } finally {
                // No write (and no sync tombstone) on undo. Leaving this page
                // commits just the shown bookmark under the store's writer lock.
                try {
                    if (!undone) withContext(NonCancellable) { onRemoveBookmark(mark) }
                } finally {
                    pending -= mark
                }
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val today = localToday()
    val zone = remember(today) { TimeZone.currentSystemDefault() }
    val timeline = HistoryTimeline(library, positions, pending, sourceLabel, inset, active, backdrop, today, zone,
        onOpen, onBookmark, onChapter, onResume, onRemove, ::remove, onHistoryBook)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = owner != null && maxWidth >= 860.dp * scale
        val compact = maxHeight < 300.dp * scale
        Row(Modifier.fillMaxSize()) {
            if (owner == null || split) Column(Modifier.weight(if (split) .46f else 1f).fillMaxHeight()) {
                if (split) {
                    Text(collectionQuery?.takeIf { it.isNotBlank() }?.let { "最近阅读 · $it" } ?: "最近阅读",
                        Modifier.padding(horizontal = inset).heightIn(min = 44.dp).wrapContentHeight()
                            .semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else NovelCollectionBar(HistoryView.entries.map { it.label }, scope, { scope = it }, inset, enabled = active) {
                    val label = if (savedOnly) "取消仅看书架作品" else "仅看书架作品"
                    MotionIconButton({ savedOnly = !savedOnly }, Modifier.size(44.dp).semantics { selected = savedOnly },
                        enabled = active, tooltip = label) {
                        Icon(if (savedOnly) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, label,
                            Modifier.size(20.dp), tint = if (savedOnly) colors.primary else colors.onSurfaceVariant)
                    }
                }
                timeline.HistoryList(view, list, collectionTerms, selectedBook = owner?.key, saved = saved) {
                    when {
                        split -> onHistoryBook(null)
                        savedOnly -> savedOnly = false
                        else -> clear()
                    }
                }
            }
            if (split) Spacer(Modifier.fillMaxHeight().width(1.dp).background(colors.outlineVariant.copy(alpha = .6f)))
            if (owner != null) bookViews.SaveableStateProvider(owner.key.homeResumeKey()) {
                Column(Modifier.weight(if (split) .54f else 1f).fillMaxHeight().paneChange(owner.key)) {
                    var section by rememberSaveable { mutableIntStateOf(0) }
                    val chapters = rememberHistoryViewport()
                    val bookmarks = rememberHistoryViewport()
                    val selectedList = if (terms.isNotEmpty()) key(section, terms) { rememberHistoryViewport() }
                        else if (section == 0) chapters else bookmarks
                    val sections = listOf("章节", "书签")
                    Row(Modifier.fillMaxWidth().padding(horizontal = inset).heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        MotionIconButton({ onHistoryBook(null) }, Modifier.size(44.dp), enabled = active, tooltip = "返回最近阅读") {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回最近阅读", Modifier.size(20.dp))
                        }
                        Column(Modifier.weight(1f).semantics { heading() }) {
                            if (compact) NovelCollectionBar(sections, section, { section = it }, 0.dp, enabled = active)
                            else {
                                Text(owner.title, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                Text(listOf(sourceLabel(owner.sourceId), owner.author).filter(String::isNotBlank).joinToString(" · "),
                                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        DirectoryButton(owner, active, onOpen)
                    }
                    if (!compact) NovelCollectionBar(sections, section, { section = it }, inset, enabled = active)
                    timeline.HistoryList(if (section == 0) HistoryView.CHAPTERS else HistoryView.BOOKMARKS,
                        selectedList, terms, owner = owner, onClear = clear)
                }
            }
        }
        MangaSnackbarHost(messages, Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }
}

// Both sides of the split view read one library snapshot and share a single
// removal queue; search, scrolling and the selected edition belong to each list.
private class HistoryTimeline(
    val library: NovelLibraryState, val positions: Map<NovelBookKey, NovelCheckpoint>,
    val pending: Set<NovelBookmark>, val sourceLabel: (String) -> String, val inset: Dp, val active: Boolean,
    val backdrop: HazeState, val today: LocalDate, val zone: TimeZone, val onOpen: (NovelBook) -> Unit,
    val onBookmark: (NovelBookmark) -> Unit, val onChapter: (NovelCheckpoint) -> Unit,
    val onResume: (NovelCheckpoint) -> Unit, val onRemove: (NovelHistorySelection) -> Unit,
    val onRemoveBookmark: (NovelBookmark) -> Unit, val onHistoryBook: (String?) -> Unit,
)

@Composable
private fun HistoryTimeline.HistoryList(
    view: HistoryView, viewport: HistoryViewport, terms: List<String>, owner: NovelBook? = null,
    selectedBook: NovelBookKey? = null, saved: List<NovelBook>? = null, onClear: () -> Unit,
) {
    val records = historyRecords(library, view, owner, zone)
    val matches = records?.let { rows ->
        rememberReadingMatches(rows, terms, keepPrevious = false) {
            if (owner == null) it.book.searchFields(sourceLabel(it.book.sourceId), it.chapter) else it.chapter.title
        }
    }
    val hidden = pending.takeIf { view == HistoryView.BOOKMARKS && it.isNotEmpty() }
    val holders = if (saved == null) null else rememberNovelProjection(saved.size, saved) {
        saved.associateBy(NovelBook::key)
    }
    val days = if (matches == null || saved != null && holders == null) null else
        rememberNovelProjection(matches.size, matches, holders, hidden) { worker ->
            var visited = 0
            matches.asSequence().filter { row ->
                if (visited++ % 128 == 0) worker?.ensureActive()
                (holders == null || holders[row.book.key]?.sameReadingEdition(row.book) == true) &&
                    (hidden == null || row.bookmark == null || row.bookmark !in hidden)
            }.groupBy { it.day }
        }
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val highlight = remember(terms) { terms.joinToString(" ") }
    BoxWithConstraints(Modifier.fillMaxSize().paneChange(view), contentAlignment = Alignment.Center) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val wide = maxWidth >= 550.dp * scale
        val stackActions = owner == null && maxWidth < 390.dp * scale
        when {
            days == null -> QuietLoading("正在查找阅读记录")
            days.isEmpty() && selectedBook != null -> EmptyMessage("最近阅读已变化",
                "返回列表查看最新的阅读记录。", "返回最近阅读", onClear)
            days.isEmpty() && saved != null -> EmptyMessage("没有匹配的书架作品",
                "可保留当前查找条件，查看所有作品。", "查看全部", onClear)
            days.isEmpty() && terms.isNotEmpty() -> NovelNoMatches(onClear)
            days.isEmpty() && view == HistoryView.BOOKMARKS ->
                EmptyMessage("还没有书签", "阅读时添加书签，就能从这里回到原文。")
            days.isEmpty() && owner != null -> EmptyMessage("暂无章节记录", "本书各章的阅读位置会保存在这里。")
            days.isEmpty() -> EmptyMessage("还没有阅读记录", "读过的作品和章节会按日期显示在这里。")
            else -> {
                val list = viewport.list
                DisposableEffect(viewport) {
                    viewport.restore(days)
                    onDispose {}
                }
                LazyColumn(Modifier.fillMaxSize(), state = list,
                    contentPadding = PaddingValues(start = inset, end = inset, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    days.forEach { (day, rows) ->
                        item("day/$day", contentType = "date") {
                            val label = readingHistoryDay(day, today)
                            if (!desktop && view == HistoryView.RECENT) PhoneHistoryDate(label, rows.size)
                            else Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(label, style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.weight(1f).height(1.dp).background(colors.outlineVariant.copy(alpha = .54f)))
                                Text("${rows.size} ${view.unit}", style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurfaceVariant)
                            }
                        }
                        items(rows, key = { it.key }, contentType = { "record" }) { row ->
                            val book = row.book
                            val point = row.point
                            val bookmark = row.bookmark
                            val resumable = view == HistoryView.RECENT && point != null &&
                                positions[book.key] == point && book.acceptsEditionPosition(point)
                            val inspect = { onHistoryBook(book.key.homeResumeKey()) }
                            val reading = when {
                                bookmark != null -> "打开书签"
                                view == HistoryView.CHAPTERS -> "从本章上次位置继续"
                                selectedBook != null -> "查看本书章节记录和书签"
                                resumable -> "继续阅读"
                                else -> "打开作品目录"
                            }
                            val time = remember(row.time) {
                                if (row.time > 0) formatInstantMillis(row.time, "HH:mm") else ""
                            }
                            val chosen = selectedBook == book.key
                            val tint = if (chosen) Modifier.background(colors.primary.copy(alpha = .10f),
                                RoundedCornerShape(12.dp)).semantics { selected = true } else Modifier
                            val visit: () -> Unit = {
                                if (active) when {
                                    bookmark != null -> onBookmark(bookmark)
                                    point != null && view == HistoryView.CHAPTERS -> onChapter(point)
                                    selectedBook != null -> inspect()
                                    point != null && resumable -> onResume(point)
                                    else -> onOpen(book)
                                }
                            }
                            RecordCommands(point.takeIf { view == HistoryView.RECENT }, resumable, inspect) { manage, menu ->
                                val target = if (manage != null) Modifier.novelWorkClick(
                                    remember(book.key) { MutableInteractionSource() }, active, reading, visit, manage,
                                ) else Modifier.novelAction(reading, visit)
                                Row(Modifier.fillMaxWidth().then(tint), verticalAlignment = Alignment.CenterVertically) {
                                    Row(Modifier.weight(1f).then(target).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 8.dp)) {
                                        if (wide && time.isNotBlank()) Text(time, Modifier.widthIn(min = 52.dp),
                                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                                        if (owner != null) {
                                            Column(Modifier.weight(1f).heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
                                                Text(searchMatchText(row.chapter.title, highlight, colors.primary),
                                                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium,
                                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                val stamp = if (wide || time.isBlank()) "" else "$time  ·  "
                                                Text("${stamp}章内位置 ${row.position + 1L}", color = colors.primary,
                                                    style = MaterialTheme.typography.labelMedium)
                                            }
                                        } else {
                                            val size = if (wide) 64.dp else 50.dp
                                            NovelCover(book, Modifier.size(size, size * 1.5f).mangaCoverCard(8.dp, 4.dp), miniature = true)
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(searchMatchText(book.title, highlight, colors.primary),
                                                    style = if (wide) browseTitleStyle(16.sp, 22.sp) else browseTitleStyle(14.sp, 19.sp),
                                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Text(searchMatchText(row.chapter.title, highlight, colors.primary),
                                                    color = if (highlight.isBlank()) colors.primary else colors.onSurface,
                                                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Text(listOf("章内位置 ${row.position + 1L}", sourceLabel(book.sourceId), if (wide) book.author else time)
                                                    .filter(String::isNotBlank).joinToString(" · "),
                                                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                                                    maxLines = if (stackActions) 2 else 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                    val tools: @Composable () -> Unit = {
                                        if (view == HistoryView.RECENT && point != null) {
                                            if (selectedBook == null) MotionIconButton(inspect, Modifier.size(44.dp),
                                                enabled = active, tooltip = "查看本书章节记录和书签") {
                                                Icon(Icons.Outlined.History, "查看本书章节记录和书签", Modifier.size(19.dp))
                                            } else if (resumable) MotionIconButton({ onResume(point) },
                                                Modifier.size(44.dp), enabled = active, tooltip = "继续阅读") {
                                                Icon(Icons.Outlined.AutoStories, "继续阅读", Modifier.size(19.dp))
                                            }
                                            menu()
                                        } else if (owner == null) DirectoryButton(book, active, onOpen)
                                        if (bookmark != null) MotionIconButton({ onRemoveBookmark(bookmark) }, Modifier.size(44.dp),
                                            enabled = active, tooltip = "移除书签") {
                                            Icon(Icons.Outlined.DeleteOutline, "移除书签", Modifier.size(19.dp), tint = colors.onSurfaceVariant)
                                        }
                                    }
                                    if (stackActions) Column { tools() } else tools()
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

@Composable
private fun DirectoryButton(book: NovelBook, active: Boolean, onOpen: (NovelBook) -> Unit) {
    MotionIconButton({ onOpen(book) }, Modifier.size(44.dp), enabled = active, tooltip = "查看作品目录") {
        Icon(Icons.AutoMirrored.Outlined.MenuBook, "查看作品目录", Modifier.size(19.dp))
    }
}

/** Capture the exact deletion scope on menu opening, never during a lazy row bind
 * or after a sync changed what this menu was opened for. */
@Composable
private fun HistoryTimeline.RecordCommands(
    point: NovelCheckpoint?, resumable: Boolean, inspect: () -> Unit,
    content: @Composable (manage: (() -> Unit)?, menu: @Composable () -> Unit) -> Unit,
) {
    if (point == null) {
        content(null, {})
        return
    }
    val context = LocalMangaContext.current
    val desktop = platformKind == PlatformKind.DESKTOP
    var captured by remember(point, active, library.restoreEpoch) { mutableStateOf<NovelHistorySelection?>(null) }
    var anchored by remember(point, active, library.restoreEpoch) { mutableStateOf(false) }
    fun capture(trigger: Boolean) {
        if (!active) return
        captured = NovelHistorySelection(point, library.chapterProgress.filter { point.book.ownsHistoryRecord(it.book) },
            library.restoreEpoch, library.positionRevisions)
        anchored = trigger
    }
    val target = captured
    val actions: List<ActionMenuEntry> = if (!desktop && (!active || target == null)) emptyList() else buildList {
        if (resumable) add(ActionMenuEntry("继续阅读", icon = Icons.Outlined.AutoStories) { onResume(point) })
        add(ActionMenuEntry("查看作品目录", icon = Icons.AutoMirrored.Outlined.MenuBook) { onOpen(point.book) })
        add(ActionMenuEntry("章节记录和书签", icon = Icons.Outlined.History, onClick = inspect))
        if (point.book.title.isNotBlank()) add(ActionMenuEntry("复制书名", icon = Icons.Outlined.ContentCopy) {
            copyMediaName(context, point.book.title, "书名")
        })
        if (target != null) add(ActionMenuEntry("删除本书阅读历史", icon = Icons.Outlined.DeleteOutline,
            destructive = true) { onRemove(target) })
    }
    val dismiss = {
        anchored = false
        captured = null
    }
    DesktopContextMenuArea(if (desktop) actions else emptyList(), backdrop, enabled = active && !anchored,
        onMenuOpened = { capture(false) }, onMenuPresenceChange = { if (!it && !anchored) captured = null }) {
        content({ capture(true) }) {
            val trigger = remember(point) { FocusRequester() }
            Box(Modifier.focusRequester(trigger)) {
                MotionIconButton({ if (anchored) dismiss() else capture(true) },
                    Modifier.size(44.dp), enabled = active, tooltip = "更多阅读操作") {
                    Icon(Icons.Outlined.MoreHoriz, "更多阅读操作", Modifier.size(19.dp))
                }
                NovelActionMenu(trigger, anchored, active, actions, onDismiss = dismiss, backdrop = backdrop)
            }
        }
    }
}
