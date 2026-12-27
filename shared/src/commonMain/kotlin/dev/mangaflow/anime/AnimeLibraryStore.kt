package dev.mangaflow.anime

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.anime.player.AnimeVideoEnhancementMode
import dev.mangaflow.anime.player.AnimeVisibleWatch
import dev.mangaflow.storage.ReadingBackupGuard
import dev.mangaflow.storage.ReadingBackupPart
import dev.mangaflow.storage.mergeObservedDays
import dev.mangaflow.anime.cloud.CloudPreference
import dev.mangaflow.sync.LanLibrarySnapshot
import dev.mangaflow.sync.LanReadingBook
import dev.mangaflow.sync.LanReadingItem
import dev.mangaflow.sync.captureAnimeReading
import dev.mangaflow.sync.decodeCloudPreference
import dev.mangaflow.sync.encodeCloudPreference
import dev.mangaflow.sync.projectAnimeReading
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.storage.StorageAtomicFile
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.filesDir
import dev.mangaflow.platform.storage.StorageLock
import dev.mangaflow.background.ApplicationOperations
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class AnimeUndo(
    val subjectId: String,
    val before: AnimeLibraryEntry?,
    val bindings: List<AnimeSourceBinding>,
    val expectedRevision: Long,
)

internal data class AnimeBackupCounts(val entries: Int, val summary: String)

/** Created while sampling a player, before its coroutine can wait behind another write. */
internal class AnimePlaybackWrite(val epoch: Long, val handoff: Long, val order: Long)

private fun AnimeLibraryState.backupCounts(): AnimeBackupCounts {
    val watched = mutableSetOf<String>()
    var followed = 0
    for ((id, entry) in entries) {
        if (entry.followed) followed++
        if (entry.completedEpisodeIds.isNotEmpty() || entry.resume?.let { ownedProgress(id, it.episodeId) } != null)
            watched.add(id)
    }
    for (row in progress.values) {
        val id = row.subjectId.takeIf(String::isNotBlank) ?: legacyProgressOwners[row.episodeId] ?: continue
        if (id in entries && id !in watched && ownedProgress(id, row.episodeId) != null) watched.add(id)
    }
    return AnimeBackupCounts(entries.size, "记录 ${entries.size} 部 · 追番 $followed 部 · 有进度 ${watched.size} 部")
}

/** A native playback session's cumulative readings can arrive more than once or out of order. */
internal class AnimeWatchTimeCursor(val subjectId: String, val restoreEpoch: Long, val clearedAt: Long?) {
    // Advanced only by the atomic library writer, after a successful disk write.
    var savedThroughMillis = 0L
    var savedDays: Map<String, Long> = emptyMap()
}

internal data class AnimeLibraryState(
    val entries: Map<String, AnimeLibraryEntry> = emptyMap(),
    val bindings: List<AnimeSourceBinding> = emptyList(),
    val progress: Map<String, AnimeWatchProgress> = emptyMap(),
    val trackingTargets: Map<String, String> = emptyMap(),
    val undo: AnimeUndo? = null,
    val settings: AnimePlaybackSettings = AnimePlaybackSettings(),
    val searchHistory: List<String> = emptyList(),
    val dismissedResume: Map<String, Long> = emptyMap(),
    val clearedHistoryAt: Map<String, Long> = emptyMap(),
    val discoveryColumns: Int? = null,
    /** Process-local authority. Old playback cannot write through a backup replacement. */
    val restoreEpoch: Long = 0L,
    /** No persisted records are known; entries/bindings are session-only playback associations. */
    val readUnavailable: Boolean = false,
    val confirmedCloudMappings: Map<String, Map<String, String>> = emptyMap(),
    val cloudPreference: CloudPreference = CloudPreference(),
    /** In-flight handoff writes can arrive after a swipe. Restoring a backup starts a new epoch. */
    val clearedEpisodes: Map<Pair<String, String>, Long> = emptyMap(),
    /** Process-local only. Sync can replace this episode or the work's recent pointer during playback. */
    val handoffVersions: Map<Pair<String, String>, Long> = emptyMap(),
    /** A peer may change the watched flag or drive file without changing the playhead. */
    val handoffChanges: Map<Pair<String, String>, Pair<Long, AnimeHandoffChange>> = emptyMap(),
) {
    fun handoffVersion(subjectId: String, episodeId: String): Long =
        if (handoffVersions.isEmpty()) 0L else
            (handoffVersions[subjectId to ""] ?: 0L) + (handoffVersions[subjectId to episodeId] ?: 0L)

    fun ownedProgress(subjectId: String, episodeId: String): AnimeWatchProgress? {
        val explicit = progress[episodeId]
        if (explicit != null) return explicit.takeIf { (it.subjectId == subjectId ||
            it.subjectId.isBlank() && legacyProgressOwners[episodeId] == subjectId) &&
            it.updatedAt > (clearedHistoryAt[subjectId] ?: -1L) }
        if (entries[subjectId]?.resume?.episodeId != episodeId) return null
        return legacyResumeOffsets[episodeId]?.takeIf { it.subjectId == subjectId }
    }

    // The library observer and every work opening share this proof. A detail change
    // cannot invalidate explicit ownership, but a new immutable store snapshot can.
    val directProgress by lazy {
        progress.values.all { row -> row.subjectId.isNotBlank() && row.subjectId in entries &&
            row.updatedAt > (clearedHistoryAt[row.subjectId] ?: -1L) }
    }

    // Build the legacy claims once per snapshot, including ambiguous claims. Never choose a
    // work by the order of its entry or remove a shared legacy key on behalf of one work.
    val unassignedEpisodes by lazy { progress.filterValues { it.subjectId.isBlank() }.keys }
    val legacyProgressOwners: Map<String, String?> by lazy {
        val keys = unassignedEpisodes
        if (keys.isEmpty()) return@lazy emptyMap()
        val owners = mutableMapOf<String, String?>()
        for ((id, entry) in entries) {
            fun claim(episode: String) {
                if (episode in keys) owners[episode] = if (episode in owners && owners[episode] != id) null else id
            }
            entry.resume?.episodeId?.let(::claim)
            entry.completedEpisodeIds.forEach(::claim)
            entry.catalogDetail?.episodes?.forEach { if (it.subjectId == id) claim(it.id) }
        }
        owners
    }

    val bindingsBySubject by lazy { bindings.groupBy { it.subjectId } }

    // Derived from this immutable snapshot only; never serialize it as an episode checkpoint.
    val legacyResumeOffsets: Map<String, AnimeWatchProgress> by lazy {
        if (readUnavailable) return@lazy emptyMap()
        val claims = mutableMapOf<String, AnimeWatchProgress?>()
        for ((subjectId, entry) in entries) {
            val resume = entry.resume ?: continue
            val episodeId = resume.episodeId
            if (episodeId.isBlank() || episodeId in progress) continue
            // Do not elect one owner when more than one work claims the same missing slot.
            claims[episodeId] = if (episodeId in claims) null else resume.takeIf {
                subjectId.isNotBlank() && entry.subject.id == subjectId && it.subjectId == subjectId &&
                    !it.completed && it.positionMs > 0L && it.updatedAt > (clearedHistoryAt[subjectId] ?: -1L)
            }
        }
        claims.mapNotNull { (episodeId, resume) -> resume?.let { episodeId to it } }.toMap()
    }
}

