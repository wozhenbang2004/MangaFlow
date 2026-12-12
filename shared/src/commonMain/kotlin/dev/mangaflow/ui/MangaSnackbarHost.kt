package dev.mangaflow.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.glass.ContinuousGlassCorners
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate

/** Let a desktop notice finish while keeping the newest pending passive event from this producer. */
internal suspend fun Flow<String>.presentMangaNotices(host: SnackbarHostState) {
    if (platformKind == PlatformKind.DESKTOP) conflate().collect { host.showSnackbar(it) }
    else collectLatest { host.showSnackbar(it) }
}

/** SnackbarHostState still serializes requests and delivers the actual undo/dismiss result. */
@Composable
internal fun MangaSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    val current = state.currentSnackbarData
    val motion = LocalMotionEnabled.current
    val travel = with(LocalDensity.current) { 7.dp.roundToPx() }
    Box(modifier, contentAlignment = Alignment.BottomCenter) {
        AnimatedContent(targetState = current, contentAlignment = Alignment.BottomCenter, transitionSpec = {
            if (!motion) (fadeIn(snap()) togetherWith fadeOut(snap())).using(null)
            else ((fadeIn(tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing)) +
                slideInVertically(tween(MangaMotion.Content, easing = MangaMotion.EnterEasing)) { travel }) togetherWith
                (fadeOut(tween(MangaMotion.Quick)) +
                    slideOutVertically(tween(MangaMotion.Quick)) { travel / 2 })).using(null)
        }, label = "operation-notice") { data ->
            if (data != null) OperationNotice(data, active = data === state.currentSnackbarData)
        }
    }
}

@Composable
private fun OperationNotice(data: SnackbarData, active: Boolean) {
    val colors = MaterialTheme.colorScheme
    val hasAction = data.visuals.actionLabel != null || data.visuals.withDismissAction
    val interaction = remember(data) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var hasFocus by remember(data) { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var held by remember(data) { mutableStateOf(false) }
    val progress = if (active) NoticeTimeout(data, hovered || hasFocus || held || !windowFocused) else null
    val desktop = platformKind == PlatformKind.DESKTOP
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val surface = if (desktop || contrast) colors.surfaceContainerHigh else colors.surface
    val shape = remember { ContinuousGlassCorners(16.dp) }
    BoxWithConstraints(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).widthIn(max = 560.dp),
        contentAlignment = Alignment.Center) {
        val stacked = hasAction && maxWidth < 330.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Surface(Modifier.motionInputGate(active).hoverable(interaction, enabled = active)
            .pointerInput(data, active) {
                if (!active) return@pointerInput
                // Observe the gesture without taking it away from Undo, Dismiss or their semantics.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    held = true
                    try {
                        while (awaitPointerEvent(PointerEventPass.Final).changes.any { it.pressed }) {
                            // Keep the timeout paused for the entire contact.
                        }
                    } finally { held = false }
                }
            }
            .onFocusChanged { hasFocus = it.hasFocus }.focusGroup().semantics {
                liveRegion = LiveRegionMode.Polite
                paneTitle = "操作提示"
                dismiss {
                    if (active) data.dismiss()
                    active
                }
            }, shape = shape, color = surface,
            contentColor = colors.onSurface, tonalElevation = 0.dp, shadowElevation = 6.dp) {
            Row(Modifier.padding(start = 14.dp, end = if (hasAction) 4.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Info, null, Modifier.align(Alignment.Top).padding(top = 12.dp).size(18.dp),
                    tint = colors.onSurfaceVariant)
                Column(Modifier.weight(1f, fill = false)) {
                    Text(data.visuals.message, Modifier.padding(top = 11.dp, bottom = if (stacked) 2.dp else 11.dp),
                        style = MaterialTheme.typography.bodyMedium)
                    if (stacked) Box(Modifier.align(Alignment.End)) { NoticeActions(data, active, progress) }
                }
                if (hasAction && !stacked) NoticeActions(data, active, progress)
            }
        }
    }
}

/** Count only time the notice is available to read. Hover/focus preserves the remaining
 * interval instead of granting a new full timeout after each pointer crossing. */
@Composable
private fun NoticeTimeout(data: SnackbarData, paused: Boolean): State<Float>? {
    val visuals = data.visuals
    val base = when (visuals.duration) {
        SnackbarDuration.Short -> 4_000L
        SnackbarDuration.Long -> 10_000L
        SnackbarDuration.Indefinite -> return null
    }
    val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(base,
        containsIcons = visuals.withDismissAction, containsText = true,
        containsControls = visuals.actionLabel != null || visuals.withDismissAction) ?: base
    if (timeout == Long.MAX_VALUE || timeout <= 0L) return null
    val showRemaining = visuals.withDismissAction && visuals.actionLabel != null && LocalMotionEnabled.current
    val showRing by rememberUpdatedState(showRemaining)
    val fraction = remember(data, timeout) { mutableFloatStateOf(1f) }
    val held by rememberUpdatedState(paused)
    LaunchedEffect(data, timeout) {
        var remaining = timeout
        snapshotFlow { held }.collectLatest { hold ->
            if (!hold) {
                val start = monotonicTimeMillis()
                try {
                    // Only a timed action draws a thin remaining-time arc. Draw reads do not
                    // recompose the message, and animation speed never controls dismissal.
                    while (true) {
                        val left = remaining - (monotonicTimeMillis() - start).coerceAtLeast(0L)
                        if (left <= 0L) break
                        if (showRing) fraction.floatValue = left.toFloat() / timeout.toFloat()
                        delay(if (showRing) minOf(80L, left) else left)
                    }
                    data.dismiss()
                } finally {
                    remaining = (remaining - (monotonicTimeMillis() - start).coerceAtLeast(0L)).coerceAtLeast(0L)
                }
            }
        }
    }
    return fraction.takeIf { showRemaining }
}

@Composable
private fun NoticeActions(data: SnackbarData, active: Boolean, remaining: State<Float>?) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        data.visuals.actionLabel?.let { label ->
            MotionTextButton(onClick = data::performAction, enabled = active,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.primary),
                contentPadding = PaddingValues(horizontal = 10.dp)) { Text(label) }
        }
        if (data.visuals.withDismissAction) MotionIconButton(onClick = data::dismiss, enabled = active,
            modifier = Modifier.size(if (platformKind == PlatformKind.DESKTOP) 40.dp else 48.dp).drawBehind {
                if (remaining != null) {
                    val radius = 12.dp.toPx()
                    val inset = Offset(center.x - radius, center.y - radius)
                    drawArc(colors.onSurfaceVariant.copy(alpha = .68f), -90f,
                        remaining.value.coerceIn(0f, 1f) * 360f, false, inset, Size(radius * 2, radius * 2),
                        style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
                }
            }, tooltip = "关闭提示") {
            Icon(Icons.Outlined.Close, "关闭提示", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
    }
}
