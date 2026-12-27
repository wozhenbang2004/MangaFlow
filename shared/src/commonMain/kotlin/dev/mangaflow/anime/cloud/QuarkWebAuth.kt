package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.MediaType.Companion.toMediaType
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody.Companion.toRequestBody
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.storage.deleteSecret
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.writeSecret
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal const val QuarkWeb = "https://pan.quark.cn"
internal const val QuarkWebApi = "https://drive-pc.quark.cn/1/clouddrive"
internal const val QuarkShareApi = "https://drive.quark.cn/1/clouddrive"
private const val Cas = "https://uop.quark.cn/cas/ajax"
private const val SessionKey = "anime.quark.web-session"
private val accountCookies = setOf("__puus", "__pus", "__uid", "__kp", "__kps", "__uidc", "b-user-id", "is_star")

internal class QuarkWebAccount(val id: String, val nickname: String)

internal sealed interface QuarkLoginStatus {
    data object Unknown : QuarkLoginStatus
    data object Checking : QuarkLoginStatus
    data object SignedOut : QuarkLoginStatus
    data object Restored : QuarkLoginStatus
    data class Verified(val nickname: String) : QuarkLoginStatus
    data object Expired : QuarkLoginStatus
}

internal class QuarkWebSession(initial: String = "") {
    private val pairs = linkedMapOf<String, String>()

    init { initial.split(';').forEach(::update) }

    val header get() = pairs.entries.joinToString("; ") { (name, value) -> "$name=$value" }
    val uid get() = pairs["__uid"]
    val authenticated get() = "__puus" in pairs || "__pus" in pairs

    fun receive(headers: List<String>) {
        for (line in headers) {
            val expired = line.split(';').drop(1).any { it.trim().equals("Max-Age=0", true) }
            val field = line.substringBefore(';')
            if (expired) pairs.remove(field.substringBefore('=').trim()) else update(field)
        }
    }

    private fun update(field: String) {
        val name = field.substringBefore('=').trim()
        val value = field.substringAfter('=', "").trim()
        if (name !in accountCookies || value.length > 8192 || value.any { it !in '!'..'~' }) return
        if (value.isEmpty()) pairs.remove(name) else pairs[name] = value
    }
}

internal class QuarkWebReply(val status: Int, val json: JSONObject) {
    val data get() = json.optJSONObject("data")
    val code get() = json.optInt("code", Int.MIN_VALUE)
    val serverMessage get() = json.optString("message").ifBlank { json.optString("msg") }
    val needsLogin get() = status == 401 || code == 401 || json.optInt("status") == 401 ||
        serverMessage.contains("not login", true) || serverMessage.contains("no login", true) ||
        serverMessage.contains("请登录") || serverMessage.contains("未登录") || serverMessage.contains("登录失效")
    val ok get() = status in 200..299 && code == 0

    fun requireSuccess(): QuarkWebReply {
        if (needsLogin) throw DriveAuthRequired()
        check(ok) {
            when {
                serverMessage.contains("提取码") || serverMessage.contains("passcode", true) -> "夸克分享需要有效的提取码"
                serverMessage.contains("过期") || serverMessage.contains("取消分享") -> "这个夸克分享已失效"
                serverMessage.contains("容量") || serverMessage.contains("空间不足") -> "夸克网盘剩余空间不足"
                status == 429 -> "访问夸克网盘太频繁，请稍后重试"
                else -> "夸克网盘暂时无法完成操作（${if (status == 200 && code != Int.MIN_VALUE) code else status}）"
            }
        }
        return this
    }
}

internal class QuarkWebAuth(private val context: PlatformContext) {
    private val http = NetworkClient(connectTimeoutMillis = 10_000, callTimeoutMillis = 20_000, observeRelayTraffic = false)
    private val gate = Mutex()
    private val signedIn = MutableStateFlow<QuarkWebAccount?>(null)
    val account = signedIn.asStateFlow()
    private val login = MutableStateFlow<QuarkLoginStatus>(QuarkLoginStatus.Unknown)
    val loginStatus = login.asStateFlow()
    private var session: QuarkWebSession? = null
    private var loaded = false

