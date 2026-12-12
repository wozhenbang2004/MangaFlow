package dev.mangaflow.enhancement.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.enhancement.EnhancementSignal
import dev.mangaflow.enhancement.EnhancementSignalMark
import dev.mangaflow.enhancement.FrameMode
import dev.mangaflow.enhancement.FrameQuality
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion

/** No entrance pulse on opening a menu. Draw scopes read the animation, never the player. */
@Composable
private fun rememberChange(value: Any?, owner: Any? = Unit, animate: Boolean = true): State<Float> {
    val motion = LocalMotionEnabled.current
    val progress = remember(owner) { Animatable(1f) }
    val last = remember(owner) { arrayOf(value) }
    LaunchedEffect(progress, value, motion, animate) {
        val changed = last[0] != value
        last[0] = value
        if (motion && animate && changed) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(MangaMotion.SelectionSettle + MangaMotion.Quick, easing = LinearEasing))
        } else progress.snapTo(1f)
    }
    return progress.asState()
}

private fun Float.crest(): Float = if (this < .35f) this / .35f else (1f - this) / .65f

/** Slashes show the selected processing tier. A separate receipt owns all output claims. */
@Composable
internal fun EnhancementChoiceLabel(value: Any?, title: String, selected: Boolean, color: Color) {
    val step by rememberChange(selected, owner = value, animate = selected)
    val ink = if (selected) MaterialTheme.colorScheme.primary else color.copy(alpha = .62f)
    val level = when (value) {
        QualityTier.ORIGINAL, FrameMode.ORIGINAL -> 0
        QualityTier.AUTO, FrameMode.AUTO -> -1
        FrameMode.CUSTOM -> -2
        QualityTier.LIGHT, FrameQuality.LIGHT, FrameMode.DOUBLE -> 1
        QualityTier.BALANCED, FrameQuality.BALANCED, FrameMode.FPS60 -> 2
        QualityTier.FINE, FrameQuality.FINE, FrameMode.FPS120 -> 3
        else -> 4
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Canvas(Modifier.size(27.dp, 13.dp).clearAndSetSemantics {}) {
            val u = size.height / 13f
            val stroke = if (selected) 2.3f * u else 1.6f * u
            val t = if (selected) step else 1f
            when (level) {
                0 -> drawCircle(ink, 4.3f * u, style = Stroke(stroke))
                -1 -> rotate(-120f * (1f - t) * (1f - t)) {
                    repeat(2) { side ->
                        drawArc(ink, 15f + 180f * side, 140f, false, center - Offset(4.6f, 4.6f) * u,
                            Size(9.2f * u, 9.2f * u), style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    drawCircle(ink, 1.4f * u)
                }
                -2 -> repeat(3) { i ->
                    val x = center.x + (i - 1) * 5.5f * u
                    drawLine(ink, Offset(x, center.y - 4f * u), Offset(x, center.y + 4f * u), u)
                    drawCircle(ink, 1.8f * u, Offset(x, center.y + (if (i == 1) -2f else 2f) * u))
                }
                else -> repeat(level) { i ->
                    val p = ((t - .115f * i) / .65f).coerceIn(0f, 1f)
                    val x = center.x + (i - (level - 1) / 2f) * 5.4f * u - (1f - p) * 4f * u
                    val dy = (3.5f + 1.5f * p.crest()) * u
                    val dx = if (value is FrameMode) 0f else 1.7f * u
                    drawLine(ink, Offset(x - dx, center.y + dy), Offset(x + dx, center.y - dy),
                        stroke, cap = StrokeCap.Round, alpha = .35f + p * .65f)
                }
            }
        }
        Text(title, color = color, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, overflow = TextOverflow.Ellipsis)
    }
}

/** Keep the model change alive while its chooser is replaced by the destination row. */
@Composable
internal fun rememberModelArrival(selection: Any?, owner: Any? = Unit): Modifier {
    val step by rememberChange(selection, owner)
    val ink = MaterialTheme.colorScheme.primary
    return Modifier.drawBehind {
        val t = step
        if (t >= 1f) return@drawBehind
        val length = size.width * .32f
        val head = t * (size.width + length)
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun point(x: Float): Offset = Offset(if (rtl) size.width - x else x, size.height - 2.dp.toPx())
        drawLine(ink, point((head - length).coerceAtLeast(0f)), point(head.coerceAtMost(size.width)),
            2.5.dp.toPx(), cap = StrokeCap.Round, alpha = .85f * t.crest())
        drawCircle(ink, 3.dp.toPx() * t.crest(), point(head.coerceAtMost(size.width)), alpha = t.crest())
    }
}

/** A filled radio is a selection, never a playback acknowledgement. */
@Composable
internal fun ModelSelectionRadio(selected: Boolean) {
    val step by rememberChange(selected, animate = selected)
    val ink = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(19.dp).clearAndSetSemantics {}) {
        val r = size.minDimension * .41f
        val t = if (selected) step else 1f
        drawCircle(ink, r, style = Stroke(1.65.dp.toPx()))
        if (selected) {
            drawCircle(ink, r * (.56f + .25f * t.crest()))
            if (t < 1f) drawCircle(ink, r * (1f + .58f * t), alpha = .6f * (1f - t), style = Stroke(1.dp.toPx()))
        }
    }
}

/**
 * Only the player or reader receipt selects this glyph. A submitted Android image
 * gets an arrow, a displayed image gets a star and interpolated output gets bars.
 * The parent already announces the full status and owns focus and input.
 */
@Composable
internal fun EnhancementReceipt(signal: EnhancementSignal, modifier: Modifier = Modifier, frames: Boolean = false) {
    val step by rememberChange(signal, owner = frames, animate = signal.enabled)
    if (!signal.enabled) {
        Spacer(modifier.size(15.dp))
        return
    }
    val colors = MaterialTheme.colorScheme
    val ink = when (signal) {
        EnhancementSignal.INACTIVE -> colors.error
        EnhancementSignal.PAUSED, EnhancementSignal.ORIGINAL, EnhancementSignal.UNCHANGED -> colors.onSurfaceVariant
        else -> colors.primary
    }
    val star = signal.showing && !frames && signal != EnhancementSignal.SUBMITTED
    Box(modifier.size(15.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val u = size.minDimension / 15f
            val t = step
            val peak = t.crest()
            fun at(x: Float, y: Float) = center + Offset(x * u, y * u)
            fun line(x1: Float, y1: Float, x2: Float, y2: Float, stroke: Float = 1.8f) =
                drawLine(ink, at(x1, y1), at(x2, y2), stroke * u, cap = StrokeCap.Round)
            drawCircle(colors.surface, 7.4f * u)
            when {
                star -> {
                    if (t < 1f) {
                        repeat(4) { i ->
                            rotate(45f + 90f * i + 30f * t) {
                                val x = 6f + t * 4f
                                drawLine(ink, at(x, 0f), at(x + 3f * peak, 0f), 1.4f * u,
                                    cap = StrokeCap.Round, alpha = peak)
                            }
                        }
                    }
                }
                signal == EnhancementSignal.SUBMITTED -> {
                    val x = 3.5f - 3.5f * (1f - t) * (1f - t)
                    line(-4f, 0f, x, 0f)
                    line(x - 3.5f, -3.5f, x, 0f)
                    line(x - 3.5f, 3.5f, x, 0f)
                }
                signal.showing -> repeat(3) { i ->
                    val p = ((t - .15f * i) / .7f).coerceIn(0f, 1f)
                    val height = (if (i == 1) 4.5f else 2.7f) * (.45f + .55f * p) + 1.5f * p.crest()
                    val x = (i - 1) * 3.7f
                    line(x, -height, x, height, 2.2f)
                }
                signal == EnhancementSignal.PAUSED || signal == EnhancementSignal.SUSPENDED -> {
                    val x = 1.8f + (1f - t) * 1.4f
                    line(-x, -2.8f, -x, 2.8f)
                    line(x, -2.8f, x, 2.8f)
                    if (signal == EnhancementSignal.SUSPENDED) drawCircle(ink, 5.6f * u, style = Stroke(u))
                }
                signal == EnhancementSignal.INACTIVE -> {
                    drawCircle(ink, 4.6f * u, style = Stroke(1.5f * u))
                    line(-3.2f, -3.2f, 3.2f * t, 3.2f * t)
                }
                signal == EnhancementSignal.UNCHANGED -> {
                    line(-3.6f, -1.8f, 3.6f, -1.8f)
                    line(-3.6f, 1.8f, 3.6f, 1.8f)
                }
                else -> {
                    val full = signal == EnhancementSignal.READY || signal == EnhancementSignal.ORIGINAL
                    drawArc(ink, -90f, if (full) 360f else 85f + 190f * t, false, at(-4.5f, -4.5f),
                        Size(9f * u, 9f * u), style = Stroke(1.7f * u, cap = StrokeCap.Round))
                    if (signal == EnhancementSignal.READY) drawCircle(ink, (1.8f + peak) * u)
                }
            }
        }
        if (star) EnhancementSignalMark(signal, Modifier.graphicsLayer {
            val t = step
            rotationZ = -35f * (1f - t) * (1f - t)
            scaleX = 1f + .3f * t.crest()
            scaleY = scaleX
        })
    }
}
