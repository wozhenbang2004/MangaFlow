package dev.mangaflow.storage

import dev.mangaflow.anime.cloud.DriveBook
import dev.mangaflow.anime.cloud.DriveBookFailure
import dev.mangaflow.net.writeRelayBinding
import dev.mangaflow.net.readRelayBinding

import dev.mangaflow.platform.PlatformContext as Context
import dev.mangaflow.platform.storage.*
import dev.mangaflow.platform.storage.StorageFile as File
import dev.mangaflow.platform.storage.StorageAtomicFile as AtomicFile
import dev.mangaflow.platform.ConcurrentMap
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.sha256File
import okio.HashingSource
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.synchronized
import kotlin.concurrent.Volatile
import okio.IOException
import okio.FileSystem
import okio.SYSTEM
import okio.Path.Companion.toPath
import okio.buffer
import okio.openZip
import okio.use as useOkio
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.Manga
import dev.mangaflow.data.Page
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.plugins.resolveScriptPage
import dev.mangaflow.data.plugins.materializeScriptPage
import dev.mangaflow.data.plugins.protectScriptPageHeaders
import dev.mangaflow.data.plugins.restoreScriptPageHeaders
import dev.mangaflow.data.plugins.scriptImageOwner
import dev.mangaflow.data.plugins.ScriptImageRefreshRequired
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.data.sources.JmDownloadSession
import dev.mangaflow.data.sources.createJmDownloadSession
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadProxyType
import dev.mangaflow.net.DownloadProxyEndpoint
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.checked
import dev.mangaflow.net.NetworkClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout


/** Completion of the requested queue mutation, including the writer or metadata handoff. */
enum class DownloadCommandResult { ACCEPTED, SAVED, FAILED, CANCELLED, CHANGED }

enum class DownloadStatus { QUEUED, RUNNING, WAITING, PAUSED, COMPLETED, FAILED }

internal data class OfflineFileReport(
    val pages: Int, val missing: Int, val examples: List<Int>, val matched: Int,
)

data class DownloadEntry(
    val id: String,
    val manga: Manga,
    val chapter: Chapter,
    val status: DownloadStatus,
    val completedPages: Int,
    val totalPages: Int,
    val downloadedBytes: Long,
    val error: String = "",
    val createdAt: Long = wallTimeMillis(),
    val needsSourceRefresh: Boolean = false,
    val routingError: Boolean = false,
    val progress: DownloadProgress = DownloadProgress(),
    val postAction: ChapterDownloadPostAction? = null,
    val canRepairLocal: Boolean = false,
)

/** One immutable publication. Only a page sample may reuse the previous directory.
 * Rows and their index always come from the same publication, even across a delete/retry. */
internal class DownloadQueueSnapshot private constructor(
    private val rows: List<DownloadEntry>,
    private val positions: Map<String, Int>,
    val directory: List<DownloadEntry>,
    private val mangaPositions: MangaPositions,
) : AbstractList<DownloadEntry>(), RandomAccess {
    constructor(rows: List<DownloadEntry> = emptyList()) : this(rows, buildMap {
        rows.forEachIndexed { index, entry -> put(entry.id, index) }
    }, rows, MangaPositions())

    override val size: Int get() = rows.size
    override fun get(index: Int): DownloadEntry = rows[index]

    fun find(id: String): DownloadEntry? = positions[id]?.let(rows::get)

    // Cold initial UI uses its existing scan; the observer prepares the reusable index off Main.
    fun mangaEntries(mangaId: String): List<DownloadEntry> {
        val indexed = mangaPositions.current() ?: return rows.filter { it.manga.id == mangaId }
        return indexed[mangaId].orEmpty().map(rows::get)
    }

    suspend fun observedMangaEntries(mangaId: String): List<DownloadEntry> =
        mangaPositions.prepare(rows)[mangaId].orEmpty().map(rows::get)

    fun progressFor(captured: DownloadEntry): DownloadEntry {
        val index = positions[captured.id] ?: return captured
        return if (directory[index] == captured) rows[index] else captured
    }

    fun updated(entry: DownloadEntry, progressOnly: Boolean): DownloadQueueSnapshot? {
        val index = positions[entry.id] ?: return null
        val next = rows.toMutableList()
        next[index] = entry
        // Only the row positions are shared. Progress always comes from the reader's own rows.
        val scoped = if (rows[index].manga.id == entry.manga.id) mangaPositions else MangaPositions()
        return DownloadQueueSnapshot(next, positions, if (progressOnly) directory else next, scoped)
    }

    private class MangaPositions {
        private val indexed = atomic<Map<String, List<Int>>?>(null)

        fun current(): Map<String, List<Int>>? = indexed.value

        suspend fun prepare(rows: List<DownloadEntry>): Map<String, List<Int>> {
            indexed.value?.let { return it }
            return withContext(Dispatchers.Default) {
                indexed.value?.let { return@withContext it }
                val offsets = rows.indices.groupBy { index ->
                    if (index % 256 == 0) ensureActive()
                    rows[index].manga.id
                }
                ensureActive()
                if (indexed.compareAndSet(null, offsets)) offsets else checkNotNull(indexed.value)
            }
        }
    }
}

internal data class DownloadRecord(
    val entry: DownloadEntry,
    val pages: List<Page>,
    val headers: Map<String, String>,
    val workId: String = "",
    val generation: String = randomUuid(),
    val route: DownloadRouteSnapshot? = null,
    val networkAttempts: Int = 0,
    val localDigests: List<String> = emptyList(),
    val pageProofs: Map<Int, DownloadPageProof> = emptyMap(),
)

/** Exact prepared manifest ownership, used only to settle a cancellation at handoff. */
internal data class PreparedChapterCommit(val id: String, val generation: String, val workId: String)

/** Only a fresh manual choice may gain an owner proven by the original store. */
internal sealed interface ManualChapterOwnerEvidence {
    data object Replaced : ManualChapterOwnerEvidence
    data class Current(val entry: DownloadEntry, val durableOwner: ChapterOfflineOwner?) : ManualChapterOwnerEvidence
}

