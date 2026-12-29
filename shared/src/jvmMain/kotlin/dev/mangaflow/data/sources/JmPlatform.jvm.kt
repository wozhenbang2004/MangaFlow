package dev.mangaflow.data.sources

import dev.mangaflow.data.plugins.notifySourceImageSessionChanged

import dev.mangaflow.data.Chapter
import dev.mangaflow.data.ChapterDownloadTransport
import dev.mangaflow.data.ConnectionProbeBudget
import dev.mangaflow.data.ChapterVariant
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaDetail
import dev.mangaflow.data.MangaPage
import dev.mangaflow.data.Page
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.SearchTarget
import dev.mangaflow.experience.ExperienceImageTimeouts
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.ExperienceRuntimePreferences
import dev.mangaflow.experience.ExperienceAdmissionDeferred
import dev.mangaflow.experience.PrefetchBudgetExceeded
import dev.mangaflow.experience.PrefetchPromoted
import dev.mangaflow.experience.PrefetchByteBudget
import dev.mangaflow.experience.PrefetchStage
import dev.mangaflow.experience.PrefetchResourceOwner
import dev.mangaflow.experience.PrefetchWork
import dev.mangaflow.experience.imageTimeouts
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.applyDownloadRoute
import dev.mangaflow.net.checked
import dev.mangaflow.net.identity
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.storage.StorageFile
import dev.mangaflow.platform.storage.cacheDirectory
import dev.mangaflow.platform.storage.syncStorageFile
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.writeSecret
import dev.mangaflow.platform.storage.deleteSecret
import dev.mangaflow.json.JSONObject
import dev.mangaflow.json.JSONArray
import io.github.jukomu.jmcomic.api.enums.ClientType
import io.github.jukomu.jmcomic.api.enums.Category
import io.github.jukomu.jmcomic.api.enums.OrderBy
import io.github.jukomu.jmcomic.api.enums.TimeOption
import io.github.jukomu.jmcomic.api.enums.SearchMainTag
import io.github.jukomu.jmcomic.api.enums.FavoriteFolderType
import io.github.jukomu.jmcomic.api.enums.ForumMode
import io.github.jukomu.jmcomic.api.exception.JmComicException
import io.github.jukomu.jmcomic.api.model.JmAlbumMeta
import io.github.jukomu.jmcomic.api.model.JmImage
import io.github.jukomu.jmcomic.api.model.SearchQuery
import io.github.jukomu.jmcomic.api.model.FavoriteQuery
import io.github.jukomu.jmcomic.api.model.ForumQuery
import io.github.jukomu.jmcomic.api.model.JmSearchPage
import io.github.jukomu.jmcomic.core.client.impl.JmApiClient
import io.github.jukomu.jmcomic.core.config.JmConfiguration
import io.github.jukomu.jmcomic.core.crypto.JmImageTool
import io.github.jukomu.jmcomic.core.crypto.JmCryptoTool
import io.github.jukomu.jmcomic.core.constant.JmConstants
import io.github.jukomu.jmcomic.core.net.model.JmApiResponse
import io.github.jukomu.jmcomic.api.model.JmPromoteCategory
import io.github.jukomu.jmcomic.core.net.OkHttpBuilder
import dev.mangaflow.reader.readNativeReaderSize
import dev.mangaflow.reader.ReaderPreparationWorkContext
import dev.mangaflow.storage.DownloadStorageException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import okio.buffer
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.FormBody

private data class JmImageTransfer(
    val url: HttpUrl,
    val maximumBytes: Long,
    val onBytes: ((Long) -> Unit)?,
)

private class JmImagePayloadException(message: String, cause: Throwable? = null) : java.io.IOException(message, cause)

/** v1.1.12 adds a manual gzip/deflate header to API and image requests. Only the latter
 * are binary input to the decoder. Removing that header after the upstream interceptor
 * lets OkHttp negotiate and unwrap gzip while our two body guards bound wire and decoded bytes. */
private fun Request.forJmImageBody(): Request = newBuilder().removeHeader("Accept-Encoding").build()

/** ApiParser chooses a CDN host on each uncached getPhoto. A saved manifest may therefore
 * use another host for the same media object. Match exact chapter, path and query first. */
private fun jmManifestImage(savedUrl: String, image: JmImage, chapterId: String): HttpUrl {
    if (image.photoId() != chapterId || savedUrl.length > 4096 || image.downloadUrl.length > 4096)
        throw JmImageRefreshRequired("禁漫图片清单已变化，请刷新本章后重试。")
    val saved = savedUrl.toHttpUrlOrNull()
    val live = image.downloadUrl.toHttpUrlOrNull()
    if (saved == null || live == null || !saved.isHttps || !live.isHttps ||
        saved.port != 443 || live.port != 443 || saved.encodedUsername.isNotEmpty() ||
        saved.encodedPassword.isNotEmpty() || live.encodedUsername.isNotEmpty() ||
        live.encodedPassword.isNotEmpty() || saved.fragment != null || live.fragment != null ||
        live.host !in JmConstants.DEFAULT_IMAGE_DOMAINS ||
        !live.encodedPath.startsWith("/media/photos/$chapterId/") ||
        saved.encodedPath != live.encodedPath || saved.encodedQuery != live.encodedQuery ||
        saved.host != live.host && saved.host !in JmConstants.DEFAULT_IMAGE_DOMAINS) {
        throw JmImageRefreshRequired("禁漫图片清单已变化，请刷新本章后重试。")
    }
    return saved
}

/** At most one extra request. Prefer the server's freshly returned mirror, otherwise use
 * another registered JM CDN. The exact media path, query and selected network route stay fixed. */
private fun jmBackupImageUrl(primary: HttpUrl, current: HttpUrl): HttpUrl? {
    if (primary.host != current.host) return current
    if (primary.encodedQuery != null) return null
    val alternate = JmConstants.DEFAULT_IMAGE_DOMAINS.firstOrNull { it != primary.host } ?: return null
    return primary.newBuilder().host(alternate).build()
}

