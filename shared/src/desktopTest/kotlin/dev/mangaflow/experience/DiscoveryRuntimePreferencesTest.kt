package dev.mangaflow.experience

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiscoveryRuntimePreferencesTest {
    @Test
    fun legacyDefaultsAndPersistenceRemainIndependent() {
        val defaults = ExperienceRuntimePreferences()
        assertEquals(25, defaults.mangaListReadSeconds)
        assertEquals(8, defaults.animeDiscoveryReadSeconds)
        assertEquals(2, defaults.doubanDetailParallelism)
        assertEquals(20, defaults.novelFeedReadSeconds)
        assertEquals(15, defaults.galCatalogReadSeconds)
        assertEquals(5, defaults.galDiscoveryFreshMinutes)
        assertEquals(0, defaults.rankingPageReadSeconds)
        assertEquals(0, defaults.mangaSearchParallelism)
        val fields = ExperienceRuntimeField.entries.filter { it.group == ExperienceRuntimeGroup.DISCOVERY }
        val modified = fields.fold(defaults) { value, field -> field.withValue(value, field.minimum + 73) }
        val roundTrip = runtimePreferencesFromJson(modified.toJson())
        assertEquals(modified, roundTrip)
        val reset = fields.fold(roundTrip) { value, field -> field.withValue(value, null) }
        assertEquals(defaults, reset)
    }

    @Test
    fun explicitGateQueuesWithoutDroppingCandidatesAndZeroKeepsIndependentRequests() = runBlocking {
        withTimeout(5_000L) {
            val gate = DiscoveryRequestGate()
            val first = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val secondStarted = CompletableDeferred<Unit>()
            val second = CompletableDeferred<Unit>()
            val a = launch {
                gate.read(1) {
                    first.complete(Unit)
                    release.await()
                }
            }
            first.await()
            val b = launch {
                secondStarted.complete(Unit)
                gate.read(1) { second.complete(Unit) }
            }
            secondStarted.await()
            yield()
            assertFalse(second.isCompleted)
            release.complete(Unit)
            a.join(); b.join()
            assertTrue(second.isCompleted)
            val zeroEntered = CompletableDeferred<Unit>()
            val zeroRelease = CompletableDeferred<Unit>()
            val c = launch { gate.read(0) { zeroEntered.complete(Unit); zeroRelease.await() } }
            zeroEntered.await()
            val d = launch { gate.read(0) { zeroRelease.complete(Unit) } }
            d.join(); c.join()
            assertTrue(zeroRelease.isCompleted)
        }
    }
}
