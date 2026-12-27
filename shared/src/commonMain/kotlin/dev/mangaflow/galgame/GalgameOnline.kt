package dev.mangaflow.galgame

import dev.mangaflow.anime.sources.AnimeSourceException
import dev.mangaflow.data.SourceException
import dev.mangaflow.data.searchFailureMessage
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class GalSourceKind(val title: String) {
    RESOURCE("资源站"), RELEASE("发行与试玩"), METADATA("作品资料"),
}

internal enum class GalSource(val title: String, val home: String, val kind: GalSourceKind) {
    KUNGAL("鲲 Galgame", "https://www.kungal.com/galgame", GalSourceKind.RESOURCE),
    GALZY("GalZY", "https://www.galzy.moe/", GalSourceKind.RESOURCE),
    SHIONLIB("书音的图书馆", "https://shionlib.com/", GalSourceKind.RESOURCE),
    SAKUGAL("樱之歌", "https://game.sakugal.one/", GalSourceKind.RESOURCE),
    TOUCHGAL("TouchGal", "https://www.touchgal.ink/", GalSourceKind.RESOURCE),
    AUTHOR("作者直发", "https://github.com/chucinigerenji/zanka/releases", GalSourceKind.RELEASE),
    ITCH("itch.io", "https://itch.io/games/genre-visual-novel/platform-web", GalSourceKind.RELEASE),
    CNGAL("CnGal", "https://www.cngal.org/", GalSourceKind.RELEASE),
    NEXTMOE("未萌 NextMoe", "https://developer.nextmoe.dev/", GalSourceKind.METADATA),
    VNDB("VNDB", "https://vndb.org/", GalSourceKind.METADATA),
    BANGUMI("Bangumi", "https://bgm.tv/game", GalSourceKind.METADATA),
    YMGAL("月幕 Galgame", "https://www.ymgal.games/", GalSourceKind.METADATA),
    TWO_D_FAN("2DFan", "https://fan2d.top/", GalSourceKind.METADATA),
}

internal data class GalWorkInfo(
    val developer: String? = null,
    val tags: List<String> = emptyList(),
    val credits: List<String> = emptyList(),
    val screenshots: List<String> = emptyList(),
    val ratings: List<GalWorkRating> = emptyList(),
)

internal data class GalWorkRating(val source: String, val value: Double, val scale: Int, val votes: Int)

internal data class GalOnlineGame(
    val key: String,
    val source: GalSource,
    val title: String,
    val pageUrl: String,
    val cover: String? = null,
    val artwork: String? = null,
    val synopsis: String = "",
    val browserPlayable: Boolean = false,
    val platformNote: String? = null,
    val directFiles: List<GalDirectDownload> = emptyList(),
    val aliases: List<String> = emptyList(),
    val vndbId: String? = null,
    val bangumiId: Int? = null,
    val released: String? = null,
    val info: GalWorkInfo = GalWorkInfo(),
    val profile: GalWorkProfile = GalWorkProfile(),
) {
    // Immutable provider identity is used for merging, lookup, selection and actions.
    // A data-class copy with a changed provider, key or external id recomputes both values.
    val stageId: String = "${source.name}:$key"
    val catalogVndbId: String? = normalizedGalVndbId(vndbId)
    fun asGame(
        id: String = stageId, jacket: String? = cover, scene: String? = artwork, favorite: Boolean = false,
    ): GalGame = GalGame(
        id = id, title = title, cover = jacket, artwork = scene, synopsis = synopsis, favorite = favorite,
        onlineSource = source, onlinePage = pageUrl, browserPlayable = browserPlayable,
        vndbId = catalogVndbId, bangumiId = bangumiId?.takeIf { it > 0 },
        aliases = normalizedGalAliases(aliases),
    )
}

internal enum class GalKungalKind { HOSTED, FORUM }

internal data class GalOnlineRelease(
    val label: String,
    val url: String,
    val kungalResourceId: Long? = null,
    val kungalKind: GalKungalKind = GalKungalKind.HOSTED,
    val galzyFile: GalzyFilePointer? = null,
    val edition: GalWorkEdition? = null,
    val platforms: Set<GalDownloadPlatform> = emptySet(),
)

