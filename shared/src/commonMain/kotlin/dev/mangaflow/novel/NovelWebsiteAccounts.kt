package dev.mangaflow.novel

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.Request
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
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
internal class NovelWebsiteRequestAuth(
    val cookie: String, val route: DownloadRouteSnapshot, val current: () -> Boolean, val rejected: suspend () -> Unit,
)

internal class NovelWebsiteAccounts private constructor(private val context: PlatformContext) {
    private class WenkuSession(val userInfo: String, val sessionId: String, val profile: NovelWebsiteProfile) {
        val confirmations = atomic(0L)
        fun cookie(): String = if (sessionId.isEmpty()) "jieqiUserInfo=$userInfo"
            else "jieqiUserInfo=$userInfo; PHPSESSID=$sessionId"

        fun encoded(expired: Boolean = false) = JSONObject().put("userInfo", userInfo).put("sessionId", sessionId)
            .put("userId", profile.userId).put("displayName", profile.displayName).put("expired", expired).toString()
    }
    private class Saved(val session: WenkuSession?, val state: WenkuAccountState)

    private val root = WENKU_ORIGIN.toHttpUrl()
    private val http = NovelHttp(WENKU_ROUTE_ID, ExperiencePolicyStore.get(context))
    private val mutation = Mutex()
    private val active = atomic<WenkuSession?>(null)
    private val mutableState = MutableStateFlow(restoreWenku().let { saved ->
        active.value = saved.session
        saved.state
    })
    val wenku8State = mutableState.asStateFlow()
    private val mutableWenkuProfile = MutableStateFlow(mutableState.value.profile)
    val wenku8Profile = mutableWenkuProfile.asStateFlow()
    // A new login can refresh the same user account. Never use a cookie as a cache key.
    private val mutableSessionRevision = MutableStateFlow(0L)
    val wenkuRevision = mutableSessionRevision.asStateFlow()

    internal fun wenkuRequestAuth(url: HttpUrl, requested: WenkuOwner? = null): NovelWebsiteRequestAuth? {
        if (!url.isHttps || url.host != root.host || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            !(url.encodedPath.startsWith("/modules/article/") || url.encodedPath.startsWith("/novel/") ||
                url.encodedPath.startsWith("/book/"))) return null
        // A rejected, unreadable or concurrently replaced login is not an instruction
        // to replay this request without the cookie. Only an explicit guest may do so.
        val expected = requested ?: owner()
        val state = mutableState.value
        if (state.status == WenkuStatus.EXPIRED)
            throw NovelAccessException("文库登录已失效，请重新登录或断开账号后重试。", signInRequired = true)
        if (state.status == WenkuStatus.STORAGE)
            throw NovelAccessException("文库登录记录暂不可读，请检查本机记录。", providerDenied = true, accountAction = true)
        if (!current(expected)) throw NovelAccessException("文库账号或线路已变化，请重新读取。")
        if (state.status == WenkuStatus.EMPTY) return null
        val session = active.value ?: throw NovelAccessException("文库账号已变化，请重新读取。")
        val confirmed = session.confirmations.value
        val route = systemWenkuRoute()
            ?: throw NovelAccessException("文库登录仅使用系统线路，请切换线路或断开账号后重试。",
                providerDenied = true, accountAction = true)
        if (!owns(expected, session)) throw NovelAccessException("文库账号或线路已变化，请重新读取。")
        return NovelWebsiteRequestAuth(session.cookie(), route, { owns(expected, session) }) {
            recordFailure(expected, session, confirmed, WenkuIssue.LOGIN)
        }
    }

    internal fun owner() = WenkuOwner(mutableState.value.generation, DownloadRoutingStore.sourceRevision(WENKU_ROUTE_ID))

    fun current(owner: WenkuOwner) = owner.generation == mutableState.value.generation &&
        owner.route == DownloadRoutingStore.sourceRevision(WENKU_ROUTE_ID)

    private fun owns(owner: WenkuOwner, session: WenkuSession) = active.value === session && current(owner)

