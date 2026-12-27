package dev.mangaflow.novel

import dev.mangaflow.data.SourceException
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.NetworkFailureKind
import dev.mangaflow.net.networkFailureKind
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout

/** Shelf and calendar share one check per edition. Opening either surface only
 * projects the on-device history. A refresh owns the exact shelf rows shown. */
internal class NovelFollowChecks(private val services: NovelServices, private val scope: CoroutineScope) {
    private val library = services.library
    private val providers = services.online.associate { it.id to Mutex() }
    private val transfers = Semaphore(2)
    private val rows = MutableStateFlow<Map<NovelBookKey, NovelFollowResult>>(emptyMap())
    val results = rows.asStateFlow()

    private class Ticket(
        val book: NovelBook, val subscription: NovelBookKey, val version: NovelSourceVersion,
        val epoch: Long, val baseline: NovelNotice?,
    )
    private class Pause(val problem: String, val retryAt: Long?)

    init {
        scope.launch(Dispatchers.Default) {
            library.awaitLoaded()
            var previous: NovelLibraryState? = null
            library.state.collect { shelf ->
                val last = previous
                previous = shelf
                if (last != null && last.saved === shelf.saved && last.following === shelf.following &&
                    last.followHistory === shelf.followHistory && last.restoreEpoch == shelf.restoreEpoch) return@collect
                rows.update { old ->
                    val current = library.state.value
                    if (current.saved !== shelf.saved || current.following !== shelf.following ||
                        current.followHistory !== shelf.followHistory || current.restoreEpoch != shelf.restoreEpoch)
                        return@update old
                    buildMap {
                        for (book in shelf.saved) {
                            if (book.key !in shelf.following || book.sourceId !in providers) continue
                            val history = shelf.followHistory[book.key]
                            val prior = old[book.key]
                            if (prior != null && prior.observed === book &&
                                (prior.checking || prior.history === history)) put(book.key, prior)
                            else if (history != null) {
                                val retained = prior?.takeIf { it.observed === book && it.history?.latest === history.latest }
                                put(book.key, NovelFollowResult(updated = history.pending, observed = book,
                                    history = history, problem = retained?.problem, retryAt = retained?.retryAt))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun version(id: String) = NovelSourceVersion(DownloadRoutingStore.sourceRevision(novelRouteId(id)),
        if (id == "wenku8") services.websiteAccounts.wenku8State.value.generation else 0L)

    fun refresh(
        shown: NovelLibraryState, retry: Map<NovelBookKey, NovelFollowResult>?, permitted: Set<NovelBookKey>?,
    ) {
        val live = library.state.value
        if (live.readUnavailable || shown.readUnavailable || live.restoreEpoch != shown.restoreEpoch ||
            live.saved !== shown.saved || live.following !== shown.following || live.followHistory !== shown.followHistory) return
        // Following a book again inserts a new key instance, even when its
        // saved metadata and empty initial baseline are indistinguishable.
        val subscriptions = shown.following.associateBy { it }
        val versions = mutableMapOf<String, NovelSourceVersion>()
        val tickets = shown.saved.mapNotNull { book ->
            val subscription = subscriptions[book.key] ?: return@mapNotNull null
            if (book.sourceId !in providers ||
                permitted != null && book.key !in permitted) return@mapNotNull null
            val failed = retry?.get(book.key)
            if (retry != null && (failed?.problem == null || failed.observed !== book)) return@mapNotNull null
            Ticket(book, subscription, versions.getOrPut(book.sourceId) { version(book.sourceId) }, shown.restoreEpoch,
                shown.followHistory[book.key]?.latest)
        }
        rows.update { old ->
            val claimed = old.toMutableMap()
            val now = monotonicTimeMillis()
            for (ticket in tickets) {
                val book = ticket.book
                val held = old[book.key]?.takeIf { it.observed === book }
                if (held?.checking == true || held?.retryAt?.let { it > now } == true ||
                    retry != null && retry[book.key] !== held) continue
                val history = shown.followHistory[book.key]
                claimed[book.key] = NovelFollowResult(updated = history?.pending == true, observed = book,
                    history = history, request = ticket)
            }
            claimed
        }
        // One serial lane per source. Do not flood a throttled origin with queued
        // work, and do not let it prevent unrelated providers from finishing.
        val active = rows.value
        tickets.filter { active[it.book.key]?.request === it }.groupBy { it.book.sourceId }.forEach { (id, batch) ->
            scope.launch(Dispatchers.IO) {
                providers.getValue(id).withLock {
                    for ((index, ticket) in batch.withIndex()) {
                        currentCoroutineContext().ensureActive()
                        val pause = checkOne(ticket) ?: continue
                        // One publication for the remaining rows, all with the exact same
                        // explanation. A large offline shelf must not emit one map per book.
                        if (index < batch.lastIndex) stopBatch(batch.subList(index + 1, batch.size), pause)
                        break
                    }
                }
            }
        }
    }

    private fun owns(ticket: Ticket): Boolean {
        val current = library.state.value
        return current.restoreEpoch == ticket.epoch && current.following.any { it === ticket.subscription } &&
            current.followHistory[ticket.book.key]?.latest === ticket.baseline &&
            current.saved.any { it === ticket.book } && rows.value[ticket.book.key]?.request === ticket
    }

    private fun finish(ticket: Ticket, problem: String?, retryAt: Long? = null) {
        val key = ticket.book.key
        rows.update { current ->
            if (current[key]?.request !== ticket) return@update current
            val shelf = library.state.value
            val observed = shelf.saved.firstOrNull { it.key == key }
            if (shelf.restoreEpoch != ticket.epoch || key !in shelf.following || observed == null)
                return@update current - key
            val history = shelf.followHistory[key]
            val failure = problem?.takeIf { observed === ticket.book && history?.latest === ticket.baseline &&
                shelf.following.any { it === ticket.subscription } }
            current + (key to NovelFollowResult(updated = history?.pending == true, problem = failure,
                observed = observed, history = history, retryAt = retryAt.takeIf { failure != null }))
        }
    }

    private fun stopBatch(tickets: List<Ticket>, pause: Pause) {
        rows.update { current ->
            val shelf = library.state.value
            val saved = shelf.saved.associateBy { it.key }
            val subscriptions = shelf.following.associateBy { it }
            val next = current.toMutableMap()
            for (ticket in tickets) {
                val key = ticket.book.key
                if (current[key]?.request !== ticket) continue
                val observed = saved[key]
                if (shelf.restoreEpoch != ticket.epoch || subscriptions[key] !== ticket.subscription || observed == null) {
                    next.remove(key)
                    continue
                }
                val history = shelf.followHistory[key]
                val same = observed === ticket.book && history?.latest === ticket.baseline
                next[key] = NovelFollowResult(updated = history?.pending == true, observed = observed,
                    history = history, problem = pause.problem.takeIf { same }, retryAt = pause.retryAt.takeIf { same })
            }
            next
        }
    }

    private suspend fun checkOne(ticket: Ticket): Pause? {
        val expected = ticket.book
        fun current() = owns(ticket) && version(expected.sourceId) == ticket.version
        try {
            val (fresh, history) = transfers.withPermit {
                withTimeout(25_000L) {
                    check(current())
                    DownloadRoutingStore.activeSourceSnapshot(novelRouteId(expected.sourceId))
                    val detail = services.detail(expected)
                    val book = detail.book
                    if (!expected.sameReadingEdition(book)) throw NovelMatchRefusal("来源返回了其他版本，请重新核对原书。")
                    val tail = requireNotNull(detail.volumes.lastOrNull())
                    check(current())
                    val chapters = services.chapters(book, tail)
                    val observed = detail.observeFollow(tail, chapters, library.state.value.followHistory[book.key])
                    book.copy(latest = chapters.last().title, remoteUuid = book.remoteUuid.ifBlank { expected.remoteUuid }) to observed
                }
            }
            val accepted = library.refreshSavedBook(expected, fresh, history, ::current)
            finish(ticket, if (accepted) null else "书架或来源已变化")
            return null
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            val status = (failure as? SourceException)?.httpStatus
            val limited = failure is SourceException && (failure.retryAfterSeconds > 0L ||
                status == 209 || status == 210 || status == 429 || status == 503)
            val changed = version(expected.sourceId) != ticket.version
            val network = networkFailureKind(failure)
            val retryAt = failure.novelRetryAt().takeUnless { changed }
            val reason = when {
                expected.sourceId == "wenku8" && services.websiteAccounts.wenku8State.value.status == WenkuStatus.EXPIRED ->
                    "文库登录已失效，请重新登录"
                changed -> "来源或登录状态已变化"
                failure is NovelMatchRefusal -> failure.reason
                status == 401 || failure is NovelAccessException && failure.signInRequired -> "请在原站核对登录"
                status == 403 -> "来源拒绝访问，请核对权限"
                status == 209 || status == 210 -> "请查看原站验证要求"
                limited -> if (retryAt == null) "来源繁忙或限流，请稍后重试" else "来源暂时受限"
                failure is NovelAccessException -> failure.novelMessage("请检查来源访问权限")
                failure is TimeoutCancellationException -> "书源响应超时"
                failure is DownloadRouteException -> "请检查书源线路"
                network == NetworkFailureKind.NO_NETWORK -> "设备离线，联网后可重试"
                network != null -> "书源连接中断，请检查网络"
                else -> "无法核对完整目录"
            }
            val problem = if (retryAt == null) reason else "$reason · ${novelRetryTime(retryAt)} 后可重试"
            finish(ticket, problem, retryAt)
            return Pause(problem, retryAt).takeIf {
                changed || limited || network != null || failure is TimeoutCancellationException ||
                    failure is DownloadRouteException || failure is NovelAccessException && failure.providerDenied ||
                    status == 401 || status == 403 || status == 408 || status != null && status in 500..599
            }
        }
    }
}
