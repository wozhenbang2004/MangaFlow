package dev.mangaflow.galgame

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.TimeSource

internal fun desktopGalRunningSession(viewport: GameViewport): GalRunningSession {
    val process = viewport.process
    val started = TimeSource.Monotonic.markNow()
    val completion = CompletableDeferred<Long>()
    val stoppedAt = AtomicLong(-1L)
    process.onExit().whenComplete { _, failure ->
        val duration = started.elapsedNow().inWholeMilliseconds
        stoppedAt.set(duration)
        if (failure == null) completion.complete(duration)
        else completion.completeExceptionally(failure)
    }
    // A pending park/checkpoint can run after the exit callback but ahead of settlement.
    // Cap it at the same sample so that time waiting for disk or UI is never added.
    val elapsed = {
        val now = started.elapsedNow().inWholeMilliseconds
        val terminal = stoppedAt.get()
        if (terminal >= 0L) terminal else now
    }
    return GalRunningSession(elapsed, completion, exitCode = { runCatching { process.exitValue() }.getOrNull() }) { title, release ->
        WindowsGameStage(viewport, title, elapsed, release)
    }
}
