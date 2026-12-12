package dev.mangaflow.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion

private fun Float.interval(start: Int, length: Int) = ((this - start) / length).coerceIn(0f, 1f)
private fun Float.rise(start: Int, length: Int) = MangaMotion.EnterEasing.transform(interval(start, length))
private fun Float.pulse(start: Int, length: Int): Float {
    val t = interval(start, length)
    return 4f * t * (1f - t)
}

/**
 * The original 512-unit launcher drawing supplies the pose, ear cup and lavender
 * marks. Only the light, the two accents and the lettering have their own tracks.
 */
@Composable
internal fun LaunchSignature(portrait: Painter, time: State<Float>, modifier: Modifier, onPaint: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    // A glass window has a transparent background even with a light skin.
    val base = if (colors.background.alpha < 1f) colors.surface.copy(alpha = 1f) else colors.background
    val dark = base.luminance() < .5f
    val paper = lerp(base, if (dark) Color(0xFF17151F) else Color(0xFFFBF8FB), .80f)
    val ink = if (dark) Color(0xFFF5EFF9) else Color(0xFF302836)
    val violet = if (dark) Color(0xFFC5B8F4) else Color(0xFF7869A9)
    val rose = if (dark) Color(0xFFFF9FB2) else Color(0xFFAB435F)
    val solid = LocalPlatformAccessibilityPreferences.current.reduceTransparency
    val uncover = remember(time) {
        derivedStateOf(structuralEqualityPolicy()) {
            FastOutSlowInEasing.transform(time.value.interval(510, 310))
        }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(if (platformKind == PlatformKind.DESKTOP) 168.dp else 142.dp,
            maxWidth * .54f, maxHeight * .60f)
        // Keep the full-window wash out of the small translucent animation layer.
        Box(Modifier.matchParentSize().drawWithCache {
            val radius = (side.toPx() * 1.75f).coerceAtLeast(1f)
            val wash = Brush.radialGradient(
                listOf(violet.copy(alpha = .16f), rose.copy(alpha = .055f), Color.Transparent),
                center = Offset(size.width * .5f, size.height * .5f - side.toPx() * .16f), radius = radius)
            onDrawBehind {
                val fade = uncover.value
                drawRect(paper, alpha = 1f - fade)
                if (!solid) drawRect(wash, alpha = 1f - fade)
            }
        })
        Spacer(Modifier.size(side * 1.5f, side * 1.5f).graphicsLayer {
            val ms = time.value
            val exit = FastOutSlowInEasing.transform(ms.interval(540, 254))
            translationY = (5f * (1f - ms.rise(0, 215)) - 9f * exit).dp.toPx()
            alpha = 1f - exit
        }.drawWithCache {
            val unit = size.minDimension / 768f
            val star = fourPoint()
            val letters = signatureLetters()
            val pen = Stroke(18f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val shine = Brush.radialGradient(listOf(Color.White, Color(0xFFCFBDFF), Color.Transparent),
                center = Offset(403f, 459f), radius = 57f)
            val adaptiveMask = if (platformKind != PlatformKind.DESKTOP) Path().apply {
                addRoundRect(RoundRect(Rect(0f, 0f, 512f, 512f), CornerRadius(102f)))
            } else null
            onDrawBehind {
                val ms = time.value
                scale(unit, pivot = Offset.Zero) {
                    translate(128f, 44f) {
                        if (adaptiveMask == null) {
                            with(portrait) { draw(Size(512f, 512f)) }
                        } else clipPath(adaptiveMask) {
                            // export_brand.py keeps the Android adaptive foreground at
                            // (90, 90)..(552, 552) inside its 648-pixel parallax canvas.
                            drawRect(Color.White, size = Size(512f, 512f))
                            val ratio = 512f / 462f
                            translate(-90f * ratio, -90f * ratio) {
                                with(portrait) { draw(Size(648f * ratio, 648f * ratio)) }
                            }
                        }
                        val light = ms.pulse(0, 355)
                        if (light > 0f) {
                            drawCircle(shine, 57f, Offset(403f, 459f), alpha = .58f * light)
                            sparkle(star, 403f, 459f, 34f * light, -24f + 33f * ms.rise(0, 330), Color.White)
                        }
                        // Echo the two strokes already in the portrait. Their anchors
                        // stay on the illustration as their tips travel beyond it.
                        val first = ms.pulse(78, 325)
                        val second = ms.pulse(148, 340)
                        if (first > 0f) drawLine(Color(0xFF9585D3), Offset(446f, 146f),
                            Offset(462f + 21f * first, 121f - 34f * first), 14f, StrokeCap.Round, alpha = first)
                        if (second > 0f) drawLine(Color(0xFF9585D3), Offset(462f, 166f),
                            Offset(490f + 53f * second, 154f - 22f * second), 14f, StrokeCap.Round, alpha = second)
                        sparkle(star, 529f, 73f, 22f * ms.pulse(158, 342), 12f, violet)
                        sparkle(star, -28f, 362f, 14f * ms.pulse(230, 305), -9f, rose)
                        for (i in letters.indices) {
                            val draw = ms.rise(118 + 46 * i, 220)
                            if (draw > 0f) translate(top = 27f * (1f - draw)) {
                                drawPath(letters[i], ink, alpha = draw, style = pen)
                            }
                        }
                        val sign = ms.rise(337, 154)
                        sparkle(star, 421f, 587f, sign * 16f + 6f * ms.pulse(350, 190), -20f * (1f - sign), rose)
                    }
                }
                onPaint()
            }
        })
    }
}

private fun fourPoint() = Path().apply {
    moveTo(0f, -1f)
    cubicTo(.11f, -.25f, .18f, -.11f, .85f, 0f)
    cubicTo(.18f, .11f, .11f, .25f, 0f, 1f)
    cubicTo(-.11f, .25f, -.18f, .11f, -.85f, 0f)
    cubicTo(-.18f, -.11f, -.11f, -.25f, 0f, -1f)
    close()
}

private fun DrawScope.sparkle(star: Path, x: Float, y: Float, radius: Float, angle: Float, ink: Color) {
    if (radius < .1f) return
    translate(x, y) {
        rotate(angle, Offset.Zero) {
            scale(radius, pivot = Offset.Zero) { drawPath(star, ink) }
        }
    }
}

// Hand-lettered Kayo in the same space as the portrait, independent of installed fonts.
private fun signatureLetters() = listOf(
    Path().apply {
        moveTo(116f, 570f); lineTo(101f, 649f)
        moveTo(172f, 570f); lineTo(110f, 615f)
        moveTo(134f, 599f); lineTo(166f, 648f)
    },
    Path().apply {
        moveTo(238f, 593f); lineTo(228f, 648f)
        moveTo(234f, 609f)
        cubicTo(229f, 580f, 192f, 588f, 186f, 619f)
        cubicTo(180f, 654f, 214f, 660f, 230f, 631f)
    },
    Path().apply {
        moveTo(260f, 593f); lineTo(268f, 631f)
        cubicTo(272f, 650f, 293f, 647f, 300f, 626f)
        moveTo(316f, 593f); lineTo(290f, 651f)
        cubicTo(283f, 666f, 274f, 679f, 251f, 673f)
    },
    Path().apply {
        moveTo(361f, 591f)
        cubicTo(400f, 591f, 389f, 649f, 351f, 649f)
        cubicTo(313f, 649f, 324f, 591f, 361f, 591f)
        close()
    },
)
