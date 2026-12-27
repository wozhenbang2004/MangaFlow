package dev.mangaflow.galgame

import dev.mangaflow.ui.motion.MotionCheckOption
import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.platform.minusDays
import dev.mangaflow.ui.platform.plusDays
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import dev.mangaflow.ui.platform.releasePickedDocuments
import dev.mangaflow.ui.platform.rememberOpenDocumentPicker
import dev.mangaflow.ui.platform.rememberTextDocumentSaver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class GalLibraryVisibility(val title: String) {
    VISIBLE("显示中的游戏"), HIDDEN("隐藏的游戏"), ALL("全部游戏"),
}

internal enum class GalLibrarySort(val title: String) {
    DEFAULT("默认顺序"), TITLE("作品名"), RECENT("最近打开"), ADDED("最近入库"), TIME("游玩时长"), SCORE("我的评分"),
}

/** A hand-off to an external app has its own timeline. It never counts as a confirmed opening. */
internal enum class GalRecentScope(val title: String) {
    ALL("最近活动"), OPENED("已打开"), REQUESTS("启动请求"),
}

internal fun GalGame.activityAt(scope: GalRecentScope): Long {
    val request = if (requestedRunner != null) lastRequestAt else 0L
    return when (scope) {
        GalRecentScope.OPENED -> lastOpenedAt
        GalRecentScope.REQUESTS -> request
        GalRecentScope.ALL -> maxOf(lastOpenedAt, request)
    }
}

internal fun GalGame.showsRequest(scope: GalRecentScope): Boolean =
    requestedRunner != null && lastRequestAt > 0L &&
        (scope == GalRecentScope.REQUESTS || scope == GalRecentScope.ALL && lastRequestAt > lastOpenedAt)

internal enum class GalLibraryActivity(val title: String) {
    ALL("全部游玩情况"), PLAYED("已玩过"), UNSTARTED("本机待启动"), REQUEST_ONLY("仅发起启动"),
}

internal enum class GalLibraryLink(val title: String) {
    ALL("全部入口"), LOCAL("有本机入口"), UNLINKED("无本机入口"),
}

/** This is a saved association, never an assertion that an app or directory is still present. */
private val GalGame.hasLibraryLink: Boolean
    get() = folderUri != null || androidPackageName != null || pspDocumentUri != null

internal data class GalLibraryOrigin(val source: GalSource?) {
    val title get() = source?.title ?: "无在线来源"
}

internal enum class GalHistoryPeriod(val title: String) {
    ALL("全部时间"), TODAY("今天"), WEEK("近 7 天"), EARLIER("更早");

    // Derive local calendar boundaries once per selection, including daylight-saving transitions.
    fun range(today: LocalDate, zone: TimeZone): LongRange {
        if (this == ALL) return 1L..Long.MAX_VALUE
        val start = (if (this == TODAY) today else today.minusDays(6)).atStartOfDayIn(zone).toEpochMilliseconds()
        if (this == EARLIER) return 1L until start
        val end = today.plusDays(1).atStartOfDayIn(zone).toEpochMilliseconds()
        return start until end
    }
}

internal fun GalLibrarySort.label(view: GalView, scope: GalRecentScope) = when {
    view != GalView.RECENT || this != GalLibrarySort.DEFAULT -> title
    scope == GalRecentScope.OPENED -> "最近打开"
    scope == GalRecentScope.REQUESTS -> "最近请求"
    else -> "最近活动"
}

internal fun galLibrarySorts(view: GalView) =
    GalLibrarySort.entries.filterNot { view == GalView.RECENT && it == GalLibrarySort.RECENT }

internal data class GalLibraryFilter(
    val visibility: GalLibraryVisibility = GalLibraryVisibility.VISIBLE,
    val status: GalPlayStatus? = null,
    val tag: String? = null,
    val engine: GalEngine? = null,
    val sort: GalLibrarySort = GalLibrarySort.DEFAULT,
    val activity: GalLibraryActivity = GalLibraryActivity.ALL,
    val link: GalLibraryLink = GalLibraryLink.ALL,
    val origin: GalLibraryOrigin? = null,
    val period: GalHistoryPeriod = GalHistoryPeriod.ALL,
) {
    fun paneKey(view: GalView, scope: GalRecentScope): String = when {
        view == GalView.RECENT -> "${view.name}:${scope.name}:${period.name}"
        status != null -> "${view.name}:${status.name}"
        else -> view.name
    }

    fun hasRefinements(view: GalView) = visibility != GalLibraryVisibility.VISIBLE || origin != null ||
        tag != null || engine != null || activity != GalLibraryActivity.ALL || link != GalLibraryLink.ALL ||
        view == GalView.RECENT && status != null

    // A different order changes positions, never which editions a pane may expose.
    fun sameScope(other: GalLibraryFilter) = this == other || sort != other.sort && copy(sort = other.sort) == other

    fun withVisibility(value: GalLibraryVisibility) =
        if (value == visibility) this else copy(visibility = value, tag = null, engine = null, origin = null)

    // “本机待启动” already requires a saved local entry. The latest explicit selection wins.
    fun withLink(value: GalLibraryLink) = copy(link = value, activity =
        if (value == GalLibraryLink.UNLINKED && activity == GalLibraryActivity.UNSTARTED) GalLibraryActivity.ALL else activity)

    fun withActivity(value: GalLibraryActivity) = copy(activity = value, link =
        if (value == GalLibraryActivity.UNSTARTED && link == GalLibraryLink.UNLINKED) GalLibraryLink.ALL else link)
}

