package dev.mangaflow.galgame

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class GalCatalogGroup(val id: String, val origins: List<GalOnlineGame>) {
    val main: GalOnlineGame get() = origins.first()
    fun stageGame(images: GalCoverImages = galCoverImages(main, origins, null), favorite: Boolean = false): GalGame =
        main.asGame().copy(id = id, cover = images.cover, artwork = images.artwork, favorite = favorite)
}

/** Display grouping only. Once a link is ambiguous a later duplicate cannot make it unique. */
internal class GalWorkLinks {
    private val vndbByBangumi = mutableMapOf<Int, String?>()
    private val bangumiByVndb = mutableMapOf<String, Int?>()

    fun observe(vndb: String?, bangumi: Int?) {
        if (vndb != null && bangumi != null) {
            if (bangumi !in vndbByBangumi) vndbByBangumi[bangumi] = vndb
            else if (vndbByBangumi[bangumi] != vndb) vndbByBangumi[bangumi] = null
            if (vndb !in bangumiByVndb) bangumiByVndb[vndb] = bangumi
            else if (bangumiByVndb[vndb] != bangumi) bangumiByVndb[vndb] = null
        }
    }

    fun key(normalized: String?, bangumi: Int?): String? {
        val vndb = normalized ?: bangumi?.let(vndbByBangumi::get)
        val ambiguous = vndb != null && vndb in bangumiByVndb && bangumiByVndb[vndb] == null
        return when {
            vndb != null && ambiguous && bangumi != null -> "work:$vndb:bgm:$bangumi"
            vndb != null && !ambiguous -> "work:$vndb"
            bangumi != null -> "work:bgm:$bangumi"
            else -> null
        }
    }
}

internal fun groupGalCatalog(games: List<GalOnlineGame>): List<GalCatalogGroup> {
    // All origins contribute identity evidence before duplicate stage IDs are dropped.
    val links = GalWorkLinks()
    val normalized = games.map { game ->
        normalizedGalVndbId(game.vndbId).also { links.observe(it, game.bangumiId) }
    }
    val seen = mutableSetOf<String>()
    val groups = linkedMapOf<String, MutableList<GalOnlineGame>>()
    games.forEachIndexed { index, game ->
        val stageId = game.stageId
        if (!seen.add(stageId)) return@forEachIndexed
        val id = links.key(normalized[index], game.bangumiId) ?: stageId
        groups.getOrPut(id) { mutableListOf() }.add(game)
    }
    return groups.map { (id, rows) -> GalCatalogGroup(id, rows.sortedBy { it.source.ordinal }) }
}

internal fun GalOnlineGame.galCatalogIdentityConflict(other: GalOnlineGame): Boolean {
    val leftVndb = normalizedGalVndbId(vndbId)
    val rightVndb = normalizedGalVndbId(other.vndbId)
    return (leftVndb != null && rightVndb != null && leftVndb != rightVndb) ||
        (bangumiId != null && other.bangumiId != null && bangumiId != other.bangumiId)
}

internal fun GalOnlineGame.sameGalWork(other: GalOnlineGame): Boolean {
    if (stageId == other.stageId) return pageUrl == other.pageUrl && !galCatalogIdentityConflict(other)
    val vndb = normalizedGalVndbId(vndbId)
    return !galCatalogIdentityConflict(other) &&
        ((vndb != null && vndb == normalizedGalVndbId(other.vndbId)) || (bangumiId != null && bangumiId == other.bangumiId))
}

private fun GalOnlineGame.titleKeys(): Set<String> = (listOf(title) + aliases).mapNotNullTo(mutableSetOf()) { name ->
    name.lowercase().filter(Char::isLetterOrDigit).takeIf { it.length >= 2 }
}

internal data class GalRelatedResults(
    val confirmed: List<GalOnlineGame> = emptyList(),
    val candidates: List<GalOnlineGame> = emptyList(),
    val error: String? = null,
    val hint: String? = null,
    val needsAuthorization: Boolean = false,
    val accessDenied: Boolean = false,
    val connectionIssue: Boolean = false,
)