/** One atomic document owns watch state and reviewed associations, including their undo receipt. */
internal class AnimeLibraryStore private constructor(context: PlatformContext, scope: CoroutineScope) {
    private val file = StorageAtomicFile(StorageFile(context.filesDir, "anime-library.json"))
    private val writer = Mutex()
    private val ready = CompletableDeferred<Unit>()
    private var readFailure: Throwable? = null
    private val mutableState = MutableStateFlow(AnimeLibraryState())
    val state = mutableState.asStateFlow()
    private var lanLedger: String? = null
    private val lanRevision = atomic(0L)
    private val mutableLanRevision = MutableStateFlow(0L)
    val lanReadingRevision = mutableLanRevision.asStateFlow()
    private val observationOrder = atomic(0L)
    // Only the writer reads or advances these counters. Empty episode = the work's
    // recent pointer, which is independent of each episode's last good position.
    private val committedObservations = mutableMapOf<Pair<String, String>, Long>()

    init {
        scope.launch {
            try {
                mutableState.value = withContext(Dispatchers.IO) {
                    if (!file.baseFile.exists() && !StorageFile(file.baseFile.path + ".bak").exists())
                        AnimeLibraryState()
                    else decode(JSONObject(file.openRead().use { it.bufferedReader().readText() }), loadLedger = true)
                }
            } catch (failure: Exception) {
                // A damaged file is retained. No mutation may overwrite it with an empty library.
                readFailure = failure
                mutableState.value = AnimeLibraryState(readUnavailable = true)
            } finally { ready.complete(Unit) }
        }
    }

    suspend fun awaitLoaded() { ready.await() }

    /** An empty state is evidence about saved ownership only after a successful initial read. */
    fun loadedReadableSnapshot(): AnimeLibraryState? =
        if (ready.isCompleted) state.value.takeUnless { it.readUnavailable } else null

    suspend fun awaitReady() {
        ready.await()
        check(readFailure == null) { "本地追番记录读取失败，原文件已保留；当前不能保存修改。请检查存储空间或通过备份恢复。" }
    }

    suspend fun edit(
        subject: AnimeSubject,
        expectedRevision: Long? = null,
        rememberUndo: Boolean = true,
        editBindings: (List<AnimeSourceBinding>) -> List<AnimeSourceBinding> = { it },
        transform: (AnimeLibraryEntry) -> AnimeLibraryEntry = { it },
    ): AnimeLibraryEntry {
        return editInternal(subject, expectedRevision, rememberUndo, editBindings, transform, sessionAllowed = false)
    }

    /** Online identity discovery may continue without claiming to recover any old user choices. */
    suspend fun editPlaybackAssociation(
        subject: AnimeSubject,
        editBindings: (List<AnimeSourceBinding>) -> List<AnimeSourceBinding>,
        transform: (AnimeLibraryEntry) -> AnimeLibraryEntry = { it },
    ): AnimeLibraryEntry = editInternal(subject, null, false, editBindings, transform, sessionAllowed = true)

    private suspend fun editInternal(
        subject: AnimeSubject, expectedRevision: Long?, rememberUndo: Boolean,
        editBindings: (List<AnimeSourceBinding>) -> List<AnimeSourceBinding>,
        transform: (AnimeLibraryEntry) -> AnimeLibraryEntry, sessionAllowed: Boolean,
    ): AnimeLibraryEntry {
        val epoch = state.value.restoreEpoch
        if (sessionAllowed) awaitLoaded() else awaitReady()
        return writer.withLock {
            val before = mutableState.value
            check(before.restoreEpoch == epoch) { "番剧记录已恢复，请重新核对后操作。" }
            val previous = before.entries[subject.id]
            val current = previous ?: AnimeLibraryEntry(subject)
            check(expectedRevision == null || current.revision == expectedRevision) {
                "这部番的本地记录已变化，请重新核对后应用。"
            }
            val changed = transform(current).copy(
                subject = subject, revision = current.revision + 1L, updatedAt = wallTimeMillis())
            require(changed.subject.id == subject.id)
            validateCatalogueEntry(changed)
            val bindings = editBindings(before.bindings.filter { it.subjectId == subject.id })
            require(bindings.all { it.subjectId == subject.id })
            if (subject.canonicalDoubanId() != null) require(bindings.all { binding ->
                binding.episodeMappings.keys.all { catalogueEpisodeKey(subject, it) }
            }) { "豆瓣来源映射与本地剧集身份不一致。" }
            require(bindings.map { it.catalog.sourceId }.distinct().size == bindings.size)
            val next = before.copy(
                entries = before.entries + (subject.id to changed),
                bindings = before.bindings.filterNot { it.subjectId == subject.id } + bindings,
                undo = if (rememberUndo) AnimeUndo(subject.id, previous,
                    before.bindings.filter { it.subjectId == subject.id }, changed.revision) else before.undo,
            )
            if (readFailure != null) {
                check(sessionAllowed)
                lanRevision.incrementAndGet()
                mutableState.value = next
            } else persist(next)
            changed
        }
    }

    suspend fun checkpoint(
        subject: AnimeSubject,
        progress: AnimeWatchProgress,
        isCurrent: () -> Boolean,
    ): Boolean = checkpoint(subject, progress, null, isCurrent)

    internal fun observePlayback(epoch: Long, handoff: Long) =
        AnimePlaybackWrite(epoch, handoff, observationOrder.incrementAndGet())

