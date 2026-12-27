package dev.mangaflow.reader

import dev.mangaflow.ui.mangaNumberText

import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DesktopFloatKind
import dev.mangaflow.ui.DesktopFloatingSurface
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.drawInspectionTicks
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.MotionSwitchThumb
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/** Reader controls follow the app theme, independently from the artwork background preference. */
@Composable
internal fun ReaderDialogSurface(
    modifier: Modifier = Modifier,
    backdrop: HazeState,
    dialogWindow: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (dialogWindow) {
        ConfigureReaderDialogWindow(.12f)
        if (platformKind == PlatformKind.DESKTOP) DesktopFloatingSurface(modifier, backdrop = backdrop, content = content)
        else LiquidGlassSurface(backdrop, modifier, role = GlassSurfaceRole.PANEL, softCard = true) { content() }
    } else {
        // The dock already owns the shared surface for all inspector views.
        Box(modifier) { content() }
    }
}

/** Icon actions can return to the page without stealing focus from a settings editor. */
internal val LocalReaderActionFinished = staticCompositionLocalOf<() -> Unit> { {} }

/** Watch the artwork viewport itself, not an invisible overlay that could intercept a drag or wheel. */
@Composable
internal fun Modifier.readerMouseEdgeReveal(topWidth: Dp, dockWidth: Dp, onReveal: () -> Unit): Modifier {
    val reveal by rememberUpdatedState(onReveal)
    return pointerInput(topWidth, dockWidth) {
        val edge = 16.dp.toPx()
        val sideClearance = 12.dp.toPx()
        val topHalf = topWidth.toPx() / 2f
        val dockHalf = dockWidth.toPx() / 2f
        awaitPointerEventScope {
            var atEdge = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                if (event.type == PointerEventType.Exit) { atEdge = false; continue }
                if (event.type != PointerEventType.Enter && event.type != PointerEventType.Move) continue
                val x = mouse.position.x
                val y = mouse.position.y
                val band = edge.coerceAtMost(size.height / 4f)
                val withinWidth = x >= sideClearance && x < size.width - sideClearance
                val fromCenter = kotlin.math.abs(x - size.width / 2f)
                val inside = withinWidth && y >= 0f && y < size.height &&
                    (y < band && fromCenter <= topHalf || y >= size.height - band && fromCenter <= dockHalf)
                // A drag crossing the edge must not spend the next intentional hover.
                if (!inside) atEdge = false
                else if (!atEdge && !mouse.pressed && !mouse.previousPressed && !mouse.isConsumed) {
                    atEdge = true
                    reveal()
                }
            }
        }
    }
}

/** Observe gestures the artwork accepted. Child taps, hover and unconsumed movement keep the tools available. */
@Composable
internal fun Modifier.readerArtworkGesture(enabled: Boolean, onRead: () -> Unit): Modifier {
    val read by rememberUpdatedState(onRead)
    return if (!enabled) this else pointerInput(Unit) {
        val origins = mutableMapOf<PointerId, Offset>()
        val slopSquared = viewConfiguration.touchSlop * viewConfiguration.touchSlop
        awaitPointerEventScope {
            var reported = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                if (event.type == PointerEventType.Scroll) {
                    if (event.changes.any { it.isConsumed && it.scrollDelta != Offset.Zero }) read()
                    continue
                }
                if (origins.isEmpty() && event.changes.none { it.pressed }) continue
                for (change in event.changes) {
                    if (change.pressed && !change.previousPressed) origins[change.id] = change.position
                    val origin = origins[change.id]
                    if (!reported && origin != null && change.previousPressed && change.isConsumed &&
                        change.position != change.previousPosition &&
                        (change.position - origin).getDistanceSquared() >= slopSquared) {
                        reported = true
                        read()
                    }
                    if (!change.pressed) origins.remove(change.id)
                }
                if (origins.isEmpty()) reported = false
            }
        }
    }
}

/** Attach only to real control surfaces so the space between the two desktop capsules belongs to the page. */
internal fun Modifier.readerControlContact(holds: MutableInteractionSource): Modifier = pointerInput(holds) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val press = PressInteraction.Press(down.position)
        holds.tryEmit(press)
        var released = false
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
            released = true
        } finally {
            holds.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
        }
    }
}

