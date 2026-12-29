package dev.mangaflow.anime.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.*
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.*
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays
import dev.mangaflow.ui.platform.plusDays
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Instant

private const val FEATURED_PREVIEW = 4

/** Only an explicit jump to today overrides the saved day and its previous return target. */
internal fun AnimeDiscoveryScrolls.openToday(controller: AnimeController) {
    val calendar = AnimeDiscoveryTab.CALENDAR
    val key = animeDiscoveryFeedKey(calendar)
    val query = (controller.state.value.discoveryFeeds[key]?.query ?: AnimeDiscoveryQuery(calendar = true))
        .copy(weekday = localToday().dayOfWeek.isoDayNumber)
    val target = grid(key, query)
    returnTargets.remove(target)
    target.requestScrollToItem(0)
    controller.configureDiscovery(calendar, query)
}

@Composable
internal fun AnimeDiscovery(state: AnimeScreenState, controller: AnimeController, backdrop: HazeState,
    scrolls: AnimeDiscoveryScrolls, onOpenItem: (AnimeDiscoveryItem) -> Unit,
    workActions: AnimeWorkActions, active: Boolean, personalized: Boolean,
    onResume: (AnimeLibraryEntry) -> Unit, onOpenHistory: () -> Unit, onOpenFollowed: () -> Unit,
    onEpisodeHistory: (AnimeLibraryEntry) -> Unit,
    contentBottomPadding: Dp, contentTopPadding: Dp,
    onOpenSchedule: (() -> Unit)? = null, onOpenRanking: (() -> Unit)? = null) {
    val ratings = LocalAnimeRatings.current
    val browseActive = active
    fun openScores(item: AnimeDiscoveryItem) {
        if (browseActive) ratings.open(item.ratingRequest())
    }
    // Two native feed owners, one visible destination. Changing period must not animate
    // away the same 放送 surface or reset either feed's query-owned scroll position.
    MotionTabContent(state.discoveryTab, Modifier.fillMaxSize(), contentKey = { it.broadcastDestination() },
        order = { it.broadcastDestination().ordinal }) { tab ->
        when (tab) {
            AnimeDiscoveryTab.HOME -> {
                fun visibleShelf(): AnimeHomeShelf = scrolls.shelf(state.libraryRestoreEpoch)
                    .takeUnless { it == AnimeHomeShelf.PICKS && !personalized } ?: AnimeHomeShelf.PUBLIC
                val selected = visibleShelf()
                val homeActive = browseActive && state.discoveryTab == tab
                MotionTabContent(selected, Modifier.fillMaxSize(), contentKey = { it }, order = { it.ordinal },
                    soft = true) shelfContent@ { shelf ->
                    // An outgoing private shelf must not project a new library during a restore.
                    if (shelf != AnimeHomeShelf.PUBLIC && selected != shelf) return@shelfContent
                    val current = homeActive && selected == shelf
                    fun ownsShelf(): Boolean = current && controller.state.value.discoveryTab == tab &&
                        controller.state.value.libraryRestoreEpoch == state.libraryRestoreEpoch &&
                        controller.libraryRestoreEpoch == state.libraryRestoreEpoch && visibleShelf() == shelf
                    val navigation: @Composable (Boolean, Set<String>?) -> Unit = { enabled, followed ->
                        val available by rememberUpdatedState(enabled && current)
                        AnimeHomeShelves(shelf, personalized, enabled && current, onSelect = { choice ->
                            if (available && ownsShelf() && choice != shelf && (choice != AnimeHomeShelf.PICKS || personalized))
                                scrolls.selectShelf(choice, state.libraryRestoreEpoch)
                        }, onOpenFollowed = { if (available && ownsShelf()) onOpenFollowed() },
                            shortcuts = if (onOpenSchedule == null && onOpenRanking == null) null else ({
                                // The action stays in the same slot on each shelf. Only the public
                                // overview can contribute a programme or ranking preview.
                                val calendar = if (followed == null) null else
                                    state.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.CALENDAR)]
                                val ranking = if (followed == null) null else
                                    state.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.RANKING)]
                                AnimeHomeDiscoveryShortcuts(calendar, followed.orEmpty(), ranking, enabled && current,
                                    onOpenSchedule?.let { open -> { if (available && ownsShelf()) open() } },
                                    onOpenRanking?.let { open -> { if (available && ownsShelf()) open() } })
                            }))
                    }
                    if (shelf == AnimeHomeShelf.WATCH) AnimeDiscoveryWatchShelf(state, controller, scrolls, backdrop, current,
                        contentTopPadding, contentBottomPadding, { navigation(it, null) },
                        onChooseSubset = {
                            if (ownsShelf()) {
                                scrolls.watchHistory.requestScrollToItem(0)
                                scrolls.watchSubset = it
                            }
                        },
                        onOpenHistory = { if (ownsShelf()) onOpenHistory() },
                        onEpisodeHistory = { if (ownsShelf()) onEpisodeHistory(it) },
                        onResume = { if (ownsShelf()) onResume(it) })
                    else if (shelf == AnimeHomeShelf.PICKS) {
                        val visit = scrolls.picks ?: return@shelfContent
                        AnimeDiscoveryPicks(state, controller, scrolls, visit, backdrop, current, ::ownsShelf,
                            contentTopPadding, contentBottomPadding, { navigation(it, null) }, onOpenItem, ::openScores, workActions)
                    }
                    else AnimeDiscoveryHome(state, controller, backdrop, scrolls, contentBottomPadding, contentTopPadding,
                        onOpen = onOpenItem, onScores = ::openScores, workActions = workActions,
                        onResume = onResume, navigation = navigation, ownsShelf = ::ownsShelf, active = current)
                }
            }
            AnimeDiscoveryTab.SOURCES -> Unit
            else -> {
                val key = animeDiscoveryFeedKey(tab)
                val feed = state.discoveryFeeds[key]
                val tabActive = browseActive && state.discoveryTab == tab
                val ranking = tab == AnimeDiscoveryTab.RANKING
                var showFilters by remember(tab) { mutableStateOf(false) }
                LaunchedEffect(tabActive) { if (!tabActive) showFilters = false }
                val contentActive = tabActive && !showFilters
                // A release from an outgoing tab, date or provider must not mutate its replacement.
                val liveActive by rememberUpdatedState(tabActive)
                fun ownsCurrentFeed(): Boolean {
                    val current = controller.state.value
                    return liveActive && current.discoveryTab == tab &&
                        current.discoveryFeeds[key]?.query == feed?.query
                }
                fun ownsPage(): Boolean = ownsCurrentFeed() && feed != null &&
                    controller.state.value.discoveryFeeds[key]?.page == feed.page
                fun configure(next: AnimeDiscoveryQuery) {
                    if (ownsCurrentFeed()) controller.configureDiscovery(tab, next)
                }
                fun refresh() {
                    if (ownsCurrentFeed()) controller.refreshDiscovery()
                }
                val broadcast = tab.broadcastDestination() == AnimeDiscoveryTab.CALENDAR
                val today = if (broadcast) animeCalendarToday(tabActive) else null
                val calendarDate = today?.takeIf { tab == AnimeDiscoveryTab.CALENDAR }
                val staleWeek = calendarDate != null && feed != null &&
                    (feed.fetchedAt != null || feed.page > 0 || feed.items.isNotEmpty()) &&
                    feed.fetchedAt?.let { localDateAt(it).animeWeekStart() } != calendarDate.animeWeekStart()
                // The endpoint supplies weekdays, not dates. Never relabel a cached prior
                // week's rows as this week's, including when the screen stays open across midnight.
                if (tabActive && staleWeek && feed != null && !feed.loading) LaunchedEffect(calendarDate, feed.query) {
                    if (ownsCurrentFeed() && controller.state.value.discoveryFeeds[key]?.fetchedAt == feed.fetchedAt)
                        controller.ensureDiscovery()
                }
                val visibleFeed = if (staleWeek && feed != null) feed.copy(items = emptyList(), hasMore = false,
                    error = if (feed.loading) null else feed.error ?: "上次记录不是本周番表，请刷新。") else feed
                // Controls scroll with the works; only workspace navigation stays floating.
                val catalogueHeader: (@Composable (Dp, Boolean) -> Unit)? = if (today != null || feed != null) {
                    { gridWidth, inRail ->
                        val gridActions: @Composable () -> Unit = {
                            AnimeCatalogueGridActions(gridWidth, state.discoveryColumns, backdrop, contentActive,
                                controller::setDiscoveryColumns,
                                onRefresh = ::refresh,
                                loading = feed?.loading == true || feed?.loadingMore == true)
                        }
                        if (today != null) AnimeBroadcastControls(
                            activeTab = tab, today = today,
                            seasonQuery = state.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.SEASON)]?.query,
                            calendarQuery = state.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.CALENDAR)]?.query,
                            active = tabActive, filtersOpen = showFilters,
                            onToday = { if (ownsCurrentFeed() && !showFilters) scrolls.openToday(controller) },
                            onOpenFilters = { if (ownsCurrentFeed()) showFilters = true },
                            onConfigure = { nextTab, query ->
                                val live = controller.state.value
                                // A settling gesture cannot act on a different open feed.
                                val targetKey = animeDiscoveryFeedKey(nextTab)
                                val sameTarget = !useAnimeBroadcastDial || (tabActive &&
                                    live.discoveryFeeds[targetKey]?.query == state.discoveryFeeds[targetKey]?.query)
                                if (sameTarget && !showFilters && live.discoveryTab == tab &&
                                    live.discoveryFeeds[key]?.query == feed?.query) {
                                    controller.configureDiscovery(nextTab, query)
                                }
                            }, gridActions = gridActions, weekdayList = inRail)
                        else if (feed != null) AnimeDiscoveryControls(tab, feed.query, feed.items.size, tabActive, showFilters, inRail,
                            onOpenFilters = { if (ownsCurrentFeed()) showFilters = true },
                            onConfigure = ::configure, gridActions = gridActions)
                    }
                } else null
                val grid: @Composable (Modifier, Dp, Boolean) -> Unit = { modifier, topInset, pinnedControls ->
                    AnimeDiscoveryFeedGrid(key, visibleFeed, state.discoveryColumns, scrolls, contentBottomPadding,
                        partial = rememberDiscoveryHistory(state).partial,
                        modifier = modifier.mangaHazeSource(backdrop).motionInputGate(contentActive), active = contentActive,
                        onOpen = { shown ->
                            if (ownsCurrentFeed()) controller.state.value.discoveryFeeds[key]?.items
                                ?.firstOrNull { it.sameDiscoveryWork(shown) }?.let(onOpenItem)
                        },
                        onScores = { shown ->
                            if (ownsCurrentFeed() && controller.state.value.discoveryFeeds[key]?.items
                                ?.any { it.sameDiscoveryWork(shown) } == true) openScores(shown)
                        },
                        workActions = workActions.forCurrent { subject ->
                            if (!ownsCurrentFeed()) null else controller.state.value.discoveryFeeds[key]?.items
                                ?.firstNotNullOfOrNull { item -> item.subject?.takeIf { it.id == subject.id } }
                        },
                        onRefresh = ::refresh,
                        onRetry = {
                            if (ownsCurrentFeed()) {
                                if (!staleWeek) {
                                    if (controller.state.value.discoveryFeeds[key] === feed) controller.retryDiscovery(key)
                                }
                                else {
                                    val current = controller.state.value
                                    val currentFeed = current.discoveryFeeds[key]
                                    if (current.discoveryTab == tab && currentFeed != null && !currentFeed.loading &&
                                        currentFeed.query == feed?.query && currentFeed.fetchedAt == feed?.fetchedAt) {
                                        controller.refreshDiscovery()
                                    }
                                }
                            }
                        },
                        onReconnect = { id ->
                            if (ownsCurrentFeed() && !showFilters) controller.retryDiscoveryOnReconnect(key, id)
                        },
                        onMore = { if (ownsPage()) controller.loadMoreDiscovery(key) },
                        onPreparePage = { if (ownsPage()) controller.prepareCachedDiscoveryPage(key) },
                        onClearTag = { feed?.let { configure(it.query.withTags(emptyList())) } },
                        onShowFullWeek = { feed?.let { configure(it.query.copy(weekday = null)) } },
                        catalogueHeader = if (pinnedControls || catalogueHeader == null) null else ({ width -> catalogueHeader(width, false) }),
                        contentTopPadding = topInset, calendarDate = calendarDate)
                }
                val providers: @Composable (Dp, Boolean) -> Unit = { inset, inRail ->
                    if (ranking && feed != null)
                        AnimeRankingProviderBar(feed.query.provider, state.discoveryColumns, contentActive, inset, inRail) { provider ->
                            if (provider != feed.query.provider && ownsCurrentFeed()) controller.selectRankingProvider(provider)
                        }
                }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val pinned = platformKind == PlatformKind.DESKTOP && (broadcast || ranking) &&
                        maxWidth >= 924.dp * scale && maxHeight - contentTopPadding >= 348.dp * scale
                    if (pinned && catalogueHeader != null) {
                        val railWidth = (maxWidth * .29f).coerceIn(278.dp * scale, 338.dp * scale)
                        val gridWidth = maxWidth - railWidth - 36.dp
                        Row(Modifier.fillMaxSize().padding(start = 20.dp, top = contentTopPadding + 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            val controlScroll = rememberScrollState()
                            Box(Modifier.width(railWidth).fillMaxHeight()) {
                                Column(Modifier.fillMaxWidth().verticalScroll(controlScroll).padding(end = 8.dp, bottom = 18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    providers(0.dp, true)
                                    catalogueHeader(gridWidth, true)
                                }
                                DesktopVerticalScrollbar(controlScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                            }
                            grid(Modifier.weight(1f).fillMaxHeight(), 0.dp, true)
                        }
                    } else if (ranking && feed != null) Column(Modifier.fillMaxSize()) {
                        providers(contentTopPadding, false)
                        grid(Modifier.fillMaxWidth().weight(1f), 0.dp, false)
                    } else grid(Modifier.fillMaxSize(), contentTopPadding, false)
                }
                // A restored query can scroll off the lazy header as soon as Apply
                // runs. The editor must stay mounted long enough to actually close.
                if (tabActive && showFilters && feed != null) androidx.compose.runtime.key(feed.query.provider.takeIf { ranking }) {
                    AnimeDiscoveryFilterPanel(tab, feed.query, controller, backdrop,
                        rememberedOptions = { controller.rememberedDiscoveryOptions(tab, it) },
                        onDismiss = { showFilters = false }, onConfigure = ::configure)
                }
            }
        }
    }
}