    /** Restore this app's existing session locally, without making an account request. */
    suspend fun restoreLoginStatus() = withContext(Dispatchers.IO) {
        gate.withLock {
            try { restore() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* The status stays unknown if local storage is unavailable. */ }
        }
    }

    suspend fun <T> useSession(accountProof: Boolean = false,
        block: suspend (QuarkWebSession?) -> T,
    ): T = withContext(Dispatchers.IO) {
        gate.withLock {
            restore()
            val current = session
            val before = current?.header
            val result = try {
                block(current)
            } catch (expired: DriveAuthRequired) {
                if (current != null) clear(expired = true)
                throw expired
            } finally {
                val owner = signedIn.value
                if (session === current && current != null && owner != null && current.header != before) {
                    if (!current.authenticated || sessionId(current) != owner.id) clear(expired = true)
                    else persist(current, owner)
                }
            }
            // A public share listing also succeeds without an account. Only existing
            // account-owned media operations can confirm a restored session this way.
            val owner = signedIn.value
            if (accountProof) {
                if (current == null || owner == null) throw DriveAuthRequired()
                requireCurrent(current)
                login.value = QuarkLoginStatus.Verified(owner.nickname)
            }
            result
        }
    }

    suspend fun signOut(expected: QuarkWebAccount? = signedIn.value) = withContext(Dispatchers.IO) {
        gate.withLock {
            check(expected != null && signedIn.value === expected) { "当前账号已变化，请重新确认。" }
            clear()
        }
    }

    // Quark's public Web sign-in. Protocol cross-checked with xingzhe11011/quark-drive
    // and imeiming/quark-drive. The user confirms the ticket in Quark.
    suspend fun signIn(onCode: (String) -> Unit) {
        val parameters = mapOf("client_id" to "532", "v" to "1.2", "request_id" to randomUuid())
        val challenge = call("$Cas/getTokenForQrcodeLogin", parameters).json
        val token = challenge.optJSONObject("data")?.optJSONObject("members")?.optString("token").orEmpty()
        check(challenge.optInt("status") == 2_000_000 && token.isNotBlank()) { "夸克登录二维码暂时不可用" }
        val qr = "https://su.quark.cn/4_eMHBJ".toHttpUrl().newBuilder()
            .addQueryParameter("token", token).addQueryParameter("client_id", "532")
            .addQueryParameter("ssb", "weblogin").addQueryParameter("uc_param_str", "")
            .addQueryParameter("uc_biz_str", "S:custom|OPT:SAREA@0|OPT:IMMERSIVE@1|OPT:BACK_BTN_STYLE@0")
            .build().toString()
        onCode(qr)
        val ticket = withTimeoutOrNull(180_000L) { awaitTicket(parameters + ("token" to token)) }
            ?: error("二维码已过期，请重新获取")
        val grant = QuarkWebSession()
        val response = call("$QuarkWeb/account/info", mapOf("st" to ticket, "lw" to "scan"), session = grant)
        check(response.status in 200..299 && response.json.optBoolean("success", true)) { "夸克未确认本次扫码登录" }
        authorize(grant)
    }

    suspend fun authorizeBrowser(header: String): Boolean {
        val grant = QuarkWebSession(header)
        if (!grant.authenticated || sessionId(grant) == null) return false
        return try {
            authorize(grant)
            true
        } catch (_: DriveAuthRequired) {
            false
        }
    }

    private suspend fun awaitTicket(query: Map<String, String>): String {
        while (true) {
            delay(2_000L)
            val reply = call("$Cas/getServiceTicketByQrcodeToken", query).json
            when (reply.optInt("status")) {
                2_000_000 -> return reply.optJSONObject("data")?.optJSONObject("members")?.optString("service_ticket")
                    ?.takeIf { it.isNotBlank() } ?: error("夸克未返回登录凭证，请重新扫码")
                50_004_001 -> continue
                50_004_002 -> error("二维码已过期，请重新获取")
                50_004_004 -> error("已取消夸克登录")
                else -> error("夸克未确认本次扫码登录，请重试")
            }
        }
    }

