package dev.mangaflow.galgame

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal enum class GalSource(val title: String, val home: String) {
    STEAM("Steam", "https://store.steampowered.com/category/visual_novel"),
    AUTHOR("作者直发", "https://github.com/chucinigerenji/zanka/releases"),
    KUNGAL("鲲 Galgame", "https://www.kungal.com/galgame"),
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
    val steamId: Int? = null,
    val browserPlayable: Boolean = false,
    val platformNote: String? = null,
    val directFiles: List<GalDirectDownload> = emptyList(),
) {
    val stageId: String get() = "${source.name}:$key"
    val primaryAction: String get() = when {
        browserPlayable -> "网页版游玩"
        source == GalSource.STEAM -> "打开 Steam"
        source == GalSource.AUTHOR -> "查看下载"
        else -> "查看发行版本"
    }

    fun asGame(): GalGame = GalGame(
        id = stageId, title = title, steamId = steamId, cover = cover, artwork = artwork, synopsis = synopsis,
        onlineSource = source, onlinePage = pageUrl, browserPlayable = browserPlayable,
    )
}

internal data class GalOnlineRelease(val label: String, val url: String, val kungalResourceId: Long? = null)
internal data class GalKungalResolved(val download: GalDirectDownload? = null, val pageUrl: String? = null)
internal data class GalSourceResults(val games: List<GalOnlineGame>, val error: String? = null)

internal fun galProviderPage(source: GalSource, url: String): String? {
    val parsed = url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() } ?: return null
    val safe = when (source) {
        GalSource.STEAM -> parsed.host == "store.steampowered.com" && parsed.pathSegments.firstOrNull() == "app" &&
            parsed.pathSegments.getOrNull(1)?.toIntOrNull()?.let { it > 0 } == true
        GalSource.ITCH -> parsed.host.endsWith(".itch.io") && parsed.pathSegments.firstOrNull()?.isNotBlank() == true
        GalSource.AUTHOR -> galDirectCatalog.any { it.pageUrl == parsed.toString() }
        GalSource.KUNGAL -> parsed.host in setOf("www.kungal.com", "kungal.com") &&
            parsed.pathSegments.firstOrNull() == "galgame" &&
            parsed.pathSegments.getOrNull(1)?.toLongOrNull()?.let { it > 0 } == true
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
                        GalSource.STEAM -> browseGalSteam(context, query)
                        GalSource.AUTHOR -> browseGalAuthorReleases(query)
                        GalSource.KUNGAL -> browseGalKungal(context, query)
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
    GalOnlineGame("steam:1044620", GalSource.STEAM, "苍之彼方的四重奏", "https://store.steampowered.com/app/1044620/",
        cover = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/1044620/header_schinese.jpg?t=1747952729",
        artwork = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/1044620/page_bg_raw.jpg?t=1747952729",
        steamId = 1044620, platformNote = "Windows · Steam"),
    GalOnlineGame("steam:324160", GalSource.STEAM, "CLANNAD", "https://store.steampowered.com/app/324160/", steamId = 324160,
        platformNote = "Windows · Steam"),
    GalOnlineGame("itch:https://seren-lore.itch.io/dream-of-lanruo", GalSource.ITCH, "兰若惊梦", "https://seren-lore.itch.io/dream-of-lanruo",
        browserPlayable = true, platformNote = "作者发布 · 网页版"),
    GalOnlineGame("itch:https://nomnomnami.itch.io/her-tears-were-my-light", GalSource.ITCH, "her tears were my light",
        "https://nomnomnami.itch.io/her-tears-were-my-light", browserPlayable = true, platformNote = "作者发布 · 网页版"),
    GalOnlineGame("cngal:5140", GalSource.CNGAL, "饿殍：明末千里行", "https://www.cngal.org/entries/index/5140",
        platformNote = "Windows · Android"),
) + galDirectCatalog
