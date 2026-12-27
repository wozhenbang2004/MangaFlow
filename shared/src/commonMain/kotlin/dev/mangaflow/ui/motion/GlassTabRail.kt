package dev.mangaflow.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.glass.GlassFinish
import dev.mangaflow.ui.glass.LocalGlassFinish
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private class TabRelease(val position: Float, val velocity: Float)

internal val GlassTabHorizontalInset = 3.dp
internal val GlassTabVerticalInset = 4.dp

/** The lens and its fill share a measured slot, behind the stationary input and text row. */
@Composable
internal fun GlassTabRail(
    modifier: Modifier,
    backdrop: HazeState?,
    labels: List<String>,
    selected: Int,
    selectionVisible: Boolean,
    color: Color,
    opacity: State<Float>,
    underlineWidths: List<Float>?,
    underlineHeight: Dp,
    pressedIndex: Int?,
    onDetent: () -> Unit,
    onSelect: (Int) -> Unit,
    content: @Composable (Modifier, Int?) -> Unit,
) {
    if (backdrop == null) {
        content(modifier, null)
        return
    }
    val access = LocalGlassAccessibilitySettings.current
    val colors = MaterialTheme.colorScheme
    val finish = LocalGlassFinish.current
    val opaque = finish == GlassFinish.SOLID || access.reduceTransparency || access.increaseContrast
    val motion = LocalMotionEnabled.current && !opaque && !LocalTouchExplorationEnabled.current
    val useLens = underlineWidths == null && motion
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    val index = rememberUpdatedState(selected)
    val front = remember(labels) { Animatable(selected.toFloat()) }
    val tail = remember(labels) { Animatable(selected.toFloat()) }
    var finger by remember(labels) { mutableStateOf<Float?>(null) }
    var rate by remember(labels) { mutableFloatStateOf(0f) }
    var hover by remember(labels, mirrored, selectionVisible, useLens) { mutableFloatStateOf(Float.NaN) }
    var release by remember(labels) { mutableStateOf<TabRelease?>(null) }
    var previewIndex by remember(labels) { mutableIntStateOf(-1) }
    val dragging by remember(labels) { derivedStateOf { finger != null && release == null } }

    LaunchedEffect(labels, motion) {
        var lastRelease: TabRelease? = null
        snapshotFlow { Triple(index.value, dragging, release) }.collect { (target, held, up) ->
            if (held) {
                front.stop()
            } else {
                var velocity = front.velocity
                if (up != null && up !== lastRelease && finger != null) {
                    front.snapTo(up.position)
                    if (release !== up) return@collect
                    finger = null
                    velocity = up.velocity.takeIf { it * (target - up.position) >= 0f } ?: 0f
                    lastRelease = up
                }
                if (!front.isRunning && front.value == target.toFloat() && velocity == 0f) return@collect
                if (motion) {
                    launch {
                        val reversing = velocity * (target - front.value) < 0f
                        front.animateTo(target.toFloat(), spring(MangaMotion.GestureDamping, MangaMotion.TabLeadingStiffness),
                            initialVelocity = if (reversing) velocity * .08f else velocity)
                    }
                } else front.snapTo(target.toFloat())
            }
        }
    }
    // The leading side follows raw drag samples. The trailing side catches up on a softer spring.
    LaunchedEffect(labels, motion) {
        snapshotFlow { finger ?: index.value.toFloat() }.collect { target ->
            if (!tail.isRunning && tail.value == target) return@collect
            if (motion) {
                val distance = target - tail.value
                val reversal = finger != null && rate * distance < 0f
                val velocity = tail.velocity.takeUnless { it * distance < 0f } ?: 0f
                val stiffness = when {
                    reversal -> MangaMotion.PressAttackStiffness
                    finger == null -> MangaMotion.TabTrailingStiffness
                    // Slow drags hold their shape. Flicks leave a longer, softer tail.
                    else -> MangaMotion.TabLeadingStiffness - 275f * (abs(rate) / 9f).coerceAtMost(1f)
                }
                launch {
                    tail.animateTo(target, spring(MangaMotion.PressDamping, stiffness),
                        initialVelocity = if (reversal) 0f else velocity)
                }
            } else tail.snapTo(target)
        }
    }
    // A neighbour press draws just the near shoulder towards it. Releasing activates
    // the tab; scrolling away unloads the pressure and leaves the current page in place.
    val shoulderTarget = if (useLens && !dragging && pressedIndex != null)
        .11f * (pressedIndex - selected).coerceIn(-1, 1) else 0f
    val shoulder = animateFloatAsState(shoulderTarget,
        if (useLens) spring(1f, MangaMotion.PressAttackStiffness) else snap(), label = "glass-tab-reach")
    val hovered by remember(labels, mirrored, selectionVisible, useLens) {
        derivedStateOf { abs(hover - index.value) <= .5f }
    }
    val pressureTarget = when {
        !useLens -> 0f
        dragging || pressedIndex == selected -> 1f
        pressedIndex != null -> .42f
        hovered -> .24f
        else -> 0f
    }
    val pressure = animateFloatAsState(pressureTarget,
        if (useLens) spring(MangaMotion.PressDamping, MangaMotion.PressStiffness) else snap(), label = "glass-tab-pressure")
    val leading = remember(labels, shoulder, motion) { derivedStateOf {
        finger ?: if (motion) (front.value + shoulder.value).coerceIn(0f, labels.lastIndex.toFloat())
            else index.value.toFloat()
    } }
    val travel = remember(leading, tail, motion) { derivedStateOf {
        if (!motion) 0f else {
            val delta = (leading.value - tail.value).coerceIn(-.78f, .78f)
            if (dragging && rate * delta < 0f) delta * .26f else delta
        }
    } }
    val lensAmount = remember(travel, pressure, opacity, useLens) { derivedStateOf {
        if (useLens) maxOf(pressure.value, abs(travel.value) * 2.4f).coerceIn(0f, 1f) * opacity.value else 0f
    } }
    val hasLens by remember(lensAmount) { derivedStateOf { lensAmount.value > .012f } }

    // Passive only. Selection and cancellation remain with the scrub/selectable pair.
    val pointerLight = if (selectionVisible && useLens) Modifier.pointerInput(labels, mirrored) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse }
                    if (mouse == null && hover.isNaN()) continue
                    hover = if (mouse == null || event.type == PointerEventType.Exit || mouse.pressed || size.width <= 0)
                        Float.NaN else {
                        val fraction = mouse.position.x / size.width
                        (if (mirrored) 1f - fraction else fraction) * labels.size - .5f
                    }
                }
            }
        } finally { hover = Float.NaN }
    } else Modifier
    val gesture = if (selectionVisible) Modifier.glassTabScrub(labels, selected,
        currentPosition = { leading.value },
        onPreview = { position, speed ->
            release = null
            rate = speed
            finger = position
            val previous = if (previewIndex >= 0) previewIndex else index.value
            // A small dead band stops the lettering and the detent from chattering at a seam.
            previewIndex = if (abs(position - previous) > .56f) position.roundToInt() else previous
            if (previewIndex != previous) onDetent()
        },
        onFinish = { at, target, velocity ->
            rate = 0f
            finger = at
            release = TabRelease(at, velocity)
            if (target != null && target != index.value) {
                if (target != previewIndex) onDetent()
                onSelect(target)
            }
            previewIndex = -1
        }) else Modifier
    val tint = when {
        underlineWidths != null || access.increaseContrast -> color
        opaque -> lerp(colors.surface, colors.primary, .19f)
        else -> lerp(color, colors.primary.copy(alpha = .38f), if (finish == GlassFinish.SOFT) .30f else .23f)
    }
    val spectrum = remember(useLens, colors.primary, colors.secondary, colors.tertiary) {
        if (useLens) Brush.horizontalGradient(listOf(colors.primary.copy(alpha = .19f),
            colors.secondary.copy(alpha = .06f), colors.tertiary.copy(alpha = .18f))) else null
    }
    Box(modifier.then(pointerLight).then(gesture)) {
        // A flat underline never needs to measure a lens. Interpolate its two labels directly
        // in the draw pass so stationary lettering and tap targets don't participate in motion.
        if (underlineWidths != null) Box(Modifier.matchParentSize().drawWithCache {
            val slot = size.width / labels.size
            val limit = (slot - 6.dp.toPx()).coerceAtLeast(1f)
            val breathingRoom = 4.dp.toPx()
            val height = underlineHeight.toPx().coerceIn(0f, size.height)
            val baseline = (size.height - height - 5.dp.toPx()).coerceAtLeast(0f)
            val radius = CornerRadius(height / 2f)
            onDrawBehind {
                val alpha = opacity.value
                if (alpha <= 0f) return@onDrawBehind
                val position = leading.value.coerceIn(0f, labels.lastIndex.toFloat())
                val first = position.toInt()
                val a = underlineWidths[first]
                val b = underlineWidths[(first + 1).coerceAtMost(labels.lastIndex)]
                val rest = (a + (b - a) * (position - first) + breathingRoom).coerceAtMost(limit)
                val delta = travel.value
                val width = (rest * (1f + .35f * abs(delta))).coerceIn(0f, size.width)
                val center = slot * (position + .5f - .24f * delta)
                val left = (center - width / 2f).coerceIn(0f, size.width - width)
                val x = if (mirrored) size.width - width - left else left
                drawRoundRect(tint, Offset(x, baseline), Size(width, height), radius, alpha = alpha)
            }
        }) else Box(Modifier.matchParentSize().layout { measurable, bounds ->
            val slot = bounds.maxWidth.toFloat() / labels.size
            val stretch = abs(travel.value)
            val reach = minOf(slot * .68f, bounds.maxHeight * 1.08f)
            val extent = (slot - 2 * GlassTabHorizontalInset.toPx()) + reach * stretch + 3.dp.toPx() * pressure.value
            val width = extent.roundToInt().coerceIn(0, bounds.maxWidth)
            val height = ((bounds.maxHeight - 2 * GlassTabVerticalInset.toPx()) * (1f - .16f * stretch) - 2.dp.toPx() * pressure.value)
                .roundToInt().coerceIn(0, bounds.maxHeight)
            val thumb = measurable.measure(Constraints.fixed(width, height))
            layout(bounds.maxWidth, bounds.maxHeight) {
                val trail = minOf(slot * .30f, bounds.maxHeight * .48f)
                val center = slot * (leading.value + .5f) - trail * travel.value
                val x = (center - width / 2f).roundToInt().coerceIn(0, bounds.maxWidth - width)
                val y = (bounds.maxHeight - height) / 2
                thumb.placeRelative(x, y)
            }
        }.drawWithCache {
            val radius = CornerRadius(size.height / 2f)
            onDrawBehind {
                drawRoundRect(tint, cornerRadius = radius, alpha = opacity.value * (1f - .42f * lensAmount.value))
                if (spectrum != null && lensAmount.value > 0f) {
                    drawRoundRect(spectrum, cornerRadius = radius, alpha = lensAmount.value)
                }
            }
        }) {
            if (hasLens) {
                LiquidGlassSurface(backdrop, Modifier.fillMaxSize(), role = GlassSurfaceRole.TAB_LENS,
                    surfaceShape = CircleShape, elevation = 0.dp, preferSource = true,
                    materialExpansion = { lensAmount.value }, lensTravel = {
                        val pin = if (hovered) (hover - index.value) * 1.2f else 0f
                        val flow = travel.value
                        val direction = if (dragging) flow + rate * .045f * (abs(flow) * 6f).coerceAtMost(1f)
                            else flow + pin
                        (if (mirrored) -direction else direction).coerceIn(-1f, 1f)
                    }) {}
            }
        }
        content(Modifier.fillMaxSize(), previewIndex.takeIf { dragging && it >= 0 })
    }
}
