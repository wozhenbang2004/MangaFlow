package dev.mangaflow.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion

private class MenuContact {
    var position by mutableStateOf(Offset.Unspecified)
    var active by mutableStateOf(false)
    var pressed by mutableStateOf(false)
}

/** Frosted menus have no liquid shader. Light only the nearby segment of their actual contour. */
@Composable
internal fun Modifier.menuEdgeLight(shape: Shape, accent: Color, light: Boolean, soft: Boolean): Modifier {
    if (!LocalMotionEnabled.current) return this
    val contact = remember { MenuContact() }
    val amount = animateFloatAsState(
        when {
            contact.pressed -> 1f
            contact.active -> .58f
            else -> 0f
        },
        if (contact.pressed) spring(1f, MangaMotion.PressAttackStiffness)
        else spring(MangaMotion.SwitchDamping, MangaMotion.SwitchStiffness),
        label = "menu-contact-light",
    )
    return pointerInput(contact) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val point = event.changes.singleOrNull()
                    if (point == null || event.type == PointerEventType.Exit ||
                        point.position.x !in 0f..size.width.toFloat() || point.position.y !in 0f..size.height.toFloat()) {
                        contact.active = false
                        contact.pressed = false
                        continue
                    }
                    val mouse = point.type == PointerType.Mouse
                    contact.active = mouse || point.pressed
                    contact.pressed = point.pressed && (!mouse || event.buttons.isPrimaryPressed)
                    if (contact.active) contact.position = point.position
                }
            }
        } finally {
            contact.active = false
            contact.pressed = false
        }
    }.drawWithCache {
        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind { }
        val outline = shape.createOutline(size, layoutDirection, this)
        val stroke = Stroke(2.dp.toPx())
        val reflected = lerp(accent, Color.White, if (light) .38f else .64f)
        val stops = listOf(reflected.copy(alpha = if (soft) .28f else .42f), reflected.copy(alpha = 0f))
        val radius = minOf(size.maxDimension * .60f, 96.dp.toPx())
        var previous = Offset.Unspecified
        var brush: Brush? = null
        onDrawBehind {
            val level = amount.value.coerceIn(0f, 1f)
            if (level <= 0f) return@onDrawBehind
            val point = contact.position
            if (!point.isSpecified) return@onDrawBehind
            if (point != previous) {
                brush = Brush.radialGradient(stops, center = point, radius = radius)
                previous = point
            }
            brush?.let { drawOutline(outline, it, alpha = level, style = stroke) }
        }
    }
}
