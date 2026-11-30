package dev.mangaflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize

/** Physical pixel bounds in the unpadded, window-filling Compose host, independent of RTL. */
internal data class CutoutRailPlacement(
    val onLeft: Boolean,
    val upper: IntRect,
    val lower: IntRect,
    val windowSize: IntSize,
    val laneWidth: Int,
)

@Composable
internal expect fun rememberCutoutRailPlacement(): CutoutRailPlacement?

/** A long-edge cutout can obstruct a target but cannot anchor this pair of controls. */
internal data class RailCutout(val bounds: IntRect, val onLeft: Boolean?)

internal fun placeCutoutRail(
    windowSize: IntSize,
    usable: IntRect,
    cutouts: List<RailCutout>,
    leftDepth: Int,
    rightDepth: Int,
    target: Int,
    gap: Int,
    insideDisplay: (IntRect) -> Boolean,
): CutoutRailPlacement? {
    if (windowSize.width <= windowSize.height || usable.width < target + 2 * gap ||
        usable.height < 2 * target + 3 * gap || target <= 0 || gap < 0
    ) return null

    fun onSide(left: Boolean): CutoutRailPlacement? {
        val depth = if (left) leftDepth else rightDepth
        if (depth <= 0 || depth >= windowSize.width / 3) return null
        val holes = cutouts.mapNotNull { if (it.onLeft == left) it.bounds else null }
        if (holes.isEmpty()) return null
        val top = holes.minOf { it.top }
        val bottom = holes.maxOf { it.bottom }
        if (top - gap - target < usable.top + gap || bottom + gap + target > usable.bottom - gap) return null

        val centerX = (holes.minOf { it.left } + holes.maxOf { it.right }) / 2
        val x = (centerX - target / 2).coerceIn(usable.left + gap, usable.right - gap - target)
        val upper = IntRect(x, top - gap - target, x + target, top - gap)
        val lower = IntRect(x, bottom + gap, x + target, bottom + gap + target)
        if (cutouts.any { upper.overlaps(it.bounds) || lower.overlaps(it.bounds) } ||
            !insideDisplay(upper) || !insideDisplay(lower)
        ) return null

        val laneWidth = maxOf(depth, if (left) upper.right else windowSize.width - upper.left) + gap
        if (laneWidth >= windowSize.width / 3) return null
        return CutoutRailPlacement(left, upper, lower, windowSize, laneWidth)
    }

    // A dual-cutout display can have room on only one side after the system bars move.
    return onSide(left = true) ?: onSide(left = false)
}
