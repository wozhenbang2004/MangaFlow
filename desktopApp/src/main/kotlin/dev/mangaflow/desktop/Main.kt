package dev.mangaflow.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.MangaViewModel
import dev.mangaflow.desktop.relay.registerWindowsRelayCompanion
import dev.mangaflow.anime.ui.ProvideWindowsVideoDock
import dev.mangaflow.anime.ui.DesktopAnimePictureInPicture
import dev.mangaflow.ui.DesktopGlassChrome
import dev.mangaflow.ui.DesktopResourceSatellite
import dev.mangaflow.ui.ProvideDesktopExteriorNavigation
import dev.mangaflow.ui.desktopWindowDragAnywhere
import dev.mangaflow.ui.glass.DesktopGlassAppearance
import dev.mangaflow.ui.glass.DesktopGlassMaterial
import dev.mangaflow.ui.glass.DesktopGlassWorkspace
import dev.mangaflow.ui.glass.LocalSkinPainter
import dev.mangaflow.ui.glass.LocalPersonaCue
import dev.mangaflow.ui.glass.LocalDesktopGlassAppearance
import dev.mangaflow.ui.glass.LocalDesktopLiveGlass
import dev.mangaflow.ui.glass.desktopGlassTransparencyEnabled
import dev.mangaflow.galgame.workspaceControllerKeys
import dev.mangaflow.platform.storage.flushLocalPreferences
import dev.mangaflow.platform.storage.getSharedPreferences
import dev.mangaflow.platform.storage.Preferences
import dev.mangaflow.platform.storage.DesktopStorageLocation
import dev.mangaflow.platform.storage.LocalDesktopStorageLocation
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.input.key.*
import dev.mangaflow.MangaFlowHost
import dev.mangaflow.initializeMangaFlow
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.LocalWindowFullscreen
import dev.mangaflow.anime.player.LocalWindowsNormalAnimeExit
import dev.mangaflow.anime.player.LocalWindowsVideoOwner
import dev.mangaflow.platform.WindowFullscreen
import dev.mangaflow.update.DesktopUpdateExit
import dev.mangaflow.update.UpdateManager
import dev.mangaflow.reader.ProvideDesktopReaderKeyboard
import dev.mangaflow.reader.ReaderWindowKeys
import dev.mangaflow.galgame.DesktopGameHost
import dev.mangaflow.galgame.LocalDesktopGameHost
import dev.mangaflow.ui.MangaFlowTheme
import dev.mangaflow.ui.motion.MangaMotionProvider
import dev.mangaflow.ui.glass.HazeProviders
import androidx.compose.material3.MaterialTheme
import com.sun.jna.Native
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinError
import com.sun.jna.platform.win32.WinNT.HANDLE
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import org.jetbrains.skiko.GraphicsApi
import java.io.File
import java.lang.ref.Reference
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window as AwtWindow
import java.awt.image.BaseMultiResolutionImage
import java.awt.image.MultiResolutionImage
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO
import javax.swing.JOptionPane
import kotlin.math.roundToInt

