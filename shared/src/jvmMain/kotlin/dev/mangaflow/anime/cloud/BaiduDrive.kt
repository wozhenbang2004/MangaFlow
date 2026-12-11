package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.FormBody
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.NetworkResponse
import dev.mangaflow.net.Request
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val OAUTH = "https://openapi.baidu.com/oauth/2.0/"
private const val XPAN_FILE = "/rest/2.0/xpan/file"
// Baidu's official DownloadService requires the pan.baidu.com marker on CDN reads.
private const val BAIDU_MEDIA_AGENT = "$OPEN_AGENT (pan.baidu.com)"

// xpan requires OAuth in its query. Keep request URLs and response text out of user-visible errors.
private suspend fun NetworkClient.baiduResponse(request: Request): NetworkResponse = try {
    execute(request)
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    error("百度网盘连接失败，请检查网络后重试")
}

private fun NetworkResponse.baiduJson(): JSONObject = try {
    JSONObject(text())
} catch (_: Exception) {
    error("百度网盘未返回有效数据（HTTP $code）")
}

private suspend fun NetworkClient.oauth(path: String, vararg fields: Pair<String, String>): JSONObject {
    val body = FormBody.Builder().apply { fields.forEach { (key, value) -> add(key, value) } }.build()
    val response = baiduResponse(Request.Builder().url(OAUTH + path).header("User-Agent", OPEN_AGENT)
        .header("Cache-Control", "no-store").post(body).build())
    check(response.isSuccessful || response.code == 400) { "百度授权服务暂不可用（HTTP ${response.code}）" }
    return response.baiduJson()
}

private fun JSONObject.baiduGrant(secret: String, previous: String? = null): OpenGrant {
    if (has("error")) throw DriveAuthRequired()
    val scope = optString("scope").split(' ', ',')
    check(optString("scope").isBlank() || "netdisk" in scope) { "请允许应用访问百度网盘文件" }
    val refresh = optString("refresh_token").ifBlank { previous ?: throw DriveAuthRequired() }
    val renewal = JSONObject().put("refresh", refresh).put("secret", secret)
    return OpenGrant(getString("access_token"), renewal.toString(), wallTimeMillis() + getLong("expires_in") * 1000L)
}

/** Device flow for the user's own approved application. Only the user code is shown to the UI. */
internal suspend fun signInBaidu(client: NetworkClient, clientId: String, secret: String,
    onCode: suspend (String, String) -> Unit): OpenGrant {
    require(secret.isNotBlank()) { "请填写百度网盘开放平台的 Secret Key" }
    val device = client.oauth("device/code", "client_id" to clientId, "response_type" to "device_code",
        "scope" to "basic,netdisk")
    check(!device.has("error")) { "请确认 API Key 已开通百度网盘设备码授权" }
    val verification = device.getString("verification_url").toHttpUrlOrNull()
    require(verification != null && verification.isHttps && verification.host == "openapi.baidu.com" &&
        verification.port == 443 && verification.username.isEmpty() && verification.password.isEmpty() &&
        verification.encodedPath.trimEnd('/') in setOf("/device", "/oauth/2.0/device") &&
        verification.query == null && verification.fragment == null) { "请重新获取百度网盘授权地址" }
    val code = device.getString("user_code")
    require(code.length in 1..32 && code.none(Char::isISOControl)) { "百度网盘设备码无效" }
    val deviceCode = device.getString("device_code")
    var interval = device.optLong("interval", 5L).coerceAtLeast(1L)
    val lifetime = device.getLong("expires_in").coerceAtMost(1_800L)
    val authorized = withTimeoutOrNull(lifetime * 1000L) {
        withContext(Dispatchers.Main) { onCode(verification.toString(), code) }
        var grant: OpenGrant? = null
        while (grant == null) {
            delay(interval * 1000L)
            val response = client.oauth("token", "grant_type" to "device_token", "code" to deviceCode,
                "client_id" to clientId, "client_secret" to secret)
            when (response.optString("error")) {
                "" -> grant = response.baiduGrant(secret)
                "authorization_pending" -> continue
                "slow_down" -> interval += 5L
                "access_denied" -> error("已取消百度网盘授权")
                "expired_token", "expired_device_code" -> error("百度网盘设备码已过期，请重新获取")
                else -> error("百度网盘未批准此次授权，请核对应用密钥和设备码")
            }
        }
        grant
    }
    return authorized ?: error("百度网盘授权超时，请重新获取设备码")
}