    internal suspend fun checkpoint(
        subject: AnimeSubject,
        progress: AnimeWatchProgress,
        observed: AnimePlaybackWrite?,
        isCurrent: () -> Boolean,
    ): Boolean {
        awaitLoaded()
        if (state.value.readUnavailable) return false
        if (subject.canonicalDoubanId() != null) require(progress.subjectId == subject.id &&
            catalogueEpisodeKey(subject, progress.episodeId)) { "豆瓣观看位置与本地剧集身份不一致。" }
        return writer.withLock {
            if (!isCurrent()) return@withLock false
            val before = mutableState.value
            val key = subject.id to progress.episodeId
            val recentKey = subject.id to ""
            if (progress.episodeId.isBlank() || before.readUnavailable) return@withLock false
            if (observed != null && (observed.epoch != before.restoreEpoch ||
                    observed.handoff != before.handoffVersion(subject.id, progress.episodeId) ||
                    observed.order <= (committedObservations[key] ?: 0L))) return@withLock false
            if (progress.updatedAt <= (before.clearedHistoryAt[subject.id] ?: -1L) ||
                progress.updatedAt <= (before.clearedEpisodes[key] ?: -1L)) return@withLock false
            val entry = before.entries[subject.id] ?: AnimeLibraryEntry(subject)
            val previous = before.progress[progress.episodeId]
            if (progress.subjectId != subject.id) return@withLock false
            if (previous != null && previous.subjectId != subject.id) {
                if (previous.subjectId.isNotBlank()) return@withLock false
                // A fresh verified playback may fill an unclaimed legacy slot, never a disputed one.
                val owners = before.legacyProgressOwners
                if (progress.episodeId in owners && owners[progress.episodeId] != subject.id) return@withLock false
            }
            if (observed == null && previous != null && previous.updatedAt > progress.updatedAt) return@withLock false
            val completed = entry.completedEpisodeIds + if (progress.completed) setOf(progress.episodeId) else emptySet()
            // Peer clocks can run ahead. Once the user has accepted the exact handoff,
            // use local observation order, never a synthetic future wall time. A late
            // final flush for the previous episode can save its own slot only.
            val promote = if (observed != null) observed.order > (committedObservations[recentKey] ?: 0L)
                else entry.resume?.let { it.updatedAt < progress.updatedAt ||
                    it.updatedAt == progress.updatedAt && it.episodeId == progress.episodeId } != false
            val changed = entry.copy(
                subject = if (entry.updatedAt > progress.updatedAt) entry.subject else subject,
                resume = if (promote) progress else entry.resume, completedEpisodeIds = completed,
                updatedAt = maxOf(entry.updatedAt, progress.updatedAt),
                revision = entry.revision + if (completed != entry.completedEpisodeIds) 1L else 0L,
            )
            withContext(NonCancellable) {
                persist(before.copy(entries = before.entries + (subject.id to changed),
                    progress = before.progress + (progress.episodeId to progress),
                    clearedEpisodes = if (key in before.clearedEpisodes) before.clearedEpisodes - key else before.clearedEpisodes))
                if (observed != null) {
                    committedObservations[key] = observed.order
                    if (promote) committedObservations[recentKey] = observed.order
                }
            }
            true
        }
    }

    suspend fun recordVisibleWatchTime(cursor: AnimeWatchTimeCursor, observed: AnimeVisibleWatch) {
        awaitLoaded()
        writer.withLock {
            val before = mutableState.value
            if (before.readUnavailable || before.restoreEpoch != cursor.restoreEpoch ||
                before.clearedHistoryAt[cursor.subjectId] != cursor.clearedAt ||
                observed.millis <= cursor.savedThroughMillis) return@withLock
            val entry = before.entries[cursor.subjectId] ?: return@withLock
            val elapsed = observed.millis - cursor.savedThroughMillis
            val increment = minOf(elapsed, Long.MAX_VALUE - entry.visibleWatchMillis)
            // Disk publication and cursor consumption must not separate on cancellation.
            withContext(NonCancellable + Dispatchers.IO) {
                val days = observed.days()
                val updated = entry.copy(visibleWatchMillis = entry.visibleWatchMillis + increment,
                    visibleWatchDays = mergeObservedDays(entry.visibleWatchDays, days, cursor.savedDays, increment))
                persist(before.copy(entries = before.entries + (cursor.subjectId to updated)))
                cursor.savedThroughMillis = observed.millis
                cursor.savedDays = days
            }
        }
    }

    suspend fun setTrackingTarget(subjectId: String, providerId: String, ownerId: String, remoteId: String,
        isCurrent: () -> Boolean = { true }) {
        val epoch = state.value.restoreEpoch
        awaitReady()
        writer.withLock {
            val before = mutableState.value
            check(before.restoreEpoch == epoch && isCurrent()) { "作品、资料关联或本地记录已经变化，请重新核对追番目标。" }
            persist(before.copy(trackingTargets = before.trackingTargets +
                (trackingKey(subjectId, providerId, ownerId) to remoteId)))
        }
    }

    fun trackingTarget(subjectId: String, providerId: String, ownerId: String): String? =
        mutableState.value.trackingTargets[trackingKey(subjectId, providerId, ownerId)]

    fun progressFor(subjectId: String, episodeId: String): AnimeWatchProgress? =
        mutableState.value.ownedProgress(subjectId, episodeId)

    suspend fun setCloudPreference(value: CloudPreference) = update { it.copy(cloudPreference = value) }

    /** A removed account must not overwrite a newer preference or the other sorting fields. */
    suspend fun clearCloudPreferredAccount(accountId: String) = update { before ->
        if (before.cloudPreference.accountId == accountId)
            before.copy(cloudPreference = before.cloudPreference.copy(accountId = ""))
        else before
    }

    suspend fun confirmCloudMapping(subject: AnimeSubject, episodeId: String, portableKey: String) =
        confirmCloudMapping(subject, episodeId, portableKey, null)

    internal suspend fun confirmCloudMapping(subject: AnimeSubject, episodeId: String, portableKey: String,
        selected: AnimeDriveSelection?) = update { before ->
        if (selected != null) {
            require(selected.episode.subjectId == subject.id && selected.episode.id == episodeId)
            selected.checkCurrent(before, assigning = portableKey)
        }
        require(episodeId.isNotBlank() && portableKey.matches(Regex("[a-f0-9]{64}")))
        if (subject.canonicalDoubanId() != null) require(catalogueEpisodeKey(subject, episodeId))
        val old = before.confirmedCloudMappings[subject.id].orEmpty()
        val corrected = old.filterValues { it != portableKey } + (episodeId to portableKey)
        val entries = if (subject.id in before.entries) before.entries else
            before.entries + (subject.id to AnimeLibraryEntry(subject))
        before.copy(entries = entries, confirmedCloudMappings = before.confirmedCloudMappings + (subject.id to corrected))
    }

    internal suspend fun lanReadingJournal(): String? = writer.withLock { lanLedger }

    suspend fun captureLanReading(): LanLibrarySnapshot {
        awaitReady()
        return writer.withLock { captureAnimeReading(mutableState.value, lanRevision.value, lanLedger) }
    }

