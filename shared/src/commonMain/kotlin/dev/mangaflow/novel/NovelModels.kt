package dev.mangaflow.novel

internal enum class NovelFeed { DISCOVER, LATEST, POPULAR }

internal enum class NovelTab(val label: String, val feed: NovelFeed? = null) {
    DISCOVER("发现", NovelFeed.DISCOVER),
    LATEST("更新", NovelFeed.LATEST),
    POPULAR("榜单", NovelFeed.POPULAR),
    SHELF("书架"),
    HISTORY("历史"),
    DOWNLOADS("下载"),
}

internal data class NovelBookKey(val sourceId: String, val id: String)

internal data class NovelBook(
    val sourceId: String,
    val id: String,
    val title: String,
    val author: String = "",
    val cover: String = "",
    val summary: String = "",
    val url: String = "",
    val latest: String = "",
    val updated: String = "",
    val remoteUuid: String = "",
    val topics: List<String> = emptyList(),
    val aliases: List<String> = emptyList(),
) {
    val key: NovelBookKey get() = NovelBookKey(sourceId, id)
    val workIdentity by lazy(LazyThreadSafetyMode.PUBLICATION) { NovelWorkIdentity(this) }
}

internal data class NovelComment(
    val id: String,
    val author: String,
    val text: String,
    val created: String = "",
    val replyCount: Int = 0,
    val parentId: String? = null,
    val parentAuthor: String = "",
)

internal data class NovelPage(
    val books: List<NovelBook> = emptyList(),
    val hasMore: Boolean = false,
    /** Zero-based cursor from a verified next link, not an inference from row count. */
    val confirmedNextPage: Int? = null,
)
internal data class NovelDetail(val book: NovelBook, val volumes: List<NovelVolume>)
internal data class NovelVolume(val id: String, val title: String, val chapters: List<NovelChapter>)
internal data class NovelChapter(
    val id: String, val title: String, val locator: String = id, val locked: Boolean = false,
    // Only the live directory owns this evidence. It must not change saved keys or the LAN format.
    val ambiguous: Boolean = false,
)

/** Identical links are common on mobile/desktop sites. Conflicting links must not become
 * a unique match merely because the visible catalogue uses one row per id. */
internal fun List<NovelChapter>.directoryChapters(): List<NovelChapter> {
    val byId = linkedMapOf<String, NovelChapter>()
    for (row in this) {
        val previous = byId[row.id]
        if (previous == null) byId[row.id] = row
        else if (previous != row && !previous.ambiguous) byId[row.id] = previous.copy(ambiguous = true)
    }
    return byId.values.toList()
}

internal data class NovelDocument(val blocks: List<NovelBlock>)

internal sealed interface NovelBlock {
    data class Text(val text: String) : NovelBlock
    data class Image(val url: String, val referer: String = "") : NovelBlock
}

internal class NovelAccessException(
    message: String, val signInRequired: Boolean = false, val providerDenied: Boolean = signInRequired,
    val accountAction: Boolean = signInRequired,
) : Exception(message)

internal fun Throwable?.needsNovelAccount(sourceId: String) =
    sourceId == "wenku8" && this is NovelAccessException && accountAction

internal interface NovelSource {
    val id: String
    val label: String
    val feeds: Set<NovelFeed> get() = emptySet()
    val canSearch: Boolean get() = true
    suspend fun feed(kind: NovelFeed, page: Int): NovelPage = NovelPage()
    suspend fun search(query: String, page: Int): NovelPage
    suspend fun detail(bookId: String): NovelDetail
    suspend fun chapters(bookId: String, volume: NovelVolume): List<NovelChapter> = volume.chapters
    suspend fun read(bookId: String, chapter: NovelChapter): NovelDocument
    // Most sources only expose a book-relative chapter address. Where the
    // provider supplies a volume as well, check it before attributing the body.
    suspend fun readInVolume(bookId: String, volumeId: String, chapter: NovelChapter): NovelDocument =
        read(bookId, chapter)
}

internal data class NovelSourceOption(val id: String, val label: String, val available: Boolean)

internal data class NovelSourceVersion(val route: String, val session: Long)

// The exact failed attempt is also the receipt for its retry action.
internal class NovelSourceFailure(
    val page: Int,
    val message: String,
    val automatic: Boolean,
    val account: Boolean = false,
    val reason: String = "失败",
    val network: Boolean = false,
    val retryAt: Long? = null,
)

internal data class NovelBrowseState(
    val groups: List<List<NovelBook>> = emptyList(),
    val pending: Set<String> = emptySet(),
    val errors: Map<String, NovelSourceFailure> = emptyMap(),
    val hasMore: Boolean = false,
    val canLoadOnScroll: Boolean = false,
    val sourceCounts: Map<String, Int> = emptyMap(),
    val refreshing: Boolean = false,
    val partialTerms: Map<String, String> = emptyMap(),
    val loadingPages: Map<String, Int> = emptyMap(),
    val grouping: Boolean = false,
    val supplemental: Set<String> = emptySet(),
    val slow: Set<String> = emptySet(),
)
