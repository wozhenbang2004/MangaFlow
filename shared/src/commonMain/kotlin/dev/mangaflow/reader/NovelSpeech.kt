package dev.mangaflow.reader

import androidx.compose.runtime.*
import dev.mangaflow.novel.NovelBlock
import dev.mangaflow.novel.NovelDocument
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.platform.showPlatformMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun interface NovelVoice {
    suspend fun speak(text: String, onStarted: () -> Unit)
}

internal expect suspend fun withNovelVoice(context: PlatformContext, speed: Int, language: String, session: suspend (NovelVoice) -> Unit)

private fun novelVoiceLanguage(document: NovelDocument, index: Int): String {
    var han = 0
    var latin = 0
    var kana = 0
    for (offset in 0 until 12) {
        val block = document.blocks.getOrNull(index + offset) ?: break
        if (block !is NovelBlock.Text) continue
        for (char in block.text.take(192)) when (char) {
            in '一'..'鿿' -> han++
            in 'ぁ'..'ヿ' -> kana++
            in 'A'..'Z', in 'a'..'z' -> latin++
        }
    }
    return when {
        kana > 3 && kana * 5 >= han -> "ja"
        han > 0 && han * 3 >= latin -> "zh"
        latin > 0 -> "en"
        else -> ""
    }
}

internal class NovelVoiceUnavailable(val reason: String) : Exception(reason)

private class NarrationRequest(val revision: Int, val block: Int, val offset: Int)

// Both platform backends release native resources asynchronously on cancellation.
// A speed change or a quick chapter switch must wait for that release.
private val novelVoiceGate = Mutex()

internal class NovelSentence(val block: Int, val start: Int, val end: Int)

private class SentenceSteps(val heard: NovelSentence, val previous: NovelSentence?, val next: NovelSentence?)

// Use the voice's actual segmentation, including the bounded chunks of a very
// long paragraph. Only a fresh start inside a paragraph needs a backward lookup.
private suspend fun NovelDocument.adjacentSentence(from: NovelSentence, backwards: Boolean): NovelSentence? {
    val context = currentCoroutineContext()
    val indices = if (backwards) from.block downTo 0 else from.block..blocks.lastIndex
    for (index in indices) {
        context.ensureActive()
        val text = (blocks[index] as? NovelBlock.Text)?.text ?: continue
        val boundary = if (backwards && index == from.block) from.start else text.length
        var start = if (!backwards && index == from.block) from.end else 0
        var last = -1
        while (start < boundary) {
            context.ensureActive()
            val end = sentenceEnd(text, start)
            if ((start until end).any { !text[it].isWhitespace() }) {
                if (!backwards) return NovelSentence(index, start, end)
                last = start
            }
            start = end
        }
        if (last >= 0) return NovelSentence(index, last, sentenceEnd(text, last))
    }
    return null
}

internal class NovelSpeech(initialSpeed: Int) {
    private var sessionJob: Job? = null
    private var endNarration: (() -> Unit)? = null
    private var request by mutableStateOf<NarrationRequest?>(null)
    private var position: NarrationRequest? = null
    private var paused by mutableStateOf<NarrationRequest?>(null)
    private var priorUtterance: NovelSentence? = null
    private var steps by mutableStateOf<SentenceSteps?>(null)
    val hasPrevious get() = steps?.previous != null
    val hasNext get() = steps?.next != null
    var speed by mutableIntStateOf(initialSpeed.coerceIn(-1, 2))
        private set
    val playing get() = request != null
    val rateLabel get() = when (speed) { 1 -> "1.25×"; 2 -> "1.5×"; -1 -> "0.8×"; else -> "1×" }
    fun pausedAt(block: Int, revision: Int, offset: Int): Boolean = !playing &&
        paused?.let { it.revision == revision && it.block == block && it.offset == offset } == true
    var sentence by mutableStateOf<NovelSentence?>(null)
        private set
    val highlighted get() = sentence?.block ?: -1
    var finishedAt by mutableIntStateOf(-1)
        private set

    fun dismissEnd() { finishedAt = -1 }

    fun toggle(block: Int, revision: Int, offset: Int) {
        dismissEnd()
        if (playing) pause()
        else request = NarrationRequest(revision, block, offset)
    }

    fun changeRate() {
        speed = if (speed == 2) -1 else speed + 1
        request?.let { active ->
            val resume = position?.takeIf { it.revision == active.revision } ?: active
            val previous = priorUtterance
            pause()
            priorUtterance = previous
            request = NarrationRequest(resume.revision, resume.block, resume.offset)
        }
    }

