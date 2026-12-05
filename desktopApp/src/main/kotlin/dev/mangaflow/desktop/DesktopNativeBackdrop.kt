package dev.mangaflow.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import kotlinx.coroutines.delay

internal interface WindowsBackdropLibrary : Library {
    fun kayo_glass_open(host: Pointer): Pointer?
    fun kayo_glass_status(session: Pointer): Int
    fun kayo_glass_visible(session: Pointer, visible: Int)
    fun kayo_glass_close(session: Pointer)
}

private val backdropLibrary by lazy {
    runCatching { Native.load("kayo_glass", WindowsBackdropLibrary::class.java) }.getOrNull()
}

/** Applies a system backdrop behind the layered AWT renderer without sampling the screen in Kayo. */
@Composable
internal fun DesktopNativeBackdrop(window: Window, visible: Boolean) {
    val api = backdropLibrary ?: return
    var session by remember(window) { mutableStateOf<Pointer?>(null) }

    DisposableEffect(window, api) {
        fun open() {
            if (session != null || !window.isDisplayable) return
            val handle = runCatching { Native.getWindowPointer(window) }.getOrNull() ?: return
            session = api.kayo_glass_open(handle)
        }
        val listener = object : WindowAdapter() {
            override fun windowOpened(event: WindowEvent) { open() }
        }
        window.addWindowListener(listener)
        open()
        onDispose {
            window.removeWindowListener(listener)
            session?.let(api::kayo_glass_close)
            session = null
        }
    }
    SideEffect { session?.let { api.kayo_glass_visible(it, if (visible) 1 else 0) } }
    LaunchedEffect(session) {
        val handle = session ?: return@LaunchedEffect
        repeat(25) {
            val status = api.kayo_glass_status(handle)
            if (status > 0) {
                println("Kayo: Windows desktop backdrop attached")
                return@LaunchedEffect
            }
            if (status != 0) {
                System.err.println("Kayo: Windows desktop backdrop unavailable (0x" + status.toUInt().toString(16) + ")")
                return@LaunchedEffect
            }
            delay(80)
        }
    }
}
