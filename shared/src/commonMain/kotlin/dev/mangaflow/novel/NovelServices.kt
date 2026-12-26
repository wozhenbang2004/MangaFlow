package dev.mangaflow.novel

import dev.mangaflow.account.CopyAccountRepository
import dev.mangaflow.data.CopyAnonymousIdentityStore
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal data class NovelFollowResult(val checking: Boolean = false, val updated: Boolean = false, val problem: String? = null)

internal class NovelServices(context: PlatformContext, private val scope: CoroutineScope, val copyAccount: CopyAccountRepository) {
    private val copy = CopyNovelSource(
        identityProvider = { CopyAnonymousIdentityStore.load(context) },
        cachePreferences = { dev.mangaflow.experience.contentCachePreferences(context) },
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
    private val downloadQueue = NovelDownloadQueue(context, scope, library, ::read)
    val downloads = downloadQueue.entries
    val downloadLoading = downloadQueue.loading
    val downloadNotice = downloadQueue.notice
    private val mutableFollowing = MutableStateFlow<Map<NovelBookKey, NovelFollowResult>>(emptyMap())
    val following = mutableFollowing.asStateFlow()
    private sealed interface ProgressAction
    private class Save(val point: NovelCheckpoint) : ProgressAction {
        val key = NovelChapterKey(point.book.key, point.chapter.id)
    }
    private class Remove(val key: NovelBookKey, val done: CompletableDeferred<Unit>) : ProgressAction

    private val positions = Channel<ProgressAction>(Channel.UNLIMITED, onUndeliveredElement = { action ->
        if (action is Remove) action.done.cancel()
    })
    private val pending = MutableStateFlow<List<Save>>(emptyList())

    init {
        val writer = scope.launch {
            for (action in positions) {
                when (action) {
                    is Save -> {
                        // A newer position in this chapter already superseded the queued one.
                        if (action !in pending.value) continue
                        try {
                            val point = action.point
                            library.saveProgress(point.book, point.volumeId, point.chapter, point.blockIndex)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // A failed write falls back to the last durable position.
                        } finally {
                            pending.update { it - action }
                        }
                    }
                    is Remove -> try {
                        library.removeProgress(action.key)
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

    // Immediate reopen can beat the IO writer. Overlay only when resolving a reader
    // destination. Backup, sync and history still see committed data exclusively.
    fun readingSnapshot(): NovelLibraryState {
        val saves = pending.value
        val stored = library.state.value
        if (saves.isEmpty() || stored.readUnavailable) return stored
        val chapters = saves.map { it.point }
        val books = chapters.distinctBy { it.book.key }
        return stored.copy(
            progress = books + stored.progress.filterNot { old -> books.any { it.book.key == old.book.key } },
            chapterProgress = chapters + stored.chapterProgress.filterNot { old ->
                saves.any { it.key.book == old.book.key && it.key.chapterId == old.chapter.id }
            },
        )
    }

    fun label(id: String) = registered[id]?.label ?: id

    suspend fun detail(book: NovelBook): NovelDetail = withContext(Dispatchers.IO) {
        source(book.sourceId).detail(book.id).also {
            require(it.book.key == book.key) { "来源返回了其他作品，请从书源重新打开。" }
        }
    }

    suspend fun chapters(book: NovelBook, volume: NovelVolume): List<NovelChapter> = withContext(Dispatchers.IO) {
        source(book.sourceId).chapters(book.id, volume).distinctBy(NovelChapter::id)
    }

    suspend fun read(book: NovelBook, chapter: NovelChapter): NovelDocument =
        library.downloaded(book.key, chapter.id) ?: withContext(Dispatchers.IO) {
            if (chapter.locked) throw NovelAccessException("这章需要在来源完成授权后阅读。")
            source(book.sourceId).read(book.id, chapter).also {
                require(it.blocks.isNotEmpty()) { "来源未返回可读正文。" }
            }
        }

    fun saveProgress(book: NovelBook, volumeId: String, chapter: NovelChapter, position: Int) {
        val save = Save(NovelCheckpoint(book, volumeId, chapter, position, wallTimeMillis()))
        pending.update { listOf(save) + it.filterNot { old -> old.key == save.key } }
        if (positions.trySend(save).isFailure) pending.update { it - save }
    }

    suspend fun removeProgress(key: NovelBookKey) {
        // Do not let a delayed exit checkpoint recreate a deleted history entry.
        val done = CompletableDeferred<Unit>()
        positions.send(Remove(key, done))
        done.await()
    }

    fun download(book: NovelBook, volumeId: String, chapter: NovelChapter) =
        downloadVolume(book, volumeId, listOf(chapter))

    fun downloadVolume(
        book: NovelBook, volumeId: String, chapters: List<NovelChapter>,
        volumeIndex: Int = -1, directory: NovelVolume? = null,
    ) = downloadQueue.enqueue(book, volumeId, chapters, volumeIndex, directory)

    fun retryFailedDownloads(failures: List<NovelDownloadJob>) = downloadQueue.retryFailed(failures)

    fun pauseDownload(key: NovelChapterKey) = downloadQueue.pause(key)

    fun resumeDownload(key: NovelChapterKey) = downloadQueue.resume(key)

    fun cancelDownload(key: NovelChapterKey) = downloadQueue.remove(key)

    internal suspend fun hasPendingDownloads(): Boolean = downloadQueue.hasPendingWork()

    internal suspend fun runDownloadWorker(onChapter: suspend (NovelDownloadJob) -> Unit) =
        downloadQueue.runPending(onChapter)

    fun refreshFollowing() {
        val snapshot = library.state.value
        val followed = snapshot.saved.filter { it.key in snapshot.following && it.sourceId != local.id }
        followed.forEach { book ->
            if (mutableFollowing.value[book.key]?.checking == true) return@forEach
            val previous = mutableFollowing.value[book.key]
            mutableFollowing.value += book.key to NovelFollowResult(checking = true, updated = previous?.updated == true)
            scope.launch {
                try {
                    val fresh = followTransfers.withPermit {
                        val detail = detail(book)
                        if (detail.book.latest.isNotBlank()) detail.book else {
                            val tail = detail.volumes.lastOrNull()
                            val latest = tail?.let { chapters(detail.book, it).lastOrNull()?.title }.orEmpty()
                            detail.book.copy(latest = latest)
                        }
                    }
                    val update = book.latest.isNotBlank() && fresh.latest.isNotBlank() && book.latest != fresh.latest
                    library.refreshSavedBook(fresh.copy(latest = fresh.latest.ifBlank { book.latest }))
                    finishFollowingCheck(book.key, hasUpdate = update)
                } catch (cancelled: CancellationException) {
                    mutableFollowing.value -= book.key
                    throw cancelled
                } catch (failure: Exception) {
                    finishFollowingCheck(book.key, problem = failure.novelMessage("检查更新失败"))
                }
            }
        }
    }

    private fun finishFollowingCheck(key: NovelBookKey, hasUpdate: Boolean = false, problem: String? = null) {
        // Opening the work while its check is running may already have cleared its old badge.
        mutableFollowing.update { current ->
            current + (key to NovelFollowResult(updated = hasUpdate || current[key]?.updated == true, problem = problem))
        }
    }

    fun acknowledgeUpdate(key: NovelBookKey) {
        mutableFollowing.update { current ->
            val result = current[key] ?: return@update current
            current + (key to result.copy(updated = false))
        }
    }

    fun dismissFailure(key: NovelChapterKey) = downloadQueue.remove(key, onlyFailed = true)

    private fun source(id: String) = registered[id] ?: error("这个书源已不可用。")
}

internal fun Throwable.novelMessage(fallback: String) =
    message?.trim()?.take(200)?.takeIf(String::isNotBlank) ?: fallback
