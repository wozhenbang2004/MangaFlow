package dev.mangaflow.anime.sources

import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.experience.contentCachePreferences
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.AtomicLong
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.storage.StorageAtomicFile
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.StorageLock
import dev.mangaflow.platform.storage.cacheDir
import dev.mangaflow.storage.AuxiliaryCacheEntry
import dev.mangaflow.storage.AuxiliaryCacheFiles
import dev.mangaflow.storage.AuxiliaryDiskCacheOwner
import dev.mangaflow.storage.StorageCacheStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.atomicfu.locks.synchronized

internal data class AnimeCachedDocument(val text: String, val savedAt: Long)

/** Disposable metadata, included in the application's reviewed cache cleanup. */
internal class AnimeMetadataCache(
    private val context: PlatformContext,
    private val persistenceScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    // A scheduling boundary for the actual atomic file write; the caller owns cancellation.
    private val diskWork: suspend (suspend () -> Unit) -> Unit = { it() },
) {
    private val directory = StorageFile(context.cacheDir, "anime-metadata")
    private val lock = Mutex() // serialized file operations and reviewed cleanup
    private val stateLock = StorageLock()
    private val backgroundSlots = Semaphore(4)
    private data class Publication(val key: String, val name: String, val document: AnimeCachedDocument,
        val generation: Long, val done: CompletableDeferred<Unit> = CompletableDeferred())
    private val pending = mutableMapOf<String, Publication>()
    private val epoch = AtomicLong()
    private val memory = LinkedHashMap<String, AnimeCachedDocument>()
    private val versions = mutableMapOf<String, Long>()
    private var revision = 0L
    private val files = AuxiliaryCacheFiles(directory) { Regex("[a-f0-9]{64}\\.json").matches(it) }
    private val policy get() = contentCachePreferences(context)
    val generation: Long get() = epoch.get()

    internal val auxiliaryOwner = object : AuxiliaryDiskCacheOwner {
        override val ownerId = "anime-metadata"
        override suspend fun snapshot(): List<AuxiliaryCacheEntry> = withContext(Dispatchers.IO) {
            // A user reviewing disk bytes must see writes already published before this review.
            synchronized(stateLock) { pending.values.map { it.done } }.forEach { it.await() }
            lock.withLock {
                val observed = synchronized(stateLock) { versions.toMap() }
                files.snapshot { observed[it] ?: 0L }
            }
        }
        override suspend fun remove(expected: AuxiliaryCacheEntry, canRemove: () -> Boolean): Long? = withContext(Dispatchers.IO) {
            lock.withLock {
                val observed = synchronized(stateLock) { versions[expected.key] ?: 0L }
                if (files.entry(expected.key, observed, verifyBytes = true) != expected) return@withLock null
                synchronized(stateLock) {
                    if ((versions[expected.key] ?: 0L) != observed || !canRemove()) return@synchronized null
                    epoch.incrementAndGet()
                    memory.remove(expected.key)
                    versions.remove(expected.key)
                    pending.remove(expected.key)
                    files.removeReviewed(expected)
                }
            }.also { if (it != null) StorageCacheStore.get(context).cacheWorkFinished() }
        }
    }

    init { StorageCacheStore.get(context).registerAuxiliaryOwner(auxiliaryOwner) }

    fun isFresh(document: AnimeCachedDocument, kind: ContentCacheKind): Boolean =
        isFresh(document.savedAt, kind)

    fun isFresh(savedAt: Long, kind: ContentCacheKind): Boolean =
        savedAt > 0L && wallTimeMillis() - savedAt in 0 until policy.freshMillis(kind)

    private fun cachedLocked(name: String): AnimeCachedDocument? {
        if (!policy.enabled) { memory.clear(); return null }
        memory.remove(name)?.takeIf(::usable)?.also { memory[name] = it }?.let { return it }
        // A just-published document can be read while its disposable file is still queued.
        return pending[name]?.takeIf { it.generation == generation }?.document?.takeIf(::usable)
    }

    suspend fun read(key: String): AnimeCachedDocument? = withContext(Dispatchers.IO) {
        val name = name(key)
        synchronized(stateLock) { cachedLocked(name) }?.let { return@withContext it }
        lock.withLock {
            synchronized(stateLock) { cachedLocked(name) }?.let { return@withLock it }
            if (!policy.enabled || !policy.storeOnDisk) return@withLock null
            val file = StorageAtomicFile(StorageFile(directory, name))
            if (!file.baseFile.exists() && !StorageFile(file.baseFile.path + ".bak").exists()) return@withLock null
            val result = try {
                require(file.baseFile.length() <= MAX_DOCUMENT_BYTES)
                val text = file.openRead().use { stream ->
                    val chunks = mutableListOf<ByteArray>()
                    val buffer = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        require(total.toLong() + count <= MAX_DOCUMENT_BYTES)
                        chunks += buffer.copyOf(count)
                        total += count
                    }
                    ByteArray(total).also { bytes ->
                        var offset = 0
                        chunks.forEach { chunk -> chunk.copyInto(bytes, offset); offset += chunk.size }
                    }.decodeToString()
                }
                val json = JSONObject(text)
                require(json.getString("key") == key && json.getInt("version") == 1)
                AnimeCachedDocument(json.getString("document"), json.getLong("savedAt")).takeIf(::usable)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
            synchronized(stateLock) {
                // Network publication may have completed while the old disk copy was read.
                cachedLocked(name) ?: result?.takeIf { policy.enabled && policy.storeOnDisk }
                    ?.also { remember(name, it) }
            }
        }
    }

    private fun publish(key: String, text: String, requestedGeneration: Long): Publication? {
        if (text.encodeToByteArray().size > MAX_DOCUMENT_BYTES) return null
        val name = name(key)
        return synchronized(stateLock) {
            if (!policy.enabled || requestedGeneration != generation) return@synchronized null
            val document = AnimeCachedDocument(text, wallTimeMillis())
            remember(name, document)
            if (!policy.storeOnDisk) {
                pending.remove(name)
                return@synchronized null
            }
            Publication(key, name, document, requestedGeneration).also { pending[name] = it }
        }
    }

    private fun current(plan: Publication): Boolean = synchronized(stateLock) {
        policy.enabled && policy.storeOnDisk && plan.generation == generation && pending[plan.name] === plan
    }

    private fun finish(plan: Publication) {
        synchronized(stateLock) { if (pending[plan.name] === plan) pending.remove(plan.name) }
        plan.done.complete(Unit)
    }

    private suspend fun persist(plan: Publication) {
        try {
            lock.withLock {
                if (!current(plan)) return@withLock
                val encoded = JSONObject().put("key", plan.key).put("version", 1)
                    .put("savedAt", plan.document.savedAt).put("document", plan.document.text).toString().encodeToByteArray()
                if (encoded.size > MAX_DOCUMENT_BYTES) return@withLock
                val file = StorageAtomicFile(StorageFile(directory, plan.name))
                try {
                    diskWork {
                        // Recheck after a queued/delayed write gets its actual storage turn.
                        if (current(plan)) {
                            val output = file.startWrite()
                            try { output.write(encoded); file.finishWrite(output); files.changed(plan.name) }
                            catch (failure: Exception) { file.failWrite(output); throw failure }
                            trimDisk()
                        }
                    }
                } finally { StorageCacheStore.get(context).cacheWorkFinished() }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { /* Metadata remains usable if its disposable copy cannot be saved. */ }
        finally { finish(plan) }
    }

    // Other cache users still wait for eligible persistence; a newer publication supersedes an old plan.
    suspend fun write(key: String, text: String, requestedGeneration: Long) = withContext(Dispatchers.IO) {
        publish(key, text, requestedGeneration)?.let { persist(it) }
        Unit
    }

    /** Display-critical catalogue results need not await atomic file I/O and directory trimming. */
    suspend fun writeForDisplay(key: String, text: String, requestedGeneration: Long) = withContext(Dispatchers.IO) {
        val plan = publish(key, text, requestedGeneration) ?: return@withContext
        if (!backgroundSlots.tryAcquire()) {
            // Preserve persistence under sustained load instead of dropping queued entries.
            persist(plan)
            return@withContext
        }
        persistenceScope.launch { persist(plan) }.invokeOnCompletion {
            finish(plan)
            backgroundSlots.release()
        }
        Unit
    }

    private fun usable(value: AnimeCachedDocument) = wallTimeMillis() - value.savedAt in 0..policy.retentionMillis

    private fun remember(name: String, value: AnimeCachedDocument) {
        memory.remove(name)
        memory[name] = value
        versions[name] = ++revision
        val maxBytes = ExperiencePolicyStore.get(context).state.value.runtime.catalogMemoryMiB * 1024L * 1024L
        while (memory.size > policy.snapshotMemoryEntries || memory.values.sumOf { it.text.length.toLong() * 2 } > maxBytes) {
            val eldest = memory.keys.firstOrNull() ?: break
            memory.remove(eldest)
            versions.remove(eldest)
        }
    }

    private fun trimDisk() {
        val observed = synchronized(stateLock) { versions.toMap() }
        val snapshot = files.snapshot { observed[it] ?: 0L }.sortedBy { it.modifiedAt }
        var bytes = snapshot.sumOf { it.bytes }
        snapshot.forEach { entry ->
            val current = policy
            if (bytes > current.snapshotDiskMiB * 1024L * 1024L || ExperiencePolicyStore.get(context).state.value.runtime.automaticCleanup &&
                wallTimeMillis() - entry.modifiedAt > current.retentionMillis) {
                val version = synchronized(stateLock) { versions[entry.key] ?: 0L }
                if (files.entry(entry.key, version, verifyBytes = true) == entry) {
                    synchronized(stateLock) {
                        if ((versions[entry.key] ?: 0L) == version) bytes -= files.removeReviewed(entry)
                    }
                }
            }
        }
    }

    private fun name(key: String) = sha256(key.encodeToByteArray()).joinToString("") {
        it.toUByte().toString(16).padStart(2, '0')
    } + ".json"

    companion object {
        private const val MAX_DOCUMENT_BYTES = 8L * 1024 * 1024
        private val instancesLock = StorageLock()
        private val instances = mutableMapOf<String, AnimeMetadataCache>()
        fun get(context: PlatformContext): AnimeMetadataCache = synchronized(instancesLock) {
            instances.getOrPut(context.cacheDir.path) { AnimeMetadataCache(context) }
        }
    }
}
