package dev.mangaflow.anime.sources

import dev.mangaflow.anime.AnimeEpisodeKind
import dev.mangaflow.anime.AnimeSourceCatalog
import dev.mangaflow.anime.AnimeSourceEpisode
import dev.mangaflow.anime.AnimeSourceTitle
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.identity
import kotlinx.coroutines.CancellationException

/** Keep public source directories across restarts. Opaque source tickets stay in memory. */
internal class AnimeSourceCatalogueCache(private val cache: AnimeMetadataCache) {
    suspend fun read(title: AnimeSourceTitle, revision: String, route: DownloadRouteSnapshot): AnimeSourceCatalog? {
        val document = cache.read(key(title, revision, route)) ?: return null
        return try {
            val root = JSONObject(document.text)
            val cachedTitle = decodeCachedAnimeSourceTitle(title.sourceId, revision, root.getJSONObject("title"))
            if (cachedTitle.id != title.id || cachedTitle.url != title.url) return null
            val episodes = root.getJSONArray("episodes")
            AnimeSourceCatalog(cachedTitle, (0 until episodes.length()).map { index ->
                val row = episodes.getJSONObject(index)
                AnimeSourceEpisode(row.getString("id"), row.getString("title"), row.getString("url"),
                    row.optDouble("number").takeIf { it.isFinite() }, AnimeEpisodeKind.valueOf(row.getString("kind")),
                    row.getString("group"), row.getString("edition"), row.optString("playback", null),
                    row.optInt("season").takeIf { it > 0 })
            }, description = root.optString("description"), sameWorkRoutes = root.optBoolean("sameWorkRoutes"))
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            null
        }
    }

    suspend fun write(catalog: AnimeSourceCatalog, revision: String, route: DownloadRouteSnapshot, generation: Long) {
        if (catalog.notice != null || catalog.episodes.isEmpty() || catalog.episodes.any { !publicDirectoryRow(it) }) return
        val text = JSONObject().put("title", encodeCachedAnimeSourceTitle(catalog.title))
            .put("description", catalog.description).put("sameWorkRoutes", catalog.sameWorkRoutes)
            .put("episodes", JSONArray(catalog.episodes.map { row ->
                JSONObject().put("id", row.id).put("title", row.title).put("url", row.url).put("number", row.number)
                    .put("kind", row.kind.name).put("group", row.group).put("edition", row.edition)
                    .put("playback", row.playbackData).put("season", row.catalogueSeason)
            })).toString()
        cache.write(key(catalog.title, revision, route), text, generation)
    }

    private fun publicDirectoryRow(row: AnimeSourceEpisode): Boolean {
        if (row.playbackData != null && row.playbackData != "automatic") return false
        val url = runCatching { animeMediaUrl(row.url) }.getOrNull() ?: return false
        val address = url.queryParameter("url")?.let { runCatching { animeMediaUrl(it) }.getOrNull() } ?: url
        return animeContentIdentity(address.toString()) == address.toString()
    }

    private fun key(title: AnimeSourceTitle, revision: String, route: DownloadRouteSnapshot): String =
        "source-catalogue:v1:" + animeHash(JSONArray(listOf(title.sourceId, revision, route.identity(), title.id, title.url)).toString())
}

internal fun encodeCachedAnimeSourceTitle(item: AnimeSourceTitle): JSONObject = JSONObject()
    .put("id", item.id).put("title", item.title).put("url", item.url).put("cover", item.coverUrl)
    .put("year", item.year).put("count", item.episodeCount).put("externalIds", JSONObject(item.externalIds))
    .put("update", item.updateText).put("rating", item.ratingText)

internal fun decodeCachedAnimeSourceTitle(sourceId: String, revision: String, row: JSONObject): AnimeSourceTitle {
    val id = row.getString("id")
    val title = row.getString("title")
    val url = row.getString("url")
    require(id.isNotBlank() && title.isNotBlank() && url.isNotBlank())
    val ids = row.getJSONObject("externalIds")
    return AnimeSourceTitle(
        sourceId = sourceId, id = id, title = title, url = url, coverUrl = row.getString("cover"),
        year = if (row.isNull("year")) null else row.getInt("year"),
        episodeCount = if (row.isNull("count")) null else row.getInt("count"),
        externalIds = ids.keys().asSequence().associateWith(ids::getString),
        updateText = row.getString("update"), ratingText = row.getString("rating"), sourceRevision = revision,
    )
}
