package dev.mangaflow.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.translate
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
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

/** V54 vinyl / pet. The highlight leads, the surface follows, the flecks settle last.
 * Pointer samples never recompose the navigation host. Nothing ticks at rest. */
@Composable
internal fun DesktopSkinOrb(tone: InterfaceTone, reveal: State<Float>, pointer: State<Offset>? = null) {
    val gaze = remember(pointer) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val liquid = remember(pointer) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val flecks = remember(pointer) { Animatable(Offset.Zero, Offset.VectorConverter) }
    if (pointer != null) LaunchedEffect(pointer) {
        snapshotFlow { pointer.value }.collectLatest { target ->
            coroutineScope {
                val threshold = Offset(.004f, .004f)
                launch { gaze.animateTo(target, spring(.91f, 950f, threshold)) }
                launch { liquid.animateTo(target, spring(.67f, 185f, threshold)) }
                flecks.animateTo(target, spring(.76f, 91f, threshold))
            }
        }
    }
    val night = tone == InterfaceTone.KAYOKO
    Box(Modifier.size(36.dp).clip(CircleShape).drawWithCache {
        val radius = size.minDimension / 2f
        val base = Brush.radialGradient(if (night) listOf(Color(0xFF573847), Color(0xFF17131F))
            else listOf(Color.White, Color(0xFFC9DDF7)), radius = radius)
        val depth = Brush.verticalGradient(if (night) listOf(Color(0xFFAD4A66), Color(0xFF392039))
            else listOf(Color(0xFF8AB8ED), Color(0xFF365A9B)))
        val glint = Brush.radialGradient(listOf(Color.White, Color.Transparent),
            center = Offset.Zero, radius = radius * .52f)
        val rim = Stroke(1.45.dp.toPx(), cap = StrokeCap.Round)
        val wave = Path()
        onDrawBehind {
            val t = reveal.value.coerceIn(0f, 1f)
            val slope = liquid.value.x * radius * .72f
            val y = radius * (1.16f - .32f * t) + liquid.value.y * radius * .36f
            drawCircle(base)
            wave.reset()
            wave.moveTo(0f, y - slope)
            wave.cubicTo(radius * .68f, y - radius * .46f, radius * 1.4f, y + radius * .38f,
                size.width, y + slope)
            wave.lineTo(size.width, size.height)
            wave.lineTo(0f, size.height)
            wave.close()
            drawPath(wave, depth)
            for (i in 0..6) {
                val x = radius * (.34f + i * .21f)
                val height = radius * (1.30f + (i * 7 % 5) * .082f) - t * radius * .16f
                val point = Offset(x, height) + flecks.value * (radius * (.30f + i * .04f))
                drawCircle(Color.White, radius * if (i % 3 == 0) .052f else .029f, point, alpha = .78f)
            }
            val focus = center + gaze.value * (radius * .56f)
            if (night) {
                rotate(-36f + 82f * t) {
                    val pad = radius * .105f
                    val bounds = Size(size.width - 2 * pad, size.height - 2 * pad)
                    drawArc(tone.darkInk, 4f, 164f, false, Offset(pad, pad), bounds, style = rim)
                    drawArc(tone.end, 205f, 91f, false, Offset(pad, pad), bounds, style = rim)
                    drawCircle(Color.White, radius * .094f, center + Offset(radius * .76f, -radius * .46f))
                }
                drawCircle(Color(0xFF1D1627), radius * .34f, focus)
                drawCircle(tone.darkInk, radius * .31f, focus, style = rim)
                drawCircle(Color.White, radius * .085f, focus)
            } else {
                drawCircle(Color(0xFF30578D), radius * (.40f + t * .06f), focus)
                drawCircle(Color(0xFF80B6EE), radius * .25f, focus)
                rotate(-36f + 80f * t) {
                    drawCircle(Color(0xFFB2445D), radius * .13f, center + Offset(radius * .77f, 0f))
                }
            }
            translate(focus.x - radius * .31f, focus.y - radius * .39f) {
                drawCircle(glint, radius * .52f, Offset.Zero, alpha = if (night) .35f else .64f)
                drawCircle(Color.White, radius * .083f, Offset.Zero)
            }
        }
    })
}
