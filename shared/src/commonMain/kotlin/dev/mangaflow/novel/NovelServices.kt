package dev.mangaflow.novel

import dev.mangaflow.account.CopyAccountRepository
import dev.mangaflow.data.CopyAnonymousIdentityStore
import dev.mangaflow.experience.ContentCacheKind
import dev.mangaflow.experience.contentCachePreferences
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
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal data class NovelFollowResult(
    val updated: Boolean = false,
    val problem: String? = null,
    val observed: NovelBook? = null,
    val checkedAt: Long? = null,
    val request: Any? = null,
) {
    val checking: Boolean get() = request != null
}

internal class NovelServices(context: PlatformContext, private val scope: CoroutineScope, val copyAccount: CopyAccountRepository) {
    private val cachePolicy = { contentCachePreferences(context) }
    private val copy = CopyNovelSource(
        identityProvider = { CopyAnonymousIdentityStore.load(context) },
        cachePreferences = { cachePolicy() },
    )
    val websiteAccounts = NovelWebsiteAccounts.get(context)
    val local = LocalNovelSource(context)
    val online: List<NovelSource> = listOf(
        copy,
        LightNovelSource(), WenkuNovelSource(websiteAccounts), LinovelSource(), SfNovelSource(),
        EsjNovelSource(), BiliNovelSource(), NoveliaSource(),
    )
    private val registered = (online + local).associateBy(NovelSource::id)
    val library = NovelLibraryStore.get(context)
    private val followTransfers = Semaphore(2)
    private val downloadQueue = NovelDownloadQueue(context, scope, library) { book, chapter, volume ->
        read(book, chapter, volume)
    }
    val downloads = downloadQueue.entries
    val downloadLoading = downloadQueue.loading
    val downloadNotice = downloadQueue.notice
    private val mutableFollowing = MutableStateFlow<Map<NovelBookKey, NovelFollowResult>>(emptyMap())
    val following = mutableFollowing.asStateFlow()
    private sealed interface ProgressAction
    private class Save(
        val point: NovelCheckpoint, val session: NovelReadingSession, val retry: NovelSaveIssue?,
        val release: () -> Unit,
    ) : ProgressAction {
        val key = point.location
    }
    private class Remove(val target: NovelHistorySelection, val done: CompletableDeferred<Unit>) : ProgressAction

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
                            library.saveProgress(action.point, action.retry?.changed ?: session.committed)
                            session.committed = NovelReadingBaseline(action.point, action.point, session.restoreEpoch)
                            session.issue.value = null
                            lastSaveIssue.compareAndSet(session, null)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            if (action.session.restoreEpoch != library.state.value.restoreEpoch) continue
                            val changed = (failure as? NovelPositionChanged)?.current ?: action.retry?.changed
                            action.session.issue.value = NovelSaveIssue(changed)
                            lastSaveIssue.value = action.session
                        } finally {
                            pending.update { it - action }
                            action.release()
                        }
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
    val displayProgress = combine(library.state, pending) { _, _ -> currentProgress() }.distinctUntilChanged()
    val displayLibrary = combine(library.state, pending) { _, _ -> readingSnapshot() }.distinctUntilChanged()

    // Never overlay an outgoing visit on the freshly restored shelf while the writer drains.
    private fun List<Save>.currentFor(stored: NovelLibraryState): List<Save> {
        if (all { it.session.restoreEpoch == stored.restoreEpoch }) return this
        return filter { it.session.restoreEpoch == stored.restoreEpoch }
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
            stored.restoreEpoch,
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
        source(book.sourceId).detail(book.id).also {
            require(it.book.key == book.key) { "来源返回了其他作品，请从书源重新打开。" }
            if (book.sourceId == local.id) {
                library.awaitLoaded()
                val rows = it.volumes.single().chapters
                readingSnapshot().requireLocalPositions(book.key) { ordinal, chapter, _ ->
                    rows.getOrNull(ordinal) == chapter
                }
            }
        }
    }

    suspend fun chapters(book: NovelBook, volume: NovelVolume): List<NovelChapter> = withContext(Dispatchers.IO) {
        source(book.sourceId).chapters(book.id, volume).directoryChapters()
    }

    suspend fun read(book: NovelBook, chapter: NovelChapter, volumeId: String): NovelDocument =
        library.downloaded(NovelChapterKey(book.key, volumeId, chapter.id), readingLocator = chapter.locator)
            ?: withContext(Dispatchers.IO) {
                if (chapter.locked) throw NovelAccessException("这章需要在来源完成授权后阅读。")
                source(book.sourceId).read(book.id, chapter).also {
                    require(it.blocks.isNotEmpty()) { "来源未返回可读正文。" }
                }
            }

    fun saveProgress(
        session: NovelReadingSession, book: NovelBook, volumeId: String, chapter: NovelChapter,
        position: Int, anchor: NovelTextAnchor?, retry: NovelSaveIssue?,
    ): Boolean {
        if (session.restoreEpoch != library.state.value.restoreEpoch ||
            session.location != NovelReadingLocation(book.key, volumeId, chapter.id)) return false
        val issue = session.issue.value
        if (retry !== issue) return false
        val save = Save(NovelCheckpoint(book, volumeId, chapter, position, wallTimeMillis(), anchor),
            session, retry, library.reservePositionWrite())
        pending.update { listOf(save) + it.filterNot { old -> old.session === session } }
        if (positions.trySend(save).isFailure) {
            pending.update { it - save }
            save.release()
            session.issue.value = NovelSaveIssue(issue?.changed)
            lastSaveIssue.value = session
            return false
        }
        return true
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

    fun refreshFollowing(force: Boolean = false, retry: Map<NovelBookKey, NovelFollowResult>? = null) {
        val snapshot = library.state.value
        val requests = snapshot.saved.mapNotNull { book ->
            if (book.key !in snapshot.following || book.sourceId == local.id) return@mapNotNull null
            val failed = retry?.get(book.key)
            if (retry != null && (failed?.problem == null || failed.observed !== book)) return@mapNotNull null
            book to Any()
        }
        val now = monotonicTimeMillis()
        val policy = cachePolicy()
        val successTtl = minOf(5 * 60_000L, policy.freshMillis(ContentCacheKind.DETAILS))
        val failureTtl = minOf(30_000L, policy.freshMillis(ContentCacheKind.DETAILS, failure = true))
        // Claim the batch in a single state publication instead of copying the
        // entire shelf map for every queued title. Each request still finishes
        // independently and a stale retry can never acquire a newer failure.
        mutableFollowing.update { rows ->
            buildMap {
                for ((key, result) in rows) if (key in snapshot.following) put(key, result)
                for ((book, owner) in requests) {
                    val old = rows[book.key]?.takeIf { it.observed === book }
                    if (old?.checking == true || retry != null && old !== retry[book.key]) continue
                    val lifetime = if (old?.problem == null) successTtl else failureTtl
                    val recent = old?.checkedAt?.let { now - it in 0L until lifetime } == true
                    if (!force && retry == null && recent) continue
                    put(book.key, NovelFollowResult(updated = old?.updated == true, observed = book, request = owner))
                }
            }
        }
        requests.forEach { (book, owner) ->
            if (mutableFollowing.value[book.key]?.request !== owner) return@forEach
            fun stillFollowing(): Boolean {
                val current = library.state.value
                return mutableFollowing.value[book.key]?.request === owner &&
                    book.key in current.following && current.saved.any { it === book }
            }
            fun finish(result: NovelFollowResult?) {
                mutableFollowing.update { rows ->
                    val active = rows[book.key]
                    when {
                        active == null || active.request !== owner -> rows
                        result == null -> rows - book.key
                        else -> rows + (book.key to result.copy(updated = result.updated || active.updated))
                    }
                }
            }
            scope.launch {
                try {
                    val fresh = followTransfers.withPermit {
                        if (!stillFollowing()) return@withPermit null
                        val detail = detail(book)
                        if (detail.book.latest.isNotBlank()) detail.book else {
                            val tail = detail.volumes.lastOrNull()
                            val latest = tail?.let { chapters(detail.book, it).lastOrNull()?.title }.orEmpty()
                            detail.book.copy(latest = latest)
                        }
                    }
                    if (fresh == null || !stillFollowing()) {
                        finish(null)
                        return@launch
                    }
                    val entry = fresh.copy(latest = fresh.latest.ifBlank { book.latest })
                    val update = book.latest.isNotBlank() && book.latest != entry.latest
                    if (library.refreshSavedBook(book, entry)) {
                        // A no-op save retains the old object. Future checks compare against
                        // the actual published shelf entry, not the temporary network model.
                        val saved = library.state.value.saved.firstOrNull { it.key == book.key }
                        finish(if (saved == entry && book.key in library.state.value.following &&
                            library.state.value.restoreEpoch == snapshot.restoreEpoch) NovelFollowResult(updated = update,
                            observed = saved, checkedAt = monotonicTimeMillis()) else null)
                    } else finish(null)
                } catch (cancelled: CancellationException) {
                    finish(null)
                    throw cancelled
                } catch (failure: Exception) {
                    finish(if (stillFollowing()) NovelFollowResult(problem = failure.novelMessage("检查更新失败"),
                        observed = book, checkedAt = monotonicTimeMillis()) else null)
                }
            }
        }
    }

    fun acknowledgeUpdate(observation: NovelFollowResult) {
        val key = observation.observed?.key ?: return
        mutableFollowing.update { current ->
            val result = current[key] ?: return@update current
            if (result !== observation || !result.updated) return@update current
            current + (key to result.copy(updated = false))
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
