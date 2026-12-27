package dev.mangaflow.data

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

/** One request generation. Only its IO collector publishes cumulative source results.
 * A retry accepted just as the last source settles keeps that collector alive. */
internal class FederatedSearchWindow(
    val requestId: Long, val cacheGeneration: Long, val queryKey: String,
    private val requested: Set<String>?,
) {
    sealed interface Event {
        class Finished(
            val source: FederatedSearchSource, val hits: Map<Pair<String, String>, Manga>, val round: Int,
        ) : Event
        class Retry(val failure: FederatedSearchSource) : Event
    }

    // At most one finished event and one requested retry per source can be outstanding.
    val events = Channel<Event>(Channel.UNLIMITED)
    private val reserved = MutableStateFlow<Set<String>?>(emptySet())

    fun includes(id: String) = requested == null || id in requested
    // Only accessed by the view model on the UI thread, after the collector stopped accepting retries.
    val late = mutableMapOf<String, FederatedSearchSource>()

    fun retry(failure: FederatedSearchSource): Boolean {
        val id = failure.sourceId
        if (!includes(id)) return false
        while (true) {
            val before = reserved.value ?: return false
            if (id in before) return true
            if (reserved.compareAndSet(before, before + id)) {
                return events.trySend(Event.Retry(failure)).isSuccess
            }
        }
    }

    fun consumed(id: String) {
        while (true) {
            val before = reserved.value ?: return
            if (reserved.compareAndSet(before, before - id)) return
        }
    }

    fun closeIfIdle() = reserved.compareAndSet(emptySet(), null)

    fun close() {
        reserved.value = null
        events.cancel()
    }
}
