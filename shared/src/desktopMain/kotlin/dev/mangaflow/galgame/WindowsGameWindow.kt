package dev.mangaflow.galgame

import androidx.compose.ui.unit.IntRect
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.POINT
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window
import kotlin.math.roundToInt

private const val STYLE = -16
private const val EXTENDED_STYLE = -20
private const val OWNER = -8
private const val CHILD = 0x40000000
private const val POPUP = Int.MIN_VALUE
private const val CAPTION = 0x00c00000
private const val RESIZE_FRAME = 0x00040000
private const val WINDOW_BUTTONS = 0x000b0000
private const val TOOL_WINDOW = 0x00000080
private const val APP_WINDOW = 0x00040000
private const val TOPMOST = 0x00000008
private const val NO_ACTIVATE = 0x08000000
private const val NO_FOCUS = 0x0010
private const val FRAME_CHANGED = 0x0020
private const val NO_OWNER_ZORDER = 0x0200
private const val NO_ZORDER = 0x0004
private const val ASYNC = 0x4000

private interface GameWindowApi : StdCallLibrary {
    fun GetWindowThreadProcessId(window: HWND, pid: IntByReference): Int
    fun GetWindowLongW(window: HWND, key: Int): Int
    fun SetWindowLongW(window: HWND, key: Int, style: Int): Int
    fun SetWindowLongPtrW(window: HWND, key: Int, value: Pointer?): Pointer?
    fun GetParent(window: HWND): HWND?
    fun SetParent(window: HWND, parent: HWND?): HWND?
    fun ClientToScreen(window: HWND, point: POINT): Boolean
    fun GetClientRect(window: HWND, rect: RECT): Boolean
    fun GetWindowRect(window: HWND, rect: RECT): Boolean
    fun IsHungAppWindow(window: HWND): Boolean
    fun IsWindowEnabled(window: HWND): Boolean
    fun IsWindowVisible(window: HWND): Boolean
    fun IsIconic(window: HWND): Boolean
    fun IsZoomed(window: HWND): Boolean
    fun GetWindowDpiAwarenessContext(window: HWND): Pointer?
    fun AreDpiAwarenessContextsEqual(first: Pointer, second: Pointer): Boolean
    fun GetClassNameW(window: HWND, name: CharArray, size: Int): Int
    fun SetWindowPos(window: HWND, after: HWND?, x: Int, y: Int, width: Int, height: Int, flags: Int): Boolean
}

private val api by lazy { Native.load("user32", GameWindowApi::class.java) }

private fun HWND.belongsTo(process: Process): Boolean {
    if (!process.isAlive) return false
    val pid = IntByReference()
    return api.GetWindowThreadProcessId(this, pid) != 0 && pid.value.toUInt().toLong() == process.pid()
}

private fun HWND.client(): RECT? = RECT().takeIf { api.GetClientRect(this, it) && it.right > 0 && it.bottom > 0 }

/** Never attach by title or executable name. The Process is the exact EXE launch receipt. */
internal fun findGameWindow(process: Process): HWND? {
    val native = api
    var largest: HWND? = null
    var best = 0L
    User32.INSTANCE.EnumWindows({ handle, _ ->
        if (handle.belongsTo(process) && native.IsWindowVisible(handle) && native.IsWindowEnabled(handle) &&
            native.GetParent(handle) == null && !native.IsIconic(handle) && !native.IsZoomed(handle) &&
            native.GetWindowLongW(handle, EXTENDED_STYLE) and (TOOL_WINDOW or TOPMOST or NO_ACTIVATE) == 0 &&
            native.GetWindowLongW(handle, STYLE) and CHILD == 0 && !native.IsHungAppWindow(handle)) {
            val client = handle.client()
            if (client != null && client.right >= 240 && client.bottom >= 135) {
                val area = client.right.toLong() * client.bottom
                if (area > best) {
                    val name = CharArray(128)
                    val length = native.GetClassNameW(handle, name, name.size)
                    if (length > 0 && String(name, 0, length) != "#32770") {
                        largest = handle
                        best = area
                    }
                }
            }
        }
        true
    }, null)
    return largest
}

/** Match the game's client aspect, leaving scaling and input to the engine. Layered
 * windows and mixed-DPI processes use an owned, borderless viewport instead of
 * SetParent, which can reset the game's DPI mode. No frame copying or input relay. */
