package dev.mangaflow.ui

import dev.mangaflow.typography.MangaFontScene

import kotlinx.coroutines.IO

import dev.mangaflow.ui.platform.*

import androidx.compose.foundation.clickable
import dev.mangaflow.ui.motion.motionPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.platform.*
import dev.mangaflow.platform.storage.applicationContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
)

/** The shelf and recent-reading sheet hide the exact row until undo or commit. */
internal class ReadingHistoryRemoval(
    private val snackbar: SnackbarHostState,
    private val scope: CoroutineScope,
    private val feedback: FeelFeedback,
) {
    var pending by mutableStateOf(emptySet<String>())
        private set

    fun request(id: String, commit: (String) -> Unit) {
        if (id in pending) return
        pending += id
        snackbar.currentSnackbarData?.dismiss()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var undone = false
            try {
                undone = snackbar.showSnackbar("已移除阅读记录", actionLabel = "撤销", withDismissAction = true,
                    duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
                if (undone) feedback.perform(FeelEvent.Undo)
            } finally {
                try {
                    if (!undone) commit(id)
                } finally {
                    pending -= id
                }
            }
        }
    }
}

@Composable
internal fun rememberHistoryRemoval(snackbar: SnackbarHostState): ReadingHistoryRemoval {
    val scope = rememberCoroutineScope()
    val feedback = rememberFeelFeedback()
    return remember(snackbar, scope, feedback) { ReadingHistoryRemoval(snackbar, scope, feedback) }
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
    onDismiss: () -> Unit, onContinue: (ReadingProgress) -> Unit) {
    var picked by remember(manga.sourceId, manga.id) { mutableStateOf<ReadingProgress?>(null) }
    MotionBottomSheet(onDismissRequest = {
        val target = picked
        picked = null
        onDismiss()
        if (target != null) onContinue(target)
    }, containerColor = MaterialTheme.colorScheme.background) { dismiss ->
        ChapterHistoryContent(manga, library, onContinue = { record ->
            if (picked == null && record.manga.sourceId == manga.sourceId && record.manga.id == manga.id) {
                picked = record
                dismiss()
            }
        })
    }
}

