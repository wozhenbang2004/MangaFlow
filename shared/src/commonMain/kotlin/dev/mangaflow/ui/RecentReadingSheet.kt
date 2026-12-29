package dev.mangaflow.ui

import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.LibraryStore
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.formatUiDate
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

internal fun ReadingProgress.historyBookKey() = manga.sourceId + ":" + manga.id

@Composable
internal fun rememberHistoryMatches(records: List<ReadingProgress>, terms: List<String>): List<ReadingProgress>? {
    if (terms.isEmpty()) return records
    return rememberReadingMatches(records, terms, keepPrevious = false) {
        val caption = it.continueChapterCaption()
        val indexed = if (caption != it.chapterTitle) "${it.chapterTitle}\n$caption" else it.chapterTitle
        it.manga.readingSearchText(indexed)
    }
}

internal fun readingHistoryByDay(history: List<ReadingProgress>): Map<LocalDate?, List<ReadingProgress>> {
    val zone = TimeZone.currentSystemDefault()
    return history.groupBy {
        if (it.updatedAt > 0L) Instant.fromEpochMilliseconds(it.updatedAt).toLocalDateTime(zone).date else null
    }
}

internal fun readingHistoryDay(date: LocalDate?, today: LocalDate): String = when {
    date == null -> "早期记录"
    date == today -> "今天"
    date == today.minusDays(1) -> "昨天"
    date.year != today.year -> formatUiDate(date, "yyyy/M/d")
    else -> "${date.monthNumber}月${date.dayOfMonth}日"
}

/** Retain a few chapter viewports, never book data or search results. Only committed panes enter the cache. */
internal class HistoryChapterPositions {
    private val positions = linkedMapOf<Pair<String, String>, LazyListState>()

    @Composable
    fun forBook(manga: Manga): LazyListState {
        val key = remember(manga.sourceId, manga.id) { manga.sourceId to manga.id }
        val position = remember(this, key) { positions[key] ?: LazyListState() }
        SideEffect {
            positions.remove(key)
            positions[key] = position
            if (positions.size > Capacity) positions.remove(positions.keys.first())
        }
        return position
    }

