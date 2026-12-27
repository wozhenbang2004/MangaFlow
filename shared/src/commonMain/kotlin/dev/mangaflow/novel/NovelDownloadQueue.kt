package dev.mangaflow.novel

import dev.mangaflow.experience.ExperienceAdmissionDeferred
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.monotonicTimeMillis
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
    val issue: NovelTransferIssue? = null,
    val order: NovelOfflineOrder? = null,
    // One live intent can move from queued to downloading while a menu is open.
    // A later enqueue/retry of the same chapter must not inherit that menu's actions.
    val intent: Any = Any(),
    // Ephemeral. Never write route, account or request details to the queue.
    val version: NovelSourceVersion? = null,
    val waiting: String? = null,
    val retryAt: Long? = null,
) {
    val key = NovelChapterKey(book.key, volumeId, chapter.id)
    val error get() = issue?.label
    val stage = if (status == NovelDownloadStatus.DOWNLOADING) MutableStateFlow("正在检查本机副本") else null
    val isActive get() = status == NovelDownloadStatus.QUEUED || status == NovelDownloadStatus.DOWNLOADING
    fun retryable(now: Long) = status == NovelDownloadStatus.FAILED && issue != NovelTransferIssue.CONFLICT &&
        (retryAt == null || now >= retryAt)
}

internal expect suspend fun scheduleNovelDownloadExecution(context: PlatformContext, recover: Boolean)

