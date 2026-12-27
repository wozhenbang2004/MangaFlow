package dev.mangaflow.data.sources

import dev.mangaflow.data.Chapter
import dev.mangaflow.data.ChapterVariant
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaDetail
import dev.mangaflow.data.MangaPage
import dev.mangaflow.data.Page
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.SourceHttp
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.SearchTarget
import dev.mangaflow.data.normalizedBodySourceTitle
import dev.mangaflow.json.JSONObject
import dev.mangaflow.json.JSONArray
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.MediaType.Companion.toMediaType
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody.Companion.toRequestBody
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.hmacSha256
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.storage.deleteSecret
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.writeSecret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import kotlin.concurrent.Volatile

/**
 * Built-in PicACG source: no imported script, shared album/reader IDs, native account session.
 * Protocol shapes checked against l2studio/picacomic-api (Apache-2.0) and niuhuan/pica-rust (MIT).
 * Access permissions remain controlled by the upstream service.
 */
class PicacgBodySource(private val context: PlatformContext) : BodySource, BodySourceProbeIdentity {
    override val info = BodySourceInfo("picacg", "哔咔", "简中", HOME, "", adult = true)
    private val network = SourceHttp(sourceId = info.id)
    private val accountLock = Mutex()
    private class Session(val token: String, val cleanupPending: Boolean = false)
    @Volatile private var session = Session(readSecret(context, SECRET_KEY).orEmpty())
    override fun connectionProbeIdentity(): String = dev.mangaflow.platform.sha256(session.token.encodeToByteArray())
        .joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
    private val _signedIn = MutableStateFlow(session.token.isNotBlank())
    val signedIn = _signedIn.asStateFlow()

    override suspend fun login(username: String, password: String): Unit = accountLock.withLock {
        require(username.trim().isNotEmpty() && password.isNotBlank()) { "请输入哔咔账号和密码。" }
        require(username.length <= 160 && password.length <= 512) { "账号输入长度无效。" }
        val payload = JSONObject().put("email", username.trim()).put("password", password)
        val token = call("auth/sign-in", "POST", payload, requireLogin = false)
            .optJSONObject("data")?.bodyText("token").orEmpty()
        require(token.length in 8..8192) { "登录接口没有返回有效会话。" }
        currentCoroutineContext().ensureActive()
        writeSecret(context, SECRET_KEY, token)
        session = Session(token)
        _signedIn.value = true
    }

    /** Explicit one-shot registration, no automatic sign-in or retention of password/answers. */
    override suspend fun register(request: SourceRegistrationRequest): Unit = accountLock.withLock {
        require(request.confirmedAdult && request.acceptedTerms) { "需要确认年满18岁并同意站点注册条款。" }
        val fields = request.values
        val issue = picacgRegistrationIssue(fields) ?: picacgRegistrationIssue(fields, securityQuestions = true)
        if (issue != null) throw SourceException(issue.message)
        val payload = JSONObject().put("name", fields["name"].orEmpty().trim())
            .put("email", fields["email"].orEmpty().trim())
            .put("password", fields["password"].orEmpty())
            .put("birthday", fields["birthday"].orEmpty().trim())
            .put("gender", fields["gender"].orEmpty().ifBlank { "bot" })
        for (index in 1..3) {
            payload.put("question$index", fields["question$index"].orEmpty().trim())
                .put("answer$index", fields["answer$index"].orEmpty())
        }
        // The native source's authenticated client remains untouched until an explicit login.
        call("auth/register", "POST", payload, requireLogin = false)
        Unit
    }

    override suspend fun logout() = accountLock.withLock {
        deleteSecret(context, SECRET_KEY)
        session = Session("")
        _signedIn.value = false
    }

