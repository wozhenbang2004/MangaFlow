package dev.mangaflow.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.motionPress

/** Each host resolves the same local illustrations without a network request. */
val LocalSkinPainter = staticCompositionLocalOf<(@Composable (String) -> Painter)?> { null }

@Composable
internal fun PersonaBackdrop(destination: Any) {
    val painter = LocalSkinPainter.current ?: return
    val preference = LocalInterfaceGradient.current ?: return
    val tone = preference.tone
    val art = tone.illustration ?: return
    if (LocalGlassFinish.current == GlassFinish.SOLID) return
    val options = preference.persona
    val clean = options.level == PersonaLevel.CLEAN
    val immersive = options.level == PersonaLevel.IMMERSIVE
    val night = tone == InterfaceTone.KAYOKO
    val base = tone.ground
    val opacity = if (night) {
        if (immersive) .79f else .52f
    } else if (immersive) .35f else .20f
    Box(Modifier.fillMaxSize().background(base)) {
        if (options.artwork && !clean) {
            Image(painter(art), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop,
                alignment = BiasAlignment(.5f, -.28f), alpha = opacity)
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to base.copy(alpha = .64f), .32f to base.copy(alpha = .22f),
            .62f to base.copy(alpha = .55f), 1f to base.copy(alpha = .95f))).interfaceWash())
        if (options.ambient && !clean && LocalMotionEnabled.current) {
            // A bounded glint in the margin. It owns no clock while the page is at rest.
            val phase = remember { Animatable(0f) }
            LaunchedEffect(destination, tone, options.level) {
                phase.snapTo(0f)
                phase.animateTo(1f, tween(if (immersive) 1080 else 720))
            }
            Box(Modifier.matchParentSize().drawWithCache {
                val radius = size.minDimension * .42f
                val glow = Brush.radialGradient(listOf(tone.start, Color.Transparent),
                    center = Offset.Zero, radius = radius.coerceAtLeast(1f))
                onDrawBehind {
                    val t = phase.value
                    if (t in 0f..1f && t != 1f) {
                        val alpha = 4f * t * (1f - t) * if (immersive) .20f else .10f
                        val x = size.width * if (night) .04f + .22f * t else .80f
                        val y = size.height * if (night) .25f else .78f - .32f * t
                        withTransform({ translate(x, y) }) {
                            drawCircle(glow, radius, Offset.Zero, alpha = alpha)
                        }
                    }
                }
            })
        }
    }
}

@Composable
internal fun PersonaChoices(preference: InterfaceGradient) {
    val painter = LocalSkinPainter.current ?: return
    val motion = LocalMotionEnabled.current
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (tone in InterfaceTone.entries) {
            val art = tone.illustration ?: continue
            val selected = preference.tone == tone
            val source = remember(tone) { MutableInteractionSource() }
            val hovered = source.collectIsHoveredAsState()
            val light = animateFloatAsState(if (selected) .30f else if (hovered.value) .19f else 0f,
                if (motion) tween(MangaMotion.Content) else snap(), label = "skin-choice")
            Box(Modifier.weight(1f).heightIn(min = 96.dp, max = 156.dp).aspectRatio(2.2f).clip(RoundedCornerShape(14.dp))
                .selectable(selected, interactionSource = source, indication = null, role = Role.RadioButton,
                    onClick = { preference.select(tone) }).motionPress(source, pressedScale = 1f)) {
                Image(painter(art), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop,
                    alignment = BiasAlignment(.50f, -.36f))
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                    listOf(Color(0xD0080C14), Color.Transparent))).drawBehind {
                    drawRect(tone.start.copy(alpha = light.value))
                })
                Row(Modifier.align(Alignment.BottomStart).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column {
                        Text(tone.skinTitle, color = Color.White, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text(tone.label, color = Color(0xFFE6EAF1), style = MaterialTheme.typography.labelMedium)
                    }
                    MotionSwap(selected) { checked ->
                        if (checked) Icon(Icons.Outlined.Check, null, Modifier.size(17.dp), tint = tone.darkInk)
                    }
                }
            }
        }
    }
}

/** The open gesture drives two distinct emblems. No background animation runs at rest. */
@Composable
internal fun DesktopSkinOrb(tone: InterfaceTone, reveal: State<Float>) {
    Canvas(Modifier.size(32.dp)) {
        val t = reveal.value.coerceIn(0f, 1f)
        val radius = size.minDimension / 2f
        if (tone == InterfaceTone.KAYOKO) {
            drawCircle(Brush.radialGradient(listOf(Color(0xFF493644), Color(0xFF131217))))
            rotate(-32f + 82f * t) {
                val rim = Stroke(1.65.dp.toPx(), cap = StrokeCap.Round)
                drawArc(tone.start, 12f, 202f, false, style = rim)
                drawArc(tone.darkInk, 234f, 80f, false, style = rim)
                drawCircle(Color(0xFFE8E5EC), radius * .15f, center + Offset(radius * .78f, -radius * .36f))
            }
            val silver = Color(0xFFE8E5EC)
            drawCircle(silver, radius * .36f, style = Stroke(1.4.dp.toPx()))
            drawCircle(tone.end, 1.6.dp.toPx())
        } else {
            drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFD1DEF0))))
            drawCircle(Color(0xFFBACEEA), radius * (.75f - .12f * t))
            drawCircle(Brush.radialGradient(listOf(Color(0xFF92B6E0), tone.start),
                radius = radius * .5f), radius * (.4f + .1f * t))
            rotate(-35f + 68f * t) {
                drawCircle(Color(0xFFB85263), 2.dp.toPx(), center + Offset(radius * .8f, 0f))
            }
        }
    }
}
