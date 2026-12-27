package dev.mangaflow.ui

import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.BANGUMI_API
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.galgame.GalCatalogReference
import dev.mangaflow.galgame.GalGame
import dev.mangaflow.galgame.GalOnlineGame
import dev.mangaflow.galgame.GalSource
import dev.mangaflow.galgame.NEXT_MOE_SOURCE
import dev.mangaflow.galgame.browseGalVndb
import dev.mangaflow.galgame.browseGalYmgal
import dev.mangaflow.galgame.galCatalogIdentityConflict
import dev.mangaflow.galgame.galKungalWorkPageId
import dev.mangaflow.galgame.galNextMoePageId
import dev.mangaflow.galgame.galProviderPage
import dev.mangaflow.galgame.kungalOnlineGame
import dev.mangaflow.galgame.loadGal2DFanDetail
import dev.mangaflow.galgame.matchesCatalogPage
import dev.mangaflow.galgame.normalizedGalVndbId
import dev.mangaflow.galgame.parseNextMoeWork
import dev.mangaflow.galgame.readGalKungal
import dev.mangaflow.galgame.withGalCatalogHttp
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.PlatformContext
import kotlinx.datetime.LocalDate

// Keep only the provider identity. Never use a local title, directory, executable,
// note or search term to guess a match, even if the named catalogue is offline.
internal fun GalGame.agendaWork(disabled: Set<String>): GalOnlineGame? {
    val vndb = normalizedGalVndbId(vndbId)
    val bangumi = bangumiId?.takeIf { it > 0 }
    val primary = onlineSource?.takeIf { it in onlineGameSources || it == GalSource.KUNGAL }
    val ref = catalogReference ?: when {
        primary != null -> GalCatalogReference(primary, onlinePage ?: return null)
        vndb != null && GalSource.VNDB.name !in disabled -> GalCatalogReference(GalSource.VNDB, "https://vndb.org/$vndb")
        bangumi != null && GalSource.BANGUMI.name !in disabled ->
            GalCatalogReference(GalSource.BANGUMI, "https://bgm.tv/subject/$bangumi")
        else -> return null
    }
    if (ref.source.name in disabled) return null
    val page = galProviderPage(ref.source, ref.page)?.trimEnd('/') ?: return null
    // Native work paths here are ASCII. In particular, an encoded path segment
    // must never fall through to a catalogue's free-text search.
    if ('?' in page || '#' in page || '%' in page) return null
    val code = page.substringAfterLast('/')
    val key = when (ref.source) {
        GalSource.VNDB -> "vndb:$code"
        GalSource.BANGUMI -> "bangumi:$code"
        GalSource.NEXTMOE -> "nextmoe:$code"
        GalSource.YMGAL -> "ymgal:${code.removePrefix("GA")}"
        GalSource.TWO_D_FAN -> "2dfan:$code"
        GalSource.KUNGAL -> "kungal:$code"
        else -> return null
    }
    val work = GalOnlineGame(key, ref.source, ref.source.title, page,
        vndbId = vndb ?: code.takeIf { ref.source == GalSource.VNDB },
        bangumiId = bangumi ?: code.toIntOrNull()?.takeIf { ref.source == GalSource.BANGUMI })
    // An explicitly replaced catalogue link can legitimately keep the original library id.
    // For an inferred link, a conflicting native identity is still a hard stop.
    if (catalogReference == null && id.startsWith("${ref.source.name}:") && id != work.stageId) return null
    return work.takeIf { it.hasAgendaIdentity() }
}

private fun GalOnlineGame.hasAgendaIdentity() = when (source) {
    GalSource.KUNGAL -> galKungalWorkPageId(pageUrl)?.let { key == "kungal:$it" } == true
    else -> matchesCatalogPage()
}

