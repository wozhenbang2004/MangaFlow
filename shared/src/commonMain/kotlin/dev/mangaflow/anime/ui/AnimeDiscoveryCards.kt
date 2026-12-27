package dev.mangaflow.anime.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.anime.*
import dev.mangaflow.anime.sources.ANILIST_PROVIDER
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.anime.sources.DOUBAN_PROVIDER
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.catalogueRowFeedback
import dev.mangaflow.ui.DesktopContextMenuArea
import dev.mangaflow.ui.DesktopMenuAction
import dev.mangaflow.ui.detailMetricScore
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.mangaFontFamily
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.typography.MangaFontScene
import kotlinx.coroutines.flow.collect
import kotlin.math.roundToInt

/** Each card observes only its own visibility. Entering a new row shouldn't invalidate
 * the metadata, menus and ratings of every row that's already on screen. */
@Stable
internal class AnimeArtworkViewport(val active: Boolean, private val visibleKeys: State<Set<Any>>) {
    @Composable
    fun shows(key: Any): Boolean {
        val visible = remember(this, key) {
            derivedStateOf(structuralEqualityPolicy<Boolean>()) { key in visibleKeys.value }
        }
        return visible.value
    }
}

@Composable
internal fun rememberDiscoveryArtwork(active: Boolean, grid: LazyGridState): AnimeArtworkViewport {
    val foreground = active && LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    return remember(grid, foreground) {
        AnimeArtworkViewport(foreground, derivedStateOf(structuralEqualityPolicy<Set<Any>>()) {
            if (!foreground) emptySet() else with(grid.layoutInfo) {
                visibleItemsInfo.mapNotNullTo(mutableSetOf()) {
                    if (it.offset.y < viewportEndOffset && it.offset.y + it.size.height > viewportStartOffset) it.key else null
                }
            }
        })
    }
}

@Composable
internal fun rememberDiscoveryArtwork(active: Boolean, list: LazyListState): AnimeArtworkViewport {
    val foreground = active && LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    return remember(list, foreground) {
        AnimeArtworkViewport(foreground, derivedStateOf(structuralEqualityPolicy<Set<Any>>()) {
            if (!foreground) emptySet() else with(list.layoutInfo) {
                visibleItemsInfo.mapNotNullTo(mutableSetOf()) {
                    if (it.offset < viewportEndOffset && it.offset + it.size > viewportStartOffset) it.key else null
                }
            }
        })
    }
}

/** Root-retained positions belong to the visible feed, never to an unrelated search request. */
internal class AnimeDiscoveryScrolls(private val memory: AnimeCatalogueMemory) {
    private val grids = linkedMapOf<Pair<String, AnimeDiscoveryQuery?>, LazyGridState>()
    var featuredKey: String?
        get() = memory.featuredKey
        set(value) { memory.featuredKey = value }
    val visited get() = memory.visited
    // A nested detail-to-tag visit may open another work before the first grid returns.
    val returnTargets = mutableMapOf<LazyGridState, AnimeDiscoveryReturn>()
    // Both private shelves share the workspace's back/leave guard. No pick, topic or batch
    // is saved across visits. A detail round trip within this visit retains the selection.
    private var privateEpoch by mutableStateOf<Long?>(null)
    var picks by mutableStateOf<AnimePickVisit?>(null)
        private set
    var watchSubset by mutableStateOf(AnimeWatchSubset.ALL)
    var watchingEpoch: Long?
        get() = privateEpoch
        set(value) {
            picks?.let { returnTargets.remove(it.grid) }
            picks = null
            watchSubset = AnimeWatchSubset.ALL
            privateEpoch = value
        }
    fun selectShelf(shelf: AnimeHomeShelf, epoch: Long) {
        watchingEpoch = epoch.takeUnless { shelf == AnimeHomeShelf.PUBLIC }
        if (shelf == AnimeHomeShelf.PICKS) picks = AnimePickVisit()
        if (shelf == AnimeHomeShelf.WATCH) watchHistory.requestScrollToItem(0)
    }
    fun shelf(epoch: Long): AnimeHomeShelf = when {
        privateEpoch != epoch -> AnimeHomeShelf.PUBLIC
        picks != null -> AnimeHomeShelf.PICKS
        else -> AnimeHomeShelf.WATCH
    }
    val watchHistory = LazyGridState()
    fun grid(key: String, query: AnimeDiscoveryQuery? = null): LazyGridState {
        val identity = key to query
        val state = grids.remove(identity) ?: memory.positions.remove(identity)?.let { saved ->
            LazyGridState(saved.index, saved.offset).also { restored ->
                saved.target?.let { returnTargets[restored] = it }
            }
        } ?: LazyGridState()
        grids[identity] = state
        while (grids.size > 48) grids.remove(grids.keys.first())?.let { returnTargets.remove(it) }
        while (grids.size + memory.positions.size > 48) memory.positions.remove(memory.positions.keys.first())
        return state
    }