internal suspend fun renewBaidu(client: NetworkClient, clientId: String, renewal: String): OpenGrant {
    val saved = JSONObject(renewal)
    val secret = saved.getString("secret")
    val refresh = saved.getString("refresh")
    return client.oauth("token", "grant_type" to "refresh_token", "refresh_token" to refresh,
        "client_id" to clientId, "client_secret" to secret).baiduGrant(secret, refresh)
}

internal class BaiduDrive(
    private val context: PlatformContext,
    private val account: CloudAccount,
    private val session: OpenSession,
    private val token: suspend (NetworkClient, String?) -> String,
) : NativeMediaDrive, CloudSearchProvider {
    override val capabilities = nativeCapabilities(account)

    private suspend fun NetworkClient.api(path: String, vararg fields: Pair<String, String>): JSONObject {
        var rejected: String? = null
        repeat(2) {
            session.regulate("baidu", 300L)
            val access = token(this, rejected)
            val url = requireNotNull(CloudKind.BAIDU.api).toHttpUrl().newBuilder().encodedPath(path)
            fields.forEach { (name, value) -> url.addQueryParameter(name, value) }
            url.addQueryParameter("access_token", access)
            val response = baiduResponse(Request.Builder().url(url.build().toString())
                .header("Cache-Control", "no-store").header("User-Agent", OPEN_AGENT).build())
            if (response.code == 401) {
                rejected = access
                return@repeat
            }
            check(response.isSuccessful) { "百度网盘请求失败（HTTP ${response.code}）" }
            val row = response.baiduJson()
            when (val code = row.optInt("errno", row.optInt("error_code", -1))) {
                0 -> return row
                -6, 110, 111, 20016, 20017, 31045 -> rejected = access
                -9 -> error("百度网盘文件或目录已失效，请刷新目录")
                31034 -> error("百度网盘请求过于频繁，请稍后重试")
                else -> error("百度网盘未批准此操作，请检查账号权限与应用权益（$code）")
            }
        }
        throw DriveAuthRequired()
    }

    private fun path(value: String): String = davPath(value).also {
        require(it == value && it.underRoot(account.root)) { "文件不在已授权的百度网盘目录中" }
    }

    private suspend fun NetworkClient.page(folder: String, offset: Int, limit: Int): JSONArray =
        api(XPAN_FILE, "method" to "list", "dir" to folder, "order" to "name", "desc" to "0",
            "start" to offset.toString(), "limit" to limit.toString()).getJSONArray("list")

    override suspend fun connect(): String = openExchange(context) { client ->
        val owner = client.api("/rest/2.0/xpan/nas", "method" to "uinfo").getString("uk")
        check(owner.toLongOrNull()?.let { it > 0 } == true) { "未取得百度网盘用户标识" }
        client.page(path(account.root), 0, 1)
        owner
    }

    private fun node(row: JSONObject): CloudFile? {
        val full = row.getString("path")
        if (!full.underRoot(account.root) || runCatching { davPath(full) }.getOrNull() != full) return null
        val folder = row.getInt("isdir") == 1
        val id = row.getString("fs_id")
        val digest = row.optString("md5").lowercase().ifBlank { row.optString("server_mtime") }
        return CloudFile(account.id, full, folder, if (folder) null else row.getLong("size"), "$id:$digest")
    }

    override suspend fun list(path: String): CloudDirectory = openExchange(context) { client ->
        val folder = this@BaiduDrive.path(path)
        val results = linkedMapOf<String, CloudFile>()
        val pages = mutableSetOf<String>()
        var start = 0
        while (true) {
            val page = client.page(folder, start, 1000)
            for (item in page.objects()) {
                val file = node(item) ?: continue
                if (file.path.substringBeforeLast('/').ifEmpty { "/" } == folder) results[file.path] = file
            }
            if (page.length() < 1000) break
            check(pages.add(page.getJSONObject(0).getString("fs_id")) && pages.size < 100) {
                "百度网盘目录过大或分页异常，请缩小目录范围"
            }
            start += page.length()
        }
        val rows = results.values.toList()
        if (folder != account.root) return@openExchange CloudDirectory(rows)
        val space = try { client.api("/api/quota") }
            catch (cancel: CancellationException) { throw cancel }
            catch (auth: DriveAuthRequired) { throw auth }
            catch (_: Exception) { return@openExchange CloudDirectory(rows) }
        val total = space.getLong("total")
        val used = space.getLong("used")
        CloudDirectory(rows, (total - used).coerceAtLeast(0L), used)
    }

    override suspend fun searchFolders(query: String): List<String> = openExchange(context) { client ->
        val title = query.trim()
        if (title.isEmpty()) return@openExchange emptyList()
        val key = title.substring(0, title.offsetByCodePoints(0, minOf(30, title.codePointCount(0, title.length))))
        val rows = client.api(XPAN_FILE, "method" to "search", "key" to key, "dir" to account.root,
            "recursion" to "1", "num" to "500").getJSONArray("list")
        rows.objects().mapNotNull { row ->
            val name = row.getString("path")
            val folder = if (row.getInt("isdir") == 1) name else name.substringBeforeLast('/').ifEmpty { "/" }
            if (folder.underRoot(account.root) && runCatching { davPath(folder) }.getOrNull() == folder) folder else null
        }.distinct()
    }

    override suspend fun open(file: CloudFile): MediaAccessSession {
        require(file.isVideo) { "请选择视频文件" }
        return resolve(file)
    }

    override suspend fun subtitle(file: CloudFile): MediaAccessSession {
        require(file.isSubtitle) { "请选择外挂字幕" }
        return resolve(file)
    }

    private suspend fun resolve(file: CloudFile): MediaAccessSession = openExchange(context) { client ->
        require(file.accountId == account.id && !file.directory) { "文件不属于此百度网盘账号" }
        path(file.path)
        val id = file.version.substringBefore(':').toLongOrNull()
        require(id != null && id > 0L) { "请刷新百度网盘目录" }
        val rows = client.api("/rest/2.0/xpan/multimedia", "method" to "filemetas",
            "fsids" to "[$id]", "dlink" to "1").getJSONArray("list")
        val row = rows.objects().singleOrNull() ?: error("百度网盘文件已失效")
        val actual = node(row)
        check(actual == file && file.version.substringAfter(':').isNotBlank()) {
            "百度网盘文件已更新或缺少版本，请刷新目录"
        }
        val url = client.downloadTicket(row.optString("dlink"))
        val headers = mapOf("User-Agent" to BAIDU_MEDIA_AGENT)
        if (file.isSubtitle) MediaAccessSession(file, url.toString(), headers, false)
        else DavRequest(account.id, url, null, client, BAIDU_MEDIA_AGENT).original(url, file, headers)
    }

    /** Only the PCS endpoint receives OAuth. A player or downloader gets the signed redirect alone. */
    private suspend fun NetworkClient.downloadTicket(dlink: String): HttpUrl {
        val pcs = dlink.toHttpUrlOrNull()
        require(pcs != null && pcs.isHttps && pcs.port == 443 && (pcs.host == "pcs.baidu.com" ||
            pcs.host.endsWith(".pcs.baidu.com")) && pcs.username.isEmpty() && pcs.password.isEmpty()) {
            "百度未提供可用的 HTTPS 原文件地址，请检查应用下载权限"
        }
        val access = token(this, null)
        val ticket = pcs.newBuilder().setQueryParameter("access_token", access).build()
        val request = Request.Builder().url(ticket.toString()).header("User-Agent", BAIDU_MEDIA_AGENT)
            .header("Cache-Control", "no-store").build()
        val redirect = try { readPrefix(request, 1, 15_000L) { false } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        check(redirect != null && redirect.code in listOf(301, 302, 303, 307, 308)) {
            "百度未签发独立下载地址，请检查账号权益与应用下载权限"
        }
        val cdn = redirect.header("Location")?.toHttpUrlOrNull()
        require(cdn != null && cdn.isHttps && cdn.username.isEmpty() && cdn.password.isEmpty() &&
            (cdn.host.endsWith(".baidupcs.com") || cdn.host.endsWith(".baidu.com") ||
                cdn.host.endsWith(".baidubce.com")) &&
            cdn.queryParameterNames.none { it.equals("access_token", true) } &&
            access !in cdn.toString() && cdn.queryParameterNames.none { key ->
                cdn.queryParameterValues(key).any { it?.contains(access) == true }
            }) { "百度未签发可独立读取的临时播放地址" }
        return animeMediaUrl(cdn.toString()).toString().toHttpUrl()
    }
}
