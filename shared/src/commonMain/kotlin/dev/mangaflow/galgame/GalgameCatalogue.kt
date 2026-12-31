package dev.mangaflow.galgame

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.MediaSearchDraft
import dev.mangaflow.ui.dismissSearchKeyboardOnScroll
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import dev.mangaflow.ui.todayVisible
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Existing preferences contain a provider name or "all". A type is an explicit, narrower selection. */
internal class GalCatalogScope(val enabled: List<GalSource>, val name: String) {
    val provider = GalSource.entries.firstOrNull { it.name == name }
    val kind = GalSourceKind.entries.firstOrNull { it.name == name }
    val all = provider == null && kind == null
    val title = provider?.title ?: kind?.title ?: "全部来源"
    val sources = enabled.filter { (provider == null || it == provider) && (kind == null || it.kind == kind) }

    // Keep the current scope visible even when its last provider is disabled. Widening is explicit.
    val choices = buildList<Pair<String, String>> {
        if (provider != null) add(provider.name to provider.title)
        add("all" to "全部")
        for (type in GalSourceKind.entries) {
            if (kind == type || enabled.any { it.kind == type }) add(type.name to type.title)
        }
    }
}

internal data class GalBrowseBatch(
    val results: Map<GalSource, GalSourceResults> = emptyMap(),
    val pending: Set<GalSource> = emptySet(),
    val completedAt: Map<GalSource, Long> = emptyMap(),
    val routes: Map<GalSource, String> = emptyMap(),
    val acceptedAt: Map<GalSource, Long> = emptyMap(),
) {
    fun retain(allowed: Map<GalSource, String>): GalBrowseBatch {
        if (routes.all { (source, version) -> allowed[source] == version }) return this
        val current = routes.filter { (source, version) -> allowed[source] == version }
        return GalBrowseBatch(results.filterKeys { it in current }, pending.intersect(current.keys),
            completedAt.filterKeys { it in current }, current, acceptedAt.filterKeys { it in current })
    }
}
private const val GAL_BROWSE_HISTORY = 6

internal fun GalSource.routeRevision() = when (this) {
    GalSource.AUTHOR -> "local"
    GalSource.TWO_D_FAN -> DownloadRoutingStore.sourceRevision("galgame-2dfan")
    else -> DownloadRoutingStore.sourceRevision("galgame-${name.lowercase()}")
}

@Composable
internal fun rememberGalRoutes(context: PlatformContext, sources: List<GalSource>): Map<GalSource, String> {
    val routing by DownloadRoutingStore.get(context).state.collectAsState()
    return remember(routing, sources) { sources.associateWith { it.routeRevision() } }
}

/** Six working queries while visible. On a section change keep only completed, lightweight
 * public pages for Home and the current confirmed term. Never retain a job or an HTTP client. */
internal class GalCatalogueMemory {
    val history = mutableStateOf(emptyMap<String, GalBrowseBatch>())

    fun release(term: String?, freshMillis: Long) {
        val now = monotonicTimeMillis()
        val emptyProfile = GalWorkProfile()
        history.value = history.value.filterKeys { it.isEmpty() || it == term }.mapValues { (_, batch) ->
            val keep = batch.routes.filterKeys { source ->
                val page = batch.results[source] ?: return@filterKeys false
                val accepted = batch.acceptedAt[source]
                // A refresh does not invalidate the prior public page. Its original success
                // time still bounds retention, regardless of later failures or interruptions.
                source != GalSource.TOUCHGAL && source != GalSource.AUTHOR && !page.needsAuthorization && !page.accessDenied &&
                    ((page.deferred || page.retryAt != null) && page.games.isEmpty() ||
                        accepted != null && now - accepted in 0L until freshMillis) &&
                    page.games.all {
                        it.synopsis.length <= 2048 && it.directFiles.isEmpty() && it.profile == emptyProfile && it.info.screenshots.isEmpty() &&
                            '?' !in it.pageUrl && '?' !in it.cover.orEmpty() && '?' !in it.artwork.orEmpty()
                    }
            }
            batch.retain(keep).copy(pending = emptySet())
        }.filterValues { it.results.isNotEmpty() }
    }
}

/** Stable buckets preserve provider order among equally relevant results.
 * Score each title once, including alternate names from merged catalogue entries. */