private val galLibrarySearchSpace = Regex("[\\s\\u00a0\\u3000]+")
private val galTagSeparators = Regex("[,，、;；\\n]")

private fun GalGame.matchesLibraryFilter(view: GalView, filter: GalLibraryFilter): Boolean {
    val inView = when (view) {
        GalView.FAVORITES -> favorite
        GalView.RECENT -> activityAt(GalRecentScope.ALL) > 0L
        GalView.DISCOVER -> false
        else -> true
    }
    val visible = when (filter.visibility) {
        GalLibraryVisibility.VISIBLE -> !hidden
        GalLibraryVisibility.HIDDEN -> hidden
        GalLibraryVisibility.ALL -> true
    }
    if (!inView || !visible) return false
    if (filter.link == GalLibraryLink.LOCAL && !hasLibraryLink ||
        filter.link == GalLibraryLink.UNLINKED && hasLibraryLink) return false
    val played = lastOpenedAt > 0 || playtimeMillis > 0
    val requested = activityAt(GalRecentScope.REQUESTS) > 0
    val matchesActivity = when (filter.activity) {
        GalLibraryActivity.ALL -> true
        GalLibraryActivity.PLAYED -> played
        GalLibraryActivity.UNSTARTED -> !played && !requested && hasLibraryLink
        GalLibraryActivity.REQUEST_ONLY -> requested && !played
    }
    return matchesActivity && (filter.status == null || playStatus == filter.status) &&
        (filter.origin == null || filter.origin.source == onlineSource) &&
        (filter.engine == null || engine == filter.engine) &&
        (filter.tag == null || customTags.any { it.equals(filter.tag, ignoreCase = true) })
}

private fun sortedGalLibrary(
    items: List<GalGame>,
    view: GalView,
    filter: GalLibraryFilter,
    recentOrder: GalRecentScope,
    job: Job?,
): List<GalGame> {
    if (view == GalView.DISCOVER) return emptyList()
    val matched = ArrayList<GalGame>()
    for ((index, game) in items.withIndex()) {
        if (index % 64 == 0) job?.ensureActive()
        if (game.matchesLibraryFilter(view, filter)) matched.add(game)
    }
    if (matched.size < 2) return matched
    val names = matched.associate {
        job?.ensureActive()
        it.id to it.title.lowercase()
    }
    val byName = compareBy<GalGame> { names.getValue(it.id) }
    val ordering = when (filter.sort) {
        GalLibrarySort.TITLE -> byName
        GalLibrarySort.RECENT -> compareByDescending<GalGame> { it.lastOpenedAt }.then(byName)
        GalLibrarySort.ADDED -> compareByDescending<GalGame> { it.addedAt }.then(byName)
        GalLibrarySort.TIME -> compareByDescending<GalGame> { it.playtimeMillis }.then(byName)
        GalLibrarySort.SCORE -> compareByDescending<GalGame> { it.personalScore ?: 0 }.then(byName)
        GalLibrarySort.DEFAULT -> when (view) {
            GalView.STAGE -> compareByDescending<GalGame> { it.lastOpenedAt }.thenByDescending { it.addedAt }.then(byName)
            GalView.RECENT -> compareByDescending<GalGame> { it.activityAt(recentOrder) }.then(byName)
            else -> byName.thenByDescending { it.hasLibraryLink }
        }
    }
    val stable = ordering.thenBy { it.id }
    var comparisons = 0
    matched.sortWith { left, right ->
        if (++comparisons % 512 == 0) job?.ensureActive()
        stable.compare(left, right)
    }
    return matched
}

/** A display group needs an unambiguous catalogue identifier. The sorting key
 * is independent of scores and recent play, so a new session never swaps the two labels. */
