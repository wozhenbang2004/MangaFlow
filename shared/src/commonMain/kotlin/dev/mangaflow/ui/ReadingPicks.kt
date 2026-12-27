package dev.mangaflow.ui

import dev.mangaflow.data.Manga
import dev.mangaflow.storage.ReadingProgress

internal data class ReadingPick(val book: Manga, val reason: String, val weight: Int)

private val vagueLabels = setOf("未知", "佚名", "不详", "其他", "其它", "漫画", "连载", "完结", "unknown", "作者不详")

private fun signals(values: List<String>) = values.asSequence().map { it.trim().lowercase() }
    .filter { it.length in 1..40 && it !in vagueLabels && it.any(Char::isLetter) &&
        it.none(Char::isISOControl) && "://" !in it }.distinct().take(12)

// Group matching art only. All shelf, opening and progress actions retain the source ID.
private fun Manga.pickTitle() = title.lowercase().filterNot(Char::isWhitespace)

/** Discovery scores a bounded window. Shelf sorting is a separate, explicit local operation. */
internal fun readingPicks(books: List<Manga>, history: Map<Pair<String, String>, ReadingProgress>,
    shelf: Boolean = false, favorites: List<Manga> = emptyList()): List<ReadingPick> {
    if (books.isEmpty() || (history.isEmpty() && favorites.isEmpty())) return emptyList()
    val authors = mutableMapOf<String, Int>()
    val topics = mutableMapOf<String, Int>()
    val known = mutableSetOf<String>()
    history.values.asSequence().filter { it.updatedAt > 0 && it.chapterId.isNotBlank() && it.manga.title.isNotBlank() }
        .take(64).sortedByDescending { it.updatedAt }.filter { known.add(it.manga.pickTitle()) }.take(24)
        .forEachIndexed { index, record ->
            val points = if (index < 6) 2 else 1
            for (author in signals(record.manga.authors)) authors[author] = (authors[author] ?: 0) + points
            for (topic in signals(record.manga.tags)) topics[topic] = (topics[topic] ?: 0) + points
        }
    val readAuthors = authors.keys.toSet()
    val readTopics = topics.keys.toSet()
    // Count each work once. A bookmark is useful even before the first chapter is opened.
    favorites.asSequence().filter { (it.sourceId to it.id) !in history && it.title.isNotBlank() }
        .filter { known.add(it.pickTitle()) }.take(24)
        .forEach { book ->
            for (author in signals(book.authors)) authors[author] = (authors[author] ?: 0) + 1
            for (topic in signals(book.tags)) topics[topic] = (topics[topic] ?: 0) + 1
        }
    if (authors.isEmpty() && topics.isEmpty()) return emptyList()
    val candidates = if (shelf) books.asSequence() else books.asSequence().take(96)
        .filter { it.title.isNotBlank() && it.coverUrl.isNotBlank() && it.pickTitle() !in known }
        .distinctBy { it.sourceId to it.id }
    val ranked = candidates.filter { (it.sourceId to it.id) !in history }.mapNotNull { book ->
            val author = signals(book.authors).filter { it in authors }.maxByOrNull { authors.getValue(it) }
            val tags = signals(book.tags).filter { it in topics }.sortedByDescending { topics.getValue(it) }.take(3).toList()
            if (author == null && tags.isEmpty()) return@mapNotNull null
            val reason = when {
                author != null && author in readAuthors -> "读过该作者的作品 · $author"
                author != null -> "书架中的作者 · $author"
                tags.first() in readTopics -> "看过同题材 · ${tags.first()}"
                else -> "书架中的题材 · ${tags.first()}"
            }
            ReadingPick(book, reason, (author?.let { 10 + authors.getValue(it) } ?: 0) +
                tags.sumOf { topics.getValue(it).coerceAtMost(6) })
        }.sortedByDescending { it.weight }.toList()
    // Give each distinct reason one place before showing the same author or topic again.
    val seen = mutableSetOf<String>()
    val distinct = if (shelf) ranked else ranked.distinctBy { it.book.pickTitle() }
    val (first, more) = distinct.partition { seen.add(it.reason) }
    return first + more
}