private fun List<GalCatalogGroup>.rankForSearch(query: String): List<GalCatalogGroup> {
    if (query.isBlank() || size < 2) return this
    val buckets = List(4) { mutableListOf<GalCatalogGroup>() }
    fun rank(name: String) = when {
        name.equals(query, ignoreCase = true) -> 0
        name.startsWith(query, ignoreCase = true) -> 1
        name.contains(query, ignoreCase = true) -> 2
        else -> 3
    }
    for (group in this) {
        var best = 3
        for (origin in group.origins) {
            best = minOf(best, rank(origin.title))
            if (best == 0) break
            for (alias in origin.aliases) {
                best = minOf(best, rank(alias))
                if (best == 0) break
            }
            if (best == 0) break
        }
        buckets[best].add(group)
    }
    return buckets.flatten()
}

internal class GalCatalogResults(
    val providers: List<GalSource>,
    val groups: List<GalCatalogGroup>,
    val feeds: Map<GalSource, GalSourceResults>,
    val pending: Set<GalSource>,
    val slow: Set<GalSource>,
    val suggestions: List<String>,
    val offline: Boolean,
    val retry: (GalSource?, Boolean) -> Unit,
    val forget: (String?) -> Unit,
    val paused: Map<GalSource, GalRetryWindow> = emptyMap(),
) {
    val failed = feeds.filter { (provider, result) -> result.error != null && provider !in pending }
    fun bulkEligible(provider: GalSource) = provider !in pending && provider !in paused &&
        feeds[provider]?.let { !it.needsAuthorization && !it.accessDenied } == true
    val retryCount = failed.keys.count(::bulkEligible)
    val retainedCount = failed.values.count { it.games.isNotEmpty() }
    val deferredCount = failed.values.count { it.deferred }
    val connectionIssue = offline || failed.values.any { it.connectionIssue }
}

