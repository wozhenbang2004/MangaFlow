package dev.mangaflow.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Short original UI tones, synthesized once on demand. Rapid switches share one audio slot. */
private fun note(frequency: Double): ByteArray {
    val samples = 2_160
    val pcm = ByteArray(samples * 2)
    for (i in 0 until samples) {
        val phase = i.toDouble() / samples
        val amplitude = minOf(phase * 16, 1.0) * (1 - phase) * (1 - phase)
        val sample = (sin(2 * PI * frequency * i / 24_000) * amplitude * 2_400).toInt()
        pcm[2 * i] = sample.toByte()
        pcm[2 * i + 1] = (sample shr 8).toByte()
    }
    return pcm
}

@Composable
internal fun rememberDesktopPersonaCue(): (Boolean) -> Unit {
    val scope = rememberCoroutineScope()
    return remember(scope) {
        val playing = AtomicBoolean()
        val low = lazy { note(392.0) }
        val high = lazy { note(783.99) }
        val play: (Boolean) -> Unit = { nocturne ->
            if (playing.compareAndSet(false, true)) {
                scope.launch(Dispatchers.IO) {
                    try {
                        val format = AudioFormat(24_000f, 16, 1, true, false)
                        val pcm = if (nocturne) low.value else high.value
                        AudioSystem.getSourceDataLine(format).use { line ->
                            line.open(format)
                            line.start()
                            line.write(pcm, 0, pcm.size)
                            line.drain()
                        }
                    } catch (_: Exception) {
                        // The optional cue is silent on devices without an available output.
                    } finally {
                        playing.set(false)
                    }
                }
            }
        }
        play
    }
}