    private fun requireOwner(owner: WenkuOwner): DownloadRouteSnapshot {
        if (mutableState.value.generation != owner.generation) throw WenkuFailure(WenkuIssue.CHANGED)
        return requireWenkuRoute(owner.route)
    }

    // Hold the writer only for the final owner check and local publication.
    // A slow website must never keep an old login alive after disconnection.
    private fun publish(saved: Saved, replace: Boolean = true) {
        active.value = null
        mutableState.value = saved.state.copy(generation = mutableState.value.generation + 1)
        active.value = saved.session
        mutableWenkuProfile.value = saved.state.profile
        // A rejected request must keep its error visible. No automatic retry
        // or catalogue refresh as an anonymous reader on a login wall.
        if (replace) mutableSessionRevision.value++
    }

    suspend fun reviewWenku8(credentials: List<String>, owner: WenkuOwner): WenkuReview =
        withContext(Dispatchers.IO) {
            val userInfo = credentials.getOrNull(0)
            val sessionId = credentials.getOrNull(1)
            if (credentials.size != 2 || userInfo == null || sessionId == null ||
                !acceptedCookie(userInfo) || sessionId.isNotEmpty() && !acceptedCookie(sessionId))
                throw WenkuFailure(WenkuIssue.LOGIN)
            val route = requireOwner(owner)
            val pending = WenkuSession(userInfo, sessionId, NovelWebsiteProfile("", ""))
            val profile = profileFrom(accountPage(PROFILE_PATH, "验证文库登录", pending, route))
            currentCoroutineContext().ensureActive()
            requireOwner(owner)
            val checkedAt = wallTimeMillis()
            val started = monotonicTimeMillis()
            val ready = WenkuSession(userInfo, sessionId, profile)
            WenkuReview(profile) {
                withContext(Dispatchers.IO) {
                    mutation.withLock {
                        requireOwner(owner)
                        if (monotonicTimeMillis() - started !in 0L..120_000L) throw WenkuFailure(WenkuIssue.REVIEW)
                        currentCoroutineContext().ensureActive()
                        // A failed candidate never replaces the previous working session.
                        try { writeSecret(context, WENKU_SECRET, ready.encoded()) }
                        catch (_: Exception) { throw WenkuFailure(WenkuIssue.SAVE) }
                        publish(Saved(ready, WenkuAccountState(WenkuStatus.VERIFIED, profile, verifiedAt = checkedAt)))
                    }
                }
            }
        }

    suspend fun disconnectWenku8(generation: Long) = withContext(Dispatchers.IO) {
        mutation.withLock {
            if (mutableState.value.generation != generation) throw WenkuFailure(WenkuIssue.CHANGED)
            currentCoroutineContext().ensureActive()
            try { deleteSecret(context, WENKU_SECRET) }
            catch (_: Exception) { throw WenkuFailure(WenkuIssue.SAVE) }
            publish(Saved(null, WenkuAccountState(WenkuStatus.EMPTY)))
        }
    }

    suspend fun rereadWenku8(generation: Long) = withContext(Dispatchers.IO) {
        mutation.withLock {
            if (mutableState.value.generation != generation || mutableState.value.status != WenkuStatus.STORAGE)
                throw WenkuFailure(WenkuIssue.CHANGED)
            val saved = restoreWenku()
            currentCoroutineContext().ensureActive()
            if (saved.state.status == WenkuStatus.STORAGE) throw WenkuFailure(WenkuIssue.SAVE)
            publish(saved)
        }
    }

    private suspend fun recordFailure(owner: WenkuOwner, session: WenkuSession, confirmed: Long, issue: WenkuIssue) =
        withContext(Dispatchers.IO) {
            mutation.withLock {
                if (!owns(owner, session) || session.confirmations.value != confirmed) return@withLock
                val previous = mutableState.value
                if (issue == WenkuIssue.LOGIN) {
                    // Retain the record but quarantine the rejected session,
                    // including after a restart when the secure write succeeds.
                    active.value = null
                    val stored = runCatching { writeSecret(context, WENKU_SECRET, session.encoded(expired = true)) }.isSuccess
                    val detail = if (stored) WenkuStatus.EXPIRED.description
                        else "文库要求重新登录。本次已停用原会话，但无法保存失效标记，请检查系统安全存储。"
                    publish(Saved(null, previous.copy(status = WenkuStatus.EXPIRED, detail = detail)), replace = false)
                } else {
                    val status = if (issue == WenkuIssue.DENIED) WenkuStatus.DENIED else WenkuStatus.UNKNOWN
                    mutableState.value = previous.copy(status = status, detail = issue.message + " 原登录已保留。")
                }
            }
        }

