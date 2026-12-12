package dev.mangaflow.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import dev.mangaflow.ui.glass.PersonaSound
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// V54 tactile: a muted downward pitch sweep, then a lighter higher note on commit.
private const val Rate = 24_000

private fun note(cue: PersonaSound): ByteArray {
    val frequency = when (cue) {
        PersonaSound.NightPress -> 262.0
        PersonaSound.NightCommit -> 523.25
        PersonaSound.WaterPress -> 310.0
        PersonaSound.WaterCommit -> 660.0
    }
    val press = cue == PersonaSound.NightPress || cue == PersonaSound.WaterPress
    val pcm = ByteArray(Rate * 80 / 1000 * 2)
    var phase = 0.0
    for (i in 0 until pcm.size / 2) {
        val ms = i * 1000.0 / Rate
        phase += 2 * PI * frequency * .63.pow(minOf(1.0, ms / 65)) / Rate
        val envelope = if (ms < 4) ms / 4 else .00125.pow((ms - 4) / 75)
        val sample = (sin(phase) * envelope * if (press) 1950 else 1450).toInt()
        pcm[2 * i] = sample.toByte()
        pcm[2 * i + 1] = (sample shr 8).toByte()
    }
    return pcm
}

@Composable
internal fun rememberDesktopPersonaCue(): (PersonaSound) -> Unit {
    // Retain a fast press/release pair, never accumulate a queue of old clicks.
    val cues = remember { Channel<PersonaSound>(2, BufferOverflow.DROP_OLDEST) }
    LaunchedEffect(cues) {
        withContext(Dispatchers.IO) {
            val samples = mutableMapOf<PersonaSound, ByteArray>()
            val format = AudioFormat(Rate.toFloat(), 16, 1, true, false)
            for (first in cues) {
                try {
                    AudioSystem.getSourceDataLine(format).use { line ->
                        line.open(format, Rate * 2 / 6)
                        line.start()
                        var cue = first
                        while (true) {
                            val pcm = samples.getOrPut(cue) { note(cue) }
                            line.write(pcm, 0, pcm.size)
                            cue = withTimeoutOrNull(250L) { cues.receive() } ?: break
                        }
                        line.drain()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Feedback is optional when no output is available.
                }
            }
        }
    }
    return remember(cues) { { cue -> cues.trySend(cue); Unit } }
}
