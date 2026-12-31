package dev.mangaflow.anime.cloud

import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.FormBody
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody
import dev.mangaflow.net.retryAfterMillis
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.Base64

internal const val OPEN_AGENT = "MangaFlow/1.0"
private const val AUTH_115 = "https://passportapi.115.com/open/"
private const val STATUS_115 = "https://qrcodeapi.115.com/get/status/"

// One protected record per registration. Never put access, refresh or device codes in CloudAccount.
internal class OpenGrant(val token: String, private val renewal: String, val expires: Long) {
    init { require(token.isNotBlank() && renewal.isNotBlank()) { "网盘未返回完整授权" } }
    fun encode(): String = JSONObject().put("access", token).put("renew", renewal).put("expires", expires).toString()

    // Re-authorizing an existing official app may reuse its protected client secret.
    // This value stays inside the registration/transport path, never in UI state.
    internal fun applicationSecret(kind: CloudKind): String {
        require(kind == CloudKind.BAIDU || kind == CloudKind.ALIPAN)
        return JSONObject(renewal).getString("secret").also { require(it.isNotBlank()) }
    }

    suspend fun renew(account: CloudAccount, client: NetworkClient): OpenGrant = when (account.kind) {
        CloudKind.ONEDRIVE -> renewOneDrive(client, account.username, renewal)
        CloudKind.ALIPAN -> renewAlipan(client, account.username, renewal)
        CloudKind.BAIDU -> renewBaidu(client, account.username, renewal)
        CloudKind.PAN123 -> exchange123(client, account.username, renewal)
        CloudKind.PAN115 -> grant115(client.auth115("refreshToken", "refresh_token" to renewal), renewal)
        else -> throw DriveAuthRequired()
    }

    companion object {
        fun decode(text: String): OpenGrant = with(JSONObject(text)) {
            OpenGrant(getString("access"), getString("renew"), getLong("expires"))
        }
    }
}

internal suspend fun <T> openExchange(context: PlatformContext, run: suspend (NetworkClient) -> T): T =
    withContext(Dispatchers.IO) {
        val route = DownloadRoutingStore.get(context).snapshot(DownloadCategory.WEBDAV)
        val client = NetworkClient(route = route, acceptCompression = false, publicMediaOnly = true)
        try { run(client) } finally { client.close() }
    }

private fun form(vararg pairs: Pair<String, String>) = FormBody.Builder().apply {
    pairs.forEach { (name, value) -> add(name, value) }
}.build()

private class RateLimit(val wait: Long) : IllegalStateException("网盘请求受限，请稍后重试")

private suspend fun NetworkClient.json(request: Request, provider: CloudKind, passport: Boolean = false): JSONObject {
    val response = execute(request)
    if (response.code == 401) throw DriveAuthRequired()
    if (response.code == 429 || response.code == 503)
        throw RateLimit(retryAfterMillis(response.header("Retry-After")) ?: 60_000L)
    check(response.isSuccessful) { "网盘服务未响应请求（HTTP ${response.code}）" }
    val row = JSONObject(response.text())
    val code = row.optInt("code", -1)
    if (code == 429) throw RateLimit(60_000L)
    if (!passport && provider == CloudKind.PAN115 && code == 99) throw DriveAuthRequired()
    val ok = when {
        passport -> row.optInt("code", 0) == 0 && row.optString("error").isEmpty() && row.optJSONObject("data") != null
        provider == CloudKind.PAN123 -> code == 0
        else -> row.optBoolean("state") || row.optInt("state") == 1
    }
    if (!ok) when (code) {
        401, 40140125 -> throw DriveAuthRequired()
        5113 -> error("123 云盘自用下载流量不足，请检查账号权益")
        5066 -> error("网盘文件已失效，请刷新目录")
        40140100 -> error("115 应用 ID 无效，请使用获批应用")
        40140116, 40140119, 40140120 -> error("115 授权已失效，请重新扫码")
        40140117 -> throw RateLimit(60_000L)
        else -> error("${provider.label} 未批准此操作，请检查授权与服务权益（$code）")
    }
    return row
}

internal suspend fun exchange123(client: NetworkClient, clientId: String, secret: String): OpenGrant {
    require(secret.isNotBlank()) { "请填写 123 云盘开放平台的 Client Secret" }
    val body = JSONObject().put("clientID", clientId).put("clientSecret", secret).toString()
    val request = Request.Builder().url("${CloudKind.PAN123.api}/api/v1/access_token")
        .header("Platform", "open_platform").post(RequestBody(body.encodeToByteArray(), "application/json"))
    val data = client.json(request.build(), CloudKind.PAN123).getJSONObject("data")
    val expiry = OffsetDateTime.parse(data.getString("expiredAt")).toInstant().toEpochMilli()
    return OpenGrant(data.getString("accessToken"), secret, expiry)
}

private suspend fun NetworkClient.auth115(path: String, vararg fields: Pair<String, String>): JSONObject {
    val request = Request.Builder().url(AUTH_115 + path).post(form(*fields)).build()
    return json(request, CloudKind.PAN115, passport = true).getJSONObject("data")
}

