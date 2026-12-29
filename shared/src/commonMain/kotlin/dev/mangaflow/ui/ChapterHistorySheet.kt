package dev.mangaflow.ui

import dev.mangaflow.typography.MangaFontScene

import kotlinx.coroutines.IO

import dev.mangaflow.ui.platform.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.motionFocusVisible
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import dev.mangaflow.ui.motion.MotionBusyIndicator as CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import dev.mangaflow.ui.motion.MotionTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.platform.*
import dev.mangaflow.platform.storage.applicationContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.Manga
import dev.mangaflow.data.SourceChapterRef
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.storage.DownloadStore.Companion.LOCAL_SOURCE_URL
import dev.mangaflow.storage.LibraryStore
import dev.mangaflow.storage.ReaderCatalogStore
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.FeelFeedback
import dev.mangaflow.ui.motion.rememberFeelFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ChapterHistoryRow(
    val progress: ReadingProgress,
    val source: SourceChapterRef?,
    val sourceName: String,
) {
    // A missing page count cannot establish whether the last page was reached.
    val beforeLastPage: Boolean
        get() = (progress.remainingChapterPages() ?: 0) > 0
}

private class ChapterHistorySnapshot(val rows: List<ChapterHistoryRow>) {
    val repeatedTitles = rows.groupingBy { it.progress.chapterTitle }.eachCount().filterValues { it > 1 }.keys
    val unfinishedCount = rows.count { it.beforeLastPage }
}

/** The shelf and recent-reading sheet hide the exact row until undo or commit. */
internal class ReadingHistoryRemoval(
    private val library: LibraryStore,
    private val snackbar: SnackbarHostState,
    private val scope: CoroutineScope,
    private val feedback: FeelFeedback,
) {
    var pending by mutableStateOf(emptyMap<String, ReadingProgress>())
        private set

    private fun changed() {
        scope.launch { snackbar.showSnackbar("阅读记录已更新，已保留最新进度") }
    }

    fun request(record: ReadingProgress, commit: (LibraryStore.HistoryRemoval) -> Boolean) {
        val id = record.manga.id
        if (id in pending) return
        val removal = library.prepareHistoryRemoval(record) ?: return changed()
        pending += id to record
        snackbar.currentSnackbarData?.dismiss()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var undone = false
            try {
                undone = snackbar.showSnackbar("已移除阅读记录", actionLabel = "撤销", withDismissAction = true,
                    duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
                if (undone) feedback.perform(FeelEvent.Undo)
            } finally {
                try {
                    if (!undone && !commit(removal)) changed()
                } finally {
                    library.cancelHistoryRemoval(removal)
                    pending -= id
                }
            }
        }
    }
}

@Composable
internal fun rememberHistoryRemoval(library: LibraryStore, snackbar: SnackbarHostState): ReadingHistoryRemoval {
    val scope = rememberCoroutineScope()
    val feedback = rememberFeelFeedback()
    return remember(library, snackbar, scope, feedback) { ReadingHistoryRemoval(library, snackbar, scope, feedback) }
}

/** Exact native identity only: titles and page counts never establish equivalent records. */
private fun historyChapterSource(manga: Manga, chapterId: String): SourceChapterRef? = runCatching {
    when {
        SourceKeys.isEncoded(chapterId) -> SourceKeys.decodeChapter(manga.id, chapterId)
        manga.sourceUrl == LOCAL_SOURCE_URL -> SourceChapterRef("local", manga.id, chapterId)
        SourceKeys.isEncoded(manga.id) -> SourceKeys.decodeChapter(manga.id, chapterId)
        else -> SourceChapterRef(manga.sourceId, manga.sourceMangaId.ifBlank { manga.id }, chapterId)
    }
}.getOrNull()

