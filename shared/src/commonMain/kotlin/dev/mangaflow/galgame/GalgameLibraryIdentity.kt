package dev.mangaflow.galgame

// Re-adding a removed provider page may reuse its id. Such a row must be selected anew.
internal data class GalVersionSelection(val id: String, val addedAt: Long) {
    constructor(entry: GalGame) : this(entry.id, entry.addedAt)
    fun matches(entry: GalGame) = id == entry.id && addedAt == entry.addedAt
}

/** A progress chip represents one edition. A provider's preferred row, last use and
 * title similarity are insufficient when a second version or a private row exists. */
internal fun GalOnlineGame.visibleLibraryMatch(items: List<GalGame>): GalGame? {
    if (title.isBlank() || !matchesCatalogPage()) return null
    val vn = catalogVndbId
    val bgm = bangumiId?.takeIf { it > 0 }
    if (vndbId != null && vn == null || bangumiId != null && bgm == null) return null
    val key = stageId
    var only: GalGame? = null
    for (entry in items) {
        val sameId = vn != null && vn == entry.vndbId || bgm != null && bgm == entry.bangumiId
        if (!sameId && entry.id != key && entry.onlinePage != pageUrl && entry.catalogReference?.page != pageUrl) continue
        if (only != null || !entry.directlyLinkedTo(this)) return null
        only = entry
    }
    return only
}

// A third site's cross-reference can offer candidates, never automatic progress.
internal fun GalGame.directlyLinkedTo(game: GalOnlineGame): Boolean =
    !hidden && id.isNotBlank() && title.isNotBlank() && !hasOnlineIdConflict(game) &&
        (game.source == GalSource.VNDB && vndbId != null && vndbId == game.catalogVndbId ||
            game.source == GalSource.BANGUMI && bangumiId != null && bangumiId == game.bangumiId ||
            isSameProviderWork(game))

internal fun GalOnlineGame.validWorkPage(): Boolean =
    title.isNotBlank() && (vndbId == null || catalogVndbId != null) &&
        (bangumiId == null || bangumiId > 0) &&
        (if (source.kind == GalSourceKind.METADATA) matchesCatalogPage()
        else galProviderPage(source, pageUrl) == pageUrl)

// A new catalogue may omit both old identifiers. Lack of a contradiction alone
// does not establish that the old numbers still belong to this work.
internal fun GalGame.needsLinkReplacement(game: GalOnlineGame): Boolean {
    if (hasOnlineIdConflict(game)) return true
    if (isSameProviderWork(game) || vndbId != null && vndbId == game.catalogVndbId ||
        bangumiId != null && bangumiId == game.bangumiId) return false
    return vndbId != null || bangumiId != null || catalogReference != null ||
        onlineSource?.kind == GalSourceKind.METADATA && onlinePage != null
}

internal fun GalGame.isSameProviderWork(game: GalOnlineGame): Boolean =
    (onlineSource == game.source && onlinePage == game.pageUrl ||
        catalogReference?.let { it.source == game.source && it.page == game.pageUrl } == true) && !hasOnlineIdConflict(game)

internal fun GalGame.hasOnlineIdConflict(game: GalOnlineGame): Boolean {
    val candidateVndb = game.catalogVndbId
    if (vndbId != null && candidateVndb != null && vndbId != candidateVndb ||
        bangumiId != null && game.bangumiId != null && bangumiId != game.bangumiId) return true
    // A manual catalogue association supersedes a previously adopted provider page.
    // Resource providers may legitimately expose different release pages for one work.
    if (game.source.kind != GalSourceKind.METADATA) return false
    val manual = catalogReference
    if (manual != null && manual.source == game.source) return manual.page != game.pageUrl
    return onlineSource == game.source && onlinePage != null && onlinePage != game.pageUrl
}

/** A user-linked catalogue page is separate from the source used to obtain the game.
 * Only reconstruct built-in catalogue links, and never run a title search on entry. */
internal fun GalGame.linkedCatalogue(sources: List<GalSource>): GalOnlineGame? {
    if (hidden || !sourcesAvailable(sources)) return null
    val links = listOfNotNull(
        catalogReference,
        onlineSource?.takeIf { it.kind == GalSourceKind.METADATA }?.let { source ->
            onlinePage?.let { GalCatalogReference(source, it) }
        },
        normalizedGalVndbId(vndbId)?.let { GalCatalogReference(GalSource.VNDB, "https://vndb.org/$it") },
        bangumiId?.takeIf { it > 0 }?.let { GalCatalogReference(GalSource.BANGUMI, "https://bgm.tv/subject/$it") },
    )
    for (link in links.distinct()) {
        if (link.source !in sources) continue
        val work = copy(onlineSource = link.source, onlinePage = link.page, browserPlayable = false)
            .storedGalOnlineGame() ?: continue
        if (work.matchesCatalogPage() && !hasOnlineIdConflict(work)) return work
    }
    return null
}