    fun retainPositions() {
        grids.forEach { (key, grid) ->
            memory.positions[key] = AnimeCataloguePosition(grid.firstVisibleItemIndex,
                grid.firstVisibleItemScrollOffset, returnTargets[grid])
        }
        while (memory.positions.size > 48) memory.positions.remove(memory.positions.keys.first())
    }
}

internal fun animePreferredColumns(width: Dp, preferred: Int?): Int = when {
    preferred != null && preferred > 0 -> preferred
    platformKind == PlatformKind.DESKTOP -> 0
    width >= 600.dp -> 4
    else -> 3
}

@Composable
internal fun animeDiscoveryColumns(width: Dp, preferred: Int?): Int {
    val columns = animePreferredColumns(width, preferred)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val desktop = platformKind == PlatformKind.DESKTOP
    val gap = animeDiscoveryGap(columns)
    val side = MangaLayout.sidePadding(width)
    val minimum = when {
        desktop -> 156.dp
        // Use the ordinary manga four-column poster minimum for the explicit choice.
        // The automatic tablet layout and the default three-column sizing stay unchanged.
        preferred == 4 -> 68.dp
        columns >= 4 -> 86.dp
        else -> 90.dp
    }
    return when {
        columns == 1 -> 1
        desktop && columns == 0 -> MangaLayout.automaticDesktopColumns(width, fontScale, gap, side)
        else -> MangaLayout.columns(width, columns, minimum * fontScale, gap, side)
    }
}

internal fun animeDiscoveryGap(columns: Int): Dp = when {
    platformKind == PlatformKind.DESKTOP -> 12.dp
    columns >= 4 -> 8.dp
    else -> 10.dp
}

@Composable
internal fun animeDiscoveryInset(width: Dp, preference: Int?, columns: Int): Dp {
    val side = MangaLayout.sidePadding(width)
    val preferred = animePreferredColumns(width, preference)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val contentWidth = when {
        columns == 1 -> MangaLayout.ListWidth
        platformKind == PlatformKind.DESKTOP && preferred > 1 ->
            240.dp * scale * columns + animeDiscoveryGap(columns) * (columns - 1) + side * 2
        else -> width
    }
    return side + ((width - contentWidth) / 2f).coerceAtLeast(0.dp)
}

/** Adapts the ordinary manga desktop pager's one-request-per-result-range guard. */
@Composable
internal fun AnimeBrowsePagination(key: Any, refreshKey: Any?, itemCount: Int, enabled: Boolean,
    nearEnd: () -> Boolean, onMore: () -> Unit) {
    val latestCount by rememberUpdatedState(itemCount)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestNearEnd by rememberUpdatedState(nearEnd)
    val latestMore by rememberUpdatedState(onMore)
    LaunchedEffect(key, refreshKey) {
        var requestedCount = -1
        snapshotFlow { (latestEnabled && latestCount > 0 && latestNearEnd()) to latestCount }
            .collect { (eligible, count) ->
                if (eligible && count > requestedCount) {
                    requestedCount = count
                    latestMore()
                }
            }
    }
}

internal fun animeDiscoveryProviderLabel(provider: AnimeDiscoveryProvider): String = when (provider) {
    AnimeDiscoveryProvider.DOUBAN -> "豆瓣"
    AnimeDiscoveryProvider.BANGUMI -> "Bangumi"
    AnimeDiscoveryProvider.ANILIST -> "AniList"
}

internal fun animeDiscoverySourceId(provider: AnimeDiscoveryProvider): String = when (provider) {
    AnimeDiscoveryProvider.DOUBAN -> DOUBAN_PROVIDER
    AnimeDiscoveryProvider.BANGUMI -> BANGUMI_PROVIDER
    AnimeDiscoveryProvider.ANILIST -> ANILIST_PROVIDER
}

