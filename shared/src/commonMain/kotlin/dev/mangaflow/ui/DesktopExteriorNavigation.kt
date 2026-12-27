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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.flow.collectLatest
import dev.mangaflow.ui.glass.LocalInterfaceGradient
import dev.mangaflow.ui.glass.PersonaLevel
import dev.mangaflow.ui.glass.rememberPersonaCue
import dev.mangaflow.ui.motion.*

/** The same page fold is visible on the in-window trigger, the satellite and the phone drawer.
 * The spine never moves. A single spring follows the pointer only on illustrated themes. */
@Composable
internal fun KayoMark(contrast: Boolean, unfold: State<Float>? = null, pointer: State<Offset>? = null) {
    val colors = MaterialTheme.colorScheme
    val tone = LocalInterfaceGradient.current?.tone
    val paper = colors.onSurface
    val accent = when {
        contrast -> paper
        tone == null -> colors.primary
        colors.surface.luminance() < .45f -> tone.darkInk
        else -> tone.lightInk
    }
    val underside = if (contrast) paper else lerp(accent, paper, .52f)
    val tilt = if (pointer == null) null else remember(pointer) { Animatable(Offset.Zero, Offset.VectorConverter) }
    if (pointer != null && tilt != null) LaunchedEffect(pointer, tilt) {
        snapshotFlow { pointer.value }.collectLatest { target ->
            tilt.animateTo(target, spring(.85f, 320f, Offset(.01f, .01f)))
        }
    }
    Box(Modifier.size(24.dp).drawWithCache {
        val u = size.minDimension / 24f
        // A rounded book spine and two die-cut leaves share one hinge. Both sides of
        // the diagonal keep a distinct silhouette in monochrome and at 1× density.
        val spine = Path().apply {
            moveTo(1.75f*u, 6.15f*u)
            cubicTo(1.75f*u, 3.9f*u, 3.05f*u, 2.3f*u, 5.6f*u, 2.3f*u)
            lineTo(7.05f*u, 2.3f*u)
            lineTo(7.05f*u, 18.45f*u)
            cubicTo(7.05f*u, 20.5f*u, 5.6f*u, 21.7f*u, 3.45f*u, 21.7f*u)
            lineTo(1.75f*u, 21.7f*u)
            close()
        }
        val page = Path().apply {
            moveTo(8.55f*u, 10.45f*u)
            lineTo(14.6f*u, 3.8f*u)
            cubicTo(15.55f*u, 2.7f*u, 16.4f*u, 2.3f*u, 18.2f*u, 2.3f*u)
            lineTo(22.65f*u, 2.3f*u)
            lineTo(13.6f*u, 12.4f*u)
            lineTo(8.55f*u, 13.65f*u)
            close()
        }
        val fold = Path().apply {
            moveTo(8.55f*u, 10.45f*u)
            lineTo(14.7f*u, 10.45f*u)
            lineTo(22.65f*u, 21.7f*u)
            lineTo(17.45f*u, 21.7f*u)
            cubicTo(16.15f*u, 21.7f*u, 15.35f*u, 21.35f*u, 14.55f*u, 20.4f*u)
            lineTo(8.55f*u, 13.65f*u)
            close()
        }
        val edge = Path().apply {
            moveTo(8.55f*u, 10.45f*u)
            lineTo(14.7f*u, 10.45f*u)
            lineTo(12.35f*u, 13.35f*u)
            close()
        }
        val sheet = Brush.linearGradient(listOf(underside, accent), Offset(9*u, 10*u), Offset(19*u, 21*u))
        val hinge = Offset(8.55f*u, 12*u)
        onDrawBehind {
            val t = if (contrast) 0f else unfold?.value?.coerceIn(0f, 1f) ?: 0f
            val follow = tilt?.value ?: Offset.Zero
            drawPath(spine, paper)
            rotate(-7f * t + follow.y * 5f, hinge) { drawPath(page, accent) }
            rotate(6f * t - follow.x * 5f, hinge) {
                drawPath(fold, sheet)
                drawPath(edge, paper)
            }
        }
    })
}