/** Durable chapter manifests paired with WorkManager's persistent scheduler. */
class DownloadStore private constructor(context: Context) {
    private val context = context.applicationContext
    private val root = File(this.context.filesDir, "chapter-downloads")
    private val scheduler = DownloadScheduler(this.context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = StorageLock()
    private val records = linkedMapOf<String, DownloadRecord>()
    private val writers = mutableMapOf<String, ChapterWriter>()
    private val pageTransfers = mutableMapOf<PageTransferKey, Deferred<Page?>>()
    private val foregroundPageUsers = mutableMapOf<PageTransferKey, Int>()
    private val transferFailures = mutableMapOf<String, TransferFailure>()
    private val pageProgress = mutableMapOf<PageTransferKey, DownloadPageProgress>()
    private val pageTransferRates = mutableMapOf<PageTransferKey, TransferRate>()
    private val admissionWaits = mutableMapOf<String, MutableMap<String, Pair<DownloadWaitReason, Long?>>>()
    private val transferRates = mutableMapOf<String, TransferRate>()
    private val chapterChanges = ConcurrentMap<String, Mutex>()
    private val availablePages = mutableMapOf<String, MutableSet<Int>>()
    private val readerPositions = mutableMapOf<String, Int>()
    private val restoredMetadata = mutableSetOf<String>()
    private val validationLocks = ConcurrentMap<String, Mutex>()
    private val validatedGenerations = mutableMapOf<String, String>()
    // The actual generation restored from a manifest or committed to one. Do not
    // infer durability from a generation synthesized by readRecord or publication.
    private val persistedGenerations = mutableMapOf<String, String>()
    private val verifiedPageFiles = linkedMapOf<PageTransferKey, VerifiedPageFile>()
    // A read-only scan must not edit a manifest. Keep failed comparisons in
    // memory so the next read or explicit retry cannot trust the same timestamp.
    private val mismatches = mutableMapOf<String, MutableMap<Int, String>>()
    private val reconcileLock = Mutex()
    private val pageWriteVersions = mutableMapOf<String, MutableMap<Int, Long>>()
    private val _entries = MutableStateFlow(DownloadQueueSnapshot())
    internal val queue = _entries.asStateFlow()
    val entries: StateFlow<List<DownloadEntry>> = queue
    private val initialized = CompletableDeferred<Unit>()
    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** Physical offline storage, including manifests and retained transfer parts; never a cache target. */
    internal suspend fun storageBytes(): Long {
        awaitReady()
        return measureOfflineBytes(root)
    }

    /** Native background budgets can expire; persisted unfinished work resumes on app activation. */
    fun resumePendingDownloads() {
        scope.launch { awaitReady(); reconcileRestoredRecords() }
    }

    init {
        scope.launch {
            try {
                root.mkdirs()
                root.listFiles()?.filter(File::isDirectory)?.forEach { directory ->
                    if (directory.name.startsWith(IMPORT_DIRECTORY_PREFIX)) {
                        directory.deleteRecursively()
                        return@forEach
                    }
                    restoreChapter(directory.name, publishRestored = false)
                }
                synchronized(lock) { publish() }
                // Global readiness covers manifests only. Image validation follows on IO;
                // a reader can restore its one manifest even before this scan finishes.
                initialized.complete(Unit)
                _loading.value = false
                reconcileRestoredRecords()
            } finally {
                initialized.complete(Unit)
                _loading.value = false
            }
        }
    }

    internal suspend fun awaitReady() = initialized.await()

    internal fun mangaEntries(mangaId: String): List<DownloadEntry> = queue.value.mangaEntries(mangaId)

    fun observeManga(mangaId: String): Flow<List<DownloadEntry>> = queue
        .map { it.observedMangaEntries(mangaId) }.distinctUntilChanged()

    fun observeChapter(mangaId: String, chapterId: String): Flow<DownloadEntry?> {
        val id = chapterKey(mangaId, chapterId)
        return queue.map { it.find(id) }.distinctUntilChanged()
    }

    /** Only this exact page can advance a reader's no-progress deadline; siblings cannot lend bytes. */
    fun observePageTransfer(mangaId: String, chapterId: String, index: Int,
        expectedPage: Page? = null): Flow<DownloadProgress?> {
        val id = chapterKey(mangaId, chapterId)
        return queue.map { published -> synchronized(lock) {
            val visible = published.find(id) ?: return@synchronized null
            val record = records[id]?.takeIf { it.entry.status in ACTIVE_STATUSES &&
                it.generation == visible.progress.generation && it.workId == visible.progress.workId }
                ?: return@synchronized null
            val page = record.pages.getOrNull(index) ?: return@synchronized null
            if (expectedPage != null && pageManifestIdentity(page) != pageManifestIdentity(expectedPage))
                return@synchronized null
            val key = PageTransferKey(id, record.generation, index)
            val sample = pageProgress[key] ?: return@synchronized null
            val clock = pageTransferRates[key] ?: return@synchronized null
            DownloadProgress(phase = sample.phase, pageIndex = index, activePages = 1,
                receivedBytes = sample.receivedBytes + sample.retainedBytes,
                transferredBytes = clock.transferred, expectedBytes = sample.expectedBytes,
                updatedAt = clock.updatedAt, phaseStartedAt = clock.phaseStartedAt,
                lastProgressAt = clock.lastProgressAt, routeLabel = record.entry.progress.routeLabel,
                workId = record.workId, generation = record.generation, transferId = clock.identity)
        } }.distinctUntilChanged()
    }

    private suspend fun restoreChapter(id: String, publishRestored: Boolean = true) = withContext(Dispatchers.IO) {
        if (!id.matches(SHA256_HEX)) return@withContext
        chapterChanges.getOrPut(id) { Mutex() }.withLock {
            if (synchronized(lock) { id in restoredMetadata || id in records }) return@withLock
            val folder = directory(id)
            var persistedGeneration: String? = null
            val restored = runCatching {
                val json = JSONObject(AtomicFile(File(folder, "manifest.json")).openRead().bufferedReader().use { it.readText() })
                val writtenGeneration = json.opt("generation") as? String
                readRecord(json).takeIf { it.entry.id == id }?.let { record ->
                    val owner = scriptImageOwner(record.entry.manga.id, record.entry.chapter.id)
                    var needsRefresh = false
                    val pages = record.pages.map { page ->
                        try { restoreScriptPageHeaders(context, owner, page) }
                        catch (_: Exception) { needsRefresh = true; page }
                    }
                    record.copy(pages = pages, entry = record.entry.copy(
                        needsSourceRefresh = record.entry.needsSourceRefresh || needsRefresh)).also {
                        persistedGeneration = writtenGeneration?.takeIf { value ->
                            value.isNotBlank() && value == it.generation
                        }
                    }
                }
            }.getOrNull()
            if (restored?.entry?.needsSourceRefresh != true)
                prunePartialDownloads(id, restored?.pages.orEmpty(), restored?.headers.orEmpty())
            // File metadata is enough for the initial index. Decode only a requested page now;
            // all remaining image headers are checked by background validation.
            val presentBytes = restored?.pages?.indices?.mapNotNull { index ->
                val metadata = FileSystem.SYSTEM.metadataOrNull(pageFile(id, index).nativePath)
                metadata?.takeIf { it.isRegularFile && it.symlinkTarget == null &&
                    restored?.pageProofs?.get(index)?.suspect != true }?.size?.takeIf { it > 0L }?.let { index to it }
            }.orEmpty().toMap()
            val present = presentBytes.keys.toMutableSet()
            val bytes = presentBytes.values.sum()
            synchronized(lock) {
                restoredMetadata += id
                if (restored != null && id !in records) {
                    // Explicit source refresh and reader retry validate the published entry by reference.
                    records[id] = restored.copy(entry = restored.publishedEntry().copy(
                        completedPages = present.size, downloadedBytes = bytes))
                    persistedGeneration?.let { persistedGenerations[id] = it }
                    availablePages[id] = present
                    if (publishRestored) publish()
                }
            }
        }
    }

    /** Only workers and background reconciliation validate a whole chapter. Readers validate one page. */
    internal suspend fun prepareChapter(id: String) = withContext(Dispatchers.IO) {
        restoreChapter(id)
        validationLocks.getOrPut(id) { Mutex() }.withLock {
            val snapshot = synchronized(lock) {
                records[id]?.takeUnless { validatedGenerations[id] == it.generation }
            } ?: return@withLock
            val versions = synchronized(lock) { pageWriteVersions[id]?.toMap().orEmpty() }
            val presentBytes = mutableMapOf<Int, Long>()
            for (index in snapshot.pages.indices) {
                currentCoroutineContext().ensureActive()
                readablePageFile(snapshot, index, pageFile(id, index))?.let { presentBytes[index] = it.bytes }
            }
            val present = presentBytes.keys
            synchronized(lock) {
                val current = records[id]?.takeIf { it.generation == snapshot.generation } ?: return@synchronized
                val available = availablePages.getOrPut(id) { mutableSetOf() }
                for (index in snapshot.pages.indices) {
                    // A reader may save a validated replacement while this scan is decoding.
                    if (pageWriteVersions[id]?.get(index) == versions[index]) {
                        if (index in present) available.add(index) else available.remove(index)
                    }
                }
                validatedGenerations[id] = current.generation
                val bytes = available.sumOf { index ->
                    // Reuse this scan's stat; only concurrently replaced pages need a fresh one.
                    if (pageWriteVersions[id]?.get(index) == versions[index]) presentBytes[index] ?: 0L
                    else pageFile(id, index).length()
                }
                if (current.entry.completedPages != available.size || current.entry.downloadedBytes != bytes) {
                    // Startup verification is a cache/index correction, not a durable user intent.
                    // Avoid rewriting every manifest and requiring free disk just to read a chapter.
                    records[id] = current.copy(entry = current.entry.copy(completedPages = available.size, downloadedBytes = bytes))
                    publish(id)
                }
            }
        }
    }

    /** An explicit, cancelable file/header check. Never fetch data, prune partials or infer page order. */
    internal suspend fun checkOfflineFiles(expected: DownloadEntry, markMissing: Boolean,
        onProgress: suspend (Int, Int) -> Unit): OfflineFileReport? = withContext(Dispatchers.IO) {
        awaitReady()
        val id = expected.id
        validationLocks.getOrPut(id) { Mutex() }.withLock {
            val snapshot = synchronized(lock) {
                records[id]?.takeIf { record ->
                    record.generation == expected.progress.generation && record.entry.createdAt == expected.createdAt &&
                        record.entry.manga.id == expected.manga.id && record.entry.manga.sourceId == expected.manga.sourceId &&
                        record.entry.chapter.id == expected.chapter.id && record.entry.status == expected.status &&
                        record.entry.status !in ACTIVE_STATUSES
                }
            } ?: return@withLock null
            if (markMissing && (snapshot.entry.status != DownloadStatus.COMPLETED ||
                    snapshot.entry.manga.sourceUrl == LOCAL_SOURCE_URL)) return@withLock null
            val examples = mutableListOf<Int>()
            val present = if (markMissing) mutableSetOf<Int>() else null
            var bytes = 0L
            var missing = 0
            var matched = 0
            var lastUpdate = monotonicTimeMillis()
            for (index in snapshot.pages.indices) {
                currentCoroutineContext().ensureActive()
                if (index % 32 == 0 && synchronized(lock) { records[id] !== snapshot }) return@withLock null
                val page = pageFile(id, index)
                val file = readablePageFile(snapshot, index, page, deep = true)
                if (file == null) {
                    missing++
                    if (examples.size < 5) examples.add(index + 1)
                } else {
                    if (index in snapshot.pageProofs || index in snapshot.localDigests.indices) matched++
                    present?.add(index)
                    bytes += file.bytes
                }
                val now = monotonicTimeMillis()
                if (now - lastUpdate >= 90L || index == snapshot.pages.lastIndex) {
                    lastUpdate = now
                    onProgress(index + 1, snapshot.pages.size)
                }
            }
            // Only an explicit second action may demote a stale completion. Recheck every page first.
            val request = currentCoroutineContext()
            synchronized(lock) {
                request.ensureActive()
                if (records[id] !== snapshot) return@withLock null
                if (present != null && missing > 0) {
                    if (id in writers || pageTransfers.keys.any { it.id == id }) return@withLock null
                    // A file can retain a valid header, size and timestamp after corruption.
                    // Require a content check across restart/retry until those bytes are replaced.
                    val proofs = snapshot.pageProofs.mapValues { (index, proof) ->
                        if (index in present) proof else proof.copy(suspect = true)
                    }
                    save(snapshot.copy(pageProofs = proofs, entry = snapshot.entry.copy(
                        status = DownloadStatus.FAILED, completedPages = present.size, downloadedBytes = bytes,
                        progress = snapshot.entry.progress.copy(failureReason = DownloadFailureReason.IMAGE),
                        error = "有 $missing 页缺失或未通过核对，可重试补齐。已保留其余原图。",
                    )))
                    availablePages[id] = present
                    validatedGenerations[id] = snapshot.generation
                }
            }
            OfflineFileReport(snapshot.pages.size, missing, examples, matched)
        }
    }

    fun availableStorageBytes(): Long = root.usableSpace.coerceAtLeast(0L)

    suspend fun importArchive(uri: String, mangaTitle: String, chapterTitle: String,
        restore: DownloadEntry? = null): DownloadEntry =
        importLocalChapter(mangaTitle, chapterTitle, restore) { staging ->
            retainReadPermission(uri)
            extractArchive(staging) { source ->
                openDocument(context, uri).use { copyLimited(it, source, MAX_IMPORT_BYTES) }
            }
        }

    suspend fun importPdf(uri: String, mangaTitle: String, chapterTitle: String,
        restore: DownloadEntry? = null): DownloadEntry =
        importLocalChapter(mangaTitle, chapterTitle, restore) { staging ->
            renderPdfPages(staging) { source ->
                retainReadPermission(uri)
                openDocument(context, uri).use { copyLimited(it, source, MAX_IMPORT_BYTES, pdf = true) }
            }
        }

    internal suspend fun importDriveBook(book: DriveBook, mangaTitle: String, chapterTitle: String,
        restore: DownloadEntry?): DownloadEntry {
        val format = book.name.substringAfterLast('.', "").lowercase()
        if (format !in setOf("cbz", "zip", "pdf")) throw LocalImportFailure("请选择漫画压缩包或 PDF。")
        val validate: () -> Unit = {
            if (!book.isCurrent()) throw LocalImportFailure("网盘账号或线路已变化，请重新选择文件。")
        }
        return try {
            importLocalChapter(mangaTitle, chapterTitle, restore, validate) { staging ->
                if (format == "pdf") renderPdfPages(staging) { source -> book.copyTo(source, MAX_IMPORT_BYTES) }
                else extractArchive(staging) { source -> book.copyTo(source, MAX_IMPORT_BYTES) }
            }
        } catch (failure: DriveBookFailure) {
            throw LocalImportFailure(failure.reason)
        }
    }

    private suspend fun renderPdfPages(staging: File, copy: suspend (File) -> Unit): List<ImportedPage> {
        if (!localPdfImportSupported) throw LocalPdfImportException(LocalPdfFailure.UNAVAILABLE)
        val source = File(staging, ".source.pdf")
        val pages = try {
            // Both renderers consume the same seekable, bounded staging copy.
            copy(source)
            renderLocalPdf(source, staging, LocalPdfLimits(MAX_IMPORT_PAGES, MAX_IMPORT_PAGE_BYTES, MAX_IMPORT_BYTES))
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: DriveBookFailure) { throw failure }
        catch (failure: LocalPdfImportException) { throw failure }
        catch (failure: IOException) { throw LocalPdfImportException(LocalPdfFailure.STORAGE, failure) }
        catch (failure: Exception) { throw LocalPdfImportException(LocalPdfFailure.INVALID_DOCUMENT, failure) }
        finally { source.delete() }
        if (source.exists()) throw LocalPdfImportException(LocalPdfFailure.STORAGE)
        return pages.map { ImportedPage(it.width, it.height) }
    }

    suspend fun importImages(uris: List<String>, mangaTitle: String, chapterTitle: String,
        restore: DownloadEntry? = null): DownloadEntry =
        importLocalChapter(mangaTitle, chapterTitle, restore) { staging ->
            val unique = uris.distinct()
            if (unique.size > MAX_IMPORT_PAGES) throw LocalImportFailure("一次最多导入 5000 张图片，请分批选择。")
            val documents = unique.map { uri ->
                currentCoroutineContext().ensureActive()
                retainReadPermission(uri)
                LocalDocument(uri, documentName(uri))
            }.sortedWith(compareByNatural(LocalDocument::name))
            copyDocuments(documents, staging)
        }

    suspend fun importFolder(treeUri: String, mangaTitle: String, chapterTitle: String,
        restore: DownloadEntry? = null): DownloadEntry =
        importLocalChapter(mangaTitle, chapterTitle, restore) { staging ->
            retainReadPermission(treeUri)
            copyDocuments(collectTreeImages(treeUri), staging)
        }

    internal suspend fun reviewFolder(treeUri: String): LocalFolderPlan = withContext(Dispatchers.IO) {
        localFolderPlan(treeUri, collectTreeImages(treeUri))
    }

    internal suspend fun importReviewedFolder(folder: ReviewedFolder, mangaTitle: String, chapterTitle: String,
        restore: DownloadEntry? = null, onProgress: (completed: Int, total: Int) -> Unit): DownloadEntry = withContext(Dispatchers.IO) {
        require(folder.plan.totalPages in 1..MAX_IMPORT_PAGES && folder.count in 1..MAX_IMPORT_PAGES)
        require(restore == null || folder.count == 1)
        retainReadPermission(folder.plan.uri)
        val chapters = folder.chapters ?: listOf(LocalFolderChapter("", chapterTitle, folder.plan.documents))
        // The byte limit applies to the full selection, even when each folder becomes a chapter.
        var remaining = MAX_IMPORT_BYTES
        var first: DownloadEntry? = null
        onProgress(0, chapters.size)
        chapters.forEachIndexed { index, group ->
            currentCoroutineContext().ensureActive()
            val item = importLocalChapter(mangaTitle, group.title, restore) { staging ->
                copyDocuments(group.documents, staging, remaining)
            }
            remaining -= item.downloadedBytes
            if (first == null) first = item
            onProgress(index + 1, chapters.size)
        }
        requireNotNull(first)
    }

    private suspend fun importLocalChapter(
        mangaTitle: String,
        chapterTitle: String,
        restore: DownloadEntry?,
        validate: () -> Unit = {},
        writePages: suspend (File) -> List<ImportedPage>,
    ): DownloadEntry = withContext(Dispatchers.IO) {
        awaitReady()
        val cleanMangaTitle = mangaTitle.trim().take(120)
        val cleanChapterTitle = chapterTitle.trim().take(120)
        require(cleanMangaTitle.isNotBlank()) { "请填写漫画名称" }
        require(cleanChapterTitle.isNotBlank()) { "请填写章节名称" }

        val mangaId = "local:${stableDigest(cleanMangaTitle.lowercase())}"
        val chapterId = "local:${stableDigest("$mangaId\u0000$cleanChapterTitle\u0000${wallTimeMillis()}\u0000${randomUuid()}")}"
        val id = chapterKey(mangaId, chapterId)
        val staging = File(root, "$IMPORT_DIRECTORY_PREFIX$id-${randomUuid()}")
        val target = directory(id)
        try {
            require(staging.mkdirs()) { "无法创建导入空间，请检查存储空间" }
            val imported = writePages(staging)
            require(imported.isNotEmpty()) { "没有找到可读取的漫画图片" }
            require(imported.size <= MAX_IMPORT_PAGES) { "图片数量超过 $MAX_IMPORT_PAGES 页" }

            val digests = imported.mapIndexed { index, page ->
                currentCoroutineContext().ensureActive()
                // Images and archives are hashed while copying. PDF pages are produced
                // by the platform renderer and can only be hashed after it closes them.
                page.digest ?: sha256File(File(staging, "${index.toString().padStart(5, '0')}.img").path)
            }
            if (restore != null) return@withContext recoverLocalChapter(restore, staging, imported, digests, validate)

            val chapterIndex = synchronized(lock) {
                records.values.asSequence()
                    .filter { it.entry.manga.id == mangaId }
                    .map { it.entry.chapter.index }
                    .maxOrNull()?.plus(1) ?: 0
            }
            val chapter = Chapter(chapterId, cleanChapterTitle, chapterIndex, "本地")
            val manga = Manga(
                id = mangaId,
                title = cleanMangaTitle,
                coverUrl = pageFile(id, 0).toURI().toString(),
                tags = listOf("本地"),
                latestChapter = cleanChapterTitle,
                sourceUrl = LOCAL_SOURCE_URL,
                sourceUuid = LOCAL_SOURCE_UUID,
            )
            val pages = imported.mapIndexed { index, page ->
                Page(index, "$LOCAL_PAGE_SCHEME$id/$index", page.width, page.height)
            }
            val bytes = staging.listFiles()?.sumOf(File::length)
                ?: throw LocalImportFailure("无法核对已写入的图片，请检查存储空间。")
            val entry = DownloadEntry(
                id = id,
                manga = manga,
                chapter = chapter,
                status = DownloadStatus.COMPLETED,
                completedPages = pages.size,
                totalPages = pages.size,
                downloadedBytes = bytes,
            )
            val record = DownloadRecord(entry, pages, emptyMap(), localDigests = digests)
            // Publish an import only after both its images and manifest can move into place together.
            // A process death before the rename leaves a disposable staging directory; after it, startup
            // can reconstruct the chapter from the already-complete manifest.
            writeManifest(staging, record)
            currentCoroutineContext().ensureActive()

            changeChapter(id) {
                validate()
                require(!target.exists()) { "导入目标已存在，请重试" }
                if (!staging.renameTo(target)) throw IOException("无法保存导入的漫画")
                synchronized(lock) {
                    records[id] = record
                    persistedGenerations[id] = record.generation
                    // Each import path has already validated the staged images; the
                    // atomic rename published those very files with their manifest.
                    validatedGenerations[id] = record.generation
                    availablePages[id] = pages.indices.toMutableSet()
                    publish()
                }
            }
            record.publishedEntry()
        } finally {
            staging.deleteRecursively()
        }
    }

    /** All pages have been staged and decoded before this point. Reject any different
     * edition, order, or rendering before touching even the first original page. */
    private suspend fun recoverLocalChapter(expected: DownloadEntry, staging: File,
        imported: List<ImportedPage>, digests: List<String>, validate: () -> Unit): DownloadEntry {
        val id = expected.id
        val owner = currentCoroutineContext()
        fun currentLocked(): DownloadRecord =
            records[id]?.takeIf { record ->
                expected.canRepairLocal && record.generation == expected.progress.generation &&
                    record.entry.createdAt == expected.createdAt && record.entry.manga.sourceUrl == LOCAL_SOURCE_URL &&
                    record.entry.manga.id == expected.manga.id && record.entry.chapter.id == expected.chapter.id &&
                    record.entry.status in setOf(DownloadStatus.FAILED, DownloadStatus.COMPLETED) &&
                    record.pages.isNotEmpty() && record.localDigests.size == record.pages.size &&
                    id !in writers && pageTransfers.keys.none { it.id == id }
            } ?: throw LocalImportFailure("章节状态已变，请重新选择需要修复的一话。")
        val original = synchronized(lock) { currentLocked() }
        if (original.localDigests != digests || original.pages.indices.any { index ->
                val page = original.pages[index]
                page.index != index || page.width != imported[index].width || page.height != imported[index].height
            }) throw LocalImportFailure("原件的内容或顺序与这一话有差异，原章节未改动。")
        // Keep the same lock order as offline inspection. The chapter lock also rules
        // out a delayed removal or another repair committing over the same directory.
        return validationLocks.getOrPut(id) { Mutex() }.withLock {
            changeChapter(id) {
                validate()
                val live = synchronized(lock) { currentLocked() }
                if (live.localDigests != original.localDigests || live.pages != original.pages)
                    throw LocalImportFailure("章节目录已变化，请重新核对。")
                var bytes = 0L
                for (index in live.pages.indices) {
                    owner.ensureActive()
                    val target = pageFile(id, index)
                    val metadata = FileSystem.SYSTEM.metadataOrNull(target.nativePath)
                    if (metadata != null && (!metadata.isRegularFile || metadata.symlinkTarget != null))
                        throw LocalImportFailure("本地章节含异常文件，请检查存储位置。")
                    val matching = metadata != null && metadata.size?.let { it > 0L } == true &&
                        sha256File(target.path) == digests[index]
                    if (!matching) {
                        validate()
                        val fresh = File(staging, "${index.toString().padStart(5, '0')}.img")
                        // Each rename can only restore the exact original bytes. Interruption
                        // leaves confirmed repairs intact and the same manifest valid for retry.
                        if (!fresh.renameTo(target))
                            throw LocalImportFailure("第 ${index + 1} 页未能修复，请检查文件占用后重试。")
                    }
                    bytes += target.length()
                }
                synchronized(lock) {
                    val latest = currentLocked()
                    val repaired = latest.copy(entry = latest.entry.copy(
                        status = DownloadStatus.COMPLETED, completedPages = latest.pages.size,
                        downloadedBytes = bytes, error = "", needsSourceRefresh = false,
                        progress = latest.entry.progress.copy(failureReason = null, httpStatus = null)))
                    save(repaired)
                    verifiedPageFiles.keys.removeAll { it.id == id }
                    mismatches.remove(id)
                    validatedGenerations[id] = repaired.generation
                    availablePages[id] = repaired.pages.indices.toMutableSet()
                    records.getValue(id).publishedEntry()
                }
            }
        }
    }

    private suspend fun extractArchive(staging: File, copy: suspend (File) -> Unit): List<ImportedPage> {
        val source = File(staging, ".source.zip")
        try {
            copy(source)
            val raw = mutableListOf<RawImportedPage>()
            var totalBytes = 0L
            FileSystem.SYSTEM.openZip(source.nativePath).useOkio { archive ->
                var visited = 0
                for (path in archive.listRecursively("/".toPath())) {
                    currentCoroutineContext().ensureActive()
                    require(++visited <= 100_000) { "压缩包包含过多文件。" }
                    if (archive.metadata(path).isRegularFile && isImageName(path.name)) {
                        require(raw.size < MAX_IMPORT_PAGES) { "压缩包图片超过 $MAX_IMPORT_PAGES 页" }
                        val temporary = File(staging, ".raw-${raw.size.toString().padStart(5, '0')}")
                        val hashing = HashingSource.sha256(archive.source(path))
                        val copied = StorageInput(hashing.buffer()).use { copyLimited(it, temporary, MAX_IMPORT_PAGE_BYTES) }
                        totalBytes += copied
                        if (totalBytes > MAX_IMPORT_BYTES) throw LocalImportFailure("压缩包解压后超过 1500 MB，请拆分后重试。")
                        val bounds = imageBounds(temporary) ?: throw LocalImportFailure("压缩包中有无法解码的图片，请检查原件。")
                        raw += RawImportedPage(path.toString(), temporary, ImportedPage(bounds.first, bounds.second, hashing.hash.hex()))
                    }
                }
            }
            source.delete()
            if (source.exists()) throw LocalImportFailure("无法清理压缩包临时副本，请检查存储空间。")
            if (raw.isEmpty()) throw LocalImportFailure("压缩包里未找到可读图片，请检查文件格式。")
            return raw.sortedWith(compareByNatural(RawImportedPage::name)).mapIndexed { index, page ->
                val destination = File(staging, "${index.toString().padStart(5, '0')}.img")
                if (!page.file.renameTo(destination)) throw IOException("无法整理导入图片")
                page.page
            }
        } finally { source.delete() }
    }

    private suspend fun copyDocuments(documents: List<LocalDocument>, staging: File,
        byteLimit: Long = MAX_IMPORT_BYTES): List<ImportedPage> {
        require(documents.isNotEmpty()) { "没有找到可读取的漫画图片" }
        require(documents.size <= MAX_IMPORT_PAGES) { "图片数量超过 $MAX_IMPORT_PAGES 页" }
        var totalBytes = 0L
        return documents.mapIndexed { index, document ->
            currentCoroutineContext().ensureActive()
            // The tree grant already covers every child. Individual image selections
            // acquired their own grants during name resolution.
            val destination = File(staging, "${index.toString().padStart(5, '0')}.img")
            val input = openDocument(context, document.uri)
            val hashing = HashingSource.sha256(input.source)
            val copied = StorageInput(hashing.buffer()).use { copyLimited(it, destination, minOf(MAX_IMPORT_PAGE_BYTES, byteLimit - totalBytes)) }
            totalBytes += copied
            val bounds = imageBounds(destination)
                ?: throw LocalImportFailure("第 ${index + 1} 页无法解码，请检查图片格式或重新选择。")
            ImportedPage(bounds.first, bounds.second, hashing.hash.hex())
        }
    }

    private suspend fun collectTreeImages(treeUri: String): List<LocalDocument> = collectFolderImages(context, treeUri)
    private fun retainReadPermission(uri: String) = retainDocumentPermission(context, uri)
    private fun documentName(uri: String): String = documentDisplayName(context, uri)

    private suspend fun copyLimited(input: StorageInput, destination: File, limit: Long, pdf: Boolean = false): Long {
        var copied = 0L
        destination.outputStream().use { output ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                copied += count
                if (pdf && copied > limit) throw LocalPdfImportException(LocalPdfFailure.TOTAL_TOO_LARGE)
                if (copied > limit) throw LocalImportFailure(when {
                    limit == MAX_IMPORT_PAGE_BYTES -> "单张图片超过 128 MB，请缩小图片后重试。"
                    else -> "导入总量超过 1500 MB，请分批导入。"
                })
                output.write(buffer, 0, count)
            }
        }
        if (pdf && copied <= 0L) throw LocalPdfImportException(LocalPdfFailure.INVALID_DOCUMENT)
        if (copied <= 0L) throw LocalImportFailure("文件为空，请检查原件。")
        return copied
    }