private fun AnimeDiscoveryItem.hasPoster(): Boolean =
    coverUrl.isNotBlank() || !subject?.coverUrl.isNullOrBlank() || !reference?.coverUrl.isNullOrBlank()

internal fun AnimeDiscoveryItem.featuredEntry(reason: String? = null): AnimeFeaturedEntry {
    val provider = discoveryProvider ?: AnimeDiscoveryProvider.DOUBAN
    return AnimeFeaturedEntry(key = "douban:" + key, title = title, posters = posterChoices(provider),
        sourceId = animeDiscoverySourceId(provider),
        caption = listOfNotNull(format?.let(::animeDiscoveryFormatLabel), year?.takeIf { it > 0 }?.toString(),
            episodeCount?.takeIf { it > 0 && (it > 1 || format != AnimeDiscoveryFormat.MOVIE) }
                ?.let { "$it 集" }).joinToString(" · "),
        discoveryItem = copy(sourceScores = animeDiscoverySourceScores(this, provider)), reason = reason)
}

private class DiscoveryHistory(
    val partial: Map<String, AnimeWatchProgress> = emptyMap(),
    val featured: Map<String, AnimeLibraryEntry> = emptyMap(),
    val followed: Set<String> = emptySet(),
)

/** One pass over saved entries. Only known subjects can display a checkpoint;
 * dismissing a resume also hides it from public discovery grids. */
@Composable
private fun rememberDiscoveryHistory(
    state: AnimeScreenState, overview: Boolean = false,
    candidates: List<AnimeFeaturedEntry> = emptyList(),
): DiscoveryHistory {
    val requested = remember(candidates) { candidates.mapNotNull { it.discoveryItem.subject?.id }.toSet() }
    val calendar = if (overview) state.discoveryFeeds[animeDiscoveryFeedKey(AnimeDiscoveryTab.CALENDAR)] else null
    val scheduled = remember(calendar?.items) { calendar?.items?.mapNotNull { it.subject?.id }?.toSet().orEmpty() }
    return remember(state.library, state.libraryReadUnavailable, state.dismissedResume, requested, scheduled) {
        if (state.libraryReadUnavailable) return@remember DiscoveryHistory()
        val partial = mutableMapOf<String, AnimeWatchProgress>()
        val featured = mutableMapOf<String, AnimeLibraryEntry>()
        val followed = mutableSetOf<String>()
        for (entry in state.library) {
            val id = entry.subject.id
            if (entry.followed && id.isNotBlank() && id in scheduled) followed += id
            val row = entry.resume ?: continue
            if (id.isBlank() || !row.belongsToWatchHistory(id) || row.updatedAt <= (state.dismissedResume[id] ?: -1L)) continue
            if (!row.completed && row.positionMs > 0L) partial[id] = row
            if (id in requested) featured[id] = entry
        }
        DiscoveryHistory(partial, featured, followed)
    }
}

@Composable
private fun AnimeDiscoveryHome(state: AnimeScreenState, controller: AnimeController, backdrop: HazeState,
    scrolls: AnimeDiscoveryScrolls, contentBottomPadding: Dp, contentTopPadding: Dp, onOpen: (AnimeDiscoveryItem) -> Unit,
    onScores: (AnimeDiscoveryItem) -> Unit, workActions: AnimeWorkActions,
    onResume: (AnimeLibraryEntry) -> Unit, navigation: @Composable (Boolean, Set<String>?) -> Unit,
    ownsShelf: () -> Boolean, active: Boolean) {
    val key = animeDiscoveryFeedKey(AnimeDiscoveryTab.HOME)
    val feed = state.discoveryFeeds[key]
    val query = feed?.query ?: AnimeDiscoveryQuery(provider = AnimeDiscoveryProvider.DOUBAN)
    var showFilters by remember { mutableStateOf(false) }
    LaunchedEffect(active) { if (!active) showFilters = false }
    val contentActive = active && !showFilters
    val liveActive by rememberUpdatedState(active)
    fun ownsHome(): Boolean {
        val current = controller.state.value
        return liveActive && ownsShelf() && current.discoveryTab == AnimeDiscoveryTab.HOME &&
            current.discoveryFeeds[key]?.query == feed?.query
    }
    fun configure(next: AnimeDiscoveryQuery) {
        if (ownsHome()) controller.configureDiscovery(AnimeDiscoveryTab.HOME, next)
    }
    fun refresh() {
        if (ownsHome()) controller.refreshDiscovery()
    }
    val unrestricted = query.region.isBlank() && query.selectedTags.isEmpty() &&
        query.year == null && query.format != AnimeDiscoveryFormat.MOVIE
    val overview = unrestricted && query.order == AnimeDiscoveryOrder.POPULARITY
    val candidates = remember(feed?.items, overview) {
        val items = feed?.items.orEmpty()
        // Leave works in the catalogue even when a source returned only a short first page.
        val count = (items.size - 3).coerceIn(0, FEATURED_PREVIEW)
        if (!overview || count == 0) return@remember emptyList<AnimeFeaturedEntry>()
        val lead = items.asSequence().filter { it.hasPoster() }.distinctBy { it.key }.take(count).toList()
        val pinned = scrolls.featuredKey?.takeIf { key -> lead.none { "douban:" + it.key == key } }?.let { key ->
            items.firstOrNull { "douban:" + it.key == key && it.hasPoster() }
        }
        val selected = if (pinned == null) lead else lead.take(count - 1) + pinned
        selected.map { it.featuredEntry() }
    }
    val history = rememberDiscoveryHistory(state, unrestricted, candidates)
    val featuredHistory = history.featured
    val originals = if (featuredHistory.values.any { it.resume?.localDownloadId != null })
        controller.downloads.playable.collectAsStateWithLifecycle().value else emptyList()
    // Public discovery only checks exact matches among its four recommendations.
    val featured = remember(candidates, featuredHistory, controller, originals, state.detail, state.episodeProgress,
        state.dismissedResume, state.libraryRestoreEpoch) {
        candidates.map { candidate ->
            val subject = candidate.discoveryItem.subject
            val continuation = subject?.let { featuredHistory[it.id] }?.let { entry ->
                state.discoveryResume(entry, controller, originals)
            }
            if (continuation == null) candidate else candidate.copy(continuation = continuation)
        }
    }
    AnimeDiscoveryFeedGrid(key, feed, state.discoveryColumns, scrolls, contentBottomPadding,
        partial = history.partial,
        modifier = Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(contentActive), active = contentActive,
        onOpen = { shown ->
            if (ownsHome()) controller.state.value.discoveryFeeds[key]?.items?.firstOrNull { it.sameDiscoveryWork(shown) }
                ?.let { current ->
                    val provider = current.discoveryProvider ?: query.provider
                    onOpen(current.copy(sourceScores = animeDiscoverySourceScores(current, provider)))
                }
        }, onScores = { shown ->
            if (ownsHome() && controller.state.value.discoveryFeeds[key]?.items?.any { it.sameDiscoveryWork(shown) } == true)
                onScores(shown)
        },
        workActions = workActions.forCurrent { subject ->
            if (!ownsHome()) null else controller.state.value.discoveryFeeds[key]?.items
                ?.firstNotNullOfOrNull { item -> item.subject?.takeIf { it.id == subject.id } }
        },
        onRefresh = ::refresh, onRetry = {
            if (ownsHome() && controller.state.value.discoveryFeeds[key] === feed) controller.retryDiscovery(key)
        },
        onReconnect = { id -> if (ownsHome() && !showFilters) controller.retryDiscoveryOnReconnect(key, id) },
        onMore = { if (ownsHome() && controller.state.value.discoveryFeeds[key]?.page == feed?.page) controller.loadMoreDiscovery(key) },
        onPreparePage = {
            if (ownsHome() && controller.state.value.discoveryFeeds[key]?.page == feed?.page)
                controller.prepareCachedDiscoveryPage(key)
        },
        onClearTag = { configure(query.clearCatalogueFilters()) },
        featured = featured, contentTopPadding = contentTopPadding,
        onResumeFeatured = { candidate ->
            val shown = candidate.continuation
            val current = if (ownsHome() && contentActive && shown != null &&
                candidate.discoveryItem.subject?.id == shown.entry.subject.id &&
                controller.state.value.discoveryFeeds[key]?.items?.any {
                    it.sameDiscoveryWork(candidate.discoveryItem)
                } == true) shown.current(controller, state.libraryRestoreEpoch) else null
            if (current != null) onResume(current)
            current != null
        },
        reserveFeatured = overview && (feed == null || (feed.items.isEmpty() && feed.error == null &&
            feed.retryAttempt == 0 && (feed.loading || feed.page == 0))),
        homeNavigation = { gridWidth ->
            // Keep both rows above the optional artwork. Switching away from the popular
            // overview must not move the next sort or category target under the pointer.
            Column(Modifier.fillMaxWidth()) {
                navigation(contentActive, history.followed.takeIf { unrestricted })
                AnimeHomeCatalogueHeader(query, active, showFilters,
                    onConfigure = { if (!showFilters) configure(it) }, onFilter = { if (ownsHome()) showFilters = true },
                    gridActions = {
                        AnimeCatalogueGridActions(gridWidth, state.discoveryColumns, backdrop, contentActive,
                            controller::setDiscoveryColumns, onRefresh = ::refresh,
                            loading = feed?.loading == true || feed?.loadingMore == true)
                    })
            }
        })
    if (active && showFilters) AnimeDiscoveryFilterPanel(AnimeDiscoveryTab.HOME, query, controller, backdrop,
        rememberedOptions = { controller.rememberedDiscoveryOptions(AnimeDiscoveryTab.HOME, it) },
        onDismiss = { showFilters = false },
        onConfigure = ::configure)
}

