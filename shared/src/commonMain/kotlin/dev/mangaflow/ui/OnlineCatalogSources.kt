package dev.mangaflow.ui

import dev.mangaflow.MangaViewModel
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.anime.searchPublicDouban
import dev.mangaflow.anime.sources.DOUBAN_PROVIDER
import dev.mangaflow.anime.sources.AnimeMetadataRepository
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.galgame.GalGame
import dev.mangaflow.galgame.GalOnlineGame
import dev.mangaflow.galgame.GalSource
import dev.mangaflow.galgame.GalSourceKind
import dev.mangaflow.galgame.browseGalSource
import dev.mangaflow.galgame.galPlatformAvailable
import dev.mangaflow.galgame.matchesCatalogPage
import dev.mangaflow.galgame.normalizedGalVndbId
import dev.mangaflow.galgame.queryHint
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.novel.novelRouteId
import dev.mangaflow.novel.canOpenOnlineBook
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.storage.PreferenceChangeListener
import dev.mangaflow.platform.storage.preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

// Cross-section discovery is intentionally smaller than each workspace's full search.
// Only built-in, anonymous catalogues are candidates. Never query user scripts,
// video resolvers, account shelves or game download providers from this panel.
internal val onlineComicSources = listOf("copy", "baozi", "manhuagui", "mangabz", "mangadex")
internal val onlineNovelSources = listOf("copy", "lightnovel", "sfacg", "linovel")
internal val onlineGameSources = listOf(
    GalSource.VNDB, GalSource.BANGUMI, GalSource.NEXTMOE, GalSource.YMGAL, GalSource.TWO_D_FAN,
)

internal fun GalOnlineGame.onlineVisible(items: List<GalGame>?, hidden: Set<String>): Boolean {
    if (items == null || title.isBlank() || source.kind != GalSourceKind.METADATA ||
        source !in onlineGameSources || source.name in hidden || !matchesCatalogPage()) return false
    val vndb = normalizedGalVndbId(vndbId)
    return items.none { game ->
        game.hidden && (game.id == stageId || game.onlinePage == pageUrl || game.catalogReference?.page == pageUrl ||
            vndb != null && normalizedGalVndbId(game.vndbId) == vndb ||
            bangumiId != null && bangumiId == game.bangumiId)
    }
}

internal data class OnlineAnswer(
    val rows: List<OnlineWork> = emptyList(),
    val problem: String? = null,
    val excluded: Set<String> = emptySet(),
    val retryAt: Long? = null,
    val accessDenied: Boolean = false,
)

internal class OnlineProvider(
    val id: String,
    val label: String,
    private val category: DownloadCategory? = null,
    private val allowed: () -> Boolean = { true },
    val manual: Boolean = false,
    val timeoutMillis: Long = 18_000L,
    val read: suspend (retry: Boolean) -> OnlineAnswer,
) {
    // A broken proxy for one provider should not block its neighbours. A null
    // snapshot never permits a request, including the default system route.
    private fun snapshot() = try {
        DownloadRoutingStore.activeSourceSnapshot(id, category)
    } catch (_: DownloadRouteException) { null }

    val route = snapshot()
    fun current() = allowed() && snapshot() == route
}

private fun MangaViewModel.canSearchComic(id: String): Boolean =
    repository.sourceRequestAllowed(id, adult = false) && bodySources.entries.value.any {
        it.source.id == id && it.isInstalled && it.enabled && !it.removed && !it.adult && !it.source.adult
    }

private fun PlatformContext.hiddenGameSources(): Set<String> =
    preferences(this, "galgame_discovery_v1").getStringSet("hidden", emptySet()).orEmpty().toSet()

internal fun PlatformContext.observeHiddenGameSources(): Flow<Set<String>> = callbackFlow<Unit> {
    val prefs = preferences(this@observeHiddenGameSources, "galgame_discovery_v1")
    val listener = PreferenceChangeListener { _, name ->
        if (name == null || name == "hidden") trySend(Unit)
    }
    prefs.registerOnSharedPreferenceChangeListener(listener)
    trySend(Unit)
    awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
}.conflate().map { hiddenGameSources() }

private val gameRoutes = mapOf(
    GalSource.VNDB to "galgame-vndb", GalSource.BANGUMI to "galgame-bangumi",
    GalSource.NEXTMOE to "galgame-nextmoe", GalSource.YMGAL to "galgame-ymgal",
    GalSource.TWO_D_FAN to "galgame-2dfan",
)

private fun <T> List<T>.verified(matches: (T) -> Boolean): List<T> {
    val valid = filter(matches)
    check(isEmpty() || valid.isNotEmpty()) { "目录条目无法解析" }
    return valid
}