@OptIn(FlowPreview::class)
fun main(args: Array<String>) {
    System.setProperty("compose.interop.blending", "true")
    System.setProperty("java.net.useSystemProxies", "true")
    val userDirectory = System.getProperty("user.home")
    check(System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
        "此桌面发行版支持 Windows。"
    }
    val liveGlass = runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
            .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)
    }.getOrDefault(false)
    val startup = DesktopStartup(args)
    val localData = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
        ?: File(userDirectory, "AppData/Local").absolutePath
    val storageLocation = try {
        DesktopStorageLocation.open(File(localData))
    } catch (failure: Exception) {
        val message = failure.message ?: "无法打开 Kayo 的存储位置。"
        System.err.println(message)
        JOptionPane.showMessageDialog(null, message, "Kayo · 存储位置", JOptionPane.ERROR_MESSAGE)
        return
    }
    val data = storageLocation.directory
    val cache = File(data, "cache")
    check(data.isDirectory || data.mkdirs()) { "无法创建 ${APP_DISPLAY_NAME} 数据目录：$data" }
    check(cache.isDirectory || cache.mkdirs()) { "无法创建 ${APP_DISPLAY_NAME} 缓存目录：$cache" }
    val incidents = DesktopIncidents(File(data, "diagnostics")).also { it.install() }
    val context = object : PlatformContext(data.absolutePath, cache.absolutePath) {}
    registerWindowsRelayCompanion()
    initializeMangaFlow(context)
    val afterInstall = UpdateManager.get(context).hasPreviousInstallResult
    val performance = DesktopPerformance(context)
    val windowPreferences = DesktopWindowPreferences(context)
    var lastModel: MangaViewModel? = null
    var failed = false
    try {
        application(exitProcessOnExit = false) {
            if ("--after-update" in args) LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) { refreshUserShortcutNames() }
            }
            var model by remember { mutableStateOf<MangaViewModel?>(null) }
            var closing by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val readerTitle by produceState<String?>(null, model) {
                model?.reading?.map { reading ->
                    reading?.manga?.title?.takeIf { it.isNotBlank() }
                }?.distinctUntilChanged()?.collectLatest { value = it }
            }
            val windowState = rememberWindowState(
                size = windowPreferences.initialSize,
                position = windowPreferences.initialPosition,
                placement = windowPreferences.initialPlacement,
            )
            val fullscreen = remember { DesktopFullscreen() }
            var playbackTitle by remember { mutableStateOf<String?>(null) }
            val reportPlaybackTitle = remember { { value: String? -> playbackTitle = value } }
            val taskTitle = readerTitle ?: playbackTitle.takeIf { fullscreen.animePlaybackVisible }
            val title = taskTitle?.takeIf { it.isNotBlank() }?.let { "$it · $APP_DISPLAY_NAME" } ?: APP_DISPLAY_NAME
            val requestFullscreen: (Boolean) -> Unit = { enabled ->
                if (enabled && !fullscreen.active && !fullscreen.restoring) {
                    windowPreferences.capture(windowState.desktopSnapshot())
                }
                fullscreen.setActive(enabled, inReader = model?.reading?.value != null)
                // Report explicit toggles before the video surface can request a renderer handoff.
                context.fullscreenVideoOutput = liveGlass && fullscreen.active
            }
            val reportPlaybackVisibility = remember(fullscreen) { fullscreen::onAnimePlaybackVisibilityChanged }
            LaunchedEffect(model, fullscreen) {
                model?.reading?.collectLatest { if (it == null) fullscreen.onReaderClosed() }
            }
            LaunchedEffect(windowState, windowPreferences) {
                snapshotFlow {
                    if (fullscreen.active || fullscreen.restoring) null else windowState.desktopSnapshot()
                }.onEach { bounds ->
                    // Keep the last floating bounds even when a drag ends by maximizing.
                    if (bounds != null) windowPreferences.capture(bounds)
                }.debounce(400L).collect { settled ->
                    if (settled != null) windowPreferences.save()
                }
            }
            val gameHost = remember { DesktopGameHost() }
            val requestClose: () -> Unit = remember(windowState, scope) {
                {
                    if (!closing) {
                        closing = true
                        if (!fullscreen.active && !fullscreen.restoring) {
                            windowPreferences.capture(windowState.desktopSnapshot())
                        }
                        windowPreferences.save()
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) { model?.library?.flushPendingWrites() ?: flushLocalPreferences() }
                            if (!saved || model?.checkpointGames() == false) {
                                closing = false
                                model?.notifyStorageFailure()
                            } else if (gameHost.release()) exitApplication()
                            else closing = false
                        }
                    }
                }
            }
            DisposableEffect(requestClose) {
                DesktopUpdateExit.requestExit = requestClose
                onDispose { DesktopUpdateExit.requestExit = null }
            }
            val appIcon = painterResource("mangaflow.png")
            val readerKeys = remember { ReaderWindowKeys() }
            Window(onCloseRequest = requestClose, title = title,
                state = windowState,
                undecorated = liveGlass, transparent = liveGlass,
                onPreviewKeyEvent = { event ->
                    when {
                        event.key == Key.F12 && event.isCtrlPressed && event.isShiftPressed -> {
                            if (event.type == KeyEventType.KeyUp) performance.togglePanel()
                            true
                        }
                        event.key == Key.F11 -> {
                            // Commit on release: holding F11 cannot toggle repeatedly.
                            if (event.type == KeyEventType.KeyUp) requestFullscreen(!fullscreen.active)
                            true
                        }
                        event.key == Key.Escape && fullscreen.active && !fullscreen.animePlaybackVisible -> {
                            // Consume the complete Escape stroke before the reader's Back.
                            if (event.type == KeyEventType.KeyUp) fullscreen.exit()
                            true
                        }
                        else -> !closing && readerKeys.dispatch(event)
                    }
                },
                onKeyEvent = { event ->
                    // Playback's inline panels can consume Escape before this window fallback.
                    if (event.key != Key.Escape || !fullscreen.active || !fullscreen.animePlaybackVisible) false
                    else {
                        if (event.type == KeyEventType.KeyUp) requestFullscreen(false)
                        true
                    }
                },
                icon = appIcon) {
                LaunchedEffect(window, appIcon) { installSmallWindowIcon(window) }
                var supportsLiveVideo by remember(window) { mutableStateOf(false) }
                // A movable window needs its video in the very same Compose scene.
                SideEffect { context.fullscreenVideoOutput = liveGlass && fullscreen.active }
                DisposableEffect(window) {
                    fullscreen.window = window
                    gameHost.owner = window
                    context.desktopGameHost = gameHost
                    window.minimumSize = java.awt.Dimension(320, 320)
                    context.playbackDisplayRefreshHz = {
                        window.graphicsConfiguration?.device?.displayMode?.refreshRate
                            ?.takeIf { window.isShowing && it in 20..480 }?.toDouble()
                    }
                    val detachPerformance = performance.attach(window) { api ->
                        supportsLiveVideo = api == GraphicsApi.DIRECT3D
                    }
                    onDispose {
                        context.desktopGameHost = null
                        gameHost.owner = null
                        fullscreen.window = null
                        detachPerformance()
                        context.playbackDisplayRefreshHz = null
                        context.fullscreenVideoOutput = false
                    }
                }
                val glassAppearance = remember(context) {
                    DesktopGlassAppearance(context.getSharedPreferences("desktop-appearance"))
                }
                CompositionLocalProvider(
                    LocalMangaContext provides context,
                    LocalWindowsVideoOwner provides window,
                    LocalWindowsNormalAnimeExit provides fullscreen.normalAnimeExit,
                    LocalDesktopGameHost provides gameHost,
                    LocalDesktopStorageLocation provides storageLocation,
                    LocalDesktopGlassAppearance provides glassAppearance.takeIf { liveGlass },
                    LocalDesktopLiveGlass provides liveGlass,
                    LocalSkinPainter provides { name -> painterResource("skins/$name.png") },
                    LocalPersonaCue provides rememberDesktopPersonaCue(),
                    workspaceControllerKeys(window),
                    LocalWindowFullscreen provides WindowFullscreen(fullscreen.active, requestFullscreen,
                        reportPlaybackVisibility, reportPlaybackTitle),
                ) {
                    DesktopShellTheme {
                        if (!liveGlass) DesktopWindowChrome(window, MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.onBackground, fullscreen.active, fullscreen.animePlaybackVisible)
                        val workspace: @Composable () -> Unit = {
                            val clientDrag = if (liveGlass) Modifier else Modifier.desktopWindowDragAnywhere(window,
                                enabled = !closing && !fullscreen.active,
                                maximized = windowState.placement == WindowPlacement.Maximized,
                                onRestore = { windowState.placement = WindowPlacement.Floating })
                            Box(clientDrag.fillMaxSize()) {
                                ProvideDesktopReaderKeyboard(context, readerKeys) {
                                    ProvideWindowsVideoDock(supportsLiveVideo) {
                                        val initialWindow = remember(window) { startup.claimWindow() }
                                        val animateBrand by produceState<Boolean?>(remember(window) {
                                            if (!initialWindow || afterInstall || windowState.isMinimized) false
                                            else startup.launchDecision()
                                        }, window) {
                                            if (value == null) value = startup.awaitLaunchDecision()
                                        }
                                        MangaFlowHost(context,
                                            openUpdatesRequest = if (initialWindow && startup.target == DesktopStartTarget.Updates) 1 else 0,
                                            openDownloadsRequest = if (initialWindow && startup.target == DesktopStartTarget.Downloads) 1 else 0,
                                            animateLaunch = animateBrand,
                                            openingArt = { remember { startup.loadAtlas() } },
                                            onModelReady = { model = it; lastModel = it },
                                            localVideoPath = startup.localVideoPath.takeIf { initialWindow })
                                    }
                                }
                            }
                        }
                        if (liveGlass) {
                            val maximized = windowState.placement == WindowPlacement.Maximized
                            val readingManga = model?.reading?.collectAsState()?.value != null
                            val glassEnabled = desktopGlassTransparencyEnabled()
                            if (glassAppearance.material == DesktopGlassMaterial.FROSTED)
                                DesktopNativeBackdrop(window, visible = glassEnabled && !closing &&
                                    !windowState.isMinimized && !fullscreen.active)
                            DesktopGlassWorkspace(Modifier.fillMaxSize(), floating = !maximized && !fullscreen.active) {
                                DesktopGlassChrome(
                                    enabled = !fullscreen.active, maximized = maximized,
                                    onMinimize = { windowState.isMinimized = true },
                                    onToggleMaximized = {
                                        windowState.placement = if (maximized) WindowPlacement.Floating
                                            else WindowPlacement.Maximized
                                    },
                                    onClose = requestClose,
                                    content = {
                                        ProvideDesktopExteriorNavigation(window,
                                            enabled = !closing && !windowState.isMinimized && !maximized &&
                                                !fullscreen.active && !fullscreen.animePlaybackVisible && !readingManga,
                                            content = workspace)
                                    },
                                )
                            }
                            if (!closing && !windowState.isMinimized && !maximized && !fullscreen.active &&
                                !fullscreen.animePlaybackVisible && !readingManga) {
                                DesktopResourceSatellite(window)
                            }
                        } else workspace()
                        DesktopPerformanceSurface(performance)
                        PreviousIncident(incidents, visible = model != null && !closing &&
                            !fullscreen.active && !fullscreen.animePlaybackVisible && !windowState.isMinimized)
                    }
                }
            }
            DesktopAnimePictureInPicture(context, onRestoreWindow = { windowState.isMinimized = false })
        }
    } catch (failure: Throwable) {
        // The explicit exit below would otherwise swallow a failed Compose session.
        failed = true
        incidents.record(failure)
        System.err.println("Kayo 桌面会话异常结束 · " + failure.javaClass.name)
    } finally {
        startup.close()
        runBlocking(Dispatchers.IO) { performance.close() }
        // Reader disposal can publish its final position after the window-close preflight.
        val saved = runBlocking(Dispatchers.IO) { lastModel?.library?.flushPendingWrites() ?: flushLocalPreferences() }
        // Embedded website/video windows belong to this application process.
        runCatching { Class.forName("javafx.application.Platform").getMethod("exit").invoke(null) }
        if (!saved) System.err.println("${APP_DISPLAY_NAME} 未能保存关闭时的最终记录，请检查存储空间。")
        Reference.reachabilityFence(storageLocation)
        kotlin.system.exitProcess(if (saved && !failed) 0 else 1)
    }
}

