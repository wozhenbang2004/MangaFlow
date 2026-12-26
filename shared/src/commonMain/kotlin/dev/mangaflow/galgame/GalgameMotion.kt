package dev.mangaflow.galgame

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import kotlin.math.abs

/** Move only the current surface; a transition never mounts another set of game actions or requests. */
@Composable
internal fun galPaneArrival(identity: Any?, index: Int, distance: Dp, enabled: Boolean = true): Modifier {
    val motion = LocalMotionEnabled.current && enabled && !LocalPlatformAccessibilityPreferences.current.touchExploration
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val previous = remember { GalPosition(identity, index) }
    val travel = remember(identity) {
        val direction = if (!motion || previous.identity == identity) 0f else if (index < previous.index) -1f else 1f
        Animatable(direction)
    }
    SideEffect {
        previous.identity = identity
        previous.index = index
    }
    LaunchedEffect(travel, motion) {
        if (!motion) travel.snapTo(0f)
        else if (travel.value != 0f) travel.animateTo(0f, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
    }
    val moving by remember(travel) { derivedStateOf { travel.value != 0f } }
    return if (!motion || !moving) Modifier else Modifier.graphicsLayer {
        val progress = travel.value
        translationX = distance.toPx() * progress * if (rtl) -1f else 1f
        alpha = 1f - .20f * abs(progress)
    }
}

@Composable
internal fun GalBusyLine(modifier: Modifier, color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant) {
    if (LocalMotionEnabled.current && !LocalPlatformAccessibilityPreferences.current.touchExploration) LinearProgressIndicator(modifier, color = color, trackColor = trackColor)
    else Box(modifier.height(2.dp).background(color.copy(alpha = .52f)).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    })
}

private class GalPosition(var identity: Any?, var index: Int)
