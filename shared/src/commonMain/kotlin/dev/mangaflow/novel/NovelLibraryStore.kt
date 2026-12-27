package dev.mangaflow.novel

import dev.mangaflow.background.ApplicationOperations
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.sha256File
import dev.mangaflow.platform.storage.StorageAtomicFile
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.StorageLock
import dev.mangaflow.platform.storage.filesDir
import dev.mangaflow.platform.storage.syncStorageFile
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.ReadingBackupFailure
import dev.mangaflow.storage.ReadingBackupGuard
import dev.mangaflow.storage.ReadingBackupPart
import dev.mangaflow.sync.LanLibrarySnapshot
import dev.mangaflow.sync.LanReadingBook
import dev.mangaflow.sync.LanReadingItem
import dev.mangaflow.sync.captureNovelReading
import dev.mangaflow.sync.projectNovelReading
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.ByteString.Companion.toByteString
import okio.FileSystem
import okio.SYSTEM

internal data class NovelCheckpoint(
    val book: NovelBook,
    val volumeId: String,
    val chapter: NovelChapter,
    val blockIndex: Int,
    val updatedAt: Long,
    val anchor: NovelTextAnchor? = null,
)

internal data class NovelDownload(
    val book: NovelBook,
    val volumeId: String,
    val chapter: NovelChapter,
    val savedAt: Long,
    val generation: String,
    val order: NovelOfflineOrder? = null,
)

internal data class NovelArchiveCheck(val checked: Int, val damaged: Int, val partial: Int, val skipped: Int)
internal typealias NovelArchiveInspector = suspend (List<NovelDownload>, (Int) -> Unit) -> NovelArchiveCheck

internal class NovelDownloadConflict : Exception()

// A selected recent cursor and an independently merged chapter cursor can
// refer to different volumes. View lookups must include the volume as well.
internal data class NovelReadingLocation(val owner: NovelBookKey, val volumeId: String, val chapterId: String)
// Both legacy files already store a native volume ID. Use it when building the in-memory
// index without rewriting chapter locators, manifests, or immutable generation folders.
internal data class NovelChapterKey(val book: NovelBookKey, val volumeId: String, val chapterId: String)
internal val NovelDownload.downloadKey get() = NovelChapterKey(book.key, volumeId, chapter.id)
internal val NovelDownload.location get() = NovelReadingLocation(book.key, volumeId, chapter.id)
internal val NovelCheckpoint.location get() = NovelReadingLocation(book.key, volumeId, chapter.id)
internal val NovelBookmark.location get() = NovelReadingLocation(book.key, volumeId, chapter.id)

// Some older records predate the provider's UUID. Never merge two known,
// different editions just because the public book and chapter ids were reused.
internal fun NovelBook.sameDownloadEdition(other: NovelBook): Boolean =
    sourceId == other.sourceId && id == other.id &&
        (remoteUuid.isBlank() || other.remoteUuid.isBlank() || remoteUuid == other.remoteUuid)

internal fun NovelDownload.matches(point: NovelCheckpoint): Boolean =
    location == point.location && chapter.locator == point.chapter.locator && book.sameReadingEdition(point.book)

/** The source catalogue owns reading order. Retries and single chapter downloads can finish out of order. */
internal data class NovelOfflineOrder(val volume: Int, val chapter: Int, val volumeTitle: String) {
    fun encode(): JSONObject = JSONObject().put("volume", volume).put("chapter", chapter).put("title", volumeTitle)

    companion object {
        fun decode(value: JSONObject?): NovelOfflineOrder? {
            if (value == null) return null
            val volume = value.optInt("volume", -1)
            val chapter = value.optInt("chapter", -1)
            return if (volume >= 0 && chapter >= 0) NovelOfflineOrder(volume, chapter, value.optString("title")) else null
        }
    }
}

/** Older downloads have only a completion time. Keep them together before newly indexed entries. */
internal fun List<NovelDownload>.offlineVolumes(): List<NovelVolume> =
    groupBy { it.volumeId }.values.sortedWith(
        compareBy<List<NovelDownload>> { rows -> rows.firstNotNullOfOrNull { it.order?.volume } ?: -1 }
            .thenBy { rows -> rows.minOf(NovelDownload::savedAt) }
    ).map { entries ->
        val sorted = entries.sortedWith(compareBy<NovelDownload> { it.order?.chapter ?: -1 }
            .thenBy { it.savedAt })
        val title = sorted.firstNotNullOfOrNull { it.order?.volumeTitle?.takeIf(String::isNotBlank) }
        NovelVolume(sorted.first().volumeId, title ?: sorted.first().chapter.title, sorted.map { it.chapter })
    }

internal data class NovelBookmark(
    val book: NovelBook,
    val volumeId: String,
    val chapter: NovelChapter,
    val blockIndex: Int,
    val savedAt: Long,
)

internal class NovelShelfRemoval(
    val books: List<NovelBook>, val following: Set<NovelBookKey>, val epoch: Long,
)

internal data class NovelLibraryState(
    val saved: List<NovelBook> = emptyList(),
    val progress: List<NovelCheckpoint> = emptyList(),
    val downloads: List<NovelDownload> = emptyList(),
    val following: Set<NovelBookKey> = emptySet(),
    val readUnavailable: Boolean = false,
    val chapterProgress: List<NovelCheckpoint> = emptyList(),
    val bookmarks: List<NovelBookmark> = emptyList(),
    // Keep unreadable entries available for repair without advertising
    // them as readable in the shelf, history, catalogue or adjacent turns.
    val damaged: Set<NovelDownload> = emptySet(),
    // Process-local only. An old reader or confirmation must retire even when the
    // restored records happen to be identical, including an empty chapter cursor.
    val restoreEpoch: Long = 0L,
    val followHistory: Map<NovelBookKey, NovelFollowHistory> = emptyMap(),
    // Per-position acceptance is local to this process. Never part of the JSON or LAN journal.
    val positionRevisions: NovelPositionRevisions = NovelPositionRevisions.empty,
)

internal data class NovelLibraryBackupCounts(val saved: Int, val history: Int, val bookmarks: Int)

private fun NovelLibraryState.readingRecords() = copy(downloads = emptyList(), damaged = emptySet(), followHistory = emptyMap())

