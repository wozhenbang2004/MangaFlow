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
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion

private fun Float.interval(start: Int, length: Int) = ((this - start) / length).coerceIn(0f, 1f)
private fun Float.rise(start: Int, length: Int) = MangaMotion.EnterEasing.transform(interval(start, length))
private fun Float.pulse(start: Int, length: Int): Float {
    val t = interval(start, length)
    return 4f * t * (1f - t)
}

/** One local layer for the greeting. No video decoder or full-window blur. */
@Composable
internal fun LaunchSignature(art: ImageBitmap, time: State<Float>, modifier: Modifier, onPaint: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val base = if (colors.background.alpha < 1f) colors.surface.copy(alpha = 1f) else colors.background
    val dark = base.luminance() < .5f
    val paper = lerp(base, if (dark) Color(0xFF17151F) else Color(0xFFFBF8FB), .80f)
    val ink = if (dark) Color(0xFFF5EFF9) else Color(0xFF302836)
    val violet = if (dark) Color(0xFFC5B8F4) else Color(0xFF7869A9)
    val rose = if (dark) Color(0xFFFF9FB2) else Color(0xFFAB435F)
    val solid = LocalPlatformAccessibilityPreferences.current.reduceTransparency
    val uncover = remember(time) {
        derivedStateOf(structuralEqualityPolicy()) {
            FastOutSlowInEasing.transform(time.value.interval(1600, 290))
        }
    }
    val rig = remember(art) { OpeningRig(art) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(660.dp, maxWidth, maxHeight)
        Box(Modifier.matchParentSize().drawWithCache {
            val wash = Brush.radialGradient(
                listOf(violet.copy(alpha = .22f), rose.copy(alpha = .06f), Color.Transparent),
                center = Offset(size.width * .5f, size.height * .46f),
                radius = (side.toPx() * .71f).coerceAtLeast(1f))
            onDrawBehind {
                val fade = uncover.value
                drawRect(paper, alpha = 1f - fade)
                if (!solid) drawRect(wash, alpha = 1f - fade)
            }
        })
        Spacer(Modifier.size(side).graphicsLayer {
            alpha = 1f - FastOutSlowInEasing.transform(time.value.interval(1620, 240))
        }.drawWithCache {
            val unit = size.minDimension / 1934f
            val star = fourPoint()
            val letters = signatureLetters()
            val pen = Stroke(18f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val silhouette = Path().apply {
                moveTo(-455f, -475f)
                lineTo(1479f, -475f)
                lineTo(1479f, 674f)
                cubicTo(1195f, 1175f, -171f, 1175f, -455f, 674f)
                close()
            }
            onDrawBehind {
                val ms = time.value
                scale(unit, pivot = Offset.Zero) {
                    translate(455f, 448f) {
                        clipPath(silhouette) { rig.draw(this, ms) }
                        // The first pair echoes the icon's lilac sound marks. A second
                        // accent follows the turn of the raised hand during the wink.
                        val note = ms.pulse(258, 485)
                        if (note > 0f) drawLine(violet, Offset(1036f, 144f),
                            Offset(1036f + 68f * note, 144f - 94f * note), 23f, StrokeCap.Round, alpha = note)
                        val echo = ms.pulse(337, 503)
                        if (echo > 0f) drawLine(violet, Offset(1097f, 218f),
                            Offset(1097f + 113f * echo, 218f - 36f * echo), 23f, StrokeCap.Round, alpha = echo)
                        sparkle(star, -150f, 220f, 67f * ms.pulse(514, 680), -15f, rose)
                        sparkle(star, -57f, 125f, 29f * ms.pulse(623, 590), 14f, violet)
                        sparkle(star, 1125f, 818f, 44f * ms.pulse(795, 590), 23f, violet)
                        translate(102f, 248f) {
                            scale(1.6f, pivot = Offset.Zero) {
                                for (i in letters.indices) {
                                    val draw = ms.rise(360 + 64 * i, 258)
                                    if (draw > 0f) translate(top = 31f * (1f - draw)) {
                                        drawPath(letters[i], ink, alpha = draw, style = pen)
                                    }
                                }
                                val sign = ms.rise(660, 162)
                                sparkle(star, 421f, 587f, sign * 16f + 7f * ms.pulse(680, 365),
                                    -30f * (1f - sign), rose)
                            }
                        }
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
