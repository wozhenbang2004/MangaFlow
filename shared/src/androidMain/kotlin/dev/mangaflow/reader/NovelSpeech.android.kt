package dev.mangaflow.reader

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

internal actual suspend fun withNovelVoice(context: PlatformContext, speed: Int, language: String, session: suspend (NovelVoice) -> Unit) {
    val app = context.applicationContext
    val audio = app.getSystemService(AudioManager::class.java)
        ?: throw NovelVoiceUnavailable("系统音频服务不可用")
    val attributes = AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .setUsage(AudioAttributes.USAGE_MEDIA).build()
    val initialized = CompletableDeferred<Int>()
    val events = Channel<Pair<String?, Boolean?>>(Channel.UNLIMITED)
    val tts = TextToSpeech(app) { initialized.complete(it) }
    val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { change ->
            if (change < 0) {
                events.close(NovelVoiceUnavailable("音频已被占用，朗读已暂停"))
                tts.stop()
            }
        }.build()
    var acquired = false
    try {
        if (withTimeoutOrNull(12_000L) { initialized.await() } != TextToSpeech.SUCCESS)
            throw NovelVoiceUnavailable("无法启动朗读，请检查系统文字转语音服务")
        withContext(Dispatchers.IO) {
            val voices = tts.voices.orEmpty().filter { !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            val preferred = voices.filter { language.isEmpty() || it.locale.language == language }.maxByOrNull { voice ->
                voice.quality + if (voice.locale == Locale.getDefault()) 1000 else 0
            }
            if (preferred == null || tts.setVoice(preferred) != TextToSpeech.SUCCESS)
                throw NovelVoiceUnavailable("请先在系统文字转语音设置中安装离线语音包")
            tts.setAudioAttributes(attributes)
            tts.setSpeechRate(when (speed) { -1 -> .8f; 1 -> 1.25f; 2 -> 1.5f; else -> 1f })
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { events.trySend(utteranceId to null) }
            override fun onDone(utteranceId: String?) { events.trySend(utteranceId to true) }
            @Deprecated("Required by UtteranceProgressListener")
            override fun onError(utteranceId: String?) { events.trySend(utteranceId to false) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { events.trySend(utteranceId to false) }
        })
        acquired = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!acquired) throw NovelVoiceUnavailable("音频正被占用，请稍后再试")
        var sequence = 0
        session(NovelVoice { line, onStarted ->
            val id = (++sequence).toString()
            withContext(Dispatchers.IO) { check(tts.speak(line, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS) }
            val ok = withTimeoutOrNull(150_000L) {
                var response = events.receive()
                while (response.first != id || response.second == null) {
                    if (response.first == id) onStarted()
                    response = events.receive()
                }
                response.second
            }
            check(ok == true)
        })
    } finally {
        if (acquired) audio.abandonAudioFocusRequest(focus)
        events.close()
        withContext(NonCancellable + Dispatchers.IO) {
            try { tts.stop() } finally { tts.shutdown() }
        }
    }
}
