package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.anime.AnimeDiscoveryItem
import dev.mangaflow.anime.AnimeDiscoveryProvider
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.ui.MediaCoverFallback
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.MediaCoverSection
import dev.mangaflow.ui.MediaJacketScale
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.mediaCoverUsable
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion

internal val LocalAnimeWindowStarted = compositionLocalOf { true }

/** A poster may come from another catalogue. Its network routing belongs to the
 * URL, never to an invented playback binding or a rewritten work identity. */
internal data class AnimeCover(val url: String, val sourceId: String?)

internal fun MutableList<AnimeCover>.addCover(url: String, sourceId: String?) {
    if (url.isNotBlank() && size < 3 && none { it.url == url })
        add(AnimeCover(url, sourceId))
}

internal fun MutableList<AnimeCover>.addCover(subject: AnimeSubject?) {
    if (subject != null && subject.coverUrl.isNotBlank()) addCover(subject.coverUrl, animePosterSourceId(subject))
}

internal fun AnimeDiscoveryItem.posterChoices(provider: AnimeDiscoveryProvider): List<AnimeCover> = buildList {
    addCover(coverUrl, animeDiscoverySourceId(coverProvider ?: provider))
    addCover(subject)
    reference?.let { addCover(it.coverUrl, it.sourceId) }
}

@Composable
internal fun rememberLibraryPosters(entry: AnimeLibraryEntry): List<AnimeCover> {
    val subject = entry.subject
    val detail = entry.catalogDetail?.takeIf { it.subject.id == subject.id }
    return remember(subject, detail?.subject, detail?.metadataSubject, entry.nativeMetadata, entry.metadataAutoMatchDisabled) {
        buildList {
            addCover(subject)
            addCover(detail?.subject)
            if ("native-source" in subject.externalIds || subject.canonicalDoubanId() != null) {
                val linked = entry.nativeMetadata ?: detail?.metadataSubject?.takeUnless { entry.metadataAutoMatchDisabled }
                addCover(linked?.takeIf { it.canonicalBangumiId() != null })
            }
        }
    }
}

/** Late search providers can append a second or third poster. Remember failures
 * by exact address and source so that appending the result never retries a dead
 * primary, and removing a source immediately withdraws its image. */
internal class AnimeCoverSession(private val cached: AnimeCover? = null) {
    private var rejected by mutableStateOf<Set<AnimeCover>>(emptySet())
    var revision by mutableIntStateOf(0)
        private set

    fun current(choices: List<AnimeCover>): AnimeCover? {
        if (revision == 0 && cached != null && cached in choices && cached !in rejected) return cached
        return choices.firstOrNull { it !in rejected }
    }

    fun reject(cover: AnimeCover, requestRevision: Int) {
        if (revision == requestRevision && cover !in rejected) rejected = rejected + cover
    }

    fun retry() {
        if (rejected.isNotEmpty()) {
            rejected = emptySet()
            revision++
        }
    }
}

internal fun ImageRequest.Builder.animePosterRequest(cover: AnimeCover, revision: Int): ImageRequest.Builder {
    // A custom draw scale otherwise decodes as Fill, wasting pixels for a portrait in a wide rail.
    animeArtwork(cover.url, cover.sourceId).scale(Scale.FIT)
    // An explicit retry must also refresh a cached one-pixel response.
    if (revision > 0) {
        memoryCachePolicy(CachePolicy.WRITE_ONLY)
        diskCachePolicy(CachePolicy.WRITE_ONLY)
    }
    return this
}

@Composable
internal fun AnimePoster(subject: AnimeSubject, modifier: Modifier = Modifier, loadArtwork: Boolean = true) {
    val choices = remember(subject.coverUrl, subject.externalIds, subject.id) { buildList<AnimeCover> { addCover(subject) } }
    AnimePoster(choices, subject.title.ifBlank { subject.originalTitle }, modifier, loadArtwork = loadArtwork)
}

@Composable
internal fun AnimePoster(
    url: String, modifier: Modifier = Modifier, sourceId: String? = null,
    fallbackUrl: String? = null, title: String? = null, contentScale: ContentScale = MediaJacketScale,
    loadArtwork: Boolean = true,
) {
    val choices = remember(url, sourceId, fallbackUrl) {
        buildList<AnimeCover> {
            addCover(url, sourceId)
            if (fallbackUrl != null) addCover(fallbackUrl, sourceId)
        }
    }
    AnimePoster(choices, title.orEmpty(), modifier, retry = true, contentScale = contentScale, loadArtwork = loadArtwork)
}

@Composable
internal fun AnimePoster(entry: AnimeLibraryEntry, modifier: Modifier = Modifier, loadArtwork: Boolean = true) {
    AnimePoster(rememberLibraryPosters(entry), entry.subject.title.ifBlank { entry.subject.originalTitle }, modifier,
        loadArtwork = loadArtwork)
}

@Composable
internal fun AnimePoster(
    choices: List<AnimeCover>, title: String, modifier: Modifier = Modifier,
    credit: String = "", retry: Boolean = false, contentScale: ContentScale = MediaJacketScale,
    loadArtwork: Boolean = true,
) {
    AnimeCoverImage(choices, title, modifier.mangaCoverCard(10.dp, shadowRadius = 6.dp),
        credit = credit, retry = retry, contentScale = contentScale, loadArtwork = loadArtwork)
}

@Composable
internal fun AnimeCoverImage(
    choices: List<AnimeCover>, title: String, modifier: Modifier, credit: String = "",
    retry: Boolean = false, fade: Boolean = false, contentScale: ContentScale = MediaJacketScale,
    loadArtwork: Boolean = true,
) {
    val session = remember(choices.firstOrNull()) { AnimeCoverSession() }
    // Keep rejected choices and manual retry state when leaving the viewport, but release
    // the image painter and any in-flight request. Never start a new request while hidden.
    if (!loadArtwork || !LocalAnimeWindowStarted.current) {
        MediaCoverLoading(modifier)
        return
    }
    val cover = session.current(choices)
    val revision = session.revision
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
        if (cover == null) {
            MediaCoverFallback(title, MediaCoverSection.ANIME, credit = credit)
            if (retry && choices.isNotEmpty()) BoxWithConstraints(Modifier.matchParentSize()) {
                // Keep small posters a single, predictable work target.
                if (maxWidth >= 86.dp && maxHeight >= 126.dp)
                    MediaCoverRetry(Modifier.align(Alignment.BottomEnd).padding(3.dp), title, onRetry = session::retry)
            }
        } else key(cover, revision) {
            val context = LocalMangaContext.current
            val crossfade = fade && LocalMotionEnabled.current && !LocalGlassAccessibilitySettings.current.run {
                reduceTransparency || increaseContrast
            }
            val request = remember(context, cover, revision, crossfade) {
                ImageRequest.Builder(imagePlatformContext(context)).animePosterRequest(cover, revision)
                    .crossfade(if (crossfade) MangaMotion.Content else 0).build()
            }
            MediaCoverLoading()
            AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = contentScale,
                onSuccess = {
                    val image = it.result.image
                    if (!mediaCoverUsable(image.width, image.height)) session.reject(cover, revision)
                },
                onError = { session.reject(cover, revision) })
        }
    }
}
