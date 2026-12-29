package dev.mangaflow.account

import dev.mangaflow.platform.*

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

import dev.mangaflow.platform.PlatformContext as Context
import dev.mangaflow.platform.storage.applicationContext
import dev.mangaflow.platform.storage.cacheDir
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.data.CopyAnonymousIdentityStore
import dev.mangaflow.data.CopyMangaConfig
import dev.mangaflow.data.Manga
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.SourceCooldown
import dev.mangaflow.data.SourceHttp
import dev.mangaflow.data.SourceResponse
import dev.mangaflow.data.sourceClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import dev.mangaflow.net.DownloadProxyType
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.FormBody
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.net.NetworkFailureKind
import dev.mangaflow.net.Request
import dev.mangaflow.net.networkFailureKind
import dev.mangaflow.net.networkTlsFailureDetail
import dev.mangaflow.json.JSONObject
import dev.mangaflow.novel.CopyNovelCloudEntry
import dev.mangaflow.novel.NovelBook
import dev.mangaflow.novel.copyNovelCommentLength
import dev.mangaflow.novel.novelMediaUrl
import dev.mangaflow.platform.ConcurrentMap as ConcurrentHashMap

/** Complete read-only account evidence; absent chapter data is not an unread marker. */
data class CopyAccountSyncSnapshot(
    val favorites: List<Manga>,
    val progress: Map<String, CloudHistoryEntry>,
    val favoritesReady: Boolean = false,
    val progressReady: Boolean = false,
    val favoritesError: String? = null,
    val progressError: String? = null,
)

enum class CopyAccountSyncDomain { FAVORITES, PROGRESS }

/** Runtime observations only. Clearing or replacing credentials resets their evidence. */
enum class CopySessionAccess(val label: String, val detail: String, val needsAttention: Boolean = false) {
    NONE("未连接", "连接后可查看云端书架与阅读历史"),
    SAVED("本机已恢复", "尚未核验本次登录，读取云端书架时会核对"),
    ACCEPTED("最近访问成功", "云端书架与阅读历史使用这份登录信息"),
    REJECTED("需要重新登录", "站点拒绝了这次登录。请退出后重新登录，本机书架和进度保留。", true),
    LIMITED("访问受限", "站点拒绝了这次访问。请稍后重试，登录信息仍保存在本机。", true),
}

enum class CopyLoginRoute(val label: String) {
    COPY_SETTINGS("拷贝设置"),
    SYSTEM("跟随系统"),
}

/** Relay's owner-only routes. Public catalogs, pages and downloads never use this client. */
class CopyAccountRepository(context: Context) {
    private val store = AccountTokenStore(context)
    // Relay's HttpClient requests use HTTP/1.1. Keep that wire profile for
    // owner requests instead of negotiating OkHttp's default HTTP/2 path.
    private val accountClient = sourceClient(http1Only = true)
    // Owner profile/member requests never inherit public-reader cooldowns.
    private val accountPauses = ConcurrentHashMap<String, SourceCooldown>()
    private val accountHttp = SourceHttp(accountClient, accountPauses, sourceId = COPY_SOURCE_ID, http1Only = true)
    private val appContext = context.applicationContext
    private val restorationControl by lazy { preferences(appContext, "mangaflow_account_restoration") }
    private var logoutRequested = false
    private val appProtocol by lazy { CopyAppAccountProtocol(CopyAnonymousIdentityStore.load(appContext)) }
    private val requests = Mutex()
    // Explicit novel posts have their own ordering. They use the committed lease and shared
    // owner cooldown, but need not wait for unrelated shelf/history reads and progress sync.
    private val novelCommentPosts = Mutex()
    private val sessionLock = SynchronizedObject()
    private val mutableProfile = MutableStateFlow<AccountProfile?>(null)
    val profile: StateFlow<AccountProfile?> = mutableProfile.asStateFlow()
    private val observedAccess = MutableStateFlow(CopySessionAccess.NONE)
    private var accessRequest = 0L
    private var lastObservation = 0L
    val access: StateFlow<CopySessionAccess> = observedAccess.asStateFlow()
    @kotlin.concurrent.Volatile private var version = 0L
    val sessionVersion: Long get() = version
    internal fun ownsShelfDisplaySession(username: String, expected: Long): Boolean = synchronized(sessionLock) {
        version == expected && sessionCredential != null && mutableProfile.value?.username == username
    }
    /** Only a committed credential contributes to this opaque queue owner; no token leaves the repository. */
    internal fun readingQueueOwner(): CopyReadingOwner? = synchronized(sessionLock) {
        val profile = mutableProfile.value ?: return@synchronized null
        val credential = sessionCredential ?: return@synchronized null
        val digest = sha256(("copy-reading-owner-v1\u0000" + credential.channel.value + "\u0000" + credential.token)
            .encodeToByteArray()).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
        CopyReadingOwner(profile.username, digest, version)
    }
    private var sessionCredential: StoredAccountCredential? = null
    private var pendingLogin: PendingLogin? = null
    val hasPendingLogin: Boolean get() = synchronized(sessionLock) { pendingLogin?.lease?.version == version }
    internal val hasPendingWebsiteLogin: Boolean get() = synchronized(sessionLock) {
        pendingLogin?.lease?.let { it.version == version && it.channel == AccountChannel.WEBSITE } == true
    }
    val canRetryLogin: Boolean get() = synchronized(sessionLock) {
        pendingLogin?.let { it.lease.version == version && monotonicTimeMillis() < it.expiresAt } == true
    }
    private val apiOrigin = "https://api.copy202601.com".toHttpUrl()
    private val websiteOrigin = "https://copy4000.com".toHttpUrl()
    private val webProfileUrl = "https://copy4000.com/api/v2/web/user/info".toHttpUrl()
    private val websiteProfileUrl = "${CopyWebsiteEndpoints.ORIGIN}/api/v2/web/user/info".toHttpUrl()
    private val relayProfileUrl = apiUrl("member/info")
    private val publicConfig = CopyMangaConfig()

    /** A transient verification failure never deletes the protected credential. */
    suspend fun hasSavedLogin(): Boolean = withContext(Dispatchers.IO) {
        !restorationControl.getBoolean("logout_pending", false) && store.read() != null
    }

    suspend fun restore(): AccountProfile? {
        val expected = synchronized(sessionLock) {
            if (logoutRequested && pendingLogin?.lease?.version != version) return null
            version
        }
        return withContext(Dispatchers.IO) {
            requests.withLock {
                ensureVersion(expected)
                val pending = synchronized(sessionLock) { pendingLogin?.takeIf { it.lease.version == expected } }
                if (pending != null) {
                    // Restoration remains local-only. Manual website retries use their own
                    // verification entry point and preserve the session generation.
                    clearPending(pending)
                }
                if (restorationControl.getBoolean("logout_pending", false)) {
                    synchronized(sessionLock) { if (version == expected) logoutRequested = true }
                    ensureVersion(expected)
                    return@withLock null
                }
                val current = synchronized(sessionLock) {
                    if (version != expected) staleSession()
                    mutableProfile.value
                }
                if (current != null) {
                    ensureVersion(expected)
                    return@withLock current
                }
                val credential = store.read()
                ensureVersion(expected)
                if (credential == null) return@withLock null
                val lease = SessionLease(expected, credential, committed = false)
                // Restore only locally recorded identity; never submit a password
                // or call the unrelated profile endpoint during restoration.
                // Older credentials remain stored until an explicit login/logout.
                if (credential.username.length !in 1..160 || credential.username.any(Char::isISOControl) ||
                    credential.nickname.length !in 1..160 || credential.nickname.any(Char::isISOControl)) {
                    return@withLock null
                }
                commit(lease, AccountProfile(credential.username, credential.nickname, locallyRestored = true), persist = false)
            }
        }
    }