/** Called only on explicit submission or retry, on the IO dispatcher. */
internal suspend fun onlineProviders(
    kind: TodayKind, context: PlatformContext, model: MangaViewModel, query: String,
): List<OnlineProvider> = when (kind) {
    TodayKind.MANGA -> onlineComicSources.filter { model.canSearchComic(it) }.map { id ->
        val label = sourceDisplayName(id)
        OnlineProvider(id, label, allowed = { model.canSearchComic(id) }) { retry ->
            val page = model.repository.searchSource(id, query, page = 0, forceRefresh = retry, adult = false)
            val sources = model.bodySources.entries.value.filter { it.source.id == id }
            OnlineAnswer(page.items.verified { it.sourceId == id && it.todayVisible(sources, emptyList()) }
                .map { OnlineWork.Comic(it, label) })
        }
    }
    TodayKind.ANIME -> listOf(
        OnlineProvider(BANGUMI_PROVIDER, "Bangumi", DownloadCategory.ANIME) { retry ->
            val metadata = AnimeMetadataRepository(context)
            val generation = metadata.cacheGeneration
            val page = metadata.browse(query = query, page = 1, forceRefresh = retry)
            check(generation == metadata.cacheGeneration)
            if (page.accessDenied) OnlineAnswer(problem = "请确认来源访问权限后重新搜索", accessDenied = true)
            else if (page.retryAt != null) OnlineAnswer(problem = "来源暂时限制查询", retryAt = page.retryAt)
            else if (!page.error.isNullOrBlank()) OnlineAnswer(problem = "暂时无法读取番剧目录")
            else OnlineAnswer(page.items.verified {
                it.canonicalBangumiId() != null && (it.title.isNotBlank() || it.originalTitle.isNotBlank())
            }.map { OnlineWork.Show(it, "Bangumi") })
        },
        // This secondary directory may verify individual records. Query only on a direct tap.
        OnlineProvider(DOUBAN_PROVIDER, "豆瓣", DownloadCategory.ANIME, manual = true, timeoutMillis = 23_000L) { retry ->
            val page = searchPublicDouban(context, query, retry)
            OnlineAnswer(page.items.verified {
                it.canonicalDoubanId() != null && (it.title.isNotBlank() || it.originalTitle.isNotBlank())
            }.map { OnlineWork.Show(it, "豆瓣") }, page.error, retryAt = page.retryAt, accessDenied = page.accessDenied)
        },
    )
    TodayKind.NOVEL -> if (platformKind == PlatformKind.IOS) emptyList() else {
        val services = model.services.novels
        val sources = services.online.filter { it.canSearch }.associateBy { it.id }
        onlineNovelSources.mapNotNull { sources[it] }.map { source ->
            OnlineProvider(novelRouteId(source.id), source.label) {
                OnlineAnswer(source.search(query, page = 0).books.verified {
                    it.sourceId == source.id && services.canOpenOnlineBook(it)
                }.map { OnlineWork.Book(it, source.label) })
            }
        }
    }
    TodayKind.GAME -> if (!galPlatformAvailable) emptyList() else {
        val hidden = context.hiddenGameSources()
        val library = model.galLibrary.value
        withContext(Dispatchers.Main) { library.load() }
        val rows = checkNotNull(library.items)
        val privateRows = rows.filter { it.hidden }
        onlineGameSources.filter { it.name !in hidden && it.queryHint(query) == null }.map { source ->
            OnlineProvider(gameRoutes.getValue(source), source.title, allowed = {
                val current = library.items
                (current === rows || current?.filter { it.hidden } == privateRows) &&
                    source.name !in context.hiddenGameSources()
            }) { retry ->
                check(source.name !in context.hiddenGameSources())
                val page = browseGalSource(context, source, query, refresh = retry)
                check(source.name !in context.hiddenGameSources())
                when {
                    page.accessDenied || page.needsAuthorization -> OnlineAnswer(
                        problem = "请在游戏区确认来源访问权限后重新搜索", accessDenied = true, retryAt = page.retryAt)
                    page.retryAt != null -> OnlineAnswer(problem = "来源要求稍后查询", retryAt = page.retryAt)
                    page.deferred -> OnlineAnswer(problem = "查询已暂停，请在联网后重试")
                    page.connectionIssue -> OnlineAnswer(problem = "连接失败，请检查来源线路")
                    page.error != null || page.hint != null -> OnlineAnswer(problem = "暂时无法读取游戏目录")
                    else -> OnlineAnswer(page.games.filter { it.source == source && it.onlineVisible(privateRows, hidden) }
                        .map { OnlineWork.Game(it, source.title) })
                }
            }
        }
    }
}
