package dev.mangaflow.galgame

import com.fleeksoft.ksoup.Ksoup
import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.anime.sources.text
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.MediaType.Companion.toMediaType
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody.Companion.toRequestBody
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val GALZY_NETWORK_SOURCE = "galgame-galzy"
private const val GALZY_WORK_KEY = "galzy:"
private val galzySite = animePublicUrl("https://www.galzy.moe/")
private val galzyWorkId = Regex("v[1-9][0-9]{0,9}")
private val galzyArchivePart = Regex("\\.part[0-9]+\\.(?:rar|7z|zip)$", RegexOption.IGNORE_CASE)
private val galzyDate = Regex("[0-9]{4}(?:-[0-9]{2}(?:-[0-9]{2})?)?")

// Published GalZY web API: apps/web/src/api/search.ts and src/markdown/openapi.md.
internal suspend fun browseGalGalzy(context: PlatformContext, query: String): List<GalOnlineGame> {
    val term = query.trim().take(100)
    if (term.isEmpty()) {
        // These exact titles and IDs are published on GalZY's own work pages.
        // The available files are loaded separately from the live file tree.
        return listOf(galzyOnlineGame("v34", "星之梦"), galzyOnlineGame("v67", "寒蝉鸣泣之时"))
    }
    val url = galzySite.newBuilder().addPathSegments("api/search").addQueryParameter("q", term).build()
    return withGalzyClient(context) { client ->
        val response = galzyJson(client, url)
        val hits = response.optJSONArray("hits") ?: error("GalZY 没有返回搜索列表。")
        hits.objects().mapNotNull { hit ->
            val id = hit.optString("id").takeIf(galzyWorkId::matches) ?: return@mapNotNull null
            val title = galzySearchTitle(hit) ?: return@mapNotNull null
            val images = hit.optJSONObject("images")
            if ((images?.optDouble("c_sexual_avg") ?: 0.0) >= 1.0) return@mapNotNull null
            val cover = images?.optString("imageUrl").orEmpty()
                .ifBlank { images?.optString("imageurl").orEmpty() }
                .ifBlank { images?.optString("url").orEmpty() }
                .takeIf { it.length in 1..2048 }
                ?.let { runCatching { animePublicUrl(it).toString() }.getOrNull() }
            val titles = hit.optJSONArray("titles_obj")?.objects().orEmpty().mapNotNull { name ->
                name.text("title").take(200).takeIf(String::isNotEmpty)?.let {
                    GalWorkTitle(it, name.text("lang").take(20).takeIf(String::isNotEmpty))
                }
            }.distinct().take(18)
            val tags = hit.optJSONArray("tag_names")?.let { rows ->
                (0 until rows.length()).mapNotNull { index ->
                    rows.optString(index).trim().take(60).takeIf(String::isNotEmpty)
                }.distinct().take(20)
            }.orEmpty()
            val rating = hit.optDouble("rating").takeIf { it in 1.0..100.0 }
            val votes = hit.optInt("votecount").takeIf { it > 0 }
            val score = if (rating != null && votes != null) GalWorkScore("GalZY", rating, 100, votes, note = "索引聚合评分") else null
            val language = hit.text("olang").take(20).takeIf(String::isNotEmpty)
            val synopsis = galzySynopsis(hit.text("description"))
            val art = cover?.let {
                val height = images?.optInt("height") ?: 0
                val landscape = height > 0 && (images?.optInt("width") ?: 0) > height
                val kind = if (landscape) GalWorkImageKind.ARTWORK else GalWorkImageKind.COVER
                GalWorkImage(it, kind, source = "GalZY")
            }
            galzyOnlineGame(id, title, cover, synopsis).copy(
                artwork = art?.takeIf { it.kind == GalWorkImageKind.ARTWORK }?.url,
                aliases = normalizedGalAliases(titles.map(GalWorkTitle::name).filterNot { it == title }),
                released = hit.text("released_first").takeIf(galzyDate::matches),
                info = GalWorkInfo(tags = tags),
                profile = GalWorkProfile(
                    titles = titles,
                    descriptions = listOfNotNull(synopsis.takeIf(String::isNotEmpty)?.let { GalWorkDescription(it, source = "GalZY") }),
                    facts = listOfNotNull(language?.let { GalWorkFact("原始语言", it) }),
                    images = listOfNotNull(art),
                    tags = tags.map { GalWorkTag(it) },
                    scores = listOfNotNull(score),
                ),
            )
        }.distinctBy(GalOnlineGame::key).take(28)
    }
}

// cron/service.ts indexes titles_obj and titles, with no scalar title column.
private fun galzySearchTitle(hit: JSONObject): String? {
    val names = hit.optJSONArray("titles_obj")?.objects().orEmpty()
    val localized = names.firstOrNull {
        it.optString("lang").startsWith("zh", ignoreCase = true) && it.optString("title").isNotBlank()
    }?.optString("title")
    val titles = hit.optJSONArray("titles")
    val title = localized ?: names.firstOrNull { it.optString("title").isNotBlank() }?.optString("title")
        ?: (0 until (titles?.length() ?: 0)).firstNotNullOfOrNull { index ->
            titles?.optString(index)?.takeIf(String::isNotBlank)
        }
        ?: hit.optString("alias").takeIf(String::isNotBlank)
    return title?.trim()?.take(160)
}

