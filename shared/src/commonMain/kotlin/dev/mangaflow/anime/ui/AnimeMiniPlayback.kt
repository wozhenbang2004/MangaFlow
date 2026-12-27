package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimePlaybackPresentation
import dev.mangaflow.anime.player.AnimePlayer
import dev.mangaflow.anime.player.AnimePlayerCapability
import dev.mangaflow.anime.player.AnimePlayerPhase
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.anime.player.AnimePlayerSurface
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.storage.getSharedPreferences
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.ui.DesktopMenuAction
import dev.mangaflow.ui.DesktopMoreButton
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.metricSlotWidth
import dev.mangaflow.ui.motion.MotionIconButton
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The root keeps the content in one composition while adding or removing a dock beside it. */
@Composable
internal fun AnimeMiniPlaybackHost(controller: AnimeController?, reading: Boolean, content: @Composable () -> Unit) {
    val mode = controller?.playbackPresentation?.collectAsStateWithLifecycle()?.value
    val player = controller?.takeIf {
        mode == AnimePlaybackPresentation.FLOATING || mode == AnimePlaybackPresentation.DOCKED
    }?.player
    val playback = player?.state?.collectAsStateWithLifecycle()
    val compact by remember(playback) { derivedStateOf { playback?.value?.let(::AnimeMiniSnapshot) } }
    val pipFeedbackOwner = mode?.let { presentation ->
        compact?.takeUnless { it.systemPip }?.let { panel ->
            panel.assetKey?.let { asset ->
                AnimeMiniPipOwner(AnimeMiniPipTarget(panel.sessionGeneration, asset), presentation)
            }
        }
    }
    var pipFeedback by remember(player, mode) { mutableStateOf<AnimeMiniPipFeedback?>(null) }
    LaunchedEffect(pipFeedback, pipFeedbackOwner) {
        val receipt = pipFeedback ?: return@LaunchedEffect
        if (receipt.owner == pipFeedbackOwner) delay(3_200L)
        if (pipFeedback === receipt) pipFeedback = null
    }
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
        if (player != null && controller != null && panel != null && mode != null &&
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
                    val resizeCorners = !bottomDock && !sideDock && width >= 142.dp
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
                        .then(drag).padding(horizontal = if (resizeCorners) 38.dp else 12.dp, vertical = 7.dp)) {
                        val message = pipFeedback?.takeIf { it.owner == pipFeedbackOwner }?.message
                        AnimeMiniCaption(controller, player, feedback = message)
                    }
                    val alternate = mode == AnimePlaybackPresentation.DOCKED
                    val compactFloating = platformKind == PlatformKind.ANDROID && mode == AnimePlaybackPresentation.FLOATING
                    val windowsFloating = windowsPlatform && mode == AnimePlaybackPresentation.FLOATING
                    val pipOwner = pipFeedbackOwner?.takeIf { it.target == panel.pipTarget }
                    fun changeWindowsMode(next: AnimePlaybackPresentation) {
                        val current = player.state.value
                        if (controller.playbackPresentation.value == AnimePlaybackPresentation.FLOATING &&
                            current.sessionGeneration == panel.sessionGeneration && current.assetKey == panel.assetKey &&
                            !current.inPictureInPicture) controller.setCompactPlaybackPresentation(next)
                    }
                    val windowModes: (@Composable () -> Unit)? = if (windowsFloating) ({
                        key(panel.sessionGeneration, panel.assetKey) {
                            DesktopMoreButton(
                                listOf(
                                    DesktopMenuAction("阅读时停靠", icon = Icons.Outlined.ViewSidebar) {
                                        changeWindowsMode(AnimePlaybackPresentation.DOCKED)
                                    },
                                    DesktopMenuAction("独立置顶小窗", icon = Icons.Outlined.PictureInPictureAlt) {
                                        changeWindowsMode(AnimePlaybackPresentation.DETACHED)
                                    },
                                ),
                                label = "小窗模式", triggerTint = Color.White,
                            )
                        }
                    }) else null
                    // Use the larger targets where they fit without taking over the top drag strip.
                    val compactControlHeight = if (compactFloating) (height - 36.dp).coerceIn(34.dp, 44.dp) else null
                    AnimeMiniTransport(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                        player = player,
                        controller = controller, presentation = mode,
                        onRestore = controller::requestFullPlaybackView,
                        onClose = controller::closePlayback,
                        secondary = if (!compactFloating && !windowsFloating) MiniPlaybackAction(
                            if (alternate) "取消阅读停靠" else "阅读时停靠", Icons.Outlined.ViewSidebar,
                            { controller.setCompactPlaybackPresentation(if (alternate) AnimePlaybackPresentation.FLOATING
                                else AnimePlaybackPresentation.DOCKED) }) else null,
                        external = if (desktop && !windowsFloating) MiniPlaybackAction("独立置顶小窗", Icons.Outlined.PictureInPictureAlt,
                            { controller.setCompactPlaybackPresentation(AnimePlaybackPresentation.DETACHED) })
                        else if (!desktop && !compactFloating && pipOwner != null)
                            MiniPlaybackAction("系统画中画", Icons.Outlined.PictureInPictureAlt) {
                                val current = player.state.value
                                // An outdated tap must never start PiP or write feedback for a different
                                // media or presentation. OPENING -> READY of the same request is valid.
                                if (pipOwner.owns(current, controller.playbackPresentation.value)) {
                                    if (pipFeedback?.owner == pipOwner) pipFeedback = null
                                    if (!current.inPictureInPicture) {
                                        if (current.miniPipTarget() != pipOwner.target) {
                                            pipFeedback = AnimeMiniPipFeedback(pipOwner, "播放状态已变化，请重试画中画")
                                        } else {
                                            player.enterPictureInPicture()
                                            // The Android command runs on Main.immediate and refusal publishes
                                            // a non-fatal notice. Never attribute an older notice to this tap.
                                            val result = player.state.value
                                            if (pipOwner.owns(result, controller.playbackPresentation.value) &&
                                                !result.inPictureInPicture) {
                                                val message = result.notice?.takeUnless { it == current.notice }
                                                    ?: "画中画未开启，请重试"
                                                pipFeedback = AnimeMiniPipFeedback(pipOwner, message)
                                            }
                                        }
                                    }
                                }
                            }
                        else null,
                        compactControlHeight = compactControlHeight, windowModes = windowModes,
                    )
                    if (resizeCorners) {
                        val frameGeometry = MiniResizeGeometry(
                            width.value, rangeX.value * horizontal, rangeY.value * vertical,
                            availableWidth.value, availableHeight.value, aspect,
                        )
                        val applyResize: (Float, Float, Float) -> Unit = { nextWidth, nextX, nextY ->
                            widthDp = nextWidth
                            horizontal = nextX
                            vertical = nextY
                        }
                        val lightGrips = compactFloating || windowsFloating
                        MiniResizeCorner(Modifier.align(Alignment.TopStart), true, direction, frameGeometry,
                            applyResize, savePlacement, compactGrip = lightGrips)
                        MiniResizeCorner(Modifier.align(Alignment.TopEnd), false, direction, frameGeometry,
                            applyResize, savePlacement, compactGrip = lightGrips)
                    }
                }
            }
        }
    }
}

