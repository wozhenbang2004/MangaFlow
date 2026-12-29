package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.unit.dp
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

/**
 * One static, unlettered frame for pending, unavailable and failed artwork.
 * The card owns the title, and a retry target belongs only to a failed request.
 */
@Composable
internal fun MediaCoverLoading(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val paper = colors.surfaceContainerLow.copy(alpha = 1f)
    val shade = lerp(paper, colors.onSurface, .05f)
    Spacer(modifier.fillMaxSize().drawWithCache {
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