private fun jmDigest(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

private fun jmImageFingerprint(chapterId: String, page: Page, epoch: String, route: DownloadRouteSnapshot): String =
    jmDigest("native-jm-v2|$chapterId:${page.index}:$epoch:${route.identity()}:${page.url}")

internal inline fun <T> jmCacheIo(action: () -> T): T = try { action() }
catch (failure: java.io.IOException) {
    if (failure is DownloadStorageException) throw failure
    throw DownloadStorageException("无法读写禁漫图片缓存，请检查可用空间。", failure)
} catch (failure: SecurityException) {
    throw DownloadStorageException("无法访问禁漫图片缓存，请检查存储权限。", failure)
}

/** Keep header inspection on the reader's runtime-bounded codec path. Desktop fallback
 * may buffer encoded bytes, so its temporary copies share the existing work reservation. */
private suspend fun readJmImageBounds(file: StorageFile, runtime: ExperienceRuntimePreferences,
    policy: ExperiencePolicyStore, owner: PrefetchResourceOwner, optional: Boolean,
): androidx.compose.ui.unit.IntSize? {
    val bytes = jmHeaderWorkingBytes(file.length())
    val release = if (bytes > 0L) policy.reserveMaterialization(bytes, optional, owner) else null
    return try { jmCacheIo { readNativeReaderSize(file.path, runtime) } } finally { release?.invoke() }
}

/** Guard before upstream getContent() can buffer an unbounded response; count consumed body bytes only. */
private fun guardedJmImageBody(response: okhttp3.Response, maximumBytes: Long, resourceBound: Boolean = false,
    onBytes: ((Long) -> Unit)? = null): okhttp3.Response {
    val body = response.body ?: return response
    if (body.contentLength() > maximumBytes) {
        response.close()
        if (resourceBound) throw JmPageLimitExceeded(JmPageLimit.ENCODED_BYTES, maximumBytes)
        throw java.io.IOException("图片响应超过当前单图容量设置。")
    }
    val input = object : okio.ForwardingSource(body.source()) {
        private var received = 0L
        override fun read(sink: okio.Buffer, byteCount: Long): Long {
            val remaining = maximumBytes - received
            val allowed = if (remaining == Long.MAX_VALUE) byteCount else minOf(byteCount, remaining + 1L)
            val count = super.read(sink, allowed)
            if (count > 0L) {
                onBytes?.invoke(count)
                if (count > remaining) {
                    if (resourceBound) throw JmPageLimitExceeded(JmPageLimit.ENCODED_BYTES, maximumBytes)
                    throw java.io.IOException("图片响应超过当前单图容量设置。")
                }
                received += count
            }
            return count
        }
    }.buffer()
    return response.newBuilder().body(object : okhttp3.ResponseBody() {
        override fun contentType() = body.contentType()
        override fun contentLength() = body.contentLength()
        override fun source(): okio.BufferedSource = input
    }).build()
}

/**
 * Built-in JM source, reusing the maintained MIT-licensed JVM client for authenticated
 * requests and image segment restoration. No JS engines and no second reader.
 *
 * The shared bridge runs on Android and desktop; iOS does not advertise this adapter.
 */
internal class JvmJmBodySource(private val context: PlatformContext) : BodySource, BodySourceProbeIdentity {
    override val info = BodySourceInfo("jmcomic", "禁漫", "简中", "https://18comic.vip", "", adult = true)
    private val mutex = Mutex()
    private val root = StorageFile(cacheDirectory(context), "jm-decoded")
    private var client: JmApiClient? = null
    private var clientConfig: JmConfiguration? = null
    private var clientImageHttp: OkHttpClient? = null
    private var clientRoute: DownloadRouteSnapshot? = null
    private var clientTimeouts: ExperienceImageTimeouts? = null
    private var clientObservesRelayTraffic = true
    @kotlin.concurrent.Volatile private var probeResponse: (() -> Unit)? = null
    @kotlin.concurrent.Volatile private var imageTransfer: JmImageTransfer? = null
    private var savedSession: JSONObject? = readSecret(context, SECRET_KEY)?.let {
        runCatching { JSONObject(it) }.getOrNull()
    }
    private data class AccountSnapshot(val displayName: String, val imageEpoch: String, val generation: Long)
    @Volatile private var account = AccountSnapshot(
        savedSession?.optString("owner").orEmpty(),
        jmDigest(savedSession?.toString() ?: "native-jm-anonymous"),
        0L,
    )
    override fun connectionProbeIdentity(): String = account.generation.toString()
    fun imageSessionEpoch(): String = account.imageEpoch
    private val photoImages = LinkedHashMap<String, List<JmImage>>()
    private val imageActivityLock = Any()
    private class ImageSlot {
        val gate = Mutex()
        var users = 0
        var foregroundWaiters = 0
        var work: PrefetchWork? = null
        val observers = mutableListOf<(Long) -> Unit>()
    }
    private val activeImages = mutableMapOf<String, ImageSlot>()
    private var temporaryFilesRecovered = false

    /** Only this native owner writes these temporary names; active writers register before this scan. */
    private fun recoverTemporaryImages() = synchronized(imageActivityLock) {
        if (!temporaryFilesRecovered) {
            root.listFiles().orEmpty().filter { file ->
                file.name.matches(Regex("[a-f0-9]{64}(\\.raw)?\\.part")) &&
                    file.name.substringBefore('.') !in activeImages
            }.forEach { it.delete() }
            temporaryFilesRecovered = true
        }
    }

    private suspend fun <T> clientCall(routeOverride: DownloadRouteSnapshot? = null,
        operation: (JmApiClient) -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            currentCoroutineContext().ensureActive()
            val frozen = currentCoroutineContext()[ChapterDownloadTransport]
            val route = routeOverride ?: frozen?.route
                ?: DownloadRoutingStore.get(context).sourceSnapshot(info.id)
            val observesRelay = frozen?.connectionCheck != true
            val timeouts = dev.mangaflow.experience.ExperiencePolicyStore.get(context).state.value.imageTimeouts()
            var previousHost: String? = null
            var previousCookies: List<Cookie>? = null
            if (client != null && (clientRoute != route || clientObservesRelayTraffic != observesRelay || clientTimeouts != timeouts)) {
                val previous = client
                client = null; clientConfig = null; clientImageHttp = null; clientRoute = null; clientTimeouts = null
                photoImages.clear()
                runInterruptible {
                    previousHost = previous?.usedDomain
                    previousCookies = previous?.cookies?.toList()
                    previous?.close()
                }
            }
            val active = client ?: runInterruptible {
                val (created, config, imageHttp) = createClient(route = route, observeRelayTraffic = observesRelay, timeouts = timeouts)
                try {
                    val liveHost = previousHost
                    val liveCookies = previousCookies
                    if (liveHost != null && !liveCookies.isNullOrEmpty() && liveHost in created.domainStates) {
                        created.useDomain(liveHost)
                        created.cookies = liveCookies
                    } else savedSession?.let { session -> runCatching {
                        val host = session.optString("host")
                        val cookies = readCookies(session)
                        if (host in created.domainStates && cookies.isNotEmpty()) {
                            created.useDomain(host)
                            created.cookies = cookies
                        } else account = account.copy(displayName = "")
                    }.onFailure { account = account.copy(displayName = "") } }
                    clientConfig = config
                    clientImageHttp = imageHttp
                    clientRoute = route
                    clientTimeouts = timeouts
                    clientObservesRelayTraffic = observesRelay
                    created.also { client = it }
                } catch (failure: Exception) { created.close(); throw failure }
            }
            currentCoroutineContext().ensureActive()
            if (currentCoroutineContext()[ChapterDownloadTransport]?.connectionCheck == true) clientConfig?.cachePool?.clear()
            probeResponse = frozen?.onProbeResponse
            try { runInterruptible { operation(active) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) {
                if (failure is PrefetchBudgetExceeded || failure is ExperienceAdmissionDeferred ||
                    failure is PrefetchPromoted || failure is DownloadRouteException || failure is JmImageRefreshRequired ||
                    failure is DownloadStorageException || failure is JmImagePayloadException) throw failure
                if (failure is SourceException && failure.message == LOGIN_REQUIRED) throw failure
                if (failure.message.orEmpty().contains("請先登入會員")) {
                    account = account.copy(displayName = "")
                    throw SourceException(LOGIN_REQUIRED, info.homeUrl)
                }
                throw SourceException("禁漫请求失败：${failure.cause?.message ?: failure.message}", info.homeUrl, cause = failure)
            }
            finally { probeResponse = null; imageTransfer = null }
        }
    }

    /** A cookie-only reader never enables the upstream client's cached-password retry. */
    private fun createClient(pinDomain: Boolean = false,
        route: DownloadRouteSnapshot = DownloadRoutingStore.get(context).sourceSnapshot(info.id),
        observeRelayTraffic: Boolean = true,
        timeouts: ExperienceImageTimeouts = dev.mangaflow.experience.ExperiencePolicyStore.get(context).state.value.imageTimeouts(),
    ): Triple<JmApiClient, JmConfiguration, OkHttpClient> {
        val deadlines = timeouts
        val config = JmConfiguration.Builder().clientType(ClientType.API).retryTimes(0)
            .cacheSize(24 * 1024 * 1024).imageTimeout(Duration.ofMillis(deadlines.idleMillis))
            .closeTimeoutMs(1_000).build()
        val bundle = OkHttpBuilder.build(config)
        val http = bundle.client.newBuilder().applyDownloadRoute(route, observeTraffic = observeRelayTraffic)
            .connectTimeout(deadlines.connectMillis, TimeUnit.MILLISECONDS)
            .callTimeout(deadlines.totalMillis, TimeUnit.MILLISECONDS)
            .addInterceptor { chain ->
                val transfer = imageTransfer?.takeIf { chain.call().request().url == it.url }
                val request = chain.request()
                val response = chain.proceed(if (transfer == null) request else request.forJmImageBody())
                // Bound the image payload after transparent HTTP decompression too. Progress is
                // counted only by the network wrapper below, not again by this allocation guard.
                if (transfer == null) response else guardedJmImageBody(response, transfer.maximumBytes, resourceBound = true)
            }
            .addNetworkInterceptor { chain ->
                // v1.1.12 AbstractJmClient.fetchImageBytes uses image.downloadUrl and a
                // newBuilder().readTimeout() client, which preserves these interceptors.
                // Match the original Call URL so a redirect keeps this image's ownership.
                val transfer = imageTransfer?.takeIf { chain.call().request().url == it.url }
                val response = probeResponse(chain, limited = !observeRelayTraffic)
                if (response.isSuccessful) probeResponse?.invoke()
                if (transfer == null) response else guardedJmImageBody(response, transfer.maximumBytes, resourceBound = true) { count ->
                    if (imageTransfer === transfer) transfer.onBytes?.invoke(count)
                }
            }.retryOnConnectionFailure(false).build()
        val created = JmApiClient(config, http, bundle.cookieManager, bundle.domainManager)
        try {
            created.initializeAsync().get()
            if (pinDomain) created.useDomain(bundle.domainManager.bestDomain)
        }
        catch (failure: Exception) { created.close(); throw failure }
        return Triple(created, config, http.newBuilder().readTimeout(deadlines.idleMillis, TimeUnit.MILLISECONDS).build())
    }

    /** OkHttp invokes this only on its network worker. The permit covers body consumption as well. */
    private fun probeResponse(chain: okhttp3.Interceptor.Chain, limited: Boolean): okhttp3.Response {
        if (!limited) return chain.proceed(chain.request())
        runBlocking {
            while (!ConnectionProbeBudget.requests.tryAcquire()) {
                if (chain.call().isCanceled()) throw java.io.IOException("Connection check cancelled")
                delay(10)
            }
        }
        val held = java.util.concurrent.atomic.AtomicBoolean(true)
        fun release() { if (held.compareAndSet(true, false)) ConnectionProbeBudget.requests.release() }
        try {
            val response = chain.proceed(chain.request())
            val body = response.body ?: return response.also { release() }
            val input = object : okio.ForwardingSource(body.source()) {
                override fun read(sink: okio.Buffer, byteCount: Long): Long = try {
                    super.read(sink, byteCount).also { if (it < 0) release() }
                } catch (failure: Exception) { release(); throw failure }
                override fun close() { try { super.close() } finally { release() } }
            }.buffer()
            return response.newBuilder().body(object : okhttp3.ResponseBody() {
                override fun contentType() = body.contentType()
                override fun contentLength() = body.contentLength()
                override fun source(): okio.BufferedSource = input
            }).build()
        } catch (failure: Exception) { release(); throw failure }
    }

    override suspend fun capabilities() = SourceCapabilities(setOf(SourceFeature.DISCOVERY, SourceFeature.SEARCH,
        SourceFeature.CATEGORIES, SourceFeature.RANKING, SourceFeature.ACCOUNT, SourceFeature.FAVORITES,
        SourceFeature.COMMENTS), registrationFields = listOf(
        SourceRegistrationField("username", "用户名"),
        SourceRegistrationField("email", "邮箱"),
        SourceRegistrationField("password", "密码", secret = true),
        SourceRegistrationField("confirm", "确认密码", secret = true),
        SourceRegistrationField("gender", "性别", choices = listOf(
            SourceChoice("Male", "男"), SourceChoice("Female", "女"))),
    ), authorSearch = SourceSearchCoverage.NATIVE_INDEX, tagSearch = SourceSearchCoverage.NATIVE_INDEX)

    private val foundationFeeds = listOf(
        SourceFeed("latest", "最近更新", SourceFeedKind.LATEST),
        SourceFeed("new", "新上架", SourceFeedKind.LATEST),
        SourceFeed("random", "随机推荐", SourceFeedKind.EXPLORE),
        SourceFeed("serialization", "连载作品", SourceFeedKind.EXPLORE),
        SourceFeed("ranking", "热榜", SourceFeedKind.RANKING,
            listOf(periodFilter.copy(defaultValue = "w"), sortFilter.copy(defaultValue = "mv"))),
    ) + Category.values().filter { it != Category.ALL }.map { category ->
        SourceFeed("category:${category.value}", category.description, SourceFeedKind.CATEGORY,
            listOf(sortFilter, periodFilter))
    }

    override suspend fun primaryFeed(kind: SourceFeedKind): SourceFeed? = foundationFeeds.firstOrNull { it.kind == kind }

    override suspend fun feedFilters(feedId: String): List<SourceFilter> =
        foundationFeeds.firstOrNull { it.id == feedId }?.filters.orEmpty()

    override suspend fun feeds(): List<SourceFeed> {
        // Promotional data is optional. Its temporary outage cannot remove the core feeds.
        val additions = try { clientCall { active ->
            val weekly = active.weeklyPicksList.categories().orEmpty()
                .filter { it.id()?.matches(Regex("[A-Za-z0-9_-]{1,80}")) == true && !it.title().isNullOrBlank() }
                .take(16).map { SourceFeed("weekly:${it.id()}", "每周必看 · ${it.title().trim()}", SourceFeedKind.EXPLORE) }
            val promoted = active.promote.orEmpty().filter { category ->
                category.type() in setOf("promote", "category_id", "not_in_category_id") &&
                    category.id()?.matches(Regex("[A-Za-z0-9_-]{1,80}")) == true &&
                    category.title()?.isNotBlank() == true
            }.take(16).map { category -> SourceFeed("promote:${category.id()}", category.title().trim(), SourceFeedKind.EXPLORE) }
            weekly + promoted
        } } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { emptyList() }
        val personal = if (account.displayName.isNotBlank()) listOf(
            SourceFeed("site-history", "站点浏览记录", SourceFeedKind.EXPLORE),
            SourceFeed("tracking", "追更作品", SourceFeedKind.EXPLORE),
        ) else emptyList()
        return (foundationFeeds + additions + personal).distinctBy(SourceFeed::id)
    }

    override suspend fun browse(request: SourceBrowseRequest): MangaPage {
        checkPage(request.page)
        if (request.feedId in setOf("latest", "new", "random", "serialization",
                "site-history", "tracking") ||
            request.feedId.startsWith("weekly:") || request.feedId.startsWith("promote:")) {
            require(request.options.isEmpty()) { "当前栏目不支持附加筛选。" }
            return clientCall { active ->
                when (request.feedId) {
                    "latest" -> toPage(active.getCategories(SearchQuery.Builder()
                        .category(Category.ALL).orderBy(OrderBy.LATEST).page(request.page + 1).build()), request.page)
                    "new" -> toPage(active.getLatest(request.page + 1), request.page)
                    "random" -> if (request.page == 0)
                        MangaPage(active.randomRecommend.orEmpty().take(200).mapNotNull { runCatching { manga(it) }.getOrNull() }
                            .distinctBy(Manga::id), false)
                        else MangaPage(emptyList(), false)
                    "serialization" -> toPage(active.getSerialization(request.page + 1), request.page)
                    "site-history" -> {
                        requireAccount()
                        val items = active.getWatchHistory(request.page + 1).orEmpty()
                            .take(200).mapNotNull { runCatching { manga(it) }.getOrNull() }.distinctBy(Manga::id)
                        // The upstream API doesn't expose a reliable total or next cursor.
                        MangaPage(items, false)
                    }
                    "tracking" -> {
                        requireAccount()
                        val tracked = active.getAlbumTrackingList(request.page + 1)
                        val items = tracked.item().orEmpty().take(200).mapNotNull { record ->
                            val id = record.id()?.takeIf { it.matches(Regex("[0-9]{1,14}")) }
                                ?: return@mapNotNull null
                            Manga(SourceKeys.manga(info.id, id), record.name().orEmpty().ifBlank { "JM$id" },
                                coverUrl = record.image()?.takeIf { it.startsWith("https://") }.orEmpty(),
                                sourceUrl = "${info.homeUrl}/album/$id", sourceId = info.id,
                                sourceMangaId = id, sourceName = info.name)
                        }.distinctBy(Manga::id)
                        // Tracking response has total count, but no explicit per-page page size.
                        val count = tracked.totalCnt()?.toIntOrNull()?.coerceIn(0, 100_000) ?: 0
                        val hasMore = items.isNotEmpty() && items.size >= 20 &&
                            (request.page + 1) * 20 < count && request.page < 49
                        MangaPage(items, hasMore, if (hasMore) request.page + 1 else null)
                    }
                    else -> {
                        val rawId = request.feedId.substringAfter(':')
                        require(rawId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "来源栏目编号无效。" }
                        val works = if (request.feedId.startsWith("weekly:")) {
                            if (request.page > 0) return@clientCall MangaPage(emptyList(), false)
                            val valid = active.weeklyPicksList.categories().orEmpty().any { it.id() == rawId }
                            require(valid) { "每周必看栏目已更新，请刷新来源。" }
                            active.getWeeklyPicksDetail(rawId).list().orEmpty()
                        } else {
                            val category = active.promote.orEmpty().firstOrNull { it.id() == rawId &&
                                it.type() in setOf("promote", "category_id", "not_in_category_id") }
                                ?: throw SourceException("专题推荐已更新，请刷新来源。")
                            return@clientCall toPage(active.getPromoteList(category, request.page + 1), request.page)
                        }
                        MangaPage(works.take(200).mapNotNull { runCatching { manga(it) }.getOrNull() }
                            .distinctBy(Manga::id), false)
                    }
                }
            }
        }
        require(request.options.size <= 2) { "禁漫浏览条件无效。" }
        val rank = request.feedId == "ranking"
        val category = if (rank) Category.ALL else Category.values().firstOrNull {
            request.feedId == "category:${it.value}"
        } ?: throw SourceException("禁漫分类无效。")
        val order = order(request.options.getOrNull(if (rank) 1 else 0), if (rank) OrderBy.MOST_VIEWED else OrderBy.LATEST)
        val time = time(request.options.getOrNull(if (rank) 0 else 1), if (rank) TimeOption.WEEK else TimeOption.ALL)
        return clientCall { active -> toPage(active.getCategories(SearchQuery.Builder()
            .category(category).orderBy(order).time(time).page(request.page + 1).build()), request.page) }
    }

    /** Native JM SearchMainTag distinguishes works, authors and tags. */
    override suspend fun searchTarget(query: String, target: SearchTarget, page: Int): MangaPage {
        checkPage(page)
        val keyword = query.trim()
        require(keyword.length in 1..120) { "请输入有效的搜索内容。" }
        val category = when (target) {
            SearchTarget.TITLE -> SearchMainTag.WORK
            SearchTarget.AUTHOR -> SearchMainTag.AUTHOR
            SearchTarget.TAG -> SearchMainTag.TAG
            SearchTarget.TRANSLATION_GROUP ->
                throw SourceException("禁漫不提供汉化组原生索引，请切换作者或标签搜索。")
        }
        return clientCall { active ->
            toPage(active.search(SearchQuery.Builder().text(keyword).mainTag(category)
                .orderBy(OrderBy.LATEST).time(TimeOption.ALL).page(page + 1).build()), page)
        }
    }

    override suspend fun hotTags(): List<String> = clientCall { active ->
        active.hotTags.orEmpty().mapNotNull { tag ->
            tag?.trim()?.takeIf { it.length in 1..48 && it.none { char -> char.code < 0x20 || char.code in 0x7f..0x9f } }
        }.distinct().take(12)
    }

    override suspend fun searchFilters() = listOf(sortFilter, periodFilter,
        SourceFilter("target", "搜索", SearchMainTag.values().map { SourceChoice(it.value.toString(), it.description) }, "0"))

    override suspend fun searchFiltered(query: String, page: Int, options: List<String>): MangaPage {
        checkPage(page)
        require(query.trim().length in 1..120 && options.size <= 3) { "请输入有效的搜索词和条件。" }
        val target = options.getOrNull(2).orEmpty().ifBlank { "0" }
        val tag = SearchMainTag.values().firstOrNull { it.value.toString() == target }
            ?: throw SourceException("禁漫搜索类型无效。")
        return clientCall { active -> toPage(active.search(SearchQuery.Builder().text(query.trim()).mainTag(tag)
            .orderBy(order(options.getOrNull(0), OrderBy.LATEST)).time(time(options.getOrNull(1), TimeOption.ALL))
            .page(page + 1).build()), page) }
    }

    override suspend fun accountState(): SourceAccountState {
        val displayName = account.displayName
        return SourceAccountState(displayName.isNotBlank(), displayName)
    }

    /**
     * The original SDK's deprecated register() submits hard-coded adult/PrivacyPolicy=false.
     * Delta Comic's independent client confirms the active field names and Male/Female values.
     * Use a new anonymous SDK-configured client and its maintained token/decryption tools.
     * Registration must never borrow an existing account session or persist credentials.
     */
    override suspend fun register(request: SourceRegistrationRequest): Unit = withContext(Dispatchers.IO) {
        require(request.confirmedAdult && request.acceptedTerms) {
            "注册前需确认年满18岁，并同意站点注册条款。"
        }
        val fields = request.values
        val username = fields["username"].orEmpty().trim()
        val email = fields["email"].orEmpty().trim()
        val password = fields["password"].orEmpty()
        val confirmation = fields["confirm"].orEmpty()
        val gender = fields["gender"].orEmpty()
        require(username.length in 2..80 && username.none { it == '\n' || it == '\r' }) {
            "用户名需要2至80个字符。"
        }
        require(email.length in 5..160 && '@' in email && '.' in email.substringAfter('@') &&
            email.none { it == '\n' || it == '\r' || it.isWhitespace() }) {
            "请填写有效邮箱地址。"
        }
        require(password.length in 6..512 && password == confirmation) { "两次密码不一致或密码过短。" }
        require(gender in setOf("Male", "Female")) { "请选择站点支持的性别字段。" }
        val route = currentCoroutineContext()[ChapterDownloadTransport]?.route
            ?: DownloadRoutingStore.get(context).sourceSnapshot(info.id)
        val timeouts = dev.mangaflow.experience.ExperiencePolicyStore.get(context).state.value.imageTimeouts()
        // A newly constructed client has its own empty cookie jar and cannot carry a logged-in session.
        val (temporary, _, http) = runInterruptible {
            createClient(pinDomain = true, route = route, timeouts = timeouts)
        }
        try {
            currentCoroutineContext().ensureActive()
            runInterruptible {
                val host = temporary.usedDomain?.takeIf { it.isNotBlank() }
                    ?: throw SourceException("禁漫注册服务器尚未准备好，请稍后重试。")
                val timestamp = (System.currentTimeMillis() / 1000L).toString()
                val token = JmCryptoTool.generateToken(timestamp, JmConstants.APP_TOKEN_SECRET, JmConstants.APP_VERSION)
                val url = HttpUrl.Builder().scheme("https").host(host).addPathSegment("register").build()
                val body = FormBody.Builder()
                    .add("username", username).add("email", email)
                    .add("password", password).add("password_confirm", confirmation)
                    .add("gender", gender).build()
                val signed = Request.Builder().url(url).post(body)
                    .header(JmConstants.APP_HEADER_TOKEN, token[0])
                    .header(JmConstants.APP_HEADER_TOKEN_PARAM, token[1]).build()
                http.newCall(signed).execute().use { response ->
                    require(response.peekBody(65_537).bytes().size <= 65_536) { "注册响应过大。" }
                    val wrapped = JmApiResponse(response, timestamp)
                    try { wrapped.requireSuccess() }
                    catch (_: Exception) { throw SourceException("禁漫未接受注册请求，请核对资料和站点提示。") }
                    val result = try { JSONObject(wrapped.decodedData) }
                    catch (_: Exception) { throw SourceException("禁漫注册响应无法确认，请勿连续重复提交。") }
                    val status = result.optString("status").lowercase()
                    if ((result.has("success") && !result.optBoolean("success")) ||
                        status.isNotBlank() && status !in setOf("success", "ok") &&
                        result.optInt("code", -1) != 200 && !result.optBoolean("success", false))
                        throw SourceException("禁漫未确认账号创建，请核对站点提示。")
                }
            }
        } finally {
            runCatching { temporary.close() }
        }
        Unit
    }

    override suspend fun login(username: String, password: String): Unit = withContext(Dispatchers.IO) {
        require(username.trim().length in 1..160 && password.length in 1..512) { "请输入禁漫账号和密码。" }
        val caller = currentCoroutineContext()
        val route = caller[ChapterDownloadTransport]?.route ?: DownloadRoutingStore.get(context).sourceSnapshot(info.id)
        mutex.withLock {
            val timeouts = dev.mangaflow.experience.ExperiencePolicyStore.get(context).state.value.imageTimeouts()
            runInterruptible {
                val (loginClient, _) = createClient(pinDomain = true, route = route, timeouts = timeouts)
                var committed = false
                var failure: Exception? = null
                try {
                    val user = loginClient.login(username.trim(), password)
                    val owner = user.username()?.takeIf { it.isNotBlank() }
                        ?: throw SourceException("禁漫登录未返回有效账号。")
                    val host = loginClient.usedDomain?.takeIf { it.isNotBlank() }
                        ?: throw SourceException("禁漫登录未返回会话域名。")
                    val cookies = loginClient.cookies.orEmpty()
                    require(cookies.isNotEmpty()) { "禁漫登录未返回可恢复的会话。" }
                    val (replacement, config, imageHttp) = createClient(route = route, timeouts = timeouts)
                    try {
                        replacement.useDomain(host)
                        replacement.cookies = cookies
                        val secret = JSONObject().put("owner", owner).put("host", host).put("cookies", JSONArray(cookies.map {
                            JSONObject().put("domain", it.domain).put("value", it.toString())
                        }))
                        caller.ensureActive()
                        writeSecret(context, SECRET_KEY, secret.toString())
                        val previous = client
                        client = replacement; clientConfig = config; clientImageHttp = imageHttp; clientRoute = route
                        clientTimeouts = timeouts; clientObservesRelayTraffic = true
                        savedSession = secret
                        account = AccountSnapshot(owner, jmDigest(secret.toString()), account.generation + 1)
                        photoImages.clear()
                        notifySourceImageSessionChanged(info.id)
                        committed = true
                        previous?.let { closeAccountClient(it)?.let { problem -> throw problem } }
                    } catch (problem: Exception) {
                        // A committed replacement is the live account owner, not a failed temporary client.
                        val cleanup = if (!committed) closeAccountClient(replacement) else null
                        throw mergeAccountFailure(problem, cleanup)!!
                    }
                } catch (problem: Exception) { failure = problem }
                finally {
                    // Always attempt both credential clearing and close, even if one fails.
                    closeAccountClient(loginClient)?.let { cleanup ->
                        failure = mergeAccountFailure(failure, cleanup)
                    }
                }
                failure?.let { problem ->
                    if (committed && problem !is CancellationException)
                        throw SourceAccountCleanupException(signedIn = true, cause = problem)
                    throw problem
                }
                Unit
            }
        }
    }

    override suspend fun logout(): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            deleteSecret(context, SECRET_KEY)
            savedSession = null
            account = AccountSnapshot("", jmDigest("native-jm-anonymous"), account.generation + 1)
            photoImages.clear()
            notifySourceImageSessionChanged(info.id)
            val previous = client
            client = null; clientConfig = null; clientImageHttp = null; clientRoute = null; clientTimeouts = null
            previous?.let { active ->
                val cleanup = runInterruptible { closeAccountClient(active) }
                if (cleanup is CancellationException) throw cleanup
                if (cleanup != null) throw SourceAccountCleanupException(signedIn = false, cause = cleanup)
            }
        }
    }

    /** Cancellation always remains the primary outcome, even after an earlier cleanup error. */
    private fun mergeAccountFailure(first: Exception?, next: Exception?): Exception? {
        if (first == null) return next
        if (next == null || first === next) return first
        return if (next is CancellationException && first !is CancellationException) {
            next.addSuppressed(first)
            next
        } else {
            first.addSuppressed(next)
            first
        }
    }

    /** Retiring clients only. Preserve every cleanup failure without touching the active owner. */
    private fun closeAccountClient(retired: JmApiClient): Exception? {
        var failure: Exception? = null
        try { retired.cookies = emptyList() } catch (problem: Exception) { failure = problem }
        try { retired.close() } catch (problem: Exception) {
            failure = mergeAccountFailure(failure, problem)
        }
        return failure
    }

    override suspend fun favoriteFolders(): List<SourceFavoriteFolder> = clientCall { active ->
        requireAccount()
        val data = active.getFavorites(FavoriteQuery.Builder().page(1).build())
        (listOf(SourceFavoriteFolder("0", "全部")) + data.folderList().orEmpty().map { (id, title) ->
            SourceFavoriteFolder(id, title)
        }).distinctBy(SourceFavoriteFolder::id)
    }

    override suspend fun favorites(folderId: String, page: Int): MangaPage {
        checkPage(page)
        val folder = folderId.toIntOrNull()?.takeIf { it >= 0 } ?: throw SourceException("禁漫收藏夹编号无效。")
        return clientCall { active ->
            requireAccount()
            val result = active.getFavorites(FavoriteQuery.Builder().folderId(folder).page(page + 1).build())
            toPage(JmSearchPage(result.currentPage(), result.totalItems(), result.totalPages(), result.content()), page)
        }
    }

    override suspend fun setFavorite(mangaId: String, folderId: String, favorite: Boolean) =
        changeFavorite(mangaId, folderId, favorite, expectedAccount = null)

    override suspend fun setFavoriteForAccount(mangaId: String, folderId: String, favorite: Boolean, expectedAccount: String) =
        changeFavorite(mangaId, folderId, favorite, expectedAccount)

    private suspend fun changeFavorite(mangaId: String, folderId: String, favorite: Boolean, expectedAccount: String?): Unit = clientCall { active ->
        check(expectedAccount == null || expectedAccount == connectionProbeIdentity()) { "禁漫账号已变化，请重新检查收藏。" }
        requireAccount()
        val id = nativeMangaId(mangaId)
        val folder = folderId.toIntOrNull()?.takeIf { it >= 0 } ?: throw SourceException("禁漫收藏夹编号无效。")
        clientConfig?.cachePool?.clear()
        try {
            // The toggle ignores folderId. A custom-folder add requires the separate, real move API.
            if (active.getAlbum(id).isFavorite != favorite) active.toggleAlbumFavorite(id, "0")
            if (favorite && folder != 0) {
                val moved = active.manageFavoriteFolder(FavoriteFolderType.MOVE, folderId, "", id)
                check(moved.isOk) { "已收藏，但移动到指定收藏夹失败，请刷新站点收藏后重试。" }
            }
        } finally { clientConfig?.cachePool?.clear() }
    }

    override suspend fun comments(mangaId: String, page: Int): SourceCommentPage {
        checkPage(page)
        val id = nativeMangaId(mangaId)
        return clientCall { active ->
            val result = active.getComments(ForumQuery.album(id).mode(ForumMode.MANHUA).page(page + 1).build())
            val rows = result.list().orEmpty()
            val comments = rows.map { row -> sourceComment(row, id, includeReplies = true) }
            // Public jm.js and the native forum contract use six top-level comments per page.
            SourceCommentPage(comments, rows.isNotEmpty() && (page + 1) * 6 < result.total())
        }
    }

    private fun sourceComment(row: io.github.jukomu.jmcomic.api.model.JmComment, mangaId: String,
        includeReplies: Boolean): SourceComment {
        require(row.aid().isNullOrBlank() || row.aid() == mangaId) { "禁漫评论不属于当前作品。" }
        val replies = if (includeReplies) row.replys().orEmpty().mapNotNull { reply ->
            reply.takeIf { it.parentCommentId().isNullOrBlank() || it.parentCommentId() == row.commentId() }
                ?.let { sourceComment(it, mangaId, includeReplies = false) }
        }.distinctBy { it.id } else emptyList()
        return SourceComment(row.commentId().orEmpty(), row.nickname().orEmpty().ifBlank { row.username().orEmpty() },
            row.content().orEmpty(), row.photo()?.takeIf { it.startsWith("https://") }.orEmpty(),
            row.postDate().orEmpty(), maxOf(row.likes(), row.voteUp(), 0), inlineReplies = replies)
    }

    private fun requireAccount() {
        if (account.displayName.isBlank()) throw SourceException(LOGIN_REQUIRED, info.homeUrl)
    }

    private fun readCookies(session: JSONObject): List<Cookie> {
        val rows = session.optJSONArray("cookies") ?: return emptyList()
        require(rows.length() <= 128) { "禁漫会话记录无效。" }
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.getJSONObject(index)
            val domain = row.getString("domain")
            val cookie = Cookie.parse("https://$domain/".toHttpUrl(), row.getString("value"))
            cookie?.takeIf { it.expiresAt > System.currentTimeMillis() }
        }
    }

    private fun order(value: String?, fallback: OrderBy): OrderBy = if (value.isNullOrBlank()) fallback
        else OrderBy.values().firstOrNull { it.value == value } ?: throw SourceException("禁漫排序无效。")

    private fun time(value: String?, fallback: TimeOption): TimeOption = if (value.isNullOrBlank()) fallback
        else TimeOption.values().firstOrNull { it.value == value } ?: throw SourceException("禁漫时间范围无效。")

    override suspend fun discover(page: Int): MangaPage {
        checkPage(page)
        return clientCall { client -> toPage(client.getLatest(page + 1), page) }
    }

    override suspend fun search(query: String, page: Int): MangaPage = searchFiltered(query, page, emptyList())

    override suspend fun detail(mangaId: String): MangaDetail {
        val id = nativeMangaId(mangaId)
        return clientCall { client ->
            val album = client.getAlbum(id)
            require(album.id() == id) { "禁漫作品编号不一致，已停止加载。" }
            val title = album.title()?.trim().orEmpty().ifBlank { "JM$id" }
            val works = album.photoMetas().orEmpty()
            require(works.size <= 10_000) { "禁漫章节目录超过读取上限。" }
            val effective = if (works.isNotEmpty()) works.map { it.id() to it.title() } else listOf(id to "阅读")
            val chapters = effective.distinctBy { it.first }.mapIndexed { index, (photoId, title) ->
                val actual = validId(photoId)
                val label = title?.trim().orEmpty().ifBlank { "第${index + 1}话" }
                val variant = ChapterVariant(info.id, info.name, id, actual, label, info.language,
                    edition = if (effective.size == 1) "单行本" else "连载版")
                Chapter(variant.storageId, label, index,
                    if (effective.size == 1) "单行本" else "连载",
                    variants = listOf(variant), sourceId = info.id, sourceMangaId = id, sourceChapterId = actual)
            }
            val manga = Manga(SourceKeys.manga(info.id, id), title,
                coverUrl = album.image()?.takeIf { it.startsWith("https://") }
                    ?: "https://cdn-msp.jmapiproxy1.cc/media/albums/${id}_3x4.jpg",
                authors = album.authors().orEmpty(), description = album.description().orEmpty(),
                tags = album.tags().orEmpty(), sourceUrl = "${info.homeUrl}/album/$id",
                sourceId = info.id, sourceMangaId = id, sourceName = info.name)

            MangaDetail(manga, chapters)
        }
    }

    override suspend fun pages(mangaId: String, chapterId: String, forceRefresh: Boolean): List<Page> {
        val ref = SourceKeys.decodeChapter(mangaId, chapterId)
        require(ref.sourceId == info.id) { "禁漫章节不属于当前来源。" }
        val id = validId(ref.chapterId)
        return clientCall { client ->
            if (forceRefresh) { clientConfig?.cachePool?.clear(); photoImages.remove(id) }
            val photo = client.getPhoto(id)
            if (!photo.albumId().isNullOrBlank() && photo.albumId() != ref.mangaId)
                throw SourceException("禁漫章节作品编号不一致，已停止加载。")
            val images = photo.images()?.takeIf { it.isNotEmpty() && it.size <= 10_000 }
                ?: throw SourceException("禁漫没有返回可读取图片。")
            photoImages[id] = images.toList()
            while (photoImages.size > 16) photoImages.remove(photoImages.keys.first())
            images.mapIndexed { index, image ->
                val url = image.downloadUrl
                require(url.startsWith("https://") && url.length <= 4096) { "禁漫返回的图片地址无效。" }
                Page(index, url, sourceSessionEpoch = account.imageEpoch)
            }
        }
    }

    override fun imageHeaders(mangaId: String, chapterId: String): Map<String, String> =
        mapOf("User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36", "Accept" to "image/webp,image/jpeg,*/*")

    /** Look up an already restored page without creating a JM client or admitting another transfer. */
    suspend fun cachedReaderFile(mangaId: String, chapterId: String, page: Page): StorageFile? = withContext(Dispatchers.IO) {
        val key = validId(chapterId)
        if (page.index !in 0..9_999) return@withContext null
        val session = account
        if (page.sourceSessionEpoch.isNotBlank() && page.sourceSessionEpoch != session.imageEpoch) return@withContext null
        val routes = DownloadRoutingStore.get(context)
        val route = routes.sourceSnapshot(info.id)
        val path = StorageFile(root, jmImageFingerprint(key, page, session.imageEpoch, route) + ".jpg")
        if (!path.isFile) return@withContext null
        val policy = ExperiencePolicyStore.get(context)
        val runtime = policy.state.value.runtime
        val storage = dev.mangaflow.storage.StorageCacheStore.get(context)
        val release = storage.leaseFile(dev.mangaflow.storage.CacheBackend.JM, path,
            SourceKeys.manga(info.id, mangaId), SourceKeys.chapter(info.id, mangaId, key), info.id,
            page.index, used = false)
        try {
            val bytes = path.length()
            if (bytes !in 128L..runtime.maxImageBytes) return@withContext null
            val stamp = path.lastModified()
            val bounds = readJmImageBounds(path, runtime, policy, PrefetchResourceOwner(), optional = true)
            currentCoroutineContext().ensureActive()
            path.takeIf { bounds != null && it.isFile && it.length() == bytes && it.lastModified() == stamp &&
                account == session && routes.sourceSnapshot(info.id) == route }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        finally { release() }
    }

    suspend fun decryptedPageFile(mangaId: String, chapterId: String, page: Page,
        onBytes: ((Long) -> Unit)? = null, retry: Boolean = false,
        budget: PrefetchByteBudget? = null, observedWork: PrefetchWork? = null,
    ): StorageFile = withContext(Dispatchers.IO) {
        val key = validId(chapterId)
        require(page.index in 0..9_999) { "图片序号无效。" }
        val caller = currentCoroutineContext()
        val transport = caller[ChapterDownloadTransport]
        val route = transport?.route ?: DownloadRoutingStore.get(context).sourceSnapshot(info.id)
        val session = account
        val epoch = session.imageEpoch
        if (page.sourceSessionEpoch.isNotBlank() && page.sourceSessionEpoch != epoch)
            throw JmImageRefreshRequired("禁漫账号会话已变化，请刷新本章后重试。")
        val policy = ExperiencePolicyStore.get(context)
        val runtime = policy.state.value.runtime
        val maximumBytes = runtime.maxImageBytes
        val token = observedWork ?: PrefetchWork(policy::wakeAdmissions)
        if (budget == null) token.promote()
        val fingerprint = jmImageFingerprint(key, page, epoch, route)
        val target = StorageFile(root, "$fingerprint.jpg")
        val raw = StorageFile(root, "$fingerprint.raw.part")
        val pending = StorageFile(root, "$fingerprint.part")
        fun current() {
            caller.ensureActive()
            val live = account
            if (live.imageEpoch != epoch || live.generation != session.generation ||
                budget != null && transport == null && DownloadRoutingStore.get(context).sourceSnapshot(info.id) != route)
                throw JmImageRefreshRequired("禁漫图片会话或预读路由已变化，请重新读取。")
        }
        val storage = dev.mangaflow.storage.StorageCacheStore.get(context)
        val owner = SourceKeys.manga(info.id, mangaId)
        val chapter = SourceKeys.chapter(info.id, mangaId, key)
        val receipt = budget?.child()
        var releaseCache: () -> Unit = {}
        var foregroundWaiting = token.isForeground
        val slot = synchronized(imageActivityLock) {
            activeImages.getOrPut(fingerprint) { ImageSlot() }.also {
                it.users++
                if (foregroundWaiting) { it.foregroundWaiters++; it.work?.promote() }
                onBytes?.let(it.observers::add)
            }
        }
        var completed = false
        var retainedWire = 0L
        val resourceOwner = PrefetchResourceOwner()
        val started = monotonicTimeMillis()
        try {
            releaseCache = storage.leaseFile(dev.mangaflow.storage.CacheBackend.JM,
                target, owner, chapter, info.id, page.index, used = budget == null)
            slot.gate.withLock {
                synchronized(imageActivityLock) {
                    if (foregroundWaiting) { slot.foregroundWaiters--; foregroundWaiting = false }
                    slot.work = token
                    if (slot.foregroundWaiters > 0) token.promote()
                }
                current()
                // The gate excludes this writer's predecessors, including leftovers from a
                // killed retry whose earlier published target is still a valid cache hit.
                raw.delete(); pending.delete()
                recoverTemporaryImages()
                // A previous write's length is not proof of an image. Keep a suspect
                // file until a fresh, checked replacement can be published atomically.
                if (!retry && target.isFile && target.length() in 128L..maximumBytes &&
                    readJmImageBounds(target, runtime, policy, resourceOwner, !token.isForeground) != null) {
                    current()
                    token.ifOptional { receipt?.acceptCached(target.length()) }
                    policy.recordImage(monotonicTimeMillis() - started, memory = false, disk = true,
                        prefetch = !token.isForeground, key = page.url, bytes = target.length())
                    completed = true
                    return@withLock target
                }
                if (!root.mkdirs()) throw DownloadStorageException("无法创建禁漫私有图片缓存。")
                var releaseRaw: () -> Unit = {}
                var releasePending: () -> Unit = {}
                try {
                    releaseRaw = storage.leaseFile(dev.mangaflow.storage.CacheBackend.JM,
                        raw, owner, chapter, info.id, page.index, used = false)
                    releasePending = storage.leaseFile(dev.mangaflow.storage.CacheBackend.JM,
                        pending, owner, chapter, info.id, page.index, used = false)
                    val (image, primaryImageUrl) = token.during(PrefetchStage.RESOLVING) {
                        policy.withResolveAdmission({ token.isForeground },
                            { token.admission(PrefetchStage.RESOLVING, it) }, adjacent = token.adjacent) {
                            token.queued(PrefetchStage.RESOLVING)
                            clientCall(route) { client ->
                                current(); token.admission(PrefetchStage.RESOLVING, null)
                                val images = photoImages[key] ?: client.getPhoto(key).let { photo ->
                                    require(photo.albumId().isNullOrBlank() || photo.albumId() == mangaId) {
                                        "禁漫章节作品编号不一致，已停止加载。"
                                    }
                                    photo.images()?.takeIf { it.isNotEmpty() && it.size <= 10_000 }?.toList()
                                        ?: throw SourceException("禁漫章节没有图片。")
                                }.also { loaded ->
                                    photoImages[key] = loaded
                                    while (photoImages.size > 16) photoImages.remove(photoImages.keys.first())
                                }
                                images.getOrNull(page.index)?.let { image ->
                                    image to jmManifestImage(page.url, image, key)
                                } ?: throw SourceException("禁漫图片页码超出范围。")
                            }
                        }
                    }
                    suspend fun fetch(url: HttpUrl) {
                        token.queued(PrefetchStage.DOWNLOADING)
                        clientCall(route) {
                            current(); token.admission(PrefetchStage.DOWNLOADING, null)
                            var responseCode: Int? = null
                            var retryAfter: String? = null
                            var received = 0L
                            var failed = false
                            var ignoreFeedback = false
                            val transferStarted = monotonicTimeMillis()
                            fun reserveReceipt(totalBytes: Long) {
                                receipt?.let { ticket ->
                                    val added = totalBytes - ticket.used
                                    if (added > 0L) ticket.accept(added)
                                }
                            }
                            val transfer = JmImageTransfer(url, maximumBytes) { count ->
                                current()
                                received += count
                                token.onBytes(count)
                                val observers = synchronized(imageActivityLock) { slot.observers.toList() }
                                observers.forEach { it(count) }
                                token.ifOptional {
                                    policy.requirePrefetchWrite()
                                    policy.acceptPrefetchChunk(count, resourceOwner)
                                    try { reserveReceipt(received) }
                                    catch (failure: Throwable) { policy.releasePrefetchBytes(count, resourceOwner); throw failure }
                                    retainedWire += count
                                }
                            }
                            imageTransfer = transfer
                            try {
                                // v1.1.12 AbstractJmClient uses this same HTTP client, URL and GET.
                                // Spooling lets transport release its permit before full-image restoration.
                                requireNotNull(clientImageHttp).newCall(Request.Builder().url(url).get().build())
                                    .execute().use { response ->
                                        responseCode = response.code
                                        retryAfter = response.header("Retry-After")
                                        if (response.code == 404 || response.code == 410)
                                            throw JmImagePayloadException("禁漫图片线路找不到这一页。")
                                        if (!response.isSuccessful) throw SourceException("禁漫图片返回 HTTP ${response.code}。")
                                        val body = response.body ?: throw JmImagePayloadException("禁漫图片线路返回了空内容。")
                                        // The network interceptor counts wire bytes. Transparent gzip removes
                                        // the body length, but the network response retains the wire total.
                                        token.beginBody(response.networkResponse?.header("Content-Length")?.toLongOrNull()
                                            ?: body.contentLength().takeIf { it >= 0L })
                                        token.ifOptional {
                                            receipt?.requireRemaining(body.contentLength().coerceAtLeast(0L))
                                        }
                                        body.byteStream().use { input ->
                                            val output = jmCacheIo { raw.outputStream() }
                                            object : AutoCloseable {
                                                override fun close() = jmCacheIo { output.close() }
                                            }.use {
                                                val buffer = ByteArray(16 * 1024)
                                                var spooled = 0L
                                                while (true) {
                                                    current()
                                                    val count = input.read(buffer)
                                                    if (count < 0) break
                                                    if (count > 0) {
                                                        spooled += count
                                                        // An encoded transfer can expand before it reaches disk.
                                                        // Hold the larger byte count without charging both copies.
                                                        token.ifOptional { reserveReceipt(spooled) }
                                                        jmCacheIo { output.write(buffer, 0, count) }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                current()
                                jmCacheIo { syncStorageFile(raw) }
                            } catch (failure: Exception) {
                                ignoreFeedback = !caller.isActive || failure is CancellationException || failure is PrefetchBudgetExceeded ||
                                    failure is ExperienceAdmissionDeferred || failure is PrefetchPromoted || failure is DownloadRouteException ||
                                    failure is JmImageRefreshRequired || failure is DownloadStorageException
                                failed = !ignoreFeedback
                                throw failure
                            } finally {
                                if (imageTransfer === transfer) imageTransfer = null
                                policy.releasePrefetchBytes(retainedWire, resourceOwner)
                                retainedWire = 0L
                                val live = account
                                if (!ignoreFeedback && caller.isActive && live.imageEpoch == epoch && live.generation == session.generation)
                                    policy.recordTransfer(info.id, responseCode, received,
                                        monotonicTimeMillis() - transferStarted, retryAfter, failed)
                            }
                        }
                    }
                    suspend fun fetchAndRestore(url: HttpUrl) {
                        token.during(PrefetchStage.DOWNLOADING) {
                            val waiting: (dev.mangaflow.experience.AdmissionWait?) -> Unit = {
                                token.admission(PrefetchStage.DOWNLOADING, it)
                            }
                            if (token.isForeground) policy.withImageAdmission(true, info.id, waiting) { fetch(url) }
                            else try {
                                val remaining = minOf(policy.state.value.prefetchBytes, receipt?.remaining ?: Long.MAX_VALUE)
                                token.ifOptional {
                                    receipt?.requireRemaining(1L)
                                    policy.requirePrefetchWrite()
                                }
                                policy.withPrefetchAdmission(info.id,
                                    minOf(policy.estimatedPageBytes(page.url), remaining.coerceAtLeast(0L)),
                                    { token.isForeground }, waiting, adjacent = token.adjacent) { fetch(url) }
                            }
                            catch (_: PrefetchPromoted) { policy.withImageAdmission(true, info.id, waiting) { fetch(url) } }
                        }
                        token.during(PrefetchStage.CHECKING) {
                            policy.withDecodeAdmission(optional = budget != null, promoted = { token.isForeground },
                                onWaiting = { token.admission(PrefetchStage.CHECKING, it) }) {
                                current()
                                val rawLength = raw.length()
                                if (rawLength < 128L) throw JmImagePayloadException("禁漫图片线路返回了空内容或不完整的图片。")
                                val inputLimit = minOf(maximumBytes, Int.MAX_VALUE.toLong())
                                if (rawLength > inputLimit) throw JmPageLimitExceeded(JmPageLimit.ENCODED_BYTES, inputLimit)
                                val bounds = readJmImageBounds(raw, runtime, policy, resourceOwner, !token.isForeground)
                                    ?: throw JmImagePayloadException("禁漫图片线路返回了无法读取的内容。")
                                val segments = if (image.isGif) 0 else JmImageTool.calculateNumSegments(
                                    image.scrambleId.toLong(), image.photoId.toLong(), image.filenameWithoutSuffix)
                                val ready = if (segments == 0) raw else {
                                    val pixels = bounds.width.toLong() * bounds.height
                                    val pixelLimit = runtime.scriptDecodeMiPixels.toLong() * 1_048_576L
                                    if (pixels > pixelLimit)
                                        throw JmPageLimitExceeded(JmPageLimit.RESTORED_PIXELS, pixelLimit)
                                    token.ifOptional { policy.requirePrefetchWrite() }
                                    val restored = try {
                                        runInterruptible {
                                            restoreJmFile(raw, pending, image, segments, pixels, maximumBytes) { bytes ->
                                                policy.reserveMaterialization(bytes, !token.isForeground, resourceOwner)
                                            }
                                        }
                                    } catch (failure: JmComicException) {
                                        throw JmImagePayloadException("禁漫图片线路返回了无法还原的图片。", failure)
                                    }
                                    current()
                                    if (restored == pending) {
                                        jmCacheIo { syncStorageFile(pending) }
                                        if (readJmImageBounds(pending, runtime, policy, resourceOwner, !token.isForeground) == null)
                                            throw SourceException("禁漫图片还原结果不是可读取的图片，请重试本页。")
                                    }
                                    restored
                                }
                                val size = ready.length()
                                if (size < 128L) throw SourceException("禁漫图片还原结果为空或不完整，请重试本页。")
                                if (size > maximumBytes) throw JmPageLimitExceeded(JmPageLimit.ENCODED_BYTES, maximumBytes)
                                token.ifOptional {
                                    policy.requirePrefetchWrite()
                                    receipt?.let {
                                        if (it.used < size) it.accept(size - it.used) else it.release(it.used - size)
                                    }
                                }
                                mutex.withLock {
                                    current()
                                    if (!ready.renameTo(target)) throw DownloadStorageException("解码后的图片无法缓存。")
                                }
                            }
                        }
                    }
                    val alternate = jmBackupImageUrl(primaryImageUrl, image.downloadUrl.toHttpUrl())
                    // A retry may follow Coil rejecting a header-valid cached image. Let the
                    // other mirror provide fresh bytes before going back to the old candidate.
                    val first = if (retry) alternate ?: primaryImageUrl else primaryImageUrl
                    try { fetchAndRestore(first) }
                    catch (failure: JmImagePayloadException) {
                        val backup = (if (first == primaryImageUrl) alternate else primaryImageUrl) ?: throw failure
                        current()
                        raw.delete()
                        receipt?.let { it.release(it.used) }
                        fetchAndRestore(backup)
                    }
                    policy.recordImage(monotonicTimeMillis() - started, memory = false, disk = false,
                        prefetch = !token.isForeground, key = page.url, bytes = target.length())
                    completed = true
                    target
                } finally {
                    raw.delete(); pending.delete()
                    releasePending(); releaseRaw()
                }
            }
        } finally {
            policy.releasePrefetchBytes(retainedWire, resourceOwner)
            if (!completed) receipt?.close()
            releaseCache()
            synchronized(imageActivityLock) {
                onBytes?.let(slot.observers::remove)
                if (foregroundWaiting) slot.foregroundWaiters--
                if (slot.work === token) slot.work = null
                slot.users--
                if (slot.users == 0 && activeImages[fingerprint] === slot) activeImages.remove(fingerprint)
            }
        }
    }

    private fun toPage(page: io.github.jukomu.jmcomic.api.model.JmSearchPage, requestPage: Int): MangaPage {
        val current = page.currentPage()
        val total = page.totalPages()
        if (current != requestPage + 1 || current !in 1..500 || total !in 0..100_000 ||
            (total > 0 && current > total))
            throw SourceException("来源返回的分页信息无效，请刷新后重试。")
        val content = page.content()?.take(200)
        if (content == null && total > 0) throw SourceException("来源没有返回作品列表。")
        val rows = content.orEmpty().mapNotNull { item ->
            runCatching { manga(item) }.getOrNull()
        }.distinctBy(Manga::id)
        if ((!content.isNullOrEmpty() && rows.isEmpty()) || (total == 0 && rows.isNotEmpty()))
            throw SourceException("来源返回的作品列表无法识别，请更新来源后重试。")
        // Empty pages do not erase the source's validated remaining page count.
        val more = current < minOf(total, 500)
        return MangaPage(rows, more, if (more) requestPage + 1 else null)
    }

    private fun manga(item: JmAlbumMeta): Manga {
        val id = validId(item.id())
        return Manga(SourceKeys.manga(info.id, id), item.title()?.trim().orEmpty().ifBlank { "JM$id" },
            coverUrl = item.image()?.takeIf { it.startsWith("https://") }
                ?: "https://cdn-msp.jmapiproxy1.cc/media/albums/${id}_3x4.jpg",
            authors = item.authors().orEmpty(), description = item.description().orEmpty(),
            tags = item.tags().orEmpty(), sourceUrl = "${info.homeUrl}/album/$id",
            sourceId = info.id, sourceMangaId = id, sourceName = info.name)
    }

    private fun validId(value: String): String = value.takeIf { it.matches(Regex("[0-9]{1,14}")) }
        ?: throw SourceException("禁漫作品或章节编号无效。")
    private fun nativeMangaId(value: String): String {
        val ref = SourceKeys.decodeManga(value)
        require(!SourceKeys.isEncoded(value) || ref.sourceId == info.id) { "作品与禁漫来源不一致。" }
        return validId(ref.mangaId)
    }
    private fun checkPage(page: Int) = require(page in 0..499) { "禁漫分页超出范围。" }

    companion object {
        private const val SECRET_KEY = "adult_jm_session_v1"
        private const val LOGIN_REQUIRED = "此来源需要登录禁漫账号。"
        private val sortFilter = SourceFilter("sort", "排序", listOf(SourceChoice("mr", "最新"),
            SourceChoice("mv", "最多浏览"), SourceChoice("tf", "最多喜欢"), SourceChoice("mp", "图片最多")), "mr")
        private val periodFilter = SourceFilter("period", "时间", listOf(SourceChoice("t", "今日"),
            SourceChoice("w", "本周"), SourceChoice("m", "本月"), SourceChoice("a", "全部")), "a")
    }
}

private object JmNativeSourceProvider {
    @Volatile private var instance: JvmJmBodySource? = null
    @Synchronized fun get(context: PlatformContext): JvmJmBodySource =
        instance ?: JvmJmBodySource(context).also { instance = it }
}

actual fun createJmBodySource(context: PlatformContext): BodySource? = JmNativeSourceProvider.get(context)

internal actual fun nativeJmImageEpoch(context: PlatformContext): String =
    JmNativeSourceProvider.get(context).imageSessionEpoch()

actual suspend fun materializeJmPage(
    context: PlatformContext, mangaId: String, chapterId: String, page: Page,
    onBytes: ((Long) -> Unit)?,
    retry: Boolean,
): Page? {
    val ref = SourceKeys.decodeChapter(mangaId, chapterId)
    if (ref.sourceId != "jmcomic" || page.url.startsWith("file:")) return null
    val file = JmNativeSourceProvider.get(context).decryptedPageFile(ref.mangaId, ref.chapterId, page, onBytes, retry,
        observedWork = currentCoroutineContext()[ReaderPreparationWorkContext]?.work)
    return page.copy(url = file.toURI())
}

internal actual suspend fun cachedJmReaderPage(
    context: PlatformContext, mangaId: String, chapterId: String, page: Page,
): Page? {
    val ref = SourceKeys.decodeChapter(mangaId, chapterId)
    if (ref.sourceId != "jmcomic" || page.url.startsWith("file:")) return null
    val file = JmNativeSourceProvider.get(context).cachedReaderFile(ref.mangaId, ref.chapterId, page)
        ?: return null
    return page.copy(url = file.toURI())
}

internal actual suspend fun prefetchJmPage(
    context: PlatformContext, mangaId: String, chapterId: String, page: Page,
    budget: PrefetchByteBudget, work: PrefetchWork,
): Page? {
    val ref = SourceKeys.decodeChapter(mangaId, chapterId)
    if (ref.sourceId != "jmcomic") return null
    if (page.url.startsWith("file:")) return page
    val file = JmNativeSourceProvider.get(context).decryptedPageFile(ref.mangaId, ref.chapterId, page,
        budget = budget, observedWork = work)
    return page.copy(url = file.toURI())
}

actual suspend fun decryptedJmPageBytes(
    context: PlatformContext, mangaId: String, chapterId: String, page: Page,
): ByteArray? {
    val ref = SourceKeys.decodeChapter(mangaId, chapterId)
    if (ref.sourceId != "jmcomic") return null
    val file = JmNativeSourceProvider.get(context).decryptedPageFile(ref.mangaId, ref.chapterId, page)
    val release = dev.mangaflow.storage.StorageCacheStore.get(context).leaseFile(
        dev.mangaflow.storage.CacheBackend.JM, file, mangaId, chapterId, ref.sourceId, page.index)
    return try { file.readBytes() } finally { release() }
}

/** The upstream's public client/context constructors preserve its cookies, domains and decoder. */
private class RoutedJmDownloadSession(
    private val context: PlatformContext,
    private val mangaId: String,
    private val chapterId: String,
    private val route: DownloadRouteSnapshot,
) : JmDownloadSession {
    private val control = Any()
    @Volatile private var closed = false
    private class ClientHolder(val client: JmApiClient, val timeouts: ExperienceImageTimeouts,
        val resumeHost: String?, val resumeCookies: List<Cookie>) {
        val initialization = Mutex()
        var ready = false
        var readers = 0
        var retired = false
        var disposed = false
    }
    private var client: ClientHolder? = null
    private val clients = mutableSetOf<ClientHolder>()
    private val metadata = Mutex()
    private var images: List<JmImage>? = null
    @Volatile private var imageUrls: Set<HttpUrl> = emptySet()

    override suspend fun pages(): List<Page> = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val owned = acquireClient()
        try {
            val active = initializeClient(owned)
            val loaded = chapterImages(active)
            currentCoroutineContext().ensureActive()
            if (closed) throw CancellationException("下载已停止")
            loaded.mapIndexed { index, image ->
                val url = image.downloadUrl
                require(url.startsWith("https://") && url.length <= 4096) { "来源返回的图片地址无效。" }
                Page(index, url)
            }
        } finally { releaseClient(owned) }
    }

    private suspend fun chapterImages(active: JmApiClient): List<JmImage> = metadata.withLock {
        images ?: runInterruptible { active.getPhoto(chapterId) }.let { photo ->
            if (!photo.albumId().isNullOrBlank() && photo.albumId() != mangaId)
                throw SourceException("章节作品编号不一致，已停止下载。")
            photo.images()?.takeIf { it.isNotEmpty() && it.size <= 10_000 }?.toList()
                ?: throw SourceException("章节没有可下载图片。")
        }.also { loaded ->
            imageUrls = loaded.map { it.downloadUrl.toHttpUrl() }.toSet()
            images = loaded
        }
    }

    override suspend fun read(page: Page): ByteArray = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        if (closed) throw CancellationException("下载已停止")
        require(page.index in 0..9_999) { "图片序号无效。" }
        val policy = ExperiencePolicyStore.get(context)
        val runtime = policy.state.value.runtime
        // Reuse the exact previously materialized image before opening a routed connection.
        val fingerprint = jmImageFingerprint(chapterId, page,
            page.sourceSessionEpoch.ifBlank { jmDigest("native-jm-anonymous") }, route)
        val cached = StorageFile(StorageFile(cacheDirectory(context), "jm-decoded"), fingerprint + ".jpg")
        val releaseCache = dev.mangaflow.storage.StorageCacheStore.get(context).leaseFile(
            dev.mangaflow.storage.CacheBackend.JM, cached, SourceKeys.manga("jmcomic", mangaId),
            SourceKeys.chapter("jmcomic", mangaId, chapterId), "jmcomic", page.index)
        try {
            if (cached.isFile && cached.length() in 128L..runtime.maxImageBytes &&
                readJmImageBounds(cached, runtime, policy, PrefetchResourceOwner(), optional = false) != null) {
                currentCoroutineContext().ensureActive()
                if (closed) throw CancellationException("下载已停止")
                return@withContext jmCacheIo { cached.readBytes() }
            }
        } finally { releaseCache() }
        val owned = acquireClient()
        try {
            val active = initializeClient(owned)
            currentCoroutineContext().ensureActive()
            val pages = chapterImages(active)
            val image = pages.getOrNull(page.index) ?: throw SourceException("图片页码超出范围。")
            // A restored job keeps its saved page identity and frozen route. The pinned client
            // may use its current CDN for the same exact media object after process restart.
            jmManifestImage(page.url, image, chapterId)
            if (closed) throw CancellationException("下载已停止")
            val bytes = runInterruptible { active.fetchImageBytes(image) }
            currentCoroutineContext().ensureActive()
            if (closed) throw CancellationException("下载已停止")
            require(bytes.size.toLong() in 128L..dev.mangaflow.experience.ExperiencePolicyStore.get(context).state.value.runtime.maxImageBytes) { "图片解码结果无效或体积过大。" }
            bytes
        } finally { releaseClient(owned) }
    }

    /** New requests use the new tuple; an in-flight page retains and eventually retires its old client. */
    private fun acquireClient(): ClientHolder {
        var closeAfter: JmApiClient? = null
        val owned = synchronized(control) {
            if (closed) throw CancellationException("下载已停止")
            val timeouts = dev.mangaflow.experience.ExperiencePolicyStore.get(context).state.value.imageTimeouts()
            val previous = client
            val active = if (previous == null || previous.timeouts != timeouts) {
                ClientHolder(buildClient(timeouts), timeouts, previous?.client?.usedDomain,
                    previous?.client?.cookies?.toList().orEmpty()).also { created ->
                    clients += created
                    client = created
                    if (previous != null) {
                        previous.retired = true
                        if (previous.readers == 0 && !previous.disposed) {
                            previous.disposed = true
                            clients.remove(previous)
                            closeAfter = previous.client
                        }
                    }
                }
            } else previous
            active.readers++
            active
        }
        runCatching { closeAfter?.close() }
        return owned
    }

    private suspend fun initializeClient(owned: ClientHolder): JmApiClient {
        try {
            owned.initialization.withLock {
                if (closed) throw CancellationException("下载已停止")
                if (!owned.ready) {
                    runInterruptible { owned.client.initializeAsync().get() }
                    currentCoroutineContext().ensureActive()
                    if (closed) throw CancellationException("下载已停止")
                    val host = owned.resumeHost
                    if (host != null && owned.resumeCookies.isNotEmpty() && host in owned.client.domainStates) {
                        owned.client.useDomain(host)
                        owned.client.cookies = owned.resumeCookies
                    }
                    owned.ready = true
                }
            }
            return owned.client
        } catch (cancel: CancellationException) {
            // One waiter leaving must not retire a healthy transport still held by other pages.
            throw cancel
        } catch (failure: Exception) {
            synchronized(control) {
                if (client === owned) client = null
                owned.retired = true
            }
            throw failure
        }
    }

    private fun releaseClient(owned: ClientHolder) {
        val closing = synchronized(control) {
            check(owned.readers > 0)
            owned.readers--
            if (owned.retired && owned.readers == 0 && !owned.disposed) {
                owned.disposed = true
                clients.remove(owned)
                owned.client
            } else null
        }
        runCatching { closing?.close() }
    }

    private fun buildClient(timeouts: ExperienceImageTimeouts): JmApiClient {
        val deadlines = timeouts
        val config = JmConfiguration.Builder().clientType(ClientType.API)
            .retryTimes(2).cacheSize(24 * 1024 * 1024).downloadThreadPoolSize(1)
            .imageTimeout(Duration.ofMillis(deadlines.idleMillis)).closeTimeoutMs(1_000).build()
        val bundle = OkHttpBuilder.build(config)
        val http = bundle.client.newBuilder().applyDownloadRoute(route)
            .connectTimeout(deadlines.connectMillis, TimeUnit.MILLISECONDS)
            .callTimeout(deadlines.totalMillis, TimeUnit.MILLISECONDS)
            .addInterceptor { chain ->
                val imageRequest = chain.call().request().url in imageUrls
                val request = chain.request()
                val response = chain.proceed(if (imageRequest) request.forJmImageBody() else request)
                if (!imageRequest) response else guardedJmImageBody(response,
                    dev.mangaflow.experience.ExperiencePolicyStore.get(context).state.value.runtime.maxImageBytes)
            }
            .addNetworkInterceptor { chain ->
                val imageRequest = chain.call().request().url in imageUrls
                val response = chain.proceed(chain.request())
                if (!imageRequest) response else guardedJmImageBody(response,
                    dev.mangaflow.experience.ExperiencePolicyStore.get(context).state.value.runtime.maxImageBytes)
            }.build()
        return JmApiClient(config, http, bundle.cookieManager, bundle.domainManager)
    }

    override fun close() {
        val owned = synchronized(control) {
            closed = true
            client = null
            clients.mapNotNull { holder ->
                if (holder.disposed) null else holder.client.also { holder.disposed = true; holder.retired = true }
            }.also { clients.clear() }
        }
        owned.forEach { runCatching { it.close() } }
    }

}

internal actual fun createJmDownloadSession(
    context: PlatformContext, mangaId: String, chapterId: String, route: DownloadRouteSnapshot,
): JmDownloadSession? {
    val ref = SourceKeys.decodeChapter(mangaId, chapterId)
    if (ref.sourceId != "jmcomic") return null
    require(ref.mangaId.matches(Regex("[0-9]{1,14}")) && ref.chapterId.matches(Regex("[0-9]{1,14}"))) {
        "来源的作品或章节编号无效。"
    }
    return RoutedJmDownloadSession(context, ref.mangaId, ref.chapterId, route.checked())
}
