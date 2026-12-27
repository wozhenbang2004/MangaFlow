package dev.mangaflow.novel

import dev.mangaflow.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow

/** UTF-16 index within the original block. No pixels, excerpts or line numbers.
 * The non-security checksum only detects reflow against changed text, never identifies a work. */
internal data class NovelTextAnchor(val offset: Int, val length: Int, val checksum: Int) {
    fun resolve(block: NovelBlock?): Int {
        val text = (block as? NovelBlock.Text)?.text ?: return 0
        return if (offset in 1 until text.length && text.length == length && !text[offset].isLowSurrogate() &&
            text.hashCode() == checksum) offset else 0
    }

    fun encode(): JSONObject = JSONObject().put("offset", offset).put("length", length).put("check", checksum)

    companion object {
        fun capture(block: NovelBlock?, offset: Int): NovelTextAnchor? {
            if (offset <= 0) return null
            val text = (block as? NovelBlock.Text)?.text ?: return null
            if (offset >= text.length || text[offset].isLowSurrogate()) return null
            return NovelTextAnchor(offset, text.length, text.hashCode())
        }

        fun decode(value: JSONObject?): NovelTextAnchor? {
            if (value == null || !value.has("check")) return null
            val offset = value.optInt("offset", 0)
            val length = value.optInt("length", 0)
            return if (offset in 1 until length) NovelTextAnchor(offset, length, value.optInt("check", 0)) else null
        }
    }
}

/** Process-local acceptance markers, published with the durable snapshot. Keep a marker
 * for a removal too: an empty position can be filled and cleared again while a reader
 * is asleep. Neither book metadata nor a bookmark on another device retires a cursor. */
internal class NovelPositionRevisions(
    val recent: Map<NovelBookKey, Long> = emptyMap(),
    val chapters: Map<NovelReadingLocation, Long> = emptyMap(),
) {
    companion object { val empty = NovelPositionRevisions() }

    fun accepted(before: NovelLibraryState, after: NovelLibraryState, revision: Long): NovelPositionRevisions {
        fun <K> Map<K, Long>.changed(
            old: List<NovelCheckpoint>, next: List<NovelCheckpoint>, key: (NovelCheckpoint) -> K,
        ): Map<K, Long> {
            if (old == next) return this
            val prior = old.associateByTo(mutableMapOf<K, NovelCheckpoint>(), key)
            val result = toMutableMap()
            for (point in next) {
                val id = key(point)
                if (!prior.remove(id).sameCursor(point)) result[id] = revision
            }
            for (id in prior.keys) result[id] = revision
            return result
        }
        val books = recent.changed(before.progress, after.progress) { it.book.key }
        val locations = chapters.changed(before.chapterProgress, after.chapterProgress) { it.location }
        return if (books === recent && locations === chapters) this else NovelPositionRevisions(books, locations)
    }
}

private fun NovelCheckpoint?.sameCursor(other: NovelCheckpoint?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    return location == other.location && book.remoteUuid == other.book.remoteUuid && book.sameReadingEdition(other.book) &&
        chapter.locator == other.chapter.locator && chapter.locked == other.chapter.locked &&
        chapter.ambiguous == other.chapter.ambiguous &&
        blockIndex == other.blockIndex && anchor == other.anchor && updatedAt == other.updatedAt
}

/** Recent and per-chapter positions are independent, even for the same chapter ID across volumes. */
internal class NovelReadingBaseline(
    val recent: NovelCheckpoint?, val chapter: NovelCheckpoint?, val restoreEpoch: Long,
    private val bookRevision: Long?, private val chapterRevision: Long?,
) {
    fun unchanged(other: NovelReadingBaseline) =
        restoreEpoch == other.restoreEpoch && bookRevision == other.bookRevision && chapterRevision == other.chapterRevision &&
            recent.sameCursor(other.recent) && chapter.sameCursor(other.chapter)

    fun current(state: NovelLibraryState, location: NovelReadingLocation) =
        restoreEpoch == state.restoreEpoch && bookRevision == state.positionRevisions.recent[location.owner] &&
            chapterRevision == state.positionRevisions.chapters[location]

    // The caller just committed under the writer lock. Never borrow a later LAN revision
    // from state.value while resuming on another dispatcher.
    fun committed(point: NovelCheckpoint) =
        NovelReadingBaseline(point, point, restoreEpoch, bookRevision, chapterRevision)

    fun refusal(book: NovelBook, location: NovelReadingLocation, body: NovelChapter): String? {
        if (body.ambiguous || body.locator.isBlank()) return "目录无法唯一识别本章。"
        for (point in listOfNotNull(recent, chapter)) {
            if (!point.book.sameReadingEdition(book)) return "保存的记录属于其他作品版本。"
            // A legacy cursor may gain a verified UUID but an older body cannot erase one.
            if (point.book.remoteUuid.isNotBlank() && book.remoteUuid.isBlank())
                return "当前正文缺少原记录的版本标识。"
            if (point.location != location) continue
            if (point.chapter.ambiguous || point.chapter.locator != body.locator)
                return "保存记录的正文地址与本章不一致。"
            if (point.chapter.locked != body.locked) return "本章的访问权限已变化。"
        }
        return null
    }
}