    suspend fun applyLanReading(snapshot: LanLibrarySnapshot, books: Map<String, LanReadingBook>,
        projection: Map<String, LanReadingItem>, ledger: String, current: () -> Boolean): Boolean {
        awaitReady()
        return writer.withLock {
            if (lanRevision.value != snapshot.revision) return@withLock false
            val before = mutableState.value
            val after = projectAnimeReading(before, snapshot, books, projection).protectEpisodeEdits(before)
            check(current()) { "同步范围或设备授权已改变。" }
            if (before != after || lanLedger != ledger) persist(after, ledger, notifyLan = false)
            true
        }
    }

    /** POSITION and RECENT already have their own versions. A late END from an old
     * player must not restore a watched mark the user just removed on another device.
     * Likewise keep a changed file assignment separate from the old file's timeline. */
    private fun AnimeLibraryState.protectEpisodeEdits(before: AnimeLibraryState): AnimeLibraryState {
        if (this === before) return this
        val edits = mutableMapOf<Pair<String, String>, AnimeHandoffChange>()
        for ((id, entry) in entries) {
            val original = before.entries[id]
            if (entry === original) continue
            val watched = entry.completedEpisodeIds
            val oldWatched = original?.completedEpisodeIds.orEmpty()
            if (watched != oldWatched) {
                for (episode in watched - oldWatched) edits[id to episode] = AnimeHandoffChange.WATCHED
                for (episode in oldWatched - watched) edits[id to episode] = AnimeHandoffChange.UNWATCHED
            }
            val files = confirmedCloudMappings[id].orEmpty()
            val oldFiles = before.confirmedCloudMappings[id].orEmpty()
            if (files != oldFiles) for (episode in files.keys + oldFiles.keys) {
                if (files[episode] != oldFiles[episode]) edits[id to episode] = AnimeHandoffChange.DRIVE_FILE
            }
        }
        if (edits.isEmpty()) return this
        val versions = handoffVersions.toMutableMap()
        val changes = handoffChanges.toMutableMap()
        for ((key, change) in edits) {
            val version = handoffVersion(key.first, key.second)
            if (version != before.handoffVersion(key.first, key.second)) continue
            versions[key] = (versions[key] ?: 0L) + 1L
            changes[key] = (version + 1L) to change
        }
        return copy(handoffVersions = versions, handoffChanges = changes)
    }

    suspend fun updateSettings(change: (AnimePlaybackSettings) -> AnimePlaybackSettings) =
        update { it.copy(settings = change(it.settings).validate()) }

    suspend fun updateEpisodeSkips(subject: AnimeSubject?, epoch: Long, previous: AnimeEpisodeSkips?,
        value: AnimeEpisodeSkips?, isCurrent: () -> Boolean) = update { before ->
        check(isCurrent() && before.restoreEpoch == epoch && !before.readUnavailable) {
            "播放或资料已变化，请重新打开片头与片尾设置。"
        }
        if (subject == null) {
            check(previous == before.settings.defaultSkips && value != null) { "全局设置已变化，请重新确认。" }
            before.copy(settings = before.settings.copy(skipOpeningSeconds = value.openingSeconds,
                skipEndingSeconds = value.endingSeconds).validate())
        } else {
            val entry = before.entries[subject.id] ?: AnimeLibraryEntry(subject)
            check(entry.episodeSkips == previous) { "本番的跳过设置已变化，请重新确认。" }
            // Playback preferences must not move the work up the shelf or invalidate tracking reviews.
            before.copy(entries = before.entries + (subject.id to entry.copy(episodeSkips = value)))
        }
    }

    suspend fun setDiscoveryColumns(columns: Int) = update {
        require(columns >= 0) { "列数不能小于零。" }
        it.copy(discoveryColumns = columns)
    }

    suspend fun rememberSearch(query: String) = update {
        val text = query.trim()
        if (text.length !in 1..200 || it.searchHistory.firstOrNull() == text) it
        else it.copy(searchHistory = listOf(text) + it.searchHistory.filterNot { old -> old.equals(text, ignoreCase = true) })
    }

    suspend fun clearSearchHistory() = update { it.copy(searchHistory = emptyList()) }

    suspend fun removeSearchHistory(query: String) = update { before ->
        val term = query.trim()
        // Remove the complete case-insensitive entry represented by one chip in MediaSearchDraft.
        if (term.isEmpty()) before else before.copy(
            searchHistory = before.searchHistory.filterNot { it.equals(term, ignoreCase = true) })
    }

    suspend fun dismissResume(subjectId: String) = update { before ->
        val progress = before.entries[subjectId]?.resume
        if (progress == null) before else before.copy(dismissedResume = before.dismissedResume + (subjectId to progress.updatedAt))
    }

    /** Visibility belongs to one checkpoint. Playback, history removal or a restore may race a sheet action. */
    suspend fun setResumeHidden(subjectId: String, expected: AnimeWatchProgress, restoreEpoch: Long, hidden: Boolean) =
        update { before ->
            val entry = before.entries[subjectId]
            check(!before.readUnavailable && before.restoreEpoch == restoreEpoch &&
                entry != null && entry.subject.id == subjectId && entry.resume == expected && expected.episodeId.isNotBlank() &&
                (expected.subjectId.isBlank() || expected.subjectId == subjectId) &&
                expected.updatedAt > (before.clearedHistoryAt[subjectId] ?: -1L)) {
                "观看进度已变化，请按最新记录重试。"
            }
            val dismissed = if (hidden) before.dismissedResume + (subjectId to expected.updatedAt)
                else before.dismissedResume - subjectId
            before.copy(dismissedResume = dismissed)
        }

    /** One checkpoint owns no share of the work's cumulative visible time or watched flags. */
    suspend fun clearEpisodeHistory(subjectId: String, episode: AnimeWatchProgress, isCurrent: () -> Boolean) = update { before ->
        val entry = before.entries[subjectId]
        val id = episode.episodeId
        val raw = before.progress[id]
        val sameCheckpoint = if (raw == null) entry?.resume == episode else
            raw.copy(subjectId = subjectId) == episode.copy(subjectId = subjectId) &&
                (raw.subjectId == subjectId || raw.subjectId.isBlank() && before.legacyProgressOwners[id] == subjectId)
        check(entry != null && isCurrent() && sameCheckpoint) { "这集的记录已变化，原记录已保留。" }
        val progress = if (raw == null) before.progress else before.progress - id
        val latest = entry.resume?.episodeId == id
        val resume = if (!latest) entry.resume else progress.values.asSequence()
            .filter { (it.subjectId == subjectId || it.subjectId.isBlank() && before.legacyProgressOwners[it.episodeId] == subjectId) &&
                it.updatedAt > (before.clearedHistoryAt[subjectId] ?: -1L) }
            .maxWithOrNull(compareBy<AnimeWatchProgress> { it.updatedAt }.thenByDescending { it.episodeId })
        before.copy(
            entries = before.entries + (subjectId to entry.copy(resume = resume)),
            progress = progress,
            dismissedResume = if (latest) before.dismissedResume - subjectId else before.dismissedResume,
            clearedEpisodes = before.clearedEpisodes + ((subjectId to id) to wallTimeMillis()),
            undo = before.undo?.takeUnless { it.subjectId == subjectId },
        )
    }