@Composable
internal fun DesktopExteriorNavigation(
    zones: List<DesktopZone>,
    onOpenSettings: () -> Unit,
    update: UpdateShortcut?,
    onOpenUpdates: () -> Unit,
    open: Boolean,
    toggle: () -> Unit,
    dismiss: () -> Unit,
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
    val current = zones.getOrNull(index)
    val title = current?.title ?: "Kayo"
    val pinned = LocalDesktopExteriorNavigationPinned.current
    val icons = zones.map { it.icon }
    val tabs = remember(icons) { List(zones.size) { FocusRequester() } }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val anchor = exteriorTriggerWidth(scale).dp - 12.dp
    val towardWindow = if (LocalDesktopExteriorNavigationAbove.current) 2.dp else (-2).dp
    val travel = animateFloatAsState(if (open) 1f else 0f, if (motion)
        tween(if (open) 210 else 155, easing = MangaMotion.EnterEasing) else snap(), label = "zone-strip")
    val painted by remember(travel) { derivedStateOf { travel.value > 0f } }
    val interactive by remember(open, travel) { derivedStateOf { open && travel.value >= .9f } }
    val ready = rememberUpdatedState(interactive)
    // A hover never steals input. A deliberate Alt+N or pin enters the same tab that
    // the in-window switcher would select. Keep traversal usable when motion is off.
    val strip = remember { FocusRequester() }
    LaunchedEffect(open, interactive, pinned, index, tabs, access.touchExploration) {
        if (!open || !pinned) return@LaunchedEffect
        withFrameNanos { }
        // Accept digits as soon as the satellite takes focus. Click targets only
        // become interactive after reveal. Both focus targets share the key handler.
        if (!interactive || access.touchExploration ||
            tabs.getOrNull(index.coerceAtLeast(0))?.tryAttachedFocus() != true) strip.tryAttachedFocus()
    }
    val targets = remember(icons) { mutableStateMapOf<Int, Rect>() }
    val pointerInStrip = remember(tabs) { mutableStateOf<Offset?>(null) }
    val feedback = remember(tabs) { ExteriorFeedback() }
    // A stationary pointer can become eligible as the fold finishes. Do not
    // require a second move, and never infer a target from the release alone.
    val dragged by remember(tabs, targets) {
        derivedStateOf {
            val at = pointerInStrip.value
            if (at == null || !ready.value) null else targets.entries.firstOrNull { it.value.contains(at) }?.key
        }
    }
    val highlighted = rememberUpdatedState(dragged)
    val isOpen = rememberUpdatedState(open)
    val pinnedNow = rememberUpdatedState(pinned)
    val pin = rememberUpdatedState(toggle)
    val close = rememberUpdatedState(dismiss)
    val select = rememberUpdatedState<(Int) -> Unit> { item ->
        val zone = zones.getOrNull(item)
        dismiss()
        if (zone?.selected != true) cue()
        when {
            zone != null -> zone.onOpen()
            item == zones.size -> onOpenSettings()
            item == zones.size + 1 && update != null -> onOpenUpdates()
            else -> Unit
        }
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
    // Drag from the mark to a visible destination. Use actual positions after
    // title compaction, font scaling and per-monitor density changes.
    val anchorOrigin = remember { mutableStateOf(Offset.Zero) }
    val gesture = if (access.touchExploration) Modifier else Modifier.pointerInput(tabs, scale) {
        awaitEachGesture {
            val start = awaitFirstDown(false, PointerEventPass.Initial)
            if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            var tracing = false
            var activated = false
            val origin = anchorOrigin.value
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val point = event.changes.firstOrNull { it.id == start.id } ?: break
                    if (point.isConsumed || event.changes.size != 1 || origin != anchorOrigin.value ||
                        point.pressed && !event.buttons.isPrimaryPressed) break
                    val delta = point.position - start.position
                    if (!tracing && point.pressed && delta.x > viewConfiguration.touchSlop &&
                        delta.x > kotlin.math.abs(delta.y)) {
                        tracing = true
                        if (!pinnedNow.value) pin.value()
                    }
                    if (tracing) {
                        point.consume()
                        val location = origin + point.position
                        if (point.pressed) pointerInStrip.value = location
                        else {
                            val hit = highlighted.value
                            if (point.previousPressed && event.type == PointerEventType.Release &&
                                hit != null && isOpen.value && ready.value && targets[hit]?.contains(location) == true) {
                                activated = true
                                select.value(hit)
                            }
                        }
                    }
                    if (!point.pressed) break
                }
            } finally {
                pointerInStrip.value = null
                if (tracing && !activated) close.value()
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
            .zoneShortcuts(open && pinned, icons) { select.value(it) }
            .focusRequester(strip).focusable(open && pinned)
            .onPreviewKeyEvent { event ->
                if (!interactive || !pinned || tabs.isEmpty() || event.isAltPressed || event.isShiftPressed ||
                    event.isCtrlPressed || event.isMetaPressed) return@onPreviewKeyEvent false
                val target = when (event.key) {
                    Key.MoveHome -> tabs.first()
                    Key.MoveEnd -> tabs.last()
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) target.tryAttachedFocus()
                true
            }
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
                    clipRect(right = visibleWidth) { this@onDrawWithContent.drawContent() }
                }
            }, verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.width(anchor).fillMaxHeight()
                .onGloballyPositioned { anchorOrigin.value = it.boundsInRoot().topLeft }
                .then(gesture)
                .semantics {
                    contentDescription = "Kayo，当前$title，切换专区 · Alt+N" +
                        (update?.let { "，${it.description}" } ?: "")
                    stateDescription = if (open) "已展开" else "已收起"
                }.personaContact(true)
                .clickable(interactionSource = source, indication = null, role = Role.Button) {
                    cue()
                    toggle()
                }.padding(4.dp)
                .then(if (focus) Modifier.border(1.5.dp, colors.primary, triggerShape) else Modifier),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).then(light), contentAlignment = Alignment.Center) {
                    KayoMark(access.increaseContrast, travel, pointer.takeIf { follow })
                    current?.activity?.invoke()
                }
                Spacer(Modifier.width(4.dp))
                Box(Modifier.weight(1f).clearAndSetSemantics { }, contentAlignment = Alignment.CenterStart) {
                    Text(title, Modifier.graphicsLayer { alpha = (1f - travel.value * 2f).coerceIn(0f, 1f) },
                        color = colors.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (painted) ExteriorPreview(zones, feedback, dragged, pinned, travel)
                }
                Box(Modifier.size(16.dp).drawWithContent {
                    drawContent()
                    if (update != null && !open) drawCircle(
                        if (access.increaseContrast) colors.onSurface else colors.primary,
                        radius = 2.5.dp.toPx(), center = Offset(size.width - 1.dp.toPx(), -1.dp.toPx()))
                }) {
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.fillMaxSize().graphicsLayer {
                        rotationZ = 180f * travel.value
                    }, tint = colors.onSurfaceVariant)
                }
                Spacer(Modifier.width(4.dp))
            }
            if (open || painted) {
                DisposableEffect(targets) { onDispose { targets.clear() } }
                val visible = Modifier.graphicsLayer {
                    alpha = ((travel.value - .8f) * 5f).coerceIn(0f, 1f)
                }
                val divider = Modifier.width(1.dp).height(18.dp).then(visible).background(rim)
                Spacer(divider)
                // A check can finish while the pointer is crossing the strip. Freeze all hit
                // regions for this opening and expose a newly arrived offer on the next one.
                val updateSlot = remember(targets) { update != null }
                // The AWT surface never needs a scroll owner. Defer decoration before
                // shortening a caption, and keep the complete target name for assistive input.
                val titles = zones.map { it.title }
                val shortNames = zones.map { it.shortTitle() }
                val names = rememberTabLabelPixels(titles, 13.sp, FontWeight.Bold, FontWeight.Medium)
                val brief = rememberTabLabelPixels(shortNames, 13.sp, FontWeight.Bold, FontWeight.Medium)
                val density = LocalDensity.current
                BoxWithConstraints(Modifier.weight(1f).padding(horizontal = 5.dp)) {
                    val room = maxWidth
                    val longCells = remember(names, density) { with(density) {
                        names.map { maxOf(44.dp, it.toDp() + 40.dp) }
                    } }
                    val shortCells = remember(brief, density) { with(density) {
                        brief.map { maxOf(44.dp, it.toDp() + 12.dp) }
                    } }
                    val natural = longCells.fold(0.dp) { sum, cell -> sum + cell }
                    val minimum = shortCells.fold(0.dp) { sum, cell -> sum + cell }
                    val full = room >= natural
                    val iconsOnly = !full && room < minimum
                    val extra = (room - if (full) natural else minimum).coerceAtLeast(0.dp) / zones.size.coerceAtLeast(1)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        zones.forEachIndexed { i, zone ->
                            val reveal = Modifier.graphicsLayer {
                                val edge = (i + 1f) / (zones.size + .55f)
                                alpha = ((travel.value - edge * .87f) * 6f).coerceIn(0f, 1f)
                            }
                            val width = when {
                                iconsOnly -> 1f
                                full -> (longCells[i] + extra).value
                                else -> (shortCells[i] + extra).value
                            }
                            ExteriorDestination(zone, interactive, motion, dragged == i, feedback, i,
                                Modifier.weight(width).focusRequester(tabs[i]).then(reveal).onGloballyPositioned {
                                    targets[i] = it.boundsInRoot()
                                }, glyph = full || iconsOnly, caption = when {
                                    iconsOnly -> null
                                    full -> titles[i]
                                    else -> shortNames[i]
                                }) { select.value(i) }
                        }
                    }
                }
                Spacer(divider)
                if (updateSlot) {
                    val slot = zones.size + 1
                    if (update == null) Spacer(Modifier.width(44.dp)) else {
                        DisposableEffect(targets, slot) { onDispose { targets.remove(slot) } }
                        ExteriorDestination(null, interactive, motion, dragged == slot, feedback, slot,
                            Modifier.width(44.dp).then(visible).onGloballyPositioned {
                                targets[slot] = it.boundsInRoot()
                            }, update = update) { select.value(slot) }
                    }
                }
                ExteriorDestination(null, interactive, motion, dragged == zones.size, feedback, zones.size,
                    Modifier.padding(horizontal = 4.dp).width(44.dp).then(visible).onGloballyPositioned {
                        targets[zones.size] = it.boundsInRoot()
                    }) { select.value(zones.size) }
            }
        }
    }
}

