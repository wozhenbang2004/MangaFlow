package dev.mangaflow.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.glass.GlassFinish
import dev.mangaflow.ui.glass.LocalGlassFinish
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Atlas V54 lens.follow. Only a local reflection travels. No background readback,
 * no change to selection, glyph positions, scroll ownership or accessible bounds. */
@Composable
internal fun Modifier.dockLens(count: Int, ink: Color): Modifier {
    val prefs = LocalPlatformAccessibilityPreferences.current
    if (count < 2 || !LocalMotionEnabled.current || prefs.increaseContrast || prefs.reduceTransparency ||
        prefs.touchExploration || LocalGlassFinish.current == GlassFinish.SOLID) return this
    val hover = remember(count) { mutableIntStateOf(-1) }
    val center = remember(count) { Animatable(0f) }
    val amount = remember(count) { Animatable(0f) }
    LaunchedEffect(count) {
        snapshotFlow { hover.intValue }.collectLatest { slot ->
            if (slot < 0) amount.animateTo(0f, tween(125))
            else coroutineScope {
                if (amount.value < .01f) center.snapTo(slot + .5f)
                launch { amount.animateTo(1f, tween(105)) }
                center.animateTo(slot + .5f, spring(.84f, 610f))
            }
        }
    }
    return pointerInput(count) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val x = event.changes.firstOrNull()?.position?.x ?: continue
                    // Physical coordinates also match the reversed order in RTL.
                    hover.intValue = if (event.type == PointerEventType.Exit || x < 0 || x >= size.width) -1
                        else (x * count / size.width).toInt().coerceIn(0, count - 1)
                }
            }
        } finally { hover.intValue = -1 }
    }.drawWithCache {
        val slot = size.width / count
        val w = (slot - 8.dp.toPx()).coerceAtLeast(1f)
        val h = (size.height - 8.dp.toPx()).coerceAtLeast(1f)
        val corners = CornerRadius(minOf(11.dp.toPx(), h / 2f))
        val brush = Brush.linearGradient(
            0f to ink.copy(alpha = .20f), .32f to ink.copy(alpha = .08f),
            .66f to ink.copy(alpha = .035f), 1f to ink.copy(alpha = .14f),
            start = Offset.Zero, end = Offset(w, h))
        val gleam = Brush.radialGradient(listOf(Color.White.copy(alpha = .16f), Color.Transparent),
            center = Offset(w * .25f, 0f), radius = h * .85f)
        onDrawBehind {
            val alpha = amount.value
            if (alpha > 0f) translate(center.value * slot - w / 2f, (size.height - h) / 2f) {
                drawRoundRect(brush, size = Size(w, h), cornerRadius = corners, alpha = alpha)
                drawRoundRect(gleam, size = Size(w, h), cornerRadius = corners, alpha = alpha)
            }
        }
    }
}
