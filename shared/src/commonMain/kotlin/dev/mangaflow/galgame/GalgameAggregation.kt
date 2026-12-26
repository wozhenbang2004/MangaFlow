package dev.mangaflow.galgame

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class GalCatalogGroup(val id: String, val origins: List<GalOnlineGame>) {
    val main: GalOnlineGame get() = origins.first()
    fun stageGame(): GalGame = main.asGame().copy(
        id = id,
        cover = origins.firstNotNullOfOrNull { it.cover },
        artwork = origins.firstNotNullOfOrNull { it.artwork },
    )
}

internal fun groupGalCatalog(games: List<GalOnlineGame>): List<GalCatalogGroup> {
    // Normalize once per incoming row. Both maps keep null for an ambiguous association,
    // even if a later row repeats one of the competing IDs. As before, all origins contribute
    // identity evidence before duplicate stage IDs are dropped.
    val vndbByBangumi = mutableMapOf<Int, String?>()
    val bangumiByVndb = mutableMapOf<String, Int?>()
    val normalized = games.map { game ->
        val vndb = normalizedGalVndbId(game.vndbId)
        val bangumi = game.bangumiId
        if (vndb != null && bangumi != null) {
            if (bangumi !in vndbByBangumi) vndbByBangumi[bangumi] = vndb
            else if (vndbByBangumi[bangumi] != vndb) vndbByBangumi[bangumi] = null
            if (vndb !in bangumiByVndb) bangumiByVndb[vndb] = bangumi
            else if (bangumiByVndb[vndb] != bangumi) bangumiByVndb[vndb] = null
        }
        vndb
    }
    val seen = mutableSetOf<String>()
    val groups = linkedMapOf<String, MutableList<GalOnlineGame>>()
    games.forEachIndexed { index, game ->
        val stageId = game.stageId
        if (!seen.add(stageId)) return@forEachIndexed
        val vndb = normalized[index] ?: game.bangumiId?.let(vndbByBangumi::get)
        val ambiguous = vndb != null && vndb in bangumiByVndb && bangumiByVndb[vndb] == null
        val id = when {
            vndb != null && ambiguous && game.bangumiId != null -> "work:$vndb:bgm:${game.bangumiId}"
            vndb != null && !ambiguous -> "work:$vndb"
            game.bangumiId != null -> "work:bgm:${game.bangumiId}"
            else -> stageId
        }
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
    if (stageId == other.stageId) return true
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
)

internal suspend fun browseRelatedGalSources(
    context: PlatformContext,
    game: GalOnlineGame,
    sources: List<GalSource>,
    onResult: (GalSource, GalRelatedResults) -> Unit,
) = coroutineScope {
    sources.distinct().filterNot { it == game.source }.forEach { source ->
        launch {
            val result = withContext(Dispatchers.Default) { readRelatedGalSource(context, game, source) }
            onResult(source, result)
        }
    }
}

private suspend fun readRelatedGalSource(context: PlatformContext, game: GalOnlineGame, source: GalSource): GalRelatedResults {
    val vndb = normalizedGalVndbId(game.vndbId)
    if (source in setOf(GalSource.NEXTMOE, GalSource.SHIONLIB) && vndb != null) {
        val exact = try {
            withGalSourceRequest(source) {
                withTimeoutOrNull(10_000L) {
                    if (source == GalSource.NEXTMOE) readGalNextMoeGame(context, vndb) else readGalShionlibGame(context, vndb)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (exact != null && exact.source == source && galProviderPage(source, exact.pageUrl) != null && game.sameGalWork(exact)) {
            return GalRelatedResults(confirmed = listOf(exact))
        }
    }
    val titleKeys = game.titleKeys()
    val terms = (listOf(game.title) + game.aliases).map(String::trim).filter(String::isNotEmpty).distinct().take(2)
    val matches = linkedMapOf<String, GalOnlineGame>()
    var error: String? = null
    var successfulSearch = false
    for (term in terms) {
        val result = browseGalSource(context, source, term)
        if (result.error == null) successfulSearch = true else error = result.error
        val useful = result.games.filter { other ->
            game.sameGalWork(other) || (!game.galCatalogIdentityConflict(other) && other.titleKeys().any(titleKeys::contains))
        }
        useful.forEach { other -> matches.getOrPut(other.stageId) { other } }
        if (matches.values.any(game::sameGalWork)) break
    }

    // The forum's search lists omit foreign IDs. Read the native work before declaring a match.
    val enriched = if (source == GalSource.KUNGAL && (vndb != null || game.bangumiId != null)) {
        matches.values.take(3).map { candidate ->
            try {
                withGalSourceRequest(source) {
                    withTimeoutOrNull(8_000L) { loadGalKungalDetail(context, candidate) }
                } ?: candidate
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                candidate
            }
        }
    } else matches.values.toList()
    val (confirmed, candidates) = enriched.filterNot(game::galCatalogIdentityConflict).partition(game::sameGalWork)
    return GalRelatedResults(confirmed.take(4), candidates.take(5), error.takeUnless { successfulSearch })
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
