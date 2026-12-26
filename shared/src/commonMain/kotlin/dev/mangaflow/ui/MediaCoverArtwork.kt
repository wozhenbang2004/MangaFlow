package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.motion.MotionIconButton

internal enum class MediaCoverSection { MANGA, ANIME, NOVEL, GALGAME }

/** Trim only near-matching artwork. Keep titles intact on letterboxed and landscape covers. */
internal object MediaJacketScale : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        if (srcSize.width <= 0f || srcSize.height <= 0f) return ScaleFactor(1f, 1f)
        val fit = ContentScale.Fit.computeScaleFactor(srcSize, dstSize)
        val crop = ContentScale.Crop.computeScaleFactor(srcSize, dstSize)
        return if (crop.scaleX <= fit.scaleX * 1.09f) crop else fit
    }
}

/** Unknown intrinsic size is valid for some painters. A decoded transparent spacer is not a cover. */
internal fun mediaCoverUsable(width: Int, height: Int) = width !in 0..7 && height !in 0..7

/** No subcomposition, animated shimmer or typography on a grid cell during an ordinary request. */
@Composable
internal fun MediaCoverLoading(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val paper = colors.surfaceContainerLow.copy(alpha = 1f)
    val shade = lerp(paper, colors.onSurface, .05f)
    androidx.compose.foundation.layout.Spacer(modifier.fillMaxSize().drawWithCache {
        val light = Brush.linearGradient(listOf(shade, paper))
        onDrawBehind { drawRect(light) }
    })
}

@Composable
internal fun MediaCoverRetry(
    modifier: Modifier = Modifier, title: String = "", enabled: Boolean = true, onRetry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val label = if (title.isBlank()) "重试封面" else "重试《$title》封面"
    MotionIconButton(onRetry, modifier.size(44.dp), enabled = enabled, tooltip = "重试封面") {
        Box(Modifier.size(28.dp).background(colors.surface.copy(alpha = 1f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Refresh, label, Modifier.size(17.dp), tint = colors.onSurface)
        }
    }
}

/** A locally drawn title page is reserved for missing art or a terminal load error. */
@Composable
internal fun MediaCoverFallback(
    title: String, section: MediaCoverSection, modifier: Modifier = Modifier,
    credit: String = "", miniature: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val seed = remember(title, section) { title.hashCode() xor (section.ordinal shl 4) }
    val ink = when (seed and 3) {
        0 -> colors.primary
        1 -> colors.tertiary
        2 -> colors.secondary
        else -> lerp(colors.primary, colors.tertiary, .5f)
    }
    val paper = colors.surface.copy(alpha = 1f)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val book = section == MediaCoverSection.NOVEL || section == MediaCoverSection.MANGA
    val family = if (book) FontFamily.Serif else FontFamily.SansSerif
    // The interactive parent already announces the unabridged title.
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().clearAndSetSemantics { }.drawWithCache {
        val w = size.width
        val h = size.height
        val edge = minOf(w, h)
        val page = Brush.linearGradient(
            listOf(lerp(paper, ink, .06f), lerp(paper, ink, .12f), lerp(paper, ink, .27f)),
            start = Offset(w.coerceAtLeast(1f), 0f), end = Offset(0f, h.coerceAtLeast(1f)),
        )
        val fold = if (book) Brush.horizontalGradient(
            listOf(ink.copy(alpha = .24f), paper.copy(alpha = .32f), Color.Transparent),
            endX = (w * .08f).coerceAtLeast(1f),
        ) else null
        val rise = ((seed ushr 2) and 7) * .012f
        val sun = Offset(w * (.66f + rise), h * .755f)
        val angular = section == MediaCoverSection.MANGA || section == MediaCoverSection.GALGAME
        val ridge = Path().apply {
            moveTo(0f, h * (.79f - rise))
            if (angular) {
                lineTo(w * .46f, h * .89f)
                lineTo(w, h * (.72f + rise))
            } else cubicTo(w * .28f, h * .69f, w * .69f, h * .98f, w, h * .74f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        val shore = Path().apply {
            moveTo(0f, h * .93f)
            if (angular) {
                lineTo(w * .72f, h * (.76f - rise))
                lineTo(w, h * .88f)
            } else cubicTo(w * .31f, h * .99f, w * .61f, h * .78f, w, h * (.88f - rise))
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        onDrawBehind {
            drawRect(page)
            drawCircle(lerp(paper, ink, .48f), edge * .125f, sun)
            drawPath(ridge, lerp(paper, ink, .35f))
            drawPath(shore, lerp(paper, ink, .72f))
            if (fold != null) drawRect(fold)
            drawRect(ink, Offset(w * .13f, h * .105f), Size(edge * .18f, (h * .009f).coerceAtLeast(1f)))
        }
    }) {
        val label = remember(title) {
            title.take(160).trimEnd { it.isHighSurrogate() }.lineSequence()
                .map(String::trim).filter(String::isNotBlank).joinToString(" ")
        }
        val landscape = maxWidth > maxHeight
        val unit = minOf(maxWidth.value, maxHeight.value / (if (landscape) 1f else 1.42f)) / scale
        if (label.isNotEmpty() && unit >= 24f) {
            if (miniature || unit < 78f) {
                val initial = label.firstOrNull { it.isLetterOrDigit() }
                val points = (unit * .38f).coerceAtMost(28f)
                if (initial != null) Text(initial.uppercaseChar().toString(),
                    modifier = Modifier.align(Alignment.Center).padding(bottom = maxHeight * .17f),
                    color = colors.onSurface, fontFamily = family, fontWeight = FontWeight.Bold,
                    fontSize = points.sp, lineHeight = (points * 1.2f).sp, maxLines = 1)
            } else {
                val points = (unit * .14f).coerceIn(12f, 30f)
                val showCredit = unit >= 108f && credit.isNotBlank()
                Column(Modifier.fillMaxSize().padding(start = maxWidth * .13f, end = maxWidth * .09f,
                    top = maxHeight * .15f, bottom = maxHeight * .34f),
                    verticalArrangement = Arrangement.Center) {
                    Text(label, Modifier.fillMaxWidth(), color = colors.onSurface,
                        fontFamily = family, fontWeight = FontWeight.Bold,
                        fontSize = points.sp, lineHeight = (points * 1.25f).sp,
                        maxLines = when {
                            landscape -> 2
                            unit >= 240f && !showCredit -> 4
                            else -> 3
                        }, overflow = TextOverflow.Ellipsis)
                    if (showCredit) Text(credit.trim(), Modifier.padding(top = 4.dp),
                        color = colors.onSurfaceVariant, fontSize = (unit * .085f).coerceIn(10f, 15f).sp,
                        lineHeight = (unit * .11f).coerceIn(13f, 20f).sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
