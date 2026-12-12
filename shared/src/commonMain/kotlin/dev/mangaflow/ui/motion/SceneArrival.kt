package dev.mangaflow.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.platformKind

// V54 episode / lenscut: orient, offer the action, then reveal the collection.
// Order describes reading priority. A long grid never extends the opening sequence.
private val desktop = platformKind == PlatformKind.DESKTOP
private val stepMs = if (desktop) 38 else 56
private val travelMs = if (desktop) 204 else 282
private val sceneMs = travelMs + stepMs * 2
private val ArrivalCurve = CubicBezierEasing(.2f, .72f, .28f, 1f)

@Composable
internal fun sceneMotionEnabled(): Boolean {
    val prefs = LocalPlatformAccessibilityPreferences.current
    return LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current &&
        !prefs.increaseContrast && !prefs.touchExploration
}

/** Wait for the active visit only. No idle layer, or replay on a data or focus change. */
@Composable
internal fun rememberSceneArrival(identity: Any?, active: Boolean = true): State<Float>? {
    val finished = remember(identity) { mutableStateOf(false) }
    if (finished.value) return null
    val enabled = sceneMotionEnabled()
    val clock = remember(identity) { Animatable(0f) }
    LaunchedEffect(clock, active, enabled) {
        if (!active) return@LaunchedEffect
        try {
            if (enabled) clock.animateTo(1f, tween(sceneMs, easing = LinearEasing))
        } finally {
            finished.value = true
        }
    }
    return if (active && enabled) clock.asState() else null
}

internal fun Modifier.sceneArrival(clock: State<Float>?, order: Int = 0, distance: Dp = 12.dp): Modifier {
    if (clock == null) return this
    val beat = when {
        order <= 1 -> 0
        order <= 3 -> 1
        else -> 2
    }
    val offset = beat * stepMs
    val limit = if (desktop) 6.dp else 10.dp
    val travel = distance.coerceIn(-limit, limit)
    val floor = if (beat == 1) .68f else if (desktop) .54f else .32f
    return graphicsLayer {
        val t = ((clock.value * sceneMs - offset) / travelMs).coerceIn(0f, 1f)
        val progress = ArrivalCurve.transform(t)
        alpha = floor + (1f - floor) * progress
        translationY = travel.toPx() * (1f - progress)
    }
}

private class LastPane(var key: Any?, var at: Long? = null)

/** Only the committed destination changes this clock. Rapid keyboard traversal goes
 * straight to the final content. Moving the selection never captures input. */
@Composable
internal fun Modifier.paneChange(identity: Any?, direction: Int = 0): Modifier {
    val last = remember { LastPane(identity) }
    val enabled = sceneMotionEnabled()
    val start = remember(identity) {
        val now = monotonicTimeMillis()
        val quiet = last.at?.let { now - it >= MangaMotion.Quick } ?: true
        if (last.key != identity && quiet && enabled) Animatable(0f) else null
    }
    SideEffect {
        if (last.key != identity) {
            last.key = identity
            last.at = monotonicTimeMillis()
        }
    }
    if (start == null) return this
    val done = remember(start) { mutableStateOf(false) }
    if (done.value) return this
    LaunchedEffect(start, enabled) {
        try {
            if (enabled) start.animateTo(1f, tween(if (desktop) 145 else 182, easing = ArrivalCurve))
        } finally { done.value = true }
    }
    if (!enabled) return this
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val sign = remember(start) { direction.coerceIn(-1, 1) * if (rtl) -1 else 1 }
    return graphicsLayer {
        val rest = 1f - start.value
        alpha = 1f - .14f * rest
        if (sign == 0) translationY = 4.dp.toPx() * rest
        else translationX = 6.dp.toPx() * sign * rest
    }
}