private val smallWindowIcon by lazy {
    runCatching {
        DesktopStartup::class.java.getResourceAsStream("/mangaflow-32.png")?.use { ImageIO.read(it) }
    }.getOrNull()
}

private suspend fun installSmallWindowIcon(window: AwtWindow) {
    val small = withContext(Dispatchers.IO) { smallWindowIcon } ?: return
    val normal = window.iconImages.firstOrNull() ?: return
    // Compose exposes one scalable Painter. An exact-size render of it would otherwise win over
    // the optical small image when AWT asks for a 16, 20 or 24 pixel caption at this monitor's DPI.
    val icon = object : BaseMultiResolutionImage(1, small, normal) {
        override fun getResolutionVariant(width: Double, height: Double): Image {
            val chosen = super.getResolutionVariant(width, height)
            return if (chosen is MultiResolutionImage) chosen.getResolutionVariant(width, height) else chosen
        }
    }
    window.iconImages = listOf(icon)
}

/** Window glass and the nested content must see the same accessibility preferences
 * before choosing a dark or light character palette. */
@Composable
private fun DesktopShellTheme(content: @Composable () -> Unit) {
    MangaMotionProvider {
        MangaFlowTheme { HazeProviders(content) }
    }
}

private enum class DesktopStartTarget { Launcher, Downloads, Updates, Resume }