@Composable
internal fun rememberGalCatalogue(
    context: PlatformContext, catalogueScope: GalSearchSession, range: GalCatalogScope,
    sourceList: List<GalSource>, queryText: String, drafting: Boolean, active: Boolean, project: Boolean,
    recents: List<String>, highlightsBySource: Map<GalSource, List<GalOnlineGame>>,
): GalCatalogResults {
    val memory = catalogueScope.catalogue
    val preferences by ExperiencePolicyStore.get(context).overrides.collectAsState()
    val runtime = preferences.runtime
    val freshMillis = if (preferences.contentCache.enabled && !preferences.contentCache.refreshOnOpen)
        runtime.galDiscoveryFreshMinutes.toLong() * 60_000L else 0L
    val latestFreshMillis by rememberUpdatedState(freshMillis)
    val currentRange by rememberUpdatedState(range)
    val visible by rememberUpdatedState(active && !drafting)
    var browseHistory by memory.history
    DisposableEffect(catalogueScope) {
        onDispose {
            val term = catalogueScope.online.term.trim()
            memory.release(term.takeIf { it in catalogueScope.recents.value }, latestFreshMillis)
        }
    }
    val revisions = rememberGalRoutes(context, range.enabled)
    LaunchedEffect(catalogueScope, revisions) {
        if (browseHistory.values.any { batch -> batch.routes.any { revisions[it.key] != it.value } }) {
            browseHistory = browseHistory.mapValues { (_, batch) -> batch.retain(revisions) }
        }
    }
    // Local tabs need neither online groups nor a connectivity collector. Keep the owner
    // and route invalidation above alive until the actual workspace is released.
    if (!project) return remember {
        GalCatalogResults(emptyList(), emptyList(), emptyMap(), emptySet(), emptySet(), emptyList(),
            offline = false, retry = { _, _ -> }, forget = {})
    }
    val offline = rememberGalOffline(context)
    val waits = rememberGalSourceLimits(catalogueScope.owner).filterKeys {
        it in sourceList && !it.localCatalogue(queryText)
    }
    // Requests are per provider, independent of the other visible filters. Switching between all,
    // a category and a single site keeps completed results and in-flight work for intersecting sites.
    val batch = browseHistory[queryText]?.retain(revisions) ?: GalBrowseBatch()
    val feeds: Map<GalSource, GalSourceResults> = remember(batch.results, sourceList, drafting) {
        if (drafting) emptyMap() else batch.results.filterKeys { it in sourceList }
    }
    val pending: Set<GalSource> = remember(batch.pending, feeds, sourceList, drafting) {
        if (drafting) emptySet() else sourceList.filterTo(mutableSetOf()) { it !in feeds || it in batch.pending }
    }
    var retries by remember(catalogueScope, queryText) { mutableStateOf(emptyMap<GalSource, Int>()) }
    fun publishBatch(next: GalBrowseBatch) {
        val history = browseHistory.toMutableMap()
        history.remove(queryText)
        if (history.size >= GAL_BROWSE_HISTORY) {
            // The blank-query catalogue remains available on back even after many searches.
            history.keys.firstOrNull(String::isNotEmpty)?.let { history.remove(it) }
        }
        history[queryText] = next
        browseHistory = history
    }
    val permits = remember(catalogueScope, runtime.galDiscoveryParallelism, range.enabled.size, sourceList.size) {
        Semaphore(runtime.galDiscoveryParallelism.takeIf { it > 0 } ?: maxOf(1, range.enabled.size, sourceList.size))
    }
    val slow = mutableSetOf<GalSource>()
    if (active && !drafting) for (provider in sourceList) key(provider) {
        val version = revisions.getValue(provider)
        val paused = offline && !provider.localCatalogue(queryText)
        var delayed by remember(catalogueScope, queryText, version, retries[provider], paused) { mutableStateOf(false) }
        if (delayed && provider in pending) slow.add(provider)
        LaunchedEffect(catalogueScope, queryText, version, retries[provider], paused) {
            val last = browseHistory[queryText]?.retain(revisions) ?: GalBrowseBatch()
            val prior = last.results[provider]
            // Do not send a title entered offline simply because connectivity changed.
            if ((prior?.deferred == true || prior?.retryAt != null || prior?.accessDenied == true || prior?.needsAuthorization == true ||
                    prior?.error != null && provider.paused(catalogueScope.owner)) && provider !in last.pending)
                return@LaunchedEffect
            val completed = last.completedAt[provider]
            val ttl = if (last.results[provider]?.error == null) freshMillis else runtime.galDiscoveryRetrySeconds.toLong() * 1_000L
            if (completed != null && provider !in last.pending &&
                monotonicTimeMillis() - completed in 0L until ttl) return@LaunchedEffect
            // Missing results are already pending. Debounce actual searches, but mark an
            // offline term immediately so a network change cannot submit it during the delay.
            if (completed != null && provider !in last.pending) publishBatch(last.copy(pending = last.pending + provider))
            if (!paused && queryText.isNotEmpty() && completed == null) delay(runtime.galSearchDebounceMillis.toLong())
            if (catalogueScope.owner !== touchGalSessionChanges.value || catalogueScope.online.composing ||
                queryText != catalogueScope.online.term.trim() || provider.routeRevision() != version) return@LaunchedEffect
            if (paused || !provider.localCatalogue(queryText) && galOffline(context)) {
                val current = browseHistory[queryText] ?: GalBrowseBatch()
                val page = when {
                    prior != null && (prior.accessDenied || prior.needsAuthorization) -> prior
                    prior?.error != null -> prior.copy(deferred = true)
                    else -> GalSourceResults(prior?.games.orEmpty(), error = "尚未联网读取，请手动重试。",
                        connectionIssue = true, deferred = true)
                }
                publishBatch(current.copy(results = current.results + (provider to page),
                    pending = current.pending - provider, routes = current.routes + (provider to version),
                    completedAt = current.completedAt + (provider to monotonicTimeMillis())))
                return@LaunchedEffect
            }
            val result = permits.withPermit {
                currentCoroutineContext().ensureActive()
                if (catalogueScope.owner !== touchGalSessionChanges.value || provider.routeRevision() != version ||
                    queryText != catalogueScope.online.term.trim() || catalogueScope.online.composing) return@LaunchedEffect
                val timer = launch { delay(runtime.galDiscoverySlowMillis.toLong()); delayed = true }
                try {
                    browseGalSource(context, provider, queryText, refresh = provider in last.pending, owner = catalogueScope.owner)
                } finally { timer.cancel() }
            }
            currentCoroutineContext().ensureActive()
            if (catalogueScope.owner !== touchGalSessionChanges.value || provider.routeRevision() != version ||
                queryText != catalogueScope.online.term.trim() || catalogueScope.online.composing)
                return@LaunchedEffect
            val current = browseHistory[queryText] ?: GalBrowseBatch()
            val preserved = current.results[provider]?.takeIf { current.routes[provider] == version }?.games.orEmpty()
            val next = if (result.error != null && !result.needsAuthorization && !result.accessDenied)
                result.copy(games = preserved) else result
            val now = monotonicTimeMillis()
            val accepted = when {
                next.error == null -> current.acceptedAt + (provider to now)
                next.accessDenied || next.needsAuthorization -> current.acceptedAt - provider
                else -> current.acceptedAt
            }
            publishBatch(current.copy(results = current.results + (provider to next), pending = current.pending - provider,
                acceptedAt = accepted, completedAt = current.completedAt + (provider to now), routes = current.routes + (provider to version)))
        }
    }
    val suggestions = if (drafting) remember(range, revisions, browseHistory[""], recents, highlightsBySource) {
        val catalogue = browseHistory[""]?.retain(revisions)?.results.orEmpty()
        sourceList.asSequence().flatMap { provider ->
            (highlightsBySource[provider].orEmpty() + catalogue[provider]?.games.orEmpty()).asSequence().take(3)
        }.map { it.title.trim() }.filter { title ->
            title.isNotEmpty() && title.length <= 160 && recents.none { it.equals(title, true) }
        }.distinctBy { it.lowercase() }.take(8).toList()
    } else emptyList()
    val rows: List<List<GalOnlineGame>> = if (drafting) emptyList() else sourceList.map { provider ->
        key(provider) {
            remember(queryText, highlightsBySource, feeds[provider]?.games) {
                val entries = highlightsBySource[provider].orEmpty()
                val initial = if (queryText.isEmpty()) entries else entries.filter { game ->
                    game.title.contains(queryText, ignoreCase = true) || game.aliases.any { it.contains(queryText, ignoreCase = true) }
                }
                // Provider pages are already verified and de-duplicated. Most
                // searches have no curated rows to merge into those pages.
                val fetched = feeds[provider]?.games.orEmpty()
                if (initial.isEmpty()) return@remember fetched
                val live = fetched.associateBy(GalOnlineGame::stageId)
                val highlights = initial.map { seed ->
                    live[seed.stageId]?.let { fresh ->
                        fresh.copy(cover = seed.cover ?: fresh.cover, artwork = seed.artwork ?: fresh.artwork,
                            synopsis = fresh.synopsis.ifBlank { seed.synopsis }, platformNote = fresh.platformNote ?: seed.platformNote)
                    } ?: seed
                }
                (highlights + live.values).distinctBy(GalOnlineGame::stageId)
            }
        }
    }
    val discoveredGames = remember(rows) {
        buildList {
            repeat(rows.maxOfOrNull { it.size } ?: 0) { index ->
                rows.forEach { list -> list.getOrNull(index)?.let { add(it) } }
            }
        }
    }
    val groups = remember(discoveredGames, queryText) { groupGalCatalog(discoveredGames).rankForSearch(queryText) }
    fun retryDiscover(option: GalSource?, failuresOnly: Boolean) {
        if (!visible || currentRange !== range || catalogueScope.online.composing || galOffline(context) ||
            catalogueScope.owner !== touchGalSessionChanges.value || queryText != catalogueScope.online.term.trim()) return
        val latest = browseHistory[queryText] ?: return
        val wanted = sourceList.filter {
            val result = latest.results[it]
            // A retry returning an identical page is still a new completion.
            result != null && latest.completedAt[it] == batch.completedAt[it] && latest.routes[it] == revisions[it] &&
                !result.needsAuthorization && (!result.accessDenied || option == it) && it !in latest.pending &&
                (it.localCatalogue(queryText) || !it.paused(catalogueScope.owner)) &&
                (option == null || it == option) && (!failuresOnly || result.error != null)
        }
        if (wanted.isEmpty() || drafting) return
        publishBatch(latest.copy(pending = latest.pending + wanted))
        retries = retries + wanted.associateWith { (retries[it] ?: 0) + 1 }
    }
    fun forget(term: String?) {
        // History controls are only exposed in the empty editor. Keep the normal catalogue intact.
        if (!drafting) return
        browseHistory = browseHistory.filterKeys { it.isEmpty() || term != null && !it.equals(term, true) }
    }
    return GalCatalogResults(sourceList, groups, feeds, pending, slow, suggestions, offline,
        ::retryDiscover, ::forget, waits)
}

