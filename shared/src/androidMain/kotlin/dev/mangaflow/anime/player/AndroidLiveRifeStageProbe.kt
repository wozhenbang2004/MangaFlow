package dev.mangaflow.anime.player

/** Reads each native hand-off receipt on the same GL thread that issued it. */
internal class AndroidLiveRifeStageProbe {
    private val values = LongArray(8)
    private val capture = TimingWindow()
    private val inference = TimingWindow()
    private val publish = TimingWindow()
    private var nativeAvailable = true
    private var observed = false
    private var observedComparison = false
    private var repetitions = 0L
    private var cuts = 0L

    /** Returns whether the GL acquire timed out before any Vulkan hand-off was submitted. */
    fun capture(successful: Boolean, comparablePair: Boolean = false): Boolean {
        if (!read(CAPTURE)) return false
        if (successful) {
            observed = true
            capture.record(values[2], values[3])
            // AUTO may have captured just one reference while measuring the display cadence.
            // Publish a zero count only after native actually classified a comparable pair.
            if (comparablePair && values[6] in 0L..2L) {
                observedComparison = true
                when (values[6]) {
                    1L -> repetitions++
                    2L -> cuts++
                }
            }
        }
        return values[7] != 0L
    }

    fun output(successful: Boolean): Boolean {
        if (!read(OUTPUT)) return false
        if (successful) {
            observed = true
            publish.record(values[2], values[3])
            // Releasing a retained original does not execute the RIFE network.
            if (values[4] >= 0L && values[5] >= 0L) inference.record(values[4], values[5])
        }
        return values[7] != 0L
    }

    fun takeWindow(): AnimeRealtimeStageTimings? {
        if (!observed) return null
        return AnimeRealtimeStageTimings(
            captureSubmitNanos = capture.meanSubmit(),
            captureWaitNanos = capture.meanWait(),
            inferenceRecordNanos = inference.meanSubmit(),
            inferenceSubmitWaitNanos = inference.meanWait(),
            publishSubmitNanos = publish.meanSubmit(),
            publishWaitNanos = publish.meanWait(),
            repeatedInputPairs = repetitions.takeIf { observedComparison },
            hardCutInputPairs = cuts.takeIf { observedComparison },
        ).also { clearWindow() }
    }

    fun clearWindow() {
        capture.clear()
        inference.clear()
        publish.clear()
    }

    fun reset() {
        observed = false
        observedComparison = false
        repetitions = 0L
        cuts = 0L
        clearWindow()
    }

    private fun read(expectedStage: Long): Boolean {
        if (!nativeAvailable) return false
        return try {
            AndroidLiveRifeStageJni.readStageTiming(values) && values[0] == 1L && values[1] == expectedStage
        } catch (_: UnsatisfiedLinkError) {
            // Signed components from before the observation ABI still support playback.
            nativeAvailable = false
            false
        }
    }

    private class TimingWindow {
        private var samples = 0L
        private var submitted = 0L
        private var waiting = 0L

        fun record(submitNanos: Long, waitNanos: Long) {
            samples++
            submitted += submitNanos
            waiting += waitNanos
        }

        fun meanSubmit(): Long? = if (samples != 0L) submitted / samples else null
        fun meanWait(): Long? = if (samples != 0L) waiting / samples else null

        fun clear() {
            samples = 0L
            submitted = 0L
            waiting = 0L
        }
    }

    private companion object {
        const val CAPTURE = 1L
        const val OUTPUT = 2L
    }
}

private object AndroidLiveRifeStageJni {
    external fun readStageTiming(values: LongArray): Boolean
}
