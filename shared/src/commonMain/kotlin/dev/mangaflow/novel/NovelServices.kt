package dev.mangaflow.novel

import dev.mangaflow.account.CopyAccountRepository
import dev.mangaflow.data.CopyAnonymousIdentityStore
import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.contentCachePreferences
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class NovelFollowResult(
    val updated: Boolean = false,
    val problem: String? = null,
    val observed: NovelBook? = null,
    val history: NovelFollowHistory? = null,
    val request: Any? = null,
    val retryAt: Long? = null,
) {
    val checking: Boolean get() = request != null
}

internal class NovelServices(context: PlatformContext, private val scope: CoroutineScope, val copyAccount: CopyAccountRepository) {
    private val cachePolicy = { contentCachePreferences(context) }
    private val networkPolicy = ExperiencePolicyStore.get(context)
    private val copy = CopyNovelSource(
        identityProvider = { CopyAnonymousIdentityStore.load(context) },
        cachePreferences = { cachePolicy() },
        policy = networkPolicy,
    )
    val websiteAccounts = NovelWebsiteAccounts.get(context)
    val catalogueReturn by lazy {
        NovelCatalogueReturn(scope, networkPolicy, DownloadRoutingStore.get(context).state,
            websiteAccounts.wenkuRevision)
    }
    // Public Copy results use the anonymous contract. Only Wenku attaches a
    // website session to a catalogue, independent of the cloud shelf.
    fun catalogueVersion(id: String) = NovelSourceVersion(DownloadRoutingStore.sourceRevision(novelRouteId(id)),
        if (id == "wenku8") websiteAccounts.wenkuRevision.value else 0L)
    val local = LocalNovelSource(context)
    val importWorker by lazy { NovelImportWorker(this, scope) }
    val online: List<NovelSource> = listOf(
        copy,
        LightNovelSource(networkPolicy), WenkuNovelSource(websiteAccounts, networkPolicy),
        LinovelSource(networkPolicy), SfNovelSource(networkPolicy), EsjNovelSource(networkPolicy),
        BiliNovelSource(networkPolicy), NoveliaSource(networkPolicy),
    )
    private val registered = (online + local).associateBy(NovelSource::id)
    val library = NovelLibraryStore.get(context)
    private val followChecks = NovelFollowChecks(this, scope)
    private val downloadQueue = NovelDownloadQueue(context, scope, library, version = { id ->
        // A restored WorkManager job may run before the first UI composition.
        DownloadRoutingStore.get(context)
        NovelSourceVersion(DownloadRoutingStore.sourceRevision(novelRouteId(id)),
            if (id == "wenku8") websiteAccounts.wenku8State.value.generation else 0L)
    }) { book, chapter, volume ->
        // Queue recovery has already verified the exact archive (including images).
        // A damaged copy must not be served to its own replacement.
        readFromSource(book, chapter, volume)
    }
    val downloads = downloadQueue.entries
    val downloadLoading = downloadQueue.loading
    val downloadNotice = downloadQueue.notice
    val following = followChecks.results
    private sealed interface ProgressAction
    private class Save(
        val point: NovelCheckpoint, val session: NovelReadingSession, val retry: NovelSaveIssue?,
        private val releaseWrite: () -> Unit,
    ) : ProgressAction {
        val key = point.location
        fun release() {
            retry?.saving?.value = false
            releaseWrite()
        }
    }
    private class Remove(val target: NovelHistorySelection, val done: CompletableDeferred<Unit>) : ProgressAction
    private class Observe(
        val session: NovelReadingSession, val intervals: List<NovelObservedInterval>,
    ) : ProgressAction

    private val positions = Channel<ProgressAction>(Channel.UNLIMITED, onUndeliveredElement = { action ->
        if (action is Remove) action.done.cancel()
        if (action is Save) action.release()
    })
    private val pending = MutableStateFlow<List<Save>>(emptyList())
    val lastSaveIssue = MutableStateFlow<NovelReadingSession?>(null)