    private suspend fun <T> accountRead(
        owner: WenkuOwner, path: String, operation: String, verify: Boolean,
        parse: (Document, NovelWebsiteProfile) -> T,
    ): T = withContext(Dispatchers.IO) {
        val route = requireOwner(owner)
        val session = active.value ?: throw WenkuFailure(WenkuIssue.LOGIN)
        val confirmed = session.confirmations.value
        if (!owns(owner, session)) throw WenkuFailure(WenkuIssue.CHANGED)
        val outcome = novelReadResult { parse(accountPage(path, operation, session, route), session.profile) }
        currentCoroutineContext().ensureActive()
        if (!owns(owner, session)) throw WenkuFailure(WenkuIssue.CHANGED)
        val result = outcome.getOrElse { error ->
            val issue = error.wenkuIssue()
            recordFailure(owner, session, confirmed, issue)
            throw WenkuFailure(issue, error.novelRetryAt())
        }
        mutation.withLock {
            if (!owns(owner, session)) throw WenkuFailure(WenkuIssue.CHANGED)
            val previous = mutableState.value
            if (verify) {
                // A late rejection from a request started before this profile
                // verification cannot invalidate the newer confirmation.
                session.confirmations.incrementAndGet()
                mutableState.value = previous.copy(status = WenkuStatus.VERIFIED, verifiedAt = wallTimeMillis(),
                    detail = WenkuStatus.VERIFIED.description)
            } else if (previous.attention || previous.status == WenkuStatus.SAVED) {
                val status = if (previous.verifiedAt == 0L) WenkuStatus.ACCESSED else WenkuStatus.VERIFIED
                mutableState.value = previous.copy(status = status, detail = status.description)
            }
        }
        result
    }

    suspend fun verifyWenku8(owner: WenkuOwner): Unit = accountRead(owner, PROFILE_PATH, "验证文库登录", true) { doc, expected ->
        if (profileFrom(doc).userId != expected.userId) throw WenkuFailure(WenkuIssue.LOGIN)
    }

    /** Read the active account's default shelf. The official website owns changes to it. */
    suspend fun wenku8Shelf(owner: WenkuOwner): List<NovelBook> =
        accountRead(owner, "modules/article/bookcase.php?charset=gbk", "读取文库书架", false) { document, _ ->
            val books = document.select("table.grid a[href], td.odd a[href], td.even a[href]").mapNotNull { row ->
                val link = root.resolve(row.attr("href")) ?: return@mapNotNull null
                if (!link.isHttps || link.host != root.host || link.port != 443 ||
                    link.username.isNotEmpty() || link.password.isNotEmpty()) return@mapNotNull null
                val id = bookPath.matchEntire(link.encodedPath)?.groupValues?.get(1)
                    ?: link.queryParameter("id")?.takeIf { link.encodedPath == "/modules/article/articleinfo.php" && isPublicNovelId(it) }
                    ?: return@mapNotNull null
                val title = row.text().trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
                NovelBook("wenku8", id, title, url = WENKU_ORIGIN + "book/$id.htm")
            }.distinctBy { it.id }
            if (books.isEmpty() && document.selectFirst("select[name=classlist]") == null) throw WenkuFailure(WenkuIssue.UNKNOWN)
            books
        }

    private fun systemWenkuRoute(): DownloadRouteSnapshot? =
        DownloadRoutingStore.activeSourceSnapshot(WENKU_ROUTE_ID).takeIf { it.mode == DownloadRouteMode.SYSTEM }

