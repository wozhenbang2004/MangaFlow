package dev.mangaflow.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Immutable snapshot of the locally committed merge, never rewritten by transport callbacks.
 * Keep the plaintext out of generated toString/diagnostic output. */
internal class GitHubReadingPlan(val payload: String, val stillAllowed: () -> Boolean)

internal enum class GitHubReadingRoundResult {
    ALIGNED,
    COMMITTED,
    COMMITTED_PREVIOUS_SCOPE,
}

/** Serialize competing manual GitHub rounds from the same controller, including their reads.
 * Only the durable local merge shares the LAN transaction lock. Transport I/O must not prevent
 * LAN synchronization, conflict choices, or local review from using that lock.
 */
internal class GitHubReadingRound(private val localTransactions: Mutex) {
    private val remoteRounds = Mutex()

    suspend fun synchronize(
        read: suspend () -> GitHubReadingDocument,
        write: suspend (String, GitHubReadingDocument, () -> Boolean) -> Unit,
        prepare: suspend (GitHubReadingDocument) -> GitHubReadingPlan,
    ): GitHubReadingRoundResult = remoteRounds.withLock {
        val remote = read()
        val plan = localTransactions.withLock { prepare(remote) }
        if (!plan.stillAllowed()) throw GitHubReadingSyncFailure("同步范围已变化，未向 GitHub 写入，请重试。")
        if (plan.payload == remote.payload) return@withLock GitHubReadingRoundResult.ALIGNED

        // Pass the exact read document/expected SHA and the captured scope guard through to
        // the transport. It revalidates repository identity and checks scope again before PUT.
        // A local LAN merge or review after prepare belongs to the next round: never replace
        // the local ledger with the uploaded snapshot or acknowledge later local edits.
        write(plan.payload, remote, plan.stillAllowed)
        // A PUT already accepted by GitHub cannot be withdrawn on a later scope change. Do not
        // present an acknowledged old-scope snapshot as current-scope synchronization.
        if (plan.stillAllowed()) GitHubReadingRoundResult.COMMITTED
        else GitHubReadingRoundResult.COMMITTED_PREVIOUS_SCOPE
    }
}