internal interface WindowsAnimationSettings : StdCallLibrary {
    fun SystemParametersInfoW(action: Int, unused: Int, value: IntByReference, flags: Int): Int
}

private class DesktopStartup(args: Array<String>) {
    val localVideoPath = args.singleOrNull()?.takeUnless { it.startsWith('-') }?.let { path ->
        runCatching { File(path).canonicalFile }.getOrNull()?.takeIf {
            it.isFile && it.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov", "m4v")
        }?.path
    }
    val target = when {
        args.isEmpty() -> DesktopStartTarget.Launcher
        "--after-update" in args -> DesktopStartTarget.Resume
        else -> args.firstNotNullOfOrNull { argument ->
            when (argument.lowercase().removeSuffix("/")) {
                "--open-downloads", "mangaflow://downloads" -> DesktopStartTarget.Downloads
                "--open-updates", "mangaflow://updates" -> DesktopStartTarget.Updates
                else -> null
            }
        } ?: DesktopStartTarget.Resume
    }
    private val firstWindow = AtomicBoolean(true)
    private val ordinary = target == DesktopStartTarget.Launcher && System.getenv("MANGAFLOW_PROFILE_START") != "1"
    private data class Presentation(val instance: HANDLE, val animate: Boolean)
    private val presentation = CompletableFuture.supplyAsync {
        runCatching {
            // Keep a session-local handle until exit. Other instances still open normally.
            val kernel = Kernel32.INSTANCE
            val instance = kernel.CreateMutex(null, false, "Local\\MangaFlow.Desktop.Presentation") ?: return@runCatching null
            val firstProcess = Native.getLastError() != WinError.ERROR_ALREADY_EXISTS
            Presentation(instance, ordinary && firstProcess && windowsClientAnimationsEnabled())
        }.getOrNull()
    }