    private fun imageBounds(file: File): Pair<Int, Int>? = storageImageBounds(file)

    /** Only explicit download actions create records; opening a reader reuses existing ones. */
    suspend fun enqueue(
        manga: Manga, chapter: Chapter, pages: List<Page>, headers: Map<String, String>,
        route: DownloadRouteSnapshot? = null,
    ): String = enqueueInternal(manga, chapter, pages, headers, route = route)
        ?: chapterKey(manga.id, chapter.id)

    /** Refresh only the exact entry that requested metadata; a later pause/delete/retry wins. */
    suspend fun refreshReadingDownload(
        manga: Manga, chapter: Chapter, pages: List<Page>, headers: Map<String, String>, expectedEntry: DownloadEntry,
        route: DownloadRouteSnapshot? = null,
    ): Boolean = enqueueInternal(manga, chapter, pages, headers, expectedEntry = expectedEntry, route = route) != null

    /** Process-restored preparation may replace only its captured record, or its captured absence. */
    internal suspend fun enqueuePreparedChapter(
        manga: Manga, chapter: Chapter, pages: List<Page>, headers: Map<String, String>,
        route: DownloadRouteSnapshot, expectedEntryId: String?, expectedGeneration: String?, expectedWorkId: String?,
        postAction: ChapterDownloadPostAction? = null,
    ): PreparedChapterCommit? {
        require(expectedEntryId == null && expectedGeneration == null && expectedWorkId == null ||
            expectedEntryId == chapterKey(manga.id, chapter.id) && !expectedGeneration.isNullOrBlank() && expectedWorkId != null) {
            "下载准备的目标身份不完整，请重新准备。"
        }
        var committed: PreparedChapterCommit? = null
        enqueueInternal(manga, chapter, pages, headers, route = route,
            requireAbsent = expectedEntryId == null,
            expectedGeneration = expectedGeneration, expectedWorkId = expectedWorkId, postAction = postAction,
            onAccepted = { record -> committed = PreparedChapterCommit(record.entry.id, record.generation, record.workId) })
        return committed
    }

    internal fun pausePreparedChapter(commit: PreparedChapterCommit) {
        if (commit.workId.isBlank()) return // Valid completed offline files are never removed by cancellation.
        if (synchronized(lock) { records[commit.id]?.generation == commit.generation })
            pause(commit.id, expectedWorkId = commit.workId)
    }

    private suspend fun enqueueInternal(
        manga: Manga, chapter: Chapter, pages: List<Page>, headers: Map<String, String>,
        expectedEntry: DownloadEntry? = null,
        route: DownloadRouteSnapshot? = null,
        requireAbsent: Boolean = false,
        expectedGeneration: String? = null,
        expectedWorkId: String? = null,
        postAction: ChapterDownloadPostAction? = null,
        onAccepted: (DownloadRecord) -> Unit = {},
    ): String? = withContext(Dispatchers.IO) {
        awaitReady()
        require(pages.isNotEmpty()) { "本章没有可下载的图片" }
        val imageSource = dev.mangaflow.data.SourceKeys.decodeChapter(manga.id, chapter.id).sourceId
        require(pages.all { it.url.startsWith("https://") || imageSource.startsWith("js_") &&
            it.url.startsWith("mangaflow-script://$imageSource/") && it.sourceImageToken.isNotEmpty() &&
            it.sourceRevision.matches(SHA256_HEX) }) { "图片地址或脚本来源标识无效。" }
        val id = chapterKey(manga.id, chapter.id)
        changeChapter(id) {
            val (change, capturedRoute) = synchronized(lock) {
                val old = records[id]
                if (requireAbsent && old != null) return@changeChapter null
                if (expectedGeneration != null && (old?.generation != expectedGeneration || old?.workId != expectedWorkId))
                    return@changeChapter null
                if (expectedEntry != null && old?.entry !== expectedEntry) return@changeChapter null
                if (old?.entry?.status in ACTIVE_STATUSES) return@changeChapter id
                // Validate before detaching an older download or replacing any local image.
                // Callers preparing online metadata pass the same frozen route into this record.
                val checkedRoute = route?.checked()
                    ?: DownloadRoutingStore.get(context).sourceSnapshot(imageSource, DownloadCategory.CHAPTERS)
                old?.let { detachWriter(it) } to checkedRoute
            }
            if (change != null) stopWriter(change)
            synchronized(lock) {
                // A later pause/retry/removal supersedes a source refresh that was waiting for I/O.
                if (records[id] !== change?.detached) return@changeChapter null
                val old = change?.previous
                val sameContent = old?.pages?.map(::pageManifestIdentity) == pages.map(::pageManifestIdentity)
                if (old != null && !sameContent) directory(id).listFiles()?.filter { it.name != "manifest.json" }?.forEach {
                    if (!it.delete() && it.exists()) throw IOException("无法替换本地章节图片")
                }
                val proofs = change?.detached?.pageProofs?.takeIf { sameContent }.orEmpty()
                if (!sameContent) mismatches.remove(id)
                val present = pages.indices.filter { index ->
                    val file = pageFile(id, index)
                    val proof = proofs[index]
                    (proof == null || proof.matchesMetadata(file.length(), file.lastModified())) && isReadableImage(file)
                }.toMutableSet()
                val files = present.map { pageFile(id, it) }
                availablePages[id] = present
                val complete = files.size == pages.size
                val entry = DownloadEntry(
                    id = id,
                    manga = manga,
                    chapter = chapter,
                    status = if (complete) DownloadStatus.COMPLETED else DownloadStatus.QUEUED,
                    completedPages = files.size,
                    totalPages = pages.size,
                    downloadedBytes = files.sumOf(File::length),
                    createdAt = old?.entry?.createdAt ?: wallTimeMillis(),
                    postAction = postAction ?: old?.entry?.postAction,
                )
                prunePartialDownloads(id, pages, headers)
                save(DownloadRecord(entry, pages, headers, route = capturedRoute, pageProofs = proofs))
                if (!complete) schedule(id, userInitiated = true)
                records[id]?.let(onAccepted)
            }
            id
        }
    }

    fun retry(id: String) = retryDownload(id, useLatestRoute = false)

    /** A separate explicit action adopts the latest defaults; ordinary retry keeps the task route. */
    fun retryUsingLatestRoute(id: String) = retryDownload(id, useLatestRoute = true)

    private fun retryDownload(id: String, useLatestRoute: Boolean) {
        scope.launch {
            try { resumeDownload(id, includePaused = true, useLatestRoute = useLatestRoute) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* resumeDownload has already published its failure. */ }
        }
    }

