package dev.mangaflow.novel

import dev.mangaflow.data.SourceException
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRoutingStore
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
                            else if (history != null) put(book.key, NovelFollowResult(
                                updated = history.pending, observed = book, history = history,
                                problem = prior?.takeIf { it.observed === book && it.history?.latest === history.latest }?.problem))
                        }
                    }
                }
            }
        }
    }

    private fun version(id: String) = NovelSourceVersion(DownloadRoutingStore.sourceRevision(novelRouteId(id)),
        if (id == "wenku8") services.websiteAccounts.wenkuRevision.value else 0L)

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
            for (ticket in tickets) {
                val book = ticket.book
                val held = old[book.key]?.takeIf { it.observed === book }
                if (held?.checking == true || retry != null && retry[book.key] !== held) continue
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
                    var paused = false
                    for (ticket in batch) {
                        currentCoroutineContext().ensureActive()
                        if (paused) finish(ticket, "该书源已暂停，请稍后重试")
                        else paused = checkOne(ticket)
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

    private fun finish(ticket: Ticket, problem: String?) {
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
                observed = observed, history = history))
        }
    }

    private suspend fun checkOne(ticket: Ticket): Boolean {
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
            return false
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            val limited = failure is SourceException && (failure.retryAfterSeconds > 0L ||
                (failure.httpStatus ?: 0) in setOf(209, 210, 401, 403, 429, 503))
            val changed = version(expected.sourceId) != ticket.version
            val problem = when {
                changed -> "来源或登录状态已变化"
                failure is NovelMatchRefusal -> failure.reason
                limited -> "来源限制访问，请稍后重试"
                failure is NovelAccessException -> "请检查来源访问权限"
                failure is TimeoutCancellationException -> "书源响应超时"
                failure is DownloadRouteException -> "请检查书源线路"
                else -> "无法核对完整目录"
            }
            finish(ticket, problem)
            return changed || limited || failure is TimeoutCancellationException || failure is DownloadRouteException ||
                failure is NovelAccessException && failure.signInRequired
        }
    }
}