    fun claimWindow(): Boolean = firstWindow.getAndSet(false)

    // A slow Windows settings read must not become a permanent "skip" decision.
    fun launchDecision(): Boolean? = when {
        !ordinary -> false
        !presentation.isDone -> null
        else -> presentation.getNow(null)?.animate == true
    }

    suspend fun awaitLaunchDecision(): Boolean = withContext(Dispatchers.IO) {
        presentation.get()?.animate == true
    }

    fun loadAtlas() = runCatching {
        val bytes = javaClass.getResourceAsStream("/kayo_opening.webp")?.use { it.readBytes() }
            ?: return@runCatching null
        org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
    }.getOrNull()

    fun close() {
        presentation.thenAccept { it?.let { result -> Kernel32.INSTANCE.CloseHandle(result.instance) } }
    }
}

private fun windowsClientAnimationsEnabled(): Boolean = runCatching {
    val value = IntByReference()
    val settings = Native.load("user32", WindowsAnimationSettings::class.java)
    val success = settings.SystemParametersInfoW(0x1042 /* SPI_GETCLIENTAREAANIMATION */, 0, value, 0)
    success == 0 || value.value != 0 // Shared motion preferences still apply if the OS query is unavailable.
}.getOrDefault(true)

private data class DesktopWindowBounds(val x: Int, val y: Int, val width: Int, val height: Int) {
    fun rectangle() = Rectangle(x, y, width, height)
}
private data class DesktopWorkArea(val id: String, val bounds: Rectangle)
private data class DesktopWindowSnapshot(
    val size: DpSize,
    val position: WindowPosition,
    val placement: WindowPlacement,
    val minimized: Boolean,
)
private fun WindowState.desktopSnapshot() = DesktopWindowSnapshot(size, position, placement, isMinimized)

/** Compose 1.12 maps these window units directly to AWT coordinates; never apply image-pixel scale. */
private fun desktopWorkAreas(): List<DesktopWorkArea> = runCatching {
    val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
    val primary = environment.defaultScreenDevice
    environment.screenDevices.sortedBy { if (it == primary) 0 else 1 }.mapNotNull { device ->
        val configuration = device.defaultConfiguration
        val bounds = Rectangle(configuration.bounds)
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
        bounds.x += insets.left
        bounds.y += insets.top
        bounds.width -= insets.left + insets.right
        bounds.height -= insets.top + insets.bottom
        if (bounds.width > 0 && bounds.height > 0) DesktopWorkArea(device.iDstring, bounds) else null
    }
}.getOrDefault(emptyList())

