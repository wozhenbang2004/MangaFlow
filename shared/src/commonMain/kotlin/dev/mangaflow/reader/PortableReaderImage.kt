@file:OptIn(me.saket.telephoto.ExperimentalTelephotoApi::class)

package dev.mangaflow.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntSize
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.disk.DiskCache
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.ZoomableContent
import me.saket.telephoto.zoomable.Viewport
import me.saket.telephoto.zoomable.spatial.CoordinateSpace
import me.saket.telephoto.zoomable.spatial.SpatialOffset
import me.saket.telephoto.zoomable.zoomable
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** One spread camera; each source page retains its own file, cache lease and tile budget. */
internal data class ReaderSpreadViewport(val zoom: ZoomableState, val viewport: IntSize, val slot: IntRect)

internal data class ReaderTile(val source: IntRect, val sample: Int)
private data class DecodedReaderTile(val spec: ReaderTile, val bitmap: ImageBitmap, val notice: String? = null)
private data class VerticalTileWindow(val requested: List<ReaderTile> = emptyList(), val visibleCount: Int = 0)
private data class ReaderOriginalSource(val path: String, val diskCacheKey: String? = null)

// Only relevant native changes restart pending work; already retained tiles keep their owner.
private fun nativeDecodeChanges(policy: ExperiencePolicyStore) = policy.state.map {
    Triple(it.runtime.tileDecodeRequests, it.runtime.maxImageMiB, it.runtime.fallbackDecodeMiPixels)
}.distinctUntilChanged()