internal data class GalCatalogCard(
    val group: GalCatalogGroup,
    val game: GalGame,
    val images: GalCoverImages,
    val editions: Int,
    val quickLaunch: GalGame?,
    val providerCount: Int,
)

/** Filters apply to the loaded, merged catalogue. They never broaden the user's source scope. */
internal enum class GalDiscoveryFilter(val title: String) {
    ALL("全部目录"), MULTIPLE("多来源"), LOCAL("有本机版本"), FAVORITE("已收藏"), WEB("网页版");

    fun accepts(card: GalCatalogCard): Boolean = when (this) {
        ALL -> true
        MULTIPLE -> card.providerCount > 1
        LOCAL -> card.editions > 0
        FAVORITE -> card.game.favorite
        WEB -> card.game.browserPlayable
    }
}

internal class GalCatalogCards(
    groups: List<GalCatalogGroup>, previous: Map<String, GalCatalogCard>, lookup: GalGameLibrary.DiscoveryLookup,
    hidden: Set<String>, authorized: Boolean,
) {
    // One ordered index owns both the rendered card and the exact provider group for
    // its callbacks. A late merge must replace the group even when the title is unchanged.
    val byId: Map<String, GalCatalogCard> = buildMap(groups.size) {
        for (group in groups) {
            val old = previous[group.id]
            put(group.id, if (old != null && old.group == group) old else group.card(lookup, hidden, authorized))
        }
    }
    val games = byId.values.map(GalCatalogCard::game)
    // Only an opened filter menu needs the complete distribution.
    private val counts by lazy {
        val totals = IntArray(GalDiscoveryFilter.entries.size)
        for (card in byId.values) for (filter in GalDiscoveryFilter.entries) {
            if (filter.accepts(card)) totals[filter.ordinal]++
        }
        totals
    }
    fun count(filter: GalDiscoveryFilter) = if (filter == GalDiscoveryFilter.ALL) games.size else counts[filter.ordinal]

    fun select(filter: GalDiscoveryFilter): List<GalGame> = if (filter == GalDiscoveryFilter.ALL) games
        else byId.values.mapNotNull { if (filter.accepts(it)) it.game else null }
}