    override suspend fun capabilities() = SourceCapabilities(setOf(SourceFeature.DISCOVERY, SourceFeature.SEARCH,
        SourceFeature.CATEGORIES, SourceFeature.RANKING, SourceFeature.ACCOUNT, SourceFeature.FAVORITES,
        SourceFeature.COMMENTS), loginRequired = true, registrationFields = listOf(
            SourceRegistrationField("name", "昵称"),
            SourceRegistrationField("email", "邮箱"),
            SourceRegistrationField("password", "密码", secret = true),
            SourceRegistrationField("confirm", "确认密码", secret = true),
            SourceRegistrationField("birthday", "生日 · YYYY-MM-DD"),
            SourceRegistrationField("gender", "性别", choices = listOf(
                SourceChoice("bot", "保密"), SourceChoice("m", "男"), SourceChoice("f", "女"))),
            SourceRegistrationField("question1", "安全问题 1"),
            SourceRegistrationField("answer1", "答案 1", secret = true),
            SourceRegistrationField("question2", "安全问题 2"),
            SourceRegistrationField("answer2", "答案 2", secret = true),
            SourceRegistrationField("question3", "安全问题 3"),
            SourceRegistrationField("answer3", "答案 3", secret = true),
        ), tagSearch = SourceSearchCoverage.CATEGORY_OR_KEYWORD, commentReplies = true)

    override suspend fun accountState(): SourceAccountState {
        val current = session
        val active = current.token.isNotBlank()
        return SourceAccountState(active, hasCredentials = active || current.cleanupPending)
    }

    // A late 401 belongs to the request's exact session, even when a second
    // sign-in happened to receive the same token. Retire storage under the
    // same lock as sign-in and sign-out.
    private suspend fun expired(request: Session): Nothing {
        accountLock.withLock {
            if (session !== request) throw SourceException("哔咔账号已变化，请重新读取。", HOME)
            val pending = try {
                deleteSecret(context, SECRET_KEY)
                false
            } catch (_: Exception) { true }
            session = Session("", cleanupPending = pending)
            _signedIn.value = false
        }
        throw SourceException("哔咔会话过期，请重新登录。", HOME, httpStatus = 401)
    }

    override suspend fun feeds(): List<SourceFeed> = withContext(Dispatchers.IO) {
        val categories = call("categories").getJSONObject("data").getJSONArray("categories")
        listOf(SourceFeed("latest", "最近更新", SourceFeedKind.LATEST, listOf(sortFilter)),
            SourceFeed("ranking", "热榜", SourceFeedKind.RANKING, listOf(SourceFilter("period", "时间",
                listOf(SourceChoice("H24", "日榜"), SourceChoice("D7", "周榜"), SourceChoice("D30", "月榜")), "H24")))) +
            (0 until minOf(categories.length(), 200)).mapNotNull { index ->
                val category = categories.getJSONObject(index)
                val title = category.bodyText("title")
                if (title.isBlank() || category.optBoolean("isWeb", false)) null
                else SourceFeed("category:$title", title, SourceFeedKind.CATEGORY, listOf(sortFilter))
            }.distinctBy(SourceFeed::id)
    }

    override suspend fun browse(request: SourceBrowseRequest): MangaPage = withContext(Dispatchers.IO) {
        checkPage(request.page)
        require(request.options.size <= 1) { "哔咔浏览条件无效。" }
        if (request.feedId == "ranking") {
            if (request.page != 0) return@withContext MangaPage(emptyList(), false)
            val period = request.options.firstOrNull().orEmpty().ifBlank { "H24" }
            require(period in setOf("H24", "D7", "D30")) { "哔咔排行时间无效。" }
            val rows = call("comics/leaderboard?tt=$period&ct=VC").getJSONObject("data").getJSONArray("comics")
            return@withContext MangaPage(rows.bodyObjects().map(::toManga).distinctBy(Manga::id), false)
        }
        val sort = checkedSort(request.options)
        val builder = "$API/comics".toHttpUrl().newBuilder()
            .addQueryParameter("page", (request.page + 1).toString()).addQueryParameter("s", sort)
        if (request.feedId.startsWith("category:")) {
            val category = request.feedId.removePrefix("category:")
            require(category.length in 1..160) { "哔咔分类无效。" }
            builder.addQueryParameter("c", category)
        } else require(request.feedId == "latest") { "哔咔不支持这个浏览入口。" }
        listing(call(builder.build().toString().removePrefix("$API/")).getJSONObject("data")
            .getJSONObject("comics"), request.page + 1)
    }

    override suspend fun searchFilters() = listOf(sortFilter)

