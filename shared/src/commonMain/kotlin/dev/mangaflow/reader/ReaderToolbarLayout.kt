package dev.mangaflow.reader

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** These slots belong to the window, never to a page, a download or a transient repair. */
internal data class ReaderHeadingLayout(
    val prefetchWidth: Dp,
    val catalog: Boolean,
    val settings: Boolean,
    val quality: Boolean,
    val fullscreen: Boolean,
    val spread: Boolean,
    val labels: Boolean,
)

/** Reserve a legible chapter name first. The top status, when requested, retains its own slot. */
internal fun readerHeadingLayout(
    width: Dp, desktop: Boolean, textScale: Float, topStatus: Boolean, hasFullscreen: Boolean,
): ReaderHeadingLayout {
    val prefetchWidth = (68.dp * textScale).coerceAtMost(100.dp)
    val title = (108.dp * textScale).coerceAtMost(238.dp)
    val trim = if (desktop) 48.dp else 16.dp // capsule insets, desktop gap and title padding
    var available = width - trim - ReaderDockActionSize - title - (if (topStatus) prefetchWidth else 0.dp)
    fun take(space: Dp): Boolean {
        if (available < space) return false
        available -= space
        return true
    }
    val hit = if (desktop) 44.dp else 48.dp
    val catalog = desktop && take(hit)
    val settings = take(hit)
    val quality = take(hit)
    val fullscreen = hasFullscreen && take(hit)
    val spread = !desktop && take(72.dp * textScale)
    val labels = catalog && width >= 720.dp && take(118.dp * textScale)
    return ReaderHeadingLayout(prefetchWidth, catalog, settings, quality, fullscreen, spread, labels)
}

internal data class ReaderDockLayout(
    val chapterPair: Boolean, val catalog: Boolean, val picture: Boolean,
    val comments: Boolean, val download: Boolean, val slots: Int,
)

/** Always keep the same More anchor. On phones the chapter group and collection precede
 * secondary commands. Download stays inline when there is space for its live progress. */
internal fun readerDockLayout(slots: Int, desktop: Boolean, local: Boolean): ReaderDockLayout {
    var left = (slots - 1).coerceAtLeast(0)
    val catalog = !desktop && left > 0
    if (catalog) left--
    val pair = left >= 2
    if (pair) left -= 2
    val download = !local && left >= (if (desktop) 1 else 2)
    if (download) left--
    val picture = left > 0
    if (picture) left--
    val comments = !local && left > 0
    if (comments) left--
    return ReaderDockLayout(pair, catalog, picture, comments, download, slots - left)
}
