package dev.mangaflow.enhancement

import androidx.compose.animation.core.animateFloatAsState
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
        scale(progress) {
            drawCircle(base, radius = 6f * unit)
            if (signal.showing) {
                scale(unit, unit, pivot = Offset.Zero) {
                    drawPath(star, ink)
                    if (signal.partial) clipRect(right = 6f) { drawPath(star, base, alpha = .72f) }
                }
            } else {
                drawCircle(ink, radius = 4f * unit, style = Stroke(1.8f * unit))
                if (signal == EnhancementSignal.READY) drawCircle(ink, radius = 1.7f * unit)
            }
        }
    }
}
