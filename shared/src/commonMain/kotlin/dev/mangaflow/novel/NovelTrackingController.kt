package dev.mangaflow.novel

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.applicationContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.storage.StorageAtomicFile
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.filesDir
import dev.mangaflow.tracking.MangaTrackingController
import dev.mangaflow.tracking.MangaTrackingProgress
import dev.mangaflow.tracking.MangaTrackingProvider
import dev.mangaflow.tracking.MangaTrackingSnapshot
import dev.mangaflow.tracking.MangaTrackingStatus
import dev.mangaflow.tracking.MangaTrackingSubject
import dev.mangaflow.tracking.TrackingMedia
import dev.mangaflow.tracking.requiredArray
import dev.mangaflow.tracking.requiredNonnegative
import dev.mangaflow.tracking.requiredObject
import dev.mangaflow.tracking.requiredPositive
import dev.mangaflow.tracking.validateTotals
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class NovelTrackingPosition(val volumeId: String, val chapterId: String, val title: String)
internal data class NovelTrackingAnchor(val chapters: Int, val volumes: Int, val position: NovelTrackingPosition) {
    fun isAfter(progress: MangaTrackingProgress): Boolean =
        chapters >= progress.chapters && volumes >= progress.volumes &&
            (chapters > progress.chapters || volumes > progress.volumes)

    fun isNext(progress: MangaTrackingProgress): Boolean =
        isAfter(progress) && chapters - progress.chapters <= 1 && volumes - progress.volumes <= 1
}

internal data class NovelTrackingAutomatic(
    val revision: String,
    val remote: MangaTrackingProgress,
    val completed: List<NovelTrackingAnchor> = emptyList(),
    val issue: String? = null,
)

private fun MangaTrackingProgress.canAdvanceAutomatically(): Boolean =
    status == null || status == MangaTrackingStatus.PLANNING || status == MangaTrackingStatus.READING ||
        status == MangaTrackingStatus.REPEATING

internal data class NovelTrackingBinding(
    val book: NovelBookKey,
    val provider: MangaTrackingProvider,
    val owner: String,
    val subject: MangaTrackingSubject,
    val local: MangaTrackingProgress = MangaTrackingProgress(),
    val anchors: List<NovelTrackingAnchor> = emptyList(),
    val pending: MangaTrackingProgress? = null,
    val automatic: NovelTrackingAutomatic? = null,
) {
    fun matches(bookKey: NovelBookKey, service: MangaTrackingProvider, account: String) =
        book == bookKey && provider == service && owner == account

    fun anchorFor(progress: MangaTrackingProgress): NovelTrackingAnchor? =
        anchors.firstOrNull { it.chapters == progress.chapters && it.volumes == progress.volumes }

    fun recording(progress: MangaTrackingProgress, position: NovelTrackingPosition?): NovelTrackingBinding {
        if (position == null) return copy(local = progress)
        position.volumeId.trackingKey()
        position.chapterId.trackingKey()
        val anchor = NovelTrackingAnchor(progress.chapters, progress.volumes, position)
        val mapped = (listOf(anchor) + anchors.filterNot {
            (it.chapters == anchor.chapters && it.volumes == anchor.volumes) ||
                (it.position.volumeId == position.volumeId && it.position.chapterId == position.chapterId)
        }).take(80)
        return copy(local = progress, anchors = mapped,
            automatic = automatic?.let { current -> current.copy(completed = current.completed.filter { it in mapped }) })
    }

    fun anchorAt(volumeId: String, chapterId: String): NovelTrackingAnchor? = anchors.singleOrNull {
        it.position.volumeId == volumeId && it.position.chapterId == chapterId
    }

    fun withRemote(snapshot: MangaTrackingSnapshot): NovelTrackingBinding = copy(
        subject = snapshot.subject, local = snapshot.progress, pending = null,
        automatic = automatic?.let { current ->
            NovelTrackingAutomatic(snapshot.revision, snapshot.progress,
                current.completed.filter { it.isAfter(snapshot.progress) && anchorAt(it.position.volumeId, it.position.chapterId) == it })
        },
    )

    fun nextAutomatic(): NovelTrackingAnchor? {
        val current = automatic ?: return null
        if (pending != null || current.issue != null || !current.remote.canAdvanceAutomatically()) return null
        return current.completed.firstOrNull {
            it.isNext(current.remote) && anchorAt(it.position.volumeId, it.position.chapterId) == it
        }
    }
}

