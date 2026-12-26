package dev.mangaflow.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.data.Manga
import dev.mangaflow.data.SearchTarget

/** Session suggestions only. Tags, translation groups and restricted sources keep their own owners. */
internal class MangaSearchHistory(
    private val titles: MutableState<ArrayList<String>>,
    private val authors: MutableState<ArrayList<String>>,
) {
    private fun bucket(target: SearchTarget) = when (target) {
        SearchTarget.TITLE -> titles
        SearchTarget.AUTHOR -> authors
        else -> null
    }

    fun terms(target: SearchTarget): List<String> = bucket(target)?.value.orEmpty()

    fun record(target: SearchTarget, query: String) {
        val list = bucket(target) ?: return
        val word = query.trim().takeIf { it.length in 1..120 } ?: return
        if (list.value.firstOrNull() == word) return
        list.value = ArrayList(listOf(word) + list.value.filterNot { it.equals(word, true) }.take(9))
    }

    fun remove(target: SearchTarget, term: String) {
        val bucket = bucket(target) ?: return
        bucket.value = ArrayList(bucket.value.filterNot { it.equals(term, ignoreCase = true) })
    }

    fun clear(target: SearchTarget) {
        bucket(target)?.value = arrayListOf()
    }
}

@Composable
internal fun rememberMangaSearchHistory(): MangaSearchHistory {
    val titles = rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val authors = rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    return remember(titles, authors) { MangaSearchHistory(titles, authors) }
}

@Composable
internal fun MangaSearchDraft(
    target: SearchTarget, history: MangaSearchHistory, discovery: List<Manga>,
    active: Boolean, maxHeight: Dp, query: String, onChoose: (String) -> Unit,
) {
    if (target != SearchTarget.TITLE && target != SearchTarget.AUTHOR) return
    val author = target == SearchTarget.AUTHOR
    val recent = history.terms(target)
    val term = query.trim()
    val words = remember(term) { readingTerms(term) }
    // Keep title and author indices separate. Suggestions only supply a keyword, never a
    // destination. The owning search still resolves the current sources and reading identities.
    val candidates = remember(author, recent, discovery) {
        val seen = mutableSetOf<String>()
        val names = discovery.asSequence().take(80).flatMap { manga ->
            if (author) manga.authors.asSequence() else sequenceOf(manga.title)
        }
        (recent.asSequence() + names).map { it.trim() }
            .filter { it.length in 1..120 && seen.add(it.lowercase()) }.take(160).toList()
    }
    val matching = rememberReadingMatches(candidates, words, keepPrevious = false) { it }
    val suggestions = remember(matching, recent, term) {
        val hidden = if (term.isEmpty()) recent.mapTo(mutableSetOf()) { it.lowercase() } else setOf(term.lowercase())
        matching.orEmpty().asSequence().filter { it.lowercase() !in hidden }.take(5).toList()
    }
    // Deletion/scroll state belongs to this scope. Do not leave a new term halfway down the list.
    key(target, term) {
        Column(Modifier.fillMaxWidth().heightIn(max = maxHeight)
            .desktopSearchResultsGroup(active && (term.isNotEmpty() || recent.isNotEmpty() || suggestions.isNotEmpty()))
            .verticalScroll(rememberScrollState(), enabled = active)
            .padding(horizontal = 12.dp, vertical = 8.dp)) {
            MediaSearchDraft(term, recent, suggestions, if (author) "输入漫画作者名" else "输入漫画名或别名",
                if (author) "从发现页找作者" else "从发现页找漫画",
                if (author) "清除作者搜索记录" else "清除漫画搜索记录",
                active, onChoose, onClear = { history.clear(target) }, onRemove = { history.remove(target, it) },
                searching = term.isNotEmpty())
        }
    }
}