    suspend fun loginWithCookie(input: String): AccountProfile {
        val expected = beginAttempt()
        return withContext(Dispatchers.IO) {
            val token = AccountTokenInput.parse(input)
            requests.withLock {
                ensureVersion(expected)
                val pending = retainLogin(SessionLease(expected, StoredAccountCredential(token, AccountChannel.WEB_API), committed = false))
                finishLogin(pending)
            }
        }
    }

    /** Save a password login only after the fixed endpoint confirms a valid token. */
    suspend fun loginWithPassword(username: String, password: String,
        routeChoice: CopyLoginRoute = CopyLoginRoute.COPY_SETTINGS): AccountProfile {
        val expected = beginAttempt()
        return withContext(Dispatchers.IO) {
            val name = username.trim()
            if (name.length !in 1..120 || name.any(Char::isISOControl) ||
                password.length !in 1..256 || password.any(Char::isISOControl)) {
                throw SourceException("账号或密码格式无效，请检查后重新提交。")
            }
            requests.withLock {
                ensureVersion(expected)
                val submission = CopyRelayAccountProtocol.loginRequest(name, password)
                val operation = "账号密码提交"
                val route = try {
                    passwordLoginRoute(routeChoice)
                } catch (failure: DownloadRouteException) {
                    throw SourceException("${operation}未开始。${failure.message.orEmpty()}" +
                        "\n登录站点 · ${submission.request.url.host}\n可在登录页另选线路后手动提交。")
                }
                ensureVersion(expected)
                var observedStatus: Int? = null
                val response = try {
                    accountHttp.request(submission.request, operation, readAccountErrors = true,
                        pinnedRoute = route, maximumBytes = MAX_LOGIN_RESPONSE_BYTES) { observedStatus = it.code }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    ensureVersion(expected)
                    throw loginTransportFailure(error, submission.request.url, routeChoice, route, observedStatus)
                }
                ensureVersion(expected)
                val data = envelope(response, submission.request.url, accountHttp, operation,
                    MAX_LOGIN_RESPONSE_BYTES.toInt(), listOf(name, password, submission.passwordField)) as? JSONObject
                    ?: throw SourceException("账号密码提交没有返回有效登录凭据。")
                if (response.statusCode != 200) {
                    throw SourceException("账号密码提交未确认成功（HTTP ${response.statusCode}）。",
                        httpStatus = response.statusCode)
                }
                val token = try {
                    AccountTokenInput.validate(data.opt("token") as? String ?: "")
                } catch (_: SourceException) {
                    throw SourceException("账号密码提交返回的登录凭据格式无效。")
                }
                ensureVersion(expected)
                val lease = SessionLease(expected,
                    StoredAccountCredential(token, AccountChannel.RELAY_WEB), committed = false)
                // HTTP 200 + application code 200 + a valid token confirm login.
                // An independent profile endpoint must not veto that response.
                // Missing optional display fields fall back to the submitted name,
                // not fabricated server profile data.
                val returnedName = data.text("username")
                val returnedNickname = data.text("nickname").ifBlank { data.text("name") }
                val accountName = returnedName.takeIf {
                    it.length in 1..160 && !it.any(Char::isISOControl)
                } ?: name
                val nickname = returnedNickname.takeIf {
                    it.length in 1..160 && !it.any(Char::isISOControl)
                } ?: accountName
                commit(lease, AccountProfile(accountName, nickname), persist = true)
            }
        }
    }

    private fun passwordLoginRoute(choice: CopyLoginRoute): DownloadRouteSnapshot = when (choice) {
        CopyLoginRoute.COPY_SETTINGS -> DownloadRoutingStore.activeSourceSnapshot(COPY_SOURCE_ID)
        CopyLoginRoute.SYSTEM -> DownloadRouteSnapshot(DownloadRouteMode.SYSTEM)
    }

    private fun loginTransportFailure(failure: Exception, url: HttpUrl, choice: CopyLoginRoute,
        route: DownloadRouteSnapshot, status: Int?): SourceException {
        val sourceError = failure as? SourceException
        val routeError = generateSequence<Throwable>(failure) { it.cause }.take(8)
            .filterIsInstance<DownloadRouteException>().firstOrNull()
        val detail = when {
            routeError != null -> "账号密码提交的线路不可用。${routeError.message.orEmpty()}"
            sourceError != null && sourceError.cause == null -> sourceError.message.orEmpty()
            else -> {
                val reason = when (val kind = networkFailureKind(failure)) {
                    NetworkFailureKind.TLS -> networkTlsFailureDetail(failure)?.plus("。")
                        ?: "与登录站点的安全连接未完成。"
                    NetworkFailureKind.TRANSFER_TIMEOUT, NetworkFailureKind.REQUEST_TIMEOUT ->
                        if (status == null) "等待登录响应超时。" else "读取登录响应超时。"
                    null -> "连接中断或登录响应无法读取。"
                    else -> kind.message + "。"
                }
                if (status == null) "${reason}未收到 HTTP 响应，无法确认本次提交结果。"
                else "账号密码提交已收到 HTTP $status，但响应未完整读取。$reason"
            }
        }
        val routeLabel = when (route.mode) {
            DownloadRouteMode.SYSTEM -> "跟随系统"
            DownloadRouteMode.DIRECT -> if (route.relayBinding == null) "应用直连" else "Relay 直连"
            DownloadRouteMode.PROXY -> when {
                route.relayBinding != null -> "Relay 代理"
                route.proxy?.type == DownloadProxyType.SOCKS -> "自定义 SOCKS 代理"
                else -> "自定义 HTTP 代理"
            }
        }
        val changed = choice == CopyLoginRoute.COPY_SETTINGS && runCatching { passwordLoginRoute(choice) }.getOrNull() != route
        val retryAfter = sourceError?.retryAfterSeconds ?: 0L
        val routeHint = if (changed && retryAfter <= 0L) "\n线路设置已改变，再次手动提交会使用当前线路。"
            else if (status == null && retryAfter <= 0L)
                "\n可在本页选择登录线路，再手动提交。"
            else ""
        return SourceException("$detail\n登录站点 · ${url.host}\n请求线路 · $routeLabel$routeHint",
            retryAfterSeconds = retryAfter, httpStatus = sourceError?.httpStatus ?: status)
    }

