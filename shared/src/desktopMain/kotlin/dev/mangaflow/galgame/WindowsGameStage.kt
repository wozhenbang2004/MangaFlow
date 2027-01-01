package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import com.sun.jna.Pointer
import dev.mangaflow.platform.LocalWindowFullscreen
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import dev.mangaflow.ui.platform.PlatformNotices
import java.awt.Window
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Own all launched windows through final process exit. A screen owns only a visibility
 * lease, never the game process or a native parent. */
class DesktopGameHost {
    @Volatile var owner: Window? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val native = Mutex()
    private val sessions = mutableSetOf<GameViewport>()
    private var closing = false

    // Called on IO. Keep process creation and registration on the same side of the close barrier.
    internal suspend fun start(
        builder: ProcessBuilder, embed: Boolean, unity: Boolean, request: GalLaunchRequest,
    ): GalRunningSession = native.withLock {
        val parent = owner
        if (closing || parent == null || !parent.isDisplayable) throw java.io.IOException("Window closed")
        val port = if (embed) runCatching { WindowsGamePort.create(parent) }.getOrNull() else null
        val delayed = unity && port != null
        if (port != null && delayed) builder.command().addAll(listOf("-screen-fullscreen", "0",
            "-screen-width", WindowsGamePort.INITIAL_WIDTH.toString(),
            "-screen-height", WindowsGamePort.INITIAL_HEIGHT.toString(),
            "-parentHWND", Pointer.nativeValue(port.handle.pointer).toString(), "delayed"))
        val process = try {
            // A previous detach or native port creation can take time. Check the original
            // owner again at the dispatch boundary, before starting an irreversible process.
            request.checkWindow()
            if (parent !== owner || !parent.isDisplayable) throw java.io.IOException("Window closed")
            builder.start()
        } catch (failure: Throwable) {
            port?.retire()
            throw failure
        }
        val slot = GameViewport(process, parent, port, delayed)
        sessions.add(slot)
        val session = desktopGalRunningSession(slot, scope, requestClose = { exitGame(slot) })
        // Presentation and accounting share one confirmed process exit. A failed
        // observer or window detach by itself must never authorize a save snapshot.
        session.completion.invokeOnCompletion {
            scope.launch {
                native.withLock {
                    slot.close()
                    sessions.remove(slot)
                }
            }
        }
        // Begin binding even if the launcher's composition has already been removed.
        if (embed && process.isAlive) slot.begin(scope)
        session
    }

    internal fun resume(slot: GameViewport) {
        scope.launch {
            native.withLock {
                if (!closing && slot in sessions && slot.process.isAlive) slot.begin(scope)
            }
        }
    }

    internal suspend fun popOut(slot: GameViewport): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        native.withLock {
            val done = slot !in sessions || slot.close()
            if (!done) slot.begin(scope)
            done
        }
    }

    /** Keep the viewport and its native input alive while the game handles WM_CLOSE.
     * Detachment or posting a message is not a process-exit receipt. */
    internal suspend fun exitGame(slot: GameViewport): Boolean = withContext(Dispatchers.IO) {
        val requested = native.withLock {
            if (!slot.process.isAlive) return@withLock true
            if (closing || slot !in sessions) return@withLock false
            runCatching { slot.requestExit() }.getOrDefault(false)
        }
        if (!slot.process.isAlive) return@withContext true
        if (requested && slot.process.waitFor(10, TimeUnit.SECONDS)) return@withContext true
        // Recheck the exact process at the timeout boundary: it may exit naturally
        // just as the timed wait returns without a receipt.
        !slot.process.isAlive
    }

    suspend fun release(): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        val released = native.withLock {
            closing = true
            val pending = sessions.filterNot { it.close() }
            if (pending.isEmpty()) sessions.clear() else {
                closing = false
                pending.forEach { it.begin(scope) }
            }
            pending.isEmpty()
        }
        if (!released) PlatformNotices.show("游戏窗口仍在连接。请先在游戏中保存并退出，再关闭漫流。")
        released
    }
}