internal class WindowsGameWindow(
    private val process: Process, private val game: HWND, private val owner: Window,
) {
    private val host = HWND(Native.getWindowPointer(owner))
    private val style = api.GetWindowLongW(game, STYLE)
    private val extended = api.GetWindowLongW(game, EXTENDED_STYLE)
    private val original = RECT().also { check(api.GetWindowRect(game, it)) }
    private val client = checkNotNull(game.client())
    private val child = owner.background.alpha == 255 && run {
        val source = api.GetWindowDpiAwarenessContext(game)
        val destination = api.GetWindowDpiAwarenessContext(host)
        source != null && destination != null && api.AreDpiAwarenessContextsEqual(source, destination)
    }
    private var changed = false
    private var last: IntRect? = null
    private var unsettled = 0

    fun attach(bounds: IntRect) {
        check(game.belongsTo(process) && api.GetParent(game) == null && !api.IsHungAppWindow(game))
        check(style and CHILD == 0 && api.IsWindowVisible(game) && !api.IsIconic(game) && !api.IsZoomed(game))
        // Exclusive full-screen games retain their own presentation and display mode.
        val screen = owner.graphicsConfiguration.bounds
        val scale = owner.graphicsConfiguration.defaultTransform
        check(style and CAPTION != 0 || client.right < screen.width * scale.scaleX ||
            client.bottom < screen.height * scale.scaleY)
        changed = true
        try {
            val borderless = style and (CAPTION or RESIZE_FRAME or WINDOW_BUTTONS or POPUP).inv()
            val target = borderless or (if (child) CHILD else POPUP)
            api.SetWindowLongW(game, STYLE, target)
            check(api.GetWindowLongW(game, STYLE) == target)
            api.SetWindowLongW(game, EXTENDED_STYLE, extended and APP_WINDOW.inv())
            if (child) api.SetParent(game, host) else api.SetWindowLongPtrW(game, OWNER, host.pointer)
            check(api.GetParent(game) == host)
            place(bounds)
        } catch (failure: Throwable) {
            release()
            throw failure
        }
    }

    private fun stillOwned(): Boolean = changed && game.belongsTo(process) && api.GetParent(game) == host

    fun replaced(): Boolean {
        if (!stillOwned()) return true
        if (api.IsIconic(host) || !owner.isShowing || !api.IsWindowEnabled(game)) return false
        // A splash screen can be hidden, rather than destroyed, when the engine takes over.
        return !api.IsWindowVisible(game) || game.client() == null
    }

    /** Verify the asynchronous move on the next observation. A game may reject the
     * requested viewport or change its own resolution even without an owner resize. */
    fun place(bounds: IntRect): Boolean {
        if (!owner.isShowing || api.IsIconic(host) || !api.IsWindowEnabled(game)) return last != null
        check(stillOwned())
        val factor = minOf(bounds.width.toDouble() / client.right, bounds.height.toDouble() / client.bottom)
        val width = (factor * client.right).roundToInt().coerceAtLeast(1)
        val height = (factor * client.bottom).roundToInt().coerceAtLeast(1)
        val x = bounds.left + (bounds.width - width) / 2
        val y = bounds.top + (bounds.height - height) / 2
        val point = POINT(x, y)
        check(api.ClientToScreen(host, point))
        val target = IntRect(point.x, point.y, point.x + width, point.y + height)
        if (last != null) {
            val current = RECT()
            check(api.GetWindowRect(game, current))
            fun close(a: Int, b: Int) = kotlin.math.abs(a - b) <= 2
            if (close(current.left, target.left) && close(current.top, target.top) &&
                close(current.right, target.right) && close(current.bottom, target.bottom)) {
                last = target
                unsettled = 0
                return true
            }
        }
        if (target != last) unsettled = 0
        check(++unsettled <= 12)
        val placement = if (last == null) FRAME_CHANGED else NO_ZORDER
        check(api.SetWindowPos(game, null, if (child) x else point.x, if (child) y else point.y, width, height,
            NO_FOCUS or NO_OWNER_ZORDER or ASYNC or placement))
        last = target
        return false
    }

    fun release(): Boolean {
        if (!changed || !game.belongsTo(process)) return true
        val parent = api.GetParent(game)
        if (parent != null && parent != host) return true
        val hidden = !api.IsWindowVisible(game) && !api.IsIconic(host) && owner.isShowing
        if (parent == host) {
            if (child) api.SetParent(game, null) else api.SetWindowLongPtrW(game, OWNER, null)
            if (stillOwned()) return false
        }
        if (!game.belongsTo(process)) return true
        val restored = if (hidden) style and 0x10000000.inv() else style
        api.SetWindowLongW(game, STYLE, restored)
        api.SetWindowLongW(game, EXTENDED_STYLE, extended)
        val mask = CHILD or POPUP or CAPTION
        if (!game.belongsTo(process)) return true
        if ((api.GetWindowLongW(game, STYLE) and mask) != (restored and mask)) return false
        if (!api.SetWindowPos(game, null, original.left, original.top, original.right - original.left,
                original.bottom - original.top, NO_FOCUS or NO_OWNER_ZORDER or FRAME_CHANGED or ASYNC))
            return !game.belongsTo(process)
        changed = false
        return true
    }
}
