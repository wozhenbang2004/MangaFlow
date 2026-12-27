package dev.mangaflow.reader

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import dev.mangaflow.novel.NovelBlock
import dev.mangaflow.novel.NovelDocument
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.CoroutineContext

internal data class NovelFindMatch(val index: Int, val start: Int)

internal class NovelFindResults(
    val query: String, val matches: List<NovelFindMatch>, val limited: Boolean = false,
) {
    private fun locate(block: Int, offset: Int) = matches.binarySearch {
        if (it.index == block) it.start.compareTo(offset) else it.index.compareTo(block)
    }

    fun owns(match: NovelFindMatch) = matches.getOrNull(locate(match.index, match.start)) === match

    fun nearestIndex(block: Int, offset: Int): Int {
        val found = locate(block, offset)
        return if (found >= 0) found else (-found - 1).takeIf { it < matches.size } ?: 0
    }

    fun neighbour(block: Int, offset: Int, backwards: Boolean): NovelFindMatch? {
        if (matches.isEmpty()) return null
        val found = locate(block, offset)
        val insertion = if (found < 0) -found - 1 else found
        return if (backwards) matches.getOrNull(insertion - 1) ?: matches.last()
            else matches.getOrNull(if (found < 0) insertion else found + 1) ?: matches.first()
    }

    /** Bound the number of painted spans even for a one-character query in a giant paragraph.
     * Keep the selected occurrence in that window, irrespective of its absolute position. */
    fun highlights(block: Int, offset: Int): List<NovelFindMatch> {
        val before = locate(block, 0).let { if (it < 0) -it - 1 else it }
        if (matches.getOrNull(before)?.index != block) return emptyList()
        val after = -locate(block, Int.MAX_VALUE) - 1
        if (after - before <= 128) return matches.subList(before, after)
        val at = locate(block, offset).let { if (it < 0) -it - 1 else it }
        val from = (at - 64).coerceIn(before, after - 128)
        return matches.subList(from, from + 128)
    }
}

internal suspend fun NovelDocument.findOccurrences(query: String): NovelFindResults {
    val hits = mutableListOf<NovelFindMatch>()
    if (query.isEmpty()) return NovelFindResults(query, hits)
    val context = currentCoroutineContext()
    blocks.forEachIndexed { index, block ->
        if (index % 128 == 0) context.ensureActive()
        val text = (block as? NovelBlock.Text)?.text ?: return@forEachIndexed
        var from = 0
        while (from < text.length) {
            val start = text.indexOf(query, from, ignoreCase = true)
            if (start < 0) break
            if (hits.size % 128 == 0) context.ensureActive()
            if (hits.size == 20_000) return NovelFindResults(query, hits, limited = true)
            hits.add(NovelFindMatch(index, start))
            from = start + query.length
        }
    }
    return NovelFindResults(query, hits)
}

/** A ruler stop is temporary. Only the native paragraph index and UTF-16 offset leave this class.
 * Short paragraphs and images retain their one-to-one relationship with the ruler. */
internal class NovelTextRuler(val document: NovelDocument, worker: CoroutineContext? = null) {
    private val blocks = document.blocks
    private val starts: IntArray?
    val illustrationBlocks: List<Int>
    val lastSpokenBlock: Int

    // Build the chapter's navigation metadata once, before publishing its body.
    // Plain text chapters with short paragraphs allocate no per-block index.
    init {
        val images = mutableListOf<Int>()
        var spoken = -1
        var values: IntArray? = null
        for ((index, block) in blocks.withIndex()) {
            if (index % 128 == 0) worker?.ensureActive()
            val text = (block as? NovelBlock.Text)?.text
            if (block is NovelBlock.Image) images.add(index)
            if (text != null && text.isNotBlank()) spoken = index
            val length = text?.length ?: 0
            if (length >= 320 && values == null) {
                val stops = IntArray(blocks.size + 1)
                for (prior in 1..index) {
                    if (prior % 512 == 0) worker?.ensureActive()
                    stops[prior] = prior
                }
                values = stops
            }
            if (values != null) values[index + 1] = values[index] + if (length < 320) 1 else 1 + length / 120
        }
        starts = values
        illustrationBlocks = images
        lastSpokenBlock = spoken
    }

    val expanded get() = starts != null
    val last = ((starts?.last() ?: blocks.size) - 1).coerceAtLeast(0)

    fun block(stop: Int): Int {
        val number = stop.coerceIn(0, last)
        val values = starts ?: return number
        // Find the last start at or before the stop. The final entry is an exclusive
        // sentinel. Kotlin/Native lacks the JVM IntArray.binarySearch overload.
        var low = 0
        var high = values.lastIndex
        while (high - low > 1) {
            val middle = low + (high - low) / 2
            if (values[middle] <= number) low = middle else high = middle
        }
        return low
    }

    fun offset(stop: Int): Int {
        val values = starts ?: return 0
        val index = block(stop)
        val steps = values[index + 1] - values[index] - 1
        if (steps <= 0) return 0
        val text = (blocks[index] as NovelBlock.Text).text
        val raw = ((stop.coerceIn(0, last) - values[index]).toLong() * text.lastIndex / steps).toInt()
        return if (raw > 0 && text[raw].isLowSurrogate()) raw - 1 else raw
    }

    fun stop(index: Int, offset: Int): Int {
        val values = starts ?: return index
        val first = values[index]
        val steps = values[index + 1] - first - 1
        if (steps <= 0 || offset <= 0) return first
        val length = (blocks[index] as NovelBlock.Text).text.lastIndex
        return first + ((offset.toLong() * steps + length / 2) / length).toInt().coerceIn(0, steps)
    }

    fun label(stop: Int): String {
        val index = block(stop)
        val values = starts
        if (values == null || values[index + 1] == values[index] + 1)
            return "${index + 1} / ${blocks.size}"
        val part = stop.coerceIn(0, last) - values[index]
        val steps = values[index + 1] - values[index] - 1
        val position = when (part) {
            0 -> "段首"
            steps -> "段尾"
            else -> "段内 ${part * 100L / steps}%"
        }
        return "第 ${index + 1} 段 · $position"
    }
}

/** Highlight the exact measured glyph range without rebuilding the entire text layout at each sentence. */
internal fun Modifier.novelTextHighlights(
    index: Int, cursor: NovelReadingCursor, speech: NovelSpeech, results: NovelFindResults?,
    highlight: Color, ink: Color,
): Modifier = drawWithCache {
    val layout = cursor.layout(index)
    val spoken = speech.sentence?.takeIf { it.block == index }
    val markers = if (layout == null || results == null || spoken != null) emptyList() else {
        val current = if (cursor.block == index) cursor.offset else -1
        results.highlights(index, current).map { hit ->
            layout.getPathForRange(hit.start, hit.start + results.query.length) to (hit.start == current)
        }
    }
    val sentence = if (layout != null && spoken != null)
        layout.getPathForRange(spoken.start, spoken.end) else null
    onDrawBehind {
        for ((path, selected) in markers) drawPath(path, highlight, alpha = if (selected) 1f else .52f)
        if (sentence != null) drawPath(sentence, ink.copy(alpha = .16f))
    }
}