internal fun galLinkedEditions(games: List<GalGame>, job: Job? = null): List<List<GalGame>> {
    val links = GalWorkLinks()
    for (game in games) {
        job?.ensureActive()
        links.observe(game.vndbId, game.bangumiId)
    }
    val linked = linkedMapOf<String, MutableList<GalGame>>()
    for (game in games) {
        job?.ensureActive()
        val key = links.key(game.vndbId, game.bangumiId) ?: continue
        linked.getOrPut(key) { mutableListOf() }.add(game)
    }
    return linked.values.filter { it.size > 1 }.onEach { it.sortWith(galEditionOrder) }
}

private val galEditionOrder = compareBy<GalGame> { it.addedAt }.thenBy { it.id }

/** Number strictly within an already visibility-filtered shelf. A shared title
 * never establishes a catalogue link or grants access to progress, artwork or a runner. */
internal fun galShelfLabels(games: List<GalGame>, job: Job? = null): Map<String, String> {
    if (games.size < 2) return emptyMap()
    val editions = galLinkedEditions(games, job)
    val seen = hashMapOf<String, GalGame>()
    val repeated = mutableMapOf<String, MutableList<GalGame>>()
    for (game in games) {
        job?.ensureActive()
        val name = game.title.trim().lowercase()
        val previous = seen.put(name, game) ?: continue
        repeated.getOrPut(name) { mutableListOf(previous) }.add(game)
    }
    return buildMap {
        for (group in editions) {
            group.forEachIndexed { index, game -> put(game.id, "同作版本 ${index + 1}/${group.size}") }
        }
        for (group in repeated.values) {
            job?.ensureActive()
            group.sortWith(galEditionOrder)
            group.forEachIndexed { index, game ->
                if (game.id !in this) put(game.id, "同名 ${index + 1}/${group.size}")
            }
        }
    }
}

internal class GalLibraryMatches(
    val games: List<GalGame>, val hasVisibleMatch: Boolean, view: GalView,
    val shelfLabels: Map<String, String> = emptyMap(),
) {
    val statusCounts: Map<GalPlayStatus, Int> = if (view == GalView.RECENT || view == GalView.DISCOVER) emptyMap()
        else games.groupingBy { it.playStatus }.eachCount()
}

/** Keep only one sorted scope and its most recent refinement per fixed destination.
 * The main thread publishes completed work. Nothing here owns a job, UI or painter. */
internal class GalLibrarySnapshot(library: GalGameLibrary, val items: List<GalGame>) {
    val lookup = library.DiscoveryLookup(items)
    val byId get() = lookup.byId
    private val panes = mutableMapOf<GalView, GalLibraryPane>()

    fun pane(view: GalView, base: GalLibraryFilter, order: GalRecentScope): GalLibraryPane =
        panes[view]?.takeIf { it.base == base && it.order == order } ?: GalLibraryPane(base, order)

    fun retain(view: GalView, pane: GalLibraryPane) {
        panes[view] = pane
    }
}

internal class GalLibraryPane(val base: GalLibraryFilter, val order: GalRecentScope) {
    var ordered: GalLibraryMatches? = null
    private var narrowed: GalLibraryMatches? = null
    private var revision: Any? = null
    private var filter: GalLibraryFilter? = null

    fun match(request: Any, options: GalLibraryFilter) =
        narrowed?.takeIf { revision === request && options == filter }

    fun rememberResult(request: Any, options: GalLibraryFilter, rows: GalLibraryMatches) {
        revision = request
        filter = options
        narrowed = rows
    }
}

/** Sort independently of typing. Change the result holder synchronously on every scope change
 * so the last query, a hidden entry or a previous library can never supply an actionable row. */
