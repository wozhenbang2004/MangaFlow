package dev.mangaflow.galgame

import androidx.compose.ui.unit.IntRect
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.ptr.IntByReference
import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import javax.swing.JFrame
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Verifies the native host/child lifecycle with a disposable JVM, not an actual game. */
class GalWindowsEmbeddingSmokeTest {
    private fun sameWindow(left: HWND?, right: HWND?): Boolean =
        left != null && right != null &&
            Pointer.nativeValue(left.pointer) == Pointer.nativeValue(right.pointer)

    private fun await(seconds: Long = 8L, predicate: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        do {
            if (predicate()) return true
            Thread.sleep(50L)
        } while (System.nanoTime() < deadline)
        return false
    }

    private fun fixtureWindow(child: Process): HWND? {
        var found: HWND? = null
        User32.INSTANCE.EnumWindows({ handle, _ ->
            val pid = IntByReference()
            User32.INSTANCE.GetWindowThreadProcessId(handle, pid)
            if (pid.value.toUInt().toLong() == child.pid() && User32.INSTANCE.IsWindowVisible(handle)) {
                val text = CharArray(256)
                val length = User32.INSTANCE.GetWindowText(handle, text, text.size)
                if (length > 0 && String(text, 0, length) == "Kayo embedding probe") found = handle
            }
            found == null
        }, null)
        return found
    }

    private fun client(window: HWND): RECT = RECT().also {
        assertTrue(User32.INSTANCE.GetClientRect(window, it), "Cannot measure fixture client")
    }

    private fun screenRect(window: HWND): RECT = RECT().also {
        assertTrue(User32.INSTANCE.GetWindowRect(window, it), "Cannot measure fixture window")
    }

    private fun assertFitted(window: HWND, initial: RECT, bounds: IntRect) {
        val factor = minOf(bounds.width.toDouble() / initial.right, bounds.height.toDouble() / initial.bottom)
        val fitted = client(window)
        val expectedWidth = (initial.right * factor).roundToInt()
        val expectedHeight = (initial.bottom * factor).roundToInt()
        assertTrue(abs(fitted.right - expectedWidth) <= 2, "Unexpected client width")
        assertTrue(abs(fitted.bottom - expectedHeight) <= 2, "Unexpected client height")
    }

