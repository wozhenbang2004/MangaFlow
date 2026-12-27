package dev.mangaflow.ui.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.glass.rememberPersonaCue
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DesktopIconTooltip
import kotlinx.coroutines.launch

internal enum class MotionTabTreatment { Capsule, Soft, Underline }

private class TabEdges(index: Int) {
    val start = Animatable(index.toFloat())
    val end = Animatable(index + 1f)
}

/** One motion owner per rail. Static rails (including direct scrubbing) draw the target synchronously. */
@Composable
private fun rememberTabEdges(index: Int, count: Int, animate: Boolean): TabEdges? {
    if (!animate) return null
    val edges = remember(count) { TabEdges(index) }
    val latest = rememberUpdatedState(index)
    LaunchedEffect(edges) {
        val start = edges.start
        val end = edges.end
        snapshotFlow { latest.value }.collect { target ->
            if (start.value == target.toFloat() && end.value == target + 1f &&
                !start.isRunning && !end.isRunning) return@collect
            val forward = target > (start.value + end.value - 1f) * .5f
            // A reverse tap continues with the velocity of the previous gesture.
            val startVelocity = start.velocity
            val endVelocity = end.velocity
            launch {
                start.animateTo(target.toFloat(), spring(
                    dampingRatio = if (forward) MangaMotion.TabTrailingDamping else MangaMotion.TabLeadingDamping,
                    stiffness = if (forward) MangaMotion.TabTrailingStiffness else MangaMotion.TabLeadingStiffness,
                ), initialVelocity = startVelocity)
            }
            launch {
                end.animateTo(target + 1f, spring(
                    dampingRatio = if (forward) MangaMotion.TabLeadingDamping else MangaMotion.TabTrailingDamping,
                    stiffness = if (forward) MangaMotion.TabLeadingStiffness else MangaMotion.TabTrailingStiffness,
                ), initialVelocity = endVelocity)
            }
        }
    }
    return edges
}

/** Vertical adaptation of the same Ovio two-edge motion; labels and hit cells stay stationary. */
@Composable
internal fun MotionNavigationColumn(
    selected: Int,
    itemCount: Int,
    modifier: Modifier = Modifier,
    selectionVisible: Boolean = true,
    routeMarker: Boolean = false,
    item: @Composable (Int, Modifier) -> Unit,
) {
    if (itemCount <= 0) return
    val index = selected.coerceIn(0, itemCount - 1)
    val heights = remember(itemCount) { mutableStateMapOf<Int, Int>() }
    val preferences = LocalPlatformAccessibilityPreferences.current
    val edges = rememberTabEdges(index, itemCount,
        selectionVisible && LocalMotionEnabled.current && !preferences.touchExploration)
    val colors = MaterialTheme.colorScheme
    val indicator = colors.onSurface.copy(alpha = .075f)
    val mark = if (preferences.increaseContrast) colors.onSurface else colors.primary
    val solid = preferences.increaseContrast || preferences.reduceTransparency
    val dark = colors.surface.luminance() < .5f
    val routeStart = if (solid) lerp(colors.surface, mark, .17f) else mark.copy(alpha = if (dark) .18f else .13f)
    val routeEnd = if (solid) routeStart else mark.copy(alpha = if (dark) .072f else .045f)
    val rowGap = if (routeMarker) 2.dp else 6.dp
    Column(modifier.fillMaxWidth().padding(vertical = 3.dp).drawWithCache {
        if (!selectionVisible || heights.size != itemCount) return@drawWithCache onDrawBehind { }
        var y = 0f
        val gap = rowGap.roundToPx().toFloat()
        val starts = FloatArray(itemCount) { i ->
            y.also { y += heights.getValue(i) + gap }
        }
        val ends = FloatArray(itemCount) { i -> starts[i] + heights.getValue(i) }
        val cornerRadius = CornerRadius(14.dp.toPx())
        val rtl = layoutDirection == LayoutDirection.Rtl
        val wash = if (routeMarker) Brush.horizontalGradient(
            if (rtl) listOf(routeEnd, routeStart) else listOf(routeStart, routeEnd)) else null
        val markWidth = 3.dp.toPx()
        val markX = if (rtl) size.width - 3.dp.toPx() - markWidth else 3.dp.toPx()
        fun interpolate(position: Float, values: FloatArray): Float {
            val value = position.coerceIn(0f, itemCount - 1f)
            val from = value.toInt()
            val to = (from + 1).coerceAtMost(itemCount - 1)
            return values[from] + (values[to] - values[from]) * (value - from)
        }
        onDrawBehind {
            val top = edges?.start?.value ?: index.toFloat()
            val bottom = edges?.end?.value ?: (index + 1f)
            val start = interpolate(top, starts)
            val end = interpolate(bottom - 1f, ends)
            // A long jump should travel between rows, not turn into a full-column selection panel.
            val centerSlot = (top + bottom - 1f) * .5f
            val restingHeight = (interpolate(centerSlot, ends) - interpolate(centerSlot, starts)).coerceAtLeast(1f)
            val height = (end - start).coerceIn(restingHeight * .9f, restingHeight * 1.22f)
            val offset = ((start + end - height) / 2f).coerceIn(0f, (size.height - height).coerceAtLeast(0f))
            val origin = Offset(0f, offset)
            val area = Size(size.width, height)
            if (wash == null) {
                drawRoundRect(indicator, topLeft = origin, size = area, cornerRadius = cornerRadius)
            } else {
                drawRoundRect(wash, topLeft = origin, size = area, cornerRadius = cornerRadius)
                val markHeight = minOf(18.dp.toPx(), height * .36f)
                drawRoundRect(mark, Offset(markX, offset + (height - markHeight) / 2f),
                    Size(markWidth, markHeight), CornerRadius(markWidth / 2f))
            }
        }
    }.selectableGroup(), verticalArrangement = Arrangement.spacedBy(rowGap)) {
        repeat(itemCount) { i -> item(i, Modifier.onSizeChanged { heights[i] = it.height }) }
    }
}