internal fun animeDiscoveryOrderLabel(order: AnimeDiscoveryOrder): String = when (order) {
    AnimeDiscoveryOrder.RANK -> "评分榜"
    AnimeDiscoveryOrder.POPULARITY -> "人气"
    AnimeDiscoveryOrder.SCORE -> "评分"
    AnimeDiscoveryOrder.TRENDING -> "趋势"
    AnimeDiscoveryOrder.NEWEST -> "最新"
}

internal fun animeDiscoveryCaption(query: AnimeDiscoveryQuery): String = when {
    query.calendar -> "Bangumi 放送日历"
    query.order == AnimeDiscoveryOrder.RANK -> "Bangumi 评分榜"
    query.order == AnimeDiscoveryOrder.TRENDING -> "AniList 趋势"
    animeDiscoveryPeerQuery(query) != null -> "各站" + animeDiscoveryOrderLabel(query.order)
    else -> animeDiscoveryOrderLabel(query.order) + " · " + animeDiscoveryProviderLabel(query.provider)
}

internal fun animeSeasonLabel(season: AnimeSeason): String = when (season) {
    AnimeSeason.WINTER -> "冬季"
    AnimeSeason.SPRING -> "春季"
    AnimeSeason.SUMMER -> "夏季"
    AnimeSeason.FALL -> "秋季"
}

internal fun animeCompactCount(value: Long): String = when {
    value >= 100_000_000 -> animeDecimal(value / 100_000_000.0) + "亿"
    value >= 10_000 -> animeDecimal(value / 10_000.0) + "万"
    else -> value.toString()
}

private fun animeDecimal(value: Double): String {
    val tenths = (value * 10).roundToInt()
    return if (tenths % 10 == 0) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
}

internal fun animeDiscoveryMetric(item: AnimeDiscoveryItem, query: AnimeDiscoveryQuery, ranking: Boolean = false): String? = when {
    !ranking && (query.calendar || query.season != null) && item.nextAiringAt != null && item.nextAiringAt > 0L -> {
        val episode = item.nextEpisode?.takeIf { it > 0 }?.let { "第 ${it} 集 · " }.orEmpty()
        episode + formatInstantMillis(item.nextAiringAt, "M月d日 HH:mm") + " 计划放送"
    }
    query.calendar -> null
    query.order == AnimeDiscoveryOrder.POPULARITY -> item.popularity?.let {
        val source = item.discoveryProvider?.takeIf { query.combined }?.let(::animeDiscoveryProviderLabel)
        listOfNotNull(source, "人气 " + animeCompactCount(it)).joinToString(" ")
    }
    query.order == AnimeDiscoveryOrder.TRENDING -> item.trending?.let { "趋势 " + animeCompactCount(it) }
    query.order == AnimeDiscoveryOrder.RANK -> item.rank?.takeIf { it > 0 }?.let { "评分榜 #$it" }
    else -> null
}

