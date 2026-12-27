package dev.mangaflow.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.Manga
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.storage.ChapterProgress
import dev.mangaflow.storage.LibraryStore
import dev.mangaflow.storage.ReaderCheckpoint
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.ReviewComparison
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.recentReadingLocation

/** An in-memory, explicitly chosen position on this exact open chapter. */
internal class ReaderReentry(val checkpoint: ReaderCheckpoint, val position: ChapterProgress)

/** Owned by a single chapter load, never shared by a replacement source or a new reader. */
internal class ReaderProgressGuard(
    private val library: LibraryStore, private var manga: Manga, private var chapter: Chapter,
) {
    private var expected: ReaderCheckpoint? = null
    private var keepStored = false
    private var awaitInteraction = false
    private var promoted by mutableStateOf(false)
    private var review by mutableStateOf<Review?>(null)
    val pending get() = review != null
    val mayReport get() = promoted && !pending && !keepStored

    fun ownsPosition(): Boolean {
        val last = expected ?: return false
        return mayReport && library.readerCheckpoint(manga.id, chapter.id) == last
    }

    private class Review(val existing: ReaderCheckpoint, val page: Int, val count: Int, val panel: Int, val offset: Int,
        val repeated: Boolean, val retry: (ReaderCheckpoint) -> Unit)

    fun begin(checkpoint: ReaderCheckpoint?, reentry: Boolean = false) {
        promoted = false
        awaitInteraction = reentry
        expected = checkpoint
    }

    // An asynchronously loaded directory can fill the placeholder chapter title.
    fun refreshMetadata(work: Manga, current: Chapter) {
        if (work.id == manga.id && current.id == chapter.id) {
            manga = work
            chapter = current
        }
    }

    fun save(
        page: Int, count: Int, offset: Int = 0, clearLegacyLongImagePosition: Boolean = false,
        updateRecent: Boolean = true, panelIndex: Int = -1, panelLayout: String = "", scrollViewportWidth: Int = 0,
    ) {
        if (count <= 0 || page !in 0 until count || keepStored || pending) return
        val original = expected ?: return
        if (awaitInteraction && !updateRecent) return
        if (!updateRecent && original.recent?.chapterId == chapter.id && !original.chapterMatchesRecent()) return
        fun commit(baseline: ReaderCheckpoint) {
            // Reviewing and explicitly adopting a location is deliberate navigation, even if
            // the first write came from a restored layout before its dwell timer expired.
            val result = library.saveProgress(manga, chapter, page, count, offset,
                clearLegacyLongImagePosition, updateRecent || review != null, panelIndex, panelLayout, scrollViewportWidth,
                expected = baseline)
            if (result.saved) {
                expected = result.checkpoint
                awaitInteraction = false
                if (updateRecent || review != null) promoted = true
                review = null
            } else {
                // Keep this exact measured proposal until the user answers. Never acknowledge a
                // later update, even if it arrived while the confirmation button was held down.
                review = Review(result.checkpoint, page, count, panelIndex, offset, review != null, ::commit)
            }
        }
        commit(original)
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    fun ReviewDialog(
        visible: Boolean, backdrop: HazeState, current: () -> Boolean,
        openPageCount: Int, onReenter: (ReaderReentry) -> Unit,
    ) {
        val shown = review ?: return
        val active by rememberUpdatedState(visible)
        val owner by rememberUpdatedState(current)
        val pageCount by rememberUpdatedState(openPageCount)
        val reenter by rememberUpdatedState(onReenter)
        val stored = shown.existing
        val chapterPosition = stored.chapter
        val recentPosition = stored.recent?.takeIf { it.chapterId == stored.chapterId && !stored.chapterMatchesRecent() }
            ?.let { stored.location(preferRecent = true) }
        fun canOpen(position: ChapterProgress): Boolean = pageCount == shown.count &&
            position.pageCount == pageCount && position.pageIndex in 0 until pageCount

        fun open(position: ChapterProgress) {
            if (!active || !owner() || review !== shown || !canOpen(position)) return
            val latest = library.readerCheckpoint(manga.id, chapter.id) ?: return
            if (latest != stored) {
                review = Review(latest, shown.page, shown.count, shown.panel, shown.offset, true, shown.retry)
                return
            }
            // Retire this guard before the old pager/strip/panel disposes and flushes its last cursor.
            keepStored = true
            review = null
            reenter(ReaderReentry(stored, position))
        }

        fun keep() {
            if (active && owner() && review === shown) {
                keepStored = true
                review = null
            }
        }
        MotionDialog(visible = visible, onDismissRequest = ::keep, maximumWidth = 530.dp,
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val colors = MaterialTheme.colorScheme
            val window = LocalMangaWindow.current
            ReaderDialogSurface(Modifier.padding(horizontal = 12.dp).fillMaxWidth()
                .heightIn(max = window.panelHeight), backdrop) {
                key(shown) {
                    val safe = remember { FocusRequester() }
                    val explore = LocalPlatformAccessibilityPreferences.current.touchExploration
                    LaunchedEffect(shown, visible) {
                        if (visible && platformKind == PlatformKind.DESKTOP && !explore) {
                            withFrameNanos { }
                            safe.requestFocus()
                        }
                    }
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (shown.repeated) "进度再次变化，请重新核对" else "这部漫画有新的进度",
                            Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.titleLarge)
                        Text(manga.title, style = MaterialTheme.typography.titleMedium)
                        ReviewComparison(left = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("已保存", style = MaterialTheme.typography.labelLarge, color = colors.primary)
                                val saved = chapterPosition
                                if (saved == null) Text("本话暂无记录")
                                else if (canOpen(saved)) MotionTextButton(onClick = { open(saved) }) {
                                    Text("跳到本话第 ${saved.pageIndex + 1L} 页" + locationNote(saved.panelIndex, saved.scrollOffset))
                                } else Text(chapter.title + " · 第 ${saved.pageIndex + 1L} 页" + locationNote(saved.panelIndex, saved.scrollOffset))
                                val recent = stored.recent
                                if (recentPosition != null && canOpen(recentPosition)) {
                                    MotionTextButton(onClick = { open(recentPosition) }) {
                                        Text("跳到续读第 ${recentPosition.pageIndex + 1L} 页" +
                                            locationNote(recentPosition.panelIndex, recentPosition.scrollOffset))
                                    }
                                } else if (!stored.chapterMatchesRecent()) {
                                    Text(if (recent == null) "暂无续读记录" else "续读 · " + recentReadingLocation(recent),
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                } else Text("续读位置相同", style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant)
                            }
                        }, right = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("本次阅读", style = MaterialTheme.typography.labelLarge, color = colors.primary)
                                Text(chapter.title + " · 第 ${shown.page + 1}/${shown.count} 页" +
                                    locationNote(shown.panel, shown.offset))
                            }
                        })
                        Text("保留原记录会暂停保存，重新打开本话后恢复。采用本次位置会同时更新本话和续读记录。",
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                            MotionTextButton(::keep, modifier = Modifier.focusRequester(safe)) { Text("保留原记录") }
                            MotionButton(onClick = {
                                if (active && owner() && review === shown) shown.retry(shown.existing)
                            }) { Text("采用本次位置") }
                        }
                    }
                }
            }
        }
    }

    private fun locationNote(panel: Int, offset: Int) = when {
        panel >= 0 -> " · 画格 ${panel + 1}"
        offset > 0 -> " · 页内 $offset px"
        else -> ""
    }
}
