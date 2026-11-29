package dev.mangaflow.sync

import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.novel.NovelBook
import dev.mangaflow.novel.NovelBookmark
import dev.mangaflow.novel.NovelChapter
import dev.mangaflow.novel.NovelCheckpoint
import dev.mangaflow.novel.NovelLibraryState
import dev.mangaflow.platform.sha256

internal val supportedNovelLanSources = setOf(
    "copy", "lightnovel", "wenku8", "linovel", "sfacg", "esjzone", "bilinovel", "novelia",
)

private val sourceIdentity = Regex("[A-Za-z0-9_./:-]{1,512}")
private val chapterLocation = Regex("[A-Za-z0-9_./:%-]{1,1024}")

internal fun novelLanWorkId(source: String, id: String): String = "${source.length}:$source$id"

internal fun validNovelNativeId(value: String): Boolean =
    sourceIdentity.matches(value) && !value.startsWith('/') && !value.contains("://") && ".." !in value.split('/')

internal fun validNovelVolume(value: String): Boolean =
    value.length in 1..1024 && value.none { it.code < 0x20 || it.code == 0x7f } &&
        !value.startsWith('/') && !value.contains("://")

internal fun validNovelLocator(value: String): Boolean =
    chapterLocation.matches(value) && !value.startsWith("//") && !value.contains(":/") && ".." !in value.split('/')

internal fun captureNovelReading(
    state: NovelLibraryState, revision: Long, ledger: String?, sources: Set<String>,
): LanLibrarySnapshot {
    val books = linkedMapOf<String, LanReadingBook>()
    val items = linkedMapOf<String, LanReadingItem>()

    fun add(book: NovelBook, item: LanReadingItem) {
        val work = LanReadingBook.fromNovel(book)
        if (!work.allowed(sources)) return
        val known = books.getOrPut(work.id) { work }
        if (item.allowed(mapOf(known.id to known), sources)) items[item.key] = item
    }

    fun position(kind: LanReadingKind, book: NovelBook, volume: String, chapter: NovelChapter, block: Int, at: Long) {
        add(book, LanReadingItem(kind, novelLanWorkId(book.sourceId, book.id), chapter.id, chapter.title.take(160),
            at = at, novelPosition = LanNovelPosition(volume, chapter.locator, block)))
    }

    state.saved.forEach { book ->
        add(book, LanReadingItem(LanReadingKind.NOVEL_SAVED, novelLanWorkId(book.sourceId, book.id),
            novelFollowed = book.key in state.following))
    }
    state.chapterProgress.forEach { item ->
        position(LanReadingKind.NOVEL_CHAPTER, item.book, item.volumeId, item.chapter, item.blockIndex, item.updatedAt)
    }
    state.progress.forEach { item ->
        position(LanReadingKind.NOVEL_RECENT, item.book, item.volumeId, item.chapter, item.blockIndex, item.updatedAt)
    }
    state.bookmarks.forEach { item ->
        position(LanReadingKind.NOVEL_BOOKMARK, item.book, item.volumeId, item.chapter, item.blockIndex, item.savedAt)
    }
    return LanLibrarySnapshot(revision, books, items, ledger)
}

