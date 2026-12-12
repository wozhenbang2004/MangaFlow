package dev.mangaflow.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val StepMs = 34
private const val LastStep = 6
private const val TravelMs = 340
private const val SceneMs = TravelMs + StepMs * LastStep
private val ArrivalCurve = CubicBezierEasing(.18f, .78f, .24f, 1f)

/**
 * One clock per visit. Waiting for initial focus is allowed, returning from an overlay
 * or appending another batch of rows must never replay the entrance. Drop all layers at rest.
 */
@Composable
internal fun rememberSceneArrival(identity: Any?, active: Boolean = true): State<Float>? {
    val finished = remember(identity) { mutableStateOf(false) }
    if (finished.value) return null
    val enabled = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
    val clock = remember(identity) { Animatable(0f) }
    LaunchedEffect(clock, active, enabled) {
        if (!active) return@LaunchedEffect
        try {
            if (enabled) clock.animateTo(1f, tween(SceneMs, easing = LinearEasing))
        } finally {
            finished.value = true
        }
    }
    return if (active && enabled) clock.asState() else null
}

/** Read time only in the layer. Position, focus and layout are final from frame one. */
internal fun Modifier.sceneArrival(clock: State<Float>?, order: Int = 0, distance: Dp = 12.dp): Modifier {
    if (clock == null) return this
    val offset = order.coerceIn(0, LastStep) * StepMs
    return graphicsLayer {
        val t = ((clock.value * SceneMs - offset) / TravelMs).coerceIn(0f, 1f)
        val progress = ArrivalCurve.transform(t)
        alpha = .08f + .92f * progress
        translationY = distance.toPx() * (1f - progress)
    }
}
