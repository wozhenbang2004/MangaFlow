package dev.mangaflow.anime.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.anime.AnimeDiscoveryFormat
import dev.mangaflow.anime.AnimeSourceScore
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.ui.MediaDetailTitle
import dev.mangaflow.ui.MediaCoverLoading
import dev.mangaflow.ui.MediaCoverFallback
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.MediaCoverSection
import dev.mangaflow.ui.mediaCoverUsable
import dev.mangaflow.ui.MediaDetailSynopsis
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.softwareBitmap

/** The transfer follows the actual button as it passes behind the pinned back bar. */
@Stable
internal class AnimeDetailDockTransfer {
    private var pageTop by mutableFloatStateOf(Float.NaN)
    private var homeTop by mutableFloatStateOf(Float.NaN)
    private var homeHeight by mutableIntStateOf(0)

    fun recordPage(coordinates: LayoutCoordinates) {
        pageTop = coordinates.positionInRoot().y
    }

    fun recordHome(coordinates: LayoutCoordinates) {
        homeTop = coordinates.positionInRoot().y
        homeHeight = coordinates.size.height
    }

    fun toolbarFraction(topInset: Int, collapsed: Boolean): Float {
        if (!homeTop.isFinite() || !pageTop.isFinite() || homeHeight <= 0) return if (collapsed) 1f else 0f
        val hidden = (pageTop + topInset - homeTop) / homeHeight.toFloat()
        return MangaMotion.EnterEasing.transform(((hidden - .08f) / .78f).coerceIn(0f, 1f))
    }
}

internal fun Modifier.animeDetailDockPresence(toolbar: Boolean, ownsAction: Boolean, motion: Boolean,
    fraction: () -> Float): Modifier = graphicsLayer {
    val presence = if (!motion) {
        if (ownsAction) 1f else 0f
    } else {
        val position = fraction()
        if (toolbar) position else 1f - position
    }
    alpha = presence
}.then(if (ownsAction) Modifier else Modifier.clearAndSetSemantics {})

internal fun animeDetailFacts(subject: AnimeSubject, metadata: AnimeSubject?): String = listOfNotNull(
    (subject.year ?: metadata?.year)?.toString(),
    when (subject.format ?: metadata?.format) {
        AnimeDiscoveryFormat.SERIES -> "剧集"
        AnimeDiscoveryFormat.MOVIE -> "剧场版"
        AnimeDiscoveryFormat.SPECIAL -> "特别篇"
        AnimeDiscoveryFormat.SHORT -> "短片"
        null -> null
    },
    (subject.episodeCount ?: metadata?.episodeCount)?.takeIf { it > 0 }?.let { "$it 集" },
).joinToString(" · ")

/** Only the paper borrows the poster colour. Keep both the title and the lighter
 * metadata readable, even when a saturated key art arrives after the first frame. */
@Composable
internal fun animeDetailPaper(hue: Color?, strength: Float): Color {
    val colors = MaterialTheme.colorScheme
    val access = LocalGlassAccessibilitySettings.current
    val surface = colors.surface
    val ink = colors.onSurface
    val secondary = colors.onSurfaceVariant
    if (hue == null || access.reduceTransparency || access.increaseContrast) return surface
    return remember(surface, ink, secondary, hue, strength) {
        val title = ink.luminance()
        val facts = secondary.luminance()
        fun contrast(a: Float, b: Float) = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
        var fraction = strength
        while (fraction > .01f) {
            val tint = lerp(surface, hue, fraction)
            val light = tint.luminance()
            if (contrast(title, light) >= 4.5f && contrast(facts, light) >= 4.5f) return@remember tint
            fraction *= .5f
        }
        surface
    }
}