@Composable
internal fun rememberGalLibraryMatches(
    snapshot: GalLibrarySnapshot, view: GalView, filter: GalLibraryFilter, order: GalRecentScope,
    input: GalSearchInput, active: Boolean,
): GalLibraryMatches? {
    if (view == GalView.DISCOVER) return remember { GalLibraryMatches(emptyList(), false, view) }
    val items = snapshot.items
    val term = input.term.trim()
    val small = items.size <= 40
    // Tags, runner, source and activity narrow a single sorted scope. Visibility changes
    // replace the entire scope immediately, including any in-flight text search.
    val base = remember(filter.visibility, filter.sort) {
        GalLibraryFilter(visibility = filter.visibility, sort = filter.sort)
    }
    val reset = GalLibraryFilter(sort = filter.sort)
    fun sort(job: Job?): GalLibraryMatches {
        val rows = sortedGalLibrary(items, view, base, order, job)
        val visible = if (base == reset) rows.isNotEmpty() else items.any {
            job?.ensureActive()
            it.matchesLibraryFilter(view, reset)
        }
        return GalLibraryMatches(rows, visible, view, galShelfLabels(rows, job))
    }
    val pane = remember(snapshot, view, base, order) { snapshot.pane(view, base, order) }
    var ordered by remember(pane) { mutableStateOf(pane.ordered ?: if (small && active) sort(null) else null) }
    if (active && ordered == null) LaunchedEffect(pane) {
        ordered = withContext(Dispatchers.Default) { sort(currentCoroutineContext().job) }
    }
    val scope = ordered ?: return null
    SideEffect {
        pane.ordered = scope
        snapshot.retain(view, pane)
    }
    if (term.isBlank() && filter == base) return scope
    val terms = remember(term) {
        if (term.isBlank()) emptyList() else term.split(galLibrarySearchSpace).filter(String::isNotEmpty).distinct()
    }
    // Appending to a committed AND query can only remove matches. A deletion, IME
    // substitution, different filter or unfinished predecessor must use the full scope.
    val previous = input.refines?.let { pane.match(it, filter) }
    val candidates = previous?.games ?: scope.games
    val mayNeedVisibleScan = filter != reset && previous?.hasVisibleMatch != false
    fun scan(job: Job?): GalLibraryMatches {
        val narrowed = previous == null && filter != base
        val games = candidates.filter {
            job?.ensureActive()
            (!narrowed || it.matchesLibraryFilter(view, filter)) && it.matchesLibraryTerms(terms)
        }
        // Clearing filters returns to visible games only. Never reveal a hidden match via the empty state.
        val visible = if (terms.isEmpty()) scope.hasVisibleMatch else
            games.any { !it.hidden } || mayNeedVisibleScan && items.any {
                job?.ensureActive()
                it.matchesLibraryFilter(view, reset) && it.matchesLibraryTerms(terms)
            }
        return GalLibraryMatches(games, visible, view, scope.shelfLabels)
    }
    val revision = input.revision
    val immediate = small || candidates.size <= 40 && !mayNeedVisibleScan
    var result by remember(scope, filter, revision) {
        mutableStateOf(pane.match(revision, filter) ?: if (immediate && active) scan(null) else null)
    }
    if (active && result == null) LaunchedEffect(scope, filter, revision) {
        result = withContext(Dispatchers.Default) { scan(currentCoroutineContext().job) }
    }
    val ready = result ?: return null
    SideEffect { pane.rememberResult(revision, filter, ready) }
    return ready
}

internal fun GalGame.libraryBuildLabel(): String? = listOfNotNull(
    androidVersionCode?.let { "版本号 $it" },
    executable?.takeLast(96),
    onlineSource?.title,
    androidPackageName,
).joinToString(" · ").takeIf(String::isNotBlank)

private fun GalGame.matchesLibraryTerms(terms: List<String>): Boolean {
    if (terms.isEmpty()) return true
    val bangumi = bangumiId?.let { "bgm:$it Bangumi:$it" }
    val version = androidVersionCode?.toString()
    val launcher = executable
    return terms.all { term ->
        title.contains(term, true) || engine.title.contains(term, true) ||
            requestedRunner?.title?.contains(term, true) == true || playStatus.title.contains(term, true) ||
            vndbId?.contains(term, true) == true || bangumi?.contains(term, true) == true ||
            onlineSource?.title?.contains(term, true) == true || catalogReference?.source?.title?.contains(term, true) == true ||
            launcher?.contains(term, true) == true || androidPackageName?.contains(term, true) == true ||
            version?.contains(term) == true || runner.title.contains(term, true) || aliases.any { it.contains(term, true) } ||
            customTags.any { it.contains(term, true) } || notes.contains(term, true)
    }
}

