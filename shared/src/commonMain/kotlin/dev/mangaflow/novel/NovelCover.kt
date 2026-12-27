package dev.mangaflow.novel

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.mangaflow.experience.sourceNetwork
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.ui.platform.softwareBitmap
import dev.mangaflow.ui.MediaCoverFallback
import dev.mangaflow.ui.FeaturedCoverColors
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.MediaCoverSection
import dev.mangaflow.ui.mediaCoverUsable
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

private enum class CoverStatus { LOADING, READY, FAILED }

internal val LocalNovelCoversAttached = compositionLocalOf { true }

/** Grid precomposition (including keyboard focus search) should measure the
 * actual cell without starting a cover request for every prefetched row.
 * Keep the first frame eager and invalidate cells only at the viewport edges. */
internal class NovelCoverWindow(grid: LazyGridState) {
    private val range by derivedStateOf(structuralEqualityPolicy()) {
        val visible = grid.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) null else visible.first().index..visible.last().index
    }

    @Composable
    fun includes(index: Int): Boolean = remember(this, index) {
        derivedStateOf(structuralEqualityPolicy()) { range?.contains(index) != false }
    }.value
}

private fun AsyncImagePainter.State.coverStatus(): CoverStatus = when (this) {
    is AsyncImagePainter.State.Success -> if (mediaCoverUsable(result.image.width, result.image.height))
        CoverStatus.READY else CoverStatus.FAILED
    is AsyncImagePainter.State.Loading -> if (painter != null) CoverStatus.READY else CoverStatus.LOADING
    is AsyncImagePainter.State.Error -> CoverStatus.FAILED
    else -> CoverStatus.LOADING
}

@Composable
private fun MissingNovelCover(book: NovelBook, miniature: Boolean, retry: (() -> Unit)? = null) {
    MediaCoverFallback(book.title, MediaCoverSection.NOVEL, credit = book.author, miniature = miniature)
    // A book with no artwork URL has nothing to retry. Small list thumbnails
    // also leave the full hit target to their parent row.
    if (retry != null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        MediaCoverRetry(title = book.title, onRetry = retry)
    }
}

@Composable
internal fun NovelCover(
    book: NovelBook,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    miniature: Boolean = false,
    canRetry: Boolean = false,
    load: Boolean = true,
    cacheOnly: Boolean = false,
    onJacket: ((coil3.Image) -> Unit)? = null,
) {
    if (!LocalNovelCoversAttached.current) {
        Box(modifier.background(containerColor.copy(alpha = 1f)))
        return
    }
    var retry by remember(book.key, book.cover) { mutableIntStateOf(0) }
    // Keep a frozen backdrop's settled covers. Leave prefetched cells at
    // their measured size without constructing requests or running spinners.
    var settled by remember(book.key, book.cover, book.url, retry) { mutableStateOf(false) }
    if (!load && !settled && book.cover.isNotBlank()) {
        Box(modifier.background(containerColor.copy(alpha = 1f)))
        return
    }
    val image = rememberNovelCoverRequest(book, refresh = !cacheOnly && retry > 0, sample = onJacket != null,
        cacheOnly = cacheOnly)
    Box(modifier.clipToBounds().background(containerColor.copy(alpha = 1f)), contentAlignment = Alignment.Center) {
        if (image == null) MissingNovelCover(book, miniature)
        else key(book.key, image, retry) {
            var status by remember { mutableStateOf(CoverStatus.LOADING) }
            AsyncImage(model = image, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = contentScale, onState = { state ->
                    status = state.coverStatus()
                    settled = state is AsyncImagePainter.State.Success || state is AsyncImagePainter.State.Error
                    if (status == CoverStatus.READY && state is AsyncImagePainter.State.Success)
                        onJacket?.invoke(state.result.image)
                })
            when (status) {
                CoverStatus.LOADING -> MediaCoverLoading()
                CoverStatus.FAILED -> MissingNovelCover(book, miniature,
                    if (!cacheOnly && canRetry && !miniature) ({ retry++ }) else null)
                CoverStatus.READY -> Unit
            }
        }
    }
}

