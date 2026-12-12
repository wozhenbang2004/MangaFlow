package dev.mangaflow.galgame

import androidx.compose.ui.unit.IntRect
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinUser.MSG
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread

private const val CHILD_PORT = 0x40000000 or 0x02000000 or 0x04000000 or 4 // CLIPCHILDREN, CLIPSIBLINGS, BLACKRECT
private const val POSITION = 0x8000 + 71
private const val RETIRE = POSITION + 1
private const val NO_ACTIVATION = 0x0010 or 0x0200

private interface PortApi : StdCallLibrary {
    fun GetWindowDpiAwarenessContext(window: HWND): Pointer?
    fun SetThreadDpiAwarenessContext(context: Pointer): Pointer?
    fun SetThreadDpiHostingBehavior(behavior: Int): Int
    fun GetWindowDpiHostingBehavior(window: HWND): Int
    fun PostMessageW(window: HWND, message: Int, w: Pointer?, l: Pointer?): Boolean
}

private val ports by lazy { Native.load("user32", PortApi::class.java) }

/** A real sibling of the Skia canvas. This thread owns the HWND for its lifetime.
 * UI events publish client rectangles only. There is no screen-coordinate follower. */
internal class WindowsGamePort private constructor(
    val handle: HWND, val mixedDpi: Boolean,
) {
    @Volatile private var requested: IntRect? = null
    @Volatile private var retired = false
    @Volatile var visibleAt: IntRect? = null
        private set

    @Synchronized
    fun present(bounds: IntRect?) {
        if (retired || (bounds == requested && visibleAt == bounds)) return
        requested = bounds
        ports.PostMessageW(handle, POSITION, null, null)
    }

    // Only after the game was detached or its process exited.
    @Synchronized
    fun retire() {
        if (retired) return
        retired = true
        requested = null
        ports.PostMessageW(handle, RETIRE, null, null)
    }

    private fun pump() {
        val native = User32.INSTANCE
        val msg = MSG()
        while (native.GetMessage(msg, null, 0, 0) > 0) {
            when {
                msg.hWnd == handle && msg.message == RETIRE && retired -> break
                msg.hWnd == handle && msg.message == POSITION -> {
                    val rect = requested
                    if (rect == null) {
                        native.ShowWindow(handle, 0)
                        visibleAt = null
                    } else if (rect != visibleAt && native.SetWindowPos(handle, null, rect.left, rect.top,
                            rect.width, rect.height, NO_ACTIVATION or 0x0040)) {
                        visibleAt = rect
                    }
                }
                else -> {
                    native.TranslateMessage(msg)
                    native.DispatchMessage(msg)
                }
            }
        }
        native.DestroyWindow(handle)
    }

    companion object {
        // Unity may allocate its first render textures against the hidden parent
        // before Compose has measured the stage. A 1px parent yields zero-sized mip levels.
        const val INITIAL_WIDTH = 1280
        const val INITIAL_HEIGHT = 720

        fun create(owner: Window): WindowsGamePort {
            val parent = HWND(Native.getWindowPointer(owner))
            val started = CompletableFuture<WindowsGamePort>()
            thread(name = "Kayo Windows game viewport", isDaemon = true) {
                try {
                    // Limit DPI hosting behavior to our own HWND, never change the AWT thread.
                    ports.GetWindowDpiAwarenessContext(parent)?.let { ports.SetThreadDpiAwarenessContext(it) }
                    val previous = try { ports.SetThreadDpiHostingBehavior(1) } catch (_: UnsatisfiedLinkError) { -1 }
                    val handle = try {
                        checkNotNull(User32.INSTANCE.CreateWindowEx(0, "STATIC", null, CHILD_PORT,
                            0, 0, INITIAL_WIDTH, INITIAL_HEIGHT, parent, null, null, null))
                    } finally {
                        if (previous >= 0) ports.SetThreadDpiHostingBehavior(previous)
                    }
                    val port = WindowsGamePort(handle, previous >= 0 && ports.GetWindowDpiHostingBehavior(handle) == 1)
                    started.complete(port)
                    port.pump()
                } catch (failure: Throwable) {
                    started.completeExceptionally(failure)
                }
            }
            return started.get()
        }
    }
}
