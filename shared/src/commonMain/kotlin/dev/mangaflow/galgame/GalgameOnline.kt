package dev.mangaflow.galgame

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
    val stageId: String get() = "${source.name}:$key"
    fun asGame(): GalGame = GalGame(
        id = stageId, title = title, cover = cover, artwork = artwork, synopsis = synopsis,
        onlineSource = source, onlinePage = pageUrl, browserPlayable = browserPlayable,
        vndbId = normalizedGalVndbId(vndbId), bangumiId = bangumiId?.takeIf { it > 0 },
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
internal data class GalSourceResults(val games: List<GalOnlineGame>, val error: String? = null)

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

internal suspend fun <T> withGalSourceRequest(source: GalSource, read: suspend () -> T): T =
    withContext(Dispatchers.IO) { galSourceRequests.getValue(source).withLock { read() } }

internal suspend fun browseGalSources(
    context: PlatformContext,
    sources: List<GalSource>,
    query: String,
    onResult: (GalSource, GalSourceResults) -> Unit,
) = coroutineScope {
    sources.distinct().forEach { source ->
        launch { onResult(source, browseGalSource(context, source, query)) }
    }
}

internal suspend fun browseGalSource(context: PlatformContext, source: GalSource, query: String): GalSourceResults =
    withGalSourceRequest(source) { readGalCatalogPage(context, source, query) }

private suspend fun readGalCatalogPage(context: PlatformContext, source: GalSource, query: String): GalSourceResults = try {
    val rows = withTimeoutOrNull(18_000L) {
        when (source) {
            GalSource.AUTHOR -> browseGalAuthorReleases(query)
            GalSource.KUNGAL -> browseGalKungal(context, query)
            GalSource.GALZY -> browseGalGalzy(context, query)
            GalSource.SHIONLIB -> browseGalShionlib(context, query)
            GalSource.SAKUGAL -> browseGalSakuGal(context, query)
            GalSource.TOUCHGAL -> browseGalTouchGal(context, query)
            GalSource.ITCH -> browseGalItch(context, query)
            GalSource.CNGAL -> browseGalChinese(context, query)
            GalSource.NEXTMOE -> browseGalNextMoe(context, query)
            GalSource.VNDB -> browseGalVndb(context, query)
            GalSource.BANGUMI -> browseGalBangumi(context, query)
            GalSource.YMGAL -> browseGalYmgal(context, query)
            GalSource.TWO_D_FAN -> browseGal2DFan(context, query)
        }
    }
    if (rows == null) GalSourceResults(emptyList(), "请求超时")
    else GalSourceResults(rows.filter { it.source == source && galProviderPage(source, it.pageUrl) != null }
        .distinctBy(GalOnlineGame::stageId).take(40))
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    GalSourceResults(emptyList(), "暂时连不上来源")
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