internal fun NovelLibraryState.baseline(location: NovelReadingLocation) = NovelReadingBaseline(
    progress.firstOrNull { it.book.id == location.owner.id && it.book.sourceId == location.owner.sourceId },
    chapterProgress.firstOrNull {
        it.volumeId == location.volumeId && it.chapter.id == location.chapterId &&
            it.book.id == location.owner.id && it.book.sourceId == location.owner.sourceId
    },
    restoreEpoch, positionRevisions.recent[location.owner], positionRevisions.chapters[location],
)

internal class NovelPositionChanged(val current: NovelReadingBaseline) : Exception()

internal class NovelSaveIssue(
    val changed: NovelReadingBaseline?, val refusal: String? = null, val otherVolume: Boolean = false,
    val recentHere: Boolean = false, val storageFailure: Boolean = false,
) {
    val saving = MutableStateFlow(false)
    val message = when {
        changed == null -> "阅读进度未保存"
        storageFailure -> "保存失败，原记录已保留"
        refusal != null -> "版本或章节待核对，未覆盖"
        else -> "阅读记录已变化，未覆盖"
    }

    /** Jump only within the exact, already open body. Never silently substitute a
     * paragraph start for an invalid local anchor, or a chapter for another volume. */
    fun landing(location: NovelReadingLocation, body: NovelDocument): NovelSavedLanding? {
        if (refusal != null || changed == null) return null
        val point = changed.recent?.takeIf { it.location == location } ?: changed.chapter ?: return null
        if (point.location != location) return null
        val block = body.blocks.getOrNull(point.blockIndex) ?: return null
        val offset = point.anchor?.resolve(block) ?: 0
        if (point.anchor != null && offset == 0) return null
        return NovelSavedLanding(point, offset)
    }
}

internal class NovelSavedLanding(val point: NovelCheckpoint, val offset: Int)

internal fun novelParagraphPosition(block: Int, offset: Int, length: Int): String {
    val paragraph = "第 ${block + 1L} 段"
    if (offset !in 1 until length) return paragraph
    val percent = offset * 100L / length
    return paragraph + if (percent == 0L) " · 段内不足 1%" else " · 段内 $percent%"
}

internal fun NovelCheckpoint.paragraphPosition() =
    novelParagraphPosition(blockIndex, anchor?.offset ?: 0, anchor?.length ?: 0)

/** One opened body, including its final queued write after leaving the reader.
 * Only the ordered progress writer advances committed, and only after a durable write. */
internal class NovelReadingSession(
    val location: NovelReadingLocation, initial: NovelReadingBaseline,
    private val book: NovelBook, private val chapter: NovelChapter,
) {
    val restoreEpoch = initial.restoreEpoch
    private val written = MutableStateFlow(initial)
    val committed get() = written.value
    val issue = MutableStateFlow<NovelSaveIssue?>(null)

    fun conflict(value: NovelReadingBaseline, storageFailure: Boolean = false) =
        NovelSaveIssue(value, value.refusal(book, location, chapter),
            value.recent?.let { it.volumeId != location.volumeId } == true, value.recent?.location == location, storageFailure)

    fun saved(point: NovelCheckpoint, expected: NovelReadingBaseline, retry: NovelSaveIssue?) {
        written.value = expected.committed(point)
        // An adoption may already have retired this save between the atomic file
        // replacement and the writer coroutine resuming. Keep that newer warning.
        issue.compareAndSet(retry, null)
    }

    fun ownsPosition(state: NovelLibraryState) =
        issue.value == null && committed.current(state, location)

    // A storage failure may be retried independently. Only a replaced position or
    // a retired reader must interrupt an existing narration or adjacent turn.
    fun mayContinue(state: NovelLibraryState) =
        issue.value?.changed == null && committed.current(state, location)

    fun checkAdoption(state: NovelLibraryState): Boolean {
        if (state.restoreEpoch != restoreEpoch) return false
        val warning = issue.value
        if ((warning?.changed ?: committed).current(state, location)) return false
        return issue.compareAndSet(warning, conflict(state.baseline(location)))
    }
}
