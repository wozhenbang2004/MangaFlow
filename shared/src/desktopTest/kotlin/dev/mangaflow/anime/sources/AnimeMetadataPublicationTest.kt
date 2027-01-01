package dev.mangaflow.anime.sources

import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.anime.AnimeDocumentCodec
import dev.mangaflow.json.JSONObject
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Actual cache and disposable local files; only the storage scheduling boundary is delayed. */
class AnimeMetadataPublicationTest {
    private class DiskTurn {
        val delay = AtomicBoolean(false)
        val fail = AtomicBoolean(false)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        suspend fun run(write: suspend () -> Unit) {
            if (delay.compareAndSet(true, false)) {
                entered.complete(Unit)
                release.await()
            }
            if (fail.compareAndSet(true, false)) error("controlled disposable file failure")
            write()
        }
    }

    private suspend fun fixture(block: suspend (PlatformContext, CoroutineScope, AnimeMetadataCache, DiskTurn) -> Unit) {
        val root = Files.createTempDirectory("kayo-metadata-test").toFile()
        val data = root.resolve("data").apply { mkdirs() }
        val cacheDir = root.resolve("cache").apply { mkdirs() }
        val context = object : PlatformContext(data.absolutePath, cacheDir.absolutePath) {}
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val turn = DiskTurn()
        val cache = AnimeMetadataCache(context, scope, turn::run)
        try { withTimeout(10_000L) { block(context, scope, cache, turn) } }
        finally {
            turn.release.complete(Unit)
            withContext(NonCancellable) { scope.coroutineContext[Job]?.cancelAndJoin() }
            root.deleteRecursively()
        }
    }

    @Test
    fun displayPublicationAndMemoryHitsDoNotWaitForDelayedDisk() = runBlocking {
        fixture { _, _, cache, turn ->
            cache.write("already-present", "cached", cache.generation)
            turn.delay.set(true)
            cache.writeForDisplay("fresh", "new result", cache.generation)
            turn.entered.await()
            // The old shared lock would make both memory reads wait for disk.
            assertEquals("new result", cache.read("fresh")?.text)
            assertEquals("cached", cache.read("already-present")?.text)
            assertFalse(turn.release.isCompleted)
            turn.release.complete(Unit)
            assertEquals(2, cache.auxiliaryOwner.snapshot().size)
        }
    }

    @Test
    fun decodedDoubanClassificationAndPageCanBePresentedDuringDelayedDisk() = runBlocking {
        fixture { _, scope, cache, turn ->
            val html = """
                <html><head><title>验收动画</title></head><body>
                <div id="content"><h1><span property="v:itemreviewed">验收动画</span></h1>
                <div id="info"><span property="v:genre">动画</span></div></div>
                </body></html>
            """.trimIndent()
            val decoded = DoubanAnimeParser.detail(html, animePublicUrl("https://movie.douban.com/subject/12345/"), "12345")
            assertTrue(decoded.animation)
            turn.delay.set(true)
            // This is the actual encoded-publication path invoked by readSubject before
            // searchWithPreview calls onVerified. No site or account is contacted.
            val ready = scope.async {
                cache.publishDoubanSubjectForDisplay("verified-subject", decoded, cache.generation)
                decoded.subject
            }
            turn.entered.await()
            val subject = withTimeout(3_000L) { ready.await() }
            assertEquals("douban:12345", subject.id)
            assertFalse(turn.release.isCompleted)
            val cached = JSONObject(assertNotNull(cache.read("verified-subject")).text)
            assertTrue(cached.getBoolean("animation"))
            assertEquals(subject.id, AnimeDocumentCodec.subject(cached.getJSONObject("subject")).id)

            // The final search page uses the same existing bounded publication mechanism.
            val page = JSONObject().put("page", 1).put("verifiedId", subject.id).toString()
            cache.writeForDisplay("verified-page", page, cache.generation)
            assertEquals(page, cache.read("verified-page")?.text)
            assertFalse(turn.release.isCompleted)
            turn.release.complete(Unit)
            assertEquals(2, cache.auxiliaryOwner.snapshot().size)
        }
    }

