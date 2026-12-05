package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimePlaybackPresentation
import dev.mangaflow.anime.player.AnimePlayer
import dev.mangaflow.anime.player.AnimePlayerCapability
import dev.mangaflow.anime.player.AnimePlayerPhase
import dev.mangaflow.anime.player.AnimePlayerSurface
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.storage.getSharedPreferences
import dev.mangaflow.ui.motion.MotionIconButton
import kotlin.math.roundToInt

/** The root keeps the content in one composition while adding or removing a dock beside it. */
@Composable
internal fun AnimeMiniPlaybackHost(controller: AnimeController?, reading: Boolean, content: @Composable () -> Unit) {
    val mode = controller?.playbackPresentation?.collectAsStateWithLifecycle()?.value
    val player = controller?.takeIf {
        mode == AnimePlaybackPresentation.FLOATING || mode == AnimePlaybackPresentation.DOCKED
    }?.player
    val playback = player?.state?.collectAsStateWithLifecycle()
    val compact by remember(playback) { derivedStateOf { playback?.value?.let(::AnimeMiniSnapshot) } }
    val window = LocalMangaContext.current
    val preferences = remember(window) { window.getSharedPreferences("mangaflow_anime_mini") }
    val desktop = platformKind == PlatformKind.DESKTOP
    var widthDp by remember(preferences, desktop) {
        mutableFloatStateOf(preferences.getFloat("width", if (desktop) 310f else 208f)
            .takeIf(Float::isFinite)?.coerceIn(164f, 550f) ?: 208f)
    }
    var horizontal by remember(preferences) {
        mutableFloatStateOf(preferences.getFloat("x", 1f).takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 1f)
    }
    var vertical by remember(preferences) {
        mutableFloatStateOf(preferences.getFloat("y", 1f).takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 1f)
    }
    val savePlacement = {
        preferences.edit().putFloat("width", widthDp).putFloat("x", horizontal).putFloat("y", vertical).commit()
        Unit
    }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panel = compact
        val sideDock = panel != null && !panel.systemPip && mode == AnimePlaybackPresentation.DOCKED && reading &&
            desktop && maxWidth >= 760.dp
        val bottomDock = panel != null && !panel.systemPip && mode == AnimePlaybackPresentation.DOCKED && reading && !sideDock
        val availableWidth = (maxWidth - insets.calculateStartPadding(direction) - insets.calculateEndPadding(direction) -
            16.dp).coerceAtLeast(1.dp)
        val availableHeight = (maxHeight - insets.calculateTopPadding() - insets.calculateBottomPadding() - 16.dp)
            .coerceAtLeast(1.dp)
        val aspect = panel?.aspect ?: 16f / 9f
        val candidateWidth = if (bottomDock) availableWidth else widthDp.dp.coerceAtMost(availableWidth)
        val dockedHeightLimit = if (bottomDock) availableHeight * .39f else availableHeight
        val width = candidateWidth.coerceAtMost(dockedHeightLimit * aspect)
        val height = width / aspect
        val contentInsets = when {
            sideDock -> PaddingValues(end = width + 16.dp)
            bottomDock -> PaddingValues(bottom = height + 12.dp + insets.calculateBottomPadding())
            else -> PaddingValues()
        }
        // One Box owns the reading content throughout the dock transition.
        Box(Modifier.fillMaxSize().padding(contentInsets)) { content() }
        if (player != null && controller != null && panel != null &&
            panel.phase != AnimePlayerPhase.IDLE && panel.phase != AnimePlayerPhase.RELEASED) {
            val marginStart = insets.calculateStartPadding(direction) + 8.dp
            val marginTop = insets.calculateTopPadding() + 8.dp
            val rangeX = (availableWidth - width).coerceAtLeast(0.dp)
            val rangeY = (availableHeight - height).coerceAtLeast(0.dp)
            val frame = when {
                panel.systemPip -> Modifier.fillMaxSize().align(Alignment.Center)
                sideDock -> Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(width, height)
                bottomDock -> Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = insets.calculateBottomPadding() + 8.dp).size(width, height)
                else -> Modifier.align(Alignment.TopStart).offset(marginStart + rangeX * horizontal,
                    marginTop + rangeY * vertical).size(width, height)
            }
            Box(frame.clip(RoundedCornerShape(if (panel.systemPip) 0.dp else 14.dp)).background(Color.Black)) {
                AnimePlayerSurface(player, Modifier.fillMaxSize())
                if (!panel.systemPip) {
                    val drag = if (sideDock || bottomDock) Modifier else Modifier.pointerInput(rangeX, rangeY) {
                        val maxX = rangeX.toPx()
                        val maxY = rangeY.toPx()
                        detectDragGestures(onDragEnd = savePlacement, onDragCancel = savePlacement) { change, delta ->
                            change.consume()
                            if (maxX > 0f) horizontal = (horizontal + delta.x / maxX * if (direction ==
                                    androidx.compose.ui.unit.LayoutDirection.Rtl) -1 else 1).coerceIn(0f, 1f)
                            if (maxY > 0f) vertical = (vertical + delta.y / maxY).coerceIn(0f, 1f)
                        }
                    }
                    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().heightIn(min = 36.dp)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .78f), Color.Transparent)))
                        .then(drag).padding(horizontal = 12.dp, vertical = 7.dp)) {
                        Text(controller.state.collectAsStateWithLifecycle().value.detail?.subject?.title ?: "番剧播放",
                            color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall)
                    }
                    val alternate = mode == AnimePlaybackPresentation.DOCKED
                    AnimeMiniTransport(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                        player = player,
                        onRestore = controller::requestFullPlaybackView,
                        onClose = controller::closePlayback,
                        secondary = MiniPlaybackAction(
                            if (alternate) "取消阅读停靠" else "阅读时停靠", Icons.Outlined.ViewSidebar,
                            { controller.setCompactPlaybackPresentation(if (alternate) AnimePlaybackPresentation.FLOATING
                                else AnimePlaybackPresentation.DOCKED) }),
                        external = if (desktop) MiniPlaybackAction("独立置顶小窗", Icons.Outlined.PictureInPictureAlt,
                            { controller.setCompactPlaybackPresentation(AnimePlaybackPresentation.DETACHED) })
                        else if (AnimePlayerCapability.PICTURE_IN_PICTURE in panel.capabilities)
                            MiniPlaybackAction("系统画中画", Icons.Outlined.PictureInPictureAlt, player::enterPictureInPicture)
                        else null,
                    )
                    if (!bottomDock && !sideDock && width >= 174.dp) Box(
                        Modifier.align(Alignment.TopEnd).size(36.dp).pointerInput(availableWidth) {
                            val maxDp = availableWidth.value.coerceAtLeast(164f).coerceAtMost(550f)
                            detectDragGestures(onDragEnd = savePlacement, onDragCancel = savePlacement) { change, delta ->
                                change.consume()
                                widthDp = (widthDp + (delta.x * .7f + delta.y * .3f).toDp().value).coerceIn(164f, maxDp)
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.OpenInFull, "拖动调整小窗大小", Modifier.size(15.dp), tint = Color.White)
                    }
                }
            }
        }
    }
}