    override suspend fun searchFiltered(query: String, page: Int, options: List<String>): MangaPage = withContext(Dispatchers.IO) {
        checkPage(page)
        require(query.trim().length in 1..120) { "请输入关键词。" }
        val args = JSONObject().put("keyword", query.trim()).put("categories", JSONArray()).put("s", checkedSort(options))
        listing(call("comics/advanced-search?page=${page + 1}", "POST", args)
            .getJSONObject("data").getJSONObject("comics"), page + 1)
    }

    override suspend fun favoriteFolders() = listOf(SourceFavoriteFolder("default", "站点收藏"))

    override suspend fun favorites(folderId: String, page: Int): MangaPage = withContext(Dispatchers.IO) {
        require(folderId == "default") { "哔咔只提供一个收藏夹。" }
        checkPage(page)
        listing(call("users/favourite?page=${page + 1}&s=dd").getJSONObject("data").getJSONObject("comics"),
            page + 1, requireComplete = true)
    }

    override suspend fun setFavorite(mangaId: String, folderId: String, favorite: Boolean) =
        changeFavorite(mangaId, folderId, favorite, expectedAccount = null)

    override suspend fun setFavoriteForAccount(mangaId: String, folderId: String, favorite: Boolean, expectedAccount: String) =
        changeFavorite(mangaId, folderId, favorite, expectedAccount)

    private suspend fun changeFavorite(mangaId: String, folderId: String, favorite: Boolean, expectedAccount: String?): Unit = accountLock.withLock {
        check(expectedAccount == null || expectedAccount == connectionProbeIdentity()) { "哔咔账号已变化，请重新检查收藏。" }
        require(folderId == "default") { "哔咔只提供一个收藏夹。" }
        val id = nativeMangaId(mangaId)
        val current = call("comics/$id").getJSONObject("data").getJSONObject("comic")
        require(current.has("isFavourite")) { "来源未返回实际收藏状态，未修改站点收藏。" }
        // The upstream API toggles. Read its current state before the single explicit mutation.
        if (current.optBoolean("isFavourite", false) != favorite) call("comics/$id/favourite", "POST")
    }

    override suspend fun comments(mangaId: String, page: Int): SourceCommentPage = withContext(Dispatchers.IO) {
        commentPage("comics/${nativeMangaId(mangaId)}/comments", page)
    }

    override suspend fun commentReplies(mangaId: String, parentId: String, page: Int): SourceCommentPage = withContext(Dispatchers.IO) {
        nativeMangaId(mangaId)
        require(parentId.matches(Regex("[a-fA-F0-9]{24}"))) { "哔咔评论编号无效。" }
        commentPage("comments/$parentId/childrens", page)
    }

    private suspend fun commentPage(path: String, page: Int): SourceCommentPage {
        checkPage(page)
        val data = call("$path?page=${page + 1}")
            .getJSONObject("data").getJSONObject("comments")
        val rows = data.getJSONArray("docs")
        require(data.optInt("page", page + 1) == page + 1) { "哔咔评论页码不一致。" }
        val comments = rows.bodyObjects().map { row ->
            val user = row.getJSONObject("_user")
            SourceComment(row.bodyId("_id"), user.bodyText("name"), row.bodyText("content"),
                user.optJSONObject("avatar")?.let { runCatching { mediaUrl(it) }.getOrDefault("") }.orEmpty(),
                row.bodyText("created_at"), row.optInt("likesCount", 0).coerceAtLeast(0),
                replyCount = row.optInt("commentsCount", -1).takeIf { it >= 0 })
        }
        return SourceCommentPage(comments, page + 1 < data.optInt("pages", 1))
    }

    override suspend fun discover(page: Int): MangaPage = withContext(Dispatchers.IO) {
        checkPage(page)
        val data = call("comics?page=${page + 1}&s=dd").getJSONObject("data").getJSONObject("comics")
        listing(data, page + 1)
    }