internal data class NovelTrackingReview(val token: String, val remote: MangaTrackingSnapshot)
internal data class NovelTrackingCandidates(val owner: String, val results: List<MangaTrackingSubject>)

internal data class NovelTrackingState(
    val ready: Boolean = false,
    val book: NovelBookKey? = null,
    val bindings: List<NovelTrackingBinding> = emptyList(),
    val accountOwners: Map<MangaTrackingProvider, String> = emptyMap(),
    val reviews: Map<MangaTrackingProvider, NovelTrackingReview> = emptyMap(),
    val candidates: Map<MangaTrackingProvider, NovelTrackingCandidates> = emptyMap(),
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
)

/** Account credentials and all outbound validation are owned by the existing tracker. */
internal class NovelTrackingController(
    context: PlatformContext,
    private val scope: CoroutineScope,
    private val mangaTracking: MangaTrackingController,
) {
    private val repository = mangaTracking.repository
    private val store = NovelTrackingStore(applicationContext(context))
    private val operations = Mutex()
    private var epoch = 0L
    private var pump: Job? = null
    private val mutable = MutableStateFlow(NovelTrackingState())
    val state = mutable.asStateFlow()
    val accountState = mangaTracking.state

    init {
        scope.launch {
            try {
                operations.withLock {
                    val bindings = withContext(Dispatchers.IO) { store.read() }
                    mutable.update { it.copy(ready = true, bindings = bindings) }
                }
                startAutomatic()
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                mutable.update { it.copy(error = "无法读取轻小说追踪记录，原文件已保留。") }
            }
        }
        scope.launch {
            accountState.map { state -> state.accounts.mapValues { it.value.ownerId } }.distinctUntilChanged().collect { accounts ->
                mutable.update { it.copy(accountOwners = accounts) }
                startAutomatic()
            }
        }
    }

    fun open(book: NovelBookKey?) {
        if (mutable.value.book == book) return
        epoch++
        mutable.update { it.copy(book = book, candidates = emptyMap(), reviews = emptyMap(), message = null,
            error = if (it.ready) null else it.error) }
    }

    fun close(book: NovelBookKey) {
        if (mutable.value.book == book) open(null)
    }

    fun search(provider: MangaTrackingProvider, query: String) = action(provider) {
        val results = repository.search(provider, query, TrackingMedia.NOVEL)
        ensureCurrent()
        mutable.update { it.copy(candidates = it.candidates + (provider to NovelTrackingCandidates(owner, results))) }
    }

    fun review(provider: MangaTrackingProvider, id: String? = null) = action(provider) {
        val binding = binding()
        val wanted = id ?: binding?.subject?.id ?: error("请先选择轻小说条目。")
        mutable.update { it.copy(reviews = it.reviews - provider) }
        val remote = repository.read(provider, wanted, TrackingMedia.NOVEL)
        check(remote.ownerId == owner)
        ensureCurrent()
        if (binding != null && binding.subject.id == remote.subject.id && binding.pending == remote.progress) {
            put(binding.withRemote(remote))
            startAutomatic()
            feedback("已从服务确认之前的提交。")
        }
        publish(remote)
    }

    fun bind(provider: MangaTrackingProvider, token: String) = action(provider) {
        val review = reviewed(token)
        val existing = binding()
        if (existing?.subject?.id != review.remote.subject.id) {
            check(existing?.pending == null) { "现有条目有待核对的提交，请先核对云端。"}
            put(NovelTrackingBinding(book, provider, owner, review.remote.subject))
        }
        feedback("已绑定此版本。请选择同步方向。")
    }

    fun unlink(provider: MangaTrackingProvider) = action(provider) {
        val existing = binding() ?: error("请先选择已绑定条目。")
        check(existing.pending == null) { "请先核对尚未确认的云端提交。" }
        commit(mutable.value.bindings.filterNot { it.matches(book, provider, owner) })
        mutable.update { it.copy(reviews = it.reviews - provider, message = "已解除本机绑定。") }
    }

    fun keepLocal(
        provider: MangaTrackingProvider, token: String, desired: MangaTrackingProgress, position: NovelTrackingPosition?,
    ) = action(provider) {
        val binding = requireBinding(reviewed(token).remote)
        validateTotals(binding.subject, desired)
        put(binding.recording(desired, position))
        feedback("已保存本机追踪进度。")
    }

    fun adoptRemote(provider: MangaTrackingProvider, token: String) = action(provider) {
        val expected = reviewed(token).remote
        val binding = requireBinding(expected)
        val fresh = repository.read(provider, expected.subject.id, TrackingMedia.NOVEL)
        ensureCurrent()
        if (fresh.revision != expected.revision) {
            publish(fresh)
            error("云端进度已变化，请核对当前显示的进度后再采用。")
        }
        put(binding.withRemote(fresh))
        startAutomatic()
        feedback("已采用云端进度。")
    }

    fun push(
        provider: MangaTrackingProvider, token: String, desired: MangaTrackingProgress, position: NovelTrackingPosition?,
    ) = action(provider) {
        val expected = reviewed(token).remote
        val binding = requireBinding(expected)
        val next = binding.recording(desired, position)
        val result = try {
            repository.write(expected, desired, medium = TrackingMedia.NOVEL) {
                ensureCurrent()
                val automatic = next.automatic?.let { current ->
                    current.copy(completed = current.completed.filterNot {
                        it.chapters == desired.chapters && it.volumes == desired.volumes
                    })
                }
                put(next.copy(pending = desired, automatic = automatic))
                ensureCurrent()
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            if (stillCurrent()) mutable.update { it.copy(reviews = it.reviews - provider) }
            throw failure
        }
        // Persist the provider's receipt even if the sheet closed during the request.
        put(next.withRemote(result))
        startAutomatic()
        if (stillCurrent()) {
            publish(result)
            feedback("已同步并核对云端进度。")
        }
    }

    fun setAutomatic(provider: MangaTrackingProvider, enabled: Boolean, token: String?) = action(provider) {
        val current = binding() ?: error("请先确认绑定此小说版本。")
        if (!enabled) {
            put(current.copy(automatic = null))
            feedback("已关闭该条目的自动回写。")
        } else {
            check(current.pending == null) { "请先核对上一次提交。" }
            check(current.anchors.any {
                (it.chapters > 0 || it.volumes > 0) && current.anchorAt(it.position.volumeId, it.position.chapterId) == it
            }) { "请先将已读章卷与一个真实目录位置关联并保存到本机。" }
            val expected = reviewed(token ?: error("请重新对照云端。")).remote
            requireBinding(expected)
            val fresh = repository.read(provider, expected.subject.id, TrackingMedia.NOVEL)
            ensureCurrent()
            if (fresh.revision != expected.revision) {
                publish(fresh)
                error("云端进度已变化，请先核对最新显示再开启。")
            }
            check(fresh.progress.canAdvanceAutomatically()) { "请先在对照中将阅读状态调整为可推进的状态。" }
            put(current.copy(automatic = NovelTrackingAutomatic(fresh.revision, fresh.progress)))
            feedback("已开启自动回写。实际读完连续的下一章或卷时才推进。")
        }
    }

    fun canAutoCompleteChapter(bookKey: NovelBookKey, volumeId: String, chapterId: String): Boolean {
        val current = mutable.value
        return current.ready && current.bindings.any { binding ->
            binding.book == bookKey && current.accountOwners[binding.provider] == binding.owner &&
                completionCandidate(binding, volumeId, chapterId) != null
        }
    }

    fun completeChapter(bookKey: NovelBookKey, volumeId: String, chapterId: String) {
        if (!canAutoCompleteChapter(bookKey, volumeId, chapterId)) return
        scope.launch {
            try {
                operations.withLock {
                    val old = mutable.value.bindings
                    val next = old.map { binding ->
                        if (binding.book != bookKey || !ownerIsCurrent(binding)) return@map binding
                        val auto = binding.automatic ?: return@map binding
                        val anchor = completionCandidate(binding, volumeId, chapterId) ?: return@map binding
                        binding.copy(automatic = auto.copy(completed = auto.completed + anchor))
                    }
                    if (next != old) commit(next)
                }
                startAutomatic()
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                if (mutable.value.book == bookKey) mutable.update {
                    it.copy(error = "无法保存此章的完读追踪记录，请检查本机存储后重试。")
                }
            }
        }
    }

    fun retryAutomatic(provider: MangaTrackingProvider) = action(provider) {
        val current = binding() ?: error("请先确认自动追踪条目。")
        val automatic = current.automatic ?: return@action
        check(current.pending == null) { "请先重新对照上次提交，不会自动重发。" }
        put(current.copy(automatic = automatic.copy(issue = null)))
        startAutomatic()
    }

    private fun completionCandidate(binding: NovelTrackingBinding, volumeId: String, chapterId: String): NovelTrackingAnchor? {
        val auto = binding.automatic ?: return null
        if (!auto.remote.canAdvanceAutomatically()) return null
        val anchor = binding.anchorAt(volumeId, chapterId) ?: return null
        val pending = binding.pending
        if (pending != null && pending.chapters == anchor.chapters && pending.volumes == anchor.volumes) return null
        return anchor.takeIf { it.isAfter(auto.remote) && it !in auto.completed }
    }

    private fun ownerIsCurrent(binding: NovelTrackingBinding) =
        accountState.value.accounts[binding.provider]?.ownerId == binding.owner

    private fun startAutomatic() {
        if (!mutable.value.ready || pump?.isActive == true ||
            mutable.value.bindings.none { ownerIsCurrent(it) && it.nextAutomatic() != null }) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var drained = false
            try {
                while (true) {
                    val hadWork = operations.withLock {
                        val binding = mutable.value.bindings.firstOrNull {
                            ownerIsCurrent(it) && it.nextAutomatic() != null
                        } ?: return@withLock false
                        val target = binding.nextAutomatic() ?: return@withLock false
                        mutable.update { it.copy(busy = true) }
                        try { pushAutomatic(binding, target) }
                        finally { mutable.update { it.copy(busy = false) } }
                        true
                    }
                    if (!hadWork) break
                }
                drained = true
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                mutable.update { it.copy(error = "无法保存自动追踪队列，已保留待核对的记录。") }
            } finally {
                if (pump === coroutineContext[Job]) {
                    pump = null
                    if (drained) startAutomatic()
                }
            }
        }
        pump = job
        job.start()
    }

    private suspend fun pushAutomatic(binding: NovelTrackingBinding, anchor: NovelTrackingAnchor) {
        val auto = binding.automatic ?: return
        val expected = MangaTrackingSnapshot(binding.provider, binding.owner, binding.subject, auto.remote, auto.revision, 0L)
        val status = when (auto.remote.status) {
            null, MangaTrackingStatus.PLANNING -> MangaTrackingStatus.READING
            else -> auto.remote.status
        }
        val desired = MangaTrackingProgress(status, anchor.chapters, anchor.volumes)
        fun liveBinding(): NovelTrackingBinding? =
            mutable.value.bindings.firstOrNull { it.matches(binding.book, binding.provider, binding.owner) }
        suspend fun replace(current: NovelTrackingBinding) = commit(
            mutable.value.bindings.filterNot { it.matches(binding.book, binding.provider, binding.owner) } + current)
        try {
            check(ownerIsCurrent(binding)) { "账号已变化，请重新连接并核对。" }
            val result = repository.write(expected, desired, medium = TrackingMedia.NOVEL) {
                val live = liveBinding() ?: error("小说绑定已变化。")
                val current = live.automatic ?: error("自动追踪已关闭。")
                check(live.subject.id == expected.subject.id && live.pending == null &&
                    current.revision == expected.revision && live.nextAutomatic() == anchor && ownerIsCurrent(live)) {
                    "小说绑定或账号已变化，请重新对照。"
                }
                replace(live.copy(
                    local = desired, pending = desired,
                    automatic = current.copy(completed = current.completed.filterNot { it == anchor }),
                ))
                check(ownerIsCurrent(live)) { "账号已变化，请重新连接并核对。" }
            }
            val live = liveBinding() ?: return
            replace(live.withRemote(result))
            mutable.update { state ->
                val viewed = state.reviews[binding.provider]
                if (state.book == binding.book && viewed != null && viewed.remote.ownerId == binding.owner &&
                    viewed.remote.subject.id == result.subject.id) state.copy(
                    reviews = state.reviews + (binding.provider to NovelTrackingReview(randomUuid(), result)),
                    message = "已自动推进并核对 " + binding.provider.label + " 进度。",
                ) else state
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            val live = liveBinding() ?: return
            val current = live.automatic ?: return
            val issue = if (live.pending != null) "提交结果待核对。重新对照只会读取云端。"
                else failure.message?.take(300) ?: "自动回写未完成，请重新对照。"
            replace(live.copy(automatic = current.copy(issue = issue)))
            mutable.update { state ->
                if (state.book == binding.book) state.copy(reviews = state.reviews - binding.provider) else state
            }
        }
    }

    private fun action(provider: MangaTrackingProvider, body: suspend Operation.() -> Unit) {
        val book = mutable.value.book ?: return
        val account = accountState.value.accounts[provider] ?: return
        val request = Operation(book, provider, account.ownerId, epoch)
        if (!mutable.value.ready) return
        scope.launch {
            if (!operations.tryLock()) return@launch
            mutable.update { it.copy(busy = true, message = null, error = null) }
            try {
                request.ensureCurrent()
                request.body()
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (request.stillCurrent()) mutable.update { it.copy(error = failure.message ?: "轻小说进度同步未完成。") }
            } finally {
                mutable.update { it.copy(busy = false) }
                operations.unlock()
            }
        }
    }

    private suspend fun commit(bindings: List<NovelTrackingBinding>) = withContext(NonCancellable) {
        withContext(Dispatchers.IO) { store.write(bindings) }
        mutable.update { it.copy(bindings = bindings) }
    }

    private inner class Operation(
        val book: NovelBookKey,
        val provider: MangaTrackingProvider,
        val owner: String,
        private val view: Long,
    ) {
        fun stillCurrent() = view == epoch && mutable.value.book == book &&
            accountState.value.accounts[provider]?.ownerId == owner
        fun ensureCurrent() { check(stillCurrent()) { "当前作品或账户已变化，请重新核对。" } }

        fun binding(): NovelTrackingBinding? =
            mutable.value.bindings.firstOrNull { it.matches(book, provider, owner) }

        fun requireBinding(remote: MangaTrackingSnapshot): NovelTrackingBinding =
            binding()?.takeIf { it.subject.id == remote.subject.id } ?: error("请先确认绑定这个小说版本。")

        fun reviewed(token: String) = mutable.value.reviews[provider]?.takeIf {
            it.token == token && it.remote.ownerId == owner
        } ?: error("请重新读取并核对云端进度。")

        suspend fun put(value: NovelTrackingBinding) = commit(
            mutable.value.bindings.filterNot { it.matches(book, provider, owner) } + value)

        fun publish(remote: MangaTrackingSnapshot) {
            check(remote.ownerId == owner)
            mutable.update { it.copy(reviews = it.reviews + (provider to NovelTrackingReview(randomUuid(), remote))) }
        }

        fun feedback(message: String) { mutable.update { it.copy(message = message, error = null) } }
    }
}

private class NovelTrackingStore(context: PlatformContext) {
    private val file = StorageFile(context.filesDir, "novel-tracking.json")
    private val atomic = StorageAtomicFile(file)

    fun read(): List<NovelTrackingBinding> {
        val backup = StorageFile(file.path + ".bak")
        if (!file.exists() && !backup.exists()) return emptyList()
        require(maxOf(file.length(), backup.length()) <= 8L * 1024 * 1024)
        val data = atomic.openRead().bufferedReader().use { JSONObject(it.readText()) }
        require(data.optInt("schema") == 1)
        val bindings = data.requiredArray("bindings").rows().map { entry ->
            val provider = MangaTrackingProvider.valueOf(entry.getString("provider"))
            val subject = entry.requiredObject("subject")
            val subjectId = subject.requiredPositive("id").toString()
            val anchors = entry.requiredArray("anchors").rows().map(::decodeTrackingAnchor)
            val automatic = entry.optJSONObject("automatic")?.let { state ->
                NovelTrackingAutomatic(
                    state.getString("revision").also { require(it.matches(Regex("[a-f0-9]{64}"))) },
                    state.requiredObject("remote").progress(),
                    state.requiredArray("completed").rows().map(::decodeTrackingAnchor).also {
                        require(it.size <= 80 && it.distinct().size == it.size && it.all(anchors::contains))
                    },
                    state.optString("issue").takeIf(String::isNotBlank)?.take(300),
                )
            }
            val url = when (provider) {
                MangaTrackingProvider.BANGUMI -> "https://bgm.tv/subject/$subjectId"
                MangaTrackingProvider.ANILIST -> "https://anilist.co/manga/$subjectId"
            }
            NovelTrackingBinding(
                NovelBookKey(entry.getString("source").trackingKey(), entry.getString("book").trackingKey()),
                provider, entry.requiredPositive("owner").toString(),
                MangaTrackingSubject(subjectId, subject.getString("title"), subject.getString("subtitle"), url,
                    subject.optInt("chapters").takeIf { it > 0 }, subject.optInt("volumes").takeIf { it > 0 }),
                entry.requiredObject("local").progress(),
                anchors,
                entry.optJSONObject("pending")?.progress()?.also { require(it.status != null) },
                automatic,
            ).also {
                require(it.anchors.size <= 80 && it.anchors.distinctBy { anchor -> anchor.chapters to anchor.volumes }.size == it.anchors.size)
            }
        }
        require(bindings.distinctBy { Triple(it.book, it.provider, it.owner) }.size == bindings.size)
        return bindings
    }

    fun write(bindings: List<NovelTrackingBinding>) {
        val data = JSONObject().put("schema", 1).put("bindings", JSONArray(bindings.map { binding ->
            JSONObject().put("source", binding.book.sourceId.trackingKey()).put("book", binding.book.id.trackingKey())
                .put("provider", binding.provider.name).put("owner", binding.owner)
                .put("subject", JSONObject().put("id", binding.subject.id).put("title", binding.subject.title)
                    .put("subtitle", binding.subject.subtitle).put("chapters", binding.subject.chapters ?: JSONObject.NULL)
                    .put("volumes", binding.subject.volumes ?: JSONObject.NULL))
                .put("local", binding.local.json()).put("pending", binding.pending?.json() ?: JSONObject.NULL)
                .put("anchors", JSONArray(binding.anchors.map(::encodeTrackingAnchor)))
                .put("automatic", binding.automatic?.let { auto ->
                    JSONObject().put("revision", auto.revision).put("remote", auto.remote.json())
                        .put("completed", JSONArray(auto.completed.map(::encodeTrackingAnchor)))
                        .put("issue", auto.issue ?: JSONObject.NULL)
                } ?: JSONObject.NULL)
        })).toString().encodeToByteArray()
        require(data.size <= 8 * 1024 * 1024) { "轻小说追踪记录已满，请先整理已绑定条目。" }
        val output = atomic.startWrite()
        try { output.write(data); atomic.finishWrite(output) }
        catch (failure: Exception) { atomic.failWrite(output); throw failure }
    }
}

private fun encodeTrackingAnchor(anchor: NovelTrackingAnchor) = JSONObject()
    .put("chapters", anchor.chapters).put("volumes", anchor.volumes)
    .put("volume", anchor.position.volumeId).put("chapter", anchor.position.chapterId)
    .put("title", anchor.position.title.take(300))

private fun decodeTrackingAnchor(anchor: JSONObject) = NovelTrackingAnchor(
    anchor.requiredNonnegative("chapters"), anchor.requiredNonnegative("volumes"),
    NovelTrackingPosition(anchor.getString("volume").trackingKey(), anchor.getString("chapter").trackingKey(),
        anchor.getString("title").take(300)),
)

private fun JSONArray.rows(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
private fun String.trackingKey() = also { require(it.isNotBlank() && it.length <= 1_000) }
private fun JSONObject.progress() = MangaTrackingProgress(
    optString("status").takeIf(String::isNotBlank)?.let(MangaTrackingStatus::valueOf),
    requiredNonnegative("chapters"), requiredNonnegative("volumes"),
)
private fun MangaTrackingProgress.json() = JSONObject()
    .put("status", status?.name ?: JSONObject.NULL).put("chapters", chapters).put("volumes", volumes)
