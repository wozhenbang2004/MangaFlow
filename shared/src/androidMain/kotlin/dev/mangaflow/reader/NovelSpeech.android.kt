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
import java.util.concurrent.atomic.AtomicBoolean

internal actual suspend fun withNovelVoice(context: PlatformContext, speed: Int, language: String, session: suspend (NovelVoice) -> Unit) {
    val app = context.applicationContext
    val audio = app.getSystemService(AudioManager::class.java)
        ?: throw NovelVoiceUnavailable("系统音频服务不可用")
    val attributes = AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .setUsage(AudioAttributes.USAGE_MEDIA).build()
    val initialized = CompletableDeferred<Int>()
    val events = Channel<Pair<String?, Boolean?>>(capacity = 16)
    val interrupted = AtomicBoolean(false)
    fun checkFocus() {
        if (interrupted.get()) throw NovelVoiceUnavailable("音频已被占用，朗读已暂停")
    }
    val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { change ->
            if (change < 0 && interrupted.compareAndSet(false, true)) {
                // Wake the suspended reader. Never call the TTS binder on the focus callback
                // thread, or let a queued completion start another sentence after a loss.
                events.close(NovelVoiceUnavailable("音频已被占用，朗读已暂停"))
            }
        }.build()
    var acquired = false
    val tts = TextToSpeech(app) { initialized.complete(it) }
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
            check(tts.setAudioAttributes(attributes) == TextToSpeech.SUCCESS)
            check(tts.setSpeechRate(when (speed) { -1 -> .8f; 1 -> 1.25f; 2 -> 1.5f; else -> 1f }) == TextToSpeech.SUCCESS)
        }
        fun emit(id: String?, value: Boolean?) {
            if (!interrupted.get() && events.trySend(id to value).isFailure)
                events.close(NovelVoiceUnavailable("系统语音响应异常，朗读已暂停"))
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { emit(utteranceId, null) }
            override fun onDone(utteranceId: String?) { emit(utteranceId, true) }
            @Deprecated("Required by UtteranceProgressListener")
            override fun onError(utteranceId: String?) { emit(utteranceId, false) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { emit(utteranceId, false) }
        })
        acquired = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!acquired) throw NovelVoiceUnavailable("音频正被占用，请稍后再试")
        var sequence = 0
        session(NovelVoice { line, onStarted ->
            val id = (++sequence).toString()
            withContext(Dispatchers.IO) {
                checkFocus()
                check(tts.speak(line, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS)
            }
            val ok = withTimeoutOrNull(150_000L) {
                var response = events.receive()
                while (response.first != id || response.second == null) {
                    checkFocus()
                    if (response.first == id) onStarted()
                    response = events.receive()
                }
                checkFocus()
                response.second
            }
            check(ok == true)
        })
    } finally {
        interrupted.set(true)
        events.cancel()
        withContext(NonCancellable + Dispatchers.IO) {
            runCatching { tts.stop() }
            if (acquired) runCatching { audio.abandonAudioFocusRequest(focus) }
            runCatching { tts.shutdown() }
        }
    }
}