// One provider owns the complete operation. Timing out a secondary lookup must leave
// independently identified candidates available for manual inspection.
internal suspend fun readRelatedGalSource(
    context: PlatformContext, game: GalOnlineGame, source: GalSource, owner: Any,
): GalRelatedResults = withContext(Dispatchers.Default) {
    val vndb = normalizedGalVndbId(game.vndbId)
    val titleKeys = game.titleKeys()
    val terms = (listOf(game.title) + game.aliases).map(String::trim).filter(String::isNotEmpty).distinct()
    val searchable = terms.filter { source.queryHint(it) == null }.take(2)
    val matches = linkedMapOf<String, GalOnlineGame>()
    var error: String? = null
    var needsAuthorization = false
    var accessDenied = false
    var connectionIssue = false
    try {
        val finished = withTimeoutOrNull(25_000L) {
            if (source in setOf(GalSource.NEXTMOE, GalSource.SHIONLIB) && vndb != null) {
                val exact = try {
                    withTimeoutOrNull(10_000L) {
                        withGalSourceRequest(source) {
                            val work = if (source == GalSource.NEXTMOE) readGalNextMoeGame(context, vndb)
                                else readGalShionlibGame(context, vndb)
                            // Distinguish a genuine no-match response from a timeout.
                            listOfNotNull(work)
                        }
                    }.also { if (it == null) {
                        error = "作品编号核对超时，请稍后重试。"
                        connectionIssue = true
                    } }?.singleOrNull()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = galSourceFailure(failure)
                    connectionIssue = failure.galConnectionFailure()
                    null
                }
                if (exact != null && exact.source == source && galProviderPage(source, exact.pageUrl) != null &&
                    game.sameGalWork(exact)) {
                    matches[exact.stageId] = exact
                    return@withTimeoutOrNull true
                }
            }
            for (term in searchable) {
                val result = browseGalSource(context, source, term, owner = owner)
                if (result.error != null) {
                    error = result.error
                    needsAuthorization = result.needsAuthorization
                    accessDenied = result.accessDenied
                    connectionIssue = result.connectionIssue
                    // Do not immediately repeat a failed or rate-limited request with another alias.
                    break
                }
                for (other in result.games) {
                    if (game.sameGalWork(other) || (!game.galCatalogIdentityConflict(other) &&
                        other.titleKeys().any(titleKeys::contains))) matches.getOrPut(other.stageId) { other }
                }
                if (matches.values.any(game::sameGalWork)) break
            }
            // The forum search omits some foreign IDs. A failed enrichment is not a negative match.
            if (source == GalSource.KUNGAL && (vndb != null || game.bangumiId != null) && error == null) {
                for (candidate in matches.values.take(3)) {
                    if (game.sameGalWork(candidate)) continue
                    val detail = withTimeoutOrNull(8_000L) {
                        withGalSourceRequest(source) { loadGalKungalDetail(context, candidate) }
                    }
                    if (detail == null || detail.stageId != candidate.stageId) {
                        error = "作品资料未能核对，请稍后重试。"
                        break
                    }
                    matches[candidate.stageId] = detail
                }
            }
            true
        }
        if (finished == null) {
            error = "跨站核对超时，请稍后重试。"
            connectionIssue = true
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        error = galSourceFailure(failure)
        connectionIssue = failure.galConnectionFailure()
    }
    val (confirmed, candidates) = matches.values.filterNot(game::galCatalogIdentityConflict).partition(game::sameGalWork)
    val hint = if (searchable.isEmpty() && confirmed.isEmpty() && error == null)
        terms.firstNotNullOfOrNull { source.queryHint(it) } else null
    if (needsAuthorization || accessDenied) GalRelatedResults(error = error,
        needsAuthorization = needsAuthorization, accessDenied = accessDenied)
    else GalRelatedResults(confirmed.take(4), candidates.take(5), error.takeIf { confirmed.isEmpty() }, hint,
        connectionIssue = connectionIssue)
}

internal fun GalGame.storedGalOnlineGame(): GalOnlineGame? {
    val provider = onlineSource ?: return null
    val page = onlinePage?.let { galProviderPage(provider, it) } ?: return null
    galDirectCatalog.firstOrNull { it.source == provider && it.pageUrl == page }?.let { native ->
        return native.copy(title = title,
            cover = if (GalMetadataField.COVER in lockedMetadata) cover else cover ?: native.cover,
            artwork = if (GalMetadataField.ARTWORK in lockedMetadata) artwork else artwork ?: native.artwork,
            synopsis = if (GalMetadataField.SYNOPSIS in lockedMetadata) synopsis else synopsis.ifBlank { native.synopsis },
            bangumiId = bangumiId, vndbId = vndbId, aliases = aliases)
    }
    val pageId = page.toHttpUrlOrNull()?.pathSegments?.lastOrNull(String::isNotBlank) ?: return null
    val key = when (provider) {
        GalSource.KUNGAL -> "kungal:$pageId"
        GalSource.GALZY -> "galzy:$pageId"
        GalSource.CNGAL -> "cngal:$pageId"
        GalSource.NEXTMOE -> "nextmoe:$pageId"
        GalSource.SHIONLIB -> "shionlib:$pageId"
        GalSource.TOUCHGAL -> "touchgal:$pageId"
        GalSource.SAKUGAL -> "sakugal:${galSakuGalPageId(page) ?: return null}"
        GalSource.BANGUMI -> "bangumi:$pageId"
        GalSource.VNDB -> "vndb:$pageId"
        GalSource.YMGAL -> "ymgal:${pageId.removePrefix("GA")}"
        GalSource.TWO_D_FAN -> "2dfan:$pageId"
        GalSource.ITCH -> "itch:$page"
        GalSource.AUTHOR -> id.removePrefix("${provider.name}:")
    }
    return GalOnlineGame(key, provider, title, page, cover, artwork, synopsis, browserPlayable,
        aliases = aliases, bangumiId = bangumiId, vndbId = vndbId)
}
