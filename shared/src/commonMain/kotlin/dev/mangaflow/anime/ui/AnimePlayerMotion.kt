package dev.mangaflow.anime.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.mangaflow.anime.player.AnimePlayerPhase
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class AnimeSeekPreview(
    val originMs: Long, val positionMs: Long, val fine: Boolean = false, val keyboard: Boolean = false,
)

/** Absolute media times. The slider, hover label and thumbnail must share one transform. */
internal data class AnimeTimelineWindow(val startMs: Long, val endMs: Long) {
    val range = startMs.toFloat()..endMs.toFloat()

    fun fraction(timeMs: Long): Float =
        ((timeMs - startMs).toDouble() / (endMs - startMs).coerceAtLeast(1L)).toFloat().coerceIn(0f, 1f)

    fun at(fraction: Float): Long =
        startMs + (fraction.coerceIn(0f, 1f).toDouble() * (endMs - startMs)).toLong()

    companion object {
        const val PRECISION_MS = 60_000L

        fun around(positionMs: Long, durationMs: Long): AnimeTimelineWindow {
            val span = minOf(PRECISION_MS, durationMs)
            val start = (positionMs - span / 2).coerceIn(0L, durationMs - span)
            return AnimeTimelineWindow(start, start + span)
        }
    }
}

/** Hover and scrubbing share a single readout on the actual thumb interval. Scrubbing
 * takes precedence on hybrid devices, while Material still owns all input and semantics. */
@Composable
internal fun AnimeTimelineSlot(desktop: Boolean, window: AnimeTimelineWindow, preview: State<AnimeSeekPreview?>,
    modifier: Modifier, loadThumbnail: suspend (Long) -> ImageBitmap?,
    content: @Composable (Modifier) -> Unit) {
    val pointer = remember(preview, desktop, window) { mutableStateOf<Float?>(null) }
    val hover = if (!desktop) Modifier else Modifier.pointerInput(pointer) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse }
                    pointer.value = if (mouse != null && !mouse.pressed && !mouse.previousPressed &&
                        (event.type == PointerEventType.Move || event.type == PointerEventType.Enter)) {
                        val inset = minOf(14.dp.toPx(), size.width / 2f)
                        ((mouse.position.x - inset) / (size.width - 2f * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    } else null
                }
            }
        } finally {
            pointer.value = null
        }
    }
    Box(modifier.then(hover)) {
        content(Modifier.fillMaxWidth())
        AnimeTimelineReadout(preview, pointer, window, loadThumbnail)
    }
}

@Composable
private fun BoxScope.AnimeTimelineReadout(
    preview: State<AnimeSeekPreview?>, pointer: State<Float?>, window: AnimeTimelineWindow,
    loadThumbnail: suspend (Long) -> ImageBitmap?,
) {
    val visible by remember(preview, pointer) { derivedStateOf { preview.value != null || pointer.value != null } }
    if (!visible || window.endMs <= window.startMs) return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val physical = remember(preview, pointer, window, rtl) { derivedStateOf {
        preview.value?.let {
            val logical = window.fraction(it.positionMs)
            if (rtl) 1f - logical else logical
        } ?: pointer.value ?: 0f
    } }
    val label by remember(preview, pointer, rtl, window) { derivedStateOf {
        val edit = preview.value
        val hover = pointer.value ?: 0f
        val position = edit?.positionMs ?: window.at(if (rtl) 1f - hover else hover)
        val delta = edit?.let { it.positionMs - it.originMs } ?: 0L
        val fine = edit?.fine == true
        val time = animeSeekTime(position, fine)
        if (abs(delta) < (if (fine) 100L else 1_000L)) time
        else time + (if (delta > 0L) "  +" else "  −") + animeSeekTime(abs(delta), fine)
    } }
    val keyboard by remember(preview) { derivedStateOf { preview.value?.keyboard } }
    if (keyboard != null) {
        AnimeTimelineThumbnail(null, label, physical,
            hint = if (keyboard == true) "松键定位 · Esc 取消" else "松开定位 · 上滑取消")
        return
    }
    val hoverSample by remember(preview, pointer, rtl, window) { derivedStateOf {
        pointer.value?.takeIf { preview.value == null }?.let { hover ->
            val position = window.at(if (rtl) 1f - hover else hover).coerceAtMost(window.endMs - 1L)
            position / 1_000L * 1_000L
        }
    } }
    val currentLoader by rememberUpdatedState(loadThumbnail)
    var thumbnail by remember(preview, hoverSample) { mutableStateOf<ImageBitmap?>(null) }
    var pending by remember(preview, hoverSample) { mutableStateOf(false) }
    LaunchedEffect(preview, hoverSample) {
        val position = hoverSample ?: return@LaunchedEffect
        delay(160)
        pending = true
        try { thumbnail = currentLoader(position) }
        finally { pending = false }
    }
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.matchParentSize().clearAndSetSemantics { }) {
        if (preview.value != null) return@Canvas
        val inset = minOf(14.dp.toPx(), size.width / 2f)
        val x = inset + (size.width - 2f * inset) * physical.value
        drawLine(colors.onSurfaceVariant.copy(alpha = .76f), Offset(x, center.y - 5.dp.toPx()),
            Offset(x, center.y + 5.dp.toPx()), strokeWidth = 1.5.dp.toPx())
    }
    if (pending || thumbnail != null) {
        AnimeTimelineThumbnail(thumbnail, label, physical)
        return
    }
    Layout(modifier = Modifier.matchParentSize().clearAndSetSemantics { }, content = {
        Text(label, Modifier.background(colors.inverseSurface, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp),
            color = colors.inverseOnSurface, maxLines = 1, style = mangaMetricValueStyle(11.sp, 15.sp),
            overflow = TextOverflow.Ellipsis)
    }) { children, bounds ->
        val chip = children.single().measure(bounds.copy(minWidth = 0, minHeight = 0))
        layout(bounds.maxWidth, bounds.maxHeight) {
            val inset = minOf(14.dp.toPx(), bounds.maxWidth / 2f)
            val x = inset + (bounds.maxWidth - 2f * inset) * physical.value
            chip.place((x - chip.width / 2f).roundToInt().coerceIn(0, bounds.maxWidth - chip.width), 0)
        }
    }
}

