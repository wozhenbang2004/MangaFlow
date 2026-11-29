package dev.mangaflow.galgame

import dev.mangaflow.anime.sources.animePublicUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.MediaType.Companion.toMediaType
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody.Companion.toRequestBody
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val GALZY_NETWORK_SOURCE = "galgame-galzy"
private const val GALZY_WORK_KEY = "galzy:"
private val galzySite = animePublicUrl("https://www.galzy.moe/")
private val galzyWorkId = Regex("v[1-9][0-9]{0,9}")
private val galzyArchivePart = Regex("\\.part[0-9]+\\.(?:rar|7z|zip)$", RegexOption.IGNORE_CASE)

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
            galzyOnlineGame(id, title, cover, hit.optString("description").trim().take(400))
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
    )

private fun galzyPage(id: String) = galzySite.newBuilder().addPathSegment(id).build().toString()

internal fun galzyKey(file: GalzyFilePointer): String = "$GALZY_WORK_KEY${file.workId}:${file.path}"

internal suspend fun loadGalGalzyReleases(context: PlatformContext, game: GalOnlineGame): List<GalOnlineRelease> {
    val id = game.key.removePrefix(GALZY_WORK_KEY)
    if (game.source != GalSource.GALZY || !galzyWorkId.matches(id)) return emptyList()
    val currentPlatform = galzyDevicePlatform() ?: return emptyList()
    return withGalzyClient(context) { client ->
        galzyFilePointers(client, id).filter { galzyFilePlatform(it.fileName) == currentPlatform }.map { file ->
            GalOnlineRelease(
                label = file.fileName,
                url = galzyPage(id),
                galzyFile = file,
            )
        }
    }
}

internal suspend fun resolveGalGalzyDownload(context: PlatformContext, file: GalzyFilePointer): GalDirectDownload? {
    if (!galzyWorkId.matches(file.workId) || !galzyPathMatchesName(file.path, file.fileName)) return null
    val targetPlatform = galzyFilePlatform(file.fileName) ?: return null
    if (targetPlatform != galzyDevicePlatform()) return null
    return try {
        withGalzyClient(context) { client ->
            // Only sign the exact file still listed under this work. This is the
            // request envelope used by the publisher's own download button.
            check(galzyFilePointers(client, file.workId).any { it == file }) { "GalZY 的文件列表已经更新。" }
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

private suspend fun galzyFilePointers(client: NetworkClient, id: String): List<GalzyFilePointer> {
    val url = galzySite.newBuilder().addPathSegments("api/game").addQueryParameter("vid", id).build()
    val data = galzyJson(client, url).optJSONObject("data") ?: error("GalZY 没有提供这个作品的文件列表。")
    check(data.optString("vid") == id) { "GalZY 返回了其他作品的文件列表。" }
    val tree = data.optJSONArray("filelist") ?: error("GalZY 的文件列表暂不可用。")
    val files = mutableListOf<GalzyFilePointer>()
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
                        files += GalzyFilePointer(id, path, name)
                    }
                }
            }
        }
    }
    collect(tree, 0)
    return files.distinctBy(::galzyKey)
}

private fun galzyPathMatchesName(path: String, name: String): Boolean {
    if (name.length !in 1..160 || name.isBlank() ||
        name.any { it.isISOControl() || it in "\\/:*?\"<>|" } || galzyArchivePart.containsMatchIn(name)) return false
    if (path.length !in 1..2048 || path.any { it.isISOControl() || it == '\\' || it == ':' }) return false
    return path.substringAfterLast('/') == name && path.split('/').none { it.isEmpty() || it == "." || it == ".." }
}

private fun galzyDevicePlatform(): GalDownloadPlatform? = when (platformKind) {
    PlatformKind.DESKTOP -> GalDownloadPlatform.WINDOWS
    PlatformKind.ANDROID -> GalDownloadPlatform.ANDROID
    else -> null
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