// One bounded painter survives catalogue scrolling and is shared with
// the overlaid information sheet. Its request never follows window drags.
internal class NovelDetailCover(val pigment: State<Color?>, val draw: @Composable (Modifier) -> Unit)

@Composable
internal fun rememberNovelDetailCover(book: NovelBook, cacheOnly: Boolean = false): NovelDetailCover {
    val pixels = if (LocalDensity.current.density >= 2.25f) 576 else 384
    val attached = LocalNovelCoversAttached.current
    var retry by remember(book.key, book.cover, attached) { mutableIntStateOf(0) }
    val image = rememberNovelCoverRequest(book, detailWidth = pixels, refresh = !cacheOnly && retry > 0,
        sample = true, cacheOnly = cacheOnly)
    val painter = if (image == null || !attached) null else key(book.key, image, retry) {
        rememberAsyncImagePainter(model = image, contentScale = ContentScale.Fit)
    }
    val access = LocalGlassAccessibilitySettings.current
    val sample = !access.increaseContrast && !access.reduceTransparency
    val hue = remember(book.key, painter, sample) { mutableStateOf<Color?>(null) }
    if (painter != null && sample) LaunchedEffect(painter, hue) {
        painter.state.collectLatest { state ->
            val jacket = (state as? AsyncImagePainter.State.Success)?.result?.image
            // Sample the existing bounded image once. In particular, never put a
            // local import's path or its pixels into the shared discovery cache.
            hue.value = if (jacket == null || !mediaCoverUsable(jacket.width, jacket.height)) null
                else withContext(Dispatchers.Default) { FeaturedCoverColors.sample(jacket) }
        }
    }
    return NovelDetailCover(hue) { placement ->
        Box(placement.clipToBounds().background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f)),
            contentAlignment = Alignment.Center) {
            if (painter == null) MissingNovelCover(book, miniature = false)
            else {
                val state by painter.state.collectAsState()
                when (state.coverStatus()) {
                    CoverStatus.READY -> Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    CoverStatus.LOADING -> MediaCoverLoading()
                    CoverStatus.FAILED -> MissingNovelCover(book, miniature = false,
                        retry = if (cacheOnly) null else ({ retry++ }))
                }
            }
        }
    }
}

@Composable
private fun rememberNovelCoverRequest(
    book: NovelBook, animate: Boolean = LocalMotionEnabled.current, detailWidth: Int? = null,
    refresh: Boolean = false, sample: Boolean = false, cacheOnly: Boolean = false,
): ImageRequest? {
    val context = LocalMangaContext.current
    val url = remember(book.sourceId, book.cover) { novelCoverUrl(book) }
    val origin = remember(book.sourceId, book.url, url) {
        if (url?.startsWith("https://") == true) novelCoverOrigin(book) else null
    }
    return remember(context, book.key, origin, url, animate, detailWidth, refresh, sample, cacheOnly) {
        url?.let { address ->
            val cacheKey = "novel-cover:${novelResultKey(book)}:$address"
            ImageRequest.Builder(imagePlatformContext(context)).data(address).sourceNetwork(novelRouteId(book.sourceId))
                .memoryCacheKey(cacheKey)
                .apply {
                    if (cacheOnly) networkCachePolicy(CachePolicy.DISABLED)
                    // Only manual retries bypass a cached spacer. Successful
                    // replacements populate the ordinary edition cache again.
                    if (refresh) {
                        memoryCachePolicy(CachePolicy.WRITE_ONLY)
                        diskCachePolicy(CachePolicy.WRITE_ONLY)
                    } else placeholderMemoryCacheKey(cacheKey)
                    if (sample) softwareBitmap()
                    if (detailWidth != null) size(detailWidth, detailWidth * 3 / 2)
                    if (address.startsWith("https://")) {
                        httpHeaders(NetworkHeaders.Builder().apply {
                            set("Accept", "image/*")
                            if (origin != null) set("Referer", origin)
                        }.build())
                    }
                }
                .crossfade(if (animate) MangaMotion.Quick else 0).build()
        }
    }
}