private fun List<DesktopWorkArea>.bestFor(bounds: DesktopWindowBounds): DesktopWorkArea? =
    maxByOrNull { area ->
        val intersection = area.bounds.intersection(bounds.rectangle())
        intersection.width.coerceAtLeast(0).toLong() * intersection.height.coerceAtLeast(0)
    }?.takeIf { it.bounds.intersects(bounds.rectangle()) } ?: firstOrNull()

private fun Rectangle.initialWindowBounds(): DesktopWindowBounds {
    val w = (width * .85).roundToInt().coerceIn(minOf(960, width), minOf(1480, width))
    val h = (height * .87).roundToInt().coerceIn(minOf(600, height), minOf(1000, height))
    return DesktopWindowBounds(x + (width - w) / 2, y + (height - h) / 2, w, h)
}

private fun restoreWindowBounds(preferences: Preferences): DesktopWindowBounds? {
    val areas = desktopWorkAreas()
    if (areas.isEmpty()) return null
    return runCatching {
        val hasPosition = preferences.contains("normalX") && preferences.contains("normalY")
        val stored = DesktopWindowBounds(
            preferences.getInt("normalX"), preferences.getInt("normalY"),
            preferences.getInt("normalWidth", 1120).coerceAtLeast(320),
            preferences.getInt("normalHeight", 800).coerceAtLeast(320),
        )
        val area = areas.firstOrNull { it.id == preferences.getString("monitor") }
            ?: if (hasPosition) areas.bestFor(stored)!! else areas.first()
        val work = area.bounds
        val initial = work.initialWindowBounds()
        val width = if (preferences.contains("normalWidth")) stored.width.coerceIn(minOf(320, work.width), work.width)
            else initial.width
        val height = if (preferences.contains("normalHeight")) stored.height.coerceIn(minOf(320, work.height), work.height)
            else initial.height
        val x = if (hasPosition) stored.x.coerceIn(work.x, work.x + work.width - width)
            else work.x + (work.width - width) / 2
        val y = if (hasPosition) stored.y.coerceIn(work.y, work.y + work.height - height)
            else work.y + (work.height - height) / 2
        DesktopWindowBounds(x, y, width, height)
    }.getOrElse {
        areas.first().bounds.initialWindowBounds()
    }
}

private class DesktopWindowPreferences(context: PlatformContext) {
    private val disk = context.getSharedPreferences("mangaflow_desktop_window")
    private var normalBounds = restoreWindowBounds(disk)
    private var currentBounds = normalBounds
    private var maximized = runCatching { disk.getBoolean("maximized") }.getOrDefault(false)
    val initialSize = normalBounds?.let { DpSize(it.width.dp, it.height.dp) } ?: DpSize(1120.dp, 800.dp)
    val initialPosition = normalBounds?.let { WindowPosition(it.x.dp, it.y.dp) } ?: WindowPosition.PlatformDefault
    val initialPlacement = if (maximized) WindowPlacement.Maximized else WindowPlacement.Floating

    fun capture(snapshot: DesktopWindowSnapshot) {
        if (snapshot.minimized) return
        maximized = snapshot.placement == WindowPlacement.Maximized
        val width = snapshot.size.width.value
        val height = snapshot.size.height.value
        val position = snapshot.position
        if (!width.isFinite() || !height.isFinite() || width < 320 || height < 320 ||
            !position.isSpecified || !position.x.value.isFinite() || !position.y.value.isFinite()) return
        val bounds = DesktopWindowBounds(position.x.value.roundToInt(), position.y.value.roundToInt(),
            width.roundToInt(), height.roundToInt())
        currentBounds = bounds
        // Maximized resize events must never overwrite the restore rectangle.
        if (snapshot.placement == WindowPlacement.Floating) normalBounds = bounds
    }

    fun save() {
        runCatching {
            val edit = disk.edit().putBoolean("maximized", maximized)
            normalBounds?.let { bounds ->
                edit.putInt("normalX", bounds.x).putInt("normalY", bounds.y)
                    .putInt("normalWidth", bounds.width).putInt("normalHeight", bounds.height)
            }
            currentBounds?.let { bounds -> desktopWorkAreas().bestFor(bounds)?.let { edit.putString("monitor", it.id) } }
            // Existing preference draining covers normal close and installer handoff.
            edit.apply()
        }.onFailure { System.err.println("${APP_DISPLAY_NAME} 未能保存窗口布局。") }
    }
}