    private fun requireWenkuRoute(revision: String): DownloadRouteSnapshot =
        systemWenkuRoute()?.takeIf { DownloadRoutingStore.sourceRevision(WENKU_ROUTE_ID) == revision }
            ?: throw WenkuFailure(WenkuIssue.ROUTE)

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
        return Ksoup.parse(text, url.toString()).also { doc ->
            if (doc.novelChallenge()) throw WenkuFailure(WenkuIssue.DENIED)
            if (doc.wenkuLoginPage()) throw WenkuFailure(WenkuIssue.LOGIN)
        }
    }

    private fun restoreWenku(): Saved = runCatching {
        val raw = readSecret(context, WENKU_SECRET) ?: return@runCatching Saved(null, WenkuAccountState(WenkuStatus.EMPTY))
        val saved = JSONObject(raw)
        val userInfo = saved.opt("userInfo") as String
        val sessionId = if (saved.has("sessionId")) saved.opt("sessionId") as String else ""
        val profile = NovelWebsiteProfile(saved.opt("userId") as String, saved.opt("displayName") as String)
        require(acceptedCookie(userInfo) && (sessionId.isEmpty() || acceptedCookie(sessionId)) &&
            profile.userId.matches(userIdPattern) && profile.displayName.isNotBlank() && profile.displayName.length <= 120)
        require(!saved.has("expired") || saved.opt("expired") is Boolean)
        if (saved.optBoolean("expired")) Saved(null, WenkuAccountState(WenkuStatus.EXPIRED, profile))
        else Saved(WenkuSession(userInfo, sessionId, profile), WenkuAccountState(WenkuStatus.SAVED, profile))
    }.getOrElse { Saved(null, WenkuAccountState(WenkuStatus.STORAGE)) }

    private fun profileFrom(doc: Document): NovelWebsiteProfile {
        val identity = doc.select("tr[align=left]").mapNotNull { row ->
            val label = row.selectFirst("td.odd")?.text()?.trim()?.trimEnd('：', ':') ?: return@mapNotNull null
            val value = row.selectFirst("td.even")?.text()?.trim() ?: return@mapNotNull null
            label to value
        }
        fun field(first: String, second: String) = identity.filter { it.first == first || it.first == second }
            .map { it.second }.distinct().singleOrNull().orEmpty()
        val id = field("用户ID", "用戶ID")
        val username = field("用户名", "用戶名").take(120)
        if (!id.matches(userIdPattern) || username.isBlank()) {
            throw WenkuFailure(WenkuIssue.UNKNOWN)
        }
        val nickname = field("昵称", "暱稱").substringBefore('(').substringBefore('（').trim().take(120)
        return NovelWebsiteProfile(id, nickname.ifBlank { username })
    }

    companion object {
        const val WENKU_ORIGIN = "https://www.wenku8.net/"
        const val WENKU_LOGIN_URL = WENKU_ORIGIN + "login.php"
        const val WENKU_ROUTE_ID = "novel-wenku8"
        const val LINOVEL_LOGIN_URL = "https://www.linovel.net/auth/login"
        const val SF_LOGIN_URL = "https://passport.sfacg.com/Login.aspx"
        private const val WENKU_SECRET = "novel-wenku8-website-session-v1"
        private const val PROFILE_PATH = "userdetail.php?charset=gbk"
        private val userIdPattern = Regex("[1-9][0-9]{0,19}")
        private val bookPath = Regex("^/book/([1-9][0-9]{0,8})\\.htm$")
        private val singletonLock = SynchronizedObject()
        @kotlin.concurrent.Volatile private var instance: NovelWebsiteAccounts? = null

        /** Settings badges never start or wait for secure-storage restoration. */
        internal fun initialized(): NovelWebsiteAccounts? = instance

        fun get(context: PlatformContext): NovelWebsiteAccounts = synchronized(singletonLock) {
            instance ?: NovelWebsiteAccounts(context.applicationContext).also { instance = it }
        }

        internal fun acceptedCookie(value: String): Boolean =
            value.length in 1..8192 && value.all { it in '\u0021'..'\u007e' && it != ';' && it != ',' && it != '"' && it != '\\' }
    }
}

internal fun decodeWenkuWebsiteText(bytes: ByteArray): String =
    runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrElse { decodeNovelText(bytes, "GB18030") }
