package dev.mangaflow.anime.sources

import dev.mangaflow.anime.AnimeLibraryStore
import dev.mangaflow.anime.AnimeSourceCatalog
import dev.mangaflow.anime.AnimeSourceTitle
import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.contentCachePreferences
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal val AnimeSourceException.stopsAutomaticDiscovery: Boolean
    get() = requiresAccessCheck || stage == AnimeSourceStage.AUTH || retryAfterSeconds > 0 ||
        httpStatus == 429 || httpStatus == 503

/** Reuse raw source evidence only. Media resolution and parser authorization remain provider-owned. */
internal class AnimeSourceReadCache(
    private val context: PlatformContext,
    private val currentRevision: (String) -> String?,
) {
    private val metadata = AnimeMetadataCache.get(context)
    private val library by lazy { AnimeLibraryStore.get(context) }
    private val laneLock = SynchronizedObject()
    private class SourceLane(val mutex: Mutex = Mutex(), var pause: AnimeReadPause? = null, var revision: String? = null)
    private val sourceLanes = mutableMapOf<String, SourceLane>()
    val restoreEpoch get() = library.state.value.restoreEpoch
    private val diskCatalogues = AnimeSourceCatalogueCache(metadata)
    private val searches = Reads<List<AnimeSourceTitle>>(context, ContentCacheKind.SEARCH)
    private val catalogues = Reads<AnimeSourceCatalog>(context, ContentCacheKind.DETAILS)

    internal class ReadTimeout(val budget: Long, message: String) : IllegalStateException(message)

    private data class Owner(val sourceId: String, val revision: String,
        val route: DownloadRouteSnapshot, val generation: Long, val restoreEpoch: Long)
    private data class Key(val owner: Owner, val query: String? = null, val page: Int? = null,
        val catalogId: String? = null, val catalogUrl: String? = null)

    private fun owner(provider: AnimeProvider) = Owner(provider.id, provider.revision,
        DownloadRoutingStore.activeSourceSnapshot(provider.id, DownloadCategory.ANIME), metadata.generation, restoreEpoch)

    private fun checkCurrent(owner: Owner) {
        check(currentRevision(owner.sourceId) == owner.revision) { "来源已更新或停用，请重新读取。" }
        if (DownloadRoutingStore.activeSourceSnapshot(owner.sourceId, DownloadCategory.ANIME) != owner.route)
            throw DownloadRouteException("来源网络线路已变化，请重新读取。")
        check(restoreEpoch == owner.restoreEpoch) { "追番记录已恢复，请重新读取。" }
        check(metadata.generation == owner.generation) { "番剧资料缓存已更新，请重新读取。" }
    }

    // Only actual network reads occupy the provider lane. Cache hits and callers
    // joining an identical read do not consume permits, and playback never enters it.
    private suspend fun <T> fetch(owner: Owner, stage: AnimeSourceStage, request: suspend () -> T): T {
        val lane = synchronized(laneLock) { sourceLanes.getOrPut(owner.sourceId) { SourceLane() } }
        return lane.mutex.withLock {
            checkCurrent(owner)
            // The provider lane is revision-owned. The HTTP origin's own deadline
            // still applies independently across route, library and cache changes.
            lane.pause?.let { pause ->
                val now = monotonicTimeMillis()
                if (lane.revision == owner.revision && pause.until > now)
                    throw pause.failure(owner.sourceId, stage, now)
                lane.pause = null
            }
            try {
                request().also { checkCurrent(owner) }
            } catch (failure: AnimeSourceException) {
                checkCurrent(owner)
                lane.revision = owner.revision
                lane.pause = failure.readPause()
                throw failure
            }
        }
    }

    suspend fun latest(provider: AnimeProvider, page: Int): List<AnimeSourceTitle> = withContext(Dispatchers.Default) {
        fetch(owner(provider), AnimeSourceStage.CATALOG) { provider.latest(page) }
    }

    suspend fun search(provider: AnimeProvider, query: String, page: Int,
        forceRefresh: Boolean, timeoutMillis: Long, onCached: (() -> Unit)? = null): List<AnimeSourceTitle> = withContext(Dispatchers.Default) {
        val key = Key(owner(provider), query = query, page = page)
        searches.read(key, forceRefresh, { checkCurrent(key.owner) }, timeoutMillis, { rows ->
            // An empty response can be transient. Share it with concurrent readers only.
            if (rows.isEmpty()) null else rows.sumOf(::titleBytes)
        }, onCached) {
            fetch(key.owner, AnimeSourceStage.SEARCH) {
                withTimeoutOrNull(timeoutMillis) { provider.search(query, page) }
                    ?: throw ReadTimeout(timeoutMillis, "来源搜索超时，请重试。")
            }.also { rows ->
                check(rows.all { it.sourceId == provider.id &&
                    (it.sourceRevision == null || it.sourceRevision == key.owner.revision) }) {
                    "来源搜索身份已变化，请重新读取。"
                }
            }
        }
    }

    suspend fun cachedCatalog(provider: AnimeProvider, title: AnimeSourceTitle): AnimeSourceCatalog? =
        withContext(Dispatchers.Default) {
            val owner = owner(provider)
            checkCurrent(owner)
            val cached = catalogues.retained(Key(owner, catalogId = title.id, catalogUrl = title.url))
                ?: diskCatalogues.read(title, owner.revision, owner.route)
            checkCurrent(owner)
            cached
        }

    suspend fun catalog(provider: AnimeProvider, title: AnimeSourceTitle,
        forceRefresh: Boolean): AnimeSourceCatalog = withContext(Dispatchers.Default) {
        val owner = owner(provider)
        // Refresh a saved native identity with this provider revision, without changing its id or URL.
        val requested = title.copy(sourceRevision = owner.revision)
        val key = Key(owner, catalogId = title.id, catalogUrl = title.url)
        catalogues.read(key, forceRefresh, { checkCurrent(key.owner) }, 15_000L, { catalog ->
            if (catalog.notice != null || catalog.episodes.isEmpty()) null else
                titleBytes(catalog.title) + catalog.description.length.toLong() * 2 + catalog.episodes.sumOf { episode ->
                    128L + 2L * (episode.id.length.toLong() + episode.title.length + episode.url.length +
                        episode.group.length + episode.edition.length + (episode.playbackData?.length ?: 0))
                }
        }) {
            fetch(owner, AnimeSourceStage.CATALOG) {
                withTimeoutOrNull(15_000L) { provider.catalog(requested) }
                    ?: throw ReadTimeout(15_000L, "来源目录读取超时，请重试。")
            }.also { catalog ->
                check(catalog.title.sourceId == provider.id && catalog.title.id == title.id && catalog.title.url == title.url &&
                    (catalog.title.sourceRevision == null || catalog.title.sourceRevision == key.owner.revision)) {
                    "来源目录身份已变化，请重新读取。"
                }
            }
        }
    }

    suspend fun persistCatalog(provider: AnimeProvider, catalog: AnimeSourceCatalog,
        route: DownloadRouteSnapshot?, generation: Long) = withContext(Dispatchers.Default) {
        if (route == null || generation != metadata.generation || !contentCachePreferences(context).storeOnDisk)
            return@withContext
        try { diskCatalogues.write(catalog, provider.revision, route, generation) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { /* Cache failures do not invalidate the visible directory. */ }
    }

    private fun titleBytes(title: AnimeSourceTitle): Long = 128L + 2L * (
        title.sourceId.length.toLong() + title.id.length + title.title.length + title.url.length +
            title.coverUrl.length + title.updateText.length + title.ratingText.length +
            (title.sourceRevision?.length ?: 0) + title.externalIds.entries.sumOf { it.key.length.toLong() + it.value.length })

    /** Like manga's source search cache, concurrent readers share a completed read without detached jobs. */
    private class Reads<T>(private val context: PlatformContext, private val kind: ContentCacheKind) {
        private data class Entry<T>(val value: T, val savedAt: Long, val version: Long, val bytes: Long)
        private class Gate<T>(val mutex: Mutex = Mutex(), var users: Int = 0,
            var completed: Long = 0L, var outcome: Result<T>? = null)
        private val lock = SynchronizedObject()
        private val entries = LinkedHashMap<Key, Entry<T>>()
        private val gates = mutableMapOf<Key, Gate<T>>()
        private var generation = -1L
        private var version = 0L

        fun retained(key: Key): T? = synchronized(lock) {
            val policy = contentCachePreferences(context)
            val value = entries[key]
            value?.takeIf { policy.enabled && wallTimeMillis() - it.savedAt in 0..policy.retentionMillis }?.value
        }

        suspend fun read(key: Key, forceRefresh: Boolean, checkCurrent: () -> Unit, timeoutMillis: Long,
            cacheBytes: (T) -> Long?, onCached: (() -> Unit)? = null, fetch: suspend () -> T): T {
            val (gate, requestedVersion) = synchronized(lock) {
                val policy = contentCachePreferences(context)
                if (!policy.enabled || generation < key.owner.generation) entries.clear()
                generation = maxOf(generation, key.owner.generation)
                gates.getOrPut(key) { Gate() }.also { it.users++ } to version
            }
            try {
                return gate.mutex.withLock {
                    checkCurrent()
                    // The joining reader may outlive a disabled, full or invalidated LRU.
                    // A cancellation never publishes a result: the next live reader takes over.
                    val joined = synchronized(lock) { gate.outcome?.takeIf { gate.completed > requestedVersion } }
                    val timeout = joined?.exceptionOrNull() as? ReadTimeout
                    if (joined != null && (timeout == null || timeout.budget >= timeoutMillis))
                        return@withLock joined.getOrThrow()
                    val cached = synchronized(lock) {
                        val policy = contentCachePreferences(context)
                        if (!policy.enabled) entries.clear()
                        entries[key]?.takeIf { value ->
                            policy.enabled && (value.version > requestedVersion || !forceRefresh &&
                                wallTimeMillis() - value.savedAt in 0L until policy.freshMillis(kind))
                        }?.also { entries.remove(key); entries[key] = it }?.value
                    }
                    if (cached != null) {
                        checkCurrent()
                        onCached?.invoke()
                        return@withLock cached
                    }
                    val result = try { fetch() }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (failure: Exception) {
                        synchronized(lock) {
                            gate.completed = ++version
                            gate.outcome = Result.failure(failure)
                        }
                        throw failure
                    }
                    checkCurrent()
                    val bytes = cacheBytes(result)
                    synchronized(lock) {
                        val policy = contentCachePreferences(context)
                        // Search and catalogue each own half of the configured metadata memory allowance.
                        val maxBytes = ExperiencePolicyStore.get(context).state.value.runtime.catalogMemoryMiB * 512L * 1024L
                        gate.completed = ++version
                        gate.outcome = Result.success(result)
                        if (bytes != null && bytes <= maxBytes && policy.enabled && generation == key.owner.generation) {
                            val entry = Entry(result, wallTimeMillis(), gate.completed, bytes)
                            entries.remove(key)
                            entries[key] = entry
                            while (entries.size > policy.snapshotMemoryEntries || entries.values.sumOf { it.bytes } > maxBytes) {
                                entries.remove(entries.keys.first())
                            }
                        }
                    }
                    result
                }
            } finally {
                synchronized(lock) {
                    gate.users--
                    if (gate.users == 0 && gates[key] === gate) gates.remove(key)
                }
            }
        }
    }
}
