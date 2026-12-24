package dev.mangaflow.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mangaflow.data.MangaReview
import dev.mangaflow.data.ReviewKind
import dev.mangaflow.data.ReviewPage
import dev.mangaflow.data.ReviewSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Same reply ID may be returned under several queries. A tap belongs to this occurrence. */
internal class CopyReplyOccurrence(val id: String, val parent: CopyReplyOccurrence?) {
    private val pathHash: Int = 31 * (parent?.pathHash ?: 1) + id.hashCode()

    override fun hashCode(): Int = pathHash

    override fun equals(other: Any?): Boolean {
        if (other !is CopyReplyOccurrence) return false
        var left: CopyReplyOccurrence? = this
        var right: CopyReplyOccurrence? = other
        while (left != null && right != null) {
            if (left === right) return true
            if (left.pathHash != right.pathHash || left.id != right.id) return false
            left = left.parent
            right = right.parent
        }
        return left == null && right == null
    }
}

internal data class CopyReplyPreview(
    val occurrence: CopyReplyOccurrence,
    val expanded: Boolean = false,
    val rows: List<MangaReview> = emptyList(),
    val loaded: Boolean = false,
    val nextPage: Int? = null,
    val failedPage: Int = 0,
    val error: String? = null,
    val request: Any? = null,
)

internal sealed interface CopyReplyItem {
    data class Row(val review: MangaReview, val occurrence: CopyReplyOccurrence,
        val indent: Int, val rootIndex: Int? = null) : CopyReplyItem
    data class Status(val owner: Row, val indent: Int, val duplicates: Int) : CopyReplyItem
}

/** Copy work threads own explicitly opened previews with their source's comment ID policy. */
internal class CopyWorkReplyPreviews(
    private val source: ReviewSource,
    private val rootId: String,
    private val scope: CoroutineScope,
    private val rootRows: () -> List<MangaReview>,
    private val rootExpanded: () -> Boolean,
    private val replyIdIsValid: (String) -> Boolean,
    private val fetch: suspend (ReviewSource, MangaReview, Int) -> ReviewPage,
) {
    private var previews by mutableStateOf(emptyMap<CopyReplyOccurrence, CopyReplyPreview>())
    private val requests = mutableMapOf<CopyReplyOccurrence, Job>()

    fun supports(review: MangaReview): Boolean = review.id != rootId && review.kind == ReviewKind.COMMENT &&
        replyIdIsValid(review.id) && (review.replyCount ?: 0) > 0

    fun entry(occurrence: CopyReplyOccurrence): CopyReplyPreview? = previews[occurrence]

    fun toggle(review: MangaReview, occurrence: CopyReplyOccurrence) {
        if (!rootExpanded() || occurrence.id != review.id || !supports(review) || !isVisible(occurrence)) return
        val current = previews[occurrence] ?: CopyReplyPreview(occurrence)
        put(current.copy(expanded = !current.expanded))
        retireHiddenExpansions()
        if (!current.expanded && !current.loaded) load(review, occurrence, 0)
    }

    fun more(owner: CopyReplyItem.Row) {
        previews[owner.occurrence]?.nextPage?.let { load(owner.review, owner.occurrence, it) }
    }

    fun retry(owner: CopyReplyItem.Row) {
        previews[owner.occurrence]?.takeIf { it.error != null || !it.loaded }
            ?.let { load(owner.review, owner.occurrence, it.failedPage) }
    }

    fun rootRowsChanged() { retireHiddenExpansions() }

    fun close() {
        previews = emptyMap()
        requests.values.toList().also { requests.clear() }.forEach { it.cancel() }
    }

    private fun put(preview: CopyReplyPreview) { previews = previews + (preview.occurrence to preview) }

    private fun load(review: MangaReview, occurrence: CopyReplyOccurrence, page: Int) {
        val previous = previews[occurrence] ?: return
        if (!rootExpanded() || occurrence.id != review.id || !supports(review) || !previous.expanded ||
            previous.request != null || !isVisible(occurrence)) return
        val owner = Any()
        put(previous.copy(request = owner, error = null))
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = fetch(source, review, page)
                currentCoroutineContext().ensureActive()
                if (owns(occurrence, owner)) {
                    val current = previews.getValue(occurrence)
                    val rows = if (page == 0 && result.error == null) result.items else current.rows + result.items
                    put(current.copy(rows = rows.distinctBy(MangaReview::id), loaded = true,
                        nextPage = result.nextPage, failedPage = page, error = result.error))
                    retireHiddenExpansions()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                if (owns(occurrence, owner)) put(previews.getValue(occurrence).copy(
                    error = failure.message ?: "暂时无法读取这条回复", failedPage = page))
            } finally {
                val current = previews[occurrence]
                if (current != null && current.request === owner) {
                    requests.remove(occurrence)
                    put(current.copy(request = null))
                }
            }
        }
        requests[occurrence] = job
        job.start()
    }

    private fun owns(occurrence: CopyReplyOccurrence, owner: Any): Boolean = rootExpanded() &&
        previews[occurrence]?.let { it.expanded && it.request === owner } == true && isVisible(occurrence)

    private fun isVisible(occurrence: CopyReplyOccurrence): Boolean =
        if (occurrence.parent == null) rootRows().any { it.id == occurrence.id }
        else items(rootRows()).any { it is CopyReplyItem.Row && it.occurrence == occurrence }

    private fun retireHiddenExpansions() {
        if (previews.values.none { it.expanded || it.request != null }) return
        val visible = items(rootRows()).filterIsInstance<CopyReplyItem.Row>().mapTo(hashSetOf()) { it.occurrence }
        val retired = previews.values.filter { preview ->
            (preview.expanded || preview.request != null) && (!preview.expanded || preview.occurrence !in visible)
        }
        if (retired.isEmpty()) return
        // Publish every retired owner before cancellation can resume any of their jobs.
        previews = previews.toMutableMap().apply {
            for (preview in retired) put(preview.occurrence, preview.copy(expanded = false, request = null))
        }
        for (preview in retired) requests.remove(preview.occurrence)?.cancel()
    }

    fun items(originalRows: List<MangaReview>): List<CopyReplyItem> = buildList {
        // All already displayed root rows always win, even when a child request returns them earlier.
        val visibleIds = originalRows.mapTo(hashSetOf(rootId)) { it.id }
        val stack = ArrayDeque<ReplyFrame>()
        stack.addLast(ReplyFrame(originalRows, null, 0))
        while (stack.isNotEmpty()) {
            val frame = stack.last()
            if (frame.position == frame.rows.size) {
                stack.removeLast()
                frame.owner?.let { add(CopyReplyItem.Status(it, frame.indent, frame.duplicates)) }
                continue
            }
            val index = frame.position++
            val review = frame.rows[index]
            if (frame.owner != null && !visibleIds.add(review.id)) {
                frame.duplicates++
                continue
            }
            val occurrence = CopyReplyOccurrence(review.id, frame.owner?.occurrence)
            val preview = previews[occurrence]
            val row = CopyReplyItem.Row(review, preview?.occurrence ?: occurrence,
                frame.indent, index.takeIf { frame.owner == null })
            add(row)
            // Track real depth with the stack, not with the capped layout indentation.
            preview?.takeIf { it.expanded && supports(review) }?.let {
                stack.addLast(ReplyFrame(it.rows, row, (frame.indent + 1).coerceAtMost(2)))
            }
        }
    }

    private class ReplyFrame(val rows: List<MangaReview>, val owner: CopyReplyItem.Row?, val indent: Int) {
        var position = 0
        var duplicates = 0
    }
}