private fun grant115(data: JSONObject, fallback: String = "") = OpenGrant(data.getString("access_token"),
    data.optString("refresh_token").ifBlank { fallback }, wallTimeMillis() + data.getLong("expires_in") * 1000L)

/** 115's public authorization flow for installed apps. PKCE verifier stays inside this coroutine. */
internal suspend fun signIn115(client: NetworkClient, app: String, onCode: suspend (String) -> Unit): OpenGrant {
    val base64 = Base64.getUrlEncoder().withoutPadding()
    val verifier = base64.encodeToString(ByteArray(48).also { SecureRandom().nextBytes(it) })
    val challenge = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray()))
    val code = client.auth115("authDeviceCode", "client_id" to app,
        "code_challenge" to challenge, "code_challenge_method" to "sha256")
    val status = STATUS_115.toHttpUrl().newBuilder()
    for (key in listOf("uid", "time", "sign")) status.addQueryParameter(key, code.getString(key))
    val request = Request.Builder().url(status.build().toString()).build()
    val qr = code.getString("qrcode")
    require(qr.isNotEmpty() && qr.length <= 2048) { "115 二维码内容无效" }
    withContext(Dispatchers.Main) { onCode(qr) }
    val approved = withTimeoutOrNull(180_000L) {
        while (true) {
            delay(1_500L)
            // A long poll may time out before the user scans. The enclosing deadline still applies.
            val row = withTimeoutOrNull(23_000L) { client.json(request, CloudKind.PAN115, passport = true) } ?: continue
            when (row.optJSONObject("data")?.optInt("status")) {
                2 -> break
                null, 0, 1 -> continue
                else -> error("115 扫码授权已取消或失效")
            }
        }
        true
    }
    check(approved == true) { "115 授权超时，请重新扫码" }
    return grant115(client.auth115("deviceCodeToToken", "uid" to code.getString("uid"), "code_verifier" to verifier))
}

/** All short-lived provider instances for a registration coalesce renewal and respect the same cooldown. */
internal class OpenSession {
    private val renewal = Mutex()
    private val gate = Mutex()
    private val next = mutableMapOf<String, Long>()
    @Volatile private var pausedUntil = 0L
    private var grant: OpenGrant? = null

    suspend fun access(account: CloudAccount, client: NetworkClient, rejected: String?, load: () -> OpenGrant,
        persist: suspend (OpenGrant) -> Unit): OpenGrant = renewal.withLock {
        val cached = grant ?: load().also { grant = it }
        if (cached.token != rejected && cached.expires > wallTimeMillis() + 60_000L) return@withLock cached
        regulate("refresh", 1100L)
        // Rotating refresh tokens must be saved together even when the requesting page goes away.
        withContext(NonCancellable) {
            cached.renew(account, client).also { updated ->
                persist(updated)
                grant = updated
            }
        }
    }

    internal suspend fun regulate(key: String, interval: Long) = gate.withLock {
        if (monotonicTimeMillis() < pausedUntil) error("网盘请求受限，请稍后重试")
        delay(((next[key] ?: 0L) - monotonicTimeMillis()).coerceAtLeast(0L))
        next[key] = monotonicTimeMillis() + interval
    }

    internal fun pause(wait: Long) {
        pausedUntil = maxOf(pausedUntil, monotonicTimeMillis() + wait.coerceIn(1_000L, 86_400_000L))
    }

    suspend fun request(client: NetworkClient, kind: CloudKind, path: String,
        token: suspend (String?) -> String, vararg params: Pair<String, String>): JSONObject {
        val url = requireNotNull(kind.api).toHttpUrl().newBuilder().encodedPath(path)
        val post = path == "/open/ufile/downurl" || path == "/open/ufile/copy" ||
            path == "/open/folder/get_info" && params.any { it.first == "path" }
        val offline = path == "/api/v1/offline/download"
        if (!post && !offline) params.forEach { (k, v) -> url.addQueryParameter(k, v) }
        val request = Request.Builder().url(url.build().toString()).header("User-Agent", OPEN_AGENT)
        if (post) request.post(form(*params))
        if (offline) {
            require(kind == CloudKind.PAN123)
            val body = JSONObject()
            params.forEach { (name, value) -> body.put(name, if (name == "dirID") value.toLong() else value) }
            request.post(RequestBody(body.toString().encodeToByteArray(), "application/json"))
        }
        if (kind == CloudKind.PAN123) request.header("Platform", "open_platform").header("Content-Type", "application/json")
        val interval = when (path) {
            "/api/v1/user/info" -> 1100L
            "/api/v2/file/list" -> 350L
            else -> 225L
        }
        var rejected: String? = null
        repeat(2) {
            regulate(path, interval)
            val access = token(rejected)
            try {
                return client.json(request.header("Authorization", "Bearer $access").build(), kind)
            } catch (limit: RateLimit) {
                pause(limit.wait)
                throw limit
            } catch (auth: DriveAuthRequired) {
                if (rejected != null) throw auth
                rejected = access
            }
        }
        throw DriveAuthRequired()
    }
}
