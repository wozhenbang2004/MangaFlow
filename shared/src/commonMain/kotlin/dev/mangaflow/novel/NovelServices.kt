package dev.mangaflow.novel

import dev.mangaflow.account.CopyAccountRepository
import dev.mangaflow.data.CopyAnonymousIdentityStore
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal data class NovelChapterKey(val book: NovelBookKey, val chapterId: String)
internal data class NovelDownloadJob(
    val book: NovelBook,
    val volumeId: String,
    val chapter: NovelChapter,
    val error: String? = null,
)

internal data class NovelFollowResult(val checking: Boolean = false, val updated: Boolean = false, val problem: String? = null)

internal class NovelServices(context: PlatformContext, private val scope: CoroutineScope, val copyAccount: CopyAccountRepository) {
    private val copy = CopyNovelSource(identityProvider = { CopyAnonymousIdentityStore.load(context) })
    val local = LocalNovelSource(context)
    val online: List<NovelSource> = listOf(
        copy,
        LightNovelSource(), WenkuNovelSource(), LinovelSource(), SfNovelSource(),
        EsjNovelSource(), BiliNovelSource(), NoveliaSource(),
    )
    private val registered = (online + local).associateBy(NovelSource::id)
    val library = NovelLibraryStore.get(context)
    private val transfers = Semaphore(2)
    private val mutableDownloads = MutableStateFlow<Map<NovelChapterKey, NovelDownloadJob>>(emptyMap())
    val downloads = mutableDownloads.asStateFlow()
    private val activeDownloads = mutableMapOf<NovelChapterKey, Job>()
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

    suspend fun comments(book: NovelBook): List<NovelComment> = withContext(Dispatchers.IO) { copy.comments(book) }

    fun download(book: NovelBook, volumeId: String, chapter: NovelChapter) {
        if (chapter.locked || book.sourceId == local.id) return
        val key = NovelChapterKey(book.key, chapter.id)
        val current = mutableDownloads.value[key]
        if (current != null && current.error == null) return
        if (library.state.value.downloads.any { it.book.key == book.key && it.chapter.id == chapter.id }) return
        val job = NovelDownloadJob(book, volumeId, chapter)
        mutableDownloads.value += key to job
        val task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                transfers.withPermit {
                    val document = read(book, chapter)
                    library.installDownload(book, volumeId, chapter, document)
                }
                mutableDownloads.value -= key
            } catch (cancelled: CancellationException) {
                mutableDownloads.value -= key
                throw cancelled
            } catch (failure: Exception) {
                mutableDownloads.value += key to job.copy(error = failure.novelMessage("章节下载失败"))
            } finally {
                activeDownloads.remove(key)
            }
        }
        activeDownloads[key] = task
        task.start()
    }

    fun cancelDownload(key: NovelChapterKey) {
        activeDownloads[key]?.cancel()
    }

    fun refreshFollowing() {
        val snapshot = library.state.value
        val followed = snapshot.saved.filter { it.key in snapshot.following && it.sourceId != local.id }
        followed.forEach { book ->
            if (mutableFollowing.value[book.key]?.checking == true) return@forEach
            val previous = mutableFollowing.value[book.key]
            mutableFollowing.value += book.key to NovelFollowResult(checking = true, updated = previous?.updated == true)
            scope.launch {
                try {
                    val fresh = transfers.withPermit {
                        val detail = detail(book)
                        if (detail.book.latest.isNotBlank()) detail.book else {
                            val tail = detail.volumes.lastOrNull()
                            val latest = tail?.let { chapters(detail.book, it).lastOrNull()?.title }.orEmpty()
                            detail.book.copy(latest = latest)
                        }
                    }
                    val update = book.latest.isNotBlank() && fresh.latest.isNotBlank() && book.latest != fresh.latest
                    library.refreshSavedBook(fresh.copy(latest = fresh.latest.ifBlank { book.latest }))
                    mutableFollowing.value += book.key to NovelFollowResult(updated = update || previous?.updated == true)
                } catch (cancelled: CancellationException) {
                    mutableFollowing.value -= book.key
                    throw cancelled
                } catch (failure: Exception) {
                    mutableFollowing.value += book.key to NovelFollowResult(updated = previous?.updated == true,
                        problem = failure.novelMessage("检查更新失败"))
                }
            }
        }
    }

    fun acknowledgeUpdate(key: NovelBookKey) {
        mutableFollowing.value[key]?.let { mutableFollowing.value += key to it.copy(updated = false) }
    }

    fun dismissFailure(key: NovelChapterKey) {
        if (mutableDownloads.value[key]?.error != null) mutableDownloads.value -= key
    }

    private fun source(id: String) = registered[id] ?: error("这个书源已不可用。")
}

internal fun Throwable.novelMessage(fallback: String) =
    message?.trim()?.take(200)?.takeIf(String::isNotBlank) ?: fallback
