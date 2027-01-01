package dev.mangaflow.sync

import kotlinx.atomicfu.atomic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class GitHubReadingAttemptStatus {
    RUNNING, ALIGNED, COMMITTED, PREVIOUS_SCOPE, UNCONFIRMED,
}

/** In-process receipt only. No repository, credentials, payload, or local record is retained. */
internal data class GitHubReadingAttempt(
    val id: Long,
    val at: Long,
    val status: GitHubReadingAttemptStatus,
)
internal data class GitHubReadingHistory(
    val latest: GitHubReadingAttempt? = null,
    val lastConfirmed: GitHubReadingAttempt? = null,
)

/** The newest attempt can be waiting or unconfirmed independently of the last actual
 * cloud confirmation. An earlier canceled request must not overwrite a newer attempt. */
internal class GitHubReadingHistoryTracker(private val now: () -> Long) {
    private val sequence = atomic(0L)
    private val mutable = MutableStateFlow(GitHubReadingHistory())
    val state = mutable.asStateFlow()

    suspend fun record(operation: suspend () -> GitHubReadingRoundResult): GitHubReadingRoundResult {
        val id = sequence.incrementAndGet()
        val started = GitHubReadingAttempt(id, now(), GitHubReadingAttemptStatus.RUNNING)
        mutable.update { history ->
            if ((history.latest?.id ?: 0L) < id) history.copy(latest = started) else history
        }
        var result: GitHubReadingRoundResult? = null
        try {
            return operation().also { result = it }
        } finally {
            val status = when (result) {
                GitHubReadingRoundResult.ALIGNED -> GitHubReadingAttemptStatus.ALIGNED
                GitHubReadingRoundResult.COMMITTED -> GitHubReadingAttemptStatus.COMMITTED
                GitHubReadingRoundResult.COMMITTED_PREVIOUS_SCOPE -> GitHubReadingAttemptStatus.PREVIOUS_SCOPE
                null -> GitHubReadingAttemptStatus.UNCONFIRMED
            }
            val finished = GitHubReadingAttempt(id, now(), status)
            mutable.update { history ->
                history.copy(
                    latest = if (history.latest?.id == id) finished else history.latest,
                    lastConfirmed = if (result != null) finished else history.lastConfirmed,
                )
            }
        }
    }
}