private class GalCardCache {
    var previous = emptyMap<String, GalCatalogCard>()
}

private fun GalCatalogGroup.card(
    lookup: GalGameLibrary.DiscoveryLookup, hidden: Set<String>, authorized: Boolean,
): GalCatalogCard {
    val matches = if (origins.none(lookup::mayContain)) emptyList() else lookup.visibleEditions(origins)
    // Cross-source IDs can also match a disabled provider's edition. Do not expose its jacket,
    // favorite or local status, or turn an ambiguous version into an immediate launch.
    val records = if (matches.isEmpty()) matches else matches.filter { it.todayVisible(hidden, authorized) }
    val installed = records.filter { it.isListedGalEdition(currentGalDownloadPlatform) }
    // Never promote a different provider's matching VNDB ID straight to a launch shortcut.
    // A second version, including one awaiting configuration, must always expose the picker.
    val automatic = records.singleOrNull()?.takeIf { lookup.automaticEdition(main, origins, it) }
    val shortcut = automatic?.takeIf { local ->
        local in installed && local.hasGalLaunchTarget() &&
            origins.any { it.source == local.onlineSource && it.pageUrl == local.onlinePage }
    }
    val images = galCoverImages(main, origins, automatic)
    val favorite = records.any(GalGame::favorite) &&
        origins.any { lookup.entry(it)?.let { entry -> entry in records && entry.favorite } == true }
    val game = stageGame(images, favorite)
    val providers = if (origins.size == 1) 1 else origins.distinctBy(GalOnlineGame::source).size
    return GalCatalogCard(this, game, images, installed.size, shortcut, providers)
}

/** Only project new or merged works when another provider finishes. All library associations
 * use the already indexed snapshot; the catalogue holds no painters or installation checks. */