/** Apply only the identities present in this sync scope; downloads and local imports remain device records. */
internal fun projectNovelReading(
    state: NovelLibraryState,
    previous: LanLibrarySnapshot,
    books: Map<String, LanReadingBook>,
    next: Map<String, LanReadingItem>,
    sources: Set<String>,
): NovelLibraryState {
    require(next.all { (key, item) -> key == item.key && item.kind.novel && item.allowed(books, sources) }) {
        "小说同步记录不属于已启用的普通书源。"
    }
    val heldBooks = (state.saved + state.progress.map { it.book } + state.chapterProgress.map { it.book } +
        state.bookmarks.map { it.book } + state.downloads.map { it.book }).distinctBy { it.key }.associateBy { it.key }
    fun book(id: String): NovelBook = books.getValue(id).let { heldBooks[it.novelKey()] ?: it.novel() }

    val managed = previous.items.keys + next.keys
    fun key(kind: LanReadingKind, book: NovelBook, chapter: NovelChapter, block: Int): String =
        LanReadingItem(kind, novelLanWorkId(book.sourceId, book.id), chapter.id, novelPosition =
            LanNovelPosition("", chapter.locator, block)).key

    val savedUpdates = next.values.filter { it.kind == LanReadingKind.NOVEL_SAVED }.associateBy { it.workId }
    val saved = state.saved.filter { book ->
        val id = novelLanWorkId(book.sourceId, book.id)
        LanReadingItem(LanReadingKind.NOVEL_SAVED, id).key !in managed || id in savedUpdates
    }
    val existingSaved = saved.mapTo(mutableSetOf()) { novelLanWorkId(it.sourceId, it.id) }
    val nextSaved = savedUpdates.values.filter { it.workId !in existingSaved }.map { book(it.workId) } + saved
    val following = nextSaved.filter { item ->
        val update = savedUpdates[novelLanWorkId(item.sourceId, item.id)]
        update?.novelFollowed ?: (item.key in state.following)
    }.mapTo(mutableSetOf()) { it.key }

    fun checkpoint(value: LanReadingItem): NovelCheckpoint {
        val position = requireNotNull(value.novelPosition)
        return NovelCheckpoint(book(value.workId), position.volume,
            NovelChapter(value.chapterId, value.chapterTitle, position.locator), position.block, value.at)
    }

    val progress = (state.progress.filterNot {
        key(LanReadingKind.NOVEL_RECENT, it.book, it.chapter, it.blockIndex) in managed
    } + next.values.filter { it.kind == LanReadingKind.NOVEL_RECENT }.map(::checkpoint)).sortedByDescending { it.updatedAt }

    val existingChapters = state.chapterProgress.associateBy {
        key(LanReadingKind.NOVEL_CHAPTER, it.book, it.chapter, it.blockIndex)
    }
    val chapters = (existingChapters.filterKeys { it !in managed }.values +
        next.values.filter { it.kind == LanReadingKind.NOVEL_CHAPTER }.map { value ->
            val old = existingChapters[value.key]
            if (old != null && value.sameContent(previous.items[value.key])) old else checkpoint(value)
        }).sortedByDescending { it.updatedAt }

    val bookmarks = (state.bookmarks.filterNot {
        key(LanReadingKind.NOVEL_BOOKMARK, it.book, it.chapter, it.blockIndex) in managed
    } + next.values.filter { it.kind == LanReadingKind.NOVEL_BOOKMARK }.map { value ->
        val position = requireNotNull(value.novelPosition)
        NovelBookmark(book(value.workId), position.volume,
            NovelChapter(value.chapterId, value.chapterTitle, position.locator), position.block, value.at)
    }).sortedByDescending { it.savedAt }

    return state.copy(saved = nextSaved, following = following, progress = progress, chapterProgress = chapters,
        bookmarks = bookmarks)
}

private const val NOVEL_LAN_FIELD = "novelReading"
private const val NOVEL_LAN_VERSION = 1
private val digestPattern = Regex("[a-f0-9]{64}")
private val roundPattern = Regex("[a-fA-F0-9-]{36}")
private val sourcePattern = Regex("[A-Za-z0-9_-]{1,64}")

/** A request announces support and a digest. Only a reply to a compatible peer carries a ledger. */
internal data class LanNovelFrame(
    val reply: Boolean, val round: String, val sources: Set<String>,
    val digest: String, val acknowledged: String?, val ledger: String? = null,
)

internal fun lanNovelDigest(payload: String): String =
    sha256(payload.encodeToByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal fun attachNovelReading(payload: String, frame: LanNovelFrame?): String = if (frame == null) payload else
    JSONObject(payload).put(NOVEL_LAN_FIELD, JSONObject().put("version", NOVEL_LAN_VERSION)
        .put("reply", frame.reply).put("round", frame.round)
        .put("sources", JSONArray(frame.sources.sorted()))
        .put("digest", frame.digest).put("acknowledged", frame.acknowledged)
        .apply { frame.ledger?.let { put("ledger", JSONObject(it)) } })
        .toString().also { require(it.encodeToByteArray().size <= LanReadingCodec.MAX_BYTES) {
            "漫画与轻小说的同步记录合计超过 8 MiB。"
        } }

internal fun readNovelFrame(payload: String): LanNovelFrame? {
    val value = JSONObject(payload).optJSONObject(NOVEL_LAN_FIELD) ?: return null
    if (value.optInt("version") != NOVEL_LAN_VERSION) return null
    val reply = value.getBoolean("reply")
    val round = value.getString("round")
    val rawSources = value.getJSONArray("sources")
    require(rawSources.length() <= 64 && roundPattern.matches(round)) { "轻小说同步协商无效。" }
    val sources = (0 until rawSources.length()).map(rawSources::getString).toSet()
    require(sources.size == rawSources.length() && sources.all(sourcePattern::matches)) { "轻小说来源列表无效。" }
    val digest = value.getString("digest")
    val acknowledged = value.optString("acknowledged").takeIf { it.isNotEmpty() }
    val ledger = value.optJSONObject("ledger")?.toString()
    require(digestPattern.matches(digest) && (acknowledged == null || digestPattern.matches(acknowledged)) &&
        (if (reply) ledger != null && lanNovelDigest(ledger) == digest else !value.has("ledger"))) {
        "轻小说同步回执或内容摘要无效。"
    }
    return LanNovelFrame(reply, round, sources, digest, acknowledged, ledger)
}
