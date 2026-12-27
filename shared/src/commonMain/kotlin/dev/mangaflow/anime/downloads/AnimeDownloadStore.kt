package dev.mangaflow.anime.downloads

import dev.mangaflow.anime.cloud.CloudFile
import dev.mangaflow.anime.cloud.CLOUD_SOURCE
import dev.mangaflow.anime.cloud.CLOUD_SHARE_SOURCE
import dev.mangaflow.anime.cloud.CloudMedia
import dev.mangaflow.anime.cloud.driveAccounts
import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.AnimeDocumentCodec
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimePlaybackAsset
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.player.AnimeLocalMedia
import dev.mangaflow.anime.player.AnimeLocalMediaLease
import dev.mangaflow.anime.player.AnimeLocalResource
import dev.mangaflow.anime.player.playbackIdentity
import dev.mangaflow.anime.player.readablePlayerError
import dev.mangaflow.anime.sources.isRetiredAnimeSource
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadProxyEndpoint
import dev.mangaflow.net.DownloadProxyType
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.checked
import dev.mangaflow.net.readRelayBinding
import dev.mangaflow.net.writeRelayBinding
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.storage.StorageAtomicFile
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.StorageLock
import dev.mangaflow.platform.storage.applicationContext
import dev.mangaflow.platform.storage.deleteSecret
import dev.mangaflow.platform.storage.filesDir
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.storage.writeSecret
import kotlinx.atomicfu.locks.synchronized
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.FileSystem
import okio.SYSTEM

/** Local declaration checks only. Transfer still validates the returned media and its manifest. */
internal fun checkAnimeDownloadInput(asset: AnimePlaybackAsset, checkContainer: (String) -> Unit = {}) {
    checkedAnimeDownloadUrl(asset.url)
    require(asset.expiresAt?.let { it > wallTimeMillis() } != false) { "下载地址已过期，请重新解析同一来源的这集" }
    require(asset.subtitles.isEmpty()) { "当前离线保存尚不支持外挂字幕，请选择内嵌字幕的线路" }
    asset.mimeType?.let(checkContainer)
    require(!asset.url.substringBefore('?').endsWith(".mpd", true) && asset.mimeType != "application/dash+xml") {
        "当前离线保存支持视频文件和静态 HLS，DASH 线路请更换来源后下载"
    }
}

/**
 * Application-owned explicit offline work. Android's scheduled worker may restore pending intent.
 * Downloads never share the disposable player cache or the watch-progress document.
 */
class AnimeDownloadStore(context: PlatformContext, applicationScope: CoroutineScope) {
    val capabilities = AnimeDownloadCapabilities(videoContainers = animeOfflineVideoContainers(),
        systemBackgroundExecution = animeSystemDownloadExecution(),
        processBackgroundExecution = animeProcessDownloadExecution())
    private val context = context.applicationContext
    private val root = StorageFile(this.context.filesDir, "anime-downloads")
    private val scope = CoroutineScope(applicationScope.coroutineContext +
        SupervisorJob(applicationScope.coroutineContext[Job]) + Dispatchers.IO)
    private val lock = StorageLock()
    private val ready = CompletableDeferred<Unit>()
    private val actions = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val records = linkedMapOf<String, Record>()
    private var displayOrder: List<String>? = null
    private val readers = mutableMapOf<String, Int>()
    private val readerIds = MutableStateFlow<Set<String>>(emptySet())
    internal val leased = readerIds.asStateFlow()
    // A derivative can be playing without a native reader on the original. Publish
    // both ends of a handoff in a single update, without taking a disk lock on Main.
    private val playerIds = MutableStateFlow<Set<String>>(emptySet())
    internal val protectedPlayback = playerIds.asStateFlow()

    internal fun protectPlayback(activeId: String?, openingId: String? = null) {
        playerIds.value = setOfNotNull(activeId, openingId)
    }

    private fun inUse(id: String) = id in playerIds.value || (readers[id] ?: 0) > 0
    private val mutableState = MutableStateFlow(AnimeDownloadsState())
    val state: StateFlow<AnimeDownloadsState> = mutableState.asStateFlow()
    // An active transfer never changes the identity of another episode. Players
    // and detail pages only observe completed originals, not byte-counter ticks.
    private val mutablePlayable = MutableStateFlow<List<AnimeDownloadEntry>>(emptyList())
    internal val playable = mutablePlayable.asStateFlow()
    private val foreground = atomic(false)
    private val playbackBusy = atomic(false)
    private var backgroundExecutions = 0
    private val downloadSettings by lazy { preferences(this.context, "anime_download_settings") }
    private var concurrentEpisodes = DEFAULT_ANIME_DOWNLOAD_PARALLELISM
    private var hlsSegmentsPerEpisode = DEFAULT_HLS_SEGMENTS_PER_EPISODE
    /** Shared by all episodes. Each media operation holds just one permit, never a parent episode. */
    private val mediaTransferSlots = Semaphore(ANIME_MEDIA_TRANSFER_LIMIT)
    private data class ActiveDownload(val generation: String, val job: Job)
    /** One writer per stable download ID, even while its superseded generation is closing. */
    private val activeDownloads = linkedMapOf<String, ActiveDownload>()

    /** Explicit originals and partial downloads are counted separately from disposable player caches. */
    suspend fun storageBytes(): Long {
        ready.await()
        return dev.mangaflow.storage.measureOfflineBytes(root)
    }

    internal suspend fun availableBytes(): Long = withContext(Dispatchers.IO) {
        ready.await()
        root.usableSpace
    }

    private data class Record(
        val entry: AnimeDownloadEntry,
        val generation: String,
        val requestIdentity: String,
        val desired: Boolean = false,
        val removed: Boolean = false,
        val resetRequired: Boolean = false,
        val entryName: String? = null,
        val resources: List<AnimeSavedResource> = emptyList(),
        val planIdentity: String? = null,
        // Transient read failures never rewrite the successful on-disk manifest. Keep the
        // exact receipt and generation in memory until a new attempt actually takes over.
        val originalForCheck: AnimeDownloadEntry? = null,
        // Omit unavailable sidecars from leases, never from the persisted receipt.
        val missingSubtitles: Set<String> = emptySet(),
    ) {
        // Reuse the published row until this record changes. Other writers can report
        // progress without copying metadata for all completed downloads.
        val published = if (missingSubtitles.isEmpty()) {
            entry.copy(taskGeneration = generation, canRecheck = originalForCheck != null)
        } else {
            val available = resources.sumOf { if (it.name in missingSubtitles) 0L else it.bytes }
            val count = resources.size - missingSubtitles.size
            entry.copy(taskGeneration = generation, missingSubtitleCount = missingSubtitles.size,
                downloadedBytes = available, totalBytes = available, completedFiles = count, totalFiles = count)
        }

        fun matches(expected: AnimeDownloadEntry?) = expected == null ||
            entry.id == expected.id && generation == expected.taskGeneration && entry.status == expected.status
    }

    private sealed interface PreparationOwner {
        data object LegacyAutomatic : PreparationOwner
        data class Explicit(val receipt: String, val completedGeneration: String?) : PreparationOwner
        data class Manual(val completedGeneration: String) : PreparationOwner
    }

