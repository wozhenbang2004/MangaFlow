package dev.mangaflow.anime.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AnimeDisplayCadenceTest {
    @Test
    fun automaticModeUsesARefreshDivisorWithinTheEngineBudget() {
        val input = 24_000.0 / 1_001
        assertEquals(40.0, assertNotNull(animeAutomaticCadence(input, 1f, 120.0, input * 2)), 0.0001)
        assertEquals(39.75, assertNotNull(animeAutomaticCadence(input, 1f, 159.0, input * 2)), 0.0001)
        assertEquals(60.0, assertNotNull(animeAutomaticCadence(24.0, 1f, 120.0, 60.0)), 0.0001)
        val ntsc = 30_000.0 / 1_001
        assertEquals(ntsc * 2, assertNotNull(animeAutomaticCadence(ntsc, 1f, 60.0, ntsc * 2)), 0.0001)
    }

    @Test
    fun automaticModeAccountsForSpeedAndRejectsInvalidOrUnhelpfulTargets() {
        assertEquals(30.0, assertNotNull(animeAutomaticCadence(24.0, 2f, 120.0, 48.0)), 0.0001)
        assertNull(animeAutomaticCadence(24.0, 2f, 48.0, 48.0))
        assertNull(animeAutomaticCadence(24.0, 1f, Double.NaN, 48.0))
        assertNull(animeAutomaticCadence(24.0, 0f, 120.0, 48.0))
    }

    @Test
    fun releaseCadenceDoesNotMixDifferentSeekTimelinesOrDropAnActiveStall() {
        val window = AnimeVideoCadenceWindow()
        repeat(25) { frame -> window.record(frame * 20_000_000L, 1L) }
        window.record(680_000_000L, 1L)
        val measured = assertNotNull(window.measure(680_000_000L, 1L))
        assertEquals(25, measured.intervalCount)
        assertEquals(20.0, measured.p95Millis, 0.0001)
        assertEquals(200.0, measured.p99Millis, 0.0001)
        window.record(700_000_000L, 2L)
        assertNull(window.measure(700_000_000L, 1L))
        assertNull(window.measure(700_000_000L, 2L))
    }
}
