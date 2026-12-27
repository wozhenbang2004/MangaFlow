package dev.mangaflow.novel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val vague = setOf("未知", "无", "暂无", "佚名", "匿名", "其他", "其它", "不详", "作者不详",
    "轻小说", "小说", "连载中", "已完结", "unknown", "null", "n/a")

private fun String.pickLabel(limit: Int): String? {
    val label = trim()
    if (label.length !in 1..limit || label.any(Char::isISOControl) || label.none(Char::isLetter) ||
        label.lowercase() in vague || "://" in label || '<' in label || '>' in label) return null
    return label
}

/** Accept only explicit text labels supplied by the provider. Never turn a
 * category code, a synopsis word, a filename or a search into a genre. */
internal fun JSONObject.novelTopics(vararg fields: String): List<String> {
    val labels = linkedSetOf<String>()
    fun accept(value: Any?) {
        val text = when (value) {
            is String -> value
            is JSONObject -> value.opt("name") as? String
            else -> null
        }
        text?.pickLabel(26)?.let { if (labels.size < 6) labels.add(it) }
    }
    for (field in fields) {
        val value = opt(field)
        if (value is JSONArray) {
            for (index in 0 until minOf(12, value.length())) accept(value.opt(index))
        } else accept(value)
    }
    return labels.toList()
}

internal data class NovelPick(val index: Int, val reason: String)

// A batch removes at most four existing rows. Preserve the catalogue and
// translate visible indexes instead of copying every loaded page on a turn.
internal fun List<List<NovelBook>>.withoutPosters(posters: List<Int>): List<List<NovelBook>> {
    if (posters.isEmpty()) return this
    if (posters.max() == posters.lastIndex) return subList(posters.size, size)
    val rows = this
    val omitted = posters.sorted()
    return object : AbstractList<List<NovelBook>>() {
        override val size = rows.size - omitted.size
        override fun get(index: Int): List<NovelBook> {
            var row = index
            for (skip in omitted) if (skip <= row) row++ else break
            return rows[row]
        }
    }
}

private class Signal(var score: Int = 0, var recent: Boolean = false)
private class Interests {
    private val authors = mutableMapOf<String, Signal>()
    private val topics = mutableMapOf<String, Signal>()
    private val sources = mutableMapOf<String, Int>()

    private fun NovelBook.credits() = author.take(300).split('、').mapNotNull { it.pickLabel(60) }
        .distinctBy(::novelComparisonText).take(6)

    fun record(book: NovelBook, weight: Int, recent: Boolean) {
        fun MutableMap<String, Signal>.add(label: String) {
            val signal = getOrPut(novelComparisonText(label)) { Signal() }
            signal.score += weight
            if (recent) signal.recent = true
        }
        for (author in book.credits()) authors.add(author)
        for (topic in book.topics) topics.add(topic)
        if (recent) sources[book.sourceId] = (sources[book.sourceId] ?: 0) + 1
    }

    fun score(book: NovelBook, held: Boolean, source: String?): Pair<Int, String>? {
        fun best(values: List<String>, map: Map<String, Signal>) = values.mapNotNull { label ->
            map[novelComparisonText(label)]?.let { label to it }
        }.maxByOrNull { it.second.score }
        val author = best(book.credits(), authors)
        val topic = best(book.topics, topics)
        val sameSource = sources[book.sourceId] ?: 0
        return when {
            held -> 40 to "已在你的书架"
            author != null -> 24 + author.second.score.coerceAtMost(12) to
                (if (author.second.recent) "读过这位作者 · ${author.first}" else "书架中的作者 · ${author.first}")
            topic != null -> 10 + topic.second.score.coerceAtMost(10) to
                (if (topic.second.recent) "读过同标签 · ${topic.first}" else "书架中的标签 · ${topic.first}")
            source != null && sameSource >= 2 -> sameSource.coerceAtMost(6) to "最近常读 · $source"
            else -> null
        }
    }
}

/** The sampler returns indexes into the current groups, never private books,
 * chapter aliases or a replacement edition. No network or search capability. */
private suspend fun rankNovelPicks(
    groups: List<List<NovelBook>>, sources: Map<String, String>, reading: NovelBrowseReading,
): List<NovelPick> {
    val model = Interests()
    val observed = mutableSetOf<NovelBookKey>()
    val read = reading.positions
    val now = wallTimeMillis()
    val recentTitles = mutableSetOf<String>()
    read.values.asSequence().filter { it.updatedAt in 1L..now && it.book.sourceId in sources }
        .take(24).forEachIndexed { index, point ->
            val book = point.book
            val title = novelComparisonText(book.title)
            if (title.isNotEmpty() && recentTitles.add(title) && observed.add(book.key))
                model.record(book, if (index < 6) 3 else 2, true)
        }
    reading.savedBooks.asSequence().filter { it.sourceId in sources && it.key !in read }
        .take(32).forEach { if (observed.add(it.key)) model.record(it, 1, false) }
    val covers = mutableSetOf<String>()
    val titles = mutableSetOf<String>()
    val candidates = groups.mapIndexedNotNull { index, group ->
        currentCoroutineContext().ensureActive()
        val book = group.firstOrNull() ?: return@mapIndexedNotNull null
        if (group.any { it.sourceId !in sources || it.key in read }) return@mapIndexedNotNull null
        val title = novelComparisonText(book.title)
        if (title.isEmpty() || title in recentTitles || title in titles) return@mapIndexedNotNull null
        val source = sources[book.sourceId]?.takeIf { sources.size > 1 }
        val held = reading.saved[book.key]?.sameDownloadEdition(book) == true
        val (score, reason) = model.score(book, held, source) ?: return@mapIndexedNotNull null
        val cover = novelCoverUrl(book) ?: return@mapIndexedNotNull null
        if (!covers.add(cover)) return@mapIndexedNotNull null
        titles.add(title)
        score to NovelPick(index, reason)
    }.sortedByDescending { it.first }.map { it.second }
    val seen = mutableSetOf<String>()
    val (first, more) = candidates.partition { seen.add(it.reason) }
    return (first + more).take(24)
}

@Composable
internal fun rememberNovelPicks(
    groups: List<List<NovelBook>>, sources: List<NovelSourceOption>, reading: NovelBrowseReading?,
): List<NovelPick>? {
    if (reading == null || groups.isEmpty() || sources.isEmpty() ||
        reading.savedBooks.isEmpty() && reading.positions.isEmpty()) return emptyList()
    val window = remember(groups) { groups.take(96) }
    // Discard both old reasons and indexes immediately on source changes,
    // deleted history or a replaced catalogue. Cancelling the effect retires its work.
    var result by remember(window, sources, reading.savedBooks, reading.positions) {
        mutableStateOf<List<NovelPick>?>(null)
    }
    LaunchedEffect(window, sources, reading.savedBooks, reading.positions) {
        result = withContext(Dispatchers.Default) {
            novelResult { rankNovelPicks(window, sources.associate { it.id to it.label }, reading) }.getOrDefault(emptyList())
        }
    }
    return result
}