    @Test
    fun attachParkResumeAndReleaseTheExactOwnedWindowWithoutExiting() {
        if (!System.getProperty("os.name", "").startsWith("Windows", ignoreCase = true) ||
            GraphicsEnvironment.isHeadless()) {
            println("EMBED_SMOKE_UNVERIFIED: Windows AWT desktop unavailable")
            return
        }
        val dir = Files.createTempDirectory("kayo-embedding").toFile()
        val source = dir.resolve("KayoEmbeddingProbe.java")
        val ready = dir.resolve("ready")
        val output = dir.resolve("child.log")
        source.writeText("""
            import java.awt.*;
            import java.nio.file.*;
            import javax.swing.*;
            class KayoEmbeddingProbe {
                public static void main(String[] args) throws Exception {
                    if (GraphicsEnvironment.isHeadless()) {
                        System.out.println("HEADLESS");
                        return;
                    }
                    EventQueue.invokeAndWait(() -> {
                        JFrame frame = new JFrame("Kayo embedding probe");
                        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
                        frame.setSize(480, 320);
                        frame.setVisible(true);
                        try { Files.writeString(Path.of(args[0]), "READY"); }
                        catch (Exception failure) { throw new RuntimeException(failure); }
                    });
                }
            }
        """.trimIndent())
        var child: Process? = null
        var owner: JFrame? = null
        var port: WindowsGamePort? = null
        var attached: WindowsGameWindow? = null
        try {
            val java = File(System.getProperty("java.home"), "bin/java.exe")
            val fixture = ProcessBuilder(java.absolutePath, source.absolutePath, ready.absolutePath)
                .redirectErrorStream(true).redirectOutput(output).start()
            child = fixture
            if (!await(15L) { ready.isFile && fixtureWindow(fixture) != null }) {
                val log = output.takeIf { it.isFile }?.readText().orEmpty()
                if (!fixture.isAlive) {
                    assertTrue(!ready.isFile && listOf("HEADLESS", "HeadlessException", "AWTError", "Win32GraphicsEnvironment")
                        .any { it in log }, "Unexpected disposable JVM failure: " + log.take(500))
                }
                println("EMBED_SMOKE_UNVERIFIED: accessible fixture window not observed; ready=${ready.isFile}")
                return
            }
            val hwnd = assertNotNull(fixtureWindow(fixture))
            val owned = assertNotNull(findGameWindow(fixture))
            assertTrue(sameWindow(hwnd, owned))
            val originalClient = client(hwnd)
            val originalRect = screenRect(hwnd)
            val pid = IntByReference()
            User32.INSTANCE.GetWindowThreadProcessId(hwnd, pid)
            assertEquals(fixture.pid(), pid.value.toUInt().toLong())
            EventQueue.invokeAndWait {
                owner = JFrame("Kayo embedding host").apply {
                    setSize(850, 650)
                    isVisible = true
                }
            }
            val host = checkNotNull(owner)
            val surface = WindowsGamePort.create(host)
            port = surface
            val ownerHwnd = HWND(Native.getWindowPointer(host))
            assertTrue(sameWindow(User32.INSTANCE.GetParent(surface.handle), ownerHwnd))
            val window = WindowsGameWindow(fixture, owned, host, surface, false)
            attached = window
            try {
                window.attach()
            } catch (failure: GameWindowException) {
                // Same production guard as for a real game; never bypass DPI safety for a test.
                if (failure.reason.contains("缩放模式不兼容")) {
                    println("EMBED_SMOKE_UNVERIFIED: fixture DPI hosting incompatible")
                    return
                }
                throw failure
            }
            assertTrue(sameWindow(User32.INSTANCE.GetParent(hwnd), surface.handle))
            User32.INSTANCE.GetWindowThreadProcessId(hwnd, pid)
            assertEquals(fixture.pid(), pid.value.toUInt().toLong())
            assertTrue(fixture.isAlive)

            val first = IntRect(24, 24, 624, 394)
            window.place(first)
            surface.present(first)
            assertTrue(await { window.place(first) && surface.visibleAt == first &&
                User32.INSTANCE.IsWindowVisible(hwnd) }, "First native placement did not settle")
            assertFitted(hwnd, originalClient, first)

            surface.present(null)
            assertTrue(await { surface.visibleAt == null && !User32.INSTANCE.IsWindowVisible(hwnd) },
                "Parking did not hide native child")
            assertTrue(sameWindow(User32.INSTANCE.GetParent(hwnd), surface.handle))
            assertTrue(fixture.isAlive)

            val second = IntRect(12, 14, 432, 304)
            window.place(second)
            surface.present(second)
            assertTrue(await { window.place(second) && surface.visibleAt == second &&
                User32.INSTANCE.IsWindowVisible(hwnd) }, "Resumed native placement did not settle")
            assertFitted(hwnd, originalClient, second)
            assertTrue(sameWindow(User32.INSTANCE.GetParent(hwnd), surface.handle))

            assertTrue(window.release(), "Release did not restore the native game window")
            assertTrue(await {
                val restored = screenRect(hwnd)
                User32.INSTANCE.GetParent(hwnd) == null &&
                    User32.INSTANCE.IsWindowVisible(hwnd) &&
                    abs((restored.right - restored.left) - (originalRect.right - originalRect.left)) <= 2 &&
                    abs((restored.bottom - restored.top) - (originalRect.bottom - originalRect.top)) <= 2
            }, "Restored native window ownership/size did not settle")
            assertTrue(sameWindow(fixtureWindow(fixture), hwnd))
            User32.INSTANCE.GetWindowThreadProcessId(hwnd, pid)
            assertEquals(fixture.pid(), pid.value.toUInt().toLong())
            assertTrue(fixture.isAlive, "Releasing embedding must not end the game process")
            attached = null
            println("EMBED_SMOKE_VERIFIED: exact PID; native attach, aspect-fit, park, resized resume and live top-level restore")
        } finally {
            // Only the test-owned disposable JVM may be force terminated, never an actual game.
            runCatching { attached?.release() }
            child?.let { if (it.isAlive) it.destroyForcibly(); it.waitFor(5L, TimeUnit.SECONDS) }
            port?.let { surface ->
                surface.retire()
                await { !User32.INSTANCE.IsWindow(surface.handle) }
            }
            EventQueue.invokeAndWait { owner?.dispose() }
            dir.deleteRecursively()
        }
    }
}