/** Cards use their catalogued value; the rating sheet resolves other providers when opened. */
@Composable
internal fun AnimeDiscoveryCard(item: AnimeDiscoveryItem, query: AnimeDiscoveryQuery,
    modifier: Modifier = Modifier, list: Boolean = false, showPoster: Boolean = true, ranking: Boolean = false,
    onScores: ((AnimeDiscoveryItem) -> Unit)? = null,
    workActions: AnimeWorkActions? = null,
    active: Boolean = true, progress: AnimeWatchProgress? = null, fitsSecondFact: Boolean = true,
    pickReason: String? = null, loadArtwork: Boolean = true,
    onOpen: () -> Unit) {
    val provider = item.discoveryProvider ?: query.provider
    val seeds = remember(item, provider) { animeDiscoverySourceScores(item, provider) }
    val scores = observedAnimeRatingSnapshot(item.subject, seeds,
        enabled = active && loadArtwork && list && onScores != null && pickReason == null).scores
    val primaryScore = scores.firstOrNull { it.provider == provider } ?: scores.firstOrNull()
    val schedule = if (ranking && query.order == AnimeDiscoveryOrder.SCORE)
        primaryScore?.takeIf { it.provider == query.provider }?.ratingCount?.takeIf { it > 0 }
            ?.let { "${animeCompactCount(it.toLong())} 人评分" }
    else animeDiscoveryMetric(item, query, ranking)
    val length = "电影".takeIf { item.format == AnimeDiscoveryFormat.MOVIE }
        ?: item.episodeCount?.takeIf { it > 0 }?.let { "${it} 集" }
    val rank = item.rank?.takeIf { it > 0 && (list || showPoster) && query.order == AnimeDiscoveryOrder.RANK }
    val caption = pickReason ?: when {
        query.calendar -> schedule ?: length.orEmpty()
        !ranking && query.season != null && schedule != null -> schedule
        rank != null -> listOfNotNull(item.year?.toString(), length).joinToString(" · ")
        else -> listOfNotNull(schedule, item.year?.toString(), length).take(2).joinToString(" · ")
    }
    val rated = remember(item, scores) { if (item.sourceScores == scores) item else item.copy(sourceScores = scores) }
    val showScores = onScores?.let { open -> { open(rated) } }
    val sourceBadge: (@Composable () -> Unit)? = if (provider != AnimeDiscoveryProvider.DOUBAN && scores.isEmpty() && (showScores != null || !active)) {
        {
            val sources = remember(rated, provider) {
                animeDiscoverySourceProviders(rated, provider).map {
                    animeDiscoverySourceId(it) to animeDiscoveryProviderLabel(it)
                }
            }
            AnimeSourceBadge(sources, compact = true, enabled = active && showScores != null) { showScores?.invoke() }
        }
    } else null
    val posters = remember(item, provider) { item.posterChoices(provider) }
    val compactFacts = pickReason == null && !ranking && !list && platformKind != PlatformKind.DESKTOP && primaryScore != null &&
        schedule == null && !query.calendar && query.season == null
    val gridCaption = when {
        !compactFacts -> caption
        fitsSecondFact -> item.year?.takeIf { it > 0 }?.toString() ?: length.orEmpty()
        else -> ""
    }
    AnimeCompactCoverCard(item.key, item.title, posters, gridCaption, active = active, loadArtwork = loadArtwork,
        compactFacts = compactFacts, progress = progress,
        ratings = primaryScore?.let { score -> {
            if (list) AnimeRatingBadges(item.key, scores, Modifier.fillMaxWidth(), onExpand = showScores)
            else AnimeDiscoveryPrimaryScore(score, onScores = showScores)
        } },
        captionBadge = sourceBadge,
        description = listOfNotNull(rank?.let { "评分榜第 ${it} 名" }, item.title, caption.takeIf(String::isNotBlank)).joinToString("，"),
        rank = rank,
        modifier = modifier, list = list, showPoster = showPoster,
        captionLines = if (pickReason != null || schedule != null && (query.calendar || query.season != null)) 2 else 1,
        onManage = workActions?.let { actions -> item.subject?.let { subject -> { actions.showSheet(subject) } } },
        desktopActions = item.subject?.let { workActions?.desktopMenu(it, onOpen) }.orEmpty(), onOpen = onOpen)
}