private fun NovelLibraryState.readingCounts(): NovelLibraryBackupCounts {
    // LAN can retain chapter history independently of the book's Continue position.
    val books = progress.mapTo(mutableSetOf()) { it.book.key }
    chapterProgress.mapTo(books) { it.book.key }
    return NovelLibraryBackupCounts(saved.size, books.size, bookmarks.size)
}

// A LAN merge can change a chapter without changing the separately chosen recent branch.
// A removal is scoped to both projections as they were shown to the reader.
internal class NovelHistorySelection(
    val recent: NovelCheckpoint, val chapters: List<NovelCheckpoint>, val restoreEpoch: Long,
    private val positions: NovelPositionRevisions,
) {
    val book get() = recent.book

    fun unchanged(current: NovelPositionRevisions): Boolean {
        if (current === positions) return true
        if (current.recent[book.key] != positions.recent[book.key]) return false
        return chapters.all { point ->
            val location = point.location
            current.chapters[location] == positions.chapters[location]
        }
    }
}

// A legacy recent entry can be read using the compatible edition lookup. It cannot
// authorize removing other, explicitly identified releases under a recycled public ID.
internal fun NovelBook.ownsHistoryRecord(other: NovelBook): Boolean =
    (remoteUuid.isNotBlank() || other.remoteUuid.isBlank()) && sameReadingEdition(other)

/** One process-owned library. An offline chapter becomes visible only after its entire generation is saved. */
internal class NovelLibraryStore private constructor(context: PlatformContext) {
    private val application = applicationContext(context)
    private val file = StorageAtomicFile(StorageFile(application.filesDir, "novel-library.json"))
    private val offlineRoot = StorageFile(application.filesDir, "novel-offline")
    private val ready = CompletableDeferred<Unit>()
    private val writer = Mutex()
    // A fast turn can enqueue several positions for one location before the writer runs.
    private val queuedPositions = MutableStateFlow<Map<NovelReadingLocation, Int>>(emptyMap())
    private val inspection = Mutex()
    private val mutableState = MutableStateFlow(NovelLibraryState())
    val state: StateFlow<NovelLibraryState> = mutableState.asStateFlow()
    val readingActivity by lazy {
        NovelReadingActivity(application, ApplicationOperations.get(application).scope, this)
    }
    private val mutableLanReadingRevision = MutableStateFlow(0L)
    val lanReadingRevision: StateFlow<Long> = mutableLanReadingRevision.asStateFlow()
    private var lanRevision = 0L
    private var lanLedger: String? = null

    private data class Archive(val entry: NovelDownload, val digest: String? = null) {
        val generation get() = entry.generation
        val key = entry.downloadKey
    }

    private var archives: Map<NovelChapterKey, Archive> = emptyMap()
    private var persistedDamage: Set<NovelDownload> = emptySet()
    private val activeInstalls = mutableMapOf<NovelChapterKey, String>()

