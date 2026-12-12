package dev.mangaflow.anime.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled

// Atlas V54, sheet.enter. Three overlapping groups share one clock, including the
// portrait play dock. The destination's SaveableStateProvider retains the visit.
internal enum class DetailBeat { Title, Play, Episodes }
private val curve = CubicBezierEasing(.2f, .72f, .28f, 1f)
private val desktop = platformKind == PlatformKind.DESKTOP
private val overlapStep = if (desktop) 44 else 66
private val duration = if (desktop) 225 else 340

@Composable
internal fun rememberDetailEntrance(subject: String, active: Boolean): State<Float>? {
    val visited = rememberSaveable(subject) { mutableStateOf(false) }
    val finished = remember(subject) { mutableStateOf(visited.value) }
    if (finished.value) return null
    val enabled = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current &&
        !LocalPlatformAccessibilityPreferences.current.increaseContrast
    val clock = remember(subject) { Animatable(0f) }
    LaunchedEffect(clock, active, enabled) {
        if (!active) return@LaunchedEffect
        visited.value = true
        try {
            val total = duration + overlapStep * DetailBeat.Episodes.ordinal
            if (enabled) clock.animateTo(total.toFloat(), tween(total, easing = LinearEasing))
        } finally {
            finished.value = true
        }
    }
    return if (enabled && active) clock.asState() else null
}

internal fun Modifier.detailEntrance(clock: State<Float>?, beat: DetailBeat): Modifier {
    if (clock == null) return this
    return graphicsLayer {
        val progress = curve.transform(((clock.value - beat.ordinal * overlapStep) / duration).coerceIn(0f, 1f))
        // Keep the controls readable and enabled even when the user clicks at once.
        val floor = when (beat) {
            DetailBeat.Play -> .64f
            else -> if (desktop) .42f else .20f
        }
        alpha = floor + (1f - floor) * progress
        translationY = (if (desktop) 5.dp else 10.dp).toPx() * (1f - progress)
    }
}
