package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.network.HttpException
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
import dev.mangaflow.net.networkFailureKind
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.reader.canRetryReaderImage
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.MediaJacketScale
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.mediaCoverUsable
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import okio.IOException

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

/** Share the reader's cancellation, access, Retry-After, TLS and storage exclusions.
 * An unusable pixel spacer alone never triggers a network retry. */
internal fun canRetryAnimeCover(failure: Throwable): Boolean {
    if (!canRetryReaderImage(failure)) return false
    var io = false
    var cause: Throwable? = failure
    for (depth in 0 until 8) {
        val current = cause ?: break
        if (current is HttpException) return when (current.response.code) {
            408, 500, 502, 503, 504 -> true
            else -> false
        }
        if (current is IOException) io = true
        cause = current.cause
    }
    return io || networkFailureKind(failure) != null
}

/** Give each available backup a chance immediately. Only failed, transient addresses
 * can re-enter the queue, and a late result must still belong to this same source. */
internal class AnimeCoverSession(cached: AnimeCover? = null) {
    private var rejected by mutableStateOf<Set<AnimeCover>>(emptySet())
    private var temporary = emptySet<AnimeCover>()
    private var delivered = cached
    private var attempts = 0
    private var refresh = false
    var revision by mutableIntStateOf(0)
        private set
    val cacheRevision: Int get() = if (refresh) revision else 0

    fun current(choices: List<AnimeCover>): AnimeCover? {
        delivered?.takeIf { it in choices && it !in rejected }?.let { return it }
        return choices.firstOrNull { it !in rejected }
    }

    fun accept(cover: AnimeCover, requestRevision: Int) {
        if (revision != requestRevision || cover in rejected) return
        delivered = cover
        refresh = false
    }

    fun reject(cover: AnimeCover, requestRevision: Int, failure: Throwable? = null) {
        if (revision != requestRevision || cover in rejected) return
        if (attempts < 2 && failure != null &&
            (cover.url.startsWith("https://", true) || cover.url.startsWith("http://", true)) &&
            canRetryAnimeCover(failure)) temporary = temporary + cover
        rejected = rejected + cover
    }

    /** Composed only after all choices failed. Leaving the viewport or receiving
     * a new candidate cancels the wait without consuming another attempt. */
    @Composable
    fun autoRetry(choices: List<AnimeCover>): Boolean {
        val candidate = choices.firstOrNull { it in temporary } ?: return false
        if (attempts >= 2 || current(choices) != null) return false
        val owner = revision
        val context = LocalMangaContext.current
        LaunchedEffect(this, choices, owner, context) {
            delay((if (attempts == 0) 250L else 1_000L) + (candidate.hashCode() and 127))
            // An offline phone should not spend both attempts before it reconnects.
            val usage = ExperiencePolicyStore.get(context).usage
            if (usage.value.resources.networkAvailable == false)
                usage.first { it.resources.networkAvailable == true }
            if (revision != owner || current(choices) != null) return@LaunchedEffect
            attempts++
            refresh = false
            rejected = rejected - temporary
            temporary = emptySet()
            revision++
        }
        return true
    }

    fun retry() {
        if (rejected.isNotEmpty()) {
            attempts = 0
            temporary = emptySet()
            delivered = null
            refresh = true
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
    retry: Boolean = false, contentScale: ContentScale = MediaJacketScale,
    loadArtwork: Boolean = true,
) {
    AnimeCoverImage(choices, title, modifier.mangaCoverCard(10.dp, shadowRadius = 6.dp),
        retry = retry, contentScale = contentScale, loadArtwork = loadArtwork)
}

@Composable
internal fun AnimeCoverImage(
    choices: List<AnimeCover>, title: String, modifier: Modifier,
    retry: Boolean = false, fade: Boolean = false, contentScale: ContentScale = MediaJacketScale,
    loadArtwork: Boolean = true,
) {
    val session = remember(choices.firstOrNull()) { AnimeCoverSession(rememberedAnimeCover(choices)) }
    val active = loadArtwork && LocalAnimeWindowStarted.current
    val cover = session.current(choices)
    val revision = session.revision
    val owner = remember(session, cover, active, revision) { Any() }
    val liveOwner by rememberUpdatedState(owner)
    // Keep rejected choices and manual retry state when leaving the viewport, but release
    // the image painter and any in-flight request. Never start a new request while hidden.
    if (!active) {
        CachedAnimeCover(choices, modifier, contentScale)
        return
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
        MediaCoverLoading()
        if (cover == null) {
            if (!session.autoRetry(choices) && retry && choices.isNotEmpty()) BoxWithConstraints(Modifier.matchParentSize()) {
                // Leave room for a separate open target even in the four-column grid.
                if (maxWidth >= 68.dp && maxHeight >= 100.dp)
                    MediaCoverRetry(Modifier.align(Alignment.BottomEnd).padding(3.dp), title, onRetry = session::retry)
            }
        } else key(cover, revision) {
            if (revision == 0 && AwaitAnimeCoverWarmup(cover)) {
                CachedAnimeCover(choices, Modifier.matchParentSize(), contentScale)
            } else {
                val context = LocalMangaContext.current
                val crossfade = fade && LocalMotionEnabled.current && !LocalGlassAccessibilitySettings.current.run {
                    reduceTransparency || increaseContrast
                }
                val request = remember(context, session, cover, revision, crossfade) {
                    val cached = if (session.cacheRevision == 0) animeCoverMemoryKey(cover) else null
                    ImageRequest.Builder(imagePlatformContext(context)).animePosterRequest(cover, session.cacheRevision)
                        .placeholderMemoryCacheKey(cached)
                        .crossfade(if (crossfade) MangaMotion.Content else 0).build()
                }
                var displayed by remember(session) { mutableStateOf<Painter?>(null) }
                AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = contentScale,
                    transform = { state ->
                        when (state) {
                            is AsyncImagePainter.State.Loading -> displayed?.let { state.copy(painter = it) } ?: state
                            is AsyncImagePainter.State.Error -> displayed?.let { state.copy(painter = it) } ?: state
                            is AsyncImagePainter.State.Success -> {
                                val image = state.result.image
                                val previous = displayed
                                if (previous != null && !mediaCoverUsable(image.width, image.height))
                                    state.copy(painter = previous) else state
                            }
                            else -> state
                        }
                    }, onState = { state ->
                        if (owner === liveOwner && revision == session.revision) when (state) {
                            is AsyncImagePainter.State.Success -> {
                                val image = state.result.image
                                if (mediaCoverUsable(image.width, image.height)) {
                                    displayed = state.painter
                                    session.accept(cover, revision)
                                    rememberAnimeCoverHit(cover, state.result.memoryCacheKey)
                                } else if (displayed == null) session.reject(cover, revision)
                            }
                            is AsyncImagePainter.State.Error -> if (displayed == null)
                                session.reject(cover, revision, state.result.throwable)
                            is AsyncImagePainter.State.Loading -> if (state.painter != null) displayed = state.painter
                            else -> Unit
                        }
                    })
            }
        }
    }
}
