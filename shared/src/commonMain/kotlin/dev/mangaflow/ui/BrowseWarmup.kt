package dev.mangaflow.ui

import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import dev.mangaflow.BrowseState
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.data.Page
import dev.mangaflow.data.UnifiedMangaRepository
import dev.mangaflow.data.sources.repairPicacgCoverUrl
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.PrefetchByteBudget
import dev.mangaflow.experience.prefetchOriginalPage
import dev.mangaflow.experience.readerPageCacheKey
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.storage.ReadingProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The visible cover and its optional disk warm must use the same URL-bound credentials. */
internal data class MangaCoverIdentity(val url: String, val headers: Map<String, String>, val cacheKey: String)

private fun Manga.requestCoverUrl(): String = if (sourceId == "picacg") repairPicacgCoverUrl(coverUrl) else coverUrl

internal val LocalBrowseWarmupEnabled = compositionLocalOf { false }

/** Distances from actual work keys exclude headers, loading cells and pagination footers. */
internal fun <T> browsePageTail(items: List<T>, key: (T) -> String): Map<String, Int> = buildMap {
    for (distance in 0 until minOf(items.size, 13)) put(key(items[items.lastIndex - distance]), distance)
}

internal inline fun <T> nearBrowsePage(visible: List<T>, tail: Map<String, Int>,
    isWork: (T) -> Boolean, key: (T) -> Any): Boolean {
    var works = 0
    var remaining = Int.MAX_VALUE
    for (item in visible) if (isWork(item)) {
        works++
        (key(item) as? String)?.let { tail[it] }?.let { remaining = minOf(remaining, it) }
    }
    return works > 0 && remaining <= works.coerceIn(3, 12)
}

internal inline fun LazyGridLayoutInfo.nearBrowsePage(tail: Map<String, Int>, isWork: (Any?) -> Boolean): Boolean =
    nearBrowsePage(visibleItemsInfo, tail, {
        it.size.height > 0 && it.offset.y < viewportEndOffset && it.offset.y + it.size.height > viewportStartOffset &&
            isWork(it.contentType)
    }, { it.key })

@Composable
internal fun BrowseGridPagination(grid: LazyGridState, owner: String, refreshedAt: Long, count: Int,
    tail: Map<String, Int>, type: String, enabled: Boolean, fillViewport: Boolean, onMore: () -> Unit) {
    var requested by remember(owner, refreshedAt) { mutableIntStateOf(-1) }
    val near by remember(grid, tail, type, fillViewport) { derivedStateOf {
        !grid.lastScrolledBackward && (grid.lastScrolledForward || fillViewport && !grid.canScrollForward) &&
            grid.layoutInfo.nearBrowsePage(tail) { it == type }
    } }
    LaunchedEffect(owner, refreshedAt, enabled, near, count) {
        if (enabled && near && count > 0 && requested != count) {
            requested = count
            onMore()
        }
    }
}

@Composable
internal fun PrepareDiscoveryPage(state: BrowseState, grid: LazyGridState, active: Boolean,
    prepare: suspend (BrowseState) -> Unit, visibleBooks: List<Manga> = state.items) {
    val context = LocalMangaContext.current
    val policy = remember(context) { ExperiencePolicyStore.get(context) }
    val tail = remember(visibleBooks) { browsePageTail(visibleBooks, Manga::id) }
    val eligible = active && !state.isSearch && state.hasMore && !state.loading && !state.refreshing &&
        !state.loadingMore && state.error == null && state.failedPage == null && tail.isNotEmpty()
    var attempted by remember(state.cacheKey, state.updatedAt, state.page, grid) { mutableStateOf(false) }
    if (!eligible) return
    LaunchedEffect(state.cacheKey, state.updatedAt, state.page, tail, grid, policy) {
        policy.state.map { it.browseWarmup }.distinctUntilChanged().collectLatest { allowed ->
            if (allowed) snapshotFlow {
                grid.lastScrolledForward && !grid.lastScrolledBackward &&
                    grid.layoutInfo.nearBrowsePage(tail) { it == "browse-book" || it == "ranking-book" }
            }.collectLatest { approaching ->
                if (approaching && !attempted) {
                    attempted = true
                    prepare(state)
                }
            }
        }
    }
}