/** Keep the actual page tree in one slot while an optional desktop inspector opens beside it. */
@Composable
internal fun ReaderWorkspace(
    canDock: Boolean,
    panelVisible: Boolean,
    panelWidth: Dp,
    panel: @Composable () -> Unit,
    content: @Composable (inspectorMounted: Boolean) -> Unit,
) {
    val motion = LocalMotionEnabled.current
    val transition = updateTransition(canDock && panelVisible, label = "reader-inspector")
    val reveal = transition.animateFloat(transitionSpec = {
        if (!motion || !canDock) snap() else if (targetState) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing)
        else tween(MangaMotion.Quick, easing = MangaMotion.ExitEasing)
    }, label = "reader-inspector-surface") { if (it) 1f else 0f }
    val mounted = canDock && (panelVisible || motion && (transition.currentState || transition.isRunning))
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxHeight()) { content(mounted) }
        if (mounted) {
            val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
            // A changing width causes every visible strip page to remeasure and rebase its
            // scroll offset. Reserve the final width once and move only the inspector's ink.
            Box(Modifier.width(panelWidth).fillMaxHeight().graphicsLayer {
                val amount = if (motion) reveal.value else 1f
                translationX = side * 18.dp.toPx() * (1f - amount)
                alpha = amount
            }.padding(start = 6.dp, top = 8.dp, end = 8.dp, bottom = 8.dp).motionInputGate(panelVisible)) {
                DesktopFloatingSurface(Modifier.fillMaxSize(), content = panel)
            }
        }
    }
}

/** Both edges of the reader use the same visibility transition without moving the actual pages. */
@Composable
internal fun ReaderToolPresence(
    presence: Transition<Boolean>,
    top: Boolean,
    modifier: Modifier,
    content: @Composable (interactive: Boolean) -> Unit,
) {
    val motion = LocalMotionEnabled.current
    val travel = presence.animateFloat(transitionSpec = {
        when {
            !motion -> snap()
            targetState -> spring(dampingRatio = .91f, stiffness = if (top) 780f else 610f)
            else -> spring(dampingRatio = 1f, stiffness = 1_050f)
        }
    }, label = if (top) "reader-title-travel" else "reader-dock-travel") { if (it) 1f else 0f }
    if (!presence.targetState && (!motion || (!presence.currentState && !presence.isRunning))) return
    Box(modifier.graphicsLayer {
        val amount = if (motion) travel.value.coerceIn(0f, 1f) else 1f
        val remaining = 1f - amount
        // Keep the insets and the content height fixed even when the exit reverses halfway.
        transformOrigin = TransformOrigin(.5f, if (top) 0f else 1f)
        val retreat = if (top) -minOf(28.dp.toPx(), size.height * .38f)
            else minOf(38.dp.toPx(), size.height * .42f)
        translationY = retreat * remaining
        scaleX = 1f - (if (top) .008f else .018f) * remaining
        scaleY = scaleX
        alpha = 1f - remaining * remaining
    }) { content(presence.targetState) }
}

/** Leave artwork visible between the desktop chapter identity and the workspace tools. */
@Composable
internal fun ReaderHeadingBar(
    desktop: Boolean, backdrop: HazeState, interactive: Boolean,
    identityInteraction: MutableInteractionSource, toolsInteraction: MutableInteractionSource,
    holds: MutableInteractionSource, modifier: Modifier, hasTools: Boolean = true,
    identity: @Composable RowScope.() -> Unit, tools: @Composable RowScope.() -> Unit,
) {
    if (desktop) {
        Row(modifier, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            ReaderHeadingCapsule(backdrop, desktop, interactive, identityInteraction, holds,
                Modifier.weight(1f, fill = false).widthIn(max = 468.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)), identity)
            if (hasTools) {
                Spacer(Modifier.width(10.dp))
                ReaderHeadingCapsule(backdrop, desktop, interactive, toolsInteraction, holds, Modifier, tools)
            }
        }
    } else Box(modifier) {
        ReaderHeadingCapsule(backdrop, desktop, interactive, identityInteraction, holds, Modifier.fillMaxWidth()) {
            identity()
            tools()
        }
    }
}

