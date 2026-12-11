package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import dev.mangaflow.MangaApplicationServices
import dev.mangaflow.anime.AnimePlaybackPresentation
import dev.mangaflow.anime.player.AnimePlayerSurface
import dev.mangaflow.anime.player.LocalWindowsVideoOwner
import dev.mangaflow.anime.player.usesWindowsVulkanPresentation
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.getSharedPreferences
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.GraphicsDevice
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.Toolkit
import kotlin.math.roundToInt
import kotlin.math.abs

/** A separate top-level Windows surface whose lifetime is independent of the main navigation. */
@OptIn(FlowPreview::class)
@Composable
fun ApplicationScope.DesktopAnimePictureInPicture(context: PlatformContext, onRestoreWindow: () -> Unit) {
    val services = remember(context) { MangaApplicationServices.get(context) }
    val controller by services.initializedAnimeController.collectAsState()
    val owner = controller ?: return
    val presentation by owner.playbackPresentation.collectAsState()
    if (presentation != AnimePlaybackPresentation.DETACHED) return
    val preferences = remember(context) { context.getSharedPreferences("mangaflow_desktop_pip") }
    val bounds = remember(preferences) {
        val devices = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val stored = Rectangle(preferences.getInt("x", Int.MIN_VALUE), preferences.getInt("y", Int.MIN_VALUE),
            preferences.getInt("width", 408).coerceIn(224, 1200),
            preferences.getInt("height", 254).coerceIn(144, 900))
        val config = devices.screenDevices.firstOrNull { device ->
            device.defaultConfiguration.bounds.contains(stored.x, stored.y)
        }?.defaultConfiguration ?: devices.defaultScreenDevice.defaultConfiguration
        val work = Rectangle(config.bounds)
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(config)
        work.x += insets.left
        work.y += insets.top
        work.width -= insets.left + insets.right
        work.height -= insets.top + insets.bottom
        val width = stored.width.coerceAtMost(work.width.coerceAtLeast(1))
        val height = stored.height.coerceAtMost(work.height.coerceAtLeast(1))
        val maxX = (work.x + work.width - width).coerceAtLeast(work.x)
        val maxY = (work.y + work.height - height).coerceAtLeast(work.y)
        Rectangle(
            (stored.x.takeUnless { it == Int.MIN_VALUE } ?: (maxX - 24)).coerceIn(work.x, maxX),
            (stored.y.takeUnless { it == Int.MIN_VALUE } ?: (maxY - 24)).coerceIn(work.y, maxY),
            width, height,
        )
    }
    val state = rememberWindowState(size = DpSize(bounds.width.dp, bounds.height.dp),
        position = WindowPosition.Absolute(bounds.x.dp, bounds.y.dp))
    fun saveBounds() {
        val position = state.position as? WindowPosition.Absolute ?: return
        preferences.edit().putInt("x", position.x.value.roundToInt()).putInt("y", position.y.value.roundToInt())
            .putInt("width", state.size.width.value.roundToInt()).putInt("height", state.size.height.value.roundToInt()).commit()
    }
    LaunchedEffect(state) {
        snapshotFlow { state.position to state.size }.debounce(250).collect { saveBounds() }
    }
    DisposableEffect(state) { onDispose { saveBounds() } }
    val screen by owner.state.collectAsState()
    val player = owner.player
    val transparentVideo = remember(player, bounds) {
        val graphics = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val device = graphics.screenDevices.firstOrNull {
            it.defaultConfiguration.bounds.contains(bounds.x, bounds.y)
        } ?: graphics.defaultScreenDevice
        player.usesWindowsVulkanPresentation() &&
            device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)
    }
    Window(
        onCloseRequest = owner::closePlayback,
        state = state,
        alwaysOnTop = true,
        undecorated = true,
        transparent = transparentVideo,
        title = screen.detail?.subject?.title?.let { "$it · 画中画" } ?: "Kayo · 画中画",
    ) {
        val nativeWindow = window
        DisposableEffect(nativeWindow) {
            nativeWindow.minimumSize = Dimension(224, 144)
            val previousRefresh = context.playbackDisplayRefreshHz
            val detachedRefresh: () -> Double? = {
                nativeWindow.graphicsConfiguration?.device?.displayMode?.refreshRate
                    ?.takeIf { it in 20..480 }?.toDouble()
            }
            context.playbackDisplayRefreshHz = detachedRefresh
            onDispose {
                if (context.playbackDisplayRefreshHz === detachedRefresh)
                    context.playbackDisplayRefreshHz = previousRefresh
            }
        }
        MaterialTheme {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                CompositionLocalProvider(LocalWindowsVideoOwner provides nativeWindow) {
                    AnimePlayerSurface(player, Modifier.fillMaxSize())
                }
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .heightIn(min = 36.dp).background(Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = .8f), Color.Transparent)))
                    .pointerInput(nativeWindow) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            if (down.type != PointerType.Mouse) return@awaitEachGesture
                            val pointerStart = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
                            val windowStart = nativeWindow.location
                            while (true) {
                                val pointer = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!pointer.pressed) break
                                val point = MouseInfo.getPointerInfo()?.location ?: break
                                val dx = point.x - pointerStart.x
                                val dy = point.y - pointerStart.y
                                if (abs(dx) + abs(dy) >= 4) {
                                    pointer.consume()
                                    nativeWindow.setLocation(windowStart.x + dx, windowStart.y + dy)
                                }
                            }
                        }
                    }) {
                    Text(screen.detail?.subject?.title.orEmpty(),
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                        color = Color.White, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                AnimeMiniTransport(
                    player = player,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    onRestore = { onRestoreWindow(); owner.requestFullPlaybackView() },
                    onClose = owner::closePlayback,
                    secondary = MiniPlaybackAction("放回应用小窗", Icons.Outlined.PictureInPictureAlt) {
                        onRestoreWindow()
                        owner.setCompactPlaybackPresentation(AnimePlaybackPresentation.FLOATING)
                    },
                )
            }
        }
    }
}
