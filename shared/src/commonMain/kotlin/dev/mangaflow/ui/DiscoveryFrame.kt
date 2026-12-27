package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.LayoutDirection
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Dimensions of one recommendation, after the page's content insets and before paging controls. */
internal data class DiscoveryFrame(
    val compact: Boolean,
    val sideIndex: Boolean,
    val height: Dp,
    val jacketHeight: Dp,
    val indexWidth: Dp,
    val gap: Dp,
    val titleSize: TextUnit,
)

internal fun discoveryFrame(contentWidth: Dp, availableHeight: Dp, fontScale: Float): DiscoveryFrame {
    val scale = fontScale.coerceAtLeast(1f)
    val compact = contentWidth < 600.dp * scale
    val short = availableHeight < 415.dp * scale
    val sideIndex = !short && contentWidth >= 944.dp * scale
    val wide = contentWidth >= 1180.dp * scale
    val gap = when {
        contentWidth < 340.dp * scale -> 12.dp
        compact -> 16.dp
        wide -> 32.dp
        else -> 24.dp
    }
    // The next row should start on the first screen. A large font still gets enough room for
    // a two-line title and one complete action. Layout depends on the viewport, never a decoded image.
    val height = when {
        short -> (availableHeight * .53f).coerceIn(156.dp, 218.dp)
        compact -> (availableHeight * .33f).coerceIn(194.dp, 252.dp)
        sideIndex -> (availableHeight * .40f).coerceIn(268.dp, 376.dp)
        else -> (availableHeight * .38f).coerceIn(232.dp, 328.dp)
    } + 80.dp * (scale - 1f).coerceAtMost(1.5f)
    val jacket = minOf(height - if (compact || short) 24.dp else 32.dp,
        contentWidth * if (compact) .53f else .42f).coerceAtLeast(1.dp)
    val index = if (sideIndex) (contentWidth * .245f).coerceIn(224.dp * scale, 308.dp * scale) else 0.dp
    val title = when {
        compact && contentWidth < 336.dp * scale -> 18.sp
        compact || short -> 21.sp
        wide -> 32.sp
        sideIndex -> 28.sp
        else -> 25.sp
    }
    return DiscoveryFrame(compact, sideIndex, height, jacket, index, gap, title)
}

/** The decoded jacket is the only colour input. Tint never participates in text layout. */
@Composable
internal fun Modifier.discoveryPaper(hue: Color?): Modifier {
    val access = LocalGlassAccessibilitySettings.current
    val allowTint = !access.increaseContrast && !access.reduceTransparency
    val surface = MaterialTheme.colorScheme.surfaceContainerLow
    val target = if (allowTint && hue != null) lerp(surface, hue, .14f) else surface
    val paper = animateColorAsState(target,
        if (allowTint && LocalMotionEnabled.current) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing)
        else snap(), label = "discovery-paper")
    return drawWithCache {
        val start = paper.value
        val stops = if (layoutDirection == LayoutDirection.Rtl) listOf(surface, start) else listOf(start, surface)
        val fill = Brush.horizontalGradient(stops)
        onDrawBehind { drawRect(fill) }
    }
}

/** A section starts with its content label. Counts and actions share one baseline region. */
@Composable
internal fun DiscoveryHeading(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().heightIn(min = if (action == null) 38.dp else 48.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, Modifier.semantics { heading() }, color = MaterialTheme.colorScheme.onSurface,
                fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) Text(detail, Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        action?.invoke()
    }
}
