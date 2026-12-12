package dev.mangaflow.ui.motion

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.glass.InterfaceTone
import dev.mangaflow.ui.glass.LocalInterfaceGradient
import dev.mangaflow.ui.glass.PersonaLevel

/** A busy state remains visible without scheduling an infinite animation when motion is off. */
@Composable
internal fun MotionBusyIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 4.dp,
) {
    val appearance = LocalInterfaceGradient.current
    val tone = appearance?.tone
    if (LocalMotionEnabled.current && tone?.illustration != null &&
        appearance?.persona?.level != PersonaLevel.CLEAN && !LocalPlatformAccessibilityPreferences.current.increaseContrast) {
        // Only actual indeterminate work owns this clock. Known progress uses its own fraction.
        val night = tone == InterfaceTone.KAYOKO
        val rotation = rememberInfiniteTransition(label = "busy").animateFloat(0f, 360f,
            infiniteRepeatable(tween(if (night) 1200 else 1550, easing = LinearEasing)), label = "busy-angle")
        Canvas(modifier.size(40.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
            val stroke = Stroke(strokeWidth.toPx(), cap = StrokeCap.Round)
            val diameter = (size.minDimension - stroke.width).coerceAtLeast(0f)
            val origin = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
            val area = Size(diameter, diameter)
            if (night) repeat(3) { index ->
                drawArc(color.copy(alpha = color.alpha * (1f - index * .25f)),
                    rotation.value + index * 120f, 82f, false, origin, area, style = stroke)
            } else {
                drawCircle(color.copy(alpha = .14f), diameter / 2, style = stroke)
                drawArc(color, rotation.value, 128f, false, origin, area, style = stroke)
            }
        }
    } else if (LocalMotionEnabled.current) {
        CircularProgressIndicator(modifier = modifier, color = color, strokeWidth = strokeWidth)
    } else {
        Canvas(modifier.size(40.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
            val width = strokeWidth.toPx()
            val diameter = (size.minDimension - width).coerceAtLeast(0f)
            val origin = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            drawArc(color.copy(alpha = .16f), 0f, 360f, false, origin, Size(diameter, diameter),
                style = Stroke(width, cap = StrokeCap.Round))
            drawArc(color, -90f, 240f, false, origin, Size(diameter, diameter),
                style = Stroke(width, cap = StrokeCap.Round))
        }
    }
}

/** Known progress keeps the platform's actual progress and semantics, including its defaults. */
@Composable
internal fun MotionBusyIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 4.dp,
    trackColor: Color = Color.Unspecified,
) {
    if (trackColor == Color.Unspecified) {
        CircularProgressIndicator(progress = progress, modifier = modifier, color = color, strokeWidth = strokeWidth)
    } else {
        CircularProgressIndicator(progress = progress, modifier = modifier, color = color,
            strokeWidth = strokeWidth, trackColor = trackColor)
    }
}