    init {
        val writer = scope.launch {
            for (action in positions) {
                when (action) {
                    is Save -> {
                        try {
                            // Only a newer position from this exact visit can supersede its own write.
                            if (action !in pending.value) continue
                            val session = action.session
                            if (action.retry !== session.issue.value || session.restoreEpoch != library.state.value.restoreEpoch) continue
                            // Use the timestamp shown while this write was pending, including
                            // when a removal for that exact history is already in the channel.
                            val expected = action.retry?.changed ?: session.committed
                            library.saveProgress(action.point, expected)
                            session.saved(action.point, expected, action.retry)
                            lastSaveIssue.compareAndSet(session, null)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            if (action.session.restoreEpoch != library.state.value.restoreEpoch) continue
                            val changed = (failure as? NovelPositionChanged)?.current ?: action.retry?.changed
                            val issue = changed?.let { action.session.conflict(it, storageFailure = failure !is NovelPositionChanged) }
                                ?: NovelSaveIssue(null)
                            if (action.session.issue.compareAndSet(action.retry, issue))
                                lastSaveIssue.value = action.session
                        } finally {
                            pending.update { it - action }
                            action.release()
                        }
                    }
                    is Observe -> {
                        // Drain any preceding exit checkpoint before associating time with a
                        // history row. A deleted/replaced visit can only add to anonymous totals.
                        val session = action.session
                        val snapshot = library.state.value
                        val observed = session.committed
                        val recent = observed.recent
                        val location = session.location.takeIf {
                            !snapshot.readUnavailable && session.ownsPosition(snapshot) && recent?.book?.key == it.owner &&
                                snapshot.progress.any { point -> point == recent }
                        }
                        library.readingActivity.add(location, action.intervals, observed)
                    }
                    is Remove -> try {
                        library.removeProgress(action.target)
                        action.done.complete(Unit)
                    } catch (cancelled: CancellationException) {
                        action.done.cancel(cancelled)
                        throw cancelled
                    } catch (failure: Exception) {
                        action.done.completeExceptionally(failure)
                    }
                }
            }
        }
        writer.invokeOnCompletion {
            positions.cancel()
            pending.value = emptyList()
        }
    }

    // The reader can close before its final position reaches disk. Keep the same in-flight
    // cursor on all reading surfaces. Only mounted personal views need per-chapter previews.
    val displayProgress = combine(library.state, pending) { _, _ -> currentProgress() }
        .distinctUntilChanged().flowOn(Dispatchers.Default).conflate()
    // A completed download or bookmark edit need not scan the history again.
    // Compare just the inputs used by currentFor(), without holding old archives.
    private class RecentInputs(snapshot: NovelLibraryState) {
        val rows = snapshot.progress
        val revisions = snapshot.positionRevisions
        val epoch = snapshot.restoreEpoch
        val unavailable = snapshot.readUnavailable
    }
    private val recentChanges = library.state.map { RecentInputs(it) }.distinctUntilChanged { before, after ->
        before.rows === after.rows && before.revisions === after.revisions &&
            before.epoch == after.epoch && before.unavailable == after.unavailable
    }
    fun displayEditionProgress(owners: Set<NovelBookKey>) =
        combine(recentChanges, pending) { _, _ -> editionProgress(owners) }
            .distinctUntilChanged().flowOn(Dispatchers.Default).conflate()
    val displayLibrary = combine(library.state, pending) { _, _ -> readingSnapshot() }
        .distinctUntilChanged().flowOn(Dispatchers.Default).conflate()

    // Reopening a collection can race the reader's final queued write. Large
    // overlays are produced once by the flow, without first copying all chapters
    // on the UI thread or presenting the pre-write position as current.
    fun initialLibrary(): NovelLibraryState? {
        if (pending.value.isEmpty()) return library.state.value
        val stored = library.state.value
        return if (stored.chapterProgress.size + stored.progress.size <= 256) readingSnapshot() else null
    }

    fun initialProgress(): List<NovelCheckpoint>? {
        if (pending.value.isEmpty()) return library.state.value.let { if (it.readUnavailable) emptyList() else it.progress }
        return if (library.state.value.progress.size <= 256) currentProgress() else null
    }

    // Neither an outgoing visit nor a pending overwrite confirmation may hide a newer
    // accepted position. Check both markers without scanning any chapter lists here.
    private fun List<Save>.currentFor(stored: NovelLibraryState): List<Save> {
        fun visible(save: Save) = save.retry?.changed == null && save.session.issue.value === save.retry &&
            save.session.committed.current(stored, save.key)
        return if (all(::visible)) this else filter(::visible)
    }

    fun currentProgress(): List<NovelCheckpoint> {
        // Read the queue first. A writer removes an entry only after updating the store.
        val queued = pending.value
        val stored = library.state.value
        if (stored.readUnavailable) return emptyList()
        val saves = queued.currentFor(stored)
        if (saves.isEmpty()) return stored.progress
        return mergeRecent(saves.map { it.point }, stored.progress)
    }

