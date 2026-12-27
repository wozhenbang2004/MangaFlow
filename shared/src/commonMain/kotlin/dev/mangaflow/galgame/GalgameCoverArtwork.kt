package dev.mangaflow.galgame

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.ui.MediaCoverFallback
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.MediaCoverSection
import dev.mangaflow.ui.MediaJacketScale
import dev.mangaflow.ui.mediaCoverUsable

/** Only the visible card owns its attempt and decoded painter. Never store them in the catalogue. */
internal data class GalCoverImages(
    val cover: String?, val artwork: String?, val otherCover: String? = null, val otherArtwork: String? = null,
) {
    fun isScene(url: String) = url == artwork || url == otherArtwork
}

/** Callers supply the confirmed group only. A user-locked jacket can lead this list
 * for one visible record; titles alone never establish an association. */
internal fun galCoverImages(
    main: GalOnlineGame, origins: List<GalOnlineGame>, record: GalGame?,
): GalCoverImages {
    val visible = record?.takeUnless(GalGame::hidden)
    if (visible == null && origins.size == 1 && main === origins.first()) {
        return GalCoverImages(main.cover?.takeIf(String::isNotBlank), main.artwork?.takeIf(String::isNotBlank))
    }
    fun choices(field: GalMetadataField, local: String?, from: (GalOnlineGame) -> String?) = buildList<String>(2) {
        fun offer(url: String?) { if (!url.isNullOrBlank() && url !in this) add(url) }
        if (visible != null && field in visible.lockedMetadata) offer(local)
        offer(from(main))
        for (other in origins) {
            if (size >= 2) break
            offer(from(other))
        }
    }
    val covers = choices(GalMetadataField.COVER, visible?.cover, GalOnlineGame::cover)
    val scenes = choices(GalMetadataField.ARTWORK, visible?.artwork, GalOnlineGame::artwork)
    return GalCoverImages(covers.firstOrNull(), scenes.firstOrNull(), covers.getOrNull(1), scenes.getOrNull(1))
}

internal data class GalPreviewArt(
    val source: String, val painter: Painter, val width: Int, val height: Int,
    val detailImage: coil3.Image? = null,
) {
    val aspect = if (width > 0 && height > 0) width.toFloat() / height else 1f
    fun fits(w: Int, h: Int) = width > 0 && height > 0 && (width >= w || height >= h)
}

internal class GalCoverState(val images: GalCoverImages, wide: Boolean) {
    // A second real jacket is a better match for a portrait card than a cropped landscape.
    // Cap at two of each kind. Repeated provider URLs are attempted at most once per pass.
    private val options = buildList<String> {
        fun offer(url: String?) { if (!url.isNullOrBlank() && url !in this) add(url) }
        if (wide) {
            offer(images.artwork)
            offer(images.otherArtwork)
        }
        offer(images.cover)
        offer(images.otherCover)
        if (!wide) {
            offer(images.artwork)
            offer(images.otherArtwork)
        }
    }
    private var position by mutableIntStateOf(0)
    var revision by mutableIntStateOf(0)
        private set
    private var failedUrls = emptySet<String>()
    var decoded by mutableStateOf<GalPreviewArt?>(null)
        private set
    val source get() = options.getOrNull(position)
    val canRetry get() = position > 0 && (source == null || decoded != null)
    fun accepts(other: GalPreviewArt) = other.source in options

    fun accept(url: String, attempt: Int, painter: Painter, width: Int, height: Int, detailImage: coil3.Image? = null) {
        if (revision != attempt || source != url) return
        if (!mediaCoverUsable(width, height)) reject(url, attempt)
        else decoded = GalPreviewArt(url, painter, width, height, detailImage)
    }

    fun reject(url: String, attempt: Int) {
        if (revision != attempt || source != url) return
        decoded = null
        position++
    }

    fun retry() {
        if (!canRetry) return
        failedUrls = options.take(position).toSet()
        position = 0
        decoded = null
        revision++
    }

    fun request(builder: ImageRequest.Builder, url: String): ImageRequest {
        // A terminal error can be a cached one-pixel response. Refresh just the rejected URLs.
        if (url in failedUrls) {
            builder.memoryCachePolicy(CachePolicy.WRITE_ONLY)
            builder.diskCachePolicy(CachePolicy.WRITE_ONLY)
        }
        return builder.data(url).crossfade(0).build()
    }
}

/** Sized by the bounded card itself. The larger stage can use the successful result immediately. */
@Composable
internal fun GalCoverPicture(
    state: GalCoverState, title: String, modifier: Modifier = Modifier, credit: String = "",
    miniature: Boolean = false, contentScale: ContentScale = MediaJacketScale, cacheOnly: Boolean = false,
    active: Boolean = true, discoveryPreview: Boolean = false,
) {
    val url = state.source
    if (url == null) {
        MediaCoverFallback(title, MediaCoverSection.GALGAME, modifier, credit = credit, miniature = miniature)
        return
    }
    if (!active) {
        // Keep the last frame behind a dialog. An incomplete fetch or fallback chain
        // has no work to do until the owning surface is active again.
        state.decoded?.let { Image(it.painter, null, modifier.fillMaxSize(), contentScale = contentScale) }
        return
    }
    val context = LocalMangaContext.current
    val revision = state.revision
    key(state, url, revision, cacheOnly) {
        val request = remember(context, url) {
            val builder = ImageRequest.Builder(imagePlatformContext(context))
            if (cacheOnly) builder.networkCachePolicy(CachePolicy.DISABLED)
            state.request(builder, url)
        }
        if (state.decoded == null) MediaCoverLoading(modifier)
        AsyncImage(model = request, contentDescription = null, contentScale = contentScale,
            modifier = modifier.fillMaxSize(),
            onSuccess = { result ->
                val image = result.result.image
                state.accept(url, revision, result.painter, image.width, image.height,
                    detailImage = image.takeIf { discoveryPreview })
            },
            onError = { state.reject(url, revision) })
    }
}

@Composable
internal fun GalOnlineThumb(game: GalOnlineGame, modifier: Modifier) {
    val state = remember(game.stageId, game.cover, game.artwork) {
        GalCoverState(GalCoverImages(game.cover, game.artwork), wide = false)
    }
    Box(modifier) { GalCoverPicture(state, game.title, miniature = true) }
}
