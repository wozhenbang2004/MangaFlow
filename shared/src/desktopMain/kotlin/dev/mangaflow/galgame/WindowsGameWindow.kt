package dev.mangaflow.galgame

import androidx.compose.ui.unit.IntRect
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.WPARAM
import com.sun.jna.platform.win32.WinDef.LPARAM
import com.sun.jna.platform.win32.WinDef.POINT
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window
import kotlin.math.roundToInt

private const val STYLE = -16
private const val EXTENDED_STYLE = -20
private const val VISIBLE = 0x10000000
private const val USER_DATA = -21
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
    fun PostMessageW(window: HWND, message: Int, wParam: WPARAM, lParam: LPARAM): Boolean
    fun GetWindowLongW(window: HWND, key: Int): Int
    fun SetWindowLongW(window: HWND, key: Int, style: Int): Int
    fun GetWindowLongPtrW(window: HWND, key: Int): Pointer?
    fun GetAncestor(window: HWND, flags: Int): HWND?
    fun MapWindowPoints(from: HWND, to: HWND, point: POINT, count: Int): Int
    fun GetAwarenessFromDpiAwarenessContext(context: Pointer): Int
    fun SetThreadDpiAwarenessContext(context: Pointer): Pointer?
    fun GetParent(window: HWND): HWND?
    fun SetParent(window: HWND, parent: HWND?): HWND?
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

/** Ask only the window owned by this exact launch receipt to close. WM_CLOSE lets the
 * game process its normal save/exit dialog instead of terminating it from the launcher. */
internal fun requestGameWindowClose(process: Process, window: HWND?): Boolean =
    !process.isAlive || window != null && window.belongsTo(process) &&
        api.PostMessageW(window, 0x0010, WPARAM(0L), LPARAM(0L))

private fun HWND.client(): RECT? = RECT().takeIf { api.GetClientRect(this, it) && it.right > 0 && it.bottom > 0 }

/** Some player versions adopt the supplied parent on their own. Do not leave a live
 * child out of the detach/close transaction simply because EnumWindows cannot see it. */
internal fun findUnityChild(process: Process, port: WindowsGamePort): HWND? {
    var result: HWND? = null
    User32.INSTANCE.EnumChildWindows(port.handle, { handle, _ ->
        if (handle.belongsTo(process) && api.GetAncestor(handle, 1) == port.handle) {
            val name = CharArray(128)
            if (String(name, 0, api.GetClassNameW(handle, name, name.size)) == "UnityWndClass") result = handle
        }
        result == null
    }, null)
    return result
}

