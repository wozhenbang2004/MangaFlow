package dev.mangaflow.anime.player

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round

/** Align automatic output to an integer number of refresh intervals within the proven processing cap. */
internal fun animeAutomaticCadence(
    sourceFps: Double,
    speed: Float,
    displayRefreshHz: Double,
    maximumTimelineFps: Double,
): Double? {
    if (!sourceFps.isFinite() || sourceFps <= 0 || !speed.isFinite() || speed <= 0 ||
        !displayRefreshHz.isFinite() || displayRefreshHz <= 0 ||
        !maximumTimelineFps.isFinite() || maximumTimelineFps <= 0) return null
    val sourceAtDisplay = sourceFps * speed
    val ceiling = minOf(displayRefreshHz, maximumTimelineFps * speed)
    if (ceiling <= sourceAtDisplay * 1.01) return null
    val ratio = displayRefreshHz / ceiling
    val nearest = displayRefreshHz / round(ratio).coerceAtLeast(1.0)
    // The NTSC and integer timing families can differ by 0.1%. Keep the budget
    // in that case instead of halving the target over the small clock mismatch.
    if (abs(nearest - ceiling) <= ceiling * 0.0011) return ceiling / speed
    val refreshIntervals = ceil(ratio).coerceAtLeast(1.0)
    val aligned = displayRefreshHz / refreshIntervals
    return (aligned / speed).takeIf { aligned > sourceAtDisplay * 1.01 }
}
