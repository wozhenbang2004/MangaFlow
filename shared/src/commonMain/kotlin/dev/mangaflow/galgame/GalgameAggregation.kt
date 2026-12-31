package dev.mangaflow.galgame

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.mangaflow.experience.ExperiencePolicyStore
import kotlinx.coroutines.withTimeoutOrNull

internal data class GalCatalogGroup(val id: String, val origins: List<GalOnlineGame>) {
    val main: GalOnlineGame get() = origins.first()
    fun stageGame(images: GalCoverImages = galCoverImages(main, origins, null), favorite: Boolean = false): GalGame =
        main.asGame(id, images.cover, images.artwork, favorite)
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
    for (game in games) links.observe(game.catalogVndbId, game.bangumiId)
    val seen = mutableSetOf<String>()
    val groups = linkedMapOf<String, MutableList<GalOnlineGame>>()
    for (game in games) {
        val stageId = game.stageId
        if (!seen.add(stageId)) continue
        val id = links.key(game.catalogVndbId, game.bangumiId) ?: stageId
        groups.getOrPut(id) { mutableListOf() }.add(game)
    }
    return groups.map { (id, rows) ->
        if (rows.size > 1) rows.sortBy { it.source.ordinal }
        GalCatalogGroup(id, rows)
    }
}

internal fun GalOnlineGame.galCatalogIdentityConflict(other: GalOnlineGame): Boolean {
    val leftVndb = catalogVndbId
    val rightVndb = other.catalogVndbId
    return (leftVndb != null && rightVndb != null && leftVndb != rightVndb) ||
        (bangumiId != null && other.bangumiId != null && bangumiId != other.bangumiId)
}

internal fun GalOnlineGame.sameGalWork(other: GalOnlineGame): Boolean {
    if (stageId == other.stageId) return pageUrl == other.pageUrl && !galCatalogIdentityConflict(other)
    val vndb = catalogVndbId
    return !galCatalogIdentityConflict(other) &&
        ((vndb != null && vndb == other.catalogVndbId) || (bangumiId != null && bangumiId == other.bangumiId))
}

internal fun GalOnlineGame.lookupNames(): List<String> =
    (listOf(title) + aliases + profile.titles.map(GalWorkTitle::name)).map(String::trim)
        .filter(String::isNotEmpty).distinctBy { it.lowercase() }

private fun GalOnlineGame.titleKeys(): Set<String> = lookupNames().mapNotNullTo(mutableSetOf()) { name ->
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
    keyword: String = game.title, refresh: Boolean = false,
): GalRelatedResults = withContext(Dispatchers.Default) {
    val vndb = normalizedGalVndbId(game.vndbId)
    val titleKeys = game.titleKeys()
    val term = keyword.trim()
    if (term.isEmpty() || term !in game.lookupNames()) return@withContext GalRelatedResults(hint = "请重新选择查询名。")
    val reason = source.queryHint(term)
    val runtime = ExperiencePolicyStore.get(context).state.value.runtime
    val route = source.routeRevision()
    fun current() = owner === touchGalSessionChanges.value && source.routeRevision() == route
    val matches = linkedMapOf<String, GalOnlineGame>()
    var error: String? = null
    var needsAuthorization = false
    var accessDenied = false
    var connectionIssue = false
    try {
        val finished = withTimeoutOrNull(runtime.galIdentityBudgetSeconds.toLong() * 1_000L) {
            if (source in setOf(GalSource.NEXTMOE, GalSource.SHIONLIB) && vndb != null) {
                val exact = try {
                    withTimeoutOrNull(runtime.galIdentityReadSeconds.toLong() * 1_000L) {
                        withGalSourceRequest(source, owner) {
                            if (!current()) return@withGalSourceRequest emptyList<GalOnlineGame>()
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
                    accessDenied = failure.galAccessDenied()
                    null
                }
                // Only a completed negative lookup permits a second query by name.
                // Do not submit a title after an access challenge, timeout or rate limit.
                if (error != null) return@withTimeoutOrNull true
                if (exact != null && exact.source == source && exact.validWorkPage() && game.sameGalWork(exact)) {
                    matches[exact.stageId] = exact
                    return@withTimeoutOrNull true
                }
            }
            // Only the explicitly displayed name may leave the device. Other aliases
            // help compare responses locally, including translated titles from the profile.
            if (reason == null && current()) {
                val result = browseGalSource(context, source, term, refresh = refresh, owner = owner)
                if (result.error != null) {
                    error = result.error
                    needsAuthorization = result.needsAuthorization
                    accessDenied = result.accessDenied
                    connectionIssue = result.connectionIssue
                    return@withTimeoutOrNull true
                }
                for (other in result.games) {
                    if (other.source != source || !other.validWorkPage()) continue
                    if (game.sameGalWork(other) || (!game.galCatalogIdentityConflict(other) &&
                        other.titleKeys().any(titleKeys::contains))) matches.getOrPut(other.stageId) { other }
                }
            }
            // The forum search omits some foreign IDs. A failed enrichment is not a negative match.
            if (source == GalSource.KUNGAL && (vndb != null || game.bangumiId != null) && error == null) {
                for (candidate in matches.values.take(3)) {
                    if (game.sameGalWork(candidate)) continue
                    val detail = withTimeoutOrNull(runtime.galDetailReadSeconds.toLong() * 1_000L) {
                        withGalSourceRequest(source, owner) { if (current()) loadGalKungalDetail(context, candidate) else null }
                    }
                    if (detail == null || detail.stageId != candidate.stageId || detail.pageUrl != candidate.pageUrl ||
                        !detail.validWorkPage() || detail.galCatalogIdentityConflict(candidate)) {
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
        accessDenied = failure.galAccessDenied()
    }
    val (confirmed, candidates) = matches.values.filterNot(game::galCatalogIdentityConflict).partition(game::sameGalWork)
    val hint = reason.takeIf { confirmed.isEmpty() && error == null }
    if (needsAuthorization || accessDenied) GalRelatedResults(error = error,
        needsAuthorization = needsAuthorization, accessDenied = accessDenied)
    else GalRelatedResults(confirmed.take(4), candidates.take(5), error, hint,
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
