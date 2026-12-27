package dev.mangaflow.novel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone

internal class NovelObservedInterval(
    val millis: Long, val end: Long, val zone: TimeZone, val narration: Boolean,
)

/** One foreground clock per reader visit. Narration partitions that clock. A sentence
 * boundary is an observation only, never an individual disk write or a Compose state. */
internal class NovelReadingClock(private val submit: (List<NovelObservedInterval>) -> Unit) {
    private var since: Long? = null
    private var speaking = false
    private val pending = mutableListOf<NovelObservedInterval>()

    private fun start() {
        if (since == null) since = monotonicTimeMillis()
    }

    private fun sample(flush: Boolean) {
        val previous = since ?: return
        val now = monotonicTimeMillis()
        val elapsed = now - previous
        since = now
        // A suspended process may miss both lifecycle and timer callbacks.
        if (elapsed in 1L..30_000L) {
            pending += NovelObservedInterval(elapsed, wallTimeMillis(), TimeZone.currentSystemDefault(), speaking)
        }
        if (pending.isNotEmpty() && (flush || pending.size >= 128)) {
            submit(pending.toList())
            pending.clear()
        }
    }

    private fun stop() {
        sample(flush = true)
        since = null
    }

    fun narration(active: Boolean) {
        if (speaking == active) return
        sample(flush = false)
        speaking = active
    }

    @Composable
    fun Observe(visible: Boolean) {
        if (!visible) return
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val state by lifecycle.currentStateAsState()
        DisposableEffect(this, lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> start()
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> stop()
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
            onDispose {
                lifecycle.removeObserver(observer)
                stop()
            }
        }
        LaunchedEffect(this, lifecycle, state) {
            while (state.isAtLeast(Lifecycle.State.RESUMED)) {
                delay(15_000L)
                sample(flush = true)
            }
        }
    }
}
