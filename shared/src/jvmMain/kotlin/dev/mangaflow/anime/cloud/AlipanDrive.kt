package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl

private const val ALI_API = "https://openapi.alipan.com"

private suspend fun NetworkClient.ali(path: String, payload: JSONObject? = null, access: String? = null): JSONObject {
    val request = Request.Builder().url(ALI_API + path).header("User-Agent", OPEN_AGENT)
    if (payload != null) request.post(RequestBody(payload.toString().encodeToByteArray(), "application/json"))
    if (access != null) request.header("Authorization", "Bearer $access")
    val reply = execute(request.build())
    if (reply.code == 401) throw DriveAuthRequired()
    if (reply.code == 429) error("阿里云盘请求过于频繁，请稍后再试")
    val data = runCatching { JSONObject(reply.text()) }.getOrNull()
    val code = data?.optString("code")
    if (code == "AccessTokenInvalid" || code == "AccessTokenExpired") throw DriveAuthRequired()
    check(reply.isSuccessful && data != null && (code.isNullOrEmpty() || code == "0")) {
        "阿里云盘未批准此操作，请检查文件、应用权限和账号权益（HTTP ${reply.code}）"
    }
    return data
}

private suspend fun NetworkClient.aliGrant(app: String, secret: String, code: String? = null,
    refresh: String = ""): OpenGrant {
    val request = JSONObject().put("client_id", app).put("client_secret", secret)
    if (code == null) request.put("grant_type", "refresh_token").put("refresh_token", refresh)
    else request.put("grant_type", "authorization_code").put("code", code)
    val result = ali("/oauth/access_token", request)
    val next = result.optString("refresh_token").ifBlank { refresh }
    require(next.isNotBlank()) { "阿里云盘未返回可续期的授权" }
    return OpenGrant(result.getString("access_token"),
        JSONObject().put("secret", secret).put("refresh", next).toString(),
        wallTimeMillis() + result.getLong("expires_in") * 1000L)
}

internal suspend fun renewAlipan(client: NetworkClient, clientId: String, renewal: String): OpenGrant {
    val saved = JSONObject(renewal)
    return client.aliGrant(clientId, saved.getString("secret"), refresh = saved.getString("refresh"))
}

internal suspend fun signInAlipan(client: NetworkClient, clientId: String, secret: String,
    onCode: suspend (String, String) -> Unit): OpenGrant {
    val login = client.ali("/oauth/authorize/qrcode", JSONObject().put("client_id", clientId)
        .put("client_secret", secret).put("width", 240).put("height", 240)
        .put("scopes", JSONArray(listOf("user:base", "file:all:read"))))
    val sid = login.getString("sid")
    require(sid.matches(Regex("[A-Za-z0-9_-]{1,256}"))) { "授权二维码无效" }
    withContext(Dispatchers.Main) { onCode("https://www.alipan.com/o/oauth/authorize?sid=$sid", "") }
    val code = withTimeoutOrNull(180_000L) {
        var auth = ""
        while (auth.isEmpty()) {
            delay(2000)
            val response = client.ali("/oauth/qrcode/$sid/status")
            when (response.optString("status")) {
                "WaitLogin", "ScanSuccess", "NotLoggedIn" -> continue
                "LoginSuccess" -> auth = response.getString("authCode")
                else -> error("扫码已取消或二维码已失效")
            }
        }
        auth
    } ?: error("阿里云盘授权超时，请重新扫码")
    return client.aliGrant(clientId, secret, code)
}

