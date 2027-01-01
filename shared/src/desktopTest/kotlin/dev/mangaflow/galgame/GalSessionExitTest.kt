package dev.mangaflow.galgame

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GalSessionExitTest {
    @Test
    fun closeReservationFollowsOneSessionNotTheWorkspace() = runBlocking {
        withTimeout(10_000L) {
            val finish = CompletableDeferred<Boolean>()
            var requests = 0
            val firstSession = GalSessionExit {
                requests++
                finish.await()
            }
            val secondFinish = CompletableDeferred<Boolean>()
            val secondSession = GalSessionExit { secondFinish.await() }
            val first = async(start = CoroutineStart.UNDISPATCHED) { firstSession.request() }
            val second = async(start = CoroutineStart.UNDISPATCHED) { secondSession.request() }
            try {
                assertTrue(firstSession.pending.value)
                assertTrue(secondSession.pending.value)
                // A stale menu click or the resumed stage can refer to the same live session.
                assertEquals(GalSessionExitResult.ALREADY_REQUESTED, firstSession.request())
                assertEquals(1, requests)
                // A late completion from one session cannot clear the other session's gate.
                finish.complete(true)
                assertEquals(GalSessionExitResult.EXITED, first.await())
                assertFalse(firstSession.pending.value)
                assertTrue(secondSession.pending.value)
                secondFinish.complete(true)
                assertEquals(GalSessionExitResult.EXITED, second.await())
                assertFalse(secondSession.pending.value)
            } finally {
                finish.complete(true)
                secondFinish.complete(true)
            }
        }
    }

    @Test
    fun stillRunningOrExceptionRestoresTheSameSessionCloseAction() = runBlocking {
        var attempts = 0
        val session = GalSessionExit {
            when (++attempts) {
                1 -> false
                2 -> throw IllegalStateException("fixture window unavailable")
                else -> true
            }
        }
        assertEquals(GalSessionExitResult.STILL_RUNNING, session.request())
        assertFalse(session.pending.value)
        assertIs<IllegalStateException>(runCatching { session.request() }.exceptionOrNull())
        assertFalse(session.pending.value)
        assertEquals(GalSessionExitResult.EXITED, session.request())
        assertFalse(session.pending.value)
        assertEquals(3, attempts)
    }

    @Test
    fun cancellationDoesNotLeaveAStuckSession() = runBlocking {
        withTimeout(10_000L) {
            val never = CompletableDeferred<Boolean>()
            var attempts = 0
            val session = GalSessionExit { if (++attempts == 1) never.await() else true }
            val old = launch(start = CoroutineStart.UNDISPATCHED) { session.request() }
            assertTrue(session.pending.value)
            old.cancelAndJoin()
            assertFalse(session.pending.value)
            assertEquals(GalSessionExitResult.EXITED, session.request())
            assertEquals(2, attempts)
        }
    }

    @Test
    fun naturalExitOfDisposableProcessClearsPendingWithoutGuessingAWindow() = runBlocking {
        // Only a child process of this test. This is not a native GUI/WM_CLOSE acceptance
        // test and never touches the user's game, saves, or any unrelated process.
        val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
        val command = if (windows) listOf("cmd.exe", "/d", "/c", "set /p KAYO_CLOSE_TEST= & exit /b 0")
            else listOf("sh", "-c", "read KAYO_CLOSE_TEST; exit 0")
        val fixture = ProcessBuilder(command)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            withTimeout(10_000L) {
                val exit = GalSessionExit {
                    withContext(Dispatchers.IO) { fixture.waitFor(5L, TimeUnit.SECONDS) }
                }
                val awaiting = async(start = CoroutineStart.UNDISPATCHED) { exit.request() }
                assertTrue(exit.pending.value)
                assertTrue(fixture.isAlive)
                fixture.outputStream.bufferedWriter().use { it.write("finish"); it.newLine(); it.flush() }
                assertEquals(GalSessionExitResult.EXITED, awaiting.await())
                assertFalse(fixture.isAlive)
                assertFalse(exit.pending.value)
            }
        } finally {
            // Cleanup is restricted to the exact disposable test process.
            runCatching { fixture.outputStream.close() }
            if (fixture.isAlive) fixture.destroy()
        }
    }
}