    override suspend fun searchTarget(query: String, target: SearchTarget, page: Int): MangaPage {
        if (target != SearchTarget.TAG) return super.searchTarget(query, target, page)
        val requested = normalizedBodySourceTitle(query)
        require(requested.isNotBlank() && query.length in 1..120) { "请输入有效标签名称。" }
        val categories = withContext(Dispatchers.IO) {
            call("categories").getJSONObject("data").getJSONArray("categories")
        }
        val exact = (0 until minOf(categories.length(), 200)).mapNotNull { index ->
            val entry = categories.optJSONObject(index) ?: return@mapNotNull null
            entry.bodyText("title").takeIf { !entry.optBoolean("isWeb", false) && it.isNotBlank() &&
                normalizedBodySourceTitle(it) == requested }
        }.firstOrNull()
        // A site category is a native tag index; otherwise rely only on verified
        // metadata returned by the generic source keyword endpoint.
        return if (exact != null) browse(SourceBrowseRequest("category:$exact", page))
        else super.searchTarget(query, target, page)
    }

    override suspend fun search(query: String, page: Int): MangaPage = searchFiltered(query, page, emptyList())

    override suspend fun detail(mangaId: String): MangaDetail = withContext(Dispatchers.IO) {
        val id = nativeMangaId(mangaId)
        val body = call("comics/$id").getJSONObject("data").getJSONObject("comic")
        require(body.bodyText("_id") == id) { "哔咔作品编号不一致，已停止加载。" }
        val manga = toManga(body)
        val chapters = ArrayList<Chapter>()
        var page = 1
        var completed = false
        while (page <= 150) {
            val data = call("comics/$id/eps?page=$page").getJSONObject("data").getJSONObject("eps")
            val docs = data.optJSONArray("docs") ?: throw SourceException("哔咔章节目录字段暂不兼容。")
            for (index in 0 until docs.length()) {
                val row = docs.getJSONObject(index)
                val order = row.optInt("order", -1)
                if (order < 0) continue
                val title = row.bodyText("title").ifBlank { "第${order.coerceAtLeast(1)}话" }
                val variant = ChapterVariant(info.id, info.name, id, order.toString(), title, info.language, "连载版")
                if (chapters.none { it.sourceChapterId == order.toString() })
                    chapters += Chapter(variant.storageId, title, chapters.size, "连载",
                        variants = listOf(variant), sourceId = info.id,
                        sourceMangaId = id, sourceChapterId = order.toString())
            }
            if (page >= data.optInt("pages", 1)) { completed = true; break }
            require(docs.length() > 0) { "哔咔章节目录中途缺页，请重试。" }
            page++
        }
        require(completed) { "哔咔章节目录超过读取上限，未返回不完整目录。" }
        if (chapters.isEmpty()) throw SourceException("哔咔没有提供可阅读章节。")
        MangaDetail(manga, chapters.sortedBy { it.sourceChapterId.toInt() }.mapIndexed { index, chapter -> chapter.copy(index = index) })
    }

