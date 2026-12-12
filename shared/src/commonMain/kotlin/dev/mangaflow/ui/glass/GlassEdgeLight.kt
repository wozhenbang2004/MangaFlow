package dev.mangaflow.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.MangaMotion
import kotlinx.coroutines.flow.collect

private class GlassContact {
    var position by mutableStateOf(Offset.Unspecified)
    var pressed by mutableStateOf(false)
    var hovering by mutableStateOf(false)
    var externalPress by mutableStateOf<PressInteraction.Press?>(null)
    var focus by mutableStateOf<FocusInteraction.Focus?>(null)
}

/**
 * Reflected accent on the clipped shoulders. The Haze node owns the optical edge and deformation.
 * Pointer samples only invalidate this draw pass, never a capture, layout or gesture recogniser.
 */
@Composable
internal fun Modifier.glassEdgeLight(accent: Color, light: Boolean, soft: Boolean,
    interactive: Boolean, source: MutableInteractionSource?, search: Boolean): Modifier {
    val contact = if (interactive) remember(source) { GlassContact() } else null
    if (contact != null && source != null) {
        // A search field or a cover action can be a sibling/ancestor of the material.
        LaunchedEffect(source, contact) {
            source.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> {
                        if (!contact.pressed) contact.position = event.pressPosition
                        contact.externalPress = event
                    }
                    is PressInteraction.Release -> if (contact.externalPress === event.press) contact.externalPress = null
                    is PressInteraction.Cancel -> if (contact.externalPress === event.press) contact.externalPress = null
                    is FocusInteraction.Focus -> contact.focus = event
                    is FocusInteraction.Unfocus -> if (contact.focus === event.focus) contact.focus = null
                    else -> Unit
                }
            }
        }
    }
    val amount = if (contact == null) null else {
        val down = contact.pressed || contact.externalPress != null
        animateFloatAsState(when {
            down -> 1f
            contact.hovering -> .48f
            contact.focus != null -> .30f
            else -> 0f
        }, if (down) spring(1f, MangaMotion.PressAttackStiffness)
            else spring(MangaMotion.SwitchDamping, MangaMotion.SwitchStiffness), label = "glass-reflection")
    }
    val observed = if (contact == null) this else pointerInput(contact) {
        // Read only the position of this member. Group proximity and Haze keep their own inputs.
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val point = event.changes.singleOrNull()
                    if (point == null || event.type == PointerEventType.Exit ||
                        point.position.x !in 0f..size.width.toFloat() || point.position.y !in 0f..size.height.toFloat()) {
                        contact.hovering = false
                        contact.pressed = false
                        continue
                    }
                    val mouse = point.type == PointerType.Mouse
                    contact.hovering = mouse
                    contact.pressed = point.pressed && (!mouse || event.buttons.isPrimaryPressed)
                    if (point.pressed || mouse) contact.position = point.position
                }
            }
        } finally {
            contact.pressed = false
            contact.hovering = false
        }
    }
    return observed.drawWithCache {
        val width = size.width
        val height = size.height
        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind { }
        val reflected = lerp(accent, Color.White, if (light) .40f else .58f)
        val highlight = Brush.radialGradient(
            0f to Color.White.copy(alpha = if (light) .72f else .48f),
            .34f to reflected.copy(alpha = if (light) .32f else .22f),
            1f to reflected.copy(alpha = 0f), center = Offset.Zero, radius = 1f)
        val returnLight = Brush.radialGradient(
            0f to accent.copy(alpha = if (light) .28f else .32f),
            1f to accent.copy(alpha = 0f), center = Offset.Zero, radius = 1f)
        val reach = minOf(width * .45f, 98.dp.toPx())
        val depth = minOf(height * .25f, 12.dp.toPx())
        val weight = if (soft) .54f else 1f
        val start = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) width - reach * .7f else reach * .7f
        onDrawBehind {
            // Narrow, feathered patches die off well before the opposite corner. No stroked outline.
            withTransform({ translate(start, -depth * .12f); scale(reach, depth * .53f, Offset.Zero) }) {
                drawCircle(highlight, 1f, Offset.Zero, alpha = .83f * weight)
            }
            withTransform({ translate(width - start, height); scale(reach, depth * .58f, Offset.Zero) }) {
                drawCircle(returnLight, 1f, Offset.Zero, alpha = .62f * weight)
            }
            val level = amount?.value?.coerceIn(0f, 1f) ?: 0f
            if (level > 0f && contact != null) {
                val point = contact.position
                val x = if (point.isSpecified) point.x.coerceIn(0f, width) else width * .5f
                val y = if (point.isSpecified) point.y.coerceIn(0f, height) else if (search) 0f else height * .5f
                val lower = if (search) 0f else y / height
                val span = minOf(width * .62f, 76.dp.toPx()) * (.68f + .32f * level)
                withTransform({ translate(x, 0f); scale(span, depth, Offset.Zero) }) {
                    drawCircle(highlight, 1f, Offset.Zero, alpha = level * weight * (1f - .63f * lower))
                }
                if (!search || height <= 64.dp.toPx()) {
                    withTransform({ translate(x, height); scale(span * .86f, depth, Offset.Zero) }) {
                        drawCircle(returnLight, 1f, Offset.Zero, alpha = level * weight * (.44f + .56f * lower))
                    }
                }
            }
        }
    }
}