internal data class GalzyFilePointer(val workId: String, val path: String, val fileName: String)

internal data class GalKungalLink(val label: String, val url: String)
internal data class GalKungalResolved(
    val download: GalDirectDownload? = null,
    val pageUrl: String? = null,
    val links: List<GalKungalLink> = emptyList(),
    val extractionCode: String? = null,
    val archivePassword: String? = null,
)
internal data class GalSourceResults(
    val games: List<GalOnlineGame>,
    val error: String? = null,
    val needsAuthorization: Boolean = false,
    val hint: String? = null,
    val accessDenied: Boolean = false,
    val connectionIssue: Boolean = false,
    val deferred: Boolean = false,
    /** Monotonic milliseconds. A missing deadline never implies a suggested retry delay. */
    val retryAt: Long? = null,
)

internal fun GalSource.localCatalogue(term: String) = this == GalSource.AUTHOR || this == GalSource.GALZY && term.isEmpty()

// Only issue a request when the adapter can search the actual submitted term. A skipped
// provider must not look like a successful zero-match response or search a truncated prefix.
internal fun GalSource.queryHint(term: String): String? {
    if (this == GalSource.TOUCHGAL) {
        val length = term.count { it.code !in 0xdc00..0xdfff }
        return "请输入 3 至 100 个字".takeUnless { length in 3..100 }
    }
    if (term.isEmpty() && (this == GalSource.BANGUMI || this == GalSource.TWO_D_FAN)) return "输入标题后搜索"
    val limit = when (this) {
        GalSource.YMGAL -> 95
        GalSource.KUNGAL, GalSource.GALZY, GalSource.SHIONLIB, GalSource.SAKUGAL, GalSource.NEXTMOE -> 100
        GalSource.CNGAL, GalSource.TWO_D_FAN, GalSource.VNDB -> 160
        GalSource.BANGUMI, GalSource.ITCH -> 200
        else -> return null
    }
    return "请将关键词缩短至 $limit 字以内".takeIf { term.length > limit }
}

internal fun galSourceFailure(failure: Exception): String {
    val message = failure.message.orEmpty()
    val status = failure.galStatus()
    val network = failure.galNetworkHint()
    val pause = failure.galRetryWindow()
    // Adapters can include signed URLs, input or protocol details in an exception.
    // Display only fixed guidance or the shared sanitized network classification.
    val normalized = if (failure is AnimeSourceException) {
        SourceException(message, retryAfterSeconds = failure.retryAfterSeconds, httpStatus = failure.httpStatus)
    } else failure
    val reason = when {
        failure is GalTouchGalAccessDenied -> failure.state.detail
        status == 209 || status == 210 || status == null && failure.galAccessDenied() ->
            "来源要求额外验证，请在原站查看访问要求。"
        status == 401 -> "来源要求登录或更新授权（HTTP 401）。"
        status == 403 -> "来源拒绝本次访问（HTTP 403），请到原站核对权限或验证要求。"
        status == 407 -> "代理要求验证（HTTP 407），请检查网络线路。"
        status == 429 -> "来源限制了请求频率（HTTP 429）。"
        status == 503 -> "来源暂时不可用（HTTP 503）。"
        status == 408 || status == 504 -> "等待来源响应超时（HTTP $status）。"
        pause != null && status == null -> "来源要求暂缓请求。"
        failure is GalHttpFailure && status != null -> "来源暂时无法读取（HTTP $status）。"
        normalized is SourceException && (normalized.httpStatus != null || normalized.retryAfterSeconds > 0L) ->
            searchFailureMessage(normalized)
        network != null -> network
        "过于频繁" in message -> "请求过于频繁，请稍后重试。"
        "线路已变更" in message -> "线路已变更，请重新读取。"
        "超时" in message -> "请求超时，请检查线路后重试。"
        "目录" in message && ("可读取" in message || "可识别" in message) -> "目录格式有变化，可打开原站查看。"
        else -> searchFailureMessage(normalized)
    }
    return if (pause == null) reason else "$reason ${pause.label}"
}

private val galNumericId = Regex("[1-9][0-9]{0,17}")
private val galYmgalId = Regex("GA[1-9][0-9]{0,17}")