    override suspend fun pages(mangaId: String, chapterId: String, forceRefresh: Boolean): List<Page> = withContext(Dispatchers.IO) {
        val ref = SourceKeys.decodeChapter(mangaId, chapterId)
        require(ref.sourceId == info.id) { "章与漫画源不一致。" }
        val id = safeId(ref.mangaId)
        val order = ref.chapterId.toIntOrNull()?.takeIf { it in 0..100_000 }
            ?: throw SourceException("哔咔章节编号无效。")
        val pages = ArrayList<Page>()
        var page = 1
        var completed = false
        while (page <= 500) {
            val result = call("comics/$id/order/$order/pages?page=$page")
                .getJSONObject("data").getJSONObject("pages")
            val rows = result.optJSONArray("docs") ?: throw SourceException("哔咔图片清单暂不兼容。")
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val media = row.optJSONObject("media") ?: throw SourceException("哔咔第${pages.size + 1}页缺少图片地址。")
                pages += Page(pages.size, mediaUrl(media))
                if (pages.size > 10_000) throw SourceException("本章图片数量超过安全上限。")
            }
            if (page >= result.optInt("pages", 1)) { completed = true; break }
            require(rows.length() > 0) { "哔咔图片清单中途缺页，请重试。" }
            page++
        }
        require(completed) { "哔咔图片清单超过读取上限，未返回不完整章节。" }
        if (pages.isEmpty()) throw SourceException("哔咔没有返回可阅读图片。")
        pages
    }

    override fun imageHeaders(mangaId: String, chapterId: String): Map<String, String> = mapOf(
        "User-Agent" to USER_AGENT, "Referer" to "$HOME/", "Accept" to "image/avif,image/webp,image/*,*/*;q=0.8")

    private fun checkPage(page: Int) = require(page in 0..499) { "哔咔分页超出范围。" }

    private fun listing(data: JSONObject, expectedPage: Int, requireComplete: Boolean = false): MangaPage {
        val docs = data.optJSONArray("docs") ?: throw SourceException("哔咔作品列表暂不兼容。")
        val works = (0 until minOf(docs.length(), 200)).mapNotNull { i ->
            docs.optJSONObject(i)?.let { row -> runCatching { toManga(row) }.getOrNull() }
        }.distinctBy(Manga::id)
        if (docs.length() > 0 && works.isEmpty())
            throw SourceException("来源返回的作品列表无法识别，请更新来源后重试。")
        val totalPages = data.optInt("pages", -1)
        val current = data.optInt("page", -1)
        if (requireComplete && (works.size != docs.length() || totalPages > 500))
            throw SourceException("哔咔收藏清单未能完整读取。")
        if (current != expectedPage || current !in 1..500 || totalPages !in 0..100_000 ||
            (totalPages > 0 && current > totalPages) || (totalPages == 0 && works.isNotEmpty()))
            throw SourceException("来源返回的分页信息无效，请刷新后重试。")
        // A valid empty page can precede later pages. Keep its real forward cursor.
        val more = current < minOf(totalPages, 500)
        return MangaPage(works, more, if (more) current else null)
    }

    private fun toManga(row: JSONObject): Manga {
        val id = safeId(row.bodyText("_id"))
        val title = row.bodyText("title").ifBlank { throw SourceException("哔咔作品标题缺失。") }
        val categories = row.optJSONArray("categories")
        val tags = buildList {
            if (categories != null) for (index in 0 until categories.length()) {
                val value = categories.optString(index).trim()
                if (value.isNotBlank()) add(value)
            }
            val native = row.optJSONArray("tags")
            if (native != null) for (index in 0 until native.length()) {
                val value = native.optString(index).trim()
                if (value.isNotBlank()) add(value)
            }
        }.distinct()
        return Manga(
            id = SourceKeys.manga(info.id, id), title = title,
            coverUrl = row.optJSONObject("thumb")?.let { runCatching { mediaUrl(it) }.getOrDefault("") }.orEmpty(),
            authors = listOfNotNull(row.bodyText("author").takeIf(String::isNotBlank)),
            description = row.bodyText("description"),
            status = if (row.optBoolean("finished", false)) "完结" else "连载",
            tags = tags, sourceUrl = "$HOME/comics/$id", sourceId = info.id, sourceMangaId = id,
            sourceName = info.name,
        )
    }

    private fun safeId(value: String): String = value.takeIf {
        it.matches(Regex("[a-zA-Z0-9_-]{6,80}"))
    } ?: throw SourceException("哔咔作品标识不兼容。")

    private fun nativeMangaId(value: String): String {
        val ref = SourceKeys.decodeManga(value)
        require(!SourceKeys.isEncoded(value) || ref.sourceId == info.id) { "作品与哔咔来源不一致。" }
        return safeId(ref.mangaId)
    }

    private fun checkedSort(options: List<String>): String {
        require(options.size <= 1) { "哔咔搜索条件无效。" }
        return options.firstOrNull().orEmpty().ifBlank { "dd" }.also {
            require(it in setOf("dd", "da", "ld", "vd")) { "哔咔排序无效。" }
        }
    }

    private fun mediaUrl(media: JSONObject): String = picacgMediaUrl(media.bodyText("fileServer"), media.bodyText("path"))

    private suspend fun call(
        path: String, method: String = "GET", body: JSONObject? = null,
        requireLogin: Boolean = true,
    ): JSONObject {
        val requestSession = session
        if (requireLogin && requestSession.token.isBlank()) throw SourceException("请先登录哔咔账号。")
        val url = "$API/${path.trimStart('/')}".toHttpUrl()
        val relative = url.toString().removePrefix("$API/")
        val timestamp = (wallTimeMillis() / 1_000L).toString()
        val nonce = randomUuid().replace("-", "")
        val signable = (relative + timestamp + nonce + method + API_KEY).lowercase()
        val signature = hmacSha256(SIGNING_KEY.encodeToByteArray(), signable.encodeToByteArray())
            .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        val request = Request.Builder().url(url)
            .header("api-key", API_KEY).header("accept", "application/vnd.picacomic.com.v1+json")
            // The public Android client uses channel 1 for version 2.2.1.3.3.4.
            .header("app-channel", "1").header("app-version", "2.2.1.3.3.4")
            .header("app-uuid", "defaultUuid").header("app-platform", "android")
            .header("app-build-version", "45").header("image-quality", "original")
            .header("time", timestamp).header("nonce", nonce).header("signature", signature)
            .header("User-Agent", USER_AGENT)
        if (requireLogin) request.header("authorization", requestSession.token)
        if (method == "POST") request.header("Content-Type", "application/json; charset=UTF-8")
        val built = if (method == "POST") request.post((body ?: JSONObject()).toString()
            .toRequestBody("application/json; charset=UTF-8".toMediaType())).build() else request.get().build()
        val response = try {
            network.request(built, "哔咔", HOME, readAccountErrors = true)
        } catch (failure: SourceException) {
            if (requireLogin && failure.httpStatus == 401) expired(requestSession)
            throw failure
        }
        if (requireLogin && session !== requestSession) throw SourceException("哔咔账号已变化，请重新读取。", HOME)
        if (requireLogin && response.statusCode == 401) expired(requestSession)
        val result = try { JSONObject(response.text) } catch (failure: Exception) {
            val action = if (path == "auth/register") "注册" else if (path == "auth/sign-in") "登录" else "请求"
            throw SourceException("哔咔$action：服务端返回了无法识别的响应（HTTP ${response.statusCode}），无法确认操作是否成功。", HOME,
                retryAfterSeconds = response.retryAfterSeconds, httpStatus = response.statusCode, cause = failure)
        }
        // A refusal or a rate limit is not proof that the signed session expired.
        val http = response.statusCode
        val code = result.optInt("code", http)
        val status = if (http !in 200..299 || http == 209 || http == 210) http else code
        if (status == 401) {
            if (requireLogin) expired(requestSession)
            throw SourceException(safeAccountFailure(path, 401, result), HOME, httpStatus = 401)
        }
        val errorCode = result.optString("error").trim().takeIf { it.matches(Regex("[0-9]{3,6}")) }
        if (status !in 200..299 || status == 209 || status == 210 || errorCode != null) {
            val limit = when {
                status in setOf(209, 210, 403, 429, 503) -> status
                errorCode == "1023" -> 429
                else -> null
            }
            val retry = limit?.let { network.rememberPause(built.url, response.retryAfterSeconds, it) } ?: 0L
            val wait = if (retry > 0) " ${retry} 秒后可重试。" else ""
            throw SourceException(safeAccountFailure(path, http, result) + wait, HOME,
                retryAfterSeconds = retry, httpStatus = status.takeIf { it in 400..599 } ?: limit ?: http)
        }
        return result
    }

    /** Known error classes only. The server is untrusted and may echo user inputs. */
    private fun safeAccountFailure(path: String, http: Int, result: JSONObject): String {
        val code = result.optString("error").trim().takeIf { it.matches(Regex("[0-9]{1,6}")) }
        val message = result.optString("message").lowercase().take(160)
        val detail = result.optString("detail").lowercase().take(160)
        val signal = "$message $detail"
        val suffix = if (code == null) "HTTP $http" else "HTTP $http / $code"
        if (path == "auth/register") return when {
            code == "1008" || "email is already" in signal || "email already" in signal ->
                "哔咔注册：邮箱已存在，请直接登录或使用找回密码。（$suffix）"
            code == "1023" || "too many requests" in signal ->
                "哔咔注册：来源暂时限制请求，请稍后再试；不要连续重复提交。（$suffix）"
            code == "1002" || ("invalid" in signal && listOf(
                "email", "password", "birthday", "question", "name").any { it in signal }) ->
                "哔咔注册：站点拒绝了资料格式，请检查邮箱、昵称、生日、密码及密保问题。（$suffix）"
            else -> "哔咔注册：站点未接受申请，请检查注册信息或站点限制。（$suffix）"
        }
        if (path == "auth/sign-in") return when {
            http == 401 || "invalid username" in signal || "invalid password" in signal ->
                "哔咔登录：账号或密码不正确，请核对后重试。（$suffix）"
            code == "1023" || "too many requests" in signal ->
                "哔咔登录：请求暂时受限，请稍后重试。（$suffix）"
            else -> "哔咔登录：站点拒绝请求，请核对账号或网络线路。（$suffix）"
        }
        return "哔咔来源响应异常（$suffix），请检查来源设置。"
    }

    companion object {
        private const val SECRET_KEY = "adult_picacg_session"
        private const val HOME = "https://www.picacomic.com"
        private const val API = "https://picaapi.picacomic.com"
        private const val USER_AGENT = "okhttp/3.8.1"
        private val sortFilter = SourceFilter("sort", "排序", listOf(SourceChoice("dd", "最新"),
            SourceChoice("da", "最早"), SourceChoice("ld", "最多喜欢"), SourceChoice("vd", "最多浏览")), "dd")
        // Original public client protocol constants (l2studio/picacomic-api, Apache-2.0).
        private const val API_KEY = "C69BAF41DA5ABD1FFEDC6D2FEA56B"
        private const val SIGNING_KEY = "~d}\$Q7\$eIni=V)9\\RK/P.RM4;9[7|@/CA}b~OW!3?EV`:<>M7pddUBL5n|0/*Cn"
    }
}

