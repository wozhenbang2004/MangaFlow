package dev.mangaflow.anime.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.asPainter
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import dev.mangaflow.anime.AnimeDiscoveryItem
import dev.mangaflow.anime.AnimeDiscoveryProvider
import dev.mangaflow.anime.discoveryProvider
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.PrefetchByteBudget
import dev.mangaflow.experience.PrefetchWork
import dev.mangaflow.experience.prefetchPriority
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.storage.StorageLock
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.mediaCoverUsable
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Retain only exact successful Coil keys. Pixel ownership, expiry and explicit clearing
// stay with the app's existing cache. A title or a reused grid index is never an image key.
private val receiptLock = StorageLock()
private val receipts = linkedMapOf<AnimeCover, MemoryCache.Key>()

internal fun rememberAnimeCoverHit(cover: AnimeCover, key: MemoryCache.Key?) {
    if (key == null) return
    synchronized(receiptLock) {
        receipts.remove(cover)
        receipts[cover] = key
        if (receipts.size > 256) receipts.remove(receipts.keys.first())
    }
}

internal fun animeCoverMemoryKey(cover: AnimeCover): MemoryCache.Key? =
    synchronized(receiptLock) { receipts[cover] }

internal fun rememberedAnimeCover(choices: List<AnimeCover>): AnimeCover? =
    synchronized(receiptLock) { choices.firstOrNull { it in receipts } }

/** On re-entry the first composition can precede LazyGrid's first list of visible keys.
 * Render an exact memory hit immediately, without starting hidden disk or network work. */
@Composable
internal fun CachedAnimeCover(choices: List<AnimeCover>, modifier: Modifier, contentScale: ContentScale) {
    val context = LocalMangaContext.current
    val painter = remember(context, choices) {
        val platform = imagePlatformContext(context)
        choices.firstNotNullOfOrNull { cover ->
            val key = animeCoverMemoryKey(cover) ?: return@firstNotNullOfOrNull null
            SingletonImageLoader.get(platform).memoryCache?.get(key)?.image
                ?.takeIf { mediaCoverUsable(it.width, it.height) }?.asPainter(platform)
        }
    }
    if (painter == null) MediaCoverLoading(modifier)
    else Box(modifier) { Image(painter, null, Modifier.fillMaxSize(), contentScale = contentScale) }
}

internal class AnimePosterWindow {
    class Pending(val work: PrefetchWork, val job: Job)
    val pending = mutableMapOf<AnimeCover, Pending>()
}

internal val LocalAnimePosterWindow = compositionLocalOf<AnimePosterWindow?> { null }

/** Hand off an already running download to the visible card before Coil looks up the result. */
@Composable
internal fun AwaitAnimeCoverWarmup(cover: AnimeCover): Boolean {
    val window = LocalAnimePosterWindow.current ?: return false
    val flight = remember(window, cover) { window.pending[cover] } ?: return false
    var waiting by remember(flight) { mutableStateOf(!flight.job.isCompleted) }
    if (waiting) LaunchedEffect(flight) {
        flight.work.promote()
        flight.job.join()
        waiting = false
    }
    return waiting
}

private class PosterCatalogue(val items: List<AnimeDiscoveryItem>) {
    val index = items.withIndex().associate { it.value.key to it.index }
}

private data class PosterViewport(val catalogue: PosterCatalogue, val keys: List<String>, val backwards: Boolean)

/** Warm the next screen of real grid candidates at display size. The current screen
 * owns its normal requests. Header, carousel and status slots never count as posters. */