@Composable
private fun AnimeHomeCatalogueHeader(query: AnimeDiscoveryQuery, active: Boolean, filtersOpen: Boolean,
    onConfigure: (AnimeDiscoveryQuery) -> Unit, onFilter: () -> Unit,
    gridActions: @Composable () -> Unit) {
    val orders = remember { animeDiscoveryOrders(AnimeDiscoveryProvider.DOUBAN) }
    val labels = remember(orders) {
        orders.map { order -> when (order) {
            AnimeDiscoveryOrder.NEWEST -> "上新"
            AnimeDiscoveryOrder.SCORE -> "高分"
            else -> "热门"
        } }
    }
    val descriptions = remember(orders) {
        orders.map { order -> when (order) {
            AnimeDiscoveryOrder.NEWEST -> "最近上架"
            AnimeDiscoveryOrder.SCORE -> "高分番剧"
            else -> "热门番剧"
        } }
    }
    val enabled = active && !filtersOpen
    val keyboard = rememberKeyboardNavigation()
    val trigger = remember { FocusRequester() }
    var restore by remember { mutableStateOf(false) }
    fun edit() {
        if (!enabled) return
        restore = keyboard()
        onFilter()
    }
    LaunchedEffect(active, filtersOpen, query) {
        if (!active) restore = false
        else if (!filtersOpen && restore) {
            restore = false
            // This effect belongs to the visible header, never to a detached grid.
            trigger.requestSearchFocus { enabled && keyboard() }
        }
    }
    val selected = orders.indexOf(query.order).coerceAtLeast(0)
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val textWidths = rememberTabLabelPixels(labels, 14.sp, FontWeight.SemiBold, FontWeight.Medium)
    val tabsWidth = remember(density, textWidths) {
        with(density) { textWidths.fold(0.dp) { total, px -> total + maxOf(44.dp, px.toDp() + 14.dp) } }
    }
    val choose: (Int) -> Unit = { index ->
        if (enabled && index != selected) onConfigure(query.copy(order = orders[index]))
    }
    val filters = remember(query) { query.catalogueFilters() }
    val tags = remember(query) { query.selectedTags }
    val movie = query.format == AnimeDiscoveryFormat.MOVIE
    val choices = remember { listOf("电影") + animeDoubanGenreLabels }
    val style = MaterialTheme.typography.labelLarge
    val colors = MaterialTheme.colorScheme
    val filterLabel = if (filters.isEmpty()) "筛选番剧" else "筛选番剧，已选 ${filters.size} 项"
    val gridWidth = if (platformKind == PlatformKind.DESKTOP) 88.dp else 44.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val filterWidth = if (maxWidth < 414.dp * scale) 44.dp else 36.dp + 36.dp * scale
        val menuWidth = maxOf(64.dp, with(density) { textWidths.maxOf { it.toDp() } } + 34.dp)
        val remaining = maxWidth - gridWidth - filterWidth - 12.dp
        val separate = remaining < menuWidth
        val separateTools = remaining + 4.dp < 0.dp
        val sortWidth = when {
            separate -> maxWidth
            remaining < tabsWidth -> menuWidth
            maxWidth < 620.dp * scale -> tabsWidth
            else -> minOf(remaining, tabsWidth + 54.dp * scale)
        }
        val sort: @Composable () -> Unit = {
            // An in-place sort is visually subordinate to the shelf tabs above it.
            FittedChoiceTabs(labels, selected, choose, enabled, Modifier.width(sortWidth),
                captions = descriptions, fontSize = 14.sp)
        }
        // A prefix of whole targets. Neither the count, an applied region nor the
        // width of a remove icon can move an adjacent category under a second tap.
        val room = when {
            separateTools -> maxWidth - filterWidth - 4.dp
            separate -> remaining + 4.dp
            else -> remaining - sortWidth
        }
        val capacity = ((room + 4.dp) / 48.dp).toInt().coerceIn(0, choices.size)
        val names = remember(capacity) { choices.take(capacity) }
        val pixels = rememberTabLabelPixels(names, 14.sp, FontWeight.SemiBold, FontWeight.Medium, style)
        val cells = remember(pixels, room, density) {
            var left = room
            buildList<Dp> {
                for (px in pixels) {
                    val width = maxOf(44.dp, with(density) { px.toDp() } + 16.dp)
                    if (width > left) break
                    add(width)
                    left -= width + 4.dp
                }
            }
        }
        Column(Modifier.fillMaxWidth()) {
            if (separate) sort()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!separate) sort()
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    cells.forEachIndexed { index, width ->
                        val name = names[index]
                        val checked = if (index == 0) movie else name in tags
                        val action = when {
                            checked -> "移除${name}筛选"
                            filters.isNotEmpty() -> "同时筛选$name"
                            else -> "筛选$name"
                        }
                        key(name) {
                            val interaction = remember { MutableInteractionSource() }
                            Box(Modifier.width(width).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                                .catalogueRowFeedback(interaction)
                                .clickable(interactionSource = interaction, indication = null, enabled = enabled,
                                    role = Role.Button, onClickLabel = action) {
                                    onConfigure(when {
                                        index == 0 -> query.copy(format = if (movie) null else AnimeDiscoveryFormat.MOVIE)
                                        checked -> query.withTags(tags - name)
                                        else -> query.withTags(tags + name)
                                    })
                                }
                                .semantics { this.selected = checked }
                                .motionPress(interaction, enabled = enabled, pressedScale = 1f),
                                contentAlignment = Alignment.Center) {
                                Text(name, Modifier.background(if (checked) colors.secondaryContainer else Color.Transparent,
                                    RoundedCornerShape(9.dp)).padding(horizontal = 7.dp, vertical = 5.dp),
                                    style = style, fontSize = 14.sp,
                                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (checked) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                val anchor = Modifier.width(filterWidth).heightIn(min = 44.dp).focusRequester(trigger)
                val icon = if (filters.isEmpty()) Icons.Outlined.Tune else Icons.Outlined.FilterAlt
                if (filterWidth == 44.dp) MotionIconButton(::edit, anchor.height(44.dp), enabled = enabled, tooltip = filterLabel) {
                    Icon(icon, filterLabel, Modifier.size(19.dp),
                        tint = if (filters.isEmpty()) colors.onSurfaceVariant else colors.primary)
                } else MotionTextButton(::edit, anchor.semantics { contentDescription = filterLabel }, enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Icon(icon, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("筛选", Modifier.clearAndSetSemantics { }, style = style, maxLines = 1)
                }
                if (!separateTools) gridActions()
            }
            if (separateTools) Box(Modifier.align(Alignment.End)) { gridActions() }
            // A single visible shortcut already toggles itself. Keep conditions picked
            // in the full sheet discoverable without inserting them before the shortcuts.
            val single = filters.singleOrNull()
            if (filters.size > 1 || single != null && names.indexOf(single.label) !in cells.indices) {
                val summary = remember(filters) { filters.joinToString(" · ") { it.label } }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    MotionTextButton(::edit, Modifier.weight(1f).heightIn(min = 44.dp), enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(if (separate) "${filters.size} 项" else "已选 ${filters.size} 项", style = style, maxLines = 1)
                        Spacer(Modifier.width(8.dp))
                        Text(summary, Modifier.weight(1f), style = style, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MotionIconButton({
                        // The clear action disappears with the last restriction.
                        restore = keyboard()
                        onConfigure(query.clearCatalogueFilters())
                    }, Modifier.size(44.dp),
                        enabled = enabled, tooltip = "清除全部筛选") {
                        Icon(Icons.Outlined.ClearAll, "清除全部筛选", Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}

private fun AnimeDiscoveryItem.sameDiscoveryWork(shown: AnimeDiscoveryItem): Boolean =
    key == shown.key && subject?.id == shown.subject?.id && reference?.sourceId == shown.reference?.sourceId &&
        reference?.id == shown.reference?.id && reference?.url == shown.reference?.url &&
        reference?.sourceRevision == shown.reference?.sourceRevision

/** Label search uses the same provider filters, retained result ranges and exact catalogue cards as browse. */
@Composable
internal fun AnimeTagSearch(state: AnimeScreenState, controller: AnimeController, backdrop: HazeState,
    scrolls: AnimeDiscoveryScrolls, draft: String, choosing: Boolean, active: Boolean, maxHeight: Dp,
    onChoosingChange: (Boolean) -> Unit, onPrepareFilters: () -> Unit, onConfigure: (AnimeDiscoveryQuery) -> Unit,
    onOpen: (AnimeDiscoveryItem) -> Unit, workActions: AnimeWorkActions) {
    val tab = AnimeDiscoveryTab.GENRES
    val key = animeDiscoveryFeedKey(tab)
    val feed = state.discoveryFeeds[key]
    val query = feed?.query ?: AnimeDiscoveryQuery(provider = AnimeDiscoveryProvider.DOUBAN)
    val selectedTags = query.selectedTags
    val showChoices = choosing || feed == null
    var filtersOpen by remember { mutableStateOf(false) }
    LaunchedEffect(active) { if (!active) filtersOpen = false }
    if (maxHeight <= 0.dp) return
    val contentActive = active && !filtersOpen
    fun apply(next: AnimeDiscoveryQuery) {
        if (active && controller.state.value.discoveryFeeds[key]?.query == feed?.query) onConfigure(next)
    }
    Column(Modifier.fillMaxWidth().heightIn(max = maxHeight).motionInputGate(contentActive)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (selectedTags.size > 1) "同时匹配所选标签" else "标签筛选",
                    Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                AnimeQuietLabel(animeDiscoveryConditions(query.withTags(emptyList()), includeTime = true))
            }
            if (feed != null && selectedTags.isEmpty()) {
                val action = if (showChoices) "返回标签结果" else "选择标签"
                MotionIconButton(onClick = { onChoosingChange(!showChoices) }, enabled = contentActive,
                    modifier = Modifier.size(44.dp), tooltip = action) {
                    Icon(if (showChoices) Icons.Outlined.Close else Icons.Outlined.Search, action, Modifier.size(18.dp))
                }
            }
            MotionIconButton(onClick = { onPrepareFilters(); filtersOpen = true }, enabled = contentActive,
                modifier = Modifier.size(44.dp), tooltip = "标签来源与筛选") {
                Icon(Icons.Outlined.Tune, "标签来源与筛选", Modifier.size(18.dp))
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            .desktopSearchResultsGroup(contentActive && showChoices)) {
            AnimeTagPicker(controller, query.provider, selectedTags, draft, contentActive,
                maxChoicesHeight = (maxHeight - 112.dp).coerceAtLeast(0.dp),
                choosing = showChoices, onChoosing = onChoosingChange,
                onToggle = { tag ->
                    apply(query.withTags(if (tag in selectedTags) selectedTags - tag else selectedTags + tag))
                })
            if (showChoices && selectedTags.isEmpty()) MotionTextButton(
                onClick = { apply(query.withTags(emptyList())) }, enabled = contentActive,
                modifier = Modifier.heightIn(min = 44.dp)) {
                Text("浏览全部")
            }
        }
        if (!showChoices && feed != null) {
            val ratings = LocalAnimeRatings.current
            fun currentFeed() = controller.state.value.discoveryFeeds[key]?.takeIf { contentActive && it.query == query }
            fun currentItem(item: AnimeDiscoveryItem) = currentFeed()?.items?.firstOrNull { it.sameDiscoveryWork(item) }
            val columns = if (platformKind == PlatformKind.DESKTOP) state.discoveryColumns else 1
            AnimeDiscoveryFeedGrid(key, feed, columns, scrolls, 8.dp,
                partial = rememberDiscoveryHistory(state).partial,
                modifier = Modifier.fillMaxWidth().weight(1f).desktopSearchResultsGroup(contentActive), active = contentActive,
                onOpen = { item -> currentItem(item)?.let(onOpen) },
                onScores = { item -> currentItem(item)?.let { ratings.open(it.ratingRequest()) } },
                workActions = workActions.forCurrent { subject -> currentFeed()?.items?.firstNotNullOfOrNull {
                    it.subject?.takeIf { current -> current.id == subject.id }
                } },
                onRefresh = { if (currentFeed() != null) controller.refreshDiscoveryTags() },
                onRetry = { if (currentFeed() != null) controller.retryDiscovery(key) },
                onReconnect = { id -> if (currentFeed() != null) controller.retryDiscoveryOnReconnect(key, id) },
                onMore = { if (currentFeed()?.page == feed.page) controller.loadMoreDiscovery(key) },
                onPreparePage = { if (currentFeed()?.page == feed.page) controller.prepareCachedDiscoveryPage(key) },
                onClearTag = { apply(query.withTags(emptyList())) })
        }
    }
    if (active && filtersOpen) AnimeDiscoveryFilterPanel(tab, query, controller, backdrop,
        rememberedOptions = { controller.rememberedDiscoveryOptions(tab, it) },
        onDismiss = { filtersOpen = false }, onConfigure = ::apply)
}

@Composable
internal fun AnimeDiscoverySectionHeading(title: String, caption: String, refreshing: Boolean = false,
    onMore: (() -> Unit)? = null, moreLabel: String = "查看全部$title", expanded: Boolean? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (caption.isNotBlank()) Text(caption, Modifier.widthIn(max = 112.dp), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (refreshing) Icon(Icons.Outlined.Sync, "正在更新$title", Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onMore != null) MotionIconButton(onClick = onMore, modifier = Modifier.size(44.dp), tooltip = moreLabel) {
            Icon(when (expanded) {
                true -> Icons.Outlined.ExpandLess
                false -> Icons.Outlined.ExpandMore
                null -> Icons.Outlined.ChevronRight
            }, moreLabel, Modifier.size(21.dp))
        }
    }
}

@Composable
internal fun AnimeDiscoveryInlineStatus(text: String, retry: (() -> Unit)? = null, retryLabel: String = "重试",
    showIssue: Boolean = retry != null, detail: String? = null, networkRetry: Boolean = false,
    failedFeed: AnimeDiscoveryFeed? = null, onReconnect: ((Long) -> Unit)? = null) {
    if (text.isBlank()) return
    var expanded by remember(text, detail) { mutableStateOf(false) }
    var overflow by remember(text) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val deadline = failedFeed?.retryNotBeforeMillis
        val stacked = retry != null && maxWidth < 104.dp + (if (deadline != null) 198.dp else 158.dp) * scale
        val action: @Composable () -> Unit = {
            if (retry != null) {
                val waiting = deadline?.let { animeRetryWait(it) }
                MotionTextButton(onClick = retry, enabled = waiting == null,
                    modifier = Modifier.heightIn(min = 44.dp).widthIn(min = if (deadline == null) 0.dp else 94.dp * scale),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(waiting ?: retryLabel, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
                }
            }
        }
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showIssue) Icon(when (failedFeed?.failureStatus) {
                    209, 210, 401, 403 -> Icons.Outlined.Lock
                    429, 503 -> Icons.Outlined.Schedule
                    else -> Icons.Outlined.CloudOff
                }, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
                if (expanded || overflow || !detail.isNullOrBlank()) MotionIconButton(onClick = { expanded = !expanded },
                    modifier = Modifier.size(44.dp), tooltip = if (expanded) "收起详情" else "查看完整详情") {
                    Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        if (expanded) "收起详情" else "查看完整详情", Modifier.size(18.dp))
                }
                if (!stacked) action()
            }
            CopyShelfReveal(expanded && !detail.isNullOrBlank()) {
                AnimeQuietLabel(detail.orEmpty(), Modifier.padding(start = 24.dp, end = 8.dp, bottom = 8.dp))
            }
            RecoveryHint(active = networkRetry && retry != null && failedFeed?.failureStatus == null && deadline == null,
                request = failedFeed?.takeUnless { it.retryScheduled }?.reconnectRequest, onReconnect = onReconnect)
            if (stacked) action()
        }
    }
}

/** The wait is passive. Only the current feed owner can issue a retry. */
@Composable
private fun animeRetryWait(deadline: Long): String? {
    val started = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
    return key(deadline, started) {
        val left by produceState(deadline - monotonicTimeMillis()) {
            while (started && value > 0L) {
                val unit = if (value > 60_000L) 60_000L else 1_000L
                delay((value - 1L) % unit + 1L)
                value = deadline - monotonicTimeMillis()
            }
        }
        when {
            left > 60_000L -> "${(left + 59_999L) / 60_000L} 分钟后"
            left > 0L -> "${(left + 999L) / 1_000L} 秒后"
            else -> null
        }
    }
}

private fun AnimeDiscoveryFeed.accessMessage(): String? = when (failureStatus) {
    209, 210 -> "请先到原站完成验证"
    401 -> "来源要求登录，请核对访问权限"
    403 -> "来源拒绝访问，请检查原站要求或线路"
    429 -> "来源限制请求频率"
    503 -> "来源服务暂时繁忙"
    else -> null
}

@Composable
internal fun AnimeCatalogueGridActions(width: Dp, preference: Int?, backdrop: HazeState, active: Boolean,
    onChange: (Int) -> Unit, onRefresh: (() -> Unit)? = null, loading: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        DiscoveryLayoutControl(animePreferredColumns(width, preference), animeDiscoveryColumns(width, preference),
            backdrop, active, onChange = onChange, onPresenceChange = {})
        // Phone users already have the same pull-to-refresh action on the catalogue.
        if (platformKind == PlatformKind.DESKTOP && onRefresh != null) {
            MotionIconButton(onClick = onRefresh, enabled = active && !loading,
                modifier = Modifier.size(44.dp), tooltip = if (loading) "正在加载" else "刷新当前栏目") {
                if (loading) Icon(Icons.Outlined.Sync, "正在加载", Modifier.size(20.dp))
                else Icon(Icons.Outlined.Refresh, "刷新当前栏目", Modifier.size(20.dp))
            }
        }
    }
}

/** A restored viewport, wider layout or completed request alone must never advance the feed. */
@Composable
private fun AnimeGridPageRequest(scroll: LazyGridState, works: List<AnimeDiscoveryItem>, enabled: Boolean,
    request: () -> Unit) {
    val tail by rememberUpdatedState(remember(works) { browsePageTail(works, AnimeDiscoveryItem::key) })
    val canRequest by rememberUpdatedState(enabled)
    val load by rememberUpdatedState(request)
    LaunchedEffect(scroll) {
        var requested = false
        snapshotFlow {
            val moving = scroll.isScrollInProgress
            val nearEnd = moving && canRequest && scroll.lastScrolledForward && !scroll.lastScrolledBackward &&
                scroll.layoutInfo.nearBrowsePage(tail) { it == "anime-work" }
            moving to nearEnd
        }.collect { (moving, nearEnd) ->
            if (!moving) requested = false
            else if (nearEnd && !requested) {
                requested = true
                load()
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun AnimeDiscoveryFeedGrid(key: String, feed: AnimeDiscoveryFeed?, preference: Int?,
    scrolls: AnimeDiscoveryScrolls, contentBottomPadding: Dp, modifier: Modifier, active: Boolean,
    partial: Map<String, AnimeWatchProgress>,
    onOpen: (AnimeDiscoveryItem) -> Unit, onScores: (AnimeDiscoveryItem) -> Unit,
    workActions: AnimeWorkActions, onRefresh: () -> Unit,
    onRetry: () -> Unit, onMore: () -> Unit, onPreparePage: () -> Unit, onClearTag: () -> Unit, onShowFullWeek: (() -> Unit)? = null,
    featured: List<AnimeFeaturedEntry> = emptyList(), reserveFeatured: Boolean = false,
    onResumeFeatured: ((AnimeFeaturedEntry) -> Boolean)? = null,
    homeNavigation: (@Composable (Dp) -> Unit)? = null,
    catalogueHeader: (@Composable (Dp) -> Unit)? = null,
    contentTopPadding: Dp = 0.dp, calendarDate: LocalDate? = null,
    pickVisit: AnimePickVisit? = null, pickReasons: Map<String, String> = emptyMap(),
    onReconnect: ((Long) -> Unit)? = null) {
    val retainedScroll = pickVisit?.grid ?: remember(scrolls, key, feed?.query) { scrolls.grid(key, feed?.query) }
    // The query's completed page range is restored by AnimeDiscoveryLoads before this state is used.
    // A temporary empty/loading layout must not clamp that saved position to its single status row.
    val loadingScroll = remember(key, feed?.query) { LazyGridState() }
    val hasWorks = feed?.items?.isNotEmpty() == true
    val coldStart = remember(retainedScroll, reserveFeatured) {
        retainedScroll.firstVisibleItemIndex == 0 && retainedScroll.firstVisibleItemScrollOffset == 0 &&
            retainedScroll !in scrolls.returnTargets
    }
    val scroll = if (hasWorks || (reserveFeatured && coldStart)) retainedScroll else loadingScroll
    val gallery = reserveFeatured || featured.isNotEmpty()
    // Treat a change of broadcast period as a filter. Enter once with the first usable batch,
    // and never pull a header that was already visible during a cold load back out of view.
    val destination = if (key == animeDiscoveryFeedKey(AnimeDiscoveryTab.SEASON))
        animeDiscoveryFeedKey(AnimeDiscoveryTab.CALENDAR) else key
    val firstBatchReady = remember(destination) { hasWorks }
    val atStart = remember(destination) {
        retainedScroll.firstVisibleItemIndex == 0 && retainedScroll.firstVisibleItemScrollOffset == 0
    }
    val firstVisit = remember(scrolls, destination) { destination !in scrolls.visited }
    if (firstVisit && active && hasWorks && pickVisit == null) SideEffect { scrolls.visited.add(destination) }
    val arrival = if (firstVisit && atStart && key != animeDiscoveryFeedKey(AnimeDiscoveryTab.GENRES))
        rememberSceneArrival(destination, active && hasWorks) else null
    val headerArrival = arrival.takeIf { firstBatchReady }
    val artwork = rememberDiscoveryArtwork(active, scroll)
    val featuredKeys = remember(featured) { featured.map { it.discoveryItem.key } }
    val works = remember(feed?.items, featuredKeys) {
        val items = feed?.items.orEmpty()
        when {
            featuredKeys.isEmpty() -> items
            featuredKeys.indices.all { items.getOrNull(it)?.key == featuredKeys[it] } -> items.subList(featuredKeys.size, items.size)
            else -> items.filterNot { it.key in featuredKeys }
        }
    }
    val fullWeek = feed?.query?.let { it.calendar && it.weekday == null } == true
    val hasCalendarArtwork = remember(feed?.query?.calendar, works) {
        feed?.query?.calendar != true || works.any { it.hasPoster() }
    }
    val calendarDays = remember(fullWeek, works) {
        if (fullWeek) works.groupBy { it.airWeekday?.takeIf { day -> day in 1..7 } ?: 8 }
            .toList().sortedBy { it.first } else emptyList()
    }
    val combined = feed?.query?.combined == true
    val hasScopedErrors = combined && feed?.sourceErrors?.isNotEmpty() == true
    // Keep an already readable grid anchored throughout a background recovery.
    // A terminal failure, access challenge or server pause still has its own action.
    val recovering = feed != null && hasWorks && (feed.retryScheduled || feed.retryAttempt > 0) &&
        feed.retryNotBeforeMillis == null && feed.accessMessage() == null
    val showFeedError = feed?.error != null && !hasScopedErrors && !recovering
    val desktop = platformKind == PlatformKind.DESKTOP
    // Keep the normal pixel offset if the work is still on screen. A resized window, an
    // inserted watch shelf or a changed weekday grouping can otherwise hide the chosen work.
    val keyboardInput = rememberKeyboardNavigation()
    var pendingReturn by remember(active, scroll) {
        mutableStateOf(if (active) scrolls.returnTargets[scroll] else null)
    }
    val target = pendingReturn
    val focus = remember(target) { FocusRequester() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    fun finishReturn(request: AnimeDiscoveryReturn) {
        if (scrolls.returnTargets[scroll] === request) scrolls.returnTargets.remove(scroll)
        if (pendingReturn === request) pendingReturn = null
    }
    fun saveReturn(item: AnimeDiscoveryItem) {
        val itemKey = if (item.key in featuredKeys) "featured" else item.key
        val offset = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == itemKey }?.offset?.y ?: 0
        scrolls.returnTargets[scroll] = AnimeDiscoveryReturn(item.key, keyboardInput(), offset)
    }
    fun openCard(item: AnimeDiscoveryItem) {
        if (!active) return
        saveReturn(item)
        onOpen(item)
    }
    fun cardFocus(item: AnimeDiscoveryItem): Modifier =
        if (target != null && target.keyboard && target.itemKey == item.key) Modifier.focusRequester(focus) else Modifier
    val headingCount = if (target == null) 0 else listOf(gallery, homeNavigation != null,
        catalogueHeader != null, showFeedError,
        hasScopedErrors && feed?.moreError == null, feed?.query?.let { it.calendar && (it.weekday ?: 0) in 1..7 } == true
    ).count { it }
    val minimumVisible = with(LocalDensity.current) { 56.dp.roundToPx() }
    fun inView(itemKey: String): Boolean {
        val layout = scroll.layoutInfo
        val info = layout.visibleItemsInfo.firstOrNull { it.key == itemKey } ?: return false
        val top = maxOf(info.offset.y, 0)
        val bottom = minOf(info.offset.y + info.size.height, layout.viewportEndOffset)
        return bottom - top >= minOf(minimumVisible, info.size.height)
    }
    val awaitingPage = feed?.let { it.loading || it.loadingMore || it.retryScheduled } == true
    if (target != null && windowFocused) {
        // Only user motion supersedes a deferred return. A later page must never steal a new position.
        LaunchedEffect(target, scroll) {
            scroll.interactionSource.interactions.collect { event ->
                if (event is androidx.compose.foundation.interaction.DragInteraction.Start) finishReturn(target)
            }
        }
        LaunchedEffect(target, headingCount, works, featuredKeys, awaitingPage) {
            if (scrolls.returnTargets[scroll] !== target) return@LaunchedEffect
            withFrameNanos { }
            if (scrolls.returnTargets[scroll] !== target) return@LaunchedEffect
            if (scroll.isScrollInProgress) {
                finishReturn(target)
                return@LaunchedEffect
            }
            val itemKey = target.itemKey
            if (itemKey in featuredKeys) {
                if (!inView("featured")) scroll.scrollToItem(if (homeNavigation == null) 0 else 1)
                // The carousel owns the final pager selection and keyboard focus.
                return@LaunchedEffect
            }
            if (!inView(itemKey)) {
                val index = if (fullWeek) {
                    var offset = 0
                    calendarDays.firstNotNullOfOrNull { (_, shows) ->
                        offset++
                        val position = shows.indexOfFirst { it.key == itemKey }
                        val match = if (position < 0) null else offset + position
                        offset += shows.size
                        match
                    }
                } else works.indexOfFirst { it.key == itemKey }.takeIf { it >= 0 }
                if (index == null && awaitingPage) {
                    // Includes mouse wheel and keyboard scrolling as well as touch.
                    snapshotFlow { scroll.isScrollInProgress }.collect { moving -> if (moving) finishReturn(target) }
                }
                if (index != null) {
                    val top = target.offset.coerceIn(0, (scroll.layoutInfo.viewportEndOffset - minimumVisible).coerceAtLeast(0))
                    scroll.scrollToItem(headingCount + index, -top)
                    withFrameNanos { }
                }
            }
            if (scrolls.returnTargets[scroll] === target) {
                if (target.keyboard && keyboardInput() && inView(itemKey)) focus.requestFocus()
                finishReturn(target)
            }
        }
    }
    val pagingAvailable = feed != null && feed.items.isNotEmpty() && feed.hasMore && !feed.loading &&
        !feed.loadingMore && feed.error == null && feed.moreError == null && !hasScopedErrors
    val pull = rememberBottomPullLoadState(key = key to feed?.query,
        enabled = !desktop && active && pagingAvailable, loading = feed?.loadingMore == true,
        canScrollForward = { scroll.canScrollForward }, onLoadMore = onMore, actionLabel = "加载更多番剧")
    Box(modifier) {
    MotionRefreshBox(enabled = active && pickVisit == null && feed?.loading != true && feed?.loadingMore != true,
        refreshing = pickVisit == null && !recovering && feed?.loading == true && feed.items.isNotEmpty(), onRefresh = onRefresh,
        indicatorTop = contentTopPadding + 4.dp, actionLabel = "刷新番剧") {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gridWidth = maxWidth
        val columns = animeDiscoveryColumns(gridWidth, preference)
        fun enterWork(index: Int): Modifier {
            if (arrival == null || index >= minOf(columns * 3, 18)) return Modifier
            val start = if (featured.isNotEmpty()) 4 else 1
            val offset = index / columns + minOf(index % columns, 2)
            return Modifier.sceneArrival(arrival, (start + offset).coerceAtMost(6), 14.dp)
        }
        val inset = animeDiscoveryInset(gridWidth, preference, columns)
        val readableWidth = (gridWidth - inset * 2).coerceAtLeast(1.dp)
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val viewportHeight = maxHeight
        val bodyHeight = (viewportHeight - contentBottomPadding - contentTopPadding - 4.dp).coerceAtLeast(1.dp)
        // Like the reading cover, budget from the space left by the page controls.
        // The public shelf and its sort row (or the pick controls) scroll with the cover.
        val navigationRow = maxOf(44.dp, with(LocalDensity.current) { 14.sp.toDp() } * 1.3f + 16.dp)
        val artworkHeight = if (homeNavigation == null) bodyHeight else
            (bodyHeight - navigationRow * 2 - 8.dp).coerceAtLeast(1.dp)
        val frame = discoveryFrame(readableWidth, artworkHeight, fontScale)
        val cardWidth = (readableWidth - animeDiscoveryGap(columns) * (columns - 1)) / columns
        val fitsSecondFact = cardWidth >= 88.dp * fontScale
        AnimeGridPageRequest(scroll, works, active && pagingAvailable) {
            if (target == null || scrolls.returnTargets[scroll] !== target) {
                if (desktop) onMore() else onPreparePage()
            }
        }
        val orderedWorks = remember(works, calendarDays) {
            if (calendarDays.isEmpty()) works else calendarDays.flatMap { it.second }
        }
        val posterWindow = rememberAnimePosterWindow(artwork.active && hasCalendarArtwork, scroll, orderedWorks,
            feed?.query?.provider, columns, cardWidth)
        CompositionLocalProvider(LocalAnimePosterWindow provides posterWindow) {
        LazyVerticalGrid(GridCells.Fixed(columns), state = scroll, modifier = Modifier.fillMaxSize()
            .then(if (desktop) Modifier else Modifier.bottomPullLoad(pull)),
            userScrollEnabled = active,
            contentPadding = PaddingValues(start = inset, end = inset,
                top = contentTopPadding + 4.dp, bottom = contentBottomPadding),
            horizontalArrangement = Arrangement.spacedBy(animeDiscoveryGap(columns)),
            verticalArrangement = Arrangement.spacedBy(when {
                gallery && frame.compact || columns == 1 -> 8.dp
                desktop -> 20.dp
                columns >= 4 -> 12.dp
                else -> 16.dp
            })) {
            if (homeNavigation != null) item(key = "home-shelves", span = { GridItemSpan(maxLineSpan) }) {
                homeNavigation(gridWidth)
            }
            if (gallery) item(key = "featured", span = { GridItemSpan(maxLineSpan) }) {
                androidx.compose.runtime.key(pickVisit?.basis, pickVisit?.batch) {
                    AnimeFeaturedCarousel(featured, active = active, visible = artwork.shows("featured"), arrival = arrival,
                        selectedKey = if (pickVisit == null) scrolls.featuredKey else pickVisit.selectedKey,
                        onSelected = { selected ->
                            if (pickVisit == null) scrolls.featuredKey = selected
                            else if (featured.any { it.key == selected }) pickVisit.selectedKey = selected
                        },
                        onOpenScores = { entry -> if (active) onScores(entry.discoveryItem) },
                        onOpen = { entry -> openCard(entry.discoveryItem) }, frame = frame, workActions = workActions,
                        restore = target?.takeIf { it.itemKey in featuredKeys },
                        onRestored = ::finishReturn,
                        onResume = onResumeFeatured?.let { resume ->
                            { entry ->
                                if (active && resume(entry)) saveReturn(entry.discoveryItem)
                            }
                        }, pendingCount = if (reserveFeatured) FEATURED_PREVIEW else 0)
                }
            }
            if (catalogueHeader != null) item(key = "discovery-heading", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.sceneArrival(headerArrival, 0)) {
                    catalogueHeader(gridWidth)
                }
            }
            if (showFeedError && feed != null) item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                val listName = when (key) {
                    animeDiscoveryFeedKey(AnimeDiscoveryTab.HOME) -> "发现"
                    animeDiscoveryFeedKey(AnimeDiscoveryTab.SEASON) -> animeDiscoverySeasonTitle(feed.query) + "番单"
                    animeDiscoveryFeedKey(AnimeDiscoveryTab.CALENDAR) -> "番表"
                    animeDiscoveryFeedKey(AnimeDiscoveryTab.RANKING) -> "番剧榜单"
                    "personal" -> "推荐目录"
                    else -> "标签番剧"
                }
                val provider = if (feed.query.combined) "" else animeDiscoveryProviderLabel(feed.query.provider) + " · "
                val timestamp = feed.fetchedAt?.let { formatInstantMillis(it, "MM-dd HH:mm") }
                val reason = feed.accessMessage()
                val status = when {
                    reason != null -> provider + reason + when {
                        feed.retryScheduled -> " · 将自动重试"
                        feed.items.isNotEmpty() -> " · 保留上次结果"
                        else -> ""
                    }
                    feed.retryScheduled -> "${provider}等待自动重试 · 第 ${feed.retryAttempt} 次"
                    feed.items.isNotEmpty() -> "${provider}暂未更新，保留上次结果"
                    else -> "$provider${listName}暂未载入"
                }
                val detail = listOfNotNull(feed.error,
                    timestamp?.let { "当前内容更新于 $it" }).joinToString("\n")
                AnimeDiscoveryInlineStatus(status, onRetry.takeIf { active && !feed.loading },
                    retryLabel = if (feed.retryScheduled) "立即重试" else "重试", detail = detail, networkRetry = true,
                    failedFeed = feed, onReconnect = onReconnect)
            }
            if (feed != null && hasScopedErrors && feed.moreError == null) item(
                key = "partial", span = { GridItemSpan(maxLineSpan) }) {
                AnimeDiscoveryPartialStatus(feed, onRetry.takeIf { active && !feed.loading && !feed.loadingMore })
            }
            if (feed == null || feed.items.isEmpty()) {
                if (feed?.error == null && !hasScopedErrors) {
                    if (feed == null || feed.loading || feed.page == 0) {
                        item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                            AnimeQuietLabel(if (pickVisit != null) "正在整理推荐" else if ((feed?.retryAttempt ?: 0) > 0) "正在重新载入番剧" else "正在载入番剧",
                                Modifier.padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        items((columns * 2).coerceIn(3, 8), key = { "pending-poster:$it" },
                            contentType = { "pending-poster" }) {
                            AnimeDiscoveryPlaceholder(list = columns == 1)
                        }
                    } else if (pickVisit == null) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        val narrowCalendar = feed.query.calendar && feed.query.weekday != null
                        val homeFilters = key == animeDiscoveryFeedKey(AnimeDiscoveryTab.HOME) &&
                            feed.query.catalogueFilters().isNotEmpty()
                        val reset = when {
                            !active -> null
                            narrowCalendar -> onShowFullWeek
                            homeFilters || feed.query.selectedTags.isNotEmpty() -> onClearTag
                            else -> null
                        }
                        AnimeDiscoveryInlineStatus(when {
                            feed.hasMore -> "本页暂无匹配的番剧"
                            narrowCalendar -> "这一天暂无放送条目"
                            feed.query.calendar -> "本周暂无放送条目"
                            else -> "没有符合当前条件的番剧"
                        }, reset, retryLabel = when {
                            narrowCalendar -> "查看全周"
                            homeFilters -> "清除筛选"
                            else -> "清除标签"
                        }, showIssue = false)
                    }
                }
            } else if (fullWeek) {
                var offset = 0
                calendarDays.forEachIndexed { sectionIndex, (day, shows) ->
                    val start = offset
                    offset += shows.size
                    item(key = "weekday:$day", span = { GridItemSpan(maxLineSpan) }) {
                        // A date heading belongs to the works below it, not the end of the previous day.
                        Box(Modifier.fillMaxWidth().padding(top = if (sectionIndex == 0) 0.dp else 8.dp)) {
                            AnimeDiscoverySectionHeading(
                                if (day in 1..7) animeBroadcastDateLabel(day, calendarDate) else "放送日期待定",
                                if (day == calendarDate?.dayOfWeek?.isoDayNumber) "今天 · ${shows.size} 部" else "${shows.size} 部")
                        }
                    }
                    itemsIndexed(shows, key = { _, it -> it.key }, contentType = { _, _ -> "anime-work" }) { index, item ->
                        AnimeDiscoveryCard(item, feed.query, modifier = enterWork(start + index).then(cardFocus(item)),
                            list = columns == 1, showPoster = hasCalendarArtwork, fitsSecondFact = fitsSecondFact,
                            active = active, loadArtwork = artwork.shows(item.key), progress = item.subject?.let { partial[it.id] },
                            onScores = onScores.takeIf { active },
                            workActions = workActions.takeIf { active },
                            onOpen = { openCard(item) })
                    }
                }
            } else {
                val weekday = feed.query.weekday
                if (feed.query.calendar && weekday != null && weekday in 1..7) item(
                    key = "weekday:$weekday", span = { GridItemSpan(maxLineSpan) }) {
                    AnimeDiscoverySectionHeading(animeBroadcastDateLabel(weekday, calendarDate),
                        if (weekday == calendarDate?.dayOfWeek?.isoDayNumber) "今天 · ${works.size} 部" else "${works.size} 部",
                        refreshing = feed.loading)
                }
                itemsIndexed(works, key = { _, it -> it.key }, contentType = { _, _ -> "anime-work" }) { index, item ->
                    AnimeDiscoveryCard(item, feed.query, modifier = enterWork(index).then(cardFocus(item)), list = columns == 1,
                        pickReason = pickReasons[item.key], loadArtwork = artwork.shows(item.key),
                        ranking = key == animeDiscoveryFeedKey(AnimeDiscoveryTab.RANKING),
                        showPoster = hasCalendarArtwork, onScores = onScores.takeIf { active }, fitsSecondFact = fitsSecondFact,
                        active = active, progress = item.subject?.let { partial[it.id] },
                        workActions = workActions.takeIf { active },
                        onOpen = { openCard(item) })
                }
            }
            if (feed != null && hasScopedErrors && feed.moreError != null) item(
                key = "partial-more", span = { GridItemSpan(maxLineSpan) }) {
                AnimeDiscoveryPartialStatus(feed, onRetry.takeIf { active && !feed.loading && !feed.loadingMore })
            }
            if (feed?.moreError != null && !hasScopedErrors && !recovering) item(key = "more-error", span = { GridItemSpan(maxLineSpan) }) {
                val provider = if (combined) "" else animeDiscoveryProviderLabel(feed.query.provider) + " · "
                val reason = feed.accessMessage()
                AnimeDiscoveryInlineStatus(if (reason != null) "${provider}第 ${feed.page.toLong() + 1} 页 · $reason" +
                    (if (feed.retryScheduled) " · 将自动重试" else "")
                    else if (feed.retryScheduled) "${provider}下一页将自动重试 · 第 ${feed.retryAttempt} 次"
                    else if (combined) "下一页暂未载入" else "${provider}第 ${feed.page.toLong() + 1} 页暂未载入",
                    onRetry.takeIf { active && !feed.loadingMore },
                    retryLabel = if (feed.retryScheduled) "立即重试" else "重试本页", detail = feed.moreError,
                    networkRetry = true, failedFeed = feed, onReconnect = onReconnect)
            }
            if (feed != null && (feed.hasMore || feed.loadingMore) &&
                (combined || feed.moreError == null && feed.error == null)) item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                if (desktop || hasScopedErrors || feed.moreError != null || feed.items.isEmpty()) MotionTextButton(onClick = onMore,
                    enabled = active && !feed.loading && !feed.loadingMore,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(if (feed.loadingMore) "正在加载" else if (feed.items.isEmpty()) "继续查找" else "加载更多")
                } else Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                    BottomPullLoadIndicator(pull, Modifier.size(32.dp))
                }
            }
        }
        }
        if (desktop) DesktopVerticalScrollbar(scroll,
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp))
    }
    }
    }
}

@Composable
private fun AnimeDiscoveryPlaceholder(list: Boolean) {
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = .10f)
    val poster = Modifier.background(surface, RoundedCornerShape(10.dp))
    val lines: @Composable () -> Unit = {
        Spacer(Modifier.fillMaxWidth(.80f).height(8.dp).background(ink, RoundedCornerShape(4.dp)))
        Spacer(Modifier.fillMaxWidth(.46f).height(6.dp).background(ink, RoundedCornerShape(3.dp)))
    }
    if (list) Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.size(58.dp, 84.dp).then(poster))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { lines() }
    } else Column(Modifier.fillMaxWidth().clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Spacer(Modifier.fillMaxWidth().aspectRatio(2f / 3f).then(poster))
        lines()
    }
}

