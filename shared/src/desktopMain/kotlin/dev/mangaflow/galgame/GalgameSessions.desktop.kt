package dev.mangaflow.galgame

import kotlinx.coroutines.CompletableDeferred
import kotlin.time.TimeSource

internal fun desktopGalRunningSession(viewport: GameViewport): GalRunningSession {
    val process = viewport.process
    val started = TimeSource.Monotonic.markNow()
    val completion = CompletableDeferred<Long>()
    process.onExit().whenComplete { _, failure ->
        if (failure == null) completion.complete(started.elapsedNow().inWholeMilliseconds)
        else completion.completeExceptionally(failure)
    }
    return GalRunningSession({ started.elapsedNow().inWholeMilliseconds }, completion) { title, release ->
        WindowsGameStage(viewport, title, release)
    }
}