internal fun galTrackedTime(millis: Long): String {
    val minutes = millis / 60_000L
    return when {
        millis <= 0 -> "0 分钟"
        minutes == 0L -> "不到 1 分钟"
        minutes < 60L -> "$minutes 分钟"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分钟"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalLibraryTools(
    library: GalGameLibrary,
    filter: GalLibraryFilter,
    view: GalView,
    recentScope: GalRecentScope,
    onRecentScope: (GalRecentScope) -> Unit,
    results: List<GalGame>,
    statsRows: List<GalGame>,
    onFilterChange: (GalLibraryFilter) -> Unit,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onDownloads: () -> Unit,
    onStorage: () -> Unit,
    filtersFirst: Boolean,
    filtering: Boolean,
    filtersEnabled: Boolean,
    onRetryRead: (() -> Unit)?,
    onManage: (GalGame, Boolean) -> Unit,
) {
    var tab by rememberSaveable(view) { mutableStateOf(if (filtersFirst) 1 else 0) }
    val busy = remember(library) { mutableStateOf(false) }
    GalPanel("游戏库管理", onDismiss, dismissEnabled = !busy.value) {
        val pages = remember { listOf("管理", "筛选", "备份", "统计") }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= galCollectionTabsWidth(pages))
                CollectionTabs(pages, tab, { tab = it }, Modifier.fillMaxWidth(), enabled = !busy.value)
            else GalChoiceMenu(pages[tab], enabled = !busy.value) {
                pages.forEachIndexed { index, label ->
                    add(ActionMenuEntry(label, selected = index == tab) { tab = index })
                }
            }
        }
        val scope = if (view == GalView.RECENT) recentScope.title else view.title
        if (tab == 0 || tab == 1) {
            val total = remember(statsRows) { statsRows.fold(0L) { time, game ->
                time + game.playtimeMillis.coerceAtMost(Long.MAX_VALUE - time)
            } }
            val aggregate = if (statsRows.isEmpty()) "" else " · 可见版本累计 ${galTrackedTime(total)}"
            val label = when {
                library.unreadable && filtering -> "$scope · 正在重新读取游戏库…"
                library.unreadable -> "$scope · 游戏库读取失败"
                filtering || !library.loaded -> "$scope · 正在整理本机记录…"
                else -> "$scope · 当前结果 ${results.size} 条$aggregate"
            }
            Text(label,
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onRetryRead != null) MotionTextButton(onClick = onRetryRead) { Text("重新读取游戏库") }
        }
        when (tab) {
            0 -> {
                if (!filtering && library.loaded && !library.unreadable)
                    GalLibraryManagement(library, results, statsRows, enabled, onStats = { tab = 3 }, onManage = onManage)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionTextButton(onClick = onDownloads) { Text("下载记录") }
                    MotionTextButton(onClick = onStorage) { Text("游戏与存档空间") }
                }
            }
            1 -> if (library.loaded && !library.unreadable)
                GalLibraryFilters(library, filter, view, recentScope, onRecentScope, onFilterChange, filtersEnabled)
            2 -> GalLibraryTransferTools(library, results, enabled, busy)
            3 -> GalPlayInsights(library, statsRows, scope, enabled) { onManage(it, true) }
        }
    }
}

