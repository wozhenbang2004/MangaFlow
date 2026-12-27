package dev.mangaflow.novel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** A work's native chapter identifiers can repeat across volumes. Keep both dimensions,
 * and retain the order of pending and stored positions rather than sorting by a peer's clock. */
internal class NovelDetailRecords(
    owner: NovelBookKey, rows: List<NovelCheckpoint>, marks: List<NovelBookmark>, context: CoroutineContext? = null,
) {
    val byVolume = mutableMapOf<String, MutableMap<String, NovelCheckpoint>>()
    val marksByVolume = mutableMapOf<String, MutableMap<String, MutableList<NovelBookmark>>>()
    var bookmarkCount = 0
        private set

    init {
        rows.forEachIndexed { index, point ->
            if (index % 128 == 0) context?.ensureActive()
            if (point.blockIndex >= 0 && point.book.id == owner.id && point.book.sourceId == owner.sourceId)
                byVolume.getOrPut(point.volumeId) { linkedMapOf() }.getOrPut(point.chapter.id) { point }
        }
        marks.forEachIndexed { index, mark ->
            if (index % 128 == 0) context?.ensureActive()
            if (mark.blockIndex >= 0 && mark.book.id == owner.id && mark.book.sourceId == owner.sourceId) {
                marksByVolume.getOrPut(mark.volumeId) { mutableMapOf() }
                    .getOrPut(mark.chapter.id) { mutableListOf() }.add(mark)
                bookmarkCount++
            }
        }
    }
}

/** The same index serves the picker, current volume, chapter filters and dock.
 * A change of volume or a download progress tick never rebuilds the whole book. */
@Composable
internal fun rememberNovelDetailRecords(
    owner: NovelBookKey, library: NovelLibraryState, recent: List<NovelCheckpoint>, services: NovelServices,
): NovelDetailRecords? {
    fun build(context: CoroutineContext? = null): NovelDetailRecords {
        val snapshot = services.readingSnapshot()
        return if (snapshot.readUnavailable) NovelDetailRecords(owner, emptyList(), emptyList())
        else NovelDetailRecords(owner, snapshot.chapterProgress, snapshot.bookmarks, context)
    }
    val result = remember(owner, library.chapterProgress, library.bookmarks, library.readUnavailable, recent, services) {
        val large = library.chapterProgress.size + library.bookmarks.size > 256
        mutableStateOf(if (large) null else build())
    }
    if (result.value == null) LaunchedEffect(result) {
        result.value = withContext(Dispatchers.Default) { build(coroutineContext) }
    }
    return result.value
}

internal fun NovelCheckpoint.sameParagraph(other: NovelCheckpoint) =
    location == other.location && chapter.locator == other.chapter.locator &&
        blockIndex == other.blockIndex && anchor == other.anchor

internal val NovelCheckpoint.pastStart get() = blockIndex > 0 || anchor != null