@Composable
internal fun mangaCoverIdentity(manga: Manga, repository: MangaRepository): MangaCoverIdentity {
    val headers = if (manga.coverUrl.isBlank()) emptyMap() else repository.imageHeaders(manga.id, "")
    return remember(manga.coverUrl, manga.sourceId, headers) {
        val url = manga.requestCoverUrl()
        MangaCoverIdentity(url, headers, readerPageCacheKey(Page(0, url), headers, manga.sourceId))
    }
}

// A cached page can outlive a source being disabled or moved to a private profile.
private fun UnifiedMangaRepository.canWarm(work: Manga): Boolean =
    canAssociateWorkSource(work, work.sourceId) && !isAdultSource(work.sourceId)

/** Observe the existing click target; warming never intercepts or delays its real action. */
@Composable
internal fun Modifier.browseIntentWarmup(
    manga: Manga, repository: MangaRepository, interaction: MutableInteractionSource, enabled: Boolean = true,
): Modifier {
    if (!enabled || !LocalBrowseWarmupEnabled.current || manga.sourceId == "local" ||
        repository !is UnifiedMangaRepository) return this
    val context = LocalMangaContext.current
    val policy = remember(context) { ExperiencePolicyStore.get(context) }
    var attempted by remember(repository, manga.id) { mutableStateOf(false) }
    LaunchedEffect(repository, manga.id, interaction, policy) {
        // Press bypasses hover dwell. A release hands the live read to the opening directory.
        // Scroll cancellation still retires the speculative job.
        val contacts = mutableSetOf<Interaction>()
        var pending: Job? = null
        interaction.interactions.collect { event ->
            when (event) {
                is PressInteraction.Press, is HoverInteraction.Enter, is FocusInteraction.Focus -> contacts.add(event)
                is PressInteraction.Release -> contacts.remove(event.press)
                is PressInteraction.Cancel -> contacts.remove(event.press)
                is HoverInteraction.Exit -> contacts.remove(event.enter)
                is FocusInteraction.Unfocus -> contacts.remove(event.focus)
                else -> return@collect
            }
            if (contacts.isEmpty()) {
                if (event !is PressInteraction.Release || !attempted) pending?.cancel()
                pending = null
            } else if (!attempted && (pending == null || event is PressInteraction.Press)) {
                pending?.cancel()
                pending = launch {
                    if (event !is PressInteraction.Press) delay(90L)
                    if (!policy.state.value.browseWarmup || attempted) return@launch
                    try {
                        withTimeoutOrNull(2_500L) {
                            policy.withBrowseWarmupAdmission(manga.sourceId) {
                                if (!repository.canWarm(manga)) return@withBrowseWarmupAdmission
                                attempted = true
                                withContext(Dispatchers.IO) { repository.prewarmDetail(manga.id) }
                            }
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        // A speculative catalogue failure never replaces the visible page with an error.
                    }
                }
            }
        }
    }
    return this
}

private data class BrowseWindow(val firstSlot: Int, val keys: List<String>, val backwards: Boolean)

private inline fun <T> coverWindow(
    visible: List<T>, backwards: Boolean, slot: (T) -> Int, key: (T) -> Any?,
): BrowseWindow? {
    var first = -1
    val keys = ArrayList<String>(visible.size)
    for (item in visible) {
        val id = key(item) as? String ?: continue
        if (first < 0) first = slot(item)
        keys.add(id)
    }
    return if (first < 0) null else BrowseWindow(first, keys, backwards)
}

// Most grids have zero to a handful of leading controls. History can have many
// date headers. Resolve the actual visible keys after settling, without building
// an index of the entire catalogue on every appended page or merged search hit.
private suspend fun BrowseWindow.firstBook(items: List<Manga>, key: (Manga) -> String): Int? {
    val upper = minOf(firstSlot, items.lastIndex)
    val worker = currentCoroutineContext()
    for (index in upper downTo 0) {
        if (index % 128 == 0) worker.ensureActive()
        if (key(items[index]) != keys.first()) continue
        if (index + keys.size > items.size) return null
        for (offset in 1 until keys.size) {
            if (key(items[index + offset]) != keys[offset]) return null
        }
        return index
    }
    return null
}

@Composable
internal fun BrowseCoverWarmup(
    items: List<Manga>, repository: MangaRepository, active: Boolean, grid: LazyGridState, columns: Int,
    itemKey: (Manga) -> String = Manga::id,
) {
    if (!active || items.isEmpty()) return
    BrowseCoverWarmup(items, repository, grid, columns, itemKey, { items }) {
        if (grid.isScrollInProgress) null
        else coverWindow(grid.layoutInfo.visibleItemsInfo, grid.lastScrolledBackward, { it.index }) {
            when (it.contentType) {
                "search-result", "browse-book", "ranking-book", "shelf-book" -> it.key
                else -> null
            }
        }
    }
}

@Composable
internal fun HistoryCoverWarmup(
    groups: Map<*, List<ReadingProgress>>, repository: MangaRepository, active: Boolean,
    list: LazyListState, itemKey: (Manga) -> String,
) {
    if (!active || groups.isEmpty()) return
    BrowseCoverWarmup(groups, repository, list, 2, itemKey, {
        buildList { for (day in groups.values) day.mapTo(this, ReadingProgress::manga) }
    }) {
        if (list.isScrollInProgress) null
        else coverWindow(list.layoutInfo.visibleItemsInfo, list.lastScrolledBackward, { it.index }) {
            when (it.contentType) {
                "book", "history-book", "reading-history" -> it.key
                else -> null
            }
        }
    }
}

/** Warm one viewport in the travel direction. Never request work outside the current list. */
@Composable
private fun BrowseCoverWarmup(
    content: Any, repository: MangaRepository, owner: Any, count: Int,
    itemKey: (Manga) -> String, books: () -> List<Manga>, viewport: () -> BrowseWindow?,
) {
    val context = LocalMangaContext.current
    val policy = remember(context) { ExperiencePolicyStore.get(context) }
    val warmed = remember(context, repository, owner) { linkedSetOf<String>() }
    LaunchedEffect(context, repository, content, owner, count, itemKey) {
        var retained: List<Manga>? = null
        policy.state.map { it.browseWarmup }.distinctUntilChanged().collectLatest { allowed ->
            if (!allowed) return@collectLatest
            var previousFirst: Int? = null
            var wasMoving = false
            snapshotFlow { viewport() }.collectLatest window@{ visible ->
                if (visible == null) {
                    // Cancel pending work on scroll start. Ignore layout publications until it settles.
                    wasMoving = true
                    return@window
                }
                // The viewport already suppresses intermediate scroll positions.
                val items = retained ?: withContext(Dispatchers.Default) { books() }.also { retained = it }
                val first = withContext(Dispatchers.Default) { visible.firstBook(items, itemKey) } ?: return@window
                val old = previousFirst
                val backwards = if (!wasMoving && old != null && first != old) first < old else visible.backwards
                wasMoving = false
                previousFirst = first
                val budget = policy.state.value
                if (!budget.browseWarmup) return@window
                val maximum = minOf(budget.prefetchBytes / 4L, 12L * 1024L * 1024L)
                if (maximum <= 0L) return@window
                val bytes = PrefetchByteBudget(maximum)
                val indexes = if (backwards) (first - 1 downTo 0)
                    else (first + visible.keys.size until items.size)
                val ahead = maxOf(count, visible.keys.size).coerceIn(1, 16)
                val scheduled = mutableSetOf<String>()
                coroutineScope {
                    for (index in indexes.take(ahead)) {
                        if (!policy.state.value.browseWarmup || bytes.remaining <= 0L) break
                        val manga = items[index]
                        if (repository is UnifiedMangaRepository && !repository.canWarm(manga)) continue
                        val url = manga.requestCoverUrl()
                        if (!url.startsWith("https:")) continue
                        launch {
                            try {
                                val headers = repository.imageHeaders(manga.id, "")
                                val page = Page(0, url)
                                val cacheKey = readerPageCacheKey(page, headers, manga.sourceId)
                                if (cacheKey in warmed || !scheduled.add(cacheKey)) return@launch
                                val received = withTimeoutOrNull(5_000L) {
                                    prefetchOriginalPage(context, page, headers, manga.sourceId, bytes)
                                }
                                if (received == true) {
                                    warmed.add(cacheKey)
                                    if (warmed.size > 64) warmed.remove(warmed.first())
                                }
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                // Each visible cell retains its own error and retry state.
                            }
                        }
                    }
                }
            }
        }
    }
}
