package dev.mangaflow.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.motionPress

/** Adjacent text owns the precise position and the accessible value. */
internal fun Modifier.mediaReadingRing(fraction: Float?, ink: Color, contrast: Boolean): Modifier {
    val value = fraction?.takeIf { it.isFinite() && it in 0f..1f } ?: return this
    return drawWithCache {
        val diameter = size.minDimension
        val width = minOf((if (contrast) 3.dp else 2.dp).toPx(), diameter * .15f)
        val stroke = Stroke(width, cap = StrokeCap.Round)
        val origin = Offset(width / 2f, width / 2f)
        val bounds = Size(diameter - width, diameter - width)
        val track = ink.copy(alpha = if (contrast) .3f else .17f)
        onDrawBehind {
            if (diameter > 0f) {
                drawCircle(track, radius = bounds.width / 2f, style = stroke)
                if (value > 0f) drawArc(ink, -90f, 360f * value, false, origin, bounds, style = stroke)
            }
        }
    }
}

/**
 * The secondary location action on a work. Its target is a chapter, episode or edition,
 * never a second launch button. Unknown totals (including play time) have no track.
 */
@Composable
internal fun MediaDetailTrail(
    section: MediaCoverSection, title: String, detail: String, modifier: Modifier = Modifier,
    fraction: Float? = null, ink: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true, actionLabel: String? = null, onClick: (() -> Unit)? = null,
) {
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val contrast = accessibility.increaseContrast
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val icon = when (section) {
        MediaCoverSection.MANGA -> Icons.AutoMirrored.Outlined.MenuBook
        MediaCoverSection.ANIME -> Icons.Outlined.Movie
        MediaCoverSection.NOVEL -> Icons.Outlined.AutoStories
        MediaCoverSection.GALGAME -> Icons.Outlined.SportsEsports
    }
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    val value = fraction?.takeIf { it.isFinite() && it in 0f..1f }
    // Callers key by chapter, episode or edition. Time and counts may tick during a
    // keyboard or pointer press without changing that destination.
    key(section, title, actionLabel, onClick != null) {
        val interaction = remember { MutableInteractionSource() }
        val press = if (onClick == null) Modifier.semantics(mergeDescendants = true) {} else
            Modifier.clickable(interactionSource = interaction, indication = null, enabled = enabled,
                role = Role.Button, onClickLabel = actionLabel ?: title, onClick = onClick)
                .motionPress(interaction, enabled, pressedScale = .985f, feedbackInk = ink)
        val paper = if (onClick == null) Modifier else Modifier.drawWithCache {
            val strong = ink.copy(alpha = if (contrast) .14f else .105f)
            val faint = ink.copy(alpha = if (contrast) .105f else .038f)
            val wash = Brush.horizontalGradient(if (rtl) listOf(faint, strong) else listOf(strong, faint))
            onDrawBehind { drawRect(wash) }
        }
        val progress = if (value == null || '%' in detail) Modifier else Modifier.semantics {
            if (onClick == null) progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
            else stateDescription = "进度 ${(value * 100).toInt()}%"
        }
        BoxWithConstraints(modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(13.dp))
            .then(press).then(progress).then(paper)) {
            val wide = maxWidth >= 210.dp * scale
            val showIcon = maxWidth >= 156.dp * scale
            val showArrow = onClick != null && maxWidth >= 185.dp * scale
            val padding = if (wide) 14.dp else 10.dp
            Row(Modifier.fillMaxWidth().align(Alignment.CenterStart).padding(horizontal = padding, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (wide) 10.dp else 5.dp)) {
                if (showIcon) {
                    // The chapter strip below owns the only horizontal indicator. Keep the media
                    // mark centred even when a provider cannot supply a meaningful denominator.
                    Box(Modifier.size(30.dp).mediaReadingRing(value, ink, contrast),
                        contentAlignment = Alignment.Center) {
                        Icon(icon, null, Modifier.size(if (value == null) 22.dp else 17.dp), tint = ink)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, color = ink, style = if (wide) MaterialTheme.typography.titleSmall
                        else MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (detail.isNotBlank()) Text(detail, color = ink.copy(alpha = if (contrast) 1f else .8f),
                        style = if (wide) MaterialTheme.typography.bodySmall else MaterialTheme.typography.labelSmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (showArrow) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp)
                    .graphicsLayer { scaleX = if (rtl) -1f else 1f }, tint = ink)
            }
        }
    }
}
