package dev.mangaflow.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.mangaflow.ui.motion.sceneMotionEnabled
import kotlinx.coroutines.CompletableDeferred

// Even a window restored halfway through its first animation has already had its entrance.
private val FirstWindowOnly = Saver<Boolean, Boolean>(save = { false }, restore = { it })
internal val LocalReplayOpening = compositionLocalOf<(() -> Unit)?> { null }
private const val OpeningMillis = 820

@Composable
internal fun AppLaunchReveal(play: Boolean, icon: (@Composable () -> Painter?)?, content: @Composable () -> Unit) {
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val enabled = icon != null && scale > 0f && sceneMotionEnabled()
    var opening by rememberSaveable(stateSaver = FirstWindowOnly) { mutableStateOf(play && enabled) }
    val replay: () -> Unit = remember { { opening = true } }
    val finish: () -> Unit = remember { { opening = false } }
    val painter = if (opening && enabled) icon?.invoke() else null
    if (opening && painter == null) SideEffect(finish)

    // Observe the very first gesture without consuming it. Only the overlay is
    // removed. The actual app, keyboard focus and its scroll owners stay mounted.
    val input = if (painter == null) Modifier else Modifier.onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) finish()
        false
    }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press || event.type == PointerEventType.Scroll) {
                    finish()
                    break
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().then(input)) {
        CompositionLocalProvider(LocalReplayOpening provides if (enabled) replay else null) {
            content()
        }
        if (painter != null) {
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            DisposableEffect(lifecycle) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) finish()
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }
            val painted = remember { CompletableDeferred<Unit>() }
            val time = remember { Animatable(0f) }
            LaunchedEffect(time) {
                // First layout on a cold JVM can outlast the entire animation.
                // Start the decorative clock only after the portrait was drawn.
                painted.await()
                time.animateTo(OpeningMillis.toFloat(), tween(OpeningMillis, easing = LinearEasing))
                finish()
            }
            LaunchSignature(painter, time.asState(), Modifier.matchParentSize()) {
                if (!painted.isCompleted) painted.complete(Unit)
            }
        }
    }
}
