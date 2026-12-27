package dev.mangaflow.anime

enum class AnimeDiscoveryTab { HOME, SEASON, CALENDAR, RANKING, GENRES, SOURCES }
enum class AnimeDiscoveryProvider { BANGUMI, ANILIST, DOUBAN }
enum class AnimeDiscoveryOrder { RANK, POPULARITY, SCORE, TRENDING, NEWEST }
enum class AnimeDiscoveryFormat { SERIES, MOVIE, SPECIAL, SHORT }
enum class AnimeSeason(val startMonth: Int) { WINTER(1), SPRING(4), SUMMER(7), FALL(10) }

/** In-process public catalogue positions only. Never retain UI owners, private shelves,
 * network tickets, keyboard requesters or a platform scroll state in the application. */
internal class AnimeDiscoveryReturn(val itemKey: String, val keyboard: Boolean, val offset: Int = 0)
internal class AnimeCataloguePosition(val index: Int, val offset: Int, val target: AnimeDiscoveryReturn?)
internal class AnimeCatalogueMemory {
    val positions = linkedMapOf<Pair<String, AnimeDiscoveryQuery?>, AnimeCataloguePosition>()
    val visited = mutableSetOf<String>()
    var featuredKey: String? = null
}

internal fun animeDiscoveryOrders(provider: AnimeDiscoveryProvider): List<AnimeDiscoveryOrder> = when (provider) {
    AnimeDiscoveryProvider.DOUBAN -> listOf(AnimeDiscoveryOrder.POPULARITY, AnimeDiscoveryOrder.SCORE, AnimeDiscoveryOrder.NEWEST)
    AnimeDiscoveryProvider.BANGUMI -> listOf(AnimeDiscoveryOrder.RANK, AnimeDiscoveryOrder.POPULARITY, AnimeDiscoveryOrder.SCORE)
    AnimeDiscoveryProvider.ANILIST -> listOf(AnimeDiscoveryOrder.TRENDING, AnimeDiscoveryOrder.POPULARITY, AnimeDiscoveryOrder.SCORE)
}

/** The same request describes both the visible controls and the actual remote query. */
data class AnimeDiscoveryQuery(
    val provider: AnimeDiscoveryProvider = AnimeDiscoveryProvider.BANGUMI,
    val order: AnimeDiscoveryOrder = AnimeDiscoveryOrder.POPULARITY,
    val year: Int? = null,
    val season: AnimeSeason? = null,
    val tag: String = "",
    val calendar: Boolean = false,
    val weekday: Int? = null,
    val combined: Boolean = false,
    val region: String = "",
    val format: AnimeDiscoveryFormat? = null,
    val tags: List<String> = emptyList(),
)

internal val AnimeDiscoveryQuery.selectedTags: List<String>
    get() = (listOf(tag) + tags).map(String::trim).filter(String::isNotEmpty).distinct()

internal fun AnimeDiscoveryQuery.withTags(values: List<String>): AnimeDiscoveryQuery =
    copy(tag = "", tags = values.map(String::trim).filter(String::isNotEmpty).distinct())

internal data class AnimeDiscoveryTag(
    val key: String,
    val name: String,
    val count: Int? = null,
    val aliases: List<String> = emptyList(),
)

internal data class AnimeTagDirectoryPage(
    val tags: List<AnimeDiscoveryTag>,
    val nextOffset: Int?,
    val total: Int,
)

internal val animeDoubanGenreLabels = listOf(
    "热血", "校园", "恋爱", "搞笑", "治愈", "科幻", "奇幻",
    "冒险", "悬疑", "推理", "日常", "运动", "机战", "催泪",
)

internal fun defaultAnimeRankingQuery(provider: AnimeDiscoveryProvider): AnimeDiscoveryQuery =
    AnimeDiscoveryQuery(provider = provider, order = animeDiscoveryOrders(provider).first())

data class AnimeSourceScore(val provider: AnimeDiscoveryProvider, val rating: Double, val scale: Int,
    val ratingCount: Int? = null)

data class AnimeScoreCheck(val loading: Boolean = false, val error: String? = null, val message: String? = null)

/** A foreign discovery reference is never promoted to a canonical Bangumi identity by its title. */
data class AnimeDiscoveryItem(
    val key: String,
    val title: String,
    val coverUrl: String = "",
    val year: Int? = null,
    val episodeCount: Int? = null,
    val rating: Double? = null,
    val ratingScale: Int = 10,
    val rank: Int? = null,
    val popularity: Long? = null,
    val trending: Long? = null,
    val airWeekday: Int? = null,
    val nextEpisode: Int? = null,
    val nextAiringAt: Long? = null,
    val subject: AnimeSubject? = null,
    val reference: AnimeSourceTitle? = null,
    val aliases: List<String> = emptyList(),
    val format: AnimeDiscoveryFormat? = null,
    val sourceScores: List<AnimeSourceScore> = emptyList(),
    val coverProvider: AnimeDiscoveryProvider? = null,
)

data class AnimeDiscoveryPage(
    val items: List<AnimeDiscoveryItem>,
    val page: Int,
    val hasMore: Boolean,
    val fetchedAt: Long,
)

data class AnimeDiscoveryFeed(
    val query: AnimeDiscoveryQuery,
    val items: List<AnimeDiscoveryItem> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val moreError: String? = null,
    val fetchedAt: Long? = null,
    val sourceErrors: Map<AnimeDiscoveryProvider, String> = emptyMap(),
    /** True only while a visible source has a live recovery timer. */
    val retryScheduled: Boolean = false,
    /** Current scheduled/running automatic attempt (1–3), otherwise zero. */
    val retryAttempt: Int = 0,
    /** In-process monotonic deadline for a server-directed delay, not the local retry budget. */
    val retryNotBeforeMillis: Long? = null,
    val failureStatus: Int? = null,
    /** Only a single failed, read-only transport operation may offer opt-in reconnect. */
    val reconnectRequest: Long? = null,
)

fun animeDiscoveryFeedKey(tab: AnimeDiscoveryTab): String = "browse:" + tab.name
