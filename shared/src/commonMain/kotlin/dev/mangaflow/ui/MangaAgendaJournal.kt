package dev.mangaflow.ui

import dev.mangaflow.data.ChapterSemantics
import dev.mangaflow.data.DecimalNumber
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaDetail
import dev.mangaflow.data.hexString
import dev.mangaflow.data.toPortableDecimalOrNull
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.sha256
import dev.mangaflow.platform.storage.StorageAtomicFile
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.filesDir
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.storage.followChapter
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val agendaWriter = Mutex()
private const val JOURNAL_LIMIT = 8 * 1024 * 1024

internal fun mangaAgendaId(vararg parts: String): String =
    sha256(parts.joinToString("") { "${it.length}:$it" }.encodeToByteArray()).hexString()

private data class ChapterLeader(val number: DecimalNumber, val id: String)
private data class ChapterNotice(val id: String, val at: Long, val title: String)
private data class ChapterJournal(
    val checkedAt: Long = 0L,
    val leaders: Map<String, ChapterLeader> = emptyMap(),
    val known: Set<String> = emptySet(),
    val notices: List<ChapterNotice> = emptyList(),
)

internal data class MangaAgendaSnapshot(val checkedAt: Long, val events: List<AgendaEvent>)

/** Navigation only. No provider chapter ID is persisted or promoted to a reading position. */
data class MangaAgendaTarget internal constructor(
    internal val selected: Manga, internal val addedAt: Long,
    private val journal: String, internal val eventId: String,
) {
    internal suspend fun resolve(chapters: List<Chapter>): Chapter? {
        var match: Chapter? = null
        for (row in chapters) {
            currentCoroutineContext().ensureActive()
            val native = followChapter(selected, row) ?: continue
            if (mangaAgendaId(journal, mangaAgendaId(native.id)) != eventId) continue
            if (match != null) return null
            match = row
        }
        return match
    }
}

private data class ObservedDirectory(
    val leaders: Map<String, ChapterLeader>, val titles: Map<String, String>, val other: Set<String>,
    val numbers: Map<String, Pair<String, String>>,
)
private val numberedChapters = setOf("chapter", "volume", "volume-chapter")

/** Compare only within a provider's own numbering system. Volumes, special
 * editions and the two halves of an episode must not advance one another. */
private suspend fun inspect(detail: MangaDetail): ObservedDirectory {
    val leaders = mutableMapOf<String, ChapterLeader>()
    val numbers = mutableMapOf<String, Pair<String, String>>()
    val other = linkedSetOf<String>()
    val titles = linkedMapOf<String, String>()
    val lanes = mutableMapOf<List<String>, String>()
    for (chapter in detail.chapters) {
        currentCoroutineContext().ensureActive()
        val native = checkNotNull(followChapter(detail.manga, chapter))
        val id = mangaAgendaId(native.id)
        val title = native.title.trim()
        check(title.isNotEmpty() && titles.put(id, title) == null)
        val meaning = ChapterSemantics.parse(native)
        if (meaning == null || meaning.number == null || meaning.system !in numberedChapters) {
            other.add(id)
            continue
        }
        val parts = listOf(meaning.system, meaning.branch, meaning.part, native.variants.firstOrNull()?.edition.orEmpty())
        val lane = lanes.getOrPut(parts) { mangaAgendaId(*parts.toTypedArray()) }
        numbers[id] = lane to meaning.number.toPlainString()
        val current = leaders[lane]
        if (current == null || meaning.number > current.number) {
            leaders[lane] = ChapterLeader(meaning.number, id)
        }
    }
    check(titles.isNotEmpty())
    return ObservedDirectory(leaders, titles, other, numbers)
}