private data class MiniResizeGeometry(
    val width: Float, val left: Float, val top: Float,
    val availableWidth: Float, val availableHeight: Float, val aspect: Float,
)

/** The top grip keeps the opposite bottom corner anchored in the enclosing page. */
@Composable
private fun MiniResizeCorner(
    modifier: Modifier,
    atStart: Boolean,
    direction: LayoutDirection,
    frame: MiniResizeGeometry,
    onResize: (width: Float, horizontal: Float, vertical: Float) -> Unit,
    onDone: () -> Unit,
    compactGrip: Boolean,
) {
    val geometry by rememberUpdatedState(frame)
    val applyResize by rememberUpdatedState(onResize)
    val finish by rememberUpdatedState(onDone)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val sign = if (direction == LayoutDirection.Ltr) 1 else -1
    val atLeft = atStart == (direction == LayoutDirection.Ltr)
    val label = if (atLeft) "拖动左上角调整小窗大小" else "拖动右上角调整小窗大小"
    Box(
        modifier.size(36.dp).pointerHoverIcon(PointerIcon.Crosshair)
            .then(if (compactGrip) Modifier.semantics { contentDescription = label } else Modifier)
            .onGloballyPositioned { coordinates = it }
            .pointerInput(atStart, sign) {
                var start: Offset? = null
                var initial = geometry
                detectDragGestures(
                    onDragStart = { point ->
                        initial = geometry
                        start = coordinates?.takeIf { it.isAttached }?.localToRoot(point)
                    },
                    onDragEnd = { finish(); start = null },
                    onDragCancel = { finish(); start = null },
                ) { change, _ ->
                    val anchor = start ?: return@detectDragGestures
                    val position = coordinates?.takeIf { it.isAttached }?.localToRoot(change.position)
                        ?: return@detectDragGestures
                    change.consume()
                    val delta = position - anchor
                    val dx = delta.x.toDp().value * sign * if (atStart) -1 else 1
                    val dy = -delta.y.toDp().value * initial.aspect
                    val growth = if (abs(dx) >= abs(dy)) dx else dy
                    val right = initial.left + initial.width
                    val bottom = initial.top + initial.width / initial.aspect
                    val capacity = minOf(if (atStart) right else initial.availableWidth - initial.left,
                        bottom * initial.aspect, 550f).coerceAtLeast(1f)
                    val nextWidth = (initial.width + growth).coerceIn(minOf(164f, capacity), capacity)
                    val nextLeft = if (atStart) right - nextWidth else initial.left
                    val nextTop = bottom - nextWidth / initial.aspect
                    val availableX = initial.availableWidth - nextWidth
                    val availableY = initial.availableHeight - nextWidth / initial.aspect
                    applyResize(nextWidth, if (availableX > 0f) (nextLeft / availableX).coerceIn(0f, 1f) else 0f,
                        if (availableY > 0f) (nextTop / availableY).coerceIn(0f, 1f) else 0f)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (compactGrip) {
            Box(Modifier.size(11.dp, 2.dp).rotate(if (atLeft) 45f else -45f)
                .background(Color.White.copy(alpha = .68f), CircleShape))
        } else Box(Modifier.size(24.dp).background(Color.Black.copy(alpha = .48f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.OpenInFull, label,
                Modifier.size(14.dp).rotate(if (atLeft) 90f else 0f), tint = Color(0xFFDCE8FF))
        }
    }
}

private data class AnimeMiniPipTarget(val sessionGeneration: Long, val assetKey: String)

private data class AnimeMiniPipOwner(
    val target: AnimeMiniPipTarget,
    val presentation: AnimePlaybackPresentation,
) {
    fun owns(state: AnimePlayerState, mode: AnimePlaybackPresentation): Boolean =
        presentation == mode && target.sessionGeneration == state.sessionGeneration && target.assetKey == state.assetKey
}

private class AnimeMiniPipFeedback(val owner: AnimeMiniPipOwner, val message: String)

/** OPENING and READY own a native request; openNow publishes its asset key with that state. */
private fun AnimePlayerState.miniPipTarget(): AnimeMiniPipTarget? {
    if (inPictureInPicture || AnimePlayerCapability.PICTURE_IN_PICTURE !in capabilities ||
        (phase != AnimePlayerPhase.OPENING && phase != AnimePlayerPhase.READY)) return null
    return assetKey?.let { AnimeMiniPipTarget(sessionGeneration, it) }
}

private data class AnimeMiniSnapshot(
    val phase: AnimePlayerPhase,
    val aspect: Float,
    val systemPip: Boolean,
    val pipTarget: AnimeMiniPipTarget?,
    val sessionGeneration: Long,
    val assetKey: String?,
    val episodeId: String?,
) {
    constructor(state: dev.mangaflow.anime.player.AnimePlayerState) : this(
        state.phase,
        ((state.videoWidth ?: 16).coerceAtLeast(1).toFloat() / (state.videoHeight ?: 9).coerceAtLeast(1))
            .coerceIn(1f, 2.4f),
        state.inPictureInPicture,
        state.miniPipTarget(),
        state.sessionGeneration,
        state.assetKey,
        state.episodeId,
    )
}

internal class MiniPlaybackAction(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val click: () -> Unit,
)

/** Don't label the visible video with a different episode still being resolved.
 * Only this small readout follows whole-second changes, never the drag surface. */
@Composable
internal fun AnimeMiniCaption(controller: AnimeController, player: AnimePlayer, feedback: String? = null) {
    val screen = controller.state.collectAsStateWithLifecycle()
    val playback = player.state.collectAsStateWithLifecycle()
    val title by remember(screen) { derivedStateOf { screen.value.detail?.subject?.title } }
    val failed by remember(playback) { derivedStateOf { playback.value.phase == AnimePlayerPhase.ERROR } }
    val episode by remember(controller, screen, playback) { derivedStateOf {
        screen.value.detail?.subject?.id?.let { controller.currentPlaybackEpisode(it, playback.value.episodeId) }
    } }
    val caption = remember(episode, title, failed) {
        val label = episode?.let(::animeEpisodeLabel)
        when {
            failed -> "播放中断 · 返回重试"
            label == null -> "番剧播放"
            else -> listOfNotNull(label, title).distinct().joinToString(" · ")
        }
    }
    val seconds by remember(playback) { derivedStateOf {
        playback.value.takeIf { it.phase == AnimePlayerPhase.READY || it.ended }?.positionMs
            ?.takeIf { it >= 0L }?.div(1_000L)
    } }
    val hours by remember(playback) { derivedStateOf {
        playback.value.durationMs >= 3_600_000L || playback.value.positionMs >= 3_600_000L
    } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val style = mangaMetricValueStyle()
        val width = metricSlotWidth(if (hours) "88:88:88" else "88:88", style) + 3.dp
        val showTime = feedback == null && maxWidth >= width + 74.dp * LocalDensity.current.fontScale
        val clock = seconds.takeIf { showTime }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(feedback ?: caption, Modifier.weight(1f), color = Color.White, maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            if (clock != null) Text(animeTime(clock * 1_000L), Modifier.width(width), color = Color.White,
                style = style, maxLines = 1)
        }
    }
}

@Composable
internal fun AnimeMiniTransport(
    player: AnimePlayer,
    controller: AnimeController,
    presentation: AnimePlaybackPresentation,
    onRestore: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    secondary: MiniPlaybackAction? = null,
    external: MiniPlaybackAction? = null,
    compactControlHeight: Dp? = null,
    windowModes: (@Composable () -> Unit)? = null,
) {
    val observed = player.state.collectAsStateWithLifecycle()
    val playWhenReady by remember(observed) { derivedStateOf { observed.value.playWhenReady } }
    val owner = remember(observed) { derivedStateOf { AnimeMiniSnapshot(observed.value) } }.value
    fun ownsControls(current: AnimePlayerState) = controller.playbackPresentation.value == presentation &&
        current.sessionGeneration == owner.sessionGeneration && current.assetKey == owner.assetKey && current.episodeId == owner.episodeId &&
        !current.inPictureInPicture && current.phase != AnimePlayerPhase.IDLE && current.phase != AnimePlayerPhase.RELEASED
    fun guarded(action: () -> Unit): () -> Unit = {
        if (ownsControls(player.state.value)) action()
    }
    val ended = owner.phase == AnimePlayerPhase.ENDED
    val failed = owner.phase == AnimePlayerPhase.ERROR
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        // Retire only old hit targets on a line/episode change. Keep the native
        // surface and the floating position alive through that change.
        key(presentation, owner.sessionGeneration, owner.assetKey, owner.episodeId) {
            Row(modifier.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .93f)))),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                val bounds = Modifier.weight(1f, fill = false).widthIn(max = 64.dp).height(compactControlHeight ?: 38.dp)
                fun toggle() {
                    val current = player.state.value
                    if (!ownsControls(current) || !current.canUseMiniTransport() || current.ended != ended) return
                    if (current.ended || !current.playWhenReady) player.play() else player.pause()
                }
                if (!failed && owner.assetKey != null) MiniPlaybackButton(MiniPlaybackAction(
                    if (ended) "重播" else if (playWhenReady) "暂停" else "继续播放",
                    if (ended) Icons.Outlined.Replay else if (playWhenReady) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    ::toggle), bounds)
                secondary?.let { MiniPlaybackButton(MiniPlaybackAction(it.label, it.icon, guarded(it.click)), bounds) }
                external?.let { MiniPlaybackButton(MiniPlaybackAction(it.label, it.icon, guarded(it.click)), bounds) }
                MiniPlaybackButton(MiniPlaybackAction(if (failed) "返回完整播放器处理播放中断" else "返回完整播放器",
                    Icons.Outlined.FitScreen, guarded(onRestore)), bounds)
                windowModes?.invoke()
                MiniPlaybackButton(MiniPlaybackAction("停止播放", Icons.Outlined.Close, guarded(onClose)), bounds)
            }
        }
    }
}

private fun AnimePlayerState.canUseMiniTransport(): Boolean =
    assetKey != null && !inPictureInPicture && phase != AnimePlayerPhase.IDLE &&
        phase != AnimePlayerPhase.RELEASED && phase != AnimePlayerPhase.ERROR

@Composable
private fun MiniPlaybackButton(action: MiniPlaybackAction, modifier: Modifier) {
    MotionIconButton(onClick = action.click, modifier = modifier, tooltip = action.label) {
        Icon(action.icon, action.label, Modifier.size(18.dp))
    }
}