/** The default drive is resolved by the authenticated user, never by a shared URL. */
internal class AlipanDrive(
    private val context: PlatformContext,
    private val account: CloudAccount,
    private val session: OpenSession,
    private val token: suspend (NetworkClient, String?) -> String,
) : NativeMediaDrive, CloudTranscodeProvider, CloudSearchProvider {
    override val capabilities = nativeCapabilities(account)
    private val headers = mapOf("User-Agent" to OPEN_AGENT)

    private suspend fun NetworkClient.api(method: String, data: JSONObject = JSONObject()): JSONObject {
        val path = "/adrive/v1.0/$method"
        val current = token(this, null)
        session.regulate(method, 300L)
        return try {
            ali(path, data, current)
        } catch (_: DriveAuthRequired) {
            val refreshed = token(this, current)
            session.regulate(method, 300L)
            ali(path, data, refreshed)
        }
    }

    private suspend fun NetworkClient.identity(): JSONObject {
        val profile = api("user/getDriveInfo")
        val user = profile.getString("user_id")
        check(user.isNotBlank() && (account.ownerId.isBlank() || user == account.ownerId)) { "请重新授权原阿里云盘账号" }
        return profile
    }

    private fun locator(drive: String, file: String) = JSONObject().put("drive_id", drive).put("file_id", file)
    private fun path(value: String): String = davPath(value).also {
        require(value == it && it.underRoot(account.root)) { "文件不在授权目录内" }
    }

    private suspend fun NetworkClient.byPath(drive: String, target: String): JSONObject =
        api("openFile/get_by_path", JSONObject().put("drive_id", drive).put("file_path", path(target)))

    private suspend fun NetworkClient.folder(drive: String, target: String): String {
        if (path(target) == "/") return "root"
        val value = byPath(drive, target)
        require(value.optString("type") == "folder") { "请选择阿里云盘文件夹" }
        return value.getString("file_id")
    }

    override suspend fun connect(): String = openExchange(context) { client ->
        val info = client.identity()
        val drive = info.getString("default_drive_id")
        val root = client.folder(drive, account.root)
        client.api("openFile/list", JSONObject().put("drive_id", drive).put("parent_file_id", root).put("limit", 1))
        info.getString("user_id")
    }

    private fun entry(parent: String, row: JSONObject): CloudFile? {
        val name = row.getString("name")
        if (name.isBlank() || '/' in name || '\\' in name || name == "." || name == ".." || name.any(Char::isISOControl)) return null
        val directory = row.optString("type") == "folder"
        val version = row.optString("content_hash").ifBlank { row.optString("updated_at") }
        return CloudFile(account.id, parent.trimEnd('/') + "/" + name, directory,
            row.optLong("size", -1L).takeIf { !directory && it >= 0L },
            if (version.isBlank()) "" else row.getString("file_id") + ":" + version)
    }

    override suspend fun list(path: String): CloudDirectory = openExchange(context) { client ->
        val drive = client.identity().getString("default_drive_id")
        val folder = client.folder(drive, path)
        val files = mutableListOf<CloudFile>()
        val markers = mutableSetOf<String>()
        var marker = ""
        do {
            check(markers.add(marker)) { "阿里云盘分页未前进，请刷新目录" }
            val result = client.api("openFile/list", JSONObject().put("drive_id", drive).put("parent_file_id", folder)
                .put("limit", 200).put("marker", marker).put("order_by", "name").put("order_direction", "ASC"))
            for (row in result.getJSONArray("items").objects()) entry(path, row)?.let(files::add)
            marker = result.optString("next_marker")
        } while (marker.isNotBlank())
        val quota = if (path == account.root) try {
            client.api("user/getSpaceInfo").optJSONObject("personal_space_info")
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null } else null
        val total = quota?.optLong("total_size", -1L)?.takeIf { it >= 0 }
        val used = quota?.optLong("used_size", -1L)?.takeIf { it >= 0 }
        CloudDirectory(files, if (total != null && used != null) (total - used).coerceAtLeast(0L) else null, used)
    }

    override suspend fun searchFolders(query: String): List<String> {
        if (account.root != "/" || query.isBlank()) return emptyList()
        return openExchange(context) { client ->
            val drive = client.identity().getString("default_drive_id")
            val result = client.api("openFile/search", JSONObject().put("drive_id", drive).put("limit", 24)
                .put("query", "name match " + JSONObject.quote(query)))
            val parents = mutableMapOf("root" to "/")
            suspend fun folderPath(id: String, depth: Int): String? {
                parents[id]?.let { return it }
                if (depth > 12 || parents.size > 24) return null
                val row = client.api("openFile/get", locator(drive, id))
                val up = folderPath(row.getString("parent_file_id"), depth + 1) ?: return null
                val folder = entry(up, row)?.takeIf { it.directory } ?: return null
                parents[id] = folder.path
                return folder.path
            }
            result.getJSONArray("items").objects().mapNotNull { row ->
                val parent = folderPath(row.getString("parent_file_id"), 0) ?: return@mapNotNull null
                if (row.optString("type") == "folder") entry(parent, row)?.path else parent
            }.distinct()
        }
    }

    private suspend fun NetworkClient.locate(file: CloudFile): JSONObject {
        require(file.accountId == account.id && !file.directory) { "请选择当前网盘的文件" }
        val drive = identity().getString("default_drive_id")
        val row = byPath(drive, file.path)
        val fresh = entry(file.path.substringBeforeLast('/'), row)
        check(fresh != null && fresh.path == file.path && fresh.version == file.version && fresh.size == file.size) {
            "阿里云盘文件已变化，请刷新目录"
        }
        return locator(drive, row.getString("file_id"))
    }

    private suspend fun NetworkClient.download(file: CloudFile): String {
        val result = api("openFile/getDownloadUrl", locate(file).put("expire_sec", 14400))
        return https(result.getString("url"))
    }

    private fun https(value: String) = animeMediaUrl(value).toString().also {
        require(it.toHttpUrl().isHttps) { "未取得有效的 HTTPS 媒体地址" }
    }

    override suspend fun open(file: CloudFile): MediaAccessSession = openExchange(context) { client ->
        require(file.isVideo) { "请选择视频文件" }
        val url = client.download(file).toHttpUrl()
        DavRequest(account.id, url, null, client, OPEN_AGENT).original(url, file, headers)
    }

    override suspend fun subtitle(file: CloudFile): MediaAccessSession = openExchange(context) { client ->
        require(file.isSubtitle) { "不支持此字幕格式" }
        MediaAccessSession(file, client.download(file), headers, false)
    }

    override suspend fun transcode(file: CloudFile): MediaAccessSession = openExchange(context) { client ->
        require(file.isVideo) { "请选择视频文件" }
        val response = client.api("openFile/getVideoPreviewPlayInfo", client.locate(file)
            .put("category", "live_transcoding").put("url_expire_sec", 14400))
        val streams = response.optJSONObject("video_preview_play_info")?.optJSONArray("live_transcoding_task_list")
        val best = streams?.objects().orEmpty().filter {
            it.optString("status") == "finished" && it.optString("url").startsWith("https://") &&
                it.optString("template_id").isNotBlank() && !it.optString("template_id").equals("original", true)
        }.maxByOrNull { it.optInt("template_height") } ?: error("当前文件没有可用的网盘转码，请选择原文件")
        val id = best.getString("template_id")
        val label = best.optInt("template_height").takeIf { it > 0 }?.let { "${it}p" } ?: id
        MediaAccessSession(file, https(best.getString("url")), headers, false, mimeType = "application/x-mpegURL",
            label = label, rendition = id)
    }
}