internal fun galProviderPage(source: GalSource, url: String): String? {
    val parsed = url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() } ?: return null
    val safe = when (source) {
        GalSource.ITCH -> parsed.host.endsWith(".itch.io") && parsed.pathSegments.firstOrNull()?.isNotBlank() == true
        GalSource.AUTHOR -> galDirectCatalog.any { it.pageUrl == parsed.toString() }
        GalSource.KUNGAL -> parsed.host in setOf("www.kungal.com", "kungal.com") &&
            parsed.pathSegments.firstOrNull() == "galgame" &&
            parsed.pathSegments.getOrNull(1)?.toLongOrNull()?.let { it > 0 } == true
        GalSource.GALZY -> parsed.host in setOf("www.galzy.moe", "galzy.moe") &&
            parsed.pathSegments.firstOrNull()?.matches(Regex("v[1-9][0-9]{0,12}")) == true &&
            parsed.pathSegments.drop(1).all(String::isBlank)
        GalSource.SHIONLIB -> galShionlibPageId(parsed.toString()) != null
        GalSource.SAKUGAL -> galSakuGalPageId(parsed.toString()) != null
        GalSource.TOUCHGAL -> galTouchGalPageId(parsed.toString()) != null
        GalSource.CNGAL -> parsed.host in setOf("www.cngal.org", "cngal.org") &&
            parsed.pathSegments.take(2) == listOf("entries", "index") &&
            parsed.pathSegments.getOrNull(2)?.toIntOrNull()?.let { it > 0 } == true
        GalSource.NEXTMOE -> parsed.host == "developer.nextmoe.dev" &&
            parsed.pathSegments.take(2) == listOf("explore", "work") &&
            parsed.pathSegments.getOrNull(2)?.matches(galNumericId) == true &&
            parsed.pathSegments.drop(3).all(String::isBlank)
        GalSource.VNDB -> parsed.host == "vndb.org" &&
            normalizedGalVndbId(parsed.pathSegments.firstOrNull()) != null &&
            parsed.pathSegments.drop(1).all(String::isBlank)
        GalSource.BANGUMI -> parsed.host == "bgm.tv" && parsed.pathSegments.firstOrNull() == "subject" &&
            parsed.pathSegments.getOrNull(1)?.toIntOrNull()?.let { it > 0 } == true &&
            parsed.pathSegments.drop(2).all(String::isBlank)
        GalSource.YMGAL -> parsed.host == "www.ymgal.games" &&
            parsed.pathSegments.firstOrNull()?.matches(galYmgalId) == true &&
            parsed.pathSegments.drop(1).all(String::isBlank)
        GalSource.TWO_D_FAN -> gal2DFanWorkPage(parsed.toString()) != null
    }
    return parsed.toString().takeIf { safe }
}

// Each catalogue has one request lane shared by discovery, metadata search and related works.
// A site waiting for its own timeout must never hold up an unrelated provider.
private val galSourceRequests = GalSource.entries.associateWith { Mutex() }

internal suspend fun <T> withGalSourceRequest(
    source: GalSource, owner: Any = touchGalSessionChanges.value, local: Boolean = false, read: suspend () -> T,
): T = withContext(Dispatchers.IO) {
    if (!local) source.checkReadLimit(owner)
    galSourceRequests.getValue(source).withLock {
        if (local) read() else withGalReadLimit(source, owner, read)
    }
}

internal suspend fun browseGalSources(
    context: PlatformContext,
    sources: List<GalSource>,
    query: String,
    onResult: (GalSource, GalSourceResults) -> Unit,
) = coroutineScope {
    val owner = touchGalSessionChanges.value
    sources.distinct().forEach { source ->
        launch {
            val result = browseGalSource(context, source, query, owner = owner)
            if (owner === touchGalSessionChanges.value) onResult(source, result)
        }
    }
}