private data class AnimeMiniSnapshot(
    val phase: AnimePlayerPhase,
    val aspect: Float,
    val systemPip: Boolean,
    val capabilities: Set<AnimePlayerCapability>,
) {
    constructor(state: dev.mangaflow.anime.player.AnimePlayerState) : this(
        state.phase,
        ((state.videoWidth ?: 16).coerceAtLeast(1).toFloat() / (state.videoHeight ?: 9).coerceAtLeast(1))
            .coerceIn(1f, 2.4f),
        state.inPictureInPicture,
        state.capabilities,
    )
}

internal class MiniPlaybackAction(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val click: () -> Unit,
)

@Composable
internal fun AnimeMiniTransport(
    player: AnimePlayer,
    onRestore: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    secondary: MiniPlaybackAction? = null,
    external: MiniPlaybackAction? = null,
) {
    val observed = player.state.collectAsStateWithLifecycle()
    val playWhenReady by remember(observed) { derivedStateOf { observed.value.playWhenReady } }
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Row(modifier.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .93f)))),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            fun toggle() {
                if (player.state.value.playWhenReady) player.pause() else player.play()
            }
            MiniPlaybackButton(MiniPlaybackAction(if (playWhenReady) "暂停" else "继续播放",
                if (playWhenReady) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, ::toggle))
            secondary?.let { MiniPlaybackButton(it) }
            external?.let { MiniPlaybackButton(it) }
            MiniPlaybackButton(MiniPlaybackAction("返回完整播放器", Icons.Outlined.FitScreen, onRestore))
            MiniPlaybackButton(MiniPlaybackAction("停止播放", Icons.Outlined.Close, onClose))
        }
    }
}

@Composable
private fun MiniPlaybackButton(action: MiniPlaybackAction) {
    MotionIconButton(onClick = action.click, modifier = Modifier.size(34.dp), tooltip = action.label) {
        Icon(action.icon, action.label, Modifier.size(18.dp))
    }
}
