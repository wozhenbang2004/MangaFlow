package dev.mangaflow.galgame

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.ptr.IntByReference
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Disposable windows only: tests the actual native WM_CLOSE path, never a real game. */
class GalWindowsCloseSmokeTest {
    private data class Probe(val process: Process, val ready: File, val closed: File, val log: File)

    private fun start(dir: File, source: File, id: String): Probe {
        val ready = dir.resolve("$id.ready")
        val closed = dir.resolve("$id.closed")
        val log = dir.resolve("$id.log")
        val java = File(System.getProperty("java.home"), "bin/java.exe")
        val child = ProcessBuilder(java.absolutePath, source.absolutePath,
            ready.absolutePath, closed.absolutePath)
            .redirectErrorStream(true).redirectOutput(log).start()
        return Probe(child, ready, closed, log)
    }

    // Independently observe the OS window/PID. No production close lookup is used to decide
    // whether this CI session has an accessible desktop.
    private fun rawWindow(probe: Probe): HWND? {
        var found: HWND? = null
        User32.INSTANCE.EnumWindows({ handle, _ ->
            val pid = IntByReference()
            User32.INSTANCE.GetWindowThreadProcessId(handle, pid)
            if (pid.value.toUInt().toLong() == probe.process.pid() &&
                User32.INSTANCE.IsWindowVisible(handle)) {
                val text = CharArray(256)
                val length = User32.INSTANCE.GetWindowText(handle, text, text.size)
                if (length > 0 && String(text, 0, length) == "Kayo WM_CLOSE probe") found = handle
            }
            found == null
        }, null)
        return found
    }

    private fun waitForNativeWindow(probe: Probe): HWND? {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (System.nanoTime() < deadline && probe.process.isAlive) {
            if (probe.ready.isFile) rawWindow(probe)?.let { return it }
            Thread.sleep(100)
        }
        return null
    }

    private fun sameWindow(left: HWND, right: HWND): Boolean =
        Pointer.nativeValue(left.pointer) == Pointer.nativeValue(right.pointer)

    @Test
    fun windowsCloseOnlyTheExactOwnedProcessAndObserveNormalExit() {
        if (!System.getProperty("os.name", "").startsWith("Windows", ignoreCase = true)) {
            println("WM_CLOSE_SMOKE_UNVERIFIED: not Windows")
            return
        }
        val dir = Files.createTempDirectory("kayo-wmclose").toFile()
        val source = dir.resolve("KayoCloseWindowProbe.java")
        source.writeText("""
            import java.awt.*;
            import java.awt.event.*;
            import java.nio.file.*;
            import javax.swing.*;
            class KayoCloseWindowProbe {
                public static void main(String[] args) throws Exception {
                    if (GraphicsEnvironment.isHeadless()) {
                        System.out.println("HEADLESS");
                        return;
                    }
                    Path ready = Path.of(args[0]), closed = Path.of(args[1]);
                    EventQueue.invokeAndWait(() -> {
                        JFrame frame = new JFrame("Kayo WM_CLOSE probe");
                        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
                        frame.addWindowListener(new WindowAdapter() {
                            public void windowClosing(WindowEvent e) {
                                try { Files.writeString(closed, "WindowClosing"); }
                                catch (Exception failure) { throw new RuntimeException(failure); }
                                frame.dispose();
                                System.exit(0);
                            }
                        });
                        frame.setSize(340, 240);
                        frame.setVisible(true);
                        try { Files.writeString(ready, "READY"); }
                        catch (Exception failure) { throw new RuntimeException(failure); }
                    });
                }
            }
        """.trimIndent())
        val children = mutableListOf<Probe>()
        try {
            val target = start(dir, source, "target").also { children.add(it) }
            val other = start(dir, source, "other").also { children.add(it) }
            val targetRaw = waitForNativeWindow(target)
            val otherRaw = waitForNativeWindow(other)
            if (targetRaw == null || otherRaw == null) {
                // A headless/non-interactive Windows runner cannot establish the native path.
                // An unexpected child failure is still a failure, not a skipped test.
                for (probe in children) {
                    val output = probe.log.takeIf { it.isFile }?.readText().orEmpty()
                    if (!probe.ready.isFile && !probe.process.isAlive) {
                        assertTrue(listOf("HEADLESS", "HeadlessException", "AWTError", "Win32GraphicsEnvironment")
                            .any { it in output }, "Unexpected disposable JVM failure: " + output.take(500))
                    }
                }
                println("WM_CLOSE_SMOKE_UNVERIFIED: accessible OS windows not observed; " +
                    "targetReady=${target.ready.isFile}, otherReady=${other.ready.isFile}")
                return
            }
            val targetOwned = assertNotNull(findGameCloseWindow(target.process))
            val otherOwned = assertNotNull(findGameCloseWindow(other.process))
            assertTrue(sameWindow(targetOwned, targetRaw))
            assertTrue(sameWindow(otherOwned, otherRaw))
            assertFalse(sameWindow(targetOwned, otherOwned))
            assertFalse(requestGameWindowClose(target.process, otherOwned))
            assertFalse(requestGameWindowClose(other.process, targetOwned))
            assertTrue(target.process.isAlive && other.process.isAlive)

            assertTrue(requestGameWindowClose(target.process, targetOwned))
            assertTrue(target.process.waitFor(10, TimeUnit.SECONDS))
            assertEquals(0, target.process.exitValue())
            assertEquals("WindowClosing", target.closed.readText())
            assertTrue(other.process.isAlive)
            assertFalse(other.closed.exists())

            assertTrue(requestGameWindowClose(other.process, otherOwned))
            assertTrue(other.process.waitFor(10, TimeUnit.SECONDS))
            assertEquals(0, other.process.exitValue())
            assertEquals("WindowClosing", other.closed.readText())
            println("WM_CLOSE_SMOKE_VERIFIED: exact PID; target and decoy each received their own normal WindowClosing event")
        } finally {
            // The test owns these two disposable JVMs, not an external application.
            for (probe in children) {
                if (probe.process.isAlive) probe.process.destroyForcibly()
                probe.process.waitFor(5, TimeUnit.SECONDS)
            }
            dir.deleteRecursively()
        }
    }
}
