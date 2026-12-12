package dev.mangaflow.enhancement

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion

internal enum class EnhancementSignal(
    val label: String,
    val enabled: Boolean = true,
    val showing: Boolean = false,
    val partial: Boolean = false,
) {
    OFF("增强已关闭", enabled = false),
    ENABLED("增强已开启，等待增强图"),
    READY("增强图已就绪，等待显示"),
    UNCHANGED("与原图像素一致"),
    ORIGINAL("对比中，仅显示原图"),
    COMPARISON("原图与增强图对比中", showing = true, partial = true),
    SOME_PAGES("部分可见页已显示增强图", showing = true, partial = true),
    SHOWN("正在显示增强图", showing = true),
    WAITING("已开启，等待输出"),
    SUSPENDED("已开启，暂缓处理"),
    INACTIVE("已开启，当前未生效"),
    PAUSED("已开启，暂停测量"),
    SUBMITTED("已开启，已提交增强帧", showing = true),
    OUTPUT("已开启，已检测到输出", showing = true),
    SOME_OUTPUT("已开启，部分效果有输出", showing = true, partial = true),
}

/** The owning control announces signal.label. This overlay adds no hit target or focus stop. */
@Composable
internal fun EnhancementSignalMark(signal: EnhancementSignal, modifier: Modifier = Modifier) {
    val motion = LocalMotionEnabled.current
    val target = when {
        !signal.enabled -> 0f
        signal.partial -> .91f
        signal.showing -> 1f
        signal == EnhancementSignal.READY -> .82f
        else -> .68f
    }
    val amount = animateFloatAsState(
        targetValue = target,
        animationSpec = if (motion) spring(MangaMotion.SwitchDamping, MangaMotion.SwitchStiffness) else snap(),
        label = "enhancement-signal",
    )
    // Only the published state can light a star. Neither a menu opening nor a new frame
    // with the same output status should repeatedly call attention to the badge.
    val arrival = remember { Animatable(1f) }
    val previous = remember { arrayOf(signal) }
    LaunchedEffect(signal, motion) {
        val from = previous[0]
        previous[0] = signal
        val enabledNow = !from.enabled && signal.enabled
        val appliedNow = signal.showing && (!from.showing || from.partial && !signal.partial) &&
            from != EnhancementSignal.ORIGINAL
        if (motion && (enabledNow || appliedNow)) {
            arrival.snapTo(0f)
            arrival.animateTo(1f, tween(if (appliedNow) 520 else 380, easing = LinearEasing))
        } else arrival.snapTo(1f)
    }
    val ink = MaterialTheme.colorScheme.primary
    val base = MaterialTheme.colorScheme.surface
    val star = remember {
        Path().apply {
            moveTo(6f, 1f)
            quadraticTo(6.9f, 5.1f, 11f, 6f)
            quadraticTo(6.9f, 6.9f, 6f, 11f)
            quadraticTo(5.1f, 6.9f, 1f, 6f)
            quadraticTo(5.1f, 5.1f, 6f, 1f)
            close()
        }
    }
    Canvas(modifier.size(12.dp).clearAndSetSemantics { }) {
        if (!signal.enabled) return@Canvas
        val progress = if (motion) amount.value else target
        if (progress <= 0f) return@Canvas
        val unit = size.minDimension / 12f
        val t = if (motion) arrival.value else 1f
        val lift = if (t < .35f) t / .35f else (1f - t) / .65f
        if (t < 1f && signal.showing) {
            repeat(4) { side ->
                rotate(45f + side * 90f + t * 32f) {
                    drawLine(ink, center + Offset(unit * (6f + 4f * t), 0f),
                        center + Offset(unit * (6f + 4f * t + 3f * lift), 0f),
                        strokeWidth = 1.3f * unit, alpha = lift, cap = StrokeCap.Round)
                }
            }
        }
        scale(progress * (1f + .24f * lift)) {
            drawCircle(base, radius = 6f * unit)
            if (signal.showing) {
                rotate(-55f * (1f - t) * (1f - t)) {
                    scale(unit, unit, pivot = Offset.Zero) {
                        drawPath(star, ink)
                        if (signal.partial) clipRect(right = 6f) { drawPath(star, base, alpha = .72f) }
                    }
                }
            } else {
                drawArc(ink, startAngle = -90f, sweepAngle = 100f + 260f * t, useCenter = false,
                    topLeft = center - Offset(4f * unit, 4f * unit), size = Size(8f * unit, 8f * unit),
                    style = Stroke(1.8f * unit, cap = StrokeCap.Round))
                if (signal == EnhancementSignal.READY) drawCircle(ink, radius = 1.7f * unit)
            }
        }
    }
}
