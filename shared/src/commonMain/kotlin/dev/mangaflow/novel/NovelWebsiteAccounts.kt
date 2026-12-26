package dev.mangaflow.novel

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import dev.mangaflow.data.SourceHttp
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.Request
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.applicationContext
import dev.mangaflow.platform.storage.deleteSecret
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.writeSecret
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class NovelWebsiteProfile(val userId: String, val displayName: String)
internal class NovelWebsiteRequestAuth(val cookie: String, val route: DownloadRouteSnapshot, val current: () -> Boolean)

internal class NovelWebsiteAccounts private constructor(private val context: PlatformContext) {
    private class WenkuSession(val userInfo: String, val sessionId: String, val profile: NovelWebsiteProfile) {
        fun cookie(): String = if (sessionId.isEmpty()) "jieqiUserInfo=$userInfo"
            else "jieqiUserInfo=$userInfo; PHPSESSID=$sessionId"
    }

    private val root = WENKU_ORIGIN.toHttpUrl()
    private val http = SourceHttp(sourceId = WENKU_ROUTE_ID)
    private val mutation = Mutex()
    private val active = atomic(restoreWenku())
    private val mutableWenkuProfile = MutableStateFlow(active.value?.profile)
    val wenku8Profile = mutableWenkuProfile.asStateFlow()
    // A new login can refresh the same user account. Never use a cookie as a cache key.
    private val mutableSessionRevision = MutableStateFlow(0L)
    val wenkuRevision = mutableSessionRevision.asStateFlow()

    internal fun wenkuRequestAuth(url: HttpUrl): NovelWebsiteRequestAuth? {
        if (!url.isHttps || url.host != root.host || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            !(url.encodedPath.startsWith("/modules/article/") || url.encodedPath.startsWith("/novel/") ||
                url.encodedPath.startsWith("/book/"))) return null
        val session = active.value ?: return null
        val route = systemWenkuRoute() ?: return null
        return NovelWebsiteRequestAuth(session.cookie(), route) { active.value === session }
    }

    suspend fun connectWenku8(credentials: List<String>, expectedRouteRevision: String): NovelWebsiteProfile =
        withContext(Dispatchers.IO) {
            mutation.withLock {
                require(credentials.size == 2) { "文库没有交付有效的登录会话。" }
                val userInfo = credentials[0]
                val sessionId = credentials[1]
                require(acceptedCookie(userInfo) && (sessionId.isEmpty() || acceptedCookie(sessionId))) {
                    "文库没有交付有效的登录会话。"
                }
                val route = requireWenkuRoute(expectedRouteRevision)
                val pending = WenkuSession(userInfo, sessionId, NovelWebsiteProfile("", ""))
                val profile = profileFrom(accountPage("userdetail.php?charset=gbk", "验证文库登录", pending, route))
                requireWenkuRoute(expectedRouteRevision)
                currentCoroutineContext().ensureActive()
                val ready = WenkuSession(userInfo, sessionId, profile)
                writeSecret(context, WENKU_SECRET, JSONObject().put("userInfo", userInfo).put("sessionId", sessionId)
                    .put("userId", profile.userId).put("displayName", profile.displayName).toString())
                active.value = ready
                mutableSessionRevision.value++
                mutableWenkuProfile.value = profile
                profile
            }
        }

    suspend fun disconnectWenku8() = withContext(Dispatchers.IO) {
        mutation.withLock {
            deleteSecret(context, WENKU_SECRET)
            active.value = null
            mutableSessionRevision.value++
            mutableWenkuProfile.value = null
        }
    }

    /** Read the active account's default shelf. The official website owns changes to it. */
    suspend fun wenku8Shelf(): List<NovelBook> = withContext(Dispatchers.IO) {
        val session = active.value ?: throw NovelAccessException("请先连接轻小说文库账号。")
        val url = "modules/article/bookcase.php?charset=gbk"
        val route = systemWenkuRoute() ?: throw NovelAccessException("文库账号书架需要使用系统网络线路。")
        val document = accountPage(url, "读取文库书架", session, route)
        require(active.value === session) { "文库账号已切换，请重新读取书架。" }
        val books = document.select("table.grid a[href], td.odd a[href], td.even a[href]").mapNotNull { row ->
            val link = root.resolve(row.attr("href")) ?: return@mapNotNull null
            if (!link.isHttps || link.host != root.host || link.port != 443) return@mapNotNull null
            val id = bookPath.matchEntire(link.encodedPath)?.groupValues?.get(1)
                ?: link.queryParameter("id")?.takeIf { link.encodedPath == "/modules/article/articleinfo.php" && isPublicNovelId(it) }
                ?: return@mapNotNull null
            val title = row.text().trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
            NovelBook("wenku8", id, title, url = WENKU_ORIGIN + "book/$id.htm")
        }.distinctBy { it.id }
        check(books.isNotEmpty() || document.selectFirst("select[name=classlist]") != null) {
            "文库没有返回可识别的账号书架，请检查官网会话。"
        }
        books
    }