    init {
        ApplicationOperations.get(application).scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val base = file.baseFile
                    val storageReady = novelResult { offlineRoot.novelDirectoryExists() }.getOrDefault(false)
                    if (base.exists() || StorageFile(base.path + ".bak").exists()) {
                        val document = file.openRead().use { JSONObject(it.bufferedReader().readText()) }
                        val loaded = decode(document)
                        archives = loaded.second
                        persistedDamage = loaded.first.damaged
                        val missing = archives.values.filterNot {
                            storageReady && novelResult { directory(it).novelDirectoryExists() &&
                                (archiveManifest(it).localFileSize() ?: 0L) in 1L..MAX_MANIFEST_BYTES }
                                .getOrDefault(false)
                        }.mapTo(loaded.first.damaged.toMutableSet()) { it.entry }
                        lanLedger = document.optString("lanReading", null)
                        mutableState.value = loaded.first.copy(downloads = downloadEntries(archives, missing), damaged = missing)
                    }
                    // A process can stop after staging the body or before retiring a replaced generation.
                    val committed = archives.values.mapTo(mutableSetOf()) { it.generation }
                    val orphans = if (storageReady) offlineRoot.listFiles().orEmpty().filter {
                        GENERATION.matches(it.name) && it.name !in committed
                    } else emptyList()
                    // Capture old generations before the queue may publish a new one.
                    // A large cleanup must not block the first offline read.
                    ready.complete(Unit)
                    for (folder in orphans) {
                        currentCoroutineContext().ensureActive()
                        folder.retireNovelGeneration()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Preserve the unreadable file so a failed read cannot replace the user's library.
                mutableState.value = NovelLibraryState(readUnavailable = true)
            } finally {
                if (!ready.isCompleted) ready.complete(Unit)
            }
        }
    }

    val isLoaded: Boolean get() = ready.isCompleted
    suspend fun awaitLoaded() = ready.await()

    suspend fun exportBackup(): JSONObject = withContext(Dispatchers.IO) {
        awaitLoaded()
        val snapshot = withTimeoutOrNull(5_000L) { exportSnapshot() }
            ?: throw ReadingBackupFailure("轻小说记录仍在保存，请稍后重新导出。")
        encodeReading(snapshot, portable = true)
    }

    private suspend fun exportSnapshot(): NovelLibraryState {
        // Exit checkpoints need the writer themselves. Wait outside it, then recheck
        // under the lock in case another position was queued while we waited.
        while (true) {
            queuedPositions.first { it.isEmpty() }
            writer.withLock {
                requireReadable()
                if (queuedPositions.value.isEmpty()) return mutableState.value.readingRecords()
            }
        }
    }

    fun validateBackup(document: JSONObject): NovelLibraryBackupCounts =
        decodeReading(document, portable = true).readingCounts()

    suspend fun awaitRestoreReady() {
        awaitLoaded()
        // The same on-device file indexes offline generations. Keep it intact if it cannot be read.
        requireReadable()
    }

    // The displayed exit position can be queued before it reaches the writer.
    // A review must not authorize replacing it just because disk still looks unchanged.
    internal fun reservePositionWrite(location: NovelReadingLocation): () -> Unit {
        val released = atomic(false)
        queuedPositions.update { counts -> counts + (location to ((counts[location] ?: 0) + 1)) }
        return {
            if (released.compareAndSet(false, true)) queuedPositions.update { counts ->
                val remaining = counts.getValue(location) - 1
                if (remaining == 0) counts - location else counts + (location to remaining)
            }
        }
    }

    internal suspend fun reviewRestore(): ReadingBackupGuard = withContext(Dispatchers.IO) {
        awaitLoaded()
        val reviewed = writer.withLock {
            if (mutableState.value.readUnavailable)
                throw ReadingBackupFailure("无法读取本机轻小说记录，已保留书架和离线索引。")
            mutableState.value.readingRecords()
        }
        val counts = reviewed.readingCounts()
        ReadingBackupGuard(ReadingBackupPart.NOVEL,
            "书架 ${counts.saved} · 历史 ${counts.history} · 书签 ${counts.bookmarks}") {
            // Download completion, verification and removal change a separate projection.
            queuedPositions.value.isEmpty() && mutableState.value.readingRecords() == reviewed
        }
    }

    internal suspend fun restoreBackup(document: JSONObject, guard: ReadingBackupGuard): Unit = withContext(Dispatchers.IO) {
        val restored = decodeReading(document, portable = true)
        awaitRestoreReady()
        writer.withLock {
            requireReadable()
            guard.verify(ReadingBackupPart.NOVEL)
            // Preserve the live offline index, damaged generations and device LAN journal.
            // Publish the new epoch together with the library only after the atomic write.
            val current = mutableState.value
            val retained = restored.saved.filter { it.key in restored.following }.associate { it.key to it.remoteUuid }
            val unchanged = current.saved.mapNotNullTo(mutableSetOf()) { book ->
                book.key.takeIf { retained[it] == book.remoteUuid }
            }
            persist(restored.copy(restoreEpoch = current.restoreEpoch + 1L,
                followHistory = current.followHistory.filterKeys { it in unchanged }),
                archives, discardMissingDays = true)
        }
    }

    // The review panel needs only the journal, never a full export of every chapter.
    internal suspend fun lanReadingJournal(): String? = writer.withLock { lanLedger }

    internal suspend fun captureLanReading(sources: Set<String>): LanLibrarySnapshot = withContext(Dispatchers.IO) {
        awaitRestoreReady()
        writer.withLock { captureNovelReading(mutableState.value, lanRevision, lanLedger, sources) }
    }

    internal suspend fun applyLanReading(
        expected: LanLibrarySnapshot,
        books: Map<String, LanReadingBook>,
        next: Map<String, LanReadingItem>,
        ledger: String,
        sources: Set<String>,
        scopeIsCurrent: () -> Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        awaitRestoreReady()
        writer.withLock {
            if (lanRevision != expected.revision || !scopeIsCurrent()) return@withLock false
            val before = mutableState.value
            val after = projectNovelReading(before, expected, books, next, sources).acceptedPositions(before)
            // A reviewed choice must see a local exit checkpoint already in flight. Return
            // the lock to the progress writer and let the controller recapture the candidates.
            // An unrelated chapter, hidden source or shelf-only change must not block a merge.
            val prior = before.positionRevisions
            val accepted = after.positionRevisions
            if (prior !== accepted && queuedPositions.value.keys.any { location ->
                    prior.recent[location.owner] != accepted.recent[location.owner] ||
                        prior.chapters[location] != accepted.chapters[location]
                }) return@withLock false
            if (!scopeIsCurrent()) return@withLock false
            if (before != after || lanLedger != ledger)
                persist(after, archives, ledger, notifyLan = false, discardMissingDays = true)
            true
        }
    }

    // Called under writer only for a LAN projection or explicit history removal. Ordinary
    // progress writes must retain their markers so a rapid chapter turn can follow its own queue.
    private fun NovelLibraryState.acceptedPositions(before: NovelLibraryState): NovelLibraryState {
        val accepted = before.positionRevisions.accepted(before, this, lanRevision + 1L)
        return if (accepted === positionRevisions) this else copy(positionRevisions = accepted)
    }

    // A catalogue card is less complete than an opened edition. Check under
    // the writer lock so a concurrent save or follow keeps the richer entry.
    suspend fun addFromCatalogue(book: NovelBook, restoreEpoch: Long) = change(restoreEpoch) { before ->
        if (before.saved.any { it.key == book.key }) before
        else before.copy(saved = listOf(book) + before.saved)
    }

    suspend fun setSaved(book: NovelBook, saved: Boolean, restoreEpoch: Long) = change(restoreEpoch) { before ->
        before.requireShelfEdition(book)
        if (saved) {
            val entries = before.saved
            val index = entries.indexOfFirst { it.key == book.key }
            before.copy(saved = if (index < 0) listOf(book) + entries
                else entries.mapIndexed { i, item -> if (i == index) book else item })
        } else {
            before.copy(saved = before.saved.filterNot { it.key == book.key },
                following = before.following - book.key)
        }
    }

    // A bulk edit belongs to the exact shelf snapshot the user reviewed. Do
    // not partially remove a set if a sync, repair or follow changed a target.
    suspend fun removeFromShelf(removal: NovelShelfRemoval) = change(removal.epoch) { before ->
        val targets = removal.books.associateBy(NovelBook::key)
        check(targets.isNotEmpty() && targets.size == removal.books.size)
        val stale = "所选版本或追更状态已变化，本次没有移出作品。请重新选择。"
        val retained = before.saved.filterNot { actual ->
            val key = actual.key
            val expected = targets[key] ?: return@filterNot false
            check(actual === expected && (key in before.following) == (key in removal.following)) { stale }
            true
        }
        check(before.saved.size - retained.size == targets.size) { stale }
        before.copy(saved = retained, following = before.following - targets.keys)
    }

    // Publish a group of successful local copies in one index write. A
    // repair may refresh metadata, but must not re-add an off-shelf book.
    suspend fun recordLocalImports(
        books: List<NovelBook>, addToShelf: Boolean, initiallySaved: Set<NovelBookKey>, restoreEpoch: Long,
        checkOwnership: () -> Unit = {},
    ) = change(restoreEpoch) { before ->
        checkOwnership()
        require(books.all { it.sourceId == "local_novel" })
        val replacements = books.associateBy(NovelBook::key)
        val existing = before.saved.mapTo(mutableSetOf(), NovelBook::key)
        val additions = if (!addToShelf) emptyList() else books.filter {
            it.key !in existing && it.key !in initiallySaved
        }
        fun update(point: NovelCheckpoint) = replacements[point.book.key]?.let { point.copy(book = it) } ?: point
        before.copy(
            saved = additions + before.saved.map { replacements[it.key] ?: it },
            progress = before.progress.map(::update),
            chapterProgress = before.chapterProgress.map(::update),
            bookmarks = before.bookmarks.map { mark ->
                replacements[mark.book.key]?.let { mark.copy(book = it) } ?: mark
            },
        )
    }

    suspend fun setFollowing(
        book: NovelBook, following: Boolean, restoreEpoch: Long, baseline: NovelFollowHistory? = null,
    ) = change(restoreEpoch) { before ->
        before.requireShelfEdition(book)
        if (following) {
            require(book.sourceId != "local_novel") { "本地小说无需追更。" }
            before.copy(
                saved = if (before.saved.any { it.key == book.key }) before.saved else listOf(book) + before.saved,
                following = before.following + book.key,
                followHistory = if (baseline != null && book.key !in before.following)
                    before.followHistory + (book.key to baseline) else before.followHistory,
            )
        } else before.copy(following = before.following - book.key)
    }

    private fun NovelLibraryState.requireShelfEdition(book: NovelBook) {
        val held = saved.firstOrNull { it.key == book.key } ?: return
        require(held.sameReadingEdition(book)) { "书架已有同号的其他版本，请先核对原书。已保留原记录。" }
    }

    suspend fun refreshSavedBook(
        expected: NovelBook, fresh: NovelBook, history: NovelFollowHistory, authorized: () -> Boolean,
    ): Boolean {
        var accepted = false
        change { before ->
            // The network check may have waited for the writer behind an unfollow, restore
            // or a newer save. Only the exact shelf entry that launched it can be replaced.
            if (!expected.sameReadingEdition(fresh) || expected.key !in before.following ||
                before.saved.none { it === expected } || !authorized()) return@change before
            accepted = true
            // An acknowledgement can arrive while the same latest chapter is being checked.
            val prior = before.followHistory[expected.key]
            val next = if (prior != null && !prior.pending && prior.latest.sameChapter(history.latest))
                history.copy(pending = false) else history
            before.copy(saved = if (fresh == expected) before.saved else before.saved.map { if (it === expected) fresh else it },
                followHistory = before.followHistory + (expected.key to next))
        }
        return accepted
    }

    suspend fun acknowledgeFollow(book: NovelBook, history: NovelFollowHistory) = change { before ->
        if (before.followHistory[book.key] !== history || before.saved.none { it === book } ||
            book.key !in before.following || !history.pending) before
        else before.copy(followHistory = before.followHistory + (book.key to history.copy(pending = false)))
    }

    // A portable restore can complete while a reader still holds the prior
    // layout. Guard the persisted cursor under the same lock as the restore.
    private fun NovelLibraryState.checkLocalWrite(book: NovelBook, chapter: NovelChapter) {
        if (book.sourceId != "local_novel") return
        requireLocalPositions(book.key) { _, stored, _ ->
            (stored.locator == stored.id) == (chapter.locator == chapter.id) &&
                (stored.id != chapter.id || stored == chapter)
        }
    }

    suspend fun saveProgress(point: NovelCheckpoint, expected: NovelReadingBaseline) = change { before ->
        require(point.blockIndex >= 0)
        // LAN projection, restore and deletion all take this lock. A delayed reading
        // event must not overwrite a newly chosen branch, or resurrect a deletion.
        val current = before.baseline(point.location)
        if (!current.unchanged(expected) || current.refusal(point.book, point.location, point.chapter) != null)
            throw NovelPositionChanged(current)
        before.checkLocalWrite(point.book, point.chapter)
        val chapters = listOf(point) + before.chapterProgress.filterNot {
            it.book.key == point.book.key && it.volumeId == point.volumeId && it.chapter.id == point.chapter.id
        }
        before.copy(progress = listOf(point) + before.progress.filterNot { it.book.key == point.book.key },
            chapterProgress = chapters)
    }

    suspend fun removeProgress(expected: NovelHistorySelection) = change(expected.restoreEpoch, discardMissingDays = true) { before ->
        val key = expected.book.key
        check(expected.unchanged(before.positionRevisions) &&
            before.progress.firstOrNull { it.book.key == key } == expected.recent &&
            before.chapterProgress.filter { expected.book.ownsHistoryRecord(it.book) } == expected.chapters) {
            "本书的阅读记录已变化，请重新选择。"
        }
        before.copy(progress = before.progress.filterNot { it.book.key == key },
            chapterProgress = before.chapterProgress.filterNot { expected.book.ownsHistoryRecord(it.book) })
            .acceptedPositions(before)
    }

    suspend fun removeBookmark(expected: NovelBookmark, restoreEpoch: Long) = change(restoreEpoch) { before ->
        // A bookmark re-created at the same block has a different savedAt.
        check(expected in before.bookmarks) { "书签已变化，请重新选择。" }
        before.copy(bookmarks = before.bookmarks - expected)
    }

    suspend fun setBookmark(
        book: NovelBook, volumeId: String, chapter: NovelChapter, blockIndex: Int, saved: Boolean, restoreEpoch: Long,
    ) = change(restoreEpoch) { before ->
        require(blockIndex >= 0)
        before.checkLocalWrite(book, chapter)
        val mark = before.bookmarks.firstOrNull {
            it.book.key == book.key && it.volumeId == volumeId && it.chapter.id == chapter.id && it.blockIndex == blockIndex
        }
        check(mark == null || mark.chapter.locator == chapter.locator && mark.book.sameReadingEdition(book)) {
            "同号章节的原地址已有这段书签，请先在书签页核对。"
        }
        if (saved == (mark != null)) before
        else if (saved) before.copy(bookmarks =
            listOf(NovelBookmark(book, volumeId, chapter, blockIndex, wallTimeMillis())) + before.bookmarks)
        else before.copy(bookmarks = before.bookmarks - checkNotNull(mark))
    }

    // A process can stop between the archive commit and removing the job. Check
    // that exact copy, including image hashes, without holding up reading saves.
    internal suspend fun alreadyDownloaded(book: NovelBook, volumeId: String, chapter: NovelChapter): Boolean {
        val key = NovelChapterKey(book.key, volumeId, chapter.id)
        val archive = writer.withLock {
            requireReadable()
            val current = archives[key] ?: return false
            if (!book.sameReadingEdition(current.entry.book) || current.entry.chapter.locator != chapter.locator)
                throw NovelDownloadConflict()
            if (current.entry in mutableState.value.damaged) return false
            current
        }
        val valid = novelResult { readArchive(archive, null, verifyImages = true) }.isSuccess
        return writer.withLock {
            currentCoroutineContext().ensureActive()
            if (archives[key] !== archive || archive.entry in mutableState.value.damaged) return@withLock false
            if (!valid) updateDamaged(mutableState.value.damaged + archive.entry)
            valid
        }
    }

    suspend fun installDownload(
        book: NovelBook, volumeId: String, chapter: NovelChapter, document: NovelDocument,
        order: NovelOfflineOrder?, imageBytes: suspend (NovelBlock.Image) -> ByteArray, checkVersion: () -> Unit,
        publish: suspend (commit: suspend () -> Unit) -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        require(!chapter.locked && !chapter.ambiguous && document.blocks.isNotEmpty()) { "章节尚未取得可保存的正文。" }
        awaitLoaded()
        val key = NovelChapterKey(book.key, volumeId, chapter.id)
        val generation = randomUuid()
        val reserved = writer.withLock {
            requireReadable()
            val previous = archives[key]
            if (previous != null && (!book.sameReadingEdition(previous.entry.book) ||
                previous.entry.chapter.locator != chapter.locator)) throw NovelDownloadConflict()
            if (previous != null && previous.entry !in mutableState.value.damaged) false
            else {
                check(key !in activeInstalls) { "这一章正在下载。" }
                activeInstalls[key] = generation
                true
            }
        }
        if (!reserved) return@withContext
        val archive = Archive(NovelDownload(book, volumeId, chapter, wallTimeMillis(), generation, order))
        val folder = directory(archive)
        var created = false
        var published = false
        try {
            check(offlineRoot.novelDirectoryExists() ||
                offlineRoot.mkdirs() && offlineRoot.novelDirectoryExists()) { "无法创建小说下载目录。" }
            check(folder.mkdir()) { "无法建立章节下载文件。" }
            created = true
            val blocks = JSONArray()
            document.blocks.forEachIndexed { index, block ->
                currentCoroutineContext().ensureActive()
                when (block) {
                    is NovelBlock.Text -> blocks.put(JSONObject().put("text", block.text))
                    is NovelBlock.Image -> {
                        val bytes = imageBytes(block)
                        currentCoroutineContext().ensureActive()
                        require(bytes.isNotEmpty()) { "有插图未能下载，章节尚未保存。" }
                        val filename = "image-$index.data"
                        val image = StorageFile(folder, filename)
                        image.writeBytes(bytes)
                        syncStorageFile(image)
                        blocks.put(JSONObject().put("image", filename).put("bytes", bytes.size)
                            .put("sha256", sha256(bytes).toByteString().hex()))
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            val manifest = writeAtomic(StorageAtomicFile(archiveManifest(archive)),
                JSONObject().put("format", FORMAT).put("blocks", blocks), maxBytes = MAX_MANIFEST_BYTES)
            val complete = archive.copy(digest = sha256(manifest).toByteString().hex())
            var retired: Archive? = null
            // Always acquire the queue writer before the library writer, as for
            // deletion. A committed pause cannot race a later index replacement.
            publish {
                writer.withLock {
                    currentCoroutineContext().ensureActive()
                    if (activeInstalls[key] != generation) throw CancellationException("章节下载已移除。")
                    checkVersion()
                    retired = archives[key]
                    persist(mutableState.value, archives + (key to complete))
                    published = true
                }
            }
            retired?.let { directory(it).retireNovelGeneration() }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                writer.withLock {
                    if (activeInstalls[key] == generation) activeInstalls.remove(key)
                }
                if (created && !published) folder.retireNovelGeneration()
            }
        }
    }

    suspend fun downloaded(
        key: NovelChapterKey, expected: NovelDownload? = null, readingLocator: String? = null,
        readingBook: NovelBook? = null,
    ): NovelDocument? = withContext(Dispatchers.IO) {
        awaitLoaded()
        writer.withLock {
            val archive = archives[key]
            check(expected == null || archive?.entry === expected) { "离线版本已变化，请返回下载页重新选择。" }
            if (archive == null) return@withLock null
            // A listing can reuse the same native id at a new address. The saved body still
            // belongs to its own offline entry and must not be attributed to the new listing.
            if (readingLocator != null && archive.entry.chapter.locator != readingLocator) return@withLock null
            if (readingBook != null && !readingBook.sameReadingEdition(archive.entry.book)) return@withLock null
            val before = mutableState.value.damaged
            // A quick open validates sizes only for images. It must not clear
            // a digest mismatch found by the user's full check.
            if (archive.entry in before) return@withLock null
            val result = novelResult {
                val blocks = mutableListOf<NovelBlock>()
                readArchive(archive, blocks)
                NovelDocument(blocks)
            }
            if (result.isFailure) updateDamaged(before + archive.entry)
            result.getOrNull()
        }
    }

    private fun updateDamaged(damaged: Set<NovelDownload>) {
        val before = mutableState.value
        if (before.damaged != damaged) {
            mutableState.value = before.copy(downloads = downloadEntries(archives, damaged), damaged = damaged)
        }
    }

    /** Explicit verification only. Never retain documents or hold the writer during the scan. */
    suspend fun inspectDownloads(targets: List<NovelDownload>, progress: (Int) -> Unit): NovelArchiveCheck = inspection.withLock {
        withContext(Dispatchers.IO) { checkCopies(targets, progress) }
    }

    private suspend fun checkCopies(targets: List<NovelDownload>, progress: (Int) -> Unit): NovelArchiveCheck {
        awaitRestoreReady()
        val (candidates, observedDamage) = writer.withLock {
            targets.mapNotNull { entry ->
                archives[entry.downloadKey]?.takeIf {
                    it.entry === entry && it.key !in activeInstalls
                }
            } to mutableState.value.damaged
        }
        val unreadable = mutableSetOf<NovelDownload>()
        val partial = mutableSetOf<NovelDownload>()
        for ((index, archive) in candidates.withIndex()) {
            currentCoroutineContext().ensureActive()
            val result = novelResult { readArchive(archive, null, verifyImages = true) }
            if (result.isFailure) unreadable.add(archive.entry)
            else if (!result.getOrThrow()) partial.add(archive.entry)
            progress(index + 1)
        }
        return writer.withLock {
            currentCoroutineContext().ensureActive()
            val damaged = mutableState.value.damaged.toMutableSet()
            var checked = 0
            var broken = 0
            var limited = 0
            for (archive in candidates) {
                if (archives[archive.key] !== archive || archive.key in activeInstalls) continue
                if ((archive.entry in observedDamage) != (archive.entry in damaged)) continue
                if (archive.entry in unreadable) {
                    damaged.add(archive.entry)
                    broken++
                } else {
                    damaged.remove(archive.entry)
                    if (archive.entry in partial) limited++
                }
                checked++
            }
            // A queued repair must survive restart even when the damaged
            // image has the right byte count. Persist once per explicit check.
            if (damaged != mutableState.value.damaged || damaged != persistedDamage) {
                currentCoroutineContext().ensureActive()
                persist(mutableState.value, archives, knownDamaged = damaged)
            }
            NovelArchiveCheck(checked, broken, limited, targets.size - checked)
        }
    }

    /** Called under the transfer writer. One atomic index write precedes all file removal. */
    internal suspend fun detachDownloads(removal: NovelOfflineRemoval): List<StorageFile> = writer.withLock {
        requireReadable()
        offlineRoot.novelDirectoryExists()
        val entries = removal.entries
        val damaged = mutableState.value.damaged
        val selected = entries.map { entry ->
            val chapter = entry.downloadKey
            val archive = checkNotNull(archives[chapter]) { "离线章节已移除，请重新选择。" }
            check(archive.entry === entry && chapter !in activeInstalls &&
                entry.book.key == removal.first.book.key && entry.volumeId == removal.first.volumeId &&
                entry.book.sourceId != "local_novel" && (entry in damaged) == (entry in removal.damagedEntries)) {
                "离线章节已更新，请重新选择。"
            }
            directory(archive).novelDirectoryExists()
            archive
        }
        val keys = selected.mapTo(mutableSetOf()) { it.key }
        check(keys.isNotEmpty() && keys.size == entries.size) { "离线章节已变化，请重新选择。" }
        persist(mutableState.value, archives - keys)
        selected.map(::directory)
    }

    private suspend fun change(
        restoreEpoch: Long? = null, discardMissingDays: Boolean = false, transform: (NovelLibraryState) -> NovelLibraryState,
    ): Unit =
        withContext(Dispatchers.IO) {
            awaitLoaded()
            writer.withLock {
                requireReadable()
                val before = mutableState.value
                check(restoreEpoch == null || before.restoreEpoch == restoreEpoch) { "轻小说记录已恢复，请重新选择。" }
                val after = transform(before)
                if (after != before) persist(after, archives, discardMissingDays = discardMissingDays)
            }
        }

    private fun requireReadable() {
        check(!mutableState.value.readUnavailable) { "小说记录读取失败，原文件已保留。" }
    }

    private fun persist(
        next: NovelLibraryState, nextArchives: Map<NovelChapterKey, Archive>,
        nextLanLedger: String? = lanLedger, notifyLan: Boolean = true,
        knownDamaged: Set<NovelDownload> = mutableState.value.damaged,
        discardMissingDays: Boolean = false,
    ) {
        val before = mutableState.value
        val damaged = if (archives === nextArchives) knownDamaged else knownDamaged.filterTo(mutableSetOf()) {
            nextArchives[it.downloadKey]?.entry === it
        }
        val history = if (next.following === before.following) next.followHistory else
            next.followHistory.filterKeys { it in next.following }
        val document = encodeReading(next).put("downloads", JSONArray(nextArchives.values.map { archive ->
            val item = archive.entry
            chapterRow(item.book, item.volumeId, item.chapter).put("at", item.savedAt)
                .put("generation", archive.generation).put("order", item.order?.encode())
                .apply {
                    if (archive.digest != null) put("sha256", archive.digest)
                    if (item in damaged) put("damaged", true)
                }
        })).put("lanReading", nextLanLedger)
        if (history.isNotEmpty()) document.put("localFollow", JSONArray(history.map { (key, item) ->
            JSONObject().put("source", key.sourceId).put("id", key.id).put("record", item.encoded)
        }))
        writeAtomic(file, document)
        val downloads = if (archives === nextArchives && damaged == before.damaged) before.downloads
            else downloadEntries(nextArchives, damaged)
        archives = nextArchives
        persistedDamage = damaged
        lanLedger = nextLanLedger
        mutableState.value = next.copy(downloads = downloads, damaged = damaged, followHistory = history)
        if (discardMissingDays && before.progress.isNotEmpty()) {
            // Local statistics follow local history removals, never a failed
            // write or an imported date. They stay out of portable and LAN data.
            val retained = next.progress.mapTo(mutableSetOf()) { it.book.key }
            val removed = before.progress.mapNotNullTo(mutableSetOf()) { it.book.key.takeUnless(retained::contains) }
            if (removed.isNotEmpty()) readingActivity.forget(removed)
        }
        if (before.readingRecords() != next.readingRecords()) {
            lanRevision++
            if (notifyLan) mutableLanReadingRevision.value = lanRevision
        }
    }

    private fun checkpointRow(point: NovelCheckpoint, portable: Boolean): JSONObject =
        chapterRow(point.book, point.volumeId, point.chapter, portable)
            .put("block", point.blockIndex).put("at", point.updatedAt).apply {
                if (!portable && point.anchor != null) put("textAnchor", point.anchor.encode())
            }

    private fun encodeReading(next: NovelLibraryState, portable: Boolean = false): JSONObject =
        JSONObject().put("format", FORMAT)
            .put("saved", JSONArray(next.saved.map { encodeBook(it, portable) }))
            .put("following", JSONArray(next.following.map {
                JSONObject().put("source", it.sourceId).put("id", it.id)
            }))
            .put("progress", JSONArray(next.chapterProgress.map { checkpointRow(it, portable) }))
            .put("recent", JSONArray(next.progress.map { checkpointRow(it, portable) }))
            .put("bookmarks", JSONArray(next.bookmarks.map {
                chapterRow(it.book, it.volumeId, it.chapter, portable).put("block", it.blockIndex).put("at", it.savedAt)
            }))

    // The general JSON adapter accepts objects as strings, numeric strings and
    // fractional/out-of-range numbers. Do not let those become valid restore keys.
    private fun JSONObject.readingText(name: String, portable: Boolean): String {
        if (!portable) return getString(name)
        val text = get(name)
        require(text is String && text.isNotBlank() && '\u0000' !in text) { "轻小说记录缺少有效标识。" }
        return text
    }

    // A LAN peer may provide an empty display title. Preserve it as metadata,
    // without relaxing the requirements for identifiers and locators.
    private fun JSONObject.readingTitle(portable: Boolean): String {
        if (portable) require(opt("title") is String) { "轻小说标题格式无效。" }
        return getString("title")
    }

    private fun JSONObject.readingNumber(name: String, maximum: Long): Long {
        val number = when (val raw = get(name)) {
            is Int -> raw.toLong()
            is Long -> raw
            else -> error("轻小说记录的数字格式无效。")
        }
        require(number in 0L..maximum) { "轻小说记录的数字超出范围。" }
        return number
    }

    private inline fun <T, K> List<T>.uniqueRows(portable: Boolean, key: (T) -> K): List<T> {
        val rows = distinctBy(key)
        require(!portable || size == rows.size) { "轻小说备份中存在重复记录。" }
        return rows
    }

    private fun decodeReading(document: JSONObject, portable: Boolean = false): NovelLibraryState {
        val format = if (portable) document.readingNumber("format", Int.MAX_VALUE.toLong()).toInt()
            else document.getInt("format")
        check(format == FORMAT) { "小说书架版本不支持。" }
        val saved = rows(document, "saved").map { decodeBook(it, portable) }.uniqueRows(portable, NovelBook::key)
        val savedKeys = saved.mapTo(mutableSetOf(), NovelBook::key)
        val following = mutableSetOf<NovelBookKey>()
        for (row in rows(document, "following")) {
            val owner = NovelBookKey(row.readingText("source", portable), row.readingText("id", portable))
            // Older clients allowed following local books. Keep that flag so the
            // user can still turn it off, while refreshFollowing skips local files.
            if (portable) require(owner in savedKeys && owner !in following) {
                "轻小说追更记录与书架不一致。"
            }
            if (owner in savedKeys) following += owner
        }
        val layouts = mutableMapOf<NovelBookKey, Int>()
        fun checkpoint(row: JSONObject): NovelCheckpoint {
            val book = decodeBook(row.getJSONObject("book"), portable)
            val volume = row.readingText("volume", portable)
            val chapterRow = row.getJSONObject("chapter")
            val chapter = decodeChapter(chapterRow, portable)
            if (portable && book.sourceId == "local_novel") {
                // URL sanitization may fall back to the chapter id for a website.
                // That fallback is not proof of a legacy local file layout.
                require(chapterRow.opt("locator") == chapter.locator) { "本地小说章节标识无效。" }
                val layout = localNovelBackupLayout(volume, chapter)
                require(layouts.getOrPut(book.key) { layout } == layout) { "本地小说章节排版版本不一致。" }
            }
            val block = if (portable) row.readingNumber("block", Int.MAX_VALUE.toLong()).toInt()
                else row.getInt("block").coerceAtLeast(0)
            // Zero denotes an unknown legacy date. Keep timestamps representable in calendar views.
            val time = if (portable) row.readingNumber("at", 253_402_300_799_999L) else row.getLong("at")
            return NovelCheckpoint(book, volume, chapter, block, time,
                if (portable) null else NovelTextAnchor.decode(row.optJSONObject("textAnchor")))
        }
        val progress = rows(document, "progress").map(::checkpoint)
            .sortedByDescending(NovelCheckpoint::updatedAt).uniqueRows(portable) { it.location }
        // The v1 document derived the recent chapter from each chapter's history. A selected
        // cross-device recent branch can differ, so retain that separate projection once recorded.
        val recent = if (document.has("recent")) rows(document, "recent").map(::checkpoint)
            .sortedByDescending(NovelCheckpoint::updatedAt).uniqueRows(portable) { it.book.key }
        else progress.distinctBy { it.book.key }
        val bookmarks = rows(document, "bookmarks").map {
            val point = checkpoint(it)
            NovelBookmark(point.book, point.volumeId, point.chapter, point.blockIndex, point.updatedAt)
        }.sortedByDescending(NovelBookmark::savedAt).uniqueRows(portable) { it.location to it.blockIndex }
        return NovelLibraryState(saved = saved, progress = recent, following = following,
            chapterProgress = progress, bookmarks = bookmarks)
    }

    private fun decode(document: JSONObject): Pair<NovelLibraryState, Map<NovelChapterKey, Archive>> {
        val reading = decodeReading(document)
        val damaged = mutableSetOf<NovelDownload>()
        val listed = rows(document, "downloads").map {
            val generation = it.getString("generation")
            check(GENERATION.matches(generation)) { "离线章节归档编号异常。" }
            val entry = NovelDownload(decodeBook(it.getJSONObject("book")), it.getString("volume"),
                decodeChapter(it.getJSONObject("chapter")), it.getLong("at"),
                generation, NovelOfflineOrder.decode(it.optJSONObject("order")))
            if (it.optBoolean("damaged")) damaged.add(entry)
            Archive(entry, it.optString("sha256", null))
        }
        val stored = listed.associateBy(Archive::key)
        check(listed.size == stored.size && listed.map(Archive::generation).distinct().size == stored.size) {
            "离线章节归档重复。"
        }
        return reading.copy(damaged = damaged, followHistory = reading.readFollowHistory(document.optJSONArray("localFollow"))) to stored
    }

    private fun directory(archive: Archive) = StorageFile(offlineRoot, archive.generation)
    private fun archiveManifest(archive: Archive) = StorageFile(directory(archive), "chapter.json")

    // Legacy manifests and images may lack receipts. They remain readable,
    // but an explicit check must distinguish structural checks from full hashes.
    private suspend fun readArchive(
        archive: Archive, output: MutableList<NovelBlock>?, verifyImages: Boolean = false,
    ): Boolean {
        val folder = directory(archive)
        check(offlineRoot.novelDirectoryExists() && folder.novelDirectoryExists()) { "离线章节已缺失。" }
        val manifest = archiveManifest(archive)
        val size = manifest.localFileSize() ?: 0L
        check(size in 1L..MAX_MANIFEST_BYTES) { "离线正文大小异常。" }
        val bytes = FileSystem.SYSTEM.read(manifest.nativePath) {
            val content = readByteArray(size)
            check(exhausted()) { "离线正文已变化。" }
            content
        }
        var verified = verifyImages && archive.digest != null
        if (archive.digest != null) check(sha256(bytes).toByteString().hex() == archive.digest) { "离线正文已损坏。" }
        val document = JSONObject(bytes.decodeToString())
        check(document.getInt("format") == FORMAT) { "离线章节版本不支持。" }
        val blocks = document.getJSONArray("blocks")
        check(blocks.length() > 0) { "离线章节没有正文。" }
        for (index in 0 until blocks.length()) {
            if (index % 128 == 0) currentCoroutineContext().ensureActive()
            val block = blocks.getJSONObject(index)
            if (block.has("text")) {
                val text = block.getString("text")
                output?.add(NovelBlock.Text(text))
            } else {
                currentCoroutineContext().ensureActive()
                val filename = block.getString("image")
                check(IMAGE_FILENAME.matches(filename)) { "离线插图文件名异常。" }
                val image = StorageFile(folder, filename)
                val expected = block.getLong("bytes")
                check(expected > 0L && image.localFileSize() == expected) {
                    "离线插图文件不完整。"
                }
                if (verifyImages && block.has("sha256")) {
                    check(sha256File(image.path) == block.getString("sha256")) { "离线插图已损坏。" }
                } else verified = false
                output?.add(NovelBlock.Image(image.toURI()))
            }
        }
        return verified
    }

    private fun downloadEntries(stored: Map<NovelChapterKey, Archive>, damaged: Set<NovelDownload>): List<NovelDownload> =
        stored.values.asSequence().map(Archive::entry).filterNot { it in damaged }
            .sortedByDescending(NovelDownload::savedAt).toList()

    private fun rows(document: JSONObject, name: String): List<JSONObject> {
        val array = document.getJSONArray(name)
        return List(array.length()) { array.getJSONObject(it) }
    }

    private fun chapterRow(book: NovelBook, volume: String, chapter: NovelChapter, portable: Boolean = false) =
        JSONObject().put("book", encodeBook(book, portable)).put("volume", volume)
            .put("chapter", JSONObject().put("id", chapter.id).put("title", chapter.title)
                .put("locator", chapterLocator(chapter.id, chapter.locator, portable)).put("locked", chapter.locked))

    private fun decodeChapter(row: JSONObject, portable: Boolean = false): NovelChapter {
        val id = row.readingText("id", portable)
        val locator = row.readingText("locator", portable)
        if (portable && row.has("locked")) require(row.opt("locked") is Boolean) { "轻小说章节权限标记无效。" }
        return NovelChapter(id, row.readingTitle(portable), chapterLocator(id, locator, portable), row.optBoolean("locked"))
    }

    private fun encodeBook(book: NovelBook, portable: Boolean = false) = JSONObject().put("source", book.sourceId)
        .put("id", book.id).put("title", book.title).put("author", book.author)
        .put("cover", backupUrl(book.cover, portable)).put("summary", book.summary).put("url", backupUrl(book.url, portable))
        .put("latest", book.latest).put("updated", book.updated).put("remoteUuid", book.remoteUuid)
        .apply { if (!portable && book.topics.isNotEmpty()) put("topics", JSONArray(book.topics)) }
        .apply { if (!portable && book.aliases.isNotEmpty()) put("aliases", JSONArray(book.aliases)) }

    private fun decodeBook(row: JSONObject, portable: Boolean = false): NovelBook {
        val source = row.readingText("source", portable)
        val id = row.readingText("id", portable)
        if (portable && source == "local_novel") requireLocalNovelBookId(id)
        fun metadata(name: String): String {
            if (portable && !row.isNull(name)) require(row.opt(name) is String) { "轻小说书目信息无效。" }
            return row.optString(name)
        }
        val title = row.readingTitle(portable)
        return NovelBook(source, id, title, metadata("author"),
            backupUrl(metadata("cover"), portable), metadata("summary"), backupUrl(metadata("url"), portable),
            metadata("latest"), metadata("updated"), metadata("remoteUuid"),
            if (portable || source == "local_novel") emptyList() else row.novelTopics("topics"),
            if (portable || source == "local_novel") emptyList() else row.novelAliases(title, "aliases"))
    }

    private fun backupUrl(value: String, portable: Boolean): String {
        if (!portable) return value
        val url = value.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() } ?: return ""
        // A catalogue URL is informative in a backup. Search state, signed tokens and local files are not.
        return url.toString().substringBefore('?').substringBefore('#')
    }

    private fun chapterLocator(id: String, locator: String, portable: Boolean): String {
        if (!portable) return locator
        if (locator.contains("://")) return backupUrl(locator, true).ifBlank { id }
        return locator.substringBefore('?').substringBefore('#').ifBlank { id }
    }

    private fun writeAtomic(target: StorageAtomicFile, document: JSONObject, maxBytes: Long = Long.MAX_VALUE): ByteArray {
        val bytes = document.toString().encodeToByteArray()
        require(bytes.size.toLong() <= maxBytes) { "章节正文超过离线大小限制。" }
        val output = target.startWrite()
        try {
            output.write(bytes)
            target.finishWrite(output)
            return bytes
        } catch (failure: Exception) {
            target.failWrite(output)
            throw failure
        }
    }

    companion object {
        private const val FORMAT = 1
        private const val MAX_MANIFEST_BYTES = 64L * 1024 * 1024
        private val GENERATION = Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
        private val IMAGE_FILENAME = Regex("image-[0-9]+\\.data")
        private val instancesLock = StorageLock()
        private val instances = mutableMapOf<String, NovelLibraryStore>()

        fun get(context: PlatformContext): NovelLibraryStore = synchronized(instancesLock) {
            val application = applicationContext(context)
            instances.getOrPut(application.filesDir.path) { NovelLibraryStore(application) }
        }
    }
}