    /** Retry only the profile check for this website attempt, without submitting another form. */
    internal suspend fun retryWebsiteLogin(): AccountProfile {
        val expected = sessionVersion
        return withContext(Dispatchers.IO) {
            requests.withLock {
                ensureVersion(expected)
                val pending = synchronized(sessionLock) {
                    pendingLogin?.takeIf { it.lease.version == expected && it.lease.channel == AccountChannel.WEBSITE }
                } ?: throw SourceException("本次官网登录已结束，请重新打开登录。")
                if (monotonicTimeMillis() >= pending.expiresAt) {
                    clearPending(pending)
                    throw SourceException("本次登录凭据已过期，请重新打开官网登录。")
                }
                finishLogin(pending)
            }
        }
    }

    /** The actual official form owns password entry, encoding and submission. */
    fun beginWebsiteLogin(): Long = beginAttempt()

    fun cancelWebsiteLogin(expected: Long) = synchronized(sessionLock) {
        if (version == expected) {
            version++
            pendingLogin = null
            accountHttp.cancelAll()
        }
    }

    suspend fun loginWithWebsiteToken(expected: Long, token: String): AccountProfile {
        return withContext(Dispatchers.IO) {
            ensureVersion(expected)
            val candidate = AccountTokenInput.validate(token)
            requests.withLock {
                ensureVersion(expected)
                val lease = SessionLease(expected, StoredAccountCredential(candidate, AccountChannel.WEBSITE), committed = false)
                finishLogin(retainLogin(lease))
            }
        }
    }

    suspend fun logout() {
        synchronized(sessionLock) {
            version++
            logoutRequested = true
            pendingLogin = null
            sessionCredential = null
            observedAccess.value = CopySessionAccess.NONE
            mutableProfile.value = null
        }
        accountHttp.cancelAll()
        withContext(Dispatchers.IO) {
            requests.withLock {
                // A later verified login owns its saved credential. A failed/in-flight login
                // cannot prevent cleanup of the account that the user explicitly left.
                val shouldClear = synchronized(sessionLock) { sessionCredential == null }
                if (shouldClear) {
                    // Keep an explicit logout authoritative even when protected-store cleanup fails.
                    runCatching { restorationControl.edit().putBoolean("logout_pending", true).commit() }
                    store.clear()
                }
            }
        }
    }

    suspend fun favorites(page: Int): CloudPage<Manga> = favoritePage(page, strict = false)

    private suspend fun favoritePage(page: Int, strict: Boolean): CloudPage<Manga> =
        favoriteRows(page, strict, "-datetime_updated").let { result ->
            CloudPage(result.items.map(FavoriteRow::manga), result.hasMore)
        }

    private suspend fun favoriteRows(page: Int, strict: Boolean, ordering: String): CloudPage<FavoriteRow> {
        val lease = requireSession()
        return withContext(Dispatchers.IO) {
            requirePage(page, 1200)
            requests.withLock {
                val offset = page * 18
                val data = accountObject(lease, apiUrl("member/collect/comics", "limit" to "18", "offset" to "$offset",
                    "free_type" to "1", "ordering" to ordering), "个人收藏", maxChars = 1024 * 1024)
                val rows = pageRows(data, offset, 18, "个人收藏", strict)
                val items = rows.items.mapNotNull { row ->
                    row.optJSONObject("comic")?.let(::parseManga)?.let { manga ->
                        FavoriteRow(manga, shelfMetadata(row))
                    }
                }.distinctBy { it.manga.id }
                if (rows.items.isNotEmpty() && items.isEmpty()) throw SourceException("个人收藏中没有可识别的作品资料。")
                if (strict && (rows.items.size != data.optJSONArray("list")?.length() || items.size != rows.items.size)) {
                    throw SourceException("拷贝收藏中有无法识别或重复的作品，尚不能建立完整同步状态。")
                }
                ensureLease(lease)
                CloudPage(items, rows.hasMore)
            }
        }
    }

    /** Full, stable membership only; a partially loaded UI feed never authorizes deletions. */
    suspend fun completeFavorites(): List<Manga> = completeFavoriteRows().map(FavoriteRow::manga)

    private suspend fun completeFavoriteRows(): List<FavoriteRow> {
        val expected = sessionVersion
        suspend fun <T> scan(project: (FavoriteRow) -> T): List<T> {
            val result = mutableListOf<T>()
            val seen = mutableSetOf<String>()
            for (page in 0..1200) {
                ensureVersion(expected)
                val next = favoriteRows(page, strict = true, ordering = "-datetime_updated")
                ensureVersion(expected)
                for (row in next.items) {
                    if (!seen.add(row.manga.id)) throw SourceException("拷贝收藏在读取期间发生变化，请重新检查。")
                    result.add(project(row))
                }
                if (!next.hasMore) return result
            }
            throw SourceException("拷贝收藏尚未完整读取，请稍后重试。")
        }
        // The first scan proves membership and order; only the second scan supplies full records.
        val first = scan { it.manga.id }
        val second = scan { it }
        if (first.size != second.size || first.indices.any { first[it] != second[it].manga.id }) {
            throw SourceException("拷贝收藏在读取期间发生变化，请重新检查后同步。")
        }
        ensureVersion(expected)
        return second
    }