/** One writer owns the durable intent. Only a committed NovelLibraryStore archive counts as complete. */
internal class NovelDownloadQueue(
    private val context: PlatformContext,
    private val scope: CoroutineScope,
    private val library: NovelLibraryStore,
    private val version: (String) -> NovelSourceVersion,
    private val read: suspend (NovelBook, NovelChapter, String) -> NovelDocument,
) {
    private val file = StorageAtomicFile(StorageFile(context.filesDir, "novel-download-queue.json"))
    private val writer = Mutex()
    private val drain = Mutex()
    private val ready = CompletableDeferred<Unit>()
    private val readable = MutableStateFlow(false)
    private val actions = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val windowsWake = Channel<Unit>(Channel.CONFLATED)
    private val mutableEntries = MutableStateFlow<Map<NovelChapterKey, NovelDownloadJob>>(emptyMap())
    val entries = mutableEntries.asStateFlow()
    private val mutableLoading = MutableStateFlow(true)
    val loading = mutableLoading.asStateFlow()
    private val mutableNotice = MutableStateFlow<String?>(null)
    val notice = mutableNotice.asStateFlow()
    private var active: Pair<NovelChapterKey, Job>? = null

    private suspend fun awaitReady(): Boolean {
        ready.await()
        return readable.value
    }

    // Only the action consumer may reopen an unavailable file. Never clear a
    // broken queue or allow new jobs to overwrite an unreadable older queue.
    private suspend fun restore(recover: Boolean) {
        if (readable.value) return
        mutableLoading.value = true
        try {
            library.awaitRestoreReady()
            val saved = load()
            val remaining = saved.toMutableMap()
            for (item in saved.values) {
                currentCoroutineContext().ensureActive()
                try {
                    if (library.alreadyDownloaded(item.book, item.volumeId, item.chapter)) remaining.remove(item.key)
                } catch (_: NovelDownloadConflict) {
                    remaining[item.key] = item.copy(status = NovelDownloadStatus.FAILED, issue = NovelTransferIssue.CONFLICT)
                }
            }
            val versions = mutableMapOf<String, NovelSourceVersion>()
            val restored = remaining.mapValues { (_, item) ->
                val source = item.book.sourceId
                if (item.isActive) item.copy(version = versions.getOrPut(source) { version(source) }) else item
            }
            if (remaining != saved) persist(restored) else mutableEntries.value = restored
            mutableNotice.value = null
            readable.value = true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            mutableNotice.value = QUEUE_UNAVAILABLE
        } finally {
            mutableLoading.value = false
        }
        if (readable.value && entries.value.values.any(NovelDownloadJob::isActive)) requestExecution(recover)
    }

    init {
        scope.launch(Dispatchers.IO) {
            try {
                restore(recover = true)
                ready.complete(Unit)
            } catch (cancel: CancellationException) {
                ready.cancel(cancel)
                throw cancel
            }
            for (action in actions) {
                try {
                    action()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    mutableNotice.value = when (failure) {
                        is IllegalArgumentException -> failure.novelMessage("无法保存小说下载队列。")
                        else -> "队列未能保存，请检查可用空间后重新操作。"
                    }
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
    ) = action(setOf(book.sourceId)) { versions ->
        if (book.sourceId == "local_novel") return@action
        val sourceVersion = versions.getValue(book.sourceId)
        val directoryRows = directory?.takeIf { it.id == volumeId }?.chapters?.directoryChapters()
        val rows = directoryRows?.associateBy(NovelChapter::id)
        var conflicts = 0
        val eligible = chapters.directoryChapters().filter { chapter ->
            val found = rows?.get(chapter.id)
            val key = NovelChapterKey(book.key, volumeId, chapter.id)
            val queued = mutableEntries.value[key]
            when {
                chapter.locked -> false
                chapter.ambiguous || !rows.isNullOrEmpty() && found != chapter ||
                    !chapter.storableAddress() || queued != null &&
                    (!queued.book.sameReadingEdition(book) || queued.chapter.locator != chapter.locator) -> {
                    conflicts++
                    false
                }
                queued != null -> false
                else -> try {
                    !library.alreadyDownloaded(book, volumeId, chapter)
                } catch (_: NovelDownloadConflict) {
                    conflicts++
                    false
                }
            }
        }
        val order = if (volumeIndex >= 0 && directory != null && directoryRows != null)
            directoryRows.withIndex().associate { (index, row) ->
                row.id to NovelOfflineOrder(volumeIndex, index, directory.title)
            }
        else emptyMap()
        val changed = writer.withLock {
            val before = mutableEntries.value
            val after = before.toMutableMap()
            val identity = queuedBook(book)
            eligible.forEach { chapter ->
                val item = NovelDownloadJob(identity, volumeId, chapter, order = order[chapter.id], version = sourceVersion)
                if (item.key !in after) after[item.key] = item
            }
            if (after == before) false else {
                persist(after)
                true
            }
        }
        if (conflicts > 0) mutableNotice.value = "已跳过 $conflicts 章地址不明或同号的记录，原件已保留。"
        if (changed) requestExecution()
    }

    private fun queuedBook(book: NovelBook) = book.copy(cover = queueUrl(book.cover), url = queueUrl(book.url))

    private fun NovelChapter.storableAddress() =
        id.isNotBlank() && locator.isNotBlank() && '?' !in locator && '#' !in locator

    // A replacement is published by installDownload only after its text and images
    // have been saved. Never remove the last copy just to retry an interrupted repair.
    fun repair(targets: List<NovelDownload>) = action(targets.mapTo(mutableSetOf()) { it.book.sourceId }) { versions ->
        val changed = writer.withLock {
            val damaged = library.state.value.damaged
            val before = mutableEntries.value
            val after = before.toMutableMap()
            for (entry in targets) {
                if (entry !in damaged || entry.book.sourceId == "local_novel" || entry.chapter.locked ||
                    entry.chapter.ambiguous || !entry.chapter.storableAddress()) continue
                val source = entry.book.sourceId
                val item = NovelDownloadJob(queuedBook(entry.book), entry.volumeId, entry.chapter, order = entry.order,
                    version = versions.getValue(source))
                if (item.key !in after) after[item.key] = item
            }
            if (after.size == before.size) return@withLock false
            persist(after)
            true
        }
        if (changed) requestExecution()
    }

    suspend fun removeArchives(removal: NovelOfflineRemoval) = withContext(Dispatchers.IO) {
        check(awaitReady()) { "下载队列暂不可用，离线文件已保留。" }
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
    fun change(command: NovelDownloadCommand, targets: List<NovelDownloadJob>) = action(
        if (command == NovelDownloadCommand.RESUME || command == NovelDownloadCommand.RETRY)
            targets.mapTo(mutableSetOf()) { it.book.sourceId } else emptySet(),
    ) { versions ->
        val changed = writer.withLock {
            val previous = mutableEntries.value
            val next = previous.toMutableMap()
            for (shown in targets) {
                val current = previous[shown.key] ?: continue
                if (current.intent !== shown.intent) continue
                when (command) {
                    NovelDownloadCommand.PAUSE -> if (current.isActive && shown.isActive) {
                        next[shown.key] = current.copy(status = NovelDownloadStatus.PAUSED, issue = null, waiting = null)
                    }
                    NovelDownloadCommand.RESUME, NovelDownloadCommand.RETRY -> {
                        val expected = if (command == NovelDownloadCommand.RETRY) NovelDownloadStatus.FAILED
                            else NovelDownloadStatus.PAUSED
                        if (current.status == expected && shown.status == expected &&
                            (command == NovelDownloadCommand.RESUME || current.retryable(monotonicTimeMillis()))) {
                            val source = current.book.sourceId
                            next[shown.key] = current.copy(status = NovelDownloadStatus.QUEUED, issue = null, intent = Any(),
                                waiting = null, version = versions.getValue(source), retryAt = null)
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

    fun retrySchedule() {
        actions.trySend {
            if (!readable.value) restore(recover = false)
            else if (hasPendingWork() && mutableNotice.compareAndSet(SCHEDULE_FAILED, null)) requestExecution()
        }
    }

    suspend fun hasPendingWork(): Boolean = awaitReady() && entries.value.values.any(NovelDownloadJob::isActive)

    /** Android gives this drain a foreground execution lease. Windows owns one process-local drain. */
    suspend fun runPending(onChapter: suspend (NovelDownloadJob) -> Unit = {}) {
        if (!awaitReady()) return
        drain.withLock {
            mutableNotice.compareAndSet(SCHEDULE_FAILED, null)
            val experience = ExperiencePolicyStore.get(context)
            val release = experience.startObserving()
            try {
                while (runNext(experience, onChapter)) currentCoroutineContext().ensureActive()
            } finally {
                release()
            }
        }
    }

    private suspend fun runNext(
        experience: ExperiencePolicyStore, onChapter: suspend (NovelDownloadJob) -> Unit,
    ): Boolean = supervisorScope {
        var published = false
        var previous = emptyMap<NovelChapterKey, NovelDownloadJob>()
        val started = writer.withLock {
            // A throttled provider must not block another provider's queued book.
            val delays = mutableMapOf<String, Long>()
            var earliest: NovelDownloadJob? = null
            var shortest = Long.MAX_VALUE
            for (candidate in mutableEntries.value.values) {
                if (candidate.status != NovelDownloadStatus.QUEUED) continue
                val source = candidate.book.sourceId
                val wait = delays.getOrPut(source) { experience.sourceCooldownRemainingMillis(novelRouteId(source)) }
                if (wait < shortest) {
                    earliest = candidate
                    shortest = wait
                }
                if (wait == 0L) break
            }
            val item = earliest ?: return@withLock null
            val running = item.copy(status = NovelDownloadStatus.DOWNLOADING, issue = null, waiting = null,
                version = item.version ?: version(item.book.sourceId))
            val request = NovelChapterTransfer(running, experience, version)
            val transfer = async<Unit>(Dispatchers.IO, start = CoroutineStart.LAZY) {
                if (!library.alreadyDownloaded(running.book, running.volumeId, running.chapter)) {
                    val document = request.body { read(running.book, running.chapter, running.volumeId) }
                    library.installDownload(running.book, running.volumeId, running.chapter, document,
                        running.order, request::image, request::checkVersion) { commit ->
                        writer.withLock {
                            currentCoroutineContext().ensureActive()
                            if (mutableEntries.value[running.key] !== running) throw CancellationException()
                            commit()
                            published = true
                        }
                    }
                } else {
                    writer.withLock { published = true }
                }
            }
            active = item.key to transfer
            previous = mutableEntries.value
            mutableEntries.value += item.key to running
            Triple(running, transfer, request)
        } ?: return@supervisorScope false
        val (item, transfer, request) = started
        try {
            onChapter(item)
            transfer.start()
            val failure = try {
                transfer.await()
                null
            } catch (cancel: CancellationException) {
                // The cancelled worker must leave its intent queued. Pause and removal
                // already replaced the row. A timeout inside the source, however, must
                // fail just this row instead of endlessly requeuing it ahead of the rest.
                currentCoroutineContext().ensureActive()
                cancel
            } catch (failure: Exception) {
                failure
            }
            writer.withLock {
                currentCoroutineContext().ensureActive()
                if (mutableEntries.value[item.key] === item) {
                    if (failure is ExperienceAdmissionDeferred) {
                        // WorkManager backs off and reacquires the execution lease.
                        // The durable status has remained QUEUED throughout.
                        mutableEntries.value += item.key to item.copy(status = NovelDownloadStatus.QUEUED,
                            waiting = failure.wait.reason.novelWaitLabel())
                        throw failure
                    }
                    val next = mutableEntries.value.toMutableMap()
                    if (failure == null) next.remove(item.key)
                    else {
                        val retryAt = failure.novelRetryAt()
                        next[item.key] = item.copy(status = NovelDownloadStatus.FAILED,
                            issue = request.issue(failure), retryAt = retryAt)
                        val hold = request.holdReason(failure)
                        // Only the exact still-queued siblings of this operation may be held.
                        // A new retry, a pause and a different source version each take priority.
                        if (hold != null) for ((key, job) in previous) {
                            if (job.book.sourceId == item.book.sourceId && job.version == item.version &&
                                job.status == NovelDownloadStatus.QUEUED && next[key] === job)
                                next[key] = job.copy(status = NovelDownloadStatus.FAILED, issue = hold,
                                    waiting = null, retryAt = retryAt)
                        }
                    }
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
                        mutableEntries.value += item.key to item.copy(status = NovelDownloadStatus.QUEUED)
                    } else if (published && current?.status == NovelDownloadStatus.PAUSED && current.intent === item.intent) {
                        // An atomic archive publish can win a simultaneous pause. Retire that
                        // intent only, leaving a cancelled or later requeued chapter alone.
                        persist(mutableEntries.value - item.key)
                    }
                }
            }
        }
        true
    }

    private fun action(sources: Set<String>, operation: suspend (Map<String, NovelSourceVersion>) -> Unit) {
        // Snapshot when the user acts, not after a slow repair or file write ahead
        // of this action. Pausing and removing must remain possible after logout.
        val captured = sources.associateWith(version)
        actions.trySend {
            if (readable.value) {
                if (captured.any { (id, expected) -> version(id) != expected })
                    mutableNotice.value = "账号或线路已变化，未启动新下载，请核对后重试。"
                else operation(captured)
            }
        }
    }

    private fun requestExecution(recover: Boolean = false) {
        when (platformKind) {
            PlatformKind.DESKTOP -> windowsWake.trySend(Unit)
            PlatformKind.ANDROID -> scope.launch(Dispatchers.IO) {
                try {
                    scheduleNovelDownloadExecution(context, recover)
                    mutableNotice.compareAndSet(SCHEDULE_FAILED, null)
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
        val length = (if (legacy.exists()) legacy else path).localFileSize() ?: 0L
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
            .put("error", item.error.orEmpty()).apply { item.issue?.let { put("reason", it.name) } }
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
        val target = NovelChapter(chapter, row.getString("title"), row.getString("locator"))
        require(target.storableAddress()) { "小说下载地址异常，原文件已保留。" }
        val reason = row.optString("reason")
        return NovelDownloadJob(
            NovelBook(source, id, book.getString("title"), book.optString("author"), queueUrl(book.optString("cover")),
                book.optString("summary"), queueUrl(book.optString("url")), book.optString("latest"),
                book.optString("updated"), book.optString("remoteUuid")),
            row.getString("volume"),
            target,
            if (status == NovelDownloadStatus.DOWNLOADING) NovelDownloadStatus.QUEUED else status,
            if (status == NovelDownloadStatus.FAILED) NovelTransferIssue.entries.firstOrNull { it.name == reason }
                ?: NovelTransferIssue.FAILED else null,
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
        const val QUEUE_UNAVAILABLE = "下载队列暂时不可用，原文件已保留。"
    }
}
