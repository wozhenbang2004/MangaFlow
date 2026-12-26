package dev.mangaflow.reader

/** Chapter/session-local long-window intent. Counters remain actual current-window evidence.
 * A one-unit return glance does not exchange the long lead and short return windows.
 * Two reversed units (or one longer jump) do. Units are images or whole page spreads,
 * not viewport pixels or panels within a single image.
 */
internal class ReaderPrefetchDirection {
    private var frontier: Long? = null
    private var previous: Long? = null
    private var baseline: Long? = null
    var direction: Int = 1
        private set

    fun update(anchor: Long, scrollDirection: Int?, baseline: Long = 0L, baselineAnchor: Long = anchor): Int {
        if (this.baseline != baseline) {
            this.baseline = baseline
            previous = baselineAnchor
            frontier = baselineAnchor
        }
        val old = previous
        previous = anchor
        val edge = frontier
        if (edge == null || old == null) {
            frontier = anchor
            return direction
        }
        // Vertical readers provide authoritative gesture/navigation direction; do not
        // infer a reversal from a layout correction that disagrees with that signal.
        val movement = anchor.compareTo(old)
        if (movement == 0 || scrollDirection != null && movement != scrollDirection) return direction
        if ((anchor - edge) * direction >= 0L) {
            frontier = anchor
        } else if ((edge - anchor) * direction >= 2L) {
            direction = -direction
            frontier = anchor
        }
        return direction
    }
}

/** Nearby previews share one image-count budget across both sides of the viewport.
 * Prefer the reading direction only to break equal-distance ties. Keep whole spreads
 * together. A positive first slot covers the immediate spread, even with a one-page goal.
 */
internal fun readerNearbyPreviewPages(
    first: Int, last: Int, pageCount: Int, count: Int, direction: Int, groups: List<PageSpread>?,
): List<Int> {
    if (count <= 0 || first !in 0 until pageCount || last !in first until pageCount) return emptyList()
    // Walk directly in page/spread coordinates. This runs for every turn and speed
    // change, including unbounded chapters. No sequence or singleton list per image.
    val units = groups?.size ?: pageCount
    val left = groups?.indexOfReaderPage(first) ?: first
    val right = if (last == first) left else groups?.indexOfReaderPage(last) ?: last
    val result = mutableListOf<Int>()
    fun append(unit: Int): Boolean {
        if (unit !in 0 until units) return false
        val spread = groups?.get(unit)
        val second = spread?.second
        if (second != null && result.isNotEmpty() && count - result.size < 2) return false
        result.add(spread?.first ?: unit)
        if (second != null) result.add(second)
        return true
    }
    var before = left - 1
    var after = if (right < 0) units else right + 1
    while (result.size < count && (before >= 0 || after < units)) {
        if (direction < 0 && !append(before--)) before = -1
        if (result.size < count && !append(after++)) after = units
        if (direction >= 0 && result.size < count && !append(before--)) before = -1
    }
    return result
}
