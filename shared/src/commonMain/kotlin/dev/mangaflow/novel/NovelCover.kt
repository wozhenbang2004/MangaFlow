package dev.mangaflow.novel

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.mangaflow.experience.sourceNetwork
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion

@Composable
internal fun NovelCover(
    book: NovelBook,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    miniature: Boolean = false,
) {
    val image = rememberNovelCoverRequest(book)
    Box(modifier.clipToBounds().background(containerColor), contentAlignment = Alignment.Center) {
        key(book.key, image) {
            var jacket by remember { mutableStateOf(true) }
            // Preserve all lettering on tall artwork. Only this edition's cached placeholder
            // can replace the jacket while a request is still loading.
            if (image != null) AsyncImage(
                model = image, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
                onState = { state ->
                    jacket = when (state) {
                        is AsyncImagePainter.State.Success -> {
                            val source = state.result.image
                            // A decoded spacer or tracking pixel can be a successful image request.
                            source.width in 0..7 || source.height in 0..7
                        }
                        is AsyncImagePainter.State.Loading -> state.painter == null
                        else -> true
                    }
                },
            )
            if (jacket) NovelJacket(book, miniature)
        }
    }
}

// One bounded painter survives catalogue scrolling and is shared with
// the overlaid information sheet. Its request never follows window drags.
@Composable
internal fun rememberNovelDetailCover(book: NovelBook): @Composable (Modifier) -> Unit {
    val pixels = if (LocalDensity.current.density >= 2.25f) 576 else 384
    val image = rememberNovelCoverRequest(book, detailWidth = pixels)
    val painter = if (image == null) null else key(book.key, image) {
        rememberAsyncImagePainter(model = image, contentScale = ContentScale.Fit)
    }
    return { placement ->
        Box(placement.clipToBounds().background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            if (painter == null) NovelJacket(book, miniature = false)
            else {
                val state by painter.state.collectAsState()
                val show = when (val held = state) {
                    is AsyncImagePainter.State.Success -> held.result.image.let { it.width !in 0..7 && it.height !in 0..7 }
                    is AsyncImagePainter.State.Loading -> held.painter != null
                    else -> false
                }
                if (show) Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else NovelJacket(book, miniature = false)
            }
        }
    }
}

@Composable
private fun NovelJacket(book: NovelBook, miniature: Boolean) {
    val colors = MaterialTheme.colorScheme
    val seed = remember(book.title, book.author) { book.title.hashCode() xor book.author.hashCode() }
    val ink = when (seed and 3) {
        0 -> colors.primary
        1 -> colors.tertiary
        2 -> colors.secondary
        else -> lerp(colors.primary, colors.tertiary, .5f)
    }
    val paper = colors.surface.copy(alpha = 1f)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    // Parent rows and the cover action already announce the full title. Keep a monogram
    // decorative so that a truncated visual title never replaces the actual book name.
    BoxWithConstraints(Modifier.fillMaxSize().clearAndSetSemantics { }.drawWithCache {
        val w = size.width
        val h = size.height
        val page = Brush.linearGradient(
            listOf(lerp(paper, ink, .06f), lerp(paper, ink, .12f), lerp(paper, ink, .27f)),
            start = Offset(w, 0f), end = Offset(0f, h),
        )
        val fold = Brush.horizontalGradient(
            listOf(ink.copy(alpha = .24f), paper.copy(alpha = .32f), Color.Transparent),
            endX = (w * .08f).coerceAtLeast(1f),
        )
        val rise = ((seed ushr 2) and 7) * .012f
        val sun = Offset(w * (.64f + rise), h * .76f)
        val ridge = Path().apply {
            moveTo(0f, h * (.79f - rise))
            cubicTo(w * .28f, h * .69f, w * .69f, h * .98f, w, h * .74f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        val shore = Path().apply {
            moveTo(0f, h * .93f)
            cubicTo(w * .31f, h * .99f, w * .61f, h * .78f, w, h * (.88f - rise))
            lineTo(w, h); lineTo(0f, h); close()
        }
        onDrawBehind {
            drawRect(page)
            drawCircle(lerp(paper, ink, .48f), w * .125f, sun)
            drawPath(ridge, lerp(paper, ink, .35f))
            drawPath(shore, lerp(paper, ink, .72f))
            drawRect(fold)
            drawRect(ink, Offset(w * .15f, h * .105f), Size(w * .18f, (h * .009f).coerceAtLeast(1f)))
        }
    }) {
        val title = remember(book.title) { book.title.lineSequence().map(String::trim)
            .filter(String::isNotBlank).joinToString(" ") }
        val unit = minOf(maxWidth.value, maxHeight.value / 1.42f) / scale
        if (title.isNotEmpty() && unit >= 24f) {
            if (miniature || unit < 80f) {
                val initial = title.firstOrNull { it.isLetterOrDigit() }
                val points = (unit * .38f).coerceAtMost(28f)
                if (initial != null) Text(initial.uppercaseChar().toString(),
                    modifier = Modifier.align(Alignment.Center).padding(bottom = maxHeight * .17f),
                    color = colors.onSurface, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                    fontSize = points.sp, lineHeight = (points * 1.2f).sp, maxLines = 1)
            } else {
                val points = (unit * .14f).coerceIn(12f, 30f)
                val showAuthor = unit >= 108f && book.author.isNotBlank()
                Column(Modifier.fillMaxSize().padding(start = maxWidth * .15f, end = maxWidth * .09f,
                    top = maxHeight * .15f, bottom = maxHeight * .34f),
                    verticalArrangement = Arrangement.Center) {
                    Text(title, Modifier.fillMaxWidth(), color = colors.onSurface,
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                        fontSize = points.sp, lineHeight = (points * 1.25f).sp,
                        maxLines = if (unit >= 240f && !showAuthor) 4 else 3,
                        overflow = TextOverflow.Ellipsis)
                    if (showAuthor) Text(book.author.trim(), Modifier.padding(top = 4.dp),
                        color = colors.onSurfaceVariant, fontSize = (unit * .085f).coerceIn(10f, 15f).sp,
                        lineHeight = (unit * .11f).coerceIn(13f, 20f).sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun rememberNovelCoverRequest(
    book: NovelBook, animate: Boolean = LocalMotionEnabled.current, detailWidth: Int? = null,
): ImageRequest? {
    val context = LocalMangaContext.current
    val url = remember(book.sourceId, book.cover) { novelCoverUrl(book) }
    val origin = remember(book.sourceId, book.url, url) {
        if (url?.startsWith("https://") == true) novelCoverOrigin(book) else null
    }
    return remember(context, book.key, origin, url, animate, detailWidth) {
        url?.let { address ->
            val cacheKey = "novel-cover:${novelResultKey(book)}:$address"
            ImageRequest.Builder(imagePlatformContext(context)).data(address).sourceNetwork(novelRouteId(book.sourceId))
                .memoryCacheKey(cacheKey).placeholderMemoryCacheKey(cacheKey)
                .apply {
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
