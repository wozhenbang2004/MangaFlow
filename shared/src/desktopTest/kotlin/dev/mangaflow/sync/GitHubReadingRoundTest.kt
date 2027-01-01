package dev.mangaflow.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GitHubReadingRoundTest {
    private val sources = setOf("copy")
    private val actor = "b".repeat(64)

    private fun sample(who: Char, native: String, followed: Boolean): LanReadingLedger {
        val book = LanReadingBook(novelLanWorkId("copy", native), native, "copy", "", novelId = native)
        val item = LanReadingItem(LanReadingKind.NOVEL_SAVED, book.id, novelFollowed = followed)
        val snapshot = LanLibrarySnapshot(1L, mapOf(book.id to book), mapOf(item.key to item), null)
        return LanReadingLedger(who.toString().repeat(64)).capture(snapshot, sources, 10L)
    }

    private fun wire(ledger: LanReadingLedger) =
        LanReadingCodec.encode(ledger, local = false, novel = true)

    private fun decode(payload: String) = LanReadingCodec.decode(payload, actor, local = false, novel = true)

    @Test
    fun previousAwaitUnderLocalLockBlocksOtherTransactions() = runBlocking {
        withTimeout(10_000L) {
            val localTransactions = Mutex()
            val finishWrite = CompletableDeferred<Unit>()
            // Exact lock placement of the former changed-payload path. The transport is fake
            // and suspended deliberately, so this reproduction never needs GitHub.
            val formerRound = launch(start = CoroutineStart.UNDISPATCHED) {
                localTransactions.withLock { finishWrite.await() }
            }
            try {
                assertTrue(localTransactions.isLocked)
                assertFalse(localTransactions.tryLock())
            } finally {
                finishWrite.complete(Unit)
            }
            formerRound.join()
            assertTrue(localTransactions.tryLock())
            localTransactions.unlock()
        }
    }

    @Test
    fun slowWriteLeavesLanMergeAndConflictChoiceFreeAndRemoteConflictCanRetry() = runBlocking {
        withTimeout(10_000L) {
            val localTransactions = Mutex()
            val round = GitHubReadingRound(localTransactions)
            var local = sample('b', "book-1", false)
            val recordKey = local.records.keys.single()
            val original = GitHubReadingDocument(wire(sample('a', "book-1", true)), "1".repeat(40))
            var remote = original
            var reads = 0
            var acceptedWrites = 0
            var expectedByWriter: GitHubReadingDocument? = null
            val writeStarted = CompletableDeferred<Unit>()
            val finishWrite = CompletableDeferred<Unit>()

            suspend fun read(): GitHubReadingDocument {
                reads++
                return remote
            }

            suspend fun prepare(document: GitHubReadingDocument): GitHubReadingPlan {
                // Use the real causal ledger and wire codec on disposable records. Local
                // persistence is represented by this assignment, under the shared lock.
                local = local.merge(decode(requireNotNull(document.payload)), sources)
                return GitHubReadingPlan(wire(local)) { true }
            }

            suspend fun write(payload: String, expected: GitHubReadingDocument, stillAllowed: () -> Boolean) {
                assertFalse(localTransactions.isLocked)
                expectedByWriter = expected
                if (reads == 1) {
                    writeStarted.complete(Unit)
                    finishWrite.await()
                }
                assertTrue(stillAllowed())
                if (expected.sha != remote.sha) throw GitHubReadingSyncFailure("simulated remote conflict")
                acceptedWrites++
                remote = GitHubReadingDocument(payload, "3".repeat(40))
            }

            val first = async(start = CoroutineStart.UNDISPATCHED) {
                runCatching { round.synchronize(::read, ::write, ::prepare) }
            }
            val chosen = try {
                writeStarted.await()
                assertSame(original, expectedByWriter)
                assertTrue(local.records.getValue(recordKey).conflicting())

                // The same local transaction lock is used by LAN merge and review choice
                // in LanReadingSyncController. Both can advance this actual ledger while
                // the GitHub call remains in flight.
                withTimeout(5_000L) {
                    localTransactions.withLock {
                        local = local.merge(sample('c', "book-1", true), sources)
                    }
                    localTransactions.withLock {
                        val branch = local.records.getValue(recordKey).versions.single { it.actor == actor }
                        local = local.choose(recordKey, branch.id, 20L)
                    }
                }
                val reviewed = local
                assertFalse(reviewed.records.getValue(recordKey).conflicting())
                assertFalse(reviewed.projection(sources).getValue(recordKey).novelFollowed)
                // A remote device concurrently saves another work, changing the expected SHA.
                remote = GitHubReadingDocument(
                    wire(decode(requireNotNull(original.payload)).merge(sample('d', "book-2", true), sources)),
                    "2".repeat(40),
                )
                reviewed
            } finally {
                finishWrite.complete(Unit)
            }

            assertIs<GitHubReadingSyncFailure>(first.await().exceptionOrNull())
            assertEquals(0, acceptedWrites)
            assertEquals(chosen, local)
            assertEquals("2".repeat(40), remote.sha)

            val retry = round.synchronize(::read, ::write, ::prepare)
            assertEquals(GitHubReadingRoundResult.COMMITTED, retry)
            assertEquals(2, reads)
            assertEquals(1, acceptedWrites)
            assertEquals("2".repeat(40), expectedByWriter?.sha)
            val reopened = decode(requireNotNull(remote.payload))
            assertEquals(local.projection(sources), reopened.projection(sources))
            assertEquals(2, reopened.records.size)
            assertFalse(reopened.records.getValue(recordKey).conflicting())
            assertFalse(reopened.projection(sources).getValue(recordKey).novelFollowed)
        }
    }

    @Test
    fun interruptedWriteDoesNotDiscardTheCommittedSnapshotAndRetryRereads() = runBlocking {
        val round = GitHubReadingRound(Mutex())
        var local = sample('b', "book-1", false)
        val original = GitHubReadingDocument(wire(sample('a', "book-2", true)), "1".repeat(40))
        var remote = original
        var reads = 0
        var writes = 0
        suspend fun sync() = round.synchronize(
            read = { reads++; remote },
            prepare = {
                local = local.merge(decode(requireNotNull(it.payload)), sources)
                GitHubReadingPlan(wire(local)) { true }
            },
            write = { payload, expected, allowed ->
                assertSame(remote, expected)
                assertTrue(allowed())
                writes++
                if (writes == 1) throw GitHubReadingSyncFailure("simulated connection interruption")
                remote = GitHubReadingDocument(payload, "2".repeat(40))
            },
        )
        assertIs<GitHubReadingSyncFailure>(runCatching { sync() }.exceptionOrNull())
        assertSame(original, remote)
        assertEquals(2, local.records.size)
        assertEquals(GitHubReadingRoundResult.COMMITTED, sync())
        assertEquals(2, reads)
        assertEquals(2, writes)
        assertEquals(local.projection(sources), decode(requireNotNull(remote.payload)).projection(sources))
    }

    @Test
    fun cancelledAcknowledgmentKeepsTheLocalMergeAndRereadsAcceptedRemoteWithoutAnotherPut() = runBlocking {
        withTimeout(10_000L) {
            val transactions = Mutex()
            val round = GitHubReadingRound(transactions)
            var local = sample('b', "book-1", false)
            var remote = GitHubReadingDocument(wire(sample('a', "book-2", true)), "1".repeat(40))
            var reads = 0
            var writes = 0
            val accepted = CompletableDeferred<Unit>()
            val receipt = CompletableDeferred<Unit>()

            suspend fun sync() = round.synchronize(
                read = { reads++; remote },
                prepare = { document ->
                    local = local.merge(decode(requireNotNull(document.payload)), sources)
                    GitHubReadingPlan(wire(local)) { true }
                },
                write = { payload, original, allowed ->
                    assertSame(remote, original)
                    assertTrue(allowed())
                    assertEquals(1, ++writes, "Retry must not write an already accepted identical snapshot")
                    // Fake remote accepts the change, but the client has no receipt yet.
                    remote = GitHubReadingDocument(payload, "2".repeat(40))
                    accepted.complete(Unit)
                    receipt.await()
                },
            )
            val first = launch(start = CoroutineStart.UNDISPATCHED) { sync() }
            try {
                accepted.await()
                // Other local/LAN operations must not be held by the canceled cloud wait.
                withTimeout(2_000L) { transactions.withLock { assertEquals(2, local.records.size) } }
                assertFalse(receipt.isCompleted)
                first.cancelAndJoin()
                assertTrue(first.isCancelled)
                assertEquals(2, local.records.size)
                assertEquals(wire(local), remote.payload)
                // A new manual round rereads and compares the accepted snapshot, rather
                // than automatically retrying PUT against the old SHA.
                assertEquals(GitHubReadingRoundResult.ALIGNED, sync())
                assertEquals(2, reads)
                assertEquals(1, writes)
                assertEquals(local.projection(sources), decode(requireNotNull(remote.payload)).projection(sources))
            } finally {
                receipt.complete(Unit)
                first.cancelAndJoin()
            }
        }
    }

    @Test
    fun scopeChangeWhileRepositoryValidationWaitsPreventsPut() = runBlocking {
        withTimeout(10_000L) {
            val lock = Mutex()
            val round = GitHubReadingRound(lock)
            var scope = 0
            var localCommit = false
            var puts = 0
            val validating = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val result = async(start = CoroutineStart.UNDISPATCHED) {
                runCatching {
                    round.synchronize(
                        read = { GitHubReadingDocument(null, null) },
                        prepare = {
                            val ticket = scope
                            localCommit = true
                            GitHubReadingPlan("snapshot") { scope == ticket }
                        },
                        write = { _, _, allowed ->
                            // Fake the production session's last scope check after suspended
                            // repository validation, immediately before the PUT.
                            validating.complete(Unit)
                            release.await()
                            if (!allowed()) throw GitHubReadingSyncFailure("scope changed")
                            puts++
                        },
                    )
                }
            }
            try {
                validating.await()
                lock.withLock { scope++ }
            } finally { release.complete(Unit) }
            assertIs<GitHubReadingSyncFailure>(result.await().exceptionOrNull())
            assertTrue(localCommit)
            assertEquals(0, puts)
        }
    }

    @Test
    fun acceptedOldScopePutIsNotPresentedAsCurrentScopeSuccess() = runBlocking {
        withTimeout(10_000L) {
            val lock = Mutex()
            val round = GitHubReadingRound(lock)
            var scope = 0
            val dispatched = CompletableDeferred<Unit>()
            val accepted = CompletableDeferred<Unit>()
            val result = async(start = CoroutineStart.UNDISPATCHED) {
                round.synchronize(
                    read = { GitHubReadingDocument(null, null) },
                    prepare = {
                        val ticket = scope
                        GitHubReadingPlan("snapshot") { scope == ticket }
                    },
                    write = { _, _, allowed ->
                        assertTrue(allowed())
                        dispatched.complete(Unit)
                        // Scope can change while an already dispatched PUT awaits confirmation.
                        accepted.await()
                    },
                )
            }
            try {
                dispatched.await()
                lock.withLock { scope++ }
            } finally { accepted.complete(Unit) }
            assertEquals(GitHubReadingRoundResult.COMMITTED_PREVIOUS_SCOPE, result.await())
        }
    }

    @Test
    fun concurrentGitHubRoundsReadInOrderAndSkipUnchangedWrite() = runBlocking {
        withTimeout(10_000L) {
            val round = GitHubReadingRound(Mutex())
            var reads = 0
            var writes = 0
            var remote = GitHubReadingDocument(null, null)
            val started = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()

            suspend fun sync() = round.synchronize(
                read = { reads++; remote },
                prepare = { GitHubReadingPlan("snapshot") { true } },
                write = { payload, expected, _ ->
                    assertSame(remote, expected)
                    started.complete(Unit)
                    finish.await()
                    writes++
                    remote = GitHubReadingDocument(payload, "1".repeat(40))
                },
            )
            val first = async(start = CoroutineStart.UNDISPATCHED) { sync() }
            started.await()
            val second = async(start = CoroutineStart.UNDISPATCHED) { sync() }
            try { assertEquals(1, reads) } finally { finish.complete(Unit) }
            assertEquals(GitHubReadingRoundResult.COMMITTED, first.await())
            assertEquals(GitHubReadingRoundResult.ALIGNED, second.await())
            assertEquals(2, reads)
            assertEquals(1, writes)
        }
    }

    @Test
    fun receiptHistoryDistinguishesVerifiedOutcomesFromFailureAndCancellation() = runBlocking {
        withTimeout(10_000L) {
            var clock = 100L
            val history = GitHubReadingHistoryTracker { ++clock }
            val round = GitHubReadingRound(Mutex())
            var remote = GitHubReadingDocument("initial", "1".repeat(40))
            var wanted = "initial"
            var allowed = true
            var changeScope = false
            var failed = false
            var suspendRead = false
            val waiting = CompletableDeferred<Unit>()
            suspend fun sync() = history.record {
                round.synchronize(
                    read = {
                        if (failed) throw GitHubReadingSyncFailure("fixture read failure")
                        if (suspendRead) { waiting.complete(Unit); awaitCancellation() }
                        remote
                    },
                    prepare = { GitHubReadingPlan(wanted) { allowed } },
                    write = { payload, expected, scopeAllowed ->
                        assertSame(remote, expected)
                        assertTrue(scopeAllowed())
                        remote = GitHubReadingDocument(payload, "2".repeat(40))
                        if (changeScope) allowed = false
                    },
                )
            }

            assertEquals(GitHubReadingRoundResult.ALIGNED, sync())
            val aligned = history.state.value.lastConfirmed
            assertEquals(GitHubReadingAttemptStatus.ALIGNED, aligned?.status)
            assertEquals(102L, aligned?.at)
            wanted = "new"
            assertEquals(GitHubReadingRoundResult.COMMITTED, sync())
            assertEquals(GitHubReadingAttemptStatus.COMMITTED, history.state.value.lastConfirmed?.status)

            wanted = "old-scope"
            changeScope = true
            assertEquals(GitHubReadingRoundResult.COMMITTED_PREVIOUS_SCOPE, sync())
            val prior = history.state.value.lastConfirmed
            assertEquals(GitHubReadingAttemptStatus.PREVIOUS_SCOPE, prior?.status)
            assertEquals(106L, prior?.at)

            failed = true
            assertIs<GitHubReadingSyncFailure>(runCatching { sync() }.exceptionOrNull())
            assertEquals(GitHubReadingAttemptStatus.UNCONFIRMED, history.state.value.latest?.status)
            assertEquals(prior, history.state.value.lastConfirmed)

            failed = false
            suspendRead = true
            val cancelled = launch(start = CoroutineStart.UNDISPATCHED) { sync() }
            waiting.await()
            assertEquals(GitHubReadingAttemptStatus.RUNNING, history.state.value.latest?.status)
            cancelled.cancelAndJoin()
            assertTrue(cancelled.isCancelled)
            assertEquals(GitHubReadingAttemptStatus.UNCONFIRMED, history.state.value.latest?.status)
            assertEquals(prior, history.state.value.lastConfirmed)
        }
    }

    @Test
    fun olderCancelledRoundCannotReplaceTheNewerAttemptHistory() = runBlocking {
        withTimeout(10_000L) {
            var clock = 100L
            val history = GitHubReadingHistoryTracker { ++clock }
            val round = GitHubReadingRound(Mutex())
            val firstEntered = CompletableDeferred<Unit>()
            val secondEntered = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val first = launch(start = CoroutineStart.UNDISPATCHED) {
                history.record {
                    round.synchronize(
                        read = { firstEntered.complete(Unit); awaitCancellation() },
                        prepare = { error("Canceled read cannot prepare") },
                        write = { _, _, _ -> error("Canceled read cannot write") },
                    )
                }
            }
            firstEntered.await()
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                history.record {
                    round.synchronize(
                        read = {
                            secondEntered.complete(Unit)
                            finish.await()
                            GitHubReadingDocument("snapshot", "3".repeat(40))
                        },
                        prepare = { GitHubReadingPlan("snapshot") { true } },
                        write = { _, _, _ -> error("Aligned snapshot cannot write") },
                    )
                }
            }
            try {
                val latest = history.state.value.latest
                assertEquals(2L, latest?.id)
                assertEquals(GitHubReadingAttemptStatus.RUNNING, latest?.status)
                first.cancelAndJoin()
                secondEntered.await()
                assertEquals(latest, history.state.value.latest)
                finish.complete(Unit)
                assertEquals(GitHubReadingRoundResult.ALIGNED, second.await())
                assertEquals(2L, history.state.value.lastConfirmed?.id)
                assertEquals(GitHubReadingAttemptStatus.ALIGNED, history.state.value.latest?.status)
            } finally {
                finish.complete(Unit)
                first.cancelAndJoin()
            }
        }
    }
}
