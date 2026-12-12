package dev.mangaflow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.ui.glass.*
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class CoreTransfer(val pages: Int, val total: Int)

/** Observe one running task in this profile. A queued or paused chapter supplies no progress. */
@Composable
internal fun CoreActivity(store: DownloadStore, anime: AnimeController?, includes: Set<String>?, excludes: Set<String>) {
    val transfer by remember(store, includes, excludes) {
        store.entries.map { queue ->
            queue.firstOrNull {
                it.status == DownloadStatus.RUNNING && it.manga.sourceId !in excludes &&
                    (includes == null || it.manga.sourceId in includes)
            }?.let { CoreTransfer(it.completedPages, it.totalPages) }
        }.distinctUntilChanged()
    }.collectAsState(initial = null)
    val task = transfer
    val playing = anime?.mediaActive?.collectAsState()?.value == true
    if (task == null && !playing) return
    val colors = MaterialTheme.colorScheme
    val progress = task?.takeIf { it.total > 0 }?.let { (it.pages.toFloat() / it.total).coerceIn(0f, 1f) }
    val description = when {
        progress != null -> "下载中 ${(progress * 100).roundToInt()}%"
        task != null -> "下载中"
        else -> "正在播放"
    }
    Box(Modifier.size(46.dp).semantics { stateDescription = description }) {
        if (progress != null) Canvas(Modifier.fillMaxSize()) {
            drawArc(colors.primary, -90f, progress * 360f, false,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
        } else Icon(if (playing && task == null) Icons.Outlined.PlayArrow else Icons.Outlined.FileDownload,
            null, Modifier.align(Alignment.BottomEnd).size(15.dp).background(colors.primary, CircleShape)
                .padding(2.dp), tint = colors.onPrimary)
    }
}

private fun sector(point: Offset, count: Int, radius: Float): Int? {
    if (count == 0 || point.x < -radius * .18f || point.y < -radius * .18f ||
        point.getDistance() !in radius * .48f..radius * 1.32f) return null
    val angle = atan2(point.y, point.x).coerceIn(0f, (PI / 2).toFloat())
    return (angle * (count - 1) * 2 / PI).roundToInt()
}

/** The anchor stays fixed while the owned window grows above or below it. Only the
 * transient controls move. Directional selection follows Kando's sector interaction. */
@Composable
internal fun KayoCore(zones: List<DesktopZone>, onSettings: () -> Unit, open: Boolean,
    toggle: () -> Unit, dismiss: () -> Unit, status: @Composable () -> Unit) {
    val appearance = LocalInterfaceGradient.current
    val access = LocalPlatformAccessibilityPreferences.current
    val skin = appearance?.tone?.takeIf { it.illustration != null && !access.increaseContrast }
    val motion = LocalMotionEnabled.current && !access.touchExploration
    val follow = motion && appearance?.persona?.pointer == true && appearance.persona.level != PersonaLevel.CLEAN
    val down = LocalDesktopExteriorNavigationAbove.current
    val sign = if (down) 1f else -1f
    val colors = MaterialTheme.colorScheme
    val base = colors.surface.copy(alpha = 1f)
    val cue = rememberPersonaCue()
    val travel = animateFloatAsState(if (open) 1f else 0f, if (motion)
        tween(if (open) 260 else 180, easing = MangaMotion.EnterEasing) else snap(), label = "core-orbit")
    val painted by remember { derivedStateOf { travel.value > .001f } }
    val actions = rememberUpdatedState(zones)
    val isOpen = rememberUpdatedState(open)
    val pin = rememberUpdatedState(toggle)
    val close = rememberUpdatedState(dismiss)
    var dragged by remember { mutableStateOf<Int?>(null) }
    var highlight by remember(open) { mutableStateOf<Int?>(null) }
    val hovered = dragged ?: highlight
    val pointer = remember { mutableStateOf(Offset.Zero) }
    val activate: (Int) -> Unit = { index ->
        actions.value.getOrNull(index)?.let { zone ->
            close.value()
            if (!zone.selected) cue()
            zone.onOpen()
        }
    }
    val select = rememberUpdatedState(activate)
    val core = remember { MutableInteractionSource() }
    val pointerLight = if (!follow) Modifier else Modifier.pointerInput(down) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val p = event.changes.firstOrNull()?.position ?: continue
                pointer.value = if (event.type == PointerEventType.Exit) Offset.Zero else
                    Offset((p.x / size.width - .5f).coerceIn(-.5f, .5f), (p.y / size.height - .5f).coerceIn(-.5f, .5f))
            }
        }
    }
    val gesture = if (access.touchExploration) Modifier else Modifier.pointerInput(down, zones.size) {
        awaitEachGesture {
            val start = awaitFirstDown(false, PointerEventPass.Initial)
            if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            var tracing = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val point = event.changes.firstOrNull { it.id == start.id } ?: break
                    if (point.isConsumed || event.changes.size != 1) break
                    val delta = point.position - start.position
                    if (!tracing && point.pressed && delta.getDistance() > viewConfiguration.touchSlop &&
                        delta.x >= -3.dp.toPx() && delta.y * sign >= -3.dp.toPx()) {
                        tracing = true
                        if (!isOpen.value) pin.value()
                    }
                    if (tracing) {
                        point.consume()
                        dragged = sector(Offset(delta.x, delta.y * sign), zones.size, 120.dp.toPx())
                    }
                    if (!point.pressed) {
                        if (tracing && point.previousPressed && isOpen.value) {
                            dragged?.let(select.value) ?: close.value()
                        }
                        break
                    }
                }
            } finally {
                dragged = null
            }
        }
    }
    Box(Modifier.fillMaxSize().semantics { paneTitle = "专区导航" },
        contentAlignment = if (down) Alignment.TopStart else Alignment.BottomStart) {
        Box(Modifier.size(54.dp, 56.dp).then(pointerLight).then(gesture)
            .semantics {
                contentDescription = "Kayo 工作区导航"
                stateDescription = if (open) "已展开" else "已收起"
            }.clickable(interactionSource = core, indication = null, role = Role.Button, onClick = toggle),
            contentAlignment = Alignment.Center) {
            Box(Modifier.size(46.dp).shadow(3.dp, CircleShape).background(base, CircleShape)
                .clip(CircleShape).motionPress(core), contentAlignment = Alignment.Center) {
                if (skin != null) {
                    Box(Modifier.graphicsLayer {
                        val delta = if (follow) pointer.value else Offset.Zero
                        translationX = delta.x * 4.dp.toPx()
                        translationY = delta.y * 4.dp.toPx()
                    }) { DesktopSkinOrb(skin, travel) }
                } else Text("K", color = colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            }
            status()
        }
        if (open || painted) {
            val items = zones.size + 1
            repeat(items) { i ->
                val zone = zones.getOrNull(i)
                val name = zone?.title ?: "设置"
                val chosen = zone?.selected == true
                val radians = i * PI / 2 / (zones.size - 1).coerceAtLeast(1)
                val x = if (zone == null) 43f else 120f * cos(radians).toFloat()
                val y = if (zone == null) 43f else 120f * sin(radians).toFloat()
                val source = remember { MutableInteractionSource() }
                val hot = source.collectIsHoveredAsState().value || motionFocusVisible(source.collectIsFocusedAsState().value)
                LaunchedEffect(hot, open) {
                    if (hot && open) highlight = i else if (highlight == i) highlight = null
                }
                val emphasized = hovered == i
                val influence = if (emphasized) 1.08f else if (hovered != null && kotlin.math.abs(hovered - i) == 1) 1.025f else 1f
                val emphasisScale = animateFloatAsState(influence, if (motion) tween(120) else snap(), label = "orbit-highlight")
                val color = if (emphasized) colors.primary else if (chosen) colors.primaryContainer else base
                val ink = if (emphasized) colors.onPrimary else if (chosen) colors.onPrimaryContainer else colors.onSurface
                Box(Modifier.offset(x = (5f + x).dp, y = ((6f + y) * sign).dp).size(44.dp)
                    .motionInputGate(open)
                    .semantics { selected = chosen; contentDescription = name }
                    .clickable(enabled = open, interactionSource = source, indication = null, role = Role.Button) {
                        if (zone == null) { dismiss(); onSettings() } else activate(i)
                    }.graphicsLayer {
                        val delay = i * .048f
                        val t = ((travel.value - delay) / (1f - delay)).coerceIn(0f, 1f)
                        alpha = t
                        translationX = -x.dp.toPx() * (1f - t)
                        translationY = -y.dp.toPx() * (1f - t) * sign
                        scaleX = (.68f + .32f * t) * emphasisScale.value
                        scaleY = scaleX
                    }.shadow(3.dp, CircleShape).clip(CircleShape).background(color)
                    .motionPress(source, open, feedbackInk = ink), contentAlignment = Alignment.Center) {
                    Icon(zone?.icon ?: Icons.Outlined.Settings, null, Modifier.size(20.dp)
                        .desktopGlyphMotion(source, open, if (zone == null) GlyphMotion.Rotate else GlyphMotion.Lift), tint = ink)
                }
            }
            val title = if (hovered == zones.size) "设置" else zones.getOrNull(hovered ?: -1)?.title
                ?: zones.firstOrNull { it.selected }?.title
            if (title != null) Box(Modifier.offset(x = 96.dp, y = (147f * sign).dp).widthIn(max = 116.dp)
                .graphicsLayer { alpha = travel.value }.background(base, RoundedCornerShape(13.dp))
                .padding(horizontal = 11.dp, vertical = 6.dp)) {
                Text(title, color = colors.onSurface, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}
