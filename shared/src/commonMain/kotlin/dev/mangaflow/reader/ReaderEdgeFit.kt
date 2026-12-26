package dev.mangaflow.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import coil3.ImageLoader
import dev.mangaflow.data.Page
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A centered, reversible camera fit. Keep the native page, zoom geometry and bookmarks intact. */
private data class ReaderEdgeFit(val original: IntSize, val horizontal: Float, val vertical: Float) {
    fun scale(width: Float, height: Float): Float {
        if (width <= 0f || height <= 0f) return 1f
        val x = width / original.width
        val y = height / original.height
        val fit = minOf(x, y)
        return (minOf(x / (1f - 2f * horizontal), y / (1f - 2f * vertical)) / fit).coerceIn(1f, 1.18f)
    }
}

private const val SampleLimit = 448

private fun sampledMargins(bitmap: ImageBitmap, original: IntSize): ReaderEdgeFit? {
    val w = bitmap.width
    val h = bitmap.height
    if (w !in 96..SampleLimit || h !in 96..SampleLimit) return null
    // Skip decoders that returned a rotated or partial sample. Permit one
    // rounding pixel on each axis of a native subsampled image.
    if (abs(w.toLong() * original.height - h.toLong() * original.width) >
        original.width.toLong() + original.height) return null
    val pixels = IntArray(w * h)
    bitmap.readPixels(pixels)
    val black = (pixels.first() and 255) < 128
    fun border(pixel: Int): Boolean {
        if (pixel ushr 24 != 255) return false
        val red = (pixel ushr 16) and 255
        val green = (pixel ushr 8) and 255
        val blue = pixel and 255
        return if (black) maxOf(red, green, blue) <= 10 else minOf(red, green, blue) >= 245
    }
    fun margin(start: Int, step: Int, across: Int, length: Int, depth: Int): Float {
        val limit = depth / 8
        for (line in 0 until limit) {
            var index = start + line * step
            repeat(length) {
                val pixel = pixels[index]
                if (!border(pixel)) {
                    // Keep two sampled lines inside every detected margin.
                    return (line - 2).coerceAtLeast(0).toFloat() / depth
                }
                index += across
            }
        }
        // Blank sheets and large intentional negative space have no reliable boundary.
        return 0f
    }
    val x = minOf(margin(0, 1, w, h, w), margin(w - 1, -1, w, h, w))
    val y = minOf(margin(0, w, 1, w, h), margin((h - 1) * w, -w, 1, w, h))
    return if (maxOf(x, y) < .012f) null else ReaderEdgeFit(original, x, y)
}

private suspend fun measureEdges(
    page: Page, cacheKey: String, policy: ExperiencePolicyStore, loader: ImageLoader,
): ReaderEdgeFit? = policy.withTileDecodeAdmission {
    withContext(Dispatchers.IO) {
        suspend fun sample(path: String): ReaderEdgeFit? {
            val runtime = policy.state.value.runtime
            val size = readNativeReaderSize(path, runtime) ?: return null
            val edge = maxOf(size.width, size.height)
            if (edge !in 96..262144) return null
            var sample = 1
            while (edge > SampleLimit * sample) sample *= 2
            if (minOf(size.width, size.height) / sample < 96) return null
            currentCoroutineContext().ensureActive()
            val region = decodeNativeReaderRegion(path, IntRect(0, 0, size.width, size.height), sample, runtime)
            currentCoroutineContext().ensureActive()
            return sampledMargins(region.bitmap, size)
        }
        val local = readerFilePath(page.url)
        if (local != null) sample(local)
        else loader.diskCache?.openSnapshot(cacheKey)?.use { snapshot -> sample(snapshot.data.toString()) }
    }
}

@Composable
internal fun rememberReaderEdgeFit(
    enabled: Boolean, visible: Boolean, fitAllowed: Boolean, page: Page?, cacheKey: String?,
    policy: ExperiencePolicyStore, loader: ImageLoader,
): Modifier {
    if (!enabled || page == null || cacheKey == null) return Modifier
    var fit by remember(page, cacheKey) { mutableStateOf<ReaderEdgeFit?>(null) }
    var checked by remember(page, cacheKey) { mutableStateOf(false) }
    LaunchedEffect(page, cacheKey, visible, fitAllowed) {
        if (!visible || !fitAllowed || checked) return@LaunchedEffect
        delay(180L)
        try {
            fit = measureEdges(page, cacheKey, policy, loader)
            checked = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Optional fit must not reject an otherwise readable preview.
            currentCoroutineContext().ensureActive()
        }
    }
    // Manual pan and comparison must be able to reach the original outermost pixels.
    val fraction = animateFloatAsState(if (fit == null || !fitAllowed) 0f else 1f,
        if (LocalMotionEnabled.current) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
        label = "reader-edge-fit")
    val measured = fit ?: return Modifier
    return Modifier.graphicsLayer {
        val factor = 1f + (measured.scale(size.width, size.height) - 1f) * fraction.value
        scaleX = factor
        scaleY = factor
    }
}
