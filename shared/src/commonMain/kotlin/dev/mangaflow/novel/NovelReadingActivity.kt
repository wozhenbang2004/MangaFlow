package dev.mangaflow.novel

import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Tracks time only while an actual novel chapter is open and the reader is resumed. */
internal class NovelReadingActivity(context: PlatformContext, scope: CoroutineScope) {
    private val durations = Channel<Long>(Channel.UNLIMITED)
    private val mutableDuration = MutableStateFlow(0L)
    val duration = mutableDuration.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            val storage = preferences(context, "mangaflow_novel_reading")
            var total = storage.getLong("foreground_duration_ms", 0L).coerceAtLeast(0L)
            mutableDuration.value = total
            for (duration in durations) {
                val next = total + duration.coerceAtMost(Long.MAX_VALUE - total)
                if (storage.edit().putLong("foreground_duration_ms", next).commit()) {
                    total = next
                    mutableDuration.value = total
                }
            }
        }
    }

    fun add(durationMillis: Long) {
        if (durationMillis in 1L..30_000L) durations.trySend(durationMillis)
    }
}
