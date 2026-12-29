package dev.mangaflow.anime

import dev.mangaflow.anime.sources.AnimeCachedDiscoveryPage
import dev.mangaflow.anime.sources.AnimeDiscoveryRepository
import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.anime.sources.IncompleteDoubanCatalogue
import dev.mangaflow.anime.sources.discoveryRetryDelay
import dev.mangaflow.anime.sources.readPause
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Each visible list projects its own source pages. A provider owns its own cursor and retry. */
internal class AnimeDiscoveryLoads(
    private val scope: CoroutineScope,
    private val repository: AnimeDiscoveryRepository,
    private val offline: () -> Boolean,
    private val currentFeed: (String) -> AnimeDiscoveryFeed?,
    private val publishFeed: (String, AnimeDiscoveryFeed) -> Unit,
) {
    private class SourceLoad(val query: AnimeDiscoveryQuery) {
        var feed = AnimeDiscoveryFeed(query)
        var requested = false
        var route: DownloadRouteSnapshot? = null
        var generation = 0L
        var retryAt: Long? = null
        var recoveryAttempts = 0
        var retryRequest: RetryRequest? = null
        var retryAfterVisit: Long? = null
        var revalidatePages = 1
        // A route-less preview or an interrupted replacement is not a verified range.
        var verifiedRange = false
        var refreshRequired = false
        var job: Job? = null
        var recovery: Job? = null
        var nextCachedPage: Deferred<AnimeCachedDiscoveryPage?>? = null
    }

    private data class RetryRequest(val page: Long, val append: Boolean, val lastPage: Long, val error: String)
    private class Projection(val first: List<AnimeDiscoveryItem>, val second: List<AnimeDiscoveryItem>,
        val items: List<AnimeDiscoveryItem>)
    private class Slot(val query: AnimeDiscoveryQuery, val sources: List<SourceLoad>, val cacheEpoch: Long) {
        var projection: Projection? = null

        // Loading, backoff and error changes keep the immutable source lists. A replacement,
        // including one under the same remote key, must reconsider all mutual matches.
        fun project(first: List<AnimeDiscoveryItem>, second: List<AnimeDiscoveryItem>,
            previous: List<AnimeDiscoveryItem>): List<AnimeDiscoveryItem> {
            val last = projection
            if (last != null && last.first === first && last.second === second && previous === last.items)
                return previous
            val items = combineAnimeDiscoveryItems(first, second, previous)
            projection = Projection(first, second, items)
            return items
        }
    }
    private data class RetainedKey(val key: String, val query: AnimeDiscoveryQuery)
    private data class VisibleFeed(val query: AnimeDiscoveryQuery, val visit: Long)
    private val slots = mutableMapOf<String, Slot>()
    private val retained = linkedMapOf<RetainedKey, Slot>()
    private var visibleFeeds = emptyMap<String, VisibleFeed>()
    private var visitSequence = 0L
    private var failureSequence = 0L

    /** A disconnect pauses the timer, not the failed read's identity, budget or server deadline.
     * Resume only the exact visible sources that were already eligible to retry. */
    fun connectivityChanged() {
        val disconnected = offline()
        visibleFeeds.forEach { (key, view) ->
            val slot = slots[key]?.takeIf { it.query == view.query } ?: return@forEach
            if (disconnected) {
                var changed = false
                slot.sources.forEach { source -> if (stopTimer(source)) changed = true }
                if (changed) publish(key, slot)
            } else {
                slot.sources.forEach { source -> scheduleRecovery(key, slot, source) }
            }
        }
    }

    private fun stopTimer(source: SourceLoad): Boolean {
        val timer = source.recovery ?: return false
        source.recovery = null
        timer.cancel()
        source.feed = source.feed.copy(retryScheduled = false, retryAttempt = 0)
        return true
    }

    private fun pauseRecovery(key: String, source: SourceLoad) {
        stopTimer(source)
        val interrupted = source.retryRequest?.takeIf { source.job?.isActive == true }
        if (interrupted != null) {
            // Retire a dispatched automatic retry before releasing the tab. A user-initiated
            // first read may still finish and supply the next visit with its cached page.
            ++source.generation
            source.job?.cancel()
            source.job = null
            rememberRecovery(key, source, interrupted)
            source.feed = source.feed.copy(loading = false, loadingMore = false, retryAttempt = 0,
                error = if (interrupted.append) source.feed.error else interrupted.error,
                moreError = interrupted.error.takeIf { interrupted.append })
        }
    }

    fun visible(keys: Set<String>) {
        val previous = visibleFeeds
        visibleFeeds = buildMap {
            keys.forEach { key ->
                val query = currentFeed(key)?.query ?: return@forEach
                put(key, previous[key]?.takeIf { it.query == query } ?: VisibleFeed(query, ++visitSequence))
            }
        }
        val leaving = previous.keys - visibleFeeds.keys
        leaving.forEach { key ->
            slots[key]?.let { slot ->
                var changed = false
                slot.sources.forEach { source ->
                    source.nextCachedPage?.cancel()
                    source.nextCachedPage = null
                    val before = source.feed
                    pauseRecovery(key, source)
                    if (source.feed !== before) changed = true
                }
                if (changed) publish(key, slot)
            }
        }
    }

    fun reset(key: String) {
        val previous = slots.remove(key) ?: return
        previous.projection = null
        previous.sources.forEach { source ->
            pauseRecovery(key, source)
            ++source.generation
            source.job?.cancel()
            source.nextCachedPage?.cancel()
            source.job = null
            source.nextCachedPage = null
            source.feed = source.feed.copy(loading = false, loadingMore = false, retryScheduled = false, retryAttempt = 0)
        }
        if (previous.cacheEpoch != repository.cacheEpoch) return
        val identity = RetainedKey(key, previous.query)
        retained.remove(identity)
        retained[identity] = previous
        while (retained.size > 24) retained.remove(retained.keys.first())
    }

    fun ensure(key: String) {
        val slot = slot(key) ?: return
        slot.sources.forEach { source ->
            val feed = source.feed
            val routeChanged = source.requested && source.route != routeFor(source.query)
            val needsFetch = when {
                routeChanged -> true
                source.job?.isActive == true -> false
                source.query.calendar && feed.fetchedAt?.let { !repository.isCurrentWeek(it) } == true -> true
                feed.error != null || feed.moreError != null -> false
                else -> !source.verifiedRange || feed.fetchedAt?.let { !repository.isFresh(source.query, it) } != false
            }
            if (needsFetch) load(key, slot, source, append = false,
                force = routeChanged || source.refreshRequired || (source.verifiedRange && feed.page > 1),
                preserveRange = !routeChanged && feed.items.isNotEmpty() && feed.page > 1)
            else scheduleRecovery(key, slot, source)
        }
    }

    fun refresh(key: String) {
        val slot = slot(key) ?: return
        slot.sources.forEach { source ->
            if (source.job?.isActive == true && source.route == routeFor(source.query)) return@forEach
            load(key, slot, source, append = false, force = true, preserveRange = source.feed.items.isNotEmpty())
        }
    }

    /** A foreground reconnect is consent for one particular failed read. Do not
     * create a new slot, switch routes or reuse the button for a replacement query. */
    fun retryOnReconnect(key: String, request: Long) {
        if (offline()) return
        val slot = slots[key] ?: return
        val source = slot.sources.singleOrNull() ?: return
        if (visibleFeeds[key]?.query != slot.query || currentFeed(key)?.reconnectRequest != request ||
            source.feed.reconnectRequest != request || source.job?.isActive == true ||
            slot.cacheEpoch != repository.cacheEpoch || source.route == null || source.route != routeFor(source.query) ||
            source.feed.retryScheduled || source.feed.query.calendar &&
                source.feed.fetchedAt?.let { !repository.isCurrentWeek(it) } == true) return
        if (source.feed.error == null && source.feed.moreError == null) return
        load(key, slot, source, append = source.feed.moreError != null, force = true,
            preserveRange = source.revalidatePages > 1, reconnect = true)
    }

    fun retry(key: String) {
        val slot = loadedSlot(key) ?: return
        val failed = slot.sources.filter { it.feed.error != null || it.feed.moreError != null }
        failed.filter { it.job?.isActive != true }.forEach { source ->
            load(key, slot, source, append = source.feed.moreError != null, force = true,
                preserveRange = source.revalidatePages > 1)
        }
    }

    fun more(key: String) {
        val slot = loadedSlot(key) ?: return
        slot.sources.filter { it.feed.hasMore && it.job?.isActive != true && it.feed.error == null &&
            it.feed.moreError == null }.forEach { source ->
            load(key, slot, source, append = true, force = false)
        }
    }

    private fun loadedSlot(key: String): Slot? {
        val slot = slot(key) ?: return null
        if (slot.sources.any { it.requested }) return slot
        // The displayed retry or pagination action may predate a cache clear. Restart at page one.
        if (visibleFeeds[key]?.query == slot.query) ensure(key)
        return null
    }

    /** Approaching the end of a touch grid may decode one existing page per source. Only more() advances it. */
    fun prepareCachedPage(key: String) {
        val slot = slots[key] ?: return
        if (visibleFeeds[key]?.query != slot.query || currentFeed(key)?.query != slot.query ||
            slot.cacheEpoch != repository.cacheEpoch) return
        slot.sources.forEach { source ->
            val feed = source.feed
            val route = source.route ?: return@forEach
            if (source.nextCachedPage != null || source.job?.isActive == true || !feed.hasMore ||
                feed.page !in 1 until Int.MAX_VALUE || feed.error != null || feed.moreError != null ||
                routeFor(source.query) != route) return@forEach
            source.nextCachedPage = scope.async {
                try { repository.cachedPage(source.query, feed.page + 1, route, freshOnly = true) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
            }
        }
    }

    private fun slot(key: String): Slot? {
        val query = currentFeed(key)?.query ?: return null
        if (visibleFeeds[key]?.query != query) return null
        slots[key]?.takeIf { it.query == query && it.cacheEpoch == repository.cacheEpoch }?.let { return it }
        reset(key)
        val queries = listOf(query.copy(combined = false)) + listOfNotNull(animeDiscoveryPeerQuery(query))
        val saved = retained.remove(RetainedKey(key, query))?.takeIf { candidate ->
            candidate.cacheEpoch == repository.cacheEpoch && candidate.sources.map { it.query } == queries && candidate.sources.all { source ->
                !source.requested || source.route == routeFor(source.query)
            }
        }
        return (saved ?: Slot(query, queries.map(::SourceLoad), repository.cacheEpoch)).also {
            slots[key] = it
            if (saved != null) publish(key, it)
        }
    }

    private fun routeFor(query: AnimeDiscoveryQuery) = runCatching { repository.route(query) }.getOrNull()

    private fun load(key: String, slot: Slot, source: SourceLoad, append: Boolean, force: Boolean,
        preserveRange: Boolean = false, recoveryRequest: RetryRequest? = null, reconnect: Boolean = false) {
        val query = source.query
        val routeResult = runCatching { repository.route(query) }
        val route = routeResult.getOrNull()
        val routeChanged = source.requested && source.route != route
        val previousWeek = query.calendar && source.feed.fetchedAt?.let { !repository.isCurrentWeek(it) } == true
        // Manual refresh can replace a local backoff, never a server deadline. In
        // particular it must not reset the attempt counter or flash an empty feed.
        if (!routeChanged && !previousWeek && recoveryRequest == null &&
            source.feed.retryNotBeforeMillis?.let { it > monotonicTimeMillis() } == true) return
        val paging = append && !routeChanged && !previousWeek
        val before = if (routeChanged || previousWeek) AnimeDiscoveryFeed(query) else source.feed
        val page = if (paging) before.page.toLong() + 1 else 1L
        val lastPage = if (!paging && !routeChanged && preserveRange) before.page.coerceAtLeast(1).toLong() else page
        val reopening = recoveryRequest != null && source.recoveryAttempts >= RETRY_DELAYS.size
        if (recoveryRequest != null && (routeChanged || source.retryRequest !== recoveryRequest ||
                (reopening && !mayReloadOnReturn(key, slot, source, recoveryRequest)) || page != recoveryRequest.page ||
                paging != recoveryRequest.append || lastPage != recoveryRequest.lastPage)) return
        if (recoveryRequest == null) {
            source.recoveryAttempts = 0
            source.retryRequest = null
            source.retryAfterVisit = null
        } else if (!reopening) source.recoveryAttempts++
        val request = ++source.generation
        val prepared = source.nextCachedPage?.takeIf { paging && !force }
        if (prepared == null) source.nextCachedPage?.cancel()
        source.nextCachedPage = null
        source.requested = true
        source.route = route
        source.retryAt = null
        if (!paging) {
            source.revalidatePages = lastPage.toInt()
            source.verifiedRange = false
            source.refreshRequired = force
        }
        // A timer that just fired hands its state directly to loading without flashing
        // the terminal error row between attempts. Only a manual read cancels it.
        if (recoveryRequest == null) stopTimer(source) else source.recovery = null
        source.job?.cancel()
        source.feed = before.copy(loading = !paging, loadingMore = paging,
            error = if (paging) before.error else null, moreError = null,
            retryScheduled = false, retryAttempt = if (reopening) 1 else source.recoveryAttempts,
            retryNotBeforeMillis = null, failureStatus = null, reconnectRequest = null)
        publish(key, slot)
        fun ownsRequest() = slots[key] === slot && slot.cacheEpoch == repository.cacheEpoch && currentFeed(key)?.query == slot.query &&
            source.generation == request && routeFor(query) == route
        fun update(transform: (AnimeDiscoveryFeed) -> AnimeDiscoveryFeed) {
            if (!ownsRequest()) return
            source.feed = transform(source.feed)
            publish(key, slot)
        }
        // Let one dispatched read finish so a late success or provider cooldown is
        // retained. Never go from disk to network, or request a further page of a
        // range refresh, for a hidden tab. Partial ranges must not replace the list.
        fun canContinueRead(): Boolean {
            if (!ownsRequest()) return false
            if (visibleFeeds[key]?.query == slot.query) return true
            if (recoveryRequest != null) rememberRecovery(key, source, recoveryRequest)
            update { feed ->
                feed.copy(loading = false, loadingMore = false, retryScheduled = false, retryAttempt = 0,
                    error = if (paging) feed.error else recoveryRequest?.error ?: before.error,
                    moreError = if (paging) recoveryRequest?.error ?: before.moreError else before.moreError,
                    retryNotBeforeMillis = before.retryNotBeforeMillis, failureStatus = before.failureStatus,
                    reconnectRequest = before.reconnectRequest)
            }
            return false
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var cancelled = false
            try {
                require(page in 1..Int.MAX_VALUE.toLong()) { "分页位置已超出来源支持范围。" }
                val cached = when {
                    prepared != null -> try {
                        prepared.await()
                    } catch (_: CancellationException) {
                        // Prefetch is optional. Only cancellation of this page request is terminal.
                        currentCoroutineContext().ensureActive()
                        null
                    }
                    !paging && before.items.isEmpty() -> repository.cachedPage(query, page.toInt(), route)
                    else -> null
                }
                currentCoroutineContext().ensureActive()
                if (!ownsRequest()) return@launch
                val fresh = cached?.takeIf { !force && repository.canReuse(it, query, page.toInt(), route) }?.value
                if (!paging && fresh == null && cached != null) {
                    val preview = cached.value
                    update { it.copy(items = preview.items, page = preview.page, hasMore = preview.hasMore,
                        fetchedAt = preview.fetchedAt) }
                }
                if (fresh == null && !canContinueRead()) return@launch
                var result = fresh ?: repository.browse(query, page.toInt(), forceRefresh = force, route = routeResult.getOrThrow())
                check(result.page == page.toInt()) { "来源返回了不同的页码。" }
                val replacement = result.items.toMutableList()
                var fetchedAt = result.fetchedAt
                // Revalidate the loaded range as one snapshot; an incomplete refresh keeps the old range.
                while (!paging && result.hasMore && result.page.toLong() < lastPage) {
                    if (!canContinueRead()) return@launch
                    val nextPage = result.page + 1
                    result = repository.browse(query, nextPage, forceRefresh = force, route = routeResult.getOrThrow())
                    check(result.page == nextPage) { "来源返回了不同的页码。" }
                    replacement += result.items
                    fetchedAt = minOf(fetchedAt, result.fetchedAt)
                }
                currentCoroutineContext().ensureActive()
                update { feed ->
                    val items = if (paging) feed.items + result.items else replacement
                    feed.copy(items = items.distinctBy { it.key }, page = result.page, hasMore = result.hasMore,
                        loading = false, loadingMore = false, error = null, moreError = null,
                        retryScheduled = false, retryAttempt = 0,
                        fetchedAt = if (paging) minOf(feed.fetchedAt ?: fetchedAt, fetchedAt) else fetchedAt)
                }
                if (ownsRequest()) {
                    source.verifiedRange = true
                    source.refreshRequired = false
                    if (query.calendar) {
                        // Every weekday is a projection of one weekly response. A refreshed
                        // week supersedes older retained day lists and their failure states.
                        retained.entries.removeAll { (identity, saved) ->
                            identity.query.calendar && saved.sources.any {
                                it.feed.fetchedAt != fetchedAt || it.feed.error != null
                            }
                        }
                    }
                    source.revalidatePages = 1
                    source.retryRequest = null
                    source.retryAt = null
                    source.retryAfterVisit = null
                    source.recoveryAttempts = 0
                }
            } catch (failure: Exception) {
                if (!currentCoroutineContext().isActive) {
                    cancelled = true
                    update { it.copy(loading = false, loadingMore = false, retryScheduled = false, retryAttempt = 0) }
                    currentCoroutineContext().ensureActive()
                }
                if (!ownsRequest()) return@launch
                val message = when (failure) {
                    is CancellationException -> "来源中断了读取，请重试。"
                    is AnimeSourceException, is DownloadRouteException -> failure.message
                    else -> null
                } ?: "这一栏暂未取得，可单独重试。"
                val response = failure as? AnimeSourceException
                val pause = response?.readPause()
                // An explicitly armed reconnect is a single read. Offer that control only
                // once automatic recovery no longer owns a pending network attempt.
                if (!reconnect) rememberRecovery(key, source, RetryRequest(page, paging, lastPage, message), failure)
                val pending = source.retryAt != null && source.retryAfterVisit == null
                val reconnectRequest = if (!pending && slot.sources.size == 1 && page == lastPage && response != null &&
                    response.httpStatus == null && pause == null && discoveryRetryDelay(response) != null) ++failureSequence else null
                update { it.copy(loading = false, loadingMore = false,
                    error = if (paging) it.error else message, moreError = message.takeIf { paging },
                    retryScheduled = false, retryAttempt = 0, retryNotBeforeMillis = pause?.until,
                    failureStatus = response?.httpStatus, reconnectRequest = reconnectRequest) }
            } finally {
                prepared?.cancel()
                if (source.generation == request) {
                    source.job = null
                    if (!cancelled && slots[key] === slot && currentFeed(key)?.query == slot.query &&
                        visibleFeeds[key]?.query == slot.query &&
                        (slot.cacheEpoch != repository.cacheEpoch || routeFor(query) != route)) ensure(key)
                    else if (!cancelled && ownsRequest()) scheduleRecovery(key, slot, source)
                }
            }
        }
        source.job = job
        job.start()
    }

    private fun rememberRecovery(key: String, source: SourceLoad, request: RetryRequest, failure: Exception? = null) {
        val remaining = RETRY_DELAYS.getOrNull(source.recoveryAttempts)
        // Cached cards do not make a failed home refresh successful. After the normal
        // budget, allow only one revalidation on a new visit, keeping the full loaded range.
        val canReopen = remaining == null && isHomeRead(key, request)
        val backoff = remaining ?: RETRY_DELAYS.last().takeIf { canReopen }
        val wait = backoff?.let {
            if (failure == null || failure is IncompleteDoubanCatalogue) it
            else discoveryRetryDelay(failure, transientDelay = it)?.coerceAtLeast(it)
        }
        source.retryAt = wait?.let { monotonicTimeMillis() + it }
        source.retryRequest = request.takeIf { wait != null }
        source.retryAfterVisit = visitSequence.takeIf { wait != null && canReopen }
    }

    private fun isHomeRead(key: String, request: RetryRequest): Boolean =
        key == animeDiscoveryFeedKey(AnimeDiscoveryTab.HOME) && !request.append && request.page == 1L

    private fun mayReloadOnReturn(key: String, slot: Slot, source: SourceLoad, request: RetryRequest): Boolean {
        val view = visibleFeeds[key]?.takeIf { it.query == slot.query } ?: return false
        return isHomeRead(key, request) && source.retryAfterVisit?.let { view.visit > it } == true
    }

    private fun scheduleRecovery(key: String, slot: Slot, source: SourceLoad) {
        val deadline = source.retryAt ?: return
        val retry = source.retryRequest ?: return
        val view = visibleFeeds[key]?.takeIf { it.query == slot.query } ?: return
        val reopening = source.recoveryAttempts >= RETRY_DELAYS.size
        if (offline() || source.job?.isActive == true || source.recovery != null ||
            (reopening && !mayReloadOnReturn(key, slot, source, retry))) return
        val generation = source.generation
        lateinit var recovery: Job
        recovery = scope.launch(start = CoroutineStart.LAZY) {
            try {
                delay((deadline - monotonicTimeMillis()).coerceAtLeast(1L))
                if (!offline() && slots[key] === slot && currentFeed(key)?.query == slot.query && source.generation == generation &&
                    source.retryRequest === retry && visibleFeeds[key] === view) {
                    if (slot.cacheEpoch != repository.cacheEpoch || source.route != routeFor(source.query)) {
                        ensure(key)
                        return@launch
                    }
                    load(key, slot, source, append = retry.append, force = true,
                        preserveRange = !retry.append && retry.lastPage > 1, recoveryRequest = retry)
                }
            } finally {
                if (source.recovery === recovery) {
                    source.recovery = null
                    source.feed = source.feed.copy(retryScheduled = false, retryAttempt = 0)
                    if (slots[key] === slot && source.generation == generation) publish(key, slot)
                }
            }
        }
        source.recovery = recovery
        source.feed = source.feed.copy(retryScheduled = true, retryAttempt = if (reopening) 1 else source.recoveryAttempts + 1)
        publish(key, slot)
        if (!recovery.start() && source.recovery === recovery) {
            source.recovery = null
            source.feed = source.feed.copy(retryScheduled = false, retryAttempt = 0)
            publish(key, slot)
        }
    }

    private fun publish(key: String, slot: Slot) {
        val previous = currentFeed(key)?.takeIf { it.query == slot.query } ?: return
        val primary = slot.sources.first().feed
        val peer = slot.sources.getOrNull(1)?.feed
        if (peer == null) {
            publishFeed(key, primary.copy(query = slot.query,
                items = slot.project(primary.items, emptyList(), previous.items)))
            return
        }
        val items = slot.project(primary.items, peer.items, previous.items)
        val loading = primary.loading || peer.loading
        val sourceErrors = slot.sources.mapNotNull { source ->
            (source.feed.error ?: source.feed.moreError)?.let { source.query.provider to it }
        }.toMap()
        val scheduled = slot.sources.filter { it.feed.retryScheduled }
        val failed = slot.sources.map { it.feed }.filter { it.error != null || it.moreError != null }
        publishFeed(key, previous.copy(
            items = items, page = maxOf(primary.page, peer.page),
            hasMore = slot.sources.any { it.feed.hasMore && it.feed.error == null && it.feed.moreError == null },
            loading = loading, loadingMore = primary.loadingMore || peer.loadingMore,
            error = sourceErrors.values.firstOrNull().takeIf { items.isEmpty() && !loading },
            moreError = primary.moreError ?: peer.moreError,
            fetchedAt = listOfNotNull(primary.fetchedAt, peer.fetchedAt).minOrNull(),
            sourceErrors = sourceErrors,
            retryScheduled = scheduled.isNotEmpty(),
            retryAttempt = (scheduled.ifEmpty { slot.sources }).maxOf { it.feed.retryAttempt },
            // The other provider may still be available for an independent retry.
            retryNotBeforeMillis = failed.takeIf { feeds -> feeds.all { it.retryNotBeforeMillis != null } }
                ?.mapNotNull { it.retryNotBeforeMillis }?.minOrNull(),
            failureStatus = failed.map { it.failureStatus }.distinct().singleOrNull(),
            reconnectRequest = null,
        ))
    }

    private companion object {
        val RETRY_DELAYS = longArrayOf(450L, 1_500L, 4_000L)
    }
}
