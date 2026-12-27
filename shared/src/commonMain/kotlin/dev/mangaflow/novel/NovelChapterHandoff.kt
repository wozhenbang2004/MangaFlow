package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.mangaflow.ui.FloatingPanel
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Only directory data already held by this reader may appear before the user asks to turn. */
internal class NovelAdjacentChapter(
    val title: String, val detail: String, val canListen: Boolean, val open: (Boolean) -> Unit,
) {
    val description get() = listOf(title, detail).filter { it.isNotBlank() }.joinToString(" · ")
}

/** A choice belongs to one open directory. The reader never loads other
 * volumes to populate this list, or treats a title as an address. */
internal class NovelChapterChoice(
    val index: Int, val chapter: NovelChapter, val point: NovelCheckpoint?, val revision: Long?,
    val blocked: String?, val archive: NovelDownload?,
)

internal class NovelReaderChapters(
    val volume: String, val current: Int, val offline: Boolean, private val book: NovelBook,
    private val volumeId: String, private val chapters: List<NovelChapter>,
    private val snapshot: () -> NovelLibraryState, val open: (NovelChapterChoice) -> Boolean,
) {
    // The snapshot includes queued checkpoints. Build only on opening the
    // inspector, and retain no library-wide map while reading or listening.
    suspend fun read(): List<NovelChapterChoice> = withContext(Dispatchers.Default) {
        val library = snapshot()
        val owner = book.key
        val points = mutableMapOf<String, NovelCheckpoint>()
        for ((i, point) in library.chapterProgress.withIndex()) {
            if (i % 128 == 0) coroutineContext.ensureActive()
            if (point.volumeId == volumeId && point.book.key == owner && point.chapter.id !in points)
                points[point.chapter.id] = point
        }
        val files = mutableMapOf<String, NovelDownload>()
        for ((i, file) in library.downloads.withIndex()) {
            if (i % 128 == 0) coroutineContext.ensureActive()
            if (file.volumeId == volumeId && file.book.sameReadingEdition(book)) files[file.chapter.id] = file
        }
        chapters.mapIndexed { index, chapter ->
            if (index % 128 == 0) coroutineContext.ensureActive()
            val point = points[chapter.id]
            val location = NovelReadingLocation(owner, volumeId, chapter.id)
            val revision = library.positionRevisions.chapters[location]
            val file = files[chapter.id]?.takeIf { it.chapter.locator == chapter.locator }
            val blocked = when {
                library.readUnavailable -> "本机记录暂不可读"
                chapter.ambiguous || chapter.locator.isBlank() -> "章节标识不唯一"
                file == null && offline -> "离线副本已变化"
                file == null && chapter.locked -> "需要来源授权"
                point == null -> null
                else -> NovelReadingBaseline(null, point, library.restoreEpoch, null, revision)
                    .refusal(book, location, chapter)
            }
            NovelChapterChoice(index, chapter, point, revision, blocked, file)
        }
    }
}

internal fun novelResumeWarning(
    document: NovelDocument, chapter: NovelChapter, index: Int, checkpoint: NovelCheckpoint?, offset: Int,
): String? = when {
    checkpoint != null && checkpoint.chapter.locator != chapter.locator ->
        "来源已更换本章的正文地址，无法核实原来的位置。"
    index !in document.blocks.indices -> "这一章的正文已变化，原来的段落不在当前版本中。"
    checkpoint?.anchor != null && offset == 0 -> "原段落的内容已变化，无法核实上次读到的句子。"
    else -> null
}

internal class NovelResumeReview(val title: String, val reason: String, val saved: NovelCheckpoint?)

/** The old chapter remains mounted until the reader chooses. A closing dialog owns no action. */
@Composable
internal fun NovelResumeDialog(
    review: NovelResumeReview?, cancel: () -> Unit, restart: (NovelResumeReview) -> Unit,
) {
    var retained by remember { mutableStateOf(review) }
    if (review != null) SideEffect { retained = review }
    val shown = review ?: retained ?: return
    MotionDialog(visible = review != null, onDismissRequest = cancel,
        properties = DialogProperties(usePlatformDefaultWidth = false), maximumWidth = 444.dp,
        onClosed = { retained = null }) {
        val focus = remember { FocusRequester() }
        val touch = LocalTouchExplorationEnabled.current
        val window = LocalWindowInfo.current
        LaunchedEffect(review, touch) {
            if (review != null && !touch) {
                withFrameNanos { }
                focus.requestFocus()
            }
        }
        FloatingPanel(Modifier.padding(horizontal = 12.dp).fillMaxWidth(), null) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("要从目标章节开头读吗？", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                Text(shown.title, style = MaterialTheme.typography.bodyLarge)
                shown.saved?.let {
                    Text("原记录 · ${it.chapter.title} · ${it.paragraphPosition()}",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                Text(shown.reason + " 从头打开后，继续阅读才会更新进度。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    MotionTextButton(onClick = cancel, modifier = Modifier.focusRequester(focus).weight(1f, fill = false)) {
                        Text("留在当前章")
                    }
                    MotionButton(onClick = {
                        if (review === shown && window.isWindowFocused) restart(shown)
                    }, modifier = Modifier.weight(1f, fill = false)) { Text("从头读") }
                }
            }
        }
    }
}
