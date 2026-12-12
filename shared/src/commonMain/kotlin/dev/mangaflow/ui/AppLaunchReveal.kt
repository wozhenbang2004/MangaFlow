package dev.mangaflow.ui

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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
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
import kotlinx.coroutines.delay

// Even a window restored halfway through its first animation has already had its entrance.
private val FirstWindowOnly = Saver<Boolean, Boolean>(save = { false }, restore = { it })
internal val LocalReplayOpening = compositionLocalOf<(() -> Unit)?> { null }
private const val OpeningMillis = 1_890f

@Composable
internal fun AppLaunchReveal(play: Boolean?, art: (@Composable () -> ImageBitmap?)?, content: @Composable () -> Unit) {
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val enabled = art != null && scale > 0f && sceneMotionEnabled()
    var opening by rememberSaveable(stateSaver = FirstWindowOnly) { mutableStateOf(play != false && enabled) }
    var manual by remember { mutableStateOf(false) }
    val replay: () -> Unit = remember { { manual = true; opening = true } }
    val finish: () -> Unit = remember { { opening = false; manual = false } }
    val pending = opening && enabled && play == null && !manual
    if (pending) LaunchedEffect(Unit) {
        // Do not pop a late animation over a page the user has already started using.
        delay(400)
        finish()
    }
    val atlas = if (opening && enabled && (manual || play == true)) art?.invoke() else null
    if (opening && !pending && atlas == null) SideEffect(finish)

    // When the OS query is pending the page is visible. An action should proceed
    // normally and cancel the pending decoration. The painted overlay, however,
    // owns its dismiss gesture so it cannot activate the hidden replay button.
    val skipped = remember { mutableSetOf<Key>() }
    val keys = Modifier.onPreviewKeyEvent { event ->
        when {
            event.type == KeyEventType.KeyUp -> skipped.remove(event.key)
            event.key in skipped -> true
            opening && event.type == KeyEventType.KeyDown -> {
                if (atlas != null) skipped.add(event.key)
                finish()
                atlas != null
            }
            else -> false
        }
    }
    val input = if (!opening) Modifier else Modifier.pointerInput(pending) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press || event.type == PointerEventType.Scroll) {
                    if (!pending) event.changes.forEach { it.consume() }
                    finish()
                    break
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().then(keys).then(if (pending) input else Modifier)) {
        CompositionLocalProvider(LocalReplayOpening provides if (enabled) replay else null) {
            content()
        }
        if (opening) {
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            DisposableEffect(lifecycle) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) finish()
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }
        }
        if (atlas != null) {
            val painted = remember { CompletableDeferred<Unit>() }
            val time = remember { mutableFloatStateOf(0f) }
            LaunchedEffect(time) {
                // First layout on a cold JVM can outlast the entire animation.
                // Start the decorative clock only after the portrait was drawn.
                painted.await()
                var last = withFrameNanos { it }
                // Cold class loading can span several poses. Limit the distance
                // advanced by a single frame and cap the total catch-up time.
                val first = last
                val speed = scale.coerceIn(.25f, 1.25f)
                while (time.floatValue < OpeningMillis) {
                    val now = withFrameNanos { it }
                    if ((now - first) / 1_000_000f > OpeningMillis * speed + 600f) break
                    val dt = ((now - last) / 1_000_000f).coerceIn(0f, 56f)
                    time.floatValue = (time.floatValue + dt / speed).coerceAtMost(OpeningMillis)
                    last = now
                }
                finish()
            }
            LaunchSignature(atlas, time, Modifier.matchParentSize().then(input)) {
                if (!painted.isCompleted) painted.complete(Unit)
            }
        }
    }
}
