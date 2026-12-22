package dev.mangaflow.anime.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.DWORD
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.POINT
import com.sun.jna.platform.win32.WinUser.*
import com.sun.jna.win32.StdCallLibrary
import java.awt.EventQueue
import java.awt.Window
import javax.swing.Timer
import kotlin.coroutines.CoroutineContext
import kotlin.math.roundToInt
import org.openani.mediamp.InternalMediampApi
import org.openani.mediamp.mpv.JvmMpvMediampPlayer
import org.openani.mediamp.mpv.MPVHandle

val LocalWindowsVideoOwner = staticCompositionLocalOf<Window?> { null }

private interface VideoWindowApi : StdCallLibrary {
    fun ClientToScreen(window: HWND, point: POINT): Boolean
    fun IsIconic(window: HWND): Boolean
}

/** The Win32 video destination survives Compose surface changes within one playback session. */
internal class WindowsVulkanVideoSurface private constructor(
    private val parking: HWND,
    private val destination: HWND,
    private val onFailure: (WindowsVulkanVideoSurface) -> Unit,
    private val expectsVideo: () -> Boolean,
) {
    private val user32 = User32.INSTANCE
    private var underlay: Underlay? = null
    private val followOwner = Timer(80) { positionUnderlay() }
    private var retired = false
    val hostHwnd: Long = Pointer.nativeValue(destination.pointer)
    val windowId: String = hostHwnd.toUInt().toString()

    // The existing placement callback observes mpv's child. JFR reads the last placed handle
    // on the same EDT; no window enumeration or extra native calls on the rendering path.
    val lastPlacedChildHwnd: Long
        get() = underlay?.placedChild?.let { Pointer.nativeValue(it.pointer) } ?: 0L

    @Composable
    fun Display(modifier: Modifier) {
        val owner = LocalWindowsVideoOwner.current
        if (owner != null && owner.background.alpha < 255) {
            Underlay(owner, modifier)
        } else {
            DisposableEffect(this, owner) {
                EventQueue.invokeLater { if (!retired) onFailure(this@WindowsVulkanVideoSurface) }
                onDispose {}
            }
            Box(modifier)
        }
    }

    @Composable
    private fun Underlay(owner: Window, modifier: Modifier) {
        val binding = remember(this, owner) { Underlay(owner) }
        DisposableEffect(binding) {
            if (!retired) {
                underlay?.let(::hide)
                underlay = binding
                followOwner.start()
            }
            onDispose {
                if (underlay === binding) clearUnderlay()
            }
        }
        Box(modifier.onGloballyPositioned {
            val bounds = it.boundsInWindow()
            if (binding.bounds.size != bounds.size) binding.ready.value = false
            binding.bounds = bounds
        }.drawWithContent {
            if (binding.ready.value) {
                // Keep pointer input with the Compose window above the video.
                drawRect(Color.Transparent, blendMode = BlendMode.Clear)
                drawRect(Color.Black.copy(alpha = 1f / 255f))
            }
            drawContent()
        })
    }

    private class Underlay(val owner: Window) {
        var bounds = Rect.Zero
        var placed: Placement? = null
        var placedChild: HWND? = null
        val ready = mutableStateOf(false)
        var placementFailures = 0
        var missingChildSince: Long? = null
    }

    private data class Placement(val x: Int, val y: Int, val width: Int, val height: Int)

    private fun positionUnderlay() {
        val binding = underlay ?: return
        val owner = binding.owner
        if (retired || !owner.isShowing || binding.bounds.isEmpty) {
            binding.missingChildSince = null
            hide(binding)
            return
        }
        val parent = HWND(Native.getWindowPointer(owner))
        if (windowApi.IsIconic(parent)) {
            binding.missingChildSince = null
            hide(binding)
            return
        }
        val child = user32.GetWindow(destination, firstChild)
        if (child == null) {
            hide(binding)
            if (!expectsVideo()) {
                binding.missingChildSince = null
                return
            }
            // The decoder can continue to play audio after native video output creation fails.
            val now = System.nanoTime()
            val since = binding.missingChildSince ?: now.also { binding.missingChildSince = it }
            if (now - since >= 3_000_000_000L) {
                clearUnderlay()
                onFailure(this)
            }
            return
        }
        binding.missingChildSince = null
        val point = POINT(binding.bounds.left.roundToInt(), binding.bounds.top.roundToInt())
        if (!windowApi.ClientToScreen(parent, point)) {
            placementFailed(binding)
            return
        }
        val next = Placement(point.x, point.y, binding.bounds.width.roundToInt().coerceAtLeast(1),
            binding.bounds.height.roundToInt().coerceAtLeast(1))
        val sameSize = binding.placed?.let { it.width == next.width && it.height == next.height } == true
        if (!sameSize && !user32.SetWindowPos(destination, null, 0, 0, next.width, next.height,
                SWP_NOACTIVATE or SWP_NOZORDER or SWP_SHOWWINDOW)) {
            placementFailed(binding)
            return
        }
        val behindOwner = user32.GetWindow(parent, DWORD(GW_HWNDNEXT.toLong())) == parking
        if ((binding.placed != next || !behindOwner) &&
            !user32.SetWindowPos(parking, parent, next.x, next.y, next.width, next.height,
                SWP_NOACTIVATE or SWP_NOOWNERZORDER or SWP_SHOWWINDOW)) {
            placementFailed(binding)
            return
        }
        binding.placed = next
        binding.placedChild = child
        binding.ready.value = true
        binding.placementFailures = 0
    }

    private fun clearUnderlay() {
        underlay?.let(::hide)
        underlay = null
        followOwner.stop()
    }

    private fun hide(binding: Underlay) {
        binding.ready.value = false
        if (binding.placed != null) user32.ShowWindow(parking, SW_HIDE)
        binding.placed = null
        binding.placedChild = null
    }

    private fun placementFailed(binding: Underlay) {
        hide(binding)
        if (++binding.placementFailures >= 5) {
            clearUnderlay()
            onFailure(this)
        }
    }

    fun retire(mpvClosed: () -> Boolean = { true }) {
        if (retired) return
        retired = true
        clearUnderlay()
        // MediaMP destroys libmpv asynchronously. Keep its parent alive until the
        // handle closes and the mpv render window is gone.
        Timer(100, null).apply {
            var attempts = 0
            addActionListener {
                if (mpvClosed() && user32.GetWindow(destination, firstChild) == null) {
                    stop()
                    user32.DestroyWindow(parking)
                } else if (++attempts >= 100) stop()
            }
            start()
        }
    }

    companion object {
        private val windowApi by lazy { Native.load("user32", VideoWindowApi::class.java) }
        private val firstChild = DWORD(GW_CHILD.toLong())

        fun create(
            onFailure: (WindowsVulkanVideoSurface) -> Unit,
            expectsVideo: () -> Boolean,
        ): WindowsVulkanVideoSurface? {
            check(EventQueue.isDispatchThread())
            val user32 = User32.INSTANCE
            val parking = user32.CreateWindowEx(0x00000080 or 0x08000000, // WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE
                "STATIC", null, WS_POPUP or WS_CLIPCHILDREN, 0, 0, 1, 1, null, null, null, null) ?: return null
            val destination = user32.CreateWindowEx(0, "STATIC", null,
                WS_CHILD or WS_VISIBLE or WS_CLIPCHILDREN, 0, 0, 1, 1, parking, null, null, null)
            if (destination == null) {
                user32.DestroyWindow(parking)
                return null
            }
            return WindowsVulkanVideoSurface(parking, destination, onFailure, expectsVideo)
        }
    }
}

