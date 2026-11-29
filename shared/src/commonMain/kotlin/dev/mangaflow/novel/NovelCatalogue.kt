package dev.mangaflow.novel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mangaflow.platform.normalizeNfkc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

/** A page cursor and failure belong to one source and one visible query. */
internal class NovelCatalogue(
    val query: String,
    private val feed: NovelFeed,
    val sources: List<NovelSource>,
) {
    private data class SourcePage(val books: List<NovelBook>, val next: Int, val hasMore: Boolean)
    private val pages = mutableMapOf<String, SourcePage>()
    private val pending = mutableSetOf<String>()
    private val failures = mutableMapOf<String, String>()
    var state by mutableStateOf(NovelBrowseState(pending = sources.mapTo(linkedSetOf(), NovelSource::id)))
        private set

    suspend fun fresh() = load(sources.filter { it.id !in pages }, reset = false)

    suspend fun refresh() {
        if (pending.isEmpty()) load(sources, reset = true)
    }

    suspend fun more() {
        if (pending.isEmpty()) load(sources.filter { pages[it.id]?.hasMore == true && it.id !in failures }, reset = false)
    }

    suspend fun retry(sourceId: String) {
        load(sources.filter { it.id == sourceId }, reset = false)
    }

    private suspend fun load(candidates: List<NovelSource>, reset: Boolean) = supervisorScope {
        val selected = candidates.filter { pending.add(it.id) }
        val startPages = selected.associate { source ->
            source.id to if (reset) 0 else pages[source.id]?.next ?: 0
        }
        if (reset) {
            // Preserve successful old rows during a refresh. A failed refresh retries page zero.
            selected.forEach { source -> pages[source.id]?.let { pages[source.id] = it.copy(next = 0) } }
        }
        selected.forEach { failures.remove(it.id) }
        publish()
        selected.forEach { source ->
            launch {
                try {
                    val page = startPages.getValue(source.id)
                    val result = withContext(Dispatchers.IO) {
                        if (query.isNotBlank()) source.search(query, page) else source.feed(feed, page)
                    }
                    val prior = if (page == 0) emptyList() else pages[source.id]?.books.orEmpty()
                    val books = (prior + result.books.filter { it.sourceId == source.id && it.id.isNotBlank() && it.title.isNotBlank() })
                        .distinctBy(NovelBook::key)
                    pages[source.id] = SourcePage(books, page + 1,
                        result.hasMore && (page == 0 || books.size > prior.size))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    failures[source.id] = failure.novelMessage("来源暂时不可用")
                } finally {
                    pending.remove(source.id)
                    publish()
                }
            }
        }
    }

    private fun publish() {
        val lists = sources.map { pages[it.id]?.books.orEmpty() }
        val books = buildList {
            for (index in 0 until (lists.maxOfOrNull { it.size } ?: 0)) {
                lists.forEach { it.getOrNull(index)?.let(::add) }
            }
        }
        state = NovelBrowseState(groupNovelResults(books), pending.toSet(), failures.toMap(),
            pages.any { (id, page) -> page.hasMore && id !in failures })
    }
}

/** Equal display names are candidates for source choice. Each edition keeps its own identity. */
private fun groupNovelResults(books: List<NovelBook>): List<List<NovelBook>> {
    val byTitle = linkedMapOf<String, MutableList<MutableList<NovelBook>>>()
    for (book in books) {
        val title = novelComparisonText(book.title).ifEmpty { book.sourceId + "/" + book.id }
        val author = novelComparisonText(book.author)
        val groups = byTitle.getOrPut(title) { mutableListOf() }
        val matches = groups.filter { group ->
            group.none { it.sourceId == book.sourceId } && (author.isBlank() || group.all {
                val known = novelComparisonText(it.author)
                known.isBlank() || known == author
            })
        }
        if (matches.size == 1) matches.single().add(book) else groups += mutableListOf(book)
    }
    return byTitle.values.flatMap { groups -> groups.map { it.toList() } }
}

private val novelComparisonSpaces = Regex("[\\s\\u3000]+")
private fun novelComparisonText(value: String) =
    normalizeNfkc(value.trim()).lowercase().replace(novelComparisonSpaces, "")
