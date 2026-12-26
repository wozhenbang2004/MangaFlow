package dev.mangaflow.anime.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** One edition, episode and timeline. Invalidating a draft retires Material's
 * pointer tracker as well, so a late release cannot seek after cancellation. */
internal class AnimeTimelineEdit {
    val preview = mutableStateOf<AnimeSeekPreview?>(null)
    var generation by mutableIntStateOf(0)
        private set
    var adjustment by mutableStateOf<Key?>(null)
    var touching by mutableStateOf(false)
    private var cancelled: Key? = null
    val busy: Boolean get() = touching || adjustment != null || preview.value != null

    fun clear() {
        preview.value = null
        adjustment = null
        touching = false
    }

    fun cancel() {
        if (adjustment != null) cancelled = adjustment
        clear()
        generation++
    }

    // Swallow held-key repeat until the real release, even when the slider
    // is re-mounted after Escape and focus returns to the transport first.
    fun consumeCancelledKey(key: Key, released: Boolean): Boolean {
        if (key != cancelled) return false
        if (released) cancelled = null
        return true
    }
}

/** Let the shared slider do the horizontal hit testing and thumb tracking.
 * Observe the initial pass to reject multi-touch and vertical escape before
 * the slider can emit its release callback. Never consume a sibling's input. */
internal fun Modifier.timelineCancellation(editor: AnimeTimelineEdit, generation: Int): Modifier =
    pointerInput(editor, generation) {
        try {
            awaitPointerEventScope {
                var accepted = false
                while (true) {
                    val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                    if (generation != editor.generation) break
                    if (!accepted && changes.any { it.pressed && !it.previousPressed }) {
                        if (editor.adjustment != null) {
                            editor.cancel()
                            break
                        }
                        accepted = true
                        editor.touching = true
                    }
                    if (!accepted) continue
                    val primary = changes.firstOrNull { it.pressed || it.previousPressed } ?: continue
                    val escape = if (primary.type == PointerType.Mouse) 38.dp.toPx() else 60.dp.toPx()
                    if (changes.count { it.pressed || it.previousPressed } > 1 ||
                        primary.position.y < -escape || primary.position.y > size.height + escape ||
                        primary.isConsumed && !primary.pressed) {
                        editor.cancel()
                        break
                    }
                    if (changes.none { it.pressed }) {
                        accepted = false
                        editor.touching = false
                    }
                }
            }
        } finally {
            if (generation == editor.generation && editor.touching) editor.cancel()
        }
    }

internal fun timelineAdjustmentKey(key: Key): Boolean = when (key) {
    Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown,
    Key.MoveHome, Key.MoveEnd, Key.PageUp, Key.PageDown -> true
    else -> false
}

/** Absolute keyboard increments stay useful for both short clips and multi-hour
 * movies. Shift gives tenths without introducing an extra slider or focus stop. */
internal fun AnimeTimelineWindow.adjusted(position: Long, key: Key, rtl: Boolean, fine: Boolean): Long {
    val step = if (fine) 100L else 1_000L
    val horizontal = if (rtl) -step else step
    val next = when (key) {
        Key.DirectionLeft -> position - horizontal
        Key.DirectionRight -> position + horizontal
        Key.DirectionUp -> position + step
        Key.DirectionDown -> position - step
        Key.MoveHome -> startMs
        Key.MoveEnd -> endMs
        Key.PageUp -> position + 10_000L
        Key.PageDown -> position - 10_000L
        else -> position
    }
    return next.coerceIn(startMs, endMs)
}

internal fun animeSeekTime(value: Long, fine: Boolean): String =
    if (fine) animeTime(value) + "." + (value.coerceAtLeast(0L) / 100L % 10L) else animeTime(value)
