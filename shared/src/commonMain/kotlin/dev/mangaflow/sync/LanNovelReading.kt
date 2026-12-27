package dev.mangaflow.sync

import dev.mangaflow.novel.NovelBook
import dev.mangaflow.novel.NovelBookmark
import dev.mangaflow.novel.NovelChapter
import dev.mangaflow.novel.NovelCheckpoint
import dev.mangaflow.novel.NovelLibraryState
import dev.mangaflow.novel.NovelReadingLocation
import dev.mangaflow.novel.location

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
        if (!item.allowed(mapOf(known.id to known), sources)) return
        // The v1 wire key omits the volume. Expose the newest compatible
        // record, not whichever older volume happens to be iterated last.
        val key = item.key
        val existing = items[key]
        if (existing == null || item.at > existing.at) items[key] = item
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

    // The wire only has a shortened title and no local access flags. A sync must
    // not turn a locked entry into an unlocked one or discard a local text anchor.
    val heldChapters by lazy {
        buildMap<NovelReadingLocation, NovelChapter> {
            fun retain(location: NovelReadingLocation, chapter: NovelChapter) {
                if (location !in this || chapter.locked) put(location, chapter)
            }
            state.progress.forEach { retain(it.location, it.chapter) }
            state.chapterProgress.forEach { retain(it.location, it.chapter) }
            state.bookmarks.forEach { retain(it.location, it.chapter) }
            state.downloads.forEach { retain(it.location, it.chapter) }
        }
    }
    fun chapter(value: LanReadingItem, position: LanNovelPosition): NovelChapter {
        val prior = heldChapters[NovelReadingLocation(book(value.workId).key, position.volume, value.chapterId)]
        val title = prior?.title?.takeIf { it.take(160) == value.chapterTitle } ?: value.chapterTitle
        return NovelChapter(value.chapterId, title, position.locator, locked = prior?.locked == true)
    }
    fun checkpoint(value: LanReadingItem): NovelCheckpoint {
        val position = requireNotNull(value.novelPosition)
        return NovelCheckpoint(book(value.workId), position.volume, chapter(value, position), position.block, value.at)
    }

    val recent = next.values.filter { it.kind == LanReadingKind.NOVEL_RECENT }.associateBy { it.key }.toMutableMap()
    val progress = (state.progress.mapNotNull { point ->
        val id = key(LanReadingKind.NOVEL_RECENT, point.book, point.chapter, point.blockIndex)
        val value = recent.remove(id) ?: return@mapNotNull point.takeUnless { id in managed }
        when {
            !value.sameContent(previous.items[id]) -> checkpoint(value)
            value.at != point.updatedAt -> point.copy(updatedAt = value.at)
            else -> point
        }
    } + recent.values.map(::checkpoint)).sortedByDescending { it.updatedAt }

    // A peer may name a different volume for the same legacy chapter key.
    // Update only the incoming volume. A deletion can retire only the volume
    // this device actually exported, leaving other local records unchanged.
    fun replaced(id: String, volume: String): Boolean {
        val incoming = next[id]
        val prior = previous.items[id]
        if ((incoming ?: prior)?.novelPosition?.volume != volume) return false
        return incoming == null || !incoming.sameContent(prior)
    }
    fun changes(kind: LanReadingKind) = next.values.filter { value ->
        value.kind == kind && !value.sameContent(previous.items[value.key])
    }
    val chapters = (changes(LanReadingKind.NOVEL_CHAPTER).map(::checkpoint) +
        state.chapterProgress.filterNot {
            replaced(key(LanReadingKind.NOVEL_CHAPTER, it.book, it.chapter, it.blockIndex), it.volumeId)
        }).sortedByDescending { it.updatedAt }

    val bookmarks = (changes(LanReadingKind.NOVEL_BOOKMARK).map { value ->
        val position = requireNotNull(value.novelPosition)
        NovelBookmark(book(value.workId), position.volume, chapter(value, position), position.block, value.at)
    } + state.bookmarks.filterNot {
        replaced(key(LanReadingKind.NOVEL_BOOKMARK, it.book, it.chapter, it.blockIndex), it.volumeId)
    }).sortedByDescending { it.savedAt }

    return state.copy(saved = nextSaved, following = following, progress = progress, chapterProgress = chapters,
        bookmarks = bookmarks)
}