@Composable
internal fun AnimeDiscoveryLoading(label: String) {
    Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
        // The owner supplies the actual operation label; there is no measured progress bar.
        AnimeQuietLabel(label)
    }
}

private val animeWeekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

@Composable
private fun animeCalendarToday(active: Boolean) = rememberAnimeCalendar(active).first

private fun currentAnimeCalendar(): Pair<LocalDate, TimeZone> {
    val zone = TimeZone.currentSystemDefault()
    return Instant.fromEpochMilliseconds(wallTimeMillis()).toLocalDateTime(zone).date to zone
}

/** Date labels, range boundaries and groupings use the same local clock. No source polling. */
@Composable
internal fun rememberAnimeCalendar(active: Boolean): Pair<LocalDate, TimeZone> {
    val resumed = active && LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    return key(resumed) {
        val initial = remember { currentAnimeCalendar() }
        val calendar by produceState(initial) {
            while (resumed) {
                delay(60_000L)
                value = currentAnimeCalendar()
            }
        }
        calendar
    }
}

private fun LocalDate.animeWeekStart(): LocalDate = minusDays((dayOfWeek.isoDayNumber - 1).toLong())

private fun animeBroadcastDateLabel(day: Int, today: LocalDate?): String {
    val weekday = animeWeekdays[day - 1]
    val date = today?.animeWeekStart()?.plusDays((day - 1).toLong()) ?: return weekday
    return "$weekday · ${date.monthNumber}/${date.dayOfMonth}"
}

