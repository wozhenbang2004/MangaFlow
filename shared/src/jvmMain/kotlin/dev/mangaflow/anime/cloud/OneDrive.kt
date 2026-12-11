package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.anime.sources.animeMediaUrl
import dev.mangaflow.anime.sources.objects
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.FormBody
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.NetworkResponse
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.deleteSecret
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.writeSecret
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.Base64

private const val CONSUMER = "https://login.microsoftonline.com/consumers/oauth2/v2.0/"
private const val SCOPES = "https://graph.microsoft.com/Files.ReadWrite offline_access"
private const val GRAPH = "https://graph.microsoft.com/v1.0"
private const val DRIVE = "$GRAPH/me/drive"

private suspend fun NetworkClient.microsoft(request: Request): NetworkResponse = try {
    execute(request)
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    // Never surface a sharing link, preauthenticated location or device code from a transport exception.
    error("OneDrive 连接失败，请检查网络")
}

private suspend fun NetworkClient.oauthMicrosoft(clientId: String, endpoint: String,
    vararg items: Pair<String, String>): JSONObject {
    val form = FormBody.Builder().add("client_id", clientId).apply {
        items.forEach { (key, value) -> add(key, value) }
    }.build()
    val reply = microsoft(Request.Builder().url(CONSUMER + endpoint).post(form).build())
    check(reply.isSuccessful || reply.code == 400) { "微软授权服务暂不可用" }
    return JSONObject(reply.text())
}

private fun JSONObject.microsoftGrant(previous: String = ""): OpenGrant {
    if (has("error")) throw DriveAuthRequired()
    val granted = optString("scope").split(' ').map { it.substringAfterLast('/') }
    check("Files.ReadWrite" in granted) { "请授权 OneDrive 读取文件与保存副本" }
    return OpenGrant(getString("access_token"), optString("refresh_token").ifBlank { previous },
        wallTimeMillis() + getLong("expires_in") * 1000L)
}

internal suspend fun renewOneDrive(client: NetworkClient, app: String, refresh: String) =
    client.oauthMicrosoft(app, "token", "grant_type" to "refresh_token", "refresh_token" to refresh,
        "scope" to SCOPES).microsoftGrant(refresh)