    suspend fun clearWatchHistory(subjectId: String, removeEntry: Boolean = false,
        isCurrent: () -> Boolean = { true }) = update { before ->
        check(isCurrent()) { "观看记录已变化，新的观看记录已保留。" }
        val entry = before.entries[subjectId] ?: return@update before
        val previousClear = before.clearedHistoryAt[subjectId] ?: -1L
        val now = wallTimeMillis()
        val clearedAt = if (previousClear == Long.MAX_VALUE) now else maxOf(now, previousClear + 1L)
        before.copy(entries = if (removeEntry) before.entries - subjectId else before.entries +
            (subjectId to entry.copy(resume = null, visibleWatchMillis = 0L, visibleWatchDays = emptyMap(), revision = entry.revision + 1, updatedAt = now)),
            progress = before.progress.filterValues { it.subjectId != subjectId &&
                !(it.subjectId.isBlank() && before.legacyProgressOwners[it.episodeId] == subjectId) },
            clearedEpisodes = before.clearedEpisodes.filterKeys { it.first != subjectId },
            bindings = if (removeEntry) before.bindings.filterNot { it.subjectId == subjectId } else before.bindings,
            trackingTargets = if (removeEntry) before.trackingTargets.filterKeys {
                JSONObject(it).optString("subject") != subjectId
            } else before.trackingTargets,
            confirmedCloudMappings = if (removeEntry) before.confirmedCloudMappings - subjectId else before.confirmedCloudMappings,
            dismissedResume = before.dismissedResume - subjectId,
            clearedHistoryAt = before.clearedHistoryAt + (subjectId to clearedAt),
            undo = before.undo?.takeUnless { it.subjectId == subjectId })
    }

    suspend fun exportBackup(): JSONObject {
        awaitReady()
        return writer.withLock {
            val state = mutableState.value
            JSONObject(encode(state.copy(undo = null, cloudPreference = state.cloudPreference.copy(accountId = ""))))
        }
    }

    internal fun validateBackup(document: JSONObject): AnimeBackupCounts = decode(document).backupCounts()

    internal suspend fun reviewRestore(): ReadingBackupGuard = withContext(Dispatchers.IO) {
        // An explicit restore may repair a failed initial read. Do not report that as an empty library.
        ready.await()
        val (local, revision) = writer.withLock {
            mutableState.value.takeUnless { readFailure != null || it.readUnavailable } to lanRevision.value
        }
        // Count immutable records off the writer. The revision also includes ledger-only
        // sync writes and playback associations made in a read-fault session.
        ReadingBackupGuard(ReadingBackupPart.ANIME, local?.backupCounts()?.summary) { lanRevision.value == revision }
    }

    internal suspend fun restoreBackup(document: JSONObject, guard: ReadingBackupGuard) {
        val snapshot = JSONObject(document.toString())
        val validated = decode(snapshot)
        ready.await()
        writer.withLock {
            guard.verify(ReadingBackupPart.ANIME)
            // Publication and clearing the read fault are one commit even if the caller leaves.
            withContext(NonCancellable) {
                val local = mutableState.value
                // Earlier exports may predate these preferences. A missing section carries
                // no request to reset a local choice or transfer a device account.
                persist(validated.copy(undo = null, restoreEpoch = local.restoreEpoch + 1,
                    settings = if (snapshot.isNull("settings")) local.settings else validated.settings,
                    cloudPreference = if (snapshot.isNull("cloudPreference")) local.cloudPreference
                        else validated.cloudPreference.copy(accountId = local.cloudPreference.accountId)))
                committedObservations.clear()
                readFailure = null
            }
        }
    }

    private suspend fun update(transform: (AnimeLibraryState) -> AnimeLibraryState) {
        val epoch = state.value.restoreEpoch
        awaitReady()
        writer.withLock {
            val before = mutableState.value
            check(before.restoreEpoch == epoch) { "番剧记录已恢复，请重新核对后操作。" }
            val next = transform(before)
            if (next != before) persist(next)
        }
    }

    suspend fun undo(expected: AnimeUndo? = null): Boolean {
        awaitReady()
        return writer.withLock {
            val before = mutableState.value
            val undo = before.undo ?: return@withLock false
            if (expected != null && undo !== expected) return@withLock false
            val current = before.entries[undo.subjectId] ?: return@withLock false
            if (current.revision != undo.expectedRevision) return@withLock false
            // Position and viewing time belong to playback, not to the reviewed field/mapping edit.
            val restored = (undo.before ?: AnimeLibraryEntry(current.subject)).copy(
                subject = current.subject, resume = current.resume, updatedAt = wallTimeMillis(),
                revision = current.revision + 1L, visibleWatchMillis = current.visibleWatchMillis, visibleWatchDays = current.visibleWatchDays,
                episodeSkips = current.episodeSkips,
            )
            persist(before.copy(entries = before.entries + (undo.subjectId to restored),
                bindings = before.bindings.filterNot { it.subjectId == undo.subjectId } + undo.bindings,
                undo = null))
            true
        }
    }