private fun galzyOnlineGame(id: String, title: String, cover: String? = null, synopsis: String = "") =
    GalOnlineGame(
        key = "$GALZY_WORK_KEY$id",
        source = GalSource.GALZY,
        title = title,
        pageUrl = galzyPage(id),
        cover = cover,
        synopsis = synopsis,
        vndbId = id,
    )

private fun galzyPage(id: String) = galzySite.newBuilder().addPathSegment(id).build().toString()

private fun galzyEntryId(game: GalOnlineGame): String? {
    if (game.source != GalSource.GALZY) return null
    val page = galProviderPage(GalSource.GALZY, game.pageUrl)?.toHttpUrlOrNull() ?: return null
    if (page.query != null || page.fragment != null) return null
    val id = page.pathSegments.firstOrNull()?.takeIf(galzyWorkId::matches) ?: return null
    return id.takeIf { game.key == "$GALZY_WORK_KEY$id" && (game.vndbId == null || game.vndbId == id) }
}

internal suspend fun readGalGalzyDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame? {
    val id = galzyEntryId(game) ?: return null
    return withGalzyClient(context) { client ->
        val data = galzyGameData(client, id)
        withContext(Dispatchers.Default) {
            val original = data.text("title").takeIf { it != "null" && it.isNotEmpty() }?.take(200)
            val aliases = normalizedGalAliases(game.aliases + data.text("alias").split(", ") + listOfNotNull(original))
                .filterNot { it == game.title }
            val synopsis = galzySynopsis(data.text("description")).ifBlank { game.synopsis }
            val descriptions = listOfNotNull(synopsis.takeIf(String::isNotEmpty)?.let { GalWorkDescription(it, source = "GalZY") })
            val titles = buildList {
                addAll(game.profile.titles)
                if (original != null && none { it.name == original }) add(GalWorkTitle(original, role = "原标题"))
                aliases.filter { alias -> none { title -> title.name == alias } }.forEach { add(GalWorkTitle(it, role = "别名")) }
            }.take(24)
            game.copy(
                synopsis = synopsis,
                aliases = aliases,
                vndbId = id,
                profile = game.profile.copy(
                    titles = titles,
                    descriptions = descriptions.ifEmpty { game.profile.descriptions },
                    links = (game.profile.links + GalWorkLink("VNDB", "https://vndb.org/$id")).distinctBy { it.url },
                ),
            )
        }
    }
}

private fun galzySynopsis(raw: String): String = raw.take(16_384).takeIf(String::isNotEmpty)
    ?.let { Ksoup.parse(it).text().take(2_000) }.orEmpty()

internal fun galzyKey(file: GalzyFilePointer): String = "$GALZY_WORK_KEY${file.workId}:${file.path}"

internal suspend fun loadGalGalzyReleases(context: PlatformContext, game: GalOnlineGame): List<GalOnlineRelease> {
    val id = galzyEntryId(game) ?: return emptyList()
    return withGalzyClient(context) { client ->
        galzyPublishedFiles(client, id).mapNotNull { row ->
            val file = row.pointer
            val platform = galzyFilePlatform(file.fileName)?.takeIf { it.canDownloadGalFile(file.fileName) }
                ?: return@mapNotNull null
            val platformName = if (platform == GalDownloadPlatform.ANDROID) "Android" else "Windows"
            GalOnlineRelease(label = file.fileName, url = galzyPage(id), galzyFile = file,
                edition = GalWorkEdition(
                    id = galzyKey(file), title = file.fileName, platforms = listOf(platformName), kind = row.format,
                    notes = listOfNotNull(row.size?.let { "$it 字节" }),
                ),
            )
        }
    }
}