/** Microsoft public-client device flow. The client ID is the user's registered app, never a shared key. */
internal suspend fun signInOneDrive(client: NetworkClient, app: String,
    onCode: suspend (String, String) -> Unit): OpenGrant {
    val start = client.oauthMicrosoft(app, "devicecode", "scope" to SCOPES)
    check(!start.has("error")) { "请核对应用 ID，并允许个人 Microsoft 账号与公共客户端设备码登录" }
    val url = start.getString("verification_uri").toHttpUrl()
    check(url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
        url.host in setOf("microsoft.com", "www.microsoft.com", "login.microsoftonline.com", "login.live.com") &&
        url.encodedPath.trimEnd('/') in setOf("/devicelogin", "/common/oauth2/deviceauth", "/oauth20_remoteconnect.srf")) {
        "Microsoft 设备授权地址无效"
    }
    val device = start.getString("device_code")
    val pin = start.getString("user_code")
    var interval = start.optLong("interval", 5).coerceAtLeast(1)
    return withTimeoutOrNull(start.getLong("expires_in").coerceIn(1, 1800) * 1000L) {
        withContext(Dispatchers.Main) { onCode(url.toString(), pin) }
        var grant: OpenGrant? = null
        while (grant == null) {
            delay(interval * 1000L)
            val result = client.oauthMicrosoft(app, "token",
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code", "device_code" to device)
            when (result.optString("error")) {
                "" -> grant = result.microsoftGrant()
                "authorization_pending" -> continue
                "slow_down" -> interval += 5L
                "authorization_declined", "access_denied" -> error("你已取消 Microsoft 授权")
                "expired_token" -> error("Microsoft 设备码已过期，请重新获取")
                else -> error("请核对应用 ID 和设备码授权设置")
            }
        }
        grant
    } ?: error("Microsoft 授权已超时")
}

internal class OneDrive(
    private val context: PlatformContext,
    private val account: CloudAccount,
    private val session: OpenSession,
    private val token: suspend (NetworkClient, String?) -> String,
) : NativeMediaDrive, CloudRemoteImportProvider {
    override val capabilities = nativeCapabilities(account)

    private suspend fun NetworkClient.graph(url: HttpUrl, post: JSONObject? = null, prefer: String? = null,
        missingAllowed: Boolean = false): NetworkResponse {
        require(url.isHttps && url.host == "graph.microsoft.com" && url.port == 443 &&
            url.username.isEmpty() && url.password.isEmpty() && url.encodedPath.startsWith("/v1.0/"))
        val request = Request.Builder().url(url.toString()).header("Cache-Control", "no-store")
        if (post != null) request.post(RequestBody(post.toString().encodeToByteArray(), "application/json"))
        if (prefer != null) request.header("Prefer", prefer)
        var rejected: String? = null
        repeat(2) {
            session.regulate("graph", 180)
            val access = token(this, rejected)
            val reply = microsoft(request.header("Authorization", "Bearer $access").build())
            when (reply.code) {
                in 200..299 -> return reply
                401 -> rejected = access
                403 -> error("OneDrive 未授予此文件的访问或复制权限")
                404 -> if (missingAllowed) return reply else error("OneDrive 文件、目录或分享已失效")
                409 -> error("OneDrive 目标目录已存在同名项目，未覆盖")
                429, 503 -> {
                    session.pause(retryAfterMillis(reply.header("Retry-After")) ?: 60_000L)
                    error("OneDrive 请求受限，请稍后重试")
                }
                507 -> error("OneDrive 空间不足")
                else -> error("OneDrive 未批准此操作（HTTP ${reply.code}）")
            }
        }
        throw DriveAuthRequired()
    }

    private suspend fun NetworkClient.profile(): JSONObject {
        val row = JSONObject(graph(DRIVE.toHttpUrl()).text())
        require(row.optString("driveType") == "personal") { "请登录 OneDrive 个人账号" }
        val id = row.getString("id")
        check(id.isNotBlank() && (account.ownerId.isEmpty() || account.ownerId == id)) { "OneDrive 账号已变更，请重新授权" }
        return row
    }

    private fun address(path: String): HttpUrl {
        require(davPath(path) == path && path.underRoot(account.root)) { "文件不在当前网盘授权目录内" }
        if (path == "/") return "$DRIVE/root".toHttpUrl()
        val url = "$DRIVE/root:".toHttpUrl().newBuilder()
        path.drop(1).split('/').forEach { url.addPathSegment(it) }
        return url.build()
    }

    private suspend fun NetworkClient.folderId(path: String): String {
        val row = JSONObject(graph(address(path)).text())
        check(row.optJSONObject("folder") != null && !row.has("remoteItem")) { "请选择 OneDrive 中自己的目录" }
        return row.getString("id")
    }

    override suspend fun connect() = openExchange(context) { client ->
        val id = client.profile().getString("id")
        client.folderId(account.root)
        if (account.importDir.isNotBlank() && account.importDir != account.root) client.folderId(account.importDir)
        id
    }

    private fun file(parent: String, row: JSONObject): CloudFile? {
        if (row.has("remoteItem") || row.has("deleted")) return null
        val name = row.getString("name")
        if (name.isBlank() || name == "." || name == ".." || name.any { it == '/' || it == '\\' || it.isISOControl() })
            return null
        val directory = row.optJSONObject("folder") != null
        val info = row.optJSONObject("file")
        if (!directory && info == null) return null
        val revision = row.optString("cTag").ifBlank { row.optString("eTag") }
        if (!directory && revision.isBlank()) return null
        return CloudFile(account.id, parent.trimEnd('/') + "/" + name, directory,
            if (directory) null else row.getLong("size"), row.getString("id") + ":" + revision,
            info?.optString("mimeType", null))
    }

    override suspend fun list(path: String): CloudDirectory = openExchange(context) { client ->
        val id = client.folderId(path)
        val base = "$DRIVE/items".toHttpUrl().newBuilder().addPathSegment(id).addPathSegment("children").build()
        var page: HttpUrl? = base
        val seen = mutableSetOf<HttpUrl>()
        val files = linkedMapOf<String, CloudFile>()
        while (page != null) {
            check(page.pathSegments.takeLast(3) == base.pathSegments.takeLast(3) && seen.add(page) && seen.size <= 500) {
                "OneDrive 目录分页异常或文件过多，请缩小范围"
            }
            val data = JSONObject(client.graph(page).text())
            for (row in data.getJSONArray("value").objects()) file(path, row)?.let { files[it.path] = it }
            page = data.optString("@odata.nextLink", null)?.toHttpUrl()
        }
        val quota = if (path == account.root) client.profile().optJSONObject("quota") else null
        CloudDirectory(files.values.toList(), quota?.optLong("remaining", -1L)?.takeIf { it >= 0 },
            quota?.optLong("used", -1L)?.takeIf { it >= 0 })
    }

    private suspend fun resolve(file: CloudFile): MediaAccessSession = openExchange(context) { client ->
        require(file.accountId == account.id && !file.directory)
        val row = JSONObject(client.graph(address(file.path)).text())
        val current = this@OneDrive.file(file.path.substringBeforeLast('/'), row)
        check(current != null && current.key == file.key) { "OneDrive 文件已更新，请刷新后重选" }
        val url = animeMediaUrl(row.getString("@microsoft.graph.downloadUrl")).toString().toHttpUrl()
        require(url.isHttps) { "OneDrive 未签发 HTTPS 下载地址" }
        val headers = mapOf("User-Agent" to OPEN_AGENT)
        if (file.isSubtitle) MediaAccessSession(file, url.toString(), headers, false)
        else DavRequest(account.id, url, null, client, OPEN_AGENT).original(url, file, headers)
    }

    override suspend fun open(file: CloudFile): MediaAccessSession {
        require(file.isVideo)
        return resolve(file)
    }

    override suspend fun subtitle(file: CloudFile): MediaAccessSession {
        require(file.isSubtitle)
        return resolve(file)
    }

    private suspend fun NetworkClient.shared(input: String, accept: Boolean): Pair<RemoteMedia, JSONObject> {
        require(account.importDir.isNotBlank()) { "请先指定 OneDrive 转存目录" }
        val url = animeMediaUrl(input.trim()).toString().toHttpUrl()
        require(url.isHttps && url.port == 443 && url.host in setOf("1drv.ms", "onedrive.live.com") &&
            url.queryParameterNames.none { it.equals("access_token", ignoreCase = true) }) {
            "请选择 OneDrive 个人账号的视频或目录分享链接"
        }
        val key = "u!" + Base64.getUrlEncoder().withoutPadding().encodeToString(url.toString().encodeToByteArray())
        val endpoint = "$GRAPH/shares/$key/driveItem".toHttpUrl()
        val data = JSONObject(graph(endpoint,
            prefer = if (accept) "redeemSharingLink" else "redeemSharingLinkIfNecessary").text())
        val item = file("/", data) ?: error("请分享可读取的视频或季度目录")
        val size = if (item.directory) {
            check(data.getJSONObject("folder").optInt("childCount", -1) != 0 &&
                item.version.substringAfter(':').isNotBlank()) { "分享目录为空或无法确认版本" }
            -1L
        } else {
            val bytes = item.size
            check(item.isVideo && bytes != null && bytes > 0 &&
                (item.mime?.startsWith("video/") == true || data.optJSONObject("video") != null)) {
                "请分享可读取的视频或季度目录"
            }
            bytes
        }
        val owner = data.getJSONObject("parentReference")
        require(owner.getString("driveType") == "personal") { "仅支持 OneDrive 个人网盘分享" }
        val proof = animeHash(owner.getString("driveId") + ":" + item.key)
        return RemoteMedia(account.id, url.toString(), url.host, item.name, size, account.importDir, proof) to data
    }

    override suspend fun inspectRemote(url: String): RemoteMedia = openExchange(context) { it.shared(url, false).first }

    override suspend fun startRemote(media: RemoteMedia, beforeWrite: () -> Unit): RemoteImportTask = openExchange(context) { client ->
        check(account.id == media.accountId && account.importDir == media.directory) { "请重新选择 OneDrive 转存目录" }
        val folder = client.folderId(account.importDir)
        val target = address(account.importDir.trimEnd('/') + "/" + media.fileName)
        check(client.graph(target, missingAllowed = true).code == 404) { "OneDrive 已存在同名文件，请从目录选择" }
        val (current, source) = client.shared(media.url, true)
        check(current.proof == media.proof && current.size == media.size && current.fileName == media.fileName) {
            "OneDrive 分享内容已变化，请重新确认"
        }
        val from = source.getJSONObject("parentReference").getString("driveId")
        val endpoint = "$GRAPH/drives".toHttpUrl().newBuilder().addPathSegment(from).addPathSegment("items")
            .addPathSegment(source.getString("id")).addPathSegment("copy").build()
        val payload = JSONObject().put("parentReference", JSONObject().put("driveId", account.ownerId).put("id", folder))
            .put("name", current.fileName)
        // OneDrive Personal does not accept the conflictBehavior parameter. Never ask to replace a file.
        beforeWrite()
        val reply = client.graph(endpoint, post = payload)
        val monitor = reply.header("Location")
        check(reply.code == 202 && monitor != null) { "未收到 OneDrive 复制回执，请先核对目标目录" }
        val task = RemoteImportTask(account.id, animeHash(monitor), account.importDir, current.fileName, current.size, folder)
        writeSecret(context, oneDriveReceiptKey(task), JSONObject().put("monitor", monitor).toString())
        task
    }

    override suspend fun pollRemote(task: RemoteImportTask): RemoteImportProgress = openExchange(context) { client ->
        require(task.accountId == account.id && task.directory == account.importDir &&
            task.fileName.none { it == '/' || it == '\\' }) { "请先恢复原 OneDrive 账号与目录" }
        val key = oneDriveReceiptKey(task)
        val record = readSecret(context, key)?.let { JSONObject(it) }
            ?: error("OneDrive 任务回执丢失，请手动核对转存目录")
        var expected = record.optString("resourceId")
        if (expected.isBlank()) {
            val monitor = record.getString("monitor")
            val url = monitor.toHttpUrl()
            require(url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
                (url.host in setOf("api.onedrive.com", "graph.microsoft.com", "onedrive.live.com") ||
                    url.host.endsWith(".files.1drv.com") || url.host.endsWith(".sharepoint.com"))) {
                "OneDrive 未提供可用的任务状态地址"
            }
            // The monitor link itself grants status access. Never forward account authorization to it.
            session.regulate("graph", 180)
            val reply = client.microsoft(Request.Builder().url(monitor).get().build())
            if (reply.code == 429 || reply.code == 503) {
                session.pause(retryAfterMillis(reply.header("Retry-After")) ?: 60_000L)
                error("OneDrive 请求受限，请稍后重试")
            }
            if (reply.code == 303) {
                val parts = reply.header("Location")?.let { url.resolve(it) }?.pathSegments.orEmpty()
                if (parts.size >= 2 && parts[parts.lastIndex - 1] == "items") expected = parts.last()
            } else {
                check(reply.code != 404 && reply.code != 410) { "OneDrive 任务回执已过期，请手动核对目录" }
                check(reply.isSuccessful) { "OneDrive 任务暂时无法查询" }
                val row = JSONObject(reply.text())
                when (row.getString("status").lowercase()) {
                    "failed", "cancelled", "canceled" -> {
                        deleteSecret(context, key)
                        throw RemoteImportRejected("OneDrive 转存失败，请检查分享权限和目标空间")
                    }
                    "completed", "succeeded" -> expected = row.optString("resourceId")
                    else -> {
                        retryAfterMillis(reply.header("Retry-After"))?.let { delay(it.coerceIn(0L, 86_400_000L)) }
                        return@openExchange RemoteImportProgress(
                            row.optDouble("percentageComplete").takeIf { it.isFinite() && it in 0.0..100.0 })
                    }
                }
            }
            // Names and lengths alone cannot prove which item a copy produced. Persist the
            // service's id before querying the destination in case indexing is delayed.
            check(expected.isNotBlank()) { "OneDrive 未返回目标标识，请手动核对目录" }
            writeSecret(context, key, JSONObject().put("resourceId", expected).toString())
        }
        check(client.folderId(task.directory) == task.directoryId) { "OneDrive 目标目录已变更" }
        val target = address(task.directory.trimEnd('/') + "/" + task.fileName)
        val result = client.graph(target, missingAllowed = true)
        if (result.code == 404) return@openExchange RemoteImportProgress(null)
        val row = JSONObject(result.text())
        val item = file(task.directory, row)
        check(item != null && item.name == task.fileName && expected == row.getString("id") &&
            (if (task.size == -1L) item.directory else !item.directory && item.size == task.size)) {
            "OneDrive 目标项目不一致，请手动核对"
        }
        RemoteImportProgress(100.0, item)
    }
}