@Composable
internal fun AnimeDiscoveryPrimaryScore(score: AnimeSourceScore,
    foreground: Color = MaterialTheme.colorScheme.onSurfaceVariant, onScores: (() -> Unit)?) {
    val source = animeDiscoveryProviderLabel(score.provider)
    val value = if (score.scale == 10) detailMetricScore(score.rating) else animeDiscoveryScoreText(score)
    Row(Modifier.then(if (onScores != null) Modifier.clickable(role = Role.Button,
        onClickLabel = "查看全部来源评分", onClick = onScores) else Modifier)
        .sizeIn(minWidth = 44.dp, minHeight = 36.dp)
        .semantics(mergeDescendants = true) {
            contentDescription = "$source 评分 " + animeDiscoveryScoreText(score)
        }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        AnimeSourceMark(animeDiscoveryScoreSourceId(score.provider), source,
            Modifier.clearAndSetSemantics { }, size = 13.dp, ink = foreground)
        Text(value, Modifier.clearAndSetSemantics { }, color = foreground, style = mangaMetricValueStyle(),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal fun animeDiscoverySourceScores(item: AnimeDiscoveryItem, provider: AnimeDiscoveryProvider): List<AnimeSourceScore> =
    item.sourceScores.ifEmpty {
        item.rating?.let { listOf(AnimeSourceScore(provider, it, item.ratingScale)) }.orEmpty()
    }.filter { it.rating.isFinite() && it.rating > 0 && it.rating <= it.scale }.distinctBy { it.provider }

internal fun animeDiscoverySourceProviders(item: AnimeDiscoveryItem, fallback: AnimeDiscoveryProvider? = null): List<AnimeDiscoveryProvider> =
    (listOfNotNull(item.discoveryProvider ?: fallback, item.coverProvider,
        AnimeDiscoveryProvider.ANILIST.takeIf { item.reference?.sourceId == ANILIST_PROVIDER },
        AnimeDiscoveryProvider.DOUBAN.takeIf { item.reference?.sourceId in setOf(DOUBAN_PROVIDER, "anime-lanerc-douban") }) +
        item.sourceScores.map { it.provider }).distinct()

@Composable
internal fun AnimeSourceDiscoveryCard(title: AnimeSourceTitle, modifier: Modifier = Modifier,
    list: Boolean = false, sourceLabel: String? = null,
    cardKey: String = title.sourceId + ":" + title.id, onSources: (() -> Unit)? = null,
    loadArtwork: Boolean = true, onOpen: () -> Unit) {
    val metadata = listOfNotNull(title.year?.toString(), title.ratingText.takeIf(String::isNotBlank),
        title.episodeCount?.takeIf { it > 0 }?.let { "$it 集" }).take(2).joinToString(" · ")
    val update = title.updateText.takeIf(String::isNotBlank)
    val extra = metadata.takeIf { it.isNotBlank() && (list || update == null) }
    val caption = listOfNotNull(sourceLabel?.takeIf { onSources == null }, update, extra).joinToString(" · ")
    val sourceBadge: (@Composable () -> Unit)? = onSources?.let { open ->
        { AnimeSourceBadge(listOf(title.sourceId to (sourceLabel ?: animeSourceName(title.sourceId))),
            compact = true, onClick = open) }
    }
    val posters = remember(title.coverUrl, title.sourceId) {
        buildList<AnimeCover> { addCover(title.coverUrl, title.sourceId) }
    }
    AnimeCompactCoverCard(cardKey, title.title, posters, caption, loadArtwork = loadArtwork,
        ratings = null, captionBadge = sourceBadge,
        description = listOfNotNull(title.title, sourceLabel, update?.let { "来源标注：$it" },
            metadata.takeIf(String::isNotBlank)).joinToString("，"),
        modifier = modifier, list = list, onOpen = onOpen)
}

@Composable
internal fun AnimeSourceGroupDiscoveryCard(group: AnimeSearchGroup, sources: List<Pair<String, String>>,
    modifier: Modifier = Modifier, list: Boolean = false, onSources: () -> Unit, onOpen: () -> Unit) {
    val title = group.sources.firstOrNull() ?: return
    if (group.sources.all { it.sourceId == title.sourceId }) {
        AnimeSourceDiscoveryCard(title, modifier = modifier, list = list, sourceLabel = sources.firstOrNull()?.second,
            cardKey = group.key, onSources = onSources, onOpen = onOpen)
    } else {
        val posters = remember(group.sources) {
            buildList<AnimeCover> {
                for (source in group.sources) {
                    if (size >= 3) break
                    addCover(source.coverUrl, source.sourceId)
                }
            }
        }
        AnimeCompactCoverCard(group.key, title.title, posters, "",
            ratings = null, captionBadge = { AnimeSourceBadge(sources, compact = true, onClick = onSources) },
            description = title.title, modifier = modifier,
            list = list, onOpen = onOpen)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AnimeCompactCoverCard(key: String, title: String, posters: List<AnimeCover>, caption: String,
    ratings: (@Composable () -> Unit)?, description: String, modifier: Modifier,
    list: Boolean, captionBadge: (@Composable () -> Unit)? = null, showPoster: Boolean = true,
    captionLines: Int = 1, rank: Int? = null, onManage: (() -> Unit)? = null,
    active: Boolean = true, compactFacts: Boolean = false, progress: AnimeWatchProgress? = null,
    loadArtwork: Boolean = true,
    desktopActions: List<DesktopMenuAction> = emptyList(), onOpen: () -> Unit) {
    val interaction = remember(key) { MutableInteractionSource() }
    val location = remember(progress) {
        progress?.let { saved ->
            val number = saved.episodeNumber?.takeIf { it.isFinite() && it > 0 && saved.episodeKind == AnimeEpisodeKind.MAIN }
            val episode = number?.let { "第 ${animeEpisodeNumber(it)} 集" } ?: saved.episodeTitle.takeIf(String::isNotBlank)
            listOfNotNull("看至 ${animeTime(saved.positionMs)}", episode).joinToString(" · ")
        }
    }
    val target = if (platformKind == PlatformKind.DESKTOP) modifier else modifier.catalogueRowFeedback(interaction)
    val click = target.motionPress(interaction, enabled = active, pressedScale = .98f)
        .combinedClickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "查看$title", onLongClickLabel = "番剧操作".takeIf { onManage != null },
            onLongClick = onManage, onClick = onOpen)
        .semantics(mergeDescendants = true) {
            contentDescription = if (location != null) "$description，$location" else description
        }
    val progressLine: @Composable () -> Unit = {
        if (location != null) Row(Modifier.fillMaxWidth().clearAndSetSemantics { },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (animeWatchFraction(progress) != null) AnimeWatchProgressMark(progress, completed = false, size = 13.dp)
            Text(location, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.primary, maxLines = if (list) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
    }
    DesktopContextMenuArea(desktopActions) {
    if (list) {
        Row(click.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (rank != null) Text(rank.toString(), Modifier.widthIn(min = 25.dp).clearAndSetSemantics { },
                style = mangaMetricValueStyle(16.sp, 21.sp), color = MaterialTheme.colorScheme.primary,
                maxLines = 1)
            if (showPoster) AnimePoster(posters, title, Modifier.width(58.dp).height(84.dp), loadArtwork = loadArtwork)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, Modifier.clearAndSetSemantics { }, style = animeWorkTitleStyle(), maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                progressLine()
                ratings?.invoke()
                AnimeCompactCardCaption(caption, captionBadge, captionLines)
            }
        }
    } else {
        val desktop = platformKind == PlatformKind.DESKTOP
        Column(click) {
            if (showPoster) Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                AnimePoster(posters, title, Modifier.matchParentSize(), credit = caption, retry = active, loadArtwork = loadArtwork)
                // A provider's actual place in the chart stays with the artwork, even after filtering.
                if (rank != null) {
                    val colors = MaterialTheme.colorScheme
                    val leading = rank <= 3
                    Text(rank.toString(), Modifier.align(Alignment.TopStart).padding(6.dp).clearAndSetSemantics { }
                        .background(if (leading) colors.primary else colors.surface, RoundedCornerShape(7.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                        color = if (leading) colors.onPrimary else colors.onSurface,
                        style = mangaMetricValueStyle(14.sp, 18.sp), maxLines = 1)
                }
            }
            Text(title, Modifier.padding(top = 9.dp, start = 1.dp, end = 1.dp).clearAndSetSemantics { },
                fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = if (desktop) 16.sp else 15.sp,
                    lineHeight = if (desktop) 22.sp else 20.sp,
                    lineBreak = LineBreak.Heading), fontWeight = FontWeight.Medium,
                maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
            progressLine()
            if (compactFacts && ratings != null && caption.isNotBlank()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 1.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ratings()
                    Text(caption, Modifier.weight(1f).clearAndSetSemantics { }, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else if (desktop && ratings != null && caption.isNotBlank() && captionBadge == null) {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 1.dp)) {
                    if (maxWidth >= 152.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.weight(1f)) { AnimeCompactCardCaption(caption, null, captionLines) }
                            ratings()
                        }
                    } else Column {
                        AnimeCompactCardCaption(caption, null, captionLines)
                        ratings()
                    }
                }
            } else {
                if (ratings != null) Box(Modifier.fillMaxWidth().padding(horizontal = 1.dp)) { ratings() }
                if (caption.isNotBlank() || captionBadge != null)
                    Box(Modifier.fillMaxWidth().padding(top = 3.dp, start = 1.dp, end = 1.dp)) {
                        AnimeCompactCardCaption(caption, captionBadge, captionLines)
                    }
            }
        }
        }
    }
}

@Composable
private fun AnimeCompactCardCaption(caption: String, badge: (@Composable () -> Unit)?, lines: Int) {
    if (caption.isBlank() && badge == null) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (caption.isNotBlank()) Text(caption, Modifier.clearAndSetSemantics { },
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = lines, overflow = TextOverflow.Ellipsis)
        badge?.invoke()
    }
}

internal fun animeDiscoveryScoreSourceId(provider: AnimeDiscoveryProvider): String = when (provider) {
    AnimeDiscoveryProvider.DOUBAN -> "douban"
    AnimeDiscoveryProvider.BANGUMI -> "bangumi"
    AnimeDiscoveryProvider.ANILIST -> "anilist"
}

internal fun animeDiscoveryScoreText(score: AnimeSourceScore): String =
    "${detailMetricScore(score.rating)}/${score.scale}"