    /** Once publication begins it must finish before another writer can observe the new revision. */
    private suspend fun persist(
        next: AnimeLibraryState, ledger: String? = lanLedger, notifyLan: Boolean = true,
    ) = withContext(NonCancellable + Dispatchers.IO) {
        val before = mutableState.value
        val bytes = encode(next, ledger).encodeToByteArray()
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw IllegalStateException("追番记录未能保存，旧记录仍然保留。请检查存储空间后重试。", failure)
        }
        lanLedger = ledger
        val revision = lanRevision.incrementAndGet()
        mutableState.value = next
        if (notifyLan && (before.progress !== next.progress || before.confirmedCloudMappings !== next.confirmedCloudMappings ||
            before.cloudPreference != next.cloudPreference || before.entries !== next.entries &&
            (before.entries.keys != next.entries.keys || next.entries.any { (id, item) ->
                val old = before.entries[id]
                old == null || item.followed != old.followed || item.status != old.status ||
                    item.completedEpisodeIds != old.completedEpisodeIds || item.resume != old.resume
            }))) mutableLanRevision.value = revision
    }

    private fun encode(state: AnimeLibraryState, ledger: String? = null): String = JSONObject()
        .put("cloudPreference", encodeCloudPreference(state.cloudPreference).put("account", state.cloudPreference.accountId))
        .put("cloudMappings", JSONObject().apply {
            state.confirmedCloudMappings.forEach { (work, mappings) -> put(work, JSONObject(mappings)) }
        })
        .apply { ledger?.let { put("lanLedger", it) } }
        .put("format", 1)
        .put("entries", JSONArray(state.entries.values.map(::encodeEntry)))
        .put("bindings", JSONArray(state.bindings.map(::encodeBinding)))
        .put("progress", JSONArray(state.progress.values.map(::encodeProgress)))
        .put("trackingTargets", JSONObject(state.trackingTargets))
        .put("settings", encodeSettings(state.settings))
        .put("searchHistory", JSONArray(state.searchHistory))
        .put("dismissedResume", JSONObject(state.dismissedResume))
        .put("clearedHistoryAt", JSONObject(state.clearedHistoryAt))
        .put("discoveryColumns", state.discoveryColumns)
        .apply {
            state.undo?.let { undo ->
                put("undo", JSONObject().put("subjectId", undo.subjectId)
                    .put("revision", undo.expectedRevision).put("before", undo.before?.let(::encodeEntry))
                    .put("bindings", JSONArray(undo.bindings.map(::encodeBinding))))
            }
        }.toString()

    // Missing fields are valid in older libraries. A present value of the wrong shape
    // must not be treated as an instruction to clear history, settings or a resume point.
    private fun JSONObject.optionalObject(key: String) = if (isNull(key)) null else getJSONObject(key)
    private fun JSONObject.optionalArray(key: String) = if (isNull(key)) null else getJSONArray(key)

    private fun decode(json: JSONObject, loadLedger: Boolean = false): AnimeLibraryState {
        check(json.getDouble("format") == 1.0) { "追番记录版本无法识别。" }
        val entryRows = objects(json.getJSONArray("entries")).map(::decodeEntry)
        val entries = entryRows.associateBy { it.subject.id }
        require(entries.size == entryRows.size) { "备份中存在重复的番剧身份。" }
        require(entries.values.all { entry -> entry.resume?.let {
            it.subjectId.isEmpty() || it.subjectId == entry.subject.id
        } != false }) { "续看记录属于另一部番，请检查备份。" }
        val bindings = objects(json.getJSONArray("bindings")).map(::decodeBinding)
        require(bindings.all { it.subjectId in entries && it.catalog.sourceId.isNotBlank() && it.catalog.id.isNotBlank() })
        require(bindings.map { it.subjectId to it.catalog.sourceId }.distinct().size == bindings.size)
        require(bindings.all { binding ->
            val subject = entries.getValue(binding.subjectId).subject
            subject.canonicalDoubanId() == null || binding.episodeMappings.keys.all { catalogueEpisodeKey(subject, it) }
        }) { "豆瓣来源映射与本地剧集身份不一致。" }
        require(bindings.groupBy { it.subjectId }.all { (subjectId, subjectBindings) ->
            val subject = entries.getValue(subjectId).subject
            val source = subject.externalIds["native-source"]
            if (source == null) true else {
                // Other sources are associations, not intrinsic owners. Keep the exact native
                // anchor while accepting the cross-source bindings our aggregator persists.
                val owner = subjectBindings.singleOrNull { it.catalog.sourceId == source }
                owner != null && subject.id ==
                    "native:$source:${dev.mangaflow.anime.sources.animeHash(owner.catalog.id + "\n" + owner.catalog.url)}"
            }
        }) { "原始来源绑定与条目身份不一致。" }

        val progressRows = objects(json.getJSONArray("progress")).map(::decodeProgress)
        val progress = progressRows.associateBy { it.episodeId }
        require(progress.size == progressRows.size && progress.values.all { it.episodeId.isNotBlank() &&
            (it.subjectId.isEmpty() || it.subjectId in entries) })
        require(progress.values.all { row ->
            val owner = entries[row.subjectId]?.subject
            if (row.episodeId.startsWith("douban:") || owner?.canonicalDoubanId() != null)
                owner != null && owner.canonicalDoubanId() != null && catalogueEpisodeKey(owner, row.episodeId)
            else true
        }) { "豆瓣观看位置与所属作品不一致。" }
        require(entries.values.all { entry -> entry.resume?.let { resume ->
            progress[resume.episodeId]?.let { it.subjectId.isEmpty() || it.subjectId == entry.subject.id } != false
        } != false }) { "观看位置与所属番剧不一致。" }
        val targets = json.optionalObject("trackingTargets") ?: JSONObject()
        val undo = json.optionalObject("undo")?.let {
            AnimeUndo(it.getString("subjectId"), it.optionalObject("before")?.let(::decodeEntry),
                objects(it.getJSONArray("bindings")).map(::decodeBinding), it.getLong("revision"))
        }
        val dismissed = json.optionalObject("dismissedResume") ?: JSONObject()
        val cleared = json.optionalObject("clearedHistoryAt") ?: JSONObject()
        val cloud = json.optionalObject("cloudPreference")
        val mappings = json.optionalObject("cloudMappings") ?: JSONObject()
        val decoded = AnimeLibraryState(entries, bindings, progress,
            targets.keys().asSequence().associateWith { key ->
                val target = JSONObject(key)
                require(target.getString("subject").isNotBlank() && target.getString("provider").isNotBlank() &&
                    target.getString("owner").isNotBlank())
                targets.getString(key)
            }, undo,
            cloudPreference = cloud?.let { decodeCloudPreference(it).copy(accountId = it.optString("account")) }
                ?: CloudPreference(),
            confirmedCloudMappings = mappings.keys().asSequence().filter { it in entries }.associateWith { work ->
                val mapping = mappings.getJSONObject(work)
                mapping.keys().asSequence().associateWith { episode ->
                    mapping.getString(episode).also { require(it.matches(Regex("[a-f0-9]{64}"))) }
                }
            },
            settings = json.optionalObject("settings")?.let(::decodeSettings) ?: AnimePlaybackSettings(),
            searchHistory = strings(json.optionalArray("searchHistory") ?: JSONArray()).filter { it.isNotBlank() }.distinct(),
            dismissedResume = dismissed.keys().asSequence().associateWith { dismissed.getLong(it) },
            clearedHistoryAt = cleared.keys().asSequence().associateWith { cleared.getLong(it) },
            discoveryColumns = if (json.isNull("discoveryColumns")) null else json.getInt("discoveryColumns")
                .also { require(it >= 0) { "发现页列数无效。" } })
        // A later repair must never carry a journal out of a document whose remaining fields failed validation.
        if (loadLedger) lanLedger = json.optString("lanLedger", null)
        return decoded
    }

    private fun encodeEntry(entry: AnimeLibraryEntry) = JSONObject()
        .put("subject", encodeSubject(entry.subject)).put("status", entry.status.name)
        .put("followed", entry.followed).put("completed", JSONArray(entry.completedEpisodeIds.toList()))
        .put("resume", entry.resume?.let(::encodeProgress)).put("updated", entry.updatedAt)
        .put("revision", entry.revision).put("folder", entry.folder).put("pinned", entry.pinned)
        .put("excludedSourceIds", JSONArray(entry.excludedSourceIds.sorted()))
        .put("preferredPlaybackSourceId", entry.preferredPlaybackSourceId.orEmpty())
        .put("episodeSkips", entry.episodeSkips?.let {
            JSONObject().put("opening", it.openingSeconds).put("ending", it.endingSeconds)
        })
        .put("nativeMetadata", entry.nativeMetadata?.let(::encodeSubject))
        .put("metadataAutoMatchDisabled", entry.metadataAutoMatchDisabled)
        .put("catalogDetail", entry.catalogDetail?.let(AnimeDocumentCodec::detail))
        .put("visibleWatchMillis", entry.visibleWatchMillis.takeIf { it > 0L })
        .put("visibleWatchDays", entry.visibleWatchDays.takeIf { it.isNotEmpty() }?.let { JSONObject(it) })

    private fun decodeEntry(json: JSONObject) = AnimeLibraryEntry(
        subject = decodeSubject(json.getJSONObject("subject")),
        status = AnimeWatchStatus.valueOf(json.getString("status")),
        followed = json.getBoolean("followed"),
        completedEpisodeIds = strings(json.getJSONArray("completed")).toSet(),
        resume = json.optionalObject("resume")?.let(::decodeProgress),
        updatedAt = json.getLong("updated"), revision = json.getLong("revision"),
        folder = json.optString("folder"), pinned = json.optBoolean("pinned"),
        excludedSourceIds = json.optionalArray("excludedSourceIds")?.let { strings(it).toSet() } ?: emptySet(),
        preferredPlaybackSourceId = json.optString("preferredPlaybackSourceId").takeIf { it.length in 1..256 },
        episodeSkips = json.optionalObject("episodeSkips")?.let { AnimeEpisodeSkips(it.getInt("opening"), it.getInt("ending")) },
        nativeMetadata = json.optionalObject("nativeMetadata")?.let(::decodeSubject)
            ?.takeIf { it.canonicalBangumiId() != null },
        metadataAutoMatchDisabled = json.optBoolean("metadataAutoMatchDisabled"),
        catalogDetail = json.optionalObject("catalogDetail")?.let(AnimeDocumentCodec::detail),
        visibleWatchMillis = json.optLong("visibleWatchMillis").coerceAtLeast(0L),
        visibleWatchDays = dev.mangaflow.storage.readObservedDays(json.optionalObject("visibleWatchDays"), json.optLong("visibleWatchMillis")),
    ).also(::validateCatalogueEntry)

    private fun catalogueEpisodeKey(subject: AnimeSubject, episodeId: String): Boolean =
        Regex("${Regex.escape(subject.id)}:episode:[a-f0-9]{64}").matches(episodeId)

    private fun validateCatalogueEntry(entry: AnimeLibraryEntry) {
        val subject = entry.subject
        require(entry.nativeMetadata == null || entry.nativeMetadata.canonicalBangumiId() != null &&
            ("native-source" in subject.externalIds || subject.canonicalDoubanId() != null)) {
            "手工资料关联仅适用于原始来源或豆瓣作品，并须为有效 Bangumi 条目。"
        }
        if (subject.canonicalDoubanId() != null) require(
            entry.completedEpisodeIds.all { catalogueEpisodeKey(subject, it) } &&
                entry.resume?.let { it.subjectId == subject.id && catalogueEpisodeKey(subject, it.episodeId) } != false
        ) { "豆瓣观看记录与本地剧集身份不一致。" }
        entry.catalogDetail?.let { detail ->
            require(subject.canonicalDoubanId() != null && detail.subject.canonicalDoubanId() == subject.canonicalDoubanId() &&
                detail.subject.id == subject.id) { "持久作品目录与豆瓣主条目不一致。" }
            AnimeDocumentCodec.validateDetail(detail)
        }
    }

    private fun encodeSubject(subject: AnimeSubject) = AnimeDocumentCodec.subject(subject)
    private fun decodeSubject(json: JSONObject) = AnimeDocumentCodec.subject(json)

    private fun encodeBinding(binding: AnimeSourceBinding) = JSONObject().put("subject", binding.subjectId)
        .put("source", binding.catalog.sourceId).put("id", binding.catalog.id)
        .put("title", binding.catalog.title).put("url", binding.catalog.url)
        .put("cover", binding.catalog.coverUrl).put("year", binding.catalog.year)
        .put("count", binding.catalog.episodeCount).put("externalIds", JSONObject(binding.catalog.externalIds))
        .put("updateText", binding.catalog.updateText).put("ratingText", binding.catalog.ratingText)
        .put("episodes", JSONObject(binding.episodeMappings)).put("preferred", binding.preferred)
        .put("group", binding.selectedGroup).put("automatic", binding.automatic)
        .put("preferredExplicitly", binding.preferredExplicitly)

    private fun decodeBinding(json: JSONObject): AnimeSourceBinding {
        val ids = json.optionalObject("externalIds") ?: JSONObject()
        val mappings = json.getJSONObject("episodes")
        val preferred = json.optBoolean("preferred")
        val automatic = json.optBoolean("automatic", false)
        return AnimeSourceBinding(json.getString("subject"), AnimeSourceTitle(
            json.getString("source"), json.getString("id"), json.getString("title"), json.getString("url"),
            json.optString("cover"), if (json.isNull("year")) null else json.getInt("year"),
            if (json.isNull("count")) null else json.getInt("count"),
            ids.keys().asSequence().associateWith { ids.getString(it) },
            updateText = json.optString("updateText"), ratingText = json.optString("ratingText")),
            mappings.keys().asSequence().associateWith { mappings.getString(it) },
            preferred, json.optString("group", null), automatic = automatic,
            preferredExplicitly = preferred && json.optBoolean("preferredExplicitly", !automatic))
    }

    private fun encodeProgress(progress: AnimeWatchProgress) = JSONObject().put("episode", progress.episodeId)
        .put("asset", progress.assetId).put("source", progress.sourceId).put("position", progress.positionMs)
        .put("duration", progress.durationMs).put("updated", progress.updatedAt).put("completed", progress.completed)
        .put("subject", progress.subjectId)
        .put("localDownload", progress.localDownloadId)
        .put("episodeTitle", progress.episodeTitle).put("episodeNumber", progress.episodeNumber)
        .put("episodeKind", progress.episodeKind?.name).put("resumeLineKey", progress.resumeLineKey)

    private fun decodeProgress(json: JSONObject) = AnimeWatchProgress(
        json.getString("episode"), json.getString("asset"), json.getString("source"),
        json.getLong("position").coerceAtLeast(0L), json.getLong("duration").coerceAtLeast(0L),
        json.getLong("updated"), json.optBoolean("completed"), json.optString("subject"),
        json.optString("localDownload", null)?.also { require(it.matches(Regex("[a-f0-9]{64}"))) },
        episodeTitle = json.optString("episodeTitle"),
        episodeNumber = if (json.isNull("episodeNumber")) null else json.getDouble("episodeNumber").takeIf { it.isFinite() },
        episodeKind = json.optString("episodeKind").takeIf { it.isNotBlank() }?.let { name ->
            AnimeEpisodeKind.entries.firstOrNull { it.name == name }
        },
        resumeLineKey = json.optString("resumeLineKey").takeIf { ANIME_RESUME_LINE_KEY.matches(it) },
    )

    private fun encodeSettings(value: AnimePlaybackSettings) = JSONObject()
        .put("autoPlayNext", value.autoPlayNext).put("prepareNextEpisode", value.prepareNextEpisode)
        .put("skipOpeningSeconds", value.skipOpeningSeconds).put("skipEndingSeconds", value.skipEndingSeconds)
        .put("seekStepSeconds", value.seekStepSeconds)
        .put("longPressSpeed", value.longPressSpeed.toDouble()).put("backgroundAudio", value.backgroundAudio)
        .put("automaticSourceRecovery", value.automaticSourceRecovery)
        .put("bufferMinMs", value.bufferMinMs).put("bufferMaxMs", value.bufferMaxMs)
        .put("bufferRefillNearTarget", value.bufferRefillNearTarget)
        .put("bufferStartMs", value.bufferStartMs).put("bufferRebufferMs", value.bufferRebufferMs)
        .put("automaticRecoveryAttempts", value.automaticRecoveryAttempts)
        .put("videoEnhancement", value.videoEnhancement.name)
        .put("preferredSourceHeight", value.preferredSourceHeight)
        .put("bufferForwardMiB", value.bufferForwardMiB).put("bufferBackMiB", value.bufferBackMiB)
        .put("nextEpisodeLeadSeconds", value.nextEpisodeLeadSeconds)
        .put("nextEpisodeBufferSeconds", value.nextEpisodeBufferSeconds)
        .put("nextEpisodeCacheMiB", value.nextEpisodeCacheMiB)
        .put("predecodeNextEpisode", value.predecodeNextEpisode)
        .put("onlinePreparationSeconds", value.onlinePreparationSeconds)

    private fun decodeSettings(json: JSONObject): AnimePlaybackSettings {
        val defaults = AnimePlaybackSettings()
        return AnimePlaybackSettings(
            autoPlayNext = json.optBoolean("autoPlayNext", defaults.autoPlayNext),
            prepareNextEpisode = json.optBoolean("prepareNextEpisode", defaults.prepareNextEpisode),
            skipOpeningSeconds = json.optInt("skipOpeningSeconds", defaults.skipOpeningSeconds),
            skipEndingSeconds = json.optInt("skipEndingSeconds", defaults.skipEndingSeconds),
            seekStepSeconds = json.optString("seekStepSeconds").toIntOrNull()
                ?.takeIf { it > 0 } ?: defaults.seekStepSeconds,
            longPressSpeed = json.optDouble("longPressSpeed", defaults.longPressSpeed.toDouble()).toFloat(),
            backgroundAudio = json.optBoolean("backgroundAudio", defaults.backgroundAudio),
            automaticSourceRecovery = json.optBoolean("automaticSourceRecovery", defaults.automaticSourceRecovery),
            bufferMinMs = json.optInt("bufferMinMs", defaults.bufferMinMs),
            bufferMaxMs = json.optInt("bufferMaxMs", defaults.bufferMaxMs),
            bufferRefillNearTarget = json.optBoolean("bufferRefillNearTarget", defaults.bufferRefillNearTarget),
            bufferStartMs = json.optInt("bufferStartMs", defaults.bufferStartMs),
            bufferRebufferMs = json.optInt("bufferRebufferMs", defaults.bufferRebufferMs),
            automaticRecoveryAttempts = json.optInt("automaticRecoveryAttempts", defaults.automaticRecoveryAttempts),
            bufferForwardMiB = if (json.has("bufferForwardMiB") && !json.isNull("bufferForwardMiB")) json.getInt("bufferForwardMiB") else null,
            bufferBackMiB = if (json.has("bufferBackMiB") && !json.isNull("bufferBackMiB")) json.getInt("bufferBackMiB") else null,
            nextEpisodeLeadSeconds = if (json.has("nextEpisodeLeadSeconds") && !json.isNull("nextEpisodeLeadSeconds")) json.getInt("nextEpisodeLeadSeconds") else null,
            nextEpisodeBufferSeconds = if (json.has("nextEpisodeBufferSeconds") && !json.isNull("nextEpisodeBufferSeconds")) json.getInt("nextEpisodeBufferSeconds") else null,
            nextEpisodeCacheMiB = if (json.has("nextEpisodeCacheMiB") && !json.isNull("nextEpisodeCacheMiB")) json.getInt("nextEpisodeCacheMiB") else null,
            predecodeNextEpisode = json.optBoolean("predecodeNextEpisode", defaults.predecodeNextEpisode),
            onlinePreparationSeconds = if (json.has("onlinePreparationSeconds") && !json.isNull("onlinePreparationSeconds")) json.getInt("onlinePreparationSeconds") else null,
            preferredSourceHeight = json.optInt("preferredSourceHeight", defaults.preferredSourceHeight)
                .takeIf { it in listOf(0, 480, 720, 1080, 2160) } ?: defaults.preferredSourceHeight,
            videoEnhancement = AnimeVideoEnhancementMode.entries.firstOrNull {
                it.name == json.optString("videoEnhancement")
            } ?: defaults.videoEnhancement,
        ).validate()
    }

    private fun objects(array: JSONArray): List<JSONObject> = (0 until array.length()).map(array::getJSONObject)
    private fun strings(array: JSONArray): List<String> = (0 until array.length()).map(array::getString)
    private fun trackingKey(subjectId: String, providerId: String, ownerId: String): String =
        JSONObject().put("subject", subjectId).put("provider", providerId).put("owner", ownerId).toString()

    companion object {
        private val lock = StorageLock()
        private val instances = mutableMapOf<String, AnimeLibraryStore>()
        fun get(context: PlatformContext): AnimeLibraryStore = synchronized(lock) {
            instances.getOrPut(context.filesDir.path) { AnimeLibraryStore(context, ApplicationOperations.get(context).scope) }
        }
    }
}