    /** An open edition needs a single recent cursor, including its outgoing queued write.
     * Resolve the key first. A mismatched new edition must not uncover an older saved cursor. */
    fun recentFor(owner: NovelBookKey): NovelCheckpoint? {
        val queued = pending.value
        val stored = library.state.value
        if (stored.readUnavailable) return null
        return queued.currentFor(stored).firstOrNull { it.key.owner == owner }?.point
            ?: stored.progress.firstOrNull { it.book.id == owner.id && it.book.sourceId == owner.sourceId }
    }

    /** Detail and version choices need at most one record per offered edition.
     * Preserve the pending-first order without allocating a copy of unrelated history. */
    fun editionProgress(owners: Set<NovelBookKey>): List<NovelCheckpoint> {
        if (owners.size == 1) return listOfNotNull(recentFor(owners.first()))
        val queued = pending.value
        val stored = library.state.value
        if (stored.readUnavailable || owners.isEmpty()) return emptyList()
        val needed = owners.toMutableSet()
        return buildList {
            for (save in queued.currentFor(stored)) if (needed.remove(save.key.owner)) add(save.point)
            for (point in stored.progress) {
                if (needed.isEmpty()) break
                if (needed.remove(point.book.key)) add(point)
            }
        }
    }

    // A turn only needs two cursors. Avoid copying the full chapter history on
    // the UI thread while the outgoing chapter's checkpoint is being written.
    fun currentBaseline(location: NovelReadingLocation): NovelReadingBaseline {
        val queued = pending.value
        val stored = library.state.value
        val saves = queued.currentFor(stored)
        if (saves.isEmpty() || stored.readUnavailable) return stored.baseline(location)
        return NovelReadingBaseline(
            saves.firstOrNull { it.key.owner == location.owner }?.point
                ?: stored.progress.firstOrNull { it.book.key == location.owner },
            saves.firstOrNull { it.key == location }?.point ?: stored.baseline(location).chapter,
            stored.restoreEpoch, stored.positionRevisions.recent[location.owner], stored.positionRevisions.chapters[location],
        )
    }

    private fun mergeRecent(queued: List<NovelCheckpoint>, committed: List<NovelCheckpoint>): List<NovelCheckpoint> {
        val seen = mutableSetOf<NovelBookKey>()
        return buildList {
            for (point in queued) if (seen.add(point.book.key)) add(point)
            for (point in committed) if (seen.add(point.book.key)) add(point)
        }
    }

    fun readingSnapshot(): NovelLibraryState {
        val queued = pending.value
        val stored = library.state.value
        val saves = queued.currentFor(stored)
        if (saves.isEmpty() || stored.readUnavailable) return stored
        val chapters = saves.distinctBy { it.key }.map { it.point }
        val keys = saves.mapTo(mutableSetOf()) { it.key }
        return stored.copy(
            progress = mergeRecent(chapters, stored.progress),
            chapterProgress = chapters + stored.chapterProgress.filterNot { old ->
                old.location in keys
            },
        )
    }

    fun label(id: String) = registered[id]?.label ?: id

    // Resolve the live preference at re-entry. A zero lifetime includes refresh-on-open
    // and disabled caching, without interrupting a request that is already in flight.
    fun canReuseDirectory(loadedAt: Long?): Boolean {
        if (loadedAt == null) return false
        val lifetime = minOf(120_000L, cachePolicy().freshMillis(ContentCacheKind.DETAILS))
        return monotonicTimeMillis() - loadedAt in 0L until lifetime
    }

    suspend fun detail(book: NovelBook): NovelDetail = withContext(Dispatchers.IO) {
        val loaded = source(book.sourceId).detail(book.id).also {
            require(it.book.key == book.key) { "来源返回了其他作品，请从书源重新打开。" }
            if (!book.sameDownloadEdition(it.book))
                throw NovelMatchRefusal("来源已更换作品版本，请重新搜索核对。")
            if (book.sourceId == local.id) {
                library.awaitLoaded()
                val rows = it.volumes.single().chapters
                readingSnapshot().requireLocalPositions(book.key) { ordinal, chapter, _ ->
                    rows.getOrNull(ordinal) == chapter
                }
            }
        }
        val confirmed = loaded.book
        // Some detail endpoints omit the translated names provided in search.
        // Carry them over only for the same native identity, title and credit.
        if (book.aliases.isEmpty() || book.sourceId == local.id ||
            book.workIdentity.title != confirmed.workIdentity.title ||
            book.workIdentity.author.isEmpty() || book.workIdentity.author != confirmed.workIdentity.author ||
            book.conflictsWithEdition(confirmed)) return@withContext loaded
        val aliases = (confirmed.aliases + book.aliases).distinctBy(::novelComparisonText).take(6)
        if (aliases == confirmed.aliases) loaded else loaded.copy(book = confirmed.copy(aliases = aliases))
    }

