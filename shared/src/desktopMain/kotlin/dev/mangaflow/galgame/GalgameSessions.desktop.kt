package dev.mangaflow.galgame

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.TimeSource

internal fun desktopGalRunningSession(viewport: GameViewport, hostScope: CoroutineScope,
    requestClose: suspend () -> Boolean): GalRunningSession {
    val process = viewport.process
    val started = TimeSource.Monotonic.markNow()
    val completion = CompletableDeferred<Long>()
    val stoppedAt = AtomicLong(-1L)
    fun finish() {
        val duration = started.elapsedNow().inWholeMilliseconds
        if (stoppedAt.compareAndSet(-1L, duration)) completion.complete(duration)
    }
    // The game is already running. A failure to register or deliver onExit must not
    // drop its reservation, end the clock, or let the library start a second copy.
    fun confirmExit() {
        if (!process.isAlive) finish()
        else hostScope.launch {
            while (process.isAlive) {
                try {
                    process.waitFor()
                } catch (_: InterruptedException) {
                    ensureActive()
                }
            }
            finish()
        }
    }
    try {
        process.onExit().whenComplete { _, _ -> confirmExit() }
    } catch (_: Exception) {
        confirmExit()
    }
    // A pending park/checkpoint can run after the exit callback but ahead of settlement.
    // Cap it at the same sample so that time waiting for disk or UI is never added.
    val elapsed = {
        val now = started.elapsedNow().inWholeMilliseconds
        val terminal = stoppedAt.get()
        if (terminal >= 0L) terminal else now
    }
    val exit = GalSessionExit(requestClose)
    return GalRunningSession(elapsed, completion, exitCode = { runCatching { process.exitValue() }.getOrNull() },
        exit = exit) { title, release ->
        WindowsGameStage(viewport, title, elapsed, exit, release)
    }
}
