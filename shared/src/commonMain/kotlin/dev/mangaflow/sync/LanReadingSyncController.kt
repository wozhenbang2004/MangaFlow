package dev.mangaflow.sync

import dev.mangaflow.anime.AnimeLibraryStore
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.json.JSONObject
import dev.mangaflow.novel.NovelLibraryStore
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.formatDecimal
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.LibraryStore
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class LanReadingChoice(
    val id: String, val device: String, val position: String, val details: String,
    val temporary: Boolean, val deleted: Boolean,
)
internal enum class LanReviewArea(val label: String) { MANGA("漫画"), ANIME("番剧"), NOVEL("小说") }

internal data class LanReadingConflict(
    val record: LanReadingRecord, val title: String, val kind: String, val choices: List<LanReadingChoice>,
) {
    val key get() = record.key
    val area = when {
        record.identity.kind.anime -> LanReviewArea.ANIME
        record.identity.kind.novel -> LanReviewArea.NOVEL
        else -> LanReviewArea.MANGA
    }
    val work get() = area to record.identity.workId
    val hasDeletion = choices.any { it.deleted }
}
private data class LanConflictSelection(val reviewed: LanReadingRecord, val version: String, val generation: Long) {
    val key get() = reviewed.key
}
internal data class LanReadingSyncState(
    val supported: Boolean = true,
    val enabled: Boolean = false,
    val foreground: Boolean = false,
    val backgroundReceiving: Boolean = false,
    val active: Boolean = false,
    val devices: List<LanReadingDevice> = emptyList(),
    val pairingOpen: Boolean = false,
    val pairing: LanReadingPairing? = null,
    val inviteAttempt: LanInviteAttempt? = null,
    val invitation: LanReadingInvitation? = null,
    val conflicts: List<LanReadingConflict> = emptyList(),
    val resolvingKey: String? = null,
    val conflictNotice: String? = null,
    val busy: Boolean = false,
    val lastSyncAt: Long = 0L,
    val lastPushAt: Long = 0L,
    val error: String? = null,
    val animeEnabled: Boolean = false,
    val animeCapableDevices: Set<String> = emptySet(),
    val animeSyncedDevices: Set<String> = emptySet(),
    val novelCapableDevices: Set<String> = emptySet(),
    val novelSyncedDevices: Set<String> = emptySet(),
)