    private fun systemWenkuRoute(): DownloadRouteSnapshot? =
        DownloadRoutingStore.activeSourceSnapshot(WENKU_ROUTE_ID).takeIf { it.mode == DownloadRouteMode.SYSTEM }

    private fun requireWenkuRoute(revision: String): DownloadRouteSnapshot =
        systemWenkuRoute()?.takeIf { DownloadRoutingStore.sourceRevision(WENKU_ROUTE_ID) == revision }
            ?: throw NovelAccessException("轻小说文库的网络线路已变化，请重新打开官网登录。")

    private suspend fun accountPage(
        path: String,
        operation: String,
        session: WenkuSession,
        route: DownloadRouteSnapshot,
    ): Document {
        val url = root.resolve(path)!!
        val request = Request.Builder().url(url).header("Accept", "text/html,application/xhtml+xml")
            .header("User-Agent", "Mozilla/5.0").header("Referer", root.toString())
            .header("Cookie", session.cookie()).build()
        val text = http.request(request, operation, url.toString(), pinnedRoute = route, maximumBytes = 2L * 1024 * 1024,
            decodeText = ::decodeWenkuWebsiteText).text
        return Ksoup.parse(text, url.toString())
    }

    private fun restoreWenku(): WenkuSession? = runCatching {
        val raw = readSecret(context, WENKU_SECRET) ?: return@runCatching null
        val saved = JSONObject(raw)
        val userInfo = saved.optString("userInfo")
        val sessionId = saved.optString("sessionId")
        val profile = NovelWebsiteProfile(saved.optString("userId"), saved.optString("displayName"))
        if (acceptedCookie(userInfo) && (sessionId.isEmpty() || acceptedCookie(sessionId)) &&
            profile.userId.matches(userIdPattern) && profile.displayName.isNotBlank()) WenkuSession(userInfo, sessionId, profile)
        else null
    }.getOrNull()

    private fun profileFrom(doc: Document): NovelWebsiteProfile {
        val identity = doc.select("tr[align=left]").mapNotNull { row ->
            val label = row.selectFirst("td.odd")?.text()?.trim()?.trimEnd('：', ':') ?: return@mapNotNull null
            val value = row.selectFirst("td.even")?.text()?.trim() ?: return@mapNotNull null
            label to value
        }.toMap()
        val id = identity["用户ID"] ?: identity["用戶ID"] ?: ""
        val username = (identity["用户名"] ?: identity["用戶名"] ?: "").take(120)
        if (!id.matches(userIdPattern) || username.isBlank()) {
            throw NovelAccessException("文库没有确认账号身份，请在官网完成登录后重新连接。")
        }
        val nickname = (identity["昵称"] ?: identity["暱稱"] ?: "").substringBefore('(').substringBefore('（').trim().take(120)
        return NovelWebsiteProfile(id, nickname.ifBlank { username })
    }

    companion object {
        const val WENKU_ORIGIN = "https://www.wenku8.net/"
        const val WENKU_LOGIN_URL = WENKU_ORIGIN + "login.php"
        const val WENKU_ROUTE_ID = "novel-wenku8"
        const val LINOVEL_LOGIN_URL = "https://www.linovel.net/auth/login"
        const val SF_LOGIN_URL = "https://passport.sfacg.com/Login.aspx"
        private const val WENKU_SECRET = "novel-wenku8-website-session-v1"
        private val userIdPattern = Regex("[1-9][0-9]{0,19}")
        private val bookPath = Regex("^/book/([1-9][0-9]{0,8})\\.htm$")
        private val singletonLock = SynchronizedObject()
        private var instance: NovelWebsiteAccounts? = null

        fun get(context: PlatformContext): NovelWebsiteAccounts = synchronized(singletonLock) {
            instance ?: NovelWebsiteAccounts(context.applicationContext).also { instance = it }
        }

        internal fun acceptedCookie(value: String): Boolean =
            value.length in 1..8192 && value.all { it in '\u0021'..'\u007e' && it != ';' && it != ',' && it != '"' && it != '\\' }
    }
}

internal fun decodeWenkuWebsiteText(bytes: ByteArray): String =
    runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrElse { decodeNovelText(bytes, "GB18030") }
