package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.*
import dev.mangaflow.anime.downloads.AnimeDownloadEntry
import dev.mangaflow.anime.sources.lanerc.LanercSourceListing
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.ui.ChoiceMenu
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.todayAnimeEntries
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val BATCH_SIZE = 8
private val genericLabels = setOf("动画", "剧场版", "短片")
internal enum class AnimePickBasis(val title: String) { MIXED("综合推荐"), RECENT("根据观看记录"), SAVED("根据追番") }

internal class AnimePickVisit {
    val grid = LazyGridState()
    var basis by mutableStateOf(AnimePickBasis.MIXED)
    var batch by mutableIntStateOf(0)
    var selectedKey: String? = null
}

private data class Match(val item: AnimeDiscoveryItem, val reason: String, val weight: Int)
private class Picks(val matches: List<Match> = emptyList(), val message: String? = null)

private fun AnimeSubject.canInformPicks() = (canonicalDoubanId() != null || canonicalBangumiId() != null) &&
    (title.isNotBlank() || originalTitle.isNotBlank())

/** Only compare public fields already present on the displayed catalogue. A matching tag
 * can explain a recommendation, never identify a work, a season or a playback source. */
private fun localPicks(
    library: AnimeLibraryState, builtIns: Map<String, String>, sources: List<LanercSourceListing>,
    originals: List<AnimeDownloadEntry>, catalogue: List<AnimeDiscoveryItem>, basis: AnimePickBasis,
): Picks {
    if (library.readUnavailable) return Picks(message = "本机记录暂时无法读取")
    val now = wallTimeMillis()
    val candidates = catalogue.asSequence().take(96).filter { item ->
        val subject = item.subject
        subject != null && item.key == subject.id && item.reference == null && subject.canonicalDoubanId() != null &&
            item.title.isNotBlank() && subject.id !in library.entries && subject.id !in library.dismissedResume
    }.distinctBy { it.key }.toList()
    val rows = library.entries.values.filter { entry ->
        entry.subject.canInformPicks() && entry.status != AnimeWatchStatus.DROPPED && entry.status != AnimeWatchStatus.ON_HOLD
    }
    val recent = if (basis == AnimePickBasis.SAVED) emptyList() else rows.filter { row ->
        val progress = row.resume
        progress != null && progress.updatedAt in 1L..now && (progress.completed || progress.positionMs > 0L) &&
            progress.updatedAt > (library.dismissedResume[row.subject.id] ?: -1L)
    }.sortedByDescending { it.resume?.updatedAt }.take(24)
    val saved = if (basis == AnimePickBasis.RECENT) emptyList() else rows.filter { it.followed }
        .sortedWith(compareByDescending<AnimeLibraryEntry> { it.pinned }.thenByDescending { it.updatedAt }).take(24)
    val topics = mutableMapOf<String, Int>()
    val years = mutableMapOf<Int, Int>()
    val seenTopics = mutableSetOf<String>()
    val seenYears = mutableSetOf<Int>()
    // Share Today's source, legacy ownership and offline generation checks across both shortlists.
    val ids = (recent + saved).mapTo(mutableSetOf()) { it.subject.id }
    val accessible = todayAnimeEntries(ids, library, builtIns, sources, originals)
    val used = mutableSetOf<String>()
    fun add(row: AnimeLibraryEntry, history: Boolean, points: Int) {
        val id = row.subject.id
        if (id in used) return
        val entry = accessible[id]?.takeIf { it.eligible }?.anime ?: return
        if (history && entry.resume == null || !history && !entry.followed) return
        used += id
        val detail = entry.catalogDetail?.subject?.takeIf { it.id == id }
        val tags = (entry.subject.tags.asSequence() + detail?.tags.orEmpty().asSequence())
            .map(String::trim).filter { it.length in 2..12 && it !in genericLabels }
            .distinct().take(16)
        for (name in tags) {
            topics[name] = (topics[name] ?: 0) + points
            if (history) seenTopics += name
        }
        (entry.subject.year ?: detail?.year)?.takeIf { it in 1900..2999 }?.let { year ->
            years[year] = (years[year] ?: 0) + points
            if (history) seenYears += year
        }
    }
    recent.forEachIndexed { i, row -> add(row, true, if (i < 6) 3 else 2) }
    saved.forEach { row -> add(row, false, if (row.pinned) 2 else 1) }
    if (used.isEmpty()) return Picks(message = when (basis) {
        AnimePickBasis.SAVED -> "加入追番后，可按收藏的题材挑选"
        AnimePickBasis.RECENT -> "还没有可参考的观看记录"
        AnimePickBasis.MIXED -> "看过或追番后，这里会从当前目录挑选新作"
    })
    val ranked = candidates.mapNotNull { item ->
        val tags = item.subject?.tags.orEmpty().filter { it in topics }.distinct()
            .sortedByDescending { topics.getValue(it) }.take(3)
        val tag = tags.firstOrNull()
        val year = item.year?.takeIf { it in years }
        val reason = when {
            tag != null -> if (tag in seenTopics) "看过同题材 · $tag" else "追番题材 · $tag"
            year != null -> if (year in seenYears) "看过同年作品 · $year" else "与追番同年 · $year"
            else -> return@mapNotNull null
        }
        val weight = tags.sumOf { 8 + topics.getValue(it).coerceAtMost(12) } +
            (year?.let { years.getValue(it).coerceAtMost(6) } ?: 0)
        Match(item, reason, weight)
    }.sortedByDescending { it.weight }
    // Keep equal scores in provider order. Surface distinct genres before repeating a
    // dominant one, without allowing year-only matches to displace genre matches.
    val first = mutableSetOf<String>()
    val (genres, yearOnly) = ranked.partition { it.weight >= 8 }
    val (different, repeats) = genres.partition { first.add(it.reason) }
    return Picks(different + repeats + yearOnly,
        message = if (ranked.isEmpty()) "当前目录没有题材或年份相近的新作品" else null)
}