    init {
        scope.launch {
            for (action in actions) {
                try { ready.await(); action() }
                catch (cancel: CancellationException) { throw cancel }
                catch (failure: Throwable) {
                    // A failed initialization already has its own persistent read status.
                    if (!ready.isCancelled) synchronized(lock) { publish(readablePlayerError(failure)) }
                }
            }
        }
        scope.launch {
            try {
                var settingsNotice: String? = null
                val restoredParallelism = try {
                    val saved = downloadSettings.getInt(CONCURRENT_EPISODES_KEY, DEFAULT_ANIME_DOWNLOAD_PARALLELISM)
                    if (saved in animeDownloadParallelismChoices) saved else {
                        settingsNotice = "下载并行设置无效，暂按单集下载。"
                        DEFAULT_ANIME_DOWNLOAD_PARALLELISM
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) {
                    settingsNotice = "下载并行设置暂不可读，仍可按单集下载。"
                    DEFAULT_ANIME_DOWNLOAD_PARALLELISM
                }
                fun hlsSettingsFallback(message: String): Int {
                    settingsNotice = listOfNotNull(settingsNotice, message).joinToString(" ")
                    return DEFAULT_HLS_SEGMENTS_PER_EPISODE
                }
                val restoredHlsSegments = try {
                    val saved = downloadSettings.getInt(HLS_SEGMENTS_KEY, DEFAULT_HLS_SEGMENTS_PER_EPISODE)
                    if (saved in animeHlsSegmentParallelismChoices) saved
                    else hlsSettingsFallback("HLS 分段设置无效，暂按单段下载。")
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { hlsSettingsFallback("HLS 分段设置暂不可读，仍可按单段下载。") }
                check(root.isDirectory || root.mkdirs()) { "无法创建动漫离线目录" }
                val folders = root.listFiles()
                var unreadable = false
                folders.orEmpty().filter { it.isDirectory && it.name.matches(ID) }.forEach { folder ->
                    currentCoroutineContext().ensureActive()
                    try {
                        val manifest = StorageFile(folder, "manifest.json")
                        // AtomicFile can restore a legacy backup on open. Apply the size cap
                        // to that exact file, even if the interrupted write left no base file.
                        val saved = StorageAtomicFile(manifest).openRead().use { input ->
                            decode(readAnimeManifest(manifest, MAX_MANIFEST_BYTES, "postAction", POST_ACTION_BYTES) {
                                input.bufferedReader().readText()
                            })
                        }
                        require(saved.entry.id == folder.name)
                        if (saved.removed) {
                            if (folder.deleteRecursively()) runCatching { deleteSecret(this@AnimeDownloadStore.context, secretKey(saved.entry.id)) }
                            return@forEach
                        }
                        val checked = if (saved.entry.status == AnimeDownloadStatus.COMPLETED) saved.checkedFiles() else null
                        val valid = checked != null
                        // Only online resumption is retired. Keep the original manifest, any
                        // partial bytes and ordinary validated local playback unchanged.
                        val retired = isRetiredAnimeSource(saved.entry.sourceId)
                        val pending = !retired && saved.desired && capabilities.systemBackgroundExecution &&
                            saved.entry.status in PENDING_STATUSES
                        val entry = saved.entry.copy(status = when {
                            valid -> AnimeDownloadStatus.COMPLETED
                            saved.entry.status == AnimeDownloadStatus.COMPLETED -> AnimeDownloadStatus.FAILED
                            saved.entry.status == AnimeDownloadStatus.FAILED -> AnimeDownloadStatus.FAILED
                            pending -> AnimeDownloadStatus.QUEUED
                            else -> AnimeDownloadStatus.PAUSED
                        }, completedGeneration = saved.generation.takeIf { valid },
                        postAction = if (valid) saved.entry.postAction else saved.entry.postAction.retainedForOriginalRetry(
                            saved.entry.status == AnimeDownloadStatus.COMPLETED),
                        error = when {
                            valid -> saved.entry.error
                            pending -> null
                            retired -> RETIRED_SOURCE_DOWNLOAD
                            saved.entry.status == AnimeDownloadStatus.COMPLETED -> "离线文件缺失或大小改变，接回存储后可重新检查，或重试下载。"
                            saved.entry.status in PENDING_STATUSES ->
                                "上次下载已暂停；点继续可恢复下载，来源不支持续传时会重新下载"
                            else -> saved.entry.error
                        })
                        val original = if (!valid && saved.entry.status == AnimeDownloadStatus.COMPLETED)
                            saved.entry.copy(completedGeneration = saved.generation) else null
                        synchronized(lock) {
                            records[entry.id] = (checked ?: saved).copy(entry = entry, desired = pending, originalForCheck = original)
                        }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { unreadable = true }
                }
                val readIssue = when {
                    folders == null -> AnimeDownloadReadIssue.Unavailable("本机离线目录暂不可读。")
                    unreadable -> AnimeDownloadReadIssue.Partial
                    else -> null
                }
                synchronized(lock) {
                    concurrentEpisodes = restoredParallelism
                    hlsSegmentsPerEpisode = restoredHlsSegments
                    publish(notice = settingsNotice, readIssue = readIssue)
                }
                ready.complete(Unit)
                if (hasPendingWork()) {
                    // Recover intent even if the process exited between saving it and scheduling the worker.
                    requestBackgroundExecution(recover = true)
                    action { synchronized(lock) { kick() } }
                }
            } catch (failure: Throwable) {
                synchronized(lock) {
                    val error = readablePlayerError(failure)
                    mutableState.value = if (ready.isCompleted) mutableState.value.copy(notice = error)
                    else mutableState.value.copy(loading = false, readIssue = AnimeDownloadReadIssue.Unavailable(error))
                }
                ready.completeExceptionally(failure)
            }
        }
    }

    /** Calling this is the user action; restoring metadata never starts network transfers. */
    suspend fun enqueue(subject: AnimeSubject, episode: AnimeEpisode, asset: AnimePlaybackAsset,
        sourceName: String = asset.sourceId, postAction: AnimeDownloadPostAction? = null): String =
        enqueueWithReceipt(subject, episode, asset, sourceName, postAction).id

    private fun downloadId(subject: AnimeSubject, episode: AnimeEpisode, asset: AnimePlaybackAsset): String =
        animeDigest(listOf(subject.id, episode.id, asset.sourceEpisodeId, asset.playbackIdentity())
            .joinToString("") { "${it.length}:$it" })

    internal suspend fun enqueueWithReceipt(subject: AnimeSubject, episode: AnimeEpisode, asset: AnimePlaybackAsset,
        sourceName: String = asset.sourceId, postAction: AnimeDownloadPostAction? = null): AnimeDownloadEnqueueResult = withContext(Dispatchers.IO) {
        check(!isRetiredAnimeSource(asset.sourceId)) { RETIRED_SOURCE_DOWNLOAD }
        ready.await()
        require(episode.subjectId == subject.id && asset.episodeId == episode.id &&
            (asset.subjectId.isBlank() || asset.subjectId == subject.id)) { "下载内容与当前番剧或剧集不匹配" }
        require(episode.id.isNotBlank() && episode.number.isFinite() && asset.sourceId.isNotBlank()) { "离线任务缺少有效身份" }
        AnimeDocumentCodec.subject(AnimeDocumentCodec.subject(subject))
        AnimeDocumentCodec.validateDetail(AnimeDetail(subject, listOf(episode)))
        checkAnimeDownloadInput(asset, ::requireSupportedFormat)
        val id = downloadId(subject, episode, asset)
        synchronized(lock) {
            val previous = records[id]
            check(previous?.removed != true) { "这份离线内容正在释放，稍后再下载" }
            check(previous == null || previous.entry.represents(episode)) {
                "同一资源的集数或类型已变化，请先核对原下载。"
            }
            val existing = previous?.takeIf { it.entry.status == AnimeDownloadStatus.COMPLETED ||
                it.originalForCheck != null }?.checkedFiles(inspectVideo = true)
            if (existing != null) {
                if (existing !== previous) {
                    records[id] = existing
                    publish()
                }
                return@synchronized AnimeDownloadEnqueueResult.AlreadySaved(id, existing.generation)
            }
            check(!inUse(id)) { "这集仍在播放或处理，请退出后再替换离线文件" }
            val folder = directory(id)
            check(folder.isDirectory || folder.mkdirs()) { "无法创建这集的离线目录" }
            // Platform keystore/keychain failure is visible; no plaintext fallback is permitted.
            writeSecret(this@AnimeDownloadStore.context, secretKey(id), encodeAsset(asset).toString())
            val now = wallTimeMillis()
            val fingerprint = requestIdentity(asset, asset.url)
            val changed = previous != null && previous.requestIdentity != fingerprint
            val retainedAction = postAction?.pendingAgain() ?: previous?.entry?.postAction.retainedForOriginalRetry(
                previous?.entry?.status == AnimeDownloadStatus.COMPLETED)
            val entry = AnimeDownloadEntry(id, subject, episode, asset.sourceId, sourceName, asset.sourceEpisodeId,
                asset.id, asset.edition, asset.sourceRevision, asset.sessionEpoch, AnimeDownloadStatus.QUEUED,
                downloadedBytes = if (changed || previous?.originalForCheck != null) 0 else previous?.entry?.downloadedBytes ?: 0L,
                totalBytes = if (changed) null else previous?.entry?.totalBytes,
                createdAt = previous?.entry?.createdAt ?: now, updatedAt = now,
                postAction = retainedAction)
            val record = Record(entry, randomUuid(), fingerprint, desired = true,
                resetRequired = changed || previous?.resetRequired == true,
                entryName = if (changed) null else previous?.entryName,
                planIdentity = if (changed) null else previous?.planIdentity)
            save(record); records[id] = record
            if (previous == null) displayOrder = null
            activeDownloads[id]?.job?.cancel()
            publish(null); requestBackgroundExecution(); kick()
            AnimeDownloadEnqueueResult.Queued(id)
        }
    }

    fun pause(id: String) = pause(id, null)

    internal fun pause(id: String, expected: AnimeDownloadEntry?) = action {
        synchronized(lock) {
            if (pauseLocked(id, expected)) publish()
        }
    }

    private fun pauseLocked(id: String, expected: AnimeDownloadEntry?): Boolean {
        val old = records[id]?.takeIf { !it.removed && it.entry.status in PENDING_STATUSES } ?: return false
        // Queue admission can promote a waiting episode before the pause reaches us.
        // It is still the same writer, but a failure or a new attempt must stay untouched.
        if (expected != null && (expected.id != id || old.generation != expected.taskGeneration ||
                expected.status !in PENDING_STATUSES)) return false
        val next = old.copy(generation = randomUuid(), desired = false,
            entry = old.entry.copy(status = AnimeDownloadStatus.PAUSED, error = null, updatedAt = wallTimeMillis()))
        save(next); records[id] = next
        activeDownloads[id]?.job?.cancel()
        return true
    }

    internal fun pauseShown(rows: List<AnimeDownloadEntry>) = action {
        var paused = 0
        var failures = 0
        for (row in rows) {
            try {
                if (synchronized(lock) { pauseLocked(row.id, row) }) paused++
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { failures++ }
        }
        synchronized(lock) {
            val skipped = rows.size - paused - failures
            if (failures == 0 && skipped == 0) publish()
            else publish(listOfNotNull("已暂停 $paused 集",
                "$failures 集未能保存暂停状态".takeIf { failures > 0 },
                "$skipped 集已变化，跳过".takeIf { skipped > 0 }).joinToString(" · "))
        }
    }

    fun resume(id: String) = action {
        synchronized(lock) {
            if (resumeLocked(id, null)) {
                publish()
                requestBackgroundExecution()
                kick()
            }
        }
    }

    // Persist each captured attempt independently. Schedule Android and admit writers
    // once for the whole selection, without monopolizing the lock across all file writes.
    internal fun resumeShown(rows: List<AnimeDownloadEntry>) = action {
        var resumed = 0
        var failures = 0
        var reason: String? = null
        for (row in rows) {
            try {
                if (synchronized(lock) { resumeLocked(row.id, row) }) resumed++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                failures++
                if (reason == null) reason = readablePlayerError(failure)
            }
        }
        synchronized(lock) {
            if (failures > 0) publish("$failures 集未能继续，$reason")
            else if (resumed > 0) publish()
            if (resumed > 0) {
                requestBackgroundExecution()
                kick()
            }
        }
    }

    private fun resumeLocked(id: String, expected: AnimeDownloadEntry?): Boolean {
        val old = records[id]?.takeUnless { it.removed || it.entry.status == AnimeDownloadStatus.COMPLETED }
            ?: return false
        if (!old.matches(expected) || expected != null && old.entry.status != AnimeDownloadStatus.PAUSED &&
            old.entry.status != AnimeDownloadStatus.FAILED) return false
        if (old.originalForCheck != null) old.checkedFiles(inspectVideo = true)?.let { restored ->
            records[id] = restored
            publish("已重新找到本集离线文件，可直接播放。")
            return false
        }
        check(!isRetiredAnimeSource(old.entry.sourceId)) { RETIRED_SOURCE_DOWNLOAD }
        check(!inUse(id)) { "这集仍在播放或处理，请退出后再重试" }
        val next = old.copy(generation = randomUuid(), desired = true, originalForCheck = null,
            entry = old.entry.copy(status = AnimeDownloadStatus.QUEUED, error = null, updatedAt = wallTimeMillis(),
                downloadedBytes = if (old.originalForCheck == null) old.entry.downloadedBytes else 0L,
                completedFiles = if (old.originalForCheck == null) old.entry.completedFiles else 0,
                postAction = old.entry.postAction.retainedForOriginalRetry()))
        save(next)
        records[id] = next
        activeDownloads[id]?.job?.cancel()
        return true
    }

    fun remove(id: String) = remove(id, null)

    internal fun remove(id: String, expected: AnimeDownloadEntry?) = action {
        val job = synchronized(lock) {
            val old = records[id]?.takeUnless { it.removed } ?: return@action
            if (!old.matches(expected)) {
                publish("下载任务已变化，请重新确认移除。")
                return@action
            }
            if (inUse(id)) {
                publish(REMOVAL_IN_USE)
                return@action
            }
            val removed = old.copy(generation = randomUuid(), desired = false, removed = true)
            save(removed); records[id] = removed
            publish(mutableState.value.notice?.takeUnless { it == REMOVAL_IN_USE })
            activeDownloads[id]?.job
        }
        job?.cancelAndJoin()
        synchronized(lock) { cleanRemoved(id); kick() }
    }

    /** A smaller limit drains existing writers; it only controls admission of new episodes. */
    internal fun setConcurrentEpisodes(limit: Int) = action {
        synchronized(lock) {
            require(limit in animeDownloadParallelismChoices)
            if (limit == concurrentEpisodes) return@synchronized
            check(downloadSettings.edit().putInt(CONCURRENT_EPISODES_KEY, limit).commit()) {
                "下载并行设置未能保存，已保留原设置。"
            }
            concurrentEpisodes = limit
            publish()
            kick()
        }
    }

    /** A running HLS attempt retains its captured segment count. */
    internal fun setHlsSegmentsPerEpisode(limit: Int) = action {
        synchronized(lock) {
            require(limit in animeHlsSegmentParallelismChoices)
            if (limit == hlsSegmentsPerEpisode) return@synchronized
            check(downloadSettings.edit().putInt(HLS_SEGMENTS_KEY, limit).commit()) {
                "HLS 分段设置未能保存，已保留原设置。"
            }
            hlsSegmentsPerEpisode = limit
            publish()
        }
    }

    fun setForeground(value: Boolean) {
        if (foreground.getAndSet(value) != value) action {
            synchronized(lock) { deferActiveIfNeeded(); kick() }
            if (value && hasPendingWork()) requestBackgroundExecution(recover = true)
        }
    }

    internal suspend fun hasPendingWork(): Boolean {
        ready.await()
        return state.value.entries.any { it.status in PENDING_STATUSES }
    }

    /** An already scheduled worker can also finish closing an admitted writer. */
    internal suspend fun hasBackgroundWork(): Boolean {
        ready.await()
        val snapshot = state.value
        return snapshot.occupiedSlots > 0 || snapshot.entries.any { it.status in PENDING_STATUSES }
    }

    /** The worker holds the system execution lease. This store remains the only media writer. */
    internal suspend fun runWithBackgroundExecution(onEntry: suspend (AnimeDownloadEntry?, Int) -> Unit) {
        ready.await()
        synchronized(lock) { backgroundExecutions++ }
        try {
            synchronized(lock) {
                if (state.value.notice == BACKGROUND_SCHEDULE_ERROR) publish(null)
                kick()
            }
            state.first { snapshot ->
                val running = snapshot.entries.filter { it.status == AnimeDownloadStatus.DOWNLOADING }
                val entry = running.firstOrNull() ?: snapshot.entries.lastOrNull { it.status in PENDING_STATUSES }
                // A removed or finished row may still own its writer while the transport closes.
                if (entry != null || snapshot.occupiedSlots > 0) onEntry(entry, running.size)
                entry == null && snapshot.occupiedSlots == 0
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { synchronized(lock) {
                backgroundExecutions--
                runCatching { deferActiveIfNeeded(); kick() }.onFailure { publish(readablePlayerError(it)) }
            } }
        }
    }

    /** The current video owns bandwidth while opening/buffering; existing explicit work waits. */
    fun setPlaybackBusy(value: Boolean) {
        if (playbackBusy.getAndSet(value) != value) action { synchronized(lock) { deferActiveIfNeeded(); kick() } }
    }

    suspend fun playback(id: String): AnimeDownloadedPlayback = playback(id, preparation = null) { value, _ -> value }

    internal suspend fun playbackForLegacyAutomaticPreparation(id: String): AnimeDownloadedPlayback =
        playback(id, PreparationOwner.LegacyAutomatic) { value, _ -> value }

    internal suspend fun playbackForExplicitPreparation(id: String, receipt: String,
        completedGeneration: String? = null): AnimeDownloadPreparationOriginal =
        playback(id, PreparationOwner.Explicit(receipt, completedGeneration), ::AnimeDownloadPreparationOriginal)

    internal suspend fun playbackForManualPreparation(id: String, completedGeneration: String): AnimeDownloadedPlayback =
        playback(id, PreparationOwner.Manual(completedGeneration)) { value, _ -> value }

    /** Fence a short non-suspending derivative publication against original removal/replacement.
     * The caller may take its own derivative-store lock inside this original-store lock. */
    internal fun <T> withCurrentManualOriginal(id: String, completedGeneration: String, action: () -> T): T =
        synchronized(lock) {
            records[id].checkPreparationOwner(PreparationOwner.Manual(completedGeneration))
            action()
        }

    private suspend fun <T> playback(id: String, preparation: PreparationOwner?,
        result: (AnimeDownloadedPlayback, String) -> T): T = withContext(Dispatchers.IO) {
        ready.await()
        synchronized(lock) {
            val active = records[id]?.takeUnless { it.removed }
            active.checkPreparationOwner(preparation)
            checkNotNull(active) { "这份离线内容已删除" }
            val record = checkNotNull(active.takeIf { it.entry.status == AnimeDownloadStatus.COMPLETED }
                ?.let(::validateForPlayback)) {
                if (isRetiredAnimeSource(active.entry.sourceId)) RETIRED_SOURCE_DOWNLOAD
                else "离线文件尚未完成或校验异常，请在下载任务中检查文件或继续下载"
            }
            val row = record.entry
            val media = record.resources.single { it.name == record.entryName }
            val asset = AnimePlaybackAsset(row.assetId, row.sourceId, row.sourceEpisodeId,
                StorageFile(directory(id), media.name).toURI(), DownloadRouteSnapshot(DownloadRouteMode.SYSTEM),
                episodeId = row.episode.id, title = row.subject.title + " · " + row.episode.title,
                mimeType = media.mimeType, edition = row.edition, sourceRevision = row.sourceRevision,
                sessionEpoch = row.sessionEpoch)
            val capability = AnimeLocalMedia(id, row.assetId, row.episode.id, row.sourceId,
                row.sourceEpisodeId, row.sourceRevision, row.sessionEpoch, row.edition,
                completedDownloadGeneration = record.generation,
                downloadRecipeReceipt = (row.postAction as? AnimeDownloadPostAction.Enhance)?.receipt) {
                synchronized(lock) {
                    val latest = records[id]
                    latest.checkPreparationOwner(preparation)
                    val current = checkNotNull(latest?.takeIf { !it.removed && it.generation == record.generation &&
                        it.entry.status == AnimeDownloadStatus.COMPLETED }?.let(::validateForPlayback)) {
                        "离线内容已变化或删除，请重新打开"
                    }
                    readers[id] = (readers[id] ?: 0) + 1
                    if (readers[id] == 1) readerIds.value = readers.keys.toSet()
                    val resources = if (current.missingSubtitles.isEmpty()) current.resources
                        else current.resources.filterNot { it.name in current.missingSubtitles }
                    AnimeLocalMediaLease(checkNotNull(current.entryName), resources.associate { resource ->
                        resource.name to AnimeLocalResource(StorageFile(directory(id), resource.name), resource.mimeType,
                            resource.bytes, label = resource.label)
                    }) {
                        // Native release runs on Main; never wait there for a disk/keychain operation.
                        scope.launch { synchronized(lock) {
                            val remaining = (readers[id] ?: 1) - 1
                            if (remaining <= 0) {
                                readers.remove(id)
                                readerIds.value = readers.keys.toSet()
                            } else readers[id] = remaining
                            runCatching { cleanRemoved(id) }.onFailure { publish(readablePlayerError(it)) }
                        } }
                    }
                }
            }
            result(AnimeDownloadedPlayback(row.subject, row.episode, asset, capability), record.generation)
        }
    }

    private fun Record?.checkPreparationOwner(owner: PreparationOwner?) {
        val action = this?.entry?.postAction
        when (owner) {
            null -> Unit
            PreparationOwner.LegacyAutomatic ->
                if (action != null) throw LegacyAutomaticPreparationSuperseded()
            is PreparationOwner.Manual ->
                check(this != null && !removed && generation == owner.completedGeneration &&
                    entry.status == AnimeDownloadStatus.COMPLETED) { "原下载已变化，请重新选择增强" }
            is PreparationOwner.Explicit -> {
                if (this == null || removed || action !is AnimeDownloadPostAction.Enhance ||
                    action.receipt != owner.receipt || action.outcome is AnimeDownloadEnhancementOutcome.Rejected ||
                    (owner.completedGeneration != null && owner.completedGeneration != generation))
                    throw ExplicitDownloadPreparationSuperseded()
            }
        }
    }

    internal fun pendingEnhancements(): List<AnimeDownloadPendingEnhancement> = synchronized(lock) {
        records.values.mapNotNull { record ->
            val action = record.entry.postAction as? AnimeDownloadPostAction.Enhance ?: return@mapNotNull null
            if (record.removed || record.entry.status != AnimeDownloadStatus.COMPLETED || action.outcome != null)
                return@mapNotNull null
            AnimeDownloadPendingEnhancement(record.entry.id, action.receipt, record.generation, action.recipe)
        }
    }

    /** Only a complete, still-current original can acknowledge its own enhancement receipt. */
    internal suspend fun recordEnhancementOutcome(id: String, receipt: String, completedGeneration: String,
        outcome: AnimeDownloadEnhancementOutcome): Boolean = withContext(Dispatchers.IO) {
        ready.await()
        synchronized(lock) {
            val current = records[id]?.takeUnless { it.removed } ?: return@synchronized false
            if (current.entry.status != AnimeDownloadStatus.COMPLETED || current.generation != completedGeneration)
                return@synchronized false
            val action = current.entry.postAction as? AnimeDownloadPostAction.Enhance ?: return@synchronized false
            if (action.receipt != receipt) return@synchronized false
            action.outcome?.let { return@synchronized it == outcome }
            val verified = current.checkedFiles() ?: return@synchronized false
            val next = verified.copy(entry = verified.entry.copy(postAction = action.copy(outcome = outcome)))
            save(next); records[id] = next; publish()
            true
        }
    }

    /** A new original never inherits an already completed download's one-shot choice. */
    private fun AnimeDownloadPostAction?.retainedForOriginalRetry(previouslyCompleted: Boolean = false): AnimeDownloadPostAction? =
        when (this) {
            is AnimeDownloadPostAction.Enhance -> this.takeIf { !previouslyCompleted && outcome == null }
            AnimeDownloadPostAction.OriginalOnly -> this.takeUnless { previouslyCompleted }
            else -> this
        }

    private fun AnimeDownloadPostAction?.pendingAgain() =
        if (this is AnimeDownloadPostAction.Enhance && outcome != null) copy(outcome = null) else this

    private fun action(block: suspend () -> Unit) {
        actions.trySend(block)
    }

    private fun requestBackgroundExecution(recover: Boolean = false) {
        if (!capabilities.systemBackgroundExecution) return
        scope.launch {
            try {
                scheduleAnimeDownloadExecution(context, recover)
                synchronized(lock) { if (state.value.notice == BACKGROUND_SCHEDULE_ERROR) publish(null) }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                synchronized(lock) {
                    if (records.values.any { it.desired && !it.removed } && backgroundExecutions == 0) {
                        publish(BACKGROUND_SCHEDULE_ERROR)
                    }
                }
            }
        }
    }

    private fun executionAllowed() = foreground.value || capabilities.processBackgroundExecution || backgroundExecutions > 0

    private fun deferActiveIfNeeded() {
        if (executionAllowed() && !playbackBusy.value) return
        var changed = false
        var notice: String? = null
        for ((id, slot) in activeDownloads) {
            val old = records[id]?.takeIf {
                it.generation == slot.generation && it.desired && !it.removed
            } ?: continue
            val next = old.copy(generation = randomUuid(), entry = old.entry.copy(status = AnimeDownloadStatus.WAITING,
                error = waitReason(), updatedAt = wallTimeMillis()))
            try {
                save(next); records[id] = next
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                // A failed manifest must stop only this writer, without blocking the other
                // episodes from yielding. As with a transfer failure, keep its files.
                val failed = next.copy(desired = false, entry = next.entry.copy(status = AnimeDownloadStatus.FAILED,
                    error = readablePlayerError(failure)))
                try { save(failed) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { notice = "部分下载状态未能保存；原文件与断点已保留。" }
                records[id] = failed
            }
            slot.job.cancel()
            changed = true
        }
        if (changed) publish(notice ?: mutableState.value.notice)
    }

    /** Failed admission has no writer and must not keep blocking later eligible episodes. */
    private fun failAdmission(candidate: Record, failure: Throwable) {
        if (failure !is Exception || failure is CancellationException) throw failure
        val failed = candidate.copy(desired = false, entry = candidate.entry.copy(
            status = AnimeDownloadStatus.FAILED, error = readablePlayerError(failure),
            updatedAt = wallTimeMillis()))
        var notice = mutableState.value.notice
        try { save(failed) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { notice = "下载任务状态未能保存；原文件与断点已保留。" }
        records[candidate.entry.id] = failed
        publish(notice)
    }

    private fun kick() {
        while (activeDownloads.size < concurrentEpisodes && scope.isActive) {
            val candidate = records.values.firstOrNull {
                it.desired && !it.removed && it.entry.id !in activeDownloads && !isRetiredAnimeSource(it.entry.sourceId)
            } ?: return
            if (!executionAllowed() || playbackBusy.value) {
                if (candidate.entry.status != AnimeDownloadStatus.WAITING || candidate.entry.error != waitReason()) {
                    val next = candidate.copy(entry = candidate.entry.copy(status = AnimeDownloadStatus.WAITING, error = waitReason()))
                    try { save(next) }
                    catch (failure: Throwable) {
                        failAdmission(candidate, failure)
                        continue
                    }
                    records[next.entry.id] = next; publish()
                }
                return
            }
            val running = candidate.copy(entry = candidate.entry.copy(status = AnimeDownloadStatus.DOWNLOADING,
                error = null, updatedAt = wallTimeMillis()))
            val id = running.entry.id
            val job = scope.launch(start = CoroutineStart.LAZY) { run(running) }
            try {
                // A failure to persist never consumes a slot or starts the transport.
                save(running); records[id] = running
            } catch (failure: Throwable) {
                job.cancel()
                failAdmission(candidate, failure)
                continue
            }
            val slot = ActiveDownload(running.generation, job)
            activeDownloads[id] = slot
            job.invokeOnCompletion { cause ->
                // Retire only the exact completed job, including cancellation before its
                // LAZY body starts. No completion handler enters the lock synchronously.
                scope.launch { synchronized(lock) {
                    if (activeDownloads[id] === slot) {
                        activeDownloads.remove(id)
                        var notice: String? = null
                        // A failure before entering run's transfer handler must not leave a
                        // phantom writer or immediately retry its unchanged failed record.
                        if (cause != null) records[id]?.takeIf {
                            it.generation == slot.generation && it.desired && !it.removed &&
                                it.entry.status == AnimeDownloadStatus.DOWNLOADING
                        }?.let { old ->
                            val stopped = old.copy(desired = false, entry = old.entry.copy(
                                status = if (cause is CancellationException) AnimeDownloadStatus.PAUSED else AnimeDownloadStatus.FAILED,
                                error = if (cause is CancellationException) "下载已暂停；来源支持续传时会沿用已保存的断点"
                                    else readablePlayerError(cause), updatedAt = wallTimeMillis()))
                            try { save(stopped) }
                            catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) { notice = "下载任务状态未能保存；原文件与断点已保留。" }
                            records[id] = stopped
                        }
                        try { cleanRemoved(id) }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (failure: Exception) { notice = readablePlayerError(failure) }
                        try { kick() }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (failure: Exception) { notice = readablePlayerError(failure) }
                        publish(notice ?: mutableState.value.notice)
                    }
                } }
            }
            publish(); job.start()
        }
    }

    private fun waitReason() = when {
        playbackBusy.value -> "正在为当前播放让出带宽，缓冲完成后继续"
        capabilities.systemBackgroundExecution -> "等待 Android 安排后台下载，回到应用也可继续"
        else -> "回到应用后继续下载"
    }

    private suspend fun run(initial: Record) {
        val id = initial.entry.id
        val generation = initial.generation
        var client: NetworkClient? = null
        var lastPublished = 0L
        var lastSaved = 0L
        val drive = if (initial.entry.sourceId == CLOUD_SOURCE) driveAccounts(context) else null
        var grant: dev.mangaflow.anime.cloud.CloudAccount? = null
        var quarkGrant: String? = null
        fun guard() = synchronized(lock) {
            if (records[id]?.let { it.generation == generation && it.desired && !it.removed } != true)
                throw CancellationException("Offline task replaced")
            grant?.let { account ->
                check(drive?.accounts?.value?.contains(account) == true) { "网盘授权已变化，请重新授权后继续" }
            }
            quarkGrant?.let { owner ->
                check(CloudMedia.get(context)?.quarkShares?.auth?.account?.value?.id == owner) { "请重新登录夸克网盘后继续下载" }
            }
            if (!executionAllowed() || playbackBusy.value) {
                deferActiveIfNeeded()
                throw CancellationException("Current playback has priority")
            }
        }
        suspend fun <T> mediaTransfer(block: suspend () -> T): T {
            currentCoroutineContext().ensureActive()
            guard()
            return mediaTransferSlots.withPermit {
                currentCoroutineContext().ensureActive()
                guard()
                val value = block()
                currentCoroutineContext().ensureActive()
                guard()
                value
            }
        }
        fun progress(bytes: Long, total: Long?, completed: Int, files: Int?) = synchronized(lock) {
            guard()
            val old = records.getValue(id)
            val next = old.copy(entry = old.entry.copy(downloadedBytes = bytes, totalBytes = total,
                completedFiles = completed, totalFiles = files, updatedAt = wallTimeMillis()))
            records[id] = next
            val now = monotonicTimeMillis()
            if (now - lastSaved >= 1_000L) { save(next); lastSaved = now }
            if (now - lastPublished >= 200L) { publish(progressOnly = true); lastPublished = now }
        }
        try {
            guard()
            val encoded = readSecret(context, secretKey(id)) ?: error("下载凭据已失效，请重新解析同一来源的这集后下载")
            val stored = decodeAsset(JSONObject(encoded))
            check(stored.episodeId == initial.entry.episode.id &&
                downloadId(initial.entry.subject, initial.entry.episode, stored) == id) {
                "下载记录与原番剧或剧集不一致，请重新选择下载。"
            }
            // Reacquire the account at execution time. A queued task cannot outlive a revoked grant.
            suspend fun reacquire(): AnimePlaybackAsset {
                val quarkFile = stored.driveFile
                if (stored.sourceId == CLOUD_SHARE_SOURCE && quarkFile != null) {
                    val shares = requireNotNull(CloudMedia.get(context)?.quarkShares) { "当前平台不支持夸克下载" }
                    check(stored.id == "share-${quarkFile.key}" && stored.sourceEpisodeId == quarkFile.key) {
                        "夸克下载文件与所选资源不匹配"
                    }
                    val fresh = shares.open(quarkFile)
                    quarkGrant = quarkFile.accountId
                    guard()
                    return stored.copy(url = fresh.url, headers = fresh.headers)
                }
                if (stored.sourceId != CLOUD_SOURCE) return stored
                val file = requireNotNull(stored.driveFile) { "下载缺少网盘文件记录，请重新添加" }
                val accounts = requireNotNull(drive) { "当前平台不支持网盘下载" }
                grant = accounts.accounts.value.singleOrNull { it.id == file.accountId && it.enabled }
                    ?: error("请重新授权网盘后继续下载")
                val fresh = accounts.provider(file.accountId).open(file)
                guard()
                check(fresh.assetId == stored.id ||
                    !fresh.versioned && stored.id.startsWith("unversioned-")) {
                    "网盘文件已更新，请重新添加下载"
                }
                return stored.copy(url = fresh.url, headers = fresh.headers)
            }
            val asset = reacquire()
            check(asset.episodeId == initial.entry.episode.id && asset.id == initial.entry.assetId &&
                asset.sourceEpisodeId == initial.entry.sourceEpisodeId && asset.edition == initial.entry.edition &&
                asset.sourceId == initial.entry.sourceId && asset.sourceRevision == initial.entry.sourceRevision &&
                asset.sessionEpoch == initial.entry.sessionEpoch && requestIdentity(asset, asset.url) == initial.requestIdentity) {
                "离线任务身份已变化，请重新创建下载"
            }
            check(asset.expiresAt?.let { it > wallTimeMillis() } != false) { "下载地址已过期，请重新解析同一来源的这集后下载" }
            val folder = directory(id)
            if (initial.resetRequired || asset.driveFile != null && asset.id.startsWith("unversioned-")) {
                clearMediaFiles(folder, ::guard)
                synchronized(lock) {
                    guard(); val next = records.getValue(id).copy(resetRequired = false, resources = emptyList(), entryName = null)
                    save(next); records[id] = next
                }
            }
            guard()
            val transport = NetworkClient(route = asset.route, acceptCompression = false, publicMediaOnly = true)
            client = transport
            val hls = initial.entryName == "media.m3u8" || asset.mimeType?.contains("mpegurl", true) == true ||
                asset.url.substringBefore('?').endsWith(".m3u8", true)
            suspend fun original(input: AnimePlaybackAsset) = mediaTransfer {
                downloadAnimeResource(input, AnimeResourcePlan("media.bin", input.url, input.mimeType),
                    folder, transport, ::guard, { bytes, total -> progress(bytes, total, 0, 1) }, validateVideo = true)
            }
            val resources = if (hls) null else try {
                val file = try { original(asset) }
                catch (expired: DriveLinkExpired) {
                    guard()
                    if (asset.id.startsWith("unversioned-")) throw expired
                    original(reacquire())
                }
                listOf(file)
            } catch (_: AnimeHlsDetected) { null }
            val saved: List<AnimeSavedResource>
            val entryName: String
            if (resources != null) {
                entryName = resources.single().name
                val subtitles = mutableListOf<AnimeSavedResource>()
                val account = asset.driveFile?.accountId
                if (account != null && asset.driveSubtitles.isNotEmpty()) {
                    val provider = drive?.provider(account)
                    var remaining = SUBTITLE_BUDGET_MS
                    asset.driveSubtitles.forEachIndexed { index, file ->
                        if (remaining <= 0L || provider == null || file.accountId != account || !file.isSubtitle)
                            return@forEachIndexed
                        guard()
                        try {
                            val savedTrack = mediaTransfer {
                                // Only count time spent on optional tracks. Waiting for a shared
                                // transfer slot is independent of the provider's response time.
                                val started = monotonicTimeMillis()
                                try {
                                    withTimeoutOrNull(minOf(remaining, SUBTITLE_TRACK_MS)) track@{
                                        val ticket = withTimeoutOrNull(8_000L) { provider.subtitle(file) }
                                            ?: return@track null
                                        if (!ticket.file.isSubtitle || ticket.file.key != file.key ||
                                            checkedAnimeDownloadUrl(ticket.url) == checkedAnimeDownloadUrl(asset.url))
                                            return@track null
                                        saveDriveSubtitle(ticket, index + 1, transport, folder, ::guard)
                                    }
                                } finally {
                                    remaining -= (monotonicTimeMillis() - started).coerceAtLeast(0L)
                                }
                            }
                            if (savedTrack != null) subtitles += savedTrack
                        } catch (_: Exception) {
                            // A provider can cancel its own request. Never absorb a user pause,
                            // shutdown, transfer replacement, grant change or playback deferral.
                            currentCoroutineContext().ensureActive()
                            guard()
                        }
                    }
                }
                saved = resources + subtitles
            } else {
                check(asset.driveFile == null) { "网盘未返回原始视频文件" }
                val segmentParallelism = synchronized(lock) { hlsSegmentsPerEpisode }
                val plan = mediaTransfer { loadAnimeHlsDownload(asset, transport, ::guard) }
                guard()
                val previousPlan = synchronized(lock) { records.getValue(id).planIdentity }
                if (previousPlan != null && previousPlan != plan.identity) clearMediaFiles(folder, ::guard)
                synchronized(lock) {
                    guard(); val next = records.getValue(id).copy(planIdentity = plan.identity, entryName = "media.m3u8")
                    save(next); records[id] = next
                }
                val parts = if (segmentParallelism == DEFAULT_HLS_SEGMENTS_PER_EPISODE) {
                    // Keep the original sequential order and progress semantics by default.
                    val sequential = mutableListOf<AnimeSavedResource>()
                    var retained = 0L
                    plan.resources.forEachIndexed { index, resource ->
                        val result = mediaTransfer {
                            downloadAnimeResource(asset, resource, folder, transport, ::guard,
                                { bytes, _ -> progress(retained + bytes, null, index, plan.resources.size) })
                        }
                        sequential += result; retained += result.bytes
                    }
                    sequential
                } else {
                    val results = arrayOfNulls<AnimeSavedResource>(plan.resources.size)
                    val lastBytes = LongArray(plan.resources.size)
                    var nextIndex = 0
                    var retained = 0L
                    var completed = 0
                    fun report(index: Int, bytes: Long, worker: Job,
                        result: AnimeSavedResource? = null) = synchronized(lock) {
                        worker.ensureActive()
                        guard()
                        // Responses may restart or discard a resume offset. Replace the
                        // absolute count for this resource rather than accumulating retries.
                        retained += bytes - lastBytes[index]
                        lastBytes[index] = bytes
                        if (result != null) {
                            results[index] = result
                            completed++
                        }
                        progress(retained, null, completed, plan.resources.size)
                    }
                    coroutineScope {
                        List(minOf(segmentParallelism, plan.resources.size)) {
                            async {
                                val worker = currentCoroutineContext()[Job]!!
                                // A sibling failure can cancel this worker before the
                                // parent changes its persisted generation.
                                fun workerGuard() {
                                    worker.ensureActive()
                                    guard()
                                }
                                while (true) {
                                    workerGuard()
                                    // Claim an actual index before entering the shared queue.
                                    val index = synchronized(lock) {
                                        workerGuard()
                                        if (nextIndex < plan.resources.size) nextIndex++ else null
                                    } ?: break
                                    val result = mediaTransfer {
                                        downloadAnimeResource(asset, plan.resources[index], folder, transport, ::workerGuard,
                                            { bytes, _ -> report(index, bytes, worker) })
                                    }
                                    // A full file count is credited only after its validated
                                    // resource transfer and durable receipt have both returned.
                                    report(index, result.bytes, worker, result)
                                }
                            }
                        }.awaitAll()
                    }
                    // On any failure (including a cancelled child), the structured scope
                    // joins all resource writers before the parent can close its transport.
                    results.map { checkNotNull(it) }
                }
                entryName = "media.m3u8"
                val manifests = plan.childPlaylists + (entryName to plan.playlist)
                saved = parts + manifests.map { (name, text) ->
                    guard()
                    val playlist = StorageFile(folder, name)
                    val atomic = StorageAtomicFile(playlist)
                    val output = atomic.startWrite()
                    try { output.write(text.encodeToByteArray()); atomic.finishWrite(output) }
                    catch (failure: Throwable) { atomic.failWrite(output); throw failure }
                    AnimeSavedResource(name, "application/vnd.apple.mpegurl", playlist.length())
                }
            }
            synchronized(lock) {
                guard()
                requireSupportedFormat(saved.single { it.name == entryName }.mimeType)
                val old = records.getValue(id)
                val bytes = saved.sumOf { it.bytes }
                val missingTracks = asset.driveSubtitles.size - saved.count { it.label != null }
                val complete = old.copy(desired = false, entryName = entryName, resources = saved,
                    entry = old.entry.copy(status = AnimeDownloadStatus.COMPLETED, downloadedBytes = bytes,
                        totalBytes = bytes, completedFiles = saved.size, totalFiles = saved.size,
                        completedGeneration = generation,
                        error = "$missingTracks 条外挂字幕未能保存，视频可离线播放".takeIf { missingTracks > 0 },
                        updatedAt = wallTimeMillis()))
                val verified = checkNotNull(complete.checkedFiles()) { "离线文件尚未完整保存" }
                save(verified); records[id] = verified; publish()
            }
        } catch (cancel: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) { synchronized(lock) {
                records[id]?.takeIf { it.generation == generation && !it.removed }?.let { old ->
                    val paused = old.copy(desired = false, entry = old.entry.copy(status = AnimeDownloadStatus.PAUSED,
                        error = "下载已暂停；来源支持续传时会沿用已保存的断点", updatedAt = wallTimeMillis()))
                    runCatching { save(paused) }; records[id] = paused; publish()
                }
            } }
            throw cancel
        } catch (failure: Throwable) {
            synchronized(lock) {
                records[id]?.takeIf { it.generation == generation && !it.removed }?.let { old ->
                    val failed = old.copy(desired = false, entry = old.entry.copy(status = AnimeDownloadStatus.FAILED,
                        error = readablePlayerError(failure), updatedAt = wallTimeMillis()))
                    runCatching { save(failed) }; records[id] = failed; publish()
                }
            }
        } finally {
            // The completion callback releases the slot only after this writer has closed.
            runCatching { client?.close() }
        }
    }

    private fun clearMediaFiles(folder: StorageFile, guard: () -> Unit) {
        guard()
        // The plan identity must never advance on a failed directory read. Otherwise
        // old URLs can leave numbered HLS parts behind for an unrelated playlist.
        val unavailable = "离线目录暂不可读，已保留原下载计划，请检查存储后重试。"
        check(FileSystem.SYSTEM.metadataOrNull(root.nativePath)?.let { it.isDirectory && it.symlinkTarget == null } == true &&
            FileSystem.SYSTEM.metadataOrNull(folder.nativePath)?.let { it.isDirectory && it.symlinkTarget == null } == true) { unavailable }
        val files = checkNotNull(folder.listFiles()) { unavailable }.filterNot { it.name.startsWith("manifest.json") }
        for ((index, file) in files.withIndex()) {
            if (index % 64 == 0) guard()
            val info = FileSystem.SYSTEM.metadataOrNull(file.nativePath)
            check(info != null && info.isRegularFile && info.symlinkTarget == null) { unavailable }
        }
        for (file in files) {
            guard()
            check(file.delete()) { "无法替换旧的离线文件，请检查存储空间" }
        }
        guard()
        check(folder.listFiles()?.all { it.name.startsWith("manifest.json") } == true) { unavailable }
    }

    private fun requireSupportedFormat(mime: String) {
        val container = when (mime.substringBefore(';').lowercase()) {
            "video/mp4" -> "MP4"
            "video/x-matroska" -> "MKV"
            "video/webm" -> "WebM"
            "video/mp2t" -> "TS"
            else -> return
        }
        require(container in capabilities.videoContainers) {
            "当前设备的系统播放器不支持 $container 离线文件，请选择 MP4 或静态 HLS 线路"
        }
    }

    /** Startup only stats files. On demand, also check the progressive video header
     * against the transfer receipt without scanning the full video or every HLS segment. */
    private fun Record.checkedFiles(checking: Job? = null, inspectVideo: Boolean = false): Record? {
        val primary = entryName ?: return null
        if (primary != "media.bin" && primary != "media.m3u8") return null
        val folder = directory(entry.id)
        val seen = HashSet<String>(resources.size)
        val missing = mutableSetOf<String>()
        for (resource in resources) {
            checking?.ensureActive()
            if (resource.bytes <= 0 || !resource.name.matches(FILE_NAME) || !seen.add(resource.name)) return null
            val file = StorageFile(folder, resource.name)
            val metadata = try { FileSystem.SYSTEM.metadataOrNull(file.nativePath) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
            if (metadata == null || !metadata.isRegularFile || metadata.symlinkTarget != null || metadata.size != resource.bytes) {
                // The name whitelist above only permits subtitleNNN.{srt,ass,ssa,vtt}.
                // A label alone must never make a damaged video, HLS part or playlist optional.
                if (entry.sourceId != CLOUD_SOURCE || primary != "media.bin" ||
                    !resource.name.startsWith("subtitle") || resource.label.isNullOrBlank()) return null
                missing += resource.name
            } else if (inspectVideo && resource.name == "media.bin" && !matchesAnimeVideo(file, resource.mimeType)) {
                return null
            }
        }
        if (primary !in seen) return null
        if (originalForCheck == null && missing == missingSubtitles) return this
        return copy(entry = originalForCheck ?: entry, originalForCheck = null, missingSubtitles = missing)
    }

    private fun Record.unavailable(): Record = copy(originalForCheck = entry, desired = false,
        missingSubtitles = emptySet(),
        entry = entry.copy(status = AnimeDownloadStatus.FAILED, completedGeneration = null,
            postAction = entry.postAction.retainedForOriginalRetry(previouslyCompleted = true),
            error = if (isRetiredAnimeSource(entry.sourceId)) RETIRED_SOURCE_DOWNLOAD
                else "离线文件缺失或校验异常，接回存储后可重新检查，或重试下载。"))

    // Called under the writer lock. A stale green row should not keep offering a dead
    // Play action after an external file removal, even when no explicit check was run.
    private fun validateForPlayback(record: Record): Record? {
        val verified = record.checkedFiles(inspectVideo = true)
        if (verified !== record) {
            records[record.entry.id] = verified ?: record.unavailable()
            publish()
        }
        return verified
    }

    /** Check only the captured selection, with no network, secret access or file changes.
     * Disk reads run off the writer lock. A transfer, deletion or receipt change during
     * the scan invalidates that result, and a cancelled scan never publishes a half pass. */
    internal suspend fun verifyShown(rows: List<AnimeDownloadEntry>): String = withContext(Dispatchers.IO) {
        ready.await()
        val job = currentCoroutineContext()[Job]
        val inspected = rows.mapNotNull { shown ->
            job?.ensureActive()
            val snapshot = synchronized(lock) {
                records[shown.id]?.takeIf { !it.removed && it.matches(shown) &&
                    (it.entry.status == AnimeDownloadStatus.COMPLETED || it.originalForCheck != null) }
            } ?: return@mapNotNull null
            snapshot to snapshot.checkedFiles(job, inspectVideo = true)
        }
        synchronized(lock) {
            job?.ensureActive()
            var intact = 0
            var missingTracks = 0
            var unavailable = 0
            var restored = 0
            var changed = false
            for ((record, verified) in inspected) {
                val id = record.entry.id
                if (records[id] !== record) continue
                if (verified != null) {
                    if (verified.missingSubtitles.isEmpty()) intact++ else missingTracks++
                    if (verified !== record) {
                        records[id] = verified
                        if (record.originalForCheck != null ||
                            record.missingSubtitles.isNotEmpty() && verified.missingSubtitles.isEmpty()) restored++
                        changed = true
                    }
                } else {
                    unavailable++
                    if (record.originalForCheck == null) {
                        records[id] = record.unavailable()
                        changed = true
                    }
                }
            }
            if (changed) publish()
            val skipped = rows.size - intact - missingTracks - unavailable
            listOfNotNull("$intact 集已存文件大小相符".takeIf { intact > 0 },
                "$missingTracks 集缺少外挂字幕，视频可播放".takeIf { missingTracks > 0 },
                "恢复 $restored 集".takeIf { restored > 0 },
                "$unavailable 集异常，见失败列表".takeIf { unavailable > 0 },
                "$skipped 集已变化，跳过".takeIf { skipped > 0 }).joinToString(" · ")
        }
    }

    private fun cleanRemoved(id: String) {
        val record = records[id]?.takeIf { it.removed } ?: return
        if (id in activeDownloads || (readers[id] ?: 0) > 0) return
        check(!directory(id).exists() || directory(id).deleteRecursively()) { "无法删除离线文件，请检查存储空间" }
        records.remove(id)
        displayOrder = null
        runCatching { deleteSecret(context, secretKey(record.entry.id)) }.onFailure {
            publish("离线文件已删除；系统凭据清理未完成")
        }
    }

    private fun publish(notice: String? = mutableState.value.notice,
        readIssue: AnimeDownloadReadIssue? = mutableState.value.readIssue, progressOnly: Boolean = false) {
        // Only insertion/removal changes this order. Never sort the library for
        // every 200 ms byte sample from each parallel transfer.
        val ids = displayOrder ?: records.values.sortedByDescending { it.entry.createdAt }
            .map { it.entry.id }.also { displayOrder = it }
        val entries = ids.mapNotNull { records[it]?.takeUnless { row -> row.removed }?.published }
        mutableState.value = AnimeDownloadsState(entries, loading = false, notice = notice, readIssue = readIssue,
            concurrentEpisodes = concurrentEpisodes, occupiedSlots = activeDownloads.size,
            hlsSegmentsPerEpisode = hlsSegmentsPerEpisode)
        if (!progressOnly) mutablePlayable.value = entries.filter { it.status == AnimeDownloadStatus.COMPLETED }
    }
    private fun directory(id: String): StorageFile { require(id.matches(ID)); return StorageFile(root, id) }
    private fun secretKey(id: String) = "anime.download.$id"
    private fun save(record: Record) = writeAnimeJson(StorageFile(directory(record.entry.id), "manifest.json"), encode(record))

    private fun encode(record: Record): JSONObject {
        val row = record.entry
        return JSONObject().put("schema", 1).put("id", row.id)
            .put("metadata", AnimeDocumentCodec.detail(AnimeDetail(row.subject, listOf(row.episode))))
            .put("source", row.sourceId).put("sourceName", row.sourceName).put("sourceEpisode", row.sourceEpisodeId)
            .put("asset", row.assetId).put("edition", row.edition).put("revision", row.sourceRevision).put("epoch", row.sessionEpoch)
            .put("status", row.status.name).put("bytes", row.downloadedBytes).put("total", row.totalBytes ?: -1L)
            .put("completedFiles", row.completedFiles).put("totalFiles", row.totalFiles ?: -1)
            .put("error", row.error).put("created", row.createdAt).put("updated", row.updatedAt)
            .put("postAction", AnimeDownloadPostActionCodec.encode(row.postAction))
            .put("generation", record.generation).put("request", record.requestIdentity)
            .put("desired", record.desired).put("removed", record.removed)
            .put("reset", record.resetRequired).put("entry", record.entryName).put("plan", record.planIdentity)
            .put("resources", JSONArray(record.resources.map { JSONObject().put("name", it.name).put("mime", it.mimeType)
                .put("bytes", it.bytes).put("label", it.label) }))
    }

    private fun decode(json: JSONObject): Record {
        require(json.getInt("schema") == 1)
        val detail = AnimeDocumentCodec.detail(json.getJSONObject("metadata"))
        require(detail.episodes.size == 1)
        val id = json.getString("id"); require(id.matches(ID))
        val row = AnimeDownloadEntry(id, detail.subject, detail.episodes.single(), json.getString("source"),
            json.optString("sourceName", json.getString("source")), json.getString("sourceEpisode"), json.getString("asset"),
            json.optString("edition"), json.getString("revision"), json.getLong("epoch"),
            AnimeDownloadStatus.valueOf(json.getString("status")), json.optLong("bytes"),
            json.optLong("total", -1).takeIf { it >= 0 }, json.optInt("completedFiles"),
            json.optInt("totalFiles", -1).takeIf { it >= 0 }, json.optString("error", null),
            json.getLong("created"), json.getLong("updated"),
            postAction = AnimeDownloadPostActionCodec.decode(json))
        val resources = json.getJSONArray("resources")
        return Record(row, json.getString("generation"), json.getString("request"), desired = json.optBoolean("desired"),
            removed = json.optBoolean("removed"),
            resetRequired = json.optBoolean("reset"), entryName = json.optString("entry", null),
            planIdentity = json.optString("plan", null), resources = (0 until resources.length()).map { index ->
                val item = resources.getJSONObject(index)
                AnimeSavedResource(item.getString("name"), item.getString("mime"), item.getLong("bytes"), item.optString("label", null))
            })
    }

    private fun encodeAsset(asset: AnimePlaybackAsset): JSONObject = JSONObject().put("id", asset.id).put("source", asset.sourceId)
        .put("sourceEpisode", asset.sourceEpisodeId).put("episode", asset.episodeId).put("url", if (asset.driveFile == null) asset.url else "").put("title", asset.title)
        .put("headers", if (asset.driveFile == null) JSONObject(asset.headers) else JSONObject())
        .put("sidecars", JSONArray(asset.driveSubtitles.map { file ->
            JSONObject().put("account", file.accountId).put("path", file.path).put("version", file.version)
                .put("size", file.size ?: -1L)
        }))
        .put("drive", asset.driveFile?.let { file ->
            JSONObject().put("account", file.accountId).put("path", file.path)
                .put("version", file.version).put("size", file.size ?: -1L)
        }).put("mime", asset.mimeType).put("edition", asset.edition)
        .put("expires", asset.expiresAt).put("revision", asset.sourceRevision).put("epoch", asset.sessionEpoch)
        .put("route", asset.route.writeRelayBinding(JSONObject().put("mode", asset.route.mode.name).apply {
            asset.route.proxy?.let { put("proxy", JSONObject().put("host", it.host).put("port", it.port).put("type", it.type.name)) }
        }))

    private fun decodeAsset(json: JSONObject): AnimePlaybackAsset {
        val route = json.getJSONObject("route")
        val proxy = route.optJSONObject("proxy")?.let {
            DownloadProxyEndpoint(it.getString("host"), it.getInt("port"), DownloadProxyType.valueOf(it.getString("type")))
        }
        val headers = json.getJSONObject("headers")
        return AnimePlaybackAsset(json.getString("id"), json.getString("source"), json.getString("sourceEpisode"),
            json.getString("url"), DownloadRouteSnapshot(DownloadRouteMode.valueOf(route.getString("mode")), proxy, readRelayBinding(route)).checked(),
            episodeId = json.getString("episode"), title = json.optString("title"),
            headers = headers.keys().asSequence().associateWith { headers.getString(it) }, mimeType = json.optString("mime", null),
            edition = json.optString("edition"), expiresAt = if (json.isNull("expires")) null else json.getLong("expires"),
            sourceRevision = json.getString("revision"), sessionEpoch = json.getLong("epoch"),
            driveFile = json.optJSONObject("drive")?.let(::driveFile),
            driveSubtitles = json.optJSONArray("sidecars")?.let { rows ->
                (0 until rows.length()).map { driveFile(rows.getJSONObject(it)) }
            }.orEmpty())
    }

    private fun driveFile(file: JSONObject): CloudFile {
        return CloudFile(file.getString("account"), file.getString("path"),
            size = file.getLong("size").takeIf { it >= 0 }, version = file.getString("version"))
    }

    private companion object {
        val ID = Regex("[a-f0-9]{64}")
        val FILE_NAME = Regex("(?:subtitle[0-9]{3}\\.(?:srt|ass|ssa|vtt)|media\\.bin|(?:media|video|audio)\\.m3u8|(?:segment|init)-[0-9]+\\.bin)")
        val PENDING_STATUSES = setOf(AnimeDownloadStatus.QUEUED, AnimeDownloadStatus.DOWNLOADING, AnimeDownloadStatus.WAITING)
        const val SUBTITLE_TRACK_MS = 15_000L
        const val SUBTITLE_BUDGET_MS = 45_000L
        const val CONCURRENT_EPISODES_KEY = "concurrent_episodes"
        const val HLS_SEGMENTS_KEY = "hls_segments_per_episode"
        const val REMOVAL_IN_USE = "本集仍在播放或处理中，已保留下载。请先关闭播放器或等待处理结束后再移除。"
        const val BACKGROUND_SCHEDULE_ERROR = "Android 暂未接收后台下载任务，留在应用内可继续下载"
        const val RETIRED_SOURCE_DOWNLOAD = "原来源已下架，此下载不能续传；已保存的文件仍保留。"
        const val MAX_MANIFEST_BYTES = 4L * 1024 * 1024
        const val POST_ACTION_BYTES = 8L * 1024
    }
}

internal class LegacyAutomaticPreparationSuperseded :
    CancellationException("下载任务已选择单独处理方式")

internal class ExplicitDownloadPreparationSuperseded :
    CancellationException("原下载或增强选择已变化")

internal data class AnimeDownloadPreparationOriginal(
    val playback: AnimeDownloadedPlayback,
    val completedGeneration: String,
)

internal data class AnimeDownloadPendingEnhancement(
    val downloadId: String,
    val receipt: String,
    val completedGeneration: String,
    val recipe: AnimeDownloadEnhancementRecipe,
)