    suspend fun chapters(book: NovelBook, volume: NovelVolume): List<NovelChapter> = withContext(Dispatchers.IO) {
        source(book.sourceId).chapters(book.id, volume).directoryChapters()
    }

    suspend fun read(book: NovelBook, chapter: NovelChapter, volumeId: String): NovelDocument =
        library.downloaded(NovelChapterKey(book.key, volumeId, chapter.id), readingLocator = chapter.locator, readingBook = book)
            ?: withContext(Dispatchers.IO) { readFromSource(book, chapter, volumeId) }

    private suspend fun readFromSource(book: NovelBook, chapter: NovelChapter, volumeId: String): NovelDocument {
        if (chapter.locked) throw NovelAccessException("这章需要在来源完成授权后阅读。")
        return source(book.sourceId).readInVolume(book.id, volumeId, chapter).also {
            require(it.blocks.isNotEmpty()) { "来源未返回可读正文。" }
        }
    }

    fun saveProgress(
        session: NovelReadingSession, book: NovelBook, volumeId: String, chapter: NovelChapter,
        position: Int, anchor: NovelTextAnchor?, retry: NovelSaveIssue?,
    ): Boolean {
        val state = library.state.value
        if (session.restoreEpoch != state.restoreEpoch ||
            session.location != NovelReadingLocation(book.key, volumeId, chapter.id)) return false
        if (session.checkAdoption(state)) lastSaveIssue.value = session
        val issue = session.issue.value
        if (retry !== issue || issue?.refusal != null || retry != null && !retry.saving.compareAndSet(false, true)) return false
        val save = Save(NovelCheckpoint(book, volumeId, chapter, position, wallTimeMillis(), anchor),
            session, retry, library.reservePositionWrite(session.location))
        pending.update { listOf(save) + it.filterNot { old -> old.session === session } }
        if (positions.trySend(save).isFailure) {
            pending.update { it - save }
            save.release()
            val failure = issue?.changed?.let { session.conflict(it, storageFailure = true) } ?: NovelSaveIssue(null)
            if (session.issue.compareAndSet(issue, failure)) lastSaveIssue.value = session
            return false
        }
        return true
    }

    fun readingClock(session: NovelReadingSession) = NovelReadingClock { intervals ->
        positions.trySend(Observe(session, intervals))
    }

    suspend fun removeProgress(target: NovelHistorySelection) {
        // Do not let a delayed exit checkpoint recreate a deleted history entry.
        val done = CompletableDeferred<Unit>()
        positions.send(Remove(target, done))
        done.await()
    }

    fun download(book: NovelBook, volumeId: String, chapter: NovelChapter) =
        downloadVolume(book, volumeId, listOf(chapter))

    fun downloadVolume(
        book: NovelBook, volumeId: String, chapters: List<NovelChapter>,
        volumeIndex: Int = -1, directory: NovelVolume? = null,
    ) = downloadQueue.enqueue(book, volumeId, chapters, volumeIndex, directory)

    fun changeDownloads(command: NovelDownloadCommand, targets: List<NovelDownloadJob>) =
        downloadQueue.change(command, targets)

    fun retryDownloadSchedule() = downloadQueue.retrySchedule()

    fun repairDownloads(entries: List<NovelDownload>) = downloadQueue.repair(entries)

    suspend fun removeDownloads(removal: NovelOfflineRemoval) = downloadQueue.removeArchives(removal)

    internal suspend fun hasPendingDownloads(): Boolean = downloadQueue.hasPendingWork()

    internal suspend fun runDownloadWorker(onChapter: suspend (NovelDownloadJob) -> Unit) =
        downloadQueue.runPending(onChapter)

    fun refreshFollowing(
        shown: NovelLibraryState, retry: Map<NovelBookKey, NovelFollowResult>? = null,
        permitted: Set<NovelBookKey>? = null,
    ) = followChecks.refresh(shown, retry, permitted)

    suspend fun acknowledgeUpdate(observation: NovelFollowResult) {
        val book = observation.observed ?: return
        val history = observation.history ?: return
        if (following.value[book.key] === observation && observation.updated) {
            novelResult { library.acknowledgeFollow(book, history) }
        }
    }

    private fun source(id: String) = registered[id] ?: error("这个书源已不可用。")
}

internal suspend fun <T> novelResult(task: suspend () -> T): Result<T> = try {
    Result.success(task())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}

internal fun Throwable.novelMessage(fallback: String) =
    message?.trim()?.take(200)?.takeIf(String::isNotBlank) ?: fallback