@Composable
internal fun ChapterHistoryContent(manga: Manga, library: LibraryStore,
    onContinue: (ReadingProgress) -> Unit, onBack: (() -> Unit)? = null, embedded: Boolean = false,
    onClose: (() -> Unit)? = null, preserveScrollWhileLoading: Boolean = false,
    chapterPosition: LazyListState? = null, lead: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current.applicationContext
    val revision by library.chapterHistoryRevision.collectAsStateWithLifecycle()
    var records by remember(manga.id) { mutableStateOf<List<ChapterHistoryRow>?>(null) }
    var failed by remember(manga.id) { mutableStateOf(false) }
    var retry by remember(manga.id) { mutableStateOf(0) }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val repeatedTitles = remember(records) {
        records.orEmpty().groupingBy { it.progress.chapterTitle }.eachCount().filterValues { it > 1 }.keys
    }
    LaunchedEffect(manga.id, revision, retry) {
        failed = false
        try {
            records = withContext(Dispatchers.IO) {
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
                library.chapterHistoryFor(manga).map { record ->
                    val title = record.chapterTitle.takeUnless { it.isBlank() || it == "正在阅读" }
                        ?: titles[record.chapterId].orEmpty().takeUnless { it == "正在阅读" }.orEmpty()
                    val source = identities[record.chapterId] ?: historyChapterSource(manga, record.chapterId)
                    ChapterHistoryRow(record.copy(chapterTitle = title), source,
                        source?.sourceId?.let { sources[it] ?: sourceDisplayName(it) } ?: "来源未确认")
                }.sortedWith(compareByDescending<ChapterHistoryRow> { it.progress.updatedAt }
                    .thenByDescending { order[it.progress.chapterId] ?: -1 }.thenBy { it.progress.chapterTitle })
                    // Keep the latest exact-source position without rewriting any original cursor.
                    .distinctBy { it.source ?: it.progress.chapterId }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(start = if (embedded) 0.dp else if (onBack == null) 16.dp else 8.dp,
            end = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) MotionIconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回最近阅读", Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("章节记录", style = if (embedded) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
                    color = if (embedded) MaterialTheme.colorScheme.onSurface else secondary)
                if (!embedded) Text(manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                    style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            records?.let { Text(it.size.toString(), color = secondary, style = mangaMetricValueStyle(),
                modifier = Modifier.padding(start = 8.dp)) }
            if (onClose != null) MotionIconButton(onClick = onClose, modifier = Modifier.size(44.dp), tooltip = "关闭最近阅读") {
                Icon(Icons.Outlined.Close, "关闭最近阅读", Modifier.size(18.dp))
            }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        if (lead == null) header()
        val rememberedList = chapterPosition ?: androidx.compose.runtime.key(manga.id) { rememberLazyListState() }
        // A loading, failed or empty panel must not clamp the retained chapter position.
        val placeholder = if (chapterPosition != null) records.isNullOrEmpty()
            else preserveScrollWhileLoading && records == null
        val list = if (placeholder) remember(manga.id) { LazyListState() } else rememberedList
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        val table = fitsDesktopIndex(maxWidth, 530.dp)
        LazyColumn(Modifier.fillMaxWidth().then(if (embedded) Modifier else Modifier.heightIn(max = 480.dp).navigationBarsPadding()),
            state = list, contentPadding = PaddingValues(start = if (embedded) 0.dp else 16.dp, end = 16.dp, bottom = 16.dp)) {
            if (lead != null) item(key = "selected-work") {
                lead()
                Spacer(Modifier.height(8.dp))
                header()
            }
            if (failed) item(key = "retry") {
                if (platformKind == PlatformKind.DESKTOP) CatalogueState("章节记录暂未读取",
                    if (records.isNullOrEmpty()) "可以重新读取本机保存的章节位置。" else "仍可打开下面已经载入的章节。") {
                    TextButton(onClick = { retry++ }) { Text("重新读取") }
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("章节记录暂未读取", fontSize = 13.sp, color = secondary, modifier = Modifier.weight(1f))
                    TextButton(onClick = { retry++ }) { Text("重试") }
                }
            } else if (records == null) item(key = "loading") {
                CircularProgressIndicator(Modifier.padding(vertical = 16.dp).size(20.dp), strokeWidth = 1.5.dp)
            } else if (records.orEmpty().isEmpty()) item(key = "empty") {
                if (platformKind == PlatformKind.DESKTOP) CatalogueState("还没有章节记录",
                    "阅读本作后，这里会保留各章上次看到的页码。")
                else Text("还没有章节记录", Modifier.padding(vertical = 24.dp), color = secondary, fontSize = 13.sp)
            }
            if (table && !records.isNullOrEmpty()) item(key = "history-columns") {
                ChapterRecordColumns(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    chapter = { DesktopIndexNote("章节与来源") }, pages = { DesktopIndexNote("阅读位置") },
                    date = { DesktopIndexNote("上次阅读") })
            }
            items(records.orEmpty(), key = { it.progress.chapterId }) { row ->
                val progress = row.progress
                val interaction = remember(progress.chapterId) { MutableInteractionSource() }
                val pageLabel = if (progress.pageCount > 0) "${progress.pageIndex + 1}/${progress.pageCount} 页"
                    else "第 ${progress.pageIndex + 1} 页"
                val click = Modifier.fillMaxWidth().clickable(role = Role.Button,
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
                    date = { Text(mangaNumberText(historyTime(progress.updatedAt)), color = secondary,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                else Row(click, verticalAlignment = Alignment.CenterVertically) {
                    ChapterReadMark(progress, size = 18.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(progress.chapterTitle.ifBlank { "已保存的章节" }, fontSize = 16.sp, lineHeight = 21.sp,
                            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sourceLabel = if (progress.chapterTitle in repeatedTitles) row.sourceName + " · " else ""
                        Text(mangaNumberText("$sourceLabel$pageLabel · ${historyTime(progress.updatedAt)}"),
                            fontSize = 12.sp, lineHeight = 16.sp, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

private fun historyTime(time: Long): String {
    if (time <= 0L) return "早期记录"
    val format = if (localDateAt(time).year == localToday().year) "MM-dd HH:mm" else "yyyy-MM-dd"
    return formatInstantMillis(time, format)
}