private fun DesktopZone.shortTitle(): String = when (zoneNumber(icon)) {
    3 -> "游戏"
    4 -> "小说"
    else -> if (title == "成人漫画") "成人" else title
}

private class ExteriorFeedback {
    var pointer by mutableStateOf<Int?>(null)
    var keyboard by mutableStateOf<Int?>(null)

    fun report(slot: Int, hover: Boolean, focus: Boolean) {
        if (hover) pointer = slot else if (pointer == slot) pointer = null
        if (focus) keyboard = slot else if (keyboard == slot) keyboard = null
    }
}

/** The fixed K label previews an icon-only destination or a shortcut, without
 * translating any button, altering its accessible name or selecting a route. */
@Composable
private fun ExteriorPreview(
    zones: List<DesktopZone>, feedback: ExteriorFeedback, dragged: Int?, pinned: Boolean, travel: State<Float>,
) {
    val slot = dragged ?: feedback.pointer ?: feedback.keyboard
    val zone = slot?.let(zones::getOrNull)
    val shortcut = zoneNumber(zone?.icon).takeIf { pinned }
    val label = when {
        zone != null && shortcut != null -> "$shortcut · ${zone.shortTitle()}"
        zone != null -> zone.title
        slot == zones.size -> "设置"
        slot == zones.size + 1 -> "更新"
        else -> "Kayo"
    }
    Text(label, Modifier.graphicsLayer { alpha = (travel.value * 2f - 1f).coerceIn(0f, 1f) },
        color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold,
        fontSize = if (slot == null) 14.sp else 13.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ExteriorDestination(zone: DesktopZone?, enabled: Boolean, motion: Boolean, dragged: Boolean,
    feedback: ExteriorFeedback, slot: Int, modifier: Modifier, update: UpdateShortcut? = null, glyph: Boolean = true, caption: String? = null,
    onOpen: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focus = motionFocusVisible(source.collectIsFocusedAsState().value)
    SideEffect { feedback.report(slot, enabled && hovered, enabled && focus) }
    DisposableEffect(feedback, slot) { onDispose { feedback.report(slot, hover = false, focus = false) } }
    val active = dragged || enabled && (hovered || focus)
    val chosen = zone?.selected == true
    val shortcuts = LocalDesktopExteriorNavigationPinned.current
    val colors = MaterialTheme.colorScheme
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val ink = if (chosen || active || contrast) colors.onSurface else colors.onSurfaceVariant
    val accent = if (contrast) colors.onSurface else colors.primary
    val fill = colors.onSurface.copy(alpha = if (contrast) .15f else .085f)
    val emphasis = animateFloatAsState(when {
        active -> 1f
        else -> 0f
    }, if (motion) tween(105) else snap(), label = "destination-emphasis")
    val shape = RoundedCornerShape(10.dp)
    Row(modifier.height(44.dp).motionInputGate(enabled)
        .semantics {
            if (zone == null) contentDescription = update?.description ?: "设置" else {
                selected = chosen
                contentDescription = zone.title
                if (shortcuts) zoneNumber(zone.icon)?.let { stateDescription = "快捷键 $it" }
            }
        }
        .personaContact(enabled && !chosen)
        .clickable(enabled = enabled, interactionSource = source, indication = null,
            role = if (zone == null) Role.Button else Role.Tab, onClick = onOpen)
        .padding(vertical = 3.dp)
        .drawWithContent {
            if (chosen) drawRoundRect(accent.copy(alpha = if (contrast) .12f else .08f),
                cornerRadius = CornerRadius(10.dp.toPx()))
            drawRoundRect(fill, alpha = emphasis.value, cornerRadius = CornerRadius(10.dp.toPx()))
            drawContent()
        }
        .then(if (chosen && contrast && !focus && !dragged) Modifier.border(1.5.dp, accent, shape) else Modifier)
        .then(if (focus || dragged) Modifier.border(1.5.dp, colors.primary, shape) else Modifier)
        .motionPress(source, enabled, feedbackInk = ink),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (glyph) Box(contentAlignment = Alignment.Center) {
            ZoneGlyph(update?.icon ?: zone?.icon ?: Icons.Outlined.Settings, active, motion,
                if (chosen || update != null) accent else ink)
            val help = when {
                update != null -> update.description
                zone == null -> "设置"
                caption == null -> zone.title
                else -> null
            }
            DesktopIconTooltip(help, source, enabled, iconEngaged = active)
        }
        if (zone != null && caption != null) {
            if (glyph) Spacer(Modifier.width(6.dp))
            Text(caption, Modifier.clearAndSetSemantics { }, color = if (chosen) accent else ink, fontSize = 13.sp,
                fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