@Composable
internal fun rememberGalCatalogCards(
    groups: List<GalCatalogGroup>, lookup: GalGameLibrary.DiscoveryLookup, scope: Any, term: String,
    hidden: Set<String>, authorized: Boolean,
): GalCatalogCards {
    val cache = remember(scope, term, lookup, hidden, authorized) { GalCardCache() }
    val cards = remember(groups, cache) {
        GalCatalogCards(groups, cache.previous, lookup, hidden, authorized)
    }
    SideEffect { cache.previous = cards.byId }
    return cards
}

// Only lightweight anchors live beyond the visible search. A retained LazyGridState would also
// keep its last layout and item providers alive for each query and range.
internal class GalSearchPosition {
    var origin: String? = null
    var firstOrigin: String? = null
    var lastSelection: String? = null
    var index = 0
    var offset = 0
}

internal class GalSearchPositions {
    private val history = linkedMapOf<Pair<String, String>, GalSearchPosition>()

    fun position(term: String, range: String) = history[term to range] ?: GalSearchPosition()

    fun save(term: String, range: String, position: GalSearchPosition) {
        if (term.isEmpty()) return
        val key = term to range
        history.remove(key)
        if (position.origin == null && position.index == 0 && position.offset == 0) return
        history[key] = position
        if (history.size > 16) history.remove(history.keys.first())
    }

    fun forgetProvider(provider: GalSource) {
        val prefix = "${provider.name}:"
        history.keys.removeAll { it.second == provider.name }
        for (position in history.values) {
            if (position.origin?.startsWith(prefix) == true) position.origin = null
            if (position.firstOrigin?.startsWith(prefix) == true) position.firstOrigin = null
            if (position.lastSelection?.startsWith(prefix) == true) position.lastSelection = null
        }
    }

    fun forget(term: String?) {
        if (term == null) history.clear() else history.keys.removeAll { it.first.equals(term, true) }
    }
}

internal class GalCatalogControls(
    val offline: Boolean,
    val connectionIssue: Boolean,
    val onLocalGames: () -> Unit,
    val range: GalCatalogScope,
    val deck: GalDiscoveryDeck,
    val catalogueName: String,
    val position: GalSearchPosition,
    val searching: Boolean,
    val failed: Int,
    val waiting: Int,
    val slow: Int,
    val sourceCount: Int,
    val selectedOrigin: String?,
    val onChoose: (String) -> Unit,
    val onSearch: (Boolean) -> Unit,
    val recents: List<String>,
    val suggestions: List<String>,
    val onSubmit: (String) -> Unit,
    val onRemove: (String) -> Unit,
    val onClear: () -> Unit,
)

@Composable
internal fun galCollectionTabsWidth(names: List<String>): Dp {
    val pixels = rememberTabLabelPixels(names, 14.sp, FontWeight.SemiBold, FontWeight.Medium)
    return with(LocalDensity.current) { pixels.fold(0.dp) { sum, px -> sum + maxOf(44.dp, px.toDp() + 12.dp) } }
}

internal fun galScopeLabel(key: String, name: String): String = when (key) {
    GalSourceKind.RESOURCE.name -> "资源"
    GalSourceKind.RELEASE.name -> "发行"
    GalSourceKind.METADATA.name -> "资料"
    GalSource.KUNGAL.name -> "鲲站"
    GalSource.NEXTMOE.name -> "未萌"
    GalSource.SHIONLIB.name -> "书音"
    GalSource.SAKUGAL.name -> "樱之歌"
    GalSource.YMGAL.name -> "月幕"
    else -> name
}

