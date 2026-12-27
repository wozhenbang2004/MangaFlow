package dev.mangaflow.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * A single mounted search field. The owner sees committed text only, while the input method
 * keeps the actual cursor and composing range. StateFlow may conflate intermediate echoes.
 * Nothing here is saved across a route, account or search scope change.
 */
internal class SearchEditBuffer(initial: String, private val limit: Int, private val immediateOwner: Boolean = false) {
    private var observed = initial
    private var published = initial
    private val outstanding = ArrayDeque<String>()
    var value by mutableStateOf(atEnd(initial))
        private set

    val composing get() = value.composition != null

    private fun bounded(text: String): String =
        if (text.length <= limit) text else text.take(limit).trimEnd { it.isHighSurrogate() }

    private fun atEnd(text: String) = TextFieldValue(text, TextRange(text.length))

    private fun replaces(external: String) = if (immediateOwner) {
        // Local filters may reject or truncate a commit. Honor even an unchanged owner.
        external != published
    } else external != observed && external != published && external !in outstanding

    fun display(external: String): TextFieldValue {
        // Keep observing the local field even on the frame of an external replacement.
        // The next change could be a composition event without an owner update.
        val current = value
        return if (replaces(external)) atEnd(external) else current
    }

    /** Called after composition. External replacements such as history own the cursor. */
    fun acknowledge(external: String) {
        if (replaces(external)) {
            value = atEnd(external)
            published = external
        }
        if (external == published) outstanding.clear()
        else if (external != observed) {
            val delivered = outstanding.indexOf(external)
            repeat(delivered + 1) { outstanding.removeFirst() }
        }
        observed = external
    }

    fun edit(next: TextFieldValue, commit: (String) -> Unit) {
        if (next.composition != null) {
            value = next
            return
        }
        val text = bounded(next.text)
        value = if (text === next.text) next else atEnd(text)
        // A composition can finish without changing the visible text.
        if (text != published) {
            published = text
            if (!immediateOwner) {
                if (outstanding.size == 12) outstanding.removeFirst()
                outstanding.addLast(text)
            }
            commit(text)
        }
    }

    fun replace(text: String, commit: (String) -> Unit) = edit(atEnd(text), commit)

    fun cancelComposition() {
        if (composing) value = atEnd(published)
    }
}