// Read just the primary catalogue record. The full detail request also asks for
// persons, cast and related works, none of which is needed for a release date.
private suspend fun GalOnlineGame.bangumiRelease(context: PlatformContext): GalOnlineGame {
    val id = checkNotNull(bangumiId).toString()
    val routes = DownloadRoutingStore.get(context)
    val route = routes.sourceSnapshot("galgame-bangumi")
    val url = BANGUMI_API.newBuilder().addPathSegment("subjects").addPathSegment(id).build()
    val http = AnimeHttp(BANGUMI_PROVIDER, route)
    try {
        val response = http.request(url, AnimeSourceStage.METADATA, sameOriginRedirects = true)
        check(response.url.encodedPath.trimEnd('/') == url.encodedPath.trimEnd('/'))
        val row = JSONObject(response.text)
        check(row.optString("id") == id && row.optString("type") == "4")
        check(routes.sourceSnapshot("galgame-bangumi") == route)
        return copy(released = row.optString("date"))
    } finally {
        http.close()
    }
}

// These providers can encode a whole month or year as the first day. Require
// their original precision field, including for a genuine first-of-month date.
private suspend fun GalOnlineGame.kungalRelease(context: PlatformContext): GalOnlineGame {
    val id = checkNotNull(galKungalWorkPageId(pageUrl))
    val url = animePublicUrl("https://www.kungal.com/api/v1/works").newBuilder().addPathSegment(id)
        .addQueryParameter("include_nsfw", "false").build()
    return readGalKungal(context, url, AnimeSourceStage.METADATA) { row ->
        check(row.optString("object") == "work" && row.optString("id") == id)
        val result = checkNotNull(kungalOnlineGame(row))
        result.withReleasePrecision(row)
    }
}

private suspend fun GalOnlineGame.nextMoeRelease(context: PlatformContext): GalOnlineGame {
    val id = checkNotNull(galNextMoePageId(pageUrl))
    val url = animePublicUrl("https://api.nextmoe.dev/v2/catalog/works").newBuilder().addPathSegment(id)
        .addQueryParameter("include", "titles,refs").addQueryParameter("nsfw", "false")
        .addQueryParameter("spoiler", "none").build()
    return withGalCatalogHttp(context, NEXT_MOE_SOURCE) { http ->
        val row = http.json(url, AnimeSourceStage.METADATA, sameOriginRedirects = true)
        check(row.optString("id") == id)
        val result = checkNotNull(parseNextMoeWork(row))
        result.withReleasePrecision(row)
    }
}

private fun GalOnlineGame.withReleasePrecision(row: JSONObject): GalOnlineGame {
    val digits = when (row.optString("release_date_precision")) {
        "day" -> 10
        "month" -> 7
        "year" -> 4
        else -> return copy(released = null)
    }
    return copy(released = released?.take(digits))
}

/** Keep the provider's actual precision. Never make the first of a month into an event. */
internal class AgendaReleaseDate private constructor(val value: String, val day: LocalDate?) {
    val label: String get() = when (value.length) {
        4 -> "${value} 年"
        7 -> "${value.take(4)} 年 ${value.takeLast(2).toInt()} 月"
        else -> value
    }

    companion object {
        fun parse(value: String): AgendaReleaseDate? {
            val candidate = when (value.length) {
                4 -> "$value-01-01"
                7 -> "$value-01"
                10 -> value
                else -> return null
            }
            val date = runCatching { LocalDate.parse(candidate) }.getOrNull() ?: return null
            if (date.year !in 1..9999 || date.toString() != candidate) return null
            return AgendaReleaseDate(value, date.takeIf { value.length == 10 })
        }
    }
}

/** Only a successful, undated response retires a known date. Bad dates or another
 * work's record must leave the previously verified result available for retry. */
internal suspend fun GalOnlineGame.agendaRelease(context: PlatformContext): AgendaReleaseDate? {
    check(hasAgendaIdentity())
    val result = when (source) {
        GalSource.VNDB -> browseGalVndb(context, checkNotNull(vndbId)).single()
        GalSource.YMGAL -> browseGalYmgal(context, pageUrl.substringAfterLast('/')).single()
        GalSource.TWO_D_FAN -> loadGal2DFanDetail(context, this)
        GalSource.BANGUMI -> bangumiRelease(context)
        GalSource.KUNGAL -> kungalRelease(context)
        GalSource.NEXTMOE -> nextMoeRelease(context)
        else -> error("未关联发行资料")
    }
    check(result.stageId == stageId && result.hasAgendaIdentity() && !galCatalogIdentityConflict(result))
    val date = result.released?.trim()?.takeIf(String::isNotEmpty) ?: return null
    return checkNotNull(AgendaReleaseDate.parse(date))
}