    /** Independent stable reads share the existing one-request account gate, never extra origin fanout. */
    suspend fun completeSyncSnapshot(
        includeFavorites: Boolean = true,
        includeProgress: Boolean = true,
        onDomainRead: suspend (CopyAccountSyncSnapshot, CopyAccountSyncDomain) -> Unit = { _, _ -> },
    ): CopyAccountSyncSnapshot {
        val expected = sessionVersion
        val callbackContext = currentCoroutineContext().minusKey(Job)
        return supervisorScope {
            val favorites = async(Dispatchers.Default) {
                val read: AccountDomainRead<List<FavoriteRow>> = if (!includeFavorites) AccountDomainRead(emptyList<FavoriteRow>(), false, null)
                else try {
                    AccountDomainRead(completeFavoriteRows(), true, null)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    ensureVersion(expected)
                    AccountDomainRead(emptyList(), false, failure.message ?: "拷贝收藏暂时无法读取，请重试。")
                }
                ensureVersion(expected)
                if (includeFavorites) withContext(callbackContext) {
                    ensureVersion(expected)
                    onDomainRead(CopyAccountSyncSnapshot(read.value.map(FavoriteRow::manga), emptyMap(),
                        favoritesReady = read.ready, favoritesError = read.error), CopyAccountSyncDomain.FAVORITES)
                }
                read
            }
            val history = async(Dispatchers.Default) {
                val read: AccountDomainRead<List<CloudHistoryEntry>> = if (!includeProgress) AccountDomainRead(emptyList<CloudHistoryEntry>(), false, null)
                else try {
                    suspend fun <T> scanHistory(project: (CloudHistoryEntry) -> T): List<T> {
                        val result = mutableListOf<T>()
                        val seen = mutableSetOf<String>()
                        for (page in 0..500) {
                            ensureVersion(expected)
                            val next = historyPage(page, strict = true)
                            ensureVersion(expected)
                            for (entry in next.items) {
                                if (!seen.add(entry.manga.id)) throw SourceException("拷贝阅读记录在读取期间发生变化，请重新检查。")
                                result.add(project(entry))
                            }
                            if (!next.hasMore) return result
                        }
                        throw SourceException("拷贝阅读记录尚未完整读取，请稍后重试。")
                    }
                    val first = scanHistory { it.manga.id to it.chapterId }
                    val second = scanHistory { it }
                    if (first.size != second.size || first.indices.any { index ->
                            val (id, chapter) = first[index]
                            val entry = second[index]
                            id != entry.manga.id || chapter != entry.chapterId
                        })
                        throw SourceException("拷贝阅读记录在读取期间发生变化，请重新检查。")
                    AccountDomainRead(second, true, null)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    ensureVersion(expected)
                    AccountDomainRead(emptyList(), false, failure.message ?: "拷贝阅读记录暂时无法读取，请重试。")
                }
                ensureVersion(expected)
                if (includeProgress) withContext(callbackContext) {
                    ensureVersion(expected)
                    val verified = read.value.filter { UUID_PATTERN.matches(it.chapterId) && it.chapterId.any { c -> c != '0' && c != '-' } }
                        .associateBy { it.manga.id }
                    onDomainRead(CopyAccountSyncSnapshot(emptyList(), verified,
                        progressReady = read.ready, progressError = read.error), CopyAccountSyncDomain.PROGRESS)
                }
                read
            }
            val favoriteRead = favorites.await()
            val historyRead = history.await()
            ensureVersion(expected)
            withContext(Dispatchers.Default) {
                var progressError = historyRead.error
                var progressReady = historyRead.ready
                val values = mutableMapOf<String, CloudHistoryEntry>()
                if (progressReady) {
                    favoriteRead.value.forEach { row ->
                        val chapter = row.metadata.chapterId.takeIf { UUID_PATTERN.matches(it) && it.any { c -> c != '0' && c != '-' } }
                        if (chapter != null) values[row.manga.id] = CloudHistoryEntry(row.manga, chapter, row.metadata.chapterTitle)
                    }
                    for (entry in historyRead.value) {
                        if (!UUID_PATTERN.matches(entry.chapterId) || entry.chapterId.none { it != '0' && it != '-' }) continue
                        val previous = values[entry.manga.id]
                        if (previous != null && previous.chapterId != entry.chapterId) {
                            progressReady = false
                            progressError = "拷贝进度在检查期间发生变化，请重新检查后合并。"
                            values.clear()
                            break
                        }
                        values[entry.manga.id] = entry.copy(manga = previous?.manga ?: entry.manga,
                            chapterTitle = entry.chapterTitle.ifBlank { previous?.chapterTitle.orEmpty() })
                    }
                }
                ensureVersion(expected)
                CopyAccountSyncSnapshot(favoriteRead.value.map(FavoriteRow::manga), values,
                    favoriteRead.ready, progressReady, favoriteRead.error, progressError)
            }
        }
    }

    private data class AccountDomainRead<T>(val value: T, val ready: Boolean, val error: String?)

    /**
     * Read only the actual account collection. The API exposes collection/read ordering even
     * when it omits raw times. Modifier is collection time; comic.datetime_updated is not.
     * See fumiama/copymanga 0fdd3f4 ShelfFragment and niuhuan/kobi 2b5ef83 collection sorting.
     * This is deliberately separate from full-import eligibility and never records reading.
     */
    suspend fun completeShelfMetadata(): Map<String, CopyShelfMetadata> {
        val expected = sessionVersion
        suspend fun scan(ordering: String): List<FavoriteRow> {
            val result = mutableListOf<FavoriteRow>()
            val seen = mutableSetOf<String>()
            for (page in 0..1200) {
                ensureVersion(expected)
                val next = favoriteRows(page, strict = true, ordering = ordering)
                ensureVersion(expected)
                for (item in next.items) {
                    if (!seen.add(item.manga.id)) throw SourceException("拷贝书架在读取期间发生变化，请重新检查。")
                    result += item
                }
                if (!next.hasMore) return result
            }
            throw SourceException("拷贝书架尚未完整读取，请稍后重试。")
        }
        val joinedById = scan("-datetime_modifier").withIndex().associate { (index, row) ->
            row.manga.id to row.metadata.copy(joinedOrder = index)
        }
        val reading = scan("-datetime_browse")
        // scan already rejected repeated IDs in either ordering.
        if (joinedById.size != reading.size || reading.any { it.manga.id !in joinedById }) {
            throw SourceException("拷贝收藏在读取期间发生变化，请刷新后重试。")
        }
        val result = reading.withIndex().associate { (index, row) ->
            val prior = joinedById.getValue(row.manga.id)
            // last_browse belongs to this account; comic.last_chapter only describes releases.
            row.manga.id to row.metadata.copy(
                joinedAt = prior.joinedAt, joinedOrder = prior.joinedOrder,
                readOrder = index.takeIf { row.metadata.chapterId.isNotBlank() },
            )
        }
        ensureVersion(expected)
        return result
    }

    private fun shelfMetadata(row: JSONObject): CopyShelfMetadata {
        val browse = row.optJSONObject("last_browse")
        val chapterId = browse?.text("last_browse_id")
            ?.takeIf { SEGMENT_PATTERN.matches(it) && it.any { char -> char != '0' && char != '-' } }.orEmpty()
        return CopyShelfMetadata(
            joinedAt = cloudTime(row, "datetime_modifier"),
            chapterId = chapterId,
            chapterTitle = if (chapterId.isNotBlank()) browse?.text("last_browse_name").orEmpty().take(120) else "",
            readAt = if (chapterId.isNotBlank()) cloudTime(row, "datetime_browse") else null,
        )
    }