/** One application owner; dismissing its sheet never revokes an established pairing. */
internal class LanReadingSyncController(
    context: PlatformContext,
    private val library: LibraryStore,
    private val scope: CoroutineScope,
    private val novelSourceIds: () -> Set<String> = { supportedNovelLanSources },
    private val ordinarySourceIds: () -> Set<String>,
) {
    private val application = applicationContext(context)
    private val novels = NovelLibraryStore.get(application)
    private val anime by lazy { AnimeLibraryStore.get(application) }
    private val disk = preferences(application, "mangaflow_lan_reading")
    private val _state = MutableStateFlow(LanReadingSyncState(enabled = disk.getBoolean("enabled", false),
        animeEnabled = disk.getBoolean("animeEnabled", false)))
    val state: StateFlow<LanReadingSyncState> = _state.asStateFlow()
    private val generation = atomic(0L)
    private val reviewSources = atomic<Set<String>?>(null)
    private val lifecycle = Mutex()
    private val transactions = Mutex()
    private val githubRound = GitHubReadingRound(transactions)
    private val githubHistoryTracker = GitHubReadingHistoryTracker(::wallTimeMillis)
    val githubHistory = githubHistoryTracker.state
    private val ready = atomic(false)
    private val pairingRetryDeviceId = atomic<String?>(null)
    private var ownId = ""
    private data class PeerReceipt(
        val generation: Long, val awaitingReply: String? = null, val received: String? = null,
        val scheduled: String? = null,
    )
    // All receipts are process-local and only used under the authenticated transaction mutex.
    private val receipts = mutableMapOf<Pair<String, LanSection>, PeerReceipt>()
    private val lastDigests = mutableMapOf<LanSection, String>()
    private val transport = createLanReadingTransport(application, scope, object : LanReadingTransportListener {
        override fun devices(value: List<LanReadingDevice>) {
            val online = value.filter { it.trusted && it.online }.mapTo(mutableSetOf()) { it.id }
            _state.update { it.copy(devices = value, novelCapableDevices = it.novelCapableDevices.intersect(online),
                novelSyncedDevices = it.novelSyncedDevices.intersect(online),
                animeCapableDevices = it.animeCapableDevices.intersect(online),
                animeSyncedDevices = it.animeSyncedDevices.intersect(online)) }
        }
        override fun pairing(value: LanReadingPairing?) { _state.update { it.copy(pairing = value) } }
        override fun pairingOpen(value: Boolean) {
            if (!value) pairingRetryDeviceId.value = null
            _state.update { it.copy(pairingOpen = value) }
        }
        override fun activity(deviceId: String?, busy: Boolean, error: String?) {
            _state.update { it.copy(busy = busy, error = error ?: it.error) }
        }
        override fun synchronized(deviceId: String) {
            _state.update { it.copy(lastSyncAt = wallTimeMillis(), error = null) }
        }
        override fun inviteAttempt(value: LanInviteAttempt?) {
            _state.update { it.copy(inviteAttempt = value) }
        }
        override fun invitation(value: LanReadingInvitation?) {
            _state.update {
                if (value == null) it.copy(invitation = null)
                else it.copy(invitation = value, inviteAttempt = null, error = null)
            }
        }
        override fun pushed() { _state.update { it.copy(lastPushAt = wallTimeMillis(), error = null) } }
        override suspend fun document(deviceId: String) = transact(deviceId, null)
        override suspend fun merge(deviceId: String, payload: String) = transact(deviceId, payload)
        override suspend fun pushDocument(allowed: () -> Boolean) = requireNotNull(transactPush(null, allowed))
        override suspend fun acceptPush(payload: String, allowed: () -> Boolean) { transactPush(payload, allowed) }
    })

    init {
        _state.update { it.copy(supported = transport.supported) }
        scope.launch(Dispatchers.IO) {
            try {
                if (transport.supported) ownId = transport.identity()
                ready.value = true
                updateLifecycle()
                // A startup snapshot must never replace a newer review published by a sync.
                if (transport.supported) transactions.withLock {
                    readMangaConflicts()
                    val novelSources = currentNovelSources()
                    novels.awaitLoaded()
                    if (!novels.state.value.readUnavailable) novels.lanReadingJournal()?.let {
                        publishConflicts(LanReadingCodec.decode(it, ownId, local = true, novel = true), novelSources, novel = true)
                    }
                    if (_state.value.animeEnabled) readAnimeConflicts()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
        }
        scope.launch {
            var observed = library.lanReadingRevision.value
            library.lanReadingRevision.collect { revision ->
                if (revision != observed) {
                    observed = revision
                    delay(600L)
                    if (_state.value.active) transport.synchronize()
                }
            }
        }
        scope.launch {
            var observed = novels.lanReadingRevision.value
            novels.lanReadingRevision.collect { revision ->
                if (revision != observed) {
                    observed = revision
                    _state.update { it.copy(novelSyncedDevices = emptySet()) }
                    delay(600L)
                    if (_state.value.active) transport.synchronize()
                }
            }
        }
        if (transport.supported) scope.launch {
            var observed = anime.lanReadingRevision.value
            anime.lanReadingRevision.collect { revision ->
                if (revision != observed) {
                    observed = revision
                    if (!_state.value.animeEnabled) return@collect
                    _state.update { it.copy(animeSyncedDevices = emptySet()) }
                    delay(1200L)
                    if (_state.value.active && _state.value.animeEnabled) transport.synchronize()
                }
            }
        }
    }

    private suspend fun readMangaConflicts() {
        val sources = currentSources()
        val journal = library.lanReadingJournal()
        val ledger = journal?.let { LanReadingCodec.decode(it, ownId, local = true) } ?: LanReadingLedger(ownId)
        publishConflicts(ledger, sources)
    }

    private suspend fun readAnimeConflicts() {
        anime.awaitLoaded()
        if (!anime.state.value.readUnavailable) anime.lanReadingJournal()?.let {
            if (_state.value.animeEnabled) publishConflicts(
                LanReadingCodec.decode(it, ownId, local = true, anime = true), animeLanSources, anime = true)
        }
    }

    fun setAnimeEnabled(value: Boolean) {
        if (_state.value.animeEnabled == value) return
        generation.incrementAndGet()
        _state.update { state -> state.copy(animeEnabled = value, animeCapableDevices = emptySet(),
            animeSyncedDevices = emptySet(), conflicts = state.conflicts.filterNot { it.key.startsWith("ANIME_") }) }
        scope.launch(Dispatchers.IO) {
            try {
                lifecycle.withLock {
                    check(disk.edit().putBoolean("animeEnabled", _state.value.animeEnabled).commit()) {
                        "无法保存番剧同步设置。"
                    }
                }
                if (_state.value.animeEnabled && ready.value) {
                    transactions.withLock { readAnimeConflicts() }
                    if (_state.value.active) transport.synchronize(force = true)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
        }
    }

    fun setForeground(value: Boolean) {
        if (_state.value.foreground == value) return
        generation.incrementAndGet()
        _state.update { it.copy(foreground = value, animeSyncedDevices = emptySet(), novelSyncedDevices = emptySet()) }
        transport.receiveInvitations(canConnect())
        if (!value) transport.closePairing()
        scheduleLifecycle()
    }

    fun setBackgroundReceiving(value: Boolean) {
        if (_state.value.backgroundReceiving == value) return
        generation.incrementAndGet()
        _state.update { it.copy(backgroundReceiving = value) }
        transport.receiveInvitations(canConnect())
        scheduleLifecycle()
    }

    fun receptionFailed(message: String) { _state.update { it.copy(error = message) } }

    fun setEnabled(value: Boolean) {
        if (_state.value.enabled == value) return
        generation.incrementAndGet()
        _state.update { it.copy(enabled = value, error = null, inviteAttempt = null,
            animeSyncedDevices = emptySet(), novelSyncedDevices = emptySet()) }
        transport.receiveInvitations(canConnect())
        if (!value) transport.closePairing()
        scope.launch(Dispatchers.IO) {
            try {
                updateLifecycle(persistEnabled = true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
        }
    }

    fun refreshSourceScope() {
        generation.incrementAndGet()
        val sources = currentSources()
        val changed = reviewSources.getAndSet(sources) != sources
        // A source may have moved into the private profile. Drop its review immediately,
        // including when sync is off and no peer will trigger another transaction.
        _state.update { state ->
            state.copy(novelSyncedDevices = emptySet(), conflicts = if (changed)
                state.conflicts.filterNot { it.area == LanReviewArea.MANGA } else state.conflicts)
        }
        if (changed && ready.value && transport.supported) scope.launch(Dispatchers.IO) {
            try {
                transactions.withLock { if (sources == currentSources()) readMangaConflicts() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
        }
        if (_state.value.active) transport.synchronize()
    }

    fun beginPairing() {
        if (canPair()) { _state.update { it.copy(error = null, inviteAttempt = null) }; transport.openPairing() }
    }
    fun closePairing() = transport.closePairing()
    fun pair(deviceId: String) {
        if (!canPair()) return
        pairingRetryDeviceId.value = deviceId
        _state.update { it.copy(error = null, inviteAttempt = null) }
        transport.pair(deviceId)
    }

    val canRetryPairing: Boolean get() = _state.value.pairingOpen && pairingRetryDeviceId.value != null

    fun retryConnection() {
        val attempt = _state.value.inviteAttempt
        if (attempt != null) {
            if (attempt.failed) invite(attempt.deviceId, refresh = true)
            return
        }
        val deviceId = pairingRetryDeviceId.value
        if (_state.value.pairingOpen && deviceId != null) pair(deviceId) else syncNow()
    }
    fun confirmPairing(session: String) { if (canPair()) transport.confirm(session) }
    fun rejectPairing(session: String) = transport.reject(session)
    private fun canPair() = _state.value.let { it.active && it.enabled && it.foreground }
    private fun canConnect() = _state.value.let { it.enabled && (it.foreground || it.backgroundReceiving) }

    fun invite(deviceId: String, refresh: Boolean = false) {
        if (!canPair() || _state.value.busy || _state.value.invitation != null) return
        pairingRetryDeviceId.value = null
        _state.update { it.copy(error = null) }
        transport.invite(deviceId, refresh)
    }

    fun answerInvitation(session: String, direction: LanReadingDirection?) {
        if (direction == null || canPair()) transport.answerInvitation(session, direction)
    }

    fun syncNow() {
        _state.update { it.copy(error = null, inviteAttempt = null) }
        scope.launch(Dispatchers.IO) {
            try {
                if (!ready.value && transport.supported) { ownId = transport.identity(); ready.value = true }
                updateLifecycle()
                if (_state.value.active) transport.synchronize(force = true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
        }
    }

    fun forgetDevice(deviceId: String) {
        generation.incrementAndGet()
        _state.update { it.copy(novelCapableDevices = it.novelCapableDevices - deviceId,
            novelSyncedDevices = it.novelSyncedDevices - deviceId, animeCapableDevices = it.animeCapableDevices - deviceId,
            animeSyncedDevices = it.animeSyncedDevices - deviceId) }
        scope.launch(Dispatchers.IO) {
            try { transport.forget(deviceId) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
        }
    }

    fun dismissConflictNotice(message: String) {
        _state.update { if (it.conflictNotice == message) it.copy(conflictNotice = null) else it }
    }

    fun chooseConflict(conflict: LanReadingConflict, version: String) {
        val key = conflict.key
        val selection = LanConflictSelection(conflict.record, version, generation.value)
        if (selection.reviewed.versions.none { it.id == version }) return
        // Reserve synchronously, before another key event or pointer up can submit the same review.
        while (true) {
            val before = _state.value
            if (before.resolvingKey != null) return
            val displayed = before.conflicts.firstOrNull { it.key == key }
            if (displayed?.record != selection.reviewed) {
                val message = if (displayed == null) "这条记录已移出待确认列表。" else "候选已更新，请重新选择。"
                if (_state.compareAndSet(before, before.copy(conflictNotice = message))) return
                continue
            }
            val pending = before.copy(resolvingKey = key, conflictNotice = null,
                animeSyncedDevices = if (key.startsWith("ANIME_")) emptySet() else before.animeSyncedDevices,
                novelSyncedDevices = if (key.startsWith("NOVEL_")) emptySet() else before.novelSyncedDevices)
            if (_state.compareAndSet(before, pending)) break
        }
        scope.launch(Dispatchers.IO) {
            try {
                transact(null, null, selection)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                _state.update { it.copy(conflictNotice = failure.message ?: "未能确认这条记录，请重试。") }
                return@launch
            }
            if (_state.value.active) {
                try { transport.synchronize() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { fail(failure) }
            }
        }.invokeOnCompletion {
            _state.update { it.copy(resolvingKey = null) }
        }
    }

    private fun scheduleLifecycle() {
        scope.launch(Dispatchers.IO) {
            try { updateLifecycle() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail(failure) }
        }
    }

    private suspend fun updateLifecycle(persistEnabled: Boolean = false) = lifecycle.withLock {
        val shouldRun = ready.value && transport.supported && canConnect()
        transport.receiveInvitations(shouldRun)
        if (!shouldRun) {
            transport.stop()
            _state.update { it.copy(active = false, busy = false, pairing = null, pairingOpen = false) }
        } else if (!_state.value.active) {
            _state.update { it.copy(error = null) }
            transport.start()
            // A foreground or enabled change may arrive while platform discovery is starting.
            if (canConnect()) {
                _state.update { it.copy(active = true) }
                transport.synchronize()
            } else {
                transport.stop()
                _state.update { it.copy(active = false, busy = false, pairing = null, pairingOpen = false) }
            }
        }
        // Stop/start follows the latest in-memory user intent, even when preferences cannot commit.
        // Keeping persistence inside this owner also orders quick off/on changes consistently.
        if (persistEnabled) check(disk.edit().putBoolean("enabled", _state.value.enabled).commit()) {
            "无法保存局域网同步设置；当前开关已生效，重启后可能恢复旧设置。"
        }
    }

    private fun currentSources() = ordinarySourceIds().toSet() - "local"
    private fun currentNovelSources() = novelSourceIds().intersect(supportedNovelLanSources)

    private suspend fun transact(deviceId: String?, payload: String?, selection: LanConflictSelection? = null): LanReadingDocument =
        transactions.withLock {
            val ticket = selection?.generation ?: generation.value
            val sources = currentSources()
            val novelSources = currentNovelSources()
            val includeAnime = _state.value.animeEnabled
            fun current(): Boolean = generation.value == ticket && _state.value.animeEnabled == includeAnime && sources == currentSources() &&
                novelSources == currentNovelSources() &&
                ready.value && (deviceId == null || canConnect() && transport.isTrusted(deviceId))
            check(current()) { "同步范围或设备授权已改变。" }
            val remote = payload?.let { LanReadingCodec.decode(it, ownId, local = false) }
            val sections = if (includeAnime) LanSection.entries else listOf(LanSection.NOVEL)
            val frames = sections.associateWith { section -> payload?.let { readReadingFrame(it, section) } }
            // Only an authenticated return leg for this exact request may supply a supplemental ledger.
            val incoming = frames.mapValues { (section, frame) ->
                if (frame?.reply == true) {
                    val receipt = deviceId?.let { receipts[it to section] }
                    require(receipt != null && receipt.generation == ticket && receipt.awaitingReply == frame.round) { "没有对应的同步请求。" }
                }
                frame?.ledger?.let { wire ->
                    val ledger = LanReadingCodec.decode(wire, ownId, local = false,
                        novel = section == LanSection.NOVEL, anime = section == LanSection.ANIME)
                    require(ledger.books.values.all { it.sourceId in frame.sources }) { "同步内容超出对端宣布的来源。" }
                    ledger
                }
            }
            if (selection != null) {
                val novelChoice = selection.key.startsWith("NOVEL_")
                val animeChoice = selection.key.startsWith("ANIME_")
                check(!animeChoice || includeAnime) { "番剧同步已关闭。" }
                val selectedSources = if (animeChoice) animeLanSources else if (novelChoice) novelSources else sources
                commitLedger(selectedSources, null, selection, novelChoice, ::current, animeChoice)
                return@withLock LanReadingDocument("", ::current)
            }
            val manga = commitLedger(sources, remote, null, false, ::current)
            var wire = LanReadingCodec.encode(manga, local = false, sources = sources)
            if (deviceId == null) return@withLock LanReadingDocument(wire, ::current)
            var pullReverse = false
            for (section in sections) {
                val key = deviceId to section
                val frame = frames[section]
                val isAnime = section == LanSection.ANIME
                val scopeIds = if (isAnime) animeLanSources else novelSources
                if (payload != null && frame == null) {
                    receipts.remove(key)
                    updatePeer(section, deviceId, capable = false, synced = false)
                    continue
                }
                val unavailable = when (section) {
                    LanSection.ANIME -> { anime.awaitLoaded(); anime.state.value.readUnavailable }
                    LanSection.NOVEL -> { novels.awaitLoaded(); novels.state.value.readUnavailable }
                }
                if (unavailable) {
                    updatePeer(section, deviceId, capable = false, synced = false)
                    continue
                }
                val ledger = commitLedger(scopeIds, incoming[section], null, !isAnime, ::current, isAnime)
                val document = LanReadingCodec.encode(ledger, local = false, sources = scopeIds,
                    novel = !isAnime, anime = isAnime)
                val digest = lanReadingDigest(document)
                if (lastDigests.put(section, digest) != digest) _state.update {
                    if (isAnime) it.copy(animeSyncedDevices = emptySet()) else it.copy(novelSyncedDevices = emptySet())
                }
                val peer = receipts[key]?.takeIf { it.generation == ticket } ?: PeerReceipt(ticket)
                val confirmed = if (frame?.reply == true || frame?.digest == digest) frame?.digest else peer.received
                val sameScope = frame?.sources == scopeIds
                val synced = frame != null && sameScope && frame.digest == confirmed && frame.acknowledged == digest
                check(current()) { "同步范围或设备授权已改变。" }
                val reply = frame != null && !frame.reply
                val round = frame?.round ?: randomUuid()
                if (frame?.reply != true) wire = attachReadingFrame(wire, section,
                    LanReadingFrame(reply, round, scopeIds, digest, confirmed, ledger = document.takeIf { reply }))
                var receipt = peer.copy(awaitingReply = when {
                    payload == null -> round
                    frame?.reply == true -> null
                    else -> peer.awaitingReply
                }, received = confirmed)
                if (frame != null) {
                    val previous = if (isAnime) _state.value.animeSyncedDevices else _state.value.novelSyncedDevices
                    updatePeer(section, deviceId, capable = true, synced = synced)
                    val announced = "${frame.digest}:${frame.acknowledged}:$digest:$confirmed"
                    if (!synced && (frame.digest != confirmed || sameScope && (frame.reply || deviceId in previous)) &&
                        receipt.scheduled != announced) {
                        receipt = receipt.copy(scheduled = announced)
                        pullReverse = true
                    }
                }
                receipts[key] = receipt
            }
            if (pullReverse) scope.launch(Dispatchers.IO) {
                delay(900L)
                if (current()) transport.synchronize(force = true)
            }
            LanReadingDocument(wire, ::current)
        }

    private fun updatePeer(section: LanSection, deviceId: String, capable: Boolean, synced: Boolean) {
        fun Set<String>.include(add: Boolean) = if (add) this + deviceId else this - deviceId
        _state.update {
            when (section) {
                LanSection.ANIME -> it.copy(animeCapableDevices = it.animeCapableDevices.include(capable),
                    animeSyncedDevices = it.animeSyncedDevices.include(synced))
                LanSection.NOVEL -> it.copy(novelCapableDevices = it.novelCapableDevices.include(capable),
                    novelSyncedDevices = it.novelSyncedDevices.include(synced))
            }
        }
    }

    private suspend fun transactPush(payload: String?, allowed: () -> Boolean): LanReadingDocument? =
        transactions.withLock {
            val ticket = generation.value
            val sources = currentSources()
            val novelSources = currentNovelSources()
            fun current() = allowed() && ready.value && canConnect() && generation.value == ticket &&
                sources == currentSources() && novelSources == currentNovelSources()
            check(current()) { "推送邀请或同步范围已改变。" }
            val remote = payload?.let { LanReadingCodec.decode(it, ownId, local = false) }
            val frame = payload?.let { readReadingFrame(it, LanSection.NOVEL) }
            require(frame == null || frame.reply && frame.acknowledged == null) { "单向推送内容无效。" }
            val remoteNovel = frame?.ledger?.let { LanReadingCodec.decode(it, ownId, local = false, novel = true) }
            require(remoteNovel == null || remoteNovel.books.values.all { it.sourceId in requireNotNull(frame).sources }) {
                "轻小说推送内容超出对端宣布的来源。"
            }
            novels.awaitLoaded()
            val novelAvailable = !novels.state.value.readUnavailable
            check(remoteNovel == null || novelAvailable) { "本机轻小说书架暂不可写入。" }
            val manga = commitLedger(sources, remote, null, false, ::current)
            val novel = if (novelAvailable && (payload == null || remoteNovel != null))
                commitLedger(novelSources, remoteNovel, null, true, ::current) else null
            if (payload != null) return@withLock null
            val mangaWire = LanReadingCodec.encode(manga, local = false, sources = sources)
            val novelWire = novel?.let { LanReadingCodec.encode(it, local = false, sources = novelSources, novel = true) }
            val bundle = novelWire?.let {
                LanReadingFrame(true, randomUuid(), novelSources, lanReadingDigest(it), null, ledger = it)
            }
            LanReadingDocument(attachReadingFrame(mangaWire, LanSection.NOVEL, bundle), ::current)
        }

    /** The cloud transport shares the same durable local ledger and conflict reviewer as LAN.
     * It does not need local discovery, a LAN pairing, or any source account credential. */
    internal suspend fun synchronizePrivateGitHub(repository: String, token: String, key: String): String =
        when (githubHistoryTracker.record { synchronizePrivateGitHubRound(repository, token, key) }) {
            GitHubReadingRoundResult.ALIGNED ->
                "本次读取的加密记录已对齐，远端无需写入。"
            GitHubReadingRoundResult.COMMITTED ->
                "GitHub 已确认本次加密同步提交。本机待确认冲突及同步期间的新记录仍保留，可再次同步。"
            GitHubReadingRoundResult.COMMITTED_PREVIOUS_SCOPE ->
                "GitHub 已确认先前范围的提交，但当前同步范围已变化。本机记录仍保留，请按当前范围再次同步。"
        }

    private suspend fun synchronizePrivateGitHubRound(repository: String, token: String, key: String): GitHubReadingRoundResult =
        withContext(Dispatchers.IO) {
            if (!githubReadingSyncAvailable || !_state.value.supported) throw GitHubReadingSyncFailure("此平台暂不支持 GitHub 加密同步。")
            if (!ready.value || !Regex("[a-f0-9]{64}").matches(ownId))
                throw GitHubReadingSyncFailure("本机阅读同步身份尚未初始化，请稍后重试。")
            val session = GitHubReadingSession(repository, token, key)
            var localChangesMayExist = false
            try {
                githubRound.synchronize(
                    read = session::read,
                    write = session::write,
                    prepare = { remote ->
                        val caller = currentCoroutineContext()[Job]
                        val ticket = generation.value
                        val mangaSources = currentSources()
                        val novelSources = currentNovelSources()
                        val includeAnime = _state.value.animeEnabled
                        fun current() = caller?.isActive != false && ready.value && generation.value == ticket &&
                            mangaSources == currentSources() && novelSources == currentNovelSources() &&
                            includeAnime == _state.value.animeEnabled
                        if (!current()) throw GitHubReadingSyncFailure("阅读同步尚未初始化，请稍后重试。")
                        val document = remote.payload?.let { raw ->
                            try {
                                JSONObject(raw).apply {
                                    require(getString("format") == "kayo-github-reading-v1" &&
                                        getString("manga").isNotBlank() && getString("novel").isNotBlank())
                                }
                            } catch (_: Exception) {
                                throw GitHubReadingSyncFailure("远端阅读记录格式无法识别，不会覆盖现有文件。")
                            }
                        }
                        // Decode all supplied sections before applying any of them. Never accept
                        // arbitrary preference exports; this wire format has no account or token fields.
                        fun incoming(name: String, novel: Boolean = false, animeDomain: Boolean = false): LanReadingLedger? =
                            document?.optString(name)?.takeIf { it.isNotBlank() }?.let { wire ->
                                try { LanReadingCodec.decode(wire, ownId, local = false, novel = novel, anime = animeDomain) }
                                catch (_: Exception) {
                                    throw GitHubReadingSyncFailure("远端阅读记录校验失败，不会覆盖现有文件。")
                                }
                            }
                        val remoteManga = incoming("manga")
                        val remoteNovel = incoming("novel", novel = true)
                        val remoteAnime = incoming("anime", animeDomain = true)
                        novels.awaitLoaded()
                        if (novels.state.value.readUnavailable)
                            throw GitHubReadingSyncFailure("本机轻小说书架暂不可读写，请先恢复本机记录。")
                        if (includeAnime) {
                            anime.awaitLoaded()
                            if (anime.state.value.readUnavailable)
                                throw GitHubReadingSyncFailure("本机番剧书架暂不可读写，请先恢复本机记录。")
                        }
                        if (!current()) throw GitHubReadingSyncFailure("同步范围已变化，请重试。")
                        val result = JSONObject().put("format", "kayo-github-reading-v1")
                        suspend fun mergeSection(name: String, original: LanReadingLedger?, sources: Set<String>,
                            novel: Boolean = false, animeDomain: Boolean = false) {
                            localChangesMayExist = true
                            val merged = commitLedger(sources, original, null, novel, ::current, animeDomain)
                            val localWire = LanReadingCodec.encode(merged, local = false, sources = sources,
                                novel = novel, anime = animeDomain)
                            val localProjection = LanReadingCodec.decode(localWire, ownId, local = false,
                                novel = novel, anime = animeDomain)
                            // A device can have fewer active sources than its peers. Keep excluded
                            // remote candidates and tombstones in the encrypted file, but never apply
                            // or introduce excluded local records. Otherwise a mobile device could
                            // erase a desktop-only source on its next upload.
                            val union = original?.merge(localProjection, sources) ?: localProjection
                            result.put(name, LanReadingCodec.encode(union, local = false, novel = novel, anime = animeDomain))
                        }
                        mergeSection("manga", remoteManga, mangaSources)
                        mergeSection("novel", remoteNovel, novelSources, novel = true)
                        if (includeAnime) mergeSection("anime", remoteAnime, animeLanSources, animeDomain = true)
                        else if (remoteAnime != null) result.put("anime", LanReadingCodec.encode(remoteAnime, local = false, anime = true))
                        val payload = result.toString()
                        if (!current()) throw GitHubReadingSyncFailure("同步范围已变化，未向 GitHub 写入，请重试。")
                        GitHubReadingPlan(payload, ::current)
                    },
                )
            } catch (failure: CancellationException) { throw failure }
            catch (failure: GitHubReadingSyncFailure) {
                if (!localChangesMayExist) throw failure
                throw GitHubReadingSyncFailure("${failure.message ?: "同步未能完整确认。"} 本机已合并的记录仍保留；远端提交未确认，请明确重试。")
            } catch (_: Exception) {
                throw GitHubReadingSyncFailure(if (localChangesMayExist) "同步未能完整确认；本机已合并的记录仍保留，请再次同步。"
                    else "同步尚未确认，本机未开始合并，请核对设置后重试。")
            } finally { session.close() }
        }

    private suspend fun commitLedger(
        sources: Set<String>, remote: LanReadingLedger?, selection: LanConflictSelection?, novel: Boolean,
        current: () -> Boolean, animeDomain: Boolean = false,
    ): LanReadingLedger {
        repeat(4) {
            check(current()) { "同步范围或设备授权已改变。" }
            val snapshot = when {
                animeDomain -> anime.captureLanReading()
                novel -> novels.captureLanReading(sources)
                else -> library.captureLanReading(sources)
            }
            var ledger = snapshot.ledger?.let { LanReadingCodec.decode(it, ownId, local = true, novel = novel, anime = animeDomain) }
                ?: LanReadingLedger(ownId)
            ledger = ledger.capture(snapshot, sources, wallTimeMillis())
            if (remote != null) ledger = ledger.merge(remote, sources)
            var selectionChanged = false
            if (selection != null) {
                // choose() acknowledges every live branch. Recheck the entire reviewed set on
                // each writer retry, including a third branch that arrived while waiting.
                val record = ledger.records[selection.key]
                selectionChanged = record == null || !record.allowed(ledger.books, sources) || !record.conflicting() ||
                    record != selection.reviewed
                if (!selectionChanged) ledger = ledger.choose(selection.key, selection.version, wallTimeMillis())
            }
            val suspended = ledger.records.filterValues { it.conflicting() && !it.allowed(ledger.books, sources) }.keys
            val projection = ledger.projection(sources).mapValues { (key, value) ->
                val currentItem = snapshot.items[key]
                // A stationary read refresh is local ordering, not confirmation of a disputed
                // recent branch. Keep its newer time without rewriting any wire candidate.
                if (value.kind.recent && ledger.records[key]?.conflicting() == true &&
                    currentItem != null && currentItem.sameContent(value)) value.copy(at = maxOf(value.at, currentItem.at))
                else value
            } + snapshot.items.filterKeys { it in suspended }
            // Source exclusions must neither export hidden candidates nor delete current local
            // reading. Retain the old baseline so resumed scope can capture intervening edits.
            val baseline = ledger.baseline.filterValues { !it.allowed(ledger.books, sources) } + projection
            ledger = ledger.copy(baseline = baseline.filterKeys { it !in suspended } +
                ledger.baseline.filterKeys { it in suspended })
            val saved = LanReadingCodec.encode(ledger, local = true, novel = novel, anime = animeDomain)
            val applied = when {
                animeDomain -> anime.applyLanReading(snapshot, ledger.books, projection, saved, current)
                novel -> novels.applyLanReading(snapshot, ledger.books, projection, saved, sources, current)
                else -> library.applyLanReading(snapshot, ledger.books, projection, saved, sources, current)
            }
            if (applied) {
                check(current()) { "同步范围或设备授权已改变。" }
                publishConflicts(ledger, sources, novel, animeDomain)
                // Reading can advance the local candidate while the sheet is open/offline.
                // Publish that newer candidate before asking for another explicit choice.
                check(!selectionChanged) {
                    if (_state.value.conflicts.any { it.key == selection?.key }) "候选已更新，请重新选择。"
                    else "这条记录已移出待确认列表。"
                }
                return ledger
            }
        }
        error("本机阅读位置正在更新，将在下一次连接时自动重试。")
    }

    private fun publishConflicts(ledger: LanReadingLedger, sources: Set<String>, novel: Boolean = false, anime: Boolean = false) {
        val names = _state.value.devices.associate { it.id to it.name }
        val conflicts = ledger.records.values.filter { it.allowed(ledger.books, sources) && it.conflicting() }
            .map { record ->
                val winner = record.winner().id
                val book = ledger.books.getValue(record.identity.mangaId)
                val layouts = record.versions.mapNotNull { it.item?.panelLayout?.takeIf(String::isNotBlank) }.distinct().sorted()
                LanReadingConflict(record, book.title,
                    kindName(record.identity.kind), record.versions.map { version ->
                        val layout = version.item?.panelLayout.orEmpty()
                        val layoutLabel = if (layouts.size > 1 && layout.isNotBlank())
                            "画格布局 ${layouts.indexOf(layout) + 1}" else null
                        LanReadingChoice(version.id, if (version.actor == ownId) "本机" else names[version.actor]
                            ?: "另一台设备 · ${version.actor.take(6)}", positionName(version.item, layoutLabel),
                            choiceDetails(version, record.identity, book), temporary = version.id == winner,
                            deleted = version.item == null)
                    })
            }.sortedBy { it.title }
        _state.update { state ->
            if (anime && !state.animeEnabled || novel && sources != currentNovelSources() ||
                !anime && !novel && sources != currentSources()) state
            else state.copy(conflicts = (state.conflicts.filterNot {
                it.key.startsWith("NOVEL_") == novel && it.key.startsWith("ANIME_") == anime
            } + conflicts).sortedWith(compareBy<LanReadingConflict> { it.title }.thenBy { it.area }
                .thenBy { it.record.identity.workId }.thenByDescending { it.record.identity.kind.recent }.thenBy { it.key }))
        }
    }

    private fun fail(failure: Exception) { _state.update { it.copy(error = failure.message ?: "局域网同步暂不可用。", busy = false) } }
}

private fun kindName(kind: LanReadingKind): String = when (kind) {
    LanReadingKind.FAVORITE -> "收藏"
    LanReadingKind.CHAPTER -> "章节位置"
    LanReadingKind.RECENT -> "继续阅读"
    LanReadingKind.BOOKMARK -> "页码书签"
    LanReadingKind.PICTURE -> "图片收藏"
    LanReadingKind.NOVEL_SAVED -> "小说书架"
    LanReadingKind.NOVEL_CHAPTER -> "小说正文位置"
    LanReadingKind.NOVEL_RECENT -> "小说继续阅读"
    LanReadingKind.NOVEL_BOOKMARK -> "小说书签"
    LanReadingKind.ANIME_LIBRARY -> "追番状态"
    LanReadingKind.ANIME_POSITION -> "观看进度"
    LanReadingKind.ANIME_WATCHED -> "已看剧集"
    LanReadingKind.ANIME_RECENT -> "继续观看"
    LanReadingKind.ANIME_MAPPING -> "已确认片源"
    LanReadingKind.ANIME_PREFERENCE -> "片源和字幕偏好"
}

private fun positionName(value: LanReadingItem?, layoutLabel: String?): String = when {
    value == null -> "已删除"
    value.kind.anime -> animePositionName(value)
    value.kind == LanReadingKind.NOVEL_SAVED -> if (value.novelFollowed) "收藏并追更" else "保留收藏"
    value.kind.novel -> listOfNotNull(value.chapterTitle.takeIf(String::isNotBlank),
        value.novelPosition?.let { "正文位置 ${it.block.toLong() + 1L}" }).joinToString(" · ")
    value.kind == LanReadingKind.FAVORITE -> "保留收藏"
    value.kind == LanReadingKind.BOOKMARK -> "第 ${value.page + 1} 页" + value.note.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()
    value.kind == LanReadingKind.PICTURE -> value.chapterTitle + " · 第 ${value.page + 1}" +
        (if (value.lastPage > value.page) "–${value.lastPage + 1}" else "") + " 页"
    else -> buildList {
        if (value.chapterTitle.isNotBlank()) add(value.chapterTitle)
        add("第 ${value.page + 1}/${value.pages} 页")
        if (value.offset > 0) add("页内 ${value.offset} px")
        value.longImage?.let { add("长图 ${formatDecimal(it * 100.0, 1)}%") }
        if (value.panel >= 0) add("画格 ${value.panel + 1}")
        layoutLabel?.let { add(it) }
    }.joinToString(" · ")
}

private fun choiceDetails(version: LanReadingVersion, identity: LanReadingItem, book: LanReadingBook): String {
    val value = version.item ?: identity
    val sourceId = if (value.kind.anime || value.kind.novel || version.item == null || value.chapterId.isBlank()) book.sourceId
        else SourceKeys.decodeChapter(value.mangaId, value.chapterId).sourceId
    val source = if (value.kind.anime) when (sourceId) {
        "douban" -> "豆瓣"
        "bangumi" -> "Bangumi"
        else -> "网盘"
    } else if (value.kind.novel) novelSyncSourceName(sourceId)
        else if (sourceId == book.sourceId) book.sourceName.ifBlank { sourceDisplayName(sourceId) }
        else sourceDisplayName(sourceId)
    val at = version.item?.at?.takeIf { it > 0L }
    val time = at ?: version.changedAt
    val label = when {
        version.item == null -> "删除记录"
        value.kind.anime -> "番剧记录"
        at == null -> "原时间未知，收录于"
        value.kind == LanReadingKind.FAVORITE || value.kind == LanReadingKind.PICTURE ||
            value.kind == LanReadingKind.NOVEL_SAVED -> "收藏记录"
        value.kind == LanReadingKind.BOOKMARK || value.kind == LanReadingKind.NOVEL_BOOKMARK -> "书签记录"
        else -> "阅读记录"
    }
    val formatted = runCatching { formatInstantMillis(time, "yyyy-MM-dd HH:mm:ss") }.getOrDefault("时间不可用")
    return "$source · $label $formatted"
}

private fun novelSyncSourceName(source: String): String = when (source) {
    "copy" -> "拷贝小说"
    "lightnovel" -> "轻之国度"
    "wenku8" -> "轻小说文库"
    "linovel" -> "轻之文库"
    "sfacg" -> "SF轻小说"
    "esjzone" -> "ESJ Zone"
    "bilinovel" -> "哔哩轻小说"
    "novelia" -> "Novelia"
    else -> source
}
