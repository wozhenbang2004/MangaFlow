package dev.mangaflow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.glass.DesktopSkinOrb
import dev.mangaflow.ui.glass.LocalInterfaceGradient
import dev.mangaflow.ui.glass.PersonaLevel
import dev.mangaflow.ui.glass.rememberPersonaCue
import dev.mangaflow.ui.motion.*

/** A folded page forms the two strokes of the K. All paths are cached at display density. */
@Composable
internal fun KayoMark(contrast: Boolean) {
    val colors = MaterialTheme.colorScheme
    val paper = colors.onSurface
    val accent = if (contrast) paper else colors.primary
    val fold = if (contrast) paper else lerp(colors.primary, colors.tertiary, .75f)
    Box(Modifier.size(24.dp).drawWithCache {
        val u = size.minDimension / 24f
        val spine = Path().apply {
            moveTo(3*u, 4*u)
            lineTo(8*u, 2*u)
            lineTo(8*u, 20*u)
            lineTo(3*u, 22*u)
            close()
        }
        val upper = Path().apply {
            moveTo(9*u, 11*u)
            lineTo(16*u, 3*u)
            lineTo(22*u, 3*u)
            lineTo(12*u, 15*u)
            close()
        }
        val lower = Path().apply {
            moveTo(9*u, 11*u)
            lineTo(15*u, 12*u)
            lineTo(22*u, 21*u)
            lineTo(16*u, 21*u)
            lineTo(9*u, 14*u)
            close()
        }
        val leaf = Brush.linearGradient(listOf(fold, accent), Offset(9*u, 11*u), Offset(20*u, 21*u))
        onDrawBehind {
            drawPath(spine, paper)
            drawPath(upper, accent)
            drawPath(lower, leaf)
        }
    })
}

