package dev.mangaflow.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

// START-04. The gesture is authored in the coordinates of the 1024 px app icon.
// Rectangles in the shared transparent atlas include gutters for bilinear sampling.
private enum class Piece(x: Int, y: Int, w: Int, h: Int, left: Int, top: Int, width: Int, height: Int) {
    Tail(4, 4, 270, 587, -5, 65, 432, 939),
    Head(280, 4, 441, 473, 180, 14, 706, 756),
    Sleeve(728, 4, 256, 384, 690, 382, 410, 615),
    Torso(280, 483, 521, 331, 172, 596, 833, 530),
    Halo(808, 394, 288, 322, -100, 4, 461, 515),
    WaveArm(808, 722, 288, 321, -28, 602, 461, 513),
    Bangs(4, 597, 244, 303, 258, 491, 391, 484),
    BackLock(256, 820, 156, 293, 673, 388, 250, 469),
    WaveHand(420, 820, 178, 254, -40, 381, 284, 406),
    Cans(4, 906, 220, 231, 617, 635, 352, 369),
    Cuff(604, 820, 186, 106, -12, 665, 298, 169),
    ClosedR(1104, 4, 79, 79, 644, 447, 127, 127),
    ClosedL(604, 932, 108, 63, 387, 551, 172, 100),
    Smile(1104, 89, 65, 56, 603, 608, 104, 89);

    val from = IntOffset(x, y)
    val extent = IntSize(w, h)
    val origin = IntOffset(left, top)
    val size = IntSize(width, height)
}

private class KeyPose(val millis: Int, vararg val track: Float)

private val greeting = arrayOf(
    // time, entrance x/y, scale, shoulder, head, nod, tail, lock, phones x/y, ear, sleeve, elbow, wrist
    KeyPose(0, -185f, 645f, 0.84f, -20f, 10f, 58f, 14f, 11f, -8f, 30f, -15f, -7f, -118f, -15f),
    KeyPose(145, -74f, 118f, 1f, -8f, -5f, 20f, 19f, 13f, -2f, 20f, -9f, -2f, -110f, -7f),
    KeyPose(280, 28f, -65f, 1.04f, 5f, 8f, -4f, 20f, -8f, 60f, -99f, 12f, 18f, -80f, -15f),
    KeyPose(410, 58f, 20f, 1.01f, 7f, 15f, 14f, 4f, -13f, 177f, -242f, 25f, 28f, -32f, -24f),
    KeyPose(550, 33f, 0f, 1.015f, 2f, 13f, 0f, -13f, -5f, 217f, -341f, 22f, 30f, 18f, 10f),
    KeyPose(690, 0f, -15f, 1.035f, -3f, 2f, -8f, -10f, 4f, 169f, -371f, 10f, 21f, -7f, -17f),
    KeyPose(850, -13f, 3f, 1.05f, -7f, -7f, 4f, 2f, 8f, 108f, -366f, -1f, 20f, 13f, 11f),
    KeyPose(1010, 1f, -19f, 1.06f, -6f, -9f, -6f, 10f, 1f, 105f, -377f, -2f, 18f, -9f, -18f),
    KeyPose(1150, 11f, -3f, 1.045f, -4f, -4f, 5f, 4f, -6f, 133f, -348f, 9f, 20f, 15f, 11f),
    KeyPose(1290, 24f, -10f, 1.02f, 1f, 5f, 0f, -9f, -5f, 183f, -262f, 20f, 22f, -16f, -12f),
    KeyPose(1450, 10f, 12f, 1f, 2f, 5f, 8f, -10f, 4f, 87f, -109f, 12f, 9f, -82f, -26f),
    KeyPose(1590, 0f, -6f, 1f, 0f, -2f, -2f, 7f, 4f, 2f, 6f, 0f, 0f, -117f, -15f),
    KeyPose(1730, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, -118f, -15f),
    KeyPose(1890, 25f, 92f, 0.96f, 3f, 5f, 14f, -3f, -3f, 1f, 9f, 3f, 1f, -118f, -15f),
)

/** Hermite interpolation with time-weighted tangent lengths for unevenly spaced
 * keyframes. Hair and the free wrist have their own follow-through. */
internal class OpeningRig(private val art: ImageBitmap) {
    private val channels = FloatArray(greeting.first().track.size)
    private val neck = Offset(526f, 682f)
    private val shoulder = Offset(516f, 910f)
    private val grip = Offset(864f, 746f)
    private val elbow = Offset(274f, 978f)
    private val wrist = Offset(118f, 695f)

    private fun sample(time: Float) {
        var i = 0
        while (i < greeting.size - 2 && greeting[i + 1].millis < time) i++
        val prev = greeting[maxOf(0, i - 1)]
        val left = greeting[i]
        val right = greeting[i + 1]
        val next = greeting[minOf(greeting.lastIndex, i + 2)]
        val duration = (right.millis - left.millis).toFloat()
        val t = ((time - left.millis) / duration).coerceIn(0f, 1f)
        val mix = t * t * (3f - 2f * t)
        for (j in channels.indices) {
            val a = left.track[j]
            val b = right.track[j]
            val v0 = (b - prev.track[j]) * duration / (right.millis - prev.millis)
            val v1 = (next.track[j] - a) * duration / (next.millis - left.millis)
            channels[j] = a + (b - a) * mix + t * (1f - t) * ((1f - t) * v0 - t * v1)
        }
    }

    private fun DrawScope.part(piece: Piece) {
        drawImage(art, srcOffset = piece.from, srcSize = piece.extent, dstOffset = piece.origin, dstSize = piece.size)
    }

    private inline fun DrawScope.atHead(body: DrawScope.() -> Unit) {
        translate(top = channels[5]) { rotate(channels[4], neck, body) }
    }

    fun draw(canvas: DrawScope, time: Float) = with(canvas) {
        sample(time)
        val p = channels
        val blink = time < 195f || time in 420f..545f || time in 1415f..1510f
        translate(p[0], p[1]) {
            scale(p[2], pivot = Offset(512f, 668f)) {
                rotate(p[3], shoulder) {
                    atHead {
                        rotate(p[6], Offset(427f, 222f)) { part(Piece.Halo) }
                        rotate(p[6], Offset(307f, 160f)) { part(Piece.Tail) }
                        rotate(p[7], Offset(740f, 510f)) { part(Piece.BackLock) }
                    }
                    part(Piece.Torso)
                    atHead {
                        part(Piece.Head)
                        if (blink || time in 797f..1180f) part(Piece.ClosedL)
                        if (blink) part(Piece.ClosedR)
                        if (time in 271f..1360f) part(Piece.Smile)
                        rotate(p[7], Offset(362f, 551f)) { part(Piece.Bangs) }
                    }
                    // The gripping hand and headphones are one object. The sleeve
                    // pivots beneath the hand so the fingers never slide off the band.
                    translate(p[8], p[9]) {
                        rotate(p[11], Offset(870f, 802f)) {
                            translate(-24f, 327f) {
                                scale(.91f, .82f, Offset(862f, 403f)) { part(Piece.Sleeve) }
                            }
                        }
                        rotate(p[10], grip) { part(Piece.Cans) }
                    }
                    translate(top = (-p[12] - 56f).coerceAtLeast(0f) * 4.8f) {
                        rotate(p[12], elbow) {
                            part(Piece.WaveArm)
                            rotate(p[13], wrist) { part(Piece.WaveHand) }
                            part(Piece.Cuff)
                        }
                    }
                }
            }
        }
    }
}