internal suspend fun resolveGalGalzyDownload(context: PlatformContext, file: GalzyFilePointer): GalDirectDownload? {
    if (!galzyWorkId.matches(file.workId) || !galzyPathMatchesName(file.path, file.fileName)) return null
    val targetPlatform = galzyFilePlatform(file.fileName) ?: return null
    if (!targetPlatform.canDownloadGalFile(file.fileName)) return null
    return try {
        withGalzyClient(context) { client ->
            // Only sign the exact file still listed under this work. This is the
            // request envelope used by the publisher's own download button.
            check(galzyPublishedFiles(client, file.workId).any { it.pointer == file }) { "GalZY 的文件列表已经更新。" }
            val url = galzySite.newBuilder().addPathSegments("api/_bff")
                .addPathSegment("game.dwAcConst").build()
            val body = JSONObject().put("data", JSONObject().put("path", file.path).put("game_id", file.workId))
            val response = galzyJson(client, url, body)
            val rawUrl = response.optString("raw_url").trim()
            check(response.optBoolean("success") && rawUrl.length in 1..8192) { "GalZY 没有返回下载地址。" }
            check(animePublicUrl(rawUrl).port == 443) { "GalZY 返回了不支持的文件地址。" }
            GalDirectDownload(
                label = file.fileName,
                url = rawUrl,
                fileName = file.fileName,
                platform = targetPlatform,
                keyHint = galzyKey(file),
            ).also { check(it.isUsable()) { "所选文件不适用于当前设备。" } }
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        // The caller can offer the work's canonical page if the same-origin
        // public button is unavailable to an external client.
        null
    }
}

private suspend fun galzyGameData(client: NetworkClient, id: String): JSONObject {
    val url = galzySite.newBuilder().addPathSegments("api/game").addQueryParameter("vid", id).build()
    val response = galzyJson(client, url)
    check(response.optInt("code") == 200) { "GalZY 没有提供这个作品的详情。" }
    val data = response.optJSONObject("data") ?: error("GalZY 没有提供这个作品的详情。")
    check(data.optString("vid") == id) { "GalZY 返回了其他作品的资料。" }
    return data
}

private data class GalzyPublishedFile(val pointer: GalzyFilePointer, val size: Long?, val format: String?)

private suspend fun galzyPublishedFiles(client: NetworkClient, id: String): List<GalzyPublishedFile> {
    val data = galzyGameData(client, id)
    val tree = data.optJSONArray("filelist") ?: error("GalZY 的文件列表暂不可用。")
    val files = mutableListOf<GalzyPublishedFile>()
    var remainingNodes = 600
    fun collect(nodes: JSONArray, depth: Int) {
        if (depth > 8) return
        for (entry in nodes.objects()) {
            if (files.size >= 60 || remainingNodes-- <= 0) return
            when (entry.optString("type")) {
                "folder" -> if (!entry.optBoolean("volumes")) {
                    entry.optJSONArray("children")?.let { collect(it, depth + 1) }
                }
                "file" -> {
                    val path = entry.optString("id")
                    val name = entry.optString("name")
                    if (galzyPathMatchesName(path, name) && galzyFilePlatform(name) != null) {
                        files += GalzyPublishedFile(
                            GalzyFilePointer(id, path, name),
                            entry.optLong("size").takeIf { it > 0L },
                            entry.text("format").take(24).takeIf(String::isNotEmpty),
                        )
                    }
                }
            }
        }
    }
    collect(tree, 0)
    return files.distinctBy { galzyKey(it.pointer) }
}

private fun galzyPathMatchesName(path: String, name: String): Boolean {
    if (name.length !in 1..160 || name.isBlank() ||
        name.any { it.isISOControl() || it in "\\/:*?\"<>|" } || galzyArchivePart.containsMatchIn(name)) return false
    if (path.length !in 1..2048 || path.any { it.isISOControl() || it == '\\' || it == ':' }) return false
    return path.substringAfterLast('/') == name && path.split('/').none { it.isEmpty() || it == "." || it == ".." }
}

private fun galzyFilePlatform(name: String): GalDownloadPlatform? {
    val lower = name.lowercase()
    return when (lower.substringAfterLast('.', "")) {
        "apk" -> GalDownloadPlatform.ANDROID
        "exe", "msi" -> GalDownloadPlatform.WINDOWS
        "zip", "7z", "rar" -> {
            val desktop = listOf("windows", "win32", "win64", "pc端", "pc版", "pc电脑", "电脑端").any { it in lower }
            val android = "android" in lower || "安卓" in lower
            when {
                desktop && !android -> GalDownloadPlatform.WINDOWS
                android && !desktop -> GalDownloadPlatform.ANDROID
                else -> null
            }
        }
        else -> null
    }
}

private suspend fun galzyJson(client: NetworkClient, url: HttpUrl, payload: JSONObject? = null): JSONObject {
    val request = Request.Builder().url(url).header("Accept", "application/json")
    if (payload != null) request.post(payload.toString().toRequestBody("application/json".toMediaType()))
    val response = client.execute(request.build(), maximumBytes = 2L * 1024 * 1024)
    check(response.isSuccessful) {
        when (response.code) {
            403 -> "GalZY 当前要求通过原站访问。"
            429 -> "GalZY 请求过于频繁，请稍后重试。"
            else -> "GalZY 未能加载（HTTP ${response.code}）。"
        }
    }
    return withContext(Dispatchers.Default) { JSONObject(response.text()) }
}

private suspend fun <T : Any> withGalzyClient(context: PlatformContext, body: suspend (NetworkClient) -> T): T {
    val routing = DownloadRoutingStore.get(context)
    val route = routing.sourceSnapshot(GALZY_NETWORK_SOURCE)
    return withTimeoutOrNull(15_000L) {
        val client = NetworkClient(route = route)
        try {
            val result = body(client)
            check(routing.sourceSnapshot(GALZY_NETWORK_SOURCE) == route) { "网络线路已变更，请重新加载 GalZY。" }
            result
        } finally {
            client.close()
        }
    } ?: error("GalZY 连接超时，请稍后重试。")
}
