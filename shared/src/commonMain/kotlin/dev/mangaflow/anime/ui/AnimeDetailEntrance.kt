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
private val overlapStep = if (desktop) 20 else 30
private val duration = if (desktop) 160 else 200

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
        // Fade the visit in place. A fast press must land on the same object
        // throughout arrival, including the very first visible frame.
        val floor = if (beat == DetailBeat.Episodes) .84f else .92f
        alpha = floor + (1f - floor) * progress
    }
}
