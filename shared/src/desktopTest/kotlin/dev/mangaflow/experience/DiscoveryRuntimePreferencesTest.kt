package dev.mangaflow.experience

import dev.mangaflow.anime.AnimeDiscoveryProvider
import dev.mangaflow.anime.animeIndexSearchBudgetMillis
import dev.mangaflow.anime.readAnimeIndexWithinBudget
import dev.mangaflow.galgame.galCatalogReadMillis
import dev.mangaflow.galgame.galCatalogQueueBudgetMillis
import dev.mangaflow.galgame.withGalCatalogReadBudget
import dev.mangaflow.galgame.requireGalCatalogRead
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscoveryRuntimePreferencesTest {
    @Test
    fun legacyDefaultsAndPersistenceRemainIndependent() {
        val defaults = ExperienceRuntimePreferences()
        assertEquals(25, defaults.mangaListReadSeconds)
        assertEquals(8, defaults.animeDiscoveryReadSeconds)
        assertEquals(15, defaults.animeIndexSearchBudgetSeconds)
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

    @Test
    fun indexBudgetPreservesDefaultsAndRespectsLongerDoubanVerification() {
        val defaults = ExperienceRuntimePreferences()
        assertEquals(15_000L, animeIndexSearchBudgetMillis(AnimeDiscoveryProvider.BANGUMI, defaults))
        assertEquals(24_000L, animeIndexSearchBudgetMillis(AnimeDiscoveryProvider.DOUBAN, defaults))
        assertEquals(24_000L, animeIndexSearchBudgetMillis(AnimeDiscoveryProvider.DOUBAN,
            defaults.copy(doubanSearchBudgetSeconds = 3)))
        assertEquals(66_000L, animeIndexSearchBudgetMillis(AnimeDiscoveryProvider.DOUBAN,
            defaults.copy(doubanSearchBudgetSeconds = 60)))
        assertEquals((Int.MAX_VALUE.toLong() + 6L) * 1_000L,
            animeIndexSearchBudgetMillis(AnimeDiscoveryProvider.DOUBAN,
                defaults.copy(doubanSearchBudgetSeconds = Int.MAX_VALUE)))

        val custom = ExperienceRuntimeField.ANIME_INDEX_SEARCH_BUDGET.withValue(defaults, 37)
        assertEquals(37_000L, animeIndexSearchBudgetMillis(AnimeDiscoveryProvider.BANGUMI,
            runtimePreferencesFromJson(custom.toJson())))
        assertEquals(8, custom.animeDiscoveryReadSeconds)
        assertEquals(18, custom.doubanSearchBudgetSeconds)
    }

    @Test
    fun actualIndexDeadlineAllowsConfiguredWaitAndDoesNotErasePublishedPreview() = runBlocking {
        withTimeout(10_000L) {
            val defaults = ExperienceRuntimePreferences()
            val preview = mutableListOf("previous")
            val failure = assertFailsWith<IllegalStateException> {
                readAnimeIndexWithinBudget(AnimeDiscoveryProvider.BANGUMI,
                    defaults.copy(animeIndexSearchBudgetSeconds = 1)) {
                    // A verified partial callback has already reached the existing owner.
                    preview += "verified"
                    delay(1_350L)
                    "late"
                }
            }
            assertTrue(failure.message.orEmpty().contains("超时"))
            assertEquals(listOf("previous", "verified"), preview)
            assertEquals("complete", readAnimeIndexWithinBudget(AnimeDiscoveryProvider.BANGUMI,
                defaults.copy(animeIndexSearchBudgetSeconds = 3)) {
                delay(1_350L)
                "complete"
            })

            // External cancellation still belongs to the search owner, not a synthetic timeout.
            val entered = CompletableDeferred<Unit>()
            val cancelled = launch {
                readAnimeIndexWithinBudget<String>(AnimeDiscoveryProvider.DOUBAN, defaults) {
                    entered.complete(Unit)
                    awaitCancellation()
                }
            }
            entered.await()
            cancelled.cancelAndJoin()
            assertTrue(cancelled.isCancelled)
        }
    }

    @Test
    fun galCatalogueBudgetRetainsLegacyPerSourceAndQueueDeadlines() {
        val defaults = ExperienceRuntimePreferences()
        assertEquals(12_000L, galCatalogReadMillis(defaults, 12_000L))
        assertEquals(14_000L, galCatalogReadMillis(defaults, 14_000L))
        assertEquals(15_000L, galCatalogReadMillis(defaults))
        assertEquals(18_000L, galCatalogQueueBudgetMillis(defaults))

        val user = ExperienceRuntimeField.GAL_CATALOG_READ.withValue(defaults, 60)
        val restored = runtimePreferencesFromJson(user.toJson())
        assertEquals(60_000L, galCatalogReadMillis(restored, 12_000L))
        assertEquals(60_000L, galCatalogReadMillis(restored, 14_000L))
        assertEquals(60_000L, galCatalogReadMillis(restored))
        assertEquals(63_000L, galCatalogQueueBudgetMillis(restored))
        val shorter = defaults.copy(galCatalogReadSeconds = 1)
        assertEquals(1_000L, galCatalogReadMillis(shorter, 12_000L))
        assertEquals(18_000L, galCatalogQueueBudgetMillis(shorter))
        val long = defaults.copy(galCatalogReadSeconds = Int.MAX_VALUE)
        assertEquals(Int.MAX_VALUE.toLong() * 1_000L, galCatalogReadMillis(long))
        assertEquals((Int.MAX_VALUE.toLong() + 3L) * 1_000L, galCatalogQueueBudgetMillis(long))
    }

    @Test
    fun actualGalCatalogueReadBudgetUsesCustomDeadlineAndPreservesCancellation() = runBlocking {
        withTimeout(10_000L) {
            val defaults = ExperienceRuntimePreferences()
            // The actual shared provider transport wrapper, not a simulated timer.
            assertNull(withGalCatalogReadBudget(defaults.copy(galCatalogReadSeconds = 1), 12_000L) {
                delay(1_350L)
                "late"
            })
            assertEquals("valid", withGalCatalogReadBudget(defaults.copy(galCatalogReadSeconds = 3), 14_000L) {
                delay(1_350L)
                "valid"
            })

            val entered = CompletableDeferred<Unit>()
            val cancelled = launch {
                withGalCatalogReadBudget<String>(defaults) {
                    entered.complete(Unit)
                    awaitCancellation()
                }
            }
            entered.await()
            cancelled.cancelAndJoin()
            assertTrue(cancelled.isCancelled)
        }
    }

    @Test
    fun requiredGalGuideAndPatchLookupsUseTheSavedReadBudgetAndKeepTheirErrors() = runBlocking {
        withTimeout(12_000L) {
            val defaults = ExperienceRuntimePreferences()
            val short = runtimePreferencesFromJson(
                ExperienceRuntimeField.GAL_CATALOG_READ.withValue(defaults, 1).toJson())
            val long = runtimePreferencesFromJson(
                ExperienceRuntimeField.GAL_CATALOG_READ.withValue(defaults, 3).toJson())
            val messages = listOf("攻略请求超时。", "补丁来源请求超时。")
            // Both real call sites use this required-read wrapper. The request here is
            // controlled and does not open a site, download a patch, or use an account.
            for (message in messages) {
                val failed = assertFailsWith<IllegalStateException> {
                    requireGalCatalogRead(short, message) {
                        delay(1_350L)
                        "late"
                    }
                }
                assertEquals(message, failed.message)
                assertEquals("usable", requireGalCatalogRead(long, message) {
                    delay(1_350L)
                    "usable"
                })
            }
            val entered = CompletableDeferred<Unit>()
            val cancelled = launch {
                requireGalCatalogRead<String>(long, messages.first()) {
                    entered.complete(Unit)
                    awaitCancellation()
                }
            }
            entered.await()
            cancelled.cancelAndJoin()
            assertTrue(cancelled.isCancelled)
        }
    }
}