/** The existing sheet/list language, backed solely by local chapter positions and cached titles. */
@Composable
internal fun ChapterHistorySheet(manga: Manga, library: LibraryStore,
    onDismiss: () -> Unit, onContinue: (ReadingProgress) -> Unit,
    chapterPosition: LazyListState? = null) {
    var picked by remember(manga.sourceId, manga.id) { mutableStateOf<ReadingProgress?>(null) }
    MotionBottomSheet(onDismissRequest = {
        val target = picked
        picked = null
        onDismiss()
        if (target != null) onContinue(target)
    }, containerColor = MaterialTheme.colorScheme.background) { dismiss ->
        ChapterHistoryContent(manga, library, active = picked == null, chapterPosition = chapterPosition, onContinue = { record ->
            if (picked == null && record.manga.sourceId == manga.sourceId && record.manga.id == manga.id) {
                picked = record
                dismiss()
            }
        })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChapterHistoryContent(manga: Manga, library: LibraryStore,
    onContinue: (ReadingProgress) -> Unit, onBack: (() -> Unit)? = null, embedded: Boolean = false,
    onClose: (() -> Unit)? = null, chapterPosition: LazyListState? = null,
    active: Boolean, lead: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current.applicationContext
    val revision by library.chapterHistoryRevision.collectAsStateWithLifecycle()
    var snapshot by remember(manga.sourceId, manga.id) { mutableStateOf<ChapterHistorySnapshot?>(null) }
    val records = snapshot?.rows
    var failed by remember(manga.sourceId, manga.id) { mutableStateOf(false) }
    var retry by remember(manga.sourceId, manga.id) { mutableStateOf(0) }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val repeatedTitles = snapshot?.repeatedTitles.orEmpty()
    val currentYear = localToday().year
    LaunchedEffect(manga.sourceId, manga.id, revision, retry) {
        failed = false
        try {
            snapshot = withContext(Dispatchers.IO) {
                val chapters = ReaderCatalogStore(context).read(manga.id)?.chapters.orEmpty()
                val titles = buildMap {
                    chapters.forEach { chapter ->
                        put(chapter.id, chapter.title)
                        chapter.variants.forEach { put(it.storageId, it.title) }
                    }
                }
                val order = buildMap {
                    chapters.forEach { chapter ->
                        put(chapter.id, chapter.index)
                        chapter.variants.forEach { put(it.storageId, chapter.index) }
                    }
                }
                val sources = buildMap {
                    put(manga.sourceId, manga.sourceName.ifBlank { sourceDisplayName(manga.sourceId) })
                    chapters.forEach { chapter -> chapter.variants.forEach { variant ->
                        if (variant.sourceName.isNotBlank()) put(variant.sourceId, variant.sourceName)
                    } }
                }
                val identities = buildMap<String, SourceChapterRef> {
                    chapters.forEach { chapter -> chapter.variants.forEach { variant ->
                        put(variant.storageId, SourceChapterRef(variant.sourceId, variant.mangaId, variant.chapterId))
                    } }
                }
                val loaded = library.chapterHistoryFor(manga).map { record ->
                    val title = record.chapterTitle.takeUnless { it.isBlank() || it == "正在阅读" }
                        ?: titles[record.chapterId].orEmpty().takeUnless { it == "正在阅读" }.orEmpty()
                    val source = identities[record.chapterId] ?: historyChapterSource(manga, record.chapterId)
                    ChapterHistoryRow(record.copy(chapterTitle = title), source,
                        source?.sourceId?.let { sources[it] ?: sourceDisplayName(it) } ?: "来源未确认")
                }.sortedWith(compareByDescending<ChapterHistoryRow> { it.progress.updatedAt }
                    .thenByDescending { order[it.progress.chapterId] ?: -1 }.thenBy { it.progress.chapterTitle })
                    // Keep the latest exact-source position without rewriting any original cursor.
                    .distinctBy { it.source ?: it.progress.chapterId }
                ChapterHistorySnapshot(loaded)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    val keyboard = LocalSoftwareKeyboardController.current
    // Null closes the field. An empty string keeps it open without indexing the history.
    var query by rememberSaveable(manga.sourceId, manga.id) { mutableStateOf<String?>(null) }
    var focusRequest by rememberSaveable(manga.sourceId, manga.id) { mutableIntStateOf(0) }
    val finding = query != null
    val search = query.orEmpty().trim()
    val rows = records.orEmpty()
    val unfinishedCount = snapshot?.unfinishedCount ?: 0
    val canNarrow = unfinishedCount > 0 && rows.size > 1
    var view by rememberSaveable(manga.sourceId, manga.id) { mutableIntStateOf(0) }
    val narrowed = finding && canNarrow && view != 0
    val matches = if (search.isEmpty()) rows else {
        val chapters = remember(rows) {
            rows.mapIndexed { index, row ->
                Chapter(row.progress.chapterId, row.progress.chapterTitle, index, row.sourceName)
            }
        }
        val matches = rememberMatchingChapters(chapters, search)
        remember(rows, matches) { matches?.map { rows[it.index] } }
    }
    val visible = if (narrowed) remember(matches, view) {
        val unfinished = matches?.filter { it.beforeLastPage }
        if (view == 2) unfinished?.sortedBy { it.progress.remainingChapterPages() } else unfinished
    } else matches
    fun closeFind() {
        keyboard?.hide()
        view = 0
        query = null
    }
    fun openFind() {
        if (query == null) query = ""
        focusRequest++
    }
    // A split history view already owns Ctrl+F for its book index.
    val shortcut = desktop && !embedded && rows.size >= 2
    val keys = if (!shortcut) Modifier else Modifier.onPreviewKeyEvent { event ->
        if (active && event.key == Key.F && event.isCtrlPressed && !event.isAltPressed &&
            !event.isMetaPressed && !event.isShiftPressed) {
            if (event.type == KeyEventType.KeyUp) openFind()
            true
        } else false
    }
    SearchLayerBackHandler(active && finding, ::closeFind)
    val header: @Composable () -> Unit = {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = if (embedded) 0.dp else if (onBack == null) 16.dp else 8.dp,
            end = 16.dp, bottom = 8.dp)) {
            val icons = 1 + (if (onBack != null) 1 else 0) + (if (onClose != null) 1 else 0)
            val stacked = canNarrow && maxWidth < 48.dp * icons + 238.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val unfinishedAction: @Composable () -> Unit = {
                TextButton(onClick = {
                    focusRequest = 0
                    view = 1
                    query = ""
                    keyboard?.hide()
                }, enabled = active, modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    MotionSwap(unfinishedCount, scaleContent = false) { count ->
                        Text(mangaNumberText("未到末页 $count"), style = MaterialTheme.typography.labelMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) MotionIconButton(onClick = onBack, enabled = active, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回最近阅读", Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (records == null) "章节记录" else "章节记录 · ${records.size}", style = if (embedded) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
                            color = if (embedded) MaterialTheme.colorScheme.onSurface else secondary)
                        if (!embedded) Text(manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                            style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (canNarrow && !stacked) unfinishedAction()
                    if (rows.size >= 2) MotionIconButton(onClick = ::openFind, enabled = active,
                        modifier = Modifier.size(48.dp),
                        tooltip = if (shortcut) "查找或筛选章节记录 · Ctrl+F" else "查找或筛选章节记录") {
                        Icon(Icons.Outlined.Search, "查找或筛选章节记录", Modifier.size(18.dp))
                    }
                    if (onClose != null) MotionIconButton(onClick = onClose, enabled = active, modifier = Modifier.size(48.dp), tooltip = "关闭最近阅读") {
                        Icon(Icons.Outlined.Close, "关闭最近阅读", Modifier.size(18.dp))
                    }
                }
                if (stacked && desktop) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    unfinishedAction()
                }
            }
        }
    }
    // Keep the field at the top of the sheet while a long list narrows to one row.
    var browseHeight by remember(manga.sourceId, manga.id) { mutableIntStateOf(0) }
    val panel = when {
        embedded -> Modifier
        !finding -> Modifier.onSizeChanged { browseHeight = it.height }
        browseHeight > 0 -> Modifier.heightIn(min = with(LocalDensity.current) { browseHeight.toDp() })
        else -> Modifier
    }
    Column(Modifier.fillMaxWidth().then(panel).then(keys).dismissSearchKeyboardOnScroll(active && finding)) {
        if (finding) {
            val single = visible?.singleOrNull()?.progress?.takeIf { desktop && search.isNotEmpty() }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 4.dp)) {
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                // Reserve the counter even while the index is working. Digits must not move the caret.
                val beside = (desktop || !canNarrow) && maxWidth >= 48.dp + 282.dp * scale
                val count = if (visible != null && records != null) "${visible.size} 条" else null
                Row(Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically) {
                    MotionIconButton(onClick = ::closeFind, enabled = active, modifier = Modifier.size(48.dp),
                        tooltip = "返回章节记录") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回章节记录", Modifier.size(20.dp))
                    }
                    ChapterSearchField(query.orEmpty(), { query = it }, focusRequest, active,
                        Modifier.weight(1f).semantics { if (!beside && count != null) stateDescription = count },
                        onOpenMatch = single?.let { progress -> { onContinue(progress) } },
                        openMatchKey = single, showKeyboardOnOpen = !desktop, acceptNumpadEnter = desktop,
                        showFindShortcut = shortcut,
                        placeholder = "章名、来源或 12-20")
                    if (!desktop && canNarrow) ChoiceMenu(listOf("全部记录", "未到末页", "余页最少"),
                        view, { view = it }, active, Modifier.widthIn(max = 108.dp))
                    if (beside) Box(Modifier.width(76.dp * scale), contentAlignment = Alignment.CenterEnd) {
                        if (count != null) Text(mangaNumberText(count), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = secondary, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
            if (desktop && canNarrow) CollectionTabs(listOf("全部记录", "未到末页", "余页最少"), view, { view = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = if (embedded) 0.dp else 12.dp, vertical = 4.dp),
                enabled = active)
        } else if (lead == null) header()
        val rememberedList = chapterPosition ?: key(manga.sourceId, manga.id) { rememberLazyListState() }
        // A loading, failed or empty panel must not clamp the retained chapter position.
        val position = if (finding) key(manga.sourceId, manga.id, search) {
            val positions = List(3) { index -> key(index) { rememberLazyListState() } }
            positions[if (narrowed) view else 0]
        } else rememberedList
        val list = if (records == null || visible == null || chapterPosition != null && rows.isEmpty()) {
            remember(manga.sourceId, manga.id) { LazyListState() }
        } else position
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        val table = fitsDesktopIndex(maxWidth, 530.dp)
        LazyColumn(Modifier.fillMaxWidth().then(if (embedded) Modifier else Modifier.heightIn(max = 480.dp).navigationBarsPadding()),
            state = list, contentPadding = PaddingValues(start = if (embedded) 0.dp else 16.dp, end = 16.dp, bottom = 16.dp)) {
            if (!finding && lead != null) item(key = "selected-work") {
                lead()
                Spacer(Modifier.height(8.dp))
                header()
            }
            if (failed) item(key = "retry") {
                if (platformKind == PlatformKind.DESKTOP) CatalogueState("章节记录暂未读取",
                    if (records.isNullOrEmpty()) "可以重新读取本机保存的章节位置。" else "仍可打开下面已经载入的章节。") {
                    TextButton(onClick = { retry++ }, enabled = active) { Text("重新读取") }
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("章节记录暂未读取", fontSize = 13.sp, color = secondary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { retry++ }, enabled = active) { Text("重试") }
                }
            } else if (records == null || visible == null) item(key = "loading") {
                CircularProgressIndicator(Modifier.padding(vertical = 16.dp).size(20.dp), strokeWidth = 1.5.dp)
            } else if (records.orEmpty().isEmpty()) item(key = "empty") {
                if (platformKind == PlatformKind.DESKTOP) CatalogueState("还没有章节记录",
                    "阅读本作后，这里会保留各章上次看到的页码。")
                else Text("还没有章节记录", Modifier.padding(vertical = 24.dp), color = secondary, fontSize = 13.sp)
            }
            if (rows.isNotEmpty() && visible != null && visible.isEmpty()) item(key = "no-match") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("本书的阅读记录中没有匹配项", Modifier.weight(1f).padding(vertical = 16.dp),
                        color = secondary, style = MaterialTheme.typography.bodyMedium)
                    if (narrowed && !matches.isNullOrEmpty()) {
                        TextButton(onClick = { view = 0 }, enabled = active) { Text("查看全部匹配") }
                    } else TextButton(onClick = { query = "" }, enabled = active) { Text("清除搜索") }
                }
            }
            if (table && !visible.isNullOrEmpty()) item(key = "history-columns") {
                ChapterRecordColumns(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    chapter = { DesktopIndexNote("章节与来源") }, pages = { DesktopIndexNote("阅读位置") },
                    date = { DesktopIndexNote("上次阅读") })
            }
            items(visible.orEmpty(), key = { it.progress.chapterId }) { row ->
                val progress = row.progress
                val interaction = remember(progress.chapterId) { MutableInteractionSource() }
                val focused = motionFocusVisible(interaction.collectIsFocusedAsState().value)
                val page = detailReadingPage(progress)?.let { "$it/${progress.pageCount} 页" }
                    ?: "第 ${progress.pageIndex.coerceAtLeast(0).toLong() + 1} 页"
                val remaining = progress.remainingChapterPages()
                val pageLabel = if (narrowed && remaining != null) "$page · 余 $remaining 页" else page
                val whenRead = remember(progress.updatedAt, currentYear) { historyTime(progress.updatedAt, currentYear) }
                val click = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .then(if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(9.dp))
                        else Modifier)
                    .clickable(enabled = active, role = Role.Button,
                        interactionSource = interaction, indication = null,
                        onClickLabel = "从保存的位置继续阅读", onClick = { onContinue(progress) })
                    .motionPress(interaction, pressedScale = if (table) .997f else .985f)
                    .padding(vertical = 11.dp)
                if (table) ChapterRecordColumns(click, chapter = {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChapterReadMark(progress, size = 18.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(progress.chapterTitle.ifBlank { "已保存的章节" }, style = MaterialTheme.typography.titleSmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            DesktopIndexNote(row.sourceName)
                        }
                    }
                }, pages = { Text(mangaNumberText(pageLabel), style = mangaMetricValueStyle()) },
                    date = { Text(mangaNumberText(whenRead), color = secondary,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                else Row(click, verticalAlignment = Alignment.CenterVertically) {
                    ChapterReadMark(progress, size = 18.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(progress.chapterTitle.ifBlank { "已保存的章节" }, fontSize = 16.sp, lineHeight = 21.sp,
                            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(mangaNumberText(pageLabel), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary)
                            if (finding || progress.chapterTitle in repeatedTitles)
                                Text(row.sourceName, style = MaterialTheme.typography.labelMedium, color = secondary,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(mangaNumberText(whenRead), style = MaterialTheme.typography.labelMedium, color = secondary)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(17.dp), tint = secondary)
                }
            }
        }
        if (platformKind == PlatformKind.DESKTOP) DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun ChapterRecordColumns(modifier: Modifier, chapter: @Composable () -> Unit,
    pages: @Composable () -> Unit, date: @Composable () -> Unit) {
    Row(modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(.50f)) { chapter() }
        Box(Modifier.weight(.21f)) { pages() }
        Box(Modifier.weight(.29f)) { date() }
    }
}

private fun historyTime(time: Long, currentYear: Int): String {
    if (time <= 0L) return "早期记录"
    val format = if (localDateAt(time).year == currentYear) "MM-dd HH:mm" else "yyyy-MM-dd"
    return formatInstantMillis(time, format)
}