@Composable
internal fun rememberAnimePosterWindow(
    active: Boolean, grid: LazyGridState, items: List<AnimeDiscoveryItem>,
    provider: AnimeDiscoveryProvider?, columns: Int, cardWidth: Dp,
): AnimePosterWindow? {
    if (!active || provider == null || items.isEmpty() || !LocalAnimeWindowStarted.current) return null
    val context = LocalMangaContext.current
    val policy = remember(context) { ExperiencePolicyStore.get(context) }
    val width = with(LocalDensity.current) { (if (columns == 1) 58.dp else cardWidth).roundToPx() }
    if (width <= 0) return null
    val height = with(LocalDensity.current) { if (columns == 1) 84.dp.roundToPx() else (width * 3 + 1) / 2 }
    // Appending a page or revalidating metadata must not cancel an unchanged in-flight cover.
    val catalogue by rememberUpdatedState(remember(items) { PosterCatalogue(items) })
    val window = remember(grid, provider, width, height, columns) { AnimePosterWindow() }
    LaunchedEffect(window, policy) {
        val platform = imagePlatformContext(context)
        val loader = SingletonImageLoader.get(platform)
        policy.state.map { it.browseWarmup }.distinctUntilChanged().collectLatest { enabled ->
            if (!enabled) return@collectLatest
            try {
                coroutineScope {
                    snapshotFlow {
                        val layout = grid.layoutInfo
                        val keys = layout.visibleItemsInfo.mapNotNull { cell ->
                            if (cell.contentType == "anime-work" && cell.offset.y < layout.viewportEndOffset &&
                                cell.offset.y + cell.size.height > layout.viewportStartOffset) cell.key as? String else null
                        }
                        PosterViewport(catalogue, keys, grid.lastScrolledBackward)
                    }.collect { viewport ->
                        val current = viewport.catalogue.items
                        val visible = viewport.keys.mapNotNull(viewport.catalogue.index::get)
                        val count = maxOf(columns * 3, visible.size).coerceIn(1, 16)
                        val ahead = when {
                            visible.isEmpty() -> if (grid.firstVisibleItemIndex == 0) current.indices else IntRange.EMPTY
                            viewport.backwards -> visible.first() - 1 downTo 0
                            else -> visible.last() + 1 until current.size
                        }
                        fun candidate(position: Int): AnimeCover? {
                            val item = current[position]
                            val choices = item.posterChoices(item.discoveryProvider ?: provider)
                            return rememberedAnimeCover(choices) ?: choices.firstOrNull()
                        }
                        val next = ahead.take(count).mapNotNullTo(mutableSetOf(), ::candidate)
                        val onscreen = visible.mapNotNullTo(mutableSetOf(), ::candidate)
                        val jobs = window.pending
                        val iterator = jobs.iterator()
                        while (iterator.hasNext()) {
                            val (cover, pending) = iterator.next()
                            if (cover in onscreen || cover in next) continue
                            iterator.remove()
                            pending.job.cancel()
                        }
                        val bytes = PrefetchByteBudget(minOf(policy.state.value.prefetchBytes / 4L, 12L * 1024 * 1024))
                        for (cover in next) {
                            val source = cover.sourceId ?: continue
                            if (cover in jobs || cover in onscreen || !cover.url.startsWith("https:")) continue
                            val cached = animeCoverMemoryKey(cover)
                            if (cached != null && loader.memoryCache?.get(cached) != null) continue
                            val work = PrefetchWork(policy::wakeAdmissions)
                            val job = launch {
                                try {
                                    val request = ImageRequest.Builder(platform).animePosterRequest(cover, 0)
                                        .size(width, height).crossfade(false).prefetchPriority(bytes, source, work).build()
                                    val result = withTimeoutOrNull(8_000L) { loader.execute(request) } as? SuccessResult
                                        ?: return@launch
                                    if (mediaCoverUsable(result.image.width, result.image.height))
                                        rememberAnimeCoverHit(cover, result.memoryCacheKey)
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (_: Exception) {
                                    // A miss here leaves the card's ordinary retry path available.
                                }
                            }
                            jobs[cover] = AnimePosterWindow.Pending(work, job)
                        }
                    }
                }
            } finally {
                window.pending.clear()
            }
        }
    }
    return window
}