internal data class PicacgRegistrationIssue(val fieldId: String, val message: String)

internal fun picacgRegistrationIssue(
    fields: Map<String, String>,
    securityQuestions: Boolean = false,
): PicacgRegistrationIssue? {
    if (securityQuestions) {
        for (index in 1..3) {
            val question = "question$index"
            val answer = "answer$index"
            if (fields[question].orEmpty().trim().length !in 2..160)
                return PicacgRegistrationIssue(question, "安全问题需要 2 至 160 个字符。")
            if (fields[answer].orEmpty().length !in 1..160)
                return PicacgRegistrationIssue(answer, "请填写安全答案，最多 160 个字符。")
        }
        return null
    }
    val name = fields["name"].orEmpty().trim()
    if (name.length !in 2..50 || name.any { it == '\n' || it == '\r' })
        return PicacgRegistrationIssue("name", "昵称需要 2 至 50 个字符。")
    if (Regex("^[嗶哔]\\s*咔.*").matches(name))
        return PicacgRegistrationIssue("name", "昵称不能以哔咔站点名称开头。")
    val email = fields["email"].orEmpty().trim()
    if (email.length !in 5..160 || !Regex("^[a-z0-9._]+@[a-z0-9.-]+\\.[a-z]{2,}$").matches(email))
        return PicacgRegistrationIssue("email", "请填写有效的邮箱地址。")
    val password = fields["password"].orEmpty()
    if (password.length !in 9..512)
        return PicacgRegistrationIssue("password", "密码需要 9 至 512 个字符。")
    if (password != fields["confirm"].orEmpty())
        return PicacgRegistrationIssue("confirm", "请再次输入相同的密码。")
    val birthday = runCatching { LocalDate.parse(fields["birthday"].orEmpty().trim()) }.getOrNull()
        ?: return PicacgRegistrationIssue("birthday", "请填写有效生日，格式 YYYY-MM-DD。")
    val today = Instant.fromEpochMilliseconds(wallTimeMillis()).toLocalDateTime(TimeZone.UTC).date
    val age = today.year - birthday.year - if (today.monthNumber < birthday.monthNumber ||
        today.monthNumber == birthday.monthNumber && today.dayOfMonth < birthday.dayOfMonth) 1 else 0
    if (age !in 18..120)
        return PicacgRegistrationIssue("birthday", "哔咔注册要求年满 18 岁，请核对生日。")
    val gender = fields["gender"].orEmpty().ifBlank { "bot" }
    return if (gender in setOf("m", "f", "bot")) null
        else PicacgRegistrationIssue("gender", "请选择有效性别选项。")
}
