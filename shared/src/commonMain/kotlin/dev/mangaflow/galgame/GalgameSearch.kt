package dev.mangaflow.galgame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

// A composing range belongs to the input method. The final edit often changes only
// that range, not the text. Never publish a candidate string to a search provider.
internal class GalSearchInput {
    private class Selection(val pane: String, val filter: GalLibraryFilter, val id: String)
    private var selected by mutableStateOf<Selection?>(null)

    fun selectedId(pane: String, filter: GalLibraryFilter) =
        selected?.takeIf { it.pane == pane && it.filter == filter }?.id

    fun select(pane: String, filter: GalLibraryFilter, id: String) {
        selected = Selection(pane, filter, id)
    }

    var open by mutableStateOf(false)
    var editor by mutableStateOf(TextFieldValue())
        private set
    var term by mutableStateOf("")
        private set
    var composing by mutableStateOf(false)
        private set

    fun edit(next: TextFieldValue) {
        composing = next.composition != null
        if (composing) {
            editor = next
            return
        }
        val text = next.text.take(160).trimEnd { it.isHighSurrogate() }
        editor = if (text == next.text) next else next.copy(text = text)
        if (term.trim() != text.trim()) selected = null
        term = text
    }

    fun replace(text: String) = edit(TextFieldValue(text, TextRange(text.length)))

    fun dismiss() {
        open = false
        replace("")
    }

    fun discardCandidate() {
        if (composing) replace(term)
    }
}

// Owned only by the current root, library and credential generation. In particular a
// process restore cannot replay a private query against a different site's credentials.
internal class GalSearchSession(val owner: Any) {
    val inputs = GalView.entries.associateWith { GalSearchInput() }
    val online = inputs.getValue(GalView.DISCOVER)
    val range = mutableStateOf("all")
    val recents = mutableStateOf<List<String>>(emptyList())
    val positions = GalSearchPositions()
    val catalogue = GalCatalogueMemory()
    val homeFilter = mutableStateOf(GalDiscoveryFilter.ALL)
}