    companion object {
        private const val Capacity = 6
        // Save only the book identity and scroll coordinates across a trip to the reader.
        val saver = listSaver<HistoryChapterPositions, Any>(
            save = { cache -> cache.positions.entries.flatMap { (book, state) ->
                listOf(book.first, book.second, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
            } },
            restore = { saved -> HistoryChapterPositions().apply {
                saved.chunked(4).takeLast(Capacity).forEach { fields ->
                    if (fields.size == 4) {
                        val book = (fields[0] as String) to (fields[1] as String)
                        positions[book] = LazyListState(fields[2] as Int, fields[3] as Int)
                    }
                }
            } },
        )
    }
}

@Composable
internal fun rememberHistoryChapterPositions(library: LibraryStore, vararg scope: Any?): HistoryChapterPositions =
    rememberSaveable(library, *scope, saver = HistoryChapterPositions.saver) { HistoryChapterPositions() }

// AnimatedContent keeps the leaving work and its own list together until the exit completes.
private data class RecentChapterPane(val work: Manga, val position: LazyListState)

@Composable
internal fun RecentReadingSheet(
    history: List<ReadingProgress>, repository: MangaRepository, library: LibraryStore,
    onDismiss: () -> Unit, onContinue: (ReadingProgress) -> Unit, onRemoveHistory: (LibraryStore.HistoryRemoval) -> Boolean,
    backdrop: HazeState? = null, ordinaryCovers: Boolean, initialBook: String? = null,
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val chapterPositions = rememberHistoryChapterPositions(library)
    val snackbar = remember { SnackbarHostState() }
    val removals = rememberHistoryRemoval(library, snackbar)
    val records = remember(history, removals.pending) { history.filterNot { removals.pending[it.manga.id] == it } }
    val localBooks by library.favorites.collectAsStateWithLifecycle()
    val savedKeys = remember(localBooks) { localBooks.mapTo(hashSetOf()) { it.sourceId to it.id } }
    val slices = rememberReadingRanges(records, savedKeys)
    var range by rememberSaveable { mutableIntStateOf(0) }
    // Keep the active slice under the pointer when its last row is removed; Undo may refill it.
    val hasRanges = range != 0 || slices.useful
    val appliedRange = if (hasRanges) range else 0
    val scoped = slices.rows[appliedRange]
    val selectedKeys = List(ReadingRange.entries.size) { index ->
        key(index) { rememberSaveable { mutableStateOf(initialBook.takeIf { index == 0 }) } }
    }
    var selection by selectedKeys[appliedRange]
    var showChapters by rememberSaveable { mutableStateOf(initialBook != null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var focusHeader by remember { mutableStateOf(false) }
    var resumeAfterClose by remember { mutableStateOf<ReadingProgress?>(null) }
    var browseHeightPx by remember { mutableIntStateOf(0) }
    val positions = List(ReadingRange.entries.size) { index -> key(index) { rememberLazyListState() } }
    val terms = remember(query) { readingTerms(query) }
    val results = if (searching) rememberHistoryMatches(scoped, terms) else scoped
    val matches = results.orEmpty()
    val position = if (terms.isEmpty()) positions[appliedRange] else key(terms, appliedRange) { rememberLazyListState() }
    fun openSearch() { searching = true; focusHeader = true }
    MotionBottomSheet(onDismissRequest = {
        val target = resumeAfterClose
        resumeAfterClose = null
        onDismiss()
        if (target != null && records.any { it.historyBookKey() == target.historyBookKey() } &&
            library.progressFor(target.manga.id)?.manga?.sourceId == target.manga.sourceId) onContinue(target)
    }, containerColor = MaterialTheme.colorScheme.background, backdrop = backdrop, desktopWidth = 930.dp) { dismiss ->
        val keyboard = LocalSoftwareKeyboardController.current
        fun closeSearch() {
            searching = false
            focusHeader = desktop
            query = ""
            keyboard?.hide()
        }
        val resume: (ReadingProgress) -> Unit = { record ->
            if (resumeAfterClose == null) {
                resumeAfterClose = record
                keyboard?.hide()
                dismiss()
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            val density = LocalDensity.current
            val split = desktop && maxWidth >= 630.dp * density.fontScale.coerceAtLeast(1f) &&
                maxHeight >= 340.dp && records.isNotEmpty()
            val selected = remember(matches, selection) { matches.firstOrNull { it.historyBookKey() == selection } }
            val chapter = selected?.takeIf { !split && showChapters }?.manga
            val chapterPane = chapter?.let { work ->
                RecentChapterPane(work, chapterPositions.forBook(work))
            }
            fun stepBack() { if (chapter != null) showChapters = false else closeSearch() }
            SearchLayerBackHandler(resumeAfterClose == null && (chapter != null || searching), ::stepBack)
            val shortcuts = if (desktop) Modifier.onPreviewKeyEvent { event ->
                val plain = !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed
                when {
                    !plain || resumeAfterClose != null -> false
                    event.key == Key.F && event.isCtrlPressed && chapter == null && records.isNotEmpty() -> {
                        if (event.type == KeyEventType.KeyUp) openSearch()
                        true
                    }
                    else -> false
                }
            } else Modifier
            val shell = when {
                split -> Modifier.height(maxHeight.coerceAtMost(568.dp))
                chapter != null -> Modifier
                searching && browseHeightPx > 0 -> Modifier.height(with(density) { browseHeightPx.toDp() }.coerceAtMost(maxHeight))
                !searching -> Modifier.onSizeChanged { browseHeightPx = it.height }
                else -> Modifier
            }
            Column(Modifier.fillMaxWidth().then(shell).then(shortcuts)
                .dismissSearchKeyboardOnScroll(searching && chapter == null && resumeAfterClose == null)) {
                if (chapter == null) RecentReadingHeader(matches.size, records.isNotEmpty(), desktop, searching, query,
                    focusHeader, onFocusHandled = { focusHeader = false },
                    onQuery = { query = it }, onSearch = ::openSearch, onBack = ::closeSearch, onClose = dismiss,
                    rangeMenu = if (hasRanges && platformKind == PlatformKind.ANDROID) ({
                        ReadingRangeMenu(slices, appliedRange, resumeAfterClose == null,
                            Modifier.widthIn(max = 108.dp)) { index ->
                            showChapters = false
                            range = index
                        }
                    }) else null)
                if (chapter == null && hasRanges && platformKind != PlatformKind.ANDROID) {
                    ReadingRangeTabs(slices, appliedRange, resumeAfterClose == null,
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp)) { index ->
                        if (index != appliedRange) {
                            showChapters = false
                            range = index
                        }
                    }
                }
                val select: (String) -> Unit = { selection = it; showChapters = true; keyboard?.hide() }
                val warmCovers = ordinaryCovers && resumeAfterClose == null && !searching && chapter == null
                CompositionLocalProvider(LocalMangaCoverFade provides !ordinaryCovers) {
                    if (results == null) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 76.dp), contentAlignment = Alignment.Center) {
                            if (rememberDelayedBusy(true)) MotionBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    } else if (split && matches.isNotEmpty()) {
                        DesktopReadingHistory(matches, repository, library, position, resumeAfterClose == null, resume,
                            onRemove = { removals.request(it, onRemoveHistory) },
                            modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            selection = selection, onSelect = select, warmCovers = warmCovers,
                            chapterPositions = chapterPositions)
                    } else MotionTabContent(selected = chapterPane, modifier = Modifier.fillMaxWidth(),
                        contentKey = { it?.work?.let { work -> work.sourceId + ":" + work.id } ?: "recent-books" },
                        order = { if (it == null) 0 else 1 },
                        fillContent = false, soft = true) { pane ->
                        if (pane != null) ChapterHistoryContent(pane.work, library, onContinue = resume,
                            onBack = { showChapters = false }, onClose = if (desktop) dismiss else null,
                            active = pane == chapterPane && resumeAfterClose == null, chapterPosition = pane.position)
                        else RecentReadingList(matches, terms.isNotEmpty(), appliedRange, position, repository, warmCovers, resume,
                            onClear = {
                                if (terms.isEmpty()) range = 0 else { query = ""; focusHeader = true }
                            },
                            onSelect = { record -> select(record.historyBookKey()) },
                            onRemove = { removals.request(it, onRemoveHistory) })
                    }
                }
            }
        }
        MangaSnackbarHost(snackbar, Modifier.fillMaxWidth().padding(horizontal = 12.dp))
    }
}

@Composable
private fun RecentReadingHeader(
    count: Int, canSearch: Boolean, desktop: Boolean, searching: Boolean, query: String,
    requestFocus: Boolean, onFocusHandled: () -> Unit,
    onQuery: (String) -> Unit, onSearch: () -> Unit, onBack: () -> Unit, onClose: () -> Unit,
    rangeMenu: (@Composable () -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = if (searching) 4.dp else 16.dp, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (searching) {
            MotionIconButton(onClick = onBack, modifier = Modifier.size(48.dp), tooltip = "返回全部记录") {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回全部记录", Modifier.size(20.dp))
            }
            ReadingQueryField(query, onQuery, if (rangeMenu != null) "查找记录" else "书名、作者或上次读的章节",
                requester, Modifier.weight(1f))
            rangeMenu?.invoke()
        } else {
            Text("最近阅读", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (rangeMenu != null) rangeMenu()
            else if (count > 0) MotionSwap(count, scaleContent = false) { total ->
                Text(mangaNumberText("$total 部"), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant)
            }
            if (canSearch) MotionIconButton(onClick = onSearch, modifier = Modifier.size(48.dp).focusRequester(requester),
                tooltip = if (desktop) "查找阅读记录 · Ctrl+F" else "查找阅读记录") {
                Icon(Icons.Outlined.Search, "查找阅读记录", Modifier.size(20.dp))
            }
        }
        if (desktop && !searching) MotionIconButton(onClick = onClose, modifier = Modifier.size(44.dp), tooltip = "关闭最近阅读") {
            Icon(Icons.Outlined.Close, "关闭最近阅读", Modifier.size(18.dp))
        }
    }
    LaunchedEffect(searching, requestFocus, canSearch) {
        if (requestFocus) {
            if (searching || canSearch) requester.requestFocus()
            if (searching && !desktop) keyboard?.show()
            onFocusHandled()
        }
    }
}

@Composable
private fun RecentReadingList(
    history: List<ReadingProgress>, filtered: Boolean, range: Int, position: LazyListState, repository: MangaRepository,
    warmCovers: Boolean, onContinue: (ReadingProgress) -> Unit, onClear: () -> Unit,
    onSelect: (ReadingProgress) -> Unit, onRemove: (ReadingProgress) -> Unit,
) {
    val today = localToday()
    val groups = remember(history) { readingHistoryByDay(history) }
    HistoryCoverWarmup(groups, repository, warmCovers, position) { "work:" + it.sourceId + ":" + it.id }
    val motion = LocalMotionEnabled.current
    val feedback = rememberFeelFeedback()
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), state = position,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
        if (history.isEmpty()) item(key = "empty") {
            Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (filtered) "没有匹配的阅读记录" else ReadingRange.entries[range].empty,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (filtered || range != 0) MotionTextButton(onClick = onClear, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (filtered) "清除搜索" else "查看全部记录")
                }
            }
        }
        groups.forEach { (date, books) ->
            item(key = "date:$date", contentType = "date") {
                if (platformKind == PlatformKind.ANDROID) PhoneHistoryDate(readingHistoryDay(date, today), books.size)
                else Text(readingHistoryDay(date, today), Modifier.padding(top = 8.dp, bottom = 3.dp).semantics { heading() },
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(books, key = { "work:" + it.historyBookKey() }, contentType = { "book" }) { record ->
                SwipeToRemove(onRemove = { onRemove(record) }, label = "删除阅读记录", transparentBackground = true,
                    modifier = Modifier.animateItem(fadeInSpec = if (motion) tween(MangaMotion.Content) else null,
                        placementSpec = if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else null,
                        fadeOutSpec = if (motion) tween(MangaMotion.Quick) else null)) {
                    val showHistory = {
                        feedback.perform(FeelEvent.Selection)
                        onSelect(record)
                    }
                    if (platformKind == PlatformKind.ANDROID) PhoneReadingRow(record, repository, onContinue, showHistory)
                    else ContinueRow(record, repository, onContinue, onHistory = showHistory, namedHistory = true)
                }
            }
        }
    }
}