private fun ChapterJournal.advance(key: String, page: ObservedDirectory): ChapterJournal {
    val now = wallTimeMillis()
    val next = leaders.toMutableMap()
    val additions = linkedSetOf<String>()
    for ((lane, candidate) in page.leaders) {
        val previous = leaders[lane]
        if (previous == null || candidate.number >= previous.number) next[lane] = candidate
    }
    // Check every addition above the previous high-water mark, not just the newest
    // one in a batch. The former leader must still belong to this numbering system.
    for ((id, placement) in page.numbers) {
        if (id in known) continue
        val (lane, number) = placement
        val previous = leaders[lane] ?: continue
        if (page.numbers[previous.id] != (lane to previous.number.toPlainString())) continue
        if (checkNotNull(number.toPortableDecimalOrNull()) > previous.number) additions += id
    }
    // Unnumbered extras need an identifiable, intact previous directory.
    // Report a catalogue addition only; their publication date is unknown.
    if (known.isNotEmpty() && page.titles.size > known.size && page.titles.keys.containsAll(known)) {
        page.other.filterTo(additions) { it !in known }
    }
    val floor = localToday().minusDays(366)
    val retained = notices.filter { localDateAt(it.at) >= floor }
    val reported = retained.mapTo(hashSetOf()) { it.id }
    val changes = additions.mapNotNull { id ->
        val eventId = mangaAgendaId(key, id)
        if (eventId in reported) null else {
            val label = page.titles.getValue(id).take(96).filterNot(Char::isISOControl)
            ChapterNotice(eventId, now, label.takeUnless { it.isBlank() || "://" in it } ?: "目录新增条目")
        }
    }
    return ChapterJournal(now, next, known + page.titles.keys, retained + changes)
}

private fun StorageAtomicFile.readRecord(key: String): ChapterJournal {
    val backup = StorageFile(baseFile.path + ".bak")
    if (!baseFile.exists() && !backup.exists()) return ChapterJournal()
    check((if (backup.exists()) backup else baseFile).length() in 1L..JOURNAL_LIMIT.toLong())
    val json = openRead().bufferedReader().use { JSONObject(it.readText()) }
    check(json.getString("format") == "manga-agenda-v1" && json.getString("key") == key)
    val checkedAt = json.getLong("at").also {
        check(it > 0L)
        localDateAt(it)
    }
    val leaders = json.getJSONArray("leaders")
    val known = json.getJSONArray("known")
    val notices = json.getJSONArray("notices")
    return ChapterJournal(checkedAt, buildMap {
        for (i in 0 until leaders.length()) {
            val row = leaders.getJSONObject(i)
            val number = checkNotNull(row.getString("number").toPortableDecimalOrNull())
            put(row.getString("lane"), ChapterLeader(number, row.getString("id")))
        }
    }, (0 until known.length()).mapTo(mutableSetOf()) { known.getString(it) },
        List(notices.length()) { i ->
            val row = notices.getJSONObject(i)
            ChapterNotice(row.getString("id"), row.getLong("at"), row.getString("title"))
        })
}

private suspend fun StorageAtomicFile.saveRecord(key: String, record: ChapterJournal, current: () -> Boolean) {
    val json = JSONObject().put("format", "manga-agenda-v1").put("key", key).put("at", record.checkedAt)
        .put("leaders", JSONArray(record.leaders.map { (lane, leader) ->
            JSONObject().put("lane", lane).put("number", leader.number.toPlainString()).put("id", leader.id)
        })).put("known", JSONArray(record.known.toList())).put("notices", JSONArray(record.notices.map {
            JSONObject().put("id", it.id).put("at", it.at).put("title", it.title)
        }))
    val bytes = json.toString().encodeToByteArray()
    check(bytes.size <= JOURNAL_LIMIT)
    val output = startWrite()
    try {
        output.write(bytes)
        currentCoroutineContext().ensureActive()
        check(current())
        finishWrite(output)
    } catch (failure: Exception) {
        failWrite(output)
        throw failure
    }
}

/** Per-work atomic checkpoints. A stale panel must re-read the last successful
 * checkpoint before committing. Failed checks never replace prior notices. */
internal suspend fun mangaAgendaSnapshot(
    context: PlatformContext, key: String, owner: String, source: String,
    selected: Manga, addedAt: Long,
    detail: MangaDetail? = null, current: () -> Boolean = { true },
): MangaAgendaSnapshot {
    val directory = detail?.let { inspect(it) }
    val file = StorageAtomicFile(StorageFile(context.filesDir, "manga-agenda/$key.json"))
    val record = agendaWriter.withLock {
        val previous = file.readRecord(key)
        if (directory == null) previous else {
            val next = previous.advance(key, directory)
            currentCoroutineContext().ensureActive()
            check(current())
            file.saveRecord(key, next, current)
            next
        }
    }
    return MangaAgendaSnapshot(record.checkedAt, record.notices.map {
        AgendaEvent("manga-update:" + it.id, owner, localDateAt(it.at), it.title, AgendaType.UPDATE,
            note = "$source · 本机检查发现", comic = MangaAgendaTarget(selected, addedAt, key, it.id))
    })
}
