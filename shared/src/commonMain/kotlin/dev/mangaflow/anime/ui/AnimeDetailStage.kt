package dev.mangaflow.anime.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Tv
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import dev.mangaflow.ui.glass.mangaHazeSource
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

@Composable
internal fun AnimeDetailRatingLinks(subject: AnimeSubject, metadata: AnimeSubject?, scores: List<AnimeSourceScore>,
    active: Boolean, modifier: Modifier = Modifier) {
    val ratings = LocalAnimeRatings.current
    val open = { ratings.open(AnimeRatingRequest(subject.id, subject.title, subject, scores)) }
    if (scores.isNotEmpty()) AnimeRatingBadges(subject.id, scores, modifier,
        onExpand = open.takeIf { active && ratings.active })
    else if (metadata != null || subject.canonicalDoubanId() != null) MotionTextButton(
        onClick = open, enabled = active && ratings.active, contentPadding = PaddingValues(0.dp),
        modifier = modifier.heightIn(min = 44.dp)) {
        Icon(Icons.Outlined.StarOutline, null, Modifier.size(16.dp))
        Spacer(Modifier.width(5.dp))
        Text("各站评分", style = MaterialTheme.typography.labelMedium)
    }
}

/** The provider can supply a poster or a landscape image. Keep faces clear of the controls in either case. */
@Composable
internal fun AnimeDetailStage(subject: AnimeSubject, metadata: AnimeSubject?, scores: List<AnimeSourceScore>,
    backdrop: HazeState, topInset: Dp, stageHeight: Dp, compact: Boolean, active: Boolean, collapsed: Boolean,
    play: (@Composable (Modifier) -> Unit)?, follow: @Composable () -> Unit, artworkPane: Boolean = false,
    bottomInset: Dp = 0.dp, safeStart: Dp = 0.dp, trailingControls: Dp = 0.dp, expandedInspector: Boolean = false,
    caption: (@Composable () -> Unit)? = null) {
    val artwork = metadata?.takeIf { subject.coverUrl.isBlank() && it.coverUrl.isNotBlank() } ?: subject
    val source = animePosterSourceId(artwork)
    val url = artwork.coverUrl
    val context = LocalMangaContext.current
    // One bounded request per height regime; never decode as the collapsing header animates.
    val request = remember(context, source, url, compact) {
        if (url.isBlank()) null else ImageRequest.Builder(imagePlatformContext(context))
            .animeArtwork(url, source).softwareBitmap().size(if (compact) 1120 else 1600, if (compact) 720 else 1080)
            .crossfade(false).build()
    }
    val painter = key(source, url) { rememberAsyncImagePainter(request, contentScale = ContentScale.Fit) }
    val imageState by painter.state.collectAsState()
    val image = (imageState as? AsyncImagePainter.State.Success)?.result?.image
    val aspect = image?.takeIf { it.width > 0 && it.height > 0 }?.let { it.width.toFloat() / it.height }
    val expectsArtwork = url.isNotBlank() && imageState !is AsyncImagePainter.State.Error
    val hue = rememberAnimePosterTint(url, source, image)
    val accessibility = LocalGlassAccessibilitySettings.current
    val colors = MaterialTheme.colorScheme
    val opaque = accessibility.reduceTransparency || accessibility.increaseContrast
    val paper = if (opaque || hue == null) colors.surface else lerp(colors.surface, hue, if (artworkPane) .28f else .14f)
    val facts = remember(subject, metadata) { animeDetailFacts(subject, metadata) }
    val alternate = listOf(subject.originalTitle, metadata?.originalTitle.orEmpty(), metadata?.title.orEmpty())
        .firstOrNull { it.isNotBlank() && it != subject.title }
    val summary = subject.description.ifBlank { metadata?.description.orEmpty() }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val stageFrame = if (artworkPane) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
        .heightIn(min = if (expectsArtwork && !opaque) stageHeight else 0.dp)
    Box(stageFrame.clipToBounds()
        .then(if (collapsed) Modifier.clearAndSetSemantics {} else Modifier)) {
        Box(Modifier.matchParentSize().mangaHazeSource(backdrop).background(paper)) {
            if (expectsArtwork) {
                BoxWithConstraints(Modifier.matchParentSize()) {
                    val viewportRatio = maxWidth.value / maxHeight.value.coerceAtLeast(1f)
                    val bleed = aspect != null && !opaque && (viewportRatio in (aspect * .77f)..(aspect * 1.30f) ||
                        artworkPane && aspect >= 1.15f && viewportRatio <= aspect * 1.65f)
                    val portraitBleed = artworkPane && !bleed && !opaque && image != null
                    if (!bleed && hue != null && !opaque) Spacer(Modifier.matchParentSize().drawWithCache {
                        val rtl = layoutDirection == LayoutDirection.Rtl
                        val glow = Brush.radialGradient(listOf(lerp(paper, hue, .19f), paper),
                            center = Offset(size.width * if (rtl) .23f else .77f, size.height * .52f),
                            radius = size.width.coerceAtLeast(1f) * .70f)
                        onDrawBehind { drawRect(glow) }
                    })
                    val portraitMargin = if (expandedInspector) trailingControls else trailingControls * .76f
                    val portraitWidth = minOf((maxWidth - portraitMargin).coerceAtLeast(1.dp),
                        maxHeight * ((aspect ?: .7f) * 1.34f))
                    val artSlot = when {
                        bleed -> Modifier.matchParentSize()
                        portraitBleed -> Modifier.align(Alignment.CenterEnd).padding(end = portraitMargin).width(portraitWidth).fillMaxHeight()
                        else -> Modifier.align(Alignment.CenterEnd).fillMaxWidth(if (artworkPane) .80f else .55f)
                            .fillMaxHeight().padding(top = topInset + 6.dp, end = if (compact) 10.dp else 20.dp,
                                bottom = if (artworkPane) bottomInset else 14.dp)
                    }
                    Box(artSlot, contentAlignment = Alignment.Center) {
                        if (image == null) Icon(Icons.Outlined.Tv, null, Modifier.size(28.dp), tint = colors.onSurfaceVariant)
                        Image(painter, contentDescription = null, modifier = Modifier.fillMaxSize(),
                            alignment = if (portraitBleed) BiasAlignment(0f, -.70f) else if (bleed) BiasAlignment(0f, -.24f) else Alignment.Center,
                            contentScale = if (bleed || portraitBleed) ContentScale.Crop else ContentScale.Fit)
                    }
                    if (image != null && !opaque) Box(Modifier.matchParentSize().drawWithCache {
                        val rtl = layoutDirection == LayoutDirection.Rtl
                        val width = size.width.coerceAtLeast(1f)
                        val protection = Brush.horizontalGradient(
                            0f to paper.copy(alpha = if (artworkPane && bleed) .68f else .96f),
                            .23f to paper.copy(alpha = if (portraitBleed) .86f else .52f),
                            .60f to Color.Transparent,
                            startX = if (rtl) width else 0f, endX = if (rtl) 0f else width)
                        val throughHeader = Brush.verticalGradient(
                            listOf(paper.copy(alpha = if (artworkPane) .36f else .61f), Color.Transparent),
                            endY = (topInset + 18.dp).toPx().coerceAtLeast(1f))
                        onDrawBehind {
                            drawRect(throughHeader)
                            drawRect(protection)
                        }
                    })
                }
            }
            if (!opaque) Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .then(if (artworkPane) Modifier.fillMaxHeight(.48f) else Modifier.height(if (compact) 38.dp else 66.dp))
                .drawWithCache {
                    val edge = Brush.verticalGradient(0f to Color.Transparent,
                        .48f to paper.copy(alpha = if (artworkPane) .26f else .42f), 1f to paper.copy(alpha = if (artworkPane) .84f else 1f))
                    onDrawBehind { drawRect(edge) }
                })
        }
        if (artworkPane) {
            val margin = if (compact) 12.dp else 24.dp
            BoxWithConstraints(Modifier.matchParentSize().padding(start = safeStart + margin, end = trailingControls + margin,
                top = topInset + 4.dp, bottom = bottomInset + margin)) {
                val followInCaption = caption == null && maxWidth < 352.dp * scale
                val copyWidth = minOf(maxWidth, 510.dp * scale)
                val titleSize = if (compact) 26.sp else if (maxWidth >= 590.dp) 42.sp else 34.sp
                Column(Modifier.align(Alignment.BottomStart).width(copyWidth)
                    .then(if (opaque) Modifier.background(paper) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 8.dp)) {
                    // Keep the primary action visible. Only the upper caption scrolls with oversized type.
                    val captionScroll = key(subject.id) { rememberScrollState() }
                    Column(Modifier.weight(1f, fill = false).verticalScroll(captionScroll),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 5.dp)) {
                        Text(subject.title, Modifier.semantics { heading() }, color = colors.onSurface,
                            style = animeWorkTitleStyle(large = true).copy(fontSize = titleSize, lineHeight = titleSize * 1.17f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (caption != null) caption() else {
                            if (!compact && alternate != null) Text(alternate, color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (facts.isNotEmpty()) Text(facts, Modifier.weight(1f, fill = false), color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                AnimeDetailRatingLinks(subject, metadata, scores, active, Modifier.weight(1f, fill = false))
                                if (followInCaption) follow()
                            }
                            if (!compact && summary.isNotBlank()) Text(summary, color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (play != null) Box(Modifier.weight(1f, fill = false).widthIn(max = 280.dp * scale)) {
                            play(if (caption == null) Modifier.fillMaxWidth() else Modifier)
                        }
                        if (!followInCaption) follow()
                    }
                }
            }
            return@Box
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(if (expectsArtwork) .54f else .82f)
            .padding(start = if (compact) 22.dp else 30.dp, end = 14.dp,
                top = topInset + if (compact) 8.dp else 22.dp, bottom = if (compact) 13.dp else 23.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 7.dp)) {
            Text(subject.title, Modifier.semantics { heading() }, color = colors.onSurface,
                style = animeWorkTitleStyle(large = true).copy(fontSize = if (compact) 28.sp else 34.sp,
                    lineHeight = if (compact) 34.sp else 41.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!compact && alternate != null) Text(alternate, color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (facts.isNotEmpty()) Text(facts, Modifier.weight(1f, fill = false), color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                AnimeDetailRatingLinks(subject, metadata, scores, active && !collapsed, Modifier.weight(1f, fill = false))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (play != null) Box(Modifier.weight(1f, fill = false).widthIn(max = 278.dp * scale)) {
                    play(Modifier.fillMaxWidth())
                }
                follow()
            }
            if (!compact && summary.isNotBlank()) Text(summary,
                Modifier.padding(vertical = 4.dp),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
