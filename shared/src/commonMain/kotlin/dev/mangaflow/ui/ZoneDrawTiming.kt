package dev.mangaflow.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** An accepted selection to the target composition's first completed draw pass. This
 * is neither hardware presentation time nor evidence that any provider has answered. */
internal class ZoneDrawTiming {
    private class Target(val root: String, val start: Long)
    private val target = atomic<Target?>(null)

    fun begin(root: String, started: Long) { target.value = Target(root, started) }

    fun cancel() { target.value = null }

    fun observe(root: String): Modifier {
        val sample = target.value?.takeIf { it.root == root } ?: return Modifier
        return Modifier.drawWithContent {
            drawContent()
            if (size.width > 0f && size.height > 0f && target.compareAndSet(sample, null)) {
                val elapsed = monotonicTimeMillis() - sample.start
                if (elapsed >= 0L) recent.update { it.takeLast(19) + elapsed }
            }
        }
    }

    companion object {
        // Session-local timings only. No route names, work IDs, timestamps or disk writes.
        private val recent = MutableStateFlow<List<Long>>(emptyList())
        val milliseconds = recent.asStateFlow()
    }
}
