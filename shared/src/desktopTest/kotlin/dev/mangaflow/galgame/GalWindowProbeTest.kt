package dev.mangaflow.galgame

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GalWindowProbeTest {
    @Test
    fun ordinaryLateStartupIsProbedAgainWithoutLayoutOrReconnect() = runBlocking {
        withTimeout(6_000L) {
            val wake = Channel<Unit>(Channel.CONFLATED)
            var available = false
            var probes = 0
            val ready = launch { delay(100L); available = true }
            try {
                while (true) {
                    probes++
                    if (available) break
                    awaitLateGameWindowProbe(wake, delayed = false, mounted = true)
                }
                ready.join()
                assertEquals(2, probes)
                assertTrue(available)
            } finally {
                ready.cancelAndJoin()
                wake.cancel()
            }
        }
    }

    @Test
    fun parkedOrdinaryLaunchStillRetriesWithoutAnExplicitWake() = runBlocking {
        val wake = Channel<Unit>(Channel.CONFLATED)
        try {
            withTimeout(6_000L) {
                awaitLateGameWindowProbe(wake, delayed = false, mounted = false)
            }
        } finally {
            wake.cancel()
        }
    }

    @Test
    fun layoutWakeInterruptsParkedWaitAndCancellationStopsWatcher() = runBlocking {
        withTimeout(6_000L) {
            val wake = Channel<Unit>(Channel.CONFLATED)
            try {
                val wait = async(start = CoroutineStart.UNDISPATCHED) {
                    awaitLateGameWindowProbe(wake, delayed = false, mounted = false)
                }
                assertTrue(wait.isActive)
                assertTrue(wake.trySend(Unit).isSuccess)
                withTimeout(1_000L) { wait.await() }
                assertFalse(wait.isActive)
                var resumed = false
                val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                    awaitLateGameWindowProbe(wake, delayed = true, mounted = true)
                    resumed = true
                }
                assertTrue(watcher.isActive)
                watcher.cancelAndJoin()
                assertTrue(watcher.isCancelled)
                assertFalse(resumed)
            } finally {
                wake.cancel()
            }
        }
    }
}
