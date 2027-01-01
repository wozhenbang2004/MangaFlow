package dev.mangaflow.anime.sources

import dev.mangaflow.anime.AnimeDiscoveryProvider
import dev.mangaflow.experience.ExperienceRuntimePreferences
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AnimeTagDirectoryRepositoryTest {
    private fun response(genre: String) = JSONObject().put("data", JSONObject()
        .put("GenreCollection", JSONArray(listOf(genre)))
        .put("MediaTagCollection", JSONArray(emptyList<Any>())))

    private suspend fun fixture(block: suspend CoroutineScope.(PlatformContext, AnimeMetadataCache) -> Unit) = coroutineScope {
        val root = Files.createTempDirectory("kayo-tag-directory-test").toFile()
        val data = root.resolve("data").apply { mkdirs() }
        val cacheDir = root.resolve("cache").apply { mkdirs() }
        val context = object : PlatformContext(data.absolutePath, cacheDir.absolutePath) {}
        val cache = AnimeMetadataCache.get(context)
        try {
            withTimeout(15_000L) { block(context, cache) }
        } finally {
            // Let accepted disposable disk work finish before removing this test-owned directory.
            withContext(NonCancellable) { withTimeoutOrNull(2_000L) { cache.auxiliaryOwner.snapshot() } }
            root.deleteRecursively()
        }
    }

    @Test
    fun configurationChangesTheActualRequestTimeoutWithoutChangingTheDefault() = runBlocking {
        fixture { context, _ ->
            val defaults = ExperienceRuntimePreferences()
            assertEquals(8, defaults.animeDiscoveryReadSeconds)
            val preferences = AtomicReference(defaults.copy(animeDiscoveryReadSeconds = 1))
            val calls = AtomicInteger()
            val repository = AnimeTagDirectoryRepository(context, runtimePreferences = { preferences.get() }) { _, _, _ ->
                calls.incrementAndGet()
                delay(1_350L)
                response("Action")
            }
            val timedOut = assertFailsWith<AnimeSourceException> {
                repository.read(AnimeDiscoveryProvider.ANILIST)
            }
            assertTrue(timedOut.message.orEmpty().contains("超时"))
            assertEquals(1, calls.get())

            // The same repository observes the new runtime setting rather than a baked 8s/1s budget.
            preferences.set(defaults.copy(animeDiscoveryReadSeconds = 3))
            assertEquals("Action", repository.read(AnimeDiscoveryProvider.ANILIST).tags.single().key)
            assertEquals(2, calls.get())
            assertEquals("Action", repository.read(AnimeDiscoveryProvider.ANILIST).tags.single().key)
            assertEquals(2, calls.get())
        }
    }

    @Test
    fun repeatedReadsReusePublishedResultsAndExplicitRefreshStillFetches() = runBlocking {
        fixture { context, _ ->
            val calls = AtomicInteger()
            val repository = AnimeTagDirectoryRepository(context) { _, _, _ ->
                when (calls.incrementAndGet()) {
                    1 -> response("Action")
                    2 -> error("controlled refresh failure")
                    else -> response("Drama")
                }
            }
            fun provider() = AnimeDiscoveryProvider.ANILIST
            assertEquals("Action", repository.read(provider()).tags.single().key)
            assertEquals("Action", repository.read(provider()).tags.single().key)
            assertEquals(1, calls.get())
            assertFailsWith<AnimeSourceException> { repository.read(provider(), forceRefresh = true) }
            assertEquals("Action", repository.read(provider()).tags.single().key)
            assertEquals(2, calls.get())
            assertEquals("Drama", repository.read(provider(), forceRefresh = true).tags.single().key)
            assertEquals("Drama", repository.read(provider()).tags.single().key)
            assertEquals(3, calls.get())
            // Douban retains its local directory and must not start this public transport.
            assertTrue(repository.read(AnimeDiscoveryProvider.DOUBAN).tags.isNotEmpty())
            assertEquals(3, calls.get())
        }
    }

    @Test
    fun cancelledReadCannotPublishAndTheNextRequestRemainsUsable() = runBlocking {
        fixture { context, _ ->
            val calls = AtomicInteger()
            val entered = CompletableDeferred<Unit>()
            val repository = AnimeTagDirectoryRepository(context) { _, _, _ ->
                if (calls.incrementAndGet() == 1) {
                    entered.complete(Unit)
                    awaitCancellation()
                }
                response("Drama")
            }
            val first = async { repository.read(AnimeDiscoveryProvider.ANILIST) }
            entered.await()
            first.cancelAndJoin()
            assertEquals("Drama", repository.read(AnimeDiscoveryProvider.ANILIST).tags.single().key)
            assertEquals(2, calls.get())
        }
    }

    @Test
    fun responseFromBeforeReviewedCleanupCannotReappear() = runBlocking {
        fixture { context, cache ->
            cache.write("cleanup-probe", "temporary", cache.generation)
            val reviewed = cache.auxiliaryOwner.snapshot().single()
            val generation = cache.generation
            val calls = AtomicInteger()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val repository = AnimeTagDirectoryRepository(context) { _, _, _ ->
                if (calls.incrementAndGet() == 1) {
                    entered.complete(Unit)
                    release.await()
                    response("Action")
                } else response("Drama")
            }
            supervisorScope {
                val pending = async { repository.read(AnimeDiscoveryProvider.ANILIST) }
                entered.await()
                assertNotNull(cache.auxiliaryOwner.remove(reviewed) { true })
                assertTrue(cache.generation > generation)
                release.complete(Unit)
                val failure = assertFailsWith<AnimeSourceException> { pending.await() }
                assertTrue(failure.message.orEmpty().contains("缓存已清理"))
            }
            assertEquals("Drama", repository.read(AnimeDiscoveryProvider.ANILIST).tags.single().key)
            assertEquals(2, calls.get())
        }
    }
}
