package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import com.sun.jna.platform.win32.WinDef.HWND
import dev.mangaflow.anime.player.LocalWindowsVideoOwner
import dev.mangaflow.platform.LocalWindowFullscreen
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import dev.mangaflow.ui.platform.PlatformNotices
import java.awt.Window
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Release the native window before the application destroys its owner, even on update exit. */
class DesktopGameHost {
    private val native = Mutex()
    private var active: GameViewport? = null
    private var closing = false

    /** Calls into another GUI thread can block while the game is loading. Keep them
     * off the Compose thread, serialized with navigation and the final window close. */
    internal suspend fun update(viewport: GameViewport, process: Process, owner: Window, bounds: IntRect): Boolean =
        withContext(Dispatchers.IO) {
            native.withLock {
                if (closing) return@withLock false
                if (active !== viewport) {
                    check(active?.detach() != false)
                    active = viewport
                }
                viewport.update(process, owner, bounds)
            }
        }

    internal suspend fun disconnect(viewport: GameViewport): Boolean = detach(viewport)
    suspend fun release(): Boolean = detach(null)

    private suspend fun detach(expected: GameViewport?): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        val released = native.withLock {
            if (expected != null && active !== expected) return@withLock true
            val detached = runCatching { active?.detach() != false }.getOrDefault(false)
            if (detached) {
                active = null
                if (expected == null) closing = true
            }
            detached
        }
        if (!released) PlatformNotices.show("游戏窗口仍在连接。请先在游戏中保存并退出，再关闭漫流。")
        released
    }
}

val LocalDesktopGameHost = staticCompositionLocalOf<DesktopGameHost?> { null }

internal class GameViewport {
    var bounds: IntRect? = null
    private var window: WindowsGameWindow? = null
    private var candidate: HWND? = null
    private var waitingSince = 0L

    fun update(process: Process, owner: Window, bounds: IntRect): Boolean {
        val live = window
        if (live != null) {
            if (!live.replaced()) return live.place(bounds)
            check(detach())
        }
        if (waitingSince == 0L) waitingSince = System.nanoTime()
        val found = findGameWindow(process)
        if (found != null && found == candidate) {
            val surface = WindowsGameWindow(process, found, owner)
            window = surface
            surface.attach(bounds)
        } else {
            candidate = found
            if (System.nanoTime() - waitingSince >= 15_000_000_000L) throw GameWindowPending()
        }
        return false
    }

    fun detach(): Boolean {
        if (window?.release() == false) return false
        window = null
        candidate = null
        waitingSince = 0L
        return true
    }
}

private class GameWindowPending : Exception()

/** Only the foreground workspace owns a native viewport. Navigating back releases
 * the game to its own window while the library continues the same play session. */
@Composable
internal fun WindowsGameStage(process: Process, title: String, onRelease: () -> Unit) {
    val owner = LocalWindowsVideoOwner.current
    val host = LocalDesktopGameHost.current
    val fullscreen = LocalWindowFullscreen.current
    val currentFullscreen by rememberUpdatedState(fullscreen)
    val leave by rememberUpdatedState(onRelease)
    var attempt by remember(process) { mutableStateOf(0) }
    var fitted by remember(process, attempt) { mutableStateOf(false) }
    var problem by remember(process, attempt) { mutableStateOf<String?>(null) }
    val viewport = remember(process, owner, attempt) { GameViewport() }
    DisposableEffect(process) {
        val startedInWindow = fullscreen?.active == false
        onDispose {
            val mode = currentFullscreen
            if (startedInWindow && mode?.active == true) mode.setActive(false)
        }
    }
    LaunchedEffect(viewport, host) {
        if (owner == null || host == null || !galPlatformAvailable) {
            leave()
            return@LaunchedEffect
        }
        try {
            while (isActive && process.isAlive) {
                val bounds = viewport.bounds
                if (owner.isShowing && bounds != null && bounds.width > 0 && bounds.height > 0) {
                    fitted = host.update(viewport, process, owner, bounds)
                }
                delay(if (fitted) 100L else 120L)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: GameWindowPending) {
            problem = "还没找到可嵌入的游戏画面。若游戏正在显示设置或启动提示，请先在游戏窗口完成。"
        } catch (_: Exception) {
            problem = "当前窗口无法嵌入。可在游戏里切换到窗口模式后重试，或继续独立游玩。"
        } catch (_: LinkageError) {
            problem = "系统暂不支持此窗口模式，可以继续独立游玩。"
        } finally {
            host.disconnect(viewport)
        }
        if (!process.isAlive) leave()
    }
    Surface(Modifier.fillMaxSize()) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (fullscreen != null && fitted && problem == null) {
                    MotionTextButton(onClick = { fullscreen.setActive(!fullscreen.active) }) {
                        Text(if (fullscreen.active) "退出全屏" else "全屏")
                    }
                }
                MotionTextButton(onClick = onRelease) { Text("独立窗口") }
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black).onGloballyPositioned {
                val rect = it.boundsInWindow()
                viewport.bounds = IntRect(rect.left.roundToInt(), rect.top.roundToInt(),
                    rect.right.roundToInt(), rect.bottom.roundToInt())
            }, contentAlignment = Alignment.Center) {
                if (problem != null) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(problem.orEmpty(), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        MotionTextButton(onClick = { attempt++ }) { Text("重新连接画面", color = Color.White) }
                    }
                } else if (!fitted) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MotionBusyIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 1.5.dp)
                        Text("正在连接游戏画面", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