    private suspend fun authorize(grant: QuarkWebSession) = withContext(Dispatchers.IO) {
        gate.withLock {
            if (!grant.authenticated) throw DriveAuthRequired()
            val profile = call("$QuarkWeb/account/info", mapOf("fr" to "pc", "platform" to "pc"), session = grant)
            val nickname = profile.data?.optString("nickname").orEmpty()
            val id = sessionId(grant)
            if (profile.status !in 200..299 || profile.needsLogin || !grant.authenticated || id == null || nickname.isBlank()) {
                throw DriveAuthRequired()
            }
            currentCoroutineContext().ensureActive()
            val owner = QuarkWebAccount(id, nickname)
            persist(grant, owner)
            loaded = true
            session = grant
            signedIn.value = owner
            login.value = QuarkLoginStatus.Verified(owner.nickname)
        }
    }

    private fun restore() {
        if (loaded) return
        login.value = QuarkLoginStatus.Checking
        try {
            val stored = readSecret(context, SessionKey)?.let(::JSONObject)
            var status: QuarkLoginStatus = QuarkLoginStatus.SignedOut
            if (stored != null) {
                val restored = QuarkWebSession(stored.optString("cookie"))
                val id = sessionId(restored)
                status = QuarkLoginStatus.Unknown
                if (id != null && restored.authenticated) {
                    session = restored
                    signedIn.value = QuarkWebAccount(id, stored.optString("nickname"))
                    status = QuarkLoginStatus.Restored
                }
            }
            loaded = true
            login.value = status
        } catch (failure: Exception) {
            login.value = QuarkLoginStatus.Unknown
            throw failure
        }
    }

    private fun sessionId(session: QuarkWebSession): String? = session.uid?.let { animeHash("quark-web:$it") }

    /** Called under useSession's gate. A multi-request operation can receive a
     * cookie update between its directory read and its account-owned write. */
    fun requireCurrent(expected: QuarkWebSession) {
        val owner = signedIn.value
        if (owner == null || session !== expected || !expected.authenticated || sessionId(expected) != owner.id)
            throw DriveAuthRequired()
    }

    private fun persist(session: QuarkWebSession, owner: QuarkWebAccount) {
        writeSecret(context, SessionKey, JSONObject().put("cookie", session.header).put("nickname", owner.nickname).toString())
    }

    private fun clear(expired: Boolean = false) {
        if (expired) login.value = QuarkLoginStatus.Expired
        deleteSecret(context, SessionKey)
        loaded = true
        session = null
        signedIn.value = null
        if (!expired) login.value = QuarkLoginStatus.SignedOut
    }

    suspend fun call(base: String, query: Map<String, String> = emptyMap(), body: JSONObject? = null,
        session: QuarkWebSession? = null,
    ): QuarkWebReply {
        val root = base.toHttpUrl()
        val accountHost = root.host in setOf("pan.quark.cn", "drive-pc.quark.cn", "drive.quark.cn")
        check(root.isHttps && root.port == 443 && (accountHost || root.host == "uop.quark.cn"))
        val url = root.newBuilder().apply { query.forEach { (key, value) -> addQueryParameter(key, value) } }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", QuarkBrowserAgent).header("Origin", QuarkWeb).header("Referer", "$QuarkWeb/")
            .apply {
                if (accountHost) session?.header?.takeIf(String::isNotEmpty)?.let { header("Cookie", it) }
                if (body != null) post(body.toString().toRequestBody("application/json".toMediaType()))
            }.build()
        val cookies: ((List<String>) -> Unit)? = if (accountHost) session?.let { it::receive } else null
        val response = try {
            http.executeWithCookies(request, 2L * 1024 * 1024, cookies)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            error("无法连接夸克网盘，请重试")
        }
        return QuarkWebReply(response.code, runCatching { JSONObject(response.text()) }.getOrElse { JSONObject() })
    }
}

internal const val QuarkBrowserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
