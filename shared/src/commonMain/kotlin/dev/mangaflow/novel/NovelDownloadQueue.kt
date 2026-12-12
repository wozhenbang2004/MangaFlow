package dev.mangaflow.novel

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.storage.StorageAtomicFile
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.filesDir
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class NovelChapterKey(val book: NovelBookKey, val chapterId: String)

internal enum class NovelDownloadStatus { QUEUED, DOWNLOADING, PAUSED, FAILED }

internal data class NovelDownloadJob(
    val book: NovelBook,
    val volumeId: String,
    val chapter: NovelChapter,
    val status: NovelDownloadStatus = NovelDownloadStatus.QUEUED,
    val error: String? = null,
    val order: NovelOfflineOrder? = null,
) {
    val key get() = NovelChapterKey(book.key, chapter.id)
    val isActive get() = status == NovelDownloadStatus.QUEUED || status == NovelDownloadStatus.DOWNLOADING
}

internal expect suspend fun scheduleNovelDownloadExecution(context: PlatformContext, recover: Boolean)

/** One writer owns the durable intent. Only a committed NovelLibraryStore archive counts as complete. */
internal class NovelDownloadQueue(
    private val context: PlatformContext,
    private val scope: CoroutineScope,
    private val library: NovelLibraryStore,
    private val read: suspend (NovelBook, NovelChapter) -> NovelDocument,
) {
    private val file = StorageAtomicFile(StorageFile(context.filesDir, "novel-download-queue.json"))
    private val writer = Mutex()
    private val drain = Mutex()
    private val ready = CompletableDeferred<Boolean>()
    private val actions = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val windowsWake = Channel<Unit>(Channel.CONFLATED)
    private val mutableEntries = MutableStateFlow<Map<NovelChapterKey, NovelDownloadJob>>(emptyMap())
    val entries = mutableEntries.asStateFlow()
    private val mutableLoading = MutableStateFlow(true)
    val loading = mutableLoading.asStateFlow()
    private val mutableNotice = MutableStateFlow<String?>(null)
    val notice = mutableNotice.asStateFlow()
    private var active: Pair<NovelChapterKey, Job>? = null

    init {
        scope.launch(Dispatchers.IO) {
            try {
                library.awaitLoaded()
                check(!library.state.value.readUnavailable) { "小说离线记录读取失败，原队列已保留。" }
                val saved = load()
                val completed = library.state.value.downloads.mapTo(mutableSetOf()) {
                    NovelChapterKey(it.book.key, it.chapter.id)
                }
                val remaining = saved.filterValues { item ->
                    item.key !in completed || library.downloaded(item.book.key, item.chapter.id) == null
                }
                if (remaining != saved) persist(remaining) else mutableEntries.value = remaining
                ready.complete(true)
                if (remaining.values.any(NovelDownloadJob::isActive)) requestExecution(recover = true)
            } catch (cancel: CancellationException) {
                ready.cancel(cancel)
                throw cancel
            } catch (failure: Exception) {
                mutableNotice.value = failure.novelMessage("无法读取小说下载队列，原文件已保留。")
                ready.complete(false)
            } finally {
                mutableLoading.value = false
            }
            for (action in actions) {
                if (!ready.await()) continue
                try {
                    action()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    mutableNotice.value = failure.novelMessage("无法保存小说下载队列。")
                }
            }
        }
        if (platformKind == PlatformKind.DESKTOP) {
            scope.launch(Dispatchers.IO) {
                for (signal in windowsWake) {
                    try {
                        runPending()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        mutableNotice.value = failure.novelMessage("小说下载暂未继续，请重试。")
                    }
                }
            }
        }
    }

    fun enqueue(
        book: NovelBook, volumeId: String, chapters: List<NovelChapter>,
        volumeIndex: Int = -1, directory: NovelVolume? = null,
    ) = action {
        if (book.sourceId == "local_novel") return@action
        val registered = library.state.value.downloads.filter { it.book.key == book.key }
            .mapTo(mutableSetOf()) { it.chapter.id }
        val eligible = chapters.distinctBy(NovelChapter::id).filter { chapter ->
            !chapter.locked && (chapter.id !in registered || library.downloaded(book.key, chapter.id) == null)
        }
        val order = if (volumeIndex >= 0 && directory != null && directory.id == volumeId)
            directory.chapters.withIndex().associate { (index, row) ->
                row.id to NovelOfflineOrder(volumeIndex, index, directory.title)
            }
        else emptyMap()
        val changed = writer.withLock {
            val before = mutableEntries.value
            val after = before.toMutableMap()
            val identity = book.copy(cover = queueUrl(book.cover), url = queueUrl(book.url))
            eligible.forEach { chapter ->
                val locator = chapter.locator.substringBefore('?').substringBefore('#').ifBlank { chapter.id }
                val item = NovelDownloadJob(identity, volumeId, chapter.copy(locator = locator), order = order[chapter.id])
                if (after[item.key]?.isActive != true) after[item.key] = item
            }
            if (after == before) false else {
                persist(after)
                true
            }
        }
        if (changed) requestExecution()
    }

    fun pause(key: NovelChapterKey) = action {
        writer.withLock {
            val previous = mutableEntries.value[key]?.takeIf { it.isActive } ?: return@withLock
            persist(mutableEntries.value + (key to previous.copy(status = NovelDownloadStatus.PAUSED, error = null)))
            active?.takeIf { it.first == key }?.second?.cancel()
        }
    }

    fun resume(key: NovelChapterKey) = action {
        val pending = writer.withLock {
            val previous = mutableEntries.value[key] ?: return@withLock false
            if (!previous.isActive) persist(mutableEntries.value + (key to previous.copy(
                status = NovelDownloadStatus.QUEUED,
                error = null,
            )))
            true
        }
        if (pending) requestExecution()
    }

    fun retryFailed(failures: List<NovelDownloadJob>) = action {
        val changed = writer.withLock {
            val previous = mutableEntries.value
            val next = previous.toMutableMap()
            for (job in failures) {
                if (job.status == NovelDownloadStatus.FAILED && previous[job.key] === job) {
                    next[job.key] = job.copy(status = NovelDownloadStatus.QUEUED, error = null)
                }
            }
            if (next == previous) false else {
                persist(next)
                true
            }
        }
        if (changed) requestExecution()
    }

    fun remove(key: NovelChapterKey, onlyFailed: Boolean = false) = action {
        writer.withLock {
            val previous = mutableEntries.value[key] ?: return@withLock
            if (onlyFailed && previous.status != NovelDownloadStatus.FAILED) return@withLock
            persist(mutableEntries.value - key)
            active?.takeIf { it.first == key }?.second?.cancel()
        }
    }

    suspend fun hasPendingWork(): Boolean = ready.await() && entries.value.values.any(NovelDownloadJob::isActive)

    /** Android gives this drain a foreground execution lease. Windows owns one process-local drain. */
    suspend fun runPending(onChapter: suspend (NovelDownloadJob) -> Unit = {}) {
        if (!ready.await()) return
        drain.withLock {
            if (mutableNotice.value == SCHEDULE_FAILED) mutableNotice.value = null
            while (runNext(onChapter)) currentCoroutineContext().ensureActive()
        }
    }

    private suspend fun runNext(onChapter: suspend (NovelDownloadJob) -> Unit): Boolean = supervisorScope {
        val started = writer.withLock {
            val item = mutableEntries.value.values.firstOrNull { it.status == NovelDownloadStatus.QUEUED }
                ?: return@withLock null
            val running = item.copy(status = NovelDownloadStatus.DOWNLOADING, error = null)
            val transfer = async<Unit>(Dispatchers.IO, start = CoroutineStart.LAZY) {
                if (library.downloaded(item.book.key, item.chapter.id) == null) {
                    library.installDownload(item.book, item.volumeId, item.chapter, read(item.book, item.chapter), item.order)
                }
            }
            active = item.key to transfer
            mutableEntries.value += item.key to running
            running to transfer
        } ?: return@supervisorScope false
        val (item, transfer) = started
        try {
            onChapter(item)
            transfer.start()
            val failure = try {
                transfer.await()
                null
            } catch (cancel: CancellationException) {
                // Pause/remove cancels this chapter only. A stopped worker must leave the intent queued.
                currentCoroutineContext().ensureActive()
                return@supervisorScope true
            } catch (failure: Exception) {
                failure
            }
            writer.withLock {
                if (mutableEntries.value[item.key]?.status == NovelDownloadStatus.DOWNLOADING) {
                    val next = if (failure == null) mutableEntries.value - item.key
                    else mutableEntries.value + (item.key to item.copy(status = NovelDownloadStatus.FAILED,
                        error = failure.novelMessage("章节下载失败")))
                    persist(next)
                }
            }
        } finally {
            withContext(NonCancellable) {
                transfer.cancelAndJoin()
                writer.withLock {
                    val current = mutableEntries.value[item.key]
                    if (current?.status == NovelDownloadStatus.DOWNLOADING) {
                        mutableEntries.value += item.key to current.copy(status = NovelDownloadStatus.QUEUED, error = null)
                    }
                    active = null
                }
            }
        }
        true
    }

    private fun action(operation: suspend () -> Unit) {
        actions.trySend(operation)
    }

    private fun requestExecution(recover: Boolean = false) {
        when (platformKind) {
            PlatformKind.DESKTOP -> windowsWake.trySend(Unit)
            PlatformKind.ANDROID -> scope.launch(Dispatchers.IO) {
                try {
                    scheduleNovelDownloadExecution(context, recover)
                    if (mutableNotice.value == SCHEDULE_FAILED) mutableNotice.value = null
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    if (hasPendingWork()) mutableNotice.value = SCHEDULE_FAILED
                }
            }
            else -> Unit
        }
    }

    private fun load(): Map<NovelChapterKey, NovelDownloadJob> {
        val path = file.baseFile
        val legacy = StorageFile(path.path + ".bak")
        if (!path.exists() && !legacy.exists()) return emptyMap()
        val length = if (legacy.exists()) legacy.length() else path.length()
        require(length in 1L..MAX_BYTES) { "小说下载队列大小异常，原文件已保留。" }
        val root = file.openRead().use { JSONObject(it.bufferedReader().readText()) }
        require(root.getInt("format") == FORMAT) { "小说下载队列版本不支持，原文件已保留。" }
        val jobs = root.getJSONArray("jobs")
        require(jobs.length() <= MAX_JOBS) { "小说下载任务过多，原文件已保留。" }
        val entries = LinkedHashMap<NovelChapterKey, NovelDownloadJob>()
        for (index in 0 until jobs.length()) {
            val item = decode(jobs.getJSONObject(index))
            require(entries.put(item.key, item) == null) { "小说下载队列包含重复章节，原文件已保留。" }
        }
        return entries
    }

    private fun persist(next: Map<NovelChapterKey, NovelDownloadJob>) {
        require(next.size <= MAX_JOBS) { "小说下载任务已达上限，请先处理现有任务。" }
        val bytes = JSONObject().put("format", FORMAT).put("jobs", JSONArray(next.values.map(::encode)))
            .toString().encodeToByteArray()
        require(bytes.size.toLong() <= MAX_BYTES) { "小说下载队列数据太大。" }
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
        mutableEntries.value = next
        if (mutableNotice.value != SCHEDULE_FAILED) mutableNotice.value = null
    }

    private fun encode(item: NovelDownloadJob): JSONObject {
        val book = item.book
        return JSONObject()
            .put("book", JSONObject().put("source", book.sourceId).put("id", book.id).put("title", book.title)
                .put("author", book.author).put("cover", book.cover).put("summary", book.summary)
                .put("url", book.url).put("latest", book.latest).put("updated", book.updated)
                .put("remoteUuid", book.remoteUuid))
            .put("volume", item.volumeId).put("chapter", item.chapter.id).put("title", item.chapter.title)
            .put("locator", item.chapter.locator)
            .put("order", item.order?.encode())
            .put("status", if (item.isActive) NovelDownloadStatus.QUEUED.name else item.status.name)
            .put("error", if (item.status == NovelDownloadStatus.FAILED) "章节下载失败，请重试。" else "")
    }

    private fun decode(row: JSONObject): NovelDownloadJob {
        val book = row.getJSONObject("book")
        val source = book.getString("source")
        val id = book.getString("id")
        val chapter = row.getString("chapter")
        require(source.isNotBlank() && source != "local_novel" && id.isNotBlank() && chapter.isNotBlank()) {
            "小说下载任务身份无效，原文件已保留。"
        }
        val status = NovelDownloadStatus.valueOf(row.getString("status"))
        return NovelDownloadJob(
            NovelBook(source, id, book.getString("title"), book.optString("author"), queueUrl(book.optString("cover")),
                book.optString("summary"), queueUrl(book.optString("url")), book.optString("latest"),
                book.optString("updated"), book.optString("remoteUuid")),
            row.getString("volume"),
            NovelChapter(chapter, row.getString("title"), row.getString("locator")),
            if (status == NovelDownloadStatus.DOWNLOADING) NovelDownloadStatus.QUEUED else status,
            row.optString("error").takeIf { status == NovelDownloadStatus.FAILED && it.isNotBlank() },
            NovelOfflineOrder.decode(row.optJSONObject("order")),
        )
    }

    private fun queueUrl(value: String): String =
        value.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
            ?.toString()?.substringBefore('?')?.substringBefore('#').orEmpty()

    private companion object {
        const val FORMAT = 1
        const val MAX_JOBS = 4000
        const val MAX_BYTES = 16L * 1024 * 1024
        const val SCHEDULE_FAILED = "系统暂未安排小说后台下载，队列已保存，可点继续重试。"
    }
}