    internal fun retryCommand(expected: DownloadEntry, useLatestRoute: Boolean): Deferred<DownloadCommandResult> =
        scope.async {
            try { resumeDownload(expected.id, includePaused = true, useLatestRoute = useLatestRoute, expected = expected) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { DownloadCommandResult.FAILED }
        }

    private suspend fun resumeDownload(
        id: String, includePaused: Boolean, useLatestRoute: Boolean = false, expected: DownloadEntry? = null,
    ): DownloadCommandResult = withContext(Dispatchers.IO) {
        awaitReady()
        changeChapter(id) {
            var generation: String? = null
            try {
                val (change, capturedRoute) = synchronized(lock) {
                    val record = records[id] ?: return@changeChapter DownloadCommandResult.CHANGED
                    if (expected != null && (record.entry.createdAt != expected.createdAt || record.entry.manga.id != expected.manga.id ||
                            record.entry.chapter.id != expected.chapter.id || expected.progress.generation.isNotBlank() &&
                            record.generation != expected.progress.generation)) return@changeChapter DownloadCommandResult.CHANGED
                    if (record.entry.status == DownloadStatus.COMPLETED) return@changeChapter DownloadCommandResult.SAVED
                    if (record.entry.manga.sourceUrl == LOCAL_SOURCE_URL) throw IOException("本地文件已损坏，请在下载详情核对文件并修复或另行导入")
                    if (record.entry.needsSourceRefresh || record.entry.status == DownloadStatus.RUNNING || record.entry.status == DownloadStatus.QUEUED ||
                        (!includePaused && record.entry.status == DownloadStatus.PAUSED) || expected != null && record.entry.status != expected.status)
                        return@changeChapter DownloadCommandResult.CHANGED
                    generation = record.generation
                    // Ordinary retry and reader recovery keep the frozen route. Only the
                    // separately labelled explicit action adopts the latest defaults.
                    val route = if (useLatestRoute) currentChapterRoute(record.entry.manga.id, record.entry.chapter.id)
                        else record.route?.checked() ?: currentChapterRoute(record.entry.manga.id, record.entry.chapter.id)
                    detachWriter(record) to route
                }
                generation = change.detached.generation
                stopWriter(change)
                synchronized(lock) {
                    if (records[id] !== change.detached) return@changeChapter DownloadCommandResult.CHANGED
                    save(change.detached.copy(route = capturedRoute, networkAttempts = 0,
                        entry = change.detached.entry.copy(status = DownloadStatus.QUEUED, error = "", routingError = false,
                            progress = DownloadProgress(routeLabel = capturedRoute.progressLabel()))))
                    schedule(id, userInitiated = true)
                    DownloadCommandResult.ACCEPTED
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                memoryFailure(id, failure, generation)
                throw failure
            }
        }
    }

    fun pause(id: String, expectedWorkId: String? = null) {
        pauseCommand(id, expectedWorkId)
    }

    internal fun pauseCommand(id: String, expectedWorkId: String?, expected: DownloadEntry? = null): Deferred<DownloadCommandResult> =
        scope.async {
            awaitReady()
            changeChapter(id) {
                var generation: String? = null
                try {
                    val change = synchronized(lock) {
                        val record = records[id] ?: return@changeChapter DownloadCommandResult.CHANGED
                        if ((expectedWorkId != null && record.workId != expectedWorkId) || expected != null &&
                            (record.entry.createdAt != expected.createdAt || record.entry.manga.id != expected.manga.id ||
                                record.entry.chapter.id != expected.chapter.id ||
                                expected.progress.generation.isNotBlank() && record.generation != expected.progress.generation))
                            return@changeChapter DownloadCommandResult.CHANGED
                        if (record.entry.status == DownloadStatus.COMPLETED) return@changeChapter DownloadCommandResult.SAVED
                        if (expected != null && record.entry.status !in ACTIVE_STATUSES)
                            return@changeChapter DownloadCommandResult.CHANGED
                        generation = record.generation
                        detachWriter(record)
                    }
                    generation = change.detached.generation
                    stopWriter(change)
                    DownloadCommandResult.ACCEPTED
                } catch (error: Exception) {
                    memoryFailure(id, error, generation)
                    DownloadCommandResult.FAILED
                }
            }
        }

    suspend fun remove(id: String) {
        removeOwned(id) { _, _ -> true }
    }

    /** Delayed UI removals must not delete a replacement task or a task that moved out of its filter. */
    internal suspend fun removeIfSameTask(expected: DownloadEntry, includes: (DownloadStatus) -> Boolean): Boolean =
        removeOwned(expected.id) { current, generation ->
            current.createdAt == expected.createdAt && current.manga.id == expected.manga.id &&
                current.manga.sourceId == expected.manga.sourceId && current.chapter.id == expected.chapter.id &&
                generation == expected.progress.generation && includes(current.status)
        }

    private suspend fun removeOwned(id: String, matches: (DownloadEntry, String) -> Boolean): Boolean =
        withContext(Dispatchers.IO) {
            awaitReady()
            changeChapter(id) {
                val change = synchronized(lock) {
                    records[id]?.takeIf { matches(it.entry, it.generation) }?.let { detachWriter(it) }
                } ?: return@changeChapter false
                stopWriter(change)
                synchronized(lock) {
                    if (records[id] !== change.detached) return@changeChapter false
                    val target = directory(id)
                    if (!target.deleteRecursively() && target.exists()) throw IOException("本地章节未完全删除，请重试")
                    records.remove(id)
                    mismatches.remove(id)
                    persistedGenerations.remove(id)
                    availablePages.remove(id)
                    readerPositions.remove(id)
                    validatedGenerations.remove(id)
                    pageWriteVersions.remove(id)
                    verifiedPageFiles.keys.removeAll { it.id == id }
                    publish()
                    true
                }
            }
        }

    /** Once invalidated, finish the affected file transaction even if its UI request is replaced. */
    private suspend fun <T> changeChapter(id: String, action: suspend () -> T): T {
        currentCoroutineContext().ensureActive()
        return withContext(Dispatchers.IO + NonCancellable) {
            chapterChanges.getOrPut(id) { Mutex() }.withLock { action() }
        }
    }

    /** Returns only a complete offline chapter; an incomplete download never impersonates a complete one. */
    fun downloadedPages(mangaId: String, chapterId: String): List<Page>? = synchronized(lock) {
        val id = chapterKey(mangaId, chapterId)
        val record = records[id] ?: return@synchronized null
        if (record.entry.status != DownloadStatus.COMPLETED) return@synchronized null
        if (record.pages.indices.any { !pageFile(id, it).isFile || pageFile(id, it).length() == 0L }) return@synchronized null
        record.pages.mapIndexed { index, page -> page.copy(url = pageFile(id, index).toURI().toString()) }
    }

    /** Resolve one imported picture without touching download progress or source requests. */
    internal suspend fun localImportPreviewUri(mangaId: String, chapterId: String, index: Int): String? =
        withContext(Dispatchers.IO) {
            // Startup already owns manifest restoration. A thumbnail must not start a second scan.
            awaitReady()
            val id = chapterKey(mangaId, chapterId)
            val snapshot = synchronized(lock) {
                records[id]?.takeIf { record ->
                    record.entry.manga.id == mangaId && record.entry.chapter.id == chapterId &&
                        record.entry.manga.sourceUrl == LOCAL_SOURCE_URL
                }
            } ?: return@withContext null
            val page = snapshot.pages.getOrNull(index) ?: return@withContext null
            if (page.index != index || page.url != "$LOCAL_PAGE_SCHEME$id/$index") return@withContext null
            val file = pageFile(id, index)
            val metadata = FileSystem.SYSTEM.metadataOrNull(file.nativePath)
            // The thumbnail loader decodes the image; don't decode it a second time here.
            if (metadata?.isRegularFile != true || (metadata.size ?: 0L) <= 0L) return@withContext null
            val current = synchronized(lock) { records[id]?.generation == snapshot.generation }
            if (current) file.toURI() else null
        }

    /** Gallery fallback observes only the existing owner of a complete native Copy download. */
    internal fun observePicturePreviewGeneration(manga: Manga, chapter: Chapter): Flow<String?> {
        if (!nativeCopyPicture(manga, chapter)) return flowOf(null)
        return observeChapter(manga.id, chapter.id).map { entry ->
            entry?.takeIf { it.ownsCopyPicture(manga, chapter) }?.progress?.generation
        }.distinctUntilChanged()
    }

    /** Read the one requested file, without restoring manifests, repairing records or requesting a source. */
    internal suspend fun downloadedPicturePreviewUri(
        manga: Manga, chapter: Chapter, index: Int, generation: String,
    ): String? = withContext(Dispatchers.IO) {
        if (!nativeCopyPicture(manga, chapter)) return@withContext null
        val id = chapterKey(manga.id, chapter.id)
        fun stillOwnsPage(): Boolean = synchronized(lock) {
            val record = records[id] ?: return@synchronized false
            record.generation == generation && record.entry.ownsCopyPicture(manga, chapter) &&
                record.pages.getOrNull(index)?.index == index
        }
        if (!stillOwnsPage()) return@withContext null
        val file = pageFile(id, index)
        val metadata = FileSystem.SYSTEM.metadataOrNull(file.nativePath)
        if (metadata?.isRegularFile != true || (metadata.size ?: 0L) <= 0L || !stillOwnsPage()) return@withContext null
        file.toURI()
    }

    private fun nativeCopyPicture(manga: Manga, chapter: Chapter): Boolean =
        manga.sourceId == "copy" && manga.id.isNotBlank() && !SourceKeys.isEncoded(manga.id) &&
            !manga.id.startsWith("local:") && manga.sourceUrl != LOCAL_SOURCE_URL &&
            (manga.sourceMangaId.isBlank() || manga.sourceMangaId == manga.id) &&
            chapter.sourceId == "copy" && chapter.id.isNotBlank() && !SourceKeys.isEncoded(chapter.id) &&
            (chapter.sourceMangaId.isBlank() || chapter.sourceMangaId == manga.id) &&
            (chapter.sourceChapterId.isBlank() || chapter.sourceChapterId == chapter.id)

    private fun DownloadEntry.ownsCopyPicture(work: Manga, savedChapter: Chapter): Boolean =
        status == DownloadStatus.COMPLETED && manga.id == work.id && chapter.id == savedChapter.id &&
            nativeCopyPicture(manga, chapter) &&
            (manga.sourceUuid.isBlank() || work.sourceUuid.isBlank() || manga.sourceUuid == work.sourceUuid)

    /** Keep the original page order and remote URLs, even when only some images are saved. */
    suspend fun storedPages(mangaId: String, chapterId: String): List<Page>? = withContext(Dispatchers.IO) {
        restoreChapter(chapterKey(mangaId, chapterId))
        synchronized(lock) { records[chapterKey(mangaId, chapterId)]?.pages?.takeIf { it.isNotEmpty() } }
    }

    /**
     * Distinguish a replaced selection from a still-current original for which
     * durable generation or image validation is not known. The latter retains
     * the existing owner-less processing path; no manifest is repaired here.
     */
    internal fun manualChapterOwnerEvidence(expected: DownloadEntry): ManualChapterOwnerEvidence =
        synchronized(lock) {
            val record = records[expected.id] ?: return@synchronized ManualChapterOwnerEvidence.Replaced
            val current = record.publishedEntry()
            val owner = ChapterOfflineOwner(current.id, record.generation)
            if (!owner.matches(expected) || !owner.matches(current) ||
                current.createdAt != expected.createdAt || current.totalPages != expected.totalPages ||
                current.manga.id != expected.manga.id || current.manga.sourceId != expected.manga.sourceId ||
                current.chapter.id != expected.chapter.id || current.chapter.sourceId != expected.chapter.sourceId ||
                current.chapter.sourceMangaId != expected.chapter.sourceMangaId ||
                current.chapter.sourceChapterId != expected.chapter.sourceChapterId)
                return@synchronized ManualChapterOwnerEvidence.Replaced
            val durable = persistedGenerations[current.id] == record.generation &&
                validatedGenerations[current.id] == record.generation &&
                record.pages.size == current.totalPages &&
                availablePages[current.id]?.let { present ->
                    present.size == record.pages.size && record.pages.indices.all(present::contains)
                } == true
            ManualChapterOwnerEvidence.Current(current, owner.takeIf { durable })
        }

    /** Verifies the original owner without resolving any image. Retained source metadata stays intact. */
    internal suspend fun chapterManifestForOfflineRead(owner: ChapterOfflineOwner): List<Page>? = withContext(Dispatchers.IO) {
        awaitReady()
        val pages = synchronized(lock) { ownedChapterForOfflineLocked(owner)?.pages ?: return@withContext null }
        pages.map { it.copy(localArtifactGeneration = owner.generation) }
    }

    internal suspend fun pageForOfflineRead(owner: ChapterOfflineOwner, shown: Page): Page? =
        chapterPageForOffline(owner, shown.index)?.copy(localArtifactGeneration = owner.generation)?.takeIf {
            it.copy(url = shown.url) == shown
        }

    /**
     * Verify the requested original without repairing it or asking its source for a page.
     * Owner is checked again after reading so a replacement cannot lend its files or its receipt.
     */
    internal suspend fun completedChapterForOffline(owner: ChapterOfflineOwner): List<Page>? = withContext(Dispatchers.IO) {
        awaitReady()
        val snapshot = synchronized(lock) { ownedChapterForOfflineLocked(owner) } ?: return@withContext null
        val pages = snapshot.pages.mapIndexed { index, page ->
            currentCoroutineContext().ensureActive()
            val file = pageFile(owner.downloadId, index)
            readablePageFile(snapshot, index, file) ?: return@withContext null
            page.copy(url = file.toURI().toString())
        }
        synchronized(lock) {
            if (ownedChapterForOfflineLocked(owner)?.pages == snapshot.pages) pages else null
        }
    }

    /** Recheck a single page of the same downloaded manifest before handing it to the image worker. */
    internal suspend fun chapterPageForOffline(owner: ChapterOfflineOwner, index: Int): Page? = withContext(Dispatchers.IO) {
        val snapshot = synchronized(lock) { ownedChapterForOfflineLocked(owner) } ?: return@withContext null
        val page = snapshot.pages.getOrNull(index) ?: return@withContext null
        val file = pageFile(owner.downloadId, index)
        readablePageFile(snapshot, index, file) ?: return@withContext null
        synchronized(lock) {
            if (ownedChapterForOfflineLocked(owner)?.pages?.getOrNull(index) == page) page.copy(url = file.toURI().toString())
            else null
        }
    }

    /**
     * Only an exact completed original can durably acknowledge its own receipt. The caller has
     * already persisted the downstream row; no enhancement writer runs inside the download lock.
     */
    internal suspend fun acknowledgeChapterOffline(owner: ChapterOfflineOwner): Boolean = withContext(Dispatchers.IO) {
        if (owner.receipt == null || completedChapterForOffline(owner) == null) return@withContext false
        synchronized(lock) {
            val current = ownedChapterForOfflineLocked(owner) ?: return@synchronized false
            val action = current.entry.postAction as? ChapterDownloadPostAction.Enhance ?: return@synchronized false
            if (action.acceptedGeneration != owner.generation)
                save(current.copy(entry = current.entry.copy(postAction = action.copy(acceptedGeneration = owner.generation))))
            true
        }
    }

    /** A capacity retry may forget only metadata tied to an original that is conclusively retired. */
    internal suspend fun retiredChapterOfflineOwners(owners: List<ChapterOfflineOwner>): Set<ChapterOfflineOwner> =
        withContext(Dispatchers.IO) {
            awaitReady()
            if (owners.isEmpty()) return@withContext emptySet()
            // A failed listing is not evidence that any folder has been removed.
            val names = try { FileSystem.SYSTEM.list(root.nativePath).mapTo(mutableSetOf()) { it.name } }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
            val retired = mutableSetOf<ChapterOfflineOwner>()
            for (owner in owners.distinct()) {
                if (!owner.downloadId.matches(SHA256_HEX)) continue
                currentCoroutineContext().ensureActive()
                val terminalOwner = chapterChanges.getOrPut(owner.downloadId) { Mutex() }.withLock {
                    val current = synchronized(lock) { records[owner.downloadId] }
                    if (current != null) {
                        current.generation != owner.generation && current.entry.status == DownloadStatus.COMPLETED &&
                            current.entry.totalPages > 0 && current.entry.completedPages == current.entry.totalPages
                    } else {
                        if (names == null || owner.downloadId in names) return@withLock false
                        try { FileSystem.SYSTEM.metadataOrNull(directory(owner.downloadId).nativePath) == null }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { false }
                    }
                }
                if (terminalOwner) retired += owner
            }
            retired
        }

    private fun ownedChapterForOfflineLocked(owner: ChapterOfflineOwner): DownloadRecord? =
        records[owner.downloadId]?.takeIf {
            it.generation == owner.generation && owner.matches(it.publishedEntry()) && it.pages.size == it.entry.totalPages
        }

    /** Read-only preview: prefer a saved first image, never start a transfer or enqueue a job. */
    suspend fun coverPage(mangaId: String, chapterId: String, preferLocal: Boolean = true): Page? = withContext(Dispatchers.IO) {
        val id = chapterKey(mangaId, chapterId)
        restoreChapter(id)
        val page = synchronized(lock) { records[id]?.pages?.firstOrNull() } ?: return@withContext null
        val file = pageFile(id, 0)
        if (preferLocal && file.isFile && file.length() > 0L) page.copy(url = file.toURI().toString()) else page
    }

    /** Speculation may reuse a validated local file, but cannot claim a foreground transfer/route. */
    internal suspend fun resolvePrefetchPage(mangaId: String, chapterId: String, page: Page): Page? = withContext(Dispatchers.IO) {
        val id = chapterKey(mangaId, chapterId)
        restoreChapter(id)
        val snapshot = synchronized(lock) { records[id] } ?: return@withContext page
        val stored = snapshot.pages.getOrNull(page.index) ?: return@withContext page
        if (pageManifestIdentity(stored) != pageManifestIdentity(page)) return@withContext page
        localPage(snapshot, page.index)?.let { return@withContext it }
        synchronized(lock) {
            // File validation may update the record; decide from its current generation.
            val current = records[id] ?: return@synchronized page
            if (current.generation != snapshot.generation) return@synchronized null
            // Match resolveReaderPage's explicit route fallback without claiming a writer.
            if (current.entry.routingError) return@synchronized page
            // Source failures must remain visible, just as in requestPage. A paused
            // or otherwise inactive record without these failures no longer owns the GET.
            if (transferFailures[id]?.generation == current.generation || current.entry.needsSourceRefresh ||
                current.entry.status in setOf(DownloadStatus.FAILED, DownloadStatus.WAITING) &&
                    current.entry.error.isNotBlank()) return@synchronized null
            if (current.entry.status in ACTIVE_STATUSES) null else page
        }
    }

    /** Called for an image when it is needed, never on every download-progress publication. */
    suspend fun resolveReaderPage(mangaId: String, chapterId: String, page: Page): Page = withContext(Dispatchers.IO) {
        val id = chapterKey(mangaId, chapterId)
        restoreChapter(id)
        val snapshot = chapterChanges.getOrPut(id) { Mutex() }.withLock {
            synchronized(lock) { records[id] }
        } ?: return@withContext page
        val stored = snapshot.pages.getOrNull(page.index) ?: return@withContext page
        if (pageManifestIdentity(stored) != pageManifestIdentity(page)) return@withContext page
        try {
            localPage(snapshot, page.index)?.let { return@withContext it }
            // A failed download policy never hides a validated local page or changes reader networking.
            if (snapshot.entry.routingError) return@withContext page
            requestPage(snapshot, page.index) ?: page
        } catch (cancelled: CancellationException) {
            // Pausing/removing cancels the shared transfer, not the still-visible reader.
            currentCoroutineContext().ensureActive()
            page
        } catch (_: DownloadRouteException) {
            page
        } catch (_: DownloadStorageException) {
            // Only local persistence failure falls back to the normal image path. Source refusal,
            // rate limits and network errors stay visible and never trigger an immediate second GET.
            page
        }
    }

    private fun currentChapterRoute(mangaId: String, chapterId: String): DownloadRouteSnapshot =
        DownloadRoutingStore.get(context).sourceSnapshot(
            dev.mangaflow.data.SourceKeys.decodeChapter(mangaId, chapterId).sourceId, DownloadCategory.CHAPTERS)

    /** Validate the same entry before preparing metadata, without altering its writer or route. */
    suspend fun routeForReadingDownload(
        mangaId: String, chapterId: String, expectedEntry: DownloadEntry? = null,
        useLatestDefaults: Boolean = false,
    ): DownloadRouteSnapshot = withContext(Dispatchers.IO) {
        awaitReady()
        val id = chapterKey(mangaId, chapterId)
        restoreChapter(id)
        chapterChanges.getOrPut(id) { Mutex() }.withLock {
            synchronized(lock) {
                val record = records[id]
                if (expectedEntry != null && record?.entry !== expectedEntry)
                    throw CancellationException("下载任务已变化，请重新操作。")
                if (useLatestDefaults) currentChapterRoute(mangaId, chapterId)
                else record?.route?.checked() ?: currentChapterRoute(mangaId, chapterId)
            }
        }
    }

    suspend fun retryReaderPage(mangaId: String, chapterId: String, page: Page): Page {
        resumeDownload(chapterKey(mangaId, chapterId), includePaused = false, useLatestRoute = false)
        return resolveReaderPage(mangaId, chapterId, page)
    }

    suspend fun prioritizeReadingPage(mangaId: String, chapterId: String, index: Int) = withContext(Dispatchers.IO) {
        val requestContext = currentCoroutineContext()
        synchronized(lock) {
            // A completed transfer may hold this lock while persisting its manifest.
            requestContext.ensureActive()
            val id = chapterKey(mangaId, chapterId)
            if (records[id] != null) readerPositions[id] = index.coerceAtLeast(0)
        }
    }

    internal fun nextPageIndex(id: String, workId: String, visited: Set<Int>): Int? = synchronized(lock) {
        val record = records[id] ?: return@synchronized null
        if (record.workId != workId || record.entry.status !in ACTIVE_STATUSES || record.pages.isEmpty()) return@synchronized null
        val preferred = readerPositions[id]?.coerceIn(0, record.pages.lastIndex)
        if (preferred != null) {
            (preferred..minOf(preferred + 2, record.pages.lastIndex)).firstOrNull { it !in visited }
                ?.let { return@synchronized it }
        }
        record.pages.indices.firstOrNull { it !in visited }
    }

    internal suspend fun downloadPage(
        id: String, workId: String, index: Int, client: NetworkClient?, jm: JmDownloadSession?,
    ): Page? {
        val snapshot = synchronized(lock) { records[id]?.takeIf { it.workId == workId } } ?: return null
        return requestPage(snapshot, index, background = true, client = client, jm = jm)
    }

    private suspend fun requestPage(
        snapshot: DownloadRecord, index: Int, background: Boolean = false,
        client: NetworkClient? = null, jm: JmDownloadSession? = null,
    ): Page? {
        localPage(snapshot, index)?.let { return it }
        val key = PageTransferKey(snapshot.entry.id, snapshot.generation, index)
        while (true) {
            var foregroundClaimed = false
            val transfer = synchronized(lock) {
                val current = records[key.id] ?: return null
                if (current.generation != key.generation || index !in current.pages.indices) return null
                transferFailures[key.id]?.takeIf { it.generation == key.generation }?.let { throw it.error }
                if (current.entry.needsSourceRefresh) throw PermanentDownloadException(current.entry.error.ifBlank { "图片地址需要刷新，请重试" }, true)
                if (current.entry.status in setOf(DownloadStatus.FAILED, DownloadStatus.WAITING) && current.entry.error.isNotBlank()) {
                    throw IOException(current.entry.error)
                }
                if (current.entry.status !in ACTIVE_STATUSES) return null
                // Legacy manifests may not yet have a route. Freeze it before either a reader
                // or worker creates the shared transfer, so the first consumer cannot bypass it.
                val routed = if (current.route != null) current else current.copy(
                    route = currentChapterRoute(current.entry.manga.id, current.entry.chapter.id),
                ).also(::save)
                val pending = pageTransfers[key] ?: scope.async(start = CoroutineStart.LAZY) {
                    try {
                        ExperiencePolicyStore.get(context).withSavedTransferAdmission { transferPage(routed, key, client, jm) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        synchronized(lock) {
                            val latest = records[key.id]
                            if (latest?.generation == key.generation && latest.entry.status in ACTIVE_STATUSES) {
                                val permanent = failure as? PermanentDownloadException ?: (failure as? ScriptImageRefreshRequired)?.let {
                                    PermanentDownloadException(it.message ?: "来源会话已变化，请刷新图片地址。", true)
                                }
                                transferFailures[key.id] = TransferFailure(key.generation, failure)
                                val failed = latest.copy(entry = latest.entry.copy(
                                    status = if (permanent != null || !failure.canRetryDownload()) DownloadStatus.FAILED else DownloadStatus.WAITING,
                                    error = failure.message ?: "下载未完成",
                                    needsSourceRefresh = permanent?.needsSourceRefresh == true || failure.downloadNeedsSourceRefresh(),
                                    routingError = failure is DownloadRouteException,
                                    progress = latest.entry.progress.copy(failureReason = failure.downloadFailureReason(), httpStatus = failure.downloadHttpStatus()),
                                ))
                                try { save(failed) }
                                catch (_: DownloadStorageException) {
                                    records[key.id] = failed
                                    publish()
                                }
                            }
                        }
                        throw failure
                    }
                }.also { deferred ->
                    pageTransfers[key] = deferred
                    deferred.invokeOnCompletion {
                        synchronized(lock) {
                            if (pageTransfers[key] === deferred) {
                                pageTransfers.remove(key)
                                pageTransferRates.remove(key)
                                if (pageProgress.remove(key) != null) records[key.id]?.takeIf { it.generation == key.generation }?.let { latest ->
                                    records[key.id] = latest.copy(entry = latest.entry.copy(progress = aggregateProgress(latest)))
                                    publish(key.id, progressOnly = true)
                                }
                            }
                        }
                    }
                    deferred.start()
                }
                if (!background && !pending.isCancelled) {
                    foregroundPageUsers[key] = (foregroundPageUsers[key] ?: 0) + 1
                    foregroundClaimed = true
                }
                pending
            }
            // A stopped background writer must close its partial before a new reader reuses it.
            if (!foregroundClaimed && transfer.isCancelled) {
                transfer.join()
                currentCoroutineContext().ensureActive()
                continue
            }
            return try {
                transfer.await()
            } finally {
                if (foregroundClaimed) synchronized(lock) {
                    val remaining = (foregroundPageUsers[key] ?: 1) - 1
                    if (remaining > 0) foregroundPageUsers[key] = remaining
                    else {
                        foregroundPageUsers.remove(key)
                        if (writers[key.id] == null) pageTransfers[key]?.cancel()
                    }
                }
            }
        }
    }

    private suspend fun localPage(snapshot: DownloadRecord, index: Int): Page? {
        val page = snapshot.pages.getOrNull(index) ?: return null
        val file = pageFile(snapshot.entry.id, index)
        val verifiedFile = readablePageFile(snapshot, index, file)
        if (verifiedFile == null) {
            synchronized(lock) {
                val current = records[snapshot.entry.id]
                val present = availablePages[snapshot.entry.id]
                if (current?.generation == snapshot.generation && current.pageProofs[index] == snapshot.pageProofs[index] &&
                    current.pages.getOrNull(index) == page && present?.remove(index) == true) {
                    save(current.copy(entry = current.entry.copy(
                        completedPages = present.size,
                        downloadedBytes = present.sumOf { pageFile(snapshot.entry.id, it).length() },
                        status = if (current.entry.status == DownloadStatus.COMPLETED) DownloadStatus.FAILED else current.entry.status,
                        error = if (current.entry.manga.sourceUrl == LOCAL_SOURCE_URL)
                            "本地文件已损坏，请在下载详情核对文件并修复或另行导入" else "本地章节不完整，继续下载可修复",
                    )))
                }
            }
            return null
        }
        return synchronized(lock) {
            val current = records[snapshot.entry.id]
            if (current?.generation != snapshot.generation || current.pageProofs[index] != snapshot.pageProofs[index]) null
            else page.copy(url = file.toURI().toString())
        }
    }

    private suspend fun transferPage(
        snapshot: DownloadRecord, key: PageTransferKey, client: NetworkClient?, jm: JmDownloadSession?,
    ): Page? {
        localPage(snapshot, key.index)?.let { return it }
        recordPageProgress(key, DownloadPageProgress(DownloadPhase.PREPARING))
        val original = snapshot.pages[key.index]
        val page = resolveScriptPage(context, snapshot.entry.manga.id, snapshot.entry.chapter.id, original, snapshot.route)
        val imageHeaders = snapshot.headers + page.headers
        // Keep the actual request identity for validated partials across pause/restart.
        // The source token and revision remain attached for future explicit refreshes.
        synchronized(lock) {
            val current = records[key.id]
            if (current == null || current.generation != key.generation || current.entry.status !in ACTIVE_STATUSES) return null
            if (current.pages[key.index] != page) save(current.copy(pages = current.pages.mapIndexed { index, value ->
                if (index == key.index) page else value
            }))
        }
        val destination = pageFile(key.id, key.index)
        val partial = downloadPagePartial(destination, page.url, imageHeaders)
        var materializedJm = false
        var ownedClient: NetworkClient? = null
        var ownedJm: JmDownloadSession? = null
        try {
            val canWrite = synchronized(lock) {
                records[key.id]?.let { it.generation == key.generation && it.entry.status in ACTIVE_STATUSES } == true
            }
            if (!canWrite) return null
            destination.parentFile?.mkdirs()
            // A reader can claim an active download before its worker starts. Such a shared
            // transfer still belongs to the download's route; ordinary online reading has no
            // download record and never enters this path.
            val scriptSource = dev.mangaflow.data.SourceKeys.decodeChapter(snapshot.entry.manga.id, snapshot.entry.chapter.id)
                .sourceId.startsWith("js_")
            if (!scriptSource && client == null && jm == null) {
                val route = checkNotNull(snapshot.route) { "下载线路尚未准备，请重试。" }
                ownedJm = createJmDownloadSession(context, snapshot.entry.manga.id, snapshot.entry.chapter.id, route)
                if (ownedJm == null) ownedClient = NetworkClient(
                    connectTimeoutMillis = 20_000, readTimeoutMillis = 45_000, callTimeoutMillis = 90_000,
                    acceptCompression = false, route = route,
                )
            }
            // The JM CDN returns scrambled JPEG bytes. Materialize the decoded page before
            // validating or publishing it; background workers use the native source bridge.
            val scriptFile = if (scriptSource) {
                var scriptReceived = 0L
                val materialized = materializeScriptPage(context, snapshot.entry.manga.id,
                    snapshot.entry.chapter.id, page, snapshot.route, onBytes = { count ->
                        if (count > 0L) {
                            scriptReceived += count
                            recordPageProgress(key, DownloadPageProgress(DownloadPhase.TRANSFERRING,
                                receivedBytes = scriptReceived))
                        }
                    })
                val path = dev.mangaflow.reader.readerFilePath(materialized.url)
                    ?: throw PermanentDownloadException("来源图片未完成解码。")
                val file = File(path)
                require(file.length() in 128L..96L * 1024 * 1024) { "来源图片解码结果无效。" }
                file
            } else null
            val decoded = if (scriptSource) null else (jm ?: ownedJm)?.read(page)
            var streamDigest: String? = null
            val bounds = if (scriptFile != null) {
                // Script transfers retain complete pages on interruption. Their HTTP/TLS
                // transport stays in the restricted source host, including plain images.
                materializedJm = true
                discardDownloadPartial(partial)
                recordPageProgress(key, DownloadPageProgress(DownloadPhase.VERIFYING, retainedBytes = scriptFile.length(), expectedBytes = scriptFile.length()))
                scriptFile.copyTo(partial, overwrite = true)
                syncStorageFile(partial)
                storageImageBounds(partial) ?: throw PermanentDownloadException("来源图片不完整。")
            } else if (decoded != null) {
                materializedJm = true
                discardDownloadPartial(partial)
                if (decoded.size.toLong() !in 128L..(96L * 1024L * 1024L))
                    throw PermanentDownloadException("图片解码后大小无效")
                recordPageProgress(key, DownloadPageProgress(DownloadPhase.VERIFYING, retainedBytes = decoded.size.toLong(), expectedBytes = decoded.size.toLong()))
                partial.writeBytes(decoded)
                syncStorageFile(partial)
                storageImageBounds(partial)
                    ?: throw PermanentDownloadException("解码后的图片不完整")
            } else downloadPageFile(page.url, imageHeaders, partial, client ?: ownedClient,
                onDigest = { streamDigest = it }) { observed ->
                recordPageProgress(key, observed)
            }
            val digest = streamDigest ?: pageContentDigest(partial)
            val savedBytes = partial.length()
            recordPageProgress(key, DownloadPageProgress(DownloadPhase.COMMITTING, expectedBytes = savedBytes, retainedBytes = savedBytes))
            currentCoroutineContext().ensureActive()
            return synchronized(lock) {
                val current = records[key.id] ?: return@synchronized null
                if (current.generation != key.generation || current.entry.status !in ACTIVE_STATUSES) return@synchronized null
                // Only validated, closed files are published; readers can never see a partial write.
                if (destination.exists() && !destination.delete()) throw DownloadStorageException("无法替换本地图片")
                if (!partial.renameTo(destination)) throw DownloadStorageException("无法保存本地图片")
                val available = availablePages.getOrPut(key.id) { mutableSetOf() }
                val newlyAvailable = available.add(key.index)
                // The file was validated and synced before publication. Count a new page once,
                // rather than stat every prior image after each transfer in a long volume.
                val downloadedBytes = if (newlyAvailable) current.entry.downloadedBytes + savedBytes
                    else available.sumOf { pageFile(key.id, it).length() }
                val proof = DownloadPageProof(digest, savedBytes, destination.lastModified())
                mismatches[key.id]?.remove(key.index)
                rememberVerifiedPage(key, destination, savedBytes, proof.modified, proof)
                val versions = pageWriteVersions.getOrPut(key.id) { mutableMapOf() }
                versions[key.index] = (versions[key.index] ?: 0L) + 1L
                val updatedPages = current.pages.mapIndexed { position, value ->
                    if (position == key.index) value.copy(width = bounds.first, height = bounds.second) else value
                }
                val complete = available.size == current.pages.size && validatedGenerations[key.id] == current.generation
                pageProgress.remove(key)
                pageTransferRates.remove(key)
                save(current.copy(pages = updatedPages, pageProofs = current.pageProofs + (key.index to proof),
                    entry = current.entry.copy(
                    completedPages = available.size,
                    downloadedBytes = downloadedBytes,
                    status = if (complete) DownloadStatus.COMPLETED else current.entry.status,
                    error = "", routingError = false,
                    progress = aggregateProgress(current, if (complete) DownloadPhase.COMPLETED else null),
                )))
                updatedPages[key.index].copy(url = destination.toURI().toString())
            }
        } finally {
            synchronized(lock) {
                pageTransferRates.remove(key)
                if (pageProgress.remove(key) != null) records[key.id]?.takeIf { it.generation == key.generation }?.let { latest ->
                    records[key.id] = latest.copy(entry = latest.entry.copy(progress = aggregateProgress(latest)))
                    publish(key.id, progressOnly = true)
                }
            }
            runCatching { ownedClient?.close() }
            runCatching { ownedJm?.close() }
            // Generic HTTP partials retain their verified resume metadata across interruptions.
            // JM is materialized as a complete decoded image and only resumes by saved page.
            if (materializedJm || !partial.exists()) discardDownloadPartial(partial)
        }
    }

    fun entryFor(mangaId: String, chapterId: String): DownloadEntry? = synchronized(lock) {
        records[chapterKey(mangaId, chapterId)]?.entry
    }

    internal fun record(id: String): DownloadRecord? = synchronized(lock) { records[id] }

    /** Registration and invalidation share the state lock, so a late worker cannot start writing. */
    internal fun beginTransfer(id: String, workId: String, retryAttempt: Boolean): DownloadRecord? = synchronized(lock) {
        val record = records[id] ?: return@synchronized null
        if (record.workId != workId || record.entry.needsSourceRefresh ||
            record.entry.status !in listOf(DownloadStatus.QUEUED, DownloadStatus.RUNNING, DownloadStatus.WAITING)) return@synchronized null
        if (writers[id] != null) return@synchronized null
        val failure = transferFailures[id]?.takeIf { it.generation == record.generation }
        if (retryAttempt) transferFailures.remove(id)
        else if (failure != null) throw failure.error
        val prepared = if (record.route != null) record else record.copy(
            route = currentChapterRoute(record.entry.manga.id, record.entry.chapter.id),
        ).also(::save)
        writers[id] = ChapterWriter(workId)
        prepared
    }

    internal suspend fun endTransfer(
        id: String, workId: String, closeTransport: () -> Unit = {},
    ) = withContext(NonCancellable) {
        val closing = synchronized(lock) {
            val writer = writers[id]?.takeIf { it.workId == workId } ?: return@synchronized null
            writers.remove(id)
            val all = pageTransfers.filterKeys { it.id == id }.values.toList()
            // Reader-owned pages finish on their original transport; only background work stops.
            val background = pageTransfers.filter { (key, _) ->
                key.id == id && (foregroundPageUsers[key] ?: 0) == 0
            }.values.toList()
            background.forEach { it.cancel() }
            Triple(writer, background, all)
        }
        if (closing == null) {
            closeTransport()
            return@withContext
        }
        try { closing.second.forEach { it.join() } }
        finally {
            closing.first.finished.complete(Unit)
            val readers = closing.third.filterNot { it.isCompleted }
            if (readers.isEmpty()) closeTransport()
            else scope.launch {
                try { readers.forEach { it.join() } }
                finally { closeTransport() }
            }
        }
    }

    private fun detachWriter(record: DownloadRecord): FileChange {
        val writer = writers[record.entry.id]
        clearProgress(record.entry.id)
        val now = wallTimeMillis()
        val rejected = mismatches[record.entry.id]
        val proofs = if (rejected.isNullOrEmpty()) record.pageProofs else record.pageProofs.mapValues { (index, value) ->
            if (rejected?.get(index) == value.digest) value.copy(suspect = true) else value
        }
        val detached = record.copy(pageProofs = proofs, workId = "", generation = randomUuid(),
            entry = record.entry.copy(status = DownloadStatus.PAUSED, error = "",
            progress = DownloadProgress(phase = DownloadPhase.PAUSED, updatedAt = now, phaseStartedAt = now,
                routeLabel = record.entry.progress.routeLabel))).withProgressState()
        save(detached)
        transferFailures.remove(record.entry.id)
        verifiedPageFiles.keys.removeAll { it.id == record.entry.id }
        val transfers = pageTransfers.filterKeys { it.id == record.entry.id }.values.toList()
        return FileChange(record, detached, listOfNotNull(record.workId.takeIf(String::isNotBlank), writer?.workId).distinct(), writer, transfers)
    }

    private suspend fun stopWriter(change: FileChange) {
        change.transfers.forEach { it.cancel() }
        try {
            for (workId in change.workIds) {
                scheduler.cancel(workId)
            }
            // Only the affected chapter is awaited. A timeout leaves its files and invalidated
            // generation intact; callers never proceed to removal/replacement with a live writer.
            withTimeout(30_000) {
                change.writer?.finished?.await()
                change.transfers.forEach { it.join() }
            }
        } catch (failure: TimeoutCancellationException) {
            throw IOException("下载尚未完全暂停，请稍后重试", failure)
        }
    }

    private class ChapterWriter(val workId: String, val finished: CompletableDeferred<Unit> = CompletableDeferred())
    private data class PageTransferKey(val id: String, val generation: String, val index: Int)
    private data class VerifiedPageFile(val bytes: Long, val modifiedAt: Long?, val proof: DownloadPageProof?)
    private data class TransferFailure(val generation: String, val error: Exception)
    private data class FileChange(
        val previous: DownloadRecord, val detached: DownloadRecord, val workIds: List<String>,
        val writer: ChapterWriter?, val transfers: List<Deferred<Page?>>,
    )

    internal fun update(id: String, workId: String, networkFailure: Boolean = false,
        transform: (DownloadEntry) -> DownloadEntry) = synchronized(lock) {
        val record = records[id] ?: return@synchronized
        if (record.workId != workId || record.entry.status == DownloadStatus.PAUSED) return@synchronized
        val next = transform(record.entry)
        if (next == record.entry && !networkFailure) return@synchronized
        // A page requested by the reader can finish the chapter while the worker is updating its
        // notification. Late cancellation/bookkeeping must not turn those saved images into failure.
        if (record.entry.status == DownloadStatus.COMPLETED && next.status != DownloadStatus.COMPLETED) return@synchronized
        if (record.entry.status == DownloadStatus.FAILED && record.entry.needsSourceRefresh && !next.needsSourceRefresh) return@synchronized
        try { save(record.copy(entry = next, networkAttempts = record.networkAttempts + if (networkFailure) 1 else 0)) }
        catch (error: Exception) { memoryFailure(id, error); throw error }
    }

    /** Admission is observable while waiting, without claiming that any image has been downloaded. */
    internal fun admissionWait(id: String, workId: String, token: String,
        reason: DownloadWaitReason?, retryAt: Long? = null) = synchronized(lock) {
        val record = records[id]?.takeIf { it.workId == workId && it.entry.status in ACTIVE_STATUSES }
            ?: return@synchronized
        val waits = admissionWaits.getOrPut(id) { mutableMapOf() }
        if (reason == null) waits.remove(token) else waits[token] = reason to retryAt
        if (waits.isEmpty()) admissionWaits.remove(id)
        val next = aggregateProgress(record)
        // The policy's countdown may change every wake; persist only real state changes.
        val previous = record.entry.progress
        val changed = next.phase != previous.phase || next.waitingReason != previous.waitingReason ||
            (next.retryAt == null) != (previous.retryAt == null) ||
            next.retryAt != null && previous.retryAt != null && kotlin.math.abs(next.retryAt - previous.retryAt) >= 1_000L
        if (changed) {
            val status = if (token == "chapter" && reason != null) DownloadStatus.WAITING else record.entry.status
            save(record.copy(entry = record.entry.copy(status = status, progress = next)))
        }
    }

    internal fun prepareExecution(id: String, workId: String) = synchronized(lock) {
        val record = records[id]?.takeIf { it.workId == workId && it.entry.status in ACTIVE_STATUSES }
            ?: return@synchronized
        admissionWaits.remove(id)
        val now = wallTimeMillis()
        save(record.copy(entry = record.entry.copy(status = DownloadStatus.RUNNING, error = "", routingError = false,
            progress = DownloadProgress(phase = DownloadPhase.PREPARING, updatedAt = now, phaseStartedAt = now,
                routeLabel = record.route?.progressLabel().orEmpty()))))
    }

    private fun recordPageProgress(key: PageTransferKey, progress: DownloadPageProgress) = synchronized(lock) {
        val record = records[key.id]?.takeIf { it.generation == key.generation && it.entry.status in ACTIVE_STATUSES }
            ?: return@synchronized
        val previous = pageProgress[key]
        val safe = progress.copy(receivedBytes = progress.receivedBytes.coerceAtLeast(0),
            retainedBytes = progress.retainedBytes.coerceAtLeast(0), expectedBytes = progress.expectedBytes?.takeIf { it > 0L })
        pageProgress[key] = safe
        val rate = transferRates.getOrPut(key.id) { TransferRate(key.generation) }
        if (rate.generation != key.generation) return@synchronized
        // Restarts begin a new attempt; a server ignoring Range must not produce a negative sample.
        val newBytes = if (safe.receivedBytes >= (previous?.receivedBytes ?: 0L))
            safe.receivedBytes - (previous?.receivedBytes ?: 0L) else safe.receivedBytes
        val now = wallTimeMillis()
        val monotonic = monotonicTimeMillis()
        val pageClock = pageTransferRates.getOrPut(key) { TransferRate(key.generation) }
        pageClock.transferred += newBytes
        if (newBytes > 0L) pageClock.lastProgressAt = now
        pageClock.updatedAt = now
        if (previous?.phase != safe.phase) pageClock.phaseStartedAt = now
        rate.transferred += newBytes
        if (newBytes > 0L) rate.lastProgressAt = now
        if (rate.samples.isEmpty() || monotonic - rate.samples.last().first >= 250L) {
            rate.samples.addLast(monotonic to rate.transferred)
            while (rate.samples.size > 2 && monotonic - rate.samples.first().first > 3_000L) rate.samples.removeFirst()
        }
        val phaseChanged = previous?.phase != safe.phase
        if (phaseChanged || now < record.entry.progress.updatedAt || now - record.entry.progress.updatedAt >= 250L) {
            records[key.id] = record.copy(entry = record.entry.copy(progress = aggregateProgress(record)))
            publish(key.id, progressOnly = true)
        }
    }

    private fun aggregateProgress(record: DownloadRecord, explicitPhase: DownloadPhase? = null): DownloadProgress {
        val current = record.entry.progress
        val samples = pageProgress.filterKeys { it.id == record.entry.id && it.generation == record.generation }
        val chosen = samples.entries.minWithOrNull(compareBy<Map.Entry<PageTransferKey, DownloadPageProgress>> {
            when (it.value.phase) { DownloadPhase.TRANSFERRING -> 0; DownloadPhase.VERIFYING -> 1
                DownloadPhase.COMMITTING -> 2; DownloadPhase.FIRST_BYTE_WAIT -> 3; DownloadPhase.CONNECTING -> 4; else -> 5 }
        }.thenBy { it.key.index })
        val wait = admissionWaits[record.entry.id]?.values?.minByOrNull { (reason, _) -> reason.ordinal }
        val phase = explicitPhase ?: when (record.entry.status) {
            DownloadStatus.COMPLETED -> DownloadPhase.COMPLETED
            DownloadStatus.PAUSED -> DownloadPhase.PAUSED
            DownloadStatus.FAILED -> DownloadPhase.FAILED
            else -> chosen?.value?.phase ?: if (wait != null) DownloadPhase.WAITING else when (current.phase) {
                DownloadPhase.PREPARING -> DownloadPhase.PREPARING
                else -> DownloadPhase.QUEUED
            }
        }
        val page = chosen?.key?.index
        val now = wallTimeMillis()
        val rate = transferRates[record.entry.id]?.takeIf { it.generation == record.generation }
        val elapsed = rate?.samples?.let { if (it.size >= 2) it.last().first - it.first().first else 0L } ?: 0L
        val speed = if (phase == DownloadPhase.TRANSFERRING && elapsed >= 500L && rate != null &&
            rate.lastProgressAt?.let { now - it <= 4_000L } == true)
            ((rate.samples.last().second - rate.samples.first().second) * 1_000L / elapsed).takeIf { it > 0L } else null
        val onePage = samples.values.singleOrNull()
        return DownloadProgress(phase = phase, pageIndex = page, activePages = samples.size,
            receivedBytes = samples.values.sumOf { it.receivedBytes + it.retainedBytes },
            transferredBytes = rate?.transferred ?: current.transferredBytes,
            expectedBytes = onePage?.expectedBytes, bytesPerSecond = speed, updatedAt = now,
            phaseStartedAt = if (current.phase == phase && current.pageIndex == page && current.phaseStartedAt > 0L) current.phaseStartedAt else now,
            lastProgressAt = rate?.lastProgressAt ?: current.lastProgressAt,
            waitingReason = if (chosen == null) wait?.first else null,
            retryAt = if (chosen == null) wait?.second else null,
            routeLabel = record.route?.progressLabel() ?: current.routeLabel,
            failureReason = current.failureReason, httpStatus = current.httpStatus,
            workId = record.workId, generation = record.generation)
    }

    private fun clearProgress(id: String) {
        pageProgress.keys.removeAll { it.id == id }
        pageTransferRates.keys.removeAll { it.id == id }
        admissionWaits.remove(id)
        transferRates.remove(id)
    }

    private fun DownloadRecord.withProgressState(): DownloadRecord {
        val old = entry.progress
        val phase = when (entry.status) {
            DownloadStatus.COMPLETED -> DownloadPhase.COMPLETED
            DownloadStatus.PAUSED -> DownloadPhase.PAUSED
            DownloadStatus.FAILED -> DownloadPhase.FAILED
            DownloadStatus.QUEUED -> if (old.activePages > 0) old.phase else DownloadPhase.QUEUED
            else -> old.phase
        }
        val now = wallTimeMillis()
        val terminal = entry.status in setOf(DownloadStatus.COMPLETED, DownloadStatus.PAUSED, DownloadStatus.FAILED)
        val next = old.copy(phase = phase,
            phaseStartedAt = if (old.phase == phase && old.phaseStartedAt > 0L) old.phaseStartedAt else now,
            routeLabel = route?.progressLabel() ?: old.routeLabel,
            workId = workId, generation = generation,
            activePages = if (terminal) 0 else old.activePages,
            pageIndex = if (terminal) null else old.pageIndex,
            receivedBytes = if (terminal) 0 else old.receivedBytes,
            expectedBytes = if (terminal) null else old.expectedBytes,
            bytesPerSecond = if (terminal || phase == DownloadPhase.WAITING) null else old.bytesPerSecond,
            waitingReason = if (terminal) null else old.waitingReason,
            retryAt = if (terminal) null else old.retryAt)
        return if (next == old) this else copy(entry = entry.copy(progress = next))
    }

    private class TransferRate(val generation: String) {
        val identity = randomUuid()
        var transferred = 0L
        var lastProgressAt: Long? = null
        var updatedAt = 0L
        var phaseStartedAt = 0L
        val samples = ArrayDeque<Pair<Long, Long>>()
    }

    internal fun pageFile(id: String, index: Int): File = File(directory(id), "${index.toString().padStart(5, '0')}.img")
    internal fun directory(id: String): File {
        require(id.matches(SHA256_HEX))
        return File(root, id)
    }

    /** Reconcile persisted intent against the scheduler without holding the state lock during reads. */
    private suspend fun reconcileRestoredRecords() {
        // Startup and repeated foreground notifications share one reconciliation pass.
        if (!reconcileLock.tryLock()) return
        try {
            val ids = synchronized(lock) { records.keys.sortedBy { if (it in readerPositions) 0 else 1 } }
            for (id in ids) {
                prepareChapter(id)
                val snapshot = synchronized(lock) { records[id] } ?: continue
                val active = snapshot.entry.status in ACTIVE_STATUSES
                if (!active && snapshot.entry.status != DownloadStatus.COMPLETED) continue
                // A failed scheduler read is unknown, never evidence that a worker disappeared.
                val workInfo = if (active && snapshot.workId.isNotBlank()) {
                    try {
                        scheduler.state(snapshot.workId)
                    } catch (_: IllegalArgumentException) { null }
                      catch (_: Exception) { continue }
                } else null
                val hasLiveWork = workInfo != null && workInfo in listOf(DownloadTaskState.ENQUEUED, DownloadTaskState.RUNNING, DownloadTaskState.BLOCKED)
                synchronized(lock) {
                    // A pause, retry, refresh, deletion, or worker progress supersedes this snapshot.
                    if (records[snapshot.entry.id] !== snapshot) return@synchronized
                    val present = availablePages[id].orEmpty()
                    val complete = snapshot.pages.isNotEmpty() && present.size == snapshot.pages.size
                    // Settled records need only the verified count. Read file lengths only when repairing a record.
                    fun presentBytes() = present.sumOf { pageFile(id, it).length() }
                    try {
                        when {
                            snapshot.entry.status == DownloadStatus.COMPLETED && !complete -> save(snapshot.copy(entry = snapshot.entry.copy(
                                status = DownloadStatus.FAILED,
                                completedPages = present.size,
                                downloadedBytes = presentBytes(),
                                needsSourceRefresh = snapshot.pages.isEmpty() && snapshot.entry.manga.sourceUrl != LOCAL_SOURCE_URL,
                                error = if (snapshot.entry.manga.sourceUrl == LOCAL_SOURCE_URL)
                                    "本地文件已损坏，请在下载详情核对文件并修复或另行导入" else "本地章节不完整，继续下载可修复",
                            )))
                            active && !hasLiveWork && complete -> save(snapshot.copy(entry = snapshot.entry.copy(
                                status = DownloadStatus.COMPLETED,
                                completedPages = present.size,
                                downloadedBytes = presentBytes(),
                                needsSourceRefresh = false,
                                error = "",
                            )))
                            active && !hasLiveWork && (snapshot.entry.needsSourceRefresh || snapshot.pages.isEmpty()) -> save(snapshot.copy(entry = snapshot.entry.copy(
                                status = DownloadStatus.FAILED,
                                needsSourceRefresh = true,
                                error = "图片地址需要刷新，请刷新并重试",
                            )))
                            active && !hasLiveWork -> {
                                save(snapshot.copy(entry = snapshot.entry.copy(
                                    status = DownloadStatus.QUEUED,
                                    completedPages = present.size,
                                    downloadedBytes = presentBytes(),
                                    error = "",
                                )))
                                schedule(snapshot.entry.id)
                            }
                            snapshot.entry.status == DownloadStatus.RUNNING && workInfo == DownloadTaskState.ENQUEUED -> save(snapshot.copy(entry = snapshot.entry.copy(
                                status = DownloadStatus.WAITING, error = "等待系统恢复下载",
                            )))
                            else -> Unit
                        }
                    } catch (error: Exception) { memoryFailure(snapshot.entry.id, error) }
                }
            }
        } finally { reconcileLock.unlock() }
    }

    /** Cache only a checked file version; replacement, truncation or deletion forces validation again. */
    private suspend fun readablePageFile(
        snapshot: DownloadRecord, index: Int, file: File, deep: Boolean = false,
    ): VerifiedPageFile? {
        val key = PageTransferKey(snapshot.entry.id, snapshot.generation, index)
        val metadata = FileSystem.SYSTEM.metadataOrNull(file.nativePath)
        val bytes = metadata?.takeIf { it.isRegularFile && it.symlinkTarget == null }?.size?.takeIf { it > 0L }
        val modifiedAt = metadata?.lastModifiedAtMillis
        val proof = snapshot.pageProofs[index]
        fun invalid(): VerifiedPageFile? {
            synchronized(lock) { verifiedPageFiles.remove(key) }
            return null
        }
        if (bytes == null || proof != null && bytes != proof.bytes) return invalid()
        val reference = snapshot.localDigests.getOrNull(index) ?: proof?.digest
        val rejected = reference != null && synchronized(lock) { mismatches[key.id]?.get(index) == reference }
        if (!deep && !rejected && modifiedAt != null) {
            val cached = synchronized(lock) {
                verifiedPageFiles[key]?.takeIf { it.bytes == bytes && it.modifiedAt == modifiedAt && it.proof == proof }?.also {
                    verifiedPageFiles.remove(key)
                    verifiedPageFiles[key] = it
                }
            }
            if (cached != null) return cached
        }
        if (storageImageBounds(file) == null) return invalid()
        // Startup and prefetch do not hash the entire shelf. A changed file must
        // match the stored original. Explicit inspection bypasses both caches.
        val expected = if (deep || rejected) reference
            else proof?.takeUnless { it.matchesMetadata(bytes, modifiedAt) }?.digest
        if (expected != null) {
            val digest = try { pageContentDigest(file) } catch (_: IOException) { return invalid() }
            val after = FileSystem.SYSTEM.metadataOrNull(file.nativePath)
            if (after == null || !after.isRegularFile || after.symlinkTarget != null ||
                after.size != bytes || after.lastModifiedAtMillis != modifiedAt) return invalid()
            synchronized(lock) {
                val live = records[key.id]
                if (live?.generation == key.generation &&
                    (live.localDigests.getOrNull(index) ?: live.pageProofs[index]?.digest) == expected) {
                    if (digest != expected) mismatches.getOrPut(key.id) { mutableMapOf() }[index] = expected
                    else mismatches[key.id]?.remove(index)
                }
            }
            if (digest != expected) return invalid()
        }
        if (modifiedAt != null) rememberVerifiedPage(key, file, bytes, modifiedAt, proof)
        return VerifiedPageFile(bytes, modifiedAt, proof)
    }

    private fun rememberVerifiedPage(key: PageTransferKey, file: File, bytes: Long, modifiedAt: Long,
        proof: DownloadPageProof?) {
        val metadata = FileSystem.SYSTEM.metadataOrNull(file.nativePath) ?: return
        val actualModified = metadata.lastModifiedAtMillis ?: return
        if (!metadata.isRegularFile || bytes <= 0L || metadata.size != bytes ||
            metadata.symlinkTarget != null || actualModified != modifiedAt) return
        synchronized(lock) {
            if (records[key.id]?.generation != key.generation) return@synchronized
            verifiedPageFiles.remove(key)
            verifiedPageFiles[key] = VerifiedPageFile(bytes, actualModified, proof)
            while (verifiedPageFiles.size > MAX_VERIFIED_PAGES) verifiedPageFiles.remove(verifiedPageFiles.keys.first())
        }
    }

    /** Called only at startup or after old writers have stopped. */
    private fun prunePartialDownloads(id: String, pages: List<Page>, headers: Map<String, String>) {
        val folder = directory(id)
        val files = folder.listFiles().orEmpty().filter { ".part" in it.name }
        if (files.isEmpty()) return
        val expected = pages.mapIndexed { index, page ->
            downloadPagePartial(pageFile(id, index), page.url, headers + page.headers).name
        }.toSet()
        for (file in files) {
            val partialName = when {
                file.name.endsWith(".part") -> file.name
                ".part.json" in file.name -> file.name.substringBefore(".part.json") + ".part"
                else -> continue
            }
            val partial = File(folder, partialName)
            if (partialName !in expected || !partial.exists()) discardDownloadPartial(partial)
        }
    }

    private fun isReadableImage(file: File): Boolean = file.isFile && file.length() > 0 && storageImageBounds(file) != null

    private fun schedule(id: String, userInitiated: Boolean = false) {
        val record = records[id] ?: return
        val workId = randomUuid()
        save(record.copy(workId = workId))
        try { scheduler.schedule(id, workId, userInitiated = userInitiated) }
        catch (error: Exception) { memoryFailure(id, error); throw error }
    }

    private fun save(record: DownloadRecord) {
        val normalized = record.withProgressState()
        try { writeManifest(directory(normalized.entry.id), normalized) }
        catch (failure: Throwable) {
            // Even if an old file was restored after a failed write, do not grant
            // new durable ownership until a later successful write or restore.
            persistedGenerations.remove(normalized.entry.id)
            throw failure
        }
        persistedGenerations[normalized.entry.id] = normalized.generation
        val previous = records[normalized.entry.id]
        records[normalized.entry.id] = normalized
        if (normalized.entry.status in setOf(DownloadStatus.PAUSED, DownloadStatus.COMPLETED, DownloadStatus.FAILED))
            clearProgress(normalized.entry.id)
        publish(normalized.entry.id.takeIf { previous?.entry?.createdAt == normalized.entry.createdAt })
    }

    private fun writeManifest(targetDirectory: File, record: DownloadRecord) {
        try {
            targetDirectory.mkdirs()
            val atomic = AtomicFile(File(targetDirectory, "manifest.json"))
            val stream = atomic.startWrite()
            try {
                val owner = scriptImageOwner(record.entry.manga.id, record.entry.chapter.id)
                val script = dev.mangaflow.data.SourceKeys.decodeChapter(record.entry.manga.id, record.entry.chapter.id)
                    .sourceId.startsWith("js_")
                val protected = record.copy(pages = record.pages.map { page ->
                    if (script || page.headers.isNotEmpty() || page.headerSecretRef.isNotEmpty())
                        protectScriptPageHeaders(context, owner, page.copy(headers = record.headers + page.headers))
                    else page
                })
                stream.write(protected.toJson().toString().encodeToByteArray())
                atomic.finishWrite(stream)
            } catch (error: Throwable) {
                atomic.failWrite(stream)
                throw error
            }
        } catch (failure: IOException) {
            throw DownloadStorageException("无法保存下载状态，请检查可用空间", failure)
        }
    }

    private fun DownloadRecord.publishedEntry(): DownloadEntry {
        val repair = entry.manga.sourceUrl == LOCAL_SOURCE_URL && pages.isNotEmpty() && localDigests.size == pages.size
        return if (entry.progress.generation == generation && entry.canRepairLocal == repair) entry
        else entry.copy(progress = entry.progress.copy(generation = generation), canRepairLocal = repair)
    }

    private fun publish(changedId: String? = null, progressOnly: Boolean = false) {
        val previous = _entries.value
        // The order only changes on insert, removal or a different creation time.
        // Never edit an emitted list. A transfer copies references, without re-reading every record.
        val changed = if (changedId != null && previous.size == records.size) {
            previous.updated(records.getValue(changedId).publishedEntry(), progressOnly)
        } else null
        _entries.value = changed ?: DownloadQueueSnapshot(
            records.values.sortedByDescending { it.entry.createdAt }.map { it.publishedEntry() }
        )
    }

    private fun memoryFailure(id: String, error: Exception, generation: String? = null) = synchronized(lock) {
        val record = records[id] ?: return@synchronized
        if (generation != null && record.generation != generation) return@synchronized
        records[id] = record.copy(entry = record.entry.copy(status = DownloadStatus.FAILED, error = error.message ?: "无法保存下载状态")).withProgressState()
        publish()
    }

    companion object {
        const val DOWNLOAD_TAG = "mangaflow-chapter-download"
        const val LOCAL_SOURCE_URL = "local://import"
        const val LOCAL_SOURCE_UUID = "local-import"
        internal const val LOCAL_PAGE_SCHEME = "local-import://"
        private const val IMPORT_DIRECTORY_PREFIX = ".import-"
        private const val MAX_IMPORT_PAGES = 5_000
        private const val MAX_VERIFIED_PAGES = 1_024
        private const val MAX_IMPORT_DEPTH = 16
        private const val MAX_IMPORT_PAGE_BYTES = 128L * 1024L * 1024L
        private const val MAX_IMPORT_BYTES = 1_500L * 1024L * 1024L
        private val ACTIVE_STATUSES = setOf(DownloadStatus.QUEUED, DownloadStatus.RUNNING, DownloadStatus.WAITING)
        private val SHA256_HEX = Regex("[a-f0-9]{64}")
        private val instanceLock = StorageLock()
        @Volatile private var instance: DownloadStore? = null
        fun get(context: Context): DownloadStore = instance ?: synchronized(instanceLock) {
            instance ?: DownloadStore(context).also { instance = it }
        }
        private fun workName(id: String) = "mangaflow-download-$id"
        private fun chapterKey(mangaId: String, chapterId: String) = sha256("$mangaId\u0000$chapterId".encodeToByteArray()).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
        private fun stableDigest(value: String) = sha256(value.encodeToByteArray()).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
    }
}

private data class ImportedPage(val width: Int, val height: Int, val digest: String? = null)
private data class RawImportedPage(val name: String, val file: File, val page: ImportedPage)

internal fun isImageName(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in setOf(
    "jpg", "jpeg", "png", "webp", "gif", "bmp", "avif",
)

internal fun <T> compareByNatural(selector: (T) -> String): Comparator<T> = Comparator { left, right ->
    naturalCompare(selector(left), selector(right))
}

private fun naturalCompare(left: String, right: String): Int {
    var leftIndex = 0
    var rightIndex = 0
    while (leftIndex < left.length && rightIndex < right.length) {
        val leftChar = left[leftIndex]
        val rightChar = right[rightIndex]
        if (leftChar.isDigit() && rightChar.isDigit()) {
            val leftStart = leftIndex
            val rightStart = rightIndex
            while (leftIndex < left.length && left[leftIndex].isDigit()) leftIndex++
            while (rightIndex < right.length && right[rightIndex].isDigit()) rightIndex++
            val leftNumber = left.substring(leftStart, leftIndex).trimStart('0')
            val rightNumber = right.substring(rightStart, rightIndex).trimStart('0')
            val normalizedLeft = leftNumber.ifEmpty { "0" }
            val normalizedRight = rightNumber.ifEmpty { "0" }
            val lengthOrder = normalizedLeft.length.compareTo(normalizedRight.length)
            if (lengthOrder != 0) return lengthOrder
            val numberOrder = normalizedLeft.compareTo(normalizedRight)
            if (numberOrder != 0) return numberOrder
            val zeroOrder = (leftIndex - leftStart).compareTo(rightIndex - rightStart)
            if (zeroOrder != 0) return zeroOrder
        } else {
            val charOrder = leftChar.lowercaseChar().compareTo(rightChar.lowercaseChar())
            if (charOrder != 0) return charOrder
            leftIndex++
            rightIndex++
        }
    }
    return (left.length - leftIndex).compareTo(right.length - rightIndex)
}

private fun pageManifestIdentity(page: Page): String = if (page.sourceImageToken.isNotEmpty())
    page.sourceRevision + ":" + page.sourceImageToken else page.url.substringBefore('?')

private fun DownloadRecord.toJson() = JSONObject().apply {
    put("schema", 1)
    put("id", entry.id)
    put("manga", entry.manga.toJson())
    put("chapter", entry.chapter.toJson())
    put("status", entry.status.name)
    put("completedPages", entry.completedPages)
    put("totalPages", entry.totalPages)
    put("downloadedBytes", entry.downloadedBytes)
    put("error", entry.error)
    put("needsSourceRefresh", entry.needsSourceRefresh)
    put("routingError", entry.routingError)
    put("createdAt", entry.createdAt)
    writeChapterDownloadPostAction(entry.postAction)
    put("workId", workId)
    put("generation", generation)
    put("networkAttempts", networkAttempts)
    if (localDigests.isNotEmpty()) put("localDigests", JSONArray(localDigests))
    writePageProofs(pageProofs)
    put("progress", JSONObject().apply {
        put("phase", entry.progress.phase.name)
        put("phaseStartedAt", entry.progress.phaseStartedAt)
        entry.progress.waitingReason?.let { put("waitingReason", it.name) }
        entry.progress.retryAt?.let { put("retryAt", it) }
        entry.progress.failureReason?.let { put("failureReason", it.name) }
        entry.progress.httpStatus?.let { put("httpStatus", it) }
    })
    route?.let { put("route", it.toDownloadJson()) }
    put("pages", JSONArray(pages.map { it.toJson() }))
    put("headers", JSONObject(headers.filterKeys { it.equals("Referer", true) || it.equals("User-Agent", true) || it.equals("Accept", true) }))
}

private fun readRecord(json: JSONObject): DownloadRecord {
    val pages = json.getJSONArray("pages").let { array -> (0 until array.length()).map { readPage(array.getJSONObject(it)) } }
    val headers = json.optJSONObject("headers") ?: JSONObject()
    var invalidRoute = false
    val route = try {
        if (json.has("route") && !json.isNull("route")) readDownloadRoute(json.getJSONObject("route")) else null
    } catch (_: Exception) {
        // Preserve the chapter/files if only its optional route metadata is damaged.
        invalidRoute = true
        null
    }
    val savedStatus = DownloadStatus.entries.firstOrNull { it.name == json.optString("status") }
        ?: DownloadStatus.FAILED
    val routeProblem = invalidRoute && savedStatus != DownloadStatus.COMPLETED
    val savedProgress = json.optJSONObject("progress")
    // A dead process cannot still be receiving. Retain only its durable wait/failure facts.
    val restoredPhase = when (savedStatus) {
        DownloadStatus.COMPLETED -> DownloadPhase.COMPLETED
        DownloadStatus.PAUSED -> DownloadPhase.PAUSED
        DownloadStatus.FAILED -> DownloadPhase.FAILED
        DownloadStatus.QUEUED -> DownloadPhase.QUEUED
        else -> DownloadPhase.WAITING
    }
    val restoredWait = DownloadWaitReason.entries.firstOrNull { it.name == savedProgress?.optString("waitingReason") }
    return DownloadRecord(
        entry = DownloadEntry(
            id = json.getString("id"),
            manga = readManga(json.getJSONObject("manga")),
            chapter = readChapter(json.getJSONObject("chapter")),
            status = if (routeProblem) DownloadStatus.FAILED else savedStatus,
            completedPages = json.optInt("completedPages"),
            totalPages = pages.size,
            downloadedBytes = json.optLong("downloadedBytes"),
            error = if (routeProblem) "已保存的下载线路无效，请重新选择线路并重试。" else json.optString("error"),
            needsSourceRefresh = json.optBoolean("needsSourceRefresh", false),
            routingError = savedStatus != DownloadStatus.COMPLETED && (routeProblem || json.optBoolean("routingError", false)),
            createdAt = json.optLong("createdAt"),
            progress = DownloadProgress(phase = if (routeProblem) DownloadPhase.FAILED else restoredPhase,
                phaseStartedAt = savedProgress?.optLong("phaseStartedAt") ?: 0L,
                routeLabel = route?.progressLabel().orEmpty(),
                waitingReason = if (restoredPhase == DownloadPhase.WAITING) restoredWait ?: DownloadWaitReason.SYSTEM_SUSPENDED else null,
                retryAt = savedProgress?.takeIf { it.has("retryAt") }?.optLong("retryAt")?.takeIf { it > 0L },
                failureReason = if (routeProblem) DownloadFailureReason.ROUTE else DownloadFailureReason.entries.firstOrNull {
                    it.name == savedProgress?.optString("failureReason") },
                httpStatus = savedProgress?.takeIf { it.has("httpStatus") }?.optInt("httpStatus")),
            postAction = json.readChapterDownloadPostAction(),
        ),
        pages = pages,
        headers = headers.keys().asSequence().associateWith(headers::getString),
        workId = json.optString("workId"),
        generation = json.optString("generation").ifBlank { randomUuid() },
        route = route,
        networkAttempts = json.optInt("networkAttempts").coerceIn(0, 4),
        pageProofs = json.pageProofs(pages.size),
        // Damaged or pre-upgrade optional metadata must never make a readable chapter disappear.
        localDigests = json.optJSONArray("localDigests")?.takeIf { it.length() == pages.size && pages.size in 1..5000 }
            ?.let { digest -> pages.indices.map { digest.opt(it) as? String ?: "" } }
            ?.takeIf { values -> values.all { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } } }
            .orEmpty(),
    )
}

private fun DownloadRouteSnapshot.progressLabel(): String = when (mode) {
    DownloadRouteMode.SYSTEM -> "跟随系统"
    DownloadRouteMode.DIRECT -> if (relayBinding != null) "Relay 直连" else "直连"
    DownloadRouteMode.PROXY -> if (relayBinding != null) "Relay 代理" else "指定代理"
}

/** No secrets are stored: only this task's already resolved endpoint and mode. */
private fun DownloadRouteSnapshot.toDownloadJson() = JSONObject().apply {
    put("mode", mode.name)
    writeRelayBinding(this)
    proxy?.let { endpoint ->
        put("host", endpoint.host); put("port", endpoint.port); put("type", endpoint.type.name)
    }
}

private fun readDownloadRoute(json: JSONObject): DownloadRouteSnapshot {
    val mode = DownloadRouteMode.entries.firstOrNull { it.name == json.optString("mode") }
        ?: throw DownloadRouteException("已保存的下载线路无效，请重新选择线路并重试。")
    val binding = readRelayBinding(json)
    val proxy = if (mode == DownloadRouteMode.PROXY && binding == null) {
        val type = DownloadProxyType.entries.firstOrNull { it.name == json.optString("type") }
            ?: throw DownloadRouteException("已保存的代理类型无效，请重新选择线路并重试。")
        DownloadProxyEndpoint(json.getString("host"), json.getInt("port"), type)
    } else null
    return DownloadRouteSnapshot(mode, proxy, binding).checked()
}