private class AnimeAppliedFilter(val label: String, val without: () -> AnimeDiscoveryQuery)

private fun AnimeDiscoveryQuery.catalogueFilters(includePeriod: Boolean = true): List<AnimeAppliedFilter> = buildList {
    if (includePeriod && year != null) {
        add(AnimeAppliedFilter(animeDiscoverySeasonTitle(this@catalogueFilters)) { copy(year = null, season = null) })
    }
    if (region.isNotBlank()) add(AnimeAppliedFilter(if (region == "大陆") "中国大陆" else region) { copy(region = "") })
    format?.let { type -> add(AnimeAppliedFilter(animeDiscoveryFormatLabel(type)) { copy(format = null) }) }
    val selected = selectedTags
    selected.forEach { tag ->
        add(AnimeAppliedFilter(animeDiscoveryTagLabel(provider, tag)) { withTags(selected - tag) })
    }
}

private fun AnimeDiscoveryQuery.clearCatalogueFilters(keepPeriod: Boolean = false): AnimeDiscoveryQuery =
    withTags(emptyList()).copy(year = year.takeIf { keepPeriod }, season = season.takeIf { keepPeriod },
        region = "", format = null)

/** Removing one restriction never resets the selected provider, sorting or another label. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimeAppliedFilters(filters: List<AnimeAppliedFilter>, enabled: Boolean, onEdit: () -> Unit,
    onConfigure: (AnimeDiscoveryQuery) -> Unit, onReset: () -> Unit) {
    if (filters.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        filters.take(3).forEach { filter ->
            Row(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = "移除筛选条件") {
                    onConfigure(filter.without())
                }, verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.background(colors.secondaryContainer, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(filter.label, Modifier.weight(1f, fill = false), color = colors.onSecondaryContainer,
                        style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.Close, null, Modifier.size(14.dp), tint = colors.onSecondaryContainer)
                }
            }
        }
        if (filters.size > 3) MotionTextButton(onClick = onEdit, enabled = enabled,
            modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text("另 ${filters.size - 3} 项")
        }
        if (filters.size > 1) MotionTextButton(onClick = onReset, enabled = enabled,
            modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text("全部清除")
        }
    }
}

@Composable
private fun AnimeDiscoveryPartialStatus(feed: AnimeDiscoveryFeed, onRetry: (() -> Unit)?) {
    val paging = feed.moreError != null
    val source = feed.sourceErrors.keys.singleOrNull()
    val reason = feed.accessMessage()
    val phase = when {
        source != null && reason != null -> "${animeDiscoveryProviderLabel(source)} · $reason"
        paging -> "部分资料来源续页未完成"
        else -> "${feed.sourceErrors.size} 个资料来源暂未更新"
    }
    val status = if (feed.items.isEmpty()) phase else "$phase · 现有条目仍可浏览"
    val detail = feed.sourceErrors.entries.joinToString("\n") { (source, error) ->
        "${animeDiscoveryProviderLabel(source)} · $error"
    }
    AnimeDiscoveryInlineStatus(status, retry = onRetry, retryLabel = if (paging) "重试" else "重试资料",
        showIssue = true, detail = detail, networkRetry = true, failedFeed = feed)
}

private fun animeDiscoverySeasonTitle(query: AnimeDiscoveryQuery): String =
    listOfNotNull(query.year?.toString(), query.season?.let(::animeSeasonLabel))
        .joinToString(" ").ifBlank { "全部季度" }

private fun animeDiscoveryConditions(query: AnimeDiscoveryQuery, includeTime: Boolean = false,
    caption: String = animeDiscoveryCaption(query)): String =
    listOfNotNull(caption,
        animeDiscoverySeasonTitle(query).takeIf { includeTime && query.year != null },
        query.selectedTags.takeIf { it.isNotEmpty() }?.joinToString(" · ") { animeDiscoveryTagLabel(query.provider, it) },
        query.region.takeIf(String::isNotBlank), query.format?.let(::animeDiscoveryFormatLabel)).joinToString(" · ")

private fun AnimeDiscoveryTab.broadcastDestination(): AnimeDiscoveryTab =
    if (this == AnimeDiscoveryTab.SEASON) AnimeDiscoveryTab.CALENDAR else this

private fun LocalDate.animeQuarterIndex(): Int = year * 4 + (monthNumber - 1) / 3

private fun AnimeDiscoveryQuery.animeQuarterIndex(): Int? =
    year?.let { year -> season?.let { year * 4 + it.ordinal } }

private fun AnimeDiscoveryQuery.withAnimeQuarter(index: Int): AnimeDiscoveryQuery =
    copy(year = index / 4, season = AnimeSeason.entries[index % 4])

private const val FirstAnimeQuarter = 4
private const val AnimeQuarterCount = 9998 * 4
private val useAnimeBroadcastDial: Boolean
    get() = platformKind == PlatformKind.ANDROID || platformKind == PlatformKind.DESKTOP

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimeBroadcastControls(activeTab: AnimeDiscoveryTab, today: LocalDate,
    seasonQuery: AnimeDiscoveryQuery?, calendarQuery: AnimeDiscoveryQuery?, active: Boolean,
    filtersOpen: Boolean, onOpenFilters: () -> Unit, onToday: () -> Unit,
    onConfigure: (AnimeDiscoveryTab, AnimeDiscoveryQuery) -> Unit, gridActions: @Composable () -> Unit,
    weekdayList: Boolean = false) {
    val current = today.animeQuarterIndex()
    val season = seasonQuery ?: AnimeDiscoveryQuery().withAnimeQuarter(current)
    val calendar = calendarQuery ?: AnimeDiscoveryQuery(calendar = true)
    val inWeek = activeTab == AnimeDiscoveryTab.CALENDAR
    val selected = if (inWeek) current else season.animeQuarterIndex()
    val enabled = active && !filtersOpen
    val motion = LocalMotionEnabled.current
    val filters = remember(season) { season.catalogueFilters(includePeriod = false) }
    val filterFocus = remember { FocusRequester() }
    var filterFocused by remember { mutableStateOf(false) }
    var returnFilterFocus by remember { mutableStateOf(false) }
    LaunchedEffect(enabled, inWeek) {
        if (!active || inWeek) returnFilterFocus = false
        else if (enabled && returnFilterFocus) {
            returnFilterFocus = false
            filterFocus.requestFocus()
        }
    }

    fun openWeek(day: Int?) {
        if (enabled && (!inWeek || calendar.weekday != day)) {
            onConfigure(AnimeDiscoveryTab.CALENDAR, calendar.copy(weekday = day))
        }
    }
    fun openQuarter(quarter: Int) {
        if (enabled) onConfigure(AnimeDiscoveryTab.SEASON, season.withAnimeQuarter(quarter))
    }
    fun selectQuarter(quarter: Int) {
        if (quarter == current) openWeek(calendar.weekday) else openQuarter(quarter)
    }

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val center = selected ?: season.year?.let { it * 4 + current % 4 } ?: current
        if (useAnimeBroadcastDial) {
            AnimeBroadcastDial("季度", "上一个季度", "下一个季度",
                noSelection = if (inWeek) "当前显示周表" else animeDiscoverySeasonTitle(season),
                pageCount = AnimeQuarterCount, anchor = (center - FirstAnimeQuarter).coerceIn(0, AnimeQuarterCount - 1),
                selectionVisible = selected != null, owner = Triple(activeTab, calendarQuery, seasonQuery),
                active = enabled, pageKey = { it + FirstAnimeQuarter }, mark = { page ->
                    val quarter = page + FirstAnimeQuarter
                    val year = quarter / 4
                    val name = animeSeasonLabel(AnimeSeason.entries[quarter % 4])
                    AnimeDialMark("$year", name, "$year 年$name" + if (quarter == current) "，本季" else "")
                }, onSelect = { selectQuarter(it + FirstAnimeQuarter) })
        } else {
            val quarters = remember(center) { (center - 1..center + 1).filter { it / 4 in 1..9998 } }
            val quarterLabels = remember(quarters) { quarters.map { animeDiscoverySeasonTitle(season.withAnimeQuarter(it)) } }
            BoxWithConstraints(Modifier.fillMaxWidth().semantics { contentDescription = "季度" }) {
                AnimeBroadcastRail(quarterLabels, quarters.indexOf(center), selected != null, maxWidth,
                    owner = Triple(activeTab, if (inWeek) calendar else season, current), enabled = enabled,
                    onSelect = { index -> selectQuarter(quarters[index]) })
            }
        }

        // Only the live weekly feed owns dated controls. A seasonal list never presents
        // a weekday selector that cannot change the works beneath it.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val weekStart = today.animeWeekStart()
                val end = weekStart.plusDays(6)
                Text(if (inWeek) "本周番表" else "季度番单", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                AnimeQuietLabel(if (inWeek)
                    "${weekStart.monthNumber}/${weekStart.dayOfMonth}–${end.monthNumber}/${end.dayOfMonth} · Bangumi"
                else listOfNotNull(animeDiscoverySeasonTitle(season).takeIf { selected == null },
                    animeDiscoveryCaption(season)).joinToString(" · "))
            }
            gridActions()
            if (!inWeek) MotionIconButton(onClick = {
                returnFilterFocus = filterFocused
                onOpenFilters()
            }, enabled = enabled && seasonQuery != null, modifier = Modifier.size(44.dp)
                .focusRequester(filterFocus).onFocusChanged { filterFocused = it.isFocused }, tooltip = "筛选季度番单") {
                Icon(if (filters.isEmpty()) Icons.Outlined.Tune else Icons.Outlined.FilterAlt,
                    "筛选季度番单", Modifier.size(19.dp))
            }
        }
        if (!inWeek) AnimeAppliedFilters(filters, enabled, onOpenFilters,
            onConfigure = { onConfigure(AnimeDiscoveryTab.SEASON, it) },
            onReset = { onConfigure(AnimeDiscoveryTab.SEASON, season.clearCatalogueFilters(keepPeriod = true)) })
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (inWeek) {
                if (calendar.weekday != today.dayOfWeek.isoDayNumber)
                    AnimeBroadcastAction("回到今天", enabled, onToday)
                if (calendar.weekday != null) AnimeBroadcastAction("查看全周", enabled) { openWeek(null) }
                AnimeBroadcastAction("看本季番单", enabled) { openQuarter(current) }
            } else if (selected == current) {
                AnimeBroadcastAction("查看本周番表", enabled) { openWeek(calendar.weekday) }
            } else {
                AnimeBroadcastAction("回到本季", enabled) { openWeek(calendar.weekday) }
            }
        }
        // Retain the dated controls through exit and reverse the same height on return.
        // Only the live weekly feed can receive input, including during a partial exit.
        AnimatedVisibility(visible = inWeek,
            modifier = Modifier.fillMaxWidth().motionInputGate(enabled && inWeek),
            enter = expandVertically(
                animationSpec = if (motion) spring(MangaMotion.PanelDamping, MangaMotion.PanelStiffness) else snap(),
                expandFrom = Alignment.Bottom),
            exit = shrinkVertically(
                animationSpec = if (motion) spring(MangaMotion.PanelDamping, MangaMotion.PanelStiffness) else snap(),
                shrinkTowards = Alignment.Bottom), label = "broadcast-week") {
            if (weekdayList) AnimeDesktopWeekdays(today, calendar.weekday, enabled && inWeek, ::openWeek)
            else if (useAnimeBroadcastDial) AnimeWeeklyDial(today, calendar, enabled && inWeek, ::openWeek)
            else AnimeWeeklyDays(today, calendar.weekday, enabled && inWeek, ::openWeek)
        }
    }
}

@Composable
private fun AnimeBroadcastAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    MotionTextButton(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 44.dp),
        contentPadding = PaddingValues(horizontal = 8.dp)) { Text(label) }
}

private class BroadcastRailRelease(val position: Float, val anchor: Int, val select: Boolean,
    val fromDrag: Boolean = false)

/** Adopted fluid tabs: a single horizontal recognizer and an indicator that follows the finger. */
@Composable
private fun AnimeBroadcastRail(labels: List<String>, selected: Int, selectionVisible: Boolean,
    width: Dp, owner: Any, enabled: Boolean, onSelect: (Int) -> Unit,
    height: Dp = 48.dp, itemContent: (@Composable (Int, Boolean, Color) -> Unit)? = null) {
    val direction = LocalLayoutDirection.current
    val motion = LocalMotionEnabled.current
    val feedback = rememberFeelFeedback()
    val latest by rememberUpdatedState(onSelect)
    val position = remember(owner, selected, width, enabled, direction, motion) { mutableStateOf<Float?>(null) }
    var release by remember(owner, selected, width, enabled, direction, motion) { mutableStateOf<BroadcastRailRelease?>(null) }
    LaunchedEffect(owner, selected, width, enabled, direction, motion, release) {
        val settling = release ?: return@LaunchedEffect
        val spec = if (motion) spring<Float>(dampingRatio = MangaMotion.TabLeadingDamping,
            stiffness = MangaMotion.TabLeadingStiffness) else snap<Float>()
        Animatable(settling.position).animateTo(settling.anchor.toFloat(), animationSpec = spec) {
            if (release === settling) position.value = value
        }
        if (release !== settling || !enabled) return@LaunchedEffect
        if (settling.select && (!selectionVisible || settling.anchor != selected)) {
            if (settling.fromDrag) feedback.perform(FeelEvent.Selection)
            latest(settling.anchor)
            // Keep the thumb on its anchor until the native query replaces this owner.
        } else position.value = null
        release = null
    }
    val gesture = if (enabled) Modifier.pointerInput(owner, selected, width, direction, motion, labels.size) {
        fun anchorAt(x: Float): Float {
            val fraction = x / size.width.coerceAtLeast(1)
            val logical = if (direction == LayoutDirection.Rtl) 1f - fraction else fraction
            return (logical * labels.size - .5f).coerceIn(0f, labels.lastIndex.toFloat())
        }
        try {
            detectHorizontalDragGestures(
                onDragStart = { release = null; position.value = anchorAt(it.x) },
                onHorizontalDrag = { change, _ -> position.value = anchorAt(change.position.x) },
                onDragCancel = { position.value?.let { release = BroadcastRailRelease(it, selected, false) } },
                onDragEnd = { position.value?.let {
                    release = BroadcastRailRelease(it, it.roundToInt().coerceIn(labels.indices), true, fromDrag = true)
                } },
            )
        } finally {
            release = null
            position.value = null
        }
    } else Modifier
    MotionTabs(selected, labels, onSelect = { index ->
        if (enabled && (!selectionVisible || index != selected)) {
            release = BroadcastRailRelease(position.value ?: selected.toFloat(), index, true)
        } else {
            release = null
            position.value = null
        }
    }, modifier = Modifier.width(width).motionInputGate(enabled).then(gesture),
        treatment = MotionTabTreatment.Soft, fullWidthIndicator = true, controlHeight = height,
        track = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .9f),
        selectionVisible = selectionVisible, scrubPosition = position, itemContent = itemContent)
}

