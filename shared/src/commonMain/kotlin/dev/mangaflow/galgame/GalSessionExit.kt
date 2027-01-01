package dev.mangaflow.galgame

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class GalSessionExitResult {
    EXITED,
    STILL_RUNNING,
    ALREADY_REQUESTED,
}

/** Own one close request for the exact launched session, across its library and native
 * stage controls. A different session or unrelated library action never waits here.
 * The supplied platform request is responsible for an actual process-exit receipt;
 * this state does not infer exit from a message, UI detach, timeout, or cancellation.
 */
internal class GalSessionExit(private val platformRequest: suspend () -> Boolean) {
    private val _pending = MutableStateFlow(false)
    val pending = _pending.asStateFlow()

    suspend fun request(): GalSessionExitResult {
        currentCoroutineContext().ensureActive()
        if (!_pending.compareAndSet(false, true)) return GalSessionExitResult.ALREADY_REQUESTED
        try {
            currentCoroutineContext().ensureActive()
            return if (platformRequest()) GalSessionExitResult.EXITED else GalSessionExitResult.STILL_RUNNING
        } finally {
            _pending.value = false
        }
    }
}