    /** A time without a zone stays unknown; the native sort order remains available independently. */
    private fun cloudTime(row: JSONObject, key: String): Long? {
        val raw = row.opt(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: return null
        val numeric = raw.toLongOrNull()
        if (numeric != null) return when (numeric) {
            in 1_000_000_000L..99_999_999_999L -> numeric * 1000L
            in 100_000_000_000L..253_402_300_799_999L -> numeric
            else -> null
        }
        return runCatching { kotlin.time.Instant.parse(raw.replace(' ', 'T')).toEpochMilliseconds() }
            .getOrNull()?.takeIf { it > 0 }
    }

    /** Query is read-only. Never open the authenticated chapter route to inspect a cursor. */
    suspend fun cloudProgress(mangaId: String): CloudHistoryEntry? {
        val lease = requireSession()
        val slug = segment(mangaId)
        return withContext(Dispatchers.IO) {
            requests.withLock {
                val data = accountObject(lease, apiUrl("comic2/$slug/query", "platform" to "3"), "拷贝阅读状态")
                ensureLease(lease)
                val browse = data.optJSONObject("browse") ?: return@withLock null
                val chapterId = browse.text("chapter_uuid")
                if (chapterId.isBlank()) return@withLock null
                val id = uuid(chapterId)
                CloudHistoryEntry(Manga(slug, "", "", sourceId = "copy"), id, browse.text("chapter_name").take(120))
            }
        }
    }

    suspend fun history(page: Int): CloudPage<CloudHistoryEntry> = historyPage(page, strict = false)

    private suspend fun historyPage(page: Int, strict: Boolean): CloudPage<CloudHistoryEntry> {
        val lease = requireSession()
        return withContext(Dispatchers.IO) {
            requirePage(page, 500)
            requests.withLock {
                val offset = page * 20
                val data = accountObject(lease, apiUrl("member/browse/comics", "free_type" to "1", "offset" to "$offset",
                    "limit" to "20", "_update" to "true", "platform" to "3"), "云端阅读记录", maxChars = 512 * 1024)
                val rows = pageRows(data, offset, 20, "云端阅读记录", strict)
                val items = rows.items.mapNotNull { row ->
                    val manga = row.optJSONObject("comic")?.let(::parseManga) ?: return@mapNotNull null
                    val chapterId = row.text("last_chapter_id").takeIf { SEGMENT_PATTERN.matches(it) }.orEmpty()
                    CloudHistoryEntry(manga, chapterId, row.text("last_chapter_name").take(120))
                }.distinctBy { it.manga.id }
                if (rows.items.isNotEmpty() && items.isEmpty()) throw SourceException("云端阅读记录中没有可识别的作品资料。")
                if (strict && (rows.items.size != data.optJSONArray("list")?.length() || items.size != rows.items.size)) {
                    throw SourceException("拷贝阅读记录中有无法识别或重复的作品，请重新检查。")
                }
                ensureLease(lease)
                CloudPage(items, rows.hasMore)
            }
        }
    }

    /** True means a readback confirmed the requested state, including removal. */
    suspend fun setFavorite(mangaId: String, comicUuid: String, favorite: Boolean,
        beforeWrite: suspend () -> Unit = {}): Boolean {
        val lease = requireSession()
        val slug = segment(mangaId)
        val id = uuid(comicUuid)
        return withContext(Dispatchers.IO) {
            requests.withLock {
                beforeWrite()
                ensureLease(lease)
                val queryUrl = apiUrl("comic2/$slug/query", "platform" to "3")
                if (collected(accountObject(lease, queryUrl, "个人收藏状态")) == favorite) {
                    ensureLease(lease)
                    return@withLock true
                }
                val body = FormBody.Builder().add("comic_id", id).add("is_collect", if (favorite) "1" else "0")
                    .add("authorization", "Token ${lease.token}").build()
                accountRequest(lease, apiUrl("member/collect/comic", "platform" to "3"), "更新个人收藏",
                    body = body, beforeSend = beforeWrite)
                val confirmed = accountObject(lease, queryUrl, "个人收藏状态")
                ensureLease(lease)
                collected(confirmed) == favorite
            }
        }
    }

    internal suspend fun novelFavorites(page: Int): CloudPage<CopyNovelCloudEntry> =
        novelAccountPage(page, favorites = true)

    internal suspend fun novelHistory(page: Int): CloudPage<CopyNovelCloudEntry> =
        novelAccountPage(page, favorites = false)

    private suspend fun novelAccountPage(page: Int, favorites: Boolean): CloudPage<CopyNovelCloudEntry> {
        val lease = requireSession()
        requirePage(page, 1200)
        return withContext(Dispatchers.IO) {
            requests.withLock {
                val offset = page * NOVEL_ACCOUNT_PAGE_SIZE
                val operation = if (favorites) "拷贝小说云收藏" else "拷贝小说云历史"
                val route = if (favorites) "member/collect/books" else "member/browse/books"
                val parameters = mutableListOf("limit" to NOVEL_ACCOUNT_PAGE_SIZE.toString(), "offset" to "$offset")
                if (favorites) {
                    parameters += "free_type" to "1"
                    parameters += "ordering" to "-datetime_modifier"
                }
                val data = accountObject(lease, apiUrl(route, *parameters.toTypedArray()), operation, maxChars = 1024 * 1024)
                val rows = pageRows(data, offset, NOVEL_ACCOUNT_PAGE_SIZE, operation, strict = true)
                val items = rows.items.map { row ->
                    val book = row.optJSONObject("book")?.let(::parseNovelAccountBook)
                        ?: throw SourceException("$operation 包含无法识别的小说。")
                    // Cloud positions are volume-level. The book's last_chapter describes a release.
                    val browse = if (favorites) row.optJSONObject("last_browse") else row
                    val id = browse?.optString(if (favorites) "last_browse_id" else "last_chapter_id")
                        ?.takeIf { SEGMENT_PATTERN.matches(it) && it != "0" }.orEmpty()
                    val title = if (id.isNotEmpty()) browse?.text(if (favorites) "last_browse_name" else "last_chapter_name")
                        .orEmpty().take(160) else ""
                    CopyNovelCloudEntry(book, id, title)
                }
                if (items.size != data.optJSONArray("list")?.length() || items.map { it.book.id }.distinct().size != items.size)
                    throw SourceException("$operation 包含重复或缺失记录，请刷新后重试。")
                ensureLease(lease)
                CloudPage(items, rows.hasMore)
            }
        }
    }

    private fun parseNovelAccountBook(row: JSONObject): NovelBook? {
        val id = row.text("path_word").takeIf(SEGMENT_PATTERN::matches) ?: return null
        val title = row.text("name").takeIf(String::isNotBlank) ?: return null
        val authors = row.optJSONArray("author")?.let { list ->
            (0 until list.length()).mapNotNull { list.optJSONObject(it)?.text("name")?.takeIf(String::isNotBlank) }
        }.orEmpty()
        val website = publicConfig.websiteOrigin.trimEnd('/')
        return NovelBook(
            sourceId = COPY_SOURCE_ID,
            id = id,
            title = title,
            author = authors.distinct().joinToString("、"),
            cover = novelMediaUrl(row.text("cover"), "$website/").orEmpty(),
            summary = row.text("brief"),
            url = "$website/book/$id",
            latest = row.optJSONObject("last_chapter")?.text("name").orEmpty().ifBlank { row.text("last_chapter_name") },
            updated = row.text("datetime_updated"),
            remoteUuid = row.text("uuid").takeIf(UUID_PATTERN::matches).orEmpty(),
        )
    }

    /** The caller must invoke this only after the user explicitly submits the draft. */
    internal suspend fun postNovelComment(bookUuid: String, content: String, replyTo: String? = null,
        beforeSend: suspend () -> Unit = {}) {
        val id = bookUuid.takeIf { UUID_PATTERN.matches(it) && it.any { char -> char != '0' && char != '-' } }
            ?: throw SourceException("拷贝小说的作品标识格式无效。")
        val text = content.trim()
        if (text.length > 400 || copyNovelCommentLength(text) !in 3..200)
            throw SourceException("评论长度需为 3 到 200 字。")
        if (replyTo != null && !SEGMENT_PATTERN.matches(replyTo)) throw SourceException("回复的评论标识无效。")
        val lease = requireSession()
        val body = FormBody.Builder().add("book_id", id).add("comment", text).add("reply_id", replyTo.orEmpty()).build()
        withContext(Dispatchers.IO) {
            novelCommentPosts.withLock {
                accountRequest(lease, apiUrl("member/bookcomment", "platform" to "3"), "发表小说评论",
                    body = body, beforeSend = beforeSend)
            }
        }
    }

    /** Read Kira's nullable collection association only for a verified, committed session. */
    suspend fun novelFavorite(bookId: String): Boolean {
        val lease = requireSession()
        val queryUrl = novelQueryUrl(bookId)
        return withContext(Dispatchers.IO) {
            requests.withLock { novelCollected(lease, queryUrl) }
        }
    }

    /** Only an explicit favorite action can reach the write; success requires a fresh account readback. */
    suspend fun setNovelFavorite(bookId: String, bookUuid: String, favorite: Boolean,
        beforeWrite: suspend () -> Unit = {}): Boolean {
        val lease = requireSession()
        val queryUrl = novelQueryUrl(bookId)
        val id = bookUuid.takeIf { UUID_PATTERN.matches(it) && it.any { char -> char != '0' && char != '-' } }
            ?: throw SourceException("拷贝小说的作品标识格式无效。")
        return withContext(Dispatchers.IO) {
            requests.withLock {
                beforeWrite()
                if (novelCollected(lease, queryUrl) == favorite) return@withLock true
                val body = FormBody.Builder().add("book_id", id).add("is_collect", if (favorite) "1" else "0").build()
                accountRequest(lease, apiUrl("member/collect/book", "platform" to "3"), "更新小说收藏",
                    body = body, beforeSend = beforeWrite)
                novelCollected(lease, queryUrl) == favorite
            }
        }
    }

    private fun novelQueryUrl(bookId: String): HttpUrl {
        val slug = bookId.takeIf(SEGMENT_PATTERN::matches) ?: throw SourceException("拷贝小说的作品路径无效。")
        return apiUrl("book/$slug/query", "platform" to "3")
    }

    private suspend fun novelCollected(lease: SessionLease, url: HttpUrl): Boolean {
        val data = accountObject(lease, url, "小说收藏状态")
        ensureLease(lease)
        if (data.opt("is_login") != true) throw SourceException("拷贝未确认小说账号状态，请重新登录。")
        if (data.isNull("collect")) return false
        if (data.integer("collect") == null) throw SourceException("拷贝小说收藏状态无法识别。")
        return true
    }

    /** Only chapter identity is synced. Page images and exact page progress remain on the public/local paths. */
    suspend fun syncChapter(mangaId: String, chapterId: String, beforeWrite: suspend () -> Unit = {}) {
        val lease = requireSession()
        val slug = segment(mangaId)
        val id = uuid(chapterId)
        withContext(Dispatchers.IO) {
            requests.withLock {
                beforeWrite()
                ensureLease(lease)
                val data = accountObject(lease, apiUrl("comic/$slug/chapter2/$id", "platform" to "3"),
                    "云端章节进度同步", maxChars = 8 * 1024 * 1024, beforeSend = beforeWrite)
                val chapter = data.optJSONObject("chapter")
                if (chapter == null || chapter.text("uuid") != id || chapter.text("comic_path_word") != slug) {
                    throw SourceException("云端返回的章节归属不匹配，未确认同步成功。")
                }
                val query = accountObject(lease, apiUrl("comic2/$slug/query", "platform" to "3"), "云端阅读状态")
                ensureLease(lease)
                if (query.optJSONObject("browse")?.text("chapter_uuid") != id) {
                    throw SourceException("云端尚未确认这一章的阅读记录，请稍后手动重试。")
                }
            }
        }
    }

    private suspend fun verify(lease: SessionLease): AccountProfile {
        // Official-page logins verify on that same website; saved legacy channels
        // retain their existing routes. Never promote a browser message alone.
        val data = accountObject(lease, profileUrl(lease), "登录状态验证")
        val username = data.text("username").ifBlank { data.text("mobile") }.ifBlank { data.text("email") }
        val nickname = data.text("nickname").ifBlank { data.text("name") }.ifBlank { username }
        if (username.length !in 1..160 || nickname.length > 160 ||
            username.any(Char::isISOControl) || nickname.any(Char::isISOControl)) {
            throw SourceException("来源没有返回有效的账号资料。")
        }
        return AccountProfile(username, nickname)
    }

    private fun profileUrl(lease: SessionLease): HttpUrl = when (lease.channel) {
        AccountChannel.APP -> CopyAppAccountProtocol.profileUrl
        AccountChannel.WEB_API -> relayProfileUrl
        AccountChannel.WEB -> webProfileUrl
        AccountChannel.WEBSITE -> websiteProfileUrl
        AccountChannel.RELAY_WEB -> CopyRelayAccountProtocol.profileUrl
    }

    private fun websiteRequest(url: HttpUrl): Request.Builder = Request.Builder().url(url)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/155.0.0.0 Safari/537.36 Edg/155.0.0.0")
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("platform", "2").header("Origin", "https://${url.host}")
            .header("Referer", if (url == websiteProfileUrl) "${CopyWebsiteEndpoints.ORIGIN}/web/person/home"
                else "https://copy4000.com/web/login/loginByAccount?url=person%2Fhome")
            .header("sec-ch-ua", "\"Microsoft Edge\";v=\"155\", \"Chromium\";v=\"155\", \"Not(A:Brand\";v=\"24\"")
            .header("sec-ch-ua-mobile", "?0").header("sec-ch-ua-platform", "\"Windows\"")
            .header("sec-fetch-site", "same-origin").header("sec-fetch-mode", "cors").header("sec-fetch-dest", "empty")
            .header("Cookie", "webp=1")

    private suspend fun accountObject(lease: SessionLease, url: HttpUrl, operation: String,
        maxChars: Int = 256 * 1024, beforeSend: suspend () -> Unit = {}): JSONObject =
        accountRequest(lease, url, operation, maxChars = maxChars, beforeSend = beforeSend) as? JSONObject
            ?: throw SourceException("$operation 没有返回有效数据，请稍后重试。")

    private suspend fun accountRequest(lease: SessionLease, url: HttpUrl, operation: String,
        body: FormBody? = null, maxChars: Int = 256 * 1024,
        beforeSend: suspend () -> Unit = {}): Any? {
        ensureLease(lease)
        val method = if (body == null) "GET" else "POST"
        if (!allowed(url, method) || (!lease.committed && url != profileUrl(lease))) {
            throw SourceException("该操作不属于个人账号接口，未发送登录凭据。")
        }
        val websiteProfile = (lease.channel == AccountChannel.WEB && url == webProfileUrl) ||
            (lease.channel == AccountChannel.WEBSITE && url == websiteProfileUrl)
        val request = if (method == "POST" && url.encodedPath == NOVEL_COMMENT_PATH) {
            Request.Builder().url(url).header("Accept", "application/json")
                .header("Origin", CopyWebsiteEndpoints.ORIGIN)
                .header("Referer", "${CopyWebsiteEndpoints.ORIGIN}/")
                .header("sec-fetch-site", "same-site")
                .header("Authorization", "Token ${lease.token}")
                .post(requireNotNull(body)).build()
        } else if (lease.channel == AccountChannel.RELAY_WEB) {
            CopyRelayAccountProtocol.memberRequest(url, lease.token, body)
        } else if (!websiteProfile) {
            val appUrl = url.newBuilder().removeAllQueryParameters("_t").removeAllQueryParameters("_update")
                .setQueryParameter("platform", "3").apply {
                if (CHAPTER_PATH.matches(url.encodedPath)) {
                    setQueryParameter("in_mainland", "false")
                    setQueryParameter("request_id", "")
                }
            }.build()
            appProtocol.memberRequest(appUrl, lease.token, body)
        } else {
            // Website-issued credentials are checked by the official website profile.
            val builder = websiteRequest(url).header("Authorization", "Token ${lease.token}")
            if (body != null) builder.post(body)
            builder.build()
        }
        beforeSend()
        ensureLease(lease)
        // Verify the isolated official form over the same system network used by its browser.
        val verificationRoute = if (lease.channel == AccountChannel.WEBSITE && websiteProfile)
            DownloadRouteSnapshot(DownloadRouteMode.SYSTEM) else null
        val order = synchronized(sessionLock) { ++accessRequest }
        try {
            val response = accountHttp.request(request, operation, readAccountErrors = true, pinnedRoute = verificationRoute)
            ensureLease(lease)
            val result = envelope(response, request.url, accountHttp, operation, maxChars, listOf(lease.token))
            if (lease.channel == AccountChannel.RELAY_WEB && response.statusCode != 200) {
                throw SourceException("$operation 未确认成功（HTTP ${response.statusCode}）。", httpStatus = response.statusCode)
            }
            ensureLease(lease)
            // Only an owner endpoint supplies evidence. Public catalogue/query replies
            // can succeed anonymously and must never dismiss an authorization warning.
            if (url.encodedPath.contains("/member/") && response.statusCode in 200..299)
                observeAccess(lease, order, CopySessionAccess.ACCEPTED)
            return result
        } catch (error: Exception) {
            ensureLease(lease)
            when ((error as? SourceException)?.httpStatus) {
                401 -> observeAccess(lease, order, CopySessionAccess.REJECTED)
                403 -> observeAccess(lease, order, CopySessionAccess.LIMITED)
            }
            throw error
        }
    }

    private fun observeAccess(lease: SessionLease, order: Long, result: CopySessionAccess) = synchronized(sessionLock) {
        // A slow background read must not erase the result of a newer interactive request.
        if (lease.committed && version == lease.version && sessionCredential === lease.credential && order > lastObservation) {
            lastObservation = order
            if (result != CopySessionAccess.LIMITED || observedAccess.value != CopySessionAccess.REJECTED)
                observedAccess.value = result
        }
    }

    private fun envelope(response: SourceResponse, url: HttpUrl, http: SourceHttp, operation: String, maxChars: Int,
        secrets: List<String> = emptyList()): Any? {
        if (response.text.length > maxChars) throw SourceException("$operation 返回的数据过大。")
        val root = try { JSONObject(response.text) } catch (_: Exception) {
            throw SourceException("$operation 返回的数据无法识别（HTTP ${response.statusCode}），请稍后重试。",
                retryAfterSeconds = response.retryAfterSeconds, httpStatus = response.statusCode)
        }
        val code = if (response.statusCode in setOf(209, 210) || response.statusCode >= 400) response.statusCode
            else root.integer("code") ?: throw SourceException("$operation 缺少有效状态。")
        val message = accountSourceMessage(root, secrets)
        when (code) {
            401, 403 -> {
                val retry = if (code == 403) http.rememberPause(url, response.retryAfterSeconds, code) else 0L
                val detail = if (message.isNotBlank()) "：$message" else if (code == 403) "，当前访问受限。"
                    else "，请重新登录。"
                val wait = if (retry > 0) " ${retry} 秒后可重试。" else ""
                throw SourceException("$operation 未通过（$code）$detail$wait", retryAfterSeconds = retry, httpStatus = code)
            }
            503 -> {
                val retry = http.rememberPause(url, response.retryAfterSeconds, code)
                throw SourceException("$operation 来源暂时繁忙，${retry} 秒后可重试。", retryAfterSeconds = retry, httpStatus = code)
            }
            209, 429 -> {
                val retry = http.rememberPause(url, response.retryAfterSeconds, code)
                throw SourceException("$operation 暂时被来源限制（$code）" +
                    (if (message.isNotBlank()) "：$message" else "，请稍后重试。") +
                    (if (retry > 0) "（$retry 秒后可重试）" else ""),
                    retryAfterSeconds = retry, httpStatus = code)
            }
            210 -> {
                val retry = http.rememberPause(url, response.retryAfterSeconds, code)
                val detail = if (message.isNotBlank()) "：$message" else "，来源未提供具体原因，请稍后重试。"
                val retryHint = if (retry > 0) "（$retry 秒后可重试）" else ""
                throw SourceException("$operation 未成功（210）$detail$retryHint", retryAfterSeconds = retry, httpStatus = code)
            }
        }
        if (code != 200) {
            throw SourceException("$operation 失败（$code）" +
                (if (message.isNotBlank()) "：$message" else "，请核对账号信息或稍后重试。"), httpStatus = code)
        }
        return root.opt("results").takeUnless { it == JSONObject.NULL }
    }

    private fun accountSourceMessage(root: JSONObject, secrets: List<String>): String {
        val results = root.optJSONObject("results")
        var message = listOf(root.opt("message"), root.opt("detail"), results?.opt("message"), results?.opt("detail"))
            .filterIsInstance<String>().filter(String::isNotBlank).distinct().joinToString("；")
        // Only the short, human-readable message is displayed, never the raw
        // response. Redact submitted secrets before truncating a message.
        for (secret in secrets.filter(String::isNotEmpty).sortedByDescending(String::length)) {
            message = message.replace(secret, "[已隐藏]")
        }
        return message.take(512).replace(Regex("[\\p{Cc}\\p{Cf}]"), " ")
            .replace(Regex("(?i)(token|authorization|cookie)\\s*[:=]\\s*(?:(?:Token|Bearer)\\s+)?[^\\s;,]+"), "$1=[已隐藏]")
            .trim().take(240)
    }

    private fun apiUrl(route: String, vararg parameters: Pair<String, String>): HttpUrl =
        apiOrigin.newBuilder().addPathSegments("api/v3/$route").apply {
            parameters.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()

    private fun allowed(url: HttpUrl, method: String): Boolean {
        if (url.scheme != "https" || url.port != 443 ||
            url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null) return false
        if (url.host == websiteOrigin.host) return method == "GET" && url == webProfileUrl
        if (url == websiteProfileUrl) return method == "GET"
        if (url == CopyAppAccountProtocol.profileUrl || url == relayProfileUrl) return method == "GET"
        if (url.host != apiOrigin.host) return false
        val path = url.encodedPath
        if (method == "POST") return path == "/api/v3/member/collect/comic" ||
            path == "/api/v3/member/collect/book" || path == NOVEL_COMMENT_PATH
        if (method != "GET") return false
        if (path in setOf(
                "/api/v3/member/collect/comics", "/api/v3/member/browse/comics",
                "/api/v3/member/collect/books", "/api/v3/member/browse/books",
            )) return true
        return QUERY_PATH.matches(path) || NOVEL_QUERY_PATH.matches(path) || CHAPTER_PATH.matches(path)
    }

    private fun pageRows(data: JSONObject, offset: Int, limit: Int, operation: String, strict: Boolean = false): AccountRows {
        val array = data.optJSONArray("list") ?: throw SourceException("$operation 没有返回有效列表。")
        val total = data.integer("total") ?: throw SourceException("$operation 缺少总数。")
        if (total !in 0..20_000 || array.length() > limit ||
            (array.length() > 0 && offset + array.length() > total) || (array.length() == 0 && offset < total)) {
            throw SourceException("$operation 分页数据不完整，请刷新后重试。")
        }
        if (strict && array.length() != (total - offset).coerceIn(0, limit)) {
            throw SourceException("$operation 返回了截断分页，尚不能建立完整同步状态。")
        }
        val rows = (0 until array.length()).mapNotNull(array::optJSONObject)
        if (array.length() > 0 && rows.isEmpty()) throw SourceException("$operation 返回的记录无法识别。")
        return AccountRows(rows, array.length() > 0 && offset + array.length() < total)
    }

    private fun parseManga(comic: JSONObject): Manga? {
        val slug = comic.text("path_word").takeIf { SEGMENT_PATTERN.matches(it) } ?: return null
        val title = comic.text("name").takeIf(String::isNotBlank) ?: return null
        val cover = comic.text("cover").toHttpUrlOrNull()?.takeIf { url ->
            url.scheme == "https" && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
                publicConfig.trustedImageDomains.any { url.host == it || url.host.endsWith(".$it") }
        }?.toString().orEmpty()
        val authors = comic.optJSONArray("author")?.let { values ->
            (0 until values.length()).mapNotNull { values.optJSONObject(it)?.text("name")?.takeIf(String::isNotBlank) }
        }.orEmpty()
        val popularity = comic.opt("popular")?.toString()?.toLongOrNull()?.takeIf { it >= 0 }
        return Manga(slug, title, cover, authors = authors,
            latestChapter = comic.text("last_chapter_name").ifBlank { comic.optJSONObject("last_chapter")?.text("name").orEmpty() },
            sourceUrl = "${publicConfig.websiteOrigin}/comic/$slug",
            sourceUuid = comic.text("uuid").takeIf(UUID_PATTERN::matches).orEmpty(),
            popularity = popularity, totalPopularity = popularity)
    }

    private fun collected(data: JSONObject): Boolean? = data.integer("collect")?.takeIf { it >= 0 }?.let { it > 0 }

    /** Cancel only the in-flight attempt; retain encrypted credentials and account data. */
    fun cancelLoginAttempt() { beginAttempt() }

    private fun beginAttempt(): Long = synchronized(sessionLock) {
        version++
        pendingLogin = null
        accountHttp.cancelAll()
        version
    }

    private suspend fun retainLogin(lease: SessionLease): PendingLogin {
        ensureLease(lease)
        return synchronized(sessionLock) {
            if (version != lease.version) staleSession()
            PendingLogin(lease, monotonicTimeMillis() + 5 * 60_000L).also { pendingLogin = it }
        }
    }

    private suspend fun finishLogin(pending: PendingLogin): AccountProfile {
        val lease = pending.lease
        val account = try {
            ensureLease(lease)
            verify(lease)
        } catch (cancelled: CancellationException) {
            clearPending(pending)
            throw cancelled
        } catch (error: SourceException) {
            if (error.httpStatus in setOf(400, 401, 403, 422)) clearPending(pending)
            val retryHint = if (canRetryLogin) "\n可点重试连接继续验证，无需重新输入密码。" else ""
            throw SourceException("已收到登录凭据，但账号资料验证未完成。\n${error.message}$retryHint",
                retryAfterSeconds = error.retryAfterSeconds, cause = error, httpStatus = error.httpStatus)
        }
        // Verification and encrypted persistence report their own failures.
        // A disk/Keystore failure is not another failed server authentication.
        return try { commit(lease, account, persist = true) }
        catch (cancelled: CancellationException) {
            clearPending(pending)
            throw cancelled
        }
    }

    private fun clearPending(pending: PendingLogin) = synchronized(sessionLock) {
        if (pendingLogin === pending) pendingLogin = null
    }

    private fun requireSession(): SessionLease = synchronized(sessionLock) {
        SessionLease(version, sessionCredential ?: throw SourceException("请先登录账号。"), committed = true)
    }

    private suspend fun ensureLease(lease: SessionLease) {
        currentCoroutineContext().ensureActive()
        synchronized(sessionLock) {
            if (version != lease.version || (lease.committed && sessionCredential !== lease.credential)) staleSession()
        }
    }

    private suspend fun ensureVersion(expected: Long) {
        currentCoroutineContext().ensureActive()
        synchronized(sessionLock) { if (version != expected) staleSession() }
    }

    private suspend fun commit(lease: SessionLease, account: AccountProfile, persist: Boolean): AccountProfile {
        currentCoroutineContext().ensureActive()
        return synchronized(sessionLock) {
            if (version != lease.version) staleSession()
            if (persist) {
                store.write(StoredAccountCredential(lease.token, lease.channel, account.username, account.nickname))
                if (!restorationControl.edit().putBoolean("logout_pending", false).commit())
                    throw SourceException("账号已验证，但设备尚未确认保存登录状态，请重试。")
            }
            logoutRequested = false
            pendingLogin = null
            sessionCredential = lease.credential
            observedAccess.value = if (account.locallyRestored) CopySessionAccess.SAVED else CopySessionAccess.ACCEPTED
            version++
            mutableProfile.value = account
            account
        }
    }

    private fun requirePage(page: Int, maximum: Int) {
        if (page !in 0..maximum) throw SourceException("账号列表页码超出范围。")
    }

    private fun segment(value: String): String = value.takeIf { SEGMENT_PATTERN.matches(it) }
        ?: throw SourceException("漫画标识格式无效。")

    private fun uuid(value: String): String = value.takeIf { UUID_PATTERN.matches(it) && it.any { char -> char != '0' && char != '-' } }
        ?: throw SourceException("漫画或章节标识格式无效。")

    private fun JSONObject.text(name: String): String = (opt(name) as? String).orEmpty().trim()
    private fun JSONObject.integer(name: String): Int? = (opt(name) as? Number)?.toDouble()
        ?.takeIf { it.isFinite() && it >= Int.MIN_VALUE && it <= Int.MAX_VALUE && it % 1.0 == 0.0 }?.toInt()
    private fun staleSession(): Nothing = throw CancellationException("账号会话已改变，已忽略旧请求。")
    private class SessionLease(val version: Long, val credential: StoredAccountCredential, val committed: Boolean) {
        val token: String get() = credential.token
        val channel: AccountChannel get() = credential.channel
    }
    private class PendingLogin(val lease: SessionLease, val expiresAt: Long)
    private data class AccountRows(val items: List<JSONObject>, val hasMore: Boolean)
    private data class FavoriteRow(val manga: Manga, val metadata: CopyShelfMetadata)

    private companion object {
        const val COPY_SOURCE_ID = "copy"
        const val NOVEL_COMMENT_PATH = "/api/v3/member/bookcomment"
        const val NOVEL_ACCOUNT_PAGE_SIZE = 18
        const val MAX_LOGIN_RESPONSE_BYTES = 256L * 1024L
        val SEGMENT_PATTERN = Regex("[A-Za-z0-9_-]{1,160}")
        val UUID_PATTERN = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
        val QUERY_PATH = Regex("/api/v3/comic2/[A-Za-z0-9_-]{1,160}/query")
        val NOVEL_QUERY_PATH = Regex("/api/v3/book/[A-Za-z0-9_-]{1,160}/query")
        val CHAPTER_PATH = Regex("/api/v3/comic/[A-Za-z0-9_-]{1,160}/chapter2/[0-9a-fA-F-]{36}")
    }
}