// Keep each frame's color read inside the affected label, outside the selectable row.
@Composable
private fun AnimatedTabLabel(target: Color, motion: Boolean, content: @Composable (Color) -> Unit) {
    val ink = if (motion) animateColorAsState(target, tween(MangaMotion.Quick), label = "tab-label").value else target
    content(ink)
}

/** Both font weights are measured up front so a selection cannot move adjacent targets. */
@Composable
internal fun rememberTabLabelPixels(
    labels: List<String>, fontSize: TextUnit, selected: FontWeight, normal: FontWeight,
    textStyle: TextStyle = LocalTextStyle.current,
): List<Float> {
    val measure = rememberTextMeasurer()
    val style = textStyle.copy(fontSize = fontSize)
    val widths by remember(labels, measure, style, selected, normal) {
        derivedStateOf {
            val bold = style.copy(fontWeight = selected)
            val regular = style.copy(fontWeight = normal)
            labels.map { label ->
                val width = measure.measure(label, bold, maxLines = 1).size.width
                if (selected == normal) width.toFloat()
                else maxOf(width, measure.measure(label, regular, maxLines = 1).size.width).toFloat()
            }
        }
    }
    return widths
}

internal data class TabMeasurements(val pixels: List<Float>, val cells: List<Dp>)

/** Ovio Minimal Liquid Tabs, 81a1bcb: two independent edges, with stationary labels/hit regions. */
@Composable
internal fun MotionTabs(
    selected: Int,
    labels: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    track: Color = Color.Transparent,
    indicator: Color = foreground.copy(alpha = .10f),
    underline: Boolean = false,
    compact: Boolean = false,
    fullWidthIndicator: Boolean = false,
    controlHeight: Dp? = null,
    treatment: MotionTabTreatment = MotionTabTreatment.Capsule,
    fontSize: TextUnit = 13.sp,
    indicatorHeight: Dp? = null,
    indicatorCornerRadius: Dp? = null,
    selectedFontWeight: FontWeight = FontWeight.Medium,
    unselectedFontWeight: FontWeight = FontWeight.Medium,
    role: Role = Role.Tab,
    selectionVisible: Boolean = true,
    tooltips: List<String>? = null,
    selectionBackdrop: HazeState? = null,
    scrubPosition: State<Float?>? = null,
    enabled: Boolean = true,
    hoverLens: Boolean = false,
    singleAndroidTouchFeedback: Boolean = false,
    measurements: TabMeasurements? = null,
    leadingIcon: (@Composable (index: Int, interaction: MutableInteractionSource, color: Color) -> Unit)? = null,
    itemContent: (@Composable (index: Int, selected: Boolean, color: Color) -> Unit)? = null,
) {
    if (labels.isEmpty()) return
    val index = selected.coerceIn(labels.indices)
    val inGlassGroup = selectionBackdrop != null
    val preferences = LocalPlatformAccessibilityPreferences.current
    val motion = LocalMotionEnabled.current && !preferences.touchExploration
    val selectionAlpha = animateFloatAsState(if (selectionVisible) 1f else 0f,
        if (motion) tween(MangaMotion.Quick) else snap(), label = "tab-selection-presence")
    val feedback = rememberFeelFeedback()
    // One travel per committed tab change. Keep preview, press and data updates independent.
    val cue = rememberPersonaCue()
    val desktop = platformKind == PlatformKind.DESKTOP
    val pageTabs = treatment == MotionTabTreatment.Underline
    // The ink and the selection lens move independently. Never lift the word
    // (or a complete compound label) when the selected index changes.
    val arrival = if (leadingIcon == null || itemContent == null || desktop || !motion ||
        pageTabs || inGlassGroup || !enabled || !selectionVisible) null else {
        val settle = remember(labels.size) { Animatable(1f) }
        val lastIndex = remember(labels.size) { intArrayOf(index) }
        LaunchedEffect(index, settle) {
            if (lastIndex[0] != index) {
                lastIndex[0] = index
                settle.snapTo(0f)
                settle.animateTo(1f, tween(MangaMotion.SelectionSettle,
                    easing = androidx.compose.animation.core.LinearEasing))
            }
        }
        settle
    }
    val accessibility = if (inGlassGroup) LocalGlassAccessibilitySettings.current else null
    val surface = MaterialTheme.colorScheme.surface
    val contactInk = if (pageTabs) foreground else MaterialTheme.colorScheme.onSurface
    val groupTint = when {
        !inGlassGroup -> indicator
        accessibility?.increaseContrast == true -> lerp(surface, foreground, .36f)
        accessibility?.reduceTransparency == true -> lerp(surface, foreground, .18f)
        surface.luminance() > .5f -> Color.White.copy(alpha = .20f)
        else -> foreground.copy(alpha = .15f)
    }
    val inactiveInk = when {
        accessibility?.increaseContrast == true -> foreground
        inGlassGroup && treatment != MotionTabTreatment.Underline -> foreground.copy(alpha = .90f)
        else -> muted
    }
    val movingGroup = enabled && inGlassGroup && !compact && scrubPosition == null
    val movingGroupFill = movingGroup && treatment != MotionTabTreatment.Underline
    val keyNavigation = enabled && role == Role.Tab && labels.size > 1 &&
        (desktop || LocalInputModeManager.current.inputMode == InputMode.Keyboard)
    val focusTargets = if (keyNavigation) remember(labels.size) { List(labels.size) { FocusRequester() } } else null
    val direction = LocalLayoutDirection.current
    val contrastMark = preferences.increaseContrast && !pageTabs
    // Standard touch tabs already get immediate contact feedback from motionPress.
    // Keep the local press ink for other surfaces and accessibility/input modes.
    val singleTouchFeedback = singleAndroidTouchFeedback && platformKind == PlatformKind.ANDROID &&
        !inGlassGroup && scrubPosition == null && motion && !preferences.touchExploration &&
        !preferences.increaseContrast && !preferences.reduceTransparency &&
        LocalInputModeManager.current.inputMode == InputMode.Touch
    val selectionInteractions = remember(labels.size) { List(labels.size) { MutableInteractionSource() } }
    val groupPresses = if (movingGroupFill) selectionInteractions.map { it.collectIsPressedAsState() } else emptyList()
    val tabWidths = if (compact) remember(labels.size) { mutableStateMapOf<Int, Int>() } else null
    val density = LocalDensity.current
    val wrapLabels = controlHeight != null && treatment != MotionTabTreatment.Underline &&
        itemContent == null && density.fontScale > 1.3f
    val height = maxOf(controlHeight ?: if (compact) 38.dp else 48.dp,
        with(density) { fontSize.toDp() * (if (wrapLabels) 2.6f else 1.3f) + 16.dp })
    // Only plain text tabs use unequal slots. Glass scrubbing, icon groups and full
    // capsules have their own geometry and must keep their existing hit regions.
    val fitted = measurements?.takeIf {
        (pageTabs || treatment == MotionTabTreatment.Soft) && !compact && !inGlassGroup && !fullWidthIndicator && !hoverLens &&
            scrubPosition == null && leadingIcon == null && it.cells.size == labels.size &&
            it.pixels.size == labels.size && it.cells.all { width -> width > 0.dp }
    }
    val fillSegment = fullWidthIndicator && !compact
    val labelWidths = when {
        fitted != null -> fitted.pixels
        movingGroupFill || fillSegment && !movingGroup -> emptyList()
        else -> rememberTabLabelPixels(labels, fontSize, selectedFontWeight, unselectedFontWeight)
    }
    val frame = modifier.fillMaxWidth().height(height)
        .clip(if (compact) RectangleShape else RoundedCornerShape(14.dp)).background(track)
    val selectionInk = if (movingGroup) Modifier else {
        val edges = rememberTabEdges(index, labels.size, motion && scrubPosition == null)
        Modifier.drawWithCache {
            val slot = size.width / labels.size
            val total = fitted?.cells?.sumOf { it.value.toDouble() }?.toFloat() ?: 0f
            val samples = if (fillSegment) 0 else labels.size
            val slots = FloatArray(samples) { i ->
                if (fitted == null || total <= 0f) slot else size.width * fitted.cells[i].value / total
            }
            if (tabWidths != null && tabWidths.size != labels.size) return@drawWithCache onDrawBehind { }
            var x = if (compact) 10.dp.toPx() else 0f
            val centers = FloatArray(samples) { i ->
                if (tabWidths != null) {
                    val width = tabWidths.getValue(i).toFloat()
                    (x + width / 2f).also { x += width + 22.dp.toPx() }
                } else (x + slots[i] / 2f).also { x += slots[i] }
            }
            fun interpolate(position: Float, values: FloatArray): Float {
                val value = position.coerceIn(0f, labels.lastIndex.toFloat())
                val from = value.toInt()
                val to = (from + 1).coerceAtMost(labels.lastIndex)
                return values[from] + (values[to] - values[from]) * (value - from)
            }
            val widths = FloatArray(samples) { i ->
                (labelWidths[i] + (if (treatment == MotionTabTreatment.Underline) 4.dp else 24.dp).toPx()).coerceAtMost(
                    if (compact) labelWidths[i] + 24.dp.toPx() else (slots[i] - 6.dp.toPx()).coerceAtLeast(1f),
                )
            }
            val inset = 4.dp.toPx().coerceAtMost(slot / 2f)
            val stretchLimit = if (pageTabs) 1.60f else 1.28f
            val baseHeight = (indicatorHeight?.toPx() ?: when {
                pageTabs -> 2.dp.toPx()
                fillSegment -> size.height - 8.dp.toPx()
                else -> (if (compact) 28.dp else 32.dp).toPx()
            }).coerceAtLeast(1f)
            val baseline = size.height - 5.dp.toPx()
            val corner = indicatorCornerRadius?.toPx() ?: if (treatment == MotionTabTreatment.Soft) 10.dp.toPx() else null
            val tint = when {
                inGlassGroup && !pageTabs -> groupTint
                treatment == MotionTabTreatment.Capsule && (underline || compact) -> foreground.copy(alpha = .065f)
                else -> indicator
            }
            onDrawBehind {
                // Only the indicator follows the live drag. Labels and semantics own the settled tab.
                val scrub = scrubPosition?.value
                val alpha = if (scrubPosition == null) selectionAlpha.value
                    else if (scrub != null || selectionVisible) 1f else 0f
                if (alpha <= 0f) return@onDrawBehind
                val leading = scrub ?: edges?.start?.value ?: index.toFloat()
                val trailing = scrub?.plus(1f) ?: edges?.end?.value ?: (index + 1f)
                val start = if (fillSegment) leading.coerceIn(0f, labels.size.toFloat()) * slot + inset
                    else interpolate(leading, centers) - interpolate(leading, widths) / 2f
                val end = if (fillSegment) trailing.coerceIn(0f, labels.size.toFloat()) * slot - inset
                    else interpolate(trailing - 1f, centers) + interpolate(trailing - 1f, widths) / 2f
                val centerSlot = (leading + trailing - 1f) * .5f
                val restingWidth = (if (fillSegment) slot - inset * 2f else interpolate(centerSlot, widths)).coerceAtLeast(1f)
                // Long jumps keep a single travelling mark even when intermediate labels differ in width.
                val width = (end - start).coerceIn(restingWidth * .76f, restingWidth * stretchLimit).coerceAtMost(size.width)
                val x = ((start + end - width) * .5f).coerceIn(0f, (size.width - width).coerceAtLeast(0f))
                val stretch = (width / restingWidth - 1f).coerceAtLeast(0f)
                val h = baseHeight * (1f - .06f * stretch).coerceAtLeast(.8f)
                val topLeft = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - x - width else x,
                    if (pageTabs) baseline - h else (size.height - h) / 2)
                val pillSize = Size(width, h)
                val radius = CornerRadius(corner ?: h / 2)
                drawRoundRect(tint,
                    topLeft = topLeft, size = pillSize, cornerRadius = radius, alpha = alpha)
            }
        }
    }
    GlassTabRail(frame, if (movingGroup) selectionBackdrop else null, labels, index, selectionVisible,
        if (movingGroupFill) groupTint else indicator, selectionAlpha,
        underlineWidths = labelWidths.takeIf { movingGroup && !movingGroupFill },
        underlineHeight = indicatorHeight ?: 2.dp, pressedIndex = if (selectionVisible) groupPresses.indexOfFirst { it.value }
            .takeIf { it >= 0 } else null,
        onDetent = { feedback.perform(FeelEvent.Selection) }, onSelect = onSelect) { rowFrame, preview ->
        val row = rowFrame.then(selectionInk)
        val dock = if (desktop && enabled && hoverLens && !compact) row.dockLens(labels.size, foreground) else row
        Row(dock.padding(horizontal = if (compact) 10.dp else 0.dp).selectableGroup(),
            horizontalArrangement = if (compact) Arrangement.spacedBy(22.dp) else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { i, label ->
                val isSelected = selectionVisible && i == index
                val emphasized = selectionVisible && i == (preview ?: index)
                val interaction = selectionInteractions[i]
                val pressed = when {
                    movingGroupFill -> groupPresses[i].value
                    singleTouchFeedback || (desktop && !inGlassGroup) -> false
                    else -> interaction.collectIsPressedAsState().value
                }
                // Ordinary desktop tabs draw hover and keyboard focus above their contents in motionPress.
                val localFeedback = movingGroupFill || !desktop && (inGlassGroup || pageTabs)
                val focused = enabled && localFeedback && motionFocusVisible(interaction.collectIsFocusedAsState().value)
                val hovered = enabled && (localFeedback || inGlassGroup) && interaction.collectIsHoveredAsState().value
                val pressAlpha = if (singleTouchFeedback || desktop && !inGlassGroup) null else
                    animateFloatAsState(if (pressed) .06f else if (hovered) .035f else 0f,
                        if (motion) tween(MangaMotion.Quick) else snap(), label = "tab-press")
                // Reserve both weights so selecting a compact tab cannot shift its neighbours.
                val labelWidth = if (compact && itemContent == null) with(density) {
                    labelWidths[i].toDp()
                } else 0.dp
                val tab = if (tabWidths != null) Modifier.onSizeChanged { tabWidths[i] = it.width }
                    else Modifier.weight(fitted?.cells?.get(i)?.value ?: 1f)
                // Focus can travel without activating a network request, changing a model
                // or navigating away. Enter/Space keep the original selectable owner.
                val focus = if (focusTargets == null) Modifier else Modifier.focusRequester(focusTargets[i])
                    .onPreviewKeyEvent { event ->
                        if (event.isAltPressed || event.isShiftPressed || event.isMetaPressed || event.isCtrlPressed)
                            return@onPreviewKeyEvent false
                        val next = when (event.key) {
                            Key.MoveHome -> 0
                            Key.MoveEnd -> labels.lastIndex
                            Key.DirectionLeft -> i + if (direction == LayoutDirection.Ltr) -1 else 1
                            Key.DirectionRight -> i + if (direction == LayoutDirection.Ltr) 1 else -1
                            else -> return@onPreviewKeyEvent false
                        }
                        if (next !in labels.indices) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyDown && next != i) focusTargets[next].requestFocus()
                        true
                    }
                Box(tab.height(height).then(focus).personaContact(desktop && enabled && !isSelected).selectable(
                    selected = isSelected, enabled = enabled, role = role, interactionSource = interaction, indication = null,
                    onClick = {
                        if (!isSelected) {
                            feedback.perform(FeelEvent.Selection)
                            cue()
                        }
                        onSelect(i)
                    },
                ).then(if (movingGroupFill) Modifier else Modifier.motionPress(interaction, enabled,
                    pressedScale = 1f, showKeyboardFocus = desktop || !pageTabs, feedbackInk = contactInk)).drawBehind {
                    if (contrastMark && isSelected) {
                        // A high-contrast selection follows the cell shape. Reserve the outer
                        // edge for keyboard focus rather than adding a second horizontal mark.
                        val insetX = (if (compact) 1.5.dp else 4.dp).toPx()
                        val insetY = 5.dp.toPx()
                        val w = size.width - insetX * 2
                        val h = size.height - insetY * 2
                        if (w > 0f && h > 0f) drawRoundRect(foreground, Offset(insetX, insetY), Size(w, h),
                            cornerRadius = CornerRadius(if (movingGroupFill) h / 2f else minOf(10.dp.toPx(), h / 2f)),
                            style = Stroke(1.75.dp.toPx()))
                    }
                    val touchAlpha = if (!movingGroupFill || !isSelected) pressAlpha?.value ?: 0f else 0f
                    if (touchAlpha > 0f || focused) {
                        val x = if (movingGroupFill) GlassTabHorizontalInset.toPx() else 0f
                        val y = if (movingGroupFill) GlassTabVerticalInset.toPx() else 0f
                        val start = Offset(x, y)
                        val area = Size((size.width - 2 * x).coerceAtLeast(0f), (size.height - 2 * y).coerceAtLeast(0f))
                        val pill = CornerRadius(area.height / 2f)
                        if (touchAlpha > 0f) drawRoundRect(foreground.copy(alpha = touchAlpha), start, area,
                            cornerRadius = if (movingGroupFill) pill else CornerRadius(10.dp.toPx()))
                        if (focused) {
                            val stroke = 1.5.dp.toPx()
                            if (area.width > stroke && area.height > stroke) drawRoundRect(foreground,
                                start + Offset(stroke / 2f, stroke / 2f), Size(area.width - stroke, area.height - stroke),
                                cornerRadius = if (movingGroupFill) pill else CornerRadius(10.dp.toPx()),
                                style = Stroke(stroke))
                        }
                    }
                }.then(if (compact) Modifier.widthIn(min = labelWidth + 6.dp).padding(horizontal = 3.dp) else Modifier),
                    contentAlignment = Alignment.Center) {
                    val response = if (arrival == null || !isSelected) Modifier else Modifier.graphicsLayer {
                        val t = arrival.value
                        val rise = if (t < .32f) t / .32f else (1f - t) / .68f
                        val lift = rise * rise * (3f - 2f * rise)
                        translationY = -1.dp.toPx() * lift
                        scaleX = 1f + .025f * lift
                        scaleY = scaleX
                    }
                    AnimatedTabLabel(if (emphasized) foreground else inactiveInk, motion) { ink ->
                        if (leadingIcon != null && itemContent != null) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(response) { leadingIcon(i, interaction, ink) }
                                itemContent(i, isSelected, ink)
                            }
                        } else Box(contentAlignment = Alignment.Center) {
                            if (itemContent != null) itemContent(i, isSelected, ink)
                            else Text(label, color = ink, fontSize = fontSize,
                                    modifier = if (controlHeight != null) Modifier.padding(
                                        horizontal = if (treatment == MotionTabTreatment.Capsule) 8.dp else 2.dp) else Modifier,
                                    textAlign = TextAlign.Center,
                                    fontWeight = if (emphasized) selectedFontWeight else unselectedFontWeight,
                                    maxLines = if (wrapLabels) 2 else 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    DesktopIconTooltip(tooltips?.getOrNull(i), interaction, enabled && tooltips != null)
                }
            }
        }
    }
}
