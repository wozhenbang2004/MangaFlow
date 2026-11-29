package dev.mangaflow.galgame

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal enum class GalSource(val title: String, val home: String) {
    KUNGAL("鲲 Galgame", "https://www.kungal.com/galgame"),
    GALZY("GalZY", "https://www.galzy.moe/"),
    AUTHOR("作者直发", "https://github.com/chucinigerenji/zanka/releases"),
    ITCH("itch.io", "https://itch.io/games/genre-visual-novel/platform-web"),
    CNGAL("CnGal", "https://www.cngal.org/")
}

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
) {
    val stageId: String get() = "${source.name}:$key"
    fun asGame(): GalGame = GalGame(
        id = stageId, title = title, cover = cover, artwork = artwork, synopsis = synopsis,
        onlineSource = source, onlinePage = pageUrl, browserPlayable = browserPlayable,
    )
}

internal enum class GalKungalKind { HOSTED, FORUM }

internal data class GalOnlineRelease(
    val label: String,
    val url: String,
    val kungalResourceId: Long? = null,
    val kungalKind: GalKungalKind = GalKungalKind.HOSTED,
    val galzyFile: GalzyFilePointer? = null,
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

internal fun galProviderPage(source: GalSource, url: String): String? {
    val parsed = url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() } ?: return null
    val safe = when (source) {
        GalSource.ITCH -> parsed.host.endsWith(".itch.io") && parsed.pathSegments.firstOrNull()?.isNotBlank() == true
        GalSource.AUTHOR -> galDirectCatalog.any { it.pageUrl == parsed.toString() }
        GalSource.KUNGAL -> parsed.host in setOf("www.kungal.com", "kungal.com") &&
            parsed.pathSegments.firstOrNull() == "galgame" &&
            parsed.pathSegments.getOrNull(1)?.toLongOrNull()?.let { it > 0 } == true
        GalSource.GALZY -> parsed.host in setOf("www.galzy.moe", "galzy.moe") &&
            parsed.pathSegments.firstOrNull()?.matches(Regex("v[1-9][0-9]{0,12}")) == true &&
            parsed.pathSegments.drop(1).all(String::isBlank)
        GalSource.CNGAL -> parsed.host in setOf("www.cngal.org", "cngal.org") &&
            parsed.pathSegments.take(2) == listOf("entries", "index") &&
            parsed.pathSegments.getOrNull(2)?.toIntOrNull()?.let { it > 0 } == true
    }
    return parsed.toString().takeIf { safe }
}

internal suspend fun browseGalSources(
    context: PlatformContext,
    sources: List<GalSource>,
    query: String,
    onResult: (GalSource, GalSourceResults) -> Unit,
) = coroutineScope {
    sources.forEach { source ->
        launch {
            val result = try {
                val rows = withTimeoutOrNull(18_000L) {
                    when (source) {
                        GalSource.AUTHOR -> browseGalAuthorReleases(query)
                        GalSource.KUNGAL -> browseGalKungal(context, query)
                        GalSource.GALZY -> browseGalGalzy(context, query)
                        GalSource.ITCH -> browseGalItch(context, query)
                        GalSource.CNGAL -> browseGalChinese(context, query)
                    }
                }
                if (rows == null) GalSourceResults(emptyList(), "请求超时")
                else GalSourceResults(rows.filter { it.source == source && galProviderPage(source, it.pageUrl) != null }
                    .distinctBy { it.stageId }.take(40))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                GalSourceResults(emptyList(), "暂时连不上来源")
            }
            onResult(source, result)
        }
    }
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
    GalOnlineGame("cngal:5140", GalSource.CNGAL, "饿殍：明末千里行", "https://www.cngal.org/entries/index/5140",
        platformNote = "Windows · Android"),
) + galDirectCatalog