/** Never attach by title or executable name. The Process is the exact EXE launch receipt. */
internal fun findGameWindow(process: Process, delayed: Boolean = false, ready: Boolean = true): HWND? {
    val native = api
    var largest: HWND? = null
    var best = 0L
    User32.INSTANCE.EnumWindows({ handle, _ ->
        if (handle.belongsTo(process) && (delayed || native.IsWindowVisible(handle)) && native.IsWindowEnabled(handle) &&
            native.GetParent(handle) == null && !native.IsIconic(handle) && !native.IsZoomed(handle) &&
            native.GetWindowLongW(handle, EXTENDED_STYLE) and (TOOL_WINDOW or TOPMOST or NO_ACTIVATE) == 0 &&
            native.GetWindowLongW(handle, STYLE) and CHILD == 0 && !native.IsHungAppWindow(handle)) {
            val client = handle.client()
            if (client != null && client.right >= 240 && client.bottom >= 135) {
                val area = client.right.toLong() * client.bottom
                if (area > best) {
                    val name = CharArray(128)
                    val length = native.GetClassNameW(handle, name, name.size)
                    val kind = String(name, 0, length)
                    val unity = delayed && kind == "UnityWndClass"
                    // Unity's delayed player intentionally starts invisible. Wait for its graphics bit
                    // before resizing. Some older players ignore the option and show normally.
                    if (length > 0 && kind != "#32770" && (!delayed || unity) &&
                        (native.IsWindowVisible(handle) || !ready ||
                            Pointer.nativeValue(native.GetWindowLongPtrW(handle, USER_DATA)) and 1L != 0L)) {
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

/** Exit does not inherit embedding's minimum size or restored-window admission rules.
 * A maximized/minimized independent game is still a real process we can ask to exit.
 * The target must always be a top-level window from the same launch, not a PID guessed
 * from a title, executable name, locale helper, or unrelated descendant. */
internal fun findGameCloseWindow(process: Process): HWND? {
    if (!process.isAlive) return null
    var chosen: HWND? = null
    var best = Long.MIN_VALUE
    User32.INSTANCE.EnumWindows({ handle, _ ->
        if (handle.belongsTo(process) && api.GetParent(handle) == null &&
            api.GetWindowLongW(handle, STYLE) and CHILD == 0 &&
            api.GetWindowLongW(handle, EXTENDED_STYLE) and (TOOL_WINDOW or NO_ACTIVATE) == 0 &&
            api.IsWindowVisible(handle) && !api.IsHungAppWindow(handle)) {
            val client = handle.client()
            val kind = CharArray(128)
            val length = api.GetClassNameW(handle, kind, kind.size)
            if (length > 0 && String(kind, 0, length) != "#32770") {
                val area = (client?.right?.toLong() ?: 0L) * (client?.bottom?.toLong() ?: 0L)
                val score = if (api.IsWindowEnabled(handle)) (1L shl 50) + area else area
                if (score > best) { best = score; chosen = handle }
            }
        }
        process.isAlive
    }, null)
    return chosen
}

internal fun restoreDelayedGame(process: Process): Boolean {
    val game = findGameWindow(process, delayed = true, ready = false) ?: return !process.isAlive
    return api.IsWindowVisible(game) || api.SetWindowPos(game, null, 0, 0, 0, 0,
        NO_FOCUS or NO_ZORDER or 0x0040 or 0x0001 or 0x0002 or ASYNC)
}

internal class GameWindowException(val reason: String) : IllegalStateException(reason)

/** The outer child clips the game and owns visibility. The engine owns input and rendering.
 * Capture exactly one unowned window from the launch receipt and restore that same window. */
internal class WindowsGameWindow(
    private val process: Process, private val game: HWND, private val owner: Window,
    private val port: WindowsGamePort, private val delayed: Boolean,
) {
    private val host = port.handle
    private val adopted = delayed && api.GetAncestor(game, 1) == host
    private val style = api.GetWindowLongW(game, STYLE).let {
        if (adopted) (it and CHILD.inv()) or CAPTION or RESIZE_FRAME or WINDOW_BUTTONS else it
    }
    private val extended = api.GetWindowLongW(game, EXTENDED_STYLE)
    private val original = RECT().also { check(api.GetWindowRect(game, it)) }
    private val client = game.client()?.takeIf { it.right > 1 && it.bottom > 1 }
        ?: (if (adopted) host.client() else null)
        ?: throw GameWindowException("游戏还没有可用的画面尺寸，请等待加载完成后重新连接。")
    private val destination = checkNotNull(api.GetWindowDpiAwarenessContext(host))
    private val source = checkNotNull(api.GetWindowDpiAwarenessContext(game))
    private var changed = adopted
    private var last: IntRect? = null
    private var unsettled = 0
    private var revealed = false

    private fun attached() = api.GetAncestor(game, 1) == host && api.GetWindowLongW(game, STYLE) and CHILD != 0

    fun attach() {
        check(game.belongsTo(process) && !api.IsHungAppWindow(game))
        if (adopted) {
            check(attached())
            return
        }
        check(api.GetParent(game) == null)
        check(style and CHILD == 0 && (delayed || api.IsWindowVisible(game)) && !api.IsIconic(game) && !api.IsZoomed(game))
        val sameDpi = api.AreDpiAwarenessContextsEqual(source, destination)
        if (!sameDpi && !(port.mixedDpi && api.GetAwarenessFromDpiAwarenessContext(destination) == 2 &&
            api.GetAwarenessFromDpiAwarenessContext(source) in 0..2)) {
            throw GameWindowException("游戏与当前窗口的缩放模式不兼容，请在同一显示器上重新连接。")
        }
        val screen = owner.graphicsConfiguration.bounds
        val scale = owner.graphicsConfiguration.defaultTransform
        check(delayed || style and CAPTION != 0 || client.right < screen.width * scale.scaleX ||
            client.bottom < screen.height * scale.scaleY)
        changed = true
        try {
            val target = (style and (CAPTION or RESIZE_FRAME or WINDOW_BUTTONS or POPUP).inv()) or CHILD
            api.SetWindowLongW(game, STYLE, target)
            check(api.GetWindowLongW(game, STYLE) and (CHILD or POPUP) == CHILD)
            api.SetWindowLongW(game, EXTENDED_STYLE, extended and APP_WINDOW.inv())
            api.SetParent(game, host)
            check(attached() && game.belongsTo(process))
        } catch (failure: Throwable) {
            release()
            throw failure
        }
    }

    fun requestExit(): Boolean = requestGameWindowClose(process, game)

    fun replaced(): Boolean {
        if (!changed || !game.belongsTo(process) || !attached()) return true
        // IsWindowVisible checks ancestors too. A parked port must never look like an exited game.
        return revealed && api.GetWindowLongW(game, STYLE) and VISIBLE == 0 && api.IsWindowEnabled(game)
    }

    /** All placements are in client pixels. Moving the main window never enters this path. */
    fun place(bounds: IntRect): Boolean {
        if (!api.IsWindowEnabled(game)) return last != null
        if (adopted && last == null && Pointer.nativeValue(api.GetWindowLongPtrW(game, USER_DATA)) and 1L == 0L &&
            api.GetWindowLongW(game, STYLE) and VISIBLE == 0) return false
        check(game.belongsTo(process) && attached())
        val prior = api.SetThreadDpiAwarenessContext(destination)
        try {
            val factor = minOf(bounds.width.toDouble() / client.right, bounds.height.toDouble() / client.bottom)
            val width = (factor * client.right).roundToInt().coerceAtLeast(1)
            val height = (factor * client.bottom).roundToInt().coerceAtLeast(1)
            val x = (bounds.width - width) / 2
            val y = (bounds.height - height) / 2
            val target = IntRect(x, y, x + width, y + height)
            if (target == last) {
                val current = RECT()
                check(api.GetWindowRect(game, current))
                val topLeft = POINT(0, 0)
                api.MapWindowPoints(game, host, topLeft, 1)
                if (kotlin.math.abs(topLeft.x - x) <= 2 && kotlin.math.abs(topLeft.y - y) <= 2 &&
                    kotlin.math.abs(current.right - current.left - width) <= 2 &&
                    kotlin.math.abs(current.bottom - current.top - height) <= 2 &&
                    api.GetWindowLongW(game, STYLE) and VISIBLE != 0) {
                    unsettled = 0
                    revealed = true
                    return true
                }
            } else unsettled = 0
            if (++unsettled > 60) {
                throw GameWindowException("游戏未接受嵌入尺寸，请在游戏设置里切到窗口模式后重新连接。")
            }
            val placement = if (last == null) FRAME_CHANGED else NO_ZORDER
            check(api.SetWindowPos(game, null, x, y, width, height,
                NO_FOCUS or NO_OWNER_ZORDER or ASYNC or placement or 0x0040))
            last = target
            return false
        } finally {
            if (prior != null) api.SetThreadDpiAwarenessContext(prior)
        }
    }

    fun release(): Boolean {
        if (!game.belongsTo(process)) return true
        if (!changed) return !delayed || restoreDelayedGame(process)
        val parent = api.GetParent(game)
        if (parent != null && parent != host && parent != User32.INSTANCE.GetDesktopWindow()) return true
        val hiddenByEngine = revealed && api.GetWindowLongW(game, STYLE) and VISIBLE == 0
        if (parent == host) {
            api.SetParent(game, null)
            if (api.GetAncestor(game, 1) == host) return false
        }
        if (!game.belongsTo(process)) return true
        val restored = if (hiddenByEngine) style and VISIBLE.inv() else style or VISIBLE
        api.SetWindowLongW(game, STYLE, restored)
        api.SetWindowLongW(game, EXTENDED_STYLE, extended)
        val mask = CHILD or POPUP or CAPTION
        if (!game.belongsTo(process)) return true
        if ((api.GetWindowLongW(game, STYLE) and mask) != (restored and mask)) return false
        val show = if (hiddenByEngine) 0 else 0x0040
        if (!api.SetWindowPos(game, null, original.left, original.top, original.right - original.left,
                original.bottom - original.top, NO_FOCUS or NO_OWNER_ZORDER or FRAME_CHANGED or ASYNC or show))
            return !game.belongsTo(process)
        changed = false
        return true
    }
}