internal suspend fun decodeReaderTiles(
    policy: ExperiencePolicyStore, decoder: ReaderRegionDecoder, requested: List<ReaderTile>, retained: MutableMap<ReaderTile, ReaderRegion>,
    onDecoded: (() -> Unit)? = null, onFailure: (Exception) -> Unit,
) = coroutineScope {
    val pending = requested.filterNot { it in retained }
    if (pending.isEmpty()) return@coroutineScope
    val iterator = pending.iterator()
    // Coalesce desktop arrivals into one immutable draw snapshot per requested frame.
    // This clock only batches publications; it neither measures Present nor runs while idle.
    val publications = if (onDecoded != null && platformKind == PlatformKind.DESKTOP) Channel<Unit>(Channel.CONFLATED) else null
    val publisher = publications?.let { signals -> launch {
        for (signal in signals) {
            withFrameNanos { }
            currentCoroutineContext().ensureActive()
            while (signals.tryReceive().isSuccess) { /* The next snapshot includes these arrivals. */ }
            onDecoded?.invoke()
        }
    } }
    // Workers inherit the reader effect's UI context; only native decoding leaves it.
    val workers = List(minOf(policy.tileDecodeParallelism, pending.size)) {
        launch {
            while (iterator.hasNext()) {
                val tile = iterator.next()
                try {
                    val region = policy.withTileDecodeAdmission {
                        withContext(Dispatchers.IO) {
                            decoder.decode(tile.source, tile.sample, policy.state.value.runtime)
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    retained[tile] = region
                    if (publications == null) onDecoded?.invoke() else publications.trySend(Unit)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    currentCoroutineContext().ensureActive()
                    onFailure(failure)
                }
            }
        }
    }
    try {
        workers.joinAll()
        publications?.close()
        publisher?.join()
    } finally {
        publications?.cancel()
        publisher?.cancel()
    }
}

private suspend fun withReaderRegionDecoder(
    source: ReaderOriginalSource, diskCache: DiskCache?, onFailure: (Exception) -> Unit,
    block: suspend (ReaderRegionDecoder) -> Unit,
) {
    try {
        var lease: DiskCache.Snapshot? = null
        var decoder: ReaderRegionDecoder? = null
        try {
            // A sibling preview/dimension effect can release its snapshot before an
            // uninterruptible native decode settles. Desktop's pooled handles therefore
            // own an independent exact-key lease until every child and reader is closed.
            if (platformKind == PlatformKind.DESKTOP && source.diskCacheKey != null) {
                withContext(Dispatchers.IO) {
                    lease = diskCache?.openSnapshot(source.diskCacheKey)
                    check(lease?.data?.toString() == source.path) { "原图缓存已变化，当前显示预览" }
                }
            }
            currentCoroutineContext().ensureActive()
            val ownedDecoder = createReaderRegionDecoder(source.path)
            decoder = ownedDecoder
            block(ownedDecoder)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                try { decoder?.close() } finally { lease?.close() }
            }
        }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (failure: Exception) {
        currentCoroutineContext().ensureActive()
        onFailure(failure)
    }
}

/**
 * The Painter/zoom wiring follows Telephoto 0.16.0 ZoomableImage.kt (Apache-2.0, 2a5e5f5).
 * Changes: retain its common gestures and source-coordinate tile grid on other platforms.
 * Native decoders report additional memory-budget sampling as a visible notice; they never
 * rewrite original bytes. A viewport preview remains underneath at most 32 decoded tiles.
 */
@Composable
internal fun PortableReaderZoomableImage(
    model: Any?, contentDescription: String?, modifier: Modifier, state: ReaderImageState,
    alignment: Alignment, contentScale: ContentScale, gesturesEnabled: Boolean,
    onClick: ((Offset) -> Unit)?,
    spread: ReaderSpreadViewport? = null,
) {
    val context = LocalMangaContext.current
    val policy = remember(context) { ExperiencePolicyStore.get(context) }
    val loader = SingletonImageLoader.get(imagePlatformContext(context))
    val request = model as? ImageRequest
    val desktop = platformKind == PlatformKind.DESKTOP
    // The reader's explicit disk key includes the source, route headers and original page.
    // Request size may change while exactly the same file is still displayed and leased.
    val sourceOwner = if (desktop && request?.diskCacheKey != null) request.diskCacheKey to request.data else model
    val preview = key(sourceOwner) {
        rememberAsyncImagePainter(model, imageLoader = loader, filterQuality = FilterQuality.Medium)
    }
    val result by preview.state.collectAsState()
    val success = result as? AsyncImagePainter.State.Success
    var previous by remember(sourceOwner) { mutableStateOf<AsyncImagePainter.State.Success?>(null) }
    if (desktop && success != null) SideEffect { previous = success }
    val displayed = success ?: previous
    val diskKey = displayed?.result?.diskCacheKey
    var sourceFile by remember(sourceOwner) { mutableStateOf<ReaderOriginalSource?>(null) }
    var original by remember(sourceOwner) { mutableStateOf<IntSize?>(null) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val tileState = remember(sourceOwner) { mutableStateOf<List<DecodedReaderTile>>(emptyList()) }
    val zoom = spread?.zoom ?: state.zoomableState
    val liveSpread by rememberUpdatedState(spread)
    LaunchedEffect(sourceOwner) { state.detailError = null; state.detailNotice = null }
    LaunchedEffect(state, displayed != null) { state.isImageDisplayed = displayed != null }
    LaunchedEffect(sourceOwner, diskKey, policy, loader) {
        var snapshot: DiskCache.Snapshot? = null
        try {
            val data = (model as? ImageRequest)?.data ?: model
            val local = (data as? String)?.let(::readerFilePath)
            val source = local?.let(::ReaderOriginalSource) ?: withContext(Dispatchers.IO) {
                val key = diskKey ?: return@withContext null
                snapshot = loader.diskCache?.openSnapshot(key)
                snapshot?.data?.toString()?.let { ReaderOriginalSource(it, key) }
            }
            sourceFile = source
            if (source != null) policy.state.map { it.runtime.maxImageMiB }.distinctUntilChanged().collectLatest {
                try {
                    val dimensions = withContext(Dispatchers.IO) { readNativeReaderSize(source.path, policy.state.value.runtime) }
                    if (dimensions != original) tileState.value = emptyList()
                    original = dimensions
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    currentCoroutineContext().ensureActive()
                    tileState.value = emptyList()
                    original = null
                    state.detailError = failure.message ?: "原图细节暂时无法读取，当前显示预览"
                }
            }
            awaitCancellation()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            state.detailError = "原图细节暂时无法读取"
        }
        finally { withContext(NonCancellable + Dispatchers.IO) { snapshot?.close() } }
    }
    // Tile arrivals invalidate drawing only; the zoom content keeps one stable painter.
    val basePainter = if (desktop && displayed != null) displayed.painter else preview
    val painter = remember(basePainter, original, tileState) { OriginalTilePainter(basePainter, original, tileState) }
    if (spread == null) {
        zoom.contentScale = contentScale
        zoom.contentAlignment = alignment
        zoom.setContentLocation(ZoomableContentLocation.scaledInsideAndCenterAligned(painter.intrinsicSize))
    }
    LaunchedEffect(sourceFile, original, zoom, policy, alignment, loader) {
        val source = sourceFile ?: return@LaunchedEffect
        val imageSize = original ?: return@LaunchedEffect
        withReaderRegionDecoder(source, loader.diskCache, onFailure = { failure ->
            tileState.value = emptyList()
            state.detailError = failure.message?.takeIf { "当前显示预览" in it }
                ?: "原图细节暂时无法读取，当前显示预览"
        }) { decoder ->
            val retained = mutableMapOf<ReaderTile, ReaderRegion>()
            var fallbackPixels = policy.state.value.runtime.fallbackDecodeMiPixels
            snapshotFlow {
                val spread = liveSpread
                if (viewport.width <= 0 || viewport.height <= 0 || !state.isImageDisplayed) emptyList()
                else runCatching {
                    with(zoom.coordinateSystem) {
                        val bounds = unscaledContentBounds.rectIn(CoordinateSpace.ZoomableContent)
                        if (bounds.width <= 0f || bounds.height <= 0f) emptyList()
                        else {
                            val a = SpatialOffset(Offset.Zero, CoordinateSpace.Viewport).offsetIn(CoordinateSpace.ZoomableContent)
                            val b = SpatialOffset(Offset(viewport.width.toFloat(), viewport.height.toFloat()),
                                CoordinateSpace.Viewport).offsetIn(CoordinateSpace.ZoomableContent)
                            val view = spread?.viewport ?: viewport
                            if (view.width <= 0 || view.height <= 0) return@runCatching emptyList<ReaderTile>()
                            val pageBounds = if (spread == null) bounds else {
                                val slot = spread.slot
                                val fit = minOf(slot.width.toFloat() / imageSize.width, slot.height.toFloat() / imageSize.height)
                                val drawn = IntSize((imageSize.width * fit).roundToInt(), (imageSize.height * fit).roundToInt())
                                val offset = alignment.align(drawn, IntSize(slot.width, slot.height), LayoutDirection.Ltr)
                                Rect(bounds.left + (slot.left + offset.x).toFloat() / view.width * bounds.width,
                                    bounds.top + (slot.top + offset.y).toFloat() / view.height * bounds.height,
                                    bounds.left + (slot.left + offset.x + drawn.width).toFloat() / view.width * bounds.width,
                                    bounds.top + (slot.top + offset.y + drawn.height).toFloat() / view.height * bounds.height)
                            }
                            if (view.width <= 0 || view.height <= 0 || pageBounds.width <= 0f || pageBounds.height <= 0f)
                                return@runCatching emptyList<ReaderTile>()
                            val viewportEnd = if (spread == null) b else SpatialOffset(
                                Offset(view.width.toFloat(), view.height.toFloat()), CoordinateSpace.Viewport)
                                .offsetIn(CoordinateSpace.ZoomableContent)
                            val left = ((a.x - pageBounds.left) / pageBounds.width * imageSize.width).coerceIn(0f, imageSize.width.toFloat())
                            val top = ((a.y - pageBounds.top) / pageBounds.height * imageSize.height).coerceIn(0f, imageSize.height.toFloat())
                            val right = ((viewportEnd.x - pageBounds.left) / pageBounds.width * imageSize.width).coerceIn(left, imageSize.width.toFloat())
                            val bottom = ((viewportEnd.y - pageBounds.top) / pageBounds.height * imageSize.height).coerceIn(top, imageSize.height.toFloat())
                            // Scale comes from the entire viewport transform, not a clipped page region.
                            val ratio = if (spread == null) maxOf((right - left) / viewport.width, (bottom - top) / viewport.height)
                            else maxOf((viewportEnd.x - a.x) / view.width / pageBounds.width * imageSize.width,
                                (viewportEnd.y - a.y) / view.height / pageBounds.height * imageSize.height)
                            var sample = 1
                            while (sample < 128 && sample * 2 <= ratio) sample *= 2
                            originalTiles(imageSize, left, top, right, bottom, sample)
                        }
                    }
                }.getOrDefault(emptyList())
            }.distinctUntilChanged().combine(nativeDecodeChanges(policy)) { requested, configuration -> requested to configuration }
                .collectLatest { (requested, configuration) ->
                    // A changed whole-image budget can change the actual output sample size.
                    if (fallbackPixels != configuration.third) retained.clear()
                    fallbackPixels = configuration.third
                    retained.keys.retainAll(requested.toSet())
                    tileState.value = retained.map { DecodedReaderTile(it.key, it.value.bitmap, it.value.notice) }
                    decodeReaderTiles(policy, decoder, requested, retained, onDecoded = {
                        tileState.value = retained.map { DecodedReaderTile(it.key, it.value.bitmap, it.value.notice) }
                        state.detailNotice = retained.values.firstNotNullOfOrNull { it.notice }
                    }, onFailure = { failure ->
                        if (failure is ReaderDetailUnavailable) {
                            state.detailError = null
                            state.detailNotice = failure.message
                        } else state.detailError = failure.message?.takeIf { "当前显示预览" in it }
                            ?: "原图细节暂时无法读取，当前显示预览"
                    })
                    if (requested.isNotEmpty() && requested.all { it in retained }) {
                        state.detailError = null
                        state.detailNotice = retained.values.firstNotNullOfOrNull { it.notice }
                    }
                }
        }
    }
    Image(painter, contentDescription,
        modifier.onSizeChanged { viewport = it }.then(if (spread == null)
            Modifier.zoomable(zoom, enabled = gesturesEnabled, onClick = onClick) else Modifier),
        alignment = if (spread == null) Alignment.Center else alignment,
        contentScale = if (spread == null) ContentScale.Inside else contentScale)
}

private fun originalTiles(size: IntSize, left: Float, top: Float, right: Float, bottom: Float, sample: Int): List<ReaderTile> {
    if (right <= left || bottom <= top) return emptyList()
    val step = 512 * sample
    val firstX = (floor(left / step).toInt() - 1).coerceAtLeast(0)
    val firstY = (floor(top / step).toInt() - 1).coerceAtLeast(0)
    val lastX = (floor((right - 1).coerceAtLeast(left) / step).toInt() + 1).coerceAtMost((size.width - 1) / step)
    val lastY = (floor((bottom - 1).coerceAtLeast(top) / step).toInt() + 1).coerceAtMost((size.height - 1) / step)
    val visibleFirstX = floor(left / step).toInt().coerceIn(firstX, lastX)
    val visibleFirstY = floor(top / step).toInt().coerceIn(firstY, lastY)
    val visibleLastX = floor((right - 1).coerceAtLeast(left) / step).toInt().coerceIn(visibleFirstX, lastX)
    val visibleLastY = floor((bottom - 1).coerceAtLeast(top) / step).toInt().coerceIn(visibleFirstY, lastY)
    return buildList {
        fun append(x: Int, y: Int) {
            if (this.size < 32) add(ReaderTile(IntRect(x * step, y * step,
                minOf((x + 1) * step, size.width), minOf((y + 1) * step, size.height)), sample))
        }
        // Keep order stable inside each tile window, so subpixel panning does not restart decodes.
        for (y in visibleFirstY..visibleLastY) for (x in visibleFirstX..visibleLastX) {
            if (this.size >= 32) return@buildList
            append(x, y)
        }
        for (y in firstY..lastY) for (x in firstX..lastX) {
            if (this.size >= 32) return@buildList
            if (x !in visibleFirstX..visibleLastX || y !in visibleFirstY..visibleLastY) append(x, y)
        }
    }
}

private class OriginalTilePainter(
    private val preview: Painter, private val original: IntSize?, private val tiles: State<List<DecodedReaderTile>>,
) : Painter() {
    override val intrinsicSize: Size get() = original?.let { Size(it.width.toFloat(), it.height.toFloat()) } ?: preview.intrinsicSize
    override fun DrawScope.onDraw() {
        with(preview) { draw(size = size) }
        val full = original ?: return
        if (full.width <= 0 || full.height <= 0) return
        for (tile in tiles.value) {
            val rect = tile.spec.source
            val left = (rect.left.toFloat() / full.width * size.width).roundToInt()
            val top = (rect.top.toFloat() / full.height * size.height).roundToInt()
            val right = (rect.right.toFloat() / full.width * size.width).roundToInt()
            val bottom = (rect.bottom.toFloat() / full.height * size.height).roundToInt()
            drawImage(tile.bitmap, dstOffset = IntOffset(left, top), dstSize = IntSize((right - left).coerceAtLeast(1),
                (bottom - top).coerceAtLeast(1)), filterQuality = FilterQuality.Medium)
        }
    }
}

/** Same source-page bands as Android; only the native region decoder differs. */
@Composable
internal fun PortableVerticalReaderTiles(
    page: dev.mangaflow.data.Page, diskCacheKey: String?, imageSize: IntSize,
    displayWidth: Int, displayHeight: Int, visibleWindow: () -> VerticalPageWindow?,
    onDetailStatus: (ReaderDetailStatus?) -> Unit,
) {
    val context = LocalMangaContext.current
    val policy = remember(context) { ExperiencePolicyStore.get(context) }
    val loader = SingletonImageLoader.get(imagePlatformContext(context))
    var sourceFile by remember(page.url, diskCacheKey) { mutableStateOf<ReaderOriginalSource?>(null) }
    var decoded by remember(page.url, diskCacheKey) { mutableStateOf<List<DecodedReaderTile>>(emptyList()) }
    val liveWindow by rememberUpdatedState(visibleWindow)
    val liveDisplayWidth by rememberUpdatedState(displayWidth)
    val liveDisplayHeight by rememberUpdatedState(displayHeight)
    val reportStatus by rememberUpdatedState(onDetailStatus)
    LaunchedEffect(page.url, diskCacheKey, loader) {
        var snapshot: DiskCache.Snapshot? = null
        try {
            sourceFile = readerFilePath(page.url)?.let(::ReaderOriginalSource) ?: withContext(Dispatchers.IO) {
                val key = diskCacheKey ?: page.url
                snapshot = loader.diskCache?.openSnapshot(key)
                snapshot?.data?.toString()?.let { ReaderOriginalSource(it, key) }
            }
            if (sourceFile == null) reportStatus(ReaderDetailStatus("原图缓存暂不可用，当前显示预览", true))
            awaitCancellation()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            reportStatus(ReaderDetailStatus(failure.message ?: "原图细节暂时无法读取，当前显示预览", true))
        }
        finally { withContext(NonCancellable + Dispatchers.IO) { snapshot?.close() } }
    }
    LaunchedEffect(sourceFile, imageSize, policy, loader) {
        val source = sourceFile ?: return@LaunchedEffect
        if (imageSize.width <= 0 || imageSize.height <= 0) return@LaunchedEffect
        withReaderRegionDecoder(source, loader.diskCache, onFailure = { failure ->
            decoded = emptyList()
            reportStatus(ReaderDetailStatus(failure.message ?: "原图细节暂时无法读取，当前显示预览", true))
        }) { decoder ->
            val retained = mutableMapOf<ReaderTile, ReaderRegion>()
            var fallbackPixels = policy.state.value.runtime.fallbackDecodeMiPixels
            snapshotFlow {
                val window = liveWindow()
                val width = liveDisplayWidth
                val height = liveDisplayHeight
                if (window == null || window.bottom <= window.top || width <= 0 || height <= 0) VerticalTileWindow()
                else {
                    val scale = imageSize.height.toDouble() / height
                    // libwebp's native crop origin is even-aligned; keep all platform band seams exact.
                    val sourceBand = maxOf(2, (1024 * scale).roundToInt() / 2 * 2)
                    val count = ceil(imageSize.height.toDouble() / sourceBand).toInt()
                    val first = floor(window.top * scale / sourceBand).toInt().coerceIn(0, count - 1)
                    val last = floor((window.bottom - 1) * scale / sourceBand).toInt().coerceIn(first, count - 1)
                    var sample = 1
                    while (sample < 128 && sample * 2 <= imageSize.width.toFloat() / width) sample *= 2
                    // Decode the area being read before warming either neighboring band.
                    val bands = buildList {
                        addAll(first..last)
                        if (last < count - 1) add(last + 1)
                        if (first > 0) add(first - 1)
                    }
                    VerticalTileWindow(bands.map { band -> ReaderTile(IntRect(0, band * sourceBand, imageSize.width,
                        minOf((band + 1) * sourceBand, imageSize.height)), sample) }, last - first + 1)
                }
            }.distinctUntilChanged().combine(nativeDecodeChanges(policy)) { requested, configuration -> requested to configuration }
                .collectLatest { (window, configuration) ->
                    val (requested, visibleCount) = window
                    if (fallbackPixels != configuration.third) retained.clear()
                    fallbackPixels = configuration.third
                    retained.keys.retainAll(requested.toSet())
                    val publishTiles = { decoded = retained.map { DecodedReaderTile(it.key, it.value.bitmap, it.value.notice) } }
                    val reportFailure = { failure: Exception ->
                        reportStatus(ReaderDetailStatus(failure.message ?: "原图细节暂时无法读取，当前显示预览", true))
                    }
                    publishTiles()
                    // Complete the visible batch before spending capacity on neighboring bands.
                    decodeReaderTiles(policy, decoder, requested.take(visibleCount), retained, publishTiles, reportFailure)
                    decodeReaderTiles(policy, decoder, requested.drop(visibleCount), retained, publishTiles, reportFailure)
                    if (requested.isNotEmpty() && requested.all { it in retained }) {
                        reportStatus(retained.values.firstNotNullOfOrNull { it.notice }?.let { ReaderDetailStatus(it, false) })
                    }
                }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val width = minOf(displayWidth.toFloat(), displayHeight.toFloat() * imageSize.width / imageSize.height)
        val left = ((displayWidth - width) / 2).roundToInt()
        for (tile in decoded) {
            val top = (tile.spec.source.top.toDouble() / imageSize.height * displayHeight).roundToInt()
            val bottom = (tile.spec.source.bottom.toDouble() / imageSize.height * displayHeight).roundToInt()
            drawImage(tile.bitmap, dstOffset = IntOffset(left, top), dstSize = IntSize(width.roundToInt().coerceAtLeast(1),
                (bottom - top).coerceAtLeast(1)), filterQuality = FilterQuality.Medium)
        }
    }
}
