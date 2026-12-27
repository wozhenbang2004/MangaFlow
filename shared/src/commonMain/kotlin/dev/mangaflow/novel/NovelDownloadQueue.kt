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

internal enum class NovelDownloadStatus { QUEUED, DOWNLOADING, PAUSED, FAILED }

internal enum class NovelDownloadCommand { PAUSE, RESUME, RETRY, REMOVE }

internal typealias NovelDownloadAction = (NovelDownloadCommand, List<NovelDownloadJob>) -> Unit

internal data class NovelDownloadJob(
    val book: NovelBook,
    val volumeId: String,
    val chapter: NovelChapter,
    val status: NovelDownloadStatus = NovelDownloadStatus.QUEUED,
    val error: String? = null,
    val order: NovelOfflineOrder? = null,
    // One live intent can move from queued to downloading while a menu is open.
    // A later enqueue/retry of the same chapter must not inherit that menu's actions.
    val intent: Any = Any(),
) {
    val key = NovelChapterKey(book.key, volumeId, chapter.id)
    val isActive get() = status == NovelDownloadStatus.QUEUED || status == NovelDownloadStatus.DOWNLOADING
}

internal expect suspend fun scheduleNovelDownloadExecution(context: PlatformContext, recover: Boolean)

/** One writer owns the durable intent. Only a committed NovelLibraryStore archive counts as complete. */
internal class NovelDownloadQueue(
    private val context: PlatformContext,
    private val scope: CoroutineScope,
    private val library: NovelLibraryStore,
    private val read: suspend (NovelBook, NovelChapter, String) -> NovelDocument,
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
                val completed = library.state.value.downloads.mapTo(mutableSetOf()) { it.downloadKey }
                val remaining = saved.filterValues { item ->
                    item.key !in completed || library.downloaded(item.key) == null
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
                        if (hasPendingWork()) mutableNotice.value = SCHEDULE_FAILED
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
        val registered = library.state.value.downloads.asSequence().filter { it.book.key == book.key && it.volumeId == volumeId }
            .mapTo(mutableSetOf()) { it.chapter.id }
        val eligible = chapters.distinctBy(NovelChapter::id).filter { chapter ->
            !chapter.locked && (chapter.id !in registered || library.downloaded(NovelChapterKey(book.key, volumeId, chapter.id)) == null)
        }
        val order = if (volumeIndex >= 0 && directory != null && directory.id == volumeId)
            directory.chapters.withIndex().associate { (index, row) ->
                row.id to NovelOfflineOrder(volumeIndex, index, directory.title)
            }
        else emptyMap()
        val changed = writer.withLock {
            val before = mutableEntries.value
            val after = before.toMutableMap()
            val identity = queuedBook(book)
            eligible.forEach { chapter ->
                val item = queuedChapter(identity, volumeId, chapter, order[chapter.id])
                if (item.key !in after) after[item.key] = item
            }
            if (after == before) false else {
                persist(after)
                true
            }
        }
        if (changed) requestExecution()
    }

    private fun queuedBook(book: NovelBook) = book.copy(cover = queueUrl(book.cover), url = queueUrl(book.url))

    private fun queuedChapter(book: NovelBook, volumeId: String, chapter: NovelChapter, order: NovelOfflineOrder?): NovelDownloadJob {
        val locator = chapter.locator.substringBefore('?').substringBefore('#').ifBlank { chapter.id }
        return NovelDownloadJob(book, volumeId, chapter.copy(locator = locator), order = order)
    }

    // A replacement is published by installDownload only after its text and images
    // have been saved. Never remove the last copy just to retry an interrupted repair.
    fun repair(targets: List<NovelDownload>) = action {
        val changed = writer.withLock {
            val damaged = library.state.value.damaged
            val before = mutableEntries.value
            val after = before.toMutableMap()
            for (entry in targets) {
                if (entry !in damaged || entry.book.sourceId == "local_novel" || entry.chapter.locked) continue
                val item = queuedChapter(queuedBook(entry.book), entry.volumeId, entry.chapter, entry.order)
                if (item.key !in after) after[item.key] = item
            }
            if (after.size == before.size) return@withLock false
            persist(after)
            true
        }
        if (changed) requestExecution()
    }

    suspend fun removeArchives(removal: NovelOfflineRemoval) = withContext(Dispatchers.IO) {
        check(ready.await()) { "下载队列暂不可用，离线文件已保留。" }
        val folders = writer.withLock {
            val tasks = mutableEntries.value
            check(removal.entries.none {
                val key = it.downloadKey
                key in tasks || active?.first == key
            }) { "有章节正在处理，请稍后重新选择。" }
            library.detachDownloads(removal)
        }
        // The index is already durable. Retiring immutable generations cannot
        // affect later downloads, so release both writers before deleting files.
        withContext(NonCancellable) {
            val failures = folders.count { !it.retireNovelGeneration() }
            check(failures == 0) { "记录已移除，仍有 $failures 章的文件待清理，重启后将再试。" }
        }
    }

    /** A filtered batch is one durable write and at most one worker request. */
    fun change(command: NovelDownloadCommand, targets: List<NovelDownloadJob>) = action {
        val changed = writer.withLock {
            val previous = mutableEntries.value
            val next = previous.toMutableMap()
            for (shown in targets) {
                val current = previous[shown.key] ?: continue
                if (current.intent !== shown.intent) continue
                when (command) {
                    NovelDownloadCommand.PAUSE -> if (current.isActive && shown.isActive) {
                        next[shown.key] = current.copy(status = NovelDownloadStatus.PAUSED, error = null)
                    }
                    NovelDownloadCommand.RESUME, NovelDownloadCommand.RETRY -> {
                        val expected = if (command == NovelDownloadCommand.RETRY) NovelDownloadStatus.FAILED
                            else NovelDownloadStatus.PAUSED
                        if (current.status == expected && shown.status == expected) {
                            next[shown.key] = current.copy(status = NovelDownloadStatus.QUEUED, error = null, intent = Any())
                        }
                    }
                    NovelDownloadCommand.REMOVE -> {
                        if (current.status == shown.status || current.isActive && shown.isActive) next.remove(shown.key)
                    }
                }
            }
            if (next == previous) return@withLock false
            persist(next)
            active?.let { (key, transfer) ->
                if (previous[key]?.isActive == true && next[key]?.isActive != true) transfer.cancel()
            }
            true
        }
        if (changed && (command == NovelDownloadCommand.RESUME || command == NovelDownloadCommand.RETRY)) {
            requestExecution()
        }
    }

    fun retrySchedule() = action {
        if (hasPendingWork() && mutableNotice.compareAndSet(SCHEDULE_FAILED, null)) requestExecution()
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
                if (library.downloaded(item.key) == null) {
                    library.installDownload(item.book, item.volumeId, item.chapter, read(item.book, item.chapter, item.volumeId), item.order)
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
            } catch (_: CancellationException) {
                // The cancelled worker must leave its intent queued. Pause and removal
                // already replaced the row. A timeout inside the source, however, must
                // fail just this row instead of endlessly requeuing it ahead of the rest.
                currentCoroutineContext().ensureActive()
                IllegalStateException("本章下载中断，请重试。")
            } catch (failure: Exception) {
                failure
            }
            writer.withLock {
                if (mutableEntries.value[item.key] === item) {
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
                    active = null
                    if (current === item) {
                        mutableEntries.value += item.key to item.copy(status = NovelDownloadStatus.QUEUED, error = null)
                    } else if (current?.status == NovelDownloadStatus.PAUSED && current.intent === item.intent &&
                        library.downloaded(item.key) != null) {
                        // An atomic archive publish can win a simultaneous pause. Retire that
                        // intent only, leaving a cancelled or later requeued chapter alone.
                        persist(mutableEntries.value - item.key)
                    }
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
        require(root.getInt("format") in LEGACY_FORMAT..VOLUME_FORMAT) { "小说下载队列版本不支持，原文件已保留。" }
        val jobs = root.getJSONArray("jobs")
        require(jobs.length() <= MAX_JOBS) { "小说下载任务过多，原文件已保留。" }
        val entries = LinkedHashMap<NovelChapterKey, NovelDownloadJob>()
        for (index in 0 until jobs.length()) {
            val item = decode(jobs.getJSONObject(index))
            require(entries.put(item.key, item) == null) { "小说下载队列包含重复章节，原文件已保留。" }
        }
        return entries
    }

    // V1 clients drop a queued job if they find the same chapter ID in any volume.
    // Keep ordinary queues readable there. On a collision, make old clients preserve
    // the file (their unsupported-version path) until a volume-aware client resumes it.
    private fun queueFormat(keys: Set<NovelChapterKey>): Int {
        if (keys.isEmpty()) return LEGACY_FORMAT
        val volumes = mutableMapOf<NovelBookKey, MutableMap<String, String>>()
        for (key in keys) {
            val chapters = volumes.getOrPut(key.book) { mutableMapOf() }
            if (chapters.put(key.chapterId, key.volumeId) != null) return VOLUME_FORMAT
        }
        fun conflicts(entry: NovelDownload): Boolean {
            val queued = volumes[entry.book.key]?.get(entry.chapter.id) ?: return false
            return queued != entry.volumeId
        }
        val snapshot = library.state.value
        return if (snapshot.downloads.any(::conflicts) || snapshot.damaged.any(::conflicts)) VOLUME_FORMAT
            else LEGACY_FORMAT
    }

    private fun persist(next: Map<NovelChapterKey, NovelDownloadJob>) {
        require(next.size <= MAX_JOBS) { "小说下载任务已达上限，请先处理现有任务。" }
        val bytes = JSONObject().put("format", queueFormat(next.keys)).put("jobs", JSONArray(next.values.map(::encode)))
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
        if (mutableNotice.value != SCHEDULE_FAILED || next.values.none(NovelDownloadJob::isActive)) mutableNotice.value = null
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

    companion object {
        private const val LEGACY_FORMAT = 1
        private const val VOLUME_FORMAT = 2
        private const val MAX_JOBS = 4000
        private const val MAX_BYTES = 16L * 1024 * 1024
        const val SCHEDULE_FAILED = "下载暂未启动，队列已保存。"
    }
}