@Composable
internal fun GalCatalogueRail(
    controls: GalCatalogControls, count: Int, status: String?, onStatus: () -> Unit,
    onRefresh: (() -> Unit)?, enabled: Boolean, modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val range = controls.range
    val choices = range.choices
    val labels = remember(range) { choices.map { it.second } }
    val compactLabels = remember(range) { choices.map { (key, name) -> galScopeLabel(key, name) } }
    val full = galCollectionTabsWidth(labels)
    val minimum = galCollectionTabsWidth(compactLabels)
    val selected = choices.indexOfFirst { it.first == range.name }.coerceAtLeast(0)
    val problem = !controls.offline && controls.failed > 0 || range.sources.isEmpty()
    val statusIcon = if (controls.offline) Icons.Outlined.WifiOff else Icons.Outlined.Language
    val ink = if (problem) colors.error else colors.onSurfaceVariant
    val description = listOfNotNull(range.title, "$count 部作品".takeIf { count > 0 }, status, "管理来源").joinToString("，")
    val total = controls.sourceCount
    val summary = when {
        controls.offline -> "离线"
        total == 0 -> "选择来源"
        controls.slow > 0 -> "${controls.slow} 较慢"
        controls.waiting > 0 -> "${total - controls.waiting}/$total"
        controls.failed > 0 -> "${controls.failed} 异常"
        controls.searching && count > 0 -> "$count 部"
        else -> "$total 源"
    }
    BoxWithConstraints(modifier) {
        // A long single-site name or large type can exhaust even the short labels. Keep the
        // selected scope visible and disclose complete choices instead of cutting the last tab.
        val menu = maxWidth < minimum + 48.dp
        val selectionWidth = if (menu) 56.dp + 92.dp * scale else minimum
        val showRefresh = maxWidth >= selectionWidth + 92.dp
        val available = maxWidth - if (showRefresh) 44.dp else 0.dp
        val roomy = !menu && available >= full + 218.dp * scale
        val compactStatus = available >= selectionWidth + 88.dp * scale
        val tabRoom = available - if (roomy) 218.dp * scale else if (compactStatus) 88.dp * scale else 48.dp
        val visibleLabels = if (tabRoom >= full) labels else compactLabels
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (menu) Box(Modifier.weight(1f)) {
                GalChoiceMenu(range.title, enabled, restoreSelection = true) {
                    for ((key, title) in choices) add(ActionMenuEntry(
                        if (key == "all") "全部来源" else title, selected = key == range.name,
                    ) { if (enabled && key != range.name) controls.onChoose(key) })
                }
            } else CollectionTabs(visibleLabels, selected, { index -> controls.onChoose(choices[index].first) },
                modifier = Modifier.weight(1f), enabled = enabled, descriptions = labels)
            // A stable end slot keeps source progress, retries and late results from shifting the tabs.
            if (compactStatus) {
                MotionTextButton(onClick = onStatus, enabled = enabled,
                    modifier = Modifier.width((if (roomy) 218.dp else 88.dp) * scale).heightIn(min = 44.dp)
                        .semantics { contentDescription = description },
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Icon(statusIcon, null, Modifier.size(16.dp), tint = ink)
                    Spacer(Modifier.width(6.dp))
                    Text(if (roomy) listOfNotNull("$count 部".takeIf { controls.searching && count > 0 }, status)
                        .joinToString(" · ").ifBlank { summary } else summary,
                        color = ink, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                MotionIconButton(onClick = onStatus, enabled = enabled, tooltip = description) {
                    Icon(statusIcon, description, Modifier.size(19.dp), tint = ink)
                }
            }
            if (showRefresh) {
                val label = if (controls.failed > 0) "重试异常来源" else "刷新所选来源"
                if (controls.offline && controls.searching) MotionIconButton(onClick = controls.onLocalGames,
                    enabled = enabled, modifier = Modifier.size(44.dp), tooltip = "本机游戏") {
                    Icon(Icons.Outlined.SportsEsports, "本机游戏", Modifier.size(19.dp), tint = colors.primary)
                } else if (onRefresh != null) MotionIconButton(onClick = onRefresh, enabled = enabled,
                    modifier = Modifier.size(44.dp), tooltip = label) {
                    Icon(Icons.Outlined.Refresh, label, Modifier.size(18.dp), tint = ink)
                } else Spacer(Modifier.width(44.dp))
            }
        }
    }
}

@Composable
internal fun GalCatalogueDraft(
    controls: GalCatalogControls, enabled: Boolean, onSubmit: (String) -> Unit, onFill: (String) -> Unit, modifier: Modifier,
) {
    val scroll = rememberScrollState()
    Box(modifier.dismissSearchKeyboardOnScroll(enabled), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 960.dp).fillMaxWidth().verticalScroll(scroll).padding(vertical = 10.dp)) {
            MediaSearchDraft(
                term = "", recents = controls.recents, suggestions = controls.suggestions,
                hint = "输入游戏名，搜索${controls.range.title}中的作品",
                discoverLabel = "从目录中探索", clearLabel = "清空本次游戏搜索记录",
                active = enabled, onSubmit = onSubmit, onFill = onFill, onRemove = controls.onRemove, onClear = controls.onClear,
            )
        }
        DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp))
    }
}