    @Test
    fun newerPublicationWinsBeforeAndAfterDiskCompletes() = runBlocking {
        fixture { context, scope, cache, turn ->
            turn.delay.set(true)
            cache.writeForDisplay("same-key", "older", cache.generation)
            turn.entered.await()
            cache.writeForDisplay("same-key", "newer", cache.generation)
            assertEquals("newer", cache.read("same-key")?.text)
            turn.release.complete(Unit)
            assertEquals(1, cache.auxiliaryOwner.snapshot().size)
            val cold = AnimeMetadataCache(context, scope)
            assertEquals("newer", cold.read("same-key")?.text)
        }
    }

    @Test
    fun reviewedCleanupRejectsAnOlderGenerationQueuedBehindIt() = runBlocking {
        fixture { context, scope, cache, turn ->
            cache.write("remove-me", "old disk copy", cache.generation)
            val expected = cache.auxiliaryOwner.snapshot().single()
            val oldGeneration = cache.generation
            turn.delay.set(true)
            cache.writeForDisplay("busy", "another result", oldGeneration)
            turn.entered.await()
            // Start cleanup on IO undispatched, so its lock request is queued before the next write.
            withContext(Dispatchers.IO) {
                val remove = async(start = CoroutineStart.UNDISPATCHED) {
                    cache.auxiliaryOwner.remove(expected) { true }
                }
                cache.writeForDisplay("queued", "before cleanup", oldGeneration)
                turn.release.complete(Unit)
                assertNotNull(remove.await())
            }
            assertTrue(cache.generation > oldGeneration)
            cache.writeForDisplay("stale-after-clear", "old network response", oldGeneration)
            assertNull(cache.read("stale-after-clear"))
            cache.auxiliaryOwner.snapshot()
            val cold = AnimeMetadataCache(context, scope)
            assertNull(cold.read("remove-me"))
            assertNull(cold.read("queued"))
            assertEquals("another result", cold.read("busy")?.text)
        }
    }

    @Test
    fun staleReviewedEntryDoesNotDeleteAReplacement() = runBlocking {
        fixture { context, scope, cache, turn ->
            cache.write("replacement", "old disk copy", cache.generation)
            val expected = cache.auxiliaryOwner.snapshot().single()
            val generation = cache.generation
            turn.delay.set(true)
            cache.writeForDisplay("replacement", "new memory", generation)
            turn.entered.await()
            withContext(Dispatchers.IO) {
                val remove = async(start = CoroutineStart.UNDISPATCHED) {
                    cache.auxiliaryOwner.remove(expected) { true }
                }
                turn.release.complete(Unit)
                assertNull(remove.await())
            }
            assertEquals(generation, cache.generation)
            cache.auxiliaryOwner.snapshot()
            assertEquals("new memory", AnimeMetadataCache(context, scope).read("replacement")?.text)
        }
    }

    @Test
    fun storageFailureRetainsPublishedResultAndAllowsRetry() = runBlocking {
        fixture { context, scope, cache, turn ->
            turn.fail.set(true)
            cache.writeForDisplay("result", "usable", cache.generation)
            assertEquals("usable", cache.read("result")?.text)
            assertTrue(cache.auxiliaryOwner.snapshot().isEmpty())
            cache.writeForDisplay("result", "retry", cache.generation)
            assertEquals(1, cache.auxiliaryOwner.snapshot().size)
            assertEquals("retry", AnimeMetadataCache(context, scope).read("result")?.text)
        }
    }

    @Test
    fun boundedQueueCancellationDoesNotOverwriteLaterPublication() = runBlocking {
        fixture { context, scope, cache, turn ->
            turn.delay.set(true)
            repeat(4) { cache.writeForDisplay("busy-$it", "valid", cache.generation) }
            turn.entered.await()
            withContext(Dispatchers.IO) {
                // Four deferred slots are held. A fifth write takes the synchronous backpressure path.
                val cancelled = async(start = CoroutineStart.UNDISPATCHED) {
                    cache.writeForDisplay("retry", "cancelled", cache.generation)
                }
                assertEquals("cancelled", cache.read("retry")?.text)
                assertFalse(cancelled.isCompleted)
                cancelled.cancelAndJoin()
            }
            turn.release.complete(Unit)
            cache.auxiliaryOwner.snapshot()
            cache.writeForDisplay("retry", "latest", cache.generation)
            cache.auxiliaryOwner.snapshot()
            assertEquals("latest", AnimeMetadataCache(context, scope).read("retry")?.text)
        }
    }
}
