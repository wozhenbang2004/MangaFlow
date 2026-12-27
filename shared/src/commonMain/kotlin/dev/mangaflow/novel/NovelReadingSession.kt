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

/** The two LAN projections are independent. Nothing about another volume, the book
 * metadata, downloads or a new bookmark should invalidate this reader. */
internal class NovelReadingBaseline(val recent: NovelCheckpoint?, val chapter: NovelCheckpoint?, val restoreEpoch: Long) {
    fun unchanged(other: NovelReadingBaseline) =
        restoreEpoch == other.restoreEpoch && recent.sameCursor(other.recent) && chapter.sameCursor(other.chapter)

    private fun NovelCheckpoint?.sameCursor(other: NovelCheckpoint?): Boolean {
        if (this == null || other == null) return this === other
        return location == other.location && book.sameReadingEdition(other.book) &&
            this.chapter.locator == other.chapter.locator &&
            this.chapter.locked == other.chapter.locked &&
            blockIndex == other.blockIndex && anchor == other.anchor && updatedAt == other.updatedAt
    }
}

internal fun NovelLibraryState.baseline(location: NovelReadingLocation) = NovelReadingBaseline(
    progress.firstOrNull { it.book.key == location.owner },
    chapterProgress.firstOrNull {
        it.book.key == location.owner && it.volumeId == location.volumeId && it.chapter.id == location.chapterId
    },
    restoreEpoch,
)

internal class NovelPositionChanged(val current: NovelReadingBaseline) : Exception()

internal class NovelSaveIssue(val changed: NovelReadingBaseline?) {
    val message = if (changed == null) "阅读进度未保存" else "阅读记录已变化，未覆盖"
}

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
internal class NovelReadingSession(val location: NovelReadingLocation, initial: NovelReadingBaseline) {
    val restoreEpoch = initial.restoreEpoch
    var committed = initial
    val issue = MutableStateFlow<NovelSaveIssue?>(null)
}
