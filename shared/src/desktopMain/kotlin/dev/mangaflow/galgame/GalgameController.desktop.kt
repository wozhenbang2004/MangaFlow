package dev.mangaflow.galgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.awt.event.KeyEvent
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.SwingUtilities
import kotlin.math.abs

private const val DpadUp = 0x0001
private const val DpadDown = 0x0002
private const val DpadLeft = 0x0004
private const val DpadRight = 0x0008
private const val PadView = 0x0020
private const val PadA = 0x1000
private const val PadB = 0x2000
private const val StickThreshold = 16_000

/** Microsoft XInputGetState uses a 16-byte XINPUT_STATE on Windows x64. */
private const val StateBytes = 16L
private const val ButtonsOffset = 4L
private const val LeftXOffset = 8L
private const val LeftYOffset = 10L

private val systemXInput: Function? by lazy {
    if (!galPlatformAvailable) return@lazy null
    val system = runCatching {
        val windows = System.getenv("SystemRoot") ?: return@lazy null
        Path.of(windows, "System32").toRealPath()
    }.getOrNull() ?: return@lazy null
    listOf("xinput1_4.dll", "xinput9_1_0.dll").firstNotNullOfOrNull { filename ->
        runCatching {
            val path = system.resolve(filename).toRealPath()
            if (path.parent != system || !Files.isRegularFile(path)) return@runCatching null
            NativeLibrary.getInstance(path.toString()).getFunction("XInputGetState", Function.ALT_CONVENTION)
        }.getOrNull()
    }
}

/** A direct-route workspace shares the owning Compose window's normal keyboard traversal. */
@Composable
fun workspaceControllerKeys(window: Window): ProvidedValue<*> {
    val send: (GalControllerAction) -> Unit = remember(window) {
        { action -> dispatchWorkspaceControllerKey(window, action) }
    }
    return LocalWorkspaceControllerKeys provides send
}

private fun dispatchWorkspaceControllerKey(window: Window, action: GalControllerAction) {
    val manager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
    val target = manager.focusOwner ?: return
    if (!window.isFocused || manager.focusedWindow !== window || !target.isShowing ||
        target !== window && SwingUtilities.getWindowAncestor(target) !== window) return
    val key = when (action) {
        GalControllerAction.LEFT -> KeyEvent.VK_LEFT
        GalControllerAction.RIGHT -> KeyEvent.VK_RIGHT
        GalControllerAction.UP -> KeyEvent.VK_UP
        GalControllerAction.DOWN -> KeyEvent.VK_DOWN
        GalControllerAction.CONFIRM -> KeyEvent.VK_ENTER
        GalControllerAction.BACK -> KeyEvent.VK_ESCAPE
    }
    // The poller delivers on the Swing main dispatcher. Keep both halves of a stroke with the same focus owner.
    val time = System.currentTimeMillis()
    fun stroke(type: Int) = KeyEvent(target, type, time, 0, key,
        if (key == KeyEvent.VK_ENTER) '\n' else KeyEvent.CHAR_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD)
    target.dispatchEvent(stroke(KeyEvent.KEY_PRESSED))
    if (manager.focusOwner === target && manager.focusedWindow === window) {
        target.dispatchEvent(stroke(KeyEvent.KEY_RELEASED))
    }
}

@Composable
internal actual fun ObserveGalController(active: Boolean, onAction: (GalControllerAction) -> Unit) {
    val dispatch = rememberUpdatedState(onAction)
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val readState = systemXInput ?: return@withContext
            Memory(StateBytes).use { state ->
                var controller: Int? = null
                var previousButtons = 0
                var heldDirection: GalControllerAction? = null
                var repeatAt = 0L
                while (currentCoroutineContext().isActive) {
                    val pad = if (galDesktopWindowIsFocused()) activeGalController(readState, state, controller) else null
                    if (pad == null) {
                        controller = null
                        previousButtons = 0
                        heldDirection = null
                        repeatAt = 0L
                        delay(180L)
                        continue
                    }
                    val direction = pad.direction()
                    if (controller != pad.index) {
                        // A button held while opening the workspace or returning from a game is not a new action.
                        controller = pad.index
                        previousButtons = pad.buttons
                        heldDirection = direction
                        repeatAt = Long.MAX_VALUE
                        delay(26L)
                        continue
                    }
                    val now = monotonicTimeMillis()
                    val newlyPressed = pad.buttons and previousButtons.inv()
                    previousButtons = pad.buttons
                    val directionalAction = when {
                        direction != heldDirection -> {
                            heldDirection = direction
                            repeatAt = now + 340L
                            direction
                        }
                        direction != null && now >= repeatAt -> {
                            repeatAt = now + 105L
                            direction
                        }
                        else -> null
                    }
                    val action = when {
                        newlyPressed and (PadB or PadView) != 0 -> GalControllerAction.BACK
                        newlyPressed and PadA != 0 -> GalControllerAction.CONFIRM
                        else -> directionalAction
                    }
                    if (action != null) withContext(Dispatchers.Main) {
                        if (galDesktopWindowIsFocused()) dispatch.value(action)
                    }
                    delay(26L)
                }
            }
        }
    }
}

private fun galDesktopWindowIsFocused(): Boolean =
    KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow?.isFocused == true

private fun activeGalController(readState: Function, state: Memory, current: Int?): GalGamepadState? {
    fun read(index: Int): GalGamepadState? {
        if (readState.invokeInt(arrayOf(index, state)) != 0) return null
        return GalGamepadState(index, state.getShort(ButtonsOffset).toInt() and 0xffff,
            state.getShort(LeftXOffset).toInt(), state.getShort(LeftYOffset).toInt())
    }
    return current?.let(::read) ?: (0..3).firstNotNullOfOrNull { if (it == current) null else read(it) }
}

private data class GalGamepadState(val index: Int, val buttons: Int, val x: Int, val y: Int) {
    fun direction(): GalControllerAction? = when {
        buttons and DpadUp != 0 -> GalControllerAction.UP
        buttons and DpadDown != 0 -> GalControllerAction.DOWN
        buttons and DpadLeft != 0 -> GalControllerAction.LEFT
        buttons and DpadRight != 0 -> GalControllerAction.RIGHT
        maxOf(abs(x), abs(y)) < StickThreshold -> null
        abs(x) >= abs(y) -> if (x < 0) GalControllerAction.LEFT else GalControllerAction.RIGHT
        y < 0 -> GalControllerAction.DOWN
        else -> GalControllerAction.UP
    }
}