@Composable
internal fun DesktopExteriorNavigation(
    zones: List<DesktopZone>,
    onOpenSettings: () -> Unit,
    open: Boolean,
    toggle: () -> Unit,
    dismiss: () -> Unit,
    status: @Composable () -> Unit,
) {
    val access = LocalPlatformAccessibilityPreferences.current
    val motion = LocalMotionEnabled.current && !access.touchExploration && !access.increaseContrast
    val colors = MaterialTheme.colorScheme
    val appearance = LocalInterfaceGradient.current
    val skin = appearance?.tone?.takeIf { it.illustration != null && !access.increaseContrast && !access.reduceTransparency }
    val follow = skin != null && motion && appearance?.persona?.pointer == true &&
        appearance.persona.level != PersonaLevel.CLEAN
    val pointer = remember(follow, skin) { mutableStateOf(Offset.Zero) }
    val cue = rememberPersonaCue()
    val index = zones.indexOfFirst { it.selected }
    val title = zones.getOrNull(index)?.title ?: "Kayo"
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val anchor = exteriorTriggerWidth(scale).dp - 12.dp
    val towardWindow = if (LocalDesktopExteriorNavigationAbove.current) 2.dp else (-2).dp
    val travel = animateFloatAsState(if (open) 1f else 0f, if (motion)
        tween(if (open) 210 else 155, easing = MangaMotion.EnterEasing) else snap(), label = "zone-strip")
    val painted by remember(travel) { derivedStateOf { travel.value > 0f } }
    val interactive by remember(open, travel) { derivedStateOf { open && travel.value >= .9f } }
    val ready = rememberUpdatedState(interactive)
    val targets = remember(zones.size) { mutableMapOf<Int, Rect>() }
    var dragged by remember { mutableStateOf<Int?>(null) }
    val isOpen = rememberUpdatedState(open)
    val pin = rememberUpdatedState(toggle)
    val close = rememberUpdatedState(dismiss)
    val select = rememberUpdatedState<(Int) -> Unit> { item ->
        val zone = zones.getOrNull(item)
        dismiss()
        if (zone?.selected != true) cue()
        if (zone != null) zone.onOpen() else if (item == zones.size) onOpenSettings()
    }
    val light = if (!follow) Modifier else Modifier.pointerInput(pointer) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val p = event.changes.firstOrNull()?.position ?: continue
                pointer.value = if (event.type == PointerEventType.Exit) Offset.Zero else
                    Offset((p.x / size.width - .5f).coerceIn(-.5f, .5f), (p.y / size.height - .5f).coerceIn(-.5f, .5f))
            }
        }
    }
    // Drag from the mark to a visible destination. Use actual clipped positions after
    // horizontal scrolling, font scaling and per-monitor density changes.
    val anchorOrigin = remember { mutableStateOf(Offset.Zero) }
    val gesture = if (access.touchExploration) Modifier else Modifier.pointerInput(targets) {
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
                    if (!tracing && point.pressed && delta.x > viewConfiguration.touchSlop &&
                        delta.x > kotlin.math.abs(delta.y)) {
                        tracing = true
                        if (!isOpen.value) pin.value()
                    }
                    if (tracing) {
                        point.consume()
                        val p = anchorOrigin.value + point.position
                        dragged = if (ready.value) targets.entries.firstOrNull { it.value.contains(p) }?.key else null
                    }
                    if (!point.pressed) {
                        if (tracing && point.previousPressed && isOpen.value && ready.value) {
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
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val focus = motionFocusVisible(source.collectIsFocusedAsState().value)
    val surface = colors.surface.copy(alpha = 1f)
    val tint = skin?.start ?: colors.primary
    val start = if (access.increaseContrast) surface else lerp(surface, tint, if (hover || focus) .16f else .09f)
    val end = if (access.increaseContrast) surface else lerp(surface, colors.onSurface, .025f)
    val rim = if (access.increaseContrast) colors.onSurface else colors.onSurface.copy(alpha = .17f)
    val triggerShape = RoundedCornerShape(11.dp)

    // Physical left anchor shared with the owned AWT window. Measure the expanded
    // strip once, and reveal only its paint. Labels and pointer targets never slide.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().offset(y = towardWindow).padding(horizontal = 6.dp)
            .height(46.dp).semantics { paneTitle = "专区导航" }
            .drawWithCache {
                val face = Brush.horizontalGradient(listOf(start, end), endX = anchor.toPx() * 1.6f)
                val corners = CornerRadius(14.dp.toPx())
                val stroke = Stroke(if (access.increaseContrast) 1.5.dp.toPx() else 1.dp.toPx())
                onDrawWithContent {
                    val fixed = anchor.toPx().coerceAtMost(size.width)
                    val visibleWidth = fixed + (size.width - fixed) * travel.value
                    val area = Size(visibleWidth, size.height)
                    drawRoundRect(face, size = area, cornerRadius = corners)
                    drawRoundRect(rim, size = area, cornerRadius = corners, style = stroke)
                    drawContent()
                }
            }, verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.width(anchor).fillMaxHeight()
                .onGloballyPositioned { anchorOrigin.value = it.boundsInRoot().topLeft }
                .then(gesture)
                .semantics {
                    contentDescription = "Kayo 专区导航，当前$title"
                    stateDescription = if (open) "已展开" else "已收起"
                }.personaContact(true)
                .clickable(interactionSource = source, indication = null, role = Role.Button) {
                    cue()
                    toggle()
                }.padding(4.dp)
                .then(if (focus) Modifier.border(1.5.dp, colors.primary, triggerShape) else Modifier),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).then(light), contentAlignment = Alignment.Center) {
                    if (skin != null) {
                        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                            DesktopSkinOrb(skin, travel, pointer.takeIf { follow })
                        }
                    } else KayoMark(access.increaseContrast)
                    status()
                }
                Spacer(Modifier.width(4.dp))
                Box(Modifier.weight(1f).clearAndSetSemantics { }, contentAlignment = Alignment.CenterStart) {
                    Text(title, Modifier.graphicsLayer { alpha = 1f - travel.value },
                        color = colors.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (painted) Text("Kayo", Modifier.graphicsLayer { alpha = travel.value },
                        color = colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp).graphicsLayer {
                    rotationZ = 180f * travel.value
                }, tint = colors.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
            }
            if (open || painted) {
                DisposableEffect(targets) { onDispose { targets.clear() } }
                val visible = Modifier.graphicsLayer {
                    alpha = ((travel.value - .8f) * 5f).coerceIn(0f, 1f)
                }
                val divider = Modifier.width(1.dp).height(18.dp).then(visible).background(rim)
                Spacer(divider)
                val minWidth = (38.dp + 64.dp * scale) * zones.size
                SectionTabViewport(index, zones.size, minWidth,
                    Modifier.weight(1f).padding(horizontal = 5.dp), interactive) { width ->
                    Row(Modifier.width(width), verticalAlignment = Alignment.CenterVertically) {
                        zones.forEachIndexed { i, zone ->
                            val reveal = Modifier.graphicsLayer {
                                val edge = (i + 1f) / (zones.size + .55f)
                                alpha = ((travel.value - edge * .87f) * 6f).coerceIn(0f, 1f)
                            }
                            ExteriorDestination(zone, interactive, motion, dragged == i,
                                Modifier.weight(1f).then(reveal).onGloballyPositioned {
                                    targets[i] = it.boundsInRoot()
                                }) { select.value(i) }
                        }
                    }
                }
                Spacer(divider)
                ExteriorDestination(null, interactive, motion, dragged == zones.size,
                    Modifier.padding(horizontal = 4.dp).width(40.dp).then(visible).onGloballyPositioned {
                        targets[zones.size] = it.boundsInRoot()
                    }) { select.value(zones.size) }
            }
        }
    }
}

@Composable
private fun ExteriorDestination(zone: DesktopZone?, enabled: Boolean, motion: Boolean, dragged: Boolean,
    modifier: Modifier, onOpen: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focus = motionFocusVisible(source.collectIsFocusedAsState().value)
    val active = dragged || enabled && (hovered || focus)
    val chosen = zone?.selected == true
    val colors = MaterialTheme.colorScheme
    val ink = when {
        chosen -> colors.onPrimaryContainer
        active -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    val fill = if (chosen) colors.primaryContainer else colors.onSurface.copy(alpha = .09f)
    val emphasis = animateFloatAsState(when {
        chosen || active -> 1f
        else -> 0f
    }, if (motion) tween(105) else snap(), label = "destination-emphasis")
    val shape = RoundedCornerShape(10.dp)
    Row(modifier.height(38.dp).motionInputGate(enabled)
        .semantics {
            if (zone == null) contentDescription = "设置" else selected = chosen
        }
        .personaContact(enabled && !chosen)
        .clickable(enabled = enabled, interactionSource = source, indication = null,
            role = if (zone == null) Role.Button else Role.Tab, onClick = onOpen)
        .drawWithContent {
            drawRoundRect(fill, alpha = emphasis.value, cornerRadius = CornerRadius(10.dp.toPx()))
            drawContent()
        }
        .then(if (focus || dragged) Modifier.border(1.5.dp, colors.primary, shape) else Modifier)
        .motionPress(source, enabled, feedbackInk = ink),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        ZoneGlyph(zone?.icon ?: Icons.Outlined.Settings, active, motion, ink)
        if (zone != null) {
            Spacer(Modifier.width(6.dp))
            Text(zone.title, color = ink, fontSize = 13.sp, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