@Composable
private fun AnimeTimelineThumbnail(image: ImageBitmap?, time: String, position: State<Float>, hint: String? = null) {
    val density = LocalDensity.current
    val provider = remember(density, position) {
        val insetPx = with(density) { 14.dp.toPx() }
        val gapPx = with(density) { 8.dp.roundToPx() }
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
            ): IntOffset {
                val inset = minOf(insetPx, anchorBounds.width / 2f)
                val x = anchorBounds.left + inset + (anchorBounds.width - inset * 2) * position.value
                return IntOffset(
                    (x - popupContentSize.width / 2f).roundToInt()
                        .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                    (anchorBounds.top - popupContentSize.height - gapPx).coerceAtLeast(0),
                )
            }
        }
    }
    Popup(popupPositionProvider = provider,
        properties = PopupProperties(focusable = false, dismissOnClickOutside = false)) {
        Surface(
            modifier = Modifier.clearAndSetSemantics { },
            color = Color(0xFF10151F), shape = RoundedCornerShape(10.dp), shadowElevation = 8.dp,
        ) {
            Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (hint == null) Box(Modifier.width(176.dp).height(99.dp).background(Color(0xFF07090D)), contentAlignment = Alignment.Center) {
                    if (image != null) Image(image, contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = Modifier.matchParentSize())
                    else CircularProgressIndicator(Modifier.size(16.dp), color = Color(0xFFB7C4D8), strokeWidth = 1.5.dp)
                }
                Text(time, Modifier.padding(top = 4.dp, bottom = 2.dp, start = 6.dp, end = 6.dp), color = Color(0xFFF1F4FA),
                    style = mangaMetricValueStyle(if (hint == null) 12.sp else 14.sp, 18.sp), maxLines = 1)
                if (hint != null) Text(hint, Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color(0xFFB7C4D8), style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

/** The two halves of the play triangle separate into the pause bars around the same centre. */
@Composable
internal fun AnimeTransportGlyph(playing: Boolean, label: String, color: Color, modifier: Modifier) {
    val motion = LocalMotionEnabled.current
    val separation = animateFloatAsState(if (playing) 1f else 0f,
        if (motion) spring(MangaMotion.PressDamping, MangaMotion.PressStiffness) else snap(), label = "play-pause")
    val contour = remember { Path() }
    Canvas(modifier.semantics { contentDescription = label }) {
        val t = separation.value.coerceIn(0f, 1f)
        fun mix(play: Float, pause: Float) = play + (pause - play) * t
        val left = mix(6.4f, 5.4f)
        val leftEdge = mix(12.5f, 10.1f)
        val rightEdge = mix(12.5f, 13.9f)
        val right = mix(20f, 18.6f)
        val top = mix(7.59f, 4f)
        val bottom = 24f - top
        contour.reset()
        contour.moveTo(left, 4f)
        contour.lineTo(leftEdge, top)
        contour.lineTo(leftEdge, bottom)
        contour.lineTo(left, 20f)
        contour.close()
        contour.moveTo(rightEdge, top)
        contour.lineTo(right, mix(12f, 4f))
        contour.lineTo(right, mix(12f, 20f))
        contour.lineTo(rightEdge, bottom)
        contour.close()
        scale(size.minDimension / 24f, pivot = Offset.Zero) { drawPath(contour, color) }
    }
}

/** Event-only state owned by a single player, asset and episode. It never subscribes to autoplay. */
internal sealed interface AnimePlayerCue {
    class Seek(val positionMs: Long, val forward: Boolean?, val distanceMs: Long, val atLimit: Boolean,
        val point: Offset?, private val inputTimeline: Long, val requestedTimeline: Long,
        val acceptedTimeline: Long?, private val inputTime: Long) : AnimePlayerCue {
        fun ownsInput(from: Long, live: Long, now: Long): Boolean =
            acceptedTimeline == live && from in inputTimeline..live && now - inputTime in 0L..680L

        fun canContinue(timeline: Long, now: Long): Boolean =
            forward != null && ownsInput(timeline, timeline, now)
    }

    class Transport(val resume: Boolean, val restart: Boolean, val timeline: Long) : AnimePlayerCue
    class Volume(val percent: Int) : AnimePlayerCue
}

private fun seekDistanceLabel(distanceMs: Long, forward: Boolean): String {
    val tenths = abs(distanceMs) / 100L
    val seconds = when {
        tenths == 0L -> "<0.1"
        tenths % 10L == 0L -> (tenths / 10L).toString()
        else -> "${tenths / 10L}.${tenths % 10L}"
    }
    return (if (forward) "+" else "−") + seconds + " 秒"
}

@Composable
internal fun BoxScope.AnimePlayerFeedback(notice: MutableState<AnimePlayerCue?>, enabled: Boolean,
    desktop: Boolean, observations: State<AnimePlayerState>) {
    val cue = notice.value ?: return
    val motion = LocalMotionEnabled.current
    val alpha = remember { Animatable(1f) }
    val modeSeen = remember(cue) { mutableStateOf(false) }
    val transportAccepted by remember(cue, observations) { derivedStateOf {
        cue is AnimePlayerCue.Transport && observations.value.let {
            it.timelineGeneration == cue.timeline && it.playWhenReady == cue.resume
        }
    } }
    if (transportAccepted && !modeSeen.value) SideEffect { modeSeen.value = true }
    val currentCue by remember(cue, observations) { derivedStateOf {
        val current = observations.value
        when (cue) {
            is AnimePlayerCue.Seek -> current.timelineGeneration <= cue.requestedTimeline
            is AnimePlayerCue.Transport -> current.timelineGeneration <= cue.timeline &&
                (!modeSeen.value || current.playWhenReady == cue.resume)
            is AnimePlayerCue.Volume -> true
        }
    } }
    val visible = enabled && currentCue
    LaunchedEffect(cue, visible, motion) {
        if (visible) {
            // The first input is legible on its first draw. An input during exit
            // reverses the current envelope instead of blinking out and starting again.
            if (motion) alpha.animateTo(1f, spring(MangaMotion.PressDamping, MangaMotion.PressAttackStiffness))
            else alpha.snapTo(1f)
            delay(if (desktop) 860L else 520L)
            if (motion) alpha.animateTo(0f, tween(MangaMotion.ListExit, easing = MangaMotion.ExitEasing))
        }
        if (notice.value === cue) notice.value = null
    }
    if (!visible) return
    val seek = cue as? AnimePlayerCue.Seek
    val forward = seek?.forward
    val x = (seek?.point?.x ?: when {
        forward == true -> .77f
        forward == false -> .23f
        cue is AnimePlayerCue.Volume -> .73f
        else -> .5f
    }).coerceIn(.08f, .92f)
    val y = seek?.point?.let { (it.y - .1f).coerceIn(.22f, .70f) } ?: when (cue) {
        is AnimePlayerCue.Volume -> .62f
        is AnimePlayerCue.Transport -> .48f
        is AnimePlayerCue.Seek -> if (forward == null) .63f else .42f
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val align = BiasAlignment((2f * x - 1f) * if (rtl) -1f else 1f, 2f * y - 1f)
    val label by remember(cue, observations, desktop) { derivedStateOf {
        when (cue) {
            is AnimePlayerCue.Seek -> when {
                cue.forward == null -> "返回 ${animeTime(cue.positionMs)}"
                cue.atLimit -> if (cue.forward == true) "已在片尾" else "已在片头"
                else -> seekDistanceLabel(cue.distanceMs, cue.forward == true)
            }
            is AnimePlayerCue.Volume -> {
                val accepted = (observations.value.volume * 100f).roundToInt() == cue.percent
                if (!accepted) "目标音量 ${cue.percent}%"
                else if (cue.percent == 0) "静音" else "音量 ${cue.percent}%"
            }
            is AnimePlayerCue.Transport -> {
                val current = observations.value
                val windowsReplay = windowsPlatform && cue.restart && cue.resume
                when {
                    windowsReplay && !current.playWhenReady -> "请求从头播放"
                    current.playWhenReady != cue.resume -> if (cue.resume) "请求播放" else "请求暂停"
                    !cue.resume -> "暂停"
                    current.playbackSuppressed -> "等待恢复播放"
                    current.isBuffering || current.phase == AnimePlayerPhase.OPENING -> "等待缓冲"
                    windowsReplay -> if (current.phase == AnimePlayerPhase.READY &&
                        current.timelineGeneration == cue.timeline && current.completedReplayTimeline == cue.timeline) {
                        "已开始重播"
                    } else {
                        "请求从头播放"
                    }
                    cue.restart -> "从头播放"
                    else -> "继续播放"
                }
            }
        }
    } }
    val time = seek?.let { animeTime(it.positionMs) }
    val showTarget = desktop && seek?.forward != null
    val announcement = if (seek?.forward != null) "$label，目标 $time" else if (seek != null) "目标 $time" else label
    AnimePlaybackSurface(null, Modifier.align(align).graphicsLayer {
        val amount = alpha.value
        this.alpha = amount
        translationX = if (motion) (1f - amount) * when (forward) {
            true -> -6.dp.toPx()
            false -> 6.dp.toPx()
            null -> 0f
        } else 0f
        translationY = if (motion && forward == null) (1f - amount) * 3.dp.toPx() else 0f
    }.clearAndSetSemantics { liveRegion = LiveRegionMode.Polite; contentDescription = announcement }) {
        val colors = MaterialTheme.colorScheme
        Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val glyph = when (cue) {
                is AnimePlayerCue.Seek -> when (cue.forward) {
                    true -> Icons.Outlined.FastForward
                    false -> Icons.Outlined.FastRewind
                    null -> Icons.Outlined.Undo
                }
                is AnimePlayerCue.Transport -> when {
                    cue.restart -> Icons.Outlined.Replay
                    cue.resume -> Icons.Outlined.PlayArrow
                    else -> Icons.Outlined.Pause
                }
                is AnimePlayerCue.Volume -> if (cue.percent == 0) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp
            }
            val stepMotion = if (motion && seek != null && forward != null && !seek.atLimit) {
                val step = remember { Animatable(0f) }
                LaunchedEffect(seek) {
                    step.animateTo(if (forward) 1f else -1f, spring(MangaMotion.PressDamping, MangaMotion.PressAttackStiffness))
                    step.animateTo(0f, spring(MangaMotion.PressDamping, MangaMotion.PressStiffness))
                }
                Modifier.graphicsLayer { translationX = step.value * 3.dp.toPx() }
            } else Modifier
            AnimeGlassIcon(glyph, null, Modifier.size(17.dp).then(stepMotion), tint = colors.primary)
            AnimeGlassLabel(label, color = colors.onSurface, style = mangaMetricValueStyle(), maxLines = 1)
            if (showTarget && time != null) AnimeGlassLabel(time, color = colors.onSurfaceVariant,
                style = mangaMetricValueStyle(12.sp, 16.sp), maxLines = 1)
            if (cue is AnimePlayerCue.Volume) {
                val volume = animateFloatAsState(cue.percent / 100f,
                    if (motion) spring(.96f, MangaMotion.NavigationStiffness) else snap(), label = "player-volume")
                Canvas(Modifier.size(32.dp, 3.dp)) {
                    val corners = CornerRadius(size.height / 2f)
                    drawRoundRect(colors.onSurface.copy(alpha = .14f), cornerRadius = corners)
                    val width = size.width * volume.value.coerceIn(0f, 1f)
                    if (width > 0f) drawRoundRect(colors.primary,
                        topLeft = Offset(if (rtl) size.width - width else 0f, 0f),
                        size = Size(width, size.height), cornerRadius = corners)
                }
            }
        }
    }
}