@Composable
internal fun AnimeDetailRatingLinks(subject: AnimeSubject, metadata: AnimeSubject?, scores: List<AnimeSourceScore>,
    active: Boolean, modifier: Modifier = Modifier) {
    val ratings = LocalAnimeRatings.current
    val open = { ratings.open(AnimeRatingRequest(subject.id, subject.title, subject, scores)) }
    if (scores.isNotEmpty()) AnimeRatingBadges(subject.id, scores, modifier,
        onExpand = open.takeIf { active && ratings.active })
    else if (metadata != null || subject.canonicalDoubanId() != null) BoxWithConstraints(modifier) {
        val named = maxWidth >= 24.dp + 56.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        MotionTextButton(onClick = open, enabled = active && ratings.active, contentPadding = PaddingValues(0.dp),
            modifier = Modifier.heightIn(min = 44.dp)) {
            Icon(Icons.Outlined.StarOutline, if (named) null else "各站评分", Modifier.size(16.dp))
            if (named) {
                Spacer(Modifier.width(5.dp))
                Text("各站评分", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

/** Shared across the hero, work profile and episode history. Neither scrolling nor
 * opening a sheet creates another image request or restarts palette extraction. */
internal class AnimeDetailArt(
    val painter: AsyncImagePainter,
    val image: coil3.Image?,
    val visible: Boolean,
    val hue: Color?,
    val retry: (() -> Unit)?,
)

@Composable
internal fun AnimeDetailArt.Placeholder(title: String, active: Boolean, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (retry == null && visible) MediaCoverLoading()
        else {
            MediaCoverFallback(title, MediaCoverSection.ANIME)
            if (retry != null) MediaCoverRetry(Modifier.align(Alignment.BottomEnd), title,
                enabled = active, onRetry = retry)
        }
    }
}

@Composable
internal fun rememberAnimeDetailArt(
    subject: AnimeSubject,
    metadata: AnimeSubject?,
    stage: Boolean,
    compact: Boolean,
    phone: Boolean,
): AnimeDetailArt {
    val choices = remember(subject, metadata) {
        buildList<AnimeCover> {
            addCover(subject)
            addCover(metadata)
        }
    }
    val session = remember(subject.id, choices.firstOrNull()) { AnimeCoverSession() }
    val visible = LocalAnimeWindowStarted.current
    val cover = if (visible) session.current(choices) else null
    val revision = session.revision
    val context = LocalMangaContext.current
    val density = LocalDensity.current
    val posterPixels = with(density) { (if (phone) 140.dp else 192.dp).roundToPx().coerceIn(240, 640) }
    val width = if (!stage) posterPixels else if (compact) 1120 else 1600
    val height = if (!stage) width * 3 / 2 else if (compact) 720 else 1080
    val motion = LocalMotionEnabled.current && !stage
    val request = remember(context, cover, revision, width, height, motion) {
        if (cover == null) null else ImageRequest.Builder(imagePlatformContext(context))
            .animePosterRequest(cover, revision).softwareBitmap().size(width, height)
            .crossfade(if (motion) MangaMotion.Quick else 0).build()
    }
    val painter = key(cover, revision) { rememberAsyncImagePainter(request, contentScale = ContentScale.Fit) }
    val state by painter.state.collectAsState()
    val decoded = (state as? AsyncImagePainter.State.Success)?.result?.image
    val image = decoded?.takeIf { mediaCoverUsable(it.width, it.height) }
    if (cover != null && (state is AsyncImagePainter.State.Error || decoded != null && image == null))
        LaunchedEffect(session, cover, revision) { session.reject(cover, revision) }
    val hue = rememberAnimePosterTint(cover?.url.orEmpty(), cover?.sourceId, image)
    // Keep the same measured slot when a slow request ends in a fallback.
    val failed = visible && choices.isNotEmpty() && cover == null
    return remember(session, painter, image, failed, hue) {
        AnimeDetailArt(painter, image, choices.isNotEmpty(), hue, if (failed) session::retry else null)
    }
}

/** The provider can supply a poster or a landscape image. Keep faces clear of the controls in either case. */
@Composable
internal fun AnimeDetailStage(subject: AnimeSubject, metadata: AnimeSubject?, summary: String, scores: List<AnimeSourceScore>,
    backdrop: HazeState, topInset: Dp, stageHeight: Dp, compact: Boolean, active: Boolean, collapsed: Boolean,
    play: (@Composable (Modifier) -> Unit)?, follow: @Composable () -> Unit, arrival: State<Float>?,
    art: AnimeDetailArt, trail: (@Composable () -> Unit)?, onSummary: () -> Unit) {
    val image = art.image
    val painter = art.painter
    val aspect = image?.takeIf { it.width > 0 && it.height > 0 }?.let { it.width.toFloat() / it.height }
    val landscape = aspect != null && aspect >= 1.18f
    val hue = art.hue
    val accessibility = LocalGlassAccessibilitySettings.current
    val colors = MaterialTheme.colorScheme
    val opaque = accessibility.reduceTransparency || accessibility.increaseContrast
    val target = animeDetailPaper(hue, .14f)
    val paper = key(colors.surface, colors.onSurface) {
        animateColorAsState(target,
            if (opaque || !LocalMotionEnabled.current) snap() else tween(260, easing = MangaMotion.EnterEasing),
            label = "poster-ink")
    }
    val title = subject.title.ifBlank { subject.originalTitle }
    val facts = remember(subject, metadata) { animeDetailFacts(subject, metadata) }
    val alternate = remember(title, subject.originalTitle, metadata?.originalTitle, metadata?.title) {
        listOfNotNull(subject.originalTitle, metadata?.originalTitle, metadata?.title)
            .firstOrNull { it.isNotBlank() && it != title }
    }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    // A missing poster uses the same slot as a delayed or failed image. The play
    // control and the left text edge never depend on the aspect ratio of a response.
    Box(Modifier.fillMaxWidth().heightIn(min = stageHeight).clipToBounds()
        .then(if (collapsed) Modifier.clearAndSetSemantics {} else Modifier)) {
        Box(Modifier.matchParentSize().mangaHazeSource(backdrop).drawWithCache {
            val wash = if (!opaque && hue != null) {
                val rtl = layoutDirection == LayoutDirection.Rtl
                Brush.horizontalGradient(
                    .54f to hue.copy(alpha = 0f), .78f to hue.copy(alpha = .18f), 1f to hue.copy(alpha = .07f),
                    startX = if (rtl) size.width else 0f, endX = if (rtl) 0f else size.width)
            } else null
            onDrawBehind {
                drawRect(paper.value)
                if (wash != null) drawRect(wash)
            }
        }) {
            BoxWithConstraints(Modifier.align(Alignment.CenterEnd)
                .fillMaxWidth(if (landscape && !opaque) .74f else .45f).fillMaxHeight().clipToBounds()) {
                val viewportRatio = maxWidth.value / maxHeight.value.coerceAtLeast(1f)
                val bleed = aspect != null && landscape && !opaque && viewportRatio in (aspect * .76f)..(aspect * 1.32f)
                // A sideways image only bleeds when its original proportions fit the actual art region.
                // Otherwise it stays on its own side of the text, entirely visible.
                val artSlot = if (bleed) Modifier.fillMaxSize() else Modifier.align(Alignment.CenterEnd)
                    .fillMaxWidth(if (landscape && !opaque) .60f else 1f).fillMaxHeight()
                    .padding(top = topInset + 4.dp, end = if (compact) 16.dp else 28.dp, bottom = 14.dp)
                Box(artSlot.detailEntrance(arrival, DetailBeat.Title), contentAlignment = Alignment.Center) {
                    if (bleed) Image(painter, contentDescription = null, modifier = Modifier.fillMaxSize(),
                        alignment = BiasAlignment(0f, -.24f), contentScale = ContentScale.Crop)
                    else {
                        val portrait = Modifier.aspectRatio(aspect ?: (2f / 3f), matchHeightConstraintsFirst = true)
                            .mangaCoverCard(if (compact) 10.dp else 14.dp, shadowRadius = if (opaque) 0.dp else 8.dp)
                        if (image == null) art.Placeholder(title, active && !collapsed, portrait)
                        else Image(painter, contentDescription = null, modifier = portrait, contentScale = ContentScale.Fit)
                    }
                }
                if (bleed) Box(Modifier.matchParentSize().drawWithCache {
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    val protection = Brush.horizontalGradient(
                        0f to paper.value, .38f to paper.value, .52f to paper.value.copy(alpha = .46f),
                        .72f to paper.value.copy(alpha = 0f),
                        startX = if (rtl) size.width else 0f, endX = if (rtl) 0f else size.width)
                    onDrawBehind { drawRect(protection) }
                })
            }
            if (!opaque) Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .height(if (compact) 12.dp else 22.dp).drawWithCache {
                    val edge = Brush.verticalGradient(listOf(colors.surface.copy(alpha = 0f), colors.surface))
                    onDrawBehind { drawRect(edge) }
                })
        }
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth(.54f)
            .padding(start = if (compact) 22.dp else 30.dp, end = 14.dp,
                top = topInset + if (compact) 6.dp else 14.dp, bottom = if (compact) 10.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)) {
            val short = compact || scale > 1.2f
            MediaDetailTitle(title, Modifier.fillMaxWidth().detailEntrance(arrival, DetailBeat.Title),
                style = animeWorkTitleStyle(large = true).copy(fontSize = if (short) 26.sp else 32.sp,
                    lineHeight = if (short) 33.sp else 40.sp),
                enabled = active && !collapsed, maxLines = if (short || trail != null) 2 else 3, onOpen = onSummary)
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).detailEntrance(arrival, DetailBeat.Title),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (facts.isNotEmpty()) Text(facts, Modifier.weight(1f, fill = false),
                    color = if (accessibility.increaseContrast) colors.onSurface else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                AnimeDetailRatingLinks(subject, metadata, scores, active && !collapsed, Modifier.weight(1f, fill = false))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (play != null) Box(Modifier.weight(1f, fill = false).widthIn(max = 278.dp * scale)) {
                    play(Modifier.fillMaxWidth())
                }
                follow()
            }
            if (trail != null) trail()
            else if (!short && summary.isNotBlank()) MediaDetailSynopsis(summary,
                Modifier.detailEntrance(arrival, DetailBeat.Episodes), enabled = active && !collapsed, onOpen = onSummary)
            else if (alternate != null && !compact) Text(alternate, Modifier.detailEntrance(arrival, DetailBeat.Title),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