/** Uses MediaMP's session and transport with mpv's own Vulkan presentation window. */
@OptIn(InternalMediampApi::class)
internal class WindowsVulkanMpvPlayer(
    context: Any,
    parent: CoroutineContext,
    val surface: WindowsVulkanVideoSurface,
    configure: (MPVHandle) -> Unit,
) : JvmMpvMediampPlayer(context, parent, configureOptions = { handle ->
    configure(handle)
    check(handle.option("wid", surface.windowId))
    check(handle.option("vo", "gpu-next"))
    check(handle.option("gpu-api", "vulkan"))
    check(handle.option("gpu-context", "winvk"))
    check(handle.option("hwdec", "nvdec"))
    handle.option("video-sync", "audio")
    handle.option("osc", "no")
    handle.option("input-vo-keyboard", "no")
    handle.option("input-cursor", "no")
    handle.option("window-dragging", "no")
    System.getenv("MANGAFLOW_NATIVE_VIDEO_LOG")?.takeIf(String::isNotBlank)?.let {
        handle.option("log-file", it)
    }
}) {
    override fun nativeTeardownStarting() {
        val native = impl as MPVHandle
        EventQueue.invokeLater { surface.retire { nativeHandleClosed(native) } }
    }

    @Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
    private fun nativeHandleClosed(native: MPVHandle): Boolean = runCatching { native.ptr }.isFailure
}
