package dev.mangaflow.galgame

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

// A composing range belongs to the input method. The final edit often changes only
// that range, not the text. Never publish a candidate string to a search provider.
internal class GalSearchInput {
    private val selections = mutableStateMapOf<String, Pair<GalLibraryFilter, GalVersionSelection>>()

    fun selection(pane: String, filter: GalLibraryFilter) =
        selections[pane]?.takeIf { it.first.sameScope(filter) }?.second

    fun select(pane: String, filter: GalLibraryFilter, target: GalVersionSelection) {
        selections[pane] = filter to target
    }

    var open by mutableStateOf(false)
        private set
    var focusRequest by mutableStateOf<Any?>(null)
        private set

    fun openEditor(focus: Boolean = true) {
        open = true
        focusRequest = if (focus) Any() else null
    }

    fun consumeFocus(request: Any?) {
        if (request === focusRequest) focusRequest = null
    }
    var editor by mutableStateOf(TextFieldValue())
        private set
    var term by mutableStateOf("")
        private set
    var composing by mutableStateOf(false)
        private set
    // A result can be reused only by this editor and this committed term. The
    // library never needs to hold the user's text or the editor itself.
    var revision by mutableStateOf(Any())
        private set
    var refines by mutableStateOf<Any?>(null)
        private set
    // Pane names contain only fixed destinations, dates and status tabs.
    // Each slot owns one refinement, never a growing collection of tags or queries.
    private val panes = mutableMapOf<String, GalLocalPosition>()
    private val queries = mutableMapOf<String, GalLocalPosition>()

    fun position(pane: String, filter: GalLibraryFilter, query: Boolean, refined: Boolean): GalLocalPosition {
        val key = if (refined) "$pane:filtered" else pane
        val entries = if (query) queries else panes
        return entries[key]?.takeIf { it.filter.sameScope(filter) } ?: GalLocalPosition(filter, query || refined)
    }

    fun retain(pane: String, query: Boolean, refined: Boolean, expected: Any, position: GalLocalPosition) {
        if (query && expected !== revision) return
        val key = if (refined) "$pane:filtered" else pane
        val entries = if (query) queries else panes
        entries[key] = position
    }

    fun edit(next: TextFieldValue) {
        composing = next.composition != null
        if (composing) {
            editor = next
            return
        }
        val text = next.text.take(160).trimEnd { it.isHighSurrogate() }
        editor = if (text == next.text) next else next.copy(text = text)
        val before = term.trim()
        val after = text.trim()
        if (before != after) {
            selections.clear()
            refines = revision.takeIf { before.isNotEmpty() && after.startsWith(before) }
            revision = Any()
            queries.clear()
        }
        term = text
    }

    fun replace(text: String) = edit(TextFieldValue(text, TextRange(text.length)))

    fun dismiss() {
        open = false
        focusRequest = null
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