val LocalDesktopGameHost = staticCompositionLocalOf<DesktopGameHost?> { null }

internal class GameMount {
    var bounds: IntRect? = null
}

private val IntRect.canPresentGame get() = width >= 64 && height >= 64

internal data class GamePresentation(val fitted: Boolean = false, val problem: String? = null)

// Slow startup must not require a second user action. A parked ordinary launch
// is checked less often; delayed Unity keeps its existing startup cadence.
internal suspend fun awaitLateGameWindowProbe(wake: ReceiveChannel<Unit>, delayed: Boolean, mounted: Boolean) {
    withTimeoutOrNull(if (delayed || mounted) 700L else 2_000L) { wake.receive() }
}

internal class GameViewport(
    val process: Process, private val owner: Window,
    @Volatile private var port: WindowsGamePort?, private var delayed: Boolean,
) {
    val presentation = MutableStateFlow(GamePresentation())
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val reconnect = AtomicBoolean(false)
    private var mount: GameMount? = null
    @Volatile private var window: WindowsGameWindow? = null
    private var watcher: Job? = null

    @Synchronized fun bind(view: GameMount) {
        mount = view
        wake.trySend(Unit)
    }

    @Synchronized fun layout(view: GameMount, rect: IntRect) {
        // During minimization and pane transitions park the view without resizing the engine.
        val next = rect.takeIf { it.canPresentGame }
        if (view.bounds == next) return
        view.bounds = next
        if (mount !== view) return
        if (next == null) hide()
        wake.trySend(Unit)
    }

    @Synchronized fun park(view: GameMount) {
        if (mount !== view) return
        mount = null
        hide()
        wake.trySend(Unit)
    }

    private fun hide() {
        port?.present(null)
        if (presentation.value.fitted) presentation.value = GamePresentation()
    }

    @Synchronized private fun target() = mount?.bounds

    // A placement issued before park() may finish afterwards. Publish only for the current mount.
    @Synchronized private fun present(bounds: IntRect, surface: WindowsGamePort, fitted: Boolean): Boolean {
        if (mount?.bounds != bounds || port !== surface) return false
        surface.present(bounds)
        val shown = fitted && surface.visibleAt == bounds
        if (presentation.value.fitted != shown || presentation.value.problem != null) {
            presentation.value = GamePresentation(fitted = shown)
        }
        return shown
    }

    fun begin(scope: CoroutineScope) {
        if (watcher?.isActive == true) {
            // A delayed Unity launch stays attached while the player completes its own startup.
            if (presentation.value.problem != null) {
                reconnect.set(true)
                wake.trySend(Unit)
            }
            return
        }
        reconnect.set(false)
        presentation.value = GamePresentation()
        watcher = scope.launch {
            try {
                val surface = port ?: WindowsGamePort.create(owner).also { port = it }
                var searching = System.nanoTime()
                while (isActive && process.isAlive) {
                    if (reconnect.getAndSet(false)) {
                        searching = System.nanoTime()
                        presentation.value = GamePresentation()
                    }
                    val live = window
                    if (live != null && live.replaced()) {
                        surface.present(null)
                        check(live.release())
                        window = null
                        searching = System.nanoTime()
                        presentation.value = GamePresentation()
                    }
                    if (window == null) {
                        val found = if (delayed) findUnityChild(process, surface) ?: findGameWindow(process, true)
                            else findGameWindow(process)
                        if (found == null) {
                            if (System.nanoTime() - searching > 20_000_000_000L) {
                                presentation.value = GamePresentation(problem = "暂未找到可嵌入的画面，正在继续连接。若游戏有启动设置，请先在游戏窗口完成。")
                                // A slow ordinary startup can also become ready after this notice.
                                // Layout/reconnect still wakes immediately; process exit cancels the watcher.
                                awaitLateGameWindowProbe(wake, delayed, target() != null)
                            } else withTimeoutOrNull(55L) { wake.receive() }
                            continue
                        }
                        val child = WindowsGameWindow(process, found, owner, surface, delayed)
                        window = child
                        child.attach()
                        delayed = false
                    }
                    val bounds = target()
                    if (bounds == null) {
                        // No placement timer while in a different workspace.
                        wake.receive()
                        continue
                    }
                    val fitted = checkNotNull(window).place(bounds)
                    val shown = present(bounds, surface, fitted)
                    // Geometry comes from Compose. Only check for an engine replacing its window at rest.
                    withTimeoutOrNull(if (shown) 750L else 48L) { wake.receive() }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: GameWindowException) {
                failed(failure.reason)
            } catch (_: Exception) {
                failed("游戏画面连接中断，请在游戏窗口就绪后重新连接。")
            } catch (_: LinkageError) {
                failed("此系统不支持当前的窗口模式，可以使用独立窗口。")
            }
        }
    }

    fun requestExit(): Boolean {
        if (!process.isAlive) return true
        val live = window
        if (live != null && live.requestExit()) return true
        val handle = port?.let { findUnityChild(process, it) } ?: findGameCloseWindow(process)
        return requestGameWindowClose(process, handle)
    }

    private fun detach(): Boolean {
        if (!process.isAlive) return true
        window?.let { return it.release() }
        if (!delayed) return true
        val surface = port ?: return false
        val child = findUnityChild(process, surface) ?: return restoreDelayedGame(process)
        return WindowsGameWindow(process, child, owner, surface, true).release()
    }

    private fun failed(message: String) {
        port?.present(null)
        if (runCatching { detach() }.getOrDefault(false)) {
            window = null
            delayed = false
        }
        presentation.value = GamePresentation(problem = message)
    }

    suspend fun close(): Boolean {
        watcher?.cancel()
        watcher?.join()
        watcher = null
        port?.present(null)
        val detached = runCatching { detach() }.getOrDefault(false)
        if (detached) {
            window = null
            delayed = false
            port?.retire()
            port = null
            presentation.value = GamePresentation()
        }
        return detached
    }
}

@Composable
internal fun WindowsGameStage(viewport: GameViewport, title: String, elapsed: () -> Long,
    exit: GalSessionExit, onRelease: () -> Unit) {
    val host = LocalDesktopGameHost.current ?: return
    val fullscreen = LocalWindowFullscreen.current
    val currentFullscreen by rememberUpdatedState(fullscreen)
    val scope = rememberCoroutineScope()
    val view = remember(viewport) { GameMount() }
    val state by viewport.presentation.collectAsState()
    val problem = state.problem
    val fitted = state.fitted
    var leaving by remember(viewport) { mutableStateOf(false) }
    val exiting by exit.pending.collectAsState()
    var tooSmall by remember(view) { mutableStateOf(false) }
    var controlsFocused by remember(view) { mutableStateOf(false) }
    val controller = LocalWorkspaceControllerKeys.current
    // The native engine owns gamepad input. Only drive the launcher while its own
    // controls hold focus, never just because the player happens to be loading.
    ObserveGalController(controller != null && controlsFocused && !leaving && !exiting) { action ->
        if (controlsFocused && !leaving && !exiting) controller?.invoke(action)
    }
    // Leave the fullscreen presentation before parking the live process.
    BackHandler {
        if (!leaving && !exiting) {
            if (fullscreen?.active == true) fullscreen.setActive(false)
            else onRelease()
        }
    }
    DisposableEffect(view, host) {
        val startedInWindow = fullscreen?.active == false
        viewport.bind(view)
        host.resume(viewport)
        onDispose {
            viewport.park(view)
            val mode = currentFullscreen
            if (startedInWindow && mode?.active == true) mode.setActive(false)
        }
    }
    Surface(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val short = maxHeight < 300.dp * scale
            val compact = short || maxWidth < 540.dp * scale
            val besideTitle = maxWidth >= (if (compact) 440.dp else 720.dp) * scale
            val exitTextFits = maxWidth >= 320.dp * scale
            val notice = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            Column(Modifier.fillMaxSize().onFocusChanged { controlsFocused = it.hasFocus }.focusGroup()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = if (compact) 4.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 8.dp)) {
                    GameWindowAction(if (compact) "收起游戏，保持运行" else "收起 · 保持运行",
                        Icons.Outlined.ExpandMore, compact, !leaving && !exiting) {
                        if (!leaving && !exiting) onRelease()
                    }
                    Column(Modifier.weight(1f)) {
                        Text(title, style = if (short) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!besideTitle && !short) GameElapsedTime(elapsed)
                    }
                    if (besideTitle) GameElapsedTime(elapsed)
                    // Keep all button targets stationary while the native window is fitted,
                    // including a resize during fullscreen transitions.
                    if (fullscreen != null) {
                        GameWindowAction(if (fullscreen.active) "退出全屏" else "全屏",
                            if (fullscreen.active) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                            compact = true, enabled = !leaving && !exiting && (fullscreen.active || fitted || tooSmall)) {
                            if (!leaving && !exiting) fullscreen.setActive(!fullscreen.active)
                        }
                    }
                    GameWindowAction(if (leaving) "正在分离" else "独立窗口", Icons.Outlined.OpenInNew,
                        compact, !leaving && !exiting) {
                        if (!leaving && !exiting) {
                            leaving = true
                            scope.launch {
                                try {
                                    if (host.popOut(viewport)) onRelease()
                                    else PlatformNotices.show("还无法分离窗口，请等待游戏载入后重试。")
                                } finally {
                                    leaving = false
                                }
                            }
                        }
                    }
                    // Keep a written exit affordance whenever there is room, even on the compact stage.
                    GameWindowAction(if (exiting) "正在退出" else if (besideTitle) "退出游戏" else "退出", Icons.Outlined.Close,
                        compact = !exitTextFits, enabled = !leaving && !exiting) {
                        if (!leaving && !exiting) {
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    when (exit.request()) {
                                        GalSessionExitResult.EXITED -> onRelease()
                                        GalSessionExitResult.STILL_RUNNING ->
                                            PlatformNotices.show("游戏进程还在运行。请在游戏中保存并确认退出后再试。")
                                        GalSessionExitResult.ALREADY_REQUESTED -> Unit
                                    }
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (_: Exception) {
                                    PlatformNotices.show("未能确认退出。请在游戏窗口保存并退出。")
                                }
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black).onGloballyPositioned {
                    val rect = it.boundsInWindow()
                    val bounds = IntRect(rect.left.roundToInt(), rect.top.roundToInt(),
                        rect.right.roundToInt(), rect.bottom.roundToInt())
                    tooSmall = !bounds.canPresentGame
                    viewport.layout(view, bounds)
                }, contentAlignment = Alignment.Center) {
                    if (tooSmall || problem != null || !fitted || leaving) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            when {
                                leaving || !tooSmall && problem == null -> Row(notice, verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    MotionBusyIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 1.5.dp)
                                    Text(if (leaving) "正在分离窗口" else if (exiting) "等待游戏保存并退出" else "正在连接游戏画面",
                                        color = Color.White, style = MaterialTheme.typography.bodyMedium)
                                }
                                tooSmall -> Text("请放大窗口或切换到独立窗口。", notice,
                                    color = Color.White, style = MaterialTheme.typography.bodySmall)
                                else -> {
                                    Text(problem.orEmpty(), notice, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                                    MotionTextButton(onClick = { if (!leaving && !exiting) host.resume(viewport) }) {
                                        Text("重新连接画面", color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GameWindowAction(label: String, icon: ImageVector, compact: Boolean, enabled: Boolean, action: () -> Unit) {
    if (compact) MotionIconButton(onClick = action, modifier = Modifier.size(44.dp), enabled = enabled, tooltip = label) {
        Icon(icon, label, Modifier.size(20.dp))
    } else MotionTextButton(onClick = action, modifier = Modifier.heightIn(min = 44.dp), enabled = enabled) {
        Icon(icon, null, Modifier.size(18.dp))
        Text(label, modifier = Modifier.padding(start = 6.dp), maxLines = 1)
    }
}

@Composable
private fun GameElapsedTime(elapsed: () -> Long) {
    Text("本次运行 ${rememberGalElapsed(elapsed)}", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