@Composable
private fun AnimeWeeklyDial(today: LocalDate, calendar: AnimeDiscoveryQuery, active: Boolean, onSelect: (Int) -> Unit) {
    val weekStart = today.animeWeekStart()
    val days = remember(weekStart) { animeWeekdays.indices.map { weekStart.plusDays(it.toLong()) } }
    AnimeBroadcastDial("本周日期", "前一天", "后一天", noSelection = "当前显示全周",
        pageCount = days.size, anchor = ((calendar.weekday ?: today.dayOfWeek.isoDayNumber) - 1).coerceIn(days.indices),
        selectionVisible = calendar.weekday != null, owner = weekStart to calendar, active = active,
        pageKey = { days[it].toString() }, mark = { index ->
            val date = days[index]
            val weekday = animeWeekdays[index]
            AnimeDialMark(weekday + if (date == today) " · 今" else "", "${date.monthNumber}/${date.dayOfMonth}",
                "${date.monthNumber}月${date.dayOfMonth}日 $weekday" + if (date == today) "，今天" else "")
        }, onSelect = { index ->
            if (localToday().animeWeekStart() == weekStart) onSelect(index + 1)
        })
}

@Composable
private fun AnimeDesktopWeekdays(today: LocalDate, selected: Int?, enabled: Boolean, onChoose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val monday = today.animeWeekStart()
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        animeWeekdays.forEachIndexed { index, label ->
            val day = monday.plusDays(index.toLong())
            val chosen = selected == index + 1
            val interaction = remember(day) { MutableInteractionSource() }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                .then(if (chosen) Modifier.background(colors.secondaryContainer) else Modifier)
                .motionPress(interaction, enabled = enabled, pressedScale = .99f)
                .selectable(chosen, interaction, indication = null, enabled = enabled, role = Role.RadioButton,
                    onClick = { if (!chosen && localToday().animeWeekStart() == monday) onChoose(index + 1) })
                .heightIn(min = 37.dp).padding(horizontal = 12.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
                if (day == today) Text("今天", style = MaterialTheme.typography.labelSmall, color = colors.primary)
                Text("${day.monthNumber} / ${day.dayOfMonth}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AnimeWeeklyDays(today: LocalDate, selectedDay: Int?, active: Boolean, onSelect: (Int?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val todayIndex = today.dayOfWeek.isoDayNumber - 1
    val weekStart = today.animeWeekStart()
    val days = remember(weekStart) { animeWeekdays.indices.map { weekStart.plusDays(it.toLong()) } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val minimum = maxOf(44.dp, 27.dp * density.fontScale + 10.dp) * days.size
        val selectedIndex = selectedDay?.minus(1) ?: todayIndex
        val height = maxOf(58.dp, 38.dp * density.fontScale + 12.dp)
        val labels = remember(days) { days.map { it.dayOfMonth.toString() } }
        val selectDay: (Int) -> Unit = { if (active && selectedDay != it + 1) onSelect(it + 1) }
        val dayCell: @Composable (Int, Boolean, Color) -> Unit = { index, isSelected, color ->
            val date = days[index]
            val isToday = index == todayIndex
            Column(Modifier.clearAndSetSemantics {
                contentDescription = "${date.monthNumber}月${date.dayOfMonth}日 ${animeWeekdays[index]}" +
                    if (isToday) "，今天" else ""
            }, horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(animeWeekdays[index], style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(labels[index], style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = if (isToday) colors.onSurface else color, maxLines = 1,
                        fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal)
                    if (isToday) Spacer(Modifier.size(5.dp).background(colors.primary, RoundedCornerShape(50)))
                }
            }
        }
        if (minimum <= maxWidth) {
            AnimeBroadcastRail(labels, selectedIndex, selectedDay != null, maxWidth, weekStart to selectedDay,
                enabled = active, onSelect = selectDay, height = height, itemContent = dayCell)
        } else {
            // With no day filter the rail points at today for orientation only. The compact
            // picker must still allow choosing today, and distinguish it from the full week.
            val choices = remember(days, todayIndex) {
                listOf("本周全部") + days.mapIndexed { index, date ->
                    "${animeWeekdays[index]} · ${date.monthNumber}月${date.dayOfMonth}日" +
                        if (index == todayIndex) " · 今天" else ""
                }
            }
            ChoiceMenu(choices, selectedDay ?: 0, { if (active) onSelect(it.takeUnless { day -> day == 0 }) },
                active, Modifier.fillMaxWidth(), height = height)
        }
    }
}

private val rankingProviders = listOf(
    AnimeDiscoveryProvider.DOUBAN, AnimeDiscoveryProvider.BANGUMI, AnimeDiscoveryProvider.ANILIST)

@Composable
private fun AnimeRankingProviderBar(provider: AnimeDiscoveryProvider, columnPreference: Int?, active: Boolean,
    topInset: Dp, inRail: Boolean, onSelect: (AnimeDiscoveryProvider) -> Unit) {
    val labels = remember { rankingProviders.map(::animeDiscoveryProviderLabel) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = topInset + 4.dp).motionInputGate(active)) {
        val inset = if (inRail) 0.dp else animeDiscoveryInset(maxWidth, columnPreference, animeDiscoveryColumns(maxWidth, columnPreference))
        AnimeRankingTabs("分站榜单", labels, rankingProviders.indexOf(provider), active,
            Modifier.padding(horizontal = inset), primary = true) { onSelect(rankingProviders[it]) }
    }
}

// The same three targets stay aligned when the results switch to a narrow side rail.
@Composable
private fun AnimeRankingTabs(title: String, labels: List<String>, selected: Int, enabled: Boolean,
    modifier: Modifier = Modifier, primary: Boolean = false, onSelect: (Int) -> Unit) {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val colors = MaterialTheme.colorScheme
    val ink = if (primary) colors.primary else colors.onSurface
    val minimum = animeTabWidth(labels, 14.sp)
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        SectionTabViewport(selected, labels, minimum,
            Modifier.widthIn(max = 440.dp * scale).fillMaxWidth().semantics { paneTitle = title }, enabled,
            choose = onSelect, overflowInk = ink, overflowHeight = maxOf(44.dp, 30.dp * scale)) { width ->
            MotionTabs(selected, labels, onSelect, Modifier.width(width),
                treatment = if (primary) MotionTabTreatment.Underline else MotionTabTreatment.Soft,
                controlHeight = maxOf(44.dp, 30.dp * scale), fontSize = 14.sp, enabled = enabled,
                foreground = ink, muted = colors.onSurfaceVariant,
                indicator = if (primary) ink else colors.surfaceContainerHigh,
                selectedFontWeight = FontWeight.SemiBold, unselectedFontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun AnimeDiscoveryControls(tab: AnimeDiscoveryTab, query: AnimeDiscoveryQuery, loaded: Int, active: Boolean,
    filtersOpen: Boolean, inRail: Boolean, onOpenFilters: () -> Unit, onConfigure: (AnimeDiscoveryQuery) -> Unit,
    gridActions: @Composable () -> Unit) {
    val trigger = remember { FocusRequester() }
    var triggerFocused by remember { mutableStateOf(false) }
    var returnFocus by remember { mutableStateOf(false) }
    val controlsActive = active && !filtersOpen
    val colors = MaterialTheme.colorScheme
    val ranking = tab == AnimeDiscoveryTab.RANKING
    val filters = remember(query) { query.catalogueFilters() }
    val filterName = if (ranking) "筛选榜单" else "筛选与排序"
    val filterLabel = if (filters.isEmpty()) filterName else "$filterName，已选 ${filters.size} 项"
    fun openFilters() {
        returnFocus = triggerFocused
        onOpenFilters()
    }
    LaunchedEffect(active, filtersOpen) {
        if (!active) {
            returnFocus = false
        } else if (!filtersOpen && returnFocus) {
            returnFocus = false
            trigger.requestFocus()
        }
    }

    val buttons: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            gridActions()
            MotionIconButton(onClick = ::openFilters, enabled = controlsActive, modifier = Modifier.size(44.dp)
                .focusRequester(trigger).onFocusChanged { triggerFocused = it.isFocused }, tooltip = filterLabel) {
                Icon(if (filters.isEmpty()) Icons.Outlined.Tune else Icons.Outlined.FilterAlt,
                    filterLabel, Modifier.size(19.dp), tint = if (filters.isEmpty()) colors.onSurfaceVariant else colors.primary)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val count = loaded.takeIf { it > 0 }?.let { "$it 部" }
        if (ranking) {
            val orders = remember(query.provider) { animeDiscoveryOrders(query.provider) }
            val labels = remember(query.provider) { orders.map { animeRankingOrderLabel(query.provider, it) } }
            val choose: (Int) -> Unit = { index ->
                if (orders[index] != query.order) onConfigure(query.copy(order = orders[index]))
            }
            if (inRail) {
                DiscoveryHeading("榜单", detail = count, action = buttons)
                AnimeRankingTabs("榜单排序", labels, orders.indexOf(query.order), controlsActive, onSelect = choose)
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val showCount = maxWidth >= 600.dp * scale
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AnimeRankingTabs("榜单排序", labels, orders.indexOf(query.order), controlsActive,
                            modifier = Modifier.weight(1f), onSelect = choose)
                        if (showCount && count != null) AnimeQuietLabel(count)
                        buttons()
                    }
                }
            }
        } else DiscoveryHeading(animeDiscoveryCaption(query), detail = count, action = buttons)
        AnimeAppliedFilters(filters, controlsActive, ::openFilters, onConfigure,
            onReset = { onConfigure(query.clearCatalogueFilters()) })
    }
}

internal fun animeRankingOrderLabel(provider: AnimeDiscoveryProvider, order: AnimeDiscoveryOrder): String = when {
    order == AnimeDiscoveryOrder.RANK -> "站内排名"
    order == AnimeDiscoveryOrder.TRENDING -> "近期趋势"
    provider == AnimeDiscoveryProvider.BANGUMI && order == AnimeDiscoveryOrder.POPULARITY -> "热度"
    else -> animeDiscoveryOrderLabel(order)
}

private fun animeDiscoveryFilterOrderLabel(order: AnimeDiscoveryOrder): String = when (order) {
    AnimeDiscoveryOrder.RANK -> "Bangumi 评分榜"
    AnimeDiscoveryOrder.TRENDING -> "AniList 趋势"
    else -> animeDiscoveryOrderLabel(order)
}

@Composable
private fun AnimeDiscoveryChoice(label: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    MotionTextButton(onClick = onSelect, enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp).semantics { this.selected = selected; role = Role.RadioButton },
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (selected) colors.surfaceContainerHigh else Color.Transparent,
            contentColor = if (selected) colors.onSurface else colors.onSurfaceVariant),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
        // Reserve the mark's space, so a quick selection does not move the other hit targets.
        Box(Modifier.size(13.dp)) {
            if (selected) Icon(Icons.Outlined.Check, null, Modifier.fillMaxSize())
        }
        Text(label, Modifier.padding(start = 4.dp), fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
    }
}

internal fun animeDiscoveryTagInput(provider: AnimeDiscoveryProvider, draft: String): String? {
    val term = draft.trim().takeIf { it.isNotEmpty() && it.length <= 80 && it.none { char -> char.isISOControl() } } ?: return null
    return when (provider) {
        AnimeDiscoveryProvider.BANGUMI -> term
        AnimeDiscoveryProvider.DOUBAN -> animeDoubanGenreLabels.firstOrNull { it == term }
        AnimeDiscoveryProvider.ANILIST -> animeDiscoveryGenreLabels.entries.firstOrNull {
            it.key.equals(term, true) || it.value.equals(term, true)
        }?.key
    }
}

internal fun animeDiscoveryTagLabel(provider: AnimeDiscoveryProvider, tag: String): String =
    if (provider == AnimeDiscoveryProvider.ANILIST) animeDiscoveryGenreLabels[tag] ?: tag.removePrefix("tag:") else tag

private fun animeDiscoveryFormatLabel(format: AnimeDiscoveryFormat): String = when (format) {
    AnimeDiscoveryFormat.SERIES -> "剧集"
    AnimeDiscoveryFormat.MOVIE -> "电影"
    AnimeDiscoveryFormat.SPECIAL -> "特别篇"
    AnimeDiscoveryFormat.SHORT -> "短片"
}

/** Choices expand into real rows instead of hiding labels beyond a horizontal viewport. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> AnimeFilterChoices(options: List<T>, selected: T?, label: (T) -> String,
    enabled: Boolean = true, onSelect: (T) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { option ->
            AnimeDiscoveryChoice(label(option), selected == option, enabled = enabled) { onSelect(option) }
        }
    }
}

@Composable
private fun AnimeFilterGroup(title: String, fullWidth: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val window = LocalMangaWindow.current
    val inline = platformKind == PlatformKind.DESKTOP && !fullWidth && window.width >= 440.dp * window.fontScale
    val label: @Composable (Modifier) -> Unit = { modifier ->
        Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold)
    }
    if (inline) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        label(Modifier.width(74.dp * window.fontScale).padding(top = 13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
    } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        label(Modifier)
        content()
    }
}

@Composable
private fun ColumnScope.AnimeFilterBody(desktop: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll)
            .padding(top = 6.dp, end = if (desktop) 10.dp else 0.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (desktop) 6.dp else 12.dp), content = content)
        if (desktop) Box(Modifier.matchParentSize()) {
            DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
private fun AnimeFilterDisclosure(label: String, expanded: Boolean, onClick: () -> Unit) {
    MotionTextButton(onClick = onClick, modifier = Modifier.heightIn(min = 44.dp)
        .semantics { stateDescription = if (expanded) "已展开" else "已收起" },
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
        Text(label, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(3.dp))
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
    }
}

@Composable
private fun AnimeDiscoveryFilterPanel(tab: AnimeDiscoveryTab, query: AnimeDiscoveryQuery,
    controller: AnimeController, backdrop: HazeState, rememberedOptions: (AnimeDiscoveryProvider) -> AnimeDiscoveryQuery?,
    onDismiss: () -> Unit, onConfigure: (AnimeDiscoveryQuery) -> Unit) {
    val seasonal = tab == AnimeDiscoveryTab.SEASON
    val ranking = tab == AnimeDiscoveryTab.RANKING
    var provider by remember { mutableStateOf(query.provider) }
    var sourceOptionsVisible by remember { mutableStateOf(false) }
    var year by remember { mutableStateOf(query.year?.toString().orEmpty()) }
    var season by remember { mutableStateOf(query.season) }
    var tags by remember { mutableStateOf(query.selectedTags) }
    var tagQuery by remember(provider) { mutableStateOf("") }
    var order by remember { mutableStateOf(query.order) }
    var region by remember { mutableStateOf(query.region) }
    var format by remember { mutableStateOf(query.format) }
    var error by remember { mutableStateOf<String?>(null) }
    val draftOptions = remember { mutableMapOf<AnimeDiscoveryProvider, AnimeDiscoveryQuery>() }
    val colors = MaterialTheme.colorScheme
    val orders = animeDiscoveryOrders(provider)
    val defaultOrder = if (ranking) defaultAnimeRankingQuery(provider).order else AnimeDiscoveryOrder.POPULARITY
    val currentYear = localToday().year
    val quickYears = listOf("", currentYear.toString(), (currentYear - 1).toString())
    var otherYearVisible by remember { mutableStateOf(false) }

    fun selectProvider(next: AnimeDiscoveryProvider) {
        if (next == provider) return
        draftOptions[provider] = query.withTags(tags).copy(provider = provider, year = year.toIntOrNull(), season = season,
            order = order, region = region, format = format, combined = false)
        val previous = draftOptions[next] ?: rememberedOptions(next)
        val nextOrders = animeDiscoveryOrders(next)
        order = previous?.order?.takeIf { it in nextOrders } ?: nextOrders.first()
        year = previous?.year?.toString().orEmpty()
        otherYearVisible = false
        season = previous?.season?.takeUnless { next == AnimeDiscoveryProvider.DOUBAN }
        tags = previous?.selectedTags.orEmpty()
        region = previous?.region?.takeIf { next == AnimeDiscoveryProvider.DOUBAN }.orEmpty()
        format = previous?.format?.takeIf { next == AnimeDiscoveryProvider.DOUBAN }
        provider = next
        error = null
    }

    val externalOrder = ranking || tab == AnimeDiscoveryTab.HOME
    val scope = if (tab == AnimeDiscoveryTab.HOME) {
        val count = tags.size + listOf(year.isNotBlank(), region.isNotBlank(), format == AnimeDiscoveryFormat.MOVIE).count { it }
        listOfNotNull(animeDiscoveryProviderLabel(provider), animeDiscoveryFormatLabel(format ?: AnimeDiscoveryFormat.SERIES),
            "已选 $count 项".takeIf { count > 0 }).joinToString(" · ")
    } else listOfNotNull(animeDiscoveryProviderLabel(provider), animeRankingOrderLabel(provider, order).takeIf { ranking },
        year.takeIf(String::isNotBlank)?.let { "${it} 年" },
        season?.takeUnless { provider == AnimeDiscoveryProvider.DOUBAN }?.let(::animeSeasonLabel)).joinToString(" · ")
    val clearAvailable = year.isNotEmpty() || season != null || tags.isNotEmpty() || tagQuery.isNotEmpty() ||
        region.isNotEmpty() || format != null && (tab != AnimeDiscoveryTab.HOME || format != AnimeDiscoveryFormat.SERIES) ||
        (!externalOrder && order != defaultOrder)

    val desktop = platformKind == PlatformKind.DESKTOP
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop, containerColor = colors.surface) { dismiss ->
        val acceptsCallbacks = LocalMotionSheetAcceptsCallbacks.current
        Column(Modifier.fillMaxWidth().heightIn(max = if (desktop) 672.dp else 580.dp).imePadding()
            .padding(horizontal = 18.dp).padding(top = if (desktop) 10.dp else 0.dp)
            .semantics { paneTitle = "番剧筛选" }) {
            AnimeSectionTitle(if (externalOrder) "筛选番剧" else "筛选与排序",
                scope, action = {
                    MotionIconButton(onClick = dismiss, modifier = Modifier.size(if (desktop) 36.dp else 48.dp), tooltip = "关闭筛选") {
                        Icon(Icons.Outlined.Close, "关闭筛选", Modifier.size(20.dp))
                    }
                })
            AnimeFilterBody(desktop) {
                if (!externalOrder) AnimeFilterGroup("排序") {
                    AnimeFilterChoices(orders, order, ::animeDiscoveryFilterOrderLabel) { order = it }
                }
                if (provider == AnimeDiscoveryProvider.DOUBAN) {
                    AnimeFilterGroup("地区") {
                        AnimeFilterChoices(listOf("", "日本", "大陆"), region, {
                            when (it) { "" -> "全部"; "大陆" -> "中国大陆"; else -> it }
                        }) { region = it }
                    }
                    AnimeFilterGroup("类型") {
                        AnimeFilterChoices(listOf(AnimeDiscoveryFormat.SERIES, AnimeDiscoveryFormat.MOVIE),
                            format ?: AnimeDiscoveryFormat.SERIES, ::animeDiscoveryFormatLabel) { format = it }
                    }
                }
                AnimeFilterGroup(if (provider == AnimeDiscoveryProvider.DOUBAN) "上映年份" else "首播年份") {
                    AnimeFilterChoices(quickYears, year, { it.ifEmpty { "全部" } }) { chosen ->
                        year = chosen
                        if (chosen.isEmpty()) season = null
                        otherYearVisible = false
                        error = null
                    }
                    val otherYearLabel = year.takeIf { it !in quickYears }?.let { "其他年份 · $it" } ?: "其他年份"
                    AnimeFilterDisclosure(otherYearLabel, otherYearVisible) { otherYearVisible = !otherYearVisible }
                    if (otherYearVisible) AnimeTextField(year, { value ->
                        if (value.length <= 4 && value.all { it in '0'..'9' }) {
                            year = value
                            if (value.isEmpty()) season = null
                            error = null
                        }
                    }, "输入年份", emptyHint = "例如 2019")
                }
                if (provider != AnimeDiscoveryProvider.DOUBAN) AnimeFilterGroup("季度") {
                    val seasons: List<AnimeSeason?> = listOf(null) + AnimeSeason.entries
                    AnimeFilterChoices(seasons, season, { it?.let(::animeSeasonLabel) ?: "全年" }) { chosen ->
                        season = chosen
                        if (chosen != null && year.isBlank()) {
                            year = quickYears[1]
                            otherYearVisible = false
                        }
                        error = null
                    }
                }
                AnimeFilterGroup(if (tags.size > 1) "标签 · 同时匹配" else "标签", fullWidth = true) {
                    AnimeTagPicker(controller, provider, tags, tagQuery, active = true,
                        maxChoicesHeight = 240.dp, onQuery = { tagQuery = it.take(80) },
                        onToggle = { tag -> tags = if (tag in tags) tags - tag else tags + tag })
                }
                if (!seasonal && !ranking && tab != AnimeDiscoveryTab.HOME) AnimeFilterGroup("资料目录") {
                    AnimeFilterDisclosure(animeDiscoveryProviderLabel(provider), sourceOptionsVisible) {
                        sourceOptionsVisible = !sourceOptionsVisible
                    }
                    if (sourceOptionsVisible) AnimeFilterChoices(AnimeDiscoveryProvider.entries,
                        provider, ::animeDiscoveryProviderLabel, onSelect = ::selectProvider)
                }
            }
            if (error != null) Text(error.orEmpty(), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = colors.error, style = MaterialTheme.typography.bodySmall)

            val clearFilters: @Composable () -> Unit = {
                MotionTextButton(enabled = clearAvailable, onClick = {
                    year = ""; season = null; tags = emptyList(); tagQuery = ""; region = ""; format = null
                    if (!externalOrder) order = defaultOrder
                    otherYearVisible = false
                    error = null
                }, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant)) {
                    Text("清除条件")
                }
            }
            val applyFilters: @Composable () -> Unit = {
                MotionButton(onClick = {
                    if (!acceptsCallbacks()) return@MotionButton
                    val parsed = year.takeIf(String::isNotEmpty)?.toIntOrNull()
                    if (year.isNotBlank() && (parsed == null || parsed !in 1..9998)) {
                        otherYearVisible = true
                        error = "请输入 1 到 9998 之间的年份"
                    } else {
                        onConfigure(query.withTags(tags).copy(provider = provider, year = parsed,
                            season = season.takeUnless { provider == AnimeDiscoveryProvider.DOUBAN },
                            order = order,
                            region = region.takeIf { provider == AnimeDiscoveryProvider.DOUBAN }.orEmpty(),
                            format = format.takeIf { provider == AnimeDiscoveryProvider.DOUBAN }, combined = false))
                        dismiss()
                    }
                }, modifier = Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(
                    containerColor = colors.onSurface, contentColor = colors.surface)) {
                    Text("应用筛选")
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                if (maxWidth < 254.dp * fontScale) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                        clearFilters()
                        applyFilters()
                    }
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    clearFilters()
                    applyFilters()
                }
            }
        }
    }
}
