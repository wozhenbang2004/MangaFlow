package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.AnimeSourceStage
import dev.mangaflow.anime.sources.BANGUMI_API
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.anime.sources.bangumiCover
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.requiredArray
import dev.mangaflow.anime.sources.text
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class GalMetadata(
    val id: Int,
    val title: String,
    val originalTitle: String,
    val synopsis: String,
    val coverUrl: String?,
    val releaseDate: String?,
) {
    val sourceUrl: String get() = "https://bgm.tv/subject/$id"
}

private const val GAME_SUBJECT_TYPE = 4
private const val GAME_METADATA_SOURCE = "galgame-bangumi"
private val bangumiReleaseDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

internal suspend fun browseGalBangumi(context: PlatformContext, query: String): List<GalOnlineGame> =
    searchGalMetadata(context, query).map { match ->
        GalOnlineGame(
            key = "bangumi:${match.id}", source = GalSource.BANGUMI, title = match.title,
            pageUrl = match.sourceUrl, cover = match.coverUrl, synopsis = match.synopsis,
            aliases = listOf(match.originalTitle).filter { it.isNotBlank() && it != match.title },
            bangumiId = match.id, released = match.releaseDate,
        )
    }

/** Public candidate lookup. Only the user's explicit selection can associate a local game. */
internal suspend fun searchGalMetadata(context: PlatformContext, query: String): List<GalMetadata> {
    val keyword = query.trim()
    if (keyword.isEmpty()) return emptyList()
    require(keyword.length <= 200) { "请输入不超过 200 字的游戏标题。" }

    val routes = DownloadRoutingStore.get(context)
    val route = routes.sourceSnapshot(GAME_METADATA_SOURCE)
    val url = BANGUMI_API.newBuilder().addPathSegments("search/subjects")
        .addQueryParameter("limit", "20").build()
    val payload = JSONObject().put("keyword", keyword)
        .put("filter", JSONObject().put("type", JSONArray(listOf(GAME_SUBJECT_TYPE))))

    return withTimeoutOrNull(15_000L) {
        // Share Bangumi's application user agent and anonymous HTTP handling. The
        // route belongs to this operation and does not depend on anime settings.
        val http = AnimeHttp(BANGUMI_PROVIDER, route)
        try {
            val response = http.json(url, AnimeSourceStage.METADATA, method = "POST", payload = payload)
            val candidates = withContext(Dispatchers.Default) {
                if (response.optInt("total", -1) == 0 && response.isNull("data")) emptyList()
                else response.requiredArray("data", GAME_METADATA_SOURCE, AnimeSourceStage.METADATA)
                    .objects().mapNotNull(::gameMetadata).distinctBy(GalMetadata::id)
            }
            check(routes.sourceSnapshot(GAME_METADATA_SOURCE) == route) { "网络线路已变更，请重新搜索 Bangumi。" }
            candidates
        } finally {
            http.close()
        }
    } ?: error("Bangumi 游戏资料搜索超时，请稍后重试。")
}

private fun gameMetadata(item: JSONObject): GalMetadata? {
    if (item.optString("type").toIntOrNull() != GAME_SUBJECT_TYPE) return null
    val id = item.optString("id").toIntOrNull()?.takeIf { it > 0 } ?: return null
    val title = item.text("name_cn", "name").takeIf(String::isNotBlank) ?: return null
    return GalMetadata(
        id = id,
        title = title,
        originalTitle = item.text("name"),
        synopsis = Ksoup.parse(item.text("summary")).text(),
        coverUrl = bangumiCover(item.optJSONObject("images")).takeIf(String::isNotBlank),
        releaseDate = item.text("date").takeIf(bangumiReleaseDate::matches),
    )
}