private class GalFilterOptions(
    val origins: List<GalLibraryOrigin>, val tags: List<String>, val engines: List<GalEngine>,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalLibraryFilters(
    library: GalGameLibrary, filter: GalLibraryFilter, view: GalView,
    recentScope: GalRecentScope, onRecentScope: (GalRecentScope) -> Unit,
    onFilterChange: (GalLibraryFilter) -> Unit, enabled: Boolean,
) {
    val snapshot = library.browseSnapshot
    val visibility = filter.visibility
    // Derive the choices independently of the current tag, query and sorting order.
    // Discard them synchronously when the user switches away from a private scope.
    var options by remember(snapshot, view, visibility) { mutableStateOf<GalFilterOptions?>(null) }
    if (enabled && options == null) LaunchedEffect(snapshot, view, visibility) {
        options = withContext(Dispatchers.Default) {
            val visible = GalLibraryFilter(visibility = visibility)
            val sources = mutableSetOf<GalSource?>()
            val tags = linkedMapOf<String, String>()
            val engines = mutableSetOf<GalEngine>()
            for (game in snapshot.items) {
                ensureActive()
                if (!game.matchesLibraryFilter(view, visible)) continue
                sources.add(game.onlineSource)
                engines.add(game.engine)
                for (tag in game.customTags) tags.getOrPut(tag.lowercase()) { tag }
            }
            GalFilterOptions(sources.map(::GalLibraryOrigin).sortedBy { it.title },
                tags.entries.sortedBy { it.key }.map { it.value }, engines.sortedBy(GalEngine::ordinal))
        }
    }
    Text("显示与排序", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GalLibraryMenu(filter.visibility, GalLibraryVisibility.entries, { it.title }, enabled) {
            onFilterChange(filter.withVisibility(it))
        }
        GalLibraryMenu(filter.sort, galLibrarySorts(view), { "排序 · ${it.label(view, recentScope)}" }, enabled) {
            onFilterChange(filter.copy(sort = it))
        }
        if (filter != GalLibraryFilter() || view == GalView.RECENT && recentScope != GalRecentScope.ALL) {
            MotionTextButton(onClick = {
                if (view == GalView.RECENT) onRecentScope(GalRecentScope.ALL)
                onFilterChange(GalLibraryFilter())
            }, enabled = enabled) { Text("全部重置") }
        }
    }
    Text(if (view == GalView.RECENT) "游玩记录" else "游玩与入口",
        Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (view == GalView.RECENT) {
            GalLibraryMenu(recentScope, GalRecentScope.entries, { it.title }, enabled, onRecentScope)
            GalLibraryMenu(filter.period, GalHistoryPeriod.entries, { it.title }, enabled) {
                onFilterChange(filter.copy(period = it))
            }
        } else {
            GalLibraryMenu(filter.link, GalLibraryLink.entries, { it.title }, enabled) {
                onFilterChange(filter.withLink(it))
            }
            GalLibraryMenu(filter.activity, GalLibraryActivity.entries, { it.title }, enabled) {
                onFilterChange(filter.withActivity(it))
            }
        }
        GalLibraryMenu(filter.status, listOf<GalPlayStatus?>(null) + GalPlayStatus.entries, { it?.title ?: "所有游玩状态" }, enabled) {
            onFilterChange(filter.copy(status = it))
        }
    }
    val explanation = when {
        view == GalView.RECENT -> "每个版本只列最近一次活动。启动请求与确认打开分别按各自的时间筛选。"
        filter.activity == GalLibraryActivity.UNSTARTED -> "已关联本机入口，尚无启动或时长记录。启动时会检查入口。"
        filter.activity == GalLibraryActivity.REQUEST_ONLY -> "已发起启动，尚无确认打开或游玩时长。"
        filter.activity == GalLibraryActivity.PLAYED -> "有确认打开记录或已记录游玩时长，含导入与手动补记。"
        filter.link != GalLibraryLink.ALL -> "本机入口包括已关联的目录、Android 应用和 PSP 文件，启动时会重新检查。"
        else -> null
    }
    if (explanation != null) Text(explanation, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    val choices = options
    if (choices == null) {
        if (enabled) GalLoadingLine("正在整理来源、引擎和标签…")
    } else {
        val origins = choices.origins.size > 1 || filter.origin != null
        val engines = filter.engine != null || choices.engines.any { it != GalEngine.UNKNOWN }
        val tags = filter.tag != null || choices.tags.isNotEmpty()
        if (origins || tags || engines) {
            Text("资料与标签", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (origins) GalLibraryMenu(filter.origin, listOf<GalLibraryOrigin?>(null) + choices.origins,
                    { it?.let { origin -> "来源 · ${origin.title}" } ?: "所有来源" }, enabled) {
                    onFilterChange(filter.copy(origin = it))
                }
                if (engines) GalLibraryMenu(filter.engine, listOf<GalEngine?>(null) + choices.engines,
                    { it?.let { engine -> "引擎 · ${engine.title}" } ?: "所有引擎" }, enabled) {
                    onFilterChange(filter.copy(engine = it))
                }
                if (tags) GalLibraryMenu(filter.tag, remember(choices) { listOf<String?>(null) + choices.tags },
                    { it?.let { tag -> "标签 · $tag" } ?: "所有标签" }, enabled) {
                    onFilterChange(filter.copy(tag = it))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalLibraryTransferTools(
    library: GalGameLibrary, results: List<GalGame>, enabled: Boolean, transfer: MutableState<Boolean>,
) {
    val scope = rememberCoroutineScope()
    var busy by transfer
    var preview by remember(library) { mutableStateOf<GalLibraryPreview?>(null) }
    var wholeLibrary by remember { mutableStateOf(false) }
    val source = if (wholeLibrary) library.items.orEmpty() else results
    var includeHidden by remember(source) { mutableStateOf(false) }
    var includeNotes by remember(source, includeHidden) { mutableStateOf(false) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(lifecycle) {
        if (!lifecycle.isAtLeast(Lifecycle.State.STARTED)) {
            includeHidden = false
            includeNotes = false
        }
    }
    val selection = remember(source, includeHidden) { if (includeHidden) source else source.filterNot(GalGame::hidden) }
    val writer = rememberTextDocumentSaver { result ->
        busy = false
        includeHidden = false
        includeNotes = false
        if (result.saved) PlatformNotices.show("游戏库已导出。")
        else if (result.error != null) PlatformNotices.show("游戏库导出失败，请检查所选目录的权限和剩余空间。")
    }
    val reader = rememberOpenDocumentPicker { uri ->
        if (uri == null) return@rememberOpenDocumentPicker
        if (busy || !enabled || preview != null) {
            releasePickedDocuments(listOf(uri))
            return@rememberOpenDocumentPicker
        }
        includeHidden = false
        includeNotes = false
        busy = true
        scope.launch {
            try {
                preview = library.previewLibrary(uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                PlatformNotices.show("无法读取游戏库备份，请检查文件格式和大小。")
            } finally {
                releasePickedDocuments(listOf(uri))
                busy = false
            }
        }
    }
    val pending = preview
    if (pending != null) {
        fun applySelection(selected: Set<String>?, hidden: Boolean = false, notes: Boolean = false) {
            if (busy || !enabled || preview !== pending) return
            busy = true
            scope.launch {
                try {
                    if (selected == null) preview = library.refreshLibraryPreview(pending)
                    else {
                        val added = library.importLibrary(pending, selected, hidden, notes)
                        preview = null
                        PlatformNotices.show("已新增 $added 条，保留已有记录。另有 ${pending.file.games.size - added} 条未导入。")
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: GalLibraryConflict) {
                    PlatformNotices.show("游戏库已有变化，未写入。请重新比对后确认。")
                } catch (_: Exception) {
                    PlatformNotices.show("无法更新游戏库，请检查可用空间后重试。")
                } finally { busy = false }
            }
        }
        GalLibraryImportReview(pending, enabled && !busy, onBack = { preview = null },
            onRefresh = { applySelection(null) }, onConfirm = { ids, hidden, notes -> applySelection(ids, hidden, notes) })
        return
    }
    Text("导出游戏库", style = MaterialTheme.typography.titleSmall)
    Text("独立 JSON 明文保存作品、收藏、标签、评分和累计时长。游戏文件、存档、启动设置与阅读备份需另行管理。当前筛选沿用游戏库的搜索与筛选条件。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    CollectionTabs(listOf("当前筛选", "整个游戏库"), if (wholeLibrary) 1 else 0, {
        wholeLibrary = it == 1
        includeHidden = false
        includeNotes = false
    }, Modifier.fillMaxWidth(), enabled = enabled && !busy)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionCheckOption("包含隐藏游戏", includeHidden, enabled && !busy) { includeHidden = it }
        MotionCheckOption("包含备注", includeNotes, enabled && !busy) { includeNotes = it }
    }
    var showFormats by remember { mutableStateOf(false) }
    MotionButton(onClick = {
        if (busy) return@MotionButton
        busy = true
        val hidden = includeHidden
        val notes = includeNotes
        scope.launch {
            try {
                writer.launch("Kayo-Galgame-Library.json", library.exportLibraryJson(selection, hidden, notes))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                busy = false
                includeHidden = false
                includeNotes = false
                PlatformNotices.show(failure.message?.takeIf { it.startsWith("游戏库") } ?: "无法导出游戏库备份。")
            }
        }
    }, enabled = enabled && !busy && selection.isNotEmpty()) { Text("导出 JSON · ${selection.size} 条") }
    Text("从备份导入", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionTextButton(onClick = { reader.launch(arrayOf("application/json", "text/csv", "application/octet-stream")) },
            enabled = enabled && !busy) { Text("选择文件并预览") }
        MotionTextButton(onClick = { showFormats = !showFormats }) { Text(if (showFormats) "收起格式" else "支持格式") }
    }
    if (showFormats) {
        Text("Kayo 游戏库 · JSON\nPotatoVN · 解压后选择 data.galgames.json\n" +
            "Vnite · gameDocs.json\nPlaynite · 导出到 LunaBox 的 JSON\nLunaBox · 旧版备份中的 games.csv",
            style = MaterialTheme.typography.bodySmall)
    }
}

// Belongs to one detail visit. A change of workspace may dispose the fields while an
// edit is in progress. Neither the form nor its notes go through a saved-state registry.
internal class GalRecordState {
    var draft by mutableStateOf<GalRecordDraft?>(null)
    val changed get() = draft?.changed == true
    val saving get() = draft?.saving == true
}

internal class GalRecordDraft(val original: GalGame) {
    val gameId = original.id
    var status by mutableStateOf(original.playStatus)
    var tags by mutableStateOf(original.customTags.joinToString("，"))
    var notes by mutableStateOf(original.notes)
    var score by mutableStateOf(original.personalScore)
    var hidden by mutableStateOf(original.hidden)
    var locks by mutableStateOf(original.lockedMetadata)
    val request = original.manualRequestRunner
    val requestTime = original.lastRequestAt
    private val originalMinutes = original.requestMinutes.takeIf { it > 0 }?.toString().orEmpty()
    var minutes by mutableStateOf(originalMinutes)
    fun matchesRequest(game: GalGame) = game.sameManualRequest(original)
    fun undoTimeEdit() { minutes = originalMinutes }
    val parsedMinutes: Int? get() = if (minutes.isBlank()) 0 else minutes.trim().toIntOrNull()?.takeIf { it >= 0 }
    val timeChanged get() = request != null && parsedMinutes != original.requestMinutes
    val adjustment get() = if (timeChanged) GalManualAdjustment(original, checkNotNull(parsedMinutes)) else null
    var saving by mutableStateOf(false)
    val normalizedTags by derivedStateOf { normalizedGalTags(tags.split(galTagSeparators)) }
    val changed by derivedStateOf {
        status != original.playStatus || normalizedTags != original.customTags || notes != original.notes ||
            score != original.personalScore || hidden != original.hidden || locks != original.lockedMetadata || timeChanged
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalLibraryRecordControls(
    game: GalGame, library: GalGameLibrary, record: GalRecordState, enabled: Boolean = true,
    actions: @Composable () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val form = record.draft
    val allowed = enabled && !record.saving && (form == null || form.gameId == game.id)
    val changed = record.changed
    var discard by remember(game.id) { mutableStateOf(false) }
    if (discard) GalDiscardChanges("游玩记录", onCancel = { discard = false }, onDiscard = {
        discard = false
        record.draft = null
    })
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        actions()
        MotionTextButton(onClick = {
            if (changed) discard = true else record.draft = if (form == null) GalRecordDraft(game) else null
        }, enabled = allowed) {
            Text(if (form != null) "收起游玩记录" else "游玩记录" +
                (game.personalScore?.let { " · $it/10" } ?: "") +
                if (game.manualRequestRunner == null) "" else if (game.requestMinutes > 0) " · 修改时长" else " · 补记时长")
        }
    }
    if (form == null || form.gameId != game.id) return
    val stale = !form.matchesRequest(game)
    val recordChanged = !game.sameRecordFields(form.original)
    if ((stale || recordChanged) && !changed && !form.saving) {
        LaunchedEffect(form, game) {
            if (record.draft === form && !form.changed && !form.saving) record.draft = GalRecordDraft(game)
        }
    }
    with(form) {
        if (recordChanged && changed && !saving) Text("游玩记录已在别处更新。请先复制需要保留的备注，再收起并重新打开。",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (game.manualPlaytimeMillis > 0L) {
            Text("累计 ${galTrackedTime(game.playtimeMillis)}，含手动补记 ${galTrackedTime(game.manualPlaytimeMillis)}",
                style = MaterialTheme.typography.bodySmall)
        }
        if (game.requestRetired && game.requestedRunner?.inKayo == false &&
            game.lastRequestAt > game.lastOpenedAt) {
            Text("上次启动请求无法核对当前入口。原有补记保留在累计中，下次外部启动后可补记新时长。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (stale && (request != null || game.manualRequestRunner != null)) {
            Text("启动记录或版本已变化。保存其他编辑后，重新打开游玩记录可补记最新一次。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (timeChanged) MotionTextButton(onClick = { undoTimeEdit() }, enabled = allowed) {
                Text("放弃旧时长修改，保留其他编辑")
            }
        } else request?.let { route ->
            Text("${formatInstantMillis(requestTime, "yyyy/M/d HH:mm")} · 已请求 ${route.title} 打开",
                style = MaterialTheme.typography.bodySmall)
            if (game.requestToken == null) Text("旧版记录未保存启动标识，请核对上方时间和运行器后再修改。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            MangaFormField(minutes, { minutes = it }, label = { Text("本次外部游玩时长（分钟）") },
                singleLine = true, isError = parsedMinutes == null, enabled = allowed,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            Text(if (parsedMinutes == null) "请填写整分钟，或留空。"
                else "只计入累计，不分配到日期。下次启动或更换入口前可修改，清空后保存可撤销。",
                color = if (parsedMinutes == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            GalLibraryMenu(status, GalPlayStatus.entries, { "状态 · ${it.title}" }, allowed) { status = it }
            GalLibraryMenu(score, listOf<Int?>(null) + (1..10).toList(), { it?.let { value -> "评分 · $value/10" } ?: "未评分" }, allowed) {
                score = it
            }
            MotionCheckOption("隐藏此游戏", hidden, allowed) { hidden = it }
        }
        MangaFormField(tags, { tags = it.take(1_300) }, label = { Text("标签，用逗号分隔") }, enabled = allowed,
            singleLine = true, modifier = Modifier.fillMaxWidth())
        MangaFormField(notes, { notes = it.take(GAL_MAX_NOTES_LENGTH) }, label = { Text("游玩备注") }, enabled = allowed,
            minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
        Text("自动补资料时保留", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GalMetadataField.entries.forEach { field ->
                MotionCheckOption(field.title, field in locks, allowed) { lock ->
                    locks = if (lock) locks + field else locks - field
                }
            }
        }
        MotionButton(onClick = {
            scope.launch {
                if (saving || recordChanged || record.draft !== form || parsedMinutes == null || stale && timeChanged) return@launch
                saving = true
                try {
                    library.updatePlayRecord(original, status, normalizedTags, notes, score, hidden, locks, adjustment)
                    if (record.draft === form) record.draft = null
                    PlatformNotices.show("游玩记录已保存。")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    PlatformNotices.show(failure.message?.take(160) ?: "无法保存游玩记录。")
                } finally {
                    saving = false
                }
            }
        }, enabled = allowed && changed && !recordChanged && parsedMinutes != null && !(stale && timeChanged)) { Text("保存游玩记录") }
    }
}

@Composable
private fun <T> GalLibraryMenu(selected: T, options: List<T>, label: (T) -> String, enabled: Boolean, onSelect: (T) -> Unit) {
    GalChoiceMenu(label(selected), enabled = enabled, restoreSelection = true) {
        for (option in options) add(ActionMenuEntry(label(option), selected = option == selected) { onSelect(option) })
    }
}