internal suspend fun browseGalSource(
    context: PlatformContext, source: GalSource, query: String, refresh: Boolean = false,
    owner: Any = touchGalSessionChanges.value,
): GalSourceResults {
    val term = query.trim()
    source.queryHint(term)?.let { return GalSourceResults(emptyList(), hint = it) }
    val route = source.routeRevision()
    return try {
        // Include time queued behind a request from another pane, not just network time.
        withTimeoutOrNull(18_000L) {
            withGalSourceRequest(source, owner, source.localCatalogue(term)) {
                // The request may have waited behind another lookup while the account changed.
                if (owner !== touchGalSessionChanges.value) GalSourceResults(emptyList(), "账户已变更，请重新搜索。")
                else if (route != source.routeRevision()) GalSourceResults(emptyList(), "线路已变更，请重新搜索。")
                else readGalCatalogPage(context, source, term, refresh, owner)
            }
        } ?: GalSourceResults(emptyList(), "请求超时，请检查线路后重试。", connectionIssue = true)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        val denied = failure as? GalTouchGalAccessDenied
        GalSourceResults(emptyList(), galSourceFailure(failure),
            needsAuthorization = denied != null && denied.state != TouchGalState.FORBIDDEN,
            accessDenied = failure.galAccessDenied(), connectionIssue = failure.galConnectionFailure(),
            retryAt = source.retryAt(owner))
    }
}

private suspend fun readGalCatalogPage(
    context: PlatformContext, source: GalSource, query: String, refresh: Boolean, owner: Any,
): GalSourceResults {
    val rows = when (source) {
        GalSource.AUTHOR -> browseGalAuthorReleases(query)
        GalSource.KUNGAL -> browseGalKungal(context, query)
        GalSource.GALZY -> browseGalGalzy(context, query)
        GalSource.SHIONLIB -> browseGalShionlib(context, query)
        GalSource.SAKUGAL -> browseGalSakuGal(context, query)
        GalSource.TOUCHGAL -> browseGalTouchGal(context, query, owner)
        GalSource.ITCH -> browseGalItch(context, query, refresh)
        GalSource.CNGAL -> browseGalChinese(context, query)
        GalSource.NEXTMOE -> browseGalNextMoe(context, query)
        GalSource.VNDB -> browseGalVndb(context, query)
        GalSource.BANGUMI -> browseGalBangumi(context, query)
        GalSource.YMGAL -> browseGalYmgal(context, query)
        GalSource.TWO_D_FAN -> browseGal2DFan(context, query)
    }
    val verified = rows.filter { it.source == source && galProviderPage(source, it.pageUrl) != null }
        .distinctBy(GalOnlineGame::stageId).take(40)
    return if (rows.isNotEmpty() && verified.isEmpty()) GalSourceResults(emptyList(), "作品链接无效，可打开原站查看。")
        else GalSourceResults(verified)
}

// Editorial starting points from actual publisher/release pages. Shown before the live list is ready.
internal val galSourceHighlights get() = listOf(
    GalOnlineGame("kungal:24", GalSource.KUNGAL, "苍之彼方的四重奏", "https://www.kungal.com/galgame/24",
        cover = "https://image.kungal.iloveren.link/6f/e2/6fe2f9ae7b61e26edba971abe3d3cffa306a78020b27e8150e8cb51e8a0e4b6f.webp",
        artwork = "https://image.kungal.iloveren.link/00/f3/00f3db1d03bc8c260e734cf187fe2bea07f7886bf7868b538ea56a96728e689f.webp",
        platformNote = "鲲 Galgame · 资源站"),
    GalOnlineGame("kungal:145", GalSource.KUNGAL, "饿殍：明末千里行", "https://www.kungal.com/galgame/145",
        platformNote = "鲲 Galgame · 资源站"),
    GalOnlineGame("itch:https://seren-lore.itch.io/dream-of-lanruo", GalSource.ITCH, "兰若惊梦", "https://seren-lore.itch.io/dream-of-lanruo",
        browserPlayable = true, platformNote = "作者发布 · 网页版"),
    GalOnlineGame("itch:https://nomnomnami.itch.io/her-tears-were-my-light", GalSource.ITCH, "her tears were my light",
        "https://nomnomnami.itch.io/her-tears-were-my-light", browserPlayable = true, platformNote = "作者发布 · 网页版"),
    GalOnlineGame("cngal:5140", GalSource.CNGAL, "饿殍：明末千里行", "https://www.cngal.org/entries/index/5140"),
) + browseGalAuthorReleases("")