    fun step(backwards: Boolean, revision: Int) {
        if (request?.revision != revision) return
        val options = steps?.takeIf { it.heard === sentence } ?: return
        val target = (if (backwards) options.previous else options.next) ?: return
        val previous = if (backwards) null else sentence
        pause()
        // No speculative cursor update: only the replacement voice's actual
        // onStarted callback can adopt a new point and begin counting time.
        priorUtterance = previous
        request = NarrationRequest(revision, target.block, target.start)
    }

    fun pause() {
        endNarration?.invoke()
        // Never label an engine startup or an unconfirmed step as heard.
        position?.let { paused = if (finishedAt == it.revision) null else it }
        request = null
        position = null
        sentence = null
        steps = null
        priorUtterance = null
        // ON_PAUSE may be the final callback before composition is suspended.
        // Release the voice without waiting for another frame.
        sessionJob?.cancel()
        sessionJob = null
    }

    @Composable
    fun Bind(context: PlatformContext, document: NovelDocument, available: Boolean, revision: Int,
        owns: (Int) -> Boolean, onNarration: (Boolean) -> Unit = {}, onSentence: (Int, Int) -> Unit) {
        val follow by rememberUpdatedState(onSentence)
        val narration by rememberUpdatedState(onNarration)
        val owner by rememberUpdatedState(owns)
        val current = request ?: return
        val heard = sentence
        if (heard != null && available && current.revision == revision) LaunchedEffect(current, heard, document) {
            val previous = priorUtterance
            val targets = withContext(Dispatchers.Default) {
                SentenceSteps(heard, previous ?: document.adjacentSentence(heard, backwards = true),
                    document.adjacentSentence(heard, backwards = false))
            }
            if (request === current && sentence === heard && owner(revision)) steps = targets
        }
        LaunchedEffect(current, available, revision, speed) {
            if (request !== current) return@LaunchedEffect
            if (!available || current.revision != revision) {
                pause()
                return@LaunchedEffect
            }
            fun checkOwner() {
                if (request !== current || !owner(revision)) throw CancellationException()
            }
            val job = currentCoroutineContext()[Job]
            sessionJob = job
            try {
                novelVoiceGate.withLock {
                    checkOwner()
                    withNovelVoice(context, speed, novelVoiceLanguage(document, current.block)) { voice ->
                        for (index in current.block..document.blocks.lastIndex) {
                            val text = (document.blocks[index] as? NovelBlock.Text)?.text ?: continue
                            var start = if (index == current.block) current.offset else 0
                            while (start < text.length) {
                                currentCoroutineContext().ensureActive()
                                checkOwner()
                                val end = sentenceEnd(text, start)
                                val line = text.substring(start, end).trim()
                                if (line.isNotEmpty()) {
                                    val first = start
                                    // A pending request or a voice loading in the background is
                                    // not speech. Stop immediately on pause, even before OS cleanup.
                                    val report = narration
                                    var open = true
                                    var started = false
                                    val finish: () -> Unit = {
                                        if (open) {
                                            open = false
                                            endNarration = null
                                            if (started) report(false)
                                        }
                                    }
                                    try {
                                        voice.speak(line) startedLine@{
                                            if (!open || started || job?.isActive != true) return@startedLine
                                            checkOwner()
                                            started = true
                                            endNarration = finish
                                            report(true)
                                            position = NarrationRequest(revision, index, first)
                                            if (sentence != null) priorUtterance = sentence
                                            // Keep control focus while the next lookup runs.
                                            // step() verifies the exact utterance before acting.
                                            sentence = NovelSentence(index, first, end)
                                            follow(index, first)
                                        }
                                    } finally {
                                        finish()
                                    }
                                }
                                start = end
                            }
                        }
                    }
                }
                checkOwner()
                // An engine that reports only completion has never confirmed a
                // cursor. Do not offer a next-chapter handoff from that state.
                if (position != null) finishedAt = revision
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (request === current) showPlatformMessage(context,
                    (failure as? NovelVoiceUnavailable)?.reason ?: "朗读中断，请检查系统语音包")
            } finally {
                if (sessionJob === job) sessionJob = null
                if (request === current) pause()
            }
        }
    }
}

// Keep only one short utterance in the system queue. A pause replays at most this sentence.
private fun sentenceEnd(text: String, start: Int): Int {
    var end = start + minOf(180, text.length - start)
    for (i in start until end) {
        val period = text[i] == '.' && (i == text.lastIndex || text[i + 1].isWhitespace() || text[i + 1] in "”’\"")
        if (period || text[i] in "。！？!?…\n" || (i - start >= 90 && text[i] in "，,；; ")) {
            end = i + 1
            while (end < text.length && end - start < 180 && text[end] in "”’\"」』！？!?…") end++
            break
        }
    }
    if (end < text.length && text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
    return end
}