@Composable
internal fun AnimeDiscoveryPicks(
    state: AnimeScreenState, controller: AnimeController, scrolls: AnimeDiscoveryScrolls, visit: AnimePickVisit,
    backdrop: HazeState, active: Boolean, ownsShelf: () -> Boolean, top: Dp, bottom: Dp,
    navigation: @Composable (Boolean) -> Unit, onOpen: (AnimeDiscoveryItem) -> Unit,
    onScores: (AnimeDiscoveryItem) -> Unit, actions: AnimeWorkActions,
) {
    val key = animeDiscoveryFeedKey(AnimeDiscoveryTab.HOME)
    val source = state.discoveryFeeds[key]
    val basis = visit.basis
    val context = LocalMangaContext.current
    val store = remember(context) { AnimeLibraryStore.get(context) }
    val library = store.state.collectAsStateWithLifecycle().value
    val listings = controller.extensions.state.collectAsStateWithLifecycle().value
    val offline = remember(library.entries, basis) {
        basis != AnimePickBasis.SAVED && library.entries.values.any { it.resume?.localDownloadId != null }
    }
    val originals = if (offline) controller.downloads.playable.collectAsStateWithLifecycle().value else emptyList()
    val scope = remember(visit, basis, library, listings, originals, source?.items, state.libraryReadUnavailable,
        state.libraryRestoreEpoch) { Any() }
    var result by remember(scope) { mutableStateOf<Picks?>(null) }
    LaunchedEffect(active, scope) {
        if (!active || result != null || source == null || source.items.isEmpty()) return@LaunchedEffect
        store.awaitLoaded()
        if (store.state.value !== library) return@LaunchedEffect
        if (state.libraryReadUnavailable || library.restoreEpoch != state.libraryRestoreEpoch) {
            result = Picks(message = "本机记录暂时无法读取")
            return@LaunchedEffect
        }
        result = try {
            withContext(Dispatchers.Default) {
                localPicks(library, controller.builtInVideoSources, listings, originals, source.items, basis)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Picks(message = "暂时无法整理推荐")
        }
    }
    val picks = result
    val matches = picks?.matches.orEmpty()
    val batches = (matches.size + BATCH_SIZE - 1) / BATCH_SIZE
    val page = visit.batch.coerceAtMost((batches - 1).coerceAtLeast(0))
    val shown = remember(matches, page) { matches.drop(page * BATCH_SIZE).take(BATCH_SIZE) }
    val reasons = remember(shown) { shown.associate { it.item.key to it.reason } }
    val featured = remember(shown) { shown.take(4).map { it.item.featuredEntry(it.reason) } }
    // A view over the current page: no pagination, refresh timer or mutation of the source ranking.
    val projection = remember(source, shown, picks) {
        source?.copy(items = shown.map { it.item }, loading = source.loading || picks == null && source.items.isNotEmpty(),
            hasMore = false, loadingMore = false, moreError = null)
    }
    val requestedBatch = visit.batch
    fun current() = active && ownsShelf() && scrolls.picks === visit && visit.basis == basis && visit.batch == requestedBatch &&
        controller.state.value.discoveryFeeds[key] === source
    fun live(id: String): AnimeDiscoveryItem? {
        if (!current() || id !in reasons || store.state.value !== library || controller.extensions.state.value !== listings ||
            offline && controller.downloads.playable.value != originals) return null
        return source?.items?.firstOrNull { it.key == id && it.subject?.id == id && it.reference == null }
    }
    fun select(next: AnimePickBasis, index: Int) {
        if (!current()) return
        scrolls.returnTargets.remove(visit.grid)
        visit.grid.requestScrollToItem(0)
        visit.selectedKey = null
        visit.batch = index
        visit.basis = next
    }
    AnimeDiscoveryFeedGrid("personal", projection, state.discoveryColumns, scrolls, bottom,
        modifier = Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(active),
        active = active, partial = emptyMap(), onOpen = { live(it.key)?.let(onOpen) },
        onScores = { shownItem -> if (live(shownItem.key) != null) onScores(shownItem) },
        workActions = actions.forCurrent { live(it.id)?.subject },
        onRefresh = {}, onRetry = { if (current()) controller.retryDiscovery(key) },
        onReconnect = { id -> if (current()) controller.retryDiscoveryOnReconnect(key, id) },
        onMore = {}, onPreparePage = {}, onClearTag = {},
        pickVisit = visit, pickReasons = reasons, featured = featured, contentTopPadding = top,
        homeNavigation = {
            Column(Modifier.fillMaxWidth()) {
                navigation(active)
                PickControls(basis, page, batches, active, ::select)
                val message = picks?.message ?: "当前目录暂无番剧".takeIf {
                    source != null && source.items.isEmpty() && source.page > 0 && !source.loading && source.error == null
                }
                if (message != null) AnimeMessage(message, "仅参考本机可见记录和已载入的豆瓣目录。",
                    action = "浏览目录", onAction = {
                        if (current()) scrolls.selectShelf(AnimeHomeShelf.PUBLIC, state.libraryRestoreEpoch)
                    })
            }
        })
}

@Composable
private fun PickControls(basis: AnimePickBasis, batch: Int, count: Int, active: Boolean,
    onSelect: (AnimePickBasis, Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = maxWidth < 122.dp + 124.dp * scale
        val iconOnly = maxWidth < 118.dp + (if (compact) 86.dp else 168.dp) * scale
        val buttons: @Composable () -> Unit = {
            if (count > 1) {
                MotionIconButton({ onSelect(basis, (batch + count - 1) % count) },
                    Modifier.size(44.dp), enabled = active, tooltip = "上一批") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一批", Modifier.size(17.dp))
                }
                Text("${batch + 1}/$count", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1)
                val next = { onSelect(basis, (batch + 1) % count) }
                if (iconOnly) MotionIconButton(next, Modifier.size(44.dp), enabled = active, tooltip = "换一批") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "换一批", Modifier.size(17.dp))
                } else MotionTextButton(next, enabled = active,
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("换一批", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp))
                }
            }
        }
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ChoiceMenu(AnimePickBasis.entries.map { it.title }, basis.ordinal,
                    { onSelect(AnimePickBasis.entries[it], 0) }, active, Modifier.weight(1f))
                if (!compact) buttons()
            }
            if (compact && count > 1) Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                buttons()
            }
        }
    }
}
