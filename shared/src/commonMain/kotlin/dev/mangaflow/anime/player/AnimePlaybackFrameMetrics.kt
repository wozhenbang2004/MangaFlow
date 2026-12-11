package dev.mangaflow.anime.player

import dev.mangaflow.platform.storage.StorageLock
import kotlinx.atomicfu.locks.synchronized
import kotlin.math.ceil

/** Recent native observations, independent of the counters retained for diagnostic details. */
data class AnimePlaybackFrameMetrics(
    val windowDurationMs: Long,
    /** Wall-clock rate of frames released by the player or published by its renderer. */
    val outputFps: Double? = null,
    val recentDroppedFrames: Long? = null,
    val recentDropPercent: Double? = null,
    val recentDecoderDroppedFrames: Long? = null,
    val recentOutputDroppedFrames: Long? = null,
    /** Cadence of observed video release callbacks, separate from display presentation. */
    val releaseCadence: AnimeFrameIntervalMetrics? = null,
)

data class AnimeFrameIntervalMetrics(
    val intervalCount: Int,
    val p95Millis: Double,
    val p99Millis: Double,
)

/** Holds actual per-frame observations in one playback timeline. Polling a counter cannot populate this window. */
internal class AnimeVideoCadenceWindow {
    private data class Interval(val endedAt: Long, val duration: Long)
    private val guard = StorageLock()
    private val intervals = ArrayDeque<Interval>()
    private var timeline = Long.MIN_VALUE
    private var lastCallbackNanos: Long? = null

    fun record(callbackAtNanos: Long, timelineGeneration: Long) = synchronized(guard) {
        if (timeline != timelineGeneration) {
            clear()
            timeline = timelineGeneration
        }
        val previous = lastCallbackNanos
        if (previous != null && callbackAtNanos <= previous) return@synchronized
        if (previous != null) {
            intervals.addLast(Interval(callbackAtNanos, callbackAtNanos - previous))
            prune(callbackAtNanos)
        }
        lastCallbackNanos = callbackAtNanos
    }

    fun measure(readAtNanos: Long, timelineGeneration: Long): AnimeFrameIntervalMetrics? = synchronized(guard) {
        if (timeline != timelineGeneration) return@synchronized null
        prune(readAtNanos)
        if (intervals.size < 12) return@synchronized null
        val sorted = intervals.map { it.duration }.sorted()
        fun ms(percentile: Double) = sorted[ceil(percentile * sorted.size).toInt() - 1] / 1_000_000.0
        AnimeFrameIntervalMetrics(sorted.size, ms(.95), ms(.99))
    }

    fun reset() = synchronized(guard) {
        clear()
        timeline = Long.MIN_VALUE
    }

    private fun clear() {
        intervals.clear()
        lastCallbackNanos = null
    }

    private fun prune(now: Long) {
        while (intervals.size > 1_200 || intervals.firstOrNull()?.let { now - it.endedAt > 5_000_000_000L } == true) {
            intervals.removeFirst()
        }
    }
}

/** One sampler per native player. Missing or reset counters never become artificial zeroes. */
internal class AnimePlaybackFrameWindow {
    private data class Sample(val at: Long, val output: Long?, val dropped: Long?,
        val decoderDropped: Long?, val outputDropped: Long?)
    private val samples = ArrayDeque<Sample>()
    private var epoch: Any? = null

    fun reset() {
        samples.clear()
        epoch = null
    }

    fun sample(now: Long, epoch: Any, flowing: Boolean, outputFrames: Long? = null,
        droppedFrames: Long? = null, decoderDroppedFrames: Long? = null, outputDroppedFrames: Long? = null,
        comparableDropDenominator: Boolean = false): AnimePlaybackFrameMetrics? {
        if (!flowing) { reset(); return null }
        fun Long?.valid() = this?.takeIf { it >= 0L }
        val current = Sample(now, outputFrames.valid(), droppedFrames.valid(),
            decoderDroppedFrames.valid(), outputDroppedFrames.valid())
        val last = samples.lastOrNull()
        fun resetCounter(before: Long?, after: Long?) = (before == null) != (after == null) ||
            (before != null && after != null && after < before)
        if (this.epoch != epoch || last != null && (now < last.at || now - last.at > 5_000L ||
                resetCounter(last.output, current.output) || resetCounter(last.dropped, current.dropped) ||
                resetCounter(last.decoderDropped, current.decoderDropped) ||
                resetCounter(last.outputDropped, current.outputDropped))) samples.clear()
        this.epoch = epoch
        if (samples.isEmpty() || now - samples.last().at >= 200L) samples.addLast(current)
        while (samples.size > 1 && samples.first().at < now - 5_000L) samples.removeFirst()
        val first = samples.first()
        val duration = now - first.at
        if (duration < 1_000L) return null
        fun delta(before: Long?, after: Long?) = if (before != null && after != null && after >= before)
            after - before else null
        val output = delta(first.output, current.output)
        val dropped = delta(first.dropped, current.dropped)
        val denominator = if (comparableDropDenominator && output != null && dropped != null) output + dropped else null
        return AnimePlaybackFrameMetrics(
            windowDurationMs = duration,
            outputFps = output?.let { it * 1_000.0 / duration },
            recentDroppedFrames = dropped,
            recentDropPercent = if (denominator != null && denominator > 0L) dropped!! * 100.0 / denominator else null,
            recentDecoderDroppedFrames = delta(first.decoderDropped, current.decoderDropped),
            recentOutputDroppedFrames = delta(first.outputDropped, current.outputDropped),
        )
    }
}