@Composable
private fun ReaderHeadingCapsule(
    backdrop: HazeState, desktop: Boolean, interactive: Boolean, interaction: MutableInteractionSource,
    holds: MutableInteractionSource, modifier: Modifier, content: @Composable RowScope.() -> Unit,
) {
    LiquidGlassSurface(backdrop, modifier, role = if (desktop) GlassSurfaceRole.READING_DOCK else GlassSurfaceRole.NAVIGATION,
        cornerRadius = if (desktop) 22.dp else 28.dp, preferSource = true, trackPointer = true,
        interactionSource = interaction, softCard = true) {
        // Keep the hit target and its exit gate inside the rounded glass, including during a fade.
        Row(Modifier.motionInputGate(interactive).hoverable(interaction, enabled = desktop && interactive)
            .heightIn(min = 52.dp).readerControlContact(holds).padding(horizontal = if (desktop) 6.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

internal val ReaderDockActionSize = if (platformKind == PlatformKind.ANDROID) 48.dp else 44.dp

/** Keep the ruler and action menu mounted when the dock moves between one and two rows. */
@Composable
internal fun ReaderDockGroups(desktop: Boolean, modifier: Modifier, progress: @Composable () -> Unit, actions: @Composable () -> Unit) {
    Layout(modifier = modifier.fillMaxWidth().pointerInput(Unit) {}.padding(horizontal = 10.dp, vertical = 4.dp), content = {
        Box { progress() }
        Box { actions() }
    }) { children, bounds ->
        val width = bounds.maxWidth
        val actionSize = ReaderDockActionSize.roundToPx().coerceAtLeast(1)
        val gap = 10.dp.roundToPx()
        val minRuler = (370.dp * fontScale.coerceAtLeast(1f)).roundToPx()
        // Two chapter buttons, overflow and download must fit together. Extra space can show
        // the picture and discussion actions before giving the rest back to the ruler.
        val slots = ((width - minRuler - gap) / actionSize).coerceIn(0, 6)
        val inline = desktop && slots >= 4
        val actionsWidth = if (inline) slots * actionSize else width
        val rulerWidth = if (inline) width - gap - actionsWidth else width
        val ruler = children[0].measure(bounds.copy(minWidth = rulerWidth, maxWidth = rulerWidth, minHeight = 0))
        val actionsHeight = if (inline) bounds.maxHeight else (bounds.maxHeight - ruler.height).coerceAtLeast(0)
        val actionRow = children[1].measure(bounds.copy(minWidth = actionsWidth, maxWidth = actionsWidth,
            minHeight = 0, maxHeight = actionsHeight))
        val height = (if (inline) maxOf(ruler.height, actionRow.height) else ruler.height + actionRow.height)
            .coerceIn(bounds.minHeight, bounds.maxHeight)
        layout(width, height) {
            ruler.placeRelative(0, if (inline) (height - ruler.height) / 2 else 0)
            actionRow.placeRelative(if (inline) rulerWidth + gap else 0,
                if (inline) (height - actionRow.height) / 2 else ruler.height)
        }
    }
}

/** A large counter, source picker and readiness button can leave less than a
 * thumb's travel in split screen. Measure the actual controls, keeping one
 * slider and one keyboard/gesture owner through width changes. */
@Composable
internal fun ReaderProgressLane(
    leading: @Composable () -> Unit, trailing: @Composable () -> Unit, rail: @Composable () -> Unit,
) {
    Layout(modifier = Modifier.fillMaxWidth(), content = {
        Box { leading() }
        Box { rail() }
        Row(verticalAlignment = Alignment.CenterVertically) { trailing() }
    }) { cells, bounds ->
        val width = bounds.maxWidth
        val loose = bounds.copy(minWidth = 0, minHeight = 0)
        val first = cells[0].measure(loose)
        val last = cells[2].measure(loose.copy(maxWidth = (width - first.width).coerceAtLeast(0)))
        val gap = (width - first.width - last.width).coerceAtLeast(0)
        val toolsHeight = maxOf(first.height, last.height)
        val separate = gap < 116.dp.roundToPx() &&
            bounds.maxHeight >= toolsHeight + 48.dp.roundToPx() + ReaderDockActionSize.roundToPx()
        val lane = if (separate) width else gap
        val slider = cells[1].measure(loose.copy(minWidth = lane, maxWidth = lane))
        val height = (if (separate) slider.height + toolsHeight else maxOf(slider.height, toolsHeight))
            .coerceIn(bounds.minHeight, bounds.maxHeight)
        layout(width, height) {
            val middle = if (separate) slider.height + toolsHeight / 2 else height / 2
            first.placeRelative(if (separate && last.width == 0) gap / 2 else 0, middle - first.height / 2)
            slider.placeRelative(if (separate) 0 else first.width, if (separate) 0 else (height - slider.height) / 2)
            last.placeRelative(if (separate && first.width == 0) gap / 2 else width - last.width, middle - last.height / 2)
        }
    }
}

private data class RulerOriginals(
    val ranges: List<IntRange> = emptyList(),
    val visible: IntRange = IntRange.EMPTY,
    val step: Int = 1,
    val contiguous: Int = 0,
) {
    val edge: Int get() = if (step > 0) visible.last else visible.first

    // Observations arrive as sorted non-overlapping runs, including isolated hits.
    fun containsPage(index: Int): Boolean = ranges.binarySearch { run ->
        when {
            run.last < index -> -1
            run.first > index -> 1
            else -> 0
        }
    } >= 0
}

/** The tracker publishes sorted, freshness-checked observations. A request, decoded
 * preview or replacement from another source does not prove primary original availability. */
@Composable
private fun rememberReadyOriginals(pageCount: Int): RulerOriginals {
    val tracker = LocalReaderPreparationTracker.current ?: return RulerOriginals()
    val replacements = LocalReaderPageRepair.current?.state?.replacements?.keys.orEmpty()
    return key(tracker, replacements, pageCount) {
        val ranges = remember {
            tracker.state.map { state ->
                if (!state.active || state.pageCount != pageCount) return@map RulerOriginals()
                val observed = buildList<IntRange> {
                    var start = -1
                    var last = -1
                    for (row in state.pages) {
                        if (row.originalPresent != true || row.pageIndex in replacements || row.pageIndex !in 0 until pageCount) continue
                        if (start < 0 || row.pageIndex != last + 1) {
                            if (start >= 0) add(start..last)
                            start = row.pageIndex
                        }
                        last = row.pageIndex
                    }
                    if (start >= 0) add(start..last)
                }
                // The count in the prefetch badge can include islands. Only walk
                // adjacent AHEAD rows outwards from the actual visible spread/strip.
                val visible = state.firstVisible..state.lastVisible
                val step = if (state.direction < 0) -1 else 1
                val edge = if (step > 0) visible.last else visible.first
                var contiguous = 0
                if (!visible.isEmpty() && visible.first >= 0 && visible.last < pageCount) {
                    val pages = state.pages
                    var i = pages.binarySearchBy(edge + step) { it.pageIndex }
                    while (i in pages.indices) {
                        val row = pages[i]
                        if (row.role != ReaderPreparationRole.AHEAD ||
                            row.pageIndex != edge + step * (contiguous + 1) || row.originalPresent != true ||
                            row.pageIndex in replacements || row.pageIndex !in 0 until pageCount) break
                        contiguous++
                        i += step
                    }
                }
                RulerOriginals(observed, visible, step, contiguous)
            }.distinctUntilChanged()
        }
        ranges.collectAsStateWithLifecycle(initialValue = RulerOriginals()).value
    }
}

/** Keeps Material's seek, keyboard and accessibility behavior, with a quiet track and stable thumb slot. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSeekBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    enabled: Boolean = true,
    label: String,
    interactions: MutableInteractionSource = remember { MutableInteractionSource() },
    valueLabel: ((Float) -> String)? = null,
    pageCount: Int? = null,
    currentPage: Int? = null,
    collections: Set<PageSpread> = emptySet(),
    paragraphCount: Int? = null,
    inspectionUnit: String? = null,
    spreads: List<PageSpread> = emptyList(),
    previewContent: (@Composable (Int) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val pressed by interactions.collectIsPressedAsState()
    val dragged by interactions.collectIsDraggedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val keyboardFocus = focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val layoutDirection = LocalLayoutDirection.current
    val stopCount = pageCount ?: paragraphCount
    val lastHoverIndex = (stopCount ?: 0) - 1
    val desktopRuler = platformKind == PlatformKind.DESKTOP && stopCount != null
    val floatingRulerLabel = pageCount != null || desktopRuler || (platformKind == PlatformKind.ANDROID && stopCount != null)
    val canInspect = enabled && desktopRuler && lastHoverIndex > 0
    var hoverIndex by remember(canInspect, lastHoverIndex, layoutDirection) { mutableIntStateOf(-1) }
    val hovering = hoverIndex >= 0
    val contrast = LocalGlassAccessibilitySettings.current.increaseContrast
    val engaged = enabled && (pressed || dragged)
    val motion = LocalMotionEnabled.current
    val engagement = animateFloatAsState(
        if (engaged) 1f else 0f,
        if (motion) spring(dampingRatio = if (engaged) .9f else 1f,
            stiffness = if (engaged) MangaMotion.PressAttackStiffness else 760f) else snap(),
        label = "reader-slider-engagement",
    )
    val fraction = ((value - valueRange.start) /
        (valueRange.endInclusive - valueRange.start).coerceAtLeast(.001f)).coerceIn(0f, 1f)
    val inspect = canInspect && !engaged && hovering
    val bubbleFraction = if (inspect) hoverIndex.toFloat() / lastHoverIndex else fraction
    val bubbleShown = enabled && (engaged || hovering || floatingRulerLabel && keyboardFocus)
    val rulerWindow = dev.mangaflow.ui.LocalMangaWindow.current
    val showContent = previewContent != null && (engaged || inspect) && floatingRulerLabel &&
        rulerWindow.height >= 340.dp && rulerWindow.width >= 224.dp && LocalDensity.current.fontScale < 1.65f
    val bubbleReveal = animateFloatAsState(if (bubbleShown) 1f else 0f,
        if (motion) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(), label = "reader-ruler-preview")
    val foreground = if (enabled) colors.primary else colors.onSurface.copy(alpha = .30f)
    val previewValue = if (inspect) hoverIndex.toFloat().coerceIn(valueRange) else value.coerceIn(valueRange)
    val originals = if (pageCount != null && pageCount > 1) rememberReadyOriginals(pageCount) else remember { RulerOriginals() }
    val readyOriginals = originals.ranges
    val target = originals.contiguous.toFloat()
    val extension = remember(originals.edge, originals.step, motion) { Animatable(target) }
    LaunchedEffect(extension, target) {
        if (motion && target > extension.value) extension.animateTo(target,
            tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing))
        else extension.snapTo(target)
    }
    // The real thumb always follows the pointer. Only a short trailing edge
    // responds to speed. Dropping/cancelling a gesture never animates the value.
    val trace = if (currentPage != null && motion && enabled) animateFloatAsState(fraction,
        if (engaged) spring(dampingRatio = 1f, stiffness = 1150f) else snap(), label = "ruler-contact") else null
    val landed = if (currentPage != null && motion && enabled) animateFloatAsState(currentPage.toFloat(),
        spring(dampingRatio = 1f, stiffness = MangaMotion.GestureStiffness), label = "ruler-page") else null
    val saved = remember(collections, lastHoverIndex) {
        collections.filter { it.first in 0..lastHoverIndex && it.last in it.first..lastHoverIndex }
            .sortedBy { it.first }
    }
    fun savedAt(index: Int): String? = when {
        collections.isEmpty() -> null
        PageSpread(index) in collections -> if (paragraphCount != null) "已加书签" else "已收藏"
        (index > 0 && PageSpread(index - 1, index) in collections) ||
            (index < lastHoverIndex && PageSpread(index, index + 1) in collections) -> "已收藏跨页"
        else -> null
    }
    val previewIndex = if (inspect) hoverIndex else value.roundToInt().coerceIn(0, lastHoverIndex.coerceAtLeast(0))
    val pair = remember(previewIndex, spreads) {
        if (spreads.isEmpty()) null else spreads.getOrNull(spreads.indexOfReaderPage(previewIndex))?.takeIf { it.second != null }
    }
    val previewText = valueLabel?.invoke(previewValue) ?: pageCount?.let { count ->
        if (pair == null) "${previewIndex + 1} / $count" else "${pair.first + 1}–${pair.last + 1} / $count"
    } ?: "${(fraction * 100f).roundToInt()}%"
    val originIndex = currentPage ?: value.roundToInt()
    val compareToCurrent = inspect || engaged && currentPage != null
    val previewStatus = remember(previewIndex, pair, originals, collections, lastHoverIndex, compareToCurrent, originIndex, pageCount, inspectionUnit) {
        val offset = if (pair?.contains(originIndex) == true) 0 else (pair?.first ?: previewIndex) - originIndex
        val unit = inspectionUnit ?: if (pageCount == null) "段" else "页"
        val relative = when {
            !compareToCurrent -> null
            offset == 0 -> "当前位置"
            offset < 0 -> "回退 ${-offset} $unit"
            else -> "前进 $offset $unit"
        }
        val ready = if (pair == null) originals.containsPage(previewIndex)
            else originals.containsPage(pair.first) && originals.containsPage(pair.last)
        listOfNotNull(relative, "已备原图".takeIf { ready }, savedAt(previewIndex)).joinToString(" · ")
    }
    // Continuous reading/scrubbing is silent; the preview and release commit are the feedback.
    val density = LocalDensity.current
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val changeValue by rememberUpdatedState(onValueChange)
    val finishChange by rememberUpdatedState(onValueChangeFinished)
    fun railPosition(x: Float, width: Int, inset: Float): Float {
        val at = ((x - inset) / (width - 2f * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
        return if (layoutDirection == LayoutDirection.Rtl) 1f - at else at
    }
    val mouseSeek = if (!canInspect) Modifier else Modifier.pointerInput(valueRange, layoutDirection, interactions) {
        val inset = 12.dp.toPx()
        fun seek(x: Float) {
            val position = railPosition(x, size.width, inset)
            changeValue(valueRange.start + position * (valueRange.endInclusive - valueRange.start))
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            val trackWidth = size.width
            // One hit surface owns the whole desktop lane. Crossing the thumb or
            // exiting the rail must not hand the drag to the slider/window underneath.
            down.consume()
            val drag = DragInteraction.Start()
            interactions.tryEmit(drag)
            var released = false
            try {
                seek(down.position.x)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                    pointer.consume()
                    if (size.width != trackWidth || event.changes.size != 1) break
                    val up = !pointer.pressed || (down.type == PointerType.Mouse &&
                        event.type == PointerEventType.Release && !event.buttons.isPrimaryPressed)
                    if (up || pointer.position.x != pointer.previousPosition.x) seek(pointer.position.x)
                    if (up) {
                        released = true
                        finishChange()
                        break
                    }
                }
            } finally {
                interactions.tryEmit(if (released) DragInteraction.Stop(drag) else DragInteraction.Cancel(drag))
            }
        }
    }
    val readPointer = if (!canInspect) Modifier else Modifier.pointerInput(lastHoverIndex, layoutDirection) {
        val inset = 12.dp.toPx()
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse }
                if (event.type == PointerEventType.Exit || mouse == null || mouse.pressed ||
                    mouse.position.x < 0f || mouse.position.x >= size.width ||
                    mouse.position.y < 0f || mouse.position.y >= size.height) {
                    hoverIndex = -1
                    continue
                }
                if (event.type != PointerEventType.Enter && event.type != PointerEventType.Move) continue
                hoverIndex = (railPosition(mouse.position.x, size.width, inset) * lastHoverIndex).roundToInt()
            }
        }
    }
    BoxWithConstraints(modifier.height(48.dp).then(readPointer)) {
        val bubbleWidth = minOf(76.dp * fontScale, maxWidth)
        val travel = (maxWidth - 24.dp).coerceAtLeast(0.dp)
        val travelPx = with(density) { travel.toPx() }
        // Bound work per frame by the physical rail, even with many saved pictures.
        val marks = remember(saved, lastHoverIndex, travelPx, density) {
            val separation = with(density) { 4.dp.toPx() }
            var lastX = Float.NEGATIVE_INFINITY
            saved.filter { picture ->
                val x = picture.first * travelPx / lastHoverIndex.coerceAtLeast(1)
                if (x - lastX < separation) false else {
                    lastX = x
                    true
                }
            }
        }
        val bubbleLimit = (maxWidth - bubbleWidth).coerceAtLeast(0.dp)
        val thumbX = 12.dp + travel * bubbleFraction
        val bubbleX = (thumbX - bubbleWidth / 2f).coerceIn(0.dp, bubbleLimit)
        val origin = ((thumbX - bubbleX) / bubbleWidth.coerceAtLeast(1.dp)).coerceIn(0f, 1f)
        val bubble: @Composable (Modifier, Float) -> Unit = { placement, pivot ->
            val body = placement.heightIn(min = 24.dp).graphicsLayer {
                val amount = bubbleReveal.value.coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(pivot, 1f)
                alpha = amount
                scaleX = .87f + amount * .13f
                scaleY = .72f + amount * .28f
                if (!desktopRuler) translationY = (1f - amount) * 10.dp.toPx()
            }.clearAndSetSemantics { }
            val caption: @Composable () -> Unit = {
                Column(Modifier.padding(horizontal = 10.dp, vertical = if (floatingRulerLabel) 5.dp else 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (showContent) previewContent?.invoke(previewIndex)
                    Text(mangaNumberText(previewText), color = colors.onSurface,
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        fontSize = if (floatingRulerLabel) 15.sp else 12.sp,
                        lineHeight = if (floatingRulerLabel) 20.sp else 17.sp, textAlign = TextAlign.Center,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    if (floatingRulerLabel && previewStatus.isNotEmpty()) {
                        Text(previewStatus, color = colors.primary, style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (desktopRuler) DesktopFloatingSurface(body, DesktopFloatKind.Tooltip, content = caption)
            else Surface(modifier = body, shape = if (floatingRulerLabel) RoundedCornerShape(13.dp) else RoundedCornerShape(50),
                color = colors.surface,
                contentColor = colors.onSurface, shadowElevation = if (bubbleShown) 2.dp else 0.dp,
                tonalElevation = 0.dp, content = caption)
        }
        if (floatingRulerLabel) {
            val revealing by remember(bubbleReveal) { derivedStateOf { bubbleReveal.value > 0f } }
            if (enabled && (bubbleShown || revealing)) {
                val position = remember(density) { ReaderRulerLabelPosition(with(density) { 4.dp.roundToPx() }) }
                // Keep the anchor on the ruler and measure the label outside the dock's clipped surface.
                Box(Modifier.align(Alignment.TopStart).offset(x = thumbX - .5.dp).width(1.dp).fillMaxHeight()) {
                    Popup(popupPositionProvider = position, properties = PopupProperties(focusable = false)) {
                        // A cached single page or spread can arrive after the pause threshold.
                        // Keep the number centred on the same x throughout the gesture.
                        val width = (if (pageCount != null) 192.dp else 164.dp) * fontScale.coerceAtMost(1.5f)
                        val available = (rulerWindow.width - 24.dp).coerceAtLeast(1.dp)
                        bubble(Modifier.padding(3.dp).width(width.coerceAtMost(available)), .5f)
                    }
                }
            }
        } else {
            bubble(Modifier.align(Alignment.TopStart).offset(x = bubbleX, y = (-16).dp).width(bubbleWidth),
                if (layoutDirection == LayoutDirection.Rtl) 1f - origin else origin)
        }
        Slider(
            value = value.coerceIn(valueRange),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            enabled = enabled,
            valueRange = valueRange,
            interactionSource = interactions,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).align(Alignment.BottomCenter)
                .semantics {
                    contentDescription = label
                    val index = value.roundToInt()
                    val states = listOfNotNull(valueLabel?.invoke(value.coerceIn(valueRange)),
                        "已备原图".takeIf { originals.containsPage(index) }, savedAt(index))
                    if (states.isNotEmpty()) stateDescription = states.joinToString("，")
                },
            thumb = {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(24.dp)) {
                        val sign = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
                        val drag = if (engaged && trace != null)
                            ((fraction - trace.value) * travelPx / 24.dp.toPx()).coerceIn(-1f, 1f) * sign else 0f
                        val turn = if (!engaged && currentPage != null && landed != null && value.roundToInt() == currentPage)
                            (currentPage - landed.value).coerceIn(-1f, 1f) * sign else 0f
                        val width = (11f + 6f * engagement.value + 3f * kotlin.math.abs(drag)).dp.toPx()
                        val height = (11f - engagement.value - 1.5f * kotlin.math.abs(drag)).dp.toPx()
                        if (focused) drawCircle(foreground.copy(alpha = .25f), radius = 11.dp.toPx())
                        val accent = if (engaged) drag else turn
                        if (kotlin.math.abs(accent) > .02f) {
                            val amount = kotlin.math.abs(accent)
                            val radius = (8f + 3f * amount).dp.toPx()
                            drawArc(foreground.copy(alpha = .68f * amount),
                                startAngle = if (accent > 0f) 115f else -65f, sweepAngle = 130f, useCenter = false,
                                topLeft = center - Offset(radius, radius), size = Size(radius * 2f, radius * 2f),
                                style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
                        }
                        val inset = 1.5.dp.toPx()
                        drawRoundRect(colors.surface, Offset(center.x - width / 2f - inset, center.y - height / 2f - inset),
                            Size(width + 2 * inset, height + 2 * inset), CornerRadius(height / 2f + inset))
                        drawRoundRect(foreground, Offset(center.x - width / 2f, center.y - height / 2f),
                            Size(width, height), CornerRadius(height / 2f))
                    }
                }
            },
            track = {
                Canvas(Modifier.fillMaxWidth().height(if (currentPage == null) 6.dp else 18.dp)) {
                    val middle = size.height / 2f
                    val start = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                    val end = if (layoutDirection == LayoutDirection.Rtl) 0f else size.width
                    val width = (2.5f + engagement.value).dp.toPx()
                    drawLine(colors.onSurface.copy(alpha = if (contrast) .48f else .16f), Offset(start, middle),
                        Offset(end, middle), width, StrokeCap.Round)
                    // Half-page boundaries keep separated runs distinct, including one-page hits.
                    for (range in readyOriginals) {
                        val from = ((range.first - .5f) / lastHoverIndex).coerceIn(0f, 1f)
                        val to = ((range.last + .5f) / lastHoverIndex).coerceIn(0f, 1f)
                        if (to <= fraction) continue
                        drawLine(foreground.copy(alpha = if (contrast) .65f else .34f),
                            Offset(start + (end - start) * from, middle),
                            Offset(start + (end - start) * to, middle), width, StrokeCap.Butt)
                    }
                    // Use real page boundaries. Keep even a long chapter's rail quiet.
                    if (pageCount != null && pageCount >= 12 && size.width >= 104.dp.toPx()) {
                        val interval = when {
                            pageCount <= 40 -> 5
                            pageCount <= 80 -> 10
                            else -> ((pageCount + 79) / 80) * 10
                        }
                        for (page in interval until pageCount step interval) {
                            val at = (page - 1f) / (pageCount - 1)
                            if (at <= fraction) continue
                            drawCircle(colors.onSurface.copy(alpha = if (contrast) .68f else .34f),
                                radius = 1.35.dp.toPx(), center = Offset(start + (end - start) * at, middle))
                        }
                    }
                    if (fraction > 0f) drawLine(foreground, Offset(start, middle),
                        Offset(start + (end - start) * fraction, middle), width, StrokeCap.Round)
                if (paragraphCount != null && paragraphCount > 1 && currentPage == null) {
                    drawInspectionTicks(start, end, fraction, engagement.value, foreground, paragraphCount - 1)
                }
                if (lastHoverIndex > 0 && currentPage != null) {
                    drawInspectionTicks(start, end, bubbleFraction, if (inspect) 1f else engagement.value,
                        foreground, lastHoverIndex)
                        val stepPx = (end - start) / lastHoverIndex
                        if (target > 0f && currentPage in originals.visible && !engaged && value.roundToInt() == currentPage) {
                            // Shrinking or expiring a range is immediate. A changing
                            // observation can never draw past its last verified page.
                            val extent = extension.value.coerceIn(0f, target)
                            val leading = originals.edge + .5f * originals.step
                            val ending = (leading + extent * originals.step).coerceIn(0f, lastHoverIndex.toFloat())
                            // Keep verified pages in the same lane as the seek thumb.
                            // When reading back the endpoint sits on the filled portion.
                            val head = Offset(start + ending * stepPx, middle)
                            if (originals.step > 0) drawLine(foreground.copy(alpha = if (contrast) .86f else .54f),
                                Offset(start + leading * stepPx, middle), head, width, StrokeCap.Butt)
                            drawCircle(colors.surface, 3.25.dp.toPx(), head)
                            drawCircle(foreground, 2.dp.toPx(), head)
                            if (motion && extent < target) drawCircle(foreground.copy(alpha = .46f),
                                4.dp.toPx(), head, style = Stroke(1.dp.toPx()))
                        }
                        // A bookmark is a point above the reading lane, never a
                        // guessed prefetch range. Merge only visually coincident marks.
                        for (picture in marks) {
                            val x = start + picture.first * stepPx
                            val y = middle - 6.dp.toPx()
                            val ink = colors.tertiary
                            if (picture.last == picture.first + 1) drawLine(ink, Offset(x, y),
                                Offset(start + picture.last * stepPx, y), 1.5.dp.toPx(), StrokeCap.Round)
                            drawCircle(ink, 2.dp.toPx(), Offset(x, y))
                        }
                    }
                    // Keep the visible page on the ruler as a reference until a scrub actually lands.
                    if (currentPage != null && lastHoverIndex > 0 && currentPage in 0..lastHoverIndex) {
                        val at = currentPage.toFloat() / lastHoverIndex
                        if (kotlin.math.abs(at - fraction) * size.width > 15.dp.toPx()) {
                            val anchor = Offset(start + (end - start) * at, middle)
                            drawCircle(colors.surface, radius = 4.dp.toPx(), center = anchor)
                            drawCircle(colors.onSurface, radius = 2.5.dp.toPx(), center = anchor)
                        }
                    }
                    if (inspect && hovering) drawCircle(colors.onSurface.copy(alpha = if (contrast) .80f else .52f),
                        radius = 2.5.dp.toPx(), center = Offset(start + (end - start) * bubbleFraction, middle))
                }
            },
        )
        // Avoid competing pointer detectors. Material still owns keyboard and accessibility
        // semantics, as well as all pointer input on Android and continuous settings sliders.
        if (canInspect) Box(Modifier.matchParentSize().then(mouseSeek))
    }
}

private class ReaderRulerLabelPosition(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.center.x - popupContentSize.width / 2
        val above = anchorBounds.top - gap - popupContentSize.height
        val below = anchorBounds.bottom + gap
        val y = if (above >= 0 || below + popupContentSize.height > windowSize.height) above else below
        return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}

@Composable
internal fun ReaderToggle(
    label: String,
    value: Boolean,
    description: String? = null,
    update: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
            .toggleable(value = value, interactionSource = interaction, indication = null,
                role = Role.Switch, onValueChange = update)
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(label, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
            if (description != null) Text(description, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 3.dp))
        }
        Box(Modifier.width(44.dp).height(32.dp), contentAlignment = Alignment.Center) {
            MotionSwitchThumb(value, interaction)
        }
    }
}
