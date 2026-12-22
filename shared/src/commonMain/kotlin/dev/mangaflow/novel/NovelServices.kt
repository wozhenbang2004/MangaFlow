package dev.mangaflow.novel

import dev.mangaflow.account.CopyAccountRepository
import dev.mangaflow.data.CopyAnonymousIdentityStore
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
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
    private val positions = Channel<ProgressWrite>(Channel.UNLIMITED)

    private data class ProgressWrite(val book: NovelBook, val volume: String, val chapter: NovelChapter, val position: Int)

    init {
        scope.launch {
            for (write in positions) {
                try {
                    library.saveProgress(write.book, write.volume, write.chapter, write.position)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Retain the last committed position when local storage is unavailable.
                }
            }
        }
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
        positions.trySend(ProgressWrite(book, volumeId, chapter, position))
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
